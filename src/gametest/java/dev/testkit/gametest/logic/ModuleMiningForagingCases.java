package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1210-modules-miningforaging (mod ms1210-miningforaging): the Mining tab classes and the Mining and Foraging hover texts
 * that were still outside their modules now come and go with them.
 */
final class ModuleMiningForagingCases {

    static final String NAME = "1210-modules-miningforaging";

    private ModuleMiningForagingCases() {
    }

    static void run(LogicCase c) {
        boolean active = (Boolean) Mod.field("util.RemoveFor20", "ACTIVE");
        boolean mining = Mod.has("mining.MiningModule");
        boolean foraging = Mod.has("foraging.ForagingModule");
        for (String cls : new String[]{"gui.tab.MiningDrillFuelTab", "gui.tab.MiningRows"}) {
            c.eq(cls + " is in the jar iff Mining is", mining, Mod.has(cls));
        }
        // card, hover label on that card
        String[][] rows = {
                {"2x Powder Alert", "2x Powder Alert"}, {"Chest Loot Compact", "Chest Loot Compact"},
                {"Lockpick Helper", "Lockpick Helper"}, {"Wrong Armor Alert", "Wrong Armor Alert"},
                {"Profit Per Hour", "Open /profit"}, {"Nucleus Run Profit", "Open /profit"},
                {"Swap To Drill On Pigeon", "Rank Drills By"}, {"Commission Block Colors", "Commission Block Colors"},
                {"Deployables", "Deployables"}, {"Drill Fuel Bar", "Drill Fuel Bar"},
                {"Drill Fuel Bar", "Drill Fuel Color"}, {"Drill Fuel Bar", "Drill Fuel Text"}};
        for (String[] r : rows) {
            c.eq(r[0] + " / " + r[1] + " hover comes with Mining", mining && active, hover(r[0], "Mining", r[1]));
        }
        c.eq("Invisibug Highlight hover comes with Foraging", foraging && active,
                hover("Invisibug Highlight", "Foraging", "Invisibug Highlight"));
        c.note("mining " + mining + ", foraging " + foraging + ", active " + active);
    }

    private static boolean hover(String tab, String category, String label) {
        return Mod.staticCall("gui.SettingTooltips", "describeScoped", tab, category, label) != null;
    }
}
