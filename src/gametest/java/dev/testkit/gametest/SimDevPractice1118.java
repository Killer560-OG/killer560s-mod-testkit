package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;

import dev.testkit.compat.McCompat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.until;
import static dev.testkit.gametest.SimBossTests.useBlock;
import static dev.testkit.gametest.SimBossTests.waitChat;

/**
 * {@code 1118-sim-devpractice} (simdevpractice-1118, killer560 2026-11-18: "a practice option for the sim boss for ss and i4 ...
 * a button besides you that you press to restart the dev"). Simon Says: started from the chooser's button, a clean run reads
 * 0 misses and 10 clicks, a run with two wrong presses reads 2 misses, the Restart button mid-attempt puts the device and the
 * timer back, the personal best is saved and survives a reload. The Target device (i4): arrows put in the lit targets, one
 * deliberate miss, a restart mid-attempt. Every number is asserted against what the device did (state, blocks, chat).
 */
final class SimDevPractice1118 {

    static final String NAME = "1118-sim-devpractice";
    /** A wrong press whose re-show is the stray round 1 then round 2: Auto SS finishes with no second break. */
    static final String STRAY = "1213-sim-ss-stray";
    /** Auto SS with Auto Start on finishes the sim's device with no click from anyone, in practice and in a fight. */
    static final String AUTOSTART = "1214-sim-ss-autostart";
    /** Goldor's line heard away from the device and the grid first seen on walking up: Auto Start still presses. */
    static final String LATESTART = "1215-sim-ss-autostart-late";
    /** Auto SS finishes the practice three times while a second game adds runs to the record: every run is counted once. */
    static final String AUTORUNS = "1215-sim-ss-autoruns";
    /** The Restart button mid-attempt, then no start press: the blank device is a restart, never "Device BROKE". */
    static final String RESTART_NOBREAK = "1216-sim-ss-restart-nobreak";
    private static final String B = "com.killer560.hub.bosssim.";
    private static final String PRACTICE = B + "BossPractice";
    private static final String DEVICES = B + "BossDevices";
    private static final String SIM = B + "BossSim";
    private static final String FIGHT = B + "BossFight";
    private static final BlockPos SS_START = new BlockPos(110, 121, 91);

    private SimDevPractice1118() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        ss(ctx, f);
        SimBossTests.cleanup(ctx);
        i4(ctx, f);
    }

    private static Map<String, String> stats() {
        Map<String, String> m = new HashMap<>();
        for (String kv : String.valueOf(call(PRACTICE, "stats")).split(" ")) {
            int i = kv.indexOf('=');
            m.put(kv.substring(0, i), kv.substring(i + 1));
        }
        return m;
    }

    private static int num(String key) {
        return Integer.parseInt(stats().get(key));
    }

    private static boolean flag(String key) {
        return Boolean.parseBoolean(stats().get(key));
    }

    private static int[] buttonAt() {
        return (int[]) call(PRACTICE, "buttonAt");
    }

    private static void waitRunning(ClientGameTestContext ctx, int device) {
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        if (!until(ctx, "the practice built and running", mc -> !(Boolean) call(SIM, "isBuilding")
                && (Boolean) call(FIGHT, "running") && num("dev") == device, 2400)) {
            throw new AssertionError("practice " + device + " never started (" + call(PRACTICE, "stats") + ")");
        }
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 600);
        ctx.waitTicks(10);
    }

    private static int[][] buttonsAt() {
        return (int[][]) call(PRACTICE, "buttonsAt");
    }

    /** Every Restart button (simrestart-1201): a wall stone button on the client, facing as the owner asked, a label near, in reach. */
    private static void checkButton(ClientGameTestContext ctx, List<String> f, String what) {
        int[][] all = buttonsAt();
        boolean ss = what.equals("SS");
        expect(f, what + ": " + (ss ? "two" : "one") + " Restart button(s)", all.length, ss ? 2 : 1);
        for (int[] b : all) {
            BlockPos pos = new BlockPos(b[0], b[1], b[2]);
            Direction want = Direction.WEST;
            expect(f, what + ": button " + pos.toShortString() + " is a stone button on a wall facing " + want,
                    ctx.computeOnClient(mc -> {
                        var st = mc.level.getBlockState(pos);
                        return st.is(Blocks.STONE_BUTTON)
                                && st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE)
                                == net.minecraft.world.level.block.state.properties.AttachFace.WALL
                                && st.getValue(net.minecraft.world.level.block.HorizontalDirectionalBlock.FACING) == want
                                && mc.level.getBlockState(pos.relative(want.getOpposite())).isSolid();
                    }), true);
            double d = ctx.computeOnClient(mc -> mc.player.getEyePosition().distanceTo(net.minecraft.world.phys.Vec3.atCenterOf(pos)));
            expect(f, what + ": the button is within reach (" + String.format(Locale.ROOT, "%.1f", d) + ")", d < (ss ? 6.0 : 3.5), true);
        }
        if (ss) {
            // both sit on the west face of an emerald block (the two stacked emerald blocks at x 111, z 96), as the start button does
            for (int[] b : all) {
                expect(f, what + ": the block behind " + b[1] + " is emerald",
                        ctx.computeOnClient(mc -> mc.level.getBlockState(new BlockPos(b[0] + 1, b[1], b[2])).is(Blocks.EMERALD_BLOCK)), true);
            }
        }
        BlockPos near = new BlockPos(all[0][0], all[0][1], all[0][2]);
        boolean label = ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(ArmorStand.class, new AABB(near).inflate(3.0)).stream()
                .anyMatch(s -> s.getCustomName() != null && s.getCustomName().getString().contains("Restart")));
        expect(f, what + ": a 'Restart' label floats over it", label, true);
        if (!ss) {
            // lowered: the label stand's feet are at or below the button's block (was 0.45 above it)
            double y = ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(ArmorStand.class, new AABB(near).inflate(3.0)).stream()
                    .filter(s -> s.getCustomName() != null && s.getCustomName().getString().contains("Restart")).findFirst().get().getY());
            expect(f, what + ": the label sits lower (" + y + " vs button " + near.getY() + ")", y - near.getY() < -0.5, true);
            expect(f, "i4: the button is at 65, 128, 35 on a stone brick one east of it", near.toShortString() + " "
                    + ctx.computeOnClient(mc -> mc.level.getBlockState(near.east()).is(Blocks.STONE_BRICKS)), "65, 128, 35 true");
        }
    }

    /** What a clip from an eye spot on the plate to {@code to} strikes. */
    private static BlockPos clip(ClientGameTestContext ctx, double ex, double ez, net.minecraft.world.phys.Vec3 to) {
        return ctx.computeOnClient(mc -> mc.level.clip(new net.minecraft.world.level.ClipContext(
                new net.minecraft.world.phys.Vec3(ex, 128.62, ez), to, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player)).getBlockPos());
    }

    /** From across the plate: every target is in sight past the Restart block, and the button can be aimed at. */
    private static void sightLines(ClientGameTestContext ctx, List<String> f) {
        int[] b = buttonAt();
        for (double ex : new double[]{63.3, 63.5, 63.7}) {
            for (double ez : new double[]{35.3, 35.5, 35.7}) {
                for (int i = 0; i < 9; i++) {
                    BlockPos t = new BlockPos(64 + 2 * (i % 3), 126 + 2 * (i / 3), 50);
                    BlockPos hit = clip(ctx, ex, ez, new net.minecraft.world.phys.Vec3(t.getX() + 0.5, t.getY() + 0.5, 50.05));
                    if (hit.getZ() < 45) {
                        f.add("i4: target " + t.toShortString() + " from " + ex + "," + ez + " is blocked at " + hit.toShortString());
                    }
                }
                expect(f, "i4: aiming at the button from " + ex + "," + ez + " strikes it", clip(ctx, ex, ez,
                        new net.minecraft.world.phys.Vec3(b[0] + 0.95, b[1] + 0.5, b[2] + 0.5)).equals(new BlockPos(b[0], b[1], b[2])), true);
            }
        }
    }

    private static int popups() {
        return (Integer) ModUnderTest.staticCall("com.killer560.hub.i4sensors.I4SensorsFeature", "solvedPopups", new Class<?>[]{}, new Object[]{});
    }

    /** His 12-15 settings: popup on, Bers Only off, not Berserk, P3 Status with its Device Done title, the Solver on. */
    private static void i4Settings(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                Class<?> cfg = Class.forName("com.killer560.hub.i4sensors.I4SensorsConfig");
                Object c = cfg.getMethod("getInstance").invoke(null);
                for (String s : new String[]{"setSolverEnabled", "setSolvedPopup"}) {
                    cfg.getMethod(s, boolean.class).invoke(c, true);
                }
                cfg.getMethod("setSolvedPopupBersOnly", boolean.class).invoke(c, false);
                p3Status(true);
                Class<?> cls = Class.forName("com.killer560.hub.dungeonclass.DungeonClass");
                Class.forName("com.killer560.hub.roomsim.SimClasses").getMethod("pick", cls)
                        .invoke(null, Enum.valueOf((Class) cls, "HEALER"));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void p3Status(boolean on) throws ReflectiveOperationException {
        Class<?> cfg = Class.forName("com.killer560.hub.p3status.P3StatusConfig");
        Object c = cfg.getMethod("getInstance").invoke(null);
        cfg.getMethod("setEnabled", boolean.class).invoke(c, on);
        cfg.getMethod("setDeviceDoneTitle", boolean.class).invoke(c, on);
    }

    /** The title on the HUD, formatting stripped. */
    private static String hudTitle(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object t = dev.testkit.gametest.mod.Mod.field(dev.testkit.compat.McCompat.hud(mc), "title");
            return t == null ? "" : net.minecraft.ChatFormatting.stripFormatting(((net.minecraft.network.chat.Component) t).getString());
        });
    }

    /** Puts a fake attempt into the client solvers, so a restart that really clears them is visible. */
    private static void fakeSolverState(ClientGameTestContext ctx, boolean ss) {
        ctx.runOnClient(mc -> {
            try {
                String cls = ss ? "com.killer560.hub.simonsays.SimonSaysFeature" : "com.killer560.hub.i4sensors.I4SolverFeature";
                var fld = Class.forName(cls).getDeclaredField(ss ? "clickInOrder" : "hits");
                fld.setAccessible(true);
                ((java.util.Collection<Object>) fld.get(null)).add(new BlockPos(1, 2, 3));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static int solverSize(ClientGameTestContext ctx, boolean ss) {
        return ctx.computeOnClient(mc -> {
            try {
                String cls = ss ? "com.killer560.hub.simonsays.SimonSaysFeature" : "com.killer560.hub.i4sensors.I4SolverFeature";
                var fld = Class.forName(cls).getDeclaredField(ss ? "clickInOrder" : "hits");
                fld.setAccessible(true);
                return ((java.util.Collection<?>) fld.get(null)).size();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** A picture for the owner (kept in the report's screenshots folder). */
    private static void shot(ClientGameTestContext ctx, String name) {
        java.nio.file.Path taken = ctx.takeScreenshot(dev.testkit.harness.Report.fileName(NAME + "-" + name));
        println(NAME, "picture " + name + " -> " + dev.testkit.harness.Report.screenshot(NAME + "-" + name, taken));
    }

    private static void pressRestart(ClientGameTestContext ctx) {
        pressRestart(ctx, 0);
    }

    private static void pressRestart(ClientGameTestContext ctx, int which) {
        int[] b = buttonsAt()[which];
        boolean ss = num("dev") == 1;
        useBlock(ctx, new BlockPos(b[0], b[1], b[2]), Direction.WEST);
        // Wait for the server to take the press (under load it came after a fixed 6 ticks, and the next step read the old run):
        // a restart clears the counts and the finish, and Simon Says' timer (i4 starts its next attempt at once).
        until(ctx, "the restart taken", mc -> {
            Map<String, String> s = stats();
            return "0".equals(s.get("clicks")) && "0".equals(s.get("shots")) && "false".equals(s.get("finished"))
                    && (!"1".equals(s.get("dev")) || "false".equals(s.get("started")));
        }, 100);
        ctx.waitTicks(2);
    }

    // ---- Simon Says ---------------------------------------------------------------------------------------------------

    /** Plays Simon Says to its completion; {@code wrongWindows} of the first input windows get one wrong press. */
    private static boolean playSs(ClientGameTestContext ctx, int wrongWindows) {
        useBlock(ctx, SS_START, Direction.EAST);
        int wrongLeft = wrongWindows;
        for (int guard = 0; guard < 40 && !flag("finished"); guard++) {
            if (!until(ctx, "SS input", mc -> (Boolean) call(DEVICES, "ssInput") || flag("finished"), 500) || flag("finished")) {
                break;
            }
            ctx.waitTicks(3);
            @SuppressWarnings("unchecked")
            List<int[]> seq = (List<int[]>) call(DEVICES, "ssSequence");
            if (wrongLeft > 0) {
                wrongLeft--;
                int[] right = seq.get(0);
                int y = right[1] == 120 ? 121 : 120;
                useBlock(ctx, new BlockPos(110, y, 92), Direction.EAST);
                ctx.waitTicks(4);
                continue;
            }
            for (int[] lantern : seq) {
                useBlock(ctx, new BlockPos(110, lantern[1], lantern[2]), Direction.EAST);
                ctx.waitTicks(3);
            }
        }
        ctx.waitTicks(3);
        return flag("finished");
    }

    static void strayRecover(ClientGameTestContext ctx, List<String> f) {
        String cfg = "simonsays.SimonSaysConfig";
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "true"},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", "false"}, {"AutoStartEnabled", "false"},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", "false"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
        });
        try {
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 1})));
            waitRunning(ctx, 1);
            int tried = 0;
            // Seeds whose first boolean is false: the stray round 1, at four different gaps before the round 2.
            for (long seed = 1; tried < 4; seed++) {
                if (new java.util.Random(seed).nextBoolean()) {
                    continue;
                }
                tried++;
                if (tried > 1) {
                    pressRestart(ctx);
                }
                long mark = LogTap.mark();
                useBlock(ctx, SS_START, Direction.EAST);
                until(ctx, "SS input", mc -> (Boolean) call(DEVICES, "ssInput"), 200);
                ctx.waitTicks(3);
                @SuppressWarnings("unchecked")
                List<int[]> seq = (List<int[]>) call(DEVICES, "ssSequence");
                int y = seq.get(0)[1] == 120 ? 121 : 120;
                long s = seed;
                ctx.runOnClient(mc -> ((java.util.Random) dev.testkit.gametest.mod.Mod.field("bosssim.BossDevices", "RNG")).setSeed(s));
                useBlock(ctx, new BlockPos(110, y, 92), Direction.EAST);
                ctx.waitTicks(4);
                ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set(cfg, "setAutoSolveEnabled", true));
                boolean done = until(ctx, "Auto SS finishing", mc -> flag("finished"), 1200);
                ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.set(cfg, "setAutoSolveEnabled", false));
                expect(f, "seed " + seed + ": Auto SS finished after the wrong press", done, true);
                expect(f, "seed " + seed + ": presses counted wrong (1 = only the forced one)", num("wrong"), 1);
                println(STRAY, "seed " + seed + " " + call(PRACTICE, "stats") + " log lines since: " + (LogTap.mark() - mark));
            }
        } finally {
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1213] restore failed: " + e);
                    }
                }
            });
        }
    }

    static void restartNoBreak(ClientGameTestContext ctx, List<String> f) {
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "false"},
                    {"AutoSolveEnabled", "false"}, {"AutoStartEnabled", "false"}, {"AutoRestartEnabled", "false"},
                    {"TriggerBotEnabled", "false"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with("simonsays.SimonSaysConfig", s[0], Boolean.parseBoolean(s[1])));
            }
        });
        try {
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 1})));
            waitRunning(ctx, 1);
            useBlock(ctx, SS_START, Direction.EAST);
            expect(f, "the show reached its input window", until(ctx, "SS input", mc -> (Boolean) call(DEVICES, "ssInput"), 300), true);
            expect(f, "the solver saw the show (break detection armed)", ctx.computeOnClient(mc -> breakArmed()), true);
            long mark = LogTap.mark();
            pressRestart(ctx);
            expect(f, "after Restart: device IDLE", call(DEVICES, "ssState"), "IDLE");
            ctx.waitTicks(60);
            List<String> broke = LogTap.since(mark).stream().filter(l -> l.contains("Device BROKE")).toList();
            println(RESTART_NOBREAK, "after Restart, 60 ticks with no start press: " + broke);
            expect(f, "no 'Device BROKE' after the Restart button", broke.isEmpty(), true);
        } finally {
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1216] restore failed: " + e);
                    }
                }
            });
        }
    }

    private static boolean breakArmed() {
        try {
            var fl = Class.forName("com.killer560.hub.simonsays.SimonSaysFeature").getDeclaredField("breakArmed");
            fl.setAccessible(true);
            return fl.getBoolean(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void autoStart(ClientGameTestContext ctx, List<String> f) {
        String cfg = "simonsays.SimonSaysConfig";
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "true"},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", "true"}, {"AutoStartEnabled", "true"},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", "true"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
        });
        try {
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 1})));
            waitRunning(ctx, 1);
            boolean done = until(ctx, "Auto SS finishing the practice", mc -> flag("finished"), 1200);
            expect(f, "practice: Auto Start and Auto Solve finished the device", done, true);
            expect(f, "practice: grid clicks counted (" + num("clicks") + ")", num("clicks") >= 9, true);
            // the three-press skip races its own first show and can cost one re-show
            expect(f, "practice: at most one wrong press (" + num("wrong") + ")", num("wrong") <= 1, true);
            expect(f, "practice: no 'Device BROKE'", LogTap.since(mark).stream().anyMatch(l -> l.contains("Device BROKE")), false);
            println(AUTOSTART, "practice " + call(PRACTICE, "stats"));
            checkButton(ctx, f, "SS");
            shot(ctx, "autostart-practice");
            SimBossTests.cleanup(ctx);

            long fight = LogTap.mark();
            ctx.runOnClient(mc -> mc.execute(() -> {
                try {
                    Class<?> start = Class.forName(FIGHT + "$Start");
                    ModUnderTest.staticCall(SIM, "start", new Class<?>[]{Minecraft.class, start, boolean.class},
                            new Object[]{mc, Enum.valueOf((Class) start, "S1"), true});
                } catch (ClassNotFoundException e) {
                    throw new AssertionError(e);
                }
            }));
            waitRunning(ctx, 0);
            SimBossTests.tp(ctx, 107.878, 120.0, 93.917, -90f, 0f);
            expect(f, "S1 fight: Auto SS finished the device", until(ctx, "Auto SS finishing in the fight",
                    mc -> "DONE".equals(call(DEVICES, "ssState")), 1200), true);
            expect(f, "S1 fight: no Restart button left at its spot", ctx.computeOnClient(mc ->
                    mc.level.getBlockState(new BlockPos(110, 121, 96)).is(Blocks.STONE_BUTTON)), false);
        } finally {
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1214] restore failed: " + e);
                    }
                }
            });
        }
    }

    /** The saved Simon Says run count, read from the file as a restart would. */
    private static int savedRuns(ClientGameTestContext ctx) {
        SharedFlush.flush();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PRACTICE, "reloadForTest", new Class<?>[]{}, new Object[]{}));
        com.google.gson.JsonObject d = (com.google.gson.JsonObject) dev.testkit.gametest.mod.Mod.field("bosssim.BossPractice", "data");
        return d != null && d.has("ss") && d.getAsJsonObject("ss").has("runs") ? d.getAsJsonObject("ss").get("runs").getAsInt() : 0;
    }

    /** What a second game on the PC does: adds {@code more} Simon Says runs to the record file itself. */
    private static void otherGameAdds(int more) {
        SharedFlush.flush();
        try {
            Object kind = dev.testkit.gametest.mod.Mod.field("shared.RecordCatalog", "SIM_DEVICE_PRACTICE");
            Object file = ModUnderTest.staticCall("com.killer560.hub.shared.SharedRecords", "file",
                    new Class<?>[]{kind.getClass()}, new Object[]{kind});
            java.nio.file.Path path = (java.nio.file.Path) file.getClass().getMethod("path").invoke(file);
            com.google.gson.JsonObject d = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(path)).getAsJsonObject();
            com.google.gson.JsonObject ss = d.getAsJsonObject("ss");
            ss.addProperty("runs", ss.get("runs").getAsInt() + more);
            java.nio.file.Files.writeString(path, d.toString());
        } catch (ReflectiveOperationException | java.io.IOException e) {
            throw new AssertionError(e);
        }
    }

    static void autoRuns(ClientGameTestContext ctx, List<String> f) {
        String cfg = "simonsays.SimonSaysConfig";
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "true"},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", "true"}, {"AutoStartEnabled", "true"},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", "false"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
        });
        try {
            int before = savedRuns(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 1})));
            waitRunning(ctx, 1);
            for (int run = 1; run <= 3; run++) {
                if (run > 1) {
                    pressRestart(ctx);
                    // Auto Start presses on Goldor's line only; after the Restart button the start is pressed by hand
                    if (!until(ctx, "Auto Start after Restart", mc -> flag("started") || !"IDLE".equals(call(DEVICES, "ssState")), 60)) {
                        useBlock(ctx, SS_START, Direction.EAST);
                    }
                }
                boolean done = until(ctx, "Auto SS finishing run " + run, mc -> flag("finished"), 1200);
                expect(f, "run " + run + ": Auto SS finished the device", done, true);
                expect(f, "run " + run + ": the automation clicked the grid (" + num("clicks") + ")", num("clicks") >= 9, true);
                println(AUTORUNS, "run " + run + " " + call(PRACTICE, "stats"));
                if (run == 1) {
                    expect(f, "the first run is on disk", savedRuns(ctx), before + 1);
                    otherGameAdds(5);
                } else {
                    SharedFlush.flush();
                }
            }
            expect(f, "three runs here and five from the other game, each counted once", savedRuns(ctx), before + 8);
        } finally {
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1215] restore failed: " + e);
                    }
                }
            });
        }
    }

    static void lateStart(ClientGameTestContext ctx, List<String> f) {
        String cfg = "simonsays.SimonSaysConfig";
        String ssf = "simonsays.SimonSaysFeature";
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "true"},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", "true"}, {"AutoStartEnabled", "true"},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", "true"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
            // A game that has not seen the device's grid yet (his first S1 after starting the game).
            dev.testkit.gametest.mod.Mod.setField(ssf, "wasGridReset", false);
        });
        try {
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> mc.execute(() -> {
                try {
                    Class<?> start = Class.forName(FIGHT + "$Start");
                    ModUnderTest.staticCall(SIM, "start", new Class<?>[]{Minecraft.class, start, boolean.class},
                            new Object[]{mc, Enum.valueOf((Class) start, "S1"), true});
                } catch (ClassNotFoundException e) {
                    throw new AssertionError(e);
                }
            }));
            waitRunning(ctx, 0);
            expect(f, "Goldor's opening line came", until(ctx, "Goldor's line", mc -> LogTap.since(mark).stream()
                    .anyMatch(l -> l.contains("Who dares trespass into my domain")), 200), true);
            ctx.waitTicks(60);
            double away = ctx.computeOnClient(mc -> Math.sqrt(mc.player.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(SS_START))));
            expect(f, "he waits out of the device's 30 blocks (" + away + ")", away > 30.0, true);
            expect(f, "the device is idle while he is away", call(DEVICES, "ssState"), "IDLE");
            expect(f, "Goldor's line armed Auto Start", ctx.computeOnClient(mc ->
                    dev.testkit.gametest.mod.Mod.field(ssf, "autoStartRunning")), true);
            SimBossTests.tp(ctx, 107.878, 120.0, 93.917, -90f, 0f);
            boolean started = until(ctx, "Auto Start pressing the start button", mc -> !"IDLE".equals(call(DEVICES, "ssState")), 100);
            expect(f, "Auto Start started the idle device once he stood at it (" + call(DEVICES, "describe") + ")", started, true);
            println(LATESTART, "started=" + started + " presses=" + ctx.computeOnClient(mc ->
                    dev.testkit.gametest.mod.Mod.field(ssf, "autoStartClicksSent")) + " " + call(DEVICES, "describe"));
            if (started) {
                expect(f, "Auto SS finished the device", until(ctx, "Auto SS finishing in the fight",
                        mc -> "DONE".equals(call(DEVICES, "ssState")), 1200), true);
            }
        } finally {
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1215] restore failed: " + e);
                    }
                }
            });
        }
    }

    private static void ss(ClientGameTestContext ctx, List<String> f) {
        // From the title screen through the chooser's own "Simon Says" button.
        ctx.runOnClient(mc -> {
            try {
                McCompat.setScreen(mc, (net.minecraft.client.gui.screens.Screen) Class.forName(B + "BossStartScreen")
                        .getConstructor(net.minecraft.client.gui.screens.Screen.class).newInstance((Object) null));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(3);
        expect(f, "the chooser has a Fourth Device (i4) button", ctx.computeOnClient(mc -> McCompat.screen(mc).children().stream()
                .anyMatch(c -> c instanceof net.minecraft.client.gui.components.AbstractWidget w
                        && w.getMessage().getString().equals("Fourth Device (i4)"))), true);
        String pressed = ctx.computeOnClient(mc -> {
            var sc = McCompat.screen(mc);
            for (var child : sc.children()) {
                if (child instanceof net.minecraft.client.gui.components.AbstractWidget w && w.getMessage().getString().equals("Simon Says")) {
                    var ev = new net.minecraft.client.input.MouseButtonEvent(w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0,
                            new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0));
                    sc.mouseClicked(ev, false);
                    if (McCompat.screen(mc) == sc) {
                        sc.mouseReleased(ev);
                    }
                    return "ok";
                }
            }
            return "no Simon Says button on " + sc;
        });
        expect(f, "the chooser's Simon Says button", pressed, "ok");
        waitRunning(ctx, 1);
        double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        expect(f, "SS practice: he stands at the device (" + String.format(Locale.ROOT, "%.1f %.1f %.1f", at[0], at[1], at[2]) + ")",
                Math.abs(at[0] - 107.9) < 3 && Math.abs(at[2] - 93.9) < 3, true);
        checkButton(ctx, f, "SS");
        ctx.runOnClient(mc -> mc.player.setXRot(35f));
        ctx.waitTicks(4);
        shot(ctx, "ss-start");
        expect(f, "SS practice: the device is armed (IDLE)", call(DEVICES, "ssState"), "IDLE");
        int best = Integer.MAX_VALUE;

        // 1. a clean run: 0 misses, 10 clicks (1+2+3+4), 4 round times
        long mark = LogTap.mark();
        boolean done = playSs(ctx, 0);
        expect(f, "SS clean run finished", done, true);
        expect(f, "SS clean run: device DONE", call(DEVICES, "ssState"), "DONE");
        expect(f, "SS clean run: 0 misses", num("wrong") + "/" + num("lastMisses"), "0/0");
        expect(f, "SS clean run: 10 clicks", num("clicks"), 10);
        expect(f, "SS clean run: 4 round times", num("rounds"), 4);
        int ms1 = num("lastMs");
        best = Math.min(best, ms1);
        expect(f, "SS clean run: a plausible time (" + ms1 + " ms, four shows alone take over 4 s)", ms1 > 4000 && ms1 < 120000, true);
        expect(f, "SS result line: the time " + String.format(Locale.ROOT, "%.2fs", ms1 / 1000.0),
                waitChat(ctx, mark, "Simon Says: " + String.format(Locale.ROOT, "%.2fs", ms1 / 1000.0), 40), true);
        expect(f, "SS result line: 0 misses and 10 clicks", waitChat(ctx, mark, "Misses: 0   Clicks: 10", 20), true);
        expect(f, "SS result line: round times", waitChat(ctx, mark, "Rounds: 1 ", 20), true);
        expect(f, "SS result line: personal best", waitChat(ctx, mark, "Personal best: ", 20), true);
        ctx.waitTicks(6);
        shot(ctx, "ss-result");
        SharedFlush.flush();
        expect(f, "SS personal best saved", call2(PRACTICE, 1), ms1);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PRACTICE, "reloadForTest", new Class<?>[]{}, new Object[]{}));
        expect(f, "SS personal best survives a reload", call2(PRACTICE, 1), ms1);

        // 2. the Restart button after a finished run: back to its start, timer at zero
        pressRestart(ctx);
        expect(f, "SS restart after a run: device IDLE", call(DEVICES, "ssState"), "IDLE");
        expect(f, "SS restart after a run: timer and counts cleared", stats().get("started") + " " + stats().get("clicks") + " " + stats().get("finished"),
                "false 0 false");

        // 3. two wrong presses: 2 misses, still finishes
        mark = LogTap.mark();
        done = playSs(ctx, 2);
        expect(f, "SS run with two wrong presses finished", done, true);
        expect(f, "SS two wrong presses: 2 misses", num("wrong") + "/" + num("lastMisses"), "2/2");
        expect(f, "SS two-miss result line", waitChat(ctx, mark, "Misses: 2", 40), true);
        best = Math.min(best, num("lastMs"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PRACTICE, "reloadForTest", new Class<?>[]{}, new Object[]{}));
        SharedFlush.flush();
        expect(f, "SS personal best is the fastest of the runs", call2(PRACTICE, 1), best);

        // 4. Restart mid-attempt: the device is back at its start and the next attempt times from zero
        pressRestart(ctx);
        useBlock(ctx, SS_START, Direction.EAST);
        until(ctx, "SS input", mc -> (Boolean) call(DEVICES, "ssInput"), 200);
        expect(f, "SS mid-attempt: the timer is running", flag("started"), true);
        fakeSolverState(ctx, true);
        expect(f, "SS: the solver holds progress before the restart", solverSize(ctx, true) > 0, true);
        pressRestart(ctx, 1);
        expect(f, "SS second button: the solver progress is wiped", solverSize(ctx, true) == 0, true);
        expect(f, "SS mid-attempt restart: device IDLE", call(DEVICES, "ssState"), "IDLE");
        expect(f, "SS mid-attempt restart: timer cleared (started=" + flag("started") + ")", flag("started"), false);
        expect(f, "SS mid-attempt restart: no input window left", call(DEVICES, "ssInput"), false);
        boolean redo = playSs(ctx, 0);
        expect(f, "SS after the restart finished again, timed from its own start (" + num("lastMs") + " ms)", redo && num("lastMs") < 120000, true);
        expect(f, "SS after the restart: 0 misses, 10 clicks", num("lastMisses") + "/" + num("clicks"), "0/10");
    }

    private static Object call2(String cls, int device) {
        return ModUnderTest.staticCall(cls, "pbMs", new Class<?>[]{int.class}, new Object[]{device});
    }

    // ---- the Target device (i4) ---------------------------------------------------------------------------------------

    private static void arrowAt(ClientGameTestContext ctx, double x, double y, double z) {
        command(ctx, String.format(Locale.ROOT, "summon minecraft:arrow %.2f %.2f %.2f {NoGravity:1b,Motion:[0d,0d,0d]}", x, y, z));
    }

    /** Puts an arrow in the lit target and waits for the device to count it. */
    private static boolean hitLit(ClientGameTestContext ctx, int hitsBefore) {
        if (!until(ctx, "a lit target", mc -> call(DEVICES, "litTarget") != null, 200)) {
            return false;
        }
        int[] t = (int[]) call(DEVICES, "litTarget");
        arrowAt(ctx, t[0] + 0.5, t[1] + 0.5, t[2] - 0.2);
        return until(ctx, "hit " + (hitsBefore + 1), mc -> num("arrowHits") > hitsBefore, 60);
    }

    private static void i4(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 4})));
        waitRunning(ctx, 4);
        double[] at = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        expect(f, "i4 practice: he stands on the plate (" + String.format(Locale.ROOT, "%.1f %.1f %.1f", at[0], at[1], at[2]) + ")",
                Math.abs(at[0] - 63.5) < 1.5 && Math.abs(at[2] - 35.5) < 1.5 && Math.abs(at[1] - 127) < 1.5, true);
        checkButton(ctx, f, "i4");
        sightLines(ctx, f);
        for (float yaw : new float[]{-63f, -90f}) { // his own view of the block, then square on the button
            ctx.runOnClient(mc -> {
                mc.player.setYRot(yaw);
                mc.player.setXRot(0f);
            });
            ctx.waitTicks(4);
            shot(ctx, "i4-button-yaw" + (int) -yaw);
        }
        ctx.runOnClient(mc -> mc.player.setYRot(0f));
        i4Settings(ctx);
        int popupsBefore = popups();
        ctx.runOnClient(mc -> mc.player.setXRot(10f));
        ctx.waitTicks(4);
        shot(ctx, "i4-start");

        // the device runs on its own once he is on the plate: the first target lights, the attempt is timed
        expect(f, "i4: the first target lit", until(ctx, "first target", mc -> call(DEVICES, "litTarget") != null, 200), true);
        expect(f, "i4: the attempt is timed from the first lit target", flag("started"), true);
        long mark = LogTap.mark();
        for (int i = 0; i < 9; i++) {
            if (i == 4) {
                arrowAt(ctx, 58.5, 128.5, 40.5);   // the deliberate miss: an arrow in no target
                ctx.waitTicks(4);
            }
            if (!hitLit(ctx, i)) {
                f.add("i4 target " + (i + 1) + " never counted (" + call(DEVICES, "describe") + " / " + call(PRACTICE, "stats") + ")");
                return;
            }
        }
        ctx.waitTicks(4);
        expect(f, "i4 finished", flag("finished"), true);
        expect(f, "i4: Hypixel's device line is said", waitChat(ctx, mark, "completed a device! (", 40), true);
        expect(f, "i4: the I4 Solved popup shows once", popups() - popupsBefore, 1);
        ctx.waitTicks(3); // the sim's own title for the line (empty title, subtitle) has arrived by now
        expect(f, "i4: P3 Status raised its Device Done title for the same line", String.valueOf(ModUnderTest.staticCall(
                "com.killer560.hub.p3status.P3StatusFeature", "testLastBigTitle", new Class<?>[]{}, new Object[]{})), "Device Done");
        expect(f, "i4: the HUD still shows I4 Solved after the server's title and Device Done", hudTitle(ctx), "I4 Solved");
        expect(f, "i4: a completed device leaves no hit marks", solverSize(ctx, false), 0);
        expect(f, "i4: 9/9 targets on the device", String.valueOf(call(DEVICES, "describe")).contains("target=9/9"), true);
        expect(f, "i4: 10 arrows, 9 hit, 1 miss", num("shots") + "/" + num("arrowHits") + "/" + num("lastMisses"), "10/9/1");
        int ms = num("lastMs");
        expect(f, "i4 time is real (" + ms + " ms; nine targets take over 1 s)", ms > 1000 && ms < 120000, true);
        expect(f, "i4 result line: time", waitChat(ctx, mark, "Fourth Device: " + String.format(Locale.ROOT, "%.2fs", ms / 1000.0), 40), true);
        expect(f, "i4 result line: 1 miss, 10 arrows", waitChat(ctx, mark, "Misses: 1   Arrows: 10", 20), true);
        expect(f, "i4 result line: targets and accuracy", waitChat(ctx, mark, "Targets: 9/9   Accuracy: 90%", 20), true);
        ctx.waitTicks(6);
        shot(ctx, "i4-result");
        SharedFlush.flush();
        expect(f, "i4 personal best saved", call2(PRACTICE, 4), ms);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PRACTICE, "reloadForTest", new Class<?>[]{}, new Object[]{}));
        expect(f, "i4 personal best survives a reload", call2(PRACTICE, 4), ms);

        // Restart after a finished run, then mid-attempt (two targets in, then the button)
        pressRestart(ctx);
        expect(f, "i4 restart: the device is back at 0/9", String.valueOf(call(DEVICES, "describe")).contains("target=0/9"), true);
        expect(f, "i4 restart: the miss arrow is gone and the counts are cleared", stats().get("finished") + " " + num("arrowHits"), "false 0");
        expect(f, "i4 restart: a new attempt lights its first target", until(ctx, "first target", mc -> call(DEVICES, "litTarget") != null, 200), true);
        expect(f, "i4 restart: timed again from zero", num("shots") + "/" + num("arrowHits") + "/" + flag("started"), "0/0/true");
        expect(f, "i4 mid-attempt: target 1", hitLit(ctx, 0), true);
        expect(f, "i4 mid-attempt: target 2", hitLit(ctx, 1), true);
        expect(f, "i4 mid-attempt: two hits counted", String.valueOf(call(DEVICES, "describe")).contains("target=2/9"), true);
        fakeSolverState(ctx, false);
        expect(f, "i4: the solver holds a hit before the restart", solverSize(ctx, false) > 0, true);
        pressRestart(ctx);
        expect(f, "i4 restart: the solver hits are wiped", solverSize(ctx, false), 0);
        expect(f, "i4 mid-attempt restart: back to 0/9", String.valueOf(call(DEVICES, "describe")).contains("target=0/9"), true);
        expect(f, "i4 mid-attempt restart: counts cleared", num("arrowHits") + "/" + num("targets"), "0/0");
        expect(f, "i4 mid-attempt restart: the attempt starts over", until(ctx, "first target", mc -> call(DEVICES, "litTarget") != null, 200), true);
        // /start s4 over a marked attempt: the old marks go
        fakeSolverState(ctx, false);
        fakeSolverState(ctx, true);
        ctx.runOnClient(mc -> mc.player.connection.sendCommand("start s4"));
        ctx.waitTicks(5);
        expect(f, "start s4: the fight built", until(ctx, "S4 running", mc -> !(Boolean) call(SIM, "isBuilding")
                && (Boolean) call(FIGHT, "running") && num("dev") == 0, 2400), true);
        ctx.waitTicks(20);
        expect(f, "start s4: no i4 hit marks left", solverSize(ctx, false), 0);
        expect(f, "start s4: no Simon Says solver progress left", solverSize(ctx, true), 0);
        ctx.runOnClient(mc -> {
            try {
                Class<?> cfg = Class.forName("com.killer560.hub.i4sensors.I4SensorsConfig");
                Object c = cfg.getMethod("getInstance").invoke(null);
                cfg.getMethod("setSolvedPopup", boolean.class).invoke(c, true);
                cfg.getMethod("setSolvedPopupBersOnly", boolean.class).invoke(c, false);
                p3Status(false);
                Class<?> cls = Class.forName("com.killer560.hub.dungeonclass.DungeonClass");
                Class.forName("com.killer560.hub.roomsim.SimClasses").getMethod("pick", cls)
                        .invoke(null, Enum.valueOf((Class) cls, "MAGE"));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        println(NAME, "i4 and SS practice done");
    }

    /** The record is written on the shared writer thread; wait for it. */
    private static final class SharedFlush {
        static void flush() {
            ModUnderTest.staticCall("com.killer560.hub.shared.SharedWriter", "drain", new Class<?>[]{long.class}, new Object[]{5000L});
        }
    }
}
