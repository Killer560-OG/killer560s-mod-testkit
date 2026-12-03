package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1202-sim-ac-trap-hold</b> (mod ac-stray-traphold-1202; 1129-sim-ac-stray-solved run 1 of candidate eed07f01d held
 * 'waiting to land before the trip to Museum' for 2337 ticks). Ability use is refused in a trap room and
 * AutoClearUtils.canPath is always false there, so a clear that starts with him standing in one held forever. On an F7
 * sim floor he is put on the floor of its Trap room and clearRoom(nearest mob room) runs: asserted that he is out of the
 * trap room again within 600 ticks Origin never leaves.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTrapHold1202Tests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-ac-trap-hold";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final int GRID = 11;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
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
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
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
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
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
        println("MAP CODE: " + ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(SIM_STATE, "mapCode"))));
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
            }
        }
        mobRooms.sort((a, b) -> Double.compare(SimAutoClearTests.dist(me, a), SimAutoClearTests.dist(me, b)));
        // Every mob room cleared first; each part un-clears the rooms it uses.
        for (SimAutoClearTests.Room r : mobRooms) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
        }
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        SimAutoClearTests.Room trap = null;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.name().contains("Trap") && trap == null) {
                trap = r;
            }
        }
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        SimAutoClearTests.Room target = null;
        for (SimAutoClearTests.Room r : mobRooms) {
            if (trap != null && !r.name().contains("Trap") && !r.name().equals(standing) && (target == null
                    || Math.hypot(r.x() - trap.x(), r.z() - trap.z()) < Math.hypot(target.x() - trap.x(), target.z() - trap.z()))) {
                target = r;
            }
        }
        if (trap == null || target == null) {
            failures.add("setup: no Trap room or no mob room on this floor");
            return;
        }
        final SimAutoClearTests.Room trapRoom = trap;
        final String targetName = target.name();
        int y = (int) Math.floor(me.y);
        AtomicReference<BlockPos[]> spot = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> spot.set(new BlockPos[]{SimAutoClear1020Tests.floorNear(server.overworld(), trapRoom.x() + 0.5,
                    trapRoom.z() + 0.5, y, 0, 0)}));
        });
        ctx.waitFor(mc -> spot.get() != null, 200);
        BlockPos at = spot.get()[0];
        if (at == null) {
            failures.add("setup: no floor in " + trapRoom.name() + " near " + trapRoom.x() + ", " + trapRoom.z() + " (y " + y + ")");
            return;
        }
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(id);
                if (sp != null) {
                    sp.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
                }
            });
        });
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround() && trapRoom.name().equals(
                SimAutoClear1020Tests.roomNameAt(mc.player.getX(), mc.player.getZ()))); i++) {
            ctx.waitTicks(1);
        }
        String now = SimAutoClear1020Tests.standingIn(ctx);
        println("standing in " + now + " at " + at.toShortString() + ", clearing " + targetName);
        if (!trapRoom.name().equals(now)) {
            failures.add("setup: he is in " + now + ", not " + trapRoom.name());
            return;
        }
        final SimAutoClearTests.Room tgt = target;
        AtomicReference<BlockPos[]> mobSpot = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> mobSpot.set(new BlockPos[]{SimAutoClear1020Tests.floorNear(server.overworld(),
                    tgt.x() + 0.5, tgt.z() + 0.5, y, 0, 0)}));
        });
        ctx.waitFor(mc -> mobSpot.get() != null, 200);
        if (mobSpot.get()[0] == null) {
            failures.add("setup: no floor in " + targetName + " for a zombie");
            return;
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, mobSpot.get()[0], k});
        });
        ctx.waitTicks(3);
        final int[] outAt = {-1};
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{targetName}));
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "trap hold " + targetName,
                () -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        Consumer.class}, new Object[]{targetName, (Runnable) () -> { }, (Consumer<String>) s -> { }}), t -> {
                    if (outAt[0] < 0 && !trapRoom.name().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                        outAt[0] = t;
                    }
                });
        println("left the trap room at tick " + outAt[0] + " (case ran " + r.ticks + " ticks, uses " + r.uses + ")");
        if (outAt[0] < 0 || outAt[0] > 600) {
            failures.add("he did not leave " + trapRoom.name() + " within 600 ticks (left at " + outAt[0] + "): Auto Clear held there");
        }
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
