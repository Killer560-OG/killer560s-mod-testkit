package dev.testkit.gametest.perf;

import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.perf.PerfBench.Key;
import dev.testkit.gametest.perf.PerfBench.Phase;
import dev.testkit.gametest.perf.PerfBench.Switch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 95-perf-witherdoors (~1 min, only when named): what Wither Doors allocates a tick while it draws a door, on the bench's
 * sim F7 with only its own switch on. Bytes, not time: they read the same on a busy PC. The next door used to be searched
 * afresh at every rebuild and every door cell of the map made its arrays (about 1100 B a tick; now about 430).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PerfWitherDoorsTest implements FabricClientGameTest {

    private static final String NAME = "95-perf-witherdoors";
    private static final double MAX_BYTES = 750;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String filter = System.getProperty("testkit.scenario", "");
        if (filter.isBlank() || Scenario.skip(NAME)) {
            return;
        }
        List<String> report = new ArrayList<>();
        if (!PerfBench.open(ctx, NAME, report)) {
            return;
        }
        Map<Switch, Boolean> defaults = new LinkedHashMap<>();
        try {
            if (!PerfBench.probeOn(ctx)) {
                throw new AssertionError("[" + NAME + "] the mod's PerfProbe is off: run with -PperfProbe and a dev jar");
            }
            double[] cal = PerfBench.calibrate(ctx);
            List<Switch> all = ctx.computeOnClient(mc -> PerfBench.switches());
            defaults.putAll(ctx.computeOnClient(mc -> PerfBench.states(all)));
            Map<Switch, Boolean> on = PerfBench.allOff(all);
            on.replaceAll((s, v) -> s.label().equals("witherdoors.WitherDoorsConfig"));
            ctx.runOnClient(mc -> PerfBench.apply(on));
            ctx.waitTicks(200);
            Phase p = PerfBench.measure(ctx, "wither doors only", 400, cal);
            int boxes = ctx.computeOnClient(mc -> ((List<?>) Mod.staticCall("witherdoors.WitherDoorsFeature", "cachedBoxes")).size());
            double bytes = p.keys().values().stream().filter(k -> k.feature().equals("witherdoors") && k.kind().equals("tick"))
                    .mapToDouble(Key::bytes).sum() / Math.max(1, p.ticks());
            String line = String.format(Locale.ROOT, "%d door box(es) drawn, the tick allocates %.0f B (limit %.0f)",
                    boxes, bytes, MAX_BYTES);
            report.add(line);
            if (boxes < 1 || bytes <= 0 || bytes > MAX_BYTES) {
                throw new AssertionError("[" + NAME + "] " + line);
            }
        } finally {
            try {
                if (!defaults.isEmpty()) {
                    ctx.runOnClient(mc -> PerfBench.apply(defaults));
                }
            } catch (Throwable ignored) {
                // restoring config must not mask the real failure
            }
            report.forEach(l -> System.out.println("[" + NAME + "] " + l));
            PerfBench.close(ctx);
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
