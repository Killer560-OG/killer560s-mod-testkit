package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * The server stands still for longer than a pearl's wait (five seconds) on New Trap's first pearl. The route must wait
 * for it, not call it missed and walk back to throw again. A mod that counts client ticks does.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlLag1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-trap-pearl-lag";
    private static final long SPIKE_MS = 6_500L;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        int floors = 0;
        try {
            for (int rot = 0; rot < 360; rot += 180) {
                String tag = "rot " + rot + ": ";
                long mark = LogTap.mark();
                dev.testkit.harness.LagSpike.armOnNextPearl(SPIKE_MS);
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                floors++;
                long spiked = dev.testkit.harness.LagSpike.releasedAt() - dev.testkit.harness.LagSpike.startedAt();
                int held = dev.testkit.harness.LagSpike.held();
                if (dev.testkit.harness.LagSpike.startedAt() == 0L || spiked < SPIKE_MS - 500 || held == 0) {
                    failures.add(tag + "the lag spike never acted on the pearl (held " + held + ", " + spiked + " ms)");
                }
                List<String> missed = SimTrapRoutes1121Tests.grep(mark, " to throw again (");
                if (!missed.isEmpty()) {
                    failures.add(tag + "the pearl still in the lag was called missed: " + missed.get(0));
                }
                System.out.println("[" + NAME + "] " + tag + held + " packet(s) held " + spiked + " ms, "
                        + missed.size() + " miss line(s)");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.LagSpike.disarm();
            dev.testkit.harness.PearlSpread.set(false);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty() || floors < 2) {
            throw new AssertionError(failures.size() + " problem(s), " + floors + " run(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
