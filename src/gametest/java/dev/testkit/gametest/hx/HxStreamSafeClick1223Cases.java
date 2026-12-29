package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.Arrays;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1223-hx-streamsafe-click-back (mod streamsafe-clickback-1223). In killer560's 12-14 and 12-15 sessions the game stood
 * still for 213 to 227 ms eight times in F7 runs, each time as he came back to it from another window while the Stream Safe
 * window was up. That window was made on the overlay's own thread, which answers Windows only every 50 ms, and Windows
 * makes the game's thread wait for four answers whenever it restacks the game's window.
 *
 * <p>With boxes on the overlay this restacks the game's window from the client thread, as a click back into it does, and
 * times it. Then the overlay window must still hide when nothing is drawn, and come back with its boxes after the
 * overlay's idle stop (5 s). The client's window (hidden in most runs) is put far off every screen and shown there without
 * being activated: nothing is raised over the desktop and no focus moves.
 */
final class HxStreamSafeClick1223Cases {

    private static final String OV = "util.StreamSafeOverlay";
    private static final int COLOR = 0xFFFF00FF;
    private static final int OFF = -20_000;
    private static final int NOSIZE = 1, NOMOVE = 2, NOZORDER = 4, NOACTIVATE = 0x10;
    private static final long TOP = 0L, BOTTOM = 1L;
    private static final int GW_OWNER = 4;
    private static boolean listening;
    private static volatile boolean drawing;

    private HxStreamSafeClick1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-streamsafe-click-back", HxStreamSafeClick1223Cases::clickBack);
    }

    private static long[] stats() {
        return (long[]) Mod.staticCall(OV, "stats");
    }

    /** A function of the mod's own user32 interface (public on every jar). */
    private static Object user32(String name, Object... args) {
        try {
            for (Method m : Mod.cls("util.Win32$User32").getMethods()) {
                if (m.getName().equals(name)) return m.invoke(Mod.staticCall("util.Win32", "user32"), args);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
        throw new AssertionError("no user32 " + name);
    }

    private static boolean visible(long hwnd) {
        return (Boolean) user32("IsWindowVisible", hwnd);
    }

    /** Boxes on every side of the camera, so some are in view whichever way it looks. */
    private static void draw(LevelRenderContext context) {
        if (!drawing || !(Boolean) Mod.staticCall(OV, "begin", context)) return;
        Vec3 eye = context.levelState().cameraRenderState.pos;
        for (int i = 0; i < 8; i++) {
            double x = eye.x + Math.cos(i * Math.PI / 4) * 5, z = eye.z + Math.sin(i * Math.PI / 4) * 5;
            Mod.staticCall(OV, "box", x - 0.5, eye.y - 0.5, z - 0.5, x + 0.5, eye.y + 0.5, z + 0.5, COLOR, 2f, 0);
        }
    }

    private static void boxesUp(Session c, String when) {
        drawing = true;
        c.waitUntil("the overlay window with boxes " + when, mc -> stats()[10] == 1 && stats()[11] > 0
                && visible(stats()[8]) && (Long) Mod.staticCall(OV, "drawnPixels") > 0, 200);
    }

    private static void clickBack(Session c) {
        if (!(Boolean) Mod.staticField(OV, "SUPPORTED")) {
            c.skipLegit("no Stream Safe in this build or on this system");
            return;
        }
        dungeon(c);
        c.check(Mod.staticCall("util.Win32", "ensureLoaded") == null, "user32 did not load");
        long game = c.onClient(mc -> (Long) Mod.staticCall("compat.McWindow", "win32Handle", mc.getWindow()));
        int[] was = new int[4];
        boolean shown = visible(game);
        user32("GetWindowRect", game, was);
        try {
            c.onClient(mc -> {
                if (!listening) {
                    listening = true;
                    LevelRenderEvents.COLLECT_SUBMITS.register(HxStreamSafeClick1223Cases::draw);
                }
                user32("SetWindowPos", game, TOP, OFF, OFF, 0, 0, NOSIZE | NOZORDER | NOACTIVATE);
                return user32("ShowWindow", game, 4 /* SW_SHOWNOACTIVATE */);
            });
            boxesUp(c, "over the shown client");
            long overlay = stats()[8];
            c.check((Long) user32("GetWindow", overlay, GW_OWNER) == game, "the overlay window is not the game window's own");

            double[] ms = new double[7];
            for (int i = 0; i < ms.length; i++) {
                long after = i % 2 == 0 ? BOTTOM : TOP;
                ms[i] = c.onClient(mc -> {
                    long t0 = System.nanoTime();
                    user32("SetWindowPos", game, after, 0, 0, 0, 0, NOSIZE | NOMOVE | NOACTIVATE);
                    return (System.nanoTime() - t0) / 1e6;
                });
                c.ctx().waitTicks(4);
            }
            double[] sorted = ms.clone();
            Arrays.sort(sorted);
            int gameThread = (Integer) user32("GetWindowThreadProcessId", game, new int[1]);
            int overlayThread = (Integer) user32("GetWindowThreadProcessId", overlay, new int[1]);
            c.note(String.format(java.util.Locale.ROOT, "restacking the game window took %s ms (median %.1f); its thread is %d,"
                    + " the overlay window's %d", Arrays.toString(Arrays.stream(ms).mapToLong(Math::round).toArray()),
                    sorted[3], gameThread, overlayThread));
            c.check(sorted[3] < 40, String.format(java.util.Locale.ROOT, "the game stands still for %.0f ms when its window is"
                    + " restacked under the Stream Safe window", sorted[3]));
            c.check(gameThread == overlayThread, "the overlay window belongs to another thread than the game's");

            drawing = false;
            c.waitUntil("the overlay window to hide", mc -> !visible(overlay), 60);
            c.ctx().waitTicks(130);   // past the overlay's idle stop
            boxesUp(c, "after the idle stop");
            c.check(stats()[9] == 0x11, "the overlay window is not excluded from capture");
            c.check(stats()[16] == 0, "the overlay reported a failure");
        } finally {
            drawing = false;
            c.onClient(mc -> {
                if (!shown) user32("ShowWindow", game, 0 /* SW_HIDE */);
                return user32("SetWindowPos", game, BOTTOM, was[0], was[1], 0, 0, NOSIZE | NOACTIVATE);
            });
        }
    }
}
