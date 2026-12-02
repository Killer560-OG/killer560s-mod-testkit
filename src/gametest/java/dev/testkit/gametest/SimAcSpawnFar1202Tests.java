package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1202-sim-ac-spawnfar</b> (mod ac-roompredict-1202, killer560 2026-12-02): on 1122-sim-ac-killplan's fixed floor, each mob
 * room with known spawn spots and none of its mobs on his client is cleared by Auto Clear (clearRoom) from one fixed spot, the
 * mobs placed here: ON the spots, on ONE of them (the others empty), or OFF them (4 blocks to the side). ROOM lines give the
 * ticks from the start and from his entry to the first starred death, the same list on any jar.
 * <p>
 * Asserts: at least 6 rooms measured, every mob of each dead unless Auto Clear had no way there, a spawn spot trip in each mode
 * (AutoClearFeature.spawnTrips), and a room without spawn data cleared with no such trip. A jar without the feature prints
 * the same ROOM lines and fails on the counter.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSpawnFar1202Tests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-ac-spawnfar";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String[] MODES = {"ON", "ONE", "OFF"};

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
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        double entityBefore = ctx.computeOnClient(mc -> mc.options.entityDistanceScaling().get());
        List<String> failures = new ArrayList<>();
        System.setProperty("testkit.mobfloorCode", SimAcKillPlanTests.CODE);
        try {
            SimMobFloorTests.buildMobFloor(ctx, new ArrayList<>(), new ArrayList<>());
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                mc.options.entityDistanceScaling().set(0.5);
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{false});
            });
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            System.clearProperty("testkit.mobfloorCode");
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.staticCall(AUTO, "cancel");
                ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false);
                mc.options.renderDistance().set(renderBefore);
                mc.options.entityDistanceScaling().set(entityBefore);
            });
            SimMobFloorTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        println("PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        ctx.waitTicks(40);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        loadout(ctx);
        // Every shut wither door open first: what this measures is the trip, not the keys (with them shut no room past the
        // first one is a far room he can go to, and only the Buttons key opened them for the rooms after it).
        int opened = ctx.computeOnClient(mc -> {
            int blood = (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "current"), "bloodDoor", new Class<?>[0],
                    new Object[0]);
            int n = 0;
            for (int i = 0; i < 121; i++) {
                if (i != blood && (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimDoors", "openDoorAtCell",
                        new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, i})) {
                    n++;
                }
            }
            return n;
        });
        ctx.waitTicks(80);
        println("wither doors opened: " + opened);
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        int measured = 0;
        int noData = 0;
        boolean[] modeTrip = new boolean[MODES.length];
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (!r.mob()) {
                continue;
            }
            List<AABB> boxes = ctx.computeOnClient(mc -> boxes(r.name()));
            int[] tiles = ctx.computeOnClient(mc -> tiles(r.name()));
            boolean data = !boxes.isEmpty();
            int mode = measured % MODES.length;
            if (data && boxes.stream().anyMatch(b -> b.getCenter().distanceTo(home) < 75) || !data && noData >= 1) {
                continue;
            }
            place(ctx, home);
            List<UUID[]> mobs = new ArrayList<>();
            List<BlockPos> spots = new ArrayList<>();
            if (data) {
                for (AABB b : mode == 1 ? boxes.subList(0, 1) : boxes.subList(0, Math.min(3, boxes.size()))) {
                    spots.add(floor(ctx, (int) Math.floor(b.getCenter().x) + (mode == 2 ? 4 : 0), (int) b.minY,
                            (int) Math.floor(b.getCenter().z)));
                }
            } else {
                BlockPos c = ctx.computeOnClient(mc -> center(tiles[0]));
                spots.add(floor(ctx, c.getX(), c.getY(), c.getZ()));
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
            for (BlockPos p : spots) {
                if (p == null) {
                    continue;
                }
                int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
                ctx.runOnClient(mc -> {
                    Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
                    ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                            k.getClass()}, new Object[]{mc, p, k});
                });
                ctx.waitTicks(3);
                UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
                if (pair != null) {
                    mobs.add(pair);
                }
            }
            ctx.waitTicks(20);
            boolean seen = ctx.computeOnClient(mc -> {
                for (Entity e : mc.level.entitiesForRendering()) {
                    for (UUID[] m : mobs) {
                        if (m[0].equals(e.getUUID())) {
                            return true;
                        }
                    }
                }
                return false;
            });
            if (mobs.isEmpty() || seen) {
                println("SKIPPED " + r.name() + ": mobs placed " + mobs.size() + ", on his client already " + seen);
                continue;
            }
            int before = trips(ctx);
            long mark = LogTap.mark();
            boolean[] shut = {false};
            int[] t = {-1, -1, 0};   // entry, first death, now
            AtomicReference<String> gaveUp = new AtomicReference<>();
            SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, r.name(), () -> ModUnderTest.staticCall(AUTO,
                    "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                    new Object[]{r.name(), (Runnable) () -> { }, (Consumer<String>) gaveUp::set}), now -> {
                // Behind a shut wither door (no key here): not a far room he can go to, on any jar.
                if (!shut[0] && LogTap.since(mark).stream().anyMatch(l -> l.contains("only a wither door"))) {
                    shut[0] = true;
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
                }
                if (t[0] < 0 && ctx.computeOnClient(mc -> inside(tiles, mc.player.position()))) {
                    t[0] = now;
                }
                if (t[1] < 0 && alive(ctx, mobs) < mobs.size()) {
                    t[1] = now;
                }
            });
            if (shut[0]) {
                println("SKIPPED " + r.name() + ": behind a shut wither door");
                continue;
            }
            ctx.waitTicks(5);
            int left = alive(ctx, mobs);
            int went = trips(ctx) - before;
            println(String.format(Locale.US, "ROOM %s | %s | mobs %d | start to first death %d | entry to first death %s | total %d"
                            + " | left alive %d | spawn trips %d | gave up %s", r.name(), data ? MODES[mode] : "NODATA",
                    mobs.size(), t[1], t[0] < 0 || t[1] < 0 ? "none" : String.valueOf(t[1] - t[0]), res.ticks, left, went,
                    gaveUp.get()));
            if (left > 0 && gaveUp.get() == null) {
                failures.add(r.name() + ": " + left + " mob(s) left alive");
            }
            if (data) {
                measured++;
                modeTrip[mode] |= went > 0;
            } else {
                noData++;
                if (went != 0 || left > 0) {
                    failures.add(r.name() + " has no spawn data: spawn trips " + went + ", left alive " + left);
                }
            }
        }
        println("measured " + measured + " room(s) with spawn data, " + noData + " without");
        if (measured < 6) {
            failures.add("only " + measured + " room(s) measured");
        }
        for (int i = 0; i < MODES.length; i++) {
            if (!modeTrip[i]) {
                failures.add("no spawn spot trip with the mobs " + MODES[i]);
            }
        }
    }

    /** Every sim mob gone, then him back on the start spot with the Aspect of the Void in hand. */
    private static void place(ClientGameTestContext ctx, Vec3 at) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_MOBS, "clear", new Class<?>[]{Minecraft.class}, new Object[]{mc});
            UUID me = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(at.x, at.y, at.z);
                }
            });
            mc.player.getInventory().setSelectedSlot(0);
        });
        ctx.waitTicks(40);
    }

    private static BlockPos floor(ClientGameTestContext ctx, int x, int y, int z) {
        AtomicReference<BlockPos[]> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> out.set(new BlockPos[]{SimAutoClear1020Tests.floorNear(server.overworld(), x, z, y, x, z)}));
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get()[0];
    }

    private static int alive(ClientGameTestContext ctx, List<UUID[]> mobs) {
        return ctx.computeOnClient(mc -> {
            int n = 0;
            for (UUID[] m : mobs) {
                Entity e = mc.getSingleplayerServer().overworld().getEntity(m[0]);
                n += e != null && e.isAlive() ? 1 : 0;
            }
            return n;
        });
    }

    private static void loadout(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; sp != null && i < 36; i++) {
                    sp.getInventory().setItem(i, i >= ids.length ? net.minecraft.world.item.ItemStack.EMPTY
                            : (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems",
                                    "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
    }

    private static int[] tiles(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        return (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class},
                new Object[]{SimAutoClear1020Tests.roomIndex(layout, name)});
    }

    @SuppressWarnings("unchecked")
    private static List<AABB> boxes(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class},
                new Object[]{SimAutoClear1020Tests.roomIndex(layout, name)});
        if (cr == null) {
            return List.of();
        }
        try {
            Class<?> f = Class.forName("com.killer560.hub.autoroutes.RouteCoords$Frame");
            Object frame = f.getConstructor(String.class, int.class, int.class, int.class).newInstance(name, cr[0], cr[1], cr[2]);
            return (List<AABB>) ModUnderTest.staticCall("com.killer560.hub.bloodrush.BloodRushData", "worldBoxes",
                    new Class<?>[]{String.class, f}, new Object[]{name, frame});
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static BlockPos center(int tile) {
        return (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tile});
    }

    private static boolean inside(int[] tiles, Vec3 p) {
        for (int t : tiles) {
            BlockPos c = center(t);
            if (Math.abs(p.x - c.getX() - 0.5) <= 15.5 && Math.abs(p.z - c.getZ() - 0.5) <= 15.5) {
                return true;
            }
        }
        return false;
    }

    private static int trips(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, "spawnTrips");
            } catch (RuntimeException | Error e) {
                return 0;   // a jar without spawn spot trips
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
