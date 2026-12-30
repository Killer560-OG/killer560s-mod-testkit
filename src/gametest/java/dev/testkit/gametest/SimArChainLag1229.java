package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.harness.LagSpike;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>96-ar-1229-chainlag</b> (mod macslow-chainlag-1229): the twelve-warp Zero Ping Chain with the server standing still for
 * {@value #STALL_MS} ms from the first warp on. The answers are only late: no warp may be called lost, and the chain must
 * end where it would with no stall. A jar that measures the stall from the newest step only declares "never landed".
 */
final class SimArChainLag1229 {

    private static final long STALL_MS = 700L;
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";

    private SimArChainLag1229() {
    }

    static void run(ClientGameTestContext ctx) {
        SimAutoRoutesTests.resetRoutes(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "reset");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities", "forgetStoredClicks");
            ModUnderTest.call(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEtherwarpsPerSecond",
                    new Class<?>[]{int.class}, new Object[]{20});
        });
        SimAutoRoutesTests.arena(ctx, false);
        SimAutoRoutesTests.giveHotbar(ctx);
        int[][] pts = ArChainMeasure.CHAIN;
        int[] end = ArChainMeasure.END;
        List<JsonObject> n = new ArrayList<>();
        for (int i = 0; i < pts.length; i++) {
            int[] to = i + 1 < pts.length ? pts[i + 1] : end;
            n.add(SimAutoRoutesTests.ew(pts[i][0], pts[i][1], to[0], to[1], i == 0));
        }
        SimAutoRoutesTests.writeRoute(ctx, n);
        SimAutoRoutesTests.tpRel(ctx, 4.5, 6.5, 0f, 0f);
        ctx.waitTicks(60);
        int stalls = SimServerLagTests.lagStalls(ctx);
        int chained = count(ctx, "zeroPingChained");
        int broken = count(ctx, "zeroPingBroken");
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> LagSpike.armOnNextUse(STALL_MS));
        Vec3 landed;
        try {
            SimAutoRoutesTests.tpRel(ctx, 6.5, 6.5, -90f, 0f);
            landed = SimAutoRoutesTests.waitLanded(ctx, end[0], end[1], 200);
            ctx.waitTicks(20);
        } finally {
            ctx.runOnClient(mc -> LagSpike.disarm());
        }
        chained = count(ctx, "zeroPingChained") - chained;
        broken = count(ctx, "zeroPingBroken") - broken;
        long lost = LogTap.since(mark).stream().filter(l -> l.contains("never landed") && l.contains("[Correction]")).count();
        int stalled = SimServerLagTests.lagStalls(ctx) - stalls;
        String line = "stall measured " + stalled + " (longest " + SimServerLagTests.lagLongest(ctx) + " ms), chained "
                + chained + ", broken " + broken + ", " + lost + " lost-warp correction(s), arrived " + (landed != null);
        System.out.println("[96-ar-1229-chainlag] " + line);
        if (stalled < 1 || chained < 6) {
            throw new AssertionError("setup: no stall under a running chain: " + line);
        }
        if (broken != 0 || lost != 0 || landed == null) {
            throw new AssertionError("a warp that was only late was called lost: " + line);
        }
    }

    private static int count(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(EXECUTOR, getter));
    }
}
