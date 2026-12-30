package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * {@code 1230-logic-ap-quizwait-mana}: a wait at the Quiz with little mana left, the rooms of his 12-30 3:06:48 AM clear (482 mana, 7 s to
 * question 3: he stood through it, "a trip fits but none ends the run sooner"). The mana for the visit comes back in the wait itself, by the
 * sword he holds meanwhile. A visit whose mana would not be back in time is not begun. Pure planner math.
 */
final class QuizWait1230Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    static final String NAME = "1230-logic-ap-quizwait-mana";
    private static final String[] ROOMS = {"Small Waterfall", "Grand Library", "Waterfall", "Water", "Pipes"};
    private static final double[][] AT = {{5, 2}, {1, 0}, {1.5, 1}, {4, 1}, {3.5, 0}};
    private static final double[] WORK = {1.0, 2.05, 3.75, 0.4, 4.0};
    private static final double[] QUIZ = {1, 4};

    private QuizWait1230Cases() {
    }

    static void run(LogicCase c) throws Exception {
        String his = wait(c, 482, 10_801, 330.0, 7);
        c.check("482 mana, 7 s: a room, by the 330 a second the sword gives", !his.startsWith("stay"), his);
        String sword = wait(c, 482, 15_011, null, 7);
        c.check("the same with the sword's maximum on the bar", !sword.startsWith("stay"), sword);
        String full = wait(c, 9_000, 10_801, 330.0, 7);
        c.check("and with mana to spare", !full.startsWith("stay"), full);
        String dry = wait(c, 0, 10_801, 330.0, 4);
        c.check("4 s and none left: no visit he would come back late from", dry.startsWith("stay") && dry.contains("no trip fits"), dry);
        String small = wait(c, 482, 2_000, null, 7);
        c.check("44 a second: the same", small.startsWith("stay") && small.contains("no trip fits"), small);
    }

    private static double trip(double[] a, double[] b) {
        return a == b ? 0 : 0.45 + 0.12 * Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /** "pick | why" of the plan's wait of {@code seconds} for the last question, "stay" for no room. */
    private static String wait(LogicCase c, double now, double max, Double resting, double seconds) throws Exception {
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(now, max, 72.0, Set.of());
        Map<String, double[]> where = new HashMap<>(Map.of("Quiz", QUIZ));
        List<Object> cands = new ArrayList<>();
        for (int i = 0; i < ROOMS.length; i++) {
            where.put(ROOMS[i], AT[i]);
            cands.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                    int.class).newInstance(Mod.enumValue(P + "$Kind", "SECRET"), ROOMS[i], 4.0, trip(QUIZ, AT[i]) + WORK[i], false, -1));
        }
        Object travel = java.lang.reflect.Proxy.newProxyInstance(QuizWait1230Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$ManaTravel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> trip(QUIZ, where.get((String) args[0]));
                    case "between" -> trip(where.get((String) args[0]), where.get((String) args[1]));
                    case "mana" -> mana;
                    case "manaResting" -> resting;
                    default -> null;
                });
        java.util.function.Predicate<String> can = r -> true;
        Object choice = Mod.staticCall(P, "inWait", cands, travel, "Quiz", new double[]{seconds}, 13.9, can);
        Object pick = Mod.call(choice, "pick");
        String said = (pick == null ? "stay" : Mod.call(pick, "room")) + " | " + Mod.call(choice, "why");
        c.note(said);
        return said;
    }
}
