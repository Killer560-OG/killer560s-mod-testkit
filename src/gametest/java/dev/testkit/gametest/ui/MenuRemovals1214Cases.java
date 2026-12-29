package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.util.List;
import java.util.Map;

/**
 * 1214-ui-noresetpos: no Reset Position row is left, and the Accessory Advisor box and the scoreboard go back to their
 * default spot by a right click in Edit HUD and (the advisor) by the card's Reset.
 * 1214-ui-reset-spots: Clear Design and Leap Order's Reset All sit at the footer's right end, away from Back, and need a second press.
 */
final class MenuRemovals1214Cases {

    private static final String ID = "accessory_advisor_panel";
    private static final String ADV_CFG = "accadvisor.AccessoryAdvisorConfig";
    private static final String BOARD_CFG = "scoreboard.CustomScoreboardConfig";

    private MenuRemovals1214Cases() {
    }

    @SuppressWarnings("unchecked")
    static void noResetPosition(UiCase c) throws Exception {
        boolean advWas = (Boolean) Mod.call(Mod.cfg(ADV_CFG), "isEnabled");
        boolean boardWas = (Boolean) Mod.call(Mod.cfg(BOARD_CFG), "isEnabled");
        Object hud = c.onClient(mc -> Mod.staticCall("hud.HudConfig", "getInstance"));
        boolean showAll = (Boolean) Mod.call(hud, "isEditorShowAll");
        try {
            c.onClient(mc -> {
                Mod.set(ADV_CFG, "setEnabled", true);
                Mod.set(BOARD_CFG, "setEnabled", true);
                Mod.call(hud, "setEditorShowAll", false);
                return null;
            });
            c.onClient(mc -> MenuACases.leaves());
            for (int i = 0; i < 60 && !(Boolean) c.onClient(mc -> Mod.staticCall("gui.CardReset", "ready")); i++) {
                Thread.sleep(250);
            }
            String rows = c.onClient(mc -> {
                try {
                    Object tab = Mod.cls("gui.tab.AccessoryAdvisorTab").getConstructor().newInstance();
                    List<AbstractWidget> ws = (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
                    return ws.stream().map(w -> w.getMessage().getString()).toList().toString();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(rows.contains("Rows:"), "control: the advisor tab built no rows " + rows);
            c.check(!rows.contains("Reset Position"), "the advisor tab still has Reset Position: " + rows);

            // The card's Reset.
            c.onClient(mc -> Mod.call(hud, "setPosition", ID, 200, 100));
            boolean reset = c.onClient(mc -> {
                Object tab = MenuACases.leaves().stream()
                        .filter(t -> t.getClass().getSimpleName().equals("AccessoryAdvisorTab")).findFirst().orElseThrow();
                return (Boolean) Mod.staticCall("gui.CardReset", "reset", tab);
            });
            c.check(reset, "the Accessory Advisor card has no Reset");
            c.check(!(Boolean) c.onClient(mc -> Mod.call(hud, "hasPosition", ID)), "the card's Reset kept the panel's spot");

            // Right click in Edit HUD, for the advisor box and the scoreboard (which keeps its own anchor).
            c.onClient(mc -> {
                Mod.set(ADV_CFG, "setEnabled", true);
                Mod.set(BOARD_CFG, "setEnabled", true);
                Mod.call(hud, "setPosition", ID, 200, 100);
                return null;
            });
            open(c);
            rightClick(c, ID);
            c.check(!(Boolean) c.onClient(mc -> Mod.call(hud, "hasPosition", ID)), "right click in Edit HUD kept the spot");

            Object board = c.onClient(mc -> Mod.call(Mod.cfg(BOARD_CFG), "getAnchorSide"));
            int gap = c.onClient(mc -> (Integer) Mod.call(Mod.cfg(BOARD_CFG), "getEdgeGap"));
            c.onClient(mc -> {
                Mod.call(Mod.cfg(BOARD_CFG), "setAnchor", Mod.enumValue(BOARD_CFG + "$Side", "LEFT"), 60, 20);
                return null;
            });
            open(c);
            String id = c.onClient(mc -> ((List<Object>) R.get(McCompat.screen(mc), "shown")).stream()
                    .filter(e -> e.getClass().getName().contains("CustomScoreboard"))
                    .map(e -> (String) Mod.call(e, "id")).findFirst().orElse(null));
            c.check(id != null, "Edit HUD does not list the scoreboard");
            rightClick(c, id);
            Object side = c.onClient(mc -> Mod.call(Mod.cfg(BOARD_CFG), "getAnchorSide"));
            c.check("RIGHT".equals(String.valueOf(side)), "right click left the scoreboard anchored " + side);
            c.note("advisor: card Reset and right click restore it; scoreboard " + board + "/" + gap + " back to " + side);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "clearPosition", ID);
                Mod.call(hud, "setEditorShowAll", showAll);
                Mod.call(Mod.cfg(BOARD_CFG), "resetAnchor");
                Mod.set(ADV_CFG, "setEnabled", advWas);
                Mod.set(BOARD_CFG, "setEnabled", boardWas);
                return null;
            });
        }
    }

    private static void open(UiCase c) {
        c.onClient(mc -> {
            for (Object e : (List<?>) Mod.staticCall("hud.HudElementRegistry", "all")) {
                String id = (String) Mod.call(e, "id");
                if (id.equals(ID) || e.getClass().getName().contains("CustomScoreboard")) {
                    Mod.staticCall("hud.HudSeen", "markDrawn", id);
                }
            }
            try {
                McCompat.setScreen(mc, (Screen) Mod.cls("hud.HudEditorScreen").getConstructor(Screen.class)
                        .newInstance((Object) null));
                return null;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.ticks(3);
    }

    /** A real right click just inside the element's box in the open editor. */
    @SuppressWarnings("unchecked")
    private static void rightClick(UiCase c, String id) {
        double[] at = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            int[] p = ((Map<String, int[]>) R.get(s, "livePositions")).get(id);
            if (p == null) {
                throw new AssertionError("Edit HUD has no box for " + id);
            }
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            var w = mc.getWindow();
            return new double[]{(p[0] + 2) * f * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                    (p[1] + 2) * f * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
        });
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ticks(2);
        c.ctx().getInput().pressMouse(McKeys.mouse(1));
        c.ticks(3);
    }

    static void resetSpots(UiCase c) throws Exception {
        try {
            Screen s = c.onClient(mc -> {
                try {
                    Screen scr = (Screen) Mod.cls("gui.CapeDesignerScreen").getConstructor(Screen.class)
                            .newInstance((Object) null);
                    McCompat.setScreen(mc, scr);
                    return scr;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.ticks(3);
            footerRight(c, s, "Clear Design");
            footerRight(c, LeapWizardCases.openPage1(c), "Reset All");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    /** The button ends the footer at the right, Back is at the header's left end, and one press only asks. */
    private static void footerRight(UiCase c, Screen s, String label) {
        AbstractWidget back = InvBatchCases.widget(c, s, "Back");
        AbstractWidget b = InvBatchCases.widget(c, s, label);
        int[] p = c.onClient(mc -> (int[]) Mod.call(s, "themedPanelBounds"));
        c.check(back.getX() == p[0] + 4 && back.getY() == p[1] + 4, "Back is not at the left end of the header");
        int right = p[0] + p[2] - (b.getX() + b.getWidth());
        int under = p[1] + p[3] - (b.getY() + b.getHeight());
        c.check(right == 8 && under == 8, label + " ends " + right + " from the panel's right edge and " + under + " above its bottom, not 8");
        InvBatchCases.clickWidget(c, s, b);
        c.ticks(3);
        String after = c.onClient(mc -> b.getMessage().getString());
        c.check(after.contains("Sure?"), label + " acted on the first press, label '" + after + "'");
        c.note(label + " at the footer's right end, first press: " + after);
    }
}
