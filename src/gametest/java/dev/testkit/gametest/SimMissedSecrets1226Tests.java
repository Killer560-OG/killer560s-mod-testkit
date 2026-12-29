package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * missedsecrets-1226: Dungeon Autopilot's "Pick Up Missed Secrets" in Archway with killer560's own route, which never
 * goes near the item secret. On: it is taken. Off: no step toward it. Fallen: the item lands 4 blocks aside and is
 * followed.
 */
public class SimMissedSecrets1226Tests implements FabricClientGameTest {

    static final String ON = "1226-sim-missed-archway";
    static final String OFF = "1226-sim-missed-off";

    static final String DEAR = "1226-sim-missed-dear";
    /** Bridges with his route, which skips the far chest (rel 41,52,21): left until nothing else is, then fetched. */
    static final String BRIDGES = "1227-sim-missed-bridges";
    /** clear-end-greenroom-1227: the Autopilot card on; the held chest first, then the green room, no turning back. */
    private static final String GREEN = "1227-sim-greenroom-chest";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    static final String RESTART = "1227-sim-missed-restart";
    static final String PLAN = "1226-logic-missed-planner";
    /** inv-full-route-1228: ON with no room in his inventory: the item is left at once, not waited out twice. */
    static final String FULL = "1228-sim-missed-full";
    private static final String PLANNER = "com.killer560.hub.autosecret.AutopilotPlanner";

    /**
     * Seeded floors, planned with and without the missed secrets as extra go-backs: the chosen tour never gets slower,
     * and on some floors it takes one. Times in seconds, the rooms on a plane.
     */
    private static void planner(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                Class<?> travelType = cls(PLANNER + "$Travel");
                int used = 0;
                double saved = 0;
                for (int seed = 0; seed < 60; seed++) {
                    java.util.Random rnd = new java.util.Random(seed);
                    Map<String, double[]> at = new java.util.HashMap<>();
                    for (int i = 0; i < 9; i++) {
                        at.put("R" + i, new double[]{rnd.nextDouble() * 6, rnd.nextDouble() * 6});
                    }
                    Object travel = java.lang.reflect.Proxy.newProxyInstance(travelType.getClassLoader(),
                            new Class<?>[]{travelType}, (proxy, method, a) -> switch (method.getName()) {
                                case "fromHere" -> Math.hypot(at.get((String) a[0])[0], at.get((String) a[0])[1]);
                                case "between" -> Math.hypot(at.get((String) a[0])[0] - at.get((String) a[1])[0],
                                        at.get((String) a[0])[1] - at.get((String) a[1])[1]);
                                default -> null;
                            });
                    List<Object> routes = new ArrayList<>();
                    double total = 0;
                    for (int i = 0; i < 5; i++) {
                        double gain = 1 + rnd.nextInt(3);
                        total += gain;
                        routes.add(cand("R" + i, gain, ((double[]) at.get("R" + i)), 1 + rnd.nextDouble() * 5, false));
                    }
                    List<Object> with = new ArrayList<>(routes);
                    for (int i = 5; i < 8; i++) {
                        with.add(ModUnderTest.call(cand("R" + i, 1, at.get("R" + i), 2.0, true), "onOwnPath",
                                new Class<?>[0], new Object[0]));
                    }
                    double need = Math.ceil(total * 0.7);
                    double[] off = tour(routes, travel, need);
                    double[] on = tour(with, travel, need);
                    if (on[1] + 1e-9 < need) {
                        problems.add("floor " + seed + ": with the extras the tour covers " + on[1] + " of " + need);
                    } else if (on[0] > off[0] + 0.01) {
                        problems.add("floor " + seed + ": " + off[0] + " s without, " + on[0] + " s with");
                    }
                    used += on[2] > 0 ? 1 : 0;
                    saved += off[0] - on[0];
                }
                System.out.println("[" + PLAN + "] 60 floors: a missed secret in the tour on " + used + ", "
                        + Math.round(saved * 10) / 10.0 + " s saved in all");
                if (used == 0) {
                    problems.add("no floor's tour took a missed secret - nothing tested");
                }
            } catch (ReflectiveOperationException e) {
                problems.add(e.toString());
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + PLAN + "] FAIL - " + problems);
            throw new AssertionError(problems.size() + " problem(s): " + problems.get(0));
        }
        System.out.println("[" + PLAN + "] PASS");
    }

    private static Class<?> cls(String name) throws ClassNotFoundException {
        return Class.forName(name, true, SimMissedSecrets1226Tests.class.getClassLoader());
    }

    private static Object cand(String room, double gain, double[] pos, double work, boolean goBack)
            throws ReflectiveOperationException {
        return cls(PLANNER + "$Candidate").getConstructor(cls(PLANNER + "$Kind"), String.class, double.class,
                double.class, boolean.class, int.class, boolean.class).newInstance(
                ModUnderTest.enumValue(PLANNER + "$Kind", "SECRET"), room, gain, Math.hypot(pos[0], pos[1]) + work,
                false, -1, goBack);
    }

    /** {seconds of the chosen tour, secret score it covers, go-backs in it}. */
    private static double[] tour(List<Object> cands, Object travel, double need) throws ReflectiveOperationException {
        Object choice = ModUnderTest.staticCall(PLANNER, "chooseFastest", new Class<?>[]{boolean.class, List.class,
                cls(PLANNER + "$Travel"), double.class, boolean.class, long.class},
                new Object[]{false, cands, travel, need, false, 50_000_000L});
        List<?> picks = (List<?>) get(choice, "tour");
        double seconds = 0;
        double score = 0;
        int back = 0;
        String prev = null;
        for (Object k : picks) {
            String room = (String) get(k, "room");
            var from = cls(PLANNER + "$Travel").getMethod("fromHere", String.class);
            var between = cls(PLANNER + "$Travel").getMethod("between", String.class, String.class);
            double here = (double) from.invoke(travel, room);
            seconds += (prev == null ? here : (double) between.invoke(travel, prev, room))
                    + (double) get(k, "seconds") - here;
            score += (double) get(k, "gain");
            back += (boolean) get(k, "goBack") ? 1 : 0;
            prev = room;
        }
        return new double[]{seconds, score, back};
    }

    private static Object get(Object o, String name) {
        return ModUnderTest.call(o, name, new Class<?>[0], new Object[0]);
    }

    /** What the route left is still recorded after a restart (a re-read of the file) and starts over for an edited route. */
    private static String record() {
        Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.MissedSecrets", "store");
        Object route = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance");
        route = ModUnderTest.call(route, "forRoom", new Class<?>[]{String.class}, new Object[]{"Archway"});
        String key = "Archway|item 10,85,27";
        ModUnderTest.call(store, "reloadForTest", new Class<?>[0], new Object[0]);
        Object tag = ModUnderTest.call(store, "tag", new Class<?>[]{String.class}, new Object[]{key});
        double[] m = (double[]) ModUnderTest.call(store, "median", new Class<?>[]{String.class}, new Object[]{key});
        Object hash = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteTimes", "hash",
                new Class<?>[]{route.getClass()}, new Object[]{route});
        if (m == null || !hash.equals(tag) || m[2] >= 0.5) {
            return "no record that the route leaves the item after a re-read (tag " + tag + ", route " + hash + ")";
        }
        ModUnderTest.call(store, "add", new Class<?>[]{String.class, String.class, double.class},
                new Object[]{key, "edited route", 1.0});
        m = (double[]) ModUnderTest.call(store, "median", new Class<?>[]{String.class}, new Object[]{key});
        System.out.println("[" + ON + "] record kept over a re-read; after a route edit it holds " + m[1] + " sample(s)");
        return m[1] == 1 ? null : "an edited route kept the old samples";
    }
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    /** His Archway route (autoroutes.json, 12-26). */
    private static final String HIS_ROUTE = "{\"nodes\":[{\"type\":\"DUNGEON_BREAKER\",\"x\":4.5,\"y\":69.0,\"z\":13.5,\"yaw\":178.220993,\"pitch\":7.490318,\"at\":0,\"start\":true,\"blocks\":[\"4 70 12\",\"4 70 11\",\"4 70 10\",\"4 70 9\",\"3 70 10\",\"3 70 11\",\"3 69 10\",\"4 69 9\",\"4 69 10\",\"3 69 11\",\"4 69 11\",\"4 69 12\"]},{\"type\":\"PATH\",\"x\":3.5,\"y\":69.0,\"z\":2.5,\"yaw\":-3.429277,\"pitch\":-1.634248,\"at\":0,\"pair\":1,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1,\"planFrom\":\"3.500000 69.000000 2.500000\",\"planTo\":\"54.500000 90.000000 13.500000\",\"planBreakers\":950766592,\"hops\":[\"3.500000 69.000000 2.500000 -4.085617 6.604100 4 68 13 4.500000 69.050000 13.500000\",\"4.500000 69.050000 13.500000 -73.446884 4.112017 22 68 18 22.500000 69.050000 18.500000\",\"22.500000 69.050000 18.500000 -91.909149 4.476547 52 67 17 52.500000 68.050000 17.500000\",\"52.500000 68.050000 17.500000 -109.281891 -78.298286 55 82 16 55.500000 83.050000 16.500000\",\"55.500000 83.050000 16.500000 161.565048 -60.764473 54 89 13 54.500000 90.050000 13.500000\"]},{\"type\":\"ETHERWARP\",\"x\":54.5,\"y\":90.0,\"z\":13.5,\"yaw\":21.668945,\"pitch\":48.872799,\"at\":0,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1,\"landing\":\"51.500000 83.050000 20.500000\",\"placeEye\":\"54.500000 91.270000 13.500000\"},{\"type\":\"BOOM\",\"x\":51.5,\"y\":83.0,\"z\":20.5,\"yaw\":23.027927,\"pitch\":90.0,\"at\":0},{\"type\":\"CRYPT\",\"x\":51.5,\"y\":83.0,\"z\":20.5,\"yaw\":23.027927,\"pitch\":90.0,\"at\":0,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":2},{\"type\":\"ETHERWARP\",\"x\":4.5,\"y\":69.0,\"z\":13.5,\"yaw\":172.703125,\"pitch\":6.277331,\"at\":0,\"landing\":\"3.500000 69.050000 2.500000\",\"placeEye\":\"4.500000 70.270000 13.500000\"},{\"type\":\"PATH\",\"x\":54.5,\"y\":90.0,\"z\":13.5,\"yaw\":-62.185181,\"pitch\":61.526035,\"at\":0,\"pair\":1,\"pairEnd\":true}],\"pathNote\":\"recorded movement - edit the nodes above, not this\",\"path\":\"\"}";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        if (!Scenario.skip(PLAN) && dev.testkit.gametest.mod.Mod.isCheat()) {
            try {
                planner(ctx);
            } catch (AssertionError e) {
                first = e;
            }
        }
        for (String name : new String[]{ON, OFF, DEAR, BRIDGES, RESTART, GREEN, FULL}) {
            try {
                one(ctx, name);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Dungeon Autopilot is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", true);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            if (BRIDGES.equals(name) || RESTART.equals(name) || GREEN.equals(name)) {
                // Not buildFloor: two rooms never reach the floor graph size it waits for.
                SimPlannerGapsTests.pasteFloor(ctx, name, ctx.computeOnClient(mc -> bridgesFloor()));
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                        new Class<?>[]{net.minecraft.client.Minecraft.class, BlockPos.class},
                        new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
                ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning"), 400);
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                        "setInteractiveMapEnabled", true));
                ctx.waitTicks(200);
                bridges(ctx, name, failures);
            } else {
                SimPlannerGapsTests.buildFloor(ctx, name, SimPlannerGapsTests.GAPS_FLOOR_CODE);
                body(ctx, name, failures);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            String before = routesBefore;
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"test over", true});
                switchOn(false);
                try {
                    if (before == null) {
                        java.nio.file.Files.deleteIfExists(routesFile);
                    } else {
                        java.nio.file.Files.writeString(routesFile, before);
                    }
                } catch (java.io.IOException ignored) {
                    // cleanup must not replace the verdict
                }
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "reload");
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall(SIM_STATE, "leave");
                mc.execute(() -> {
                    if (mc.level != null) {
                        mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                        mc.disconnectWithSavingScreen();
                    }
                });
            });
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() -> dev.testkit.compat.McCompat.setScreen(mc,
                    new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** False on a jar without the switch, which the on cases then fail on by behavior. */
    private static boolean switchOn(boolean v) {
        try {
            ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setMissedSecrets", v);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The entrance and Bridges (two cells long) behind one door. */
    private static String bridgesFloor() {
        int[] room = new int[121];
        java.util.Arrays.fill(room, -1);
        room[0] = 0;
        room[2] = 1;
        room[3] = 1;
        room[4] = 1;
        int[] door = new int[121];
        door[1] = 1;
        try {
            Class<?> decoded = cls("com.killer560.hub.roomsim.MapCode$Decoded");
            Object d = decoded.getConstructor(String[].class, int[].class, int[].class, int[].class)
                    .newInstance(new String[]{"Entrance", "Bridges"}, room, door, new int[121]);
            return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                    new Class<?>[]{decoded}, new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** His Bridges route (autoroutes.json, 12-27). */
    private static final String BRIDGES_ROUTE_1227 = "{\"nodes\":[{\"type\":\"ETHERWARP\",\"x\":55.5,\"y\":59.0,\"z\":28.5,\"yaw\":172.139282,\"pitch\":15.579375,\"at\":0,\"start\":true,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1,\"landing\":\"54.500000 58.050000 20.500000\"},{\"type\":\"DUNGEON_BREAKER\",\"x\":54.5,\"y\":58.0,\"z\":20.5,\"yaw\":168.061768,\"pitch\":58.937447,\"at\":0,\"blocks\":[\"54 57 19\",\"53 56 19\",\"53 57 19\",\"54 56 19\",\"53 56 18\",\"53 55 19\",\"53 55 18\",\"54 55 19\"]},{\"type\":\"ETHERWARP\",\"x\":52.5,\"y\":52.0,\"z\":16.5,\"yaw\":-20.968414,\"pitch\":-50.136463,\"at\":0,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":2,\"landing\":\"53.500000 58.050000 20.500000\"},{\"type\":\"PATH\",\"x\":53.5,\"y\":58.0,\"z\":20.5,\"yaw\":36.497559,\"pitch\":11.794393,\"at\":0,\"pair\":1,\"planFrom\":\"53.500000 58.000000 20.500000\",\"planTo\":\"5.500000 81.000000 16.500000\",\"planBreakers\":105664870,\"hops\":[\"53.500000 58.000000 20.500000 56.309933 19.827028 50 57 22 50.500000 58.050000 22.500000\",\"50.500000 58.050000 22.500000 84.697182 -49.313145 43 68 23 43.500000 69.050000 23.500000\",\"43.500000 69.050000 23.500000 111.501434 -52.739239 30 88 18 30.500000 89.050000 18.500000\",\"30.500000 89.050000 18.500000 94.573921 20.445904 5 80 16 5.500000 81.050000 16.500000\"]},{\"type\":\"PATH\",\"x\":5.5,\"y\":81.0,\"z\":16.5,\"yaw\":-98.815849,\"pitch\":22.277227,\"at\":0,\"pair\":1,\"pairEnd\":true},{\"type\":\"PATH\",\"x\":5.5,\"y\":81.0,\"z\":16.5,\"yaw\":-96.874557,\"pitch\":-14.80362,\"at\":0,\"pair\":2,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1,\"planFrom\":\"5.500000 81.000000 16.500000\",\"planTo\":\"46.500000 93.000000 4.500000\",\"planBreakers\":105664870,\"hops\":[\"5.500000 81.000000 16.500000 -92.489555 -3.355996 51 84 14 51.500000 85.050000 14.500000\",\"51.500000 85.050000 14.500000 154.472961 -28.041466 46 92 4 46.500000 93.050000 4.500000\"]},{\"type\":\"PATH\",\"x\":46.5,\"y\":93.0,\"z\":4.5,\"yaw\":175.308746,\"pitch\":-57.579319,\"at\":0,\"pair\":2,\"pairEnd\":true},{\"type\":\"DUNGEON_BREAKER\",\"x\":46.5,\"y\":93.0,\"z\":4.5,\"yaw\":-37.211945,\"pitch\":83.593491,\"at\":0,\"blocks\":[\"46 92 5\"]},{\"type\":\"BAT\",\"x\":46.5,\"y\":93.0,\"z\":4.5,\"yaw\":-12.427582,\"pitch\":90.0,\"at\":0,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1},{\"type\":\"PATH\",\"x\":46.5,\"y\":93.0,\"z\":4.5,\"yaw\":-13.915924,\"pitch\":69.162292,\"at\":0,\"pair\":3,\"planFrom\":\"46.500000 93.000000 4.500000\",\"planTo\":\"51.500000 81.000000 16.500000\",\"planBreakers\":-1019348623,\"hops\":[\"46.500000 93.000000 4.500000 -18.434948 64.567490 48 80 10 48.500000 81.050000 10.500000\",\"48.500000 81.050000 10.500000 -24.304550 11.224161 51 80 16 51.500000 81.050000 16.500000\"]},{\"type\":\"PATH\",\"x\":51.5,\"y\":81.0,\"z\":16.5,\"yaw\":-93.127716,\"pitch\":83.464195,\"at\":0,\"pair\":3,\"pairEnd\":true},{\"type\":\"DUNGEON_BREAKER\",\"x\":51.5,\"y\":81.0,\"z\":16.5,\"yaw\":-88.856384,\"pitch\":19.591917,\"at\":0,\"blocks\":[\"52 82 16\",\"52 81 16\",\"53 82 16\",\"53 81 16\",\"54 82 16\",\"55 81 16\",\"55 82 16\",\"54 81 16\"]},{\"type\":\"ETHERWARP\",\"x\":51.5,\"y\":81.0,\"z\":16.5,\"yaw\":-89.31015,\"pitch\":19.332996,\"at\":0,\"landing\":\"55.500000 81.050000 16.500000\"},{\"type\":\"ETHERWARP\",\"x\":55.5,\"y\":81.0,\"z\":16.5,\"yaw\":89.881683,\"pitch\":12.214493,\"at\":0,\"awaitEnabled\":true,\"await\":\"SECRET\",\"amount\":1,\"landing\":\"49.500000 81.050000 16.500000\"},{\"type\":\"PATH\",\"x\":54.5,\"y\":58.0,\"z\":20.5,\"yaw\":161.977875,\"pitch\":82.97905,\"at\":0,\"pair\":4,\"planFrom\":\"54.500000 58.000000 20.500000\",\"planTo\":\"52.500000 52.000000 16.500000\",\"planBreakers\":-1128850443,\"hops\":[\"54.500000 58.000000 20.500000 155.308441 56.740917 52 51 16 52.500000 52.050000 16.500000\"]},{\"type\":\"PATH\",\"x\":52.5,\"y\":52.0,\"z\":16.5,\"yaw\":147.935181,\"pitch\":75.92527,\"at\":0,\"pair\":4,\"pairEnd\":true}],\"pathNote\":\"recorded movement - edit the nodes above, not this\",\"path\":\"\"}";

    /**
     * The sim rolls one of Bridges' two secret chests as the floor's mimic. On the one node #6 waits for, with no Kill
     * Mimic, the wait lets go, the node counts as missed and the route is run again: not what these cases are about.
     */
    private static void noMimic(ClientGameTestContext ctx, String name) {
        String sim = "com.killer560.hub.roomsim.SimMimic";
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            BlockPos at = (BlockPos) ModUnderTest.staticCall(sim, "chosen");
            if (at == null) {
                return;
            }
            System.out.println("[" + name + "] the sim's mimic at " + at.toShortString() + " is made a plain chest");
            dev.testkit.gametest.mod.Mod.setField(sim, "mimic", null);
            @SuppressWarnings("unchecked")
            var pending = (Map<BlockPos, BlockState>) dev.testkit.gametest.mod.Mod.field(
                    "com.killer560.hub.roomsim.SimSecretItems", "PENDING_CHESTS");
            pending.computeIfPresent(at, (p, s) -> plain(s));
            var level = mc.getSingleplayerServer().overworld();
            if (level.getBlockState(at).is(Blocks.TRAPPED_CHEST)) {
                level.setBlockAndUpdate(at, plain(level.getBlockState(at)));
            }
        }));
        ctx.waitTicks(5);
    }

    private static BlockState plain(BlockState chest) {
        return chest.is(Blocks.TRAPPED_CHEST)
                ? Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, chest.getValue(ChestBlock.FACING)) : chest;
    }

    private static Object bridgesRoom() {
        for (Object r : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "rooms")) {
            if ("Bridges".equals(get(r, "name"))) {
                return r;
            }
        }
        return null;
    }

    private static BlockPos real(ClientGameTestContext ctx, BlockPos rel) {
        return ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
            return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock",
                    new Class<?>[]{frame.getClass(), BlockPos.class}, new Object[]{frame, rel});
        });
    }

    private static boolean opened(ClientGameTestContext ctx, BlockPos chest) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.cheatutils.SecretAuraFeature", "isDone", new Class<?>[]{BlockPos.class},
                new Object[]{chest}));
    }

    /** Starts the Autopilot and runs it until {@code done} (on the client) or it stops; the log since. */
    private static List<String> run(ClientGameTestContext ctx, String name, int ticks,
                                    java.util.function.Predicate<List<String>> done, List<String> failures) {
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return List.of();
        }
        for (int t = 0; t < ticks; t++) {
            ctx.waitTicks(1);
            if (t % 20 == 19 && done.test(LogTap.since(mark))) {
                break;
            }
            if (!(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[MissedSecrets]") || l.contains("[AutoSecret]")) {
                System.out.println("[" + name + "]   " + l.substring(0, Math.min(230, l.length())));
            }
        }
        return log;
    }

    private static void bridges(ClientGameTestContext ctx, String name, List<String> failures) {
        SimAutopilotTests.writeRoutes(ctx,
                Map.of("Bridges", JsonParser.parseString(BRIDGES_ROUTE_1227).getAsJsonObject()));
        noMimic(ctx, name);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                String[] ids = {"ASPECT_OF_THE_VOID", "SUPERBOOM_TNT", "DUNGEONBREAKER", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
            });
        });
        ctx.waitTicks(10);
        SimAutopilotTests.Status status = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Bridges")) {
                status = s;
            }
        }
        BlockPos stand = status == null ? null : SimAutopilotTests.standOf(ctx, status);
        if (stand == null || !SimPlannerGapsTests.place(ctx, new Vec3(stand.getX() + 0.5, stand.getY() + 1.0,
                stand.getZ() + 0.5))) {
            failures.add("Bridges is not on the floor, or he cannot be put in it - not a reproduction");
            return;
        }
        ctx.waitTicks(20);
        BlockPos chest = real(ctx, new BlockPos(41, 52, 21));
        System.out.println("[" + name + "] the skipped chest is at " + chest.toShortString());
        boolean restart = RESTART.equals(name);
        ctx.runOnClient(mc -> switchOn(!restart));
        SimAutopilotTests.setMode(ctx, "SOLO", false);
        if (GREEN.equals(name)) {
            greenRoom(ctx, name, chest, failures);
            return;
        }
        List<String> log = run(ctx, name, 2400, l -> l.stream().anyMatch(x -> x.contains("route Bridges finished"))
                && (restart || l.stream().anyMatch(x -> x.contains("[MissedSecrets] Bridges: chest 41,52,21 taken"))), failures);
        if (log.stream().noneMatch(l -> l.contains("route Bridges finished"))) {
            failures.add("his Bridges route did not run to its end - not a reproduction");
            return;
        }
        if (restart) {
            ctx.waitTicks(80);   // the route's outcome is recorded 2 s after it ends
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"restart", true}));
            if (opened(ctx, chest)) {
                failures.add("switched off, the chest the route skips was opened");
                return;
            }
            if (log.stream().anyMatch(l -> l.contains("for chest 41,52,21") || l.contains("chest held for last"))) {
                failures.add("switched off, a trip to the chest was made");
            }
            String off = ctx.computeOnClient(mc -> goBack());
            if (off != null) {
                failures.add("switched off, it would still go back for the chest no node has (" + off + ")");
            }
            ctx.runOnClient(mc -> switchOn(true));
            String on = ctx.computeOnClient(mc -> goBack());
            System.out.println("[" + name + "] go-back with the switch off: " + off + ", on: " + on);
            if (on != null) {
                failures.add("switched on, the chest is weighed as a go-back before nothing else is left: " + on);
            }
            ctx.waitTicks(20);
            log = run(ctx, name, 2400, l -> l.stream().anyMatch(x -> x.contains("chest 41,52,21 taken")), failures);
            if (log.stream().anyMatch(l -> l.contains("route Bridges started"))) {
                failures.add("restarted, it ran the whole route again for the one chest");
            }
        }
        ctx.waitTicks(10);
        int held = first(log, "chest held for last"), trip = first(log, "for chest 41,52,21");
        if (held < 0 || trip < held) {
            failures.add("the far chest was not left for last (held-for-last line " + held + ", first trip line " + trip + ")");
        }
        if (!opened(ctx, chest) || log.stream().noneMatch(l -> l.contains("[MissedSecrets] Bridges: chest 41,52,21 taken"))) {
            failures.add("the chest the route skips was not opened");
        }
    }

    private static void greenRoom(ClientGameTestContext ctx, String name, BlockPos chest, List<String> failures) {
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            ModUnderTest.set(as, "setBloodFirst", false);
        });
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        for (int t = 0; t < 2400; t++) {
            ctx.waitTicks(1);
            if (t % 20 == 19 && first(LogTap.since(mark), "end trip is over") >= 0) {
                break;
            }
        }
        ctx.waitTicks(80);
        List<String> log = LogTap.since(mark);
        int taken = first(log, "[MissedSecrets] Bridges: chest 41,52,21 taken"), go = first(log, "the run is over (");
        if (taken < 0 || !opened(ctx, chest)) {
            failures.add("the held chest was not taken - not a reproduction");
        }
        if (go < 0 || go < taken) {
            failures.add("the green room trip did not start after the chest (chest line " + taken + ", trip line " + go + ")");
        } else if (log.subList(go, log.size()).stream().anyMatch(l -> l.contains("[MissedSecrets] Bridges:") // a trip line; the route outcome record is not one
                || l.contains("back to Bridges") || l.contains("target Bridges"))) {
            failures.add("he turned back toward the chest after setting off for the green room");
        }
        String here = SimTrapRoutes1121Tests.liveRoomName(ctx);
        if (!"Entrance".equals(here) || first(log, "in the green room") < 0) {
            failures.add("he ended in " + here + ", not the green room");
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false}));
        System.out.println("[" + name + "] chest line " + taken + ", green room trip line " + go + ", ended in " + here);
    }

    private static int first(List<String> log, String part) {
        for (int i = 0; i < log.size(); i++) {
            if (log.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
    }

    /** What a sweep from 300 would go back to Bridges for, or null. */
    private static String goBack() {
        String score = "com.killer560.hub.autosecret.AutopilotScore";
        dev.testkit.gametest.mod.Mod.staticCall(score, "setSweep", true);
        dev.testkit.gametest.mod.Mod.setField(AS, "pilot", true);
        try {
            Object room = bridgesRoom();
            Object gb = room == null ? "no Bridges on the map" : dev.testkit.gametest.mod.Mod.staticCall(AS, "goBackNodes", room);
            return gb == null ? null : gb instanceof String t ? t
                    : get(gb, "missing") + " secret(s), " + ((List<?>) get(gb, "nodes")).size() + " node(s)";
        } finally {
            dev.testkit.gametest.mod.Mod.staticCall(score, "setSweep", false);
            dev.testkit.gametest.mod.Mod.setField(AS, "pilot", false);
        }
    }

    private static void body(ClientGameTestContext ctx, String name, List<String> failures) {
        JsonObject route = JsonParser.parseString(HIS_ROUTE).getAsJsonObject();
        SimAutopilotTests.writeRoutes(ctx, Map.of("Archway", route));
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                String[] ids = {"ASPECT_OF_THE_VOID", "DUNGEONBREAKER", "SUPERBOOM_TNT", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
            });
        });
        ctx.waitTicks(10);
        if (FULL.equals(name)) {
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                    for (int i = 0; i < 36; i++) {
                        if (inv.getItem(i).isEmpty()) {
                            inv.setItem(i, new ItemStack(net.minecraft.world.item.Items.STICK));
                        }
                    }
                });
            });
            ctx.waitTicks(10);
        }
        SimAutopilotTests.Status arch = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Archway")) {
                arch = s;
            }
        }
        BlockPos stand = arch == null ? null : SimAutopilotTests.standOf(ctx, arch);
        if (stand == null || !SimPlannerGapsTests.place(ctx, new Vec3(stand.getX() + 0.5, stand.getY() + 1.0,
                stand.getZ() + 0.5))) {
            failures.add("Archway is not on the floor, or he cannot be put in it - not a reproduction");
            return;
        }
        ctx.waitTicks(20);
        BlockPos item = ctx.computeOnClient(mc -> {
            Object frame = ModUnderTest.staticCall(COORDS + "$Frame", "current");
            return (BlockPos) ModUnderTest.staticCall(COORDS, "toRealBlock",
                    new Class<?>[]{frame.getClass(), BlockPos.class}, new Object[]{frame, new BlockPos(10, 85, 27)});
        });
        System.out.println("[" + name + "] the item secret is at " + item.toShortString());
        boolean has = ctx.computeOnClient(mc -> switchOn(!OFF.equals(name)));
        System.out.println("[" + name + "] switch present: " + has);
        if (DEAR.equals(name)) {   // tried before and dear: never a detour from the route's end
            ctx.runOnClient(mc -> {
                Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.MissedSecrets", "store");
                for (int i = 0; i < 9; i++) {
                    ModUnderTest.call(store, "add", new Class<?>[]{String.class, double.class},
                            new Object[]{"Archway|item 10,85,27|fetch", 30.0});
                }
            });
        }
        SimAutopilotTests.setMode(ctx, "SOLO", false);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        int printed = 0;
        for (int t = 0; t < 2400; t++) {
            ctx.waitTicks(1);
            if (t % 100 == 99) {
                List<String> log = LogTap.since(mark);
                for (; printed < log.size(); printed++) {
                    String l = log.get(printed);
                    if (l.contains("[MissedSecrets]") || l.contains("[AutoSecret]") || l.contains("[Autopilot] pick")) {
                        System.out.println("[" + name + "]   " + l.substring(0, Math.min(230, l.length())));
                    }
                }
                if (log.stream().anyMatch(l -> l.contains("[MissedSecrets] Archway: item") && l.contains("taken,"))
                        || log.stream().anyMatch(l -> DEAR.equals(name) && l.contains("item 10,85,27 left - about"))
                        || log.stream().anyMatch(l -> FULL.equals(name) && l.contains("10,85,27 left - the inventory is full"))
                        || log.stream().anyMatch(l -> OFF.equals(name) && l.contains("route Archway finished"))
                        && t > 600) {
                    break;
                }
            }
            if (!(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        List<String> log = LogTap.since(mark);
        for (; printed < log.size(); printed++) {
            String l = log.get(printed);
            if (l.contains("[MissedSecrets]") || l.contains("[AutoSecret]")) {
                System.out.println("[" + name + "]   " + l.substring(0, Math.min(230, l.length())));
            }
        }
        long steps = log.stream().filter(l -> l.contains("[MissedSecrets] Archway:") && l.contains(" for item ")).count();
        boolean taken = log.stream().anyMatch(l -> l.contains("[MissedSecrets] Archway: item") && l.contains("taken,"));
        if (log.stream().noneMatch(l -> l.contains("route Archway finished"))) {
            failures.add("his Archway route did not run to its end - not a reproduction");
        }
        if (OFF.equals(name)) {
            if (steps > 0 || taken) {
                failures.add("switched off, it still took " + steps + " step(s) toward the item");
            }
            return;
        }
        if (FULL.equals(name)) {
            if (taken || log.stream().noneMatch(l -> l.contains("10,85,27 left - the inventory is full"))) {
                failures.add("the item was not given up for the full inventory (" + steps + " step(s), taken " + taken + ")");
            }
            if (log.stream().anyMatch(l -> l.contains("item 10,85,27 not taken after"))) {
                failures.add("it waited out an item that could not come");
            }
            return;
        }
        if (DEAR.equals(name)) {
            int refused = java.util.stream.IntStream.range(0, log.size())
                    .filter(i -> log.get(i).contains("item 10,85,27 left - about")).findFirst().orElse(-1);
            if (refused < 0) {
                failures.add("a 30 s secret was never refused as a detour");
            } else if (log.subList(0, refused).stream().anyMatch(l -> l.contains(" for item "))) {
                failures.add("it set off for a secret priced past any detour");
            }
            return;
        }
        if (ON.equals(name)) {
            ctx.waitTicks(60);   // the route's outcome is recorded 2 s after it ends
            String record = ctx.computeOnClient(mc -> record());
            if (record != null) {
                failures.add(record);
            }
        }
        if (steps == 0 || !taken) {
            failures.add("the item secret was not fetched (" + steps + " step(s))");
        }
    }
}
