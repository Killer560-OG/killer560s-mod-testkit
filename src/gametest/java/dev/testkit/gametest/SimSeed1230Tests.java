package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SimSeed;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/** 1230-sim-simseed: a floor's printed seed gives the same floor again; an unnamed floor still rolls; a test's own seed wins. */
public final class SimSeed1230Tests implements FabricClientGameTest {
    private static final String NAME = "1230-sim-simseed";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        SuiteVerdict.expect(NAME);
        Report.caseStarted(NAME);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "ensureLoading"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "isReady"), 2400);
        List<String> wrong = new ArrayList<>();
        ctx.runOnClient(mc -> {
            String first = plan();
            Long seed = SimSeed.last();
            String second = plan();
            if (seed == null || SimSeed.last().equals(seed) || second.equals(first)) {
                wrong.add("two floors did not roll two seeds: " + seed + ", " + SimSeed.last());
                return;
            }
            SimSeed.replay(NAME + "=" + seed + "+" + SimSeed.last());
            if (!plan().equals(first) || !plan().equals(second)) {
                wrong.add("replayed seeds gave another floor");
            }
            SimSeed.replay("");
            java.util.Random rng = (java.util.Random) dev.testkit.gametest.mod.Mod.field("roomsim.SimFloorGen", "RNG");
            String[] own = new String[2];
            for (int i = 0; i < 2; i++) {
                rng.setSeed(1230L);
                ((java.util.Map<?, ?>) dev.testkit.gametest.mod.Mod.field("roomsim.SimFloorLayout", "RECENT")).clear();
                own[i] = plan();
            }
            if (!own[0].equals(own[1]) || SimSeed.last() != null) {
                wrong.add("a test's own seed was overridden");
            }
        });
        if (!wrong.isEmpty()) {
            throw new AssertionError(String.join("; ", wrong));
        }
        System.out.println("[" + NAME + "] PASS");
        Report.caseFinished(NAME, "PASS", "n/a (no server)", "replayed two floors", List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private static String plan() {
        Object f7 = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan",
                new Class<?>[]{f7.getClass(), int.class, int.class}, new Object[]{f7, 3, 3});
        return (String) dev.testkit.gametest.mod.Mod.field(planned, "code");
    }
}
