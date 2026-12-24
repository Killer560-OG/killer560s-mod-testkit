package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The three cards that replaced F7 Spots (f7spots-split-1223, killer560 12-23: "i feel like the waypoint stuff for the f7 spots
 * is confusing. there are lots of things there. lets split up the f7 spots"): Last Breath Helper for the M7 dragons, Wither Aim
 * Spots for Storm and Goldor with Storm Bow in the cheat build, and Standing Spots. No jar before the split has the classes, so
 * all three cases fail there.
 * <ul>
 * <li>{@code 1223-ui-spotcards}: the three cards are in Dungeons and F7 Spots is gone; off, a card shows only its switch (and
 * Wither Aim Spots its Storm Bow part); on, exactly the rows listed here; searching the old names finds the cards; an Add button
 * pressed outside its fight saves nothing. Screenshots of every card, on with a saved spot.</li>
 * <li>{@code 1223-ui-spotcards-migrate}: an old settings file fills the three new ones once: switches, colors, size, labels, box
 * style, own spots by where they are, toggle key and favorite; a file with everything off, one from before the per-part
 * switches, and one without a switch on.</li>
 * <li>{@code 1223-ui-spotcards-restart}: every setting changed, saved and read back from its file as a start does.</li>
 * </ul>
 */
final class SpotCards1223Cases {

    static final String[] CASES = {"1223-ui-spotcards", "1223-ui-spotcards-migrate", "1223-ui-spotcards-restart"};

    private static final String DRAGON = "f7spots.LastBreathHelperConfig";
    private static final String WITHER = "f7spots.WitherAimSpotsConfig";
    private static final String STANDING = "f7spots.StandingSpotsConfig";
    private static final String[] CONFIGS = {DRAGON, WITHER, STANDING};
    private static final String[] TABS = {"LastBreathHelperTab", "WitherAimSpotsTab", "StandingSpotsTab"};
    private static final String[] NAMES = {"Last Breath Helper", "Wither Aim Spots", "Standing Spots"};
    private static final String OLD_TAB = "F7SpotsTab";
    private static final String OLD_FILE = "killer560smod-f7spots.json";
    private static final String BACKUP = "killer560smod-f7spots-walk-backup.json";
    private static final String[] NEW_FILES = {"killer560smod-lastbreathhelper.json", "killer560smod-witheraimspots.json",
            "killer560smod-standingspots.json"};

    private static final List<List<String>> ROWS = List.of(
            List.of("Last Breath Helper", "Box Style", "Fill Opacity", "Show Names", "Show Distance", "Show All Classes",
                    "Show Every Dragon", "Arrow Stack Spots", "Marker Size", "Add Spot Where You Aim"),
            List.of("Wither Aim Spots", "Stand Box Color", "Aim Marker Color", "Box Style", "Fill Opacity", "Fit To Block Shape",
                    "Marker Size", "Show Names", "Show Distance", "Show All Classes", "Current Phase Only", "Only Show On M7",
                    "Add Spot Where You Aim"),
            List.of("Standing Spots", "Spot Color", "Box Style", "Fill Opacity", "Show Names", "Show Distance",
                    "Current Phase Only", "Fit To Block Shape", "Add Spot Here"));

    private SpotCards1223Cases() {
    }

    // ---- 1223-ui-spotcards ----------------------------------------------------------------------------------------

    static void cards(UiCase c) throws Exception {
        withSettings(c, () -> {
            Set<String> menu = c.onClient(mc -> {
                Set<String> out = new TreeSet<>();
                MenuACases.leaves().forEach(t -> out.add(t.getClass().getSimpleName()));
                return out;
            });
            c.check(!menu.contains(OLD_TAB), "the F7 Spots card is still in the menu");
            for (int i = 0; i < 3; i++) {
                c.check(menu.contains(TABS[i]), "no " + NAMES[i] + " card in the menu");
            }
            wipe(c);
            boolean cheat = Mod.isCheat();
            for (int i = 0; i < 3; i++) {
                int card = i;
                String category = c.onClient(mc -> MenuACases.name(MenuACases.category(MenuACases.leaf(TABS[card]))));
                c.check("Dungeons".equals(category), NAMES[i] + " is in '" + category + "', not Dungeons");
                List<String> storm = i == 1 && cheat ? List.of("Storm Bow", "Storm Bow") : List.of();
                rows(c, i, "off", join(ROWS.get(i).subList(0, 1), storm));
                c.onClient(mc -> Mod.call(Mod.cfg(CONFIGS[card]), "setEnabled", true));
                rows(c, i, "on", join(ROWS.get(i), storm));
                c.onClient(mc -> addSpot(card));
                rows(c, i, "on with a saved spot", join(ROWS.get(i),
                        i == 0 ? List.of("Remove Last Spot", "Your Spot Color") : List.of("Remove Last Spot"), storm));
            }
            c.onClient(mc -> {
                Mod.call(Mod.cfg(WITHER), "setM7Only", true);
                return null;
            });
            c.check(labels(c, 1).contains("Show i4 Spot In F7"), "Only Show On M7 on does not bring up Show i4 Spot In F7");

            for (String typed : new String[]{"f7 spots", "F7 Spots"}) {
                Set<String> hits = search(c, typed);
                c.note("'" + typed + "' finds " + hits);
                for (int i = 0; i < 3; i++) {
                    c.check(hits.contains(TABS[i]), "searching '" + typed + "' does not find " + NAMES[i]);
                }
            }
            shot(c, "search");
            c.check(search(c, "walk waypoints").contains(TABS[2]), "searching 'walk waypoints' does not find Standing Spots");
            Set<String> aim = search(c, "aim spots");
            c.check(aim.contains(TABS[0]) && aim.contains(TABS[1]), "searching 'aim spots' finds only " + aim);

            // Nowhere near the fight: each Add button only says where to press it.
            for (int i = 0; i < 3; i++) {
                int card = i;
                int before = spots(c, i);
                c.onClient(mc -> Mod.staticCall("f7spots.F7SpotsFeature",
                        new String[]{"addDragonSpot", "addWitherSpot", "addStandingSpot"}[card]));
                c.check(before == 1 && spots(c, i) == 1, NAMES[i] + " saved a spot outside the boss room: " + before + " -> " + spots(c, i));
            }

            for (int i = 0; i < 3; i++) {
                int card = i;
                c.onClient(mc -> {
                    try {
                        Object tab = MenuACases.leaf(TABS[card]);
                        Screen s = MenuACases.open(mc);
                        Mod.call(s, "selectCategory", "Dungeons");
                        Mod.call(s, "openFeature", tab);
                        return null;
                    } catch (Exception e) {
                        throw new AssertionError(UiCase.describe(e), e);
                    }
                });
                c.ticks(4);
                shot(c, TABS[i]);
            }
        });
    }

    /** What {@code card} builds, top to bottom, each row's name without its value. */
    @SuppressWarnings("unchecked")
    private static List<String> labels(UiCase c, int card) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (AbstractWidget w : (List<AbstractWidget>) Mod.call(MenuACases.leaf(TABS[card]), "buildWidgets", 0, 0, 340,
                    (Runnable) () -> { })) {
                String t = ChatFormatting.stripFormatting(w.getMessage().getString());
                int colon = t.indexOf(": ");
                out.add((colon < 0 ? t : t.substring(0, colon)).strip());
            }
            return out;
        });
    }

    private static void rows(UiCase c, int card, String when, List<String> want) {
        List<String> got = labels(c, card);
        c.note(NAMES[card] + " " + when + ": " + got);
        c.check(got.equals(want), NAMES[card] + " " + when + " shows " + got + ", want " + want);
    }

    @SafeVarargs
    private static List<String> join(List<String>... parts) {
        List<String> out = new ArrayList<>();
        for (List<String> p : parts) {
            out.addAll(p);
        }
        return out;
    }

    /** The cards a menu search for {@code typed} lists; the palette stays open. */
    private static Set<String> search(UiCase c, String typed) {
        return c.onClient(mc -> {
            try {
                Screen s = MenuACases.open(mc);
                MenuACases.key(s, InputConstants.KEY_F, InputConstants.MOD_CONTROL);
                MenuACases.type(s, typed);
                Set<String> out = new TreeSet<>();
                MenuACases.results(s).forEach(r -> out.add(MenuACases.tabId(r)));
                return out;
            } catch (Exception e) {
                throw new AssertionError(UiCase.describe(e), e);
            }
        });
    }

    private static void shot(UiCase c, String label) {
        c.ticks(2);
        Path p = c.ctx().takeScreenshot(Report.fileName(c.name() + "-" + label));
        Report.screenshot(c.name() + "-" + label, p);
        c.note("screenshot " + p);
    }

    // ---- 1223-ui-spotcards-migrate --------------------------------------------------------------------------------

    private static final String OLD_JSON = """
            {"walkWaypoints": true, "walkLabels": false, "walkDistance": false, "walkCurrentPhaseOnly": false, "walkFitShape": true,
             "walkColor": -15654349, "walkListVersion": 1,
             "walkWaypointList": [{"x": 10.0, "y": 170.0, "z": 12.0, "label": "Mine", "color": 0, "phase": "P2", "floor": "M7"}],
             "aimSpots": true, "aimLabels": false, "aimDistance": true, "aimAllClasses": true, "aimAllSituations": false,
             "aimArrowStack": true, "aimM7Only": true, "aimI4InF7": true, "aimSize": 1.25, "aimColor": -12298906,
             "aimSpotList": [
              {"x": 1.0, "y": 180.0, "z": 1.0, "label": "high any", "situation": "ANY", "class": "ANY", "color": 0},
              {"x": 2.0, "y": 20.0, "z": 2.0, "label": "low any", "situation": "ANY", "class": "MAGE", "color": -1},
              {"x": 3.0, "y": 180.0, "z": 3.0, "label": "storm", "situation": "P2_STORM", "class": "ARCHER", "color": 0},
              {"x": 4.0, "y": 120.0, "z": 4.0, "label": "goldor", "situation": "P3_TERMS", "class": "ANY", "color": 0},
              {"x": 5.0, "y": 20.0, "z": 5.0, "label": "green", "situation": "P5_GREEN", "class": "ANY", "color": 0}],
             "stormBow": true, "stormBowTerminator": true, "stormBowWalk": true, "stormBowReleaseTicks": 30.5, "stormBowWalkTicks": 7}
            """;

    static void migrate(UiCase c) throws Exception {
        withSettings(c, () -> {
            int key = 80; // P as the mod stores it, on 26.3 too, where InputConstants.KEY_P is another number

            // A used card: everything carries over, once.
            old(c, OLD_JSON, key);
            loadAll(c);
            Map<String, Object> dragon = settings(c, 0), wither = settings(c, 1), standing = settings(c, 2);
            c.note("dragon card " + dragon);
            c.note("wither card " + wither);
            c.note("standing card " + standing);
            want(c, "dragon", dragon, Map.of("enabled", true, "showNames", false, "showDistance", true, "allClasses", true,
                    "everyDragon", true, "arrowStack", true, "markerSize", 1.25f, "spotColor", 0xFF445566, "spots", "[low any, green]"));
            want(c, "wither", wither, Map.of("enabled", true, "showNames", false, "showDistance", true, "allClasses", true,
                    "currentPhaseOnly", true, "m7Only", true, "i4InF7", true, "fitShape", true, "markerSize", 1.25f,
                    "spots", "[high any, storm, goldor]"));
            want(c, "wither", wither, Map.of("standColor", 0xFF112233, "aimColor", 0xFF445566, "stormBow", true,
                    "stormBowTerminator", true, "stormBowWalk", true, "stormBowReleaseTicks", 30.5f, "stormBowWalkTicks", 7));
            want(c, "standing", standing, Map.of("enabled", true, "showNames", false, "showDistance", false,
                    "currentPhaseOnly", false, "fitShape", true, "color", 0xFF112233, "spots", "[Mine]"));
            String first = c.onClient(mc -> String.valueOf(((List<?>) Mod.call(Mod.call(Mod.cfg(DRAGON), "spots"), "all")).get(0)));
            c.check(first.contains("x=2.0") && first.contains("clazz=MAGE") && first.contains("color=-1"),
                    "an own spot lost something on the way: " + first);
            for (String style : new String[]{"LAST_BREATH_HELPER", "WITHER_AIM_SPOTS", "STANDING_SPOTS"}) {
                String got = c.onClient(mc -> {
                    Object k = Mod.staticField("util.BoxStyles", style);
                    return Mod.call(k, "style") + " " + Mod.call(k, "fillOpacity");
                });
                c.check(got.equals("OUTLINE 55"), style + " did not take the old card's box style: " + got);
            }
            keys(c, "used card", key, key, key);
            List<String> favorites = favorites(c);
            c.check(favorites.equals(List.of("SimonSaysTab", TABS[0], TABS[1], TABS[2], "MaxorTab")),
                    "the favorite F7 Spots became " + favorites);
            c.check(Files.readString(file(c, OLD_FILE), StandardCharsets.UTF_8).contains("\"split\": true"), "the old file has no split mark");

            // A later start changes nothing, and a reset card gives the defaults, not the old values again.
            c.onClient(mc -> {
                Object cfg = Mod.cfg(STANDING);
                Mod.call(cfg, "setEnabled", false);
                Mod.call(cfg, "setColor", 0xFF010203);
                Mod.call(cfg, "save");
                return null;
            });
            Files.delete(file(c, NEW_FILES[0]));
            loadAll(c);
            want(c, "standing, second start", settings(c, 2), Map.of("enabled", false, "color", 0xFF010203, "spots", "[Mine]"));
            want(c, "dragon, file deleted", settings(c, 0), Map.of("enabled", false, "spots", "[]"));

            // Every switch off: three cards off, the toggle key on Standing Spots, where the old card's first switch was.
            old(c, "{\"walkWaypoints\": false, \"aimSpots\": false, \"walkListVersion\": 1}", key);
            loadAll(c);
            on(c, "all off", false, false, false);
            keys(c, "all off", -1, -1, key);
            want(c, "wither, all off", settings(c, 1), Map.of("stormBow", false, "standColor", 0xFFFFA040, "aimColor", 0xFF55FFFF));
            want(c, "dragon, all off", settings(c, 0), Map.of("everyDragon", false, "spotColor", 0xFF55FFFF));

            // Only the walk-to spots on.
            old(c, "{\"walkWaypoints\": true, \"aimSpots\": false, \"walkListVersion\": 1}", key);
            loadAll(c);
            on(c, "walk only", false, false, true);
            keys(c, "walk only", -1, -1, key);

            // From before the per-part switches, saved with the whole feature off, and from before the built-in walk-to spot.
            old(c, "{\"f7SpotsEnabled\": false, \"walkWaypoints\": true, \"aimSpots\": true, \"walkWaypointList\": [{\"x\": 93.0,"
                    + " \"y\": 164.0, \"z\": 94.0, \"label\": \"Spot 1\"}]}", key);
            loadAll(c);
            on(c, "whole feature off", false, false, false);
            want(c, "standing, old list", settings(c, 2), Map.of("spots", "[]"));
            c.check(Files.readString(file(c, BACKUP), StandardCharsets.UTF_8).contains("Spot 1"), "the old walk-to list is in no backup file");

            // No old file (a new player): the defaults, and no file written by a load.
            wipe(c);
            loadAll(c);
            on(c, "new player", false, false, false);
            for (String f : NEW_FILES) {
                c.check(!Files.exists(file(c, f)), "a load wrote " + f + " with nothing to carry over");
            }
            c.check(!Files.exists(file(c, OLD_FILE)), "a load wrote the old card's file");
        });
    }

    /** An install with only {@code json} as the old card's file, its toggle key, favorite and box style set. */
    private static void old(UiCase c, String json, int key) throws Exception {
        wipe(c);
        JsonObject styles = new JsonObject();
        styles.add("f7-spots", JsonParser.parseString("{\"style\": \"OUTLINE\", \"fillOpacity\": 55}"));
        write(file(c, "killer560smod-boxstyles.json"), styles.toString());
        write(file(c, OLD_FILE), json);
        c.onClient(mc -> {
            Mod.staticCall("util.BoxStyles", "load");
            Mod.staticCall("gui.ModuleKeybinds", "set", OLD_TAB, key);
            Object menu = Mod.cfg("gui.MenuConfig");
            Mod.call(menu, "setFavourites", new ArrayList<>(List.of("SimonSaysTab", OLD_TAB, "MaxorTab")));
            Mod.call(menu, "save");
            return null;
        });
    }

    private static void write(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }

    private static void loadAll(UiCase c) {
        c.onClient(mc -> {
            for (String cfg : CONFIGS) {
                Mod.staticCall(cfg, "load");
            }
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static List<String> favorites(UiCase c) {
        return c.onClient(mc -> new ArrayList<>((List<String>) Mod.call(Mod.cfg("gui.MenuConfig"), "getFavourites")));
    }

    private static void keys(UiCase c, String what, int dragon, int wither, int standing) {
        int none = c.onClient(mc -> (Integer) Mod.staticField("util.KeyUtil", "NONE"));
        int[] want = {dragon, wither, standing};
        for (int i = 0; i < 3; i++) {
            String tab = TABS[i];
            int got = c.onClient(mc -> (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", tab));
            c.check(got == (want[i] < 0 ? none : want[i]), what + ": the toggle key of " + NAMES[i] + " is " + got);
        }
        int left = c.onClient(mc -> (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", OLD_TAB));
        c.check(left == none, what + ": the old card still has the toggle key " + left);
    }

    private static void on(UiCase c, String what, boolean dragon, boolean wither, boolean standing) {
        boolean[] want = {dragon, wither, standing};
        for (int i = 0; i < 3; i++) {
            want(c, what + ", " + NAMES[i], settings(c, i), Map.of("enabled", want[i]));
        }
    }

    // ---- 1223-ui-spotcards-restart --------------------------------------------------------------------------------

    static void restart(UiCase c) throws Exception {
        withSettings(c, () -> {
            wipe(c);
            for (int i = 0; i < 3; i++) {
                int card = i;
                Map<String, Object> defaults = settings(c, i);
                c.onClient(mc -> {
                    Object cfg = Mod.cfg(CONFIGS[card]);
                    for (Map.Entry<String, Object> e : defaults.entrySet()) {
                        Object v = e.getValue();
                        String setter = "set" + Character.toUpperCase(e.getKey().charAt(0)) + e.getKey().substring(1);
                        if (v instanceof Boolean b) {
                            Mod.call(cfg, setter, !b);
                        } else if (v instanceof Float f) {
                            Mod.call(cfg, setter, f - 0.25f);
                        } else if (v instanceof Integer n) {
                            Mod.call(cfg, setter, n - 3);
                        }
                    }
                    addSpot(card);
                    Mod.call(cfg, "save");
                    return null;
                });
                Map<String, Object> changed = settings(c, i);
                for (String k : defaults.keySet()) {
                    c.check(!defaults.get(k).equals(changed.get(k)), NAMES[i] + ": the setter of " + k + " changed nothing");
                }
                Object before = c.onClient(mc -> Mod.cfg(CONFIGS[card]));
                // What a start reads, through the reload a profile switch uses.
                c.onClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
                Object after = c.onClient(mc -> Mod.cfg(CONFIGS[card]));
                c.check(before != after, NAMES[i] + " was not read again");
                Map<String, Object> read = settings(c, i);
                c.note(NAMES[i] + ": " + changed.size() + " settings, read back " + read);
                c.check(read.equals(changed), NAMES[i] + " came back as " + read + ", saved " + changed);
            }
        });
    }

    // ---- shared ---------------------------------------------------------------------------------------------------

    /** Every saved setting of a card: its fields by name, own spots as their labels. */
    private static Map<String, Object> settings(UiCase c, int card) {
        return c.onClient(mc -> {
            Object cfg = Mod.cfg(CONFIGS[card]);
            Map<String, Object> out = new LinkedHashMap<>();
            for (var f : cfg.getClass().getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                Object v = Mod.field(cfg, f.getName());
                if (f.getName().equals("spots")) {
                    List<String> labels = new ArrayList<>();
                    ((List<?>) Mod.call(v, "all")).forEach(s -> labels.add((String) Mod.call(s, "label")));
                    v = labels.toString();
                }
                out.put(f.getName(), v);
            }
            return out;
        });
    }

    private static void want(UiCase c, String what, Map<String, Object> got, Map<String, Object> want) {
        for (Map.Entry<String, Object> e : want.entrySet()) {
            c.check(e.getValue().equals(got.get(e.getKey())),
                    what + ": " + e.getKey() + " is " + got.get(e.getKey()) + ", want " + e.getValue());
        }
    }

    private static int spots(UiCase c, int card) {
        return c.onClient(mc -> ((List<?>) Mod.call(Mod.call(Mod.cfg(CONFIGS[card]), "spots"), "all")).size());
    }

    /** One saved spot on {@code card}. Client thread. */
    private static Object addSpot(int card) {
        try {
            Object spot = card == 2
                    ? Mod.cls("f7spots.WalkWaypoint").getConstructors()[0].newInstance(10.0, 170.0, 10.0, "Mine", 0, "P2", "BOTH")
                    : Mod.cls("f7spots.AimSpot").getConstructors()[0].newInstance(10.0, 20.0, 10.0, "Mine",
                            Mod.enumValue("f7spots.AimSituation", card == 0 ? "ANY" : "P2_STORM"), "ANY", 0);
            Mod.call(Mod.call(Mod.cfg(CONFIGS[card]), "spots"), "add", spot);
            return null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(UiCase.describe(e), e);
        }
    }

    private static Path file(UiCase c, String name) {
        return c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", name));
    }

    /** A new install's three cards: none of their files, no toggle key, defaults in memory. */
    private static void wipe(UiCase c) throws Exception {
        for (String f : NEW_FILES) {
            Files.deleteIfExists(file(c, f));
        }
        Files.deleteIfExists(file(c, OLD_FILE));
        Files.deleteIfExists(file(c, BACKUP));
        c.onClient(mc -> {
            int none = (Integer) Mod.staticField("util.KeyUtil", "NONE");
            Mod.staticCall("gui.ModuleKeybinds", "set", OLD_TAB, none);
            for (String t : TABS) {
                Mod.staticCall("gui.ModuleKeybinds", "set", t, none);
            }
            return null;
        });
        loadAll(c);
    }

    private interface Body {
        void run() throws Exception;
    }

    /** Runs {@code body}, then puts every settings file back and reads it again. */
    private static void withSettings(UiCase c, Body body) throws Exception {
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> files = MasterSweepCases.snapshotTree(root);
        try {
            body.run();
        } finally {
            MasterSweepCases.restoreTree(root, files);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                McCompat.setScreen(mc, null);
                return null;
            });
        }
    }
}
