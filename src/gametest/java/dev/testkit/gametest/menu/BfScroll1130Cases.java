package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;

import java.util.UUID;

/**
 * /bestfriends scrollbar (bfscroll-1130; killer560, 2026-11-30: "make the bar on the right larger and actually scroll by
 * putting my mouse on it"): 8 px wide, hover highlight, wheel over it scrolls, a thumb drag and a track click scroll, and a
 * press on the bar selects no row.
 */
final class BfScroll1130Cases {

    private static final String BF_SCREEN = "social.BestFriendsScreen";
    private static final String STORE = "social.BestFriendsStore";

    private BfScroll1130Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1130-menu-bestfriends-scrollbar", BfScroll1130Cases::scrollbar);
    }

    private static int scroll(Session c, Screen s) {
        return c.onClient(mc -> SocialCases.intField(s, "scroll"));
    }

    private static void cursor(Session c, double gx, double gy) {
        double sc = c.onClient(mc -> mc.getWindow().getGuiScale());
        c.ctx().getInput().setCursorPos(gx * sc, gy * sc);
        c.ctx().waitTicks(2);
    }

    /** Left button down (1) or up (0) through vanilla's MouseHandler, so the press stays held while the cursor moves. */
    private static void button(Session c, int action) {
        c.ctx().runOnClient(mc -> Mod.call(mc.mouseHandler, "onButton", mc.getWindow().handle(),
                new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0), action));
        c.ctx().waitTicks(2);
    }

    static void scrollbar(Session c) throws Exception {
        try (SocialCases.Env env = new SocialCases.Env(c)) {
            BazaarV3Cases.setWindow(c, 1920, 1080, 2);
            env.cfg.set("social.BestFriendsConfig", "DungeonOnlyFilter", false);
            c.ctx().runOnClient(mc -> {
                Mod.call(Mod.cfg("social.BestFriendsConfig"), "setEnabled", true);
                for (int i = 0; i < 40; i++) {
                    Object rec = Mod.staticCall(STORE, "getOrCreate",
                            UUID.fromString("5a1c0de0-0000-4000-8000-0000000b" + String.format("%04d", i)), "HxBfScroll" + String.format("%02d", i));
                    HxKit.setInstanceField(rec, "totalPartyMs", 60_000L + i * 1000L);
                }
            });
            Screen s = SocialCases.open(c, BF_SCREEN);
            c.ctx().waitTicks(2);
            int listX = c.onClient(mc -> SocialCases.intField(s, "listX"));
            int listY = c.onClient(mc -> SocialCases.intField(s, "listY"));
            int listW = c.onClient(mc -> SocialCases.intField(s, "listW"));
            int listH = c.onClient(mc -> SocialCases.intField(s, "listH"));
            int trackX = c.onClient(mc -> (Integer) Mod.call(s, "trackX"));
            int max = c.onClient(mc -> (Integer) Mod.call(s, "maxScroll"));
            c.check(listX + listW - trackX == 8, "the bar is " + (listX + listW - trackX) + " px wide, not 8");
            c.check(max > 0, "40 records did not make the list scroll (max " + max + ")");
            double barX = trackX + 4.0;
            int thumbH = Math.min(listH, Math.max(8, listH * listH / (listH + max))); // the shared DragScrollbar's thumb

            // wheel with the cursor on the bar
            cursor(c, barX, listY + listH / 2.0);
            int before = scroll(c, s);
            c.ctx().getInput().scroll(-1);
            c.ctx().waitTicks(2);
            c.check(scroll(c, s) > before, "wheel over the bar did not scroll (" + before + " -> " + scroll(c, s) + ")");

            // press the thumb and drag to the bottom of the track
            int ty = listY + (listH - thumbH) * scroll(c, s) / max;
            cursor(c, barX, ty + thumbH / 2.0);
            button(c, 1);
            c.ctx().waitTicks(2);
            c.check(c.onClient(mc -> Mod.field(s, "selected")) == null, "a press on the bar selected a row");
            c.check((Boolean) c.onClient(mc -> Mod.call(Mod.field(s, "bar"), "dragging")), "a press on the thumb did not start a drag: bar x " + barX + " thumb y " + ty
                    + " h " + thumbH + " cursor " + c.onClient(mc -> mc.mouseHandler.xpos() / mc.getWindow().getGuiScale() + ","
                    + mc.mouseHandler.ypos() / mc.getWindow().getGuiScale())
                    + " screen " + SocialCases.current(c) + " scroll " + scroll(c, s) + "/" + max);
            cursor(c, barX, listY + listH + 30);
            button(c, 0);
            c.ctx().waitTicks(2);
            c.check(scroll(c, s) == max, "dragging the thumb to the bottom gave scroll " + scroll(c, s) + ", want " + max);
            c.check(c.onClient(mc -> Mod.field(s, "selected")) == null, "the drag selected a row");

            // click the track near the top: the thumb jumps there
            cursor(c, barX, listY + 6);
            button(c, 1);
            c.ctx().waitTicks(2);
            button(c, 0);
            c.ctx().waitTicks(2);
            c.check(scroll(c, s) < max / 4, "a click near the top of the track left scroll at " + scroll(c, s) + " of " + max);
            c.check(c.onClient(mc -> Mod.field(s, "selected")) == null, "a track click selected a row");

            // a row click still selects (the bar did not eat the whole list)
            SocialCases.pressAt(c, new int[]{listX + 40, listY, listW - 80, 20});
            c.check(c.onClient(mc -> Mod.field(SocialCases.current(c), "selected")) != null, "a row press no longer opens the detail");
        }
    }
}
