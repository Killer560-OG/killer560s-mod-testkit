package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1222-logic-secret-coverage-learn: what a finished route teaches SecretCoverage about a room whose listed secrets cannot
 * decide it. Every secret counts until a run ends; then the median of its last five runs, never more than the room has;
 * another route in the same room starts over; the record survives a restart. A room the data decides learns nothing, and
 * neither does a run without a route. The case refuses to run unless the record is in the test client's own folder.
 */
final class SecretCoverageLearn1222Cases {

    private static final String COV = "autoroutes.SecretCoverage";
    private static final String DATA = "roomdatabase.RoomDatabase";

    private SecretCoverageLearn1222Cases() {
    }

    static void learn(LogicCase c) throws Exception {
        Path file = ((Path) Mod.staticCall("shared.SharedRecords", "pathOf", Mod.field("shared.RecordCatalog", "COVERED_SECRETS")))
                .toAbsolutePath().normalize();
        if (!file.startsWith(FabricLoader.getInstance().getGameDir().toAbsolutePath().normalize())) {
            throw new AssertionError("nothing was recorded: the record is outside the test client's folder, " + file);
        }
        String room = "ZzLearn" + System.nanoTime();
        Object route = route(room, 3);
        c.eq("before any run every secret counts", 6, covered(room, route, 6));
        learn(room, route, 6, 4);
        c.eq("one run that gave 4 of 6", 4, covered(room, route, 6));
        c.eq("5 unfound secrets are worth 4", 4, Mod.staticCall(COV, "reachable", room, route, 6, 5));
        c.eq("2 unfound secrets stay 2", 2, Mod.staticCall(COV, "reachable", room, route, 6, 2));
        learn(room, route, 6, 5);
        learn(room, route, 6, 1);
        c.eq("runs of 4, 5 and 1: the median", 4, covered(room, route, 6));
        for (int gave : new int[]{1, 1, 5}) {
            learn(room, route, 6, gave);
        }
        c.eq("only the last five runs count (5, 1, 1, 1, 5; all six would read 3)", 1, covered(room, route, 6));
        learn(room, null, 6, 6);
        c.eq("a run without a route teaches nothing", 1, covered(room, route, 6));
        c.eq("without a route every unfound secret stays", 5, Mod.staticCall(COV, "reachable", room, null, 6, 5));

        Object edited = route(room, 4);
        c.eq("another route in the room starts over", 6, covered(room, edited, 6));
        learn(room, edited, 6, 3);
        c.eq("and learns its own", 3, covered(room, edited, 6));

        String small = room + "Small";
        learn(small, route(small, 2), 3, 7);
        c.eq("never more than the room has", 3, covered(small, route(small, 2), 3));

        String none = room + "None";
        Object bare = route(none, 2);
        for (int run = 1; run <= 3; run++) {
            learn(none, bare, 1, 0);
            c.eq("runs that counted nothing: " + run, 0, covered(none, bare, 1));
            c.eq("the next run still goes there until three did: " + run, run < 3 ? 1 : 0,
                    Mod.staticCall(COV, "worth", none, bare, 1, 1));
        }
        c.eq("nothing unfound is worth nothing", 0, Mod.staticCall(COV, "worth", none, bare, 1, 0));

        Object learned = Mod.field(COV, "LEARNED");
        Mod.call(learned, "reloadForTest");
        ((Map<?, ?>) Mod.field(COV, "CACHE")).clear();
        c.check("the record is in its file", Files.readString(file).contains(room), file.toString());
        c.eq("after a restart the route still reads what it learned", 3, covered(room, edited, 6));

        // Two chests listed, one within reach of the route's first node: the data says 1 of 2, whatever a run counted.
        String known = room + "Known";
        Object byName = Mod.field(DATA, "byName");
        try {
            Map<Object, Object> rooms = byName == null ? new HashMap<>() : new HashMap<>((Map<?, ?>) byName);
            rooms.put(known, twoChests(known));
            Mod.setField(DATA, "byName", rooms);
            Object there = route(known, 1);
            c.eq("the data decides: one of its two chests is in reach", 1, covered(known, there, 2));
            learn(known, there, 2, 2);
            c.eq("a run that counted both teaches nothing", 1, covered(known, there, 2));
            c.eq("and leaves no record", 0, Mod.call(learned, "count", known));
            Object node = ((List<?>) Mod.call(there, "nodes")).get(0);
            Mod.setField(node, "hasLanding", true);
            Mod.setField(node, "landingX", 200.5);
            Mod.setField(node, "landingY", 70.0);
            Mod.setField(node, "landingZ", 10.5);
            c.eq("a landing saved beside the far chest counts at once", 2, covered(known, there, 2));
        } finally {
            Mod.setField(DATA, "byName", byName);
        }
    }

    private static int covered(String room, Object route, int total) {
        return (Integer) Mod.staticCall(COV, "covered", room, route, total);
    }

    private static void learn(String room, Object route, int total, int counted) {
        Mod.staticCall(COV, "learn", room, route, total, counted);
    }

    /** A route of {@code nodes} nodes with no secret waits, 40 blocks apart from (10.5, 70, 10.5). */
    @SuppressWarnings("unchecked")
    private static Object route(String room, int nodes) throws ReflectiveOperationException {
        Object r = Mod.cls("autoroutes.Route").getConstructor(String.class).newInstance(room);
        List<Object> list = (List<Object>) Mod.call(r, "nodes");
        for (int i = 0; i < nodes; i++) {
            Object n = Mod.cls("autoroutes.RouteNode").getConstructor().newInstance();
            Mod.setField(n, "x", 10.5 + 40 * i);
            Mod.setField(n, "y", 70.0);
            Mod.setField(n, "z", 10.5);
            list.add(n);
        }
        return r;
    }

    private static Object twoChests(String name) throws ReflectiveOperationException {
        Object entry = make("roomdatabase.RoomEntry");
        Mod.setField(entry, "name", name);
        Object coords = make("roomdatabase.RoomEntry$SecretCoords");
        Object near = make("roomdatabase.RoomEntry$Pos");
        Object far = make("roomdatabase.RoomEntry$Pos");
        for (Object p : List.of(near, far)) {
            Mod.setField(p, "x", p == near ? 10 : 200);
            Mod.setField(p, "y", 70);
            Mod.setField(p, "z", 10);
        }
        Mod.setField(coords, "chest", List.of(near, far));
        Mod.setField(entry, "secretCoords", coords);
        return entry;
    }

    private static Object make(String cls) throws ReflectiveOperationException {
        return Mod.cls(cls).getConstructor().newInstance();
    }
}
