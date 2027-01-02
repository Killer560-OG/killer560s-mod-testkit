package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.Report;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * AP3's runtime, tick-exact, against a live GrimAC (killer560, 2026-10-06):
 * <ul>
 *   <li>"look nodes mean that the second I hit the look node I should be looking that direction tick 1" -
 *       {@code 63-ap3-look-*}: the camera (what {@code getViewYRot}/{@code getViewXRot} hand the renderer) is at the
 *       node's angle at the END of the first client tick whose position is inside the box, and stays there.</li>
 *   <li>"Same concept for use nodes they should go off the tick i enter it" - {@code 63-ap3-use-*}: on the wire, the
 *       use is the very next packet group after the movement packet that put him in the box - no movement packet in
 *       between - and it carries the rotation the following movement packet reports (GrimAC BadPacketsJ's rule).</li>
 *   <li>"hitting a node doesnt stop another node unless it is ... a walk ... a stop node or align node" -
 *       {@code 63-ap3-hold-<type>}: a RUN carries him into one node of each type; does the run go on?</li>
 *   <li>The stopwatch HUD hides 10 s after the stopwatch stopped ({@code 63-ap3-stopwatch-hud}).</li>
 *   <li>Two switches shipped without tests: /ap3 and /ar tab-complete when switched on after joining
 *       ({@code 63-ap3-cmdtree}), and server corrections ({@code 63-ap3-corrections}: chat line + alarm, never a stop).</li>
 * </ul>
 * Everything is driven the way he drives it: a real W press walks him into a RUN node's box, he lets go inside it,
 * and AP3 carries him from there. The harness never writes his position or rotation; a lane is changed with a
 * server {@code tp}. Every case first proves the thing under test actually happened (the box was entered, the
 * packet was sent, distance was covered) before it judges anything.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class Ap3RuntimeTests implements FabricClientGameTest {

    static final String SESSION = "63-ap3-session";
    private static final String P = "com.killer560.hub.ap3.";
    static final String EXEC = P + "Ap3Executor";
    static final String FEATURE = P + "Ap3Feature";
    static final String CONFIG = P + "Ap3Config";
    static final String STORE = P + "Ap3Store";
    private static final String NODE = P + "Ap3Node";
    private static final String TYPE = P + "Ap3Node$Type";
    static final String AREA = P + "Ap3Area";

    /** Floor block layer; the player stands at FLOOR + 1. Lanes run +x from LANE_X0, one every LANE_DZ in z. */
    static final int FLOOR = 120;
    static final int LANE_X0 = 0;
    private static final int LANE_LEN = 48;
    private static final int LANE_DZ = 8;
    /** Lanes built up front and each time lane() comes within {@link #LANES_AHEAD} of the end: all 240 a full group uses took 15 to
     *  35 s of every run, however few cases it had. It must never wrap: with 32 lanes the 33rd (1018-ap3-run-centre) went
     *  back to lane 0, a 248-block teleport into chunks the client no longer had - it fell into them, the server put
     *  it back, and about one run in four Grim set back the case's own hand walk (Simulation .150944, before AP3 ran). */
    private static final int LANES = 24;
    /** Cases reach past their own lane (a release node 40 blocks on, a leap 12). */
    private static final int LANES_AHEAD = 8;
    private static final String WAND = "AP3_TEST_WAND";

    private static int nextLane;
    private static int builtLanes;
    private static Session session;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        Session.run(ctx, SESSION, (server, s) -> setup(ctx, s), s -> {
            // First: it reconnects, which is why it cannot follow anything that relies on this world's state.
            s.test("63-ap3-cmdtree", Ap3RuntimeTests::caseCommandTree);
            s.test("63-ap3-look-walk", Ap3RuntimeTests::caseLookWalk);
            s.test("63-ap3-1226-step-walk", Ap3RuntimeTests::caseStepAfterTp);
            s.test("63-ap3-look-queued", Ap3RuntimeTests::caseLookQueued);
            s.test("63-ap3-path-speedup", c -> casePathSpeed(c, 0.274, 0.4, 400, null));
            s.test("63-ap3-path-speeddown", c -> casePathSpeed(c, 0.4, 0.274, 400, null));
            s.test("63-ap3-path-speedup-slow", c -> casePathSpeed(c, 0.274, 0.4, 2000, null));
            // His own right click or scroll in every tick of it, so also in the one the new plan's keys and yaw take over.
            s.test("63-ap3-path-speedup-use", c -> casePathSpeed(c, 0.274, 0.4, 400, SameTick.Act.USE));
            s.test("63-ap3-path-speedup-swap", c -> casePathSpeed(c, 0.274, 0.4, 400, SameTick.Act.SWAP));
            s.test("63-ap3-path-end-normal", c -> casePathEnd(c, 0.1, false));
            s.test("63-ap3-path-end-fast", c -> casePathEnd(c, 0.4, false));
            s.test("63-ap3-path-end-run", c -> casePathEnd(c, 0.274, true));
            s.test("63-ap3-use-walk", c -> caseUse(c, "63-ap3-use-walk", false, false));
            s.test("63-ap3-use-swap", c -> caseUse(c, "63-ap3-use-swap", true, false));
            s.test("63-ap3-use-on-block", c -> caseUse(c, "63-ap3-use-on-block", false, true));
            s.test("63-ap3-block-walk", c -> caseInteract(c, "BLOCK"));
            s.test("63-ap3-boom-walk", c -> caseInteract(c, "BOOM"));
            // RotationPlace is judged per place, so one clean place is a sample, not a rate: four more.
            for (int i = 2; i <= 5; i++) {
                s.test("63-ap3-block-rep-" + i, c -> caseInteract(c, "BLOCK"));
            }
            // GrimAC gives a place the next movement packet's rotation only within 15 ms of it: a slow client tick
            // (25 ms of it after the mod's START work) must not open that gap (todo-blood-ap3-grim-1018).
            s.test("1018-ap3-block-slow-tick", c -> {
                startStallMs = 25;
                try {
                    caseInteract(c, "BLOCK");
                } finally {
                    startStallMs = 0;
                }
            });
            for (String type : new String[]{"LOOK", "USE", "STOPWATCH", "JUMP", "EDGE", "BLOCK", "BOOM", "TERMINAL",
                    "LEAP_COUNTER", "TERM_AURA", "STOP", "ALIGN", "AXIS_ALIGN", "FAST_ALIGN", "WALK"}) {
                String name = "63-ap3-hold-" + type.toLowerCase(Locale.ROOT).replace('_', '-');
                s.test(name, c -> caseHold(c, name, type));
            }
            s.test("63-ap3-hold-boom-then-stop", Ap3RuntimeTests::caseBoomThenStop);
            s.test("63-ap3-stopwatch-hud", Ap3RuntimeTests::caseStopwatchHud);
            s.test("63-ap3-stopwatch-lock", Ap3RuntimeTests::caseStopwatchLock);
            s.test("1110-ap3-stopwatch-align", c -> caseStopwatchEnd(c, true));
            s.test("1110-ap3-stopwatch-touch", c -> caseStopwatchEnd(c, false));
            // mod doc-etable-1101: the Emergency Cancel Key stops AP3 (on top of its own stop rules) and holds it.
            if (Ap3Crystal1109Cases.cheatBuild()) {
                s.test("1101-ap3-ecancel", Ap3RuntimeTests::caseEmergencyCancel);
            } else {
                Scenario.skipped("1101-ap3-ecancel", "AP3 is cheat-only (legit jar)");
            }
            // mod blood-ap3-1018 (killer560's doc item 11): the ss modifier, and overlapping walk/run boxes.
            s.test("1018-ap3-ss-wait", Ap3RuntimeTests::caseSsWait);
            s.test("1018-ap3-run-centre", Ap3RuntimeTests::caseRunCentre);
            // mod ap3-breaker-tick-1022 (killer560: the breaker "must break the very next tick after the teleport"):
            // Breaker Aura's first dig after a landing, on blocks the client already has and on blocks it first sees
            // after landing. Last but one, so a failure here costs no other case.
            s.test("1022-ap3-breaker-tp", c -> caseBreakerTeleport(c, "1022-ap3-breaker-tp", Arrival.LOADED, false));
            s.test("1022-ap3-breaker-tp-run", c -> caseBreakerTeleport(c, "1022-ap3-breaker-tp-run", Arrival.LOADED, true));
            s.test("1022-ap3-breaker-tp-late-blocks",
                    c -> caseBreakerTeleport(c, "1022-ap3-breaker-tp-late-blocks", Arrival.BLOCKS_LATER, false));
            s.test("1022-ap3-breaker-tp-new-chunk",
                    c -> caseBreakerTeleport(c, "1022-ap3-breaker-tp-new-chunk", Arrival.NEW_CHUNK, false));
            s.test("1022-ap3-breaker-ew", Ap3RuntimeTests::caseBreakerEtherwarp);
            s.test("1022-ap3-breaker-leap-menu",
                    c -> caseBreakerTeleport(c, "1022-ap3-breaker-leap-menu", Arrival.AFTER_MENU, false));
            // mod ap3-backwards-1026: the ledge guard, the boom that runs to its use, the leapcounter: gate.
            Ap3Fix1026Cases.register(s);
            // mod ap3setback-1116: a WALK/RUN queued during an align that he has left yields to the one he stands in.
            Ap3QueuedMover1116Cases.register(s);
            // mod ap3-eeend-jitter-1201: a RUN crossed on the way into an align that comes before it never drives after it.
            Ap3AlignEnd1201Cases.register(s);
            // mod ap3-stairs-1026: stairs, half-step spirals, lava beside and under the align.
            Ap3Stairs1026Cases.register(s);
            // mod ap3-edge-nojump-0101: the edge modifier over a half-step and a drop.
            Ap3EdgeStep0101Cases.register(s);
            // mod answers-ghost-1212: a dungeon ghost drives no route.
            Ap3Ghost1212Cases.register(s);
            // mod ap3-shotsteer-1027: AP3 steers every shot tick; a momentum-keeping charge.
            Ap3ShotSteer1027Cases.register(s);
            // mod ap3-levers-1027: option (a), a lever clicked with no turn, measured against GrimAC (expecting flags).
            Ap3Levers1027Cases.register(s);
            // mod ap3-s2ee3-1027: his RUN #33 and stair-straddling Fast Align #34, rebuilt from his traces.
            Ap3S2ee3Cases.register(s);
            // mod ap3-s2ee3-1027: the close suffix (after a terminal is closed).
            Ap3Close1027Cases.register(s);
            // mod doc-routes-1101: the Crystal node (Spring Boots).
            Ap3Crystal1101Cases.register(s);
            // mod align12-1110: Fast Align, tick-exact (2-tick / 1-tick stop on a 1x1 block).
            Align12Cases.register(s);
            Align12LeapCases.register(s);
            Ap3ServerEcho1224Cases.register(s);
            // mod doc-routes-1101: Etherwarp Overlay on carpets and the p3sim crosshair; Advanced Position's y velocity.
            Doc1101EtherPosCases.register(s);
            Ap3Gates1027Cases.register(s);
            Ap3Crystals1112Cases.register(s);
            Ap3CrystalGate1204Cases.register(s);
            Ap3PhaseWait1204Cases.register(s);
            Ap3Crystal1109Cases.register(s);
            Ap3BlinkCombo1027Cases.register(s);
            // mod ap3-stop-1101: a Term Aura stops him like a Stop; a Stop / Term Aura fires once per entry.
            Ap3Stop1101Cases.register(s);
            // mod answers-ap3jump-1212: a server lagback onto a recent spot no longer stops AP3; a jump to a new spot does.
            Ap3Lagback1212Cases.register(s);
            // automation-in-mod-screens-1126: AP3 keeps running under the mod's settings menu.
            Ap3ModScreen1126Cases.register(s);
            Ap3DelRedo1112Cases.register(s);
            // grimgapA-1105: his own use / swap / teleport answer / left click in the tick a node acts.
            Ap3SameTick1105Cases.register(s);
            // Inventory Walk on: AP3 keeps running under his own inventory.
            Ap3InvWalkCases.register(s);
            // mod ap3-blink-1026: the Blink Charge and Blink Release nodes. Registered last: 1026-ap3-blink-leap keeps the
            // bank through a leap (killer560 2026-10-27) and GrimAC's BadPacketsN from it lands on the next case's lane
            // teleport, so the Blink cases run right before 63-ap3-corrections (blinkmerge-1027).
            // mod ap3-auditfix-1210: a Blink Release inside Hypixel's quiet time; a Fast Align on a wall.
            Ap3AuditFix1210Cases.register(s);
            Ap3Blink1026Cases.register(s);
            s.testExpectingFlags("63-ap3-corrections", Ap3RuntimeTests::caseCorrection);
            // burn1212: his own transmission during AP3 sounds no correction alarm; a real correction still does.
            if (Ap3Crystal1109Cases.cheatBuild()) {
                s.testExpectingFlags("1212-ap3-own-teleport", Ap3RuntimeTests::caseOwnTeleport);
            } else {
                Scenario.skipped("1212-ap3-own-teleport", "AP3 is cheat-only (legit jar)");
            }
            onClient(ctx, mc -> {
                PacketTrace.tap = null;
                return null;
            });
        });
    }

    // ------------------------------------------------------------------------------------------------- setup

    private static void setup(ClientGameTestContext ctx, Session s) {
        s.scenario().assertDetectorWorks();
        LogTap.install();
        TestMap map = TestMap.on(s.server());
        nextLane = 0; // the floor below is new: every lane is fresh again
        session = s;
        builtLanes = LANES;
        map = floor(s, map, -4, LANES * LANE_DZ + 4);
        map.surface(FLOOR + 1)
                .catchFloor(FLOOR - 20)
                .survival()
                .clearInventory()
                .command("item replace entity @p hotbar.3 with minecraft:stick[minecraft:custom_data={id:\"" + WAND + "\"}]")
                .command("item replace entity @p hotbar.5 with minecraft:smooth_stone_slab 64")
                .command("item replace entity @p hotbar.6 with minecraft:tnt[minecraft:custom_data={id:\"SUPERBOOM_TNT\"}] 64")
                .spawn(LANE_X0 + 0.5, 0.5, -90f)
                .build();
        ctx.runOnClient(mc -> {
            ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled");
            Object cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setChatFeedback", true);
            installProbe();
        });
        if (plainPlaces(ctx, s, 0.5, new int[]{5, 5, 3}) == 0) {
            throw new AssertionError("warm-up placed nothing: the cases would meet a cold server");
        }
    }

    /**
     * ap3grp-1109: GrimAC 2.3.74's RotationPlace keeps a per-player buffer for the whole session: a place that misses
     * the look sets it to 1, and while it is above 0 every place is ALSO judged by the look the server held BEFORE it
     * (pre-flying), so AP3's place, whose look rides the movement packet right after it, is cancelled and never reaches
     * the server. Only a clean place drains it, by 0.1 (a cancelled one does not), so it takes 11 (1 - 10 x 0.1 is still
     * above 0 in doubles). A case that draws RotationPlace on purpose (1027-ap3-lever-noturn) calls this after it, or
     * every place in the cases after it (1105-ap3-same-block-*) fails "server look -90/0". It places on lane {@code z}, the
     * case's own: lane 0 is far away by then and its chunks gone (the next case read its lever as air).
     */
    static void drainRotationPlace(ClientGameTestContext ctx, Session s, double z) {
        s.server().command("item replace entity @p hotbar.5 with minecraft:smooth_stone_slab 64");
        s.server().command("item replace entity @p hotbar.6 with minecraft:tnt[minecraft:custom_data={id:\"SUPERBOOM_TNT\"}] 64");
        int[] slots = new int[11];
        java.util.Arrays.fill(slots, 5);
        int placed = plainPlaces(ctx, s, z, slots);
        if (placed < slots.length) {
            throw new AssertionError("RotationPlace drain sent " + placed + " of " + slots.length + " plain places");
        }
    }

    /**
     * Plain places from the hotbar {@code slots}, each with the look sent ticks before it (40 degrees down at the floor
     * ahead of lane {@code z}'s start, each cleared after it); returns how many went out. ap3-blockuse-1027: the session starts
     * with three (slab, slab, wand use-on-block) before any case.
     * A freshly started test server takes 8-40 ms to process its FIRST block place (cold code in the anticheat and the
     * server; measured by the testmod's {@code [testkit-gap]} probe), and GrimAC 2.3.74 counts that time against the 15 ms
     * in which it lends a place the NEXT movement packet's rotation ({@code CheckManagerListener.handleQueuedPlaces},
     * server {@code currentTimeMillis} at each packet). AP3 turns on the packet right after its place, so the session's
     * first AP3 place (63-ap3-use-on-block) drew RotationPlace post-flying whenever the machine was busy, and pre-flying on
     * every place after it (ten cases, 2026-10-26/27). A place whose look went out ticks before it is clean however slow
     * the server is, and afterwards the cases measure AP3, not a cold server.
     */
    private static int plainPlaces(ClientGameTestContext ctx, Session s, double z, int[] slots) {
        int zc = (int) Math.floor(z);
        s.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 40", LANE_X0 + 0.5, FLOOR + 1, z));
        s.server().sync(20);
        ctx.waitTicks(10);
        String clear = String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", LANE_X0 + 1, FLOOR + 1, zc - 1,
                LANE_X0 + 5, FLOOR + 3, zc + 1);
        int placed = 0;
        for (int slot : slots) {
            ctx.getInput().pressKey(options -> options.keyHotbarSlots[slot]);
            ctx.waitTicks(10);
            // ap3c262: under load (26.2, server "43 ticks behind" after the floor build) the floor had not reached the
            // client 10 ticks after the tp, every look met air, nothing was placed and the warm-up failed; and once the
            // client was not in a world yet (mc.player null). Wait for the floor under the look, bounded.
            s.waitUntil("the floor under his look on the client", mc -> mc.player != null && floorHit(mc) != null, 200);
            boolean sent = onClient(ctx, mc -> {
                net.minecraft.world.phys.BlockHitResult b = floorHit(mc);
                if (b == null) {
                    return false;
                }
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND, b);
                dev.testkit.compat.McCompat.swingArm(mc.player);
                return true;
            });
            if (sent) {
                placed++;
            }
            ctx.waitTicks(10);
            s.server().command(clear);
            s.server().sync(5);
        }
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        s.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, FLOOR + 1, z));
        s.server().sync(20);
        ctx.waitTicks(10);
        System.out.println("[" + SESSION + "] plain places: " + placed + " of " + slots.length + " sent"
                + " (the server log's [testkit-gap] lines time each)");
        return placed;
    }

    /** The block his look meets within 4.5, or null. */
    private static net.minecraft.world.phys.BlockHitResult floorHit(Minecraft mc) {
        Vec3 eye = mc.player.getEyePosition();
        float yr = mc.player.getYRot() * Mth.DEG_TO_RAD;
        float pr = mc.player.getXRot() * Mth.DEG_TO_RAD;
        Vec3 dir = new Vec3(-Mth.sin(yr) * Mth.cos(pr), -Mth.sin(pr), Mth.cos(yr) * Mth.cos(pr));
        net.minecraft.world.phys.HitResult h = mc.level.clip(new net.minecraft.world.level.ClipContext(eye,
                eye.add(dir.scale(4.5)), net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player));
        return h instanceof net.minecraft.world.phys.BlockHitResult b && h.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                ? b : null;
    }

    // ------------------------------------------------------------------------------------------------- probe

    /** One thing that happened, in the order it happened on the client thread. */
    record Ev(int tick, String kind, double x, double y, double z, float yRot, float xRot, float viewY, float viewX,
              int slot, String extra) {
    }

    private static final List<Ev> EVENTS = new ArrayList<>();
    private static volatile boolean recording;
    /** Milliseconds every recorded START_CLIENT_TICK sleeps after the mod's own START work; 0 = none. */
    private static volatile int startStallMs;
    private static int tick;
    private static boolean probeInstalled;

    /** END markers come from a listener registered after the mod's, so AP3's own END tick has already run when one
     *  is written; packets the mod sends from START land after the previous END marker and before this START. */
    private static void installProbe() {
        if (probeInstalled) {
            return;
        }
        probeInstalled = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (recording) {
                // After the mod's own START listeners: the position and the picks are what Breaker Aura just judged
                // from (Zero Ping is off in the breaker cases, so a pick it dug is still standing here).
                LocalPlayer sp = mc.player;
                add(new Ev(tick, "S", sp == null ? 0 : sp.getX(), sp == null ? 0 : sp.getY(), sp == null ? 0 : sp.getZ(),
                        0, 0, 0, 0, -1, sp == null || probePicks.isEmpty() ? "" : String.valueOf(eligiblePicks(mc))));
                if (startStallMs > 0) {
                    // A slow tick: registered after the mod's START listeners, so this sits between anything the mod
                    // sends at START and the player tick's movement packet (1018-ap3-block-slow-tick).
                    try {
                        Thread.sleep(startStallMs);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!recording || mc.player == null) {
                return;
            }
            LocalPlayer p = mc.player;
            add(new Ev(tick, "E", p.getX(), p.getY(), p.getZ(), p.getYRot(), p.getXRot(), p.getViewYRot(1f),
                    p.getViewXRot(1f), p.getInventory().getSelectedSlot(), ""));
            tick++;
        });
        PacketTrace.tap = Ap3RuntimeTests::onPacket;
    }

    private static void onPacket(Packet<?> packet) {
        if (!recording) {
            return;
        }
        if (packet instanceof ServerboundMovePlayerPacket m) {
            add(new Ev(tick, "move", m.getX(Double.NaN), m.getY(Double.NaN), m.getZ(Double.NaN),
                    m.getYRot(Float.NaN), m.getXRot(Float.NaN), 0, 0, -1, ""));
        } else if (packet instanceof ServerboundUseItemPacket u) {
            add(new Ev(tick, "use", 0, 0, 0, dev.testkit.compat.McPackets.useItemYRot(u), dev.testkit.compat.McPackets.useItemXRot(u), 0, 0, -1, ""));
        } else if (packet instanceof ServerboundUseItemOnPacket u) {
            add(new Ev(tick, "useon", 0, 0, 0, Float.NaN, Float.NaN, 0, 0, -1,
                    dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().toShortString() + " " + dev.testkit.compat.McPackets.useItemOnHitResult(u).getDirection()));
        } else if (packet instanceof ServerboundSetCarriedItemPacket c) {
            add(new Ev(tick, "carry", 0, 0, 0, 0, 0, 0, 0, c.getSlot(), ""));
        } else if (packet instanceof ServerboundPlayerActionPacket a) {
            add(new Ev(tick, "action", 0, 0, 0, 0, 0, 0, 0, -1, a.getAction().name()));
        }
    }

    /** When each event was recorded (System.nanoTime), for the place-to-movement-packet gap GrimAC times. */
    private static final java.util.Map<Ev, Long> EVENT_NS = new java.util.IdentityHashMap<>();

    private static void add(Ev e) {
        synchronized (EVENTS) {
            EVENTS.add(e);
            EVENT_NS.put(e, System.nanoTime());
        }
    }

    /** Milliseconds between two recorded events, or NaN when either was not timed. */
    private static double msBetween(Ev a, Ev b) {
        synchronized (EVENTS) {
            Long x = EVENT_NS.get(a);
            Long y = EVENT_NS.get(b);
            return x == null || y == null ? Double.NaN : (y - x) / 1e6;
        }
    }

    static void startProbe(ClientGameTestContext ctx) {
        onClient(ctx, mc -> {
            synchronized (EVENTS) {
                EVENTS.clear();
                EVENT_NS.clear();
            }
            tick = 0;
            recording = true;
            return null;
        });
    }

    static List<Ev> stopProbe(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> {
            recording = false;
            synchronized (EVENTS) {
                return new ArrayList<>(EVENTS);
            }
        });
    }

    // ------------------------------------------------------------------------------------------------- nodes

    static Object node(String type, double x, double z, float yaw, float pitch, double length, double width) {
        try {
            Class<?> cls = Class.forName(NODE);
            Object n = cls.getConstructor(Class.forName(TYPE), double.class, double.class, double.class, float.class,
                    float.class).newInstance(ModUnderTest.enumValue(TYPE, type), x, (double) FLOOR + 1, z, yaw, pitch);
            set(n, "length", length);
            set(n, "width", width);
            return n;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot make an AP3 " + type + " node", e);
        }
    }

    static void set(Object node, String field, Object value) {
        try {
            Field f = node.getClass().getField(field);
            f.set(node, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Ap3Node." + field, e);
        }
    }

    static boolean contains(Object node, Vec3 p) {
        return (Boolean) ModUnderTest.call(node, "contains", new Class<?>[]{Vec3.class}, new Object[]{p});
    }

    /** Replace the boss chain (the one AP3 runs under Force Dungeon) with {@code nodes}; never saved. */
    @SuppressWarnings("unchecked")
    static void setChain(Object... nodes) {
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        Object area = ModUnderTest.enumValue(AREA, "BOSS");
        Object chain;
        try {
            chain = store.getClass().getMethod("forAreaOrCreate", Class.forName(AREA),
                    Class.forName("com.killer560.hub.dungeonclass.DungeonClass")).invoke(store, area, null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Ap3Store.forAreaOrCreate", e);
        }
        List<Object> list = (List<Object>) ModUnderTest.call(chain, "nodes", new Class<?>[]{}, new Object[]{});
        list.clear();
        list.addAll(List.of(nodes));
    }

    // ------------------------------------------------------------------------------------------------- driving

    /** A fresh lane: z of its center line. A group that outgrows the floor gets more of it, never a reused lane. */
    static double lane() {
        if (nextLane + LANES_AHEAD >= builtLanes) {
            int from = builtLanes * LANE_DZ + 5;
            builtLanes += LANES;
            floor(session, TestMap.on(session.server()), from, builtLanes * LANE_DZ + 4).build();
        }
        return nextLane++ * LANE_DZ + 0.5;
    }

    /** One long floor for lanes from z0 to z1, in slices (a fill is capped at 32768 blocks). */
    private static TestMap floor(Session s, TestMap map, int z0, int z1) {
        for (int z = z0; z <= z1; z += 16) {
            map.fill(LANE_X0 - 8, FLOOR, z, LANE_X0 + LANE_LEN + 8, FLOOR, Math.min(z + 15, z1), "smooth_stone");
            // Up to FLOOR + 12: a USE node looks up at pitch -35 and must meet air within reach. Cleared only to + 4,
            // a normal-world seed with terrain at y 125 over a lane turned 63-ap3-use-walk/-swap into a block click
            // (final-1027, 26.2: "useon 7, 125, 19", "expected exactly one use packet, saw 0").
            map.fill(LANE_X0 - 8, FLOOR + 1, z, LANE_X0 + LANE_LEN + 8, FLOOR + 12, Math.min(z + 15, z1), "air");
            // The test server runs every queued console command in ONE tick: all 86 slices at once held it ~30 s on 26.2
            // (c262 only, 11-12..14), the client's keep-alive timed out ("Client disconnected") and the warm-up place in
            // setup read mc.player null. A few slices per batch, built (and synced) before the next, keep each tick short.
            if (((z - z0) / 16 + 1) % 6 == 0) {
                map.build();
                map = TestMap.on(s.server());
            }
        }
        return map;
    }

    /**
     * Server tp to (x, y, z) with the given look ("yaw pitch"), then wait until the client has the chunks of z from x0 to x1.
     * After a long teleport (the 1027 S2EE3 and boss-floor cases sit far from the lanes) the client does not have the
     * chunks yet, and standing in them while they arrive drew GrimAC Simulation .150944 before AP3 ran
     * (1027-ap3-close-terminal after 1027-ap3-s2ee3-leapin-low, every full 63-ap3 group, ap3grp-1109; 1027-ap3-s2ee3-lowstep
     * .629553 on 26.2, quarsweep-1116). Such a jump goes in spectator, which Grim does not simulate, and he is put back in his
     * mode once every chunk is in. Ask the chunk source: ClientLevel.hasChunk (and so level.hasChunkAt) is hard-wired true
     * on 26.x, which made this gate and the wait below no-ops until ap3grp2-1110.
     */
    static void jumpTo(Session c, double x, double y, double z, String look, int x0, int x1) {
        ClientGameTestContext ctx = c.ctx();
        String[] seen = new String[1];
        String mode = onClient(ctx, mc -> {
            boolean loaded = mc.level.getChunkSource().hasChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
            seen[0] = String.format(Locale.ROOT, "jump from (%.1f, %.1f, %.1f) to (%.1f, %.1f, %.1f): chunk loaded %b, mode %s",
                    mc.player.getX(), mc.player.getY(), mc.player.getZ(), x, y, z, loaded, mc.gameMode.getPlayerMode());
            return loaded ? null : mc.gameMode.getPlayerMode().name().toLowerCase(Locale.ROOT);
        });
        c.note(seen[0]);
        if (mode != null) {
            c.server().command("gamemode spectator @p");
        }
        c.server().command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f %s", x, y, z, look));
        c.server().sync(20);
        ctx.waitTicks(15);
        c.waitUntil("the chunks on the client", mc -> {
            for (int cx = x0; cx <= x1; cx += 8) {
                if (!mc.level.getChunkSource().hasChunk(cx >> 4, (int) Math.floor(z) >> 4)) {
                    return false;
                }
            }
            return true;
        }, 200);
        if (mode != null) {
            c.server().command("gamemode " + mode + " @p");
            c.server().sync(20);
            ctx.waitTicks(10);
        }
    }

    /**
     * Put him at the lane's start (server tp, facing +x), arm the given nodes, then walk him into the RUN box with a
     * real W press and let go inside it - the hand-over AP3 is built for. Returns once the run is carrying him.
     */
    static void walkIntoRun(Session c, double z, Object run, Object... rest) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> {
            ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test lane"});
            ModUnderTest.staticCall(FEATURE, "setForceDungeon", new Class<?>[]{boolean.class}, new Object[]{true});
            setChain();
            dev.testkit.gametest.mod.Needs.need("ap3", "63-ap3-");
            return null;
        });
        // Slot 1 is meant to be empty: an item picked up off the world (wildflowers, 2026-10-18) made every Block case
        // place that instead of the slab, with no slot change to judge.
        c.server().command("kill @e[type=item]");
        c.server().command("item replace entity @p hotbar.0 with minecraft:air");
        jumpTo(c, LANE_X0 + 0.5, FLOOR + 1, z, "-90 0", LANE_X0 - 8, LANE_X0 + LANE_LEN + 8);
        ctx.waitTicks(5);
        Object[] all = new Object[rest.length + 1];
        all[0] = run;
        System.arraycopy(rest, 0, all, 1, rest.length);
        onClient(ctx, mc -> {
            setChain(all);
            return null;
        });
        ctx.waitTicks(2);
        ctx.getInput().holdKey(options -> options.keyUp);
        boolean inside = false;
        List<String> trace = new ArrayList<>();
        for (int i = 0; i < 60 && !inside; i++) {
            ctx.waitTick();
            int tick = i;
            inside = onClient(ctx, mc -> {
                if (tick % 10 == 0) {
                    // Why a walk stalls (ap3c262): a screen up, W not down, no tick of his, or his chunk missing.
                    LocalPlayer p = mc.player;
                    trace.add(String.format(Locale.ROOT, "walk t%d: pos (%.3f, %.3f, %.3f) d (%.4f, %.4f, %.4f) W %b"
                                    + " input %s ground %b screen %s chunk %b tickCount %d AP3 running %s",
                            tick, p.getX(), p.getY(), p.getZ(), p.getDeltaMovement().x, p.getDeltaMovement().y,
                            p.getDeltaMovement().z, mc.options.keyUp.isDown(), p.input.keyPresses,
                            p.onGround(), McCompat.screen(mc) == null ? "none" : McCompat.screen(mc).getClass().getSimpleName(),
                            mc.level.getChunkSource().hasChunk(p.getBlockX() >> 4, p.getBlockZ() >> 4), p.tickCount,
                            ModUnderTest.staticCall(EXEC, "isRunning")));
                }
                return contains(run, mc.player.position());
            });
        }
        ctx.getInput().releaseKey(options -> options.keyUp);
        if (!inside) {
            trace.forEach(c::note);
            throw new AssertionError("walking with W never reached the RUN node's box - nothing below would mean anything");
        }
        c.waitUntil("AP3 running the RUN node's held walk",
                mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"), 10);
    }

    /** A RUN node at the start of a lane, pointing +x, box 2x2 so a hand walk lands in it. */
    static Object runNode(double z) {
        return node("RUN", LANE_X0 + 3.0, z, -90f, 0f, 2.0, 2.0);
    }

    // ------------------------------------------------------------------------------------------------- analysis

    /** The first END marker at which {@code node} contains his position, or null. */
    static Ev firstInside(ClientGameTestContext ctx, List<Ev> evs, Object node) {
        return onClient(ctx, mc -> {
            for (Ev e : evs) {
                if (e.kind().equals("E") && contains(node, new Vec3(e.x(), e.y(), e.z()))) {
                    return e;
                }
            }
            return null;
        });
    }

    static Ev endAt(List<Ev> evs, int t) {
        for (Ev e : evs) {
            if (e.kind().equals("E") && e.tick() == t) {
                return e;
            }
        }
        return null;
    }

    private static int indexOf(List<Ev> evs, Ev e) {
        for (int i = 0; i < evs.size(); i++) {
            if (evs.get(i) == e) {
                return i;
            }
        }
        return -1;
    }

    /**
     * How far a sent yaw may sit from the node's: PlaceRotationGuard moves a turn that would repeat the one before a
     * recent block click by up to nine 0.01 steps (GrimAC DuplicateRotPlace), so it depends on the cases run before.
     */
    private static final float YAW_NUDGE = 0.095f;

    private static boolean angleEq(float a, float b, float tol) {
        return Math.abs(Mth.wrapDegrees(a - b)) <= tol;
    }

    static void dump(Session c, List<Ev> evs, int fromTick, int toTick) {
        for (Ev e : evs) {
            if (e.tick() < fromTick || e.tick() > toTick) {
                continue;
            }
            String line = switch (e.kind()) {
                case "E" -> String.format(Locale.ROOT, "t%d E pos(%.3f, %.3f) rot(%.2f, %.2f) view(%.2f, %.2f) slot %d",
                        e.tick(), e.x(), e.z(), e.yRot(), e.xRot(), e.viewY(), e.viewX(), e.slot());
                case "S" -> "t" + e.tick() + " S";
                case "move" -> String.format(Locale.ROOT, "t%d   move pos(%.3f, %.3f) rot(%.2f, %.2f)",
                        e.tick(), e.x(), e.z(), e.yRot(), e.xRot());
                case "use" -> String.format(Locale.ROOT, "t%d   use rot(%.2f, %.2f)", e.tick(), e.yRot(), e.xRot());
                case "carry" -> "t" + e.tick() + "   carry slot " + e.slot();
                default -> "t" + e.tick() + "   " + e.kind() + " " + e.extra();
            };
            c.note(line);
        }
    }

    // ------------------------------------------------------------------------------------------------- LOOK

    /** RUN, then a LOOK across the lane: the view must be at the node's angle on the entry tick, and the run goes on. */
    private static void caseLookWalk(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        Object run = runNode(z);
        Object look = node("LOOK", LANE_X0 + 10.0, z, 37.5f, 12.25f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 22.0, z, -90f, 0f, 2.0, 3.0);
        startProbe(ctx);
        walkIntoRun(c, z, run, look, stop);
        ctx.waitTicks(80);
        List<Ev> evs = stopProbe(ctx);
        Ev entry = firstInside(ctx, evs, look);
        if (entry == null) {
            throw new AssertionError("never entered the LOOK box - the run did not carry him there");
        }
        dump(c, evs, entry.tick() - 2, entry.tick() + 4);
        String why = lookVerdict(evs, entry, 37.5f, 12.25f);
        Ev later = endAt(evs, entry.tick() + 12);
        double carried = later == null ? 0 : later.x() - entry.x();
        c.note(String.format(Locale.ROOT, "traveled %.2f blocks in the 12 ticks after the LOOK", carried));
        if (why != null) {
            throw new AssertionError(why);
        }
        if (carried < 1.5) {
            throw new AssertionError(String.format(Locale.ROOT,
                    "the LOOK ended the run: only %.2f blocks in the 12 ticks after it (a held run keeps going)", carried));
        }
    }

    /**
     * 63-ap3-1226-step-walk (mod step-after-tp-1226): a held walk, and the server puts him flush against slabs in its way.
     * GrimAC refuses a step up in the first position packet after a teleport: silent, and over the slabs he goes.
     */
    private static void caseStepAfterTp(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        int bz = (int) Math.floor(z);
        String slabs = String.format(Locale.ROOT, "fill %d %d %d %d %d %d ", LANE_X0 + 15, FLOOR + 1, bz - 2, LANE_X0 + 16,
                FLOOR + 1, bz + 2);
        c.server().command(slabs + "minecraft:smooth_stone_slab");
        try {
            Object run = runNode(z);
            Object stop = node("STOP", LANE_X0 + 24.0, z, -90f, 0f, 2.0, 3.0);
            walkIntoRun(c, z, run, stop);
            boolean sent = false;
            double top = 0;
            for (int t = 0; t < 120; t++) {
                double[] p = onClient(ctx, mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                if (!sent && p[0] > LANE_X0 + 11.0) {
                    c.server().command(String.format(Locale.ROOT, "tp @p %.3f %d %.3f", LANE_X0 + 15 - 0.32, FLOOR + 1, p[2]));
                    sent = true;
                }
                top = Math.max(top, p[1]);
                ctx.waitTick();
            }
            double end = onClient(ctx, mc -> mc.player.getX());
            ctx.waitTicks(10);
            String res = String.format(Locale.ROOT, "teleported %s, ended %.2f along the lane, top y %.2f, GrimAC %s", sent,
                    end - LANE_X0, top - FLOOR, c.scenario().flags());
            c.note(res);
            if (!sent || end < LANE_X0 + 20 || top < FLOOR + 1.49 || !c.scenario().flags().isEmpty()) {
                throw new AssertionError(res);
            }
        } finally {
            c.server().command(slabs + "minecraft:air");
        }
    }

    /**
     * 63-ap3-path-end-* (mod ap3slide-1228): a Path route ends on its last node while he still slides. No key goes down
     * after that and the node does not run again under him; put outside and back in, it does. {@code runOn}: a RUN on the
     * same spot takes over and carries him off the node, which must not stop it either. Three routes a case.
     */
    private static void casePathEnd(Session c, double speed, boolean runOn) {
        ClientGameTestContext ctx = c.ctx();
        c.server().command("attribute @p minecraft:movement_speed base set " + speed);
        List<String> bad = new ArrayList<>();
        try {
            for (int lap = 1; lap <= 3; lap++) {
                double z = lane();
                Object from = node("PATH", LANE_X0 + 3.0, z, 0f, 0f, 1.0, 3.0);
                Object to = node("PATH", LANE_X0 + 24.0, z, 0f, 0f, 3.0, 3.0);
                set(from, "pathStart", true);
                set(to, "pathIndex", 2);
                set(to, "pathEnd", true);
                ctx.waitTicks(5);
                if (runOn) {
                    walkIntoRun(c, z, from, to, node("RUN", LANE_X0 + 24.0, z, -90f, 0f, 1.0, 3.0),
                            node("STOP", LANE_X0 + 38.0, z, -90f, 0f, 3.0, 5.0));
                } else {
                    walkIntoRun(c, z, from, to);
                }
                int end = -1;
                double endX = 0;
                double endV = 0;
                int keys = 0;
                int again = 0;
                for (int t = 0; t < 500 && (end < 0 || t < end + 60); t++) {
                    ctx.waitTick();
                    double[] now = onClient(ctx, mc -> {
                        Input k = mc.player.input.keyPresses;
                        Object active = Mod.field("ap3.Ap3Executor", "activeNode");
                        return new double[]{mc.player.getX(), mc.player.getDeltaMovement().horizontalDistance(),
                                k.forward() || k.backward() || k.left() || k.right() ? 1 : 0, active == from || active == to ? 1 : 0,
                                contains(to, mc.player.position()) ? 1 : 0};
                    });
                    if (end < 0 && now[4] == 1 && now[3] == 0) {
                        end = t;
                        endX = now[0];
                        endV = now[1];
                    } else if (end >= 0) {
                        keys += (int) now[2];
                        again += (int) now[3];
                    }
                }
                double rest = onClient(ctx, mc -> mc.player.getX());
                String res = String.format(Locale.ROOT, "route %d: ended at %.2f moving %.3f a tick, then %d key tick(s), the node ran"
                        + " again for %d tick(s), came to rest at %.2f (node at 24)", lap, endX - LANE_X0, endV, keys, again, rest - LANE_X0);
                c.note(res);
                if (end < 0 || endV < 0.01 || again > 0 || (runOn ? rest < LANE_X0 + 35 : keys > 0)) {
                    bad.add(res);
                }
                if (!runOn) {
                    c.server().command(String.format(Locale.ROOT, "tp @p %.3f %d %.3f", LANE_X0 + 16.0, FLOOR + 1, z));
                    ctx.waitTicks(6);
                    c.server().command(String.format(Locale.ROOT, "tp @p %.3f %d %.3f", LANE_X0 + 24.0, FLOOR + 1, z));
                    boolean ran = false;
                    for (int t = 0; t < 20 && !ran; t++) {
                        ctx.waitTick();
                        ran = onClient(ctx, mc -> Mod.field("ap3.Ap3Executor", "activeNode") == to);
                    }
                    if (!ran) {
                        bad.add("route " + lap + ": put outside the end node and back in, it did not run");
                    }
                }
            }
            c.check(bad.isEmpty(), String.join(" | ", bad));
        } finally {
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
        }
    }

    /**
     * 63-ap3-path-speedup, -speeddown, -speedup-slow (mod ap3-speedup-1228): his speed changes ten ticks into a two-node Path
     * route. The new plan is made for that speed and is driven: he never stands, never comes off the plan, and reaches
     * the last node. Where he stops after it is not asserted: a Path end is where the route stops steering, not a place to brake.
     * {@code beam} 2000: every re-plan uses up its 300 ms, as on a loaded PC, so it lands late
     * or unfinished.
     * Path nodes stand at yaw 0, as every placed one does ({@code clearUnusedFields}): the planner reads their box with no yaw.
     */
    private static void casePathSpeed(Session c, double before, double after, int beam, SameTick.Act act) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        Object from = node("PATH", LANE_X0 + 3.0, z, 0f, 0f, 1.0, 3.0);
        Object to = node("PATH", LANE_X0 + 40.0, z, 0f, 0f, 1.0, 3.0);
        set(from, "pathStart", true);
        set(to, "pathIndex", 2);
        set(to, "pathEnd", true);
        c.server().command("attribute @p minecraft:movement_speed base set " + before);
        Object cfg = ModUnderTest.staticCall(P + "Ap3Config", "getInstance");
        int hisBeam = (Integer) ModUnderTest.call(cfg, "getRouteBeam", new Class<?>[0], new Object[0]);
        SameTick his = null;
        try {
            ctx.waitTicks(5);
            if (act != null) {
                Ap3SameTick1105Cases.rods(c);
            }
            long mark = LogTap.mark();
            walkIntoRun(c, z, from, to);
            his = act == null ? null : Ap3SameTick1105Cases.start(c, act, p -> p instanceof ServerboundMovePlayerPacket
                    && Boolean.TRUE.equals(ModUnderTest.staticCall(EXEC, "isRunning")));
            int moving = 0;
            int changedAt = -1;
            int stood = 0;
            int arrived = -1;
            double x = onClient(ctx, mc -> mc.player.getX());
            for (int t = 0; t < 400 && arrived < 0; t++) {
                ctx.waitTick();
                double now = onClient(ctx, mc -> mc.player.getX());
                boolean there = onClient(ctx, mc -> contains(to, mc.player.position()));
                moving += now - x > 0.3 ? 1 : 0;
                stood += changedAt >= 0 && !there && now < LANE_X0 + 37 && now - x < 0.05 ? 1 : 0;
                if (changedAt < 0 && moving == 10) {
                    changedAt = t;
                    ModUnderTest.call(cfg, "setRouteBeam", new Class<?>[]{int.class}, new Object[]{beam});
                    c.server().command("attribute @p minecraft:movement_speed base set " + after);
                }
                arrived = there ? t : -1;
                x = now;
            }
            Ap3SameTick1105Cases.close(c, his);
            if (his != null) {
                c.note(his.report());
                String why = his.verdict("Path at a new speed");
                c.check(why == null, why);
            }
            ctx.waitTicks(30);
            double end = onClient(ctx, mc -> mc.player.getX());
            boolean onNode = onClient(ctx, mc -> contains(to, mc.player.position()));
            List<String> said = LogTap.since(mark).stream().filter(l -> l.contains("[AP3 route]")
                    && (l.contains("movement speed") || l.contains("off the plan") || l.contains("planned ")
                    || l.contains(" late ") || l.contains("settings: re-"))).toList();
            String res = String.format(Locale.ROOT, "changed at tick %d, on the last node %s, stood %d tick(s), ended at %.2f (node at 40, on it %s) | ",
                    changedAt, arrived < 0 ? "never" : (arrived - changedAt) + " ticks later", stood, end - LANE_X0, onNode)
                    + String.join(" | ", said);
            c.note(res);
            if (changedAt < 0 || arrived < 0 || arrived - changedAt > (after > before ? 35 : 50) || stood > 0
                    || said.stream().noneMatch(l -> l.contains("movement speed")) || said.stream().anyMatch(l -> l.contains("off the plan"))) {
                throw new AssertionError(res);
            }
        } finally {
            Ap3SameTick1105Cases.close(c, his);
            c.server().command("clear @p minecraft:blaze_rod");
            ModUnderTest.call(cfg, "setRouteBeam", new Class<?>[]{int.class}, new Object[]{hisBeam});
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
        }
    }

    /** STOP and LOOK in the same place: the STOP brakes for ticks, and the LOOK must not wait for it. */
    private static void caseLookQueued(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        Object run = runNode(z);
        Object stop = node("STOP", LANE_X0 + 10.0, z, -90f, 0f, 1.0, 3.0);
        Object look = node("LOOK", LANE_X0 + 10.0, z, -150f, -20f, 1.0, 3.0);
        startProbe(ctx);
        walkIntoRun(c, z, run, stop, look);
        ctx.waitTicks(40);
        List<Ev> evs = stopProbe(ctx);
        Ev entry = firstInside(ctx, evs, look);
        if (entry == null) {
            throw new AssertionError("never entered the STOP + LOOK box");
        }
        dump(c, evs, entry.tick() - 1, entry.tick() + 6);
        String why = lookVerdict(evs, entry, -150f, -20f);
        if (why != null) {
            throw new AssertionError(why);
        }
    }

    /** Null when the view is on (yaw, pitch) at the entry tick's END and still is 3 ticks later; else what is wrong. */
    private static String lookVerdict(List<Ev> evs, Ev entry, float yaw, float pitch) {
        int firstOn = -1;
        for (Ev e : evs) {
            if (e.kind().equals("E") && e.tick() >= entry.tick() && angleEq(e.viewY(), yaw, 0.01f)
                    && Math.abs(e.viewX() - pitch) <= 0.01f) {
                firstOn = e.tick();
                break;
            }
        }
        if (firstOn < 0) {
            return String.format(Locale.ROOT, "the view never reached the LOOK's angle (%.2f, %.2f); at entry it was "
                    + "(%.2f, %.2f)", yaw, pitch, entry.viewY(), entry.viewX());
        }
        if (firstOn != entry.tick()) {
            return "the view reached the LOOK's angle " + (firstOn - entry.tick()) + " tick(s) after he entered the box";
        }
        Ev after = endAt(evs, entry.tick() + 3);
        if (after != null && !(angleEq(after.viewY(), yaw, 0.01f) && Math.abs(after.viewX() - pitch) <= 0.01f)) {
            return String.format(Locale.ROOT, "the view was on the LOOK at entry but 3 ticks later it is (%.2f, %.2f) -"
                    + " something pulled it back", after.viewY(), after.viewX());
        }
        return null;
    }

    // ------------------------------------------------------------------------------------------------- USE

    /**
     * RUN, then a USE across the lane. {@code swap}: the node records the test wand in hotbar slot 4 while slot 1 is
     * held. {@code onBlock}: the node looks down at the floor ahead (use_item_on) instead of at the sky (use_item).
     */
    private static void caseUse(Session c, String name, boolean swap, boolean onBlock) {
        ClientGameTestContext ctx = c.ctx();
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(3);
        double z = lane();
        Object run = runNode(z);
        float yaw = onBlock ? -80f : 20f;
        float pitch = onBlock ? 55f : -35f;
        Object use = node("USE", LANE_X0 + 10.0, z, yaw, pitch, 1.0, 3.0);
        if (swap) {
            set(use, "useItemId", WAND);
        }
        Object stop = node("STOP", LANE_X0 + 22.0, z, -90f, 0f, 2.0, 3.0);
        startProbe(ctx);
        walkIntoRun(c, z, run, use, stop);
        ctx.waitTicks(70);
        List<Ev> evs = stopProbe(ctx);
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        Ev entry = firstInside(ctx, evs, use);
        if (entry == null) {
            throw new AssertionError("never entered the USE box");
        }
        dump(c, evs, entry.tick() - 1, entry.tick() + 4);
        String kind = onBlock ? "useon" : "use";
        List<Ev> uses = new ArrayList<>();
        for (Ev e : evs) {
            if (e.kind().equals(kind)) {
                uses.add(e);
            }
        }
        if (uses.size() != 1) {
            throw new AssertionError("expected exactly one " + kind + " packet, saw " + uses.size());
        }
        Ev u = uses.get(0);
        int ui = indexOf(evs, u);
        // The movement packet that put him in the box: the first one whose position is inside it.
        int entryMove = -1;
        for (int i = 0; i < evs.size(); i++) {
            Ev e = evs.get(i);
            if (e.kind().equals("move") && !Double.isNaN(e.x())) {
                final Ev ee = e;
                boolean in = onClient(ctx, mc -> contains(use, new Vec3(ee.x(), ee.y(), ee.z())));
                if (in) {
                    entryMove = i;
                    break;
                }
            }
        }
        if (entryMove < 0) {
            throw new AssertionError("no movement packet ever reported him inside the USE box");
        }
        int movesBetween = 0;
        for (int i = entryMove + 1; i < ui; i++) {
            if (evs.get(i).kind().equals("move")) {
                movesBetween++;
            }
        }
        if (ui < entryMove) {
            throw new AssertionError("the use went out BEFORE the movement packet that put him in the box");
        }
        // The rotation the next movement packet reports must be the use's own (GrimAC BadPacketsJ), and for a plain
        // use it must be the node's angle (the server snaps to the packet's rotation before using).
        Ev nextMove = null;
        for (int i = ui + 1; i < evs.size(); i++) {
            if (evs.get(i).kind().equals("move")) {
                nextMove = evs.get(i);
                break;
            }
        }
        List<String> problems = new ArrayList<>();
        c.note("movement packets between the one that entered the box and the use: " + movesBetween);
        // s4-ap3-use-look-1201: the server (Hypixel's, and the sim's) fires a use along the look it last HEARD in a movement
        // packet - a use_item_on carries none - so the node's look goes out in the movement packet right before the use.
        // The run's own look is not the node's here, so that costs exactly one movement packet after the entry one.
        if (movesBetween > 1) {
            problems.add(movesBetween + " movement packets went out between entering the box and the use (at most 1: the one"
                    + " that reports the node's look)");
        }
        Ev heard = null;
        for (int i = ui - 1; i >= 0 && heard == null; i--) {
            if (evs.get(i).kind().equals("move") && !Float.isNaN(evs.get(i).yRot())) {
                heard = evs.get(i);
            }
        }
        // A block click may aim anywhere on the node's block (chooseAim), so there the heard look must be the aim the use
        // tick reports: the movement packet after the use carries no new look, or the same one.
        float wantYaw = yaw, wantPitch = pitch;
        if (onBlock) {
            Ev aim = nextMove != null && !Float.isNaN(nextMove.yRot()) ? nextMove : heard;
            if (aim != null) {
                wantYaw = aim.yRot();
                wantPitch = aim.xRot();
            }
        }
        if (heard == null || !angleEq(heard.yRot(), wantYaw, YAW_NUDGE) || Math.abs(heard.xRot() - wantPitch) > 0.01f) {
            problems.add(heard == null ? "no movement packet with a look before the use"
                    : String.format(Locale.ROOT, "the last look the server heard before the use was (%.2f, %.2f), not the"
                    + " use's (%.2f, %.2f): the server fires the use along it", heard.yRot(), heard.xRot(), wantYaw, wantPitch));
        }
        if (!onBlock) {
            if (!angleEq(u.yRot(), yaw, YAW_NUDGE) || Math.abs(u.xRot() - pitch) > 0.01f) {
                problems.add(String.format(Locale.ROOT, "the use packet's rotation is (%.2f, %.2f), not the node's (%.2f, %.2f)",
                        u.yRot(), u.xRot(), yaw, pitch));
            }
            if (nextMove != null && !Float.isNaN(nextMove.yRot())
                    && (nextMove.yRot() != u.yRot() || nextMove.xRot() != u.xRot())) {
                problems.add(String.format(Locale.ROOT, "the next movement packet reports (%.2f, %.2f), the use said (%.2f, %.2f)"
                        + " - BadPacketsJ", nextMove.yRot(), nextMove.xRot(), u.yRot(), u.xRot()));
            }
        }
        if (swap) {
            int carries = 0;
            Ev lastCarry = null;
            for (int i = 0; i < ui; i++) {
                if (evs.get(i).kind().equals("carry")) {
                    carries++;
                    lastCarry = evs.get(i);
                }
            }
            if (lastCarry == null || lastCarry.slot() != 3) {
                problems.add("no hotbar change to slot 4 before the use");
            } else {
                int li = indexOf(evs, lastCarry);
                for (int i = li + 1; i < ui; i++) {
                    if (evs.get(i).kind().equals("move")) {
                        problems.add("a movement packet went out between the hotbar change and the use");
                        break;
                    }
                }
            }
            int after = 0;
            for (int i = ui + 1; i < evs.size(); i++) {
                if (evs.get(i).kind().equals("carry") && evs.get(i).slot() == 3) {
                    after++;
                }
            }
            if (carries > 1 || after > 0) {
                problems.add("the hotbar change to slot 4 was sent " + (carries + after) + " times (BadPacketsA)");
            }
        }
        Ev later = endAt(evs, entry.tick() + 12);
        double carried = later == null ? 0 : later.x() - entry.x();
        c.note(String.format(Locale.ROOT, "traveled %.2f blocks in the 12 ticks after the USE", carried));
        if (carried < 1.5) {
            problems.add(String.format(Locale.ROOT, "the USE ended the run (%.2f blocks in 12 ticks)", carried));
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
    }

    // ------------------------------------------------------------------------------------------------- BLOCK / BOOM

    /**
     * RUN, then a BLOCK (a slab placed on the floor beside the lane, swapped to from slot 6 and back to slot 1) or a
     * BOOM (a Superboom tap on the floor ahead, swapped to slot 7). On the wire: one hotbar change right before the
     * place / dig with no movement packet between, the place / dig the next thing after the movement packet that
     * entered the box, a Block's swap back sent once, and the run still going. GrimAC judges the rest (Post,
     * BadPacketsA, RotationPlace) because the case is a plain test.
     */
    /** Ap3Executor.heldFlushes() (mod ap3-blockuse-1027), or -1 on a jar without it. */
    private static int heldFlushes(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> {
            try {
                return ((Number) ModUnderTest.staticCall("com.killer560.hub.ap3.Ap3Executor", "heldFlushes")).intValue();
            } catch (Throwable t) {
                return -1;
            }
        });
    }

    /**
     * ap3grp2-1110: one AP3 place judged post-flying under load (server 15+ ms between the place and the movement packet
     * written 0.3 ms after it) set GrimAC's RotationPlace buffer, and every BLOCK/BOOM case after it then failed
     * pre-flying while the cancelled places emptied the slab and Superboom stacks (h1: nine failures from one hiccup).
     * The case still fails; the drain only keeps the cases after it judged on their own.
     */
    private static void caseInteract(Session c, String type) {
        try {
            caseInteract0(c, type);
        } finally {
            if (c.scenario().flags().stream().anyMatch(f -> f.contains("RotationPlace"))) {
                drainRotationPlace(c.ctx(), c, lane());
            }
        }
    }

    private static void caseInteract0(Session c, String type) {
        ClientGameTestContext ctx = c.ctx();
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(3);
        double z = lane();
        boolean block = type.equals("BLOCK");
        int itemSlot = block ? 5 : 6;
        Object run = runNode(z);
        Object n = node(type, LANE_X0 + 10.0, z, block ? 0f : -90f, 60f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 22.0, z, -90f, 0f, 2.0, 3.0);
        int heldBefore = heldFlushes(ctx);
        startProbe(ctx);
        walkIntoRun(c, z, run, n, stop);
        ctx.waitTicks(60); // the box is ~10 blocks in: entered around trace tick 50, then 12 more to measure
        List<Ev> evs = stopProbe(ctx);
        int heldAfter = heldFlushes(ctx);
        // mod ap3-blockuse-1027: the act's packets are written unflushed and go out in one write with the movement
        // packet behind them, so the server reads them together (server log: "[testkit-probe] place read -> next move").
        c.note(heldBefore < 0 ? "this jar does not hold the act's flush (before ap3-blockuse-1027)"
                : "packets written unflushed ahead of the movement packet: " + (heldAfter - heldBefore));
        Ev entry = firstInside(ctx, evs, n);
        if (entry == null) {
            throw new AssertionError("never entered the " + type + " box");
        }
        dump(c, evs, entry.tick() - 1, entry.tick() + 4);
        int act = -1;
        int acts = 0;
        for (int i = 0; i < evs.size(); i++) {
            Ev e = evs.get(i);
            boolean hit = block ? e.kind().equals("useon")
                    : e.kind().equals("action") && e.extra().equals("START_DESTROY_BLOCK");
            if (hit) {
                acts++;
                if (act < 0) {
                    act = i;
                }
            }
        }
        if (acts != 1) {
            throw new AssertionError("expected exactly one " + (block ? "block place" : "Superboom dig") + ", saw " + acts);
        }
        int entryMove = -1;
        for (int i = 0; i < evs.size() && entryMove < 0; i++) {
            Ev e = evs.get(i);
            if (e.kind().equals("move") && !Double.isNaN(e.x())) {
                boolean in = onClient(ctx, mc -> contains(n, new Vec3(e.x(), e.y(), e.z())));
                if (in) {
                    entryMove = i;
                }
            }
        }
        // GrimAC (2.3.74 CheckManagerListener.handleQueuedPlaces) takes a place's rotation from the NEXT movement packet
        // only when that packet arrives within 15 ms of the place; later, it judges the place by the rotation before it
        // (RotationPlace "post-flying"). So the gap between the place / dig and the movement packet after it matters.
        for (int i = act + 1; i < evs.size(); i++) {
            if (evs.get(i).kind().equals("move")) {
                c.note(String.format(Locale.ROOT, "the %s went out %.2f ms before the movement packet after it (GrimAC "
                        + "reads that packet's rotation for it only within 15 ms)", type, msBetween(evs.get(act), evs.get(i))));
                break;
            }
        }
        List<String> problems = new ArrayList<>();
        if (entryMove < 0 || act < entryMove) {
            problems.add("the " + type + " went out before any movement packet put him in its box");
        } else {
            int between = 0;
            for (int i = entryMove + 1; i < act; i++) {
                if (evs.get(i).kind().equals("move")) {
                    between++;
                }
            }
            c.note("movement packets between the one that entered the box and the " + type + ": " + between);
            if (between != 0) {
                problems.add(between + " movement packet(s) between entering the box and the " + type);
            }
        }
        int to = 0, back = 0, lastTo = -1;
        for (int i = 0; i < evs.size(); i++) {
            Ev e = evs.get(i);
            if (e.kind().equals("carry")) {
                if (e.slot() == itemSlot) {
                    to++;
                    lastTo = i;
                } else if (e.slot() == 0 && i > act) {
                    back++;
                }
            }
        }
        c.note("hotbar changes: to slot " + (itemSlot + 1) + " x" + to + ", back to slot 1 x" + back);
        if (to != 1) {
            problems.add("the change to slot " + (itemSlot + 1) + " was sent " + to + " times");
        } else {
            if (lastTo > act) {
                problems.add("the hotbar change went out after the " + type);
            }
            for (int i = lastTo + 1; i < act; i++) {
                if (evs.get(i).kind().equals("move")) {
                    problems.add("a movement packet went out between the hotbar change and the " + type);
                    break;
                }
            }
        }
        if (block && back != 1) {
            problems.add("the swap back to slot 1 was sent " + back + " times");
        }
        Ev later = endAt(evs, entry.tick() + 12);
        double carried = later == null ? 0 : later.x() - entry.x();
        c.note(String.format(Locale.ROOT, "traveled %.2f blocks in the 12 ticks after the %s", carried, type));
        if (carried < 1.5) {
            problems.add(String.format(Locale.ROOT, "the %s ended the run (%.2f blocks in 12 ticks)", type, carried));
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(String.join("; ", problems));
        }
    }

    // ------------------------------------------------------------------------------------------------- held walk

    /** Which node types may end a held walk (killer560: a walk/run replaces it, a stop or an align ends it). */
    private static boolean endsHold(String type) {
        return switch (type) {
            // TERM_AURA since mod ap3-stop-1101 (killer560: "a termaura node will make you stop as well just like a stop node")
            case "STOP", "TERM_AURA", "ALIGN", "AXIS_ALIGN", "FAST_ALIGN", "WALK", "RUN", "LEAP", "PATH" -> true;
            default -> false;
        };
    }

    private static void caseHold(Session c, String name, String type) {
        ClientGameTestContext ctx = c.ctx();
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(2);
        double z = lane();
        Object run = runNode(z);
        float yaw = switch (type) {
            case "WALK" -> 0f;           // turns him south (+z): a replaced hold
            case "BLOCK" -> 0f;          // places to the side of the lane, not in front of him
            case "BOOM" -> -90f;
            default -> -90f;
        };
        float pitch = switch (type) {
            case "BLOCK", "BOOM" -> 60f;
            case "USE" -> -40f;
            default -> 0f;
        };
        Object n = node(type, LANE_X0 + 10.0, z, yaw, pitch, 1.0, 3.0);
        if (type.equals("AXIS_ALIGN")) {
            set(n, "wallDir", net.minecraft.core.Direction.NORTH);
        }
        startProbe(ctx);
        walkIntoRun(c, z, run, n);
        ctx.waitTicks(45);
        List<Ev> evs = stopProbe(ctx);
        Ev entry = firstInside(ctx, evs, n);
        if (entry == null) {
            throw new AssertionError("never entered the " + type + " box");
        }
        Ev later = endAt(evs, entry.tick() + 15);
        if (later == null) {
            throw new AssertionError("the trace ended before 15 ticks after the " + type + " node");
        }
        double dx = later.x() - entry.x();
        double dz = later.z() - entry.z();
        boolean kept = dx > 2.0;
        c.note(String.format(Locale.ROOT, "%s: in the 15 ticks after entering it he moved %.2f along the run (+x) and "
                + "%.2f across it (+z) -> %s", type, dx, dz, type.equals("WALK") ? (dz > 2.0 ? "walk replaced the run"
                : "no new walk") : kept ? "run KEPT" : "run ENDED"));
        boolean expectKeep = !endsHold(type);
        if (type.equals("WALK")) {
            if (dz < 2.0 || Math.abs(dx) > 1.0) {
                throw new AssertionError(String.format(Locale.ROOT, "hitting a WALK during a RUN should start that walk: "
                        + "moved %.2f along the run and %.2f along the walk", dx, dz));
            }
            return;
        }
        if (expectKeep != kept) {
            throw new AssertionError(String.format(Locale.ROOT, "%s %s the held run (%.2f blocks in 15 ticks)", type,
                    kept ? "kept" : "ended", dx));
        }
    }

    /**
     * 1101-ap3-ecancel (mod doc-etable-1101, killer560 2026-11-01: the Emergency Cancel Key "should stop EVERYTHING
     * automatic"): a RUN node is carrying him; K (the key) stops AP3 by name within two ticks, he slows to a stop
     * instead of running on, and the hold is on until K again releases it.
     */
    private static void caseEmergencyCancel(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String ms = "com.killer560.hub.macrostop.MacroStop";
        String msc = "com.killer560.hub.macrostop.MacroStopConfig";
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(2);
        onClient(ctx, mc -> {
            ModUnderTest.set(ModUnderTest.config(msc), "setEmergencyCancelKeyCode", 75); // K
            return null;
        });
        try {
            double z = lane();
            Object run = runNode(z);
            walkIntoRun(c, z, run);
            ctx.waitTicks(6);
            double xRun0 = onClient(ctx, mc -> mc.player.getX());
            ctx.waitTicks(4);
            double xAtKey = onClient(ctx, mc -> mc.player.getX());
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(75));
            ctx.waitTicks(2);
            boolean running = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            String reason = onClient(ctx, mc -> String.valueOf(ModUnderTest.staticCall(EXEC, "stopReason")));
            boolean held = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(ms, "emergencyHeld"));
            ctx.waitTicks(20);
            double xLater = onClient(ctx, mc -> mc.player.getX());
            boolean runningLater = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(75));
            ctx.waitTicks(2);
            boolean heldAfter = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(ms, "emergencyHeld"));
            c.note(String.format(Locale.ROOT, "running %.2f blocks in the 4 ticks before K; after K: running %s, reason "
                    + "\"%s\", hold %s; %.2f blocks in the next 20 ticks, running %s; K again: hold %s",
                    xAtKey - xRun0, running, reason, held, xLater - xAtKey, runningLater, heldAfter));
            if (xAtKey - xRun0 < 0.5) {
                throw new AssertionError("the run was not carrying him before K (" + (xAtKey - xRun0) + " blocks)");
            }
            if (running || runningLater || !reason.contains("Emergency Cancel Key")) {
                throw new AssertionError("K did not stop AP3: running " + running + "/" + runningLater + ", \"" + reason + "\"");
            }
            if (xLater - xAtKey > 1.5) {
                throw new AssertionError("he kept running after K: " + (xLater - xAtKey) + " blocks in 20 ticks");
            }
            if (!held || heldAfter) {
                throw new AssertionError("the hold: on after K " + held + ", off after K again " + !heldAfter);
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(ms, "release", new Class<?>[]{String.class}, new Object[]{"testkit"});
                ModUnderTest.set(ModUnderTest.config(msc), "setEmergencyCancelKeyCode", -1);
                return null;
            });
        }
    }

    /** A BOOM keeps the run now; a STOP hit while the boom is still waiting for its confirmation must stop him then. */
    private static void caseBoomThenStop(Session c) {
        ClientGameTestContext ctx = c.ctx();
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(2);
        double z = lane();
        Object run = runNode(z);
        Object boom = node("BOOM", LANE_X0 + 10.0, z, -90f, 60f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 14.0, z, -90f, 0f, 1.0, 3.0);
        startProbe(ctx);
        walkIntoRun(c, z, run, boom, stop);
        ctx.waitTicks(80); // ~12 blocks to the STOP at sprint speed is ~45 ticks
        List<Ev> evs = stopProbe(ctx);
        Ev atStop = firstInside(ctx, evs, stop);
        if (atStop == null) {
            Ev atBoom = firstInside(ctx, evs, boom);
            throw new AssertionError("never reached the STOP 4 blocks past the BOOM"
                    + (atBoom == null ? " (nor the BOOM)" : " - the BOOM ended the run"));
        }
        Ev later = endAt(evs, atStop.tick() + 12);
        double slid = later == null ? 99 : later.x() - atStop.x();
        c.note(String.format(Locale.ROOT, "after the STOP he moved %.2f blocks in 12 ticks", slid));
        if (slid > 1.0) {
            throw new AssertionError(String.format(Locale.ROOT, "the STOP waited behind the BOOM: he ran on %.2f blocks", slid));
        }
    }

    // ------------------------------------------------------------------------------------------------- 1018 (item 11)

    /**
     * killer560 (2026-10-18): "For ap3 add a ss trailer that will only trigger that node after ss finishes". A RUN
     * carries him into a big LOOK box marked {@code ss} and a STOP inside it stands him there. Until Simon Says is done
     * (Hypixel's "completed a device!" line in section 1) the LOOK must not turn his view; the tick after the line it
     * must. The line is a real server chat line; Goldor's opening line first starts a fresh P3 run.
     */
    private static void caseSsWait(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        Object run = runNode(z);
        // East-facing so the box lies along the lane: x 6..14, 3 wide. Its aim is pitch 25 (his is 0).
        Object look = node("LOOK", LANE_X0 + 10.0, z, -90f, 25f, 8.0, 3.0);
        set(look, "ssGate", true);
        Object stop = node("STOP", LANE_X0 + 9.0, z, -90f, 0f, 1.0, 3.0);
        onClient(ctx, mc -> {
            ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "setRoomSim", new Class<?>[]{boolean.class},
                    new Object[]{true}); // isF7OrM7, which the P3 tracker asks before it reads a device line
            return null;
        });
        try {
            c.server().command("tellraw @a \"[BOSS] Goldor: Who dares trespass into my domain?\"");
            ctx.waitTicks(5);
            boolean before = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.leveraura.P3SectionTracker", "ssCompleted"));
            if (before) {
                throw new AssertionError("Simon Says already reads done after Goldor's line - nothing below would be tested");
            }
            walkIntoRun(c, z, run, look, stop);
            ctx.waitTicks(40);
            float[] held = onClient(ctx, mc -> new float[]{mc.player.getViewXRot(1f), (float) mc.player.getX(),
                    ((Number) ModUnderTest.staticCall(EXEC, "ssWaitingCount")).floatValue()});
            boolean inBox = onClient(ctx, mc -> contains(look, mc.player.position()));
            c.note(String.format(Locale.ROOT, "before Simon Says: x %.2f, in the LOOK box %s, view pitch %.2f, nodes waiting for SS %.0f",
                    held[1], inBox, held[0], held[2]));
            if (!inBox) {
                throw new AssertionError(String.format(Locale.ROOT, "the STOP did not stand him in the ss LOOK's box (x %.2f)", held[1]));
            }
            if (Math.abs(held[0] - 25f) < 1f) {
                throw new AssertionError("the ss LOOK turned his view before Simon Says was done");
            }
            if (held[2] < 1f) {
                throw new AssertionError("the ss LOOK is not waiting for Simon Says (ssWaitingCount 0) - it was never entered or dropped");
            }
            c.server().command("tellraw @a \"Tester completed a device! (1/7)\"");
            boolean turned = false;
            float pitch = 0f;
            for (int i = 0; i < 20 && !turned; i++) {
                ctx.waitTick();
                pitch = onClient(ctx, mc -> mc.player.getViewXRot(1f));
                turned = Math.abs(pitch - 25f) < 0.5f;
            }
            boolean done = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.leveraura.P3SectionTracker", "ssCompleted"));
            c.note(String.format(Locale.ROOT, "after the device line: Simon Says done %s, view pitch %.2f", done, pitch));
            if (!done) {
                throw new AssertionError("the device line did not mark Simon Says done");
            }
            if (!turned) {
                throw new AssertionError(String.format(Locale.ROOT, "Simon Says is done but the ss LOOK never fired (pitch %.2f)", pitch));
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test lane"});
                ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "setRoomSim", new Class<?>[]{boolean.class},
                        new Object[]{false});
                return null;
            });
        }
    }

    /**
     * killer560 (2026-10-18): "lets say I am in two run nodes at the same time. They are each slightly offset from
     * eachother. WHichever one i am more in the center of is the one that should toggle on that tick." RUN A (x 1..9,
     * east) carries him into RUN B (x 6..14, heading east-south-east). He is inside B from x 6, but more central in A until x 7.5: B
     * must take over at x 7.5 or later, not on its entry edge at x 6. Measured by the tick the held walk turns to B's
     * heading, sampled every tick from before he reaches B.
     */
    private static void caseRunCentre(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        Object a = node("RUN", LANE_X0 + 5.0, z, -90f, 0f, 8.0, 2.0);
        // Yaw -60: a heading of its own, and the box still lies along x (a box turns with its yaw snapped to 90).
        Object b = node("RUN", LANE_X0 + 10.0, z, -60f, 0f, 8.0, 2.0);
        Vec3 bDir = onClient(ctx, mc -> (Vec3) ModUnderTest.call(b, "dir", new Class<?>[]{}, new Object[]{}));
        try {
            walkIntoRun(c, z, a, b);
            double switchX = Double.NaN;
            double entryX = Double.NaN;
            int deferredSeen = 0;
            double firstX = Double.NaN;
            for (int i = 0; i < 40 && Double.isNaN(switchX); i++) {
                Object[] r = onClient(ctx, mc -> new Object[]{mc.player.getX(), contains(b, mc.player.position()),
                        staticField(EXEC, "holdDir"), deferredCount()});
                double x = (Double) r[0];
                if (Double.isNaN(firstX)) {
                    firstX = x;
                }
                if ((Boolean) r[1] && Double.isNaN(entryX)) {
                    entryX = x;
                }
                deferredSeen += ((Number) r[3]).intValue() > 0 ? 1 : 0;
                Vec3 hold = (Vec3) r[2];
                if (hold != null && hold.distanceTo(bDir) < 1e-3) {
                    switchX = x;
                }
                ctx.waitTick();
            }
            c.note(String.format(Locale.ROOT, "first sample at x %.2f, entered B at x %.2f, B took over at x %.2f (tie at 7.50), %d tick(s) with B deferred",
                    firstX, entryX, switchX, deferredSeen));
            if (Double.isNaN(entryX)) {
                throw new AssertionError("A never carried him into B's box - nothing was tested");
            }
            if (firstX >= 6.0) {
                throw new AssertionError(String.format(Locale.ROOT, "sampling began at x %.2f, already inside B - the entry"
                        + " edge was not watched", firstX));
            }
            if (Double.isNaN(switchX)) {
                throw new AssertionError("B never took over the held run");
            }
            if (switchX < 7.5 - 0.02) {
                throw new AssertionError(String.format(Locale.ROOT, "B took over at x %.2f, while he was still more central in A"
                        + " (it should go at x 7.5 or later)", switchX));
            }
            if (deferredSeen == 0) {
                throw new AssertionError("B was never held back while he was more central in A");
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test lane"});
                return null;
            });
        }
    }

    /** Ap3Executor.moverDeferredCount(), or -1 on a jar without it - so such a jar is judged by where B took over (the
     *  behavior), not by a missing hook. */
    private static int deferredCount() {
        try {
            return ((Number) ModUnderTest.staticCall(EXEC, "moverDeferredCount")).intValue();
        } catch (AssertionError e) {
            return -1;
        }
    }

    /** A private static field of a mod class, read by reflection. */
    static Object staticField(String className, String name) {
        try {
            Field f = Class.forName(className).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(className + "." + name, e);
        }
    }

    // ------------------------------------------------------------------------------------------------- stopwatch HUD

    private static long msSinceHud(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> (Long) ModUnderTest.staticCall("com.killer560.hub.hud.HudSeen", "msSince",
                new Class<?>[]{String.class, long.class}, new Object[]{"ap3_stopwatch", System.currentTimeMillis()}));
    }

    /**
     * 63-ap3-stopwatch-lock (killer560, 2026-10-22): a stopwatch node that fired in the last second does not fire again.
     * The same stopwatch node is hit twice within a second: the first hit starts the timer, and the second must be
     * locked out (without the lock it would stop it straight away). The run then ends at a STOP, which leaves the timer
     * running; so the timer must still be running and never have stopped.
     */
    private static void caseStopwatchLock(Session c) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> {
            ModUnderTest.set(ModUnderTest.config(CONFIG), "setStopwatchHud", false);
            resetStopwatch();
            return null;
        });
        double z = lane();
        Object run = runNode(z);
        Object first = node("STOPWATCH", LANE_X0 + 8.0, z, -90f, 0f, 1.0, 3.0);
        // The same node hit again (an align walks him off it and back on): the lock is per node, so it is the same object.
        Object second = first;
        Object stop = node("STOP", LANE_X0 + 20.0, z, -90f, 0f, 2.0, 3.0);
        walkIntoRun(c, z, run, first, second, stop);
        c.waitUntil("the stopwatch started", mc -> (Long) ModUnderTest.staticCall(EXEC, "stopwatchRunningMs") >= 0, 60);
        ctx.waitTicks(10);
        long running = (Long) ModUnderTest.staticCall(EXEC, "stopwatchRunningMs");
        long stopped = (Long) ModUnderTest.staticCall(EXEC, "lastStopwatchMs");
        c.note("stopwatch lock: running " + running + " ms, last stopped " + stopped + " ms");
        if (running < 0 || stopped >= 0) {
            throw new AssertionError("the second stopwatch node fired within a second of the first (running " + running
                    + ", stopped " + stopped + ") - the lock is missing");
        }
    }

    /**
     * 1110-ap3-stopwatch-align / -touch (mod ap3sw-1110, killer560: "stopwatches shouldnt fire while align is working ...
     * if i am running onto one as the end stopwatch it should fire the tick it hits it"). A start stopwatch, then an end
     * stopwatch. withAlign: an ALIGN shares the end stopwatch's block, so the stop must come in the tick the align is
     * no longer working (never while it is), and the align must have worked first. Otherwise the stop comes in the very
     * tick his position first lies in the end stopwatch's box. Polled once per client tick.
     */
    private static void caseStopwatchEnd(Session c, boolean withAlign) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> {
            ModUnderTest.set(ModUnderTest.config(CONFIG), "setStopwatchHud", false);
            resetStopwatch();
            return null;
        });
        double z = lane();
        Object run = runNode(z);
        Object start = node("STOPWATCH", LANE_X0 + 6.0, z, -90f, 0f, 1.0, 3.0);
        Object end = node("STOPWATCH", LANE_X0 + 13.0, z, -90f, 0f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 22.0, z, -90f, 0f, 2.0, 3.0);
        Object[] rest = withAlign
                ? new Object[]{start, node("ALIGN", LANE_X0 + 13.0, z, -90f, 0f, 1.0, 3.0), end, stop}
                : new Object[]{start, end, stop};
        walkIntoRun(c, z, run, rest);
        boolean aligned = false;
        boolean inEnd = false;
        for (int i = 0; i < 120; i++) {
            ctx.waitTick();
            boolean[] st = onClient(ctx, mc -> new boolean[]{
                    (Boolean) ModUnderTest.staticCall(EXEC, "isInputOverridden"),
                    (Long) ModUnderTest.staticCall(EXEC, "lastStopwatchMs") >= 0,
                    contains(end, mc.player.position())});
            boolean overridden = st[0];
            boolean stopped = st[1];
            inEnd |= st[2];
            aligned |= overridden;
            if (!inEnd && stopped) {
                throw new AssertionError("the end stopwatch fired before he was in its box");
            }
            if (withAlign && overridden && stopped) {
                throw new AssertionError("the end stopwatch fired while the align on its block was still working");
            }
            if (!withAlign && inEnd && !stopped) {
                throw new AssertionError("he is in the end stopwatch's box and it has not fired in that tick");
            }
            if (stopped) {
                if (withAlign && !aligned) {
                    throw new AssertionError("the align never worked, so the test proves nothing");
                }
                c.note("end stopwatch fired, align worked first: " + aligned + ", in its box: " + inEnd + ", after " + (i + 1) + " ticks");
                return;
            }
        }
        throw new AssertionError("the end stopwatch never fired");
    }

    private static void caseStopwatchHud(Session c) {
        ClientGameTestContext ctx = c.ctx();
        onClient(ctx, mc -> {
            ModUnderTest.set(ModUnderTest.config(CONFIG), "setStopwatchHud", true);
            resetStopwatch(); // an earlier case (63-ap3-hold-stopwatch) leaves one running
            return null;
        });
        double z = lane();
        Object run = runNode(z);
        Object start = node("STOPWATCH", LANE_X0 + 8.0, z, -90f, 0f, 1.0, 3.0);
        Object end = node("STOPWATCH", LANE_X0 + 14.0, z, -90f, 0f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 20.0, z, -90f, 0f, 2.0, 3.0);
        try {
            walkIntoRun(c, z, run, start, end, stop);
            c.waitUntil("the stopwatch started", mc -> (Long) ModUnderTest.staticCall(EXEC, "stopwatchRunningMs") >= 0, 60);
            ctx.waitTicks(3);
            long running = msSinceHud(ctx);
            c.waitUntil("the stopwatch stopped", mc -> (Long) ModUnderTest.staticCall(EXEC, "lastStopwatchMs") >= 0, 80);
            ctx.waitTicks(20);
            long justStopped = msSinceHud(ctx);
            ctx.waitTicks(150); // ~8.5 s after the stop
            long at8 = msSinceHud(ctx);
            ctx.waitTicks(60);  // ~11.5 s
            long at11 = msSinceHud(ctx);
            c.note("HUD last drawn: running " + running + " ms ago, 1 s after stop " + justStopped + " ms ago, ~8.5 s "
                    + at8 + " ms ago, ~11.5 s " + at11 + " ms ago");
            if (running > 500 || justStopped > 500) {
                throw new AssertionError("the HUD did not show while the stopwatch ran / right after it stopped - the "
                        + "test proves nothing (running " + running + ", stopped " + justStopped + ")");
            }
            if (at8 > 500) {
                throw new AssertionError("the HUD hid before 10 s (" + at8 + " ms since drawn at ~8.5 s)");
            }
            if (at11 < 1000) {
                throw new AssertionError("the HUD is still showing ~11.5 s after the stopwatch stopped");
            }
            // The HUD editor still previews it.
            onClient(ctx, mc -> {
                try {
                    Screen editor = (Screen) Class.forName("com.killer560.hub.hud.HudEditorScreen")
                            .getConstructor(Screen.class).newInstance((Object) null);
                    McCompat.setScreen(mc, editor);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            ctx.waitTicks(5);
            // HudSeen does not stamp while the editor is open (markDrawn returns early there), so the preview is read
            // off the screen: the stopped time is drawn in GOOD green (0x55FF55), which nothing else here uses.
            String editorState = onClient(ctx, mc -> {
                Screen sc = McCompat.screen(mc);
                List<String> ids = new ArrayList<>();
                try {
                    Field f = sc.getClass().getDeclaredField("shown");
                    f.setAccessible(true);
                    for (Object el : (java.util.Collection<?>) f.get(sc)) {
                        java.lang.reflect.Method idm = el.getClass().getMethod("id"); // inherited from BasicHud now, not declared on the element
                        idm.setAccessible(true);
                        ids.add(String.valueOf(idm.invoke(el)));
                    }
                } catch (ReflectiveOperationException | RuntimeException e) {
                    ids.add(e.toString());
                }
                return (sc == null ? "no screen" : sc.getClass().getSimpleName()) + " " + ids;
            });
            java.nio.file.Path shot = ctx.takeScreenshot(Report.fileName(c.name() + "-editor"));
            Report.screenshot(c.name(), shot);
            int green = 0;
            try {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(shot.toFile());
                for (int y = 0; y < img.getHeight(); y++) {
                    for (int x = 0; x < img.getWidth(); x++) {
                        int rgb = img.getRGB(x, y);
                        int r = (rgb >> 16) & 0xFF, g = (rgb >> 8) & 0xFF, b = rgb & 0xFF;
                        if (g > 230 && r < 110 && b < 110) {
                            green++;
                        }
                    }
                }
            } catch (java.io.IOException e) {
                throw new AssertionError("could not read the editor screenshot", e);
            }
            onClient(ctx, mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            c.note("HUD editor ~12 s after the stop: " + editorState + ", " + green + " green preview pixel(s)");
            if (!editorState.contains("ap3_stopwatch") || green < 10) {
                throw new AssertionError("the HUD editor no longer previews the stopwatch");
            }
            // And a new start shows it again.
            double z2 = lane();
            walkIntoRun(c, z2, runNode(z2), node("STOPWATCH", LANE_X0 + 8.0, z2, -90f, 0f, 1.0, 3.0),
                    node("STOP", LANE_X0 + 14.0, z2, -90f, 0f, 2.0, 3.0));
            c.waitUntil("the stopwatch started again",
                    mc -> (Long) ModUnderTest.staticCall(EXEC, "stopwatchRunningMs") >= 0, 60);
            ctx.waitTicks(3);
            long again = msSinceHud(ctx);
            c.note("restarted: drawn " + again + " ms ago");
            if (again > 500) {
                throw new AssertionError("the HUD did not come back when the stopwatch started again");
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setStopwatchHud", false);
                return null;
            });
        }
    }

    // ------------------------------------------------------------------------------------------------- corrections

    private static final String SOUNDS = "com.killer560.hub.util.ModSounds";
    private static final String CORRECTIONS = "com.killer560.hub.util.ServerCorrections";

    /**
     * Mod rule (killer560, 2026-10-06): a server correction never stops AP3 - it posts a chat line, plays the correction
     * alarm, and AP3 carries on. Two corrections 10 ticks apart: under the old rule the first stopped AP3 and the pair
     * (two inside 10 s) switched it off, so this is also the circuit breaker's case. The move is a server {@code tp}
     * relative to him, which reaches the client as the same position packet a setback does.
     */
    private static void caseCorrection(Session c) {
        ClientGameTestContext ctx = c.ctx();
        try {
            double z = lane();
            long mark = LogTap.mark();
            int alarmsBefore = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"));
            int reportsBefore = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports"));
            walkIntoRun(c, z, runNode(z));
            ctx.waitTicks(6);
            double before = onClient(ctx, mc -> mc.player.getX());
            c.server().command("execute as @p at @s run tp @s ~0.3 ~ ~"); // relative to HIM, not the console
            ctx.waitTicks(10);
            boolean runningBetween = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            c.server().command("execute as @p at @s run tp @s ~0.3 ~ ~");
            ctx.waitTicks(15);
            double after = onClient(ctx, mc -> mc.player.getX());
            boolean running = onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            boolean enabled = onClient(ctx, mc -> ModUnderTest.getBoolean(ModUnderTest.config(CONFIG), "isEnabledRaw"));
            int alarms = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"))
                    - alarmsBefore;
            int reports = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports")) - reportsBefore;
            List<String> log = LogTap.since(mark);
            long seen = log.stream().filter(s -> s.contains("Server correction #")).count();
            long reportLines = log.stream().filter(s -> s.contains("[Correction] AP3:")).count();
            boolean chatLine = log.stream().anyMatch(s -> s.contains("[CHAT]") && s.contains("Server correction:"));
            boolean stopped = log.stream().anyMatch(s -> s.contains("stopped to avoid flags") || s.contains("AP3 is OFF"));
            c.note(String.format(Locale.ROOT, "two corrections: AP3 saw %d, reports %d (%d log line(s)), alarms %d, chat"
                            + " line=%s, moved %.2f in the 25 ticks after the first, running between=%s after=%s, enabled=%s,"
                            + " stop/disable line=%s", seen, reports, reportLines, alarms, chatLine, after - before,
                    runningBetween, running, enabled, stopped));
            if (seen < 2) {
                throw new AssertionError("AP3 saw " + seen + " of the 2 server moves - the case proves nothing");
            }
            if (!runningBetween || !running || !enabled || stopped) {
                throw new AssertionError("a correction stopped or disabled AP3 (running between=" + runningBetween
                        + ", after=" + running + ", enabled=" + enabled + ", stop line=" + stopped + ")");
            }
            if (after - before < 2.0) {
                throw new AssertionError(String.format(Locale.ROOT, "AP3 did not carry on: moved only %.2f",
                        after - before));
            }
            if (reports < 2 || reportLines < 2 || !chatLine) {
                throw new AssertionError("each correction must be reported, with a chat line (reports " + reports
                        + ", log lines " + reportLines + ", chat line " + chatLine + ")");
            }
            if (alarms < 1) {
                throw new AssertionError("the correction alarm never played");
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test end"});
                return null;
            });
        }
    }

    /**
     * burn1212: his own Instant Transmission while AP3 runs him is its own teleport - no correction line, no alarm (his
     * 26.3 log 12-04 02:11:18 sounded one) - while a real correction still reports: a setback behind him two ticks after a
     * use that teleported nothing, and a move along his look long after the use.
     */
    private static void caseOwnTeleport(Session c) {
        ClientGameTestContext ctx = c.ctx();
        final int rodSlot = 7;
        try {
            c.hx().give(AOTV_SLOT, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},unbreakable={}]");
            c.server().command("item replace entity @p hotbar." + rodSlot + " with minecraft:blaze_rod");
            c.hx().call("dungeon.abilities", "enabled", true);
            c.server().sync(20);
            // A: Instant Transmission along the run.
            double z = lane();
            selectSlot(ctx, AOTV_SLOT);
            int tm0 = c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt();
            int reports0 = correctionReports(ctx);
            int alarms0 = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed"));
            long mark = LogTap.mark();
            walkIntoRun(c, z, runNode(z));
            ctx.waitTicks(6);
            double x0 = onClient(ctx, mc -> mc.player.getX());
            ctx.getInput().pressKey(o -> o.keyUse);
            c.waitUntil("the transmission landing", mc -> mc.player.getX() - x0 > 5.0, 40);
            ctx.waitTicks(5);
            int tms = c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt() - tm0;
            List<String> log = LogTap.since(mark);
            long own = log.stream().filter(s -> s.contains("[AP3] position packet landing along your last item use")).count();
            long seen = log.stream().filter(s -> s.contains("[AP3] Server correction #")).count();
            long lines = log.stream().filter(s -> s.contains("[Correction] AP3:")).count();
            int reports = correctionReports(ctx) - reports0;
            int alarms = onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(SOUNDS, "correctionAlarmsPlayed")) - alarms0;
            c.note(String.format(Locale.ROOT, "A transmission: server %d, AP3 saw %d packet(s), own-teleport lines %d,"
                    + " correction lines %d, reports %d, alarms %d", tms, seen, own, lines, reports, alarms));
            c.check(tms == 1 && seen >= 1, "the transmission never reached AP3 as a position packet while it ran (nothing tested)");
            c.check(own >= 1, "AP3 never called the transmission its own teleport");
            c.check(lines == 0 && reports == 0 && alarms == 0, "his own transmission was reported as a server correction");
            stopAp3(ctx);
            // B: a use that teleports nothing (a blaze rod), then the server sets him back 0.6 behind him two ticks later.
            z = lane();
            selectSlot(ctx, rodSlot);
            walkIntoRun(c, z, runNode(z));
            ctx.waitTicks(6);
            reports0 = correctionReports(ctx);
            mark = LogTap.mark();
            ctx.getInput().pressKey(o -> o.keyUse);
            ctx.waitTicks(2);
            c.server().command("execute as @p at @s run tp @s ~-0.6 ~ ~");
            ctx.waitTicks(8);
            lines = LogTap.since(mark).stream().filter(s -> s.contains("[Correction] AP3:")).count();
            reports = correctionReports(ctx) - reports0;
            c.note("B setback right after a rod use: correction lines " + lines + ", reports " + reports);
            c.check(lines >= 1 && reports >= 1, "a setback behind him right after his use was swallowed as its own teleport");
            // C: a move ahead along his look long after that use.
            ctx.waitTicks(30);
            c.check(onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning")), "AP3 stopped before part C");
            reports0 = correctionReports(ctx);
            mark = LogTap.mark();
            c.server().command("execute as @p at @s run tp @s ~0.3 ~ ~");
            ctx.waitTicks(8);
            lines = LogTap.since(mark).stream().filter(s -> s.contains("[Correction] AP3:")).count();
            reports = correctionReports(ctx) - reports0;
            c.note("C move along his look 30+ ticks after the use: correction lines " + lines + ", reports " + reports);
            c.check(lines >= 1 && reports >= 1, "a correction long after his use was not reported");
        } finally {
            stopAp3(ctx);
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("item replace entity @p hotbar." + AOTV_SLOT + " with minecraft:air");
            c.server().command("item replace entity @p hotbar." + rodSlot + " with minecraft:air");
        }
    }

    private static int correctionReports(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> (Integer) ModUnderTest.staticCall(CORRECTIONS, "reports"));
    }

    private static void selectSlot(ClientGameTestContext ctx, int slot) {
        onClient(ctx, mc -> {
            mc.player.getInventory().setSelectedSlot(slot);
            return null;
        });
        ctx.waitTicks(3);
    }

    private static void stopAp3(ClientGameTestContext ctx) {
        onClient(ctx, mc -> {
            ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test end"});
            return null;
        });
    }

    // ------------------------------------------------------------------------------------------------- Breaker Aura after a teleport
    //
    // killer560 (2026-10-22): the breaker "sometimes does not break blocks for a few ticks after a teleport ... It must
    // break the very next tick after the teleport", and "it happens a lot when he runs into the blocks for the first
    // time". Breaker Aura is what breaks blocks in AP3 (the AP3 Breaker node was removed for it, 2026-09-20). Every case
    // judges the same thing: the first START_DESTROY_BLOCK goes out on the first tick at which a pick is in the client,
    // standing, and in reach of where he is - measured at START, after the mod's own START work, so it is exactly what
    // the aura saw. Mod ap3-breaker-tick-1022: ActionGate held every world actor 6 ticks after any jump of over 4 blocks.

    private static final String DX = "com.killer560.hub.dungeonextras.DungeonExtrasConfig";
    private static final String BREAKER_STORE = "com.killer560.hub.dungeonextras.BreakerAuraStore";
    private static final String DUNGEON_STATE = "com.killer560.hub.secrets.DungeonState";
    private static final int BREAKER_SLOT = 7;
    private static final int AOTV_SLOT = 8;
    /** The new-chunk case's pad: 600 blocks out, far past anything the client has been sent. */
    private static final int FAR_X = 600;

    enum Arrival {
        /** The picks are in the client before the landing. */
        LOADED,
        /** The picks are air in the client until the server places them, a tick or two after the landing. */
        BLOCKS_LATER,
        /** The landing is in chunks the client has never had: the picks arrive with them. */
        NEW_CHUNK,
        /** The picks are loaded; the teleport closes a server menu first, as a Spirit Leap does. */
        AFTER_MENU
    }

    private static volatile List<net.minecraft.core.BlockPos> probePicks = List.of();
    private static volatile double probeReach = 4.5;

    /** How many picks are loaded, standing and within Breaker Aura's reach of his eye (to the block's box, as it measures). */
    private static int eligiblePicks(Minecraft mc) {
        if (mc.level == null) {
            return 0;
        }
        Vec3 eye = mc.player.getEyePosition();
        int n = 0;
        for (net.minecraft.core.BlockPos p : probePicks) {
            if (!mc.level.isLoaded(p) || mc.level.getBlockState(p).isAir()) {
                continue;
            }
            double dx = eye.x - Math.max(p.getX(), Math.min(eye.x, p.getX() + 1.0));
            double dy = eye.y - Math.max(p.getY(), Math.min(eye.y, p.getY() + 1.0));
            double dz = eye.z - Math.max(p.getZ(), Math.min(eye.z, p.getZ() + 1.0));
            if (dx * dx + dy * dy + dz * dz <= probeReach * probeReach) {
                n++;
            }
        }
        return n;
    }

    /** Breaker Aura on for these picks (single break, no Zero Ping), the dungeon gate opened by the mod's own sim toggle. */
    private static void breakerOn(Session c, List<net.minecraft.core.BlockPos> picks, boolean autoSwap) {
        String failed = onClient(c.ctx(), mc -> {
            Object cfg = ModUnderTest.config(DX);
            ModUnderTest.set(cfg, "setBreakerAuraEnabled", true);
            ModUnderTest.set(cfg, "setBreakerAuraEditMode", false);
            ModUnderTest.set(cfg, "setBreakerAuraAutoSwap", autoSwap);
            ModUnderTest.set(cfg, "setBreakerAuraSwapBack", true);
            ModUnderTest.call(cfg, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{1});
            ModUnderTest.setIfPresent(cfg, "setBreakerAuraMultiBreak", false);
            ModUnderTest.set(cfg, "setBreakerAuraZeroPing", false);
            Object store = ModUnderTest.staticCall(BREAKER_STORE, "getInstance");
            ModUnderTest.call(store, "clear", new Class<?>[0], new Object[0]);
            for (net.minecraft.core.BlockPos p : picks) {
                ModUnderTest.call(store, "addPick", new Class<?>[]{String.class},
                        new Object[]{p.getX() + "," + p.getY() + "," + p.getZ()});
            }
            if (!Boolean.TRUE.equals(ModUnderTest.staticCall(DUNGEON_STATE, "isSimOverrideActive"))) {
                ModUnderTest.staticCall(DUNGEON_STATE, "toggleSimOverride");
            }
            probeReach = ((Number) ModUnderTest.call(cfg, "getBreakerAuraReach", new Class<?>[0], new Object[0])).doubleValue();
            probePicks = List.copyOf(picks);
            if (!ModUnderTest.getBoolean(cfg, "isBreakerAuraEnabled")) {
                return "isBreakerAuraEnabled() is false after switching it on (a legit jar?)";
            }
            if (!Boolean.TRUE.equals(ModUnderTest.staticCall(DUNGEON_STATE, "isSimOverrideActive"))) {
                return "the dungeon sim override did not come on, so Breaker Aura stays asleep";
            }
            return null;
        });
        if (failed != null) {
            throw new AssertionError(failed);
        }
    }

    private static void breakerOff(Session c) {
        try {
            onClient(c.ctx(), mc -> {
                probePicks = List.of();
                Object store = ModUnderTest.staticCall(BREAKER_STORE, "getInstance");
                ModUnderTest.call(store, "clear", new Class<?>[0], new Object[0]);
                Object cfg = ModUnderTest.config(DX);
                ModUnderTest.set(cfg, "setBreakerAuraAutoSwap", false);
                ModUnderTest.call(cfg, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{4});
                ModUnderTest.turnOff(DX, "setBreakerAuraEnabled");
                if (Boolean.TRUE.equals(ModUnderTest.staticCall(DUNGEON_STATE, "isSimOverrideActive"))) {
                    ModUnderTest.staticCall(DUNGEON_STATE, "toggleSimOverride");
                }
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test end"});
                return null;
            });
        } catch (Throwable ignored) {
            // cleanup must not become the failure
        }
    }

    /** The Dungeon Breaker in hotbar index BREAKER_SLOT, Efficiency V under Haste V so snow goes in one dig. */
    private static void giveBreaker(Session c) {
        ClientGameTestContext ctx = c.ctx();
        c.hx().give(BREAKER_SLOT, "minecraft:diamond_shovel[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={},"
                + "lore=[{text:\"Charges: 9999/9999\",italic:false}]]");
        c.server().command("effect give @p minecraft:haste 99999 4 true");
        onClient(ctx, mc -> {
            mc.player.getInventory().setSelectedSlot(BREAKER_SLOT);
            return null;
        });
        ctx.waitTicks(5);
        c.server().command("enchant @p minecraft:efficiency 5");
        c.waitUntil("the breaker in slot " + (BREAKER_SLOT + 1) + " with Efficiency V", mc -> {
            var st = mc.player.getInventory().getItem(BREAKER_SLOT);
            return st.getComponents().toString().contains("DUNGEONBREAKER") && st.isEnchanted();
        }, 40);
    }

    private static Ev firstLanding(List<Ev> evs, double x, double z) {
        for (Ev e : evs) {
            if (e.kind().equals("S") && Math.abs(e.x() - x) < 0.6 && Math.abs(e.z() - z) < 0.6) {
                return e;
            }
        }
        return null;
    }

    private static Ev firstEligible(List<Ev> evs) {
        for (Ev e : evs) {
            if (e.kind().equals("S") && !e.extra().isEmpty() && Integer.parseInt(e.extra()) > 0) {
                return e;
            }
        }
        return null;
    }

    private static Ev firstDig(List<Ev> evs) {
        for (Ev e : evs) {
            if (e.kind().equals("action") && e.extra().equals("START_DESTROY_BLOCK")) {
                return e;
            }
        }
        return null;
    }

    private static boolean allGone(ClientGameTestContext ctx, List<net.minecraft.core.BlockPos> picks) {
        return onClient(ctx, mc -> {
            for (net.minecraft.core.BlockPos p : picks) {
                if (!mc.level.getBlockState(p).isAir()) {
                    return false;
                }
            }
            return true;
        });
    }

    /**
     * A landing 30 blocks along his lane (a server teleport, the same position packet an etherwarp's landing is) beside
     * a two-high snow pillar he has picked, the breaker in his hand. {@code underRun}: AP3 is carrying him on a RUN when
     * the teleport comes, and carries on after it.
     */
    private static void caseBreakerTeleport(Session c, String name, Arrival arrival, boolean underRun) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        int bz = (int) Math.floor(z);
        int baseX = arrival == Arrival.NEW_CHUNK ? FAR_X : LANE_X0;
        double landX = baseX + 30.5;
        List<net.minecraft.core.BlockPos> picks = List.of(new net.minecraft.core.BlockPos(baseX + 32, FLOOR + 1, bz),
                new net.minecraft.core.BlockPos(baseX + 32, FLOOR + 2, bz));
        try {
            if (arrival == Arrival.NEW_CHUNK) {
                // Forceloaded so the server can build there; the client is never sent these chunks until he lands.
                c.server().command(String.format(Locale.ROOT, "forceload add %d %d %d %d", baseX + 20, bz - 8, baseX + 44,
                        bz + 8));
                c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:smooth_stone", baseX + 20,
                        FLOOR, bz - 4, baseX + 44, FLOOR, bz + 4));
                c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", baseX + 20,
                        FLOOR + 1, bz - 4, baseX + 44, FLOOR + 4, bz + 4));
            }
            for (net.minecraft.core.BlockPos p : picks) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:%s", p.getX(), p.getY(), p.getZ(),
                        arrival == Arrival.BLOCKS_LATER ? "air" : "snow_block"));
            }
            c.server().sync(20);
            giveBreaker(c);
            breakerOn(c, picks, false);
            if (underRun) {
                walkIntoRun(c, z, runNode(z), node("STOP", LANE_X0 + 46.0, z, -90f, 0f, 2.0, 3.0));
                // walkIntoRun cleared and re-picked nothing of the breaker's; the hand is still on it.
            } else {
                c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, FLOOR + 1, z));
                c.server().sync(20);
                ctx.waitTicks(15);
            }
            boolean inClientBefore = onClient(ctx, mc -> {
                for (net.minecraft.core.BlockPos p : picks) {
                    if (mc.level.isLoaded(p) && !mc.level.getBlockState(p).isAir()) {
                        return true;
                    }
                }
                return false;
            });
            boolean chunkInClientBefore = onClient(ctx, mc -> mc.level.isLoaded(picks.get(0)));
            int heldSlot = onClient(ctx, mc -> mc.player.getInventory().getSelectedSlot());
            c.note(String.format(Locale.ROOT, "%s: picks %s, standing in the client before the teleport %s, chunk loaded "
                    + "in the client %s, reach %.2f, held slot %d, AP3 running %s", name, picks, inClientBefore,
                    chunkInClientBefore, probeReach, heldSlot + 1,
                    onClient(ctx, mc -> ModUnderTest.staticCall(EXEC, "isRunning"))));
            if (heldSlot != BREAKER_SLOT) {
                throw new AssertionError("the breaker is not in his hand (slot " + (heldSlot + 1) + ")");
            }
            if ((arrival == Arrival.LOADED || arrival == Arrival.AFTER_MENU) && !inClientBefore) {
                throw new AssertionError("the picks were not in the client before the teleport - wrong case");
            }
            if ((arrival == Arrival.BLOCKS_LATER || arrival == Arrival.NEW_CHUNK) && inClientBefore) {
                throw new AssertionError("the picks were already standing in the client before the teleport - this is not "
                        + "a first contact");
            }
            if (arrival == Arrival.NEW_CHUNK && chunkInClientBefore) {
                throw new AssertionError("the far pad's chunk was already loaded in the client - not a new chunk");
            }
            if (arrival == Arrival.AFTER_MENU) {
                // A Spirit Leap as Hypixel does it: a server menu is open, then the server closes it and teleports him.
                c.hx().call("menu.show", "title", "Spirit Leap", "rows", 4);
                c.waitUntil("the leap menu on screen", mc -> McCompat.screen(mc)
                        instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>, 40);
                ctx.waitTicks(5);
            }
            startProbe(ctx);
            ctx.waitTicks(3);
            if (arrival == Arrival.AFTER_MENU) {
                c.hx().call("menu.close");
            }
            c.hx().call("dungeon.tp", "x", landX, "y", (double) (FLOOR + 1), "z", z, "yaw", -90f, "pitch", 0f);
            c.waitUntil("the landing in the client",
                    mc -> Math.abs(mc.player.getX() - landX) < 0.6 && Math.abs(mc.player.getZ() - z) < 0.6, 60);
            if (arrival == Arrival.BLOCKS_LATER) {
                ctx.waitTicks(1);
                List<String> put = new ArrayList<>();
                for (net.minecraft.core.BlockPos p : picks) {
                    put.add(p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:snow_block");
                }
                c.hx().call("dungeon.blocks", "blocks", put);
            }
            if (arrival == Arrival.BLOCKS_LATER || arrival == Arrival.NEW_CHUNK) {
                // They read as air until they arrive (an unloaded chunk reads as air too), so "all gone" is true before
                // they are there: wait for them first.
                c.waitUntil("the late picks in the client", mc -> {
                    for (net.minecraft.core.BlockPos p : picks) {
                        if (!mc.level.getBlockState(p).isAir()) {
                            return true;
                        }
                    }
                    synchronized (EVENTS) {
                        return EVENTS.stream().anyMatch(e -> e.kind().equals("S") && !e.extra().isEmpty()
                                && Integer.parseInt(e.extra()) > 0);
                    }
                }, 20);
            }
            for (int i = 0; i < 40 && !allGone(ctx, picks); i++) {
                ctx.waitTick();
            }
            ctx.waitTicks(5);
            List<Ev> evs = stopProbe(ctx);
            judgeBreakerLanding(c, evs, landX, z, picks, arrival, -1);
        } finally {
            breakerOff(c);
            if (arrival == Arrival.NEW_CHUNK) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, FLOOR + 1, z));
                c.server().command(String.format(Locale.ROOT, "forceload remove %d %d %d %d", baseX + 20, bz - 8,
                        baseX + 44, bz + 8));
            }
        }
    }

    /**
     * The owner's own move: an etherwarp BY HAND (Aspect of the Void, sneak, one right click; the testkit server's
     * etherwarp, a real server teleport) onto a floor block 20 blocks along the lane, beside a picked snow pillar, with
     * Auto Swap on at a Swap Delay of 1: the breaker comes to hand on the first tick the pillar is in reach, and the dig
     * goes out on the tick after (the one tick his Swap Delay asks for), not later.
     */
    private static void caseBreakerEtherwarp(Session c) {
        ClientGameTestContext ctx = c.ctx();
        double z = lane();
        int bz = (int) Math.floor(z);
        double landX = LANE_X0 + 20.5;
        List<net.minecraft.core.BlockPos> picks = List.of(new net.minecraft.core.BlockPos(LANE_X0 + 22, FLOOR + 1, bz),
                new net.minecraft.core.BlockPos(LANE_X0 + 22, FLOOR + 2, bz));
        try {
            // On his lane first: after the far pad the lane's chunks may not be loaded on the server yet, and a setblock
            // there says "That position is not loaded" and places nothing (this case's first run, 2026-10-22).
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 0", LANE_X0 + 0.5, FLOOR + 1, z));
            c.server().sync(20);
            ctx.waitTicks(10);
            for (net.minecraft.core.BlockPos p : picks) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:snow_block", p.getX(), p.getY(),
                        p.getZ()));
            }
            c.server().sync(20);
            c.waitUntil("the snow pillar in the client", mc -> {
                for (net.minecraft.core.BlockPos p : picks) {
                    if (mc.level.getBlockState(p).isAir()) {
                        return false;
                    }
                }
                return true;
            }, 40);
            giveBreaker(c);
            c.hx().give(AOTV_SLOT, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
                    + "tuned_transmission:4},unbreakable={}]");
            c.hx().call("dungeon.abilities", "enabled", true);
            // Looking at the top of floor block x 20 from the sneaking eye (1.27) at x 0.5.
            float pitch = (float) Math.toDegrees(Math.atan2(1.27, 20.0));
            c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f -90 %.3f", LANE_X0 + 0.5, FLOOR + 1, z, pitch));
            c.server().sync(20);
            ctx.waitTicks(15);
            onClient(ctx, mc -> {
                mc.player.getInventory().setSelectedSlot(AOTV_SLOT);
                return null;
            });
            ctx.waitTicks(3);
            breakerOn(c, picks, true);
            int etherwarpsBefore = c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
            startProbe(ctx);
            ctx.getInput().holdKey(o -> o.keyShift);
            try {
                ctx.waitTicks(4);
                ctx.getInput().pressKey(o -> o.keyUse);
                c.waitUntil("the etherwarp landing in the client",
                        mc -> Math.abs(mc.player.getX() - landX) < 0.6 && Math.abs(mc.player.getZ() - z) < 0.6, 40);
            } finally {
                ctx.getInput().releaseKey(o -> o.keyShift);
            }
            for (int i = 0; i < 40 && !allGone(ctx, picks); i++) {
                ctx.waitTick();
            }
            ctx.waitTicks(5);
            List<Ev> evs = stopProbe(ctx);
            int etherwarps = c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt() - etherwarpsBefore;
            c.note("server etherwarps: " + etherwarps);
            if (etherwarps != 1) {
                throw new AssertionError("the server made " + etherwarps + " etherwarp(s), expected 1");
            }
            judgeBreakerLanding(c, evs, landX, z, picks, Arrival.LOADED, BREAKER_SLOT);
        } finally {
            try {
                c.hx().call("dungeon.abilities", "enabled", false);
                c.server().command("item replace entity @p hotbar." + AOTV_SLOT + " with minecraft:air");
            } catch (Throwable ignored) {
                // cleanup
            }
            breakerOff(c);
        }
    }

    /**
     * The verdict shared by every breaker case. {@code swapTo} >= 0: Auto Swap is on, so the swap to that slot must go out
     * on the first tick a pick is in reach and the dig one tick later (Swap Delay 1); otherwise the dig on that tick.
     */
    private static void judgeBreakerLanding(Session c, List<Ev> evs, double landX, double z,
                                            List<net.minecraft.core.BlockPos> picks, Arrival arrival, int swapTo) {
        ClientGameTestContext ctx = c.ctx();
        Ev land = firstLanding(evs, landX, z);
        Ev eligible = firstEligible(evs);
        Ev dig = firstDig(evs);
        Ev swap = null;
        if (swapTo >= 0) {
            for (Ev e : evs) {
                if (e.kind().equals("carry") && e.slot() == swapTo) {
                    swap = e;
                    break;
                }
            }
        }
        if (land != null) {
            int to = Math.max(land.tick(), Math.max(eligible == null ? 0 : eligible.tick(), dig == null ? 0 : dig.tick()));
            for (Ev e : evs) {
                if (e.tick() >= land.tick() - 1 && e.tick() <= to + 1 && !e.kind().equals("move")) {
                    c.note(e.kind().equals("S")
                            ? String.format(Locale.ROOT, "t%d S pos(%.2f, %.2f, %.2f) picks in reach %s", e.tick(), e.x(),
                                    e.y(), e.z(), e.extra())
                            : e.kind().equals("carry") ? "t" + e.tick() + "   carry slot " + (e.slot() + 1)
                            : e.kind().equals("E") ? "t" + e.tick() + " E" : "t" + e.tick() + "   " + e.kind() + " " + e.extra());
                }
            }
        }
        boolean gone = allGone(ctx, picks);
        c.note(String.format(Locale.ROOT, "landing t%s, first pick in reach t%s, first dig t%s%s, all picks broken %s",
                land == null ? "-" : land.tick(), eligible == null ? "-" : eligible.tick(), dig == null ? "-" : dig.tick(),
                swapTo >= 0 ? ", swap to the breaker t" + (swap == null ? "-" : swap.tick()) : "", gone));
        if (land == null) {
            throw new AssertionError("the probe never saw him land");
        }
        if (eligible == null) {
            throw new AssertionError("no pick was ever in reach after the landing - nothing to break, the case proves nothing");
        }
        if (dig == null) {
            throw new AssertionError("Breaker Aura never sent a dig after the landing");
        }
        if (!gone) {
            throw new AssertionError("the picks were not all broken");
        }
        if ((arrival == Arrival.LOADED || arrival == Arrival.AFTER_MENU) && eligible.tick() != land.tick()) {
            throw new AssertionError("the picks were in the client but not in reach on the landing tick (t" + land.tick()
                    + " vs t" + eligible.tick() + ") - the case is set up wrong");
        }
        if (arrival == Arrival.BLOCKS_LATER && eligible.tick() <= land.tick()) {
            throw new AssertionError("the late blocks were already there on the landing tick - not a first contact");
        }
        int want = eligible.tick() + (swapTo >= 0 ? 1 : 0);
        if (swapTo >= 0 && (swap == null || swap.tick() != eligible.tick())) {
            throw new AssertionError("Auto Swap: the swap to the breaker went out at t" + (swap == null ? "-" : swap.tick())
                    + ", want t" + eligible.tick() + " (the first tick a pick was in reach)");
        }
        // Since mod multibreak-1102 (Breaker Aura aim, ba-rotation-1102) a pick the look the server has does not strike is
        // aimed first and dug the next tick: one tick more is the owner's accepted cost (killer560, 2026-11-02).
        if (dig.tick() < want || dig.tick() > want + 1) {
            throw new AssertionError(String.format(Locale.ROOT, "the first dig went out at t%d, %d tick(s) after the first "
                    + "tick it could (t%d; landing t%d)%s", dig.tick(), dig.tick() - want, want, land.tick(),
                    swapTo >= 0 ? " - Swap Delay 1 allows one tick for the swap and no more" : ""));
        }
    }

    // ------------------------------------------------------------------------------------------------- command tree

    private static boolean hasRoot(Minecraft mc, String name) {
        return mc.getConnection() != null && mc.getConnection().getCommands().getRoot().getChild(name) != null;
    }

    private static List<String> suggest(Minecraft mc, String input) {
        var dispatcher = mc.getConnection().getCommands();
        var parse = dispatcher.parse(input, mc.getConnection().getSuggestionsProvider());
        try {
            var s = dispatcher.getCompletionSuggestions(parse).get(5, java.util.concurrent.TimeUnit.SECONDS);
            List<String> out = new ArrayList<>();
            s.getList().forEach(x -> out.add(x.getText()));
            return out;
        } catch (Exception e) {
            return List.of("<error " + e + ">");
        }
    }

    private static void caseCommandTree(Session c) {
        ClientGameTestContext ctx = c.ctx();
        String arCfg = "com.killer560.hub.autoroutes.AutoRoutesConfig";
        onClient(ctx, mc -> {
            ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config(arCfg), "setEnabled", false);
            return null;
        });
        try {
            c.scenario().reconnect();
            ctx.waitTicks(20);
            boolean ap3Before = onClient(ctx, mc -> hasRoot(mc, "ap3"));
            boolean arBefore = onClient(ctx, mc -> hasRoot(mc, "ar"));
            c.note("joined with both off: /ap3 in tree=" + ap3Before + ", /ar in tree=" + arBefore);
            if (ap3Before || arBefore) {
                throw new AssertionError("precondition: joined with AP3 and Auto Routes off, yet the tree already has "
                        + "them - nothing to test");
            }
            onClient(ctx, mc -> {
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config(arCfg), "setEnabled", true);
                return null;
            });
            ctx.waitTicks(3);
            List<String> ap3 = onClient(ctx, mc -> hasRoot(mc, "ap3") ? suggest(mc, "ap3 ") : List.of());
            List<String> ar = onClient(ctx, mc -> hasRoot(mc, "ar") ? suggest(mc, "ar ") : List.of());
            c.note("after switching on: /ap3 suggests " + ap3 + "; /ar suggests " + ar);
            // Toggle again: no duplicate children, no error.
            onClient(ctx, mc -> {
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", false);
                return null;
            });
            ctx.waitTicks(2);
            onClient(ctx, mc -> {
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", true);
                return null;
            });
            ctx.waitTicks(2);
            List<String> ap3Again = onClient(ctx, mc -> suggest(mc, "ap3 "));
            if (!ap3.contains("add") || ar.isEmpty()) {
                throw new AssertionError("switching AP3 / Auto Routes on mid-session did not bring their tab completion back");
            }
            if (ap3Again.size() != ap3.size()) {
                throw new AssertionError("a second off/on changed /ap3's suggestions: " + ap3 + " -> " + ap3Again);
            }
        } finally {
            onClient(ctx, mc -> {
                ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config(arCfg), "setEnabled", false);
                return null;
            });
        }
    }

    // ------------------------------------------------------------------------------------------------- util

    /** {@code Ap3Executor.resetStopwatch()} is package-private (the world-change reset). */
    private static void resetStopwatch() {
        try {
            var m = Class.forName(EXEC).getDeclaredMethod("resetStopwatch");
            m.setAccessible(true);
            m.invoke(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Ap3Executor.resetStopwatch", e);
        }
    }

    /** Stops AP3 (reason "test lane"), puts Force Dungeon on and empties the chain (1026 cases). */
    static void staticCallStop() {
        ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test lane"});
        ModUnderTest.staticCall(FEATURE, "setForceDungeon", new Class<?>[]{boolean.class}, new Object[]{true});
        setChain();
    }

    /** A public field of a mod object. */
    static Object field(Object o, String name) {
        try {
            return o.getClass().getField(name).get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(o.getClass().getSimpleName() + "." + name, e);
        }
    }

    static <T> T onClient(ClientGameTestContext ctx, java.util.function.Function<Minecraft, T> fn) {
        return ctx.computeOnClient(fn::apply);
    }
}
