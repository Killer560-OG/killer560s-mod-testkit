package dev.testkit.gametest.ui;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.mod.Quiet;

import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * A player who updates from release 1.1.0 keeps every setting. The files under {@code testkit-ui/release110} were written by the release
 * jar's own config classes with every setting moved off its default; {@code reads.json} holds what the release's getters returned for
 * them ("touched") and with no file at all ("defaults").
 */
final class Release110Cases {

    private static final String RES = "testkit-ui/release110/";

    /** Not settings any more: the lyrics need no Last.fm account. */
    private static final Set<String> GONE = Set.of("spotify.SpotifyLyricsFeature.lastFmApiKey",
            "spotify.SpotifyLyricsFeature.lastFmUsername", "spotify.SpotifyLyricsFeature.lyricTimingOffsetMs");
    /** Defaults changed on purpose since the release: only a value the player saved has to come back. */
    private static final Set<String> NEW_DEFAULT = Set.of("experiments.ExperimentsConfig.getDelayMs",
            "experiments.ExperimentsConfig.getFirstClickDelayMs", "experiments.ExperimentsConfig.getRandomDelayMaxMs",
            "experiments.ExperimentsConfig.getTitanicMaxPriceCoins", "experiments.ExperimentsConfig.isAutoSwapGuardianPet",
            "terminals.TerminalSolverConfig.getAutoClickMaxDelayMs", "spotify.SpotifyLyricsFeature.fullLyrics",
            // on in the release, but silent without an account: checked on its own below
            "spotify.SpotifyLyricsFeature.enabled");
    /** Never planted in a client that really starts: a dead proxy, a borderless window, a lookup of the song that is playing. */
    private static final Set<String> NOT_SEEDED = Set.of("proxy.config.ProxyConfig", "window.WindowModeConfig",
            "spotify.SpotifyLyricsFeature");
    /** On by default in the release, off by default now. */
    private static final List<String> WAS_ON = List.of("clicktranslate.ClickTranslateConfig", "emotes.ChatEmoteConfig",
            "experiments.ExperimentsConfig", "gifplayer.GifPlayerConfig", "rngmeter.RngMeterConfig", "storageoverlay.StorageOverlayConfig");

    private Release110Cases() {
    }

    /**
     * 1222-ui-release110: each kind of install is started in an emptied settings folder with ModBoot's own steps, then read back. All in one
     * client-thread call, so nothing acts on the planted settings; the folder is put back at the end.
     */
    static void update(UiCase c) {
        List<String> lost = c.onClient(mc -> {
            try {
                return installs(c);
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
        lost.forEach(c::problem);
    }

    /** 1222-ui-boot-release110: the same values in a client that was started on the release's files, before anything else touches them. */
    static void boot(UiCase c) {
        if (!c.onClient(mc -> "fixture-not-a-token".equals(Mod.get("accounts.core.SessionLoginStore", "getToken")))) {
            c.skipCase("not started on the release's files: run with -PseedConfig=src/gametest/resources/" + RES + "config");
        }
        Set<String> skip = new HashSet<>(GONE);
        skip.addAll(NOT_SEEDED);
        c.onClient(mc -> compare("a real start", "touched", skip)).forEach(c::problem);
    }

    /** Copies the settings folder aside, for {@link #bringBack}. */
    static Path putAside() throws IOException {
        Path root = (Path) Mod.staticCall("util.ModPaths", "root");
        if (shared().startsWith(Path.of(System.getProperty("user.home"), ".killer560smod"))) {
            throw new AssertionError("this client uses the real shared folder " + shared());
        }
        copy(root, backup());
        // As at a start: until the first tick no window follows its settings and gives its size to them.
        Mod.setField("window.WindowModeFeature", "appliedStartupState", false);
        return root;
    }

    /** The settings folder as it was, read again by every class that keeps settings. */
    static void bringBack(UiCase c, Path root) throws Throwable {
        empty(root);
        copy(backup(), root);
        empty(backup());
        for (ConfigSweep.Singleton s : ConfigSweep.stores(c)) {
            ConfigSweep.loadAny(s);
        }
        load();
        Mod.setField("window.WindowModeFeature", "appliedStartupState", true);
        if (Quiet.enabled()) {
            Quiet.apply();
        }
        Mod.staticCall("util.SkyblockGate", "setEnabled", false);
    }

    private static Path backup() {
        return FabricLoader.getInstance().getConfigDir().resolveSibling("release110-backup");
    }

    private static Path shared() {
        return (Path) Mod.staticCall("shared.SharedRecords", "root");
    }

    private static List<String> installs(UiCase c) throws Throwable {
        Path config = FabricLoader.getInstance().getConfigDir();
        Path gifs = config.resolve("killer560smod-gifs");
        Path root = putAside();
        List<String> lost = new ArrayList<>();
        try {
            // Nothing ever changed: the release left only the folders it makes at every start.
            empty(root);
            Files.createDirectories(gifs);
            Files.createDirectories(config.resolve("killer560smod-jumpscare"));
            start();
            lost.addAll(compare("nothing changed", "defaults", union(GONE, NEW_DEFAULT)));

            // Closed between moving the files and running the fixes: the next start still does them.
            empty(root);
            Files.createDirectories(gifs);
            Mod.staticCall("util.ModPaths", "migrateAll");
            start();
            lost.addAll(switches("closed during the first start", true));

            // Everything changed.
            empty(root);
            copy(resource("config"), config);
            copy(resource("config-inprocess"), config);
            start();
            lost.addAll(compare("everything changed", "touched", GONE));

            // Lyrics that were on but never set up would start posting to party chat.
            empty(root);
            Files.createDirectories(gifs);
            Files.writeString(config.resolve("spotify-lyrics-lastfm.json"),
                    "{\"enabled\":true,\"apiKey\":\"\",\"username\":\"\",\"chatDestination\":\"PARTY\"}", StandardCharsets.UTF_8);
            start();
            if ((Boolean) Mod.staticField("spotify.SpotifyLyricsFeature", "enabled")) {
                lost.add("[lyrics never set up] Spotify lyrics are on and would post to chat");
            }

            // A new player, and one who already moved on, get nothing switched on.
            empty(root);
            start();
            lost.addAll(switches("a new install", false));
            Files.createDirectories(gifs);
            start();
            lost.addAll(switches("an install already on this version", false));

            lost.addAll(order());
        } finally {
            Files.deleteIfExists(shared().resolve("gifs").resolve("dance.gif"));
            bringBack(c, root);
        }
        return lost;
    }

    /** ModBoot's order: move the old files, look for broken ones, run the fixes, then load. */
    static void start() {
        Mod.staticCall("shared.SharedFolders", "forgetForTest");
        Mod.staticCall("util.ModPaths", "migrateAll");
        Mod.staticCall("util.ConfigJson", "backupUnreadableSettings");
        Mod.staticCall("configversion.ConfigMigrations", "run");
        load();
    }

    static void load() {
        // Keeps its values when it has no file.
        Mod.setField("spotify.SpotifyLyricsFeature", "enabled", false);
        Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs");
        // Read once at a start, so a profile does not reload them.
        Mod.staticCall("spotify.SpotifyLyricsFeature", "loadConfig");
        for (String store : List.of("accounts.core.SessionLoginStore", "proxy.config.ProxyConfig", "rngmeter.RngItemLog",
                "storageoverlay.StorageOverlayCache", "cringe.CringeLines", "dvd.DvdConfig")) {
            Mod.staticCall(store, "load");
        }
        Mod.setField("proxy.config.AccountProxyStore", "cache", null);
    }

    /** Every value the release read ({@code variant} of reads.json) that today's mod reads differently. */
    private static List<String> compare(String install, String variant, Set<String> skip) {
        List<String> lost = new ArrayList<>();
        int same = 0;
        for (Map.Entry<String, JsonElement> cls : reads().getAsJsonObject(variant).entrySet()) {
            for (Map.Entry<String, JsonElement> e : cls.getValue().getAsJsonObject().entrySet()) {
                String at = cls.getKey() + "." + e.getKey();
                if (skip.contains(cls.getKey()) || skip.contains(at)) {
                    continue;
                }
                String was = e.getValue().isJsonObject() ? e.getValue().toString() : e.getValue().getAsString();
                String now;
                try {
                    now = today(cls.getKey(), e.getKey(), was);
                } catch (Throwable t) {
                    now = UiCase.describe(t);
                }
                if (sameValue(was, now)) {
                    same++;
                } else {
                    lost.add("[" + install + "] " + at + " was " + was + " in 1.1.0, now " + now);
                }
            }
        }
        System.out.println("[release110] " + install + ": " + same + " settings arrived, " + lost.size() + " did not");
        if (same < 40) {
            lost.add("[" + install + "] only " + same + " settings compared equal");
        }
        return lost;
    }

    /** What the release called {@code key}, read from today's mod and put the release's way. */
    private static String today(String cls, String key, String was) {
        if (key.startsWith("element ")) {
            String id = key.substring(8);
            int[] at = (int[]) Mod.call(Mod.cfg(cls), "getPosition", id, -1, -1);
            return at[0] + "," + at[1] + "," + Mod.call(Mod.cfg(cls), "getScale", id, -1f);
        }
        if (key.startsWith("gif ")) {
            return word(Mod.call(Mod.cfg(cls), "isGifFileEnabled", key.substring(4)));
        }
        if (key.startsWith("audio ")) {
            return word(Mod.call(Mod.cfg(cls), "isAudioFileEnabled", key.substring(6)));
        }
        switch (cls + "." + key) {
            case "experiments.ExperimentsConfig.getEmergencyCancelKeyCode":
                return word(Mod.get("macrostop.MacroStopConfig", key));
            case "terminals.TerminalSolverConfig.getMelodyLookaheadClicks": {
                // The release counted the matched row too; the saved number was turned into the extra rows.
                int extra = (Integer) Mod.get(cls, key);
                return String.valueOf(extra == 0 ? 0 : extra + 1);
            }
            case "secrets.SecretsConfig.isButtonsFullBox":
                return String.valueOf(word(Mod.get(cls, "getButtonShape")).equals("FULL"));
            case "storageoverlay.StorageOverlayConfig.isDarkMode":
                return String.valueOf((Boolean) Mod.get(cls, "isFollowMenu") || !word(Mod.get(cls, "getTheme")).equals("LIGHT"));
            case "storageoverlay.StorageOverlayConfig.getCustomNames": {
                JsonObject now = new JsonObject();
                for (String page : JsonParser.parseString(was).getAsJsonObject().keySet()) {
                    now.addProperty(page, (String) Mod.call(Mod.cfg(cls), "getCustomName", page));
                }
                return now.toString();
            }
            default:
                break;
        }
        switch (cls) {
            case "spotify.SpotifyLyricsFeature":
                return word(Mod.staticField(cls, key));
            case "dvd.DvdEntry":
                return word(Mod.field(((List<?>) Mod.call(Mod.cfg("dvd.DvdConfig"), "entries")).get(0), key));
            case "gifplayer.GifPlayerFeature":
                // Its old folder moves into the shared one the first time it is asked for.
                return Files.exists(((Path) Mod.staticCall(cls, "folder")).resolve(was)) ? was : "no file";
            case "rngmeter.RngItemLog": {
                StringBuilder now = new StringBuilder();
                ((Map<?, ?>) Mod.staticCall(cls, "get", key)).forEach((item, price) -> now.append(item).append(' ').append(price));
                return now.toString();
            }
            case "proxy.config.AccountProxyStore": {
                Object p = Mod.staticCall(cls, "get", key);
                return p == null ? "no proxy" : word(Mod.call(p, "getType")) + " " + Mod.call(p, "getAddressString") + " "
                        + Mod.call(p, "getUsername") + " " + Mod.call(p, "getPassword");
            }
            case "storageoverlay.StorageOverlayCache": {
                Object cache = Mod.cfg(cls);
                boolean contents = (Boolean) Mod.call(cache, "hasContents", was);
                boolean known = ((List<?>) Mod.call(cache, "knownKeysFor", was)).contains(was);
                return known && contents == key.equals("page") ? was : "known " + known + ", contents " + contents;
            }
            case "cringe.CringeLines": {
                boolean there = ((List<?>) Mod.staticCall(cls, "all")).contains(was);
                return there == key.startsWith("deleted") ? (there ? "a deleted line is back" : "the line is gone") : was;
            }
            default:
                return word(Mod.get(cls, key));
        }
    }

    private static String word(Object v) {
        return v instanceof Enum<?> e ? e.name() : String.valueOf(v);
    }

    private static boolean sameValue(String was, String now) {
        if (was.equals(now)) {
            return true;
        }
        try {
            return Math.abs(Double.parseDouble(was) - Double.parseDouble(now)) < 1e-4;
        } catch (NumberFormatException words) {
            return false;
        }
    }

    private static List<String> switches(String install, boolean on) {
        List<String> wrong = new ArrayList<>();
        for (String cls : WAS_ON) {
            if ((Boolean) Mod.get(cls, "isEnabled") != on) {
                wrong.add("[" + install + "] " + cls + " is " + (on ? "off" : "on"));
            }
        }
        return wrong;
    }

    /** A fix runs for every version older than it, however many were skipped, and for no other. */
    @SuppressWarnings("unchecked")
    private static List<String> order() {
        String cls = "configversion.ConfigMigrations";
        List<Object> fixes = (List<Object>) Mod.staticField(cls, "MIGRATIONS");
        List<Object> before = new ArrayList<>(fixes);
        List<String> wrong = new ArrayList<>();
        int[] ran = new int[1];
        Runnable fix = () -> ran[0]++;
        try {
            fixes.clear();
            fixes.add(Mod.cls(cls + "$Migration").getConstructors()[0].newInstance("1.0.10", "testkit", fix));
            String[][] rows = {{null, "1"}, {"0", "1"}, {"1.0.9", "1"}, {"1.0.10", "0"}, {"1.0.11", "0"}, {"1.1.0", "0"}};
            for (String[] row : rows) {
                ran[0] = 0;
                Mod.staticCall(cls, "runForProfile", row[0], "26.3");
                if (!row[1].equals(String.valueOf(ran[0]))) {
                    wrong.add("[version order] settings from " + row[0] + ": the 1.0.10 fix ran " + ran[0] + " time(s), not " + row[1]);
                }
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            fixes.clear();
            fixes.addAll(before);
        }
        return wrong;
    }

    // ---- files ------------------------------------------------------------------------------------------------

    private static Path resource(String name) {
        return FabricLoader.getInstance().getModContainer("testkit-gametest").flatMap(m -> m.findPath(RES + name))
                .orElseThrow(() -> new AssertionError("no resource " + RES + name));
    }

    private static JsonObject reads() {
        try {
            return JsonParser.parseString(Files.readString(resource("reads.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static Set<String> union(Set<String> a, Set<String> b) {
        Set<String> both = new HashSet<>(a);
        both.addAll(b);
        return both;
    }

    static void copy(Path from, Path to) throws IOException {
        try (Stream<Path> all = Files.walk(from)) {
            for (Path p : all.toList()) {
                Path d = to.resolve(from.relativize(p).toString());
                if (Files.isDirectory(p)) {
                    Files.createDirectories(d);
                } else {
                    Files.copy(p, d, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    /** Deletes the folder and what is in it; a file another thread holds open stays. */
    static void empty(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return;
        }
        try (Stream<Path> all = Files.walk(dir)) {
            for (Path p : all.sorted(Comparator.reverseOrder()).toList()) {
                try {
                    Files.delete(p);
                } catch (IOException held) {
                    System.out.println("[release110] left " + p + ": " + held);
                }
            }
        }
    }
}
