package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntPredicate;

/**
 * 1211-ui-cardreset and 1211-ui-cardreset-menu: every card with settings of its own can be reset to defaults (saved, only
 * that card's configs) while each of its on/off switches stays as it was, on or off.
 *
 * <p>The sweep takes every resettable card, sets its switches all on, mixed (several switches) and all off, flips one
 * saved boolean that is not a switch, resets and asserts the value came back, the file was saved and the switches did not
 * move. A second card's changed setting must survive the first's reset. The menu case drives the drawer's Reset word.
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
}
