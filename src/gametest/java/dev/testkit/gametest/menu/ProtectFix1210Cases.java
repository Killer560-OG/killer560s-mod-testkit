package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * An Item Protect item on the sell list is never sold or thrown (protectfix-1210). Cheat jar only; each case also asserts
 * the unprotected listed stack beside it did go, so the feature acted.
 * <ul>
 *   <li>1210-menu-protect-autosell: in the sell menu only the Enchanted Diamond is sold, the protected Hyperion is never clicked.</li>
 *   <li>1210-menu-protect-quickdrop: Quick Drop throws the diamond only.</li>
 * </ul>
 */
final class ProtectFix1210Cases {

    private static final String SELL = "autosell.AutoSellConfig";
    private static final String IPC = "itemprotect.ItemProtectConfig";

    private ProtectFix1210Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1210-menu-protect-autosell", c -> body(c, false));
        MenuSuite.test(s, "1210-menu-protect-quickdrop", c -> body(c, true));
    }

    private static List<JsonObject> throwsOut(Session c, int from) {
        List<JsonObject> all = c.events("container.click");
        return all.subList(from, all.size()).stream().filter(e -> "THROW".equals(e.get("input").getAsString())).toList();
    }

    private static void body(Session c, boolean drop) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell and Quick Drop do not exist");
            return;
        }
        Object sellCfg = c.onClient(mc -> Mod.cfg(SELL));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            c.ctx().runOnClient(mc -> {
                Object ip = Mod.cfg(IPC);
                Mod.call(ip, "setEnabled", true);
                Mod.call(ip, "setProtectItemEnabled", true);
                Mod.call(ip, "addProtectedKey", "hx-hyp-1");
                Mod.call(sellCfg, "setScreenTitlePattern", "(?i).*sell.*");
                Mod.call(sellCfg, "addSellIdentity", "HYPERION");
                Mod.call(sellCfg, "addSellIdentity", drop ? "DIAMOND" : "ENCHANTED_DIAMOND");
            });
            c.hx().give(0, MenuKit.item("items.hyperion-protected-uuid"));
            if (drop) {
                c.hx().give(1, "minecraft:diamond");
            } else {
                c.hx().call("give", "slot", 1, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            }
            c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(0).is(Items.DIAMOND_SWORD)
                    && !mc.player.getInventory().getItem(1).isEmpty(), 80);
            int clicks = c.events("container.click").size();
            int sold = c.events("sell.sold").size();
            if (drop) {
                cfg.set(SELL, "QuickDropEnabled", true).set(SELL, "QuickDropDelayTenths", 0);
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
                c.waitUntil("a throw", mc -> !throwsOut(c, clicks).isEmpty(), 100);
            } else {
                cfg.set(SELL, "Enabled", true);
                MenuKit.show(c, MenuKit.menu("menus.sell"));
                MenuKit.awaitScreen(c, "Sell", 100);
                c.waitUntil("a sale", mc -> c.events("sell.sold").size() > sold, 200);
            }
            c.ctx().waitTicks(60);
            int sent = c.events("container.click").size() - clicks;
            c.note((drop ? "quick drop" : "auto sell") + ": " + sent + " click(s), sold "
                    + c.events("sell.sold").subList(sold, c.events("sell.sold").size()));
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.DIAMOND_SWORD)), "the protected Hyperion is gone");
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(1).isEmpty()), "the unprotected listed stack is still there");
            c.check(sent == 1, "want 1 click (the unprotected stack only), got " + sent);
        } finally {
            c.ctx().runOnClient(mc -> {
                for (String id : new String[] {"HYPERION", "DIAMOND", "ENCHANTED_DIAMOND"}) {
                    Mod.call(sellCfg, "removeSellIdentity", id);
                }
                Mod.call(Mod.cfg(IPC), "toggleProtectedKey", "hx-hyp-1");
            });
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }
}
