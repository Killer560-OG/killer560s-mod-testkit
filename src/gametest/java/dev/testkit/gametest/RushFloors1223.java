package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Two of killer560's 2026-12-23 floors, read back from his logs, for the Blood Rush cases (ac-yellow-bloodrush-1223).
 * A room is {@code name|type|database rotation|cells}: its tiles and the connectors between them on the 11x11 grid
 * (z * 11 + x). A door is its cell and N (normal), W (wither), B (blood) or E (entrance).
 */
public final class RushFloors1223 {
    public record Floor(List<String> rooms, String doors) {
    }

    private static final int CELLS = 121;

    /**
     * His 2:50 PM floor: Entrance > Red Green > Beams > Deathmite > Fairy > Redstone Warrior > Cages > Blood. The yellow
     * room (King Midas) hangs off Atlas off Red Green, the Quiz off Altar off Deathmite.
     */
    public static final Floor QUIZ = new Floor(List.of(
            "Three Weirdos|PUZZLE|90|0", "Hall|NORMAL|0|2", "Steps|NORMAL|0|4", "Altar|NORMAL|0|6,17,28,29,30",
            "Quiz|PUZZLE|270|8", "Pit|NORMAL|90|10,21,32,43,54,65,76", "Redstone Warrior|NORMAL|0|22,23,24",
            "Fairy|FAIRY|0|26", "Cages|NORMAL|90|44", "Dino Site|NORMAL|0|46,57,68,69,70",
            "Deathmite|NORMAL|0|48,49,50,51,52", "Blood|BLOOD|0|66", "Beams|NORMAL|180|72", "Duncan|NORMAL|270|74",
            "King Midas|CHAMPION|90|88", "Atlas|NORMAL|0|90,91,92,101,102,103,112,113,114", "Red Green|NORMAL|0|94",
            "Cathedral|NORMAL|0|96,97,98,107,108,109,118,119,120", "New Trap|TRAP|90|110", "Entrance|ENTRANCE|0|116"),
            "1N 3N 5N 7N 25W 33W 37W 41N 55B 59N 61W 73N 75N 83W 85N 89N 93N 105E 111N");

    /**
     * His 2:44 PM floor: Entrance > Banners > Catwalk > Lots Of Floors > Perch > Fairy > Tomioka > Basement > Raccoon >
     * Blood. The yellow room (Dragon) hangs off Lots Of Floors.
     */
    public static final Floor DRAGON = new Floor(List.of(
            "Dragon|CHAMPION|0|0", "Lots Of Floors|NORMAL|0|2", "Catwalk|NORMAL|0|4,15,26,37,48", "Entrance|ENTRANCE|0|6",
            "Layers|NORMAL|0|8,9,10,19,30", "Fairy|FAIRY|0|22", "Perch|NORMAL|0|24", "Banners|NORMAL|0|28",
            "Tic Tac Toe|PUZZLE|0|32", "Tomioka|NORMAL|0|44", "Basement|NORMAL|0|46", "Waterfall|NORMAL|0|50,61,72,83,94",
            "New Trap|TRAP|0|52", "Hallway|NORMAL|0|54,65,76,87,98", "Three Weirdos|PUZZLE|0|66", "Raccoon|NORMAL|0|68",
            "Blood|BLOOD|0|70", "End|NORMAL|0|74", "Grand Library|NORMAL|0|88", "Rails|NORMAL|0|90,91,92",
            "Mage|NORMAL|0|96"),
            "1N 3W 13W 17E 23W 27W 29N 31N 33W 41N 45W 49N 57W 69B 73N 75N 77N 93N 95N");

    /**
     * His 2026-12-25 10:02 AM floor: Entrance > Well > Temple > Dip > Basement > Fairy > Catwalk > Blood, the Quiz off Perch
     * off Dip. Rooms with no capture have a stand-in with the same doors: Overgrown for Temple, Dino Site for Melon, and
     * Raccoon with a nearer Blood room for Catwalk.
     */
    public static final Floor QUIZ_KEYS = new Floor(List.of(
            "Dino Site|NORMAL|0|0,11,22,23,24", "Quiz|PUZZLE|90|2", "Perch|NORMAL|0|4", "Lower Blaze|PUZZLE|180|6",
            "Entrance|ENTRANCE|180|8", "Old Trap|TRAP|180|10", "Dip|NORMAL|180|26", "Overgrown|NORMAL|90|28",
            "Well|NORMAL|180|30,31,32,43,54", "Raccoon|NORMAL|0|44", "Fairy|FAIRY|0|46", "Basement|NORMAL|90|48",
            "Pressure Plates|NORMAL|0|50,51,52", "Blood|BLOOD|0|66", "Pit|NORMAL|0|68,69,70,71,72,73,74",
            "Deathmite|NORMAL|90|76,87,98,109,120", "Tic Tac Toe|PUZZLE|0|90", "Shadow Assassin|CHAMPION|90|92",
            "Atlas|NORMAL|0|94,95,96,105,106,107,116,117,118", "Teleport Maze|PUZZLE|90|112", "Steps|NORMAL|0|114"),
            "3N 15N 17N 19E 21N 27W 29W 35N 37W 45W 47W 53N 55B 63N 65N 79N 93N 97N 113N 115N");

    /**
     * A recorded floor of his whose Deathmite holds the only Wither Key 8 blocks off and 4 down from where its last mob
     * dies: the key trip's stand counts as "already there". Rotations are his log's ("?" is picked by the doors).
     */
    public static final Floor FAR_KEY = new Floor(List.of(
            "Pit|NORMAL|90|10,21,32,43,54,65,76", "Blood|NORMAL|?|66", "Atlas|NORMAL|0|90,91,92,101,102,103,112,113,114",
            "Dino Site|NORMAL|0|46,57,68,69,70", "Beams|NORMAL|180|72", "Duncan|NORMAL|270|74",
            "Cathedral|NORMAL|0|96,97,98,107,108,109,118,119,120", "Cages|NORMAL|90|44", "New Trap|NORMAL|?|110",
            "Deathmite|NORMAL|0|48,49,50,51,52", "Entrance|NORMAL|?|116", "Redstone Warrior|NORMAL|0|22,23,24",
            "King Midas|NORMAL|?|88", "Fairy|NORMAL|?|26", "Altar|NORMAL|0|6,17,28,29,30", "Red Green|NORMAL|0|94",
            "Quiz|NORMAL|270|8", "Steps|NORMAL|0|4", "Hall|NORMAL|0|2", "Three Weirdos|NORMAL|90|0"),
            "1N 3N 5N 7N 25N 33N 37N 41N 55B 59N 61N 73N 75N 83N 85N 89N 93N 105E");

    private RushFloors1223() {
    }

    /** Door cell to type (the mod's DOOR_* numbers). */
    public static Map<Integer, Integer> doors(Floor f) {
        Map<Integer, Integer> out = new TreeMap<>();
        for (String d : f.doors().split(" ")) {
            out.put(Integer.parseInt(d.substring(0, d.length() - 1)), "NWBE".indexOf(d.charAt(d.length() - 1)) + 1);
        }
        return out;
    }

    private static int[] cells(String list) {
        return Arrays.stream(list.split(",")).mapToInt(Integer::parseInt).toArray();
    }

    /**
     * The mod's own snapshot of {@code f} with him in {@code here}, every wither and blood door shut but {@code open}, and
     * the rooms and doors of {@code unseen} (rooms by name, doors by cell) not on the map yet.
     */
    public static Object layout(Floor f, String here, Set<Integer> open, Set<Object> unseen) throws Exception {
        List<String> rooms = f.rooms().stream().filter(r -> !unseen.contains(r.split("\\|")[0])).toList();
        Class<?> type = Mod.cls("livemap.DungeonLayout");
        Constructor<?> make = type.getDeclaredConstructor(int.class);
        make.setAccessible(true);
        Object base = make.newInstance(rooms.size());
        int[] roomOf = (int[]) Mod.field(base, "roomOf");
        String[] names = (String[]) Mod.field(base, "names");
        Object[] entries = (Object[]) Mod.field(base, "entries");
        int[][] tiles = (int[][]) Mod.field(base, "tiles");
        int at = -1;
        for (int r = 0; r < rooms.size(); r++) {
            String[] p = rooms.get(r).split("\\|");
            Object entry = Mod.cls("roomdatabase.RoomEntry").getDeclaredConstructor().newInstance();
            Mod.setField(entry, "name", p[0]);
            Mod.setField(entry, "type", p[1]);
            names[r] = p[0];
            entries[r] = entry;
            for (int c : cells(p[3])) {
                roomOf[c] = r;
            }
            tiles[r] = Arrays.stream(cells(p[3])).filter(c -> c % 11 % 2 == 0 && c / 11 % 2 == 0).toArray();
            at = p[0].equals(here) ? r : at;
        }
        int[] doorType = (int[]) Mod.field(base, "doorType");
        boolean[] locked = (boolean[]) Mod.field(base, "doorLocked");
        doors(f).forEach((cell, t) -> {
            if (!unseen.contains(cell)) {
                doorType[cell] = t;
                locked[cell] = (t == 2 || t == 3) && !open.contains(cell);
            }
        });
        Constructor<?> with = type.getDeclaredConstructor(type, int.class);
        with.setAccessible(true);
        return with.newInstance(base, at);
    }

    /**
     * The sim's map code of {@code f}, rooms renamed by {@code swap}. The path's doors go in as plain ones: the sim makes
     * them wither doors itself. A capture has its own quarter turn, so a room is pasted at the turn its doorways fit.
     */
    public static String code(Floor f, Map<String, String> swap) {
        return code(f, swap, false);
    }

    /**
     * As above. {@code exact}: a room's rotation is what his log read, even where its capture shows no doorway there (a
     * capture only knows the doorways its own floor had open); a "?" rotation is picked by the doors.
     */
    public static String code(Floor f, Map<String, String> swap, boolean exact) {
        Map<Integer, Integer> doors = doors(f);
        String[] names = new String[f.rooms().size()];
        int[] roomOf = new int[CELLS];
        Arrays.fill(roomOf, -1);
        int[] turn = new int[CELLS];
        int[] door = new int[CELLS];
        doors.forEach((cell, t) -> door[cell] = t == 2 ? 1 : t);
        List<String> turned = new ArrayList<>();
        for (int r = 0; r < names.length; r++) {
            String[] p = f.rooms().get(r).split("\\|");
            names[r] = swap.getOrDefault(p[0], p[0]);
            Object room = Mod.staticCall("roomsim.RoomLibrary", "get", names[r]);
            if (room == null) {
                throw new AssertionError("no capture of " + names[r]);
            }
            int[] at = cells(p[3]);
            int want = Math.floorMod(Integer.parseInt(p[2].equals("?") ? "0" : p[2])
                    - (Integer) Mod.staticCall("roomsim.RoomCaptureRotation", "of", room), 360);
            int use = exact && !p[2].equals("?") ? want : -1;
            for (int k = 0; k < 4 && use < 0; k++) {
                use = fits(names[r], (want + 90 * k) % 360, at, doors.keySet()) ? (want + 90 * k) % 360 : -1;
            }
            if (use != want) {
                turned.add(names[r] + " " + want + " -> " + (use < 0 ? "no turn fits its doors" : use));
            }
            for (int c : at) {
                roomOf[c] = r;
                turn[c] = use < 0 ? want : use;
            }
        }
        System.out.println("[RushFloors1223] turned from his log's rotation: " + (turned.isEmpty() ? "none" : turned));
        try {
            Constructor<?> decoded = Mod.cls("roomsim.MapCode$Decoded").getDeclaredConstructors()[0];
            return (String) Mod.staticCall("roomsim.MapCode", "encodeDecoded", decoded.newInstance(names, roomOf, door, turn));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Whether {@code name} pasted at {@code turn} covers its tiles and has a doorway at every door of the map beside it. */
    private static boolean fits(String name, int turn, int[] at, Set<Integer> doors) {
        Object mask = Mod.staticCall("roomsim.RoomDoors", "of", name);
        if (mask == null) {
            return true;
        }
        mask = Mod.staticCall("roomsim.RoomDoors", "rotate", mask, turn);
        int x0 = Arrays.stream(at).map(c -> c % 11).min().orElse(0);
        int x1 = Arrays.stream(at).map(c -> c % 11).max().orElse(0);
        int z0 = Arrays.stream(at).map(c -> c / 11).min().orElse(0);
        int z1 = Arrays.stream(at).map(c -> c / 11).max().orElse(0);
        if ((Integer) Mod.call(mask, "tilesX") != (x1 - x0) / 2 + 1 || (Integer) Mod.call(mask, "tilesZ") != (z1 - z0) / 2 + 1) {
            return false;
        }
        Set<Integer> open = new HashSet<>();
        for (Object d : (List<?>) Mod.staticCall("roomsim.RoomDoors", "doorCells", mask, x0 / 2, z0 / 2)) {
            int[] c = (int[]) d;
            int side = c[2];
            open.add((c[1] * 2 + (side == 0 ? -1 : side == 2 ? 1 : 0)) * 11 + c[0] * 2 + (side == 1 ? 1 : side == 3 ? -1 : 0));
        }
        Set<Integer> mine = Arrays.stream(at).boxed().collect(java.util.stream.Collectors.toSet());
        for (int d : doors) {
            boolean beside = d % 11 % 2 == 1 ? mine.contains(d - 1) || mine.contains(d + 1) : mine.contains(d - 11) || mine.contains(d + 11);
            if (beside && !open.contains(d)) {
                return false;
            }
        }
        return true;
    }
}
