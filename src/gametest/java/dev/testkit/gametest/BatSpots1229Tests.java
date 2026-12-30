package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 1229-logic-bat-spots: the room data every feature reads lists each secret bat where Hypixel spawns it (spots read off bat
 * spawns in real runs, room-relative), and leaves the ones it already had right alone.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BatSpots1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-logic-bat-spots";

    /** room x y z */
    private static final String[] MOVED = {
            "Atlas 6 72 57", "Balcony 3 60 25", "Cathedral 42 78 13", "Cathedral 59 86 2", "Chambers 33 83 57",
            "Deathmite 84 96 25", "Dome 25 73 25", "Doors 48 64 16", "Flags 51 74 38", "Gravel 34 92 13", "Knight 6 75 21",
            "Lava Ravine 13 64 35", "Mage 56 84 8", "Market 8 63 47", "Mossy 77 87 9", "Pipes 122 57 18", "Pirate 17 62 46",
            "Pit 8 78 28", "Quartz Knight 27 60 16", "Rails 55 53 11", "Ritual 18 88 26", "Sarcophagus 19 71 25",
            "Slime 15 52 14", "Spikes 2 55 6", "Steps 15 76 6", "Supertall 2 73 3", "Temple 3 63 25", "Water 12 67 5",
            "Wizard 22 54 8"};
    private static final String[] KEPT = {
            "Altar 36 55 35", "Bridges 48 97 2", "Diagonal 32 72 5", "Dino Site 9 48 34", "Melon 7 76 27",
            "Spider 55 86 35", "Supertall 53 112 8", "Waterfall 70 61 3", "Waterfall 88 46 27"};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        if (Scenario.ensureRoomDatabase(ctx) == 0) {
            Scenario.skipped(NAME, "needs the room database");
            return;
        }
        List<String> wrong = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (String[] set : new String[][]{MOVED, KEPT}) {
                for (String line : set) {
                    String[] w = line.split(" ");
                    int n = w.length;
                    String room = String.join(" ", List.of(w).subList(0, n - 3));
                    String want = w[n - 3] + " " + w[n - 2] + " " + w[n - 1];
                    List<String> have = bats(room);
                    if (!have.contains(want)) {
                        out.add(room + ": want a bat at " + want + ", data has " + have);
                    }
                }
            }
            return out;
        });
        if (!wrong.isEmpty()) {
            throw new AssertionError(wrong.size() + " bat spot(s) wrong: " + String.join("; ", wrong));
        }
        System.out.println("[" + NAME + "] PASS - " + MOVED.length + " corrected and " + KEPT.length + " unchanged bat spots");
    }

    private static List<String> bats(String room) {
        Object entry = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName",
                new Class<?>[]{String.class}, new Object[]{room});
        List<String> out = new ArrayList<>();
        try {
            Object coords = entry == null ? null : field(entry, "secretCoords");
            for (Object p : coords == null ? List.of() : (List<?>) field(coords, "bat")) {
                out.add(field(p, "x") + " " + field(p, "y") + " " + field(p, "z"));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read " + room + "'s bats", e);
        }
        return out;
    }

    private static Object field(Object o, String name) throws ReflectiveOperationException {
        Field f = o.getClass().getField(name);
        return f.get(o);
    }
}
