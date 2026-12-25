package dev.testkit.gametest.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.loader.api.FabricLoader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * 1223-ui-release2612: a player who updates from release "26.1.2 (final)", which has 1.1.0's number, keeps every setting. In
 * {@code testkit-ui/release2612.json}, "files" is what that release's own config classes saved with every switch turned over and every
 * number moved, and "gone" what later builds dropped, renamed or changed on purpose.
 */
final class Release2612Cases {

    /** On by default in that release and off by default now. */
    private static final Set<String> WAS_ON = new TreeSet<>(Set.of("auction ahEnabled", "auction bazaarEnabled", "clicktranslate enabled",
            "commandkeybinds enabled", "commandkeybinds shortcuts/enabled", "croesus chestProfitEnabled", "croesus loggerEnabled",
            "emotes enabled", "experiments enabled", "experiments profitTrackerEnabled", "gifplayer audioEnabled", "gifplayer enabled",
            "legitgfs enabled", "objecthider objectHiderEnabled", "partyfinder-custom enabled", "posmsg enabled", "rngmeter enabled",
            "storageoverlay enabled", "teammelody shareProgress"));

    private Release2612Cases() {
    }

    /** Each install is started in an emptied settings folder. All in one client-thread call, so nothing acts on the planted settings. */
    static void update(UiCase c) {
        List<String> wrong = new ArrayList<>();
        try {
            c.onClient(mc -> {
                try {
                    Path root = Release110Cases.putAside();
                    try {
                        installs(c, root, wrong);
                    } finally {
                        Release110Cases.bringBack(c, root);
                    }
                } catch (Throwable t) {
                    throw new AssertionError(t);
                }
                return null;
            });
        } finally {
            wrong.forEach(c::problem);
        }
    }

    private static void installs(UiCase c, Path root, List<String> wrong) throws Throwable {
        Release110Cases.empty(root);
        Release110Cases.start();
        Map<String, JsonElement> fresh = settings(c, root);
        c.note(fresh.size() + " settings of today's mod");
        Release110Cases.start();
        expect(wrong, "this build's second start", settings(c, root), fresh, Set.of());

        Release110Cases.empty(root);
        stamp();
        Release110Cases.start();
        expect(wrong, "nothing ever changed", settings(c, root), fresh, WAS_ON);

        Release110Cases.empty(root);
        stamp();
        JsonObject fixture = fixture();
        for (Map.Entry<String, JsonElement> f : fixture.getAsJsonObject("files").entrySet()) {
            plant(root.resolve(f.getKey()), f.getValue().toString());
        }
        Release110Cases.start();
        arrived(wrong, c, fixture, settings(c, root));

        // A build after the release, which has shown its tour: what is off there was switched off, or never on.
        Release110Cases.empty(root);
        stamp();
        plant((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-intro.json"), "{\"seen\":true}");
        Release110Cases.start();
        expect(wrong, "a later build", settings(c, root), fresh, Set.of("intro seen"));

        // Loading a profile leaves only its own files before the fixes run.
        for (String minecraft : List.of("26.2", "26.1.2")) {
            Release110Cases.empty(root);
            Mod.staticCall("configversion.ConfigMigrations", "runForProfile", "1.1.0", minecraft);
            expect(wrong, "a profile saved on " + minecraft, settings(c, root), fresh, minecraft.equals("26.1.2") ? WAS_ON : Set.of());
        }
    }

    private static void expect(List<String> wrong, String install, Map<String, JsonElement> now, Map<String, JsonElement> fresh, Set<String> want) {
        Set<String> changed = new TreeSet<>(fresh.keySet());
        changed.addAll(now.keySet());
        changed.removeIf(k -> now.containsKey(k) && now.get(k).equals(fresh.get(k)));
        if (!changed.equals(want)) {
            Set<String> missing = new TreeSet<>(want);
            missing.removeAll(changed);
            changed.removeAll(want);
            wrong.add("[" + install + "] not switched on: " + missing + ", changed besides: " + changed);
        }
    }

    /** Every setting in the release's files that today's mod reads differently. */
    private static void arrived(List<String> wrong, UiCase c, JsonObject fixture, Map<String, JsonElement> now) {
        Set<String> gone = new TreeSet<>();
        fixture.getAsJsonArray("gone").forEach(g -> gone.add(g.getAsString()));
        Map<String, JsonElement> then = new TreeMap<>();
        fixture.getAsJsonObject("files").entrySet().forEach(f -> leaves(name(Path.of(f.getKey())), "", f.getValue(), then));
        int same = 0;
        for (Map.Entry<String, JsonElement> e : then.entrySet()) {
            String k = e.getKey().replaceFirst("^posmsg entries/", "posmsg-entries entries/"); // now in a file every profile shares
            if (e.getValue().equals(now.get(k))) {
                same++;
            } else if (!gone.contains(k)) {
                wrong.add("[everything changed] " + k + " was " + e.getValue() + ", now " + now.get(k) + " (removed on purpose? add it to \"gone\")");
            }
        }
        c.note(same + " of the release's " + then.size() + " settings arrived");
        if (same < 1500) {
            wrong.add("[everything changed] only " + same + " settings compared equal");
        }
    }

    /** What every class that keeps settings holds after reading the folder, by file, key and the path below it: saved to an empty folder. */
    private static Map<String, JsonElement> settings(UiCase c, Path root) throws Throwable {
        List<ConfigSweep.Singleton> stores = ConfigSweep.stores(c);
        for (ConfigSweep.Singleton s : stores) {
            ConfigSweep.loadAny(s);
        }
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        Release110Cases.empty(root);
        for (ConfigSweep.Singleton s : stores) {
            ConfigSweep.saveAny(s);
        }
        Mod.staticCall("shared.SharedWriter", "drain", 3000L);
        Map<String, JsonElement> all = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".json")).toList()) {
                leaves(name(p), "", JsonParser.parseString(ConfigSweep.read(p)), all);
            }
        }
        return all;
    }

    private static void leaves(String file, String at, JsonElement v, Map<String, JsonElement> out) {
        if (v.isJsonObject()) {
            JsonObject o = v.getAsJsonObject();
            for (String k : o.keySet()) {
                // a random id, a file version, or a note that a change of this kind was made
                if (!(k.equals("id") && o.has("name")) && !ConfigSweep.isVersionKey(k) && !ConfigSweep.isMarker(file, k)) {
                    leaves(file, at.isEmpty() ? k : at + "/" + k, o.get(k), out);
                }
            }
        } else if (v.isJsonArray() && !v.getAsJsonArray().isEmpty() && v.getAsJsonArray().get(0).isJsonObject()) {
            for (int i = 0; i < v.getAsJsonArray().size(); i++) {
                JsonElement e = v.getAsJsonArray().get(i);
                leaves(file, at + "/" + (e.isJsonObject() && e.getAsJsonObject().has("name") ? e.getAsJsonObject().get("name").getAsString() : i), e, out);
            }
        } else {
            out.put(file + " " + at, v);
        }
    }

    private static String name(Path file) {
        return file.getFileName().toString().replaceFirst("^killer560smod-", "").replaceFirst("\\.json$", "");
    }

    /** The stamp as that release wrote it. */
    private static void stamp() throws Exception {
        plant((Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-configversion.json"),
                "{\"lastVersion\":\"1.1.0\",\"lastRunEpochMillis\":1762200000000}");
    }

    private static void plant(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static JsonObject fixture() throws Exception {
        return JsonParser.parseString(Files.readString(FabricLoader.getInstance().getModContainer("testkit-gametest")
                .flatMap(m -> m.findPath("testkit-ui/release2612.json")).orElseThrow())).getAsJsonObject();
    }
}
