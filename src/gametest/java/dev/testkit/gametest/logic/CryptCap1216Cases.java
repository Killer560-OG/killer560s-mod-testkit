package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1216-logic-autopilot-cryptcap (mod ac3cover-1216, audit-ac3-1216 item K): once Party's secret need is met, the spare
 * candidates it keeps going for take a crypt trip only for crypts the bonus still pays (a route's own crypt nodes first),
 * and estimateSeconds counts a capped crypt trip once, not again as the ranked original. Pure planner: runs on legit too.
 */
final class CryptCap1216Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private CryptCap1216Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds, int crypts) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1, false, crypts);
    }

    private static Object travel(Map<String, Double> at) {
        return java.lang.reflect.Proxy.newProxyInstance(CryptCap1216Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
    }

    private static String tour(Object choice) {
        if (choice == null) {
            return "none";
        }
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(Mod.call(k, "kind") + " " + Mod.call(k, "room") + " " + Mod.call(k, "crypts"));
        }
        return String.join(",", out);
    }

    static void cryptcap(LogicCase c) throws Exception {
        Object tr = travel(Map.of("A", 5.0, "B", 4.0, "C", 9.0));
        Object none = Mod.staticField(P + "$Shape", "NONE");
        // The bonus pays 1 crypt; route A's own crypt node takes it, so crypt trip B (3 tombs) is worth nothing.
        List<Object> cands = List.of(cand("SECRET", "A", 1.0, 6.0, 1), cand("CRYPT", "B", 3.0, 5.0, 3));
        Object ch = Mod.staticCall(P, "chooseFastest", true, cands, tr, 0.0, false, 50_000_000L, none, Map.of(),
                List.of(), 1);
        String t = tour(ch);
        c.check("need met, bonus spent by the route: no crypt trip", t.contains("SECRET A") && !t.contains("CRYPT"), t);
        // The bonus pays 2: route A takes 1, the trip goes for the 1 left, capped to 1.
        Object ch2 = Mod.staticCall(P, "chooseFastest", true, cands, tr, 0.0, false, 50_000_000L, none, Map.of(),
                List.of(), 2);
        String t2 = tour(ch2);
        c.check("need met: the crypt trip is capped to what the bonus still pays", t2.contains("CRYPT B 1"), t2);
        // No crypt counting: the trip stays whole.
        Object ch3 = Mod.staticCall(P, "chooseFastest", true, cands, tr, 0.0, false, 50_000_000L, none, Map.of(),
                List.of(), Integer.MAX_VALUE);
        c.check("no crypt counting: the whole trip", tour(ch3).contains("CRYPT B 3"), tour(ch3));

        // estimateSeconds: a tour holding a capped copy of a ranked crypt trip counts it once.
        Object crypt = cand("CRYPT", "C", 3.0, 12.0, 3);
        Object capped = Mod.call(crypt, "withCrypts", 1);
        Object choice = Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class,
                List.class).newInstance(capped, "test", List.of(crypt), List.of(capped));
        double est = (double) Mod.staticCall(P, "estimateSeconds", choice, tr);
        c.near("estimate counts the capped crypt trip once", 12.0, est, 1e-6);
    }
}
