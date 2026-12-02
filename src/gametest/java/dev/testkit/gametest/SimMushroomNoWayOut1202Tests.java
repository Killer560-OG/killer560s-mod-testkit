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
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String TELEPORT = "com.killer560.hub.livemap.autoclear.TeleportUtils";

    @Override
    public void runTest(ClientGameTestContext ctx) {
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"));
        Object mapCfg = ctx.computeOnClient(mc -> ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(mapCfg, "setEnabled", true);
            ModUnderTest.set(mapCfg, "setInteractiveMapEnabled", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            SimPlannerGapsTests.buildFloor(ctx, NAME, SimAcKillPlanTests.CODE);
            body(ctx, failures);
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

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
