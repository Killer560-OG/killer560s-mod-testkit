package dev.testkit.gametest;

import dev.testkit.gametest.SimAcImpactAnswer1223Tests.Round;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.regex.Matcher;

/**
 * <b>1223-sim-ac-hop-line</b> (mod ac-hoprefusal-1223): a Wither Impact straight down is answered "There are blocks in the
 * way!" like a hop the server refuses, and a hop leaves two ticks after one. On the flat arena, a zombie beside him and one
 * a hop away, each clear handed over as Auto Secret does it:
 * <ol>
 * <li>answers {@value #PING_MS} ms late: the line of the cast in place comes while the hop flies, and the hop is not given up;</li>
 * <li>the same with every dash refused: the hop is given up on its own line;</li>
 * <li>no delay, every dash refused: the hop is given up within {@value #MAX_HOP_TICKS} ticks, though its line comes in the
 * tick after it left.</li>
 * </ol>
 * A jar that tells the two apart by ticks alone gives the first hop up, and holds the third to the line of its repeat.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcHopLine1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-hop-line";
    private static final int PING_MS = 260;
    private static final int MAX_HOP_TICKS = 3;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (arena, pad, mob, failures) -> {
            String room = arena.name();
            try {
                ctx.runOnClient(mc -> Latency.install(PING_MS));
                ctx.waitTicks(20);
                SimAcImpactAnswer1223Tests.clear(ctx, room, "teach",
                        SimAcImpactAnswer1223Tests.place(ctx, room, null, failures, pad.offset(2, 0, 0)), 0).dead(failures);
                int[] late = hop(ctx, room, pad, "late line", failures);
                if (late[0] != 0) {
                    failures.add("the hop was given up on the line of the cast before it (after " + late[1] + " ticks)");
                }
                SimAcHopRefused1127Tests.refuseDashes(ctx, 100000);
                int[] own = hop(ctx, room, pad, "late refusal", failures);
                if (own[0] < 1) {
                    failures.add("a refused hop was not given up on its own line");
                }
                ctx.runOnClient(mc -> Latency.remove());
                ctx.waitTicks(20);
                int[] quick = hop(ctx, room, pad, "quick refusal", failures);
                if (quick[0] < 1 || quick[1] > MAX_HOP_TICKS) {
                    failures.add("a hop refused at once was given up " + quick[0] + " time(s), held for " + quick[1] + " ticks");
                }
            } finally {
                SimAcHopRefused1127Tests.refuseDashes(ctx, 0);
                ctx.runOnClient(mc -> Latency.remove());
            }
        });
    }

    /** One clear of a zombie beside the pad and one a hop away: {hops given up as refused, the longest of them in ticks}. */
    private static int[] hop(ClientGameTestContext ctx, String room, BlockPos pad, String label, List<String> failures) {
        SimAcLooking1127.teleport(ctx, pad);
        ctx.waitTicks(20);
        // The late landings of the round before are no reason to price this one's hop over an etherwarp.
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("autoclear.AutoClearFeature", "linkMean", 3.0));
        List<SimAutoClearTests.Placed> two = SimAcImpactAnswer1223Tests.place(ctx, room, null, failures,
                pad.offset(-2, 0, 0), pad.offset(13, 0, 0));
        int hops0 = hops(ctx);
        int refused0 = SimAcHopTurn1128Tests.counter(ctx, "hopsRefused");
        long mark = LogTap.mark();
        Round r = SimAcImpactAnswer1223Tests.clear(ctx, room, label, two, 0);
        r.dead(failures);
        int hops = hops(ctx) - hops0;
        int refused = SimAcHopTurn1128Tests.counter(ctx, "hopsRefused") - refused0;
        int longest = 0;
        for (String l : LogTap.since(mark)) {
            Matcher m = SimAcHopRefused1127Tests.ENDED.matcher(l);
            if (m.find()) {
                longest = Math.max(longest, Integer.parseInt(m.group(1)));
            }
        }
        System.out.println("[" + NAME + "] RESULT " + label + ": " + hops + " hop(s), " + refused + " given up as refused, the longest after "
                + longest + " tick(s)");
        if (hops == 0 || r.uses.size() < 2) {
            failures.add("no hop followed the cast in place: " + r);
        }
        return new int[]{refused, longest};
    }

    private static int hops(ClientGameTestContext ctx) {
        return SimAcHopTurn1128Tests.counter(ctx, "hopCasts") + SimAcHopTurn1128Tests.counter(ctx, "acrossCasts");
    }
}
