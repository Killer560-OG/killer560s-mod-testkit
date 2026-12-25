package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Dungeons Autopilot moves on in the tick an Auto Puzzle gives up (puzzle-ended-room-1223: Boulder gave up and walked out of
 * its room, and the run stood outside until he pressed a key: its end was filed under the room he was in by then, and the
 * other autos' give-ups told nobody). A sim F7 with live mobs, played by the Autopilot (Solo) up to the puzzle, whose auto
 * then gives up:
 * <ul>
 *   <li>-boulder: told to give up while it works; it walks him out of the room first, as in his log.</li>
 *   <li>-icefill: told to give up while it hops, as a puzzle of the tour.</li>
 *   <li>-icefirst: the same with Ice Fill First on, which waits in a phase of its own.</li>
 *   <li>-maze: the start pad is walled in, so the walk onto it fails by itself. No warp works in the maze: the auto walks
 *       him back out of the door first.</li>
 *   <li>-mazechest: the maze is solved, its last chest never answers. He leaves over the end pad first.</li>
 * </ul>
 * Each: the run leaves its puzzle wait at most 2 ticks after the auto's last line, does not count the puzzle as done, does not
 * go back to it, and he is 8 blocks away within 10 s. FAILS on the origin jar: he stands there until the puzzle's timeout.
 */
public class SimPuzzleEnded1223Tests implements FabricClientGameTest {
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZ = "com.killer560.hub.autopuzzles.";
    private static final String PUZ_CONFIG = PUZ + "AutoPuzzlesConfig";
    private static final String SOLVERS = "com.killer560.hub.puzzlesolvers.";
    private static final String[] AUTOS = {"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled",
            "setAutoBeamsEnabled", "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoBoulderEnabled",
            "setAutoTeleportMazeEnabled", "setAutoIceFillEnabled", "setAutoTicTacToeEnabled"};
    /** The Autopilot has this long to get to the puzzle and its auto this long to work there before it is told to give up. */
    private static final int REACH_TICKS = 6000;
    private static final int WORK_TICKS = 25;
    /** From being told (or from the pad's walk failing) to the auto's last line: Boulder's walk out has 30 s itself. */
    private static final int END_TICKS = 700;
    private static final int STAND_TICKS = 100;
    private static final int AWAY_TICKS = 200;
    private static final double AWAY_BLOCKS = 8;

    /** One run: its puzzle, the floor it is near the Entrance on, its auto's switch, class, tag while working (null: it fails
     *  by itself) and last line. */
    private record Run(String name, String puzzle, String floor, String autoSwitch, String solver, String auto, String tag,
                       Pattern lastLine, boolean iceFirst) {
        boolean isLast(String line) {
            return lastLine.matcher(line).find();
        }
    }

    /** Out of the room, or the walk out failed too. */
    private static final Pattern BOULDER_END = Pattern.compile("Boulder: (finished|stopped for this room - .*\\(stage \\w+, mode)");
    private static final Pattern ICE_END = Pattern.compile("\\[AutoIceFill\\] recovery: gave up");
    /** The origin jar has no such line: nothing is ever told. */
    private static final Pattern MAZE_END = Pattern.compile("TeleportMaze: gave up on this maze");
    private static final Pattern MAZE_FAILS = Pattern.compile("TeleportMaze: (no teleport after|chest click not confirmed)");
    private static final String MAZE_WALL = "1223-sim-puzzle-ended-maze";
    private static final String MAZE_CHEST = "1223-sim-puzzle-ended-mazechest";

    private static final Run[] RUNS = {
            new Run("1223-sim-puzzle-ended-boulder", "Boulder", SimLeaveWaits1129Tests.WATER_FLOOR, "setAutoBoulderEnabled",
                    "BoulderSolverConfig", "AutoBoulder", "Boulder", BOULDER_END, false),
            new Run("1223-sim-puzzle-ended-icefill", "Ice Fill", SimAcBloodFirst1118Tests.FIXED_FLOOR, "setAutoIceFillEnabled",
                    "IceFillSolverConfig", "AutoIceFill", "IceFill", ICE_END, false),
            new Run("1223-sim-puzzle-ended-icefirst", "Ice Fill", SimAcBloodFirst1118Tests.FIXED_FLOOR, "setAutoIceFillEnabled",
                    "IceFillSolverConfig", "AutoIceFill", "IceFill", ICE_END, true),
            new Run(MAZE_WALL, "Teleport Maze", SimTttGaps1129Tests.FIXED_FLOOR, "setAutoTeleportMazeEnabled",
                    "TeleportMazeSolverConfig", "AutoTeleportMaze", null, MAZE_END, false),
            new Run(MAZE_CHEST, "Teleport Maze", SimTttGaps1129Tests.FIXED_FLOOR, "setAutoTeleportMazeEnabled",
                    "TeleportMazeSolverConfig", "AutoTeleportMaze", null, MAZE_END, false),
    };

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (Run run : RUNS) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(run.name())) {
                continue;
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                Scenario.skipped(run.name(), "Dungeons Autopilot is cheat build only");
                continue;
            }
            one(ctx, run);
        }
    }

    private static void one(ClientGameTestContext ctx, Run run) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(run.name(), "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean iceBefore = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(AS_CONFIG), "isIceFillFirst"));
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        Report.caseStarted(run.name());
        String before = System.getProperty("testkit.mobfloorCode", "");
        try {
            System.setProperty("testkit.mobfloorCode", run.floor());
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            body(ctx, run, failures);
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
            ctx.runOnClient(mc -> {
                try {
                    stop();
                    configure(null, iceBefore);
                    SimMazeLeft1202Tests.ChestStop.setRefuse(0);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
                SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer());
            });
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobFloor", "setEnabled", new Class<?>[]{boolean.class},
                        new Object[]{false});
                mc.options.renderDistance().set(renderBefore);
            });
            for (String f : failures) {
                println(run, "FAIL: " + f);
            }
            println(run, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            Report.caseFinished(run.name(), failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(run.name());
        }
    }

    private static void body(ClientGameTestContext ctx, Run run, List<String> failures) {
        ctx.runOnClient(mc -> configure(run, run.iceFirst()));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
        ctx.waitTicks(25);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeons Autopilot refused to start");
            return;
        }
        String waitPhase = run.iceFirst() ? "ICE_FILL" : "PUZZLE_WAIT";
        List<String> log = new ArrayList<>();
        boolean walled = !run.name().equals(MAZE_WALL);
        if (run.name().equals(MAZE_CHEST)) {
            SimMazeLeft1202Tests.ChestStop.setRefuse(1000);
        }
        int worked = 0;
        int told = -1;        // the tick its auto was told to give up, or its walk or chest click failed
        int ended = -1;       // its last line
        int left = -1;        // the run out of its puzzle wait
        int endLine = 0;
        Vec3 endAt = null;
        double away = 0;
        int limit = REACH_TICKS;
        int tick = 0;
        for (; tick < limit; tick++) {
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add("the world went away");
                return;
            }
            if (tick % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            if (!walled) {
                walled = ctx.computeOnClient(SimPuzzleEnded1223Tests::wallStartPad);
            }
            long upTo = LogTap.mark();
            log.addAll(LogTap.between(mark, upTo));
            mark = upTo;
            String phase = ctx.computeOnClient(mc -> phase());
            if (told < 0) {
                if (run.tag() == null) {
                    if (log.stream().anyMatch(l -> MAZE_FAILS.matcher(l).find())) {
                        told = tick;
                    }
                } else {
                    worked = ctx.computeOnClient(mc -> run.puzzle().equals(room()) && (Boolean) ModUnderTest.staticCall(
                            PUZ + "AutoPuzzleActivity", "isWorking", new Class<?>[]{String.class}, new Object[]{run.tag()}))
                            ? worked + 1 : 0;
                    if (worked >= WORK_TICKS && phase.equals(waitPhase)) {
                        told = tick;
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(PUZ + run.auto(), "giveUp",
                                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "the test says so"}));
                        println(run, "told to give up at tick " + tick + ", phase " + phase);
                    }
                }
                if (told < 0) {
                    continue;
                }
                limit = tick + END_TICKS;
            }
            if (ended < 0) {
                for (int i = endLine; i < log.size() && ended < 0; i++) {
                    if (run.isLast(log.get(i))) {
                        ended = tick;
                        endLine = i;
                    }
                }
                long now = LogTap.mark();   // the line of a give-up told in this very tick
                for (String l : ended < 0 ? LogTap.between(mark, now) : List.<String>of()) {
                    if (run.isLast(l)) {
                        ended = tick;
                        endLine = log.size();
                    }
                }
                if (ended < 0) {
                    continue;
                }
                endAt = ctx.computeOnClient(mc -> mc.player.position());
                phase = ctx.computeOnClient(mc -> phase());
                limit = tick + STAND_TICKS;
                println(run, "its auto's last line at tick " + tick + ", phase " + phase + ", room "
                        + ctx.computeOnClient(mc -> room()));
            }
            if (left < 0 && !phase.equals(waitPhase)) {
                left = tick;
                limit = tick + AWAY_TICKS;
            }
            if (left >= 0) {
                Vec3 from = endAt;
                away = Math.max(away, ctx.computeOnClient(mc -> mc.player.position().distanceTo(from)));
                if (away >= AWAY_BLOCKS) {
                    break;
                }
            }
        }
        boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        String phase = ctx.computeOnClient(mc -> phase());
        ctx.runOnClient(mc -> stop());
        log.addAll(LogTap.since(mark));
        println(run, "told at tick " + told + ", ended at " + ended + ", left at " + left + ", " + String.format(
                java.util.Locale.ROOT, "%.1f", away) + " blocks away at tick " + tick + ", phase " + phase);
        if (!walled) {
            failures.add("the maze's start pad was never walled in (its place on the floor is not known)");
        }
        if (told < 0) {
            failures.add(run.puzzle() + "'s auto never got to work in " + REACH_TICKS + " ticks (phase " + phase + ")");
            return;
        }
        if (ended < 0) {
            failures.add(run.puzzle() + "'s auto never ended (told at tick " + told + ", phase " + phase + ")");
            return;
        }
        if (left < 0) {
            failures.add("the run still stood at " + run.puzzle() + " " + (tick - ended) + " ticks after its auto ended (phase "
                    + phase + ")");
            return;
        }
        if (left - ended > 2) {
            failures.add("the run left " + run.puzzle() + " " + (left - ended) + " ticks after its auto ended (at most 2)");
        }
        if (away < AWAY_BLOCKS) {
            failures.add(String.format(java.util.Locale.ROOT, "only %.1f blocks away %d ticks after leaving (running %s)", away,
                    tick - left, running));
        }
        for (int i = endLine; i < log.size(); i++) {
            String l = log.get(i);
            if (l.contains("[Autopilot] done PUZZLE " + run.puzzle()) || l.contains("Ice Fill done after")) {
                failures.add("the puzzle its auto gave up on counted as done: " + l);
            }
            if (l.contains("autopilot: puzzle " + run.puzzle())) {
                failures.add("the run went back to the puzzle its auto gave up on: " + l);
            }
        }
        if (log.subList(Math.min(endLine, log.size()), log.size()).stream().noneMatch(l -> l.contains("its auto gave up"))) {
            failures.add("no line says the run left because the auto gave up");
        }
    }

    /** The run's switches: {@code run}'s auto and solver on and every other auto off; null = all off again. */
    private static void configure(Run run, boolean iceFirst) {
        Object auto = ModUnderTest.config(PUZ_CONFIG);
        for (String s : AUTOS) {
            ModUnderTest.set(auto, s, run != null && s.equals(run.autoSwitch()));
        }
        ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", run != null);
        Object as = ModUnderTest.config(AS_CONFIG);
        ModUnderTest.set(as, "setIceFillFirst", iceFirst);
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", run != null);
        if (run == null) {
            return;
        }
        ModUnderTest.set(auto, "setEtherwarpReposition", true);
        ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
        ModUnderTest.set(ModUnderTest.config(SOLVERS + run.solver()), "setEnabled", true);
        Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
        ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
        ModUnderTest.set(as, "setBloodFirst", false);
        ModUnderTest.set(as, "setDoPuzzles", true);
        ModUnderTest.set(as, "setQuizFirst", false);
        ModUnderTest.set(as, "setChatFeedback", true);
        ModUnderTest.set(as, "setTicTacToeGaps", false);
        ModUnderTest.set(as, "setLeavePuzzleWaits", false);
    }

    private static void stop() {
        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
    }

    private static String phase() {
        try {
            java.lang.reflect.Field f = Class.forName(AS).getDeclaredField("phase");
            f.setAccessible(true);
            return String.valueOf(f.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no AutoSecretFeature.phase", e);
        }
    }

    /** The name of the room he stands in, or "". */
    private static String room() {
        Object entry = ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel", "currentRoomEntry");
        try {
            return entry == null ? "" : String.valueOf(entry.getClass().getField("name").get(entry));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no RoomEntry.name", e);
        }
    }

    /** Barriers, three high, on the eight blocks round the maze's start pad; false while the floor does not know the maze yet. */
    private static boolean wallStartPad(Minecraft mc) {
        int[] cr = (int[]) ModUnderTest.staticCall(PUZ + "AutoTeleportMaze", "mazeClayRotation", new Class<?>[0], new Object[0]);
        if (cr == null || mc.getSingleplayerServer() == null) {
            return false;
        }
        BlockPos pad = (BlockPos) ModUnderTest.staticCall(PUZ + "AutoTeleportMaze", "roomBlock",
                new Class<?>[]{int[].class, int[].class}, new Object[]{new int[]{15, 69, 12}, cr});
        System.out.println("[1223-sim-puzzle-ended-maze] walling in the start pad at " + pad.toShortString());
        mc.getSingleplayerServer().execute(() -> {
            for (BlockPos p : BlockPos.betweenClosed(pad.offset(-1, 0, -1), pad.offset(1, 2, 1))) {
                if (p.getX() != pad.getX() || p.getZ() != pad.getZ()) {
                    mc.getSingleplayerServer().overworld().setBlockAndUpdate(p, Blocks.BARRIER.defaultBlockState());
                }
            }
        });
        return true;
    }

    private static void println(Run run, String line) {
        System.out.println("[" + run.name() + "] " + line);
    }
}
