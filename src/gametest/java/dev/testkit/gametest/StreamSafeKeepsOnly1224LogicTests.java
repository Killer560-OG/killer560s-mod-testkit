package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** Stream Safe: All Features on and off again leaves Only Certain Features as the player had it. */
public class StreamSafeKeepsOnly1224LogicTests implements FabricClientGameTest {
    private static final String NAME = "1224-logic-streamsafe-all-keeps-only";
    private static final String MODE = "streamer.StreamerMode";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        String got = ctx.computeOnClient(mc -> {
            boolean all = get("streamSafeAll");
            boolean only = get("streamSafeOnly");
            try {
                StringBuilder out = new StringBuilder();
                for (boolean had : new boolean[]{true, false}) {
                    set("setStreamSafeAll", false);
                    set("setStreamSafeOnly", had);
                    set("setStreamSafeAll", true);
                    out.append(get("streamSafeAll")).append(' ').append(get("streamSafeOnly")).append(' ');
                    Mod.staticCall(MODE, "reload"); // and across a restart
                    set("setStreamSafeAll", false);
                    out.append(get("streamSafeAll")).append(' ').append(get("streamSafeOnly")).append("; ");
                }
                return out.toString();
            } finally {
                set("setStreamSafeAll", all);
                set("setStreamSafeOnly", only);
            }
        });
        String want = "true false false true; true false false false; ";
        if (!got.equals(want)) {
            throw new AssertionError("All Features on then off, from Only Certain on and off: " + got + "(want " + want + ")");
        }
        System.out.println("[" + NAME + "] PASS " + got);
    }

    private static boolean get(String name) {
        return (Boolean) Mod.staticCall(MODE, name);
    }

    private static void set(String name, boolean v) {
        Mod.staticCall(MODE, name, v);
    }
}
