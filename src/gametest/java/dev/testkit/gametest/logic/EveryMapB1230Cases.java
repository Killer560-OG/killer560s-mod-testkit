package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * {@code 1230-logic-ap-instaorder}: what insta clears save is part of the search for the order, so on 60 random maps of six rooms the
 * order planned is as good as the best of all 720. {@code 1230-logic-ap-herecharges}: the room he stands in goes first unless its breaker
 * nodes would have him wait for charges another room's work fills. Pure planner math.
 */
final class EveryMapB1230Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private EveryMapB1230Cases() {
    }

    private record Floor(double[] x, double[] y, double[] work, double[] saves, Map<String, List<String>> near) {
        double trip(int a, int b) {
            return Math.hypot(x[a] - x[b], y[a] - y[b]);
        }

        /** Seconds the rooms take in this order from the place after the last one: a room saves its credit while he was in none beside it. */
        double end(int[] order) {
            double t = 0;
            int at = work.length;
            Set<String> been = new java.util.HashSet<>();
            for (int i : order) {
                t += trip(at, i) + work[i] - (near.get("R" + i).stream().noneMatch(been::contains) ? saves[i] : 0);
                been.add("R" + i);
                at = i;
            }
            return t;
        }
    }

    static void instaOrder(LogicCase c) throws Exception {
        List<int[]> all = new ArrayList<>();
        orders(new int[6], 0, 0, all);
        Random random = new Random(1230);
        double over = 0;
        double worst = 0;
        for (int k = 0; k < 60; k++) {
            Floor f = floor(random);
            double best = all.stream().mapToDouble(f::end).min().orElseThrow();
            List<Object> cands = new ArrayList<>();
            Map<String, Double> saves = new HashMap<>();
            for (int i = 0; i < 6; i++) {
                cands.add(cand("CLEAR", "R" + i, 14, f.trip(6, i) + f.work()[i]));
                saves.put("R" + i, f.saves()[i]);
            }
            Object choice = Mod.staticCall(P, "chooseOrdered", false, cands, travel(f, null), false, 50_000_000L, shape(f.near(), saves));
            int[] order = rooms(choice).stream().mapToInt(EveryMapB1230Cases::index).toArray();
            double more = f.end(order) - best;
            over += more / 60;
            worst = Math.max(worst, more);
        }
        String said = String.format(Locale.US, "%.3f s over the best order on average, %.2f s at worst", over, worst);
        c.check("the order planned with insta clears is the best one within 0.1 s on average", over < 0.1, said);
        c.check("and never 1 s off it", worst < 1, said);
    }

    static void hereCharges(LogicCase c) throws Exception {
        c.eq("no charges: the clear next door goes before the route he stands at", "Far", first(0));
        c.eq("charges enough: the room he stands in", "Here", first(20));
    }

    /** Which room goes first with {@code now} charges: he stands in Here, whose route breaks 18 blocks at its start; Far's clear takes 6 s. */
    private static String first(double now) throws Exception {
        Floor f = new Floor(new double[]{0, 0.5, 0}, new double[3], new double[]{1.5, 6}, new double[2], Map.of());
        Object dig = Mod.cls("autoroutes.RouteTimes$Dig").getDeclaredConstructors()[0].newInstance(0.0, 18);
        var make = Mod.cls(P + "$Charges").getDeclaredConstructors()[0];
        make.setAccessible(true);
        List<Object> cands = List.of(cand("SECRET", "R0", 3, 1.5), cand("CLEAR", "R1", 14, 6.5));
        Object travel = travel(f, make.newInstance(now, 20.0, 2.0, Map.of("R0", List.of(dig))));
        Object shape = shape(Map.of(), Map.of());
        Object plan = Mod.staticCall(P, "chooseFastest", false, cands, travel, 3.0, false, 50_000_000L, shape);
        boolean priced = Arrays.stream(Mod.cls(P).getDeclaredMethods()).anyMatch(m -> m.getName().equals("hereFirst"));
        Object choice = priced ? Mod.staticCall(P, "hereFirst", plan, cands, "R0", travel, shape, "the room he is in")
                : Mod.staticCall(P, "roomFirst", plan, cands, "R0", "the room he is in");
        return "R0".equals(Mod.call(Mod.call(choice, "pick"), "room")) ? "Here" : "Far";
    }

    /** Six rooms and the place he is at on a 3 by 3 map, each beside those a cell away. */
    private static Floor floor(Random random) {
        List<Integer> cells = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5, 6, 7, 8));
        java.util.Collections.shuffle(cells, random);
        double[] x = new double[7];
        double[] y = new double[7];
        double[] work = new double[6];
        double[] saves = new double[6];
        for (int i = 0; i < 7; i++) {
            x[i] = cells.get(i) % 3;
            y[i] = cells.get(i) / 3;
        }
        Map<String, List<String>> near = new HashMap<>();
        for (int i = 0; i < 6; i++) {
            work[i] = 3 + random.nextDouble() * 3;
            saves[i] = random.nextInt(3) == 0 ? 0 : 0.5 + random.nextDouble() * 2;
            List<String> beside = new ArrayList<>();
            for (int j = 0; j < 6; j++) {
                if (Math.abs(x[i] - x[j]) + Math.abs(y[i] - y[j]) == 1) {
                    beside.add("R" + j);
                }
            }
            near.put("R" + i, beside);
        }
        return new Floor(x, y, work, saves, near);
    }

    private static Object travel(Floor f, Object charges) throws Exception {
        int here = f.work().length;
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(20_000.0, 20_000.0, 72.0, Set.of());
        return Proxy.newProxyInstance(EveryMapB1230Cases.class.getClassLoader(), new Class<?>[]{Mod.cls(P + "$ManaTravel")},
                (proxy, call, args) -> switch (call.getName()) {
                    case "fromHere" -> f.trip(here, index(args[0]));
                    case "between" -> f.trip(index(args[0]), index(args[1]));
                    case "mana" -> mana;
                    case "charges" -> charges;
                    default -> null;
                });
    }

    private static int index(Object room) {
        return Integer.parseInt(room.toString().substring(1));
    }

    private static List<Object> rooms(Object choice) {
        List<Object> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(Mod.call(k, "room"));
        }
        return out;
    }

    private static Object shape(Map<String, List<String>> near, Map<String, Double> saves) throws Exception {
        return Mod.cls(P + "$Shape").getConstructors()[0].newInstance(near, saves, null);
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static void orders(int[] order, int k, int used, List<int[]> all) {
        if (k == order.length) {
            all.add(order.clone());
            return;
        }
        for (int i = 0; i < order.length; i++) {
            if ((used & 1 << i) == 0) {
                order[k] = i;
                orders(order, k + 1, used | 1 << i, all);
            }
        }
    }
}
