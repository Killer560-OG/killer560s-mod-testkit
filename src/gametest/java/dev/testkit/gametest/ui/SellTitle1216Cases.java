package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;

/**
 * 1216-ui-autosell-title-words (selltitle-1216): Auto Sell's default title pattern matched "sell" inside any word, so the
 * "Tessellated Ender Pearl" recipe menu (11-26 and 12-05 in his logger sessions) counted as a sell menu. With the default
 * (and a saved copy of the old default, which loads as the new one) "Trades" and "Sell Item" still match; the recipe does not.
 */
final class SellTitle1216Cases {

    private static final String CFG = "autosell.AutoSellConfig";

    private SellTitle1216Cases() {
    }

    private static boolean sells(UiCase c, String title) {
        return c.onClient(mc -> {
            ContainerScreen s = new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), new SimpleContainer(54)),
                    mc.player.getInventory(), Component.literal(title));
            return (Boolean) Mod.staticCall("autosell.AutoSellFeature", "isSellScreen", s, Mod.cfg(CFG));
        });
    }

    static void words(UiCase c) throws Exception {
        java.nio.file.Path path = (java.nio.file.Path) c.onClient(mc -> Mod.staticCall("util.ModPaths", "config", "killer560smod-autosell.json"));
        String saved = java.nio.file.Files.exists(path) ? java.nio.file.Files.readString(path) : null;
        try {
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, "{\"enabled\":true,\"anyNpcMenu\":false,\"screenTitlePattern\":\"(?i).*(sell|trade).*\"}");
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
            String pattern = c.onClient(mc -> (String) Mod.call(Mod.cfg(CFG), "getScreenTitlePattern"));
            c.note("loaded pattern " + pattern);
            c.check(sells(c, "Trades"), "the Trades menu is no longer a sell menu - the feature never acted");
            c.check(sells(c, "Sell Item"), "\"Sell Item\" is no longer a sell menu");
            c.check(!sells(c, "Tessellated Ender Pearl"), "the Tessellated Ender Pearl recipe menu is read as a sell menu (pattern " + pattern + ")");
        } finally {
            if (saved == null) {
                java.nio.file.Files.deleteIfExists(path);
            } else {
                java.nio.file.Files.writeString(path, saved);
            }
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
        }
    }
}
