package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * The bundled trap walks must be read before the first trap room of a session: with Auto Trap on, in a dungeon and outside
 * any trap room, the table loads on its own. Read only on the first trap room tick, it came in after node #1 had begun.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapTableWarm1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-trap-tablewarm";
    private static final String PLANS = "com.killer560.hub.autotrap.TrapPrePlans";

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
        boolean[] ran = {false};
        try {
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", 0, (c, f, trap, rot, tag, north) -> {
                // As in a fresh session.
                c.runOnClient(mc -> {
                    Mod.setField(PLANS, "pairs", null);
                    Mod.setField(PLANS, "loading", false);
                });
                c.waitTicks(40);
                Object in = c.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autotrap.AutoTrap", "inTrapRoom"));
                Object pairs = c.computeOnClient(mc -> Mod.field(PLANS, "pairs"));
                System.out.println("[" + NAME + "] in trap room " + in + ", table " + (pairs == null ? "not read" : "read"));
                if (in != null) {
                    f.add("expected to stand outside the trap room, in " + in);
                } else if (pairs == null || ((List<?>) pairs).isEmpty()) {
                    f.add("the bundled walk table was not read before a trap room");
                }
                ran[0] = true;
            });
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty() || !ran[0]) {
            throw new AssertionError(failures.size() + " problem(s), ran " + ran[0] + ": " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
