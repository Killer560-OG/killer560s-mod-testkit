package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-misc (mod ms1210-misc): fifteen Misc features are modules. Each module's presence must agree with what it
 * brings: its Misc card and its hover text.
 */
final class ModuleMiscCases {

    static final String NAME = "1210-modules-misc";

    private ModuleMiscCases() {
    }

    static void run(LogicCase c) {
        // module id, module class, card (its hover label is the card name)
        String[][] rows = {
                {"smoothtp", "smoothtp.SmoothTpModule", "Smooth Teleport"},
                {"sounddisabler", "sounddisabler.SoundDisablerModule", "Sound Disabler"},
                {"collectiontracker", "collectiontracker.CollectionTrackerModule", "Collection Tracker"},
                {"autosprint", "autosprint.AutoSprintModule", "Auto Sprint"},
                {"etherwarpoverlay", "etherwarpoverlay.EtherwarpOverlayModule", "Etherwarp Overlay"},
                {"autojoinskyblock", "autojoinskyblock.AutoJoinSkyblockModule", "Auto Join Skyblock"},
                {"routes", "routes.RoutesModule", "Waypoint Routes"},
                {"luck", "luck.LuckModule", "How Lucky Are You"},
                {"trajectories", "trajectories.TrajectoriesModule", "Trajectories"},
                {"abilitykeybinds", "abilitykeybinds.AbilityKeybindsModule", "Ability Keybinds"},
                {"gfs", "gfs.GfsModule", "Legit GFS"},
                {"calculator", "qol.CalculatorModule", "Calculator"},
                {"reminders", "qol.RemindersModule", "Reminders"},
                {"endernodes", "endernodes.EnderNodesModule", "Ender Nodes"},
                {"chocolatefactory", "chocolatefactory.ChocolateFactoryModule", "Chocolate Factory"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[1]))) {
            c.note("SKIP: needs a jar from ms1210-misc on (no such modules)");
            return;
        }
        List<String> misc = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Misc")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    misc.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            boolean held = r[0].equals("routes") && Mod.removedFor20(); // Waypoint Routes is on the Remove-for-2.0 list
            c.eq("the " + r[2] + " card is in Misc iff " + r[0] + " is in the jar", in && !held, misc.contains(r[2]));
            c.eq(r[0] + " hover text comes with the module", in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", r[2], "Misc", r[2]) != null);
        }
        c.check("every card of a present module is listed once", misc.size() == new java.util.HashSet<>(misc).size(), misc.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Misc cards " + misc + "; modules present " + present);
    }
}
