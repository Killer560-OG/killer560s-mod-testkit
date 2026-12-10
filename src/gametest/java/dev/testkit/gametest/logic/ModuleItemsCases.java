package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 1210-modules-items (mod ms1210-items-c5): fourteen Items features are modules. Each module's presence must agree with
 * what it brings: its Items card and its hover text.
 */
final class ModuleItemsCases {

    static final String NAME = "1210-modules-items";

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
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[0] + "." + r[1]))) {
            c.note("SKIP: needs a jar from ms1210-items-c5 on (no such modules)");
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
            boolean in = Mod.has(r[0] + "." + r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            boolean card = in && (cheat || !r[0].equals("autoanvil"));
            c.eq("the " + r[2] + " card is in Items iff " + r[0] + " is in the jar", card, items.contains(r[2]));
            c.eq(r[0] + " hover text comes with the module", in,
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
