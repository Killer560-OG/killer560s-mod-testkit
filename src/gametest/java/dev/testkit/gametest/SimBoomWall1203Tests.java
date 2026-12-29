package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1203-sim-boomwall (boomwall-1203): Silver Sword's start node sits in a pocket closed by a cracked-stone-brick wall; a
 * trip lands in the corridor beyond it and nothing opens the wall, so the route never starts ("did not arm - skipped").
 * On the sim floor with Silver Sword, the route's one node is put in that pocket and Auto Secret starts from the corridor:
 * with a Superboom in the hotbar it must blow the wall and start the route; without one it says so once and does not
 * stand there, from the corridor and from across the floor, where the warps land him above the pocket with no brick in
 * reach. The wall and pocket are found from the world, not named.
 */
public class SimBoomWall1203Tests implements FabricClientGameTest {

    static final String NAME = "1203-sim-boomwall";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String ROOM = "Silver Sword";

    /** Where the world puts the wall, the pocket's goal and the stand beyond the wall. */
    private record Geometry(BlockPos wall, BlockPos goal, BlockPos outside) {}

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Secret is cheat build only
            Scenario.skipped(NAME, "Auto Secret is cheat build only");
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            // Left on by an earlier case, Auto Clear works the floor's rooms between the routes and says the same words about tombs.
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            for (int run = 0; run < 3; run++) {
                boolean boom = run == 0;
                boolean far = run == 2;
                List<String> f = new ArrayList<>();
                String label = boom ? "with a Superboom" : far ? "without one, from far" : "without one";
                try {
                    SimPlannerGapsTests.buildFloor(ctx, NAME, SimAcHypeHops1127Tests.CODE);
                    body(ctx, f, boom, far, label);
                } finally {
                    stopAutoSecret(ctx);
                }
                println(label + ": " + (f.isEmpty() ? "ok" : f.size() + " problem(s)"));
                f.forEach(x -> failures.add(label + ": " + x));
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            stopAutoSecret(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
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

    private static void stopAutoSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"scenario over", true});
            }
        });
        ctx.waitTicks(5);
    }

    private static void giveItems(ClientGameTestContext ctx, boolean boom) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                String[] ids = boom ? new String[]{"ASPECT_OF_THE_VOID", "SUPERBOOM_TNT"} : new String[]{"ASPECT_OF_THE_VOID"};
                for (int i = 0; i < 9; i++) {
                    inv.setItem(i, i < ids.length ? (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems",
                            "build", new Class<?>[]{String.class}, new Object[]{ids[i]}) : ItemStack.EMPTY);
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
    }

    private static boolean open(Level level, BlockPos b) {
        return level.getBlockState(b).getCollisionShape(level, b).isEmpty();
    }

    /** The open cells joined to {@code from}, or null once there are more than {@code limit}. */
    static Set<BlockPos> flood(Level level, BlockPos from, int limit) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> q = new ArrayDeque<>();
        seen.add(from);
        q.add(from);
        while (!q.isEmpty()) {
            BlockPos c = q.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = c.relative(d);
                if (!seen.contains(n) && open(level, n)) {
                    if (seen.size() >= limit) {
                        return null;
                    }
                    seen.add(n);
                    q.add(n);
                }
            }
        }
        return seen;
    }

    private static boolean stand(Level level, BlockPos c) {
        return open(level, c) && open(level, c.above()) && !open(level, c.below());
    }

    /** A cracked-brick block with open space on both sides, one side a closed pocket; null when the room has none. */
    private static Geometry geometry(Level level, BlockPos around, int off, java.util.function.Predicate<BlockPos> inRoom) {
        for (int dx = -26; dx <= 26; dx++) {
            for (int dz = -26; dz <= 26; dz++) {
                for (int y = off + 62; y <= off + 100; y++) {
                    BlockPos b = new BlockPos(around.getX() + dx, y, around.getZ() + dz);
                    if (!level.getBlockState(b).is(Blocks.CRACKED_STONE_BRICKS) || !inRoom.test(b)) {
                        continue;
                    }
                    for (Direction d : Direction.Plane.HORIZONTAL) {
                        BlockPos in = b.relative(d);
                        Set<BlockPos> pocket = open(level, in) ? flood(level, in, 700) : null;
                        if (pocket == null) {
                            continue;
                        }
                        BlockPos goal = null;
                        for (BlockPos c : pocket) {
                            if (stand(level, c) && inRoom.test(c) && c.distSqr(b) >= 9 && (goal == null || c.distSqr(b) < goal.distSqr(b))) {
                                goal = c;
                            }
                        }
                        BlockPos out = null;   // the first open cell beyond the wall, down to the floor
                        for (int k = 1; k <= 4 && out == null; k++) {
                            BlockPos far = b.relative(d.getOpposite(), k);
                            if (open(level, far)) {
                                for (int down = 0; down <= 2 && out == null; down++) {
                                    out = stand(level, far.below(down)) ? far.below(down) : null;
                                }
                                break;
                            } else if (!level.getBlockState(far).is(Blocks.CRACKED_STONE_BRICKS)) {
                                break;
                            }
                        }
                        if (goal != null && out != null && inRoom.test(out) && !pocket.contains(out)) {
                            return new Geometry(b, goal, out);
                        }
                    }
                }
            }
        }
        return null;
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, boolean boom, boolean far, String label) {
        giveItems(ctx, boom);
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room sword = rooms.stream().filter(r -> r.name().equals(ROOM)).findFirst().orElse(null);
        if (sword == null) {
            failures.add(ROOM + " is not on the floor: " + rooms);
            return;
        }
        BlockPos centre = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{sword.mainTile()}));
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        java.util.function.Supplier<Geometry> find = () -> ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            return geometry(mc.level, centre, off, b -> (Integer) ModUnderTest.call(layout, "roomAtWorld",
                    new Class<?>[]{double.class, double.class}, new Object[]{b.getX() + 0.5, b.getZ() + 0.5}) == sword.id());
        });
        Geometry g0 = find.get();
        if (g0 == null) {
            failures.add("no cracked-brick wall shutting a pocket in " + ROOM + " near " + centre.toShortString() + " (y offset " + off + ")");
            return;
        }
        Vec3 outFeet = new Vec3(g0.outside().getX() + 0.5, g0.outside().getY(), g0.outside().getZ() + 0.5);
        if (!SimPlannerGapsTests.place(ctx, outFeet)) {
            failures.add("could not stand him beyond the wall (" + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        ctx.waitTicks(40);
        // The sim lays the room's secret chest once he is in it, maybe on the cell found first: look again, and put the start node on a free cell.
        Geometry g = find.get();
        if (g == null) {
            failures.add("the pocket was gone once he stood in the room");
            return;
        }
        println(label + ": wall " + g.wall().toShortString() + ", start node block " + g.goal().below().toShortString()
                + ", stand beyond the wall " + g.outside().toShortString());
        Vec3 goalFeet = new Vec3(g.goal().getX() + 0.5, g.goal().getY(), g.goal().getZ() + 0.5);
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put(ROOM, ctx.computeOnClient(mc -> SimAsDomeNoWay1128Tests.nodeAt(ROOM, sword.id(), goalFeet)));
        SimAutoSecretTests.writeRoutes(ctx, routes);
        if (far && !SimPlannerGapsTests.place(ctx, home)) {
            failures.add("could not stand him back at " + home);
            return;
        }
        ctx.waitTicks(20);
        int startsBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(ROUTE_EXEC, "starts"));
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Auto Secret refused to start");
            return;
        }
        int tick = 0;
        int opened = -1;
        int routeStart = -1;
        for (; tick < 500; tick++) {
            ctx.waitTicks(1);
            if (opened < 0 && ctx.computeOnClient(mc -> open(mc.level, g.wall()))) {
                opened = tick;
            }
            if (routeStart < 0 && (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(ROUTE_EXEC, "starts")) > startsBefore) {
                routeStart = tick;
            }
            if (routeStart >= 0 || !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[Path] ") || l.contains("[AutoRoutes] Arming")) {
                String p = l.replaceAll("^.*?(\\[AutoSecret\\]|\\[Path\\]|\\[AutoRoutes\\])", "$1");
                println(label + " log: " + (p.length() > 260 ? p.substring(0, 260) + "..." : p));
            }
        }
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        println(label + ": RESULT wall open at tick " + opened + ", route started at tick " + routeStart + ", ended at tick "
                + tick + " at " + at);
        boolean boomed = has(mark, "shut in by a cracked-brick wall: Superboom on", "");
        boolean said = has(mark, "no Superboom in the hotbar", "");
        boolean warped = LogTap.since(mark).stream().anyMatch(l -> l.matches(".*\\[Path\\] running ([2-9]|\\d\\d+) warp.*"));
        if (far && !warped) {
            failures.add("the trip from far was not 2 warps or more: nothing proven");
        }
        if (boom) {
            if (!boomed) {
                failures.add("Auto Secret never blew the wall");
            }
            if (opened < 0) {
                failures.add("the wall is still standing");
            }
            if (routeStart < 0) {
                failures.add("the route in " + ROOM + " never started");
            }
        } else {
            if (boomed || opened >= 0) {
                failures.add("the wall was blown with no Superboom");
            }
            if (!said) {
                failures.add("no word that the wall needs a Superboom");
            }
            long times = LogTap.since(mark).stream().filter(l -> l.contains("no Superboom in the hotbar")).count();
            if (times != 1) {
                failures.add("the missing Superboom was said " + times + " times, not once");
            }
        }
    }

    private static boolean has(long mark, String a, String b) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(a) && l.contains(b));
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
