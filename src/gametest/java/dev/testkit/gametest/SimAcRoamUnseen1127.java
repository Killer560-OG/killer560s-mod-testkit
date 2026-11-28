package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1127-sim-ac-roamunseen (mod playtest-1127am-roamearly). His 11-27 Hypixel run: in Quartz Knight (10:44:39) and Mossy
 * (10:47:52), long rooms whose far end was 106-110 blocks off, Auto Clear stood 43-47 ticks "looking for starred mobs"
 * before its first roam, because with no mob known the roam waited ROAM_AFTER_TICKS (40) even though a tile of the room had
 * never been in sight (its mobs not loaded on his client, so waiting could show nothing).
 * <p>
 * A mob room of 3+ tiles; every other mob room marked cleared; its sim mobs cleared and ONE starred zombie spawned in the
 * tile farthest from him; he is put in the nearest tile with a view distance of 3 chunks, so the zombie is not loaded on
 * the client. Auto Clear clears the room. Asserted: the zombie was not loaded at the start (the premise), the first roam
 * went at most {@link #MAX_FIRST_ROAM} ticks after nothing was in sight, and the zombie died (the feature acted).
 */
public class SimAcRoamUnseen1127 implements FabricClientGameTest {

    private static final String NAME = "1127-sim-ac-roamunseen";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    /** The mod's ROAM_KNOWN_AFTER_TICKS (5) plus a few ticks of slack; the old jar waited 40+. */
    private static final int MAX_FIRST_ROAM = 12;
    private static final Pattern WAITED = Pattern.compile("no starred mob in sight for (\\d+) ticks|after (\\d+) tick\\(s\\) with nothing in sight");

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
        String code = System.getProperty("testkit.mobfloorCode", "");
        List<String> failures = new ArrayList<>();
        try {
            // a real world: the fixed F7 with mobs of 1121-sim-acslow (SimAcLooking1127's setup; same floor on both jars)
            if (code.isBlank()) {
                System.setProperty("testkit.mobfloorCode", SimAcBloodFirst1118Tests.FIXED_FLOOR);
            }
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                throw new AssertionError("the sim floor did not load: " + problems);
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (code.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            SimMobFloorTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        ctx.waitTicks(20);
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        String pick = null;
        int[] ends = null;
        for (SimAutoClearTests.Room r : rooms) {
            if (!r.mob() || r.name().equals(standing)) continue;
            int[] e = ctx.computeOnClient(mc -> farTiles(r.name()));
            if (e != null) {
                pick = r.name();
                ends = e;
                break;
            }
        }
        if (pick == null) {
            failures.add("premise: no mob room of 3+ tiles with ends 60+ blocks apart on this floor");
            return;
        }
        String room = pick;
        for (SimAutoClearTests.Room r : rooms) {
            if (r.mob() && !r.name().equals(room)) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        // the loadout SimAutoClearTests gives (AOTV for the trips, Hyperion, Spirit Sceptre), or Auto Clear gives up at once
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
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "BAT_WAND"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                            "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room}));
        BlockPos near = center(ends[0]);
        BlockPos far = center(ends[1]);
        AtomicReference<BlockPos[]> spots = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                spots.set(new BlockPos[]{
                        SimAutoClear1020Tests.floorNear(level, near.getX(), near.getZ(), near.getY(), near.getX(), near.getZ()),
                        SimAutoClear1020Tests.floorNear(level, far.getX(), far.getZ(), far.getY(), far.getX(), far.getZ())});
            });
        });
        ctx.waitFor(mc -> spots.get() != null, 200);
        BlockPos stand = spots.get()[0];
        BlockPos mobAt = spots.get()[1];
        if (stand == null || mobAt == null) {
            failures.add("premise: no floor in " + room + "'s end tiles (" + stand + ", " + mobAt + ")");
            return;
        }
        ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) sp.teleportTo(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
            });
        });
        ctx.waitTicks(40);
        // The fixed floor's own mobs loaded around him die first (11-28: the room's own mobs in sight kept Auto Clear
        // busy all the way to the far tile and no roam was ever needed).
        java.util.concurrent.atomic.AtomicInteger killed = new java.util.concurrent.atomic.AtomicInteger(-1);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                List<net.minecraft.world.entity.Mob> all = new java.util.ArrayList<>();
                for (var e : level.getAllEntities()) {
                    if (e instanceof net.minecraft.world.entity.Mob m && m.isAlive()) all.add(m);
                }
                for (var m : all) m.kill(level);
                killed.set(all.size());
            });
        });
        ctx.waitFor(mc -> killed.get() >= 0, 200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));
        println(room + ": " + killed.get() + " floor mob(s) loaded around him killed first");
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, mobAt, k});
        });
        ctx.waitTicks(3);
        UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
        if (pair == null) {
            failures.add("premise: could not spawn the zombie in " + room);
            return;
        }
        ctx.waitTicks(20);
        boolean loaded = ctx.computeOnClient(mc -> java.util.stream.StreamSupport.stream(
                mc.level.entitiesForRendering().spliterator(), false).anyMatch(e -> pair[0].equals(e.getUUID())));
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        println(String.format(Locale.US, "%s: him at %s, zombie at %s (%.1f blocks), zombie loaded on the client %s",
                room, stand.toShortString(), mobAt.toShortString(), me.distanceTo(Vec3.atCenterOf(mobAt)), loaded));
        if (loaded) {
            failures.add("premise: the far zombie is loaded on the client, so nothing is unseen");
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "roamunseen", () -> ModUnderTest.staticCall(AUTO,
                "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
        });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room, false,
                pair[0], mobAt)));
        int firstRoam = -1;
        for (String l : LogTap.since(mark)) {
            if (!l.contains("[AutoClear] roam") || l.contains("candidate spot")) continue;
            Matcher m = WAITED.matcher(l);
            if (m.find()) {
                firstRoam = Integer.parseInt(m.group(1) != null ? m.group(1) : m.group(2));
                break;
            }
        }
        println(String.format(Locale.US, "%s: first roam after %d tick(s) with nothing in sight, zombie %s, onDone=%s "
                + "onGiveUp=%s, %d tick(s), uses %d", room, firstRoam, alive.get(pair[0]), done.get(), gaveUp.get(), r.ticks,
                r.uses));
        if (firstRoam < 0) {
            failures.add("no roam line: Auto Clear never roamed toward the unseen tile");
        } else if (firstRoam > MAX_FIRST_ROAM) {
            failures.add("the first roam went after " + firstRoam + " ticks with nothing in sight (want at most "
                    + MAX_FIRST_ROAM + ") although a tile of the room was never in sight");
        }
        if (!"dead".equals(alive.get(pair[0]))) {
            failures.add("the zombie in the far tile is " + alive.get(pair[0]));
        }
    }

    /** {nearest tile to him, farthest tile from it} of a 3+-tile room whose two are 60+ blocks apart, or null. */
    private static int[] farTiles(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, name);
        if (room < 0) return null;
        int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
        if (tiles.length < 3) return null;
        Vec3 me = Minecraft.getInstance().player.position();
        int a = tiles[0];
        for (int t : tiles) {
            if (dist(center(t), me) < dist(center(a), me)) a = t;
        }
        int b = a;
        for (int t : tiles) {
            if (dist(center(t), Vec3.atCenterOf(center(a))) > dist(center(b), Vec3.atCenterOf(center(a)))) b = t;
        }
        return dist(center(b), Vec3.atCenterOf(center(a))) >= 60 ? new int[]{a, b} : null;
    }

    private static BlockPos center(int tile) {
        return (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tile});
    }

    private static double dist(BlockPos p, Vec3 v) {
        return Math.hypot(p.getX() - v.x, p.getZ() - v.z);
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
