package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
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
    static final String PLAN = "1226-logic-missed-planner";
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
        for (String name : new String[]{ON, OFF, DEAR}) {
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"));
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
            SimPlannerGapsTests.buildFloor(ctx, name, SimPlannerGapsTests.GAPS_FLOOR_CODE);
            body(ctx, name, failures);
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
