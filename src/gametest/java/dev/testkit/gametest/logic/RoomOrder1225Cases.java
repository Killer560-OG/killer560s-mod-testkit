package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * ac-roomorder-1225 (killer560 2026-12-25: the rooms the Autopilot goes to "seem very unoptimal", "it just eats my mana for no reason", "it
 * just left three weirdos all to itself"). Pure planner math; the countdown itself is 1225-sim-acquiz-puzzlegap.
 * <ul>
 *   <li>1225-logic-ttt-leg: Tic Tac Toe goes to the place in the order that is cheapest when its trips are walked one by one (origin counts
 *       a leg of the second gap room twice).</li>
 *   <li>1225-logic-ap-surepoints: a puzzle close by goes first when leaving it for last saves next to nothing, and still goes last when that
 *       saves seconds.</li>
 *   <li>1225-logic-ap-lowmana: with no mana left the work that needs none goes first, with a full bar the nearer clear does.</li>
 *   <li>1225-logic-ap-trapmana: a trap room is not left undone for a pile of secrets he has no mana for (trap-late-1225).</li>
 *   <li>1225-logic-ap-stay: he takes the secrets of the room he has just cleared instead of leaving for routes a hair quicker and coming back,
 *       a route that missed some included; one that takes seconds more than others is still left, and none is taken once 300 needs none.</li>
 *   <li>1227-logic-ap-shortplan: routes that reach the score are all weighed when the cheapest ones are short only by crypts past the cap, and a
 *       floor whose routes do not reach it says so instead of printing Double.MAX_VALUE seconds (workplan-max-1227).</li>
 *   <li>1225-logic-quizgap-plan: a countdown goes to a short puzzle next door, not to a far room that lies on a later way.</li>
 * </ul>
 */
final class RoomOrder1225Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String TTT = "Tic Tac Toe";
    /** His etherwarp (72 mana) and bar in the 9:58:50 run. */
    private static final double WARP = 72;
    private static final double MAX = 9_000;

    private RoomOrder1225Cases() {
    }

    private static Object cand(String kind, String room, double gain, double seconds) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class)
                .newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1);
    }

    private static boolean has(String cls) {
        try {
            Mod.cls(cls);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Rooms on a plane in seconds of trip, him at 0,0; {@code mana} of {@link #MAX} (a jar that knows no mana plans the same trips without it). */
    private static Object travel(Map<String, double[]> at, double mana, Set<String> free) throws Exception {
        boolean knows = has(P + "$ManaTravel");
        Object stock = knows ? Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(mana, MAX, WARP, free) : null;
        double[] here = {0, 0};
        return java.lang.reflect.Proxy.newProxyInstance(RoomOrder1225Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + (knows ? "$ManaTravel" : "$Travel"))}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> apart(here, at.get((String) args[0]));
                    case "between" -> apart(at.get((String) args[0]), at.get((String) args[1]));
                    case "mana" -> stock;
                    default -> null;
                });
    }

    private static double apart(double[] a, double[] b) {
        return Math.hypot(a[0] - b[0], a[1] - b[1]);
    }

    /** The rooms in the order the jar would do them. */
    private static List<String> order(List<Object> cands, Object travel) throws Exception {
        Object shape = Mod.cls(P + "$Shape").getConstructors()[0].newInstance(Map.of(), Map.of(), null);
        Object choice = Mod.staticCall(P, "chooseOrdered", false, cands, travel, false, 50_000_000L, shape);
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(String.valueOf(Mod.call(k, "room")));
        }
        return out;
    }

    static void tttLeg(LogicCase c) throws Exception {
        Random random = new Random(1225);
        int moved = 0;
        int worse = 0;
        double most = 0;
        String first = "";
        for (int n = 0; n < 300; n++) {
            int rooms = 4 + random.nextInt(4);
            List<String> keys = new ArrayList<>();
            Map<String, List<Object>> work = new HashMap<>();
            double[][] at = new double[rooms][];
            double[] fromHere = new double[rooms];
            for (int i = 0; i < rooms; i++) {
                String key = i == 0 ? TTT : "Room " + i;
                keys.add(key);
                at[i] = new double[]{random.nextDouble() * 4, random.nextDouble() * 4};
                fromHere[i] = Math.hypot(at[i][0], at[i][1]);
                work.put(key, List.of(cand(i == 0 ? "PUZZLE" : "CLEAR", key, 5, fromHere[i] + 1 + random.nextDouble() * 4)));
            }
            double[][] between = new double[rooms][rooms];
            for (int i = 0; i < rooms; i++) {
                for (int j = 0; j < rooms; j++) {
                    between[i][j] = apart(at[i], at[j]);
                }
            }
            int[] start = java.util.stream.IntStream.range(0, rooms).toArray();
            int[] got = (int[]) Mod.staticCall(P, "tttGapOrder", start, keys, fromHere, between, work);
            moved += got[0] == 0 ? 0 : 1;
            List<Integer> rest = new ArrayList<>(Arrays.stream(got).filter(i -> i != 0).boxed().toList());
            double best = Double.MAX_VALUE;
            for (int p = 0; p <= rest.size(); p++) {
                List<Integer> seq = new ArrayList<>(rest);
                seq.add(p, 0);
                best = Math.min(best, walked(seq, fromHere, between, keys, work));
            }
            double his = walked(Arrays.stream(got).boxed().toList(), fromHere, between, keys, work);
            if (his > best + 0.06) {
                worse++;
                most = Math.max(most, his - best);
                first = first.isEmpty() ? "floor " + n + ": " + Arrays.toString(got) + " takes " + his + " s, the best place " + best + " s" : first;
            }
        }
        c.note("300 floors, Tic Tac Toe moved off the front in " + moved);
        c.check("Tic Tac Toe is moved at all", moved > 100, moved + " of 300");
        c.check("it goes to the cheapest place", worse == 0, worse + " of 300 floors worse, by up to " + most + " s; " + first);
    }

    /** Seconds of travel and board waits: the two rooms after the board are visits out and back while its replies run. */
    private static double walked(List<Integer> seq, double[] fromHere, double[][] between, List<String> keys, Map<String, List<Object>> work) {
        double waits = (Double) Mod.field(P, "TTT_WAIT_SECONDS");
        double t = fromHere[seq.get(0)];
        int visits = 0;
        for (int i = 1; i < seq.size(); i++) {
            int x = seq.get(i);
            if (seq.indexOf(0) < i && visits < 2) {
                visits++;
                double busy = (Double) Mod.call(work.get(keys.get(x)).get(0), "seconds") - fromHere[x];
                double trip = between[0][x] + between[x][0];
                double covered = Math.min(waits / 2, trip + busy);
                waits -= covered;
                t += trip - covered;
            } else {
                t += between[seq.indexOf(0) < i && visits == 2 && i == seq.indexOf(0) + 3 ? 0 : seq.get(i - 1)][x];
            }
        }
        return t;
    }

    static void surePoints(LogicCase c) throws Exception {
        // Three Weirdos 1 s from him with rooms on both sides: first costs a little more travel than on a later way past it.
        Map<String, double[]> at = new LinkedHashMap<>();
        at.put("Three Weirdos", new double[]{-1, 0});
        at.put("Archway", new double[]{5, 3});
        at.put("Diagonal", new double[]{4, 5});
        at.put("Layers", new double[]{-6, -2});
        at.put("Hall", new double[]{0, 1});
        List<Object> cands = new ArrayList<>(List.of(cand("PUZZLE", "Three Weirdos", 14, 1 + 2.4)));
        for (String r : List.of("Archway", "Diagonal", "Layers", "Hall")) {
            cands.add(cand("CLEAR", r, 4, apart(new double[2], at.get(r)) + 2.5));
        }
        List<String> close = order(cands, travel(at, MAX, Set.of()));
        c.eq("a sure puzzle 1 s away goes before the far clears (" + close + ")", "Three Weirdos", close.get(0));
        at.put("Three Weirdos", new double[]{-6, -4});
        cands.set(0, cand("PUZZLE", "Three Weirdos", 14, apart(new double[2], at.get("Three Weirdos")) + 2.4));
        List<String> far = order(cands, travel(at, MAX, Set.of()));
        c.eq("a far one stays at the end of the way (" + far + ")", "Three Weirdos", far.get(far.size() - 1));
    }

    static void lowMana(LogicCase c) throws Exception {
        // Three clears of 3 s, about 1,900 mana each, and Ice Fill, 9 s without any.
        Map<String, double[]> at = Map.of("Rails", new double[]{1, -3}, "Mage", new double[]{2, 0}, "Pit", new double[]{-1, -2},
                "Ice Fill", new double[]{-1, -3});
        List<Object> cands = new ArrayList<>();
        for (String r : List.of("Rails", "Mage", "Pit")) {
            cands.add(cand("CLEAR", r, 5, apart(new double[2], at.get(r)) + 3));
        }
        cands.add(cand("PUZZLE", "Ice Fill", 14, apart(new double[2], at.get("Ice Fill")) + 9));
        List<String> full = order(cands, travel(at, MAX, Set.of()));
        c.eq("a full bar: the nearest clear first (" + full + ")", "Mage", full.get(0));
        List<String> empty = order(cands, travel(at, 300, Set.of()));
        c.eq("300 mana left: the puzzle first, the bar fills meanwhile (" + empty + ")", "Ice Fill", empty.get(0));
    }

    static void trapMana(LogicCase c) throws Exception {
        // His 10:06:37 floor in short: New Trap for its room's 5 points or 7 more secrets, about 2 s quicker by the clock alone.
        double secret = 40.0 / 54;
        double room = 4.242;
        Map<String, double[]> at = new LinkedHashMap<>();
        at.put("New Trap", new double[]{0.9, 0});
        List<Object> cands = new ArrayList<>(List.of(cand("SECRET", "New Trap", room, 0.9 + 8.1)));
        int[] secrets = {5, 3, 3, 7, 3, 7, 5, 6, 2};
        for (int i = 0; i < secrets.length; i++) {
            String name = "Room " + i;
            at.put(name, new double[]{Math.cos(i * 0.7), Math.sin(i * 0.7)});
            cands.add(cand("SECRET", name, secrets[i] * secret, 1 + 0.45 * secrets[i]));
        }
        Function<String, Double> need = undone -> (undone == null ? 27 : 34) * secret;
        c.eq("a full bar: the secrets are quicker", "New Trap", undone(cands, travel(at, MAX, Set.of("New Trap")), need, room, secret));
        c.eq("300 mana left: the trap is done, his mana fills meanwhile", "null",
                undone(cands, travel(at, 300, Set.of("New Trap")), need, room, secret));
    }

    private static String undone(List<Object> cands, Object travel, Function<String, Double> need, double room, double secret) {
        return String.valueOf(Mod.call(Mod.staticCall(P, "workPlan", cands, List.of(), travel, need, Map.of("New Trap", room), 4, null, secret), "undone"));
    }

    static void stay(LogicCase c) throws Exception {
        // The sim's floor in short: Flags just cleared, its 7 secrets the warp to the start node away; every other room is gone to for its clear.
        double secret = 40.0 / 48;
        Map<String, double[]> at = new LinkedHashMap<>();
        at.put("Flags", new double[]{0, 0});
        List<Object> rest = new ArrayList<>();
        String[] rooms = {"Gravel", "Buttons", "Hallway", "Overgrown", "Granite", "Slabs", "Multicolored", "Three Floors"};
        int[] secrets = {6, 5, 3, 3, 2, 2, 1, 1};
        for (int i = 0; i < rooms.length; i++) {
            at.put(rooms[i], new double[]{0.5 + 0.4 * i, i % 2});
            double trip = apart(new double[2], at.get(rooms[i]));
            rest.add(cand("CLEAR", rooms[i], 6.67, trip + 2.5));
            rest.add(cand("SECRET", rooms[i], secrets[i] * secret, trip + 0.01));
        }
        Object travel = travel(at, MAX, Set.of());
        Set<?> near = taken(rest, cand("SECRET", "Flags", 7 * secret, 0.33), travel, 21 * secret, secret);
        c.check("a route 0.3 s away in the room he stands in is taken", near.contains("Flags"), near.toString());
        Set<?> back = taken(rest, Mod.staticCall(P, "goBack", "Flags", 5 * secret, 0.0, 0.3, false, -1), travel, 14 * secret, secret);
        c.check("so are the secrets its route missed", back.contains("Flags"), back.toString());
        Set<?> slow = taken(rest, cand("SECRET", "Flags", 7 * secret, 6), travel, 14 * secret, secret);
        c.check("a route seconds slower than the others is left", !slow.contains("Flags") && !slow.isEmpty(), slow.toString());
        Set<?> none = taken(rest, cand("SECRET", "Flags", 7 * secret, 0.33), travel, 0, secret);
        c.eq("no secret needed: no route", "[]", none.toString());
    }

    private static Set<?> taken(List<Object> rest, Object here, Object travel, double need, double secret) {
        List<Object> all = new ArrayList<>(rest);
        all.add(here);
        Function<String, Double> want = undone -> undone == null ? need : Double.NaN;
        return (Set<?>) Mod.call(Mod.staticCall(P, "workPlan", all, List.of(), travel, want, Map.of(), 4, "Flags", secret), "take");
    }

    static void shortPlan(LogicCase c) throws Exception {
        // Three quick rooms give mostly crypts, none of which the bonus still counts; only the three slow rooms (more than one round of the search adds) reach the score with them.
        Map<String, double[]> at = new LinkedHashMap<>();
        List<Object> all = new ArrayList<>();
        Object[][] rooms = {{"Crypts A", 10, 1.0, 5}, {"Crypts B", 5, 1.0, 5}, {"Crypts C", 5, 1.0, 5}, {"Slow A", 2, 30.0, 0}, {"Slow B", 2, 30.0, 0},
                {"Slow C", 2, 30.0, 0}};
        for (Object[] r : rooms) {
            at.put((String) r[0], new double[]{1, 0});
            all.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                    int.class, boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "SECRET"), r[0], ((Integer) r[1]).doubleValue(),
                    r[2], false, -1, false, r[3]));
        }
        Function<String, Double> need = undone -> undone == null ? 10.0 : Double.NaN;
        Object travel = travel(at, MAX, Set.of());
        Object plan = Mod.staticCall(P, "workPlan", all, List.of(), travel, need, Map.of(), 0, null, 1.0);
        Set<?> take = (Set<?>) Mod.call(plan, "take");
        c.check("the rooms that reach the score are taken", take.containsAll(List.of("Crypts A", "Slow A", "Slow B", "Slow C")),
                take.toString());
        String why = (String) Mod.call(plan, "why");
        c.check("and the plan has a real time", why.matches("10\\.0 secret score in \\d{1,3}\\.\\d s"), why);
        Object none = Mod.staticCall(P, "workPlan", all, List.of(), travel, (Function<String, Double>) undone -> undone == null ? 40.0 : Double.NaN,
                Map.of(), 0, null, 1.0);
        c.eq("a score out of reach: every room is taken", "6", String.valueOf(((Set<?>) Mod.call(none, "take")).size()));
        String said = (String) Mod.call(none, "why");
        c.eq("and the line says so", "40.0 secret score, more than the secrets known and expected so far give", said);
    }

    static void quizGap(LogicCase c) throws Exception {
        if (Arrays.stream(Mod.cls(P).getDeclaredMethods()).noneMatch(m -> m.getName().equals("inWait"))) {
            c.check("a countdown is planned with the rest of the floor (inWait)", false, "missing on this jar: only routes, clears and doors are listed");
            return;
        }
        // His 9:59:14: at the Quiz, 7 s to go; Boulder is a second away and takes 5 s, Lots Of Floors is 3 s the other way.
        Map<String, double[]> at = new LinkedHashMap<>();
        at.put("Quiz", new double[]{0, 0});
        at.put("Boulder", new double[]{1, 0});
        at.put("Lots Of Floors", new double[]{-3, 0});
        at.put("Slime", new double[]{-4, 1});
        List<Object> cands = List.of(cand("PUZZLE", "Boulder", 14, 1 + 5), cand("CLEAR", "Lots Of Floors", 5, 3 + 2.5),
                cand("CLEAR", "Slime", 5, Math.hypot(4, 1) + 4.5));
        double[] waits = {7, 7};
        c.eq("a short puzzle next door fills the countdown", "Boulder", pick(c, cands, at, waits, r -> true));
        c.check("not a room behind a shut door", !"Boulder".equals(pick(c, cands, at, waits, r -> !r.equals("Boulder"))), "Boulder picked");
        // Two seconds left of the last countdown: the far rooms lie on the way after it.
        c.eq("a short wait is no reason for a far trip", "stay", pick(c, cands.subList(1, 3), at, new double[]{2}, r -> true));
    }

    private static String pick(LogicCase c, List<Object> cands, Map<String, double[]> at, double[] waits, Predicate<String> can) throws Exception {
        Object choice = Mod.staticCall(P, "inWait", cands, travel(at, MAX, Set.of()), "Quiz", waits, 14.0, can);
        c.note(String.valueOf(Mod.call(choice, "why")));
        Object pick = Mod.call(choice, "pick");
        return pick == null ? "stay" : String.valueOf(Mod.call(pick, "room"));
    }
}
