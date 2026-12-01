package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1130-logic-joindefer (mod joindefer-1130): the floor-graph warm, the AH scan and the AH index start only once the
 * world is up and no loading screen has been open for 2 s. Drives util/JoinDefer.settled(level, loading, now).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class JoinDefer1130LogicTests implements FabricClientGameTest {
    private static final String NAME = "1130-logic-joindefer";
    private static final String CLS = "com.killer560.hub.util.JoinDefer";
    private static final Class<?>[] SIG = {Object.class, boolean.class, long.class};

    private static boolean settled(Object level, boolean loading, long now) {
        return (Boolean) ModUnderTest.staticCall(CLS, "settled", SIG, new Object[]{level, loading, now});
    }

    private static void expect(List<String> problems, String what, boolean want, boolean got) {
        if (want != got) {
            problems.add(what + ": wanted " + want + " got " + got);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        Object world = new Object();
        Object next = new Object();
        expect(problems, "no world", false, settled(null, false, 1_000));
        expect(problems, "loading screen open", false, settled(world, true, 2_000));
        expect(problems, "screen just closed", false, settled(world, false, 5_000));
        expect(problems, "1.9 s after close", false, settled(world, false, 6_900));
        expect(problems, "2 s after close (released)", true, settled(world, false, 7_000));
        expect(problems, "stays released", true, settled(world, false, 20_000));
        expect(problems, "loading screen again", false, settled(world, true, 21_000));
        expect(problems, "reopened then closed", false, settled(world, false, 22_000));
        expect(problems, "new world, 0 s", false, settled(next, false, 30_000));
        expect(problems, "new world, 1 s", false, settled(next, false, 31_000));
        expect(problems, "new world, 2 s", true, settled(next, false, 32_000));
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
