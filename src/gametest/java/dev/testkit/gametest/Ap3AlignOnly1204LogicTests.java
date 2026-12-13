package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1204-logic-ap3-alignonly (mod ap3alignonly-1204, killer560 12-04: "add an option for ap3 under hide nodes to only show
 * align nodes"). Only Show Align Nodes defaults OFF (every node drawn); ON, Ap3Renderer.drawsNode is true for exactly the
 * align types (ALIGN, AXIS_ALIGN, FAST_ALIGN); the setting is restored at the end.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class Ap3AlignOnly1204LogicTests implements FabricClientGameTest {
    private static final String NAME = "1204-logic-ap3-alignonly";
    private static final String CFG = "com.killer560.hub.ap3.Ap3Config";
    private static final String REND = "com.killer560.hub.ap3.Ap3Renderer";
    private static final String[] TYPES = {"ALIGN", "AXIS_ALIGN", "FAST_ALIGN", "WALK", "RUN", "LEAP", "TERMINAL", "STOP",
            "LOOK", "BOOM", "JUMP", "BLOCK", "PATH", "USE"};

    private static void check(List<String> problems) throws ReflectiveOperationException {
        Class<?> cfgCls = Class.forName(CFG);
        Object cfg = cfgCls.getMethod("getInstance").invoke(null);
        boolean was = (boolean) cfgCls.getMethod("isOnlyAlignNodes").invoke(cfg);
        try {
            if (was) {
                problems.add("default is not OFF");
            }
            int drawn = 0;
            for (boolean on : new boolean[]{false, true}) {
                cfgCls.getMethod("setOnlyAlignNodes", boolean.class).invoke(cfg, on);
                for (String t : TYPES) {
                    Object n = Ap3RuntimeTests.node(t, 0, 0, 0f, 0f, 1, 1);
                    boolean d = (boolean) Class.forName(REND).getMethod("drawsNode", cfgCls, n.getClass()).invoke(null, cfg, n);
                    boolean want = !on || t.endsWith("ALIGN");
                    if (d != want) {
                        problems.add("only=" + on + " " + t + " drawn=" + d);
                    }
                    if (on && d) {
                        drawn++;
                    }
                }
            }
            if (drawn != 3) {
                problems.add("expected 3 align types drawn with the switch on, got " + drawn);
            }
        } finally {
            cfgCls.getMethod("setOnlyAlignNodes", boolean.class).invoke(cfg, was);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                check(problems);
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
