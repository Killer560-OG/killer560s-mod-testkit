package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-dungeonb (mod ms1210-dungeonB): twenty-two dungeon features are modules. Each module's presence must agree
 * with what it brings (its Dungeons card and its hover text), and a module card still answers the "dungeon/..." hover keys.
 */
final class ModuleDungeonBCases {

    static final String NAME = "1210-modules-dungeonb";

    private ModuleDungeonBCases() {
    }

    static void run(LogicCase c) {
        // module id (= package), module class, card, a hover label only that module brings (null: it brings none)
        String[][] rows = {
                {"scorecalc", "ScoreCalcModule", "Score Calculator", "Score Calculator"},
                {"runstats", "RunStatsModule", "Run Stats", "Run Stats"},
                {"runsummary", "RunSummaryModule", "Run Summary", "Run Summary"},
                {"teamledger", "TeamLedgerModule", "Teammate Ledger", "Teammate Ledger"},
                {"joinerstats", "JoinerStatsModule", "Joiner Stats", "Joiner Stats"},
                {"blacklist", "BlacklistModule", "Player Blacklist", "Player Blacklist"},
                {"blessings", "BlessingsModule", "Blessings", "Blessings"},
                {"puzzlehud", "PuzzleHudModule", "Puzzle HUD", "Puzzle HUD"},
                {"puzzlesolvers", "PuzzleSolversModule", "Puzzle Solvers", "Blaze Solver"},
                {"architect", "ArchitectModule", "Architect's First Draft", "Auto Get From Sack"},
                {"boss", "BossModule", "Livid Solver", "Livid Solver"},
                {"termism", "TermismModule", "Termism", null},
                {"simonsays", "SimonSaysModule", "Simon Says", "Simon Says"},
                {"arrowalign", "ArrowAlignModule", "Arrow Align", "Arrow Align"},
                {"bosshealth", "BossHealthModule", "Boss Health", "Boss Health"},
                {"thorn", "ThornModule", "Thorn (F4)", "Thorn (F4)"},
                {"maxor", "MaxorModule", "Maxor's Crystals", "Maxor's Crystals"},
                {"p3nav", "P3NavModule", "P3 Nav", "P3 Nav"},
                {"p3status", "P3StatusModule", "P3 Status", "P3 Status"},
                {"posmsg", "PosmsgModule", "Posmsg", "Posmsg"},
                {"p4platform", "P4PlatformModule", "P4 Platform Highlight", "P4 Platform Highlight"},
                {"f7spots", "F7SpotsModule", "Last Breath Helper", null},
                {"f7spots", "F7SpotsModule", "Wither Aim Spots", "Storm Bow"},
                {"f7spots", "F7SpotsModule", "Standing Spots", null},
                {"ragaxe", "RagAxeModule", "Rag Axe", "Rag Axe"},
                {"dungeonqol", "DungeonQolModule", "Item Quality", "Item Quality"}};
        if (java.util.Arrays.stream(rows).noneMatch(r -> Mod.has(r[0] + "." + r[1]))) {
            c.note("SKIP: needs a jar from ms1210-dungeonB on (no such modules)");
            return;
        }
        List<String> cards = new ArrayList<>();
        Object simon = null;
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Dungeons")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    String name = String.valueOf(Mod.field(leaf, "name"));
                    cards.add(name);
                    if (name.equals("Simon Says")) {
                        simon = leaf;
                    }
                }
            }
        }
        int present = 0;
        for (String[] r : rows) {
            boolean in = Mod.has(r[0] + "." + r[1]);
            present += in ? 1 : 0;
            c.eq("Modules.installed(" + r[0] + ") agrees with its class", in, Mod.staticCall("modules.Modules", "installed", r[0]));
            c.eq("the " + r[2] + " card is in Dungeons iff " + r[0] + " is in the jar", in, cards.contains(r[2]));
            if (r[3] != null) {
                c.eq(r[0] + " hover text comes with the module", in,
                        Mod.staticCall("gui.SettingTooltips", "describeScoped", r[2], "Dungeon", r[3]) != null);
            }
        }
        if (simon != null) {
            Object old = Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", simon);
            c.eq("a module card keeps the old category name for hover keys", "Dungeon", old);
            c.check("the dungeon/ hover key answers on a module card",
                    Mod.staticCall("gui.SettingTooltips", "describeScoped", "Simon Says", old, "Numbers") != null, String.valueOf(old));
        }
        // per module card only: the legit and cheat "Secrets" folders share a name by design
        for (String[] r : rows) {
            c.check("the " + r[2] + " card is listed at most once", java.util.Collections.frequency(cards, r[2]) <= 1, cards.toString());
        }
        c.check("the modules acted (at least one is in the jar)", present > 0, present + " of " + rows.length);
        c.note("Dungeons cards " + cards + "; modules present " + present);
    }
}
