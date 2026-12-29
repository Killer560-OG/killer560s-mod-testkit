package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Mod branch doc-puzzles-1101 (killer560's to-do Doc, 2026-11-01): Quiz, Creeper Beams, Ice Fill, Teleport Maze, Tic Tac
 * Toe and Simon Says. Each case proves the new path ACTED (a click dropped or sent, a counter moved, a list changed), and
 * the clicks are real ({@code useItemOn} / vanilla's {@code startUseItem}) so GrimAC sees them.
 * <ul>
 *   <li>1101-pz-quiz: Sneak To Override off keeps a sneaking wrong click dropped; Oruo's wrong-answer line removes the
 *   highlight; the Quiz Timer shows Oruo's 220-tick lock and draws on the HUD.</li>
 *   <li>1101-pz-ttt: his board X.O/OOX/X.. (computer to move) gets a prediction of 7 or 8; every computer-to-move
 *   position is checked against an independent minimax (shown iff a safe prefire exists, and the shown one is safe);
 *   Sneak To Override off keeps a sneaking misclick blocked.</li>
 *   <li>1101-pz-beams: four real lantern pairs get four different palette colors at least 0.5 apart (RGB distance); All
 *   draws 4, One At A Time 1, Next 2; finishing the shown pair moves One At A Time on and leaves the others' colors.</li>
 *   <li>1104-pz-beams-opening (mod beamsfirst-1104): with the creeper at the room centre, One At A Time opens with the
 *   pair at its feet and straight above (candidate 0) although another lit pair is nearer the eye, Next adds that one;
 *   with no creeper the nearest pair opens, as before.</li>
 *   <li>1101-pz-icefill: Etherwarp Protection on real sneaking right clicks with an ethermerged shovel over ice tiles.</li>
 *   <li>1102-pz-icefill-flick (mod icefill-1102): a right click made in the same tick the camera turns is judged on the
 *   look the server last HEARD (Hypixel warps along it): heard on the diagonal tile, aimed at the next one -> dropped
 *   (main sent it; his run landed diagonal, "Don't move diagonally! Bad!"); the next tick it goes; heard on the next
 *   tile, aimed at the diagonal -> sent.</li>
 *   <li>1101-pz-tpmaze: the pads the renderer draws under Current Cell Only / Best Pad Only, and the pad color the tracer is drawn in.</li>
 *   <li>1101-ss-skip-relight / 1101-ss-skip-second / 1101-ss-override-rescan: the three Simon Says manual-solve fixes.</li>
 * </ul>
 */
final class DocPuzzleCases {

    static final String QUIZ = "puzzlesolvers.QuizSolverFeature";
    static final String QUIZ_CFG = "puzzlesolvers.QuizSolverConfig";
    static final String TTT = "puzzlesolvers.TicTacToeSolverFeature";
    static final String TTT_CFG = "puzzlesolvers.TicTacToeSolverConfig";
    static final String BEAMS = "puzzlesolvers.BeamsSolverFeature";
    static final String BEAMS_CFG = "puzzlesolvers.BeamsSolverConfig";
    static final String ICE = "puzzlesolvers.IceFillSolverFeature";
    static final String ICE_CFG = "puzzlesolvers.IceFillSolverConfig";
    static final String MAZE = "puzzlesolvers.TeleportMazeSolverFeature";
    static final String MAZE_CFG = "puzzlesolvers.TeleportMazeSolverConfig";
    static final String SS = SimonSaysCases.FEATURE;
    static final String SS_CFG = SimonSaysCases.CONFIG;

    private DocPuzzleCases() {
    }

    static void register(Session s) {
        s.test("1101-pz-quiz", DocPuzzleCases::quiz);
        s.test("1108-pz-quiz-boss", DocPuzzleCases::quizBoss);
        s.test("1108-wither-dying", DocPuzzleCases::witherDying);
        s.test("1208-wither-death-line", DocPuzzleCases::witherDeathLine);
        s.test("1108-magebeam-fade-together", DocPuzzleCases::mageBeamTogether);
        s.test("1101-pz-ttt", DocPuzzleCases::ticTacToe);
        s.test("1101-pz-beams", DocPuzzleCases::beams);
        s.test("1104-pz-beams-opening", DocPuzzleCases::beamsOpening);
        s.test("1101-pz-icefill", DocPuzzleCases::iceFill);
        s.test("1102-pz-icefill-flick", DocPuzzleCases::iceFillFlick);
        s.test("1222-pz-icefill-airflick", DocPuzzleCases::iceFillAirFlick);
        s.test("1208-pz-icefill-route", DocPuzzleCases::iceFillRoute);
        s.test("1101-pz-tpmaze", DocPuzzleCases::teleportMaze);
        s.test("1101-ss-skip-relight", DocPuzzleCases::ssRelight);
        s.test("1101-ss-skip-second", DocPuzzleCases::ssSecond);
        s.test("1213-ss-skip-old-first", DocPuzzleCases::ssOldFirst);
        s.test("1213-ss-stray-stale-dark", DocPuzzleCases::ssStrayStaleDark);
        s.test("1101-ss-override-rescan", DocPuzzleCases::ssOverrideRescan);
    }

    private static void restore(Session c, List<AutoCloseable> undo) {
        for (int i = undo.size() - 1; i >= 0; i--) {
            final AutoCloseable u = undo.get(i);
            c.ctx().runOnClient(mc -> {
                try {
                    u.close();
                } catch (Exception e) {
                    System.out.println("[1101] restore failed: " + e);
                }
            });
        }
    }

    private static void inDungeon(Session c) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        c.waitUntil("DungeonState in a dungeon", mc -> (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon"), 100);
    }

    // ---- 1101-pz-quiz ----------------------------------------------------------------------------------------------

    static void quiz(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        BlockPos[] pillars = {new BlockPos(-617, 151, -623), new BlockPos(-620, 151, -623), new BlockPos(-623, 151, -623)};
        BlockPos[] buttons = new BlockPos[3];
        for (int i = 0; i < 3; i++) {
            buttons[i] = pillars[i].south();
        }
        try {
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 180f, "pitch", 0f);
            for (int i = 0; i < 3; i++) {
                BlockPos p = pillars[i];
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:smooth_stone");
                BlockPos b = buttons[i];
                c.server().command("setblock " + b.getX() + " " + b.getY() + " " + b.getZ()
                        + " minecraft:stone_button[face=wall,facing=south]");
            }
            c.waitUntil("the three buttons on the client", mc -> {
                for (BlockPos b : buttons) {
                    if (!mc.level.getBlockState(b).is(Blocks.STONE_BUTTON)) {
                        return false;
                    }
                }
                return true;
            }, 100);
            inDungeon(c);
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "BlockWrongAnswers", true)));
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "SneakOverride", false)));
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "ShowTimer", true)));
            c.ctx().waitTicks(5);
            c.ctx().runOnClient(mc -> {
                try {
                    Object[] opts = (Object[]) Mod.field(QUIZ, "options");
                    for (int i = 0; i < 3; i++) {
                        ClickGuardCases.setInstanceField(opts[i], "blockPos", pillars[i]);
                        ClickGuardCases.setInstanceField(opts[i], "correct", false);
                    }
                    Mod.staticCall(QUIZ, "clearForNewQuestion");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });

            // Quiz Timer: Oruo's intro opens question 1, answerable 220 server ticks later.
            int draws0 = c.onClient(mc -> (Integer) Mod.staticCall(QUIZ, "timerDraws"));
            c.hx().chat("[STATUE] Oruo the Omniscient: I am Oruo the Omniscient. I have lived many lives. I have learned all there is to know.");
            c.waitUntil("QuizState in progress", mc -> (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "inProgress"), 60);
            c.ctx().waitTicks(10);
            String timer = c.onClient(mc -> (String) Mod.staticCall(QUIZ, "timerText"));
            int draws = c.onClient(mc -> (Integer) Mod.staticCall(QUIZ, "timerDraws")) - draws0;
            String drawn = c.onClient(mc -> (String) Mod.staticCall(QUIZ, "lastTimerText"));
            c.note("timer text \"" + timer + "\", drawn " + draws + " frame(s), last drawn \"" + drawn + "\"");
            double secs = parseSeconds(timer);
            c.check(timer != null && timer.contains("Quiz 1/3") && secs > 8.0 && secs <= 11.0,
                    "the timer should read question 1 with ~10 s left, read \"" + timer + "\"");
            c.check(draws > 0 && drawn != null && drawn.contains("Quiz 1/3"), "the Quiz Timer HUD never drew");

            // The year question, answer b.
            long year = ((System.currentTimeMillis() / 1000L) - 1560276000L) / 446400L + 1;
            c.hx().chat("                            What SkyBlock year is it?");
            c.hx().chat("     §6 ⓐ §aYear " + (year + 7));
            c.hx().chat("     §6 ⓑ §aYear " + year);
            c.hx().chat("     §6 ⓒ §aYear " + (year + 13));
            c.waitUntil("the solver to mark b correct", mc -> pillars[1].equals(Mod.staticCall(QUIZ, "getCorrectAnswerPos")), 60);

            // Sneak To Override OFF: sneaking no longer lets a wrong click through.
            ClickGuardCases.sneak(c, true);
            Object[] sneakWrong = ClickGuardCases.use(c, buttons[0]);
            ClickGuardCases.sneak(c, false);
            c.note("Sneak To Override off, sneaking click on wrong a: " + sneakWrong[0] + ", " + sneakWrong[1] + " packet(s)");
            c.check(sneakWrong[0] == InteractionResult.FAIL && (Integer) sneakWrong[1] == 0,
                    "with Sneak To Override off a sneaking wrong click was sent");
            // ...and on: it goes through (the old behavior).
            c.ctx().runOnClient(mc -> Mod.set(QUIZ_CFG, "setSneakOverride", true));
            c.ctx().waitTicks(25);
            ClickGuardCases.sneak(c, true);
            Object[] sneakOn = ClickGuardCases.use(c, buttons[0]);
            ClickGuardCases.sneak(c, false);
            c.check(sneakOn[0] != InteractionResult.FAIL && (Integer) sneakOn[1] >= 1,
                    "with Sneak To Override on a sneaking click was dropped");

            // A wrong answer: the highlight goes.
            int wrong0 = c.onClient(mc -> (Integer) Mod.staticCall(QUIZ, "wrongAnswers"));
            c.hx().chat("[STATUE] Oruo the Omniscient: Bob chose the wrong answer! I shall never forget this moment of misrememberance.");
            c.waitUntil("the wrong-answer line handled", mc -> (Integer) Mod.staticCall(QUIZ, "wrongAnswers") > wrong0, 60);
            Object after = c.onClient(mc -> Mod.staticCall(QUIZ, "getCorrectAnswerPos"));
            String timerAfter = c.onClient(mc -> (String) Mod.staticCall(QUIZ, "timerText"));
            c.note("after the wrong answer: highlighted " + after + ", timer \"" + timerAfter + "\"");
            c.check(after == null, "the correct answer is still highlighted after a wrong answer: " + after);
            c.check(timerAfter == null, "the Quiz Timer still runs after the puzzle failed: " + timerAfter);
        } finally {
            ClickGuardCases.sneak(c, false);
            c.ctx().runOnClient(mc -> {
                try {
                    Object[] opts = (Object[]) Mod.field(QUIZ, "options");
                    for (Object o : opts) {
                        ClickGuardCases.setInstanceField(o, "blockPos", null);
                        ClickGuardCases.setInstanceField(o, "correct", false);
                    }
                    Mod.staticCall(QUIZ, "clearForNewQuestion");
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
            });
            restore(c, undo);
            for (int i = 0; i < 3; i++) {
                BlockPos b = buttons[i];
                BlockPos p = pillars[i];
                c.server().command("setblock " + b.getX() + " " + b.getY() + " " + b.getZ() + " minecraft:air");
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:air");
            }
            c.hx().sidebarClear();
        }
    }

    private static double parseSeconds(String timer) {
        if (timer == null) {
            return -1;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]+\\.[0-9])s").matcher(timer);
        return m.find() ? Double.parseDouble(m.group(1)) : -1;
    }

    // ---- 1101-pz-ttt -----------------------------------------------------------------------------------------------

    static void ticTacToe(Session c) throws Exception {
        // His picture (to-do Doc, 2026-11-01): X top-left, bottom-left, middle-right; O top-right, middle-left, middle.
        Integer his = c.onClient(mc -> (Integer) Mod.staticCall(TTT, "predictionFor", "X.OOOXX.."));
        c.note("X . O / O O X / X . . (computer to move): prediction " + his);
        c.check(his != null && (his == 7 || his == 8), "his board should predict 7 or 8, got " + his);

        Object[] sweep = c.onClient(mc -> {
            int positions = 0;
            int shown = 0;
            int expected = 0;
            int wrong = 0;
            int viaReply = 0;
            String first = "";
            for (int code = 0; code < 19683; code++) {
                char[] b = new char[9];
                int x = 0;
                int o = 0;
                int v = code;
                for (int i = 0; i < 9; i++) {
                    int d = v % 3;
                    v /= 3;
                    b[i] = d == 0 ? '.' : d == 1 ? 'X' : 'O';
                    x += d == 1 ? 1 : 0;
                    o += d == 2 ? 1 : 0;
                }
                if (x != o || winner(b) != 0 || x + o == 9) {
                    continue;
                }
                positions++;
                int bestX = Integer.MAX_VALUE;
                List<Integer> replies = new ArrayList<>();
                for (int r = 0; r < 9; r++) {
                    if (b[r] != '.') {
                        continue;
                    }
                    b[r] = 'X';
                    int val = minimax(b, true);
                    b[r] = '.';
                    if (val < bestX) {
                        bestX = val;
                        replies.clear();
                    }
                    if (val == bestX) {
                        replies.add(r);
                    }
                }
                Set<Integer> outside = new HashSet<>();
                Set<Integer> inside = new HashSet<>();
                for (int s = 0; s < 9; s++) {
                    if (b[s] != '.') {
                        continue;
                    }
                    boolean among = replies.contains(s);
                    if (among && replies.size() < 2) {
                        continue;
                    }
                    boolean safe = true;
                    for (int r : replies) {
                        if (r == s) {
                            continue;
                        }
                        b[r] = 'X';
                        int bestO = Integer.MIN_VALUE;
                        int mine = Integer.MIN_VALUE;
                        if (winner(b) != 0) {
                            safe = false;
                        } else {
                            for (int q = 0; q < 9; q++) {
                                if (b[q] == '.') {
                                    b[q] = 'O';
                                    int val = minimax(b, false);
                                    b[q] = '.';
                                    bestO = Math.max(bestO, val);
                                    if (q == s) {
                                        mine = val;
                                    }
                                }
                            }
                            safe = mine == bestO;
                        }
                        b[r] = '.';
                        if (!safe) {
                            break;
                        }
                    }
                    if (safe) {
                        (among ? inside : outside).add(s);
                    }
                }
                boolean exists = !outside.isEmpty() || !inside.isEmpty();
                if (exists) {
                    expected++;
                }
                Integer p = (Integer) Mod.staticCall(TTT, "predictionFor", new String(b));
                String why = null;
                if (p != null) {
                    shown++;
                    if (!outside.isEmpty() ? !outside.contains(p) : !inside.contains(p)) {
                        why = "shown " + p + ", safe outside " + outside + ", safe among replies " + inside;
                    } else if (outside.isEmpty()) {
                        viaReply++;
                    }
                } else if (exists) {
                    why = "nothing shown, safe " + outside + " / " + inside;
                }
                if (why != null) {
                    wrong++;
                    if (first.isEmpty()) {
                        first = new String(b) + ": " + why;
                    }
                }
            }
            return new Object[]{positions, shown, expected, wrong, viaReply, first};
        });
        c.note(String.format(Locale.ROOT, "%d computer-to-move positions; a safe prefire exists in %d, shown in %d (%d of"
                        + " them a square the computer might take); wrong %d%s", sweep[0], sweep[2], sweep[1], sweep[4],
                sweep[3], ((String) sweep[5]).isEmpty() ? "" : ", first " + sweep[5]));
        c.check((Integer) sweep[0] > 2000, "too few positions");
        c.check((Integer) sweep[3] == 0, sweep[3] + " positions disagree with the independent search, first " + sweep[5]);
        c.check((Integer) sweep[4] > 0, "no position used the new rule (a square the computer might take)");

        // Sneak To Override off: a sneaking misclick stays blocked (the decision the misclick mixin asks).
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            undo.add(c.onClient(mc -> Mod.with(TTT_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(TTT_CFG, "PreventMisclicks", true)));
            undo.add(c.onClient(mc -> Mod.with(TTT_CFG, "SneakOverride", false)));
            Object[] r = c.onClient(mc -> {
                int[] cr = {300, 300, 0};
                BlockPos target = (BlockPos) Mod.staticCall(TTT, "indexToPos", 6, cr);
                BlockPos other = (BlockPos) Mod.staticCall(TTT, "indexToPos", 0, cr);
                Mod.setField(TTT, "boardCr", cr);
                Mod.setField(TTT, "bestMove", target);
                int b0 = (Integer) Mod.staticCall(TTT, "blockedClicks");
                boolean offBlocks = (Boolean) Mod.staticCall(TTT, "shouldBlockClick", other, true);
                Mod.call(Mod.cfg(TTT_CFG), "setSneakOverride", true);
                boolean onBlocks = (Boolean) Mod.staticCall(TTT, "shouldBlockClick", other, true);
                int b1 = (Integer) Mod.staticCall(TTT, "blockedClicks");
                Mod.setField(TTT, "boardCr", null);
                Mod.setField(TTT, "bestMove", null);
                return new Object[]{offBlocks, onBlocks, b1 - b0};
            });
            c.note("sneaking misclick: override off blocks " + r[0] + ", override on blocks " + r[1] + ", blocked " + r[2]);
            c.check(Boolean.TRUE.equals(r[0]) && Boolean.FALSE.equals(r[1]) && (Integer) r[2] == 1,
                    "Sneak To Override does not decide whether sneaking lets a misclick through");
        } finally {
            restore(c, undo);
        }
    }

    static int winner(char[] b) {
        int[][] lines = {{0, 1, 2}, {3, 4, 5}, {6, 7, 8}, {0, 3, 6}, {1, 4, 7}, {2, 5, 8}, {0, 4, 8}, {2, 4, 6}};
        for (int[] l : lines) {
            if (b[l[0]] != '.' && b[l[0]] == b[l[1]] && b[l[0]] == b[l[2]]) {
                return b[l[0]] == 'O' ? 1 : -1;
            }
        }
        return 0;
    }

    /** +1 O wins, 0 draw, -1 X wins, with perfect play. */
    static int minimax(char[] b, boolean oToMove) {
        int w = winner(b);
        if (w != 0) {
            return w;
        }
        boolean full = true;
        int best = oToMove ? -2 : 2;
        for (int i = 0; i < 9; i++) {
            if (b[i] != '.') {
                continue;
            }
            full = false;
            b[i] = oToMove ? 'O' : 'X';
            int v = minimax(b, !oToMove);
            b[i] = '.';
            best = oToMove ? Math.max(best, v) : Math.min(best, v);
        }
        return full ? 0 : best;
    }

    // ---- 1101-pz-beams ---------------------------------------------------------------------------------------------

    static void beams(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        int[] cr = {-640, -640, 0};
        List<BlockPos[]> pairs = new ArrayList<>();
        try {
            inDungeon(c);
            undo.add(c.onClient(mc -> Mod.with(BEAMS_CFG, "Enabled", true)));
            // Four candidate pairs that share no lantern, at the real candidate positions for this "room".
            c.ctx().runOnClient(mc -> {
                List<?> cands = (List<?>) Mod.field(BEAMS, "CANDIDATES");
                Set<BlockPos> used = new HashSet<>();
                for (Object cand : cands) {
                    BlockPos a = (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real",
                            Mod.call(cand, "x1"), Mod.call(cand, "y1"), Mod.call(cand, "z1"), cr);
                    BlockPos b = (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real",
                            Mod.call(cand, "x2"), Mod.call(cand, "y2"), Mod.call(cand, "z2"), cr);
                    if (used.contains(a) || used.contains(b)) {
                        continue;
                    }
                    used.add(a);
                    used.add(b);
                    pairs.add(new BlockPos[]{a, b});
                    if (pairs.size() == 4) {
                        break;
                    }
                }
            });
            c.check(pairs.size() == 4, "found only " + pairs.size() + " disjoint candidate pairs");
            for (BlockPos[] p : pairs) {
                for (BlockPos q : p) {
                    c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:sea_lantern");
                }
            }
            c.waitUntil("the lanterns on the client", mc -> {
                for (BlockPos[] p : pairs) {
                    if (!mc.level.getBlockState(p[0]).is(Blocks.SEA_LANTERN) || !mc.level.getBlockState(p[1]).is(Blocks.SEA_LANTERN)) {
                        return false;
                    }
                }
                return true;
            }, 100);

            Object[] all = c.onClient(mc -> scanAndDraw(mc, cr, "ALL"));
            @SuppressWarnings("unchecked")
            List<Object[]> drawnAll = (List<Object[]>) all[0];
            Set<Integer> colors = new HashSet<>();
            double minDist = Double.MAX_VALUE;
            List<float[]> rgb = new ArrayList<>();
            for (Object[] d : drawnAll) {
                colors.add((Integer) d[2]);
                rgb.add(c.onClient(mc -> (float[]) Mod.staticCall(BEAMS, "paletteColor", (Integer) d[2])));
            }
            for (int i = 0; i < rgb.size(); i++) {
                for (int j = i + 1; j < rgb.size(); j++) {
                    float[] p = rgb.get(i);
                    float[] q = rgb.get(j);
                    minDist = Math.min(minDist, Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1])
                            + (p[2] - q[2]) * (p[2] - q[2])));
                }
            }
            c.note("All: " + drawnAll.size() + " pairs drawn, colors " + colors + ", closest two colors " +
                    String.format(Locale.ROOT, "%.2f", minDist) + " apart (RGB 0-1)");
            c.check(drawnAll.size() == 4 && colors.size() == 4, "four lit pairs should draw in four colors: " + colors);
            c.check(minDist >= 0.5, "two pair colors are only " + minDist + " apart");

            // No creeper in this room: the solver waits 40 scans for one (untestbugs-1109), so give up the wait before One/Next.
            c.ctx().runOnClient(mc -> Mod.setField(BEAMS, "openingUsed", true));
            Object[] one = c.onClient(mc -> scanAndDraw(mc, cr, "ONE"));
            Object[] next = c.onClient(mc -> scanAndDraw(mc, cr, "NEXT"));
            @SuppressWarnings("unchecked")
            List<Object[]> drawnOne = (List<Object[]>) one[0];
            @SuppressWarnings("unchecked")
            List<Object[]> drawnNext = (List<Object[]>) next[0];
            c.check(drawnOne.size() == 1, "One At A Time drew " + drawnOne.size());
            c.check(drawnNext.size() == 2, "Next drew " + drawnNext.size());
            BlockPos shownA = (BlockPos) drawnOne.get(0)[0];
            int shownColor = (Integer) drawnOne.get(0)[2];
            // Finish that pair: its lanterns go out (prismarine), as connecting them does.
            BlockPos[] done = null;
            for (BlockPos[] p : pairs) {
                if (p[0].equals(shownA) || p[1].equals(shownA)) {
                    done = p;
                }
            }
            c.check(done != null, "the shown pair is not one of the four");
            for (BlockPos q : done) {
                c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:prismarine");
            }
            final BlockPos[] finished = done;
            c.waitUntil("the finished pair on the client", mc -> mc.level.getBlockState(finished[0]).is(Blocks.PRISMARINE), 60);
            Object[] after = c.onClient(mc -> scanAndDraw(mc, cr, "ONE"));
            Object[] afterAll = c.onClient(mc -> scanAndDraw(mc, cr, "ALL"));
            @SuppressWarnings("unchecked")
            List<Object[]> drawnAfter = (List<Object[]>) after[0];
            @SuppressWarnings("unchecked")
            List<Object[]> drawnAfterAll = (List<Object[]>) afterAll[0];
            boolean kept = true;
            for (Object[] d : drawnAfterAll) {
                for (Object[] e : drawnAll) {
                    if (d[0].equals(e[0]) && !d[2].equals(e[2])) {
                        kept = false;
                    }
                }
            }
            c.note("One At A Time showed " + shownA.toShortString() + " (color " + shownColor + "); after finishing it, "
                    + (drawnAfter.isEmpty() ? "nothing" : ((BlockPos) drawnAfter.get(0)[0]).toShortString()) + "; "
                    + drawnAfterAll.size() + " pairs left, colors kept " + kept);
            c.check(drawnAfter.size() == 1 && !drawnAfter.get(0)[0].equals(shownA), "One At A Time did not move on");
            c.check(drawnAfterAll.size() == 3 && kept, "the remaining pairs changed color or count");
            // cbeams-1208: no candidate repeats (a repeat filled both Next slots with one line), Next shows two after two are done.
            List<?> candList = (List<?>) c.onClient(mc -> Mod.field(BEAMS, "CANDIDATES"));
            c.check(new HashSet<>(candList.stream().map(Object::toString).toList()).size() == candList.size(),
                    "the candidate list holds the same pair twice");
            BlockPos[] second = null;
            for (Object[] d : drawnAfterAll) {
                if (second == null) {
                    for (BlockPos[] p : pairs) {
                        if (p[0].equals(d[0]) || p[1].equals(d[0])) second = p;
                    }
                }
            }
            c.check(second != null, "no second pair to finish");
            for (BlockPos q : second) {
                c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:prismarine");
            }
            final BlockPos[] second2 = second;
            c.waitUntil("the second finished pair on the client", mc -> mc.level.getBlockState(second2[0]).is(Blocks.PRISMARINE), 60);
            @SuppressWarnings("unchecked")
            List<Object[]> nextTwoLeft = (List<Object[]>) c.onClient(mc -> scanAndDraw(mc, cr, "NEXT"))[0];
            c.check(nextTwoLeft.size() == 2 && !nextTwoLeft.get(0)[0].equals(nextTwoLeft.get(1)[0]),
                    "Next with two pairs left drew " + nextTwoLeft.size() + " sets");
            // The tab list says Creeper Beams is done: nothing is drawn in any mode that same scan.
            Object oldStates = c.onClient(mc -> Mod.field("scorecalc.ScoreCalculatorFeature", "puzzleStates"));
            c.ctx().runOnClient(mc -> Mod.setField("scorecalc.ScoreCalculatorFeature", "puzzleStates", Map.of("creeper beams", '✔')));
            try {
                for (String mode : new String[]{"ALL", "ONE", "NEXT"}) {
                    @SuppressWarnings("unchecked")
                    List<Object[]> hidden = (List<Object[]>) c.onClient(mc -> scanAndDraw(mc, cr, mode))[0];
                    c.check(hidden.isEmpty(), mode + " still drew " + hidden.size() + " sets after the puzzle was done");
                }
            } finally {
                c.ctx().runOnClient(mc -> Mod.setField("scorecalc.ScoreCalculatorFeature", "puzzleStates", oldStates));
            }
        } finally {
            for (BlockPos[] p : pairs) {
                for (BlockPos q : p) {
                    c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:air");
                }
            }
            c.ctx().runOnClient(mc -> resetBeamsVisit());
            restore(c, undo);
            c.hx().sidebarClear();
        }
    }

    // ---- 1104-pz-beams-opening -------------------------------------------------------------------------------------

    static void beamsOpening(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        int[] cr = {-640, -640, 0};
        List<BlockPos> lanterns = new ArrayList<>();
        // The room's centre, where Hypixel's creeper stands on the lower lantern of candidate 0 ([15,74,15] - [15,84,13]).
        BlockPos[] feet = new BlockPos[1];
        try {
            inDungeon(c);
            undo.add(c.onClient(mc -> Mod.with(BEAMS_CFG, "Enabled", true)));
            BlockPos[] vertical = new BlockPos[2];
            BlockPos[] other = new BlockPos[2];
            c.ctx().runOnClient(mc -> {
                List<?> cands = (List<?>) Mod.field(BEAMS, "CANDIDATES");
                for (Object cand : cands) {
                    BlockPos a = (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real",
                            Mod.call(cand, "x1"), Mod.call(cand, "y1"), Mod.call(cand, "z1"), cr);
                    BlockPos b = (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real",
                            Mod.call(cand, "x2"), Mod.call(cand, "y2"), Mod.call(cand, "z2"), cr);
                    if (vertical[0] == null) {
                        vertical[0] = a;
                        vertical[1] = b;
                    } else if (other[0] == null && !a.equals(vertical[0]) && !a.equals(vertical[1])
                            && !b.equals(vertical[0]) && !b.equals(vertical[1])) {
                        other[0] = a;
                        other[1] = b;
                    }
                }
                feet[0] = (BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real", 15, 75, 15, cr);
            });
            c.check(vertical[0] != null && other[0] != null, "no two disjoint candidate pairs");
            c.check(vertical[0].getX() == feet[0].getX() && vertical[0].getZ() == feet[0].getZ() && vertical[1].getY() > vertical[0].getY(),
                    "candidate 0 " + vertical[0] + " - " + vertical[1] + " is not the pair under the room centre " + feet[0]);
            for (BlockPos q : List.of(vertical[0], vertical[1], other[0], other[1])) {
                lanterns.add(q);
                c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:sea_lantern");
            }
            c.waitUntil("the lanterns on the client", mc -> {
                for (BlockPos q : lanterns) {
                    if (!mc.level.getBlockState(q).is(Blocks.SEA_LANTERN)) return false;
                }
                return true;
            }, 100);
            c.server().command("summon minecraft:creeper " + (feet[0].getX() + 0.5) + " " + feet[0].getY() + " " + (feet[0].getZ() + 0.5)
                    + " {NoAI:1b,Silent:1b,Invulnerable:1b,Tags:[\"k560beams\"]}");
            c.waitUntil("the creeper on the client", mc -> !mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.Creeper.class,
                    new net.minecraft.world.phys.AABB(feet[0]).inflate(4)).isEmpty(), 100);
            // The eye beside the other pair: plain "nearest" would open with it.
            Vec3 eye = Vec3.atCenterOf(other[0]);
            c.check(eye.distanceToSqr(Vec3.atCenterOf(vertical[0])) > 25, "the eye is not away from the creeper pair");

            List<Object[]> one = c.onClient(mc -> scanAndDrawFresh(mc, cr, "ONE", eye));
            Object seenFeet = c.onClient(mc -> Mod.field(BEAMS, "creeperFeet"));
            List<Object[]> next = c.onClient(mc -> scanAndDrawAt(mc, cr, "NEXT", eye));
            c.note("creeper at " + seenFeet + "; One At A Time drew " + firsts(one) + ", Next " + firsts(next));
            c.check(seenFeet != null, "the solver never saw the creeper");
            c.check(one.size() == 1 && vertical[0].equals(one.get(0)[0]),
                    "One At A Time should open with the creeper's pair " + vertical[0].toShortString() + ", drew " + firsts(one));
            c.check(next.size() == 2 && vertical[0].equals(next.get(0)[0]) && other[0].equals(next.get(1)[0]),
                    "Next should show the creeper's pair then the nearest: " + firsts(next));

            // No creeper: the nearest pair opens, as before (the control: the creeper is what made the difference).
            c.server().command("kill @e[tag=k560beams]");
            c.waitUntil("the creeper gone on the client", mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.Creeper.class,
                    new net.minecraft.world.phys.AABB(feet[0]).inflate(4)).isEmpty(), 100);
            // untestbugs-1109 (creeper beams): while the solver still waits for the creeper (at most 40 scans) it draws NO step,
            // because a nearest pair shown now would be replaced by the creeper's pair a few ticks later; then the nearest opens.
            List<Object[]> waiting = c.onClient(mc -> scanAndDrawFresh(mc, cr, "ONE", eye));
            c.note("no creeper yet: One At A Time drew " + firsts(waiting));
            c.check(waiting.isEmpty(), "while waiting for the creeper One At A Time drew " + firsts(waiting) + ", want nothing");
            List<Object[]> plain = c.onClient(mc -> {
                List<Object[]> d = List.of();
                for (int i = 0; i < 45; i++) {
                    d = scanAndDrawAt(mc, cr, "ONE", eye);
                }
                return d;
            });
            c.note("no creeper after 45 scans: One At A Time drew " + firsts(plain));
            c.check(plain.size() == 1 && other[0].equals(plain.get(0)[0]),
                    "with no creeper after the wait One At A Time should open with the nearest pair " + other[0].toShortString() + ", drew " + firsts(plain));

            // 1108 (dungsolve): the creeper loads AFTER the first frames drew (nearest pair picked): the opening must still
            // go to the creeper's pair, not stay on the early pick.
            List<Object[]> early = c.onClient(mc -> scanAndDrawFresh(mc, cr, "ONE", eye));
            c.check(early.isEmpty(), "the first scan, before the creeper loaded, drew " + firsts(early) + ", want nothing");
            c.server().command("summon minecraft:creeper " + (feet[0].getX() + 0.5) + " " + feet[0].getY() + " " + (feet[0].getZ() + 0.5)
                    + " {NoAI:1b,Silent:1b,Invulnerable:1b,Tags:[\"k560beams\"]}");
            c.waitUntil("the creeper back on the client", mc -> !mc.level.getEntitiesOfClass(net.minecraft.world.entity.monster.Creeper.class,
                    new net.minecraft.world.phys.AABB(feet[0]).inflate(4)).isEmpty(), 100);
            List<Object[]> late = c.onClient(mc -> scanAndDrawAt(mc, cr, "ONE", eye));
            c.note("creeper seen after an early pick: One At A Time drew " + firsts(late));
            c.check(late.size() == 1 && vertical[0].equals(late.get(0)[0]),
                    "a creeper that loads after the first draw must still open the creeper's pair " + vertical[0].toShortString() + ", drew " + firsts(late));
        } finally {
            c.server().command("kill @e[tag=k560beams]");
            for (BlockPos q : lanterns) {
                c.server().command("setblock " + q.getX() + " " + q.getY() + " " + q.getZ() + " minecraft:air");
            }
            c.ctx().runOnClient(mc -> resetBeamsVisit());
            restore(c, undo);
            c.hx().sidebarClear();
        }
    }

    /** A fresh visit's state: nothing shown yet, the opening pick not made, no creeper seen. */
    private static void resetBeamsVisit() {
        ((List<?>) Mod.field(BEAMS, "shownOrder")).clear();
        Mod.setField(BEAMS, "openingUsed", false);
        Mod.setField(BEAMS, "creeperFeet", null);
        Mod.setField(BEAMS, "creeperMisses", 0);
    }

    private static List<Object[]> scanAndDrawFresh(Minecraft mc, int[] cr, String mode, Vec3 eye) {
        resetBeamsVisit();
        return scanAndDrawAt(mc, cr, mode, eye);
    }

    @SuppressWarnings("unchecked")
    private static List<Object[]> scanAndDrawAt(Minecraft mc, int[] cr, String mode, Vec3 eye) {
        Mod.set(BEAMS_CFG, "setShowMode", Mod.enumValue(BEAMS_CFG + "$ShowMode", mode));
        Mod.staticCall(BEAMS, "rescan", mc.level, cr);
        return (List<Object[]>) Mod.staticCall(BEAMS, "drawnPairsForTest", eye);
    }

    private static String firsts(List<Object[]> drawn) {
        List<String> out = new ArrayList<>();
        for (Object[] d : drawn) out.add(((BlockPos) d[0]).toShortString());
        return out.toString();
    }

    /** Rescan the beams "room" with the mod's own scan and return {what it draws under {@code mode}}. */
    private static Object[] scanAndDraw(Minecraft mc, int[] cr, String mode) {
        Mod.set(BEAMS_CFG, "setShowMode", Mod.enumValue(BEAMS_CFG + "$ShowMode", mode));
        Mod.staticCall(BEAMS, "rescan", mc.level, cr);
        return new Object[]{Mod.staticCall(BEAMS, "drawnPairsForTest", mc.player.getEyePosition())};
    }

    // ---- 1101-pz-icefill -------------------------------------------------------------------------------------------

    static void iceFill(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        // Five ice tiles in the platform floor (y 150) along +x from under his feet; he stands at -619.5, 151, -619.5.
        int y = 150;
        int z = -620;
        int[] xs = {-620, -619, -618, -617, -616};
        try {
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:ice");
            }
            c.server().command("give @p minecraft:diamond_shovel[minecraft:custom_data={ethermerge:1}]");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", -90f, "pitch", 30f);
            c.waitUntil("the tiles on the client", mc -> mc.level.getBlockState(new BlockPos(-616, y, z)).is(Blocks.ICE), 100);
            inDungeon(c);
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        mc.player.getInventory().setSelectedSlot(i);
                    }
                }
            });
            c.waitUntil("the shovel in hand", mc -> mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL), 40);
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "EtherwarpProtection", true)));
            // The drawn path: one straight run across the five tiles (feet height, as the solver stores it).
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                path.add(new Vec3(-619.5, 151.1, -619.5));
                path.add(new Vec3(-615.5, 151.1, -619.5));
            });
            ClickGuardCases.sneak(c, true);
            BlockPos next = new BlockPos(-619, y, z);
            BlockPos skip = new BlockPos(-617, y, z);

            Object[] unreg = warp(c, next);
            c.server().command("setblock -620 " + y + " " + z + " minecraft:packed_ice");
            c.waitUntil("packed ice under him", mc -> mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.PACKED_ICE), 60);
            Object[] good = warp(c, next);
            Object[] wrongTile = warp(c, skip);
            c.server().command("setblock -620 " + y + " " + z + " minecraft:stone");
            c.waitUntil("stone under him", mc -> mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.STONE), 60);
            Object[] offIceAhead = warp(c, skip);
            Object[] offIce = warp(c, next);
            c.server().command("setblock -620 " + y + " " + z + " minecraft:ice");
            c.waitUntil("ice under him again", mc -> mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.ICE), 60);
            c.ctx().runOnClient(mc -> Mod.set(ICE_CFG, "setEtherwarpProtection", false));
            Object[] off = warp(c, next);
            ClickGuardCases.sneak(c, false);
            String report = "tile that never turned -> next: " + str(unreg) + "; packed -> next: " + str(good)
                    + "; packed -> two ahead: " + str(wrongTile) + "; stone -> two ahead: " + str(offIceAhead) + "; stone -> next: " + str(offIce)
                    + "; protection off, unregistered: " + str(off);
            c.note(report);
            System.out.println("[1101-pz-icefill] " + report);
            c.check((Integer) unreg[0] >= 1 && (Integer) unreg[2] == 0,
                    "a warp off a tile that stayed ice long after he got on it was refused (it can hold him there for good)");
            c.check((Integer) good[0] >= 1 && (Integer) good[2] == 0, "the warp to the next spot from packed ice was dropped");
            c.check((Integer) wrongTile[0] == 0 && (Integer) wrongTile[2] == 1, "a warp to the wrong tile was sent");
            c.check((Integer) offIce[0] >= 1 && (Integer) offIce[2] == 0, "the warp from off the ice onto the next spot was dropped");
            c.check((Integer) offIceAhead[0] == 0 && (Integer) offIceAhead[2] == 1, "a warp from off the ice past the next spot was sent");
            c.check((Integer) off[0] >= 1 && (Integer) off[2] == 0, "with protection off a warp was dropped");
        } finally {
            ClickGuardCases.sneak(c, false);
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                Mod.setField(ICE, "inIceFill", false);
            });
            restore(c, undo);
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:stone");
            }
            c.server().command("clear @p minecraft:diamond_shovel");
            c.hx().sidebarClear();
        }
    }

    /**
     * 1102-pz-icefill-flick. His run 2026-11-02 17:06:08: standing on packed ice he turned onto the next tile and clicked in
     * the same tick; the protection judged the crosshair (the next tile) and let it go, Hypixel warped along the look its
     * last movement packet carried, onto the diagonal tile. Here: packed ice under him, the path straight along +x, a
     * diagonal ice tile at +x +z.
     */
    static void iceFillFlick(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        int y = 150;
        int z = -620;
        int[] xs = {-620, -619, -618, -617, -616};
        BlockPos diag = new BlockPos(-619, y, z + 1);
        try {
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:ice");
            }
            c.server().command("setblock " + diag.getX() + " " + y + " " + diag.getZ() + " minecraft:ice");
            c.server().command("setblock -620 " + y + " " + z + " minecraft:packed_ice");
            c.server().command("give @p minecraft:diamond_shovel[minecraft:custom_data={ethermerge:1}]");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", -90f, "pitch", 30f);
            c.waitUntil("the tiles on the client", mc -> mc.level.getBlockState(diag).is(Blocks.ICE)
                    && mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.PACKED_ICE), 100);
            inDungeon(c);
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        mc.player.getInventory().setSelectedSlot(i);
                    }
                }
            });
            c.waitUntil("the shovel in hand", mc -> mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL), 40);
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "EtherwarpProtection", true)));
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                path.add(new Vec3(-619.5, 151.1, -619.5));
                path.add(new Vec3(-615.5, 151.1, -619.5));
            });
            ClickGuardCases.sneak(c, true);
            BlockPos next = new BlockPos(-619, y, z);

            Object[] flick = flickWarp(c, diag, next);
            Object[] after = warp(c, next);
            Object[] reverse = flickWarp(c, next, diag);
            ClickGuardCases.sneak(c, false);
            String report = "heard on the diagonal, aimed at the next tile, same tick: " + str(flick) + " heard " + flick[3]
                    + "; next tick: " + str(after) + "; heard on the next tile, aimed at the diagonal: " + str(reverse)
                    + " heard " + reverse[3];
            c.note(report);
            System.out.println("[1102-pz-icefill-flick] " + report);
            c.check((Boolean) flick[4], "the setup failed: the server had not heard the diagonal look before the flick");
            c.check((Boolean) reverse[4], "the setup failed: the server had not heard the next tile's look before the flick");
            c.check((Integer) flick[0] == 0 && (Integer) flick[2] == 1,
                    "a click the server would warp diagonally on (its heard look) was sent because the crosshair was on the next tile");
            c.check((Integer) after[0] >= 1 && (Integer) after[2] == 0, "the click a tick later, look heard, was dropped");
            c.check((Integer) reverse[0] >= 1 && (Integer) reverse[2] == 0,
                    "a click the server warps onto the next tile with (its heard look) was dropped");
        } finally {
            ClickGuardCases.sneak(c, false);
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                Mod.setField(ICE, "inIceFill", false);
            });
            restore(c, undo);
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:stone");
            }
            c.server().command("setblock " + diag.getX() + " " + y + " " + diag.getZ() + " minecraft:stone");
            c.server().command("clear @p minecraft:diamond_shovel");
            c.hx().sidebarClear();
        }
    }

    /**
     * 1222-pz-icefill-airflick. A click with no block in reach is a bare use, and Hypixel warps it along the look the use
     * carries (1118 of 1214 in his logs), not the one it heard. The next tile here is six blocks off (stone between, so it is
     * still the next spot), a diagonal one beside it, both out of reach. Then the puzzle's own shape: the next tile touching
     * him, and a flick from it out over the ice.
     */
    static void iceFillAirFlick(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        int y = 150;
        int z = -620;
        BlockPos next = new BlockPos(-614, y, z);
        BlockPos diag = new BlockPos(-614, y, z + 1);
        BlockPos touching = new BlockPos(-619, y, z);
        try {
            for (int x = -619; x <= -613; x++) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:stone");
                c.server().command("setblock " + x + " " + y + " " + (z + 1) + " minecraft:stone");
            }
            c.server().command("setblock -614 " + y + " " + z + " minecraft:ice");
            c.server().command("setblock -614 " + y + " " + (z + 1) + " minecraft:ice");
            c.server().command("setblock -620 " + y + " " + z + " minecraft:packed_ice");
            c.server().command("give @p minecraft:diamond_shovel[minecraft:custom_data={ethermerge:1}]");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", -90f, "pitch", 30f);
            c.waitUntil("the tiles on the client", mc -> mc.level.getBlockState(next).is(Blocks.ICE)
                    && mc.level.getBlockState(diag).is(Blocks.ICE)
                    && mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.PACKED_ICE), 100);
            inDungeon(c);
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        mc.player.getInventory().setSelectedSlot(i);
                    }
                }
            });
            c.waitUntil("the shovel in hand", mc -> mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL), 40);
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "EtherwarpProtection", true)));
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                path.add(new Vec3(-619.5, 151.1, -619.5));
                path.add(new Vec3(-612.5, 151.1, -619.5));
            });
            ClickGuardCases.sneak(c, true);

            Object[] onto = flickWarp(c, diag, next);
            Object[] off = flickWarp(c, next, diag);
            c.server().command("setblock -619 " + y + " " + z + " minecraft:ice");
            c.waitUntil("the touching tile on the client", mc -> mc.level.getBlockState(touching).is(Blocks.ICE), 60);
            Object[] out = flickWarp(c, touching, next);
            Object[] in = flickWarp(c, next, touching);
            ClickGuardCases.sneak(c, false);
            String report = "in the air, heard on the diagonal tile and aimed at the next: " + str(onto) + "; heard on the next, aimed at "
                    + "the diagonal: " + str(off) + "; from the touching next tile out over the ice: " + str(out)
                    + "; from out there onto the touching next tile: " + str(in);
            c.note(report);
            System.out.println("[1222-pz-icefill-airflick] " + report);
            for (Object[] f : List.of(onto, off, out, in)) {
                c.check((Boolean) f[4], "the setup failed: the server had not heard the first look before the flick (" + f[3] + ")");
            }
            c.check(!(Boolean) onto[5] && !(Boolean) off[5] && !(Boolean) out[5] && (Boolean) in[5],
                    "the setup failed: a block in reach under the crosshair " + onto[5] + " " + off[5] + " " + out[5] + " " + in[5]);
            List<String> wrong = new ArrayList<>();
            if ((Integer) onto[0] == 0 || (Integer) onto[2] != 0) {
                wrong.add("a click in the air the server warps onto the next tile with (the use's own look) was dropped");
            }
            if ((Integer) off[0] != 0 || (Integer) off[2] != 1) {
                wrong.add("a click in the air the server warps diagonally with (the use's own look) was sent");
            }
            if ((Integer) out[0] != 0 || (Integer) out[2] != 1) {
                wrong.add("a click in the air that warps off the path was sent because the server had heard the next tile's look");
            }
            if ((Integer) in[0] != 0 || (Integer) in[2] != 1) {
                wrong.add("a click on a block in reach the server warps off the path with (its heard look) was sent");
            }
            c.check(wrong.isEmpty(), wrong.toString());
        } finally {
            ClickGuardCases.sneak(c, false);
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                Mod.setField(ICE, "inIceFill", false);
            });
            restore(c, undo);
            for (int x = -620; x <= -613; x++) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:stone");
                c.server().command("setblock " + x + " " + y + " " + (z + 1) + " minecraft:stone");
            }
            c.server().command("clear @p minecraft:diamond_shovel");
            c.hx().sidebarClear();
        }
    }

    /**
     * 1208-pz-icefill-route. Etherwarp Protection on a 5x2 slab, the drawn path along z -620: the touching tile beside him
     * (off the line), the tile two ahead and a tile already used are dropped, no chat line is written, and five clicks onto
     * the next spot in one client task send ONE warp (the rest are judged from where the first puts him).
     */
    static void iceFillRoute(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        int y = 150;
        int z = -620;
        int[] xs = {-620, -619, -618, -617, -616};
        try {
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:ice");
                c.server().command("setblock " + x + " " + y + " " + (z + 1) + " minecraft:ice");
            }
            c.server().command("setblock -620 " + y + " " + z + " minecraft:packed_ice");
            c.server().command("give @p minecraft:diamond_shovel[minecraft:custom_data={ethermerge:1}]");
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", -90f, "pitch", 30f);
            c.waitUntil("the tiles on the client", mc -> mc.level.getBlockState(new BlockPos(-616, y, z + 1)).is(Blocks.ICE)
                    && mc.level.getBlockState(new BlockPos(-620, y, z)).is(Blocks.PACKED_ICE), 100);
            inDungeon(c);
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 9; i++) {
                    if (mc.player.getInventory().getItem(i).is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        mc.player.getInventory().setSelectedSlot(i);
                    }
                }
            });
            c.waitUntil("the shovel in hand", mc -> mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL), 40);
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(ICE_CFG, "EtherwarpProtection", true)));
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                path.add(new Vec3(-619.5, 151.1, -619.5));
                path.add(new Vec3(-615.5, 151.1, -619.5));
            });
            ClickGuardCases.sneak(c, true);
            long mark = dev.testkit.gametest.LogTap.mark();
            BlockPos beside = new BlockPos(-620, y, z + 1);
            BlockPos next = new BlockPos(-619, y, z);

            Object[] side = warp(c, beside);
            Object[] ahead = warp(c, new BlockPos(-618, y, z));
            c.server().command("setblock -619 " + y + " " + z + " minecraft:packed_ice");
            c.waitUntil("the used tile on the client", mc -> mc.level.getBlockState(next).is(Blocks.PACKED_ICE), 60);
            String w1 = where(c);
            Object[] used = warp(c, next);
            c.server().command("setblock -619 " + y + " " + z + " minecraft:ice");
            c.server().command("setblock -619 " + y + " " + (z + 1) + " minecraft:ice");
            c.waitUntil("the tiles restored", mc -> mc.level.getBlockState(next).is(Blocks.ICE)
                    && mc.level.getBlockState(new BlockPos(-619, y, z + 1)).is(Blocks.ICE), 60);
            c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", -90f, "pitch", 30f);
            c.waitUntil("standing again", mc -> mc.player.position().distanceToSqr(-619.5, 151.0, -619.5) < 0.1, 60);
            c.ctx().waitTicks(10);
            Object[] burst = warp(c, next, 5);
            String w2 = where(c);
            ClickGuardCases.sneak(c, false);
            long lines = ClickGuardCases.chatLines(mark, "Etherwarp blocked");
            String report = "touching tile beside him: " + str(side) + "; two ahead: " + str(ahead) + "; used tile: " + str(used)
                    + "; at used " + w1 + "; at burst " + w2 + "; five clicks in one task: " + burst[0] + " sent, " + burst[2] + " blocked (" + burst[1] + "); chat lines " + lines;
            c.note(report);
            System.out.println("[1208-pz-icefill-route] " + report);
            c.check((Integer) side[0] == 0 && (Integer) side[2] == 1, "a warp onto the touching tile off the line was sent");
            c.check((Integer) ahead[0] == 0 && (Integer) ahead[2] == 1, "a warp two ahead was sent");
            c.check((Integer) used[0] == 0 && (Integer) used[2] == 1, "a warp onto a used tile was sent");
            c.check((Integer) burst[0] >= 1 && (Integer) burst[0] <= 3 && (Integer) burst[2] == 4, "five clicks in one task did not send exactly one warp");
            c.check(lines == 0, "a blocked warp wrote a chat line");
        } finally {
            ClickGuardCases.sneak(c, false);
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Vec3> path = (List<Vec3>) Mod.field(ICE, "currentPath");
                path.clear();
                Mod.setField(ICE, "inIceFill", false);
            });
            restore(c, undo);
            for (int x : xs) {
                c.server().command("setblock " + x + " " + y + " " + z + " minecraft:stone");
                c.server().command("setblock " + x + " " + y + " " + (z + 1) + " minecraft:stone");
            }
            c.server().command("clear @p minecraft:diamond_shovel");
            c.hx().sidebarClear();
        }
    }

    private static String where(Session c) throws Exception {
        return c.onClient(mc -> mc.player.position() + " on " + mc.level.getBlockState(net.minecraft.core.BlockPos.containing(
                mc.player.position().x, mc.player.position().y + 0.01, mc.player.position().z).below()).getBlock());
    }

    private static float[] lookAt(Minecraft mc, BlockPos tile) {
        Vec3 d = Vec3.atCenterOf(tile).add(0, 0.5, 0).subtract(mc.player.getEyePosition());
        float want = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float now = mc.player.getYRot();
        return new float[]{now + net.minecraft.util.Mth.wrapDegrees(want - now),
                (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)))};
    }

    /**
     * Aim at {@code heardTile} and let three ticks report it, then in ONE client task (no movement packet between) turn
     * onto {@code aimTile} and right click the way the use key does. Returns {packets sent, verdict, warps blocked, the
     * heard look, whether the heard look was the heardTile aim, whether his crosshair was on a block in reach}.
     */
    private static Object[] flickWarp(Session c, BlockPos heardTile, BlockPos aimTile) throws Exception {
        float[] heardAim = c.onClient(mc -> {
            float[] a = lookAt(mc, heardTile);
            mc.player.setYRot(a[0]);
            mc.player.setXRot(a[1]);
            return a;
        });
        c.ctx().waitTicks(3);
        Object[] r = c.onClient(mc -> {
            float[] heard = (float[]) Mod.staticCall("util.RightClick", "heardLook");
            boolean heardOk = heard != null && Math.abs(heard[0] - heardAim[0]) < 0.01f && Math.abs(heard[1] - heardAim[1]) < 0.01f;
            int blocked0 = (Integer) Mod.staticCall(ICE, "blockedWarps");
            float[] a = lookAt(mc, aimTile);
            mc.player.setYRot(a[0]);
            mc.player.setXRot(a[1]);
            PacketTrace.start();
            Mod.setField(ICE, "inIceFill", true);
            try {
                // The test server never lands these warps: each click starts with none on its way.
                Mod.setField(ICE, "pendFrom", null);
            } catch (RuntimeException | AssertionError ignored) {
            }
            boolean onBlock;
            try {
                Method pick = Minecraft.class.getDeclaredMethod("pick", float.class);
                pick.setAccessible(true);
                pick.invoke(mc, 1.0f); // the crosshair of this look, as the tick takes it before his keys
                onBlock = mc.hitResult != null && mc.hitResult.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK;
                Method m = Minecraft.class.getDeclaredMethod("startUseItem");
                m.setAccessible(true);
                m.invoke(mc);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            String heardText = heard == null ? "none" : String.format(Locale.ROOT, "%.2f/%.2f (aim %.2f/%.2f)",
                    heard[0], heard[1], heardAim[0], heardAim[1]);
            return new Object[]{blocked0, heardText, heardOk, onBlock};
        });
        c.ctx().waitTicks(3);
        return c.onClient(mc -> {
            PacketTrace.stop();
            int sent = PacketTrace.sent("use_item") + PacketTrace.sent("use_item_on");
            int blocked = (Integer) Mod.staticCall(ICE, "blockedWarps") - (Integer) r[0];
            return new Object[]{sent, Mod.staticCall(ICE, "lastVerdict"), blocked, r[1], r[2], r[3]};
        });
    }

    private static String str(Object[] r) {
        return r[0] + " use packet(s), " + r[2] + " blocked (" + r[1] + ")";
    }

    /**
     * Aim at the top of {@code tile} and right click the way the use key does (vanilla's {@code startUseItem}).
     * Returns {use + use_item_on packets sent, the protection's verdict, warps it blocked}.
     */
    private static Object[] warp(Session c, BlockPos tile) throws Exception {
        return warp(c, tile, 1);
    }

    /** As {@link #warp(Session, BlockPos)} with {@code clicks} right clicks in the one client task. */
    private static Object[] warp(Session c, BlockPos tile, int clicks) throws Exception {
        c.ctx().runOnClient(mc -> {
            Vec3 d = Vec3.atCenterOf(tile).add(0, 0.5, 0).subtract(mc.player.getEyePosition());
            float want = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            float now = mc.player.getYRot();
            mc.player.setYRot(now + net.minecraft.util.Mth.wrapDegrees(want - now));
            mc.player.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z))));
        });
        c.ctx().waitTicks(3);
        Object[] r = c.onClient(mc -> {
            int blocked0 = (Integer) Mod.staticCall(ICE, "blockedWarps");
            PacketTrace.start();
            // The tick has just said where he is; the solver's own tick sets this only in the real room.
            Mod.setField(ICE, "inIceFill", true);
            try {
                // The test server never lands these warps: each click starts with none on its way.
                Mod.setField(ICE, "pendFrom", null);
            } catch (RuntimeException | AssertionError ignored) {
            }
            try {
                Method m = Minecraft.class.getDeclaredMethod("startUseItem");
                m.setAccessible(true);
                for (int k = 0; k < clicks; k++) {
                    m.invoke(mc);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return new Object[]{blocked0};
        });
        c.ctx().waitTicks(3);
        return c.onClient(mc -> {
            PacketTrace.stop();
            int sent = PacketTrace.sent("use_item") + PacketTrace.sent("use_item_on");
            int blocked = (Integer) Mod.staticCall(ICE, "blockedWarps") - (Integer) r[0];
            return new Object[]{sent, Mod.staticCall(ICE, "lastVerdict"), blocked};
        });
    }

    // ---- 1101-pz-tpmaze --------------------------------------------------------------------------------------------

    static void teleportMaze(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            undo.add(c.onClient(mc -> Mod.with(MAZE_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(MAZE_CFG, "CurrentCellOnly", false)));
            undo.add(c.onClient(mc -> Mod.with(MAZE_CFG, "BestPadOnly", false)));
            Object[] r = c.onClient(mc -> {
                // Two cells of four pads and a start pad, at made-up coordinates.
                java.util.LinkedHashSet<BlockPos> pads = new java.util.LinkedHashSet<>();
                List<Set<BlockPos>> cells = new ArrayList<>();
                for (int cell = 0; cell < 2; cell++) {
                    java.util.LinkedHashSet<BlockPos> set = new java.util.LinkedHashSet<>();
                    for (int i = 0; i < 4; i++) {
                        BlockPos p = new BlockPos(1000 + cell * 10 + (i % 2) * 6, 69, 1000 + (i / 2) * 6);
                        set.add(p);
                        pads.add(p);
                    }
                    cells.add(set);
                }
                BlockPos start = new BlockPos(1005, 69, 990);
                pads.add(start);
                BlockPos best = cells.get(0).stream().skip(2).findFirst().orElseThrow();
                Mod.setField(MAZE, "tpPads", pads);
                Mod.setField(MAZE, "realCells", cells);
                Mod.setField(MAZE, "best", best);
                Mod.setField(MAZE, "correctPortals", new java.util.LinkedHashSet<BlockPos>());
                Vec3 inCell0 = Vec3.atCenterOf(cells.get(0).iterator().next()).add(0, 0.6, 0);
                int all = ((List<?>) Mod.staticCall(MAZE, "padsToDraw", inCell0)).size();
                Mod.set(MAZE_CFG, "setCurrentCellOnly", true);
                List<?> cell = (List<?>) Mod.staticCall(MAZE, "padsToDraw", inCell0);
                boolean cellIsCell0 = cell.size() == 4 && cells.get(0).containsAll(cell);
                int atStart = ((List<?>) Mod.staticCall(MAZE, "padsToDraw", Vec3.atCenterOf(start))).size();
                Mod.set(MAZE_CFG, "setBestPadOnly", true);
                List<?> only = (List<?>) Mod.staticCall(MAZE, "padsToDraw", inCell0);
                Mod.setField(MAZE, "best", null);
                java.util.LinkedHashSet<BlockPos> exit = new java.util.LinkedHashSet<>();
                exit.add(start);
                Mod.setField(MAZE, "correctPortals", exit);
                List<?> onlyExit = (List<?>) Mod.staticCall(MAZE, "padsToDraw", inCell0);
                // The tracer is drawn in the highlight color of the pad it points to (no color of its own).
                Mod.setField(MAZE, "correctPortals", new java.util.LinkedHashSet<BlockPos>());
                float green = ((float[]) Mod.staticCall(MAZE, "padColor", best))[2];
                java.util.LinkedHashSet<BlockPos> one = new java.util.LinkedHashSet<>();
                one.add(best);
                Mod.setField(MAZE, "correctPortals", one);
                float[] exitColor = (float[]) Mod.staticCall(MAZE, "padColor", best);
                String color = green + " then " + exitColor[0] + "," + exitColor[1] + "," + exitColor[2];
                Mod.setField(MAZE, "tpPads", new java.util.LinkedHashSet<BlockPos>());
                Mod.setField(MAZE, "realCells", new ArrayList<Set<BlockPos>>());
                Mod.setField(MAZE, "best", null);
                Mod.setField(MAZE, "correctPortals", new java.util.LinkedHashSet<BlockPos>());
                return new Object[]{all, cellIsCell0, atStart, only, best, onlyExit, start, color};
            });
            c.note("all " + r[0] + ", current cell is cell 0 " + r[1] + ", at the start pad " + r[2] + ", best only "
                    + r[3] + " (best " + r[4] + "), exit only " + r[5] + ", pad color " + r[7]);
            c.check((Integer) r[0] == 9, "both off should draw all 9 pads, drew " + r[0]);
            c.check(Boolean.TRUE.equals(r[1]), "Current Cell Only did not draw just his cell");
            c.check((Integer) r[2] == 9, "at the start pad (no cell) every pad should draw, drew " + r[2]);
            c.check(List.of(r[4]).equals(r[3]), "Best Pad Only drew " + r[3]);
            c.check(List.of(r[6]).equals(r[5]), "Best Pad Only with one exit candidate drew " + r[5]);
            c.check("1.0 then 0.33,1.0,0.33".equals(r[7]), "the pad color the tracer follows was " + r[7]);
        } finally {
            restore(c, undo);
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(MAZE_CFG), "save"));
        }
    }

    // ---- Simon Says ------------------------------------------------------------------------------------------------

    private static final BlockPos A = new BlockPos(111, 123, 92);
    private static final BlockPos B = new BlockPos(111, 122, 94);
    private static final BlockPos C = new BlockPos(111, 121, 93);

    /** The device built (idle), him at it, Simon Says on and at the device. */
    private static void ssSetUp(Session c, List<AutoCloseable> undo) {
        c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
        c.waitUntil("DungeonState F7", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        undo.add(c.onClient(mc -> Mod.with(SS_CFG, "SolverEnabled", true)));
        undo.add(c.onClient(mc -> Mod.with(SS_CFG, "AutoRestartEnabled", false)));
        undo.add(c.onClient(mc -> Mod.with(SS_CFG, "PreventMisclicksEnabled", true)));
        c.hx().call("boss.ss.build", "rounds", 4, "line", true, "seed", 71);
        SimonSaysCases.tpToDevice(c);
        c.waitUntil("the client to have the device", mc ->
                mc.level.getBlockState(new BlockPos(111, 120, 92)).is(Blocks.OBSIDIAN)
                        && mc.level.getBlockState(SimonSaysCases.START).is(Blocks.STONE_BUTTON), 200);
        c.ctx().waitTicks(5);
        undo.add(c.onClient(mc -> Mod.with(SS_CFG, "Enabled", true)));
        c.waitUntil("Simon Says at the device", mc -> (Boolean) Mod.field(SS, "wasActive"), 200);
        c.ctx().waitTicks(10);
    }

    private static void ssTearDown(Session c, List<AutoCloseable> undo) {
        // Off the device BEFORE it is cleared: clearing first dropped him through the floor it stood on, and GrimAC
        // flagged the fall (GroundSpoof + Simulation x4 at a case boundary, 1101-ss-skip-second's first 26.2 run).
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
        c.ctx().waitTicks(5);
        c.hx().call("boss.ss.clear");
        restore(c, undo);
        c.hx().sidebarClear();
    }

    private static void light(Session c, BlockPos lantern) {
        c.server().command("setblock " + lantern.getX() + " " + lantern.getY() + " " + lantern.getZ() + " minecraft:sea_lantern");
        c.waitUntil("lit " + lantern.toShortString(), mc -> mc.level.getBlockState(lantern).is(Blocks.SEA_LANTERN), 40);
        c.ctx().waitTicks(2);
        c.server().command("setblock " + lantern.getX() + " " + lantern.getY() + " " + lantern.getZ() + " minecraft:obsidian");
        // No wait here: a grid left dark for 3 ticks reads as a show the start button cut (the sim's gap is 2).
        c.waitUntil("dark " + lantern.toShortString(), mc -> mc.level.getBlockState(lantern).is(Blocks.OBSIDIAN), 40);
    }

    /** A goes out and B lights in one server tick, as a landed skip's first show does: a longer gap reads as a cut show. */
    private static void lightPair(Session c, BlockPos a, BlockPos b) {
        c.server().command("setblock " + a.getX() + " " + a.getY() + " " + a.getZ() + " minecraft:sea_lantern");
        c.waitUntil("lit " + a.toShortString(), mc -> mc.level.getBlockState(a).is(Blocks.SEA_LANTERN), 40);
        c.ctx().waitTicks(2);
        com.google.gson.JsonArray blocks = new com.google.gson.JsonArray();
        blocks.add(a.getX() + " " + a.getY() + " " + a.getZ() + " minecraft:obsidian");
        blocks.add(b.getX() + " " + b.getY() + " " + b.getZ() + " minecraft:sea_lantern");
        com.google.gson.JsonObject args = new com.google.gson.JsonObject();
        args.add("blocks", blocks);
        c.hx().call("dungeon.blocks", args);
        c.waitUntil("lit " + b.toShortString(), mc -> mc.level.getBlockState(b).is(Blocks.SEA_LANTERN), 40);
        c.ctx().waitTicks(2);
        c.server().command("setblock " + b.getX() + " " + b.getY() + " " + b.getZ() + " minecraft:obsidian");
        c.waitUntil("dark " + b.toShortString(), mc -> mc.level.getBlockState(b).is(Blocks.OBSIDIAN), 40);
        c.ctx().waitTicks(2);
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> order(Session c) {
        return c.onClient(mc -> new ArrayList<>((List<BlockPos>) Mod.field(SS, "clickInOrder")));
    }

    /** A skip attempt, then the device lights A, B, A again, B, C: the re-light drops A, leaving B, C. */
    static void ssRelight(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            ssSetUp(c, undo);
            int drops0 = c.onClient(mc -> (Integer) Mod.field(SS, "skipRelightDrops"));
            c.ctx().runOnClient(mc -> {
                ((List<?>) Mod.field(SS, "clickInOrder")).clear();
                Mod.setField(SS, "clickNeeded", 0);
                Mod.setField(SS, "firstPhase", true);
                Mod.setField(SS, "autoStartClickedThisPhase", true);
                Mod.setField(SS, "skipDropped", false);
                Mod.setField(SS, "totalClicksThisAttempt", 0);
            });
            lightPair(c, A, B);
            List<BlockPos> beforeRelight = order(c);
            light(c, A);
            light(c, B);
            light(c, C);
            List<BlockPos> after = order(c);
            int drops = c.onClient(mc -> (Integer) Mod.field(SS, "skipRelightDrops")) - drops0;
            c.note("after A, B: " + beforeRelight + "; after A, B, A, B, C: " + after + "; re-light drops " + drops);
            c.check(beforeRelight.equals(List.of(A, B)), "the first two lights were not recorded in order: " + beforeRelight);
            c.check(drops == 1, "the re-light rule fired " + drops + " times, expected once");
            c.check(after.equals(List.of(B, C)), "after a landed skip the sequence should be B, C, got " + after);
        } finally {
            ssTearDown(c, undo);
        }
    }

    /**
     * A skip attempt, then lights A (the old pattern's first), B, A: the new pattern holds the old first light as its second
     * step, so nothing replays after it and it stays a step (B, A). Dropping it lost the round (the sim run of 12-13).
     */
    static void ssOldFirst(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            ssSetUp(c, undo);
            c.ctx().runOnClient(mc -> {
                ((List<?>) Mod.field(SS, "clickInOrder")).clear();
                Mod.setField(SS, "clickNeeded", 0);
                Mod.setField(SS, "firstPhase", true);
                Mod.setField(SS, "autoStartClickedThisPhase", true);
                Mod.setField(SS, "skipDropped", false);
                Mod.setField(SS, "totalClicksThisAttempt", 0);
            });
            light(c, A);
            light(c, B);
            light(c, A);
            c.ctx().waitTicks(14);
            List<BlockPos> after = order(c);
            c.note("after A, B, A: " + after);
            c.check(after.equals(List.of(B, A)), "the sequence should be B, A, got " + after);
        } finally {
            ssTearDown(c, undo);
        }
    }

    /**
     * After a wrong press the device may show a stray round 1 (lantern S) and cut it off with the round 2 show 4-8 ticks
     * later: one batch takes the buttons away, lights round 2's first lantern and puts S out (his sim run of 12-13 01:00:26,
     * S out after the reset edge). S went dark after the reset, so it was recorded as step 1 and pressed: broken again.
     * Second half: a show whose first lantern lights one tick before its grid batch (a split packet) keeps that lantern.
     */
    static void ssStrayStaleDark(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        BlockPos s = new BlockPos(111, 122, 95), p0 = new BlockPos(111, 121, 95), p1 = new BlockPos(111, 121, 92);
        List<BlockPos> cells = new ArrayList<>();
        for (int y = 120; y <= 123; y++) {
            for (int z = 92; z <= 95; z++) {
                cells.add(new BlockPos(111, y, z));
                cells.add(new BlockPos(110, y, z));
            }
        }
        java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.LinkedHashMap<>();
        try {
            ssSetUp(c, undo);
            c.ctx().runOnClient(mc -> cells.forEach(p -> before.put(p, mc.level.getBlockState(p))));
            int skipped0 = staleSkipped(c);
            // The state after an override press: one click counted, round 1's corrections off.
            c.ctx().runOnClient(mc -> {
                ((List<?>) Mod.field(SS, "clickInOrder")).clear();
                Mod.setField(SS, "clickNeeded", 0);
                Mod.setField(SS, "firstPhase", false);
                Mod.setField(SS, "autoStartClickedThisPhase", false);
                Mod.setField(SS, "skipDropped", false);
                Mod.setField(SS, "totalClicksThisAttempt", 1);
            });
            List<BlockPos> stray = show(c, s, p0, p1, 6);
            // A show whose first lantern came one tick before its grid batch: nothing stale, it stays step 1.
            BlockPos a = A, d = C;
            List<BlockPos> split = show(c, null, a, d, 1);
            int skipped = staleSkipped(c) - skipped0;
            c.note("stray " + s.toShortString() + " cut off by the round 2 show: " + stray + "; split first lantern: " + split
                    + "; stale lanterns skipped " + skipped);
            c.check(stray.equals(List.of(p0, p1)), "round 2 should read " + List.of(p0, p1) + ", got " + stray);
            c.check(split.equals(List.of(a, d)), "a split first lantern should stay step 1: got " + split);
            c.check(skipped == 1, "the stale lantern was skipped " + skipped + " times, expected once");
        } finally {
            c.ctx().runOnClient(mc -> before.forEach((p, st) -> mc.level.setServerVerifiedBlockState(p, st, 19)));
            ssTearDown(c, undo);
        }
    }

    /** 0 on a jar without the counter, so the recorded steps are what fails there. */
    private static int staleSkipped(Session c) {
        return c.onClient(mc -> {
            try {
                return (Integer) Mod.field(SS, "staleDarkSkipped");
            } catch (Throwable absent) {
                return 0;
            }
        });
    }

    /**
     * The grid up; {@code early} (or with none, {@code first}) lit {@code litAhead} ticks before one batch that takes every
     * button away, in which, with early set, {@code first} lights after the grid is gone and early goes dark last. Then
     * first dark, second lit and dark. Client side only, in the order a section update applies them.
     */
    private static List<BlockPos> show(Session c, BlockPos early, BlockPos first, BlockPos second, int litAhead) {
        List<BlockPos> buttons = new ArrayList<>();
        for (int y = 120; y <= 123; y++) {
            for (int z = 92; z <= 95; z++) {
                buttons.add(new BlockPos(110, y, z));
            }
        }
        setClient(c, buttons, Blocks.STONE_BUTTON);
        c.ctx().waitTicks(2);
        BlockPos ahead = early != null ? early : first;
        setClient(c, List.of(ahead), Blocks.SEA_LANTERN);
        c.ctx().waitTicks(litAhead);
        c.ctx().runOnClient(mc -> {
            var air = Blocks.AIR.defaultBlockState();
            for (int i = 0; i < buttons.size(); i++) {
                mc.level.setServerVerifiedBlockState(buttons.get(i), air, 19);
                if (i == 9 && early != null) {
                    mc.level.setServerVerifiedBlockState(first, Blocks.SEA_LANTERN.defaultBlockState(), 19);
                }
            }
            if (early != null) {
                mc.level.setServerVerifiedBlockState(early, Blocks.OBSIDIAN.defaultBlockState(), 19);
            }
        });
        c.ctx().waitTicks(4);
        setClient(c, List.of(first), Blocks.OBSIDIAN);
        c.ctx().waitTicks(2);
        setClient(c, List.of(second), Blocks.SEA_LANTERN);
        c.ctx().waitTicks(2);
        setClient(c, List.of(second), Blocks.OBSIDIAN);
        c.ctx().waitTicks(4);
        return order(c);
    }

    private static void setClient(Session c, List<BlockPos> at, net.minecraft.world.level.block.Block block) {
        c.ctx().runOnClient(mc -> at.forEach(p -> mc.level.setServerVerifiedBlockState(p, block.defaultBlockState(), 19)));
    }

    /** A skip attempt and lights A, B: Prevent Misclicks lets the second light through until the first click lands. */
    static void ssSecond(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            ssSetUp(c, undo);
            Object[] r = c.onClient(mc -> {
                @SuppressWarnings("unchecked")
                List<BlockPos> list = (List<BlockPos>) Mod.field(SS, "clickInOrder");
                list.clear();
                list.add(A);
                list.add(B);
                Mod.setField(SS, "clickNeeded", 0);
                Mod.setField(SS, "totalClicksThisAttempt", 0);
                Mod.setField(SS, "autoStartClickedThisPhase", true);
                boolean second = (Boolean) Mod.staticCall(SS, "shouldBlockClick", B.west(), false);
                boolean first = (Boolean) Mod.staticCall(SS, "shouldBlockClick", A.west(), false);
                boolean third = (Boolean) Mod.staticCall(SS, "shouldBlockClick", C.west(), false);
                Mod.setField(SS, "autoStartClickedThisPhase", false);
                boolean secondNoSkip = (Boolean) Mod.staticCall(SS, "shouldBlockClick", B.west(), false);
                list.clear();
                return new Object[]{second, first, third, secondNoSkip};
            });
            c.note("after a skip attempt: second blocked " + r[0] + ", first " + r[1] + ", other " + r[2]
                    + "; with no skip attempt the second is blocked " + r[3]);
            c.check(Boolean.FALSE.equals(r[0]), "the second light was blocked after a skip attempt");
            c.check(Boolean.FALSE.equals(r[1]), "the first light was blocked");
            c.check(Boolean.TRUE.equals(r[2]), "a light not in the sequence was let through");
            c.check(Boolean.TRUE.equals(r[3]), "with no skip attempt the second light was let through");
        } finally {
            ssTearDown(c, undo);
        }
    }

    /**
     * The device runs round 1; the test makes the mod's reading wrong (as a misread reveal would), then presses the right
     * button sneaking (the override). The device takes it; the mod must count the press and read round 2 fresh, in the
     * device's order - not with round 1's reverse applied to it (which the grid reset re-armed when no click had counted).
     */
    static void ssOverrideRescan(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            ssSetUp(c, undo);
            int unknown0 = c.onClient(mc -> (Integer) Mod.field(SS, "unknownPresses"));
            SimonSaysCases.click(c, SimonSaysCases.START);
            c.waitUntil("round 1 buttons (Hx)", mc -> {
                var st = SimonSaysCases.state(c);
                return "INPUT".equals(st.get("phase").getAsString()) && st.get("round").getAsInt() == 1;
            }, 400);
            c.ctx().waitTicks(14);
            var seq = SimonSaysCases.state(c).getAsJsonArray("sequence");
            BlockPos first = at(seq, 0);
            // The mod "misread" the reveal: it holds some other lantern.
            BlockPos other = first.equals(A) ? B : A;
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<BlockPos> list = (List<BlockPos>) Mod.field(SS, "clickInOrder");
                list.clear();
                list.add(other);
                Mod.setField(SS, "clickNeeded", 0);
            });
            ClickGuardCases.sneak(c, true);
            SimonSaysCases.click(c, first.west());
            c.ctx().waitTicks(4);
            ClickGuardCases.sneak(c, false);
            c.waitUntil("round 2 buttons (Hx)", mc -> {
                var st = SimonSaysCases.state(c);
                return "INPUT".equals(st.get("phase").getAsString()) && st.get("round").getAsInt() == 2;
            }, 400);
            c.ctx().waitTicks(14);
            var seq2 = SimonSaysCases.state(c).getAsJsonArray("sequence");
            List<BlockPos> want = List.of(at(seq2, 0), at(seq2, 1));
            List<BlockPos> got = order(c);
            int unknown = c.onClient(mc -> (Integer) Mod.field(SS, "unknownPresses")) - unknown0;
            int broke = c.events("ss.broke").size();
            c.note("round 1 press on " + first.toShortString() + " while the mod held " + other.toShortString()
                    + ": unknown presses " + unknown + ", breaks " + broke + "; round 2 device " + want + ", mod " + got);
            c.check(broke == 0, "the device broke");
            c.check(unknown == 1, "the override press was counted " + unknown + " times as unknown, expected 1");
            c.check(got.equals(want), "round 2 was read as " + got + ", the device showed " + want);
        } finally {
            ClickGuardCases.sneak(c, false);
            ssTearDown(c, undo);
        }
    }

    private static BlockPos at(com.google.gson.JsonArray seq, int k) {
        var xyz = seq.get(k).getAsJsonArray();
        return new BlockPos(xyz.get(0).getAsInt(), xyz.get(1).getAsInt(), xyz.get(2).getAsInt());
    }

    // ---- 1108 dungeon HUD fixes -------------------------------------------------------------------------------------

    /** The Quiz Timer must not outlive the boss entry (it used to stay until the run ended). */
    static void quizBoss(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            inDungeon(c);
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "Enabled", true)));
            undo.add(c.onClient(mc -> Mod.with(QUIZ_CFG, "ShowTimer", true)));
            c.hx().chat("[STATUE] Oruo the Omniscient: I am Oruo the Omniscient. I have lived many lives. I have learned all there is to know.");
            c.waitUntil("QuizState in progress", mc -> (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "inProgress"), 60);
            String before = c.onClient(mc -> (String) Mod.staticCall(QUIZ, "timerText"));
            c.check(before != null && before.contains("Quiz 1/3"), "the timer never showed before the boss: " + before);
            c.ctx().runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "bossLatched", true));
            c.ctx().waitTicks(5);
            String after = c.onClient(mc -> (String) Mod.staticCall(QUIZ, "timerText"));
            boolean going = c.onClient(mc -> (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "inProgress"));
            c.note("timer before boss \"" + before + "\", after \"" + after + "\", quiz still in progress " + going);
            c.check(after == null, "the Quiz Timer still shows after entering the boss: " + after);
            c.check(!going, "the quiz state survived the boss entry");
        } finally {
            c.ctx().runOnClient(mc -> Mod.setField("livemap.LiveMapFeature", "bossLatched", false));
            restore(c, undo);
        }
    }

    /** A wither at 0 hp (death animation) must stop counting as a real boss wither, so its highlight drops. */
    static void witherDying(Session c) throws Exception {
        try {
            c.server().sync(20);
            c.server().command("execute at @p run summon wither ~ ~6 ~ {Tags:[\"wd1108\"],NoAI:1b,Silent:1b,Invul:0,PersistenceRequired:1b}");
            c.waitUntil("the client to have the wither", mc -> !mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class,
                    mc.player.getBoundingBox().inflate(20)).isEmpty(), 200);
            boolean alive = c.onClient(mc -> (Boolean) Mod.staticCall("cheatutils.WitherEspFeature", "isRealWither",
                    mc.level.getEntitiesOfClass(net.minecraft.world.entity.boss.wither.WitherBoss.class,
                            mc.player.getBoundingBox().inflate(20)).get(0)));
            boolean dying = c.onClient(mc -> {
                net.minecraft.world.entity.boss.wither.WitherBoss w = mc.level.getEntitiesOfClass(
                        net.minecraft.world.entity.boss.wither.WitherBoss.class,
                        mc.player.getBoundingBox().inflate(20)).get(0);
                w.setHealth(0f);
                return (Boolean) Mod.staticCall("cheatutils.WitherEspFeature", "isRealWither", w);
            });
            c.note("real wither at full hp: " + alive + ", at 0 hp: " + dying);
            c.check(alive, "a live wither was not counted as a real boss wither (test premise)");
            c.check(!dying, "a wither at 0 hp still counts as a real boss wither, so its highlight stays");
        } finally {
            c.server().command("kill @e[tag=wd1108]");
        }
    }

    /** Hypixel can leave a dead boss wither at 1 hp: its death line drops the highlight at once, 1 hp without one keeps it. */
    static void witherDeathLine(Session c) throws Exception {
        String esp = "cheatutils.WitherEspFeature";
        try {
            c.server().sync(20);
            c.server().command("execute at @p run summon wither ~ ~6 ~ {Tags:[\"wd1208\"],NoAI:1b,Silent:1b,Invul:0,PersistenceRequired:1b}");
            // The dying wither of 1108-wither-dying can still be on the client: take the live one.
            c.waitUntil("the client to have the wither", mc -> !mc.level.getEntitiesOfClass(
                    net.minecraft.world.entity.boss.wither.WitherBoss.class,
                    mc.player.getBoundingBox().inflate(20), w -> w.deathTime == 0 && !w.isRemoved()).isEmpty(), 200);
            java.util.function.Function<String, Boolean> real = line -> c.onClient(mc -> {
                if (line != null) {
                    Mod.staticCall(esp, "onChat", line);
                }
                net.minecraft.world.entity.boss.wither.WitherBoss w = mc.level.getEntitiesOfClass(
                        net.minecraft.world.entity.boss.wither.WitherBoss.class,
                        mc.player.getBoundingBox().inflate(20), x -> x.deathTime == 0 && !x.isRemoved()).get(0);
                w.setHealth(1f);
                c.note("wither: removed=" + w.isRemoved() + " invisible=" + w.isInvisible() + " invul=" + w.getInvulnerableTicks()
                        + " hp=" + w.getHealth() + " dying=" + w.isDeadOrDying() + " deathTime=" + w.deathTime + " line=" + line);
                return (Boolean) Mod.staticCall(esp, "isRealWither", w);
            });
            boolean midFight = real.apply("[BOSS] Maxor: THIS IS NOT FAIR.");
            boolean afterDeath = real.apply("[BOSS] Maxor: I'M TOO YOUNG TO DIE AGAIN!");
            boolean sameBossLine = real.apply("[BOSS] Maxor: AGAIN?");
            boolean nextBoss = real.apply("[BOSS] Storm: Pathetic Maxor, just like expected.");
            c.note("at 1 hp: mid-fight " + midFight + ", after Maxor's death line " + afterDeath
                    + ", Maxor speaks again " + sameBossLine + ", Storm speaks " + nextBoss);
            c.check(midFight, "a wither at 1 hp with no death line stopped counting as a boss wither");
            c.check(!afterDeath, "the wither still counts as a real boss after its death line");
            c.check(!sameBossLine, "the dead boss's next line brought the highlight back");
            c.check(nextBoss, "the next boss's line did not bring the highlight back");
        } finally {
            c.server().command("kill @e[tag=wd1208]");
        }
    }

    /** Rays of one shot (new Beam objects a tick apart) share one start time, so they fade out together. */
    static void mageBeamTogether(Session c) throws Exception {
        String beam = "dungeonextras.MageBeamFeature";
        try {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(beam, "clearForTest");
                for (int i = 0; i < 8; i++) {
                    Mod.staticCall(beam, "pointForTest", 0.5 * i, 70.0, 0.0);
                }
            });
            c.ctx().waitTicks(1);
            Thread.sleep(80); // real time passes between the rays, as on a server
            c.ctx().runOnClient(mc -> {
                for (int i = 0; i < 8; i++) {
                    Mod.staticCall(beam, "pointForTest", 0.0, 70.0, 0.5 * i + 20);
                }
            });
            long[] t = c.onClient(mc -> (long[]) Mod.staticCall(beam, "startTimesForTest"));
            c.note("beam start times " + java.util.Arrays.toString(t));
            c.check(t.length >= 2, "the two rays did not make two beams: " + t.length);
            c.check(t.length >= 2 && t[0] == t[t.length - 1], "the rays of one shot start fading at different times: " + java.util.Arrays.toString(t));
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(beam, "clearForTest"));
        }
    }
}
