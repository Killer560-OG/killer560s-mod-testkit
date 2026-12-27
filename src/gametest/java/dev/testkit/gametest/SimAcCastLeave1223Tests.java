package dev.testkit.gametest;

import dev.testkit.gametest.SimAcImpactAnswer1223Tests.Round;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * <b>1223-sim-ac-cast-leave</b> (mod castleave-1223; his 12-23 runs: after a Wither Impact that killed all it reached, Auto
 * Clear stood 1 to 3 ticks until the deaths showed, about 30 ticks a run). The mobs a cast should have killed are left to
 * it, and what lived is still finished. On the flat arena with every answer held {@value SimAcImpactAnswer1223Tests#PING_MS}
 * ms, each clear handed over as Auto Secret does it:
 * <ol>
 * <li>one zombie, to teach what a cast does (the hit line);</li>
 * <li>three zombies: one cast, all three left to it, the room handed back at most {@value #MAX_GO_ON} ticks later;</li>
 * <li>a zombie no blast hurts: handed back as fast, then taken back by Auto Secret's own call because the map does not show
 * the room cleared. The second clear leaves it to no cast again, holds its repeat for the answer, and kills it;</li>
 * <li>a zombie with a totem (hit, not killed) and one no blast reaches with it: the second use goes out before the first
 * cast is answered, he comes back for the first, and the clear ends with both dead. {@value #TOTEMS} times: whether the
 * second one's death shows a tick before the first cast is judged is the ticks' phase, and the room must not end then;</li>
 * <li>a Lost Adventurer (a miniboss) beside a zombie: the zombie alone is left, the miniboss is cast at every
 * {@value SimAcImpactAnswer1223Tests#REPEAT} ticks until it dies.</li>
 * </ol>
 * A jar without it stands through every answer: rounds 2 to 4 fail.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcCastLeave1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-ac-cast-leave";
    private static final int MAX_GO_ON = 2;
    private static final int TOTEMS = 4;
    /** Ticks within which a room left with a mob alive must be handed back again (the mod waits 60 for the map's clear). */
    private static final int MAX_BACK_TICKS = 90;
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcHopTurn1128Tests.inArena(ctx, NAME, (arena, pad, mob, failures) -> {
            String room = arena.name();
            ctx.runOnClient(mc -> Latency.install(SimAcImpactAnswer1223Tests.PING_MS));
            try {
                ctx.waitTicks(20);
                clear(ctx, room, "teach", place(ctx, room, null, failures, pad.offset(2, 0, 0)), 0).dead(failures);

                Round pack = clear(ctx, room, "pack", place(ctx, room, null, failures, pad.offset(2, 0, 0), pad.offset(0, 0, 2),
                        pad.offset(0, 0, -2)), 0);
                pack.dead(failures);
                wentOn(pack, 3, failures);

                List<SimAutoClearTests.Placed> tough = place(ctx, room, null, failures, pad.offset(2, 0, 0));
                Round first = clear(ctx, room, "unhurt", tough, 99);
                wentOn(first, 1, failures);
                int back = 0;
                while (back <= MAX_BACK_TICKS && !ctx.computeOnClient(mc ->
                        ((List<?>) ModUnderTest.staticCall(AUTO, "drainHandBackReturns")).contains(room))) {
                    ctx.waitTicks(1);
                    back++;
                }
                if (first.survivors != 1 || back > MAX_BACK_TICKS) {
                    failures.add("a mob that lived through the cast it was left to was not gone back for (" + back + " ticks): " + first);
                }
                Round again = clear(ctx, room, "unhurt again", tough, 1);
                again.dead(failures);
                if (again.left != 0 || again.held == 0 || again.uses.size() != 2
                        || again.gap(1) > SimAcImpactAnswer1223Tests.MAX_SECOND_GAP) {
                    failures.add("the mob that had lived was not cast at, waited for and cast at again: " + again);
                }

                for (int i = 1; i <= TOTEMS; i++) {
                    toPad(ctx, pad);
                    List<SimAutoClearTests.Placed> two = place(ctx, room, null, failures, pad.offset(-2, 0, 0), pad.offset(13, 0, 0));
                    SimAcImpactAnswer1223Tests.onServer(ctx, two.get(0), e ->
                            ((LivingEntity) e).setItemInHand(InteractionHand.OFF_HAND, new ItemStack(Items.TOTEM_OF_UNDYING)));
                    Round both = clear(ctx, room, "totem " + i, two, 0);
                    both.dead(failures);
                    if (both.survivors != 1 || both.uses.size() < 3 || both.survivorAt <= both.uses.get(1)) {
                        failures.add("he did not go on to the far mob and come back for the one that lived: " + both);
                    }
                }

                toPad(ctx, pad);
                Round boss = clear(ctx, room, "beside a miniboss", place(ctx, room, "Lost Adventurer", failures,
                        pad.offset(2, 0, 0), pad.offset(0, 0, 2)), 3);
                boss.dead(failures);
                boss.everyTwoTicks(failures);
                if (boss.left != 1 || boss.survivors != 0) {
                    failures.add("beside a miniboss exactly the zombie is left to the cast: " + boss);
                }
            } finally {
                ctx.runOnClient(mc -> Latency.remove());
            }
        });
    }

    private static void toPad(ClientGameTestContext ctx, BlockPos pad) {
        SimAcLooking1127.teleport(ctx, pad);
        ctx.waitTicks(20);
    }

    /** One cast took {@code mobs}, and the clear ended without waiting for its answer. */
    private static void wentOn(Round r, int mobs, List<String> failures) {
        if (r.uses.size() != 1 || r.left != mobs || r.ticks - r.uses.get(0) > MAX_GO_ON) {
            failures.add("he did not go on within " + MAX_GO_ON + " ticks of the one cast that took " + mobs + " mob(s): " + r);
        }
    }

    private static List<SimAutoClearTests.Placed> place(ClientGameTestContext ctx, String room, String named,
                                                        List<String> failures, BlockPos... spots) {
        return SimAcImpactAnswer1223Tests.place(ctx, room, named, failures, spots);
    }

    private static Round clear(ClientGameTestContext ctx, String room, String label, List<SimAutoClearTests.Placed> mobs,
                               int lives) {
        return SimAcImpactAnswer1223Tests.clear(ctx, room, label, mobs, lives);
    }
}
