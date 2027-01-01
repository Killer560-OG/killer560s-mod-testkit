package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * quiz-minions69-1231: alpha's table answers the unique minions question with 69, so Auto Quiz marks it instead of guessing the
 * first option (his alpha round 74 / 73 / 69). Main's answer is unchanged, and an unknown question is handled as before.
 */
final class QuizMinions1231Cases {

    private static final String Q = "puzzlesolvers.QuizSolverFeature", MINIONS = "How many unique minions are there?";

    private QuizMinions1231Cases() {
    }

    static void alphaTable(LogicCase c) {
        Object repo = Mod.field("itembrowser.SkyblockItemRepository", "items");
        Object auto = Mod.field(Q, "autoQuiz");
        try {
            // Main would count Hypixel's item list; without it the jar's table answers.
            Mod.setField("itembrowser.SkyblockItemRepository", "items", List.of());
            Mod.setField(Q, "autoQuiz", (BooleanSupplier) () -> true);
            ((java.util.Map<?, ?>) Mod.field(Q, "LEARNED_ALPHA")).remove(MINIONS);
            c.eq("alpha answers 69", List.of("69 Minions"), Mod.staticCall(Q, "answersFor", MINIONS, true));
            c.eq("main still answers 69", List.of("69 Minions"), Mod.staticCall(Q, "answersFor", MINIONS, false));
            c.eq("alpha round 74 / 73 / 69: 69 is marked", "c", ask(MINIONS, "74 Minions", "73 Minions", "69 Minions"));
            c.check("an unknown question still gets one option for Auto Quiz",
                    ask("Zzz minions69 unknown question?", "A1", "B1", "C1").length() == 1, "");
        } finally {
            Mod.setField("itembrowser.SkyblockItemRepository", "items", repo);
            Mod.setField(Q, "autoQuiz", auto);
            Mod.staticCall(Q, "clearForNewQuestion");
        }
    }

    private static String ask(String question, String... opts) {
        Mod.staticCall(Q, "clearForNewQuestion");
        Mod.staticCall(Q, "handleLine", "                  Question #2", true);
        Mod.staticCall(Q, "handleLine", "          " + question, true);
        for (int i = 0; i < 3; i++) {
            Mod.staticCall(Q, "handleLine", "    " + "ⓐⓑⓒ".charAt(i) + " " + opts[i], true);
        }
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            if ((Boolean) Mod.field(((Object[]) Mod.field(Q, "options"))[i], "correct")) s.append("abc".charAt(i));
        }
        return s.toString();
    }
}
