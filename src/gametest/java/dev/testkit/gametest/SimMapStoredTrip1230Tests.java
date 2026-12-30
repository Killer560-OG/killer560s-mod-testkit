package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1230-sim-map-storedwarps (mod tripwarps-1230). A trip of TripCache was planned on the quick floor graph while a press
 * already looked at the full one (warm once, re-warming or still growing): the stored trip was 1-2 warps longer in nearly
 * half of such trips, and it was flown. On generated sim F7s, from the gate's opening until the full graph is warm and a
 * while after, stored trips the mod would fly are drawn at random and planned again as a press would plan them, at once
 * and on the same planner thread, each once. Few may be longer ({@link #MAX_LONGER}: the graph grows by up to a tenth
 * before a trip is planned again). The full graph must have been known and not warm for at least {@link #MIN_JUDGED} of
 * them, or the case proves nothing.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMapStoredTrip1230Tests implements FabricClientGameTest {

    private static final String NAME = "1230-sim-map-storedwarps";
    private static final int FLOORS = 3;
    private static final int MIN_JUDGED = 60;
    /** Of the trips compared while the full graph was known and not warm. */
    private static final double MAX_LONGER = 0.05;
    private static final java.util.Set<Object> SEEN = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
    private static final String PKG = "com.killer560.hub.livemap.autoclear.";

    private static int judged;
    private static int judgedKnown;
    private static final List<String> LONGER = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(NAME, "cheat feature, not in a legit jar");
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
        SimMapPrecomputeTests.configure(ctx);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        try {
            for (int f = 1; f <= FLOORS; f++) {
                try {
                    floor(ctx, f);
                } finally {
                    SimMapPrecomputeTests.leaveSim(ctx);
                }
            }
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
        println(judged + " stored trip(s) planned again, " + judgedKnown + " of them with the full graph known and not warm; "
                + LONGER.size() + " longer than the press's plan");
        if (judgedKnown < MIN_JUDGED) {
            throw new AssertionError(NAME + ": only " + judgedKnown + " stored trip(s) were compared while the full graph was"
                    + " known and not warm, want at least " + MIN_JUDGED);
        }
        if (LONGER.size() > MAX_LONGER * judgedKnown) {
            throw new AssertionError(NAME + ": " + LONGER.size() + " stored trip(s) longer than a press plans: "
                    + String.join("; ", LONGER.subList(0, Math.min(6, LONGER.size()))));
        }
        println("PASS");
    }

    private static void floor(ClientGameTestContext ctx, int f) {
        SimMapPrecomputeTests.enterFloor(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "isRunning"), 400);
        Random random = new Random(1230L + f);
        int at = judged;
        int warmTicks = 0;
        for (int t = 0; t < 900 && warmTicks < 100; t++) {
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PKG + "EtherwarpPathfinder", "fullWarm"))) {
                warmTicks++;
            }
            compare(ctx, random);
        }
        println("floor " + f + ": " + (judged - at) + " trip(s) compared, longer so far " + LONGER.size());
    }

    /** One stored trip the mod would fly now against the press's own plan of it. */
    private static void compare(ClientGameTestContext ctx, Random random) {
        AtomicReference<String> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object e = draw(random);
            if (e == null) {
                done.set("");
                return;
            }
            SEEN.add(e);
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            Object cfg = ModUnderTest.staticCall(PKG + "ClearExecutor", "pathConfig");
            double range = (Double) ModUnderTest.staticCall(PKG + "ClearExecutor", "hopRange");
            Runnable job = () -> {
                String out = "";
                try {
                    if (flyable(e)) {
                        out = judge(e, cfg, range, layout);
                    }
                } catch (RuntimeException ex) {
                    println("a comparison failed: " + ex);
                } finally {
                    done.set(out);
                }
            };
            ModUnderTest.staticCall(PKG + "ClearExecutor", "onPlanner", new Class<?>[]{Runnable.class}, new Object[]{job});
        });
        ctx.waitFor(mc -> done.get() != null, 600);
        if (!done.get().isEmpty()) {
            LONGER.add(done.get());
            println("LONGER: " + done.get());
        }
        ctx.waitTicks(1);
    }

    /** Planner thread. "" when the stored trip is as short as the press's plan (or is no longer one to fly). */
    private static String judge(Object e, Object cfg, double range, Object layout) {
        Object goal = field(e, "goal");
        Vec3 from = (Vec3) field(e, "from");
        BlockPos to = (BlockPos) call(goal, "to");
        int tile = (Integer) call(goal, "tileIdx");
        boolean exact = (Boolean) call(goal, "exact");
        boolean warm = (Boolean) ModUnderTest.staticCall(PKG + "EtherwarpPathfinder", "fullWarm");
        boolean known = !warm && known();
        Object path = tile < 0 ? ModUnderTest.staticCall(PKG + "EtherwarpPathfinder", "findDungeonPath",
                new Class<?>[]{Vec3.class, BlockPos.class, cfg.getClass(), double.class, layout.getClass(), boolean.class},
                new Object[]{from, to, cfg, range, layout, exact})
                : ModUnderTest.staticCall(PKG + "EtherwarpPathfinder", "findDungeonPathToTile",
                new Class<?>[]{Vec3.class, BlockPos.class, int.class, cfg.getClass(), double.class, layout.getClass()},
                new Object[]{from, to, tile, cfg, range, layout});
        if (path == null || !flyable(e)) {
            return "";   // the world or the graph moved on meanwhile: the mod would plan it again too
        }
        judged++;
        judgedKnown += known ? 1 : 0;
        int fresh = ((List<?>) path).size();
        int stored = (Integer) call(e, "warps");
        return fresh > 0 && stored > fresh ? String.format(Locale.US, "%d stored, %d planned as a press (goal %s, full graph %s)",
                stored, fresh, tile < 0 ? to.toShortString() : "tile " + tile, warm ? "warm" : known ? "known" : "cold") : "";
    }

    /** A stored trip drawn at random that a press would fly now, or null. Client thread. */
    private static Object draw(Random random) {
        List<Object> all = new ArrayList<>();
        for (Object byFrom : ((Map<?, ?>) staticField("TripCache", "TRIPS")).values()) {
            for (Object e : ((Map<?, ?>) byFrom).values()) {
                if (!SEEN.contains(e) && flyable(e)) {
                    all.add(e);
                }
            }
        }
        return all.isEmpty() ? null : all.get(random.nextInt(all.size()));
    }

    /** Neither from before the last block change nor one the mod itself plans again before it is flown. */
    private static boolean flyable(Object e) {
        return !(Boolean) call(e, "stale") && !(Boolean) call(e, "outgrown");
    }

    /** Whether the full graph has been warm once: a press looks at it from then on. */
    private static boolean known() {
        Object graphs = staticField("EtherwarpPathfinder", "graph");
        return graphs != null && (Boolean) call(field(graphs, "full"), "warmedOnce");
    }

    private static Object call(Object o, String name) {
        return ModUnderTest.call(o, name, new Class<?>[]{}, new Object[]{});
    }

    private static Object staticField(String cls, String name) {
        try {
            Field f = Class.forName(PKG + cls).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object field(Object o, String name) {
        try {
            Field f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
