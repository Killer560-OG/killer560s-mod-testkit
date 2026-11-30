package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * runorder-audit-1129 (killer560 11-29: "analyze every possible way of picking which room order to do and ensure that
 * the one the mod picked was right"): Solo 300 planned an uncleared trap room (a SECRET candidate for Auto Trap, worth
 * its room) as an optional secret route, so once other routes covered the secret need it was left out of the tour and
 * done last, and its room score counted toward the secret need. His 21:52 run, after the second wither door: tour
 * Quartz Knight > Staircase > Deathmite with no Old Trap (then Old Trap from Deathmite at the end). Pure planner, the
 * trips are the planner's own, read back from that run's decide lines.
 * <ul>
 *   <li>1129-logic-trap-room-needed: the trap is in the tour at its least-travel place (QK > Staircase > Old Trap >
 *       Deathmite, 4.49 s of travel against 4.79 s with it last), and a trap worth only its room does not count toward
 *       the secret need (a needed route is not dropped for it); Skip Unnecessary Secrets keeps both.</li>
 * </ul>
 * On a jar without the trap-aware overloads it calls the old ones, so it fails there on the behavior, not on a missing
 * method.
 */
final class TrapRoom1129Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private TrapRoom1129Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static Object travel(Map<String, Double> here, Map<String, Double> pair) {
        return java.lang.reflect.Proxy.newProxyInstance(TrapRoom1129Cases.class.getClassLoader(),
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

    private static boolean newApi(String method, int params) {
        for (java.lang.reflect.Method m : Mod.cls(P).getMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == params) {
                return true;
            }
        }
        return false;
    }

    private static Object fastest(List<Object> cands, Object travel, double need, Map<String, Double> roomPart) {
        Object none = Mod.field(P + "$Shape", "NONE");
        return newApi("chooseFastest", 8)
                ? Mod.staticCall(P, "chooseFastest", false, cands, travel, need, false, 50_000_000L, none, roomPart)
                : Mod.staticCall(P, "chooseFastest", false, cands, travel, need, false, 50_000_000L, none);
    }

    @SuppressWarnings("unchecked")
    private static List<String> skip(List<Object> cands, Object travel, double need, Map<String, Double> roomPart) {
        return (List<String>) (newApi("skipPlan", 4) ? Mod.staticCall(P, "skipPlan", cands, travel, need, roomPart)
                : Mod.staticCall(P, "skipPlan", cands, travel, need));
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

    private static List<String> rooms(List<String> tour) {
        List<String> out = new ArrayList<>();
        for (String s : tour) {
            String r = s.substring(s.indexOf(' ') + 1);
            if (out.isEmpty() || !out.get(out.size() - 1).equals(r)) {
                out.add(r);
            }
        }
        return out;
    }

    static void needed(LogicCase c) throws Exception {
        double room = 3.889;   // 140 / 36, the decide line's "room 3.89"
        // 21:53:47, standing in Ritual after the second wither door; candidates and seconds from that decide's ranked list
        Map<String, Double> here = Map.of("Quartz Knight", 0.98, "Deathmite", 1.51, "Staircase", 1.62, "Old Trap", 1.94);
        Map<String, Double> pair = Map.of("Quartz Knight|Staircase", 1.31, "Quartz Knight|Old Trap", 1.33,
                "Quartz Knight|Deathmite", 1.36, "Staircase|Old Trap", 1.00, "Staircase|Deathmite", 1.30,
                "Deathmite|Old Trap", 1.20);
        Object t = travel(here, pair);
        List<Object> cands = new ArrayList<>();
        cands.add(cand("CLEAR", "Quartz Knight", room, 1.89));
        cands.add(cand("CLEAR", "Deathmite", room, 2.92));
        cands.add(cand("SECRET", "Quartz Knight", 5.746, 4.48));
        cands.add(cand("CLEAR", "Staircase", room, 3.22));
        cands.add(cand("SECRET", "Old Trap", room, 4.24));
        cands.add(cand("SECRET", "Deathmite", 5.068, 6.31));
        cands.add(cand("SECRET", "Staircase", 2.034, 3.12));
        Map<String, Double> trap = Map.of("Old Trap", room);
        List<String> tr = tour(fastest(cands, t, 10.8, trap));
        List<String> order = rooms(tr);
        c.check("the trap room is in the tour (300 needs its room)", tr.contains("SECRET Old Trap"), tr.toString());
        c.eq("least-travel order with the trap in it", "Quartz Knight > Staircase > Old Trap > Deathmite",
                String.join(" > ", order));
        c.check("the routes that cover the 10.8 secret score are still all taken",
                tr.contains("SECRET Quartz Knight") && tr.contains("SECRET Deathmite"), tr.toString());
        // The need met already (secrets past S+ worth nothing): the trap's room is still planned in.
        List<String> none = tour(fastest(cands, t, 0.0, trap));
        c.check("need met: the trap is still in the tour", none.contains("SECRET Old Trap"), none.toString());

        // A trap worth only its room covers no secret score: a cheap trap next door plus one far route for a 2.0 need.
        Map<String, Double> here2 = Map.of("X", 1.0, "Trap", 1.0, "Far", 4.0);
        Map<String, Double> pair2 = Map.of("X|Trap", 1.0, "X|Far", 3.0, "Trap|Far", 3.0);
        List<Object> c2 = new ArrayList<>();
        c2.add(cand("CLEAR", "X", room, 2.0));
        c2.add(cand("SECRET", "Trap", room, 2.5));
        c2.add(cand("SECRET", "Far", 2.034, 7.0));
        Object t2 = travel(here2, pair2);
        List<String> tr2 = tour(fastest(c2, t2, 2.0, Map.of("Trap", room)));
        c.check("the trap's room score does not stand in for the far route's secrets",
                tr2.contains("SECRET Far") && tr2.contains("SECRET Trap"), tr2.toString());
        List<String> plan = skip(c2, t2, 2.0, Map.of("Trap", room));
        c.check("Skip Unnecessary Secrets keeps the trap and the route the need takes",
                plan.contains("Trap") && plan.contains("Far"), plan.toString());
        // Without a room part (a trap already cleared, or Party) nothing changes: it is an optional route as before.
        List<String> cleared = tour(fastest(c2, t2, 2.0, Map.of()));
        c.check("a trap with no room part stays an optional route", !cleared.contains("SECRET Trap")
                || !cleared.contains("SECRET Far"), cleared.toString());
    }
}
