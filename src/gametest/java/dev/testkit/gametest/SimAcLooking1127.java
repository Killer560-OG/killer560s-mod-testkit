package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Clear's "looking for starred mobs" ticks (mod tl1127-roam-looking; his 11-27 Hypixel session: 230 such ticks).
 * <ul>
 * <li>1127-sim-ac-tagless: two starred zombies, A by him and B one tile (about 32 blocks) off; once Auto Clear has seen
 * both, B's star tag is taken off (Hypixel drops tag stands nearer than the mobs: a Redstone Warrior zombie 28 blocks off
 * stood untagged while he looked 41 ticks). Asserted: after A dies the roam goes to B as a mob in view without its tag at
 * most {@link #MAX_LOOK} ticks after nothing was in sight (the old jar looked 40+), and both die (B's tag comes back
 * once the roam to it has started).</li>
 * <li>1127-sim-ac-spotspent: one starred zombie by him in a small room whose Blood Rush spawn spots are all within his
 * loaded range and empty, and a second one of the room parked 90+ blocks off so the map does not clear the room at the
 * death. Asserted: a spot is logged spent, no roam goes to a spawn spot, and the room is done at its last death at most
 * {@link #MAX_DONE_AFTER_DEATH} ticks after the zombie died (the old jar held "a mob of the room is still known" and flew
 * to the empty spots).</li>
 * </ul>
 * Cheat build only (Auto Clear); a legit jar prints its own skipped row.
 */
public class SimAcLooking1127 {

    static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    /** A known mob whose tag cannot be late is gone to without a look, in the tick the last mob in sight died. */
    static final int MAX_LOOK = 1;
    /** Empty spots in range since before the death hold nothing (8 ticks from the clear's start before 1223). */
    static final int MAX_DONE_AFTER_DEATH = 3;
    private static final Pattern WAITED = Pattern.compile("after (\\d+) tick\\(s\\) with nothing in sight");
    private static final Pattern GOES_TO = Pattern.compile("standing on (-?\\d+, -?\\d+, -?\\d+)");
    private static final Pattern ANSWERED = Pattern.compile("answered (\\d+) tick\\(s\\) after it was asked");

    public static class Tagless implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1127-sim-ac-tagless", SimAcLooking1127::tagless);
        }
    }

    public static class SpotSpent implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1127-sim-ac-spotspent", SimAcLooking1127::spotSpent);
        }
    }

    /**
     * 1128-sim-ac-clicktable (mod ac-notes-1128pm; killer560 2026-11-28, Steps: 83 casts in 170 ticks from the top of a
     * Crafting Table, no Wither Impact went and it never moved): he stands on a Crafting Table with one starred zombie 3
     * blocks off, inside the blast of a cast in place. Asserted: Auto Clear says the look straight down meets a block that
     * takes the click, the zombie dies, and he no longer stands on the table when the clear ends.
     */
    public static class ClickTable implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1128-sim-ac-clicktable", SimAcLooking1127::clickTable);
        }
    }

    static void clickTable(ClientGameTestContext ctx, String name, List<String> failures) {
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        String room = null;
        BlockPos[] at = null;
        for (SimAutoClearTests.Room r : rooms) {
            if (!r.mob() || r.name().equals(standing)) continue;
            BlockPos[] two = ctx.computeOnClient(mc -> twoTiles(r.name()));
            if (two == null) continue;
            BlockPos[] f = floors(ctx, two[0], two[0].offset(3, 0, 0));
            if (f[0] != null && f[1] != null && Math.abs(f[0].getY() - f[1].getY()) <= 1) {
                room = r.name();
                at = f;
                break;
            }
        }
        if (room == null) {
            failures.add("premise: no mob room with floor at a tile center and 3 blocks beside it");
            return;
        }
        prepare(ctx, rooms, room);
        // Hyperion only: with the Spirit Sceptre too, a bat from here (3 ticks) beats the move and he never leaves the table
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(uuid).getInventory().setItem(2, net.minecraft.world.item.ItemStack.EMPTY));
        });
        BlockPos table = at[0];
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.overworld().setBlockAndUpdate(table,
                    net.minecraft.world.level.block.Blocks.CRAFTING_TABLE.defaultBlockState()));
        });
        teleport(ctx, table.above());
        ctx.waitTicks(40);
        killFloorMobs(ctx, room);
        boolean onTable = ctx.computeOnClient(mc -> mc.level.getBlockState(table).is(net.minecraft.world.level.block.Blocks.CRAFTING_TABLE)
                && mc.player.blockPosition().equals(table.above()) && mc.player.onGround());
        UUID[] z = spawnZombie(ctx, at[1]);
        if (!onTable || z == null) {
            failures.add("premise: on the Crafting Table " + onTable + ", zombie " + (z == null ? "not spawned" : "spawned"));
            return;
        }
        ctx.waitTicks(20);
        int before = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "castDownBlockedCount"));
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        String r0 = room;
        SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "clicktable", () -> startClear(r0, done, gaveUp),
                t -> {
                });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(
                new SimAutoClearTests.Placed(room, false, z[0], at[1])));
        int blocked = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "castDownBlockedCount")) - before;
        boolean said = LogTap.since(mark).stream().anyMatch(l -> l.contains("no Wither Impact in place here")
                && l.contains("Crafting Table"));
        boolean still = ctx.computeOnClient(mc -> mc.player.blockPosition().equals(table.above()));
        System.out.println(String.format(Locale.US, "[%s] %s: table at %s, casts in place given up %d, said %s, zombie %s, still"
                        + " on the table %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d", name, room, table.toShortString(),
                blocked, said, alive.get(z[0]), still, done.get(), gaveUp.get(), res.ticks, res.uses));
        if (blocked < 1 || !said) {
            failures.add("Auto Clear never gave up the cast in place on the Crafting Table (count " + blocked + ", said " + said + ")");
        }
        if (!"dead".equals(alive.get(z[0]))) {
            failures.add("the zombie is " + alive.get(z[0]));
        }
        if (still) {
            failures.add("he still stands on the Crafting Table after the clear");
        }
    }

    interface Body {
        void run(ClientGameTestContext ctx, String name, List<String> failures);
    }

    static void run(ClientGameTestContext ctx, String name, Body body) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Auto Clear is cheat build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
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
        String code = System.getProperty("testkit.mobfloorCode", "");
        List<String> failures = new ArrayList<>();
        try {
            // a real world: the fixed F7 with mobs that 1121-sim-acslow uses (same floor for a branch and its base)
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
            ctx.waitTicks(20);
            body.run(ctx, name, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (code.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            SimMobFloorTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    /** Every other mob room marked cleared, Auto Clear on with Hyperion, the room's own sim mobs cleared. */
    static void prepare(ClientGameTestContext ctx, List<SimAutoClearTests.Room> rooms, String room) {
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
        // the loadout SimAutoClearTests gives: AOTV for the trips, Hyperion, Spirit Sceptre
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
    }

    /**
     * Kills the fixed floor's own mobs loaded around him and takes the room's check mark off again: the case's zombies are
     * then the room's only mobs (the 11-27 runs cleared the room's own eight and never needed a roam).
     */
    static void killFloorMobs(ClientGameTestContext ctx, String room) {
        AtomicInteger killed = new AtomicInteger(-1);
        ctx.runOnClient(mc -> {
            // through the sim's own clear: 11-28: with 70 mobs killed on the server the room still had its own 8 at the start
            killed.set((Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "spawnedCount"));
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "clear", new Class<?>[]{Minecraft.class}, new Object[]{mc});
        });
        ctx.waitFor(mc -> killed.get() >= 0, 200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room}));
        System.out.println("[SimAcLooking1127] " + room + ": " + killed.get() + " floor mob(s) killed before the case's own");
    }

    /** Floor blocks near each of {@code at} (server thread), null where none. */
    static BlockPos[] floors(ClientGameTestContext ctx, BlockPos... at) {
        AtomicReference<BlockPos[]> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                BlockPos[] r = new BlockPos[at.length];
                for (int i = 0; i < at.length; i++) {
                    r[i] = SimAutoClear1020Tests.floorNear(server.overworld(), at[i].getX(), at[i].getZ(), at[i].getY(),
                            at[i].getX(), at[i].getZ());
                }
                out.set(r);
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get();
    }

    static void teleport(ClientGameTestContext ctx, BlockPos to) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) sp.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
            });
        });
    }

    static UUID[] spawnZombie(ClientGameTestContext ctx, BlockPos at) {
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, at, k});
        });
        ctx.waitTicks(3);
        return SimAutoClear1020Tests.newestPair(ctx, pairs);
    }

    static Object startClear(String room, AtomicReference<String> done, AtomicReference<String> gaveUp) {
        return ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set});
    }

    static boolean aliveOnClient(Minecraft mc, UUID id) {
        for (var e : mc.level.entitiesForRendering()) {
            if (id.equals(e.getUUID())) return e.isAlive();
        }
        return false;
    }

    /** Kills {@code mobs} as his own hit would: a sim mob shrugs off all damage without an attacker, the kill command's too. */
    static void kill(ClientGameTestContext ctx, UUID... mobs) {
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            for (UUID mob : mobs) {
                hit(level, sp, mob);
            }
            return null;
        });
    }

    /** See {@link #kill}. Server thread. */
    static void hit(ServerLevel level, ServerPlayer sp, UUID mob) {
        if (level.getEntity(mob) instanceof LivingEntity e) {
            e.hurtServer(level, level.damageSources().playerAttack(sp), 1_000_000f);
        }
    }

    /**
     * How long he looked before the trip to a known mob that {@code roam} tells of: its ticks with nothing in sight, less those
     * it waited for the way-out check of its block (that runs beside the game, longer on a busy PC). -1 for any other trip.
     */
    static int looked(List<String> log, String roam) {
        Matcher ticks = WAITED.matcher(roam);
        Matcher to = GOES_TO.matcher(roam);
        if (!ticks.find() || !to.find()) {
            return -1;
        }
        int check = 0;
        for (String l : log) {
            if (l.contains(roam)) {
                break;
            }
            Matcher answered = ANSWERED.matcher(l);
            if (l.contains("way out of " + to.group(1) + " back to") && answered.find()) {
                check = Integer.parseInt(answered.group(1));
            }
        }
        return Integer.parseInt(ticks.group(1)) - check;
    }

    // ---- 1127-sim-ac-tagless ----

    static void tagless(ClientGameTestContext ctx, String name, List<String> failures) {
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        String room = null;
        BlockPos[] at = null;
        for (SimAutoClearTests.Room r : rooms) {
            if (!r.mob() || r.name().equals(standing)) continue;
            BlockPos[] two = ctx.computeOnClient(mc -> twoTiles(r.name()));
            if (two == null) continue;
            BlockPos[] f = floors(ctx, two[0], two[0].offset(3, 0, 0), two[1]);
            if (f[0] != null && f[1] != null && f[2] != null) {
                room = r.name();
                at = f;
                break;
            }
        }
        if (room == null) {
            failures.add("premise: no mob room with two tiles 28-45 blocks apart and floor in both");
            return;
        }
        prepare(ctx, rooms, room);
        teleport(ctx, at[0]);
        ctx.waitTicks(40);
        killFloorMobs(ctx, room);
        UUID[] a = spawnZombie(ctx, at[1]);
        UUID[] b = spawnZombie(ctx, at[2]);
        if (a == null || b == null) {
            failures.add("premise: could not spawn the zombies in " + room);
            return;
        }
        // By its tag A takes more than one cast, so he stays for its death: B's tag is off before B is picked.
        setTag(ctx, a[1], Component.literal(" ✯ Zombie 900k❤"), null);
        ctx.waitTicks(20);
        UUID[] bb = b;
        if (!(Boolean) ctx.computeOnClient(mc -> aliveOnClient(mc, bb[0]) && aliveOnClient(mc, bb[1]))) {
            failures.add("premise: zombie B or its tag is not loaded on the client");
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        AtomicReference<Component> tagName = new AtomicReference<>();
        AtomicBoolean restored = new AtomicBoolean(false);
        AtomicInteger hiddenAt = new AtomicInteger(-1);
        long mark = LogTap.mark();
        String r0 = room;
        SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "tagless", () -> startClear(r0, done, gaveUp),
                t -> {
                    if (t == 1) {
                        // Auto Clear has read both tags once (its first tick): B's tag goes, the zombie stays loaded.
                        hiddenAt.set(t);
                        setTag(ctx, bb[1], null, tagName);
                    } else if (!restored.get() && LogTap.since(mark).stream().anyMatch(l ->
                            l.contains("roam to a known mob") && l.contains("without its star tag"))) {
                        restored.set(true);   // near again, Hypixel shows its tag again
                        setTag(ctx, bb[1], tagName.get(), null);
                    }
                });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(
                new SimAutoClearTests.Placed(room, false, a[0], at[1]), new SimAutoClearTests.Placed(room, false, b[0], at[2])));
        List<String> log = LogTap.since(mark);
        int waited = log.stream().filter(l -> l.contains("roam to a known mob") && l.contains("without its star tag")).findFirst()
                .map(l -> looked(log, l)).orElse(-1);
        System.out.println(String.format(Locale.US, "[%s] %s: tag hidden at t=%d, tagless roam after %d tick(s) with nothing"
                        + " in sight (its way-out check not counted), A %s, B %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d", name, room, hiddenAt.get(),
                waited, alive.get(a[0]), alive.get(b[0]), done.get(), gaveUp.get(), res.ticks, res.uses));
        if (tagName.get() == null) {
            failures.add("premise: B's tag was never taken off");
        }
        if (waited < 0) {
            failures.add("no roam to B as a mob in view without its star tag");
        } else if (waited > MAX_LOOK) {
            failures.add("the roam to untagged B went after " + waited + " ticks with nothing in sight (want at most "
                    + MAX_LOOK + ")");
        }
        if (!"dead".equals(alive.get(a[0])) || !"dead".equals(alive.get(b[0]))) {
            failures.add("zombie A is " + alive.get(a[0]) + ", B is " + alive.get(b[0]));
        }
    }

    /** Sets (or, with null, removes) the star tag's name on the server; the removed name goes into {@code was}. */
    static void setTag(ClientGameTestContext ctx, UUID stand, Component name, AtomicReference<Component> was) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var e = server.overworld().getEntity(stand);
                if (e == null) return;
                if (was != null) was.set(e.getCustomName());
                e.setCustomName(name);
                e.setCustomNameVisible(name != null);
            });
        });
    }

    /** {a tile's center by him (the room's nearest), another tile's center 28-45 blocks from it}, or null. */
    static BlockPos[] twoTiles(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, name);
        if (room < 0) return null;
        int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
        if (tiles.length < 2) return null;
        for (int x : tiles) {
            for (int y : tiles) {
                BlockPos p = center(x), q = center(y);
                double d = Math.hypot(p.getX() - q.getX(), p.getZ() - q.getZ());
                if (x != y && d >= 28 && d <= 45) return new BlockPos[]{p, q};
            }
        }
        return null;
    }

    static BlockPos center(int tile) {
        return (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tile});
    }

    // ---- 1127-sim-ac-spotspent ----

    static void spotSpent(ClientGameTestContext ctx, String name, List<String> failures) {
        List<SimAutoClearTests.Room> rooms = SimAutoClearTests.floor(ctx);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        String room = null;
        BlockPos[] at = null;
        List<Vec3> spots = null;
        for (SimAutoClearTests.Room r : rooms) {
            if (!r.mob() || r.name().equals(standing)) continue;
            List<Vec3> s = ctx.computeOnClient(mc -> smallRoomSpots(r.name()));
            if (s == null || s.isEmpty()) continue;
            double cx = 0, cz = 0;
            int cy = Integer.MIN_VALUE;
            for (Vec3 v : s) {
                cx += v.x / s.size();
                cz += v.z / s.size();
                cy = Math.max(cy, (int) v.y);
            }
            // him and the zombie 4+ blocks from every spot (a mob seen on a spot spends it the old way)
            for (int[] off : new int[][]{{0, 0}, {5, 0}, {-5, 0}, {0, 5}, {0, -5}, {7, 7}, {-7, -7}}) {
                BlockPos[] f = floors(ctx, BlockPos.containing(cx + off[0], cy, cz + off[1]),
                        BlockPos.containing(cx + off[0] + 3, cy, cz + off[1]));
                if (f[0] == null || f[1] == null || nearSpot(f[0], s) || nearSpot(f[1], s) || farSpot(f[0], s)) continue;
                room = r.name();
                at = f;
                spots = s;
                break;
            }
            if (room != null) break;
        }
        if (room == null) {
            failures.add("premise: no small non-key mob room with Blood Rush spawn spots all in range of a floor block");
            return;
        }
        prepare(ctx, rooms, room);
        teleport(ctx, at[0]);
        ctx.waitTicks(40);
        killFloorMobs(ctx, room);
        UUID[] a = spawnZombie(ctx, at[1]);
        if (a == null) {
            failures.add("premise: could not spawn the zombie in " + room);
            return;
        }
        // The map must not clear the room at A's death (11-28: the sim cleared it 2-5 ticks after the death, before the 8
        // ticks a spot must stand empty, and ended the case on both jars): a second starred zombie is spawned in the room,
        // so the sim counts it to this room, and moved on the server to a tile 90+ blocks off before Auto Clear starts. It
        // is no mob of this room to Auto Clear (never seen here), and the room stays open as on Hypixel between the last
        // death and the checkmark.
        UUID[] b = spawnZombie(ctx, at[1].offset(0, 0, 2));
        BlockPos far = farFloor(ctx, rooms, at[0]);
        if (b == null || far == null) {
            failures.add("premise: no second zombie (" + (b != null) + ") or no floor 90+ blocks off to park it on");
            return;
        }
        SimAutoClear1020Tests.moveMob(ctx, b, Vec3.atBottomCenterOf(far));
        ctx.waitTicks(20);
        String r0 = room;
        Vec3 him = Vec3.atBottomCenterOf(at[0]);
        if (ctx.computeOnClient(mc -> {
            for (var e : mc.level.entitiesForRendering()) {
                if ((b[0].equals(e.getUUID()) || b[1].equals(e.getUUID())) && e.position().distanceTo(him) < 80) return true;
            }
            return (Boolean) ModUnderTest.staticCall(SIM_ROOM_STATE, "isCleared", new Class<?>[]{String.class},
                    new Object[]{r0});
        })) {
            failures.add("premise: the parked zombie is still near him on the client, or " + room + " is already cleared");
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        AtomicInteger diedAt = new AtomicInteger(-1);
        AtomicInteger doneAt = new AtomicInteger(-1);
        long mark = LogTap.mark();
        SimAutoClearTests.Result res = SimAutoClear1020Tests.runCaseWith(ctx, "spotspent", () -> startClear(r0, done, gaveUp),
                t -> {
                    if (diedAt.get() < 0 && !(Boolean) ctx.computeOnClient(mc -> aliveOnClient(mc, a[0]))) diedAt.set(t);
                    if (doneAt.get() < 0 && done.get() != null) doneAt.set(t);
                });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(
                new SimAutoClearTests.Placed(room, false, a[0], at[1])));
        int spent = 0, spotRoams = 0, mapCleared = 0, leftAtDeath = 0;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoClear]") && l.contains("spawn spot") && l.contains("- spent")) spent++;
            if (l.contains("roam to a known mob") && l.contains("spawn spot")) spotRoams++;
            if (l.contains("[Sim] room cleared: " + room)) mapCleared++;
            if (l.contains("[AutoClear] " + room + ": every starred mob seen here is dead")) leftAtDeath++;
        }
        System.out.println(String.format(Locale.US, "[%s] %s: %d spot(s), him at %s, zombie %s died t=%d, done t=%d"
                        + " (onDone=%s onGiveUp=%s), %d spot(s) spent, %d roam(s) to a spawn spot, map cleared %d, done at"
                        + " the last death %d, parked zombie at %s, %d tick(s)", name, room,
                spots.size(), at[0].toShortString(), alive.get(a[0]), diedAt.get(), doneAt.get(), done.get(), gaveUp.get(),
                spent, spotRoams, mapCleared, leftAtDeath, far.toShortString(), res.ticks));
        if (!"dead".equals(alive.get(a[0]))) {
            failures.add("the zombie is " + alive.get(a[0]));
        }
        if (spent == 0) {
            failures.add("no spawn spot was logged spent");
        }
        if (leftAtDeath == 0) {
            failures.add("the room was not done at its last death (map cleared it " + mapCleared + " time(s) in the run)");
        }
        if (spotRoams > 0) {
            failures.add(spotRoams + " roam(s) to an empty spawn spot in loaded range");
        }
        if (diedAt.get() < 0 || doneAt.get() < 0 || doneAt.get() - diedAt.get() > MAX_DONE_AFTER_DEATH) {
            failures.add("the room was done " + (doneAt.get() - diedAt.get()) + " ticks after the death (died t="
                    + diedAt.get() + ", done t=" + doneAt.get() + "; want at most " + MAX_DONE_AFTER_DEATH + ")");
        }
    }

    /** Whether a wither or blood key's guard is in the room. Client thread. */
    static boolean guarded(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        try {
            return ModUnderTest.staticCall("com.killer560.hub.autoclear.KeyRooms", "guardOf",
                    new Class<?>[]{Class.forName(LAYOUT), int.class},
                    new Object[]{layout, SimAutoClear1020Tests.roomIndex(layout, name)}) != null;
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A floor block in another room's tile 90+ blocks (horizontally) from {@code from}, or null. */
    static BlockPos farFloor(ClientGameTestContext ctx, List<SimAutoClearTests.Room> rooms, BlockPos from) {
        for (SimAutoClearTests.Room r : rooms) {
            BlockPos c = ctx.computeOnClient(mc -> {
                Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
                int i = SimAutoClear1020Tests.roomIndex(layout, r.name());
                if (i < 0) return null;
                for (int t : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{i})) {
                    BlockPos p = center(t);
                    if (Math.hypot(p.getX() - from.getX(), p.getZ() - from.getZ()) >= 90) return p;
                }
                return null;
            });
            if (c == null) continue;
            BlockPos f = floors(ctx, new BlockPos(c.getX(), from.getY(), c.getZ()))[0];
            if (f != null) return f;
        }
        return null;
    }

    static boolean nearSpot(BlockPos p, List<Vec3> spots) {
        for (Vec3 s : spots) if (Vec3.atBottomCenterOf(p).distanceTo(s) < 4.0) return true;
        return false;
    }

    static boolean farSpot(BlockPos p, List<Vec3> spots) {
        for (Vec3 s : spots) if (Vec3.atBottomCenterOf(p).distanceTo(s) > 32.0) return true;
        return false;
    }

    /** The Blood Rush spawn spots of a 1- or 2-tile mob room with no key guard (feet centers), or null. */
    static List<Vec3> smallRoomSpots(String name) {
        try {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimAutoClear1020Tests.roomIndex(layout, name);
            if (room < 0) return null;
            int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            Class<?> layoutClass = Class.forName(LAYOUT, false, layout.getClass().getClassLoader());
            if (tiles.length > 2 || cr == null || ModUnderTest.staticCall("com.killer560.hub.autoclear.KeyRooms", "guardOf",
                    new Class<?>[]{layoutClass, int.class}, new Object[]{layout, room}) != null) return null;
            Class<?> frame = Class.forName("com.killer560.hub.autoroutes.RouteCoords$Frame", false,
                    layout.getClass().getClassLoader());
            Object f = frame.getConstructors()[0].newInstance(name, cr[0], cr[1], cr[2]);
            @SuppressWarnings("unchecked")
            List<AABB> boxes = (List<AABB>) ModUnderTest.staticCall("com.killer560.hub.bloodrush.BloodRushData",
                    "worldBoxes", new Class<?>[]{String.class, frame}, new Object[]{name, f});
            List<Vec3> out = new ArrayList<>();
            for (AABB b : boxes) out.add(new Vec3((b.minX + b.maxX) / 2, b.minY, (b.minZ + b.maxZ) / 2));
            return out;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
