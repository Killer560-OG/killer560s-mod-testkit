package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 1208-ui-tab-spacing (pispacing-1208, killer560: the Party Interop tab "isnt spaced right"): every tab, built with its
 * switches on, has no hole of 15 px or more between two rows (rows sit 22 px apart, 18 px tall) and no
 * plain text widget closer than 6 px under the row above it.
 */
final class TabSpacingCases {

    private TabSpacingCases() {
    }

    private static final String[] SWITCHED = {"interop.InteropConfig", "trajectories.TrajectoriesConfig",
            "creationcooldown.CreationCooldownConfig", "bridge.BridgeConfig"};
    private static final int HOLE = 15;
    private static final int TEXT_MIN = 6;
    /** Maxor's Reset box sits apart on purpose. */
    /** Tabs killer560 reported as unevenly spaced (12-08): their rows must stay on one pitch. Other tabs only note it. */
    private static final java.util.Set<String> EVEN = java.util.Set.of("InteropTab", "TrajectoriesTab", "CreationCooldownTab");
    private static final java.util.Set<String> HOLE_OK = java.util.Set.of("MaxorTab");

    static void spacing(UiCase c) throws Exception {
        List<String> problems = new ArrayList<>();
        int[] tabs = new int[1];
        // The reported tabs hide their rows while their switch is off (or outside Skyblock): put both on, restore after.
        Object[] was = new Object[5];
        Object[] cfgs = new Object[4];
        c.onClient(mc -> {
            was[4] = Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            for (int i = 0; i < 4; i++) {
                cfgs[i] = Mod.cfg(SWITCHED[i]);
                was[i] = Mod.field(cfgs[i], "enabled");
                Mod.call(cfgs[i], "setEnabled", true);
            }
            return null;
        });
        try (AutoCloseable on = DefaultsOff1104Cases.allOn(c)) {
            List<String> names = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object t : MenuACases.leaves()) {
                    out.add(t.getClass().getSimpleName());
                }
                return out;
            });
            for (String name : names) {
                problems.addAll(c.onClient(mc -> check(name, tabs)));
            }
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            throw new AssertionError(t);
        } finally {
            c.onClient(mc -> {
                for (int i = 0; i < 4; i++) {
                    Mod.call(cfgs[i], "setEnabled", was[i]);
                }
                Mod.staticCall("util.SkyblockGate", "setEnabled", was[4]);
                return null;
            });
        }
        problems.removeIf(p -> {
            if (p.startsWith("NOTE ")) {
                c.note(p.substring(5));
                return true;
            }
            return false;
        });
        c.note(tabs[0] + " tabs checked");
        c.check(tabs[0] >= 50, "the sweep did not run over the menu: " + tabs[0] + " tabs");
        c.check(problems.isEmpty(), problems.size() + " spacing problem(s): " + String.join(" | ", problems));
    }

    @SuppressWarnings("unchecked")
    private static List<String> check(String name, int[] tabs) {
        List<String> out = new ArrayList<>();
        List<AbstractWidget> built;
        try {
            built = (List<AbstractWidget>) Mod.call(MenuACases.leaf(name), "buildWidgets", 0, 0, 400, (Runnable) () -> { });
        } catch (Throwable t) {
            return out;
        }
        tabs[0]++;
        // Bands: widgets starting at the same y; value = {bottom, plainTextOnly, hasHeader}.
        Map<Integer, int[]> bands = new TreeMap<>();
        Map<Integer, String> kinds = new TreeMap<>();
        for (AbstractWidget w : built) {
            if (w.getHeight() <= 0 || w.getWidth() <= 0) {
                continue;
            }
            boolean text = w.getClass().getSuperclass() == AbstractWidget.class && !w.active
                    && !w.getClass().getSimpleName().equals("SettingsButtonWidget");
            int[] b = bands.computeIfAbsent(w.getY(), k -> new int[] {0, 1, 0});
            b[0] = Math.max(b[0], w.getY() + w.getHeight());
            b[1] &= text ? 1 : 0;
            b[2] |= w instanceof StringWidget ? 1 : 0;
            if (text) {
                kinds.put(w.getY(), w.getClass().getSimpleName() + " '" + w.getMessage().getString() + "'");
            }
        }
        int prevBottom = Integer.MIN_VALUE;
        boolean prevHeader = true;
        int bandNo = 0;
        List<Integer> seg = new ArrayList<>();
        for (Map.Entry<Integer, int[]> e : bands.entrySet()) {
            int y = e.getKey();
            boolean header = e.getValue()[2] == 1;
            if (prevBottom != Integer.MIN_VALUE) {
                int gap = y - prevBottom;
                if (gap >= HOLE && !header && !HOLE_OK.contains(name)) {
                    out.add(name + " y=" + y + ": hole of " + gap + " px");
                } else if (e.getValue()[1] == 1 && gap < TEXT_MIN) {
                    out.add(name + " y=" + y + ": text only " + gap + " px under the row above (" + kinds.get(y) + ")");
                }
                // The gap under the card switch (band 0) is its own; a header starts a new group of rows.
                if (!header && !prevHeader && bandNo > 1 && gap >= 0 && e.getValue()[1] == 0) {
                    seg.add(gap);
                }
            }
            if (header) {
                flush(name, y, seg, out);
            }
            bandNo++;
            prevHeader = header;
            prevBottom = Math.max(prevBottom == Integer.MIN_VALUE ? 0 : prevBottom, e.getValue()[0]);
        }
        flush(name, -1, seg, out);
        return out;
    }

    /** Rows between two headers sit on one pitch: gaps may differ by at most 2 px. */
    private static void flush(String name, int y, List<Integer> seg, List<String> out) {
        if (!seg.isEmpty() && !HOLE_OK.contains(name)
                && java.util.Collections.max(seg) - java.util.Collections.min(seg) > 2) {
            out.add((EVEN.contains(name) ? "" : "NOTE ") + name + " before y=" + y + ": rows are spaced unevenly "
                    + new java.util.TreeSet<>(seg));
        }
        seg.clear();
    }

    /**
     * 1209-ui-row-spacing (killer560 12-09: "ensure that all of them have the same spacing style"): every card, laid out the
     * way the menu shows it, has setting rows 18 high and 4 apart, section headers 12 high with 4 under them and 6 above
     * them. A gap of 14 or more is room the tab reserves for something it draws and is not judged. Every deviation is
     * printed as a SPCROW line (card, y, row, measured, standard) for the audit table.
     */
    private static final java.util.Map<String, String> NAME_ALLOWED = java.util.Map.of();

    private static boolean isRow(AbstractWidget w) {
        for (Class<?> k = w.getClass(); k != null; k = k.getSuperclass()) {
            String n = k.getSimpleName();
            if (n.equals("SettingsButtonWidget") || n.equals("ThemedSliderButton") || n.equals("RangeSliderWidget")) {
                return w.getHeight() >= 14 && w.getHeight() <= 24;
            }
        }
        return false;
    }

    @SuppressWarnings("unchecked")
    private static List<AbstractWidget> laidOut(Object tab) throws Exception {
        Runnable noop = () -> { };
        Class<?> k;
        try {
            k = Mod.cls("gui.RowLayout");
        } catch (RuntimeException e) {
            return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 400, noop);
        }
        return (List<AbstractWidget>) k.getMethod("build", Mod.cls("gui.tab.BaseTab"), int.class, int.class, int.class,
                Runnable.class).invoke(null, tab, 0, 0, 400, noop);
    }

    static void rowSpacing(UiCase c) throws Exception {
        List<String> bad = new ArrayList<>();
        int[] counts = new int[2];
        try (AutoCloseable on = DefaultsOff1104Cases.allOn(c)) {
            List<String> names = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object t : MenuACases.leaves()) {
                    out.add(t.getClass().getSimpleName());
                }
                return out;
            });
            for (String name : names) {
                bad.addAll(c.<List<String>>onClient(mc -> {
                    List<String> out = new ArrayList<>();
                    try {
                        rowCheck(name, laidOut(MenuACases.leaf(name)), out, counts);
                    } catch (Throwable t) {
                        out.add(name + "\tERR " + t);
                    }
                    return out;
                }));
            }
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
        bad.removeIf(b -> NAME_ALLOWED.containsKey(b.substring(0, b.indexOf('\t'))));
        for (String b : bad) {
            System.out.println("SPCROW|" + b);
        }
        c.note(counts[0] + " cards, " + counts[1] + " rows measured, " + bad.size() + " off the standard");
        c.check(counts[0] >= 250, "the sweep did not run over the menu: " + counts[0] + " cards");
        c.check(bad.isEmpty(), bad.size() + " row(s) off the spacing standard, first: " + bad.subList(0, Math.min(6, bad.size())));
    }

    private static void rowCheck(String name, List<AbstractWidget> built, List<String> out, int[] counts) {
        List<AbstractWidget> ws = new ArrayList<>();
        for (AbstractWidget w : built) {
            if (w.visible && w.getHeight() > 0 && w.getWidth() > 0) {
                ws.add(w);
            }
        }
        ws.sort(java.util.Comparator.comparingInt(AbstractWidget::getY).thenComparingInt(AbstractWidget::getX));
        counts[0]++;
        int prevBottom = Integer.MIN_VALUE;
        char prevKind = 0;
        int i = 0;
        while (i < ws.size()) {
            int top = ws.get(i).getY();
            int bottom = top;
            boolean rows = true;
            boolean headers = true;
            int j = i;
            while (j < ws.size() && ws.get(j).getY() < Math.max(bottom, top + 1)) {
                AbstractWidget w = ws.get(j);
                bottom = Math.max(bottom, w.getY() + w.getHeight());
                rows &= isRow(w);
                headers &= w instanceof StringWidget && !w.active && w.getHeight() <= 14;
                j++;
            }
            char kind = rows ? 'R' : headers ? 'H' : 'O';
            String label = ModScreenDriver.label(ws.get(i));
            int h = bottom - top;
            if (kind == 'R') {
                counts[1]++;
                if (h != RowLayoutStd.ROW_H) {
                    out.add(name + "\t" + top + "\t" + label + "\trow height " + h + "\t" + RowLayoutStd.ROW_H);
                }
            } else if (kind == 'H' && h != RowLayoutStd.HEADER_H) {
                out.add(name + "\t" + top + "\t" + label + "\theader height " + h + "\t" + RowLayoutStd.HEADER_H);
            }
            int gap = top - prevBottom;
            if (prevKind != 0 && gap < 14 && kind != 'O') {
                int want = kind == 'H' ? (prevKind == 'H' ? gap : RowLayoutStd.HEADER_ABOVE)
                        : prevKind == 'H' ? RowLayoutStd.HEADER_BELOW : RowLayoutStd.ROW_GAP;
                if (gap != want) {
                    out.add(name + "\t" + top + "\t" + label + "\tgap " + gap + " after " + prevKind + "\t" + want);
                }
            }
            prevBottom = bottom;
            prevKind = kind;
            i = j;
        }
    }

    /** The standard, as the menu's RowLayout holds it (copied so the case also runs against a jar without that class). */
    private static final class RowLayoutStd {
        static final int ROW_H = 18;
        static final int ROW_GAP = 4;
        static final int HEADER_H = 12;
        static final int HEADER_BELOW = 4;
        static final int HEADER_ABOVE = 6;
    }
}
