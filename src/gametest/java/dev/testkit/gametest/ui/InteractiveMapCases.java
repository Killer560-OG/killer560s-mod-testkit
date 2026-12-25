package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import com.mojang.blaze3d.platform.Window;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 385: the Interactive Map screen's input and side panel (killer560 2026-10-05: "if i hold left click and drag around
 * it moves the map and it shouldnt", "See how cluttered that right side is, clean it up a bit", room labels "should
 * be the same and synced" with the Dungeon Map).
 *
 * <p>All through the real input layer (cursor moved and buttons held in WINDOW coordinates, so Auto Scale's mouse
 * transform is in the path) on a real {@code InteractiveMapScreen}, in a plain singleplayer world. Outside a dungeon
 * every map action answers with a chat line, which is the proof each click was actually dispatched:
 * <ul>
 *   <li>a LEFT drag across the map never changes zoom/pan, and its release still acts ("not in a dungeon");</li>
 *   <li>killer560 2026-10-14, "I should never be able to drag the map around inside of interactive map it should be
 *       fixed": a RIGHT drag (bound to Locked Door, as on his instance) and a MIDDLE drag (bound to Go + Secret) do not
 *       pan either, and their release acts as a click does; a right click runs Locked Door ("No locked doors found.");
 *       the legend has no Pan row; scroll does nothing and the legend has no Reset view row;
 *       the Controls header toggles the full list;</li>
 *   <li>the legend's text/swatch boxes never overlap each other, stay inside the legend panel and the screen, and
 *       the panel does not overlap the map - collapsed and expanded, at 854x480 GUI 2 and 1920x1080 GUI 3 with
 *       Auto Scale on and off;</li>
 *   <li>the Interactive Map has no Room Labels setting of its own any more (one field for both maps).</li>
 * </ul>
 */
final class InteractiveMapCases {

    private static final String SCREEN = "livemap.InteractiveMapScreen";
    private static final String CFG = "livemap.LiveMapConfig";
    private static final String NOT_IN_DUNGEON = "you are not in a dungeon";
    private static final String NO_LOCKED = "No locked doors found";

    private InteractiveMapCases() {
    }

    static void run(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        int oldStart = (Integer) Mod.call(cfg, "getStartKeyCode");
        int oldDoor = (Integer) Mod.call(cfg, "getLockedDoorKeyCode");
        int oldSecret = (Integer) Mod.call(cfg, "getGoSecretKeyCode");
        boolean oldExpanded = (Boolean) Mod.call(cfg, "isMapControlsExpanded");
        int[] oldWindow = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        try {
            // His binds (screenshot 2026-10-05): Start unset (= LMB), RMB Locked door, MMB Go + secret.
            c.onClient(mc -> {
                Mod.call(cfg, "setStartKeyCode", -1);
                Mod.call(cfg, "setLockedDoorKeyCode", (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 1));
                Mod.call(cfg, "setGoSecretKeyCode", (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 2));
                Mod.call(cfg, "setMapControlsExpanded", false);
                return null;
            });
            singleSetting(c, cfg);
            Screen screen = open(c);
            input(c, screen, cfg);
            layouts(c, cfg);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(cfg, "setStartKeyCode", oldStart);
                Mod.call(cfg, "setLockedDoorKeyCode", oldDoor);
                Mod.call(cfg, "setGoSecretKeyCode", oldSecret);
                Mod.call(cfg, "setMapControlsExpanded", oldExpanded);
                mc.options.guiScale().set(oldGui);
                return null;
            });
            c.ctx().getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            c.ticks(5);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    /** 1118: the "Open From HUD Click" option is gone (killer560, 2026-11-18). */
    static void hudClickGone(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        Path path = (Path) Mod.field(CFG, "CONFIG_PATH");
        byte[] before = java.nio.file.Files.exists(path) ? java.nio.file.Files.readAllBytes(path) : null;
        boolean wasOn = (Boolean) Mod.call(cfg, "isInteractiveMapEnabledRaw");
        try {
            Mod.call(cfg, "setInteractiveMapEnabled", true);
            Object tab = Mod.cls("gui.tab.InteractiveMapTab").getConstructor().newInstance();
            @SuppressWarnings("unchecked")
            List<net.minecraft.client.gui.components.AbstractWidget> ws = c.onClient(mc ->
                    (List<net.minecraft.client.gui.components.AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> { }));
            StringBuilder all = new StringBuilder();
            for (var w : ws) {
                all.append(net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString())).append('|');
            }
            String labels = all.toString().toLowerCase(Locale.ROOT);
            c.note("tab rows: " + labels);
            c.check(!labels.contains("hud click"), "the Interactive Map tab still has an Open From HUD Click row: " + labels);
            c.check(labels.contains("open key") && labels.contains("room labels"), "the other rows (Open Key, Room Labels) are missing: " + labels);
            for (var m : cfg.getClass().getDeclaredMethods()) {
                c.check(!m.getName().toLowerCase(Locale.ROOT).contains("hudclick"), "LiveMapConfig still has " + m.getName());
            }
            // an old file carrying the key loads cleanly and is not written back
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, "{\"interactiveMapEnabled\":true,\"openFromHudClick\":true}");
            Mod.staticCall(CFG, "load");
            Object loaded = Mod.cfg(CFG);
            c.check((Boolean) Mod.call(loaded, "isInteractiveMapEnabledRaw"), "old file did not load (interactiveMapEnabled lost)");
            Mod.call(loaded, "save");
            String written = java.nio.file.Files.readString(path);
            c.check(!written.contains("openFromHudClick"), "the old key is still written: " + written);
            // a click on the HUD map in chat opens nothing
            Object map = null;
            for (var e : (List<?>) Mod.staticCall("hud.HudElementRegistry", "all")) {
                if ("live_map".equals(Mod.call(e, "id"))) {
                    map = e;
                }
            }
            c.check(map != null, "no live_map HUD element found");
            if (map != null) {
                Object el = map;
                c.onClient(mc -> {
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.ChatScreen("", false));
                    return null;
                });
                c.ticks(5);
                // Position and scale read the window, so on the client thread; the cursor takes window pixels.
                double[] at = c.onClient(mc -> {
                    int[] pos = (int[]) Mod.staticCall("hud.HudElementRegistry", "resolvePosition", el);
                    var w = mc.getWindow();
                    return new double[]{(pos[0] + 5) * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                            (pos[1] + 5) * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
                });
                c.ctx().getInput().setCursorPos(at[0], at[1]);
                c.ticks(2);
                c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(0));
                c.ticks(5);
                String now = c.onClient(mc -> McCompat.screen(mc) == null ? "null" : McCompat.screen(mc).getClass().getName());
                c.note("screen after the click: " + now);
                c.check(!now.contains("InteractiveMapScreen"), "clicking the map HUD opened the Interactive Map: " + now);
            }
            // the other way in still works: the screen opens
            Screen s = open(c);
            c.check(s != null && s.getClass().getName().contains("InteractiveMapScreen"), "the Interactive Map screen did not open");
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            if (before == null) {
                java.nio.file.Files.deleteIfExists(path);
            } else {
                java.nio.file.Files.write(path, before);
            }
            Mod.staticCall(CFG, "load");
            Mod.call(Mod.cfg(CFG), "setInteractiveMapEnabled", wasOn);
        }
    }

    // ---- one Room Labels setting ------------------------------------------------------------------------------

    private static void singleSetting(UiCase c, Object cfg) {
        boolean stillHasCopy = false;
        for (var m : cfg.getClass().getDeclaredMethods()) {
            stillHasCopy |= m.getName().equals("getMapRoomLabels") || m.getName().equals("setMapRoomLabels");
        }
        c.note("LiveMapConfig has a separate Interactive Map Room Labels: " + stillHasCopy);
        if (stillHasCopy) {
            c.problem("LiveMapConfig still has getMapRoomLabels/setMapRoomLabels - the two maps' labels are not one setting");
        }
    }

    // ---- input ------------------------------------------------------------------------------------------------

    private static Screen open(UiCase c) {
        Screen s = c.onClient(mc -> {
            try {
                Screen screen = (Screen) Mod.cls(SCREEN).getConstructor(boolean.class).newInstance(false);
                McCompat.setScreen(mc, screen);
                return screen;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        c.ticks(5);
        return s;
    }

    private static float[] view(UiCase c, Screen s) {
        return c.onClient(mc -> new float[]{(Float) Mod.call(s, "ppu"), (Float) Mod.call(s, "originX"), (Float) Mod.call(s, "originY")});
    }

    private static String fmt(float[] v) {
        return String.format(Locale.ROOT, "scale %.3f origin %.1f,%.1f", v[0], v[1], v[2]);
    }

    /** Screen (layout) coordinates -> window coordinates, through the factor the screen was laid out with. */
    private static double[] toWindow(UiCase c, Screen s, double sx, double sy) {
        return c.onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            Window w = mc.getWindow();
            return new double[]{sx * f * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                    sy * f * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
        });
    }

    /** Holds {@code button} at (sx, sy), moves 6 steps to (sx+dx, sy) in screen units, releases. */
    private static void drag(UiCase c, Screen s, int button, double sx, double sy, double dx) {
        double[] a = toWindow(c, s, sx, sy);
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ticks(2);
        c.ctx().getInput().holdMouse(dev.testkit.compat.McKeys.mouse(button));
        c.ticks(2);
        for (int i = 1; i <= 6; i++) {
            double[] p = toWindow(c, s, sx + dx * i / 6.0, sy);
            c.ctx().getInput().setCursorPos(p[0], p[1]);
            c.ticks(1);
        }
        c.ctx().getInput().releaseMouse(dev.testkit.compat.McKeys.mouse(button));
        c.ticks(3);
    }

    private static void click(UiCase c, Screen s, int button, double sx, double sy) {
        double[] a = toWindow(c, s, sx, sy);
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ticks(2);
        c.ctx().getInput().pressMouse(dev.testkit.compat.McKeys.mouse(button));
        c.ticks(3);
    }

    private static boolean said(long mark, String what) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(what)) {
                return true;
            }
        }
        return false;
    }

    private static void input(UiCase c, Screen s, Object cfg) {
        int[] p = c.onClient(mc -> (int[]) Mod.call(s, "panel"));
        double cx = (p[0] + p[2]) / 2.0;
        double cy = (p[1] + p[3]) / 2.0;
        double dx = (p[2] - p[0]) / 4.0;
        c.note("map panel " + java.util.Arrays.toString(p) + ", drag " + dx + " screen units from its center");

        // LMB drag: no pan, and the release still dispatched as a Go press.
        float[] v0 = view(c, s);
        long m = LogTap.mark();
        drag(c, s, 0, cx, cy, dx);
        float[] v1 = view(c, s);
        boolean acted = said(m, NOT_IN_DUNGEON);
        c.note("LMB drag: " + fmt(v0) + " -> " + fmt(v1) + "; release dispatched a Go press: " + acted);
        if (v1[0] != v0[0] || v1[1] != v0[1] || v1[2] != v0[2]) {
            c.problem("a LEFT drag changed the view: " + fmt(v0) + " -> " + fmt(v1));
        }
        if (!acted) {
            c.problem("the left drag's release did not dispatch a Go press (no '" + NOT_IN_DUNGEON + "' line)");
        }

        // RMB click (bound to Locked Door): acts, no pan.
        m = LogTap.mark();
        click(c, s, 1, cx, cy);
        float[] v2 = view(c, s);
        boolean door = said(m, NO_LOCKED);
        c.note("RMB click: " + fmt(v2) + "; Locked Door ran: " + door);
        if (!door) {
            c.problem("a right click (bound to Locked Door) did not run it");
        }
        if (v2[1] != v1[1] || v2[2] != v1[2]) {
            c.problem("a right CLICK panned the view");
        }

        // RMB drag: no pan, and its release runs Locked Door like a click.
        m = LogTap.mark();
        drag(c, s, 1, cx, cy, dx);
        float[] v3 = view(c, s);
        boolean doorOnDrag = said(m, NO_LOCKED);
        c.note("RMB drag: " + fmt(v2) + " -> " + fmt(v3) + "; Locked Door ran on release: " + doorOnDrag);
        if (v3[0] != v2[0] || v3[1] != v2[1] || v3[2] != v2[2]) {
            c.problem("a RIGHT drag moved the map: " + fmt(v2) + " -> " + fmt(v3));
        }
        if (!doorOnDrag) {
            c.problem("a right drag's release did not run Locked Door - was the press seen at all?");
        }

        // MMB drag (bound to Go + Secret): no pan, its release acts.
        m = LogTap.mark();
        drag(c, s, 2, cx, cy, -dx);
        float[] v4 = view(c, s);
        boolean secretOnDrag = said(m, NOT_IN_DUNGEON);
        c.note("MMB drag: " + fmt(v3) + " -> " + fmt(v4) + "; Go + Secret ran on release: " + secretOnDrag);
        if (v4[0] != v3[0] || v4[1] != v3[1] || v4[2] != v3[2]) {
            c.problem("a MIDDLE drag moved the map: " + fmt(v3) + " -> " + fmt(v4));
        }
        if (!secretOnDrag) {
            c.problem("a middle drag's release did not run Go + Secret - was the press seen at all?");
        }

        // No Pan row in the legend.
        if (boxOf(c, s, "Pan") != null) {
            c.problem("the legend still lists a Pan control");
        }

        // Scroll changes nothing: the map is a fixed size, and the legend has no Reset view row.
        double[] at = toWindow(c, s, cx + dx / 2, cy);
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ticks(2);
        c.ctx().getInput().scroll(1);
        c.ticks(3);
        float[] vz = view(c, s);
        c.note("scroll up: " + fmt(v4) + " -> " + fmt(vz));
        if (vz[0] != v4[0] || vz[1] != v4[1] || vz[2] != v4[2]) {
            c.problem("scrolling changed the map's size or place: " + fmt(v4) + " -> " + fmt(vz));
        }
        if (boxOf(c, s, "Reset view") != null) {
            c.problem("the legend still lists a Reset view control");
        }

        // Controls header toggles the full list.
        int[] hdr = boxOf(c, s, "Controls");
        boolean before = (Boolean) Mod.call(cfg, "isMapControlsExpanded");
        if (hdr == null) {
            c.problem("no Controls header on the legend");
        } else {
            click(c, s, 0, (hdr[0] + hdr[2]) / 2.0, (hdr[1] + hdr[3]) / 2.0);
            boolean after = (Boolean) Mod.call(cfg, "isMapControlsExpanded");
            c.note("Controls header clicked: expanded " + before + " -> " + after);
            if (after == before) {
                c.problem("clicking the Controls header did not toggle it");
            }
        }
    }

    // ---- 1206: legend rows ------------------------------------------------------------------------------------

    /**
     * 1206-ui-imap-legend: the legend's Player header with the "You" icon row, the Controls rows in plain words that
     * follow a rebind while the screen is open, and the S+ Secrets value beside its label. A left click on the map
     * must be taken first (a dead screen would pass nothing).
     */
    static void legend(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        int oldStart = (Integer) Mod.call(cfg, "getStartKeyCode");
        int oldDoor = (Integer) Mod.call(cfg, "getLockedDoorKeyCode");
        int oldSecret = (Integer) Mod.call(cfg, "getGoSecretKeyCode");
        boolean oldExpanded = (Boolean) Mod.call(cfg, "isMapControlsExpanded");
        boolean oldDouble = (Boolean) Mod.call(cfg, "isMapDoublePressStartNode");
        boolean oldExtra = (Boolean) Mod.call(cfg, "isShowExtraInfo");
        Class<?> score = Mod.cls("scorecalc.ScoreCalculatorFeature");
        java.lang.reflect.Field last = score.getDeclaredField("lastResult");
        java.lang.reflect.Field found = score.getDeclaredField("secretsFound");
        last.setAccessible(true);
        found.setAccessible(true);
        Object oldResult = last.get(null);
        int oldFound = found.getInt(null);
        boolean[] toggled = {false};
        try {
            c.onClient(mc -> {
                Mod.call(cfg, "setStartKeyCode", -1);
                Mod.call(cfg, "setLockedDoorKeyCode", (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 1));
                Mod.call(cfg, "setGoSecretKeyCode", (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 2));
                Mod.call(cfg, "setMapControlsExpanded", true);
                Mod.call(cfg, "setMapDoublePressStartNode", true);
                Mod.call(cfg, "setShowExtraInfo", true);
                return null;
            });
            Screen s = open(c);
            int[] p = c.onClient(mc -> (int[]) Mod.call(s, "panel"));
            long m = LogTap.mark();
            click(c, s, 0, (p[0] + p[2]) / 2.0, (p[1] + p[3]) / 2.0);
            c.check(said(m, NOT_IN_DUNGEON), "a left click on the map was not taken (no '" + NOT_IN_DUNGEON
                    + "' line): the screen is dead and the legend checks would prove nothing");

            int[] header = boxOf(c, s, "Player");
            int[] icon = boxOf(c, s, "swatch You");
            int[] you = boxOf(c, s, "You");
            c.note("Player header " + java.util.Arrays.toString(header) + ", You icon " + java.util.Arrays.toString(icon)
                    + ", You text " + java.util.Arrays.toString(you));
            c.check(header != null, "the legend has no Player header");
            c.check(icon != null && you != null, "the legend has no You row (icon " + (icon != null) + ", text "
                    + (you != null) + ")");
            if (header != null && icon != null && you != null) {
                c.check(icon[1] > header[1] && icon[1] - header[1] <= 14 && you[1] == icon[1] && you[0] > icon[2],
                        "the You row is not the row under the Player header: header " + java.util.Arrays.toString(header)
                                + ", icon " + java.util.Arrays.toString(icon) + ", text " + java.util.Arrays.toString(you));
            }

            row(c, s, "unset Go", "Go / r", "Left Click");
            row(c, s, "unset Go", "Start ", "Double Click");
            row(c, s, "middle button", "Go + s", "Middle Click");
            row(c, s, "right button", "Locked", "Right Click");
            // Rebinds while the screen stays open: the rows must follow.
            String g = (String) Mod.staticCall("util.KeyUtil", "keyName", 71);
            c.check(g != null && !g.isBlank(), "KeyUtil.keyName(71) gave no name");
            bind(c, cfg, "setStartKeyCode", 71);
            row(c, s, "Go on a key", "Go / r", g + " / Left");
            row(c, s, "Go on a key", "Start ", g + " twice");
            bind(c, cfg, "setStartKeyCode", (Integer) Mod.staticCall("util.KeyUtil", "codeForMouseButton", 3));
            row(c, s, "Go on mouse button 4", "Go / r", "Mouse 4");
            row(c, s, "Go on mouse button 4", "Start ", "Mouse 4 twice");
            bind(c, cfg, "setGoSecretKeyCode", -1);
            row(c, s, "Go + secret unset", "Go + s", "Not set");

            // S+ Secrets: with a run's estimate in, the value sits beside the label, not on a row of its own.
            Object result = score.getClassLoader().loadClass(score.getPackageName() + ".ScoreCalculator$Result")
                    .getDeclaredConstructors()[0].newInstance(250, 80, 70, 40, 30, 100, 0, 30, 40, 40, 37, "A");
            String summary = "";
            for (int i = 0; i < 10 && !summary.contains("more"); i++) {
                c.onClient(mc -> {
                    try {
                        if (!(Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")) {
                            Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                            toggled[0] = true;
                        }
                        last.set(null, result);
                        found.setInt(null, 3);
                    } catch (IllegalAccessException e) {
                        throw new AssertionError(e);
                    }
                    return null;
                });
                c.ticks(3);
                summary = c.onClient(mc -> (String) Mod.staticCall("scorecalc.ScoreCalculatorFeature", "secretsNeededSummary"));
            }
            String want = net.minecraft.ChatFormatting.stripFormatting(summary);
            c.check(want.contains("more"), "setup: no S+ estimate to show (summary '" + want + "')");
            List<String> texts = new ArrayList<>();
            List<int[]> b = boxes(c, s, texts);
            int[] label = null;
            int[] value = null;
            String labelText = null;
            for (int i = 0; i < b.size(); i++) {
                String t = net.minecraft.ChatFormatting.stripFormatting(texts.get(i));
                if (t.equals("S+") || t.equals("S+ Secrets")) {
                    label = b.get(i);
                    labelText = t;
                } else if (t.equals(want)) {
                    value = b.get(i);
                }
            }
            c.note("S+ row: label '" + labelText + "' " + java.util.Arrays.toString(label) + ", value '" + want + "' "
                    + java.util.Arrays.toString(value));
            c.check(label != null && value != null, "the legend has no S+ Secrets row with '" + want + "': " + texts);
            if (label != null && value != null) {
                c.check(label[1] == value[1] && value[0] > label[2], "the S+ secrets value is not beside its label: label '"
                        + labelText + "' " + java.util.Arrays.toString(label) + ", value " + java.util.Arrays.toString(value));
            }
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                try {
                    last.set(null, oldResult);
                    found.setInt(null, oldFound);
                } catch (IllegalAccessException e) {
                    throw new AssertionError(e);
                }
                if (toggled[0] && (Boolean) Mod.staticCall("secrets.DungeonState", "isInDungeon")) {
                    Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                }
                Mod.call(cfg, "setStartKeyCode", oldStart);
                Mod.call(cfg, "setLockedDoorKeyCode", oldDoor);
                Mod.call(cfg, "setGoSecretKeyCode", oldSecret);
                Mod.call(cfg, "setMapControlsExpanded", oldExpanded);
                Mod.call(cfg, "setMapDoublePressStartNode", oldDouble);
                Mod.call(cfg, "setShowExtraInfo", oldExtra);
                return null;
            });
        }
    }

    private static void bind(UiCase c, Object cfg, String setter, int code) {
        c.onClient(mc -> {
            Mod.call(cfg, setter, code);
            return null;
        });
        c.ticks(3);
    }

    /** The Controls row whose action starts with {@code action} must name its bind starting with {@code key}. */
    private static void row(UiCase c, Screen s, String when, String action, String key) {
        List<String> texts = new ArrayList<>();
        List<int[]> b = boxes(c, s, texts);
        String got = null;
        boolean seen = false;
        for (int i = 0; i < b.size(); i++) {
            if (!texts.get(i).startsWith(action)) {
                continue;
            }
            seen = true;
            for (int j = 0; j < b.size(); j++) {
                if (j != i && b.get(j)[1] == b.get(i)[1] && b.get(j)[0] < b.get(i)[0]) {
                    got = texts.get(j);
                }
            }
        }
        c.note(when + ": row '" + action + "..' reads '" + got + "'");
        c.check(seen, when + ": the legend has no '" + action + "..' row: " + texts);
        c.check(!seen || got != null && got.startsWith(key), when + ": the '" + action + "..' row reads '" + got
                + "', expected '" + key + "'");
    }

    @SuppressWarnings("unchecked")
    private static List<int[]> boxes(UiCase c, Screen s, List<String> texts) {
        List<String> raw = c.onClient(mc -> (List<String>) Mod.call(s, "legendTextBoxes"));
        List<int[]> out = new ArrayList<>();
        for (String r : raw) {
            String[] f = r.split("\\|");
            int n = f.length;
            texts.add(String.join("|", java.util.Arrays.copyOf(f, n - 4)));
            out.add(new int[]{Integer.parseInt(f[n - 4]), Integer.parseInt(f[n - 3]), Integer.parseInt(f[n - 2]),
                    Integer.parseInt(f[n - 1])});
        }
        return out;
    }

    private static int[] boxOf(UiCase c, Screen s, String text) {
        List<String> texts = new ArrayList<>();
        List<int[]> b = boxes(c, s, texts);
        for (int i = 0; i < b.size(); i++) {
            if (texts.get(i).equals(text)) {
                return b.get(i);
            }
        }
        return null;
    }

    // ---- layout at two window sizes ---------------------------------------------------------------------------

    private static void layouts(UiCase c, Object cfg) throws Exception {
        // {width, height, GUI scale, Auto Scale}: the default window, 1080p with Auto Scale, 1080p with it OFF (640x360).
        int[][] sizes = {{854, 480, 2, 1}, {1920, 1080, 3, 1}, {1920, 1080, 3, 0}};
        Object hud = Mod.cfg("hud.HudConfig");
        boolean oldAuto = (Boolean) Mod.call(hud, "isAutoScale");
        try {
            layoutsAt(c, cfg, hud, sizes);
        } finally {
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", oldAuto);
                return null;
            });
        }
    }

    private static void layoutsAt(UiCase c, Object cfg, Object hud, int[][] sizes) throws Exception {
        for (int[] sz : sizes) {
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", sz[3] == 1);
                return null;
            });
            c.ctx().getInput().resizeWindow(sz[0], sz[1]);
            c.ticks(3);
            c.onClient(mc -> {
                mc.options.guiScale().set(sz[2]);
                mc.resizeGui();
                return null;
            });
            c.ticks(3);
            for (boolean expanded : new boolean[]{false, true}) {
                c.onClient(mc -> {
                    Mod.call(cfg, "setMapControlsExpanded", expanded);
                    return null;
                });
                Screen s = open(c);
                String tag = sz[0] + "x" + sz[1] + (sz[3] == 1 ? "" : "-noautoscale")
                        + (expanded ? "-expanded" : "-collapsed");
                checkLayout(c, s, tag);
                Path shot = c.ctx().takeScreenshot(Report.fileName(c.name() + "-" + tag));
                Report.screenshot(c.name(), shot);
                c.note("screenshot " + shot);
            }
        }
    }

    /** No two legend boxes intersect; all inside the legend panel and the screen; the panel clear of the map. */
    static void checkLayout(UiCase c, Screen s, String tag) {
        List<String> texts = new ArrayList<>();
        List<int[]> b = boxes(c, s, texts);
        int[] legend = c.onClient(mc -> (int[]) Mod.call(s, "legendPanelRect"));
        int[] map = c.onClient(mc -> (int[]) Mod.call(s, "panel"));
        float f = c.onClient(mc -> ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue());
        c.note(String.format(Locale.ROOT, "%s: screen %dx%d (factor %.3f), legend %s, %d box(es): %s", tag, s.width,
                s.height, f, legend == null ? "none" : java.util.Arrays.toString(legend), b.size(), texts));
        if (legend == null || b.size() < 20) {
            c.problem(tag + ": the legend did not draw (" + b.size() + " boxes)");
            return;
        }
        for (int i = 0; i < b.size(); i++) {
            int[] x = b.get(i);
            if (x[0] < legend[0] || x[1] < legend[1] || x[2] > legend[2] || x[3] > legend[3]) {
                c.problem(tag + ": '" + texts.get(i) + "' " + java.util.Arrays.toString(x) + " is outside the legend "
                        + java.util.Arrays.toString(legend));
            }
            if (x[2] > s.width || x[3] > s.height) {
                c.problem(tag + ": '" + texts.get(i) + "' runs off the screen");
            }
            for (int j = i + 1; j < b.size(); j++) {
                int[] y = b.get(j);
                if (x[0] < y[2] && y[0] < x[2] && x[1] < y[3] && y[1] < x[3]) {
                    c.problem(tag + ": '" + texts.get(i) + "' " + java.util.Arrays.toString(x) + " overlaps '"
                            + texts.get(j) + "' " + java.util.Arrays.toString(y));
                }
            }
        }
        if (map[0] < legend[2] && legend[0] < map[2] && map[1] < legend[3] && legend[1] < map[3]) {
            c.problem(tag + ": the legend panel overlaps the map panel");
        }
    }
}
