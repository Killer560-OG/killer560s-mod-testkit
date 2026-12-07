package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1203-logic-arsave-clobber (mod arsave-clobber-1203): a save no longer overwrites changes made to the routes file, the
 * AP3 chains file or the Breaker Aura picks file outside the game. The file work runs on the shared writer thread and the
 * disk's routes reach memory a tick later. Edits room A on disk, changes room B in game and saves: file and memory hold
 * both; a route this game deleted stays deleted; a route that is RUNNING while its own file entry changes is not stopped
 * (the executor keeps its own route object, nodes intact); the same for AP3 chains and Breaker picks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ArSaveClobber1203LogicTests implements FabricClientGameTest {
    private static final String NAME = "1203-logic-arsave-clobber";
    private static final String PKG = "com.killer560.hub.autoroutes.";
    private static final String STORE = PKG + "RouteStore";
    private static final String EXEC = PKG + "RouteExecutor";
    private static final String A = "arsave-1203-room-a";
    private static final String B = "arsave-1203-room-b";
    private static final String C = "arsave-1203-room-c";
    private final List<String> problems = new ArrayList<>();
    private Object runRoute;
    private Object stopBefore;

    private static Object node(double x) throws ReflectiveOperationException {
        Class<?> t = Class.forName(PKG + "RouteNode$Type");
        return Class.forName(PKG + "RouteNode").getConstructor(t, double.class, double.class, double.class, float.class,
                float.class, int.class).newInstance(ModUnderTest.enumValue(PKG + "RouteNode$Type", "ETHERWARP"), x, 70.0, 10.0, 0f, 0f, 0);
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nodes(Object route) {
        return (List<Object>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
    }

    private static Object own(Object store, String room) {
        return ModUnderTest.call(store, "ownRoute", new Class<?>[]{String.class}, new Object[]{room});
    }

    private static Object route(Object store, String room, int count) throws ReflectiveOperationException {
        Object r = ModUnderTest.call(store, "forRoomOrCreate", new Class<?>[]{String.class}, new Object[]{room});
        for (int i = 0; i < count; i++) {
            nodes(r).add(node(i));
        }
        return r;
    }

    private static int memNodes(Object store, String room) {
        Object r = own(store, room);
        return r == null ? -1 : nodes(r).size();
    }

    private static JsonObject read(Path file) throws java.io.IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static int diskNodes(JsonObject root, String section, String key) {
        JsonObject r = root.getAsJsonObject(section).getAsJsonObject(key);
        return r == null ? -1 : r.getAsJsonArray("nodes").size();
    }

    private static void write(Path file, JsonObject root) throws java.io.IOException {
        Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
    }

    /** Waits for the writer thread, then for the client-thread step that puts the disk's entries into memory. */
    private static void flush(ClientGameTestContext ctx) {
        ModUnderTest.staticCall("com.killer560.hub.shared.SharedWriter", "drain", new Class<?>[]{long.class}, new Object[]{8000L});
        ctx.waitTicks(4);
    }

    private static Object execField(String name, Object set, boolean write) throws ReflectiveOperationException {
        Field f = Class.forName(EXEC).getDeclaredField(name);
        f.setAccessible(true);
        if (write) {
            f.set(null, set);
        }
        return f.get(null);
    }

    private void guarded(ClientGameTestContext ctx, ThrowingStep step) {
        ctx.runOnClient(mc -> {
            try {
                step.run();
            } catch (Exception | Error e) {
                problems.add("threw " + e);
            }
        });
    }

    private interface ThrowingStep {
        void run() throws Exception;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Object[] st = new Object[1];

        // ---- Auto Routes ----
        guarded(ctx, () -> {
            st[0] = ModUnderTest.staticCall(STORE, "getInstance");
            route(st[0], A, 2);
            route(st[0], B, 2);
            route(st[0], C, 2);
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            ModUnderTest.staticCall(STORE, "load");
            st[0] = ModUnderTest.staticCall(STORE, "getInstance");
            // route A is running; the executor holds its own route object
            runRoute = own(st[0], A);
            execField("route", runRoute, true);
            stopBefore = execField("stopReason", null, false);
            execField("running", true, true);
            // outside the game: room A gets a third node, room C is removed
            Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
            JsonObject root = read(file);
            JsonArray an = root.getAsJsonObject("routes").getAsJsonObject(A).getAsJsonArray("nodes");
            an.add(an.get(0).deepCopy());
            root.getAsJsonObject("routes").remove(C);
            write(file, root);
            // in the game: room B gets a third node, then the game saves
            nodes(own(st[0], B)).add(node(9));
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
            // Judged inside this client task, before a game tick: Auto Routes is off in a logic session and its tick stops
            // any running route. The writer hands the disk's routes to memory through a client task, pumped here.
            ModUnderTest.staticCall("com.killer560.hub.shared.SharedWriter", "drain", new Class<?>[]{long.class}, new Object[]{8000L});
            long until = System.nanoTime() + 5_000_000_000L;
            net.minecraft.client.Minecraft.getInstance().managedBlock(() -> memNodes(st[0], A) == 3 || System.nanoTime() > until);
            if (memNodes(st[0], A) != 3) {
                problems.add("room A's disk edit did not reach memory in 5 s (A=" + memNodes(st[0], A) + "): the running-route check tested nothing");
            }
            // the running route was not stopped: still running, the executor still holds its own route with its nodes
            if (!(Boolean) ModUnderTest.staticCall(EXEC, "isRunning") || execField("route", null, false) != runRoute
                    || nodes(runRoute).size() != 2 || !java.util.Objects.equals(execField("stopReason", null, false), stopBefore)) {
                problems.add("the running route was stopped or swapped out from under the executor");
            }
            execField("running", false, true);
            execField("route", null, true);
        });
        flush(ctx);
        guarded(ctx, () -> {
            Path file = (Path) ModUnderTest.staticCall(STORE, "routesFile");
            JsonObject after = read(file);
            if (diskNodes(after, "routes", A) != 3 || diskNodes(after, "routes", B) != 3) {
                problems.add("file after save: A=" + diskNodes(after, "routes", A) + " B=" + diskNodes(after, "routes", B) + " nodes, expected 3 and 3");
            }
            if (after.getAsJsonObject("routes").has(C)) {
                problems.add("room C, removed on disk, came back in the file");
            }
            if (memNodes(st[0], A) != 3 || memNodes(st[0], B) != 3 || memNodes(st[0], C) != -1) {
                problems.add("memory after save: A=" + memNodes(st[0], A) + " B=" + memNodes(st[0], B) + " C=" + memNodes(st[0], C));
            }
            // a route this game deletes stays deleted although the disk still holds it; A's disk edit still arrives
            JsonObject root = read(file);
            root.getAsJsonObject("routes").getAsJsonObject(A).getAsJsonArray("nodes").add(root.getAsJsonObject("routes").getAsJsonObject(A).getAsJsonArray("nodes").get(0).deepCopy());
            write(file, root);
            ModUnderTest.call(st[0], "remove", new Class<?>[]{String.class}, new Object[]{B});
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            JsonObject end = read((Path) ModUnderTest.staticCall(STORE, "routesFile"));
            if (end.getAsJsonObject("routes").has(B) || diskNodes(end, "routes", A) != 4 || memNodes(st[0], A) != 4) {
                problems.add("deleted-in-game: B in file=" + end.getAsJsonObject("routes").has(B) + " A(disk)=" + diskNodes(end, "routes", A) + " A(mem)=" + memNodes(st[0], A));
            }
            for (String room : new String[]{A, B, C}) {
                ModUnderTest.call(st[0], "remove", new Class<?>[]{String.class}, new Object[]{room});
            }
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);

        // ---- AP3 chains ----
        String ap = "com.killer560.hub.ap3.";
        String dc = "com.killer560.hub.dungeonclass.DungeonClass";
        Object[] ch = new Object[2];
        guarded(ctx, () -> {
            st[0] = ModUnderTest.staticCall(ap + "Ap3Store", "getInstance");
            Class<?> area = Class.forName(ap + "Ap3Area");
            Class<?> cls = Class.forName(dc);
            Class<?> type = Class.forName(ap + "Ap3Node$Type");
            Object boss = ModUnderTest.enumValue(ap + "Ap3Area", "BOSS");
            for (int i = 0; i < 2; i++) {
                Object c = st[0].getClass().getMethod("forAreaOrCreate", area, cls)
                        .invoke(st[0], boss, i == 0 ? null : ModUnderTest.enumValue(dc, "HEALER"));
                ch[i] = c;
                @SuppressWarnings("unchecked")
                List<Object> l = (List<Object>) c.getClass().getMethod("nodes").invoke(c);
                l.clear();
                l.add(Class.forName(ap + "Ap3Node").getConstructor(type, double.class, double.class, double.class, float.class, float.class)
                        .newInstance(ModUnderTest.enumValue(ap + "Ap3Node$Type", "STOP"), 1.0 + i, 70.0, 5.0, 0f, 0f));
            }
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            ModUnderTest.staticCall(ap + "Ap3Store", "load");
            st[0] = ModUnderTest.staticCall(ap + "Ap3Store", "getInstance");
            Path file = (Path) ModUnderTest.staticCall(ap + "Ap3Store", "file");
            JsonObject root = read(file);
            JsonArray n = root.getAsJsonObject("chains").getAsJsonObject("BOSS").getAsJsonArray("nodes");
            n.add(n.get(0).deepCopy());                    // outside the game: the class-less chain gets a second node
            write(file, root);
            Object healer = null;
            for (Object c : (List<?>) ModUnderTest.call(st[0], "chains", new Class<?>[]{}, new Object[]{})) {
                if (String.valueOf(ModUnderTest.call(c, "key", new Class<?>[]{}, new Object[]{})).equals("BOSS:HEALER")) {
                    healer = c;
                }
            }
            @SuppressWarnings("unchecked")
            List<Object> hl = (List<Object>) healer.getClass().getMethod("nodes").invoke(healer);
            hl.add(hl.get(0));                              // in the game: the healer chain gets a second node
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            Path file = (Path) ModUnderTest.staticCall(ap + "Ap3Store", "file");
            JsonObject after = read(file);
            int a = diskNodes(after, "chains", "BOSS");
            int h = diskNodes(after, "chains", "BOSS:HEALER");
            int ma = -1, mh = -1;
            for (Object c : (List<?>) ModUnderTest.call(st[0], "chains", new Class<?>[]{}, new Object[]{})) {
                String k = String.valueOf(ModUnderTest.call(c, "key", new Class<?>[]{}, new Object[]{}));
                int sz = ((List<?>) ModUnderTest.call(c, "nodes", new Class<?>[]{}, new Object[]{})).size();
                if (k.equals("BOSS")) {
                    ma = sz;
                } else if (k.equals("BOSS:HEALER")) {
                    mh = sz;
                }
            }
            if (a != 2 || h != 2 || ma != 2 || mh != 2) {
                problems.add("AP3: file BOSS=" + a + " HEALER=" + h + ", memory BOSS=" + ma + " HEALER=" + mh + ", expected 2 each");
            }
            // tidy: empty both chains out of the sandbox file
            for (Object c : (List<?>) ModUnderTest.call(st[0], "chains", new Class<?>[]{}, new Object[]{})) {
                ModUnderTest.call(st[0], "remove", new Class<?>[]{c.getClass()}, new Object[]{c});
            }
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);

        // ---- Breaker Aura picks ----
        String bp = "com.killer560.hub.dungeonextras.BreakerAuraStore";
        guarded(ctx, () -> {
            st[0] = ModUnderTest.staticCall(bp, "getInstance");
            ModUnderTest.call(st[0], "addPick", new Class<?>[]{String.class}, new Object[]{"1,70,1"});
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            Path file = (Path) ModUnderTest.staticCall(bp, "file");
            JsonObject root = read(file);
            root.getAsJsonArray("picked").add("2,70,2");
            write(file, root);
            ModUnderTest.call(st[0], "addPick", new Class<?>[]{String.class}, new Object[]{"3,70,3"});
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        guarded(ctx, () -> {
            String text = Files.readString((Path) ModUnderTest.staticCall(bp, "file"), StandardCharsets.UTF_8);
            for (String k : new String[]{"1,70,1", "2,70,2", "3,70,3"}) {
                if (!text.contains(k)) {
                    problems.add("breaker picks file lost " + k);
                }
                if (!(Boolean) ModUnderTest.call(st[0], "isPicked", new Class<?>[]{String.class}, new Object[]{k})) {
                    problems.add("breaker picks memory lost " + k);
                }
                ModUnderTest.call(st[0], "removePick", new Class<?>[]{String.class}, new Object[]{k});
            }
            ModUnderTest.call(st[0], "save", new Class<?>[]{}, new Object[]{});
        });
        flush(ctx);
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
