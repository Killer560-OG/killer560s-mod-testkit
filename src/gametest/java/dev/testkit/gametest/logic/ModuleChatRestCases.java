package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1210-modules-chatrest (mod ms1210-chatrest): the last Chat features, Mod User Tag and the second half of Items are
 * modules. Each module's presence must agree with what it brings: its card(s) and a hover text.
 */
final class ModuleChatRestCases {

    static final String NAME = "1210-modules-chatrest";

    private ModuleChatRestCases() {
    }

    static void run(LogicCase c) {
        // module id, module class, category, card, "cheat" when the card is cheat build only, hover label or ""
        String[][] rows = {
                {"translate", "translate.TranslateModule", "Chat", "Translate", "", "Language"},
                {"spotify", "spotify.SpotifyModule", "Chat", "Spotify Lyrics", "", "Display Censor"},
                {"commandprefix", "commandprefix.CommandPrefixModule", "Chat", "Command Prefixes", "", ""},
                {"chatkeybinds", "commandkeybinds.ChatKeybindsModule", "Chat", "Chat Keybinds", "", "+ Add Bind"},
                {"chatkeybinds", "commandkeybinds.ChatKeybindsModule", "Chat", "Custom Commands", "", "+ Add Shortcut"},
                {"reparty", "reparty.RepartyModule", "Chat", "Custom Commands", "", "Reparty Toggle Keybind"},
                {"modchat", "modchat.ModChatModule", "Chat", "Mod Chat", "", "Log To Chat"},
                {"modusers", "modusers.ModUsersModule", "Cosmetics", "Mod User Tag", "", ""},
                {"loadoutkeybinds", "loadoutkeybinds.LoadoutKeybindsModule", "Items", "Loadout Keybinds", "", "Highlight Selected Loadout"},
                {"slotbinds", "slotbinds.SlotBindsModule", "Items", "Slot Binds", "", "Slot Binds"},
                {"storagesearch", "storagesearch.StorageSearchModule", "Items", "Storage Search", "", "Chest ESP"},
                {"inventorysearch", "inventorysearch.InventorySearchModule", "Items", "Inventory Search", "", "Inventory Search"},
                {"itemrarity", "itemrarity.ItemRarityModule", "Items", "Item Rarity Backgrounds", "", "Item Rarity Backgrounds"},
                {"inventorytheme", "inventorytheme.InventoryThemeModule", "Items", "Inventory Theme", "", "Accent Color"},
                {"pricetooltip", "pricetooltip.PriceTooltipModule", "Items", "Price Tooltip", "", "Average BIN"},
                {"itembrowser", "itembrowser.ItemBrowserModule", "Items", "Item Browser", "", "Centered"},
                {"harp", "islands.HarpModule", "Items", "Melody's Harp Helper", "", ""},
                {"harp", "islands.HarpModule", "Items", "Auto Melody's Harp", "cheat", "Auto Detect Ping"},
                {"invsort", "invsort.InvSortModule", "Items", "Inventory Sorter", "cheat", "Dump Hotbar"},
                {"autosell", "autosell.AutoSellModule", "Items", "Auto Sell", "cheat", "Add Defaults"},
                {"trading", "auction.TradingModule", "Items", "Auction House", "", ""},
                {"trading", "auction.TradingModule", "Items", "Bazaar", "", ""},
                {"trading", "auction.TradingModule", "Items", "Order Helper", "", ""},
                {"trading", "auction.TradingModule", "Items", "Bazaar Advisor", "", ""},
                {"trading", "auction.TradingModule", "Items", "AH Advisor", "", "Max Buy Price"},
                {"trading", "auction.TradingModule", "Items", "AH Price Buttons", "", ""},
                {"trading", "auction.TradingModule", "Items", "Bazaar Flipper", "cheat", ""}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[1]))) {
            c.note("SKIP: needs a jar from ms1210-chatrest on (no such modules)");
            return;
        }
        boolean cheat = (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED");
        Map<String, List<String>> cards = new HashMap<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            List<String> names = new ArrayList<>();
            cards.put(String.valueOf(Mod.field(t, "name")), names);
            if (List.of("Chat", "Cosmetics", "Items").contains(String.valueOf(Mod.field(t, "name")))) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    names.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            boolean card = in && (cheat || !r[4].equals("cheat"));
            long found = cards.getOrDefault(r[2], List.of()).stream().filter(r[3]::equals).count();
            c.eq("the " + r[3] + " card is in " + r[2] + " once iff " + r[0] + " is in the jar", card ? 1L : 0L, found);
            if (!r[5].isEmpty()) {
                c.eq(r[3] + " hover text comes with the module", in,
                        Mod.staticCall("gui.SettingTooltips", "describeScoped", r[3], r[2], r[5]) != null);
            }
        }
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("cards " + cards + "; module rows present " + present);
    }
}
