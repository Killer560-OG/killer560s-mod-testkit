package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Inventory-side menus: Sell (Auto Sell), Item Protect on a loss screen, the sorter, slot binds, storage overlay and
 * search, pets, loadout keys, the auction listing helper (never its clipboard button), the bazaar menu dump, and the
 * Chocolate Factory clicker.
 */
final class InventoryCases {

    private InventoryCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "240-menu-autosell-sell-menu", InventoryCases::autosell);
        // doc-auto-1101: any NPC sell menu (slot 49's sell lore, a title the pattern refuses) and a ghost sell resold
        MenuSuite.test(s, "240-menu-autosell-npc-menu", InventoryCases::autosellNpcMenu);
        MenuSuite.test(s, "1213-menu-autosell-builder-shop", InventoryCases::autosellBuilderShop);
        MenuSuite.test(s, "1125-menu-autosell-bazaar-never", InventoryCases::autosellBazaarNever);
        MenuSuite.test(s, "240-menu-autosell-ghost-resell", InventoryCases::autosellGhost);
        // audit-auto-autosell-buyback (12-16): a stack he buys back into the slot Auto Sell sold from is not sold again
        MenuSuite.test(s, "1216-menu-autosell-buyback", InventoryCases::autosellBuyback);
        MenuSuite.test(s, "240-menu-autosell-keep-max-smcp", InventoryCases::autosellKeepMaxSmcp);
        MenuSuite.test(s, "1105-autosell-potion", InventoryCases::autosellPotion);
        MenuSuite.test(s, "241-menu-itemprotect-bin-auction", InventoryCases::itemProtect);
        MenuSuite.test(s, "1123-menu-itemprotect-anvil-upgrade", InventoryCases::itemProtectAnvil);
        MenuSuite.test(s, "242-menu-invsort-swap", InventoryCases::invsort);
        MenuSuite.test(s, "243-menu-slotbinds-shift-click", InventoryCases::slotBinds);
        MenuSuite.test(s, "1108-slotbinds-shared-remove", InventoryCases::slotBindsSharedRemove);
        MenuSuite.test(s, "244-menu-storageoverlay-ender-chest", InventoryCases::storageOverlay);
        MenuSuite.test(s, "245-menu-storagesearch-index", InventoryCases::storageSearch);
        MenuSuite.test(s, "1212-menu-storage-swapped-item", InventoryCases::storageSwappedItem);
        MenuSuite.test(s, "246-menu-petwheel-scan-summon", InventoryCases::petWheel);
        MenuSuite.test(s, "247-menu-loadoutkeybinds", InventoryCases::loadout);
        MenuSuite.test(s, "248-menu-auction-listing-helper", InventoryCases::listingHelper);
        MenuSuite.test(s, "249-menu-bazaarflip-menu-dump", InventoryCases::bazaarDump);
        MenuSuite.test(s, "250-menu-chocolate-factory", InventoryCases::chocolate);
        PetWheelInstantCases.register(s);
        PetWheelExpiryCases.register(s);
        BazaarOrderCases.register(s);
        InvStorageMenuCases.register(s);
        ContainerCoverCases.register(s);
        InvSortDocCases.register(s);
        InvSort1103Cases.register(s);
        InvSortSacks1113Cases.register(s);
        InvSortGfs1116Cases.register(s);
        InvSortGfs1202Cases.register(s);
        InvSortDump1104Cases.register(s);
        InvLoadout1104Cases.register(s);
        InvSortLook1117Cases.register(s);
        SameTickMenu1105Cases.register(s); // 1105-same-autosell/autoterm/invsort-click (grimgapC-1105)
        SellDrop1204Cases.register(s); // 1204-invsort-selldrop-*, 1204-same-invsort-selldrop-click (invsort-selldrop-1204)
        ProtectFix1210Cases.register(s); // 1210-menu-protect-* (protectfix-1210)
        QuickDrop1130Cases.register(s); // 1130-menu-quickdrop-*, 1130-same-quickdrop-click (quickdrop-1130)
        ParentOff1223Cases.register(s); // 1223-menu-stun-ping-parent (tooltip-truth-1223)
        DropTap1222Cases.register(s); // 1222-menu-quickdrop-*, 1222-menu-invsort-drop-doubletap, 1222-same-*-doubletap-*, 1222-menu-autosell-*
        PickedMenu1222Cases.register(s); // 1222-menu-picked-autosell
        Flaghunt1110MenuCases.register(s); // 1110-c-*-moving-* (flaghunt-1110 group C)
        ItemUiMenuCases.register(s);
        // ---- 1361-1364 Loadout Keybinds per-key mode (loadout-modes, 2026-10-13) ----
        LoadoutModeCases.register(s);
        WardrobeKeyCases.register(s);
        MenuPageKeys1229Cases.register(s);
        RuneCount1230Cases.register(s);
    }

    static void clearInv(Session c) {
        for (int i = 0; i < 36; i++) {
            c.hx().call("give", "slot", i, "stack", "minecraft:air");
        }
    }

    static void autosell(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            // The default sell-screen pattern: an earlier scenario in the same client (InventoryAutomationTests)
            // points it at a plain chest and leaves it there, which made this refuse the Hypixel "Sell" menu.
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*sell.*"));
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.hx().call("give", "slot", 1, "stack", "minecraft:stone", "count", 3);
            // No start command since mod 2026-10-19: switched on with a sell list, Auto Sell starts by itself on any
            // open container whose title matches its pattern, so opening the Sell menu is the whole trigger.
            MenuKit.show(c, MenuKit.menu("menus.sell"));
            MenuKit.awaitScreen(c, "Sell", 100);
            if (!MenuKit.cheat()) {
                c.ctx().waitTicks(40);
                boolean ran = c.onClient(mc -> (Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"));
                c.check(!ran, "legit jar: Auto Sell started a session");
                c.check(c.events("container.click").isEmpty(), "legit jar clicked in the Sell menu");
                c.skipLegit("legit jar: the Sell menu opened, no session, 0 clicks");
                return;
            }
            JsonObject sold = MenuKit.awaitEvent(c, "sell.sold", 200);
            c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 300);
            List<String> ids = new ArrayList<>();
            c.events("sell.sold").forEach(e -> ids.add(e.get("skyblockId").getAsString() + "x" + e.get("count").getAsInt()));
            c.check(ids.size() == 1 && ids.get(0).equals("ENCHANTED_DIAMONDx16"), "sold " + ids + ", expected only the Enchanted Diamond stack");
            boolean stoneKept = c.onClient(mc -> mc.player.getInventory().getItem(1).is(Items.STONE));
            c.check(stoneKept, "the stone (not on the sell list) is gone");
            c.check(sold.get("count").getAsInt() == 16, "sold count " + sold);
            c.note("Auto Sell in 'Sell': sold " + ids + " by " + c.events("container.click").get(0).get("input").getAsString()
                    + "; stone kept; " + MenuKit.cadence(c));
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /**
     * autosellpot-1105: Hypixel's dungeon Healing VIII Splash Potion (id POTION, name carrying a count tail) in a "Trades" menu
     * is sold through the default list entry, and a different potion with the same id is not.
     */
    static void autosellPotion(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        String tail = "minecraft:splash_potion[custom_data={id:\"POTION\"},custom_name={text:\"%s\"}]";
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "HEALING_VIII_SPLASH_POTION"));
            c.hx().call("give", "slot", 0, "stack", String.format(tail, "Healing VIII Splash Potion x1"));
            c.hx().call("give", "slot", 1, "stack", String.format(tail, "Strength VII Splash Potion x1"));
            c.hx().call("give", "slot", 2, "stack", "minecraft:splash_potion[custom_data={id:\"HEALING_VIII_SPLASH_POTION_X1\"}]");
            JsonObject shop = MenuKit.menu("menus.sell");
            shop.addProperty("title", "Trades");
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Trades", 100);
            MenuKit.awaitEvent(c, "sell.sold", 200);
            c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 300);
            List<String> ids = new ArrayList<>();
            c.events("sell.sold").forEach(e -> ids.add(e.get("skyblockId").getAsString()));
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(0).isEmpty()), "named Healing VIII potion not sold; sold " + ids);
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(2).isEmpty()), "id-tailed Healing VIII potion not sold; sold " + ids);
            c.check(c.onClient(mc -> !mc.player.getInventory().getItem(1).isEmpty()), "the Strength potion was sold; sold " + ids);
            c.note("Trades: sold " + ids + ", Strength VII potion kept");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "HEALING_VIII_SPLASH_POTION"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    private static String chest(String id, int roll, String uuid) {
        return "minecraft:diamond_chestplate[custom_data={id:\"" + id + "\",baseStatBoostPercentage:" + roll
                + ",uuid:\"" + uuid + "\"}]";
    }

    /**
     * Keep 50% Skeleton Master Chestplates (autosell-smcp50-1122): Skeleton Master at 50, Skeleton Master at 49 and a Super
     * Heavy chestplate at 50, both ids on the sell list. Switch ON: the 49 and the Super Heavy sell, the 50 is never clicked
     * (two clicks, the 50 still in its slot). Switch OFF: all three sell.
     */
    static void autosellKeepMaxSmcp(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "addSellIdentity", "SKELETON_MASTER_CHESTPLATE");
                Mod.call(cfgObj, "addSellIdentity", "SUPER_HEAVY_CHESTPLATE");
                Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*sell.*");
            });
            for (boolean keep : new boolean[] {true, false}) {
                MenuKit.reset(c);
                clearInv(c);
                int soldBefore = c.events("sell.sold").size();
                int clicksBefore = c.events("container.click").size();
                c.ctx().runOnClient(mc -> {
                    try { // an origin jar has no switch: the case then fails on the sale, not on the missing method
                        Mod.call(cfgObj, "setKeepMaxSkeletonMaster", keep);
                    } catch (RuntimeException e) {
                        System.out.println("[menu] no keep switch: " + e);
                    }
                });
                c.hx().call("give", "slot", 0, "stack", chest("SKELETON_MASTER_CHESTPLATE", 50, "smcp-50"), "count", 1);
                c.hx().call("give", "slot", 1, "stack", chest("SKELETON_MASTER_CHESTPLATE", 49, "smcp-49"), "count", 1);
                c.hx().call("give", "slot", 2, "stack", chest("SUPER_HEAVY_CHESTPLATE", 50, "sh-50"), "count", 1);
                MenuKit.show(c, MenuKit.menu("menus.sell"));
                MenuKit.awaitScreen(c, "Sell", 100);
                c.waitUntil("a sale", mc -> c.events("sell.sold").size() > soldBefore, 200);
                c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 300);
                c.ctx().waitTicks(10);
                List<String> ids = new ArrayList<>();
                c.events("sell.sold").subList(soldBefore, c.events("sell.sold").size()).forEach(e -> ids.add(e.get("skyblockId").getAsString()));
                int clicks = c.events("container.click").size() - clicksBefore;
                boolean[] left = c.onClient(mc -> new boolean[] {!mc.player.getInventory().getItem(0).isEmpty(),
                        !mc.player.getInventory().getItem(1).isEmpty(), !mc.player.getInventory().getItem(2).isEmpty()});
                if (keep) {
                    c.check(ids.size() == 2 && ids.contains("SUPER_HEAVY_CHESTPLATE")
                            && ids.contains("SKELETON_MASTER_CHESTPLATE"), "keep ON: sold " + ids + ", expected the 49 and the Super Heavy");
                    c.check(clicks == 2, "keep ON: " + clicks + " clicks, expected 2 (the 50 never clicked)");
                    c.check(left[0] && !left[1] && !left[2], "keep ON: slots 50/49/SH still held " + java.util.Arrays.toString(left));
                } else {
                    c.check(ids.size() == 3, "keep OFF: sold " + ids + ", expected all three");
                    c.check(clicks == 3, "keep OFF: " + clicks + " clicks, expected 3");
                    c.check(!left[0] && !left[1] && !left[2], "keep OFF: still held " + java.util.Arrays.toString(left));
                }
                c.note("keep " + (keep ? "ON" : "OFF") + ": sold " + ids + ", " + clicks + " clicks");
            }
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "removeSellIdentity", "SKELETON_MASTER_CHESTPLATE");
                Mod.call(cfgObj, "removeSellIdentity", "SUPER_HEAVY_CHESTPLATE");
                Mod.call(cfgObj, "setKeepMaxSkeletonMaster", true);
            });
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /**
     * Any NPC Sell Menu (doc-auto-1101): the Sell fixture retitled "Farm Merchant", which the pattern "(?i).*sell.*"
     * refuses. Off: nothing sold in 40 ticks (control). On: the listed stack is sold, the stone kept.
     */
    static void autosellBazaarNever(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true).set("autosell.AutoSellConfig", "AnyNpcMenu", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*(sell|trade).*"));
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            for (String title : new String[] {"At what price are you selling?", "Confirm Sell Offer", "Bazaar ➜ Oddities",
                    "Enchanted Diamond ➜ Sell Offer"}) {
                JsonObject shop = MenuKit.menu("menus.sell");
                shop.addProperty("title", title);
                MenuKit.show(c, shop);
                MenuKit.awaitScreen(c, title, 100);
                c.ctx().waitTicks(40);
                c.check(c.events("container.click").isEmpty(), "Auto Sell clicked in the Bazaar screen \"" + title + "\"");
                c.check(c.events("sell.sold").isEmpty(), "Auto Sell sold in the Bazaar screen \"" + title + "\"");
                MenuKit.reset(c);
            }
            // the real thing still sells afterwards (the false visits left nothing behind)
            JsonObject trades = MenuKit.menu("menus.sell");
            trades.addProperty("title", "Trades");
            MenuKit.show(c, trades);
            MenuKit.awaitScreen(c, "Trades", 100);
            MenuKit.awaitEvent(c, "sell.sold", 200);
            c.check(c.events("sell.sold").size() == 1, "Trades did not sell after the Bazaar screens: " + c.events("sell.sold"));
            c.note("Bazaar screens: 0 clicks, 0 sold; Trades still sold the diamonds");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /**
     * autosell-npc-shop: the "Builder" shop is 4 rows with its Sell Item hopper in slot 31, not 49. A hopper that only
     * sorts (auction/storage menus) is not a shop; the Sell Item hopper and its buyback state both are.
     */
    static void autosellBuilderShop(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true).set("autosell.AutoSellConfig", "AnyNpcMenu", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*(sell|trade).*"));
            for (int rows : new int[] {4, 6}) {
                c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
                MenuKit.show(c, hopperMenu("Auctions Browser", rows, "Sort", "\u00a77Highest Bid", "\u00a7eClick to switch!"));
                MenuKit.awaitScreen(c, "Auctions Browser", 100);
                c.ctx().waitTicks(40);
                c.check(c.events("container.click").isEmpty(), rows + "-row menu with a sort hopper: Auto Sell clicked in it");
                MenuKit.reset(c);
            }
            List<String> sold = new ArrayList<>();
            for (String[] state : new String[][] {
                    {"Sell Item", "\u00a77Click items in your inventory to sell", "\u00a77them to this Shop!"},
                    {"Stone Button", "\u00a77Cost", "\u00a7eClick to buyback!"}}) {
                c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
                c.hx().call("give", "slot", 1, "stack", "minecraft:stone", "count", 3);
                MenuKit.show(c, hopperMenu("Builder", 4, state[0], state[1], state[2]));
                MenuKit.awaitScreen(c, "Builder", 100);
                JsonObject e = MenuKit.awaitEvent(c, "sell.sold", 200);
                c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 300);
                c.check(c.events("sell.sold").size() == 1 && e.get("skyblockId").getAsString().equals("ENCHANTED_DIAMOND"),
                        "Builder (" + state[0] + "): sold " + c.events("sell.sold"));
                c.check(c.onClient(mc -> mc.player.getInventory().getItem(1).is(Items.STONE)), "the stone is gone");
                sold.add(state[0]);
                MenuKit.reset(c);
            }
            c.note("sort hopper menus: 0 clicks; 4-row Builder shop sold the diamonds with " + sold);
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /** The Sell fixture at another size, its bottom-center item a hopper with this name and lore. */
    private static JsonObject hopperMenu(String title, int rows, String name, String lore1, String lore2) {
        JsonObject menu = MenuKit.menu("menus.sell").deepCopy();
        menu.addProperty("title", title);
        menu.addProperty("rows", rows);
        JsonObject hopper = menu.getAsJsonObject("slots").remove("49").getAsJsonObject();
        hopper.addProperty("name", "\u00a7a" + name);
        com.google.gson.JsonArray lore = new com.google.gson.JsonArray();
        lore.add(lore1);
        lore.add(lore2);
        hopper.add("lore", lore);
        menu.getAsJsonObject("slots").add(Integer.toString(rows * 9 - 5), hopper);
        return menu;
    }

    static void autosellNpcMenu(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true).set("autosell.AutoSellConfig", "AnyNpcMenu", false);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*sell.*"));
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.hx().call("give", "slot", 1, "stack", "minecraft:stone", "count", 3);
            JsonObject shop = MenuKit.menu("menus.sell");
            shop.addProperty("title", "Farm Merchant");
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Farm Merchant", 100);
            c.ctx().waitTicks(40);
            int offSold = c.events("sell.sold").size();
            c.check(offSold == 0, "Any NPC Sell Menu off: sold " + offSold + " in a menu the title pattern refuses");
            c.check(c.events("container.click").isEmpty(), "Any NPC Sell Menu off: clicked in Farm Merchant");
            MenuKit.reset(c);
            c.ctx().runOnClient(mc -> Mod.set("autosell.AutoSellConfig", "setAnyNpcMenu", true));
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Farm Merchant", 100);
            JsonObject sold = MenuKit.awaitEvent(c, "sell.sold", 200);
            c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 300);
            List<String> ids = new ArrayList<>();
            c.events("sell.sold").forEach(e -> ids.add(e.get("skyblockId").getAsString() + "x" + e.get("count").getAsInt()));
            c.check(ids.size() == 1 && ids.get(0).equals("ENCHANTED_DIAMONDx16"), "sold " + ids);
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(1).is(Items.STONE)), "the stone is gone");
            c.note("Farm Merchant (title refused by the pattern): off sold 0, on sold " + ids + " (" + sold + ")");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /**
     * Ghost sell (doc-auto-1101, killer560: "it goes into the menu quickly then back into the inventory, but it never
     * resells it"): the shop's first sale is a ghost (nothing sold, menu re-sent, the stack back in its slot). Auto Sell
     * must click that stack again and sell it.
     */
    static void autosellGhost(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*sell.*"));
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            int ghostsBefore = c.onClient(mc -> (Integer) Mod.staticCall("autosell.AutoSellFeature", "ghostRetries"));
            JsonObject shop = MenuKit.menu("menus.sell");
            shop.addProperty("fill", false); // room in the shop, so the client predicts the stack moving in
            shop.addProperty("ghostSells", 1);
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Sell", 100);
            MenuKit.awaitEvent(c, "sell.ghost", 200);
            JsonObject sold = MenuKit.awaitEvent(c, "sell.sold", 300);
            int clicks = c.events("container.click").size();
            int retries = c.onClient(mc -> (Integer) Mod.staticCall("autosell.AutoSellFeature", "ghostRetries")) - ghostsBefore;
            boolean gone = c.onClient(mc -> mc.player.getInventory().getItem(0).isEmpty());
            c.note("ghost sell: sell.ghost " + c.events("sell.ghost").size() + ", sold " + sold + ", clicks " + clicks
                    + ", ghost retries " + retries + ", slot empty " + gone);
            c.check(sold.get("count").getAsInt() == 16, "the ghost-sold stack was not sold again: " + sold);
            c.check(clicks == 2, "want 2 clicks (the ghost and the resell), got " + clicks);
            c.check(gone, "the Enchanted Diamond stack is still in slot 0");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /**
     * 1216 (audit-auto-autosell-buyback): Auto Sell sells the Enchanted Diamond stack in slot 1; two seconds later he buys
     * it back and the shop puts it in the same slot (the first empty one). It must stay there: one sale, one click. Origin
     * read it as a ghost sell and sold it again.
     */
    static void autosellBuyback(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg("autosell.AutoSellConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("autosell.AutoSellConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", "ENCHANTED_DIAMOND"));
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setScreenTitlePattern", "(?i).*sell.*"));
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            JsonObject shop = MenuKit.menu("menus.sell");
            shop.addProperty("fill", false);
            MenuKit.show(c, shop);
            MenuKit.awaitScreen(c, "Sell", 100);
            MenuKit.awaitEvent(c, "sell.sold", 300);
            c.waitUntil("Auto Sell to finish", mc -> !(Boolean) Mod.staticCall("autosell.AutoSellFeature", "isRunning"), 200);
            c.waitUntil("slot 1 empty after the sale", mc -> mc.player.getInventory().getItem(0).isEmpty(), 100);
            c.ctx().waitTicks(40);
            int clicksBefore = c.events("container.click").size();
            // His buyback: the shop hands the stack back into the first empty slot, the one it was sold from.
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.waitUntil("the bought-back stack in slot 1", mc -> mc.player.getInventory().getItem(0).getCount() == 16, 100);
            c.ctx().waitTicks(60);
            int clicks = c.events("container.click").size() - clicksBefore;
            int sold = c.events("sell.sold").size();
            boolean back = c.onClient(mc -> mc.player.getInventory().getItem(0).getCount() == 16);
            String screen = c.onClient(mc -> McCompat.screen(mc) == null ? "none" : McCompat.screen(mc).getTitle().getString());
            c.note("bought back: clicks after it " + clicks + ", sales " + sold + ", stack still in slot 1 " + back + ", screen " + screen);
            c.check(screen.contains("Sell"), "premise: the Sell menu closed before the buyback (" + screen + ")");
            c.check(clicks == 0, "Auto Sell clicked the bought-back stack: " + clicks + " click(s)");
            c.check(sold == 1, "want one sale, got " + sold);
            c.check(back, "the bought-back stack left slot 1");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", "ENCHANTED_DIAMOND"));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    static void itemProtect(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        Object cfgObj = c.onClient(mc -> Mod.cfg("itemprotect.ItemProtectConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("itemprotect.ItemProtectConfig", "Enabled", true).set("itemprotect.ItemProtectConfig", "ProtectItemEnabled", true);
            boolean had = c.onClient(mc -> (Boolean) Mod.call(cfgObj, "hasProtectedKey", "hx-hyp-1"));
            if (!had) {
                c.ctx().runOnClient(mc -> Mod.call(cfgObj, "toggleProtectedKey", "hx-hyp-1"));
            }
            c.hx().give(0, MenuKit.item("items.hyperion-protected-uuid"));
            c.hx().give(1, "minecraft:diamond");
            MenuKit.show(c, MenuKit.obj("{\"title\":\"Create BIN Auction\",\"rows\":6,\"fill\":true}"));
            MenuKit.awaitScreen(c, "Create BIN Auction", 100);
            c.ctx().waitTicks(5);
            // a real screen click goes through AbstractContainerScreen.slotClicked, where Item Protect sits
            int hotbar0 = 54 + 27;
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), hotbar0, ContainerInput.QUICK_MOVE));
            c.ctx().waitTicks(20);
            int blocked = c.events("container.click").size();
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), hotbar0 + 1, ContainerInput.QUICK_MOVE));
            c.waitUntil("the unprotected diamond's click to reach the server", mc -> !c.events("container.click").isEmpty(), 60);
            int slot = c.events("container.click").get(0).get("slot").getAsInt();
            c.check(blocked == 0, "the protected Hyperion's shift-click reached the server");
            c.check(slot == hotbar0 + 1, "the control click arrived on slot " + slot);
            c.note("Create BIN Auction: protected Hyperion (uuid hx-hyp-1) shift-click blocked client-side (0 packets); "
                    + "an unprotected diamond's went through (slot " + slot + ")");
            if (!had) {
                c.ctx().runOnClient(mc -> Mod.call(cfgObj, "toggleProtectedKey", "hx-hyp-1"));
            }
        } finally {
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /** 1123: a protected item may go in the anvil's Item to Upgrade slot (29) but never the Item to Sacrifice slot (33). */
    static void itemProtectAnvil(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        Object cfgObj = c.onClient(mc -> Mod.cfg("itemprotect.ItemProtectConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("itemprotect.ItemProtectConfig", "Enabled", true).set("itemprotect.ItemProtectConfig", "ProtectItemEnabled", true);
            boolean had = c.onClient(mc -> (Boolean) Mod.call(cfgObj, "hasProtectedKey", "hx-hyp-1"));
            if (!had) {
                c.ctx().runOnClient(mc -> Mod.call(cfgObj, "toggleProtectedKey", "hx-hyp-1"));
            }
            c.hx().give(0, MenuKit.item("items.hyperion-protected-uuid"));
            c.hx().give(1, MenuKit.item("items.hyperion-protected-uuid"));
            c.hx().give(2, "minecraft:diamond");
            c.hx().call("menu.anvil", MenuKit.obj("{}"));
            MenuKit.awaitScreen(c, "Anvil", 100);
            c.ctx().waitTicks(5);
            int hotbar0 = 54 + 27;
            int base = c.events("container.click").size();
            // 1: shift-click into the empty anvil: it lands in the upgrade slot, so no block and a click on the wire
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), hotbar0, ContainerInput.QUICK_MOVE));
            c.waitUntil("the protected item's shift-click to reach the server", mc -> c.events("container.click").size() > base, 60);
            c.ctx().waitTicks(10);
            boolean upgradeFilled = c.onClient(mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s
                    && s.getMenu().slots.get(29).hasItem());
            c.check(upgradeFilled, "the protected item did not land in the Item to Upgrade slot (29)");
            // 2: upgrade slot taken, so a second shift-click would land in the sacrifice slot: blocked, nothing sent
            int afterFirst = c.events("container.click").size();
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), hotbar0 + 1, ContainerInput.QUICK_MOVE));
            c.ctx().waitTicks(20);
            c.check(c.events("container.click").size() == afterFirst, "a protected shift-click toward the sacrifice slot reached the server");
            // 3: a number-key swap of the protected hotbar item (slot 1) into the sacrifice slot 33: nothing may go out
            int afterPick = c.events("container.click").size();
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), 33, ContainerInput.SWAP, 1));
            c.ctx().waitTicks(20);
            List<String> late = new ArrayList<>();
            c.events("container.click").stream().skip(afterPick).forEach(e -> late.add(e.get("slot") + ":" + e.get("input")));
            c.check(late.stream().noneMatch(x -> x.startsWith("33:")), "a protected item was placed in the sacrifice slot (33): " + late);
            // 4: an unprotected item still goes through the same way
            int afterPut = c.events("container.click").size();
            c.ctx().runOnClient(mc -> screenClick(McCompat.screen(mc), hotbar0 + 2, ContainerInput.QUICK_MOVE));
            c.waitUntil("the unprotected diamond's click to reach the server", mc -> c.events("container.click").size() > afterPut, 60);
            c.note("anvil: protected shift-click to upgrade slot went out and landed in 29; second protected shift-click and "
                    + "a protected click on 33 sent 0 packets; unprotected diamond sent a click");
            if (!had) {
                c.ctx().runOnClient(mc -> Mod.call(cfgObj, "toggleProtectedKey", "hx-hyp-1"));
            }
        } finally {
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    static void screenClick(Object screen, int slotIndex, ContainerInput input, int button) {
        AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) screen;
        Mod.call(s, "killer560smod$slotClicked", s.getMenu().slots.get(slotIndex), slotIndex, button, input);
    }

    static void screenClick(Object screen, int slotIndex, ContainerInput input) {
        AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) screen;
        Slot slot = s.getMenu().slots.get(slotIndex);
        Mod.call(s, "killer560smod$slotClicked", slot, slotIndex, 0, input);
    }

    static void invsort(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        try {
            if (!MenuKit.cheat()) {
                c.skipLegit("legit jar: the sorter is reachable only from /invsort load, which needs the cheat build");
                return;
            }
            c.hx().give(0, "minecraft:diamond");
            c.hx().give(1, "minecraft:emerald");
            c.waitUntil("diamond and emerald in slots 0/1", mc -> mc.player.getInventory().getItem(1).is(Items.EMERALD), 60);
            Object layout = c.onClient(mc -> {
                try {
                    return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class)
                            .newInstance("hx-swap", Map.of(0, "EMERALD", 1, "DIAMOND"));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            boolean started = c.onClient(mc -> (Boolean) Mod.staticCall("invsort.InventorySorterExecutor", "start", layout));
            c.check(started, "InventorySorterExecutor.start returned false");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall("invsort.InventorySorterExecutor", "isRunning"), 400);
            c.ctx().waitTicks(10);
            boolean swapped = c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD)
                    && mc.player.getInventory().getItem(1).is(Items.DIAMOND));
            List<String> clicks = new ArrayList<>();
            c.events("container.click").forEach(e -> clicks.add(e.get("containerId").getAsInt() + ":" + e.get("slot").getAsInt()
                    + ":" + e.get("input").getAsString()));
            c.check(swapped, "slots 0/1 not swapped; clicks " + clicks);
            c.check(!clicks.isEmpty() && clicks.stream().allMatch(x -> x.startsWith("0:")), "clicks " + clicks);
            c.note("sorter swapped diamond/emerald with " + clicks + "; " + MenuKit.cadence(c));
        } finally {
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    static void slotBinds(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        Object cfgObj = c.onClient(mc -> Mod.cfg("slotbinds.SlotBindsConfig"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("slotbinds.SlotBindsConfig", "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addBind", 9, 36));
            c.hx().give(9, "minecraft:diamond");
            c.waitUntil("a diamond in inventory slot 9", mc -> mc.player.getInventory().getItem(9).is(Items.DIAMOND), 60);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.waitUntil("the inventory screen", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
            double[] at = c.onClient(mc -> {
                AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
                Slot slot = s.getMenu().slots.get(9);
                int left = (Integer) Mod.field(s, "leftPos");
                int top = (Integer) Mod.field(s, "topPos");
                double scale = mc.getWindow().getGuiScale();
                return new double[]{(left + slot.x + 8) * scale, (top + slot.y + 8) * scale};
            });
            c.ctx().getInput().setCursorPos(at[0], at[1]);
            c.ctx().waitTicks(3);
            // Fabric's TestInput.pressMouse always builds MouseButtonInfo(button, 0) - no modifiers, even with
            // holdShift() - so a shift-click goes in through MouseHandler.onButton with GLFW_MOD_SHIFT (1) directly.
            c.ctx().runOnClient(mc -> {
                long window = mc.getWindow().handle();
                Mod.call(mc.mouseHandler, "onButton", window, new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 1), 1);
                Mod.call(mc.mouseHandler, "onButton", window, new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 1), 0);
            });
            c.waitUntil("a click from the slot bind", mc -> !c.events("container.click").isEmpty(), 60);
            JsonObject click = c.events("container.click").get(0);
            c.check(click.get("input").getAsString().equals("SWAP") && click.get("slot").getAsInt() == 9
                    && click.get("button").getAsInt() == 0, "slot bind sent " + click);
            c.note("slot bind 9<->36: shift-click on slot 9 sent " + click.get("input") + " slot 9 button 0 (hotbar 0)");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeBind", 9));
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    /** 1108: Slot Binds and Item Protect on ONE key. A press over a bound slot only removes the bind (Protect does not
     *  fire); the next press protects. The Slot Binds tab draws no "Slot a <-> Slot b" text for a bind. */
    static void slotBindsSharedRemove(Session c) throws Exception {
        MenuKit.reset(c);
        clearInv(c);
        Object cfgObj = c.onClient(mc -> Mod.cfg("slotbinds.SlotBindsConfig"));
        Object protectObj = c.onClient(mc -> Mod.cfg("itemprotect.ItemProtectConfig"));
        boolean had = c.onClient(mc -> (Boolean) Mod.call(protectObj, "hasProtectedKey", "hx-hyp-1"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            int code = c.onClient(mc -> (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 2));
            cfg.set("slotbinds.SlotBindsConfig", "Enabled", true).set("slotbinds.SlotBindsConfig", "BindKey", code);
            cfg.set("itemprotect.ItemProtectConfig", "Enabled", true).set("itemprotect.ItemProtectConfig", "ProtectItemEnabled", true)
                    .set("itemprotect.ItemProtectConfig", "ProtectKey", code);
            if (had) {
                c.ctx().runOnClient(mc -> Mod.call(protectObj, "toggleProtectedKey", "hx-hyp-1"));
            }
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addBind", 9, 36));
            c.hx().give(9, MenuKit.item("items.hyperion-protected-uuid"));
            c.waitUntil("the Hyperion in inventory slot 9", mc -> !mc.player.getInventory().getItem(9).isEmpty(), 60);

            // The tab: a bind shows no slot text.
            String texts = c.onClient(mc -> {
                Object tab;
                try {
                    java.lang.reflect.Constructor<?> k = Mod.cls("gui.tab.SlotBindsTab").getDeclaredConstructor();
                    k.setAccessible(true);
                    tab = k.newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                StringBuilder sb = new StringBuilder();
                for (Object w : (List<?>) Mod.call(tab, "buildWidgets", 0, 0, 320, (Runnable) () -> { })) {
                    sb.append(((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).append(" | ");
                }
                return sb.toString();
            });
            c.check(!texts.contains("Slot 9") && !texts.contains("<->"), "Slot Binds tab still lists the bind: " + texts);

            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.waitUntil("the inventory screen", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
            double[] at = c.onClient(mc -> {
                AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
                Slot slot = s.getMenu().slots.get(9);
                int left = (Integer) Mod.field(s, "leftPos");
                int top = (Integer) Mod.field(s, "topPos");
                double scale = mc.getWindow().getGuiScale();
                return new double[]{(left + slot.x + 8) * scale, (top + slot.y + 8) * scale};
            });
            c.ctx().getInput().setCursorPos(at[0], at[1]);
            c.ctx().waitTicks(3);
            Runnable tap = () -> c.ctx().runOnClient(mc -> {
                long window = mc.getWindow().handle();
                Mod.call(mc.mouseHandler, "onButton", window, new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(2), 0), 1);
                Mod.call(mc.mouseHandler, "onButton", window, new net.minecraft.client.input.MouseButtonInfo(dev.testkit.compat.McKeys.mouse(2), 0), 0);
            });
            tap.run();
            c.ctx().waitTicks(5);
            boolean bound = c.onClient(mc -> (Boolean) Mod.call(cfgObj, "isBound", 9));
            boolean prot = c.onClient(mc -> (Boolean) Mod.call(protectObj, "hasProtectedKey", "hx-hyp-1"));
            c.check(!bound, "first press on a bound slot did not remove the bind");
            c.check(!prot, "first press on a bound slot also protected the item");
            tap.run();
            c.ctx().waitTicks(5);
            boolean prot2 = c.onClient(mc -> (Boolean) Mod.call(protectObj, "hasProtectedKey", "hx-hyp-1"));
            c.check(prot2, "second press did not protect the item");
            c.note("shared key: press 1 removed the bind (bound=" + bound + ", protected=" + prot + "), press 2 protected=" + prot2);
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "removeBind", 9);
                if ((Boolean) Mod.call(protectObj, "hasProtectedKey", "hx-hyp-1")) {
                    Mod.call(protectObj, "toggleProtectedKey", "hx-hyp-1");
                }
            });
            MenuKit.reset(c);
            clearInv(c);
        }
    }

    static void storageOverlay(Session c) throws Exception {
        MenuKit.reset(c);
        try {
            MenuKit.show(c, MenuKit.menu("menus.ender-chest-1"));
            MenuKit.awaitScreen(c, "Ender Chest (1/9)", 100);
            String key = c.onClient(mc -> Mod.staticCall(Mod.storagePages(), "accountProfilePrefix") + "|enderchest_1");
            c.waitUntil("the storage cache to hold " + key, mc ->
                    (Boolean) Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "hasContents", key), 100);
            String first = c.onClient(mc -> {
                List<?> page = (List<?>) Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "get", key);
                ItemStack s = (ItemStack) page.get(0);
                return s.getItem() + "x" + s.getCount() + " of " + page.size();
            });
            c.check(first.startsWith("minecraft:diamondx5"), "cached page starts with " + first);
            c.note("Ender Chest (1/9) cached under " + key + ": " + first);
        } finally {
            MenuKit.reset(c);
        }
    }

    /** A different item of the same type and count replaces a cached one: both caches must take the new one, once. */
    static void storageSwappedItem(Session c) throws Exception {
        MenuKit.reset(c);
        String extraKey = "testkit|eqwardrobe_9";
        try {
            MenuKit.show(c, MenuKit.menu("menus.ender-chest-1"));
            MenuKit.awaitScreen(c, "Ender Chest (1/9)", 100);
            String key = c.onClient(mc -> Mod.staticCall(Mod.storagePages(), "accountProfilePrefix") + "|enderchest_1");
            c.waitUntil("the storage cache to hold " + key, mc ->
                    (Boolean) Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "hasContents", key), 100);
            c.ctx().waitTicks(5);
            c.ctx().runOnClient(mc -> {
                AbstractContainerScreen<?> s = (AbstractContainerScreen<?>) McCompat.screen(mc);
                ItemStack swapped = s.getMenu().slots.get(9).getItem().copy();
                swapped.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME,
                        net.minecraft.network.chat.Component.literal("Iu Swapped"));
                s.getMenu().slots.get(9).set(swapped);
            });
            c.waitUntil("the storage cache to take the swapped item", mc -> "Iu Swapped".equals(((ItemStack) ((List<?>) Mod.call(
                    Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "get", key)).get(0)).getHoverName().getString()), 40);
            int before = c.onClient(mc -> (Integer) Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "version"));
            c.ctx().waitTicks(20);
            int after = c.onClient(mc -> (Integer) Mod.call(Mod.staticCall("storageoverlay.StorageOverlayCache", "getInstance"), "version"));
            c.check(before == after, "an unchanged page is re-saved: cache version " + before + " -> " + after);

            String name = c.onClient(mc -> {
                Object cache = Mod.staticCall("storagesearch.StorageSearchExtraCache", "getInstance");
                for (String n : new String[]{"Iu First", "Iu Second"}) {
                    ItemStack sword = new ItemStack(Items.IRON_SWORD);
                    sword.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal(n));
                    Mod.call(cache, "put", extraKey, new ArrayList<>(List.of(sword)));
                }
                return ((ItemStack) ((List<?>) Mod.call(cache, "get", extraKey)).get(0)).getHoverName().getString();
            });
            c.check("Iu Second".equals(name), "the search page still holds " + name);
            c.note("swapped item cached; search page holds " + name + "; no re-save over 20 ticks");
        } finally {
            MenuKit.reset(c);
        }
    }

    static void storageSearch(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("storagesearch.StorageSearchConfig", "Enabled", true);
            MenuKit.show(c, MenuKit.menu("menus.ender-chest-1"));
            MenuKit.awaitScreen(c, "Ender Chest (1/9)", 100);
            c.ctx().waitTicks(10);
            MenuKit.reset(c);
            int hits = c.onClient(mc -> ((List<?>) Mod.call(Mod.staticCall("storagesearch.StorageSearchIndex", "build", false),
                    "filter", "emerald", false, false)).size());
            c.check(hits >= 1, "the storage search index finds no 'emerald' after the ender chest page was seen");
            c.note("storage search: 'emerald' -> " + hits + " hit(s) from the ender chest page");
        } finally {
            MenuKit.reset(c);
        }
    }

    static void petWheel(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("petwheel.PetWheelConfig", "Enabled", true);
            MenuKit.show(c, MenuKit.menu("menus.pets"));
            MenuKit.awaitScreen(c, "Pets", 100);
            c.waitUntil("PetWheelConfig.getKnownPets() to hold hx-pet-1", mc -> ((List<?>) Mod.call(Mod.cfg("petwheel.PetWheelConfig"),
                    "getKnownPets")).stream().anyMatch(p -> "hx-pet-1".equals(Mod.call(p, "uuid"))), 100);
            Object pet = c.onClient(mc -> ((List<?>) Mod.call(Mod.cfg("petwheel.PetWheelConfig"), "getKnownPets")).stream()
                    .filter(p -> "hx-pet-1".equals(Mod.call(p, "uuid"))).findFirst().orElseThrow());
            c.check(((Number) Mod.call(pet, "level")).intValue() == 100 && "LEGENDARY".equals(Mod.call(pet, "tier")),
                    "pet read as " + pet);
            MenuKit.reset(c);
            c.hx().call("menu.onCommand", "name", "pets", "menu", MenuKit.menu("menus.pets"));
            long before = c.events("container.click").size();
            boolean asked = c.onClient(mc -> (Boolean) Mod.staticCall("petwheel.PetSummoner", "request", pet));
            c.check(asked, "PetSummoner.request refused");
            c.waitUntil("a click on the pet (slot 10)", mc -> c.events("container.click").stream()
                    .anyMatch(e -> e.get("slot").getAsInt() == 10), 200);
            c.check(c.commands().contains("pets"), "no /pets command: " + c.commands());
            JsonObject click = c.events("container.click").stream().filter(e -> e.get("slot").getAsInt() == 10).findFirst().orElseThrow();
            c.note("pets menu scanned " + pet + "; summon sent /pets then " + click.get("input") + " slot 10 (" + before
                    + " earlier clicks)");
        } finally {
            c.hx().call("menu.onCommand", "name", "pets", "menu", null);
            MenuKit.reset(c);
        }
    }

    static void loadout(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("loadoutkeybinds.LoadoutKeybindsConfig", "Enabled", true);
            MenuKit.show(c, MenuKit.menu("menus.loadout"));
            MenuKit.awaitScreen(c, "(1/2) Loadout", 100);
            c.ctx().waitTicks(5);
            c.ctx().getInput().pressKey(dev.testkit.compat.McKeys.nat(49));   // GLFW_KEY_1
            c.waitUntil("key 1 -> a click", mc -> !c.events("container.click").isEmpty(), 60);
            c.ctx().getInput().pressKey(dev.testkit.compat.McKeys.nat(262));  // GLFW_KEY_RIGHT
            c.waitUntil("Right -> a second click", mc -> c.events("container.click").size() >= 2, 60);
            List<JsonObject> clicks = c.events("container.click");
            c.check(clicks.get(0).get("slot").getAsInt() == 14 && clicks.get(0).get("input").getAsString().equals("PICKUP"),
                    "key 1 sent " + clicks.get(0));
            c.check(clicks.get(1).get("slot").getAsInt() == 44, "Right sent " + clicks.get(1));
            c.note("loadout keys: 1 -> slot 14 PICKUP, Right -> slot 44");
        } finally {
            MenuKit.reset(c);
        }
    }

    /**
     * The helper's panel and its copy button need AuctionHouseApi listings (network: offline in tests, hook H1), so
     * copyButtonRect stays null here. What is testable offline: it finds the listed item in the menu and has no match.
     * The clipboard button is never pressed.
     */
    static void listingHelper(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("auction.AuctionConfig", "ListingHelperEnabled", true);
            MenuKit.show(c, MenuKit.menu("menus.create-bin-auction"));
            MenuKit.awaitScreen(c, "Create BIN Auction", 100);
            c.ctx().waitTicks(5);
            String listed = c.onClient(mc -> {
                ItemStack st = (ItemStack) Mod.staticCall("auction.ListingHelperFeature", "findListedItem", McCompat.screen(mc));
                return st == null ? "null" : String.valueOf(Mod.staticCall("cheatutils.CheatUtils", "skyblockId", st));
            });
            Object match = c.onClient(mc -> Mod.staticCall("auction.ListingHelperFeature", "bestMatch",
                    Mod.staticCall("auction.ListingHelperFeature", "findListedItem", McCompat.screen(mc))));
            c.check("HYPERION".equals(listed), "the helper picked the listed item " + listed + ", slot 13 holds HYPERION");
            c.check(match == null, "a BIN match offline? " + match);
            c.check(c.events("container.click").isEmpty(), "the helper clicked the auction menu");
            c.note("listing helper on 'Create BIN Auction': listed item " + listed + ", no match offline (listings need H1); "
                    + "copy button not drawn and never pressed");
        } finally {
            MenuKit.reset(c);
        }
    }

    static void bazaarDump(Session c) throws Exception {
        MenuKit.reset(c);
        try {
            MenuKit.show(c, MenuKit.menu("menus.bazaar-product"));
            MenuKit.awaitScreen(c, "Hx Bazaar Product", 100);
            c.ctx().waitTicks(3);
            String dump = c.onClient(mc -> (String) Mod.staticCall("bazaarflip.BazaarFlipMenus", "describe", McCompat.screen(mc)));
            int buy = c.onClient(mc -> (Integer) Mod.staticCall("bazaarflip.BazaarFlipMenus", "findMenuSlot",
                    ((AbstractContainerScreen<?>) McCompat.screen(mc)).getMenu(), new String[]{"instant buy", "buy instantly"}));
            c.check(buy == 10, "findMenuSlot(instant buy) = " + buy);
            c.check(dump.contains("10=Buy Instantly") && dump.contains("13=Enchanted Diamond x2"), "dump " + dump);
            c.note("bazaar menu dump: " + dump);
        } finally {
            MenuKit.reset(c);
        }
    }

    static void chocolate(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("cheatutils.CheatUtilsConfig", "ChocolateEnabled", true).set("cheatutils.CheatUtilsConfig", "CfClickCookie", true);
            boolean on = c.onClient(mc -> (Boolean) Mod.get("cheatutils.CheatUtilsConfig", "isChocolateEnabled"));
            MenuKit.show(c, MenuKit.menu("menus.chocolate-factory"));
            MenuKit.awaitScreen(c, "Chocolate Factory", 100);
            c.ctx().waitTicks(80);
            List<JsonObject> clicks = c.events("container.click");
            if (!MenuKit.cheat()) {
                c.check(!on && clicks.isEmpty(), "legit jar: enabled=" + on + ", " + clicks.size() + " click(s)");
                c.skipLegit("legit jar: Chocolate Factory getter false, 0 clicks in 80 ticks");
                return;
            }
            c.check(clicks.size() >= 3, "only " + clicks.size() + " cookie click(s) in 80 ticks");
            c.check(clicks.stream().allMatch(e -> e.get("slot").getAsInt() == 13 && e.get("button").getAsInt() == 0
                    && e.get("input").getAsString().equals("THROW")), "clicks " + clicks);
            c.check(MenuKit.maxPerTick(MenuKit.clicksPerTick(c)) <= 1, "more than one click per tick");
            c.note("Chocolate Factory: cookie clicks slot 13 drop-key THROW; " + MenuKit.cadence(c));
        } finally {
            MenuKit.reset(c);
        }
    }
}
