package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1206-logic-feature-modules (mod modsplit-mining-1206): Mining, Foraging and Garden Plot Menu are modules. For each,
 * the module's presence in the jar (its entry class, {@code Modules.installed}) must agree with what it contributes: the
 * Mining / Foraging category and the Garden Plot Menu card, the hooks core asks it through, and its hover text. A jar that
 * has a module and shows nothing of it (or the reverse) fails; a jar without one (a testing jar, or a build that left it
 * out) must have none of its classes and a menu without it.
 */
final class ModuleSplit1206Cases {

    static final String NAME = "1206-logic-feature-modules";

    private ModuleSplit1206Cases() {
    }

    static void run(LogicCase c) {
        boolean active = (Boolean) Mod.field("util.RemoveFor20", "ACTIVE");
        List<String> top = new ArrayList<>();
        List<String> items = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            String name = String.valueOf(Mod.field(t, "name"));
            top.add(name);
            if (name.equals("Items")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    items.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        String mining = hookOwner("util.MiningHooks", "glowColor");
        String foraging = hookOwner("util.ForagingHooks", "gifts");
        module(c, "mining", "mining.MiningModule", active, top.contains("Mining"), mining.startsWith("com.killer560.hub.mining.MiningModule"),
                tip("Profit Per Hour", "Mining", "Refresh"), "Mining");
        module(c, "foraging", "foraging.ForagingModule", active, top.contains("Foraging"), foraging.startsWith("com.killer560.hub.foraging."),
                tip("Agatha Contest Overlay", "Foraging", "Show Final Result"), "Foraging");
        boolean garden = Mod.has("gardenplotmenu.GardenPlotMenuModule");
        c.eq("Garden Plot Menu card in Items iff its module is in the jar and not removed for 2.0", garden && active,
                items.contains("Garden Plot Menu"));
        c.eq("Modules.installed(gardenplotmenu) agrees with its class", garden, Mod.staticCall("modules.Modules", "installed", "gardenplotmenu"));
        c.note("top level " + top + "; Mining hook owner " + mining + "; Foraging hook owner " + foraging);
    }

    private static void module(LogicCase c, String id, String entry, boolean active, boolean category, boolean hooked, String tip, String label) {
        boolean in = Mod.has(entry);
        c.eq("Modules.installed(" + id + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", id));
        c.eq(label + " category shows iff the module is in the jar and not removed for 2.0", in && active, category);
        c.eq(label + " hooks are set by the module iff it ran", in && active, hooked);
        c.eq(label + " hover text comes with the module", in && active, tip != null);
    }

    private static String hookOwner(String cls, String field) {
        return String.valueOf(Mod.field(cls, field).getClass().getName());
    }

    private static String tip(String tab, String category, String label) {
        return (String) Mod.staticCall("gui.SettingTooltips", "describeScoped", tab, category, label);
    }
}
