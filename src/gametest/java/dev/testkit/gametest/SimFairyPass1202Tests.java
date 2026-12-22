package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1202-sim-fairy-pass</b>: the sim counted the Fairy room on only some runs although every run etherwarped through it,
 * because the count was polled every tenth client tick. With clear-on-entry off he starts on the Entrance (counted), is put
 * into the Fairy room for two client ticks and back out; the sim's completed rooms must rise by one. He goes in on the tick
 * after that ten-tick poll ran, so a jar that still polls never sees the stay.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimFairyPass1202Tests implements FabricClientGameTest {

    static final String NAME = "1202-sim-fairy-pass";
    private static final int STAY_TICKS = 2;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        // No mob floor (it switches clear-on-entry itself); then clear-on-entry off by hand, as live mobs have it.
        mobFloorOff(ctx);
        boolean entryBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_MOBS, "isClearRoomsOnEntry"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> refused = new ArrayList<>();
        try {
            body(ctx, refused);
        } catch (Throwable t) {
            refused.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{entryBefore}));
            mobFloorOff(ctx);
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
        if (!refused.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL " + String.join("; ", refused));
            throw new AssertionError(NAME + ": " + String.join("; ", refused));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void mobFloorOff(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                new Object[]{false}));
    }

    private static void tp(ClientGameTestContext ctx, Vec3 to) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(id);
                if (sp != null) {
                    sp.teleportTo(server.overworld(), to.x, to.y, to.z,
                            java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                                    net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false);
                }
            });
        });
    }

    /** The client has him within a block of {@code at} (the server's teleport has arrived). */
    private static boolean at(Minecraft mc, Vec3 at) {
        return mc.player != null && Math.abs(mc.player.getX() - at.x) < 1.0 && Math.abs(mc.player.getZ() - at.z) < 1.0;
    }

    private static int rooms(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "roomsCleared"));
    }

    /** The mod's ten-tick room poll counter (0 on the tick the poll ran), or -1 when this jar has none. */
    private static int pollTick(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                java.lang.reflect.Field f = Class.forName(SIM_MOBS).getDeclaredField("roomClearTicks");
                f.setAccessible(true);
                return f.getInt(null);
            } catch (ReflectiveOperationException | RuntimeException e) {
                return -1;
            }
        });
    }

    private static void body(ClientGameTestContext ctx, List<String> refused) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        SimAutoClearTests.awaitFloorChunks(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(40);
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        double[] c = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimAutoClear1020Tests.roomIndex(layout, "Fairy");
            if (room < 0) {
                return null;
            }
            for (int tile : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room})) {
                BlockPos p = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                        new Object[]{tile});
                return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
            }
            return null;
        });
        if (c == null) {
            refused.add("no Fairy room on this floor");
            return;
        }
        AtomicReference<BlockPos> spot = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> spot.set(SimAutoClear1020Tests.floorNear(server.overworld(), c[0], c[2], (int) c[1], 0, 0)));
        });
        ctx.waitFor(mc -> spot.get() != null, 200);
        BlockPos in = spot.get();
        if (in == null) {
            refused.add("no floor found in the Fairy room");
            return;
        }
        int rooms0 = rooms(ctx);
        if (rooms0 < 1) {
            refused.add("the Entrance he started in was not counted (rooms " + rooms0 + ") - the count never acted");
            return;
        }
        Vec3 inside = new Vec3(in.getX() + 0.5, in.getY(), in.getZ() + 0.5);
        for (int i = 0; i < 40 && pollTick(ctx) > 0; i++) {
            ctx.waitTicks(1);
        }
        tp(ctx, inside);
        ctx.waitFor(mc -> at(mc, inside), 200);
        int pollIn = pollTick(ctx);
        ctx.waitTicks(STAY_TICKS);
        tp(ctx, home);
        ctx.waitFor(mc -> at(mc, home), 200);
        int pollOut = pollTick(ctx);
        ctx.waitTicks(30);
        int rooms1 = rooms(ctx);
        System.out.println("[" + NAME + "] completed rooms " + rooms0 + " -> " + rooms1 + " after " + STAY_TICKS
                + " ticks in the Fairy room at " + inside + " (in at poll tick " + pollIn + ", out at " + pollOut + ")");
        if (rooms1 != rooms0 + 1) {
            refused.add("the Fairy room was not counted after a " + STAY_TICKS + "-tick stay (rooms " + rooms0 + " -> "
                    + rooms1 + ", in at poll tick " + pollIn + ", out at " + pollOut + ")");
        }
    }
}
