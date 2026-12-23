package dev.testkit.gametest;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * A sim floor's starred mobs as Hypixel sends them (measured on killer560's 19 runs of 2026-12-23): a room's mobs exist
 * from the first check, every 10 server ticks, that finds him in one of its tiles or in a tile next to one; a mob is sent
 * within 48 blocks of him and its star tag within 24. On its own the sim has every mob of the floor in place at GO.
 * One room in {@code insta} reads cleared as its mobs are made, all of them alive (an insta clear; 0 = none).
 */
final class SimHypixelMobs {

    private static final int CHECK_TICKS = 10;
    private static final int MOB_RANGE = 48;
    private static final int TAG_RANGE = 24;
    /** Where mobs not made yet stand: a forced chunk far off the floor, so nothing of them is sent. */
    private static final int AWAY = 3000;
    private static final int GRID = 11;
    private static final String CELLS = "com.killer560.hub.instaclearwarning.BlockInstaClear";

    private static final class One {
        UUID[] pair;
        String room;
        Vec3 home;
        boolean noAi;
        boolean made;
    }

    private static volatile List<One> mobs = List.of();
    private static volatile Map<String, Set<Integer>> cells = Map.of();
    private static final Set<String> INSTA = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private static boolean registered;

    private SimHypixelMobs() {
    }

    /** After the sim placed its live mobs: takes them away until their rooms' checks. A line for the log. */
    static String start(ClientGameTestContext ctx, int insta) {
        Object layout = ctx.computeOnClient(mc -> ModUnderTest.staticCall(SimAcLooking1127.LAYOUT, "capture"));
        @SuppressWarnings("unchecked")
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
        onServer(ctx, server -> {
            server.overworld().setChunkForced(AWAY >> 4, AWAY >> 4, true);
            return null;
        });
        ctx.waitTicks(40);
        Map<String, Set<Integer>> near = new TreeMap<>();
        INSTA.clear();
        List<One> taken = onServer(ctx, server -> {
            ServerLevel level = server.overworld();
            List<One> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                int room = e == null ? -1 : (Integer) ModUnderTest.call(layout, "roomAtWorld",
                        new Class<?>[]{double.class, double.class}, new Object[]{e.getX(), e.getZ()});
                if (room < 0) {
                    continue;
                }
                One m = new One();
                m.pair = p;
                m.room = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{room});
                m.home = e.position();
                m.noAi = !(e instanceof Mob mob) || mob.isNoAi();
                near.computeIfAbsent(m.room, n -> around((int[]) ModUnderTest.call(layout, "tiles",
                        new Class<?>[]{int.class}, new Object[]{room})));
                if (insta > 0 && Math.floorMod(m.room.hashCode(), insta) == 0) {
                    INSTA.add(m.room);
                }
                put(level, m, new Vec3(AWAY + 8, 100, AWAY + 8), true);
                out.add(m);
            }
            return out;
        });
        cells = near;
        String line = taken.size() + " mob(s) of " + near.size() + " room(s) wait for their rooms' checks, insta clears "
                + new TreeSet<>(INSTA) + ", mobs sent within " + ctx.computeOnClient(mc ->
                mc.getSingleplayerServer().getScaledTrackingDistance(MOB_RANGE)) + " blocks";
        if (!registered) {
            registered = true;
            ServerTickEvents.START_SERVER_TICK.register(SimHypixelMobs::tick);
        }
        mobs = taken;
        return line;
    }

    static void stop() {
        mobs = List.of();
    }

    /** The room's tiles and the tiles next to them. */
    private static Set<Integer> around(int[] tiles) {
        Set<Integer> out = new HashSet<>();
        for (int t : tiles) {
            int x = t % GRID;
            int z = t / GRID;
            out.add(t);
            if (x > 1) out.add(t - 2);
            if (x < GRID - 2) out.add(t + 2);
            if (z > 1) out.add(t - 2 * GRID);
            if (z < GRID - 2) out.add(t + 2 * GRID);
        }
        return out;
    }

    /** Server thread, before the level's own tick (it sends the entities that came into range). */
    private static void tick(MinecraftServer server) {
        List<One> all = mobs;
        if (all.isEmpty() || server.getPlayerList().getPlayers().isEmpty()) {
            return;
        }
        ServerLevel level = server.overworld();
        ServerPlayer he = server.getPlayerList().getPlayers().get(0);
        int cell = server.getTickCount() % CHECK_TICKS != 0 ? -1 : (Integer) ModUnderTest.staticCall(CELLS, "roomCell",
                new Class<?>[]{double.class, double.class}, new Object[]{he.getX(), he.getZ()});
        for (One m : all) {
            Entity mob = level.getEntity(m.pair[0]);
            if (mob == null || !mob.isAlive()) {
                continue;
            }
            if (!m.made && cell >= 0 && cells.get(m.room).contains(cell)) {
                m.made = true;
                put(level, m, m.home, m.noAi);
                if (INSTA.remove(m.room)) {
                    Minecraft.getInstance().execute(() -> ModUnderTest.staticCall(SimAcLooking1127.SIM_ROOM_STATE,
                            "markCleared", new Class<?>[]{String.class}, new Object[]{m.room}));
                }
            }
            range(level, mob, MOB_RANGE);
            range(level, level.getEntity(m.pair[1]), TAG_RANGE);
        }
    }

    private static void put(ServerLevel level, One m, Vec3 at, boolean still) {
        Entity e = level.getEntity(m.pair[0]);
        if (e instanceof Mob mob) {
            mob.setNoAi(still);
        }
        e.setNoGravity(!m.made);
        e.setDeltaMovement(Vec3.ZERO);
        e.snapTo(at.x, at.y, at.z, e.getYRot(), e.getXRot());
        Entity tag = level.getEntity(m.pair[1]);
        if (tag != null) {
            tag.snapTo(at.x, at.y + e.getBbHeight() + 0.1, at.z, 0f, 0f);
        }
    }

    /** The server sends {@code e} within this many blocks (level distance), as Hypixel's tracker does. */
    private static void range(ServerLevel level, Entity e, int blocks) {
        if (e == null) {
            return;
        }
        try {
            Field map = ChunkMap.class.getDeclaredField("entityMap");
            map.setAccessible(true);
            Object tracked = ((Int2ObjectMap<?>) map.get(level.getChunkSource().chunkMap)).get(e.getId());
            if (tracked == null) {
                return;
            }
            Field range = tracked.getClass().getDeclaredField("range");
            range.setAccessible(true);
            if (range.getInt(tracked) != blocks) {
                range.setInt(tracked, blocks);
            }
        } catch (ReflectiveOperationException x) {
            throw new AssertionError("the server's tracker has other fields in this version", x);
        }
    }

    private static <T> T onServer(ClientGameTestContext ctx, java.util.function.Function<MinecraftServer, T> work) {
        AtomicReference<T> out = new AtomicReference<>();
        AtomicReference<Throwable> thrown = new AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    out.set(work.apply(server));
                } catch (Throwable t) {
                    thrown.set(t);
                } finally {
                    done.set(true);
                }
            });
        });
        for (int i = 0; i < 200 && !done.get(); i++) {
            ctx.waitTicks(1);
        }
        if (thrown.get() != null) {
            throw new AssertionError("on the sim's server: " + thrown.get(), thrown.get());
        }
        return out.get();
    }
}
