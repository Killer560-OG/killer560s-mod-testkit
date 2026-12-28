package dev.testkit.gametest.menu;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1227-menu-blocklist-coverage: every card and on/off row of the menu can be kept off by the block list (mod
 * {@code killswitch/}). For each row: its field set to on, the row reads ON; blocked, it reads OFF, a click leaves the
 * field alone, and the settings file it would save is the same. A row that cannot goes in {@link #NOT_ALONE} with the
 * reason, and the publishing tool refuses it. The walk writes build/testkit-report/blocklist-catalog.json for that tool.
 */
final class BlockList1227Cases {

    private static final String KS = "killswitch.KillSwitch";
    private static final String SW = "killswitch.Switch";

    /** "TabClass/Row label" that cannot be blocked alone, so its feature is blocked instead. */
    static final Map<String, String> NOT_ALONE = Map.ofEntries(
            Map.entry("RuneDisablerTab/* Rune", "ON there means the rune is shown"),
            Map.entry("PosmsgTab/Enabled", "one per message"),
            Map.entry("DvdTab/Background", "one per logo"),
            Map.entry("DvdTab/Change color on corner hit", "one per logo"),
            Map.entry("DvdTab/Change color on any wall hit", "one per logo"),
            Map.entry("Ap3Tab/Force Dungeon", "kept in no setting, off at every start"),
            Map.entry("ShortsTab/Edit Window", "kept in no setting, off at every start"),
            Map.entry("LeftClickSecretsTab/*", "Secret Triggerbot shares these"),
            Map.entry("SecretAuraTab/Trigger *", "Left Click Secrets shares these"),
            Map.entry("LeapMenuTab/Show Map During Clear", "it is one of the leap styles"),
            Map.entry("AutoRoutesTab/Start From Start Node Only", "Legit Mode decides it too"),
            Map.entry("AutoRoutesTab/Start On Predicted Landing", "Legit Mode decides it too"));
    /** Cards with no switch to block. */
    static final Set<String> NO_SWITCH = Set.of("DiscordLinkTab", "ProfilesTab");

    /** The entry of {@link #NOT_ALONE} a row falls under, or null. */
    private static String notAlone(String key) {
        return NOT_ALONE.keySet().stream().filter(k -> key.matches(java.util.regex.Pattern.quote(k).replace("*", "\\E.*\\Q")))
                .findFirst().orElse(null);
    }

    private BlockList1227Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1227-menu-blocklist-coverage", BlockList1227Cases::coverage);
    }

    /** One on/off row as the menu shows it now. */
    private record Row(String label, boolean on, Object widget) {
    }

    private static List<Row> rows(Object tab) {
        List<Row> out = new ArrayList<>();
        for (Object w : (List<?>) Mod.call(tab, "searchScanWidgets")) {
            if (w.getClass().getSimpleName().equals("SettingsButtonWidget") && (Boolean) Mod.call(w, "isSwitch")) {
                out.add(new Row((String) Mod.call(Mod.call(w, "parts"), "label"), (Boolean) Mod.call(w, "isOn"), w));
            }
        }
        return out;
    }

    /** The {@code n}th row called {@code label}, or null. */
    private static Row row(Object tab, String label, int n) {
        return rows(tab).stream().filter(r -> r.label.equals(label)).skip(n).findFirst().orElse(null);
    }

    /** The settings object holding {@code sw}'s field, the class itself for a static field, or null. */
    private static Object holder(Object sw, Field f) throws ReflectiveOperationException {
        if (Modifier.isStatic(f.getModifiers())) {
            return f.getDeclaringClass();
        }
        Class<?> c = f.getDeclaringClass();
        for (String m : new String[]{"getInstance", "get", "cfg"}) {
            try {
                Method get = c.getDeclaredMethod(m);
                if (Modifier.isStatic(get.getModifiers()) && get.getReturnType() == c) {
                    get.setAccessible(true);
                    return get.invoke(null);
                }
            } catch (NoSuchMethodException next) {
                // another name
            }
        }
        for (Field s : c.getDeclaredFields()) {
            if (Modifier.isStatic(s.getModifiers()) && s.getType() == c) {
                s.setAccessible(true);
                return s.get(null);
            }
        }
        return null;
    }

    private static Field fieldOf(Object sw) throws ReflectiveOperationException {
        String id = (String) Mod.field(sw, "id");
        int hash = id.indexOf('#');
        Field f = Mod.cls(id.substring(0, hash).replace('/', '.')).getDeclaredField(id.substring(hash + 1));
        f.setAccessible(true);
        return f;
    }

    private static Map<Path, String> saved(Object holder) {
        Method save;
        try {
            save = holder.getClass().getDeclaredMethod("save");
        } catch (NoSuchMethodException e) {
            return null;
        }
        save.setAccessible(true);
        @SuppressWarnings("unchecked")
        Map<Path, String> out = (Map<Path, String>) Mod.staticCall("shared.SharedWriter", "capture", (Runnable) () -> {
            try {
                save.invoke(Modifier.isStatic(save.getModifiers()) ? null : holder);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        return out;
    }

    /** What is wrong with blocking the {@code n}th row called {@code label}, which shows {@code sw}; null when nothing is. */
    private static String fault(Object tab, String label, int n, Object sw) throws ReflectiveOperationException {
        if (sw == null) {
            return "no setting behind it";
        }
        String id = (String) Mod.field(sw, "id");
        if ((Boolean) Mod.field(sw, "keyed")) {
            Row was = row(tab, label, n);
            if (was == null) {
                return id + ": the row is gone";
            }
            if (!was.on) {
                Mod.call(was.widget, "press");
            }
            try {
                Row on = row(tab, label, n);
                return on == null || !on.on ? null : blocked(tab, label, n, sw, id, true, () -> null);
            } finally {
                if (!was.on) {
                    Mod.call(row(tab, label, n).widget, "press");
                }
            }
        }
        Field f = fieldOf(sw);
        Object of = Modifier.isStatic(f.getModifiers()) ? null : holder(sw, f);
        if (of == null && !Modifier.isStatic(f.getModifiers())) {
            return id + ": several features share this class";
        }
        Object raw = f.get(of);
        try {
            f.set(of, true);
            Row on = row(tab, label, n);
            Map<Path, String> before = of == null ? null : saved(of);
            return blocked(tab, label, n, sw, id, on != null && on.on, () -> !Boolean.TRUE.equals(f.get(of)) ? ": a click changed the player's own value"
                    : before != null && !before.equals(saved(of)) ? ": the settings file changes while blocked" : null);
        } finally {
            f.set(of, raw);
        }
    }

    private interface Then {
        String fault() throws ReflectiveOperationException;
    }

    @SuppressWarnings("unchecked")
    private static String blocked(Object tab, String label, int n, Object sw, String id, boolean wasOn, Then then) throws ReflectiveOperationException {
        Map<Object, Object> blocked = (Map<Object, Object>) Mod.field(KS, "BLOCKED");
        try {
            Mod.setField(sw, "state", 2);
            Mod.setField(SW, "watching", true);
            blocked.put(sw, entry("coverage", "x", null));
            Row off = row(tab, label, n);
            if (off == null) {
                return wasOn ? id + ": the row is gone while blocked" : null;
            }
            if (off.on) {
                return id + ": reads ON while blocked";
            }
            if (wasOn && Mod.call(off.widget, "blockedReason") == null) {
                return id + ": no reason on the row";
            }
            Mod.call(off.widget, "press");
            if (row(tab, label, n) instanceof Row r && r.on) {
                return id + ": a click turned it on";
            }
            String more = then.fault();
            return more == null ? null : id + more;
        } finally {
            blocked.remove(sw);
            Mod.setField(sw, "state", 0);
            Mod.setField(SW, "watching", !blocked.isEmpty());
        }
    }

    static Object entry(String id, String feature, String setting) {
        try {
            var c = Mod.cls("killswitch.BlockList$Entry").getDeclaredConstructors()[0];
            c.setAccessible(true);
            return c.newInstance(id, feature, setting, 0L, 0L, List.of(), List.of(), List.of("release", "dev"), "a test", false);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void coverage(Session c) throws Exception {
        JsonArray catalog = new JsonArray();
        List<String> gaps = new ArrayList<>();
        Set<String> unused = new TreeSet<>(NOT_ALONE.keySet());
        unused.addAll(NO_SWITCH);
        int[] ok = new int[1];
        List<Object> tabs = c.onClient(mc -> new ArrayList<Object>((List<?>) Mod.staticCall("gui.ModScreen", "allLeaves")));
        for (Object tab : tabs) {
            c.onClient(mc -> {
                String id = (String) Mod.staticCall("gui.ModScreen", "id", tab);
                JsonObject card = new JsonObject();
                card.addProperty("feature", id);
                card.addProperty("name", (String) Mod.field(tab, "name"));
                List<?> found = (List<?>) Mod.staticCall(KS, "resolve", tab, "");
                boolean master = found.stream().anyMatch(r -> (Boolean) Mod.call(r, "master"));
                long switches = found.stream().filter(r -> Mod.call(r, "shows") != null && (!master || (Boolean) Mod.call(r, "master"))).count();
                card.addProperty("switches", switches);
                card.addProperty("protects", ((Set<?>) Mod.field(KS, "PROTECTS")).contains(id));
                if (switches == 0 && !card.get("protects").getAsBoolean() && !unused.remove(id) && !NO_SWITCH.contains(id)) {
                    gaps.add(id + ": the card has no switch that can be blocked");
                }
                Set<String> settings = new java.util.TreeSet<>();
                JsonObject refused = new JsonObject();
                Map<Object, String> seen = new IdentityHashMap<>();
                Map<String, Integer> times = new LinkedHashMap<>();
                for (Object r : found) {
                    String label = (String) Mod.call(r, "label");
                    Object sw = Mod.call(r, "shows");
                    int n = times.merge(label, 1, Integer::sum) - 1;
                    String[] fault = new String[1];
                    try {
                        Mod.staticCall("shared.SharedWriter", "capture", (Runnable) () -> {
                            try {
                                fault[0] = fault(tab, label, n, sw);
                            } catch (ReflectiveOperationException e) {
                                throw new AssertionError(e);
                            }
                        });
                    } catch (RuntimeException | AssertionError e) {
                        fault[0] = String.valueOf(e.getCause() == null ? e : e.getCause());
                    }
                    if (fault[0] == null && seen.containsKey(sw) && !seen.get(sw).equals(label)) {
                        fault[0] = Mod.field(sw, "id") + ": the same setting as " + seen.get(sw);
                    }
                    if (sw != null) {
                        seen.putIfAbsent(sw, label);
                    }
                    String key = id + "/" + label;
                    if (fault[0] == null) {
                        settings.add(label);
                        ok[0]++;
                    } else {
                        String known = notAlone(key);
                        if (known != null) {
                            unused.remove(known);
                        }
                        refused.addProperty(label, known == null ? "it keeps no switch of its own" : NOT_ALONE.get(known));
                        if (known == null && !card.get("protects").getAsBoolean()) {
                            gaps.add(key + ": " + fault[0]);
                        }
                    }
                }
                refused.keySet().forEach(settings::remove);
                card.add("refused", refused);
                JsonArray names = new JsonArray();
                settings.forEach(names::add);
                card.add("settings", names);
                catalog.add(card);
                return null;
            });
        }
        Path out = Path.of(System.getProperty("testkit.reportDir", "build/testkit-report"), "blocklist-catalog.json");
        Files.createDirectories(out.toAbsolutePath().getParent());
        Files.writeString(out, new GsonBuilder().setPrettyPrinting().create().toJson(catalog));
        Files.writeString(out.resolveSibling("blocklist-gaps.txt"), String.join("\n", gaps));
        c.note(tabs.size() + " cards, " + ok[0] + " on/off rows can be blocked alone, " + gaps.size() + " gaps");
        c.check(ok[0] > 500, "the walk found only " + ok[0] + " on/off rows");
        c.check(gaps.isEmpty(), gaps.size() + " cards or rows the block list cannot reach (see blocklist-gaps.txt): "
                + gaps.stream().limit(12).toList());
        c.check(unused.isEmpty(), "listed as not blockable but gone or blockable now: " + unused);
    }
}
