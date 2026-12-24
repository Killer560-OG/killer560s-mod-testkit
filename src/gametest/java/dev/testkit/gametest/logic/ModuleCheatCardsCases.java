package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1210-modules-cheatcards (mod ms1210-cheatcards): the remaining cheat cards, and the cards sharing their packages, are
 * modules. Each module's presence must agree with its registration and its cards; cheat cards exist only in a cheat jar.
 */
final class ModuleCheatCardsCases {

    static final String NAME = "1210-modules-cheatcards";

    private ModuleCheatCardsCases() {
    }

    /** Only a category some row names is a folder with subTabs. */
    private static boolean named(String[][] rows, String category) {
        return java.util.Arrays.stream(rows).anyMatch(row -> row[2].equals(category));
    }

    static void run(LogicCase c) {
        // module id, module class, category, cards ("!" = cheat only)
        String[][] rows = {
                {"terminatorclicker", "terminatorclicker.TerminatorClickerModule", "Dungeons", "!Shortbow Auto Clicker"},
                {"goldor", "goldor.GoldorModule", "Dungeons", "!Wither Boss Triggerbot"},
                {"autosuperboom", "autosuperboom.AutoSuperboomModule", "Dungeons", "!Auto Superboom"},
                {"terminaltrigger", "terminaltrigger.TerminalTriggerModule", "Dungeons", "!Terminal Triggerbot"},
                {"diorite", "diorite.DioriteModule", "Dungeons", "!I Hate Diorite"},
                {"doorhelpers", "doorhelpers.DoorHelpersModule", "Dungeons", "!Auto Door Opener", "!Clear Wither Doors"},
                {"maskinvincibility", "maskinvincibility.MaskInvincibilityModule", "Dungeons", "Mask Invincibility",
                        "Mask Keybinds", "!Auto Mask"},
                {"i4sensors", "i4sensors.I4SensorsModule", "Dungeons", "Sharp Shooter (i4)", "!Auto i4"},
                {"bloodcamp", "bloodcamp.BloodCampModule", "Dungeons", "Blood Camp", "!Auto Blood Camp"},
                {"dungeonextras", "dungeonextras.DungeonExtrasModule", "Dungeons", "!Auto Dialogue", "!Breaker Aura",
                        "Custom Mage Beam"},
                {"dungeonbreaker", "dungeonbreaker.DungeonBreakerModule", "Dungeons", "!Dungeon Breaker"},
                {"fastleap", "fastleap.FastLeapModule", "Dungeons", "!Fast/Auto Leap"},
                {"terminals", "terminals.TerminalsModule", "Dungeons", "Terminal Solver", "!Auto Terminals"},
                // its "Secrets" card shares its name with the legit Secrets folder: counted below
                {"secretaura", "cheatutils.SecretAuraModule", "Dungeons"},
                {"croesus", "croesus.CroesusModule", "Dungeons", "Croesus", "!Auto Croesus"},
                {"experiments", "experiments.ExperimentsModule", "Misc", "Experiments", "!Auto Experimentation Table"},
                {"pathfinding", "pathfinding.PathfindingModule", "Misc", "Fairy Souls", "!Auto Fairy Souls"},
                {"interactivemap", "livemap.InteractiveMapModule", "Dungeons", "!Interactive Map"},
                {"streamsafe", "streamer.StreamSafeModule", "Misc"},
                {"streamer", "streamer.StreamerModule", "Misc"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[1]))) {
            c.note("SKIP: needs a jar from ms1210-cheatcards on (no such modules)");
            return;
        }
        boolean cheat = (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED");
        Map<String, List<String>> cards = new HashMap<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            List<String> names = cards.computeIfAbsent(String.valueOf(Mod.field(t, "name")), k -> new ArrayList<>());
            if (named(rows, String.valueOf(Mod.field(t, "name")))) {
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
            c.eq(r[0] + " registered iff it is in the jar", in, Mod.staticCall("modules.Modules", "present", r[0]));
            for (int i = 3; i < r.length; i++) {
                boolean cheatOnly = r[i].startsWith("!");
                String card = cheatOnly ? r[i].substring(1) : r[i];
                int want = in && (cheat || !cheatOnly) ? 1 : 0;
                c.eq(card + " cards in " + r[2] + " (" + r[0] + ")", want,
                        java.util.Collections.frequency(cards.getOrDefault(r[2], List.of()), card));
            }
        }
        int secrets = (Mod.has("cheatutils.SecretAuraModule") && cheat ? 1 : 0);
        int found = java.util.Collections.frequency(cards.getOrDefault("Dungeons", List.of()), "Secrets");
        c.check("the cheat Secrets folder comes with secretaura", found >= secrets && found <= secrets + 1,
                found + " Secrets cards, cheat folder expected " + secrets);
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("modules present " + present + " of " + rows.length + "; Dungeons cards " + cards.get("Dungeons"));
    }
}
