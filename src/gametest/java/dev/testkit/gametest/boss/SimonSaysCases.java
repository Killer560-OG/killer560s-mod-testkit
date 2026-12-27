package dev.testkit.gametest.boss;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * P3 Simon Says on both device layouts (killer560, 2026-10-06: Hypixel's update cuts the device from 5 rounds to 4),
 * against {@code boss.ss.*} (hx/boss/HxSimonSays). The test plays the device by hand - start button, then each
 * round's steps in the server's order - while the mod's Simon Says runs with Auto Restart SS and Announce Progress on.
 *
 * <p>What is judged, from the SERVER's record where it can be: the device completes; the start button is pressed
 * exactly once (a second press after completion is Auto Restart "restarting" a device that had simply finished - the
 * pre-update mod's reading of a 4-round device); the mod's announce says "SS n/N" with the device's own N; and, on a
 * jar that has it, {@code TerminalLayouts.simonRounds()} learned the count from the device. Each round the mod's own
 * {@code clickInOrder} must hold that round's steps before the test clicks, so a fake the mod cannot read fails
 * loudly instead of passing vacuously.
 */
final class SimonSaysCases {

    static final String FEATURE = "simonsays.SimonSaysFeature";
    static final String CONFIG = "simonsays.SimonSaysConfig";
    static final String LAYOUTS = "terminals.TerminalLayouts";
    static final BlockPos START = new BlockPos(110, 121, 91);

    private SimonSaysCases() {
    }

    static void register(Session s) {
        // The test turns to each button before clicking (click()), so GrimAC has nothing to object to.
        s.test("501-boss-ss-old-5rounds", c -> play(c, 5, true, 11));
        s.test("502-boss-ss-new-4rounds", c -> play(c, 4, true, 12));
        // No "completed a device!" line: the mod must settle on 4 from the device staying dark.
        s.test("503-boss-ss-new-4rounds-noline", c -> play(c, 4, false, 13));
        // 1123: a teammate finishes the device while this player clicks nothing; the grid going blank is NOT a break.
        s.test("1123-boss-ss-teammate-done-no-broke", c -> broke(c, true));
        // A real break (lit lantern, then blank with no completed line) is still announced.
        s.test("1123-boss-ss-real-break-announced", c -> broke(c, false));
        // audit-smallfix-1210: during Storm a lantern lighting and going dark is no break, and nothing restarts.
        s.test("1210-boss-ss-storm-no-broke", SimonSaysCases::stormNoBroke);
        // 1213: after the 4th click of a 4-round device the camera never goes back to the first button, though the
        // "completed a device!" line is still on its way; the second case lands a use in every tick of that window.
        if (Mod.isCheat()) {
            s.test("1213-ss-done-look", c -> doneLook(c, false, 14));
            s.test("1213-same-ss-done-use", c -> doneLook(c, true, 15));
        }
    }
    /** His 12-10 run: at the device during Storm, a lantern lit and went dark. After Goldor's line the same is a break again. */
    static void stormNoBroke(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState.getFloor()==F7",
                    mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "SolverEnabled", true)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AutoRestartEnabled", true)));
            c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", 15);
            tpToDevice(c);
            c.waitUntil("the client to have the device wall and start button", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(START).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.hx().chat("[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!");
            c.hx().chat("[BOSS] Storm: Pathetic Maxor, just like expected.");
            c.ctx().waitTicks(5);
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "Enabled", true)));
            c.waitUntil("the mod to be at the device", mc -> (Boolean) Mod.field(FEATURE, "wasActive"), 200);
            // Past the tracker's 20-tick position fallback, which says P3 during Storm.
            c.ctx().waitTicks(30);
            long mark = LogTap.mark();
            int startsBefore = state(c).get("starts").getAsInt();
            c.server().command("setblock 111 120 92 minecraft:sea_lantern");
            c.ctx().waitTicks(10);
            c.server().command("setblock 111 120 92 minecraft:obsidian");
            c.ctx().waitTicks(100);
            long lines = ClickGuardCases.chatLines(mark, "Device broke");
            int starts = state(c).get("starts").getAsInt() - startsBefore;
            c.note("during Storm: 'Device broke' lines " + lines + ", start button presses " + starts);
            c.check(lines == 0, "the mod said 'Device broke' during Storm (" + lines + ")");
            c.check(starts == 0, "Auto Restart SS pressed the start button during Storm (" + starts + ")");

            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AutoRestartEnabled", false)));
            c.hx().chat("[BOSS] Goldor: Who dares trespass into my domain?");
            c.ctx().waitTicks(10);
            long after = LogTap.mark();
            c.server().command("setblock 111 120 92 minecraft:sea_lantern");
            c.waitUntil("the break check to arm in P3", mc -> (Boolean) Mod.field(FEATURE, "breakArmed"), 60);
            c.server().command("setblock 111 120 92 minecraft:obsidian");
            c.ctx().waitTicks(70);
            long p3 = ClickGuardCases.chatLines(after, "Device broke");
            c.note("after Goldor's line: 'Device broke' lines " + p3);
            c.check(p3 == 1, "a real break in P3 announced " + p3 + " time(s), expected 1");
        } finally {
            c.hx().call("boss.ss.clear");
            c.onClient(mc -> {
                Mod.staticCall("fastleap.Floor7Tracker", "onWorldChange");
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[boss] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().sidebar("SKYBLOCK", "Hub");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }


    static void doneLook(Session c, boolean use, int seed) throws Exception {
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        HxKit.Settings on = new HxKit.Settings(c)
                .custom(() -> Mod.staticCall("util.SkyblockGate", "setEnabled", false),
                        () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas))
                .with(CONFIG, "SolverEnabled", true).with(CONFIG, "AutoRestartEnabled", false)
                .with(CONFIG, "AutoStartEnabled", false).with(CONFIG, "TriggerBotEnabled", false)
                .with(CONFIG, "AutoSimonSaysEnabled", true).with(CONFIG, "AutoSolveEnabled", false)
                .with(CONFIG, "AutoSolveRotate", true).with(CONFIG, "AutoSolveStim", true);
        try (on) {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.onClient(mc -> {
                Mod.set(CONFIG, "setEnabled", false);
                Mod.staticCall(LAYOUTS, "resetSeen");
                return null;
            });
            c.hx().call("boss.ss.build", "rounds", 4, "line", false, "seed", seed);
            tpToDevice(c);
            c.waitUntil("the client to have the device", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(START).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.ctx().waitTicks(5);
            c.onClient(mc -> {
                Mod.set(CONFIG, "setEnabled", true);
                return null;
            });
            c.waitUntil("Simon Says at the device", mc -> (Boolean) Mod.field(FEATURE, "wasActive"), 200);
            // Idle look only runs after Goldor's line.
            c.hx().chat("[BOSS] Goldor: Who dares trespass into my domain?");
            c.waitUntil("the mod to see Goldor's line", mc -> (Boolean) Mod.field(FEATURE, "goldorLineSeenThisPhase"), 60);
            if (use) {
                c.server().command("item replace entity @a weapon.mainhand with minecraft:stick");
            }
            long since = c.hx().head();
            click(c, START);
            c.waitUntil("the device to start (Hx)", mc -> !"IDLE".equals(state(c).get("phase").getAsString()), 60);
            c.onClient(mc -> {
                Mod.set(CONFIG, "setAutoSolveEnabled", true);
                return null;
            });
            c.waitUntil("the mod to book the 4th round's last click",
                    mc -> (Boolean) Mod.field(FEATURE, "roundVerdictPending"), 1600);
            float[] from = c.onClient(mc -> new float[] {mc.player.getYRot(), mc.player.getXRot()});
            double moved = 0;
            for (int t = 0; t < 80; t++) {
                if (t == 30) {
                    c.hx().chat("p3wr completed a device! (3/7) (5.66s | 5.66s)");
                }
                if (use) {
                    c.ctx().runOnClient(mc -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
                }
                c.ctx().waitTick();
                float[] now = c.onClient(mc -> new float[] {mc.player.getYRot(), mc.player.getXRot()});
                moved = Math.max(moved, Math.max(Math.abs(now[0] - from[0]), Math.abs(now[1] - from[1])));
            }
            int uses = c.hx().events(since, "use_block").size();
            int items = c.hx().events(since, "use_item").size();
            String record = "look moved " + String.format("%.3f", moved) + " deg in the 80 ticks after the 4th click, "
                    + "server use_block " + uses + " (1 by the test), use_item " + items + ", completed "
                    + c.events("ss.completed").size() + ", breaks " + c.events("ss.broke").size();
            c.note(record);
            System.out.println("[1213-ss] " + record);
            c.check(!c.events("ss.completed").isEmpty(), "the device did not complete");
            c.check(c.events("ss.broke").isEmpty(), "the device broke: " + c.events("ss.broke"));
            c.check(uses == 11, uses + " use_block packets, expected exactly 11 (10 presses + the start press)");
            c.check(!use || items >= 60, "only " + items + " use_item packets landed in the window");
            c.check(moved < 0.05, "the camera moved " + moved + " degrees after the device was finished");
            c.check(!(Boolean) c.onClient(mc -> Mod.field(FEATURE, "roundVerdictPending")), "verdict still pending");
        } finally {
            c.onClient(mc -> {
                Mod.set(CONFIG, "setEnabled", false);
                return null;
            });
            if (use) {
                // A held item stops a later case's sneak-click from pressing its button.
                c.server().command("item replace entity @a weapon.mainhand with minecraft:air");
            }
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(5);
            c.hx().call("boss.ss.clear");
            c.hx().sidebarClear();
        }
    }

    /** Lights one lantern (the mod arms its break check), optionally sends a teammate's completed line, blanks the grid and counts "Device broke." chat. */
    static void broke(Session c, boolean teammateDone) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState.getFloor()==F7",
                    mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "SolverEnabled", true)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AutoRestartEnabled", false)));
            c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", 14);
            tpToDevice(c);
            c.waitUntil("the client to have the device wall and start button", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(START).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.ctx().waitTicks(5);
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "Enabled", true)));
            c.waitUntil("the mod to be at the device", mc -> (Boolean) Mod.field(FEATURE, "wasActive"), 200);
            c.ctx().waitTicks(5);
            long mark = LogTap.mark();
            c.server().command("setblock 111 120 92 minecraft:sea_lantern");
            c.waitUntil("the mod to arm its break check (a lantern lit)", mc -> (Boolean) Mod.field(FEATURE, "breakArmed"), 60);
            if (teammateDone) {
                c.hx().chat("p3wr completed a device! (3/7) (5.66s | 5.66s)");
                c.ctx().waitTicks(3);
            }
            c.server().command("setblock 111 120 92 minecraft:obsidian");
            // The mod's break window is 30 ticks; leave it twice that.
            c.ctx().waitTicks(70);
            long lines = ClickGuardCases.chatLines(mark, "Device broke");
            c.note("teammate done " + teammateDone + ": 'Device broke' chat lines " + lines);
            c.check(lines == (teammateDone ? 0 : 1), teammateDone
                    ? "a teammate completed the device and the mod still said 'Device broke.' (" + lines + ")"
                    : "a real break (lit lantern then blank, no completed line) announced " + lines + " time(s), expected 1");
        } finally {
            c.hx().call("boss.ss.clear");
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[boss] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    static JsonObject state(Session c) {
        return c.hx().call("boss.ss.state").getAsJsonObject();
    }

    static void play(Session c, int rounds, boolean line, int seed) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState.getFloor()==F7",
                    mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            boolean hasLayouts = c.onClient(mc -> {
                try {
                    Mod.staticCall(LAYOUTS, "resetSeen");
                    return true;
                } catch (AssertionError e) {
                    return false;
                }
            });
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "SolverEnabled", true)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AutoSimonSaysEnabled", true))); // the master switch (1a4e48f60)
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AutoRestartEnabled", true)));
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "AnnounceProgress", true)));
            boolean restartOn = c.onClient(mc -> (Boolean) Mod.get(CONFIG, "isAutoRestartEnabled"));

            c.hx().call("boss.ss.build", "rounds", rounds, "line", line, "seed", seed);
            tpToDevice(c);
            // Switch Simon Says on only once the client HAS the device: before its chunk arrives the lantern wall
            // reads as air, which the mod's break check takes for a lit lantern, and 30 ticks later it "restarts"
            // a device nobody started (seen on the first run of this case).
            c.waitUntil("the client to have the device wall and start button", mc ->
                    mc.level.getBlockState(new BlockPos(111, 120, 92)).is(net.minecraft.world.level.block.Blocks.OBSIDIAN)
                            && mc.level.getBlockState(START).is(net.minecraft.world.level.block.Blocks.STONE_BUTTON), 200);
            c.ctx().waitTicks(5);
            undo.add(c.onClient(mc -> Mod.with(CONFIG, "Enabled", true)));
            c.waitUntil("the mod to be at the device (SimonSaysFeature.wasActive)",
                    mc -> (Boolean) Mod.field(FEATURE, "wasActive"), 200);
            c.ctx().waitTicks(5);
            click(c, START);
            c.waitUntil("the device to start (Hx)", mc -> !"IDLE".equals(state(c).get("phase").getAsString()), 60);

            for (int r = 1; r <= rounds; r++) {
                final int round = r;
                c.waitUntil("round " + r + " buttons (Hx)", mc -> {
                    JsonObject st = state(c);
                    return "INPUT".equals(st.get("phase").getAsString()) && st.get("round").getAsInt() == round;
                }, 400);
                // Past the mod's reveal settle (10 ticks) before the first click, as a person would be.
                c.ctx().waitTicks(14);
                int seen = c.onClient(mc -> ((List<?>) Mod.field(FEATURE, "clickInOrder")).size());
                c.check(seen == r, "round " + r + ": the mod read " + seen + " step(s) from the reveal, expected " + r);
                JsonArray seq = state(c).getAsJsonArray("sequence");
                for (int k = 0; k < r; k++) {
                    JsonArray xyz = seq.get(k).getAsJsonArray();
                    BlockPos lantern = new BlockPos(xyz.get(0).getAsInt(), xyz.get(1).getAsInt(), xyz.get(2).getAsInt());
                    click(c, lantern.west());
                    c.ctx().waitTicks(4);
                }
            }
            c.waitUntil("ss.completed (Hx)", mc -> !c.events("ss.completed").isEmpty(), 60);
            // Long enough for the mod's verdict timeout (100 ticks), its break window (30) and a restart burst.
            c.ctx().waitTicks(160);

            JsonObject st = state(c);
            int starts = st.get("starts").getAsInt();
            int broke = c.events("ss.broke").size();
            List<String> announces = new ArrayList<>();
            for (String cmd : c.commands()) {
                if (cmd.startsWith("pc SS ")) {
                    announces.add(cmd.substring(3));
                }
            }
            String facts = rounds + "-round device, line " + (line ? "on" : "off") + ": completed, start presses "
                    + starts + " (Auto Restart " + (restartOn ? "on" : "OFF") + "), breaks " + broke + ", announces "
                    + announces;
            c.note(facts);
            c.check(broke == 0, "the device broke: " + c.events("ss.broke"));
            c.check(starts == 1, "the start button was pressed " + starts + " times - Auto Restart restarted a "
                    + "device that had finished");
            // The last round's announce must carry the device's own total (the mod holds round 4's until it knows).
            String last = rounds + "/" + rounds;
            c.check(!announces.isEmpty() && announces.get(announces.size() - 1).equals("SS " + last),
                    "the last announce should be 'SS " + last + "', got " + announces);
            if (hasLayouts) {
                int learned = c.onClient(mc -> (Integer) Mod.staticCall(LAYOUTS, "simonRounds"));
                boolean seenIt = c.onClient(mc -> (Boolean) Mod.staticCall(LAYOUTS, "simonRoundsSeen"));
                boolean pending = c.onClient(mc -> (Boolean) Mod.field(FEATURE, "roundVerdictPending"));
                c.note("TerminalLayouts.simonRounds() = " + learned + " (seen " + seenIt + "), verdict pending " + pending);
                c.check(seenIt && learned == rounds, "the mod learned " + learned + " rounds (seen " + seenIt
                        + ") from a " + rounds + "-round device");
                c.check(!pending, "a round verdict is still pending 160 ticks after the device completed");
            } else {
                c.note("jar has no " + LAYOUTS + "; round-count learning not checked");
            }
        } finally {
            c.hx().call("boss.ss.clear");
            c.onClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[boss] restore failed: " + e);
                    }
                }
                return null;
            });
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        }
    }

    /** GrimAC's own world holds a real block at {@code pos} (-9 = no anticheat on this server; air, no chunk and no player are not). */
    static boolean grimHolds(Session c, BlockPos pos) {
        int id = c.hx().call("boss.grim.block", "x", pos.getX(), "y", pos.getY(), "z", pos.getZ()).getAsInt();
        return id > 0 || id == -9;
    }

    /**
     * Arrive at the device standing still on the floor, with the client and the anticheat agreeing on it. The anticheat
     * takes a chunk in only when the client answers the transaction after it, and a body that falls while either side
     * lacks the floor (or that is teleported mid-fall) disagrees on its speed: GroundSpoof, NoFall and Simulation offsets
     * equal to the fall speed (flake-ss-grimsim-1121; 786 also drew AirLiquidPlace). So: server-set flight first (GrimAC
     * does not simulate a flying player), hover just on the floor until the client has the chunk, both worlds hold the
     * floor and both read the body at rest there, then flight off: the first fall tick lands on the floor at once.
     */
    static void tpToDevice(Session c) {
        arriveAt(c, 107.5, 120.0, 93.5, -90f, 0f);
    }

    /** {@link #tpToDevice}'s arrival at any spot where the body rests at y (a full block below, or a lower shape such as 124.375). */
    static void arriveAt(Session c, double x, double y, double z, float yaw, float pitch) {
        BlockPos floor = BlockPos.containing(x, y - 0.01, z);
        c.hx().call("dungeon.fly", "on", true);
        c.hx().call("dungeon.tp", "x", x, "y", y, "z", z, "yaw", yaw, "pitch", pitch);
        int[] still = {0, 0};
        String[] last = {""};
        // A client still on the ground from before the teleport drops the flight itself (vanilla's aiStep), so standing
        // on the floor counts as at rest too; one that lost it in the air gets it back.
        waitArrival(c, last, "the client and GrimAC to hold the floor with him at rest on it", mc -> {
            var p = mc.player;
            JsonObject g = c.hx().call("boss.grim.state").getAsJsonObject();
            boolean fly = p.getAbilities().flying;
            if (!fly && !p.onGround() && still[1]++ % 10 == 0) {
                c.hx().call("dungeon.fly", "on", true);
            }
            last[0] = sample(mc, g) + " grimHolds " + grimHolds(c, floor);
            boolean ok = mc.level.getChunkSource().hasChunk(floor.getX() >> 4, floor.getZ() >> 4) && !mc.level.getBlockState(floor).isAir()
                    && grimHolds(c, floor) && Math.abs(p.getY() - y) < 1e-6
                    && (fly ? Math.abs(p.getDeltaMovement().y) < 1e-6 : p.onGround())
                    && (!g.get("grim").getAsBoolean() || Math.abs(g.get("y").getAsDouble() - y) < 1e-6
                            && (g.get("flying").getAsBoolean() || g.get("onGround").getAsBoolean()));
            return (still[0] = ok ? still[0] + 1 : 0) >= 3;
        });
        System.out.println("[" + c.name() + "] arrive hover " + last[0]);
        c.hx().call("dungeon.fly", "on", false);
        still[0] = 0;
        waitArrival(c, last, "the client and GrimAC to read him standing on the floor", mc -> {
            var p = mc.player;
            JsonObject g = c.hx().call("boss.grim.state").getAsJsonObject();
            last[0] = sample(mc, g);
            boolean ok = !p.getAbilities().flying && p.onGround() && Math.abs(p.getY() - y) < 1e-6
                    && (!g.get("grim").getAsBoolean() || !g.get("flying").getAsBoolean() && g.get("onGround").getAsBoolean()
                            && Math.abs(g.get("y").getAsDouble() - y) < 1e-6);
            return (still[0] = ok ? still[0] + 1 : 0) >= 3;
        });
        System.out.println("[" + c.name() + "] arrive landed " + last[0]);
    }

    /** {@link Session#waitUntil} for 400 ticks that names the last client/GrimAC sample when it times out. */
    private static void waitArrival(Session c, String[] last, String what, java.util.function.Predicate<net.minecraft.client.Minecraft> ok) {
        try {
            c.waitUntil(what, ok, 400);
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + " (last: " + last[0] + ")", e);
        }
    }

    /** One arrival sample: the client's y, vertical speed, ground, flight and chunk, and where GrimAC holds the player. */
    static String sample(net.minecraft.client.Minecraft mc, JsonObject grim) {
        var p = mc.player;
        return "client y " + String.format("%.5f", p.getY()) + " dy " + String.format("%.6f", p.getDeltaMovement().y)
                + " ground " + p.onGround() + " fly " + p.getAbilities().flying
                + " chunk " + mc.level.getChunkSource().hasChunk(p.getBlockX() >> 4, p.getBlockZ() >> 4) + " | grim " + grim;
    }

    /**
     * A hand right click on {@code pos}: turn to the button first (GrimAC cancels a use the look does not reach -
     * RotationPlace - which the first run of this case hit), let the rotation go out, then click the point the eye
     * ray hits on the block's shape (GrimAutoRoutesTests' form).
     */
    static void click(Session c, BlockPos pos) {
        // The client having the block is not enough: GrimAC's copy of the world lags it by a transaction, and a use on
        // what it still holds as air is cancelled and flagged (AirLiquidPlace; 786 flaked on that under load).
        c.waitUntil("GrimAC's world to hold the block at " + pos, mc -> grimHolds(c, pos), 200);
        c.note("GrimAC holds block state " + c.hx().call("boss.grim.block", "x", pos.getX(), "y", pos.getY(), "z", pos.getZ()).getAsInt()
                + " at " + pos.toShortString() + " before the click");
        c.ctx().runOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 target = aimPoint(mc, pos);
            Vec3 d = target.subtract(eye);
            float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        });
        c.ctx().waitTicks(2);
        c.ctx().runOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 target = aimPoint(mc, pos);
            var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
            BlockHitResult hit = shape.isEmpty() ? null
                    : shape.clip(eye, eye.add(target.subtract(eye).normalize().scale(eye.distanceTo(target) + 1.5)), pos);
            if (hit == null) {
                hit = new BlockHitResult(target, Direction.WEST, pos, false);
            }
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
        });
    }

    /** The center of the block's shape (a button is a small box against the wall), else the block center. */
    static Vec3 aimPoint(net.minecraft.client.Minecraft mc, BlockPos pos) {
        var shape = mc.level.getBlockState(pos).getShape(mc.level, pos);
        return shape.isEmpty() ? Vec3.atCenterOf(pos) : shape.bounds().getCenter().add(pos.getX(), pos.getY(), pos.getZ());
    }
}
