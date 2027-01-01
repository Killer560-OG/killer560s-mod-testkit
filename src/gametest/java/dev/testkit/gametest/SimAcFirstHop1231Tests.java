package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-ac-firsthop-*</b> (mod firsthop-reaim-1231). A trip planned ahead from a landing 0.05 up, flown once he has
 * settled: its first look can miss from there. {@code settle}: the look misses and only the fine aim still sees the
 * landing, so that warp must go at once and not be planned again. {@code blocked}: nothing sees the landing from where he
 * stands, so the trip is planned anew. {@code plain}: planned from exactly where he stands, as before.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcFirstHop1231Tests implements FabricClientGameTest {

    private static final String SETTLE = "1231-sim-ac-firsthop-settle";
    private static final String BLOCKED = "1231-sim-ac-firsthop-blocked";
    private static final String PLAIN = "1231-sim-ac-firsthop-plain";

    private enum Kind { SETTLE, BLOCKED, PLAIN }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, SETTLE, (c, f, n) -> flight(c, f, n, Kind.SETTLE));
        SimAcAudit1216Kit.run(ctx, BLOCKED, (c, f, n) -> flight(c, f, n, Kind.BLOCKED));
        SimAcAudit1216Kit.run(ctx, PLAIN, (c, f, n) -> flight(c, f, n, Kind.PLAIN));
    }

    private static void flight(ClientGameTestContext ctx, List<String> failures, String name, Kind kind) {
        ctx.waitTicks(20);
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        Vec3 from = kind == Kind.PLAIN ? at : at.add(0, 0.05, 0);
        Object[] way = ctx.computeOnClient(mc -> find(at, from, kind));
        if (way == null) {
            failures.add("setup: no landing of kind " + kind + " from " + at);
            return;
        }
        BlockPos goal = (BlockPos) way[0];
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        int replans = replans(ctx);
        PacketWatch.start();
        ctx.runOnClient(mc -> go(from, goal, (Float) way[1], (Float) way[2], done));
        int firstUse = -1;
        int ticks = 0;
        while (ticks < 100 && done.get() == null) {
            ctx.waitTicks(1);
            ticks++;
            if (firstUse < 0 && PacketWatch.itemUses() > 0) {
                firstUse = ticks;
            }
        }
        PacketWatch.stop();
        replans = replans(ctx) - replans;
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        String line = String.format(Locale.US, "%s: from %s, planned from %s onto %s (%.1f off), yaw %.2f pitch %.2f:"
                        + " first warp on tick %d, done %s on tick %d, %d use(s), planned again %d, at %s", kind, at, from,
                goal.toShortString(), Vec3.atCenterOf(goal).distanceTo(at), way[1], way[2], firstUse, done.get(), ticks,
                PacketWatch.itemUses(), replans, end);
        System.out.println("[" + name + "] " + line);
        for (String l : LogTap.since(mark)) {
            if (l.contains("[Path]")) {
                System.out.println("[" + name + "]   " + l.substring(l.indexOf("[Path]")));
            }
        }
        if (LogTap.since(mark).stream().noneMatch(l -> l.contains("planned ahead"))) {
            failures.add("setup: the path planned ahead was never run: " + line);
        }
        if (done.get() == null || BlockPos.containing(end).below().distManhattan(goal) > 1) {
            failures.add("he did not get to the goal: " + line);
        }
        if (kind == Kind.BLOCKED) {
            if (replans != 1) {
                failures.add("a landing out of sight was not planned again: " + line);
            }
        } else if (replans != 0 || PacketWatch.itemUses() != 1) {
            failures.add("the first warp was thrown away and planned again: " + line);
        } else if (firstUse > 2) {
            failures.add("the first warp went late: " + line);
        }
    }

    /** A landing {@code from} sees that fits {@code kind} from {@code at}: {block, yaw, pitch}; null when none. */
    private static Object[] find(Vec3 at, Vec3 from, Kind kind) {
        double eh = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
        double range = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "hopRange", new Class<?>[]{},
                new Object[]{});
        Vec3 eye = at.add(0, eh, 0);
        java.util.Set<BlockPos> tried = new java.util.HashSet<>();
        for (int pitch = 2; pitch <= 80; pitch++) {
            for (int yaw = 0; yaw < 360; yaw++) {
                BlockPos l = landing(from.add(0, eh, 0), yaw, pitch);
                if (l == null) {
                    continue;
                }
                double d = Vec3.atCenterOf(l).distanceTo(at);
                if (d < 4 || d > 40) {
                    continue;
                }
                if (kind == Kind.PLAIN) {
                    return new Object[]{l, (float) yaw, (float) pitch};
                }
                if (l.equals(landing(eye, yaw, pitch)) || !tried.add(l)
                        || ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                        BlockPos.class, double.class}, new Object[]{eye, l, range + 1.0}) != null) {
                    continue;
                }
                Object fine = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "reaim", new Class<?>[]{Vec3.class,
                        BlockPos.class, double.class, float.class, float.class},
                        new Object[]{eye, l, range + 1.0, (float) yaw, (float) pitch});
                if ((fine != null) == (kind == Kind.SETTLE)) {
                    return new Object[]{l, (float) yaw, (float) pitch};
                }
            }
        }
        return null;
    }

    private static BlockPos landing(Vec3 eye, float yaw, float pitch) {
        Object hit = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherPos", new Class<?>[]{Vec3.class, float.class,
                float.class, double.class}, new Object[]{eye, yaw, pitch, 61.0});
        return (Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{})
                ? (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{}) : null;
    }

    private static int replans(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "firstHopReplans"));
    }

    /** Client thread: a one-warp path planned ahead from {@code from}, then asked for. */
    private static void go(Vec3 from, BlockPos goal, float yaw, float pitch, AtomicReference<String> done) {
        Object node;
        try {
            var ctor = Class.forName(SimAcAudit1216Kit.NODE).getDeclaredConstructor(double.class, double.class,
                    double.class, BlockPos.class, float.class, float.class);
            ctor.setAccessible(true);
            node = ctor.newInstance(from.x, from.y, from.z, BlockPos.containing(from), yaw, pitch);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "offerPreplan", new Class<?>[]{Vec3.class, BlockPos.class,
                int.class, boolean.class, List.class}, new Object[]{from, goal, -1, false, List.of(node)});
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                new Object[]{goal, (Runnable) () -> done.set("done")});
    }
}
