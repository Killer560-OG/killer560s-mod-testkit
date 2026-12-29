package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 1229-ui-cardreset-shared: a card whose settings file other cards also use puts back exactly its own settings. For every
 * such card, every plain setting of every shared config is moved off its default and saved; after the card's Reset its own
 * are at their defaults, every other one keeps the changed value, on the live config and after a reload from disk, and the
 * card's switches have not moved. The Dungeon Map's theme is checked by name.
 */
final class CardResetShared1229Cases {

    private static final String RESET = "gui.CardReset";

    private CardResetShared1229Cases() {
    }

    static void shared(UiCase c) throws Exception {
        c.check(CardResetCases.ready(c), "the ownership scan never finished");
        Path root = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "root"));
        Map<Path, byte[]> before = TextBoxEnterCases.snapshot(root);
        try {
            List<String> bad = c.onClient(mc -> {
                try {
                    List<String> map = dungeonMap();
                    return map.isEmpty() ? run(c) : map;
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            bad.forEach(c::problem);
            c.check(bad.isEmpty(), bad.size() + " problem(s), first: " + (bad.isEmpty() ? "" : bad.get(0)));
        } finally {
            TextBoxEnterCases.restore(root, before);
            c.onClient(mc -> {
                Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
                return null;
            });
        }
    }

    /** Two cards share the map's file: the theme is Dungeon Map's row, the map scale Interactive Map's. */
    private static List<String> dungeonMap() throws ReflectiveOperationException {
        List<String> bad = new ArrayList<>();
        String cfg = "com.killer560.hub.livemap.LiveMapConfig";
        for (boolean dungeon : new boolean[] {true, false}) {
            Object live = instance(cfg);
            Object custom = Mod.enumValue("livemap.MapThemes$Theme", "CUSTOM");
            Mod.call(live, "setMapTheme", custom);
            Mod.call(live, "setMapScale", 8f);
            call(cfg, "save");
            Object card = MenuACases.leaf(dungeon ? "LiveMapTab" : "InteractiveMapTab");
            call(cfg, "load");
            String stored = String.valueOf(Mod.call(instance(cfg), "getMapTheme"));
            Mod.staticCall(RESET, "reset", card);
            live = instance(cfg);
            String theme = String.valueOf(Mod.call(live, "getMapTheme"));
            float scale = (Float) Mod.call(live, "getMapScale");
            String name = MenuACases.name(card);
            if (dungeon ? !theme.equals("REAL") || scale != 8f : !theme.equals("CUSTOM") || scale != 5f) {
                bad.add("Reset on " + name + " left theme " + theme + ", map scale " + scale + " (stored theme " + stored
                        + ", whole " + Mod.staticCall(RESET, "configsOf", card) + ", own "
                        + Mod.staticCall(RESET, "sharedFieldsOf", card) + ")");
            }
        }
        return bad;
    }

    @SuppressWarnings("unchecked")
    private static List<String> run(UiCase c) throws ReflectiveOperationException {
        List<String> bad = new ArrayList<>();
        Map<Object, List<String>> cards = new LinkedHashMap<>();
        Map<String, TreeSet<String>> owned = new TreeMap<>();
        for (Object tab : MenuACases.leaves()) {
            List<String> mine = (List<String>) Mod.staticCall(RESET, "sharedFieldsOf", tab);
            if (mine.isEmpty()) {
                continue;
            }
            cards.put(tab, mine);
            c.note(MenuACases.name(tab) + " owns " + mine.stream().map(CardResetShared1229Cases::shorten).toList());
            for (String f : mine) {
                owned.computeIfAbsent(f.substring(0, f.indexOf('#')), k -> new TreeSet<>()).add(f.substring(f.indexOf('#') + 1));
            }
        }
        Map<String, Object> defaults = new LinkedHashMap<>();
        for (String cfg : owned.keySet()) {
            Constructor<?> ctor = instance(cfg).getClass().getDeclaredConstructor();
            ctor.setAccessible(true);
            Object fresh = ctor.newInstance();
            List<String> unowned = new ArrayList<>();
            for (Field f : fields(fresh.getClass())) {
                defaults.put(cfg + "#" + f.getName(), f.get(fresh));
                if (!owned.get(cfg).contains(f.getName())) {
                    unowned.add(f.getName());
                }
            }
            c.note(shorten(cfg) + " settings no card resets: " + unowned);
        }
        int reset = 0;
        for (Map.Entry<Object, List<String>> card : cards.entrySet()) {
            String name = MenuACases.name(card.getKey());
            for (String cfg : owned.keySet()) {
                Object live = instance(cfg);
                for (Field f : fields(live.getClass())) {
                    Object d = defaults.get(cfg + "#" + f.getName());
                    // Share My Song cannot be pressed back on by an account that is no supporter, so it stays as it is.
                    if (!f.getName().equals("shareSong")) {
                        f.set(live, other(f, d));
                    }
                }
                call(cfg, "save");
                call(cfg, "load");
            }
            Map<String, Object> was = values(owned);
            Map<String, Boolean> switches = CardResetCases.switches(card.getKey());
            Mod.staticCall(RESET, "reset", card.getKey());
            if (!CardResetCases.switches(card.getKey()).equals(switches)) {
                bad.add(name + ": Reset moved its switches from " + switches + " to " + CardResetCases.switches(card.getKey()));
            }
            for (int pass = 0; pass < 2; pass++) {
                String when = pass == 0 ? "" : " after a reload";
                Map<String, Object> now = values(owned);
                for (Map.Entry<String, Object> v : now.entrySet()) {
                    String key = v.getKey();
                    Object old = was.get(key);
                    if (!card.getValue().contains(key)) {
                        if (!same(v.getValue(), old)) {
                            bad.add(name + ": Reset changed another card's " + shorten(key) + " from " + old + " to "
                                    + v.getValue() + when);
                        }
                    } else if (!same(v.getValue(), defaults.get(key))) {
                        // a switch of the card stays as it was
                        if (!same(v.getValue(), old) || !isSwitch(card.getKey(), key, switches)) {
                            bad.add(name + ": " + shorten(key) + " is " + v.getValue() + ", default " + defaults.get(key) + when);
                        }
                    } else if (pass == 0 && !same(old, defaults.get(key))) {
                        reset++;
                    }
                }
                for (String cfg : owned.keySet()) {
                    call(cfg, "load");
                }
            }
        }
        c.note(cards.size() + " cards with shared settings files, " + reset + " changed settings put back");
        if (cards.size() < 10 || reset < 60) {
            bad.add("too little was exercised: " + cards.size() + " cards, " + reset + " settings");
        }
        String map = "com.killer560.hub.livemap.LiveMapConfig#";
        for (String key : new String[] {"mapTheme", "mapScale", "showTeammates"}) {
            if (!owned.getOrDefault("com.killer560.hub.livemap.LiveMapConfig", new TreeSet<>()).contains(key)) {
                bad.add("no card resets " + shorten(map + key));
            }
        }
        return bad;
    }

    private static boolean isSwitch(Object tab, String key, Map<String, Boolean> switches) throws ReflectiveOperationException {
        String cfg = key.substring(0, key.indexOf('#'));
        Object live = instance(cfg);
        Field f = live.getClass().getDeclaredField(key.substring(key.indexOf('#') + 1));
        f.setAccessible(true);
        if (f.getType() != boolean.class) {
            return false;
        }
        f.setBoolean(live, !f.getBoolean(live));
        boolean moved = !CardResetCases.switches(tab).equals(switches);
        f.setBoolean(live, !f.getBoolean(live));
        return moved;
    }

    /** A value other than {@code d} for a plain setting. */
    private static Object other(Field f, Object d) {
        Class<?> t = f.getType();
        if (t == boolean.class) {
            return !(Boolean) d;
        }
        if (t == int.class) {
            return (Integer) d + 1;
        }
        if (t == long.class) {
            return (Long) d + 1;
        }
        if (t == float.class) {
            return (Float) d + 0.25f;
        }
        if (t == double.class) {
            return (Double) d + 0.25;
        }
        Object[] all = t.getEnumConstants();
        return all[d == null ? 0 : (((Enum<?>) d).ordinal() + 1) % all.length];
    }

    private static List<Field> fields(Class<?> type) {
        List<Field> out = new ArrayList<>();
        for (Field f : type.getDeclaredFields()) {
            int m = f.getModifiers();
            Class<?> t = f.getType();
            if (!Modifier.isStatic(m) && !Modifier.isFinal(m) && !Modifier.isTransient(m)
                    && (t == boolean.class || t == int.class || t == long.class || t == float.class || t == double.class
                            || t.isEnum())) {
                f.setAccessible(true);
                out.add(f);
            }
        }
        return out;
    }

    private static Map<String, Object> values(Map<String, TreeSet<String>> configs) throws ReflectiveOperationException {
        Map<String, Object> out = new LinkedHashMap<>();
        for (String cfg : configs.keySet()) {
            Object live = instance(cfg);
            for (Field f : fields(live.getClass())) {
                out.put(cfg + "#" + f.getName(), f.get(live));
            }
        }
        return out;
    }

    private static boolean same(Object a, Object b) {
        return java.util.Objects.equals(a, b);
    }

    private static String shorten(String key) {
        return key.substring(key.lastIndexOf('.', key.indexOf('#') < 0 ? key.length() : key.indexOf('#')) + 1);
    }

    private static Object instance(String cfg) throws ReflectiveOperationException {
        return method(cfg, "getInstance").invoke(null);
    }

    private static Method method(String cfg, String name) throws ReflectiveOperationException {
        Method m = Mod.cls(cfg.substring("com.killer560.hub.".length())).getDeclaredMethod(name);
        m.setAccessible(true);
        return m;
    }

    private static void call(String cfg, String name) throws ReflectiveOperationException {
        Method m = method(cfg, name);
        m.invoke(Modifier.isStatic(m.getModifiers()) ? null : instance(cfg));
    }
}
