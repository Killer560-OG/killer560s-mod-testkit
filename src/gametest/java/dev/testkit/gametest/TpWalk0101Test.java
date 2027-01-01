package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 0101-tpwalk: he is teleported to a pad in chunks he does not have, and walks off with a plain W press. Any mod or none.
 * {@link Scenario#settle} before the walk keeps GrimAC silent; with TESTKIT_SETTLE=0 (the old fixed waits) it flags.
 */
public class TpWalk0101Test implements FabricClientGameTest {

    private static final int[] WAITS = {0, 2, 4, 6, 8, 10, 14, 18, 24, 40};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        Scenario.run(ctx, "0101-tpwalk",
                (server, scenario) -> TestMap.on(server).platform(8).catchFloor(140).survival().spawn(0.5, 0.5, 0f).build(),
                (server, scenario) -> {
                    int raced = 0;
                    for (int i = 0; i < WAITS.length; i++) {
                        raced += walk(ctx, server, scenario, -520 - 480 * i, WAITS[i]);
                    }
                    scenario.log("teleports during the walks: " + raced);
                });
    }

    private static int walk(ClientGameTestContext ctx, TestServer server, Scenario scenario, int x, int wait) {
        int before = PacketTrace.teleportsIn;
        TestMap.on(server).platform(x, 150, -520, 6).spawn(x + 0.5, -519.5, 0f).build();
        ctx.waitTicks(wait);
        Scenario.settle(ctx);
        int start = PacketTrace.teleportsIn;
        if (start == before) {
            throw new AssertionError("no teleport to the pad at " + x);
        }
        double z0 = ctx.computeOnClient(mc -> mc.player.getZ());
        List<String> ticks = new ArrayList<>();
        ctx.getInput().holdKey(o -> o.keyUp);
        for (int t = 0; t < 14; t++) {
            ctx.waitTick();
            ticks.add(ctx.computeOnClient(mc -> String.format(Locale.ROOT, "%.3f/%.4f%s%s", mc.player.getY(), mc.player.getZ(),
                    mc.player.onGround() ? "" : " air", mc.level.getChunkSource().hasChunk(mc.player.getBlockX() >> 4,
                            mc.player.getBlockZ() >> 4) ? "" : " nochunk")) + " tp" + (PacketTrace.teleportsIn - start));
        }
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.waitTicks(10);
        double gone = ctx.computeOnClient(mc -> mc.player.getZ()) - z0;
        scenario.log("pad " + x + " wait " + wait + ": " + (start - before) + " teleport(s) before the walk, "
                + (PacketTrace.teleportsIn - start) + " in it, walked " + String.format(Locale.ROOT, "%.2f", gone) + ", flags so far "
                + scenario.flags().size() + " " + ticks);
        if (gone < 1) {
            throw new AssertionError("he did not walk on the pad at " + x + ": " + ticks);
        }
        return PacketTrace.teleportsIn - start;
    }
}
