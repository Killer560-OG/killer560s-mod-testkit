package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1229-sim-ac-slowahead</b> (mod macslow-aheadslow-1229; his 12-29 Balcony: a trip stood 2 s on a path being planned
 * ahead that then found nothing). The planner says it is planning the goal ahead and never answers; the trip must search
 * for itself and arrive within {@value #MAX_TICKS} ticks. A jar without it waits for that answer and does not get there.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSlowAhead1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-ac-slowahead";
    private static final int MAX_TICKS = 30;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, NAME, (c, failures, name) -> part(c, failures));
    }

    private static void part(ClientGameTestContext ctx, List<String> failures) {
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        BlockPos goal = ctx.computeOnClient(mc -> SimAcHitchLanding1225Tests.landingInSight(at));
        if (goal == null) {
            failures.add("setup: no landing in sight from " + at);
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        PacketWatch.start();
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "preplanStarted", new Class<?>[]{Vec3.class, BlockPos.class,
                    int.class, boolean.class}, new Object[]{at, goal, -1, true});
        });
        ctx.waitTicks(1);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "etherPath",
                new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{goal, (Runnable) () -> done.set("done")}));
        int ticks = 0;
        for (; ticks < 100 && done.get() == null; ticks++) {
            ctx.waitTicks(1);
        }
        PacketWatch.stop();
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        boolean waited = LogTap.since(mark).stream().anyMatch(l -> l.contains("is being planned ahead - this trip waits"));
        String line = goal.toShortString() + ": " + done.get() + " after " + ticks + " tick(s), " + PacketWatch.itemUses()
                + " use(s), waited on the search ahead " + waited + ", at " + end;
        System.out.println("[" + NAME + "] " + line);
        if (!waited) {
            failures.add("setup: the trip did not wait on the search ahead: " + line);
        }
        if (done.get() == null || ticks > MAX_TICKS || PacketWatch.itemUses() == 0
                || BlockPos.containing(end).below().distManhattan(goal) > 1) {
            failures.add("the trip did not arrive within " + MAX_TICKS + " ticks of asking: " + line);
        }
    }
}
