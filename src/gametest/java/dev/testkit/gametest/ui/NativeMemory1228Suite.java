package dev.testkit.gametest.ui;

import dev.testkit.gametest.PhoneBrowser;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.Scenario;
import dev.testkit.gametest.TestMap;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * What the client holds outside the Java heap must not grow with every picture (nativeleak-1228: a client reached 34 GB with a flat heap).
 * 1228-ui-screenshot-memory: the testkit's own screenshots, which the video cases take by the thousand. 1228-phone-memory: the picture
 * for a phone that watches, over a real line to headless Chrome ({@code KM_PHONE_MEM_SEC} seconds, else 40).
 */
public class NativeMemory1228Suite implements FabricClientGameTest {

    private static final String SHOTS = "1228-ui-screenshot-memory", PHONE = "1228-phone-memory", VIEW = "phonelink.PhoneView";
    /** A client that passes this is stopped, not measured further. */
    private static final double MAX_MB = 9000;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (UiCase.selected(SHOTS)) UiCase.run(ctx, SHOTS, NativeMemory1228Suite::screenshots);
        if (Scenario.skip(PHONE)) return;
        if (!Mod.has(VIEW) || !PhoneBrowser.here()) {
            Scenario.skipped(PHONE, "needs a jar with the phone's picture, and Chrome");
            return;
        }
        Scenario.run(ctx, PHONE, (server, s) -> TestMap.on(server).platform(8).catchFloor(140).survival().spawn(0.5, 0.5, 0f).build(),
                (server, s) -> phone(ctx));
    }

    /** MB of private memory outside the Java heap (on Windows the MXBean's number is the process's private bytes). */
    static double nativeMb() {
        long all = ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getCommittedVirtualMemorySize();
        return (all - ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getCommitted()) / 1e6;
    }

    private static void screenshots(UiCase c) throws Exception {
        Path dir = Files.createTempDirectory("k560-shots-");
        int warm = 10, shots = 60;
        double one = c.onClient(mc -> mc.getWindow().getWidth() * (long) mc.getWindow().getHeight() * 4L) / 1e6;
        double before = 0;
        long bytes = 0;
        for (int i = 0; i < warm + shots; i++) {
            if (i == warm) before = nativeMb();
            Path p = c.ctx().takeScreenshot(TestScreenshotOptions.of("s").withDestinationDir(dir));
            bytes += Files.size(p);
            Files.delete(p);
        }
        double grown = nativeMb() - before;
        Files.delete(dir);
        c.note(String.format(Locale.ROOT, "%d screenshots of %.1f MB (%d KB written): native memory %+.0f MB from %.0f; never freed they are %.0f MB",
                shots, one, bytes / 1024, grown, before, shots * one));
        c.check(bytes > 0, "no screenshot was written");
        c.check(grown < shots * one / 4, String.format(Locale.ROOT, "%d screenshots left %.0f MB of native memory behind", shots, grown));
    }

    private static void phone(ClientGameTestContext ctx) {
        String asked = System.getenv("KM_PHONE_MEM_SEC");
        int seconds = asked == null || asked.isBlank() ? 40 : Integer.parseInt(asked.trim());
        double grown, before;
        long pictures;
        try {
            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setPlay", true));
            PhoneKit phone = PhoneKit.attach(ctx, false, false);
            try (PhoneBrowser b = new PhoneBrowser(phone)) {
                String no = b.connect(ctx, 6000);
                if (no != null) throw new AssertionError(no);
                b.say(ctx, PhoneKit.body("view", "on", true, "fps", 60));
                if (!PhoneKit.waitFor(ctx, () -> sent(ctx) > 0, 400)) throw new AssertionError("no picture was sent");
                run(ctx, 15); // the encoder's own buffers and the browser's bandwidth settle
                before = nativeMb();
                pictures = sent(ctx);
                for (int s = 0; s < seconds; s += 5) {
                    run(ctx, 5);
                    double now = nativeMb();
                    System.out.printf(Locale.ROOT, "[%s] %3d s: native %.0f MB (%+.0f), %d pictures%n", PHONE, s + 5, now, now - before, sent(ctx) - pictures);
                    if (now > MAX_MB) break;
                }
                grown = nativeMb() - before;
                pictures = sent(ctx) - pictures;
            }
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        } finally {
            PhoneKit.clean(ctx);
            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setPlay", false));
        }
        System.out.printf(Locale.ROOT, "[%s] FACT %d pictures in %d s: native memory %+.0f MB from %.0f%n", PHONE, pictures, seconds, grown, before);
        if (pictures < seconds * 10L) throw new AssertionError("only " + pictures + " pictures in " + seconds + " s");
        // The smallest thing kept per picture would be its 1.4 MB in the encoder's format.
        if (grown > 150 + pictures * 0.05) throw new AssertionError(String.format(Locale.ROOT, "%d pictures left %.0f MB of native memory behind", pictures, grown));
    }

    private static long sent(ClientGameTestContext ctx) { return ctx.computeOnClient(mc -> ((long[]) Mod.staticCall(VIEW, "countsForTest"))[0]); }

    private static void run(ClientGameTestContext ctx, int seconds) {
        long until = System.nanoTime() + seconds * 1_000_000_000L;
        while (System.nanoTime() < until) ctx.waitTick();
    }
}
