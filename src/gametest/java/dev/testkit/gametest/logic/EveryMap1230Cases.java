package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1230-logic-everymap-wait}: a wait at a puzzle's board weighs the plan under way too: four rooms-and-Quiz layouts whose plan under way
 * ends 0.7 to 0.8 s before the one a fresh search finds. {@code 1230-logic-everymap-ways}: which rooms' secrets are taken goes by the end of
 * the whole run, and the plan under way stays unless another ends sooner. Pure planner math.
 */
final class EveryMap1230Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String W = "autosecret.WorkChoice";
    private static final Pattern ALL_IN = Pattern.compile("all in ([\\d.]+) s");

    /** The rooms' x and y with the Quiz's last, their work, the plan under way and the seconds it takes to the end. */
    private record Map12(double[] x, double[] y, double[] work, String plan, double end) {
    }

    private static final List<Map12> MAPS = List.of(
            new Map12(new double[]{1, 2, 1, 1, 1, 1, 1, 1, 5, 1, 2, 4, 5}, new double[]{0, 2, 0, 3, 2, 0, 0, 4, 1, 0, 1, 0, 0},
                    new double[]{4.4, 2.0, 3.4, 4.8, 5.7, 3.1, 1.6, 1.2, 5.1, 1.9, 2.3, 5.2}, "R10,R6,R9,R5,R2,R0,Quiz,R8,R11,Quiz,R1,R7,R3,R4,Quiz", 51.7),
            new Map12(new double[]{2, 2, 2, 3, 3, 1, 0, 0, 0, 2, 1, 0, 0}, new double[]{4, 5, 1, 3, 1, 3, 1, 5, 1, 3, 3, 1, 1},
                    new double[]{3.7, 4.1, 3.1, 3.6, 3.4, 4.3, 5.4, 5.3, 1.1, 2.7, 3.8, 1.5}, "R8,R2,R4,R3,R9,R0,R1,R7,Quiz,R11,R6,Quiz,R10,R5,Quiz", 52.3),
            new Map12(new double[]{4, 2, 2, 1, 4, 4, 5, 1, 2, 5, 5, 4, 2}, new double[]{5, 0, 0, 4, 1, 1, 1, 4, 3, 1, 1, 1, 5},
                    new double[]{4.7, 2.1, 3.2, 1.7, 2.6, 4.8, 4.5, 5.4, 1.3, 1.9, 3.9, 3.2}, "R1,R2,R4,R11,R5,R9,R10,R6,Quiz,R8,R0,Quiz,R3,R7,Quiz", 50.1),
            new Map12(new double[]{2, 1, 0, 2, 4, 1, 0, 0, 3, 0, 2, 3, 3}, new double[]{3, 4, 1, 5, 1, 0, 5, 0, 5, 3, 3, 2, 2},
                    new double[]{2.8, 1.6, 4.9, 3.3, 5.8, 1.1, 2.9, 4.1, 4.8, 2.6, 1.6, 1.4}, "R5,R7,R2,R9,R1,R6,R3,R8,Quiz,R11,R10,R0,Quiz,R4,Quiz", 47.6));

    private EveryMap1230Cases() {
    }

    static void inWait(LogicCase c) throws Exception {
        int fresh = 0;
        for (Map12 m : MAPS) {
            double kept = end(c, m, List.of(m.plan().split(",")));
            c.check("the plan under way is kept: at most " + m.end() + " s", kept > 0 && kept <= m.end() + 0.11, "all in " + kept + " s");
            fresh += end(c, m, List.of()) > m.end() + 0.3 ? 1 : 0;
        }
        c.check("a fresh search alone still ends later on one of these maps, so the plan under way is what holds it", fresh >= 1, fresh + " of " + MAPS.size());
    }

    /** Seconds to the end of what a wait of 11 s for the Quiz's next question plans, with {@code underWay} as the plan so far. */
    private static double end(LogicCase c, Map12 m, List<String> underWay) throws Exception {
        int quiz = m.work().length;
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(20_000.0, 20_000.0, 72.0, Set.of());
        Object travel = java.lang.reflect.Proxy.newProxyInstance(EveryMap1230Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$ManaTravel")}, (proxy, call, args) -> switch (call.getName()) {
                    case "fromHere" -> trip(m, quiz, index(args[0], quiz));
                    case "between" -> trip(m, index(args[0], quiz), index(args[1], quiz));
                    case "mana" -> mana;
                    case "manaResting" -> 400.0;
                    case "kept", "underWay" -> underWay;
                    default -> null;
                });
        List<Object> rooms = new ArrayList<>();
        for (int i = 0; i < quiz; i++) {
            rooms.add(cand("CLEAR", "R" + i, 14, trip(m, quiz, i) + m.work()[i]));
        }
        java.util.function.Predicate<String> can = r -> true;
        Object choice = Mod.staticCall(P, "inWait", rooms, travel, "Quiz", new double[]{11, 7, 7}, 13.9, can);
        String why = String.valueOf(Mod.call(choice, "why"));
        c.note((underWay.isEmpty() ? "fresh: " : "under way: ") + why);
        Matcher in = ALL_IN.matcher(why);
        return in.find() ? Double.parseDouble(in.group(1)) : -1;
    }

    private static int index(Object room, int quiz) {
        return "Quiz".equals(room) ? quiz : Integer.parseInt(room.toString().substring(1));
    }

    private static double trip(Map12 m, int a, int b) {
        return a == b ? 0 : 0.45 + 0.12 * Math.hypot(m.x()[a] - m.x()[b], m.y()[a] - m.y()[b]);
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static Object plan(Set<String> take, String last) throws Exception {
        java.lang.reflect.Constructor<?> made = Mod.cls(P + "$WorkPlan").getDeclaredConstructors()[0];
        made.setAccessible(true);
        return made.newInstance(take, null, last, "test");
    }

    static void ways(LogicCase c) throws Exception {
        if (!Mod.has(W)) {
            c.check("the ways to 300 are weighed (WorkChoice)", false, "missing on this jar");
            return;
        }
        List<Object> all = List.of(cand("SECRET", "Gold", 4, 3), cand("SECRET", "Mines", 4, 3), cand("CLEAR", "Duncan", 14, 2));
        Object now = plan(Set.of("Mines"), "Mines");
        List<?> ways = (List<?>) Mod.staticCall(W, "ways", now, plan(Set.of("Gold", "Done"), "Done"), all, Set.of());
        c.eq("the plan under way first, without the room he has done, then the new one with and without its last room", "[Gold]/null [Mines]/Mines [Mines]/null",
                ways.stream().map(w -> Mod.call(w, "take") + "/" + Mod.call(w, "last")).collect(java.util.stream.Collectors.joining(" ")));
        c.eq("no plan yet: the new one's two ways", "2", String.valueOf(((List<?>) Mod.staticCall(W, "ways", now, null, all, Set.of())).size()));
        c.eq("a tie keeps the plan under way", "Gold", picked(ways, now, Map.of("Gold", 30.0, "Mines", 30.0)));
        c.eq("0.04 s is no reason to change it", "Gold", picked(ways, now, Map.of("Gold", 30.04, "Mines", 30.0)));
        c.eq("a run that ends sooner is taken", "Mines", picked(ways, now, Map.of("Gold", 30.5, "Mines", 30.0)));
        c.eq("a set short of 300 is not", "Mines", picked(ways, now, Map.of("Gold", Double.MAX_VALUE, "Mines", 90.0)));
    }

    private static String picked(List<?> ways, Object now, Map<String, Double> ends) {
        java.util.function.ToDoubleFunction<Object> end = w -> ends.get(((Set<?>) Mod.call(w, "take")).iterator().next().toString());
        return ((Set<?>) Mod.call(Mod.staticCall(W, "soonest", ways, now, end), "take")).iterator().next().toString();
    }
}
