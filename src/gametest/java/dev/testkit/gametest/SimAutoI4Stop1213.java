package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1213-sim-autoi4-stops} (autoi4stop-1213, killer560 2026-12-13: "our autoi4 kept shooting even after it finished the
 * dev"). Auto i4 with Predictions on runs the sim's Fourth Device practice, where a prefired arrow can strike a target before
 * it lights (the client never sees that hit). Once the practice counts 9/9 the volleys must stop: none from 30 ticks after
 * the finish on, and the mod says why it stopped. Before the fix it fired at the targets it never saw hit until the fight ended.
 */
final class SimAutoI4Stop1213 {

    static final String NAME = "1213-sim-autoi4-stops";
    private static final String CFG = "com.killer560.hub.i4sensors.I4SensorsConfig";
    private static final String B = "com.killer560.hub.bosssim.";
    private static final String PRACTICE = B + "BossPractice";
    private static final String SIM = B + "BossSim";
    private static final String FIGHT = B + "BossFight";
    private static final String DEVICES = B + "BossDevices";

    private SimAutoI4Stop1213() {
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

    private static int volleys(long mark) {
        int n = 0;
        for (String line : LogTap.since(mark)) {
            if (line.contains("Sim Terminator: shot #")) {
                n++;
            }
        }
        return n;
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        Object cfg = ModUnderTest.config(CFG);
        try {
            SimArmor1115.selectNone(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM, "startPractice",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 4})));
            ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
            if (!until(ctx, "the i4 practice running", mc -> !(Boolean) call(SIM, "isBuilding")
                    && (Boolean) call(FIGHT, "running") && "4".equals(stats().get("dev")), 2400)) {
                f.add("i4 practice never started (" + call(PRACTICE, "stats") + ")");
                return;
            }
            command(ctx, "item replace entity @p hotbar.0 with bow[custom_data={id:\"TERMINATOR\"}]");
            command(ctx, "give @p arrow 64");
            Object weapon = ModUnderTest.enumValue(CFG + "$Weapon", "TERMINATOR");
            ctx.runOnClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                ModUnderTest.call(cfg, "setAutoI4Weapon", new Class<?>[]{weapon.getClass()}, new Object[]{weapon});
                ModUnderTest.call(cfg, "setDelayRange", new Class<?>[]{int.class, int.class}, new Object[]{125, 125});
                ModUnderTest.call(cfg, "setShotAccuracyPercent", new Class<?>[]{int.class}, new Object[]{100});
                ModUnderTest.set(cfg, "setAutoI4Rotate", true);
                ModUnderTest.set(cfg, "setAutoI4Predictions", true);
                ModUnderTest.set(cfg, "setAutoSwapToBow", false);
                ModUnderTest.set(cfg, "setAutoMask", false);
                ModUnderTest.set(cfg, "setAutoI4TerrorAim", false);
            });
            ctx.waitTicks(10);
            long start = LogTap.mark();
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoI4Enabled", true));
            boolean done = until(ctx, "the practice finished", mc -> "true".equals(stats().get("finished")), 1600);
            long end = LogTap.mark();
            int before = volleys(start);
            println(NAME, "practice " + (done ? "finished" : "NOT finished") + " after " + before + " volley(s): "
                    + call(PRACTICE, "stats") + " / " + call(DEVICES, "describe"));
            expect(f, "Auto i4 finished the practice device", done, true);
            expect(f, "Auto i4 shot (acted): " + before + " volleys", before > 0, true);
            if (!done) {
                return;
            }
            ctx.waitTicks(30);
            int settle = volleys(end);
            long late = LogTap.mark();
            ctx.waitTicks(80);
            int after = volleys(late);
            boolean said = LogTap.since(start).stream().anyMatch(l -> l.contains("[AutoI4] device done"));
            println(NAME, "volleys after 9/9: " + settle + " in the first 30 ticks, " + after + " in the 80 after");
            expect(f, "no volley from 30 ticks after 9/9 on (" + after + " in 80 ticks)", after, 0);
            expect(f, "at most 6 volleys in the 30 ticks after 9/9 (" + settle + ")", settle <= 6, true);
            expect(f, "the mod logged why it stopped", said, true);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAutoI4Enabled", false));
        }
    }
}
