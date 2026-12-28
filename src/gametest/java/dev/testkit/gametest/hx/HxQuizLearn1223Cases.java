package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * quiz-learn-1223: which server's answers the Quiz Solver uses comes from the server's own sidebar line, so alpha reached by any other
 * address (here localhost) still gets alpha's answers and main never does. Name: 1223-hx-quiz-server.
 */
final class HxQuizLearn1223Cases {

    private static final String QUIZ = "puzzlesolvers.QuizSolverFeature";
    private static final String Q = "Zzz which server is this?";

    private HxQuizLearn1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-quiz-server", HxQuizLearn1223Cases::server);
    }

    private static boolean correct(int i) {
        return (Boolean) Mod.field(((Object[]) Mod.field(QUIZ, "options"))[i], "correct");
    }

    /** Hypixel's dungeon sidebar with that last line, then the question. */
    private static void ask(Session c, String address) {
        c.hx().sidebar("§e§lSKYBLOCK", "§712/23/26 §8m12AB", "", " §7⏣ §cThe Catac§combs §7(F7)", "", address);
        c.ctx().waitTicks(10);
        run(c, () -> Mod.staticCall(QUIZ, "clearForNewQuestion"));
        c.hx().chat("                  Question #1");
        c.hx().chat("                  " + Q);
        c.hx().chat("    §6 ⓐ §aMain Answer");
        c.hx().chat("    §6 ⓑ §aAlpha Answer");
        c.hx().chat("    §6 ⓒ §aNeither");
    }

    private static void server(Session c) {
        try (Settings set = new Settings(c).with("puzzlesolvers.QuizSolverConfig", "Enabled", true)) {
            dungeon(c);
            run(c, () -> {
                Mod.staticCall(QUIZ, "learn", false, Q, "Main Answer");
                Mod.staticCall(QUIZ, "learn", true, Q, "Alpha Answer");
            });
            ask(c, "§ewww.hy§epixel.net");
            c.waitUntil("main's sidebar: main's answer", mc -> correct(0) && !correct(1) && !correct(2), 60);
            ask(c, "§ealpha.hy§epixel.net");
            c.waitUntil("alpha's sidebar on the same address: alpha's answer", mc -> correct(1) && !correct(0) && !correct(2), 60);
            ask(c, "§ewww.hy§epixel.net");
            c.waitUntil("back on main: main's answer", mc -> correct(0) && !correct(1) && !correct(2), 60);
            c.note("connected to localhost: the sidebar's last line alone picked main, alpha, main");
        } finally {
            run(c, () -> {
                ((java.util.Map<?, ?>) Mod.field(QUIZ, "LEARNED")).clear();
                ((java.util.Map<?, ?>) Mod.field(QUIZ, "LEARNED_ALPHA")).clear();
                Mod.staticCall(QUIZ, "clearForNewQuestion");
            });
        }
    }
}
