package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.StringWidget;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * Rows that come and go with another row (mod menurows-1222).
 * <ul>
 *   <li>1222-ui-search-mode-rows: walks every tab with its switches on, steps each selector through its values, and
 *       compares the rows on the page with the rows the menu search reads: a row that shows for one value only must be
 *       found at every value, and the press that brings it must ask for a rebuild. {@link #ROWS} names the rows that
 *       were left out, so the walk cannot pass by seeing nothing.</li>
 *   <li>1222-ui-legit-dependents: in Blood Rush Helper, Door Keys, King Relics and Wither Doors the rows of a switch that
 *       is off are hidden in BOTH builds (the legit one returned before it hid them). Pictures of each page both ways.</li>
 *   <li>1222-ui-spotify-f5-colors: the F5 color rows, in Spotify and in Player Cosmetics, show only while some F5 line can
 *       be drawn (My Lyrics, Song, or another player's line).</li>
 * </ul>
 */
final class ModeRowsCases {

    private ModeRowsCases() {
    }

    /** "tab | rows": each was missing from the menu search while a selector (or an opposite switch) hid it. */
    private static final String[] ROWS = {
        "AbilityCooldownTab|Ember Rod (30s);Staff of the Volcano (30s)",
        "Ap3Tab|Chain Color;Current Node Color;Fixed Label Color",
        "AutoBloodCampTab|Look Speed;Freecam Mode;Human Turn Paths",
        "AutoI4Tab|Rotation Time;Predictions;Prefire Lead;Class;Player;Backup;Backup Class;Backup player",
        "AutoKickTab|Fixed Floor",
        "AutoMaskTab|Return To Slot",
        "AutoPuzzlesTab|Ice Fill Delay",
        "AutoSimonSaysTab|Click Delay;Delay Randomization;Timer Target;Stim;Momentum",
        "AutoTerminalTab|Cursor Speed;Reaction Time;Miss Chance;Overshoot Chance;Hide Mouse Cursor;Melody Lookahead",
        "ChatHistoryTab|History Limit",
        "CosmeticsTab|Rank Color;Rank text;Plus Color;Head Color;Middle Color;Tail Color",
        "CrosshairTab|Center Dot;Length;Thickness;Gap;Dot Size;Circle Radius;Circle Thickness;Separate Dot Color;Dot Color;"
                + "Spread Amount;Entity Color;Block Color",
        "CustomMageBeamTab|Fade Color",
        "DoorHelpersTab|Range;Triggerbot Delay",
        "DoorKeysTab|Circle Thickness;Circle Height",
        "FullBlockTab|Width;Height;Length",
        "GyroOverlayTab|Line Width",
        "HeldItemTab|Swing Speed;Swing Range",
        "HeldOutlineTab|Outline Side;Fill Color",
        "ItemRarityTab|Outline Width",
        "LividSolverTab|Highlight Color",
        "MobEspTab|Line Width;Room Margin;Range",
        "P3NavTab|Gate Line Width;Highlight Line Width",
        "ShortsTab|URL",
        "ThornTab|Thorn ESP Line Width",
        "VoiceToTextTab|Push-to-Talk Key;Silence Before Send",
    };

    /** "tab|row": the row's own name follows the selector, and the search reads the current one (as Shorts' "Sign in to"). */
    private static final Set<String> RENAMED = Set.of("DoorKeysTab|Blood Circle Color", "DoorKeysTab|Wither Circle Color",
            "DoorKeysTab|Blood Sphere Color", "DoorKeysTab|Wither Sphere Color", "FastLeapTab|Set Class Targets >",
            "FastLeapTab|Set Class Targets (in use) >", "FastLeapTab|Universal Targets >", "FastLeapTab|Universal Targets (in use) >");

    /** Not stepped: a menu theme's pictures and music are downloaded when it is picked. */
    private static final Set<String> SKIP = Set.of("MenuThemeTab");

    /** More values than any selector has; a longer ring is left where it is (every file is put back at the end). */
    private static final int MAX_RING = 60;

    // ---- 1222-ui-search-mode-rows --------------------------------------------------------------------------------------

    static void searchRows(UiCase c, Deny deny) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("the list also names cheat rows");
            return;
        }
        Map<String, Walk> walks = new LinkedHashMap<>();
        List<String> errors = everyTab(c, tab -> {
            Walk w = new Walk(tab, deny);
            walks.put(w.name, w);
            w.run();
        });
        judge(walks, errors, c::note, c::problem);
        c.check(c.problemCount() == 0, c.problemCount() + " problem(s), listed above");
    }

    /** Everything the walk says about the menu; apart from the client, so it can be run on any set of walked tabs. */
    static void judge(Map<String, Walk> walks, List<String> errors, java.util.function.Consumer<String> note,
            java.util.function.Consumer<String> problem) {
        int selectors = 0;
        int states = 0;
        int gated = 0;
        for (Walk w : walks.values()) {
            selectors += w.stepped.size();
            states += w.states();
            Set<String> mine = w.gatedRows();
            gated += mine.size();
            if (!mine.isEmpty()) {
                System.out.println("[moderows] " + w.name + ": " + mine);
            }
            for (String miss : w.unfound()) {
                problem.accept(w.name + ": " + miss);
            }
            for (String quiet : w.quiet) {
                problem.accept(w.name + ": " + quiet);
            }
        }
        errors.forEach(e -> problem.accept("not walked: " + e));
        for (String entry : ROWS) {
            String tab = entry.substring(0, entry.indexOf('|'));
            Walk w = walks.get(tab);
            if (w == null) {
                problem.accept("no tab " + tab + " in the menu");
                continue;
            }
            List<String> seen = new ArrayList<>();
            for (String row : entry.substring(tab.length() + 1).split(";")) {
                String at = w.missingFromSearch(row);
                if (at != null) {
                    problem.accept(tab + ": the search does not find '" + row + "' at " + at);
                } else if (w.gatedRows().contains(row)) {
                    seen.add(row);
                }
            }
            if (seen.isEmpty()) {
                note.accept(tab + ": found at every value, though this walk never saw them hidden: " + entry);
            }
        }
        note.accept(walks.size() + " tabs, " + selectors + " selectors, " + states + " states, " + gated
                + " rows that one value shows and another hides");
        if (walks.size() < 150 || selectors < 150 || gated < 60) {
            problem.accept("the walk did not cover the menu: " + walks.size() + " tabs, " + selectors + " selectors, "
                    + gated + " rows that come and go");
        }
    }

    /** One tab's states: which rows its page showed in each, and which the search read. */
    static final class Walk {
        private final Object tab;
        private final Deny deny;
        final String name;
        private final int[] rebuilds = new int[1];
        private final Runnable rebuild = () -> rebuilds[0]++;
        /** With every switch on: state name to {rows shown, rows found}. */
        private final Map<String, List<Set<String>>> main = new LinkedHashMap<>();
        /** With one switch pressed: switch name to its own states. */
        private final Map<String, Map<String, List<Set<String>>>> pressed = new LinkedHashMap<>();
        final Set<String> stepped = new LinkedHashSet<>();
        /** Presses that changed the page's rows without asking for a rebuild. */
        final List<String> quiet = new ArrayList<>();

        Walk(Object tab, Deny deny) {
            this.tab = tab;
            this.deny = deny;
            this.name = tab.getClass().getSimpleName();
        }

        void run() {
            Mod.staticCall("util.SkyblockGate", "setEnabled", false); // the walk itself turns Skyblock Only on in its tab
            Set<String> tried = new HashSet<>();
            for (AbstractWidget w = offSwitch(tried); w != null; w = offSwitch(tried)) {
                press(ModeRowsCases.name(w));
            }
            record(main, "every switch on");
            if (SKIP.contains(name)) {
                return;
            }
            stepAll(main);
            for (String sw : labels(page(), ModeRowsCases::isSwitch)) {
                if (deny.button(sw) != null) {
                    continue;
                }
                Map<String, List<Set<String>>> its = new LinkedHashMap<>();
                press(sw);
                record(its, "'" + sw + "' pressed");
                stepAll(its);
                press(sw);
                pressed.put(sw, its);
            }
        }

        private AbstractWidget offSwitch(Set<String> tried) {
            for (AbstractWidget w : page()) {
                String l = ModeRowsCases.name(w);
                if (isSwitch(w) && !(Boolean) Mod.call(w, "isOn") && deny.button(l) == null && tried.add(l)) {
                    return w;
                }
            }
            return null;
        }

        /** Steps every selector on the page once through its values, those that one value brings in included. */
        private void stepAll(Map<String, List<Set<String>>> states) {
            for (String l = nextSelector(); l != null; l = nextSelector()) {
                step(states, l);
            }
        }

        private String nextSelector() {
            for (String l : labels(page(), ModeRowsCases::isSelector)) {
                if (deny.button(l) == null && !stepped.contains(l)) {
                    stepped.add(l);
                    return l;
                }
            }
            return null;
        }

        private void step(Map<String, List<Set<String>>> states, String selector) {
            String start = value(selector);
            for (int i = 0; i < MAX_RING; i++) {
                press(selector);
                String now = value(selector);
                if (now == null || now.equals(start)) {
                    return;
                }
                record(states, now);
                stepAll(states);
            }
        }

        private void press(String label) {
            for (AbstractWidget w : page()) {
                if ((isSwitch(w) || isSelector(w)) && ModeRowsCases.name(w).equals(label)) {
                    Set<String> before = names(page());
                    boolean card = isCardSwitch(label);
                    int asked = rebuilds[0];
                    Mod.call(w, "press");
                    boolean quietPress = rebuilds[0] == asked;
                    Set<String> after = names(page());
                    if (quietPress && !card && !before.equals(after)) {
                        Set<String> came = new TreeSet<>(after);
                        came.removeAll(before);
                        before.removeAll(after);
                        String line = "'" + label + "' does not redraw the page when pressed (rows that come " + came
                                + ", go " + before + ")";
                        if (!quiet.contains(line)) {
                            quiet.add(line);
                        }
                    }
                    return;
                }
            }
        }

        /** The one switch the card itself stands for: its row is not drawn, the drawer's own switch redraws the page. */
        private boolean isCardSwitch(String label) {
            List<?> card = (List<?>) Mod.call(tab, "masterToggles", page());
            return card.size() == 1 && ModeRowsCases.name((AbstractWidget) card.get(0)).equals(label);
        }

        private String value(String selector) {
            for (AbstractWidget w : page()) {
                if (isSelector(w) && ModeRowsCases.name(w).equals(selector)) {
                    return text(w);
                }
            }
            return null;
        }

        private void record(Map<String, List<Set<String>>> states, String state) {
            states.put(state, List.of(names(page()), found()));
        }

        @SuppressWarnings("unchecked")
        private List<AbstractWidget> page() {
            return (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 340, rebuild);
        }

        /** What the menu search lists for this tab, in lower case (a tab's extra texts have their own capitals). */
        @SuppressWarnings("unchecked")
        private Set<String> found() {
            Set<String> out = new HashSet<>();
            names((List<AbstractWidget>) Mod.call(tab, "searchScanWidgets")).forEach(n -> out.add(n.toLowerCase(Locale.ROOT)));
            ((List<String>) Mod.call(tab, "searchExtraTexts")).forEach(n -> out.add(n.toLowerCase(Locale.ROOT)));
            return out;
        }

        int states() {
            return main.size() + pressed.values().stream().mapToInt(Map::size).sum();
        }

        /** Rows some state shows and another hides while every switch is on. */
        Set<String> gatedRows() {
            Set<String> out = new TreeSet<>();
            for (List<Set<String>> s : main.values()) {
                for (List<Set<String>> o : main.values()) {
                    for (String row : s.get(0)) {
                        if (!o.get(0).contains(row)) {
                            out.add(row);
                        }
                    }
                }
            }
            for (Map<String, List<Set<String>>> its : pressed.values()) {
                for (List<Set<String>> s : its.values()) {
                    for (String row : s.get(0)) {
                        if (!main.values().iterator().next().get(0).contains(row)) {
                            out.add(row);
                        }
                    }
                }
            }
            return out;
        }

        /** The first state of the page with every switch on in which the search has no {@code row}; null when none. */
        String missingFromSearch(String row) {
            for (Map.Entry<String, List<Set<String>>> s : main.entrySet()) {
                if (!s.getValue().get(1).contains(row.toLowerCase(Locale.ROOT))) {
                    return s.getKey();
                }
            }
            return null;
        }

        /** Rows the page shows in one state and the search has not in another. A switch's own rows while it is OFF are not
         *  this walk's subject (it compares a pressed switch's rows with the search while every switch is on). */
        List<String> unfound() {
            Map<String, String> out = new LinkedHashMap<>();
            main.forEach((state, sets) -> {
                for (String row : sets.get(0)) {
                    String at = missingFromSearch(row);
                    if (at != null) {
                        out.putIfAbsent(row, "'" + row + "' shows at " + state + ", the search does not find it at " + at);
                    }
                }
            });
            pressed.forEach((sw, its) -> its.forEach((state, sets) -> {
                for (String row : sets.get(0)) {
                    String at = missingFromSearch(row);
                    if (at != null) {
                        out.putIfAbsent(row, "'" + row + "' shows at " + state + " with '" + sw + "' pressed, the search does not "
                                + "find it at " + at);
                    }
                    if (!sets.get(1).contains(row.toLowerCase(Locale.ROOT))) {
                        out.putIfAbsent(row, "'" + row + "' is on the page at " + state + " and not in the search");
                    }
                }
            }));
            out.keySet().removeIf(row -> RENAMED.contains(name + "|" + row) || row.startsWith("Sign in to "));
            return new ArrayList<>(out.values());
        }
    }

    private static boolean isSwitch(AbstractWidget w) {
        return w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch");
    }

    /** A pill that steps through values (left click forward, right click back). */
    private static boolean isSelector(AbstractWidget w) {
        return w.getClass().getSimpleName().equals("SettingsButtonWidget") && !isSwitch(w)
                && (Boolean) Mod.call(w, "isCycling");
    }

    private static String text(AbstractWidget w) {
        String t = ChatFormatting.stripFormatting(w.getMessage().getString());
        return t == null ? "" : t.strip();
    }

    /** A row's name as the menu search cuts it: the text before its first colon, a fold arrow dropped. */
    private static String name(AbstractWidget w) {
        String t = text(w);
        if (!t.isEmpty() && (t.charAt(0) == '\u25b6' || t.charAt(0) == '\u25bc')) {
            t = t.substring(1).strip();
        }
        int colon = t.indexOf(':');
        return colon > 0 ? t.substring(0, colon).strip() : t;
    }

    /** The names of the rows the search would list: no text lines, nothing longer than a setting's name. */
    private static Set<String> names(List<AbstractWidget> widgets) {
        Set<String> out = new LinkedHashSet<>();
        for (AbstractWidget w : widgets) {
            String n = name(w);
            if (!(w instanceof StringWidget) && w.visible && !n.isEmpty() && n.length() <= 48 && !n.contains(". ")) {
                out.add(n);
            }
        }
        return out;
    }

    private static List<String> labels(List<AbstractWidget> widgets, java.util.function.Predicate<AbstractWidget> which) {
        Set<String> out = new LinkedHashSet<>();
        for (AbstractWidget w : widgets) {
            if (which.test(w)) {
                out.add(name(w));
            }
        }
        return new ArrayList<>(out);
    }

    /** Runs {@code visit} for every tab in one go per tab (nothing ticks in between), off the Skyblock gate, and puts every
     *  setting back; returns what threw. */
    private static List<String> everyTab(UiCase c, java.util.function.Consumer<Object> visit) throws Exception {
        List<String> errors = new ArrayList<>();
        withSettingsKept(c, () -> {
            int tabs = c.onClient(mc -> MenuACases.leaves().size());
            for (int i = 0; i < tabs; i++) {
                int at = i;
                String err = c.onClient(mc -> {
                    Object tab = MenuACases.leaves().get(at);
                    try {
                        visit.accept(tab);
                        return null;
                    } catch (RuntimeException | AssertionError e) {
                        return tab.getClass().getSimpleName() + ": " + UiCase.describe(e);
                    } finally {
                        McCompat.setScreen(mc, null);
                    }
                });
                if (err != null) {
                    errors.add(err);
                }
            }
        });
        return errors;
    }

    private interface Body {
        void run() throws Exception;
    }

    /** {@code body} with the menu open anywhere; every config file and the Skyblock gate are put back after it. */
    private static void withSettingsKept(UiCase c, Body body) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        Object gate = c.onClient(mc -> {
            Object was = Mod.staticCall("util.SkyblockGate", "isEnabled");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            return was;
        });
        try {
            body.run();
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }

    // ---- 1222-ui-legit-dependents --------------------------------------------------------------------------------------

    /** As in {@link HideDependentsCases}: "tab | switches to turn on first | switch | rows it brings". */
    private static final String[] LEGIT = {
        "BloodRushHelperTab||Show Others' Spots|Others' Spots Color",
        "DoorKeysTab||Show Tracer|Tracer Thickness",
        "DoorKeysTab||Blood Key|Blood Circle Color",
        "DoorKeysTab||Wither Key|Wither Circle Color",
        "RelicHelpersTab|King Relics|Relic Spawn Timer|Relic Spawn Ticks",
        "WitherDoorsTab||Fairy Door|Fairy Door Color",
    };

    private static final String[] LEGIT_TABS = {"BloodRushHelperTab", "DoorKeysTab", "RelicHelpersTab", "WitherDoorsTab"};

    static void legitDependents(UiCase c) throws Exception {
        List<String> problems = new ArrayList<>();
        int[] done = new int[1];
        withSettingsKept(c, () -> {
            for (boolean on : new boolean[]{true, false}) {
                for (String tab : LEGIT_TABS) {
                    c.onClient(mc -> {
                        set(tab, on);
                        return null;
                    });
                    picture(c, tab, on);
                }
            }
            problems.addAll(c.onClient(mc -> legitProblems(done)));
        });
        c.note((Mod.isCheat() ? "cheat" : "legit") + " build: " + done[0] + " switches checked off and on");
        c.check(done[0] == LEGIT.length, "only " + done[0] + " of " + LEGIT.length + " switches were checked: "
                + String.join(" | ", problems));
        c.check(problems.isEmpty(), problems.size() + " problem(s): " + String.join(" | ", problems));
    }

    /** The rows of those tabs that show with their switch off, or are missing with it on; {@code done} counts the switches. */
    static List<String> legitProblems(int[] done) {
        for (String tab : LEGIT_TABS) {
            set(tab, true);
        }
        List<String> problems = new ArrayList<>();
        for (String entry : LEGIT) {
            String[] f = entry.split("\\|", -1);
            String why = HideDependentsCases.check(f, done);
            if (why != null) {
                problems.add(f[0] + " [" + f[2] + "] " + why);
            }
        }
        // Wither Doors' fill rows hang on two selectors instead of a switch.
        List<String> wrong = new ArrayList<>();
        pick("WitherDoorsTab", "Style", "Outline");
        wrong.addAll(rows("WitherDoorsTab", false, "Fill Opacity", "Fill Color", "Custom Fill Color"));
        pick("WitherDoorsTab", "Style", null);
        wrong.addAll(rows("WitherDoorsTab", true, "Fill Opacity", "Fill Color"));
        pick("WitherDoorsTab", "Fill Color", "Same as Outline");
        wrong.addAll(rows("WitherDoorsTab", false, "Custom Fill Color"));
        pick("WitherDoorsTab", "Fill Color", "Custom");
        wrong.addAll(rows("WitherDoorsTab", true, "Custom Fill Color"));
        if (!wrong.isEmpty()) {
            problems.add("WitherDoorsTab [Style, Fill Color] " + String.join(", ", wrong));
        }
        return problems;
    }

    /** The tab's own switch on, and every switch this case is about on or off (Wither Doors: the outline style with off). */
    private static void set(String tab, boolean on) {
        Object t = MenuACases.leaf(tab);
        Runnable none = () -> { };
        HideDependentsCases.set(t, switch (tab) {
            case "BloodRushHelperTab" -> "Blood Rush Helper";
            case "DoorKeysTab" -> "Door Keys";
            case "RelicHelpersTab" -> "King Relics";
            default -> "Wither Doors";
        }, true, none);
        for (String entry : LEGIT) {
            String[] f = entry.split("\\|", -1);
            if (f[0].equals(tab)) {
                HideDependentsCases.set(t, f[2], on, none);
            }
        }
        if (tab.equals("WitherDoorsTab")) {
            pick(tab, "Style", on ? null : "Outline");
        }
    }

    /** Steps a selector of {@code tab} until it reads {@code value} (null: anything but Outline). */
    private static void pick(String tab, String selector, String value) {
        for (int i = 0; i < MAX_RING; i++) {
            for (AbstractWidget w : HideDependentsCases.build(MenuACases.leaf(tab), () -> { })) {
                if (isSelector(w) && name(w).equals(selector)) {
                    String now = text(w).substring(selector.length() + 1).strip();
                    if (value == null ? !now.equals("Outline") : now.equals(value)) {
                        return;
                    }
                    Mod.call(w, "press");
                    break;
                }
            }
        }
        throw new AssertionError("no value '" + value + "' in '" + selector + "' of " + tab);
    }

    /** What is wrong with {@code names} on the tab's page: shown when they should not be, or missing. */
    private static List<String> rows(String tab, boolean shown, String... names) {
        List<AbstractWidget> page = HideDependentsCases.build(MenuACases.leaf(tab), () -> { });
        List<String> wrong = new ArrayList<>();
        for (String n : names) {
            if (HideDependentsCases.has(page, n) != shown) {
                wrong.add("'" + n + (shown ? "' is missing" : "' shows"));
            }
        }
        return wrong;
    }

    /** The tab's page in the real menu, kept with the report. */
    private static void picture(UiCase c, String tab, boolean on) {
        ModScreenDriver d = MenuLayoutCases.driver(c);
        c.onClient(mc -> {
            McCompat.setScreen(mc, d.screen);
            Mod.call(d.screen, "openFeature", MenuACases.leaf(tab));
            return null;
        });
        c.ticks(12);
        boolean open = c.onClient(mc -> McCompat.screen(mc) == d.screen && Mod.call(d.screen, "openFeature") != null);
        c.check(open, "the page of " + tab + " is not open");
        String shot = c.name() + "-" + (Mod.isCheat() ? "cheat" : "legit") + "-"
                + tab.replace("Tab", "").toLowerCase(Locale.ROOT) + (on ? "-on" : "-off");
        c.check(Report.screenshot(shot, c.ctx().takeScreenshot(Report.fileName(shot))) != null, "no picture of " + tab);
    }

    // ---- 1222-ui-spotify-f5-colors -------------------------------------------------------------------------------------

    private static final String TAG = "spotify.SongShareConfig";
    private static final String[] F5_ROWS = {"F5 Colors", "F5 Text Color", "F5 Highlight Color"};

    static void spotifyF5(UiCase c) throws Exception {
        List<String> problems = new ArrayList<>();
        withSettingsKept(c, () -> problems.addAll(c.onClient(mc -> spotifyProblems())));
        c.check(problems.isEmpty(), problems.size() + " problem(s): " + String.join(" | ", problems));
        c.note("both pages: no F5 color row with every F5 line off, all three with any one on");
    }

    static List<String> spotifyProblems() {
        List<String> problems = new ArrayList<>();
        Object cosmetics = MenuACases.leaf("CosmeticsTab");
        for (AbstractWidget w : HideDependentsCases.build(cosmetics, () -> { })) {
            if (name(w).equals("Spotify In F5") && !HideDependentsCases.has(HideDependentsCases.build(cosmetics, () -> { }), "Song In F5")) {
                Mod.call(w, "press"); // the section starts folded
            }
        }
        for (String tab : new String[]{"SpotifyTab", "CosmeticsTab"}) {
            if (rows(tab, true, "Song In F5", "My Lyrics In F5").isEmpty()) {
                f5Rows(tab, problems);
            } else {
                problems.add(tab + " shows no F5 rows");
            }
        }
        return problems;
    }

    private static void f5Rows(String tab, List<String> problems) {
        Function<String, String> at = state -> tab + " with " + state + ": ";
        lines(false, false, false);
        Mod.set(TAG, "setCustomF5Colors", true);
        rows(tab, false, F5_ROWS).forEach(w -> problems.add(at.apply("every F5 line off") + w));
        boolean[][] one = {{true, false, false}, {false, true, false}, {false, false, true}};
        String[] what = {"My Lyrics In F5", "Song In F5", "Show Others' Songs"};
        for (int i = 0; i < 3; i++) {
            lines(one[i][0], one[i][1], one[i][2]);
            String only = "only " + what[i];
            rows(tab, true, F5_ROWS).forEach(w -> problems.add(at.apply(only) + w));
        }
        Mod.set(TAG, "setCustomF5Colors", false);
        rows(tab, true, "F5 Colors").forEach(w -> problems.add(at.apply("the menu theme's colors") + w));
        rows(tab, false, "F5 Text Color", "F5 Highlight Color").forEach(w -> problems.add(at.apply("the menu theme's colors") + w));
        // The press that brings the rows also redraws the page.
        for (String sw : what) {
            lines(false, false, false);
            int[] asked = new int[1];
            for (AbstractWidget w : HideDependentsCases.build(MenuACases.leaf(tab), () -> asked[0]++)) {
                if (isSwitch(w) && name(w).equals(sw)) {
                    Mod.call(w, "press");
                    if (asked[0] == 0) {
                        problems.add(tab + ": '" + sw + "' does not redraw the page");
                    }
                }
            }
        }
    }

    private static void lines(boolean lyrics, boolean song, boolean others) {
        Mod.set(TAG, "setLyricsOverHead", lyrics);
        Mod.set(TAG, "setSongInF5", song);
        Mod.set(TAG, "setShowOthers", others);
    }
}
