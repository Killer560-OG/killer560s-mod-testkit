package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

/**
 * <b>1222-sim-drawn-onedoor</b> (mod sim-entrance-one-door-1222): on a floor drawn in the sim's Map Designer the rooms
 * Hypixel gives one door get exactly one, as on generated floors (1447-sim-one-door). In 920 of his logged runs the
 * Entrance (837 of 837), Blood (871 of 871), traps, puzzles, miniboss and rare rooms had one door each, and the ones of
 * the Entrance and Blood led into a NORMAL room. A drawn Entrance or Blood between rooms used to get up to four.
 *
 * <p>Plans only ({@code SimFloorGen.planExplicit}, what the editor draws and Play builds), no world:
 * <ul>
 *   <li>hub: each kind of one-door room between two rooms over a row of three has one door, every room reachable;</li>
 *   <li>pair: a drawing of only the Entrance and a trap still joins the two;</li>
 *   <li>hanging: a room that touches nothing but the Entrance's second side is cut off, so Play refuses the drawing;</li>
 *   <li>random: {@value #DRAWINGS} drawings of a connected patch of ordinary rooms with the one-door rooms set beside it.
 *       Each of those has one door, into a NORMAL room when it touches one, and every drawing can be played.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimDrawnOneDoor1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-drawn-onedoor";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final int GRID = 11;
    private static final int ROOM_GRID = 6;
    private static final int DRAWINGS = 200;
    private static final int ORDINARY = 14;
    private static final Set<String> ONE_DOOR = Set.of("ENTRANCE", "BLOOD", "PUZZLE", "TRAP", "CHAMPION", "RARE");

    private final List<String> bad = new ArrayList<>();
    private final List<String> facts = new ArrayList<>();
    /** Room type -> the library's usable 1x1 rooms of it. */
    private final Map<String, List<String>> rooms = new TreeMap<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures");
            return;
        }
        ctx.runOnClient(mc -> Scenario.loadRoomDatabaseNow());
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "isReady"), 1000);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        Report.caseStarted(NAME);
        try {
            ctx.runOnClient(mc -> body());
        } catch (Throwable t) {
            bad.add("threw " + t);
            t.printStackTrace(System.out);
        }
        String text = (bad.isEmpty() ? "" : String.join("; ", bad) + " | ") + String.join("; ", facts);
        System.out.println("[" + NAME + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + text);
        Report.caseFinished(NAME, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private void body() {
        for (Object o : (Iterable<?>) ModUnderTest.staticCall(ROOM_LIBRARY, "names")) {
            Class<?>[] one = {String.class};
            Object[] name = {o};
            if ((Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isUsable", one, name)
                    && (Integer) ModUnderTest.staticCall(ROOM_LIBRARY, "cellFootprint", one, name) == 1) {
                rooms.computeIfAbsent(type((String) o), k -> new ArrayList<>()).add((String) o);
            }
        }
        rooms.values().forEach(Collections::sort);
        Map<String, Integer> library = new TreeMap<>();
        rooms.forEach((t, l) -> library.put(t, l.size()));
        facts.add("1x1 rooms " + library);
        for (String t : ONE_DOOR) {
            if (!rooms.containsKey(t)) {
                bad.add("setup: no usable 1x1 " + t + " room in the library");
            }
        }
        if (!bad.isEmpty() || rooms.get("NORMAL").size() < ORDINARY) {
            bad.add("setup: " + rooms.getOrDefault("NORMAL", List.of()).size() + " NORMAL 1x1 rooms, want " + ORDINARY);
            return;
        }
        List<String> n = rooms.get("NORMAL");
        for (String t : ONE_DOOR) {
            Map<Integer, String> hub = new LinkedHashMap<>();
            put(hub, 2, 2, n.get(0));
            put(hub, 3, 2, rooms.get(t).get(0));
            put(hub, 4, 2, n.get(1));
            put(hub, 2, 3, n.get(2));
            put(hub, 3, 3, n.get(3));
            put(hub, 4, 3, n.get(4));
            Plan p = new Plan(hub);
            int doors = p.neighbors(3, 2).size();
            facts.add("hub " + t + ": " + doors + " door(s), " + p.cutOff + " room(s) cut off");
            if (doors != 1 || p.cutOff != 0) {
                bad.add("hub: " + rooms.get(t).get(0) + " (" + t + ") between rooms has " + doors + " doors and "
                        + p.cutOff + " rooms are cut off (want 1 and 0)");
            }
        }
        Map<Integer, String> pair = new LinkedHashMap<>();
        put(pair, 2, 2, "Entrance");
        put(pair, 3, 2, rooms.get("TRAP").get(0));
        Plan two = new Plan(pair);
        facts.add("pair: " + two.neighbors(2, 2).size() + " door(s), " + two.cutOff + " cut off");
        if (two.neighbors(2, 2).size() != 1 || two.cutOff != 0) {
            bad.add("pair: the Entrance and a trap alone are not joined");
        }
        Map<Integer, String> hanging = new LinkedHashMap<>();
        put(hanging, 2, 2, n.get(0));
        put(hanging, 3, 2, "Entrance");
        put(hanging, 4, 2, n.get(1));
        Plan three = new Plan(hanging);
        facts.add("hanging: the Entrance has " + three.neighbors(3, 2).size() + " door(s), " + three.cutOff + " cut off");
        if (three.neighbors(3, 2).size() != 1 || three.cutOff != 1) {
            bad.add("hanging: a room on each side of the Entrance and nothing else: it has "
                    + three.neighbors(3, 2).size() + " doors and " + three.cutOff + " rooms are cut off (want 1 and 1)");
        }
        random();
    }

    private void random() {
        Map<String, Integer> checked = new TreeMap<>();
        Map<String, Integer> wrong = new TreeMap<>();
        int closed = 0;
        int notNormal = 0;
        for (int seed = 0; seed < DRAWINGS; seed++) {
            Random rng = new Random(seed);
            List<String> ordinary = new ArrayList<>(rooms.get("NORMAL"));
            Collections.shuffle(ordinary, rng);
            ordinary = new ArrayList<>(ordinary.subList(0, ORDINARY));
            if (rooms.containsKey("FAIRY")) {
                ordinary.set(rng.nextInt(ORDINARY), rooms.get("FAIRY").get(0));
            }
            // A connected patch grown cell by cell, then the one-door rooms in free cells beside it.
            Map<Integer, String> drawn = new LinkedHashMap<>();
            drawn.put(rng.nextInt(ROOM_GRID * ROOM_GRID), ordinary.get(0));
            for (int i = 1; i < ORDINARY; i++) {
                drawn.put(freeBeside(drawn, drawn.keySet(), rng), ordinary.get(i));
            }
            Set<Integer> patch = Set.copyOf(drawn.keySet());
            Map<Integer, String> ends = new LinkedHashMap<>();
            for (String t : new String[]{"ENTRANCE", "BLOOD", "TRAP", "PUZZLE", "PUZZLE", "CHAMPION", "RARE"}) {
                int at = freeBeside(drawn, patch, rng);
                if (at >= 0) {
                    String room = rooms.get(t).get(rng.nextInt(rooms.get(t).size()));
                    drawn.put(at, room);
                    ends.put(at, room);
                }
            }
            Plan p = new Plan(drawn);
            closed += p.cutOff == 0 ? 0 : 1;
            for (Map.Entry<Integer, String> e : ends.entrySet()) {
                int x = e.getKey() % ROOM_GRID;
                int z = e.getKey() / ROOM_GRID;
                String t = type(e.getValue());
                checked.merge(t, 1, Integer::sum);
                List<Integer> to = p.neighbors(x, z);
                if (to.size() != 1) {
                    wrong.merge(t + " with " + to.size(), 1, Integer::sum);
                    continue;
                }
                boolean touchesNormal = false;
                for (int slot : beside(e.getKey())) {
                    touchesNormal |= drawn.containsKey(slot) && "NORMAL".equals(type(drawn.get(slot)));
                }
                if (touchesNormal && !"NORMAL".equals(type(drawn.get(to.get(0))))) {
                    notNormal++;
                }
            }
        }
        facts.add(DRAWINGS + " random drawings: one-door rooms checked " + checked + ", with other than one door " + wrong
                + ", led into another kind than a NORMAL neighbor " + notNormal + ", drawings with a room cut off " + closed);
        if (!wrong.isEmpty() || notNormal > 0 || closed > 0) {
            bad.add("random: of " + checked + " one-door rooms " + wrong + " doors, " + notNormal
                    + " not into the NORMAL room beside them, " + closed + " of " + DRAWINGS + " drawings cannot be played");
        }
        if (checked.getOrDefault("ENTRANCE", 0) < DRAWINGS / 2 || checked.getOrDefault("BLOOD", 0) < DRAWINGS / 2) {
            bad.add("setup: too few drawings with an Entrance and Blood: " + checked);
        }
    }

    private static void put(Map<Integer, String> drawn, int x, int z, String room) {
        drawn.put(z * ROOM_GRID + x, room);
    }

    private static String type(String room) {
        String t = (String) ModUnderTest.staticCall(FLOOR_GEN, "typeOf", new Class<?>[]{String.class}, new Object[]{room});
        return "Old Trap".equals(room) || "New Trap".equals(room) ? "TRAP" : t.toUpperCase(Locale.ROOT);
    }

    private static List<Integer> beside(int slot) {
        List<Integer> out = new ArrayList<>();
        if (slot % ROOM_GRID > 0) out.add(slot - 1);
        if (slot % ROOM_GRID < ROOM_GRID - 1) out.add(slot + 1);
        if (slot >= ROOM_GRID) out.add(slot - ROOM_GRID);
        if (slot < ROOM_GRID * (ROOM_GRID - 1)) out.add(slot + ROOM_GRID);
        return out;
    }

    /** A free cell beside one of {@code of}, or -1. */
    private static int freeBeside(Map<Integer, String> drawn, Set<Integer> of, Random rng) {
        List<Integer> free = new ArrayList<>();
        for (int slot : of) {
            for (int b : beside(slot)) {
                if (!drawn.containsKey(b)) {
                    free.add(b);
                }
            }
        }
        return free.isEmpty() ? -1 : free.get(rng.nextInt(free.size()));
    }

    /** The mod's plan of a drawing: its doors, and how many rooms Play would find cut off. */
    private static final class Plan {
        final int[] door;
        final int cutOff;

        Plan(Map<Integer, String> drawn) {
            Object p = ModUnderTest.staticCall(FLOOR_GEN, "planExplicit", new Class<?>[]{Map.class, boolean.class},
                    new Object[]{drawn, true});
            Object d = ModUnderTest.call(p, "decoded", new Class<?>[0], new Object[0]);
            int placed = ((String[]) ModUnderTest.call(d, "nameTable", new Class<?>[0], new Object[0])).length;
            if (placed != drawn.size()) {
                throw new AssertionError("only " + placed + " of " + drawn.size() + " drawn rooms were placed");
            }
            door = (int[]) ModUnderTest.call(d, "cellDoor", new Class<?>[0], new Object[0]);
            cutOff = (Integer) ModUnderTest.staticCall(FLOOR_GEN, "unreachable", new Class<?>[]{d.getClass()}, new Object[]{d});
        }

        /** The room slots a door joins to the 1x1 room at (x, z). */
        List<Integer> neighbors(int x, int z) {
            List<Integer> out = new ArrayList<>();
            for (int b : beside(z * ROOM_GRID + x)) {
                int bx = b % ROOM_GRID;
                int bz = b / ROOM_GRID;
                if (door[(z + bz) * GRID + x + bx] != 0) {
                    out.add(b);
                }
            }
            return out;
        }
    }
}
