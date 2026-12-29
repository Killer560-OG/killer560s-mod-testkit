package dev.testkit.harness;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * The labels killer560s-mod's tabs hand to {@code BaseTab.dependents}, each with whether a row ever bore it
 * (1222-ui-dependents-labels). Fed by {@code ProbeBaseTab}; client thread only, inert (one null check) while
 * {@link #tab} is null.
 */
public final class DependentsProbe {

    /** The tab being built, or null: nothing is recorded. */
    public static String tab;
    public static int calls;
    /** "Tab: switch 'A'" and "Tab: row 'B'", each with whether any build of the tab had it. */
    public static final Map<String, Boolean> LABELS = new TreeMap<>();

    private DependentsProbe() {
    }

    public static void call(List<AbstractWidget> rows, String parent, String[] names) {
        if (tab == null) {
            return;
        }
        calls++;
        List<AbstractWidget> parents = new ArrayList<>();
        for (String p : parent.split("\\|")) {
            AbstractWidget row = rows.stream().filter(w -> w.getClass().getSimpleName().equals("SettingsButtonWidget")
                    && named(w, p)).findFirst().orElse(null);
            parents.add(row);
            if (!p.isEmpty()) {
                saw("switch", p, row != null);
            }
        }
        for (String n : names) {
            saw("row", n, rows.stream().anyMatch(w -> !parents.contains(w) && named(w, n)));
        }
    }

    private static void saw(String kind, String label, boolean found) {
        LABELS.merge(tab + ": " + kind + " '" + label + "'", found, Boolean::logicalOr);
    }

    /** Whether the current {@link #tab} handed over a label that none of its rows has had yet. */
    public static boolean missing() {
        return LABELS.entrySet().stream().anyMatch(e -> !e.getValue() && e.getKey().startsWith(tab + ": "));
    }

    /** Whether the row is labeled {@code name}, by the mod's own rule: its text, or what stands before its value; a final * is any label starting so. */
    public static boolean named(AbstractWidget w, String name) {
        String text = ChatFormatting.stripFormatting(w.getMessage().getString()).strip();
        return name.endsWith("*") ? text.startsWith(name.substring(0, name.length() - 1))
                : text.equals(name) || text.startsWith(name + ":");
    }
}
