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
}
