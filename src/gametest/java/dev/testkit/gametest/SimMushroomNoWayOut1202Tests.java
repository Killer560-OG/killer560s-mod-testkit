package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1202-sim-mushroom-nowayout (mushroom-nowayout-1202): on killer560's 12-02 alpha floor the start-node warp to Mushroom failed
 * in 0 ms ("BlockPos{-86,74,-156} has no way out - no etherwarp from it lands anywhere else. Not going.") although his
 * Mushroom start node #1 is a DUNGEON_BREAKER, so the pocket opens itself by digging. This builds a floor with Mushroom,
 * installs his start node (relative 18.5, 75, 18.5, breaker on 18 74 17 / 18 75 17), asserts the node's block really is a
 * block no etherwarp leaves, and runs Auto Routes' own start-node warp from the Entrance: it must land on the block.
 */
public class SimMushroomNoWayOut1202Tests implements FabricClientGameTest {

    static final String NAME = "1202-sim-mushroom-nowayout";
    /** banners-pocket-1202: the same floor machinery, a start-node trip begun from a closed pocket three blocks off the node. */
    static final String BANNERS = "1202-sim-banners-pocket";
    /** The Autopilot started from that pocket: one search per target, and no room left out for good for a pocket's sake. */
    static final String TRIPS = "1202-sim-banners-pocket-trips";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String TELEPORT = "com.killer560.hub.livemap.autoclear.TeleportUtils";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (String name : new String[]{NAME, BANNERS, TRIPS}) {
            try {
                one(ctx, name);
            } catch (AssertionError e) {
                first = first == null ? e : first;   // one case failing must not hide the others
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void one(ClientGameTestContext ctx, String NAME) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear and Auto Routes are cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        Object mapCfg = ctx.computeOnClient(mc -> ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(mapCfg, "setEnabled", true);
            ModUnderTest.set(mapCfg, "setInteractiveMapEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            SimPlannerGapsTests.buildFloor(ctx, NAME, !NAME.equals(TRIPS) && !NAME.equals(BANNERS) ? SimAcKillPlanTests.CODE : SimAcHypeHops1127Tests.CODE);
            if (NAME.equals(BANNERS) || NAME.equals(TRIPS)) {
                banners(ctx, failures, NAME.equals(TRIPS));
            } else {
                body(ctx, failures);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            String before = routesBefore;
            ctx.runOnClient(mc -> {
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
                ModUnderTest.staticCall(EXECUTOR, "cancel");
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
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        SimAutopilotTests.Status mush = null;
        SimAutopilotTests.Status from = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Mushroom")) {
                mush = s;
            } else if (s.name().equals("Entrance")) {
                from = s;
            }
        }
        if (mush == null || from == null) {
            failures.add("Mushroom or the Entrance is not on the floor - not a reproduction");
            return;
        }
        // His Mushroom route: one DUNGEON_BREAKER start node (relative 18.5, 75, 18.5).
        JsonObject node = new JsonObject();
        node.addProperty("type", "DUNGEON_BREAKER");
        node.addProperty("x", 18.5);
        node.addProperty("y", 75.0);
        node.addProperty("z", 18.5);
        node.addProperty("yaw", -168.48);
        node.addProperty("pitch", 82.04);
        node.addProperty("at", 0);
        node.addProperty("start", true);
        JsonArray blocks = new JsonArray();
        blocks.add("18 74 17");
        blocks.add("18 75 17");
        node.add("blocks", blocks);
        JsonArray nodes = new JsonArray();
        nodes.add(node);
        JsonObject route = new JsonObject();
        route.add("nodes", nodes);
        SimAutopilotTests.writeRoutes(ctx, Map.of("Mushroom", route));
        int room = mush.id();
        BlockPos goal = ctx.computeOnClient(mc -> {
            Object rr = ModUnderTest.staticCall(AR, "roomRoute", new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(),
                    int.class}, new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), room});
            return rr == null ? null : (BlockPos) ModUnderTest.call(rr, "goal", new Class<?>[0], new Object[0]);
        });
        if (goal == null) {
            failures.add("Mushroom's start node has no etherwarpable block - not a reproduction");
            return;
        }
        boolean wayOut = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(TELEPORT, "hasWayOut",
                new Class<?>[]{BlockPos.class}, new Object[]{goal}));
        println("start node block " + goal.toShortString() + ", an etherwarp leaves it: " + wayOut);
        if (wayOut) {
            failures.add("the start node block " + goal.toShortString() + " has a way out in this sim room - not a reproduction");
            return;
        }
        // Ground truth (the server's own etherwarp walk): can any chain land on the start block, from inside the room and
        // from the Entrance? (mushroom-nowayout-1202 item 1)
        String landing = null;
        for (SimAutopilotTests.Status src : new SimAutopilotTests.Status[]{mush, from}) {
            BlockPos at = SimAutopilotTests.standOf(ctx, src);
            if (at != null && SimPlannerGapsTests.place(ctx, new Vec3(at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5))) {
                String truth = SimPlannerGapsTests.bfsOracle(ctx, new Vec3(at.getX() + 0.5, at.getY() + 1.0, at.getZ() + 0.5), goal);
                println("from " + src.name() + " " + at.toShortString() + " to the start block: " + truth);
                if (truth.startsWith("REACHABLE")) {
                    landing = truth;
                }
            }
        }
        if (landing == null) {
            println("NO etherwarp chain from the room or the Entrance lands on the start block");
        }
        BlockPos land = SimAutopilotTests.standOf(ctx, from);
        Vec3 inEntrance = new Vec3(land.getX() + 0.5, land.getY() + 1.0, land.getZ() + 0.5);
        if (!SimPlannerGapsTests.place(ctx, inEntrance)) {
            failures.add("could not stand him in the Entrance");
            return;
        }
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), room}));
        boolean landed = false;
        for (int t = 0; t < 600 && !landed; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                landed |= l.contains("Start-node warp landed");
            }
        }
        List<String> lines = LogTap.since(mark);
        boolean refused = lines.stream().anyMatch(l -> l.contains("has no way out"));
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        double off = new Vec3(goal.getX() + 0.5, goal.getY() + 1.0, goal.getZ() + 0.5).distanceTo(end);
        println("warping " + warping + ", landed " + landed + ", refused as no way out " + refused
                + ", ended " + String.format(java.util.Locale.US, "%.1f %.1f %.1f", end.x, end.y, end.z)
                + String.format(java.util.Locale.US, " (%.2f from the block's top)", off));
        if (refused) {
            failures.add("the start-node trip was refused for having no way out although the start node digs out");
        }
        if (!warping || !landed || off > 1.5) {
            failures.add("the start-node warp did not land on " + goal.toShortString() + " (warping " + warping
                    + ", landed " + landed + ", " + String.format(java.util.Locale.US, "%.1f", off) + " off)");
        }
    }

    /**
     * His 13:49:39 Banners trip: he stood in the closed pocket at relative (23, 70, 16) beside the crypt, the start node
     * (BOOM, 20.5 69 17.5) three blocks off, and the planner called that "already there": the trip ended short, the
     * start never armed, and every trip after it failed from the pocket. The trip must not end as "already there".
     */
    private static void banners(ClientGameTestContext ctx, List<String> failures, boolean trips) {
        SimAutopilotTests.Status room = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Banners")) {
                room = s;
            }
        }
        if (room == null) {
            failures.add("Banners is not on the floor - not a reproduction");
            return;
        }
        JsonObject node = new JsonObject();
        node.addProperty("type", "BOOM");
        node.addProperty("x", 20.5);
        node.addProperty("y", 69.0);
        node.addProperty("z", 17.5);
        node.addProperty("yaw", -93.35);
        node.addProperty("pitch", 71.43);
        node.addProperty("at", 0);
        node.addProperty("start", true);
        JsonArray nodes = new JsonArray();
        nodes.add(node);
        JsonObject route = new JsonObject();
        route.add("nodes", nodes);
        SimAutopilotTests.writeRoutes(ctx, Map.of("Banners", route));
        int id = room.id();
        // His pocket is a closed cell a few blocks off the start node. The sim room's own walls do not match his capture
        // there, so the cell is built: a stone shell five blocks east of the start node's block, two air cells inside.
        BlockPos goal = ctx.computeOnClient(mc -> {
            Object rr = ModUnderTest.staticCall(AR, "roomRoute", new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(),
                    int.class}, new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), id});
            return rr == null ? null : (BlockPos) ModUnderTest.call(rr, "goal", new Class<?>[0], new Object[0]);
        });
        if (goal == null) {
            failures.add("Banners' start node has no etherwarpable block - not a reproduction");
            return;
        }
        BlockPos cell = goal.offset(5, 1, 0);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dy = -2; dy <= 3; dy++) {
                        for (int dz = -2; dz <= 2; dz++) {
                            boolean air = dx == 0 && dz == 0 && (dy == 0 || dy == 1);
                            level.setBlockAndUpdate(cell.offset(dx, dy, dz), air ? net.minecraft.world.level.block.Blocks.AIR
                                    .defaultBlockState() : net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                        }
                    }
                }
            });
        });
        ctx.waitTicks(10);
        Vec3 pocket = new Vec3(cell.getX() + 0.5, cell.getY(), cell.getZ() + 0.5);
        BlockPos block = BlockPos.containing(pocket.x, pocket.y - 0.5, pocket.z);
        boolean wayOut = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(TELEPORT, "hasWayOut",
                new Class<?>[]{BlockPos.class}, new Object[]{block}));
        println(BANNERS, "pocket block " + block.toShortString() + ", an etherwarp leaves it: " + wayOut);
        if (wayOut || !SimPlannerGapsTests.place(ctx, pocket)) {
            failures.add("the pocket block " + block.toShortString() + " is not a closed pocket he can stand in - not a reproduction");
            return;
        }
        long mark = LogTap.mark();
        if (trips) {
            ctx.runOnClient(mc -> {
                Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
                Object solo = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$RunMode", "SOLO");
                ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
                ModUnderTest.set(as, "setChatFeedback", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
            });
            boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autosecret.AutoSecretFeature", "startAutopilot"));
            ctx.waitTicks(300);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autosecret.AutoSecretFeature", "stop",
                    new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true}));
            List<String> log = LogTap.since(mark);
            long out = log.stream().filter(l -> l.contains("(no etherwarp path) - leaving it out")).count();
            long failed = log.stream().filter(l -> l.contains("trip to ") && l.contains("(no etherwarp path)")).count();
            println(TRIPS, "autopilot started " + started + ", no-path trips " + failed + ", rooms left out for no path " + out);
            if (!started) {
                failures.add("Dungeon Autopilot refused to start");
            }
            if (out > 0) {
                failures.add(out + " target(s) left out for good over a no-path failure from the pocket");
            }
            return;
        }
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), id}));
        ctx.waitTicks(40);
        List<String> lines = LogTap.since(mark);
        boolean there = lines.stream().anyMatch(l -> l.contains("already there"));
        boolean refused = lines.stream().anyMatch(l -> l.contains("has no way out - not taking it"));
        boolean ring = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR, "inStartNodeRing"));
        println(BANNERS, "warping " + warping + ", \"already there\" " + there + ", near end refused " + refused + ", on the start node " + ring);
        if (there) {
            failures.add("the planner called the pocket 'already there' for a start node it is not on");
        }
        if (!ring && !refused) {
            failures.add("the trip neither reached the start node nor refused the pocket's near end");
        }
    }

    private static void println(String s) {
        println(NAME, s);
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
