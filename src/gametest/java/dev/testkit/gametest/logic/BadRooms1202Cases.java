package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1202-logic-badrooms (acbadrooms-1202, killer560 2026-12-02: "Intentionally Insta Clear Bad Rooms ... slime, crypt, and those
 * such rooms ... not small 1x1s or rooms that have mini bosses"), pure, both jars:
 * <ul>
 *   <li>which rooms are bad (autosecret.BadRooms from the bundled clear table): exactly the 12 big mob rooms listed, Slime,
 *   Crypt and Layers among them; never a 1x1, a miniboss room (Cathedral, Mossy), a puzzle or a trap room;</li>
 *   <li>the order (AutopilotPlanner.badRoomFirst): the bad room whose trip shows the fewest other bad rooms goes first, a
 *   room only reachable through another is left until that one is done, a non-bad credited room is never picked.</li>
 * </ul>
 */
final class BadRooms1202Cases {
    private static final String P = "autosecret.AutopilotPlanner";
    private static final String B = "autosecret.BadRooms";

    private BadRooms1202Cases() {
    }

    private static Object cand(String room) throws Exception {
        return Mod.cls(P + "$Candidate").getConstructor(Mod.cls(P + "$Kind"), String.class, double.class, double.class,
                boolean.class, int.class).newInstance(Mod.enumValue(P + "$Kind", "CLEAR"), room, 5.0, 20.0, false, -1);
    }

    private static Object shape(Map<String, List<String>> nb, Map<String, Double> saving) throws Exception {
        return Mod.cls(P + "$Shape").getConstructors()[0].newInstance(
                Mod.enumValue("autosecret.AutoSecretConfig$SecretOrder", "LEAST_ETHERWARPS"), Map.of(), nb, "H", saving, null);
    }

    private static Object travel(Map<String, Double> at) {
        return java.lang.reflect.Proxy.newProxyInstance(BadRooms1202Cases.class.getClassLoader(),
                new Class<?>[]{Mod.cls(P + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
    }

    private static String first(Object cand) {
        return cand == null ? "none" : String.valueOf(Mod.call(cand, "room"));
    }

    static void badRooms(LogicCase c) throws Exception {
        Set<?> table = (Set<?>) Mod.staticCall(B, "table");
        String names = String.join(",", new TreeSet<>(table.stream().map(String::valueOf).toList()));
        c.eq("the table's bad rooms", "Atlas,Bridges,Chambers,Crypt,Lava Ravine,Layers,Mines,Pipes,Pirate,Pit,Slime,Waterfall",
                names);
        for (String r : List.of("Slime", "Crypt", "Layers")) {
            c.check(r + " is bad", (Boolean) Mod.staticCall(B, "is", r, 3, "NORMAL"), "");
        }
        c.check("a 1x1 is never bad", !(Boolean) Mod.staticCall(B, "is", "Slime", 1, "NORMAL"), "");
        c.check("a puzzle room is never bad", !(Boolean) Mod.staticCall(B, "is", "Crypt", 2, "PUZZLE"), "");
        c.check("a trap room is never bad", !(Boolean) Mod.staticCall(B, "is", "Crypt", 2, "TRAP"), "");
        c.check("a miniboss room is never bad", !(Boolean) Mod.staticCall(B, "is", "Cathedral", 4, "NORMAL")
                && !(Boolean) Mod.staticCall(B, "is", "Mossy", 4, "NORMAL"), "");
        c.check("a room the table does not know is not bad", !(Boolean) Mod.staticCall(B, "is", "No Such Room", 4, "NORMAL"), "");

        // H - A - B (B behind A), H - C. Bad and credited A 6 s, B 5 s, C 4 s, N (not bad) 9 s next to H.
        Map<String, Double> at = Map.of("H", 0.0, "A", 1.0, "B", 2.0, "C", 3.0, "N", 0.5);
        Map<String, List<String>> nb = Map.of("H", List.of("A", "C", "N"), "A", List.of("H", "B"), "B", List.of("A"),
                "C", List.of("H"), "N", List.of("H"));
        List<Object> cands = new ArrayList<>();
        for (String r : List.of("A", "B", "C", "N")) {
            cands.add(cand(r));
        }
        Object tr = travel(at);
        Object sh = shape(nb, Map.of("A", 6.0, "B", 5.0, "C", 4.0, "N", 9.0));
        Set<String> bad = Set.of("A", "B", "C");
        // A shows B (-5 = 1), B's way goes through A (-6 = -1), C shows nothing bad (4): C first.
        c.eq("the room that shows no other bad room goes first", "C", first(Mod.staticCall(P, "badRoomFirst", cands, bad, tr, sh, "H")));
        c.check("a credited room that is not bad is never picked", !"N".equals(first(Mod.staticCall(P, "badRoomFirst", cands,
                Set.of("A", "B", "C"), tr, sh, "H"))), "");
        // C done: A (6 - 5 = 1) against B (5 - 6 = -1): A, never B behind it.
        List<Object> two = new ArrayList<>(cands.subList(0, 2));
        c.eq("a room reached through another bad room waits for it", "A",
                first(Mod.staticCall(P, "badRoomFirst", two, bad, tr, sh, "H")));
        // A done and shown: only B left, credited still.
        c.eq("what is left goes", "B", first(Mod.staticCall(P, "badRoomFirst", List.of(cands.get(1)), bad, tr, sh, "H")));
        c.eq("no bad room credited: none", "none", first(Mod.staticCall(P, "badRoomFirst", cands, Set.of(), tr, sh, "H")));
        Object noSave = shape(nb, Map.of());
        c.eq("nothing credited: none", "none", first(Mod.staticCall(P, "badRoomFirst", cands, bad, tr, noSave, "H")));
        // Equal scores: the nearer one.
        Object even = shape(Map.of("H", List.of("A", "C"), "A", List.of("H"), "C", List.of("H")), Map.of("A", 5.0, "C", 5.0));
        c.eq("equal scores: the nearer room", "A", first(Mod.staticCall(P, "badRoomFirst", List.of(cands.get(0), cands.get(2)),
                Set.of("A", "C"), tr, even, "H")));
        // badrooms-nopick-1202: his 12-02 alpha floors 2 and 3, one reason per bad room (state, rush, key, behindDoor,
        // candidate, credited, missed, trip, solo300). Floor 2: Atlas and Layers had one UNOPENED tile, Pit and Pipes were
        // blood rush rooms; floor 3: Pipes unopened, Slime undiscovered but behind a wither door.
        c.check("floor 2 Atlas (one unopened tile): skipped as shown", reason("unopened", false, false, false, true, true,
                false, 3.0, true).contains("unopened"), "");
        c.check("floor 2 Pit (rush room): skipped as rush", reason("cleared", true, false, false, false, false, false, 0.0,
                true).contains("blood rush"), "");
        c.check("floor 3 Slime (undiscovered, shut wither door): skipped as behind the door", reason("undiscovered", false,
                false, true, false, false, false, 9.0, true).contains("wither door"), "");
        c.check("an undiscovered credited bad room is eligible", reason("undiscovered", false, false, false, true, true, false,
                3.0, true) == null, "");
        c.check("a missed room is skipped", reason("undiscovered", false, false, false, true, true, true, 3.0, true)
                .contains("missed"), "");
        c.check("a key room is skipped", reason("undiscovered", false, true, false, true, true, false, 3.0, true)
                .contains("key"), "");
        c.check("Solo 300 over 30 s of trip is skipped", reason("undiscovered", false, false, false, true, true, false, 40.0,
                true).contains("Solo 300"), "");
        c.check("the same trip is fine outside Solo 300", reason("undiscovered", false, false, false, true, true, false, 40.0,
                false) == null, "");
    }

    private static String reason(String state, boolean rush, boolean key, boolean door, boolean cand, boolean cred,
                                 boolean missed, double trip, boolean solo) throws Exception {
        return (String) Mod.staticCall("autosecret.Autopilot", "badRoomReason", state, rush, key, door, cand, cred, missed,
                trip, solo);
    }
}
