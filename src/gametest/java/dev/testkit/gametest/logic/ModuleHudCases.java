package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-hud (mod ms1210-hud): the six HUD features left in the feature set are modules. Each module's presence must
 * agree with what it brings: its HUD card and its hover texts, those it took over from the old HUD folder included.
 */
final class ModuleHudCases {

    static final String NAME = "1210-modules-hud";

    private ModuleHudCases() {
    }

    static void run(LogicCase c) {
        // module id, module class, card, hover labels on that card
        String[][] rows = {
                {"gifplayer", "gifplayer.GifPlayerModule", "GIF Player", "GIFs", "Volume", "Speed"},
                {"dvd", "dvd.DvdModule", "DVD", "DVD", "Volume", "<- Back", "Delete"},
                {"playerstats", "playerstats.PlayerStatsModule", "Health and Mana Bars", "Stat Bars", "Health Bar"},
                {"springboots", "dungeonalerts.SpringBootsModule", "Spring Boots", "Spring Boots Overlay", "Height Box"},
                {"scoreboard", "scoreboard.ScoreboardModule", "Custom Scoreboard", "Custom Scoreboard", "+ Purse"},
                {"pickuplog", "qol.PickupLogModule", "Item Pickup Log", "Item Pickup Log", "Show Removed Items"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[1]))) {
            c.note("SKIP: needs a jar from ms1210-hud on (no such modules)");
            return;
        }
        List<String> hud = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("HUD")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    hud.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            c.eq("the " + r[2] + " card is in HUD iff " + r[0] + " is in the jar", in, hud.contains(r[2]));
            // A bare label can have another feature's text, so only a present module's rows are judged.
            for (int i = 3; in && i < r.length; i++) {
                c.check(r[2] + " / " + r[i] + " has a hover text",
                        Mod.staticCall("gui.SettingTooltips", "describeScoped", r[2], "HUD", r[i]) != null, "none");
            }
        }
        c.check("every HUD card is listed once", hud.size() == new java.util.HashSet<>(hud).size(), hud.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("HUD cards " + hud + "; modules present " + present);
    }
}
