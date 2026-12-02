package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1202-sim-trap-pearl-retry (trappearl-1202): killer560's 2026-12-02 run: two of six New Trap pearls struck something on the
 * way up and left him in the pit; the route sat in a failed walk plan until he pressed W. Here the first pearl of every run is
 * thrown 12 degrees flat (it strikes the shaft wall), per rotation, several times over (env TESTKIT_TRAP_REPEAT, default 1).
 * The mod must throw it again at once ("throwing it again" line, two "pearl look" lines) and the whole of 1121's New Trap body
 * must pass. On the origin jar the route never leaves the pit.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlRetry1202Tests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-trap-pearl-retry";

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
        int repeat = System.getenv("TESTKIT_TRAP_REPEAT") == null ? 1
                : Integer.parseInt(System.getenv("TESTKIT_TRAP_REPEAT").trim());
        dev.testkit.harness.PearlSpread.set(false);
        int floors = 0;
        int looks = 0;
        int moved = 0;
        try {
            for (int k = 0; k < repeat; k++) {
                for (int rot = 0; rot < 360; rot += 90) {
                    dev.testkit.harness.PearlSpread.misses = 1;
                    long mark = LogTap.mark();
                    int before = failures.size();
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                    floors++;
                    List<String> aim = SimTrapRoutes1121Tests.grep(mark, " pearl look ");
                    looks += aim.isEmpty() ? 0 : 1;
                    moved += aim.stream().anyMatch(SimTrapPearlRetry1202Tests::movedLook) ? 1 : 0;
                    System.out.println("[" + NAME + "] throw " + floors + " rot " + rot + ": "
                            + (failures.size() == before ? "route played" : "FAILED") + " | " + String.join(" | ", aim));
                    if (aim.isEmpty()) {
                        failures.add("throw " + floors + " rot " + rot + ": no \"pearl look\" line - the aim never acted");
                    }
                }
            }
            if (dev.testkit.harness.PearlSpread.removed != 0) {
                failures.add(dev.testkit.harness.PearlSpread.removed + " pearl(s) were thrown with the spread removed");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.misses = 0;
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        System.out.println("[" + NAME + "] " + floors + " New Trap run(s) with spread on, pearl look line in " + looks
                + ", look moved off the saved one in " + moved);
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** "pearl look Y / P: ... (saved look Y / P: ..." - true when the thrown look is not the saved one. */
    private static boolean movedLook(String line) {
        int a = line.indexOf(" pearl look ");
        int b = line.indexOf("(saved look ");
        if (a < 0 || b < 0) {
            return false;
        }
        String thrown = line.substring(a + 12, line.indexOf(':', a + 12));
        String saved = line.substring(b + 12, line.indexOf(':', b + 12));
        return !thrown.equals(saved);
    }
}
