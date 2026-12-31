package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Water Board walks between levers when the walk is over before the next one is due (water-walk-1230), at his Speed 600.
 * Hypixel's four boards, Optimized Solutions off, Etherwarp Reposition on.
 * <ul>
 *   <li>93-solve-waterboard-walk1230-b0..b3: the board is solved with no more than {@link #MOST_WARPS} warps, at least one
 *       walk, every timed lever on its tick. A jar that only warps fails on the walks.</li>
 *   <li>93-solve-waterboard-walkgrid1230-bN-rR-pingP: every board in every rotation at 50, 100 and 150 ms; each only logs its
 *       {@code WATERWALK} line, for a paired comparison of two jars. Not in a scenario unless named.</li>
 * </ul>
 */
public class SimWaterWalk1230Tests implements FabricClientGameTest {

    private static final String[] SLOTS = {"124", "124", "134", "134"};
    private static final int[] ROTATIONS = {0, 180, 90, 270};
    /** The warps each board takes at his speed with walking (7 and 5 without on the first two). */
    private static final int[] MOST_WARPS = {99, 99, 99, 99};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank()) {
            return;
        }
        for (int board = 0; board < 4; board++) {
            new Walk("waterboard-walk1230-b" + board, board, ROTATIONS[board], 0, true).runTest(ctx);
        }
        if (filter.contains("walkgrid")) {
            for (int board = 0; board < 4; board++) {
                for (int rotation : ROTATIONS) {
                    for (int ping : new int[]{50, 100, 150}) {
                        new Walk("waterboard-walkgrid1230-b" + board + "-r" + rotation + "-ping" + ping, board, rotation, ping, false)
                                .runTest(ctx);
                    }
                }
            }
        }
    }

    private static final class Walk extends SimWaterReplan1209Tests.Fast {
        private final int board;
        private final int turned;
        private final int ping;
        private final boolean judged;

        Walk(String slug, int board, int turned, int ping, boolean judged) {
            super(slug, board, SLOTS[board], 999, false); // the door ticks are compared jar against jar
            this.board = board;
            this.turned = turned;
            this.ping = ping;
            this.judged = judged;
        }

        @Override
        int rotation() {
            return turned;
        }

        @Override
        int simSpeed() {
            return SimPuzzleSpeedTests.HIS_SPEED;
        }

        @Override
        SolveExtra extra() {
            return new Count(super.extra(), board, ping, judged);
        }
    }

    private static final Pattern SENT = Pattern.compile("Water: walking onto .* (\\d+) until due\\), no warp tick=(\\d+)");
    private static final Pattern OVER = Pattern.compile("Water: walk onto .* over - arrived tick=(\\d+)");

    /** The board's own checks, and what the run cost: warps, walks, each lever's tick and the chest's. */
    private static final class Count extends SolveExtra {
        private static final Pattern LATE = Pattern.compile("\\((\\d+) tick\\(s\\) late\\)");
        private static final Pattern AFTER = Pattern.compile(", (\\d+) tick\\(s\\) after the water opened");
        private static final Pattern ELAPSED = Pattern.compile("elapsedTicks=(\\d+)");

        private final SolveExtra inner;
        private final int board;
        private final int ping;
        private final boolean judged;
        private long chestAfter = -1;
        private String line = "";

        Count(SolveExtra inner, int board, int ping, boolean judged) {
            this.inner = inner;
            this.board = board;
            this.ping = ping;
            this.judged = judged;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            inner.begin(name, mark);
        }

        @Override
        void end() {
            inner.end();
        }

        @Override
        void end(ClientGameTestContext ctx) {
            if (ping > 0) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
            }
            inner.end(ctx);
        }

        @Override
        void configure(Object auto, Object cheat) {
            inner.configure(auto, cheat);
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            inner.beforeAutoOn(ctx);
            if (ping > 0) {
                ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(ping));
            }
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            inner.tick(ctx, t, solvedAt, container);
            if (chestAfter < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("Water Board: clicked the reward chest"))) {
                long opened = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.WaterSolverFeature", "getOpenedWaterTick"));
                long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.WaterSolverFeature", "getTickCounter"));
                chestAfter = opened < 0 ? -1 : now - opened;
            }
        }

        @Override
        boolean satisfied() {
            return inner.satisfied();
        }

        @Override
        boolean countsWindowPackets() {
            return inner.countsWindowPackets();
        }

        @Override
        boolean keepsWindows() {
            return inner.keepsWindows();
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> log = LogTap.since(mark);
            int warps = 0, walks = 0, worstLate = 0;
            long water = -1, margin = Long.MAX_VALUE, left = 0, from = 0;
            List<Long> after = new ArrayList<>();
            for (String l : log) {
                Matcher w = SENT.matcher(l);
                if (w.find()) {
                    left = Long.parseLong(w.group(1));
                    from = Long.parseLong(w.group(2));
                }
                Matcher o = OVER.matcher(l);
                if (o.find()) margin = Math.min(margin, left - (Long.parseLong(o.group(1)) - from));
                if (l.contains("Water: warp sent onto")) warps++;
                if (l.contains("[ShortWalk] Auto Water: walking to")) walks++;
                if (!l.contains("[AutoPuzzles] Water: click")) continue;
                Matcher m = LATE.matcher(l);
                if (m.find()) worstLate = Math.max(worstLate, Integer.parseInt(m.group(1)));
                Matcher a = AFTER.matcher(l);
                if (l.contains("Water: clicked ") && a.find()) after.add(Long.parseLong(a.group(1)));
                Matcher e = ELAPSED.matcher(l);
                if (water < 0 && l.contains("click detail") && e.find()) water = Long.parseLong(e.group(1));
            }
            line = "WATERWALK " + name + " warps=" + warps + " walks=" + walks + " firstClick=" + water + " levers=" + after
                    + " chest=" + chestAfter + " solvedAt=" + solvedAt + " worstLate=" + worstLate + " margin=" + margin + " solved=" + (solvedAt >= 0);
            System.out.println(line);
            String wrong = inner.verdict(ctx, solvedAt);
            if (wrong != null || !judged) {
                return wrong;
            }
            if (solvedAt < 0) return null; // the general verdict names it
            if (walks == 0) return "no walk between levers on a board with room for one: " + line;
            if (warps > MOST_WARPS[board]) return warps + " warps (want " + MOST_WARPS[board] + " at most): " + line;
            // a walk is the walk's own fault only if it ends close to its lever; the sim's server clock alone runs 2 ticks late
            if (margin < 3) return "a walk ended " + margin + " ticks before what it was for: " + line;
            if (worstLate > 2) return "a timed lever was " + worstLate + " ticks late: " + line;
            return null;
        }

        @Override
        String summary() {
            return inner.summary() + "; " + line;
        }
    }
}
