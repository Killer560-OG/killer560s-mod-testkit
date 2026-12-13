package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * acplan-mw-1203 (killer560 2026-12-03: "skipping rooms in their entirety most of the time is just going to be faster than
 * doing partial secrets"; "if I am using the one that gives me 10 warps per tick, no matter what distance is essentially
 * no longer a factor"):
 * <ul>
 *   <li>1203-logic-acplan-cover: the secret rooms taken for a need are the cheapest WHOLE-room set that covers it. Rooms
 *   A (1 point, 0.5 s), B (5, 3 s), C (4, 3 s), need 5: cheapest-per-point first took A then B (3.5 s, B's route cut at
 *   the need), B alone covers it for 3 s. Origin plans "A,B".</li>
 *   <li>1203-logic-acplan-warppace: a trip's warps priced by Multi Warp: 8 warps cost 8 x 2 ticks with it off, one burst
 *   plus the 3-tick sneak wait (5) with No Blink (cheat jar; a legit jar has no Multi Warp, so 16 both times), and a trip
 *   never costs more with Multi Warp than without (1 warp 2, 2 warps 4).</li>
 *   <li>1203-logic-ap-bloodway (solo300-blood-best-1203): Solo 300's blood door goes at the cheapest place before 300,
 *   the earliest of equals, never at the place after the last step, and nowhere when the cheapest costs more than the
 *   allowance; Ice Fill held for the Quiz moves right after the Quiz in a tour ("Gold > Ice Fill > Dino > Quiz > Atlas"
 *   becomes "Gold > Dino > Quiz > Ice Fill > Atlas"), or last with no Quiz, and the pick follows. Origin has neither.</li>
 * </ul>
 */
public final class Acplan1203Cases {

    private static final String P = "autosecret.AutopilotPlanner";
    private static final String ZP = "zpew.ZeroPingEtherwarpConfig";

    private Acplan1203Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static Object travel(Map<String, Double> at) {
        return java.lang.reflect.Proxy.newProxyInstance(Acplan1203Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
    }

    static void cover(LogicCase c) throws Exception {
        Map<String, Double> at = Map.of("A", 1.0, "B", 2.0, "C", 3.0);
        Object tr = travel(at);
        List<Object> cands = new ArrayList<>();
        for (String r : List.of("A", "B", "C")) {
            cands.add(cand("CLEAR", r, 5.0, at.get(r) + 3));
        }
        cands.add(cand("SECRET", "A", 1.0, 1 + 0.5));
        cands.add(cand("SECRET", "B", 5.0, 2 + 3));
        cands.add(cand("SECRET", "C", 4.0, 3 + 3));
        List<String> plan = new ArrayList<>();
        for (Object o : (List<?>) Mod.staticCall(P, "skipPlan", cands, tr, 5.0)) {
            plan.add(String.valueOf(o));
        }
        c.eq("plan for 5 secret score", "B", String.join(",", plan));
        // Need 4.5: two 2.5-point rooms for 1 s each beat one 5-point room for 2.1 s.
        List<Object> two = new ArrayList<>();
        for (String r : List.of("A", "B", "C")) {
            two.add(cand("CLEAR", r, 5.0, at.get(r) + 3));
        }
        two.add(cand("SECRET", "A", 2.5, 1 + 1));
        two.add(cand("SECRET", "B", 2.5, 2 + 1));
        two.add(cand("SECRET", "C", 5.0, 3 + 2.1));
        List<String> plan2 = new ArrayList<>();
        for (Object o : (List<?>) Mod.staticCall(P, "skipPlan", two, tr, 4.5)) {
            plan2.add(String.valueOf(o));
        }
        plan2.sort(String::compareTo);
        c.eq("plan for 4.5 secret score", "A,B", String.join(",", plan2));
        // Short of the need: every secret room.
        List<String> plan3 = new ArrayList<>();
        for (Object o : (List<?>) Mod.staticCall(P, "skipPlan", cands, tr, 20.0)) {
            plan3.add(String.valueOf(o));
        }
        c.eq("rooms taken when they cannot cover the need", "3", String.valueOf(plan3.size()));
    }

    static void bloodWay(LogicCase c) throws Exception {
        c.eq("cheapest place, earliest of equals", "1", String.valueOf(Mod.staticCall(P, "bloodOnTheWay",
                new double[]{1.4, 0.8, 0.8, 0.0}, 3, 1.0)));
        c.eq("none within the allowance (the place after the last step does not count)", "-1",
                String.valueOf(Mod.staticCall(P, "bloodOnTheWay", new double[]{1.4, 1.2, Double.NaN, 0.5}, 3, 1.0)));
        c.eq("now when now is cheapest", "0", String.valueOf(Mod.staticCall(P, "bloodOnTheWay",
                new double[]{0.7, 0.8, 0.9}, 2, 1.0)));
    }

    /** 1203-logic-ap-icefill-after (acplan-mw-1203): Ice Fill held for the Quiz goes after the Quiz in the tour. */
    static void iceFillAfter(LogicCase c) throws Exception {
        c.eq("Ice Fill after the Quiz", "Gold > Dino > Quiz > Ice Fill > Atlas",
                tourAfter(List.of("Gold", "Ice Fill", "Dino", "Quiz", "Atlas")));
        c.eq("Ice Fill last without a Quiz, the pick follows", "Gold > Ice Fill", tourAfter(List.of("Ice Fill", "Gold")));
    }

    private static String tourAfter(List<String> rooms) throws Exception {
        List<Object> tour = new ArrayList<>();
        for (String r : rooms) {
            tour.add(cand(r.equals("Quiz") || r.equals("Ice Fill") ? "PUZZLE" : "SECRET", r, 1.0, 1.0));
        }
        Object choice = Mod.cls(P + "$Choice").getConstructor(Mod.cls(P + "$Candidate"), String.class, List.class, List.class)
                .newInstance(tour.get(0), "test", tour, tour);
        Object out = Mod.staticCall(P, "after", choice, "Ice Fill", "Quiz");
        List<String> names = new ArrayList<>();
        for (Object k : (List<?>) out.getClass().getMethod("tour").invoke(out)) {
            names.add((String) k.getClass().getMethod("room").invoke(k));
        }
        String pick = (String) Mod.cls(P + "$Candidate").getMethod("room").invoke(out.getClass().getMethod("pick").invoke(out));
        return pick.equals(names.get(0)) ? String.join(" > ", names) : "pick " + pick + " is not the tour's first";
    }

    static void warpPace(LogicCase c) {
        Object cfg = Mod.cfg(ZP);
        boolean mw = (Boolean) Mod.call(cfg, "isMultiWarps");
        boolean nb = (Boolean) Mod.call(cfg, "isNoBlink");
        boolean ar = (Boolean) Mod.call(cfg, "getMultiWarpsForByName", "AUTO_ROUTES");
        boolean cheat = Mod.isCheat();
        try {
            Mod.call(cfg, "setMultiWarps", false);
            double off = ((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 8, 2.0)).doubleValue();
            Mod.call(cfg, "setMultiWarps", true);
            Mod.call(cfg, "setNoBlink", true);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", true);
            double on = ((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 8, 2.0)).doubleValue();
            c.eq("8 warps without Multi Warp", "16.0", String.valueOf(off));
            c.eq("8 warps with Multi Warp No Blink", cheat ? "5.0" : "16.0", String.valueOf(on));
            c.eq("1 warp with Multi Warp No Blink", "2.0",
                    String.valueOf(((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 1, 2.0)).doubleValue()));
            c.eq("2 warps with Multi Warp No Blink", "4.0",
                    String.valueOf(((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 2, 2.0)).doubleValue()));
        } finally {
            Mod.call(cfg, "setMultiWarps", mw);
            Mod.call(cfg, "setNoBlink", nb);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", ar);
        }
    }
}
