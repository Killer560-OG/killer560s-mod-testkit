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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1128-sim-ac-hop-walker</b> (mod rlfd-hopturn; his 11-27 11:18 PM run, Double Diamond: a starred Skeleton walked
 * across his line 7.5 blocks off at 0.13 blocks a tick, about one degree a tick, and the one-hop Wither Impact toward it
 * turned on 17 ticks running without ever sending its use, because each tick's aim at the moved box was over the turn
 * tolerance again). The harness flattens an arena in a mob room, stands him on it and walks a starred zombie across his
 * line 8 blocks off at {@value #WALK} blocks a tick. Asserted: the first hop's use goes within
 * {@value #MAX_FIRST_HOP_TICKS} ticks of the start along the look the turn already sent, and the zombie dies. An origin
 * jar turns until the walker turns back.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcHopTurn1128Tests implements FabricClientGameTest {

    static final String REFUSED = "1128-sim-ac-hop-walker";
    private static final int MAX_FIRST_HOP_TICKS = 6;
    private static final double WALK = 0.15;
    /** The walker goes this far to each side of the line before it turns back. */
    private static final double SPAN = 4.0;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String SIM_ABILITIES = "com.killer560.hub.roomsim.SimAbilities";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        inArena(ctx, REFUSED, (room, pad, mob, refused) -> one(ctx, room, mob, refused));
    }

    /** What a case does once he stands on {@code pad} in the arena, 8 blocks from {@code mob}. */
    interface ArenaCase {
        void run(SimAutoClearTests.Room room, BlockPos pad, BlockPos mob, List<String> refused);
    }

    /** One case on the flat arena: a sim F7, every mob room cleared but the arena's, the Hyperion and the AOTV in hand. */
    static void inArena(ClientGameTestContext ctx, String name, ArenaCase arena) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            Scenario.skipped(name, "Auto Clear is cheat build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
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
        List<String> refused = new ArrayList<>();
        try {
            body(ctx, arena, refused);
        } catch (Throwable t) {
            refused.add("scenario threw: " + t);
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
        if (!refused.isEmpty()) {
            System.out.println("[" + name + "] FAIL " + String.join("; ", refused));
            throw new AssertionError(name + ": " + String.join("; ", refused));
        }
        System.out.println("[" + name + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, ArenaCase arena, List<String> refused) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 3, 4});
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
        for (SimAutoClearTests.Room room : mobRooms) {
            double[] c = ctx.computeOnClient(mc -> center(room.name()));
            // King Midas never leaves at its last death (its altar rule): no arena for a leave-on-cast case
            if (c == null || room.name().equals("King Midas")) {
                continue;
            }
            AtomicReference<BlockPos[]> spot = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> spot.set(new BlockPos[]{
                        SimAutoClear1020Tests.floorNear(server.overworld(), c[0], c[2], (int) c[1], 0, 0)}));
            });
            ctx.waitFor(mc -> spot.get() != null, 200);
            BlockPos in = spot.get()[0];
            if (in == null) {
                continue;
            }
            int cx = (int) Math.floor(c[0]);
            int cz = (int) Math.floor(c[2]);
            int f = in.getY();
            BlockPos pad = new BlockPos(cx - 6, f, cz);
            BlockPos mob = new BlockPos(cx + 2, f, cz);
            if (!room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(pad.getX() + 0.5, cz + 0.5)))
                    || !room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(cx + 8.5, cz + 0.5)))) {
                continue;
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                    new Object[]{room.name()}));
            carve(ctx, cx, cz, f);
            ctx.waitTicks(20);
            Vec3 target = new Vec3(pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5);
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(id);
                    if (sp != null) {
                        sp.teleportTo(server.overworld(), target.x, target.y, target.z,
                                java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                                        net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false);
                    }
                });
            });
            for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()
                    && mc.player.position().distanceTo(target) < 0.1); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(40);
            if (!ctx.computeOnClient(mc -> mc.player.onGround() && mc.player.position().distanceTo(target) < 0.1)) {
                refused.add("setup: he does not stand on the pad at " + pad.toShortString());
                return;
            }
            arena.run(room, pad, mob, refused);
            return;
        }
        refused.add("setup: no mob room whose first tile holds the arena");
    }

    /** The arena: flat ground at f-1 with 4 of air over it (server thread, waited). */
    private static void carve(ClientGameTestContext ctx, int cx, int cz, int f) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int x = cx - 9; x <= cx + 8; x++) {
                    for (int z = cz - 7; z <= cz + 7; z++) {
                        for (int y = f - 1; y <= f + 3; y++) {
                            level.setBlock(new BlockPos(x, y, z), y == f - 1 ? stone : air, 3);
                        }
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
    }

    /** The walker's offset along z after {@code t} ticks: out to SPAN, back to -SPAN, and so on. */
    static double walkOffset(int t) {
        double period = 4 * SPAN / WALK;
        double at = (t % period) * WALK;
        return at <= SPAN ? at : at <= 3 * SPAN ? 2 * SPAN - at : at - 4 * SPAN;
    }

    /** Puts the zombie and its name tag where the walk is after {@code t} ticks (server thread). */
    private static void walk(ClientGameTestContext ctx, UUID[] pair, BlockPos from, int t) {
        double z = from.getZ() + 0.5 + walkOffset(t);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (UUID id : pair) {
                    var e = server.overworld().getEntity(id);
                    if (e != null && e.isAlive()) {
                        e.setPos(e.getX(), e.getY(), z);
                    }
                }
            });
        });
    }

    /** One clear of {@code room} with a starred zombie walking across his line from {@code in}. */
    private static void one(ClientGameTestContext ctx, SimAutoClearTests.Room room, BlockPos in, List<String> failures) {
        String name = REFUSED;
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, in, k});
        });
        ctx.waitTicks(3);
        UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
        if (pair == null) {
            failures.add("could not spawn the zombie in " + room.name());
            return;
        }
        ctx.waitTicks(20);
        int lead = 12;   // the walk is under way, and seen by the client, before the clear starts
        for (int t = 1; t <= lead; t++) {
            walk(ctx, pair, in, t);
            ctx.waitTicks(1);
        }
        int hops0 = counter(ctx, "hopCasts");
        int heard0 = counter(ctx, "heardHopUses");
        int[] firstHop = {-1, 0};
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, name, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
            walk(ctx, pair, in, lead + t);
            if (firstHop[0] < 0) {
                if (counter(ctx, "hopCasts") > hops0) {
                    firstHop[0] = t;
                } else if (ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AUTO, "status")).contains("hop onto")) {
                    firstHop[1]++;
                }
            }
        });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room.name(),
                false, pair[0], in)));
        int hops = counter(ctx, "hopCasts") - hops0;
        int heard = counter(ctx, "heardHopUses") - heard0;
        String line = String.format(Locale.US, "RESULT %s in %s: mob %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d, hop casts"
                + " %d, first hop cast on tick %d after %d tick(s) aiming a hop without sending it, hops along the heard"
                + " look %d", name, room.name(), alive.get(pair[0]), done.get(), gaveUp.get(), r.ticks, r.uses, hops,
                firstHop[0], firstHop[1], heard);
        System.out.println("[" + name + "] " + line);
        if (!"dead".equals(alive.get(pair[0])) || done.get() == null) {
            failures.add("the zombie was not killed: " + line);
        }
        if (r.uses == 0 || hops == 0) {
            failures.add("Auto Clear sent no hop: " + line);
        }
        if (firstHop[0] < 0 || firstHop[0] > MAX_FIRST_HOP_TICKS) {
            failures.add("the first hop went on tick " + firstHop[0] + " (limit " + MAX_FIRST_HOP_TICKS + "): " + line);
        }
        if (heard == 0) {
            failures.add("no hop went along the look its turn sent (the walker never moved the aim?): " + line);
        }
    }

    /** A counter of the mod's, or 0 on a jar that does not have it. */
    static int counter(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, name);
            } catch (RuntimeException | Error e) {
                return 0;
            }
        });
    }

    /**
     * Nothing but its mobs ends a clear of {@code room}: call it before the clear and after each of its ticks. A known spawn
     * spot holds the end until it has been empty 8 ticks, a tile out of sight until the map says cleared, and the sim says
     * that up to 10 ticks after the last death without the round trip (Hypixel's map takes about a second).
     */
    @SuppressWarnings("unchecked")
    static void onlyMobsEndIt(ClientGameTestContext ctx, String room) {
        String auto = "autoclear.AutoClearFeature";
        ctx.runOnClient(mc -> {
            ((Map<String, Integer>) dev.testkit.gametest.mod.Mod.field("roomsim.SimRoomState", "STATES")).put(room, -1);
            ((java.util.Set<Object>) dev.testkit.gametest.mod.Mod.field(auto, "spotsSeen")).addAll(
                    (List<Object>) dev.testkit.gametest.mod.Mod.field(auto, "roomSpots"));
            try {
                ((Map<?, ?>) dev.testkit.gametest.mod.Mod.field(auto, "spotEmptySince")).clear();
            } catch (AssertionError e) {
                // a jar that counts them anew every tick has no such clock
            }
            dev.testkit.gametest.mod.Mod.setField(auto, "roomSightMask", -1);
        });
    }

    /** {x, y, z} of the first tile center of {@code roomName}. */
    private static double[] center(String roomName) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, roomName);
        if (room < 0) {
            return null;
        }
        for (int tile : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room})) {
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            return new double[]{c.getX() + 0.5, c.getY(), c.getZ() + 0.5};
        }
        return null;
    }
}
