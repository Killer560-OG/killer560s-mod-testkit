package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 1230-ui-tooltip-shared-labels: hovers are keyed by label, so a label two tabs share needs a tab-scoped entry or one
 * tab shows the other's words (Ribbon Trail's "Colors: 3" read "Cheat build: node marker colors in the world.").
 */
final class TooltipLabel1230Cases {

    private TooltipLabel1230Cases() {
    }

    /** {tab, row label, words the hover must hold, words it must not}. */
    private static final String[][] ROWS = {
            {"Player Cosmetics", "Colors: 3", "ribbon", "node marker"},
            {"Ribbon Trail", "Colors: 3", "ribbon", "node marker"},
            {"Auto Routes", "Colors", "node marker", "ribbon"},
            {"Flipper", "Min Profit: Off", "AH flips", "Croesus"},
            {"Auto Croesus", "Min Profit: 100k", "Croesus", "AH flips"},
            {"Flipper", "Start Key: F", "flipper", "map"},
            {"Interactive Map", "Start Key: F", "map", "flipper"},
            {"Auto Terminals", "First Click Delay: 100 ms", "Auto Terminals", "Chronomatron"},
            {"Auto Experimentation Table", "First Click Delay: 600 ms", "Chronomatron", "Auto Terminals"},
            {"Auction House", "Refresh Now", "Auction House", "Bazaar"},
            {"RNG Meter Overlay", "Refresh Now", "Bazaar", "Auction House"},
    };

    static void shared(UiCase c) throws Exception {
        c.onClient(mc -> {
            for (String[] r : ROWS) {
                String tip = (String) Mod.staticCall("gui.SettingTooltips", "describe", r[0], r[1]);
                c.check(tip != null && tip.contains(r[2]) && !tip.contains(r[3]),
                        "'" + r[0] + "' / '" + r[1] + "' hovers: " + tip);
            }
            return null;
        });
        // Every tab's every row: one "Cheat build" text must never answer the same label on two tabs, as legit builds
        // hold some of those tabs and not the cheat feature the words are about.
        Map<String, Set<String>> owners = new TreeMap<>();
        int[] rows = {0};
        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
            ModScreenDriver d = MenuLayoutCases.driver(c);
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(c.onClient(mc -> d.tree()), flat);
            for (ModScreenDriver.Node n : flat) {
                if (n.folder()) {
                    continue;
                }
                c.onClient(mc -> {
                    try {
                        String name = (String) R.get(n.tab(), "name");
                        String category = (String) Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", n.tab());
                        @SuppressWarnings("unchecked")
                        List<AbstractWidget> scan = (List<AbstractWidget>) n.tab().getClass()
                                .getMethod("searchScanWidgets").invoke(n.tab());
                        for (AbstractWidget w : scan) {
                            if (w instanceof StringWidget) {
                                continue; // a section header, not a setting: the red one is only built in cheat jars
                            }
                            String text = w.getMessage().getString();
                            String tip = (String) Mod.staticCall("gui.SettingTooltips", "describeScoped",
                                    name, category, text);
                            rows[0]++;
                            if (tip != null && tip.startsWith("Cheat build")) {
                                owners.computeIfAbsent(Mod.staticCall("gui.SettingTooltips", "key", text) + " | " + tip,
                                        k -> new TreeSet<>()).add(name);
                            }
                        }
                    } catch (Throwable t) {
                        c.problem("scanning " + n.path() + " threw " + UiCase.describe(t));
                    }
                    return null;
                });
            }
            MenuLayoutCases.close(c, d);
        }
        c.check(rows[0] > 500, "the scan saw " + rows[0] + " rows");
        owners.forEach((what, tabs) -> c.check(tabs.size() < 2, "cheat words shared by " + tabs + ": " + what));
    }
}
