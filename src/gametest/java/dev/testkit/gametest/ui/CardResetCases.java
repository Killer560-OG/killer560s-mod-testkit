package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.IntPredicate;
import java.util.stream.Stream;

/**
 * 1211-ui-cardreset and 1211-ui-cardreset-menu: every card with settings of its own can be reset to defaults (saved, only
 * that card's configs) while each of its on/off switches stays as it was, on or off.
 *
 * <p>The sweep takes every resettable card, sets its switches all on, mixed (several switches) and all off, flips one
 * saved boolean that is not a switch, resets and asserts the value came back, the file was saved and the switches did not
 * move. A second card's changed setting must survive the first's reset. The menu case drives the drawer's Reset word.
 *
 * <p>1223-ui-cardreset-others, -alerts and -profile: a config class also names files it only reads (Kit Check and Rag
 * Axe name Dungeon Alerts' file, which they once took values from). A Reset must leave such a file, the value in it and
 * the active profile's copies as they were, and must not let its own backup copy pass for the live settings file.
 * 1223-ui-cardreset-remigrate: nor may a Reset take a value over again from an older build's switch.
 */
final class CardResetCases {

    private static final String RESET = "gui.CardReset";
    /** Cards whose own switch starts a job and is never read back from disk: a saved ON loads OFF on purpose. */
    private static final Map<String, String> LOADS_OFF = Map.of("Map Cycler", "Map Cycler");

    private CardResetCases() {
    }

    private record Flip(Object cfg, Field field, boolean old) {
    }

    /** A config's load() replaces its singleton, so a held instance goes stale after a reset: fetch the live one. */
    private static Object cur(Flip f) throws ReflectiveOperationException {
        return instance(f.cfg.getClass().getName());
    }

    static boolean ready(UiCase c) throws InterruptedException {
        c.onClient(mc -> MenuACases.leaves());
        for (int i = 0; i < 60; i++) {
            if ((Boolean) c.onClient(mc -> Mod.staticCall(RESET, "ready"))) {
                return true;
            }
            Thread.sleep(250);
        }
        return false;
    }

    /**
     * 1216-ui-cardreset-backup: a Reset keeps its copy of the replaced settings in ONE folder (ModPaths.config of
     * killer560smod-card-reset-backup), never a folder beside every feature's files; no profile carries it; and the
     * folders an older build scattered (empty pending/ folders in every feature folder, a stale copy that drew a
     * ModPaths WARN at every boot) are folded into it by ModPaths.migrateAll.
     */
    static void backupPlace(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        String name = "killer560smod-card-reset-backup";
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            c.onClient(mc -> {
                try {
                    Path central = (Path) Mod.staticCall("util.ModPaths", "config", name);
                    Path a = root.resolve("dungeons").resolve("bosses").resolve(name).resolve("pending");
                    Path b = root.resolve("interface").resolve("zoom").resolve(name);
                    Files.createDirectories(a);
                    Files.createDirectories(b);
                    Files.writeString(b.resolve("killer560smod-tk1216.json"), "{\"tk\": 1216}");
                    Mod.staticCall("util.ModPaths", "migrateAll");
                    r.put("emptyGone", !Files.exists(a.getParent()));
                    r.put("copyGone", !Files.exists(b));
                    r.put("folded", Files.isRegularFile(central.resolve("killer560smod-tk1216.json")));
                    Object tab = null;
                    for (Object leaf : MenuACases.leaves()) {
                        if (resettable(leaf)) {
                            tab = leaf;
                            break;
                        }
                    }
                    r.put("card", tab == null ? null : MenuACases.name(tab));
                    if (tab != null) {
                        Mod.staticCall(RESET, "reset", tab);
                    }
                    List<String> scattered = new ArrayList<>();
                    try (var walk = Files.walk(root, 4)) {
                        walk.filter(p -> p.getFileName().toString().equals(name) && !p.equals(central))
                                .forEach(p -> scattered.add(root.relativize(p).toString()));
                    }
                    r.put("scattered", scattered);
                    if (Files.isDirectory(central)) {
                        try (var walk = Files.walk(central)) {
                            r.put("centralFiles", walk.filter(Files::isRegularFile).count());
                        }
                    } else {
                        r.put("centralFiles", 0L);
                    }
                    r.put("carried", Mod.staticCall("profiles.ProfileData", "isDataName", name, true));
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
        } finally {
            c.onClient(mc -> {
                try {
                    TextBoxEnterCases.restore(root, before);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
                return null;
            });
        }
        c.note(r.toString());
        c.check(!r.containsKey("error"), "threw: " + r.get("error"));
        c.check(r.get("card") != null, "no resettable card found");
        c.check(Boolean.TRUE.equals(r.get("emptyGone")), "an older build's empty backup folder in a feature folder was left");
        c.check(Boolean.TRUE.equals(r.get("copyGone")) && Boolean.TRUE.equals(r.get("folded")),
                "an older build's backup beside a feature's files was not folded into the one backup folder: " + r);
        c.check(((List<?>) r.get("scattered")).isEmpty(), "a Reset left backup folders beside feature files: " + r.get("scattered"));
        c.check(((Long) r.get("centralFiles")) >= 2, "the Reset's backup is not in the one backup folder: " + r);
        c.check(Boolean.FALSE.equals(r.get("carried")), "profiles carry the Reset backup folder (a profile apply wipes it)");
    }

    private static boolean resettable(Object tab) {
        return (Boolean) Mod.staticCall(RESET, "resettable", tab);
    }

    private static Method method(Class<?> t, String name) throws ReflectiveOperationException {
        Method m = t.getDeclaredMethod(name);
        m.setAccessible(true);
        return m;
    }

    private static Object instance(String full) throws ReflectiveOperationException {
        return method(Mod.cls(full.substring("com.killer560.hub.".length())), "getInstance").invoke(null);
    }

    private static void save(Object cfg) throws ReflectiveOperationException {
        Method m = method(cfg.getClass(), "save");
        m.invoke(Modifier.isStatic(m.getModifiers()) ? null : cfg);
    }

    /** Writes every config's file, so each settings file is there before a card is reset. The case counts what it reset. */
    @SuppressWarnings("unchecked")
    private static void saveAll() {
        for (String name : (List<String>) Mod.staticCall("profiles.BlankProfile", "configClassNames")) {
            try {
                save(instance(name));
            } catch (ReflectiveOperationException | RuntimeException e) {
                System.out.println("[1223-ui-cardreset-others] not saved first: " + name + " " + e);
            }
        }
    }

    private static void load(Object cfg) throws ReflectiveOperationException {
        Method m = method(cfg.getClass(), "load");
        m.invoke(Modifier.isStatic(m.getModifiers()) ? null : cfg);
    }

    @SuppressWarnings("unchecked")
    private static List<String> configsOf(Object tab) {
        return (List<String>) Mod.staticCall(RESET, "configsOf", tab);
    }

    /** The card's switch rows by label, and whether each is on. */
    private static Map<String, Boolean> switches(Object tab) {
        Map<String, Boolean> out = new LinkedHashMap<>();
        for (Object p : parts(tab)) {
            out.put((String) Mod.call(Mod.call(p, "parts"), "label"), (Boolean) Mod.call(p, "isOn"));
        }
        return out;
    }

    /** The switches of the card's sections (mod flipper-inline-1223), then its own. */
    private static List<Object> parts(Object tab) {
        List<Object> out = new ArrayList<>();
        try {
            for (Object s : (List<?>) tab.getClass().getMethod("sections").invoke(tab)) {
                out.addAll(parts(s));
            }
        } catch (NoSuchMethodException older) {
            // a jar from before cards had sections
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        try {
            Object m = Mod.cls("gui.FeatureCards").getMethod("masterSwitch", Mod.cls("gui.tab.BaseTab"), Runnable.class)
                    .invoke(null, tab, null);
            if (m != null) {
                out.addAll((List<?>) Mod.call(m, "parts"));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Presses the card's switches until switch i reads want.test(i), where it can. */
    private static void set(Object tab, IntPredicate want) {
        for (int i = 0; i < parts(tab).size(); i++) {
            Object p = parts(tab).get(i);
            if ((Boolean) Mod.call(p, "isOn") != want.test(i)) {
                Mod.call(p, "press");
            }
        }
    }

    private static Map<Path, String> saved(Object cfg) throws ReflectiveOperationException {
        Map<Path, String> out = new LinkedHashMap<>();
        for (Class<?> k = cfg.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == Path.class) {
                    f.setAccessible(true);
                    Path p = (Path) f.get(null);
                    try {
                        if (p != null && Files.isRegularFile(p)) {
                            out.put(p, Files.readString(p));
                        }
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                }
            }
        }
        return out;
    }

    /** Flips one saved boolean of the card's configs that moves none of its switches; null when there is none. */
    private static Flip flip(Object tab) throws ReflectiveOperationException {
        Map<String, Boolean> was = switches(tab);
        for (String name : configsOf(tab)) {
            int count = 0;
            for (Field f : instance(name).getClass().getDeclaredFields()) {
                if (f.getType() != boolean.class || Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())
                        || Modifier.isTransient(f.getModifiers())) {
                    continue;
                }
                f.setAccessible(true);
                Object cfg = instance(name);
                save(cfg);
                Map<Path, String> before = saved(cfg);
                boolean old = f.getBoolean(cfg);
                f.setBoolean(cfg, !old);
                save(cfg);
                if (!saved(cfg).equals(before) && switches(tab).equals(was)) {
                    return new Flip(cfg, f, old);
                }
                f.setBoolean(cfg, old);
                save(cfg);
            }
        }
        return null;
    }

    static void sweep(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        List<String> bad = new ArrayList<>();
        int[] n = new int[6]; // 0 resettable, 1 swept, 2 no saved boolean, 3 not resettable, 4 kept on, 5 mixed
        Object[] pair = new Object[4]; // two flipped cards kept for the cross-card check
        try {
            List<Object> leaves = c.onClient(mc -> MenuACases.leaves());
            for (Object tab : leaves) {
                String name = MenuACases.name(tab);
                String why = c.onClient(mc -> {
                    try {
                        if (!resettable(tab)) {
                            n[3]++;
                            return null;
                        }
                        n[0]++;
                        Mod.staticCall(RESET, "reset", tab);
                        String bad1 = null;
                        boolean flipped = false;
                        // all on, then only every second one on (several switches), then all off
                        for (IntPredicate want : List.<IntPredicate>of(i -> true, i -> i % 2 == 1, i -> false)) {
                            set(tab, want);
                            Map<String, Boolean> was = switches(tab);
                            Flip f = flip(tab);
                            Mod.staticCall(RESET, "reset", tab);
                            if (!switches(tab).equals(was)) {
                                bad1 = name + ": Reset moved its switches from " + was + " to " + switches(tab);
                                break;
                            }
                            n[4] += was.containsValue(true) ? 1 : 0;
                            n[5] += was.containsValue(true) && was.containsValue(false) ? 1 : 0;
                            if (f == null) {
                                continue;
                            }
                            flipped = true;
                            if (f.field.getBoolean(cur(f)) != f.old) {
                                return name + ": " + f.field.getName() + " is not back to its default after Reset (was " + f.old + ", now "
                                        + f.field.getBoolean(cur(f)) + ", switches " + was + ", files " + saved(cur(f)) + ")";
                            }
                            load(cur(f));
                            Map<String, Boolean> kept = switches(tab);
                            String job = LOADS_OFF.get(name);
                            if (job != null) {
                                if (!was.containsKey(job) || kept.get(job)) {
                                    return name + ": its " + job + " switch (of " + was.keySet() + ") is still on after a reload from disk";
                                }
                                kept.put(job, was.get(job));
                            }
                            if (f.field.getBoolean(cur(f)) != f.old || !kept.equals(was)) {
                                return name + ": " + f.field.getName() + " or a switch did not survive a reload from disk (was " + was
                                        + ", now " + switches(tab) + ")";
                            }
                            if (pair[0] == null) {
                                pair[0] = tab;
                                pair[1] = f;
                            } else if (pair[0] != tab && pair[2] == null) {
                                pair[2] = tab;
                                pair[3] = f;
                            }
                        }
                        set(tab, i -> false);
                        n[flipped ? 1 : 2]++;
                        return bad1;
                    } catch (ReflectiveOperationException e) {
                        return name + ": " + UiCase.describe(e);
                    }
                });
                if (why != null) {
                    c.problem(why);
                    bad.add(why);
                }
            }
            c.note("resettable cards " + n[0] + ", swept " + n[1] + ", no saved boolean " + n[2] + ", not resettable " + n[3]
                    + ", resets with a switch on " + n[4] + ", with a mixed card " + n[5]);
            c.check(n[1] >= 40, "only " + n[1] + " cards were flipped and reset (expected 40+)");
            c.check(n[4] >= 40 && n[5] >= 1, "switches on in " + n[4] + " resets, mixed in " + n[5] + " (expected 40+ and 1+)");
            c.check(bad.isEmpty(), bad.size() + " cards failed: " + bad);
            // Folder, category and Menu Theme pages never offer a reset.
            c.check(n[3] > 0, "every leaf claims to be resettable");
            // A reset touches only its own card: flip both, reset the first, the second keeps its change.
            if (pair[2] != null) {
                String why = c.onClient(mc -> {
                    try {
                        Flip a = (Flip) pair[1];
                        Flip b = (Flip) pair[3];
                        a.field.setBoolean(cur(a), !a.old);
                        save(cur(a));
                        b.field.setBoolean(cur(b), !b.old);
                        save(cur(b));
                        Mod.staticCall(RESET, "reset", pair[0]);
                        if (a.field.getBoolean(cur(a)) != a.old) {
                            return "the first card was not reset";
                        }
                        if (b.field.getBoolean(cur(b)) == b.old) {
                            return "resetting one card also reset another (" + b.field.getName() + ")";
                        }
                        Mod.staticCall(RESET, "reset", pair[2]);
                        return null;
                    } catch (ReflectiveOperationException e) {
                        return UiCase.describe(e);
                    }
                });
                c.check(why == null, "cross-card check: " + why);
            }
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                try {
                    Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                } catch (Throwable t) {
                    c.note("reloadAllConfigs after the sweep: " + UiCase.describe(t));
                }
                return null;
            });
        }
    }

    static void menu(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        try {
            String why = c.onClient(mc -> {
                try {
                    Object tab = null;
                    Flip f = null;
                    for (Object t : MenuACases.leaves()) {
                        if (resettable(t) && (f = flip(t)) != null) {
                            tab = t;
                            set(t, i -> true);
                            if (switches(t).containsValue(true)) {
                                break;
                            }
                            tab = null;
                        }
                    }
                    if (tab == null) {
                        return "no resettable card with a switch could be flipped";
                    }
                    Map<String, Boolean> was = switches(tab);
                    Screen s = MenuACases.open(mc);
                    Mod.call(s, "selectCategory", MenuACases.name(MenuACases.category(tab)));
                    Mod.call(s, "openFeature", tab);
                    Method b = method(s.getClass(), "drawerResetBounds");
                    int[] r = (int[]) b.invoke(s);
                    if (r == null) {
                        return MenuACases.name(tab) + ": its drawer has no Reset";
                    }
                    MenuACases.press(s, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
                    if (f.field.getBoolean(cur(f)) == f.old) {
                        return "one click already reset (no confirm)";
                    }
                    MenuACases.press(s, r[0] + r[2] / 2.0, r[1] + r[3] / 2.0);
                    if (f.field.getBoolean(cur(f)) != f.old) {
                        return "the confirm click did not reset " + MenuACases.name(tab);
                    }
                    if (!switches(tab).equals(was)) {
                        return "the drawer's Reset moved the switches of " + MenuACases.name(tab);
                    }
                    // a card with nothing of its own has no Reset in its drawer
                    for (Object t : MenuACases.leaves()) {
                        if (!resettable(t)) {
                            Mod.call(s, "openFeature", t);
                            if (b.invoke(s) != null) {
                                return MenuACases.name(t) + " is not resettable but its drawer shows Reset";
                            }
                            break;
                        }
                    }
                    McCompat.setScreen(mc, null);
                    return null;
                } catch (Exception e) {
                    return UiCase.describe(e);
                }
            });
            c.check(why == null, why);
            c.ticks(5);
        } finally {
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
        }
    }

    // ---- 1223: a Reset beside the files of other features and the active profile ----

    private static final String PM = "profiles.ProfileManager";
    private static final String BACKUP = "killer560smod-card-reset-backup";
    private static final String ALERTS = "com.killer560.hub.dungeonalerts.DungeonAlertsConfig";
    private static final String KIT = "com.killer560.hub.kitcheck.KitCheckConfig";
    private static final String RAG = "com.killer560.hub.ragaxe.RagAxeConfig";

    private static String simple(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }

    /** Each config class's static Path setting files: the list a Reset works from. */
    @SuppressWarnings("unchecked")
    private static Map<String, List<Path>> settingPaths() throws ReflectiveOperationException {
        Map<String, List<Path>> out = new LinkedHashMap<>();
        for (String name : (List<String>) Mod.staticCall("profiles.BlankProfile", "configClassNames")) {
            List<Path> files = new ArrayList<>();
            for (Field f : Mod.cls(name).getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && Path.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    Path p = (Path) f.get(null);
                    if (p != null && (Boolean) Mod.staticCall(PM, "isSettingFileName", p.getFileName().toString())) {
                        files.add(p);
                    }
                }
            }
            if (!files.isEmpty()) {
                out.put(name, files);
            }
        }
        return out;
    }

    private static Path backupDir() {
        return (Path) Mod.staticCall("util.ModPaths", "config", BACKUP);
    }

    /** The live setting files (down to feature-folder depth), without the Reset's backup copies. */
    private static Set<Path> liveSettingFiles(Path root) throws IOException {
        Path backup = backupDir();
        Set<Path> out = new HashSet<>();
        try (Stream<Path> walk = Files.walk(root, 3)) {
            for (Path p : (Iterable<Path>) walk::iterator) {
                if (!p.startsWith(backup) && Files.isRegularFile(p)
                        && (Boolean) Mod.staticCall(PM, "isSettingFileName", p.getFileName().toString())) {
                    out.add(p);
                }
            }
        }
        return out;
    }

    /** Files a Reset moved out of sight and never brought back or filed as a backup. */
    private static List<String> held() throws IOException {
        List<String> out = new ArrayList<>();
        if (Files.isDirectory(backupDir())) {
            try (Stream<Path> list = Files.list(backupDir())) {
                list.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(".held")).forEach(out::add);
            }
        }
        return out;
    }

    /** Whether the config's save() writes this file: its static paths also name files it only reads. */
    private static boolean writes(String config, Path p) throws ReflectiveOperationException, IOException {
        save(instance(config));
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        if (!Files.isRegularFile(p)) {
            return false;
        }
        byte[] bytes = Files.readAllBytes(p);
        Files.delete(p);
        save(instance(config));
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        if (Files.isRegularFile(p)) {
            return true;
        }
        Files.write(p, bytes);
        return false;
    }

    /** Flips one saved boolean of a config that changes its file {@code p}; null when it has none. */
    private static Flip flipIn(String config, Path p) throws ReflectiveOperationException, IOException {
        byte[] before = Files.readAllBytes(p);
        for (Field f : instance(config).getClass().getDeclaredFields()) {
            if (f.getType() != boolean.class || Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())
                    || Modifier.isTransient(f.getModifiers())) {
                continue;
            }
            f.setAccessible(true);
            Object cfg = instance(config);
            boolean old = f.getBoolean(cfg);
            f.setBoolean(cfg, !old);
            save(cfg);
            if (!Arrays.equals(Files.readAllBytes(p), before)) {
                return new Flip(cfg, f, old);
            }
            f.setBoolean(cfg, old);
            save(cfg);
        }
        return null;
    }

    /**
     * 1223-ui-cardreset-others: every resettable card is reset once, after a value was changed in each OTHER config whose
     * settings file one of the card's own configs also names. No setting file but the card's own may go, such a file
     * stays byte for byte, and the other config still reads its changed value after a reload from disk (a restart).
     */
    static void othersKept(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        List<String> bad = new ArrayList<>();
        List<String> readers = new ArrayList<>();
        int[] n = new int[4]; // 0 resettable, 1 cards naming another card's file, 2 values read back, 3 own files replaced
        try {
            Map<String, List<Path>> paths = c.onClient(mc -> {
                try {
                    saveAll();
                    return settingPaths();
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            Map<Path, Set<String>> namedBy = new HashMap<>();
            paths.forEach((cls, files) -> files.forEach(p -> namedBy.computeIfAbsent(p, k -> new TreeSet<>()).add(cls)));
            List<Object> leaves = c.onClient(mc -> MenuACases.leaves());
            for (Object tab : leaves) {
                String why = c.onClient(mc -> {
                    try {
                        return resettable(tab) ? resetBesideOthers(tab, root, paths, namedBy, n, readers) : null;
                    } catch (ReflectiveOperationException | IOException e) {
                        return MenuACases.name(tab) + ": " + UiCase.describe(e);
                    }
                });
                if (why != null) {
                    c.problem(why);
                    bad.add(why);
                }
            }
            List<String> held = c.onClient(mc -> {
                try {
                    return held();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            c.note("resettable cards " + n[0] + ", own files replaced " + n[3] + "; " + n[1]
                    + " cards have a config that names a settings file another card's config writes: " + readers + "; " + n[2]
                    + " changed values of those read back after a reload");
            c.check(n[0] >= 40 && n[3] >= 40, "only " + n[0] + " resettable cards, " + n[3] + " own files replaced (expected 40+ each)");
            c.check(n[1] >= 1 && n[2] >= 1, "no card's config names another card's settings file any more (" + n[1]
                    + " cards, " + n[2] + " values): this case proved nothing, rewrite it");
            c.check(bad.isEmpty(), bad.size() + " cards took another feature's settings with them: " + bad);
            c.check(held.isEmpty(), "a Reset left files waiting in the backup folder: " + held);
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(PM, "reloadAllConfigs");
                } catch (Throwable t) {
                    c.note("reloadAllConfigs after the sweep: " + UiCase.describe(t));
                }
                return null;
            });
        }
    }

    /** Resets one card beside a changed value in every other config whose file its own configs name; what broke, or null. */
    private static String resetBesideOthers(Object tab, Path root, Map<String, List<Path>> paths, Map<Path, Set<String>> namedBy,
            int[] n, List<String> readers) throws ReflectiveOperationException, IOException {
        String name = MenuACases.name(tab);
        n[0]++;
        Set<String> own = new HashSet<>(configsOf(tab));
        Set<Path> named = new HashSet<>();
        // A file one of the card's configs names and a config of ANOTHER card writes, with its bytes before the Reset.
        Map<Path, byte[]> others = new LinkedHashMap<>();
        Map<Path, List<String>> writers = new HashMap<>();
        // The files only the card's own configs write: these the Reset must replace.
        List<Path> mine = new ArrayList<>();
        List<Flip> flips = new ArrayList<>();
        for (String cls : own) {
            for (Path p : paths.getOrDefault(cls, List.of())) {
                if (!named.add(p)) {
                    continue;
                }
                boolean ownWrites = false;
                for (String by : namedBy.get(p)) {
                    if (!writes(by, p)) {
                        continue;
                    }
                    if (own.contains(by)) {
                        ownWrites = true;
                        continue;
                    }
                    writers.computeIfAbsent(p, k -> new ArrayList<>()).add(simple(by));
                    Flip f = flipIn(by, p);
                    if (f != null) {
                        flips.add(f);
                    }
                }
                if (writers.containsKey(p)) {
                    others.put(p, Files.readAllBytes(p));
                } else if (ownWrites) {
                    mine.add(p);
                }
                // An older copy must not pass for this Reset's.
                Files.deleteIfExists(backupDir().resolve(p.getFileName()));
            }
        }
        Set<Path> was = liveSettingFiles(root);
        Mod.staticCall(RESET, "reset", tab);
        Set<Path> now = liveSettingFiles(root);
        List<String> bad = new ArrayList<>();
        for (Path p : was) {
            // A file only the card's own configs name may go: it is theirs.
            if (!now.contains(p) && (!named.contains(p) || others.containsKey(p))) {
                bad.add("deleted " + p.getFileName() + (others.containsKey(p) ? ", the settings of " + writers.get(p) : ", which none of its configs names"));
            }
        }
        for (Map.Entry<Path, byte[]> e : others.entrySet()) {
            if (now.contains(e.getKey()) && !Arrays.equals(Files.readAllBytes(e.getKey()), e.getValue())) {
                bad.add("rewrote " + e.getKey().getFileName() + ", the settings of " + writers.get(e.getKey()));
            }
        }
        for (Path p : mine) {
            if (Files.isRegularFile(backupDir().resolve(p.getFileName()))) {
                n[3]++;
            } else {
                bad.add("did not replace its own " + p.getFileName() + " (no copy of the old one in the backup folder)");
            }
        }
        for (Flip f : flips) {
            load(cur(f));
            n[2]++;
            if (f.field.getBoolean(cur(f)) == f.old) {
                bad.add(simple(f.cfg.getClass().getName()) + "." + f.field.getName() + " is back at " + f.old + " after a reload from disk");
            }
            f.field.setBoolean(cur(f), f.old);
            save(cur(f));
        }
        if (!others.isEmpty()) {
            n[1]++;
            others.keySet().forEach(p -> readers.add(name + " -> " + p.getFileName() + " of " + writers.get(p)));
        }
        return bad.isEmpty() ? null : name + ": Reset " + String.join("; ", bad);
    }

    private static JsonObject json(Path file) throws IOException {
        return Files.isRegularFile(file) ? JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject() : null;
    }

    private static Boolean bool(Path file, String key) throws IOException {
        JsonObject o = json(file);
        return o == null || !o.has(key) ? null : o.get(key).getAsBoolean();
    }

    /** Dungeon Alerts with a changed value saved, plus keys an older build kept in its file; returns the file's bytes. */
    private static byte[] seedAlerts(Path alerts) throws ReflectiveOperationException, IOException {
        Mod.setField(instance(ALERTS), "shadowAssassinEnabled", true);
        save(instance(ALERTS));
        JsonObject o = json(alerts);
        o.addProperty("duplicateClassAlert", true);
        o.addProperty("duplicateClassSound", false);
        o.addProperty("duplicateClassParty", true);
        o.addProperty("ragCastAlert", false);
        o.addProperty("ragAnnounceStrength", true);
        Files.writeString(alerts, new GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
        load(instance(ALERTS));
        return Files.readAllBytes(alerts);
    }

    /** What a Reset left of Dungeon Alerts: its file, its value in memory and after a reload; then the file as seeded again. */
    private static void alertsAfter(Map<String, Object> r, String card, Path alerts, byte[] kept)
            throws ReflectiveOperationException, IOException {
        boolean same = Files.isRegularFile(alerts) && Arrays.equals(Files.readAllBytes(alerts), kept);
        r.put(card + "AlertsFile", same);
        r.put(card + "AlertsValue", Mod.field(instance(ALERTS), "shadowAssassinEnabled"));
        load(instance(ALERTS));
        r.put(card + "AlertsReloaded", Mod.field(instance(ALERTS), "shadowAssassinEnabled"));
        if (!same) {
            Files.createDirectories(alerts.getParent());
            Files.write(alerts, kept);
            load(instance(ALERTS));
        }
    }

    private static String kit() throws ReflectiveOperationException {
        Object k = instance(KIT);
        return Mod.call(k, "getLeaps") + " " + Mod.field(k, "dupeSound") + " " + Mod.field(k, "dupeParty");
    }

    private static String rag() throws ReflectiveOperationException {
        Object g = instance(RAG);
        return Mod.field(g, "castAlert") + " " + Mod.field(g, "announceStrength");
    }

    /**
     * 1223-ui-cardreset-alerts: Kit Check and Rag Axe each name Dungeon Alerts' settings file, from which they once took
     * values over. Resetting either leaves that file byte for byte and its value in memory and after a reload from disk,
     * and puts the card at its DEFAULTS, also after a reload: nothing is taken over again from old keys in that file.
     */
    static void alertsKept(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            c.onClient(mc -> {
                try {
                    Path alerts = (Path) Mod.field(ALERTS, "CONFIG_PATH");
                    byte[] kept = seedAlerts(alerts);
                    Mod.call(instance(KIT), "setLeaps", 4);
                    Mod.setField(instance(KIT), "dupeSound", false);
                    Mod.setField(instance(KIT), "dupeParty", true);
                    save(instance(KIT));
                    Mod.setField(instance(RAG), "castAlert", false);
                    Mod.setField(instance(RAG), "announceStrength", true);
                    save(instance(RAG));
                    r.put("defaults", Mod.field(KIT, "MAX_LEAPS") + " true false / true false");

                    r.put("kitReset", Mod.staticCall(RESET, "reset", MenuACases.leaf("KitCheckTab")));
                    r.put("kit", kit());
                    alertsAfter(r, "kit", alerts, kept);
                    load(instance(KIT));
                    r.put("kitReloaded", kit());

                    r.put("ragReset", Mod.staticCall(RESET, "reset", MenuACases.leaf("RagAxeTab")));
                    r.put("rag", rag());
                    alertsAfter(r, "rag", alerts, kept);
                    load(instance(RAG));
                    r.put("ragReloaded", rag());

                    JsonObject kitOld = json(backupDir().resolve("killer560smod-kitcheck.json"));
                    r.put("kitBackup", kitOld != null && kitOld.get("leaps").getAsInt() == 4);
                    r.put("ragBackup", Boolean.FALSE.equals(bool(backupDir().resolve("killer560smod-ragaxe.json"), "castAlert")));
                    r.put("held", held());
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                Mod.staticCall(PM, "reloadAllConfigs");
                return null;
            });
        }
        c.note(r.toString());
        c.check(!r.containsKey("error"), "threw: " + r.get("error"));
        String kitDefaults = Mod.field(KIT, "MAX_LEAPS") + " true false";
        c.check(Boolean.TRUE.equals(r.get("kitReset")) && kitDefaults.equals(r.get("kit")),
                "Kit Check is not at its defaults after its Reset (leaps, sound, party line: " + r.get("kit") + ", wanted " + kitDefaults + ")");
        c.check(Boolean.TRUE.equals(r.get("kitAlertsFile")), "a Reset on Kit Check deleted or changed Dungeon Alerts' settings file: " + r);
        c.check(Boolean.TRUE.equals(r.get("kitAlertsValue")) && Boolean.TRUE.equals(r.get("kitAlertsReloaded")),
                "Dungeon Alerts lost its Shadow Assassin switch to a Reset on Kit Check (in memory " + r.get("kitAlertsValue")
                        + ", after a reload from disk " + r.get("kitAlertsReloaded") + ")");
        c.check(kitDefaults.equals(r.get("kitReloaded")), "Kit Check is not at its defaults after a reload from disk: " + r.get("kitReloaded"));
        c.check(Boolean.TRUE.equals(r.get("ragReset")) && "true false".equals(r.get("rag")),
                "Rag Axe is not at its defaults after its Reset (cast alert, announce strength: " + r.get("rag") + ", wanted true false)");
        c.check(Boolean.TRUE.equals(r.get("ragAlertsFile")), "a Reset on Rag Axe deleted or changed Dungeon Alerts' settings file: " + r);
        c.check(Boolean.TRUE.equals(r.get("ragAlertsValue")) && Boolean.TRUE.equals(r.get("ragAlertsReloaded")),
                "Dungeon Alerts lost its Shadow Assassin switch to a Reset on Rag Axe (in memory " + r.get("ragAlertsValue")
                        + ", after a reload from disk " + r.get("ragAlertsReloaded") + ")");
        c.check("true false".equals(r.get("ragReloaded")), "Rag Axe is not at its defaults after a reload from disk: " + r.get("ragReloaded"));
        c.check(Boolean.TRUE.equals(r.get("kitBackup")) && Boolean.TRUE.equals(r.get("ragBackup")),
                "the Reset kept no copy of the card's own old settings in the backup folder: " + r);
        c.check(((List<?>) r.get("held")).isEmpty(), "a Reset left files waiting in the backup folder: " + r.get("held"));
    }

    /**
     * 1223-ui-cardreset-profile: a Reset's backup copy is not a settings file. With a profile active, Rag Axe (whose
     * folder sorts after the backup folder) is changed, saved into the profile and reset: ModPaths.settingFiles lists the
     * live file and nothing of the backup folder, the profile's copy holds the reset value and then a change made after
     * the Reset, and the profile still carries the file of Dungeon Alerts, which Rag Axe's config only reads.
     */
    @SuppressWarnings("unchecked")
    static void profileKept(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        String profile = "tk-1223-reset";
        Path stored = ((Path) Mod.field(PM, "PROFILES_DIR")).resolve(profile);
        Path live = (Path) Mod.field(RAG, "CONFIG_PATH");
        Path alerts = (Path) Mod.field(ALERTS, "CONFIG_PATH");
        Path inProfile = stored.resolve(live.getFileName());
        Map<String, Object> r = new LinkedHashMap<>();
        byte[][] kept = new byte[1][];
        try {
            c.onClient(mc -> {
                try {
                    // An older backup copy would pass for the live file on a build with the fault, before any Reset here.
                    Files.deleteIfExists(backupDir().resolve(live.getFileName()));
                    Files.deleteIfExists(backupDir().resolve(alerts.getFileName()));
                    kept[0] = seedAlerts(alerts);
                    Mod.setField(instance(RAG), "castAlert", false);
                    save(instance(RAG));
                    r.put("saved", Mod.call(Mod.staticCall(PM, "saveCurrentAsProfile", profile), "success"));
                    Path marker = (Path) Mod.field(PM, "ACTIVE_MARKER");
                    Files.createDirectories(marker.getParent());
                    Files.writeString(marker, profile, StandardCharsets.UTF_8);
                    Mod.staticCall(PM, "syncActiveProfile");
                    r.put("active", Mod.staticCall(PM, "getActiveProfile"));
                    r.put("storedBefore", bool(inProfile, "castAlert"));
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
            // The profile takes a file only when its time is later than its copy's: keep the writes apart.
            Thread.sleep(150);
            c.onClient(mc -> {
                try {
                    r.put("reset", Mod.staticCall(RESET, "reset", MenuACases.leaf("RagAxeTab")));
                    Mod.staticCall(PM, "syncActiveProfile"); // the auto-save, which comes by itself every two seconds
                    r.put("liveCast", bool(live, "castAlert"));
                    r.put("backupMade", Boolean.FALSE.equals(bool(backupDir().resolve(live.getFileName()), "castAlert")));
                    List<Path> listed = (List<Path>) Mod.staticCall("util.ModPaths", "settingFiles");
                    r.put("backupListed", listed.stream().filter(p -> p.startsWith(backupDir())).map(p -> p.getFileName().toString()).toList());
                    r.put("liveListed", listed.contains(live));
                    r.put("storedCast", bool(inProfile, "castAlert"));
                    r.put("alertsKept", Files.isRegularFile(alerts) && Arrays.equals(Files.readAllBytes(alerts), kept[0]));
                    Path alertsStored = stored.resolve(alerts.getFileName());
                    r.put("alertsStored", Files.isRegularFile(alertsStored) && Arrays.equals(Files.readAllBytes(alertsStored), kept[0]));
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
            Thread.sleep(150);
            c.onClient(mc -> {
                try {
                    Mod.setField(instance(RAG), "announceStrength", true);
                    save(instance(RAG));
                    Mod.staticCall(PM, "syncActiveProfile");
                    r.put("storedLater", bool(inProfile, "announceStrength"));
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(PM, "deleteProfile", profile);
                return null;
            });
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                Mod.staticCall(PM, "reloadAllConfigs");
                return null;
            });
        }
        c.note(r.toString());
        c.check(!r.containsKey("error"), "threw: " + r.get("error"));
        c.check(Boolean.TRUE.equals(r.get("saved")) && profile.equals(r.get("active")) && Boolean.FALSE.equals(r.get("storedBefore")),
                "control: the active profile did not take Rag Axe's changed Cast Alert before the Reset: " + r);
        c.check(Boolean.TRUE.equals(r.get("reset")) && Boolean.TRUE.equals(r.get("liveCast")) && Boolean.TRUE.equals(r.get("backupMade")),
                "control: the Reset did not put Rag Axe's Cast Alert back on and keep the old file as its backup: " + r);
        c.check(((List<?>) r.get("backupListed")).isEmpty() && Boolean.TRUE.equals(r.get("liveListed")),
                "the Reset's backup copies are listed as live settings files (" + r.get("backupListed") + "; Rag Axe's live file listed: "
                        + r.get("liveListed") + ")");
        c.check(Boolean.TRUE.equals(r.get("storedCast")),
                "the active profile holds Rag Axe's old Cast Alert after the Reset, so loading the profile brings it back: " + r);
        c.check(Boolean.TRUE.equals(r.get("storedLater")), "a setting changed after the Reset never reached the active profile: " + r);
        c.check(Boolean.TRUE.equals(r.get("alertsKept")) && Boolean.TRUE.equals(r.get("alertsStored")),
                "the Reset on Rag Axe took Dungeon Alerts' file from the game or from the active profile: " + r);
    }

    // ---- 1223: a Reset beside an older build's switch that a config still takes over on a load ----

    private static final String SECRET = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String CLEAR = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String MAP = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String TIP = "com.killer560.hub.pricetooltip.PriceTooltipConfig";
    private static final String BROWSER = "com.killer560.hub.itembrowser.ItemBrowserConfig";

    /** The card whose Reset covers this config, or null. */
    private static Object cardOf(String config) {
        for (Object leaf : MenuACases.leaves()) {
            if (resettable(leaf) && configsOf(leaf).contains(config)) {
                return leaf;
            }
        }
        return null;
    }

    private static Path settingFile(String name) {
        return (Path) Mod.staticCall("util.ModPaths", "config", name);
    }

    /** Saves a config and waits for the write, so its file can be read. */
    private static void store(Object cfg) throws ReflectiveOperationException {
        save(cfg);
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
    }

    private static String bloodRush() throws ReflectiveOperationException {
        return ((Enum<?>) Mod.call(instance(SECRET), "getBloodRush")).name();
    }

    /** Blood Rush after a load of Auto Clear's file as a build from before Blood Rush left it: what a first start takes over. */
    private static String firstStart(Path own) throws ReflectiveOperationException, IOException {
        store(instance(SECRET));
        JsonObject o = json(own);
        o.remove("bloodRush");
        Files.writeString(own, new GsonBuilder().setPrettyPrinting().create().toJson(o), StandardCharsets.UTF_8);
        load(instance(SECRET));
        String got = bloodRush();
        store(instance(SECRET));
        return got;
    }

    /** Resets Auto Clear with no old switch saved, then beside the map's old Auto Blood Rush switch and the old door-only clear. */
    private static void bloodRushAfterReset(Map<String, Object> r, Object card) throws ReflectiveOperationException, IOException {
        Path own = settingFile("killer560smod-autosecret.json");
        Path map = settingFile("killer560smod-livemap.json");
        Mod.setField(instance(MAP), "bloodRushEnabled", false);
        store(instance(MAP));
        Mod.staticCall(RESET, "reset", card);
        r.put("default", bloodRush());
        r.put("plainFirstStart", firstStart(own));
        // On in the map's file and in memory, as for a player who used the old switch: every later save keeps it there.
        Mod.setField(instance(MAP), "bloodRushEnabled", true);
        store(instance(MAP));
        r.put("mapSeeded", bool(map, "bloodRushEnabled"));
        r.put("mapFirstStart", firstStart(own));
        byte[] kept = Files.readAllBytes(map);
        Mod.staticCall(RESET, "reset", card);
        r.put("mapReset", bloodRush());
        JsonObject saved = json(own);
        r.put("mapResetSaved", saved == null || !saved.has("bloodRush") ? null : saved.get("bloodRush").getAsString());
        load(instance(SECRET));
        r.put("mapReload", bloodRush());
        r.put("mapFileKept", Files.isRegularFile(map) && Arrays.equals(Files.readAllBytes(map), kept));
        Mod.setField(instance(MAP), "bloodRushEnabled", false);
        store(instance(MAP));
        Mod.setField(instance(CLEAR), "doorOnly", true);
        store(instance(CLEAR));
        r.put("doorFirstStart", firstStart(own));
        Mod.staticCall(RESET, "reset", card);
        r.put("doorReset", bloodRush());
        load(instance(SECRET));
        r.put("doorReload", bloodRush());
    }

    /** Resets Price Tooltip, switched off, beside the item list's old Show Item Value switch left on. */
    private static void tooltipAfterReset(Map<String, Object> r, Object card) throws ReflectiveOperationException, IOException {
        Path own = settingFile("killer560smod-pricetooltip.json");
        Mod.setField(instance(BROWSER), "showItemValue", true);
        store(instance(BROWSER));
        Mod.setField(instance(TIP), "enabled", false);
        store(instance(TIP));
        byte[] kept = Files.readAllBytes(own);
        Files.delete(own);
        load(instance(TIP));
        r.put("tipFirstStart", Mod.field(instance(TIP), "enabled"));
        Files.write(own, kept);
        load(instance(TIP));
        r.put("tipBefore", Mod.field(instance(TIP), "enabled"));
        Mod.staticCall(RESET, "reset", card);
        r.put("tipReset", Mod.field(instance(TIP), "enabled"));
        load(instance(TIP));
        r.put("tipReload", Mod.field(instance(TIP), "enabled"));
    }

    /**
     * 1223-ui-cardreset-remigrate: a Reset gives a setting its default also while an older build's switch for it is still
     * saved where the config looks on a load. Auto Clear takes Blood Rush over from the map's old Auto Blood Rush switch and
     * from the old door-only clear while its own file has none, and a Reset's load starts without that file too. Price
     * Tooltip takes its on/off switch from the item list's old Show Item Value the same way; a Reset leaves a card's
     * switches as they were, so that one must still be off.
     */
    static void remigrate(UiCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only, skipped");
            return;
        }
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            c.onClient(mc -> {
                try {
                    Object card = cardOf(SECRET);
                    r.put("card", card == null ? null : MenuACases.name(card));
                    if (card != null) {
                        bloodRushAfterReset(r, card);
                    }
                    Object tip = cardOf(TIP);
                    r.put("tipCard", tip == null ? null : MenuACases.name(tip));
                    if (tip != null) {
                        tooltipAfterReset(r, tip);
                    }
                    r.put("held", held());
                } catch (Throwable t) {
                    r.put("error", UiCase.describe(t));
                }
                return null;
            });
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(PM, "reloadAllConfigs");
                } catch (Throwable t) {
                    c.note("reloadAllConfigs after the case: " + UiCase.describe(t));
                }
                return null;
            });
        }
        c.note(r.toString());
        c.check(!r.containsKey("error"), "threw: " + r.get("error"));
        Object card = r.get("card");
        Object def = r.get("default");
        c.check(card != null && def != null, "no card resets AutoSecretConfig any more: this case proves nothing, rewrite it");
        c.check(def.equals(r.get("plainFirstStart")), "control: with no old switch saved anywhere a first start gives Blood Rush "
                + r.get("plainFirstStart") + " and a Reset " + def);
        c.check(Boolean.TRUE.equals(r.get("mapSeeded")) && !def.equals(r.get("mapFirstStart")),
                "control: the map's old Auto Blood Rush switch is no longer taken over on a first start (" + r
                        + "): this case proves nothing, rewrite it");
        c.check(def.equals(r.get("mapReset")) && def.equals(r.get("mapResetSaved")) && def.equals(r.get("mapReload")),
                "a Reset on " + card + " left Blood Rush at " + r.get("mapReset") + " (saved " + r.get("mapResetSaved")
                        + ", after a reload " + r.get("mapReload") + "), taken over again from the map's old Auto Blood Rush switch;"
                        + " its default is " + def);
        c.check(Boolean.TRUE.equals(r.get("mapFileKept")), "the Reset on " + card + " changed or removed the map's settings file: " + r);
        c.check(!def.equals(r.get("doorFirstStart")),
                "control: the old door-only clear is no longer taken over on a first start (" + r + "): drop that part");
        c.check(def.equals(r.get("doorReset")) && def.equals(r.get("doorReload")), "a Reset on " + card + " left Blood Rush at "
                + r.get("doorReset") + " (after a reload " + r.get("doorReload") + "), taken over again from the old door-only clear;"
                + " its default is " + def);
        if (r.get("tipCard") == null) {
            c.note("no card resets PriceTooltipConfig: its part was skipped");
        } else {
            c.check(Boolean.TRUE.equals(r.get("tipFirstStart")),
                    "control: Price Tooltip's switch no longer comes from the item list's old Show Item Value on a first start (" + r
                            + "): drop that part");
            c.check(Boolean.FALSE.equals(r.get("tipBefore")) && Boolean.FALSE.equals(r.get("tipReset"))
                    && Boolean.FALSE.equals(r.get("tipReload")), "a Reset on " + r.get("tipCard")
                    + " switched it on from the item list's old Show Item Value switch; a Reset leaves a card's switches as they were: " + r);
        }
        c.check(((List<?>) r.get("held")).isEmpty(), "a Reset left files waiting in the backup folder: " + r.get("held"));
    }
}
