package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-dungeona (mod ms1210-dungeonA): the map, leap, party and timer features of Dungeons are modules. Each
 * module's presence must agree with what it brings: its Dungeons cards and its hover text.
 */
final class ModuleDungeonACases {

    static final String NAME = "1210-modules-dungeona";

    private ModuleDungeonACases() {
    }

    static void run(LogicCase c) {
        // module id (= package), module class, hover card, hover label, further cards
        String[][] rows = {
                {"doorkeys", "DoorKeysModule", "Door Keys", "door keys"},
                {"witherdoors", "WitherDoorsModule", "Wither Doors", "blood door color"},
                {"bloodrush", "BloodRushModule", "Blood Rush Helper", "blood rush helper"},
                {"dungeonqol", "DungeonQolModule", "Current Room Name", "current room name", "Item Quality", "Iced Mob Boxes"},
                {"livemap", "LiveMapModule", "Dungeon Map", "dungeon map"},
                {"dungeonqueue", "DungeonQueueModule", "Dungeon Queue", "party finder style preview"},
                {"lfg", "LfgModule", "Custom Party Finder", "custom party finder"},
                {"autokick", "AutoKickModule", "Auto Kick", "auto kick"},
                {"reparty", "RepartyModule", "Reparty", "reparty"},
                {"teammates", "TeammatesModule", "Teammate Highlight", "teammate highlight"},
                {"melody", "MelodyModule", "Team Melody", "share my progress"},
                {"kitcheck", "KitCheckModule", "Kit Check", "kit check"},
                {"milestone", "MilestoneModule", "Milestone Display", "milestone display"},
                {"splittimers", "SplitTimersModule", "Split Timers", "split timers", "Terminal Timers", "Watcher Helper"},
                {"ticktimers", "TickTimersModule", "Tick Timers", "tick timers"},
                {"creationcooldown", "CreationCooldownModule", "Creation Cooldown", "creation cooldown"},
                {"instaclearwarning", "InstaClearWarningModule", "Insta Clear Warning", "insta clear warning"},
                {"leapmenu", "LeapMenuModule", "Leap Menu", "leap menu"},
                {"leapcounter", "LeapCounterModule", "Leap Counter", "leap counter"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[0] + "." + r[1]))) {
            c.note("SKIP: needs a jar from ms1210-dungeonA on (no such modules)");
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
            c.eq("the " + r[2] + " card is in Dungeons iff " + r[0] + " is in the jar", in, cards.contains(r[2]));
            for (int i = 4; i < r.length; i++) {
                c.eq("the " + r[i] + " card is in Dungeons iff " + r[0] + " is in the jar", in, cards.contains(r[i]));
            }
            c.eq(r[0] + " hover text comes with the module", in,
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", r[2], "Dungeons", r[3]) != null);
        }
        // The cheat build has two "Secrets" folders by design (the legit one and the cheat one).
        List<String> own = cards.stream().filter(x -> !x.equals("Secrets")).toList();
        c.check("every card of a present module is listed once", own.size() == new java.util.HashSet<>(own).size(), cards.toString());
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Dungeons cards " + cards + "; modules present " + present);
    }
}
