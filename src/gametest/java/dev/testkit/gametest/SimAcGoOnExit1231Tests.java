package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * <b>1231-sim-ac-goonahead-exitwait</b> (mod flake-goonahead-1231): 1228-sim-ac-goonahead with every way-out search
 * taking {@link #EXIT_MS} ms, past the same-tick wait and under a tick, as a loaded PC makes it now and then. The stand
 * of a trip from a landing in flight must be asked on the cast's tick: asked on the tick it could leave in, the trip
 * stands a tick for it, or loses the landing and a cast across waits for it. 1228's asserts, and at most 3 such trips.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcGoOnExit1231Tests implements FabricClientGameTest {

    static final String NAME = "1231-sim-ac-goonahead-exitwait";
    private static final long EXIT_MS = 10;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        boolean cheat = Ap3Crystal1109Cases.cheatBuild();
        try {
            if (cheat) {
                delay(ctx, EXIT_MS);
            }
            new SimAcCastAhead1128Tests().run(ctx, NAME, false);
        } finally {
            if (cheat) {
                delay(ctx, 0);
            }
        }
    }

    private static void delay(ClientGameTestContext ctx, long ms) {
        ModUnderTest.require("killer560smod");
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "exitDelayMsForTest",
                new Class<?>[]{long.class}, new Object[]{ms}));
    }
}
