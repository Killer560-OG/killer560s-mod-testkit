package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * ac-roomorder2-1227: the order Dungeons Autopilot plans the rooms in. Pure planner math.
 * <ul>
 *   <li>1227-logic-ap-keyroom: a room behind a shut wither door comes after the room that drops its key, the rooms on this side go in
 *       between on the way there, and two rooms that name each other still give an order.</li>
 *   <li>1227-logic-ap-keporder: the order under way stays when another one saves a tenth, and goes when one saves seconds.</li>
 *   <li>1227-logic-ap-ordersearch: over 150 random floors of seven rooms the planned order costs next to nothing over the best of all 5,040.</li>
 *   <li>1227-logic-ap-doorprice: a trip through a shut wither door is priced as the way alone: the door is opened once in any order.</li>
 *   <li>1227-logic-ap-quizwaits: rooms on the way to the Quiz are left for the waits between its questions, behind a door too.</li>
 *   <li>1227-logic-ap-quizfill: a wait at the Quiz goes to a room that fits it, after question 1 and after question 2 (his 12-27
 *       22:51: "Quiz > Quiz > Mushroom > Bridges ..." and he stood through both); none that fits, or none open, says why.</li>
 *   <li>1228-logic-ap-ttttail: the computer still has to answer the last square of Tic Tac Toe, so rooms are left for after the board
 *       (his 12-28 7:44 run: the board second to last on every plan, 300 waited for "PUZZLE SOLVED").</li>
 *   <li>1227-logic-ap-missedorder: with Pick Up Missed Secrets on the same order, and the note for the log names both.</li>
 * </ul>
 * An origin jar knows neither key rooms nor the order under way, and its search has one start.
 */
final class RoomOrder1227Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String TTT = "Tic Tac Toe";

    private RoomOrder1227Cases() {
    }

    /** Rooms on a line of seconds, him at 0: the order planned with {@code key} (room behind a door to its key room) and {@code kept}. */
    private static String order(Map<String, Double> at, Map<String, String> key, List<String> kept) throws Exception {
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(9_000.0, 9_000.0, 72.0, Set.of());
        Object travel = java.lang.reflect.Proxy.newProxyInstance(RoomOrder1227Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$ManaTravel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> Math.abs(at.get((String) args[0]));
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    case "mana" -> mana;
                    case "keyRoom" -> key.get((String) args[0]);
                    case "underWay" -> kept;
                    default -> null;
                });
        List<Object> cands = new ArrayList<>();
        for (String room : new java.util.TreeSet<>(at.keySet())) {
            cands.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                    int.class).newInstance(Mod.enumValue(P + "$Kind", "Quiz".equals(room) || TTT.equals(room) ? "PUZZLE" : "CLEAR"), room, 4.0,
                    Math.abs(at.get(room)) + ("Quiz".equals(room) ? 25.0 : TTT.equals(room) ? 10.0 : 1.0), false, -1));
        }
        Object shape = Mod.cls(P + "$Shape").getConstructors()[0].newInstance(Map.of(), Map.of(), null);
        Object choice = Mod.staticCall(P, "chooseOrdered", true, cands, travel, false, 50_000_000L, shape);
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) Mod.call(choice, "tour")) {
            out.add(String.valueOf(Mod.call(k, "room")));
        }
        return String.join(" ", out);
    }

    static void keyRoom(LogicCase c) throws Exception {
        Map<String, Double> at = Map.of("Near", -1.0, "Key", -3.0, "Behind", 1.0, "Far", 4.0);
        c.eq("no door: one side, then the other", "Near Key Behind Far", order(at, Map.of(), null));
        // 0.8 s off to the right with work: without the door it is the first stop
        Map<String, Double> close = Map.of("Near", -1.0, "Key", -3.0, "Behind", 0.8);
        c.eq("no door: the nearest first", "Behind Near Key", order(close, Map.of(), null));
        c.eq("behind a door whose key is in Key: after it", "Near Key Behind", order(close, Map.of("Behind", "Key"), null));
        c.eq("a chain of doors: each after its own key room", "Key Near Behind", order(close, Map.of("Behind", "Near", "Near", "Key"), null));
        c.eq("a key room that is not in the plan holds nothing back", "Behind Near Key", order(close, Map.of("Behind", "Gone"), null));
        c.eq("two rooms that name each other: still every room once", 3,
                order(close, Map.of("Behind", "Key", "Key", "Behind"), null).split(" ").length);
    }

    static void quizWaits(LogicCase c) throws Exception {
        Object cfg = Mod.cfg("autosecret.AutoSecretConfig");
        boolean early = (Boolean) Mod.call(cfg, "isLeaveRoomsEarly");
        boolean leave = (Boolean) Mod.call(cfg, "isLeaveQuiz");
        Map<String, Double> at = Map.of("A", 1.0, "B", 1.5, "C", 2.0, "Quiz", 2.5);
        try {
            Mod.call(cfg, "setLeaveRoomsEarly", true);
            Mod.call(cfg, "setLeaveQuiz", true);
            String open = order(at, Map.of(), null);
            c.check("the Quiz before the rooms its waits can take", open.indexOf("Quiz") <= 2, open);
            Map<String, Double> more = Map.of("A", 1.0, "B", 1.5, "C", 2.0, "D", 2.5, "E", 3.0, "Quiz", 3.0);
            String door = order(more, Map.of("Quiz", "A"), null);
            c.check("behind a door: after the room with its key, before the others", door.startsWith("A ") && door.indexOf("Quiz") <= 6, door);
            Mod.call(cfg, "setLeaveQuiz", false);
            c.eq("standing through the Quiz: the rooms on the way first", "A B C Quiz", order(at, Map.of(), null));
        } finally {
            Mod.call(cfg, "setLeaveRoomsEarly", early);
            Mod.call(cfg, "setLeaveQuiz", leave);
        }
    }


    static void tttTail(LogicCase c) throws Exception {
        Object cfg = Mod.cfg("autosecret.AutoSecretConfig");
        boolean early = (Boolean) Mod.call(cfg, "isLeaveRoomsEarly");
        boolean leave = (Boolean) Mod.call(cfg, "isLeaveTicTacToe");
        try {
            Mod.call(cfg, "setLeaveRoomsEarly", true);
            for (int rooms = 4; rooms <= 8; rooms++) {
                Map<String, Double> at = new java.util.HashMap<>();
                StringBuilder line = new StringBuilder();
                for (int i = 1; i <= rooms; i++) {
                    at.put("R" + i, i * 0.8);
                    line.append("R").append(i).append(' ');
                }
                at.put(TTT, (rooms + 1) * 0.8);
                Mod.call(cfg, "setLeaveTicTacToe", true);
                String order = order(at, Map.of(), null);
                String after = order.substring(order.indexOf(TTT) + TTT.length()).trim();
                c.check(rooms + " rooms on the way to the board: some are left for its waits", !after.isEmpty(), order);
                Mod.call(cfg, "setLeaveTicTacToe", false);
                c.eq(rooms + " rooms, standing through the board: it is last", line + TTT, order(at, Map.of(), null));
            }
        } finally {
            Mod.call(cfg, "setLeaveRoomsEarly", early);
            Mod.call(cfg, "setLeaveTicTacToe", leave);
        }
    }

    static void quizFill(LogicCase c) throws Exception {
        // Rooms in a line from the Quiz, seconds of trip and of work; 8,500 of 9,000 mana
        String[] names = {"Mushroom", "Bridges", "Raccoon", "Pit", "Dino Site", "Redstone Crypt"};
        double[][] at = {{1.0, 0.2}, {2.2, -0.2}, {3.0, 0.1}, {4.2, -0.1}, {5.4, 0.0}, {6.4, -0.1}};
        double[] work = {0.5, 0.6, 0.9, 1.3, 1.0, 1.3};
        String two = fill(c, names, at, work, new double[]{7, 7}, true);
        c.check("after question 1 the wait goes to a room", !two.startsWith("stay"), two);
        String one = fill(c, names, at, work, new double[]{5.2}, true);
        c.check("and after question 2", !one.startsWith("stay"), one);
        String brief = fill(c, names, at, work, new double[]{0.5}, true);
        c.check("a wait no trip fits: stays and says so", brief.startsWith("stay") && brief.contains("no trip fits the 0.5 s"), brief);
        String shut = fill(c, names, at, work, new double[]{7, 7}, false);
        c.check("no room open: stays and says so", shut.startsWith("stay") && shut.contains("no room is open to him"), shut);
    }

    /** "pick | why" of the plan's wait at the Quiz, "stay" for no room. */
    private static String fill(LogicCase c, String[] names, double[][] at, double[] work, double[] waits, boolean open) throws Exception {
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(8_500.0, 9_000.0, 72.0, Set.of());
        Map<String, double[]> where = new java.util.HashMap<>(Map.of("Quiz", new double[2]));
        List<Object> cands = new ArrayList<>();
        for (int i = 0; i < names.length; i++) {
            where.put(names[i], at[i]);
            cands.add(Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class, boolean.class,
                    int.class).newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), names[i], 4.0, Math.hypot(at[i][0], at[i][1]) + work[i], false, -1));
        }
        Object travel = java.lang.reflect.Proxy.newProxyInstance(RoomOrder1227Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$ManaTravel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> Math.hypot(where.get((String) args[0])[0], where.get((String) args[0])[1]);
                    case "between" -> Math.hypot(where.get((String) args[0])[0] - where.get((String) args[1])[0],
                            where.get((String) args[0])[1] - where.get((String) args[1])[1]);
                    case "mana" -> mana;
                    default -> null;
                });
        java.util.function.Predicate<String> can = r -> open;
        Object choice = Mod.staticCall(P, "inWait", cands, travel, "Quiz", waits, 13.9, can);
        Object pick = Mod.call(choice, "pick");
        String said = (pick == null ? "stay" : Mod.call(pick, "room")) + " | " + Mod.call(choice, "why");
        c.note(said);
        return said;
    }

    static void missedOrder(LogicCase c) throws Exception {
        Object cfg = Mod.cfg("autosecret.AutoSecretConfig");
        boolean missed = (Boolean) Mod.call(cfg, "isMissedSecrets");
        boolean early = (Boolean) Mod.call(cfg, "isLeaveRoomsEarly");
        boolean leave = (Boolean) Mod.call(cfg, "isLeaveQuiz");
        Map<String, Double> close = Map.of("Near", -1.0, "Key", -3.0, "Behind", 0.8);
        Map<String, Double> quiz = Map.of("A", 1.0, "B", 1.5, "C", 2.0, "Quiz", 2.5);
        List<String> stays = List.of("Quiz", "A", "B", "C");
        try {
            Mod.call(cfg, "setLeaveRoomsEarly", true);
            Mod.call(cfg, "setLeaveQuiz", true);
            Mod.call(cfg, "setMissedSecrets", true);
            c.eq("on: after its key room", "Near Key Behind", order(close, Map.of("Behind", "Key"), null));
            c.eq("on: the order under way stays", String.join(" ", stays), order(quiz, Map.of(), stays));
            prices(c, "3.0");
            String on = order(quiz, Map.of(), null);
            String note = String.valueOf(Mod.field(P, "compared"));
            c.check("on: rooms kept for the Quiz's waits", !on.equals("A B C Quiz"), on);
            c.check("the note names the order used, both prices and the first stop they part at",
                    note.matches("new order used, new [0-9.]+ s, plain [0-9.]+ s; stop [0-9]+: new \\w+, plain \\w+"), note);
            order(Map.of("A", 1.0), Map.of(), null);
            c.eq("one order: no note", "null", String.valueOf(Mod.field(P, "compared")));
            Mod.call(cfg, "setMissedSecrets", false);
            c.eq("off: the same", on, order(quiz, Map.of(), null));
        } finally {
            Mod.call(cfg, "setMissedSecrets", missed);
            Mod.call(cfg, "setLeaveRoomsEarly", early);
            Mod.call(cfg, "setLeaveQuiz", leave);
        }
    }

    static void doorPrice(LogicCase c) throws Exception {
        prices(c, "3.0");
    }

    /** The trips to a room 3 s off behind a shut wither door cost {@code past}. */
    private static void prices(LogicCase c, String past) throws Exception {
        String a = "autosecret.Autopilot";
        String[] names = {"laterTravel", "laterSites", "lastMatrix", "lastHere", "siteIndex", "siteList"};
        Object[] values = {Map.of("Past", 3.0), Map.of(), null, null, Map.of(), List.of()};
        Object[] was = new Object[names.length];
        @SuppressWarnings("unchecked")
        Map<String, Double> trips = (Map<String, Double>) Mod.field(a, "travelByKey");
        Map<String, Double> tripsWere = new java.util.HashMap<>(trips);
        for (int i = 0; i < names.length; i++) {
            was[i] = Mod.field(a, names[i]);
        }
        try {
            for (int i = 0; i < names.length; i++) {
                Mod.setField(a, names[i], values[i]);
            }
            trips.clear();
            trips.put("Near", 1.0);
            Object travel = Mod.staticCall(a, "tourTravel");
            java.lang.reflect.Method here = Mod.cls(P + "$Travel").getMethod("fromHere", String.class);
            java.lang.reflect.Method between = Mod.cls(P + "$Travel").getMethod("between", String.class, String.class);
            c.eq("from here to the room behind the door", past, String.valueOf(here.invoke(travel, "Past")));
            c.eq("from a room on this side to it", past, String.valueOf(between.invoke(travel, "Near", "Past")));
            c.eq("and on this side", "1.0", String.valueOf(here.invoke(travel, "Near")));
        } finally {
            trips.clear();
            trips.putAll(tripsWere);
            for (int i = 0; i < names.length; i++) {
                Mod.setField(a, names[i], was[i]);
            }
        }
    }

    static void kept(LogicCase c) throws Exception {
        Map<String, Double> even = Map.of("A", 2.0, "B", -2.1);
        c.eq("no plan under way: the nearer first", "A B", order(even, Map.of(), null));
        Map<String, Double> uneven = Map.of("A", 2.0, "B", -6.0);
        c.eq("one four seconds longer goes", "A B", order(uneven, Map.of(), List.of("B", "A")));
        c.eq("a plan that would pass a door before its key goes", "A B", order(even, Map.of("B", "A"), List.of("B", "A")));
        // Going by the Quiz's waits saves seconds on the plain order, so of its near equals the one under way stays.
        Map<String, Double> quiz = Map.of("A", 1.0, "B", 1.5, "C", 2.0, "Quiz", 2.5);
        List<String> stays = List.of("Quiz", "A", "B", "C");
        String fresh = order(quiz, Map.of(), null);
        c.check("another order without it", !fresh.equals(String.join(" ", stays)), fresh);
        c.eq("a plan a tenth of a second longer stays", String.join(" ", stays), order(quiz, Map.of(), stays));
    }

    static void search(LogicCase c) throws Exception {
        Class<?> plans = Mod.cls("autosecret.RunPlan");
        Constructor<?> plan = plans.getDeclaredConstructors()[0];
        Constructor<?> stop = Mod.cls("autosecret.RunPlan$Stop").getDeclaredConstructors()[0];
        Method cost = plans.getDeclaredMethod("cost", int[].class);
        Method best = null;
        for (Method m : plans.getDeclaredMethods()) {
            best = m.getName().equals("best") ? m : best;
        }
        for (java.lang.reflect.AccessibleObject o : new java.lang.reflect.AccessibleObject[]{plan, stop, cost, best}) {
            o.setAccessible(true);
        }
        Object mana = Mod.cls(P + "$Mana").getDeclaredConstructors()[0].newInstance(9_000.0, 9_000.0, 72.0, Set.of());
        List<int[]> all = new ArrayList<>();
        orders(new int[7], 0, 0, all);
        Random random = new Random(1227);
        double over = 0;
        int missed = 0;
        for (int floor = 0; floor < 150; floor++) {
            double[][] at = new double[8][2];
            for (double[] p : at) {
                p[0] = random.nextDouble() * 3;
                p[1] = random.nextDouble() * 3;
            }
            double[] from = new double[7];
            double[][] between = new double[7][7];
            List<Object> stops = new ArrayList<>();
            for (int i = 0; i < 7; i++) {
                from[i] = Math.hypot(at[i][0] - at[7][0], at[i][1] - at[7][1]);
                for (int j = 0; j < 7; j++) {
                    between[i][j] = Math.hypot(at[i][0] - at[j][0], at[i][1] - at[j][1]);
                }
                // an origin jar's stop has no tail
                stops.add(stop.newInstance(java.util.Arrays.copyOf(new Object[]{i, 1.0, 0.0, List.of(), 4.0, -1, 0.0, 0.0}, stop.getParameterCount())));
            }
            Object p = plan.newInstance(stops, from, between, mana, null);
            double least = Double.MAX_VALUE;
            for (int[] order : all) {
                least = Math.min(least, (Double) cost.invoke(p, (Object) order));
            }
            Object[] args = java.util.Arrays.copyOf(new Object[]{null, true}, best.getParameterCount());
            double more = (Double) cost.invoke(p, best.invoke(p, args)) - least;
            over += more / 150;
            missed += more > 0.01 ? 1 : 0;
        }
        c.check("the best order in nearly every floor", missed <= 5, missed + " of 150 floors miss it, by " + String.format("%.3f", over) + " s on average");
    }

    private static void orders(int[] order, int at, int used, List<int[]> all) {
        if (at == order.length) {
            all.add(order.clone());
        }
        for (int i = 0; i < order.length; i++) {
            if ((used & 1 << i) == 0) {
                order[at] = i;
                orders(order, at + 1, used | 1 << i, all);
            }
        }
    }
}
