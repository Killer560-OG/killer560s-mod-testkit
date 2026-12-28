package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

/**
 * Water Board re-solving. The solver never puts a board back: after any mistake it solves the board again from where the
 * doors, levers and water stand. The sim judges by its real water (a door flips each time water enters its outlet).
 * <ul>
 *   <li>93-solve-waterboard-model1209a/b/c: Auto Water Board on wool 023 / 124 / 013; the solver's water model, run on from one
 *       read of the board, must be where the real water is 20 ticks later.</li>
 *   <li>real0/1/2/3-1223 (water-slowdown-1223): Hypixel's own four boards ({@code water-1223-boards.txt}) written over the room's,
 *       each in a room turned another way, on wool 124 / 124 / 134 / 134 with his settings. The bundled clicks are up the tick
 *       the board is read, nothing is worked out again, and the last door opens on the tick the solver's water model has for the
 *       clicks as the sim took them. The jar before worked these four out for 3 s with nothing to click.</li>
 *   <li>replanearly1209 (a lever 4 s early), replanlate1209 (first timed click 2 s late), replantwice1209 (a lever
 *       clicked twice), replanhislog1209 (water lever clicked again, then a lever 1.5 s late), replanauto1209 (Auto Water
 *       Board held 2 s).</li>
 *   <li>resolvelate1214: every timed click 0.5 s late, for the whole board. resolvemany1214: a wrong lever, an extra
 *       click and every click late. resolvespoil1214: the first water run moves no door (the server disagreeing with the
 *       model). resolveprewater1214: two wrong levers before the water. resolveboard1/2/3-1214: the other three board
 *       markers on the room's own maze (their bundled clicks do not fit it, so the solver has to solve them itself, with the first
 *       click up within 1.5 s), one click 2 s late.</li>
 *   <li>nochatlate1222 (first timed click 0.6 s late) and nochatmiss1222 (first timed click not clicked for 2 s): the
 *       board is solved again for the late lever and nothing of the removed "Off the plan" chat family is in the chat
 *       window (water-offplan-line-1222; the jar before wrote "[Water Solver] Off the plan - ...").</li>
 *   <li>lag1222: every click on time over a connection of 300 ms, where a gate moves 6 ticks after its click in the player's
 *       view: the board must not be solved again.</li>
 *   <li>oneflow...1222 (water-oneflow-replan-1222): after a mistake the new clicks are a whole solution, made while the
 *       water runs. oneflowmany1222 (a wrong lever, an extra click and every click late: three missed times, after which
 *       the jar before gave one click per settle), oneflowlate1222 (one click 0.6 s late), oneflowtwice1222 (a lever
 *       clicked twice), oneflowduring1222 (a second wrong lever while the new clicks are worked out), onefloweach1222
 *       (each of the six levers clicked wrongly, one after the other, while there are clicks left to make). Each must show no "waiting for the water to
 *       settle" and no "next step" plan, only whole plans, every click of a plan for running water with its time, and
 *       new clicks within 3 s of the mistake.</li>
 *   <li>reaction...1222 (water-reaction-slider-1222): the first click of new clicks for running water is never sooner after
 *       they appear than Replan Reaction Time, and the board is solved when they are clicked at their times. reactionone1222
 *       (1 s, each of the six levers clicked wrongly), reactionmax1222 (3 s, a lever clicked twice), reactionzero1222 (0 s,
 *       as reactionone), reactionauto1222 (Auto Water Board with the setting at 3 s: it keeps its own 0.75 s).</li>
 *   <li>precision...1222 (water-precision-slider-1222): Optimized Solutions on with Timing Precision at the given ticks, on
 *       the sim's board 0 (a bundled fast set) or on it with another board's marker (none fits: solved live).
 *       precisionlate1222 (4 ticks, wool 034) and precisionedge1222 (2 ticks, wool 014): every timed click late by exactly
 *       the setting; the real water still finishes the board and nothing is solved again. precisionmiss1222 (4 ticks): the
 *       first timed click one tick later than that; the board is solved again and finished. precisionlag1222 (2 ticks): the
 *       same over a connection of 200 ms, where the new clicks have to be shown as many ticks early as a gate takes to move
 *       after its click: solved again once, not twice. precisionauto1222 (0) and
 *       precisionauto2-1222 (2 ticks): Auto Water Board on wool 034, done in under 300 ticks from the water (428 before).
 *       precisionlive1222 (2 ticks, board 1's marker): solved live, no slower than the usual solution.
 *       precisionspike1222 (1 tick, wool 014, on which no door moves soon after the late click: that would hold the call back):
 *       every click on time, but the server moves one gate late, as in a lag spike: that of the second timed click, or the first
 *       after it, that then loses the board by the solver's own model, by the least ticks (6 to 18) that do. The board is called
 *       lost within 70 ticks, not when the water has settled (about 220), and new clicks come; how long their search takes is up to
 *       the PC and only noted.
 *       precisionspike2-1223 (water-secondloss-1223): the same, and one of the new clicks is taken 10 ticks late or more as well, on
 *       all but a busy PC with no door moving between the two; both times the board is called lost within 70 ticks.
 *       precisionusual1223 (8 ticks, the usual setting, wool 013 with its bundled set): the same from the first timed click on, by 16
 *       ticks or more.
 *       precisionspoil1222 (2 ticks): resolvespoil1214 at a small step, the doors that do not follow the water do not have the
 *       board solved again without end. In all of them a click the server took off its time by more than the setting, which the
 *       case reads from the sim's own gates, may have the board solved again too. The solver's clock counts every ping of the
 *       sim in them, as on Hypixel ({@code ServerGates.everyPing}).</li>
 * </ul>
 * Every case must end with all five doors open and still open 10 s later, with no reset. The player is played by
 * teleporting to each lever and clicking when the solver shows it due.
 */
public final class SimWaterReplan1209Tests {

    private SimWaterReplan1209Tests() {
    }

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";

    private static SimPuzzleSolveTests.Spec spec(String slug, int seconds) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                "WaterSolverConfig", "SimWaterPuzzle", 0, false, seconds, SimPuzzleSolveTests.Approach.NONE,
                "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.planSerial");
    }

    /** What a case does to the board: nothing (the model cases), or one mistake of the player's. */
    enum Mistake { NONE, EARLY, LATE, TWICE, HISLOG, AUTOLATE, LATEALL, MANY, SPOIL, PREWATER, LATECLICK, DURING, EACH, LAG, LAGLATE, SPIKE, SPIKETWICE }

    /** The connection of the two lag cases, in ms from the server to the player. */
    private static int lagMs(Mistake mistake) {
        return mistake == Mistake.LAG ? 300 : mistake == Mistake.LAGLATE ? 200 : 0;
    }

    private static final String TIDY = "com.killer560.hub.chattidy.ChatTidy";

    /** Resets counted by a jar that still has them; 0 on one that has none. */
    private static int resets() {
        try {
            return (Integer) Class.forName(SOLVER).getMethod("recoverySerial").invoke(null);
        } catch (ReflectiveOperationException e) {
            return 0;
        }
    }

    /** The server ticks at which the sim's own gates moved: a click on time for the client can still land a tick or more off there. */
    private static final class ServerGates {
        private static final List<long[]> MOVES = new java.util.concurrent.CopyOnWriteArrayList<>(); // {server tick, lever ordinal, tick of the sim's water}
        /** The tick of the sim's water since which no door has been shut, -1 while one is. */
        private static volatile long allOpen;
        private static volatile boolean on;
        private static boolean hooked;
        private static long tick;
        private static int open;

        static void watch() {
            on = false;
            MOVES.clear();
            allOpen = -1;
            open = -1;
            on = true;
            everyPing(true);
            if (hooked) return;
            hooked = true;
            ServerLifecycleEvents.SERVER_STOPPING.register(server -> everyPing(false));
            ServerTickEvents.END_SERVER_TICK.register(server -> {
                tick++;
                if (!on) return;
                int now = read();
                long water = waterTick();
                for (int i = 0; open >= 0 && i < 7; i++) if (((now ^ open) & 1 << i) != 0) MOVES.add(new long[]{tick, i, water});
                open = now;
                if (!((java.util.Set<?>) sim("closed")).isEmpty()) allOpen = -1;
                else if (allOpen < 0) allOpen = water;
            });
        }

        /**
         * The sim pings once a server tick, and the mod's clock counts each of those pings on Hypixel only. Anywhere else it goes
         * over to the client's own ticks when they come in bursts, as on a busy PC, and those run several ticks off the water.
         */
        private static void everyPing(boolean on) {
            Mod.staticCall(CLOCK, "hypixelForTest", on ? Boolean.TRUE : (Object) null);
            Mod.setField(CLOCK, "testNanos", on ? Long.MIN_VALUE : 0L); // MIN_VALUE: not held to the wall clock either
        }

        private static final String CLOCK = "util.PerTickServerClock";

        static Object sim(String field) {
            try {
                java.lang.reflect.Field f = Class.forName(SIM).getDeclaredField(field);
                f.setAccessible(true);
                return f.get(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no " + field + " on the sim's Water Board", e);
            }
        }

        /** The clock of the sim's water; the server's own on a jar whose water has none. */
        private static long waterTick() {
            try {
                Object water = sim("water");
                return water == null ? tick : ((Number) ModUnderTest.call(water, "now", new Class<?>[0], new Object[0])).longValue();
            } catch (AssertionError e) {
                return tick;
            }
        }

        /**
         * Ticks from the water lever to the last door on Hypixel's board {@code real}: as the sim had it, then the soonest and the latest by the solver's
         * water model with every click taken at the tick the sim took it (or the one before: two can run between two reads). Null without a finished run.
         */
        static long[] lastDoor(int real, String wool) throws ReflectiveOperationException, java.io.IOException {
            on = false;
            int n = MOVES.size();
            int water = -1;
            int[] lever = new int[n];
            for (int i = 0; i < n; i++) {
                lever[i] = (int) MOVES.get(i)[1];
                if (lever[i] == 6 && water < 0) water = i;
            }
            if (water < 0 || allOpen < 0) return null;
            BlockPos a = (BlockPos) ModUnderTest.staticCall(SIM, "at", new Class<?>[]{int.class, int.class, int.class}, new Object[]{4, 58, 26});
            BlockPos b = (BlockPos) ModUnderTest.staticCall(SIM, "at", new Class<?>[]{int.class, int.class, int.class}, new Object[]{5, 58, 26});
            int turned = b.getX() > a.getX() ? 0 : b.getZ() > a.getZ() ? 90 : b.getX() < a.getX() ? 180 : 270;
            WaterBoards1223LogicTests.Water start = WaterBoards1223LogicTests.start(WaterBoards1223LogicTests.boards()[real], turned);
            java.util.Random random = new java.util.Random(1223);
            long from = MOVES.get(0)[2] - 10; // the first click comes on the model's tick 10; a gate is seen moved the tick after its click
            long[] out = {allOpen - MOVES.get(water)[2] + 1, Long.MAX_VALUE, Long.MIN_VALUE};
            for (int run = 0; run < 100; run++) {
                long[] at = new long[n];
                for (int i = 0; i < n; i++) at[i] = Math.max(i == 0 ? 1 : at[i - 1], MOVES.get(i)[2] - from - (run == 0 ? 0 : random.nextInt(2)));
                int done = WaterBoards1223LogicTests.done(start, WaterBoards1223LogicTests.shut(wool), new WaterBoards1223LogicTests.Clicks(lever, at, water));
                if (done < 0) continue;
                out[1] = Math.min(out[1], done - at[water]);
                out[2] = Math.max(out[2], done - at[water]);
            }
            return out;
        }

        private static int read() {
            Map<?, ?> out = (Map<?, ?>) sim("SLOT_OUT");
            int mask = 0;
            for (Map.Entry<?, ?> e : ((Map<?, ?>) sim("GATES")).entrySet()) mask |= pushed(out, (List<?>) e.getValue()) << ((Enum<?>) e.getKey()).ordinal();
            return mask | pushed(out, (List<?>) sim("WATER_GATE")) << 6;
        }

        private static int pushed(Map<?, ?> out, List<?> slots) {
            return !slots.isEmpty() && Boolean.TRUE.equals(out.get(ModUnderTest.call(slots.get(0), "face", new Class<?>[0], new Object[0]))) ? 1 : 0;
        }

        private static final java.util.regex.Pattern CLICK = java.util.regex.Pattern.compile("step advanced: (\\w+) lever clicked .*?, tick (\\d+), ");

        /** How many ticks later than the water lever's each click after it landed on the server, counted from the client's own ticks; null when the two do not pair up. */
        static List<Long> landed(List<String> log) {
            on = false;
            List<long[]> clicks = new java.util.ArrayList<>();
            for (String l : log) {
                java.util.regex.Matcher m = CLICK.matcher(l);
                if (m.find()) clicks.add(new long[]{Long.parseLong(m.group(2)), ((Enum<?>) ModUnderTest.enumValue(LEVER, m.group(1))).ordinal()});
            }
            if (clicks.size() != MOVES.size()) return null;
            List<Long> late = new java.util.ArrayList<>();
            long water = Long.MIN_VALUE;
            for (int i = 0; i < clicks.size(); i++) {
                if (clicks.get(i)[1] != MOVES.get(i)[1]) return null;
                long d = MOVES.get(i)[0] - clicks.get(i)[0];
                if (water != Long.MIN_VALUE) late.add(d - water);
                else if (clicks.get(i)[1] == 6) water = d;
            }
            return late;
        }
    }

    /** {the server's ticks watched, those in which the sim's water ran other than one tick of its own}: run by a client that hears of the ticks late, it does. */
    private static final class WaterSteps {
        private static volatile boolean on;
        private static boolean hooked;
        private static Object water;
        private static long last;
        private static int[] seen = {0, 0};

        static void watch() {
            seen = new int[]{0, 0};
            water = null;
            on = true;
            if (hooked) return;
            hooked = true;
            ServerTickEvents.END_SERVER_TICK.register(server -> {
                if (!on) return;
                Object now;
                try {
                    now = ServerGates.sim("water");
                } catch (AssertionError e) {
                    on = false; // a jar whose sim has no water of its own: vanilla's runs in the server's ticks
                    return;
                }
                long tick = now == null ? 0L : ((Number) ModUnderTest.call(now, "now", new Class<?>[0], new Object[0])).longValue();
                if (now != null && now == water) {
                    seen[0]++;
                    if (tick != last + 1) seen[1]++;
                }
                water = now;
                last = tick;
            });
        }
    }

    private static final String LEVER = "com.killer560.hub.puzzlesolvers.WaterBoards$LeverBlock";

    private static final class Live extends SolveExtra {
        private final String slots;
        private final Mistake mistake;
        private final int board;
        private final int lateBy;
        private int solvedT = -1;
        private int resets0;
        private int plans0;
        private int[] model;
        private String summary = "not evaluated";
        // the player
        private BlockPos at;
        private int arrived;
        private int openedAt = -1;
        private int injectStage;
        private int injectAt;
        private int holdUntil = -1;
        private boolean holdArmed;
        private int plansSeen;
        private int plansAtHold;
        private BlockPos lastClicked;
        private int lastClickT = -100;
        private int timedClicks;
        private int chestT = -1;
        private int lastT;
        /** LAG and LAGLATE: the gates open before the last click and its tick until one moves, and the most ticks any took. */
        private int gatesBefore;
        private int gateClickT = -1;
        private int slowestGate = -1;
        /** The case also reads the chat window: no line of the removed "Off the plan" family may be in it. */
        private final boolean noChat;
        private final java.util.Set<String> offPlanChat = new java.util.LinkedHashSet<>();
        /** The case also wants every new plan whole and made while the water runs (water-oneflow-replan-1222). */
        private final boolean oneFlow;
        /** Tick of a mistake no new plan has answered yet, the longest any took to be answered, and plans with an untimed click. */
        private int mistakeT = -1;
        private int worstAnswer = -1;
        private final List<String> untimed = new java.util.ArrayList<>();
        /** Replan Reaction Time in ticks, -1 to leave it; what it was before; and the least ticks from new clicks for running water being seen to the first of them. */
        private final int reaction;
        private int reactionBefore = -1;
        private long soonest = Long.MAX_VALUE;
        /** The ticks the solver itself leaves before the first new click while Auto Water Board is on, read as each new plan shows; -1 before one did. */
        private int autoWait = -1;
        /** Timing Precision in ticks with Optimized Solutions on, -1 to leave both; what they were; and how late each timed click was. */
        private final int precision;
        private int precisionBefore = -1;
        private boolean optimizedBefore;
        private final List<Long> lateness = new java.util.ArrayList<>();
        private long openedTick = -1;
        private long doneTick = -1;
        /**
         * SPIKE: the lever whose gate the server moves late and when it does, the tick of its click, how late, and how long after it new
         * clicks came. SPIKETWICE: the same again of one of the new clicks. On the solver's clock: client ticks bunch up on a busy PC.
         */
        private Object spiked;
        private long spikeDue;
        private long spikeTick = -1;
        private int spikeLag;
        private int spikeAnswer = -1;
        private long againTick = -1;
        private int againLag;
        private int againAnswer = -1;
        /** The click {@link #losingLag} was last asked about (its plan and its number), and the answer. */
        private int lagOf = -1;
        private int lag;
        /** Hypixel's own board by its identifier, -1 for the room's; the tick the solver said the last door opens by, and the one it did. */
        private final int real;
        private long finish = -1;
        private long lastDoor = -1;
        /** Auto Charge banks his still ticks through the board; what it had banked before the auto went on. */
        private boolean charge;
        private long banked0;
        /** Auto Water Board on one of Hypixel's boards with Optimized Solutions off: the most ticks from the water to the last door, 0 for no such case. */
        private int most;
        /** The solver's card is off through the whole board. */
        private boolean cardOff;
        /** The eye height the sim casts Auto Water Board's first warp from, NaN for its own: one too high lands it past the spot, one under the floor drops it. Then the tick to put it back. */
        private double castEye = Double.NaN;
        private int castBack = -1;
        private boolean castSet;
        private String doorsNow = "";
        /** Ticks from the board being read to a click being shown. */
        private int waited;
        /** The solver's model left to run on from a read with no gate about to move, and the tick of that read. */
        private Object ahead;
        private long aheadFrom;

        Live(int board, int real, String slots, Mistake mistake, boolean noChat, boolean oneFlow, int reaction, int precision) {
            this.real = real;
            this.reaction = reaction;
            this.precision = precision;
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
            this.oneFlow = oneFlow;
            this.lateBy = mistake != Mistake.LATEALL && mistake != Mistake.MANY ? 0 : precision < 0 ? 10 : precision;
            this.holdArmed = mistake == Mistake.LATE;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, slots});
            if (mistake == Mistake.SPOIL) ModUnderTest.staticCall(SIM, "spoilRunsForTest", new Class<?>[]{int.class}, new Object[]{1});
            if (reaction >= 0) reactionBefore = setReaction(reaction);
            if (precision >= 0) {
                Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
                optimizedBefore = ModUnderTest.getBoolean(cfg, "isOptimizedPath");
                ModUnderTest.set(cfg, "setOptimizedPath", true);
                try {
                    precisionBefore = (Integer) cfg.getClass().getMethod("getPrecisionTicks").invoke(cfg);
                    ModUnderTest.set(cfg, "setPrecisionTicks", precision);
                } catch (ReflectiveOperationException e) {
                    precisionBefore = -1; // a jar without the setting: its usual solutions are judged by the same times
                }
            }
            resets0 = resets();
            plans0 = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial");
            plansSeen = plans0;
        }

        /** The eye height the sim's next etherwarps are cast from. */
        private static void castEye(double eye) {
            try {
                Class.forName("com.killer560.hub.roomsim.SimAbilities").getField("etherwarpEyeForTest").setDouble(null, eye);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("the sim's etherwarp eye", e);
            }
        }

        private static final java.util.regex.Pattern CLIENT_TICK = java.util.regex.Pattern.compile(" tick=(\\d+)");

        /** The client tick of the first line with {@code what}, -1 without one. */
        private static long tickOf(List<String> log, String what) {
            for (String l : log) {
                java.util.regex.Matcher m = CLIENT_TICK.matcher(l);
                if (l.contains(what) && m.find()) return Long.parseLong(m.group(1));
            }
            return -1;
        }

        /** The first warp went past its spot or nowhere: seen at once, and the first lever clicked soon after. */
        private String castVerdict() {
            List<String> log = LogTap.since(mark).stream().filter(l -> l.contains("[AutoPuzzles] Water:")).toList();
            boolean past = castEye > 0;
            long from = tickOf(log, "out of reach from");
            long click = tickOf(log, "click detail");
            boolean refused = LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] etherwarp refused"));
            boolean seen = log.stream().anyMatch(l -> l.contains(past ? " instead, " : "sending the use again"));
            summary += "; the first warp " + (past ? "cast from too high" : "dropped") + ": first lever " + (click - from) + " ticks after it was decided, seen " + seen;
            if (from < 0 || click < 0 || castBack < 0) return "no warp to a lever went out: the case did not act";
            if (!past && !refused) return "the sim did not drop the warp: the case did not act";
            if (click - from > 30) return "the first lever was clicked " + (click - from) + " ticks after its warp " + (past ? "landed past the spot" : "was dropped") + " (want 30 at most)";
            return seen ? null : "the log does not name the warp that " + (past ? "landed elsewhere" : "was sent again") + ": the case did not act";
        }

        /** Sets Replan Reaction Time and gives what it was; -1 on a jar without it, whose new clicks are then judged by the same times. */
        private static int setReaction(int ticks) {
            Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
            try {
                int before = (Integer) cfg.getClass().getMethod("getReplanReactionTicks").invoke(cfg);
                ModUnderTest.set(cfg, "setReplanReactionTicks", ticks);
                return before;
            } catch (ReflectiveOperationException e) {
                return -1;
            }
        }

        /** As the recovery cases: cycle the solver once the client has the forced board, so it reads what the room shows. */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            if (charge) {
                SimAcPlanMw1203Tests.setMode(ctx, "blink");
                SimAcPlanMw1203Tests.drain(ctx, true);
                ctx.waitTicks(30);
                banked0 = SimAcPlanMw1203Tests.charged(ctx);
            }
            Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setEnabled", false);
                ModUnderTest.staticCall(SOLVER, "forgetBoard");
            });
            ctx.waitTicks(3);
            if (real >= 0) writeMaze(ctx);
            if (most > 0) ctx.runOnClient(mc -> {
                optimizedBefore = ModUnderTest.getBoolean(cfg, "isOptimizedPath");
                ModUnderTest.set(cfg, "setOptimizedPath", false);
            });
            if (cardOff) {
                ServerGates.watch();
                return;
            }
            // 10 minutes without a key the client draws 10 frames a second, and with a tick a frame everything runs at half speed.
            ctx.runOnClient(mc -> mc.getFramerateLimitTracker().onInputReceived());
            if (precision >= 0 || real >= 0) ServerGates.watch(); // the board is built: its gates only move for clicks from here on
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            for (int t = 0; t < 60 && ctx.computeOnClient(mc -> (Integer) Mod.field(SOLVER, "patternIdentifier")) == -1; t++) ctx.waitTicks(1);
            // The last room's water must not have run on into this one: a cell left over has the board searched instead of its clicks shown at once.
            String stray = ctx.computeOnClient(mc -> String.valueOf(plane())).lines().limit(26).skip(3).filter(r -> r.matches("[#.1-7SFa-g]{25}") && r.matches(".*[1-7SFa-g].*"))
                    .collect(java.util.stream.Collectors.joining(" / "));
            if (!stray.isEmpty()) throw new AssertionError("the new room holds water below its shut gate: " + stray);
            while (waited < 200 && ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "nextClick")) == null) {
                ctx.waitTicks(1);
                waited++;
            }
            if (lagMs(mistake) > 0) {
                WaterSteps.watch();
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(lagMs(mistake)));
            }
            // The chat window keeps 100 lines: emptied, so every line read from it was written during this board.
            if (noChat) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.chat(mc).clearMessages(false));
        }

        /** Writes one of Hypixel's boards over the room's own on the server, gate by gate with the room's own blocks, and has the sim start on it. */
        private void writeMaze(ClientGameTestContext ctx) {
            java.util.concurrent.atomic.AtomicReference<Object> done = new java.util.concurrent.atomic.AtomicReference<>();
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
                try {
                    writeMaze(mc.getSingleplayerServer().overworld());
                    done.set(true);
                } catch (Throwable e) {
                    done.set(e);
                }
            }));
            ctx.waitFor(mc -> done.get() != null, 200);
            if (done.get() instanceof Throwable e) throw new AssertionError("Hypixel's board " + real + " was not written", e);
            ctx.waitTicks(10); // its blocks reach the client
        }

        private void writeMaze(net.minecraft.server.level.ServerLevel level) throws java.io.IOException {
            WaterBoards1223LogicTests.Board maze = WaterBoards1223LogicTests.boards()[real];
            var blocks = List.of(net.minecraft.world.level.block.Blocks.COAL_BLOCK, net.minecraft.world.level.block.Blocks.GOLD_BLOCK,
                    net.minecraft.world.level.block.Blocks.QUARTZ_BLOCK, net.minecraft.world.level.block.Blocks.DIAMOND_BLOCK,
                    net.minecraft.world.level.block.Blocks.EMERALD_BLOCK, net.minecraft.world.level.block.Blocks.TERRACOTTA,
                    net.minecraft.world.level.block.Blocks.LAPIS_BLOCK);
            var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            var water = net.minecraft.world.level.block.Blocks.WATER.defaultBlockState();
            // {behind an extended piston, behind a retracted one}: read before the sim reads the new board, which starts by forgetting them.
            BlockState[] piston = {(BlockState) Mod.field(SIM, "pistonOut"), (BlockState) Mod.field(SIM, "pistonIn")};
            BlockState[] power = {(BlockState) Mod.field(SIM, "powerOn"), (BlockState) Mod.field(SIM, "powerOff")};
            BlockState head = (BlockState) Mod.field(SIM, "headState");
            int[] lever = new int[650];
            java.util.Arrays.fill(lever, -1);
            for (int k = 0; k < maze.gates().length; k++) for (int cell : maze.gates()[k]) lever[cell] = k;
            for (int cell = 0; cell < lever.length; cell++) {
                char c = maze.rows()[25 - cell / 25].charAt(cell % 25);
                BlockState ore = lever[cell] < 0 ? stone : blocks.get(lever[cell]).defaultBlockState();
                boolean out = lever[cell] >= 0 && c == '#';
                put(level, cell, 26, c == '#' ? ore : c == '.' ? air
                        : water.setValue(net.minecraft.world.level.block.LiquidBlock.LEVEL, c == 'S' ? 0 : c == 'F' ? 8 : 8 - (c - '0')));
                put(level, cell, 27, out ? head : ore);
                put(level, cell, 28, lever[cell] < 0 ? stone : piston[out ? 0 : 1]);
                put(level, cell, 29, power[out ? 0 : 1]);
            }
            ModUnderTest.staticCall(SIM, "arm", new Class<?>[]{net.minecraft.server.level.ServerLevel.class}, new Object[]{level});
        }

        /** As the sim writes its board: the client is told, and nothing beside the block is. */
        private static void put(net.minecraft.server.level.ServerLevel level, int cell, int z, BlockState state) {
            BlockPos pos = (BlockPos) ModUnderTest.staticCall(SIM, "at", new Class<?>[]{int.class, int.class, int.class}, new Object[]{cell % 25 + 4, cell / 25 + 58, z});
            level.setBlock(pos, state, net.minecraft.world.level.block.Block.UPDATE_CLIENTS | net.minecraft.world.level.block.Block.UPDATE_SKIP_ALL_SIDEEFFECTS);
        }

        /** The solver's reading of the water plane; null without a board, and on the jar before it had one. */
        private static Object plane() {
            Object board = Mod.field(SOLVER, "live");
            try {
                return board == null ? null : Mod.field(board, "plane");
            } catch (AssertionError e) {
                return null;
            }
        }

        /** Runs the solver's water model on from one read of the board to another 20 ticks or more later, with no gate moving between, and counts the cells where the real water is not where it says. */
        private void checkModel() {
            Object plane = plane();
            if (plane == null || openedAt < 0) return;
            long now = (Long) Mod.call(plane, "readTick");
            long moved = (Long) Mod.field(plane, "gateMovedAt");
            if (ahead != null && moved > aheadFrom) ahead = null;
            if (ahead == null) {
                if (now - moved < 10) return;
                ahead = Mod.call(plane, "model");
                aheadFrom = now;
            } else if (now - aheadFrom >= 20) {
                WaterBoards1223LogicTests.Water run = new WaterBoards1223LogicTests.Water(ahead);
                for (long i = aheadFrom; i < now; i++) run.step();
                byte[] kind = (byte[]) Mod.field(plane, "kind");
                int off = 0;
                for (int i = 0; i < kind.length; i++) if (kind[i] != run.kind[i]) off++;
                if (off > 3) {
                    StringBuilder where = new StringBuilder();
                    for (int i = 0; i < kind.length; i++) if (kind[i] != run.kind[i]) where.append(' ').append(i % 25).append(',').append(i / 25).append(':').append(kind[i]).append('/').append(run.kind[i]);
                    System.out.println("[model check] off at " + off + " cells, read at " + aheadFrom + " and " + now + ", a gate last moved at " + moved + " (cell:real/model):" + where);
                }
                if (model == null) model = new int[3];
                model[0]++;
                if (off > 3) model[1]++;
                model[2] = Math.max(model[2], off);
                ahead = null;
            }
        }

        /** The tick the solver says the last door opens by; -1 on the jar before it said so. */
        private static long finishTick() {
            try {
                return (Long) ModUnderTest.staticCall(SOLVER, "finishTick");
            } catch (AssertionError e) {
                return -1;
            }
        }

        /** Notes every chat-window line of the removed family: "Off the plan - ...", with either of its two endings. */
        @SuppressWarnings("unchecked")
        private void scanChat(ClientGameTestContext ctx) {
            List<String> lines = ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(TIDY, "testChatLines",
                    new Class<?>[]{int.class}, new Object[]{100}));
            for (String l : lines) {
                String s = l.toLowerCase(java.util.Locale.ROOT);
                if (s.contains("off the plan") || s.contains("let the water settle") || s.contains("clicks shown are new")) offPlanChat.add(l);
            }
        }

        @Override
        boolean satisfied() {
            return solvedT >= 0 && lastT >= solvedT + 200 && (!autoOff() || chestT >= 0);
        }

        @Override
        boolean autoOff() {
            return mistake != Mistake.NONE && mistake != Mistake.AUTOLATE;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            lastT = t;
            if (!Double.isNaN(castEye)) {
                // Only now: the trip into the room warps with the sim's own eye.
                if (!castSet && LogTap.since(mark).stream().anyMatch(l -> l.contains("Water: repositioning onto"))) {
                    castSet = true;
                    castEye(castEye);
                }
                if (castBack < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("Water: warp sent onto"))) castBack = t + 2;
                if (t == castBack) castEye(Double.NaN);
            }
            if (noChat && t % 10 == 0) scanChat(ctx);
            ctx.runOnClient(mc -> checkModel());
            if (gateClickT >= 0 && openGates(ctx) != gatesBefore) {
                slowestGate = Math.max(slowestGate, t - gateClickT);
                gateClickT = -1;
            }
            int plans = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "planSerial"));
            long opened = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getOpenedWaterTick"));
            long now = spikes() ? ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter")) : 0;
            if (plans > plansSeen) {
                if (mistake == Mistake.HISLOG && plansSeen == plans0 && injectStage >= 2) holdArmed = true;
                plansSeen = plans;
                if (oneFlow || reaction >= 0) newPlan(ctx, t, opened);
                if (spikeTick >= 0 && spikeAnswer < 0) spikeAnswer = (int) (now - spikeTick);
                else if (againTick >= 0 && againAnswer < 0) againAnswer = (int) (now - againTick);
            }
            if (spiked != null && now >= spikeDue) {
                moveGate(ctx, spiked);
                spiked = null;
            }
            if (opened != -1 && openedAt < 0) {
                openedAt = t;
                openedTick = opened;
            }
            if (real >= 0) {
                if (finish < 0 && openedAt >= 0 && t >= openedAt + 10) finish = ctx.computeOnClient(mc -> finishTick());
                String doors = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
                if (!doors.equals(doorsNow) && doors.equals("0,0,0,0,0")) lastDoor = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
                doorsNow = doors;
            }
            if (solvedAt >= 0) {
                if (solvedT < 0) {
                    solvedT = t;
                    doneTick = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
                }
                if (autoOff() && chestT < 0) { // stand on Auto Water's chest spot, so Secret Aura can take the reward
                    BlockPos chest = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM, "rewardChestPos"));
                    if (chest != null) SimPuzzleRoundTests.serverTeleport(ctx, chest.getX() + 0.5, chest.getY() + 2, chest.getZ() + 0.5);
                    chestT = t;
                }
                return;
            }
            if (mistake == Mistake.AUTOLATE) {
                autoLate(ctx, t);
            } else if (autoOff()) {
                play(ctx, t, opened);
            }
        }

        /** New clicks are up: how long the mistake waited for them, and whether each click of a plan for running water has its time. */
        @SuppressWarnings("unchecked")
        private void newPlan(ClientGameTestContext ctx, int t, long opened) {
            if (mistakeT >= 0) worstAnswer = Math.max(worstAnswer, t - mistakeT);
            mistakeT = -1;
            if (opened == -1) return; // clicks for water at rest start at a click of his own
            if (mistake == Mistake.AUTOLATE) autoWait = Math.max(autoWait, ctx.computeOnClient(mc ->
                    (Integer) ModUnderTest.staticCall(SOLVER, "reaction", new Class<?>[0], new Object[0])));
            List<Object> clicks = ctx.computeOnClient(mc -> (List<Object>) ModUnderTest.staticCall(SOLVER, "upcomingClicks"));
            if (!clicks.isEmpty()) {
                double first = (Double) ModUnderTest.call(clicks.get(0), "time", new Class<?>[0], new Object[0]);
                long tick = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
                soonest = Math.min(soonest, opened + Math.round(first * 20) - tick);
            }
            StringBuilder times = new StringBuilder();
            boolean bad = false; // none listed: a click of his own has them worked out again already
            for (Object c : clicks) {
                double time = (Double) ModUnderTest.call(c, "time", new Class<?>[0], new Object[0]);
                times.append(times.length() == 0 ? "" : " ").append(time);
                bad |= time <= 0.0;
            }
            if (bad) untimed.add("plan " + (plansSeen - plans0) + " at tick " + t + ": [" + times + "]");
        }

        /**
         * Keeps Auto Water Board from its first timed click: switched off for 110 ticks, or with a reaction time set held by
         * his open inventory for 80, because the new clicks are his own to make (and wait for him) while it is off.
         */
        private void autoLate(ClientGameTestContext ctx, int t) {
            Object cfg = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 5) {
                if (reaction >= 0) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, new InventoryScreen(mc.player)));
                else ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", false));
                injectStage = 1;
                injectAt = t;
            } else if (injectStage == 1 && t >= injectAt + (reaction >= 0 ? 80 : 110)) {
                if (reaction >= 0) ctx.runOnClient(mc -> dev.testkit.compat.McCompat.setScreen(mc, null));
                else ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoWaterEnabled", true));
                injectStage = 2;
            }
        }

        private void play(ClientGameTestContext ctx, int t, long opened) {
            if (injected(ctx, t)) return;
            Object next = ctx.computeOnClient(mc -> ModUnderTest.staticCall(SOLVER, "nextClick"));
            if (next == null) return;
            BlockPos pos = (BlockPos) ModUnderTest.call(next, "pos", new Class<?>[0], new Object[0]);
            double time = (Double) ModUnderTest.call(next, "time", new Class<?>[0], new Object[0]);
            boolean water = Boolean.TRUE.equals(ModUnderTest.call(next, "water", new Class<?>[0], new Object[0]));
            if (!goTo(ctx, t, pos)) return;
            long tick = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(SOLVER, "getTickCounter"));
            long late = time <= 0.0 ? 0 : (mistake == Mistake.LATECLICK || mistake == Mistake.LAGLATE) && timedClicks == 0 ? precision < 0 ? 12 : precision + 1 : lateBy;
            boolean due = water ? opened == -1 || tick >= opened + Math.round(time * 20) + late
                    : time == 0.0 || opened != -1 && tick >= opened + Math.round(time * 20) + late;
            if ((mistake == Mistake.LATEALL || spikes()) && precision >= 0 && opened != -1 && time > 0.0 && tick >= opened + Math.round(time * 20) + late - 1
                    && t >= lastClickT + 2 && !aimedAt(ctx, pos)) {
                click(ctx, t, pos); // only turns the body: the click itself then goes on the very tick
                return;
            }
            if (spikes() && opened != -1 && time > 0.0 && lagOf != plansSeen * 100 + timedClicks && tick >= opened + Math.round(time * 20) - 8) {
                lagOf = plansSeen * 100 + timedClicks;
                lag = timedClicks == 0 && precision < 8 ? 0 : losingLag(ctx, spikeAnswer >= 0 ? 10 : precision < 8 ? 6 : 16);
            }
            if (!due || t < lastClickT + 3) return;
            if (holdArmed && opened != -1 && time > 0.0) {
                holdArmed = false;
                holdUntil = t + (mistake == Mistake.LATE ? 40 : 32);
                plansAtHold = plansSeen;
            }
            if (holdUntil >= 0 && t < holdUntil && plansSeen == plansAtHold) return; // a new plan ends the hold
            if (click(ctx, t, pos) && opened != -1 && time > 0.0) {
                timedClicks++;
                lateness.add(tick - opened - Math.round(time * 20));
                if (late > 8) mistakeT = t; // later than any plan's margin: new clicks have to follow
                if (spikes() && lag > 0 && spikeTick < 0) {
                    holdGate(ctx, pos, tick + lag);
                    spikeTick = tick;
                    spikeLag = lag;
                } else if (mistake == Mistake.SPIKETWICE && lag > 0 && spikeAnswer >= 0 && againTick < 0) {
                    holdGate(ctx, pos, tick + lag);
                    againTick = tick;
                    againLag = lag;
                }
            }
        }

        private boolean spikes() {
            return mistake == Mistake.SPIKE || mistake == Mistake.SPIKETWICE;
        }

        /**
         * How many ticks late, {@code least} to 18 (the solver gives a gate 20), the server has to take the next click for the board to be lost
         * by the solver's own water model; 0 if it finishes all the same. The clicks shown turn on how fast this PC searched, so no fixed one does.
         */
        @SuppressWarnings("unchecked")
        private static int losingLag(ClientGameTestContext ctx, int least) {
            return ctx.computeOnClient(mc -> {
                try {
                    Class<?>[] none = new Class<?>[0];
                    Object board = Mod.field(SOLVER, "live");
                    Object plane = plane();
                    int[][] gap = (int[][]) ModUnderTest.staticCall(SOLVER, "leverGaps", new Class<?>[]{int.class}, new Object[]{ModUnderTest.staticCall(SOLVER, "tolerance")});
                    int shut = (Integer) ModUnderTest.staticCall(SOLVER, "shutDoors", new Class<?>[]{net.minecraft.world.level.Level.class, int[].class},
                            new Object[]{mc.level, ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel", "currentRoomClayAndRotation")});
                    List<List<Object>> left = (List<List<Object>>) ModUnderTest.staticCall(SOLVER, "carriedSeeds",
                            new Class<?>[]{long.class, long.class, int[][].class, int.class}, new Object[]{Mod.call(plane, "readTick"), 1L, gap, 0});
                    if (shut < 0 || left.isEmpty()) return 0;
                    Object model = ModUnderTest.call(board, "model", none, new Object[0]);
                    Object planner = Class.forName("com.killer560.hub.puzzlesolvers.WaterReplanner").getConstructor(int[].class, int[][].class, long.class)
                            .newInstance(Mod.field(plane, "outlets"), gap, Long.MAX_VALUE);
                    for (int late = least; late <= 18; late++) {
                        List<Object> clicks = new java.util.ArrayList<>(left.get(0));
                        Object next = clicks.remove(0);
                        long due = (Long) ModUnderTest.call(next, "tick", none, new Object[0]) + late;
                        int at = 0;
                        while (at < clicks.size() && (Long) ModUnderTest.call(clicks.get(at), "tick", none, new Object[0]) <= due) at++;
                        clicks.add(at, next.getClass().getConstructor(int.class, long.class).newInstance(ModUnderTest.call(next, "lever", none, new Object[0]), due));
                        if (Boolean.TRUE.equals(ModUnderTest.call(planner, "lost", new Class<?>[]{model.getClass(), int.class, List.class}, new Object[]{model, shut, clicks}))) return late;
                    }
                    return 0;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("the solver's water model could not be asked", e);
                }
            });
        }

        /** The gate the click on {@code pos} just moved is put back before the server ticks, and moved again at {@code due}. */
        private void holdGate(ClientGameTestContext ctx, BlockPos pos, long due) {
            List<BlockPos> levers = ctx.computeOnClient(mc -> leverPositions());
            spiked = enumAt(levers.indexOf(pos));
            moveGate(ctx, spiked);
            spikeDue = due;
        }

        @SuppressWarnings("unchecked")
        private static List<BlockPos> leverPositions() {
            return (List<BlockPos>) ModUnderTest.staticCall(SOLVER, "leverPositionsForTest");
        }

        private static Object enumAt(int ordinal) {
            try {
                return Class.forName(LEVER).getEnumConstants()[ordinal];
            } catch (ClassNotFoundException e) {
                throw new AssertionError("no " + LEVER, e);
            }
        }

        /** Moves a lever's blocks on the server the way its click does, with no click. */
        private static void moveGate(ClientGameTestContext ctx, Object lever) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM, "toggleGate", new Class<?>[]{net.minecraft.server.MinecraftServer.class, ((Enum<?>) lever).getDeclaringClass()},
                    new Object[]{mc.getSingleplayerServer(), lever}));
        }

        /** Whether the look last told to the server meets {@code pos}: a lever click it does not meet turns the body and goes a tick later. */
        private static boolean aimedAt(ClientGameTestContext ctx, BlockPos pos) {
            return ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall("com.killer560.hub.autopuzzles.AutoPuzzleUtil", "aimedAt",
                    new Class<?>[]{net.minecraft.client.player.LocalPlayer.class, BlockPos.class}, new Object[]{mc.player, pos})));
        }

        /** The case's own mistake; true while it is busy with it. */
        private boolean injected(ClientGameTestContext ctx, int t) {
            int before = lastClickT;
            boolean busy = inject(ctx, t);
            if (lastClickT != before) mistakeT = t;
            return busy;
        }

        private boolean inject(ClientGameTestContext ctx, int t) {
            List<BlockPos> levers = ctx.computeOnClient(mc -> leverPositions());
            switch (mistake) {
                case EARLY -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 10) {
                        if (goTo(ctx, t, levers.get(3)) && click(ctx, t, levers.get(3))) injectStage = 1;
                        return injectStage == 0;
                    }
                }
                case TWICE -> {
                    if (injectStage == 0 && timedClicks == 1 && lastClicked != null && t >= lastClickT + 8) {
                        if (goTo(ctx, t, lastClicked) && click(ctx, t, lastClicked)) injectStage = 1;
                        return injectStage == 0;
                    }
                }
                case HISLOG -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 15) {
                        if (goTo(ctx, t, levers.get(6)) && click(ctx, t, levers.get(6))) injectStage = 2;
                        return injectStage == 0;
                    }
                }
                case MANY -> {
                    if (injectStage == 0 && openedAt >= 0 && t >= openedAt + 10) {
                        if (goTo(ctx, t, levers.get(3)) && click(ctx, t, levers.get(3))) {
                            injectStage = 1;
                            injectAt = t;
                        }
                        return injectStage == 0;
                    }
                    if (injectStage == 1 && t >= injectAt + 120 && lastClicked != null) {
                        if (goTo(ctx, t, lastClicked) && click(ctx, t, lastClicked)) injectStage = 2;
                        return injectStage == 1;
                    }
                }
                case PREWATER -> {
                    if (injectStage < 2 && openedAt < 0 && t >= 20) {
                        BlockPos wrong = levers.get(injectStage == 0 ? 5 : 0);
                        if (goTo(ctx, t, wrong) && t >= lastClickT + 3 && click(ctx, t, wrong)) injectStage++;
                        return true;
                    }
                }
                case DURING -> {
                    // A wrong lever, then another 8 ticks on: the second lands while the new clicks are worked out.
                    if (injectStage < 2 && openedAt >= 0 && t >= (injectStage == 0 ? openedAt + 10 : injectAt + 8)) {
                        BlockPos wrong = levers.get(injectStage == 0 ? 3 : 0);
                        if (goTo(ctx, t, wrong) && click(ctx, t, wrong)) {
                            injectStage++;
                            injectAt = t;
                        }
                        return true;
                    }
                }
                case EACH -> {
                    // Each of the six levers in turn, 3 s apart, his own clicks going on in between. None with no click left to make: the last door
                    // is opening then, which solves the board, and the wrong lever's water shuts one later with nobody to open it again.
                    if (injectStage < 6 && openedAt >= 0 && t >= (injectStage == 0 ? openedAt + 10 : injectAt + 60)
                            && !ctx.computeOnClient(mc -> (List<?>) ModUnderTest.staticCall(SOLVER, "upcomingClicks")).isEmpty()) {
                        BlockPos wrong = levers.get(injectStage);
                        if (goTo(ctx, t, wrong) && t >= lastClickT + 3 && click(ctx, t, wrong)) {
                            injectStage++;
                            injectAt = t;
                        }
                        return true;
                    }
                }
                default -> { }
            }
            return false;
        }

        /** Stands at {@code pos}; true once he has stood there a few ticks. */
        private boolean goTo(ClientGameTestContext ctx, int t, BlockPos pos) {
            if (!pos.equals(at)) {
                SimPuzzleRoundTests.serverTeleport(ctx, pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5);
                at = pos;
                arrived = t;
                return false;
            }
            return t >= arrived + 3;
        }

        /** The solver's own read of which levers' gates are open. */
        private static int openGates(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                Object plane = plane();
                return plane == null ? 0 : (Integer) Mod.call(plane, "gateMask");
            });
        }

        private boolean click(ClientGameTestContext ctx, int t, BlockPos pos) {
            int gates = lagMs(mistake) > 0 ? openGates(ctx) : 0;
            boolean ok = ctx.computeOnClient(mc -> Boolean.TRUE.equals(ModUnderTest.staticCall(AUTO, "leverClickForTest",
                    new Class<?>[]{BlockPos.class}, new Object[]{pos})));
            if (ok) {
                if (lagMs(mistake) > 0) {
                    gatesBefore = gates;
                    gateClickT = t;
                }
                lastClicked = pos;
                lastClickT = t;
            }
            return ok;
        }

        @Override
        void end() {
            ModUnderTest.staticCall(SIM, "clearForTest");
            if (!Double.isNaN(castEye)) castEye(Double.NaN);
            if (reactionBefore >= 0) setReaction(reactionBefore);
            if (precision >= 0 || most > 0) {
                Object cfg = ModUnderTest.config("com.killer560.hub.puzzlesolvers.WaterSolverConfig");
                ModUnderTest.set(cfg, "setOptimizedPath", optimizedBefore);
                if (precisionBefore >= 0) ModUnderTest.set(cfg, "setPrecisionTicks", precisionBefore);
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            if (charge) {
                long banked = SimAcPlanMw1203Tests.charged(ctx);
                SimAcPlanMw1203Tests.drain(ctx, false);
                SimAcPlanMw1203Tests.setMode(ctx, "off");
                if (banked0 <= 0 || banked <= banked0) return "Auto Charge banked nothing during the board (" + banked0 + " -> " + banked + ")";
            }
            int resets = resets() - resets0;
            int plans = (Integer) ModUnderTest.staticCall(SOLVER, "planSerial") - plans0;
            String plan = (String) ModUnderTest.staticCall(SOLVER, "lastPlanForTest");
            String doors = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
            long resetLines = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")
                    && (l.contains("resetting the board") || l.contains("Board failed"))).count();
            end();
            String checks = model == null ? "no model checks" : "model checked " + model[0] + "x against the real water, "
                    + model[1] + " off, worst " + model[2] + " blocks";
            summary = (real >= 0 ? "Hypixel's board " + real : "board " + board) + " wool " + slots + ", " + mistake + ": first click up " + waited
                    + " ticks after the board was read, solved " + (solvedAt >= 0) + ", doors 10 s later "
                    + doors + ", " + resets + " reset(s), " + plans + " new plan(s) (" + plan + "); " + checks;
            if (real >= 0) {
                String wrong = realVerdict(solvedAt);
                if (wrong == null && !Double.isNaN(castEye)) wrong = castVerdict();
                if (wrong != null) return wrong;
            }
            // A board its bundled clicks finish shows them the tick it is read; another marker's has to be solved first.
            if (waited > (board > 0 ? 30 : 1)) return "no click was shown for " + waited + " ticks after the board was read";
            if (noChat) {
                scanChat(ctx);
                long resolves = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver] plan ")
                        && (l.contains(" late - solving from tick") || l.contains("not clicked in time - solving from tick"))).count();
                summary += "; " + resolves + " re-solve(s) for the late lever, \"Off the plan\" chat lines: " + offPlanChat;
                if (resolves == 0) return "the board was never solved again for the late lever: the case did not act";
                if (!offPlanChat.isEmpty()) return "Water Board Solver wrote in chat: " + offPlanChat;
            }
            if (lagMs(mistake) > 0) {
                boolean steps = WaterSteps.on;
                WaterSteps.on = false;
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                long astray = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver] plan ")
                        && l.contains("the water went another way than planned - solving from tick")).count();
                summary += "; the slowest gate moved " + slowestGate + " ticks after its click, solved again " + astray
                        + " time(s) for water said to go another way, the sim's water ran other than one tick in " + WaterSteps.seen[1] + " of " + WaterSteps.seen[0] + " server ticks";
                if (steps && (WaterSteps.seen[0] < 200 || WaterSteps.seen[1] > 0)) return "the sim's water ran other than one tick in " + WaterSteps.seen[1] + " of the " + WaterSteps.seen[0]
                        + " server ticks watched (want 200 or more, each with one): a late line shows it out of step with the ticks he counts";
                if (slowestGate < lagMs(mistake) / 50 - 1) return "no gate moved " + (lagMs(mistake) / 50 - 1) + " or more ticks after its click (" + slowestGate + "): the case did not act";
                if (astray != 0) return "every " + (mistake == Mistake.LAG ? "" : "other ") + "click was on time, but the board was solved again " + astray + " time(s): the water went another way than planned";
            }
            if (oneFlow) {
                List<String> log = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")).toList();
                long settle = log.stream().filter(l -> l.contains("waiting for the water to settle")).count();
                long steps = log.stream().filter(l -> l.contains(": next step - solving from tick")).count();
                long running = log.stream().filter(l -> l.contains("- solving from tick") && l.contains("water running")).count();
                List<String> partial = log.stream().filter(l -> l.contains(" - new clicks ") && l.contains("(done at +-")).toList();
                long whole = log.stream().filter(l -> l.contains(" - new clicks ") && !l.contains("(done at +-")).count();
                summary += "; one flow: " + running + " search(es) from running water, " + whole + " whole plan(s), " + partial.size()
                        + " that do not finish the board, " + settle + " wait(s) for the water to settle, " + steps
                        + " next-step plan(s), slowest answer to a mistake " + worstAnswer + " ticks, plans with an untimed click " + untimed;
                if (running == 0 || whole == 0 || worstAnswer < 0) return "no mistake was answered with new clicks from running water: the case did not act";
                if (settle != 0) return "the solver waited for the water to settle " + settle + " time(s) instead of giving the clicks";
                if (steps != 0 || !partial.isEmpty()) {
                    return "the solver gave " + (steps + partial.size()) + " plan(s) that do not finish the board (one click at a time): " + partial;
                }
                if (!untimed.isEmpty()) return "new clicks for running water without a time on every click: " + untimed;
                if (worstAnswer > 60) return "new clicks came " + worstAnswer + " ticks after a mistake (want 60 at most)";
            }
            if (reaction >= 0) {
                String wrong = reactionVerdict();
                if (wrong != null) return wrong;
            }
            if (precision >= 0) {
                String wrong = precisionVerdict(solvedAt, plans);
                if (wrong != null) return wrong;
            }
            if (resets != 0 || resetLines != 0) return "the board was reset (" + resets + ", " + resetLines + " log lines)";
            if (solvedAt < 0) return "the board did not solve by its real water";
            if (!doors.equals("0,0,0,0,0")) return "a door is shut 10 s after the board was solved: " + doors;
            int checked = precision >= 0 ? 3 : 5; // a check needs 20 ticks with no click and no gate moving: the clicks of a fast set leave few
            if (model == null || model[0] < checked) return "the water model was checked " + (model == null ? 0 : model[0]) + " times (want " + checked + "+)";
            // a client that stood still for some ticks reads the water late, which spoils the check it falls in: 1223-logic-water-boards has the exact one
            if (model[1] * 5 > model[0] || mistake == Mistake.NONE && model[1] > 1) return "the water model did not match the real water: " + checks;
            boolean needsPlan = mistake != Mistake.NONE && mistake != Mistake.PREWATER && mistake != Mistake.LAG
                    && (mistake != Mistake.LATEALL || precision >= 0 && plans > 0);
            return needsPlan && (plans < 1 || plan == null) ? "no new plan was made after the mistake" : null;
        }

        private static final java.util.regex.Pattern DONE = java.util.regex.Pattern.compile(", done (-?\\d+) ticks after the water");

        /** One of Hypixel's own boards: its bundled clicks, nothing worked out again, and the last door open when the solver said. */
        private String realVerdict(int solvedAt) {
            List<String> log = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")).toList();
            int at = -1;
            for (int i = 0; i < log.size(); i++) if (log.get(i).contains(" wool slots " + slots + " optimizedPath=")) at = i; // the last: the room's own board was read before it
            String read = at < 0 ? "never" : log.get(at).substring(log.get(at).indexOf("[WaterSolver]"));
            long searches = at < 0 ? 0 : log.subList(at, log.size()).stream().filter(l -> l.contains(" - solving from tick ")).count();
            java.util.regex.Matcher m = DONE.matcher(read);
            long planned = m.find() ? Long.parseLong(m.group(1)) : -1;
            long took = solvedAt < 0 || openedTick < 0 ? -1 : doneTick - openedTick;
            summary += "; read: " + read + "; " + searches + " search(es) after that; all doors open " + took + " ticks after the water, for good "
                    + (lastDoor - openedTick) + " (the solver said by " + (finish < 0 ? "nothing" : finish - openedTick) + ")";
            if (!read.contains("] board " + real + " ")) return "the solver did not read Hypixel's board " + real + " with wool " + slots + ": " + read;
            if (!read.contains("-> bundled lever times")) return "Hypixel's board " + real + " with wool " + slots + " had nothing to click for " + waited + " ticks: its clicks were worked out instead of bundled";
            if (most > 0 && took > most) return "Auto Water Board had the doors open " + took + " ticks after the water with Optimized Solutions off (want " + most + " at most)";
            if (searches > 0) return "the clicks were worked out again " + searches + " time(s) on a board nothing went wrong on";
            if (solvedAt < 0) return null; // the general verdict names it
            if (finish != openedTick + planned && Math.abs(finish - openedTick - planned) > 20) return "the solver said the last door opens " + (finish - openedTick) + " ticks after the water and its log " + planned;
            long[] door;
            try {
                door = ServerGates.lastDoor(real, slots);
            } catch (ReflectiveOperationException | java.io.IOException e) {
                throw new AssertionError("Hypixel's board " + real + " could not be run on the solver's water model", e);
            }
            if (door == null) return "the sim moved no gate or has a door shut: the case did not act";
            summary += "; in the sim the last door opened " + door[0] + " ticks after the water, by the solver's water model with the same clicks " + door[1] + " to " + door[2];
            if (door[1] > door[2]) return "the solver's water model does not finish the board with the clicks that finished it in the sim";
            return door[0] >= door[1] - 3 && door[0] <= door[2] + 3 ? null : "the last door opened " + door[0] + " ticks after the water, the solver's water model has "
                    + door[1] + " to " + door[2] + " for the same clicks";
        }

        /** Solved again no more often than a click was off by more than Timing Precision, here or on the server, and faster than the usual solution. */
        private String precisionVerdict(int solvedAt, int plans) {
            boolean auto = !autoOff();
            boolean live = board > 0;
            List<String> log = LogTap.since(mark).stream().filter(l -> l.contains("[WaterSolver]")).toList();
            long bundled = log.stream().filter(l -> l.contains("tolerance=" + precision + " -> bundled lever times")).count();
            long solvedLive = log.stream().filter(l -> l.contains("tolerance=" + precision + " -> solving it as it stands")).count();
            long over = lateness.stream().filter(l -> Math.abs(l) > precision).count();
            long exact = lateness.stream().filter(l -> l == lateBy).count();
            long took = solvedAt < 0 || openedTick < 0 ? -1 : doneTick - openedTick;
            summary += "; Timing Precision " + precision + " ticks (" + (precisionBefore < 0 ? "this jar has no such setting" : "was " + precisionBefore)
                    + "): " + bundled + " bundled fast set(s), " + solvedLive + " solved live, timed clicks late by " + lateness + " ticks, done "
                    + took + " ticks after the water";
            if (mistake == Mistake.SPIKETWICE) return twiceVerdict(log);
            if (solvedAt < 0) return null; // the general verdict names it
            if ((live ? solvedLive : bundled) == 0) return live ? "the board of another marker was not solved live" : "no bundled fast set was shown";
            // The first clicks of a board solved live are a plan too, and it is made again when the read before it came too soon.
            int again = plans - (int) log.stream().filter(l -> l.contains("first plan - new clicks")).count();
            if (auto) {
                over = log.stream().filter(l -> l.contains("off the plan: the ") && (l.contains("s late - next") || l.contains("s early - next"))).count();
                summary += ", Auto Water Board off by more than that " + over + " time(s)";
            }
            List<Long> landed = ServerGates.landed(log);
            int off = 0;
            if (landed != null) for (long d : landed) if (Math.abs(d + (mistake == Mistake.LATEALL ? lateBy : 0)) > precision) off++;
            summary += ", the clicks landed " + (landed == null ? "in no order the server's gates know" : landed + " ticks later on the server than the water lever's (" + off + " too far off)");
            if (mistake == Mistake.SPIKE) {
                long called = log.stream().filter(l -> l.contains(": the clicks left no longer finish the board - solving from tick")).count();
                long call = calledAfter(log, spikeTick);
                summary += "; the server moved one gate " + spikeLag + " ticks late, called lost " + call + " ticks after its click and " + called + " time(s) in all, new clicks after "
                        + spikeAnswer;
                if (spikeTick < 0) return "no click loses the board when the server takes it late: the case did not act";
                if (again < 1) return "the gate the server moved late did not lose the board: the case did not act";
                return calledLate("click", call);
            }
            if (mistake == Mistake.SPOIL) return again > 4 ? "solved again " + again + " times for one run of water that moved no door" : null;
            // A burst of late packets shows several ticks of the water between two reads: that board may be worked out again too.
            long stalls = auto ? LogTap.since(mark).stream().filter(l -> l.contains("[StallLag] stall:")).count() : 0;
            if (again > over + off + stalls) return "solved again " + again + " time(s) for " + over + " click(s) more than " + precision + " ticks off, " + off + " on the server and "
                    + stalls + " stall(s): late by " + lateness;
            if (mistake == Mistake.LATEALL && exact < 2) return "only " + exact + " timed click(s) were " + precision + " ticks late: the case did not act";
            if ((mistake == Mistake.LATECLICK || mistake == Mistake.LAGLATE) && (over == 0 || again < 1)) {
                return "a click later than " + precision + " ticks did not have the board solved again: late by " + lateness + ", " + again + " new plan(s)";
            }
            int most = live ? USUAL_034 : FASTER_THAN; // a live search has a time limit: on a busy PC it finds less
            if (again == 0 && took > most) return "the board took " + took + " ticks from the water (want " + most + " at most)";
            return null;
        }

        /** Both clicks the server took late had the board solved again while the water ran, the second with the doors still as they were at the first. */
        private String twiceVerdict(List<String> log) {
            List<Integer> shut = new java.util.ArrayList<>(); // at each loss new clicks came of: its search can start more than once
            int last = 0;
            for (String l : log) {
                java.util.regex.Matcher m = LOST.matcher(l);
                if (m.find()) last = Integer.parseInt(m.group(2));
                else if (l.contains(": the clicks left no longer finish the board - new clicks")) shut.add(last);
            }
            long first = calledAfter(log, spikeTick);
            long second = calledAfter(log, againTick);
            boolean sameDoors = shut.size() > 1 && shut.get(0).equals(shut.get(1));
            summary += "; the server moved two gates " + spikeLag + " and " + againLag + " ticks late, called lost " + first + " and " + second + " ticks after their clicks, new clicks after "
                    + spikeAnswer + " and " + againAnswer + ", doors shut at the calls " + shut + (sameDoors ? "" : " (a door moved in between: this run did not see the same doors twice)");
            if (spikeAnswer < 0 || againTick < 0) return "no new click loses the board when the server takes it late too: the case did not act";
            if (againAnswer < 0) return "the second click the server took late was answered with no new clicks";
            String late = calledLate("second click", second);
            return late != null ? late : calledLate("first click", first);
        }

        private static final java.util.regex.Pattern LOST = java.util.regex.Pattern.compile(": the clicks left no longer finish the board - solving from tick (\\d+): doors shut (\\d+)");

        /** Ticks from the click at solver tick {@code click} to the board being called lost, -1 if it never was. Its search then takes as long as the PC lets it. */
        private static long calledAfter(List<String> log, long click) {
            for (String l : log) {
                java.util.regex.Matcher m = LOST.matcher(l);
                if (click >= 0 && m.find() && Long.parseLong(m.group(1)) > click) return Long.parseLong(m.group(1)) - click;
            }
            return -1;
        }

        private static String calledLate(String which, long call) {
            if (call >= 0 && call <= 70) return null;
            return "the board was " + (call < 0 ? "never called lost" : "called lost only " + call + " ticks") + " after the " + which + " the server took late (want 70 ticks at most)";
        }

        /** The usual solution of the boards the precision cases play (wool 034 and 014) takes 340 to 428 ticks from the water. */
        private static final int FASTER_THAN = 300;
        private static final int USUAL_034 = 428;

        private static final java.util.regex.Pattern FIRST_CLICK = java.util.regex.Pattern.compile("first click in (-?\\d+) ticks");

        /** The time from new clicks for running water appearing to the first of them, by the solver's own log and by the clicks as read a tick later. */
        private String reactionVerdict() {
            List<Integer> leads = new java.util.ArrayList<>();
            for (String l : LogTap.since(mark)) {
                java.util.regex.Matcher m = l.contains("[WaterSolver]") && l.contains(" - new clicks ") ? FIRST_CLICK.matcher(l) : null;
                if (m != null && m.find()) leads.add(Integer.parseInt(m.group(1)));
            }
            summary += "; Replan Reaction Time " + reaction + " ticks (" + (reactionBefore < 0 ? "this jar has no such setting" : "was " + reactionBefore)
                    + "): first of the new clicks in " + leads + " ticks, read a tick later at least " + (soonest == Long.MAX_VALUE ? "none" : soonest);
            if (leads.isEmpty() || mistake != Mistake.AUTOLATE && soonest == Long.MAX_VALUE) return "no new clicks for running water: the case did not act";
            int least = java.util.Collections.min(leads);
            if (mistake == Mistake.AUTOLATE) { // the board's own next useful click can be further off than either wait: what the solver allows is what counts
                summary += ", Auto Water Board's own wait " + autoWait + " ticks";
                if (autoWait < 0) return "no new clicks for running water: the case did not act";
                return autoWait >= reaction ? "Auto Water Board waits out the player's Replan Reaction Time: " + autoWait + " ticks before the first of its new clicks" : null;
            }
            // The clicks are read by the case a tick or two after they were put up.
            if (least < reaction || soonest < reaction - 2) {
                return "a new click was due " + Math.min(least, soonest) + " ticks after it appeared (want " + reaction + " or more): " + leads;
            }
            return null;
        }

        @Override
        String summary() {
            return summary;
        }
    }

    private abstract static class Case extends SimPuzzleSolveTests.Base {
        private final int board;
        private final String slots;
        private final Mistake mistake;
        private final boolean noChat;
        private final boolean oneFlow;
        private final int reaction;
        private final int precision;
        private final int real;

        Case(String slug, String slots, Mistake mistake, int seconds) {
            this(slug, -1, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds) {
            this(slug, board, slots, mistake, seconds, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat) {
            this(slug, board, slots, mistake, seconds, noChat, false);
        }

        Case(String slug, int board, String slots, Mistake mistake, int seconds, boolean noChat, boolean oneFlow) {
            this(slug, board, -1, slots, mistake, seconds, noChat, oneFlow, -1, -1);
        }

        /** With Replan Reaction Time set to {@code reaction} ticks. */
        Case(String slug, String slots, Mistake mistake, int seconds, int reaction) {
            this(slug, -1, -1, slots, mistake, seconds, false, false, reaction, -1);
        }

        private Case(String slug, int board, int real, String slots, Mistake mistake, int seconds, boolean noChat, boolean oneFlow, int reaction, int precision) {
            super(spec(slug, seconds));
            this.real = real;
            this.reaction = reaction;
            this.precision = precision;
            this.board = board;
            this.slots = slots;
            this.mistake = mistake;
            this.noChat = noChat;
            this.oneFlow = oneFlow;
        }

        @Override
        SolveExtra extra() {
            return new Live(board, real, slots, mistake, noChat, oneFlow, reaction, precision);
        }
    }

    /** With Optimized Solutions on and Timing Precision at {@code precision} ticks. */
    private abstract static class Precise extends Case {
        Precise(String slug, int board, String slots, Mistake mistake, int precision) {
            super(slug, board, -1, slots, mistake, 120, false, false, -1, precision);
        }
    }

    /** Hypixel's own board {@code real} in a room turned by {@code rotation} degrees, with Auto Water Board on. */
    private abstract static class Real extends Case {
        private final int rotation;

        Real(int real, String slots, int rotation) {
            super("waterboard-real" + real + "-1223", -1, real, slots, Mistake.NONE, 60, false, false, -1, -1);
            this.rotation = rotation;
        }

        @Override
        int rotation() {
            return rotation;
        }
    }

    /** "93-solve-waterboard-real0-1223" */
    public static final class Real0 extends Real {
        public Real0() { super(0, "124", 0); }
    }

    /** 93-solve-waterboard-charge: board 0 with Auto Charge banking between the timed levers: each still goes on its tick. */
    public static final class RealCharge extends Case {
        public RealCharge() { super("waterboard-charge", -1, 0, "124", Mistake.NONE, 60, false, false, -1, -1); }

        @Override
        SolveExtra extra() {
            Live live = (Live) super.extra();
            live.charge = true;
            return live;
        }
    }

    /** "93-solve-waterboard-real1-1223" */
    public static final class Real1 extends Real {
        public Real1() { super(1, "124", 180); }
    }

    /** "93-solve-waterboard-real2-1223" */
    public static final class Real2 extends Real {
        public Real2() { super(2, "134", 90); }
    }

    /** "93-solve-waterboard-real3-1223" */
    public static final class Real3 extends Real {
        public Real3() { super(3, "134", 270); }
    }

    /** Hypixel's board {@code real} with Auto Water Board on and Optimized Solutions off, the solver's card on or off: its fastest clicks all the same. */
    private abstract static class Fast extends Case {
        private final int most;
        private final boolean cardOff;

        Fast(String slug, int real, String slots, int most, boolean cardOff) {
            super(slug, -1, real, slots, Mistake.NONE, 60, false, false, -1, -1);
            this.most = most;
            this.cardOff = cardOff;
        }

        @Override
        SolveExtra extra() {
            Live live = (Live) super.extra();
            live.most = most;
            live.cardOff = cardOff;
            return live;
        }
    }

    /** "93-solve-waterboard-fastauto1227": the usual clicks take 213 ticks here, the fast ones 176. */
    public static final class FastAuto extends Fast {
        public FastAuto() { super("waterboard-fastauto1227", 0, "124", 180, false); }
    }

    /** "93-solve-waterboard-fastautocardoff1227" */
    public static final class FastAutoCardOff extends Fast {
        public FastAutoCardOff() { super("waterboard-fastautocardoff1227", 0, "124", 180, true); }
    }

    /** "93-solve-waterboard-warpauto0-1227": the clicks a walk allows take 216 ticks here, those made for the auto's warps 181. */
    public static final class FastAuto0 extends Fast {
        public FastAuto0() { super("waterboard-warpauto0-1227", 0, "013", 188, false); }
    }

    /** "93-solve-waterboard-warpauto1-1227": the clicks a walk allows take 223 ticks here, those made for the auto's warps 212. */
    public static final class FastAuto1 extends Fast {
        public FastAuto1() { super("waterboard-warpauto1-1227", 1, "012", 218, false); }
    }

    /** "93-solve-waterboard-warpauto2-1227": the clicks a walk allows take 215 ticks here, those made for the auto's warps 195. */
    public static final class FastAuto2 extends Fast {
        public FastAuto2() { super("waterboard-warpauto2-1227", 2, "123", 200, false); }
    }

    /** "93-solve-waterboard-warpauto3-1227": the clicks a walk allows take 209 ticks here, those made for the auto's warps 195. */
    public static final class FastAuto3 extends Fast {
        public FastAuto3() { super("waterboard-warpauto3-1227", 3, "124", 202, false); }
    }

    /** "93-solve-waterboard-warppast-1227": his 12:01 AM clear on 12-28, a warp Hypixel cast from the standing eye landed 3 blocks past its spot and he stood there for 55 ticks. */
    public static final class WarpPast extends Fast {
        public WarpPast() { super("waterboard-warppast-1227", 3, "124", 230, false); }

        @Override
        SolveExtra extra() {
            Live live = (Live) super.extra();
            live.castEye = 1.95; // on this short a warp the standing eye's 1.62 still hits the spot
            return live;
        }
    }

    /** "93-solve-waterboard-warpdrop-1227": the first warp does nothing at all. */
    public static final class WarpDrop extends Fast {
        public WarpDrop() { super("waterboard-warpdrop-1227", 3, "124", 230, false); }

        @Override
        SolveExtra extra() {
            Live live = (Live) super.extra();
            live.castEye = -3.0;
            return live;
        }
    }

    /** "93-solve-waterboard-model1209a" */
    public static final class ModelA extends Case {
        public ModelA() { super("waterboard-model1209a", "023", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-model1209b" */
    public static final class ModelB extends Case {
        public ModelB() { super("waterboard-model1209b", "124", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-model1209c" */
    public static final class ModelC extends Case {
        public ModelC() { super("waterboard-model1209c", "013", Mistake.NONE, 60); }
    }

    /** "93-solve-waterboard-replanearly1209" */
    public static final class Early extends Case {
        public Early() { super("waterboard-replanearly1209", "023", Mistake.EARLY, 80); }
    }

    /** "93-solve-waterboard-replanlate1209" */
    public static final class Late extends Case {
        public Late() { super("waterboard-replanlate1209", "023", Mistake.LATE, 80); }
    }

    /** "93-solve-waterboard-replantwice1209" */
    public static final class Twice extends Case {
        public Twice() { super("waterboard-replantwice1209", "023", Mistake.TWICE, 80); }
    }

    /** "93-solve-waterboard-replanhislog1209" */
    public static final class HisLog extends Case {
        public HisLog() { super("waterboard-replanhislog1209", "124", Mistake.HISLOG, 80); }
    }

    /** "93-solve-waterboard-replanauto1209" */
    public static final class Auto extends Case {
        public Auto() { super("waterboard-replanauto1209", "023", Mistake.AUTOLATE, 80); }
    }

    /** "93-solve-waterboard-resolvelate1214" */
    public static final class LateAll extends Case {
        public LateAll() { super("waterboard-resolvelate1214", "012", Mistake.LATEALL, 150); }
    }

    /** "93-solve-waterboard-resolvemany1214" */
    public static final class Many extends Case {
        public Many() { super("waterboard-resolvemany1214", "013", Mistake.MANY, 180); }
    }

    /** "93-solve-waterboard-resolvespoil1214" */
    public static final class Spoil extends Case {
        public Spoil() { super("waterboard-resolvespoil1214", "234", Mistake.SPOIL, 150); }
    }

    /** "93-solve-waterboard-resolveprewater1214" */
    public static final class PreWater extends Case {
        public PreWater() { super("waterboard-resolveprewater1214", "034", Mistake.PREWATER, 100); }
    }

    /** "93-solve-waterboard-resolveboard1-1214" */
    public static final class Board1 extends Case {
        public Board1() { super("waterboard-resolveboard1-1214", 1, "034", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-resolveboard2-1214" */
    public static final class Board2 extends Case {
        public Board2() { super("waterboard-resolveboard2-1214", 2, "123", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-resolveboard3-1214" */
    public static final class Board3 extends Case {
        public Board3() { super("waterboard-resolveboard3-1214", 3, "124", Mistake.LATE, 150); }
    }

    /** "93-solve-waterboard-nochatlate1222" */
    public static final class NoChatLate extends Case {
        public NoChatLate() { super("waterboard-nochatlate1222", -1, "023", Mistake.LATECLICK, 100, true); }
    }

    /** "93-solve-waterboard-nochatmiss1222" */
    public static final class NoChatMiss extends Case {
        public NoChatMiss() { super("waterboard-nochatmiss1222", -1, "023", Mistake.LATE, 100, true); }
    }

    /** "93-solve-waterboard-lag1222" */
    public static final class Lag extends Case {
        public Lag() { super("waterboard-lag1222", "023", Mistake.LAG, 100); }
    }

    /** "93-solve-waterboard-oneflowmany1222" */
    public static final class OneFlowMany extends Case {
        public OneFlowMany() { super("waterboard-oneflowmany1222", -1, "013", Mistake.MANY, 180, false, true); }
    }

    /** "93-solve-waterboard-oneflowlate1222" */
    public static final class OneFlowLate extends Case {
        public OneFlowLate() { super("waterboard-oneflowlate1222", -1, "023", Mistake.LATECLICK, 100, false, true); }
    }

    /** "93-solve-waterboard-oneflowtwice1222" */
    public static final class OneFlowTwice extends Case {
        public OneFlowTwice() { super("waterboard-oneflowtwice1222", -1, "023", Mistake.TWICE, 100, false, true); }
    }

    /** "93-solve-waterboard-oneflowduring1222" */
    public static final class OneFlowDuring extends Case {
        public OneFlowDuring() { super("waterboard-oneflowduring1222", -1, "124", Mistake.DURING, 120, false, true); }
    }

    /** "93-solve-waterboard-onefloweach1222" */
    public static final class OneFlowEach extends Case {
        public OneFlowEach() { super("waterboard-onefloweach1222", -1, "023", Mistake.EACH, 240, false, true); }
    }

    /** "93-solve-waterboard-reactionone1222" */
    public static final class ReactionOne extends Case {
        public ReactionOne() { super("waterboard-reactionone1222", "023", Mistake.EACH, 240, 20); }
    }

    /** "93-solve-waterboard-reactionmax1222" */
    public static final class ReactionMax extends Case {
        public ReactionMax() { super("waterboard-reactionmax1222", "023", Mistake.TWICE, 120, 60); }
    }

    /** "93-solve-waterboard-reactionzero1222" */
    public static final class ReactionZero extends Case {
        public ReactionZero() { super("waterboard-reactionzero1222", "013", Mistake.EACH, 240, 0); }
    }

    /** "93-solve-waterboard-reactionauto1222" */
    public static final class ReactionAuto extends Case {
        public ReactionAuto() { super("waterboard-reactionauto1222", "023", Mistake.AUTOLATE, 100, 60); }
    }

    /** "93-solve-waterboard-precisionlate1222" */
    public static final class PrecisionLate extends Precise {
        public PrecisionLate() { super("waterboard-precisionlate1222", -1, "034", Mistake.LATEALL, 4); }
    }

    /** "93-solve-waterboard-precisionedge1222" */
    public static final class PrecisionEdge extends Precise {
        public PrecisionEdge() { super("waterboard-precisionedge1222", -1, "014", Mistake.LATEALL, 2); }
    }

    /** "93-solve-waterboard-precisionmiss1222" */
    public static final class PrecisionMiss extends Precise {
        public PrecisionMiss() { super("waterboard-precisionmiss1222", -1, "034", Mistake.LATECLICK, 4); }
    }

    /** "93-solve-waterboard-precisionlag1222" */
    public static final class PrecisionLag extends Precise {
        public PrecisionLag() { super("waterboard-precisionlag1222", -1, "023", Mistake.LAGLATE, 2); }
    }

    /** "93-solve-waterboard-precisionauto1222" */
    public static final class PrecisionAuto extends Precise {
        public PrecisionAuto() { super("waterboard-precisionauto1222", -1, "034", Mistake.NONE, 0); }
    }

    /** "93-solve-waterboard-precisionauto2-1222" */
    public static final class PrecisionAuto2 extends Precise {
        public PrecisionAuto2() { super("waterboard-precisionauto2-1222", -1, "034", Mistake.NONE, 2); }
    }

    /** "93-solve-waterboard-precisionlive1222" */
    public static final class PrecisionLive extends Precise {
        public PrecisionLive() { super("waterboard-precisionlive1222", 1, "034", Mistake.NONE, 2); }
    }

    /** "93-solve-waterboard-precisionspike1222" */
    public static final class PrecisionSpike extends Precise {
        public PrecisionSpike() { super("waterboard-precisionspike1222", -1, "014", Mistake.SPIKE, 1); }
    }

    /** "93-solve-waterboard-precisionspike2-1223" */
    public static final class PrecisionSpike2 extends Precise {
        public PrecisionSpike2() { super("waterboard-precisionspike2-1223", -1, "014", Mistake.SPIKETWICE, 1); }
    }

    /** "93-solve-waterboard-precisionusual1223" */
    public static final class PrecisionUsual extends Precise {
        public PrecisionUsual() { super("waterboard-precisionusual1223", -1, "013", Mistake.SPIKE, 8); }
    }

    /** "93-solve-waterboard-precisionspoil1222" */
    public static final class PrecisionSpoil extends Precise {
        public PrecisionSpoil() { super("waterboard-precisionspoil1222", -1, "234", Mistake.SPOIL, 2); }
    }
}
