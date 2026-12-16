package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.world.inventory.Slot;

import java.awt.image.BufferedImage;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * hlorder-1213: one highlight per slot (util/SlotHighlights). Slot 10 holds the RNG Meter's best item and a RARE book, so
 * both RNG Meter Highlight Best and Item Rarity want it: it must look exactly as with rarity off (no blend), while slot 11
 * (rarity only) keeps its rarity square. Pixels are compared only where three shots of one state agree (a plain book: a glint would move between shots)
 */
final class HighlightOrderCases {

    private static final String RNG = "rngmeter.RngMeterConfig";
    private static final String RARITY = "itemrarity.ItemRarityConfig";
    private static final String TITLE = "Order Test RNG Meter";
    // name, slot, price, pity, id
    private static final Object[][] ITEMS = {
            {"Cleave VI", 10, 1_000_000L, 2_000L, "ENCHANTMENT_CLEAVE_6"},
            {"Critical VII", 11, 3_000_000L, 10_000L, "ENCHANTMENT_CRITICAL_7"},
    };

    private HighlightOrderCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1213-menu-highlight-order", HighlightOrderCases::order);
        MenuSuite.test(s, "1215-menu-slotstyle-draw", HighlightOrderCases::styleDraw);
        MenuSuite.test(s, "1215-menu-rng-highlight-color", HighlightOrderCases::color);
    }

    private static JsonObject menu() {
        Map<Integer, JsonObject> slots = new LinkedHashMap<>();
        for (Object[] it : ITEMS) {
            slots.put((Integer) it[1], FlipCroesusCases.item("minecraft:book", "§9" + it[0],
                    "§7Dungeon Score: §a0§7/§a" + String.format("%,d", it[3]), "", "§9§lRARE"));
        }
        return FlipCroesusCases.menu(TITLE, 3, slots, Map.of());
    }

    private static void prices(Session c, boolean put) {
        c.ctx().runOnClient(mc -> {
            Object prices = Mod.field("rngmeter.RngMeterEngine", "PRICES");
            for (Object[] it : ITEMS) {
                if (put) {
                    Mod.call(prices, "putBazaarPriceForTest", it[4], it[2], it[2]);
                } else {
                    Mod.call(prices, "removeBazaarPriceForTest", it[4]);
                }
            }
        });
    }

    /** Screenshot-pixel boxes of slots 10 and 11, 1 GUI px inside the 16x16 slot (clear of the 2 px RNG border). */
    private static int[][] boxes(Session c, BufferedImage img) {
        double[] g = c.onClient(mc -> new double[]{mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        int[][] xy = c.onClient(mc -> {
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
            int left = ((Number) Mod.field(s, "leftPos")).intValue();
            int top = ((Number) Mod.field(s, "topPos")).intValue();
            int[][] out = new int[2][];
            for (int i = 0; i < 2; i++) {
                Slot sl = s.getMenu().slots.get(10 + i);
                out[i] = new int[]{left + sl.x, top + sl.y};
            }
            return out;
        });
        double rx = img.getWidth() / g[0];
        double ry = img.getHeight() / g[1];
        int[][] b = new int[2][];
        for (int i = 0; i < 2; i++) {
            b[i] = new int[]{(int) ((xy[i][0] + 2) * rx), (int) ((xy[i][1] + 2) * ry),
                    (int) ((xy[i][0] + 14) * rx), (int) ((xy[i][1] + 14) * ry)};
        }
        return b;
    }

    private static boolean same(int a, int b) {
        for (int sh = 0; sh <= 16; sh += 8) {
            if (Math.abs(((a >> sh) & 255) - ((b >> sh) & 255)) > 8) {
                return false;
            }
        }
        return true;
    }

    /** {stable pixels, of them how many differ between a and b} inside box {@code bx}. */
    private static int[] diff(int[] bx, BufferedImage a, BufferedImage b, BufferedImage... stableWith) {
        int stable = 0;
        int changed = 0;
        for (int y = bx[1]; y < bx[3]; y++) {
            for (int x = bx[0]; x < bx[2]; x++) {
                int p = a.getRGB(x, y);
                boolean ok = true;
                for (BufferedImage s : stableWith) {
                    ok &= same(p, s.getRGB(x, y));
                }
                if (!ok) {
                    continue;
                }
                stable++;
                if (!same(p, b.getRGB(x, y))) {
                    changed++;
                }
            }
        }
        return new int[]{stable, changed};
    }

    private static BufferedImage shot(Session c, String label) {
        c.ctx().waitTicks(4);
        return BazaarReskinCases.shot(c, label);
    }

    private static void order(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(RNG, "Enabled", true).set(RNG, "HighlightBest", false).set(RARITY, "Enabled", false);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");
            prices(c, true);
            c.ctx().runOnClient(mc -> Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", 750L));
            MenuKit.show(c, menu());
            MenuKit.awaitScreen(c, TITLE, 100);
            c.ctx().waitTicks(30);

            BufferedImage none = shot(c, "none");
            c.ctx().runOnClient(mc -> Mod.set(RARITY, "setEnabled", true));
            BufferedImage rarity = shot(c, "rarity-only");
            c.ctx().runOnClient(mc -> Mod.set(RNG, "setHighlightBest", true));
            BufferedImage both = shot(c, "both");
            c.ctx().runOnClient(mc -> Mod.set(RARITY, "setEnabled", false));
            BufferedImage best1 = shot(c, "best-only-1");
            BufferedImage best2 = shot(c, "best-only-2");
            BufferedImage best3 = shot(c, "best-only-3");
            int[][] bx = boxes(c, none);

            int[] rarity10 = diff(bx[0], none, rarity);
            c.check(rarity10[1] * 10 >= rarity10[0], "Item Rarity alone must color slot 10 (" + rarity10[1] + " of "
                    + rarity10[0] + " pixels changed), or the order test proves nothing");
            int[] best10 = diff(bx[0], none, best1);
            c.check(best10[1] * 10 >= best10[0], "Highlight Best alone must color slot 10 (" + best10[1] + " of "
                    + best10[0] + " changed)");
            int[] mesh = diff(bx[0], best1, both, best2, best3);
            c.check(mesh[0] * 4 >= rarity10[0] && mesh[1] * 8 <= mesh[0], "slot 10 with rarity on must look as with rarity off"
                    + " (one highlight, no blend): " + mesh[1] + " of " + mesh[0] + " steady pixels differ");
            int[] keep11 = diff(bx[1], best1, both, best2, best3);
            c.check(keep11[1] * 10 >= keep11[0], "slot 11 (rarity only) must keep its rarity square: " + keep11[1] + " of "
                    + keep11[0] + " changed");
            Object top10 = c.onClient(mc -> String.valueOf(Mod.staticCall("util.SlotHighlights", "topForTest", 10)));
            c.note("slot 10 changes: rarity alone " + rarity10[1] + "/" + rarity10[0] + ", best alone " + best10[1] + "/"
                    + best10[0] + ", both vs best " + mesh[1] + "/" + mesh[0] + "; slot 11 " + keep11[1] + "/" + keep11[0]
                    + "; top layer on 10 last frame " + top10);
        } finally {
            c.ctx().runOnClient(mc -> Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", -1L));
            prices(c, false);
            MenuKit.reset(c);
        }
    }

    /** Pixel boxes {left border column, inside} of slot 10, in screenshot pixels. */
    private static int[][] edgeAndInside(Session c, BufferedImage img) {
        double[] g = c.onClient(mc -> new double[]{mc.getWindow().getGuiScaledWidth(), mc.getWindow().getGuiScaledHeight()});
        int[] xy = c.onClient(mc -> {
            AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
            Slot sl = s.getMenu().slots.get(10);
            return new int[]{((Number) Mod.field(s, "leftPos")).intValue() + sl.x, ((Number) Mod.field(s, "topPos")).intValue() + sl.y};
        });
        double rx = img.getWidth() / g[0];
        double ry = img.getHeight() / g[1];
        return new int[][]{
                {(int) ((xy[0] - 1) * rx), (int) ((xy[1] + 3) * ry), (int) (xy[0] * rx), (int) ((xy[1] + 13) * ry)},
                {(int) ((xy[0] + 3) * rx), (int) ((xy[1] + 3) * ry), (int) ((xy[0] + 13) * rx), (int) ((xy[1] + 13) * ry)}};
    }

    /**
     * 1215-menu-slotstyle-draw (slothl-1215): a menu slot highlight (the RNG Meter best item) draws its fill when its
     * Highlight Style fills and its border when it outlines; the default keeps both, and the choice survives save + load.
     */
    private static void styleDraw(Session c) throws Exception {
        MenuKit.reset(c);
        String styles = "util.SlotStyles";
        Object layer = Mod.enumValue("util.SlotHighlights$Layer", "RNG_BEST");
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(RNG, "Enabled", true).set(RNG, "HighlightBest", false).set(RARITY, "Enabled", false);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");
            prices(c, true);
            c.ctx().runOnClient(mc -> Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", 750L));
            MenuKit.show(c, menu());
            MenuKit.awaitScreen(c, TITLE, 100);
            c.ctx().waitTicks(30);
            BufferedImage none = shot(c, "none");
            int[][] bx = edgeAndInside(c, none);
            c.ctx().runOnClient(mc -> Mod.set(RNG, "setHighlightBest", true));
            String[] names = {"OUTLINE", "FILL", "FILL_OUTLINE"};
            boolean[][] want = {{true, false}, {false, true}, {true, true}};
            StringBuilder note = new StringBuilder();
            for (int i = 0; i < 3; i++) {
                Object st = Mod.enumValue("util.BoxStyle", names[i]);
                c.ctx().runOnClient(mc -> Mod.staticCall(styles, "set", layer, st));
                BufferedImage img = shot(c, "style-" + names[i]);
                int[] edge = diff(bx[0], none, img);
                int[] inside = diff(bx[1], none, img);
                boolean edgeOn = edge[1] * 4 >= edge[0];
                boolean insideOn = inside[1] >= 4; // the book covers most of the slot, so a fill shows only in its gaps
                c.check(edgeOn == want[i][0] && insideOn == want[i][1], names[i] + ": border drawn=" + edgeOn + " (" + edge[1]
                        + "/" + edge[0] + "), fill drawn=" + insideOn + " (" + inside[1] + "/" + inside[0] + "); wanted border="
                        + want[i][0] + " fill=" + want[i][1]);
                note.append(names[i]).append(" ").append(edge[1]).append("/").append(edge[0]).append(" ").append(inside[1])
                        .append("/").append(inside[0]).append("; ");
            }
            Mod.staticCall(styles, "set", layer, Mod.enumValue("util.BoxStyle", "FILL"));
            Mod.staticCall(styles, "save");
            Mod.staticCall(styles, "load");
            String back = String.valueOf(Mod.staticCall(styles, "of", layer));
            c.check("FILL".equals(back), "the chosen Highlight Style must survive save + load, got " + back);
            c.note("edge/inside changed pixels per style: " + note);
        } finally {
            c.ctx().runOnClient(mc -> Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", -1L));
            Mod.staticCall("util.SlotStyles", "set", Mod.enumValue("util.SlotHighlights$Layer", "RNG_BEST"),
                    Mod.enumValue("util.BoxStyle", "FILL_OUTLINE"));
            Mod.staticCall("util.SlotStyles", "save");
            prices(c, false);
            MenuKit.reset(c);
        }
    }

    /** The channel (16 red, 8 green, 0 blue) that leads the other two by 40+ in most pixels of {@code bx}, or -1. */
    private static int lead(int[] bx, BufferedImage img) {
        int[] n = new int[3];
        int all = 0;
        for (int y = bx[1]; y < bx[3]; y++) {
            for (int x = bx[0]; x < bx[2]; x++) {
                int p = img.getRGB(x, y);
                int[] v = {(p >> 16) & 255, (p >> 8) & 255, p & 255};
                all++;
                for (int i = 0; i < 3; i++) {
                    if (v[i] >= v[(i + 1) % 3] + 40 && v[i] >= v[(i + 2) % 3] + 40) {
                        n[i]++;
                    }
                }
            }
        }
        for (int i = 0; i < 3; i++) {
            if (n[i] * 4 >= all * 3) {
                return 16 - 8 * i;
            }
        }
        return -1;
    }

    /**
     * 1215-menu-rng-highlight-color (rngcolor-1215): the RNG Meter card has one Highlight Color row; the best slot's border
     * and fill and the ranking's best row are drawn in the picked color, the default stays the theme's amber, and the pick
     * survives save + load.
     */
    private static void color(Session c) throws Exception {
        MenuKit.reset(c);
        String styles = "util.SlotStyles";
        Object layer = Mod.enumValue("util.SlotHighlights$Layer", "RNG_BEST");
        int def = ((Number) Mod.field(RNG, "DEFAULT_HIGHLIGHT_COLOR")).intValue();
        Object orig = c.onClient(mc -> Mod.staticCall(RNG, "getInstance"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(RNG, "Enabled", true).set(RNG, "HighlightBest", true).set(RARITY, "Enabled", false);
            c.hx().sidebar("§e§lSKYBLOCK", "§710/31/26 §8m12AB", "", " §7⏣ §bHub", "", "§ewww.hypixel.net");
            long rows = c.onClient(mc -> {
                try {
                    Object t = Mod.cls("gui.tab.RngMeterTab").getDeclaredConstructor().newInstance();
                    return ((java.util.List<?>) Mod.call(t, "searchScanWidgets")).stream().filter(w ->
                            ((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString().startsWith("Highlight Color:")).count();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            c.check(rows == 1, "the RNG Meter card must have one Highlight Color row, found " + rows);
            prices(c, true);
            c.ctx().runOnClient(mc -> {
                Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", 750L);
                Mod.set(RNG, "setHighlightColor", def);
            });
            MenuKit.show(c, menu());
            MenuKit.awaitScreen(c, TITLE, 100);
            c.ctx().waitTicks(30);
            StringBuilder note = new StringBuilder();
            BufferedImage amber = shot(c, "color-default");
            int[][] bx = edgeAndInside(c, amber);
            int a = lead(bx[0], amber);
            c.check(a == 16, "default: the border must stay amber (red leads), lead channel shift " + a);
            int[] picks = {0xFF00FF00, 0xFF0000FF};
            int[] want = {8, 0};
            BufferedImage[] shots = new BufferedImage[2];
            for (String style : new String[]{"FILL_OUTLINE", "OUTLINE"}) {
                Object st = Mod.enumValue("util.BoxStyle", style);
                for (int i = 0; i < 2; i++) {
                    int pick = picks[i];
                    c.ctx().runOnClient(mc -> {
                        Mod.staticCall(styles, "set", layer, st);
                        Mod.set(RNG, "setHighlightColor", pick);
                    });
                    shots[i] = shot(c, "color-" + style + "-" + Integer.toHexString(pick));
                    int got = lead(bx[0], shots[i]);
                    c.check(got == want[i], style + " " + Integer.toHexString(pick) + ": border lead channel shift " + got
                            + ", wanted " + want[i]);
                    note.append(style).append(' ').append(Integer.toHexString(pick)).append(" lead ").append(got).append("; ");
                }
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(styles, "set", layer, Mod.enumValue("util.BoxStyle", "FILL")));
            BufferedImage fillBlue = shot(c, "color-FILL-ff0000ff");
            c.ctx().runOnClient(mc -> Mod.set(RNG, "setHighlightColor", picks[0]));
            BufferedImage fillGreen = shot(c, "color-FILL-ff00ff00");
            int[] inside = diff(bx[1], fillBlue, fillGreen);
            c.check(inside[1] >= 4, "Fill: the slot fill must follow the color (" + inside[1] + " of " + inside[0]
                    + " inside pixels differ between a blue and a green fill)");
            // The ranking's best row: pixels far from slot 10 that differ between the green and the blue shot.
            int far = 0;
            int pad = (bx[1][2] - bx[1][0]) * 2;
            for (int y = 0; y < shots[0].getHeight(); y++) {
                for (int x = 0; x < shots[0].getWidth(); x++) {
                    boolean near = x > bx[0][0] - pad && x < bx[1][2] + pad && y > bx[1][1] - pad && y < bx[1][3] + pad;
                    if (!near && !same(shots[0].getRGB(x, y), shots[1].getRGB(x, y))) {
                        far++;
                    }
                }
            }
            c.check(far >= 40, "the ranking's best row must follow the color: " + far + " pixels away from the slot differ"
                    + " between green and blue");
            int kept = c.onClient(mc -> {
                Mod.set(RNG, "setHighlightColor", 0xFF123456);
                Mod.call(Mod.staticCall(RNG, "getInstance"), "save");
                Mod.staticCall(RNG, "load");
                return ((Number) Mod.get(RNG, "getHighlightColor")).intValue();
            });
            c.check(kept == 0xFF123456, "the color must survive save + load, got " + Integer.toHexString(kept));
            c.note("lead channels: default " + a + "; " + note + "fill inside " + inside[1] + "/" + inside[0]
                    + "; ranking row pixels " + far);
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.setField("rngmeter.RngMeterOverlay", "pulseClockForTest", -1L);
                Mod.staticCall(styles, "set", layer, Mod.enumValue("util.BoxStyle", "FILL_OUTLINE"));
                Mod.staticCall(styles, "save");
                Mod.setField(RNG, "instance", orig); // the save + load check swapped the singleton
                Mod.set(RNG, "setHighlightColor", def);
                Mod.call(Mod.staticCall(RNG, "getInstance"), "save");
            });
            prices(c, false);
            MenuKit.reset(c);
        }
    }
}
