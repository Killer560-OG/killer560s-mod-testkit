package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.Screen;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1211-ui-cardreset and 1211-ui-cardreset-menu (mod cardreset-1211): every card with settings of its own can be reset
 * to defaults (saved, only that card's configs) and shows a "changed from default" dot only while a setting differs.
 *
 * <p>The sweep takes every resettable card, puts it at its defaults, flips one saved boolean of its configs, asserts the
 * dot turns on, resets and asserts the value came back, the dot is off and the file was saved. A second card's changed
 * setting must survive the first's reset. The menu case drives the drawer's Reset word with real clicks.
 */
final class CardResetCases {

    private static final String RESET = "gui.CardReset";

    private CardResetCases() {
    }

    private record Flip(Object cfg, Field field, boolean old) {
    }

    /** A config's load() replaces its singleton, so a held instance goes stale after a reset: fetch the live one. */
    private static Object cur(Flip f) throws ReflectiveOperationException {
        return instance(f.cfg.getClass().getName());
    }

    private static boolean ready(UiCase c) throws InterruptedException {
        c.onClient(mc -> MenuACases.leaves());
        for (int i = 0; i < 60; i++) {
            if ((Boolean) c.onClient(mc -> Mod.staticCall(RESET, "ready"))) {
                return true;
            }
            Thread.sleep(250);
        }
        return false;
    }

    private static boolean resettable(Object tab) {
        return (Boolean) Mod.staticCall(RESET, "resettable", tab);
    }

    /** Works the dot out the way the menu does (a few configs a frame) until it settles. */
    private static boolean dot(Object tab) {
        Mod.staticCall(RESET, "invalidate");
        boolean on = false;
        for (int i = 0; i < 8; i++) {
            Mod.staticCall(RESET, "newFrame");
            on = (Boolean) Mod.staticCall(RESET, "changed", tab);
            if (on) {
                break;
            }
        }
        return on;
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

    /** Flips one saved boolean of the card's configs until its dot is on; null when none of them is saved. */
    private static Flip flip(Object tab) throws ReflectiveOperationException {
        for (String name : configsOf(tab)) {
            Object cfg = instance(name);
            for (Class<?> k = cfg.getClass(); k != null && k != Object.class; k = k.getSuperclass()) {
                for (Field f : k.getDeclaredFields()) {
                    if (f.getType() != boolean.class || Modifier.isStatic(f.getModifiers()) || Modifier.isFinal(f.getModifiers())
                            || Modifier.isTransient(f.getModifiers())) {
                        continue;
                    }
                    f.setAccessible(true);
                    boolean old = f.getBoolean(cfg);
                    f.setBoolean(cfg, !old);
                    save(cfg);
                    if (dot(tab)) {
                        return new Flip(cfg, f, old);
                    }
                    f.setBoolean(cfg, old);
                    save(cfg);
                }
            }
        }
        return null;
    }

    static void sweep(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        List<String> bad = new ArrayList<>();
        int[] n = new int[4]; // 0 resettable, 1 swept, 2 no saved boolean to flip, 3 not resettable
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
                        if (dot(tab)) {
                            return name + ": dot still on right after a reset";
                        }
                        Flip f = flip(tab);
                        if (f == null) {
                            n[2]++;
                            return null;
                        }
                        n[1]++;
                        if (pair[0] == null) {
                            pair[0] = tab;
                            pair[1] = f;
                        } else if (pair[2] == null) {
                            pair[2] = tab;
                            pair[3] = f;
                        }
                        Mod.staticCall(RESET, "reset", tab);
                        if (f.field.getBoolean(cur(f)) != f.old) {
                            return name + ": " + f.field.getName() + " is not back to its default after Reset";
                        }
                        if (dot(tab)) {
                            return name + ": dot still on after Reset";
                        }
                        load(cur(f));
                        if (f.field.getBoolean(cur(f)) != f.old) {
                            return name + ": " + f.field.getName() + " did not survive a reload from disk";
                        }
                        return null;
                    } catch (ReflectiveOperationException e) {
                        return name + ": " + UiCase.describe(e);
                    }
                });
                if (why != null) {
                    c.problem(why);
                    bad.add(why);
                }
            }
            c.note("resettable cards " + n[0] + ", swept " + n[1] + ", no saved boolean " + n[2] + ", not resettable " + n[3]);
            c.check(n[1] >= 40, "only " + n[1] + " cards were flipped and reset (expected 40+)");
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
                        if (!dot(pair[2])) {
                            return "the second card lost its dot";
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
                            break;
                        }
                    }
                    if (tab == null) {
                        return "no resettable card could be flipped";
                    }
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
                    if (dot(tab)) {
                        return "dot still on after the drawer's Reset";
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

    /** A game killed while the defaults were read leaves a pending copy of the file; the next scan puts it back and reloads. */
    static void crash(UiCase c) throws Exception {
        c.check(ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        try {
            String why = c.onClient(mc -> {
                try {
                    for (Object tab : MenuACases.leaves()) {
                        Flip f;
                        if (!resettable(tab) || (f = flip(tab)) == null) {
                            continue;
                        }
                        Path live = null;
                        for (Class<?> k = cur(f).getClass(); k != null && live == null; k = k.getSuperclass()) {
                            for (Field pf : k.getDeclaredFields()) {
                                pf.setAccessible(true);
                                if (Modifier.isStatic(pf.getModifiers()) && pf.getType() == Path.class
                                        && pf.get(null) instanceof Path p && java.nio.file.Files.isRegularFile(p)) {
                                    live = p;
                                    break;
                                }
                            }
                        }
                        if (live == null) {
                            f.field.setBoolean(cur(f), f.old);
                            save(cur(f));
                            continue;
                        }
                        Method pm = Mod.cls("gui.CardReset").getDeclaredMethod("pending", Path.class);
                        pm.setAccessible(true);
                        Path pend = (Path) pm.invoke(null, live);
                        java.nio.file.Files.createDirectories(pend.getParent());
                        java.nio.file.Files.copy(live, pend, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                        // the window: live file gone and the defaults saved, the game dies here
                        java.nio.file.Files.delete(live);
                        f.field.setBoolean(cur(f), f.old);
                        save(cur(f));
                        if (f.field.getBoolean(cur(f)) != f.old) {
                            return "setup failed";
                        }
                        Mod.staticCall(RESET, "scan", MenuACases.leaves());
                        for (int i = 0; i < 80 && !(Boolean) Mod.staticCall(RESET, "ready"); i++) {
                            Thread.sleep(250);
                        }
                        if (java.nio.file.Files.exists(pend)) {
                            return MenuACases.name(tab) + ": pending copy not consumed";
                        }
                        if (f.field.getBoolean(cur(f)) == f.old) {
                            return MenuACases.name(tab) + ": the pending file was not restored into the config";
                        }
                        return null;
                    }
                    return "no resettable card with a saved file could be used";
                } catch (Exception e) {
                    return UiCase.describe(e);
                }
            });
            c.check(why == null, why);
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
        }
    }
}
