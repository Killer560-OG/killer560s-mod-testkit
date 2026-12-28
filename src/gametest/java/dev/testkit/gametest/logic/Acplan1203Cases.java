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
        c.eq("plan for 5 secret score", "B", String.join(",", ApOrder1223Cases.plan(cands, tr, 5.0, Map.of())));
        // Need 4.5: two 2.5-point rooms for 1 s each beat one 5-point room for 2.1 s.
        List<Object> two = new ArrayList<>();
        for (String r : List.of("A", "B", "C")) {
            two.add(cand("CLEAR", r, 5.0, at.get(r) + 3));
        }
        two.add(cand("SECRET", "A", 2.5, 1 + 1));
        two.add(cand("SECRET", "B", 2.5, 2 + 1));
        two.add(cand("SECRET", "C", 5.0, 3 + 2.1));
        c.eq("plan for 4.5 secret score", "A,B", String.join(",", ApOrder1223Cases.plan(two, tr, 4.5, Map.of())));
        // Short of the need: every secret room.
        c.eq("rooms taken when they cannot cover the need", "3", String.valueOf(ApOrder1223Cases.plan(cands, tr, 20.0, Map.of()).size()));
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

    /**
     * 1227-logic-ap-tripprice (ac-tripprice-1227, his 12-27 7:10 PM clear): Auto Charge rests while an automation runs on Hypixel, so
     * no trip bursts. Priced as bursts all the same, every room was 0.43 s and three warps of mana away however far it was.
     */
    static void restingCharge(LogicCase c) throws Exception {
        String charge = "blink.BlinkCharge";
        Object cfg = Mod.cfg(ZP);
        boolean mw = (Boolean) Mod.call(cfg, "isMultiWarps");
        boolean auto = (Boolean) Mod.call(cfg, "isAutoCharge");
        boolean ar = (Boolean) Mod.call(cfg, "getMultiWarpsForByName", "AUTO_ROUTES");
        Object rest = Mod.field(charge, "autoRestTicks");
        boolean sim = (Boolean) Mod.staticCall("secrets.DungeonState", "isRoomSim");
        java.lang.reflect.Method trip = Mod.cls("autosecret.RunPlan").getDeclaredMethod("tripMana", double.class, double.class);
        trip.setAccessible(true);
        try {
            Mod.call(cfg, "setMultiWarps", true);
            Mod.call(cfg, "setAutoCharge", true);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", true);
            Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
            Mod.setField(charge, "autoRestTicks", 0);
            c.check("a charge that runs: far costs what near does", away(14) == away(5), away(5) + " and " + away(14) + " ticks");
            Mod.setField(charge, "autoRestTicks", 20);
            c.eq("resting: 5 warps, one after the other", "12.0", String.valueOf(away(5)));
            c.eq("resting: 14 warps", "26.4", String.format(java.util.Locale.US, "%.1f", away(14)));
            c.eq("and 14 warps of mana", "1008", String.format(java.util.Locale.US, "%.0f", (Double) trip.invoke(null, away(14) / 20, 72.0)));
        } finally {
            Mod.setField(charge, "autoRestTicks", rest);
            Mod.staticCall("secrets.DungeonState", "setRoomSim", sim);
            Mod.call(cfg, "setMultiWarps", mw);
            Mod.call(cfg, "setAutoCharge", auto);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", ar);
        }
    }

    private static double away(int warps) {
        return ((Number) Mod.staticCall("livemap.autoclear.TripPrice", "away", (double) warps, 0)).doubleValue();
    }

    static void warpPace(LogicCase c) {
        Object cfg = Mod.cfg(ZP);
        boolean mw = (Boolean) Mod.call(cfg, "isMultiWarps");
        boolean auto = (Boolean) Mod.call(cfg, "isAutoCharge");
        boolean ar = (Boolean) Mod.call(cfg, "getMultiWarpsForByName", "AUTO_ROUTES");
        try {
            Mod.call(cfg, "setAutoCharge", false);
            Mod.call(cfg, "setMultiWarps", false);
            double off = ((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 8, 2.0)).doubleValue();
            Mod.call(cfg, "setMultiWarps", true);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", true);
            double on = ((Number) Mod.staticCall("livemap.autoclear.WarpPace", "ticks", 8, 2.0)).doubleValue();
            c.eq("8 warps without Multi Warp", "16.0", String.valueOf(off));
            c.eq("8 warps with Multi Warp and no bank", "16.0", String.valueOf(on));
        } finally {
            Mod.call(cfg, "setMultiWarps", mw);
            Mod.call(cfg, "setAutoCharge", auto);
            Mod.call(cfg, "setMultiWarpsForByName", "AUTO_ROUTES", ar);
        }
    }
}
