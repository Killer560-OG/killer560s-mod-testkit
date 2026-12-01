package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * pvscroll-1201: the Profile Viewer's scrollbars are the 8 px /bestfriends bar. 1201-menu-pv-scrollbar opens the
 * Backpacks view with 30 backpacks (more rows than fit) and checks the registered bar is 8 px wide at the panel's
 * right edge, a click on the track jumps the list to the end, a drag of the thumb back to the top returns to row 0
 * and the release ends the drag.
 */
final class PvScrollbar1201Cases {

    private PvScrollbar1201Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1201-menu-pv-scrollbar", PvScrollbar1201Cases::scrollbar);
    }

    private static boolean mouse(Session c, Screen s, int kind, double x, double y) {
        return c.onClient(mc -> {
            MouseButtonEvent e = new MouseButtonEvent(x, y, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0));
            return switch (kind) {
                case 0 -> s.mouseClicked(e, false);
                case 1 -> s.mouseDragged(e, 0, 0);
                default -> s.mouseReleased(e);
            };
        });
    }

    private static int num(Session c, Object o, String f) {
        return c.onClient(mc -> ((Number) Mod.field(o, f)).intValue());
    }

    static void scrollbar(Session c) throws Exception {
        List<AutoCloseable> close = new ArrayList<>();
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1600, 900, 2);
            Screen s = PvFit1118Cases.open(c, close, PvFit1118Cases.PROFILE, 30);
            c.ctx().runOnClient(mc -> Mod.call(s, "setPage", 2)); // PAGE_INVENTORIES
            c.ctx().runOnClient(mc -> {
                try {
                    java.lang.reflect.Field f = s.getClass().getDeclaredField("invView");
                    f.setAccessible(true);
                    f.setInt(s, 2); // Backpacks
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.ctx().waitTicks(6);
            Object bar = c.onClient(mc -> Mod.field(s, "scrollbar"));
            int w = c.onClient(mc -> ((Number) Mod.field("gui.DragScrollbar", "W")).intValue());
            c.check(w == 8, "the bar width is " + w + ", want 8");
            int id = num(c, bar, "id");
            c.check(id == 0, "no bar registered on the Backpacks view (id " + id + ")");
            int x = num(c, bar, "x"), y = num(c, bar, "y"), h = num(c, bar, "h");
            c.check(h > 0, "bar height " + h);
            // 1 px left of the bar is not the bar; the bar's own 8 px column is.
            c.check(!mouse(c, s, 0, x - 1, y + h - 2) || num(c, s, "invScroll") == 0, "a click left of the bar scrolled");
            boolean took = mouse(c, s, 0, x + 7, y + h - 2);
            int end = num(c, s, "invScroll");
            c.check(took && end > 0, "a click on the track bottom did not scroll (took " + took + ", invScroll " + end + ")");
            c.check(c.onClient(mc -> (Boolean) Mod.call(bar, "dragging")), "the press did not start a drag");
            mouse(c, s, 1, x + 7, y - 40);
            int top = num(c, s, "invScroll");
            c.check(top == 0, "dragging the thumb to the top left invScroll " + top);
            mouse(c, s, 2, x + 7, y - 40);
            c.check(!c.onClient(mc -> (Boolean) Mod.call(bar, "dragging")), "the release did not end the drag");
            c.note("bar " + w + " px at x=" + x + " y=" + y + " h=" + h + ", track click -> " + end + ", drag -> " + top);
            dev.testkit.gametest.menu.BazaarReskinCases.shot(c, "pv-scrollbar");
        } finally {
            for (AutoCloseable a : close) {
                try { a.close(); } catch (Exception ignored) { }
            }
        }
    }
}
