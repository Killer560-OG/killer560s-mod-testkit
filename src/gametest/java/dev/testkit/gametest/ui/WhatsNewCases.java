package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1111-ui-whatsnew (mod whatsnew-1111, restyled whatsstyle-1113). The Themed Main Menu holds its three sections with the
 * logo clear of the panel ({@link MainMenuSections}, screenshot). Its What's New button opens
 * whatsnew.WhatsNewScreen, which lists at least 1 update with its sections' lines; a click on a date chip, Older > and
 * &lt; Newer pick updates (Newer is off on the newest); the wheel scrolls a long update; the content box carries a solid
 * ring in the theme accent that stands apart from both the panel outside it and the well inside it (screenshot pixels);
 * Back returns to the title screen.
 *
 * <p>1222-ui-whatsnew-heading (mod wn-heading-cut-1222): a day's heading taken from one of its lines ends at a whole phrase,
 * and at every window size it is shown in full beside its date, with every line of the day below it.
 */
final class WhatsNewCases {

    static final String NAME = "1111-ui-whatsnew";
    static final String HEADING = "1222-ui-whatsnew-heading";
    /** GUI sizes for {@link #heading}: the smallest window there is, two scaled 1080p ones, and two that fit the whole panel. */
    private static final int[][] SIZES = {{320, 240}, {427, 240}, {480, 270}, {640, 360}, {960, 540}};
    private static final String MM = "mainmenu.MainMenuThemeConfig";

    private WhatsNewCases() {
    }

    private static AbstractWidget named(Screen s, String label) {
        for (AbstractWidget w : Screens.getWidgets(s)) {
            if (w.visible && w.getMessage() != null && w.getMessage().getString().equals(label)) {
                return w;
            }
        }
        return null;
    }

    private static boolean isWn(Screen s) {
        return s != null && s.getClass().getName().endsWith(".whatsnew.WhatsNewScreen");
    }

    private static boolean click(Screen s, double x, double y) {
        return s.mouseClicked(new MouseButtonEvent(x, y, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0)), false);
    }

    private static int i(Screen s, String f) {
        return (Integer) Mod.field(s, f);
    }

    /** How far the open update scrolls, once a frame has drawn it. */
    private static int maxScroll(net.minecraft.client.Minecraft mc, Screen s) {
        Frames.extract(mc, s, -1, -1);
        Object page = Mod.field(s, "page");
        return Math.max(0, (Integer) Mod.field(page, "total") - (Integer) Mod.field(page, "h"));
    }

    private static Path shot(UiCase c, String label) {
        Path p = c.ctx().takeScreenshot(Report.fileName(c.name() + "-" + label));
        Path kept = Report.screenshot(c.name() + "-" + label, p);
        c.note("screenshot " + label + " -> " + (kept != null ? kept : p));
        return p;
    }

    private static int dist(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF))
                + Math.abs((a & 0xFF) - (b & 0xFF));
    }

    static void run(UiCase c) {
        c.onClient(mc -> {
            Mod.call(Mod.cfg(MM), "setEnabled", true);
            McCompat.setScreen(mc, new TitleScreen());
            return null;
        });
        c.ticks(40);
        String row = c.onClient(mc -> MainMenuSections.check(McCompat.screen(mc)));
        c.check(row == null, row);
        shot(c, "mainmenu");
        String opened = c.onClient(mc -> {
            AbstractWidget b = named(McCompat.screen(mc), "What's New");
            if (b == null) {
                return "the title screen has no What's New button";
            }
            ModScreenDriver.press(b);
            return isWn(McCompat.screen(mc)) ? null : "pressing What's New opened " + McCompat.screen(mc);
        });
        c.check(opened == null, opened);
        if (opened != null) {
            return;
        }
        // The data loads in the background; wait for it, drawing frames as a player would.
        for (int k = 0; k < 20; k++) {
            c.onClient(mc -> {
                Frames.extract(mc, McCompat.screen(mc), -1, -1);
                return null;
            });
            c.ticks(2);
        }
        String shown = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            List<?> ups = (List<?>) Mod.field(s, "updates");
            if (ups == null || ups.size() < 3) {
                return "fewer than 3 updates listed: " + ups;
            }
            c.note("updates: " + ups.size());
            List<?> lines = (List<?>) Mod.field(s, "lines");
            if (lines.isEmpty()) {
                return "the newest update shows no lines";
            }
            if (named(s, "< Newer").active || !named(s, "Older >").active) {
                return "on the newest update Newer should be off and Older on";
            }
            List<AbstractWidget> chips = new java.util.ArrayList<>();
            for (AbstractWidget w : Screens.getWidgets(s)) {
                if (w.getY() == i(s, "top")) {
                    chips.add(w);
                }
            }
            if (chips.size() < 2) {
                return "only " + chips.size() + " date chip(s)";
            }
            click(s, chips.get(1).getX() + chips.get(1).getWidth() / 2.0, chips.get(1).getY() + 5);
            if (i(s, "selected") != 1) {
                return "clicking the second date chip selected " + i(s, "selected");
            }
            ModScreenDriver.press(named(s, "Older >"));
            if (i(s, "selected") != 2) {
                return "Older > selected " + i(s, "selected") + ", want 2";
            }
            ModScreenDriver.press(named(s, "< Newer"));
            if (i(s, "selected") != 1) {
                return "< Newer selected " + i(s, "selected") + ", want 1";
            }
            // The wheel over the box scrolls the longest update.
            int best = 0;
            for (int k = 0; k < ups.size(); k++) {
                Mod.call(s, "select", k);
                if (maxScroll(mc, s) > 0) {
                    best = k;
                    break;
                }
            }
            Mod.call(s, "select", best);
            if (maxScroll(mc, s) > 0) {
                int[] at = Mod.area(s, "page");
                s.mouseScrolled(at[0] + 20, at[1] + 40, 0, -1);
                if ((Integer) Mod.field(Mod.field(s, "page"), "scroll") <= 0) {
                    return "the wheel did not scroll update " + best;
                }
            } else {
                c.note("no update is long enough to scroll at this window size");
            }
            Mod.call(s, "select", 1);
            Frames.extract(mc, s, -1, -1);
            return null;
        });
        c.check(shown == null, shown);
        Path wn = shot(c, "screen");
        String box = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            int[] at = Mod.area(s, "page");
            int bx = at[0];
            int by = at[1];
            int bh = at[3];
            int accent = (Integer) Mod.field("gui.MenuStyle", "OR");
            try {
                // The shot may be scaled from the window: map GUI units through its own size.
                BufferedImage img = javax.imageio.ImageIO.read(wn.toFile());
                double sc = img.getWidth() / (double) s.width;
                int y = (int) ((by + bh / 2 + 0.5) * sc);
                int ring = img.getRGB((int) ((bx - 0.5) * sc), y);
                int outside = img.getRGB((int) ((bx - 5.5) * sc), y);
                int inside = img.getRGB((int) ((bx + 4.5) * sc), y);
                c.note(String.format("ring %06X accent %06X outside %06X inside %06X", ring & 0xFFFFFF,
                        accent & 0xFFFFFF, outside & 0xFFFFFF, inside & 0xFFFFFF));
                if (dist(ring, accent) > 60) {
                    return "the box ring is not the theme accent";
                }
                if (dist(ring, outside) < 150 || dist(ring, inside) < 150) {
                    return "the box ring does not stand apart from the panel and the well";
                }
                return null;
            } catch (java.io.IOException e) {
                return "could not read the screenshot: " + e;
            }
        });
        c.check(box == null, box);
        String back = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            AbstractWidget b = named(s, "Back");
            if (b == null) {
                return "no Back button";
            }
            ModScreenDriver.press(b);
            return McCompat.screen(mc) instanceof TitleScreen ? null : "Back went to " + McCompat.screen(mc);
        });
        c.check(back == null, back);
    }

    static void heading(UiCase c) {
        for (int k = 0; k < 100 && c.onClient(mc -> Mod.staticCall("whatsnew.WhatsNewData", "get")) == null; k++) {
            c.ticks(1);
        }
        List<?> updates = c.onClient(mc -> (List<?>) Mod.staticCall("whatsnew.WhatsNewData", "get"));
        if (updates == null) {
            c.problem("What's New did not load in 100 ticks");
            return;
        }
        Set<Object> dates = new HashSet<>();
        List<String> cut = new ArrayList<>();
        int ofLines = 0;
        for (Object u : updates) {
            Object date = Mod.call(u, "date");
            if (!dates.add(date)) {
                c.problem(date + " is listed twice");
            }
            String sum = (String) Mod.call(u, "summary");
            String whole = bare(sum);
            // What the lines that start with the heading go on with; one written by hand starts none, "" shows the count.
            List<String> rests = items(u).stream().map(WhatsNewCases::bare).filter(l -> !whole.isEmpty() && l.startsWith(whole))
                    .map(l -> l.substring(whole.length())).toList();
            ofLines += rests.isEmpty() ? 0 : 1;
            if (!rests.isEmpty() && (!sum.equals(whole) || rests.stream().noneMatch(r -> r.matches("|[.;:]|[.;:,] .*")))) {
                cut.add(date + " \"" + sum + "\"");
            }
        }
        c.note(updates.size() + " days, " + ofLines + " headed by the start of a line");
        c.check(ofLines > 20, "only " + ofLines + " days are headed by the start of a line, so this case checked little");
        if (!cut.isEmpty()) {
            c.problem(cut.size() + " headings are lines cut short: " + cut);
        }
        if (c.problemCount() > 0) {
            return;
        }
        AutoCloseable autoScale = c.onClient(mc -> Mod.with("hud.HudConfig", "AutoScale", false));
        try {
            Screen s = c.onClient(mc -> {
                try {
                    Screen n = (Screen) Mod.cls("whatsnew.WhatsNewScreen").getConstructor(Screen.class).newInstance((Object) null);
                    McCompat.setScreen(mc, n);
                    return n;
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            for (int[] size : SIZES) {
                c.note(c.onClient(mc -> headingsFit(c, s, size[0], size[1])));
                c.ticks(2);
                shot(c, size[0] + "x" + size[1]);
            }
        } finally {
            c.onClient(mc -> {
                try {
                    autoScale.close();
                } catch (Exception e) {
                    throw new AssertionError(e);
                }
                return null;
            });
        }
    }

    /** Lays the screen out at w x h, checks every update there, and leaves the one with the tallest heading open. */
    private static String headingsFit(UiCase c, Screen s, int w, int h) {
        s.resize(w, h);
        net.minecraft.client.gui.Font font = (net.minecraft.client.gui.Font) Mod.staticCall("gui.MenuStyle", "font");
        List<?> updates = (List<?>) Mod.field(s, "updates");
        int tallest = 0;
        int rows = 0;
        for (int k = 0; k < updates.size(); k++) {
            Mod.call(s, "select", k);
            Object u = updates.get(k);
            String at = w + "x" + h + " " + Mod.call(u, "date") + ": ";
            List<String> items = items(u);
            String sum = (String) Mod.call(u, "summary");
            String want = !sum.isEmpty() ? sum : items.size() == 1 ? "1 change" : items.size() + " changes";
            List<String> heading = ((List<?>) Mod.field(s, "heading")).stream().map(String.class::cast).toList();
            c.check(String.join(" ", heading).equals(want), at + "the heading shows " + heading + ", want \"" + want + "\"");
            int dateX = i(s, "boxW") - 8 - font.width((String) Mod.field(s, "longDate"));
            for (String row : heading) {
                c.check(8 + font.width(row) + 8 <= dateX, at + "\"" + row + "\" runs into the date");
            }
            int under = (Integer) Mod.call(s, "bodyY") - i(s, "boxY") - 7 - 10 * heading.size();
            int bodyH = (Integer) Mod.call(s, "bodyH");
            c.check(under >= 4 && bodyH >= 50, at + "the lines start " + under + " px under the heading and have " + bodyH + " px");
            StringBuilder body = new StringBuilder();
            for (Object l : (List<?>) Mod.field(s, "lines")) {
                body.append((Integer) Mod.call(l, "kind") >= 2 ? (String) Mod.call(l, "text") : "");
            }
            c.check(body.toString().replaceAll("\\s", "").equals(String.join("", items).replaceAll("\\s", "")),
                    at + "a line is not shown in full");
            if (heading.size() > rows) {
                rows = heading.size();
                tallest = k;
            }
        }
        Mod.call(s, "select", tallest);
        return w + "x" + h + ": the headings take at most " + rows + " row(s), " + Mod.field(s, "heading");
    }

    private static List<String> items(Object update) {
        List<String> out = new ArrayList<>();
        for (Object section : (List<?>) Mod.call(update, "sections")) {
            ((List<?>) Mod.call(section, "items")).forEach(item -> out.add((String) item));
        }
        return out;
    }

    /** The line without its brackets, a cut-off one included: a heading leaves them out. */
    private static String bare(String line) {
        return line.replaceAll(" ?\\([^()]*\\)?", "").strip();
    }
}
