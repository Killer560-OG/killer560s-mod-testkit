package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Mod branch mapguess-learn-1226 (killer560 12-26: "reverse engineer how they build maps ... continuously be refined over
 * days, weeks, months ... know which rooms contain doorways and where"): the layout guess behind Predict Unseen Rooms.
 * <ul>
 *   <li>1226-logic-layout-rules: how floors are built. On an F7 floor with only the Entrance seen, long walks to Blood are
 *       as likely as on real floors (six rooms or more between: 22% of 974 logged floors; three or fewer: 17%), and every
 *       room its picture knows by name has that name's doorways: a straight one-tile room (Water) two facing doors, a
 *       corner one (Chains) two side by side, one with three (Banners) three.</li>
 *   <li>1226-logic-layout-learn: a floor seen whole through the live map is kept in the test client's own shared record,
 *       once, with no door missing from it; a floor with one room unopened and one seen in the sim are not; it is still
 *       there after a restart; the record holds the newest 2000; and floors kept change the guess: a set of rooms hardly any
 *       logged floor had becomes the usual one once it was seen often.</li>
 * </ul>
 */
final class LayoutLearn1226Cases {

    private static final String PL = "livemap.PredictedLayout";
    private static final String LMF = "livemap.LiveMapFeature";
    private static final String SEEN = "livemap.SeenFloors";
    private static final String LG = "livemap.predict.LayoutGuesser";
    private static final String CATALOG = "shared.RecordCatalog";
    /** One logged F7 floor: its rooms (type letter and tiles, column then row) and doors (grid cells). */
    private static final String ROOMS = "N00;N10;P20;B30;N4041;N505152;P01;N11211222;N31;P02;F32;N424353;N030405;N132314;N33;N24;"
            + "N34443545;C54;E15;T25;P55";
    private static final String DOORS = "10n30n70b01n21n72w63w14n54w94n25w16n76n47n67n58n98n29e49n9an";

    private LayoutLearn1226Cases() {
    }

    static void rules(LogicCase c) throws Exception {
        double few = 0;
        double many = 0;
        for (int col = 1; col < 5; col++) {
            for (int side = 0; side < 2; side++) {
                String[] rows = blank();
                put(rows, side * 10, 2 * col, 'E');
                put(rows, side == 0 ? 1 : 9, 2 * col, 'E');
                Object result = guess(view(rows));
                c.check("whole floors fit the lone Entrance (the guess acted)", (Integer) Mod.field(result, "samples") > 0, "none");
                float[] between = (float[]) Mod.field(result, "between");
                for (int n = 0; n < between.length; n++) {
                    few += n <= 3 ? between[n] / 8 : 0;
                    many += n >= 6 ? between[n] / 8 : 0;
                }
            }
        }
        c.note(String.format("rooms between the Entrance and Blood: 3 or fewer %.3f (real 0.165), 6 or more %.3f (real 0.217)",
                few, many));
        c.check("six rooms or more on the walk to Blood are as likely as three or fewer, as on real floors (0.22 and 0.17)",
                many >= few && many > 0.14, few + " and " + many);

        Object straight = named("Water");
        Object corner = named("Chains");
        Object three = named("Banners");
        c.check("Water, a straight room, entered from its left: the door goes on to its right for certain", near(door(straight, 14, 0), 1),
                String.valueOf(door(straight, 14, 0)));
        c.eq("... and none up or down", 0f, door(straight, 8, 1) + door(straight, 14, 1));
        c.eq("Chains, a corner room: never on to its right", 0f, door(corner, 14, 0));
        c.check("... but up or down, just one of them", near(door(corner, 8, 1) + door(corner, 14, 1), 1)
                && door(corner, 8, 1) > 0.05 && door(corner, 14, 1) > 0.05, door(corner, 8, 1) + " " + door(corner, 14, 1));
        c.check("Banners has three doorways: two more doors besides the one seen",
                near(door(three, 14, 0) + door(three, 8, 1) + door(three, 14, 1), 2), "doors " + door(three, 14, 0) + " "
                        + door(three, 8, 1) + " " + door(three, 14, 1));
    }

    static void learn(ClientGameTestContext ctx, LogicCase c) throws Exception {
        Object kind = Mod.field(CATALOG, "DUNGEON_FLOORS");
        Path file = ((Path) Mod.staticCall("shared.SharedRecords", "pathOf", kind)).toAbsolutePath().normalize();
        if (!file.startsWith(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize())) {
            throw new AssertionError("nothing was recorded: the record is outside the test client's folder, " + file);
        }
        Object config = Mod.staticCall("livemap.predict.PredictiveRoomsConfig", "getInstance");
        Object map = Mod.staticCall("livemap.LiveMapConfig", "getInstance");
        boolean wasOn = (Boolean) Mod.call(config, "isLayoutGuessRaw");
        boolean wasFunny = (Boolean) Mod.call(map, "isFunnyMapRaw");
        boolean gate = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
        Object sim = Mod.field("dungeon.SimHooks", "sim");
        String[] whole = whole();
        String[] hidden = whole.clone();
        put(hidden, 10, 10, '?');
        try {
            ctx.runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.call(map, "setFunnyMap", false);
                Mod.call(config, "setLayoutGuess", true);
                Mod.setField(PL, "testFloor", "F7");
            });
            Files.deleteIfExists(file);
            Mod.staticCall(SEEN, "reloadForTest");
            show(ctx, hidden);
            c.eq("one room not opened: the floor is not kept", 0, kept());

            Class<?> answers = Mod.cls("dungeon.SimHooks$Sim");
            Object inSim = java.lang.reflect.Proxy.newProxyInstance(answers.getClassLoader(), new Class<?>[]{answers}, (p, m, a) ->
                    m.getName().equals("isActive") ? (Object) true : java.lang.reflect.InvocationHandler.invokeDefault(p, m, a));
            Object fake = view(whole);
            c.check("the floor's text is there to keep once it is whole", text(fake) != null, "null");
            ctx.runOnClient(mc -> Mod.setField("dungeon.SimHooks", "sim", inSim));
            show(ctx, whole);
            ctx.runOnClient(mc -> Mod.setField("dungeon.SimHooks", "sim", sim));
            c.eq("a floor seen in the sim is not kept", 0, kept());

            show(ctx, hidden);
            show(ctx, whole);
            c.eq("the live map shows the whole floor: it is kept", 1, kept());
            String[] parts = (Files.isRegularFile(file) ? record(file) : "||").split("\\|", -1);
            c.eq("... its floor", "7", parts[0]);
            c.eq("... every room of it", sorted(ROOMS.split(";")), sorted(parts[1].split(";")));
            c.eq("... and every door", sorted(DOORS.replaceAll("[wbe]", "n").split("(?<=n)")), sorted(parts[2].split("(?<=n)")));
            show(ctx, hidden);
            show(ctx, whole);
            c.eq("the same floor again counts once", 1, kept());
            Mod.staticCall(SEEN, "reloadForTest");
            Mod.staticCall(SEEN, "load");
            c.eq("after a restart it is still known", 1, kept());

            JsonObject root = new JsonObject();
            JsonArray floors = new JsonArray();
            for (int i = 0; i < 2100; i++) {
                JsonObject one = new JsonObject();
                one.addProperty("f", "7|N00|" + i);
                one.addProperty("t", i);
                floors.add(one);
            }
            root.add("floors", floors);
            Mod.call(Mod.call(kind, "policy"), "finish", root);
            JsonArray left = root.getAsJsonArray("floors");
            c.eq("the record keeps the newest 2000", "2000 from 100", left.size() + " from " + left.get(0).getAsJsonObject().get("t"));

            String[] start = blank();
            put(start, 0, 4, 'E');
            put(start, 1, 4, 'E');
            // a set of big rooms only 1 of 974 logged F7 floors had, three of them of four tiles: two 1x3, two 1x4, two L, one 2x2
            String odd = "N000102;N101112;N20212223;N30313233;N404150;N424353;N04051415;";
            double before = big(start);
            Map<String, Long> often = new HashMap<>();
            for (int i = 0; i < 20000; i++) {
                often.put("7|" + odd + "P55|" + i, Long.MAX_VALUE);
            }
            Mod.staticCall("livemap.predict.LayoutModel", "learn", often);
            double after = big(start);
            c.check("a set of big rooms often seen becomes the usual one: three rooms of four tiles", after > 2.8 && before < 2.7,
                    before + " then " + after);
            c.note("rooms of four tiles expected: " + before + " then " + after);
        } finally {
            Files.deleteIfExists(file);
            Mod.staticCall(SEEN, "reloadForTest");
            Mod.staticCall("livemap.predict.LayoutModel", "learn", new HashMap<String, Long>());
            ctx.runOnClient(mc -> {
                Mod.setField("dungeon.SimHooks", "sim", sim);
                LayoutGuess1222Cases.reset();
                Mod.staticCall(PL, "testInline", (Object) null);
                Mod.staticCall(PL, "testPoll", false);
                Mod.call(config, "setLayoutGuess", wasOn);
                Mod.call(map, "setFunnyMap", wasFunny);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            });
        }
    }

    /** Puts the rows on the live map and waits for the worker to have looked at them. */
    private static void show(ClientGameTestContext ctx, String[] rows) throws Exception {
        ctx.runOnClient(mc -> {
            Mod.staticCall(LMF, "testLoadMapColors", (Object) rows);
            Mod.staticCall(PL, "testPoll", false);
        });
        Object worker = Mod.field(PL, "worker");
        ((java.util.concurrent.ExecutorService) worker).submit(() -> { }).get(30, java.util.concurrent.TimeUnit.SECONDS);
        Mod.staticCall("shared.SharedWriter", "drain", 10000L);
    }

    private static int kept() {
        Map<?, ?> floors = (Map<?, ?>) Mod.field(SEEN, "floors");
        return floors == null ? 0 : floors.size();
    }

    private static String record(Path file) throws Exception {
        JsonArray floors = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("floors");
        return floors.size() == 1 ? floors.get(0).getAsJsonObject().get("f").getAsString() : floors.size() + " floors||";
    }

    private static String sorted(String[] parts) {
        String[] out = parts.clone();
        Arrays.sort(out);
        return String.join(" ", out);
    }

    /** How many rooms of four tiles the guess expects. */
    private static double big(String[] rows) {
        double out = 0;
        for (Map.Entry<?, ?> room : ((Map<?, ?>) Mod.field(guess(view(rows)), "rooms")).entrySet()) {
            out += Long.bitCount((Long) room.getKey()) == 4 ? (Float) room.getValue() : 0;
        }
        return out;
    }

    /** An opened room at 1,2 with a wither door into a one-tile room at 2,2 known by this name. */
    private static Object named(String name) throws Exception {
        String[] rows = blank();
        put(rows, 0, 2, 'E');
        put(rows, 1, 2, 'E');
        put(rows, 2, 2, 'N');
        put(rows, 3, 2, 'W');
        put(rows, 4, 2, 'N');
        put(rows, 4, 3, 'W');
        Object v = view(rows);
        int id = (Integer) Mod.call(v, "addRoom", 0, 0, true, new int[]{14});
        ((int[]) Mod.field(v, "roomDoors"))[id] = (Integer) Mod.staticCall("livemap.predict.RoomDoorways", "of", name);
        return guess(v);
    }

    /** The chance of the door right of a tile (side 0) or below it (side 1). */
    private static float door(Object result, int tile, int side) {
        return ((float[]) Mod.field(result, "door"))[2 * tile + side];
    }

    private static boolean near(float a, float b) {
        return Math.abs(a - b) < 0.001f;
    }

    private static Object view(String[] rows) {
        return Mod.staticCall(LG + "$View", "parse", 7, rows, 3);
    }

    private static String text(Object view) {
        return (String) Mod.call(view, "text");
    }

    private static Object guess(Object view) {
        return Mod.staticCall(LG, "guess", view, (Long) Mod.call(view, "key") | 1, 2500, 20000);
    }

    private static String[] blank() {
        String[] rows = new String[11];
        for (int i = 0; i < rows.length; i++) {
            rows[i] = i % 2 == 0 ? ". . . . . ." : "           ";
        }
        return rows;
    }

    private static void put(String[] rows, int row, int col, char ch) {
        rows[row] = rows[row].substring(0, col) + ch + rows[row].substring(col + 1);
    }

    /** The logged floor as map rows, every room open. */
    private static String[] whole() {
        String[] rows = blank();
        for (String room : ROOMS.split(";")) {
            for (int i = 1; i < room.length(); i += 2) {
                int c = room.charAt(i) - '0';
                int r = room.charAt(i + 1) - '0';
                put(rows, 2 * r, 2 * c, room.charAt(0));
                for (int k = 1; k < i; k += 2) {
                    int dc = room.charAt(k) - '0' - c;
                    int dr = room.charAt(k + 1) - '0' - r;
                    if (Math.abs(dc) + Math.abs(dr) == 1) {
                        put(rows, 2 * r + dr, 2 * c + dc, '=');
                    }
                }
            }
        }
        for (int i = 0; i < DOORS.length(); i += 3) {
            char kind = DOORS.charAt(i + 2);
            put(rows, Character.digit(DOORS.charAt(i + 1), 36), Character.digit(DOORS.charAt(i), 36),
                    kind == 'n' ? 'D' : Character.toUpperCase(kind));
        }
        return rows;
    }
}
