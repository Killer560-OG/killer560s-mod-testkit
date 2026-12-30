package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * {@code 1230-logic-everymap-playout}: the run as it was decided before, played to its end, is one more option at each decision: on made up
 * floors with a Quiz a run that weighs it against other plans never ends later than it, and ends sooner on some. Pure planner math.
 */
final class Playout1230Cases {
    static final String NAME = "1230-logic-everymap-playout";
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String O = "autosecret.Playout";
    private static final int FLOORS = 24;
    private static final int ROOMS = 9;
    /** Decisions played on while one room is under way. */
    private static final int PLAYS = 12;

    private Playout1230Cases() {
    }

    static void run(LogicCase c) throws Exception {
        if (!Mod.has(O)) {
            c.check("the run is played on between the decisions (Playout)", false, "missing on this jar");
            return;
        }
        int later = 0;
        int sooner = 0;
        int first = 0;
        double saved = 0;
        StringBuilder bad = new StringBuilder();
        for (int seed = 0; seed < FLOORS; seed++) {
            Object start = floor(seed);
            Object before = made(O, start);
            Object opening = null;
            while ((Boolean) Mod.call(before, "play")) {
                opening = opening == null ? ((List<?>) Mod.field(before, "played")).get(0) : opening;
            }
            double was = end(before);
            List<Object> went = new ArrayList<>();
            double now = follow(start, seed, went);
            first += went.get(0).equals(opening) ? 1 : 0;
            later += now > was + 1e-6 ? 1 : 0;
            sooner += now < was - 0.05 ? 1 : 0;
            saved += was - now;
            if (now > was + 1e-6) {
                bad.append(" floor ").append(seed).append(": ").append(now).append(" s, before ").append(was).append(" s");
            }
        }
        c.eq("with no tick to play it on the first step is the one taken before", String.valueOf(FLOORS), String.valueOf(first));
        c.check("no floor ends later than before", later == 0, later + " of " + FLOORS + bad);
        c.check("some floors end sooner, so the options were weighed", sooner >= 3, sooner + " of " + FLOORS + ", " + saved / FLOORS + " s each");
    }

    /** Seconds the run takes with the run played on weighed against a few other orders at each decision; {@code went}: its steps. */
    private static double follow(Object start, int seed, List<Object> went) throws Exception {
        Random random = new Random(seed * 31L + 7);
        Object ahead = made(O + "$Ahead");
        Object now = made(O, start);
        for (int i = 0; i < 80 && end(now) == Double.MAX_VALUE; i++) {
            Mod.call(ahead, "ready", now, 0L, 0L);
            List<?> steps = (List<?>) Mod.call(ahead, "choose", now, i == 0 ? null : order(now, random));
            Object step = steps.get(0);
            went.add(step);
            now = Mod.call(now, "after", step);
            for (int k = 0; k < PLAYS; k++) {
                Mod.call(ahead, "play");
            }
        }
        return end(now);
    }

    /** The best of a few orders of what is left. */
    private static List<?> order(Object now, Random random) throws Exception {
        List<?> best = null;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < 4; i++) {
            List<Object> steps = new ArrayList<>();
            for (int k = 0; k < ROOMS; k++) {
                steps.add(step("R" + k, "CLEAR"));
                steps.add(step("R" + k, "SECRET"));
            }
            Collections.shuffle(steps, random);
            List<?> fit = (List<?>) Mod.call(now, "fit", steps);
            double end = fit == null ? Double.MAX_VALUE : (Double) Mod.call(now, "end", fit);
            if (end < least) {
                best = fit;
                least = end;
            }
        }
        return best;
    }

    private static double end(Object run) {
        return (Double) Mod.call(run, "end", List.of());
    }

    /** Nine rooms to clear, most with secrets, and the Quiz; six tenths of the secrets are needed. */
    private static Object floor(int seed) throws Exception {
        Random random = new Random(seed);
        double[] x = new double[ROOMS + 2];
        double[] y = new double[ROOMS + 2];
        for (int i = 0; i < x.length; i++) {
            x[i] = random.nextInt(6);
            y[i] = random.nextInt(6);
        }
        Object mana = made(P + "$Mana", 20_000.0, 20_000.0, 72.0, Set.of());
        Object travel = Proxy.newProxyInstance(Playout1230Cases.class.getClassLoader(), new Class<?>[]{Mod.cls(P + "$ManaTravel")},
                (proxy, call, args) -> switch (call.getName()) {
                    case "fromHere" -> trip(x, y, ROOMS + 1, index(args[0]));
                    case "between" -> trip(x, y, index(args[0]), index(args[1]));
                    case "mana" -> mana;
                    case "manaResting" -> 400.0;
                    case "underWay" -> List.of();
                    default -> null;
                });
        List<Object> work = new ArrayList<>();
        double all = 0;
        for (int i = 0; i < ROOMS; i++) {
            double there = trip(x, y, ROOMS + 1, i);
            work.add(cand("CLEAR", "R" + i, 14, there + 0.6 + 2 * random.nextDouble()));
            int secrets = random.nextInt(6);
            if (secrets > 0) {
                work.add(cand("SECRET", "R" + i, secrets * 0.75, there + secrets * (0.4 + 0.8 * random.nextDouble())));
                all += secrets * 0.75;
            }
        }
        work.add(cand("PUZZLE", "Quiz", 14, trip(x, y, ROOMS + 1, ROOMS) + 30));
        double need = Math.ceil(0.6 * all / 0.75) * 0.75;
        Function<String, Double> needs = trap -> trap == null ? need : Double.NaN;
        Object shape = made(P + "$Shape", Map.of(), Map.of(), Set.of());
        Predicate<String> gap = r -> !"Quiz".equals(r);
        return made(O + "$Start", work, List.of(), travel, needs, Map.of(), 0, 0.75, "Start", null, null, shape, shape, false, gap);
    }

    private static int index(Object room) {
        return "Quiz".equals(room) ? ROOMS : "Start".equals(room) ? ROOMS + 1 : Integer.parseInt(room.toString().substring(1));
    }

    private static double trip(double[] x, double[] y, int a, int b) {
        return a == b ? 0 : 0.45 + 0.12 * Math.hypot(x[a] - x[b], y[a] - y[b]);
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static Object step(String room, String kind) throws Exception {
        return made(O + "$Step", room, Mod.enumValue(P + "$Kind", kind));
    }

    /** A new {@code type} by its constructor of as many arguments; the public or package one, never a copy constructor. */
    private static Object made(String type, Object... args) throws Exception {
        for (Constructor<?> k : Mod.cls(type).getDeclaredConstructors()) {
            if (k.getParameterCount() == args.length && !java.lang.reflect.Modifier.isPrivate(k.getModifiers())) {
                k.setAccessible(true);
                return k.newInstance(args);
            }
        }
        throw new IllegalStateException("no constructor of " + args.length + " arguments in " + type);
    }
}
