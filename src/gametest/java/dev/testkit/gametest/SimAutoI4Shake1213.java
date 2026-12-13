package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1213-sim-autoi4-shake} (autoi4shake-1213, killer560 2026-12-13: "our autoi4 is too static with its aim not shaky
 * enough"). Auto i4 (Terminator, Rotate, no predictions) runs the sim's Fourth Device practice with Aim Shake at 0% and at
 * 100%. At 100% the device must still reach 9/9 in no more than three volleys over the 0% run, the camera must move on most
 * ticks, and the volleys' looks must differ; 0% keeps the old exact aim.
 */
final class SimAutoI4Shake1213 {

    static final String NAME = "1213-sim-autoi4-shake";
    private static final String CFG = "com.killer560.hub.i4sensors.I4SensorsConfig";
    private static final String B = "com.killer560.hub.bosssim.";
    private static final String PRACTICE = B + "BossPractice";
    private static final String SIM = B + "BossSim";
    private static final String FIGHT = B + "BossFight";

    private SimAutoI4Shake1213() {
    }

    private record Run(boolean done, int volleys, int distinctLooks, int samples, int distinctShotLooks) {
    }

    private static Map<String, String> stats() {
        Map<String, String> m = new HashMap<>();
        for (String kv : String.valueOf(call(PRACTICE, "stats")).split(" ")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                m.put(kv.substring(0, i), kv.substring(i + 1));
            }
        }
        return m;
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        Object cfg = ModUnderTest.config(CFG);
        try {
            SimArmor1115.selectNone(ctx);
            Run still = device(ctx, f, cfg, 0);
            Run shaken = device(ctx, f, cfg, 100);
            println(NAME, "0%: " + still + " / 100%: " + shaken);
            expect(f, "0%: Auto i4 finished the device", still.done, true);
            expect(f, "100%: Auto i4 finished the device", shaken.done, true);
            expect(f, "100% needs at most 3 volleys more than 0% (" + shaken.volleys + " vs " + still.volleys + ")",
                    shaken.volleys <= still.volleys + 3, true);
            expect(f, "100%: the camera moved on most ticks (" + shaken.distinctLooks + " looks over " + shaken.samples + " ticks)",
                    shaken.distinctLooks * 2 >= shaken.samples, true);
            expect(f, "100%: the volleys' looks differ (80%+, logged to 0.1 degree) (" + shaken.distinctShotLooks + " of " + shaken.volleys + ")",
                    shaken.distinctShotLooks * 10 >= shaken.volleys * 8, true);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setAutoI4Enabled", false);
                ModUnderTest.call(cfg, "setAimShakePercent", new Class<?>[]{int.class}, new Object[]{40});
            });
        }
    }

    private static Run device(ClientGameTestContext ctx, List<String> f, Object cfg, int shake) {
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoI4Enabled", false));
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 4})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        if (!until(ctx, "the i4 practice running", mc -> !(Boolean) call(SIM, "isBuilding")
                && (Boolean) call(FIGHT, "running") && "4".equals(stats().get("dev")) && !"true".equals(stats().get("finished")), 2400)) {
            f.add(shake + "%: i4 practice never started (" + call(PRACTICE, "stats") + ")");
            return new Run(false, 0, 0, 0, 0);
        }
        command(ctx, "item replace entity @p hotbar.0 with bow[custom_data={id:\"TERMINATOR\"}]");
        command(ctx, "give @p arrow 64");
        Object weapon = ModUnderTest.enumValue(CFG + "$Weapon", "TERMINATOR");
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            ModUnderTest.call(cfg, "setAutoI4Weapon", new Class<?>[]{weapon.getClass()}, new Object[]{weapon});
            ModUnderTest.call(cfg, "setDelayRange", new Class<?>[]{int.class, int.class}, new Object[]{125, 125});
            ModUnderTest.call(cfg, "setShotAccuracyPercent", new Class<?>[]{int.class}, new Object[]{100});
            ModUnderTest.call(cfg, "setAimShakePercent", new Class<?>[]{int.class}, new Object[]{shake});
            ModUnderTest.set(cfg, "setAutoI4Rotate", true);
            ModUnderTest.set(cfg, "setAutoI4Predictions", false);
            ModUnderTest.set(cfg, "setAutoSwapToBow", false);
            ModUnderTest.set(cfg, "setAutoMask", false);
            ModUnderTest.set(cfg, "setAutoI4TerrorAim", false);
        });
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoI4Enabled", true));
        Set<String> looks = new HashSet<>();
        int samples = 0;
        boolean done = false;
        for (int t = 0; t < 1600 && !done; t++) {
            ctx.waitTick();
            looks.add(ctx.computeOnClient(mc -> mc.player.getYRot() + "/" + mc.player.getXRot()));
            samples++;
            done = "true".equals(stats().get("finished"));
        }
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoI4Enabled", false));
        int volleys = 0;
        Set<String> shotLooks = new HashSet<>();
        for (String line : LogTap.since(mark)) {
            int i = line.indexOf("Sim Terminator: shot #");
            if (i >= 0) {
                volleys++;
                shotLooks.add(line.substring(line.indexOf(" yaw ", i)));
            }
        }
        println(NAME, shake + "%: " + (done ? "done" : "NOT done") + ", " + volleys + " volleys, " + call(PRACTICE, "stats"));
        return new Run(done, volleys, looks.size(), samples, shotLooks.size());
    }
}
