package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1222-logic-* of sharedloss-1222: no save of a shared record may drop what an earlier game wrote. A store whose read is
 * queued on the shared writer built its snapshot before that read was in; the merge then took every entry the snapshot
 * lacked as removed. The mob looks (1222-menu-moblooks-keep) and the route times lost their history to it.
 */
final class SharedLoss1222Cases {
    private static final String RECORDS = "shared.SharedRecords";
    private static final String CATALOG = "shared.RecordCatalog";
    private static final String WRITER = "shared.SharedWriter";

    private SharedLoss1222Cases() {
    }

    /** A sample taken before the store's first read is in goes on top of the key's history, and no other key goes. */
    static void costSamplesEarly(LogicCase c) throws Exception {
        Object kind = Mod.field(CATALOG, "ROUTE_TIMES");
        Path file = path(kind);
        drain();
        JsonObject disk = new JsonObject();
        disk.add("ZzWalk", samples(40, 40, null));
        disk.add("ZzBat", samples(12, 12, null));
        disk.add("ZzTagged", samples(3, 3, "h1"));
        disk.add("ZzEdited", samples(3, 3, "h1"));
        write(file, disk);

        Object store = newStore(kind);
        CountDownLatch hold = holdWriter();
        Mod.call(store, "add", "ZzWalk", 7.0); // the call that queues the read
        Mod.call(store, "add", "ZzTagged", "h1", 5.0);
        Mod.call(store, "add", "ZzEdited", "h2", 5.0);
        hold.countDown();
        drain();

        JsonObject after = read(file);
        JsonObject walk = after.getAsJsonObject("ZzWalk");
        JsonArray s = walk.getAsJsonArray("s");
        c.check("a key sampled early keeps its history", walk.get("n").getAsInt() == 41 && s.size() == 40
                && s.get(39).getAsDouble() == 7.0 && s.get(0).getAsDouble() == 2.0, "n and samples in the file: " + walk);
        c.check("the memory agrees with the file", (Integer) Mod.call(store, "count", "ZzWalk") == 41
                && ((double[]) Mod.call(store, "median", "ZzWalk"))[1] == 40, "count " + Mod.call(store, "count", "ZzWalk"));
        c.check("a key not sampled stays", samples(12, 12, null).equals(after.get("ZzBat")), "in the file: " + after.get("ZzBat"));
        c.check("the same tag adds up", after.getAsJsonObject("ZzTagged").get("n").getAsInt() == 4, "in the file: " + after.get("ZzTagged"));
        c.check("another tag starts over", after.getAsJsonObject("ZzEdited").getAsJsonArray("s").size() == 1
                && "h2".equals(after.getAsJsonObject("ZzEdited").get("h").getAsString()), "in the file: " + after.get("ZzEdited"));

        Mod.call(store, "add", "ZzWalk", 8.0);
        drain();
        c.check("a later save counts one more, once", read(file).getAsJsonObject("ZzWalk").get("n").getAsInt() == 42,
                "in the file: " + read(file).get("ZzWalk"));
        c.check("a restart reads it all", (Integer) reread(kind, "ZzWalk") == 42, "count " + reread(kind, "ZzWalk"));
    }

    /** A practice or drill that ends while the record's read still waits on the writer adds to it. */
    static void practiceEarly(LogicCase c) throws Exception {
        Object practice = Mod.field(CATALOG, "SIM_DEVICE_PRACTICE");
        Object drills = Mod.field(CATALOG, "SIM_ROOM_DRILLS");
        String boss = "bosssim.BossPractice", rooms = "roomsim.SimRoomDrills";
        drain();
        write(path(practice), json("{'ss':{'bestMs':9000,'runs':12},'i4':{'bestMs':1300,'runs':15}}"));
        write(path(drills), json("{'rooms':{'ZzA':{'bestMs':30000,'lastMs':31000,'totalMs':90000,'runs':3},"
                + "'ZzB':{'bestMs':50000,'lastMs':50000,'totalMs':50000,'runs':1}}}"));
        Mod.setField(boss, "data", null);
        Mod.setField(rooms, "data", null);

        CountDownLatch hold = holdWriter();
        submit(() -> Mod.setField(boss, "data", load(practice))); // as the practice's start does
        Mod.staticCall(rooms, "preload");
        Mod.staticCall(boss, "save", "ss", 9500);
        Mod.staticCall(rooms, "save", "ZzA", 29000);
        hold.countDown();
        drain();

        JsonObject p = read(path(practice));
        c.check("the device's runs add up and its best stays", json("{'bestMs':9000,'runs':13}").equals(p.get("ss")), "in the file: " + p);
        c.check("the other device stays", json("{'bestMs':1300,'runs':15}").equals(p.get("i4")), "in the file: " + p);
        JsonObject d = read(path(drills)).getAsJsonObject("rooms");
        c.check("the room's clear adds up", json("{'bestMs':29000,'lastMs':29000,'totalMs':119000,'runs':4}").equals(d.get("ZzA")), "in the file: " + d);
        c.check("the other room stays", d.has("ZzB"), "in the file: " + d);
        c.check("the memory has it", (Integer) Mod.staticCall(boss, "pbMs", 1) == 9000 && (Long) Mod.staticCall(rooms, "averageMs", "ZzA") == 29750L,
                "best " + Mod.staticCall(boss, "pbMs", 1) + ", average " + Mod.staticCall(rooms, "averageMs", "ZzA"));

        write(path(practice), new JsonObject());
        write(path(drills), new JsonObject());
        Mod.staticCall(boss, "reloadForTest");
        Mod.staticCall(rooms, "reloadForTest");
    }

    /** The shared file itself: a file that went missing, broke or could not be read costs nothing, and a big drop leaves a copy. */
    static void sharedFileHoles(LogicCase c) throws Exception {
        Path dir = path(Mod.field(CATALOG, "CROESUS_LOG")).resolveSibling("zz-sharedloss-1222");
        Files.createDirectories(dir);
        Object looks = Mod.call(Mod.field(CATALOG, "SIM_MOB_LOOKS"), "policy");

        for (String broken : new String[]{null, "{\"mobs\": [", "[1, 2]"}) {
            Path p = dir.resolve("gone-" + (broken == null ? "file" : broken.length()) + ".json");
            write(p, mobs(10));
            Object f = file(p, looks);
            JsonObject mine = (JsonObject) Mod.call(f, "load");
            mine.getAsJsonArray("mobs").add(mob("ZzNew", 1));
            if (broken == null) {
                Files.delete(p);
            } else {
                Files.writeString(p, broken);
            }
            Mod.call(f, "save", mine);
            String how = broken == null ? "deleted" : "holding " + broken;
            c.check("a file found " + how + " at a save gets the whole record back", size(p) == 11, size(p) + " entries of 11");
            c.check("a file " + how + " is kept aside", copies(p, ".corrupt-").size() == (broken == null ? 0 : 1), copies(p, ".corrupt-").toString());
        }

        Path held = dir.resolve("held.json");
        write(held, mobs(10));
        Object h = file(held, looks);
        Mod.call(h, "load");
        JsonObject adopted;
        try (FileChannel ch = FileChannel.open(held, StandardOpenOption.WRITE); var lock = ch.lock()) {
            adopted = (JsonObject) Mod.staticCall(RECORDS, "load", h); // Windows refuses this read
        }
        if (!adopted.has("mobs")) {
            adopted.add("mobs", new JsonArray());
        }
        adopted.getAsJsonArray("mobs").add(mob("ZzNew", 1));
        Mod.call(h, "save", adopted);
        c.check("a refused read does not empty the record at the next save", size(held) == 11, size(held) + " entries of 11");

        Path shrunk = dir.resolve("shrunk.json");
        write(shrunk, mobs(10));
        Object s = file(shrunk, looks);
        Mod.call(s, "load");
        Mod.call(s, "save", mobs(9));
        c.check("dropping one entry leaves no copy", size(shrunk) == 9 && copies(shrunk, ".shrunk-").isEmpty(), copies(shrunk, ".shrunk-").toString());
        Mod.call(s, "save", mobs(1));
        List<Path> kept = copies(shrunk, ".shrunk-");
        c.check("dropping most of them keeps the old file aside", size(shrunk) == 1 && kept.size() == 1 && size(kept.get(0)) == 9, kept.toString());

        Path block = dir.resolve("block.json");
        JsonObject both = mobs(1);
        JsonObject mini = both.getAsJsonArray("mobs").get(0).getAsJsonObject().deepCopy();
        mini.addProperty("miniboss", true);
        both.getAsJsonArray("mobs").add(mini);
        write(block, both);
        Object b = file(block, looks);
        Mod.call(b, "save", Mod.call(b, "load"));
        c.check("a look and a miniboss on one block both stay", size(block) == 2, size(block) + " entries of 2");

        Path choc = dir.resolve("chocolate.json");
        write(choc, json("{'strayCount':{'RARE':5},'strayChoc':{'RARE':500}}"));
        Object ch = file(choc, Mod.call(Mod.field(CATALOG, "CHOCOLATE"), "policy"));
        Mod.call(ch, "load");
        write(choc, json("{'strayCount':{'RARE':7},'strayChoc':{'RARE':700}}")); // a second game caught two
        Mod.call(ch, "save", json("{'strayCount':{'RARE':6},'strayChoc':{'RARE':600}}"));
        c.check("stray rabbits of two games add up", json("{'strayCount':{'RARE':8},'strayChoc':{'RARE':800}}").equals(read(choc)), "in the file: " + read(choc));

        Path again = dir.resolve("again.json");
        Object a = file(again, looks);
        Mod.call(a, "importLegacy", mobs(10).toString().getBytes(StandardCharsets.UTF_8), "zz-old-instance");
        Files.delete(again);
        Mod.call(a, "importLegacy", mobs(11).toString().getBytes(StandardCharsets.UTF_8), "zz-old-instance");
        c.check("an old file folded in again after the record went missing comes whole", size(again) == 11, size(again) + " entries of 11");
    }

    /** Chocolate Factory's record is saved at most once a second by the tick; what is unsaved at the exit is written then. */
    static void chocolateExit(LogicCase c) throws Exception {
        String data = "chocolatefactory.CfData";
        Object d = Mod.staticCall(data, "get");
        @SuppressWarnings("unchecked")
        java.util.Map<String, Long> strays = (java.util.Map<String, Long>) Mod.field(d, "strayCount");
        strays.put("ZzExit", 3L);
        Mod.staticCall(data, "changed");
        Field handlers = ClientLifecycleEvents.CLIENT_STOPPING.getClass().getDeclaredField("handlers");
        handlers.setAccessible(true);
        for (Object h : (Object[]) handlers.get(ClientLifecycleEvents.CLIENT_STOPPING)) {
            if (TicksGuarded1225Cases.registered(h).getClass().getName().startsWith(Mod.ROOT + "chocolatefactory.")) { // only this feature's: the client goes on
                ((ClientLifecycleEvents.ClientStopping) h).onClientStopping(Minecraft.getInstance());
            }
        }
        drain();
        Path file = path(Mod.field(CATALOG, "CHOCOLATE"));
        JsonObject saved = Files.exists(file) ? read(file) : new JsonObject();
        c.check("an unsaved stray is written at the exit", saved.has("strayCount") && saved.getAsJsonObject("strayCount").has("ZzExit"),
                "in the file: " + saved.get("strayCount"));
        strays.remove("ZzExit");
        Mod.staticCall(data, "changed");
        Mod.staticCall(data, "save");
        drain();
    }

    // ---- helpers -----------------------------------------------------------------------------------------------------

    private static JsonObject samples(int size, int n, String tag) {
        JsonObject o = new JsonObject();
        JsonArray s = new JsonArray();
        for (int i = 1; i <= size; i++) {
            s.add((double) i);
        }
        o.add("s", s);
        o.addProperty("n", n);
        if (tag != null) {
            o.addProperty("h", tag);
        }
        return o;
    }

    private static Object newStore(Object kind) throws ReflectiveOperationException {
        return Mod.cls("autoclear.CostSamples").getConstructor(kind.getClass(), int.class, int.class).newInstance(kind, 40, 64);
    }

    private static Object reread(Object kind, String key) throws ReflectiveOperationException {
        Object store = newStore(kind);
        Mod.call(store, "reloadForTest");
        return Mod.call(store, "count", key);
    }

    private static JsonObject mob(String room, int x) {
        JsonObject o = json("{'type':'minecraft:zombie','y':70,'z':5,'seen':1}");
        o.addProperty("room", room);
        o.addProperty("x", x);
        return o;
    }

    private static JsonObject mobs(int n) {
        JsonObject root = new JsonObject();
        JsonArray a = new JsonArray();
        for (int i = 0; i < n; i++) {
            a.add(mob("ZzOld" + i, i));
        }
        root.add("mobs", a);
        return root;
    }

    private static Object file(Path p, Object policy) throws ReflectiveOperationException {
        return Mod.cls("shared.SharedFile").getConstructor(Path.class, Mod.cls("shared.JsonMerge$Policy")).newInstance(p, policy);
    }

    private static int size(Path p) throws IOException {
        JsonObject o = read(p);
        return o.has("mobs") ? o.getAsJsonArray("mobs").size() : 0;
    }

    private static List<Path> copies(Path p, String mark) throws IOException {
        try (var s = Files.list(p.getParent())) {
            return s.filter(x -> x.getFileName().toString().startsWith(p.getFileName() + mark)).toList();
        }
    }

    private static JsonObject load(Object kind) {
        return (JsonObject) Mod.staticCall(RECORDS, "load", Mod.staticCall(RECORDS, "file", kind));
    }

    private static Path path(Object kind) {
        return (Path) Mod.staticCall(RECORDS, "pathOf", kind);
    }

    private static void submit(Runnable r) {
        Mod.staticCall(WRITER, "submit", r);
    }

    /** What is queued from here on runs once the latch opens: a slow disk, or another game holding the file. */
    private static CountDownLatch holdWriter() {
        CountDownLatch hold = new CountDownLatch(1);
        submit(() -> {
            try {
                hold.await(30, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        return hold;
    }

    private static void drain() {
        Mod.staticCall(WRITER, "drain", 30000L);
    }

    private static void write(Path p, JsonObject o) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, o.toString());
    }

    private static JsonObject read(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p)).getAsJsonObject();
    }

    private static JsonObject json(String quoted) {
        return JsonParser.parseString(quoted.replace('\'', '"')).getAsJsonObject();
    }
}
