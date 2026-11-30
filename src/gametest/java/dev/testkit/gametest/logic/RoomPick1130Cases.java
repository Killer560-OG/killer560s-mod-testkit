package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * ap-roompick-1130 (his 11-30 Autopilot runs: the tour priced rooms behind shut wither doors at nothing, walked away from a
 * door it had just opened, and stopped with three rooms behind a door it gave up on). Pure planner and estimate math.
 * <ul>
 *   <li>1130-logic-ap-frontier: Solo's tour weighs the work behind shut wither doors (a room past the door is in the tour,
 *       the why says so, and "all in" holds its time); a tour led by such a room hands the pick to the first room it can
 *       reach when there is no key; the room a door was opened for is fronted, its clear before its route.</li>
 *   <li>1130-logic-ap-puzzle-factor: a puzzle's learned factor wins sooner over its fixed time (prior weight 0.25), a
 *       room's secret factor keeps weight 1.</li>
 * </ul>
 * On an origin jar the frontier overload and helpers are missing, so it fails there on the behavior's absence.
 */
final class RoomPick1130Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String EST = "autosecret.AutopilotEstimates";

    private RoomPick1130Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static Object choice(Object pick, List<Object> ranked, List<Object> tour) throws Exception {
        for (java.lang.reflect.Constructor<?> k : Mod.cls(P + "$Choice").getConstructors()) {
            if (k.getParameterCount() == 4) {
                return k.newInstance(pick, "test", ranked, tour);
            }
        }
        throw new AssertionError("no 4-argument Choice constructor");
    }

    private static Object travel(Map<String, Double> here, Map<String, Double> pair) {
        return java.lang.reflect.Proxy.newProxyInstance(RoomPick1130Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> here.getOrDefault((String) args[0], 9.0);
                    case "between" -> {
                        String a = (String) args[0];
                        String b = (String) args[1];
                        Double v = pair.get(a + "|" + b);
                        yield v != null ? v : pair.getOrDefault(b + "|" + a, 9.0);
                    }
                    default -> null;
                });
    }

    private static boolean has(String cls, String method, int params) {
        for (java.lang.reflect.Method m : Mod.cls(cls).getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == params) {
                return true;
            }
        }
        return false;
    }

    private static List<String> tour(Object choice) {
        List<String> out = new ArrayList<>();
        if (choice == null) {
            return out;
        }
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(Mod.call(k, "kind") + " " + Mod.call(k, "room"));
        }
        return out;
    }

    private static String pick(Object choice) {
        if (choice == null) {
            return "null";
        }
        Object k = Mod.call(choice, "pick");
        return Mod.call(k, "kind") + " " + Mod.call(k, "room");
    }

    static void frontier(LogicCase c) throws Exception {
        if (!has(P, "chooseFastest", 9) || !has(P, "firstReachable", 3) || !has(P, "roomFirst", 4)) {
            c.check("the planner weighs the rooms behind shut wither doors (chooseFastest with later, firstReachable,"
                    + " roomFirst)", false, "missing on this jar: the tour plans only the rooms it can reach now");
            return;
        }
        double room = 3.889;
        Object none = Mod.field(P + "$Shape", "NONE");
        // Here: two mob rooms it can reach; past a shut wither door by B, a mob room L and its route.
        Object a = cand("CLEAR", "A", room, 3.0);
        Object b = cand("CLEAR", "B", room, 4.0);
        Object l = cand("CLEAR", "L", room, 6.5);
        Object ls = cand("SECRET", "L", 2.0, 9.0);
        List<Object> cands = new ArrayList<>(List.of(a, b));
        List<Object> later = new ArrayList<>(List.of(l, ls));
        Object t = travel(Map.of("A", 1.0, "B", 2.0, "L", 5.0), Map.of("A|B", 2.0, "B|L", 1.5, "A|L", 4.0));
        Object old = Mod.staticCall(P, "chooseFastest", false, cands, t, 2.0, false, 50_000_000L, none, Map.of());
        Object now = Mod.staticCall(P, "chooseFastest", false, cands, t, 2.0, false, 50_000_000L, none, Map.of(), later);
        List<String> tr = tour(now);
        c.check("the room behind the shut door is in the Solo tour", tr.contains("CLEAR L"), tr.toString());
        String why = String.valueOf(Mod.call(now, "why"));
        c.check("the plan says how much of it is behind shut wither doors", why.contains("behind shut wither doors"), why);
        double oldAll = (Double) Mod.staticCall(P, "estimateSeconds", old, t);
        double nowAll = (Double) Mod.staticCall(P, "estimateSeconds", now, t);
        c.check("all in holds the work past the door", nowAll >= oldAll + 6.0, String.format(Locale.US,
                "%.1f s without it, %.1f s with it", oldAll, nowAll));
        Object party = Mod.staticCall(P, "chooseFastest", true, cands, t, 2.0, false, 50_000_000L, none, Map.of(), later);
        c.check("Party plans only what it can reach", !tour(party).contains("CLEAR L"), tour(party).toString());

        // A tour led by a room past the door, no key: the first room it can reach is the pick.
        Object led = choice(l, cands, List.of(l, a, ls, b));
        c.check("isLater knows the room past the door", Boolean.TRUE.equals(Mod.staticCall(P, "isLater", l, later))
                && !Boolean.TRUE.equals(Mod.staticCall(P, "isLater", a, later)), "");
        Object first = Mod.staticCall(P, "firstReachable", led, later, " (no key)");
        c.eq("no key: the first room of the plan it can reach", "CLEAR A", pick(first));
        c.eq("its tour leaves the rooms past the door out", "[CLEAR A, CLEAR B]", tour(first).toString());
        Object onlyPast = choice(l, cands, List.of(l, ls));
        c.check("a tour of only rooms past the door gives no reachable pick",
                Mod.staticCall(P, "firstReachable", onlyPast, later, " (no key)") == null, "");

        // The door was opened for L: L next, its clear before its route.
        Object opened = choice(a, List.of(a, b, ls, l), List.of(a, b, ls, l));
        Object fronted = Mod.staticCall(P, "roomFirst", opened, List.of(a, b, ls, l), "L", "opened for L");
        c.eq("the room the door was opened for goes next, clear first", "CLEAR L", pick(fronted));
        c.check("the fronted tour starts with it", tour(fronted).get(0).equals("CLEAR L"), tour(fronted).toString());
        Object same = Mod.staticCall(P, "roomFirst", opened, List.of(a, b), "L", "opened for L");
        c.check("no candidate in that room: the choice stands", same == opened, pick(same));
    }

    static void puzzleFactor(LogicCase c) throws Exception {
        String puzzle = "PUZZLE:ZzRoomPick" + System.nanoTime();
        String secret = "SECRET:ZzRoomPick" + System.nanoTime();
        // One action each, estimated 10 s, took 5 s: the sample factor is 0.5.
        Mod.staticCall(EST, "learn", puzzle, 5.0, 10.0, 0.0);
        Mod.staticCall(EST, "learn", secret, 5.0, 10.0, 0.0);
        double p = (Double) Mod.staticCall(EST, "factor", puzzle);
        double s = (Double) Mod.staticCall(EST, "factor", secret);
        c.check("a puzzle's one timing moves its factor to 0.6 (prior weight 0.25)", Math.abs(p - 0.6) < 1e-6,
                String.format(Locale.US, "factor %.3f (0.75 is the old weight 1)", p));
        c.check("a room's secret factor keeps weight 1 (0.75)", Math.abs(s - 0.75) < 1e-6,
                String.format(Locale.US, "factor %.3f", s));
    }
}
