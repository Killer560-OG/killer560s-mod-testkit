package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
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
     * way the menu shows it, has setting rows 18 high (two-line sliders 28) and 4 apart, section headers 12 high with 4 under them and 6 above
     * them. A gap of 14 or more is room the tab reserves for something it draws and is not judged. Every deviation is
     * printed as a SPCROW line (card, y, row, measured, standard) for the audit table.
     */
    private static final java.util.Map<String, String> NAME_ALLOWED = java.util.Map.of();

    private static boolean isRow(AbstractWidget w) {
        for (Class<?> k = w.getClass(); k != null; k = k.getSuperclass()) {
            String n = k.getSimpleName();
            if (n.equals("SettingsButtonWidget") || n.equals("ThemedSliderButton") || n.equals("RangeSliderWidget")) {
                return w.getHeight() >= 14 && w.getHeight() <= RowLayoutStd.SLIDER_H;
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
        } catch (AssertionError e) {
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
                // a two-handled slider is always two lines; a plain one only where its label leaves no room for the track
                boolean range = false;
                boolean slider = false;
                for (int n = i; n < j; n++) {
                    String sup = String.valueOf(ws.get(n).getClass().getSuperclass().getSimpleName());
                    range |= sup.equals("RangeSliderWidget");
                    slider |= sup.equals("ThemedSliderButton");
                }
                int want = range ? RowLayoutStd.SLIDER_H : RowLayoutStd.ROW_H;
                if (h != want && !(slider && h == RowLayoutStd.SLIDER_H)) {
                    out.add(name + "\t" + top + "\t" + label + "\trow height " + h + "\t" + want);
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

    /**
     * 1210-ui-multimode-blocks (killer560 12-10: "I turn on TriggerBot, but then the settings aren't by it. And like that
     * bar for the TriggerBot delay is way too smashed up"): on the cards with several modes, each mode is a header, its
     * switch, then its settings, before the next mode's header; a two-handled slider row is 28 high; nothing overlaps at
     * GUI 2, 3 and 4. Screenshots are taken before anything is judged. Cheat jar only.
     */
    static void multiModeBlocks(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.note("legit jar: these cards are cheat only");
            return;
        }
        String[][] switches = {{"arrowalign.ArrowAlignConfig", "TriggerBotEnabled", "getTriggerBotRaw"},
                {"arrowalign.ArrowAlignConfig", "AuraEnabled", "getAuraRaw"},
                {"bloodcamp.BloodCampConfig", "TriggerBotEnabled", "getTriggerBotRaw"},
                {"bloodcamp.BloodCampConfig", "AuraEnabled", "getAuraRaw"}};
        boolean[] was = new boolean[switches.length];
        int[] window = HudEditorCases.windowSize(c);
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = c.onClient(mc -> (Boolean) Mod.call(hud, "isAutoScale"));
        List<String> bad = new ArrayList<>();
        try {
            c.onClient(mc -> {
                // Auto Scale off, so each GUI scale really lays the menu out differently (4 stacks the narrow drawer)
                Mod.call(hud, "setAutoScale", false);
                for (int i = 0; i < switches.length; i++) {
                    Object cfg = Mod.cfg(switches[i][0]);
                    was[i] = (Boolean) Mod.call(cfg, switches[i][2]);
                    // Blood Camp's two setters switch each other off, so only its Aura (set last) stays on
                    Mod.call(cfg, "set" + switches[i][1], true);
                }
                return null;
            });
            for (int gui : new int[]{2, 3, 4}) {
                HudEditorCases.setWindow(c, 1920, 1080, gui);
                for (String tab : new String[]{"AutoArrowAlignTab", "AutoBloodCampTab", "AutoTerminalTab", "AutoI4Tab"}) {
                    net.minecraft.client.gui.screens.Screen s = c.onClient(mc -> {
                        try {
                            net.minecraft.client.gui.screens.Screen m = MenuACases.open(mc);
                            Mod.call(m, "selectCategory", "Dungeons");
                            Mod.call(m, "openFeature", MenuACases.leaf(tab));
                            return m;
                        } catch (Exception e) {
                            throw new AssertionError(e);
                        }
                    });
                    c.ticks(8);
                    c.note("shot: " + MenuACases.shot(c, s, tab + "-gui" + gui, tab));
                    bad.addAll(c.<List<String>>onClient(mc -> blocks(tab, gui, MenuACases.paneRows(s))));
                }
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                for (int i = 0; i < switches.length; i++) {
                    Mod.call(Mod.cfg(switches[i][0]), "set" + switches[i][1], was[i]);
                }
                Mod.call(hud, "setAutoScale", oldAuto);
                mc.options.guiScale().set(oldGui);
                return null;
            });
            HudEditorCases.setWindow(c, window[0], window[1], oldGui);
        }
        c.check(bad.isEmpty(), bad.size() + " problem(s): " + String.join(" | ", bad));
    }

    private static List<String> blocks(String tab, int gui, List<AbstractWidget> rows) {
        List<AbstractWidget> ws = new ArrayList<>();
        for (AbstractWidget w : rows) {
            if (w.visible && w.getHeight() > 0 && w.getWidth() > 0) {
                ws.add(w);
            }
        }
        ws.sort(java.util.Comparator.comparingInt(AbstractWidget::getY).thenComparingInt(AbstractWidget::getX));
        List<String> out = new ArrayList<>();
        String at = tab + " gui" + gui + ": ";
        List<String> seq = new ArrayList<>();
        for (int i = 0; i < ws.size(); i++) {
            AbstractWidget a = ws.get(i);
            seq.add((a instanceof StringWidget ? "#" : "") + ModScreenDriver.label(a));
            if (a.getClass().getSuperclass() != null && a.getClass().getSuperclass().getSimpleName().equals("RangeSliderWidget")
                    && a.getHeight() < 28) {
                out.add(at + "range slider '" + ModScreenDriver.label(a) + "' is " + a.getHeight() + " high");
            }
            for (int j = i + 1; j < ws.size(); j++) {
                AbstractWidget b = ws.get(j);
                // the OFF banner draws its Turn on button on itself
                if (!ModScreenDriver.label(a).equals("Turn on") && !ModScreenDriver.label(b).equals("Turn on")
                        && a.getX() < b.getX() + b.getWidth() && b.getX() < a.getX() + a.getWidth()
                        && a.getY() < b.getY() + b.getHeight() && b.getY() < a.getY() + a.getHeight()) {
                    out.add(at + "'" + ModScreenDriver.label(a) + "' overlaps '" + ModScreenDriver.label(b) + "'");
                }
            }
        }
        String[] modes = switch (tab) {
            case "AutoArrowAlignTab", "AutoBloodCampTab" -> new String[]{"Trigger Bot", "Aura"};
            case "AutoTerminalTab" -> new String[]{"Auto Terminals", "Hover Terminals", "Queue Terms"};
            default -> new String[]{"Auto i4", "I4 Leap"};
        };
        if (tab.equals("AutoTerminalTab") || tab.equals("AutoI4Tab")) {
            // The first block is named like its card: the card's title is its header, so the panel does not repeat it.
            for (int i = 0; i < seq.size(); i++) {
                if (seq.get(i).startsWith(modes[0])) {
                    seq.add(i, "#" + modes[0]);
                    break;
                }
            }
        }
        int last = -1;
        for (String mode : modes) {
            int h = seq.indexOf("#" + mode);
            if (h < 0 || h <= last || h + 1 >= seq.size() || !seq.get(h + 1).startsWith(mode)) {
                out.add(at + "no block '" + mode + "' (header then its switch, in order): " + seq);
                break;
            }
            last = h;
        }
        if (tab.equals("AutoArrowAlignTab")) {
            int aura = seq.indexOf("#Aura");
            for (int i = 0; i < seq.size(); i++) {
                String l = seq.get(i);
                boolean trigger = l.contains("Trigger Bot");
                boolean auraRow = l.startsWith("Aura ") || l.startsWith("Turn And Click");
                if (aura >= 0 && ((trigger && i > aura) || (auraRow && i < aura))) {
                    out.add(at + "'" + l + "' is in the other mode's block");
                }
            }
            // each mode has its own Leave Last Arrow
            for (int from : new int[]{0, Math.max(0, aura)}) {
                List<String> block = from == 0 ? seq.subList(0, Math.max(0, aura)) : seq.subList(from, seq.size());
                if (block.stream().filter(l -> l.startsWith("Leave Last Arrow")).count() != 1) {
                    out.add(at + "each block needs one 'Leave Last Arrow': " + seq);
                }
            }
        }
        return out;
    }

    /** The standard, as the menu's RowLayout holds it (copied so the case also runs against a jar without that class). */
    private static final class RowLayoutStd {
        static final int ROW_H = 18;
        static final int SLIDER_H = 28;
        static final int ROW_GAP = 4;
        static final int HEADER_H = 12;
        static final int HEADER_BELOW = 4;
        static final int HEADER_ABOVE = 6;
    }
}
