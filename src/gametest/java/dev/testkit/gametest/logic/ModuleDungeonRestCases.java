package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-dungeonrest (mod ms1210-dungeonrest): six more dungeon features are modules. Each module's presence must
 * agree with what it brings (its Dungeons card and its hover text), and the pieces other features share stay in every jar.
 */
final class ModuleDungeonRestCases {

    static final String NAME = "1210-modules-dungeonrest";

    private ModuleDungeonRestCases() {
    }

    static void run(LogicCase c) {
        // module id (= package), module class, card (alternatives split by |), a hover label only that module brings
        String[][] rows = {
                {"autoclosechest", "AutoCloseChestModule", "Auto Close Chest", "Close On Any Key"},
                {"witherdragons", "WitherDragonsModule", "Wither Dragons", "Ping Compensation"},
                {"chunkcache", "ChunkCacheModule", "Chunk Cache", "Chunk Cache"},
                {"rngmeter", "RngMeterModule", "RNG Meter Overlay", "RNG Meter Overlay"},
                {"mobesp", "MobEspModule", "Dungeon Mob Highlight|Starred Mob Hitboxes", "Room Margin"},
                {"dungeonalerts", "DungeonAlertsModule", "Dungeon Alerts", "Room Cleared"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[0] + "." + r[1]))) {
            c.note("SKIP: needs a jar from ms1210-dungeonrest on (no such modules)");
            return;
        }
        List<String> cards = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Dungeons")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    cards.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[0] + "." + r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            String card = java.util.Arrays.stream(r[2].split("[|]")).filter(cards::contains).findFirst()
                    .orElse(r[2].split("[|]")[0]);
            c.eq("the " + card + " card is in Dungeons iff " + r[0] + " is in the jar", in, cards.contains(card));
            c.check("the " + card + " card is listed at most once", java.util.Collections.frequency(cards, card) <= 1, cards.toString());
            c.eq(r[0] + " hover text comes with the module", in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", card, "Dungeon", r[3]) != null);
        }
        c.eq("secret drop names are in the dungeon library", true,
                Mod.staticCall("dungeon.SecretDrops", "isDungeonItemDrop", "Decoy"));
        c.check("the alert sounds are in core", Mod.has("util.Alerts") && Mod.has("util.SoundChoice"), "util.Alerts / util.SoundChoice");
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Dungeons cards " + cards + "; modules present " + present);
    }
}
