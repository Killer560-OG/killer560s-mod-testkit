package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * quiz-guess-1224: with Auto Quiz on, a question with no known answer gets one option marked for it to press; what Oruo calls wrong is
 * never guessed again (also after a restart), what he calls right is the answer from then on, the last option left is taken, and alpha
 * and main stay apart. 1225-logic-quiz-guess-late: turned on after such a question was asked, Auto Quiz guesses it too.
 */
final class QuizGuess1224Cases {

    private static final String Q = "puzzlesolvers.QuizSolverFeature", AP = "autopuzzles.AutoPuzzlesConfig", FACTS = "puzzlesolvers.QuizFacts",
            QUESTION = "Zzz which one does nobody know?";

    private QuizGuess1224Cases() {
    }

    static void press(LogicCase c) throws Exception {
        try (Auto auto = new Auto()) {
            String got = ask(false, "A1", "B1", "C1");
            c.check("an unknown question gets one option marked for Auto Quiz", got != null, "no option marked");
        }
    }

    static void wrong(LogicCase c) throws Exception {
        Path file = (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-quizsolver-learned.txt");
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        byte[] before = Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        try (Auto auto = new Auto()) {
            for (boolean alpha : new boolean[] {false, true}) {
                String server = alpha ? "alpha" : "main";
                fresh();
                String first = ask(alpha, "A1", "B1", "C1");
                c.check(server + ": guessed", first != null, "no option marked");
                if (first == null) return;
                answer(alpha, first, false);
                Mod.staticCall("shared.SharedWriter", "drain", 3000L);
                String saved = Files.readString(file);
                // A restart, and (alpha) a week later: what the rounds showed has run out, the wrong call has not.
                fresh();
                Files.writeString(file, saved);
                Mod.staticCall(Q, "loadLearned");
                if (alpha && Mod.has(FACTS)) Mod.setField(Mod.field(FACTS, "ALPHA"), "since", "1");
                String next = ask(alpha, "C1", "A1", "B1");
                c.check(server + ": after a restart another option is guessed", next != null && !next.equals(first), first + " then " + next);
            }
        } finally {
            fresh();
            Mod.staticCall("shared.SharedWriter", "drain", 3000L);
            if (before != null) Files.write(file, before);
            else Files.deleteIfExists(file);
        }
    }

    static void right(LogicCase c) throws Exception {
        try (Auto auto = new Auto(); AutoCloseable block = Mod.with("puzzlesolvers.QuizSolverConfig", "BlockWrongAnswers", true);
             AutoCloseable on = Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true)) {
            String first = ask(false, "A1", "B1", "C1");
            c.check("guessed", first != null, "no option marked");
            if (first == null) return;
            c.check("a guess blocks no click of his", !click(first.equals("A1") ? 1 : 0), "blocked");
            // Two different options pressed in one round teach nothing, so the answered round starts afresh.
            ask(false, "A1", "B1", "C1");
            answer(false, first, true);
            c.eq("called right: the answer from then on", first, ask(false, "C1", "B1", "A1"));
            int other = first.equals("C1") ? 1 : 0;
            c.check("and sure: a click on another option is blocked", click(other), "let through");
        }
    }

    static void last(LogicCase c) throws Exception {
        try (Auto auto = new Auto()) {
            java.util.Set<String> tried = new java.util.LinkedHashSet<>();
            for (int i = 0; i < 2; i++) {
                String got = ask(false, "A1", "B1", "C1");
                c.check("guess " + (i + 1), got != null && tried.add(got), got + " after " + tried);
                if (got == null) return;
                answer(false, got, false);
            }
            String left = ask(false, "B1", "C1", "A1");
            c.check("the one option not called wrong is taken", left != null && !tried.contains(left), left + " after " + tried);
        }
    }

    static void servers(LogicCase c) throws Exception {
        try (Auto auto = new Auto()) {
            String onAlpha = ask(true, "A1", "B1", "C1");
            c.check("guessed on alpha", onAlpha != null, "no option marked");
            if (onAlpha == null) return;
            answer(true, onAlpha, false);
            c.eq("main knows nothing of alpha's wrong call: same first guess", onAlpha, ask(false, "A1", "B1", "C1"));
            answer(false, onAlpha, true);
            String again = ask(true, "A1", "B1", "C1");
            c.check("main's right answer is not alpha's", again != null && !again.equals(onAlpha), onAlpha + " then " + again);
        }
    }

    static void late(LogicCase c) throws Exception {
        try (Auto auto = new Auto()) {
            try (AutoCloseable off = Mod.with(AP, "AutoQuizEnabled", false)) {
                String got = ask(false, "A1", "B1", "C1");
                c.check("Auto Quiz off: nothing is guessed", got == null && (Boolean) Mod.staticCall(Q, "noKnownAnswer"), String.valueOf(got));
            }
            Mod.staticCall(Q, "guessNow");
            c.check("turned on afterward: one option is marked for it", marked() != null, "no option marked");
        }
    }

    /** Auto Quiz on, nothing learned; put back on close. */
    private static final class Auto implements AutoCloseable {
        private final AutoCloseable master = Mod.with(AP, "AutoPuzzlesMasterEnabled", true);
        private final AutoCloseable quiz = Mod.with(AP, "AutoQuizEnabled", true);

        Auto() {
            fresh();
        }

        @Override
        public void close() throws Exception {
            fresh();
            quiz.close();
            master.close();
        }
    }

    private static void fresh() {
        ((Map<?, ?>) Mod.field(Q, "LEARNED")).clear();
        ((Map<?, ?>) Mod.field(Q, "LEARNED_ALPHA")).clear();
        if (Mod.has(FACTS)) {
            for (String server : new String[] {"MAIN", "ALPHA"}) {
                Object facts = Mod.field(FACTS, server);
                for (String map : new String[] {"left", "wrong", "missed"}) ((Map<?, ?>) Mod.field(facts, map)).clear();
                Mod.setField(facts, "since", "");
            }
        }
        Mod.staticCall(Q, "clearForNewQuestion");
    }

    private static String[] offered;

    /** One round of chat; the one marked option's text, or null. */
    private static String ask(boolean alpha, String... opts) {
        offered = opts;
        Mod.staticCall(Q, "clearForNewQuestion");
        Mod.staticCall(Q, "handleLine", "                  Question #2", alpha);
        Mod.staticCall(Q, "handleLine", "          " + QUESTION, alpha);
        for (int i = 0; i < 3; i++) {
            Mod.staticCall(Q, "handleLine", "    " + "ⓐⓑⓒ".charAt(i) + " " + opts[i], alpha);
        }
        return marked();
    }

    private static String marked() {
        String got = null;
        for (int i = 0; i < 3; i++) {
            if ((Boolean) Mod.field(((Object[]) Mod.field(Q, "options"))[i], "correct")) got = got == null ? offered[i] : "two marked";
        }
        return got;
    }

    /** A right click on a button of option i's pillar; true when Block Wrong Answers dropped it. */
    private static boolean click(int i) {
        for (int k = 0; k < 3; k++) {
            Mod.setField(((Object[]) Mod.field(Q, "options"))[k], "blockPos", new BlockPos(100 + 5 * k, 70, 100));
        }
        return (Boolean) Mod.staticCall(Q, "shouldBlockClick", new BlockPos(100 + 5 * i, 70, 101), false);
    }

    /** The press on the option with this text and Oruo's verdict on it. */
    private static void answer(boolean alpha, String text, boolean right) {
        click(java.util.Arrays.asList(offered).indexOf(text));
        Mod.staticCall(Q, "handleLine", "[STATUE] Oruo the Omniscient: " + Minecraft.getInstance().getUser().getName()
                + (right ? " answered Question #2 correctly!" : " chose the wrong answer! I shall never forget this moment of misrememberance."), alpha);
    }
}
