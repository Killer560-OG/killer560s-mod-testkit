package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Auto Terminals' Stream Safe in Termism (mod termismss-1102; killer560 2026-11-02: "auto terms stream safe doesnt show in
 * termism"). Termism's practice screen is a plain Screen, not a container: it had its own auto-click loop on the Min/Max
 * delays and Fake Cursor drew only over container screens, so the cursor never showed there.
 * <ul>
 *   <li>1102-menu-termism-ss-*, one per terminal type (cheat): Auto Terminals + Stream Safe + Custom GUI on, a
 *       TermismPracticeScreen opened and played to solved. The cursor drew frames, started at the window center, made
 *       moves, and every click was taken with the drawn cursor inside the drawn cell it clicked (the cell's center worked
 *       out here from the screen's own grid origin and the Highlight Scale); no click before the opening settle; the
 *       click count is exactly what the board needed (wrong clicks are no-ops in Termism, so an extra one shows here).
 *       Melody plays four boards under Skip Mode EDGES + Lookahead 2 (his config) and two under ALL: EDGES queues a
 *       burst only from a target on the first or last slot, ALL from every row before the last. A Stream Safe OFF
 *       control board per type solves with no cursor frames.</li>
 *   <li>1102-menu-termism-ss-legit: on a legit jar the same settings neither click nor draw anything in Termism.</li>
 * </ul>
 */
final class TermismStreamSafeCases {

    static final String CONFIG = TerminalCases.CONFIG;
    static final String CURSOR = "terminals.FakeCursor";
    static final String SCREEN = "termism.TermismPracticeScreen";

    private TermismStreamSafeCases() {
    }

    record Kind(String type, String auto) {
    }

    static final List<Kind> KINDS = List.of(new Kind("PANES", "AutoPanesEnabled"), new Kind("RUBIX", "AutoRubixEnabled"),
            new Kind("NUMBERS", "AutoNumbersEnabled"), new Kind("STARTS_WITH", "AutoStartsWithEnabled"),
            new Kind("SELECT", "AutoSelectEnabled"), new Kind("MELODY", "AutoMelodyEnabled"));

    static void register(Session s) {
        for (Kind k : KINDS) {
            MenuSuite.test(s, "1102-menu-termism-ss-" + k.type().toLowerCase().replace("_", ""), c -> streamSafe(c, k));
        }
        MenuSuite.test(s, "1102-menu-termism-ss-legit", TermismStreamSafeCases::legit);
        for (Kind k : List.of(KINDS.get(0), KINDS.get(2))) {
            MenuSuite.test(s, "1109-menu-termism-cursor-back-" + k.type().toLowerCase(), c -> cursorBack(c, k));
        }
    }

    static Screen open(Session c, String type) {
        return c.onClient(mc -> {
            try {
                Object t = Mod.enumValue("terminals.TerminalType", type);
                Screen s = (Screen) Mod.cls(SCREEN).getConstructor(Screen.class, Mod.cls("terminals.TerminalType")).newInstance(null, t);
                McCompat.setScreen(mc, s);
                return s;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot open Termism " + type, e);
            }
        });
    }

    static int i(Object target, String f) {
        return ((Number) Mod.field(target, f)).intValue();
    }

    /** What the board needs, read once it has drawn: Rubix the sum of its labels, Melody its rows, the rest the highlights. */
    static int needed(Screen s, String type) {
        if (type.equals("MELODY")) {
            return i(s, "melodyBandRows");
        }
        @SuppressWarnings("unchecked")
        Map<Integer, Object> h = (Map<Integer, Object>) Mod.field(s, "cachedHighlights");
        if (h == null) {
            return -1;
        }
        if (type.equals("NUMBERS")) {
            // Every cell of a fresh Numbers board is a red numbered pane (TermismPracticeScreen#generateNumbers).
            return ((List<?>) Mod.field(s, "cells")).size();
        }
        if (type.equals("RUBIX")) {
            int sum = 0;
            for (Object v : h.values()) {
                String label = (String) Mod.call(v, "label");
                sum += label == null ? 1 : Math.abs(Integer.parseInt(label.trim()));
            }
            return sum;
        }
        return h.size();
    }

    /** One board to solved. @return problems found ("" for none). */
    static String playOne(Session c, Kind k, boolean on, List<String> notes) {
        List<String> problems = new ArrayList<>();
        c.onClient(mc -> Mod.with(CONFIG, "AutoStreamSafe", on));
        Screen s = open(c, k.type());
        long openedMs = System.currentTimeMillis();
        c.ctx().waitTicks(2);
        int need = c.onClient(mc -> needed(s, k.type()));
        if (k.type().equals("STARTS_WITH") || k.type().equals("SELECT")) {
            // The solver must see every match the board counts, or the board can never be finished.
            int remaining = c.onClient(mc -> i(s, "remainingMatches"));
            if (remaining != need) {
                problems.add("the board counts " + remaining + " matches but the solver highlights " + need);
            }
        }
        double[] center = c.onClient(mc -> new double[]{mc.getWindow().getWidth() / 2.0, mc.getWindow().getHeight() / 2.0});
        boolean sawShowing = false;
        int ticks = 0;
        for (; ticks < 1200; ticks++) {
            if (c.onClient(mc -> (Boolean) Mod.field(s, "solved"))) {
                break;
            }
            if (c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "active"))) {
                sawShowing = true;
            }
            c.ctx().waitTicks(1);
        }
        boolean solved = c.onClient(mc -> (Boolean) Mod.field(s, "solved"));
        long solvedMs = c.onClient(mc -> ((Number) Mod.field(s, "solvedAtMs")).longValue() - ((Number) Mod.field(s, "startedAtMs")).longValue());
        int frames = c.onClient(mc -> (Integer) Mod.field(CURSOR, "frames"));
        int count = c.onClient(mc -> (Integer) Mod.field(CURSOR, "clickCount"));
        int moves = c.onClient(mc -> (Integer) Mod.field(CURSOR, "moves"));
        long firstClick = c.onClient(mc -> ((Number) Mod.field(CURSOR, "firstClickAfterOpenMs")).longValue());
        if (!solved) {
            problems.add((on ? "ON" : "OFF") + " board not solved in " + ticks + " ticks");
        }
        if (!on) {
            if (frames > 0 || sawShowing) {
                problems.add("OFF: the cursor drew " + frames + " frames with Stream Safe off");
            }
            notes.add(k.type() + " OFF solved " + solved + " in " + solvedMs + " ms");
            closeTo(c, s);
            return String.join("; ", problems);
        }
        if (!sawShowing || frames < 10) {
            problems.add("ON: cursor showing " + sawShowing + ", drew only " + frames + " frames");
        }
        float sx = c.onClient(mc -> (Float) Mod.field(CURSOR, "startX"));
        float sy = c.onClient(mc -> (Float) Mod.field(CURSOR, "startY"));
        if (Math.abs(sx - center[0]) > 1 || Math.abs(sy - center[1]) > 1) {
            problems.add("ON: cursor started at " + sx + "," + sy + ", not the window center");
        }
        if (moves < 1) {
            problems.add("ON: the cursor never moved");
        }
        // The configured delay (150 by default since d66751221; this read a fixed 300 until 11-26 and failed on origin).
        int delay = c.onClient(mc -> ((Number) Mod.get(CONFIG, "getFirstClickDelayMs")).intValue());
        if (firstClick >= 0 && firstClick < delay - 20) {
            problems.add("ON: first click " + firstClick + " ms after open, inside the " + delay + " ms First Click Delay");
        }
        if (count != need) {
            problems.add("ON: " + count + " clicks, the board needed " + need);
        }
        // Every click: the cursor inside the drawn cell of the slot it clicked, aimed at that cell's center.
        List<String> bad = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            int[] slots = (int[]) Mod.field(CURSOR, "CLICK_SLOT");
            float[] xs = (float[]) Mod.field(CURSOR, "CLICK_X");
            float[] ys = (float[]) Mod.field(CURSOR, "CLICK_Y");
            float[] txs = (float[]) Mod.field(CURSOR, "CLICK_TX");
            float[] tys = (float[]) Mod.field(CURSOR, "CLICK_TY");
            float[] halves = (float[]) Mod.field(CURSOR, "CLICK_HALF");
            // Termism is laid out on Auto Scale's canvas: its coordinates times the screen's factor are GUI units.
            double gui = mc.getWindow().getGuiScale() * ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).doubleValue();
            int ox = i(s, "gridOriginX");
            int oy = i(s, "gridOriginY");
            boolean custom = (Boolean) Mod.get(CONFIG, "isCustomGuiEnabled");
            float scale = custom ? ((Number) Mod.get(CONFIG, "getScale")).floatValue() : 1f;
            for (int n = 0; n < Math.min(count, slots.length); n++) {
                int slot = slots[n];
                double ex = (ox + ((slot % 9) * 18 + 8) * scale) * gui;
                double ey = (oy + ((slot / 9) * 18 + 8) * scale) * gui;
                double half = 8 * scale * gui;
                // The cell must be on the board as drawn: inside the screen's own panel, in window pixels.
                int[] b = (int[]) Mod.field(s, "themedBounds");
                if (ex < b[0] * gui || ey < b[1] * gui || ex > (b[0] + b[2]) * gui || ey > (b[1] + b[3]) * gui
                        || ex > mc.getWindow().getWidth() || ey > mc.getWindow().getHeight()) {
                    out.add(String.format("click %d slot %d: cell center (%.1f,%.1f) is off the drawn panel %s x %.2f",
                            n, slot, ex, ey, java.util.Arrays.toString(b), gui));
                }
                if (Math.hypot(txs[n] - ex, tys[n] - ey) > 1.5) {
                    out.add(String.format("click %d slot %d aimed (%.1f,%.1f), cell center (%.1f,%.1f)", n, slot, txs[n], tys[n], ex, ey));
                } else if (Math.abs(xs[n] - ex) > half + 0.6 || Math.abs(ys[n] - ey) > half + 0.6) {
                    out.add(String.format("click %d slot %d: cursor (%.1f,%.1f) outside the cell (%.1f,%.1f +-%.1f)", n, slot, xs[n], ys[n], ex, ey, half));
                }
                if (Math.abs(halves[n] - half) > 0.6) {
                    out.add("click " + n + ": half size " + halves[n] + " vs drawn " + half);
                }
            }
            return out;
        });
        problems.addAll(bad);
        if (k.type().equals("MELODY")) {
            notes.add(String.format("MELODY ON %d clicks (needed %d), edge live %d / bursts %d, middle live %d / bursts %d,"
                            + " burst clicks %d, dropped %d, %d frames, %d ms",
                    count, need, c.onClient(mc -> i(s, "probeEdgeLiveClicks")), c.onClient(mc -> i(s, "probeEdgeBursts")),
                    c.onClient(mc -> i(s, "probeMiddleLiveClicks")), c.onClient(mc -> i(s, "probeMiddleBursts")),
                    c.onClient(mc -> i(s, "probeBurstClicks")), c.onClient(mc -> i(s, "probeBurstsDropped")), frames, solvedMs));
        } else {
            notes.add(String.format("%s ON %d clicks (needed %d), %d moves, %d frames, first click %d ms, solved in %d ms",
                    k.type(), count, need, moves, frames, firstClick, solvedMs));
        }
        closeTo(c, s);
        return String.join("; ", problems);
    }

    /**
     * cheatbugs-1109 (killer560: "in termism if i have legit auto terms on then it doesnt reshow my mouse at the end"): after a
     * solved Termism board played by Auto Terminals with Stream Safe on, the drawn cursor is gone and the real pointer is not
     * hidden, with the screen still open (the player's hand is his again). Also samples the tick of every click: the gap from
     * click 1 to click 2 against the later gaps (Termism has no server, so any long gap here is the mod's own).
     */
    static void cursorBack(Session c, Kind k) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Terminals is cheat-only");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", true).set(CONFIG, k.auto(), true)
                    .set(CONFIG, "CustomGuiEnabled", true).set(CONFIG, "HoverTerminalsEnabled", false)
                    .set(CONFIG, "HoldToClickEnabled", false).set(CONFIG, "CursorReactionMs", 130).set(CONFIG, "FakeCursorSpeed", 100)
                    .set(CONFIG, "AutoClickMinDelayMs", 120).set(CONFIG, "AutoClickMaxDelayMs", 200).set(CONFIG, "AutoStreamSafe", true);
            List<String> gaps = new ArrayList<>();
            for (int run = 0; run < 3; run++) {
                Screen s = open(c, k.type());
                List<Integer> at = new ArrayList<>();
                int last = (Integer) c.onClient(mc -> Mod.field(CURSOR, "clickCount"));
                boolean showed = false;
                int t = 0;
                for (; t < 1200 && !c.onClient(mc -> (Boolean) Mod.field(s, "solved")); t++) {
                    int n = c.onClient(mc -> (Integer) Mod.field(CURSOR, "clickCount"));
                    for (; last < n; last++) {
                        at.add(t);
                    }
                    showed |= c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "active"));
                    c.ctx().waitTicks(1);
                }
                c.ctx().waitTicks(3);
                boolean open = c.onClient(mc -> McCompat.screen(mc) == s);
                boolean active = c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "active"));
                boolean hidden = c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "realPointerHidden"));
                c.note(k.type() + " run " + run + ": " + at.size() + " clicks at ticks " + at + ", cursor showed " + showed
                        + ", after solving: screen open " + open + ", cursor drawn " + active + ", real pointer hidden " + hidden);
                c.check(showed && at.size() >= 2, "the auto terms did not act (cursor showed " + showed + ", clicks " + at.size() + ")");
                c.check(!active, "the drawn cursor is still up after the board was solved");
                c.check(!hidden, "the real mouse pointer is still hidden after the board was solved");
                gaps.add(at.get(1) - at.get(0) + " (click 1 to 2) vs later max "
                        + java.util.stream.IntStream.range(2, at.size()).map(i -> at.get(i) - at.get(i - 1)).max().orElse(-1));
                closeTo(c, s);
            }
            c.note(k.type() + " gap ticks: " + gaps);
        } finally {
            MenuKit.reset(c);
        }
    }

    static void closeTo(Session c, Screen s) {
        c.onClient(mc -> {
            if (McCompat.screen(mc) == s) {
                McCompat.setScreen(mc, null);
            }
            return null;
        });
        c.ctx().waitTicks(3);
    }

    static void streamSafe(Session c, Kind k) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Terminals is cheat-only (1102-menu-termism-ss-legit covers legit)");
            return;
        }
        List<String> problems = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", true).set(CONFIG, k.auto(), true)
                    .set(CONFIG, "CustomGuiEnabled", true).set(CONFIG, "HoverTerminalsEnabled", false)
                    .set(CONFIG, "HoldToClickEnabled", false)
                    .set(CONFIG, "CursorMissChance", 15).set(CONFIG, "CursorOvershootChance", 25)
                    .set(CONFIG, "CursorReactionMs", 130).set(CONFIG, "FakeCursorSpeed", 100)
                    .set(CONFIG, "AutoClickMinDelayMs", 120).set(CONFIG, "AutoClickMaxDelayMs", 200)
                    .set(CONFIG, "MelodyLookaheadClicks", 2)
                    .set(CONFIG, "MelodySkipMode", Mod.enumValue(CONFIG + "$MelodySkipMode", "EDGES"))
                    .set(CONFIG, "AutoStreamSafe", true);
            boolean melody = k.type().equals("MELODY");
            String off = playOne(c, k, false, notes);
            if (!off.isEmpty()) {
                problems.add(off);
            }
            int onRuns = melody ? 4 : 3;
            int edgeLive = 0;
            int edgeBursts = 0;
            int middleBursts = 0;
            for (int run = 0; run < onRuns; run++) {
                String p = playOne(c, k, true, notes);
                if (!p.isEmpty()) {
                    problems.add("run " + run + ": " + p);
                }
                if (run == 0) {
                    String px = shot(c, k);
                    if (!px.isEmpty()) {
                        problems.add("pixels: " + px);
                    }
                }
            }
            String scaled = scaledPass(c, k, notes);
            if (!scaled.isEmpty()) {
                problems.add("scaled: " + scaled);
            }
            if (melody) {
                for (String n : notes) {
                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("edge live (\\d+) / bursts (\\d+), middle live (\\d+) / bursts (\\d+)").matcher(n);
                    if (m.find()) {
                        edgeLive += Integer.parseInt(m.group(1));
                        edgeBursts += Integer.parseInt(m.group(2));
                        middleBursts += Integer.parseInt(m.group(4));
                    }
                }
                if (middleBursts != 0) {
                    problems.add("EDGES: " + middleBursts + " burst(s) queued from a middle-slot target");
                }
                if (edgeBursts != edgeLive) {
                    problems.add("EDGES: " + edgeLive + " edge-slot live clicks before the last row but " + edgeBursts + " bursts");
                }
                // ALL: every proper click before the last row bursts, whatever the slot.
                c.onClient(mc -> Mod.with(CONFIG, "MelodySkipMode", Mod.enumValue(CONFIG + "$MelodySkipMode", "ALL")));
                int allLive = 0;
                int allBursts = 0;
                for (int run = 0; run < 2; run++) {
                    List<String> allNotes = new ArrayList<>();
                    String p = playOne(c, k, true, allNotes);
                    if (!p.isEmpty()) {
                        problems.add("ALL run " + run + ": " + p);
                    }
                    for (String n : allNotes) {
                        notes.add("ALL " + n);
                        java.util.regex.Matcher m = java.util.regex.Pattern.compile("edge live (\\d+) / bursts (\\d+), middle live (\\d+) / bursts (\\d+)").matcher(n);
                        if (m.find()) {
                            allLive += Integer.parseInt(m.group(1)) + Integer.parseInt(m.group(3));
                            allBursts += Integer.parseInt(m.group(2)) + Integer.parseInt(m.group(4));
                        }
                    }
                }
                if (allLive == 0 || allBursts != allLive) {
                    problems.add("ALL: " + allLive + " live clicks before the last row, " + allBursts + " bursts");
                }
            }
        } finally {
            MenuKit.reset(c);
        }
        c.note(String.join(" | ", notes) + (problems.isEmpty() ? "" : " | problems " + problems));
        c.check(problems.isEmpty(), "problems: " + problems);
    }

    /**
     * Screenshots of a Stream Safe board being played, and the pixels: around where the cursor is, the arrow's pure white
     * fill and black edge must be in the picture, and that spot must be on the board's panel. (The first version of the
     * fix drew the arrow at Auto Scale's factor times its place - off the board or off the window - while every probe
     * read fine.) @return problems, "" for none.
     */
    static String shot(Session c, Kind k) {
        List<String> problems = new ArrayList<>();
        Screen s = open(c, k.type());
        c.ctx().waitTicks(14);
        int seen = 0;
        int judged = 0;
        // The cursor shows only while Auto Terminals is driving the board (Melody idles between rows), so wait, bounded, for
        // it to be up instead of sampling three fixed moments (1102-menu-termism-ss-melody failed on 26.2, termfix-1104).
        for (int w = 0; w < 120 && !c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "active")); w++) {
            c.ctx().waitTicks(2);
        }
        // Up to 12 shots until 3 caught the cursor up: it hides between a board's clicks, and the scaled pass's three fixed
        // shots all fell in such gaps on 26.2 (ship3 gate: Rubix, 10 clicks over 4.9 s, "not found in any of 3").
        for (int n = 0; n < 12 && judged < 3; n++) {
            float[] at = c.onClient(mc -> new float[]{(Float) Mod.field(CURSOR, "curX"), (Float) Mod.field(CURSOR, "curY"),
                    (Boolean) Mod.staticCall(CURSOR, "active") ? 1f : 0f, mc.getWindow().getWidth(),
                    (float) (mc.getWindow().getGuiScale() * ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).doubleValue())});
            int[] b = c.onClient(mc -> ((int[]) Mod.field(s, "themedBounds")).clone());
            String name = c.name() + "-" + n;
            java.nio.file.Path p = c.ctx().takeScreenshot(dev.testkit.harness.Report.fileName(name));
            dev.testkit.harness.Report.screenshot(name, p);
            if (at[2] < 1f) {
                c.ctx().waitTicks(5);
                continue;
            }
            try {
                java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(p.toFile());
                double r = img.getWidth() / (double) at[3];
                int white = 0;
                int black = 0;
                // The arrow is 12x19 mask pixels from its tip; the cursor may move a little between the read and the frame.
                for (int y = (int) ((at[1] - 30) * r); y <= (int) ((at[1] + 60) * r); y++) {
                    for (int x = (int) ((at[0] - 30) * r); x <= (int) ((at[0] + 45) * r); x++) {
                        if (x < 0 || y < 0 || x >= img.getWidth() || y >= img.getHeight()) {
                            continue;
                        }
                        int rgb = img.getRGB(x, y) & 0xFFFFFF;
                        if (rgb == 0xFFFFFF) {
                            white++;
                        } else if (rgb == 0) {
                            black++;
                        }
                    }
                }
                boolean onPanel = at[0] >= b[0] * at[4] && at[1] >= b[1] * at[4] && at[0] <= (b[0] + b[2]) * at[4]
                        && at[1] <= (b[1] + b[3]) * at[4];
                System.out.println(String.format("[menu] %s: cursor at (%.0f, %.0f), panel %s x %.2f, on panel %s, arrow pixels white %d black %d",
                        name, at[0], at[1], java.util.Arrays.toString(b), at[4], onPanel, white, black));
                judged++;
                if (white >= 20 && black >= 20 && onPanel) {
                    seen++;
                }
            } catch (java.io.IOException e) {
                problems.add("screenshot " + name + " unreadable: " + e);
            }
            c.ctx().waitTicks(5);
        }
        if (seen == 0) {
            problems.add("the cursor arrow was not found on the board in any of " + judged + " screenshot(s) with it up");
        }
        for (int t = 0; t < 1200 && !c.onClient(mc -> (Boolean) Mod.field(s, "solved")); t++) {
            c.ctx().waitTicks(1);
        }
        closeTo(c, s);
        return String.join("; ", problems);
    }

    /**
     * One board and the pixel check again on a SCALED Termism: 1920x1080 at GUI scale 2 with Auto Scale on lays the screen
     * out at factor 1.125 (canvas units x 2.25 = window pixels). The default 854x480 window gives factor 1, where the
     * first fix's canvas-vs-GUI mix-up cannot show; this pass is the one that exercises mod ead35f86e. @return problems.
     */
    static String scaledPass(Session c, Kind k, List<String> notes) {
        List<String> problems = new ArrayList<>();
        Object hud = Mod.cfg("hud.HudConfig");
        boolean autoScale = (Boolean) Mod.call(hud, "isAutoScale");
        int[] window = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.guiScale().get()});
        try {
            c.ctx().runOnClient(mc -> Mod.call(hud, "setAutoScale", true));
            AuctionHouseCases.setWindow(c, 1920, 1080, 2);
            Screen probe = open(c, k.type());
            c.ctx().waitTicks(3);
            double[] g = c.onClient(mc -> new double[]{mc.getWindow().getGuiScale(),
                    ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", probe)).doubleValue()});
            closeTo(c, probe);
            if (Math.abs(g[1] - 1.0) < 0.01) {
                problems.add(String.format("Termism was not scaled (factor %.3f at GUI scale %.0f), the pass proves nothing", g[1], g[0]));
            }
            List<String> scaledNotes = new ArrayList<>();
            String p = playOne(c, k, true, scaledNotes);
            if (!p.isEmpty()) {
                problems.add(p);
            }
            String px = shot(c, k);
            if (!px.isEmpty()) {
                problems.add("pixels: " + px);
            }
            for (String n : scaledNotes) {
                notes.add(String.format("SCALED factor %.3f gui %.0f: %s", g[1], g[0], n));
            }
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(hud, "setAutoScale", autoScale));
            AuctionHouseCases.setWindow(c, window[0], window[1], window[2]);
        }
        return String.join("; ", problems);
    }

    static void legit(Session c) throws Exception {
        MenuKit.reset(c);
        if (MenuKit.cheat()) {
            c.note("cheat jar: the legit check runs on a legit jar");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CONFIG, "Enabled", true).set(CONFIG, "AutoTerminalsEnabled", true).set(CONFIG, "AutoPanesEnabled", true)
                    .set(CONFIG, "AutoMelodyEnabled", true).set(CONFIG, "CustomGuiEnabled", true).set(CONFIG, "AutoStreamSafe", true);
            List<String> rows = new ArrayList<>();
            for (String type : new String[]{"PANES", "MELODY"}) {
                Screen s = open(c, type);
                boolean showing = false;
                for (int t = 0; t < 100; t++) {
                    if (c.onClient(mc -> (Boolean) Mod.staticCall(CURSOR, "active"))) {
                        showing = true;
                    }
                    c.ctx().waitTicks(1);
                }
                boolean solved = c.onClient(mc -> (Boolean) Mod.field(s, "solved"));
                int frames = c.onClient(mc -> (Integer) Mod.field(CURSOR, "frames"));
                int clicks = c.onClient(mc -> (Integer) Mod.field(CURSOR, "clickCount"));
                rows.add(type + ": solved " + solved + ", cursor showing " + showing + ", frames " + frames + ", clicks " + clicks);
                c.check(!solved && !showing && frames == 0 && clicks == 0, "legit Termism acted: " + rows);
                closeTo(c, s);
            }
            c.note(String.join("; ", rows));
        } finally {
            MenuKit.reset(c);
        }
    }
}
