package dev.testkit.gametest.perf;

import dev.testkit.gametest.PhoneBrowser;
import dev.testkit.gametest.PhoneClockScreen;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.FrameClock;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.Scenario;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 95-perf-phoneview (mod phone-play-1227): what a phone that watches costs the game, watched and not in turns on one F7 sim floor, with a
 * real browser at the other end; how old a picture is when the browser shows it; and that nothing is taken while nobody watches.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class PhoneViewPerfTest implements FabricClientGameTest {

    private static final String NAME = "95-perf-phoneview", VIEW = "phonelink.PhoneView";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) return;
        List<String> report = new ArrayList<>();
        if (!Mod.has(VIEW) || !PhoneBrowser.here()) {
            Scenario.skipped(NAME, "needs a jar with the phone's picture, and Chrome");
            return;
        }
        if (!PerfBench.open(ctx, NAME, report)) return;
        String wrong = null;
        try {
            ctx.runOnClient(mc -> {
                mc.options.enableVsync().set(false);
                mc.options.framerateLimit().set(260);
                McCompat.setScreen(mc, null);
                Mod.set("phonelink.PhoneConfig", "setPlay", true);
            });
            PhoneKit phone = PhoneKit.attach(ctx, false, false);
            try (PhoneBrowser b = new PhoneBrowser(phone)) {
                String no = b.connect(ctx, 6000);
                if (no != null) throw new AssertionError(no);
                report.add("window " + ctx.computeOnClient(mc -> mc.getWindow().getWidth() + "x" + mc.getWindow().getHeight()));
                for (int fps : new int[]{60, 30}) wrong = rounds(ctx, b, fps, report) + (wrong == null ? "" : wrong);
                ctx.runOnClient(mc -> McCompat.setScreen(mc, new PhoneClockScreen()));
                watch(ctx, b, true, 60);
                ctx.waitTicks(200);
                b.js(ctx, "lat=[],gaps=[],clock=1", 400);
                long until = System.nanoTime() + 8_000_000_000L;
                while (System.nanoTime() < until) ctx.waitTick();
                report.add("game to browser " + b.js(ctx, "await stats()", 2000));
                watch(ctx, b, false, 60);
            }
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            for (String line : report) System.out.println("[" + NAME + "] " + line);
            try {
                Files.createDirectories(PerfBench.outDir());
                Files.writeString(PerfBench.outDir().resolve("perf-phoneview.txt"), String.join("\n", report) + "\n");
            } catch (java.io.IOException e) {
                System.out.println("[" + NAME + "] " + e);
            }
            PhoneKit.clean(ctx);
            ctx.runOnClient(mc -> Mod.set("phonelink.PhoneConfig", "setPlay", false));
            PerfBench.close(ctx);
        }
        if (!wrong.isEmpty()) throw new AssertionError("[" + NAME + "] " + wrong);
        System.out.println("[" + NAME + "] PASS");
    }

    private static long[] counts(ClientGameTestContext ctx) { return ctx.computeOnClient(mc -> (long[]) Mod.staticCall(VIEW, "countsForTest")); }

    private static void watch(ClientGameTestContext ctx, PhoneBrowser b, boolean on, int fps) {
        b.say(ctx, PhoneKit.body("view", "on", on, "fps", fps));
        PhoneKit.waitFor(ctx, () -> (Boolean) Mod.staticCall(VIEW, "running") == on, 400);
    }

    private static String rounds(ClientGameTestContext ctx, PhoneBrowser b, int fps, List<String> report) {
        int rounds = Integer.getInteger("testkit.bench.rounds", 10), ticks = Integer.getInteger("testkit.bench.ticks", 200);
        double[] cost = new double[rounds];
        double onAll = 0, offAll = 0, onTail = 0, offTail = 0;
        String wrong = "";
        for (int r = 0; r < rounds; r++) {
            double[] mean = new double[2], tail = new double[2];
            for (int k = 0; k < 2; k++) {
                boolean on = (k + r) % 2 == 0;
                watch(ctx, b, on, fps);
                ctx.waitTicks(40);
                long[] before = counts(ctx);
                long t = System.nanoTime();
                long f0 = FrameClock.frameCount();
                ctx.runOnClient(mc -> FrameClock.start(60_000));
                ctx.waitTicks(ticks);
                double sec = (System.nanoTime() - t) / 1e9;
                long frames = FrameClock.frameCount() - f0;
                long[] got = ctx.computeOnClient(mc -> {
                    FrameClock.stop();
                    return FrameClock.frameSamples();
                });
                long[] after = counts(ctx);
                FrameClock.Stats s = FrameClock.stats(got, got.length);
                double wall = sec * 1000 / frames;
                mean[on ? 1 : 0] = wall;
                tail[on ? 1 : 0] = s.p99();
                report.add(String.format(Locale.ROOT, "%d fps round %d %s wall %.3f ms a frame (%.0f fps), render thread %s; pictures %d (%.1f a second), left out %d, %.3f ms of the render thread a picture",
                        fps, r + 1, on ? "WATCHED" : "nobody ", wall, 1000 / wall, s.line(), after[0] - before[0], (after[0] - before[0]) / sec, after[1] - before[1],
                        after[0] == before[0] ? 0 : (after[2] - before[2]) / 1e6 / (after[0] - before[0])));
                System.out.println("[" + NAME + "] " + report.get(report.size() - 1));
                if (on && after[0] - before[0] < sec * fps / 3) wrong += "only " + (after[0] - before[0]) + " pictures in " + sec + " s; ";
                if (!on && after[0] != before[0]) wrong += "pictures were taken with nobody watching; ";
            }
            cost[r] = 100 * (mean[1] / mean[0] - 1);
            onAll += mean[1];
            offAll += mean[0];
            onTail += tail[1];
            offTail += tail[0];
        }
        Arrays.sort(cost);
        double median = (cost[(rounds - 1) / 2] + cost[rounds / 2]) / 2;
        report.add(String.format(Locale.ROOT, "%d fps COST: median %+.2f%% a frame (rounds %s), all rounds %+.2f%%; p99 frame %.2f ms watched, %.2f ms not; browser %s",
                fps, median, Arrays.toString(Arrays.stream(cost).mapToObj(c -> String.format(Locale.ROOT, "%+.2f", c)).toArray()), 100 * (onAll / offAll - 1),
                onTail / rounds, offTail / rounds, b.js(ctx, "await stats()", 2000)));
        return wrong;
    }
}
