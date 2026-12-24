package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

/**
 * ap-order-1223 (killer560 2026-12-23: "at the very end, it went all the way back and did museum before it hit 300 score"). Pure planner math.
 * <ul>
 *   <li>1223-logic-ap-museum: the decision of his 11:51:06 log, standing in Museum just cleared with ten rooms behind shut wither doors: its
 *       secrets are the next action. An origin jar plans that decision with its own calls (skipPlan over the rooms it can reach, then the tour)
 *       and walks out to Chambers with Museum's secrets in no tour; the run came back for them 40 s later. The plan also keeps Museum once
 *       the rest of the floor is known.</li>
 *   <li>1223-logic-ap-trap: a trap room worth only its room stays undone when the secrets that make up its points are quicker, is kept when
 *       it is quick or the floor has too few secrets, and the need every other rule reads grows by those points. A floor with exactly enough
 *       secrets has enough.</li>
 *   <li>1223-logic-ap-waterorder: Water Board is not left for last while a room next door can fill the wait for its chest, that chest alone
 *       moves no room, and it stays a step of the run once the secrets are covered (a jar that waits at the chest has none of it).</li>
 *   <li>1223-logic-ap-here: the room he stands in costs no visit, also when its route starts a warp away in it (1223-sim-ap-secretshere: he
 *       cleared Gold, left for Quad Lava and came back for Gold's secrets).</li>
 * </ul>
 */
final class ApOrder1223Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String S = "autosecret.AutopilotScore";
    private static final double ROOM = 4.242;

    /** A room of that floor: wither doors before it, seconds of its clear or puzzle (0: done or none) and of its route, secrets and crypts on the route. */
    private record Room(String name, int doors, double clear, boolean puzzle, double route, int secrets, int crypts) {
    }

    private static final List<Room> FLOOR = List.of(
            new Room("Museum", 0, 0, false, 3.41, 5, 1),
            new Room("Chambers", 0, 2.49, false, 2.90, 5, 0),
            new Room("Lots Of Floors", 0, 0, false, 1.60, 3, 0),
            new Room("Grass Ruin", 1, 0.77, false, 3.21, 3, 1),
            new Room("Quartz Knight", 1, 1.06, false, 3.91, 7, 1),
            new Room("Spikes", 2, 0.41, false, 1.84, 3, 1),
            new Room("Well", 2, 0.23, false, 2.91, 7, 0),
            new Room("Pit", 2, 3.33, false, 2.80, 5, 0),
            new Room("Prison Cell", 3, 0.58, false, 0.96, 1, 1),
            new Room("Pressure Plates", 4, 1.75, false, 4.77, 6, 0),
            new Room("Dip", 4, 1.73, false, 1.52, 2, 0),
            new Room("Lower Blaze", 1, 7.54, true, 0, 0, 0),
            new Room("Water Board", 4, 17.36, true, 0, 0, 0));
    /** Rooms between two of them, in {@link #FLOOR}'s order. */
    private static final String[] STEPS = {
            "0214331132232", "2012113334434", "1103222223333", "4230113412314", "3121013423425", "3121102323324", "1323320121122",
            "1324431032231", "3321222301213", "2432331210112", "2433431221021", "3331222311203", "2434542132130"};

    private ApOrder1223Cases() {
    }

    private static boolean has(String cls, String method, int params) {
        for (java.lang.reflect.Method m : Mod.cls(cls).getDeclaredMethods()) {
            if (m.getName().equals(method) && m.getParameterCount() == params) {
                return true;
            }
        }
        return false;
    }

    private static Object cand(String kind, String room, double gain, double seconds, int crypts) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class, int.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", kind), room, gain, seconds, false, -1, false, crypts);
    }

    /**
     * Skip Unnecessary Secrets' rooms for {@code need}, sorted: the work plan's, or skipPlan's on a jar without it. {@code roomPart}: the trap
     * rooms, which may not be left undone here.
     */
    static List<String> plan(List<Object> cands, Object travel, double need, Map<String, Double> roomPart) {
        List<String> out = new ArrayList<>();
        Object rooms;
        if (has(P, "workPlan", 7)) {
            Function<String, Double> want = undone -> undone == null ? need : Double.NaN;
            rooms = Mod.call(Mod.staticCall(P, "workPlan", cands, List.of(), travel, want, roomPart, 5, null), "take");
        } else {
            rooms = has(P, "skipPlan", 4) ? Mod.staticCall(P, "skipPlan", cands, travel, need, roomPart)
                    : Mod.staticCall(P, "skipPlan", cands, travel, need);
        }
        for (Object o : (Iterable<?>) rooms) {
            out.add(String.valueOf(o));
        }
        out.sort(String::compareTo);
        return out;
    }

    private static Object shape(Set<String> plan) throws Exception {
        return Mod.cls(P + "$Shape").getConstructors()[0].newInstance(Mod.enumValue("autosecret.AutoSecretConfig$SecretOrder", "LEAST_ETHERWARPS"),
                Map.of(), Map.of(), null, Map.of(), plan);
    }

    private static double trip(int a, int b) {
        int n = STEPS[a].charAt(b) - '0';
        return n == 0 ? 0 : 0.9 + 0.23 * n;
    }

    private static int index(String room) {
        for (int i = 0; i < FLOOR.size(); i++) {
            if (FLOOR.get(i).name().equals(room)) {
                return i;
            }
        }
        throw new AssertionError(room);
    }

    /** The trips of that floor from Museum; a shut wither door costs 1.5 s on the way in. New Trap (the trap case's) is 0.9 s from any room. */
    private static Object trips() {
        return java.lang.reflect.Proxy.newProxyInstance(ApOrder1223Cases.class.getClassLoader(), new Class<?>[]{Mod.cls(P + "$Travel")},
                (proxy, m, args) -> {
                    if (List.of(args).contains("New Trap")) {
                        return 0.9;
                    }
                    int a = m.getName().equals("fromHere") ? 0 : index((String) args[0]);
                    int b = index((String) args[args.length - 1]);
                    return trip(a, b) + (FLOOR.get(a).doors() == 0 && FLOOR.get(b).doors() > 0 ? 1.5 : 0);
                });
    }

    /**
     * That floor's candidates on this side of the shut wither doors or behind them, a secret worth {@code value}. {@code door}: seconds of the
     * door in the ones behind it (his jar left them out, and took the trip's 1.5 s off their work: 1223-sim-ap-secretshere).
     */
    private static List<Object> work(boolean behind, double value, double door) throws Exception {
        List<Object> out = new ArrayList<>();
        for (Room r : FLOOR) {
            if (r.doors() > 0 != behind) {
                continue;
            }
            double trip = trip(0, index(r.name())) + (behind ? door : 0);
            if (r.clear() > 0) {
                out.add(cand(r.puzzle() ? "PUZZLE" : "CLEAR", r.name(), r.puzzle() ? ROOM + 10 : ROOM, trip + r.clear(), 0));
            }
            if (r.secrets() > 0) {
                out.add(cand("SECRET", r.name(), r.secrets() * value + r.crypts(), trip + r.route(), r.crypts()));
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> taken(Object plan) {
        return (Set<String>) Mod.call(plan, "take");
    }

    private static String undone(Object plan) {
        return String.valueOf(Mod.call(plan, "undone"));
    }

    private static List<String> names(List<?> cands) {
        return cands.stream().map(k -> Mod.call(k, "kind") + " " + Mod.call(k, "room")).toList();
    }

    static void museum(LogicCase c) throws Exception {
        Object trips = trips();
        boolean now = has(P, "workPlan", 7);
        // 48 secrets known then, 54 on the floor: his jar needed 36 of the 48 (30.0), a plan for the whole floor needs 41 of 54.
        double value = 40.0 / (now ? 54 : 48);
        List<Object> here = work(false, value, 0);
        List<Object> later = work(true, value, now ? 1.5 : 0);
        double need = 30.0;
        Set<String> take;
        if (now) {
            List<Object> all = new ArrayList<>(here);
            all.addAll(later);
            List<Object> unseen = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                unseen.add(cand("SECRET", "?" + i, 1.2 * value, 1.2 * (0.42 + 0.13 * i), 0));
            }
            Function<String, Double> want = undone -> undone == null ? 41 * value : Double.NaN;
            Object plan = Mod.staticCall(P, "workPlan", all, unseen, trips, want, Map.of(), 4, "Museum");
            take = taken(plan);
            c.check("the plan takes Museum's secrets", take.contains("Museum"), plan.toString());
            // Every room known: the same floor gives a plan that still has Museum in it.
            Object known = Mod.staticCall(P, "workPlan", all, List.of(), trips, want, Map.of(), 4, "Museum");
            c.check("so it does with nothing left to find", taken(known).contains("Museum"), known.toString());
            need = 0;
            for (Object k : all) {
                need += "SECRET".equals(String.valueOf(Mod.call(k, "kind"))) && take.contains((String) Mod.call(k, "room")) ? (Double) Mod.call(k, "gain") : 0;
            }
        } else {
            take = Set.copyOf(plan(here, trips, need, Map.of()));
        }
        Object choice = Mod.staticCall(P, "chooseFastest", false, here, trips, need, true, 50_000_000L, shape(take), Map.of(), later, 4);
        if (now) {
            String stay = (String) Mod.staticCall(P, "secretsHere", here, "Museum", take);
            c.eq("the room whose secrets go first", "Museum", stay);
            choice = Mod.staticCall(P, "roomFirst", choice, here, stay, "test");
            c.check("not a room still to clear", Mod.staticCall(P, "secretsHere", here, "Chambers", take) == null, "Chambers");
            c.check("not a room the plan leaves", Mod.staticCall(P, "secretsHere", here, "Museum", Set.of("Chambers")) == null, "Museum");
        }
        List<String> tour = names((List<?>) Mod.call(choice, "tour"));
        c.eq("standing in Museum, just cleared, the next action", "SECRET Museum", names(List.of(Mod.call(choice, "pick"))).get(0));
        c.check("Museum's secrets are in the tour", tour.contains("SECRET Museum"), tour + " | " + Mod.call(choice, "why"));
    }

    static void water(LogicCase c) throws Exception {
        // Standing in Well with Pressure Plates, Dip (next door to Water Board) and Water Board left.
        List<String> keys = List.of("Pressure Plates", "Dip", "Water Board");
        int here = index("Well");
        double[] from = keys.stream().mapToDouble(k -> trip(here, index(k))).toArray();
        double[][] between = keys.stream().map(a -> keys.stream().mapToDouble(b -> trip(index(a), index(b))).toArray()).toArray(double[][]::new);
        Object chest = Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                int.class, boolean.class).newInstance(Mod.enumValue(P + "$Kind", "PUZZLE"), "Water Board", ROOM + 10, from[2] + 0.25, false, -1, true);
        Object missed = Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                int.class, boolean.class).newInstance(Mod.enumValue(P + "$Kind", "SECRET"), "Dip", 1.0, 2.0, false, -1, true);
        c.eq("go-backs left once the secrets are covered", "[PUZZLE Water Board]",
                names((List<?>) Mod.staticCall(P, "withoutGoBacks", List.of(missed, chest))).toString());
        if (!has(P, "waterOrder", 5)) {
            c.check("the wait for Water Board's chest is planned", false, "no waterOrder in this jar");
            return;
        }
        Map<String, List<Object>> rooms = new java.util.HashMap<>();
        for (int i = 0; i < keys.size(); i++) {
            Room r = FLOOR.get(index(keys.get(i)));
            List<Object> work = new ArrayList<>(List.of(cand(r.puzzle() ? "PUZZLE" : "CLEAR", r.name(), ROOM, from[i] + r.clear(), 0)));
            if (r.secrets() > 0) {
                work.add(cand("SECRET", r.name(), r.secrets() * 0.8, from[i] + r.route(), 0));
            }
            rooms.put(r.name(), work);
        }
        Object full = Mod.staticCall(P, "waterOrder", new int[]{0, 1, 2}, keys, from, between, rooms);
        c.eq("Dip fills the wait", "[0, 2, 1]", java.util.Arrays.toString((int[]) Mod.call(full, "order")));
        // 47 ticks of wait less the 1.13 s back from Dip.
        c.check("seconds of the wait filled", Math.abs((Double) Mod.call(full, "saves") - 1.22) < 0.01, String.valueOf(Mod.call(full, "saves")));
        rooms.put("Water Board", List.of(chest));
        Object only = Mod.staticCall(P, "waterOrder", new int[]{0, 1, 2}, keys, from, between, rooms);
        c.eq("only the chest left: the order stands", "[0, 1, 2] 0.0", java.util.Arrays.toString((int[]) Mod.call(only, "order")) + " "
                + Mod.call(only, "saves"));
    }

    static void here(LogicCase c) throws Exception {
        if (!has(P, "workPlan", 7)) {
            c.check("the plan knows the room he stands in (workPlan)", false, "missing on this jar");
            return;
        }
        double value = 40.0 / 54;
        Object trips = java.lang.reflect.Proxy.newProxyInstance(ApOrder1223Cases.class.getClassLoader(), new Class<?>[]{Mod.cls(P + "$Travel")},
                (proxy, m, args) -> m.getName().equals("fromHere") && args[0].equals("Gold") ? 1.3 : 1.0);
        List<Object> all = new ArrayList<>(List.of(cand("SECRET", "Gold", 5 * value, 1.3 + 3.0, 0)));
        for (String room : List.of("Mines", "Duncan")) {   // still to clear, so he goes there anyway
            all.add(cand("CLEAR", room, ROOM, 2, 0));
            all.add(cand("SECRET", room, 5 * value, 1 + 3.2, 0));
        }
        Function<String, Double> two = undone -> undone == null ? 9.5 * value : Double.NaN;
        Object plan = Mod.staticCall(P, "workPlan", all, List.of(), trips, two, Map.of(), 4, "Gold");
        c.check("two of three rooms: Gold's secrets are the quickest while he stands in it", taken(plan).contains("Gold"), plan.toString());
        Object away = Mod.staticCall(P, "workPlan", all, List.of(), trips, two, Map.of(), 4, "Museum");
        c.eq("from another room they cost the way back", "[Duncan, Mines]", new java.util.TreeSet<>(taken(away)).toString());
    }

    static void trap(LogicCase c) throws Exception {
        if (!has(P, "workPlan", 7)) {
            c.check("the plan may leave the trap room undone (workPlan)", false, "missing on this jar: the trap room is always done");
            return;
        }
        Object trips = trips();
        double value = 40.0 / 54;
        List<Object> all = work(false, value, 0);
        all.addAll(work(true, value, 1.5));
        // Its 5 points are 7 more of the floor's secrets.
        Function<Double, List<Object>> with = seconds -> {
            List<Object> out = new ArrayList<>(all);
            try {
                out.add(cand("SECRET", "New Trap", ROOM, 0.9 + seconds, 0));
            } catch (Exception e) {
                throw new AssertionError(e);
            }
            return out;
        };
        Map<String, Double> part = Map.of("New Trap", ROOM);
        Function<String, Double> enough = undone -> (undone == null ? 36 : 43) * value;
        Object slow = Mod.staticCall(P, "workPlan", with.apply(8.07), List.of(), trips, enough, part, 4, null);
        c.eq("a trap of 8.1 s against 7 more secrets", "New Trap", undone(slow));
        c.check("it is in no room list then", !taken(slow).contains("New Trap"), slow.toString());
        Object quick = Mod.staticCall(P, "workPlan", with.apply(1.5), List.of(), trips, enough, part, 4, null);
        c.eq("a trap of 1.5 s is done", "null", undone(quick));
        c.check("it is planned in then", taken(quick).contains("New Trap"), quick.toString());
        Function<String, Double> short7 = undone -> (undone == null ? 36 : 70) * value;
        c.eq("too few secrets on the floor to make up for it", "null", undone(Mod.staticCall(P, "workPlan", with.apply(8.07), List.of(), trips, short7,
                part, 4, null)));
        Function<String, Double> never = undone -> undone == null ? 36 * value : Double.NaN;
        c.eq("a mode that does every room", "null", undone(Mod.staticCall(P, "workPlan", with.apply(8.07), List.of(), trips, never, part, 4, null)));

        // 1 + 2 + 5 + 4 secrets for a need of 12 (a sum that comes out a rounding error short of it), and a trap of 30 s.
        double each = 40.0 / 51;
        List<Object> exact = new ArrayList<>(List.of(cand("SECRET", "New Trap", ROOM, 30, 0)));
        for (int n : new int[]{1, 2, 5, 4}) {
            exact.add(cand("SECRET", FLOOR.get(n).name(), n * each, 1 + n, 0));
        }
        Function<String, Double> all12 = undone -> (undone == null ? 6 : 12) * each;
        c.eq("exactly enough secrets on the floor", "New Trap", undone(Mod.staticCall(P, "workPlan", exact, List.of(), trips, all12, part, 4, null)));

        // F7, 36 tiles, 54 secrets, bonus 11: 40 secrets make an S+ and one more is the margin.
        Object state = Mod.cls(S + "$State").getDeclaredConstructors()[0].newInstance("F7", 36, 10, 54, 0, 11, 0, 0, 100, 200, 1);
        List<Object> lost = new ArrayList<>();
        for (int tiles = 1; tiles <= 4; tiles++) {
            lost.add(Mod.staticCall(S, "pointsLost", state, tiles));
        }
        c.eq("points a room of 1, 2, 3 and 4 tiles is worth", "[5, 9, 12, 16]", lost.toString());
        Object sweep = Mod.staticCall(S, "sweeping");   // a run before this case leaves its sweep and its undone trap behind
        try {
            Mod.staticCall(S, "setSweep", false);
            Mod.staticCall(S, "setUndone", 0);
            c.eq("secrets needed", "41", String.valueOf(Mod.staticCall(S, "usefulSecrets", state)));
            Mod.staticCall(S, "setUndone", 5);
            c.eq("secrets needed with a 1 tile trap undone", "47", String.valueOf(Mod.staticCall(S, "usefulSecrets", state)));
        } finally {
            Mod.staticCall(S, "setUndone", 0);
            Mod.staticCall(S, "setSweep", sweep);
        }
    }
}
