package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.LeverBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Boss auras whose target the player may not be looking at (mod aura-turn, 2026-10-07): GrimAC flags a block use the
 * reported look misses as RotationPlace and drops it (419, and SimonSaysCases' own first run), and an entity interact
 * as Hitboxes (415/418). Cheat jar only; every case proves the feature acted (the server's own record) before it
 * judges anything, and checks the camera never moved and the body was given back.
 * <ul>
 *   <li>421 Lever Aura: the S2 section lever (27,124,127), "Not Activated" stand above it, directly BEHIND him.</li>
 *   <li>422 Simon Says Auto Solve, No Rotate: the test presses start, then turns his back to the device (server tp,
 *       yaw 90); Auto Solve must play all four rounds to "completed" with GrimAC silent.</li>
 *   <li>423 the same facing the device: the buttons are in front, but only one is ever under the crosshair, so each
 *       of the others is a use the look misses just the same.</li>
 * </ul>
 */
final class BossAuraTurnCases {

    static final String LEVER_CONFIG = "leveraura.LeverAuraConfig";
    static final BlockPos LEVER = new BlockPos(27, 124, 127);

    private BossAuraTurnCases() {
    }

    static void register(Session s) {
        FullBlockLever1202Cases.register(s); // fullblock-levers-1202; skips itself on legit
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1110-boss-turnfirst-grimreach", BossAuraTurnCases::grimReach);
        HidePlayers1119Cases.register(s);
        InstaNpcTile1204Cases.register(s);
        NickTeam1214Cases.register(s);
        LeverBest1112Cases.register(s);
        ViewBack1201Cases.register(s); // viewback-1201
        s.test("421-boss-leveraura-behind", BossAuraTurnCases::leverBehind);
        s.test("422-boss-ss-autosolve-norotate-behind", c -> simonAuto(c, 90f, 21));
        s.test("423-boss-ss-autosolve-norotate-front", c -> simonAuto(c, -90f, 22));
        s.test("1109-boss-ss-auto-only", c -> simonAuto(c, -90f, 23, true));
        // flake-ss-1120: the client frozen through whole reveals (rounds 2 and 3), as a loaded test PC does; the server's
        // lights then reach the client as one backlog, and a per-tick poll saw none of them (stuck in INPUT).
        s.test("1120-boss-ss-auto-freeze", c -> simonAuto(c, -90f, 23, true, 2000));
        // aura-rotate-modes-1130: Rotate (default) sends a look and draws nothing, No Rotate sends no rotation packet and clicks.
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.SWAP}) {
            s.test("1130-boss-lever-rotate-" + a.name().toLowerCase(Locale.ROOT), c -> leverSameTick(c, a, Boolean.FALSE));
            s.test("1130-boss-lever-norotate-" + a.name().toLowerCase(Locale.ROOT), c -> leverSameTick(c, a, Boolean.TRUE));
        }
        s.test("1109-boss-lever-cooldown", BossAuraTurnCases::leverCooldown);
        s.test("1109-boss-lever-cps-migrates", BossAuraTurnCases::leverMigrate);
        // (no use-key act: his right click on the lever flicks it himself, the Aura then has nothing to do)
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.USE,
                dev.testkit.gametest.SameTick.Act.SWAP}) {
            s.test("1109-boss-lever-50ms-" + a.name().toLowerCase(Locale.ROOT), c -> leverSameTick(c, a));
        }
        // fhA2-1111: his attack (a stand in front of him), a teleport accept (a /tp in place every other tick) and a
        // container click (inventory opened, clicked and closed at the tick's end), over the Aura's repeated runs.
        for (dev.testkit.gametest.SameTick.Act a : new dev.testkit.gametest.SameTick.Act[]{dev.testkit.gametest.SameTick.Act.ATTACK,
                dev.testkit.gametest.SameTick.Act.TP, dev.testkit.gametest.SameTick.Act.OPEN_CLICK}) {
            s.test("1111-boss-lever-same-" + a.name().toLowerCase(Locale.ROOT), c -> leverSameTick(c, a));
        }
    }

    /**
     * TurnFirst.readyBlock is the ready check of every block-click aura (Secret Aura, Lights Device, Simon Says, the door
     * opener, the auto puzzles, Lever Aura): GrimAC's RotationPlace rays the look at the block's whole cube only out to
     * 4.5, so a look that enters the cube at 4.6 is not ready though the outline is in the aura's own reach, and 4.3 is
     * (grimreach-1110). A stone cube 4.6 / 4.3 blocks along a level look, a longer reach than the aura's own.
     */
    static void grimReach(Session c) throws Exception {
        BlockPos block = new BlockPos(27, 125, 127);
        try {
            c.server().command("forceload add 21 123 30 131");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            c.server().command("setblock 27 125 127 minecraft:stone");
            c.ctx().waitTicks(10);
            boolean[] ready = new boolean[2];
            List<Object> turns = new ArrayList<>();
            double[] xs = {22.4, 22.7};
            for (int i = 0; i < 2; i++) {
                TerminalAuraCases.tp(c, xs[i], 124, 127.5, -90f);
                c.waitUntil("the block on the client", mc -> mc.level.getBlockState(block).is(net.minecraft.world.level.block.Blocks.STONE), 100);
                ready[i] = (Boolean) c.onClient(mc -> {
                    mc.player.setYRot(-90f);
                    mc.player.setXRot(0f);
                    Object turn;
                    try {
                        turn = Mod.cls("util.TurnFirst").getConstructor().newInstance();
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                    net.minecraft.world.phys.Vec3 eye = mc.player.getEyePosition();
                    turns.add(turn);
                    return Mod.call(turn, "readyBlock", mc.player, mc.level, block,
                            new net.minecraft.world.phys.Vec3(27.0, eye.y, 127.5), 6.0);
                });
                c.note(String.format(Locale.US, "eye x %.2f (cube %.1f away): ready=%s", xs[i], 27.0 - xs[i], ready[i]));
            }
            // The far look turned the body and holds the camera; tick that turn out (hand-back) so no later case inherits it.
            for (int t = 0; t < 8; t++) {
                c.ctx().waitTicks(1);
                c.onClient(mc -> {
                    turns.forEach(x -> {
                        Mod.call(x, "drop");
                        Mod.call(x, "tick", mc.player);
                    });
                    return null;
                });
            }
            c.check(!ready[0], "a look entering the cube 4.6 away was ready (Grim ranges a block click to 4.5)");
            c.check(ready[1], "a look entering the cube 4.3 away was not ready");
        } finally {
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("forceload remove 21 123 30 131");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    // ---------------------------------------------------------------------------------------------------- Lever Aura

    static void leverBehind(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            // Loaded first: a fill into an unloaded chunk does nothing, and he then fell through a floor that was never
            // built (the first runs' Simulation lines, and once 75 blocks of falling).
            c.server().command("forceload add 21 123 30 131");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            c.server().command("setblock 28 124 127 minecraft:stone");
            c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
            c.ctx().waitTicks(10); // the floor reaches the client before he is put on it
            TerminalAuraCases.tp(c, 25.5, 124, 127.5, 90f); // facing west (-x); the lever is 1.5 blocks east, behind
            c.ctx().waitTicks(20);
            c.check(c.onClient(mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 124) < 0.01),
                    "not standing on the arena floor: " + c.onClient(mc -> mc.player.position()));
            // The stand only once he is there: an entity added to a chunk the server is not ticking entities in never
            // reaches the client (testkit CLAUDE.md).
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("summon armor_stand 27.5 125 127.5 {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}");
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            try {
                c.waitUntil("the lever and its stand on the client", mc -> mc.level.getBlockState(LEVER).getBlock()
                        instanceof LeverBlock && !mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                        new net.minecraft.world.phys.AABB(LEVER.above()).inflate(1.5)).isEmpty(), 100);
            } catch (AssertionError e) {
                c.note("client sees at the lever: " + c.onClient(mc -> mc.level.getBlockState(LEVER)) + ", stands near: "
                        + c.onClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                        new net.minecraft.world.phys.AABB(LEVER).inflate(4)).stream().map(st -> st.position().toString()).toList())
                        + ", player " + c.onClient(mc -> mc.player.position()));
                throw e;
            }
            c.note("stand names: " + c.onClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                    new net.minecraft.world.phys.AABB(LEVER.above()).inflate(1.5)).stream().map(e -> e.getDisplayName().getString()).toList()));
            c.note("gates: phaseAt=" + c.onClient(mc -> String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhaseAt")))
                    + " inF7Boss=" + c.onClient(mc -> String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "inF7Boss"))));
            // The Lights levers are the Lights Device's own feature since mod lights-aura-1015; it stays off here.
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "AuraEnabled", false)));
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "TriggerEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLevers", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLeversEarly", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Range", 4.5)));
            // Lever Aura's delay is a cooldown in ms now (leverap3-1109): 50 is one flick a tick, the quickest.
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "CooldownMs", 50)));
            c.note("anticheat lines before Lever Aura is switched on: " + c.scenario().flags().size()
                    + ", on ground " + c.onClient(mc -> mc.player.onGround()) + " at " + c.onClient(mc -> mc.player.position()));
            float[] cam = start(c);
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Enabled", true)));
            c.waitUntil("the lever flipped on the server's say-so", mc -> {
                track(mc, cam);
                return mc.level.getBlockState(LEVER).getValue(LeverBlock.POWERED);
            }, 60);
            c.onClient(mc -> {
                Mod.set(LEVER_CONFIG, "setEnabled", false);
                return null;
            });
            finish(c, cam, "lever aura behind");
        } finally {
            c.onClient(mc -> {
                restore(undo);
                return null;
            });
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("forceload remove 21 123 30 131");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /**
     * Lever Cooldown at its 50 ms floor with his own action in the same ticks (a right-click use, a use-key click, a hotbar swap), on
     * the one lever: reset to unpowered every 10 ticks so the Aura flicks it again and again. The feature's packet is use_item_on;
     * the case needs it out, his action in, and (use or swap) at least one server tick carrying both; GrimAC must stay silent.
     */
    static void leverSameTick(Session c, dev.testkit.gametest.SameTick.Act act) throws Exception {
        leverSameTick(c, act, null);
    }

    /**
     * {@code noRotate} null = the plain 1109/1111 case; FALSE = Rotate mode: the wire must carry a rotation move and the lever must flip
     * with GrimAC silent; TRUE = No Rotate (flags Grim): the click goes out and NO rotation move is sent (flags are only listed).
     */
    static void leverSameTick(Session c, dev.testkit.gametest.SameTick.Act act, Boolean noRotate) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        dev.testkit.gametest.SameTick st = null;
        try {
            c.server().command("forceload add 18 123 30 142");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            c.server().command("setblock 28 124 127 minecraft:stone");
            c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
            c.ctx().waitTicks(10);
            TerminalAuraCases.tp(c, 25.5, 124, 127.5, 90f);
            c.ctx().waitTicks(20);
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("summon armor_stand 27.5 125 127.5 {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}");
            if (act == dev.testkit.gametest.SameTick.Act.ATTACK) {
                // His crosshair (west, level) is on this stand; the lever and its own stand are behind him.
                c.server().command("kill @e[type=armor_stand,x=23.5,y=124,z=127.5,distance=..1]");
                c.server().command("summon armor_stand 23.5 124 127.5 {NoGravity:1b,Invulnerable:1b}");
            }
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            c.waitUntil("the lever and its stand on the client", mc -> mc.level.getBlockState(LEVER).getBlock() instanceof LeverBlock, 100);
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "AuraEnabled", false)));
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "TriggerEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLevers", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLeversEarly", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Range", 4.5)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "CooldownMs", 50)));
            if (noRotate != null) {
                undo.add(c.onClient(mc -> Mod.with("cheatutils.CheatUtilsConfig", "AuraNoRotate", noRotate)));
                if (noRotate) {
                    // the label says it flags: only the look checks of a click with no look are accepted, any other still fails
                    dev.testkit.gametest.Scenario.acceptedFlag = l -> l.contains("RotationPlace") || l.contains("Hitboxes");
                }
                c.onClient(mc -> {
                    dev.testkit.harness.WireCapture.describe = p -> p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket m
                            ? (Float.isNaN(m.getYRot(Float.NaN)) ? "pos" : "rot")
                            : p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket ? "useon" : "other";
                    dev.testkit.harness.WireCapture.start();
                    return null;
                });
            }
            int flags0 = c.scenario().flags().size();
            // His click every 2nd tick is phase-locked with the Aura's turn-then-click (two ticks, the click tick is the one his
            // queued click holds): it never flicks (fhA2-1111, 0 of 12). Every 3rd leaves a free tick behind each turn.
            int every = act == dev.testkit.gametest.SameTick.Act.OPEN_CLICK || Boolean.TRUE.equals(noRotate) && act == dev.testkit.gametest.SameTick.Act.USE ? 1 : act == dev.testkit.gametest.SameTick.Act.ATTACK || act == dev.testkit.gametest.SameTick.Act.SWAP ? 3 : 2;
            st = c.onClient(mc -> dev.testkit.gametest.SameTick.start(act, every,
                    p -> p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket, 4, 5));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Enabled", true)));
            int flicks = 0;
            // His swap every 3rd tick and rounds of 12 ticks lock the phase: a run could put every click right after his
            // swap and never in its tick. A 13th tick walks the phase, and rounds go on (36 at most) until the two met.
            int roundTicks = act == dev.testkit.gametest.SameTick.Act.SWAP ? 13 : 12;
            int rounds = 0;
            for (int r = 0; r < 12 || r < 36 && !st.met(); r++, rounds++) {
                c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
                c.hx().chat(TerminalAuraCases.GOLDOR); // a new run: the Aura forgets which levers it flicked
                c.waitUntil("Floor7Tracker phase P3",
                        mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
                for (int t = 0; t < roundTicks; t++) {
                    if (act == dev.testkit.gametest.SameTick.Act.TP && t % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTicks(1);
                }
                if (c.onClient(mc -> mc.level.getBlockState(LEVER).getValue(LeverBlock.POWERED))) flicks++;
            }
            c.note("lever flicked in " + flicks + " of " + rounds + " rounds at 50 ms");
            if (noRotate != null) {
                int rots = 0;
                int clicks = 0;
                for (dev.testkit.harness.WireCapture.Sent w : dev.testkit.harness.WireCapture.snapshot()) {
                    rots += "rot".equals(w.text()) ? 1 : 0;
                    clicks += "useon".equals(w.text()) ? 1 : 0;
                }
                c.note("wire: " + clicks + " use_item_on, " + rots + " rotation moves; flags " + c.scenario().flags().stream().distinct().limit(6).toList());
                c.check(clicks >= 1, "the aura sent no use_item_on (the feature did not act)");
                if (noRotate) {
                    c.check(rots == 0, "No Rotate sent " + rots + " rotation move(s)");
                    dev.testkit.gametest.SameTick.judge(c, st, "lever aura no rotate, his " + act,
                            act == dev.testkit.gametest.SameTick.Act.USE ? dev.testkit.gametest.SameTick.Expect.SHARE : dev.testkit.gametest.SameTick.Expect.MET);
                    st = null;
                    return; // flags are the documented cost: listed above, never judged
                }
                c.check(rots >= 1, "Rotate mode sent no rotation move for a lever behind him");
                c.check(flicks >= 1, "Rotate mode never flipped the lever");
            } else {
                c.check(flicks >= 3, "the Lever Aura flicked the lever in only " + flicks + " of " + rounds + " rounds (the feature did not act)");
            }
            dev.testkit.gametest.SameTick.judge(c, st, "lever aura 50 ms, his " + act,
                    act == dev.testkit.gametest.SameTick.Act.TP || act == dev.testkit.gametest.SameTick.Act.SWAP
                            ? dev.testkit.gametest.SameTick.Expect.MET
                            : act == dev.testkit.gametest.SameTick.Act.ATTACK ? dev.testkit.gametest.SameTick.Expect.APART
                            : dev.testkit.gametest.SameTick.Expect.SHARE);
            st = null;
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged during the levers with his " + act + " in the same ticks");
        } finally {
            if (noRotate != null) {
                dev.testkit.harness.WireCapture.stop();
                dev.testkit.harness.WireCapture.describe = null;
            }
            if (st != null) {
                dev.testkit.gametest.SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                restore(undo);
                return null;
            });
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("kill @e[type=armor_stand,x=23.5,y=124,z=127.5,distance=..1]");
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("forceload remove 18 123 30 142");
            c.hx().give(4, "minecraft:air");
            c.hx().give(5, "minecraft:air");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /**
     * Lever Cooldown (2026-11-09): with the cooldown at 800 ms, the lever flicked right after the first one waits out the cooldown
     * (+-10%): lever 1 (27,124,127) is flicked, he is put beside lever 2 (23,132,138) at once, and the second flick must come
     * about 0.9 * 800 / 50 = 14.4 ticks (less the ticks the turn to lever 1 took) after the first (and not much later), with GrimAC silent.
     */
    static void leverCooldown(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        BlockPos lever2 = new BlockPos(23, 132, 138);
        try {
            c.server().command("forceload add 18 123 30 142");
            c.server().sync(20);
            c.server().command("fill 21 123 123 30 123 131 minecraft:stone");
            c.server().command("fill 21 124 123 30 129 131 minecraft:air");
            c.server().command("fill 18 131 134 26 131 142 minecraft:stone");
            c.server().command("fill 18 132 134 26 136 142 minecraft:air");
            c.server().command("setblock 28 124 127 minecraft:stone");
            c.server().command("setblock 27 124 127 minecraft:lever[face=wall,facing=west,powered=false]");
            c.server().command("setblock 24 132 138 minecraft:stone");
            c.server().command("setblock 23 132 138 minecraft:lever[face=wall,facing=west,powered=false]");
            c.ctx().waitTicks(10);
            TerminalAuraCases.tp(c, 25.5, 124, 127.5, 90f);
            c.ctx().waitTicks(20);
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("summon armor_stand 27.5 125 127.5 {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}");
            c.server().command("summon armor_stand 23.5 133 138.5 {NoGravity:1b,Invisible:1b,CustomName:\"Not Activated\",CustomNameVisible:1b}");
            c.hx().sidebar("SKYBLOCK", "The Catac\u00a7combs \u00a77(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            c.waitUntil("both levers and their stands on the client", mc -> mc.level.getBlockState(LEVER).getBlock() instanceof LeverBlock
                    && mc.level.getBlockState(lever2).getBlock() instanceof LeverBlock
                    && mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                    new net.minecraft.world.phys.AABB(lever2.above()).inflate(1.5)).size() > 0, 100);
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "AuraEnabled", false)));
            undo.add(c.onClient(mc -> LightsDeviceCases.raw(LightsDeviceCases.CFG, "TriggerEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLevers", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "SectionLeversEarly", true)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Range", 4.5)));
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "CooldownMs", 800)));
            int flags0 = c.scenario().flags().size();
            undo.add(c.onClient(mc -> Mod.with(LEVER_CONFIG, "Enabled", true)));
            int t = 0;
            while (t < 120 && !c.onClient(mc -> mc.level.getBlockState(LEVER).getValue(LeverBlock.POWERED))) {
                c.ctx().waitTicks(1);
                t++;
            }
            c.check(t < 120, "lever 1 was never flicked (the feature did not act)");
            TerminalAuraCases.tp(c, 21.5, 132, 138.5, 90f);
            int t1 = 0;
            while (t1 < 200 && !c.onClient(mc -> mc.level.getBlockState(lever2).getValue(LeverBlock.POWERED))) {
                c.ctx().waitTicks(1);
                t1++;
            }
            c.note("lever 2 flicked " + t1 + " ticks after lever 1 was seen flicked (he was beside it within ~2); anticheat lines "
                    + (c.scenario().flags().size() - flags0));
            c.check(t1 < 200, "lever 2 was never flicked");
            // The cooldown counts from the tick the turn to lever 1 began (a few ticks before its flick), so 14.4 - turn ticks; 50 ms would give 3-5.
            c.check(t1 >= 9, "lever 2 went " + t1 + " ticks after lever 1, inside the 800 ms cooldown (14.4 ticks at -10%, less the turn)");
            c.check(t1 <= 45, "lever 2 waited " + t1 + " ticks, far past the 800 ms cooldown");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged during the levers");
        } finally {
            c.onClient(mc -> {
                restore(undo);
                return null;
            });
            c.server().command("kill @e[type=armor_stand,x=27,y=125,z=127,distance=..3]");
            c.server().command("kill @e[type=armor_stand,x=23,y=133,z=138,distance=..3]");
            c.server().command("fill 21 123 123 30 129 131 minecraft:air");
            c.server().command("fill 18 131 134 26 136 142 minecraft:air");
            c.server().command("forceload remove 18 123 30 142");
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /** An old Lever Aura file with a "cps" (no "cooldownMs") loads as a cooldown of 1000 / cps ms, clamped to 50..1000. */
    static void leverMigrate(Session c) throws Exception {
        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.field(LEVER_CONFIG, "CONFIG_PATH"));
        byte[] old = java.nio.file.Files.exists(file) ? java.nio.file.Files.readAllBytes(file) : null;
        try {
            int[][] cases = {{4, 250}, {10, 100}, {20, 50}, {2, 500}, {1, 1000}, {50, 50}};
            for (int[] cs : cases) {
                java.nio.file.Files.createDirectories(file.getParent());
                java.nio.file.Files.writeString(file, "{\"cps\": " + cs[0] + "}");
                c.onClient(mc -> Mod.staticCall(LEVER_CONFIG, "load"));
                int got = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(LEVER_CONFIG), "getCooldownMs"));
                c.note("old cps " + cs[0] + " -> cooldown " + got + " ms (expected " + cs[1] + ")");
                c.check(got == cs[1], "cps " + cs[0] + " migrated to " + got + " ms, expected " + cs[1]);
            }
            java.nio.file.Files.writeString(file, "{\"cps\": 4, \"cooldownMs\": 300}");
            c.onClient(mc -> Mod.staticCall(LEVER_CONFIG, "load"));
            int kept = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(LEVER_CONFIG), "getCooldownMs"));
            c.check(kept == 300, "a file with cooldownMs 300 loaded as " + kept);
            java.nio.file.Files.writeString(file, "{}");
            c.onClient(mc -> Mod.staticCall(LEVER_CONFIG, "load"));
            int def = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(LEVER_CONFIG), "getCooldownMs"));
            c.check(def == 50, "a file with no cooldown loaded as " + def + " ms, the default is 50");
        } finally {
            if (old != null) {
                java.nio.file.Files.write(file, old);
            } else {
                java.nio.file.Files.deleteIfExists(file);
            }
            c.onClient(mc -> Mod.staticCall(LEVER_CONFIG, "load"));
        }
    }

    // ---------------------------------------------------------------------------------------------------- Simon Says

    static void simonAuto(Session c, float yaw, int seed) throws Exception {
        simonAuto(c, yaw, seed, false);
    }

    /** {@code only}: Auto Simon Says alone (2026-11-09): the solver, number overlay, party tracker and the Simon Says switch OFF. */
    static void simonAuto(Session c, float yaw, int seed, boolean only) throws Exception {
        simonAuto(c, yaw, seed, only, 0);
    }

    /** {@code freezeMs} above 0: the client thread sleeps that long as rounds 2 and 3 begin their reveal. */
    static void simonAuto(Session c, float yaw, int seed, boolean only, int freezeMs) throws Exception {
        String cfg = SimonSaysCases.CONFIG;
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState.getFloor()==F7",
                    mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            undo.add(c.onClient(mc -> Mod.with(cfg, "SolverEnabled", !only)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "NumberOverlay", !only)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "PartyProgressTrackerEnabled", !only)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "AutoRestartEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "AutoStartEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "TriggerBotEnabled", false)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "AutoSolveRotate", false)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "AutoSimonSaysEnabled", true))); // the master switch (1a4e48f60)
            undo.add(c.onClient(mc -> Mod.with(cfg, "AutoSolveEnabled", true)));
            c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", seed);
            SimonSaysCases.tpToDevice(c);
            c.waitUntil("the client to have the device wall and start button", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(SimonSaysCases.START).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.ctx().waitTicks(5);
            undo.add(c.onClient(mc -> Mod.with(cfg, "Enabled", !only)));
            c.waitUntil("the mod to be at the device", mc -> (Boolean) Mod.field(SimonSaysCases.FEATURE, "wasActive"), 200);
            c.ctx().waitTicks(5);
            SimonSaysCases.click(c, SimonSaysCases.START);
            c.waitUntil("the device to start (Hx)", mc -> !"IDLE".equals(SimonSaysCases.state(c).get("phase").getAsString()), 60);
            // Now face the way the case is about (server tp, so no rotation of the harness's own is ever sent).
            c.hx().call("dungeon.tp", "x", 107.5, "y", 120.4, "z", 93.5, "yaw", yaw, "pitch", 0f);
            c.waitUntil("the client facing " + yaw, mc -> Math.abs(Mth.wrapDegrees(mc.player.getYRot() - yaw)) < 0.01f, 40);
            c.ctx().waitTicks(2);
            float[] cam = start(c);
            boolean[] done = {false};
            try {
                for (int round = 2; freezeMs > 0 && round <= 3; round++) {
                    int r = round;
                    c.waitUntil("round " + r + "'s reveal to begin (Hx)", mc -> {
                        JsonObject st = SimonSaysCases.state(c);
                        return st.get("round").getAsInt() == r && "REVEAL".equals(st.get("phase").getAsString());
                    }, 600);
                    long t0 = System.nanoTime();
                    c.ctx().runOnClient(mc -> {
                        try {
                            Thread.sleep(freezeMs);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    });
                    JsonObject after = SimonSaysCases.state(c);
                    c.note(String.format(Locale.ROOT, "froze the client %d ms at round %d's reveal; the server is now at %s round %d",
                            (System.nanoTime() - t0) / 1_000_000, r, after.get("phase").getAsString(), after.get("round").getAsInt()));
                    // The freeze must have covered the whole reveal, or this case proves nothing.
                    c.check(after.get("round").getAsInt() > r || !"REVEAL".equals(after.get("phase").getAsString()),
                            "the freeze ended inside round " + r + "'s reveal: " + after);
                }
                c.waitUntil("ss.completed (Hx) with Auto Solve playing", mc -> {
                    track(mc, cam);
                    return !c.events("ss.completed").isEmpty();
                }, 1200);
                done[0] = true;
            } finally {
                JsonObject st = SimonSaysCases.state(c);
                c.note(String.format(Locale.ROOT, "yaw %.0f: completed %s, state %s, server presses %d, breaks %d", yaw, done[0],
                        st, c.events("ss.press").size(), c.events("ss.broke").size()));
            }
            c.check(c.events("ss.broke").isEmpty(), "the device broke: " + c.events("ss.broke"));
            c.onClient(mc -> {
                Mod.set(cfg, "setAutoSolveEnabled", false);
                return null;
            });
            finish(c, cam, "simon auto solve yaw " + yaw);
        } finally {
            c.hx().call("boss.ss.clear");
            c.onClient(mc -> {
                restore(undo);
                return null;
            });
            c.hx().sidebarClear();
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    // ---------------------------------------------------------------------------------------------------- helpers

    /** {body yaw, body pitch, camera yaw, camera pitch, worst camera deviation}. */
    static float[] start(Session c) {
        return c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot(),
                mc.player.getViewYRot(1f), mc.player.getViewXRot(1f), 0f});
    }

    static void track(net.minecraft.client.Minecraft mc, float[] cam) {
        if (mc.player == null) {
            return;
        }
        float d = Math.max(Math.abs(Mth.wrapDegrees(mc.player.getViewYRot(1f) - cam[2])),
                Math.abs(mc.player.getViewXRot(1f) - cam[3]));
        cam[4] = Math.max(cam[4], d);
    }

    /** A few ticks after the last action: the camera never moved and the body is back where it was. */
    static void finish(Session c, float[] cam, String what) {
        for (int i = 0; i < 6; i++) {
            c.ctx().waitTick();
            c.onClient(mc -> {
                track(mc, cam);
                return null;
            });
        }
        float[] end = c.onClient(mc -> new float[]{mc.player.getYRot(), mc.player.getXRot()});
        c.note(String.format(Locale.ROOT, "%s: camera moved at most %.3f deg; body yaw %.2f pitch %.2f (was %.2f, %.2f)",
                what, cam[4], Mth.wrapDegrees(end[0]), end[1], Mth.wrapDegrees(cam[0]), cam[1]));
        c.check(cam[4] < 0.01f, what + ": the camera moved " + cam[4] + " degrees - only the body may turn");
        c.check(Math.abs(Mth.wrapDegrees(end[0] - cam[0])) < 0.01f && Math.abs(end[1] - cam[1]) < 0.01f,
                what + ": the body was not given back: yaw " + end[0] + " pitch " + end[1]);
    }

    static void restore(List<AutoCloseable> undo) {
        for (int i = undo.size() - 1; i >= 0; i--) {
            try {
                undo.get(i).close();
            } catch (Exception e) {
                System.out.println("[aura-turn] restore failed: " + e);
            }
        }
    }
}
