package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1215-ui-tab-name-header (mod dupheader-1215): the drawer's title bar already shows a card's name (and its switch), so no
 * tab may open with, or hold anywhere, a section header that only repeats the tab's own name. Every tab of the menu is
 * built as drawn and as the search reads it; a text row or a collapsible header whose text equals the tab's name fails.
 */
final class TabNameHeaderCases {

    private TabNameHeaderCases() {
    }

    static void noNameHeader(UiCase c) throws Exception {
        int[] counts = new int[2];
        List<String> problems = c.onClient(mc -> {
            Set<String> out = new LinkedHashSet<>();
            for (Object tab : MenuACases.leaves()) {
                String name = MenuACases.name(tab);
                counts[0]++;
                List<AbstractWidget> rows = new ArrayList<>(build(tab));
                rows.addAll((List<AbstractWidget>) Mod.call(tab, "searchScanWidgets"));
                for (AbstractWidget w : rows) {
                    if (!isHeader(w)) {
                        continue;
                    }
                    counts[1]++;
                    if (text(w).equalsIgnoreCase(name.trim())) {
                        out.add(tab.getClass().getSimpleName() + " '" + name + "'");
                    }
                }
            }
            return new ArrayList<>(out);
        });
        c.note(counts[0] + " tabs, " + counts[1] + " header rows read");
        c.check(counts[0] >= 100 && counts[1] >= 300, "the walk did not run over the menu: " + counts[0] + " tabs, "
                + counts[1] + " headers");
        c.check(problems.isEmpty(), problems.size() + " tab(s) with a section header that repeats the tab's name: "
                + String.join(" | ", problems));
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> build(Object tab) {
        return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
    }

    /** A text row, or a collapsible section header button. */
    private static boolean isHeader(AbstractWidget w) {
        if (w instanceof StringWidget) {
            return true;
        }
        return w.getClass().getSimpleName().equals("SettingsButtonWidget")
                && String.valueOf(Mod.call(Mod.call(w, "parts"), "look")).equals("HEADER");
    }

    private static String text(AbstractWidget w) {
        String s = ModScreenDriver.label(w).trim();
        if (!s.isEmpty() && (s.charAt(0) == '▶' || s.charAt(0) == '▼')) {
            s = s.substring(1).trim();
        }
        return s;
    }
}
