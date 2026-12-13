package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.harness.PacketTrace;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import static dev.testkit.gametest.SimKit.strip;
import static dev.testkit.gametest.SimKit.waitFor;

/**
 * 62-argrim-*: Auto Routes on the DEDICATED server with GrimAC - every node type and the timing behaviors, judged on
 * what happened (where he landed, what the server's ability emulation did, which blocks broke, the packets per tick)
 * and on GrimAC's verbose output, one verdict per case, with the session's positive control at both ends.
 *
 * <h2>How a dungeon room exists on a vanilla server</h2>
 * Auto Routes only runs inside a room the live map has identified (a {@code RouteCoords.Frame}). So the session pastes
 * one of his real captured rooms ({@code RoomLibrary}, sent through Hx {@code dungeon.paste}) at dungeon grid cell
 * (4,4) with its whole column cleared, puts up a Catacombs sidebar, and lets the mod's REAL world scan find it: the core
 * hash of the center column and the blue-terracotta roof marker, exactly as on Hypixel. Only once the room is
 * identified is the 96-ar arena carved into it (relative x,z 3..27, floor at relative y {@link #F}).
 *
 * <h2>Abilities</h2>
 * Vanilla has no etherwarp. The testmod's {@code HxAbilities} answers the use packet the way Hypixel does - sneaking
 * with an ethermerged AOTV: voxel walk from the eye along the PACKET's rotation, server teleport onto the block; not
 * sneaking: Instant Transmission; Superboom on START_DESTROY_BLOCK - so GrimAC sees what it would see on Hypixel: the
 * client's packets and a server teleport it must confirm. The Dungeon Breaker is scenario 51's model: snow broken in
 * one packet by an Efficiency V diamond shovel under Haste V.
 *
 * <p>His settings as in his instances: obvious mode (one legit-mode case), start node only, node height 1.0, interact
 * delay 2, Breaker Aura's Multi Break on.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class GrimAutoRoutesTests implements FabricClientGameTest {

    private static final String SESSION = "62-argrim-session";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String SOUNDS = "com.killer560.hub.util.ModSounds";
    private static final String CORRECTIONS = "com.killer560.hub.util.ServerCorrections";
    private static final String PLANNER = "com.killer560.hub.autoroutes.RoutePathPlanner";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String DX_CONFIG = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";

    /** Grid cell the room is pasted at (center -57, -57). */
    private static final int CELL = 4;
    private static final int CENTRE = -185 + CELL * 32;
    /** Feet height of the arena floor: relative y is world y outside the sim, and 69 is a Catacombs floor. */
    private static final int F = 69;

    private static String room;
    private static Session session;

    // ============================================================================================ per-tick sampler

    /** One client tick, sampled at its END (see 96-ar's Sample: {@code shift} is the sneak the server had for every use
     *  in {@code out}). */
    private record Sample(int tick, boolean shift, boolean sprint, Vec3 pos, List<String> out) {
    }

    private static final List<Sample> SAMPLES = new ArrayList<>();
    private static volatile boolean sampling;
    private static boolean hooked;

    private static void startSampling(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.register(c -> {
                    if (!sampling || c.player == null) {
                        return;
                    }
                    synchronized (SAMPLES) {
                        SAMPLES.add(new Sample(PacketTrace.tickCount() - 1, c.player.getLastSentInput().shift(),
                                c.player.isSprinting(), c.player.position(), List.of()));
                    }
                });
            }
            synchronized (SAMPLES) {
                SAMPLES.clear();
            }
            PacketTrace.start();
            dev.testkit.harness.UseRotationWatch.start();
            synchronized (SAMPLES) {
                SAMPLES.add(new Sample(0, mc.player.getLastSentInput().shift(), mc.player.isSprinting(),
                        mc.player.position(), List.of()));
            }
            sampling = true;
        });
    }

    private static List<Sample> stopSampling(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            sampling = false;
            PacketTrace.stop();
            dev.testkit.harness.UseRotationWatch.stop();
        });
        for (String v : dev.testkit.harness.UseRotationWatch.violations()) {
            println("  BadPacketsJ (replayed): " + v);
        }
        List<Sample> out = new ArrayList<>();
        synchronized (SAMPLES) {
            for (Sample x : SAMPLES) {
                out.add(new Sample(x.tick(), x.shift(), x.sprint(), x.pos(), PacketTrace.sentOn(x.tick())));
            }
        }
        return out;
    }

    private static List<Sample> useTicks(List<Sample> s) {
        List<Sample> out = new ArrayList<>();
        for (Sample x : s) {
            if (x.out().contains("use_item")) {
                out.add(x);
            }
        }
        return out;
    }

    private static int count(List<Sample> s, String packet) {
        int n = 0;
        for (Sample x : s) {
            n += (int) x.out().stream().filter(packet::equals).count();
        }
        return n;
    }

    /** The trace of a sampled stretch, for the log: every tick that sent something other than a plain move. */
    private static void printTrace(String label, List<Sample> s) {
        for (Sample x : s) {
            List<String> interesting = x.out().stream()
                    .filter(p -> !p.startsWith("move_player") && !p.equals("client_tick_end") && !p.equals("pong")
                            && !p.equals("keep_alive")).toList();
            if (!interesting.isEmpty()) {
                println(String.format(Locale.ROOT, "  %s t%d shift=%s sprint=%s %s", label, x.tick(), x.shift(),
                        x.sprint(), x.out()));
            }
        }
    }

    // ============================================================================================ test

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        Session.run(ctx, SESSION, (server, s) -> setup(ctx, s), s -> {
            session = s;
            s.test("62-argrim-ew-add", GrimAutoRoutesTests::caseEwAdd);
            // mwgaps-1204: Multi Warp is cheat-only; a legit jar reads these rows as a PASS note.
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                for (String n : List.of("nbpathjoin", "nbpathjoin-met", "nbewpath", "nbewpath-met", "nbpathjoin-same-use", "nbpathjoin-same-swap", "nbpathjoin-same-tp", "nbewpath-same-swap", "nbewpath-same-tp", "blinkpathjoin", "nbcap", "blinkcap", "capcfg")) {
                    s.test("62-argrim-1204-" + n, c -> c.note("legit jar: Multi Warp is cheat-only, nothing to judge"));
                }
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                for (String n : List.of("boom", "crypt", "await", "secret", "kill")) {
                    s.test("62-argrim-1212-mwproof-" + n, c -> c.note("legit jar: Multi Warp is cheat-only, nothing to judge"));
                }
            }
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1123-standeye", c -> caseStandEye(c, null));
                s.test("62-argrim-1123-standeye-same-use", c -> caseStandEye(c, dev.testkit.gametest.SameTick.Act.USE));
                s.test("62-argrim-1123-standeye-same-dig", c -> caseStandEye(c, dev.testkit.gametest.SameTick.Act.DIG));
                s.test("62-argrim-1123-standeye-same-swap", c -> caseStandEye(c, dev.testkit.gametest.SameTick.Act.SWAP));
                s.test("62-argrim-1123-standeye-same-tp", c -> caseStandEye(c, dev.testkit.gametest.SameTick.Act.TP));
            }
            // playtest-1127am-beamseye: the puzzle autos' own warp (AutoReposition, Creeper Beams and the others) from a fresh
            // sneak, and with his own action / a second warp in the same ticks. A legit jar has no puzzle autos: a PASS row.
            // Named at runtime; written out for a ready line's preflight: 62-argrim-1127-beamseye-same-use,
            // 62-argrim-1127-beamseye-same-attack, 62-argrim-1127-beamseye-same-swap, 62-argrim-1127-beamseye-same-tp,
            // 62-argrim-1127-beamseye-second.
            for (Object[] bc : new Object[][]{{"", null}, {"-same-use", dev.testkit.gametest.SameTick.Act.USE},
                    {"-same-attack", dev.testkit.gametest.SameTick.Act.ATTACK}, {"-same-swap", dev.testkit.gametest.SameTick.Act.SWAP},
                    {"-same-tp", dev.testkit.gametest.SameTick.Act.TP}, {"-second", null}}) {
                dev.testkit.gametest.SameTick.Act act = (dev.testkit.gametest.SameTick.Act) bc[1];
                boolean second = "-second".equals(bc[0]);
                s.test("62-argrim-1127-beamseye" + bc[0], dev.testkit.gametest.mod.Mod.isCheat()
                        ? c -> caseBeamsEye(c, act, second)
                        : c -> c.note("legit jar: the puzzle autos are cheat-only, nothing to judge"));
            }

            s.test("62-argrim-1213-mapcycler", dev.testkit.gametest.mod.Mod.isCheat() ? GrimAutoRoutesTests::caseMapCycler
                    : c -> c.note("SKIP: Map Cycler is cheat-only"));
            s.test("62-argrim-walk", GrimAutoRoutesTests::caseWalk);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1110-terrain", GrimAutoRoutesTests::caseTerrain);
            // mod doc-routes-1101 (to-do Doc "AUTO ROUTES TRAP RELATED NODES"): in a trap room a walk node turns the body
            // onto its yaw before it walks, like AP3; any node takes a w<n> l<n> box there and only there.
            s.test("62-argrim-1101-trapwalk", c -> caseTrapWalk(c, true));
            s.test("62-argrim-1101-trapwalk-control", c -> caseTrapWalk(c, false));
            s.test("62-argrim-1101-trapbox", GrimAutoRoutesTests::caseTrapBox);
            // newtrap-route7: a trap-room held walk aligns onto the next node's point before firing it (New Trap's 1x1
            // drop hole); his own actions land in the align's ticks.
            s.test("62-argrim-1122-trapwalkalign", c -> caseTrapWalkAlign(c, null));
            s.test("62-argrim-1122-trapwalkalign-same-use", c -> caseTrapWalkAlign(c, dev.testkit.gametest.SameTick.Act.USE));
            s.test("62-argrim-1122-trapwalkalign-same-attack", c -> caseTrapWalkAlign(c, dev.testkit.gametest.SameTick.Act.ATTACK));
            s.test("62-argrim-1122-trapwalkalign-same-swap", c -> caseTrapWalkAlign(c, dev.testkit.gametest.SameTick.Act.SWAP));
            s.test("62-argrim-1122-trapwalkalign-same-click", c -> caseTrapWalkAlign(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK));
            // A second run of the feature itself: the next walk aligns onto the node after it a tick or two later.
            s.test("62-argrim-1122-trapwalkalign-same-again", c -> caseTrapWalkAlign(c, null, true));
            // ac-trap-nowarp-1129: in a trap room a walk gap is walked by the route itself (never the warp); his own
            // actions land in the walk's ticks, and a second gap is walked right after the first.
            // ac-trap-1129: a route's USE_ITEM pearl node throws with the look PearlAim picks; same rows.
            s.test("62-argrim-1129-trapgap", c -> caseTrapGapWalk(c, null, false));
            s.test("62-argrim-1129-trapgap-same-use", c -> caseTrapGapWalk(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1129-trapgap-same-attack", c -> caseTrapGapWalk(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1129-trapgap-same-swap", c -> caseTrapGapWalk(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1129-trapgap-same-click", c -> caseTrapGapWalk(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1129-trapgap-same-tp", c -> caseTrapGapWalk(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1129-trapgap-same-again", c -> caseTrapGapWalk(c, null, true));
            s.test("62-argrim-1202-trapexit", c -> caseTrapExitRun(c, null, false));
            s.test("62-argrim-1202-trapexit-same-use", c -> caseTrapExitRun(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1202-trapexit-same-attack", c -> caseTrapExitRun(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1202-trapexit-same-swap", c -> caseTrapExitRun(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1202-trapexit-same-click", c -> caseTrapExitRun(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1202-trapexit-same-tp", c -> caseTrapExitRun(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1202-trapexit-same-again", c -> caseTrapExitRun(c, null, true));
            s.test("62-argrim-1129-pearlnode", c -> casePearlNode(c, null, false));
            s.test("62-argrim-1129-pearlnode-same-use", c -> casePearlNode(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1129-pearlnode-same-attack", c -> casePearlNode(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1129-pearlnode-same-swap", c -> casePearlNode(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1129-pearlnode-same-click", c -> casePearlNode(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1129-pearlnode-same-tp", c -> casePearlNode(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1129-pearlnode-same-second", c -> casePearlNode(c, null, true));
            // trapawait-1122: his attack queued EVERY tick (a held keyboard attack key repeats) no longer holds the align
            // for good: after 40 given-back ticks the node fires from where he stands.
            s.test("62-argrim-1123-trapwalkalign-attack-every-tick", c -> caseTrapWalkAlign(c,
                    dev.testkit.gametest.SameTick.Act.ATTACK, false, true));
            // ar-trapplan-eaten-1126: a trap PATH pair with no saved walk is planned ahead, so the route never stands on
            // its node while AP3 searches; his own right click / hotbar swap in the walk's ticks.
            s.test("62-argrim-1126-trapplan", c -> caseTrapPlan(c, null));
            s.test("62-argrim-1126-trapplan-same-use", c -> caseTrapPlan(c, dev.testkit.gametest.SameTick.Act.USE));
            s.test("62-argrim-1126-trapplan-same-swap", c -> caseTrapPlan(c, dev.testkit.gametest.SameTick.Act.SWAP));
            // trap-preplan-1130: New Trap's pit exit is a PATH pair whose second node lies past the room's door, crossed at
            // speed with no align; his own use / swap / attack / inventory click in the walk's ticks, and a second run.
            s.test("62-argrim-1130-trapexit", c -> caseTrapExit(c, null, false));
            s.test("62-argrim-1130-trapexit-same-use", c -> caseTrapExit(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1130-trapexit-same-swap", c -> caseTrapExit(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1130-trapexit-same-attack", c -> caseTrapExit(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1130-trapexit-same-click", c -> caseTrapExit(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1130-trapexit-same-again", c -> caseTrapExit(c, null, true));
            // apfix-1123: Auto Secret's warp onto a path-less route's walk-gap node, his own actions in the trip's ticks.
            s.test("62-argrim-1123-walkgap", c -> caseWalkGapWarp(c, null, false));
            // A refused etherwarp of a node with no recorded landing goes again with the same look; his own actions in
            // the resend's tick, and a second refusal so it goes a third time.
            s.test("62-argrim-1129-refusednl", c -> caseRefusedNoLanding(c, null, false));
            s.test("62-argrim-1129-refusednl-same-use", c -> caseRefusedNoLanding(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1129-refusednl-same-click", c -> caseRefusedNoLanding(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1129-refusednl-same-attack", c -> caseRefusedNoLanding(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1129-refusednl-same-swap", c -> caseRefusedNoLanding(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1129-refusednl-same-tp", c -> caseRefusedNoLanding(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1129-refusednl-same-again", c -> caseRefusedNoLanding(c, null, true));
            // Each name written out in full: the merge train finds a case by its literal name.
            s.test("62-argrim-1123-walkgap-same-use", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1123-walkgap-same-swap", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1123-walkgap-same-attack", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1123-walkgap-same-open_click", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1123-walkgap-same-tp", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1123-walkgap-same-again", c -> caseWalkGapWarp(c, null, true));
            // acrun-1204-secrets-rest: the warp lands next to #2 (no room on it) and #2 fires from there.
            s.test("62-argrim-1204-walkgap-near", c -> caseWalkGapWarp(c, null, false, true));
            s.test("62-argrim-1204-walkgap-near-same-use", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.USE, false, true));
            s.test("62-argrim-1204-walkgap-near-same-swap", c -> caseWalkGapWarp(c, dev.testkit.gametest.SameTick.Act.SWAP, false, true));
            // ar-useitem-attack-order-1129: a plain USE_ITEM node (an item's use, an empty-hand block click) and his own
            // attack queued for the node's firing tick; the plain row is the timing control (no tick lost without it).
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1129-usenode", c -> caseUseNodeAttack(c, false, false));
                s.test("62-argrim-1129-usenode-same-attack", c -> caseUseNodeAttack(c, false, true));
                s.test("62-argrim-1129-handnode-same-attack", c -> caseUseNodeAttack(c, true, true));
            }
            // iw-campaign-1027: Inventory Walk on while a route sprints him and he clicks in his inventory, then closes it.
            s.test("62-argrim-1027-invwalk", GrimAutoRoutesTests::caseInvWalk);
            // ... and 62-argrim-play's whole route (its chest window keeps the route running) with Inventory Walk on.
            s.test("62-argrim-1027-invwalk-play", GrimAutoRoutesTests::caseInvWalkPlay);
            // iwcause-1102: a chest window that opens and closes while an await:1 etherwarp holds the sneak, Inventory Walk
            // (Stop To Click) holding the close - the warp's use must not flush it with the sneak down (MultiActionsD).
            for (int k = 1; k <= Integer.getInteger("testkit.iwRepeat", 1); k++) {
                s.test("62-argrim-1102-iwclose" + (k == 1 ? "" : "#" + k), GrimAutoRoutesTests::caseIwClose);
            }
            // The RotationBreak post-flying hunt (multibreak-1102): invwalk-play again -PrbRepeat=N times, so a rare miss
            // on a turned breaker dig after an etherwarp landing is caught with the dig-gap probes on.
            for (int k = 1; k <= Integer.getInteger("testkit.rbRepeat", 0); k++) {
                s.test("62-argrim-1102-rbrepeat#" + k, GrimAutoRoutesTests::caseInvWalkPlay);
            }
            s.test("62-argrim-870-jump", GrimAutoRoutesTests::caseJumpCount); // ar-jump-n (2026-10-12)
            s.test("62-argrim-1014-jumpcd", GrimAutoRoutesTests::caseJumpCooldown); // ar-jump-cooldown (2026-10-14)
            s.testExpectingFlags("62-argrim-correction", GrimAutoRoutesTests::caseCorrection);
            s.test("62-argrim-boom", GrimAutoRoutesTests::caseBoom);
            s.test("62-argrim-1020-boomsneak", GrimAutoRoutesTests::caseBoomSneak);
            // sarcophagus-boom-nochange-1126: a boom the server dropped (too close behind another) while its cracked wall
            // stands is sent again; his own use / attack / hotbar swap in the ticks around the resend.
            s.test("62-argrim-1126-boomretry", c -> caseBoomRetry(c, null));
            s.test("62-argrim-1126-boomretry-same-use", c -> caseBoomRetry(c, dev.testkit.gametest.SameTick.Act.USE_CLICK));
            s.test("62-argrim-1126-boomretry-same-attack", c -> caseBoomRetry(c, dev.testkit.gametest.SameTick.Act.ATTACK));
            s.test("62-argrim-1126-boomretry-same-swap", c -> caseBoomRetry(c, dev.testkit.gametest.SameTick.Act.SWAP));
            s.test("62-argrim-1202-boomlid", c -> caseBoomLid(c, "", null));
            s.test("62-argrim-1202-boomlid-once", c -> caseBoomLid(c, "once", null));
            s.test("62-argrim-1202-boomlid-same-use", c -> caseBoomLid(c, "", dev.testkit.gametest.SameTick.Act.USE_CLICK));
            s.test("62-argrim-1202-boomlid-same-attack", c -> caseBoomLid(c, "", dev.testkit.gametest.SameTick.Act.ATTACK));
            s.test("62-argrim-1202-boomlid-same-swap", c -> caseBoomLid(c, "", dev.testkit.gametest.SameTick.Act.SWAP));
            s.test("62-argrim-1202-boomlid-same-tp", c -> caseBoomLid(c, "", dev.testkit.gametest.SameTick.Act.TP));
            s.test("62-argrim-1202-boomlid-late", c -> caseBoomLid(c, "late", null)); // last: its slow round trip stays learned
            s.test("62-argrim-1202-pushwarp", c -> casePushWarp(c, null));
            s.test("62-argrim-1202-pushwarp-same-use", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.USE_CLICK));
            s.test("62-argrim-1202-pushwarp-same-attack", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.ATTACK));
            s.test("62-argrim-1202-pushwarp-same-swap", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.SWAP));
            s.test("62-argrim-1202-pushwarp-same-tp", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.TP));
            // dupe-rot-warps-1205: a staircase of equal warp turns; each use's look is moved off the repeat before it goes.
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1205-warpsteer", c -> caseWarpSteer(c, null));
                s.test("62-argrim-1205-warpsteer-same-use", c -> caseWarpSteer(c, dev.testkit.gametest.SameTick.Act.USE_CLICK));
                s.test("62-argrim-1205-warpsteer-same-attack", c -> caseWarpSteer(c, dev.testkit.gametest.SameTick.Act.ATTACK));
                s.test("62-argrim-1205-warpsteer-same-swap", c -> caseWarpSteer(c, dev.testkit.gametest.SameTick.Act.SWAP));
                s.test("62-argrim-1205-warpsteer-same-tp", c -> caseWarpSteer(c, dev.testkit.gametest.SameTick.Act.TP));
            }
            // rcrypt-1203: the push puts him behind a pillar, where no look holds on the warp's block.
            s.test("62-argrim-1203-pushwarp-hidden", c -> casePushWarp(c, null, true));
            s.test("62-argrim-1203-pushwarp-hidden-same-use", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, true));
            s.test("62-argrim-1203-pushwarp-hidden-same-swap", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.SWAP, true));
            // A push that breaks a chain in flight: the warp that never landed fires again from where he was put.
            s.test("62-argrim-1206-chainrefire", c -> casePushWarp(c, null, false, true));
            s.test("62-argrim-1206-chainrefire-same-use", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false, true));
            s.test("62-argrim-1206-chainrefire-same-attack", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, true));
            s.test("62-argrim-1206-chainrefire-same-swap", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.SWAP, false, true));
            s.test("62-argrim-1206-chainrefire-same-tp", c -> casePushWarp(c, dev.testkit.gametest.SameTick.Act.TP, false, true));
            // rcrypt-1203: Secret Aura puts the Redstone Key on its block from the Dungeon Breaker, never the AOTV in hand.
            s.test("62-argrim-1203-keyplace-breaker", c -> caseKeyPlace(c, null));
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{
                    dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK,
                    dev.testkit.gametest.SameTick.Act.SWAP}) {
                s.test("62-argrim-1203-keyplace-breaker-same-" + a.name().toLowerCase(Locale.ROOT), c -> caseKeyPlace(c, a));
            }
            s.test("62-argrim-breaker", GrimAutoRoutesTests::caseBreaker);
            s.test("62-argrim-1013-breakerfall", GrimAutoRoutesTests::caseBreakerFall); // ar breaker linger (2026-10-13)
            // newtrap-fall-1127: a breaker node digs the block under him and a column 9 blocks lower, with a real round trip.
            s.test("62-argrim-1127-breakerfall-lag", c -> caseBreakerFallLag(c, 150, 0));
            s.test("62-argrim-1127-breakerfall-stall", c -> caseBreakerFallLag(c, 100, 350));
            s.test("62-argrim-1127-breakerfall-ping0", c -> caseBreakerFallLag(c, 0, 0));
            s.test("62-argrim-1127-breakerfall-ping50", c -> caseBreakerFallLag(c, 50, 0));
            s.test("62-argrim-1127-breakerfall-ping100", c -> caseBreakerFallLag(c, 100, 0));
            // newtrap-fall-hold-1127: his own action in the ticks the held column dig goes out (100 ms).
            // newtrap-sametick-fix-1127: at 100 ms ("same-") and 0 ms ("same0-"), plus his queued right click and a second
            // fall straight after the first ("again", his use in both). No container click: any open screen stops the route
            // (RouteExecutor), so no breaker dig can share a tick with one (the click run sent one dig, before the screen).
            for (int ms : new int[]{100, 0}) {
                String pre = "62-argrim-1127-breakerfall-same" + (ms == 0 ? "0" : "") + "-";
                s.test(pre + "use", c -> caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.USE));
                s.test(pre + "useclick", c -> caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.USE_CLICK));
                s.test(pre + "attack", c -> caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.ATTACK));
                s.test(pre + "swap", c -> caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.SWAP));
                s.test(pre + "tp", c -> caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.TP));
                s.test(pre + "again", c -> {
                    caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.USE);
                    caseBreakerFallLag(c, ms, 0, dev.testkit.gametest.SameTick.Act.USE);
                });
            }
            // newtrap-fall-no-alert-1127: a correction in a breaker fall is logged with no chat line and no alarm; one on the
            // floor after it alerts as always.
            s.test("62-argrim-1127-fallquiet", GrimAutoRoutesTests::caseBreakerFallQuiet);
            // digspeed-1201: the same fall with a breaker vanilla breaks stone in one hit (Hypixel's Dungeonbreaker in a
            // dungeon): every block must leave his world with its dig, so the fall is never stopped by a column block
            // (his own hand mine-down: one block a tick). Timed in client ticks; his likely actions in the dig ticks too.
            s.test("62-argrim-1201-digspeed", c -> caseBreakerFallLag(c, 50, 0, null, true));
            s.test("62-argrim-1201-digspeed-ping0", c -> caseBreakerFallLag(c, 0, 0, null, true));
            s.test("62-argrim-1201-digspeed-stall", c -> caseBreakerFallLag(c, 100, 350, null, true));
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.USE_CLICK, dev.testkit.gametest.SameTick.Act.ATTACK,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.TP}) {
                // USE_CLICK under its own name: OPEN, red with 7 RotationPlace on origin too (heldclick-1202), and a filter part
                // matches by substring, so "-digspeed" or "-same-use" would pull it into a lane.
                s.test(a == dev.testkit.gametest.SameTick.Act.USE_CLICK ? "62-argrim-1201-heldclick-fall-useclick"
                        : "62-argrim-1201-digspeed-same-" + a.name().toLowerCase(Locale.ROOT), c -> caseBreakerFallLag(c, 50, 0, a, true));
            }
            // Multi Break at one a server tick (mod multibreak-1102): ten blocks round him, back to back; repeat with
            // -PmultiBreakRepeat=N (names "#k").
            for (int k = 1; k <= Integer.getInteger("testkit.multiBreakRepeat", 1); k++) {
                final String r = k == 1 ? "" : "#" + k;
                s.test("62-argrim-1102-multibreak" + r, c -> caseMultiBreak(c, true));
                s.test("62-argrim-1102-multibreak-off" + r, c -> caseMultiBreak(c, false));
            }
            // arbreakstyle-1118: the Auto Routes "Breaker Style" row. LEGIT_MULTI with the card on Burst, BURST with the card on
            // Legit Multi Break, BREAKER_AURA (follow) with the card on Burst; each alone and with his own use / left click /
            // hotbar swap in the break ticks (default AND experimental Grim by the jar's server config).
            for (String[] st : new String[][]{{"legit", "LEGIT_MULTI", "burst"}, {"burst", "BURST", "legit"}, {"follow", "BREAKER_AURA", "burst"}}) {
                for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{null, dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP}) {
                    String nm = "62-argrim-1118-breakstyle-" + st[0] + (a == null ? "" : "-same-" + a.name().toLowerCase(Locale.ROOT));
                    boolean burst = !st[1].equals("LEGIT_MULTI") && (st[1].equals("BURST") || st[2].equals("burst"));
                    if (burst) {
                        s.testExpectingFlags(nm, c -> caseBreakStyle(c, st[1], st[2].equals("burst"), true, a));
                    } else {
                        s.test(nm, c -> caseBreakStyle(c, st[1], st[2].equals("burst"), false, a));
                    }
                }
            }
            // breakerburst-1202: one look for the whole list, already in the landing's teleport answer; his likely actions too.
            // His right click has its own name: RotationPlace on origin too, owned by heldclick-1202 (as 1201-heldclick-fall-useclick).
            s.testExpectingFlags("62-argrim-1202-burstlooks", c -> caseBurstLooks(c, null, false, false));
            s.testExpectingFlags("62-argrim-1202-heldclick-burst-useclick", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false, false));
            s.testExpectingFlags("62-argrim-1202-burstlooks-same-attack", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, false));
            s.testExpectingFlags("62-argrim-1202-burstlooks-same-swap", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.SWAP, false, false));
            s.testExpectingFlags("62-argrim-1202-burstlooks-same-open_click", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, false));
            s.testExpectingFlags("62-argrim-1202-burstlooks-same-tp", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.TP, false, false));
            s.testExpectingFlags("62-argrim-1202-burstlooks-same-again", c -> caseBurstLooks(c, null, true, false));
            // breakerburst-onetick-1202: One Tick Breaker ON (killer560 12-02): default Grim silent, experimental MultiBreak* and
            // RotationBreak only; the printed line says how many blocks the server left standing.
            s.testExpectingFlags("62-argrim-1202-onetick", c -> caseBurstLooks(c, null, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-use", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-attack", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-swap", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.SWAP, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-open_click", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-tp", c -> caseBurstLooks(c, dev.testkit.gametest.SameTick.Act.TP, false, true));
            s.testExpectingFlags("62-argrim-1202-onetick-same-again", c -> caseBurstLooks(c, null, true, true));
            // la-digwindow-1126: DigWindow on a breaker node; with Burst the second block a tick is the owner's burst, no WARN.
            s.test("62-argrim-1126-digwindow", c -> caseDigWindow(c, false));
            s.testExpectingFlags("62-argrim-1126-digwindow-burst", c -> caseDigWindow(c, true));
            s.test("62-argrim-1020-breakerstand", GrimAutoRoutesTests::caseBreakerStand); // stall-1020 (his Wizard #1)
            // painting-breaker-nodig-1127: a dig stamp from an earlier dungeon's later clock must not hold a breaker node.
            s.test("62-argrim-1127-staledig", c -> caseBreakerStaleDig(c, "LEGIT_MULTI", null, false));
            s.test("62-argrim-1127-staledig-burst", c -> caseBreakerStaleDig(c, "BURST", null, false));
            s.test("62-argrim-1127-staledig-again", c -> caseBreakerStaleDig(c, "BURST", null, true));
            s.test("62-argrim-1127-staledig-same-use", c -> caseBreakerStaleDig(c, "BURST", dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
            s.test("62-argrim-1127-staledig-same-swap", c -> caseBreakerStaleDig(c, "BURST", dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-use", GrimAutoRoutesTests::caseUse);
            s.test("62-argrim-play", GrimAutoRoutesTests::casePlay);
            s.test("62-argrim-awaitskip", GrimAutoRoutesTests::caseAwaitSkip);
            s.test("62-argrim-1015-clickwarp", GrimAutoRoutesTests::caseClickWarp); // ar-nexttick-1015
            s.test("62-argrim-1017-breakerwarp", c -> caseBreakerWarpPaired(c, null)); // ar-bridges-bat-1017
            // autoroutes-stuck-1126: the breaker use that pairs the click goes ONCE, then the warp; his actions in those ticks.
            for (dev.testkit.gametest.SameTick.Act a : List.of(
                    dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                    dev.testkit.gametest.SameTick.Act.TP)) {
                s.test("62-argrim-1126-spendsame-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                        c -> caseBreakerWarpPaired(c, a));
            }
            s.test("62-argrim-pingpong", GrimAutoRoutesTests::casePingPong);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-chain", GrimAutoRoutesTests::caseChain);
            // grimsame-1105: his hotbar scroll / left click in the same server tick as the chain's warps.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1105-same-chain-swap", c -> caseChainSame(c, dev.testkit.gametest.SameTick.Act.SWAP));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1105-same-chain-dig", c -> caseChainSame(c, dev.testkit.gametest.SameTick.Act.DIG));
            // automation-in-mod-screens-1126: the same chain under the mod's settings menu, his swap / a teleport answer in its ticks.
            s.test("62-argrim-1126-modscreen-same-swap", c -> cheatOr(c, () -> caseChainSame(c, dev.testkit.gametest.SameTick.Act.SWAP, true)));
            s.test("62-argrim-1126-modscreen-same-tp", c -> cheatOr(c, () -> caseChainSame(c, dev.testkit.gametest.SameTick.Act.TP, true)));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1025-zpchain", GrimAutoRoutesTests::caseZeroPingChain); // mod blink-1025
            // mod routes-chain-always-1127pm: warps chain a tick apart with Zero Ping Etherwarp OFF; his actions in their ticks.
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1127-chainalways-nodes", c -> caseChainAlways(c, false, 150, null, null));
                s.test("62-argrim-1127-chainalways-path", c -> caseChainAlways(c, true, 150, null, null));
                s.test("62-argrim-1127-chainalways-path-ping400", c -> caseChainAlways(c, true, 400, null, null));
                s.test("62-argrim-1127-chainalways-path-spike", c -> caseChainAlways(c, true, 150, null, "spike"));
                s.test("62-argrim-1127-chainalways-path-correction", c -> caseChainAlways(c, true, 150, null, "correction"));
                // 62-argrim-1127-chainalways-path-same-use, 62-argrim-1127-chainalways-path-same-openclick,
                // 62-argrim-1127-chainalways-path-same-attack, 62-argrim-1127-chainalways-path-same-swap,
                // 62-argrim-1127-chainalways-path-same-tp
                for (dev.testkit.gametest.SameTick.Act a : List.of(
                        dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1127-chainalways-path-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseChainAlways(c, true, 150, a, null));
                }
                // evestalls-1202: a 2 s server stall, then the server puts him back mid-chain: the broken chain's hold counts the
                // stall since the BREAK, not the one the step already waited out
                s.test("62-argrim-1202-chainstall-path", c -> caseChainAlways(c, true, 150, null, "stall"));
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1202-chainstall-path-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseChainAlways(c, true, 150, a, "stall"));
                }
                // evestalls-1202: the server DID make the warp but its teleport answer is late; the mod resends the "lost" hop.
                // The answer is let in one tick before the resend, at the start of the resend's tick (before the use), right
                // after the resend's use in the same tick, and one tick after.
                for (String when : List.of("before", "samefirst", "sameafter", "after")) {
                    s.test("62-argrim-1202-lateanswer-" + when, c -> caseLateAnswer(c, when));
                }
                // mod arwarp20-1202: the same path chain with a chest click unpaired (Secret Aura's click, the AOTV in hand).
                // 62-argrim-1202-unpaired-same-use, 62-argrim-1202-unpaired-same-openclick, 62-argrim-1202-unpaired-same-attack,
                // 62-argrim-1202-unpaired-same-swap, 62-argrim-1202-unpaired-same-tp
                s.test("62-argrim-1202-unpaired-path", c -> caseChainAlways(c, true, 150, null, null, true));
                s.test("62-argrim-1202-unpaired-correction", c -> caseChainAlways(c, true, 150, null, "correction", true));
                for (dev.testkit.gametest.SameTick.Act a : List.of(
                        dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1202-unpaired-same-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseChainAlways(c, true, 150, a, null, true));
                }
                s.test("62-argrim-1127-chainalways-nodes-same-swap", c -> caseChainAlways(c, false, 150,
                        dev.testkit.gametest.SameTick.Act.SWAP, null));
            }
            // mod blink-charge-1025. Expecting flags since mod blink-keep-1027 (owner, 2026-10-27): the 12 ticks the chain
            // does not spend stay banked through its 11 server teleports, and each kept teleport costs the GrimAC lines
            // docs/LESSONS-AUTOMATION.md lists. The case still fails on any other check, and waits for the leak.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1025-chargechain", c -> caseChargedChain(c, false));
            // mod mapchain-1110 (killer560 2026-11-10: "it waits a really long time sometimes to release all of them"): the
            // Interactive Map's path with Blink charging - Charged Chain sends it in one tick from the bank, and with or
            // without it no landing's confirm waits a second behind Charge's answers; then his own actions in its ticks.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1110-mapchain-charged", c -> caseMapChain(c, true, null));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1110-mapchain-nobank", c -> caseMapChain(c, false, null));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1110-archain-nohold", c -> caseRouteChainNoHold(c, true));
            // mod blinkhyp-1111 (killer560 2026-11-11: with Charge toggled on, his routes crawled behind 950 ms teleport holds):
            // a plain etherwarp route (no Zero Ping Chain) with Charge full holds nothing while it runs.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1111-archarge-route", c -> caseRouteChainNoHold(c, false));
            // mod mwtick-1111 (killer560 2026-11-11: nothing that flags ships): Multi Warp Mode Tick Split with Blink
            // charging - the route's and the map path's warps each in a banked tick of their own inside one real tick, never
            // a tick past the bank; the route takes the Charged Chain's own flag rule (kept teleports), the map path none.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1111-mwtick-route", c -> caseChargedChain(c, true));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1111-mwtick-map", c -> caseMapChain(c, true, null, true));
            if (dev.testkit.gametest.mod.Mod.isCheat()) for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK)) {
                s.test("62-argrim-1111-mwtick-map-same-" + a.name().toLowerCase(Locale.ROOT), c -> caseMapChain(c, true, a, true));
            }
            if (dev.testkit.gametest.mod.Mod.isCheat()) for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK)) {
                // No ATTACK: the burst leaves the whole path in one real tick, so his crosshair is off the stand by the next.
                s.test("62-argrim-1110-mapchain-same-" + a.name().toLowerCase(Locale.ROOT), c -> caseMapChain(c, true, a));
            }
            // mod mwautocharge-1126 (killer560 2026-11-26 "tick split for multiwarp isnt working either"; he never had Charge on):
            // Multi Warps' Auto Charge (off by default) charges Blink by itself in a dungeon, no Charge key. Its default and
            // its legit refusal first (a PASS row on both builds), then the chains spending its bank after standing 1, 5 and
            // 30 s, his actions in the split tick, and his actions in the tick Auto Charge starts and the tick it ends.
            // A legit jar gives every one of them a PASS row of its own: Auto Charge there charges nothing (cheatOr).
            s.test("62-argrim-1126-autocharge-off-legit-absent", GrimAutoRoutesTests::caseAutoChargeOff); // runs on legit too (Scenario.legitSkip)
            s.test("62-argrim-1201-autocharge-noboss", c -> cheatOr(c, () -> caseAutoChargeBoss(c)));
            for (int sec : new int[]{1, 5, 30}) {
                s.test("62-argrim-1126-autocharge-map-" + sec + "s", c -> cheatOr(c, () -> withAutoCharge(ctxOf(c), sec * 20,
                        () -> caseMapChain(c, true, null, true))));
            }
            s.test("62-argrim-1126-autocharge-route", c -> cheatOr(c, () -> withAutoCharge(ctxOf(c), 100,
                    () -> caseChargedChain(c, true))));
            for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK)) {
                s.test("62-argrim-1126-autocharge-split-same-" + a.name().toLowerCase(Locale.ROOT), c -> cheatOr(c,
                        () -> withAutoCharge(ctxOf(c), 100, () -> caseMapChain(c, true, a, true))));
            }
            for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                    dev.testkit.gametest.SameTick.Act.CLICK, dev.testkit.gametest.SameTick.Act.TP)) {
                String an = a.name().toLowerCase(Locale.ROOT);
                s.test("62-argrim-1126-autocharge-start-same-" + an, c -> cheatOr(c, () -> caseAutoEdge(c, a, true)));
                s.test("62-argrim-1126-autocharge-end-same-" + an, c -> cheatOr(c, () -> caseAutoEdge(c, a, false)));
            }
            // mod mw-autocharge-noblink-1129 (killer560 2026-11-29: "I thought one of the multiwarp styles was supposed to work
            // without blink"; his eight Autopilot runs with the Blink card OFF never charged): Auto Charge with the Blink card
            // off banks by itself and the map path, route and Autopilot chains spend it in one tick; his own action in the
            // chain's tick and in the tick Auto Charge starts and ends; card off + Auto Charge off charges nothing; his Charge
            // key's refusal sticks and the key is not read with the card off.
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1129-noblink-map", c -> noBlink(c, 100, true, () -> caseMapChain(c, true, null)));
                s.test("62-argrim-1129-noblink-map-split", c -> noBlink(c, 100, true, () -> caseMapChain(c, true, null, true)));
                s.test("62-argrim-1129-noblink-route", c -> noBlink(c, 100, true, () -> caseChargedChain(c, false)));
                s.test("62-argrim-1129-noblink-autopilot", GrimAutoRoutesTests::caseNoBlinkAutopilot);
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1129-noblink-map-same-" + a.name().toLowerCase(Locale.ROOT),
                            c -> noBlink(c, 100, false, () -> caseMapChain(c, true, a)));
                }
                s.test("62-argrim-1129-noblink-map-same-second", c -> noBlink(c, 100, true, () -> {
                    secondChain = true;
                    try {
                        caseMapChain(c, true, null);
                    } finally {
                        secondChain = false;
                    }
                }));
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.CLICK, dev.testkit.gametest.SameTick.Act.TP)) {
                    String an = a.name().toLowerCase(Locale.ROOT);
                    s.test("62-argrim-1129-noblink-start-same-" + an, c -> cardOffOnly(() -> caseAutoEdge(c, a, true)));
                    s.test("62-argrim-1129-noblink-end-same-" + an, c -> cardOffOnly(() -> caseAutoEdge(c, a, false)));
                }
                s.test("62-argrim-1129-noblink-off", GrimAutoRoutesTests::caseNoBlinkOff);
                s.test("62-argrim-1129-noblink-refuse", GrimAutoRoutesTests::caseNoBlinkRefuse);
                // mod multiwarp-1130 (killer560 2026-11-30: "a multiwarp that needs no charged or held packets at all"): Multi
                // Warp Mode No Blink (flags Grim) sends the map path's and the route's warps in one real tick with no bank.
                // It flags by design (GrimAC Timer), so these rows MEASURE: GrimAC's lines by check are printed and noted
                // ("nobk ... GrimAC lines by check"), on default and experimental Grim, with his actions in the chain's tick.
                // Rows (literal names for the ready line): 62-argrim-1130-nobk-map-same-use, 62-argrim-1130-nobk-map-same-swap,
                // 62-argrim-1130-nobk-map-same-click, 62-argrim-1130-nobk-map-same-tp, 62-argrim-1130-autocatch-block-same-use,
                // 62-argrim-1130-autocatch-block-same-attack, 62-argrim-1130-autocatch-block-same-swap,
                // 62-argrim-1130-autocatch-block-same-click, 62-argrim-1130-autocatch-block-same-tp, 62-argrim-1130-autocatch-mobmove,
                // 62-argrim-1130-autocatch-mobdeath (and 62-argrim-1130-autocatch-block below).
                s.testExpectingFlags("62-argrim-1130-nobk-map", c -> noBlinkMw(c, () -> caseMapChain(c, true, null)));
                // mwsplit2-1203: an await already met leaves a bare node, so the chain goes through it (2 of 99 pairs in his log).
                s.testExpectingFlags("62-argrim-1203-nbawaitmet", c -> noBlinkMw(c, () -> {
                    awaitMet = true;
                    try {
                        caseChargedChain(c, false);
                    } finally {
                        awaitMet = false;
                    }
                }));
                // multiwarp-routesim-proof (his 11-30 spec): whole routes with one wait of each kind, timed Off / Blink / No Blink.
                s.testExpectingFlags("62-argrim-1212-mwproof-boom", c -> caseMwProof(c, "boom"));
                s.testExpectingFlags("62-argrim-1212-mwproof-crypt", c -> caseMwProof(c, "crypt"));
                s.testExpectingFlags("62-argrim-1212-mwproof-await", c -> caseMwProof(c, "await"));
                s.testExpectingFlags("62-argrim-1212-mwproof-secret", c -> caseMwProof(c, "secret"));
                s.testExpectingFlags("62-argrim-1212-mwproof-kill", c -> caseMwProof(c, "kill"));
                s.testExpectingFlags("62-argrim-1130-nobk-route", c -> noBlinkMw(c, () -> caseChargedChain(c, false)));
                // mwgaps-1204 (killer560 12-04: "not every auto route is multi-warped still"; his log: a path pair's last hop and an
                // etherwarp node waited a round trip before the next path node, 32 of them with a secret await met from memory):
                // the chain goes on into a PATH pair's first hop, and past a pair's last hop (its end is only an arrival).
                for (boolean ew : new boolean[]{false, true}) {
                    for (boolean met : new boolean[]{false, true}) {
                        s.testExpectingFlags("62-argrim-1204-nb" + (ew ? "ewpath" : "pathjoin") + (met ? "-met" : ""),
                                c -> noBlinkMw(c, () -> joinRun(c, ew, met, false, null)));
                    }
                    for (dev.testkit.gametest.SameTick.Act a : ew ? List.of(dev.testkit.gametest.SameTick.Act.SWAP,
                            dev.testkit.gametest.SameTick.Act.TP) : List.of(dev.testkit.gametest.SameTick.Act.USE,
                            dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.TP)) {
                        s.testExpectingFlags("62-argrim-1204-nb" + (ew ? "ewpath" : "pathjoin") + "-same-"
                                + a.name().toLowerCase(Locale.ROOT), c -> noBlinkMw(c, () -> joinRun(c, ew, true, false, a)));
                    }
                }
                s.test("62-argrim-1204-blinkpathjoin", c -> joinRun(c, false, true, true, null));
                // mwgaps-1204 / overnight-nbcap (killer560 12-03 8:15 PM: "The max no blink warps should be 10 and blink is 20"):
                // a saved Warps Per Tick of 20 acts as 10 under No Blink and 20 under Blink; the No Blink chain's wire burst is
                // 10 of 24 warps, Blink's burst never passes 20.
                s.testExpectingFlags("62-argrim-1204-nbcap", c -> noBlinkMw(c, () -> loopRun(c)));
                s.test("62-argrim-1204-blinkcap", c -> loopRun(c));
                s.test("62-argrim-1204-capcfg", GrimAutoRoutesTests::caseCapCfg);
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.testExpectingFlags("62-argrim-1130-nobk-map-same-" + a.name().toLowerCase(Locale.ROOT),
                            c -> noBlinkMw(c, a != dev.testkit.gametest.SameTick.Act.USE
                                    && a != dev.testkit.gametest.SameTick.Act.CLICK, () -> caseMapChain(c, true, a)));
                }
                s.testExpectingFlags("62-argrim-1130-nobk-map-same-second", c -> noBlinkMw(c, () -> {
                    secondChain = true;
                    try {
                        caseMapChain(c, true, null);
                    } finally {
                        secondChain = false;
                    }
                }));
                // No Blink never charges: Auto Charge switched on beside it banks nothing.
                s.test("62-argrim-1130-nobk-nocharge", GrimAutoRoutesTests::caseNoBlinkNoCharge);
                // mwnoblink-remove-1201 (killer560 12-01: "sometimes it feels like it isn't multi-warping at all"): his log had 501 PATH
                // hops and no Auto Routes burst, because only bare etherwarp nodes chained in one tick. The PATH pairs must go in
                // one tick too: No Blink (flags BadPacketsJ only) and Blink (no flag at all, the bank spent a tick a hop).
                s.testExpectingFlags("62-argrim-1201-nbpath", c -> noBlinkMw(c, () -> caseChargedPath(c, false)));
                s.test("62-argrim-1201-blinkpath", c -> caseChargedPath(c, true));
                // acloss-1203 (his 12-03 alpha runs: every multi-hop PATH node sent its first hop alone and the rest a tick later):
                // in No Blink a pair's six hops all go in ONE wire tick, the first with the rest.
                s.testExpectingFlags("62-argrim-1203-nbpath-whole", c -> noBlinkMw(c, () -> {
                    pathWhole = true;
                    try {
                        caseChargedPath(c, false);
                    } finally {
                        pathWhole = false;
                    }
                }));
                // ATTACK: the chain case keeps an interaction entity around him for his click to hit.
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.TP, dev.testkit.gametest.SameTick.Act.ATTACK)) {
                    s.testExpectingFlags("62-argrim-1203-nbpath-whole-same-" + a.name().toLowerCase(Locale.ROOT),
                            c -> noBlinkMw(c, () -> {
                                pathWhole = true;
                                chainAct = a;
                                try {
                                    caseChargedPath(c, false);
                                } finally {
                                    pathWhole = false;
                                    chainAct = null;
                                }
                            }));
                }
                // mwnoblink-1201b (killer560 12-01 23:20: "the noblink still isnt working"): in his log every Auto Routes No
                // Blink burst fired 0 warps, because a block click Secret Aura left unpaired (194 of his 426 warps) stopped the
                // chain whatever the rays. The chain must go when no ray from the landing can pair the click.
                // mwsplit-1203 (his 12-03 log: Auto Secret / Interactive Map paths and Auto Routes chains split at a block click
                // Secret Aura left unpaired, the server's last look met the floor beside a landing though no warp's own look
                // meets a block): in No Blink a use carries its own look, so the whole chain still goes in one tick.
                s.testExpectingFlags("62-argrim-1203-nbmapunpaired", c -> unpairedDownRun(c, () -> caseMapChain(c, true, null)));
                s.testExpectingFlags("62-argrim-1203-nbunpaired-down", c -> unpairedDownRun(c, () -> caseChargedChain(c, false)));
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.testExpectingFlags("62-argrim-1203-nbmapunpaired-same-" + a.name().toLowerCase(Locale.ROOT),
                            c -> unpairedDownRun(c, () -> caseMapChain(c, true, a)));
                }
                s.testExpectingFlags("62-argrim-1201-nbunpaired", c -> noBlinkMw(c, () -> {
                    unpairedClick = true;
                    try {
                        caseChargedChain(c, false);
                    } finally {
                        unpairedClick = false;
                    }
                }));
                // Auto Charge never makes automation wait on the world (his 11-30 runs: BOOM nodes 25.2 ticks after their
                // await with Auto Charge on, 3.6 off): a block change (a Superboom's wall, a crypt), a mob's move and a mob's
                // death near him must show within 6 ticks at 150 ms (4-5 is the latency itself) while Auto Charge holds a bank (about 20 on origin), GrimAC clean,
                // also with his action in the tick its held answers go.
                if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1212-mwroute-types", GrimAutoRoutesTests::caseMwRouteTypes);
                for (String kind : List.of("block", "mobmove", "mobdeath")) { // 62-argrim-1130-autocatch-block
                    s.test("62-argrim-1130-autocatch-" + kind, c -> caseAutoCatch(c, kind, null));
                }
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.CLICK, dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1130-autocatch-block-same-" + a.name().toLowerCase(Locale.ROOT),
                            c -> caseAutoCatch(c, "block", a));
                }
                // blink-autocatchup-1204: the tick-start catch-up (BlinkCharge.catchUpForAuto(true)) must not send held answers
                // after a dig/use/swap/click sent since his last move (GrimAC Post). Wire-asserted: no pong between his
                // action and the next move/tick end (GrimAC clean on both configs; the click row proves it fired). Rows: 1204-autocatch-tickstart-use, 1204-autocatch-tickstart-attack,
                // 1204-autocatch-tickstart-swap, 1204-autocatch-tickstart-click.
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.CLICK)) {
                    s.test("1204-autocatch-tickstart-" + a.name().toLowerCase(Locale.ROOT), c -> {
                        pongProof = true;
                        try {
                            caseAutoCatch(c, "block", a);
                        } finally {
                            pongProof = false;
                        }
                    });
                }
                // The use-only shape (coordinator 11-30): a chain as N use_item packets in ONE tick, each carrying its own warp's
                // look, with no rotation, movement or tick-end packet between them. Measures what GrimAC draws (lines by check,
                // an experimental check carries '*') and whether the server warps along each packet's look (every warp lands).
                s.testExpectingFlags("62-argrim-1130-useonly-chain", c -> caseUseOnly(c, ArChainMeasure.CHAIN.length));
                s.testExpectingFlags("62-argrim-1130-useonly-two", c -> caseUseOnly(c, 2));
            }
            // mod acwaits3-1122 (his 11-21 log: a charged map burst's first use became an Instant Transmission and every landing
            // after it slid one hop): with Hypixel's sneak lag on the server (a sneak counts only once a whole server tick saw
            // it), the burst must wait for a tick that already carried the sneak. Fails on a9d22cbef.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1122-mapchain-sneaklag", c -> caseMapChainSneakLag(c, null));
            // No ATTACK, as for mapchain-same-*: the burst moves him off the stand in one real tick ("his action never went in").
            if (dev.testkit.gametest.mod.Mod.isCheat()) for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                    dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.CLICK, dev.testkit.gametest.SameTick.Act.TP)) {
                s.test("62-argrim-1122-mapchain-sneaklag-same-" + a.name().toLowerCase(Locale.ROOT), c -> caseMapChainSneakLag(c, a));
            }
            s.test("62-argrim-path", GrimAutoRoutesTests::casePath);
            // mod arholds-1123: a saved hop blocked mid-flight is planned again and the floor graph's plan flies at once.
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                s.test("62-argrim-1123-holdreplan", c -> caseHoldReplan(c, null));
                s.test("62-argrim-1123-holdreplan-same-use", c -> caseHoldReplan(c, dev.testkit.gametest.SameTick.Act.USE));
                s.test("62-argrim-1123-holdreplan-same-swap", c -> caseHoldReplan(c, dev.testkit.gametest.SameTick.Act.SWAP));
                // mod arstuck-1125: his left click on a held warp sends it in its own tick, never as an attack.
                s.test("62-argrim-1125-heldclick", GrimAutoRoutesTests::caseHeldClick);
                // mod arstall-1202: a warp over a chunk the client was never sent goes at once. In the -stand row the chunk he
                // stands in is missing too: no gravity there, or his client falls through the floor it does not have.
                s.test("62-argrim-1202-unseen", c -> caseUnseenChunk(c, null, false, false));
                s.test("62-argrim-1202-unseen-stand", c -> caseUnseenChunk(c, null, false, true));
                s.test("62-argrim-1202-unseen-same-use", c -> caseUnseenChunk(c, dev.testkit.gametest.SameTick.Act.USE, false, false));
                s.test("62-argrim-1202-unseen-same-swap", c -> caseUnseenChunk(c, dev.testkit.gametest.SameTick.Act.SWAP, false, false));
                s.test("62-argrim-1202-unseen-same-attack", c -> caseUnseenChunk(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, false));
                s.test("62-argrim-1202-unseen-same-open_click", c -> caseUnseenChunk(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, false));
                s.test("62-argrim-1202-unseen-same-tp", c -> caseUnseenChunk(c, dev.testkit.gametest.SameTick.Act.TP, true, false));
                s.test("62-argrim-1202-unseen-same-again", c -> caseUnseenChunk(c, null, true, false));
            }
            // mod ar-obvious-only (2026-10-11): legit mode exists only in -PtestingBuild jars.
            if (SimAutoRoutesTests.legitSelectable()) {
                s.test("62-argrim-legit", GrimAutoRoutesTests::caseLegit);
            } else {
                s.shelved("62-argrim-legit", SimAutoRoutesTests.LEGIT_ONLY_TESTING, GrimAutoRoutesTests::caseLegit);
            }
            s.test("62-argrim-hand", GrimAutoRoutesTests::caseHand);
            s.test("62-argrim-1016-auraawait", GrimAutoRoutesTests::caseAuraAwait); // aura-await-only-1016
            // arhandback2-1116: the real Secret Aura hands the body back on the await warp's firing tick (stick held: the warp
            // swaps then) and its click leaves a PacketOrderE window (AOTV held); plus his own actions in those ticks.
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                // ap-solo293-1122: an await node's chest the aura must turn for, whose middle-aim enters its cube past 4.5.
                s.test("62-argrim-1122-auraturnreach", c -> caseAuraHandBack(c, true, null, true));
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1122-same-auraturnreach-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseAuraHandBack(c, true, a, true));
                }
                s.test("62-argrim-1116-ar-handback", c -> caseAuraHandBack(c, true, null));
                s.test("62-argrim-1116-ar-ordere", c -> caseAuraHandBack(c, false, null));
                // tl1127-await-confirm: the sneak goes in the click tick, so the warp goes on the click-gap tick itself.
                s.test("62-argrim-1127-ar-await-sneak", GrimAutoRoutesTests::caseAwaitSneak);
                // ar-confirm-1129: Secret Aura on before the landing; its click no longer waits out Click Cooldown in range.
                s.test("62-argrim-1129-await-click", c -> caseAwaitClick(c, false, null, 250));
                s.test("62-argrim-1129-his100-await-click", c -> caseAwaitClick(c, false, null, 100)); // his Click Cooldown
                s.test("62-argrim-1129-stick-await-click", c -> caseAwaitClick(c, true, null, 250));
                // arwarp20-1202: the body turns in the landing's tick, the click goes the next (two or three ticks before).
                s.test("62-argrim-1202-await-look", c -> awaitLook(false, () -> caseAwaitClick(c, true, null, 250)));
                s.test("62-argrim-1202-await-look-warped", c -> awaitLook(true, () -> caseAwaitClick(c, false, null, 250)));
                // No USE row: the warp leaves the Aspect of the Void in his hand, so his use would be a warp of his own (the
                // 1129-same-await-click-use row turns ahead too, with a stick).
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.SWAP,
                        dev.testkit.gametest.SameTick.Act.OPEN_CLICK, dev.testkit.gametest.SameTick.Act.ATTACK,
                        dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1202-same-await-warped-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> awaitLook(true, () -> caseAwaitClick(c, false, a, 250)));
                }
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.TP,
                        dev.testkit.gametest.SameTick.Act.USE_CLICK)) { // useclick: twoautos-rest-1203, a first-send warp
                    s.test("62-argrim-1129-same-await-click-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseAwaitClick(c, true, a, 250));
                }
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        dev.testkit.gametest.SameTick.Act.ATTACK, dev.testkit.gametest.SameTick.Act.TP,
                        dev.testkit.gametest.SameTick.Act.USE_CLICK)) {
                    String n = a.name().toLowerCase(Locale.ROOT).replace("_", "");
                    // "same-" first, so the scenario 62-argrim-1116-ar-handback selects the plain case alone
                    s.test("62-argrim-1116-ar-same-handback-" + n, c -> caseAuraHandBack(c, true, a));
                    if (a != dev.testkit.gametest.SameTick.Act.USE && a != dev.testkit.gametest.SameTick.Act.USE_CLICK) { // his use with the AOTV in hand is his own warp
                        s.test("62-argrim-1116-ar-same-ordere-" + n, c -> caseAuraHandBack(c, false, a));
                    }
                }
                s.test("62-argrim-1116-ar-same-ordere-second", GrimAutoRoutesTests::caseAuraHandBackSecond); // arsneak-1116
                s.test("62-argrim-1202-awaitbat", GrimAutoRoutesTests::caseAwaitBatRace); // awaitbat-1202
            }
            // grimgapB-1105: his use / attack / hotbar swap in the same server tick as Secret Aura's lever clicks.
            for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{
                    dev.testkit.gametest.SameTick.Act.USE, dev.testkit.gametest.SameTick.Act.ATTACK,
                    dev.testkit.gametest.SameTick.Act.SWAP}) {
                s.test("62-argrim-1105-same-secretaura-" + a.name().toLowerCase(Locale.ROOT), c -> caseSecretAuraSame(c, a));
                s.test("62-argrim-1117-secretcd50-" + a.name().toLowerCase(Locale.ROOT), c -> caseSecretAuraSame(c, a, 50));
            }
            s.test("62-argrim-crypt", GrimAutoRoutesTests::caseCrypt);
            s.test("62-argrim-1015-cryptaim", GrimAutoRoutesTests::caseCryptAim); // crypt-aim-1015
            // mineslever-1202 (written out for a ready line's preflight): 62-argrim-1202-cryptlever,
            // 62-argrim-1202-cryptlever-same-useclick, 62-argrim-1202-cryptlever-same-dig, 62-argrim-1202-cryptlever-same-swap,
            // 62-argrim-1202-cryptlever-same-openclick, 62-argrim-1202-cryptlever-same-tp, 62-argrim-1202-cryptlever-second,
            // 62-argrim-1202-cryptlever-chest, 62-argrim-1202-cryptlever-skull
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                for (Object[] lc : new Object[][]{{"", "lever", null}, {"-same-useclick", "lever", dev.testkit.gametest.SameTick.Act.USE_CLICK},
                        {"-same-dig", "lever", dev.testkit.gametest.SameTick.Act.DIG}, {"-same-swap", "lever", dev.testkit.gametest.SameTick.Act.SWAP},
                        {"-same-openclick", "lever", dev.testkit.gametest.SameTick.Act.OPEN_CLICK}, {"-same-tp", "lever", dev.testkit.gametest.SameTick.Act.TP},
                        {"-second", "lever", null}, {"-chest", "chest", null}, {"-skull", "player_head", null}}) {
                    s.test("62-argrim-1202-cryptlever" + lc[0], c -> caseCryptLeverGrim(c, (String) lc[1],
                            (dev.testkit.gametest.SameTick.Act) lc[2], "-second".equals(lc[0])));
                }
            }
            s.test("62-argrim-1122-steporder", c -> caseStepOrder(c, null)); // arorder-check-1122
            s.test("62-argrim-1122-steporder-same-use", c -> caseStepOrder(c, dev.testkit.gametest.SameTick.Act.USE));
            s.test("62-argrim-1122-steporder-same-swap", c -> caseStepOrder(c, dev.testkit.gametest.SameTick.Act.SWAP));
            s.test("62-argrim-1121-batpresent", c -> caseBatPresent(c, null)); // batnode-spawned-1121
            s.test("62-argrim-1121-batpresent-same-use", c -> caseBatPresent(c, dev.testkit.gametest.SameTick.Act.USE));
            s.test("62-argrim-1121-batpresent-same-swap", c -> caseBatPresent(c, dev.testkit.gametest.SameTick.Act.SWAP));
            // arweapon-both-1201: Bat Weapon Both on a 100-health bat inside / outside the Hyperion blast; his own actions in the node tick
            s.test("62-argrim-1201-both-hype", c -> caseBatBoth(c, null, true));
            s.test("62-argrim-1201-both-hype-same-use", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.USE, true));
            s.test("62-argrim-1201-both-hype-same-attack", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.ATTACK, true));
            s.test("62-argrim-1201-both-hype-same-swap", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.SWAP, true));
            s.test("62-argrim-1201-both-hype-same-tp", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.TP, true));
            s.test("62-argrim-1201-both-sceptre", c -> caseBatBoth(c, null, false));
            s.test("62-argrim-1201-both-sceptre-same-use", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1201-both-sceptre-same-attack", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1201-both-sceptre-same-swap", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1201-both-sceptre-same-tp", c -> caseBatBoth(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-mimic", GrimAutoRoutesTests::caseMimic);
            s.test("62-argrim-1115-armaster-onetry", GrimAutoRoutesTests::caseArmasterOneTry); // armaster-1115
            s.test("62-argrim-1115-armaster-skip", GrimAutoRoutesTests::caseArmasterSkip); // armaster-1115
            s.test("62-argrim-1115-armaster-normal", GrimAutoRoutesTests::caseArmasterNormal); // armaster-1115
            s.test("62-argrim-1115-armaster-mimic-skip", GrimAutoRoutesTests::caseArmasterMimicSkip); // armaster-1115
            s.test("62-argrim-1115-armaster-save", GrimAutoRoutesTests::caseArmasterSave); // armaster-1115
            s.test("62-argrim-1017-mimicaim", GrimAutoRoutesTests::caseMimicAim); // ar-bridges-bat-1017
            // killmimic-both-1203: Kill Mimic "Both" (Hyperion, then the Spirit Sceptre on a mimic the Hyperion did not kill)
            for (Object[] kb : new Object[][]{{"", null}, {"-same-use", dev.testkit.gametest.SameTick.Act.USE},
                    {"-same-attack", dev.testkit.gametest.SameTick.Act.ATTACK}, {"-same-swap", dev.testkit.gametest.SameTick.Act.SWAP},
                    {"-same-tp", dev.testkit.gametest.SameTick.Act.TP}}) {
                dev.testkit.gametest.SameTick.Act kact = (dev.testkit.gametest.SameTick.Act) kb[1];
                s.test("62-argrim-1203-mimicboth" + kb[0], c -> caseMimicBoth(c, true, kact));
            }
            s.test("62-argrim-1203-mimicboth-sceptreonly", c -> caseMimicBoth(c, false, null));
            s.test("62-argrim-1206-mimic-noroutes", GrimAutoRoutesTests::caseMimicNoRoutes); // archmimic-1206
            s.test("62-argrim-autoclear", GrimAutoRoutesTests::caseAutoClear);
            s.test("62-argrim-1020-autoclearaura", GrimAutoRoutesTests::caseAutoClearAura); // mod ac-aura-memory-1020
            s.test("62-argrim-1020-acbat", GrimAutoRoutesTests::caseAutoClearBat); // ac-1020
            // sceptre-onetap-seen-bat-1127: the Spirit Sceptre cast with his own action (or a second clearRoom) in the same ticks
            s.test("62-argrim-1127-same-acbat-use", c -> caseAutoClearBat(c, dev.testkit.gametest.SameTick.Act.USE, false));
            s.test("62-argrim-1127-same-acbat-openclick", c -> caseAutoClearBat(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
            s.test("62-argrim-1127-same-acbat-attack", c -> caseAutoClearBat(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
            s.test("62-argrim-1127-same-acbat-swap", c -> caseAutoClearBat(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
            s.test("62-argrim-1127-same-acbat-tp", c -> caseAutoClearBat(c, dev.testkit.gametest.SameTick.Act.TP, false));
            s.test("62-argrim-1127-same-acbat-second", c -> caseAutoClearBat(c, null, true));
            // achype-1117: Wither Impact across (one cast for two mobs) and the cast chain, alone and with his own action
            // in the same server ticks; "second" starts clearRoom again mid-run. Cheat only (Auto Clear).
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                // ac-weapon-both-1129: Clear Weapon Both's swap to the Spirit Sceptre (and back to the Hyperion) with his
                // own action in the same ticks; "second" starts clearRoom again as the first Both swap goes.
                s.test("62-argrim-1129-acboth", c -> caseAutoClearBoth(c, null, false));
                s.test("62-argrim-1129-same-acboth-use", c -> caseAutoClearBoth(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1129-same-acboth-openclick", c -> caseAutoClearBoth(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1129-same-acboth-attack", c -> caseAutoClearBoth(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1129-same-acboth-swap", c -> caseAutoClearBoth(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1129-same-acboth-tp", c -> caseAutoClearBoth(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1129-same-acboth-second", c -> caseAutoClearBoth(c, null, true));
                // achype4-1117: his action in the ticks of the landing pre-aim (swap + straight-down turn in flight).
                for (dev.testkit.gametest.SameTick.Act a : List.of(dev.testkit.gametest.SameTick.Act.USE,
                        dev.testkit.gametest.SameTick.Act.OPEN_CLICK, dev.testkit.gametest.SameTick.Act.ATTACK,
                        dev.testkit.gametest.SameTick.Act.SWAP, dev.testkit.gametest.SameTick.Act.TP)) {
                    s.test("62-argrim-1117-same-acland-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""),
                            c -> caseAutoClear(c, a, false));
                }
                s.test("62-argrim-1117-same-acland-second", c -> caseAutoClear(c, null, true));
                s.test("62-argrim-1117-achype", c -> caseAutoClearHype(c, null, false));
                // Names written out whole: the train's preflight looks each listed case up by its literal name.
                s.test("62-argrim-1117-same-achype-use", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.USE, false));
                s.test("62-argrim-1117-same-achype-openclick", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1117-same-achype-attack", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1117-same-achype-swap", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1117-same-achype-tp", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1117-same-achype-second", c -> caseAutoClearHype(c, null, true));
                // The chain layout: a zombie beside him and a pair 4 either side of the line 11 on (its own plan group): the
                // casts chain with no etherwarp. His action goes in the same ticks as those chain casts.
                s.test("62-argrim-1117-chain", c -> caseAutoClearHype(c, null, false, true));
                // Right after the plain chain row: the chain is taken only where it is the cheaper link, and the prices Auto Clear
                // has learned by the later rows (his swaps and teleports in the same ticks) can tip a close choice to the trip.
                s.test("62-argrim-1117-same-chain-second", c -> caseAutoClearHype(c, null, true, true));
                s.test("62-argrim-1117-same-chain-use", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.USE, false, true));
                s.test("62-argrim-1117-same-chain-openclick", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, true));
                s.test("62-argrim-1117-same-chain-attack", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, true));
                s.test("62-argrim-1117-same-chain-swap", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.SWAP, false, true));
                s.test("62-argrim-1117-same-chain-tp", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.TP, false, true));
                // ackilllogic-1122: the room kill plan's own casts across and etherwarps (four mobs in the arena's corners:
                // 62-argrim-1122-planprobe found the plan beats the old choice there), his action armed by the plan line so
                // it goes in the ticks of the plan's steps; second = clearRoom again in a plan cast's own tick.
                s.test("62-argrim-1122-plan", c -> caseAutoClearHype(c, null, false, false, true));
                s.test("62-argrim-1122-same-plan-second", c -> caseAutoClearHype(c, null, true, false, true));
                // Names written out whole: the train's preflight looks each listed case up by its literal name.
                // His right click is USE_CLICK (pressed between ticks, sent on the tick's own pick): the bare USE before the pick
                // followed by Auto Clear's block click was a PacketOrderN no vanilla client sends (argrim-planuse-exp-1125).
                s.test("62-argrim-1122-same-plan-use", GrimAutoRoutesTests::planUseRow);
                s.test("62-argrim-1122-same-plan-openclick", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, false, true));
                s.test("62-argrim-1122-same-plan-attack", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, false, true));
                s.test("62-argrim-1122-same-plan-swap", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.SWAP, false, false, true));
                s.test("62-argrim-1122-same-plan-tp", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.TP, false, false, true));
                // acoptimal-next4-1125-fix2: the server moves him off the plan when its etherwarp lands (as his own Hyperion
                // click does); the plan is planned again from there and acts again, Grim clean.
                s.test("62-argrim-1125-plan-moved", c -> {
                    acPlanShove = true;
                    try {
                        caseAutoClearHype(c, null, false, false, true);
                    } finally {
                        acPlanShove = false;
                    }
                });
                // The same corner layout with his container click armed by Auto Clear's first etherwarp line instead of the
                // plan's: runs on a jar without the plan too (an origin jar shows whether a flag there is the plan's).
                s.test("62-argrim-1122-trip-openclick", c -> caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK,
                        false, false, true, "[AutoClear] etherwarp toward"));
                // tl1127-trip-firstuse: every search hands back late (ClearExecutor.testLateSearch), so each trip's sneak goes
                // down while the planner works and its first warp goes from the next START with its swap; his action is armed
                // by the trip's line so it lands in those ticks. Names written out whole for the train's preflight.
                s.test("62-argrim-1127-same-latesearch-use", c -> caseLateSearch(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1127-same-latesearch-openclick", c -> caseLateSearch(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1127-same-latesearch-attack", c -> caseLateSearch(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1127-same-latesearch-swap", c -> caseLateSearch(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1127-same-latesearch-tp", c -> caseLateSearch(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1127-same-latesearch-second", c -> caseLateSearch(c, null, true));
                // tl1127-sneak-after-impact: the room's last cast in place holds the sneak for the trip out (and the next
                // decision is made in the END that ended Auto Secret's step); his action lands in those ticks.
                s.test("62-argrim-1127-same-lastcast-openclick", c -> caseLastCast(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1127-same-lastcast-attack", c -> caseLastCast(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1127-same-lastcast-swap", c -> caseLastCast(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1127-same-lastcast-tp", c -> caseLastCast(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1127-same-lastcast-second", c -> caseLastCast(c, null, true));
                // ac-cast-ahead-1128: the trip row at 150 ms, where the Wither Impact in place goes out on the trip's predicted
                // last landing a tick after the last warp, ahead of the landing's answer; his action lands in those ticks. The
                // stall row freezes the connection 900 ms as the first trip starts.
                s.test("62-argrim-1128-castahead", c -> caseCastAhead(c, null, false, false));
                s.test("62-argrim-1128-same-castahead-use", c -> caseCastAhead(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false, false));
                s.test("62-argrim-1128-same-castahead-openclick", c -> caseCastAhead(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, false));
                s.test("62-argrim-1128-same-castahead-attack", c -> caseCastAhead(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, false));
                s.test("62-argrim-1128-same-castahead-swap", c -> caseCastAhead(c, dev.testkit.gametest.SameTick.Act.SWAP, false, false));
                s.test("62-argrim-1128-same-castahead-tp", c -> caseCastAhead(c, dev.testkit.gametest.SameTick.Act.TP, false, false));
                s.test("62-argrim-1128-same-castahead-second", c -> caseCastAhead(c, null, true, false));
                s.test("62-argrim-1128-castahead-stall", c -> caseCastAhead(c, null, false, true));
                s.test("62-argrim-1127-same-decide-use", c -> caseDecideTick(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1127-same-decide-swap", c -> caseDecideTick(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1127-same-decide-tp", c -> caseDecideTick(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1127-same-decide-second", c -> caseDecideTick(c, null, true));
                // rlfc-noway-b: Auto Secret sealed in a cell (no way out), the server opens it, and the first warp out goes
                // on that block change instead of after the settle - with his own action in those ticks.
                s.test("62-argrim-1128-same-noway-use", c -> caseNoWay(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1128-same-noway-attack", c -> caseNoWay(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1128-same-noway-swap", c -> caseNoWay(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1128-same-noway-openclick", c -> caseNoWay(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1128-same-noway-tp", c -> caseNoWay(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1128-same-noway-second", c -> caseNoWay(c, null, true));
                // ap-blood-melon-1129: he stands in a fence post's block (no warp leaves it); Auto Secret walks out and the
                // trip goes the tick he stands open - with his own action in those ticks.
                s.test("62-argrim-1129-walkout", c -> caseWalkOut(c, null, false));
                s.test("62-argrim-1129-same-walkout-use", c -> caseWalkOut(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1129-same-walkout-attack", c -> caseWalkOut(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1129-same-walkout-swap", c -> caseWalkOut(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1129-same-walkout-second", c -> caseWalkOut(c, null, true));
                s.test("62-argrim-1201-pocket-breaker", c -> casePocket(c, true, null));
                s.test("62-argrim-1201-pocket-boom", c -> casePocket(c, false, null));
                s.test("62-argrim-1201-same-pocket-use", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.USE_CLICK));
                s.test("62-argrim-1201-same-pocket-attack", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.ATTACK));
                s.test("62-argrim-1201-same-pocket-swap", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.SWAP));
                // buttons-strand-1202: the thin spot is at the far end, out of reach - a warp onto the stand by it, then the dig.
                s.test("62-argrim-1202-hall", c -> casePocket(c, true, null, true));
                s.test("62-argrim-1202-same-hall-use", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.USE_CLICK, true));
                s.test("62-argrim-1202-same-hall-attack", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.ATTACK, true));
                s.test("62-argrim-1202-same-hall-swap", c -> casePocket(c, true, dev.testkit.gametest.SameTick.Act.SWAP, true));
                // boomwall-1203: a start node shut in by a cracked-brick wall - the Superboom, with his action in the same ticks.
                s.test("62-argrim-1203-wall", c -> caseWall(c, null, false));
                s.test("62-argrim-1203-wall-same-use", c -> caseWall(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1203-wall-same-click", c -> caseWall(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false));
                s.test("62-argrim-1203-wall-same-attack", c -> caseWall(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1203-wall-same-swap", c -> caseWall(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1203-wall-same-tp", c -> caseWall(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1203-wall-second", c -> caseWall(c, null, true));
                s.test("62-argrim-1130-fence-attack", c -> caseWalkOut(c, dev.testkit.gametest.SameTick.Act.ATTACK, false, true));
                // landcast-1201: Start On Predicted Landing - the route starts on the start-node trip's last warp, ahead of its answer.
                s.test("62-argrim-1201-landstart", c -> caseLandStart(c, null, false));
                s.test("62-argrim-1201-same-landstart-use", c -> caseLandStart(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1201-same-landstart-attack", c -> caseLandStart(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1201-same-landstart-swap", c -> caseLandStart(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1201-same-landstart-second", c -> caseLandStart(c, null, true));
                // His container click while Auto Clear WALKS (every etherwarp trip priced out, as after failed trips): the
                // server must not hear the walk's keys or sprint with the click (MultiActionsC; lane1125-0321 drew it on the
                // trip row's walks after two failed trips, acoptimal-next2-1125b).
                s.test("62-argrim-1125-walk-openclick", c -> {
                    long w0 = c.ctx().computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                            "com.killer560.hub.pathfinding.ShortWalk", "walksStarted")).longValue());
                    acTripPrice = 300;
                    try {
                        caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.OPEN_CLICK, false, false, true, "- walking (");
                    } finally {
                        acTripPrice = 0;
                    }
                    long walks = c.ctx().computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                            "com.killer560.hub.pathfinding.ShortWalk", "walksStarted")).longValue()) - w0;
                    c.note("Auto Clear walks " + walks);
                    check(walks > 0, "Auto Clear never walked (the walk row tested nothing)");
                });
                // acwalk-vs-hype-1126: while Auto Clear walks to a mob it now takes the Hyperion in hand and looks down for the
                // cast (a swap and a turn inside the walk); his own actions land in those walk ticks, and a second clear.
                s.test("62-argrim-1126-walk-use", c -> caseAcWalk(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false));
                s.test("62-argrim-1126-walk-attack", c -> caseAcWalk(c, dev.testkit.gametest.SameTick.Act.ATTACK, false));
                s.test("62-argrim-1126-walk-swap", c -> caseAcWalk(c, dev.testkit.gametest.SameTick.Act.SWAP, false));
                s.test("62-argrim-1126-walk-tp", c -> caseAcWalk(c, dev.testkit.gametest.SameTick.Act.TP, false));
                s.test("62-argrim-1126-walk-second", c -> caseAcWalk(c, null, true));
                s.test("62-argrim-1122-planprobe", GrimAutoRoutesTests::casePlanProbe);
                // acnohype-1125: the server rewrites the Hyperion's slot with another item until Auto Clear reaches for it, and
                // for 3 ticks more (as GrimAC's resync of a refused block click did in f2-q1-def-2); Auto Clear waits for it
                // instead of stopping (an origin jar stops: "no Hyperion in the hotbar").
                s.test("62-argrim-1125-hype-resync", c -> {
                    acResync = true;
                    try {
                        caseAutoClearHype(c, null, false, false, false);
                    } finally {
                        acResync = false;
                    }
                });
            }
            // simmobs2-1101 (mod doc-adm-sim-1101): a sleeping Fel woken by an etherwarp, and by the forced walk after a setback;
            // a dropped Wither Key fetched by an etherwarp trip, and by the forced walk after a setback.
            s.test("62-argrim-1102-acfel", c -> caseAutoClearFel(c, false));
            s.test("62-argrim-1102-acfelwalk", c -> caseAutoClearFel(c, true));
            s.test("62-argrim-1102-ackey", c -> caseAutoClearKey(c, false));
            s.test("62-argrim-1102-ackeywalk", c -> caseAutoClearKey(c, true));
            // ac-stray-traphold-1204: the trap room walk-out is the key room walk (ShortWalk, phase WALK) started from a trap room;
            // his use, attack and hotbar swap land in the walk's ticks, on both Grim configs.
            s.test("62-argrim-1204-keywalk-same-use", c -> caseAutoClearKey(c, true, dev.testkit.gametest.SameTick.Act.USE));
            s.test("62-argrim-1204-keywalk-same-attack", c -> caseAutoClearKey(c, true, dev.testkit.gametest.SameTick.Act.ATTACK));
            s.test("62-argrim-1204-keywalk-same-swap", c -> caseAutoClearKey(c, true, dev.testkit.gametest.SameTick.Act.SWAP));
            // 62-argrim-1020-battest removed: the Bat Test (/test) was dropped (mod cmdclean-1101, killer560 2026-11-01).
            // The Interactive Map's own executor (livemap/autoclear/ClearExecutor), last: a map warp or a Go To sets the
            // map-arrival interlock (only a START node arms afterwards) and Go To leaves edit mode on.
            // Auto Secret (mod auto-secret): drives the same map warp and route; before imwarp, after the AR cases.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-autosecret", c -> caseAutoSecret(c, false));
            // Dungeon Autopilot (mod dungeon-autopilot): the same room through the planner - Solo, nothing but the route.
            s.test("62-argrim-autopilot", c -> caseAutoSecret(c, true));
            // grim-post-autopilot-1016: started by his key (END_CLIENT_TICK) with a non-AOTV slot held and the first trip
            // already in TripCache, so the trip runs precomputed and its AOTV swap is the one under test.
            s.test("62-argrim-1016-autosecret-key", c -> caseAutoSecret(c, false, true));
            s.test("62-argrim-1016-autopilot-key", c -> caseAutoSecret(c, true, true));
            s.test("62-argrim-1016-oneuse", GrimAutoRoutesTests::caseOneUsePerTick); // grim-autopilot-flag-1016
            // apmenu-1121: Dungeons Autopilot's one Toggle Keybind starts each Mode (the run acts) and stops it; Disable After
            // Blood Rush switches it off once the rush is done (Door on the arena: no blood door, so the rush ends at once).
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1121-apmenu-modes", GrimAutoRoutesTests::caseApMenuModes);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1121-apmenu-disable", GrimAutoRoutesTests::caseApMenuDisable);
            // autosecret-bloodfirst-1017: Auto Secret with Secret Blood First = Door Camp on the arena (no blood door on
            // its map): it says so, secrets meanwhile, and sends exactly what the plain run does.
            s.test("62-argrim-1017-autosecret-bloodfirst", GrimAutoRoutesTests::caseAutoSecretBloodFirst);
            // acplan-1020: Auto Secret's Fastest Total - the route, then the room's clear in the same visit.
            s.test("62-argrim-1020-clearhere", GrimAutoRoutesTests::caseClearHere);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-imwarp", c -> caseMapWarp(c, false));
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-imwarp-run", c -> caseMapWarp(c, true));
            s.test("62-argrim-goto", GrimAutoRoutesTests::caseGoTo);
            // imap-zpew-1026 (killer560, 2026-10-27): Zero Ping Etherwarp's Works For list - each sender's hops predicted
            // with its switch on, none with it off, the others unaffected, nothing with ZPEW off.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1027-zpew-map", GrimAutoRoutesTests::caseZpewMap);
            // argrim-origin-fails-1125: the route loaded while he stands on its START node, then the server moves him away
            // (a leap, a /warp - here the testkit's tp) while the node's etherwarp still waits for the sneak.
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1125-tp-armed", GrimAutoRoutesTests::caseTpArmed);
            s.testExpectingFlags("62-argrim-1125-tp-walk-control", GrimAutoRoutesTests::caseTpWalkControl);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1027-zpew-routes", GrimAutoRoutesTests::caseZpewRoutes);
            if (dev.testkit.gametest.mod.Mod.isCheat()) s.test("62-argrim-1027-zpew-secret", GrimAutoRoutesTests::caseZpewSecret);
            // autocrypt-grim-1205: the tomb step an Auto Crypt pick hands over to, with his own action in its ticks.
            for (String a : new String[]{"idle", "use", "click", "attack", "swap", "tp", "again"}) {
                s.test("62-argrim-1205-accrypt-same-" + a, c -> caseAcCrypt(c, a));
            }
            // midas-1020: pastes King Midas over the session's room, so it goes last.
            s.test("62-argrim-1020-midas", GrimAutoRoutesTests::caseMidas);
            teardown(ctx);
        });
    }

    private static void setup(ClientGameTestContext ctx, Session s) {
        session = s;
        // Grim is live BEFORE anything runs (the session proves it again at the end).
        s.scenario().assertDetectorWorks();
        LogTap.install();
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            throw new AssertionError("needs his real rooms and room database (Mod Only Test instance)");
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.set(ar, "setInteractDelayTicks", 2);
            ModUnderTest.set(ar, "setChatFeedback", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"),
                    "setSecretAuraEnabled", false);
            // Every other feature that clicks a secret on its own, whatever an earlier scenario in this client left on:
            // a Secret Triggerbot left on by 62-full-block-reach clicked these cases' levers as the legit route turned
            // the crosshair onto them, so each lever was flipped twice (sharded run, 2026-10-07).
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.secrettrigger.SecretTriggerbotConfig"),
                    "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.leveraura.LeverAuraConfig"), "setEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            ModUnderTest.set(ModUnderTest.config(DX_CONFIG), "setBreakerAuraEnabled", false);
            ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true);
        });
        Hx hx = s.hx();
        hx.call("dungeon.abilities", "enabled", true);
        s.server().command("gamemode survival @p");
        s.server().command("effect give @p minecraft:haste 99999 4 true");

        // ---- a real room the live map identifies by itself ----
        List<String> candidates = candidateRooms(ctx);
        String found = null;
        for (String name : candidates.subList(0, Math.min(8, candidates.size()))) {
            JsonObject result = paste(ctx, hx, name);
            println("pasted \"" + name + "\": " + result);
            // A 3x3 pad beside the center column (never on it: that column IS the room's identity) to stand on.
            List<String> pad = new ArrayList<>();
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = 2; dz <= 4; dz++) {
                    pad.add((CENTRE + dx) + " " + (F - 1) + " " + (CENTRE + dz) + " minecraft:stone");
                    pad.add((CENTRE + dx) + " " + F + " " + (CENTRE + dz) + " minecraft:air");
                    pad.add((CENTRE + dx) + " " + (F + 1) + " " + (CENTRE + dz) + " minecraft:air");
                }
            }
            hx.call("dungeon.blocks", "blocks", pad);
            hx.call("dungeon.tp", "x", CENTRE + 0.5, "y", (double) F, "z", CENTRE + 3.5, "yaw", 0f, "pitch", 0f);
            if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState",
                    "isInDungeon"))) {
                // The Catacombs sidebar only once he stands in the room: the world spawn (about 0,68,0) is inside F7's
                // boss box, and entering the dungeon there latches "boss room" and switches room matching off - which
                // is how run 6 failed to identify any of eight rooms.
                ctx.waitTicks(10);
                hx.sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
                ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState",
                        "isInDungeon"), 400);
            }
            boolean known = waitFor(ctx, 300, () -> name.equals(ctx.computeOnClient(mc -> {
                Object f = ModUnderTest.staticCall(FRAME, "current");
                return f == null ? null : (String) ModUnderTest.call(f, "roomName", new Class<?>[]{}, new Object[]{});
            })));
            println("live map on \"" + name + "\": " + (known ? "identified, frame " + frameString(ctx)
                    : "NOT identified (frame " + frameString(ctx) + ")"));
            if (known) {
                found = name;
                break;
            }
        }
        if (found == null) {
            throw new AssertionError("no pasted room was identified by the live map's world scan - Auto Routes cannot "
                    + "run without a room frame, so nothing below would mean anything");
        }
        room = found;
        giveHotbar(ctx, hx, s);
        println("room under test: " + room + ", frame " + frameString(ctx) + ", arena feet y " + F);
    }

    /** Every 1x1 room of his library with secrets that is not a puzzle/trap/blood/entrance/fairy room, in order. */
    @SuppressWarnings("unchecked")
    private static List<String> candidateRooms(ClientGameTestContext ctx) {
        Map<String, JsonObject> db = new HashMap<>();
        try {
            Path file = ModUnderTest.modConfig("killer560smod-roomdata").resolve("rooms-modern.json");
            for (JsonElement e : JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonArray()) {
                db.put(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject());
            }
        } catch (Exception e) {
            throw new AssertionError("could not read the room database: " + e);
        }
        List<String> names = ctx.computeOnClient(mc -> new ArrayList<>((List<String>) ModUnderTest.staticCall(ROOM_LIBRARY,
                "names")));
        List<String> out = new ArrayList<>();
        for (String n : names) {
            JsonObject o = db.get(n);
            if (o == null) {
                continue;
            }
            String type = o.has("type") ? o.get("type").getAsString().toUpperCase(Locale.ROOT) : "";
            int secrets = o.has("secrets") ? o.get("secrets").getAsInt() : 0;
            if (secrets < 1 || type.equals("PUZZLE") || type.equals("TRAP") || type.equals("BLOOD")
                    || type.equals("ENTRANCE") || type.equals("FAIRY") || n.contains("Maze") || n.contains("Trap")) {
                continue;
            }
            int[] size = ctx.computeOnClient(mc -> {
                Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{n});
                try {
                    return new int[]{r.getClass().getField("sizeX").getInt(r), r.getClass().getField("sizeZ").getInt(r)};
                } catch (ReflectiveOperationException e) {
                    return new int[]{999, 999};
                }
            });
            if (size[0] <= 33 && size[1] <= 33) {
                out.add(n);
            }
        }
        println(out.size() + " candidate 1x1 room(s): " + out.subList(0, Math.min(10, out.size())));
        return out;
    }

    /** Ships one captured room to the server's {@code dungeon.paste}. */
    @SuppressWarnings("unchecked")
    private static JsonObject paste(ClientGameTestContext ctx, Hx hx, String name) {
        JsonObject args = ctx.computeOnClient(mc -> {
            Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{name});
            try {
                Class<?> c = r.getClass();
                // Since mod fps-sim-1015 a room may hold one byte per block; blockArray() is the short form either way.
                short[] blocks;
                try {
                    blocks = (short[]) c.getMethod("blockArray").invoke(r);
                } catch (NoSuchMethodException old) {
                    blocks = (short[]) c.getField("blocks").get(r);
                }
                byte[] raw = new byte[blocks.length * 2];
                for (int i = 0; i < blocks.length; i++) {
                    raw[i * 2] = (byte) (blocks[i] >> 8);
                    raw[i * 2 + 1] = (byte) blocks[i];
                }
                JsonObject a = new JsonObject();
                a.addProperty("sizeX", c.getField("sizeX").getInt(r));
                a.addProperty("sizeZ", c.getField("sizeZ").getInt(r));
                a.addProperty("minY", c.getField("minY").getInt(r));
                a.addProperty("maxY", c.getField("maxY").getInt(r));
                a.addProperty("margin", c.getField("margin").getInt(r));
                a.addProperty("cellX", CELL);
                a.addProperty("cellZ", CELL);
                JsonArray palette = new JsonArray();
                for (String p : (List<String>) c.getField("palette").get(r)) {
                    palette.add(p);
                }
                a.add("palette", palette);
                a.addProperty("blocks", java.util.Base64.getEncoder().encodeToString(raw));
                return a;
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        return hx.call("dungeon.paste", args).getAsJsonObject();
    }

    /** AOTV slot 0 (ethermerged, 4 tuners), Superboom slot 1, Dungeon Breaker slot 2 (Efficiency V), empty slot 3. */
    private static void giveHotbar(ClientGameTestContext ctx, Hx hx, Session s) {
        hx.give(0, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},"
                + "unbreakable={}]");
        hx.call("give", "slot", 1, "count", 64, "stack", "minecraft:tnt[custom_data={id:\"SUPERBOOM_TNT\"}]");
        hx.give(2, "minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={},"
                + "lore=[{text:\"Charges: 20/20\",italic:false}]]");
        hx.give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(5);
        s.server().command("enchant @p minecraft:efficiency 5");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        ctx.waitTicks(5);
        String hotbar = ctx.computeOnClient(mc -> {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 4; i++) {
                sb.append(i).append('=').append(mc.player.getInventory().getItem(i).getComponents()).append("; ");
            }
            return sb.toString();
        });
        println("hotbar: " + hotbar);
        check(hotbar.contains("ASPECT_OF_THE_VOID") && hotbar.contains("SUPERBOOM_TNT") && hotbar.contains("DUNGEONBREAKER")
                && hotbar.contains("efficiency"), "the hotbar was not given: " + hotbar);
    }

    // ============================================================================================ cases

    /** /ar add ew start fires on add: one use, a server-made etherwarp, landing on (14,6). */
    private static void caseEwAdd(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        JsonObject before = stats();
        tpRel(ctx, 6.5, 6.5, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
        startSampling(ctx);
        cmd(ctx, "/ar add ew start");
        Vec3 landed = waitLanded(ctx, 14, 6, 60);
        List<Sample> s = stopSampling(ctx);
        printTrace("ew-add", s);
        check(landed != null, "/ar add ew start did not warp him to (14,6) - fire on add; he is at " + relPos(ctx));
        check(useTicks(s).size() == 1, "fire on add sent " + useTicks(s).size() + " use_item packet(s), expected 1");
        check(useTicks(s).get(0).shift(), "the etherwarp's use went out without the server having the sneak");
        check(delta(before, "etherwarps") == 1, "the server made " + delta(before, "etherwarps") + " etherwarp(s)");
        JsonArray nodes = fileNodes(ctx);
        check(nodes.size() == 1 && "ETHERWARP".equals(nodes.get(0).getAsJsonObject().get("type").getAsString()),
                "the file does not hold one ETHERWARP node: " + nodes);
        c.note("fire-on-add etherwarp landed at " + landed + ", 1 use, server etherwarp count +1");
        noteFlags(c, s);
    }

    /** 870 on GrimAC: /ar add jump 3 takes off three times, then the route is done; GrimAC says nothing. */
    private static void caseJumpCount(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        ctx.waitTicks(10);
        long m = LogTap.mark();
        boolean last = ctx.computeOnClient(mc -> mc.player.onGround());
        double y0 = relPos(ctx).y; // before the command: the first jump can start inside cmd's own wait
        startSampling(ctx);
        cmd(ctx, "/ar add jump 3");
        int offs = 0;
        double maxRise = 0;
        for (int t = 0; t < 80; t++) {
            boolean g = ctx.computeOnClient(mc -> mc.player.onGround());
            if (last && !g) {
                offs++;
            }
            last = g;
            maxRise = Math.max(maxRise, relPos(ctx).y - y0);
            ctx.waitTicks(1);
        }
        List<Sample> s = stopSampling(ctx);
        boolean done = LogTap.since(m).stream().anyMatch(l -> l.contains("JUMP: jump 3 of 3"));
        c.note(String.format(Locale.ROOT, "jump 3: %d take-off(s), rose %.2f, third jump logged %s", offs, maxRise, done));
        check(offs == 3, "/ar add jump 3 took off " + offs + " time(s)");
        check(maxRise > 1.0, "the jumps rose only " + maxRise);
        check(done, "no third jump logged");
        noteFlags(c, s);
    }

    /**
     * 1014 on GrimAC (killer560, 2026-10-14): a written jump-1 start node, standing on it: one take-off, none for the 3 s
     * cooldown, then the next; and a jump -> etherwarp route goes on to the etherwarp at once. GrimAC says nothing.
     */
    private static void caseJumpCooldown(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long cd = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(EXECUTOR, "jumpCooldownMs")).longValue());
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 10.5, 0f, 0f);
        ctx.waitTicks(10);
        JsonObject j = node("JUMP", 14, 6, 0f, 0f);
        j.addProperty("jumps", 1);
        j.addProperty("start", true);
        writeRoute(ctx, List.of(j));
        ctx.waitTicks(5);
        startSampling(ctx);
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        List<Long> offs = new ArrayList<>();
        boolean last = true;
        long t0 = System.currentTimeMillis();
        for (int t = 0; t < 600 && System.currentTimeMillis() - t0 < cd + 3500; t++) {
            boolean g = ctx.computeOnClient(mc -> mc.player.onGround());
            if (last && !g) {
                offs.add(System.currentTimeMillis());
            }
            last = g;
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
        long gap = offs.size() >= 2 ? offs.get(1) - offs.get(0) : -1;
        String part1 = "jump 1: " + offs.size() + " take-off(s), first to second " + gap + " ms";

        // jump 1 (start) at (14,6) then an etherwarp at (14,7) to (14,11); rings 1.0 wide, he stands at z 6.95 in both.
        resetRoutes(ctx);
        tpRel(ctx, 14.5, 10.5, 0f, 0f);
        ctx.waitTicks(10);
        j.addProperty("radius", 1.0);
        JsonObject e = ew(14, 7, 14, 11, false);
        e.addProperty("radius", 1.0);
        writeRoute(ctx, List.of(j, e));
        ctx.waitTicks(5);
        tpRel(ctx, 14.5, 6.95, 0f, 0f);
        long t1 = System.currentTimeMillis();
        Vec3 landed = waitLanded(ctx, 14, 11, 100);
        long took = System.currentTimeMillis() - t1;
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
        c.note(part1 + "; jump -> etherwarp landed " + landed + " " + took + " ms after stepping on");
        check(offs.size() >= 2, "jump 1 took off " + offs.size() + " time(s): expected one, then one after the cooldown");
        check(gap >= cd - 50, "jump 1 jumped again " + gap + " ms later, inside the " + cd + " ms cooldown");
        check(gap <= cd + 1500, "jump 1 did not fire again " + gap + " ms after (cooldown " + cd + ")");
        check(landed != null, "jump -> etherwarp did not reach (14,11); he is at " + relPos(ctx));
        check(took < cd - 500, "jump -> etherwarp took " + took + " ms (held by the cooldown?)");
        noteFlags(c, s);
        resetRoutes(ctx);
    }

    /**
     * 62-argrim-1110-terrain (flaghunt-1110): /ar add walk sprints him along a lane of the awkward terrain the other walk
     * cases never touch: a two-deep pool he swims, soul sand then cobweb then a bottom slab then stairs, and a ladder
     * climbed against its wall. Each lane must really be crossed (progress, climb), and GrimAC says nothing.
     */
    private static void caseTerrain(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Map<int[], String> b = new LinkedHashMap<>();
        for (int z = 8; z <= 14; z++) {
            b.put(new int[]{8, F - 2, z}, "minecraft:stone");
            b.put(new int[]{8, F - 1, z}, "minecraft:water");
            b.put(new int[]{8, F, z}, "minecraft:water");
            b.put(new int[]{7, F, z}, "minecraft:stone");
            b.put(new int[]{9, F, z}, "minecraft:stone");
            b.put(new int[]{12, F - 1, z}, "minecraft:soul_sand");
        }
        b.put(new int[]{8, F, 15}, "minecraft:stone");
        b.put(new int[]{8, F, 7}, "minecraft:stone");
        for (int z = 14; z <= 15; z++) {
            b.put(new int[]{12, F, z}, "minecraft:cobweb");
            b.put(new int[]{12, F + 1, z}, "minecraft:cobweb");
        }
        b.put(new int[]{12, F, 16}, "minecraft:oak_slab[type=bottom]");
        b.put(new int[]{12, F, 17}, "minecraft:oak_stairs[facing=south,half=bottom]");
        for (int y = F; y <= F + 2; y++) {
            b.put(new int[]{12, y, 19}, "minecraft:stone");
        }
        for (int y = F; y <= F + 5; y++) {
            b.put(new int[]{16, y, 11}, "minecraft:stone");
            b.put(new int[]{16, y, 10}, "minecraft:ladder[facing=north]");
        }
        setBlocks(ctx, b);
        double[][] lanes = {{8.5, 8.5, 4}, {12.5, 6.5, 8}, {16.5, 7.5, -1}};
        String[] names = {"pool", "soul sand + cobweb + slab + stairs", "ladder"};
        StringBuilder notes = new StringBuilder();
        for (int i = 0; i < lanes.length; i++) {
            resetRoutes(ctx);
            tpRel(ctx, lanes[i][0], lanes[i][1], 0f, 0f);
            ctx.waitTicks(5);
            Vec3 from = relPos(ctx);
            startSampling(ctx);
            cmd(ctx, "/ar add walk");
            ctx.waitTicks(120);
            List<Sample> s = stopSampling(ctx);
            Vec3 after = relPos(ctx);
            notes.append(String.format(Locale.ROOT, "%s: z %+.1f y %+.1f; ", names[i], after.z - from.z, after.y - from.y));
            if (i == 2) {
                check(after.z - from.z > 1.0, "ladder: sprinted only " + (after.z - from.z) + " blocks toward it (from " + from + " to " + after + ")");
            } else {
                check(after.z - from.z > lanes[i][2], names[i] + ": went only " + (after.z - from.z) + " along +z (from "
                        + from + " to " + after + ")");
            }
            check(i == 0 || s.stream().anyMatch(Sample::sprint), names[i] + ": the walk never sprinted (" + notes + ")");
        }
        c.note("terrain: " + notes);
        noteFlags(c, List.of());
    }

    /** /ar add walk sprints along the look until the wall, shift up. */
    private static void caseWalk(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        ctx.waitTicks(5);
        Vec3 from = relPos(ctx);
        startSampling(ctx);
        cmd(ctx, "/ar add walk");
        ctx.waitTicks(80);
        List<Sample> s = stopSampling(ctx);
        Vec3 after = relPos(ctx);
        check(after.z - from.z > 15, "/ar add walk did not sprint him toward +z (from " + from + " to " + after + ")");
        check(s.stream().anyMatch(Sample::sprint), "the walk never sprinted");
        check(s.stream().noneMatch(Sample::shift), "the walk sent shift down");
        c.note(String.format(Locale.ROOT, "walk: %.2f blocks along +z, sprinting", after.z - from.z));
        noteFlags(c, s);
    }

    /**
     * 62-argrim-1213-mapcycler (killer560 12-13: "make sure that it blocks other movement things while it is owrking"):
     * with Map Cycler on, walking onto a walk start node starts nothing; off again it walks; switched on in the very tick
     * the route is walking him, the route stops and its keys come up.
     */
    private static void caseMapCycler(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        String cycler = "com.killer560.hub.mapcycler.MapCyclerFeature";
        java.util.function.Consumer<Boolean> set = on -> ctx.runOnClient(mc ->
                ModUnderTest.staticCall(cycler, "setRunning", new Class<?>[]{boolean.class}, new Object[]{on}));
        java.util.function.Supplier<Boolean> routing = () ->
                ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        try {
            JsonObject w = node("WALK", 14, 8, 0f, 0f);
            w.addProperty("start", true);
            writeRoute(ctx, List.of(w));
            startSampling(ctx);
            set.accept(true);
            walkOnto(ctx, 14.5, 5.5, 14, 8);
            ctx.waitTicks(20);
            boolean ran = routing.get();
            double z = relPos(ctx).z;
            set.accept(false);
            check(!ran && z < 10.5, "a route started under Map Cycler (running " + ran + ", rel z " + z + ")");
            walkOnto(ctx, 14.5, 5.5, 14, 8);
            check(waitFor(ctx, 10, routing), "the route did not start once Map Cycler was off");
            set.accept(true);
            ctx.waitTicks(1);
            check(!routing.get(), "the running route was not stopped by Map Cycler");
            ctx.waitTicks(20);
            double z1 = relPos(ctx).z;
            ctx.waitTicks(10);
            check(Math.abs(relPos(ctx).z - z1) < 0.05, "still walking after the stop");
            noteFlags(c, stopSampling(ctx));
        } finally {
            set.accept(false);
        }
    }

    private static final String AUTOTRAP = "com.killer560.hub.autotrap.AutoTrap";

    private static void trapRoom(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField(AUTOTRAP, "testTrapRoom", on ? room : null));
    }

    /**
     * 62-argrim-1101-trapwalk (killer560, to-do Doc 2026-11-01: "the walk nodes in there start walking before it is
     * rotated. They should auto rotate just like walk nodes from ap3"). The pasted room is made a trap room (AutoTrap's
     * test hook). A WALK start node pointing room -x is walked onto facing room +z. In a trap room the body must be ON the
     * node's yaw at every tick the route drives him (turned before the first key), with the camera held, and the sprint
     * must take him along -x. The control (not a trap room) keeps the old camera ease: its body yaw is off the walk on the
     * first driven tick - which is the behavior he reported.
     */
    private static void caseTrapWalk(Session c, boolean trap) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        trapRoom(ctx, trap);
        try {
            JsonObject w = node("WALK", 14, 8, 90f, 0f);
            w.addProperty("start", true);
            writeRoute(ctx, List.of(w));
            float walkYaw = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                        new Object[]{frame, 90f});
            });
            int turns0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "trapWalkTurns"));
            long mark = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 14.5, 5.5, 14, 8);
            Vec3 fired = relPos(ctx);
            List<String> rows = new ArrayList<>();
            double worstOff = 0;
            int drivenTicks = 0;
            int heldView = 0;
            float firstOff = Float.NaN;
            for (int t = 0; t < 25; t++) {
                Object[] r = ctx.computeOnClient(mc -> new Object[]{mc.player.getYRot(),
                        ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewYaw"),
                        ModUnderTest.staticCall(EXECUTOR, "isRunning"), mc.player.getX(), mc.player.getZ()});
                float off = Math.abs(net.minecraft.util.Mth.wrapDegrees((Float) r[0] - walkYaw));
                if ((Boolean) r[2]) {
                    drivenTicks++;
                    if (Float.isNaN(firstOff)) {
                        firstOff = off;
                    }
                    worstOff = Math.max(worstOff, off);
                    if (!Float.isNaN((Float) r[1])) {
                        heldView++;
                    }
                }
                if (t < 6) {
                    rows.add(String.format(Locale.ROOT, "t%d yaw %.2f (off %.2f) view %s running %s", t, (Float) r[0], off,
                            r[1], r[2]));
                }
                ctx.waitTick();
            }
            List<Sample> s = stopSampling(ctx);
            Vec3 after = relPos(ctx);
            int turns = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "trapWalkTurns")) - turns0;
            rows.forEach(c::note);
            c.note(String.format(Locale.ROOT, "%s: walk yaw %.2f, first driven tick %.2f off, worst %.2f off over %d driven"
                            + " tick(s), camera held %d, body turns %d, moved rel x %.2f z %.2f",
                    trap ? "trap room" : "control", walkYaw, firstOff, worstOff, drivenTicks, heldView, turns,
                    after.x - fired.x, after.z - fired.z));
            check(drivenTicks >= 5, "the walk route did not run (" + drivenTicks + " driven ticks)");
            check(after.x - fired.x < -4, String.format(Locale.ROOT, "the walk did not take him along room -x (%.2f)",
                    after.x - fired.x));
            if (trap) {
                check(turns == 1 && logHas(mark, "WALK in a trap room: body turned"), "no trap-room body turn ("
                        + turns + ")");
                check(worstOff < 0.5, String.format(Locale.ROOT, "the body was off the walk's yaw while it walked (%.2f)",
                        worstOff));
                check(heldView >= drivenTicks - 1, "the camera was not held while the body walked (" + heldView + " of "
                        + drivenTicks + ")");
                check(s.stream().anyMatch(Sample::sprint), "the trap walk never sprinted");
            } else {
                check(turns == 0, "a body turn outside a trap room");
            }
            noteFlags(c, s);
        } finally {
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1126-trapplan (ar-trapplan-eaten-1126; his New Trap 11-26 01:02:09-01:02:51: a PATH pair with no saved
     * walk stood him on the node 50-61 ticks while AP3's full first search ran, and each time he moved and the route
     * stopped; one plan took 4400 ms). In a trap room a PATH pair with no saved walk must be planned AHEAD, off the tick
     * thread, while he stands elsewhere in the room: (1) node #1 holds a saved walk before he gets there, (2) arriving on
     * #1 at rest, the walk replays it ("using the saved") and he moves within 3 ticks of the route starting, (3) arriving
     * WALKING onto #1 (his speed does not fit the saved walk), the walk drives from the quick search within 10 ticks, and
     * both walks end on #2 with GrimAC silent. On the origin jar (1) fails: nothing plans ahead. With {@code act}: his own
     * action in every tick from the route's start (the at-rest run), on the wire in the same server tick as the walk's.
     */
    private static void caseTrapPlan(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 24.5, 0f, 0f);
        trapRoom(ctx, true);
        dev.testkit.gametest.SameTick st = null;
        try {
            JsonObject a = node("PATH", 6, 8, 90f, 0f);
            a.addProperty("start", true);
            JsonObject b = node("PATH", 22, 20, 0f, 0f);
            long mark = LogTap.mark();
            writeRoute(ctx, List.of(a, b));
            boolean ahead = waitFor(ctx, 600, () -> walkSteps(ctx) > 0);
            String aheadLine = logLine(mark, "planned ahead");
            c.note("planned ahead: " + ahead + " (" + walkSteps(ctx) + " saved step(s)) - " + aheadLine);
            check(ahead && logHas(mark, "planning it ahead"), "no trap walk was planned ahead for Path #1 -> #2 while he"
                    + " stood elsewhere in the room (" + walkSteps(ctx) + " saved step(s))");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                                    || (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp
                                    && mp.hasRotation()), 7, 8)
                            .armedBy(() -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
                    if (act != dev.testkit.gametest.SameTick.Act.ATTACK) {
                        t.allow(4);
                    }
                    return t;
                });
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            }
            // (2) at rest on #1: the route starts from the teleport onto its ring; the saved walk plays at once.
            long m2 = LogTap.mark();
            startSampling(ctx);
            tpRel(ctx, 6.5, 8.5, 90f, 0f);
            boolean started = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    EXECUTOR, "isRunning")));
            Vec3 at = relPos(ctx);
            int movedAfter = -1;
            for (int t = 0; t < 20 && started; t++) {
                if (relPos(ctx).distanceTo(at) > 0.05) {
                    movedAfter = t;
                    break;
                }
                ctx.waitTick();
            }
            boolean ended = waitFor(ctx, 300, () -> logHas(m2, "walk ends at") || logHas(m2, "refused after"));
            Vec3 end = relPos(ctx);
            List<Sample> s = stopSampling(ctx);
            c.note(String.format(Locale.ROOT, "at rest: route started %s, moved %d tick(s) after it started, saved replay "
                            + "%s, ended %s at rel (%.2f, %.2f) - %s", started, movedAfter,
                    logHas(m2, "using the saved"), ended, end.x, end.z, logLine(m2, "walk ends at")));
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "trapplan " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            check(started, "the route never started from the teleport onto #1");
            check(logHas(m2, "using the saved"), "the at-rest walk did not replay the walk planned ahead");
            check(movedAfter >= 0 && movedAfter <= 3, "he stood " + movedAfter + " tick(s) on #1 before the walk moved him"
                    + " (at most 3)");
            check(ended && logHas(m2, "walk ends at") && Math.hypot(end.x - 22.5, end.z - 20.5) < 0.5,
                    String.format(Locale.ROOT, "the walk did not end on #2 (ended %s, rel %.2f, %.2f)", ended, end.x,
                            end.z));
            noteFlags(c, s);
            if (act != null) {
                return;
            }
            // (3) walked onto #1: his speed does not fit the saved walk, so the quick search drives it, not the full one.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test: second run"}));
            long m3 = LogTap.mark();
            List<Sample> s3;
            startSampling(ctx);
            walkOnto(ctx, 6.5, 12.5, 6, 8);
            int fired = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")) ? 0 : -1;
            int drove = -1;
            for (int t = 0; t < 60 && fired == 0; t++) {
                if (logHas(m3, "using the saved")) {
                    drove = t;
                    break;
                }
                ctx.waitTick();
            }
            boolean ended3 = waitFor(ctx, 300, () -> logHas(m3, "walk ends at") || logHas(m3, "refused after"));
            Vec3 end3 = relPos(ctx);
            s3 = stopSampling(ctx);
            c.note(String.format(Locale.ROOT, "walked on: route started %s, walk driving %d tick(s) after it - %s; ended %s"
                            + " at rel (%.2f, %.2f)", fired == 0, drove, logLine(m3, "[TrapWalk]"), ended3, end3.x,
                    end3.z));
            check(fired == 0, "the route never started from walking onto #1");
            // walking on, he is off the saved start or still moving: the walk aligns onto that start (~10 ticks) and plays
            // the saved walk - never a fresh search (ar-trapplan-eaten-1126; a full one stood him 50+ ticks)
            check(drove >= 0 && drove <= 25, "the saved walk was not playing within 25 ticks of the route starting ("
                    + drove + ")");
            check(!logHas(m3, "first plan:"), "walking onto #1 ran a fresh search instead of the saved walk");
            check(ended3 && logHas(m3, "walk ends at") && Math.hypot(end3.x - 22.5, end3.z - 20.5) < 0.5,
                    String.format(Locale.ROOT, "the second walk did not end on #2 (ended %s, rel %.2f, %.2f)", ended3,
                            end3.x, end3.z));
            noteFlags(c, s3);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            if (act != null) {
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            }
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1130-trapexit (trap-preplan-1130): a trap PATH pair whose second node lies past the room's edge (New Trap's
     * pit exit through its door) is walked THROUGH that node at speed - no stop, no align - and the walk ends crossing it.
     * The arena's north wall gets a 3-wide door and a floor past it; #1 at (15, 12), #2 at (15.5, -4.5) in a 2.4 x 1 box.
     * Checks: the walk crosses the way out ("crossed the way out"), no align ran, he is still moving north as it ends, and
     * GrimAC is silent. With {@code act}: his action in every tick of the walk, on the wire in the same server tick as the
     * walk's own movement; {@code again}: the route runs a second time right after the first.
     */
    private static void caseTrapExit(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Map<int[], String> door = new java.util.LinkedHashMap<>();
        for (int x = 12; x <= 18; x++) {
            for (int z = -7; z <= 3; z++) {
                door.put(new int[]{x, F - 1, z}, "minecraft:stone");
                for (int y = F; y <= F + 3; y++) {
                    boolean wall = z == 3 && (x < 14 || x > 16);
                    door.put(new int[]{x, y, z}, wall ? "minecraft:stone" : "minecraft:air");
                }
            }
        }
        setBlocks(ctx, door);
        tpRel(ctx, 20.5, 20.5, 0f, 0f);
        trapRoom(ctx, true);
        dev.testkit.gametest.SameTick st = null;
        try {
            JsonObject a = node("PATH", 15, 12, 180f, 0f);
            a.addProperty("start", true);
            JsonObject b = node("PATH", 15, -5, 180f, 0f);
            b.addProperty("box", true);
            b.addProperty("width", 2.4);
            b.addProperty("length", 1.0);
            writeRoute(ctx, List.of(a, b));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            // the walk's own movement: its position packet goes out every tick of the walk
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket, 7, 8)
                            .armedBy(() -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
                    if (act != dev.testkit.gametest.SameTick.Act.ATTACK) {
                        t.allow(4);
                    }
                    return t;
                });
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            }
            for (int run = 1; run <= (again ? 2 : 1); run++) {
                long m = LogTap.mark();
                startSampling(ctx);
                tpRel(ctx, 15.5, 12.5, 180f, 0f);
                boolean started = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                        EXECUTOR, "isRunning")));
                // he leaves the room before the way out's box (Auto Routes stops at "room unknown"): where he was, and how fast,
                // on the last tick the room was still known
                Vec3[] last = {new Vec3(Double.NaN, 0, Double.NaN)};
                double[] lastV = {0};
                int[] summoned = {0};
                boolean crossed = waitFor(ctx, 300, () -> {
                    if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                        // His target stands 1.6 along his view yaw, put there every tick (as the align row places its zombie)
                        double[] z = ctx.computeOnClient(mc -> {
                            float vy = (Float) ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewYaw");
                            double yr = Math.toRadians(Float.isNaN(vy) ? mc.player.getYRot() : vy);
                            return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                                    mc.player.getZ() + Math.cos(yr) * 1.6};
                        });
                        c.server().command(String.format(Locale.ROOT, summoned[0]++ == 0
                                ? "summon zombie %.3f %.3f %.3f {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}"
                                : "tp @e[tag=sametick] %.3f %.3f %.3f", z[0], z[1], z[2]));
                    }
                    Vec3 r = relPos(ctx);
                    if (!Double.isNaN(r.x)) {
                        last[0] = r;
                        lastV[0] = ctx.computeOnClient(mc -> mc.player.getDeltaMovement().horizontalDistance());
                    }
                    return outOfRoom(m) || logHas(m, "refused after");
                });
                Vec3 end = last[0];
                double vz = lastV[0];
                List<Sample> s = stopSampling(ctx);
                c.note(String.format(Locale.ROOT, "run %d: started %s, crossed %s at rel (%.2f, %.2f) speed %.3f - %s", run,
                        started, crossed, end.x, end.z, vz, logLine(m, "walk ends at")));
                check(started, "run " + run + ": the route never started from #1");
                check(crossed && outOfRoom(m), "run " + run + ": the walk did not cross the way out ("
                        + logLine(m, "[TrapWalk]") + ")");
                check(!logHas(m, "align starts") && !logHas(m, "aligning onto"), "run " + run
                        + ": an align ran on the way out");
                // the room is no longer known once he reaches its edge (rel z ~0): at most a block inside it, still moving
                // his attack ends his sprint (vanilla), so the speed is only judged without it
                check(end.z < 1.0 && (act == dev.testkit.gametest.SameTick.Act.ATTACK || vz > 0.1), String.format(Locale.ROOT, "run %d: he was not crossing past the door at "
                        + "speed as the walk ended (rel z %.2f, speed %.3f)", run, end.z, vz));
                noteFlags(c, s);
                if (run == 1 && st != null) {
                    dev.testkit.gametest.SameTick.judge(c, st, "trapexit " + act, dev.testkit.gametest.SameTick.Expect.SHARE);
                    st = null;
                }
                ctx.waitTicks(again ? 2 : 10);
            }
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            if (act != null) {
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            }
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /** Saved trap-walk steps on the current room's route's first node (0 when none). */
    private static int walkSteps(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Object store = ModUnderTest.staticCall(STORE, "getInstance");
                Object route = ModUnderTest.call(store, "forRoom", new Class<?>[]{String.class}, new Object[]{room});
                if (route == null) {
                    return 0;
                }
                List<?> nodes = (List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
                Object n = nodes.isEmpty() ? null : nodes.get(0);
                return n == null ? 0 : ((List<?>) n.getClass().getField("walkSteps").get(n)).size();
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** The first log line since {@code mark} holding {@code text}, from its tag on ("" when none). */
    private static String logLine(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                int i = l.indexOf('[', Math.max(0, l.indexOf(')')));
                return i < 0 ? l : l.substring(i);
            }
        }
        return "";
    }

    /**
     * 62-argrim-1122-trapwalkalign (newtrap-route7): in a trap room a held WALK that reaches the next (non-WALK) node's 1x1
     * ring does not fire it on the ring's edge: it aligns onto the node's point with discrete keys and a body turn, then
     * fires it (New Trap's breaker over a 1x1 drop hole stalled the route at #7 without it). Passes when the align ran,
     * the node fired within 0.3 of its point and GrimAC is silent. With {@code act}: his right click, attack, hotbar swap or
     * inventory click goes into every client tick from the align's first tick, and the wire must show a server tick that
     * carried both an align packet (input or look) and his packet.
     */
    private static void caseTrapWalkAlign(Session c, dev.testkit.gametest.SameTick.Act act) {
        caseTrapWalkAlign(c, act, false);
    }

    /**
     * {@code again}: the route is WALK, ROTATE, WALK, ROTATE with the second ROTATE one block past the first, so the
     * align runs a second time right after the first fired its node; both must align, fire from the point, and the second
     * must start within a few ticks of the first's end, GrimAC silent.
     */
    private static void caseTrapWalkAlign(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        caseTrapWalkAlign(c, act, again, false);
    }

    /**
     * {@code everyTick}: his attack goes into EVERY client tick, so the align gives the body back on every tick; it must
     * not hold the route for good - node #2 fires once his attacks have held it 40 ticks ("your attacks held the align").
     */
    private static void caseTrapWalkAlign(Session c, dev.testkit.gametest.SameTick.Act act, boolean again,
            boolean everyTick) {
        ClientGameTestContext ctx = c.ctx();
        String label = "trapwalkalign" + (act == null ? "" : " " + act) + (again ? " again" : "")
                + (everyTick ? " every tick" : "");
        resetRoutes(ctx);
        arena(ctx, false);
        trapRoom(ctx, true);
        dev.testkit.gametest.SameTick st = null;
        try {
            // OPEN_CLICK: his inventory click while the walk holds W and sprint is GrimAC MultiActionsC from his own click
            // (LeverPlace1117Cases, Ap3AuraLook1116Cases). A control walk with no align (WALK next) shows it here first;
            // only then is MultiActionsC accepted in the align run, and every other flag still fails the case.
            boolean ownClickFlags = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK && trapControl(c, act, "MultiActionsC");
            // ATTACK: the same control with his attack on the held view, run for the record (Hitboxes from his attack
            // while a trap walk turns the body is the walk's, not the align's); the align run below still must be clean.
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK && !everyTick) {
                trapControl(c, act, "Hitboxes");
            }
            int flagsAfterCtl = c.scenario().flags().size();
            JsonObject w = node("WALK", 14, 8, 90f, 0f);
            w.addProperty("start", true);
            writeRoute(ctx, again ? List.of(w, node("ROTATE", 9, 7, 90f, 0f), node("WALK", 9, 7, 90f, 0f),
                    node("ROTATE", 8, 7, 90f, 0f)) : List.of(w, node("ROTATE", 9, 7, 90f, 0f)));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            int aligns0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "walkAligns"));
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    // his attack every 3rd tick: one per tick holds the align for good (the body goes back to his view each time)
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act,
                            act == dev.testkit.gametest.SameTick.Act.ATTACK && !everyTick ? 3 : 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                                    || (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp
                                    && mp.hasRotation()), 7, 8)
                            .armedBy(() -> (Integer) ModUnderTest.staticCall(EXECUTOR, "walkAligns") > aligns0);
                    if (act != dev.testkit.gametest.SameTick.Act.ATTACK) {
                        t.allow(4);
                    }
                    return t;
                });
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            long mark = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 14.5, 5.5, 14, 8);
            long alignFrom = -1;
            long alignTo = -1;
            int alignTicks = 0;
            List<Integer> runStarts = new ArrayList<>(); // tick each align run began (a new walkAlignNode)
            List<Integer> runEnds = new ArrayList<>();
            Object lastNode = null;
            long run2From = -1;
            long run2To = -1;
            for (int t = 0; t < 120; t++) {
                Object[] r = ctx.computeOnClient(mc -> new Object[]{
                        dev.testkit.gametest.mod.Mod.field(EXECUTOR, "walkAlignNode") != null,
                        ModUnderTest.staticCall(EXECUTOR, "isRunning"), System.nanoTime(),
                        dev.testkit.gametest.mod.Mod.field(EXECUTOR, "walkAlignNode")});
                if (r[3] != lastNode) {
                    if (lastNode != null) {
                        runEnds.add(t);
                    }
                    if (r[3] != null) {
                        runStarts.add(t);
                    }
                    lastNode = r[3];
                }
                if (r[3] != null && runStarts.size() == 2) {
                    if (run2From < 0) {
                        run2From = (Long) r[2] - 60_000_000L;
                    }
                    run2To = (Long) r[2] + 60_000_000L;
                }
                if ((Boolean) r[0]) {
                    if (alignTicks == 0 && act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                        // His target goes on his own look as the align starts: the crosshair follows the camera ViewFreeze
                        // holds (the walk turns only the body), so the zombie stands 1.6 along the held view yaw, at his
                        // feet. Ahead of the walk's body yaw it was never under his crosshair (his action x0).
                        double[] z = ctx.computeOnClient(mc -> {
                            float vy = (Float) ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewYaw");
                            double yr = Math.toRadians(Float.isNaN(vy) ? mc.player.getYRot() : vy);
                            return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                                    mc.player.getZ() + Math.cos(yr) * 1.6};
                        });
                        c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                                + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                    }
                    alignTicks++;
                    if (alignFrom < 0) {
                        alignFrom = (Long) r[2] - 60_000_000L;
                    }
                    alignTo = (Long) r[2] + 60_000_000L;
                }
                if (!(Boolean) r[1] && t > 5) {
                    break;
                }
                ctx.waitTick();
            }
            ctx.waitTicks(3);
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            int aligns = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "walkAligns")) - aligns0;
            String fired = null;
            for (String l : LogTap.since(mark)) {
                if (l.contains("walk onto node #2")) {
                    fired = l;
                }
            }
            c.note(label + ": aligns " + aligns + ", align ticks " + alignTicks + ", runs began " + runStarts + " ended "
                    + runEnds + ", " + fired);
            check(aligns == (again ? 2 : 1), label + ": the walk did not align onto node #2" + (again ? " and #4" : "")
                    + " (" + aligns + ")");
            if (everyTick) {
                check(fired != null && fired.contains("your attacks held the align"), label
                        + ": his attack every tick held the align without end, node #2 never fired (" + fired + ")");
            } else {
                check(fired != null && fired.contains("on the point"), label + ": node #2 was not fired from its point ("
                        + fired + ")");
            }
            check(logHas(mark, "Node #2 ROTATE"), label + ": node #2 never fired");
            if (again) {
                String fired4 = null;
                for (String l : LogTap.since(mark)) {
                    if (l.contains("walk onto node #4")) {
                        fired4 = l;
                    }
                }
                c.note(label + ": second align " + fired4);
                check(fired4 != null && fired4.contains("on the point"), label + ": node #4 was not fired from its point ("
                        + fired4 + ")");
                check(logHas(mark, "Node #4 ROTATE"), label + ": node #4 never fired");
                check(runStarts.size() == 2 && runEnds.size() >= 1 && runStarts.get(1) - runEnds.get(0) <= 6, label
                        + ": the second align did not follow the first within 6 ticks (began " + runStarts + ", ended "
                        + runEnds + ")");
                // On the wire: align packets went out in the second run's ticks too (it acted, not only its counter).
                int moved2 = 0;
                for (dev.testkit.harness.WireCapture.Sent x : wire) {
                    String ty = x.type();
                    if (x.nanos() >= run2From && x.nanos() <= run2To && (ty.contains("player_input")
                            || ty.contains("move_player_pos_rot") || ty.contains("move_player_rot"))) {
                        moved2++;
                    }
                }
                c.note(label + ": align packets on the wire in the second run: " + moved2);
                check(moved2 > 0, label + ": no align packet on the wire in the second align's ticks");
            }
            if (act != null) {
                // Server ticks (packets between two client_tick_end) inside the align that carried an align packet and his.
                int shared = 0;
                boolean feat = false;
                boolean mine = false;
                for (dev.testkit.harness.WireCapture.Sent x : wire) {
                    String ty = x.type();
                    if (ty.contains("client_tick_end")) {
                        shared += feat && mine ? 1 : 0;
                        feat = false;
                        mine = false;
                        continue;
                    }
                    if (x.nanos() < alignFrom || x.nanos() > alignTo) {
                        continue;
                    }
                    feat |= ty.contains("player_input") || ty.contains("move_player_pos_rot") || ty.contains("move_player_rot");
                    mine |= ty.contains("use_item") || ty.contains("interact") || ty.contains("attack")
                            || ty.contains("set_carried_item")
                            || ty.contains("container_click");
                }
                c.note(label + ": wire ticks in the align carrying an align packet and his: " + shared);
                // every tick: the align only ever yields to him, so it sends nothing of its own to share a tick with
                check(shared > 0 || everyTick, label + ": no server tick in the align carried both an align packet and his ("
                        + st.report() + ")");
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            List<String> fl = c.scenario().flags();
            c.note(label + ": flags in the align run itself (after any control): "
                    + fl.subList(Math.min(flagsAfterCtl, fl.size()), fl.size()).size());
            if (ownClickFlags) {
                Scenario.acceptedFlag = l -> l.contains("MultiActionsC");
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1123-walkgap* (mod apfix-1123): a path-less route stands after its start node because #2 needs a walk;
     * {@code AutoRoutesFeature.warpOntoWalkNode} (what Auto Secret and the Dungeon Autopilot call there) etherwarps him onto
     * #2 through the map's executor and the route fires #2 on landing. Passes when the warp started, the server made an
     * etherwarp, #2 fired and GrimAC is silent. With {@code act}: his action goes into the trip's ticks and the wire must
     * show both went out. {@code again}: a third node after another walk gap, warped onto the same way right after #2.
     */
    private static void caseWalkGapWarp(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        caseWalkGapWarp(c, act, again, false);
    }

    /**
     * {@code near} (acrun-1204-secrets-rest, his Pipes 12-04): a stone block over #2's tile leaves no room to land on it, so
     * the walk-gap warp can only come down NEXT to it; #2 must still fire from there (origin gave the room up: "Added node
     * not fired: you left it") and the wire stays as clean as the exact landing's.
     */
    private static void caseWalkGapWarp(Session c, dev.testkit.gametest.SameTick.Act act, boolean again, boolean near) {
        ClientGameTestContext ctx = c.ctx();
        String label = "walkgap" + (near ? " near" : "") + (act == null ? "" : " " + act) + (again ? " again" : "");
        resetRoutes(ctx);
        arena(ctx, false);
        dev.testkit.gametest.SameTick st = null;
        try {
            JsonObject s0 = node("ROTATE", 6, 6, 90f, 0f);
            s0.addProperty("start", true);
            writeRoute(ctx, again ? List.of(s0, node("ROTATE", 18, 6, 90f, 0f), node("ROTATE", 18, 18, 0f, 0f))
                    : List.of(s0, node("ROTATE", 18, 6, 90f, 0f)));
            if (near) {
                setBlocks(ctx, Map.of(new int[]{18, F + 1, 6}, "minecraft:stone"));
            }
            JsonObject before = stats();
            long mark = LogTap.mark();
            walkOnto(ctx, 6.5, 4.2, 6, 6);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // His target on his own look once #1 has turned him and the route waits: 1.6 blocks along the camera's
                // view (ViewFreeze holds it while the trip turns the body), so the trip's first ticks have it under his
                // crosshair.
                waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "awaitingWalk")));
                double[] z = ctx.computeOnClient(mc -> {
                    double yr = Math.toRadians(mc.player.getYRot());
                    return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                            mc.player.getZ() + Math.cos(yr) * 1.6};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                ctx.waitTicks(5);
            }
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket
                                    || (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp
                                    && mp.hasRotation()), 7, 8)
                            .armedBy(() -> (Boolean) ModUnderTest.staticCall(CLEAR, "isBusy"));
                    t.allow(8);
                    return t;
                });
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            int[][] goals = again ? new int[][]{{18, 6}, {18, 18}} : new int[][]{{18, 6}};
            for (int k = 0; k < goals.length; k++) {
                int nodeNo = k + 2;
                boolean waiting = waitFor(ctx, 60, () -> ctx.computeOnClient(mc ->
                        (Boolean) ModUnderTest.staticCall(EXECUTOR, "awaitingWalk")));
                check(waiting, label + ": the route never stood waiting for a walk to #" + nodeNo);
                boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "warpOntoWalkNode"));
                check(started, label + ": warpOntoWalkNode did not start a warp onto #" + nodeNo);
                boolean fired = waitFor(ctx, 120, () -> logHas(mark, "Node #" + nodeNo + " ROTATE"));
                c.note(label + ": #" + nodeNo + " fired " + fired + ", landed " + waitLanded(ctx, goals[k][0], goals[k][1], 0));
                // His own use (an item of his in hand) or swaps can move or hold the hand; those rows judge the wire.
                if (act == null || act == dev.testkit.gametest.SameTick.Act.TP || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    check(fired, label + ": #" + nodeNo + " never fired after the warp onto it");
                }
            }
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            long uses = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).count();
            int warps = delta(before, "etherwarps");
            c.note(label + ": use_item on the wire " + uses + ", server etherwarps " + warps + ", "
                    + String.join(" | ", LogTap.since(mark).stream().filter(l -> l.contains("walk gap in")).toList()));
            check(logHas(mark, "walk gap in"), label + ": no walk-gap warp was logged");
            check(warps >= goals.length, label + ": the server made " + warps + " etherwarp(s), expected " + goals.length);
            if (act != null) {
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            noteFlags(c, s);
        } finally {
            // A check that threw before stopSampling left UseRotationWatch's tap in place; closing the SameTick over it then
            // chained the next case's taps into a loop (StackOverflowError, acrun-1204-secrets-rest): stop it first.
            ctx.runOnClient(mc -> {
                sampling = false;
                PacketTrace.stop();
                dev.testkit.harness.UseRotationWatch.stop();
            });
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1129-trapgap* (mod ac-trap-nowarp-1129): in a trap room a path-less route stands after its start node
     * because #2 needs a walk; {@code RouteExecutor.walkGapInTrapRoom} (what Auto Secret calls there instead of the warp no
     * ability can make) walks him onto #2 with AP3's align - discrete keys and a body turn - and the route fires #2 from
     * its point. Passes when the gap walk ran, #2 fired, the server made no etherwarp and GrimAC is silent. With
     * {@code act}: his action goes into the walk's ticks and the wire must show a server tick that carried both a walk
     * packet (input or look) and his. {@code again}: a third node after another gap, walked onto right after #2.
     */
    private static void caseTrapGapWalk(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        ClientGameTestContext ctx = c.ctx();
        String label = "trapgap" + (act == null ? "" : " " + act) + (again ? " again" : "");
        boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
        resetRoutes(ctx);
        arena(ctx, false);
        trapRoom(ctx, true);
        dev.testkit.gametest.SameTick st = null;
        try {
            // As 62-argrim-1122-trapwalkalign: his inventory click under held keys is GrimAC MultiActionsC from his own
            // click; the control walk shows it first and only then is it accepted here.
            boolean ownClickFlags = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK && trapControl(c, act, "MultiActionsC");
            int flagsAfterCtl = c.scenario().flags().size();
            resetRoutes(ctx);
            trapRoom(ctx, true);
            JsonObject s0 = node("ROTATE", 6, 6, 90f, 0f);
            s0.addProperty("start", true);
            JsonObject n2 = node("ROTATE", 7, 6, 90f, 0f);
            n2.addProperty("x", tp ? 10.3 : 7.9); // the teleport row walks far enough (AP3 planner) for the accept to land in it
            JsonObject n3 = node("ROTATE", 9, 6, 90f, 0f);
            n3.addProperty("x", 9.3);
            writeRoute(ctx, again ? List.of(s0, n2, n3) : List.of(s0, n2));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            JsonObject before = stats();
            int gaps0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "trapGapWalks"));
            long mark = LogTap.mark();
            walkOnto(ctx, 6.5, 4.2, 6, 6);
            check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "awaitingWalk"))),
                    label + ": the route never stood waiting for a walk to #2");
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                double[] z = ctx.computeOnClient(mc -> {
                    double yr = Math.toRadians(mc.player.getYRot());
                    return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                            mc.player.getZ() + Math.cos(yr) * 1.6};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                ctx.waitTicks(5);
            }
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act,
                            act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket, 7, 8)
                            .armedBy(() -> dev.testkit.gametest.mod.Mod.field(EXECUTOR, "walkAlignNode") != null);
                    // the walk's own packets are its key changes and its position packets, one per walking tick: his action
                    // goes in every tick of the walk (the feature's first packet is not at a fixed tick after the arming)
                    return t;
                });
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            long from = System.nanoTime();
            int goals = again ? 2 : 1;
            for (int k = 0; k < goals; k++) {
                int nodeNo = k + 2;
                check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "awaitingWalk"))),
                        label + ": the route never stood waiting for a walk to #" + nodeNo);
                boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "walkGapInTrapRoom"));
                check(started, label + ": walkGapInTrapRoom did not start a walk onto #" + nodeNo);
                if (tp && k == 0) {
                    // a teleport accept in the walk's ticks: the server puts him back where he stands
                    session.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                            (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                            "yaw", lookYaw, "pitch", lookPitch);
                }
                boolean fired = waitFor(ctx, 200, () -> logHas(mark, "Node #" + nodeNo + " ROTATE"));
                c.note(label + ": #" + nodeNo + " fired " + fired + " at " + relPos(ctx));
                check(fired, label + ": #" + nodeNo + " never fired after the walk onto it");
            }
            ctx.waitTicks(3);
            long to = System.nanoTime();
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            int gaps = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "trapGapWalks")) - gaps0;
            int warps = delta(before, "etherwarps");
            int shared = 0;
            int walkPackets = 0;
            boolean feat = false;
            boolean mine = false;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                String ty = x.type();
                if (ty.contains("client_tick_end")) {
                    shared += feat && mine ? 1 : 0;
                    feat = false;
                    mine = false;
                    continue;
                }
                if (x.nanos() < from || x.nanos() > to) {
                    continue;
                }
                boolean f = ty.contains("player_input") || ty.contains("move_player");
                walkPackets += f ? 1 : 0;
                feat |= f;
                mine |= ty.contains("use_item") || ty.contains("interact") || ty.contains("attack")
                        || ty.contains("set_carried_item") || ty.contains("container_click") || ty.contains("accept_teleport");
            }
            String said = String.join(" | ", LogTap.since(mark).stream().filter(l -> l.contains("walk gap in a trap room")
                    || l.contains("walk onto node #")).toList());
            c.note(label + ": gap walks " + gaps + ", walk packets on the wire " + walkPackets + ", server etherwarps " + warps
                    + ", wire ticks carrying a walk packet and his " + shared + ", " + said);
            check(gaps == goals, label + ": expected " + goals + " gap walk(s), got " + gaps);
            check(logHas(mark, "walk gap in a trap room"), label + ": no trap-room gap walk was logged");
            check(!logHas(mark, "warping onto #"), label + ": a warp onto the node was started in a trap room");
            check(walkPackets > 0, label + ": no walk packet on the wire in the gap walk's ticks");
            // his own right click holds nothing that warps (slot 7 is empty): no etherwarp may reach the server at all
            check(warps == 0, label + ": the server made " + warps + " etherwarp(s) in a trap room");
            if (act != null) {
                check(shared > 0, label + ": no server tick in the gap walk carried both a walk packet and his (" + st.report() + ")");
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            List<String> fl = c.scenario().flags();
            c.note(label + ": flags in the gap walk run itself (after any control): "
                    + fl.subList(Math.min(flagsAfterCtl, fl.size()), fl.size()).size());
            if (ownClickFlags) {
                Scenario.acceptedFlag = l -> l.contains("MultiActionsC");
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1202-trapexit* (mod trapexit-run-1202): a trap path pair followed only by a walk node leads out of the
     * room: the walk ends where its plan ends, with no align onto the second node, and the walk node after it fires from
     * there. Passes when "trap exit: ran on out" is logged, no align was logged for the pair, the WALK node began, the
     * server made no etherwarp and GrimAC is silent. With {@code act}: his action goes into the walk's ticks and the wire
     * must show a server tick that carried both a walk packet and his. {@code again}: the route is run a second time at once.
     */
    private static void caseTrapExitRun(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        ClientGameTestContext ctx = c.ctx();
        String label = "trapexit" + (act == null ? "" : " " + act) + (again ? " again" : "");
        boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
        resetRoutes(ctx);
        arena(ctx, false);
        trapRoom(ctx, true);
        dev.testkit.gametest.SameTick st = null;
        try {
            boolean ownClickFlags = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK && trapControl(c, act, "MultiActionsC");
            resetRoutes(ctx);
            trapRoom(ctx, true);
            JsonObject s0 = node("PATH", 6, 6, 90f, 0f);
            s0.addProperty("start", true);
            JsonObject n2 = node("PATH", 9, 6, 90f, 0f);
            JsonObject n3 = node("WALK", 9, 6, 90f, 0f);
            writeRoute(ctx, List.of(s0, n2, n3));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            JsonObject before = stats();
            long mark = LogTap.mark();
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                double[] z = ctx.computeOnClient(mc -> {
                    double yr = Math.toRadians(mc.player.getYRot());
                    return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                            mc.player.getZ() + Math.cos(yr) * 1.6};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                ctx.waitTicks(5);
            }
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                        act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket, 7, 8)
                        .armedBy(() -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.ap3.Ap3TrapWalk", "active")));
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            long from = System.nanoTime();
            for (int run = 0; run < (again ? 2 : 1); run++) {
                walkOnto(ctx, 6.5, 4.2, 6, 6);
                if (tp && run == 0) {
                    check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                            "com.killer560.hub.ap3.Ap3TrapWalk", "active"))), label + ": the pair's walk never started");
                    session.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                            (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                            "yaw", lookYaw, "pitch", lookPitch);
                }
                int want = run + 1;
                boolean ran = waitFor(ctx, 300, () -> LogTap.since(mark).stream()
                        .filter(l -> l.contains("trap exit: ran on out")).count() >= want);
                c.note(label + ": run " + want + " ran on out " + ran + " at " + relPos(ctx));
                check(ran, label + ": run " + want + " never ran on out of the pair");
                ctx.waitTicks(8);
                resetRoutes(ctx);
                writeRoute(ctx, List.of(s0, n2, n3));
            }
            ctx.waitTicks(3);
            long to = System.nanoTime();
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            int warps = delta(before, "etherwarps");
            int shared = 0;
            int walkPackets = 0;
            boolean feat = false;
            boolean mine = false;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                String ty = x.type();
                if (ty.contains("client_tick_end")) {
                    shared += feat && mine ? 1 : 0;
                    feat = false;
                    mine = false;
                    continue;
                }
                if (x.nanos() < from || x.nanos() > to) {
                    continue;
                }
                boolean f = ty.contains("player_input") || ty.contains("move_player");
                walkPackets += f ? 1 : 0;
                feat |= f;
                mine |= ty.contains("use_item") || ty.contains("interact") || ty.contains("attack")
                        || ty.contains("set_carried_item") || ty.contains("container_click") || ty.contains("accept_teleport");
            }
            boolean aligned = LogTap.since(mark).stream().anyMatch(l -> l.contains("aligning onto it") || l.contains("align starts"));
            c.note(label + ": walk packets on the wire " + walkPackets + ", server etherwarps " + warps
                    + ", wire ticks carrying a walk packet and his " + shared + ", aligned " + aligned);
            check(!aligned, label + ": the exit pair aligned onto its second node");
            check(logHas(mark, "Node #3 WALK"), label + ": the WALK node after the pair never began");
            check(walkPackets > 0, label + ": no walk packet on the wire in the exit run");
            check(warps == 0, label + ": the server made " + warps + " etherwarp(s) in a trap room");
            if (act != null) {
                check(shared > 0, label + ": no server tick in the exit run carried both a walk packet and his (" + st.report() + ")");
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            if (ownClickFlags) {
                Scenario.acceptedFlag = l -> l.contains("MultiActionsC");
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1129-pearlnode* (mod ac-trap-1129): a route's USE_ITEM ender pearl node. The look it throws with is now
     * picked at throw time ({@code autoroutes/PearlAim}: the saved look or one near it that survives the server's throw
     * spread), so the turn and the use_item carry other angles than the saved ones. Passes when the "pearl look" line is
     * there (the aim acted), a use_item went out on the wire, the server threw a pearl and GrimAC is silent. With
     * {@code act}: his own action goes into every client tick from the route's first, and the wire must show both.
     * {@code second}: a second pearl node stacked on the same tile, thrown right after the first.
     */
    private static void casePearlNode(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        String label = "pearlnode" + (act == null ? "" : " " + act) + (second ? " second" : "");
        boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
        // His inventory click while movement keys are held (the harness walks him onto the start node) is GrimAC
        // MultiActionsC from his own click: the trap-walk control shows it first and only then is it accepted here.
        boolean ownClickFlags = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK && trapControl(c, act, "MultiActionsC");
        trapRoom(ctx, false);
        resetRoutes(ctx);
        arena(ctx, false);
        // a pearl's landing costs health: seven rows in one session would kill him
        c.server().command("effect give @a minecraft:resistance 120 4 true");
        session.hx().call("give", "slot", 5, "count", 16, "stack", "minecraft:ender_pearl[custom_data={id:\"ENDER_PEARL\"}]");
        ctx.waitTicks(5);
        dev.testkit.gametest.SameTick st = null;
        try {
            float yaw = relYawTo(6, 6, 10, 6);
            JsonObject p1 = node("USE_ITEM", 6, 6, yaw, 20f);
            p1.addProperty("item", "ENDER_PEARL");
            p1.addProperty("start", true);
            JsonObject p2 = node("USE_ITEM", 6, 6, yaw, 20f);
            p2.addProperty("item", "ENDER_PEARL");
            JsonObject land = node("ROTATE", 10, 6, yaw, 0f);
            writeRoute(ctx, second ? List.of(p1, p2, land) : List.of(p1, land));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            tpRel(ctx, 6.5, 4.2, 0f, 0f);
            ctx.waitTicks(6);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // his target stands on the throw line, 1.6 from the node: under his crosshair once the node has turned him
                double[] z = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 a = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                            new Object[]{frame, new Vec3(8.1, F, 6.5)});
                    return new double[]{a.x, a.y, a.z};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                // and one where he looks as he walks in (his view stays there while the node turns the body)
                double[] w = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 a = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                            new Object[]{frame, new Vec3(6.5, F, 8.1)});
                    return new double[]{a.x, a.y, a.z};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", w[0], w[1], w[2]));
                ctx.waitTicks(5);
            }
            if (act != null) {
                // his action starts a step before the node's ring, so it is in the tick the node swaps, turns and throws
                Vec3 nodeAt = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                            new Object[]{frame, new Vec3(6.5, F, 6.5)});
                });
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 7, 8)
                        .armedBy(() -> Math.hypot(mc.player.getX() - nodeAt.x, mc.player.getZ() - nodeAt.z) < 1.0));
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            long mark = LogTap.mark();
            Vec3 at0 = ctx.computeOnClient(mc -> mc.player.position());
            walkOnto(ctx, 6.5, 4.2, 6, 6);
            if (tp) {
                // a teleport accept in the node's ticks: the server puts him back where he stands
                session.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                        (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                        "yaw", lookYaw, "pitch", lookPitch);
            }
            boolean sent = waitFor(ctx, 80, () -> logHas(mark, "ENDER_PEARL sent"));
            ctx.waitTicks(second ? 45 : 30);   // the flight, and the second throw's
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            long uses = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).count();
            long looks = LogTap.since(mark).stream().filter(l -> l.contains(" pearl look ")).count();
            long sends = LogTap.since(mark).stream().filter(l -> l.contains("ENDER_PEARL sent")).count();
            Vec3 at1 = ctx.computeOnClient(mc -> mc.player.position());
            double moved = Math.hypot(at1.x - at0.x, at1.z - at0.z);
            int shared = 0;
            int usesInTick = 0;
            boolean mine = false;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                String ty = x.type();
                if (ty.contains("client_tick_end")) {
                    shared += usesInTick > 0 && (mine || usesInTick > 1) ? 1 : 0;
                    usesInTick = 0;
                    mine = false;
                    continue;
                }
                usesInTick += ty.equals("minecraft:use_item") ? 1 : 0;
                mine |= ty.contains("interact") || ty.contains("attack") || ty.contains("set_carried_item")
                        || ty.contains("container_click") || ty.contains("accept_teleport");
            }
            c.note(label + ": wire ticks carrying a use_item and another action packet " + shared);
            c.note(label + ": pearl look line(s) " + looks + ", ENDER_PEARL sent " + sends + ", use_item on the wire " + uses
                    + ", he ends " + String.format(Locale.ROOT, "%.2f", moved) + " from where he started, "
                    + String.join(" | ", LogTap.since(mark).stream().filter(l -> l.contains(" pearl look ")).toList()));
            check(uses >= 1, label + ": no use_item on the wire");
            // His own right click or hotbar swap can take the hand off the pearl, and an open inventory holds the route:
            // those rows judge the wire and GrimAC; the others must throw.
            if (act == null || tp || act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                check(sent && looks >= (second ? 2 : 1), label + ": the pearl node never picked its look and threw (looks "
                        + looks + ", sent " + sends + ")");
                check(sends >= (second ? 2 : 1), label + ": expected " + (second ? 2 : 1) + " throw(s), got " + sends);
                check(moved > 0.5, label + ": no pearl carried him (" + moved + ")");
            }
            if (act != null) {
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            if (ownClickFlags) {
                Scenario.acceptedFlag = l -> l.contains("MultiActionsC");
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            session.hx().call("give", "slot", 5, "count", 1, "stack", "minecraft:air");
            c.server().command("effect clear @a minecraft:resistance");
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1129-refusednl*: an ETHERWARP node with NO recorded landing whose warp the server refuses (a stone wall
     * at x 10 across the line that only the server has; five wide, the node fires anywhere in its ring) is sent again with
     * the same look once the wall is gone, and lands in column 14. With {@code act}: his action is armed by the resend's log line and goes into
     * the resend's tick; the wire must show the resend and his packet. {@code again}: the column stays for the first resend
     * too, so the second resend is the one that lands.
     */
    private static void caseRefusedNoLanding(Session c, dev.testkit.gametest.SameTick.Act act, boolean again) {
        ClientGameTestContext ctx = c.ctx();
        String label = "refusednl" + (act == null ? "" : " " + act) + (again ? " again" : "");
        String resend = "no recorded landing, so the same look";
        resetRoutes(ctx);
        arena(ctx, false);
        JsonObject n = ew(6, 6, 14, 6, true);
        n.remove("landing");
        writeRoute(ctx, List.of(n));
        dev.testkit.gametest.SameTick st = null;
        List<String> ghost = new ArrayList<>();
        List<String> clear = new ArrayList<>();
        List<BlockPos> ghostReal = new ArrayList<>();
        ctx.runOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            for (int z = 4; z <= 8; z++) {
                for (int y = F; y <= F + 2; y++) {
                    BlockPos r = real(frame, 10, y, z);
                    ghostReal.add(r);
                    ghost.add(spec(r, "minecraft:stone"));
                    clear.add(spec(r, "minecraft:air"));
                }
            }
        });
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ensureInRoom(ctx);
            tpRel(ctx, 6.5, 4.4, 0f, 0f);
            session.hx().call("dungeon.blocks", "blocks", ghost);
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ghostReal.forEach(r -> mc.level.setBlock(r, net.minecraft.world.level.block.Blocks.AIR
                    .defaultBlockState(), 3)));
            ctx.waitTicks(1);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // His target across the warp's line past the node, wide enough for anywhere the node fires in its ring.
                Vec3 at = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, 8.4, (double) F, 6.5});
                });
                c.server().command(String.format(Locale.ROOT, "summon iron_golem %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", at.x, at.y, at.z));
                ctx.waitTicks(5);
            }
            JsonObject before = stats();
            long m = LogTap.mark();
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4)
                        .armedBy(() -> logHas(m, resend)));
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // The golem is under his crosshair only once the route has turned him; a click in the air counts too.
                    st.digAnywhereWhen(() -> true);
                }
                if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    // Only behind the resend's own use: a click every tick before it holds the keys up and the use never goes.
                    st.behindFeature();
                }
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            walkOnto(ctx, 6.5, 4.4, 6, 6);
            boolean acted = waitFor(ctx, 60, () -> logHas(m, "ETHERWARP acted"));
            if (again) {
                // The first resend goes against the column as well; it is taken away once the server has had it.
                waitFor(ctx, 60, () -> logHas(m, resend));
                ctx.waitTicks(4);
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                // A teleport accept in the resend's ticks: the server puts him where he stands, looking as he does.
                waitFor(ctx, 60, () -> logHas(m, resend));
                session.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                        (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                        "yaw", lookYaw, "pitch", lookPitch);
            }
            session.hx().call("dungeon.blocks", "blocks", clear);
            Vec3 landed = null;
            for (int i = 0; i <= 80 && landed == null; i++) {
                Vec3 p = relPos(ctx);
                landed = Math.floor(p.x) == 14 && Math.abs(p.z - 6.5) < 1.5 && Math.abs(p.y - F) < 0.2 ? p : null;
                if (landed == null) {
                    ctx.waitTicks(1);
                }
            }
            ctx.waitTicks(6);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            long uses = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).count();
            long resends = LogTap.since(m).stream().filter(l -> l.contains(resend)).count();
            boolean timedOut = logHas(m, "no landing after");
            int warps = delta(before, "etherwarps");
            int refused = delta(before, "etherwarpMisses");
            c.note(String.format(Locale.ROOT, "%s: acted %s, server refused %d, resends %d, use_item on the wire %d, server warps %d,"
                    + " landed %s at %s, timed out %s", label, acted, refused, resends, uses, warps, landed != null, relPos(ctx), timedOut));
            check(acted, label + ": the etherwarp node never sent its warp");
            check(refused >= (again ? 2 : 1), label + ": the server refused " + refused + " warp(s) - the wall was not in its way (nothing tested)");
            check(resends >= (again ? 2 : 1), label + ": the refused warp was resent " + resends + " time(s)");
            check(uses >= resends + 1, label + ": the wire shows " + uses + " use_item for " + (resends + 1) + " warp(s)");
            check(!timedOut, label + ": it waited out the landing timeout");
            // His own right click is a warp of its own: only where the route's landing is judged does it not count.
            check(landed != null || act == dev.testkit.gametest.SameTick.Act.USE, label + ": never landed in column 14, at "
                    + relPos(ctx));
            check(warps >= 1, label + ": the server made no etherwarp");
            if (act != null) {
                dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            noteFlags(c, List.of());
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            session.hx().call("dungeon.blocks", "blocks", clear);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            resetRoutes(ctx);
        }
    }
    /**
     * The control for 62-argrim-1122-trapwalkalign-same-click: a trap-room WALK followed by a WALK (no align runs) with his
     * inventory click in the walk's ticks. Returns whether GrimAC drew MultiActionsC from it; checks the walk ran, no align
     * ran and his click and a walk packet shared a server tick, so a "yes" is his own click's flag.
     */
    private static boolean trapControl(Session c, dev.testkit.gametest.SameTick.Act act, String flag) {
        ClientGameTestContext ctx = c.ctx();
        int flags0 = c.scenario().flags().size();
        JsonObject w = node("WALK", 14, 8, 90f, 0f);
        w.addProperty("start", true);
        writeRoute(ctx, List.of(w, node("WALK", 9, 7, 90f, 0f)));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
        int aligns0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "walkAligns"));
        dev.testkit.gametest.SameTick st = ctx.computeOnClient(mc -> {
            dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act,
                    1, p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                            || p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket, 7, 8)
                    .armedBy(() -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            if (act != dev.testkit.gametest.SameTick.Act.ATTACK) {
                t.allow(4);
            }
            return t;
        });
        try {
            walkOnto(ctx, 14.5, 5.5, 14, 8);
            for (int t = 0; t < 120; t++) {
                if (t >= 1 && act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // His target stands 1.6 along the CLIENT's own view yaw, put there every tick the way the align row
                    // places its zombie (acrev-trap-1122: moved along the server's body look it trailed his crosshair and
                    // his click landed in 0-1 walk ticks run to run; an interaction box he attacked every tick drew
                    // Simulation .05 in the walk, the zombie the align row uses draws none).
                    double[] z = ctx.computeOnClient(mc -> {
                        float vy = (Float) ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewYaw");
                        double yr = Math.toRadians(Float.isNaN(vy) ? mc.player.getYRot() : vy);
                        return new double[]{mc.player.getX() - Math.sin(yr) * 1.6, mc.player.getY(),
                                mc.player.getZ() + Math.cos(yr) * 1.6};
                    });
                    c.server().command(t == 1
                            ? String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                            + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2])
                            : String.format(Locale.ROOT, "tp @e[tag=sametick] %.3f %.3f %.3f", z[0], z[1], z[2]));
                }
                if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "isRunning")) && t > 5) {
                    break;
                }
                ctx.waitTick();
            }
            ctx.waitTicks(3);
        } finally {
            ctx.runOnClient(mc -> st.close());
            c.server().command("kill @e[tag=sametick]");
        }
        ctx.waitTicks(10);
        int aligns = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "walkAligns")) - aligns0;
        List<String> f = c.scenario().flags();
        long multi = f.subList(Math.min(flags0, f.size()), f.size()).stream().filter(l -> l.contains(flag)).count();
        c.note("trapwalkalign control (WALK next, no align): aligns " + aligns + ", " + st.report() + ", " + flag + " "
                + multi);
        check(aligns == 0, "trapwalkalign control: an align ran before a WALK (" + aligns + ")");
        check(st.done() > 0 && st.both() > 0, "trapwalkalign control: his action never shared a tick with the walk ("
                + st.report() + ")");
        resetRoutes(ctx);
        ctx.waitTicks(10);
        return multi > 0;
    }

    /**
     * 62-argrim-1101-trapbox (to-do Doc: "make it so i can add a node with something like w3 l3 and such for all nodes but
     * only in trap"). Outside a trap room "/ar add walk w3 l3" is refused and adds nothing. In one, "/ar add breaker w3 l3"
     * and "/ar add walk w5 l5" are added with their boxes, the file keeps them ("box", width, length), and the walk's 5x5
     * box fires from 2 blocks off its center - outside the plain ring, inside the box.
     */
    private static void caseTrapBox(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        try {
            tpRel(ctx, 14.5, 8.5, 0f, 0f);
            long m0 = LogTap.mark();
            cmd(ctx, "/ar add walk w3 l3");
            ctx.waitTicks(5);
            int outside = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.AutoRoutesFeature", "currentRouteNodes")).size());
            check(outside == 0 && logHas(m0, "box size outside a trap room"), "a boxed node was added outside a trap room ("
                    + outside + " nodes)");
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test reset"}));

            trapRoom(ctx, true);
            tpRel(ctx, 20.5, 20.5, 0f, 0f);
            cmd(ctx, "/ar add breaker w3 l3");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test reset"}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.AutoRoutesFeature", "setEditMode",
                    new Class<?>[]{boolean.class}, new Object[]{false}));
            tpRel(ctx, 14.5, 8.5, 90f, 0f);
            cmd(ctx, "/ar add walk w5 l5");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test reset"}));
            String saved = ctx.computeOnClient(mc -> {
                try {
                    return Files.readString((Path) ModUnderTest.staticCall(STORE, "routesFile"), StandardCharsets.UTF_8);
                } catch (java.io.IOException e) {
                    return "unreadable: " + e;
                }
            });
            JsonArray nodes = com.google.gson.JsonParser.parseString(saved).getAsJsonObject().getAsJsonObject("routes")
                    .getAsJsonObject(room).getAsJsonArray("nodes");
            c.note("saved: " + nodes);
            check(nodes.size() == 2, "expected the breaker and the walk saved, got " + nodes.size());
            JsonObject br = nodes.get(0).getAsJsonObject();
            JsonObject wk = nodes.get(1).getAsJsonObject();
            check(br.has("box") && br.get("width").getAsDouble() == 3.0 && br.get("length").getAsDouble() == 3.0,
                    "the breaker's 3x3 box was not saved: " + br);
            check(wk.has("box") && wk.get("width").getAsDouble() == 5.0 && wk.get("length").getAsDouble() == 5.0,
                    "the walk's 5x5 box was not saved: " + wk);
            // Reload from the file (the boxes must come back), make the walk the start node, and walk into its box's edge.
            wk.addProperty("start", true);
            tpRel(ctx, 24.5, 24.5, 0f, 0f); // off the box first: a reload while he stands in it fires it there
            writeRoute(ctx, List.of(wk));
            long m1 = LogTap.mark();
            startSampling(ctx);
            // From rel z 3.5 straight up +z at x 16.5: 2 blocks beside the node's center line, inside W5, outside a ring.
            walkOnto(ctx, 16.5, 3.5, 16, 8);
            Vec3 at = relPos(ctx); // where it fired: walkOnto returns the tick the route is running
            boolean fired = waitFor(ctx, 40, () -> logHas(m1, "WALK acted"));
            ctx.waitTicks(20);
            List<Sample> s = stopSampling(ctx);
            c.note(String.format(Locale.ROOT, "box walk fired %s at rel %.2f, %.2f (center 14.5, 8.5)", fired, at.x, at.z));
            check(fired, "the 5x5 walk node did not fire from 2 blocks off its center");
            check(Math.abs(at.x - 14.5) > 1.0, String.format(Locale.ROOT,
                    "it fired too close to the center to prove the box (rel x %.2f)", at.x));
            noteFlags(c, s);
        } finally {
            trapRoom(ctx, false);
            resetRoutes(ctx);
        }
    }

    /**
     * Inventory Walk + a running route (iw-campaign-1027): {@code /ar add walk} sprints him along +z; six ticks in he opens
     * his inventory (the route's input mixin keeps driving him), makes three clicks and closes it while the route still
     * runs. Every click and the close must reach the server with no movement in the input it last had (what MultiActionsC/D
     * flag), the items must move, and he must still get down the arena.
     */
    private static void caseInvWalk(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        ctx.waitTicks(5);
        // Main-inventory slots only: the session's hotbar (AOTV, tools) is what the later route cases use.
        c.server().command("item replace entity @p inventory.0 with minecraft:stone 32");
        c.server().command("item replace entity @p inventory.1 with minecraft:dirt 16");
        c.server().command("item replace entity @p inventory.10 with minecraft:air");
        c.server().command("item replace entity @p inventory.11 with minecraft:air");
        c.server().sync(10);
        ctx.waitTicks(10);
        String iwCfg = "com.killer560.hub.invwalk.InventoryWalkConfig";
        String iw = "com.killer560.hub.invwalk.InventoryWalkFeature";
        ctx.runOnClient(mc -> {
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", true);
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setStopToClick", true);
            dev.testkit.gametest.mod.Mod.setField(iw, "heldForTest", java.util.Set.of());
        });
        try {
            Vec3 from = relPos(ctx);
            startSampling(ctx);
            cmd(ctx, "/ar add walk");
            ctx.waitTicks(6);
            ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc,
                    new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(2);
            boolean runningInScreen = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            Vec3 opened = relPos(ctx);
            int[][] clicks = {{9, 0}, {19, 0}, {10, 1}};
            for (int[] k : clicks) {
                ctx.runOnClient(mc -> mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, k[0], k[1],
                        net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player));
                ctx.waitTicks(3);
            }
            // Put the half stack of dirt down, then close while the route still drives him.
            ctx.runOnClient(mc -> mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, 20, 0,
                    net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player));
            ctx.waitTicks(2);
            boolean runningAtClose = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            Vec3 atClose = relPos(ctx);
            ctx.runOnClient(mc -> dev.testkit.compat.McCompat.screen(mc).onClose());
            ctx.waitTicks(40);
            List<Sample> s = stopSampling(ctx);
            Vec3 after = relPos(ctx);
            List<JsonObject> cl = c.events("container.click");
            List<JsonObject> cc = c.events("container.close");
            long movingClicks = cl.stream().filter(GrimAutoRoutesTests::serverHadHimMoving).count();
            long movingCloses = cc.stream().filter(GrimAutoRoutesTests::serverHadHimMoving).count();
            JsonObject st = c.hx().call("player.state").getAsJsonObject();
            String inv19 = st.getAsJsonArray("inventory").get(19).getAsString();
            String inv20 = st.getAsJsonArray("inventory").get(20).getAsString();
            c.note(String.format(Locale.ROOT, "invwalk: route running in the screen %s / at the close %s; moved %.2f before the "
                            + "screen, %.2f with it open, %.2f overall; %d click(s) on the server (%d moving), %d close(s) (%d "
                            + "moving); inventory 19=%s 20=%s", runningInScreen, runningAtClose, opened.z - from.z,
                    atClose.z - opened.z, after.z - from.z, cl.size(), movingClicks, cc.size(), movingCloses, inv19, inv20));
            printTrace("invwalk", s);
            // A route stops when a screen it did not open comes up (RouteExecutor: "a screen opened"; only a route chest's
            // window keeps it running), so here Inventory Walk is his own walking, not the route's.
            check(opened.z - from.z > 1.0, "the route never moved him before the screen - the case proves nothing");
            check(!runningInScreen, "the route kept running under his inventory (it stops on a screen it did not open)");
            // Inventory Walk closes container 0 after each batch of clicks it flushes (invwalkclean-1109: own-inventory clicks, then
            // a close, while the screen stays open client-side), so one close per batch plus his own: at least one, never more than
            // a close per click (argrimiw-1110; the old 1-close expectation was from when clicks waited for his real close).
            check(cl.size() == 4 && cc.size() >= 1 && cc.size() <= cl.size(), "not every click and the close reached the server: "
                    + cl.size() + " / " + cc.size());
            check(movingClicks == 0 && movingCloses == 0, "a click or the close reached the server while it had him moving ("
                    + movingClicks + " / " + movingCloses + ")");
            check(inv19.equals("minecraft:stone*32") && inv20.equals("minecraft:dirt*8"), "the items did not move: 19=" + inv19
                    + " 20=" + inv20);
            noteFlags(c, s);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged the inventory part");
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.gametest.mod.Mod.setField(iw, "heldForTest", null);
                dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", false);
                if (dev.testkit.compat.McCompat.screen(mc) != null) {
                    dev.testkit.compat.McCompat.screen(mc).onClose();
                }
            });
            ctx.waitTicks(5);
            c.server().command("item replace entity @p inventory.0 with minecraft:air");
            c.server().command("item replace entity @p inventory.1 with minecraft:air");
            c.server().command("item replace entity @p inventory.10 with minecraft:air");
            c.server().command("item replace entity @p inventory.11 with minecraft:air");
        }
    }

    /** 62-argrim-play with Inventory Walk on (Stop To Click), forward held in any screen: judged by casePlay's own checks. */
    private static void caseInvWalkPlay(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String iwCfg = "invwalk.InventoryWalkConfig";
        String iw = "invwalk.InventoryWalkFeature";
        ctx.runOnClient(mc -> {
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", true);
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setStopToClick", true);
            dev.testkit.gametest.mod.Mod.setField(iw, "heldForTest", java.util.Set.of("key.forward"));
        });
        long held0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "clicksHeld")).longValue()
                + ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "closesHeld")).longValue());
        long act0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "activations")).longValue());
        long act1 = -1;
        try {
            casePlay(c);
        } finally {
            long held1 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "clicksHeld")).longValue()
                    + ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "closesHeld")).longValue());
            act1 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "activations")).longValue());
            c.note("invwalk + play: Inventory Walk activated " + (act1 - act0) + " time(s), held " + (held1 - held0)
                    + " click/close packet(s) for a still tick");
            ctx.runOnClient(mc -> {
                dev.testkit.gametest.mod.Mod.setField(iw, "heldForTest", null);
                dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", false);
            });
        }
        c.check(act1 - act0 > 0, "Inventory Walk never activated during the play (" + (act1 - act0) + "): the case judged a walk it did not affect");
    }

    private static boolean serverHadHimMoving(JsonObject e) {
        String in = e.has("serverInput") ? e.get("serverInput").getAsString() : "";
        return in.contains("forward") || in.contains("back") || in.contains("left") || in.contains("right")
                || in.contains("jump") || in.contains("sneak") || (e.has("sprinting") && e.get("sprinting").getAsBoolean());
    }

    /**
     * Mod rule (killer560, 2026-10-06): a server correction never stops a route - chat line, the correction alarm, and the
     * route carries on from where the server put him. Two setbacks (a server {@code tp} a block back, the same position
     * packet a setback is) 8 ticks apart while {@code /ar add walk} sprints him along +z: the route must still be running
     * after both, he must still get down the arena, and each must be reported. Expecting flags: the tp itself is the
     * server's doing, and GrimAC may well have an opinion on a sprint that was moved under it.
     */
    private static void caseCorrection(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        ctx.waitTicks(5);
        Vec3 from = relPos(ctx);
        long mark = LogTap.mark();
        int alarmsBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"));
        int reportsBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports"));
        startSampling(ctx);
        cmd(ctx, "/ar add walk");
        ctx.waitTicks(8);
        Vec3 beforeFirst = relPos(ctx);
        c.server().command("execute as @p at @s run tp @s ~ ~ ~-1");
        ctx.waitTicks(8);
        boolean runningBetween = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        c.server().command("execute as @p at @s run tp @s ~ ~ ~-1");
        ctx.waitTicks(6);
        boolean runningAfter = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        ctx.waitTicks(60);
        List<Sample> s = stopSampling(ctx);
        Vec3 after = relPos(ctx);
        int alarms = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"))
                - alarmsBefore;
        int reports = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports")) - reportsBefore;
        long reportLines = LogTap.since(mark).stream().filter(l -> l.contains("[Correction] Auto Routes:")).count();
        boolean chatLine = logHasAll(mark, "[CHAT]", "Server correction:");
        // "Stopped: null" is the walk completing at the far wall; any other reason is a real stop.
        boolean stopLine = LogTap.since(mark).stream().anyMatch(l -> l.contains("[AutoRoutes] Stopped: ")
                && !l.contains("[AutoRoutes] Stopped: null"));
        c.note(String.format(Locale.ROOT, "two setbacks: z %.2f at the first, %.2f -> %.2f overall; running between=%s,"
                        + " after=%s; reports %d (%d log line(s)), chat line=%s, alarms %d, stop line=%s",
                beforeFirst.z, from.z, after.z, runningBetween, runningAfter, reports, reportLines, chatLine, alarms,
                stopLine));
        check(beforeFirst.z - from.z > 1.0, "the walk never moved him before the first setback - the case proves nothing");
        check(runningBetween && runningAfter, "a correction stopped the route (running between=" + runningBetween
                + ", after=" + runningAfter + ")");
        check(!stopLine, "the route logged a stop (other than completing) after the setbacks");
        check(after.z - from.z > 12, "the walk did not carry on after the setbacks (from " + from + " to " + after + ")");
        check(reports >= 2 && reportLines >= 2 && chatLine, "each correction must be reported with a chat line (reports "
                + reports + ", log lines " + reportLines + ", chat line " + chatLine + ")");
        check(alarms >= 1, "the correction alarm never played");
        noteFlags(c, s);
    }

    /** /ar add boom at cracked bricks: START/ABORT + swing, the server's Superboom clears them. */
    private static void caseBoom(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        setBlocks(ctx, Map.of(new int[]{22, F, 20}, "minecraft:cracked_stone_bricks",
                new int[]{22, F + 1, 20}, "minecraft:cracked_stone_bricks"));
        JsonObject before = stats();
        tpRel(ctx, 20.5, 20.5, -90f, 0f);
        ctx.waitTicks(5);
        startSampling(ctx);
        cmd(ctx, "/ar add boom");
        boolean broke = waitFor(ctx, 60, () -> blockAir(ctx, 22, F + 1, 20) && blockAir(ctx, 22, F, 20));
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        printTrace("boom", s);
        check(broke, "/ar add boom did not blow the cracked bricks in front of him");
        check(delta(before, "superbooms") == 1, "the server ran " + delta(before, "superbooms") + " superboom(s)");
        c.note("boom: " + count(s, "player_action") + " player_action, " + count(s, dev.testkit.compat.McPackets.swingId()) + " swing; bricks gone");
        noteFlags(c, s);
    }

    /**
     * boom-eye-1020: an etherwarp onto a tile (its sneak still held), then two booms recorded standing at 30 degrees down,
     * east and west, each onto a cracked stone brick in the floor three blocks out. From the sneaking eye the recorded
     * look meets the floor a block short (plain stone: the server's Superboom blows nothing there), so the boom must aim
     * at the recorded block with a look of its own - and GrimAC must say nothing about that turn and dig.
     */
    private static void caseBoomSneak(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        setBlocks(ctx, Map.of(new int[]{13, F - 1, 14}, "minecraft:cracked_stone_bricks",
                new int[]{7, F - 1, 14}, "minecraft:cracked_stone_bricks"));
        writeRoute(ctx, List.of(ew(6, 14, 10, 14, true), node("BOOM", 10, 14, relYawTo(10, 14, 13, 14), 30f),
                node("BOOM", 10, 14, relYawTo(10, 14, 7, 14), 30f)));
        JsonObject before = stats();
        long m = LogTap.mark();
        startSampling(ctx);
        warpOnto(ctx, 6.5, 18.5, 6, 14);
        boolean gone = waitFor(ctx, 80, () -> blockAir(ctx, 13, F - 1, 14) && blockAir(ctx, 7, F - 1, 14));
        ctx.waitTicks(10);
        cmd(ctx, "/ar stop");
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        printTrace("boomsneak", s);
        for (String l : LogTap.since(m)) {
            if (l.contains("BOOM") || l.contains("Boom")) {
                System.out.println("[62-argrim] boomsneak log: " + l);
            }
        }
        long booms = delta(before, "superbooms");
        check(logHas(m, "Node #2 BOOM acted") && logHas(m, "Node #3 BOOM acted"), "the two booms did not both act");
        check(gone, "the cracked bricks the booms were recorded on were not both blown (east "
                + blockAir(ctx, 13, F - 1, 14) + ", west " + blockAir(ctx, 7, F - 1, 14) + ")");
        c.note("boomsneak: " + booms + " superboom(s) on the server, " + count(s, "player_action") + " player_action; both "
                + "recorded bricks gone " + gone);
        noteFlags(c, s);
    }

    /**
     * sarcophagus-boom-nochange-1126: an etherwarp onto a tile, then two booms at two cracked walls. The test server drops a
     * Superboom within 12 ticks of the last one, so boom #2 changes nothing; the mod must send it again (16+ ticks later) and
     * blow wall 2, GrimAC saying nothing, with his own action (act) in the same ticks as the boom's dig.
     */
    private static void caseBoomRetry(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        setBlocks(ctx, Map.of(new int[]{10, F, 17}, "minecraft:cracked_stone_bricks",
                new int[]{10, F + 1, 17}, "minecraft:cracked_stone_bricks",
                new int[]{10, F, 11}, "minecraft:cracked_stone_bricks",
                new int[]{10, F + 1, 11}, "minecraft:cracked_stone_bricks"));
        writeRoute(ctx, List.of(ew(6, 14, 10, 14, true), node("BOOM", 10, 14, relYawTo(10, 14, 10, 17), 0f),
                node("BOOM", 10, 14, relYawTo(10, 14, 10, 11), 0f)));
        c.hx().call("dungeon.reset");
        JsonObject gap = new JsonObject();
        gap.addProperty("ticks", 12);
        c.hx().call("dungeon.boomGap", gap);
        dev.testkit.gametest.SameTick st = null;
        long m = LogTap.mark();
        try {
            if (act != null) {
                // his action starts when the feature logs that it sends the dropped boom again (not during the start warp:
                // his use with the AOTV in hand is his own warp, which left the route with no boom to send)
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket ap
                                    && ap.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
                                    .Action.START_DESTROY_BLOCK, 0, 1)
                            .armedBy(() -> LogTap.since(m).stream().anyMatch(l -> l.contains("sending it again")));
                    t.allow(6);
                    return t;
                });
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            }
            startSampling(ctx);
            warpOnto(ctx, 6.5, 18.5, 6, 14);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // a mob in front of his view for his left click to land on (his view, not the body the route turns)
                // all four sides at 1.2 blocks (~ is world-aligned): his view can point any way and the pitch falls on one
                for (String d : new String[]{"~1.2 ~ ~", "~-1.2 ~ ~", "~ ~ ~1.2", "~ ~ ~-1.2"}) {
                    c.server().command("execute as @p at @p run summon zombie " + d + " {NoAI:1b,Invulnerable:1b,Silent:1b}");
                }
            }
            boolean gone = waitFor(ctx, 160, () -> blockAir(ctx, 10, F + 1, 17) && blockAir(ctx, 10, F + 1, 11)
                    && blockAir(ctx, 10, F, 17) && blockAir(ctx, 10, F, 11));
            ctx.waitTicks(10);
            cmd(ctx, "/ar stop");
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("boomretry", s);
            JsonObject stats = stats();
            long again = LogTap.since(m).stream().filter(l -> l.contains("sending it again")).count();
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "boomretry " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            c.note("boomretry: " + stats.get("superbooms").getAsInt() + " superboom(s) went off, " + stats.get("boomDrops")
                    .getAsInt() + " dropped, resent " + again + ", both walls gone " + gone);
            check(stats.get("boomDrops").getAsInt() >= 1, "the server dropped no boom, so the case proves nothing");
            check(again >= 1, "boom #2 was dropped but never sent again");
            check(gone, "the dropped boom's wall still stands (east " + blockAir(ctx, 10, F + 1, 17) + ", other "
                    + blockAir(ctx, 10, F + 1, 11) + ")");
            noteFlags(c, s);
        } finally {
            c.server().command("kill @e[type=minecraft:zombie]"); // a left one takes the next case's right click
            c.hx().call("dungeon.boomGap", new JsonObject());
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
        }
    }

    /**
     * twoautos-1202 (a teammate's Spider, 12-02): boom #5 went 5 ticks after #4 and changed nothing, no cracked brick stood
     * near it, so it read as "nothing left to blow" and the etherwarp behind it was held 20 s by its block. Here boom #2's
     * target is a crypt lid in the next etherwarp's line and the server drops that boom: it must go once more, 16+ ticks
     * later, then the warp. {@code once}: every later boom is dropped too, and there is still only one resend.
     * {@code late}: the server takes boom #2, but everything it sends arrives 800 ms late: no resend.
     */
    private static void caseBoomLid(Session c, String how, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        boolean once = how.equals("once");
        boolean late = how.equals("late");
        resetRoutes(ctx);
        arena(ctx, false);
        setBlocks(ctx, Map.of(new int[]{10, F, 17}, "minecraft:cracked_stone_bricks",
                new int[]{10, F + 1, 17}, "minecraft:cracked_stone_bricks",
                new int[]{10, F, 11}, "minecraft:smooth_stone_slab[type=double]"));
        JsonObject warp = ew(10, 14, 10, 8, false);
        warp.addProperty("placeEye", String.format(Locale.US, "%.3f %.3f %.3f", 10.5, F + 1.27, 14.5));
        writeRoute(ctx, List.of(ew(6, 14, 10, 14, true), node("BOOM", 10, 14, relYawTo(10, 14, 10, 17), 0f),
                node("BOOM", 10, 14, relYawTo(10, 14, 10, 11), 20f), warp));
        c.hx().call("dungeon.reset");
        JsonObject gap = new JsonObject();
        gap.addProperty("ticks", late ? 0 : once ? 10_000 : 12);
        c.hx().call("dungeon.boomGap", gap);
        dev.testkit.gametest.SameTick st = null;
        long m = LogTap.mark();
        try {
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket ap
                                    && ap.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
                                    .Action.START_DESTROY_BLOCK, 0, 1)
                            // his left click before the resend begins is the route's own skip click (taken, never sent)
                            .armedBy(() -> logHas(m, "sent once more first")
                                    || act != dev.testkit.gametest.SameTick.Act.ATTACK && resendDue(m));
                    t.allow(act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? 1 : 6);
                    return t;
                });
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            }
            startSampling(ctx);
            warpOnto(ctx, 6.5, 18.5, 6, 14);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                for (String d : new String[]{"~1.2 ~ ~", "~-1.2 ~ ~", "~ ~ ~1.2", "~ ~ ~-1.2"}) {
                    c.server().command("execute as @p at @p run summon zombie " + d + " {NoAI:1b,Invulnerable:1b,Silent:1b}");
                }
            }
            if (late) {
                check(waitFor(ctx, 80, () -> booms(m) >= 2), "boom #2 was never sent");
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(800));
            }
            int[] tps = {0};
            boolean gone = waitFor(ctx, once ? 120 : 160, () -> {
                if (act == dev.testkit.gametest.SameTick.Act.TP && tps[0] < 9 && logHas(m, "sent once more first")
                        && tps[0]++ % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                return blockAir(ctx, 10, F, 11);
            });
            boolean landed = waitFor(ctx, once ? 5 : 60, () -> Math.floor(relPos(ctx).z) == 8);
            ctx.waitTicks(10);
            Vec3 at = relPos(ctx);
            cmd(ctx, "/ar stop");
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("boomlid", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("BOOM") || l.contains("Boom") || l.contains("stands in the")) {
                    System.out.println("[62-argrim] boomlid log: " + l);
                }
            }
            int drops = stats().get("boomDrops").getAsInt();
            long sends = booms(m);
            long again = LogTap.since(m).stream().filter(l -> l.contains("sent once more first")).count();
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "boomlid " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            c.note("boomlid " + how + ": " + sends + " boom(s) sent, " + again + " resent, " + drops + " dropped, lid gone " + gone
                    + ", warp landed " + landed + ", at " + at);
            check(gone != once, "lid gone " + gone);
            if (late) {
                check(drops == 0, "the server dropped a boom, so the case proves nothing");
                check(again == 0 && sends == 2, "a boom was sent again while its block change was on the way (" + sends
                        + " sends, " + again + " resends)");
            } else {
                check(drops >= 1, "the server dropped no boom, so the case proves nothing");
                // his own right click with the superboom may open the lid first: then the resend digs nothing and the warp goes
                boolean hisOpened = act == dev.testkit.gametest.SameTick.Act.USE_CLICK && sends == 2 && landed;
                check(again == 1 && (sends == 3 || hisOpened), "the dropped boom did not go exactly once more (" + sends + " sends, " + again
                        + " resends)");
            }
            check(once || act != null || landed, "the warp behind the boom did not land on (10,8): " + at);
            noteFlags(c, s);
        } finally {
            if (late) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
            }
            c.server().command("kill @e[type=minecraft:zombie]"); // a left one takes the next case's right click
            c.hx().call("dungeon.boomGap", new JsonObject());
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
        }
    }

    /**
     * dupe-rot-warps-1205: eight etherwarps up a staircase, every aim turn 90 degrees. GrimAC judges an item use as a place
     * and flags a turn equal to the one before the last judged place (experimental DuplicateRotPlace), and a use's look
     * cannot be moved after it is sent (BadPacketsJ). So each use must leave at a look moved off the repeat, the tick's own
     * move reporting it: on the wire no judged use turn equals the one before, at least one sits a few hundredths off 90,
     * every warp lands, GrimAC says nothing; with his own action in the warps' ticks.
     */
    private static void caseWarpSteer(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        writeRoute(ctx, List.of(ew(6, 22, 10, 22, true), ew(10, 22, 10, 18, false), ew(10, 18, 14, 18, false),
                ew(14, 18, 14, 14, false), ew(14, 14, 18, 14, false), ew(18, 14, 18, 10, false), ew(18, 10, 22, 10, false),
                ew(22, 10, 22, 6, false)));
        c.hx().call("dungeon.reset");
        boolean useClick = act == dev.testkit.gametest.SameTick.Act.USE_CLICK;
        dev.testkit.gametest.SameTick st = null;
        long m = LogTap.mark();
        int steers0 = warpSteers(ctx);
        try {
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 1)
                            .armedBy(() -> LogTap.since(m).stream().anyMatch(l -> l.contains("Etherwarp use sent")));
                    t.allow(useClick ? 1 : 8);
                    return t;
                });
            }
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.describe = ZpewLooksTests::describe;
                dev.testkit.harness.WireCapture.start();
            });
            startSampling(ctx);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // A husk (a zombie burns in daylight) in his held view (north) at each landing, so his click there is an attack.
                List<double[]> spots = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    List<double[]> out = new ArrayList<>();
                    for (int[] t : new int[][]{{10, 22}, {10, 18}, {14, 18}, {14, 14}, {18, 14}, {18, 10}, {22, 10}}) {
                        Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                                double.class, double.class}, new Object[]{frame, t[0] + 0.5, (double) F, t[1] - 1.1});
                        out.add(new double[]{v.x, v.y, v.z});
                    }
                    return out;
                });
                for (double[] p : spots) {
                    c.server().command(String.format(Locale.ROOT, "summon husk %.2f %.2f %.2f {NoAI:1b,Invulnerable:1b,Silent:1b}",
                            p[0], p[1], p[2]));
                }
            }
            warpOnto(ctx, 6.5, 26.5, 6, 22);
            int[] tps = {0};
            boolean landed = waitFor(ctx, 200, () -> {
                if (act == dev.testkit.gametest.SameTick.Act.TP && tps[0] < 9 && logHas(m, "Etherwarp use sent")
                        && tps[0]++ % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                return Math.floor(relPos(ctx).x) == 22 && Math.floor(relPos(ctx).z) == 6;
            });
            ctx.waitTicks(5);
            Vec3 at = relPos(ctx);
            cmd(ctx, "/ar stop");
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            printTrace("warpsteer", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("Etherwarp use sent") || l.contains("would repeat a turn") || l.contains("Correction")) {
                    System.out.println("[62-argrim] warpsteer log: " + l);
                }
            }
            int steers = steers0 < 0 ? -1 : warpSteers(ctx) - steers0;
            long uses = wire.stream().filter(w -> w.text().startsWith("USE")).count();
            List<Float> turns = ZpewLooksTests.useTurns(wire);
            long moved = turns.stream().filter(t -> Math.abs(t - 90f) > 0.005f && Math.abs(t - 90f) < 0.2f).count();
            if (st != null) {
                final dev.testkit.gametest.SameTick his = st;
                st = null;
                // a left click while the route warps him is the route's skip click: taken, never sent
                dev.testkit.gametest.SameTick.judge(c, his, "warpsteer " + act, act == dev.testkit.gametest.SameTick.Act.ATTACK
                        ? dev.testkit.gametest.SameTick.Expect.HELD : dev.testkit.gametest.SameTick.Expect.ACTED);
            }
            c.note("warpsteer: " + uses + " use(s) on the wire, judged turns " + turns + ", aims moved "
                    + (steers < 0 ? "n/a (jar without the counter)" : String.valueOf(steers))
                    + ", landed on the last tile " + landed + ", at " + at);
            noteFlags(c, s); // before the checks, so a jar without the fix still shows what GrimAC said
            // his block click after the route's bare use in one tick is PacketOrderN: the warp must wait for it
            check(!useClick || steers0 < 0 || LogTap.since(m).stream().anyMatch(l -> l.contains("your right click goes out this tick")),
                    "his right click was queued and no warp waited a tick for it");
            check(steers > 0 && moved > 0, "no use left at a look moved off a repeated turn (nothing tested): counter "
                    + steers + ", turns " + turns);
            String repeat = ZpewLooksTests.repeatedUseTurn(turns);
            check(repeat == null, "a use's turn repeats the one before it: " + repeat + " in " + turns);
            // His own right click with the Aspect of the Void is a warp of his: it takes him off the staircase.
            check(useClick || (landed && uses >= 9), "the route did not finish: " + uses + " use(s), at " + at);
        } finally {
            c.server().command("kill @e[type=minecraft:husk]");
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.WireCapture.describe = null;
            });
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
        }
    }

    /** The mod's count of route uses whose aim was moved off a repeated turn; -1 on a jar without it. */
    private static int warpSteers(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(EXECUTOR, "useSteers");
            } catch (Throwable t) {
                return -1;
            }
        });
    }

    /**
     * twoautos-1202 (a teammate's Redstone Crypt #4, 12-02): the server moved him one block a tick after an etherwarp's use
     * and the use gave no landing. Off its ring the node was let go and the route stood 20 s. It must wait for the use from
     * there, then aim again from there and land, once, GrimAC saying nothing, with his own action in the same ticks.
     */
    private static void casePushWarp(Session c, dev.testkit.gametest.SameTick.Act act) {
        casePushWarp(c, act, false);
    }

    /**
     * hidden (rcrypt-1203, his own Redstone Crypt #4 on 12-03 15:17: the key click's Instant Transmission moved him a block
     * just before the warp's use): the push puts him one block aside, behind a two-high pillar, where no look holds on the
     * warp's block. The node was let go there and the route stood 60+ ticks; it must step back onto its spot and land.
     */
    private static void casePushWarp(Session c, dev.testkit.gametest.SameTick.Act act, boolean hidden) {
        casePushWarp(c, act, hidden, false);
    }

    /**
     * chain: at 150 ms the three warps go out before the first landing, so the push on the 2nd breaks a chain in flight.
     * The warp whose landing never came must fire again from where the server put him ("chain broke before"), once, and
     * the route must end on its last tile.
     */
    private static void casePushWarp(Session c, dev.testkit.gametest.SameTick.Act act, boolean hidden, boolean chain) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        writeRoute(ctx, List.of(ew(6, 14, 10, 14, true), ew(10, 14, 10, 8, false), ew(10, 8, 20, 8, false)));
        c.hx().call("dungeon.reset");
        String retried = hidden ? "sending it from there" : "sending it once more";
        String armed = chain ? "during an etherwarp chain" : "waiting for it from here";
        if (chain) {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
        }
        JsonObject before = stats();
        if (hidden) {
            Map<int[], String> pillar = new LinkedHashMap<>();
            pillar.put(new int[]{7, F, 15}, "minecraft:stone");
            pillar.put(new int[]{7, F + 1, 15}, "minecraft:stone");
            setBlocks(ctx, pillar);
        }
        dev.testkit.gametest.SameTick st = null;
        long m = LogTap.mark();
        try {
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 1)
                            .armedBy(() -> LogTap.since(m).stream().anyMatch(l -> l.contains(
                                    act == dev.testkit.gametest.SameTick.Act.USE_CLICK && !chain ? retried : armed)));
                    t.allow(act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? 1 : 12);
                    return t;
                });
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            }
            startSampling(ctx);
            JsonObject push = new JsonObject();
            push.addProperty("nth", 2);
            if (hidden) {
                double[] to = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, 6.5, (double) F, 15.5});
                    return new double[]{v.x, v.y, v.z};
                });
                push.addProperty("x", to[0]);
                push.addProperty("y", to[1]);
                push.addProperty("z", to[2]);
            }
            c.hx().call("dungeon.warpPush", push);
            warpOnto(ctx, 6.5, 18.5, 6, 14);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                for (String d : new String[]{"~1.2 ~ ~", "~-1.2 ~ ~", "~ ~ ~1.2", "~ ~ ~-1.2"}) {
                    c.server().command("execute as @p at @p run summon zombie " + d + " {NoAI:1b,Invulnerable:1b,Silent:1b}");
                }
            }
            int[] tps = {0};
            boolean landed = waitFor(ctx, chain ? 200 : 100, () -> {
                if (act == dev.testkit.gametest.SameTick.Act.TP && tps[0] < 9 && (logHas(m, armed) || logHas(m, "chain broke before"))
                        && tps[0]++ % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                return Math.floor(relPos(ctx).x) == 20 && Math.floor(relPos(ctx).z) == 8;
            });
            ctx.waitTicks(5);
            Vec3 at = relPos(ctx);
            cmd(ctx, "/ar stop");
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("pushwarp", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("Etherwarp") || l.contains("Correction") || l.contains("let go")) {
                    System.out.println("[62-argrim] pushwarp log: " + l);
                }
            }
            boolean waited = logHas(m, "waiting for it from here");
            boolean again = logHas(m, "retry 1 of 2") && (!hidden || logHas(m, retried));
            boolean letGo = logHas(m, "let go uncounted");
            if (st != null) {
                // a left click while the route warps him is the route's skip click: taken, never sent
                dev.testkit.gametest.SameTick.judge(c, st, "pushwarp " + act, act == dev.testkit.gametest.SameTick.Act.ATTACK
                        ? dev.testkit.gametest.SameTick.Expect.HELD : dev.testkit.gametest.SameTick.Expect.ACTED);
                st = null;
            }
            c.note("pushwarp" + (hidden ? " hidden" : "") + ": waited from there " + waited + ", sent again " + again
                    + ", let go " + letGo + ", landed on the last tile " + landed + ", at " + at);
            if (chain) {
                int broke = 0;
                int refired = 0;
                int acted = 0;
                for (String l : LogTap.since(m)) {
                    broke += l.contains("during an etherwarp chain") ? 1 : 0;
                    refired += l.contains("chain broke before") && l.contains("fires again") ? 1 : 0;
                    acted += l.contains("ETHERWARP acted") ? 1 : 0;
                    if (l.contains("chain") || l.contains("Chain")) {
                        System.out.println("[62-argrim] chainrefire log: " + l);
                    }
                }
                int serverWarps = delta(before, "etherwarps");
                c.note("chainrefire: chain broken " + broke + ", fired again " + refired + ", warps acted " + acted
                        + ", server etherwarps " + serverWarps + ", landed on the last tile " + landed + ", at " + at);
                check(broke >= 1, "the push broke no chain in flight (the case did not act): broken " + broke);
                check(refired == 1, "the warp of the broken chain fired again " + refired + " time(s), expected once");
                check(landed, "the route never reached its last tile after the chain broke: " + at);
                check(acted == 6, acted + " route warps acted, expected the route's three and the three again from the first");
                noteFlags(c, s);
                return;
            }
            check(!hidden || !letGo, "the node was let go after the push");
            check(act == dev.testkit.gametest.SameTick.Act.USE_CLICK || landed, "the route never went on after the push: " + at);
            check(waited && again, "waited " + waited + ", sent again " + again);
            noteFlags(c, s);
        } finally {
            c.server().command("kill @e[type=minecraft:zombie]");
            c.hx().call("dungeon.warpPush", new JsonObject());
            if (chain) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
            }
            if (hidden) {
                Map<int[], String> clear = new LinkedHashMap<>();
                clear.put(new int[]{7, F, 15}, "minecraft:air");
                clear.put(new int[]{7, F + 1, 15}, "minecraft:air");
                setBlocks(ctx, clear);
            }
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
        }
    }

    /**
     * rcrypt-1203 (his Redstone Crypt #4, 12-03 15:17): Secret Aura put the Redstone Key on its block with the Aspect of the
     * Void in hand, Hypixel answered the click with Instant Transmission, which moved him a block off the route's node and
     * ate the warp after it. The click must go from the Dungeon Breaker (slot 2): the key's head stands on the block (the
     * aura acted), the click went out with the breaker held, and GrimAC says nothing, with his own use / attack / hotbar
     * swap in the same ticks (act).
     */
    private static void caseKeyPlace(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        // Each case its own block: the aura's done-set keeps a block it clicked, so same-swap on same-use's z had no target.
        int nz = act == null ? 26 : act == dev.testkit.gametest.SameTick.Act.USE ? 8
                : act == dev.testkit.gametest.SameTick.Act.ATTACK ? 14 : 20;
        Map<int[], String> put = new LinkedHashMap<>();
        put.put(new int[]{15, F, nz}, "minecraft:redstone_block");
        setBlocks(ctx, put);
        BlockPos node = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 15, F, nz));
        tpRel(ctx, 15.5, nz - 1.5, 0f, 0f);
        if (act != null) {
            session.server().command("item replace entity @a hotbar.7 with stick");
            session.server().command("item replace entity @a hotbar.8 with stick");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
        } else {
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0)); // the AOTV, as in his run
        }
        ctx.waitTicks(5);
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            double[] z = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 15.5, (double) F, nz - 3.5});
                return new double[]{v.x, v.y, v.z};
            });
            session.server().command("summon husk " + z[0] + " " + z[1] + " " + z[2]
                    + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
            ctx.waitTicks(5);
            tpRel(ctx, 15.5, nz - 1.5, 180f, 0f);
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc ->
                    mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult)), "the husk is not under his crosshair");
        }
        session.server().command("testkitkey found");
        long m = LogTap.mark();
        dev.testkit.gametest.SameTick st = null;
        try {
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                        act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket, 7, 8));
            }
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", false);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraPlaceRedstoneKey", true);
                dev.testkit.gametest.mod.Mod.setField("cheatutils.SecretAuraFeature", "keyFound", true);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            boolean placed = waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> mc.level.getBlockState(node.above())
                    .getBlock() instanceof net.minecraft.world.level.block.AbstractSkullBlock));
            ctx.waitTicks(5);
            String at = "block click seq";
            String where = " at " + node.getX() + ", " + node.getY() + ", " + node.getZ() + " ";
            String sent = LogTap.since(m).stream().filter(l -> l.contains("[RightClick] " + at) && l.contains(where))
                    .findFirst().orElse("none");
            boolean fromBreaker = sent.contains("with DUNGEONBREAKER");
            String report = "";
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
                report = open.report();
            }
            c.note("keyplace " + act + ": head on the block " + placed + ", click " + sent.substring(Math.max(0, sent.indexOf("[RightClick]")))
                    + (st != null ? "; " + report : ""));
            check(placed, "the key's head never stood on the redstone block - the aura did not act");
            check(fromBreaker, "the key click did not go from the Dungeon Breaker: " + sent);
            if (st != null) {
                check(st.done() > 0 && st.featureWindows() > 0, act + ": his action or the aura's click never reached the wire"
                        + " - nothing tested (" + report + ")");
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    check(st.both() == 0, act + ": his attack and the aura's click shared a server tick (" + report + ")");
                }
            }
            st = null;
        } finally {
            if (st != null) {
                final dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
                dev.testkit.gametest.mod.Mod.setField("cheatutils.SecretAuraFeature", "keyFound", false);
            });
            session.server().command("kill @e[tag=sametick]");
            session.server().command("clear @a stick");
            Map<int[], String> clear = new LinkedHashMap<>();
            clear.put(new int[]{15, F, nz}, "minecraft:air");
            clear.put(new int[]{15, F + 1, nz}, "minecraft:air");
            setBlocks(ctx, clear);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
            resetRoutes(ctx);
        }
    }

    /** Read at a tick's end: the next tick is the first that may send the dropped boom again (RouteExecutor.rerunBoomFor). */
    private static boolean resendDue(long mark) {
        long since = ((Number) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "execTicks")).longValue()
                - ((Number) dev.testkit.gametest.mod.Mod.field("autoroutes.RouteExecutor", "boomSentAt")).longValue();
        long need = Math.max(16, 2L * ((Number) ModUnderTest.staticCall(EXECUTOR, "boomSettleTicks")).intValue());
        return since >= need - 1 && logHas(mark, "waiting for it to move");
    }

    private static long booms(long mark) {
        return LogTap.since(mark).stream().filter(l -> l.contains("BOOM: START+ABORT dig sent")).count();
    }

    /** A breaker node of six snow blocks: Multi Break ON (six STARTs on the firing tick, one swing), then OFF. */
    private static void caseBreaker(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] six = {{12, 0}, {13, 0}, {14, 0}, {12, 1}, {13, 1}, {14, 1}};
        StringBuilder notes = new StringBuilder();
        warmDig(ctx);
        // Mod gridexp-1102 removed Multi Break (GrimAC MultiBreak): one dig a tick, each aimed by a look the server already
        // heard or sent at the head of the movement packet that carries its turn, so still from the firing tick. Mod
        // multibreak-1102 restored it at one a server tick: both values then dig one a tick.
        boolean hasMulti = ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak());
        boolean oneATick = !hasMulti || ctx.computeOnClient(mc -> ModUnderTest.multiBreakOneATick());
        try {
            for (boolean multi : hasMulti ? new boolean[]{true, false} : new boolean[]{false}) {
                ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", multi));
                Map<int[], String> put = new LinkedHashMap<>();
                JsonArray blocks = new JsonArray();
                for (int[] b : six) {
                    put.put(new int[]{b[0], F + b[1], 12}, "minecraft:snow_block");
                    blocks.add(b[0] + " " + (F + b[1]) + " 12");
                }
                setBlocks(ctx, put);
                JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
                br.add("blocks", blocks);
                br.addProperty("start", true);
                writeRoute(ctx, List.of(br));
                long m = LogTap.mark();
                startSampling(ctx);
                walkOnto(ctx, 13.5, 7.5, 13, 10);
                boolean gone = waitFor(ctx, 60, () -> {
                    for (int[] b : six) {
                        if (!blockAir(ctx, b[0], F + b[1], 12)) {
                            return false;
                        }
                    }
                    return true;
                });
                ctx.waitTicks(5);
                List<Sample> s = stopSampling(ctx);
                printTrace("breaker " + (multi ? "multi" : "single"), s);
                int most = 0;
                for (Sample x : s) {
                    most = Math.max(most, (int) x.out().stream().filter("player_action"::equals).count());
                }
                int total = count(s, "player_action");
                notes.append(String.format(Locale.ROOT, "multi %s: %d digs, most %d on a tick, %d swing(s), all gone %s; ",
                        multi ? "ON" : "OFF", total, most, count(s, dev.testkit.compat.McPackets.swingId()), gone));
                check(gone, "multi break " + multi + ": not all six snow blocks broke");
                check(total == 6, "multi break " + multi + ": " + total + " player_action packets for six blocks");
                check(multi && !oneATick ? most == 6 : most == 1, "multi break " + multi + ": " + most
                        + " digs on one tick");
                // Mod multibreak-1102 digs only on a look the server has already processed: an unaimed first block costs a tick.
                check(logHas(m, "DUNGEON_BREAKER acted 0 tick(s)") || logHas(m, "DUNGEON_BREAKER acted 1 tick(s)"),
                        "the breaker did not act within a tick of firing");
                if (oneATick) {
                    // One a tick, no tick wasted: six digs on six consecutive ticks after the first.
                    int first = -1;
                    int last = -1;
                    for (int i = 0; i < s.size(); i++) {
                        if (s.get(i).out().contains("player_action")) {
                            first = first < 0 ? i : first;
                            last = i;
                        }
                    }
                    notes.append(String.format(Locale.ROOT, "digs spread over %d tick(s); ", last - first + 1));
                    check(last - first + 1 <= 7, "six one-a-tick digs took " + (last - first + 1) + " ticks (want 6)");
                }
                tpRel(ctx, 13.5, 6.5, 0f, 0f);
                ctx.waitTicks(5);
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
        }
        c.note(notes.toString());
        noteFlags(c, List.of());
    }

    /**
     * 62-argrim-1102-multibreak / -off (mod multibreak-1102): a breaker node of TEN snow blocks in a wall round him (two
     * rows, x 11-15 at z 12, so most need a turn), fired by walking on. With Multi Break ON (the most it allows) every block
     * must go back to back: ten STARTs on ten blocks, one per server tick (GrimAC 2.3.74 experimental MultiBreak, replayed on
     * the packets by MultiBreakWatch: no second block before a tick packet), in ten consecutive server ticks from the firing
     * tick, all ten gone on the server, the mod's DigWindow with no conflict, GrimAC silent. OFF (obvious mode) is the same
     * pace. On a jar without Multi Break (main after gridexp-1102) the case runs the same node as the before number.
     */
    private static void caseMultiBreak(Session c, boolean multi) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        boolean hasMulti = ctx.computeOnClient(mc -> ModUnderTest.hasMultiBreak());
        if (!multi && !hasMulti) {
            c.note("no Multi Break setting in this jar - the ON case is the one-a-tick number");
            return;
        }
        long conflictsBefore = ctx.computeOnClient(mc -> digWindowCount("conflicts"));
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", multi));
        List<int[]> ten = new ArrayList<>();
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        // z 11, a block ahead of the node's center: every block's box within 4.5 of his eye wherever in the ring he
        // stands (at z 12 the corners read 4.53-4.78 from the ring's edge on 26.3 and went to the linger).
        for (int y = 0; y <= 1; y++) {
            for (int x = 11; x <= 15; x++) {
                ten.add(new int[]{x, F + y, 11});
                put.put(new int[]{x, F + y, 11}, "minecraft:snow_block");
                blocks.add(x + " " + (F + y) + " 11");
            }
        }
        try {
            warmDig(ctx);
            setBlocks(ctx, put);
            JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
            walkOnto(ctx, 13.5, 7.5, 13, 10);
            boolean gone = waitFor(ctx, 80, () -> {
                for (int[] b : ten) {
                    if (!blockAir(ctx, b[0], b[1], b[2])) {
                        return false;
                    }
                }
                return true;
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
            List<Sample> s = stopSampling(ctx);
            printTrace("multibreak " + (multi ? "on" : "off"), s);
            List<dev.testkit.harness.MultiBreakWatch.Dig> digs = dev.testkit.harness.MultiBreakWatch.digs();
            List<String> replay = dev.testkit.harness.MultiBreakWatch.violations();
            long conflicts = ctx.computeOnClient(mc -> digWindowCount("conflicts")) - conflictsBefore;
            java.util.Set<String> dug = new java.util.HashSet<>();
            Map<Integer, java.util.Set<String>> perWindow = new java.util.TreeMap<>();
            for (var d : digs) {
                String k = d.pos().toShortString();
                dug.add(k);
                perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(k);
            }
            int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
            // Each block's FIRST dig: a re-dig of a block a loaded server had not broken in its round trip is not the run.
            int lastNewTick = -1;
            int lastNewWindow = -1;
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (var d : digs) {
                if (seen.add(d.pos().toShortString())) {
                    lastNewTick = d.tick();
                    lastNewWindow = d.window();
                }
            }
            int ticks = digs.isEmpty() ? 0 : lastNewTick - digs.get(0).tick() + 1;
            int windows = digs.isEmpty() ? 0 : lastNewWindow - digs.get(0).window() + 1;
            String line = String.format(Locale.ROOT, "%s: Multi Break %s: %d dig(s) on %d block(s), all ten gone %s, first to "
                            + "last dig %d client tick(s) / %d server tick(s), most blocks in one server tick %d, replay %s, "
                            + "DigWindow conflicts %d, digs (tick/window) %s", c.name(),
                    hasMulti ? (multi ? "ON" : "off") : "(none in jar)", digs.size(), dug.size(), gone, ticks, windows, most,
                    replay.isEmpty() ? "clean" : replay, conflicts, digs.stream().map(d -> d.tick() + "/" + d.window()).toList());
            println(line);
            int acted = -1;
            java.util.regex.Matcher am = java.util.regex.Pattern.compile("DUNGEON_BREAKER acted (\\d+) tick").matcher(
                    String.join(" | ", LogTap.since(m)));
            if (am.find()) {
                acted = Integer.parseInt(am.group(1));
            }
            println("[multibreak] " + c.name() + " blocks=" + dug.size() + " ticks=" + ticks + " windows=" + windows
                    + " most=" + most + " actedAfterFiring=" + acted + " fireToLastDig=" + (acted < 0 ? -1 : acted + windows));
            c.note(line);
            check(gone, "not all ten snow blocks broke");
            check(dug.size() == 10, dug.size() + " distinct blocks dug, want 10");
            // Mod multibreak-1102 digs only on a look the server has already processed: an unaimed first block costs a tick.
                check(logHas(m, "DUNGEON_BREAKER acted 0 tick(s)") || logHas(m, "DUNGEON_BREAKER acted 1 tick(s)"),
                        "the breaker did not act within a tick of firing");
            check(replay.isEmpty() && most <= 1, "two blocks dug in one server tick (GrimAC MultiBreak): " + replay);
            check(conflicts == 0, "the mod's DigWindow counted " + conflicts + " conflict(s)");
            if (hasMulti && ctx.computeOnClient(mc -> ModUnderTest.multiBreakOneATick())) {
                check(windows == 10, "ten blocks took " + windows + " server ticks (want ten, back to back)");
            }
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
            tpRel(ctx, 13.5, 6.5, 0f, 0f);
            ctx.waitTicks(5);
        }
    }

    /**
     * 62-argrim-1118-breakstyle-* (arbreakstyle-1118): a breaker node of ten snow blocks with the route's Breaker Style set to
     * {@code style} while the Breaker Aura card is set the other way ({@code cardBurst}: Burst Multi Break, else Legit Multi
     * Break). The wire (MultiBreakWatch) shows how the digs went: Burst = several blocks in one server tick, otherwise one a
     * server tick; all ten gone, the route finished, the card's saved settings untouched. With {@code act} his own use / left
     * click / hotbar swap goes into every client tick as well (SameTick). Burst may draw MultiBreak* on
     * experimental GrimAC only (owner exception, nothing else); every other case, and Burst on default GrimAC, must leave GrimAC silent.
     */
    private static void caseBreakStyle(Session c, String style, boolean cardBurst, boolean burst, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Object ar = ModUnderTest.config(AR_CONFIG);
        Object dx = ModUnderTest.config(DX_CONFIG);
        boolean cardBurstBefore = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraBurstMultiBreakRaw"));
        boolean cardLegitBefore = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraMultiBreak"));
        String styleClass = AR_CONFIG + "$BreakStyle";
        ctx.runOnClient(mc -> {
            ModUnderTest.set(dx, cardBurst ? "setBreakerAuraBurstMultiBreak" : "setBreakerAuraMultiBreak", true);
            ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{ModUnderTest.enumValue(styleClass, "BURST").getClass()},
                    new Object[]{ModUnderTest.enumValue(styleClass, style)});
        });
        boolean cardBurstSet = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraBurstMultiBreakRaw"));
        boolean cardLegitSet = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraMultiBreak"));
        List<int[]> ten = new ArrayList<>();
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int y = 0; y <= 1; y++) {
            for (int x = 11; x <= 15; x++) {
                ten.add(new int[]{x, F + y, 11});
                put.put(new int[]{x, F + y, 11}, "minecraft:snow_block");
                blocks.add(x + " " + (F + y) + " 11");
            }
        }
        java.util.Set<net.minecraft.core.BlockPos> tenPos = new java.util.HashSet<>();
        dev.testkit.gametest.SameTick st = null;
        try {
            warmDig(ctx);
            setBlocks(ctx, put);
            JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            ctx.runOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                for (int[] b : ten) {
                    tenPos.add(real(frame, b[0], b[1], b[2]));
                }
            });
            startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
            walkOnto(ctx, 13.5, 7.5, 13, 10);
            if (act != null) {
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // A mob behind the snow wall: once the blocks in front break his crosshair lands on it (the one thing his left click can hit); a swap every 7th tick, never
                    // every tick: a swap each tick lines up with the re-dig period and starves it (a test artifact).
                    session.server().command("execute as @p at @p run summon zombie ^ ^ ^2.4 {NoAI:1b,Invulnerable:1b,Silent:1b}");
                    ctx.waitTicks(2);
                }
                final dev.testkit.gametest.SameTick.Act a = act;
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(a, a == dev.testkit.gametest.SameTick.Act.SWAP ? 7 : a == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket pa
                                && tenPos.contains(pa.getPos()), 2, 3));
            }
            boolean gone = waitFor(ctx, 120, () -> {
                for (int[] b : ten) {
                    if (!blockAir(ctx, b[0], b[1], b[2])) {
                        return false;
                    }
                }
                return true;
            });
            boolean finished = waitFor(ctx, 60, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
            ctx.waitTicks(5);
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
            stopSampling(ctx);
            java.util.Map<Integer, java.util.Set<String>> perWindow = new java.util.TreeMap<>();
            java.util.Set<String> dug = new java.util.HashSet<>();
            for (var d : dev.testkit.harness.MultiBreakWatch.digs()) {
                if (d.action() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                        && tenPos.contains(d.pos())) {
                    dug.add(d.pos().toShortString());
                    perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos().toShortString());
                }
            }
            int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
            boolean cardBurstAfter = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraBurstMultiBreakRaw"));
            boolean cardLegitAfter = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraMultiBreak"));
            ctx.waitTicks(10);
            List<String> flags = c.scenario().flags();
            boolean exp = dev.testkit.gametest.boss.AaFastCases.experimentalChecks();
            println(c.name() + ": style " + style + " card " + (cardBurst ? "burst" : "legit") + " act " + act + ": " + dug.size()
                    + " block(s) dug, most in one server tick " + most + ", windows " + perWindow.keySet() + ", gone " + gone
                    + ", finished " + finished + ", experimental " + exp + (st == null ? "" : ", same-tick " + st.report())
                    + ", GrimAC " + (flags.isEmpty() ? "silent" : flags.size() + " line(s)"));
            for (String f : flags) {
                println("    " + f);
            }
            // Burst on experimental GrimAC: the server may cancel digs and picks stay (owner exception); the route must still end.
            boolean keptOk = burst && exp;
            check(gone || keptOk, "not all ten snow blocks broke");
            check(finished, "the route did not finish");
            check(dug.size() == 10 || (keptOk && dug.size() >= 1), dug.size() + " distinct blocks dug, want 10");
            check(burst ? most >= 2 : most <= 1, (burst ? "Burst dug at most " : "a non-burst style dug ") + most + " block(s) in one server tick");
            check(cardBurstSet == cardBurst && cardLegitSet == !cardBurst && cardBurstAfter == cardBurstSet && cardLegitAfter == cardLegitSet,
                    "the Breaker Aura card's saved style changed (burst " + cardBurstSet + " -> " + cardBurstAfter + ", legit "
                            + cardLegitSet + " -> " + cardLegitAfter + ")");
            if (st != null) {
                check(st.done() > 0, act + ": his action never went in (nothing tested)");
            }
            if (burst && exp) {
                check(flags.stream().allMatch(f -> f.contains("MultiBreak")),
                        "Burst drew a flag other than MultiBreak*: " + flags);
            } else {
                check(flags.isEmpty(), (burst ? "Burst on default GrimAC" : "a clean style") + " drew GrimAC: " + flags);
            }
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{ModUnderTest.enumValue(styleClass, "BURST").getClass()},
                        new Object[]{ModUnderTest.enumValue(styleClass, "BREAKER_AURA")});
                ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", cardBurstBefore);
                ModUnderTest.set(dx, "setBreakerAuraMultiBreak", cardLegitBefore);
            });
            session.server().command("kill @e[type=minecraft:zombie]");
            tpRel(ctx, 13.5, 6.5, 0f, 0f);
            ctx.waitTicks(5);
        }
    }

    /**
     * 62-argrim-1202-burstlooks* (breakerburst-1202): a route etherwarp lands on a Burst breaker node of eleven snow blocks
     * (killer560's own list) and the landing's teleport answer carries the look that strikes nine of them, the most any
     * look does (an exact 45 degree ray only grazes the other two); on the wire those nine digs go in one server tick. {@code oneTick}: One Tick Breaker ON (no look, no turn). {@code act} puts his own action into every tick from the node's fire on; {@code again} runs
     * the route a second time straight after. Default GrimAC must stay silent; experimental may say MultiBreak* only.
     */
    private static void caseBurstLooks(Session c, dev.testkit.gametest.SameTick.Act act, boolean again, boolean oneTick) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Object ar = ModUnderTest.config(AR_CONFIG);
        String styleClass = AR_CONFIG + "$BreakStyle";
        // One Tick Breaker: a list no single look strikes (his #6, two looks), so it digs blocks his look never meets.
        // ATTACK: a list over him, which leaves his crosshair open.
        boolean over = oneTick || act == dev.testkit.gametest.SameTick.Act.ATTACK;
        int[][] list = over ? new int[][]{{0, 2, -1}, {0, 3, -1}, {0, 4, -1}, {0, 5, -1}, {0, 5, -2}, {-1, 4, -1}, {-2, 3, -1}, {-2, 4, -1}}
                : new int[][]{{0, 0, 1}, {-1, 0, 1}, {-2, 0, 2}, {-2, 0, 1}, {-1, 1, 1}, {-2, 1, 2}, {-2, 1, 1}, {-1, 1, 2},
                {-2, 1, 3}, {-2, 0, 3}, {-1, 0, 2}};
        int fromZ = over ? 21 : 7;
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int[] b : list) {
            put.put(new int[]{12 + b[0], F + b[1], 14 + b[2]}, "minecraft:snow_block");
            blocks.add((12 + b[0]) + " " + (F + b[1]) + " " + (14 + b[2]));
        }
        java.util.Set<net.minecraft.core.BlockPos> pos = new java.util.HashSet<>();
        dev.testkit.gametest.SameTick st = null;
        boolean exp = dev.testkit.gametest.boss.AaFastCases.experimentalChecks();
        List<String> bad = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{ModUnderTest.enumValue(styleClass, "BURST").getClass()},
                    new Object[]{ModUnderTest.enumValue(styleClass, "BURST")}));
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ar, "setBreakOneTick", oneTick));
            warmDig(ctx);
            ctx.runOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                for (int[] b : put.keySet()) {
                    pos.add(real(frame, b[0], b[1], b[2]));
                }
            });
            JsonObject br = node("DUNGEON_BREAKER", 12, 14, 0f, 0f);
            br.add("blocks", blocks);
            // USE / SWAP / OPEN_CLICK / TP: run again (another swap phase) until one server tick carried his action AND a dig.
            // One Tick + his menu click: the click is HELD while the route's etherwarp sneak is at the server (InventoryWalkFeature.holdsMenuPackets,
            // GrimAC MultiActionsC/D), so it never shares a tick with the dig; it must go out held, in the tick right after the feature's.
            boolean apart = oneTick && act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK;
            boolean share = act != null && act != dev.testkit.gametest.SameTick.Act.ATTACK && !apart;
            boolean shared = false;
            for (int run = 1; run <= (share ? 6 : apart ? 3 : again ? 2 : 1) && !shared; run++) {
                long heldBefore = apart ? ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                        "com.killer560.hub.invwalk.InventoryWalkFeature", "clicksHeld")).longValue()) : 0;
                setBlocks(ctx, put);
                writeRoute(ctx, List.of(ew(12, fromZ, 12, 14, true), br));
                int answers = burstAnswerTurns(ctx);
                long m = LogTap.mark();
                ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // In his held camera's line once he has landed: summoned before him ahead of the warp, it was never in his crosshair.
                    net.minecraft.core.BlockPos z = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 12, F, 12));
                    c.server().command("summon husk " + (z.getX() + 0.5) + " " + z.getY() + " " + (z.getZ() + 0.5)
                            + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                }
                if (act != null) {
                    final int every = act == dev.testkit.gametest.SameTick.Act.SWAP ? run + 1 : 1;
                    st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, every,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket pa
                                    && pos.contains(pa.getPos()), 2, 3).armedBy(() -> logHas(m, "Node #1 ETHERWARP acted")));
                }
                warpOnto(ctx, 12.5, over ? 24.5 : 4.5, 12, fromZ);
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // Six clicks, then none: his click holds the dig, so one every tick for good would hold it for good.
                    dev.testkit.gametest.SameTick clicks = st;
                    waitFor(ctx, 60, () -> clicks.done() >= 6);
                    st.allow(0);
                }
                if (act == dev.testkit.gametest.SameTick.Act.TP) {
                    for (int k = 0; k < 4; k++) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        ctx.waitTick();
                    }
                }
                // Whether the server took the digs: what still stands 8 ticks after the first one, before any re-dig settles.
                boolean first = waitFor(ctx, 60, () -> logHas(m, "Breaker dig sent"));
                ctx.waitTicks(8);
                long early = put.keySet().stream().filter(b -> !blockAir(ctx, b[0], b[1], b[2])).count();
                boolean gone = waitFor(ctx, 120, () -> {
                    for (int[] b : put.keySet()) {
                        if (!blockAir(ctx, b[0], b[1], b[2])) {
                            return false;
                        }
                    }
                    return true;
                });
                ctx.waitTicks(10);
                if (st != null) {
                    dev.testkit.gametest.SameTick s1 = st;
                    ctx.runOnClient(mc -> s1.close());
                }
                ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
                java.util.Map<Integer, java.util.Set<String>> per = new java.util.TreeMap<>();
                java.util.Set<String> dug = new java.util.HashSet<>();
                for (var d : dev.testkit.harness.MultiBreakWatch.digs()) {
                    if (d.action() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                            && pos.contains(d.pos())) {
                        dug.add(d.pos().toShortString());
                        per.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos().toShortString());
                    }
                }
                int most = per.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
                int turns = burstAnswerTurns(ctx) - answers;
                println(c.name() + " run " + run + ": act " + act + ", " + dug.size() + " block(s) dug, most in one server tick " + most
                        + ", first dig " + first + ", standing 8 ticks after it " + early + ", at the end "
                        + put.keySet().stream().filter(b -> !blockAir(ctx, b[0], b[1], b[2])).count() + ", server ticks " + per.keySet() + ", looks inside the landing's answer " + turns + ", gone " + gone
                        + ", experimental " + exp + (st == null ? "" : ", same-tick " + st.report()));
                if (dug.isEmpty()) {
                    bad.add("run " + run + ": the breaker node never dug");
                }
                if (!gone && !exp) {
                    bad.add("run " + run + ": not all blocks broke");
                }
                // His own actions may move the look; the plain runs must be the one-tick burst.
                if (act == null && (most < (oneTick ? list.length : 9) || turns != (oneTick ? 0 : 1))) {
                    bad.add("run " + run + ": " + most + " of " + list.length + " blocks in one server tick, " + turns
                            + " landing answer look(s), want " + (oneTick ? list.length : 9) + " and " + (oneTick ? 0 : 1));
                }
                shared = share && st.both() > 0;
                if (apart) {
                    long held = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                            "com.killer560.hub.invwalk.InventoryWalkFeature", "clicksHeld")).longValue()) - heldBefore;
                    // Experimental Grim refuses the burst and the node digs again every other tick, so his flushed click can share one of those
                    // ticks (only MultiBreak/RotationBreak flag, the One Tick exception); the single default burst must stay apart.
                    if (st.done() < 3 || held < 1 || (!exp && st.both() != 0) || st.playerRightAfterFeature() < 1) {
                        bad.add("run " + run + ": want 3 or more clicks of his, each held by the mod (held " + held
                                + ") and none in the dig's tick, one in the tick right after it (" + st.report() + ")");
                    }
                }
                // An attack and a dig never share a tick: the dig waits for his click (One Tick: all gone on the landing tick).
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK && !oneTick && !logHas(m, "DUNGEON_BREAKER: his left click goes this tick")) {
                    bad.add("run " + run + ": his click never met a pending dig (nothing tested)");
                }
                if (st != null && st.done() == 0) {
                    bad.add("run " + run + ": " + act + " never went in (nothing tested)");
                }
                resetRoutes(ctx);
                ctx.waitTicks(10);
            }
            if (share && !shared) {
                bad.add(act + " never shared a server tick with a dig in 6 runs");
            }
            List<String> flags = c.scenario().flags();
            println(c.name() + ": GrimAC " + (flags.isEmpty() ? "silent" : flags.size() + " line(s)"));
            for (String f : flags) {
                println("    " + f);
            }
            if (exp ? !flags.stream().allMatch(f -> f.contains("MultiBreak") || oneTick && f.contains("RotationBreak")) : !flags.isEmpty()) {
                bad.add("GrimAC drew " + flags);
            }
            check(bad.isEmpty(), String.join("; ", bad));
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ar, "setBreakOneTick", false));
            ctx.runOnClient(mc -> ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{ModUnderTest.enumValue(styleClass, "BURST").getClass()},
                    new Object[]{ModUnderTest.enumValue(styleClass, "BREAKER_AURA")}));
            c.server().command("kill @e[tag=sametick]");
            tpRel(ctx, 13.5, 6.5, 0f, 0f);
            ctx.waitTicks(5);
        }
    }

    /** RouteExecutor.breakerAnswerTurns, 0 on a jar without it. */
    private static int burstAnswerTurns(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(EXECUTOR, "breakerAnswerTurns");
            } catch (AssertionError e) {
                return 0;
            }
        });
    }

    /**
     * 62-argrim-1126-digwindow / -burst (la-digwindow-1126; his 11-24..26 logs held 379 DigWindow "two digs in one server
     * tick" WARNs, every one with Burst Multi Break on). A breaker node of ten snow blocks round him (rows F and F+1 at
     * z 11), the card on Legit Multi Break or on Burst. (Breaker Aura beside it is not a real pairing: the aura digs only in
     * a boss, a route only in a room; the boss override that wakes the aura takes the route's room frame away.) Off Burst:
     * all ten on the wire, never two blocks between two tick packets (MultiBreakWatch), DigWindow no conflict of either kind,
     * no WARN, GrimAC silent. Burst: at least one server tick carries two blocks (the burst acted), DigWindow counts them as
     * burst ({@code burstConflicts}) with no real conflict and no "two digs" WARN; only MultiBreak* may flag (experimental).
     */
    private static void caseDigWindow(Session c, boolean burst) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Object dx = ModUnderTest.config(DX_CONFIG);
        boolean burstBefore = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraBurstMultiBreakRaw"));
        boolean legitBefore = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(dx, "isBreakerAuraMultiBreak"));
        List<int[]> ten = new ArrayList<>();
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int x = 11; x <= 15; x++) {
            for (int y = 0; y <= 1; y++) {
                ten.add(new int[]{x, F + y, 11});
                put.put(new int[]{x, F + y, 11}, "minecraft:snow_block");
                blocks.add(x + " " + (F + y) + " 11");
            }
        }
        try {
            warmDig(ctx);
            setBlocks(ctx, put);
            JsonObject br = node("DUNGEON_BREAKER", 13, 10, 0f, 0f);
            br.add("blocks", blocks);
            br.addProperty("start", true);
            writeRoute(ctx, List.of(br));
            ctx.runOnClient(mc -> ModUnderTest.set(dx, burst ? "setBreakerAuraBurstMultiBreak" : "setBreakerAuraMultiBreak", true));
            long conflictsBefore = ctx.computeOnClient(mc -> digWindowCount("conflicts"));
            long burstConfBefore = ctx.computeOnClient(mc -> digWindowCount("burstConflicts"));
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.start());
            walkOnto(ctx, 13.5, 7.5, 13, 10);
            boolean gone = waitFor(ctx, 120, () -> {
                for (int[] b : ten) {
                    if (!blockAir(ctx, b[0], b[1], b[2])) {
                        return false;
                    }
                }
                return true;
            });
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> dev.testkit.harness.MultiBreakWatch.stop());
            List<Sample> s = stopSampling(ctx);
            java.util.Set<String> dug = new java.util.HashSet<>();
            Map<Integer, java.util.Set<String>> perWindow = new java.util.TreeMap<>();
            for (var d : dev.testkit.harness.MultiBreakWatch.digs()) {
                dug.add(d.pos().toShortString());
                perWindow.computeIfAbsent(d.window(), w -> new java.util.HashSet<>()).add(d.pos().toShortString());
            }
            int most = perWindow.values().stream().mapToInt(java.util.Set::size).max().orElse(0);
            List<String> replay = dev.testkit.harness.MultiBreakWatch.violations();
            long conflicts = ctx.computeOnClient(mc -> digWindowCount("conflicts")) - conflictsBefore;
            long burstConf = ctx.computeOnClient(mc -> digWindowCount("burstConflicts")) - burstConfBefore;
            boolean warned = logHas(m, "[DigWindow] two digs in one server tick");
            ctx.waitTicks(10);
            List<String> flags = c.scenario().flags();
            boolean exp = dev.testkit.gametest.boss.AaFastCases.experimentalChecks();
            String line = String.format(Locale.ROOT, "%s: burst %s, experimental %s: dug %d/10, all gone %s, most blocks in one"
                            + " server tick %d, replay %s, DigWindow conflicts %d burst %d, WARN %s, GrimAC %s", c.name(), burst,
                    exp, dug.size(), gone, most, replay.isEmpty() ? "clean" : replay.size() + " violation(s)", conflicts,
                    burstConf, warned, flags.isEmpty() ? "silent" : flags);
            println(line);
            c.note(line);
            check(dug.size() >= 1, "the breaker node dug nothing (nothing was tested)");
            check(conflicts == 0, "the mod's DigWindow counted " + conflicts + " real conflict(s)");
            check(!warned, "DigWindow wrote a 'two digs in one server tick' WARN");
            if (burst) {
                check(most >= 2, "Burst never dug two blocks in one server tick (the burst did not act)");
                check(burstConf >= 1, "DigWindow counted no burst conflict while Burst dug " + most + " in one tick");
                if (exp) {
                    check(flags.stream().allMatch(f -> f.contains("MultiBreak")), "Burst drew a flag other than MultiBreak*: " + flags);
                } else {
                    check(flags.isEmpty(), "Burst on default GrimAC drew GrimAC: " + flags);
                }
            } else {
                check(gone && dug.size() == 10, "dug " + dug.size() + "/10, all gone " + gone);
                check(replay.isEmpty() && most <= 1, "two blocks dug in one server tick (GrimAC MultiBreak): " + replay);
                check(burstConf == 0, "DigWindow counted " + burstConf + " burst conflict(s) with Burst off");
                check(flags.isEmpty(), "GrimAC flagged: " + flags);
            }
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", burstBefore);
                ModUnderTest.set(dx, "setBreakerAuraMultiBreak", legitBefore);
            });
            tpRel(ctx, 13.5, 6.5, 0f, 0f);
            ctx.waitTicks(5);
        }
    }

    /**
     * One plain dig by hand (the breaker in hand, attack pressed with the look already on a snow block) before a case
     * whose first dig is turned at the movement packet. A fresh server's first dig takes it longer than GrimAC's 15 ms to
     * process, so a turned dig as the session's first draws RotationBreak post-flying, then pre-flying on every later one
     * (the place version: Ap3RuntimeTests.plainPlaces). Run alone, 62-argrim-breaker drew 36 that way on 26.3.
     */
    private static void warmDig(ClientGameTestContext ctx) {
        setBlocks(ctx, Map.of(new int[]{13, F, 6}, "minecraft:snow_block"));
        tpRel(ctx, 13.5, 5.5, 0f, 45f);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
        ctx.waitTicks(3);
        ctx.getInput().pressKey(o -> o.keyAttack);
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        ctx.waitTicks(3);
        println("warm dig: snow at (13, F, 6) " + (blockAir(ctx, 13, F, 6) ? "broken" : "STILL STANDING"));
    }

    /** The mod's util/DigWindow counter, or 0 on a jar without it. */
    private static long digWindowCount(String counter) {
        try {
            return ((Number) ModUnderTest.staticCall("com.killer560.hub.util.DigWindow", counter)).longValue();
        } catch (Throwable e) {
            return 0;
        }
    }

    /**
     * killer560 (2026-10-13): a breaker node keeps mining its blocks as he falls through the hole it made. A seven-high
     * snow pillar, every block the node's; he walks onto its top from a stone column beside it, and the rest go as he
     * falls past them - against GrimAC.
     */
    private static void caseBreakerFall(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int top = 7;
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int y = 0; y < top; y++) {
            put.put(new int[]{13, F + y, 12}, "minecraft:snow_block");
            put.put(new int[]{13, F + y, 11}, "minecraft:stone");
            blocks.add("13 " + (F + y) + " 12");
        }
        setBlocks(ctx, put);
        JsonObject br = node("DUNGEON_BREAKER", 13, 12, 0f, 0f);
        br.addProperty("y", (double) (F + top));
        br.add("blocks", blocks);
        br.addProperty("start", true);
        writeRoute(ctx, List.of(br));
        double[] p = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, 13.5, (double) (F + top), 11.3});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, 0f});
            return new double[]{v.x, v.y, v.z, yaw};
        });
        lookYaw = (float) p[3];
        lookPitch = 30f;
        session.hx().call("dungeon.tp", "x", p[0], "y", p[1], "z", p[2], "yaw", (float) p[3], "pitch", 30f);
        Vec3 target = new Vec3(p[0], p[1], p[2]);
        waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(target) < 0.05));
        ctx.waitTicks(20);
        long m = LogTap.mark();
        startSampling(ctx);
        ctx.getInput().holdKey(o -> o.keyUp);
        boolean onPillar;
        try {
            // Walked on until he is over the pillar or already falling, not just until the route runs: the start node's
            // ring reaches the stone column, so the route arms while he still stands beside the pillar, and letting go
            // then left him on the column with the hole beside him - he never fell, so nothing was there to linger for
            // (2026-10-15, "nothing was mined after the node finished").
            onPillar = waitFor(ctx, 60, () -> {
                Vec3 r = relPos(ctx);
                return r.z >= 12.2 || r.y < F + top - 0.5;
            });
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
        }
        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"))
                || logHas(m, "DUNGEON_BREAKER acted"), "the breaker route never started under him");
        check(onPillar, "he never got over the pillar (at " + relPos(ctx) + ")");
        boolean gone = waitFor(ctx, 160, () -> {
            for (int y = 0; y < top; y++) {
                if (!blockAir(ctx, 13, F + y, 12)) {
                    return false;
                }
            }
            return true;
        });
        ctx.waitTicks(20);
        List<Sample> s = stopSampling(ctx);
        printTrace("breaker fall", s);
        Vec3 at = relPos(ctx);
        int digs = count(s, "player_action");
        c.note(String.format(Locale.ROOT, "breaker fall: %d dig(s), linger lines %s, all gone %s, ended at y %.2f (floor %d)",
                digs, logHas(m, "Breaker linger:"), gone, at.y, F));
        check(logHas(m, "DUNGEON_BREAKER acted"), "the breaker node never fired");
        check(logHas(m, "block(s) broken") && logHas(m, "Breaker linger"), "nothing was mined after the node finished");
        check(gone, "the pillar was not all broken");
        noteFlags(c, s);
    }

    /**
     * killer560 (2026-11-27, New Trap): "look at the flag in new trap every time it falls." A breaker node digs the block
     * he stands on and a 3-high column 9 blocks below him (out of reach when it fires, so the linger digs it as he falls);
     * with a {@code ms} round trip (and {@code stallMs} more from the moment the route fires, a server stall) the column
     * comes into reach about two ticks before he reaches it, under a round trip. A client that keeps a dug block solid
     * until the server's update lands on it while the server has already broken it: every move it sends there claims
     * ground over the server's air, which Hypixel corrects three times per fall (GrimAC judges against what the client
     * acknowledged and stays silent). Asserted on the server: no tick with ground over server air, none inside a block the
     * server still has; on the wire: the digs went, the column broke, he landed below it; GrimAC silent.
     */
    /**
     * killer560, 2026-11-27 (the New Trap fall): "Just don't have it alert me of a flag." A breaker node digs the block under
     * him and a column below, a far ROTATE node keeps the route running; the server moves him 0.4 up mid-fall (a correction
     * in the fall: a log line, no chat line, no alarm), and again 0.3 sideways on the floor 3.5 s after he landed (outside
     * the fall: chat line and alarm, the positive control).
     */
    private static void caseBreakerFallQuiet(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int stand = F + 12;
        int colTop = F + 2;
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config("com.killer560.hub.util.CorrectionAlarmConfig"),
                "setEnabled", true));
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int y = F; y <= stand; y++) {
            boolean pillar = y <= colTop || y == stand;
            put.put(new int[]{13, y, 12}, pillar ? "minecraft:stone_bricks" : "minecraft:air");
            put.put(new int[]{13, y, 11}, "minecraft:stone");
            if (pillar) {
                blocks.add("13 " + y + " 12");
            }
        }
        for (int y = stand + 1; y <= stand + 3; y++) {
            put.put(new int[]{13, y, 12}, "minecraft:air");
            put.put(new int[]{13, y, 11}, "minecraft:air");
        }
        setBlocks(ctx, put);
        JsonObject br = node("DUNGEON_BREAKER", 13, 12, 0f, 0f);
        br.addProperty("y", (double) (stand + 1));
        br.add("blocks", blocks);
        br.addProperty("start", true);
        writeRoute(ctx, List.of(br, node("ROTATE", 2, 2, 90f, 0f)));
        double[] p = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, 13.5, (double) (stand + 1), 11.3});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, 0f});
            return new double[]{v.x, v.y, v.z, yaw};
        });
        lookYaw = (float) p[3];
        lookPitch = 30f;
        c.server().command("effect give @a minecraft:resistance 40 4 true");
        session.hx().call("dungeon.tp", "x", p[0], "y", p[1], "z", p[2], "yaw", (float) p[3], "pitch", 30f);
        Vec3 target = new Vec3(p[0], p[1], p[2]);
        waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(target) < 0.05));
        ctx.waitTicks(20);
        String sounds = "com.killer560.hub.util.ModSounds";
        int alarms0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(sounds, "correctionAlarmsPlayed"));
        long m = LogTap.mark();
        ctx.getInput().holdKey(o -> o.keyUp);
        try {
            check(waitFor(ctx, 60, () -> {
                Vec3 r = relPos(ctx);
                return r.z >= 12.2 || r.y < stand + 0.5;
            }), "he never got over the pillar (at " + relPos(ctx) + ")");
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
        }
        // Mid-fall: well below the stand, above the column.
        boolean inFall = waitFor(ctx, 60, () -> {
            Vec3 r = relPos(ctx);
            return r.y < stand - 3 && r.y > colTop + 2;
        });
        boolean runningInFall = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        c.server().command("execute as @p at @s run tp @s ~ ~0.4 ~");
        check(waitFor(ctx, 160, () -> {
            for (int y = F; y <= colTop; y++) {
                if (!blockAir(ctx, 13, y, 12)) {
                    return false;
                }
            }
            return relPos(ctx).y < F + 0.5;
        }), "the column was not all broken, or he never landed below it (at " + relPos(ctx) + ")");
        ctx.waitTicks(70); // past the fall's round-trip tail, the 2 s chat gap and the 3 s alarm gap
        List<String> fall = LogTap.since(m);
        int alarmsFall = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(sounds, "correctionAlarmsPlayed")) - alarms0;
        long m2 = LogTap.mark();
        boolean runningAfter = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        c.server().command("execute as @p at @s run tp @s ~0.3 ~ ~");
        ctx.waitTicks(15);
        List<String> after = LogTap.since(m2);
        int alarmsAfter = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(sounds, "correctionAlarmsPlayed"))
                - alarms0 - alarmsFall;
        Map<int[], String> clear = new LinkedHashMap<>();
        for (int y = F + 9; y <= stand + 3; y++) {
            clear.put(new int[]{13, y, 12}, "minecraft:air");
            clear.put(new int[]{13, y, 11}, "minecraft:air");
        }
        setBlocks(ctx, clear);
        resetRoutes(ctx);
        long quietLines = fall.stream().filter(l -> l.contains("[Correction] Auto Routes:") && l.contains("in a breaker fall")
                && l.contains("(no chat line, no alarm)")).count();
        boolean chatInFall = fall.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("Server correction:"));
        long loudLines = after.stream().filter(l -> l.contains("[Correction] Auto Routes:")
                && !l.contains("no chat line")).count();
        boolean chatAfter = after.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("Server correction:"));
        c.note(String.format(Locale.ROOT, "in the fall (%s, route running %s): %d quiet log line(s), chat line %s, alarms %d;"
                        + " on the floor (route running %s): %d alerting log line(s), chat line %s, alarms %d", inFall,
                runningInFall, quietLines, chatInFall, alarmsFall, runningAfter, loudLines, chatAfter, alarmsAfter));
        check(inFall && runningInFall, "the correction did not go in mid-fall with the route running (nothing tested)");
        check(quietLines >= 1, "the fall's correction was not logged as a quiet one");
        check(!chatInFall && alarmsFall == 0, "the fall's correction alerted: chat line " + chatInFall + ", alarms " + alarmsFall);
        check(runningAfter && loudLines >= 1 && chatAfter && alarmsAfter >= 1, "a correction on the floor after the fall did not"
                + " alert as before: log " + loudLines + ", chat line " + chatAfter + ", alarms " + alarmsAfter);
    }

    private static void caseBreakerFallLag(Session c, int ms, int stallMs) {
        caseBreakerFallLag(c, ms, stallMs, null);
    }

    private static void caseBreakerFallLag(Session c, int ms, int stallMs, dev.testkit.gametest.SameTick.Act act) {
        caseBreakerFallLag(c, ms, stallMs, act, false);
    }

    /** {@code instant}: the breaker is a pickaxe with a tool speed of 500, which vanilla (and GrimAC) break stone bricks with
     *  in one hit even in the air, as Hypixel's Dungeonbreaker does in a dungeon; the column is New Trap's 7 blocks and the
     *  fall is timed (digspeed-1201). */
    private static void caseBreakerFallLag(Session c, int ms, int stallMs, dev.testkit.gametest.SameTick.Act act,
                                           boolean instant) {
        try {
            breakerFall(c, ms, stallMs, act, instant);
        } finally {
            if (instant) {
                giveHotbar(c.ctx(), c.hx(), c); // the slow breaker back for the next case, whatever this one did
            }
        }
    }

    /** For {@link #digAndAttackApart}: a packet as START, ATTACK (26.2: an interact), MOVE, END or nothing. */
    private static String digOrAttack(Object o) {
        if (o instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket a) {
            return a.getAction() == net.minecraft.network.protocol.game.ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                    ? "START" : "";
        }
        if (o instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket) {
            return "MOVE";
        }
        if (o instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) {
            return "END";
        }
        String name = o instanceof net.minecraft.network.protocol.Packet<?> p ? p.type().id().getPath() : "";
        return name.equals("attack") || name.equals("interact") ? "ATTACK" : "";
    }

    /** The encoded packets of the same-attack fall: dig STARTs and entity attacks both went, never in one tick (GrimAC
     *  MultiActionsF by its decompiled source, not by a trial): the reason his clicks cost the fall its ticks. */
    private static void digAndAttackApart(Session c) {
        int starts = 0;
        int attacks = 0;
        int both = 0;
        boolean start = false;
        boolean attack = false;
        boolean moved = false;
        for (dev.testkit.harness.WireCapture.Sent x : dev.testkit.harness.WireCapture.snapshot()) {
            switch (x.text()) {
                case "START" -> {
                    starts++;
                    start = true;
                }
                case "ATTACK" -> {
                    attacks++;
                    attack = true;
                }
                case "MOVE", "END" -> {
                    // A tick ends at its movement packet, or at its tick end when it sent none.
                    boolean end = x.text().equals("END");
                    if (!end || !moved) {
                        both += start && attack ? 1 : 0;
                        start = attack = false;
                    }
                    moved = !end;
                }
                default -> {
                }
            }
        }
        c.note("wire: " + starts + " dig START(s), " + attacks + " entity attack(s), " + both + " tick(s) with both");
        check(starts > 0 && attacks > 0, "nothing tested: " + starts + " dig START(s), " + attacks + " entity attack(s) on the wire");
        check(both == 0, both + " tick(s) carried a dig START and an entity attack (GrimAC MultiActionsF)");
    }

    private static void breakerFall(Session c, int ms, int stallMs, dev.testkit.gametest.SameTick.Act act, boolean instant) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int stand = F + 12;
        int colTop = F + (instant ? 6 : 2);
        String timing = null;
        int early0 = instant ? ((Number) ctx.computeOnClient(mc -> sentBeforeTravel())).intValue() : 0;
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
        Map<int[], String> put = new LinkedHashMap<>();
        JsonArray blocks = new JsonArray();
        for (int y = F; y <= stand; y++) {
            boolean pillar = y <= colTop || y == stand;
            put.put(new int[]{13, y, 12}, pillar ? "minecraft:stone_bricks" : "minecraft:air");
            put.put(new int[]{13, y, 11}, "minecraft:stone");
            if (pillar) {
                blocks.add("13 " + y + " 12");
            }
        }
        for (int y = stand + 1; y <= stand + 3; y++) {
            // Above the arena's cleared F..F+8: whatever the world had there blocked his walk at z 11.7 (first run).
            put.put(new int[]{13, y, 12}, "minecraft:air");
            put.put(new int[]{13, y, 11}, "minecraft:air");
        }
        setBlocks(ctx, put);
        JsonObject br = node("DUNGEON_BREAKER", 13, 12, 0f, 0f);
        br.addProperty("y", (double) (stand + 1));
        br.add("blocks", blocks);
        br.addProperty("start", true);
        writeRoute(ctx, List.of(br));
        double[] p = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, 13.5, (double) (stand + 1), 11.3});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, 0f});
            return new double[]{v.x, v.y, v.z, yaw};
        });
        lookYaw = (float) p[3];
        lookPitch = 30f;
        c.server().command("effect give @a minecraft:resistance 40 4 true"); // a 13-block fall, no physics change
        if (instant) {
            // Off the ground vanilla mines at a fifth of the speed, and his falls dig in the air, where Hypixel's Dungeonbreaker
            // still breaks in one hit (his 12-01 hand mine-down was predicted mid-fall): 500 / 1.5 / 30 / 5 = 2.2.
            c.server().command("item replace entity @a hotbar.2 with minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},"
                    + "unbreakable={},tool={rules:[{blocks:\"#minecraft:mineable/pickaxe\",speed:500.0,correct_for_drops:true}]},"
                    + "lore=[{text:\"Charges: 20/20\",italic:false}]]");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
            float[] prog = {0f};
            String[] why = {""};
            boolean one = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> {
                prog[0] = net.minecraft.world.level.block.Blocks.STONE_BRICKS.defaultBlockState()
                        .getDestroyProgress(mc.player, mc.level, mc.player.blockPosition());
                why[0] = mc.player.getMainHandItem().getComponents() + " break speed "
                        + mc.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED);
                return prog[0] >= 5.0f;
            }));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            ctx.waitTicks(3);
            check(one, "the instant breaker does not break stone bricks in one hit by vanilla rules in the air (progress "
                    + prog[0] + " where he stands; " + why[0] + ")");
        }
        session.hx().call("dungeon.tp", "x", p[0], "y", p[1], "z", p[2], "yaw", (float) p[3], "pitch", 30f);
        Vec3 target = new Vec3(p[0], p[1], p[2]);
        waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(target) < 0.05));
        ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(ms));
        ctx.waitTicks(20);
        long m = LogTap.mark();
        double fallFrom = p[1] - 0.2;
        dev.testkit.gametest.SameTick.Act A = dev.testkit.gametest.SameTick.Act.ATTACK;
        if (act == A) {
            // An interaction entity round the whole fall, so his left click has a target whatever the breaker's turns left
            // his look on (newtrap-sametick-fix-1127: with nothing in his crosshair the click went nowhere).
            c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %.2f %.2f {width:6f,height:16f,"
                    + "response:true,Tags:[\"k560fall\"]}", p[0], p[1] - (stand + 1 - F) - 1, p[2]));
        }
        if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
            c.server().command("item replace entity @a hotbar.8 with air"); // his click's slot (SameTick: left empty)
        }
        // His left click every third tick: the breaker waits a tick for each (his own dig on a block is a second dig in the
        // server tick, MultiBreak), so one every tick would hold the column for the whole fall.
        dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(
                act, act == A ? 3 : 1, pk -> pk instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket, 7, 8)
                .armedBy(() -> mc.player != null && mc.player.getY() < fallFrom));
        int[] tps = {0};
        if (act == A) {
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.describe = GrimAutoRoutesTests::digOrAttack;
                dev.testkit.harness.WireCapture.start();
            });
        }
        startSampling(ctx);
        session.hx().call("dungeon.groundWatch", "on", true);
        boolean gone;
        JsonObject watch;
        Vec3 at;
        List<Sample> s;
        try {
            ctx.getInput().holdKey(o -> o.keyUp);
            boolean onPillar;
            try {
                onPillar = waitFor(ctx, 60, () -> {
                    Vec3 r = relPos(ctx);
                    return r.z >= 12.2 || r.y < stand + 0.5;
                });
            } finally {
                ctx.getInput().releaseKey(o -> o.keyUp);
            }
            if (stallMs > 0) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(ms + stallMs));
            }
            check(onPillar, "he never got over the pillar (at " + relPos(ctx) + ")");
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc,
                        new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            }
            gone = waitFor(ctx, 160, () -> {
                // His teleport accept in the fall's dig ticks: three server teleports where he is, three ticks apart.
                if (act == dev.testkit.gametest.SameTick.Act.TP && tps[0] < 9
                        && ctx.computeOnClient(mc -> mc.player.getY() < fallFrom) && tps[0]++ % 3 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                for (int y = F; y <= colTop; y++) {
                    if (!blockAir(ctx, 13, y, 12)) {
                        return false;
                    }
                }
                return blockAir(ctx, 13, stand, 12) && relPos(ctx).y < F + 0.5;
            });
            ctx.waitTicks(30);
            watch = session.hx().call("dungeon.groundWatch").getAsJsonObject();
            s = stopSampling(ctx);
            at = relPos(ctx);
        } finally {
            session.hx().call("dungeon.groundWatch", "on", false);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.Latency.remove();
                if (act == A) {
                    dev.testkit.harness.WireCapture.stop();
                    dev.testkit.harness.WireCapture.describe = null;
                }
                if (act == dev.testkit.gametest.SameTick.Act.CLICK) dev.testkit.compat.McCompat.setScreen(mc, null);
            });
            if (act == A) c.server().command("kill @e[type=minecraft:interaction,tag=k560fall]");
        }
        printTrace("breaker fall lag", s);
        if (instant) {
            // Client ticks from the node's dig of the block under him to his feet at the floor, and the ticks his fall
            // stopped on the way (a column block still in his world). Free fall over 13 blocks is 19 ticks after the dig.
            double off = p[1] - (stand + 1);
            int digTick = -1;
            int landTick = -1;
            int fallStart = -1; // the last tick at the stand's height: walking off the stone beside it is not the mine-down
            int stops = 0;
            Vec3 prev = null;
            for (Sample x : s) {
                if (digTick < 0 && x.out().stream().anyMatch(o -> o.contains("player_action"))) {
                    digTick = x.tick();
                }
                if (digTick >= 0 && landTick < 0 && x.pos().y < off + F + 0.5) {
                    landTick = x.tick();
                }
                if (digTick >= 0 && landTick < 0 && prev != null && prev.y < p[1] - 0.05 && x.pos().y > prev.y - 0.01) {
                    stops++;
                }
                if (landTick < 0 && x.pos().y > p[1] - 0.01) {
                    fallStart = x.tick();
                }
                prev = x.pos();
            }
            for (Sample x : s) {
                if (x.tick() >= fallStart && (landTick < 0 || x.tick() <= landTick)) {
                    println(String.format(Locale.ROOT, "FALLPOS t%d y %.4f %s", x.tick(), x.pos().y - off, x.out()));
                }
            }
            int fall = digTick < 0 || landTick < 0 ? -1 : landTick - digTick;
            println(String.format(Locale.ROOT, "DIGSPEED %s ping=%d stall=%d fromDig=%d fromFall=%d stops=%d", c.name(), ms,
                    stallMs, fall, landTick - fallStart, stops));
            c.note(String.format(Locale.ROOT, "mine-down: %d tick(s) from the stand dig, %d from the last tick at its height, to"
                    + " the floor (13 blocks), %d tick(s) stopped on a column block", fall, landTick - fallStart, stops));
            // Judged at the end, so a flag or a correction is never hidden behind it.
            if (fallStart < 0 || landTick < 0) {
                timing = "no fall or no landing in the samples (start " + fallStart + ", land tick " + landTick + ")";
            } else if (landTick - fallStart > (act == A ? 24 : 19) || (act != A && stops > 0)) {
                // His separate left clicks on an entity every third tick each take that tick's dig (an attack and a START in
                // one tick are GrimAC MultiActionsF), so two digs in three ticks fall behind him and he stands once: 24.
                timing = "the fall stopped " + stops + " tick(s) on column blocks still in his world and took "
                        + (landTick - fallStart) + " ticks for 13 blocks (free fall 18-19)";
            }
        }
        if (act == A) {
            digAndAttackApart(c);
        }
        if (st != null) {
            // On the wire: his use / right click / container click shares a server tick with a breaker dig and never
            // comes after it (a use after a START is GrimAC PacketOrderI, newtrap-sametick-fix-1127). His left click
            // never shares one (the dig waits a tick for it); a swap or a teleport accept only has to go out.
            boolean shares = act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK
                    || act == dev.testkit.gametest.SameTick.Act.CLICK;
            int after = st.playerAfterFeature();
            dev.testkit.gametest.SameTick.judge(c, st, "breakerfall " + act, shares ? dev.testkit.gametest.SameTick.Expect.SHARE
                    : act == A ? dev.testkit.gametest.SameTick.Expect.APART : dev.testkit.gametest.SameTick.Expect.ACTED);
            check(!shares || after == 0, "breakerfall " + act + ": his packet followed a breaker dig in " + after
                    + " server tick(s) (GrimAC PacketOrderI)");
        }
        int digs = count(s, "player_action");
        long corrections = LogTap.since(m).stream().filter(l -> l.contains("[Correction] Auto Routes")).count();
        int overAir = watch.get("overAir").getAsInt();
        int inside = watch.get("inside").getAsInt();
        int teleports = count(s, "accept_teleportation");
        int grim = c.scenario().flags().size();
        // The column's digs in the order they went out (the stand block, the node's own dig, is above it).
        List<Integer> order = new ArrayList<>();
        java.util.regex.Pattern dig = java.util.regex.Pattern.compile("Breaker dig sent: START_DESTROY_BLOCK -?\\d+, (-?\\d+), ");
        for (String l : LogTap.since(m)) {
            java.util.regex.Matcher mm = dig.matcher(l);
            if (mm.find() && Integer.parseInt(mm.group(1)) <= colTop) {
                order.add(Integer.parseInt(mm.group(1)));
            }
        }
        boolean topDown = order.size() == colTop - F + 1;
        for (int i = 1; i < order.size(); i++) {
            topDown &= order.get(i) < order.get(i - 1);
        }
        // FALLTABLE: one machine-read line per case (newtrap-fall-1127 table: ping, standing-on-air ticks, GrimAC).
        println(String.format(Locale.ROOT, "FALLTABLE %s ping=%d stall=%d overAir=%d inside=%d teleports=%d grim=%d order=%s"
                + " predicted=%s digs=%d", c.name(), ms, stallMs, overAir, inside, teleports, grim, order,
                logHas(m, "predicted gone"), digs));
        c.note(String.format(Locale.ROOT, "breaker fall lag %d ms (+%d stall): %d dig packet(s), column order %s, linger %s,"
                        + " column gone %s, ended at y %.2f (floor %d), server: %d tick(s) ground over its air, %d inside its"
                        + " blocks %s, %d correction(s), %d teleport(s), %d GrimAC line(s), predicted lines %s", ms, stallMs,
                digs, order, logHas(m, "block(s) broken"), gone, at.y, F, overAir, inside, watch.get("first"), corrections,
                teleports, grim, logHas(m, "predicted gone")));
        // Restore the air the arena does not clear (it clears F..F+8).
        Map<int[], String> clear = new LinkedHashMap<>();
        for (int y = F + 9; y <= stand + 3; y++) {
            clear.put(new int[]{13, y, 12}, "minecraft:air");
            clear.put(new int[]{13, y, 11}, "minecraft:air");
        }
        setBlocks(ctx, clear);
        check(logHas(m, "DUNGEON_BREAKER acted"), "the breaker node never fired");
        check(logHas(m, "block(s) broken") && logHas(m, "Breaker linger"), "the column was not mined as he fell");
        check(digs >= colTop - F + 2, "only " + digs + " dig packet(s) for " + (colTop - F + 2) + " blocks");
        check(gone, "the column was not all broken, or he never landed below it (at " + at + ")");
        check(topDown, "the column was not dug nearest first (top down): " + order);
        // Ground over the server's air left with a dig lead under the round trip is measured (FALLTABLE), not failed:
        // reach caps the lead, so no client order removes it at every ping (newtrap-fall-1127). -Dtestkit.fallStrict=true
        // fails on it.
        check(!Boolean.getBoolean("testkit.fallStrict") || overAir == 0, overAir + " server tick(s) of ground over the"
                + " server's air " + watch.get("first"));
        check(inside == 0, inside + " server tick(s) inside a block the server still has " + watch.get("first"));
        check(corrections == 0 && (teleports == 0 || act == dev.testkit.gametest.SameTick.Act.TP), corrections + " correction(s), " + teleports + " teleport(s) during the fall");
        noteFlags(c, s);
        check(timing == null, timing);
        if (instant) {
            int early = ((Number) ctx.computeOnClient(mc -> sentBeforeTravel())).intValue() - early0;
            check(early >= colTop - F + 2, "only " + early + " send(s) went ahead of a tick's travel");
        }
    }

    /** {@code BeforeMove.sentBeforeTravel}; 0 on a jar without it (origin fails on the timing, not on a missing method). */
    private static int sentBeforeTravel() {
        try {
            return (Integer) Class.forName("com.killer560.hub.util.BeforeMove").getMethod("sentBeforeTravel").invoke(null);
        } catch (ReflectiveOperationException none) {
            return 0;
        }
    }

    /** A use node with the AOTV: Instant Transmission, shift up, from the packet's rotation. */
    private static void caseUse(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        JsonObject before = stats();
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        tpRel(ctx, 10.5, 22.5, 180f, 0f);
        ctx.waitTicks(5);
        startSampling(ctx);
        cmd(ctx, "/ar add use");
        ctx.waitTicks(30);
        List<Sample> s = stopSampling(ctx);
        printTrace("use", s);
        Vec3 u = relPos(ctx);
        check(u.z < 16, "/ar add use did not transmit him toward -z (at " + u + ")");
        List<Sample> uses = useTicks(s);
        check(uses.size() == 1 && !uses.get(0).shift(), "expected one use with shift up, saw " + uses.size());
        check(delta(before, "transmissions") == 1, "the server made " + delta(before, "transmissions")
                + " transmission(s)");
        c.note("use: AOTV Instant Transmission to " + u + "; 1 use, shift up (empty-hand use: 62-argrim-hand)");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        noteFlags(c, s);
    }

    /**
     * 96-ar's playback route on Grim: S --ew--> T, where a stack of boom / ew / breaker must fire breaker, boom, ew with
     * the sneak held from #1 into #3 (0-tick warp); T --ew--> U; walk at U sprints; an await:1 etherwarp waits for a
     * chest secret (sneak released, screen does not stop it), then warps; a use node uses with shift up.
     */
    /**
     * killer560, 2026-10-06: a LEFT click while a node waits on its await fires the node now, and the click is swallowed.
     * Control: the same real left click (Fabric TestInput through the attack key) with no route running sends a swing,
     * so the counter can see one. Then an await:1 etherwarp start node, reached by a hand etherwarp, waits with no
     * secret; he looks down at the floor (where a vanilla left click would swing and start a dig) and left-clicks: the
     * warp must go, the server must make exactly one etherwarp, nothing but the use may go out for that click (no swing,
     * no player_action before or after it), and GrimAC must stay silent.
     */
    /**
     * mod ar-bridges-bat-1017 (killer560's Bridges: "after the second dungeon breaker I cannot get it to make that
     * etherwarp"). A lever clicked with the Aspect of the Void in hand stays unpaired; a breaker node then fires, and the
     * etherwarp stacked after it looks past a stone plate at head height that the 1.8 server's 1.54 ray meets and this
     * client's 1.27 look passes under (the hole rim in Bridges). The route pairs the lever click first with a bare use of
     * the Dungeon Breaker at the look the server has heard, then swaps back and warps the next tick. Against GrimAC: the
     * breaker's digs, the breaker use, the swap and the warp must draw nothing, and the warp must land on the target.
     */
    private static void caseBreakerWarpPaired(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        String label = act == null ? "breakerwarp" : "spendsame-" + act.name().toLowerCase(Locale.ROOT);
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{},
                        new Object[]{});
            } catch (AssertionError ignored) {
                // an older jar: no run memory
            }
        });
        Map<int[], String> put = new LinkedHashMap<>();
        put.put(new int[]{7, F + 2, 20}, "minecraft:stone");
        put.put(new int[]{16, F + 5, 20}, "minecraft:stone");
        put.put(new int[]{5, F, 20}, "minecraft:snow_block");
        put.put(new int[]{8, F, 22}, "minecraft:lever[face=floor,facing=east,powered=false]");
        setBlocks(ctx, put);
        JsonObject br = node("DUNGEON_BREAKER", 6, 20, 0f, 0f);
        JsonArray blocks = new JsonArray();
        blocks.add("5 " + F + " 20");
        br.add("blocks", blocks);
        br.addProperty("start", true);
        br.addProperty("awaitEnabled", true);
        br.addProperty("await", "SECRET");
        br.addProperty("amount", 1);
        float yaw = relYawTo(6, 20, 16, 20);
        float pitch = (float) -Math.toDegrees(Math.atan2(5.5 - 1.27, 16.0 - 6.5));
        JsonObject w = node("ETHERWARP", 6, 20, yaw, pitch);
        w.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 16.5, F + 6.05, 20.5));
        writeRoute(ctx, List.of(br, w));
        long mark = LogTap.mark();
        warpOnto(ctx, 6.5, 10.5, 6, 20);
        check(waitFor(ctx, 60, () -> logHas(mark, "Stack of 2")), "the breaker/etherwarp stack never fired (at "
                + relPos(ctx) + ")");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            BlockPos lever = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 22);
            Vec3 eye = mc.player.getEyePosition();
            Vec3 at = new Vec3(lever.getX() + 0.5, lever.getY() + 0.1, lever.getZ() + 0.5);
            double dx = at.x - eye.x;
            double dy = at.y - eye.y;
            double dz = at.z - eye.z;
            float ly = (float) -Math.toDegrees(Math.atan2(dx, dz));
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(ly - mc.player.getYRot()));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
        });
        ctx.waitTicks(3);
        JsonObject before = stats();
        startSampling(ctx);
        long m = LogTap.mark();
        // His own action in the spend's tick and the warp's (autoroutes-stuck-1126): every tick from the lever click on, a
        // few times; a teleport accept: the server teleports him where he stands on the click's tick and the next two.
        dev.testkit.gametest.SameTick st = act == null || act == dev.testkit.gametest.SameTick.Act.TP ? null
                : ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 6, 7);
                    t.allow(6);
                    return t;
                });
        boolean landed;
        try {
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("execute as @a at @s run summon zombie ^ ^ ^1.5 {NoAI:1b,Invulnerable:1b,Silent:1b,"
                        + "Tags:[\"sametick\"]}");
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            ctx.runOnClient(mc -> {
                BlockPos lever = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 22);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(lever.getX() + 0.5, lever.getY() + 0.1, lever.getZ() + 0.5), Direction.UP, lever, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            Vec3 top = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 16.5, (double) (F + 6), 20.5});
            });
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                for (int k = 0; k < 3; k++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    ctx.waitTick();
                }
            }
            landed = waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(top) < 0.4));
            ctx.waitTicks(10);
        } finally {
            // SameTick's tap sits on top of UseRotationWatch's: closed before stopSampling, also on a failure, or the
            // next case's watch chains to a dead tap (StackOverflowError, this case's first run).
            if (st != null) {
                ctx.runOnClient(mc -> st.close());
            }
        }
        List<Sample> s = stopSampling(ctx);
        List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
            List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
            dev.testkit.harness.WireCapture.stop();
            return l;
        });
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            c.server().command("kill @e[tag=sametick]");
        }
        printTrace(label, s);
        for (String l : LogTap.since(m)) {
            if (l.contains("[RightClick]") || l.contains("ETHERWARP") || l.contains("Etherwarp") || l.contains("Breaker")
                    || l.contains("DUNGEON_BREAKER")) {
                println("  " + l);
            }
        }
        boolean paired = logHas(m, "paired the block click at");
        boolean broke = blockAir(ctx, 5, F, 20);
        // autoroutes-stuck-1126: the spend goes once. Before the fix it went every tick (his Banners #5: 153 breaker uses in
        // 154 ticks) whenever one of the server's eyes met the plate and the other passed under it, and the warp never went.
        long spends = LogTap.since(m).stream().filter(l -> l.contains("paired the block click at")).count();
        long uses = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).count();
        c.note(String.format(Locale.ROOT, "%s: lever click paired by a breaker use %s (%d spend(s)), snow broken %s, landed on "
                + "the target %s, server etherwarps %d, use_item on the wire %d", label, paired, spends, broke, landed,
                delta(before, "etherwarps"), uses));
        check(logHas(m, "lever at") && logHas(m, "secrets met"), "the lever click did not meet the breaker's await");
        check(broke, "the breaker node did not break its snow block");
        // His own use pairs the click itself (a use of his AOTV right after it): then nothing is left to spend.
        boolean his = act == dev.testkit.gametest.SameTick.Act.USE;
        check(paired || his, "no Dungeon Breaker use paired the lever click before the warp - the case never happened");
        check(spends == 1 || his && spends == 0, label + ": the breaker use that pairs the click went " + spends + " times, expected once");
        if (act == null || act == dev.testkit.gametest.SameTick.Act.TP || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK
                || act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            check(landed, "the warp after the breaker did not land on the target (at " + relPos(ctx) + ")");
        }
        if (act == null) {
            check(delta(before, "etherwarps") == 1, "the server made " + delta(before, "etherwarps")
                    + " etherwarp(s), expected 1");
        }
        if (st != null) {
            dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        noteFlags(c, s);
    }

    /**
     * mod ar-nexttick-1015 (util/RightClick). An await met by a lever click made as Secret Aura makes it - the body turned
     * to the lever first (so the movement packets report it), then the click with the Aspect of the Void in hand - and the
     * warp the next tick: the route turns the body to the warp on the firing tick and sends the use after that tick's
     * movement packet has told the server; for a warp whose block is within reach it also sends the click on that block
     * first, as a vanilla right click does. Far (8 blocks) and near (3 blocks). Each must land, the server make exactly one
     * etherwarp, the warp go at most a tick after firing, and GrimAC say nothing (the session's verdict).
     */
    /** The chest's menu, kept when its window is hidden on arrival with no close packet (caseIwClose). */
    private static volatile net.minecraft.world.inventory.AbstractContainerMenu iwMenu;
    private static volatile boolean iwHideOnArrival;
    private static volatile boolean iwCloseAtStart;
    private static volatile int iwCloseTick = -1;
    private static boolean iwHooks;

    /**
     * 62-argrim-1102-iwclose (iwcause-1102): the v5 invwalk-play MultiActionsD, reproduced deterministically. An await:1
     * etherwarp waits by a chest with Inventory Walk (Stop To Click) on. The route is held on its use with the sneak down
     * (the mod's own "not enough mana" hold, PlayerStatsFeature.manaShort) while his click on the chest meets the await and
     * the chest's window arrives; the window is hidden on arrival with no close packet, as when it opens and closes between
     * two ticks, so the route never sees a screen and keeps the sneak. Once the server has the sneak, at the START of one
     * tick the window comes back and is closed (its close packet, while the screen is up: Inventory Walk holds it for a
     * still tick) and the mana hold is lifted, so the route sends the warp's use at that tick's END. On the unfixed jar the
     * use flushes the held close first with the sneak down - GrimAC MultiActionsD; fixed, the route waits for the close.
     * Required: the close held, the warp landed, GrimAC silent.
     */
    private static void caseIwClose(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String iwCfg = "invwalk.InventoryWalkConfig";
        String iw = "invwalk.InventoryWalkFeature";
        String stats = "playerstats.PlayerStatsFeature";
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{},
                        new Object[]{});
            } catch (Throwable ignored) {
                // an older jar: no run memory
            }
            if (!iwHooks) {
                iwHooks = true;
                net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((m, screen, w0, h0) -> {
                    if (iwHideOnArrival && screen instanceof net.minecraft.client.gui.screens.inventory.ContainerScreen) {
                        iwHideOnArrival = false;
                        m.execute(() -> {
                            if (dev.testkit.compat.McCompat.screen(m) == screen) {
                                iwMenu = m.player.containerMenu;
                                // Hidden with NO close packet: the server's container stays open, the route sees no screen.
                                dev.testkit.compat.McCompat.setScreen(m, null);
                                // The client's menu back to the inventory, as a close does: the route waits under an open
                                // menu (RouteExecutor.containerMenuOpen), and in v5 the window had been closed client-side.
                                m.player.containerMenu = m.player.inventoryMenu;
                                println("[iwclose] chest window hidden on arrival (menu " + iwMenu.containerId + ")");
                            }
                        });
                    }
                });
                // Ahead of every mod END handler (Auto Routes acts at END): the close goes after this tick's input packet
                // (which said sneak) and before the route's use - the v5 order, with no still tick between them.
                net.minecraft.resources.Identifier iwEarly = net.minecraft.resources.Identifier.parse("testkit:iwclose_early");
                ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(iwEarly, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
                ClientTickEvents.END_CLIENT_TICK.register(iwEarly, m -> {
                    if (!iwCloseAtStart || m.player == null || iwMenu == null) {
                        return;
                    }
                    iwCloseAtStart = false;
                    // The close goes out at this tick's START, before the route acts at its END, with Inventory Walk in the
                    // state an open screen puts it in (no screen is set: opening one would let the route's keys go). It is
                    // held for a still tick (the server's input says sneak); the mana hold lifts so the warp's use goes
                    // this same tick - the v5 order.
                    dev.testkit.gametest.mod.Mod.setField("invwalk.InventoryWalkFeature", "active", true);
                    m.player.connection.send(new net.minecraft.network.protocol.game.ServerboundContainerClosePacket(
                            iwMenu.containerId));
                    dev.testkit.gametest.mod.Mod.setField("invwalk.InventoryWalkFeature", "active", false);
                    m.player.containerMenu = m.player.inventoryMenu;
                    iwMenu = null;
                    dev.testkit.gametest.mod.Mod.setField("playerstats.PlayerStatsFeature", "manaShort", false);
                    iwCloseTick = PacketTrace.tickCount();
                    println("[iwclose] close sent at a tick END ahead of the route, mana hold lifted, server sneak "
                            + m.player.getLastSentInput().shift());
                });
            }
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", true);
            dev.testkit.gametest.mod.Mod.set(iwCfg, "setStopToClick", true);
        });
        iwMenu = null;
        iwCloseTick = -1;
        try {
            setBlocks(ctx, Map.of(new int[]{8, F, 8}, "minecraft:chest[facing=west]"));
            JsonObject w = ew(6, 6, 14, 6, true);
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            writeRoute(ctx, List.of(w));
            long mark = LogTap.mark();
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), "the await node never began (at "
                    + relPos(ctx) + ")");
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 8);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 at = Vec3.atCenterOf(chest);
                double dx = at.x - eye.x;
                double dy = at.y - eye.y;
                double dz = at.z - eye.z;
                float yaw = (float) -Math.toDegrees(Math.atan2(dx, dz));
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(3);
            long held0 = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "closesHeld"))
                    .longValue());
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField(stats, "manaShort", true));
            iwHideOnArrival = true;
            ctx.runOnClient(mc -> {
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 8);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        Vec3.atCenterOf(chest).add(0.5, 0, 0), Direction.EAST, chest, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            boolean ready = waitFor(ctx, 60, () -> iwMenu != null && logHas(m, "await 1/1 secrets met")
                    && ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift()));
            check(ready, "never had the hidden chest window and the warp's sneak at the server together (window "
                    + (iwMenu != null) + ", await met " + logHas(m, "await 1/1 secrets met") + ")");
            ctx.waitTicks(2);
            iwCloseAtStart = true;
            Vec3 landed = waitLanded(ctx, 14, 6, 80);
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("iwclose", s);
            long held = ctx.computeOnClient(mc -> ((Number) dev.testkit.gametest.mod.Mod.staticCall(iw, "closesHeld"))
                    .longValue()) - held0;
            boolean waited = logHas(m, "Inventory Walk holds a container close");
            boolean flushedByUse = logHas(m, "(a use is going out)");
            for (String l : LogTap.since(m)) {
                if (l.contains("[InvWalk]") || l.contains("iwclose") || l.contains("Etherwarp use sent")
                        || l.contains("input installed") || l.contains("holds a container close")) {
                    println("  " + l);
                }
            }
            c.note("iwclose: close at tick " + iwCloseTick + ", closes held " + held + ", route waited for the close " + waited
                    + ", close flushed by the use " + flushedByUse + ", landed " + landed);
            check(held >= 1, "Inventory Walk held no close - the collision did not happen, the case proves nothing");
            check(landed != null, "the etherwarp never landed");
            noteFlags(c, s);
        } finally {
            iwHideOnArrival = false;
            iwCloseAtStart = false;
            ctx.runOnClient(mc -> {
                if (iwMenu != null) {
                    mc.player.connection.send(new net.minecraft.network.protocol.game.ServerboundContainerClosePacket(
                            iwMenu.containerId));
                    mc.player.containerMenu = mc.player.inventoryMenu;
                }
            });
            iwMenu = null;
            ctx.runOnClient(mc -> {
                dev.testkit.gametest.mod.Mod.setField(stats, "manaShort", false);
                dev.testkit.gametest.mod.Mod.set(iwCfg, "setEnabled", false);
            });
        }
    }

    private static void caseClickWarp(Session c) {
        ClientGameTestContext ctx = c.ctx();
        for (boolean near : new boolean[]{false, true}) {
            String label = near ? "clickwarp near" : "clickwarp far";
            int tx = near ? 9 : 14;
            resetRoutes(ctx);
            arena(ctx, false);
            // Each run its own: the mod remembers a lever got earlier this run (RouteRunMemory) and would meet the await.
            ctx.runOnClient(mc -> {
                try {
                    Class.forName("com.killer560.hub.autoroutes.RouteRunMemory").getDeclaredMethod("reset").setAccessible(true);
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{},
                            new Object[]{});
                } catch (ReflectiveOperationException | AssertionError ignored) {
                    // an older jar: no run memory
                }
            });
            setBlocks(ctx, Map.of(new int[]{8, F, 8}, "minecraft:lever[face=floor,facing=east,powered=false]"));
            JsonObject w = ew(6, 6, tx, 6, true);
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            writeRoute(ctx, List.of(w));
            long mark = LogTap.mark();
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), label + ": the await node never began (at "
                    + relPos(ctx) + ")");
            ctx.waitTicks(10);
            // Secret Aura's turn to the lever: the body faces it, a few ticks of movement packets report it.
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                BlockPos lever = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 8);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 at = new Vec3(lever.getX() + 0.5, lever.getY() + 0.1, lever.getZ() + 0.5);
                double dx = at.x - eye.x;
                double dy = at.y - eye.y;
                double dz = at.z - eye.z;
                float yaw = (float) -Math.toDegrees(Math.atan2(dx, dz));
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(3);
            check(!logHas(mark, "secrets met"), label + ": the await was met before the click");
            JsonObject before = stats();
            startSampling(ctx);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> {
                BlockPos lever = real(ModUnderTest.staticCall(FRAME, "current"), 8, F, 8);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(lever.getX() + 0.5, lever.getY() + 0.1, lever.getZ() + 0.5), Direction.UP, lever, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            Vec3 landed = waitLanded(ctx, tx, 6, 40);
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace(label, s);
            String acted = null;
            for (String l : LogTap.since(m)) {
                if (l.contains("[RightClick]") || l.contains("Node #1 ETHERWARP") || l.contains("Etherwarp: landed")) {
                    println("  " + l);
                }
                if (acted == null && l.contains("Node #1 ETHERWARP acted")) {
                    acted = l;
                }
            }
            check(logHas(m, "lever at") && logHas(m, "secrets met"), label + ": the lever click did not meet the await");
            check(landed != null, label + ": the warp after the lever click did not land (at " + relPos(ctx) + ")");
            check(delta(before, "etherwarps") == 1, label + ": the server made " + delta(before, "etherwarps")
                    + " etherwarp(s), expected 1");
            // 2026-10-21: the warp is held one tick after a block click with the same item, because Hypixel gave no
            // teleport one tick after such a click in 45 of 69 measured warps (2026-10-19; AutoRoutes' click-gap hold).
            // So the warp goes 0 to 3 ticks after the click (arwrong-1118: the gap is 3, 15 of 74 refused at 2 in his
            // 2026-11-18 routes); more than that is the failure.
            check(acted != null && (acted.contains("acted 0 tick(s)") || acted.contains("acted 1 tick(s)")
                    || acted.contains("acted 2 tick(s)") || acted.contains("acted 3 tick(s)")),
                    label + ": the warp went more than 3 ticks after the click: " + acted);
            if (near) {
                check(logHas(m, "sent the block half of the right click first"), label + ": the near warp did not send the "
                        + "click on its block first (vanilla's two-packet right click)");
            }
        }
    }

    private static void caseAwaitSkip(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        // An item an earlier case left lying here, picked up 7 ticks before the route started (inside
        // AwaitEvents.START_LOOKBACK), met the await before it ever waited (2026-10-15 run on mod ac-optimize-1015).
        c.server().command("kill @e[type=minecraft:item]");
        ctx.waitTicks(15);
        // ---- control: a vanilla left click, no route ----
        tpRel(ctx, 10.5, 10.5, 0f, 70f);
        ctx.waitTicks(5);
        startSampling(ctx);
        ctx.getInput().holdKey(o -> o.keyAttack);
        ctx.waitTicks(3);
        ctx.getInput().releaseKey(o -> o.keyAttack);
        ctx.waitTicks(5);
        List<Sample> control = stopSampling(ctx);
        printTrace("awaitskip control", control);
        check(count(control, dev.testkit.compat.McPackets.swingId()) >= 1, "the control left click sent no swing - the click never reached the game, so a "
                + "clean window below would prove nothing");

        JsonObject w = ew(6, 6, 14, 6, true);
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        writeRoute(ctx, List.of(w));
        long mark = LogTap.mark();
        warpOnto(ctx, 6.5, 10.5, 6, 6);
        check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), "the await node never began (at "
                + relPos(ctx) + ")");
        // His own mouse turn down at the floor while it waits (the route never stops for a turn during an await).
        ctx.runOnClient(mc -> mc.player.setXRot(70f));
        ctx.waitTicks(20);
        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")),
                "the route is not running while it waits on its await");
        check(!logHas(mark, "secrets met"), "the await was met with no secret");
        JsonObject before = stats();
        startSampling(ctx);
        ctx.getInput().holdKey(o -> o.keyAttack);
        ctx.waitTicks(3);
        ctx.getInput().releaseKey(o -> o.keyAttack);
        Vec3 landed = waitLanded(ctx, 14, 6, 60);
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        printTrace("awaitskip", s);
        check(logHas(mark, "left click skipped the await"), "the left click did not skip the await (log)");
        check(landed != null, "the left click did not fire the etherwarp (at " + relPos(ctx) + ")");
        check(useTicks(s).size() == 1, "the skip sent " + useTicks(s).size() + " use_item packet(s), expected 1");
        check(delta(before, "etherwarps") == 1, "the server made " + delta(before, "etherwarps") + " etherwarp(s)");
        // A use that succeeds client-side swings the hand in its own tick; any other swing is the click getting through.
        int stray = 0;
        for (Sample x : s) {
            stray += (int) Math.max(0, x.out().stream().filter(dev.testkit.compat.McPackets.swingId()::equals).count()
                    - x.out().stream().filter("use_item"::equals).count());
        }
        check(stray == 0, "the swallowed left click still sent " + stray + " swing(s) of its own");
        check(count(s, "player_action") == 0, "the swallowed left click still sent " + count(s, "player_action")
                + " player_action packet(s)");
        // ---- a crypt node's wait for its kill: his left click ends it (killer560, 2026-10-06) ----
        Object arCfg = ctx.computeOnClient(mc -> ModUnderTest.config(AR_CONFIG));
        int ticksBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(arCfg, "getCryptAttackTicks",
                new Class<?>[]{}, new Object[]{}));
        ctx.runOnClient(mc -> {
            ModUnderTest.call(arCfg, "setCryptWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "HYPERION")});
            ModUnderTest.call(arCfg, "setCryptAttackTicks", new Class<?>[]{int.class}, new Object[]{200});
        });
        List<Sample> cs;
        try {
            resetRoutes(ctx);
            JsonObject crypt = node("CRYPT", 20, 14, 0f, 10f);
            crypt.addProperty("start", true);
            writeRoute(ctx, List.of(crypt));
            long cm = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 20.5, 11.5, 20, 14);
            check(waitFor(ctx, 60, () -> logHas(cm, "holding use")), "the crypt node never started holding use");
            ctx.waitTicks(12);
            ctx.getInput().holdKey(o -> o.keyAttack);
            ctx.waitTicks(3);
            ctx.getInput().releaseKey(o -> o.keyAttack);
            boolean skipped = waitFor(ctx, 10, () -> logHas(cm, "left click skipped the kill wait"));
            ctx.waitTicks(10);
            cs = stopSampling(ctx);
            printTrace("awaitskip crypt", cs);
            check(skipped, "his left click did not end the crypt node's wait for a kill");
            check(!logHas(cm, "up, moving on"), "the crypt node ran out its attack time instead of being skipped");
            check(ctx.computeOnClient(mc -> !mc.options.keyUse.isDown()), "the use key was left held after the skip");
            check(count(cs, "player_action") == 0, "the crypt skip sent " + count(cs, "player_action")
                    + " player_action packet(s) - the swallowed click dug");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(arCfg, "setCryptAttackTicks", new Class<?>[]{int.class},
                    new Object[]{ticksBefore}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
        }
        c.note("awaitskip: control click " + count(control, dev.testkit.compat.McPackets.swingId()) + " swing / " + count(control, "player_action")
                + " player_action; await skipped by a left click, 1 use, 0 stray swing, 0 player_action, landed " + landed
                + "; crypt kill wait skipped by a left click, 0 player_action");
        List<Sample> all = new ArrayList<>(s);
        all.addAll(cs);
        noteFlags(c, all);
    }

    private static void casePlay(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Hx hx = c.hx();
        setBlocks(ctx, Map.of(new int[]{14, F, 4}, "minecraft:cracked_stone_bricks",
                new int[]{14, F + 1, 4}, "minecraft:cracked_stone_bricks",
                new int[]{15, F, 8}, "minecraft:snow_block",
                new int[]{16, F, 8}, "minecraft:snow_block",
                new int[]{24, F, 24}, "minecraft:chest"));
        List<JsonObject> n = new ArrayList<>();
        n.add(ew(6, 6, 14, 6, true));                        // #1
        n.add(node("BOOM", 14, 6, 180f, 0f));                 // #2
        n.add(ew(14, 6, 22, 6, false));                      // #3
        JsonObject br = node("DUNGEON_BREAKER", 14, 6, 0f, 0f); // #4
        JsonArray blocks = new JsonArray();
        blocks.add("15 " + F + " 8");
        blocks.add("16 " + F + " 8");
        br.add("blocks", blocks);
        n.add(br);
        n.add(node("WALK", 22, 6, 0f, 0f));                  // #5
        JsonObject w = ew(22, 26, 14, 26, false);             // #6
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        n.add(w);
        JsonObject use = node("USE_ITEM", 14, 26, 180f, 0f);  // #7
        use.addProperty("item", "ASPECT_OF_THE_VOID");
        n.add(use);
        writeRoute(ctx, n);
        JsonObject before = stats();
        long mark = LogTap.mark();
        startSampling(ctx);
        warpOnto(ctx, 6.5, 10.5, 6, 6);
        boolean atAwait = waitFor(ctx, 200, () -> logHas(mark, "Node #6 ETHERWARP begins"));
        check(atAwait, "the route never reached the await node #6 (at " + relPos(ctx) + ")");
        // Hypixel repeats the room's "x/y Secrets" action bar every second; a route forgets the count when it starts,
        // so the first line it sees after that is the await's baseline.
        hx.overlay("§7     §70/5 Secrets");
        ctx.waitTicks(40);
        List<Sample> first = stopSampling(ctx);
        printTrace("play to await", first);
        int i4 = logIndex(mark, "Node #4 DUNGEON_BREAKER acted");
        int i2 = logIndex(mark, "Node #2 BOOM acted");
        int i3 = logIndex(mark, "Node #3 ETHERWARP acted");
        check(i4 >= 0 && i2 > i4 && i3 > i2, "T's stack did not fire breaker, boom, ew (log order " + i4 + ", " + i2
                + ", " + i3 + ")");
        check(blockAir(ctx, 14, F + 1, 4), "the stacked boom broke nothing");
        check(blockAir(ctx, 15, F, 8) && blockAir(ctx, 16, F, 8), "the stacked breaker did not break both blocks");
        check(logHasAll(mark, "Node #3 ETHERWARP acted 0 tick(s)", "sneak already held"),
                "the sneak was not held from #1 through the stack into #3 (0-tick warp)");
        List<Sample> uses = useTicks(first);
        // His own hand etherwarp onto the start node may or may not fall inside the sampled ticks; the route's two are
        // the last two before the await.
        check(uses.size() >= 2, "expected the two route etherwarps before the await, saw " + uses.size());
        uses = uses.subList(uses.size() - 2, uses.size());
        for (Sample x : first) {
            if (uses.size() >= 2 && x.tick() >= uses.get(0).tick() && x.tick() <= uses.get(1).tick()) {
                check(x.shift(), "shift was up on tick " + x.tick() + " between the #1 and #3 etherwarps");
            }
        }
        check(logHas(mark, "Sneak released after node #3: next is #5 WALK"), "the sneak was not released for the walk");
        check(first.stream().anyMatch(Sample::sprint), "the walk never sprinted");
        check(!first.get(first.size() - 1).shift(), "sneak was held while #6 awaits its secret");
        // ---- the chest and the secret ----
        startSampling(ctx);
        rightClick(ctx, 24, F, 24, Direction.UP);
        hx.overlay("§7     §71/5 Secrets");
        boolean met = waitFor(ctx, 60, () -> logHas(mark, "await met under a screen") || logHas(mark, "await held it"));
        check(met, "the await never saw the secret");
        check(logHas(mark, "await secret 1: chest at"), "the await was not met by the chest click");
        // The click meets the await (his rule; Hypixel credits the chest on the click), so the chest's window and #6's
        // warp race: window first, the route waits under it; warp first, a late window is waited under (mod 98b457be)
        // or the server closes the far chest before it shows. Both orders came up here (2026-10-05).
        check(waitFor(ctx, 40, () -> logHas(mark, "Node #6 ETHERWARP acted")
                || ctx.computeOnClient(mc -> McCompat.screen(mc) != null)), "after the click neither a window nor #6");
        boolean windowFirst = !logHas(mark, "Node #6 ETHERWARP acted");
        println("play: " + (windowFirst ? "the chest window came before the warp" : "the warp went out before any window"));
        Vec3 l6;
        if (windowFirst) {
            check(useTicks(stopSampling(ctx)).isEmpty(), "the etherwarp went out while the chest screen was open");
            startSampling(ctx);
            ctx.runOnClient(mc -> mc.player.closeContainer());
            l6 = waitLanded(ctx, 14, 26, 60);
        } else {
            check(!logHas(mark, "Stopped: a screen opened"), "a late chest window stopped the route");
            l6 = waitLanded(ctx, 14, 26, 60);
            // A late window, if the server sends one, arrives within a few ticks; #7 waits under it until it is closed.
            waitFor(ctx, 10, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
        }
        ctx.waitTicks(30);
        List<Sample> second = stopSampling(ctx);
        printTrace("play after chest", second);
        check(l6 != null, "#6 did not warp after the screen closed (at " + relPos(ctx) + ")");
        List<Sample> uses2 = useTicks(second);
        check(uses2.size() == 2 && uses2.get(0).shift() && !uses2.get(1).shift(),
                "expected #6's etherwarp (shift) and #7's use (no shift), saw " + uses2.size());
        check(relPos(ctx).z < 22, "#7's Instant Transmission did not move him toward -z (" + relPos(ctx) + ")");
        check(logHas(mark, "complete"), "the route did not complete");
        check(delta(before, "etherwarps") == 4 && delta(before, "superbooms") == 1 && delta(before, "transmissions") == 1,
                "server abilities: " + stats() + " vs before " + before);
        c.note("play: stack breaker->boom->ew with sneak held (0-tick), walk sprint, await:1 under a chest screen, "
                + "warp, use; server: 3 route etherwarps (+1 by hand onto the start), 1 superboom, 1 transmission");
        noteFlags(c, second);
    }

    /** Two etherwarps aimed at each other bounce until /ar stop, sneak held throughout. */
    private static void casePingPong(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        writeRoute(ctx, List.of(ew(6, 14, 14, 14, true), ew(14, 14, 6, 14, false)));
        JsonObject before = stats();
        startSampling(ctx);
        warpOnto(ctx, 6.5, 18.5, 6, 14);
        ctx.waitTicks(80);
        cmd(ctx, "/ar stop");
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        List<Sample> all = useTicks(s);
        // The first use is his own hand etherwarp onto the start node.
        List<Sample> uses = all.isEmpty() ? all : all.subList(1, all.size());
        printTrace("pingpong", s.subList(0, Math.min(s.size(), 40)));
        check(uses.size() >= 6, "only " + uses.size() + " warps in 80 ticks of ping-pong");
        for (Sample x : s) {
            if (!uses.isEmpty() && x.tick() >= uses.get(0).tick() && x.tick() <= uses.get(uses.size() - 1).tick()) {
                check(x.shift(), "shift released on tick " + x.tick() + " between two etherwarps");
            }
        }
        check(!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")),
                "/ar stop did not stop the ping-pong");
        // Counted over the whole trace: the sampled ticks can end a tick before the trace does.
        int sentUses = PacketTrace.sent("use_item");
        check(delta(before, "etherwarps") == sentUses, "client sent " + sentUses + " warps, server made "
                + delta(before, "etherwarps"));
        int gap = uses.size() < 2 ? -1 : (uses.get(uses.size() - 1).tick() - uses.get(0).tick()) / (uses.size() - 1);
        c.note("ping-pong: " + uses.size() + " warps in 80 ticks (about one every " + gap + " ticks), shift held");
        noteFlags(c, s);
    }

    /**
     * A long unconditional etherwarp chain under GrimAC: twelve warps round the arena (96-ar-chain's), reached by a hand
     * etherwarp onto the first. Ticks per warp, every use after the previous landing's teleport accept, the server's
     * etherwarp count, and what GrimAC says about warping as fast as the server answers.
     */
    private static void caseChain(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        List<Sample> all = new ArrayList<>();
        StringBuilder notes = new StringBuilder();
        try {
            // Etherwarps Per Second (killer560, 2026-10-06): a pace of 20/rate ticks between warps, never ahead of the
            // landing - 20/s is the server's round trip here (one tick), 10/s two ticks, 4/s five.
            for (int rate : new int[]{20, 10, 4}) {
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                        new Class<?>[]{int.class}, new Object[]{rate}));
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                JsonObject before = stats();
                long m = LogTap.mark();
                startSampling(ctx);
                warpOnto(ctx, 6.5, 10.5, 6, 6);
                Vec3 landed = waitLanded(ctx, end[0], end[1], 400);
                ctx.waitTicks(10);
                List<Sample> s = stopSampling(ctx);
                all.addAll(s);
                // The first use is his own hand etherwarp onto the start node.
                ArChainMeasure.Chain chain = ArChainMeasure.chain(1);
                int acted = 0;
                for (String l : LogTap.since(m)) {
                    acted += l.contains("ETHERWARP acted") ? 1 : 0;
                }
                int serverWarps = delta(before, "etherwarps");
                println("chain at " + rate + "/s: " + chain.describe() + "; server made " + serverWarps + " etherwarp(s)");
                notes.append(String.format(Locale.ROOT, "%d/s %.2f ticks/warp (gaps %s); ", rate, chain.ticksPerWarp(),
                        chain.gaps()));
                check(landed != null, rate + "/s: the chain did not reach its end at " + end[0] + "," + end[1] + " (at "
                        + relPos(ctx) + ")");
                check(acted == pts.length && chain.warps() == pts.length, rate + "/s: expected " + pts.length
                        + " route etherwarps, the log says " + acted + " acted and the trace has " + chain.warps());
                check(serverWarps == pts.length + 1, rate + "/s: the server made " + serverWarps + " etherwarps, expected "
                        + (pts.length + 1));
                // Since routes-chain-always-1127pm a warp never waits for the landing before it: the pace is the rate
                // setting alone, one warp a tick at 20/s whatever the round trip.
                double want = 20.0 / rate;
                check(Math.abs(chain.ticksPerWarp() - want) <= 0.3, String.format(Locale.ROOT, "%d/s: %.2f ticks per "
                        + "warp (gaps %s), expected %.2f", rate, chain.ticksPerWarp(), chain.gaps(), want));
            }
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                    new Class<?>[]{int.class}, new Object[]{20}));
        }
        c.note("chain: " + notes);
        noteFlags(c, all);
    }

    /**
     * standeye-ar-1123: Hypixel casts an etherwarp whose sneak reached the server in the same server tick from the STANDING
     * eye (hx dungeon.standingEye fresh). A route whose start node fires from an unsneaked stand sends the sneak and the
     * use within a tick of each other, so its look must land on the node's block from both eyes: two runs of the 8-block
     * warp must each land on (14,6) with a server warp (the standing eye alone lands past it), with his own action in the
     * same ticks when {@code act} is set (GrimAC silent, his packet and the warp both on the wire).
     */
    private static void caseStandEye(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        writeRoute(ctx, List.of(ew(6, 6, 14, 6, true)));
        session.hx().call("dungeon.standingEye", "fresh", true);
        dev.testkit.gametest.SameTick st = null;
        StringBuilder notes = new StringBuilder();
        try {
            for (int i = 0; i < 2; i++) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
                ctx.getInput().releaseKey(o -> o.keyShift);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                ensureInRoom(ctx); // his own USE warps may have taken him out of the room
                tpRel(ctx, 6.5, 4.4, 0f, 0f);
                ctx.waitTicks(6); // the unsneaked input is on the wire: the route's sneak will be fresh
                JsonObject before = stats();
                int castBefore = before.get("standingEyeCast").getAsInt();
                long m = LogTap.mark();
                walkOnto(ctx, 6.5, 4.4, 6, 6);
                // Armed once the route runs: his own action is not in the walk-on.
                if (act != null) {
                    st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                }
                if (act == dev.testkit.gametest.SameTick.Act.TP && i == 1) { // the last run: a teleport accept in the route's ticks
                    c.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                            (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                            "yaw", lookYaw, "pitch", lookPitch);
                }
                Vec3 landed = waitLanded(ctx, 14, 6, 60);
                ctx.waitTicks(6);
                if (st != null) {
                    dev.testkit.gametest.SameTick s2 = st;
                    ctx.runOnClient(mc -> s2.close());
                    c.note("same-tick " + act + " run " + i + ": " + st.report());
                    // Auto Routes takes his left click while it warps, so a DIG never reaches the wire (caseChainSame).
                    check(st.done() > 0 || act == dev.testkit.gametest.SameTick.Act.DIG, act + ": his action never went in (nothing tested)");
                    st = null;
                }
                int cast = stats().get("standingEyeCast").getAsInt() - castBefore;
                int warps = delta(before, "etherwarps");
                boolean acted = false;
                for (String l : LogTap.since(m)) {
                    acted |= l.contains("ETHERWARP acted");
                }
                notes.append(String.format(Locale.ROOT, "run %d: landed %s, %d server warp(s), %d standing cast(s), acted %s; ",
                        i, landed == null ? "NOT on (14,6), at " + relPos(ctx) : "on (14,6)", warps, cast, acted));
                check(acted && warps >= 1, "run " + i + ": the route warp never went out (" + notes + ")");
                // His own right click (USE) is a second warp of its own: only where the route's landing is judged does it not count.
                check(landed != null || act == dev.testkit.gametest.SameTick.Act.USE, "run " + i + ": the warp landed off (14,6): " + notes);
            }
            c.note("standeye route warp: " + notes);
            noteFlags(c, List.of());
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            session.hx().call("dungeon.standingEye", "fresh", false);
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        }
    }

    private static final String REPOSITION = "com.killer560.hub.autopuzzles.AutoReposition";
    private static final String PUZZLE_FREECAM = "com.killer560.hub.autopuzzles.FreeCam";
    private static volatile Object beamsRepo;
    /** {repo, spot}: started by the hook at START_CLIENT_TICK, where the puzzle autos call start (its sneak then rides that tick's input). */
    private static volatile Object[] beamsPending;
    private static volatile Boolean beamsStarted;
    private static boolean beamsHooked;

    /** The puzzle autos' own AutoReposition, built and started the way an auto does (package-private: reflection). */
    private static boolean beamsStart(Object repo, net.minecraft.client.Minecraft mc, BlockPos spot) {
        try {
            var m = Class.forName(REPOSITION).getDeclaredMethod("start", net.minecraft.client.Minecraft.class, BlockPos.class,
                    boolean.class, boolean.class, boolean.class);
            m.setAccessible(true);
            return (Boolean) m.invoke(repo, mc, spot, false, false, false);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("AutoReposition.start", e);
        }
    }

    private static void beamsCall(Object repo, String method, net.minecraft.client.Minecraft mc) {
        try {
            var m = Class.forName(REPOSITION).getDeclaredMethod(method, net.minecraft.client.Minecraft.class);
            m.setAccessible(true);
            m.invoke(repo, mc);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("AutoReposition." + method, e);
        }
    }

    /** Starts {@code repo} onto {@code spot} at the next START_CLIENT_TICK (as an auto does) and waits for it. */
    private static boolean beamsStartInTick(ClientGameTestContext ctx, Object repo, BlockPos spot) {
        beamsStarted = null;
        beamsPending = new Object[]{repo, spot};
        ctx.waitFor(mc -> beamsStarted != null, 40);
        return beamsStarted;
    }

    private static boolean beamsActive(Object repo) {
        try {
            var m = Class.forName(REPOSITION).getDeclaredMethod("isActive");
            m.setAccessible(true);
            return (Boolean) m.invoke(repo);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("AutoReposition.isActive", e);
        }
    }

    private static Object beamsNew() {
        try {
            var fc = Class.forName(PUZZLE_FREECAM).getDeclaredConstructor(String.class);
            fc.setAccessible(true);
            var c = Class.forName(REPOSITION).getDeclaredConstructor(String.class, Class.forName(PUZZLE_FREECAM));
            c.setAccessible(true);
            return c.newInstance("Beams test", fc.newInstance("Beams test"));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("AutoReposition(String, FreeCam)", e);
        }
    }

    /**
     * playtest-1127am-beamseye (mod b6d71a663; his 11-27 Hypixel run: Creeper Beams' reposition warps sent the tick after the
     * sneak were cast from the standing eye and missed). The puzzle autos' REAL AutoReposition (what Creeper Beams, Ice Fill
     * and the other puzzle warps run), started from an unsneaked stand with the 8-block spot of 1123-standeye, ticked at
     * START_CLIENT_TICK as the autos are, against the server that casts a fresh-sneak use from the standing eye: each run
     * must land on the spot with no resend. {@code act}: his own action in the same ticks (use, attack, hotbar swap, a
     * teleport accept), the feature's and his packets asserted on the wire through SameTick (done, feature windows, shared
     * server ticks). {@code second}: a second warp, started the tick the first lands, back to the first stand. GrimAC silent
     * is the harness's verdict.
     */
    private static void caseBeamsEye(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        if (!beamsHooked) {
            beamsHooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                Object[] p = beamsPending;
                if (p != null && mc.player != null) {
                    beamsPending = null;
                    beamsRepo = p[0];
                    beamsStarted = beamsStart(p[0], mc, (BlockPos) p[1]);
                    return; // the autos tick a reposition from the tick after its start
                }
                Object r = beamsRepo;
                if (r != null && mc.player != null && beamsActive(r)) {
                    beamsCall(r, "tick", mc);
                }
            });
        }
        BlockPos spot = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 14, F - 1, 6));
        BlockPos back = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 6, F - 1, 6));
        session.hx().call("dungeon.standingEye", "fresh", true);
        dev.testkit.gametest.SameTick st = null;
        StringBuilder notes = new StringBuilder();
        try {
            for (int i = 0; i < 2; i++) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
                ctx.getInput().releaseKey(o -> o.keyShift);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
                ensureInRoom(ctx);
                tpRel(ctx, 6.5, 6.5, 0f, 0f);
                ctx.waitTicks(6); // the unsneaked input is on the wire: the reposition's sneak will be fresh
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    session.server().command("kill @e[type=minecraft:zombie]");
                    session.server().command("execute as @p at @p run summon zombie ^ ^ ^2.4 {NoAI:1b,Invulnerable:1b,Silent:1b}");
                    ctx.waitTicks(3);
                }
                JsonObject before = stats();
                long m = LogTap.mark();
                if (act != null) {
                    st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                }
                Object repo = beamsNew();
                boolean started = beamsStartInTick(ctx, repo, spot);
                check(started, "run " + i + ": AutoReposition did not start onto " + spot.toShortString());
                if (act == dev.testkit.gametest.SameTick.Act.TP && i == 1) { // the last run: a teleport accept in the warp's ticks
                    c.hx().call("dungeon.tp", "x", (double) ctx.computeOnClient(mc -> mc.player.getX()), "y",
                            (double) ctx.computeOnClient(mc -> mc.player.getY()), "z", (double) ctx.computeOnClient(mc -> mc.player.getZ()),
                            "yaw", lookYaw, "pitch", lookPitch);
                }
                Vec3 landed = waitLanded(ctx, 14, 6, 80);
                int backWarps = 0;
                if (second && landed != null) {
                    // the second warp, started in the tick the first one's landing was seen
                    Object repo2 = beamsNew();
                    boolean again = beamsStartInTick(ctx, repo2, back);
                    check(again, "run " + i + ": the second AutoReposition did not start");
                    Vec3 home = waitLanded(ctx, 6, 6, 80);
                    check(home != null, "run " + i + ": the second warp did not land back on (6,6), at " + relPos(ctx));
                    backWarps = 1;
                }
                ctx.waitTicks(6);
                beamsRepo = null;
                ctx.runOnClient(mc -> beamsCall(repo, "cancel", mc));
                // His hotbar swap takes the AOTV out of his hand in the reposition's own ticks: the reposition gives way
                // (cancels, its auto starts it again later) and no use may go out with the other item.
                boolean yielded = act == dev.testkit.gametest.SameTick.Act.SWAP && LogTap.since(m).stream().anyMatch(l ->
                        l.contains("reposition canceled"));
                if (st != null) {
                    dev.testkit.gametest.SameTick s2 = st;
                    ctx.runOnClient(mc -> s2.close());
                    c.note("same-tick " + act + " run " + i + ": " + st.report());
                    check(st.done() > 0, act + ": his action never went in (nothing tested)");
                    check(st.featureWindows() > 0 || yielded, act + ": the feature's warp never reached the wire and it did not give way (nothing tested; " + st.report() + ")");
                    if (act != dev.testkit.gametest.SameTick.Act.ATTACK && act != dev.testkit.gametest.SameTick.Act.TP) {
                        check(st.both() > 0 || act == dev.testkit.gametest.SameTick.Act.SWAP,
                                act + ": no server tick carried both the warp's use and his (" + st.report() + ")");
                    }
                    st = null;
                }
                int warps = delta(before, "etherwarps");
                int resent = 0;
                int sent = 0;
                for (String l : LogTap.since(m)) {
                    sent += l.contains(": warp sent onto ") ? 1 : 0;
                    resent += l.contains("sending the use again") ? 1 : 0;
                }
                notes.append(String.format(Locale.ROOT, "run %d: landed %s, %d warp(s) sent, %d server warp(s), %d resent%s; ", i,
                        landed == null ? "NOT on (14,6), at " + relPos(ctx) : "on (14,6)", sent, warps, resent,
                        yielded ? ", gave way to his swap" : ""));
                if (yielded) {
                    check(sent == 0 && warps == 0, "run " + i + ": a warp went out although the reposition gave way to his swap (" + notes + ")");
                    continue;
                }
                check(sent >= 1 + backWarps && warps >= 1 + backWarps, "run " + i + ": the reposition warp never went out (" + notes + ")");
                // His own right click (USE) is a second warp of its own: only where the landing is judged does it not count.
                check(landed != null || act == dev.testkit.gametest.SameTick.Act.USE, "run " + i + ": the warp landed off (14,6): " + notes);
                check(resent == 0 || act != null, "run " + i + ": the warp was resent for want of a landing: " + notes);
            }
            c.note("beams reposition warp: " + notes);
            noteFlags(c, List.of());
        } finally {
            beamsPending = null;
            beamsRepo = null;
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            session.server().command("kill @e[type=minecraft:zombie]");
            session.hx().call("dungeon.standingEye", "fresh", false);
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        }
    }

    /**
     * SAME-TICK GRIM CASES (grimsame-1105): the twelve-warp chain at 20/s while HIS OWN action goes into every client tick
     * ({@link dev.testkit.gametest.SameTick}): SWAP scrolls between the AOTV (slot 0) and the Hyperion (slot 4) between
     * ticks, DIG is his left click on the block his crosshair is on (the floor the warp aims at).
     * Passes when the chain reaches its end, some server tick carried a route warp and his packet, and GrimAC is silent.
     */
    private static void caseChainSame(Session c, dev.testkit.gametest.SameTick.Act act) {
        caseChainSame(c, act, false);
    }

    /**
     * {@code menu} (automation-in-mod-screens-1126, killer560 2026-11-26: "make sure that everything related to automation
     * keeps working in our custom menus"): the mod's settings menu is opened as he lands on the start node and stays open
     * for the whole chain; the same checks, plus the menu must still be up at the end.
     */
    private static void caseChainSame(Session c, dev.testkit.gametest.SameTick.Act act, boolean menu) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        dev.testkit.gametest.SameTick st = null;
        try {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                    new Class<?>[]{int.class}, new Object[]{20}));
            JsonObject before = stats();
            long m = LogTap.mark();
            dev.testkit.gametest.SameTick[] holder = new dev.testkit.gametest.SameTick[1];
            // Armed once the route runs: his own hand warp onto the start node is not the route's.
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            if (menu) {
                ctx.runOnClient(mc -> ModScreenOpen.open(mc, ModScreenOpen.Which.MENU));
            }
            holder[0] = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
            st = holder[0];
            Vec3 landed = waitLanded(ctx, end[0], end[1], 400);
            String shown = ctx.computeOnClient(ModScreenOpen::shown);
            ctx.waitTicks(10);
            dev.testkit.gametest.SameTick s2 = st;
            ctx.runOnClient(mc -> s2.close());
            int acted = 0;
            for (String l : LogTap.since(m)) {
                acted += l.contains("ETHERWARP acted") ? 1 : 0;
            }
            int serverWarps = delta(before, "etherwarps");
            c.note("same-tick chain " + act + ": " + st.report() + "; route warps acted " + acted + ", server etherwarps "
                    + serverWarps);
            check(landed != null, act + ": the chain did not reach its end (at " + relPos(ctx) + ")");
            check(acted >= pts.length - 1, act + ": only " + acted + " route etherwarps acted");
            check(!menu || "ModScreen".equals(shown), act + ": the settings menu did not stay open over the chain (" + shown + ")");
            check(st.done() > 0, act + ": his action never went in (nothing tested)");
            if (act == dev.testkit.gametest.SameTick.Act.DIG) {
                // Auto Routes takes his left click while it warps (held for the next await), so no dig may reach
                // the wire mid-chain: none shares a tick with a warp.
                check(st.playerWindows() == 0, act + ": his left click reached the wire mid-route (" + st.report() + ")");
            } else {
                // The route reselects its slot at START, so his swap often never reaches the wire mid-chain; where it does
                // share a warp's tick it must go first (after the use it is PacketOrderE and the warp used his old item).
                check(st.playerWindows() > 0, act + ": no swap of his reached the wire (nothing tested: " + st.report() + ")");
                check(st.playerAfterFeature() == 0, act + ": his slot went out after a route warp in one tick ("
                        + st.report() + ")");
            }
            st = null;
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            if (menu) {
                ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            }
        }
    }

    /**
     * 62-argrim-1025-zpchain (killer560, 2026-10-25: zero ping etherwarp "for auto routes and such"): the twelve-warp chain
     * at 150 ms of latency, first as it is (the control: each warp waits for the previous landing, a round trip), then with
     * Zero Ping Etherwarp working for Auto Routes (zpewunify-1111: the old Zero Ping Chain; each warp aimed from the
     * previous one's PREDICTED landing, one a tick). Both must reach the end
     * with every server etherwarp made; with the chain every prediction must be confirmed by the server, none broken, and
     * the warps must come faster than the control's. GrimAC must say nothing.
     */
    private static void caseZeroPingChain(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        List<Sample> all = new ArrayList<>();
        StringBuilder notes = new StringBuilder();
        double controlTpw = -1;
        try {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
            for (int pass = 0; pass < 2; pass++) {
                boolean zp = pass >= 1;
                ctx.runOnClient(mc -> arChain(zp, false));
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                int chained0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained"));
                int confirmed0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed"));
                int broken0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken"));
                JsonObject before = stats();
                long m = LogTap.mark();
                startSampling(ctx);
                warpOnto(ctx, 6.5, 10.5, 6, 6);
                Vec3 landed = waitLanded(ctx, end[0], end[1], 600);
                ctx.waitTicks(20);
                List<Sample> smp = stopSampling(ctx);
                all.addAll(smp);
                ArChainMeasure.Chain chain = ArChainMeasure.chain(1);
                int acted = 0;
                int corrections = 0;
                for (String l : LogTap.since(m)) {
                    acted += l.contains("ETHERWARP acted") ? 1 : 0;
                    corrections += l.contains("[Correction] Auto Routes") ? 1 : 0;
                }
                int serverWarps = delta(before, "etherwarps");
                int chained = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained")) - chained0;
                int confirmed = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed"))
                        - confirmed0;
                int broken = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken")) - broken0;
                String label = zp ? "zero ping chain" : "control";
                println(String.format(Locale.ROOT, "%s at 150 ms: %s; server made %d etherwarp(s); %d acted; chained %d, "
                                + "confirmed %d, broken %d; %d correction line(s)", label, chain.describe(), serverWarps, acted,
                        chained, confirmed, broken, corrections));
                notes.append(String.format(Locale.ROOT, "%s %.2f ticks/warp (gaps %s); ", label, chain.ticksPerWarp(),
                        chain.gaps()));
                check(landed != null, label + ": the chain did not reach its end at " + end[0] + "," + end[1] + " (at "
                        + relPos(ctx) + ")");
                // PacketTrace hooks Connection.send, as Blink does: with Blink holding it counts a held packet when it is
                // made and again when the burst releases it, so the blinked pass is judged by the log and the server.
                check(acted == pts.length && chain.warps() == pts.length, label + ": expected " + pts.length
                        + " route etherwarps, the log says " + acted + " acted and the trace has " + chain.warps());
                check(serverWarps == pts.length + 1, label + ": the server made " + serverWarps + " etherwarps, expected "
                        + (pts.length + 1));
                check(corrections == 0, label + ": " + corrections + " correction line(s) - a landing read as a correction");
                // Since routes-chain-always-1127pm the chain no longer follows Zero Ping Etherwarp: both passes chain.
                check(chained >= pts.length - 2, label + ": only " + chained + " warp(s) were chained");
                check(confirmed == chained && broken == 0, label + ": " + confirmed + " of " + chained
                        + " predicted landings confirmed, " + broken + " broken");
                check(chain.usesBeforeLanding() > 0, label + ": no warp went out before the previous landing - "
                        + "nothing was chained on the wire");
                check(chain.ticksPerWarp() <= 1.3, String.format(Locale.ROOT, "%s: %.2f ticks per warp, expected one",
                        label, chain.ticksPerWarp()));
            }
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.harness.Latency.remove();
                arChain(false, false);
            });
        }
        c.note("zero ping chain: " + notes);
        noteFlags(c, all);
    }

    /** One saved hop of a hand-written path, (fx,fz) -> (tx,tz) on the arena floor, in RouteStore's hop format. */
    private static String hop(int fx, int fz, int tx, int tz, boolean first) {
        return String.format(Locale.US, "%.6f %.6f %.6f %.6f %.6f %d %d %d %.6f %.6f %.6f", fx + 0.5, F + (first ? 0 : 0.05),
                fz + 0.5, relYawTo(fx, fz, tx, tz), pitchTo(fx, fz, tx, tz), tx, F - 1, tz, tx + 0.5, F + 0.05, tz + 0.5);
    }

    /** A PATH node at {@code pts[from]} whose saved hops fly the chain's points up to {@code to} (a point, or END). */
    private static JsonObject pathSource(int[][] pts, int from, int[] to, int count, boolean start) {
        JsonObject o = node("PATH", pts[from][0], pts[from][1], 0f, 0f);
        o.addProperty("planFrom", String.format(Locale.US, "%.6f %.6f %.6f", pts[from][0] + 0.5, (double) F, pts[from][1] + 0.5));
        o.addProperty("planTo", String.format(Locale.US, "%.6f %.6f %.6f", to[0] + 0.5, (double) F, to[1] + 0.5));
        o.addProperty("planBreakers", 0);
        JsonArray hops = new JsonArray();
        for (int i = 0; i < count; i++) {
            int[] a = pts[from + i];
            int[] b = i + 1 < count ? pts[from + i + 1] : to;
            hops.add(hop(a[0], a[1], b[0], b[1], i == 0));
        }
        o.add("hops", hops);
        if (start) {
            o.addProperty("start", true);
        }
        return o;
    }

    /**
     * 62-argrim-1202-lateanswer-{before,samefirst,sameafter,after} (evestalls-1202): a one-hop path whose teleport answer
     * the test holds back (dev.testkit.harness.AnswerGate; the server made the warp). Run 1 never lets it in until the
     * mod's resend has gone out and measures the tick D of that resend after the first use. Run 2 lets the answer in
     * at D-2 ("before": one tick before the resend's tick), at the start of tick D ("samefirst": before the resend's
     * use), on the resend's own use ("sameafter": the answer is processed right after it, one tick) or at D+1 ("after").
     * Asserted: the server made exactly the one warp, he ends on the hop's block, no GrimAC flag; where the answer came
     * first the mod sent no second use; where the resend and the answer share the tick both are on the wire in it
     * (WireCapture: use_item, then the teleport accept within 30 ms).
     */
    private static void caseLateAnswer(Session c, String when) {
        ClientGameTestContext ctx = c.ctx();
        int[][] pts = ArChainMeasure.CHAIN;
        int[] to = pts[1];
        try {
            lateRun(c, ctx, pts, to, "calibrate", -1, -1); // the first landing shortens the later resends (recent landings)
            int d = lateRun(c, ctx, pts, to, "calibrate", -1, -1);
            c.scenario().clearFlags();
            c.note(when + ": calibration measured the resend " + d + " tick(s) after the first use");
            check(d >= 2, when + ": premise: the mod never resent the held-back hop (resend after " + d + " tick(s))");
            switch (when) {
                case "before" -> lateRun(c, ctx, pts, to, when, d - 2, -1);
                case "samefirst" -> lateRun(c, ctx, pts, to, when, d - 1, -1);
                case "sameafter" -> lateRun(c, ctx, pts, to, when, -1, 2);
                default -> lateRun(c, ctx, pts, to, when, d, -1);
            }
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.harness.AnswerGate.remove();
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                McCompat.setScreen(mc, null);
                dev.testkit.harness.WireCapture.stop();
                mc.player.getInventory().setSelectedSlot(3);
            });
            ensureInRoom(ctx);
            ctx.waitTicks(5);
        }
    }

    /**
     * One run. {@code releaseAfterTick} >= 0: the answer is let in after that many ticks past the first use (it lands
     * in the tick after); {@code releaseOnUse} > 0: when that use goes out. Both -1 (calibrate): held until the resend
     * went out, then let in. @return the ticks from the first use to the second.
     */
    private static int lateRun(Session c, ClientGameTestContext ctx, int[][] pts, int[] to, String tag,
                               int releaseAfterTick, int releaseOnUse) {
        resetRoutes(ctx);
        arena(ctx, false);
        List<JsonObject> n = new ArrayList<>();
        n.add(pathSource(pts, 0, to, 1, true));
        n.add(node("PATH", to[0], to[1], 0f, 0f));
        writeRoute(ctx, n);
        ctx.runOnClient(mc -> arChain(false, false));
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
        JsonObject before = stats();
        long m = LogTap.mark();
        boolean calibrate = "calibrate".equals(tag);
        startSampling(ctx);
        // The route fires in the tick his hand warp lands, so the gate and the wire go up before the hand's use: the hand's own
        // answer passes, everything after it (the route's hop) is held and counted.
        warpOnto(ctx, 6.5, 10.5, 6, 6, () -> {
            dev.testkit.harness.WireCapture.start();
            dev.testkit.harness.AnswerGate.install(1);
            if (releaseOnUse > 0) {
                dev.testkit.harness.AnswerGate.releaseOnUse(releaseOnUse);
            }
            if (releaseAfterTick >= 0) {
                dev.testkit.harness.AnswerGate.releaseAfterFirstUse(releaseAfterTick);
            }
        });
        int released = -1;
        int secondAt = -1;
        for (int t = 0; t < 120 && (secondAt < 0 || t < secondAt + 12); t++) {
            ctx.waitTicks(1);
            if (secondAt < 0 && ctx.computeOnClient(mc -> dev.testkit.harness.AnswerGate.useTick(1)) >= 0) {
                secondAt = t;
                if (calibrate) {
                    released = t;
                    ctx.runOnClient(mc -> dev.testkit.harness.AnswerGate.release());
                }
            }
        }
        int first = ctx.computeOnClient(mc -> dev.testkit.harness.AnswerGate.useTick(0));
        int second = ctx.computeOnClient(mc -> dev.testkit.harness.AnswerGate.useTick(1));
        ctx.runOnClient(mc -> dev.testkit.harness.AnswerGate.release());
        Vec3 landed = waitLanded(ctx, to[0], to[1], 60);
        ctx.waitTicks(15);
        List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
            List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
            dev.testkit.harness.WireCapture.stop();
            return l;
        });
        List<Sample> smp = stopSampling(ctx);
        long gateAt = dev.testkit.harness.AnswerGate.passedNanos();
        List<dev.testkit.harness.WireCapture.Sent> routeUses = wire.stream()
                .filter(x -> x.type().equals("minecraft:use_item") && x.nanos() >= gateAt).toList();
        int uses = routeUses.size();
        int serverWarps = delta(before, "etherwarps") - 1;
        long useNs = routeUses.stream().skip(1).mapToLong(dev.testkit.harness.WireCapture.Sent::nanos).findFirst().orElse(0L);
        long acceptMs = wire.stream().filter(x -> x.type().equals("minecraft:accept_teleportation") && x.nanos() >= useNs)
                .mapToLong(x -> (x.nanos() - useNs) / 1_000_000L).findFirst().orElse(-1L);
        String line = String.format(Locale.ROOT, "late answer %s: first use tick %d, resend tick %d, released %d; %d use(s) on the "
                + "wire, accept %d ms after the 2nd use; server made %d etherwarp(s); landed %s at %s", tag, first, second,
                released, uses, acceptMs, serverWarps, landed != null, relPos(ctx));
        println(line);
        c.note(line);
        if (calibrate) {
            check(first >= 0 && second > first, tag + ": the mod never resent the held-back hop (uses at " + first + ", "
                    + second + ")");
            return second - first;
        }
        check(first >= 0, tag + ": the route never warped");
        if (tag.equals("before") || tag.equals("samefirst")) {
            check(landed != null, tag + ": he did not end on the hop's block (at " + relPos(ctx) + ")");
            check(serverWarps == 1, tag + ": the route made " + serverWarps + " etherwarps, expected exactly 1 (a double warp)");
            check(uses == 1, tag + ": the mod resent a warp although its answer had come in (" + uses + " uses)");
        } else {
            // The resend is out before the answer is known: the server warps from where it has him (that race is the server's),
            // so only the resend itself and a clean anticheat are asked.
            check(uses >= 2, tag + ": the mod never resent the held-back hop (" + uses + " uses on the wire)");
        }
        if (tag.equals("sameafter")) {
            check(acceptMs >= 0 && acceptMs <= 30, tag + ": the teleport accept did not follow the resend in its tick ("
                    + acceptMs + " ms)");
        }
        noteFlags(c, smp);
        check(c.scenario().flags().isEmpty(), tag + ": GrimAC flagged: " + c.scenario().flags());
        return second - first;
    }

    /**
     * 62-argrim-1127-chainalways-* (mod routes-chain-always-1127pm; killer560 2026-11-27: "the etherwarp shoudnt rely on
     * zero ping it should always be 1 tick"). Zero Ping Etherwarp is OFF and so is its Auto Routes switch. The twelve warps
     * round the arena under {@code ms} of added latency, as twelve etherwarp nodes or ({@code path}) as two PATH pairs of
     * six saved hops each, the second pair starting on the first's arrival (a second flight on the first's landing tick).
     * Every warp but a chain's last must go ONE tick after the one before it, before that one's landing came back
     * (PacketTrace ticks and WireCapture times); every prediction is confirmed by the server, none broken, no correction
     * line, the server made every etherwarp, and GrimAC says nothing. On a jar before the change every gap is a round trip.
     * <p>{@code act}: his own action in the chain's ticks (SameTick; TP = one server teleport to where he stands mid-chain,
     * with every landing's own accept counted). {@code twist}: "spike" freezes the connection both ways for 400 ms after the
     * third warp; "correction" has the server teleport him back to the second point mid-chain: it must be reported (chat
     * line, alarm), the route must not stop, and it must still reach the end.
     */
    private static void caseChainAlways(Session c, boolean path, int ms, dev.testkit.gametest.SameTick.Act act, String twist) {
        caseChainAlways(c, path, ms, act, twist, false);
    }

    /**
     * {@code click} (62-argrim-1202-unpaired-*, mod arwarp20-1202): the start node awaits a secret, and the lever two blocks
     * west (no window to close mid-chain) is clicked with the AOTV in hand, so a block click is unpaired for the whole chain. It must still chain; only
     * a hop whose heard look meets the arena wall within reach (the corners) is held, one tick for the turn.
     */
    private static void caseChainAlways(Session c, boolean path, int ms, dev.testkit.gametest.SameTick.Act act, String twist,
            boolean click) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        if (path) {
            n.add(pathSource(pts, 0, pts[6], 6, true));
            n.add(node("PATH", pts[6][0], pts[6][1], 0f, 0f));
            n.add(pathSource(pts, 6, end, 6, false));
            n.add(node("PATH", end[0], end[1], 0f, 0f));
        } else {
            for (int i = 0; i < pts.length; i++) {
                int[] to = i + 1 < pts.length ? pts[i + 1] : end;
                n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
            }
        }
        if (click) {
            n.get(0).addProperty("awaitEnabled", true);
            n.get(0).addProperty("await", "SECRET");
            n.get(0).addProperty("amount", 1);
            setBlocks(ctx, Map.of(new int[]{4, F, 6}, "minecraft:lever[face=floor,facing=east,powered=false]"));
        }
        writeRoute(ctx, n);
        String tag = (click ? "unpaired " : "") + (path ? "path" : "nodes") + " " + ms + " ms" + (act == null ? "" : " same-" + act)
                + (twist == null ? "" : " " + twist);
        boolean plain = act == null && twist == null;
        boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
        dev.testkit.gametest.SameTick st = null;
        long[] heldBefore = {0};
        boolean invWalkWas = ctx.computeOnClient(mc -> (Boolean) dev.testkit.gametest.mod.Mod.get(
                "invwalk.InventoryWalkConfig", "isEnabled"));
        List<Sample> all = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                arChain(false, false);   // the premise: Zero Ping Etherwarp off, not working for Auto Routes
                dev.testkit.harness.Latency.install(ms);
            });
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"}));
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // In his crosshair from the start node (he looks -z, 16 degrees down) until the first landing moves him.
                Vec3 p = relFeet(ctx, pts[0][0] + 0.5, pts[0][1] - 2.0);
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {NoGravity:1b,"
                        + "Invulnerable:1b,Tags:[\"chainalwaysst\"]}", p.x, p.y, p.z));
            }
            int chained0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained"));
            int confirmed0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed"));
            int broken0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken"));
            int reports0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports"));
            int alarms0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"));
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            if (click) {
                ctx.waitTicks(12);   // landed and standing: a sneaking click would not open the chest
                // His action must meet the route's warps, so it is armed below; the route waits on this click.
                check(LogTap.since(m).stream().noneMatch(l -> l.contains("(path warp ")), tag + ": the path flew before the lever click");
            }
            // Armed once the route runs: his own hand warp onto the start node is not the route's.
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            if (act != null && !click) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                        act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3
                                : act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK ? 5 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                if (act == dev.testkit.gametest.SameTick.Act.USE) {
                    st.allow(4);   // his use with the AOTV in hand is his own warp: a few among the chain's
                }
            }
            if (click) {
                if (act != null) {
                    // Armed ahead of the click but only let in once the chain flies with that click unpaired: before that his own
                    // use would pair it. USE and OPEN_CLICK go right behind a hop's use, in its server tick (Inventory Walk would
                    // hold the click for a still tick, so it is off for this one). ATTACK is his key: every third tick.
                    boolean attack = act == dev.testkit.gametest.SameTick.Act.ATTACK;
                    boolean behind = act == dev.testkit.gametest.SameTick.Act.USE
                            || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK;
                    heldBefore[0] = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                            "com.killer560.hub.invwalk.InventoryWalkFeature", "clicksHeld")).longValue());
                    st = ctx.computeOnClient(mc -> {
                        if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                            dev.testkit.gametest.mod.Mod.set("invwalk.InventoryWalkConfig", "setEnabled", false);
                        }
                        dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, attack ? 3 : 1,
                                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4);
                        if (attack) {
                            t.digAnywhereWhen(() -> true);
                        }
                        t.armedBy(() -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "unpaired"));
                        if (behind) {
                            t.behindFeature().allow(4);
                        }
                        return t;
                    });
                }
                rightClick(ctx, 4, F, 6, Direction.UP);
                check(LogTap.since(m).stream().anyMatch(l -> l.contains("| unpaired block click at"))
                                || ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "unpaired")),
                        tag + ": no block click was unpaired - nothing tested");
            }
            String third = path ? "(path warp " : "ETHERWARP acted";
            long tpNanos = 0L;
            if (tp || twist != null) {
                check(waitFor(ctx, 200, () -> LogTap.since(m).stream().filter(l -> l.contains(third)).count() >= 3),
                        tag + ": premise: the route never sent its third warp");
                if ("stall".equals(twist)) {
                    // The 2 s freeze hands the server 40 queued client ticks at once: that burst draws TimerLimit whatever the mod
                    // does (a real stall delivers the same burst). Only a TimerLimit or GroundSpoof stamped within 2 s of the release is accepted.
                    Scenario.acceptedFlag = l -> (l.contains("TimerLimit") || l.contains("GroundSpoof")) && stampNearSpikeRelease(l);
                    ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(2000L));
                    ctx.waitTicks(46);
                    Vec3 to = relFeet(ctx, pts[1][0] + 0.5, pts[1][1] + 0.5);
                    tpNanos = System.nanoTime();
                    session.hx().call("dungeon.tp", "x", to.x, "y", to.y, "z", to.z, "yaw", lookYaw, "pitch", lookPitch);
                } else if ("spike".equals(twist)) {
                    ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(400L));
                } else {
                    // TP: where the client has him (the server is warps ahead); correction: back on the second point.
                    Vec3 to = tp ? ctx.computeOnClient(mc -> mc.player.position()) : relFeet(ctx, pts[1][0] + 0.5, pts[1][1] + 0.5);
                    session.hx().call("dungeon.tp", "x", to.x, "y", to.y, "z", to.z, "yaw", lookYaw, "pitch", lookPitch);
                }
            }
            boolean ownWarps = act == dev.testkit.gametest.SameTick.Act.USE;
            Vec3 landed = waitLanded(ctx, end[0], end[1], 600);
            ctx.waitTicks(20);
            dev.testkit.gametest.SameTick s2 = st;
            st = null;
            if (s2 != null) {
                ctx.runOnClient(mc -> s2.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            List<Sample> smp = stopSampling(ctx);
            all.addAll(smp);
            ArChainMeasure.Chain chain = ArChainMeasure.chain(1);
            long[] useAt = dev.testkit.harness.WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:use_item"))
                    .mapToLong(dev.testkit.harness.WireCapture.Sent::nanos).toArray();
            int wireFast = 0;
            for (int i = 1; i < useAt.length; i++) {
                wireFast += (useAt[i] - useAt[i - 1]) / 1_000_000L <= 75 ? 1 : 0;
            }
            int acted = 0;
            int corrections = 0;
            boolean stopLine = false;
            int unpairedHops = 0;
            for (String l : LogTap.since(m)) {
                // The "secret gap" summary after an await names every warp again: it is not a warp.
                acted += l.contains(third) && !l.contains("secret gap:") ? 1 : 0;
                unpairedHops += l.contains("[RightClick] use seq") && l.contains("| unpaired block click at") ? 1 : 0;
                corrections += l.contains("[Correction] Auto Routes") ? 1 : 0;
                stopLine |= l.contains("[AutoRoutes] Stopped: ") && !l.contains("[AutoRoutes] Stopped: null");
            }
            int oneTick = (int) chain.gaps().stream().filter(g -> g == 1).count();
            int serverWarps = delta(before, "etherwarps");
            int chained = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained")) - chained0;
            int confirmed = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed")) - confirmed0;
            int broken = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken")) - broken0;
            int reports = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports")) - reports0;
            int alarms = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed")) - alarms0;
            String line = String.format(Locale.ROOT, "chain always %s: %s; %d of %d gap(s) one tick; wire: %d use(s), %d within "
                            + "75 ms of the one before; server made %d etherwarp(s); %d acted; chained %d, confirmed %d, broken %d; "
                            + "%d correction line(s), %d report(s), %d alarm(s); stop line %s; landed %s%s", tag, chain.describe(),
                    oneTick, chain.gaps().size(), useAt.length, wireFast, serverWarps, acted, chained, confirmed, broken,
                    corrections, reports, alarms, stopLine, landed != null, s2 == null ? "" : "; same-tick " + s2.report());
            println(line);
            c.note(line);
            // A pair's last hop and the chain's last node wait for their landing: 10 chainable gaps of 11 as a path, 11 as nodes.
            int chainable = path ? pts.length - 2 : pts.length - 1;
            if (click) {
                // Two of the corners chain too, a tick later each: the wall is in the heard look there, so the body turns first.
                chainable -= 2;
            }
            check(chained > 0 && chain.usesBeforeLanding() > 0, tag + ": no warp went out before the previous landing - "
                    + "nothing was chained (chained " + chained + ", gaps " + chain.gaps() + ")");
            check(!click || unpairedHops >= 3, tag + ": only " + unpairedHops + " use(s) went out with a block click unpaired");
            check(!stopLine, tag + ": the route logged a stop");
            check(ownWarps || landed != null, tag + ": the chain did not reach its end at " + end[0] + "," + end[1] + " (at "
                    + relPos(ctx) + ")");
            if (plain) {
                check(acted == pts.length && chain.warps() == pts.length, tag + ": expected " + pts.length
                        + " route etherwarps, the log says " + acted + " acted and the trace has " + chain.warps());
                check(serverWarps == pts.length + 1, tag + ": the server made " + serverWarps + " etherwarps, expected "
                        + (pts.length + 1));
                check(oneTick >= chainable - 1, tag + ": only " + oneTick + " of " + chainable + " chainable gaps were one "
                        + "tick (gaps " + chain.gaps() + ")");
                check(wireFast >= chainable - 1, tag + ": only " + wireFast + " use(s) left within 75 ms of the one before");
                check(chained >= chainable - 1 && confirmed == chained && broken == 0, tag + ": chained " + chained
                        + ", confirmed " + confirmed + ", broken " + broken);
                check(corrections == 0 && reports == 0, tag + ": " + corrections + " correction line(s) - a landing read "
                        + "as a correction");
            }
            if ("spike".equals(twist)) {
                check(dev.testkit.harness.LagSpike.held() >= 0 && dev.testkit.harness.LagSpike.releasedAt() > 0,
                        tag + ": the lag spike never ran");
                check(serverWarps >= pts.length + 1, tag + ": the server made " + serverWarps + " etherwarps");
            }
            if ("stall".equals(twist)) {
                final long tpAt = tpNanos;
                long next = java.util.Arrays.stream(useAt).filter(u -> u > tpAt).findFirst().orElse(0L);
                long ms1 = next == 0L ? -1L : (next - tpAt) / 1_000_000L;
                println(tag + ": first warp use " + ms1 + " ms after the server put him back");
                check(ms1 >= 0 && ms1 <= 1500, tag + ": the first warp after the broken chain went " + ms1 + " ms after the "
                        + "server put him back (the stall was waited out twice)");
            }
            if ("correction".equals(twist) || "stall".equals(twist)) {
                check(broken >= 1 && reports >= 1 && corrections >= 1 && alarms >= 1, tag + ": the server's teleport mid-chain "
                        + "was not reported (broken " + broken + ", reports " + reports + ", lines " + corrections + ", alarms "
                        + alarms + ")");
                check(logHasAll(m, "[CHAT]", "Server correction:"), tag + ": no chat line for the correction");
            }
            if (s2 != null) {
                // His left click is the route's while it warps (held for the next await): an attack never reaches the wire.
                check(s2.done() > 0 && s2.featureWindows() > 0 && (act == dev.testkit.gametest.SameTick.Act.ATTACK
                        || s2.playerWindows() > 0), tag + ": his action or the route's warps never reached the wire - "
                        + "nothing tested (" + s2.report() + ")");
                if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                    check(s2.playerAfterFeature() == 0, tag + ": his slot went out after a route warp in one tick ("
                            + s2.report() + ")");
                } else if (click && act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // His key presses fall in the chain's ticks (three or more); none of them reaches the wire in a warp's tick.
                    check(s2.done() >= 3 && s2.both() == 0, tag + ": want 3 or more presses of his and none on the wire in a "
                            + "warp's tick (" + s2.report() + ")");
                } else if (click && act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    // His menu click is HELD while the route's etherwarp sneak is at the server (InventoryWalkFeature.holdsMenuPackets,
                    // Inventory Walk on or off: GrimAC MultiActionsC/D, arsneak-1116), so it can never share a server tick with a warp
                    // (arwarp20-1202 wire: "pong pong pong container_click container_close player_input", no warp packet beside it;
                    // the stack was InventoryWalkFeature.flushClicks). The no-hold shared-tick demand is the chain row without an
                    // unpaired click, 62-argrim-1127-chainalways-path-same-openclick. Here: his click was injected in 3 or more
                    // ticks in which the route had sent its warp, the mod held every one, and all reached the wire.
                    long held = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                            "com.killer560.hub.invwalk.InventoryWalkFeature", "clicksHeld")).longValue()) - heldBefore[0];
                    check(s2.done() >= 3 && held >= s2.done() && s2.playerWindows() >= 1 && s2.both() == 0, tag + ": want 3 or more clicks injected "
                            + "right behind a warp, each held by the mod and sent in a tick of its own (held " + held + ", " + s2.report() + ")");
                } else if (act != dev.testkit.gametest.SameTick.Act.ATTACK
                        && (click || act != dev.testkit.gametest.SameTick.Act.OPEN_CLICK)) {
                    // Without a click: an opened inventory lets go of sneak, so no etherwarp can share that tick: the route sneaks again
                    // and warps in the ticks between his clicks (its landing still chained), and must reach the end.
                    check(s2.both() > 0, tag + ": no server tick carried both a chain warp and his " + act + " ("
                            + s2.report() + ")");
                }
            }
            noteFlags(c, all);
            check(c.scenario().flags().isEmpty(), tag + ": GrimAC flagged: " + c.scenario().flags());
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                McCompat.setScreen(mc, null);
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
                mc.player.getInventory().setSelectedSlot(3);
                if (click && act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    dev.testkit.gametest.mod.Mod.set("invwalk.InventoryWalkConfig", "setEnabled", invWalkWas);
                }
            });
            c.server().command("kill @e[tag=chainalwaysst]");
            ensureInRoom(ctx);
            ctx.waitTicks(5);
        }
    }

    /**
     * 62-argrim-1025-chargechain (killer560, 2026-10-25: "multiple etherwarps in a tick for 0tick routes"): Blink Charge
     * banks 20 ticks (Charge Ticks) while he stands on the start node with a menu open (nothing arms under a screen - his terminal); the
     * menu closes, the route fires its first warp and Charged Chain spends the bank on the rest, so the chain's warps all
     * leave within a tick or two. Every server etherwarp made, every prediction confirmed, none broken, GrimAC silent.
     */
    /** 62-argrim-1201-*path: {@link #caseChargedChain} with the twelve warps as two PATH pairs of six saved hops. */
    private static boolean chainPath;
    /** 62-argrim-1201-nbunpaired: a lever clicked with the etherwarp item before the chain (Secret Aura's click). */
    private static boolean unpairedClick;
    /** 62-argrim-1203-nbawaitmet: every node after the first carries a secret await the run already met. */
    private static boolean awaitMet;
    /** mwgaps-1204: pathJoin = two PATH pairs, the second starting on the first's end tile; ewIntoPath = six etherwarp nodes, then a
     *  PATH pair; with awaitMet the PATH start carries a secret await the run already met. The chain must not stop between them. */
    private static boolean pathJoin;
    private static boolean ewIntoPath;
    /** 62-argrim-1204-nbcap / -blinkcap: the ring of etherwarp nodes walked twice (24 warps), to meet the per-mode cap. */
    private static boolean loop2;

    /** mwsplit-1203: with the click made, the look he leaves it with is straight down (Secret Aura's own look after a click):
     *  from every landing of the chain the server's last-heard look meets the floor, while no warp's own look meets a block. */
    private static boolean unpairedDown;

    /** A lever clicked with the etherwarp item in hand (Secret Aura's click): a block click the server may pair a use with. */
    private static void unpairLeverClick(ClientGameTestContext ctx) {
        // Every ray of the chain from its landings meets nothing within 4.5, so nothing can pair it.
        Map<int[], String> lever = new LinkedHashMap<>();
        lever.put(new int[]{6, F, 4}, "minecraft:lever[face=floor]");
        setBlocks(ctx, lever);
        // Looked at first, and clicked where the look's own ray meets it: a click the look does not strike is a
        // RotationPlace of this test's making, not the chain's.
        float[] was = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        ctx.runOnClient(mc -> {
            BlockPos lp = real(ModUnderTest.staticCall(FRAME, "current"), 6, F, 4);
            mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                    new Vec3(lp.getX() + 0.5, lp.getY() + 0.1, lp.getZ() + 0.5));
        });
        ctx.waitTicks(3);
        String clicked = ctx.computeOnClient(mc -> {
            BlockPos lp = real(ModUnderTest.staticCall(FRAME, "current"), 6, F, 4);
            if (!(mc.player.pick(4.5, 1f, false) instanceof BlockHitResult hit) || !hit.getBlockPos().equals(lp)) {
                return "the look does not meet the lever at " + lp.toShortString();
            }
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            return "";
        });
        check(clicked.isEmpty(), clicked);
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> {
            mc.player.setYRot(was[0]);
            mc.player.setXRot(unpairedDown ? 90f : was[1]);
        });
        ctx.waitTicks(2);
        check(Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                "com.killer560.hub.util.RightClick", "unpaired"))), "the lever click left no unpaired block click");
    }

    /** 62-argrim-1203-*: {@link #noBlinkMw} with a lever click left unpaired and the look straight down. */
    private static void unpairedDownRun(Session c, Runnable body) {
        noBlinkMw(c, () -> {
            unpairedClick = true;
            unpairedDown = true;
            try {
                body.run();
            } finally {
                unpairedClick = false;
                unpairedDown = false;
            }
        });
    }

    /** 62-argrim-1203-nbpath-whole: a PATH pair's first hop must leave in the same wire tick as the rest. */
    private static boolean pathWhole;
    /** 62-argrim-1203-nbpath-whole-same-*: his action put into every tick of the chain (null: none). */
    private static dev.testkit.gametest.SameTick.Act chainAct;
    /** 1204-autocatch-tickstart-*: caseAutoCatch counts the pongs sent between his action and his next move. */
    private static boolean pongProof;

    /** Pongs sent after one of his action packets and before the next movement packet / tick end (GrimAC Post's shape). */
    private static int pongAfterAct(List<dev.testkit.harness.WireCapture.Sent> sent) {
        int n = 0;
        boolean acted = false;
        for (dev.testkit.harness.WireCapture.Sent p : sent) {
            String k = p.className();
            if (k.contains("MovePlayer") || k.contains("ClientTickEnd")) {
                acted = false;
            } else if (k.contains("ContainerClick") || k.contains("UseItem") || k.contains("SetCarriedItem")
                    || k.contains("AttackPacket") || k.contains("PlayerAction") || k.contains("Interact")) {
                acted = true;
            } else if (acted && k.contains("ServerboundPongPacket")) {
                n++;
            }
        }
        return n;
    }

    private static void loopRun(Session c) {
        loop2 = true;
        try {
            caseChargedChain(c, false);
        } finally {
            loop2 = false;
        }
    }

    /** 62-argrim-1204-capcfg: the cap by mode (saved value kept, acts clamped) and the chain's limit. */
    private static void caseCapCfg(Session c) {
        int[] r = c.ctx().computeOnClient(mc -> {
            Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
            boolean nb = (Boolean) dev.testkit.gametest.mod.Mod.call(z, "isNoBlink");
            int saved = (Integer) dev.testkit.gametest.mod.Mod.call(z, "getWarpsPerTick");
            try {
                ModUnderTest.set(z, "setWarpsPerTick", 20);
                ModUnderTest.set(z, "setNoBlink", true);
                int a = (Integer) dev.testkit.gametest.mod.Mod.call(z, "warpCap");
                int b = (Integer) dev.testkit.gametest.mod.Mod.call(z, "getWarpsPerTick");
                int d = (Integer) dev.testkit.gametest.mod.Mod.call(z, "cappedWarpsPerTick");
                ModUnderTest.set(z, "setNoBlink", false);
                return new int[]{a, b, d, (Integer) dev.testkit.gametest.mod.Mod.call(z, "warpCap"),
                        (Integer) dev.testkit.gametest.mod.Mod.call(z, "cappedWarpsPerTick")};
            } finally {
                ModUnderTest.set(z, "setNoBlink", nb);
                ModUnderTest.set(z, "setWarpsPerTick", saved);
            }
        });
        c.note("cap by mode: No Blink cap " + r[0] + ", saved " + r[1] + ", acts as " + r[2] + "; Blink cap " + r[3] + ", acts as " + r[4]);
        check(r[0] == 10 && r[2] == 10, "No Blink: cap " + r[0] + ", a saved 20 acts as " + r[2] + " (want 10)");
        check(r[1] == 20, "the saved 20 was not kept: " + r[1]);
        check(r[3] == 20 && r[4] == 20, "Blink: cap " + r[3] + ", a saved 20 acts as " + r[4] + " (want 20)");
    }

    private static void withAwait(JsonObject o) {
        o.addProperty("awaitEnabled", true);
        o.addProperty("await", "SECRET");
        o.addProperty("amount", 1);
    }

    /** mwgaps-1204: {@code ew}: etherwarp nodes into a PATH pair, else two PATH pairs; {@code met}: a met secret await on the PATH start. */
    private static void joinRun(Session c, boolean ew, boolean met, boolean split, dev.testkit.gametest.SameTick.Act act) {
        ewIntoPath = ew;
        pathJoin = !ew;
        awaitMet = met;
        chainAct = act;
        try {
            if (ew) {
                caseChargedChain(c, split);
            } else {
                caseChargedPath(c, split);
            }
        } finally {
            ewIntoPath = false;
            pathJoin = false;
            awaitMet = false;
            chainAct = null;
        }
    }

    private static void caseChargedPath(Session c, boolean split) {
        chainPath = true;
        try {
            caseChargedChain(c, split);
        } finally {
            chainPath = false;
        }
    }

    private static void caseChargedChain(Session c, boolean split) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        int total = loop2 ? 2 * pts.length : pts.length; // 62-argrim-1204-*cap: the ring twice, 24 warps
        List<JsonObject> n = new ArrayList<>();
        if (ewIntoPath) {
            for (int i = 0; i < 6; i++) {
                n.add(ew(pts[i][0], pts[i][1], pts[i + 1][0], pts[i + 1][1], i == 0));
            }
            n.add(pathSource(pts, 6, end, 6, false));
            n.add(node("PATH", end[0], end[1], 0f, 0f));
            if (awaitMet) {
                withAwait(n.get(6));
            }
        } else if (chainPath) {
            n.add(pathSource(pts, 0, pts[6], 6, true));
            n.add(node("PATH", pts[6][0], pts[6][1], 0f, 0f));
            n.add(pathSource(pts, 6, end, 6, false));
            n.add(node("PATH", end[0], end[1], 0f, 0f));
            if (awaitMet) {
                withAwait(n.get(2));
            }
        } else {
            for (int i = 0; i < total; i++) {
                int[] from = pts[i % pts.length];
                int[] to = i + 1 < total ? pts[(i + 1) % pts.length] : end;
                n.add(ew(from[0], from[1], to[0], to[1], i == 0));
                if (awaitMet && i >= 1) { // mwsplit2-1203: a secret await the run already met
                    n.get(n.size() - 1).addProperty("awaitEnabled", true);
                    n.get(n.size() - 1).addProperty("await", "SECRET");
                    n.get(n.size() - 1).addProperty("amount", 1);
                }
            }
        }
        // Off every node first: a case before this one can leave him on the start, and the route then fires the moment it
        // is written, its test stop latches node #1 and the chain never starts (62-argrim-1129-noblink-route, 12-01).
        tpRel(ctx, 15.5, 15.5, 0f, 0f);
        ctx.waitTicks(3);
        writeRoute(ctx, n);
        List<Sample> all = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                arChain(true, true);
                tickSplit(split);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", !cardOff);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeMode",
                        dev.testkit.gametest.mod.Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
            });
            // Hypixel-like latency: without it every landing is back before the next tick and there is no chain to fire.
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
            // A menu open (his terminal), then onto the start node: nothing arms under a screen.
            ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(3);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(10);
            if (unpairedClick) {
                unpairLeverClick(ctx);
            }
            // Charge on, through the test hook the Blink tick reads (Tick Split too: it spends only the bank), or Auto Charge.
            if (!noBlinkMw) {
                chargeOn(ctx);
            }
            ctx.waitTicks(35);
            int bank = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge", "banked")).intValue());
            int chained0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained"));
            int confirmed0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed"));
            int broken0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken"));
            JsonObject before = stats();
            if (awaitMet && (chainPath || ewIntoPath)) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "met",
                        new Class<?>[]{String.class, java.util.Collection.class}, new Object[]{
                                String.format(Locale.US, "%s|PATH|%.1f,%.1f,%.1f", room, pts[6][0] + 0.5, (double) F,
                                        pts[6][1] + 0.5), List.of()}));
            } else if (awaitMet) {
                ctx.runOnClient(mc -> {
                    for (int i = 1; i < pts.length; i++) {
                        ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "met",
                                new Class<?>[]{String.class, java.util.Collection.class}, new Object[]{
                                        String.format(Locale.US, "%s|ETHERWARP|%.1f,%.1f,%.1f", room, pts[i][0] + 0.5, (double) F,
                                                pts[i][1] + 0.5), List.of()});
                    }
                });
            }
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            dev.testkit.gametest.SameTick.Act act = chainAct;
            boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
            if (hits) {
                // Something for his left click to hit, kept around him through the chain (as 62-argrim-1128-same-noway-attack does).
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,Tags:[\"chainhit\"]}");
                ctx.waitTicks(2);
            }
            dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, hits ? 3 : 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
            if (act == dev.testkit.gametest.SameTick.Act.USE) {
                st.allow(4); // his use with the AOTV in hand is his own Instant Transmission
            }
            ctx.runOnClient(mc -> {
                dev.testkit.compat.McCompat.setScreen(mc, null);
                if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                    // His scroll the moment the menu closes: the whole chain fires on the next tick, before SameTick's first END swap.
                    var inv = mc.player.getInventory();
                    inv.setSelectedSlot(inv.getSelectedSlot() == 0 ? 4 : 0);
                }
            });
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                c.server().command("execute as " + mcName(ctx) + " at @s run tp @s ~ ~ ~");
            }
            Vec3 landed = null;
            if (hits) {
                for (int i = 0; i < 600 && landed == null; i++) {
                    c.server().command("execute as @e[tag=chainhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                    landed = waitLanded(ctx, end[0], end[1], 1);
                }
            } else {
                landed = waitLanded(ctx, end[0], end[1], 600);
            }
            boolean own = act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.TP;
            ctx.waitTicks(20);
            if (st != null) {
                ctx.runOnClient(mc -> st.close());
            }
            all.addAll(stopSampling(ctx));
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            int acted = 0;
            int corrections = 0;
            int bestBurst = 0;
            java.util.regex.Pattern bp = java.util.regex.Pattern.compile("Charged Chain: (\\d+) warp\\(s\\) fired in one tick");
            for (String l : LogTap.since(m)) {
                acted += l.contains(chainPath ? "(path warp " : "ETHERWARP acted") ? 1 : 0;
                corrections += l.contains("[Correction] Auto Routes") ? 1 : 0;
                java.util.regex.Matcher bm = bp.matcher(l);
                if (bm.find()) {
                    bestBurst = Math.max(bestBurst, Integer.parseInt(bm.group(1)));
                }
            }
            int serverWarps = delta(before, "etherwarps");
            int chained = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingChained")) - chained0;
            int confirmed = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingConfirmed")) - confirmed0;
            int broken = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken")) - broken0;
            List<String> wireProblems = new ArrayList<>();
            String wire = split ? ZpewMultiTickTests.splitWire(dev.testkit.harness.WireCapture.snapshot(), pts.length,
                    pts.length, wireProblems, "route chain split") : "";
            int wireBurst = 0;
            int inTick = 0;
            for (dev.testkit.harness.WireCapture.Sent x : dev.testkit.harness.WireCapture.snapshot()) {
                if (x.type().equals("minecraft:use_item")) {
                    wireBurst = Math.max(wireBurst, ++inTick);
                } else if (x.type().equals("minecraft:client_tick_end")) {
                    inTick = 0;
                }
            }
            String line = String.format(Locale.ROOT, "%s chain: bank %d; largest burst %d warp(s) in one tick; server made %d "
                            + "etherwarp(s); %d acted; chained %d, confirmed %d, broken %d; %d correction line(s)%s",
                    split ? "tick split" : "charged", bank, bestBurst, serverWarps, acted, chained, confirmed, broken, corrections,
                    (split ? "; wire " + wire : "") + "; most uses in one wire tick " + wireBurst);
            println(line);
            c.note(line);
            check(noBlinkMw || bank >= 20, "the bank did not fill on the start node: " + bank);
            check(wireProblems.isEmpty(), "Tick Split wire: " + wireProblems);
            check(own || landed != null, "the chain did not reach its end at " + end[0] + "," + end[1] + " (at " + relPos(ctx) + ")");
            // A PATH pair's hops are a chain of their own (mwnoblink-remove-1201: they never went in one tick before): 6 a pair.
            boolean join = pathJoin || ewIntoPath;
            int wantBurst = join ? 7 : chainPath ? (pathWhole ? 6 : 5) : loop2 ? (noBlinkMw ? 10 : 18) : noBlinkMw ? Math.min(pts.length - 2, 9) : pts.length - 2;
            // mwgaps-1204 (killer560 12-03: "The max no blink warps should be 10 and blink is 20"): a burst never passes the mode's cap.
            check(!loop2 || !noBlinkMw || wireBurst <= 10, "No Blink: " + wireBurst + " use(s) in one tick on the wire, the cap is 10");
            check(!loop2 || noBlinkMw || bestBurst <= 20, "Blink: a burst of " + bestBurst + " warp(s), the cap is 20");
            // nbpath-whole: the log's burst line counts the hops after the first, the wire all six.
            check(join || bestBurst >= (pathWhole ? 5 : wantBurst), "the largest charged burst fired " + bestBurst + " warp(s), expected " + wantBurst);
            // No Blink sends a burst's uses with no tick end between them: they must be on the wire, not only in the log.
            check(!noBlinkMw || own || wireBurst >= wantBurst, "No Blink: at most " + wireBurst + " use(s) in one tick on the wire, "
                    + "expected " + wantBurst);
            if (st != null) {
                c.note("same-tick " + st.report());
                check(st.done() > 0 && st.playerWindows() > 0, "his action never reached the wire (" + st.report() + ")");
                // mwgaps-1204: a No Blink chain that goes whole in one 10-warp tick keeps the route's item in hand every tick until its last use,
                // so his slot change and his teleport answer only reach the wire after it (nothing of his follows a warp: his-after-feature
                // is still 0 below); the chain cases that go in several windows (loop2) and the USE case still must share a tick.
                boolean wholeBurst = noBlinkMw && !loop2 && wireBurst >= 10 && act != dev.testkit.gametest.SameTick.Act.USE;
                check(wholeBurst || st.both() > 0, "no tick carried both a chain warp and his action (" + st.report() + ")");
                check(act != dev.testkit.gametest.SameTick.Act.SWAP || st.playerAfterFeature() == 0, "his slot went out after a warp in one tick ("
                        + st.report() + ")");
            }
            check(own || ewIntoPath || acted == total, "expected " + total + " route etherwarps, the log says " + acted);
            check(own || serverWarps == total, "the server made " + serverWarps + " etherwarps, expected " + total);
            check(own || confirmed == chained && broken == 0, confirmed + " of " + chained + " predictions confirmed, " + broken
                    + " broken");
            check(own || corrections == 0, corrections + " correction line(s)");
        } finally {
            if (chainAct == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[type=interaction,tag=chainhit]");
            }
            ctx.runOnClient(mc -> {
                dev.testkit.compat.McCompat.setScreen(mc, null);
                dev.testkit.harness.Latency.remove();
                dev.testkit.gametest.mod.Mod.setField("blink.BlinkFeature", "keyHeldForTest", null);
                dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", null);
                dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test teardown");
                arChain(false, false);
                tickSplit(false);
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
            });
        }
        // A kept bank's BadPacketsN used to fire on the NEXT teleport (final-1027): give it one here, in place. No GrimAC
        // line is accepted (killer560 2026-11-11: kept-teleport flags are bugs to fix).
        c.server().command("execute as @p at @s run tp @s ~ ~ ~");
        c.ctx().waitTicks(60);
        noteFlags(c, all);
        // No Blink: its wrapper (noBlinkMw) accepts BadPacketsJ only and fails any other check.
        check(noBlinkMw || c.scenario().flags().isEmpty(), c.scenario().flags().size() + " GrimAC line(s) after the charged chain: "
                + c.scenario().flags());
    }

    private static final String[] MW_MODES = {"off", "blink", "noblink"};

    /**
     * 62-argrim-1212-mwproof-*: a whole route (six warps round the ring, one wait of {@code kind} on the corner, six more to
     * {@link ArChainMeasure#END}) run with Multi Warps off, Blink (Auto Charge, card off) and No Blink, three times each,
     * interleaved. Time = ticks from the menu closing on the start node to standing on the end. Each run must send 12
     * etherwarps the server makes and end on END; the median times must hold No Blink <= Blink <= Off.
     */
    private static void caseMwProof(Session c, String kind) {
        Map<String, List<Integer>> times = new java.util.LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        for (int rep = 0; rep < 3; rep++) {
            for (String mode : MW_MODES) {
                times.computeIfAbsent(mode, k -> new ArrayList<>()).add(mwProofRun(c, kind, mode, problems));
            }
        }
        Map<String, Integer> med = new java.util.LinkedHashMap<>();
        times.forEach((k, v) -> med.put(k, v.stream().sorted().toList().get(v.size() / 2)));
        String line = "mwproof " + kind + " ticks " + times + " median " + med;
        println(line);
        c.note(line);
        check(problems.isEmpty(), "mwproof " + kind + ": " + problems);
        int slack = 2; // one tick of arrival phase, one of the event's injection
        check(med.get("blink") <= med.get("off") + slack, line + " -- Blink is slower than Multi Warps off");
        check(med.get("noblink") <= med.get("blink") + slack, line + " -- No Blink is slower than Blink");
    }

    private static int mwProofRun(Session c, String kind, String mode, List<String> problems) {
        ClientGameTestContext ctx = c.ctx();
        String tag = kind + "/" + mode;
        boolean off = mode.equals("off");
        boolean nb = mode.equals("noblink");
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] from = pts[i];
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            JsonObject w = ew(from[0], from[1], to[0], to[1], i == 0);
            if (i == 6) {
                switch (kind) {
                    case "boom" -> n.add(node("BOOM", from[0], from[1], relYawTo(from[0], from[1], from[0] - 3, from[1]), 30f));
                    case "crypt" -> n.add(node("CRYPT", from[0], from[1], 0f, 10f));
                    case "kill" -> n.add(node("BAT", from[0], from[1], 0f, 10f));
                    default -> {
                        w.addProperty("awaitEnabled", true);
                        w.addProperty("await", kind.equals("secret") ? "SECRET" : "DELAY");
                        w.addProperty("amount", kind.equals("secret") ? 1 : 500);
                    }
                }
            }
            n.add(w);
        }
        int[] corner = pts[6];
        int[] brick = {corner[0] - 3, F - 1, corner[1]};
        JsonObject mob = null;
        if (kind.equals("boom")) {
            setBlocks(ctx, Map.of(brick, "minecraft:cracked_stone_bricks"));
        }
        int[] chest = {corner[0] + 2, F, corner[1]};
        if (kind.equals("secret")) {
            setBlocks(ctx, Map.of(chest, "minecraft:chest"));
        }
        if (kind.equals("crypt") || kind.equals("kill")) {
            c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 20.5, kind.equals("kill") ? F + 2.0 : (double) F, 20.5});
            });
            if (kind.equals("crypt")) {
                mob = c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z, "name",
                        "\u2694 Crypt Undead 512.6k\u2764").getAsJsonObject();
            } else {
                c.server().command("summon minecraft:bat " + at.x + " " + at.y + " " + at.z
                        + " {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"mwproofbat\"]}");
                c.server().command("attribute @e[tag=mwproofbat,limit=1] minecraft:max_health base set 100");
                c.server().command("data merge entity @e[tag=mwproofbat,limit=1] {Health:100f}");
            }
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                for (String w : new String[]{"setCryptWeapon", "setBatWeapon"}) {
                    ModUnderTest.call(ar, w, new Class<?>[]{enumClass("CryptWeapon")},
                            new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "SPIRIT_SCEPTRE")});
                }
                ModUnderTest.set(ar, "setCryptAttackTicks", 200);
                ModUnderTest.set(ar, "setBatAttackTicks", 200);
            });
        }
        tpRel(ctx, 15.5, 15.5, 0f, 0f);
        ctx.waitTicks(3);
        writeRoute(ctx, n);
        int flags0 = c.scenario().flags().size();
        int ticks = -1;
        List<dev.testkit.harness.WireCapture.Sent> wireAll = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                arChain(true, !off);
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.set(z, "setNoBlink", nb);
                ModUnderTest.set(z, "setAutoCharge", false);
                ModUnderTest.set(z, "setWarpsPerTick", off ? 1 : 20);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.Latency.install(150);
            });
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(3);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(10);
            if (mode.equals("blink")) {
                autoChargeSet(ctx, true, true);
            }
            ctx.waitTicks(35); // the same stand in every mode: Blink banks in it
            int bank = ((Number) ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "banked"))).intValue();
            long nbTicks0 = nb ? chargeNum(ctx, "noBlinkTicks") : 0;
            JsonObject before = stats();
            int broken0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken")) ;
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.start();
                McCompat.setScreen(mc, null);
            });
            int begun = -1;
            boolean done = false;
            for (int i = 1; i <= 600 && ticks < 0; i++) {
                ctx.waitTicks(1);
                if (done && kind.equals("secret") && ctx.computeOnClient(mc -> McCompat.screen(mc) != null)) {
                    ctx.runOnClient(mc -> mc.player.closeContainer());
                }
                if (waitLanded(ctx, end[0], end[1], 0) != null) {
                    ticks = i;
                }
                if (begun < 0 && logHas(m, "Node #7 ")) {
                    begun = i;
                    if (kind.equals("secret")) {
                        c.hx().overlay("\u00a77     \u00a770/5 Secrets");
                    }
                }
                if (begun >= 0 && !done && i >= begun + 10) {
                    done = true; // the world answers ten ticks after the wait began, in every mode
                    if (kind.equals("secret")) { // the secret: a chest by the node, then the count
                        rightClick(ctx, chest[0], chest[1], chest[2], Direction.UP);
                        c.hx().overlay("\u00a77     \u00a771/5 Secrets");
                    } else if (kind.equals("crypt")) {
                        c.server().command("kill @e[type=minecraft:zombie]");
                        c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand", mob.get("stand").getAsString());
                    } else if (kind.equals("kill")) {
                        c.server().command("kill @e[tag=mwproofbat]");
                    }
                }
            }
            ctx.waitTicks(20);
            List<Sample> s = stopSampling(ctx);
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            int wire = 0;
            int inTick = 0;
            int uses = 0;
            wireAll.addAll(dev.testkit.harness.WireCapture.snapshot());
            for (dev.testkit.harness.WireCapture.Sent x : wireAll) {
                if (x.type().equals("minecraft:use_item")) {
                    uses++;
                    wire = Math.max(wire, ++inTick);
                } else if (x.type().equals("minecraft:client_tick_end")) {
                    inTick = 0;
                }
            }
            double travelled = 0;
            for (int i = 1; i < s.size(); i++) {
                travelled += s.get(i).pos().distanceTo(s.get(i - 1).pos());
            }
            int warps = delta(before, "etherwarps");
            int broken = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, "zeroPingBroken")) - broken0;
            long nbTicks = nb ? chargeNum(ctx, "noBlinkTicks") - nbTicks0 : 0;
            String line = String.format(Locale.ROOT, "mwproof %s: %d ticks (wait node began at %d); bank %d; server etherwarps %d; "
                    + "use_item %d, most in one wire tick %d; travelled %.1f blocks; broken %d; No Blink ticks %d",
                    tag, ticks, begun, bank, warps, uses, wire, travelled, broken, nbTicks);
            println(line);
            c.note(line);
            if (ticks < 0) {
                problems.add(tag + " never reached the end (at " + relPos(ctx) + ")");
            }
            if (warps != pts.length) {
                problems.add(tag + " server made " + warps + " etherwarps, not " + pts.length);
            }
            if (travelled < 30) {
                problems.add(tag + " travelled only " + travelled);
            }
            if (broken != 0) {
                problems.add(tag + " " + broken + " broken prediction(s)");
            }
            if (begun < 0) {
                problems.add(tag + " the wait node never began");
            }
            if (kind.equals("boom") && !blockAir(ctx, brick[0], brick[1], brick[2])) {
                problems.add(tag + " the boom broke nothing");
            }
            // The mode acted: off never two warps in a tick, Multi Warps more than one, Blink from a real bank.
            if (off ? wire > 1 : nb && wire < 3) {
                problems.add(tag + " most uses in one wire tick " + wire);
            }
            // Blink spends a tick a warp, so on the wire it is one use per tick: its burst is what shows it acted.
            if (mode.equals("blink") && LogTap.since(m).stream().noneMatch(l ->
                    l.matches(".*Charged Chain: ([2-9]|1\\d) warp\\(s\\) fired in one tick from Blink's bank.*"))) {
                problems.add(tag + " no Charged Chain burst from Blink's bank");
            }
            if (mode.equals("blink") && bank <= 0) {
                problems.add(tag + " Auto Charge banked nothing");
            }
            if (nb && nbTicks <= 0) {
                problems.add(tag + " no No Blink tick ran");
            }
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                dev.testkit.harness.Latency.remove();
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.set(z, "setNoBlink", false);
                ModUnderTest.set(z, "setWarpsPerTick", 1);
                arChain(false, false);
            });
            autoChargeSet(ctx, false, true);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"}));
            c.server().command("kill @e[type=minecraft:zombie]");
            c.server().command("kill @e[tag=mwproofbat]");
            if (mob != null) {
                c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand", mob.get("stand").getAsString());
            }
        }
        // A kept bank's flag fires on the next teleport: give it one here.
        c.server().command("execute as @p at @s run tp @s ~ ~ ~");
        ctx.waitTicks(40);
        List<String> flags = c.scenario().flags();
        int problems0 = problems.size();
        for (String f : flags.subList(Math.min(flags0, flags.size()), flags.size())) {
            if (!nb || !f.contains("BadPacketsJ")) {
                problems.add(tag + " GrimAC: " + f);
            }
        }
        if (problems.size() > problems0 && !wireAll.isEmpty()) { // a flag: the wire, to read the order it saw
            long t0 = wireAll.get(0).nanos();
            StringBuilder sb = new StringBuilder();
            for (dev.testkit.harness.WireCapture.Sent x : wireAll) {
                String t = x.text() == null ? "" : x.text();
                sb.append(String.format(Locale.ROOT, "%n  %7.1f %s %s", (x.nanos() - t0) / 1e6,
                        x.type().replace("minecraft:", ""), t.length() > 90 ? t.substring(0, 90) : t));
            }
            println("mwproof " + tag + " wire at the flag (" + wireAll.size() + " packets):" + sb);
        }
        return ticks < 0 ? 9999 : ticks;
    }

    private static final String CLEAR = "com.killer560.hub.livemap.autoclear.ClearExecutor";

    /**
     * The old Auto Routes chain switches, now on the Etherwarp tab (zpewunify-1111): {@code zeroPing} is Zero Ping
     * Etherwarp on with Works For Auto Routes (Dungeons Only off, the arena is no dungeon), {@code charged} is Multi Warps on
     * for Auto Routes and the Interactive Map (the old Charged Chain). Call on the client thread.
     */
    static void arChain(boolean zeroPing, boolean charged) {
        Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
        Class<?>[] sb = {String.class, boolean.class};
        ModUnderTest.set(z, "setEnabled", zeroPing);
        ModUnderTest.set(z, "setDungeonsOnly", false);
        ModUnderTest.call(z, "setWorksForByName", sb, new Object[]{"AUTO_ROUTES", zeroPing});
        ModUnderTest.set(z, "setMultiWarps", charged);
        ModUnderTest.call(z, "setMultiWarpsForByName", sb, new Object[]{"AUTO_ROUTES", charged});
        ModUnderTest.call(z, "setMultiWarpsForByName", sb, new Object[]{"INTERACTIVE_MAP", charged});
    }
    private static final String CHARGE = "com.killer560.hub.blink.BlinkCharge";

    /** Multi Warp Mode Tick Split on or off (mod mwtick-1111) and Warps Per Tick; a jar without it (Blink is the only mode
     *  since mwnoblink-remove-1201) skips the mode. Client thread. */
    static void tickSplit(boolean on) {
        ModUnderTest.setIfPresent(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setTickSplit", on);
        // A chain sends up to Warps Per Tick of its warps a real tick (mwtick-1111): 20 while on, 1 (the default) after.
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setWarpsPerTick", on ? 20 : 1);
    }

    private static long chargeNum(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(CHARGE, method)).longValue());
    }

    /** A counter only some builds carry (routeAnswers): 0 where the getter is missing. */
    private static long chargeNumOr0(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) ModUnderTest.staticCall(CHARGE, method)).longValue();
            } catch (RuntimeException | AssertionError e) {
                return 0L;
            }
        });
    }

    /** Blink on, Charge TOGGLE at 20 ticks, Zero Ping Chain on, Charged Chain as asked; null puts every one back off. */
    private static void chainSettings(ClientGameTestContext ctx, Boolean charged) {
        boolean on = charged != null;
        ctx.runOnClient(mc -> {
            arChain(on, on && charged);
            if (on) {
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeMode",
                        dev.testkit.gametest.mod.Mod.enumValue("blink.BlinkConfig$Mode", "TOGGLE"));
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
            } else {
                dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", null);
                dev.testkit.gametest.mod.Mod.staticCall("blink.BlinkCharge", "reset", "test teardown");
            }
            dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", on && !cardOff);
        });
    }

    /** Toggles Charge on with the test hook and waits for a full bank of 20; the bank. */
    private static long chargeFull(ClientGameTestContext ctx) {
        chargeOn(ctx);
        for (int i = 0; i < 80 && chargeNum(ctx, "banked") < 20; i++) {
            ctx.waitTicks(1);
        }
        if (autoStand <= 0) {
            ctx.waitTicks(25); // the answers reach their steady delay, so the bank is covered
        }
        return chargeNum(ctx, "banked");
    }

    /** Ticks Auto Charge stands him still before the chain ({@link #withAutoCharge}); 0 = his Charge key (the test hook). */
    private static int autoStand;

    /**
     * Charge on: his Charge key through the test hook, or while {@link #autoStand} is set, Multi Warps' Auto Charge (mod
     * mwautocharge-1126) - no key at all, a dungeon (the room sim's flag) and the switch on - standing still that long; it
     * must be charging by then.
     */
    private static void chargeOn(ClientGameTestContext ctx) {
        if (autoStand <= 0) {
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
            ctx.waitTicks(1);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
            return;
        }
        autoChargeSet(ctx, true, true);
        ctx.waitTicks(autoStand);
        boolean on = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
        long bank = chargeNum(ctx, "banked");
        String line = "Auto Charge after " + autoStand + " still tick(s): charging " + on + ", bank " + bank + ", covered "
                + ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "shotCovered"));
        println(line);
        session.note(line);
        check(on, "Auto Charge did not start Blink Charge with the switch on in a dungeon");
        check(!cardOff || !blinkCardOn(ctx), "the Blink card is ON in a card-off case (nothing tested)");
        check(bank > 0, "Auto Charge banked nothing in " + autoStand + " still tick(s)");
    }

    /** Auto Charge's switch and the dungeon flag it needs (the room sim's, which is not the boss). Client thread inside. */
    private static void autoChargeSet(ClientGameTestContext ctx, boolean on, boolean inDungeon) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setAutoCharge", on);
            ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "setRoomSim", new Class<?>[]{boolean.class},
                    new Object[]{inDungeon});
        });
    }

    /** Runs {@code body} with Auto Charge standing him still {@code ticks} before the chain; switched off after. */
    private static void withAutoCharge(ClientGameTestContext ctx, int ticks, Runnable body) {
        autoStand = ticks;
        try {
            body.run();
        } finally {
            autoStand = 0;
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"}));
        }
    }

    /** {@code body} on a cheat jar; on a legit jar the check that Auto Charge, switched on in a dungeon, charges nothing. */
    private static void cheatOr(Session c, Runnable body) {
        if (dev.testkit.gametest.mod.Mod.isCheat()) {
            body.run();
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        try {
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true));
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(20);
            boolean ran = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            c.note("legit jar: Auto Charge on in a dungeon -> charging " + ran);
            check(!ran, "a legit jar charged Blink by itself");
        } finally {
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false));
        }
    }

    private static ClientGameTestContext ctxOf(Session c) {
        return c.ctx();
    }

    /** mod mw-autocharge-noblink-1129: the chain cases leave the Blink card OFF while set (Auto Charge is the only consent). */
    private static boolean cardOff;
    /** {@link #caseMapChain} charges nothing and expects one warp a tick (card off, Auto Charge off). */
    private static boolean noCharge;
    /** {@link #caseAutoSecret}: a charged chain sends each warp in a banked tick of its own (use, move, tick end), which
     *  the packet trace reads as uses after a tick end; only those are let through, GrimAC judges them. */
    private static boolean spentUsesOk;
    /** {@link #caseMapChain} presses the path twice in one tick. */
    private static boolean secondChain;

    private static boolean blinkCardOn(ClientGameTestContext ctx) {
        return Boolean.TRUE.equals(ctx.computeOnClient(mc -> dev.testkit.gametest.mod.Mod.call(
                ModUnderTest.config("com.killer560.hub.blink.BlinkConfig"), "isEnabled")));
    }

    private static void cardOffOnly(Runnable body) {
        cardOff = true;
        try {
            body.run();
        } finally {
            cardOff = false;
        }
    }

    /**
     * 62-argrim-1129-noblink-*: {@code body} with the Blink card OFF and Auto Charge standing him still {@code stand} ticks.
     * The log must say Auto Charge started with the card off, and ({@code chainLine}) a chain sent in one tick with the
     * bank before and after; never a "went one warp a tick" line beside a sent chain's.
     */
    private static void noBlink(Session c, int stand, boolean chainLine, Runnable body) {
        long m = LogTap.mark();
        cardOffOnly(() -> withAutoCharge(c.ctx(), stand, body));
        int sent = 0;
        int single = 0;
        boolean started = false;
        java.util.regex.Pattern sp = java.util.regex.Pattern.compile(
                "Multi Warps: .* chain, (\\d+) warp\\(s\\) sent in one tick \\(Blink Charge bank (\\d+) -> (\\d+)\\)");
        String best = "";
        for (String l : LogTap.since(m)) {
            started |= l.contains("Multi Warps: Auto Charge started Blink Charge") && l.contains("Blink card off)");
            single += l.contains("chain went one warp a tick") ? 1 : 0;
            java.util.regex.Matcher sm = sp.matcher(l);
            if (sm.find()) {
                sent++;
                check(Integer.parseInt(sm.group(2)) - Integer.parseInt(sm.group(3)) >= Integer.parseInt(sm.group(1)) - 1,
                        "the chain line's bank does not fall by its warps: " + l);
                best = l.substring(l.indexOf("Multi Warps"));
            }
        }
        String line = "noblink: card off, Auto Charge start line " + started + ", chain-sent line(s) " + sent
                + ", one-warp-a-tick line(s) " + single + (best.isEmpty() ? "" : "; last: " + best);
        println(line);
        c.note(line);
        check(started, "the log has no 'Auto Charge started Blink Charge (... Blink card off)' line");
        check(!chainLine || sent > 0, "no 'Multi Warps: ... chain, N warp(s) sent in one tick' line in the log");
    }

    /**
     * 62-argrim-1129-noblink-autopilot: {@code 62-argrim-autopilot} (Dungeon Autopilot's trip and route on GrimAC) with the
     * Blink card OFF, Multi Warps for Auto Routes on and Auto Charge on in a dungeon. Auto Charge must be charging by itself
     * during it with a bank; the trip's chain lines (source "auto secret") are noted and GrimAC judges the rest.
     */
    private static void caseNoBlinkAutopilot(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long m = LogTap.mark();
        long spent0 = chargeNum(ctx, "spentTicks");
        long banked0 = chargeNum(ctx, "bankedTotal");
        try {
            ctx.runOnClient(mc -> {
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.set(z, "setMultiWarps", true);
                ModUnderTest.call(z, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"AUTO_ROUTES", true});
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChargeTicks", 20);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
            });
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(60);
            boolean on = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long bank = chargeNum(ctx, "banked");
            check(!blinkCardOn(ctx), "the Blink card is ON (nothing tested)");
            check(on && bank > 0, "Auto Charge did not charge with the card off before Autopilot (charging " + on + ", bank "
                    + bank + ")");
            spentUsesOk = true;
            caseAutoSecret(c, true);
            boolean still = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long sent = LogTap.since(m).stream().filter(l -> l.contains("Multi Warps: ") && l.contains(" chain, ")).count();
            long single = LogTap.since(m).stream().filter(l -> l.contains("chain went one warp a tick")).count();
            String line = String.format(Locale.ROOT, "noblink autopilot: card off, Auto Charge charging before %s (bank %d) and "
                    + "after %s; %d tick(s) banked, %d spent on chains; chain-sent line(s) %d, one-warp-a-tick line(s) %d",
                    on, bank, still, chargeNum(ctx, "bankedTotal") - banked0, chargeNum(ctx, "spentTicks") - spent0, sent, single);
            println(line);
            c.note(line);
            check(!blinkCardOn(ctx), "the Blink card was switched ON during the run");
            check(still, "Auto Charge stopped charging during the Autopilot run");
            check(chargeNum(ctx, "spentTicks") > spent0, "no Autopilot trip hop spent a banked tick (only Multi Warps For Auto Routes is on, so a spent tick is an Autopilot hop's): nothing tested");
        } finally {
            spentUsesOk = false;
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.call(z, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"AUTO_ROUTES", false});
                ModUnderTest.set(z, "setMultiWarps", false);
                ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"});
            });
        }
    }

    /**
     * 62-argrim-1129-noblink-off: the Blink card OFF and Auto Charge OFF, Multi Warps on for the chains, in a dungeon: nothing
     * charges (no tick banked, no ping answer held, nothing spent), the map path goes one warp a tick as on origin, and the
     * log says once why (the card is off and Auto Charge is off).
     */
    private static void caseNoBlinkOff(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long m = LogTap.mark();
        long banked0 = chargeNum(ctx, "bankedTotal");
        long held0 = chargeNum(ctx, "answersHeldTotal");
        cardOff = true;
        noCharge = true;
        try {
            autoChargeSet(ctx, false, true);
            caseMapChain(c, true, null);
            boolean active = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            long banked = chargeNum(ctx, "bankedTotal") - banked0;
            long held = chargeNum(ctx, "answersHeldTotal") - held0;
            long single = LogTap.since(m).stream().filter(l -> l.contains("chain went one warp a tick: the Blink card is off "
                    + "and Auto Charge is off")).count();
            long started = LogTap.since(m).stream().filter(l -> l.contains("Auto Charge started Blink Charge")
                    || l.contains("[Blink] charge on")).count();
            String line = String.format(Locale.ROOT, "noblink off: charging %s, %d tick(s) banked, %d ping answer(s) held, %d "
                    + "charge start line(s), %d one-warp-a-tick line(s) with the reason", active, banked, held, started, single);
            println(line);
            c.note(line);
            check(!active && banked == 0 && held == 0 && started == 0, "something charged with the card off and Auto Charge "
                    + "off: " + line);
            check(single >= 1 && single <= 3, "expected one 'went one warp a tick' line with the reason for the chain, the log "
                    + "has " + single);
        } finally {
            cardOff = false;
            noCharge = false;
            autoChargeSet(ctx, false, false);
        }
    }

    private static void chargeKeyPress(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.TRUE));
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "keyHeldForTest", Boolean.FALSE));
        ctx.waitTicks(3);
    }

    /**
     * 62-argrim-1129-noblink-refuse: with Blink ON his Charge key takes Auto Charge's charge over, fires it and switches it
     * off: Auto Charge then stays off (he is still in the dungeon), also after the card goes OFF, and the log reason says so.
     * Then (the refusal cleared as leaving the dungeon does) with the card OFF Auto Charge charges again and his Charge key
     * is not read: three presses neither take it over, fire nor end it.
     */
    private static void caseNoBlinkRefuse(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        try {
            chainSettings(ctx, true);
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(60);
            boolean auto0 = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            check(auto0 && chargeNum(ctx, "banked") > 0, "Auto Charge did not charge with Blink on (nothing tested)");
            chargeKeyPress(ctx); // takes it over
            boolean taken = !Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")))
                    && Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            chargeKeyPress(ctx); // fires: armed, he stands still
            chargeKeyPress(ctx); // charge off: the refusal
            boolean offNow = !Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            ctx.waitTicks(60);
            boolean stuckOn = !Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false));
            ctx.waitTicks(60);
            boolean stuckOff = !Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            String why = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(CHARGE, "noBankReason")));
            // Leaving the dungeon clears the refusal; this arena's scoreboard is always a dungeon, so the flag is cleared here.
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "autoRefused", Boolean.FALSE));
            ctx.waitTicks(60);
            boolean again = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long bank1 = chargeNum(ctx, "banked");
            long shots1 = chargeNum(ctx, "shots");
            chargeKeyPress(ctx);
            chargeKeyPress(ctx);
            chargeKeyPress(ctx);
            boolean kept = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long bank2 = chargeNum(ctx, "banked");
            long shots2 = chargeNum(ctx, "shots");
            String line = String.format(Locale.ROOT, "noblink refuse: key took it over %s, switched it off %s; still off 3 s "
                    + "later with Blink on %s, and 3 s after the card went off %s (reason: %s); refusal cleared, card off: "
                    + "charging again %s (bank %d); three key presses with the card off: still Auto Charge's %s, bank %d, "
                    + "shots %d -> %d", taken, offNow, stuckOn, stuckOff, why, again, bank1, kept, bank2, shots1, shots2);
            println(line);
            c.note(line);
            check(taken && offNow, "his Charge key did not take Auto Charge's charge over and switch it off");
            check(stuckOn, "Auto Charge started again after his key refused it (Blink on)");
            check(stuckOff, "Auto Charge started again after his key refused it, once the card went off");
            check(why.contains("switched off by your Charge key"), "the log reason does not name the refusal: " + why);
            check(!blinkCardOn(ctx) && again && bank1 > 0, "Auto Charge did not charge with the card off after the refusal "
                    + "was cleared");
            check(kept && bank2 >= bank1 && shots2 == shots1, "the Charge key acted on Auto Charge's charge with the card off");
        } finally {
            autoChargeSet(ctx, false, false);
            chainSettings(ctx, null);
        }
    }

    /** 62-argrim-1201-autocharge-noboss (accharge-noboss-1201): Auto Charge charges in the clear, ends when the boss starts and never starts in it. */
    private static void caseAutoChargeBoss(Session c) {
        ClientGameTestContext ctx = c.ctx();
        boolean bossOn = false;
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setMultiWarps",
                        new Class<?>[]{boolean.class}, new Object[]{true});
                tickSplit(true);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true);
            });
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(40);
            boolean clearRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            long bank = chargeNum(ctx, "banked");
            bossOn = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "toggleSimOverride")));
            ctx.waitTicks(40);
            boolean bossRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "toggleSimOverride"));
            bossOn = false;
            ctx.waitTicks(40);
            boolean backRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            String line = "autocharge-noboss: clear -> charging " + clearRan + " (bank " + bank + "); boss -> charging " + bossRan
                    + "; clear again -> charging " + backRan;
            println(line);
            c.note(line);
            check(clearRan && bank > 0, "Auto Charge did not charge in the clear (bank " + bank + ")");
            check(!bossRan, "Auto Charge kept charging in the boss");
            check(backRan, "Auto Charge did not charge again after the boss ended");
        } finally {
            if (bossOn) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "toggleSimOverride"));
            }
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                tickSplit(false);
                ModUnderTest.call(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setMultiWarps",
                        new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"});
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
            });
        }
    }

    /**
     * 62-argrim-1126-autocharge-off-legit-absent: a fresh config has Auto Charge OFF (killer560 2026-11-26: "do not default on"), and with
     * it off (or on a legit jar, with it on) Multi Warps, Tick Split and Blink on in a dungeon start no charge - today's
     * behavior. On a cheat jar switching it on then does start one (the switch acts).
     */
    private static void caseAutoChargeOff(Session c) {
        ClientGameTestContext ctx = c.ctx();
        boolean cheat = dev.testkit.gametest.mod.Mod.isCheat();
        try {
            boolean fresh = ctx.computeOnClient(mc -> {
                try {
                    java.lang.reflect.Constructor<?> k = Class.forName("com.killer560.hub.zpew.ZeroPingEtherwarpConfig")
                            .getDeclaredConstructor();
                    k.setAccessible(true);
                    return (Boolean) k.newInstance().getClass().getMethod("isAutoCharge").invoke(k.newInstance());
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
            });
            check(!fresh, "a fresh Etherwarp config has Auto Charge ON; it must default OFF");
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setMultiWarps",
                        new Class<?>[]{boolean.class}, new Object[]{true});
                tickSplit(true);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setChatMessages", false);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", true);
            });
            autoChargeSet(ctx, false, true);
            ctx.waitTicks(40);
            boolean offRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(40);
            boolean onRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            long bank = chargeNum(ctx, "banked");
            autoChargeSet(ctx, false, true); // the arena's scoreboard keeps it a dungeon (F7): the switch going off ends it
            ctx.waitTicks(5);
            boolean leftRan = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            String line = String.format(Locale.ROOT, "autocharge-off (%s jar): fresh default %s; switch off -> charging %s; "
                    + "on -> charging %s, bank %d; switched off -> charging %s", cheat ? "cheat" : "legit", fresh, offRan,
                    onRan, bank, leftRan);
            println(line);
            c.note(line);
            check(!offRan, "Auto Charge OFF still started Blink Charge");
            check(cheat ? onRan && bank > 0 : !onRan, cheat ? "Auto Charge ON did not charge (bank " + bank + ")"
                    : "a legit jar charged Blink by itself");
            check(!leftRan, "Auto Charge kept charging after it was switched off");
        } finally {
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                tickSplit(false);
                ModUnderTest.call(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setMultiWarps",
                        new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"});
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
            });
        }
    }

    /**
     * 62-argrim-1126-autocharge-{start,end}-same-*: his own action every tick (use, attack, hotbar swap, inventory click, a
     * teleport accept) while Auto Charge starts ({@code start}: he enters the dungeon) or ends (he leaves it, the held
     * answers all go) in that same tick. Both on the wire; GrimAC, which fails a flagged case, judges the rest.
     */
    private static void caseAutoEdge(Session c, dev.testkit.gametest.SameTick.Act act, boolean start) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        String tag = "autocharge " + (start ? "start" : "end") + " same-" + act;
        dev.testkit.gametest.SameTick st = null;
        try {
            chainSettings(ctx, true);
            ctx.runOnClient(mc -> tickSplit(true));
            autoChargeSet(ctx, !start, true);
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) { // a stand 2 blocks down his look, so his click hits it
                Vec3 p = ctx.computeOnClient(mc -> mc.player.getEyePosition().add(mc.player.getViewVector(1f).scale(2))
                        .subtract(0, 1.0, 0));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {NoGravity:1b,"
                        + "Invulnerable:1b,Tags:[\"mapchainst\"]}", p.x, p.y, p.z));
            }
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                ctx.runOnClient(mc -> McCompat.setScreen(mc,
                        new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            }
            ctx.waitTicks(start ? 10 : 100); // ending: a full bank and answers held a second
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                check(Boolean.TRUE.equals(ctx.computeOnClient(mc -> mc.hitResult
                        instanceof net.minecraft.world.phys.EntityHitResult)), tag + ": his crosshair is not on the stand");
            }
            boolean before = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long bankBefore = chargeNum(ctx, "banked");
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                    p -> p instanceof net.minecraft.network.protocol.common.ServerboundPongPacket, 0, 4));
            if (act == dev.testkit.gametest.SameTick.Act.USE) {
                st.allow(4);
            }
            ctx.waitTicks(4);
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                c.server().command("execute as " + mcName(ctx) + " at @s run tp @s ~ ~ ~");
            }
            autoChargeSet(ctx, start, true); // the flip (its switch; this arena is always floor F7): starts or ends next tick
            ctx.waitTicks(start ? 60 : 20);
            dev.testkit.gametest.SameTick s2 = st;
            ctx.runOnClient(mc -> s2.close());
            st = null;
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            boolean after = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long held = chargeNum(ctx, "answersHeld");
            long pongs = dev.testkit.harness.WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:pong")).count();
            String line = String.format(Locale.ROOT, "%s: charging %s -> %s, bank before %d, answers held after %d, pongs on the "
                    + "wire %d; same-tick %s", tag, before, after, bankBefore, held, pongs, s2.report());
            println(line);
            c.note(line);
            check(before != start && after == start, tag + ": Auto Charge did not " + (start ? "start" : "end") + " (" + before
                    + " -> " + after + ")");
            check(start || bankBefore > 0, tag + ": nothing was banked before it ended (nothing tested)");
            check(start || held == 0, tag + ": " + held + " answer(s) still held after it ended");
            check(s2.done() > 0 && s2.playerWindows() > 0, tag + ": his action never reached the wire (" + s2.report() + ")");
            check(pongs > 0, tag + ": no ping answer went on the wire (nothing tested)");
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(CLEAR, "cancel");
                tickSplit(false);
                McCompat.setScreen(mc, null);
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
                mc.player.getInventory().setSelectedSlot(3);
            });
            chainSettings(ctx, null);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=mapchainst]");
            }
        }
    }

    /** mod multiwarp-1130: {@link #caseMapChain} / {@link #caseChargedChain} under Multi Warp Mode No Blink (no bank). */
    private static boolean noBlinkMw;

    /**
     * 62-argrim-1130-nobk-*: {@code body} with Multi Warp Mode No Blink, Warps Per Tick 20, the Blink card and Auto Charge
     * off. Afterwards: nothing banked or charged, the log has the chain's "(No Blink)" line, and GrimAC's lines by check
     * are printed and noted (the measurement the row exists for).
     */
    private static void noBlinkMw(Session c, Runnable body) {
        noBlinkMw(c, true, body);
    }

    /** {@code chains}: false for his USE and CLICK rows, where the path does not chain in either mode (1129 Blink rows too). */
    private static void noBlinkMw(Session c, boolean chains, Runnable body) {
        ClientGameTestContext ctx = c.ctx();
        long m = LogTap.mark();
        long nb0 = chargeNum(ctx, "noBlinkTicks");
        noBlinkMw = true;
        try {
            ctx.runOnClient(mc -> {
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.set(z, "setNoBlink", true);
                ModUnderTest.set(z, "setAutoCharge", false);
            });
            cardOffOnly(() -> {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"),
                        "setWarpsPerTick", 20));
                body.run();
            });
        } finally {
            noBlinkMw = false;
            ctx.runOnClient(mc -> {
                Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                ModUnderTest.set(z, "setNoBlink", false);
                ModUnderTest.set(z, "setWarpsPerTick", 1);
            });
        }
        long nb = chargeNum(ctx, "noBlinkTicks") - nb0;
        int lines = 0;
        for (String l : LogTap.since(m)) {
            // A burst that fired 0 warps is no chain (his 12-01 log had only those): count lines with warps in them.
            lines += l.matches(".*Multi Warps: .* chain, [1-9]\\d* warp\\(s\\) sent in one tick \\(No Blink\\).*")
                    || l.matches(".*Charged Chain: [1-9]\\d* warp\\(s\\) fired in one tick with No Blink.*") ? 1 : 0;
        }
        java.util.Map<String, Integer> byCheck = grimByCheck(c);
        String line = "nobk: No Blink ticks " + nb + ", '(No Blink)' chain line(s) " + lines + ", banked now "
                + chargeNum(ctx, "banked") + "; GrimAC lines by check " + byCheck;
        println(line);
        c.note(line);
        check(!chains || nb > 0, "No Blink ran no unbanked tick (nothing tested)");
        // The owner accepts BadPacketsJ while No Blink is on (one per extra warp, the fewest flags measured), nothing else.
        check(byCheck.keySet().stream().allMatch("BadPacketsJ"::equals), "No Blink drew a GrimAC check other than BadPacketsJ: " + byCheck);
        check(!chains || lines > 0, "no '... (No Blink)' chain line in the log");
        check(!Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive"))),
                "Blink Charge is charging under No Blink");
    }

    /** 62-argrim-1130-nobk-nocharge: No Blink with Auto Charge switched on, in a dungeon, standing still: nothing charges. */
    private static void caseNoBlinkNoCharge(Session c) {
        ClientGameTestContext ctx = c.ctx();
        try {
            ctx.runOnClient(mc -> {
                arChain(false, true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setNoBlink", true);
                dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false);
            });
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(60);
            boolean on = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "isActive")));
            long bank = chargeNum(ctx, "banked");
            String line = "nobk nocharge: Auto Charge on + No Blink, 60 still ticks in a dungeon: charging " + on + ", bank " + bank;
            println(line);
            c.note(line);
            check(!on && bank == 0, line);
        } finally {
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setNoBlink", false);
                ModUnderTest.staticCall(CHARGE, "reset", new Class<?>[]{String.class}, new Object[]{"test teardown"});
            });
            chainSettings(ctx, null);
        }
    }

    /**
     * 62-argrim-1212-mwroute-types: one route with every kind of world wait Auto Routes has (a Superboom's wall, a secret
     * await, a crypt's Superboom) between warps, run with Multi Warp off and with Blink Auto Charge at 150 ms. Blink must
     * be no slower, over the whole route or at any node.
     */
    private static void caseMwRouteTypes(Session c) {
        ClientGameTestContext ctx = c.ctx();
        int[][] off = null;
        int[][] blink = null;
        for (int run = 0; run < 2; run++) { // the best of two per mode: one late server tick is not the mode's cost
            off = fastest(off, mwRouteTicks(c, false));
            blink = fastest(blink, mwRouteTicks(c, true));
        }
        String[] names = {"ew", "boom", "ew", "await secret", "ew", "crypt boom", "ew", "ew"};
        StringBuilder line = new StringBuilder("mwroute ticks per node, off/blink:");
        List<String> slower = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            line.append(" #").append(i + 2).append(' ').append(names[i]).append(' ').append(off[0][i]).append('/').append(blink[0][i]).append(';');
            if (blink[0][i] > off[0][i] + 6) {
                slower.add("#" + (i + 2) + " " + names[i]);
            }
        }
        line.append(" total ").append(off[1][0]).append('/').append(blink[1][0]);
        println(line.toString());
        c.note(line.toString());
        check(slower.isEmpty() && blink[1][0] <= off[1][0] + 4, "Blink Auto Charge is slower than Multi Warp off: " + slower + "; " + line);
    }

    private static int[][] fastest(int[][] a, int[][] b) {
        if (a == null) {
            return b;
        }
        for (int i = 0; i < a.length; i++) {
            for (int j = 0; j < a[i].length; j++) {
                a[i][j] = Math.min(a[i][j], b[i][j]);
            }
        }
        return a;
    }

    /** {ticks from each node's action to the next's (the await's from its secret), {first to last action}}. */
    private static int[][] mwRouteTicks(Session c, boolean blink) {
        ClientGameTestContext ctx = c.ctx();
        String tag = "mwroute " + (blink ? "blink" : "off");
        resetRoutes(ctx);
        arena(ctx, false);
        Map<int[], String> walls = new java.util.LinkedHashMap<>();
        walls.put(new int[]{18, F, 9}, "minecraft:cracked_stone_bricks");
        walls.put(new int[]{18, F + 1, 9}, "minecraft:cracked_stone_bricks");
        setBlocks(ctx, walls);
        List<JsonObject> n = new ArrayList<>();
        n.add(ew(6, 6, 12, 6, true));                                        // #1
        n.add(ew(12, 6, 18, 6, false));                                      // #2
        n.add(node("BOOM", 18, 6, relYawTo(18, 6, 18, 9), 0f));              // #3
        n.add(ew(18, 6, 24, 6, false));                                      // #4
        JsonObject w = ew(24, 6, 24, 18, false);                             // #5
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        n.add(w);
        n.add(ew(24, 18, 24, 24, false));                                    // #6
        n.add(node("BOOM", 24, 24, relYawTo(24, 24, 21, 24), 0f));           // #7
        n.add(ew(24, 24, 18, 24, false));                                    // #8
        n.add(ew(18, 24, 12, 24, false));                                    // #9
        setBlocks(ctx, Map.of(new int[]{21, F, 24}, "minecraft:cracked_stone_bricks",
                new int[]{21, F + 1, 24}, "minecraft:cracked_stone_bricks",
                new int[]{26, F, 6}, "minecraft:chest"));
        writeRoute(ctx, n);
        int[] at = new int[n.size() + 1];
        int secretAt = -1;
        try {
            chainSettings(ctx, blink);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false));
            autoChargeSet(ctx, blink, true);
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(20);
            long mark = LogTap.mark();
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            int seen = 0;
            int begun = -1;
            for (int t = 1; t < 600 && seen < n.size(); t++) {
                while (seen < n.size() && logHas(mark, "Node #" + (seen + 1) + " " + n.get(seen).get("type").getAsString() + " acted")) {
                    at[++seen] = t;
                }
                if (begun < 0 && logHas(mark, "Node #5 ETHERWARP begins")) {
                    begun = t;
                    c.hx().overlay("\u00a77     \u00a770/5 Secrets");
                }
                if (begun > 0 && secretAt < 0 && t >= begun + 20) { // the secret: a chest by the node, then the count
                    secretAt = t;
                    rightClick(ctx, 26, F, 6, Direction.UP);
                    c.hx().overlay("\u00a77     \u00a771/5 Secrets");
                }
                if (secretAt > 0 && ctx.computeOnClient(mc -> McCompat.screen(mc) != null)) {
                    ctx.runOnClient(mc -> mc.player.closeContainer());
                }
                ctx.waitTick();
            }
            check(seen == n.size(), tag + ": only " + seen + " of " + n.size() + " nodes acted");
            check(secretAt > 0 && at[5] >= secretAt, tag + ": the await node did not wait for its secret");
            ctx.waitTicks(20);
            check(blockAir(ctx, 18, F + 1, 9) && blockAir(ctx, 21, F + 1, 24), tag + ": a boom wall still stands");
        } finally {
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.Latency.remove();
            });
            chainSettings(ctx, null);
        }
        int[] per = new int[n.size() - 1];
        for (int i = 2; i <= n.size(); i++) {
            per[i - 2] = at[i] - (i == 5 ? secretAt : at[i - 1]);
        }
        return new int[][]{per, {at[n.size()] - at[1]}};
    }

    /**
     * 62-argrim-1130-autocatch-*: Auto Charge (Blink card off) banks while he stands; then the server changes the world near
     * him ({@code block}: a wall block 2 blocks away turns to air, as a Superboom's; {@code mobmove}: a husk 4 blocks away is
     * teleported 2 blocks; {@code mobdeath}: that husk is killed). The client must show it within 6 ticks at 150 ms (Auto Charge sends
     * its held answers at once), with Auto Charge still on and a catch-up counted; with {@code act} his action goes every
     * tick around it. GrimAC judges (a plain {@code test}: any line fails).
     */
    private static void caseAutoCatch(Session c, String kind, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        String tag = "autocatch " + kind + (act == null ? "" : " same-" + act);
        int pongN = 0;
        dev.testkit.gametest.SameTick st = null;
        try {
            chainSettings(ctx, true);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false));
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(20);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            net.minecraft.core.BlockPos feet = ctx.computeOnClient(mc -> mc.player.blockPosition());
            net.minecraft.core.BlockPos wall = feet.offset(2, 0, 0);
            Vec3 mob = Vec3.atBottomCenterOf(feet.offset(-4, 0, 0));
            if (kind.equals("block")) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d stone", wall.getX(), wall.getY(), wall.getZ()));
            } else {
                c.server().command(String.format(Locale.ROOT, "summon husk %.2f %.2f %.2f {NoAI:1b,PersistenceRequired:1b,"
                        + "Tags:[\"autocatch\"]}", mob.x, mob.y, mob.z));
            }
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) { // a stand 2 blocks down his look, so his click hits it
                Vec3 p = ctx.computeOnClient(mc -> mc.player.getEyePosition().add(mc.player.getViewVector(1f).scale(2))
                        .subtract(0, 1.0, 0));
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {NoGravity:1b,"
                        + "Invulnerable:1b,Tags:[\"mapchainst\"]}", p.x, p.y, p.z));
            }
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                ctx.runOnClient(mc -> McCompat.setScreen(mc,
                        new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            }
            ctx.waitTicks(20);
            autoChargeSet(ctx, true, true);
            ctx.waitTicks(60); // a bank, answers held
            boolean charging = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "autoCharging")));
            long bank = chargeNum(ctx, "banked");
            long held = chargeNum(ctx, "answersHeld");
            long[] cu0 = catchStats(ctx);
            if (act != null) {
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.common.ServerboundPongPacket, 0, 4));
                if (act == dev.testkit.gametest.SameTick.Act.USE) {
                    st.allow(4);
                }
                ctx.waitTicks(2);
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                c.server().command("execute as " + mcName(ctx) + " at @s run tp @s ~ ~ ~");
            }
            switch (kind) {
                case "block" -> c.server().command(String.format(Locale.ROOT, "setblock %d %d %d air", wall.getX(), wall.getY(),
                        wall.getZ()));
                case "mobmove" -> c.server().command(String.format(Locale.ROOT, "tp @e[tag=autocatch] %.2f %.2f %.2f", mob.x + 1.5,
                        mob.y, mob.z + 1.0));
                default -> c.server().command("kill @e[tag=autocatch]");
            }
            int seen = -1;
            for (int i = 0; i < 60 && seen < 0; i++) {
                boolean shown = ctx.computeOnClient(mc -> switch (kind) {
                    case "block" -> mc.level.getBlockState(wall).isAir();
                    case "mobmove" -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Husk.class,
                            mc.player.getBoundingBox().inflate(12)).stream().anyMatch(h -> h.getX() > mob.x + 1.0);
                    default -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Husk.class,
                            mc.player.getBoundingBox().inflate(12)).stream().allMatch(h -> h.isDeadOrDying() || h.isRemoved());
                });
                if (shown) {
                    seen = i;
                } else {
                    ctx.waitTicks(1);
                }
            }
            ctx.waitTicks(10);
            long[] cu = catchStats(ctx);
            String same = "";
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
                ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
                same = "; same-tick " + s2.report();
                check(s2.done() > 0 && s2.playerWindows() > 0, tag + ": his action never reached the wire (" + s2.report() + ")");
                if (pongProof) {
                    int n = pongAfterAct(dev.testkit.harness.WireCapture.snapshot());
                    same += "; pongs after his action before his move: " + n;
                    pongN = n;
                }
                st = null;
            }
            String line = String.format(Locale.ROOT, "%s: Auto Charge charging %s, bank %d, answers held %d; the client showed it "
                    + "%d tick(s) after the server command; Auto Charge catch-ups +%d (banked ticks given up +%d)%s", tag, charging,
                    bank, held, seen, cu[0] - cu0[0], cu[1] - cu0[1], same);
            if (pongProof) {
                line += "; GrimAC lines by check " + grimByCheck(c);
            }
            println(line);
            c.note(line);
            check(charging && bank > 0 && held > 0, tag + ": Auto Charge held nothing before the change (nothing tested)");
            // A container click is the one action sent between ticks (before START), so only its row has the tick-start catch-up
            // answer after it: the wire must show that (12-23 pongs), or its clean GrimAC verdict proves nothing. The other
            // actions go after the START actors, behind the catch-up (pongs first, then the action).
            check(act != dev.testkit.gametest.SameTick.Act.CLICK || !pongProof || pongN > 0,
                    tag + ": the catch-up never answered after his click (nothing tested)");
            // 150 ms of latency alone puts a change 4-5 ticks after the server command (measured 11-30); a held one waited
            // for its ping's answer, about 20 more.
            // A mob's move also lerps on the client over 3 ticks. A death is never held (it shows in 4 ticks on origin too).
            int bound = kind.equals("block") ? 8 : 9;
            check(seen >= 0 && seen <= bound, tag + ": the change showed " + seen + " tick(s) late (-1 = not in 3 s)");
            check(kind.equals("mobdeath") || cu[0] > cu0[0], tag + ": no Auto Charge catch-up was counted");
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
            });
            chainSettings(ctx, null);
            c.server().command("kill @e[tag=autocatch]");
            c.server().command("kill @e[tag=mapchainst]");
        }
    }

    /** BlinkCharge.autoCatchUpStats() (catch-ups, banked ticks given up); {0, 0} on a jar without it (origin proof). */
    private static long[] catchStats(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (long[]) ModUnderTest.staticCall(CHARGE, "autoCatchUpStats");
            } catch (RuntimeException | AssertionError e) {
                return new long[]{0, 0};
            }
        });
    }

    /** GrimAC's lines in this case so far, by check; an experimental check keeps its '*' ({@code MultiBreak*}). */
    private static java.util.Map<String, Integer> grimByCheck(Session c) {
        java.util.Map<String, Integer> byCheck = new java.util.TreeMap<>();
        java.util.regex.Pattern pat = java.util.regex.Pattern.compile("failed ([A-Za-z]+\\*?)");
        for (String f : c.scenario().flags()) {
            java.util.regex.Matcher fm = pat.matcher(f);
            byCheck.merge(fm.find() ? fm.group(1) : "other", 1, Integer::sum);
        }
        return byCheck;
    }

    /**
     * 62-argrim-1130-useonly-*: the first {@code n} warps of the map chain sent by the test itself (not the mod) as {@code n}
     * use_item packets in one client tick, each with its own warp's yaw and pitch (the look the map path would turn to),
     * sneaking with the AOTV held, no other packet between them; the client's look is then set to the last warp's. Notes
     * the server's etherwarps and misses (its raycast reads the player's look after the use's own rotation is applied), where
     * he ended, how many uses left inside 50 ms, and GrimAC's lines by check.
     */
    private static void caseUseOnly(Session c, int n) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] all = ArChainMeasure.CHAIN;
        int[][] pts = java.util.Arrays.copyOf(all, n);
        int[] end = n < all.length ? all[n] : ArChainMeasure.END;
        String tag = "useonly " + n;
        try {
            autoChargeSet(ctx, false, false);
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set("blink.BlinkConfig", "setEnabled", false));
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(20);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.getInput().holdKey(o -> o.keyShift);
            ctx.waitTicks(10); // the sneak counts once a whole server tick has seen it
            List<float[]> looks = ctx.computeOnClient(mc -> {
                try {
                    List<float[]> out = new ArrayList<>();
                    for (Object node : mapChainNodes(mc, pts, end)) {
                        out.add(new float[]{node.getClass().getField("yaw").getFloat(node), node.getClass().getField("pitch").getFloat(node)});
                    }
                    return out;
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            c.scenario().flags(); // nothing before the chain counts
            JsonObject before = stats();
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            ctx.runOnClient(mc -> {
                for (float[] l : looks) { // relative to his running yaw (never a jump across the seam: AimModulo360)
                    ZpewLooksTests.use(mc, ZpewLooksTests.rel(mc, l[0]), l[1]);
                }
                float[] last = looks.get(looks.size() - 1);
                mc.player.setYRot(ZpewLooksTests.rel(mc, last[0]));
                mc.player.setXRot(last[1]);
            });
            Vec3 landed = waitLanded(ctx, end[0], end[1], 200);
            ctx.waitTicks(20);
            List<dev.testkit.harness.WireCapture.Sent> wire = dev.testkit.harness.WireCapture.snapshot();
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            int[] uses = wireBurst(wire, "minecraft:use_item");
            int warps = delta(before, "etherwarps");
            int misses = delta(before, "etherwarpMisses");
            java.util.Map<String, Integer> byCheck = grimByCheck(c);
            String line = String.format(Locale.ROOT, "%s: %d use(s) on the wire, at most %d in 50 ms; server etherwarps %d, misses %d; "
                    + "landed on the last warp's block %s; GrimAC lines by check %s", tag, uses[1], uses[0], warps, misses,
                    landed != null, byCheck);
            println(line);
            c.note(line);
            check(uses[0] >= n, tag + ": only " + uses[0] + " of " + n + " uses in one 50 ms window (nothing tested)");
            check(warps == n && misses == 0, tag + ": the server warped " + warps + " of " + n + " (" + misses + " missed): "
                    + "it did not follow each use's own look");
            check(landed != null, tag + ": he did not end on the last warp's block");
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
            });
        }
    }

    private static String mcName(ClientGameTestContext ctx) {
        return ZpewCampaignTests.name(ctx);
    }

    /** The twelve-warp chain of {@link ArChainMeasure} as the map's own path nodes (ClearNode.EtherNode), from where he stands. */
    private static List<Object> mapChainNodes(net.minecraft.client.Minecraft mc, int[][] pts, int[] end) throws Exception {
        Object frame = ModUnderTest.staticCall(FRAME, "current");
        Class<?> ether = Class.forName("com.killer560.hub.livemap.autoclear.ClearNode$EtherNode");
        Class<?> tu = Class.forName("com.killer560.hub.livemap.autoclear.TeleportUtils");
        double eyeH = (Double) tu.getMethod("eyeHeight", boolean.class).invoke(null, true);
        java.lang.reflect.Method dir = tu.getMethod("getEtherwarpDirection", Vec3.class, BlockPos.class, double.class);
        List<Object> out = new ArrayList<>();
        Vec3 at = mc.player.position();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            BlockPos block = real(frame, to[0], F - 1, to[1]);
            Object rot = dir.invoke(null, new Vec3(at.x, at.y + eyeH, at.z), block, 62.0);
            check(rot != null, "no etherwarp look from " + at + " onto " + block);
            float yaw = (Float) rot.getClass().getMethod("yaw").invoke(rot);
            float pitch = (Float) rot.getClass().getMethod("pitch").invoke(rot);
            out.add(ether.getConstructor(Vec3.class, float.class, float.class, int.class, List.class)
                    .newInstance(at, yaw, pitch, 0xFFA500, List.of()));
            at = new Vec3(block.getX() + 0.5, block.getY() + 1.05, block.getZ() + 0.5);
        }
        return out;
    }

    /** The largest number of {@code type} packets on the wire inside any 50 ms, and the span first-to-last in ms. */
    private static int[] wireBurst(List<dev.testkit.harness.WireCapture.Sent> sent, String type) {
        List<Long> t = sent.stream().filter(x -> x.type().equals(type)).map(dev.testkit.harness.WireCapture.Sent::nanos)
                .toList();
        int best = 0;
        for (int i = 0, j = 0; j < t.size(); j++) {
            while (t.get(j) - t.get(i) > 50_000_000L) {
                i++;
            }
            best = Math.max(best, j - i + 1);
        }
        return new int[]{best, t.size()};
    }

    /**
     * 62-argrim-1110-mapchain-* (mod mapchain-1110). His 26.3 log 2026-11-10 08:39: a 12-warp map path with Blink charging
     * went in two ~1030 ms stalls ("teleport hold let go after 1027 ms") and never spent the bank. The same twelve warps as
     * the route chain, sent through the map's executor ({@code ClearExecutor.clearPath}) at 150 ms, Charge full. Charged:
     * the eleven warps after the first leave inside one 50 ms window on the WIRE and the bank falls by them. Not charged
     * (Charge on, Charged Chain off): one warp a tick. Both: no teleport hold, every confirm on the wire within 1.5 s of the
     * first use, all twelve server etherwarps, GrimAC silent. With {@code act}, his own action goes into every tick.
     */
    private static void caseMapChain(Session c, boolean charged, dev.testkit.gametest.SameTick.Act act) {
        caseMapChain(c, charged, act, false);
    }

    /**
     * 62-argrim-1122-mapchain-sneaklag* (mod acwaits3-1122): the charged map chain with the server's sneak lag on. Every one
     * of the chain's uses must be an etherwarp (none an Instant Transmission, none judged unsneaked); with an act, his action
     * lands in the chain's ticks as in mapchain-same-*. His own USE is his own transmission, so that row checks the rest only.
     */
    private static void caseMapChainSneakLag(Session c, dev.testkit.gametest.SameTick.Act act) {
        session.hx().call("dungeon.sneakLag", "on", true);
        try {
            JsonObject before = stats();
            try {
                caseMapChain(c, true, act);
            } finally {
                println(String.format(Locale.ROOT, "sneak lag %s: uses judged unsneaked %d, transmissions %d",
                        act == null ? "alone" : "same-" + act, delta(before, "sneakLagMisses"), delta(before, "transmissions")));
            }
            int warps = delta(before, "etherwarps");
            int tm = delta(before, "transmissions");
            int missed = delta(before, "sneakLagMisses");
            String line = String.format(Locale.ROOT, "sneak lag %s: server etherwarps %d, transmissions %d, uses judged unsneaked %d",
                    act == null ? "alone" : "same-" + act, warps, tm, missed);
            println(line);
            c.note(line);
            if (act != dev.testkit.gametest.SameTick.Act.USE) {
                check(missed == 0 && tm == 0, line + ": a chain use went out before the server had heard the sneak");
            }
            // On the wire: the sneak went out in its own input packet ticks before the first use (his own USE row's first
            // use may be his, his CLICK row sends none).
            if (act != dev.testkit.gametest.SameTick.Act.USE && act != dev.testkit.gametest.SameTick.Act.CLICK) {
                List<dev.testkit.harness.WireCapture.Sent> wire = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.Sent input = null;
                dev.testkit.harness.WireCapture.Sent use = null;
                for (dev.testkit.harness.WireCapture.Sent s : wire) {
                    if (s.type().equals("minecraft:use_item")) {
                        use = s;
                        break;
                    }
                    if (s.type().equals("minecraft:player_input")) {
                        input = s;
                    }
                }
                long leadMs = input == null || use == null ? -1 : (use.nanos() - input.nanos()) / 1_000_000L;
                String wl = String.format(Locale.ROOT, "sneak lag %s: wire input before the first use %s, %d ms ahead",
                        act == null ? "alone" : "same-" + act, input == null ? "none" : input.text(), leadMs);
                println(wl);
                check(use != null && input != null && input.text().contains("shift=true") && leadMs >= 90,
                        wl + ": the sneak did not go out ticks before the first use");
            }
            // His CLICK opens his inventory and the path stops there by design; his USE with the AOTV in hand is his own warp
            // that moves him off the path (as mapchain-same-use, which checks no landing either); every other row lands the
            // whole chain.
            if (act != dev.testkit.gametest.SameTick.Act.CLICK && act != dev.testkit.gametest.SameTick.Act.USE) {
                check(warps == ArChainMeasure.CHAIN.length, line + ": expected " + ArChainMeasure.CHAIN.length + " etherwarps");
            }
        } finally {
            session.hx().call("dungeon.sneakLag", "on", false);
        }
    }

    /** {@code split}: Multi Warp Mode Tick Split on top of {@code charged} (mod mwtick-1111): each warp in a banked tick. */
    private static void caseMapChain(Session c, boolean charged, dev.testkit.gametest.SameTick.Act act, boolean split) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        String tag = (split ? "split" : charged ? "charged" : "nobank") + (act == null ? "" : " same-" + act);
        dev.testkit.gametest.SameTick st = null;
        try {
            chainSettings(ctx, charged);
            if (split) {
                ctx.runOnClient(mc -> tickSplit(true));
            }
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                Vec3 p = relFeet(ctx, pts[0][0] + 0.5, pts[0][1] + 2.5);
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.2f %.2f %.2f {NoGravity:1b,"
                        + "Invulnerable:1b,Tags:[\"mapchainst\"]}", p.x, p.y, p.z));
            }
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                ctx.runOnClient(mc -> McCompat.setScreen(mc,
                        new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            }
            ctx.waitTicks(10);
            if (unpairedClick) {
                unpairLeverClick(ctx);
            }
            long bank = noCharge || noBlinkMw ? 0 : chargeFull(ctx);
            check(noCharge || noBlinkMw || bank >= 20, tag + ": the bank did not fill: " + bank);
            // The start teleport's kept bank is backed again over 22 still ticks; a path pressed before then waits for it.
            for (int i = 0; !noCharge && !noBlinkMw && i < 60 && !Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE,
                    "shotCovered"))); i++) {
                ctx.waitTicks(1);
            }
            check(noCharge || noBlinkMw || Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(CHARGE, "shotCovered"))),
                    tag + ": the bank was never covered before the path");
            JsonObject before = stats();
            long spent0 = chargeNum(ctx, "spentTicks");
            long chainTp0 = chargeNum(ctx, "teleportBatches");
            long route0 = chargeNumOr0(ctx, "routeAnswers");
            long m = LogTap.mark();
            List<Object> nodes = ctx.computeOnClient(mc -> {
                try {
                    return mapChainNodes(mc, pts, end);
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            });
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                if (act == dev.testkit.gametest.SameTick.Act.USE) {
                    // His use with the AOTV in hand is his own Instant Transmission: four, then the server owns the rest.
                    st.allow(4);
                }
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                c.server().command("execute as " + mcName(ctx) + " at @s run tp @s ~ ~ ~"); // its accept lands in the chain's ticks
            }
            boolean twice = secondChain;
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(CLEAR, "clearPath", new Class<?>[]{List.class, Runnable.class},
                        new Object[]{nodes, null});
                if (twice) { // the same path pressed again in the same tick: the second run replaces the first
                    try {
                        ModUnderTest.staticCall(CLEAR, "clearPath", new Class<?>[]{List.class, Runnable.class},
                                new Object[]{mapChainNodes(mc, pts, end), null});
                    } catch (Exception e) {
                        throw new RuntimeException(e);
                    }
                }
            });
            if (act == dev.testkit.gametest.SameTick.Act.CLICK) {
                // His inventory is open and he clicks in it every tick: a hop on such a tick is GrimAC MultiActionsC (the mod's
                // sneak, his click), so the path waits and then stops (no use goes out).
                ctx.waitTicks(40);
                long held = dev.testkit.harness.WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:use_item"))
                        .count();
                check(held == 0, tag + ": " + held + " warp(s) went out with his inventory open");
                ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            }
            Vec3 landed = act == dev.testkit.gametest.SameTick.Act.CLICK ? null : waitLanded(ctx, end[0], end[1], 300);
            ctx.waitTicks(20);
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            List<dev.testkit.harness.WireCapture.Sent> wire = dev.testkit.harness.WireCapture.snapshot();
            int[] uses = wireBurst(wire, "minecraft:use_item");
            long firstUse = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).mapToLong(
                    dev.testkit.harness.WireCapture.Sent::nanos).min().orElse(0L);
            long lastTp = wire.stream().filter(x -> x.type().equals("minecraft:accept_teleportation")).mapToLong(
                    dev.testkit.harness.WireCapture.Sent::nanos).max().orElse(0L);
            long tpCount = wire.stream().filter(x -> x.type().equals("minecraft:accept_teleportation")).count();
            long spanMs = (lastTp - firstUse) / 1_000_000L;
            int serverWarps = delta(before, "etherwarps");
            long spent = chargeNum(ctx, "spentTicks") - spent0;
            long chainTp = chargeNum(ctx, "teleportBatches") - chainTp0 + chargeNumOr0(ctx, "routeAnswers") - route0;
            int letGo = 0;
            int bankFrom = -1;
            int bankTo = -1;
            int burst = 0;
            java.util.regex.Pattern bp = java.util.regex.Pattern.compile(
                    "\\[Path\\] Charged Chain: (\\d+) warp\\(s\\) sent in one tick (?:from Blink's bank )?\\((\\d+) -> (\\d+) banked\\)");
            for (String l : LogTap.since(m)) {
                letGo += l.contains("teleport hold let go") ? 1 : 0;
                java.util.regex.Matcher bm = bp.matcher(l);
                if (bm.find() && Integer.parseInt(bm.group(1)) > burst) {
                    burst = Integer.parseInt(bm.group(1));
                    bankFrom = Integer.parseInt(bm.group(2));
                    bankTo = Integer.parseInt(bm.group(3));
                }
            }
            List<String> wireProblems = new ArrayList<>();
            String splitLine = split ? "; wire " + ZpewMultiTickTests.splitWire(wire,
                    pts.length, pts.length, wireProblems, tag) : "";
            String line = String.format(Locale.ROOT, "map chain %s: bank %d; wire: %d use(s), at most %d in 50 ms, %d confirm(s), "
                            + "last confirm %d ms after the first use; charged burst %d (bank %d -> %d), %d banked tick(s) spent; "
                            + "server etherwarps %d; old teleport-hold lines %d, confirms sent with their answers %d; landed %s%s", tag, bank,
                    uses[1], uses[0], tpCount, spanMs, burst, bankFrom, bankTo, spent, serverWarps, letGo, chainTp,
                    landed, st == null ? "" : "; same-tick " + st.report()) + splitLine;
            println(line);
            c.note(line);
            check(letGo == 0, tag + ": a teleport hold was let go (" + letGo + "); no confirm is held since blinktp-1111");
            // While his inventory is open the path waits and then stops (the MultiActionsC gate), so CLICK has no chain to count.
            boolean clickAct = act == dev.testkit.gametest.SameTick.Act.CLICK;
            check(clickAct || noCharge || noBlinkMw || chainTp > 0, tag + ": no confirm went at once for the chain (nothing tested)");
            if (clickAct) {
                check(uses[1] == 0, tag + ": " + uses[1] + " use(s) went out while his inventory was open");
            } else if (noBlinkMw) {
                // No Blink: the whole path in one real tick, no banked tick spent (his own USE / TP rows: the server owns them).
                if (act != dev.testkit.gametest.SameTick.Act.USE && act != dev.testkit.gametest.SameTick.Act.TP) {
                    check(uses[0] >= Math.min(pts.length - 1, 10), tag + ": only " + uses[0] + " of the chain's uses went in one 50 ms window");
                }
                check(spent == 0, tag + ": No Blink spent " + spent + " banked tick(s)");
            } else if (noCharge) {
                check(burst == 0 && spent == 0, tag + ": nothing charges but a bank was spent (burst " + burst + ")");
                check(uses[0] <= 2, tag + ": " + uses[0] + " uses in 50 ms with nothing charging");
            } else if (charged && act == dev.testkit.gametest.SameTick.Act.TP) {
                // His teleport's confirm uncovers the bank for about a second: the chain may wait or go one warp a tick.
            } else if (charged && act != dev.testkit.gametest.SameTick.Act.USE) {
                check(uses[0] >= pts.length - 1, tag + ": only " + uses[0] + " of the chain's uses went in one 50 ms window");
                check(burst >= pts.length - 1 && bankFrom - bankTo >= pts.length - 1 && spent >= pts.length - 1,
                        tag + ": the bank was not spent on the chain (burst " + burst + ", bank " + bankFrom + " -> " + bankTo
                                + ", spent " + spent + ")");
            } else if (!charged) {
                check(burst == 0 && spent == 0, tag + ": Charged Chain is off but the bank was spent");
                check(uses[0] <= 2, tag + ": " + uses[0] + " uses in 50 ms with Charged Chain off");
            }
            // His own uses (Act USE) are use_items too: the strict one-warp-a-tick wire count is for the chain alone.
            check(!split || clickAct || act == dev.testkit.gametest.SameTick.Act.USE || wireProblems.isEmpty(),
                    tag + ": " + wireProblems);
            if (act == null || act == dev.testkit.gametest.SameTick.Act.SWAP) {
                check(landed != null, tag + ": the path did not reach its end (at " + relPos(ctx) + ")");
                check(serverWarps == pts.length && uses[1] == pts.length, tag + ": " + uses[1] + " use(s) on the wire, the "
                        + "server made " + serverWarps + " etherwarp(s), expected " + pts.length);
                check(spanMs < 1500, tag + ": the last confirm went " + spanMs + " ms after the first use");
            }
            if (st != null) {
                check(st.done() > 0, tag + ": his action never went in (nothing tested)");
                check(st.playerWindows() > 0, tag + ": his action never reached the wire (" + st.report() + ")");
                // A charged chain sends each warp as a whole spent tick of its own (its own tick end), so his action cannot
                // share a server tick with one; both went out and GrimAC, which fails a flagged case, judges the order.
                check(charged || st.both() > 0, tag + ": no server tick carried both a chain warp and his action (" + st.report() + ")");
                if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                    check(st.playerAfterFeature() == 0, tag + ": his slot went out after a warp in one tick (" + st.report()
                            + ")");
                }
                st = null;
            }
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(CLEAR, "cancel");
                if (split) {
                    tickSplit(false);
                }
                McCompat.setScreen(mc, null);
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
                mc.player.getInventory().setSelectedSlot(3);
            });
            chainSettings(ctx, null);
            c.server().command("kill @e[tag=mapchainst]");
            ctx.waitTicks(5);
        }
    }

    /**
     * 62-argrim-1110-archain-nohold (mod mapchain-1110): the route chain with Charge full and Zero Ping Chain on but Charged
     * Chain off, at 150 ms: one warp a tick, and since mapchain-1110 no landing's confirm waits behind its ping's answer (it
     * held the rest of the chain a second, as on the map). Every warp lands, the last confirm within 1.5 s of the first use.
     */
    private static void caseRouteChainNoHold(Session c, boolean zeroPing) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        try {
            chainSettings(ctx, false);
            // Zero Ping Chain is the Etherwarp tab's Works For: Auto Routes since zpewunify-1111 (no AutoRoutesConfig setter).
            ctx.runOnClient(mc -> arChain(zeroPing, false));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(150));
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
            ctx.waitTicks(3);
            tpRel(ctx, pts[0][0] + 0.5, pts[0][1] + 0.5, relYawTo(pts[0][0], pts[0][1], pts[1][0], pts[1][1]), 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(10);
            long bank = chargeFull(ctx);
            JsonObject before = stats();
            long chainTp0 = chargeNum(ctx, "teleportBatches");
            long route0 = chargeNumOr0(ctx, "routeAnswers");
            long spent0 = chargeNum(ctx, "spentTicks");
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            Vec3 landed = waitLanded(ctx, end[0], end[1], 400);
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            List<dev.testkit.harness.WireCapture.Sent> wire = dev.testkit.harness.WireCapture.snapshot();
            int[] uses = wireBurst(wire, "minecraft:use_item");
            long firstUse = wire.stream().filter(x -> x.type().equals("minecraft:use_item")).mapToLong(
                    dev.testkit.harness.WireCapture.Sent::nanos).min().orElse(0L);
            long lastTp = wire.stream().filter(x -> x.type().equals("minecraft:accept_teleportation")).mapToLong(
                    dev.testkit.harness.WireCapture.Sent::nanos).max().orElse(0L);
            long spanMs = (lastTp - firstUse) / 1_000_000L;
            long chainTp = chargeNum(ctx, "teleportBatches") - chainTp0;
            long routeNow = chargeNumOr0(ctx, "routeAnswers") - route0;
            long spent = chargeNum(ctx, "spentTicks") - spent0;
            int serverWarps = delta(before, "etherwarps");
            String line = String.format(Locale.ROOT, "route %s, Charge on, Charged Chain off: bank %d; wire %d use(s), at most %d "
                            + "in 50 ms, last confirm %d ms after the first use; confirms sent with their answers %d, answers sent "
                            + "at once %d, spent %d; server etherwarps %d; landed %s", zeroPing ? "chain" : "plain", bank, uses[1],
                    uses[0], spanMs, chainTp, routeNow, spent, serverWarps, landed);
            println(line);
            c.note(line);
            check(bank >= 20, "the bank did not fill: " + bank);
            check(landed != null, "the chain did not reach its end (at " + relPos(ctx) + ")");
            check(serverWarps == pts.length, "the server made " + serverWarps + " etherwarps, expected " + pts.length);
            check(chainTp + routeNow > 0, "no answer or confirm went at once for the route (nothing tested)");
            check(spent == 0, "Charged Chain is off but " + spent + " banked tick(s) were spent");
            // a plain route waits for each landing (~2 ticks at 150 ms); a 950 ms hold per warp would take 11 s and more
            long limit = zeroPing ? 1500 : 400L * pts.length;
            check(spanMs < limit, "the last confirm went " + spanMs + " ms after the first use (limit " + limit + ")");
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.Latency.remove();
            });
            chainSettings(ctx, null);
        }
    }

    /** Path nodes across a wall: planned once by the floor planner, the saved warps flown twice. */
    private static void casePath(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        StringBuilder notes = new StringBuilder();
        try {
            int plans0 = plans(ctx);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(4);
            long m = LogTap.mark();
            cmd(ctx, "/ar add path");
            ctx.waitTicks(5);
            tpRel(ctx, 24.5, 10.5, 0f, 0f);
            ctx.waitTicks(4);
            cmd(ctx, "/ar add path");
            boolean planned = waitFor(ctx, 400, () -> logHas(m, "planned by the floor planner"));
            check(planned, "adding the second path node did not plan the pair");
            check(plans(ctx) == plans0 + 1, "planned " + (plans(ctx) - plans0) + " times, expected once");
            JsonObject p1 = fileNodes(ctx).get(0).getAsJsonObject();
            int hops = p1.has("hops") ? p1.getAsJsonArray("hops").size() : 0;
            check(hops >= 2, "the saved path has " + hops + " warp(s) across the wall: " + p1);
            for (int run = 1; run <= 2; run++) {
                JsonObject before = stats();
                startSampling(ctx);
                long mr = LogTap.mark();
                walkOnto(ctx, 4.5, 20.5, 6, 20);
                Vec3 l = waitLanded(ctx, 24, 10, 200);
                ctx.waitTicks(5);
                List<Sample> s = stopSampling(ctx);
                printTrace("path run " + run, s);
                check(l != null, "replay " + run + " did not land on path #2's block (at " + relPos(ctx) + ")");
                check(useTicks(s).size() == hops, "replay " + run + " sent " + useTicks(s).size() + " warps, saved " + hops);
                check(!logHas(mr, "planning with the Interactive Map"), "replay " + run + " planned again");
                for (Sample x : s) {
                    if (!useTicks(s).isEmpty() && x.tick() >= useTicks(s).get(0).tick()
                            && x.tick() <= useTicks(s).get(useTicks(s).size() - 1).tick()) {
                        check(x.shift(), "shift up between two path warps on tick " + x.tick());
                    }
                }
                check(delta(before, "etherwarps") == hops, "server made " + delta(before, "etherwarps") + " of " + hops);
                notes.append("run ").append(run).append(": ").append(hops).append(" warps; ");
                waitFor(ctx, 60, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
            }
            check(plans(ctx) == plans0 + 1, "a replay ran the planner");
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
        }
        c.note("path: " + notes);
        noteFlags(c, List.of());
    }

    /**
     * 62-argrim-1123-holdreplan (arholds-1123): the pair across the wall is planned and saved, then a 3x3x3 stone cube is
     * set on the middle of its first warp's line. The hop cannot go from its spot, so the rest of the pair is planned again
     * from where he stands and the floor graph's plan flies at once, with no exact proof first ("[Path] exact:" never
     * logged for it). With an act, his right click / hotbar swap lands in the same server tick as a replanned warp's use
     * (WireCapture, both() > 0). GrimAC (default and experimental): nothing.
     */
    private static void caseHoldReplan(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        Map<int[], String> cube = new HashMap<>();
        dev.testkit.gametest.SameTick st = null;
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(4);
            long m = LogTap.mark();
            cmd(ctx, "/ar add path");
            ctx.waitTicks(5);
            tpRel(ctx, 24.5, 10.5, 0f, 0f);
            ctx.waitTicks(4);
            cmd(ctx, "/ar add path");
            check(waitFor(ctx, 400, () -> logHas(m, "planned by the floor planner")), "the pair was never planned");
            JsonObject p1 = fileNodes(ctx).get(0).getAsJsonObject();
            check(p1.has("hops") && p1.getAsJsonArray("hops").size() >= 1, "premise: no saved warps " + p1);
            String[] h = p1.getAsJsonArray("hops").get(0).getAsString().trim().split(" +");
            double ex = Double.parseDouble(h[0]);
            double ey = Double.parseDouble(h[1]) + 1.54;
            double ez = Double.parseDouble(h[2]);
            double tx = Integer.parseInt(h[5]) + 0.5;
            double ty = Integer.parseInt(h[6]) + 1.0;
            double tz = Integer.parseInt(h[7]) + 0.5;
            double len = Math.sqrt((tx - ex) * (tx - ex) + (ty - ey) * (ty - ey) + (tz - ez) * (tz - ez));
            check(len >= 7, "premise: the first saved warp is " + len + " blocks - too short to block in the middle");
            int cx = (int) Math.floor((ex + tx) / 2);
            int cy = (int) Math.floor((ey + ty) / 2);
            int cz = (int) Math.floor((ez + tz) / 2);
            for (int x = cx - 1; x <= cx + 1; x++) {
                for (int y = cy - 1; y <= cy + 1; y++) {
                    for (int z = cz - 1; z <= cz + 1; z++) {
                        cube.put(new int[]{x, y, z}, "minecraft:stone");
                    }
                }
            }
            setBlocks(ctx, cube);
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            JsonObject before = stats();
            startSampling(ctx);
            long mr = LogTap.mark();
            boolean flew = false;
            Vec3 landed = null;
            // His action starts once the hop is held (a use with the AOTV during the walk-on would be his own warp and
            // spend the case before the route acts); up to 3 flights until a server tick carries both.
            boolean swap = act == dev.testkit.gametest.SameTick.Act.SWAP;
            for (int attempt = 1; attempt <= 3; attempt++) {
                if (attempt > 1) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                            new Object[]{"test"}));
                    ctx.waitTicks(10);
                }
                long ma = LogTap.mark();
                walkOnto(ctx, 4.5, 20.5, 6, 20);
                if (act != null) {
                    waitFor(ctx, 20, () -> logHas(ma, "no look from here lands on") || logHas(ma, "planning the rest"));
                    if (st == null) {
                        st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                    }
                    if (act == dev.testkit.gametest.SameTick.Act.USE) {
                        st.allow(4);   // his use with the AOTV in hand is his own warp: a few round the route's
                    } else {
                        st.allow(-1);
                    }
                }
                flew = waitFor(ctx, 200, () -> logHas(ma, "new warp(s) from here instead"));
                landed = act == dev.testkit.gametest.SameTick.Act.USE ? null : waitLanded(ctx, 24, 10, 200);
                ctx.waitTicks(10);
                if (st != null) {
                    st.allow(0);
                }
                if (act == null || swap || st.both() > 0) {
                    break;
                }
            }
            ctx.waitTicks(10);
            // SameTick's tap sits on top of UseRotationWatch's: closed first, or its close puts back a dead watch tap
            // that the next case's watch chains to itself (StackOverflowError, 2026-11-23).
            dev.testkit.gametest.SameTick s2 = st;
            st = null;
            if (s2 != null) {
                ctx.runOnClient(mc -> s2.close());
            }
            List<Sample> sm = stopSampling(ctx);
            String rep = "";
            if (s2 != null) {
                rep = s2.report();
                check(s2.done() > 0 && s2.playerWindows() > 0 && s2.featureWindows() > 0, act
                        + ": his action or the route's use never reached the wire - nothing tested (" + rep + ")");
                if (swap) {
                    // His scroll (END of tick N) would go out from vanilla's gameMode.tick in tick N+1, the route's use
                    // tick; the route selects the AOTV first in that tick, so his slot never reaches the wire there
                    // (SHARED stays 0 unless he scrolled onto the AOTV). Proof the two met: his item was in hand at the
                    // send, the route swapped back before its use, and nothing of his went out after it.
                    long over = LogTap.since(mr).stream().filter(l -> l.contains("in hand at the send - selecting")).count();
                    check(s2.both() > 0 || over > 0, "SWAP: his scroll never met a route use (" + rep + ")");
                    check(s2.playerAfterFeature() == 0, "SWAP: his slot went out after a route use in its tick (" + rep + ")");
                } else {
                    check(s2.both() > 0, act + ": no server tick carried both his " + act + " and a route use (" + rep + ")");
                }
            }
            String proof = LogTap.since(mr).stream().filter(l -> l.contains("[Path] exact:")).findFirst().orElse(null);
            println(c.name() + ": replanned " + flew + ", landed " + (landed != null) + ", uses " + useTicks(sm).size()
                    + ", server etherwarps " + delta(before, "etherwarps") + ", proof " + proof + " " + rep);
            check(logHas(mr, "planning the rest of node #1's pair again"), "premise: the blocked hop was not planned again");
            check(flew, "the replanned warps never flew");
            check(proof == null, "the replan waited for an exact proof: " + proof);
            check(act == dev.testkit.gametest.SameTick.Act.USE || landed != null,
                    "the replanned flight did not land on #2 (at " + relPos(ctx) + ")");
            check(delta(before, "etherwarps") >= 1, "the server made no etherwarp - nothing flew");
            c.note("holdreplan " + act + ": " + useTicks(sm).size() + " use(s) " + rep);
            noteFlags(c, sm);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
            if (!cube.isEmpty()) {
                Map<int[], String> air = new HashMap<>();
                cube.keySet().forEach(k -> air.put(k, "minecraft:air"));
                setBlocks(ctx, air);
            }
        }
    }

    /**
     * 62-argrim-1202-unseen* (arstall-1202, his Supertall #16 on 2026-12-01: 41 ticks stepping back and 44 held, because the
     * server never sent one chunk): a start ew node (5,6) -> (25,6) whose line crosses a chunk the client is made to forget
     * ({@code stand}: the chunk he stands in). The saved look must go from its spot: at most 6 ticks from standing there to the
     * use, the server's etherwarp onto (25,6), never "no look from here lands on". {@code again}: a second warp back over the
     * chunk, sent on the landing. GrimAC: nothing.
     */
    private static void caseUnseenChunk(Session c, dev.testkit.gametest.SameTick.Act act, boolean again, boolean stand) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        dev.testkit.gametest.SameTick st = null;
        List<net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket> saved = new ArrayList<>();
        boolean kept = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(
                "com.killer560.hub.livemap.LiveMapConfig"), "isKeepChunksLoaded", new Class<?>[]{}, new Object[]{}));
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff("com.killer560.hub.chunkcache.ChunkCacheConfig", "setEnabled");
                ModUnderTest.turnOff("com.killer560.hub.livemap.LiveMapConfig", "setKeepChunksLoaded");
            });
            writeRoute(ctx, again ? List.of(ew(5, 6, 25, 6, true), ew(25, 6, 5, 12, false)) : List.of(ew(5, 6, 25, 6, true)));
            tpRel(ctx, 15.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            // World spots, read before the chunk goes: the room's clay may be in it, and the frame with it.
            Vec3[] at3 = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return new Vec3[]{Vec3.atBottomCenterOf(real(frame, 5, F, 6)), Vec3.atBottomCenterOf(real(frame, 25, F, 6)),
                        Vec3.atBottomCenterOf(real(frame, 5, F, 12))};
            });
            Vec3 spot = at3[0];
            String premise = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                BlockPos from = real(frame, 5, F, 6);
                BlockPos mid = real(frame, stand ? 5 : 15, F, 6);
                BlockPos to = real(frame, 25, F, 6);
                int cx = mid.getX() >> 4;
                int cz = mid.getZ() >> 4;
                if (to.getX() >> 4 == cx && to.getZ() >> 4 == cz || !stand && from.getX() >> 4 == cx && from.getZ() >> 4 == cz) {
                    return "the line " + from + " -> " + to + " has no chunk of its own between";
                }
                saved.add(new net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket(mc.level.getChunk(cx, cz),
                        mc.level.getLightEngine(), null, null));
                mc.getConnection().handleForgetLevelChunk(new net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket(
                        new net.minecraft.world.level.ChunkPos(cx, cz)));
                return (Boolean) ModUnderTest.staticCall("com.killer560.hub.util.ClientChunks", "isLoaded",
                        new Class<?>[]{net.minecraft.world.level.Level.class, int.class, int.class}, new Object[]{mc.level, cx, cz})
                        ? "the client still has chunk " + cx + "," + cz : null;
            });
            check(premise == null, "premise: " + premise);
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                double[] z = ctx.computeOnClient(mc -> {
                    Vec3 t = at3[2].subtract(spot).normalize().scale(1.8).add(spot);
                    return new double[]{t.x, t.y, t.z};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                ctx.waitTicks(5);
            }
            JsonObject before = stats();
            if (act != null) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 7, 8)
                            // His use with the AOTV before the route's own is his own warp: from the sneak's tick on.
                            .armedBy(() -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")
                                    && (act != dev.testkit.gametest.SameTick.Act.USE || mc.player.getLastSentInput().shift()));
                    // His use: the two ticks of the sneak's way to the server and the route's own use tick.
                    t.allow(act == dev.testkit.gametest.SameTick.Act.USE ? 3 : act == dev.testkit.gametest.SameTick.Act.SWAP ? 2
                            : act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK ? 8 : 4);
                    return t;
                });
            }
            if (stand) {
                c.server().command("attribute @p minecraft:gravity base set 0");
                ctx.waitTicks(5);
            }
            startSampling(ctx);
            long mark = LogTap.mark();
            tpRelNow(ctx, 5.5, 6.5, 0f, 0f);
            waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(spot) < 0.5));
            Vec3 first = ctx.computeOnClient(mc -> mc.player.position());
            boolean landed = waitFor(ctx, 120, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(at3[1]) < 0.6));
            boolean back = again && waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(at3[2]) < 0.6));
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            printTrace(c.name(), s);
            int at = -1;
            int use = -1;
            for (Sample x : s) {
                if (at < 0 && x.pos().distanceTo(spot) < 0.5) {
                    at = x.tick();
                }
                if (at >= 0 && use < 0 && x.out().contains("use_item")) {
                    use = x.tick();
                }
            }
            int warps = delta(before, "etherwarps");
            boolean held = logHas(mark, "no look from");
            boolean unseen = logHas(mark, "crosses a chunk this client was never sent");
            c.note("unseen chunk" + (stand ? " under him" : "") + ": use " + (use < 0 ? "never" : (use - at) + " tick(s)")
                    + " after he stood on the spot, server etherwarps " + warps + ", from " + first + " landed " + landed + " at "
                    + ctx.computeOnClient(mc -> mc.player.position()) + " (spots " + List.of(at3) + ")"
                    + (again ? ", second warp landed " + back : "") + ", held " + held);
            check(at >= 0, "premise: he never stood on the node");
            check(unseen && use >= 0 && !held, "the warp over the missing chunk was held (use "
                    + (use < 0 ? "never sent" : (use - at) + " ticks after") + ")");
            if (act == null || act == dev.testkit.gametest.SameTick.Act.TP) {
                check(use - at <= 6, "the use took " + (use - at) + " ticks");
                check(landed, "the warp never landed on (25,6)");
                check(warps >= (again ? 2 : 1), "server etherwarps " + warps);
                check(!again || back, "the second warp never landed on (5,12)");
            }
            if (act != null) {
                dev.testkit.gametest.SameTick j = st;
                st = null;
                long over = LogTap.since(mark).stream().filter(l -> l.contains("in hand at the send - selecting")).count();
                if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                    // His scroll is overwritten by the route's own select ahead of its use (62-argrim-1123-holdreplan-same-swap).
                    check(j.both() > 0 || over > 0, "SWAP: his scroll never met the route's use (" + j.report() + ")");
                    check(j.playerAfterFeature() == 0, "SWAP: his slot went out after the use in its tick (" + j.report() + ")");
                }
                // His attack and his inventory hold the warp for their own ticks: apart from it by design.
                if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    // Inventory Walk sends his held clicks a tick later itself, so they are read off the wire, not by injection.
                    ctx.runOnClient(mc -> j.close());
                    int useAt = use;
                    int from = at;
                    long clicks = s.stream().filter(x -> x.tick() >= from && x.tick() < useAt && x.out().contains("container_click")).count();
                    long shared = s.stream().filter(x -> x.out().contains("container_click") && x.out().contains("use_item")).count();
                    c.note(c.name() + " ticks with his menu clicks before the use " + clicks + ", shared with it " + shared + " (" + j.report() + ")");
                    check(j.done() > 0 && clicks > 0 && j.featureWindows() > 0, "OPEN_CLICK: nothing tested (" + j.report() + ")");
                    check(shared == 0, "OPEN_CLICK: the warp went out in the tick of his menu click");
                    check(landed, "OPEN_CLICK: the warp never landed on (25,6)");
                } else {
                    dev.testkit.gametest.SameTick.judge(c, j, c.name(), switch (act) {
                        case USE, TP -> dev.testkit.gametest.SameTick.Expect.SHARE;
                        case SWAP -> dev.testkit.gametest.SameTick.Expect.HELD;
                        default -> dev.testkit.gametest.SameTick.Expect.ACTED;
                    });
                }
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            ctx.runOnClient(mc -> {
                if (open != null) {
                    open.close();
                }
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                saved.forEach(k -> mc.getConnection().handleLevelChunkWithLight(k));
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setKeepChunksLoaded", kept);
            });
            c.server().command("kill @e[tag=sametick]");
            c.server().command("attribute @p minecraft:gravity base reset");
            ctx.waitTicks(5);
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1125-heldclick (arstuck-1125): a start ew node (6,6) -> (14,6) with a stone at (10,F,6) set in its line
     * after it was written, so the aim check holds the warp ("no look from here lands on", sneak down) and the chat line
     * says a left click sends it. His real left click is taken from vanilla in its own tick and the warp's use goes in
     * that tick: one use_item at least, no player_action, no swing of its own (his 2026-11-25 clicks went out as Dungeon
     * Breaker digs and the warp stayed held). GrimAC (default and experimental): nothing.
     */
    private static void caseHeldClick(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Map<int[], String> cap = new HashMap<>();
        try {
            writeRoute(ctx, List.of(ew(6, 6, 14, 6, true)));
            cap.put(new int[]{10, F, 6}, "minecraft:stone");
            setBlocks(ctx, cap);
            tpRel(ctx, 6.5, 2.5 + 1, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
            ctx.waitTicks(10);
            long mr = LogTap.mark();
            tpRel(ctx, 6.5, 6.5, relYawTo(6, 6, 14, 6), pitchTo(6, 6, 14, 6));
            ctx.waitTicks(40);
            check(logHas(mr, "no look from here lands on") && ctx.computeOnClient(mc -> (Boolean)
                    ModUnderTest.staticCall(EXECUTOR, "isRunning")), "premise: the warp was not held by the aim check");
            JsonObject before = stats();
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            long mk = LogTap.mark();
            ctx.getInput().holdKey(o -> o.keyAttack);
            ctx.waitTicks(2);
            ctx.getInput().releaseKey(o -> o.keyAttack);
            ctx.waitTicks(15);
            List<Sample> s = stopSampling(ctx);
            printTrace(c.name(), s);
            int stray = 0;
            for (Sample x : s) {
                stray += (int) Math.max(0, x.out().stream().filter(dev.testkit.compat.McPackets.swingId()::equals).count()
                        - x.out().stream().filter("use_item"::equals).count());
            }
            println(c.name() + ": released " + logHas(mk, "released its wait") + ", uses " + useTicks(s).size()
                    + ", player_action " + count(s, "player_action") + ", stray swings " + stray + ", server etherwarps "
                    + delta(before, "etherwarps"));
            check(logHas(mk, "Left click on node #1 ETHERWARP: released its wait"), "his left click did not send the held warp");
            check(!logHas(mk, "your attack goes out this tick"), "his left click was handed to vanilla as an attack");
            check(useTicks(s).size() >= 1 && delta(before, "etherwarps") >= 1, "no etherwarp went out after his click");
            check(count(s, "player_action") == 0, "his click still sent " + count(s, "player_action") + " player_action");
            check(stray == 0, "his click still sent " + stray + " swing(s) of its own");
            c.note("heldclick: " + useTicks(s).size() + " use(s), 0 player_action, 0 stray swing");
            noteFlags(c, s);
            check(c.scenario().flags().isEmpty(), "GrimAC flagged: " + c.scenario().flags());
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true);
            });
            if (!cap.isEmpty()) {
                Map<int[], String> air = new HashMap<>();
                cap.keySet().forEach(k -> air.put(k, "minecraft:air"));
                setBlocks(ctx, air);
            }
        }
    }

    /** Legit mode: the camera turns for each action. An etherwarp, then a use node clicking a lever with the AOTV. */
    private static void caseLegit(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        setBlocks(ctx, Map.of(new int[]{13, F, 6}, "minecraft:lever[face=floor,facing=east,powered=false]"));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", true));
        try {
            // A short, steep warp: legit mode fires once the humanized turn is within 1 degree, and on a long shallow
            // warp 1 degree of pitch is a block of landing (measured: 8 blocks at 9 degrees landed one short).
            JsonObject use = node("USE_ITEM", 10, 6, -90f, (float) Math.toDegrees(Math.atan2(1.62 - 0.15, 3.0)));
            use.addProperty("item", "ASPECT_OF_THE_VOID");
            writeRoute(ctx, List.of(ew(6, 6, 10, 6, true), use));
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            warpOnto(ctx, 6.5, 10.5, 6, 6);
            boolean done = waitFor(ctx, 200, () -> logHas(m, "complete") || logHas(m, "Stopped"));
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            printTrace("legit", s);
            String lever = String.valueOf(blockState(ctx, 13, F, 6));
            check(done && logHas(m, "complete"), "the legit route did not complete");
            check(waitLanded(ctx, 10, 6, 5) != null, "the legit etherwarp did not land on (10,6), at " + relPos(ctx));
            check(lever.contains("powered=true"), "the use node did not flip the lever: " + lever);
            check(delta(before, "etherwarps") == 2 && delta(before, "transmissions") == 0,
                    "server abilities: " + stats() + " vs " + before + " (the lever click must not transmit)");
            c.note("legit: camera-turned etherwarp landed, use node with the AOTV flipped the lever (block won), "
                    + count(s, "use_item_on") + " use_item_on, " + count(s, "use_item") + " use_item");
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setLegitMode", false));
        }
    }

    /**
     * 62-argrim-1129-usenode* / handnode* (mod ar-useorder-1129): a route USE_ITEM node walked onto, an ender pearl's use
     * ({@code hand} false) or an empty-hand lever click, with a mob in his crosshair. {@code attack}: his left click is
     * queued for every tick from a step before the node until the route's use is on the wire or the route says it waited
     * for his attack, so one lands in the node's firing tick. A use (or block click) followed by his attack in one server
     * tick is experimental GrimAC PacketOrderI, so the node must let his attack go and send its use the very next tick:
     * the wire must show both, never in one tick, the use one tick after his last attack. Without {@code attack} the
     * node must act in its firing tick (no tick added when he does not click).
     */
    private static void caseUseNodeAttack(Session c, boolean hand, boolean attack) {
        ClientGameTestContext ctx = c.ctx();
        String label = (hand ? "handnode" : "usenode") + (attack ? " ATTACK" : "");
        trapRoom(ctx, false);
        resetRoutes(ctx);
        arena(ctx, false);
        int nx = hand ? 10 : 6;
        int nz = hand ? 14 : 6;
        dev.testkit.gametest.SameTick st = null;
        try {
            JsonObject use;
            if (hand) {
                setBlocks(ctx, Map.of(new int[]{14, F + 1, 14}, "minecraft:stone",
                        new int[]{13, F + 1, 14}, "minecraft:lever[face=wall,facing=west,powered=false]"));
                use = node("USE_ITEM", nx, nz, -90f, 0f);
            } else {
                c.server().command("effect give @a minecraft:resistance 60 4 true");   // a pearl's landing costs health
                session.hx().call("give", "slot", 5, "count", 16, "stack", "minecraft:ender_pearl[custom_data={id:\"ENDER_PEARL\"}]");
                use = node("USE_ITEM", nx, nz, 0f, 20f);
                use.addProperty("item", "ENDER_PEARL");
            }
            use.addProperty("start", true);
            writeRoute(ctx, List.of(use));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            // he walks in along the node's own look, so one mob 1.6 past the node is under his crosshair before and after
            double fx = hand ? 7.5 : 6.5;
            double fz = hand ? 14.5 : 4.2;
            tpRel(ctx, fx, fz, hand ? -90f : 0f, 0f);
            ctx.waitTicks(6);
            if (attack) {
                double[] z = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 a = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                            new Object[]{frame, hand ? new Vec3(12.1, F, 14.5) : new Vec3(6.5, F, 8.1)});
                    return new double[]{a.x, a.y, a.z};
                });
                c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f"
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}", z[0], z[1], z[2]));
                ctx.waitTicks(5);
            }
            long mark = LogTap.mark();
            if (attack) {
                Vec3 nodeAt = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                            new Object[]{frame, new Vec3(nx + 0.5, F, nz + 0.5)});
                });
                java.util.concurrent.atomic.AtomicBoolean used = new java.util.concurrent.atomic.AtomicBoolean();
                // His first click when he is a step from the node, then one every tick until the node's use is out or the
                // route has said it let his attack go first (a real click, not a held autoclicker).
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(dev.testkit.gametest.SameTick.Act.ATTACK,
                                Integer.MAX_VALUE, p -> {
                                    boolean u = p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                            || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
                                    if (u) used.set(true);
                                    return u;
                                }, 7, 8)
                        .armedBy(() -> Math.hypot(mc.player.getX() - nodeAt.x, mc.player.getZ() - nodeAt.z) < 1.0)
                        .forceWhen(() -> !used.get() && !logHas(mark, "your attack goes out this tick - the use goes after")));
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            walkOnto(ctx, fx, fz, nx, nz);
            boolean acted = waitFor(ctx, 80, () -> logHas(mark, "USE_ITEM acted "));
            ctx.waitTicks(hand ? 10 : 30);   // the pearl's flight
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            // GrimAC's ticks on the wire: which carried the route's use, which his attack
            int tick = 0;
            int useTick = -1;
            int lastAttackBeforeUse = -1;
            int attacks = 0;
            int shared = 0;
            boolean useNow = false;
            boolean attackNow = false;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                String ty = x.type();
                if (ty.contains("client_tick_end")) {
                    shared += useNow && attackNow ? 1 : 0;
                    useNow = false;
                    attackNow = false;
                    tick++;
                } else if (ty.equals("minecraft:use_item") || ty.equals("minecraft:use_item_on")) {
                    useTick = useTick < 0 ? tick : useTick;
                    useNow = true;
                } else if (ty.contains("attack") || ty.equals("minecraft:interact")) {
                    attacks++;
                    attackNow = true;
                    lastAttackBeforeUse = useTick < 0 ? tick : lastAttackBeforeUse;
                }
            }
            String actedLine = LogTap.since(mark).stream().filter(l -> l.contains("USE_ITEM acted ")).findFirst().orElse("-");
            String what = label + ": use on wire tick " + useTick + ", his attacks " + attacks + " (last before the use on tick "
                    + lastAttackBeforeUse + "), ticks carrying both " + shared + ", " + actedLine.substring(Math.max(0,
                    actedLine.indexOf("Node #")));
            c.note(what);
            println(what);
            noteFlags(c, s);   // GrimAC's lines first, so a flagged origin run shows them beside the wire
            check(acted && useTick >= 0, label + ": the node's use never went out on the wire");
            if (hand) {
                check(String.valueOf(blockState(ctx, 13, F + 1, 14)).contains("powered=true"), label + ": the lever was not flipped");
            }
            if (!attack) {
                check(actedLine.contains("acted 0 tick(s) after firing"), label + ": the node did not act in its firing tick ("
                        + actedLine + ")");
                return;
            }
            check(attacks > 0 && lastAttackBeforeUse >= 0, label + ": no attack of his on the wire before the use (nothing tested)");
            check(shared == 0, label + ": his attack and the route's use went out in one server tick x" + shared);
            check(useTick == lastAttackBeforeUse + 1, label + ": the use went on tick " + useTick + ", want the tick after his "
                    + "attack (" + lastAttackBeforeUse + ")");
            check(logHas(mark, "your attack goes out this tick - the use goes after"), label + ": the node never waited for his attack");
            dev.testkit.gametest.SameTick.judge(c, st, label, dev.testkit.gametest.SameTick.Expect.APART);
            st = null;
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.stop());
            if (attack) {
                c.server().command("kill @e[tag=sametick]");
            }
            if (hand) {
                setBlocks(ctx, Map.of(new int[]{14, F + 1, 14}, "minecraft:air", new int[]{13, F + 1, 14}, "minecraft:air"));
            }
            resetRoutes(ctx);
        }
    }

    /** Empty-hand use nodes (no item): a lever and a chest clicked by hand along the node's look, body aimed. */
    private static void caseHand(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        // A lever on a wall at eye height and a chest hit on its side: aims that land on them from anywhere in the
        // node's ring along the approach (walked in, a node fires at the ring's edge, not its center).
        setBlocks(ctx, Map.of(new int[]{14, F + 1, 14}, "minecraft:stone",
                new int[]{13, F + 1, 14}, "minecraft:lever[face=wall,facing=west,powered=false]",
                new int[]{13, F, 18}, "minecraft:chest"));
        JsonObject lever = node("USE_ITEM", 10, 14, -90f, 0f);
        lever.addProperty("start", true);
        writeRoute(ctx, List.of(lever));
        long m = LogTap.mark();
        startSampling(ctx);
        walkOnto(ctx, 7.5, 14.5, 10, 14);
        boolean flipped = waitFor(ctx, 40, () -> String.valueOf(blockState(ctx, 13, F + 1, 14)).contains("powered=true"));
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        printTrace("hand lever", s);
        check(flipped, "the empty-hand node did not flip the lever: " + blockState(ctx, 13, F + 1, 14));
        check(logHas(m, "empty hand: clicked"), "no empty-hand click in the log");
        check(count(s, "use_item_on") == 1 && count(s, "use_item") == 0, "lever: " + count(s, "use_item_on")
                + " use_item_on / " + count(s, "use_item") + " use_item, expected 1 / 0");
        // ---- a chest the same way ----
        JsonObject chest = node("USE_ITEM", 10, 18, -90f, 20f);
        chest.addProperty("start", true);
        writeRoute(ctx, List.of(chest));
        startSampling(ctx);
        walkOnto(ctx, 7.5, 18.5, 10, 18);
        boolean opened = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(5);
        List<Sample> s2 = stopSampling(ctx);
        printTrace("hand chest", s2);
        check(opened, "the empty-hand node did not open the chest");
        c.note("hand: lever flipped and chest opened by empty-hand use nodes, one use_item_on each, no use_item");
        noteFlags(c, s2);
    }

    /**
     * 62-argrim-1016-auraawait (killer560, 2026-10-16: "never have secret aura grab secrets while it is auto routing unless
     * it is on an await node"). Secret Aura on. Pass 1: a WALK start node sprints him past a floor lever 1.5 blocks to the
     * side, onto an UNSNEAK node out of the lever's reach: no use_item_on, the lever stays off. Pass 2: a WALK start node
     * with await:1 beside another lever, the aura switched on once the node waits: it flips the lever, the await is met,
     * the walk goes on and the route completes. GrimAC must say nothing about either.
     */
    private static void caseAuraAwait(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        setBlocks(ctx, Map.of(new int[]{16, F, 12}, "minecraft:lever[face=floor,facing=north,powered=false]",
                new int[]{6, F, 11}, "minecraft:lever[face=floor,facing=north,powered=false]"));
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(cheat);
            ModUnderTest.set(cfg, "setAuraLevers", true);
            ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
            ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
        });
        try {
            // ---- pass 1: a non-await stretch ----
            JsonObject w1 = node("WALK", 14, 6, 0f, 0f);
            w1.addProperty("start", true);
            writeRoute(ctx, List.of(w1, node("UNSNEAK", 14, 22, 0f, 0f)));
            long m1 = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 14.5, 4.5, 14, 6);
            boolean done1 = waitFor(ctx, 100, () -> logHas(m1, "\" complete") || logHas(m1, "Stopped"));
            ctx.waitTicks(10);
            List<Sample> s1 = stopSampling(ctx);
            boolean leverA = String.valueOf(blockState(ctx, 16, F, 12)).contains("powered=true");
            int clicks1 = count(s1, "use_item_on");
            Vec3 end1 = relPos(ctx);
            println(String.format(Locale.ROOT, "auraawait pass 1: complete %s, end z %.2f, use_item_on %d, lever on %s",
                    logHas(m1, "\" complete"), end1.z, clicks1, leverA));
            check(done1 && logHas(m1, "\" complete"), "pass 1: the walk route did not run to its end");
            check(end1.z > 20, "pass 1: the walk did not take him past the lever (ended at " + end1 + ")");
            check(clicks1 == 0 && !leverA, "pass 1: Secret Aura clicked during a non-await node (" + clicks1
                    + " use_item_on, lever on " + leverA + ")");
            noteFlags(c, s1);

            // ---- pass 2: an await node ----
            ctx.runOnClient(mc -> ModUnderTest.turnOff(cheat, "setSecretAuraEnabled"));
            JsonObject w2 = node("WALK", 8, 10, 0f, 0f);
            w2.addProperty("start", true);
            w2.addProperty("awaitEnabled", true);
            w2.addProperty("await", "SECRET");
            w2.addProperty("amount", 1);
            writeRoute(ctx, List.of(w2, node("UNSNEAK", 8, 22, 0f, 0f)));
            long m2 = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 8.5, 7.5, 8, 10);
            ctx.waitTicks(5);
            boolean waiting = !logHas(m2, "secrets met")
                    && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(cheat), "setSecretAuraEnabled", true));
            boolean met = waitFor(ctx, 80, () -> logHas(m2, "secrets met"));
            boolean done2 = waitFor(ctx, 100, () -> logHas(m2, "\" complete") || logHas(m2, "Stopped"));
            ctx.waitTicks(5);
            List<Sample> s2 = stopSampling(ctx);
            boolean leverB = String.valueOf(blockState(ctx, 6, F, 11)).contains("powered=true");
            int clicks2 = count(s2, "use_item_on");
            println("auraawait pass 2: waiting " + waiting + ", met " + met + ", complete " + logHas(m2, "\" complete")
                    + ", use_item_on " + clicks2 + ", lever on " + leverB);
            check(waiting, "pass 2: the await node was not waiting before the aura went on");
            check(leverB && clicks2 >= 1, "pass 2: Secret Aura did not flip the lever on the await node (" + clicks2
                    + " use_item_on)");
            check(met, "pass 2: the await was not met by the aura's lever");
            check(done2 && logHas(m2, "\" complete"), "pass 2: the route did not go on to its end after the await");
            c.note("auraawait: non-await walk past a lever 0 use_item_on; await node " + clicks2
                    + " use_item_on, lever flipped, await met, route complete");
            noteFlags(c, s2);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.turnOff(cheat, "setSecretAuraEnabled"));
            resetRoutes(ctx);
        }
    }

    /**
     * arhandback2-1116, with the real Secret Aura: an await etherwarp start node (look +x) waits on a floor lever behind him
     * (8, F, 8). The aura turns the body to it, clicks it (that meets the await in its own tick) and gives the body back to his
     * view (pitch 55, the floor ahead) the tick after. {@code stick}: he holds a stick, so the warp must swap to the AOTV on the
     * hand-back tick and turn there (a lost tick behind the unpaired click was item A). Else he holds the AOTV, and the tick
     * after the click carries a PacketOrderE window: the old blanket hold stopped the whole warp step there (item B). Measured
     * on the wire from the aura's use_item_on to the warp's use_item: at most 2 ticks (the old jar: 3).
     * With {@code act} his own action goes into those ticks ({@link dev.testkit.gametest.SameTick}); then the warp must still
     * land, the aura and his action must reach the wire (in one server tick but for ATTACK, which ActionGate keeps apart), and
     * GrimAC stays silent.
     */
    /** tl1127-await-confirm: {@link #caseAuraHandBack} ordere, judged on the click-gap tick and on the wire order. */
    private static void caseAwaitSneak(Session c) {
        awaitSneakCase = true;
        try {
            caseAuraHandBack(c, false, null);
        } finally {
            awaitSneakCase = false;
        }
    }

    private static boolean awaitSneakCase;

    /** {@link #caseAwaitClick} with its click due the tick after the landing's; {@code warped}: he comes by a route warp. */
    private static void awaitLook(boolean warped, Runnable body) {
        // By a warp the route sees the landing in the first client tick after the teleport accept, turns the body in that tick
        // and clicks the next (a look moved in the click's own tick is BadPacketsJ): 2 after the accept is the floor, and the
        // turn must be in the very first client tick (checked below). Without a warp the node was already waiting: 1.
        awaitClickMax = warped ? 2 : 1;
        awaitWarped = warped;
        try {
            body.run();
        } finally {
            awaitClickMax = 3;
            awaitWarped = false;
        }
    }

    private static int awaitClickMax = 3;
    private static boolean awaitWarped;

    /**
     * ar-confirm-1129 (his 16 Auto Clear runs of 2026-11-29: 330 of 436 await clicks went 3-4 ticks after the landing, 2 of
     * them Secret Aura's fixed in-range Click Cooldown). Secret Aura is ON before he lands on the await node, as in a run,
     * and the lever only comes into its range with the landing. Click Cooldown is 250 ms here (5 ticks), so the old jar
     * clicks 6 or more ticks after the landing's teleport accept and the new one within 3 (the body turn, then the click).
     * Then as in {@link #caseAuraHandBack}: the lever flips, the await is met, the warp lands, GrimAC stays silent, and
     * with {@code act} his own action shares those ticks on the wire.
     */
    private static void caseAwaitClick(Session c, boolean stick, dev.testkit.gametest.SameTick.Act act, int cooldownMs) {
        ClientGameTestContext ctx = c.ctx();
        String label = "await-click" + (cooldownMs == 250 ? "" : " " + cooldownMs + " ms") + (stick ? " stick" : "") + (act == null ? "" : " same " + act);
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        resetRoutes(ctx);
        arena(ctx, false);
        int[] oldCooldown = {150};
        ctx.runOnClient(mc -> {
            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            oldCooldown[0] = ((Number) ModUnderTest.call(ModUnderTest.config(cheat), "getAuraCooldownMs", new Class<?>[]{},
                    new Object[]{})).intValue();
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                    new Class<?>[]{String.class}, new Object[]{"testkit await-click"});
        });
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        // The lever is 2.1 blocks from his eye at the node (6, 6) and 9 from the spot he comes from.
        int[] lp = {8, 4};
        setBlocks(ctx, Map.of(new int[]{lp[0], F, lp[1]}, "minecraft:stone",
                new int[]{lp[0], F + 1, lp[1]}, "minecraft:lever[face=floor,facing=north,powered=false]"));
        tpRel(ctx, 12.5, 12.5, 180f, 55f);
        JsonObject w = ew(6, 6, 14, 6, !awaitWarped);
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        long mark = LogTap.mark();
        // Warped: a start node at (14, 14) warps him onto the await node, so the route's camera hold is still on at the landing.
        writeRoute(ctx, awaitWarped ? List.of(ew(14, 14, 6, 6, true), w) : List.of(w));
        check(waitFor(ctx, 100, () -> logHas(mark, "Loaded 1 route")), label + ": the route never loaded");
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            double[] z = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 6.5, (double) F, 5.5});
                return new double[]{v.x, v.y, v.z};
            });
            c.server().command("summon zombie " + z[0] + " " + z[1] + " " + z[2]
                    + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
        }
        final float yaw = lookYaw;
        final int[] seenBegin = {0};
        dev.testkit.gametest.SameTick st = null;
        try {
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(stick ? 7 : 0);
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
                ModUnderTest.call(cfg, "setAuraCooldownMs", new Class<?>[]{int.class}, new Object[]{cooldownMs});
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            ctx.waitTicks(10);
            check(!String.valueOf(blockState(ctx, lp[0], F + 1, lp[1])).contains("powered=true"), label
                    + ": Secret Aura reached the lever from the spot before the node (nothing tested)");
            startSampling(ctx);
            long m = LogTap.mark();
            // His use, swap or menu click goes in from the client tick the aura turns the body (the click goes the next).
            boolean armed = act == dev.testkit.gametest.SameTick.Act.SWAP || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK
                    || act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK;
            long iwHeld0 = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK ? iwClicksHeld(ctx) : 0L;
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            if (armed) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket,
                                    stick ? 7 : 0, 8)
                            // By a warp the node begins (and the aura turns) in the tick after the accept; his action goes at the
                            // END of the click's tick, the one after, so it is in that tick with the click
                            .armedBy(() -> awaitWarped ? logHas(m, "Node #2 ETHERWARP begins")
                                    && (act != dev.testkit.gametest.SameTick.Act.SWAP || seenBegin[0]++ >= 1)
                                    : Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - yaw)) > 1f
                                    || Math.abs(mc.player.getXRot() - 55f) > 1f);
                    if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                        t.allow(3);
                    } else if (stick) {
                        t.heldOnly();
                    } else {
                        t.allow(1);
                    }
                    return t;
                });
            }
            if (awaitWarped) {
                tpRel(ctx, 14.5, 14.5, 180f, 55f);
            } else {
                tpRel(ctx, 6.5, 6.5, 180f, 55f);
            }
            if (act != null && !armed) {
                // ATTACK and TP wait for the click itself (a left click on a waiting node skips its await; a teleport
                // unconfirmed at the click drops it), then fall in the warp's ticks.
                check(waitFor(ctx, 60, () -> dev.testkit.harness.WireCapture.snapshot().stream()
                        .anyMatch(x -> x.type().equals("minecraft:use_item_on"))), label + ": the aura's click never went out");
                boolean usesOnly = act == dev.testkit.gametest.SameTick.Act.ATTACK;
                int every = usesOnly ? 3 : 1;
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, every,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || (!usesOnly && p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket),
                        stick ? 7 : 0, 8));
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                for (int i = 0; i < 5; i++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    ctx.waitTicks(1);
                }
            }
            Vec3 landed = waitLanded(ctx, 14, 6, 80);
            ctx.waitTicks(5);
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close());
            }
            List<Sample> s = stopSampling(ctx);
            printTrace(label, s);
            int land = -1;
            int click = -1;
            int use = -1;
            for (Sample x : s) {
                if (click < 0 && x.out().contains("accept_teleportation")) {
                    land = x.tick();
                }
                if (click < 0 && x.out().contains("use_item_on")) {
                    click = x.tick();
                }
                if (click >= 0 && use < 0 && x.tick() > click && x.out().contains("use_item")) {
                    use = x.tick();
                }
            }
            for (String l : LogTap.since(m)) {
                if (l.contains("Node #1 ETHERWARP") || l.contains("PacketOrderE") || l.contains("secrets met")) {
                    println("  " + l);
                }
            }
            c.note(label + ": landing accept t" + land + ", aura click t" + click + " (" + (click - land) + " tick(s) after), warp use t"
                    + use + " (" + (use - click) + " after the click)");
            check(logHas(m, awaitWarped ? "Node #2 ETHERWARP begins" : "Node #1 ETHERWARP begins"), label
                    + ": the await node never began (at " + relPos(ctx) + ")");
            check(String.valueOf(blockState(ctx, lp[0], F + 1, lp[1])).contains("powered=true"), label
                    + ": Secret Aura did not flip the lever");
            check(logHas(m, "secrets met"), label + ": the lever click did not meet the await");
            check(landed != null, label + ": the warp did not land (at " + relPos(ctx) + ")");
            check(land >= 0 && click > land && use > click, label + ": landing, aura click and warp use not on the wire in "
                    + "that order (accept t" + land + ", click t" + click + ", use t" + use + ")");
            if (act == null) {
                if (awaitWarped) {
                    int turn = -1;
                    for (Sample x : s) {
                        if (turn < 0 && x.tick() > land && (x.out().contains("move_player_pos_rot") || x.out().contains("move_player_rot"))) {
                            turn = x.tick();
                        }
                    }
                    check(turn == land + 1, label + ": the body turn for the aura's click went in t" + turn + ", not the first "
                            + "client tick after the landing's accept (t" + (land + 1) + ")");
                }
                check(click - land <= awaitClickMax, label + ": the aura's click went " + (click - land) + " ticks after the "
                        + "landing while the node stood on its await (at most " + awaitClickMax + ")");
            } else {
                dev.testkit.gametest.SameTick.Expect want = act == dev.testkit.gametest.SameTick.Act.ATTACK
                        ? dev.testkit.gametest.SameTick.Expect.APART : act == dev.testkit.gametest.SameTick.Act.USE_CLICK
                        ? dev.testkit.gametest.SameTick.Expect.ACTED : dev.testkit.gametest.SameTick.Expect.SHARE;
                if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    long iwHeld = iwClicksHeld(ctx) - iwHeld0;
                    c.note(label + ": " + iwHeld + " of his menu click(s) held for the sneak to go");
                }
                dev.testkit.gametest.SameTick.judge(c, st, label, want);
                st = null;
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.call(ModUnderTest.config(cheat), "setAuraCooldownMs", new Class<?>[]{int.class},
                        new Object[]{oldCooldown[0]});
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            });
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            setBlocks(ctx, Map.of(new int[]{lp[0], F + 1, lp[1]}, "minecraft:air", new int[]{lp[0], F, lp[1]}, "minecraft:air"));
            resetRoutes(ctx);
        }
    }

    private static void caseAuraHandBack(Session c, boolean stick, dev.testkit.gametest.SameTick.Act act) {
        caseAuraHandBack(c, stick, act, false);
    }

    /**
     * {@code chest} (62-argrim-1122-auraturnreach, mod ap-solo293-1122): the await node waits on a CHEST two blocks down in a
     * pit, placed against the node exactly as in his F7 Solo run (Lava Ravine, 2026-11-22 7:52 PM: feet -180.50,69,-143.50,
     * chest -177,67,-143). Its box is 4.40 from the eye, inside the aura's 4.5, but the look at the middle of the chest
     * enters its full cube at 4.56: the old aura turned the body to that look and then never clicked (the click's look
     * must enter the cube within 4.5), so the await waited 166 ticks until he pressed T. Now the aura clicks along a look
     * that enters in range, the await is met, and the warp goes on; checked first that the geometry is the bug's.
     */
    private static void caseAuraHandBack(Session c, boolean stick, dev.testkit.gametest.SameTick.Act act, boolean chest) {
        ClientGameTestContext ctx = c.ctx();
        String label = (chest ? "turnreach" : stick ? "handback" : "ordere") + (act == null ? "" : " same " + act);
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            try {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{},
                        new Object[]{});
            } catch (AssertionError ignored) {
                // an older jar: no run memory
            }
        });
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        // The lever stands on a stone at (10, F, 9), as on Hypixel's Altar: its full cube is 4.30 from his eye at the node
        // (inside the aura's 4.5), but the aim point on its outline is 4.7-4.8 away, so the server's 4.5-block ray along
        // the CLICK look meets nothing and only the hand-back look (the floor ahead) meets a block. A lever 2 blocks off
        // let the click look meet it, and the old jar then turned early too. Secret Aura remembers a flipped lever for the
        // whole run, so its memory is cleared and the one lever placed unpowered again for every case.
        int[] lp = {10, 9};
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                new Class<?>[]{String.class}, new Object[]{"testkit handback"}));
        if (!chest) {
            setBlocks(ctx, Map.of(new int[]{lp[0], F, lp[1]}, "minecraft:stone",
                    new int[]{lp[0], F + 1, lp[1]}, "minecraft:lever[face=floor,facing=north,powered=false]"));
        } else {
            // A pit (8..10, F-2..F-1, 6..7) with the chest at its far corner (10, F-2, 7): node (6, 6) + (4, -2, 1).
            Map<int[], String> pit = new java.util.HashMap<>();
            for (int x = 8; x <= 10; x++) {
                for (int z = 6; z <= 7; z++) {
                    pit.put(new int[]{x, F - 1, z}, "minecraft:air");
                    pit.put(new int[]{x, F - 2, z}, x == 10 && z == 7 ? "minecraft:chest[facing=west]" : "minecraft:air");
                    pit.put(new int[]{x, F - 3, z}, "minecraft:stone");
                }
            }
            setBlocks(ctx, pit);
        }
        tpRel(ctx, 6.5, 10.5, 180f, 0f); // off the node, or an earlier case's spot fires it before the mark
        JsonObject w = ew(6, 6, 14, 6, true);
        w.addProperty("awaitEnabled", true);
        w.addProperty("await", "SECRET");
        w.addProperty("amount", 1);
        long mark = LogTap.mark();
        writeRoute(ctx, List.of(w));
        warpOnto(ctx, 6.5, 10.5, 6, 6);
        check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), label + ": the await node never began (at "
                + relPos(ctx) + ")");
        ctx.waitTicks(10);
        if (chest) {
            // The bug's geometry, or the case proves nothing: box in reach, the middle-aim's cube entry past 4.5.
            double[] g = ctx.computeOnClient(mc -> {
                BlockPos p = real(ModUnderTest.staticCall(FRAME, "current"), 10, F - 2, 7);
                Vec3 eye = mc.player.getEyePosition();
                net.minecraft.world.phys.AABB cube = new net.minecraft.world.phys.AABB(p);
                Vec3 mid = mc.level.getBlockState(p).getShape(mc.level, p).bounds().move(p).getCenter();
                Vec3 far = eye.add(mid.subtract(eye).normalize().scale(64));
                double entry = cube.clip(eye, far).map(eye::distanceTo).orElse(Double.NaN);
                double box = eye.distanceTo(new Vec3(Math.max(cube.minX, Math.min(eye.x, cube.maxX)),
                        Math.max(cube.minY, Math.min(eye.y, cube.maxY)), Math.max(cube.minZ, Math.min(eye.z, cube.maxZ))));
                return new double[]{box, entry, mc.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.CHEST) ? 1 : 0};
            });
            println(String.format(Locale.ROOT, "%s: chest box %.3f from the eye, middle-aim enters its cube at %.3f", label, g[0], g[1]));
            check(g[2] == 1 && g[0] < 4.5 && g[1] > 4.5, label + ": not the bug's geometry (chest " + (g[2] == 1) + ", box "
                    + g[0] + ", middle-aim entry " + g[1] + ")");
        }
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(stick ? 7 : 0);
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(180f - mc.player.getYRot()));
            mc.player.setXRot(55f);
        });
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            double[] z = ctx.computeOnClient(mc -> {
                Vec3 v = mc.player.position();
                return new double[]{v.x, v.y, v.z - 1.0};
            });
            c.server().command("summon zombie " + z[0] + " " + z[1] + " " + z[2]
                    + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc ->
                    mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult)), label + ": the zombie is not under his crosshair");
        }
        ctx.waitTicks(3);
        check(!logHas(mark, "secrets met") && waitLanded(ctx, 14, 6, 0) == null, label + ": the await was met before the aura");
        dev.testkit.gametest.SameTick st = null;
        try {
            startSampling(ctx);
            long m = LogTap.mark();
            // arsneak-1116: SWAP and OPEN_CLICK go in from the client tick the aura turns the body (armedBy), so his first swap
            // or menu click reaches the wire in the click's server tick: started from the test thread after the turn, his
            // swaps landed a tick late and the route's own select took the hand before vanilla ever sent them (his ticks 0).
            // SWAP moves off the held slot to stick 7 once (ordere: the AOTV in slot 0); OPEN_CLICK three times, then he
            // stops (a click every tick while the warp's sneak is out is held each time and the warp waits for him).
            boolean armed = act == dev.testkit.gametest.SameTick.Act.SWAP || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK;
            long iwHeld0 = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK ? iwClicksHeld(ctx) : 0L;
            if (armed) {
                st = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                            .armedBy(() -> Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - 180f)) > 1f
                                    || Math.abs(mc.player.getXRot() - 55f) > 1f);
                    if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                        t.allow(3);
                    } else if (stick) {
                        t.heldOnly();
                    } else {
                        t.allow(1);
                    }
                    return t;
                });
            }
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.start();
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            if (act != null && !armed) {
                // His actions start once the aura has turned the body to the lever (the tick before its click), so they land in
                // the click tick, the hand-back tick and the warp's ticks (where the fix acts); before that his swaps were spent
                // during the aura's 150 ms click delay. ATTACK waits for the click itself: a left click while the node still
                // waits is the deliberate await skip, and the aura then never clicks.
                // TP too (arsneak-1116): a server teleport answered before the aura's click left the lever unflipped (the server
                // drops a block click while its teleport is unconfirmed), so the teleports go into the warp's ticks.
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK || act == dev.testkit.gametest.SameTick.Act.TP) {
                    check(waitFor(ctx, 60, () -> dev.testkit.harness.WireCapture.snapshot().stream()
                            .anyMatch(x -> x.type().equals("minecraft:use_item_on"))), label + ": the aura's click never went out");
                } else {
                    check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc ->
                            Math.abs(net.minecraft.util.Mth.wrapDegrees(mc.player.getYRot() - 180f)) > 1f
                                    || Math.abs(mc.player.getXRot() - 55f) > 1f)), label + ": the aura never turned the body");
                }
                int slotA = stick ? 7 : 0;
                int every = act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1;
                // ATTACK judges the uses only: a hotbar swap before his attack in one tick is vanilla's own order (hotbar keys
                // go before the attack in handleKeybinds) and draws nothing.
                boolean usesOnly = act == dev.testkit.gametest.SameTick.Act.ATTACK;
                dev.testkit.gametest.SameTick s1 = ctx.computeOnClient(mc -> {
                    dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, every,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || (!usesOnly && p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket), slotA, 8);
                    // His stick use stops once the warp has the AOTV in hand.
                    if (stick && (act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK)) {
                        t.heldOnly();
                    }
                    return t;
                });
                st = s1;
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                // One teleport a tick from the click on, so an accept falls in the warp's turn and use ticks (spaced 14 ticks
                // apart they all landed after the use, SHARED 0 on 26.2).
                for (int i = 0; i < 5; i++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    ctx.waitTicks(1);
                }
            }
            Vec3 landed = null;
            for (int i = 0; i < 80 && landed == null; i++) {
                if (chest) {
                    // The test chest opens a window (a Hypixel secret chest does not), and a route waits under a screen.
                    ctx.runOnClient(mc -> {
                        if (mc.player.containerMenu != mc.player.inventoryMenu) {
                            mc.player.closeContainer();
                        }
                    });
                }
                landed = waitLanded(ctx, 14, 6, 1);
            }
            ctx.waitTicks(5);
            dev.testkit.gametest.SameTick his = st;
            if (his != null) {
                ctx.runOnClient(mc -> his.close()); // before stopSampling: taps unwind in the order they went on
            }
            List<Sample> s = stopSampling(ctx);
            printTrace(label, s);
            int click = -1;
            int use = -1;
            for (Sample x : s) {
                if (click < 0 && x.out().contains("use_item_on")) {
                    click = x.tick();
                }
                if (click >= 0 && use < 0 && x.tick() >= click && x.out().contains("use_item")) {
                    use = x.tick();
                }
            }
            boolean lever = chest ? logHas(m, "click sent: kind=chest")
                    : String.valueOf(blockState(ctx, lp[0], F + 1, lp[1])).contains("powered=true");
            boolean held = logHas(m, "GrimAC PacketOrderE");
            for (String l : LogTap.since(m)) {
                if (l.contains("Node #1 ETHERWARP") || l.contains("PacketOrderE") || l.contains("[RightClick]")) {
                    println("  " + l);
                }
            }
            check(lever, label + (chest ? ": Secret Aura never clicked the chest (held on its body turn)" : ": Secret Aura did not flip the lever"));
            check(logHas(m, "secrets met"), label + ": the lever click did not meet the await");
            check(landed != null, label + ": the warp did not land (at " + relPos(ctx) + ")");
            check(click >= 0 && use >= 0, label + ": no aura use_item_on or no warp use_item on the wire (click t" + click
                    + ", use t" + use + ")");
            int gap = use - click;
            if (act == null) {
                c.note(label + ": aura click t" + click + ", warp use t" + use + " (" + gap + " tick(s)), orderE hold " + held);
                // The await is met by the click in its own tick, so the warp step starts right behind the aura's use_item_on:
                // a swap there must wait a tick (PacketOrderE; the hold logged then is right), the sneak and turn must not.
                // The aura clicks with the AOTV the warp uses, so the mod's click-gap hold (mod 82b4f8cf6, 2026-11-19: Hypixel
                // refused about one warp in five two ticks after such a click) puts the use the logged N ticks after it
                // (3): the bound is that N, never more (ordere-1123; the case was written at 2 before the hold was raised).
                // At least RouteExecutor.CLICK_TO_WARP_TICKS (3): with no look landing from both eyes a warp also waits for its
                // sneak to age (standeye-ar-1123), so 2 is no longer reachable here; 3 when the sneak goes with the click.
                int most = 3;
                for (String l : LogTap.since(m)) {
                    java.util.regex.Matcher g = java.util.regex.Pattern.compile("the use goes (\\d+) ticks after the click \\(click-gap hold\\)").matcher(l);
                    if (g.find()) {
                        most = Math.max(most, Integer.parseInt(g.group(1)));
                    }
                }
                int limit = chest ? 8 : most;
                check(gap <= limit, label + ": the warp went " + gap + " ticks after the aura's click (at most " + limit + ": turn on "
                        + "the hand-back tick, use the next, or the click-gap hold's tick; the test chest's window adds its open and close)");
                // The old aura turned the body and then held the click for good (his run: 166 ticks); the click comes within
                // the aura's 100 ms delay plus the turn tick, so 30 ticks of sampling is generous.
                check(!chest || click <= 30, label + ": the aura's chest click came only at sample tick " + click);
                if (awaitSneakCase) {
                    // His 11-27 runs: the await met by the aura's click released the warp's sneak only the tick after, so it was
                    // still fresh (standeye-ar-1123) on the click-gap tick and 42 of 124 such warps went a tick later. The sneak
                    // goes in the click's own tick now, BEHIND the click on the wire (the server takes the click unsneaked,
                    // the lever flips), and the use goes on the click-gap tick itself.
                    List<dev.testkit.harness.WireCapture.Sent> wire = dev.testkit.harness.WireCapture.snapshot();
                    int at = -1;
                    for (int i = 0; i < wire.size() && at < 0; i++) {
                        if (wire.get(i).type().equals("minecraft:use_item_on")) {
                            at = i;
                        }
                    }
                    Boolean before = null;
                    Boolean behind = null;
                    for (int i = 0; i < wire.size(); i++) {
                        dev.testkit.harness.WireCapture.Sent x = wire.get(i);
                        if (i < at && x.type().equals("minecraft:player_input")) {
                            before = x.text().contains("shift=true");
                        }
                        if (at >= 0 && i > at) {
                            if (x.type().equals("minecraft:client_tick_end")) {
                                break;
                            }
                            if (x.type().equals("minecraft:player_input")) {
                                behind = x.text().contains("shift=true");
                            }
                        }
                    }
                    c.note(label + ": awaitsneak: click-gap " + most + ", warp " + gap + " tick(s) after the click, shift before the "
                            + "click " + before + ", shift behind it in its tick " + behind + ", hold line " + logHas(m, "the warp's sneak goes out in this tick"));
                    check(at >= 0, label + ": no use_item_on captured on the wire");
                    check(!Boolean.TRUE.equals(before), label + ": the sneak was at the server before the aura's click (a sneaking click uses the item)");
                    check(Boolean.TRUE.equals(behind), label + ": the warp's sneak did not go out in the click's own tick, behind it (player_input shift " + behind + ")");
                    check(gap == most, label + ": the warp went " + gap + " ticks after the click, not on the click-gap tick " + most);
                }
            } else {
                dev.testkit.gametest.SameTick.Expect want = act == dev.testkit.gametest.SameTick.Act.ATTACK
                        ? dev.testkit.gametest.SameTick.Expect.APART : act == dev.testkit.gametest.SameTick.Act.USE_CLICK
                        ? dev.testkit.gametest.SameTick.Expect.ACTED : dev.testkit.gametest.SameTick.Expect.SHARE;
                c.note(label + ": warp " + gap + " tick(s) after the click");
                if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
                    // His clicks made while the warp's sneak is at the server wait for a tick without it (MultiActionsC).
                    long iwHeld = iwClicksHeld(ctx) - iwHeld0;
                    c.note(label + ": " + iwHeld + " of his menu click(s) held for the sneak to go");
                    check(iwHeld > 0, label + ": none of his menu clicks fell in the warp's sneak (nothing tested)");
                }
                dev.testkit.gametest.SameTick.judge(c, st, label, want);
                st = null;
            }
            noteFlags(c, s);
        } finally {
            dev.testkit.gametest.SameTick open = st;
            if (open != null) {
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            });
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            if (chest) {
                // The arena rebuild stops at the floor, so the pit's chest would stay under it and be the next case's secret
                // (62-argrim-1116-ar-ordere's aura picked it up and its warp went a tick late).
                Map<int[], String> fill = new java.util.HashMap<>();
                for (int x = 8; x <= 10; x++) {
                    for (int z = 6; z <= 7; z++) {
                        fill.put(new int[]{x, F - 2, z}, "minecraft:air");
                        fill.put(new int[]{x, F - 1, z}, "minecraft:stone");
                    }
                }
                setBlocks(ctx, fill);
            }
            resetRoutes(ctx);
        }
    }

    /**
     * awaitbat-1202, on the wire: an await etherwarp met first by a secret bat while Secret Aura has a lever in reach it
     * has not clicked yet (held back by his sneak, let up once the await holds). The route must wait for that click: the
     * await logs its hold, the lever flips, the warp lands, its use goes within 3 ticks after the click on the wire (both
     * in order, none lost), and GrimAC stays silent (default and experimental).
     */
    private static void caseAwaitBatRace(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String label = "awaitbat";
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                    new Class<?>[]{String.class}, new Object[]{"testkit awaitbat"});
        });
        Map<int[], String> blocks = new java.util.LinkedHashMap<>();
        blocks.put(new int[]{10, F, 9}, "minecraft:stone");
        blocks.put(new int[]{10, F + 1, 9}, "minecraft:lever[face=floor,facing=north,powered=false]");
        setBlocks(ctx, blocks);
        tpRel(ctx, 6.5, 10.5, 180f, 0f);
        JsonObject w1 = ew(6, 6, 14, 6, true);
        w1.addProperty("awaitEnabled", true);
        w1.addProperty("await", "SECRET");
        w1.addProperty("amount", 1);
        long mark = LogTap.mark();
        writeRoute(ctx, List.of(w1));
        warpOnto(ctx, 6.5, 10.5, 6, 6);
        check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), label + ": the await node never began");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(180f - mc.player.getYRot()));
            mc.player.setXRot(55f);
        });
        ctx.waitTicks(3);
        double[] bat = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, 6.5, (double) F + 1, 12.5});
            return new double[]{v.x, v.y, v.z};
        });
        try {
            startSampling(ctx);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.start();
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", true);
                ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
            });
            ctx.getInput().holdKey(o -> o.keyShift);
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(cheat), "setSecretAuraEnabled", true));
            ctx.waitTicks(4);
            check(!logHas(m, "secret signal: lever"), label + ": premise: the sneak-paused aura clicked the lever");
            c.server().command("summon bat " + bat[0] + " " + bat[1] + " " + bat[2]
                    + " {NoAI:1b,Silent:1b,Health:100f,attributes:[{id:\"minecraft:max_health\",base:100}]}");
            boolean spawned = true;
            boolean held = false;
            for (int i = 0; i < 40 && !held; i++) {
                held = logHas(m, "holding up to");
                if (!held) {
                    ctx.waitTicks(1);
                }
            }
            ctx.getInput().releaseKey(o -> o.keyShift);
            Vec3 landed = waitLanded(ctx, 14, 6, 160);
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace(label, s);
            List<Integer> clicks = new ArrayList<>();
            List<Integer> uses = new ArrayList<>();
            for (Sample x : s) {
                for (String p : x.out()) {
                    if (p.equals("use_item_on")) clicks.add(x.tick());
                    if (p.equals("use_item")) uses.add(x.tick());
                }
            }
            boolean lever = String.valueOf(blockState(ctx, 10, F + 1, 9)).contains("powered=true");
            for (String l : LogTap.since(m)) {
                if (l.contains("ETHERWARP") || l.contains("secret signal") || l.contains("holding up to") || l.contains("click held")) {
                    println("  " + l);
                }
            }
            String line = label + ": lever " + lever + ", bat spawned " + spawned + ", clicks t" + clicks + ", uses t" + uses + ", landed " + landed;
            c.note(line);
            check(held, label + ": premise: the await never held for the aura's click, so the hold was not on the wire (" + line + ")");
            check(lever, label + ": the route left before Secret Aura's lever click (" + line + ")");
            check(landed != null, label + ": the warp did not land (at " + relPos(ctx) + ")");
            check(!clicks.isEmpty() && !uses.isEmpty(), label + ": the click and the warp must both reach the wire (" + line + ")");
            int ci = clicks.get(0);
            int ui = uses.stream().filter(u -> u >= ci).findFirst().orElse(-1);
            check(ui >= 0 && ui - ci <= 3, label + ": the warp went " + (ui - ci) + " tick(s) after the click (at most 3) - " + line);
            noteFlags(c, s);
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            });
            c.server().command("kill @e[type=bat]");
            resetRoutes(ctx);
        }
    }

    private static long iwClicksHeld(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall("com.killer560.hub.invwalk.InventoryWalkFeature",
                "clicksHeld")).longValue());
    }

    /**
     * arsneak-1116, the second run: two await etherwarps in a row (6,6 -> 14,6 -> 14,14), each met by Secret Aura's click on
     * its own floor lever placed as in {@link #caseAuraHandBack} (the AOTV in hand). The second aura turn and click come right
     * after the route's own turn and landing, and the second warp fires from the landing re-fire. Both levers flip, both
     * warps land, each use goes at most 2 ticks after its click on the wire, and GrimAC stays silent.
     */
    private static void caseAuraHandBackSecond(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String label = "ordere second";
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{}, new Object[]{});
            ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                    new Class<?>[]{String.class}, new Object[]{"testkit second"});
        });
        int[][] levers = {{10, 9}, {18, 9}};
        Map<int[], String> blocks = new java.util.LinkedHashMap<>();
        for (int[] l : levers) {
            blocks.put(new int[]{l[0], F, l[1]}, "minecraft:stone");
            blocks.put(new int[]{l[0], F + 1, l[1]}, "minecraft:lever[face=floor,facing=north,powered=false]");
        }
        setBlocks(ctx, blocks);
        tpRel(ctx, 6.5, 10.5, 180f, 0f);
        JsonObject w1 = ew(6, 6, 14, 6, true);
        JsonObject w2 = ew(14, 6, 14, 14, false);
        for (JsonObject w : List.of(w1, w2)) {
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
        }
        long mark = LogTap.mark();
        writeRoute(ctx, List.of(w1, w2));
        warpOnto(ctx, 6.5, 10.5, 6, 6);
        check(waitFor(ctx, 60, () -> logHas(mark, "Node #1 ETHERWARP begins")), label + ": the first await node never began");
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(180f - mc.player.getYRot()));
            mc.player.setXRot(55f);
        });
        ctx.waitTicks(3);
        check(!logHas(mark, "secrets met"), label + ": an await was met before the aura");
        try {
            startSampling(ctx);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.start();
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.call(cfg, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            Vec3 landed = waitLanded(ctx, 14, 14, 160);
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace(label, s);
            List<Integer> clicks = new ArrayList<>();
            List<Integer> uses = new ArrayList<>();
            for (Sample x : s) {
                for (String p : x.out()) {
                    if (p.equals("use_item_on")) clicks.add(x.tick());
                    if (p.equals("use_item")) uses.add(x.tick());
                }
            }
            boolean leverA = String.valueOf(blockState(ctx, levers[0][0], F + 1, levers[0][1])).contains("powered=true");
            boolean leverB = String.valueOf(blockState(ctx, levers[1][0], F + 1, levers[1][1])).contains("powered=true");
            for (String l : LogTap.since(m)) {
                if (l.contains("ETHERWARP") || l.contains("PacketOrderE") || l.contains("[RightClick]")) {
                    println("  " + l);
                }
            }
            String line = label + ": levers " + leverA + "/" + leverB + ", clicks t" + clicks + ", uses t" + uses + ", landed " + landed;
            c.note(line);
            check(leverA && leverB, label + ": Secret Aura did not flip both levers (" + line + ")");
            check(landed != null, label + ": the second warp did not land (at " + relPos(ctx) + ")");
            check(clicks.size() >= 2 && uses.size() >= 2, label + ": two aura clicks and two warp uses expected (" + line + ")");
            for (int i = 0; i < 2; i++) {
                int ci = clicks.get(i);
                int ui = uses.stream().filter(u -> u >= ci).findFirst().orElse(-1);
                // At most 3: the click's tick must still report the click's look (RotationPlace post-flying) and its unpaired
                // click needs the warp's look heard before the use (arsneak-1116); a warp with the clicking AOTV also waits
                // RouteExecutor.CLICK_TO_WARP_TICKS (3 since arwrong-1118: Hypixel refused 15 of 74 at 2).
                check(ui >= 0 && ui - ci <= 3, label + ": warp " + (i + 1) + " went " + (ui - ci) + " tick(s) after its click "
                        + "(at most 3) - " + line);
            }
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                dev.testkit.harness.WireCapture.stop();
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
            });
            resetRoutes(ctx);
        }
    }

    /**
     * The seven floor levers of 62-argrim-1105-same-secretaura-*, around him (x 15.5, z per case), relative. Each case
     * stands on its own z: Secret Aura remembers the levers it flipped for the whole run.
     */
    private static final int[][] SAME_LEVERS = {{-2, 0}, {2, 0}, {0, -2}, {-2, -2}, {2, -2}, {-2, 2}, {2, 2}};

    /**
     * SAME-TICK GRIM CASES (grimgapB-1105): Secret Aura flips seven floor levers around him (three behind him, so the body
     * turns) while HIS OWN action goes into every client tick ({@link dev.testkit.gametest.SameTick}): a right click into
     * the air with a stick (USE), his left click on a NoAI zombie in front of him every third tick (ATTACK: a turned click needs a tick to turn and one to click between his hits, TurnFirst gives the body back on his), a swap between
     * the sticks in slots 7 and 8 (SWAP). Passes when the server powered the levers (the aura acted), his action and the
     * aura's use_item_on reached the wire, for ATTACK never in one server tick (ActionGate holds the aura for his click:
     * PacketOrderI), for USE / SWAP at least once in one, and GrimAC is silent.
     */
    private static void caseSecretAuraSame(Session c, dev.testkit.gametest.SameTick.Act act) {
        caseSecretAuraSame(c, act, 0);
    }

    /** cd > 0: Secret Aura at that Click Cooldown (1117-secretcd50: the 50 ms minimum), and it must be settable. */
    private static void caseSecretAuraSame(Session c, dev.testkit.gametest.SameTick.Act act, int cd) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        // The aura remembers clicked blocks for the run, and the 1105 and 1117 rows of one act share their lever blocks.
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.cheatutils.SecretAuraFeature", "reset",
                new Class<?>[]{String.class}, new Object[]{"testkit same-tick levers"}));
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        int cz = 8 + 6 * act.ordinal();
        Map<int[], String> levers = new java.util.LinkedHashMap<>();
        for (int[] l : SAME_LEVERS) {
            levers.put(new int[]{15 + l[0], F, cz + l[1]}, "minecraft:lever[face=floor,facing=north,powered=false]");
        }
        setBlocks(ctx, levers);
        tpRel(ctx, 15.5, cz + 0.5, 0f, 0f);
        session.server().command("item replace entity @a hotbar.7 with stick");
        session.server().command("item replace entity @a hotbar.8 with stick");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
        ctx.waitTicks(5);
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            double[] z = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 15.5, (double) F, cz + 2.0});
                return new double[]{v.x, v.y, v.z};
            });
            session.server().command("summon zombie " + z[0] + " " + z[1] + " " + z[2]
                    + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc ->
                    mc.hitResult instanceof net.minecraft.world.phys.EntityHitResult)), "the zombie is not under his crosshair");
        }
        dev.testkit.gametest.SameTick st = null;
        try {
            dev.testkit.gametest.SameTick s1 = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                    act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket, 7, 8));
            st = s1;
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(cheat);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                if (cd > 0) {
                    ModUnderTest.set(cfg, "setAuraCooldownMs", cd);
                    check(((Integer) ModUnderTest.call(cfg, "getAuraCooldownMs", new Class<?>[0], new Object[0])) == cd, "Click Cooldown " + cd + " ms was clamped to " + ModUnderTest.call(cfg, "getAuraCooldownMs", new Class<?>[0], new Object[0]));
                }
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            long t0 = System.nanoTime();
            boolean all = waitFor(ctx, 200, () -> powered(ctx, cz) == SAME_LEVERS.length);
            long tookMs = (System.nanoTime() - t0) / 1_000_000;
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> s1.close());
            st = null;
            int on = powered(ctx, cz);
            c.note("same-tick secret aura " + act + " (cooldown " + (cd > 0 ? cd : 150) + " ms): " + s1.report() + "; " + tookMs + " ms to power; levers powered " + on + "/" + SAME_LEVERS.length);
            check(all, act + ": the server powered only " + on + " of " + SAME_LEVERS.length + " levers - the aura did not act");
            check(s1.done() > 0 && s1.playerWindows() > 0 && s1.featureWindows() > 0, act
                    + ": his action or the aura's click never reached the wire - nothing tested (" + s1.report() + ")");
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                check(s1.both() == 0, act + ": his attack and the aura's click shared a server tick (" + s1.report() + ")");
            } else {
                check(s1.both() > 0, act + ": no server tick carried both his " + act + " and the aura's click - nothing "
                        + "tested (" + s1.report() + ")");
            }
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.turnOff(cheat, "setSecretAuraEnabled"));
            session.server().command("kill @e[tag=sametick]");
            session.server().command("clear @a stick");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            resetRoutes(ctx);
        }
    }

    private static int powered(ClientGameTestContext ctx, int cz) {
        int n = 0;
        for (int[] l : SAME_LEVERS) {
            n += String.valueOf(blockState(ctx, 15 + l[0], F, cz + l[1])).contains("powered=true") ? 1 : 0;
        }
        return n;
    }

    /**
     * A crypt node: the Crypt Weapon (Hyperion) used straight down until a prince/crypt kill is counted. It HOLDS the use
     * key (killer560, 2026-10-06: "hold right click ... do not have it spam click"), so its uses must come at the cadence
     * of a held right click, packet for packet: the control first holds the real use key with the Hyperion, looking
     * straight down, and the node's use ticks are compared with it.
     */
    private static void caseCrypt(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptWeapon",
                new Class<?>[]{enumClass("CryptWeapon")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon",
                        "HYPERION")}));
        // ---- control: vanilla's held right click, Hyperion, straight down ----
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(4));
        tpRel(ctx, 20.5, 20.5, 0f, 90f);
        ctx.waitTicks(10);
        startSampling(ctx);
        ctx.getInput().holdKey(o -> o.keyUse);
        ctx.waitTicks(30);
        ctx.getInput().releaseKey(o -> o.keyUse);
        ctx.waitTicks(3);
        stopSampling(ctx);
        ArChainMeasure.Held control = ArChainMeasure.held(0);
        println("crypt: vanilla held-use control: " + control.describe());
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));

        JsonObject crypt = node("CRYPT", 14, 14, 0f, 10f);
        crypt.addProperty("start", true);
        writeRoute(ctx, List.of(crypt));
        long m = LogTap.mark();
        startSampling(ctx);
        walkOnto(ctx, 14.5, 11.5, 14, 14);
        boolean acted = waitFor(ctx, 40, () -> logHas(m, "CRYPT acted"));
        ctx.waitTicks(24);   // several held uses
        // Hypixel's line for a prince kill - one of the crypt await's two readers (a crypt raises the tab's Crypts).
        c.hx().chat("A Prince falls. +1 Bonus Score");
        boolean done = waitFor(ctx, 40, () -> logHas(m, "CRYPT: 1 kill(s)"));
        ctx.waitTicks(20);
        List<Sample> s = stopSampling(ctx);
        ArChainMeasure.Held node = ArChainMeasure.held(0);
        boolean keyUp = ctx.computeOnClient(mc -> !mc.options.keyUse.isDown());
        printTrace("crypt", s);
        check(acted, "the crypt node never used its weapon");
        check(done, "the crypt node did not finish on the prince kill");
        check(control.every(4), "the vanilla control did not use every 4 ticks: " + control.describe());
        check(node.ticks().size() >= 4, "the crypt node used its weapon on " + node.ticks().size() + " tick(s)");
        check(node.every(4), "the crypt node's uses are not a held right click's cadence: " + node.describe());
        check(node.perUse().stream().distinct().toList().equals(control.perUse().stream().distinct().toList()),
                "the crypt node's packets per use " + node.perUse() + " differ from the held key's " + control.perUse());
        check(keyUp, "the use key was left held after the crypt node");
        c.note("crypt: held use, " + node.describe() + " - vanilla control " + control.describe()
                + " (the server emulates no Wither Impact - only the client's packets are under test)");
        noteFlags(c, s);
    }

    /**
     * 62-argrim-1202-cryptlever (mineslever-1202, killer560: the Mines crypt node "keeps flicking the lever instead of
     * killing"). A lever (or chest, or skull) stands in the node's feet cell, so the held Hyperion's straight-down ray meets
     * a block that answers a right click; the fix sends the held use in the air. The node must send use_item (base: only
     * block clicks), draw nothing from GrimAC, and with his own right click (USE_CLICK), attack, hotbar swap, container click
     * or a teleport accept landing in the same tick as a cast, both must be on the wire (SameTick both() > 0). "-second"
     * runs the node twice back to back.
     */
    private static void caseCryptLeverGrim(Session c, String block, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> {
            ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "HYPERION")});
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 60);
        });
        dev.testkit.gametest.SameTick st = null;
        try {
            for (int run = 0; run < (second ? 2 : 1); run++) {
                setBlocks(ctx, Map.of(new int[]{14, F, 14}, "minecraft:" + block));
                JsonObject crypt = node("CRYPT", 14, 14, 0f, 10f);
                crypt.addProperty("start", true);
                writeRoute(ctx, List.of(crypt));
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                if (act != null) {
                    // Every few ticks, from the tick the route runs. USE_CLICK every 5: vanilla's use delay is 4 and one startUseItem
                    // goes per tick, so his click takes the held cast's tick and a click every 3 starves it (nothing tested).
                    // SWAP moves between the Hyperion's slot (4) and 8: a swap to slots 7/8 took the weapon out of his hand for good.
                    // DIG: his left click goes in the air (the held pick is a miss over the lever), counted by its swing.
                    int every = act == dev.testkit.gametest.SameTick.Act.SWAP ? 7 : act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK
                            || act == dev.testkit.gametest.SameTick.Act.USE_CLICK || act == dev.testkit.gametest.SameTick.Act.DIG ? 5 : 3;
                    boolean swap = act == dev.testkit.gametest.SameTick.Act.SWAP;
                    boolean dig = act == dev.testkit.gametest.SameTick.Act.DIG;
                    st = ctx.computeOnClient(mc -> {
                        var t = dev.testkit.gametest.SameTick.start(act, every,
                                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, swap ? 4 : 7, 8)
                                .armedBy(() -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
                        return dig ? t.digAnywhereWhen(() -> true) : t;
                    });
                }
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
                long m = LogTap.mark();
                startSampling(ctx);
                walkOnto(ctx, 14.5, 11.5, 14, 14);
                boolean acted = waitFor(ctx, 40, () -> logHas(m, "CRYPT acted"));
                if (act == dev.testkit.gametest.SameTick.Act.TP) {
                    for (int k = 0; k < 3; k++) {
                        ctx.waitTicks(6);
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                }
                ctx.waitTicks(24);
                c.hx().chat("A Prince falls. +1 Bonus Score");
                boolean done = waitFor(ctx, 40, () -> logHas(m, "CRYPT: 1 kill(s)"));
                ctx.waitTicks(10);
                List<Sample> sm = stopSampling(ctx);
                String rep = "";
                if (st != null) {
                    dev.testkit.gametest.SameTick s2 = st;
                    ctx.runOnClient(mc -> s2.close());
                    st = null;
                    rep = s2.report();
                    check(s2.done() > 0 && s2.playerWindows() > 0 && s2.featureWindows() > 0, act
                            + ": his action or the node's use never reached the wire - nothing tested (" + rep + ")");
                    // His click takes vanilla's one use of that tick, so the held cast comes in the ticks between: both on the wire.
                    // DIG: his left click skips the node's wait (takeSkipClick), so the cast ends with it and no dig follows it.
                    check(act == dev.testkit.gametest.SameTick.Act.USE_CLICK || act == dev.testkit.gametest.SameTick.Act.DIG
                            || (act == dev.testkit.gametest.SameTick.Act.SWAP ? s2.both() == 0 : s2.both() > 0), act + (act == dev.testkit.gametest.SameTick.Act.SWAP ? ": his swap shared a server tick with the node's use (PacketOrderE) (" : ": no server tick carried both his " + act + " and the node's use (") + rep + ")");
                }
                int uses = count(sm, "use_item");
                println("cryptlever-grim " + block + " " + act + " run " + run + ": acted " + acted + ", use_item " + uses
                        + " " + rep);
                check(acted, block + ": the crypt node never used its weapon");
                boolean skipped = act == dev.testkit.gametest.SameTick.Act.DIG;
                check(uses >= (skipped ? 1 : 3), block + " under the node: only " + uses + " use_item packet(s) went out - the cast was eaten by the block");
                check(skipped ? logHas(m, "left click skipped the kill wait") : done, block + (skipped
                        ? ": his left click did not skip the crypt node's wait" : ": the crypt node did not finish on the prince kill"));
                noteFlags(c, sm);
                c.note("cryptlever " + block + " " + act + ": use_item " + uses + " " + rep);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                ctx.waitTicks(5);
            }
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setCryptAttackTicks", 100);
            });
            setBlocks(ctx, Map.of(new int[]{14, F, 14}, "minecraft:air"));
        }
    }

    /**
     * 62-argrim-1015-cryptaim (killer560, 2026-10-15: "make the crypt node follow the same logic as bat where it will try to
     * look at a crypt as well. If there are two or more that spawned have it do 2 bats at each before moving on"). Two
     * unstarred crypt mobs as Hypixel shows them - a zombie with a "(sword) Crypt Undead 512.6k(heart)" name-tag stand over it (his run screenshot)
     * (dungeon.starred with a name) - stand 9 blocks either side of a Spirit Sceptre crypt node. The server emulates no
     * sceptre, so nothing dies: the node must send its two held uses down, then exactly two plain use_item packets aimed
     * at each mob, move on, and draw nothing from GrimAC. Only the client's packets are under test.
     */
    private static void caseCryptAim(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.call(ar, "setCryptWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "SPIRIT_SCEPTRE")});
            ModUnderTest.set(ar, "setCryptAttackTicks", 200);
        });
        double[][] spots = {{23.5, 14.5}, {5.5, 14.5}};
        List<JsonObject> mobs = new ArrayList<>();
        try {
            for (double[] sp : spots) {
                Vec3 at = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
                });
                mobs.add(c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z, "name",
                        "⚔ Crypt Undead 512.6k❤").getAsJsonObject());
            }
            ctx.waitTicks(20);
            JsonObject crypt = node("CRYPT", 14, 14, 0f, 10f);
            crypt.addProperty("start", true);
            writeRoute(ctx, List.of(crypt));
            long m = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 14.5, 11.5, 14, 14);
            boolean done = waitFor(ctx, 200, () -> logHas(m, "every crypt mob dead or given its"));
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            printTrace("cryptaim", s);
            int aimed = 0;
            for (String l : LogTap.since(m)) {
                if (l.contains("CRYPT")) {
                    println("  " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
                if (l.contains("CRYPT: Spirit Sceptre use ")) {
                    aimed++;
                }
            }
            List<String> states = new ArrayList<>();
            for (JsonObject mob : mobs) {
                states.add(c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString()).getAsString());
            }
            boolean keyUp = ctx.computeOnClient(mc -> !mc.options.keyUse.isDown());
            println("cryptaim: node done " + done + ", aimed uses " + aimed + ", use_item " + count(s, "use_item")
                    + ", use_item_on " + count(s, "use_item_on") + ", mobs " + states + ", use key up " + keyUp);
            check(logHas(m, "aiming at crypt mob"), "the crypt node never aimed at a crypt mob");
            check(done, "the crypt node did not move on after its uses");
            check(aimed == 4, "the crypt node aimed " + aimed + " use(s), expected 2 at each of 2 mobs");
            for (JsonObject mob : mobs) {
                int id = mob.get("mobId").getAsInt();
                check(logHas(m, "use 1/2 at crypt mob " + id) && logHas(m, "use 2/2 at crypt mob " + id),
                        "the crypt mob " + id + " did not get its two uses");
            }
            check(keyUp, "the use key was left held after the crypt node");
            c.note("cryptaim: 2 held uses down, then " + aimed + " aimed sceptre uses at 2 crypt mobs (use_item "
                    + count(s, "use_item") + ")");
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
            for (JsonObject mob : mobs) {
                c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand", mob.get("stand").getAsString());
            }
            c.server().command("kill @e[type=minecraft:zombie]");
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.call(ar, "setCryptWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                        new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "HYPERION")});
                ModUnderTest.set(ar, "setCryptAttackTicks", 100);
            });
        }
    }

    /**
     * 62-argrim-1122-steporder (killer560, 2026-11-22: "it should be order you step onto them"): three etherwarp nodes, a
     * live path-less run; he steps onto #2 (the run now waits for #3), then onto #1 (out of order) with no key press between. #1 must fire when
     * stepped onto (the log names "out of order - firing") and land, GrimAC silent. With an act, his right click / hotbar
     * swap goes into every client tick around the out-of-order fire and the wire must show one server tick carrying both
     * his action and the node's use.
     */
    private static void caseStepOrder(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx, c.hx(), c);
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", false));
        dev.testkit.gametest.SameTick st = null;
        try {
            forgetRunMemory(ctx);
            List<JsonObject> n = new ArrayList<>();
            for (int i = 0; i < 3; i++) {
                n.add(ew(6 + 4 * i, 6, 6 + 4 * i, 14, false));
            }
            writeRoute(ctx, n);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            tpRel(ctx, 4.5, 2.5, 0f, 0f);
            ctx.waitTicks(10);
            long m3 = LogTap.mark();
            tpRel(ctx, 10.5, 6.5, 0f, 0f);
            check(waitFor(ctx, 10, () -> logHas(m3, "Node #2 ETHERWARP acted")), "#2 did not fire when stepped onto");
            check(waitLanded(ctx, 10, 14, 40) != null, "#2 did not land at 10,14");
            ctx.waitTicks(4);
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 0, 4));
                if (act == dev.testkit.gametest.SameTick.Act.USE) {
                    st.allow(4); // his use with the AOTV in hand is his own Instant Transmission: four, then the server owns the rest
                }
            }
            long m = LogTap.mark();
            startSampling(ctx);
            tpRel(ctx, 6.5, 6.5, 0f, 0f);
            boolean acted = waitFor(ctx, 12, () -> logHas(m, "Node #1 ETHERWARP acted"));
            Vec3 landed = acted ? waitLanded(ctx, 6, 14, 40) : null;
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            String rep = "";
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
                st = null;
                rep = s2.report();
                check(s2.done() > 0 && s2.playerWindows() > 0 && s2.featureWindows() > 0, act
                        + ": his action or the node's use never reached the wire - nothing tested (" + rep + ")");
                check(act == dev.testkit.gametest.SameTick.Act.SWAP ? s2.both() == 0 : s2.both() > 0, act + (act == dev.testkit.gametest.SameTick.Act.SWAP
                        ? ": his swap shared a server tick with the node's use (PacketOrderE) (" : ": no server tick carried both his action and the node's use (") + rep + ")");
            }
            check(logHas(m, "out of order - firing"), "#1 was not fired as an out-of-order step ("
                    + LogTap.since(m).stream().filter(l -> l.contains("AutoRoutes")).limit(6).toList() + ")");
            check(acted, "stepping onto #1 after #3 did not fire it");
            check(landed != null || act == dev.testkit.gametest.SameTick.Act.USE, "#1 did not land at 6,14 (at " + relPos(ctx) + ")");
            check(count(s, "use_item") > 0, "no etherwarp use went out");
            c.note("steporder " + act + ": #1 fired out of order and landed, use_item " + count(s, "use_item") + " " + rep);
            noteFlags(c, s);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartFromStartNodeOnly", true));
            resetRoutes(ctx);
        }
    }

    /**
     * 62-argrim-1121-batpresent (killer560, 2026-11-21: "the bat is already spawned but it doesnt detect that for a bat
     * node"). A secret bat (100 max health, NoAI) is standing before a Spirit Sceptre BAT node is reached; the node must
     * find it and aim at it after its 2 straight-down uses (his 2026-10-15 rule) and draw nothing from GrimAC. With an
     * act, his own right click / hotbar swap lands in the same tick as the node's use (WireCapture, both() > 0). The
     * server emulates no sceptre, so the bat never dies: the node ends on its attack ticks.
     */
    private static void caseBatPresent(Session c, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.call(ar, "setBatWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "SPIRIT_SCEPTRE")});
            ModUnderTest.set(ar, "setBatAttackTicks", 80);
        });
        dev.testkit.gametest.SameTick st = null;
        try {
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 14.5, F + 2.0, 17.5});
            });
            c.server().command("summon minecraft:bat " + at.x + " " + at.y + " " + at.z
                    + " {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"batnode1121\"]}");
            c.server().command("attribute @e[tag=batnode1121,limit=1] minecraft:max_health base set 100");
            c.server().command("data merge entity @e[tag=batnode1121,limit=1] {Health:100f}");
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> {
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f) {
                        return true;
                    }
                }
                return false;
            })), "the 100-health bat never reached the client - nothing measured");
            ctx.waitTicks(20);
            JsonObject bat = node("BAT", 14, 14, 0f, 10f);
            bat.addProperty("start", true);
            writeRoute(ctx, List.of(bat));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            if (act != null) {
                dev.testkit.gametest.SameTick s1 = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 7, 8));
                st = s1;
            }
            long m = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 14.5, 11.5, 14, 14);
            boolean aimed = waitFor(ctx, 120, () -> logHas(m, "now aiming the Spirit Sceptre at the secret bat"));
            ctx.waitTicks(30);
            List<Sample> sm = stopSampling(ctx);
            int down = -1;
            for (String l : LogTap.since(m)) {
                var mt = java.util.regex.Pattern.compile("BAT: (\\d+) uses went down").matcher(l);
                if (mt.find()) {
                    down = Integer.parseInt(mt.group(1));
                }
            }
            String rep = "";
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
                st = null;
                rep = s2.report();
                check(s2.done() > 0 && s2.playerWindows() > 0 && s2.featureWindows() > 0, act
                        + ": his action or the node's use never reached the wire - nothing tested (" + rep + ")");
                check(s2.both() > 0, act + ": no server tick carried both his " + act + " and the node's use (" + rep + ")");
            }
            println("batpresent-grim " + act + ": aimed " + aimed + ", uses before aiming " + down + ", use_item "
                    + count(sm, "use_item") + " " + rep);
            check(aimed, "the sceptre BAT node never aimed at the bat that was already there");
            check(down == 2, "aimed after " + down + " straight-down uses (his rule: exactly 2 first)");
            c.note("batpresent " + act + ": aimed after " + down + " use(s), " + rep);
            noteFlags(c, sm);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
            c.server().command("kill @e[tag=batnode1121]");
            c.server().command("clear @a stick");
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setBatAttackTicks", 100);
                mc.player.getInventory().setSelectedSlot(3);
            });
        }
    }

    /**
     * 62-argrim-1201-both-* (killer560, 2026-12-01: Bat Weapon "Both"). The Hyperion and the Spirit Sceptre in the hotbar, a
     * secret bat (100 max health, NoAI) 3 blocks from the node ({@code inBlast}: inside the Hyperion's blast, so Both takes the
     * Hyperion) or 8 blocks out (outside it, so the sceptre). The node's choice line, the item its first use went out with (the
     * last set_carried_item on the wire before it, WireCapture) and its uses are checked; with an act, his own use / attack /
     * hotbar swap / teleport accept goes into every client tick and the wire must show a server tick carrying both his action
     * and the node's use (a swap shares it too, as batpresent's does). The server emulates no kill: the node ends on its attack ticks,
     * GrimAC (default and experimental) must stay silent.
     */
    private static void caseBatBoth(Session c, dev.testkit.gametest.SameTick.Act actIn, boolean inBlast) {
        // his right click as vanilla sends it (use_item_on then use_item on a block): a bare use_item before the node's block click is PacketOrderN
        final dev.testkit.gametest.SameTick.Act act = actIn == dev.testkit.gametest.SameTick.Act.USE
                ? dev.testkit.gametest.SameTick.Act.USE_CLICK : actIn;
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        // out of the last case's node ring: a route written while he stands in one arms by itself and runs before the case's marks
        tpRel(ctx, 14.5, 6.5, 0f, 0f);
        c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        ctx.waitTicks(10); // the gives and item replaces are server commands: let them land before the hotbar is read
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.call(ar, "setBatWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "BOTH")});
            ModUnderTest.set(ar, "setBatAttackTicks", 60);
        });
        int[] slots = ctx.computeOnClient(mc -> new int[]{
                (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "findHotbarSlot",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, String.class}, new Object[]{mc.player, "HYPERION"}),
                (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "findHotbarSlot",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, String.class}, new Object[]{mc.player, "BAT_WAND"})});
        check(slots[0] >= 0 && slots[1] >= 0 && slots[0] != slots[1], "the Hyperion and the sceptre are not both in the hotbar " + java.util.Arrays.toString(slots));
        int want = inBlast ? slots[0] : slots[1];
        String expect = inBlast ? "Hyperion" : "Spirit Sceptre";
        dev.testkit.gametest.SameTick st = null;
        try {
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 14.5, F + 2.0, inBlast ? 17.5 : 22.5});
            });
            c.server().command("summon minecraft:bat " + at.x + " " + at.y + " " + at.z
                    + " {NoAI:1b,Silent:1b,PersistenceRequired:1b,Tags:[\"batnode1121\"]}");
            c.server().command("attribute @e[tag=batnode1121,limit=1] minecraft:max_health base set 100");
            c.server().command("data merge entity @e[tag=batnode1121,limit=1] {Health:100f}");
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> {
                for (var e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.ambient.Bat b && b.getMaxHealth() == 100f) {
                        return true;
                    }
                }
                return false;
            })), "the 100-health bat never reached the client - nothing measured");
            ctx.waitTicks(20);
            JsonObject bat = node("BAT", 14, 14, 0f, 10f);
            bat.addProperty("start", true);
            writeRoute(ctx, List.of(bat));
            // the last case's killed bat is counted by the mod a few ticks after it goes: forget it once this case's bat is in
            forgetRunMemory(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
            if (hits) {
                // one box around the walk-on spot and the node (3 blocks apart): his crosshair is on it all the way
                tpRel(ctx, 14.5, 11.5, 0f, 0f);
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-3 ~ {width:9f,height:9f,"
                        + "Tags:[\"bbothhit\"]}");
                ctx.waitTicks(2);
            }
            if (act != null) {
                dev.testkit.gametest.SameTick s1 = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? 2 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 7, 8));
                st = s1;
            }
            long m = LogTap.mark();
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            boolean tp = act == dev.testkit.gametest.SameTick.Act.TP;
            if (tp) {
                // the server teleport is what puts him in the node's ring: his accept goes in the tick the node fires
                tpRel(ctx, 14.5, 11.5, 0f, 0f);
                ctx.waitTicks(10);
                // his accept in every tick from before the teleport into the ring on, so one meets the tick the node fires
                for (int i = 0; i < 6; i++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    ctx.waitTicks(1);
                }
                double[] in = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, 14.5, (double) F, 14.4});
                    return new double[]{v.x, v.y, v.z};
                });
                c.hx().call("dungeon.tp", "x", in[0], "y", in[1], "z", in[2], "yaw", lookYaw, "pitch", lookPitch);
            } else {
                walkOnto(ctx, 14.5, 11.5, 14, 14);
            }
            boolean acted = false;
            int step = tp ? 1 : 3;
            for (int t = 0; t < 300; t += step) {
                acted = logHas(m, "BAT acted");
                if (acted && t > 30) {
                    break;
                }
                if (tp) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTicks(step);
            }
            ctx.waitTicks(10);
            List<Sample> sm = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            // The node's use: the first use_item after a set_carried_item to the wanted slot (his own uses and swaps ride the
            // same ticks with slots 7 and 8, so the last swap before the first use of all is his).
            int lastSlot = -1;
            boolean used = false;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                if (x.type().contains("set_carried_item") && x.bytes().length > 0) {
                    int sl = x.bytes()[x.bytes().length - 1];
                    if (sl == want) {
                        lastSlot = sl;
                    }
                } else if (lastSlot == want && x.type().contains("use_item")) {
                    used = true;
                    break;
                }
            }
            String rep = "";
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
                st = null;
                rep = s2.report();
                // The Hyperion's use rides the held use key, and his queued right click consumes that same press, so the two
                // are ONE vanilla use_item: there is no second action to share a tick with (the node still acts, below).
                boolean merged = act == dev.testkit.gametest.SameTick.Act.USE_CLICK && expect.contains("Hyperion");
                check(s2.done() > 0 && s2.playerWindows() > 0 && (merged || s2.featureWindows() > 0), act
                        + ": his action or the node's use never reached the wire - nothing tested (" + rep + ")");
                if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                    // his queued click holds the world actor for its tick (ActionGate): both go out, never in one tick
                    check(s2.both() == 0, act + ": his click and the node's use shared a server tick (" + rep + ")");
                } else if (!merged) {
                    check(s2.both() > 0, act + ": no server tick carried both his action and the node's use (" + rep + ")");
                }
            }
            println("batboth-grim " + act + " " + expect + ": acted " + acted + ", last swap slot before the first use " + lastSlot
                    + " (want " + want + "), use_item " + count(sm, "use_item") + " " + rep);
            check(acted, "the bat node never acted");
            check(logHas(m, "node, Both: " + expect), "Both did not choose the " + expect + ": "
                    + LogTap.since(m).stream().filter(l -> l.contains("Both")).limit(3).toList());
            check(used && count(sm, "use_item") > 0, "no use went out");
            check(used, "no use went out after a swap to the " + expect + "'s slot " + want);
            c.note("batboth " + act + ": " + expect + " (slot " + want + "), use_item " + count(sm, "use_item") + " " + rep);
            noteFlags(c, sm);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test"}));
            c.server().command("kill @e[tag=batnode1121]");
            c.server().command("kill @e[tag=bbothhit]");
            c.server().command("clear @a stick");
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.call(ar, "setBatWeapon", new Class<?>[]{enumClass("CryptWeapon")},
                        new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon", "HYPERION")});
                ModUnderTest.set(ar, "setBatAttackTicks", 100);
                mc.player.getInventory().setSelectedSlot(3);
            });
        }
    }

    /**
     * mod ar-bridges-bat-1017 (killer560, 2026-10-17: Kill Mimic's Spirit Sceptre, two uses straight down, then the rest
     * aimed at the mimic, in every room). A trapped chest five blocks up and a block across (within the server's block
     * reach - the first version stood it 2.5 across and the harness's own click drew FarPlace and RotationPlace),
     * clicked by hand with the body turned to it; a baby zombie (NoAI, invulnerable: the uses are what is measured) stands on it as the mimic. The
     * first two uses go at pitch 90.0, then the body turns to the mimic and the uses go along the look the server has
     * heard, until the Mimic Timeout. Against GrimAC: nothing.
     */
    private static void caseMimicAim(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        int timeout0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getMimicTimeoutTicks"));
        ctx.runOnClient(mc -> {
            ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "SPIRIT_SCEPTRE")});
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setMimicTimeoutTicks", 40);
        });
        try {
            setBlocks(ctx, Map.of(new int[]{13, F + 5, 22}, "minecraft:trapped_chest"));
            tpRel(ctx, 14.5, 23.5, 0f, -50f);
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(3);
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 5, 22);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 at = new Vec3(chest.getX() + 0.5, chest.getY() + 0.05, chest.getZ() + 0.5);
                double dx = at.x - eye.x;
                double dy = at.y - eye.y;
                double dz = at.z - eye.z;
                float ly = (float) -Math.toDegrees(Math.atan2(dx, dz));
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(ly - mc.player.getYRot()));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(3);
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> {
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 5, 22);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(chest.getX() + 0.5, chest.getY(), chest.getZ() + 0.5), Direction.DOWN, chest, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            BlockPos top = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 6, 22));
            c.server().command(String.format(Locale.ROOT, "summon minecraft:zombie %d %d %d {IsBaby:1b,NoAI:1b,NoGravity:1b,"
                    + "Invulnerable:1b,PersistenceRequired:1b}", top.getX(), top.getY(), top.getZ()));
            waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            boolean done = waitFor(ctx, 160, () -> logHas(m, "Kill Mimic done"));
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            printTrace("mimicaim", s);
            int down = 0;
            int aimed = 0;
            for (String l : LogTap.since(m)) {
                if (l.contains("Kill Mimic")) {
                    println("  " + l);
                }
                if (l.contains("Spirit Sceptre used straight down")) {
                    down++;
                }
                if (l.contains("Spirit Sceptre used at the mimic")) {
                    aimed++;
                }
            }
            c.note(String.format(Locale.ROOT, "mimicaim: %d use(s) straight down, %d at the mimic, %d use_item, done %s",
                    down, aimed, count(s, "use_item"), done));
            check(logHas(m, "watching for its mimic"), "the trapped-chest click was not seen");
            check(down == 2, down + " use(s) went straight down, expected 2");
            check(aimed >= 2, "only " + aimed + " use(s) went at the mimic");
            check(done, "Kill Mimic did not finish (Mimic Timeout)");
            noteFlags(c, s);
        } finally {
            c.server().command("kill @e[type=minecraft:zombie]");
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                        new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "OFF")});
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setMimicTimeoutTicks", timeout0);
            });
        }
    }

    /**
     * killmimic-both-1203 (killer560, 2026-12-03: "the both option ... is still missing" on Kill Mimic). Kill Mimic = Both: a
     * trapped chest five blocks up is clicked by hand and an invulnerable NoAI baby zombie stands on it as the mimic, so it
     * survives the Hyperion: the wire must show the swap to the Hyperion and its use, then the swap to the Spirit Sceptre and
     * its uses (the Mimic Timeout ends it). {@code hype} false: only the sceptre is in the hotbar, and it is used alone with no
     * Hyperion swap. {@code act}: his own action in the same ticks (right click, left click on an entity, hotbar scroll,
     * server teleport) on default and experimental GrimAC; nothing may flag.
     */
    private static void caseMimicBoth(Session c, boolean hype, dev.testkit.gametest.SameTick.Act actIn) {
        final dev.testkit.gametest.SameTick.Act act = actIn == dev.testkit.gametest.SameTick.Act.USE
                ? dev.testkit.gametest.SameTick.Act.USE_CLICK : actIn;
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        if (!hype) {
            c.server().command("clear @a minecraft:iron_sword[custom_data~{id:\"HYPERION\"}]");
        }
        c.server().command("item replace entity @a hotbar.6 with stick");
        c.server().command("item replace entity @a hotbar.7 with stick");
        ctx.waitTicks(10);
        int timeout0 = ctx.computeOnClient(mc -> ModUnderTest.getInt(ModUnderTest.config(AR_CONFIG), "getMimicTimeoutTicks"));
        ctx.runOnClient(mc -> {
            ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "BOTH")});
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setMimicTimeoutTicks", 40);
        });
        int[] slots = ctx.computeOnClient(mc -> new int[]{
                (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "findHotbarSlot",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, String.class}, new Object[]{mc.player, "HYPERION"}),
                (Integer) ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "findHotbarSlot",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, String.class}, new Object[]{mc.player, "BAT_WAND"})});
        check((slots[0] >= 0) == hype && slots[1] >= 0, "the hotbar is not as the case wants it (hype " + hype + "): "
                + java.util.Arrays.toString(slots));
        dev.testkit.gametest.SameTick st = null;
        try {
            setBlocks(ctx, Map.of(new int[]{13, F + 5, 22}, "minecraft:trapped_chest"));
            tpRel(ctx, 14.5, 23.5, 0f, -50f);
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(6);
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 5, 22);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 at = new Vec3(chest.getX() + 0.5, chest.getY() + 0.05, chest.getZ() + 0.5);
                double dx = at.x - eye.x;
                double dy = at.y - eye.y;
                double dz = at.z - eye.z;
                float ly = (float) -Math.toDegrees(Math.atan2(dx, dz));
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(ly - mc.player.getYRot()));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(3);
            long m = LogTap.mark();
            ctx.runOnClient(mc -> dev.testkit.harness.WireCapture.start());
            startSampling(ctx);
            ctx.runOnClient(mc -> {
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 5, 22);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(chest.getX() + 0.5, chest.getY(), chest.getZ() + 0.5), Direction.DOWN, chest, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            BlockPos top = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 6, 22));
            c.server().command(String.format(Locale.ROOT, "summon minecraft:zombie %d %d %d {IsBaby:1b,NoAI:1b,NoGravity:1b,"
                    + "Invulnerable:1b,PersistenceRequired:1b}", top.getX(), top.getY(), top.getZ()));
            waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // one box around him: his crosshair is on it whichever way Kill Mimic turns
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-3 ~ {width:9f,height:9f,"
                        + "Tags:[\"bbothhit\"]}");
                ctx.waitTicks(2);
            }
            if (act != null) {
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                        act == dev.testkit.gametest.SameTick.Act.USE_CLICK || act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 6, 7));
            }
            boolean done = false;
            for (int t = 0; t < 160 && !done; t++) {
                if (act == dev.testkit.gametest.SameTick.Act.TP) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTicks(1);
                done = logHas(m, "Kill Mimic done");
            }
            ctx.waitTicks(10);
            List<Sample> s = stopSampling(ctx);
            List<dev.testkit.harness.WireCapture.Sent> wire = ctx.computeOnClient(mc -> {
                List<dev.testkit.harness.WireCapture.Sent> l = dev.testkit.harness.WireCapture.snapshot();
                dev.testkit.harness.WireCapture.stop();
                return l;
            });
            // swap to a weapon slot, then a use_item before the next swap: the feature's uses (his ride slots 6 and 7)
            int hypeUses = 0;
            int batUses = 0;
            int cur = -1;
            for (dev.testkit.harness.WireCapture.Sent x : wire) {
                if (x.type().contains("set_carried_item") && x.bytes().length > 0) {
                    cur = x.bytes()[x.bytes().length - 1];
                } else if (x.type().contains("use_item") && !x.type().contains("use_item_on")) {
                    if (cur == slots[0]) {
                        hypeUses++;
                    } else if (cur == slots[1]) {
                        batUses++;
                    }
                }
            }
            if (act == dev.testkit.gametest.SameTick.Act.SWAP) {
                // his swaps scramble the slot the wire shows; the feature's own log lines count its uses
                hypeUses = (int) LogTap.since(m).stream().filter(l -> l.contains("Hyperion used straight down")).count();
                batUses = (int) LogTap.since(m).stream().filter(l -> l.contains("Spirit Sceptre used")).count();
            }
            String rep = "";
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                ctx.runOnClient(mc -> s2.close());
                st = null;
                rep = s2.report();
                check(s2.done() > 0 && s2.playerWindows() > 0 && s2.featureWindows() > 0, act
                        + ": his action or the feature's use never reached the wire - nothing tested (" + rep + ")");
                // his attack or right click goes first and the feature's use the tick after (PacketOrderI / N): no shared tick
                if (act == dev.testkit.gametest.SameTick.Act.SWAP || act == dev.testkit.gametest.SameTick.Act.TP) {
                    check(s2.both() > 0, act + ": no server tick carried both his action and a Kill Mimic use (" + rep + ")");
                }
            }
            // his repeated chest clicks can start another cycle: with his clicks stopped it times out and hands the slot back
            for (int t = 0; t < 100 && ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot()) < 6; t++) {
                ctx.waitTicks(1);
            }
            boolean hypeLogged = logHas(m, "Hyperion used straight down (use 1");
            boolean batDown = logHas(m, "Spirit Sceptre used straight down");
            boolean batAimed = logHas(m, "Spirit Sceptre used at the mimic");
            int sel = ctx.computeOnClient(mc -> mc.player.getInventory().getSelectedSlot());
            c.note(String.format(Locale.ROOT, "mimicboth hype=%s %s: wire uses Hyperion %d, sceptre %d, logged hype %s, sceptre down %s aimed %s, done %s, ends on slot %d %s",
                    hype, act, hypeUses, batUses, hypeLogged, batDown, batAimed, done, sel + 1, rep));
            check(logHas(m, "watching for its mimic"), "the trapped-chest click was not seen");
            if (hype) {
                check(hypeLogged && hypeUses >= 1, "the Hyperion was not used first (logged " + hypeLogged + ", wire " + hypeUses + ")");
                check(logHas(m, "Spirit Sceptre from slot"), "the sceptre did not follow the Hyperion on a mimic that survived it");
            } else {
                check(!logHas(m, "Hyperion used") && hypeUses == 0, "a Hyperion use went out with no Hyperion in the hotbar");
            }
            check(batUses >= 2 && batDown && batAimed, "the sceptre's uses (wire " + batUses + ", straight down " + batDown
                    + ", at the mimic " + batAimed + ") did not follow");
            check(done, "Kill Mimic did not finish (Mimic Timeout)");
            check(sel == 6 || sel == 7, "Kill Mimic did not put his slot back (holding slot " + (sel + 1) + ")");
            noteFlags(c, s);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            c.server().command("kill @e[type=minecraft:zombie]");
            c.server().command("kill @e[tag=bbothhit]");
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                        new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "OFF")});
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setMimicTimeoutTicks", timeout0);
            });
        }
    }

    /** archmimic-1206: Auto Clear on, Auto Routes OFF, his click on a trapped chest: Kill Mimic still uses the Hyperion. */
    private static void caseMimicNoRoutes(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]"); // an earlier mimic case clears it
        String acCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        ctx.runOnClient(mc -> {
            ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                    new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "HYPERION")});
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config(acCfg), "setEnabled", true);
        });
        try {
            setBlocks(ctx, Map.of(new int[]{13, F, 22}, "minecraft:trapped_chest"));
            tpRel(ctx, 14.5, 20.5, 0f, 0f);
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F, 22);
                Vec3 eye = mc.player.getEyePosition();
                Vec3 at = new Vec3(chest.getX() + 0.5, chest.getY() + 0.5, chest.getZ() + 0.5);
                double dx = at.x - eye.x;
                double dy = at.y - eye.y;
                double dz = at.z - eye.z;
                mc.player.setYRot((float) -Math.toDegrees(Math.atan2(dx, dz)));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
            });
            ctx.waitTicks(3);
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> {
                BlockPos chest = real(ModUnderTest.staticCall(FRAME, "current"), 13, F, 22);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(chest.getX() + 0.5, chest.getY() + 1, chest.getZ() + 0.5), Direction.UP, chest, false));
                dev.testkit.compat.McCompat.swingArm(mc.player);
            });
            BlockPos top = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), 13, F + 1, 22));
            c.server().command(String.format(Locale.ROOT, "summon minecraft:zombie %d %d %d {IsBaby:1b,NoAI:1b,"
                    + "Invulnerable:1b,PersistenceRequired:1b}", top.getX(), top.getY(), top.getZ()));
            waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            boolean done = waitFor(ctx, 120, () -> logHas(m, "Kill Mimic done"));
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("mimic-noroutes", s);
            check(logHas(m, "watching for its mimic"), "the trapped-chest click was not seen");
            check(logHas(m, "used straight down"), "Kill Mimic never used the Hyperion with Auto Routes off");
            check(done, "Kill Mimic did not finish");
            c.note("mimic-noroutes: Auto Routes off, Auto Clear on, " + count(s, "use_item") + " use_item");
            noteFlags(c, s);
        } finally {
            c.server().command("kill @e[type=minecraft:zombie]");
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic", new Class<?>[]{enumClass("KillMimic")},
                        new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic", "OFF")});
                ModUnderTest.set(ModUnderTest.config(acCfg), "setEnabled", false);
            });
        }
    }

    /** Kill Mimic (Hyperion): an empty-hand node clicks a trapped chest, the blade is used straight down. */
    private static void caseMimic(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic",
                new Class<?>[]{enumClass("KillMimic")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic",
                        "HYPERION")}));
        try {
            setBlocks(ctx, Map.of(new int[]{13, F, 22}, "minecraft:trapped_chest"));
            JsonObject chest = node("USE_ITEM", 10, 22, -90f, 20f);
            chest.addProperty("start", true);
            writeRoute(ctx, List.of(chest));
            long m = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 7.5, 22.5, 10, 22);
            boolean opened = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            boolean killed = waitFor(ctx, 120, () -> logHas(m, "Kill Mimic done"));
            ctx.waitTicks(5);
            List<Sample> s = stopSampling(ctx);
            printTrace("mimic", s);
            check(opened, "the empty-hand node did not open the trapped chest");
            check(logHas(m, "used straight down"), "Kill Mimic never used the Hyperion");
            check(killed, "Kill Mimic did not finish");
            c.note("mimic: trapped chest clicked by an empty-hand node, Hyperion used straight down ("
                    + count(s, "use_item") + " use_item)");
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic",
                    new Class<?>[]{enumClass("KillMimic")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic",
                            "OFF")}));
        }
    }

    /**
     * Auto Clear (mod 2026-10-06) on GrimAC: three starred mobs ({@code dungeon.starred}: a zombie and its marker star
     * stand, as Hypixel shows one) in the arena with its middle wall up - one in the open 7 blocks away, one standing
     * INSIDE the middle wall, one behind it - and {@code AutoClearFeature.clearRoom(room)} with the Hyperion. The server
     * emulates Wither Impact ({@code HxAbilities.witherImpact}: 10-block dash, 6-block blast). All three must die to the
     * blasts (no entity packet at all), clearRoom must call onDone (no dungeon map here, so the room is done once no
     * starred mob is left in sight), and GrimAC is read for the whole stretch.
     */
    private static void caseAutoClear(Session c) {
        caseAutoClear(c, null, false);
    }

    /**
     * Starred mobs an earlier case left alive (achype4-1117: run after 62-argrim-1020-acbat, 62-argrim-1117-achype's plan saw 6
     * mobs, not its 3, and etherwarped): their zombies and their invisible marker name stands go before a case places its own.
     */
    private static void clearStarred(Session c) {
        c.server().command("kill @e[type=minecraft:zombie]");
        c.server().command("kill @e[type=minecraft:armor_stand,nbt={Marker:1b,Invisible:1b}]");
        c.ctx().waitTicks(3);
    }

    /**
     * achype4-1117: with {@code act} (or {@code second}) his action goes into every tick from Auto Clear's first landing
     * pre-aim on (the Hyperion swap and the straight-down turn while the last etherwarp is in flight), so it shares the
     * pre-aim's and the landing cast's ticks; {@code second} calls clearRoom again on that line. Requires the pre-aim acted.
     */
    /**
     * achype6: the same start for every row. Auto Clear's learned chain link time ({@code linkMean}) carries over from the
     * cases before, so a row could chain or not by the order it ran in; it goes back to its start value. With {@code lag},
     * 100 ms of latency: on the local server the last landing confirms within a tick of the last warp, which leaves the
     * landing pre-aim (and his action armed by it) no tick to act in. Returns {@code lag}; the case removes it.
     */
    private static boolean acDeterministic(ClientGameTestContext ctx, boolean lag) {
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("autoclear.AutoClearFeature", "linkMean", 3.0));
        if (lag) {
            ZpewCampaignTests.latency(ctx, 100);
        }
        return lag;
    }

    private static void caseAutoClear(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        clearStarred(c);
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
        });
        boolean lag = acDeterministic(ctx, act != null || second);
        tpRel(ctx, 5.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        // Every two mobs more than 10.6 blocks apart (mod ac-optimize-1015): no one standing block reaches two of them with
        // the 6-block blast, so Auto Clear's fewest-repositions plan is one block a mob and the open one is a hop.
        double[][] spots = {{11.5, 8.5}, {15.5, 21.5}, {22.5, 9.5}};
        String[] what = {"in the open, 9 blocks away", "inside the middle wall", "behind the middle wall"};
        List<JsonObject> mobs = new ArrayList<>();
        for (double[] sp : spots) {
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
            });
            mobs.add(c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z).getAsJsonObject());
        }
        ctx.waitTicks(20);
        int seen = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature",
                "starredMobs", new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})).size());
        println("autoclear: " + mobs.size() + " starred mob(s) placed, " + seen + " resolved by the client: " + mobs);
        JsonObject before = stats();
        java.util.concurrent.atomic.AtomicReference<String> done = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
        long m = LogTap.mark();
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        startSampling(ctx);
        String landLine = "[AutoClear] Hyperion ready for the landing";
        dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(
                // His swap every tick for the whole clear leaves Auto Clear no tick to take the Hyperion back (it never
                // swaps over his), so it skipped the last mob after 80 ticks (achype6): every third tick, like his USE.
                // His open-and-click every tick for the whole clear likewise leaves no tick the server hears the sneak a
                // trip's etherwarp waits for (the mod yields its sneak to his menu click on purpose, MultiActionsC), so a
                // kill plan that needs one trip after the landing never ran (originfails-1204, acland-openclick): every third.
                act, act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.SWAP
                        || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK ? 3 : 1,
                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                        || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                .armedBy(() -> logHas(m, landLine)));
        Runnable go = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class,
                Runnable.class, java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> done.set("done"),
                (java.util.function.Consumer<String>) gaveUp::set}));
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        if (hits) {   // an entity under his crosshair whatever Auto Clear turns him to (no collision, moved onto him each tick)
            c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                    + "Tags:[\"aclandhit\"]}");
            ctx.waitTicks(2);
        }
        go.run();
        boolean[] restarted = {false};
        boolean finished = waitFor(ctx, 900, () -> {
            if (hits) {
                c.server().command("execute as @e[tag=aclandhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP && logHas(m, landLine)) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            if (second && !restarted[0] && logHas(m, landLine)) {
                restarted[0] = true;
                go.run();
            }
            return !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"));
        });
        if (hits) {
            c.server().command("kill @e[tag=aclandhit]");
        }
        if (!finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
        }
        ctx.waitTicks(5);
        if (lag) {
            ZpewCampaignTests.latency(ctx, 0);
        }
        if (st != null) {
            dev.testkit.gametest.SameTick.judge(c, st, "achype4 landing " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        if (act != null || second) {
            check(logHas(m, landLine), "the landing pre-aim never acted (no '" + landLine + "')");
        }
        List<Sample> s = stopSampling(ctx);
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false));
        List<String> states = new ArrayList<>();
        for (JsonObject mob : mobs) {
            states.add(c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                    mob.get("stand").getAsString()).getAsString());
        }
        int interacts = 0;
        for (Sample x : s) {
            interacts += (int) x.out().stream().filter(p -> p.contains("interact")).count();
        }
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]")) {
                println("  " + l.replaceAll("^.*?\\[AutoClear\\]", "[AutoClear]"));
            }
        }
        printTrace("autoclear", s);
        println("autoclear: " + (finished ? "finished" : "STILL RUNNING") + ", onDone=" + done.get() + " onGiveUp="
                + gaveUp.get() + ", mobs " + states + ", Wither Impacts " + delta(before, "witherImpacts") + " (hits "
                + delta(before, "witherHits") + "), etherwarps " + delta(before, "etherwarps") + ", use_item "
                + count(s, "use_item") + ", entity packets " + interacts + String.format(Locale.ROOT,
                ", moved %.1f blocks", start.distanceTo(end)));
        for (int i = 0; i < mobs.size(); i++) {
            check(!"alive".equals(states.get(i)), "the starred mob " + what[i] + " is still alive");
        }
        check(seen >= 3, "the client resolved only " + seen + " of the 3 starred mobs - nothing to clear");
        check(interacts == 0, interacts + " entity packet(s): a melee hit or an entity click");
        check(delta(before, "witherImpacts") > 0, "the server saw no Wither Impact");
        boolean hopped = logHas(m, "[AutoClear] hop toward");
        boolean hopLanded = hopped && !logHas(m, "never landed");
        // A standing block that reaches two mobs is fewer repositions than a hop toward one (mod ac-optimize-1015): then
        // the plan takes it and no hop is owed; a hop that went must still have landed.
        boolean shared = false;
        for (String l : LogTap.since(m)) {
            shared |= l.contains("[AutoClear] reposition plan") && java.util.regex.Pattern.compile(" x[2-9]").matcher(l).find();
            // The kill planner can beat the old choice with casts across and warps (acwait-1203: its old-choice price moves
            // 16-18 ticks run to run, on origin too); then no hop is owed either.
            shared |= l.contains("[AutoClear] kill plan for") && l.contains(" vs the old choice ~");
        }
        println("autoclear: Hyperion hop tried " + hopped + ", every hop landed " + hopLanded + ", a planned block"
                + " reaching two or more mobs " + shared);
        check(hopped ? hopLanded : shared, "no Hyperion hop, or one that never landed (the server's dash did not move him)");
        check(finished && done.get() != null && gaveUp.get() == null, "clearRoom ended onDone=" + done.get()
                + " onGiveUp=" + gaveUp.get());
        c.note("autoclear: 3 starred mobs (open, in a wall, behind a wall) killed by " + delta(before, "witherImpacts")
                + " Wither Impact(s) and " + delta(before, "etherwarps") + " etherwarp(s), no entity packet");
        noteFlags(c, s);
    }

    /**
     * achype-1117 (killer560: "it only hyped straight down never across to other boxes"): three starred zombies in the open
     * arena, A 4 blocks ahead (in reach of a cast where he stands), B 8 past A (not), C off to the side of B. One Wither
     * Impact along a look that lands between A and B reaches both (Auto Clear logs "Wither Impact across"), and C is the
     * next link of the cast chain: no etherwarp at all. With {@code act} his own action goes into every tick from the first
     * cast on ({@link dev.testkit.gametest.SameTick}, Expect ACTED: both on the wire, GrimAC decides); {@code second} calls
     * clearRoom again after the first cast. GrimAC is read for the whole stretch (both configs: the experimental checkout).
     */
    /** ackilllogic-1122 probe layouts (arena x, z of each starred mob; he starts at 6.5, 15.5 facing +x). */
    static final double[][][] PLAN_LAYOUTS = planLayouts();

    private static double[][][] planLayouts() {
        List<double[][]> out = new ArrayList<>(List.of(
                new double[][]{{13.5, 9.5}, {13.5, 21.5}, {24.5, 9.5}, {24.5, 21.5}},
                new double[][]{{11.5, 5.5}, {11.5, 25.5}, {24.5, 15.5}},
                new double[][]{{9.5, 22.5}, {20.5, 6.5}, {24.5, 24.5}, {16.5, 15.5}},
                new double[][]{{12.5, 15.5}, {19.5, 15.5}, {25.5, 15.5}, {12.5, 24.5}},
                new double[][]{{6.5, 24.5}, {6.5, 6.5}, {25.5, 6.5}, {25.5, 24.5}},
                new double[][]{{14.5, 5.5}, {17.5, 8.5}, {14.5, 25.5}, {17.5, 22.5}, {25.5, 15.5}}));
        java.util.Random r = new java.util.Random(1122);
        for (int i = 0; i < 10; i++) {
            List<double[]> l = new ArrayList<>();
            while (l.size() < 5) {
                double[] p = {5.5 + r.nextInt(21), 5.5 + r.nextInt(21)};
                boolean ok = Math.hypot(p[0] - 6.5, p[1] - 15.5) > 7;
                for (double[] q : l) {
                    ok &= Math.hypot(p[0] - q[0], p[1] - q[1]) >= 3;
                }
                if (ok) {
                    l.add(p);
                }
            }
            out.add(l.toArray(new double[0][]));
        }
        return out.toArray(new double[0][][]);
    }

    /** ackilllogic-1122: runs Auto Clear on every probe layout and prints whether the room kill plan acted. */
    private static void casePlanProbe(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        int took = 0;
        int unfinished = 0;
        for (int li = 0; li < PLAN_LAYOUTS.length; li++) {
            resetRoutes(ctx);
            arena(ctx, false);
            clearStarred(c);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(autoCfg);
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setHyperionHops", true);
                ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                        .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
                mc.player.getInventory().setSelectedSlot(4);
            });
            acDeterministic(ctx, false);
            tpRel(ctx, 6.5, 15.5, -90f, 0f);
            ctx.waitTicks(10);
            for (double[] sp : PLAN_LAYOUTS[li]) {
                Vec3 at = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
                });
                c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z);
            }
            ctx.waitTicks(20);
            int moves0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "killPlanMoves"));
            long m = LogTap.mark();
            ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class,
                    Runnable.class, java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> { },
                    (java.util.function.Consumer<String>) x -> { }}));
            boolean finished = waitFor(ctx, 400, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy")));
            if (!finished) {
                unfinished++;
                ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
            }
            int moves = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "killPlanMoves")) - moves0;
            took += moves > 0 ? 1 : 0;
            StringBuilder lay = new StringBuilder();
            for (double[] sp : PLAN_LAYOUTS[li]) {
                lay.append(" ").append(sp[0]).append("/").append(sp[1]);
            }
            println("PLANPROBE layout " + li + ":" + lay + " -> plan moves " + moves + (finished ? "" : " (NOT FINISHED)"));
            for (String l : LogTap.since(m)) {
                if (l.contains("kill plan for") || l.contains("(room plan)") || l.contains("room time:")) {
                    println("PLANPROBE   " + l.replaceAll("^.*?\\[AutoClear\\]", "[AutoClear]"));
                }
            }
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false));
            ctx.waitTicks(5);
        }
        c.note("layouts where the plan acted: " + took + " of " + PLAN_LAYOUTS.length + ", not finished " + unfinished);
        c.check(unfinished == 0, unfinished + " of " + PLAN_LAYOUTS.length + " layouts never finished the room (Auto Clear stayed busy)");
        c.check(took >= 2, "the kill plan moved on only " + took + " of " + PLAN_LAYOUTS.length + " layouts (2 on 12-01: layouts 2 and 4; 0 means the plan never acts)");
        try {   // acnohype-1125: walks whose first keys waited out a teleport's own tick (absent on an older jar)
            c.note("walk starts held off a teleport tick: " + ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    "com.killer560.hub.pathfinding.ShortWalk", "teleportHolds")));
        } catch (Throwable e) {   // an older jar has no such counter
            c.note("walk starts held off a teleport tick: n/a");
        }
    }

    private static void caseAutoClearHype(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        caseAutoClearHype(c, act, second, false);
    }

    private static void caseAutoClearHype(Session c, dev.testkit.gametest.SameTick.Act act, boolean second, boolean chain) {
        caseAutoClearHype(c, act, second, chain, false);
    }

    /** The last plan row's room took a kill plan (its "step(s)" line came): false = his click was never armed. */
    private static volatile boolean planTaken;

    /**
     * 62-argrim-1122-same-plan-use: his click is armed by the plan's own line. Auto Clear asks for a plan once per state and
     * never waits for it (KillPlanner), so when the planner thread answers after the first cheap Hyperion hop (6-core second
     * PC, floor graph warming beside it: hop1202-f11x3-def "kill plan: the old choice (~11 ticks) kept", a pass shows
     * "5 step(s) ~23 vs ~27") the room is cleared by hops with no plan and nothing of his click is tested. Such a row is
     * staged again (up to 4 tries); a row whose plan came is judged as before, a fourth miss still fails.
     */
    private static void planUseRow(Session c) {
        for (int attempt = 1; ; attempt++) {
            planTaken = true;
            try {
                caseAutoClearHype(c, dev.testkit.gametest.SameTick.Act.USE_CLICK, false, false, true);
                return;
            } catch (AssertionError e) {
                if (planTaken || attempt >= 4 || !String.valueOf(e.getMessage()).contains("his action never went in")) {
                    throw e;
                }
                c.note("try " + attempt + ": Auto Clear took no kill plan (hops cleared the room first), staged again");
            }
        }
    }

    /** {@code plan}: PLAN_LAYOUTS[4], where the room kill plan acts (ackilllogic-1122); handled like the chain layout. */
    private static void caseAutoClearHype(Session c, dev.testkit.gametest.SameTick.Act act, boolean second, boolean chain,
            boolean plan) {
        caseAutoClearHype(c, act, second, chain, plan, null);
    }

    /** 62-argrim-1127-same-latesearch-*: the trip row with every search handed back between ticks; the late start must act. */
    private static void caseLateSearch(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        String ce = "com.killer560.hub.livemap.autoclear.ClearExecutor";
        // Every trip of this arena is one straight warp, which skips the planner: without testSearchEveryTrip no search
        // ran, and only USE / OPEN_CLICK (whose replans search) ever reached the late start (lane1127-1425: swap, tp and
        // second counted 0; their earlier 1s were a hand-back left over from the case before, now cleared by the switch).
        int l0 = c.ctx().computeOnClient(mc -> {
            ModUnderTest.staticCall(ce, "testSearchEveryTrip", new Class<?>[]{boolean.class}, new Object[]{true});
            ModUnderTest.staticCall(ce, "testLateSearch", new Class<?>[]{boolean.class}, new Object[]{true});
            return (Integer) ModUnderTest.staticCall(ce, "lateSearchStarts");
        });
        try {
            caseAutoClearHype(c, act, second, false, true, "[AutoClear] etherwarp toward");
        } finally {
            c.ctx().runOnClient(mc -> {
                ModUnderTest.staticCall(ce, "testLateSearch", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(ce, "testSearchEveryTrip", new Class<?>[]{boolean.class}, new Object[]{false});
            });
        }
        int late = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(ce, "lateSearchStarts")) - l0;
        c.note("trips searched late that went from the next START: " + late);
        check(late > 0, "no searched trip went from the START after its late hand-back (the late start was not tested)");
    }

    /**
     * 62-argrim-1127-same-lastcast-*: the trip row (hops off, so casts go in place; with hops on every cast is a room plan
     * hop and nothing primes, 2026-11-27 run grimdef1); the room's last cast in place must hold the sneak. The way-out
     * wait primes of the same trips are printed.
     */
    private static void caseLastCast(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        int p0 = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "primedLastCastTicks"));
        int w0 = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "primedWaitTicks"));
        long mark = LogTap.mark();
        caseAutoClearHype(c, act, second, false, true, "[AutoClear] etherwarp toward");
        int primed = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "primedLastCastTicks")) - p0;
        int waits = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "primedWaitTicks")) - w0;
        c.note("ticks the room's last cast held the sneak: " + primed + ", ticks a way-out wait or roam held it: " + waits);
        if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK) {
            // His menu opens and shuts inside one tick's end, so a prime may go before it; his click then stands him up
            // first (Grim's MultiActionsC is the check). The trips must not starve under his clicks every 3 ticks.
            check(!logHas(mark, "gave up: no etherwarp path"), "Auto Clear gave the room up under his clicks (the trips starved)");
            return;
        }
        check(primed > 0, "the room's last cast in place never held the sneak (the prime was not tested)");
    }

    private static int acCount(ClientGameTestContext ctx, String cls, String method) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(cls, method);
            } catch (RuntimeException | Error e) {
                return -1;
            }
        });
    }

    /** {@link #caseAutoClearHype}'s SameTick also puts his action in on every tick this holds; null = never. */
    private static java.util.function.BooleanSupplier acForce;

    /** Run every tick {@link #caseAutoClearHype} waits (62-argrim-1128-castahead-stall's lag spike); null = nothing. */
    private static Runnable acEachTick;

    /**
     * 62-argrim-1128-*castahead* (mod ac-cast-ahead-1128): the trip row (hops off, a cast in place after each trip) at
     * 150 ms each way, so every landing's answer is ticks away when the trip's last warp has gone. The cast must go out
     * ahead of that answer ({@code AutoClearFeature.castsAhead}), each as one use on the wire
     * ({@code ClearExecutor.usesAhead}, a Hyperion use line of util/RightClick each). {@code stall}: the connection is
     * frozen both ways for 900 ms as the first trip starts, so warp, cast and answers all arrive late together.
     */
    private static void caseCastAhead(Session c, dev.testkit.gametest.SameTick.Act act, boolean second, boolean stall) {
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String ce = "com.killer560.hub.livemap.autoclear.ClearExecutor";
        ClientGameTestContext ctx = c.ctx();
        // Read tolerantly: a jar from before the cast ahead (an origin check of GrimAC's verdict) has none of these.
        int a0 = acCount(ctx, auto, "castsAhead");
        int u0 = acCount(ctx, ce, "usesAhead");
        int h0 = acCount(ctx, auto, "turnsHandedBack");
        long m = LogTap.mark();
        boolean[] spiked = {false};
        ZpewCampaignTests.latency(ctx, 150);
        if (stall) {
            acEachTick = () -> {
                if (!spiked[0] && logHas(m, "[AutoClear] etherwarp toward")) {
                    spiked[0] = true;
                    ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.start(900L));
                }
            };
        }
        if (act == dev.testkit.gametest.SameTick.Act.USE_CLICK && a0 >= 0) {
            // His right click also in the END of every tick a cast went ahead: it is sent the tick after, while the look
            // is still held down for that landing (a click every third tick met it in under half the runs).
            int[] seen = {a0};
            acForce = () -> {
                int n;
                try {
                    n = (Integer) ModUnderTest.staticCall(auto, "castsAhead");
                } catch (RuntimeException | Error e) {
                    return false;
                }
                boolean went = n > seen[0];
                seen[0] = n;
                return went;
            };
        }
        try {
            caseAutoClearHype(c, act, second, false, true, "[AutoClear] etherwarp toward");
        } finally {
            acEachTick = null;
            acForce = null;
            ZpewCampaignTests.latency(ctx, 0);
        }
        int casts = acCount(ctx, auto, "castsAhead") - a0;
        int uses = acCount(ctx, ce, "usesAhead") - u0;
        int handed = acCount(ctx, auto, "turnsHandedBack") - h0;
        int shared = dev.testkit.gametest.SameTick.lastBoth();
        if (a0 < 0) {
            c.note("a jar without the cast ahead: only GrimAC's verdict on this row counts (ticks shared " + shared + ")");
            return;
        }
        List<String> since = LogTap.since(m);
        long lines = since.stream().filter(l -> l.contains("[AutoClear] Wither Impact in place sent ahead of the landing")).count();
        long hypeUses = since.stream().filter(l -> l.contains("[RightClick] use seq") && l.contains("with HYPERION")).count();
        long corrections = since.stream().filter(l -> l.contains("[Path] off the plan:")).count();
        c.note("casts ahead of the landing " + casts + " (lines " + lines + "), uses ahead on the wire " + uses
                + ", Hyperion uses " + hypeUses + ", trips off the plan " + corrections);
        check(casts > 0, "no Wither Impact went ahead of a landing (the cast ahead was not tested)");
        if (act == dev.testkit.gametest.SameTick.Act.USE_CLICK && h0 >= 0) {
            // His block click while the look is held down for the landing: the look must have been handed back for it.
            c.note("ticks the held-down look was handed back for his click: " + handed);
            check(handed > 0, "his click never met the look held down for a landing (the hand-back was not tested)");
        } else if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK || act == dev.testkit.gametest.SameTick.Act.TP) {
            // Not SWAP: the trip yields its tick to his hotbar key, so the two never share one (as in the 1127 rows).
            check(shared > 0, "no server tick carried both his " + act + " and a packet of the trip's (nothing tested)");
        }
        check(uses == casts && lines == casts && hypeUses >= casts, "casts ahead " + casts + " but uses ahead " + uses
                + ", lines " + lines + ", Hyperion uses on the wire " + hypeUses);
        if (stall) {
            check(spiked[0] && dev.testkit.harness.LagSpike.held() >= 0 && dev.testkit.harness.LagSpike.releasedAt() > 0,
                    "the lag spike never ran");
        }
    }

    /**
     * 62-argrim-1129-walkout / -same-walkout-* (mod ap-blood-melon-1129, his Melon run 11-29): he stands at (6.7, 20.93) in
     * the block of a three-high oak fence post at (6, 20), off the post's box but with his feet and eye in its block. The
     * planner reads that block as a wall, so the trip to the route's start node finds no etherwarp path; Auto Secret must
     * walk him out of the post's block (ShortWalk keys) and send the trip the tick he stands open. Origin retried from the
     * post's block until it left the room out. His action goes into every tick from the walk's start, so the first warp
     * meets it; {@code second}: a second start of Auto Secret on the walk's first tick. Requires the walk, the trip and
     * the route to land, and GrimAC silent.
     */
    private static void caseWalkOut(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        caseWalkOut(c, act, second, false);
    }

    /**
     * {@code plain} (62-argrim-1130-fence-attack, ap-blood-melon-1129 fix2): the same post, attacks and route, but he starts
     * at rest in the open block beside it (6.5, 19.5), where the walk out ends, so no walk out runs: tells a Grim flag of
     * the walk out from one of a plain etherwarp beside a fence while he attacks every tick.
     */
    private static void caseWalkOut(Session c, dev.testkit.gametest.SameTick.Act act, boolean second, boolean plain) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        ctx.runOnClient(mc -> runStartedForTest(true));
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        Map<int[], String> post = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int y = F; y <= F + 2; y++) {
            post.put(new int[]{6, y, 20}, "minecraft:oak_fence");
            gone.put(new int[]{6, y, 20}, "minecraft:air");
        }
        List<Sample> s = List.of();
        dev.testkit.gametest.SameTick st = null;
        try {
            setBlocks(ctx, post);
            if (plain) {
                tpRel(ctx, 6.5, 19.5, 0f, 0f);
            } else {
                tpRel(ctx, 6.7, 20.93, 0f, 0f);
            }
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            ctx.waitTicks(5);
            boolean inPost = ctx.computeOnClient(mc -> !mc.level.getBlockState(mc.player.blockPosition())
                    .getCollisionShape(mc.level, mc.player.blockPosition()).isEmpty());
            check(inPost != plain, (plain ? "his feet block holds the post" : "his feet block holds no post")
                    + " - not the setup; at " + relPos(ctx));
            if (hits) {
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                        + "Tags:[\"nowayhit\"]}");
                ctx.waitTicks(2);
            }
            long m = LogTap.mark();
            startSampling(ctx);
            java.util.concurrent.atomic.AtomicBoolean walking = new java.util.concurrent.atomic.AtomicBoolean(plain);
            st = act == null ? null : ctx.computeOnClient(mc -> {
                dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                        .armedBy(walking::get);
                t.allow(NOWAY_ACT_TICKS);
                return t;
            });
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            boolean[] again = {false};
            Runnable perTick = () -> {
                if (!walking.get() && logHas(m, "walking out to")) {
                    walking.set(true);
                }
                if (hits) {
                    c.server().command("execute as @e[tag=nowayhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                }
                if (second && !again[0] && walking.get()) {
                    again[0] = true;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(as, "start"));
                }
            };
            boolean walked = plain || waitFor(ctx, 200, () -> {
                perTick.run();
                return logHas(m, "walk out ended - open at");
            });
            boolean atStart = waitFor(ctx, 300, () -> {
                perTick.run();
                return waitLanded(ctx, 24, 10, 1) != null || logHas(m, "[AutoSecret] route " + room + " finished");
            });
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            Vec3 atEnd = waitLanded(ctx, 24, 22, 200);
            boolean stopped = waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                    "isRunning")));
            ctx.waitTicks(10);
            if (st != null) {
                dev.testkit.gametest.SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            s = stopSampling(ctx);
            printTrace("walkout", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[Path] ") || l.contains("[ShortWalk]")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoSecret|Path|ShortWalk)\\]", "[$1]"));
                }
            }
            check(plain || logHas(m, "failed (no etherwarp path)"), "no trip failed from the post's block - nothing to test");
            check(!plain || !logHas(m, "walking out to"), "a walk out ran from the open block");
            check(walked, "Auto Secret never walked out of the post's block (no 'walk out ended - open at' line)");
            check(atStart, "the trip after the walk did not reach the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (24,22) - at " + relPos(ctx));
            check(stopped, "Auto Secret was still running with nothing left to do");
            check(useTicks(s).size() >= 2, "only " + useTicks(s).size() + " use(s) went out - the trip and the route need more");
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "walkout " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
                c.note("first warp after the walk: " + st.firstFeature());
                if (act == dev.testkit.gametest.SameTick.Act.USE_CLICK) {
                    // the path lets his own right click go first and warps after it, so his use never shares its tick
                    check(st.firstFeatureMet() || logHas(m, "letting his right click go first")
                            || logHas(m, "his right click goes first"), "his right clicks never met the warp after the walk"
                            + " (no 'letting his right click go first' line): " + st.firstFeature());
                } else if (!plain && act != dev.testkit.gametest.SameTick.Act.SWAP) {
                    check(st.firstFeatureMet(), "the first warp after the walk neither shared a server tick with his action "
                            + "nor directly followed one (" + st.firstFeature() + ")");
                }
            } else if (second) {
                check(again[0], "the second start never went in");
            }
            List<String> twoLooks = dev.testkit.harness.UseRotationWatch.violations();
            check(twoLooks.isEmpty(), "a use's look was not the one its tick reported (GrimAC BadPacketsJ): " + twoLooks);
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                runStartedForTest(false);
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                mc.player.getInventory().setSelectedSlot(0);
            });
            if (st != null) {
                dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            setBlocks(ctx, gone);
            writeRoute(ctx, null);
        }
    }

    /**
     * 62-argrim-1201-pocket-* (mod melonmush-1201, his yes 12-01: Melon's blood spot in a closed pocket). He stands in a
     * 1x1x2 cavity of a block with snow walls one block thick and stone over it (so no look lands on the ceiling or on a
     * wall's top): no warp leaves and the warp back finds nothing. Auto Secret must open ONE wall block with the Dungeon
     * Breaker ({@code breaker}) or, with none in the hotbar, a Superboom, then warp on to the route's start node and fly
     * the route. {@code act}: his action goes into every tick from the first trip, so the dig / tap meets it.
     */
    private static void casePocket(Session c, boolean breaker, dev.testkit.gametest.SameTick.Act act) {
        casePocket(c, breaker, act, false);
    }

    /**
     * {@code hall} (62-argrim-1202-hall*, buttons-strand-1202): an 8 long bedrock hall with snow only in its far end, out of
     * reach from where he stands: Auto Secret warps onto a stand by it first. His action then starts with the plan, so it
     * meets that warp, the swap to the breaker, the turn and the dig.
     */
    private static void casePocket(Session c, boolean breaker, dev.testkit.gametest.SameTick.Act act, boolean hall) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        ctx.runOnClient(mc -> runStartedForTest(true));
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        giveHotbar(ctx, c.hx(), c);
        if (!breaker) {
            c.server().command("item replace entity @a hotbar.2 with stick");
        }
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        Map<int[], String> box = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int x = 5; x <= (hall ? 14 : 7); x++) {
            for (int z = 19; z <= 21; z++) {
                for (int y = F; y <= F + 3; y++) {
                    boolean cavity = x >= 6 && x <= (hall ? 13 : 6) && z == 20 && y <= F + 1;
                    boolean end = x == 14 && z == 20 && y <= F + 1;
                    box.put(new int[]{x, y, z}, cavity ? "minecraft:air" : hall && !end ? "minecraft:bedrock" : y >= F + 2 ? "minecraft:stone"
                            : breaker ? "minecraft:snow_block" : "minecraft:cracked_stone_bricks");
                    gone.put(new int[]{x, y, z}, "minecraft:air");
                }
            }
        }
        List<Sample> s = List.of();
        dev.testkit.gametest.SameTick st = null;
        try {
            setBlocks(ctx, box);
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            ctx.waitTicks(5);
            if (hits) {
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                        + "Tags:[\"nowayhit\"]}");
                ctx.waitTicks(2);
            }
            long m = LogTap.mark();
            startSampling(ctx);
            java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean(false);
            st = act == null ? null : ctx.computeOnClient(mc -> {
                dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                        .armedBy(armed::get);
                t.allow(NOWAY_ACT_TICKS);
                return t;
            });
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            Runnable perTick = () -> {
                if (!armed.get() && logHas(m, hall ? "a closed pocket of" : "pocket break-out ended - the block at")) {
                    armed.set(true);
                }
                if (hits) {
                    c.server().command("execute as @e[tag=nowayhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                }
            };
            boolean opened = waitFor(ctx, 300, () -> {
                perTick.run();
                return logHas(m, "pocket break-out ended - the block at");
            });
            boolean atStart = waitFor(ctx, 400, () -> {
                perTick.run();
                return waitLanded(ctx, 24, 10, 1) != null || logHas(m, "[AutoSecret] route " + room + " finished");
            });
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            Vec3 atEnd = waitLanded(ctx, 24, 22, 200);
            boolean stopped = waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                    "isRunning")));
            ctx.waitTicks(10);
            if (st != null) {
                dev.testkit.gametest.SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            s = stopSampling(ctx);
            printTrace("pocket", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[Path] ") || l.contains("Breaker dig")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoSecret|Path|AutoRoutes)\\]", "[$1]"));
                }
            }
            check(logHas(m, "a closed pocket of"), "Auto Secret never found a closed pocket (no 'a closed pocket of' line)");
            check(logHas(m, breaker ? "pocket: dig 1" : "pocket: Superboom 1"), "no " + (breaker ? "Dungeon Breaker dig" : "Superboom")
                    + " went out of the pocket");
            check(opened, "the pocket's wall block never broke (no 'pocket break-out ended - the block at' line)");
            check(!hall || LogTap.since(m).stream().anyMatch(l -> l.contains("a closed pocket of") && !l.contains("from here")),
                    "the hall's end was opened without a warp onto a stand by it");
            check(atStart, "the trip after the break-out did not reach the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (24,22) - at " + relPos(ctx));
            check(stopped, "Auto Secret was still running with nothing left to do");
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "pocket " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
            }
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                runStartedForTest(false);
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                mc.player.getInventory().setSelectedSlot(0);
            });
            if (st != null) {
                dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            setBlocks(ctx, gone);
            writeRoute(ctx, null);
        }
    }

    /**
     * 62-argrim-1203-wall-* (mod boomwall-1203): the route's start node (24,10) lies in a bedrock pocket shut by a two block
     * cracked-brick wall, and he stands outside it (Silver Sword). Auto Secret must Superboom the wall and then warp onto
     * the start node and fly the route. {@code act}: his action goes into every tick from the first trip, so the swap, the
     * turn and the tap meet it; {@code second}: Auto Secret is started again in the tick the boom is chosen.
     */
    private static void caseWall(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        ctx.runOnClient(mc -> runStartedForTest(true));
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 17, 10, true)));
        giveHotbar(ctx, c.hx(), c);
        c.server().command("item replace entity @a hotbar.2 with stick");
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        Map<int[], String> box = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int x = 22; x <= 27; x++) {
            for (int z = 9; z <= 11; z++) {
                for (int y = F; y <= F + 3; y++) {
                    boolean mid = z == 10 && y <= F + 1;
                    box.put(new int[]{x, y, z}, mid && x >= 24 && x <= 26 ? "minecraft:air" : mid && x <= 23 ? "minecraft:cracked_stone_bricks"
                            : y >= F + 2 ? "minecraft:stone" : "minecraft:bedrock");
                    gone.put(new int[]{x, y, z}, "minecraft:air");
                }
            }
        }
        List<Sample> s = List.of();
        dev.testkit.gametest.SameTick st = null;
        try {
            setBlocks(ctx, box);
            tpRel(ctx, 18.5, 10.5, 0f, 0f);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            ctx.waitTicks(5);
            long m = LogTap.mark();
            startSampling(ctx);
            java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean(false);
            java.util.concurrent.atomic.AtomicBoolean actArmed = new java.util.concurrent.atomic.AtomicBoolean(false);
            st = act == null ? null : ctx.computeOnClient(mc -> {
                dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                        .armedBy(actArmed::get);
                t.allow(NOWAY_ACT_TICKS);
                return t;
            });
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            boolean[] again = {false};
            Runnable perTick = () -> {
                if (!armed.get() && logHas(m, "shut in by a cracked-brick wall")) {
                    armed.set(true);
                }
                if (!hits) {
                    actArmed.set(armed.get());
                } else if (armed.get() && !actArmed.get() && waitLanded(ctx, 21, 10, 0) != null) {
                    // His attack target (a big interaction entity at his feet swallows a right click, so a warp onto the
                    // stand before it would never land): it appears once he stands where the boom goes out.
                    c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                            + "Tags:[\"nowayhit\"]}");
                    actArmed.set(true);
                }
                if (hits && actArmed.get()) {
                    c.server().command("execute as @e[tag=nowayhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                }
                if (second && !again[0] && armed.get()) {
                    again[0] = true;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(as, "start"));
                }
            };
            boolean opened = waitFor(ctx, 300, () -> {
                perTick.run();
                return logHas(m, "pocket break-out ended - the block at") && logHas(m, "is gone");
            });
            boolean atStart = waitFor(ctx, 400, () -> {
                perTick.run();
                return waitLanded(ctx, 24, 10, 1) != null || logHas(m, "[AutoSecret] route " + room + " finished");
            });
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            Vec3 atEnd = waitLanded(ctx, 17, 10, 200);
            boolean stopped = waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                    "isRunning")));
            ctx.waitTicks(10);
            if (st != null) {
                dev.testkit.gametest.SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            s = stopSampling(ctx);
            printTrace("wall", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[Path] ")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoSecret|Path)\\]", "[$1]"));
                }
            }
            check(logHas(m, "shut in by a cracked-brick wall: Superboom on"), "Auto Secret never chose the wall (no 'shut in by a cracked-brick wall' line)");
            check(logHas(m, "pocket: Superboom 1"), "no Superboom went out at the wall");
            check(opened, "the wall never broke (no 'pocket break-out ended - the block at ... is gone' line)");
            check(atStart, "the trip after the boom did not reach the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (17,10) - at " + relPos(ctx));
            check(stopped, "Auto Secret was still running with nothing left to do");
            if (second) {
                check(again[0], "the second start never went in");
            }
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "wall " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
            }
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                runStartedForTest(false);
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                mc.player.getInventory().setSelectedSlot(0);
            });
            if (st != null) {
                dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            setBlocks(ctx, gone);
            writeRoute(ctx, null);
        }
    }

    /**
     * 62-argrim-1201-*landstart* (mod landcast-1201): 62-argrim-1130-fence-attack's start (in the open, one warp to the start
     * node (24,10), then the route's warp to (24,22)) at 150 ms each way with Start On Predicted Landing on: the route
     * must start on the trip's last warp ({@code ClearExecutor.arrivalsAhead}, a log line) with his action in every tick
     * (the walk-out row's SameTick) and GrimAC silent. A jar without the switch is judged by GrimAC alone.
     */
    private static void caseLandStart(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        String ce = "com.killer560.hub.livemap.autoclear.ClearExecutor";
        String cfgName = "com.killer560.hub.autoroutes.AutoRoutesConfig";
        ClientGameTestContext ctx = c.ctx();
        int a0 = acCount(ctx, ce, "arrivalsAhead");
        int offGap = -1;
        ZpewCampaignTests.latency(ctx, 150);
        try {
            if (act == null && !second && a0 >= 0) {
                // The same start with the switch off: the route waits for the landing's answer (ticks the baseline).
                long m0 = LogTap.mark();
                caseWalkOut(c, null, false, true);
                offGap = startGap(LogTap.since(m0));
            }
            long m = LogTap.mark();
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(cfgName), "setStartOnLanding", true));
            caseWalkOut(c, act, second, true);
            if (a0 < 0) {
                c.note("a jar without Start On Predicted Landing: only GrimAC's verdict on this row counts");
                return;
            }
            int ahead = acCount(ctx, ce, "arrivalsAhead") - a0;
            long lines = LogTap.since(m).stream().filter(l -> l.contains("[AutoRoutes] Start on the landing in flight")).count();
            int onGap = startGap(LogTap.since(m));
            c.note("routes started on a landing in flight " + ahead + " (lines " + lines + "); ticks from the trip's last warp to the "
                    + "route's start: switch off " + offGap + ", on " + onGap);
            check(ahead > 0 && lines == ahead, "the route never started ahead of its start-node landing (" + ahead + ", lines " + lines + ")");
            if (offGap >= 0) {
                check(onGap >= 0 && offGap - onGap >= 1, "the route did not start sooner with the switch on (off " + offGap + ", on " + onGap + ")");
            }
        } finally {
            ZpewCampaignTests.latency(ctx, 0);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(cfgName), "setStartOnLanding", false));
        }
    }

    /** Ticks after the trip's last warp that the first "[AutoRoutes] Started" line of these log lines says, or -1. */
    private static int startGap(List<String> lines) {
        for (String l : lines) {
            java.util.regex.Matcher mt = java.util.regex.Pattern.compile("\\[AutoRoutes\\] Started .*, (\\d+) tick\\(s\\) after the last warp sent").matcher(l);
            if (mt.find()) {
                return Integer.parseInt(mt.group(1));
            }
        }
        return -1;
    }

    /** Ticks from the cell's opening in which his action goes in (62-argrim-1128-same-noway-*). */
    private static final int NOWAY_ACT_TICKS = 20;

    /**
     * 62-argrim-1128-same-noway-* (mod rlfc-noway): Auto Secret, sealed in a stone cell, finds no etherwarp path to the
     * route's start node and settles. The server then takes the cell away - the block change LevelEtherGrid.watch counts -
     * and Auto Secret must plan again on that change ("planning again now") instead of after its 10-tick settle. His own
     * action goes into every client tick from the opening on, so the first warp out meets it: that warp's server tick must
     * carry his packet too, or directly follow a tick of his (an etherwarp waits out a click of his, ActionGate).
     * {@code second}: a second start of Auto Secret in the tick it plans again. Requires the trip and the route to land.
     */
    private static void caseNoWay(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        ctx.runOnClient(mc -> runStartedForTest(true));
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        c.server().command("item replace entity @a hotbar.7 with stick");
        c.server().command("item replace entity @a hotbar.8 with stick");
        // No Dungeon Breaker and no Superboom: with either Auto Secret opens a sealed pocket itself (PocketBreakOut, 12-01), so
        // the door this case drops would never be what lets him out and the early retry under test never runs.
        c.server().command("item replace entity @a hotbar.1 with stick");
        c.server().command("item replace entity @a hotbar.2 with stick");
        // The cell: a 3x3 column four high around his 1x2 of air, so no block he can see takes an etherwarp. Bedrock: a
        // block the Dungeon Breaker opens is the pocket break-out's (62-argrim-1201-pocket-*), and nothing waits there.
        Map<int[], String> cell = new LinkedHashMap<>();
        Map<int[], String> gone = new LinkedHashMap<>();
        for (int x = 5; x <= 7; x++) {
            for (int z = 19; z <= 21; z++) {
                for (int y = F; y <= F + 3; y++) {
                    if (x == 6 && z == 20 && y <= F + 1) {
                        continue;
                    }
                    cell.put(new int[]{x, y, z}, "minecraft:bedrock");
                    gone.put(new int[]{x, y, z}, "minecraft:air");
                }
            }
        }
        List<Sample> s = List.of();
        dev.testkit.gametest.SameTick st = null;
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(5);
            setBlocks(ctx, cell);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            ctx.waitTicks(5);
            List<String> open = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                List<String> out = new ArrayList<>();
                for (int[] p : gone.keySet()) {
                    out.add(spec(real(frame, p[0], p[1], p[2]), "minecraft:air"));
                }
                return out;
            });
            if (hits) {
                c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                        + "Tags:[\"nowayhit\"]}");
                ctx.waitTicks(2);
            }
            long m = LogTap.mark();
            startSampling(ctx);
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            boolean noWay = waitFor(ctx, 200, () -> logHas(m, "failed (no etherwarp path)"));
            check(noWay, "Auto Secret found a way out of the sealed cell, or never planned (no 'no etherwarp path' failure) - "
                    + "nothing to test; at " + relPos(ctx));
            check(waitLanded(ctx, 6, 20, 0) != null, "he left the cell before it was opened - at " + relPos(ctx));
            java.util.concurrent.atomic.AtomicBoolean opened = new java.util.concurrent.atomic.AtomicBoolean();
            st = act == null ? null : ctx.computeOnClient(mc -> {
                dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                        .armedBy(opened::get);
                t.allow(NOWAY_ACT_TICKS);
                return t;
            });
            // The door drops: the server takes the cell away, and his action starts with it.
            opened.set(true);
            session.hx().call("dungeon.blocks", "blocks", open);
            int[] tpSpam = {NOWAY_ACT_TICKS};
            boolean[] again = {false};
            Runnable perTick = () -> {
                if (act == dev.testkit.gametest.SameTick.Act.TP && tpSpam[0]-- > 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                if (hits) {
                    c.server().command("execute as @e[tag=nowayhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
                }
                if (second && !again[0] && logHas(m, "planning again now")) {
                    again[0] = true;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(as, "start"));
                }
            };
            boolean early = waitFor(ctx, 60, () -> {
                perTick.run();
                return logHas(m, "planning again now");
            });
            boolean atStart = waitFor(ctx, 300, () -> {
                perTick.run();
                return waitLanded(ctx, 24, 10, 1) != null || logHas(m, "[AutoSecret] route " + room + " finished");
            });
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            Vec3 atEnd = waitLanded(ctx, 24, 22, 200);
            boolean stopped = waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                    "isRunning")));
            ctx.waitTicks(10);
            if (st != null) {
                // Before the sampling stops: closing it afterwards would put the sampler's dead tap back (it then chains
                // to itself on the next start, a StackOverflowError in the client).
                dev.testkit.gametest.SameTick his = st;
                ctx.runOnClient(mc -> his.close());
            }
            s = stopSampling(ctx);
            printTrace("noway", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[Path] ")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoSecret|Path)\\]", "[$1]"));
                }
            }
            check(early, "the cell was opened and Auto Secret did not plan again on the block change (no 'planning again now'"
                    + " line): the early retry under test never ran");
            check(logHasAll(m, "planning again now", "a block near him changed"), "the early retry was not the block change's");
            check(atStart, "the trip out of the opened cell did not reach the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (24,22) - at " + relPos(ctx));
            check(logHas(m, "[AutoSecret] route " + room + " finished"), "Auto Secret never saw the route finish");
            check(stopped, "Auto Secret was still running with nothing left to do");
            check(useTicks(s).size() >= 2, "only " + useTicks(s).size() + " use(s) went out - the trip and the route need more");
            if (st != null) {
                dev.testkit.gametest.SameTick.judge(c, st, "noway " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
                c.note("first warp out: " + st.firstFeature());
                check(st.firstFeatureMet(), "the first warp out neither shared a server tick with his action nor directly "
                        + "followed one - his action did not meet it (" + st.firstFeature() + ")");
            } else {
                check(again[0], "the second start never went in");
                c.note("second start in the tick Auto Secret planned again; " + useTicks(s).size() + " use tick(s)");
            }
            List<String> twoLooks = dev.testkit.harness.UseRotationWatch.violations();
            check(twoLooks.isEmpty(), "a use's look was not the one its tick reported (GrimAC BadPacketsJ): " + twoLooks);
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                runStartedForTest(false);
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                mc.player.getInventory().setSelectedSlot(0);
            });
            if (st != null) {
                dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            if (hits) {
                c.server().command("kill @e[tag=nowayhit]");
            }
            writeRoute(ctx, null);
        }
    }

    /** His action for 62-argrim-1127-same-decide-* in {@link #caseClearHere}, armed by the route's end; null = none. */
    private static dev.testkit.gametest.SameTick.Act decideAct;
    private static boolean decideSecond;

    /** 62-argrim-1127-same-decide-*: the clear-here row; Auto Secret must decide in the END that ended a step. */
    private static void caseDecideTick(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        int d0 = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(as, "sameTickDecides"));
        decideAct = act;
        decideSecond = second;
        try {
            caseClearHere(c);
        } finally {
            decideAct = null;
            decideSecond = false;
        }
        int d = c.ctx().computeOnClient(mc -> (Integer) ModUnderTest.staticCall(as, "sameTickDecides")) - d0;
        c.note("Auto Secret decisions made in the END that ended the step: " + d + ", Auto Clear sneak primes (last cast/wait) "
                + c.ctx().computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "primedLastCastTicks")
                + "/" + ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "primedWaitTicks")));
        check(d > 0, "Auto Secret never decided in the END that ended its step (nothing tested)");
    }

    /**
     * A walk row (acwalk-vs-hype-1126): every etherwarp trip priced out so Auto Clear walks, his action armed by the walk
     * line. Asserted beyond the Grim judge: it walked, it sprinted on most walk ticks, and the Hyperion was in hand with the
     * look down on walk ticks (the swap and turn this row puts beside his action). An origin jar has no walkReadyTicks.
     */
    private static void caseAcWalk(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        String sw = "com.killer560.hub.pathfinding.ShortWalk";
        long[] before = walkCounts(c, sw);
        acTripPrice = 300;
        // His use clicks start when the walk has arrived: with the Hyperion in hand his click is a real Wither Impact (the
        // server puts him back on the block), and from the walk's first tick every click ended the walk (93 corrections,
        // 600 ticks, the cast never reached; 11-27 run). The same-tick part is the cast on arrival beside his click.
        acArmLine = act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? "ended - in reach of" : null;
        acHitHusk = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        try {
            caseAutoClearHype(c, act, second, false, true, "- walking (");
        } finally {
            acTripPrice = 0;
            acArmLine = null;
            acHitHusk = false;
        }
        long[] after = walkCounts(c, sw);
        if (before[0] < 0 || after[0] < 0) {
            c.note("a jar without the walk counters: only GrimAC's verdict on this row counts");
            return;
        }
        long walks = after[0] - before[0];
        long walked = after[1] - before[1];
        long sprinted = after[2] - before[2];
        long ready = after[3] - before[3];
        c.note("Auto Clear walks " + walks + ", walk ticks " + walked + ", sprinting " + sprinted + ", Hyperion ready " + ready);
        check(walks > 0, "Auto Clear never walked (the walk row tested nothing)");
        check(sprinted * 2 >= walked, "sprinting on only " + sprinted + " of " + walked + " walk ticks");
        check(ready > 0, "the Hyperion was never readied during a walk (the swap and turn this row tests never went)");
    }

    /** Walks started, walk ticks, sprint ticks and Hyperion-ready ticks so far; {-1,..} on a jar without the counters (origin). */
    private static long[] walkCounts(Session c, String sw) {
        return c.ctx().computeOnClient(mc -> {
            try {
                return new long[]{((Number) ModUnderTest.staticCall(sw, "walksStarted")).longValue(),
                        ((Number) ModUnderTest.staticCall(sw, "walkedTotal")).longValue(),
                        ((Number) ModUnderTest.staticCall(sw, "sprintTotal")).longValue(),
                        ((Number) ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "walkReadyTicks")).longValue()};
            } catch (RuntimeException | Error e) {
                return new long[]{-1, -1, -1, -1};
            }
        });
    }

    /** The log line that arms his action in the walk row instead of the walk's own start line; null = the walk line. */
    private static String acArmLine;
    /** Walk rows: his attack lands on a real mob (an Interaction is not attackable, so vanilla gives no sprint-attack slowdown and GrimAC expects one: Simulation .027 on origin too). */
    private static boolean acHitHusk;
    private static String hitTarget() {
        return acHitHusk ? "execute at @a[limit=1] run summon husk ~ ~-1.5 ~ {NoAI:1b,Silent:1b,Health:2048f,Tags:[\"achypehit\"],"
                + "attributes:[{id:\"minecraft:scale\",base:5},{id:\"minecraft:max_health\",base:2048}],"
                + "active_effects:[{id:\"minecraft:fire_resistance\",duration:99999,show_particles:0b}]}"
                : "execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,Tags:[\"achypehit\"]}";
    }
    /** Trip price every plan row starts from (0 = none learned); the walk row prices every etherwarp trip out. */
    private static double acTripPrice;
    /** 62-argrim-1125-plan-moved: the server puts him in the middle of the arena when the plan's first etherwarp lands. */
    private static boolean acPlanShove;
    /**
     * 62-argrim-1125-hype-resync: the Hyperion's slot shows another item until Auto Clear reaches for it, then RESYNC_TICKS
     * more. A stick, not the AOTV the real resync wrote: the server still holds the Hyperion there, so an AOTV the client
     * picked for its etherwarps cast Wither Impact on the server and killed every mob with no Hyperion use at all.
     */
    private static boolean acResync;
    private static final int RESYNC_TICKS = 3;
    /** Ticks the AOTV stays in the Hyperion's slot at most when Auto Clear never asks for the Hyperion. */
    private static final int RESYNC_CAP = 60;
    private static net.minecraft.world.item.ItemStack acHype = net.minecraft.world.item.ItemStack.EMPTY;

    /** The server's set_slot for hotbar slot 5 (inventory menu slot 40), through the client's own packet handler. */
    private static void acSlot(net.minecraft.client.Minecraft mc, net.minecraft.world.item.ItemStack stack) {
        if (acId(mc.player.getInventory().getItem(4)).equals("HYPERION")) {
            acHype = mc.player.getInventory().getItem(4).copy();
        }
        mc.getConnection().handleContainerSetSlot(new net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket(
                0, mc.player.inventoryMenu.getStateId(), 36 + 4, stack));
        println("resync: hotbar slot 5 now " + acId(mc.player.getInventory().getItem(4)));
    }

    private static String acId(net.minecraft.world.item.ItemStack st) {
        var d = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return st.isEmpty() ? "-" : d == null ? st.getItem().toString() : d.copyTag().getStringOr("id", "?");
    }

    /** {@code tripArm}: with {@code plan}, his action is armed by this line instead and the plan is not required to act. */
    private static void caseAutoClearHype(Session c, dev.testkit.gametest.SameTick.Act act, boolean second, boolean chain,
            boolean plan, String tripArm) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        clearStarred(c);
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", true);
            // The trip row: hops off, so every jar (origin too) etherwarps to the corner mobs and his click meets the trip's
            // sneak (with hops the origin jar hopped to all four and his click never went in, 2026-11-22 run 18).
            ModUnderTest.set(cfg, "setHyperionHops", tripArm == null);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
            mc.player.getInventory().setSelectedSlot(4);
        });
        boolean armed = chain || plan;
        String chainLine = plan ? "[AutoClear] Wither Impact (room plan)" : "[AutoClear] Wither Impact chain";
        boolean lag = acDeterministic(ctx, chain && (act != null || second));
        if (plan) {
            // The trip prices Auto Clear learned in the rows before (a 3-tick 2-warp trip after the plain row) price the old
            // choice under the plan's margin, so no later row took the plan (2026-11-22 run 2): every plan row starts fresh.
            // The per-distance table too: its cells, learned in the first two rows, priced the old choice at ~29 against
            // ~32 and every later row kept it ("no sequence beats it by 3"), so his action was never armed.
            ctx.runOnClient(mc -> {
                for (String f : new String[]{"tripMean", "tripMeanAt"}) {
                    java.util.Arrays.fill((double[]) dev.testkit.gametest.mod.Mod.field("autoclear.AutoClearFeature", f), acTripPrice);
                }
                for (String f : new String[]{"tripSeen", "tripSeenAt"}) {
                    java.util.Arrays.fill((int[]) dev.testkit.gametest.mod.Mod.field("autoclear.AutoClearFeature", f), acTripPrice > 0 ? 1 : 0);
                }
            });
        }
        int planMoves0 = plan && tripArm == null   // an origin jar has no killPlanMoves (trip row)
                ? ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "killPlanMoves")) : 0;
        tpRel(ctx, 6.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        double[][] spots = plan ? PLAN_LAYOUTS[4] : chain ? new double[][]{{5.5, 15.5}, {17.5, 11.5}, {17.5, 19.5}}
                : new double[][]{{10.5, 15.5}, {18.5, 15.5}, {21.5, 23.5}};
        float[] hisLook = ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        List<JsonObject> mobs = new ArrayList<>();
        for (double[] sp : spots) {
            Vec3 at = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
            });
            mobs.add(c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z).getAsJsonObject());
        }
        ctx.waitTicks(20);
        JsonObject before = stats();
        java.util.concurrent.atomic.AtomicReference<String> done = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
        long m = LogTap.mark();
        startSampling(ctx);
        Runnable start = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class,
                Runnable.class, java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> done.set("done"),
                (java.util.function.Consumer<String>) gaveUp::set}));
        dev.testkit.gametest.SameTick st = null;
        // His USE holds the same Hyperion, so his own casts can kill what is left once Auto Clear's first cast landed:
        // his uses start with Auto Clear, so its first casts fall inside the window (it once acted only before it).
        // The chain layout clears in about 8 ticks, so every action starts BEFORE Auto Clear and is armed by its chain line:
        // his action then goes in the ticks of the chained cast itself (not after the room is done). His USE is armed by
        // Auto Clear's first cast line in both layouts, so his own casts cannot clear the mobs before it acts.
        boolean useFirst = (act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK) || armed && act != null;
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        // The plan's line ("kill plan for <room>: N step(s) ~T ticks ...") comes the tick the plan is taken, before its first step.
        String armLine = acArmLine != null ? acArmLine : tripArm != null ? tripArm : plan ? " step(s) ~" : chain ? "[AutoClear] Wither Impact chain"
                : "[AutoClear] Wither Impact";
        if (hits && armed) {
            c.server().command(hitTarget());
            ctx.waitTicks(2);
        }
        if (useFirst) {
            // Plan SWAP every third tick too: Auto Clear yields its tick to his swap, so a swap every tick left it no tick
            // at all (run 18: every mob skipped, plan moves 0) and the row tested nothing. OPEN_CLICK and ATTACK too: the
            // path's etherwarp yields to each (its sneak waits a tick after his menu packet, its hop after his queued attack).
            int every = (act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK) || plan && (act == dev.testkit.gametest.SameTick.Act.SWAP
                    || act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK || act == dev.testkit.gametest.SameTick.Act.ATTACK) ? 3 : 1;
            st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, every,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                            || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                    .armedBy(() -> logHas(m, armLine)).forceWhen(acForce));
        }
        // 62-argrim-1125-hype-resync: as Auto Clear starts (its first hop needs the Hyperion) the server rewrites the
        // Hyperion's slot with another item (GrimAC's resync of a refused block click wrote the AOTV the server thread still
        // held, f2-q1-def-2) and keeps it there until Auto Clear reaches for the Hyperion (its wait line, or
        // its stop on a jar without the wait), then puts the Hyperion back RESYNC_TICKS later; Auto Clear must wait, not stop.
        int[] resync = {-1};   // ticks the AOTV has been in the slot, -2 once the Hyperion is back
        int[] restoreAt = {-1};
        Runnable resyncTick = () -> {
            if (acEachTick != null) {
                acEachTick.run();
            }
            if (resync[0] < 0) {
                return;
            }
            resync[0]++;
            if (restoreAt[0] < 0 && (resync[0] >= RESYNC_CAP || logHas(m, "waiting up to")
                    || logHas(m, "stopped: no Hyperion"))) {
                restoreAt[0] = resync[0] + RESYNC_TICKS;
            }
            if (restoreAt[0] >= 0 && resync[0] >= restoreAt[0]) {
                resync[0] = -2;
                ctx.runOnClient(mc -> acSlot(mc, acHype.copy()));
            }
        };
        if (acResync) {
            resync[0] = 0;
            ctx.runOnClient(mc -> {
                acSlot(mc, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
                ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> done.set("done"),
                        (java.util.function.Consumer<String>) gaveUp::set});
            });
        } else {
            start.run();
        }
        int[] tpSpam = {6};
        boolean[] restarted = {false};
        boolean firstCast = waitFor(ctx, 100, () -> {
            resyncTick.run();
            if (armed && act == dev.testkit.gametest.SameTick.Act.TP && logHas(m, armLine) && tpSpam[0]-- > 0) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");   // only from the chain on: before it, it moved the plan
            }
            if (hits && armed) {
                c.server().command("execute as @e[tag=achypehit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
            }
            if (second && armed && !restarted[0] && logHas(m, tripArm != null ? tripArm : chainLine)) {
                restarted[0] = true;   // the second clearRoom starts in the chain's own tick
                start.run();
            }
            // The trip row casts only in place after each trip (no "Wither Impact" line): its first etherwarp line starts it.
            return logHas(m, tripArm != null ? tripArm : "[AutoClear] Wither Impact");
        });
        if (hits && !armed) {
            // His attack needs an entity under his crosshair whatever the casts turn him to: an interaction box (no
            // collision, no push) around his eyes, moved onto him every tick below.
            c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                    + "Tags:[\"achypehit\"]}");
            ctx.waitTicks(2);
        }
        if (act != null && !useFirst) {
            // His use every tick would leave Auto Clear no tick of its own (it yields to his use); every third tick it
            // still meets his casts. ATTACK every tick, counted only while the box is under his crosshair.
            int every = (act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.USE_CLICK) ? 3 : 1;
            st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, every,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                            || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8));
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                for (int i = 0; i < 5; i++) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    ctx.waitTicks(1);
                }
            }
        }
        if (second && !armed) {
            start.run();
        }
        int[] shoveAt = {-1};
        boolean finished = waitFor(ctx, 600, () -> {
            resyncTick.run();
            // On the plan etherwarp's landing, standing between two plan steps (a move during the trip is the trip's
            // own to plan again: run q1-def-moved), as his Hyperion click after a landing did in fin3-def-2.
            if (acPlanShove && plan && shoveAt[0] < 0 && logHas(m, "[Path] arrived")) {
                shoveAt[0] = LogTap.since(m).size();
                tpRel(ctx, 16.5, 15.5, -90f, 0f);
            }
            if (armed && act == dev.testkit.gametest.SameTick.Act.TP && logHas(m, chainLine)
                    && tpSpam[0]-- > 0) {
                // The teleports keep coming through the chained cast's ticks, so one of his answers shares its tick.
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            if (hits) {
                c.server().command("execute as @e[tag=achypehit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
            }
            return !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"));
        });
        if (hits) {
            c.server().command("kill @e[tag=achypehit]");
        }
        if (resync[0] >= 0) {
            resync[0] = -2;
            ctx.runOnClient(mc -> acSlot(mc, acHype.copy()));
        }
        if (!finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
        }
        ctx.waitTicks(5);
        if (lag) {
            ZpewCampaignTests.latency(ctx, 0);
        }
        planTaken = !plan || logHas(m, armLine);
        if (st != null) {
            // His USE never shares a tick (Auto Clear yields to a use of his), so USE and ATTACK are ACTED; a TP answer meets the cast's tick in most runs but not all (the note quotes SHARED), so TP is ACTED too. Chain layout: his action is armed by the chain line, so the ticks that carry both ARE the chained cast's.
            dev.testkit.gametest.SameTick.judge(c, st, (plan ? "plan " : "achype ") + act, armed
                    && !(plan && act == dev.testkit.gametest.SameTick.Act.SWAP)
                    && act != dev.testkit.gametest.SameTick.Act.ATTACK
                    && act != dev.testkit.gametest.SameTick.Act.USE && act != dev.testkit.gametest.SameTick.Act.USE_CLICK
                    && act != dev.testkit.gametest.SameTick.Act.TP
                    ? dev.testkit.gametest.SameTick.Expect.SHARE : dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false));
        List<String> states = new ArrayList<>();
        for (JsonObject mob : mobs) {
            states.add(c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                    mob.get("stand").getAsString()).getAsString());
        }
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]")) {
                println("  " + l.replaceAll("^.*?\\[AutoClear\\]", "[AutoClear]"));
            }
        }
        printTrace("achype", s);
        int impacts = delta(before, "witherImpacts");
        int warps = delta(before, "etherwarps");
        // Since the room kill plan (3453a2b86, 11-22) takes this layout, its cast across logs "(room plan) ... 2 mob(s) in its
        // blast" instead of "Wither Impact across" (achype-across-1125): both are one cast taking A and B.
        boolean across = logHas(m, "[AutoClear] Wither Impact across") || LogTap.since(m).stream().anyMatch(l ->
                l.contains("[AutoClear] Wither Impact (room plan)") && l.matches(".*: ([2-9]|\\d\\d+) mob\\(s\\) in its blast.*"));
        if (chain) {
            // The wire: the feature's own cast count (its room line) must be 2 or more with no etherwarp (the first cast, then
            // the chained one), and the trace must hold that many use_item ticks; the ones after the first are quoted.
            int chained = 0;
            int featureUses = 0;
            for (String l : LogTap.since(m)) {
                chained += l.contains("[AutoClear] Wither Impact chain") ? 1 : 0;
                java.util.regex.Matcher mm = java.util.regex.Pattern.compile("room time:.*weapon uses (\\d+)").matcher(l);
                if (mm.find()) {
                    featureUses = Integer.parseInt(mm.group(1));
                }
            }
            List<Sample> uses = useTicks(s);
            for (int i = 1; i < uses.size(); i++) {
                println("  cast on the wire after the first, tick " + uses.get(i).tick() + ": " + uses.get(i).out());
            }
            c.note("chain lines " + chained + ", Auto Clear weapon uses " + featureUses + ", use_item ticks on the wire "
                    + uses.size());
            check(chained >= 1, "no Wither Impact chain cast (the chain case tested nothing)");
            check(uses.size() >= 2, "the chained cast never reached the wire: Auto Clear weapon uses " + featureUses
                    + ", use_item ticks " + uses.size());
            check(warps == 0, warps + " etherwarp(s) in the chain layout");
        }
        if (acResync) {
            // The resync went in while Auto Clear still had mobs to cast at, it waited, and it carried on with the Hyperion.
            c.note("resync restore at tick " + restoreAt[0] + ", waited: " + logHas(m, "waiting up to") + ", back: "
                    + LogTap.since(m).stream().filter(l -> l.contains("is back in the hotbar")).findFirst()
                    .map(l -> l.replaceAll("^.*?\\[AutoClear\\] ", "")).orElse("never"));
            check(restoreAt[0] >= 0 && restoreAt[0] < RESYNC_CAP, "Auto Clear never reached for the Hyperion while the AOTV"
                    + " was in its slot (the case tested nothing)");
            check(!logHas(m, "stopped: no Hyperion in the hotbar"), "Auto Clear stopped on the slot resync (no Hyperion in the hotbar)");
            check(logHas(m, "is back in the hotbar"), "Auto Clear never needed the Hyperion during the resync (the case tested nothing)");
        }
        if (plan && tripArm == null) {
            // The plan acted: its casts across and etherwarps are counted by AutoClearFeature.killPlanMoves, and each plan cast
            // must reach the wire (a use_item tick per Auto Clear weapon use at least).
            int planMoves = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "killPlanMoves")) - planMoves0;
            int planCasts = 0;
            for (String l : LogTap.since(m)) {
                planCasts += l.contains("[AutoClear] Wither Impact (room plan)") ? 1 : 0;
            }
            c.note("plan moves " + planMoves + ", plan casts " + planCasts + ", use_item ticks on the wire " + useTicks(s).size()
                    + ", planned again after a server move " + LogTap.since(m).stream()
                    .filter(l -> l.contains("so it is planned again from here")).count()
                    + (act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? ", hops held for his click "
                    + LogTap.since(m).stream().filter(l -> l.contains("hop held a tick: his right click")).count() : ""));
            if (act == dev.testkit.gametest.SameTick.Act.USE_CLICK) {
                // His use in the tick Auto Clear turns for a cast flew HIS Wither Impact the cast's way, unheard by the
                // server, and killed its mob first (plan casts 0, acoptimal-next4-1125-fix): the turn waits for his click.
                List<String> ridden = new ArrayList<>();
                java.util.regex.Pattern rp = java.util.regex.Pattern.compile(
                        "\\[RightClick\\] use seq \\d+ with HYPERION.*? rot (-?[\\d.]+)/(-?[\\d.]+) \\| server look (-?[\\d.]+)/(-?[\\d.]+)");
                // Only while a mob is left: after the last death Auto Clear hands his own look back (90/0 here), and his
                // click on that is his (fin-def-4/5, exp-1/4 counted it).
                List<String> since = LogTap.since(m);
                int last = since.size();
                for (int i = 0; i < since.size(); i++) {
                    last = since.get(i).contains("starred kill(s) this run") ? i : last;
                }
                for (int li = 0; li < Math.min(last, since.size()); li++) {
                    String l = since.get(li);
                    // Auto Clear's own cast in place ahead of a landing logs its line next to its use: not his click (same-plan-use-1130).
                    if (li + 1 < since.size() && since.get(li + 1).contains("Wither Impact in place sent ahead of the landing")
                            || li > 0 && since.get(li - 1).contains("Wither Impact in place sent ahead of the landing")) {
                        continue;
                    }
                    java.util.regex.Matcher rm = rp.matcher(l);
                    // A use on HIS own look (the one he started with, handed back after a path warp's turn: fin3-def-2 seq 18,
                    // rot 90/0 | server look -14.93/4.79) is his click, not a ride on Auto Clear's turn.
                    if (rm.find() && (Math.abs(net.minecraft.util.Mth.wrapDegrees(Float.parseFloat(rm.group(1)) - Float.parseFloat(rm.group(3)))) > 1f
                            || Math.abs(Float.parseFloat(rm.group(2)) - Float.parseFloat(rm.group(4))) > 1f)
                            && (Math.abs(net.minecraft.util.Mth.wrapDegrees(Float.parseFloat(rm.group(1)) - hisLook[0])) > 1f
                            || Math.abs(Float.parseFloat(rm.group(2)) - hisLook[1]) > 1f)) {
                        ridden.add(l.replaceAll("^.*?\\[RightClick\\] ", "").replaceAll(" \\| shift.*", ""));
                    }
                }
                c.note("Hyperion uses on a look the server had not heard " + ridden.size() + (ridden.isEmpty() ? "" : " e.g. " + ridden.get(0)));
                check(ridden.isEmpty(), "his right click went out on Auto Clear's unheard turn: " + ridden);
            }
            if (shoveAt[0] >= 0) {
                // The feature acted: the plan left for the server's move is planned again from there, and a plan step
                // (a cast across or the plan's etherwarp) goes after it.
                List<String> after = LogTap.since(m);
                after = after.subList(Math.min(shoveAt[0], after.size()), after.size());
                int keep = -1;
                for (int i = 0; i < after.size() && keep < 0; i++) {
                    keep = after.get(i).contains("so it is planned again from here") ? i : -1;
                }
                long stepsAfter = keep < 0 ? 0 : after.subList(keep, after.size()).stream().filter(l ->
                        l.contains("[AutoClear] Wither Impact (room plan)") || l.contains("- the plan's block")).count();
                c.note("moved by the server: planned again " + (keep >= 0) + ", plan steps after it " + stepsAfter);
                check(keep >= 0, "the server's move did not get the plan planned again from where it put him");
                check(stepsAfter >= 1, "no plan step after the plan was planned again from where the server put him");
            }
            check(planMoves >= 2 && planCasts >= 1, "the room kill plan did not act (plan moves " + planMoves + ", plan casts "
                    + planCasts + "): the plan rows tested nothing");
            check(useTicks(s).size() >= planCasts, "a plan cast never reached the wire: plan casts " + planCasts
                    + ", use_item ticks " + useTicks(s).size());
        }
        c.note("achype " + (act == null ? second ? "second" : "plain" : act) + ": mobs " + states + ", Wither Impacts "
                + impacts + ", etherwarps " + warps + ", across " + across + ", use_item " + count(s, "use_item"));
        check(firstCast, "no Wither Impact cast within 100 ticks");
        check(impacts > 0, "the server saw no Wither Impact (nothing tested)");
        if (act == null) {
            // His own actions (a use with the Hyperion is a cast of his, a server teleport) may move him or kill a mob
            // first; only the plain runs judge the plan.
            for (int i = 0; i < mobs.size(); i++) {
                check(!"alive".equals(states.get(i)), "starred mob " + i + " is still alive");
            }
            check(plan || chain || across, "no Wither Impact across: A and B were not taken by one cast");
            check(plan || warps == 0, warps + " etherwarp(s): the cast chain should have reached every mob");
            check(finished && done.get() != null && gaveUp.get() == null, "clearRoom ended onDone=" + done.get()
                    + " onGiveUp=" + gaveUp.get());
        }
        noteFlags(c, s);
    }

    /**
     * Auto Clear with the Spirit Sceptre on GrimAC (mod ac-1020, 2026-10-20): three starred zombies 12-15 blocks off in
     * the open arena, one walked back and forth by the server ({@code dungeon.move}, 0.25 blocks a tick) so the bats are
     * LED, and a mana figure on the action bar (1000 max: the one-tap Intelligence floor is 4,480, the tags say 20) so
     * every first bat is trusted and Auto Clear moves on to the next mob the tick it leaves. The server has no bat, so
     * nothing dies: each mob is shot, left, shot again when its bat is late, and skipped at Mob Timeout. What is read is
     * the client's traffic under that - fast turns between mobs, a use per turn - and GrimAC for the whole stretch.
     */
    private static void caseAutoClearBat(Session c) {
        caseAutoClearBat(c, null, false);
    }

    /** With {@code act} (or {@code second}: clearRoom called again) his action goes into the ticks from the first sceptre use on. */
    private static void caseAutoClearBat(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        boolean isNew = ctx.computeOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", false);
            ModUnderTest.call(cfg, "setMobTimeoutTicks", new Class<?>[]{int.class}, new Object[]{80});
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon",
                    "SPIRIT_SCEPTRE").getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "SPIRIT_SCEPTRE")});
            try {
                ModUnderTest.set(cfg, "setPredictiveBats", true);
                Object at = ModUnderTest.enumValue(autoCfg + "$OneTap", "AT_ONCE");
                ModUnderTest.call(cfg, "setOneTap", new Class<?>[]{at.getClass()}, new Object[]{at});
                return true;
            } catch (RuntimeException | Error e) {
                return false;
            }
        });
        c.hx().call("actionbar.packet", "text", "§c1000/1000❤     §b1000/1000✎ Mana");
        tpRel(ctx, 5.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        double[][] spots = {{19.5, 8.5}, {20.5, 15.5}, {19.5, 22.5}};
        List<JsonObject> mobs = new ArrayList<>();
        List<Vec3> at = new ArrayList<>();
        for (double[] sp : spots) {
            Vec3 v = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
            });
            at.add(v);
            mobs.add(c.hx().call("dungeon.starred", "x", v.x, "y", v.y, "z", v.z).getAsJsonObject());
        }
        ctx.waitTicks(20);
        long m = LogTap.mark();
        startSampling(ctx);
        String useLine = "[Bat] #";
        dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(
                act, act == dev.testkit.gametest.SameTick.Act.USE || act == dev.testkit.gametest.SameTick.Act.SWAP ? 3 : 1,
                p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                        || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                .armedBy(() -> logHas(m, useLine)));
        Runnable go = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class,
                Runnable.class, java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> { },
                (java.util.function.Consumer<String>) why -> { }}));
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        if (hits) {
            c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                    + "Tags:[\"acbathit\"]}");
            ctx.waitTicks(2);
        }
        go.run();
        boolean restarted = false;
        // The middle mob walks along the arena's z axis, 0.25 a tick, 4 blocks each way.
        Vec3 base = at.get(1);
        double off = 0;
        double dir = 0.5;
        int ticks = 0;
        for (; ticks < 600; ticks += 2) {
            ctx.waitTicks(2);
            off += dir;
            if (Math.abs(off) >= 4) {
                dir = -dir;
            }
            Vec3 p = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 20.5, (double) F, 15.5});
            });
            Vec3 alongZ = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, 20.5, (double) F, 16.5});
            });
            Vec3 step = alongZ.subtract(p);
            Vec3 to = base.add(step.scale(off));
            c.hx().call("dungeon.move", "id", mobs.get(1).get("mob").getAsString(), "stand",
                    mobs.get(1).get("stand").getAsString(), "x", to.x, "y", to.y, "z", to.z);
            if (hits) {
                c.server().command("execute as @e[tag=acbathit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
            }
            boolean cast = logHas(m, useLine);
            if (act == dev.testkit.gametest.SameTick.Act.TP && cast) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            if (second && !restarted && cast) {
                restarted = true;
                go.run();
            }
            if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"))) {
                break;
            }
        }
        if (hits) {
            c.server().command("kill @e[tag=acbathit]");
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
        ctx.waitTicks(5);
        if (st != null) {
            dev.testkit.gametest.SameTick.judge(c, st, "acbat " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false));
        int trusted = 0;
        int led = 0;
        int interacts = 0;
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]")) {
                println("  " + l.replaceAll("^.*?\\[AutoClear\\]", "[AutoClear]"));
            }
            trusted += l.contains("one-tap:") && l.contains("trusting the bat") ? 1 : 0;
            led += l.contains("leading the bat") ? 1 : 0;
        }
        for (Sample x : s) {
            interacts += (int) x.out().stream().filter(p -> p.contains("interact")).count();
        }
        printTrace("acbat", s);
        println("acbat: jar " + (isNew ? "NEW" : "OLD") + ", " + ticks + " ticks, use_item " + count(s, "use_item")
                + ", one-tap trusted " + trusted + ", lead lines " + led + ", entity packets " + interacts);
        check(count(s, "use_item") > 0, "no use_item at all - Auto Clear never fired a bat, so nothing was measured");
        check(interacts == 0, interacts + " entity packet(s)");
        if (isNew) {
            check(trusted > 0, "the new jar never trusted a bat (the one-tap path did not run)");
            check(led > 0, "the new jar never led the walking mob (the predictive path did not run)");
        }
        c.note("acbat: " + count(s, "use_item") + " sceptre uses at 3 mobs (one walking), one-tap trusted " + trusted
                + ", led " + led);
        noteFlags(c, s);
    }

    /**
     * 62-argrim-1129-*acboth* (mod ac-weapon-both-1129): Auto Clear with Clear Weapon Both in the open arena, the session's
     * Hyperion (slot 4) and a Spirit Sceptre (slot 5) in the hotbar, hops off, One-Tap Warp At Once with a mana figure so a
     * bat is trusted. A lone starred mob 9 blocks ahead (the bat is cheaper than the trip and cast: Both swaps to the
     * Sceptre), a pair 13 blocks past it that one landing reaches (the Hyperion: a trip, the swap back, a cast) and a
     * second lone mob in the far corner. The server has no bat, so the lone mob is shot, left, and later taken with the
     * Hyperion. With {@code act} his action goes into the ticks from the start on (every tick, every third for a use or
     * a scroll, which also moves the hand so Both selects its weapon again and again); {@code second} calls clearRoom
     * again as the first Both swap goes. Read: Both chose a bat (the mod's counter), a carried-item packet and a
     * Sceptre use and a Hyperion use went out on the wire, and GrimAC for the whole stretch.
     */
    private static void caseAutoClearBoth(Session c, dev.testkit.gametest.SameTick.Act act, boolean second) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        // a row before this one may have left its mobs: stacked on the same spots no mob stands alone and no bat is chosen
        c.server().command("kill @e[type=minecraft:zombie]");
        c.hx().give(5, "minecraft:iron_sword[custom_data={id:\"BAT_WAND\"},unbreakable={}]");
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        Object[] before = ctx.computeOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            Object[] was = {ModUnderTest.call(cfg, "getWeapon", new Class<?>[]{}, new Object[]{}),
                    ModUnderTest.call(cfg, "isHyperionHops", new Class<?>[]{}, new Object[]{})};
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", false);
            ModUnderTest.call(cfg, "setMobTimeoutTicks", new Class<?>[]{int.class}, new Object[]{80});
            Object both = ModUnderTest.enumValue(autoCfg + "$Weapon", "BOTH");
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{both.getClass()}, new Object[]{both});
            Object at = ModUnderTest.enumValue(autoCfg + "$OneTap", "AT_ONCE");
            ModUnderTest.call(cfg, "setOneTap", new Class<?>[]{at.getClass()}, new Object[]{at});
            return was;
        });
        // Trip prices are learned and outlive a run: after one row's trips a warp costs 1-2 ticks here and the Hyperion
        // (trip and cast ~4) rightly keeps the lone mob too. Each row starts from the unlearned prices so the bat side runs.
        ctx.runOnClient(mc -> {
            try {
                for (String f : new String[]{"tripSeen", "tripSeenAt"}) {
                    java.lang.reflect.Field fd = Class.forName(auto).getDeclaredField(f);
                    fd.setAccessible(true);
                    java.util.Arrays.fill((int[]) fd.get(null), 0);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("Auto Clear's learned trip prices could not be reset", e);
            }
        });
        c.hx().call("actionbar.packet", "text", "\u00a7c1000/1000\u2764     \u00a7b1000/1000\u270e Mana");
        tpRel(ctx, 5.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        double[][] spots = {{14.5, 15.5}, {24.5, 6.5}, {25.5, 7.5}, {24.5, 24.5}};
        for (double[] sp : spots) {
            Vec3 v = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                        double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
            });
            c.hx().call("dungeon.starred", "x", v.x, "y", v.y, "z", v.z);
        }
        ctx.waitTicks(20);
        int bats0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "bothBats"));
        int kept0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "bothHyperion"));
        long m = LogTap.mark();
        startSampling(ctx);
        String bothLine = "the Spirit Sceptre - bat";
        dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(
                act, act == dev.testkit.gametest.SameTick.Act.USE_CLICK || act == dev.testkit.gametest.SameTick.Act.SWAP ? 3 : 1,
                p -> p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8));
        Runnable go = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class,
                Runnable.class, java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> { },
                (java.util.function.Consumer<String>) why -> { }}));
        boolean hits = act == dev.testkit.gametest.SameTick.Act.ATTACK;
        if (hits) {
            c.server().command("execute at @a[limit=1] run summon interaction ~ ~-1.5 ~ {width:5f,height:5f,"
                    + "Tags:[\"acbothhit\"]}");
            ctx.waitTicks(2);
        }
        go.run();
        boolean restarted = false;
        int ticks = 0;
        for (; ticks < 600; ticks += 2) {
            ctx.waitTicks(2);
            if (hits) {
                c.server().command("execute as @e[tag=acbothhit] at @a[limit=1] run tp @s ~ ~-1.5 ~");
            }
            if (act == dev.testkit.gametest.SameTick.Act.TP) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            if (second && !restarted && logHas(m, bothLine)) {
                restarted = true;
                go.run();
            }
            if (ticks > 20 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"))) {
                break;
            }
        }
        if (hits) {
            c.server().command("kill @e[tag=acbothhit]");
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
        c.server().command("kill @e[type=minecraft:zombie]");
        ctx.waitTicks(5);
        if (st != null) {
            dev.testkit.gametest.SameTick.judge(c, st, "acboth " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        List<Sample> s = stopSampling(ctx);
        int bats = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "bothBats")) - bats0;
        int kept = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(auto, "bothHyperion")) - kept0;
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", false);
            ModUnderTest.set(cfg, "setHyperionHops", (Boolean) before[1]);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{before[0].getClass()}, new Object[]{before[0]});
        });
        int sceptreUses = 0;
        int hypeUses = 0;
        int chosen = 0;
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]")) {
                println("  " + l.replaceAll("^.*?\\[AutoClear\\]", "[AutoClear]"));
            }
            sceptreUses += l.contains("[RightClick] use seq") && l.contains("with BAT_WAND") ? 1 : 0;
            hypeUses += l.contains("[RightClick] use seq") && l.contains("with HYPERION") ? 1 : 0;
            chosen += l.contains("[AutoClear] Both for") && l.contains(bothLine) ? 1 : 0;
        }
        printTrace("acboth", s);
        int carried = count(s, "set_carried_item");
        println("acboth: " + ticks + " ticks, Both chose the bat " + bats + " time(s) (log " + chosen + "), kept the Hyperion "
                + kept + ", set_carried_item " + carried + ", use_item " + count(s, "use_item") + ", sceptre uses "
                + sceptreUses + ", Hyperion uses " + hypeUses + (st == null ? "" : ", shared ticks "
                + dev.testkit.gametest.SameTick.lastBoth()));
        check(bats > 0 && chosen > 0, "Both never chose a bat (counter " + bats + ", log " + chosen + ") - nothing was measured");
        check(carried > 0, "no set_carried_item on the wire - Both never swapped");
        check(sceptreUses > 0, "no Spirit Sceptre use went out after Both chose it");
        // an open container or a held attack on the player's own box refuses the trip the Hyperion needs, so those two
        // rows judge the choice (kept for the group) and the other rows the Hyperion's use on the wire
        if (act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK || hits) {
            check(kept > 0, "Both never kept the Hyperion for the group");
        } else {
            check(hypeUses > 0, "no Hyperion use went out - Both never went back to the Hyperion");
        }
        if (second) {
            check(restarted, "clearRoom was never called a second time (no Both swap seen)");
        }
        c.note("acboth: Both chose the bat " + bats + ", kept the Hyperion " + kept + ", set_carried_item " + carried
                + ", sceptre uses " + sceptreUses + ", Hyperion uses " + hypeUses + (st == null ? "" : ", shared ticks "
                + dev.testkit.gametest.SameTick.lastBoth()));
        noteFlags(c, s);
    }

    /**
     * Auto Clear in King Midas on GrimAC (mod midas-1020, killer560 2026-10-19/20: the gold altar in the middle has to be
     * superboomed, and only then does the room's mob spawn and have to be killed). His captured King Midas is pasted over
     * the session's room and identified by the live map's own scan; there is no starred mob in it. {@code clearRoom} must
     * aim a Superboom at the altar's lid (the server's {@code HxAbilities} blows a smooth stone slab lid whole); the test
     * plays Hypixel's part and puts a starred mob on the altar only once the lid is gone, and Auto Clear must then kill it
     * with the Hyperion and call onDone. Order and GrimAC are judged on the whole stretch.
     */
    private static void caseMidas(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        Hx hx = c.hx();
        String midas = "King Midas";
        JsonObject pasted = paste(ctx, hx, midas);
        println("midas: pasted: " + pasted);
        // On the red carpet in front of the altar (capture x 16, z 20 - the paste puts capture x/z 16 on the cell center).
        hx.call("dungeon.tp", "x", CENTRE + 0.5, "y", 67.0625, "z", CENTRE + 4.5, "yaw", 180f, "pitch", 0f);
        ctx.waitTicks(10);
        // The live map keeps the cell's identification for the run: leave the dungeon (sidebar) and enter it again, so
        // its "Dungeon entered" grid reset makes it scan the cell afresh.
        hx.sidebar("SKYBLOCK", "§7Hub");
        boolean left = waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.secrets.DungeonState", "isInDungeon")));
        hx.sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        boolean back = waitFor(ctx, 400, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.secrets.DungeonState", "isInDungeon")));
        println("midas: left the dungeon " + left + ", back in " + back);
        boolean known = waitFor(ctx, 300, () -> midas.equals(ctx.computeOnClient(mc -> {
            Object f = ModUnderTest.staticCall(FRAME, "current");
            return f == null ? null : (String) ModUnderTest.call(f, "roomName", new Class<?>[]{}, new Object[]{});
        })));
        println("midas: live map " + (known ? "identified King Midas, frame " : "did NOT identify King Midas, frame ")
                + frameString(ctx));
        check(known, "the pasted King Midas was not identified by the live map - Auto Clear cannot find the room");
        ctx.waitTicks(20);
        // The lid, read from the client's world: every smooth stone slab within 12 blocks of the cell center.
        Supplier<List<BlockPos>> lid = () -> ctx.computeOnClient(mc -> {
            List<BlockPos> out = new ArrayList<>();
            for (int dx = -12; dx <= 12; dx++) {
                for (int dz = -12; dz <= 12; dz++) {
                    for (int y = 60; y <= 100; y++) {
                        BlockPos p = new BlockPos(CENTRE + dx, y, CENTRE + dz);
                        if (mc.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE_SLAB)) {
                            out.add(p);
                        }
                    }
                }
            }
            return out;
        });
        List<BlockPos> lidBefore = lid.get();
        int seenBefore = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(
                "com.killer560.hub.mobesp.MobEspFeature", "starredMobs", new Class<?>[]{net.minecraft.client.Minecraft.class},
                new Object[]{mc})).size());
        println("midas: " + lidBefore.size() + " lid slab(s) standing, " + seenBefore + " starred mob(s) in sight");
        check(lidBefore.size() >= 30, "the King Midas altar's lid is not standing (" + lidBefore.size() + " slabs)");
        check(seenBefore == 0, seenBefore + " starred mob(s) already in sight - the boom would prove nothing");
        double sx = 0;
        double sz = 0;
        int ly = lidBefore.get(0).getY();
        for (BlockPos p : lidBefore) {
            sx += p.getX() + 0.5;
            sz += p.getZ() + 0.5;
        }
        double mobX = sx / lidBefore.size();
        double mobZ = sz / lidBefore.size();

        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
        });
        JsonObject before = stats();
        java.util.concurrent.atomic.AtomicReference<String> done = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
        long m = LogTap.mark();
        startSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                java.util.function.Consumer.class}, new Object[]{midas, (Runnable) () -> done.set("done"),
                (java.util.function.Consumer<String>) gaveUp::set}));
        JsonObject mob = null;
        int openedTick = -1;
        boolean finished = false;
        for (int t = 0; t < 900; t++) {
            ctx.waitTicks(1);
            if (mob == null && lid.get().size() < lidBefore.size()) {
                // Hypixel's part: the room's mob appears once the altar is open.
                openedTick = t;
                mob = hx.call("dungeon.starred", "x", mobX, "y", (double) ly, "z", mobZ).getAsJsonObject();
                println("midas: altar open at t" + t + " - starred mob placed at " + String.format(Locale.ROOT,
                        "%.1f %d %.1f", mobX, ly, mobZ) + ": " + mob);
            }
            if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"))) {
                finished = true;
                break;
            }
        }
        if (!finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
        }
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false));
        String state = mob == null ? "never placed" : hx.call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                mob.get("stand").getAsString()).getAsString();
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]") || l.contains("[testkit] superboom")) {
                println("  " + l.replaceAll("^.*?(\\[AutoClear\\]|\\[testkit\\])", "$1"));
            }
        }
        printTrace("midas", s);
        int boomAt = logIndex(m, "[AutoClear] King Midas: Superboom 1 on the altar");
        int openedAt = logIndex(m, "[AutoClear] King Midas: altar opened");
        int deadAt = logIndex(m, " in King Midas is dead");
        int interacts = 0;
        for (Sample x : s) {
            interacts += (int) x.out().stream().filter(p -> p.contains("interact")).count();
        }
        println("midas: " + (finished ? "finished" : "STILL RUNNING") + ", onDone=" + done.get() + " onGiveUp="
                + gaveUp.get() + ", superbooms " + delta(before, "superbooms") + " (blocks " + delta(before, "boomBlocks")
                + "), lid " + lidBefore.size() + " -> " + lid.get().size() + ", opened at t" + openedTick + ", mob " + state
                + ", Wither Impacts " + delta(before, "witherImpacts") + ", etherwarps " + delta(before, "etherwarps")
                + ", player_action " + count(s, "player_action") + ", entity packets " + interacts + "; log: boom "
                + boomAt + ", opened " + openedAt + ", dead " + deadAt);
        check(boomAt >= 0, "Auto Clear never superboomed the King Midas altar");
        check(delta(before, "superbooms") >= 1, "the server ran no Superboom");
        check(mob != null, "the altar's lid never broke in the client's world");
        check(openedAt > boomAt, "Auto Clear did not see the altar open after its boom");
        check(!"alive".equals(state), "the starred mob that came out of the altar is " + state);
        check(deadAt > openedAt, "the kill was not logged after the altar opened (opened " + openedAt + ", dead " + deadAt
                + ")");
        check(interacts == 0, interacts + " entity packet(s): a melee hit or an entity click");
        check(finished && done.get() != null && gaveUp.get() == null, "clearRoom ended onDone=" + done.get() + " onGiveUp="
                + gaveUp.get());
        c.note("midas: altar boomed (" + delta(before, "superbooms") + " superboom, " + delta(before, "boomBlocks")
                + " blocks), mob placed when it opened and killed by " + delta(before, "witherImpacts")
                + " Wither Impact(s); onDone");
        noteFlags(c, s);
    }

    /** Rel x/z of each crypt lid's low corner (3 x 2 bottom slabs on a brick base): one 3 blocks in front of him, one 4 behind. */
    private static final int[][] CRYPT_LIDS = {{13, 20}, {13, 11}};

    /** The lid's slabs in the world. */
    private static List<BlockPos> cryptLid(ClientGameTestContext ctx, int[] at) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            List<BlockPos> out = new ArrayList<>();
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 2; dz++) {
                    out.add(real(frame, at[0] + dx, F + 1, at[1] + dz));
                }
            }
            return out;
        });
    }

    private static int slabsStanding(ClientGameTestContext ctx, List<BlockPos> lid) {
        return ctx.computeOnClient(mc -> (int) lid.stream().filter(p -> mc.level.getBlockState(p)
                .is(net.minecraft.world.level.block.Blocks.SMOOTH_STONE_SLAB)).count());
    }

    /**
     * Has Auto Clear read the room's tombs, as its cleared-room check does on Hypixel. The Grim server has no dungeon map,
     * so no room ever reads cleared there and that check never runs by itself. False until the clear has its room.
     */
    private static boolean cryptInit(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Class<?> ac = Class.forName(AC);
                java.lang.reflect.Field rn = ac.getDeclaredField("roomName");
                rn.setAccessible(true);
                String name = (String) rn.get(null);
                if (name == null) {
                    return false;
                }
                Class<?> lay = Class.forName("com.killer560.hub.livemap.DungeonLayout");
                java.lang.reflect.Method cap = lay.getDeclaredMethod("capture");
                cap.setAccessible(true);
                Object layout = cap.invoke(null);
                java.lang.reflect.Method by = Class.forName("com.killer560.hub.autoclear.AutoClearTargets")
                        .getDeclaredMethod("roomByName", lay, String.class);
                by.setAccessible(true);
                int r = (Integer) by.invoke(null, layout, name);
                if (r < 0) {
                    return false;
                }
                java.lang.reflect.Method init = ac.getDeclaredMethod("princeInit", net.minecraft.client.Minecraft.class,
                        lay, int.class);
                init.setAccessible(true);
                init.invoke(null, mc, layout, r);
                return true;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not start Auto Clear's tomb step: " + e, e);
            }
        });
    }

    /**
     * SAME-TICK GRIM CASES for Auto Clear's crypt step, the only code an Auto Crypt pick runs that clicks (the pick itself is
     * {@code princeNow(room)} and a clear order; the planner needs a score and a floor the Grim server does not have). A
     * crypt lid stands 3 blocks in front of him in the arena, the tab reads "Crypts: 0". The step must take the Superboom,
     * turn, tap the lid (the server blows it), and kill the Crypt Undead the test puts in the tomb once it is open, as
     * Hypixel does; the tab then counts the crypt. {@code a}: idle, or HIS use / inventory click / attack / hotbar scroll /
     * teleport answer in the step's ticks, both required on the wire ({@link dev.testkit.gametest.SameTick}).
     * {@code again}: a second pick for the same room in the tick after the first one's tap, while that Superboom is still
     * unanswered; it must open the second crypt (4 blocks behind him) and both mobs must die.
     */
    private static void caseAcCrypt(Session c, String a) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        boolean again = a.equals("again");
        dev.testkit.gametest.SameTick.Act act = switch (a) {
            // A press the step can see queued, as a real click is: a bare USE gives the tap nothing to yield to.
            case "use" -> dev.testkit.gametest.SameTick.Act.USE_CLICK;
            case "click" -> dev.testkit.gametest.SameTick.Act.OPEN_CLICK;
            case "attack" -> dev.testkit.gametest.SameTick.Act.ATTACK;
            case "swap" -> dev.testkit.gametest.SameTick.Act.SWAP;
            case "tp" -> dev.testkit.gametest.SameTick.Act.TP;
            default -> null;
        };
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().call("dungeon.felKeyReset");
        clearLeftoverMobs(c);
        autoClearHyperion(ctx);
        int lids = again ? 2 : 1;
        Map<int[], String> blocks = new java.util.LinkedHashMap<>();
        for (int i = 0; i < lids; i++) {
            for (int dx = 0; dx < 3; dx++) {
                for (int dz = 0; dz < 2; dz++) {
                    blocks.put(new int[]{CRYPT_LIDS[i][0] + dx, F, CRYPT_LIDS[i][1] + dz}, "minecraft:stone_bricks");
                    blocks.put(new int[]{CRYPT_LIDS[i][0] + dx, F + 1, CRYPT_LIDS[i][1] + dz},
                            "minecraft:smooth_stone_slab[type=bottom]");
                }
            }
        }
        setBlocks(ctx, blocks);
        List<List<BlockPos>> lid = new ArrayList<>();
        for (int i = 0; i < lids; i++) {
            lid.add(cryptLid(ctx, CRYPT_LIDS[i]));
        }
        tpRel(ctx, 14.5, 17.0, 0f, 0f);
        c.hx().tab(List.of(" Crypts: §r§60"), null, null);
        dev.testkit.gametest.SameTick st = null;
        List<Sample> s = List.of();
        try {
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(7));
            String score = "com.killer560.hub.scorecalc.ScoreCalculatorFeature";
            check(waitFor(ctx, 100, () -> ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(score, "tabCrypts",
                    new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc}) == 0)),
                    "the mod never read \"Crypts: 0\" off the tab");
            for (int i = 0; i < lids; i++) {
                int up = slabsStanding(ctx, lid.get(i));
                check(up == 6, "crypt " + i + " has " + up + " of 6 lid slabs on the client");
            }
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            if (act != null) {
                // every 2nd tick for his use, every 3rd for the rest (the step's own slot, turn and tap need the ticks between)
                st = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                        act == dev.testkit.gametest.SameTick.Act.USE_CLICK ? 2 : 3,
                        p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                        .armedBy(() -> logHas(m, "[AutoClear] Prince: crypt of")));
            }
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                c.server().command(hitTarget());   // his attack lands on something, so it goes out
                ctx.waitTicks(2);
            }
            var ends = startClear(ctx);
            int hisEntity = 0;
            boolean needInit = true;
            boolean restarted = false;
            boolean finished = false;
            boolean sawInit = false;
            boolean sawGone = false;
            int booms = 0;
            boolean opened = false;
            int crypts = 0;
            long boomMark = m;
            JsonObject[] mob = new JsonObject[lids];
            String[] state = new String[lids];
            for (int t = 0; t < 900; t++) {
                if (act == dev.testkit.gametest.SameTick.Act.TP && t % 2 == 0) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTicks(1);
                // The second pick's read waits for the first tomb to be open on the client, so it takes the other one.
                if (needInit && (!restarted || java.util.Arrays.stream(mob).anyMatch(java.util.Objects::nonNull))) {
                    needInit = !cryptInit(ctx);
                }
                for (int i = 0; i < lids; i++) {
                    if (mob[i] == null && slabsStanding(ctx, lid.get(i)) < 6) {
                        // Hypixel's part: the crypt's undead stands in the open tomb.
                        Vec3 at = relFeet(ctx, CRYPT_LIDS[i][0] + 1.5, CRYPT_LIDS[i][1] + 1.0);
                        mob[i] = c.hx().call("dungeon.starred", "x", at.x, "y", at.y + 1, "z", at.z, "name",
                                "⚔ Crypt Undead 45k❤").getAsJsonObject();
                        println(c.name() + ": crypt " + i + " open at t" + t + ", its undead placed");
                    } else if (mob[i] != null && !"dead".equals(state[i]) && !"missing".equals(state[i])) {
                        state[i] = c.hx().call("dungeon.alive", "id", mob[i].get("mob").getAsString(), "stand",
                                mob[i].get("stand").getAsString()).getAsString();
                        if (!"alive".equals(state[i])) {
                            c.hx().tab(List.of(" Crypts: §r§6" + ++crypts), null, null);
                        }
                    }
                }
                sawInit |= logHas(m, "[AutoClear] Prince: crypt of");
                sawGone |= logHas(m, "[AutoClear] Prince: killed or gone");
                opened |= logHas(m, "[AutoClear] Prince: tomb at");
                if (logHas(boomMark, "[AutoClear] Prince: Superboom 1 on the tomb")) {
                    booms++;
                    boomMark = LogTap.mark();
                    if (again && !restarted) {
                        restarted = true;
                        needInit = true;
                        ctx.runOnClient(mc -> {
                            ModUnderTest.staticCall(AC, "princeNow", new Class<?>[]{String.class}, new Object[]{room});
                            ModUnderTest.staticCall(AC, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                                    java.util.function.Consumer.class}, new Object[]{room,
                                    (Runnable) () -> ends.get(0).set("done"),
                                    (java.util.function.Consumer<String>) ends.get(1)::set});
                        });
                    }
                }
                if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AC, "isBusy"))) {
                    finished = true;
                    break;
                }
            }
            if (!finished) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(AC, "cancel"));
            }
            ctx.waitTicks(5);
            if (st != null) {
                dev.testkit.gametest.SameTick stx = st;
                st = null;
                hisEntity = stx.hisEntityPackets();
                dev.testkit.gametest.SameTick.judge(c, stx, "crypt step " + a, dev.testkit.gametest.SameTick.Expect.ACTED);
            }
            s = stopSampling(ctx);
            printAutoClear(m);
            printTrace(c.name(), s);
            List<Integer> tapTicks = new ArrayList<>();
            for (Sample x : s) {
                if (x.out().contains("player_action")) {
                    tapTicks.add(x.tick());
                }
            }
            int interacts = entityPackets(s);
            println(c.name() + ": " + (finished ? "finished" : "STILL RUNNING") + ", onDone=" + ends.get(0).get()
                    + " onGiveUp=" + ends.get(1).get() + ", read " + sawInit + ", Superboom taps logged " + booms + " (wire ticks "
                    + tapTicks + "), server superbooms " + delta(before, "superbooms") + " (blocks " + delta(before, "boomBlocks")
                    + "), opened " + opened + ", undead " + java.util.Arrays.toString(state) + ", Wither Impacts "
                    + delta(before, "witherImpacts") + ", killed-or-gone " + sawGone + ", tab crypts " + crypts
                    + ", entity packets " + interacts);
            check(sawInit, "Auto Clear never took the crypt for its tomb step (CryptScanner or the tab count)");
            check(booms >= lids && tapTicks.size() >= lids, "the step tapped " + booms + " crypt(s) of " + lids + " (wire ticks "
                    + tapTicks + ")");
            check(delta(before, "superbooms") >= lids, "the server ran " + delta(before, "superbooms") + " Superboom(s) of " + lids);
            for (int i = 0; i < lids; i++) {
                check(mob[i] != null, "crypt " + i + " never opened in the client's world");
                check("dead".equals(state[i]) || "missing".equals(state[i]), "the undead of crypt " + i + " is " + state[i]);
            }
            check(delta(before, "witherImpacts") >= 1, "no Wither Impact reached the server: the kill was not Auto Clear's");
            check(sawGone, "the step never saw its crypt's undead dead");
            check(act == dev.testkit.gametest.SameTick.Act.ATTACK || interacts - hisEntity == 0, interacts - hisEntity
                    + " entity packet(s): a melee hit or an entity click (his own right clicks on the mob left out)");
            check(finished && ends.get(0).get() != null && ends.get(1).get() == null, "clearRoom ended onDone="
                    + ends.get(0).get() + " onGiveUp=" + ends.get(1).get());
            c.note(c.name() + ": " + booms + " crypt(s) tapped open (wire ticks " + tapTicks + "), undead killed by "
                    + delta(before, "witherImpacts") + " Wither Impact(s), tab crypts " + crypts);
            noteFlags(c, s);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick open = st;
                ctx.runOnClient(mc -> open.close());
            }
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AC, "isBusy")) {
                    ModUnderTest.staticCall(AC, "cancel");
                }
                ModUnderTest.set(ModUnderTest.config(AC_CFG), "setEnabled", false);
            });
            c.server().command("kill @e[tag=achypehit]");
            clearLeftoverMobs(c);
            c.hx().tabClear();
        }
    }

    /**
     * 62-argrim-1020-autoclearaura (killer560, 2026-10-20: Auto Clear "grabs a secret (a chest, lever or skull) while
     * killing. Then when Auto Routes comes through the same room, it is missing that secret and waits for it").
     * <p>
     * Pass 1: caseAutoClear's three starred mobs, with chests and levers beside the start and beside each mob (and one
     * chest at eye height on the line toward the first mob), Secret Aura on for chests and levers. While Auto Clear kills,
     * no secret may be clicked - not by the aura, not by the held Hyperion - while the aura must have SEEN a candidate and
     * been held by Auto Clear (so the pass is not vacuous). An item dropped at his feet mid-kill is picked up: Auto Routes'
     * run memory must hold it with its room's name. Pass 2: with no route running he opens chest A by hand. Pass 3: a WALK
     * start node with await:1 beside chest A, Secret Aura off: the await must be met at once from the run memory (chest A
     * already got) and the route run to its end - without the memory it would wait forever. GrimAC must say nothing.
     */
    private static void caseAutoClearAura(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        String auto = "com.killer560.hub.autoclear.AutoClearFeature";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        String cheat = "com.killer560.hub.cheatutils.CheatUtilsConfig";
        String memory = "com.killer560.hub.autoroutes.RouteRunMemory";
        // chest A beside the start (the one taken by hand in pass 2), a floor lever beside the start, one chest at eye
        // height on the start-to-first-mob line, a chest and a lever beside the mobs.
        int[] chestA = {6, F, 15};
        int[] leverA = {4, F, 13};
        int[] chestEye = {7, F + 1, 13};
        int[] chestB = {12, F, 11};
        int[] leverB = {21, F, 11};
        int[] chestC = {13, F, 22};
        Map<int[], String> secrets = new LinkedHashMap<>();
        secrets.put(chestA, "minecraft:chest");
        secrets.put(leverA, "minecraft:lever[face=floor,facing=north,powered=false]");
        secrets.put(chestEye, "minecraft:chest");
        secrets.put(chestB, "minecraft:chest");
        secrets.put(leverB, "minecraft:lever[face=floor,facing=north,powered=false]");
        secrets.put(chestC, "minecraft:chest");
        // A ring of floor levers two blocks round each mob (not in the middle wall): Auto Clear hops off the start in a
        // few ticks, inside the aura's 150 ms first-seen wait, so these are what keep a secret in reach of where it
        // stands to kill and of its end-of-room wait (the first run saw no candidate past the wait: a vacuous pass).
        List<int[]> ring = new ArrayList<>();
        for (int[] mob : new int[][]{{11, 8}, {15, 21}, {22, 9}}) {
            for (int dx = -2; dx <= 2; dx += 2) {
                for (int dz = -2; dz <= 2; dz += 2) {
                    int x = mob[0] + dx;
                    int z = mob[1] + dz;
                    if ((dx != 0 || dz != 0) && x != 15 && x > 3 && x < 27 && z > 3 && z < 27) {
                        ring.add(new int[]{x, F, z});
                    }
                }
            }
        }
        for (int[] r : ring) {
            secrets.put(r, "minecraft:lever[face=floor,facing=north,powered=false]");
        }
        setBlocks(ctx, secrets);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(autoCfg);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
            Object aura = ModUnderTest.config(cheat);
            ModUnderTest.set(aura, "setAuraChests", true);
            ModUnderTest.set(aura, "setAuraLevers", true);
            ModUnderTest.set(aura, "setAuraPauseWhileSneaking", false);
            ModUnderTest.call(aura, "setAuraPauseHolding", new Class<?>[]{String.class}, new Object[]{""});
        });
        List<JsonObject> mobs = new ArrayList<>();
        try {
            tpRel(ctx, 5.5, 15.5, -90f, 0f);
            ctx.waitTicks(10);
            double[][] spots = {{11.5, 8.5}, {15.5, 21.5}, {22.5, 9.5}};
            for (double[] sp : spots) {
                Vec3 at = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
                });
                mobs.add(c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z).getAsJsonObject());
            }
            ctx.waitTicks(20);

            // ---- pass 1: Auto Clear kills with Secret Aura on ----
            java.util.concurrent.atomic.AtomicReference<String> done = new java.util.concurrent.atomic.AtomicReference<>();
            java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
            long m = LogTap.mark();
            startSampling(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(cheat), "setSecretAuraEnabled", true);
                // The aura goes off in the same client tick the run ends (onDone / onGiveUp run inside Auto Clear's tick),
                // so a click right after the kill cannot be mistaken for one during it.
                ModUnderTest.staticCall(auto, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> {
                            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
                            done.set("done");
                        }, (java.util.function.Consumer<String>) why -> {
                            ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
                            gaveUp.set(why);
                        }});
            });
            // An item dropped at his feet mid-kill: picked up while Auto Clear runs, as an item secret on his way would be.
            ctx.waitTicks(15);
            Vec3 dropAt = relPos(ctx);
            boolean busyAtDrop = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto, "isBusy"));
            c.server().command("execute at @p run summon minecraft:item ~ ~ ~ {Item:{id:\"minecraft:bone\",count:1},"
                    + "PickupDelay:0s}");
            boolean finished = waitFor(ctx, 900, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(auto,
                    "isBusy")));
            if (!finished) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(auto, "cancel"));
            }
            ctx.runOnClient(mc -> ModUnderTest.turnOff(cheat, "setSecretAuraEnabled"));
            ctx.waitTicks(5);
            List<Sample> s1 = stopSampling(ctx);
            List<String> states = new ArrayList<>();
            for (JsonObject mob : mobs) {
                states.add(c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                        mob.get("stand").getAsString()).getAsString());
            }
            int auraClicks = 0;
            boolean auraHeld = false;
            boolean useTurned = false;
            for (String l : LogTap.since(m)) {
                if (l.contains("[SecretAura] click sent")) {
                    auraClicks++;
                    println("  " + l.replaceAll("^.*?\\[SecretAura\\]", "[SecretAura]"));
                }
                auraHeld |= l.contains("Auto Clear is killing mobs");
                useTurned |= l.contains("held use: the look meets the secret");
                if (l.contains("[AutoClear]") || l.contains("[RouteMemory] remembered")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoClear|RouteMemory)\\]", "[$1]"));
                }
            }
            int useOn = count(s1, "use_item_on");
            // use_item_on alone is not a secret click: an etherwarp sends the block half of its right click on the stone
            // it lands on first (util/RightClick). Every click on a chest, lever or skull through the game mode is logged
            // by Auto Routes' await hook ("secret click sent"), whoever made it.
            int secretClicks = 0;
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes] secret click sent")) {
                    secretClicks++;
                    println("  " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
            }
            boolean leversOff = true;
            for (var e : secrets.entrySet()) {
                if (e.getValue().contains("lever")) {
                    int[] p = e.getKey();
                    leversOff &= !String.valueOf(blockState(ctx, p[0], p[1], p[2])).contains("powered=true");
                }
            }
            String inRoom = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(memory, "gotInRoom",
                    new Class<?>[]{String.class}, new Object[]{room})));
            boolean itemRemembered = false;
            for (String l : LogTap.since(m)) {
                itemRemembered |= l.contains("[RouteMemory] remembered secret item picked up") && l.contains("in room " + room)
                        && l.contains("Auto Clear running=true");
            }
            printTrace("autoclearaura", s1);
            println(String.format(Locale.ROOT, "autoclearaura pass 1: %s, onDone=%s onGiveUp=%s, mobs %s, aura clicks %d, "
                            + "aura held by Auto Clear %s, held use turned off a secret %s, secret clicks %d, use_item_on %d "
                            + "(etherwarp block halves), levers off %s (%d), item dropped at %.1f,%.1f (Auto Clear busy %s), "
                            + "memory in %s: %s",
                    finished ? "finished" : "STILL RUNNING", done.get(), gaveUp.get(), states, auraClicks, auraHeld,
                    useTurned, secretClicks, useOn, leversOff, ring.size() + 2, dropAt.x, dropAt.z, busyAtDrop, room,
                    inRoom));
            for (int i = 0; i < mobs.size(); i++) {
                check(!"alive".equals(states.get(i)), "pass 1: starred mob " + i + " is still alive");
            }
            check(finished && done.get() != null && gaveUp.get() == null, "pass 1: clearRoom ended onDone=" + done.get()
                    + " onGiveUp=" + gaveUp.get());
            check(auraHeld, "pass 1: Secret Aura never had a secret in reach to hold back - the pass proves nothing");
            check(auraClicks == 0, "pass 1: Secret Aura clicked " + auraClicks + " secret(s) while Auto Clear was killing");
            check(secretClicks == 0, "pass 1: " + secretClicks + " click(s) on a chest, lever or skull while Auto Clear "
                    + "was killing");
            check(!inRoom.contains("chest at") && !inRoom.contains("lever at"), "pass 1: the run memory holds a chest or "
                    + "lever taken while Auto Clear was killing: " + inRoom);
            check(leversOff, "pass 1: a lever was flipped while Auto Clear was killing");
            check(busyAtDrop, "pass 1: Auto Clear had already finished when the item was dropped");
            check(itemRemembered, "pass 1: the item picked up during the kill was not remembered with room " + room);
            noteFlags(c, s1);

            // ---- pass 2: chest A taken by hand, no route running ----
            tpRel(ctx, 8.5, 16.5, 90f, 0f);
            ctx.waitTicks(5);
            long m2 = LogTap.mark();
            startSampling(ctx);
            rightClick(ctx, chestA[0], chestA[1], chestA[2], Direction.UP);
            boolean opened = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            ctx.waitTicks(5);
            List<Sample> s2 = stopSampling(ctx);
            boolean chestRemembered = logHasAll(m2, "[RouteMemory] remembered secret chest at", "in room " + room);
            println("autoclearaura pass 2: chest A opened " + opened + ", remembered with its room " + chestRemembered
                    + ", use_item_on " + count(s2, "use_item_on"));
            // (Auto Close Chest, when on, cancels the screen: the click itself is what is checked.)
            check(count(s2, "use_item_on") == 1, "pass 2: the hand click on chest A sent " + count(s2, "use_item_on")
                    + " use_item_on");
            check(chestRemembered, "pass 2: chest A was not remembered with room " + room);
            noteFlags(c, s2);

            // ---- pass 3: the route's await beside chest A is met from memory ----
            JsonObject w = node("WALK", 8, 19, 0f, 0f);
            w.addProperty("start", true);
            w.addProperty("awaitEnabled", true);
            w.addProperty("await", "SECRET");
            w.addProperty("amount", 1);
            writeRoute(ctx, List.of(w, node("UNSNEAK", 8, 26, 0f, 0f)));
            long m3 = LogTap.mark();
            startSampling(ctx);
            walkOnto(ctx, 8.5, 16.5, 8, 19);
            boolean complete = waitFor(ctx, 100, () -> logHas(m3, "\" complete") || logHas(m3, "Stopped"));
            ctx.waitTicks(5);
            List<Sample> s3 = stopSampling(ctx);
            boolean counted = logHasAll(m3, "await counts chest at", "already got this run");
            boolean atOnce = logHas(m3, "await satisfied at once");
            for (String l : LogTap.since(m3)) {
                if (l.contains("Node #1") || l.contains("complete")) {
                    println("  " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
            }
            println("autoclearaura pass 3: chest A counted from memory " + counted + ", met at once " + atOnce
                    + ", route complete " + logHas(m3, "\" complete") + ", use_item_on " + count(s3, "use_item_on"));
            check(counted && atOnce, "pass 3: the await beside chest A did not count it from the run memory");
            check(complete && logHas(m3, "\" complete"), "pass 3: the route did not run to its end (it waited for chest A)");
            check(count(s3, "use_item_on") == 0, "pass 3: the route clicked something (" + count(s3, "use_item_on") + ")");
            c.note("autoclearaura: Auto Clear killed 3 mobs beside 4 chests and 2 levers with Secret Aura on - 0 secret "
                    + "clicks (aura held by Auto Clear" + (useTurned ? ", held use turned off a secret" : "")
                    + "); item picked up mid-kill remembered in " + room + "; chest A by hand then met the route's await "
                    + "at once from memory, route complete");
            noteFlags(c, s3);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(auto, "cancel");
                ModUnderTest.turnOff(cheat, "setSecretAuraEnabled");
                ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false);
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            c.server().command("kill @e[type=minecraft:zombie]");
            c.server().command("kill @e[type=minecraft:item]");
            resetRoutes(ctx);
        }
    }

    /**
     * stall-1020 (his Wizard #1, fullclear acplan-1020): a breaker node fired the tick an etherwarp landed, the sneak still
     * at the server, and its block 6 over his feet - 4.73 from the crouched eye (1.27), 4.38 from the standing one - was
     * left out of reach for good. The node must wait for the stand to reach the server, then dig it, against GrimAC: his
     * own sneaking etherwarp onto (14,14), the start node there a breaker of one snow block at F+6.
     */
    private static void caseBreakerStand(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        ctx.runOnClient(mc -> ModUnderTest.setIfPresent(ModUnderTest.config(DX_CONFIG), "setBreakerAuraMultiBreak", true));
        int high = F + 6;
        setBlocks(ctx, Map.of(new int[]{14, high, 14}, "minecraft:snow_block"));
        JsonObject br = node("DUNGEON_BREAKER", 14, 14, 0f, -90f);
        JsonArray blocks = new JsonArray();
        blocks.add("14 " + high + " 14");
        br.add("blocks", blocks);
        br.addProperty("start", true);
        writeRoute(ctx, List.of(br));
        long m = LogTap.mark();
        startSampling(ctx);
        warpOnto(ctx, 6.5, 18.5, 14, 14);
        boolean gone = waitFor(ctx, 80, () -> blockAir(ctx, 14, high, 14));
        ctx.waitTicks(10);
        List<Sample> s = stopSampling(ctx);
        printTrace("breaker stand", s);
        boolean held = logHas(m, "in reach only from the standing eye");
        boolean stood = logHas(m, "Breaker: standing after");
        c.note("breaker stand: block gone " + gone + ", held for the stand " + held + ", stood " + stood + ", "
                + count(s, "player_action") + " player_action");
        check(logHas(m, "DUNGEON_BREAKER begins") || logHas(m, "DUNGEON_BREAKER acted"),
                "the breaker node never fired after his etherwarp - the case proves nothing");
        check(held, "the breaker did not wait for the stand (the sneak was not at the server, or the block was in reach "
                + "crouched) - the case proves nothing");
        check(gone, "the block 6 over his feet was never broken");
        noteFlags(c, s);
    }

    /**
     * painting-breaker-nodig-1127 (his Painting, live Hypixel 11-27, "i etherwarped onto it but it wont start"): a breaker
     * start node stacked with an etherwarp whose line the breaker opens. The same blocks had been dug in an EARLIER
     * dungeon whose clock had run further (each dungeon's clock starts near 0), and that dig's stamp read as "just dug"
     * until this world's clock passed it: the node logged its blocks standing in reach, sent no dig ("nothing in range to
     * break"), and the etherwarp held on the closed line. The stale stamp goes into the mod's lastDugAt (1000 ticks ahead
     * of the clock) before his hand etherwarp onto the node: the block must be dug, the warp go only after the dig and
     * land past it, GrimAC silent; {@code style} is the route's Breaker Style, {@code act} his own action in those ticks
     * (on the wire; USE_CLICK is a right click the node sees queued and yields its dig to, as Breaker Aura does: a dig before
 * his use_item in one tick is experimental GrimAC PacketOrderI), {@code again} a second run of the same stack.
     */
    private static void caseBreakerStaleDig(Session c, String style, dev.testkit.gametest.SameTick.Act act, boolean again) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        Object ar = ModUnderTest.config(AR_CONFIG);
        String styleClass = AR_CONFIG + "$BreakStyle";
        Object styleBefore = ctx.computeOnClient(mc -> ModUnderTest.call(ar, "getBreakStyle", new Class<?>[]{}, new Object[]{}));
        int wx = 9;
        int wy = F + 2;
        int wz = 20;
        JsonObject br = node("DUNGEON_BREAKER", 6, 20, 0f, 0f);
        JsonArray blocks = new JsonArray();
        blocks.add(wx + " " + wy + " " + wz);
        br.add("blocks", blocks);
        br.addProperty("start", true);
        float pitch = (float) -Math.toDegrees(Math.atan2(5.5 - 1.27, 16.0 - 6.5));
        JsonObject w = node("ETHERWARP", 6, 20, relYawTo(6, 20, 16, 20), pitch);
        w.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", 16.5, F + 6.05, 20.5));
        StringBuilder notes = new StringBuilder();
        dev.testkit.gametest.SameTick st = null;
        try {
            ctx.runOnClient(mc -> ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{styleBefore.getClass()},
                    new Object[]{ModUnderTest.enumValue(styleClass, style)}));
            for (int run = 0; run < (again ? 2 : 1); run++) {
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                    // An origin jar left the last run's block to the linger, which digs it once the stale stamp is gone.
                    ModUnderTest.staticCall(EXECUTOR, "clearBreakerLinger", new Class<?>[]{String.class}, new Object[]{"test"});
                });
                ensureInRoom(ctx);
                tpRel(ctx, 6.5, 10.5, 0f, 0f); // off the node: a route written under him fires at once
                ctx.waitTicks(3);
                Map<int[], String> put = new LinkedHashMap<>();
                put.put(new int[]{wx, wy, wz}, "minecraft:snow_block"); // one hit with the breaker, as on Hypixel
                put.put(new int[]{16, F + 5, 20}, "minecraft:stone");
                setBlocks(ctx, put);
                writeRoute(ctx, List.of(br, w));
                BlockPos wall = ctx.computeOnClient(mc -> real(ModUnderTest.staticCall(FRAME, "current"), wx, wy, wz));
                check(!blockAir(ctx, wx, wy, wz), "run " + run + ": the wall block was not placed - the case proves nothing");
                // The stale stamp: a dig of this block from a world whose clock is 1000 ticks ahead of this one's.
                ctx.runOnClient(mc -> lastDugAt().put(wall, mc.level.getGameTime() + 1000));
                Vec3 top = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, 16.5, (double) (F + 6), 20.5});
                });
                JsonObject before = stats();
                long m = LogTap.mark();
                startSampling(ctx);
                warpOnto(ctx, 6.5, 10.5, 6, 20);
                if (act != null) {
                    final dev.testkit.gametest.SameTick.Act a = act;
                    st = ctx.computeOnClient(mc -> {
                        dev.testkit.gametest.SameTick t = dev.testkit.gametest.SameTick.start(a, 1,
                                p -> (p instanceof net.minecraft.network.protocol.game.ServerboundPlayerActionPacket pa
                                        && pa.getPos().equals(wall))
                                        || p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket, 3, 6);
                        t.allow(a == dev.testkit.gametest.SameTick.Act.USE_CLICK ? 2 : 4); // his click only in the dig's ticks
                        return t;
                    });
                }
                boolean landed = waitFor(ctx, 80, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(top) < 0.4));
                ctx.waitTicks(10);
                if (st != null) {
                    dev.testkit.gametest.SameTick s2 = st;
                    ctx.runOnClient(mc -> s2.close());
                }
                List<Sample> s = stopSampling(ctx);
                printTrace(c.name() + " run " + run, s);
                List<String> lines = LogTap.since(m);
                int dig = -1;
                int use = -1;
                for (int i = 0; i < lines.size(); i++) {
                    String l = lines.get(i);
                    if (dig < 0 && l.contains("Breaker dig sent: START_DESTROY_BLOCK " + wall.toShortString())) {
                        dig = i;
                    }
                    if (use < 0 && l.contains("Etherwarp use sent (#2")) {
                        use = i;
                    }
                }
                boolean nothing = logHas(m, "nothing in range to break");
                boolean gone = blockAir(ctx, wx, wy, wz);
                int warps = delta(before, "etherwarps");
                notes.append(String.format(Locale.ROOT, "run %d: stack fired %s, dig line %d, warp use line %d, 'nothing in range' %s,"
                                + " wall gone %s, landed %s, server warps %d%s; ", run, logHas(m, "Stack of 2"), dig, use, nothing,
                        gone, landed, warps, st == null ? "" : ", same-tick " + st.report()));
                check(logHas(m, "Stack of 2"), "run " + run + ": the breaker/etherwarp stack never fired (at " + relPos(ctx)
                        + ") - the case proves nothing: " + notes);
                check(!nothing && dig >= 0, "run " + run + ": the breaker node sent no dig for its standing block (the stale "
                        + "dig stamp held it): " + notes);
                check(gone, "run " + run + ": the wall block is still standing: " + notes);
                check(use > dig, "run " + run + ": the stacked etherwarp went before the breaker's dig: " + notes);
                // His own right click with the AOTV in the warp's tick is a warp of his own (caseStandEye): the landing is
                // judged only without it; the route's warp must still have gone after the dig.
                check((landed && warps >= 2) || act == dev.testkit.gametest.SameTick.Act.USE_CLICK,
                        "run " + run + ": the stacked etherwarp did not land past the wall: " + notes);
                if (st != null) {
                    check(st.done() > 0, act + ": his action never went in (nothing tested): " + notes);
                    st = null;
                }
                noteFlags(c, s);
            }
            c.note("stale dig: " + notes);
            println(c.name() + ": " + notes);
            List<String> flags = c.scenario().flags();
            check(flags.isEmpty(), "GrimAC flagged: " + flags);
        } finally {
            if (st != null) {
                dev.testkit.gametest.SameTick s3 = st;
                ctx.runOnClient(mc -> s3.close());
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.call(ar, "setBreakStyle", new Class<?>[]{styleBefore.getClass()}, new Object[]{styleBefore});
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                ModUnderTest.staticCall(EXECUTOR, "clearBreakerLinger", new Class<?>[]{String.class}, new Object[]{"test"});
                lastDugAt().clear();
            });
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        }
    }

    /** RouteExecutor's private dig-stamp map (block -> the game tick its last dig went out). Client thread. */
    @SuppressWarnings("unchecked")
    private static Map<BlockPos, Long> lastDugAt() {
        try {
            java.lang.reflect.Field f = Class.forName(EXECUTOR).getDeclaredField("lastDugAt");
            f.setAccessible(true);
            return (Map<BlockPos, Long>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no RouteExecutor.lastDugAt", e);
        }
    }

    // ============================================================================================ Interactive Map

    private static final String IM_FEATURE = "com.killer560.hub.livemap.InteractiveMapFeature";
    private static final String IM_SCREEN = "com.killer560.hub.livemap.InteractiveMapScreen";
    private static final String LIVE_MAP = "com.killer560.hub.livemap.LiveMapFeature";
    private static final String EDIT_SCREEN = "com.killer560.hub.autoroutes.AutoRoutesEditScreen";
    private static final java.util.regex.Pattern RUNNING = java.util.regex.Pattern.compile("\\[Path\\] running (\\d+) warp");

    /**
     * A press on the Interactive Map, made with its screen OPEN: the Go + Secret bind on this room's cell
     * ({@code InteractiveMapFeature.onMapSecretPress}, the map's own entry point), which warps to the room's START node -
     * across the 4-high wall, so the floor planner needs several etherwarps - through {@code ClearExecutor}. With
     * {@code runWhileOpen} Auto Routes' Run While Map Open is on, so on arrival the START node (an etherwarp) fires under
     * the still-open map: the hand-over from the map's executor to the route's.
     */
    private static void caseMapWarp(Session c, boolean runWhileOpen) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        // Off the START node first: a run before this one lands him on it, and a route loaded under him fires node #1,
        // which this case's tp then broke off (62-argrim-1125-tp-armed has that on purpose).
        tpRel(ctx, 6.5, 20.5, 0f, 0f);
        // The map's START-node warp needs a route. Since automation-in-mod-screens-1126 the route always runs under the map
        // (Run While Map Open is gone), so its START etherwarp fires on arrival in both variants; runWhileOpen asserts it.
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        List<Sample> s = List.of();
        try {
            ctx.waitTicks(5);
            openMap(ctx);
            float[] look0 = look(ctx);
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            int cell = ctx.computeOnClient(mc -> {
                int[] g = (int[]) ModUnderTest.staticCall(LIVE_MAP, "gridCellFor", new Class<?>[]{Vec3.class},
                        new Object[]{mc.player.position()});
                return g[0] + g[1] * 11;
            });
            ctx.runOnClient(mc -> ModUnderTest.staticCall(IM_FEATURE, "onMapSecretPress", new Class<?>[]{int.class},
                    new Object[]{cell}));
            Vec3 landed = waitLanded(ctx, 24, 10, 300);
            Vec3 landed2 = runWhileOpen ? waitLanded(ctx, 24, 22, 100) : null;
            ctx.waitTicks(15);
            s = stopSampling(ctx);
            printTrace(runWhileOpen ? "imwarp-run" : "imwarp", s);
            float[] look1 = look(ctx);
            String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
            int planned = plannedWarps(m);
            List<Sample> uses = useTicks(s);
            boolean routeActed = logHas(m, "Node #1 ETHERWARP acted");
            int mapUses = uses.size() - (routeActed ? 1 : 0);
            check(logHas(m, "Warping to the start node"), "the map press did not take the START-node warp (cell " + cell
                    + ")");
            check(landed != null, "the map warp did not bring him to the start node (24,10) - at " + relPos(ctx));
            check(planned >= 2, "the map planned " + planned + " warp(s) across the wall, expected 2 or more");
            check(mapUses == planned, "the map sent " + mapUses + " use(s) for " + planned + " planned warp(s)");
            check(delta(before, "etherwarps") == uses.size(), "client sent " + uses.size() + " use(s), the server made "
                    + delta(before, "etherwarps") + " etherwarp(s)");
            for (Sample x : uses) {
                check(x.shift(), "a warp's use went out on tick " + x.tick() + " without the server having the sneak");
            }
            check(screen.contains("InteractiveMapScreen"), "the map screen did not stay open: " + screen);
            if (runWhileOpen) {
                check(landed2 != null, "Run While Map Open: the START node's etherwarp did not fire under the map (at "
                        + relPos(ctx) + ")");
                check(logHas(m, "Node #1 ETHERWARP acted"), "the route's START node never acted");
            }
            c.note((runWhileOpen ? "map warp then route under the open map: " : "map warp, map open: ") + planned
                    + " planned, " + uses.size() + " use(s), server etherwarps +" + delta(before, "etherwarps")
                    + ", landed " + landed + (runWhileOpen ? ", route ew landed " + landed2 : "") + ", body "
                    + look0[0] + "/" + look0[1] + " -> " + look1[0] + "/" + look1[1]);
        } finally {
            writeRoute(ctx, null);
            ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            ctx.waitTicks(3);
        }
        noteFlags(c, s);
    }

    /**
     * Auto Secret on the one pasted room: it must pick the room (it has secrets and a route), warp across the wall to the
     * route's START node with the map's executor, let the route's etherwarp fire, see the route finish, and - nothing
     * else being left - stop and hand back. Judged on where he went, the uses against the server's etherwarps, and
     * GrimAC.
     */
    private static void caseAutoSecret(Session c, boolean pilot) {
        caseAutoSecret(c, pilot, false);
    }

    /**
     * autosecret-bloodfirst-1017: {@link #caseAutoSecret} with Secret Blood First on Door Camp. The arena's map has no blood
     * door and no wither door, so Blood First has no step: it must log that and run the route exactly as Off does, with
     * GrimAC silent. (The door trip itself is the Interactive Map's door pathing, already in this suite's map cases; the
     * blood-door-first order is 148-sim-autosecret-bloodfirst's.)
     */
    private static void caseAutoSecretBloodFirst(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String cfgClass = "com.killer560.hub.autosecret.AutoSecretConfig";
        Object[] before = new Object[1];
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(cfgClass);
            before[0] = ModUnderTest.call(cfg, "getSecretBloodFirst", new Class<?>[]{}, new Object[]{});
            Object camp = ModUnderTest.enumValue(cfgClass + "$SecretBloodFirst", "DOOR_CAMP");
            ModUnderTest.call(cfg, "setSecretBloodFirst", new Class<?>[]{camp.getClass()}, new Object[]{camp});
        });
        long m = LogTap.mark();
        try {
            caseAutoSecret(c, false, false);
            check(logHas(m, "Blood First (Door Camp): the blood door is not on the map yet - secrets meanwhile"),
                    "Blood First never said it had no step on the arena - was it on at all?");
            check(!logHas(m, "[AutoSecret] going to the blood door"), "it went for a blood door the arena does not have");
            c.note("Door Camp with no blood door on the map: secrets meanwhile, logged");
        } finally {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(cfgClass);
                ModUnderTest.call(cfg, "setSecretBloodFirst", new Class<?>[]{before[0].getClass()}, new Object[]{before[0]});
            });
        }
    }

    /**
     * grim-autopilot-flag-1016: the map trip's first hop held behind an unpaired block click (a Dungeon Breaker click on the
     * floor, as an earlier case's aura click left one in 62-argrim-autopilot), standing a block and a half from the middle
     * wall so that hop goes onto the wall's top within reach - its ray meets the wall, so it goes with its block half and
     * the click is paired. On mod main 098b6c92 the NEXT hop was then queued and sent from the same tick's second slot
     * (ClearExecutor.onTickStart's sendNow doInteract): two uses with two looks before one movement packet, GrimAC
     * BadPacketsJ, two teleports answered together. Requires the hop to have gone with its block half (else nothing was
     * tested), the trip and the route to land, and the use-look replay and GrimAC to be silent.
     */
    private static void caseOneUsePerTick(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        List<Sample> s = List.of();
        try {
            tpRel(ctx, 13.5, 11.5, 0f, 0f);
            ctx.waitTicks(5);
            // The unpaired click: the Dungeon Breaker (slot 2) on the floor in front of him - nothing answers it.
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(2));
            ctx.waitTicks(3);
            rightClick(ctx, 12, F - 1, 11, Direction.UP);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            ctx.waitTicks(3);
            boolean unpaired = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.util.RightClick", "unpaired"));
            check(unpaired, "the Dungeon Breaker click on the floor left no unpaired click - nothing to test");
            // A precomputed trip (TripCache) is the one that sends each hop on the tick it is queued (sendNow), the slot
            // the second use went from; a searched trip never uses it.
            BlockPos goal = ctx.computeOnClient(mc -> {
                Object frame = ModUnderTest.staticCall(FRAME, "current");
                Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(),
                        double.class, double.class, double.class}, new Object[]{frame, 24.5, (double) F, 10.5});
                return BlockPos.containing(v.x, v.y - 0.5, v.z);
            });
            boolean cached = waitFor(ctx, 600, () -> ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    "com.killer560.hub.livemap.autoclear.TripCache", "find", new Class<?>[]{Vec3.class, BlockPos.class,
                            int.class, boolean.class}, new Object[]{mc.player.position(), goal, -1, true}) != null));
            check(cached, "TripCache never precomputed the trip from his spot to the start node " + goal);
            ctx.waitTicks(2);
            long m = LogTap.mark();
            startSampling(ctx);
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            Vec3 atStart = waitLanded(ctx, 24, 10, 300);
            Vec3 atEnd = waitLanded(ctx, 24, 22, 200);
            waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "isRunning")));
            ctx.waitTicks(10);
            s = stopSampling(ctx);
            printTrace("oneuse", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[RightClick]") || l.contains("[Path] Warp") || l.contains("[Path] running")) {
                    println("  " + l);
                }
            }
            List<String> twoLooks = dev.testkit.harness.UseRotationWatch.violations();
            int uses = dev.testkit.harness.UseRotationWatch.uses();
            check(logHas(m, "- no search, precomputed"), "the trip was not run precomputed - nothing tested");
            check(logHas(m, "so the use pairs with it"), "no hop went with its block half while the click was unpaired - "
                    + "the path under test never ran (" + uses + " use(s))");
            check(atStart != null, "the trip did not bring him to the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (24,22) - at " + relPos(ctx));
            check(uses >= 3, "only " + uses + " use(s) went out - the trip needs 2 hops and the route 1");
            check(twoLooks.isEmpty(), "two uses with different looks before one movement packet (GrimAC BadPacketsJ): "
                    + twoLooks);
            c.note("a hop went with its block half after an unpaired click; " + uses + " use(s), one look per tick");
        } finally {
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
            });
            writeRoute(ctx, null);
        }
    }

    /**
     * acplan-1020 (mod: Auto Secret's Room Plan, Fastest Total): Auto Secret with the arena room's route and two starred mobs
     * in the room out of the weapon's reach from where the route ends, Auto Clear on (Hyperion, hops). The room's clear must
     * go in the same visit as its route - "clear here" after the route, or "clear first" before it when that prices
     * cheaper - so the hand-over between the route's packets and Auto Clear's runs under GrimAC. Requires the route to
     * finish, one of those two lines, both mobs dead, no entity packet; GrimAC silent.
     */
    private static void caseClearHere(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        String asCfg = "com.killer560.hub.autosecret.AutoSecretConfig";
        String autoCfg = "com.killer560.hub.autoclear.AutoClearConfig";
        boolean hasPlan = ctx.computeOnClient(mc -> {
            try {
                Class.forName(asCfg + "$RoomPlan");
                return true;
            } catch (ClassNotFoundException e) {
                return false;
            }
        });
        check(hasPlan, "this jar has no Auto Secret Room Plan - nothing to test");
        Object[] planBefore = new Object[1];
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(asCfg);
            planBefore[0] = ModUnderTest.call(cfg, "getRoomPlan", new Class<?>[]{}, new Object[]{});
            Object ft = ModUnderTest.enumValue(asCfg + "$RoomPlan", "FASTEST_TOTAL");
            ModUnderTest.call(cfg, "setRoomPlan", new Class<?>[]{ft.getClass()}, new Object[]{ft});
            Object ac = ModUnderTest.config(autoCfg);
            ModUnderTest.set(ac, "setEnabled", true);
            ModUnderTest.set(ac, "setHyperionHops", true);
            ModUnderTest.call(ac, "setWeapon", new Class<?>[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")
                    .getClass()}, new Object[]{ModUnderTest.enumValue(autoCfg + "$Weapon", "HYPERION")});
        });
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        List<Sample> s = List.of();
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(5);
            // Both well over the Hyperion's reach from the route's end (24, 22) and from each other.
            double[][] spots = {{11.5, 8.5}, {22.5, 9.5}};
            List<JsonObject> mobs = new ArrayList<>();
            for (double[] sp : spots) {
                Vec3 at = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                            double.class, double.class}, new Object[]{frame, sp[0], (double) F, sp[1]});
                });
                mobs.add(c.hx().call("dungeon.starred", "x", at.x, "y", at.y, "z", at.z).getAsJsonObject());
            }
            ctx.waitTicks(20);
            int seen = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature",
                    "starredMobs", new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})).size());
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            dev.testkit.gametest.SameTick dst = decideAct == null ? null : ctx.computeOnClient(mc ->
                    dev.testkit.gametest.SameTick.start(decideAct, 3,
                            p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                                    || p instanceof net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket, 7, 8)
                            .armedBy(() -> logHas(m, "[AutoSecret] clear ")));
            // The arena has no Mort: before the run a start is only ARMED (ArmedStart) and start() answers false.
            ctx.runOnClient(mc -> runStartedForTest(true));
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "start"));
            check(Boolean.TRUE.equals(started), "Auto Secret refused to start");
            boolean[] again = {false};
            boolean stopped = waitFor(ctx, 1200, () -> {
                if (decideSecond && !again[0] && logHas(m, "[AutoSecret] clear ")) {
                    again[0] = true;   // a second start in the ticks the clear hands back and the next decision is made
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(as, "start"));
                }
                return !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as, "isRunning"));
            });
            if (dst != null) {
                dev.testkit.gametest.SameTick.judge(c, dst, "asdecide " + decideAct, dev.testkit.gametest.SameTick.Expect.ACTED);
            }
            ctx.waitTicks(10);
            s = stopSampling(ctx);
            printTrace("clearhere", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[AutoClear]")) {
                    println("  " + l.replaceAll("^.*?\\[(AutoSecret|AutoClear)\\]", "[$1]"));
                }
            }
            List<String> states = new ArrayList<>();
            for (JsonObject mob : mobs) {
                states.add(c.hx().call("dungeon.alive", "id", mob.get("mob").getAsString(), "stand",
                        mob.get("stand").getAsString()).getAsString());
            }
            int interacts = 0;
            for (Sample x : s) {
                interacts += (int) x.out().stream().filter(p -> p.contains("interact")).count();
            }
            if (dst != null) {
                interacts -= dst.hisEntityPackets();   // his own right click on a mob under his crosshair is his, not a melee hit
            }
            boolean here = logHas(m, "[AutoSecret] clear here:");
            boolean first = logHas(m, "[AutoSecret] clear first:");
            println("clearhere: " + seen + " starred mob(s) resolved, mobs " + states + ", clear here " + here + ", clear first "
                    + first + ", Wither Impacts " + delta(before, "witherImpacts") + ", etherwarps " + delta(before, "etherwarps")
                    + ", entity packets " + interacts + ", stopped " + stopped);
            check(seen >= 2, "the client resolved only " + seen + " of the 2 starred mobs - nothing to clear");
            check(logHas(m, "[AutoSecret] route " + room + " finished"), "Auto Secret never saw the route finish");
            check(here || first, "the room's clear did not go in the same visit as its route (no clear here / clear first)");
            for (int i = 0; i < states.size(); i++) {
                check(!"alive".equals(states.get(i)), "starred mob " + i + " is still alive");
            }
            check(interacts == 0, interacts + " entity packet(s): a melee hit or an entity click");
            check(stopped, "Auto Secret was still running after the clear");
            List<String> twoLooks = dev.testkit.harness.UseRotationWatch.violations();
            check(twoLooks.isEmpty(), "a use's look was not the one its tick reported (GrimAC BadPacketsJ): " + twoLooks);
            List<String> outside = PacketTrace.sentOutsideTick();
            check(outside.isEmpty() || spentUsesOk && outside.stream().allMatch(x -> x.endsWith("use_item")), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
            c.note("route then " + (here ? "clear here" : "clear first") + ": " + delta(before, "witherImpacts")
                    + " Wither Impact(s), " + delta(before, "etherwarps") + " etherwarp(s), mobs " + states);
            noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> {
                runStartedForTest(false);
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                Object cfg = ModUnderTest.config(asCfg);
                ModUnderTest.call(cfg, "setRoomPlan", new Class<?>[]{planBefore[0].getClass()}, new Object[]{planBefore[0]});
                ModUnderTest.set(ModUnderTest.config(autoCfg), "setEnabled", false);
            });
            writeRoute(ctx, null);
        }
    }

    /** GLFW_KEY_KP_3 / GLFW_KEY_KP_6: bound to nothing in vanilla or the mod's defaults. */
    private static final int AS_KEY = 323;
    private static final int PILOT_KEY = 326;

    /**
     * {@code byKey} (grim-post-autopilot-1016): started the way he starts it - his toggle key, read by Auto Secret's
     * END_CLIENT_TICK poll - holding the empty slot 3, once TripCache has the trip to the start node from his spot. The
     * first trip then runs precomputed (no search), and on main its AOTV swap went out from that END tick, after the
     * tick's client_tick_end: GrimAC "Post held item change" on the next transaction. Requires the precomputed run, one
     * set_carried_item, and the usual warps; GrimAC must stay silent.
     */
    /** Dungeons Autopilot starts only once the run has (Mort's line): the arena has no Mort, so the test sets the flag. */
    private static void runStartedForTest(boolean v) {
        Class<?> wd;
        try {
            wd = Class.forName("com.killer560.hub.witherdoors.WitherDoorsFeature");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no WitherDoorsFeature", e);
        }
        try {
            // acstart-1122: the world Mort's line came in (a new world is a new run), was the boolean mortSeen
            java.lang.reflect.Field f = wd.getDeclaredField("mortLevel");
            f.setAccessible(true);
            f.set(null, v ? net.minecraft.client.Minecraft.getInstance().level : null);
            return;
        } catch (NoSuchFieldException e) {
            // an older jar: the boolean below
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not set WitherDoorsFeature.mortLevel", e);
        }
        try {
            java.lang.reflect.Field f = wd.getDeclaredField("mortSeen");
            f.setAccessible(true);
            f.setBoolean(null, v);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not set WitherDoorsFeature.mortSeen", e);
        }
    }

    private static void caseAutoSecret(Session c, boolean pilot, boolean byKey) {
        ClientGameTestContext ctx = c.ctx();
        String as = "com.killer560.hub.autosecret.AutoSecretFeature";
        if (byKey) {
            ctx.runOnClient(mc -> {
                // apmenu-1121: one Toggle Keybind (Dungeons Autopilot card) starts the planner in every Mode; Party Secrets
                // here, because Solo clears a mob room before its secrets and the arena's room has no starred mob to clear.
                Object cfg = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
                Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "PARTY_SECRETS");
                ModUnderTest.call(cfg, "setMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
                Object none = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$BloodRush", "NONE");
                ModUnderTest.call(cfg, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
                ModUnderTest.staticCall("com.killer560.hub.gui.ModuleKeybinds", "set", new Class<?>[]{String.class, int.class},
                        new Object[]{"AutoClearTab", pilot ? PILOT_KEY : AS_KEY});
            });
        }
        // A start before the run is only ARMED (ArmedStart, 11-22) and start() answers false; the arena has no Mort, so the
        // run is marked started on every path, not only the key's (argrim-origin-fails-1125).
        ctx.runOnClient(mc -> runStartedForTest(true));
        if (pilot && !byKey) {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
                Object solo = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$RunMode", "SOLO");
                ModUnderTest.call(cfg, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
                ModUnderTest.set(cfg, "setBloodFirst", false);
            });
        }
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        List<Sample> s = List.of();
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(5);
            if (byKey) {
                // Slot 3 is empty: the trip's first warp must swap to the AOTV (slot 0).
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
                BlockPos goal = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(),
                            double.class, double.class, double.class}, new Object[]{frame, 24.5, (double) F, 10.5});
                    return BlockPos.containing(v.x, v.y - 0.5, v.z);
                });
                boolean cached = waitFor(ctx, 600, () -> ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                        "com.killer560.hub.livemap.autoclear.TripCache", "find", new Class<?>[]{Vec3.class, BlockPos.class,
                                int.class, boolean.class}, new Object[]{mc.player.position(), goal, -1, true}) != null));
                check(cached, "TripCache never precomputed the trip from his spot to the start node " + goal
                        + " - the case cannot test a precomputed first trip");
                ctx.waitTicks(2);
            }
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            Boolean started;
            if (byKey) {
                ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(pilot ? PILOT_KEY : AS_KEY), 3);
                started = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                        "isRunning")));
            } else {
                started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                        pilot ? "startAutopilot" : "start"));
            }
            check(Boolean.TRUE.equals(started), (pilot ? "Dungeon Autopilot" : "Auto Secret") + " refused to start");
            Vec3 atStart = waitLanded(ctx, 24, 10, 300);
            Vec3 atEnd = waitLanded(ctx, 24, 22, 200);
            // By the key it is always the planner (apmenu-1121), which also explores the arena's unknown cells.
            boolean planner = pilot || byKey;
            boolean stopped = waitFor(ctx, planner ? 600 : 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(as,
                    "isRunning")));
            ctx.waitTicks(10);
            s = stopSampling(ctx);
            printTrace("autosecret", s);
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoSecret]") || l.contains("[Autopilot]")) {
                    println("  " + l.replaceAll("^.*?\\[AutoSecret\\]", "[AutoSecret]"));
                }
            }
            // The autopilot plans more trips after the route (it explores the arena's empty cells), so its START-node trip
            // is the FIRST plan, not the last.
            int planned = planner ? firstPlannedWarps(m) : plannedWarps(m);
            List<Sample> uses = useTicks(s);
            check(logHas(m, "[AutoSecret] target " + room), "Auto Secret did not target " + room);
            if (planner) {
                check(logHas(m, "| pick SECRET " + room), "the autopilot never picked the route in " + room);
            }
            check(atStart != null, "Auto Secret's map warp did not bring him to the start node (24,10) - at " + relPos(ctx));
            check(atEnd != null, "the route's etherwarp did not land on (24,22) - at " + relPos(ctx));
            check(logHas(m, "[AutoSecret] route " + room + " finished"), "Auto Secret never saw the route finish");
            check(stopped, "Auto Secret was still running with nothing left to do");
            check(planned >= 2, "the map planned " + planned + " warp(s) across the wall, expected 2 or more");
            if (planner) {
                // The arena's map shows its other cells as unidentified rooms, and the autopilot goes to look at them
                // after the route (EXPLORE), so it warps more than Auto Secret; every use must still be a server warp.
                check(uses.size() >= planned + 1, "sent " + uses.size() + " use(s) for " + planned
                        + " map warp(s) + 1 route warp - fewer than the route needed");
                c.note("autopilot explored " + LogTap.since(m).stream().filter(l -> l.contains("| pick EXPLORE")).count()
                        + " unidentified cell(s) after the route");
                // Those cells are empty arena: the harness's ability server leaves some warps toward them unanswered
                // (2026-10-06, "warp 1 never landed"), so here only the route's own warps must all have been server warps.
                check(delta(before, "etherwarps") >= planned + 1, "the server made " + delta(before, "etherwarps")
                        + " etherwarp(s), fewer than the " + (planned + 1) + " the trip and the route needed");
            } else {
                check(uses.size() == planned + 1, "sent " + uses.size() + " use(s) for " + planned + " map warp(s) + 1 route warp");
                check(delta(before, "etherwarps") == uses.size(), "client sent " + uses.size() + " use(s), the server made "
                        + delta(before, "etherwarps") + " etherwarp(s)");
            }
            for (Sample x : uses) {
                check(x.shift(), "a warp's use went out on tick " + x.tick() + " without the server having the sneak");
            }
            // GrimAC Post flags these only when a transaction answer happens to follow them before the next tick packet;
            // the trace's record of what went out between two ticks is the same fault without the luck.
            List<String> outside = PacketTrace.sentOutsideTick();
            check(outside.isEmpty() || spentUsesOk && outside.stream().allMatch(x -> x.endsWith("use_item")), "sent outside a tick (after its client_tick_end, before the next tick): " + outside);
            // GrimAC BadPacketsJ flags two uses with different looks before one movement packet, which only some explore
            // trips here happen to send; the replay names the tick whether or not Grim's log is read (grim-autopilot-flag-1016).
            List<String> twoLooks = dev.testkit.harness.UseRotationWatch.violations();
            if (spentUsesOk) {
                // Blink Charge withholds his still ticks after Connection.send was called and lets them go later, so the
                // send-order replay is not the order the server gets; the replay of what was written to the channel is.
                List<String> sendOrder = twoLooks;
                twoLooks = dev.testkit.harness.UseRotationWatch.wireViolations();
                check(dev.testkit.harness.UseRotationWatch.wireUses() >= uses.size(), "the wire replay saw "
                        + dev.testkit.harness.UseRotationWatch.wireUses() + " use(s) of " + uses.size() + " - nothing judged");
                c.note("BadPacketsJ replay: wire order " + twoLooks.size() + " fault(s) over "
                        + dev.testkit.harness.UseRotationWatch.wireUses() + " use(s); send order " + sendOrder.size()
                        + (sendOrder.isEmpty() ? "" : " (not the wire's order under Blink Charge: " + sendOrder + ")"));
            }
            check(twoLooks.isEmpty(), "a use's look was not the one its tick reported (GrimAC BadPacketsJ): " + twoLooks);
            if (byKey) {
                // The code under test must have run: the first trip precomputed, and a swap to the AOTV sent for it.
                check(logHas(m, "- no search, precomputed"), "the first trip was not run precomputed - nothing tested");
                long swaps = s.stream().flatMap(x -> x.out().stream()).filter(p -> p.equals("set_carried_item")).count();
                check(swaps >= 1, "no set_carried_item went out - he already held the AOTV, nothing tested");
                c.note("first trip precomputed, " + swaps + " set_carried_item(s)");
            }
            c.note((pilot ? "autopilot: " : "auto secret: ") + planned + " map warp(s) + route warp, " + uses.size() + " use(s), server etherwarps +"
                    + delta(before, "etherwarps") + ", landed " + atStart + " then " + atEnd);
        } finally {
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(as, "isRunning")) {
                    ModUnderTest.staticCall(as, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                if (byKey) {
                    ModUnderTest.staticCall("com.killer560.hub.autosecret.DungeonsAutopilot", "setOn",
                            new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.staticCall("com.killer560.hub.gui.ModuleKeybinds", "set",
                            new Class<?>[]{String.class, int.class}, new Object[]{"AutoClearTab", -1});
                }
                runStartedForTest(false);
            });
            writeRoute(ctx, null);
            ctx.waitTicks(3);
        }
        noteFlags(c, s);
    }

    // ---- apmenu-1121: Dungeons Autopilot (one card, one switch, one Toggle Keybind) ----
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String AS_CFG = "com.killer560.hub.autosecret.AutoSecretConfig";

    private static void apSet(String mode, String rush, boolean disableAfter) {
        Object cfg = ModUnderTest.config(AS_CFG);
        Object m = ModUnderTest.enumValue(AS_CFG + "$Mode", mode);
        ModUnderTest.call(cfg, "setMode", new Class<?>[]{m.getClass()}, new Object[]{m});
        Object r = ModUnderTest.enumValue(AS_CFG + "$BloodRush", rush);
        ModUnderTest.call(cfg, "setBloodRush", new Class<?>[]{r.getClass()}, new Object[]{r});
        ModUnderTest.set(cfg, "setDisableAfterBloodRush", disableAfter);
        ModUnderTest.set(cfg, "setBloodFirst", false);
    }

    private static boolean apOn(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PILOT, "isOn"));
    }

    private static boolean asRunning(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.autosecret.AutoSecretFeature",
                "isRunning"));
    }

    private static void apBind(ClientGameTestContext ctx, int key) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.gui.ModuleKeybinds", "set", new Class<?>[]{String.class, int.class},
                    new Object[]{"AutoClearTab", key});
            runStartedForTest(key != -1);
            if (key == -1) {
                ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                apSet("SOLO_300", "NONE", false);
            }
        });
    }

    /** The arena has no Blood door: mark Door Only's "Blood door open" for this world (null clears it). */
    private static void doorOnlyDoneForTest(Object level) {
        try {
            java.lang.reflect.Field f = Class.forName("com.killer560.hub.autoclear.AutoClearFeature").getDeclaredField("doorOnlyDone");
            f.setAccessible(true);
            f.set(null, new java.lang.ref.WeakReference<>(level));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not set AutoClearFeature.doorOnlyDone", e);
        }
    }

    /** Each Mode: the Toggle Keybind switches it on, the run targets the room (acted), the key switches everything off. */
    private static void caseApMenuModes(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        List<Sample> s = List.of();
        apBind(ctx, PILOT_KEY);
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            double[] home = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            float homeYaw = lookYaw;
            startSampling(ctx);
            for (String mode : List.of("SOLO_300", "CLEAR_THEN_SECRET", "SECRET_THEN_CLEAR", "PARTY_SECRETS")) {
                session.hx().call("dungeon.tp", "x", home[0], "y", home[1], "z", home[2], "yaw", homeYaw, "pitch", 0f);
                Vec3 back = new Vec3(home[0], home[1], home[2]);
                check(waitFor(ctx, 60, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(back) < 0.05)),
                        mode + ": could not put him back in the room");
                ctx.waitTicks(5);
                ctx.runOnClient(mc -> apSet(mode, "NONE", false));
                long m = LogTap.mark();
                ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(PILOT_KEY), 3);
                check(waitFor(ctx, 20, () -> apOn(ctx)), mode + ": the Toggle Keybind did not switch Dungeons Autopilot on");
                check(waitFor(ctx, 40, () -> asRunning(ctx)), mode + ": switched on, but the secrets run never started");
                check(waitFor(ctx, 300, () -> logHas(m, "[AutoSecret] target ") || logHas(m, "[AutoClear] move to")),
                        mode + ": the run never targeted a room or moved to clear one - nothing acted");
                check(logHas(m, "[DungeonsAutopilot] on: mode " + mode), mode + ": the on line did not name the mode");
                ctx.waitTicks(5);
                ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(PILOT_KEY), 3);
                check(waitFor(ctx, 40, () -> !apOn(ctx) && !asRunning(ctx)), mode + ": the second press did not stop it");
                check(logHas(m, "[DungeonsAutopilot] off: you switched it off"), mode + ": no off line");
                c.note(mode + ": key on, targeted a room, key off");
                ctx.waitTicks(20);
            }
            s = stopSampling(ctx);
        } finally {
            apBind(ctx, -1);
            writeRoute(ctx, null);
            ctx.waitTicks(3);
        }
        noteFlags(c, s);
    }

    /** Blood Rush Door + Disable After Blood Rush: the rush ends (no blood door on the arena) and the card switches off
     *  instead of going on to the secrets. */
    private static void caseApMenuDisable(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
        apBind(ctx, PILOT_KEY);
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                apSet("SOLO_300", "DOOR", true);
                doorOnlyDoneForTest(mc.level);
            });
            long m = LogTap.mark();
            ctx.getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(PILOT_KEY), 3);
            check(waitFor(ctx, 60, () -> logHas(m, "[DungeonsAutopilot] on: mode SOLO_300, blood rush DOOR")),
                    "the Toggle Keybind did not switch it on with Blood Rush Door");
            check(waitFor(ctx, 100, () -> logHas(m, "[DungeonsAutopilot] off: Disable After Blood Rush")),
                    "Disable After Blood Rush never switched it off after the rush");
            ctx.waitTicks(20);
            check(!apOn(ctx), "still on after the rush");
            check(!asRunning(ctx) && !logHas(m, "[AutoSecret] target "), "went on to the secrets after the rush");
            c.note("Blood Rush Door ended, switched off, no secrets");
        } finally {
            ctx.runOnClient(mc -> doorOnlyDoneForTest(null));
            apBind(ctx, -1);
            writeRoute(ctx, null);
            ctx.waitTicks(3);
        }
    }

    /** /ar edit 2, Go To: node #2 across the wall, reached by the Interactive Map's warp, then edit mode. */
    private static void caseGoTo(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        writeRoute(ctx, List.of(ew(6, 6, 14, 6, true), node("BOOM", 24, 10, 0f, 0f)));
        List<Sample> s = List.of();
        try {
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            ctx.waitTicks(5);
            float[] look0 = look(ctx);
            openEditor(ctx, 2);
            JsonObject before = stats();
            long m = LogTap.mark();
            startSampling(ctx);
            press(ctx, "Go To");
            boolean edit = waitFor(ctx, 400, () -> ctx.computeOnClient(mc ->
                    (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode")));
            ctx.waitTicks(10);
            s = stopSampling(ctx);
            printTrace("goto", s);
            Vec3 to = relPos(ctx);
            float[] look1 = look(ctx);
            int planned = plannedWarps(m);
            List<Sample> uses = useTicks(s);
            check(edit, "Go To never turned edit mode on (at " + to + ")");
            check(to.distanceTo(new Vec3(24.5, F, 10.5)) < 1.5, "Go To did not bring him to node #2: " + to);
            check(planned >= 2, "Go To planned " + planned + " warp(s) across the wall, expected 2 or more");
            check(uses.size() == planned, "Go To sent " + uses.size() + " use(s) for " + planned + " planned warp(s)");
            check(delta(before, "etherwarps") == uses.size(), "client sent " + uses.size() + " use(s), the server made "
                    + delta(before, "etherwarps"));
            for (Sample x : uses) {
                check(x.shift(), "a Go To warp's use went out on tick " + x.tick() + " without the sneak");
            }
            check(!logHas(m, "Node #2 BOOM acted"), "node #2 fired under him on arrival");
            check(Math.abs(net.minecraft.util.Mth.wrapDegrees(look1[0] - look0[0])) < 0.01f
                    && Math.abs(look1[1] - look0[1]) < 0.01f, "his rotation was not given back after the warps: "
                    + look0[0] + "/" + look0[1] + " -> " + look1[0] + "/" + look1[1]);
            c.note("Go To #2: " + planned + " planned, " + uses.size() + " use(s), server etherwarps +"
                    + delta(before, "etherwarps") + ", at " + to + ", edit mode on");
        } finally {
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FEATURE, "isEditMode"))) {
                cmd(ctx, "/ar edit db");
            }
            writeRoute(ctx, null);
        }
        noteFlags(c, s);
    }

    // ============================================================================================ Zero Ping Etherwarp

    private static final String ZP = "com.killer560.hub.zpew.ZeroPingEtherwarp";
    private static final String ZP_CFG = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";
    private static final String[] ZP_SOURCES = {"MANUAL", "LEFT_CLICK", "AUTO_ROUTES", "INTERACTIVE_MAP", "AUTO_SECRET",
            "AUTO_CLEAR", "AUTO_PUZZLES", "AP3", "PATHFINDING"};

    /** Per source {predicted, hit, skipped}, then {all predictions, misses, timeouts, uses seen} last. */
    private static long[][] zpCounts(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            long[][] out = new long[ZP_SOURCES.length + 1][];
            for (int i = 0; i < ZP_SOURCES.length; i++) {
                Object[] a = {ZP_SOURCES[i]};
                Class<?>[] t = {String.class};
                out[i] = new long[]{((Number) ModUnderTest.staticCall(ZP, "predictedBy", t, a)).longValue(),
                        ((Number) ModUnderTest.staticCall(ZP, "hitsBy", t, a)).longValue(),
                        ((Number) ModUnderTest.staticCall(ZP, "skippedBy", t, a)).longValue()};
            }
            out[ZP_SOURCES.length] = new long[]{((Number) ModUnderTest.staticCall(ZP, "predictions")).longValue(),
                    ((Number) ModUnderTest.staticCall(ZP, "misses")).longValue(),
                    ((Number) ModUnderTest.staticCall(ZP, "timeouts")).longValue(),
                    ((Number) ModUnderTest.staticCall(ZP, "usesSeen")).longValue()};
            return out;
        });
    }

    private static long[][] zpDelta(long[][] before, long[][] after) {
        long[][] d = new long[before.length][];
        for (int i = 0; i < before.length; i++) {
            d[i] = new long[before[i].length];
            for (int j = 0; j < before[i].length; j++) {
                d[i][j] = after[i][j] - before[i][j];
            }
        }
        return d;
    }

    private static int zpIdx(String source) {
        return java.util.Arrays.asList(ZP_SOURCES).indexOf(source);
    }

    private static String zpDescribe(long[][] d) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ZP_SOURCES.length; i++) {
            if (d[i][0] != 0 || d[i][1] != 0 || d[i][2] != 0) {
                sb.append(ZP_SOURCES[i]).append(" p").append(d[i][0]).append("/h").append(d[i][1]).append("/s")
                        .append(d[i][2]).append(" ");
            }
        }
        long[] t = d[ZP_SOURCES.length];
        return sb.append("| all p").append(t[0]).append(" miss ").append(t[1]).append(" timeout ").append(t[2])
                .append(" seen ").append(t[3]).toString();
    }

    private static final String[] ZP_GROUPS = {"AUTO_ROUTES", "INTERACTIVE_MAP", "AUTO_PUZZLES", "MANUAL"};

    /** ZPEW on/off, and one Works For group's switch (every other group on). */
    private static void zpSet(ClientGameTestContext ctx, boolean on, String source, boolean sourceOn) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(ZP_CFG);
            ModUnderTest.set(cfg, "setEnabled", on);
            ModUnderTest.call(cfg, "setTimeoutMs", new Class<?>[]{int.class}, new Object[]{1500});
            for (String s : ZP_GROUPS) {
                ModUnderTest.call(cfg, "setWorksForByName", new Class<?>[]{String.class, boolean.class},
                        new Object[]{s, source == null || !s.equals(source) || sourceOn});
            }
        });
    }

    /** Every source's predictions in {@code d} are zero except the allowed ones'. */
    private static void zpOnlyFrom(long[][] d, String label, String... allowed) {
        List<String> ok = java.util.Arrays.asList(allowed);
        for (int i = 0; i < ZP_SOURCES.length; i++) {
            if (!ok.contains(ZP_SOURCES[i])) {
                check(d[i][0] == 0, label + ": " + ZP_SOURCES[i] + " predicted " + d[i][0] + " warp(s) it did not send ("
                        + zpDescribe(d) + ")");
            }
        }
    }

    /** The gaps, in client ticks, between the map hop sends made since {@code sentBefore} were on record. */
    private static List<Long> mapHopGaps(ClientGameTestContext ctx, int sentBefore) {
        List<Long> sends = ctx.computeOnClient(mc -> {
            List<Long> out = new ArrayList<>();
            for (Object o : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor",
                    "hopSendTicks")) {
                out.add(((Number) o).longValue());
            }
            return out;
        });
        List<Long> gaps = new ArrayList<>();
        for (int i = Math.max(1, sentBefore + 1); i < sends.size(); i++) {
            gaps.add(sends.get(i) - sends.get(i - 1));
        }
        return gaps;
    }

    private static int mapHopsSent(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(
                "com.killer560.hub.livemap.autoclear.ClearExecutor", "hopSendTicks")).size());
    }

    /**
     * imap-zpew-1026: the Interactive Map's warp (62-argrim-imwarp's press, run three times) with ZPEW on and Works For
     * "Interactive Map" on - every hop predicted and hit, from the map and nothing else, one hop a tick; with the switch
     * off - none predicted, every hop skipped; with ZPEW off - nothing seen at all. Each run is imwarp's own case, so
     * its checks (planned warps sent, landed, the sneak, the body given back, GrimAC) hold in all three.
     */
    private static void caseZpewMap(Session c) {
        ClientGameTestContext ctx = c.ctx();
        StringBuilder notes = new StringBuilder();
        try {
            String[] mode = {"map on", "map off", "zpew off"};
            for (int k = 0; k < 3; k++) {
                zpSet(ctx, k != 2, "INTERACTIVE_MAP", k != 1);
                JsonObject before = stats();
                int hops0 = mapHopsSent(ctx);
                long[][] z0 = zpCounts(ctx);
                caseMapWarp(c, false);
                ctx.waitTicks(10);
                long[][] d = zpDelta(z0, zpCounts(ctx));
                int im = zpIdx("INTERACTIVE_MAP");
                int ar = zpIdx("AUTO_ROUTES");
                // The route's START node may fire once the map screen closes (he is standing on it): that warp is Auto
                // Routes', not the map's.
                int warps = delta(before, "etherwarps") - (int) (d[ar][0] + d[ar][2]);
                List<Long> gaps = mapHopGaps(ctx, hops0);
                println("zpew map (" + mode[k] + "): " + warps + " server etherwarp(s), hop gaps " + gaps + "; "
                        + zpDescribe(d));
                notes.append(mode[k]).append(": ").append(warps).append(" warps, gaps ").append(gaps).append(", ")
                        .append(zpDescribe(d)).append("; ");
                check(warps >= 2, mode[k] + ": the map made " + warps + " etherwarp(s) - the case proves nothing");
                if (k == 0) {
                    check(d[im][0] == warps && d[im][1] == warps, "map on: " + warps + " map warp(s), " + d[im][0]
                            + " predicted, " + d[im][1] + " hit (" + zpDescribe(d) + ")");
                    long[] t = d[ZP_SOURCES.length];
                    check(t[1] == 0 && t[2] == 0, "map on: " + t[1] + " miss(es), " + t[2] + " timeout(s)");
                    for (long g : gaps) {
                        check(g == 1, "map on: the hops did not go one a tick: gaps " + gaps);
                    }
                    zpOnlyFrom(d, "map on", "INTERACTIVE_MAP", "AUTO_ROUTES");
                } else if (k == 1) {
                    check(d[im][0] == 0 && d[im][2] == warps, "map off: " + d[im][0] + " predicted, " + d[im][2]
                            + " skipped of " + warps + " (" + zpDescribe(d) + ")");
                    zpOnlyFrom(d, "map off", "AUTO_ROUTES");
                } else {
                    long[] t = d[ZP_SOURCES.length];
                    check(t[0] == 0 && t[3] == 0, "zpew off: " + t[0] + " prediction(s), " + t[3] + " use(s) seen");
                }
            }
            c.note("zpew map: " + notes);
        } finally {
            zpSet(ctx, false, null, true);
        }
    }

    /**
     * argrim-origin-fails-1125: 62-argrim-1027-zpew-map's 2nd and 3rd runs (and imwarp-run after imwarp) began with him on
     * the route's START node, where the run before had landed him; the route's load fired node #1, and the case's own
     * tp then moved him 20 blocks while its etherwarp waited for the sneak: GrimAC Simulation .013 every time. Here that
     * on purpose, every tick printed, and the tick each GrimAC line came in.
     */
    private static void caseTpArmed(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        List<Sample> s = List.of();
        List<String> flagTicks = new ArrayList<>();
        try {
            tpRel(ctx, 24.5, 10.5, 0f, 0f);
            ctx.waitTicks(10);
            long m = LogTap.mark();
            startSampling(ctx);
            writeRoute(ctx, List.of(ew(24, 10, 24, 22, true)));
            tpRel(ctx, 6.5, 20.5, 0f, 0f);
            int seen = c.scenario().flags().size();
            for (int i = 0; i < 50; i++) {
                ctx.waitTicks(1);
                int n = c.scenario().flags().size();
                if (n > seen) {
                    flagTicks.add("t" + PacketTrace.tickCount() + " " + c.scenario().flags().get(n - 1));
                    seen = n;
                }
            }
            s = stopSampling(ctx);
            for (Sample x : s) {
                println(String.format(Locale.ROOT, "  tparmed t%d shift=%s pos=%.3f,%.3f,%.3f %s", x.tick(), x.shift(),
                        x.pos().x, x.pos().y, x.pos().z, x.out()));
            }
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]")) {
                    println("  " + l.replaceAll("^.*?\\[AutoRoutes\\]", "[AutoRoutes]"));
                }
            }
            println("tp-armed: GrimAC lines by tick " + flagTicks);
            check(logHas(m, "Fire: room"), "the route never fired its START node under him - the case proves nothing");
            check(logHas(m, "stepping back onto its spot"), "the route never stepped back after the tp - the case proves nothing");
            // The step back must still walk (a tick later than the tp's first tick), not stand there.
            Vec3 landedAt = null;
            for (Sample x : s) {
                if (x.out().contains("accept_teleportation") && landedAt == null) {
                    landedAt = s.get(Math.min(s.size() - 1, s.indexOf(x) + 1)).pos();
                }
            }
            Vec3 last = s.isEmpty() ? null : s.get(s.size() - 1).pos();
            check(landedAt != null && last != null && last.distanceTo(landedAt) > 0.3, "the step back never moved him (from "
                    + landedAt + " to " + last + ")");
        } finally {
            writeRoute(ctx, null);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                    new Object[]{"test over"}));
            ctx.waitTicks(3);
        }
        noteFlags(c, s);
    }

    /**
     * The control for {@link #caseTpArmed}, no route, plain keys: the same tp, then keys pressed on the first tick he is
     * seen at the new spot (what the route's step back did) or a few ticks later. Each variant's GrimAC lines are counted;
     * a flag here with no feature running is the tp's, not the mod's. Expected (2026-11-25, every run): a SNEAKING step on
     * the first tick flags Simulation .013, walking or a tick later never; so it runs expecting flags and fails only if
     * a variant that must stay clean flags.
     */
    private static void caseTpWalkControl(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, true);
        // {sneak, left too, ticks after the landing before the keys go down}
        int[][] variants = {{1, 1, 0}, {0, 1, 0}, {1, 0, 0}, {0, 0, 0}, {1, 1, 1}, {1, 0, 1}, {1, 1, 2}, {1, 1, 3}};
        StringBuilder out = new StringBuilder();
        try {
            for (int[] v : variants) {
                tpRel(ctx, 24.5, 10.5, 0f, 0f);
                ctx.runOnClient(mc -> mc.options.keyShift.setDown(v[0] == 1));
                ctx.waitTicks(10);
                int f0 = c.scenario().flags().size();
                Vec3 from = ctx.computeOnClient(mc -> mc.player.position());
                double[] p = ctx.computeOnClient(mc -> {
                    Object frame = ModUnderTest.staticCall(FRAME, "current");
                    Vec3 w = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(),
                            double.class, double.class, double.class}, new Object[]{frame, 6.5, (double) F, 20.5});
                    return new double[]{w.x, w.y, w.z};
                });
                session.hx().call("dungeon.tp", "x", p[0], "y", p[1], "z", p[2], "yaw", mcYaw(ctx), "pitch", 0f);
                boolean moved = waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(from) > 5));
                if (v[2] > 0) {
                    ctx.waitTicks(v[2]);
                }
                ctx.runOnClient(mc -> {
                    mc.options.keyUp.setDown(true);
                    mc.options.keyLeft.setDown(v[1] == 1);
                });
                ctx.waitTicks(10);
                ctx.runOnClient(mc -> {
                    mc.options.keyUp.setDown(false);
                    mc.options.keyLeft.setDown(false);
                    mc.options.keyShift.setDown(false);
                });
                ctx.waitTicks(15);
                int n = c.scenario().flags().size() - f0;
                String tag = (v[0] == 1 ? "sneak" : "walk") + (v[1] == 1 ? " W+A" : " W") + " +" + v[2] + "t";
                out.append(tag).append(": ").append(moved ? n + " flag(s)" : "tp did not land").append("; ");
                check(moved, tag + ": the tp never moved him - the case proves nothing");
                // Only a sneaking step on the very first tick after the tp draws it (GrimAC 2.3.74, 26.3): the wait Auto
                // Routes' step back keeps must stay clean.
                check(v[0] == 1 && v[2] == 0 || n == 0, tag + ": " + n + " GrimAC line(s) - more than the first tick after the tp flags now");
            }
            println("tp-walk control: " + out);
            c.note("tp-walk control: " + out);
        } finally {
            ctx.runOnClient(mc -> {
                mc.options.keyUp.setDown(false);
                mc.options.keyLeft.setDown(false);
                mc.options.keyShift.setDown(false);
            });
            ctx.waitTicks(3);
        }
        noteFlags(c, List.of());
    }

    private static float mcYaw(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player.getYRot());
    }

    /**
     * imap-zpew-1026: Auto Routes' chain (62-argrim-chain's route) started by his own hand etherwarp: with Works For
     * "Auto Routes" and "Manual Etherwarps" on, the hand warp is MANUAL's and every route warp AUTO_ROUTES' - all hit;
     * Auto Routes off - only the hand warp is predicted; Manual off - only the route's.
     */
    private static void caseZpewRoutes(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        writeRoute(ctx, n);
        List<Sample> all = new ArrayList<>();
        StringBuilder notes = new StringBuilder();
        try {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setEtherwarpsPerSecond",
                    new Class<?>[]{int.class}, new Object[]{20}));
            String[][] runs = {{"both on", null}, {"routes off", "AUTO_ROUTES"}, {"manual off", "MANUAL"}};
            for (String[] run : runs) {
                zpSet(ctx, true, run[1], false);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class},
                        new Object[]{"test"}));
                JsonObject before = stats();
                long[][] z0 = zpCounts(ctx);
                startSampling(ctx);
                warpOnto(ctx, 6.5, 10.5, 6, 6);
                Vec3 landed = waitLanded(ctx, end[0], end[1], 400);
                ctx.waitTicks(15);
                all.addAll(stopSampling(ctx));
                long[][] d = zpDelta(z0, zpCounts(ctx));
                int warps = delta(before, "etherwarps");
                int ar = zpIdx("AUTO_ROUTES");
                int man = zpIdx("MANUAL");
                println("zpew routes (" + run[0] + "): " + warps + " server etherwarp(s), landed " + landed + "; "
                        + zpDescribe(d));
                notes.append(run[0]).append(": ").append(warps).append(" warps, ").append(zpDescribe(d)).append("; ");
                check(landed != null, run[0] + ": the chain did not reach its end (at " + relPos(ctx) + ")");
                check(warps == pts.length + 1, run[0] + ": the server made " + warps + " etherwarps, expected "
                        + (pts.length + 1));
                long wantAr = "AUTO_ROUTES".equals(run[1]) ? 0 : pts.length;
                long wantMan = "MANUAL".equals(run[1]) ? 0 : 1;
                check(d[ar][0] == wantAr && d[ar][1] == wantAr, run[0] + ": Auto Routes predicted/hit " + d[ar][0] + "/"
                        + d[ar][1] + ", expected " + wantAr + " (" + zpDescribe(d) + ")");
                check(d[man][0] == wantMan && d[man][1] == wantMan, run[0] + ": Manual predicted/hit " + d[man][0] + "/"
                        + d[man][1] + ", expected " + wantMan + " (" + zpDescribe(d) + ")");
                check(d[ar][2] == pts.length - wantAr && d[man][2] == 1 - wantMan, run[0] + ": skipped Auto Routes "
                        + d[ar][2] + ", Manual " + d[man][2]);
                check(d[ZP_SOURCES.length][1] == 0 && d[ZP_SOURCES.length][2] == 0, run[0] + ": misses/timeouts "
                        + d[ZP_SOURCES.length][1] + "/" + d[ZP_SOURCES.length][2]);
                zpOnlyFrom(d, run[0], "AUTO_ROUTES", "MANUAL");
            }
            c.note("zpew routes: " + notes);
        } finally {
            zpSet(ctx, false, null, true);
            writeRoute(ctx, null);
        }
        noteFlags(c, all);
    }

    /**
     * imap-zpew-1026: Auto Secret (62-argrim-autosecret, run twice): its map trip's hops are AUTO_SECRET's - predicted
     * with that switch on, skipped with it off - and the route's etherwarp on arrival stays AUTO_ROUTES' either way.
     */
    private static void caseZpewSecret(Session c) {
        ClientGameTestContext ctx = c.ctx();
        StringBuilder notes = new StringBuilder();
        try {
            for (boolean on : new boolean[]{true, false}) {
                zpSet(ctx, true, "AUTO_ROUTES", on);
                long[][] z0 = zpCounts(ctx);
                caseAutoSecret(c, false);
                ctx.waitTicks(10);
                long[][] d = zpDelta(z0, zpCounts(ctx));
                int as = zpIdx("AUTO_SECRET");
                int ar = zpIdx("AUTO_ROUTES");
                String mode = on ? "secret on" : "secret off";
                println("zpew secret (" + mode + "): " + zpDescribe(d));
                notes.append(mode).append(": ").append(zpDescribe(d)).append("; ");
                long trip = d[as][0] + d[as][2];
                check(trip >= 1, mode + ": Auto Secret sent no etherwarp the send tap saw (" + zpDescribe(d) + ")");
                if (on) {
                    check(d[as][0] == trip && d[as][1] == trip, mode + ": " + trip + " trip warp(s), predicted/hit "
                            + d[as][0] + "/" + d[as][1]);
                } else {
                    check(d[as][0] == 0, mode + ": " + d[as][0] + " trip warp(s) predicted");
                }
                check(on ? d[ar][0] >= 1 : d[ar][0] == 0, mode + ": the route's own etherwarp was "
                        + (on ? "not " : "") + "predicted as Auto Routes' (" + zpDescribe(d) + ")");
                zpOnlyFrom(d, mode, "AUTO_SECRET", "AUTO_ROUTES");
            }
            c.note("zpew secret: " + notes);
        } finally {
            zpSet(ctx, false, null, true);
        }
    }

    private static int firstPlannedWarps(long mark) {
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher mm = RUNNING.matcher(l);
            if (mm.find()) {
                return Integer.parseInt(mm.group(1));
            }
        }
        return -1;
    }

    private static int plannedWarps(long mark) {
        int n = -1;
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher mm = RUNNING.matcher(l);
            if (mm.find()) {
                n = Integer.parseInt(mm.group(1));
            }
        }
        return n;
    }

    private static float[] look(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
    }

    private static void openMap(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                McCompat.setScreen(mc, (net.minecraft.client.gui.screens.Screen) Class.forName(IM_SCREEN)
                        .getConstructor(boolean.class).newInstance(false));
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(3);
        String screen = ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc)));
        check(screen.contains("InteractiveMapScreen"), "the Interactive Map did not open: " + screen);
    }

    private static void openEditor(ClientGameTestContext ctx, int n) {
        cmd(ctx, "/ar edit " + n);
        boolean open = waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null
                && McCompat.screen(mc).getClass().getName().equals(EDIT_SCREEN)));
        check(open, "/ar edit " + n + " did not open the node editor (screen "
                + ctx.computeOnClient(mc -> String.valueOf(McCompat.screen(mc))) + ")");
        ctx.waitTicks(3);
    }

    /** A click at the widget's DRAWN center, through the screen's own mouseClicked (96-ar's helper). */
    private static void press(ClientGameTestContext ctx, String label) {
        String result = ctx.computeOnClient(mc -> {
            net.minecraft.client.gui.screens.Screen sc = McCompat.screen(mc);
            if (sc == null) {
                return "no screen";
            }
            net.minecraft.client.gui.components.AbstractWidget found = null;
            for (var child : sc.children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget w
                        && !(w instanceof net.minecraft.client.gui.components.EditBox)) {
                    String l = strip(w.getMessage().getString());
                    if (l.equals(label)) {
                        found = w;
                        break;
                    }
                    if (found == null && l.startsWith(label)) {
                        found = w;
                    }
                }
            }
            if (found == null) {
                return "no button \"" + label + "\"";
            }
            double x = found.getX() + found.getWidth() / 2.0;
            double y = found.getY() + found.getHeight() / 2.0;
            boolean took = sc.mouseClicked(new net.minecraft.client.input.MouseButtonEvent(x, y,
                    new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)), false);
            sc.mouseReleased(new net.minecraft.client.input.MouseButtonEvent(x, y,
                    new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)));
            return took ? "ok" : "click at " + x + "," + y + " on \"" + label + "\" was not taken";
        });
        check("ok".equals(result), result);
        ctx.waitTicks(1);
    }

    private static Class<?> enumClass(String inner) {
        return ModUnderTest.enumValue(AR_CONFIG + "$" + inner, "HYPERION").getClass();
    }

    // ============================================================================================ world

    /** The 96-ar arena: relative x,z 3..27 cleared from F to F+8 on a stone floor at F-1, stone walls round it, and
     *  with {@code wall} a 4-high wall across x 15 the path has to go over. */
    // ---- simmobs2-1101: Auto Clear's Fel and key changes (mod doc-adm-sim-1101) on GrimAC ----

    private static final String AC = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AC_CFG = "com.killer560.hub.autoclear.AutoClearConfig";

    /**
     * Earlier cases leave starred mobs standing (62-argrim-1020-acbat's: the server has no bat, so nothing dies): in the full
     * session acfel saw 5 starred mobs, killed one beside the Fel and woke it without any Fel trip. Every case here starts
     * with none - zombies, endermen and their name stands gone.
     */
    private static void clearLeftoverMobs(Session c) {
        c.server().command("kill @e[type=minecraft:zombie]");
        c.server().command("kill @e[type=minecraft:enderman]");
        c.server().command("kill @e[type=minecraft:armor_stand]");
        c.ctx().waitTicks(5);
    }

    /** Auto Clear on, Hyperion with hops, keys picked up, Walk When Faster on (the forced walks need it). */
    private static void autoClearHyperion(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AC_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.set(cfg, "setPickUpKeys", true);
            ModUnderTest.set(cfg, "setWalkWhenFaster", true);
            Object hype = ModUnderTest.enumValue(AC_CFG + "$Weapon", "HYPERION");
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{hype.getClass()}, new Object[]{hype});
        });
    }

    private static Vec3 relFeet(ClientGameTestContext ctx, double x, double z) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, (double) F, z});
        });
    }

    /** Starts clearRoom on the session's room; returns {done, gaveUp}. */
    private static List<java.util.concurrent.atomic.AtomicReference<String>> startClear(ClientGameTestContext ctx) {
        java.util.concurrent.atomic.AtomicReference<String> done = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicReference<String> gaveUp = new java.util.concurrent.atomic.AtomicReference<>();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AC, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                java.util.function.Consumer.class}, new Object[]{room, (Runnable) () -> done.set("done"),
                (java.util.function.Consumer<String>) gaveUp::set}));
        return List.of(done, gaveUp);
    }

    private static boolean awaitClearEnd(ClientGameTestContext ctx, int ticks) {
        boolean finished = waitFor(ctx, ticks, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AC,
                "isBusy")));
        if (!finished) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AC, "cancel"));
        }
        return finished;
    }

    private static int entityPackets(List<Sample> s) {
        int n = 0;
        for (Sample x : s) {
            n += (int) x.out().stream().filter(p -> p.contains("interact")).count();
        }
        return n;
    }

    private static void printAutoClear(long m) {
        for (String l : LogTap.since(m)) {
            if (l.contains("[AutoClear]") || l.contains("[Path]")) {
                println("  " + l.replaceAll("^.*?\\[(AutoClear|Path)\\]", "[$1]"));
            }
        }
    }

    /**
     * A sleeping starred Fel (Hx {@code dungeon.fel}: Hypixel's invisible, untouchable Dinnerbone enderman under its star
     * tag, woken by a player within 9 blocks) 19 blocks from him, and an awake starred zombie 9 blocks off. Auto Clear must
     * kill the zombie, then - with only the sleeper left - etherwarp inside the Fel's wake range ("is asleep ... trip to"),
     * wait for it to show and kill it. {@code walk}: the Fel is held asleep (wake range 0) until the etherwarp has landed
     * and he waits, then the server moves him back to the start (the position packet a setback is) and the Fel wakes at 9
     * again; the second approach must be the forced WALK ("the etherwarp ended ... walking", ShortWalk's keys). Required
     * either way: both dead, the Fel woke before it died, no entity packet, and GrimAC silent for the whole stretch.
     */
    private static void caseAutoClearFel(Session c, boolean walk) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().call("dungeon.felKeyReset");
        clearLeftoverMobs(c);
        autoClearHyperion(ctx);
        tpRel(ctx, 5.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        Vec3 zAt = relFeet(ctx, 11.5, 8.5);
        Vec3 fAt = relFeet(ctx, 24.5, 15.5);
        JsonObject zombie = c.hx().call("dungeon.starred", "x", zAt.x, "y", zAt.y, "z", zAt.z).getAsJsonObject();
        JsonObject fel = c.hx().call("dungeon.fel", "x", fAt.x, "y", fAt.y, "z", fAt.z, "wake", walk ? 0.0 : 9.0)
                .getAsJsonObject();
        ctx.waitTicks(20);
        int felId = fel.get("mobId").getAsInt();
        String seen = ctx.computeOnClient(mc -> {
            net.minecraft.world.entity.Entity e = mc.level.getEntity(felId);
            List<?> starred = (List<?>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature", "starredMobs",
                    new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc});
            return (e == null ? "no Fel entity" : e.getType() + " invisible=" + e.isInvisible()) + ", starred mobs "
                    + starred.size() + ", Fel among them " + starred.contains(e);
        });
        println(c.name() + ": client sees " + seen);
        JsonObject before = stats();
        long m = LogTap.mark();
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        int walksBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AC, "walks"));
        startSampling(ctx);
        var ends = startClear(ctx);
        boolean setBack = false;
        if (walk) {
            boolean waiting = waitFor(ctx, 600, () -> logHas(m, "inside its wake range - waiting for it to wake")
                    || !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AC, "isBusy")));
            if (waiting && logHas(m, "inside its wake range - waiting for it to wake")) {
                Vec3 back = start;
                session.hx().call("dungeon.tp", "x", back.x, "y", back.y, "z", back.z, "yaw", lookYaw, "pitch", 0f);
                c.hx().call("dungeon.felKeySet", "id", fel.get("mob").getAsString(), "value", 9.0);
                setBack = true;
            }
        }
        boolean finished = awaitClearEnd(ctx, 1200);
        ctx.waitTicks(5);
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AC_CFG), "setEnabled", false));
        String zState = c.hx().call("dungeon.alive", "id", zombie.get("mob").getAsString(), "stand",
                zombie.get("stand").getAsString()).getAsString();
        JsonObject fs = c.hx().call("dungeon.felKeyState").getAsJsonObject().getAsJsonObject("fels")
                .getAsJsonObject(fel.get("mob").getAsString());
        int walks = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AC, "walks")) - walksBefore;
        int interacts = entityPackets(s);
        printAutoClear(m);
        printTrace(c.name(), s);
        println(c.name() + ": " + (finished ? "finished" : "STILL RUNNING") + ", onDone=" + ends.get(0).get()
                + " onGiveUp=" + ends.get(1).get() + ", zombie " + zState + ", Fel " + fs + ", set back " + setBack
                + ", walks " + walks + ", Wither Impacts " + delta(before, "witherImpacts") + ", etherwarps "
                + delta(before, "etherwarps") + ", entity packets " + interacts);
        check(seen.contains("invisible=true") && seen.contains("Fel among them true"),
                "the client did not see the Fel as a sleeping (invisible) starred mob: " + seen);
        check(!"alive".equals(zState), "the awake starred zombie is still alive");
        check("dead".equals(fs.get("state").getAsString()), "the Fel is " + fs.get("state").getAsString());
        check(fs.get("impactsAtWake").getAsInt() >= 0, "the Fel never woke (it died asleep?)");
        check(logHas(m, "is asleep") && logHas(m, "trip to"), "no etherwarp trip toward the sleeping Fel");
        check(logHas(m, "inside its wake range - waiting for it to wake"), "Auto Clear never waited inside the wake range");
        if (walk) {
            check(setBack, "the setback was never sent (Auto Clear never waited at the Fel)");
            check(logHas(m, "the etherwarp ended") && walks > 0, "after the setback the Fel was not walked to (walks "
                    + walks + ")");
        }
        check(interacts == 0, interacts + " entity packet(s): a melee hit or an entity click");
        check(finished && ends.get(0).get() != null && ends.get(1).get() == null, "clearRoom ended onDone="
                + ends.get(0).get() + " onGiveUp=" + ends.get(1).get());
        c.note(c.name() + ": sleeping Fel woken by " + (walk ? "a walk after a setback" : "an etherwarp") + " ("
                + String.format(Locale.ROOT, "%.1f", fs.get("wokeAt").getAsDouble()) + " blocks), killed with the zombie;"
                + " walks " + walks + ", etherwarps " + delta(before, "etherwarps"));
        noteFlags(c, s);
    }

    /**
     * A dropped Wither Key (Hx {@code dungeon.witherKey}: a "Wither Key" stand the server hands over with Hypixel's "has
     * obtained Wither Key!" to a player within 6 blocks) 20 blocks off, and one starred zombie. Auto Clear must go for the
     * key first (an etherwarp trip "trip to Wither Key"), get it ("picked up"), then kill the zombie. {@code walk}: the key
     * cannot be taken (range 0) until the trip has landed and he waits; then the server moves him back to the start and
     * the range is 6 again, so the etherwarps "ended" out of reach and the key must be WALKED to ("walking to it").
     */
    private static void caseAutoClearKey(Session c, boolean walk) {
        caseAutoClearKey(c, walk, null);
    }

    private static void caseAutoClearKey(Session c, boolean walk, dev.testkit.gametest.SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        // His use and swap change what the trip does before the walk; those rows judge the walk, the wire and the flags only.
        boolean full = act == null || act == dev.testkit.gametest.SameTick.Act.ATTACK;
        resetRoutes(ctx);
        arena(ctx, false);
        c.hx().call("dungeon.felKeyReset");
        clearLeftoverMobs(c);
        autoClearHyperion(ctx);
        tpRel(ctx, 5.5, 15.5, -90f, 0f);
        ctx.waitTicks(10);
        Vec3 zAt = relFeet(ctx, 11.5, 22.5);
        Vec3 kAt = relFeet(ctx, 24.5, 9.5);
        JsonObject zombie = c.hx().call("dungeon.starred", "x", zAt.x, "y", zAt.y, "z", zAt.z).getAsJsonObject();
        JsonObject key = c.hx().call("dungeon.witherKey", "x", kAt.x, "y", kAt.y, "z", kAt.z, "range", walk ? 0.0 : 6.0)
                .getAsJsonObject();
        ctx.waitTicks(20);
        int keysSeen = ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys",
                "dropped", new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc})).size());
        JsonObject before = stats();
        long m = LogTap.mark();
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        int walksBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AC, "walks"));
        startSampling(ctx);
        dev.testkit.gametest.SameTick st = act == null ? null : ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act,
                act == dev.testkit.gametest.SameTick.Act.ATTACK ? 3 : 1,
                p -> p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket
                        || (p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket mp && mp.hasRotation()), 7, 8)
                .armedBy(() -> logHas(m, "walking to it")));
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            c.server().command(hitTarget());   // his attack lands on something, so it goes out
            ctx.waitTicks(2);
        }
        var ends = startClear(ctx);
        boolean setBack = false;
        boolean sawWalk = false;   // read at once: his use every tick fills the log tap
        if (walk) {
            boolean waiting = waitFor(ctx, 600, () -> logHas(m, "reach - waiting for the pickup")
                    || !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AC, "isBusy")));
            if (waiting && logHas(m, "reach - waiting for the pickup")) {
                session.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", lookYaw, "pitch", 0f);
                c.hx().call("dungeon.felKeySet", "id", key.get("stand").getAsString(), "value", 6.0);
                setBack = true;
                sawWalk = waitFor(ctx, 200, () -> logHas(m, "walking to it"));
            }
        }
        boolean finished = awaitClearEnd(ctx, 1200);
        ctx.waitTicks(5);
        if (st != null) {
            dev.testkit.gametest.SameTick.judge(c, st, "keywalk " + act, dev.testkit.gametest.SameTick.Expect.ACTED);
        }
        List<Sample> s = stopSampling(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AC_CFG), "setEnabled", false));
        String zState = c.hx().call("dungeon.alive", "id", zombie.get("mob").getAsString(), "stand",
                zombie.get("stand").getAsString()).getAsString();
        JsonObject ks = c.hx().call("dungeon.felKeyState").getAsJsonObject().getAsJsonObject("keys")
                .getAsJsonObject(key.get("stand").getAsString());
        int walks = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AC, "walks")) - walksBefore;
        int interacts = entityPackets(s);
        printAutoClear(m);
        printTrace(c.name(), s);
        println(c.name() + ": " + (finished ? "finished" : "STILL RUNNING") + ", onDone=" + ends.get(0).get()
                + " onGiveUp=" + ends.get(1).get() + ", keys seen " + keysSeen + ", zombie " + zState + ", key " + ks
                + ", set back " + setBack + ", walks " + walks + ", etherwarps " + delta(before, "etherwarps")
                + ", entity packets " + interacts);
        check(!full || keysSeen == 1, "the client saw " + keysSeen + " Wither Key stand(s)");
        check(!full || !ks.get("takenBy").getAsString().isEmpty(), "the Wither Key was never picked up");
        check(!full || logHas(m, "[AutoClear] key: trip to Wither Key"), "no etherwarp trip to the Wither Key");
        check(!full || logHas(m, "picked up"), "Auto Clear never counted the key picked up");
        check(!full || !"alive".equals(zState), "the starred zombie is still alive");
        if (walk) {
            check(setBack, "the setback was never sent (Auto Clear never waited at the key)");
            check((sawWalk || logHas(m, "walking to it")) && walks > 0, "after the setback the key was not walked to (walks " + walks
                    + ")");
        }
        if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
            c.server().command("kill @e[tag=achypehit]");
        }
        check(act == dev.testkit.gametest.SameTick.Act.ATTACK || interacts == 0, interacts + " entity packet(s): a melee hit or an entity click");
        check(!full || finished && ends.get(0).get() != null && ends.get(1).get() == null, "clearRoom ended onDone="
                + ends.get(0).get() + " onGiveUp=" + ends.get(1).get());
        c.note(c.name() + ": Wither Key taken " + String.format(Locale.ROOT, "%.1f", ks.get("takenAt").getAsDouble())
                + " blocks off by " + (walk ? "a walk after a setback" : "an etherwarp trip") + ", zombie killed; walks "
                + walks + ", etherwarps " + delta(before, "etherwarps"));
        noteFlags(c, s);
    }

    // ---- armaster-1115: Master Mode: One Try / Skip Kills for the crypt node and Kill Mimic ----

    private static void armasterFlags(ClientGameTestContext ctx, boolean oneTry, boolean skip) {
        ctx.runOnClient(mc -> {
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setMasterOneTry", oneTry);
            ModUnderTest.set(ar, "setMasterSkipKills", skip);
        });
    }

    /** The floor the mod reads off the sidebar, e.g. "M7" or "F7". */
    private static void armasterFloor(Session c, String floor) {
        ClientGameTestContext ctx = c.ctx();
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(" + floor + ")");
        check(waitFor(ctx, 400, () -> floor.equals(ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(
                "com.killer560.hub.secrets.DungeonState", "getFloor")))), "the mod never read floor " + floor);
    }

    /** A Hyperion crypt node then a jump node; returns the sampled packets. The log mark is kept in {@code mark[0]}. */
    private static List<Sample> armasterCrypt(Session c, String floor, boolean oneTry, boolean skip, long[] mark) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        armasterFloor(c, floor);
        armasterFlags(ctx, oneTry, skip);
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptWeapon",
                new Class<?>[]{enumClass("CryptWeapon")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$CryptWeapon",
                        "HYPERION")}));
        JsonObject crypt = node("CRYPT", 14, 14, 0f, 10f);
        crypt.addProperty("start", true);
        writeRoute(ctx, List.of(crypt, node("JUMP", 14, 14, 0f, 0f)));
        mark[0] = LogTap.mark();
        startSampling(ctx);
        walkOnto(ctx, 14.5, 11.5, 14, 14);
        waitFor(ctx, 60, () -> logHas(mark[0], "Node #2"));
        ctx.waitTicks(30);
        return stopSampling(ctx);
    }

    private static void armasterReset(ClientGameTestContext ctx) {
        armasterFlags(ctx, false, false);
    }

    /** Master Mode + One Try: exactly one use_item for the crypt step, no wait for a kill, node #2 fires at once. */
    private static void caseArmasterOneTry(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long[] m = new long[1];
        try {
            List<Sample> s = armasterCrypt(c, "M7", true, false, m);
            printTrace("armaster-onetry", s);
            check(logHas(m[0], "CRYPT acted"), "the crypt node never acted (nothing ran)");
            check(logHas(m[0], "Master Mode, One Try"), "One Try never ended the crypt step");
            check(useTicks(s).size() == 1, "One Try sent " + useTicks(s).size() + " use_item packet(s), expected exactly 1");
            check(!logHas(m[0], "up, moving on"), "the crypt step ran out its attack time instead of moving on at once");
            check(logHas(m[0], "Node #2"), "the next node never fired");
            c.note("armaster one try: 1 use_item, route went on with the target alive");
            noteFlags(c, s);
        } finally {
            armasterReset(ctx);
        }
    }

    /** Master Mode + One Try + Skip Kills: no use at all and the route goes on. */
    private static void caseArmasterSkip(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long[] m = new long[1];
        try {
            List<Sample> s = armasterCrypt(c, "M7", true, true, m);
            printTrace("armaster-skip", s);
            check(logHas(m[0], "Master Mode, Skip Kills on"), "Skip Kills never skipped the crypt step (nothing ran)");
            check(useTicks(s).isEmpty(), "Skip Kills sent " + useTicks(s).size() + " use_item packet(s), expected 0");
            check(logHas(m[0], "Node #2"), "the next node never fired");
            c.note("armaster skip: 0 use_item, route went on");
            noteFlags(c, s);
        } finally {
            armasterReset(ctx);
        }
    }

    /** A normal floor with both on and with Skip alone in master (One Try off): the old behavior, held use until the kill. */
    private static void caseArmasterNormal(Session c) {
        ClientGameTestContext ctx = c.ctx();
        long[] m = new long[1];
        try {
            for (Object[] v : new Object[][]{{"F7", true, true}, {"M7", false, true}}) {
                resetRoutes(ctx);
                arena(ctx, false);
                armasterFloor(c, (String) v[0]);
                armasterFlags(ctx, (Boolean) v[1], (Boolean) v[2]);
                ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setCryptWeapon",
                        new Class<?>[]{enumClass("CryptWeapon")}, new Object[]{ModUnderTest.enumValue(
                                AR_CONFIG + "$CryptWeapon", "HYPERION")}));
                JsonObject crypt = node("CRYPT", 14, 14, 0f, 10f);
                crypt.addProperty("start", true);
                tpRel(ctx, 14.5, 8.5, 0f, 0f);
                ctx.waitTicks(10);
                m[0] = LogTap.mark();
                writeRoute(ctx, List.of(crypt, node("JUMP", 14, 14, 0f, 0f)));
                startSampling(ctx);
                walkOnto(ctx, 14.5, 11.5, 14, 14);
                check(waitFor(ctx, 40, () -> logHas(m[0], "CRYPT acted")), v[0] + ": the crypt node never acted");
                ctx.waitTicks(24);
                check(!logHas(m[0], "Master Mode"), v[0] + " " + v[1] + "/" + v[2] + ": a Master Mode rule applied");
                c.hx().chat("A Prince falls. +1 Bonus Score");
                check(waitFor(ctx, 40, () -> logHas(m[0], "CRYPT: 1 kill(s)")), v[0] + ": the kill never ended the node");
                List<Sample> s = stopSampling(ctx);
                check(useTicks(s).size() >= 4, v[0] + ": old behavior held use for only " + useTicks(s).size() + " use(s)");
                c.note("armaster " + v[0] + " one try " + v[1] + " skip " + v[2] + ": old behavior, " + useTicks(s).size() + " uses");
            }
        } finally {
            armasterReset(ctx);
        }
    }

    /** Kill Mimic (Hyperion) after a trapped chest: Skip Kills in Master Mode never uses it. */
    private static void caseArmasterMimicSkip(Session c) {
        ClientGameTestContext ctx = c.ctx();
        resetRoutes(ctx);
        arena(ctx, false);
        armasterFloor(c, "M7");
        armasterFlags(ctx, true, true);
        ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic",
                new Class<?>[]{enumClass("KillMimic")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic",
                        "HYPERION")}));
        try {
            setBlocks(ctx, Map.of(new int[]{13, F, 22}, "minecraft:trapped_chest"));
            JsonObject chest = node("USE_ITEM", 10, 22, -90f, 20f);
            chest.addProperty("start", true);
            writeRoute(ctx, List.of(chest));
            long m = LogTap.mark();
            walkOnto(ctx, 7.5, 22.5, 10, 22);
            check(waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null)), "the trapped chest never opened");
            check(waitFor(ctx, 60, () -> logHas(m, "Master Mode, Skip Kills on")), "Kill Mimic was not skipped (nothing ran)");
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            ctx.waitTicks(10);
            check(!logHas(m, "used straight down"), "Kill Mimic used the Hyperion despite Skip Kills");
            c.note("armaster mimic skip: Kill Mimic left alone in Master Mode");
        } finally {
            armasterReset(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "setKillMimic",
                    new Class<?>[]{enumClass("KillMimic")}, new Object[]{ModUnderTest.enumValue(AR_CONFIG + "$KillMimic",
                            "OFF")}));
        }
    }

    /** Both settings survive save + load, and default OFF. */
    private static void caseArmasterSave(Session c) {
        ClientGameTestContext ctx = c.ctx();
        try {
            armasterFlags(ctx, true, true);
            boolean[] back = ctx.computeOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.call(ar, "save", new Class<?>[]{}, new Object[]{});
                ModUnderTest.set(ar, "setMasterOneTry", false);
                ModUnderTest.set(ar, "setMasterSkipKills", false);
                ModUnderTest.staticCall(AR_CONFIG, "load");
                Object ar2 = ModUnderTest.config(AR_CONFIG);
                return new boolean[]{ModUnderTest.getBoolean(ar2, "isMasterOneTry"),
                        ModUnderTest.getBoolean(ar2, "isMasterSkipKills")};
            });
            check(back[0] && back[1], "Master Mode settings did not survive save + load: " + back[0] + "/" + back[1]);
            c.note("armaster settings saved and loaded: one try " + back[0] + ", skip kills " + back[1]);
        } finally {
            armasterReset(ctx);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "save", new Class<?>[]{}, new Object[]{}));
        }
    }

    private static void arena(ClientGameTestContext ctx, boolean wall) {
        List<String> set = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            List<String> out = new ArrayList<>();
            for (int x = 3; x <= 27; x++) {
                for (int z = 3; z <= 27; z++) {
                    boolean edge = x == 3 || x == 27 || z == 3 || z == 27;
                    out.add(spec(real(frame, x, F - 1, z), "minecraft:stone"));
                    for (int y = F; y <= F + 8; y++) {
                        boolean solid = (edge && y <= F + 3) || (wall && !edge && x == 15 && y <= F + 3);
                        out.add(spec(real(frame, x, y, z), solid ? "minecraft:stone" : "minecraft:air"));
                    }
                }
            }
            return out;
        });
        session.hx().call("dungeon.blocks", "blocks", set);
        ctx.waitTicks(10);
        // Loose items are picked up as secrets. The world persists between runs, and the rebuild above knocks the last
        // case's chests and levers (1020-autoclearaura's, an earlier run's) out as drops: 1016-auraawait's await was
        // met by three of them with no click at all (2026-10-20). Every arena starts with none.
        session.server().command("kill @e[type=minecraft:item]");
        ctx.waitTicks(2);
    }

    private static String spec(BlockPos p, String state) {
        return p.getX() + " " + p.getY() + " " + p.getZ() + " " + state;
    }

    private static BlockPos real(Object frame, int x, int y, int z) {
        return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock", new Class<?>[]{frame.getClass(), BlockPos.class},
                new Object[]{frame, new BlockPos(x, y, z)});
    }

    private static void setBlocks(ClientGameTestContext ctx, Map<int[], String> blocks) {
        List<String> set = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            List<String> out = new ArrayList<>();
            for (var e : blocks.entrySet()) {
                out.add(spec(real(frame, e.getKey()[0], e.getKey()[1], e.getKey()[2]), e.getValue()));
            }
            return out;
        });
        session.hx().call("dungeon.blocks", "blocks", set);
        ctx.waitTicks(4);
    }

    private static BlockState blockState(ClientGameTestContext ctx, int x, int y, int z) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(real(ModUnderTest.staticCall(FRAME, "current"), x, y, z)));
    }

    private static boolean blockAir(ClientGameTestContext ctx, int x, int y, int z) {
        return blockState(ctx, x, y, z).isAir();
    }

    private static JsonObject stats() {
        return session.hx().call("dungeon.stats").getAsJsonObject();
    }

    private static int delta(JsonObject before, String key) {
        return stats().get(key).getAsInt() - before.get(key).getAsInt();
    }

    private static float lookYaw;
    private static float lookPitch;

    private static Object lastFrame;

    /** Server teleport to relative feet (x, F, z), looking along a RELATIVE yaw. */
    private static void tpRel(ClientGameTestContext ctx, double x, double z, float relYaw, float pitch) {
        Vec3 target = tpRelNow(ctx, x, z, relYaw, pitch);
        waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> mc.player.position().distanceTo(target) < 0.05));
        ctx.waitTicks(2);
    }

    /** {@link #tpRel} without waiting for the arrival. */
    private static Vec3 tpRelNow(ClientGameTestContext ctx, double x, double z, float relYaw, float pitch) {
        double[] p = ctx.computeOnClient(mc -> {
            Object cur = ModUnderTest.staticCall(FRAME, "current");
            // out of the room (a way-out walk ended there) there is none: the last one placed him
            Object frame = cur != null ? cur : lastFrame;
            lastFrame = frame;
            Vec3 v = (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), double.class,
                    double.class, double.class}, new Object[]{frame, x, (double) F, z});
            float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRealYaw", new Class<?>[]{frame.getClass(), float.class},
                    new Object[]{frame, relYaw});
            return new double[]{v.x, v.y, v.z, yaw};
        });
        lookYaw = (float) p[3];
        lookPitch = pitch;
        session.hx().call("dungeon.tp", "x", p[0], "y", p[1], "z", p[2], "yaw", (float) p[3], "pitch", pitch);
        return new Vec3(p[0], p[1], p[2]);
    }

    /**
     * Arrives on a node the way he does: placed two-odd blocks short of it, facing it, and WALKED on with the forward
     * key until the route starts (or 40 ticks), then the key is let go.
     */
    private static void walkOnto(ClientGameTestContext ctx, double fx, double fz, int tx, int tz) {
        // Facing the node's center exactly from (fx, fz), both relative.
        float yaw = (float) Math.toDegrees(Math.atan2(-(tx + 0.5 - fx), tz + 0.5 - fz));
        tpRel(ctx, fx, fz, yaw, 0f);
        ctx.waitTicks(10);
        ctx.getInput().holdKey(o -> o.keyUp);
        try {
            waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
        }
    }

    /**
     * Arrives on a node by etherwarping onto it BY HAND, as he would: from (sx, sz) looking at the floor of (tx, tz),
     * the sneak key held, the use key pressed once (a vanilla click: use-on-block, then use), the sneak let go once
     * he has landed. The server's etherwarp puts him on the block center, so an etherwarp start node fires from
     * exactly where it was written - walking in fires it from the ring's edge, which on a long warp is a block short.
     */
    private static void warpOnto(ClientGameTestContext ctx, double sx, double sz, int tx, int tz) {
        warpOnto(ctx, sx, sz, tx, tz, null);
    }

    /** {@code beforeUse} runs on the client right before the use key is pressed. */
    private static void warpOnto(ClientGameTestContext ctx, double sx, double sz, int tx, int tz, Runnable beforeUse) {
        int fx = (int) Math.floor(sx);
        int fz = (int) Math.floor(sz);
        tpRel(ctx, sx, sz, relYawTo(fx, fz, tx, tz), pitchTo(fx, fz, tx, tz));
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.getInput().holdKey(o -> o.keyShift);
        try {
            ctx.waitTicks(4);
            if (beforeUse != null) {
                ctx.runOnClient(mc -> beforeUse.run());
            }
            ctx.getInput().pressKey(o -> o.keyUse);
            waitFor(ctx, 40, () -> ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
        } finally {
            ctx.getInput().releaseKey(o -> o.keyShift);
        }
    }

    private static boolean stampNearSpikeRelease(String line) {
        int open = line.indexOf('[');
        long rel = dev.testkit.harness.LagSpike.releasedAt();
        if (open < 0 || line.length() < open + 9 || rel <= 0) {
            return false;
        }
        try {
            java.time.LocalTime at = java.time.LocalTime.parse(line.substring(open + 1, open + 9));
            java.time.LocalTime released = java.time.Instant.ofEpochMilli(rel).atZone(java.time.ZoneId.systemDefault()).toLocalTime();
            return Math.abs(java.time.Duration.between(released, at).toSeconds()) <= 2;
        } catch (java.time.format.DateTimeParseException e) {
            return false;
        }
    }

    private static Vec3 relPos(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(FRAME, "current");
            if (frame == null) {
                return new Vec3(Double.NaN, Double.NaN, Double.NaN);
            }
            return (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                    new Object[]{frame, mc.player.position()});
        });
    }

    /**
     * Waits until he stands in relative block (x, z) at the arena floor; his position then, or null. Checks now, then after
     * each of {@code ticks} ticks (so {@code ticks == 0} is a single look at where he is now - it used to check nothing and
     * always answered null, which made every "has not landed yet" assertion through it vacuous, 2026-10-15).
     */
    private static Vec3 waitLanded(ClientGameTestContext ctx, int x, int z, int ticks) {
        for (int i = 0; i <= ticks; i++) {
            Vec3 p = relPos(ctx);
            if (Math.floor(p.x) == x && Math.floor(p.z) == z && Math.abs(p.y - F) < 0.2) {
                return p;
            }
            if (i < ticks) {
                ctx.waitTicks(1);
            }
        }
        return null;
    }

    /**
     * Puts him back in the pasted room if an earlier case left him elsewhere. The Dungeon Autopilot case walks him on
     * to explore the arena's other (unidentified) map cells and stops there, where {@code RouteCoords.Frame.current()}
     * is null (no room under his feet), so every later case that needs the frame threw "frame is null". A real player
     * standing in an unidentified room has no frame either, so this is the harness's state, not the mod's.
     */
    private static void ensureInRoom(ClientGameTestContext ctx) {
        if (frameIsRoom(ctx)) {
            return;
        }
        println("a case before this one left him outside " + room + " (frame " + frameString(ctx) + "): placing him back");
        session.hx().call("dungeon.tp", "x", CENTRE + 0.5, "y", (double) F, "z", CENTRE + 3.5, "yaw", 0f, "pitch", 0f);
        if (!waitFor(ctx, 300, () -> frameIsRoom(ctx))) {
            throw new AssertionError("could not put him back in " + room + ": frame " + frameString(ctx));
        }
        ctx.waitTicks(5);
    }

    private static boolean frameIsRoom(ClientGameTestContext ctx) {
        return room.equals(ctx.computeOnClient(mc -> {
            Object f = ModUnderTest.staticCall(FRAME, "current");
            return f == null ? null : (String) ModUnderTest.call(f, "roomName", new Class<?>[]{}, new Object[]{});
        }));
    }

    private static String frameString(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(FRAME, "current")));
    }

    // ============================================================================================ routes

    private static float relYawTo(int fx, int fz, int tx, int tz) {
        return (float) Math.toDegrees(Math.atan2(-(tx - fx), tz - fz));
    }

    /** Pitch from a sneaking eye over block (fx,fz) down onto the top center of the floor block at (tx,tz). */
    private static float pitchTo(int fx, int fz, int tx, int tz) {
        double horiz = Math.hypot(tx - fx, tz - fz);
        return (float) Math.toDegrees(Math.atan2(1.27, horiz));
    }

    private static JsonObject node(String type, int x, int z, float yaw, float pitch) {
        JsonObject o = new JsonObject();
        o.addProperty("type", type);
        o.addProperty("x", x + 0.5);
        o.addProperty("y", (double) F);
        o.addProperty("z", z + 0.5);
        o.addProperty("yaw", yaw);
        o.addProperty("pitch", pitch);
        return o;
    }

    private static JsonObject ew(int fx, int fz, int tx, int tz, boolean start) {
        JsonObject o = node("ETHERWARP", fx, fz, relYawTo(fx, fz, tx, tz), pitchTo(fx, fz, tx, tz));
        o.addProperty("landing", String.format(Locale.US, "%.3f %.3f %.3f", tx + 0.5, F + 0.05, tz + 0.5));
        if (start) {
            o.addProperty("start", true);
        }
        return o;
    }

    private static void writeRoute(ClientGameTestContext ctx, List<JsonObject> nodes) {
        ctx.runOnClient(mc -> {
            try {
                Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
                JsonObject routes = new JsonObject();
                if (nodes != null) {
                    JsonArray arr = new JsonArray();
                    nodes.forEach(arr::add);
                    JsonObject r = new JsonObject();
                    r.add("nodes", arr);
                    routes.add(room, r);
                }
                JsonObject root = new JsonObject();
                root.addProperty("version", 1);
                root.add("routes", routes);
                Files.createDirectories(file.getParent());
                Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
                ModUnderTest.staticCall(STORE, "reload");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        ctx.waitTicks(2);
    }

    private static void resetRoutes(ClientGameTestContext ctx) {
        ensureInRoom(ctx);
        ctx.runOnClient(mc -> {
            McCompat.setScreen(mc, null);
            ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test reset"});
            mc.player.getInventory().setSelectedSlot(3);
        });
        forgetRunMemory(ctx);
        writeRoute(ctx, null);
    }

    /**
     * Every case starts a fresh run, as the sim cases do: Auto Routes remembers for the run (RouteRunMemory) the secrets,
     * bats and routes already done, and with the session's earlier cases all in the same room, 62-argrim-autosecret and
     * -autopilot found "Andesite: its route already ran to the end this run" and stopped at once (2026-10-15) - so they
     * tested nothing. A jar from before the class existed has nothing to forget.
     */
    private static void forgetRunMemory(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Class.forName("com.killer560.hub.autoroutes.RouteRunMemory");
            } catch (ClassNotFoundException e) {
                return;
            }
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset", new Class<?>[]{},
                    new Object[]{});
        });
    }

    private static JsonArray fileNodes(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
                if (!Files.exists(file)) {
                    return new JsonArray();
                }
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonObject routes = root.getAsJsonObject("routes");
                if (routes == null || !routes.has(room)) {
                    return new JsonArray();
                }
                return routes.getAsJsonObject(room).getAsJsonArray("nodes");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
    }

    private static int plans(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(PLANNER, "plansStarted"));
    }

    // ============================================================================================ input

    /** Types a line into a real ChatScreen and submits it. An /ar add is typed facing the way the last tpRel asked. */
    private static void cmd(ClientGameTestContext ctx, String line) {
        if (line.startsWith("/ar add")) {
            waitFor(ctx, 200, () -> !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning")));
        }
        ctx.runOnClient(mc -> {
            if (line.startsWith("/ar add")) {
                mc.player.setYRot(lookYaw);
                mc.player.setXRot(lookPitch);
            }
            net.minecraft.client.gui.screens.ChatScreen screen = new net.minecraft.client.gui.screens.ChatScreen("", false);
            McCompat.setScreen(mc, screen);
            screen.handleChatInput(line, true);
            if (McCompat.screen(mc) == screen) {
                McCompat.setScreen(mc, null);
            }
        });
        ctx.waitTicks(2);
    }

    /** A real right click on a relative block, through the game mode (his click). */
    private static void rightClick(ClientGameTestContext ctx, int x, int y, int z, Direction face) {
        // He LOOKS at it first (a turn, reported by the next movement packet), then clicks the point his ray strikes.
        // Clicking a block's center while facing elsewhere is not a click a hand makes: GrimAC RotationPlace flagged
        // exactly that on the first version of this helper (2026-10-05).
        ctx.runOnClient(mc -> {
            BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
            Vec3 eye = mc.player.getEyePosition();
            Vec3 c = Vec3.atCenterOf(pos);
            double dx = c.x - eye.x;
            double dy = c.y - eye.y;
            double dz = c.z - eye.z;
            float yaw = (float) -Math.toDegrees(Math.atan2(dx, dz));
            float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.sqrt(dx * dx + dz * dz)));
            mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
            mc.player.setXRot(pitch);
        });
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> {
            BlockPos pos = real(ModUnderTest.staticCall(FRAME, "current"), x, y, z);
            Vec3 eye = mc.player.getEyePosition();
            var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
            Vec3 c = Vec3.atCenterOf(pos);
            BlockHitResult hit = shape.isEmpty() ? null
                    : shape.clip(eye, eye.add(c.subtract(eye).normalize().scale(eye.distanceTo(c) + 1.5)), pos);
            if (hit == null) {
                hit = new BlockHitResult(c, face, pos, false);
            }
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        });
        ctx.waitTicks(2);
    }

    // ============================================================================================ helpers

    /** Prints whatever Grim said during the case (the session then fails it) next to the packets that earned it. */
    private static void noteFlags(Session c, List<Sample> s) {
        c.ctx().waitTicks(10);
        List<String> flags = c.scenario().flags();
        if (flags.isEmpty()) {
            println(c.name() + ": GrimAC silent for this case");
            return;
        }
        println(c.name() + ": GrimAC said " + flags.size() + " line(s):");
        for (String f : flags) {
            println("    " + f);
        }
        printTrace(c.name() + " (flagged)", s);
    }

    private static boolean waitFor(ClientGameTestContext ctx, int ticks, Supplier<Boolean> cond) {
        for (int i = 0; i < ticks; i++) {
            if (cond.get()) {
                return true;
            }
            ctx.waitTicks(1);
        }
        return cond.get();
    }

    /** The trap walk crossed its way out, or the route stopped because he left the room on it. */
    private static boolean outOfRoom(long m) {
        return logHas(m, "crossed the way out") || logHas(m, "the route stopped (room unknown)")
                || logHas(m, "the route stopped (left the trap room)");
    }

    private static boolean logHas(long mark, String text) {
        return logIndex(mark, text) >= 0;
    }

    private static boolean logHasAll(long mark, String a, String b) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(a) && l.contains(b)) {
                return true;
            }
        }
        return false;
    }

    private static int logIndex(long mark, String text) {
        List<String> lines = LogTap.since(mark);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(text)) {
                return i;
            }
        }
        return -1;
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void println(String s) {
        System.out.println("[62-argrim] " + s);
    }

    private static void teardown(ClientGameTestContext ctx) {
        try {
            resetRoutes(ctx);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false));
        } catch (Throwable ignored) {
            // never replaces the verdict
        }
    }
}
