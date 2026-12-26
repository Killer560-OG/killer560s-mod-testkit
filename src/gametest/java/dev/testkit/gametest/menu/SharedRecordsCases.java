package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1101 shared-records (mod shared-stats-1101): the profit trackers and stats live in one store shared by every instance.
 * In the real client this checks that (1) a test client's store is its own sandbox in the game folder, never his real
 * %APPDATA% one; (2) an instance's old record file is folded into the store on load, without counting a claim twice,
 * and moved out of the config folder; (3) a save merges onto what another instance wrote meanwhile instead of
 * overwriting it. Each step asserts the mod acted (entry counts, the moved file), so a pass cannot be vacuous.
 * 1222-menu-moblooks-keep: the first miniboss a game records keeps every look and miniboss of earlier games.
 */
final class SharedRecordsCases {

    private SharedRecordsCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1101-menu-shared-records", SharedRecordsCases::croesusLog);
        MenuSuite.test(s, "1222-menu-moblooks-keep", SharedRecordsCases::mobLooksKeep);
    }

    /** His sim-mob-looks.json went from 189 entries to 1 when a game recorded its first miniboss; the next ones within 10 s were never written. */
    static void mobLooksKeep(Session c) throws Exception {
        String looks = "roomsim.SimMobLooks";
        Object kind = Mod.field("shared.RecordCatalog", "SIM_MOB_LOOKS");
        Path file = c.onClient(mc -> (Path) Mod.staticCall("shared.SharedRecords", "pathOf", kind));
        Path game = c.onClient(mc -> mc.gameDirectory.toPath());
        c.check(file.toAbsolutePath().normalize().startsWith(game.toAbsolutePath().normalize()),
                "the store is this test client's own: " + file);
        JsonArray old = new JsonArray();
        for (int i = 0; i < 6; i++) {
            JsonObject o = JsonParser.parseString("{\"y\":70,\"z\":5,\"type\":\"minecraft:zombie\",\"name\":\"Old\",\"seen\":1}").getAsJsonObject();
            o.addProperty("room", "ZzOld" + i);
            o.addProperty("x", i);
            if (i < 4) {
                o.addProperty("miniboss", true);
            }
            old.add(o);
        }
        JsonObject root = new JsonObject();
        root.add("mobs", old);
        flush();
        Files.createDirectories(file.getParent());
        Files.writeString(file, root.toString(), StandardCharsets.UTF_8);

        // A game starts, meets three minibosses in a row and one in a room the file already has.
        c.onClient(mc -> {
            Mod.staticCall(looks, "resetForTest", true);
            for (String room : List.of("ZzNew0", "ZzNew1", "ZzOld0", "ZzNew2")) {
                Mod.staticCall(looks, "recordMiniboss", room, frame(room), mc.player, List.of(mc.player));
            }
            return null;
        });
        flush();
        List<String> rooms = new ArrayList<>();
        for (JsonElement e : JsonParser.parseString(Files.readString(file)).getAsJsonObject().getAsJsonArray("mobs")) {
            rooms.add(e.getAsJsonObject().get("room").getAsString() + (e.getAsJsonObject().has("miniboss") ? "*" : ""));
        }
        rooms.sort(null);
        c.check(rooms.equals(List.of("ZzNew0*", "ZzNew1*", "ZzNew2*", "ZzOld0*", "ZzOld1*", "ZzOld2*", "ZzOld3*", "ZzOld4", "ZzOld5")),
                "the file holds the six old entries and one more per new room (* miniboss): " + rooms);
        int held = c.onClient(mc -> ((java.util.Map<?, ?>) Mod.staticCall(looks, "counts")).size());
        c.check(held == 9, "the sim reads the same nine rooms: " + held);
        c.onClient(mc -> Mod.staticCall(looks, "resetForTest", false));
    }

    private static Object frame(String room) {
        try {
            return Mod.cls("autoroutes.RouteCoords$Frame").getConstructor(String.class, int.class, int.class, int.class).newInstance(room, 0, 0, 0);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void flush() {
        Mod.staticCall("shared.SharedWriter", "drain", 30000L);
    }

    static JsonObject claim(String ts, String chest, long profit) {
        JsonObject o = new JsonObject();
        o.addProperty("timestamp", ts);
        o.addProperty("account", "Testkit");
        o.addProperty("floor", "F7");
        o.addProperty("chest", chest);
        o.addProperty("source", "testkit");
        o.add("items", new JsonArray());
        o.addProperty("cost", 0);
        o.addProperty("value", profit);
        o.addProperty("profit", profit);
        return o;
    }

    static JsonObject log(JsonObject... claims) {
        JsonObject root = new JsonObject();
        root.addProperty("version", 2);
        JsonArray a = new JsonArray();
        for (JsonObject c : claims) {
            a.add(c);
        }
        root.add("entries", a);
        root.add("resets", new JsonArray());
        return root;
    }

    static void croesusLog(Session c) throws Exception {
        Object kind = Mod.field("shared.RecordCatalog", "CROESUS_LOG");
        Path shared = c.onClient(mc -> (Path) Mod.staticCall("shared.SharedRecords", "pathOf", kind));
        Path gameDir = c.onClient(mc -> mc.gameDirectory.toPath().toAbsolutePath().normalize());
        Path legacy = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-croesus-log.json"));
        c.check(shared.toAbsolutePath().normalize().startsWith(gameDir),
                "the test client's shared store is inside its game folder (" + shared + "), not the real one");

        // Another instance already wrote A and B; this instance's old file holds B (the same claim) and C.
        JsonObject a = claim("2026-11-01T10:00:00Z", "Bedrock", 1000);
        JsonObject b = claim("2026-11-01T10:05:00Z", "Obsidian", 200);
        JsonObject cc = claim("2026-11-01T10:10:00Z", "Gold", 30);
        drain();
        Files.createDirectories(shared.getParent());
        Files.writeString(shared, log(a, b).toString(), StandardCharsets.UTF_8);
        Files.createDirectories(legacy.getParent());
        Files.writeString(legacy, log(b, cc).toString(), StandardCharsets.UTF_8);

        c.onClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "load"));
        int count = (Integer) c.onClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "entryCount"));
        c.check(count == 3, "after folding the old file in, the log holds A, B, C once each: " + count + " claim(s)");
        c.check(!Files.exists(legacy), "the old file left the config folder: " + legacy);
        Path moved = gameDir.resolve("killer560smod-records-moved").resolve(gameDir.relativize(legacy.toAbsolutePath().normalize()));
        c.check(Files.exists(moved), "the old file is kept at " + moved);

        // Another instance adds D while this one runs; this one's next save must keep it.
        JsonObject onDisk = JsonParser.parseString(Files.readString(shared)).getAsJsonObject();
        onDisk.getAsJsonArray("entries").add(claim("2026-11-01T10:20:00Z", "Diamond", 4000));
        Files.writeString(shared, onDisk.toString(), StandardCharsets.UTF_8);
        c.onClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "saveView"));
        drain();
        JsonObject after = JsonParser.parseString(Files.readString(shared)).getAsJsonObject();
        List<String> chests = new ArrayList<>();
        for (JsonElement e : after.getAsJsonArray("entries")) {
            chests.add(e.getAsJsonObject().get("chest").getAsString() + "#" + e.getAsJsonObject().get("run").getAsInt());
        }
        c.check(chests.equals(List.of("Bedrock#1", "Obsidian#2", "Gold#3", "Diamond#4")),
                "a save kept the other instance's claim and numbered all in time order: " + chests);

        // Restart: what this instance reads now is all four.
        c.onClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "load"));
        int reread = (Integer) c.onClient(mc -> Mod.staticCall("croesus.CroesusProfitLog", "entryCount"));
        c.check(reread == 4, "a reload sees every instance's claims: " + reread);
    }

    static void drain() throws Exception {
        ((java.util.concurrent.ExecutorService) Mod.field("croesus.CroesusProfitLog", "WRITER")).submit(() -> { })
                .get(10, java.util.concurrent.TimeUnit.SECONDS);
    }
}
