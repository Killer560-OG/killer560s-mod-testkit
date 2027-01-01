package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.awt.image.BufferedImage;
import java.nio.file.Path;

/**
 * 1224-ui-light-textbox (mod light-theme-smear-1224): on a light theme the drawer header's Reset and star and a text box's
 * hint and typed value are dark text with no shadow; on Amber they keep the shadow and vanilla's near-white. Read off the
 * screenshot: a shadow under dark text is nearly black, far darker than the text.
 */
final class LightTextBox1224Cases {

    private static final String CFG = "namechanger.NameChangerConfig";

    private LightTextBox1224Cases() {
    }

    static void boxes(UiCase c) throws Exception {
        c.check(CardResetCases.ready(c), "the card ownership scan never finished"); // no Reset is drawn before it
        Object cfg = Mod.cfg(CFG);
        Object menu = Mod.cfg("gui.MenuConfig");
        Object was = c.onClient(mc -> Mod.call(menu, "getTheme"));
        Object others = c.onClient(mc -> Mod.call(cfg, "isRandomizeOthers"));
        Object named = c.onClient(mc -> Mod.call(cfg, "isRandomizedName"));
        Object base = c.onClient(mc -> Mod.call(cfg, "getRandomBaseName"));
        try {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setRandomizeOthers", true);
                Mod.call(cfg, "setRandomizedName", true);
            });
            for (String theme : new String[]{"LIGHT", "PALE", "AMBER"}) {
                for (String value : new String[]{"", "Steve"}) {
                    look(c, cfg, menu, theme, value);
                }
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfg, "setRandomizeOthers", others);
                Mod.call(cfg, "setRandomizedName", named);
                Mod.call(cfg, "setRandomBaseName", base);
                Mod.call(menu, "resetCustom");
                Mod.call(menu, "setTheme", was);
            });
        }
    }

    private static void look(UiCase c, Object cfg, Object menu, String theme, String value) throws Exception {
        boolean light = !theme.equals("AMBER");
        String tag = theme + (value.isEmpty() ? " empty" : " typed") + ": ";
        Screen s = c.onClient(mc -> {
            try {
                Mod.call(cfg, "setRandomBaseName", value);
                Mod.call(menu, "setTheme", Mod.enumValue("gui.MenuTheme", theme.equals("AMBER") ? "AMBER" : "LIGHT"));
                if (theme.equals("PALE")) {
                    // a second light theme: a Custom one with a pale green panel
                    Mod.call(menu, "setCustomColour", Mod.enumValue("gui.MenuTheme$Slot", "PANEL"), 0xFFCFE8D0);
                }
                Screen open = MenuACases.open(mc);
                Mod.call(open, "openFeature", MenuACases.leaf("NickhiderTab"));
                return open;
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
        c.ctx().getInput().setCursorPos(1, 1);
        c.ticks(12);
        EditBox box = c.onClient(mc -> {
            for (AbstractWidget w : MenuACases.paneRows(s)) {
                if (w instanceof EditBox e) {
                    return e;
                }
            }
            return null;
        });
        check(c, box != null, tag + "no text box in the Nickhider drawer");
        if (box == null) {
            return;
        }
        int[] rect = c.onClient(mc -> new int[]{box.getX() + 2, box.getY() + 2, box.getWidth() - 4, box.getHeight() - 4});
        int[] reset = c.onClient(mc -> (int[]) Mod.call(s, "drawerResetBounds"));
        int[] star = c.onClient(mc -> (int[]) Mod.call(s, "drawerStarBounds"));
        check(c, reset != null, tag + "the drawer has no Reset");
        String name = c.name() + "-" + theme.toLowerCase(java.util.Locale.ROOT) + (value.isEmpty() ? "-empty" : "-typed");
        Path taken = c.ctx().takeScreenshot(Report.fileName(name));
        Report.screenshot(name, taken);
        BufferedImage img = javax.imageio.ImageIO.read(taken.toFile());
        double scale = img.getWidth() / (double) (int) c.onClient(mc -> s.width);
        int inBox = darkest(img, scale, rect);
        int dim = lum(c.onClient(mc -> (Integer) Mod.field("gui.MenuStyle", "DIM")));
        int dim2 = lum(c.onClient(mc -> (Integer) Mod.field("gui.MenuStyle", "DIM2")));
        int inReset = reset == null ? -1 : darkest(img, scale, reset);
        int inStar = darkest(img, scale, star);
        boolean shadow = (Boolean) c.onClient(mc -> Mod.field(box, "textShadow"));
        int colour = (Integer) c.onClient(mc -> Mod.field(box, "textColor"));
        int txt = c.onClient(mc -> (Integer) Mod.field("gui.MenuStyle", "TXT"));
        c.note(tag + "shadow " + shadow + ", color " + Integer.toHexString(colour) + ", darkest box " + inBox + ", Reset "
                + inReset + " (dim " + dim + "), star " + inStar + " (dim2 " + dim2 + ")");
        check(c, shadow == !light, tag + "the box draws its text " + (shadow ? "with" : "without") + " a shadow");
        check(c, colour == (light ? txt : EditBox.DEFAULT_TEXT_COLOR), tag + "the box text color is " + Integer.toHexString(colour));
        // Something was drawn in all three places, and on a light theme nothing near a shadow's black.
        check(c, inBox < (light ? 140 : 90), tag + "no text read in the box (darkest " + inBox + ")");
        if (light) {
            // The hint is §8 (85) and a typed value the theme's text (about 34); a shadow of either is a quarter of it.
            int floor = value.isEmpty() ? 60 : lum(txt) - 10;
            check(c, inBox >= floor, tag + "a shadow under the box text (darkest " + inBox + ", want " + floor + ")");
            check(c, inReset >= dim - 30 && inReset < dim + 40, tag + "Reset's darkest pixel is " + inReset + ", its color " + dim);
            check(c, inStar >= dim2 - 30 && inStar < dim2 + 60, tag + "the star's darkest pixel is " + inStar + ", its color " + dim2);
        } else {
            check(c, inReset < dim / 2, tag + "Reset lost its shadow (darkest " + inReset + ", color " + dim + ")");
        }
    }

    /** Records and goes on, so every theme gets its picture. */
    private static void check(UiCase c, boolean ok, String message) {
        if (!ok) {
            c.problem(message);
        }
    }

    private static int lum(int argb) {
        return (((argb >> 16) & 0xFF) * 299 + ((argb >> 8) & 0xFF) * 587 + (argb & 0xFF) * 114) / 1000;
    }

    /** The lowest luminance inside {x, y, w, h} in GUI units. */
    private static int darkest(BufferedImage img, double scale, int[] r) {
        int min = 255;
        for (int y = (int) (r[1] * scale); y < (int) ((r[1] + r[3]) * scale) && y < img.getHeight(); y++) {
            for (int x = (int) (r[0] * scale); x < (int) ((r[0] + r[2]) * scale) && x < img.getWidth(); x++) {
                min = Math.min(min, lum(img.getRGB(x, y)));
            }
        }
        return min;
    }
}
