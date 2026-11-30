package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * quizminions-1129: his 11-29 run asked "How many unique minions are there?" with 71 / 64 / 68 offered; the bundled "61 Minions" matched
 * none, the solver said nothing for ~4 s and a click on 71 failed the Quiz. Now an option line set that matches no answer
 * reads "No known answer" ({@code QuizSolverFeature.noKnownAnswer}, which the Autopilot turns into leaving the Quiz to the
 * player), and when Oruo calls the clicked option correct the answer is learned (killer560smod-quizsolver-learned.txt) and
 * the same question highlights it the next time.
 * Names: 1129-hx-quiz-minions-learn.
 */
final class HxQuizMinions1129Cases {

    private static final String QUIZ = "puzzlesolvers.QuizSolverFeature";
    private static final String ORUO = "[STATUE] Oruo the Omniscient: ";
    private static final String Q = "How many unique minions are there?";

    private HxQuizMinions1129Cases() {
    }

    static void register(Session s) {
        s.test("1129-hx-quiz-minions-learn", HxQuizMinions1129Cases::learn);
    }

    /** On the client thread only (inside waitUntil / run). */
    private static boolean noAnswer() {
        return (Boolean) Mod.staticCall(QUIZ, "noKnownAnswer");
    }

    private static boolean correct(int i) {
        return (Boolean) Mod.field(((Object[]) Mod.field(QUIZ, "options"))[i], "correct");
    }

    private static boolean noAnswer(Session c) {
        return c.onClient(mc -> noAnswer());
    }

    private static boolean correct(Session c, int i) {
        return c.onClient(mc -> correct(i));
    }

    private static void ask(Session c, String lock) {
        c.hx().chat(ORUO + lock);
        c.ctx().waitTicks(4);
        c.hx().chat("                  " + Q);
        c.hx().chat("    §6 ⓐ §a71 Minions");
        c.hx().chat("    §6 ⓑ §a64 Minions");
        c.hx().chat("    §6 ⓒ §a68 Minions");
    }

    private static void learn(Session c) {
        try (Settings set = new Settings(c).with("puzzlesolvers.QuizSolverConfig", "Enabled", true)) {
            dungeon(c);
            run(c, () -> {
                ((Map<?, ?>) Mod.field(QUIZ, "LEARNED")).clear();
                Mod.staticCall(QUIZ, "clearForNewQuestion");
            });
            ask(c, "I am Oruo the Omniscient. I have lived many lives. I have learned all there is to know.");
            c.waitUntil("No known answer for the minions question (71 / 64 / 68 matched nothing)", mc -> noAnswer(), 60);
            c.check(!correct(c, 0) && !correct(c, 1) && !correct(c, 2), "an option was marked correct with no known answer");
            // He answers B (64) himself: his click lands next to B's pillar, then Oruo calls it correct.
            run(c, () -> {
                try {
                    Object b = ((Object[]) Mod.field(QUIZ, "options"))[1];
                    java.lang.reflect.Field f = b.getClass().getDeclaredField("blockPos");
                    f.setAccessible(true);
                    f.set(b, new net.minecraft.core.BlockPos(100, 70, 100));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                Mod.staticCall(QUIZ, "shouldBlockClick", new net.minecraft.core.BlockPos(100, 70, 101), false);
            });
            c.hx().chat(ORUO + "HxPlayer answered Question #1 correctly!");
            c.waitUntil("the answer was learned", mc -> "64 Minions".equals(((Map<?, ?>) Mod.field(QUIZ, "LEARNED")).get(Q)), 60);
            c.check(!noAnswer(c), "No known answer stayed set after the question was answered");
            // The same question again: the learned answer wins and option B lights up.
            ask(c, "2 questions left... Then you will have proven your worth to me!");
            c.waitUntil("option B (64 Minions) marked correct from the learned answer", mc -> correct(1), 60);
            c.check(!correct(c, 0) && !correct(c, 2) && !noAnswer(c), "another option lit up, or No known answer returned");
            c.note("71/64/68 -> No known answer; clicked B + Oruo's 'correctly' -> learned 64 Minions; asked again -> B correct");
        } finally {
            run(c, () -> {
                ((Map<?, ?>) Mod.field(QUIZ, "LEARNED")).clear();
                Mod.staticCall(QUIZ, "clearForNewQuestion");
                try {
                    java.nio.file.Files.deleteIfExists((java.nio.file.Path) Mod.staticCall("util.ModPaths", "config",
                            "killer560smod-quizsolver-learned.txt"));
                } catch (Exception ignored) {
                }
            });
        }
    }
}
