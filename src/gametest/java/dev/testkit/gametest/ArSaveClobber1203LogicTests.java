package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1203-logic-arsave-clobber (mod arsave-clobber-1203): a save no longer overwrites changes made to the routes file (or
 * the Breaker Aura picks file) outside the game. Loads, edits room A on disk, changes room B in game and saves: the file
 * and the memory hold both; a route this game deleted stays deleted; a route the game did not touch takes the disk's.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ArSaveClobber1203LogicTests implements FabricClientGameTest {
    private static final String NAME = "1203-logic-arsave-clobber";
    private static final String PKG = "com.killer560.hub.autoroutes.";
    private static final String A = "arsave-1203-room-a";
    private static final String B = "arsave-1203-room-b";
    private static final String C = "arsave-1203-room-c";

    private static Object node(double x) throws ReflectiveOperationException {
        Class<?> t = Class.forName(PKG + "RouteNode$Type");
        return Class.forName(PKG + "RouteNode").getConstructor(t, double.class, double.class, double.class, float.class,
                float.class, int.class).newInstance(ModUnderTest.enumValue(PKG + "RouteNode$Type", "ETHERWARP"), x, 70.0, 10.0, 0f, 0f, 0);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nodes(Object route) {
        return (List<Object>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
    }

    private static Object route(Object store, String room, int count) throws ReflectiveOperationException {
        Object r = ModUnderTest.call(store, "forRoomOrCreate", new Class<?>[]{String.class}, new Object[]{room});
        for (int i = 0; i < count; i++) {
            nodes(r).add(node(i));
        }
        return r;
    }

    private static int memNodes(Object store, String room) {
        Object r = ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{room});
        return r == null ? -1 : nodes(r).size();
    }

    private static int diskNodes(JsonObject root, String room) {
        JsonObject r = root.getAsJsonObject("routes").getAsJsonObject(room);
        return r == null ? -1 : r.getAsJsonArray("nodes").size();
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                Object store = ModUnderTest.staticCall(PKG + "RouteStore", "getInstance");
                route(store, A, 2);
                route(store, B, 2);
                route(store, C, 2);
                ModUnderTest.call(store, "save", new Class<?>[]{}, new Object[]{});
                ModUnderTest.staticCall(PKG + "RouteStore", "load");
                store = ModUnderTest.staticCall(PKG + "RouteStore", "getInstance");

                // outside the game: room A gets a third node on disk, room C is removed from the file
                Path file = (Path) ModUnderTest.staticCall(PKG + "RouteStore", "routesFile");
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                JsonArray an = root.getAsJsonObject("routes").getAsJsonObject(A).getAsJsonArray("nodes");
                an.add(an.get(0).deepCopy());
                root.getAsJsonObject("routes").remove(C);
                Files.writeString(file, root.toString(), StandardCharsets.UTF_8);

                // in the game: room B gets a third node, then the game saves
                nodes(ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{B})).add(node(9));
                ModUnderTest.call(store, "save", new Class<?>[]{}, new Object[]{});

                JsonObject after = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (diskNodes(after, A) != 3 || diskNodes(after, B) != 3) {
                    problems.add("file after save: A=" + diskNodes(after, A) + " B=" + diskNodes(after, B) + " nodes, expected 3 and 3");
                }
                if (diskNodes(after, C) != -1) {
                    problems.add("room C, removed on disk, came back in the file");
                }
                if (memNodes(store, A) != 3 || memNodes(store, B) != 3 || memNodes(store, C) != -1) {
                    problems.add("memory after save: A=" + memNodes(store, A) + " B=" + memNodes(store, B) + " C=" + memNodes(store, C));
                }

                // a route this game deleted stays deleted even though the disk still holds it
                JsonObject withB = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                withB.getAsJsonObject("routes").getAsJsonObject(A).getAsJsonArray("nodes").add(node2());
                Files.writeString(file, withB.toString(), StandardCharsets.UTF_8);
                ModUnderTest.call(store, "remove", new Class<?>[]{String.class}, new Object[]{B});
                ModUnderTest.call(store, "save", new Class<?>[]{}, new Object[]{});
                JsonObject end = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                if (diskNodes(end, B) != -1 || diskNodes(end, A) != 4 || memNodes(store, A) != 4) {
                    problems.add("deleted-in-game: B=" + diskNodes(end, B) + " A(disk)=" + diskNodes(end, A) + " A(mem)=" + memNodes(store, A));
                }
            } catch (Exception | Error e) {
                problems.add("threw " + e);
            } finally {
                try {
                    Object store = ModUnderTest.staticCall(PKG + "RouteStore", "getInstance");
                    for (String room : new String[]{A, B, C}) {
                        ModUnderTest.call(store, "remove", new Class<?>[]{String.class}, new Object[]{room});
                    }
                    ModUnderTest.call(store, "save", new Class<?>[]{}, new Object[]{});
                } catch (RuntimeException ignored) {
                }
            }
        });
        // Breaker Aura picks: the same merge
        ctx.runOnClient(mc -> {
            String bp = "com.killer560.hub.dungeonextras.BreakerAuraStore";
            try {
                Object s = ModUnderTest.staticCall(bp, "getInstance");
                ModUnderTest.call(s, "addPick", new Class<?>[]{String.class}, new Object[]{"1,70,1"});
                ModUnderTest.call(s, "save", new Class<?>[]{}, new Object[]{});
                Path file = (Path) ModUnderTest.staticCall(bp, "file");
                JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
                root.getAsJsonArray("picked").add("2,70,2");
                Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
                ModUnderTest.call(s, "addPick", new Class<?>[]{String.class}, new Object[]{"3,70,3"});
                ModUnderTest.call(s, "save", new Class<?>[]{}, new Object[]{});
                String text = Files.readString(file, StandardCharsets.UTF_8);
                for (String k : new String[]{"1,70,1", "2,70,2", "3,70,3"}) {
                    if (!text.contains(k)) {
                        problems.add("breaker picks file lost " + k);
                    }
                }
                for (String k : new String[]{"1,70,1", "2,70,2", "3,70,3"}) {
                    ModUnderTest.call(s, "removePick", new Class<?>[]{String.class}, new Object[]{k});
                }
                ModUnderTest.call(s, "save", new Class<?>[]{}, new Object[]{});
            } catch (Exception | Error e) {
                problems.add("breaker threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static JsonObject node2() {
        JsonObject o = new JsonObject();
        o.addProperty("type", "ETHERWARP");
        o.addProperty("x", 5.5);
        o.addProperty("y", 70.0);
        o.addProperty("z", 10.0);
        o.addProperty("yaw", 0.0);
        o.addProperty("pitch", 0.0);
        return o;
    }
}
