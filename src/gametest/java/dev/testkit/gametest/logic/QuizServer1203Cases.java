package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * quizserver-1203: Hypixel alpha and main answer some Quiz questions differently (total Fairy Souls is 295 on alpha, 291 on
 * main). 1203-logic-quizserver: the alpha table answers only on alpha, main keeps the bundled answer, an answer learned on
 * one server never answers on the other, and an old unprefixed learned entry that equals the alpha answer moves to alpha.
 */
final class QuizServer1203Cases {
    private static final String Q = "puzzlesolvers.QuizSolverFeature";
    private static final String FAIRY = "How many total Fairy Souls are there?";

    private QuizServer1203Cases() {
    }

    @SuppressWarnings("unchecked")
    private static List<String> answers(String line, boolean alpha) {
        return (List<String>) Mod.staticCall(Q, "answersFor", line, alpha);
    }

    static void quizServer(LogicCase c) {
        c.check("main answers total Fairy Souls 291", List.of("291 Fairy Souls").equals(answers(FAIRY, false)), String.valueOf(answers(FAIRY, false)));
        c.check("alpha answers total Fairy Souls 295", List.of("295 Fairy Souls").equals(answers(FAIRY, true)), String.valueOf(answers(FAIRY, true)));
        String hub = "How many Fairy Souls are there in Hub?";
        c.check("alpha falls back to the main table for a question it does not override",
                List.of("81 Fairy Souls").equals(answers(hub, true)) && List.of("81 Fairy Souls").equals(answers(hub, false)), "");
        String own = "Zzz quizserver logic question?";
        c.check("an unknown question is unknown on both servers", answers(own, false) == null && answers(own, true) == null, "");
        Mod.staticCall(Q, "learn", true, own, "alpha-only");
        c.check("learned on alpha answers on alpha", List.of("alpha-only").equals(answers(own, true)), String.valueOf(answers(own, true)));
        c.check("learned on alpha never answers on main", answers(own, false) == null, String.valueOf(answers(own, false)));
        Mod.staticCall(Q, "learn", false, FAIRY, "300 Fairy Souls");
        c.check("learned on main wins on main", List.of("300 Fairy Souls").equals(answers(FAIRY, false)), "");
        c.check("learned on main does not touch alpha's answer", List.of("295 Fairy Souls").equals(answers(FAIRY, true)), "");

        Map<String, String> main = new LinkedHashMap<>(Map.of(FAIRY, "295 Fairy Souls", hub, "81 Fairy Souls"));
        Map<String, String> alpha = new LinkedHashMap<>();
        Map<String, List<String>> mainTable = Map.of(FAIRY, List.of("291 Fairy Souls"), hub, List.of("81 Fairy Souls"));
        Map<String, List<String>> alphaTable = Map.of(FAIRY, List.of("295 Fairy Souls"));
        Mod.staticCall(Q, "migrateAlpha", main, alpha, mainTable, alphaTable);
        c.check("an old learned 295 moves to alpha", "295 Fairy Souls".equals(alpha.get(FAIRY)) && !main.containsKey(FAIRY), main + " / " + alpha);
        c.check("an agreeing entry stays on main", main.containsKey(hub) && alpha.size() == 1, main + " / " + alpha);
    }
}
