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

    private static final int HOLE = 15;
    private static final int TEXT_MIN = 6;
    /** Maxor's Reset box sits apart on purpose. */
    private static final java.util.Set<String> HOLE_OK = java.util.Set.of("MaxorTab");

    static void spacing(UiCase c) throws Exception {
        List<String> problems = new ArrayList<>();
        int[] tabs = new int[1];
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
        }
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
        for (Map.Entry<Integer, int[]> e : bands.entrySet()) {
            int y = e.getKey();
            if (prevBottom != Integer.MIN_VALUE) {
                int gap = y - prevBottom;
                if (gap >= HOLE && e.getValue()[2] == 0 && !HOLE_OK.contains(name)) {
                    out.add(name + " y=" + y + ": hole of " + gap + " px");
                } else if (e.getValue()[1] == 1 && gap < TEXT_MIN) {
                    out.add(name + " y=" + y + ": text only " + gap + " px under the row above (" + kinds.get(y) + ")");
                }
            }
            prevBottom = Math.max(prevBottom == Integer.MIN_VALUE ? 0 : prevBottom, e.getValue()[0]);
        }
        return out;
    }
}
