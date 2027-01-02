package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;

import java.util.ArrayList;
import java.util.List;

/**
 * 0101-ui-hovertext-* (mod tooltip-lines-0101, killer560: the Autopilot Mode hover "is hard to read. it should have lines
 * to split it up"): the splitter's blocks, and the real menu's hover box with its dividers, on screen at every GUI scale.
 */
final class HoverText0101Cases {

    private HoverText0101Cases() {
    }

    @SuppressWarnings("unchecked")
    private static List<Object> blocks(String text) {
        return (List<Object>) Mod.staticCall("gui.HoverText", "blocks", text);
    }

    private static String label(Object block) {
        return (String) Mod.call(block, "label");
    }

    private static String body(Object block) {
        return (String) Mod.call(block, "body");
    }

    private static String describe(String category, String row) {
        return (String) Mod.staticCall("gui.SettingTooltips", "describe", category, row);
    }

    private static List<String> labels(List<Object> b) {
        List<String> out = new ArrayList<>();
        b.forEach(x -> out.add(label(x)));
        return out;
    }

    static void split(UiCase c) throws Exception {
        c.onClient(mc -> {
            String mode = describe("Dungeons Autopilot", "Mode: Solo 300");
            List<Object> b = blocks(mode);
            c.check(labels(b).equals(List.of("Solo 300", "Clear Then Secret", "Secret Then Clear", "Party Secrets")),
                    "Autopilot Mode blocks: " + labels(b));
            c.check(body(b.get(3)).startsWith("your routes"), "last block: " + body(b.get(3)));

            String quoted = "How the bank is shown. Bar: a bar that fills as ticks bank. Text: \"Charge 12/20\". "
                    + "Both: the bar with the numbers.";
            List<String> q = labels(blocks(quoted));
            c.check(q.size() == 4 && q.get(0) == null && q.subList(1, 4).equals(List.of("Bar", "Text", "Both")),
                    "quoted text: " + q);
            String inQuotes = "It says \"Done. Total: 5\" in chat when the run ends.";
            c.check(blocks(inQuotes).size() == 1, "a quoted chat line was split: " + labels(blocks(inQuotes)));

            for (String f : new String[]{"Type /cmd to run it. Note: it only reads. Example: /cmd 5.",
                    "They are kept in one list (newest first. Old: removed).",
                    "Starts at 3:05 and ends at 4:10, every run.",
                    "!! NEVER ON HYPIXEL: BAN !!"}) {
                c.check(labels(blocks(f)).stream().allMatch(l -> l == null), "false label in '" + f + "': " + labels(blocks(f)));
            }
            String shortText = "Shows your mana over the hotbar.";
            List<Object> s = blocks(shortText);
            c.check(s.size() == 1 && label(s.get(0)) == null && body(s.get(0)).equals(shortText), "short text changed");

            String one = "Every run is written down with its floor and time, so the totals are right later. ";
            String longText = (one + one + one + one).strip();
            List<Object> l = blocks(longText);
            List<String> bodies = new ArrayList<>();
            l.forEach(x -> bodies.add(body(x)));
            c.check(l.size() >= 2 && labels(l).stream().allMatch(x -> x == null), "long plain text: " + l.size() + " blocks");
            c.check(bodies.stream().allMatch(x -> x.length() >= 60), "a scrap block: " + bodies);
            c.check(String.join(" ", bodies).equals(longText), "long text words changed");
            // Too tall at the usual width: the box is widened until it fits a small screen.
            Object box = Mod.staticCall("gui.HoverText", "wrap", mode, 420, 100);
            int w = (Integer) Mod.call(box, "w");
            int h = (Integer) Mod.call(box, "h");
            c.check(w > 220 && w <= 404 && h <= 88, "Mode on a 420x100 screen: " + w + "x" + h);
            return null;
        });
    }

    private record Row(Object leaf, String label, String text) {
    }

    static void menu(UiCase c) throws Exception {
        int oldGui = c.onClient(mc -> mc.options.guiScale().get());
        int[] oldWindow = c.onClient(mc -> new int[]{mc.getWindow().getScreenWidth(), mc.getWindow().getScreenHeight()});
        Object cfg = Mod.cfg("gui.MenuConfig");
        Object oldTheme = c.onClient(mc -> Mod.call(cfg, "getTheme"));
        try (AutoCloseable tested = MenuLayoutCases.allTested(c);
             AutoCloseable on = DefaultsOff1104Cases.allOn(c)) {
            c.ctx().getInput().resizeWindow(1920, 1080);
            scale(c, 3);
            ModScreenDriver d = MenuLayoutCases.driver(c);
            Row mode = c.onClient(mc -> find(d, "Autopilot Mode", (name, row, text) -> name.equals("Dungeons Autopilot") && row.equals("Mode")));
            Row plain = c.onClient(mc -> find(d, "long plain", (name, row, text) -> text.length() > 230 && text.length() < 600
                    && blocks(text).size() >= 2 && labels(blocks(text)).stream().allMatch(x -> x == null)));
            Row brief = c.onClient(mc -> find(d, "short", (name, row, text) -> text.length() < 70));
            c.note("long plain: " + plain.label() + ", short: " + brief.label());
            for (String theme : new String[]{"AMBER", "LIGHT"}) {
                c.onClient(mc -> {
                    Mod.call(cfg, "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                    return null;
                });
                hover(c, d, mode, "hovertext-mode-" + theme.toLowerCase(), 3);
                hover(c, d, plain, "hovertext-plain-" + theme.toLowerCase(), -1);
                hover(c, d, brief, "hovertext-short-" + theme.toLowerCase(), 0);
            }
            c.onClient(mc -> {
                Mod.call(cfg, "setTheme", Mod.enumValue("gui.MenuTheme", "AMBER"));
                return null;
            });
            for (int gui : new int[]{2, 4}) {
                scale(c, gui);
                hover(c, d, mode, "hovertext-mode-scale" + gui, 3);
            }
            c.ctx().getInput().resizeWindow(854, 480);
            scale(c, 2);
            hover(c, d, mode, "hovertext-mode-small", 3);
            hover(c, d, plain, "hovertext-plain-small", -1);
            MenuLayoutCases.close(c, d);
        } finally {
            c.ctx().getInput().resizeWindow(oldWindow[0], oldWindow[1]);
            c.onClient(mc -> {
                Mod.call(cfg, "setTheme", oldTheme);
                mc.options.guiScale().set(oldGui);
                mc.resizeGui();
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    private static void scale(UiCase c, int scale) {
        c.ticks(3);
        c.onClient(mc -> {
            mc.options.guiScale().set(scale);
            mc.resizeGui();
            return null;
        });
        c.ticks(3);
    }

    private interface Want {
        boolean row(String leaf, String row, String text);
    }

    /** The first drawer row, over every card, whose hover text {@code want} accepts. */
    @SuppressWarnings("unchecked")
    private static Row find(ModScreenDriver d, String what, Want want) {
        for (Object leaf : d.leaves()) {
            String name = (String) R.get(leaf, "name");
            String category = (String) Mod.staticCall("gui.tab.MenuCategories", "legacyCategory", leaf);
            for (AbstractWidget w : (List<AbstractWidget>) Mod.call(leaf, "searchScanWidgets")) {
                String raw = w.getMessage().getString();
                int colon = raw.indexOf(':');
                if (raw.startsWith("▶") || raw.startsWith("▼") || raw.startsWith("§")
                        || w instanceof net.minecraft.client.gui.components.StringWidget) {
                    continue;
                }
                Mod.staticCall("gui.SettingTooltips", "scope", w, name);
                String text = (String) Mod.staticCall("gui.SettingTooltips", "describe", category, w, raw);
                if (text != null && want.row(name, colon > 0 ? raw.substring(0, colon) : raw, text)) {
                    return new Row(leaf, colon > 0 ? raw.substring(0, colon) : raw, text);
                }
            }
        }
        throw new AssertionError("[hovertext] no " + what + " row found to hover");
    }

    /** Opens the row's card, scrolls to the row, rests the real mouse on it and checks the box drawn. */
    private static void hover(UiCase c, ModScreenDriver d, Row row, String shot, int dividers) throws Exception {
        c.ctx().getInput().setCursorPos(2, 2);
        double[] at = null;
        for (int off = 0; off < 2000 && at == null; off += 60) {
            int offset = off;
            at = c.onClient(mc -> {
                McCompat.setScreen(mc, d.screen);
                Mod.call(d.screen, "openFeature", row.leaf());
                R.setStatic(d.screenCls, "scrollOffset", offset);
                try {
                    R.call0(d.screen, "rebuild");
                } catch (Throwable t) {
                    throw new AssertionError(t);
                }
                AbstractWidget pane = (AbstractWidget) R.get(d.screen, "contentPane");
                for (Object o : (java.util.Collection<?>) R.get(pane, "children")) {
                    AbstractWidget w = (AbstractWidget) o;
                    int cy = w.getY() + w.getHeight() / 2;
                    String raw = w.getMessage().getString();
                    if (w.visible && (raw.equals(row.label()) || raw.startsWith(row.label() + ":"))
                            && cy > pane.getY() + 4 && cy < pane.getY() + pane.getHeight() - 2) {
                        return new double[]{(w.getX() + w.getWidth() / 2) * mc.getWindow().getScreenWidth()
                                / (double) d.screen.width, cy * mc.getWindow().getScreenHeight() / (double) d.screen.height};
                    }
                }
                return null;
            });
        }
        c.check(at != null, shot + ": the row '" + row.label() + "' was not found on screen");
        if (at == null) {
            return;
        }
        c.ticks(2);
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ticks(4);
        Thread.sleep(900); // the menu waits 350 ms of wall clock before the box shows, then fades it in
        c.ticks(4);
        c.note("screenshot " + c.ctx().takeScreenshot(shot).toAbsolutePath());
        c.onClient(mc -> {
            int[] box = (int[]) Mod.staticCall("gui.ScreenChrome", "lastTooltip");
            String seen = box == null ? "none" : java.util.Arrays.toString(box) + " on " + d.screen.width + "x" + d.screen.height;
            c.check(box != null && box[0] >= 0 && box[1] >= 0 && box[0] + box[2] <= d.screen.width
                    && box[1] + box[3] <= d.screen.height, shot + ": box off screen: " + seen);
            if (box != null) {
                c.check(dividers < 0 ? box[4] >= 1 : box[4] == dividers, shot + ": dividers " + box[4] + " (" + seen + ")");
                c.note(shot + ": " + seen);
            }
            return null;
        });
    }
}
