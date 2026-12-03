package dev.testkit.gametest.menu;

import dev.testkit.compat.McKeys;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Hover Terminals and Hold To Click in Termism (mod hoverterms-sim-1202; killer560 12-02: "hover terms is not working in
 * termism"). Termism's practice screen is a plain Screen, so the real terminal's hover loop never ran there.
 * <ul>
 *   <li>1202-menu-termism-hover-&lt;type&gt;: Auto Terminals OFF, Hover Terminals ON, every type played to solved by moving the
 *       cursor to the cell the solver wants (pixel position only, no press), with Custom GUI on and off and Hover Delay 0
 *       and 200 ms. The board must solve (the feature acted), nothing may go on the wire (practice only), and with 200 ms
 *       the whole board takes at least (clicks - 1) x 200 ms (the delay is a least gap between clicks).</li>
 *   <li>1202-menu-termism-hover-order: Numbers, the cursor on a cell that is not next in order does nothing, then the right
 *       cell clicks.</li>
 *   <li>1202-menu-termism-hover-auto: Auto Terminals on for the type: hover stands down (its click counter does not move).</li>
 *   <li>1202-menu-termism-hold: Hold To Click: his press clicks one correct Panes cell, holding while moving to the others
 *       clicks them after the first delay.</li>
 * </ul>
 */
final class TermismHoverCases {

    private static final String CONFIG = TerminalCases.CONFIG;
    private static final String SCREEN = TermismStreamSafeCases.SCREEN;
    private static final String SOLVER = "terminals.TerminalSolverFeature";
    private static final String TYPES = "terminals.TerminalType";

    private TermismHoverCases() {
    }

    static void register(Session s) {
        for (TermismStreamSafeCases.Kind k : TermismStreamSafeCases.KINDS) {
            MenuSuite.test(s, "1202-menu-termism-hover-" + k.type().toLowerCase().replace("_", ""), c -> hover(c, k));
        }
        MenuSuite.test(s, "1202-menu-termism-hover-order", TermismHoverCases::order);
        MenuSuite.test(s, "1202-menu-termism-hover-auto", TermismHoverCases::autoWins);
        MenuSuite.test(s, "1202-menu-termism-hold", TermismHoverCases::hold);
    }

    /** Window pixels of a cell's center, as the screen draws it (Custom GUI scale and Auto Scale's canvas included). */
    static double[] cellPx(Session c, Screen s, int cell) {
        return c.onClient(mc -> {
            int columns = TermismStreamSafeCases.i(s, "columns");
            boolean custom = (Boolean) Mod.get(CONFIG, "isCustomGuiEnabled");
            float scale = custom ? ((Number) Mod.get(CONFIG, "getScale")).floatValue() : 1f;
            double gui = mc.getWindow().getGuiScale() * ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).doubleValue();
            double x = (TermismStreamSafeCases.i(s, "gridOriginX") + ((cell % columns) * 18 + 8) * scale) * gui;
            double y = (TermismStreamSafeCases.i(s, "gridOriginY") + ((cell / columns) * 18 + 8) * scale) * gui;
            return new double[]{x, y};
        });
    }

    static void point(Session c, Screen s, int cell) {
        double[] at = cellPx(c, s, cell);
        c.ctx().getInput().setCursorPos(at[0], at[1]);
    }

    /** The cell to point at now, by the mod's own click rule (Numbers' order, Rubix' direction), or -1. */
    @SuppressWarnings("unchecked")
    static int wanted(Session c, Screen s, String type) {
        return c.onClient(mc -> {
            if (type.equals("MELODY")) {
                return TermismStreamSafeCases.i(s, "melodyCurrentRow") * TermismStreamSafeCases.i(s, "columns")
                        + ((Number) Mod.field("terminals.TerminalLayouts", "MELODY_BUTTON_COLUMN")).intValue();
            }
            Map<Integer, Object> h = (Map<Integer, Object>) Mod.field(s, "cachedHighlights");
            if (h == null || h.isEmpty()) {
                return -1;
            }
            Object t = Mod.staticCall(SOLVER, "pickAutoClickTarget", Mod.enumValue(TYPES, type), h);
            return t == null ? -1 : ((Number) Mod.call(t, "slot")).intValue();
        });
    }

    static boolean solved(Session c, Screen s) {
        return c.onClient(mc -> (Boolean) Mod.field(s, "solved"));
    }

    static int hoverClicks(Session c, Screen s) {
        return c.onClient(mc -> ((Number) Mod.field(s, "hoverClicks")).intValue());
    }

    /** Wire packets that are container clicks since WireCapture.start. */
    static int wireClicks() {
        int n = 0;
        for (dev.testkit.harness.WireCapture.Sent p : dev.testkit.harness.WireCapture.snapshot()) {
            if (p.text().contains("ContainerClick")) {
                n++;
            }
        }
        return n;
    }

    static void setup(MenuKit.Cfg cfg, boolean custom, int delay) {
        cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", false).set(CONFIG, "HoldToClickEnabled", false)
                .set(CONFIG, "HoverTerminalsEnabled", true).set(CONFIG, "HoverMelodyEnabled", true)
                .set(CONFIG, "CustomGuiEnabled", custom).set(CONFIG, "HoverDelayMs", delay).set(CONFIG, "HoverJitterMs", 0);
    }

    static void hover(Session c, TermismStreamSafeCases.Kind k) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Hover Terminals is cheat-only");
            return;
        }
        dev.testkit.harness.WireCapture.describe = p -> p.getClass().getSimpleName();
        List<String> notes = new ArrayList<>();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            for (boolean custom : new boolean[]{true, false}) {
                for (int delay : new int[]{0, 200}) {
                    setup(cfg, custom, delay);
                    c.ctx().getInput().setCursorPos(2, 2);
                    dev.testkit.harness.WireCapture.start();
                    Screen s = TermismStreamSafeCases.open(c, k.type());
                    c.ctx().waitTicks(14);
                    int need = c.onClient(mc -> TermismStreamSafeCases.needed(s, k.type()));
                    c.check(!solved(c, s), k.type() + " custom=" + custom + ": solved before anything was hovered");
                    long t0 = System.currentTimeMillis();
                    int ticks = 0;
                    for (; ticks < 1200 && !solved(c, s); ticks++) {
                        int cell = wanted(c, s, k.type());
                        if (cell >= 0) {
                            point(c, s, cell);
                        }
                        c.ctx().waitTicks(1);
                    }
                    long ms = System.currentTimeMillis() - t0;
                    boolean done = solved(c, s);
                    int clicks = hoverClicks(c, s);
                    int wire = wireClicks();
                    dev.testkit.harness.WireCapture.stop();
                    String tag = k.type() + " custom=" + custom + " delay=" + delay;
                    c.check(done, tag + ": not solved by hovering in " + ticks + " ticks (cursor moved, no press)");
                    c.check(clicks >= 1, tag + ": the hover feature counted " + clicks + " clicks, the board was not solved by it");
                    c.check(wire == 0, tag + ": " + wire + " container click packets on the wire, Termism is practice only");
                    if (delay > 0 && !k.type().equals("MELODY") && need > 1) {
                        c.check(ms >= (long) (need - 1) * delay * 9 / 10,
                                tag + ": " + need + " clicks in " + ms + " ms, under (clicks - 1) x " + delay + " ms");
                    }
                    notes.add(tag + ": " + clicks + " clicks, " + ms + " ms");
                    TermismStreamSafeCases.closeTo(c, s);
                }
            }
        } finally {
            MenuKit.reset(c);
        }
        c.note(String.join(" | ", notes));
    }

    /** Numbers: a cell that is not next in order does nothing under the cursor; the next one clicks. */
    static void order(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Hover Terminals is cheat-only");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setup(cfg, true, 0);
            c.ctx().getInput().setCursorPos(2, 2);
            Screen s = TermismStreamSafeCases.open(c, "NUMBERS");
            c.ctx().waitTicks(14);
            int next = wanted(c, s, "NUMBERS");
            int cells = c.onClient(mc -> ((List<?>) Mod.field(s, "cells")).size());
            c.check(next >= 0 && cells > 1, "no Numbers board to test (next " + next + ", cells " + cells + ")");
            int wrong = (next + 1) % cells;
            point(c, s, wrong);
            c.ctx().waitTicks(10);
            c.check(hoverClicks(c, s) == 0, "hovering a cell that is not next in order clicked it");
            point(c, s, next);
            c.waitUntil("the next-in-order cell to click", mc -> hoverClicks(c, s) >= 1, 40);
        } finally {
            MenuKit.reset(c);
        }
    }

    /** Auto Terminals running for the type: Hover Terminals clicks nothing there. */
    static void autoWins(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Hover Terminals is cheat-only");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            setup(cfg, true, 0);
            cfg.set(CONFIG, "AutoTerminalsEnabled", true).set(CONFIG, "AutoPanesEnabled", true).set(CONFIG, "AutoStreamSafe", false);
            c.ctx().getInput().setCursorPos(2, 2);
            Screen s = TermismStreamSafeCases.open(c, "PANES");
            for (int i = 0; i < 400 && !solved(c, s); i++) {
                int cell = wanted(c, s, "PANES");
                if (cell >= 0) {
                    point(c, s, cell);
                }
                c.ctx().waitTicks(1);
            }
            c.check(solved(c, s), "Auto Terminals did not solve the board");
            c.check(hoverClicks(c, s) == 0, "Hover Terminals clicked " + hoverClicks(c, s) + " times while Auto Terminals played the type");
        } finally {
            MenuKit.reset(c);
        }
    }

    /** Hold To Click: his press clicks one cell; holding while moving over the other correct cells clicks them. */
    static void hold(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", false).set(CONFIG, "HoverTerminalsEnabled", false)
                    .set(CONFIG, "HoldToClickEnabled", true).set(CONFIG, "CustomGuiEnabled", true)
                    .set(CONFIG, "HoldToClickFirstDelayMs", 50).set(CONFIG, "HoldToClickRepeatMs", 50);
            c.ctx().getInput().setCursorPos(2, 2);
            dev.testkit.harness.WireCapture.describe = p -> p.getClass().getSimpleName();
            dev.testkit.harness.WireCapture.start();
            Screen s = TermismStreamSafeCases.open(c, "PANES");
            c.ctx().waitTicks(14);
            int first = wanted(c, s, "PANES");
            point(c, s, first);
            c.ctx().waitTicks(2);
            c.ctx().getInput().pressMouse(McKeys.mouse(0));
            String diag = "";
            try {
                c.ctx().waitTicks(2);
                for (int i = 0; i < 400 && !solved(c, s); i++) {
                    int cell = wanted(c, s, "PANES");
                    if (cell >= 0) {
                        point(c, s, cell);
                    }
                    c.ctx().waitTicks(1);
                }
                diag = "held repeats " + c.onClient(mc -> Mod.field(s, "holdClicks")) + ", leftDown " + c.onClient(mc -> Mod.field(s, "leftDown"))
                        + ", holdHeld " + c.onClient(mc -> Mod.field(s, "holdHeld")) + ", wanted " + wanted(c, s, "PANES") + ", pressed " + first;
            } finally {
                c.ctx().getInput().releaseMouse(McKeys.mouse(0));
            }
            int wire = wireClicks();
            dev.testkit.harness.WireCapture.stop();
            int repeats = c.onClient(mc -> ((Number) Mod.field(s, "holdClicks")).intValue());
            c.check(solved(c, s), "holding the button over the correct cells did not solve the board (" + diag + ")");
            c.check(repeats >= 1, "the held repeat clicked " + repeats + " cells (only his press did anything)");
            c.check(wire == 0, wire + " container click packets on the wire, Termism is practice only");
        } finally {
            MenuKit.reset(c);
        }
    }
}
