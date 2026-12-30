package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1225-sim-ac-hitchlanding</b> (mod ac-hitchlanding-1225). After a frozen frame the client runs up to ten ticks in one
 * frame, no packet handled between them. A path's warp sent in the first of them was judged lost by the sixth, banned and
 * sent again (his 12-24 22:19:26, ten ticks in 99 ms). The gametest draws one frame per tick, so the START handlers of nine
 * more ticks are run at the end of the tick the warp went in. Trip 1 only measures a landing (the deadline is the slowest
 * recent one and three ticks); trips 2 and 3 get the nine ticks and must land on their one use.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcHitchLanding1225Tests implements FabricClientGameTest {

    private static final String NAME = "1225-sim-ac-hitchlanding";
    private static final int CAUGHT_UP = 9;
    /** Client thread: the next tick that has sent a use is followed at once by {@link #CAUGHT_UP} more. */
    private static boolean freeze;
    private static boolean inFlight;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, NAME, (c, failures, name) -> {
            c.runOnClient(m -> ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                if (!freeze || PacketWatch.itemUses() == 0) {
                    return;
                }
                freeze = false;
                inFlight = (Boolean) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "warpInFlight");
                for (int i = 0; i < CAUGHT_UP; i++) {
                    ClientTickEvents.START_CLIENT_TICK.invoker().onStartTick(mc);
                }
            }));
            for (int trip = 1; trip <= 3; trip++) {
                trip(c, failures, trip);
            }
        });
    }

    private static void trip(ClientGameTestContext ctx, List<String> failures, int trip) {
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        Object[] way = ctx.computeOnClient(mc -> sight(at, at));
        if (way == null) {
            failures.add("trip " + trip + ": setup: no landing in sight from " + at);
            return;
        }
        BlockPos goal = (BlockPos) way[0];
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        PacketWatch.start();
        ctx.runOnClient(mc -> {
            freeze = trip > 1;
            inFlight = false;
            go(at, goal, List.of(node(at, (Float) way[1], (Float) way[2])), done);
        });
        int ticks = 0;
        for (; ticks < 80 && done.get() == null; ticks++) {
            ctx.waitTicks(1);
        }
        PacketWatch.stop();
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        boolean caughtUp = ctx.computeOnClient(mc -> inFlight && !freeze);
        ctx.runOnClient(mc -> freeze = false);
        String line = String.format(Locale.US, "trip %d to %s: %s %d tick(s) after the go, %d use(s), nine ticks caught up with it in flight %s, at %s",
                trip, goal.toShortString(), done.get(), ticks, PacketWatch.itemUses(), caughtUp, end);
        System.out.println("[" + NAME + "] " + line);
        if (trip > 1 && !caughtUp) {
            failures.add("setup: no ticks were caught up while the warp was in flight: " + line);
        }
        if (logged(mark, "never landed") || PacketWatch.itemUses() != 1) {
            failures.add("a warp in flight was judged lost inside one frame: " + line);
        }
        if (done.get() == null || BlockPos.containing(end).below().distManhattan(goal) > 1) {
            failures.add("he did not get to the goal: " + line);
        }
        ctx.waitTicks(10);
    }

    /** A block 8 to 30 off that a warp from {@code from} lands on and one from {@code also} reaches too: {block, yaw, pitch}; null when none. */
    private static Object[] sight(Vec3 from, Vec3 also) {
        double eh = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class}, new Object[]{true});
        double range = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "hopRange", new Class<?>[]{}, new Object[]{});
        for (int pitch = 5; pitch <= 75; pitch += 5) {
            for (int yaw = 0; yaw < 360; yaw += 10) {
                BlockPos l = landing(from, yaw, pitch);
                double d = l == null ? 0 : Vec3.atCenterOf(l).distanceTo(from);
                if (d >= 8 && d <= 30 && ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                        BlockPos.class, double.class}, new Object[]{also.add(0, eh, 0), l, range + 1.0}) != null) {
                    return new Object[]{l, (float) yaw, (float) pitch};
                }
            }
        }
        return null;
    }

    /** Client thread: a block 8 to 30 off that one warp from {@code from} lands on, or null. */
    static BlockPos landingInSight(Vec3 from) {
        Object[] way = sight(from, from);
        return way == null ? null : (BlockPos) way[0];
    }

    private static BlockPos landing(Vec3 feet, float yaw, float pitch) {
        double eh = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class}, new Object[]{true});
        Object hit = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherPos", new Class<?>[]{Vec3.class, float.class, float.class,
                double.class}, new Object[]{feet.add(0, eh, 0), yaw, pitch, 61.0});
        return (Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{})
                ? (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{}) : null;
    }

    private static Object node(Vec3 at, float yaw, float pitch) {
        try {
            var ctor = Class.forName(SimAcAudit1216Kit.NODE).getDeclaredConstructor(double.class, double.class, double.class,
                    BlockPos.class, float.class, float.class);
            ctor.setAccessible(true);
            return ctor.newInstance(at.x, at.y, at.z, BlockPos.containing(at), yaw, pitch);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Client thread: the path {@code nodes} planned ahead to {@code goal}, then asked for. */
    private static void go(Vec3 from, BlockPos goal, List<Object> nodes, AtomicReference<String> done) {
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "offerPreplan", new Class<?>[]{Vec3.class, BlockPos.class, int.class,
                boolean.class, List.class}, new Object[]{from, goal, -1, false, nodes});
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                new Object[]{goal, (Runnable) () -> done.set("done")});
    }

    private static boolean logged(long mark, String text) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(text));
    }
}
