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
            try (PhoneBrowser b = new PhoneBrowser(phone, true)) {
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

    private static final String[] MODES = {"nobody   ", "watched  ", "undecoded"};

    /** In turns: nobody watches; the browser on this PC shows the pictures; it gets them and drops them undecoded, as with a phone elsewhere. */
    private static String rounds(ClientGameTestContext ctx, PhoneBrowser b, int fps, List<String> report) {
        int rounds = Integer.getInteger("testkit.bench.rounds", 15), ticks = Integer.getInteger("testkit.bench.ticks", 120);
        double[][] wall = new double[3][rounds], tail = new double[3][rounds];
        String wrong = "";
        for (int r = 0; r < rounds; r++) {
            for (int k = 0; k < 3; k++) {
                int mode = (r % 2 == 0 ? k + r : 2 * r + 2 - k) % 3;
                b.js(ctx, "window.blind=" + (mode == 2) + ",unseen", 200);
                watch(ctx, b, mode > 0, fps);
                ctx.waitTicks(30);
                int unseen = unseen(ctx, b);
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
                unseen = unseen(ctx, b) - unseen;
                FrameClock.Stats s = FrameClock.stats(got, got.length);
                long pictures = after[0] - before[0];
                wall[mode][r] = sec * 1000 / frames;
                tail[mode][r] = s.p99();
                report.add(String.format(Locale.ROOT, "%d fps round %d %s wall %.3f ms a frame (%.0f fps), render thread %s; pictures %d (%.1f a second), left out %d, undecoded %d, %.3f ms of the render thread a picture",
                        fps, r + 1, MODES[mode], wall[mode][r], 1000 / wall[mode][r], s.line(), pictures, pictures / sec, after[1] - before[1], unseen,
                        pictures == 0 ? 0 : (after[2] - before[2]) / 1e6 / pictures));
                System.out.println("[" + NAME + "] " + report.get(report.size() - 1));
                if (mode > 0 && pictures < sec * fps / 3) wrong += "only " + pictures + " pictures in " + sec + " s; ";
                if (mode == 0 && pictures != 0) wrong += "pictures were taken with nobody watching; ";
                if (mode == 2 && unseen < sec * fps / 3) wrong += "only " + unseen + " pictures reached the browser undecoded; ";
            }
        }
        for (int mode = 1; mode < 3; mode++) {
            double[] added = new double[rounds], cost = new double[rounds];
            for (int r = 0; r < rounds; r++) {
                added[r] = wall[mode][r] - wall[0][r];
                cost[r] = 100 * (wall[mode][r] / wall[0][r] - 1);
            }
            report.add(String.format(Locale.ROOT, "%d fps COST %s: median %+.3f ms a frame, %+.2f%% (middle half %+.2f to %+.2f); p99 frame %.2f ms, %.2f ms with nobody; frame with nobody %.3f ms",
                    fps, MODES[mode].strip(), at(added, 0.5), at(cost, 0.5), at(cost, 0.25), at(cost, 0.75), at(tail[mode], 0.5), at(tail[0], 0.5), at(wall[0], 0.5)));
        }
        b.js(ctx, "window.blind=false,1", 200);
        report.add(fps + " fps browser " + b.js(ctx, "await stats()", 2000));
        return wrong;
    }

    private static int unseen(ClientGameTestContext ctx, PhoneBrowser b) { return Integer.parseInt(b.js(ctx, "unseen", 200)); }

    private static double at(double[] v, double part) {
        double[] s = v.clone();
        Arrays.sort(s);
        return s[(int) Math.round((s.length - 1) * part)];
    }
}
