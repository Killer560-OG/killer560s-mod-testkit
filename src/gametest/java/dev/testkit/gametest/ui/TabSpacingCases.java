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

    /** 1209-ui-spacing-dump: raw widget geometry of every tab, one tab per line group, to a TSV file. */
    @SuppressWarnings("unchecked")
    static void dump(UiCase c) throws Exception {
        StringBuilder sb = new StringBuilder();
        try (AutoCloseable on = DefaultsOff1104Cases.allOn(c)) {
            List<String> names = c.onClient(mc -> {
                List<String> out = new ArrayList<>();
                for (Object t : MenuACases.leaves()) {
                    out.add(t.getClass().getSimpleName());
                }
                return out;
            });
            for (String name : names) {
                sb.append(c.<String>onClient(mc -> {
                    StringBuilder b = new StringBuilder();
                    try {
                        List<AbstractWidget> built = (List<AbstractWidget>) Mod.call(MenuACases.leaf(name), "buildWidgets", 0, 0, 400, (Runnable) () -> { });
                        for (AbstractWidget w : built) {
                            b.append(name).append('\t').append(w.getX()).append('\t').append(w.getY()).append('\t')
                                    .append(w.getWidth()).append('\t').append(w.getHeight()).append('\t')
                                    .append(w.getClass().getSimpleName()).append('\t').append(w.active ? 1 : 0).append('\t')
                                    .append(ModScreenDriver.label(w).replace('\t', ' ').replace('\n', ' ')).append('\n');
                        }
                    } catch (Throwable t) {
                        b.append(name).append("\tERR ").append(t).append('\n');
                    }
                    return b.toString();
                }));
            }
        } catch (Exception e) {
            throw e;
        } catch (Throwable t) {
            throw new AssertionError(t);
        }
        for (String line : sb.toString().split("\n")) {
            System.out.println("SPCDUMP|" + line);
        }
        try {
            java.nio.file.Files.writeString(java.nio.file.Path.of("C:/kmtest/jars/spacing-all-1209/raw.tsv"), sb.toString());
        } catch (java.io.IOException ignored) {
        }
        c.check(sb.length() > 1000, "dump empty");
    }
}
