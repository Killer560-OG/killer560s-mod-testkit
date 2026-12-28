package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;

import java.util.Map;
import java.util.function.Supplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1225-hx-cursor-stay (mod cursorstay-1225): the server closes one menu and opens the next, as Hypixel does between pages. With the
 * card OFF the game puts the mouse in the middle of the window; ON it stays exactly where it was, at once, after a short gap, and
 * after he closed the first menu himself. In the middle as usual: a menu later than Longest Gap, his own inventory, the chat, and
 * the menu after one of those.
 */
final class HxCursorStay1225Cases {

    private static final String F = "cursorstay.CursorStay";

    private HxCursorStay1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-cursor-stay", HxCursorStay1225Cases::cursor);
    }

    private static void menu(Session c, String title) {
        c.hx().menu(title, 6, Map.of(13, "minecraft:stone"), null);
        c.waitUntil("the menu " + title, mc -> {
            Screen s = McCompat.screen(mc);
            return s != null && s.getTitle().getString().equals(title);
        }, 60);
    }

    /** Where the game itself put the mouse for a menu opened from the world: a hidden window has no true middle. */
    private static double[] middle;

    /** The first page, with the mouse put on a spot off the middle; returns that spot. */
    private static double[] firstPage(Session c) {
        c.hx().call("menu.close");
        c.waitUntil("no screen", mc -> McCompat.screen(mc) == null, 60);
        c.ctx().waitTicks(2);
        menu(c, "Page 1");
        c.ctx().waitTicks(2);
        if (middle == null) { // the first page, with the card off: with it on, a page soon after the last one keeps the old spot
            middle = mouse(c);
        }
        double[] at = c.onClient(mc -> new double[]{mc.getWindow().getScreenWidth() / 2 + 77, mc.getWindow().getScreenHeight() / 2 - 41});
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ctx().waitTicks(2);
        double[] got = mouse(c);
        c.check(got[0] == at[0] && got[1] == at[1], "the test's mouse is at " + got[0] + "," + got[1] + ", not where it was put");
        return at;
    }

    private static double[] mouse(Session c) {
        return c.onClient(mc -> new double[]{mc.mouseHandler.xpos(), mc.mouseHandler.ypos()});
    }

    /** The mouse is free and within a pixel of {@code spot}, or of the window's middle for null (a half pixel in an odd window). */
    private static void at(Session c, String what, double[] spot) {
        double[] want = spot == null ? middle : spot;
        double[] got = mouse(c);
        boolean free = c.onClient(mc -> !mc.mouseHandler.isMouseGrabbed());
        c.check(free && Math.abs(got[0] - want[0]) < 1.0 && Math.abs(got[1] - want[1]) < 1.0, what + ": the mouse is at " + got[0] + "," + got[1] + (free ? "" : ", still grabbed")
                + ", not at " + want[0] + "," + want[1]);
    }

    /** The server closes the menu and opens nothing for {@code ms} of real time, which is what the setting counts. */
    private static void close(Session c, long ms) {
        c.hx().call("menu.close");
        c.waitUntil("the server's close", mc -> McCompat.screen(mc) == null, 60);
        long since = System.nanoTime();
        do {
            c.ctx().waitTicks(1);
        } while (System.nanoTime() - since < ms * 1_000_000L);
    }

    private static void own(Session c, Supplier<Screen> screen) {
        run(c, () -> McCompat.setScreen(Minecraft.getInstance(), screen.get()));
        c.ctx().waitTicks(2);
    }

    private static void cursor(Session c) {
        Object cfg = Mod.field(F, "CFG");
        middle = null;
        try {
            hub(c);
            run(c, () -> Mod.call(cfg, "setEnabled", false));
            firstPage(c);
            menu(c, "Page 2");
            at(c, "the card OFF, the next page", null);

            run(c, () -> {
                Mod.call(cfg, "setEnabled", true);
                Mod.call(cfg, "set", "gap", 10);
            });
            double[] spot = firstPage(c);
            menu(c, "Page 2");
            at(c, "the next page", spot);
            menu(c, "Page 3");
            at(c, "the page after it", spot);
            run(c, () -> Mod.call(cfg, "set", "gap", 30));
            close(c, 250);
            menu(c, "Page 4");
            at(c, "a page 0.25 s after the last one closed", spot);
            run(c, () -> Minecraft.getInstance().player.closeContainer());
            c.ctx().waitTicks(2);
            menu(c, "Page 5");
            at(c, "a page right after he closed the last one", spot);

            run(c, () -> Mod.call(cfg, "set", "gap", 2));
            firstPage(c);
            close(c, 400);
            menu(c, "Late page");
            at(c, "a page 0.4 s later with Longest Gap 0.2 s", null);

            run(c, () -> Mod.call(cfg, "set", "gap", 30));
            firstPage(c);
            close(c, 0);
            own(c, () -> new InventoryScreen(Minecraft.getInstance().player));
            at(c, "his own inventory after a page", null);
            menu(c, "Page after the inventory");
            at(c, "a page opened over his inventory", null);
            firstPage(c);
            close(c, 0);
            own(c, () -> new ChatScreen("", false));
            at(c, "the chat after a page", null);
            own(c, () -> null);
            menu(c, "Page after the chat");
            at(c, "a page after the chat", null);
            c.note("OFF: middle; ON: kept at " + (int) spot[0] + "," + (int) spot[1] + " over 4 pages, one after a gap and one after his own close;"
                    + " a late page, his inventory and the chat: middle");
        } finally {
            run(c, () -> Mod.call(cfg, "load"));
            c.hx().call("menu.close");
            own(c, () -> null);
        }
    }
}
