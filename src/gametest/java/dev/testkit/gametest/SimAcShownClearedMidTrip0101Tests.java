package dev.testkit.gametest;

import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>0101-sim-ac-shownmidtrip</b> (mod instamiss-0101): an insta clear's map flip comes while Auto Clear's first warp into
 * the room is still out (server packets 150 ms late). Nothing more may be cast: every starred mob stays alive, no use goes
 * out after the trip's own, and the room is finished at its landing. The origin jar casts its Wither Impact on that landing.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcShownClearedMidTrip0101Tests implements FabricClientGameTest {

    private static final String NAME = "0101-sim-ac-shownmidtrip";
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimMobs", "setClearRoomsOnEntry",
                new Class<?>[]{boolean.class}, new Object[]{false}));
        List<String> problems = new ArrayList<>();
        try {
            body(ctx, problems);
        } catch (Throwable t) {
            problems.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                Latency.remove();
                ModUnderTest.staticCall(AUTO, "cancel");
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                ModUnderTest.staticCall(SIM + "SimMobs", "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                        new Object[]{true});
                mc.options.renderDistance().set(renderBefore);
            });
            SimAutoClearSpeedTests.leave(ctx);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> problems) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(SIM + "SimFloorGen$Floor", "F7");
            ModUnderTest.staticCall(SIM + "SimFloorGen", "generate", new Class<?>[]{Minecraft.class, floor.getClass(),
                    int.class, int.class}, new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(SIM + "SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRun", "begin", new Class<?>[]{Minecraft.class,
                BlockPos.class}, new Object[]{mc, ModUnderTest.staticCall(SIM + "SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM + "SimRun",
                "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig");
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        int tried = 0;
        for (SimAutoClearTests.Room room : mobRooms) {
            if (room.name().equals(standing) || tried >= 3) {
                continue;
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "clearRoom", new Class<?>[]{String.class},
                    new Object[]{room.name()}));
            List<SimAutoClearTests.Placed> mobs = SimAutoClearTests.spawnIn(ctx, room, 8, false);
            if (mobs.size() < 4) {
                continue;
            }
            tried++;
            ctx.waitTicks(20);
            AtomicReference<String> done = new AtomicReference<>();
            AtomicReference<String> gaveUp = new AtomicReference<>();
            AtomicInteger flipTick = new AtomicInteger();
            AtomicInteger usesAtFlip = new AtomicInteger();
            AtomicInteger castsAtFlip = new AtomicInteger();
            ctx.runOnClient(mc -> Latency.install(150));
            SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME, () -> ModUnderTest.staticCall(AUTO,
                    "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                    new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
                // The first use out is a warp of the trip into the room: the map flips while it is in flight.
                if (flipTick.get() == 0 && PacketWatch.itemUses() > 0 && "TRAVEL".equals(ctx.computeOnClient(mc -> phase()))) {
                    flipTick.set(t);
                    usesAtFlip.set(PacketWatch.itemUses());
                    castsAtFlip.set(ctx.computeOnClient(mc -> casts()));
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared",
                            new Class<?>[]{String.class}, new Object[]{room.name()}));
                }
            });
            ctx.runOnClient(mc -> Latency.remove());
            ctx.waitTicks(20);
            Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, mobs);
            long dead = alive.values().stream().filter("dead"::equals).count();
            int casts = ctx.computeOnClient(mc -> casts()) - castsAtFlip.get();
            String line = room.name() + ": flip at tick " + flipTick.get() + " (uses " + usesAtFlip.get() + "), "
                    + r.ticks + " tick(s), uses " + r.uses + ", casts ahead after the flip " + casts + ", dead " + dead
                    + " of " + mobs.size() + ", onDone=" + done.get() + " onGiveUp=" + gaveUp.get();
            System.out.println("[" + NAME + "] " + line);
            if (flipTick.get() == 0) {
                problems.add("no trip was in flight to flip under (tested nothing): " + line);
            } else if (dead > 0 || casts > 0 || done.get() == null) {
                problems.add("cast after the map showed the room cleared: " + line);
            }
        }
        if (tried == 0) {
            problems.add("setup: no mob room took 4 or more mobs");
        }
    }

    private static String phase() {
        try {
            Field f = Class.forName(AUTO).getDeclaredField("phase");
            f.setAccessible(true);
            return String.valueOf(f.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(NAME + ": " + e);
        }
    }

    private static int casts() {
        return (Integer) ModUnderTest.staticCall(AUTO, "castsAhead");
    }
}
