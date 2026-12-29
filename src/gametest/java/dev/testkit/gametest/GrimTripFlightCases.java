package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * 62-argrim-1229-tripflight-same-map (mod trip-warpinflight-1229, killer560's clear): a map trip pressed in the tick a
 * route's warp goes out was planned from where he stood, and its first warps were cast from the warp's landing instead.
 * On a 200 ms round trip the trip must start from the landing: one trip warp, no new search, he ends on the goal.
 */
final class GrimTripFlightCases {

    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String TRIP = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String ROUTES = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static boolean hooked;
    /** The goal to press at the end of the tick the route's warp goes out; client thread. */
    private static BlockPos armed;
    private static int pressedTick = -1;

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (armed != null && newestWarp() != null) {
                BlockPos goal = armed;
                armed = null;
                pressedTick = PacketTrace.tickCount() - 1;
                ModUnderTest.staticCall(ROUTES, "cancelForInteractiveMap", new Class<?>[]{String.class}, new Object[]{"map"});
                ModUnderTest.staticCall(TRIP, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                        new Object[]{goal, null});
            }
        });
    }

    private static Object newestWarp() {
        try {
            var f = Class.forName(EXECUTOR).getDeclaredField("newestWarp");
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("RouteExecutor.newestWarp", e);
        }
    }

    static void mapPress(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        GrimAutoRoutesTests.writeRoute(ctx, List.of(GrimAutoRoutesTests.ew(6, 6, 14, 6, true)));
        ctx.runOnClient(mc -> hook());
        try {
            GrimAutoRoutesTests.ensureInRoom(ctx);
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
            JsonObject before = GrimAutoRoutesTests.stats();
            BlockPos goal = ctx.computeOnClient(mc -> GrimAutoRoutesTests.real(
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 22,
                    GrimAutoRoutesTests.F - 1, 6));
            long mark = LogTap.mark();
            ctx.runOnClient(mc -> {
                Latency.install(200);
                PacketTrace.start();
                pressedTick = -1;
                armed = goal;
            });
            GrimAutoRoutesTests.walkOnto(ctx, 6.5, 4.4, 6, 6);
            boolean there = false;
            for (int i = 0; i < 100 && !there; i++) {
                ctx.waitTicks(1);
                there = ctx.computeOnClient(mc -> pressedTick >= 0
                        && mc.player.position().distanceTo(new Vec3(goal.getX() + 0.5, goal.getY() + 1.05, goal.getZ() + 0.5)) < 0.3
                        && !(Boolean) ModUnderTest.staticCall(TRIP, "isBusy"));
            }
            ctx.waitTicks(10);
            List<String> sent = ctx.computeOnClient(mc -> {
                PacketTrace.stop();
                return pressedTick < 0 ? List.<String>of() : PacketTrace.sentOn(pressedTick);
            });
            int warps = GrimAutoRoutesTests.delta(before, "etherwarps");
            int searches = 0;
            boolean fromLanding = false;
            for (String l : LogTap.since(mark)) {
                searches += l.contains("planning again") || l.contains("by another feature's own warp") ? 1 : 0;
                fromLanding |= l.contains("warp still in flight");
            }
            String seen = String.format(Locale.ROOT, "pressed tick %d sent %s; %d server warp(s), arrived %s, from the landing %s, "
                    + "searched again %d", pressedTick, sent, warps, there, fromLanding, searches);
            c.note(seen);
            GrimAutoRoutesTests.check(sent.contains("use_item"), "the press did not share the route warp's tick: " + seen);
            GrimAutoRoutesTests.check(there, "the trip did not arrive: " + seen);
            GrimAutoRoutesTests.check(warps == 2, "expected the route warp and one trip warp: " + seen);
            GrimAutoRoutesTests.check(searches == 0 && fromLanding, "the trip was not planned from the landing: " + seen);
            GrimAutoRoutesTests.noteFlags(c, List.of());
        } finally {
            ctx.runOnClient(mc -> {
                armed = null;
                Latency.remove();
                ModUnderTest.staticCall(TRIP, "cancel");
                ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test"});
                mc.player.getInventory().setSelectedSlot(3);
            });
            ctx.getInput().releaseKey(o -> o.keyShift);
            ctx.waitTicks(10);
        }
    }
}
