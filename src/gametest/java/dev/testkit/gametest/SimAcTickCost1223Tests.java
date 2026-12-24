package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <b>1223-sim-ac-tickcost</b> - what Auto Clear's choice of the next block to stand on costs the game thread: his log
 * has 65 frames of 20-62 ms in 19 runs, most right after a room's plan of three or more blocks.
 * <p>
 * The larger rooms of one fixed sim F7, {@value #MOBS} mobs in each, the standing places where the rule has the most blocks
 * to try: Auto Clear plans the room, then takes the next block and the trip's block as it does in one tick; then a mob is
 * gone, it plans again and chooses again from the same place. Asserts that every choice is the one the rule gives, worked
 * out here from the level by itself (nearest block that does the job and one warp away, at most 40 tried), and that the
 * same choice asked again costs a third of the first time or less: nothing about which blocks one warp reaches has
 * changed. Cost is what the game thread allocates, which other load on the PC does not move; the times are printed beside it.
 * <p>
 * Two more searches of the same tick: the way on foot back to a block outside the walk search's box (1,268 of the 1,483
 * way-out checks in his log) is answered without a search, and still found at the box's edge; and a searched trip asks
 * whether it may end beside its goal (a block shut in with stone here) only about the block its last warp lands on, never
 * about the one it leaves from.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTickCost1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-tickcost";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String TP = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final int MOBS = 16;
    private static final int PLACES = 5;
    private static final int ROOMS = 4;
    private static final int FIRST_ID = 990_100;
    private static final int TRIES = 40;
    /** LocalPlanner's box and how far beside its goal a trip may end (EtherwarpPathfinder.NEAR_RADIUS). */
    private static final int WALK_BOX = 24;
    private static final int NEAR = 5;
    private static final java.util.regex.Pattern PLANNED =
            java.util.regex.Pattern.compile("(?:running|refused a plan of) (\\d+) warp\\(s\\)");

    /** One tick's choice: the plan block it goes for, the trip's block, and what it cost (the rule: 1 ns when one warp away). */
    private record Pick(int next, BlockPos spot, long bytes, long nanos) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(NAME, "cheat jar only: Auto Clear");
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
        List<String> failures = new ArrayList<>();
        System.setProperty("testkit.mobfloorCode", SimAcKillPlanTests.CODE);
        try {
            SimMobFloorTests.buildMobFloor(ctx, new ArrayList<>(), new ArrayList<>());
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(SIM_MOBS, "clear", new Class<?>[]{Minecraft.class}, new Object[]{mc});
            });
            ctx.waitTicks(100);
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            System.clearProperty("testkit.mobfloorCode");
            ctx.runOnClient(mc -> {
                discard(mc);
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{true});
                mc.options.renderDistance().set(renderBefore);
            });
            SimMobFloorTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        println("PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        List<Integer> rooms = ctx.computeOnClient(mc -> largestRooms());
        long first = 0;
        long second = 0;
        long firstNanos = 0;
        long secondNanos = 0;
        long worst = 0;
        int picks = 0;
        int[] tried = {0};
        for (int room : rooms) {
            List<BlockPos> stands = ctx.computeOnClient(mc -> stands(mc, room));
            List<BlockPos> mobs = spread(stands, MOBS, 6);
            List<BlockPos> spots = spread(stands, 60, 4);
            String name = ctx.computeOnClient(mc -> name(room));
            if (mobs.size() < MOBS / 2 || spots.size() < PLACES) {
                println(name + ": " + stands.size() + " stand blocks, " + mobs.size() + " mob spots, " + spots.size()
                        + " places - not used");
                continue;
            }
            for (BlockPos place : hardest(ctx, room, name, mobs, spots)) {
                Vec3 feet = feetOn(place);
                ctx.runOnClient(mc -> put(mc, mobs));
                Pick[] got = new Pick[2];
                Pick[] again = new Pick[2];
                Pick[] want = new Pick[2];
                String[] plan = new String[2];
                for (int go = 0; go < 2; go++) {
                    int n = go;
                    ctx.runOnClient(mc -> {
                        if (n == 1) {
                            mc.level.removeEntity(FIRST_ID, Entity.RemovalReason.DISCARDED);
                        }
                        set("coverIds", null);
                        plan(mc, feet, room);
                    });
                    ctx.waitTicks(6);   // the rest of a cut scan comes from another thread and is taken by the next call
                    ctx.runOnClient(mc -> {
                        plan(mc, feet, room);
                        got[n] = choose(mc, feet);
                        again[n] = choose(mc, feet);
                        want[n] = byTheRule(mc, feet, tried);
                        plan[n] = ((List<?>) get("coverSpots")).size() + " blocks of " + ((long[]) get("coverAllKeys")).length;
                    });
                }
                for (int go = 0; go < 2; go++) {
                    picks++;
                    for (Pick g : List.of(got[go], again[go])) {
                        if (g.next() != want[go].next() || !g.spot().equals(want[go].spot())) {
                            failures.add(name + " from " + place.toShortString() + ", choice " + (go + 1) + (g == got[go] ? ""
                                    : " asked again") + ": went for plan block " + g.next() + " at " + g.spot().toShortString()
                                    + ", the rule gives " + want[go].next() + " at " + want[go].spot().toShortString());
                        }
                    }
                    first += got[go].bytes();
                    second += again[go].bytes();
                    firstNanos += got[go].nanos();
                    secondNanos += again[go].nanos();
                    worst = Math.max(worst, Math.max(got[go].nanos(), again[go].nanos()));
                }
                println(String.format(Locale.US, "%s from %s: plan %s, then %s; choice %,d KB in %.1f ms, asked again %,d KB,"
                                + " after a mob less %,d KB in %.1f ms, asked again %,d KB", name, place.toShortString(), plan[0],
                        plan[1], got[0].bytes() / 1024, got[0].nanos() / 1e6, again[0].bytes() / 1024,
                        got[1].bytes() / 1024, got[1].nanos() / 1e6, again[1].bytes() / 1024));
            }
        }
        println(String.format(Locale.US, "SUMMARY %d choices, %d blocks to try by the rule: %,d KB in %.1f ms, the same asked"
                        + " again %,d KB in %.1f ms, worst %.1f ms", picks, tried[0], first / 1024,
                firstNanos / 1e6, second / 1024, secondNanos / 1e6, worst / 1e6));
        if (picks < 12 || tried[0] < 200) {
            failures.add("only " + picks + " choices with " + tried[0] + " blocks to try - the search was not exercised");
        }
        if (second * 3 > first) {
            failures.add(String.format(Locale.US, "the same choice asked again costs %,d KB against %,d KB for the first time:"
                    + " the same rays are cast again", second / 1024, first / 1024));
        }
        List<List<BlockPos>> floor = new ArrayList<>();
        for (int room : rooms) {
            floor.add(ctx.computeOnClient(mc -> stands(mc, room)));
        }
        ctx.runOnClient(mc -> walks(mc, floor, failures));
        nearLandings(ctx, floor, failures);
    }

    /** The {@value #PLACES} of {@code spots} where the rule tries the most blocks and still ends on one a warp away. */
    private static List<BlockPos> hardest(ClientGameTestContext ctx, int room, String name, List<BlockPos> mobs,
                                          List<BlockPos> spots) {
        ctx.runOnClient(mc -> {
            put(mc, mobs);
            set("coverIds", null);
            plan(mc, feetOn(spots.get(0)), room);
        });
        ctx.waitTicks(6);
        Map<BlockPos, Integer> tries = new HashMap<>();
        ctx.runOnClient(mc -> {
            plan(mc, feetOn(spots.get(0)), room);
            for (BlockPos p : spots) {
                int[] n = {0};
                Pick by = byTheRule(mc, feetOn(p), n);
                tries.put(p, by.nanos() > 0 ? n[0] : 0);
            }
        });
        List<BlockPos> out = new ArrayList<>(spots);
        out.sort(Comparator.comparingInt((BlockPos p) -> -tries.get(p)));
        out = out.subList(0, PLACES);
        println(name + ": of " + spots.size() + " places, the rule tries " + out.stream().map(tries::get).toList()
                + " block(s) from the ones used");
        return out;
    }

    private static Vec3 feetOn(BlockPos stand) {
        return new Vec3(stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
    }

    private static void put(Minecraft mc, List<BlockPos> mobs) {
        discard(mc);
        for (int i = 0; i < mobs.size(); i++) {
            zombie(mc, FIRST_ID + i, mobs.get(i));
        }
    }

    /** Client thread: ways on foot to blocks outside the search's box (none, and no search), and one that ends at its edge. */
    private static void walks(Minecraft mc, List<List<BlockPos>> floor, List<String> failures) {
        var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        int asked = 0;
        long bytes = 0;
        long nanos = 0;
        for (int r = 0; r < floor.size(); r++) {
            BlockPos goal = floor.get((r + 1) % floor.size()).get(0);
            for (BlockPos from : spread(floor.get(r), 4, 14)) {
                if (Math.max(Math.abs(goal.getX() - from.getX()), Math.abs(goal.getZ() - from.getZ())) <= WALK_BOX + 1) {
                    continue;
                }
                asked++;
                long b = threads.getCurrentThreadAllocatedBytes();
                long t = System.nanoTime();
                boolean way = walkExists(mc, from, goal);
                nanos += System.nanoTime() - t;
                bytes += threads.getCurrentThreadAllocatedBytes() - b;
                if (way) {
                    failures.add("a way on foot from " + from.toShortString() + " to " + goal.toShortString()
                            + ", outside the search's box");
                }
            }
        }
        println(String.format(Locale.US, "WALKS %d to a block outside the box: %,d KB in %.1f ms", asked, bytes / 1024,
                nanos / 1e6));
        if (asked < 8) {
            failures.add("only " + asked + " ways on foot to a block outside the box were asked");
        } else if (bytes > asked * 65_536L) {
            failures.add(String.format(Locale.US, "%d ways on foot to blocks outside the search's box cost %,d KB in %.1f ms:"
                    + " the whole box is searched for nothing", asked, bytes / 1024, nanos / 1e6));
        }
        for (List<BlockPos> stands : floor) {
            Set<BlockPos> set = new java.util.HashSet<>(stands);
            for (BlockPos from : stands) {
                int n = 1;
                while (n <= WALK_BOX && set.contains(from.offset(n, 0, 0))) {
                    n++;
                }
                if (n > WALK_BOX) {
                    BlockPos edge = from.offset(WALK_BOX + 1, 0, 0);
                    println("EDGE from " + from.toShortString() + " to " + edge.toShortString());
                    if (!walkExists(mc, from, edge)) {
                        failures.add("no way on foot along a straight floor from " + from.toShortString() + " to the edge of the"
                                + " box, " + edge.toShortString());
                    }
                    return;
                }
            }
        }
        failures.add("no straight floor of " + WALK_BOX + " blocks to try the box's edge on");
    }

    private static boolean walkExists(Minecraft mc, BlockPos from, BlockPos goal) {
        return (Boolean) ModUnderTest.staticCall("com.killer560.hub.pathfinding.ShortWalk", "walkExists", new Class<?>[]{
                net.minecraft.world.level.Level.class, LocalPlayer.class, BlockPos.class, BlockPos.class},
                new Object[]{mc.level, mc.player, from, goal});
    }

    /**
     * Trips of two warps or more to blocks he can land on, and one to a block shut in with stone: what the caller is asked
     * about is a landing beside the goal. The trips are held before their first warp and dropped: he goes nowhere.
     */
    private static void nearLandings(ClientGameTestContext ctx, List<List<BlockPos>> floor, List<String> failures) {
        int far = 0;
        int beside = 0;
        for (List<BlockPos> stands : floor) {
            List<BlockPos> spots = spread(stands, 7, 14);
            for (int i = 0; i + 1 < spots.size(); i++) {
                BlockPos place = spots.get(i);
                boolean shut = i + 2 == spots.size();
                BlockPos goal = spots.get(i + 1).below();
                if (shut) {
                    shutIn(ctx, goal);
                }
                List<BlockPos> asked = Collections.synchronizedList(new ArrayList<>());
                java.util.function.Predicate<BlockPos> veto = b -> {
                    asked.add(b.immutable());
                    return shut;
                };
                long mark = LogTap.mark();
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(EXEC, "cancel");
                    ModUnderTest.staticCall(EXEC, "setHold", new Class<?>[]{boolean.class}, new Object[]{true});
                    at(mc, new Vec3(place.getX() + 0.5, place.getY(), place.getZ() + 0.5), () -> ModUnderTest.staticCall(EXEC,
                            "etherPathFast", new Class<?>[]{BlockPos.class, Runnable.class,
                                    java.util.function.Predicate.class}, new Object[]{goal, null, veto}));
                });
                ctx.waitTicks(12);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(EXEC, "cancel"));
                String said = "";
                int warps = 0;
                for (String l : LogTap.since(mark)) {
                    java.util.regex.Matcher m = PLANNED.matcher(l);
                    if (m.find()) {
                        said = l.replaceAll("^.*?\\[Path\\]", "[Path]");
                        warps = Integer.parseInt(m.group(1));
                    }
                }
                println("TRIP from " + place.toShortString() + " to " + goal.toShortString() + (shut ? ", shut in" : "")
                        + ": asked about " + asked + "; " + said);
                if (warps > 1 && !shut) {
                    far++;
                }
                for (BlockPos b : asked) {
                    boolean near = Math.abs(b.getX() - goal.getX()) <= NEAR && Math.abs(b.getY() - goal.getY()) <= NEAR
                            && Math.abs(b.getZ() - goal.getZ()) <= NEAR;
                    if (!near || b.equals(goal)) {
                        failures.add("a trip of " + warps + " warp(s) to " + goal.toShortString() + " asked whether it may end on "
                                + b.toShortString() + ", which is no landing beside its goal");
                    } else if (said.contains("refused a plan of")) {
                        beside++;
                    }
                }
            }
        }
        if (far < 4 || beside < 1) {
            failures.add("only " + far + " trips of two warps or more, " + beside + " refused beside their goal - not exercised");
        }
    }

    /** Stone all around {@code goal} and the two blocks of air over it: nothing lands on it, blocks beside it are left. */
    private static void shutIn(ClientGameTestContext ctx, BlockPos goal) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (BlockPos p : BlockPos.betweenClosed(goal.offset(-1, -1, -1), goal.offset(1, 3, 1))) {
                    boolean column = p.getX() == goal.getX() && p.getZ() == goal.getZ();
                    if (!column || p.getY() < goal.getY() || p.getY() > goal.getY() + 2) {
                        server.overworld().setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                    }
                }
            });
        });
        ctx.waitTicks(10);
    }

    // ---- Auto Clear's own choice ------------------------------------------------------------------------

    /** Client thread: plans the room for the mobs put there, seen from {@code feet}. */
    private static void plan(Minecraft mc, Vec3 feet, int room) {
        List<Entity> mobs = new ArrayList<>();
        for (int i = 0; i < MOBS; i++) {
            Entity e = mc.level.getEntity(FIRST_ID + i);
            if (e != null) {
                mobs.add(e);
            }
        }
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        at(mc, feet, () -> call("planRepositions", mc, mc.player, mobs,
                ModUnderTest.enumValue("com.killer560.hub.autoclear.AutoClearConfig$Weapon", "HYPERION"), layout, room));
    }

    /** Client thread: the plan block it goes for next, then the block of the trip there, asked twice as a trip's tick does. */
    private static Pick choose(Minecraft mc, Vec3 feet) {
        set("nextBlockKey", Long.MIN_VALUE);
        set("targetId", -1);
        Object[] out = new Object[2];
        long[] cost = new long[2];
        at(mc, feet, () -> {
            var threads = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
            long bytes = threads.getCurrentThreadAllocatedBytes();
            long t = System.nanoTime();
            int next = (Integer) call("nextPlanBlock", mc.player);
            set("targetId", target(next));
            BlockPos planned = (BlockPos) ((List<?>) get("coverSpots")).get(next);
            call("preferOneWarp", mc, mc.player.position(), planned, true);
            out[1] = call("preferOneWarp", mc, mc.player.position(), planned, true);
            cost[1] = System.nanoTime() - t;
            cost[0] = threads.getCurrentThreadAllocatedBytes() - bytes;
            out[0] = next;
        });
        return new Pick((Integer) out[0], (BlockPos) out[1], cost[0], cost[1]);
    }

    @SuppressWarnings("unchecked")
    private static int target(int next) {
        return Collections.min(((List<Set<Integer>>) get("coverMobs")).get(next));
    }

    /** Runs {@code body} with the client's player at {@code feet} and puts him back: nothing of it reaches the server. */
    private static void at(Minecraft mc, Vec3 feet, Runnable body) {
        LocalPlayer p = mc.player;
        Vec3 was = p.position();
        p.setPos(feet.x, feet.y, feet.z);
        try {
            body.run();
        } finally {
            p.setPos(was.x, was.y, was.z);
        }
    }

    // ---- the same choice by the rule ---------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static Pick byTheRule(Minecraft mc, Vec3 feet, int[] tried) {
        List<BlockPos> spots = (List<BlockPos>) get("coverSpots");
        Map<BlockPos, Boolean> seen = new HashMap<>();
        double hop = Math.max(1.0, ((Number) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor",
                "hopRange")).doubleValue());
        Vec3 eye = feet.add(0, ((Number) ModUnderTest.staticCall(TP, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true})).doubleValue(), 0);
        int best = 0;
        int bestWarps = Integer.MAX_VALUE;
        for (int i = 0; i < spots.size() && bestWarps > 1; i++) {
            BlockPos b = spots.get(i);
            int w = oneWarp(eye, b, hop, seen) ? 1
                    : Math.max(2, (int) Math.ceil(eye.distanceTo(Vec3.atCenterOf(b)) / hop) + 1);
            if (w > 1 && prefer(mc, feet, eye, hop, b, -1, seen, tried) != b) {
                w = 1;
            }
            if (w < bestWarps) {
                bestWarps = w;
                best = i;
            }
        }
        BlockPos spot = prefer(mc, feet, eye, hop, spots.get(best), target(best), seen, tried);
        return new Pick(best, spot, 0, oneWarp(eye, spot, hop, seen) ? 1 : 0);
    }

    private static BlockPos prefer(Minecraft mc, Vec3 feet, Vec3 eye, double hop, BlockPos planned, int target,
                                   Map<BlockPos, Boolean> seen, int[] tried) {
        long[] keys = (long[]) get("coverAllKeys");
        long[] masks = (long[]) get("coverAllMasks");
        int[] ids = (int[]) get("coverAllMobIds");
        int at = -1;
        for (int i = 0; i < keys.length && at < 0; i++) {
            at = keys[i] == planned.asLong() ? i : -1;
        }
        if (at < 0 || oneWarp(eye, planned, hop, seen)) {
            return planned;
        }
        long need = 0;
        long bit = 0;
        for (int j = 0; j < ids.length; j++) {
            Entity e = mc.level.getEntity(ids[j]);
            if ((masks[at] & 1L << j) != 0 && e != null && e.isAlive()) {
                need |= 1L << j;
            }
            bit |= ids[j] == target ? 1L << j : 0;
        }
        if (need == 0) {
            return planned;
        }
        long all = need;
        Comparator<Integer> near = Comparator.comparingDouble(i -> Vec3.atCenterOf(BlockPos.of(keys[i])).distanceToSqr(feet));
        BlockPos under = BlockPos.containing(feet).below();
        List<List<Integer>> passes = new ArrayList<>();
        List<Integer> whole = new ArrayList<>();
        List<Integer> part = new ArrayList<>();
        for (int i = 0; i < keys.length; i++) {
            if (i != at && (masks[i] & need) == need) {
                whole.add(i);
            }
            if (i != at && (masks[i] & bit) != 0) {
                part.add(i);
            }
        }
        whole.sort(near);
        passes.add(whole);
        if ((need & bit) != 0 && Long.bitCount(need) > 1) {
            part.sort(Comparator.comparingInt((Integer i) -> -Long.bitCount(masks[i] & all)).thenComparing(near));
            passes.add(part);
        }
        for (List<Integer> pass : passes) {
            for (int i : pass.subList(0, Math.min(TRIES, pass.size()))) {
                BlockPos b = BlockPos.of(keys[i]);
                if (pass == part && Long.bitCount(masks[i] & need) * 2 < Long.bitCount(need)) {
                    break;
                }
                tried[0]++;
                if (!b.equals(under) && oneWarp(eye, b, hop, seen)) {
                    return b;
                }
            }
        }
        return planned;
    }

    /** Whether a sneaking look from {@code eye} at one of the mod's points on {@code to}'s faces lands on it. */
    private static boolean oneWarp(Vec3 eye, BlockPos to, double hop, Map<BlockPos, Boolean> seen) {
        return seen.computeIfAbsent(to, b -> {
            if (eye.distanceTo(Vec3.atCenterOf(b)) > hop + 1.0) {
                return false;
            }
            for (double[] o : (double[][]) field(TP, "AIM_POINTS")) {
                Vec3 p = new Vec3(b.getX() + o[0], b.getY() + o[1], b.getZ() + o[2]);
                Object hit = ModUnderTest.staticCall(TP, "traverseVoxels", new Class<?>[]{double.class, double.class,
                        double.class, double.class, double.class, double.class, boolean.class}, new Object[]{eye.x, eye.y,
                        eye.z, p.x, p.y, p.z, true});
                if (!b.equals(component(hit, "pos"))) {
                    continue;
                }
                Object look = ModUnderTest.staticCall(TP, "getDirection", new Class<?>[]{Vec3.class, Vec3.class},
                        new Object[]{eye, p});
                if ((Boolean) ModUnderTest.staticCall(TP, "landsOn", new Class<?>[]{Vec3.class, float.class, float.class,
                        double.class, BlockPos.class}, new Object[]{eye, component(look, "yaw"),
                        component(look, "pitch"), hop + 1.0, b})) {
                    return true;
                }
            }
            return false;
        });
    }

    private static Object component(Object record, String name) {
        return ModUnderTest.call(record, name, new Class<?>[]{}, new Object[]{});
    }

    // ---- the floor -----------------------------------------------------------------------------------------

    /** The floor's {@value #ROOMS} rooms with the most tiles. */
    private static List<Integer> largestRooms() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int count = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[]{}, new Object[]{});
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            out.add(i);
        }
        out.sort(Comparator.comparingInt(r -> -tiles(layout, r).length));
        return new ArrayList<>(out.subList(0, Math.min(ROOMS, out.size())));
    }

    private static int[] tiles(Object layout, int room) {
        return (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
    }

    private static String name(int room) {
        return (String) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "current"), "name", new Class<?>[]{int.class},
                new Object[]{room});
    }

    /** The blocks of the room's client copy he could stand on (his feet's block), all heights near the map's. */
    private static List<BlockPos> stands(Minecraft mc, int room) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        List<BlockPos> out = new ArrayList<>();
        for (int tile : tiles(layout, room)) {
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            for (int x = c.getX() - 14; x <= c.getX() + 14; x++) {
                for (int z = c.getZ() - 14; z <= c.getZ() + 14; z++) {
                    for (int y = c.getY() - 14; y <= c.getY() + 14; y++) {
                        BlockPos p = new BlockPos(x, y, z);
                        if (mc.level.getBlockState(p.below()).isSolidRender() && mc.level.getBlockState(p).isAir()
                                && mc.level.getBlockState(p.above()).isAir() && mc.level.getBlockState(p.above(2)).isAir()) {
                            out.add(p);
                        }
                    }
                }
            }
        }
        return out;
    }

    /** Up to {@code want} of {@code from}, taken evenly over the list and at least {@code apart} from each other. */
    private static List<BlockPos> spread(List<BlockPos> from, int want, double apart) {
        List<BlockPos> out = new ArrayList<>();
        int step = 97;
        for (int i = 0, k = 0; i < from.size() && out.size() < want; i++, k = (k + step) % from.size()) {
            BlockPos p = from.get(k);
            if (out.stream().allMatch(o -> o.distSqr(p) >= apart * apart)) {
                out.add(p);
            }
        }
        return out;
    }

    private static void zombie(Minecraft mc, int id, BlockPos at) {
        Entity m = new net.minecraft.world.entity.monster.zombie.Zombie(dev.testkit.compat.McEntities.ZOMBIE, mc.level);
        m.setId(id);
        m.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        mc.level.addEntity(m);
    }

    private static void discard(Minecraft mc) {
        for (int i = 0; i < MOBS && mc.level != null; i++) {
            if (mc.level.getEntity(FIRST_ID + i) != null) {
                mc.level.removeEntity(FIRST_ID + i, Entity.RemovalReason.DISCARDED);
            }
        }
    }

    // ---- Auto Clear's private state ---------------------------------------------------------------------------

    private static final Map<String, Method> METHODS = new HashMap<>();

    private static Object call(String method, Object... args) {
        try {
            Method m = METHODS.get(method);
            if (m == null) {
                for (Method each : Class.forName(AUTO).getDeclaredMethods()) {
                    if (each.getName().equals(method) && each.getParameterCount() == args.length) {
                        m = each;
                    }
                }
                m.setAccessible(true);
                METHODS.put(method, m);
            }
            return m.invoke(null, args);
        } catch (InvocationTargetException e) {
            throw new AssertionError(method + " threw " + e.getCause(), e.getCause());
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(method, e);
        }
    }

    private static Object get(String field) {
        return field(AUTO, field);
    }

    private static Object field(String type, String field) {
        try {
            Field f = Class.forName(type).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(type + "." + field, e);
        }
    }

    private static void set(String field, Object value) {
        try {
            Field f = Class.forName(AUTO).getDeclaredField(field);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(field, e);
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
