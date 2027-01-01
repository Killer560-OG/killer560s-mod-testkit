package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.awt.image.BufferedImage;

/**
 * 1224-ui-light-gold-text: the "§6" written into a label is amber's accent, so under the Light theme no menu text is
 * drawn gold: a button's value (Breaker Aura's config, cheat jar), a text line (a Position Message's name) and a button on
 * a themed screen (Croesus Tracker's Profile button). Amber keeps the gold in the menu, which also proves the pixels are
 * found; a themed screen draws a button's value in the theme's accent under every theme, so there the accent is the proof.
 */
final class LightGold1224Cases {

    private static final int GOLD = 0xFFAA00;

    private LightGold1224Cases() {
    }

    static void run(UiCase c) throws Exception {
        String old = MenuACases.themeName();
        try {
            for (String theme : new String[]{"AMBER", "LIGHT"}) {
                c.onClient(mc -> {
                    Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                    return null;
                });
                if (Mod.isCheat()) {
                    // On: the card greys an OFF feature's rows, so no value there has its own color.
                    boolean aura = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg(AURA), "isBreakerAuraEnabledRaw"));
                    c.onClient(mc -> {
                        Mod.call(Mod.cfg(AURA), "setBreakerAuraEnabled", true);
                        return null;
                    });
                    Screen breaker = tab(c, "BreakerAuraTab");
                    press(c, breaker, "Turn on"); // the setter alone is not saved, so opening the menu may have read it back off
                    check(c, theme, "Breaker Aura config value", breaker, "Choose Breaker Aura Config", false);
                    c.onClient(mc -> {
                        Mod.call(Mod.cfg(AURA), "setBreakerAuraEnabled", aura);
                        Mod.call(Mod.cfg(AURA), "save");
                        return null;
                    });
                }
                // Posmsg is off by default and lists its waypoints only while on; the name row reads "name - where" once label() strips the color codes.
                Object posmsg = c.onClient(mc -> Mod.cfg("posmsg.PosmsgConfig"));
                boolean on = c.onClient(mc -> (Boolean) Mod.call(posmsg, "isEnabledRaw"));
                c.onClient(mc -> {
                    Mod.call(posmsg, "setEnabled", true);
                    return null;
                });
                Screen names = tab(c, "PosmsgTab");
                press(c, names, "Turn on");
                check(c, theme, "Position Messages name", names, "Simon Says - ", false);
                c.onClient(mc -> {
                    Mod.call(posmsg, "setEnabled", on);
                    Mod.call(posmsg, "save");
                    return null;
                });
                Screen croesus = c.onClient(mc -> {
                    try {
                        Screen s = (Screen) Mod.cls("croesus.CroesusTrackerScreen").getConstructor(Screen.class)
                                .newInstance((Object) null);
                        McCompat.setScreen(mc, s);
                        return s;
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                check(c, theme, "Croesus Profile button", croesus, "Profile: ", true);
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", old));
                return null;
            });
        }
    }

    private static final String AURA = "dungeonextras.DungeonExtrasConfig";

    private static Screen tab(UiCase c, String id) {
        return c.onClient(mc -> {
            try {
                Screen s = MenuACases.open(mc);
                Mod.call(s, "openFeature", MenuACases.leaf(id));
                return s;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    /** Presses the first button that says {@code part}, when there is one. */
    private static void press(UiCase c, Screen s, String part) {
        c.ticks(5);
        c.onClient(mc -> {
            for (var child : java.util.List.copyOf(s.children())) {
                if (child instanceof AbstractWidget w && ModScreenDriver.label(w).contains(part)) {
                    MenuACases.press(s, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                    break;
                }
            }
            return null;
        });
    }

    /**
     * Gold pixels inside the first widget whose text holds {@code part}: some under Amber, none under Light. A
     * {@code themed} screen's button draws its value in the accent instead: that must be found, and no gold under Light.
     */
    private static void check(UiCase c, String theme, String what, Screen s, String part, boolean themed) {
        c.ticks(5);
        BufferedImage img = InvBatchCases.shot(c, theme.toLowerCase() + "-" + what.replace(' ', '-').toLowerCase());
        int[] box = c.onClient(mc -> {
            for (AbstractWidget w : s.children().stream().filter(x -> x instanceof AbstractWidget)
                    .map(x -> (AbstractWidget) x).toList()) {
                if (ModScreenDriver.label(w).contains(part)) {
                    return new int[]{w.getX(), w.getY(), w.getWidth(), w.getHeight(), s.width};
                }
            }
            for (AbstractWidget w : s.getClass().getSimpleName().equals("ModScreen") ? MenuACases.paneRows(s)
                    : java.util.List.<AbstractWidget>of()) {
                if (ModScreenDriver.label(w).contains(part)) {
                    return new int[]{w.getX(), w.getY(), w.getWidth(), w.getHeight(), s.width};
                }
            }
            return null;
        });
        if (box == null) {
            c.problem(theme + " " + what + ": no widget says '" + part + "'");
            return;
        }
        double f = img.getWidth() / (double) box[4];
        int accent = c.onClient(mc -> (Integer) Mod.field("gui.MenuStyle", "OR"));
        int gold = count(img, box, f, GOLD);
        int found = themed ? count(img, box, f, accent) : gold;
        c.note(theme + " " + what + ": " + gold + " gold pixels" + (themed ? ", " + found + " accent pixels" : ""));
        if (theme.equals("AMBER") || themed) {
            c.check(found > 0, theme + " " + what + " draws no " + (themed ? "accent" : "gold") + ": the check finds nothing there");
        }
        if (!theme.equals("AMBER")) {
            c.check(gold == 0, theme + " " + what + " is still drawn gold (" + gold + " pixels)");
        }
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
    }

    private static int count(BufferedImage img, int[] box, double f, int color) {
        int n = 0;
        for (int y = (int) (box[1] * f); y < Math.min(img.getHeight(), (box[1] + box[3]) * f); y++) {
            for (int x = (int) (box[0] * f); x < Math.min(img.getWidth(), (box[0] + box[2]) * f); x++) {
                int p = img.getRGB(x, y);
                if (Math.abs((p >> 16 & 255) - (color >> 16 & 255)) <= 3 && Math.abs((p >> 8 & 255) - (color >> 8 & 255)) <= 3
                        && Math.abs((p & 255) - (color & 255)) <= 3) {
                    n++;
                }
            }
        }
        return n;
    }
}
