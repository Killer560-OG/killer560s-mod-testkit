package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1210-modules-items (mod ms1210-items-c5): fourteen Items features are modules. Each module's presence must agree with
 * what it brings: its Items card and its hover text. 1210-modules-items2 is the same for the seven of ms1210-items-c6.
 */
final class ModuleItemsCases {

    static final String NAME = "1210-modules-items";
    static final String NAME2 = "1210-modules-items2";

    private ModuleItemsCases() {
    }

    static void run(LogicCase c) {
        // module id (= package), module class, card, hover label on that card
        String[][] rows = {
                {"armorhud", "ArmorHudModule", "Armor HUD", "Armor HUD"},
                {"inventoryequipment", "InventoryEquipmentModule", "Inventory Equipment", "Inventory Equipment"},
                {"inventoryhud", "InventoryHudModule", "Inventory HUD", "Inventory HUD"},
                {"autoanvil", "AutoAnvilModule", "Auto Anvil", "Auto Anvil"},
                {"chestvalue", "ChestValueModule", "Chest Value", "Chest Value"},
                {"craftcost", "CraftCostModule", "Craft Cost", "Craft Cost"},
                {"gyrooverlay", "GyroOverlayModule", "Gyrokinetic Wand Overlay", "Gyrokinetic Wand Overlay"},
                {"hideeffects", "HideEffectsModule", "Hide Potion Effects", "Hide Potion Effects"},
                {"itemalerts", "ItemAlertsModule", "Item Alerts", "Bottle Full Alert"},
                {"missingenchants", "MissingEnchantsModule", "Missing Enchants", "Missing Enchants"},
                {"revertmasterstars", "RevertMasterStarsModule", "Revert Master Stars", "Revert Master Stars"},
                {"tooltipscroll", "TooltipScrollModule", "Scrollable Tooltips", "Scrollable Tooltips"},
                {"slottext", "SlotTextModule", "Slot Text", "Slot Text"},
                {"compactorpreview", "CompactorPreviewModule", "Compactor Preview", "Compactor Preview"}};
        check(c, rows, "ms1210-items-c5");
    }

    static void run2(LogicCase c) {
        String[][] rows = {
                {"accadvisor", "AccadvisorModule", "Accessory Advisor", "Accessory Advisor"},
                {"autoreclaim", "AutoReclaimModule", "Auto Reclaim", "Auto Reclaim"},
                {"enchantcolors", "EnchantColorsModule", "Enchants", "Enchant Colors"},
                {"itemprotect", "ItemProtectModule", "Item Protection", "Item Protection"},
                {"petwheel", "PetWheelModule", "Pet Wheel", "Pet Wheel"},
                {"reforge", "ReforgeModule", "Reforge Helper", "Reforge Helper"},
                {"wikilookup", "qol.WikiLookupModule", "Wiki Lookup", "Wiki Lookup"}};
        check(c, rows, "ms1210-items-c6");
    }

    /** A class name without a dot lives in the package named like the module. */
    private static boolean has(String[] r) {
        return Mod.has(r[1].contains(".") ? r[1] : r[0] + "." + r[1]);
    }

    private static void check(LogicCase c, String[][] rows, String since) {
        if (java.util.Arrays.stream(rows).noneMatch(ModuleItemsCases::has)) {
            c.note("SKIP: needs a jar from " + since + " on (no such modules)");
            return;
        }
        boolean cheat = (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED");
        List<String> items = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Items")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    items.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = has(r);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            boolean card = in && (cheat || !(r[0].equals("autoanvil") || r[0].equals("autoreclaim")));
            c.eq("the " + r[2] + " card is in Items iff " + r[0] + " is in the jar", card, items.contains(r[2]));
            c.eq(r[0] + " hover text comes with the module", r[0].equals("autoreclaim") ? card : in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", r[2], "Items", r[3]) != null);
        }
        if (Mod.has("slottext.SlotTextModule")) {
            for (Object kind : (Object[]) Mod.staticCall("slottext.SlotTextType", "values")) {
                String label = String.valueOf(Mod.field(kind, "label"));
                c.eq("Slot Text hover for " + label.toLowerCase(Locale.ROOT), String.valueOf(Mod.field(kind, "description")),
                        Mod.staticCall("gui.SettingTooltips", "describeScoped", "Slot Text", "Items", label));
            }
        }
        c.check("every card of a present module is listed once", items.size() == new java.util.HashSet<>(items).size(), items.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Items cards " + items + "; modules present " + present);
    }
}
