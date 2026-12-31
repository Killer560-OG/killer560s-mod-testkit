package dev.testkit.gametest;

import dev.testkit.gametest.SimAcImpactAnswer1223Tests.Round;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * <b>1230-sim-ac-slow-answers</b>: Auto Clear on a line of {@value SimSlowLine1230Tests#SLOW_MS} ms a round trip.
 * <ol>
 * <li>three zombies beside him: one Wither Impact, and they are not taken for survivors before its answer;</li>
 * <li>one a hop away: the hop is waited for, not called lost, and no further dash goes out before its landing can be here.</li>
 * </ol>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSlowAnswers1230Tests implements FabricClientGameTest {

    private static final String NAME = "1230-sim-ac-slow-answers";
    private static final int ROUND_TRIP = SimSlowLine1230Tests.SLOW_TICKS + 10;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (arena, pad, mob, failures) -> {
            String room = arena.name();
            try {
                SimAcImpactAnswer1223Tests.clear(ctx, room, "teach",
                        SimAcImpactAnswer1223Tests.place(ctx, room, null, failures, pad.offset(2, 0, 0)), 0).dead(failures);
                SimAcLooking1127.teleport(ctx, pad);
                SimSlowLine1230Tests.line(ctx, SimSlowLine1230Tests.SLOW_MS);

                Round cast = clear(ctx, room, "slow cast", failures, pad.offset(2, 0, 0), pad.offset(0, 0, 2), pad.offset(0, 0, -2));
                if (cast.uses.isEmpty() || cast.left == 0) {
                    failures.add("no mob was left to a cast (nothing tested): " + cast);
                }
                if (cast.survivors > 0) {
                    failures.add("mobs were taken for survivors before the cast's answer: " + cast);
                }
                if (cast.uses.size() != 1) {
                    failures.add("three zombies took " + cast.uses.size() + " casts, not 1: " + cast);
                }

                SimAcLooking1127.teleport(ctx, pad);
                ctx.waitTicks(ROUND_TRIP);
                ctx.runOnClient(mc -> Mod.setField("autoclear.AutoClearFeature", "linkMean", 3.0));
                int hops0 = hops(ctx);
                long mark = LogTap.mark();
                Round hop = clear(ctx, room, "slow hop", failures, pad.offset(13, 0, 0));
                int hops = hops(ctx) - hops0;
                long lost = LogTap.since(mark).stream().filter(l -> l.contains("never landed")).count();
                String facts = hops + " hop(s), " + lost + " called lost, " + hop;
                System.out.println("[" + NAME + "] RESULT " + facts);
                if (hops < 1) {
                    failures.add("no hop flew (nothing tested): " + facts);
                }
                if (lost > 0) {
                    failures.add("a hop on its way was called lost: " + facts);
                }
                if (hop.uses.size() > hops + 1) {
                    failures.add("more dashes went out before the hop's landing could be here: " + facts);
                }
            } finally {
                ctx.runOnClient(mc -> Latency.remove());
            }
        });
    }

    private static Round clear(ClientGameTestContext ctx, String room, String label, List<String> failures, BlockPos... spots) {
        List<SimAutoClearTests.Placed> mobs = SimAcImpactAnswer1223Tests.place(ctx, room, null, failures, spots);
        ctx.waitTicks(ROUND_TRIP);   // they are on the slow line's client too
        Round r = SimAcImpactAnswer1223Tests.clear(ctx, room, label, mobs, 0);
        ctx.waitTicks(ROUND_TRIP);
        r.dead(failures);
        return r;
    }

    private static int hops(ClientGameTestContext ctx) {
        return SimAcHopTurn1128Tests.counter(ctx, "hopCasts") + SimAcHopTurn1128Tests.counter(ctx, "acrossCasts");
    }
}
