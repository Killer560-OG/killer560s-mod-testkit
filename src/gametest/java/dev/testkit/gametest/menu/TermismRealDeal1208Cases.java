package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1208-menu-termism-real-deal-&lt;type&gt;: 1000 fresh Termism boards per type keep the layout and deal of the real F7
 * terminals (termismreal-1208): Panes 5x3 with 0-9 green, Rubix 3x3 never already solved, Numbers 1..N each once, Starts With 3x7
 * on one of the real letters with 1-12 matches, Select 4x7 of five colors dealt 6/6/6/5/5, Melody 3 or 4 rows with the two
 * magenta markers in one column. Every board must also be finishable by the solver (its highlights equal the board's own count).
 */
final class TermismRealDeal1208Cases {

    private static final int BOARDS = 1000;
    private static final Set<String> LETTERS = Set.of("S", "B", "C", "P", "A", "D", "E", "F", "M", "R", "T", "W", "O", "G", "L");
    private static final Set<String> COLORS = Set.of("RED", "GREEN", "BLUE", "BROWN", "WHITE", "BLACK", "YELLOW", "SILVER");
    private static final Set<String> RUBIX = Set.of("orange_stained_glass_pane", "yellow_stained_glass_pane",
            "green_stained_glass_pane", "blue_stained_glass_pane", "red_stained_glass_pane");

    private TermismRealDeal1208Cases() {
    }

    static void register(Session s) {
        for (TermismStreamSafeCases.Kind k : TermismStreamSafeCases.KINDS) {
            MenuSuite.test(s, "1208-menu-termism-real-deal-" + k.type().toLowerCase().replace("_", ""), c -> deal(c, k.type()));
        }
    }

    private static String id(ItemStack st) {
        return st.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
    }

    @SuppressWarnings("unchecked")
    private static void deal(Session c, String type) {
        String problems = c.onClient(mc -> {
            List<String> bad = new ArrayList<>();
            Screen s;
            try {
                Object t = Mod.enumValue("terminals.TerminalType", type);
                s = (Screen) Mod.cls(TermismStreamSafeCases.SCREEN).getConstructor(Screen.class, Mod.cls("terminals.TerminalType"))
                        .newInstance(null, t);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot build Termism " + type, e);
            }
            long total = 0;
            int min = Integer.MAX_VALUE;
            int max = 0;
            Set<String> letters = new java.util.HashSet<>();
            for (int n = 0; n < BOARDS && bad.size() < 5; n++) {
                Mod.call(s, "generatePuzzle");
                List<ItemStack> cells = (List<ItemStack>) Mod.field(s, "cells");
                int columns = TermismStreamSafeCases.i(s, "columns");
                int count = 0;
                String where = type + " board " + n + ": ";
                switch (type) {
                    case "PANES" -> {
                        if (columns != 5 || cells.size() != 15) bad.add(where + columns + " columns, " + cells.size() + " cells");
                        for (ItemStack st : cells) {
                            if (id(st).equals("lime_stained_glass_pane")) count++;
                            else if (!id(st).equals("red_stained_glass_pane")) bad.add(where + "pane item " + id(st));
                        }
                        if (count > 9) bad.add(where + count + " green panes (real boards deal 0-9)");
                    }
                    case "RUBIX" -> {
                        if (columns != 3 || cells.size() != 9) bad.add(where + columns + " columns, " + cells.size() + " cells");
                        Set<String> kinds = new java.util.HashSet<>();
                        for (ItemStack st : cells) {
                            kinds.add(id(st));
                            if (!RUBIX.contains(id(st))) bad.add(where + "item " + id(st));
                        }
                        if (kinds.size() == 1) bad.add(where + "already solved");
                        count = kinds.size();
                    }
                    case "NUMBERS" -> {
                        int size = cells.size();
                        if (size != 10 && size != 14 || columns != size / 2) bad.add(where + columns + " columns, " + size + " cells");
                        Set<Integer> seen = new java.util.HashSet<>();
                        for (ItemStack st : cells) {
                            seen.add(st.getCount());
                            if (!id(st).equals("red_stained_glass_pane")) bad.add(where + "item " + id(st));
                        }
                        for (int v = 1; v <= size; v++) if (!seen.contains(v)) bad.add(where + "number " + v + " missing");
                        count = size;
                    }
                    case "STARTS_WITH" -> {
                        String letter = (String) Mod.field(s, "targetLetter");
                        if (columns != 7 || cells.size() != 21) bad.add(where + columns + " columns, " + cells.size() + " cells");
                        if (!LETTERS.contains(letter)) bad.add(where + "letter " + letter + " is not a real one");
                        letters.add(letter);
                        for (ItemStack st : cells) {
                            if (st.isEmpty()) bad.add(where + "empty slot");
                            else if (st.getHoverName().getString().toUpperCase().startsWith(letter)) count++;
                        }
                        if (count < 1 || count > 12) bad.add(where + count + " matches (real boards deal 1-12)");
                        count = solverCheck(s, count, bad, where);
                    }
                    case "SELECT" -> {
                        String color = ((Enum<?>) Mod.field(s, "targetColor")).name();
                        if (columns != 7 || cells.size() != 28) bad.add(where + columns + " columns, " + cells.size() + " cells");
                        if (!COLORS.contains(color.equals("LIGHT_GRAY") ? "SILVER" : color)) bad.add(where + "color " + color);
                        Map<String, Integer> families = new HashMap<>();
                        for (ItemStack st : cells) families.merge(st.getHoverName().getString(), 1, Integer::sum);
                        List<Integer> sizes = new ArrayList<>(families.values());
                        sizes.sort(null);
                        if (!sizes.equals(List.of(5, 5, 6, 6, 6))) bad.add(where + "families " + sizes + " (real boards deal 6/6/6/5/5)");
                        count = TermismStreamSafeCases.i(s, "remainingMatches");
                        if (count != 5 && count != 6) bad.add(where + count + " target items");
                        count = solverCheck(s, count, bad, where);
                    }
                    default -> {
                        int band = TermismStreamSafeCases.i(s, "melodyBandRows");
                        int magenta = TermismStreamSafeCases.i(s, "melodyMagentaColumn");
                        if (columns != 9 || cells.size() != 9 * (band + 2) || band < 3 || band > 4) {
                            bad.add(where + columns + " columns, " + cells.size() + " cells, " + band + " band rows");
                        }
                        if (magenta < 1 || magenta > 5) bad.add(where + "target column " + magenta);
                        for (int i = 0; i < cells.size(); i++) {
                            boolean m = id(cells.get(i)).equals("magenta_stained_glass_pane");
                            boolean want = i % 9 == magenta && (i / 9 == 0 || i / 9 == band + 1);
                            if (m != want) bad.add(where + "magenta marker at slot " + i);
                        }
                        count = magenta;
                    }
                }
                total += count;
                min = Math.min(min, count);
                max = Math.max(max, count);
            }
            if (bad.isEmpty()) {
                double mean = total / (double) BOARDS;
                if (type.equals("PANES") && (mean < 2.5 || mean > 4.0)) bad.add("mean green panes " + mean + " (real deal about 3.2)");
                if (type.equals("STARTS_WITH") && (mean < 4.0 || mean > 7.5)) bad.add("mean matches " + mean + " (real deal about 6)");
                if (type.equals("STARTS_WITH") && letters.size() < 12) bad.add("only " + letters.size() + " of the 15 letters came up in " + BOARDS);
                if (type.equals("SELECT") && (mean < 5.2 || mean > 5.8)) bad.add("mean target items " + mean + " (expect 5.6)");
                if (type.equals("RUBIX") && min < 2) bad.add("solved board");
                System.out.println("[termism-real-deal] " + type + " " + BOARDS + " boards, count min " + min + " max " + max + " mean " + total / (double) BOARDS);
            }
            return String.join("; ", bad);
        });
        if (!problems.isEmpty()) {
            throw new AssertionError(problems);
        }
    }

    /** The solver must highlight exactly the items the board counts, or the board can never be finished. */
    private static int solverCheck(Screen s, int expected, List<String> bad, String where) {
        int remaining = TermismStreamSafeCases.i(s, "remainingMatches");
        Map<?, ?> h = (Map<?, ?>) Mod.call(s, "highlights");
        if (h.size() != expected || remaining != expected) {
            bad.add(where + "board counts " + remaining + ", " + expected + " items match, solver highlights " + h.size());
        }
        return expected;
    }
}
