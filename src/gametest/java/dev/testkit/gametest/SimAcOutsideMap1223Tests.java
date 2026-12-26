package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * ac-outside-map-1223 (killer560 2026-12-23: "Somehow it ether warped outside the map in between basement and dragon. It
 * shouldn't be able to do that."). Auto Clear, standing on a carpet in Dragon, took the top of the door to Basement for a
 * landing: the closed slit between the two rooms. From there every trip failed and it skipped every mob of Basement.
 * <ul>
 * <li><b>1223-sim-ac-outside-map</b>: his two rooms, turned and placed as on his floor, his carpet, his mob. The room is
 * cleared and he never stands outside.</li>
 * <li><b>1223-sim-ac-outside-return</b>: he already stands in that slit. Auto Clear skips nothing for it, one chat line says
 * why nothing happens, and once the wall has a gap he is back inside and clears. Then the same for Autopilot's own trips to
 * other rooms: none is left out, one chat line, and back inside through the gap.</li>
 * <li><b>1223-sim-ac-outside-sweep</b>: every captured room and every kind of door: no landing outside that a warp from
 * inside can hit is taken, and none inside is lost.</li>
 * </ul>
 * "Outside" is air joined to the open sky ({@link Sky}), read off the blocks here and never asked of the mod.
 */
public class SimAcOutsideMap1223Tests implements FabricClientGameTest {

    private static final String MAP = "1223-sim-ac-outside-map";
    private static final String RETURN = "1223-sim-ac-outside-return";
    private static final String SWEEP = "1223-sim-ac-outside-sweep";
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String MAP_CODE = SIM + "MapCode";
    private static final String FLOOR_GEN = SIM + "SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String TP = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String AUTO_SECRET = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AUTO_SECRET_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    private static final String ROOM_PATHS = "com.killer560.hub.livemap.autoclear.DungeonMapPathfinder";
    private static final int GRID = 11;
    private static final int WITHER = 2;
    private static final String[] DOOR_KINDS = {"none", "normal", "wither", "blood", "entrance"};
    /** Ticks he is left in the closed slit before its wall is opened. */
    private static final int HOLD_TICKS = 200;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (String name : new String[]{MAP, RETURN, SWEEP}) {
            try {
                one(ctx, name);
            } catch (AssertionError e) {
                first = first == null ? e : first;   // one case failing must not hide the others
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
            Scenario.skipped(name, "Auto Clear is cheat build only");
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        simMobs(ctx, false);
        List<String> failures = new ArrayList<>();
        try {
            switch (name) {
                case MAP -> map(ctx, failures);
                case RETURN -> back(ctx, failures);
                default -> sweep(ctx, failures);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(SimAcAudit1216Kit.AUTO, "cancel");
                ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "cancel");
                ModUnderTest.set(ModUnderTest.config(SimAcAudit1216Kit.AUTO_CONFIG), "setEnabled", false);
                mc.options.renderDistance().set(renderBefore);
            });
            simMobs(ctx, true);
            SimAutoClearSpeedTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    /** Only the mobs a case places itself; {@code over}: rooms clear on entry again. */
    private static void simMobs(ClientGameTestContext ctx, boolean over) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            ModUnderTest.staticCall(SIM + "SimLiveMobs", "configure", new Class<?>[]{int.class, double.class, boolean.class,
                    boolean.class}, new Object[]{0, 1.0, false, true});
            ModUnderTest.staticCall(SIM + "SimMobs", "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{over});
        });
    }

    // ------------------------------------------------------------------------------------------------ his floor

    private static void map(ClientGameTestContext ctx, List<String> failures) {
        int off = hisFloor(ctx, MAP);
        Sky sky = ctx.computeOnClient(Sky::new);
        BlockPos carpet = new BlockPos(-25, 63 + off, -190);
        BlockPos doorTop = new BlockPos(-25, 73 + off, -169);
        String setup = ctx.computeOnClient(mc -> "carpet " + mc.level.getBlockState(carpet).getBlock() + " a landing "
                + is("etherwarpable", carpet) + ", door top " + mc.level.getBlockState(doorTop).getBlock() + " a landing "
                + is("etherwarpable", doorTop) + ", air over it joined to the sky " + sky.out(doorTop.above()));
        println(MAP, setup);
        if (!ctx.computeOnClient(mc -> is("etherwarpable", carpet) && is("etherwarpable", doorTop) && sky.out(doorTop.above()))) {
            failures.add("not a reproduction: " + setup);
            return;
        }
        List<SimAutoClearTests.Placed> mobs = spawn(ctx, off, new int[]{-28, 70, -166});
        if (mobs.size() != 1 || !SimPlannerGapsTests.place(ctx, new Vec3(-24.5, 63.0625 + off, -189.5))) {
            failures.add("setup: " + mobs.size() + " mob(s) placed, or he does not stand on the carpet");
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        List<String> outside = new ArrayList<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAcAudit1216Kit.clear(ctx, new SimAcAudit1216Kit.Prepared("Basement", mobs), done, gaveUp,
                null, t -> {
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            if (sky.out(BlockPos.containing(at))) {
                outside.add(String.format(Locale.US, "tick %d at %.2f %.2f %.2f", t, at.x, at.y - off, at.z));
            }
        });
        int left = SimAcAudit1216Kit.alive(ctx, new SimAcAudit1216Kit.Prepared("Basement", mobs));
        List<String> trips = LogTap.since(mark).stream().filter(l -> l.contains("[AutoClear] trip time: "))
                .map(l -> l.replaceAll("^.*trip time: ", "")).toList();
        String line = r.ticks + " tick(s), " + r.uses + " use(s), " + left + " alive, onDone=" + done.get() + " onGiveUp="
                + gaveUp.get() + ", ticks outside " + outside.size() + ", trips " + trips;
        println(MAP, "SUMMARY " + line);
        if (!outside.isEmpty()) {
            failures.add("he stood outside the rooms for " + outside.size() + " tick(s), first " + outside.get(0));
        }
        if (r.uses == 0 || trips.isEmpty()) {
            failures.add("Auto Clear made no trip or cast, so nothing here was tested: " + line);
        }
        if (left > 0 || done.get() == null) {
            failures.add("Basement was not cleared: " + line);
        }
    }

    private static void back(ClientGameTestContext ctx, List<String> failures) {
        int off = hisFloor(ctx, RETURN);
        Sky sky = ctx.computeOnClient(Sky::new);
        Vec3 slit = new Vec3(-24.5, 74.0 + off, -168.5);
        // Out of a Wither Impact's reach from the slit, where his stood.
        List<SimAutoClearTests.Placed> mobs = spawn(ctx, off, new int[]{-23, 69, -158}, new int[]{-31, 69, -154}, new int[]{-32, 69, -153});
        if (mobs.size() != 3 || !SimPlannerGapsTests.place(ctx, slit) || !sky.out(BlockPos.containing(slit))) {
            failures.add("setup: " + mobs.size() + " mob(s) placed, or he does not stand in the slit over the door");
            return;
        }
        long mark = LogTap.mark();
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        List<BlockState> taken = new ArrayList<>();
        long[] held = {-1, -1};
        int[] inside = {-1};
        SimAutoClearTests.Result r = SimAcAudit1216Kit.clear(ctx, new SimAcAudit1216Kit.Prepared("Basement", mobs), done, gaveUp,
                null, t -> {
            if (t == HOLD_TICKS) {
                held[0] = count(mark, "[AutoClear] skipped ", "");
                held[1] = count(mark, "[AutoClear] trip ", " failed (");
                taken.addAll(wall(ctx, off, null));
            } else if (t > HOLD_TICKS && inside[0] < 0 && ctx.computeOnClient(mc -> mc.player.position().z > -168 + 0.01)) {
                inside[0] = t - HOLD_TICKS;
            }
        });
        int left = SimAcAudit1216Kit.alive(ctx, new SimAcAudit1216Kit.Prepared("Basement", mobs));
        long said = count(mark, "[CHAT]", "outside the rooms");
        String line = r.ticks + " tick(s), " + r.uses + " use(s), " + left + " alive, onDone=" + done.get() + " onGiveUp="
                + gaveUp.get() + "; held " + HOLD_TICKS + " ticks: skipped " + held[0] + ", trips counted as failed " + held[1]
                + "; back inside " + inside[0] + " tick(s) after the wall opened; chat lines about it " + said;
        println(RETURN, "SUMMARY " + line);
        if (held[0] != 0 || held[1] != 0) {
            failures.add("Auto Clear blamed its targets for where he stands, or ended before " + HOLD_TICKS + " ticks: " + line);
        }
        if (said != 1) {
            failures.add(said + " chat line(s) say that no warp leads back in, want 1");
        }
        if (inside[0] < 0 || left > 0 || done.get() == null) {
            failures.add("he did not get back in and clear the room once the wall had a gap: " + line);
        }
        if (!taken.isEmpty()) {
            wall(ctx, off, taken);
        }
        autopilot(ctx, off, slit, failures);
    }

    /** Autopilot in the closed slit, with only trips of its own to make: none leads anywhere until the wall has a gap. */
    private static void autopilot(ClientGameTestContext ctx, int off, Vec3 slit, List<String> failures) {
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        Object was = ctx.computeOnClient(mc -> runMode(ModUnderTest.enumValue(AUTO_SECRET_CONFIG + "$RunMode", "SOLO")));
        try {
            // The wall the first half opened is back on the client before the sky is read, or the gap counts as outside.
            ctx.waitFor(mc -> !mc.level.getBlockState(new BlockPos(-25, 74 + off, -168)).isAir(), 200);
            Sky sky = ctx.computeOnClient(Sky::new);
            if (!SimPlannerGapsTests.place(ctx, slit) || !sky.out(BlockPos.containing(slit))) {
                failures.add("setup: he does not stand in the closed slit again for Autopilot");
                return;
            }
            String left = ctx.computeOnClient(mc -> onlyOwnTrips());
            ctx.waitTicks(40);
            long mark = LogTap.mark();
            boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO_SECRET, "startAutopilot"));
            ctx.waitTicks(300);
            long refused = count(mark, "[AutoSecret] trip to ", "failed");
            long leftOut = count(mark, "[AutoSecret] trip to ", "leaving it out");
            List<BlockState> taken = wall(ctx, off, null);
            int inside = -1;
            for (int t = 1; t <= HOLD_TICKS && inside < 0; t++) {
                ctx.waitTicks(1);
                inside = ctx.computeOnClient(mc -> sky.out(mc.player.blockPosition())) ? -1 : t;
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO_SECRET, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"test over", true}));
            ctx.waitTicks(10);
            wall(ctx, off, taken);
            long said = count(mark, "[CHAT]", "outside the rooms");
            String line = "Autopilot started " + started + " with " + left + " to go to: " + refused + " failed trip(s) in 300 ticks, "
                    + leftOut + " target(s) left out; back inside " + inside + " tick(s) after the wall opened; chat lines about it "
                    + said;
            println(RETURN, "SUMMARY " + line);
            if (!started || refused == 0) {
                failures.add("Autopilot planned no trip of its own from the slit, so nothing here was tested: " + line);
            }
            if (leftOut > 0) {
                failures.add("Autopilot left targets out for good while he stood outside the rooms: " + line);
            }
            if (said != 1) {
                failures.add("Autopilot must say once that no warp leads back in: " + line);
            }
            if (inside < 0) {
                failures.add("Autopilot did not go back in once the wall had a gap: " + line);
            }
            long wayIn = count(mark, "[Path] back inside by ", "taking the way in alone");
            long done = count(mark, "[Autopilot] done ", "");
            println(RETURN, "way in alone " + wayIn + " time(s), actions called done " + done);
            if (wayIn > 0 && done > 0) {
                failures.add("the way back in was counted as a done action: " + line);
            }
        } finally {
            ctx.runOnClient(mc -> runMode(was));
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        }
    }

    /** Sets Autopilot's run mode and returns the one before. */
    private static Object runMode(Object mode) {
        Object cfg = ModUnderTest.config(AUTO_SECRET_CONFIG);
        Object was = ModUnderTest.call(cfg, "getRunMode", new Class<?>[0], new Object[0]);
        ModUnderTest.call(cfg, "setRunMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
        return was;
    }

    /**
     * Clears every room Autopilot would hand to Auto Clear from here: next door, or with a key room on the way. The rest it
     * goes to by its own trip, as the Spirit Sceptre has no plan for a room out of sight. Returns their names.
     */
    private static String onlyOwnTrips() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        Class<?> type = layout.getClass();
        int here = (Integer) part(layout, "currentRoom");
        List<String> own = new ArrayList<>();
        List<String> handed = new ArrayList<>();
        for (int i = 0; i < (Integer) part(layout, "roomCount"); i++) {
            List<?> way = (List<?>) ModUnderTest.staticCall(ROOM_PATHS, "findPath",
                    new Class<?>[]{type, int.class, int.class, boolean.class}, new Object[]{layout, here, i, false});
            if (way == null) {
                continue;
            }
            boolean key = (Boolean) ModUnderTest.staticCall(KEY_ROOMS, "mustNotWarpInto", new Class<?>[]{type, int.class},
                    new Object[]{layout, i}) || (Integer) ModUnderTest.staticCall(KEY_ROOMS, "unenteredKeyRoomOnTheWay",
                    new Class<?>[]{type, int.class, int.class}, new Object[]{layout, here, i}) >= 0;
            (way.size() > 2 && !key ? own : handed).add((String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class},
                    new Object[]{i}));
        }
        for (String name : handed) {
            ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared", new Class<?>[]{String.class}, new Object[]{name});
        }
        return own.toString();
    }

    /**
     * The wall between the slit and Basement, two wide and three high from his feet up; the room behind it is open there.
     * {@code back} null: opened, and what stood there is returned. Else those blocks go back in.
     */
    private static List<BlockState> wall(ClientGameTestContext ctx, int off, List<BlockState> back) {
        AtomicReference<List<BlockState>> was = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                List<BlockState> old = new ArrayList<>();
                for (int x = -25; x <= -24; x++) {
                    for (int y = 74; y <= 76; y++) {
                        BlockPos p = new BlockPos(x, y + off, -168);
                        BlockState put = back == null ? Blocks.AIR.defaultBlockState() : back.get(old.size());
                        old.add(server.overworld().getBlockState(p));
                        server.overworld().setBlockAndUpdate(p, put);
                    }
                }
                was.set(old);
            });
        });
        ctx.waitFor(mc -> was.get() != null, 200);
        return was.get();
    }

    /**
     * 1127-sim-ac-hypehops' floor with Dragon and Basement where his were: Dragon facing 180 in the corner, Basement facing
     * 90 below it, a normal door between. A turn is added to the way the room was captured (Dragon 90, Basement 270). Auto
     * Clear is ready with the Hyperion and the Aspect of the Void. Returns the sim's y offset.
     */
    private static int hisFloor(ClientGameTestContext ctx, String name) {
        String code = ctx.computeOnClient(mc -> {
            Object d = ModUnderTest.staticCall(MAP_CODE, "decode", new Class<?>[]{String.class},
                    new Object[]{SimAcHypeHops1127Tests.CODE});
            String[] names = (String[]) part(d, "nameTable");
            int[] room = (int[]) part(d, "cellRoom");
            int[] door = (int[]) part(d, "cellDoor");
            int[] turn = (int[]) part(d, "cellRotation");
            int old = Arrays.asList(names).indexOf("Grass Ruin");
            int dragon = GRID - 1;
            int between = dragon + GRID;
            int basement = between + GRID;
            if (old < 0 || room[dragon] != old || room[basement] != old || room[basement + 2 * GRID] == old) {
                throw new AssertionError("the base floor changed: Grass Ruin is not in the corner's two tiles");
            }
            names = Arrays.copyOf(names, names.length + 1);
            names[old] = "Dragon";
            names[names.length - 1] = "Basement";
            turn[dragon] = 90;
            room[between] = -1;
            turn[between] = 0;
            door[between] = 1;
            room[basement] = names.length - 1;
            turn[basement] = 180;
            return encode(names, room, door, turn);
        });
        SimPlannerGapsTests.buildFloor(ctx, name, code);
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                server.getPlayerList().getPlayer(me).getInventory().setItem(1, (ItemStack) ModUnderTest.staticCall(
                        SimAcAudit1216Kit.SIM_ITEMS, "build", new Class<?>[]{String.class}, new Object[]{"HYPERION"}));
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(SimAcAudit1216Kit.AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
    }

    private static List<SimAutoClearTests.Placed> spawn(ClientGameTestContext ctx, int off, int[]... at) {
        List<SimAutoClearTests.Placed> placed = new ArrayList<>();
        for (int[] a : at) {
            BlockPos p = new BlockPos(a[0], a[1] + off, a[2]);
            int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
            ctx.runOnClient(mc -> {
                Object kind = ModUnderTest.enumValue(SimAcAudit1216Kit.SIM_MOBS + "$Kind", "SKELETON");
                ModUnderTest.staticCall(SimAcAudit1216Kit.SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class,
                        BlockPos.class, kind.getClass()}, new Object[]{mc, p, kind});
            });
            UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
            if (pair != null) {
                placed.add(new SimAutoClearTests.Placed("Basement", false, pair[0], p));
            }
        }
        ctx.waitTicks(10);
        return placed;
    }

    // ------------------------------------------------------------------------------------------------ the sweep

    private static void sweep(ClientGameTestContext ctx, List<String> failures) {
        List<String> codes = new ArrayList<>();
        int[] rooms = ctx.computeOnClient(mc -> pack(codes));
        println(SWEEP, rooms[0] + " captured room(s) on " + codes.size() + " floor(s), " + rooms[1] + " placed");
        if (rooms[0] < 100 || rooms[1] != rooms[0]) {
            failures.add("only " + rooms[1] + " of " + rooms[0] + " captured rooms are on a floor (want all, at least 100)");
        }
        Tally all = new Tally();
        for (int i = 0; i < codes.size(); i++) {
            SimPlannerGapsTests.pasteFloor(ctx, SWEEP, codes.get(i));
            ctx.waitTicks(20);
            Tally t = ctx.computeOnClient(SimAcOutsideMap1223Tests::tally);
            println(SWEEP, "floor " + (i + 1) + ": " + t);
            all.add(t);
        }
        println(SWEEP, "SUMMARY " + all);
        for (int kind = 1; kind < DOOR_KINDS.length; kind++) {
            if (all.tops[kind] == 0) {
                failures.add("no " + DOOR_KINDS[kind] + " door with open sky over it on any floor, so that kind was not tested");
            }
        }
        if (all.open.size() > 25) {
            failures.add(all.open.size() + " tiles could not be judged (their rooms stand open to the sky), want 25 at most of about 200");
        }
        if (all.inside < 200_000 || all.outside < 50_000) {
            failures.add("too few landings to mean anything: " + all);
        }
        if (all.lost > 0) {
            failures.add(all.lost + " landing(s) inside the rooms are refused, e.g. " + all.lostAt);
        }
        if (all.taken > 0) {
            failures.add(all.taken + " landing(s) outside the rooms that a warp from inside can hit are taken, e.g. " + all.takenAt);
        }
        if (all.topsTaken > 0) {
            failures.add(all.topsTaken + " door top(s) are taken");
        }
    }

    private static final class Tally {
        int inside, outside, lost, taken, unreachable, topsTaken, floors;
        final int[] tops = new int[DOOR_KINDS.length];
        final Set<String> open = new TreeSet<>();
        final List<String> lostAt = new ArrayList<>();
        final List<String> takenAt = new ArrayList<>();

        void add(Tally t) {
            inside += t.inside;
            outside += t.outside;
            lost += t.lost;
            taken += t.taken;
            unreachable += t.unreachable;
            topsTaken += t.topsTaken;
            floors += t.floors;
            open.addAll(t.open);
            for (int i = 0; i < tops.length; i++) {
                tops[i] += t.tops[i];
            }
            lostAt.addAll(t.lostAt.subList(0, Math.min(4, t.lostAt.size())));
            takenAt.addAll(t.takenAt.subList(0, Math.min(4, t.takenAt.size())));
        }

        @Override
        public String toString() {
            StringBuilder doors = new StringBuilder();
            for (int i = 1; i < tops.length; i++) {
                doors.append(i == 1 ? "" : ", ").append(tops[i]).append(' ').append(DOOR_KINDS[i]);
            }
            return inside + " landings inside, " + lost + " refused " + lostAt + "; " + outside + " outside, " + taken
                    + " taken that a warp from inside can hit " + takenAt + ", " + unreachable + " taken that none can; door tops "
                    + doors + ", " + topsTaken + " taken; doorway floors " + floors + "; tiles open to the sky, not judged: "
                    + open.size() + " " + open;
        }
    }

    /** Client thread: every landing of the floor against {@link Sky}, and the top and floor of every door. */
    private static Tally tally(Minecraft mc) {
        if (!(Boolean) ModUnderTest.staticCall("com.killer560.hub.secrets.DungeonState", "isInDungeon")) {
            throw new AssertionError("the mod does not read this floor as a dungeon");
        }
        Sky sky = new Sky(mc);
        Tally t = new Tally();
        boolean[] open = openTiles(sky, t.open);
        for (int y = sky.y0 + 1; y < sky.y0 + sky.ny - 3; y++) {
            for (int z = -201; z <= -9; z++) {
                for (int x = -201; x <= -9; x++) {
                    if (sky.pass(x, y, z) || !sky.pass(x, y + 1, z) || !sky.pass(x, y + 2, z)) {
                        continue;
                    }
                    BlockPos b = new BlockPos(x, y, z);
                    if (open[tile(x, z)] || !is("etherwarpable", b)) {
                        continue;
                    }
                    boolean taken = is("underCover", b);
                    if (!sky.out(b.above())) {
                        t.inside++;
                        if (!taken) {
                            t.lost++;
                            note(t.lostAt, b);
                        }
                        continue;
                    }
                    t.outside++;
                    if (taken) {
                        boolean hit = false;
                        for (Direction d : Direction.values()) {
                            BlockPos n = b.relative(d);
                            hit |= sky.pass(n.getX(), n.getY(), n.getZ()) && !sky.out(n);
                        }
                        if (hit) {
                            t.taken++;
                            note(t.takenAt, b);
                        } else {
                            t.unreachable++;
                        }
                    }
                }
            }
        }
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        for (int i = 0; i < GRID * GRID; i++) {
            int kind = (Integer) ModUnderTest.call(layout, "doorType", new Class<?>[]{int.class}, new Object[]{i});
            if (kind <= 0) {
                continue;
            }
            BlockPos mid = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{i});
            BlockPos top = mid.above(3);
            if (!sky.pass(top.getX(), top.getY(), top.getZ()) && sky.out(top.above()) && is("etherwarpable", top)) {
                t.tops[kind]++;
                t.topsTaken += is("underCover", top) ? 1 : 0;
            }
            if (is("etherwarpable", mid.below(2))) {
                t.floors++;
            }
        }
        return t;
    }

    /** The tile a column is in; the line between two tiles goes with the one before it. */
    private static int tile(int x, int z) {
        return Math.max(0, Math.floorDiv(z + 200, 32)) * 6 + Math.max(0, Math.floorDiv(x + 200, 32));
    }

    /**
     * The tiles whose inside the flood reached ({@code names}: their rooms). A drawn floor cuts a door where a room has no
     * doorway, and that opens the room to the sky: nothing there tells inside from outside, so its landings are not judged.
     */
    private static boolean[] openTiles(Sky sky, Set<String> names) {
        int low = (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset") + 75;
        int[] in = new int[36];
        int[] out = new int[36];
        for (int y = sky.y0 + 1; y <= low; y++) {
            for (int z = -200; z < -9; z++) {
                for (int x = -200; x < -9; x++) {
                    if (Math.floorMod(x + 201, 32) != 0 && Math.floorMod(z + 201, 32) != 0 && !sky.pass(x, y, z)
                            && sky.pass(x, y + 1, z) && sky.pass(x, y + 2, z)) {
                        (sky.out(new BlockPos(x, y + 1, z)) ? out : in)[tile(x, z)]++;
                    }
                }
            }
        }
        boolean[] open = new boolean[36];
        for (int i = 0; i < 36; i++) {
            open[i] = out[i] > in[i];
            if (open[i]) {
                names.add(SimAutoClear1020Tests.roomNameAt(-185 + 32 * (i % 6) + 0.5, -185 + 32 * (i / 6) + 0.5) + " (" + out[i]
                        + " of " + (in[i] + out[i]) + ")");
            }
        }
        return open;
    }

    private static void note(List<String> at, BlockPos b) {
        if (at.size() < 8) {
            at.add(SimAutoClear1020Tests.roomNameAt(b.getX() + 0.5, b.getZ() + 0.5) + " " + b.toShortString());
        }
    }

    /** Client thread: map codes that hold every captured room once, the largest first; {captured, placed}. */
    @SuppressWarnings("unchecked")
    private static int[] pack(List<String> codes) {
        Map<String, Object> usable = (Map<String, Object>) ModUnderTest.staticCall(FLOOR_GEN, "usableRooms");
        Map<String, int[]> size = new TreeMap<>();
        try {
            Method foot = Class.forName(FLOOR_GEN).getDeclaredMethod("cellFootprint", Class.forName(SIM + "RoomLibrary$Room"));
            foot.setAccessible(true);
            for (Map.Entry<String, Object> e : usable.entrySet()) {
                size.put(e.getKey(), (int[]) foot.invoke(null, e.getValue()));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        List<String> left = new ArrayList<>(size.keySet());
        left.sort((a, b) -> size.get(b)[0] * size.get(b)[1] - size.get(a)[0] * size.get(a)[1]);
        int placed = 0;
        while (!left.isEmpty()) {
            boolean[] used = new boolean[36];
            Map<Integer, String> floor = new TreeMap<>();
            for (int slot = 0; slot < 36; slot++) {
                for (String room : left) {
                    if (fits(used, slot, size.get(room))) {
                        floor.put(slot, room);
                        left.remove(room);
                        break;
                    }
                }
            }
            Object plan = ModUnderTest.staticCall(FLOOR_GEN, "planExplicit", new Class<?>[]{Map.class, boolean.class},
                    new Object[]{floor, true});
            Object d = part(plan, "decoded");
            String[] names = (String[]) part(d, "nameTable");
            placed += names.length;
            int[] door = (int[]) part(d, "cellDoor");
            // A drawn floor has no wither doors: every third normal one becomes one.
            for (int i = 0, n = 0; i < door.length; i++) {
                if (door[i] == 1 && n++ % 3 == 0) {
                    door[i] = WITHER;
                }
            }
            codes.add(encode(names, (int[]) part(d, "cellRoom"), door, (int[]) part(d, "cellRotation")));
        }
        return new int[]{size.size(), placed};
    }

    private static boolean fits(boolean[] used, int slot, int[] size) {
        int x = slot % 6;
        int z = slot / 6;
        if (x + size[0] > 6 || z + size[1] > 6) {
            return false;
        }
        for (int pass = 0; pass < 2; pass++) {
            for (int dz = 0; dz < size[1]; dz++) {
                for (int dx = 0; dx < size[0]; dx++) {
                    int c = (z + dz) * 6 + x + dx;
                    if (pass == 0 && used[c]) {
                        return false;
                    }
                    used[c] |= pass == 1;
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------------------------------------ helpers

    /** The blocks over the grid: which cells a body passes, and which of those are joined to the open sky. */
    private static final class Sky {
        final int x0 = -202;
        final int z0 = -202;
        final int nx = 195;
        final int nz = 195;
        final int y0;
        final int ny;
        private final BitSet pass;
        private final BitSet out;

        Sky(Minecraft mc) {
            y0 = (Integer) ModUnderTest.staticCall(SIM + "SimAltitude", "minWorldY") - 1;
            ny = (Integer) ModUnderTest.staticCall(SIM + "SimAltitude", "maxWorldY") + 4 - y0;
            pass = new BitSet(nx * ny * nz);
            out = new BitSet(nx * ny * nz);
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int y = 0, i = 0; y < ny; y++) {
                for (int z = 0; z < nz; z++) {
                    for (int x = 0; x < nx; x++, i++) {
                        var s = mc.level.getBlockState(at.set(x0 + x, y0 + y, z0 + z));
                        if (s.isAir() || s.getCollisionShape(mc.level, at).isEmpty()) {
                            pass.set(i);
                        }
                    }
                }
            }
            BitSet shut = doorways();
            int layer = nx * nz;
            int[] open = new int[1 << 16];
            int n = 0;
            for (int i = (ny - 1) * layer; i < ny * layer; i++) {
                if (pass.get(i)) {
                    out.set(i);
                    if (n == open.length) {
                        open = Arrays.copyOf(open, n * 2);
                    }
                    open[n++] = i;
                }
            }
            while (n > 0) {
                int i = open[--n];
                int x = i % nx;
                int z = i / nx % nz;
                int y = i / layer;
                for (int d = 0; d < 6; d++) {
                    int j = switch (d) {
                        case 0 -> x > 0 ? i - 1 : -1;
                        case 1 -> x < nx - 1 ? i + 1 : -1;
                        case 2 -> z > 0 ? i - nx : -1;
                        case 3 -> z < nz - 1 ? i + nx : -1;
                        case 4 -> y > 0 ? i - layer : -1;
                        default -> y < ny - 1 ? i + layer : -1;
                    };
                    if (j >= 0 && pass.get(j) && !out.get(j) && !shut.get(j)) {
                        out.set(j);
                        if (n == open.length) {
                            open = Arrays.copyOf(open, n * 2);
                        }
                        open[n++] = j;
                    }
                }
            }
        }

        /** Every door's opening, one block deep: a room open to the sky must not make its neighbors look open too. */
        private BitSet doorways() {
            BitSet shut = new BitSet(nx * ny * nz);
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            for (int i = 0; i < GRID * GRID; i++) {
                if ((Integer) ModUnderTest.call(layout, "doorType", new Class<?>[]{int.class}, new Object[]{i}) <= 0) {
                    continue;
                }
                BlockPos mid = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{i});
                boolean alongX = i % GRID % 2 == 1;
                for (int t = -1; t <= 1; t++) {
                    boolean roofed = false;
                    for (int y = y0 + ny - 1; y >= y0; y--) {
                        int c = index(mid.getX() + (alongX ? 0 : t), y, mid.getZ() + (alongX ? t : 0));
                        if (!pass.get(c)) {
                            roofed = true;
                        } else if (roofed) {
                            shut.set(c);
                        }
                    }
                }
            }
            return shut;
        }

        private int index(int x, int y, int z) {
            return x < x0 || z < z0 || y < y0 || x >= x0 + nx || z >= z0 + nz || y >= y0 + ny ? -1
                    : ((y - y0) * nz + z - z0) * nx + x - x0;
        }

        boolean pass(int x, int y, int z) {
            int i = index(x, y, z);
            return i < 0 || pass.get(i);
        }

        boolean out(BlockPos p) {
            int i = index(p.getX(), p.getY(), p.getZ());
            return i < 0 || out.get(i);
        }
    }

    private static Method etherwarpable;
    private static Method underCover;

    /** The mod's own {@code TeleportUtils.etherwarpable} or {@code underCover} for one block (looked up once: the sweep asks 500,000 times). */
    private static boolean is(String what, BlockPos b) {
        try {
            if (etherwarpable == null) {
                etherwarpable = Class.forName(TP).getMethod("etherwarpable", BlockPos.class);
                underCover = Class.forName(TP).getMethod("underCover", BlockPos.class);
            }
            return (Boolean) (what.equals("underCover") ? underCover : etherwarpable).invoke(null, b);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object part(Object record, String name) {
        return ModUnderTest.call(record, name, new Class<?>[0], new Object[0]);
    }

    private static String encode(String[] names, int[] room, int[] door, int[] turn) {
        try {
            Class<?> decoded = Class.forName(MAP_CODE + "$Decoded");
            Object d = decoded.getConstructor(String[].class, int[].class, int[].class, int[].class)
                    .newInstance(names, room, door, turn);
            return (String) ModUnderTest.staticCall(MAP_CODE, "encodeDecoded", new Class<?>[]{decoded}, new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static long count(long mark, String a, String b) {
        return LogTap.since(mark).stream().filter(l -> l.contains(a) && l.contains(b)).count();
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
