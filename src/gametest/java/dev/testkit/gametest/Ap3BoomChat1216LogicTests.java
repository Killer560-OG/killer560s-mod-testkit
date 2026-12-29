package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * 1216-logic-ap3-boomchat (mod ab2-ap3low-1216, audit-ap3b-1216 #3): Hypixel's "The gate has been destroyed!" line must
 * count for a boom that already went to the background (its align node running, activeNode not the boom). The line was
 * credited only while the BOOM node was active, so the background check could report "didn't break anything".
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class Ap3BoomChat1216LogicTests implements FabricClientGameTest {
    private static final String NAME = "1216-logic-ap3-boomchat";
    private static final String EX = "com.killer560.hub.ap3.Ap3Executor";

    private static Field field(String name) throws ReflectiveOperationException {
        Field f = Class.forName(EX).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    private static void check(List<String> problems) throws ReflectiveOperationException {
        Field bg = field("boomBg");
        Field active = field("activeNode");
        Field said = field("boomChatConfirmed");
        Object bgWas = bg.get(null);
        Object activeWas = active.get(null);
        boolean saidWas = said.getBoolean(null);
        try {
            Object node = Class.forName("com.killer560.hub.ap3.Ap3Node").getConstructor().newInstance();
            bg.set(null, node);
            active.set(null, null);
            said.setBoolean(null, false);
            ModUnderTest.staticCall(EX, "onGateDestroyed", new Class<?>[0], new Object[0]);
            boolean got = said.getBoolean(null);
            System.out.println("[" + NAME + "] background boom, gate line -> confirmed " + got);
            if (!got) problems.add("the gate-destroyed line was dropped for a boom in the background");
            bg.set(null, null);
            said.setBoolean(null, false);
            ModUnderTest.staticCall(EX, "onGateDestroyed", new Class<?>[0], new Object[0]);
            if (said.getBoolean(null)) problems.add("the gate-destroyed line counted with no boom at all");
        } finally {
            bg.set(null, bgWas);
            active.set(null, activeWas);
            said.setBoolean(null, saidWas);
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
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
