package dev.testkit.gametest.logic;

import com.mojang.blaze3d.platform.FramerateLimitTracker;
import com.mojang.blaze3d.platform.Window;

import com.sun.management.OperatingSystemMXBean;

import dev.testkit.harness.FrameClock;
import dev.testkit.harness.IdleLimit;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

import net.minecraft.client.InactivityFpsLimit;
import net.minecraft.util.Util;

import java.lang.management.ManagementFactory;
import java.util.Locale;

/**
 * A test client keeps its speed without input and with its window minimized ({@link IdleLimit}). The game answers 10
 * frames a second then, and a gametest runs at most one tick a frame. Control: with the game's limit back on, the same
 * client in the same world drops to 10 ticks a second.
 */
final class IdleSpeed1223Cases {

    static ClientGameTestContext ctx;

    /** One stretch of wall time: frames, client ticks and server ticks a second, and the client's processor use in cores. */
    private record Speed(double fps, double ticks, double server, double cores, int limit, String reason) {

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%.0f fps, %.1f client ticks/s, %.1f server ticks/s, %.2f cores (limit %d, %s)",
                    fps, ticks, server, cores, limit, reason);
        }
    }

    private IdleSpeed1223Cases() {
    }

    /** Ten minutes and a half without input, made up by turning the tracker's clock back; the window's own flag the same way. */
    static void shortCase(LogicCase c) {
        InactivityFpsLimit found = option(InactivityFpsLimit.AFK);
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            IdleLimit.on = true;
            Speed idle = measure(2, true);
            c.check("control: the game slows an idle client down", slow(idle, "LONG_AFK"), idle.toString());
            IdleLimit.on = false;
            full(c, "without input", quick());
            idleSince(Util.getMillis());
            minimized(true);
            IdleLimit.on = true;
            Speed hidden = measure(2, false);
            c.check("control: the game slows a minimized client down", slow(hidden, "WINDOW_ICONIFIED"), hidden.toString());
            IdleLimit.on = false;
            full(c, "minimized", quick());
        } finally {
            IdleLimit.on = false;
            minimized(false);
            option(found);
        }
    }

    /** The same without any made-up clock: eleven minutes of real waiting on the game's own limits, then without them. */
    static void tenMinutes(LogicCase c) {
        InactivityFpsLimit found = option(InactivityFpsLimit.AFK);
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            IdleLimit.on = true;
            idleSince(Util.getMillis());
            long start = System.nanoTime();
            Speed last = null;
            for (int part = 1; System.nanoTime() - start < 660_000_000_000L; part++) {
                last = measure(30, false);
                c.note(String.format(Locale.ROOT, "game's limits on, minute %.1f: %s", (System.nanoTime() - start) / 60e9, last));
            }
            c.check("before: eleven minutes without input leave a slow client", slow(last, "LONG_AFK"), String.valueOf(last));
            IdleLimit.on = false;
            for (int part = 1; part <= 3; part++) {
                Speed now = measure(30, false);
                c.note(String.format(Locale.ROOT, "limits off, minute %.1f: %s", (System.nanoTime() - start) / 60e9, now));
                full(c, "after, part " + part, now);
            }
        } finally {
            IdleLimit.on = false;
            option(found);
        }
    }

    /** Two seconds; a slow reading is taken again over four, so one hitch of a loaded machine does not fail the case. */
    private static Speed quick() {
        Speed s = measure(2, false);
        return fast(s) ? s : measure(4, false);
    }

    private static boolean slow(Speed s, String reason) {
        return s.reason.equals(reason) && s.limit == 10 && s.fps < 12 && s.ticks < 12;
    }

    /** Half way between the 10 ticks a second of a slowed client and the full 20: a loaded machine must not fail this. */
    private static void full(LogicCase c, String what, Speed s) {
        c.check(what + ": full speed", fast(s), s.toString());
    }

    private static boolean fast(Speed s) {
        return s.reason.equals("NONE") && s.limit > 30 && s.fps > 15 && s.ticks > 15;
    }

    /** {@code idle}: at every tick the last input is made ten and a half minutes old, so a mouse over the window changes nothing. */
    private static Speed measure(int seconds, boolean idle) {
        OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
        long t0 = System.nanoTime();
        long cpu0 = os.getProcessCpuTime();
        long frames0 = FrameClock.frameCount();
        long ticks0 = FrameClock.tickCount();
        int server0 = serverTicks();
        while (System.nanoTime() - t0 < seconds * 1_000_000_000L) {
            if (idle) {
                idleSince(Util.getMillis() - 630_000L);
            }
            ctx.waitTick();
        }
        double s = (System.nanoTime() - t0) / 1e9;
        double cores = (os.getProcessCpuTime() - cpu0) / 1e9 / s;
        double server = (serverTicks() - server0) / s;
        double fps = (FrameClock.frameCount() - frames0) / s;
        double ticks = (FrameClock.tickCount() - ticks0) / s;
        return ctx.computeOnClient(mc -> {
            FramerateLimitTracker t = mc.getFramerateLimitTracker();
            return new Speed(fps, ticks, server, cores, t.getFramerateLimit(), t.getThrottleReason().name());
        });
    }

    private static int serverTicks() {
        return ctx.computeOnClient(mc -> mc.getSingleplayerServer().getTickCount());
    }

    /** On "Minimized" the game never slows an idle client, and a run may start with that in its options file. */
    private static InactivityFpsLimit option(InactivityFpsLimit value) {
        return ctx.computeOnClient(mc -> {
            InactivityFpsLimit before = mc.options.inactivityFpsLimit().get();
            mc.options.inactivityFpsLimit().set(value);
            return before;
        });
    }

    private static void idleSince(long millis) {
        ctx.runOnClient(mc -> set(FramerateLimitTracker.class, mc.getFramerateLimitTracker(), "latestInputTime", millis));
    }

    /** The flag alone: a window that is really minimized and brought back would take the focus from whoever is at the PC. */
    private static void minimized(boolean on) {
        ctx.runOnClient(mc -> set(Window.class, mc.getWindow(), "iconified", on));
    }

    private static void set(Class<?> owner, Object target, String field, Object value) {
        try {
            var f = owner.getDeclaredField(field);
            f.setAccessible(true);
            f.set(target, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(owner.getSimpleName() + "." + field, e);
        }
    }
}
