package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1129-sim-trap-pearl-spread (ac-trap-1129): New Trap's bundled route played with the server's random pearl spread LEFT ON
 * (1121-sim-trap-routes removes it). killer560's run of 2026-11-29 01:33:09: the node #3 pearl struck the lip of the hole
 * it flies up through, he was put on the hole and fell into the pit beside node #4, and the route idled there for good.
 * The same look from the same spot lands ~0.6 apart from throw to throw, about one throw in nine off the node in the sim.
 *
 * <p>The mod now picks the look for a pearl node at throw time ({@code autoroutes/PearlAim}). Per rotation, several times
 * over (env {@code TESTKIT_TRAP_REPEAT}, default 3 = 12 throws): the whole of 1121's New Trap body must pass with spread on
 * (the route reaches its last node, #6's hole is dropped through), the "pearl look" line must be there for every throw
 * (the feature acted), and no pearl may have been thrown with the spread removed. On the origin jar the line is absent
 * and about one throw in nine drops him into the pit.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlSpread1129Tests implements FabricClientGameTest {

    private static final String NAME = "1129-sim-trap-pearl-spread";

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
        int repeat = System.getenv("TESTKIT_TRAP_REPEAT") == null ? 3
                : Integer.parseInt(System.getenv("TESTKIT_TRAP_REPEAT").trim());
        dev.testkit.harness.PearlSpread.set(false);
        int floors = 0;
        int looks = 0;
        int moved = 0;
        try {
            for (int k = 0; k < repeat; k++) {
                for (int rot = 0; rot < 360; rot += 90) {
                    long mark = LogTap.mark();
                    int before = failures.size();
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                    floors++;
                    List<String> aim = SimTrapRoutes1121Tests.grep(mark, " pearl look ");
                    looks += aim.isEmpty() ? 0 : 1;
                    moved += aim.stream().anyMatch(SimTrapPearlSpread1129Tests::movedLook) ? 1 : 0;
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
