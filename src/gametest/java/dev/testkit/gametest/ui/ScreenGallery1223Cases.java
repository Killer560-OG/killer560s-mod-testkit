package dev.testkit.gametest.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.TextRuns;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Constructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

/**
 * 1223-ui-screens-onelook (mod screens-onelook-1223): the mod's windows each placed their own header, Back, boxes and
 * buttons, so no two looked alike. Every screen built on the mod's one shared window ({@code gui.WindowScreen}) must have Back
 * and its title in the same place, every control inside the padding and none over another, and no text outside the panel, under
 * the edge of a control or over another text; those of {@link #ONE_LOOK} also the same text box and button height. On a large
 * canvas and on two small ones.
 *
 * <p>1223-ui-gallery-amber and -light: one picture of every screen the mod opens, with sample data, on the 854x480 canvas a
 * 2560x1440 monitor gives. A tool to look at the mod's screens side by side, not a check: {@link UiSuite} runs it only when
 * the scenario filter names it. {@code TESTKIT_GALLERY=Reminders,Carry} limits it to screens whose name holds one of the
 * parts. Amber also has them on a 480x270 and a 320x240 canvas, named after the height (gallery-amber270). Beside the pictures
 * it writes {@code gallery-<theme>.tsv}: every screen's panel and every control's box.
 */
final class ScreenGallery1223Cases {

    static final String NAME = "1223-ui-gallery";
    private static final String[] CASES = {NAME + "-amber", NAME + "-light"};
    /** Not drawn: a screen kept only for after 2.0. */
    private static final List<String> SKIP = List.of("mining.chmap.CrystalHollowsMapScreen", "gui.profit.MiningProfitScreen");

    /** A second look at a screen: its class, then a control's label to press, or "@x,y" from the panel's corner. */
    private static final String[][] STATES = {
            {"qol.RemindersScreen", "Edit"}, {"qol.RemindersScreen", "Past"}, {"carrytracker.CarryScreen", "@60,120"},
            {"social.BestFriendsScreen", "@60,90"}, {"social.FriendsListScreen", "@60,90"}, {"leapmenu.LeapOrderScreen", "Mage"},
            {"roomsim.SimMenuScreen", "Load a Room"}, {"lfg.LfgScreen", "Dungeons"}, {"scoreboard.ScoreboardEditorScreen", "Settings"}};

    /** Windows with one row of boxes and buttons over a list: these are measured to the pixel. */
    private static final List<String> ONE_LOOK = List.of("qol.RemindersScreen", "carrytracker.CarryScreen",
            "autosell.AutoSellListScreen", "thorn.StunSpotListScreen");
    /** The class they are built on. */
    private static final String WINDOW = "gui.WindowScreen";
    /** The node types the two node editors are looked at with. */
    private static final List<String> AP3_NODES = List.of("ALIGN", "LEAP", "TERMINAL", "BOOM", "CRYSTAL");
    private static final List<String> ROUTE_NODES = List.of("ETHERWARP", "USE_ITEM", "DUNGEON_BREAKER", "ALIGN");
    private static final String ROUTE_EDITOR = "autoroutes.AutoRoutesEditScreen";
    /** Window width, height and GUI scale: the owner's 854x480 canvas, then 480x270, 427x240 and vanilla's smallest, 320x240. */
    private static final int[][] CANVASES = {{1708, 960, 2}, {1920, 1080, 4}, {854, 480, 2}, {640, 480, 2}};

    private ScreenGallery1223Cases() {
    }

    // ---- 1223-ui-screens-onelook ------------------------------------------------------------------------------------

    static void oneLook(UiCase c, Deny deny) throws Exception {
        // what is measured -> the value -> the windows that have it
        Map<String, Map<String, List<String>>> seen = new java.util.TreeMap<>();
        java.util.Set<String> windows = new java.util.TreeSet<>();
        canvas(c, "AMBER", CANVASES[0], () -> {
            for (int[] size : CANVASES) {
                HudEditorCases.setWindow(c, size[0], size[1], size[2]);
                String on = " on " + size[0] / size[2] + "x" + size[1] / size[2];
                each(c, deny, ScreenGallery1223Cases::shared, (rel, name, s) -> {
                    String at = name.substring(name.indexOf('.') + 1) + on;
                    if (!open(c, s, at)) {
                        return;
                    }
                    windows.add(rel);
                    look(c, seen, at, s, ONE_LOOK.contains(rel));
                    AbstractWidget back = c.onClient(mc -> control(s, "Back"));
                    if (back != null) {
                        c.clickWidget(s, back);
                        c.ticks(2);
                        if (c.onClient(mc -> McCompat.screen(mc) == s)) {
                            c.problem(at + ": Back left the window up");
                        }
                    }
                    for (String[] state : STATES) {
                        if (state[0].equals(rel) && open(c, s, at)) {
                            press(c, s, state[1]);
                            Screen then = c.onClient(McCompat::screen);
                            if (then == s) {
                                look(c, seen, at + " after " + state[1], s, ONE_LOOK.contains(rel));
                            }
                        }
                    }
                });
                if (Mod.has(ROUTE_EDITOR) && shared(ROUTE_EDITOR)) {
                    for (String type : ROUTE_NODES) {
                        c.onClient(mc -> {
                            routeNode(mc, type, s -> look(c, seen, "AutoRoutesEditScreen " + type + on, s, false));
                            return null;
                        });
                    }
                }
            }
        });
        c.note(windows.size() + " windows measured: " + windows);
        c.check(windows.containsAll(ONE_LOOK), "not every window of " + ONE_LOOK + " was measured");
        c.check(windows.size() >= (Mod.isCheat() ? 40 : 30), "only " + windows.size() + " windows are built on the one shared window");
        seen.forEach((what, values) -> {
            c.note(what + ": " + (values.size() == 1 ? values.keySet() : values));
            if (values.size() > 1) {
                c.problem(what + " is not the same on every window: " + values);
            }
        });
    }

    /** True for a screen built on the mod's one shared window; on a jar without it, for the windows it was made for. */
    private static boolean shared(String rel) {
        return ONE_LOOK.contains(rel) || Mod.has(WINDOW) && Mod.cls(WINDOW).isAssignableFrom(Mod.cls(rel));
    }

    /** Shows {@code s}; false, and a problem, when it does not stay up. */
    private static boolean open(UiCase c, Screen s, String at) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, s);
            return null;
        });
        c.ticks(4);
        if (c.onClient(mc -> McCompat.screen(mc) == s)) {
            return true;
        }
        c.problem(at + " did not stay open");
        return false;
    }

    private static void look(UiCase c, Map<String, Map<String, List<String>>> seen, String at, Screen s, boolean exact) {
        c.onClient(mc -> measure(c, s, at, exact)).forEach((what, value) -> seen.computeIfAbsent(what, k -> new java.util.TreeMap<>())
                .computeIfAbsent(value, k -> new ArrayList<>()).add(at));
    }

    /** A text as drawn: its box {x0, y0, x1, y1}, without what a scroll area cuts off. */
    private record Run(String text, float[] box) {
        boolean meets(float x0, float y0, float x1, float y1) {
            return box[0] < x1 - 1 && x0 < box[2] - 1 && box[1] < y1 - 2 && y0 < box[3] - 2;
        }

        boolean within(float x0, float y0, float x1, float y1) {
            return box[0] >= x0 && box[1] >= y0 && box[2] <= x1 && box[3] <= y1;
        }
    }

    /**
     * What must be alike on every window ({@code exact}: the heights of its boxes and buttons too), and a problem for each
     * control outside the padding or over another and for each text that is not readable where it stands.
     */
    private static Map<String, String> measure(UiCase c, Screen s, String at, boolean exact) {
        Map<String, String> out = new java.util.TreeMap<>();
        int[] p = (int[]) Mod.call(s, "themedPanelBounds");
        AbstractWidget back = control(s, "Back");
        out.put("Back's box in the panel", back == null ? "none" : box(back, p));
        List<Run> runs = new ArrayList<>();
        net.minecraft.client.renderer.state.gui.GuiRenderState state = new net.minecraft.client.renderer.state.gui.GuiRenderState();
        s.extractRenderStateWithTooltipAndSubtitles(
                new net.minecraft.client.gui.GuiGraphicsExtractor(Minecraft.getInstance(), state, -1, -1), -1, -1, 0.5f);
        state.forEachText(t -> {
            float[] b = TextRuns.screenBox(t, 1);
            if (t.scissor != null) {
                b = new float[]{Math.max(b[0], t.scissor.left()), Math.max(b[1], t.scissor.top()),
                        Math.min(b[2], t.scissor.right()), Math.min(b[3], t.scissor.bottom())};
            }
            if (!TextRuns.string(t).isBlank() && b[0] < b[2] && b[1] < b[3]) {
                runs.add(new Run(TextRuns.string(t), b));
            }
        });
        String title = Mod.has(WINDOW) ? ChatFormatting.stripFormatting((String) Mod.field(s, "heading")) : s.getTitle().getString();
        // The leftmost: a title with a shadow is two texts, the shadow a unit to the right.
        Run drawn = runs.stream().filter(r -> r.box[1] < p[1] + 26 && r.text.equals(title))
                .min(java.util.Comparator.comparingDouble(r -> r.box[0])).orElse(null);
        out.put("The title's place in the panel", drawn == null ? "not drawn"
                : (int) drawn.box[0] - p[0] + "," + ((int) drawn.box[1] - p[1]));
        List<AbstractWidget> all = new ArrayList<>();
        for (GuiEventListener l : s.children()) {
            if (l instanceof AbstractWidget w && w.visible && w != back) {
                all.add(w);
            }
        }
        int boxLeft = Integer.MAX_VALUE;
        for (int i = 0; i < all.size(); i++) {
            AbstractWidget w = all.get(i);
            boolean text = w instanceof net.minecraft.client.gui.components.EditBox;
            if (exact) {
                String height = String.valueOf(w.getHeight());
                String was = out.putIfAbsent(text ? "Text box height" : "Button height", height);
                if (was != null && !was.equals(height)) {
                    c.problem(at + ": \"" + label(w) + "\" is " + height + " high beside others of " + was);
                }
                boxLeft = text ? Math.min(boxLeft, w.getX() - p[0]) : boxLeft;
            }
            if (w.getX() < p[0] + 8 || w.getY() < p[1] + 26 || w.getX() + w.getWidth() > p[0] + p[2] - 8
                    || w.getY() + w.getHeight() > p[1] + p[3] - 8) {
                c.problem(at + ": \"" + label(w) + "\" is outside the padding: " + box(w, p) + " in a panel of " + p[2] + "x" + p[3]);
            }
            for (int j = i + 1; j < all.size(); j++) {
                AbstractWidget o = all.get(j);
                if (w.getX() < o.getX() + o.getWidth() && o.getX() < w.getX() + w.getWidth() && w.getY() < o.getY() + o.getHeight()
                        && o.getY() < w.getY() + w.getHeight()) {
                    c.problem(at + ": \"" + label(w) + "\" lies over \"" + label(o) + "\"");
                }
            }
        }
        if (boxLeft != Integer.MAX_VALUE) {
            out.put("The first text box, from the panel's left", String.valueOf(boxLeft));
        }
        if (back != null) {
            all.add(back);
        }
        List<String> cut = new ArrayList<>();
        for (int i = 0; i < runs.size(); i++) {
            Run r = runs.get(i);
            if (r.text.endsWith("...") || r.text.endsWith("\u2026")) {
                cut.add(r.text);
            }
            if (!r.within(p[0] + 4, p[1] + 4, p[0] + p[2] - 3, p[1] + p[3] - 3)) {
                c.problem(at + ": \"" + r.text + "\" is outside the panel: " + place(r, p) + " in " + p[2] + "x" + p[3]);
            }
            for (AbstractWidget w : all) {
                float x = w.getX();
                float y = w.getY();
                if (r.meets(x, y, x + w.getWidth(), y + w.getHeight())
                        && !r.within(x - 1, y - 2, x + w.getWidth() + 1, y + w.getHeight() + 2)) {
                    c.problem(at + ": \"" + r.text + "\" (" + place(r, p) + ") runs under \"" + label(w) + "\" (" + box(w, p) + ")");
                }
            }
            for (int j = i + 1; j < runs.size(); j++) {
                Run o = runs.get(j);
                if (!o.text.equals(r.text) && r.meets(o.box[0], o.box[1], o.box[2], o.box[3])) {
                    c.problem(at + ": \"" + r.text + "\" (" + place(r, p) + ") and \"" + o.text + "\" (" + place(o, p)
                            + ") are drawn over each other");
                }
            }
        }
        if (!cut.isEmpty()) {
            c.note(at + ": cut short: " + cut);
        }
        return out;
    }

    private static String place(Run r, int[] p) {
        return String.format(java.util.Locale.ROOT, "%.0f,%.0f to %.0f,%.0f", r.box[0] - p[0], r.box[1] - p[1], r.box[2] - p[0],
                r.box[3] - p[1]);
    }

    private static String box(AbstractWidget w, int[] p) {
        return (w.getX() - p[0]) + "," + (w.getY() - p[1]) + " " + w.getWidth() + "x" + w.getHeight();
    }

    private static AbstractWidget control(Screen s, String label) {
        for (GuiEventListener l : s.children()) {
            if (l instanceof AbstractWidget w && w.visible && label(w).equals(label)) {
                return w;
            }
        }
        return null;
    }

    // ---- 1223-ui-gallery --------------------------------------------------------------------------------------------

    /** Named in the filter: an empty one asks for every other case, never for these. */
    static boolean wanted() {
        return UiCase.anySelected(CASES) && System.getProperty("testkit.scenario", "").contains(NAME);
    }

    /** Runs {@code body} in {@code theme} with the sample data, on this canvas ({@link #CANVASES}) with Auto Scale off, and puts
     *  everything back after. */
    private static void canvas(UiCase c, String theme, int[] size, Fill body) throws Exception {
        int[] window = HudEditorCases.windowSize(c);
        int gui = c.onClient(mc -> mc.options.guiScale().get());
        Object hud = c.onClient(mc -> Mod.cfg("hud.HudConfig"));
        boolean auto = c.onClient(mc -> (Boolean) Mod.call(hud, "isAutoScale"));
        String themeBefore = c.onClient(mc -> MenuACases.themeName());
        Object map = c.onClient(mc -> Mod.cfg("livemap.LiveMapConfig"));
        String mapTheme = c.onClient(mc -> String.valueOf(Mod.call(map, "getMapTheme")));
        int scheme = c.onClient(mc -> (Integer) Mod.call(map, "newScheme"));
        Object ap3 = Mod.isCheat() ? c.onClient(mc -> Mod.cfg("ap3.Ap3Config")) : null;
        String chains = ap3 == null ? null : (String) Mod.call(ap3, "getChainsFile");
        boolean force = ap3 != null && (Boolean) Mod.staticCall("ap3.Ap3Feature", "isForceDungeon");
        try {
            c.onClient(mc -> {
                Mod.call(hud, "setAutoScale", false);
                return null;
            });
            HudEditorCases.setWindow(c, size[0], size[1], size[2]);
            OnlineLook1222Cases.theme(c, theme);
            sampleData(c);
            body.run();
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                Mod.call(hud, "setAutoScale", auto);
                Mod.call(map, "deleteScheme", scheme);
                Mod.call(map, "setMapThemeName", mapTheme);
                if (ap3 != null) {
                    ((Path) Mod.staticCall("ap3.Ap3Store", "file")).toFile().delete();
                    Mod.call(ap3, "setChainsFile", chains);
                    Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", force);
                    Mod.staticCall("ap3.Ap3Store", "reload");
                }
                return null;
            });
            OnlineLook1222Cases.theme(c, themeBefore);
            HudEditorCases.restoreWindow(c, window, gui);
        }
    }

    /** What is done with a screen: its class, its name in the pictures and the screen itself, not opened yet. */
    @FunctionalInterface
    private interface Visit {
        void at(String rel, String name, Screen s) throws Exception;
    }

    /** Builds every screen whose class {@code wanted} takes, one after the other. */
    private static void each(UiCase c, Deny deny, java.util.function.Predicate<String> wanted, Visit visit) throws Exception {
        for (JsonElement e : deny.screens.getAsJsonArray("screens")) {
            JsonObject spec = e.getAsJsonObject();
            String rel = spec.get("class").getAsString();
            if (SKIP.contains(rel) || !Mod.has(rel) || !wanted.test(rel)) {
                continue;
            }
            for (ScreenSweep.Built b : c.onClient(mc -> ScreenSweep.construct(c, mc, rel, spec))) {
                visit.at(rel, b.label(), b.screen());
            }
        }
        for (Map.Entry<String, Function<Minecraft, Object>> e : specials().entrySet()) {
            String rel = e.getKey().split(" ")[0];
            if (!Mod.has(rel) || !wanted.test(rel)) {
                continue;
            }
            Screen s = null;
            try {
                s = (Screen) c.onClient(e.getValue());
            } catch (Throwable t) {
                c.note(e.getKey() + ": not built, " + UiCase.describe(t));
            }
            if (s != null) {
                visit.at(rel, e.getKey(), s);
            }
        }
    }

    static void gallery(UiCase c, Deny deny, String theme) throws Exception {
        StringBuilder boxes = new StringBuilder("screen\tkind\tlabel\tx\ty\tw\th\n");
        List<int[]> sizes = theme.equals("AMBER") ? List.of(CANVASES[0], CANVASES[1], new int[]{1280, 960, 4}) : List.of(CANVASES[0]);
        canvas(c, theme, CANVASES[0], () -> {
            for (int[] size : sizes) {
                HudEditorCases.setWindow(c, size[0], size[1], size[2]);
                String as = size == CANVASES[0] ? theme : theme + size[1] / size[2];
                StringBuilder to = size == CANVASES[0] ? boxes : new StringBuilder(boxes.substring(0, boxes.indexOf("\n") + 1));
                each(c, deny, ScreenGallery1223Cases::chosen, (rel, name, s) -> {
                    shoot(c, as, name, s, to);
                    for (String[] state : STATES) {
                        if (state[0].equals(rel)) {
                            press(c, s, state[1]);
                            shoot(c, as, name + "+" + state[1], c.onClient(McCompat::screen), to);
                        }
                    }
                });
                Path out = Report.dir().resolve("screens").resolve("gallery-" + as.toLowerCase(java.util.Locale.ROOT) + ".tsv");
                Files.createDirectories(out.getParent());
                Files.writeString(out, to);
            }
        });
    }

    private static boolean chosen(String rel) {
        String only = System.getenv("TESTKIT_GALLERY");
        if (only == null || only.isBlank()) {
            return true;
        }
        for (String part : only.split(",")) {
            if (rel.toLowerCase(java.util.Locale.ROOT).contains(part.trim().toLowerCase(java.util.Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static void shoot(UiCase c, String theme, String name, Screen s, StringBuilder boxes) {
        try {
            c.onClient(mc -> {
                if (McCompat.screen(mc) != s) {
                    McCompat.setScreen(mc, s);
                }
                return null;
            });
            c.ctx().getInput().setCursorPos(2, 2);
            c.ticks(8);
            String shot = "gallery-" + theme.toLowerCase(java.util.Locale.ROOT) + "-" + name;
            Report.screenshot(shot, c.ctx().takeScreenshot(Report.fileName(shot)));
            String controls = c.onClient(mc -> describe(name, McCompat.screen(mc)));
            boxes.append(controls);
        } catch (Throwable t) {
            c.note(name + ": no picture, " + UiCase.describe(t));
        }
    }

    /** The panel and every visible control of the screen that is up. */
    private static String describe(String name, Screen s) {
        StringBuilder out = new StringBuilder();
        if (s == null) {
            return name + "\tclosed\t\t0\t0\t0\t0\n";
        }
        row(out, name, "canvas", s.getClass().getSimpleName(), 0, 0, s.width, s.height);
        try {
            int[] b = (int[]) Mod.call(s, "themedPanelBounds");
            if (b != null) {
                row(out, name, "panel", "", b[0], b[1], b[2], b[3]);
            }
        } catch (Throwable notThemed) {
            // a screen with its own look has no panel to report
        }
        for (GuiEventListener l : s.children()) {
            if (l instanceof AbstractWidget w && w.visible) {
                row(out, name, w.getClass().getSimpleName(), label(w), w.getX(), w.getY(), w.getWidth(), w.getHeight());
            }
        }
        return out.toString();
    }

    private static void row(StringBuilder out, String name, String kind, String label, int x, int y, int w, int h) {
        out.append(name).append('\t').append(kind).append('\t').append(label.replaceAll("\\s+", " ")).append('\t').append(x)
                .append('\t').append(y).append('\t').append(w).append('\t').append(h).append('\n');
    }

    private static String label(AbstractWidget w) {
        String plain = ChatFormatting.stripFormatting(w.getMessage().getString());
        return plain == null ? "" : plain.trim();
    }

    /** Presses the control with this label, or the point "@x,y" from the panel's top left corner. */
    private static void press(UiCase c, Screen s, String what) {
        c.onClient(mc -> {
            if (what.startsWith("@")) {
                String[] at = what.substring(1).split(",");
                int[] b = (int[]) Mod.call(s, "themedPanelBounds");
                MenuACases.press(s, b[0] + Integer.parseInt(at[0]), b[1] + Integer.parseInt(at[1]));
                return null;
            }
            for (GuiEventListener l : new ArrayList<>(s.children())) {
                if (l instanceof AbstractWidget w && w.visible && label(w).equals(what)) {
                    MenuACases.press(s, w.getX() + w.getWidth() / 2.0, w.getY() + w.getHeight() / 2.0);
                    return null;
                }
            }
            c.note(s.getClass().getSimpleName() + ": no control \"" + what + "\" to press");
            return null;
        });
        c.ticks(4);
    }

    /** Screens allow-screens.json cannot build: each needs more than plain arguments. The name is its class, then what is in it. */
    private static Map<String, Function<Minecraft, Object>> specials() {
        Map<String, Function<Minecraft, Object>> out = new java.util.LinkedHashMap<>();
        out.put("bosssim.BossStartScreen", mc -> make("bosssim.BossStartScreen", (Object) null));
        out.put("roomsim.SimSessionEndedScreen", mc -> make("roomsim.SimSessionEndedScreen", "the owner left"));
        out.put("luck.LuckScreen", mc -> make("luck.LuckScreen", (Object) null));
        out.put("fastleap.QueueLeapScreen", mc -> make("fastleap.QueueLeapScreen", List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M")));
        out.put("accounts.gui.AccountProxyConfigScreen", mc -> make("accounts.gui.AccountProxyConfigScreen", null,
                make("accounts.core.PrismAccount", "069a79f444e94726a5befca90e38aaf5", "Alice_L", "", "",
                        Mod.enumValue("accounts.core.PrismAccount$Source", "PRISM"), "", 0L)));
        out.put("invsort.InvSortLoadoutPick", mc -> make("invsort.InvSortLoadoutPick",
                make("invsort.InventorySorterScreen", (Object) null), 0));
        out.put("invsort.SortingInventoryScreen", mc -> make("invsort.SortingInventoryScreen", mc.player));
        out.put(ROUTE_EDITOR, mc -> make(ROUTE_EDITOR, null, null));
        for (int i = 0; i < AP3_NODES.size(); i++) {
            int node = i;
            out.put("ap3.Ap3EditScreen " + AP3_NODES.get(i), mc -> make("ap3.Ap3EditScreen", null, node));
        }
        out.put("intro.IntroScreen", mc -> make("intro.IntroScreen", (Object) null));
        out.put("screenshotcopy.ScreenshotEditorScreen", mc -> {
            try (var files = Files.list(Report.dir().resolve("screens"))) {
                return make("screenshotcopy.ScreenshotEditorScreen",
                        files.filter(p -> p.toString().endsWith(".png")).findFirst().orElseThrow());
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        return out;
    }

    /** Shows the Auto Routes node editor on a node of this type while {@code look} runs. It needs the route of the room you stand
     *  in: a recording lends it one, within one client task, since the next tick ends a recording outside a dungeon. */
    @SuppressWarnings("unchecked")
    private static void routeNode(Minecraft mc, String type, java.util.function.Consumer<Screen> look) {
        String recorder = "autoroutes.RouteRecorder";
        Object route = make("autoroutes.Route", "Cathedral-6");
        Object node = make("autoroutes.RouteNode", Mod.enumValue("autoroutes.RouteNode$Type", type), 12.5, 70.0, -8.5, 90f, 12f, 0);
        ((List<Object>) Mod.call(route, "nodes")).add(node);
        Mod.setField(recorder, "route", route);
        Mod.setField(recorder, "frame", make("autoroutes.RouteCoords$Frame", "Cathedral-6", 0, 0, 0));
        Mod.setField(recorder, "recording", true);
        try {
            Screen s = (Screen) make(ROUTE_EDITOR, route, node);
            McCompat.setScreen(mc, s);
            look.accept(s);
        } finally {
            Mod.staticCall(recorder, "discard");
            McCompat.setScreen(mc, null);
        }
    }

    /** The first declared constructor that takes these arguments. */
    private static Object make(String rel, Object... args) {
        next:
        for (Constructor<?> k : Mod.cls(rel).getDeclaredConstructors()) {
            Class<?>[] types = k.getParameterTypes();
            if (types.length != args.length) {
                continue;
            }
            for (int i = 0; i < args.length; i++) {
                if (args[i] != null && !java.lang.invoke.MethodType.methodType(types[i]).wrap().returnType().isInstance(args[i])) {
                    continue next;
                }
            }
            try {
                k.setAccessible(true);
                return k.newInstance(args);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot build " + rel + ": " + UiCase.describe(e), e);
            }
        }
        throw new AssertionError("no constructor of " + rel + " takes " + args.length + " such argument(s)");
    }

    @FunctionalInterface
    private interface Fill {
        void run() throws Exception;
    }

    private static void fill(UiCase c, String what, Fill f) {
        c.onClient(mc -> {
            try {
                f.run();
            } catch (Throwable t) {
                c.note("sample data for " + what + ": " + UiCase.describe(t));
            }
            return null;
        });
    }

    /** Invented entries for the screens that are empty without them. */
    @SuppressWarnings("unchecked")
    private static void sampleData(UiCase c) {
        long now = System.currentTimeMillis();
        fill(c, "reminders", () -> {
            Object cfg = Mod.cfg("qol.RemindersConfig");
            Mod.call(cfg, "setEnabled", true);
            List<Object> live = (List<Object>) Mod.call(cfg, "reminders");
            List<Object> past = (List<Object>) Mod.call(cfg, "past");
            live.clear();
            past.clear();
            String[] text = {"Check the forge", "Booster cookie runs out", "Collect minion coins", "Farming contest starts soon",
                    "Buy the auction before it ends"};
            for (int i = 0; i < text.length; i++) {
                live.add(make("qol.RemindersConfig$Reminder", now + (i * i + 1) * 1500_000L, text[i], i % 2 == 0,
                        i == 3 ? "8:15 PM" : (i + 1) * 25 + "m", i == 3));
                past.add(make("qol.RemindersConfig$Reminder", now - (i + 1) * 3_600_000L, text[i], i % 2 == 0, "30m", false));
            }
        });
        fill(c, "stun spots", () -> {
            Object cfg = Mod.cfg("thorn.ThornConfig");
            for (int i = 0; ((List<?>) Mod.call(cfg, "getStunSpots")).size() < 4; i++) {
                Mod.call(cfg, "addStunSpot", make("thorn.ThornConfig$StunSpot", 5.5 + i * 9, 69.0, 3.5 - i * 6, "Stun " + (i + 1),
                        i == 2 ? "M4" : "ANY"));
            }
        });
        fill(c, "auto sell", () -> Mod.call(Mod.cfg("autosell.AutoSellConfig"), "addDefaults"));
        if (Mod.isCheat()) {
            fill(c, "AP3 nodes", () -> {
                Mod.call(Mod.cfg("ap3.Ap3Config"), "setChainsFile", "testkit-gallery-1223");
                Mod.staticCall("ap3.Ap3Feature", "setForceDungeon", true);
                StringBuilder nodes = new StringBuilder();
                for (String type : AP3_NODES) {
                    nodes.append(nodes.isEmpty() ? "" : ",").append("{\"type\":\"").append(type)
                            .append("\",\"x\":100.5,\"y\":115.0,\"z\":41.5,\"width\":2.0,\"length\":1.0}");
                }
                Path file = (Path) Mod.staticCall("ap3.Ap3Store", "file");
                Files.createDirectories(file.getParent());
                Files.writeString(file, "{\"version\":2,\"chains\":{\"BOSS\":{\"class\":\"\",\"nodes\":[" + nodes + "]}}}");
                Mod.staticCall("ap3.Ap3Store", "reload");
            });
        }
        fill(c, "online", () -> Mod.staticCall("onlinecount.OnlineScreen", "setFixtureForTest", "{\"total\":31,\"byLocation\":"
                + "[[\"Dungeon Hub\",9],[\"Catacombs\",8],[\"Hub\",5],[\"Private Island\",4],[\"Garden\",3],[\"Not in SkyBlock\",2]]}"));
        fill(c, "best friends", () -> {
            for (int i = 0; i < 6; i++) {
                Object r = Mod.staticCall("social.BestFriendsStore", "getOrCreate", new UUID(7L, i + 1L),
                        List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P", "Faye_R").get(i));
                Mod.setField(r, "totalPartyMs", (6 - i) * 7_900_000L);
                Mod.setField(r, "firstPartiedAtMs", now - 40L * 86_400_000L);
                Mod.setField(r, "lastPartiedAtMs", now - i * 86_400_000L);
                ((Map<String, Integer>) Mod.field(r, "dungeonRunsByFloor")).putAll(Map.of("F7", 14 - i, "M4", 3 + i));
            }
        });
        fill(c, "friends", () -> {
            List<Object> friends = new ArrayList<>();
            for (int i = 0; i < 9; i++) {
                friends.add(make("social.FriendsListSync$ParsedFriend", List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P",
                        "Faye_R", "Gus_T", "Hana_K", "Ivan_O").get(i), i < 5, i < 5 ? "SkyBlock - Dungeon Hub" : "Offline"));
            }
            Mod.staticCall("social.FriendsListSync", "applySync", friends, false);
        });
        fill(c, "parties", () -> {
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                list.append(i == 0 ? "" : ",").append("{\"id\":\"dddddddd000").append(i).append("\",\"leader\":\"")
                        .append(List.of("Alice_L", "Bob_J", "Carl_Z", "Dora_M", "Evan_P", "Faye_R").get(i))
                        .append("\",\"leaderUuid\":\"00000000-0000-0000-0000-00000000000").append(i + 1)
                        .append("\",\"verified\":true,\"category\":\"dungeons\",\"activity\":\"").append(i % 2 == 0 ? "F7" : "M4")
                        .append("\",\"note\":\"").append(i % 2 == 0 ? "s+ only" : "chill runs, any class")
                        .append("\",\"reqs\":{\"cata\":").append(30 + i).append("},\"size\":").append(1 + i % 4)
                        .append(",\"max\":5,\"source\":\"mod\",\"ageMs\":").append(40_000 * (i + 1)).append("}");
            }
            Mod.call(Mod.cfg("lfg.LfgConfig"), "setEnabled", true);
            Mod.staticCall("lfg.LfgFeature", "onListingsForTest", "dungeons", "{\"listings\":[" + list + "]}");
        });
        fill(c, "carries", () -> Mod.staticCall("carrytracker.CarryTracker", "warm", (Object) null));
        c.ticks(10);
        fill(c, "carries", () -> {
            Mod.call(Mod.cfg("carrytracker.CarryTrackerConfig"), "setEnabled", true);
            Runnable nothing = () -> { };
            String[] who = {"Alice_L", "Bob_J", "Carl_Z", "Dora_M"};
            for (int i = 0; i < who.length; i++) {
                String why = (String) Mod.staticCall("carrytracker.CarryTracker", "add", who[i], 5 * (i + 1), i == 1 ? "F7" : "M4",
                        i == 1 ? 300 : 270, i == 3 ? 0 : 5, i == 3 ? 0L : 2_500_000L * (i + 1), nothing);
                if (why != null && !why.contains("already")) {
                    c.note("carry " + who[i] + ": " + why);
                }
            }
        });
        c.ticks(10);
        fill(c, "carries", () -> {
            for (int i = 0; i < 3; i++) {
                Mod.staticCall("carrytracker.CarryTracker", "adjust", "Alice_L", 1, (Runnable) () -> { });
                Mod.staticCall("carrytracker.CarryTracker", "adjust", "Bob_J", 1, (Runnable) () -> { });
            }
        });
        c.ticks(10);
    }
}
