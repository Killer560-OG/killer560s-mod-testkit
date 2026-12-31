package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * ac-pocketloop-1224: a sealed 4x1 pocket with two landable blocks, three apart, that warps lead between and none lead
 * out of, with the far one already a trip origin (a warp led in). The Autopilot warped back and forth between them for
 * ever. With the Dungeon Breaker (1224-sim-pocket-two) it goes back at most once, digs out and leaves; without a tool
 * (1224-sim-pocket-two-notool) it goes back at most once, counts what failed there, and a go-back room whose warp found
 * no way from the pocket is not dropped.
 */
public class SimPocketTwo1224Tests implements FabricClientGameTest {

    static final String DIG = "1224-sim-pocket-two";
    static final String NOTOOL = "1224-sim-pocket-two-notool";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String CLEAR = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String BREAK_OUT = "com.killer560.hub.autosecret.PocketBreakOut";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (String name : new String[]{DIG, NOTOOL}) {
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
            Scenario.skipped(name, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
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
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            Object solo = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            SimPlannerGapsTests.buildFloor(ctx, name, SimAcHypeHops1127Tests.CODE);
            SimAutopilotTests.writeRoutes(ctx, Map.of());
            body(ctx, name, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            String before = routesBefore;
            stopAutoSecret(ctx);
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
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void stopAutoSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        ctx.waitTicks(5);
    }

    private static void body(ClientGameTestContext ctx, String name, List<String> failures) {
        boolean dig = name.equals(DIG);
        SimAutopilotTests.Status room = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Banners")) {
                room = s;
            }
        }
        BlockPos land = room == null ? null : SimAutopilotTests.standOf(ctx, room);
        if (land == null) {
            failures.add("Banners is not on the floor - not a reproduction");
            return;
        }
        BlockPos at = land.above();   // interior feet block of the pocket's near end
        BlockPos far = at.offset(3, 0, 0);
        AtomicReference<Boolean> built = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var level = server.overworld();
                var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int dx = -3; dx <= 6; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dy = -1; dy <= 4; dy++) {
                            boolean shell = dx >= -1 && dx <= 4 && Math.abs(dz) <= 1 && dy <= 3;   // two-thick roof: none of it is a landing from inside
                            boolean inside = dx >= 0 && dx <= 3 && dz == 0 && dy >= 0 && dy <= 1;
                            level.setBlockAndUpdate(at.offset(dx, dy, dz),
                                    dy == -1 || shell && !inside ? stone : air);
                        }
                    }
                }
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                inv.clearContent();
                String[] ids = dig ? new String[]{"ASPECT_OF_THE_VOID", "DUNGEONBREAKER"} : new String[]{"ASPECT_OF_THE_VOID"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                built.set(true);
            });
        });
        ctx.waitFor(mc -> built.get() != null, 200);
        ctx.waitTicks(10);
        // Each block must reach the other by warp and neither anything outside: the server's own walk says both.
        BlockPos outside = at.offset(-3, -1, 0);
        for (BlockPos end : new BlockPos[]{far, at}) {
            Vec3 feet = new Vec3(end.getX() + 0.5, end.getY(), end.getZ() + 0.5);
            if (!SimPlannerGapsTests.place(ctx, feet)) {
                failures.add("could not stand him on " + end.toShortString() + " - not a reproduction");
                return;
            }
            ctx.waitTicks(10);
            String out = SimPlannerGapsTests.bfsOracle(ctx, feet, outside);
            String across = SimPlannerGapsTests.bfsOracle(ctx, feet, (end.equals(at) ? far : at).below());
            System.out.println("[" + name + "] from " + end.toShortString() + ": outside " + out + "; other block " + across);
            if (!out.startsWith("sealed") || !across.startsWith("REACHABLE")) {
                failures.add(end.toShortString() + " is not one end of a sealed two-block pocket (outside " + out
                        + ", other block " + across + ") - not a reproduction");
                return;
            }
        }
        ctx.waitTicks(20);
        if (!dig) {
            goBackKept(ctx, failures);
            if (!SimPlannerGapsTests.place(ctx, new Vec3(at.getX() + 0.5, at.getY(), at.getZ() + 0.5))) {
                failures.add("could not stand him in the pocket again");
                return;
            }
            ctx.waitTicks(10);
        }
        long mark = LogTap.mark();
        int digsBefore = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BREAK_OUT, "started", new Class<?>[0], new Object[0]));
        // The far block is noted as a trip origin in the same tick: the warp that led him in.
        boolean started = ctx.computeOnClient(mc -> {
            boolean on = (Boolean) ModUnderTest.staticCall(AS, "startAutopilot");
            ModUnderTest.staticCall(CLEAR, "noteStand", new Class<?>[]{BlockPos.class}, new Object[]{far});
            return on;
        });
        if (!started) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        boolean out = false;
        for (int t = 0; t < 600 && !out; t++) {
            ctx.waitTicks(1);
            out = dig && ctx.computeOnClient(mc -> {
                BlockPos p = mc.player.blockPosition();
                return p.getX() < at.getX() || p.getX() > far.getX() || p.getZ() != at.getZ() || p.getY() != at.getY();
            });
        }
        stopAutoSecret(ctx);
        List<String> log = LogTap.since(mark);
        long back = log.stream().filter(l -> l.contains("no warp chain out of") && l.contains("going back to")).count();
        long failed = log.stream().filter(l -> l.contains("trip to ") && l.contains("(no etherwarp path)")).count();
        long counted = log.stream().filter(l -> l.contains("trip to ") && (l.contains("leaving it out")
                || l.contains("kept for later"))).count();
        int digs = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BREAK_OUT, "started", new Class<?>[0], new Object[0])) - digsBefore;
        System.out.println("[" + name + "] went back " + back + ", no-path trips " + failed + ", counted out " + counted
                + ", break-outs " + digs + ", out of the pocket " + out);
        // Since crypt-digout-1231 the first trip digs its own way out: nothing fails before it.
        long shut = log.stream().filter(l -> l.contains("[Path] shut in: ")).count();
        digs += (int) log.stream().filter(l -> l.contains("[Path] digging ")).count();
        if (failed == 0 && back == 0 && shut == 0) {
            failures.add("no trip ever failed for want of a warp chain - not a reproduction");
        }
        if (back > 1) {
            failures.add("went back " + back + " times between two blocks of one pocket");
        }
        if (dig && (digs < 1 || !out)) {
            failures.add("did not dig out of the pocket (break-outs " + digs + ", out " + out + ")");
        }
        if (!dig && counted == 0) {
            failures.add("no target failing from both blocks was ever counted (" + failed + " no-path trips)");
        }
    }

    /** A go-back's warp that finds no way from the pocket leaves the room to be gone back to. */
    @SuppressWarnings("unchecked")
    private static void goBackKept(ClientGameTestContext ctx, List<String> failures) {
        String room = "Banners";
        Boolean dropped = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(AS, "startAutopilot");
            try {
                Set<String> revisited = (Set<String>) field("revisited").get(null);
                revisited.add(room);
                ((Set<String>) field("secreted").get(null)).remove(room);
                field("target").set(null, room);
                field("trip").set(null, ModUnderTest.enumValue(AS + "$Trip", "WALK_NODE"));
                ModUnderTest.staticCall(AS, "tripFailed", new Class<?>[]{String.class}, new Object[]{"no etherwarp path"});
                return revisited.contains(room);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        stopAutoSecret(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
        ctx.waitTicks(20);
        System.out.println("[" + NOTOOL + "] go-back room dropped after a no-way from the pocket: " + dropped);
        if (dropped) {
            failures.add("a go-back room was dropped for a no-way from the pocket");
        }
    }

    private static java.lang.reflect.Field field(String name) throws ReflectiveOperationException {
        java.lang.reflect.Field f = Class.forName(AS).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
