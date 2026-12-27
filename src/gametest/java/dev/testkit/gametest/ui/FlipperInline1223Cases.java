package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntSupplier;

/**
 * Every flipper setting sits on the Flipper card itself (mod flipper-inline-1223): killer560, 2026-12-23, "why does the
 * flipper open its own menu the settings should be under that setting and set up nicley."
 * <ul>
 *   <li>1223-ui-flipper-inline: at 1920x1080, GUI scale 3 with Auto Scale, the drawer holds the sections in order, close
 *       settings share a line, nothing overlaps or is cut, what a running flipper goes by shows for that flipper alone,
 *       and turning the Bazaar Flipper on keeps the menu on screen. Screenshots: Amber and Light, all on and all off.</li>
 *   <li>1223-ui-flipper-inline-keys: a real click on each of the card's eight key rows and then a key (or Mouse 4) binds
 *       that one and no other.</li>
 *   <li>1223-ui-flipper-inline-find: the menu search finds the rows and opens the card at exactly the row searched for.</li>
 *   <li>1223-ui-flipper-inline-reset: the card's Reset puts back the values of every section it owns and moves no switch.</li>
 * </ul>
 */
final class FlipperInline1223Cases {

    private static final String SCREEN = "gui.ModScreen";
    private static final String HUB = "fliphub.FlipHubConfig";
    private static final String ADVISOR = "bazaaradvisor.BazaarAdvisorConfig";
    private static final String BAZAAR = "bazaarflip.BazaarFlipConfig";
    private static final String AH = "ahflip.AhFlipConfig";

    private FlipperInline1223Cases() {
    }

    private interface Step {
        void run() throws Exception;
    }

    /** One line of the drawer: a row, or two sharing it. */
    private record Line(List<AbstractWidget> widgets) {
        int top() {
            return widgets.stream().mapToInt(AbstractWidget::getY).min().orElse(0);
        }

        int bottom() {
            return widgets.stream().mapToInt(w -> w.getY() + w.getHeight()).max().orElse(0);
        }

        List<String> names() {
            return widgets.stream().map(FlipperInline1223Cases::name).toList();
        }
    }

    private static String name(AbstractWidget w) {
        String l = ModScreenDriver.label(w);
        int colon = l.indexOf(": ");
        return colon < 0 ? l : l.substring(0, colon);
    }

    /** Runs {@code body} in his window (1920x1080, GUI scale 3, Auto Scale), then puts window, theme and settings back. */
    private static void framed(UiCase c, Step body) throws Exception {
        int[] was = c.onClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight(), mc.options.guiScale().get()});
        Object hud = Mod.cfg("hud.HudConfig");
        boolean auto = (Boolean) Mod.call(hud, "isAutoScale");
        String theme = MenuACases.themeName();
        Path root = KeybindMouseCases.configRoot();
        Map<Path, byte[]> files = KeybindMouseCases.snapshot(root);
        try {
            c.ctx().getInput().resizeWindow(1920, 1080);
            c.ticks(3);
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", true);
                mc.options.guiScale().set(3);
                mc.resizeGui();
                return null;
            });
            c.ticks(3);
            body.run();
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            KeybindMouseCases.restore(c, root, files);
            c.onClient(mc -> {
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                Mod.call(Mod.cfg("hud.HudConfig"), "setAutoScale", auto);
                mc.options.guiScale().set(was[2]);
                return null;
            });
            c.ctx().getInput().resizeWindow(was[0], was[1]);
            c.ticks(3);
            c.onClient(mc -> {
                mc.resizeGui();
                return null;
            });
        }
    }

    /** The card on, and which of its parts are. */
    private static void state(boolean scoring, boolean advisor, boolean ahAdvisor, boolean bazaar, boolean ah, boolean relist) {
        Mod.set(HUB, "setEnabled", true);
        Mod.set(HUB, "setHoldScoring", scoring);
        Mod.set(ADVISOR, "setEnabled", advisor);
        Mod.set(AH, "setAdvisorEnabled", ahAdvisor);
        Mod.set(BAZAAR, "setEnabled", bazaar);
        Mod.set(AH, "setFlipperEnabled", ah);
        Mod.set(AH, "setAutoRelist", relist);
    }

    private static void saveAll() {
        for (String cfg : List.of(HUB, ADVISOR, BAZAAR, AH)) {
            Mod.call(Mod.cfg(cfg), "save");
        }
    }

    /** A fresh menu with the card's drawer open at its top. */
    private static Screen card(Minecraft mc) {
        try {
            Mod.setField(SCREEN, "scrollOffset", 0);
            Screen s = MenuACases.open(mc);
            Mod.call(s, "openFeature", MenuACases.leaf("FlipperTab"));
            Mod.setField(SCREEN, "scrollOffset", 0);
            Mod.call(s, "refresh");
            return s;
        } catch (Exception e) {
            throw new AssertionError(UiCase.describe(e), e);
        }
    }

    /** The drawer's lines, top to bottom, each left to right. */
    private static List<Line> lines(Screen s) {
        List<AbstractWidget> rows = new ArrayList<>(MenuACases.paneRows(s).stream().filter(w -> w.visible).toList());
        rows.sort(Comparator.comparingInt(AbstractWidget::getY));
        List<Line> out = new ArrayList<>();
        for (AbstractWidget w : rows) {
            Line last = out.isEmpty() ? null : out.get(out.size() - 1);
            if (last != null && w.getY() < last.bottom()) {
                last.widgets().add(w);
            } else {
                out.add(new Line(new ArrayList<>(List.of(w))));
            }
        }
        out.forEach(l -> l.widgets().sort(Comparator.comparingInt(AbstractWidget::getX)));
        return out;
    }

    private static List<String> names(Screen s) {
        return lines(s).stream().flatMap(l -> l.names().stream()).toList();
    }

    private static List<String> names(UiCase c, boolean scoring, boolean advisor, boolean ahAdvisor, boolean bazaar, boolean ah,
            boolean relist) {
        return c.onClient(mc -> {
            state(scoring, advisor, ahAdvisor, bazaar, ah, relist);
            return names(card(mc));
        });
    }

    // ---- 1223-ui-flipper-inline -------------------------------------------------------------------------------------

    static void rows(UiCase c) throws Exception {
        boolean cheat = Mod.isCheat();
        if (Mod.has("gui.FlipperScreen")) {
            c.problem("the Flipper still has a window of its own (gui.FlipperScreen)");
        }
        framed(c, () -> {
            for (String theme : List.of("AMBER", "LIGHT")) {
                for (boolean on : new boolean[]{true, false}) {
                    Screen s = c.onClient(mc -> {
                        Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", theme));
                        Mod.set(ADVISOR, "setMode", Mod.enumValue("bazaaradvisor.BazaarAdvisorConfig$Mode", "NPC"));
                        Mod.set(HUB, "setStartKeyCode", -1);
                        state(on, on, on, on, on, on);
                        return card(mc);
                    });
                    c.ticks(3);
                    if (theme.equals("AMBER")) {
                        layout(c, s, on ? allOn(cheat) : allOff(cheat), on ? "everything on" : "everything off");
                    }
                    pages(c, s, theme.toLowerCase(Locale.ROOT) + (on ? "-on" : "-off"));
                }
            }
            c.onClient(mc -> {
                Mod.call(Mod.cfg("gui.MenuConfig"), "setTheme", Mod.enumValue("gui.MenuTheme", "AMBER"));
                return null;
            });
            has(c, "only the Bazaar Advisor is on", names(c, false, true, false, false, false, false),
                    List.of("Buy With", "Sell To", "Rank By", "Min Profit Per Cycle"),
                    List.of("Min Profit %", "Max Hold Time", "Min Profit Per Day", "Menu Speed", "Coin Split", "Start Both"));
            has(c, "only the AH Advisor is on", names(c, false, false, true, false, false, false),
                    List.of("Min Profit", "Min Profit %", "Min Sell Price", "Max Buy Price", "Undercut", "Min Listings"),
                    List.of("Buy With", "Max Hold Time", "Relist Duration", "Start Both"));
            if (cheat) {
                has(c, "only the Bazaar Flipper is on", names(c, false, false, false, true, false, false),
                        List.of("Buy With", "Sell To", "Rank By", "Min Profit Per Cycle", "Max Hold Time", "Max New Orders",
                                "Start Both"),
                        List.of("Min Profit %", "Min Sell Price", "Max Buys Per Session", "Coin Split", "Priority"));
                has(c, "only the AH Flipper is on", names(c, false, false, false, false, true, false),
                        List.of("Min Profit", "Min Profit %", "Min Sell Price", "Max Buy Price", "Undercut", "Min Listings",
                                "Max Buys Per Session", "Start Both"),
                        List.of("Buy With", "Max Hold Time", "Max New Orders", "Coin Split", "Priority"));
                has(c, "only Auto Relist is on", names(c, false, false, false, false, false, true),
                        List.of("Min Sell Price", "Max Hold Time", "Relist at My Last Price", "Relist Duration"),
                        List.of("Min Profit %", "Undercut", "Buy With", "Max Buys Per Session", "Coin Split", "Start Both"));
                switchStays(c);
                answered(c);
            }
        });
    }

    private static List<String> allOn(boolean cheat) {
        List<String> out = new ArrayList<>(List.of("Shared", "Reserve", "Hold Time Scoring", "Min Profit Per Day", "Max Hold Time",
                "Bazaar", "Bazaar Advisor", "Buy With", "Sell To", "Rank By", "Min Profit Per Cycle", "NPC Sales Today",
                "Bazaar Advisor Toggle Keybind",
                "Auction House", "AH Advisor", "Min Profit", "Min Profit %", "Min Sell Price", "Max Buy Price", "Undercut",
                "Min Listings", "AH Advisor Toggle Keybind"));
        if (cheat) {
            out.addAll(List.of("Bazaar Flipper", "Bazaar Flipper", "Start Key", "Max New Orders", "Stop At Max Orders",
                    "Target Purse", "Target Purse", "Menu Speed", "Claim My Sell Offers", "Bazaar Flipper Toggle Keybind",
                    "AH Flipper", "AH Flipper", "Start", "Start Key", "Max Buys Per Session",
                    "Max Unsold Per Item", "Forget Unsold Copies", "Auto Relist",
                    "Relist at My Last Price", "Relist Now", "Relist Duration", "AH Flipper Toggle Keybind",
                    "Both Flippers", "Coin Split", "Priority", "Start Both", "Start Both Key"));
        }
        out.add("Toggle Keybind");
        return out;
    }

    private static List<String> allOff(boolean cheat) {
        List<String> out = new ArrayList<>(List.of("Shared", "Reserve", "Hold Time Scoring",
                "Bazaar", "Bazaar Advisor", "Bazaar Advisor Toggle Keybind",
                "Auction House", "AH Advisor", "AH Advisor Toggle Keybind"));
        if (cheat) {
            out.addAll(List.of("Bazaar Flipper", "Bazaar Flipper", "Bazaar Flipper Toggle Keybind",
                    "AH Flipper", "AH Flipper", "Auto Relist", "AH Flipper Toggle Keybind"));
        }
        out.add("Toggle Keybind");
        return out;
    }

    /** The rows in order, close settings on one line, and nothing overlapping, cut or far apart. */
    private static void layout(UiCase c, Screen s, List<String> want, String what) {
        List<String> bad = new ArrayList<>();
        List<List<String>> got = c.onClient(mc -> {
            List<Line> lines = lines(s);
            Line above = null;
            for (Line l : lines) {
                for (int i = 1; i < l.widgets().size(); i++) {
                    AbstractWidget a = l.widgets().get(i - 1);
                    AbstractWidget b = l.widgets().get(i);
                    if (b.getX() < a.getX() + a.getWidth()) {
                        bad.add("\"" + name(a) + "\" and \"" + name(b) + "\" overlap");
                    }
                }
                if (above != null && l.top() - above.bottom() > 16) {
                    bad.add((l.top() - above.bottom()) + " empty pixels over \"" + l.names().get(0) + "\"");
                }
                above = l;
                if (l.widgets().stream().filter(Mod.cls("gui.ThemedSliderButton")::isInstance)
                        .map(FlipperInline1223Cases::overTrack).distinct().count() > 1) {
                    bad.add("the sliders of " + l.names() + " are drawn two different ways");
                }
                for (AbstractWidget w : l.widgets()) {
                    String text = ModScreenDriver.label(w);
                    int cut = text.indexOf(": ");
                    boolean oneLine = w.getHeight() <= 20 || cut < 0 || Mod.cls("gui.ThemedSliderButton").isInstance(w);
                    int need = oneLine ? mc.font.width(text)
                            : Math.max(mc.font.width(text.substring(0, cut)), mc.font.width(text.substring(cut + 2)));
                    if (!(w instanceof EditBox) && need > w.getWidth() - 8) {
                        bad.add("\"" + text + "\" is " + need + " wide in a row of " + w.getWidth());
                    }
                }
            }
            return lines.stream().map(Line::names).toList();
        });
        List<String> flat = got.stream().flatMap(List::stream).toList();
        c.note(what + ": " + got);
        if (!flat.equals(want)) {
            List<String> missing = new ArrayList<>(want);
            flat.forEach(missing::remove);
            List<String> extra = new ArrayList<>(flat);
            want.forEach(extra::remove);
            c.problem("with " + what + " the Flipper card's rows are not the ones wanted: missing " + missing + ", extra " + extra
                    + (missing.isEmpty() && extra.isEmpty() ? ", order " + flat : ""));
        }
        bad.forEach(b -> c.problem(what + ": " + b));
        for (List<String> pair : List.of(List.of("Min Profit Per Day", "Max Hold Time"), List.of("Buy With", "Sell To"),
                List.of("Min Profit", "Min Profit %"), List.of("Min Sell Price", "Max Buy Price"),
                List.of("Undercut", "Min Listings"), List.of("Max New Orders", "Stop At Max Orders"), List.of("Start", "Start Key"),
                List.of("Max Buys Per Session", "Max Unsold Per Item"),
                List.of("Relist at My Last Price", "Relist Now"), List.of("Start Both", "Start Both Key"))) {
            if (want.containsAll(pair) && flat.containsAll(pair) && !got.contains(pair)) {
                c.problem(pair + " do not share a line");
            }
        }
    }

    /** Whether a slider draws its text over a full-width track instead of beside a short one. */
    private static boolean overTrack(AbstractWidget slider) {
        return ((int[]) Mod.call(slider, "trackRange"))[0] - slider.getX() <= 6;
    }

    /** One screenshot per screenful of the open drawer, the mouse out of the way. */
    private static void pages(UiCase c, Screen s, String label) throws Exception {
        c.ctx().getInput().setCursorPos(4, 4);
        int[] size = c.onClient(mc -> new int[]{(Integer) Mod.field(s, "maxScroll"), (Integer) Mod.field(s, "visibleContentHeight")});
        for (int page = 0, at = 0; page < 8; page++, at += size[1] - 24) {
            int offset = Math.min(at, size[0]);
            c.onClient(mc -> {
                Mod.setField(SCREEN, "scrollOffset", offset);
                Mod.call(s, "rebuild");
                return null;
            });
            c.ticks(12);
            MenuACases.shot(c, s, label + "-" + (page + 1), "FlipperTab");
            if (offset >= size[0]) {
                return;
            }
        }
    }

    private static void has(UiCase c, String when, List<String> rows, List<String> shown, List<String> hidden) {
        for (String want : shown) {
            if (!rows.contains(want)) {
                c.problem("while " + when + " the Flipper card has no \"" + want + "\" row: " + rows);
            }
        }
        for (String not : hidden) {
            if (rows.contains(not)) {
                c.problem("while " + when + " the Flipper card still shows \"" + not + "\"");
            }
        }
    }

    /** Turning the Bazaar Flipper on shows its rows in place; nothing opens over the menu. */
    private static void switchStays(UiCase c) {
        double[] at = c.onClient(mc -> {
            state(false, false, false, false, false, false);
            Screen s = card(mc);
            AbstractWidget w = KeybindMouseCases.reveal(s, new KeybindMouseCases.Row("Bazaar Flipper", 0));
            return w == null ? null : KeybindMouseCases.window(mc, s, w.getX() + w.getWidth() - 14, w.getY() + w.getHeight() / 2.0);
        });
        if (at == null) {
            c.problem("the Flipper card has no Bazaar Flipper switch");
            return;
        }
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ticks(1);
        c.ctx().getInput().pressMouse(McKeys.mouse(0));
        c.ticks(5);
        String after = c.onClient(mc -> {
            Screen s = McCompat.screen(mc);
            boolean on = (Boolean) Mod.get(BAZAAR, "isEnabledRaw");
            if (s == null || !s.getClass().getName().endsWith(SCREEN)) {
                return "a click on the Bazaar Flipper switch left the menu for " + s;
            }
            return !on ? "a click on the Bazaar Flipper switch did not turn it on"
                    : names(s).contains("Max New Orders") ? null : "the Bazaar Flipper is on but its rows are missing: " + names(s);
        });
        if (after != null) {
            c.problem(after);
        }
    }

    /** An answer changed on the card counts like one given in the setup questions, so the next start does not ask again. */
    private static void answered(UiCase c) {
        String why = c.onClient(mc -> {
            state(false, true, false, true, false, false);
            Mod.setField(ADVISOR, "answeredThisBoot", false);
            Screen s = card(mc);
            Object was = Mod.get(ADVISOR, "getGoal");
            for (AbstractWidget w : MenuACases.paneRows(s)) {
                if (name(w).equals("Rank By")) {
                    ModScreenDriver.press(w);
                    return was.equals(Mod.get(ADVISOR, "getGoal")) ? "a press on Rank By changed nothing"
                            : (Boolean) Mod.staticCall(ADVISOR, "answeredThisBoot") ? null
                            : "an answer changed on the card is still asked again at the next start";
                }
            }
            return "no Rank By row to press";
        });
        if (why != null) {
            c.problem(why);
        }
    }

    // ---- 1223-ui-flipper-inline-keys --------------------------------------------------------------------------------

    private record Bind(String what, String row, int ordinal, IntSupplier code) {
    }

    private static IntSupplier toggle(String tab) {
        return () -> (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", tab);
    }

    private static IntSupplier start(String cfg) {
        return () -> (Integer) Mod.get(cfg, "getStartKeyCode");
    }

    static void keys(UiCase c) throws Exception {
        List<Bind> binds = new ArrayList<>(List.of(
                new Bind("Flipper toggle", "Toggle Keybind", 0, toggle("FlipperTab")),
                new Bind("Bazaar Advisor toggle", "Bazaar Advisor Toggle Keybind", 0, toggle("BazaarAdvisorTab")),
                new Bind("AH Advisor toggle", "AH Advisor Toggle Keybind", 0, toggle("AhAdvisorTab"))));
        if (Mod.isCheat()) {
            binds.addAll(List.of(new Bind("Bazaar Flipper start", "Start Key", 0, start(BAZAAR)),
                    new Bind("Bazaar Flipper toggle", "Bazaar Flipper Toggle Keybind", 0, toggle("BazaarFlipTab")),
                    new Bind("AH Flipper start", "Start Key", 1, start(AH)),
                    new Bind("AH Flipper toggle", "AH Flipper Toggle Keybind", 0, toggle("AhFlipperTab")),
                    new Bind("Start Both", "Start Both Key", 0, start(HUB))));
        }
        framed(c, () -> {
            c.onClient(mc -> {
                state(true, true, true, true, true, true);
                return null;
            });
            for (int i = 0; i < binds.size(); i++) {
                Bind b = binds.get(i);
                boolean mouse = i == 1;
                int code = mouse ? -103 : 71 + i; // Mouse 4, or a letter from G on, each used once
                int[] before = codes(c, binds);
                double[] at = c.onClient(mc -> {
                    Screen s = card(mc);
                    AbstractWidget w = KeybindMouseCases.reveal(s, new KeybindMouseCases.Row(b.row(), b.ordinal()));
                    return w == null ? null
                            : KeybindMouseCases.window(mc, s, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                });
                if (at == null) {
                    c.problem("the Flipper card has no \"" + b.row() + "\" row for the " + b.what() + " key");
                    continue;
                }
                c.ctx().getInput().setCursorPos(at[0], at[1]);
                c.ticks(1);
                c.ctx().getInput().pressMouse(McKeys.mouse(0));
                c.ticks(2);
                boolean listening = c.onClient(mc -> (Boolean) Mod.call(McCompat.screen(mc), "isCapturingKey"));
                if (!listening) {
                    c.problem(b.what() + ": a click on its row did not make it wait for a key");
                    continue;
                }
                if (mouse) {
                    c.ctx().getInput().pressMouse(McKeys.mouse(3));
                } else {
                    c.ctx().getInput().pressKey(McKeys.nat(code));
                }
                c.ticks(2);
                int[] after = codes(c, binds);
                for (int k = 0; k < after.length; k++) {
                    int want = k == i ? code : before[k];
                    if (after[k] != want) {
                        c.problem("binding " + b.what() + " to " + code + " left " + binds.get(k).what() + " at " + after[k]
                                + ", wanted " + want);
                    }
                }
            }
            c.note("bound: " + java.util.Arrays.toString(codes(c, binds)));
        });
    }

    private static int[] codes(UiCase c, List<Bind> binds) {
        return c.onClient(mc -> binds.stream().mapToInt(b -> b.code().getAsInt()).toArray());
    }

    // ---- 1223-ui-flipper-inline-find --------------------------------------------------------------------------------

    static void find(UiCase c) throws Exception {
        List<String> wanted = new ArrayList<>(List.of("Reserve", "Min Profit Per Day", "Max Hold Time", "Min Profit Per Cycle",
                "Min Profit", "Min Profit %", "Undercut", "Min Listings", "Buy With"));
        if (Mod.isCheat()) {
            wanted.addAll(List.of("Max New Orders", "Target Purse", "Menu Speed", "Max Buys Per Session", "Relist Duration",
                    "Coin Split", "Start Both Key"));
        }
        framed(c, () -> {
            int found = 0;
            for (String want : wanted) {
                Screen[] s = new Screen[1];
                String why = c.onClient(mc -> {
                    try {
                        state(true, true, true, true, true, true);
                        s[0] = MenuACases.open(mc);
                    } catch (Exception e) {
                        throw new AssertionError(e);
                    }
                    Mod.call(s[0], "focusSearch");
                    ((EditBox) Mod.field(s[0], "searchField")).setValue(want);
                    List<String> hits = new ArrayList<>();
                    for (Object r : MenuACases.results(s[0])) {
                        String label = (String) Mod.call(r, "label");
                        if (MenuACases.tabId(r).equals("FlipperTab") && !(Boolean) Mod.call(r, "feature")) {
                            hits.add(label);
                            if (label.equals(want)) {
                                Mod.call(s[0], "activate", r);
                                return null;
                            }
                        }
                    }
                    return "the search for \"" + want + "\" has no such row on the Flipper card, only " + hits;
                });
                if (why != null) {
                    c.problem(why);
                    continue;
                }
                c.ticks(5);
                why = c.onClient(mc -> {
                    Object open = Mod.call(s[0], "openFeature");
                    AbstractWidget lit = (AbstractWidget) Mod.field(s[0], "flashWidget");
                    AbstractWidget pane = (AbstractWidget) Mod.field(s[0], "contentPane");
                    if (open == null || !open.getClass().getSimpleName().equals("FlipperTab")) {
                        return "the hit opened " + open;
                    }
                    if (lit == null || !name(lit).equals(want)) {
                        return "the hit lit " + (lit == null ? "nothing" : "\"" + name(lit) + "\"");
                    }
                    return lit.getY() < pane.getY() || lit.getY() + lit.getHeight() > pane.getY() + pane.getHeight()
                            ? "the lit row is out of view" : null;
                });
                if (why != null) {
                    c.problem("search \"" + want + "\": " + why);
                } else {
                    found++;
                }
            }
            c.note(found + " of " + wanted.size() + " searches opened the card at their own row");
        });
    }

    // ---- 1223-ui-flipper-inline-reset -------------------------------------------------------------------------------

    static void reset(UiCase c) throws Exception {
        c.check(CardResetCases.ready(c), "the ownership scan never finished");
        framed(c, () -> {
            for (boolean on : new boolean[]{true, false}) {
                List<String> bad = c.onClient(mc -> {
                    state(true, on, on, on, on, on);
                    Mod.set(BAZAAR, "setAutopilotReservePercent", 35);
                    Mod.set(BAZAAR, "setSpeed", 9);
                    Mod.set(HUB, "setMinProfitPerDay", 1_000_000L);
                    Mod.set(ADVISOR, "setGoal", other(Mod.get(ADVISOR, "getGoal")));
                    Object goal = Mod.get(ADVISOR, "getGoal");
                    if (((Enum<?>) goal).name().equals("TOTAL_PROFIT")) {
                        Mod.set(ADVISOR, "setGoal", other(goal));
                    }
                    saveAll();
                    List<String> was = switches();
                    Mod.staticCall("gui.CardReset", "reset", MenuACases.leaf("FlipperTab"));
                    List<String> out = new ArrayList<>();
                    same(out, "Reserve", Mod.get(BAZAAR, "getAutopilotReservePercent"), 10);
                    same(out, "Menu Speed", Mod.get(BAZAAR, "getSpeed"), 5);
                    same(out, "Min Profit Per Day", Mod.get(HUB, "getMinProfitPerDay"), 0L);
                    same(out, "Rank By", ((Enum<?>) Mod.get(ADVISOR, "getGoal")).name(), "TOTAL_PROFIT");
                    same(out, "the switches", switches(), was);
                    return out;
                });
                bad.forEach(b -> c.problem("a Reset with the parts " + (on ? "on" : "off") + ": " + b));
            }
        });
    }

    private static Object other(Object constant) {
        for (Object o : constant.getClass().getEnumConstants()) {
            if (o != constant) {
                return o;
            }
        }
        throw new AssertionError("only one " + constant.getClass());
    }

    private static List<String> switches() {
        return List.of("Flipper " + Mod.staticCall(HUB, "on"), "Bazaar Advisor " + Mod.get(ADVISOR, "isEnabledRaw"),
                "AH Advisor " + Mod.get(AH, "isAdvisorEnabledRaw"), "Bazaar Flipper " + Mod.get(BAZAAR, "isEnabledRaw"),
                "AH Flipper " + Mod.get(AH, "isFlipperEnabledRaw"), "Auto Relist " + Mod.get(AH, "isAutoRelist"));
    }

    private static void same(List<String> out, String what, Object got, Object want) {
        if (!want.equals(got)) {
            out.add(what + " is " + got + ", wanted " + want);
        }
    }
}
