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
 * <b>1129-sim-ac-stray-solved</b> (mod ap-blood-melon-1129, killer560 2026-11-29: "it just lost a mob in ice fill while
 * trying to clear basement"). Basement's starred Zombie Commander stood deep in the next room, Ice Fill, already solved;
 * Auto Clear took a stray only within 16 blocks of the door, roamed Basement and gave it up. On an F7 sim floor: a mob
 * room B with an open door to a room A that is done on the map (a cleared mob room or a puzzle marked done); B's only
 * starred zombie stands 20 blocks past the door in A from before {@code clearRoom(B)} starts. Asserted: the zombie dies,
 * B's clear ends (onDone), use packets went out, and the "counts as B's mob (wandered out)" line. Origin gives B up.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStraySolved1129Tests implements FabricClientGameTest {

    private static final String NAME = "1129-sim-ac-stray-solved";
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
        runCase(ctx, NAME, (failures, p) -> deepPart(ctx, failures, p));
    }

    /** The floor, the kit and one picked room pair (also 1206-sim-ac-stray-neighbor), then {@code part} on it. */
    static void runCase(ClientGameTestContext ctx, String NAME, java.util.function.BiConsumer<List<String>, Pair> part) {
        runCase(ctx, NAME, false, part);
    }

    /** {@code aMob}: A is a mob room too, and B a plain one (no key guard, not King Midas). */
    static void runCase(ClientGameTestContext ctx, String NAME, boolean aMob,
                        java.util.function.BiConsumer<List<String>, Pair> part) {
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
        List<String> failures = new ArrayList<>();
        try {
            Pair p = body(ctx, failures, aMob);
            if (p != null) {
                part.accept(failures, p);
            }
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

    /** One room B and its door into neighbor A: floor spots in B by the door, and 5 and 20 blocks past it in A. */
    record Pair(String b, String a, boolean aMob, BlockPos in, BlockPos out, BlockPos deep) {
    }

    private static Pair body(ClientGameTestContext ctx, List<String> failures, boolean aMob) {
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
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        Set<String> used = new java.util.HashSet<>();
        if (standing != null) {
            used.add(standing);
        }
        Pair cleared = pick(ctx, mobRooms, used, aMob);
        if (cleared == null) {
            failures.add("setup: no mob room with an open door and floor 5 blocks past it");
        }
        return cleared;
    }

    /**
     * Auto Clear kills a mob of mob room {@code a} first: a room he fought in holds no leftovers of its own, so what stands
     * in it afterwards can be a neighbor's (in one marked cleared with nothing seen dying it never is).
     */
    static void fightIn(ClientGameTestContext ctx, String a, BlockPos at) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{a}));
        UUID[] first = spawn(ctx, a, at);
        ctx.waitTicks(10);
        Outcome o = clear(ctx, a, t -> { });
        for (int i = 0; i < 40 && !isCleared(ctx, a); i++) {
            ctx.waitTicks(1);
        }
        println(a + " fought in first: " + (first == null ? "no zombie, " : "") + o);
    }

    private static void deepPart(ClientGameTestContext ctx, List<String> failures, Pair p) {
        if (p.aMob()) {
            fightIn(ctx, p.a(), p.deep());
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                new Object[]{p.a()}));
        UUID[] zombie = spawn(ctx, p.b(), p.in());
        if (zombie == null) {
            failures.add("deep: could not spawn the zombie in " + p.b());
            return;
        }
        ctx.waitTicks(20);
        SimAutoClear1020Tests.moveMob(ctx, zombie, Vec3.atBottomCenterOf(p.deep()));   // 20 past the door, in A
        ctx.waitTicks(10);
        boolean aCleared = isCleared(ctx, p.a());
        println(String.format(Locale.US, "deep: zombie of %s moved to %s, 20 blocks into %s (mob room %s, done on the map %s)",
                p.b(), p.deep().toShortString(), p.a(), p.aMob(), aCleared));
        if (!aCleared) {
            failures.add("deep: setup: " + p.a() + " does not read done on the map, so the part proves nothing");
        }
        Outcome o = clear(ctx, p.b(), t -> { });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(p.b(), false,
                zombie[0], p.in())));
        String line = "deep (" + p.b() + " -> " + p.a() + "): zombie " + alive.get(zombie[0]) + ", " + o;
        println(line);
        if (!"dead".equals(alive.get(zombie[0])) || o.done == null) {
            failures.add("deep: the zombie of " + p.b() + " 20 blocks into the done " + p.a() + " was not killed: " + line);
        }
        if (o.r.uses == 0) {
            failures.add("deep: Auto Clear sent no use packet: " + line);
        }
        if (!o.took) {
            failures.add("deep: no 'counts as " + p.b() + "'s mob (wandered out)' line: " + line);
        }
    }

    /** What one clearRoom did. */
    static final class Outcome {
        SimAutoClearTests.Result r;
        String done;
        String gaveUp;
        boolean took;

        @Override
        public String toString() {
            return String.format(Locale.US, "onDone=%s onGiveUp=%s, %d tick(s), uses %d, adopted %s", done, gaveUp, r.ticks,
                    r.uses, took);
        }
    }

    static Outcome clear(ClientGameTestContext ctx, String room, java.util.function.IntConsumer perTick) {
        Outcome o = new Outcome();
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        o.r = SimAutoClear1020Tests.runCaseWith(ctx, "wandered " + room, () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), perTick);
        o.done = done.get();
        o.gaveUp = gaveUp.get();
        for (String l : LogTap.since(mark)) {
            o.took |= l.contains("counts as " + room + "'s mob (wandered out)");
        }
        return o;
    }

    static UUID[] spawn(ClientGameTestContext ctx, String room, BlockPos at) {
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, at, k});
        });
        ctx.waitTicks(3);
        return SimAutoClear1020Tests.newestPair(ctx, pairs);
    }

    static boolean isCleared(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_ROOM_STATE, "isCleared",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** The next unused mob room B (not where he stands) with an open ordinary door into a room A (a mob room when asked). */
    private static Pair pick(ClientGameTestContext ctx, List<SimAutoClearTests.Room> mobRooms, Set<String> used,
                             boolean aMustBeMob) {
        for (SimAutoClearTests.Room room : mobRooms) {
            // B is done at its last death only when nothing else holds it: King Midas waits for Midas, a key room for its key.
            if (used.contains(room.name()) || (room.name().equals("King Midas")
                    || ctx.computeOnClient(mc -> SimAcLooking1127.guarded(room.name())))) {
                continue;
            }
            List<double[]> doors = ctx.computeOnClient(mc -> crossings(room.name()));
            for (double[] c : doors) {
                AtomicReference<BlockPos[]> spots = new AtomicReference<>();
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> spots.set(new BlockPos[]{
                            SimAutoClear1020Tests.floorNear(server.overworld(), c[3], c[4], (int) c[2], 0, 0),
                            SimAutoClear1020Tests.floorNear(server.overworld(), c[0], c[1], (int) c[2], 0, 0),
                            SimAutoClear1020Tests.floorNear(server.overworld(), c[5], c[6], (int) c[2], 0, 0)}));
                });
                ctx.waitFor(mc -> spots.get() != null, 200);
                BlockPos in = spots.get()[0];
                BlockPos out = spots.get()[1];
                BlockPos deep = spots.get()[2];
                if (in == null || out == null || deep == null) {
                    continue;
                }
                String a = ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(out.getX() + 0.5, out.getZ() + 0.5));
                String aDeep = ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(deep.getX() + 0.5,
                        deep.getZ() + 0.5));
                String b = ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(in.getX() + 0.5, in.getZ() + 0.5));
                boolean aMob = mobRooms.stream().anyMatch(m -> m.name().equals(a));
                if (a == null || a.equals(room.name()) || !a.equals(aDeep) || !room.name().equals(b) || used.contains(a)
                        || aMustBeMob && !aMob) {
                    continue;
                }
                used.add(room.name());
                used.add(a);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                        new Object[]{room.name()}));
                println("picked " + room.name() + " -> " + a + " (mob room " + aMob + "): in " + in.toShortString()
                        + ", out " + out.toShortString() + ", deep " + deep.toShortString());
                return new Pair(room.name(), a, aMob, in, out, deep);
            }
        }
        return null;
    }

    /**
     * Each open ordinary door of {@code roomName} into another room: {outX, outZ, y, inX, inZ, deepX, deepZ} - 5 blocks
     * past the door, 4 inside it, and 20 past it.
     */
    private static List<double[]> crossings(String roomName) {
        List<double[]> out = new ArrayList<>();
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, roomName);
        if (room < 0) {
            return out;
        }
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int tile : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room})) {
            int x = tile % GRID;
            int z = tile / GRID;
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            for (int[] d : dirs) {
                int nx = x + d[0] * 2;
                int nz = z + d[1] * 2;
                if (nx < 0 || nx >= GRID || nz < 0 || nz >= GRID) {
                    continue;
                }
                int idx = (z + d[1]) * GRID + (x + d[0]);
                int next = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class},
                        new Object[]{nz * GRID + nx});
                int type = (Integer) ModUnderTest.call(layout, "doorType", new Class<?>[]{int.class}, new Object[]{idx});
                boolean locked = (Boolean) ModUnderTest.call(layout, "isLocked", new Class<?>[]{int.class},
                        new Object[]{idx});
                if (next < 0 || next == room || type != 1 || locked) {
                    continue;
                }
                double cx = c.getX() + 0.5;
                double cz = c.getZ() + 0.5;
                out.add(new double[]{cx + d[0] * 21.0, cz + d[1] * 21.0, c.getY(), cx + d[0] * 12.0, cz + d[1] * 12.0,
                        cx + d[0] * 36.0, cz + d[1] * 36.0});
            }
        }
        return out;
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
