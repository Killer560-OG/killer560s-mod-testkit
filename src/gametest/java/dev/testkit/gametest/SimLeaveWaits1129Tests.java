package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dungeons Autopilot's Leave Puzzle Waits (ac-puzzle-interleave-1129, killer560 11-29: "you can look into things like leaving
 * mid puzzles to do other things"). While Water Board waits for its next lever (the water open) or the Tic Tac Toe computer
 * thinks, the run does a near room whose visit and trip back fit in the wait and is back before the puzzle's next step.
 * A sim F7 with live mobs and the puzzle pinned, run by the Autopilot (Solo, Do Puzzles, no Blood First) until the puzzle
 * is done (Water Board: its last lever, the chest is 1223-sim-waterchest's):
 * <ul>
 *   <li>1129-sim-leavewaits-water-off (switch off, run first): no gap line; its levers and its puzzle span are
 *   kept for the next case.</li>
 *   <li>1129-sim-leavewaits-water (switch on): a lever wait leaves for a room ("ROOM meanwhile"), Auto Clear clears it,
 *   the run is back before the lever is due ("back to the board"), the board is KEPT through the trip (the solver's keep
 *   line, the clicks counted on), every lever goes in the first tick of the auto that reads its due tick ({@link SolverClock}), at
 *   the same times after the water opened as in the off run, and starred mobs die inside it. FAILS on the
 *   origin jar (no Leave Puzzle Waits setting; the solver also dropped the board on leaving).</li>
 *   <li>1129-sim-leavewaits-ttt (switch on, Tic Tac Toe Gaps off): every gap fits its reply (visit + back + 20 &lt;= the
 *   ticks left), is back before the reply, and the game is still played to its end.</li>
 *   <li>1223-sim-waterchest (switch on; killer560 12-23: "as it's waiting for the final flow to go ... then it comes back once it's
 *   done and grabs the chest"): at the last lever the run goes on with other work, comes back and opens the chest with no lever
 *   clicked again and no new plan. FAILS on a jar that waits at the chest.</li>
 * </ul>
 */
public class SimLeaveWaits1129Tests implements FabricClientGameTest {
    private static final String OFF = "1129-sim-leavewaits-water-off";
    private static final String ON = "1129-sim-leavewaits-water";
    private static final String TTT = "1129-sim-leavewaits-ttt";
    private static final String CHEST = "1223-sim-waterchest";
    /** The F7 of the first run (Water Board pinned, Quad Lava and other mob rooms near it); one floor for every jar and
     *  both switch settings. -Dtestkit.leavewaitsFloor=CODE plays another, blank plans one per class run. */
    static final String WATER_FLOOR = "MC2:CxYLV2F0ZXIgQm9hcmQIRW50cmFuY2UFTWluZXMFRmFpcnkFU3RlcHMEQ2FnZQlPdmVyZ3Jvd24GTXVzZXVtBU11cmFsBUJsb29kCE9sZC"
            + "BUcmFwBkdyYXZlbAdCb3VsZGVyB0hhbGx3YXkGV2l6YXJkBUNyeXB0CVF1YWQgTGF2YQ5KdW1waW5nIFNrdWxscwhJY2UgRmlsbAREb21lCVRv"
            + "bWJzdG9uZQxSYXJlIFBpbGxhcnMAFQEBAAAABwMBAAAACAIACAIACAIAAAAAFgMBAAAAFAAAAAAAAAABAAAAAAAACAIACAIACAIAAAAAAAAAAA"
            + "ABAAAADQIAAAAABgAAAAAACAIACAIACAIBAAAACQIAAAAAEgIBAAAAAAABAAAAAAABAAAAAAABAAAAAAADAAAAAAABAAAADAAAAAAABQMAAAAA"
            + "AQAAAAAADgIAAAAACgEAAAAAEAEADAAAAAABAAAAAAAAAAAAAAAADgIAAAAAAAAAAAAAEAEADAAAAAAABAAAAAAACwEAAAAADgIAAAAADwMBAA"
            + "AAEAEADAAAAAABAAAAAAABAAAAAAAADgIAAAAADwMAAAAAAAAADAABAAAAAwMAAwMAAwMAAAAADgIBAAAADwMAAAAAEwEAAAAAAAAAAwMAAwMA"
            + "AwMAAAAADgIAAAAADwMAAAABAAAAAgAEAAAAAwMAAwMAAwMAAAAADgIAAAAADwMBAAAAEQE";
    /** The board and wools of both water cases: one wait of about 180 ticks between its clicks, room for a trip. Most other
     *  boards' waits are shorter than any room's visit, and then nothing leaves. */
    private static final int WATER_BOARD = 3;
    private static final String WATER_WOOLS = "123";
    private static final String SIM_WATER = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZ_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final Pattern MEANWHILE = Pattern.compile(
            "(Water Board|Tic Tac Toe) gap: (-?\\d+) tick\\(s\\) to .+? - (.+?) meanwhile \\(visit ~(\\d+), back ~(\\d+), spares ~(\\d+)");
    private static final Pattern ON_TO = Pattern.compile("Water: last lever clicked - on to (.+) while the water runs, its chest due in (\\d+) tick");
    /** A walk to the start area: the block it goes onto, then the block his feet were in. */
    private static final Pattern WALK = Pattern.compile("Water: start-area walk queued to \\S+ (-?\\d+), \\S+ from \\S+ (-?\\d+), \\S+ tick=\\d+");
    private static final Pattern CLICK = Pattern.compile(
            "Water: clicked .*? lever at .*? - due at ([\\d.]+) s, (\\d+) tick\\(s\\) after the water opened(?: \\((\\d+) tick\\(s\\) late\\))?");
    /** The off run's levers (seconds after the water opened), its clicks ("due s @ ticks") and its puzzle span, for the on run. */
    private static List<String> offDues;
    private static String offRun = "";
    private static String plannedWater;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : new String[]{OFF, ON, CHEST, TTT}) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            one(ctx, name);
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        boolean water = !name.equals(TTT);
        String puzzle = water ? "Water Board" : "Tic Tac Toe";
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        Report.caseStarted(name);
        String before = System.getProperty("testkit.mobfloorCode", "");
        try {
            String code = water ? waterFloor(ctx, name) : SimTttGaps1129Tests.FIXED_FLOOR;
            if (code == null) {
                failures.add("no F7 with Water Board could be planned");
                return;
            }
            System.setProperty("testkit.mobfloorCode", code);
            if (water) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_WATER, "forceBoardForTest",
                        new Class<?>[]{int.class, String.class}, new Object[]{WATER_BOARD, WATER_WOOLS}));
            }
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, facts);
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            body(ctx, name, puzzle, !name.equals(OFF), failures);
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
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
                try {
                    ModUnderTest.staticCall(SIM_WATER, "clearForTest");
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
                try {
                    Object auto = ModUnderTest.config(PUZ_CONFIG);
                    ModUnderTest.set(auto, "setAutoTicTacToeEnabled", false);
                    ModUnderTest.set(auto, "setAutoWaterEnabled", false);
                    ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                    ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setLeavePuzzleWaits", false);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer()));
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (String f : failures) {
                println(name, "FAIL: " + f);
            }
            println(name, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    /** The class run's one Water Board F7: fixed, a -Dtestkit.leavewaitsFloor code, or planned once and kept. */
    private static String waterFloor(ClientGameTestContext ctx, String name) {
        String fixed = System.getProperty("testkit.leavewaitsFloor", WATER_FLOOR);
        if (!fixed.isBlank()) {
            return fixed;
        }
        for (int i = 0; i < 12 && plannedWater == null; i++) {
            final int n = i;
            plannedWater = ctx.computeOnClient(mc -> planFloor(name, n));
        }
        if (plannedWater != null) {
            println(name, "floor code " + plannedWater);
        }
        return plannedWater;
    }

    private static void body(ClientGameTestContext ctx, String name, String puzzle, boolean leave, List<String> failures) {
        boolean water = puzzle.equals("Water Board");
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config(PUZ_CONFIG);
            for (String s : new String[]{"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled",
                    "setAutoBeamsEnabled", "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoBoulderEnabled",
                    "setAutoTeleportMazeEnabled", "setAutoIceFillEnabled", "setAutoTicTacToeEnabled"}) {
                ModUnderTest.set(auto, s, false);
            }
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setEtherwarpReposition", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            if (water) {
                ModUnderTest.set(auto, "setAutoWaterEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig"), "setEnabled", true);
            } else {
                ModUnderTest.set(auto, "setAutoTicTacToeEnabled", true);
                ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.TicTacToeSolverConfig"), "setEnabled", true);
            }
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(as, "setQuizFirst", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(as, "setTicTacToeGaps", false);
            ModUnderTest.set(as, "setLeavePuzzleWaits", leave);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
            // Said here, not left as an earlier case had it: with it on Auto Water walks to its start area on every entry.
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            SolverClock.start();
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
        ctx.waitTicks(25);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Dungeons Autopilot refused to start");
            return;
        }
        boolean chest = name.equals(CHEST);
        String doneLine = chest ? "Water Board: reward chest step over" : water ? "Water: last lever clicked" : "TicTacToe: game over";
        FirstWarp wire = chest ? new FirstWarp() : null;
        List<String> log = new ArrayList<>();
        int ticks = 0;
        int start = -1;
        int done = -1;
        int pickAt = -1;
        int lever = -1;   // the first lever click: what comes before it is the way there, not the puzzle
        int step = 5;     // to the tick once he is on his way to it, so two runs compare
        for (; ticks < 12 * 1200; ticks += step) {
            ctx.waitTicks(step);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add("the world went away");
                if (chest) {
                    ctx.runOnClient(mc -> wire.close());
                }
                return;
            }
            if (ticks % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            long upTo = LogTap.mark();
            log.addAll(LogTap.between(mark, upTo));
            mark = upTo;
            if (start < 0) {
                for (int i = 0; i < log.size(); i++) {
                    if (log.get(i).contains("pick PUZZLE " + puzzle)) {
                        start = ticks;
                        pickAt = i;
                        step = 1;
                        break;
                    }
                }
            }
            if (lever < 0 && log.stream().anyMatch(l -> l.contains("Water: clicked "))) {
                lever = ticks;
            }
            if (log.stream().anyMatch(l -> l.contains(doneLine))) {
                done = ticks;
                break;
            }
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true}));
        SolverClock.recording = false;
        log.addAll(LogTap.since(mark));
        if (chest) {
            ctx.runOnClient(mc -> wire.close());
        }
        println(name, puzzle + " first picked at tick " + start + ", done at " + done + " (run tick " + ticks + ")");
        if (done < 0 || start < 0) {
            failures.add(puzzle + " was never done (first picked at tick " + start + ")");
            return;
        }
        if (chest) {
            judgeChest(name, log, wire.after, failures);
            return;
        }
        // The lever logic warps him wherever a lever needs him, so on the lever floor the walk only costs time: the trip back
        // from a gap lands him at the lever that is due, and that one went late.
        for (String l : log) {
            Matcher w = WALK.matcher(l);
            if (w.find() && Integer.parseInt(w.group(2)) == Integer.parseInt(w.group(1)) + 1) {
                failures.add("he stood on the lever floor and still walked to the start area: " + strip(l));
            }
            if (water && (w.find(0) || l.contains("start-area walk not needed") || l.contains("Water: entered the room")
                    || l.contains("Water: click detail"))) {
                println(name, "  " + strip(l));
            }
        }
        int span = done - (lever < 0 ? start : lever);
        int cleared = 0;
        List<String> clicks = new ArrayList<>();
        List<String> dues = new ArrayList<>();
        for (int i = Math.max(0, pickAt); i < log.size(); i++) {
            String l = log.get(i);
            if (l.contains(doneLine)) {
                break;
            }
            if (l.contains("[AutoClear] done: ") && l.contains(" cleared")) {
                cleared++;
            }
            Matcher c = CLICK.matcher(l);
            boolean isClick = c.find();
            if (isClick) {
                clicks.add(c.group(1) + "s@" + c.group(2));
                dues.add(c.group(1));
                String held = ctx.computeOnClient(mc -> SolverClock.held(dues.size(), Double.parseDouble(c.group(1))));
                if (held != null) {
                    failures.add(held + ": " + strip(l));
                }
            }
            if (l.contains(" gap:") || l.contains("left mid-way") || l.contains("keeping board") || l.contains("dropping board")
                    || isClick) {
                println(name, "  " + strip(l));
            }
        }
        String run = "span " + span + " tick(s), rooms cleared inside it " + cleared + ", lever clicks " + clicks;
        println(name, run + (water ? "; the server's clock jumped past a due tick " + SolverClock.jumps : ""));
        if (!leave) {
            log.stream().filter(l -> l.contains(" gap:")).findFirst()
                    .ifPresent(l -> failures.add("a gap with the switch off: " + strip(l)));
            if (water) {
                offDues = dues;
                offRun = run;
            }
            return;
        }
        int left = 0;
        int finished = 0;
        int kills = 0;
        boolean pausedAny = false;
        Map<String, Integer> gaps = new HashMap<>();
        for (int i = 0; i < log.size(); i++) {
            String l = log.get(i);
            Matcher m = MEANWHILE.matcher(l);
            if (!m.find() || !m.group(1).equals(puzzle)) {
                continue;
            }
            left++;
            String room = m.group(3);
            int window = Integer.parseInt(m.group(2));
            int visit = Integer.parseInt(m.group(4));
            int back = Integer.parseInt(m.group(5));
            if (visit * 1.3 + back + 20 > window) {
                failures.add("a gap that does not fit its wait (visit " + visit + " x1.3 + back " + back + " + 20 > " + window
                        + "): " + strip(l));
            }
            boolean clearedIt = false;
            boolean cut = false;
            boolean home = false;
            boolean kept = !water;
            for (int j = i + 1; j < log.size() && !home; j++) {
                String n = log.get(j);
                pausedAny |= n.contains("left mid-way: PUZZLE " + puzzle);
                kept |= n.contains("keeping board");
                if (water && n.contains("dropping board")) {
                    failures.add("the Water solver dropped the board during the gap: " + strip(n));
                }
                clearedIt |= n.contains("[AutoClear] done: " + room + " cleared");
                kills += n.contains("starred kill(s) this run") && !cut ? 1 : 0;
                cut |= n.contains(puzzle + " gap: " + room + " cut short");
                home = n.contains(puzzle + " gap: " + room + " done - back to the board");
            }
            if (!home) {
                failures.add("the gap for " + room + " never came back to the board");
            } else if (!clearedIt && !cut) {
                failures.add("the gap for " + room + " came back without its clear done and without being cut short");
            }
            finished += clearedIt ? 1 : 0;
            if (!kept) {
                failures.add("no solver line says the board was kept on leaving for " + room);
            }
            gaps.merge(room, 1, Integer::sum);
        }
        println(name, left + " gap(s) left for a room " + gaps + ", " + finished + " cleared whole, " + kills
                + " starred kill(s) in them");
        // Tic Tac Toe's reply is ~58 ticks: an honestly priced clear (trip in, the room's own clear cost x1.3, back, 20)
        // almost never fits, and then the gap stays put. The case then proves it weighed every reply and left none late.
        long weighed = log.stream().filter(l -> l.contains(puzzle + " gap: ") && l.contains(" tick(s) to ")).count();
        long stayed = log.stream().filter(l -> l.contains(puzzle + " gap: ") && l.contains("no room near enough")).count();
        if (left == 0 && !water) {
            println(name, "replies weighed " + weighed + ", stayed put " + stayed);
            if (weighed == 0 || stayed != weighed) {
                failures.add("Tic Tac Toe's replies were not weighed (" + weighed + " weighed, " + stayed + " stayed put)");
            }
        } else if (left == 0) {
            failures.add("no gap left " + puzzle + " for a room (the feature never acted)");
        } else if (kills == 0) {
            // A cut-short gap still wins: its kills stay dead (ac-partial-rooms keeps a partly cleared room), and it spends
            // only the puzzle's idle wait (the span and lever checks below). A gap that killed nothing was a wasted trip.
            failures.add("no starred mob was killed during any gap");
        } else if (!pausedAny) {
            failures.add("the Autopilot never noted " + puzzle + " as left mid-way");
        }
        if (water && offDues != null) {
            println(name, "off run: " + offRun);
            if (!dues.equals(offDues)) {
                failures.add("the levers moved: on " + dues + " s vs off " + offDues + " s after the water opened");
            }
        }
    }

    /**
     * The Water Board solver's clock at the end of every client tick of a run. It counts the SERVER's ticks: a server that
     * stalls and catches up holds it and then moves it by several in one client tick, and the lever goes then, two or three
     * ticks "late" with nothing holding it. The auto's tick runs before the solver moves the clock, so it reads a due tick one
     * client tick after the one that ended on it. Held back is a lever that did not go by then.
     */
    private static final class SolverClock {
        private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
        /** {the clock, the tick the water opened at (-1 not yet), lever clicks counted}. */
        private static final List<long[]> TICKS = new ArrayList<>();
        static final List<String> jumps = new ArrayList<>();
        private static boolean registered;
        static boolean recording;

        static void start() {
            TICKS.clear();
            jumps.clear();
            recording = true;
            if (!registered) {
                registered = true;
                ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                    if (recording && mc.level != null) {
                        TICKS.add(new long[]{read("getTickCounter"), read("getOpenedWaterTick"), read("getCountedClicks")});
                    }
                });
            }
        }

        private static long read(String getter) {
            return ((Number) ModUnderTest.staticCall(SOLVER, getter)).longValue();
        }

        /** What is wrong with the {@code n}th click (from 1), due {@code seconds} after the water opened, or null. */
        static String held(int n, double seconds) {
            int at = TICKS.size() - 1;
            while (at > 0 && !(TICKS.get(at)[2] >= n && TICKS.get(at - 1)[2] < n)) {
                at--;
            }
            if (at <= 0) {
                return "click " + n + " is in no tick of the solver's clock (" + TICKS.size() + " recorded)";
            }
            if (seconds == 0.0) {
                return null; // the water lever itself: the clock of the others starts here
            }
            long due = TICKS.get(at)[1] + (long) Math.ceil(seconds * 20.0 - 1.0e-6);
            int first = at;
            while (first > 0 && TICKS.get(first - 1)[0] >= due) {
                first--;
            }
            if (at - first > 1) {
                return "a lever was held back " + (at - first - 1) + " client tick(s) after the auto could read its due tick";
            }
            if (first > 0 && TICKS.get(first)[0] > due) {
                jumps.add(seconds + "s: " + (TICKS.get(first - 1)[0] - due) + " to +" + (TICKS.get(first)[0] - due));
            }
            return null;
        }
    }

    /** The ticks from the last lever's click to the first item use sent after he left the board, on the wire (tick ends sent); -1 none. */
    private static final class FirstWarp {
        private final java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
        private int click;
        volatile int after = -1;

        FirstWarp() {
            boolean leaves = java.util.Arrays.stream(dev.testkit.gametest.mod.Mod.cls("autopuzzles.AutoWater").getDeclaredMethods())
                    .anyMatch(m -> m.getName().equals("chestLeft"));
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (prev != null) prev.accept(p);
                if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket && after < 0) {
                    click = ends();
                } else if (leaves && after < 0 && p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket
                        && ModUnderTest.staticCall("com.killer560.hub.autopuzzles.AutoWater", "chestLeft") != null) {
                    after = ends() - click;
                }
            };
        }

        private static int ends() {
            return (Integer) ModUnderTest.staticCall("com.killer560.hub.util.ClickGap", "tickEndsSent");
        }

        void close() {
            dev.testkit.harness.PacketTrace.tap = prev;
        }
    }

    /** 1223-sim-waterchest: from the last lever's line to the chest. */
    private static void judgeChest(String name, List<String> log, int firstWarp, List<String> failures) {
        String to = null;
        boolean back = false;
        boolean opened = false;
        List<String> did = new ArrayList<>();
        for (String l : log) {
            Matcher m = ON_TO.matcher(l);
            if (to == null) {
                to = m.find() ? m.group(1) : null;
                if (to != null) println(name, "  " + strip(l));
                continue;
            }
            boolean entered = l.contains("Water: entered the room") && l.contains("for the chest left");
            boolean chest = l.contains("Water Board: reward chest at") && l.contains(" opened (");
            boolean work = l.contains("[Autopilot] done ") && !l.contains("Water Board");
            if (l.contains("the solver made a new plan") || l.contains("Water: clicked ") || l.contains("Water: start-area walk")
                    || l.contains("dropping board")) {
                failures.add("the board started over after its last lever: " + strip(l));
            }
            if (entered || chest || work || l.contains("the chest reads unlocked") || l.contains("pick PUZZLE Water Board")) {
                println(name, "  " + strip(l));
            }
            back |= entered;
            opened |= chest;
            if (work && !opened) {
                did.add(l.replaceAll("^.*\\[Autopilot\\] done (\\S+ .+?) in [\\d.]+ s.*$", "$1"));
            }
        }
        println(name, "on to " + to + ", first warp " + firstWarp + " tick(s) after the last lever, then " + did + ", back " + back + ", opened " + opened);
        if (to == null) {
            failures.add("he stayed at Water Board for its last wait");
            return;
        }
        if (firstWarp < 0) {
            failures.add("no warp went out after the last lever");
        }
        if (did.isEmpty()) {
            failures.add("nothing was done between the last lever and the chest");
        }
        if (!back || !opened) {
            failures.add("the chest was not opened on the way back (back " + back + ", opened " + opened + ")");
        }
    }

    /** An F7 with Water Board pinned; its code, or null when the pin was dropped. Client thread. */
    private static String planFloor(String name, int attempt) {
        int[] cells = {14, 8, 20, 15, 9, 21};
        Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Map<Integer, String> pins = new HashMap<>();
        pins.put(cells[attempt % cells.length], "Water Board");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                Map.class}, new Object[]{floor, 3, 6, pins});
        if (planned == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        println(name, "planned an F7 (Water Board at " + cells[attempt % cells.length] + "), pins kept: " + kept);
        if (kept == null || kept.isEmpty()) {
            return null;
        }
        return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }

    private static String strip(String l) {
        String s = l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[AutoClear\\]|\\[AutoPuzzles\\]|\\[WaterSolver\\])", "$1");
        return s.length() > 300 ? s.substring(0, 300) + "..." : s;
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
