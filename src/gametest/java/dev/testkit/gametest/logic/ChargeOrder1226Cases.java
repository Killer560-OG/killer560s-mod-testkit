package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * breaker-charge-stock-1225 (killer560: Solo 300 stood 64 ticks at routes that needed more Dungeon Breaker charges than he had).
 * <ul>
 *   <li>1226-logic-ap-charges: two routes that break 18 blocks each lie next to each other. With no charges back in time, the room that
 *       needs none goes between them; with charges to spare, a quick refill, a wait of under a second or no breaker, the order is the one
 *       without charges.</li>
 * </ul>
 */
final class ChargeOrder1226Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final Map<String, double[]> AT = Map.of("Near", new double[]{0.4, 0}, "Next", new double[]{0.8, 0}, "Far", new double[]{1.4, 0});

    private ChargeOrder1226Cases() {
    }

    private static double apart(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /** The order with {@code now} charges that come back at {@code perSecond}, both breaker routes breaking {@code blocks} at their start. */
    private static String order(Double now, double perSecond, int blocks) throws Exception {
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(9_000.0, 9_000.0, 72.0, java.util.Set.of());
        Object charges = null;
        if (now != null) {
            var dig = Mod.cls("autoroutes.RouteTimes$Dig").getDeclaredConstructors()[0];
            Object first = dig.newInstance(0.0, blocks);
            var make = Mod.cls(P + "$Charges").getDeclaredConstructors()[0];
            make.setAccessible(true);
            charges = make.newInstance(now, 20.0, perSecond, Map.of("Near", List.of(first), "Next", List.of(first)));
        }
        Object stock = charges;
        double[] here = {0, 0};
        Object travel = java.lang.reflect.Proxy.newProxyInstance(ChargeOrder1226Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$ManaTravel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> apart(here, AT.get((String) args[0]));
                    case "between" -> apart(AT.get((String) args[0]), AT.get((String) args[1]));
                    case "mana" -> mana;
                    case "charges" -> stock;
                    default -> null;
                });
        List<Object> cands = new ArrayList<>();
        for (Map.Entry<String, Double> r : List.of(Map.entry("Near", 1.5), Map.entry("Next", 1.5), Map.entry("Far", 6.0))) {
            cands.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class)
                    .newInstance(Mod.enumValue(P + "$Kind", "SECRET"), r.getKey(), 3.0, apart(here, AT.get(r.getKey())) + r.getValue(), false, -1));
        }
        Object shape = Mod.cls(P + "$Shape").getConstructors()[0].newInstance(Map.of(), Map.of(), null);
        Object choice = Mod.staticCall(P, "chooseOrdered", false, cands, travel, false, 50_000_000L, shape);
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(String.valueOf(Mod.call(k, "room")));
        }
        return String.join(" ", out);
    }

    static void charges(LogicCase c) throws Exception {
        String plain = order(null, 0, 18);
        c.eq("no breaker in the hotbar: the nearest first", "Near Next Far", plain);
        c.eq("20 charges, 2 back a second: the room without a dig goes between the two", "Near Far Next", order(20.0, 2, 18));
        c.eq("no charges: it goes first", "Far", order(0.0, 2, 18).split(" ")[0]);
        c.eq("routes of 5 blocks: as without charges", plain, order(20.0, 2, 5));
        c.eq("a refill quick enough: as without charges", plain, order(20.0, 40, 18));
        c.eq("a wait of under a second is no reason to go another way", plain, order(20.0, 2, 12));
    }
}
