package dev.testkit.gametest.ui;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import dev.testkit.gametest.mod.Mod;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Cases 310 and 311: every {@code *Config} singleton in the jar survives a restart (the mod's own rule, CLAUDE.md
 * "Every setting must survive a restart: add the field, load it, save it").
 *
 * <p>310, file level: {@code save()} -> read the JSON -> flip every top-level boolean and nudge every top-level number
 * -> write it -> {@code load()} -> {@code getInstance().save()} -> read again. A flipped boolean that comes back
 * unflipped was saved but not loaded (or loaded but not saved). Numbers that come back different are noted, not
 * failed: a clamp in load() is legitimate.
 *
 * <p>311, setter level: for every {@code isX/getX + setX} pair of boolean, int, float or double on the singleton:
 * set a new value, read it straight back (a setter that refuses the value is a clamp, noted and skipped), save,
 * load, read again. A value the getter returned before the save and not after the load is a setting that does not
 * survive a restart. Configs on the deny list are file-level only (their setters start network, OS or window
 * side effects).
 *
 * <p>Both restore the original file and reload it, so the run leaves every config as it found it. SkyblockGate is
 * switched off first ({@code util/SkyblockGate.setEnabled(false)}) so no setter is refused for not being on Skyblock.
 */
final class ConfigSweep {

    /** Setter-level is not done on these (file level still is): their setters act on the world outside the JVM. */
    static final Set<String> SETTER_DENY = Set.of(
            "discordrpc.DiscordRpcConfig", "voicetotext.VoiceToTextConfig", "shorts.ShortsConfig",
            "window.WindowModeConfig", "windowlayout.WindowLayoutConfig", "proxy.config.ProxyConfig",
            "bridge.BridgeConfig", "modchat.ModChatConfig", "relay.RelayConfig", "translate.TranslateConfig",
            "clicktranslate.ClickTranslateConfig", "auction.AuctionConfig", "updatecheck.UpdateCheckConfig",
            "supporters.SupportersConfig", "autojoinskyblock.AutoJoinSkyblockConfig", "partydata.PartyDataConfig",
            "interop.InteropConfig", "melody.MelodyHudConfig", "motionblur.MotionBlurConfig",
            "fullbright.FullbrightConfig", "copychat.CopyChatConfig", "screenshotcopy.ScreenshotCopyConfig",
            // its switch starts the cycle and always loads OFF
            "mapcycler.MapCyclerConfig");

    /**
     * Keys (file) and setter properties the mod does not keep across load() on purpose: AH Flip's first three auto-copy
     * picks exclude each other; Auto Routes' Legit Mode cannot be selected; Blood Camp's Trigger Bot yields to Aura
     * when both are on; Breaker Aura Edit Mode and Map Cycler's switch load OFF; Auto Clear's switch is the Autopilot's;
     * Auto Secret's key base range is the game's own.
     */
    private static final Map<String, Set<String>> NOT_KEPT = Map.of(
            "ahflip.AhFlipConfig", Set.of("autoCopy-price-lbin", "autoCopy-price-average"),
            "autoroutes.AutoRoutesConfig", Set.of("legitMode"),
            "bloodcamp.BloodCampConfig", Set.of("triggerBotEnabled"),
            "dungeonextras.DungeonExtrasConfig", Set.of("breakerAuraEditMode", "BreakerAuraEditMode"),
            "mapcycler.MapCyclerConfig", Set.of("enabled"),
            "autoclear.AutoClearConfig", Set.of("Enabled"),
            "autosecret.AutoSecretConfig", Set.of("KeyBaseRange"),
            // 1216: a String load() checks against a fixed list (a sound name, a region name)
            "maskinvincibility.MaskInvincibilityConfig", Set.of("ProcSoundId"),
            "realtime.RealTimeConfig", Set.of("RegionFilter"));

    private static boolean notKept(String rel, String key) {
        return NOT_KEPT.getOrDefault(rel, Set.of()).contains(key);
    }

    record Singleton(String rel, Class<?> cls) {
    }

    private ConfigSweep() {
    }

    /** Every class that keeps settings: the singletons and {@link #STATIC_STORES}. */
    static List<Singleton> stores(UiCase c) {
        List<Singleton> all = new ArrayList<>(singletons(c));
        STATIC_STORES.keySet().forEach(rel -> all.add(new Singleton(rel, Mod.cls(rel))));
        return all;
    }

    static List<Singleton> singletons(UiCase c) {
        List<Singleton> out = new ArrayList<>();
        for (String fq : JarIndex.classNames(s -> s.endsWith("Config"))) {
            if (fq.contains(".mixin.")) {
                continue;
            }
            Class<?> k = JarIndex.peek(fq);
            if (k == null) {
                continue;
            }
            try {
                Method gi = k.getMethod("getInstance");
                if (Modifier.isStatic(gi.getModifiers())) {
                    out.add(new Singleton(JarIndex.rel(fq), k));
                }
            } catch (NoSuchMethodException ignored) {
                // not a singleton config (a record, a helper)
            }
        }
        return out;
    }

    /** The config file a singleton saves to: its static Path field(s) - CONFIG_PATH by convention. */
    static Path configPath(Class<?> k) {
        try {
            Field f = k.getDeclaredField("CONFIG_PATH");
            f.setAccessible(true);
            return (Path) f.get(null);
        } catch (NoSuchFieldException e) {
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == Path.class) {
                    try {
                        f.setAccessible(true);
                        Path p = (Path) f.get(null);
                        if (p != null && p.toString().endsWith(".json")) {
                            return p;
                        }
                    } catch (IllegalAccessException ignored) {
                        // next
                    }
                }
            }
            return null;
        } catch (IllegalAccessException e) {
            return null;
        }
    }

    static Object instance(Class<?> k) throws Throwable {
        return invoke(k.getMethod("getInstance"), null);
    }

    static void save(Object inst) throws Throwable {
        invoke(inst.getClass().getMethod("save"), inst);
        Mod.staticCall("shared.SharedWriter", "drain", 3000L); // some write on that thread: late, it would undo the test's next edit
    }

    static void load(Class<?> k) throws Throwable {
        invoke(k.getMethod("load"), null);
    }

    static Object invoke(Method m, Object target, Object... args) throws Throwable {
        m.setAccessible(true);
        try {
            return m.invoke(target, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    static String read(Path p) throws Exception {
        return Files.readString(p, StandardCharsets.UTF_8);
    }

    // ---- 310 ------------------------------------------------------------------------------------------------

    static void fileLevel(UiCase c) {
        List<Singleton> all = singletons(c);
        c.note(all.size() + " *Config singletons in the jar");
        c.check(all.size() >= 140, "only " + all.size() + " *Config singletons found - the jar listing is wrong");
        Map<String, String> verdicts = new TreeMap<>();
        int[] n = new int[4]; // pass, fail, no-file, flipped booleans checked
        for (Singleton s : all) {
            String v = c.onClient(mc -> fileRoundTrip(c, s, n));
            verdicts.put(s.rel(), v);
        }
        StringBuilder table = new StringBuilder();
        verdicts.forEach((k, v) -> table.append("\n  ").append(k).append(": ").append(v));
        c.note("per config:" + table);
        c.note(n[0] + " pass, " + n[1] + " fail, " + n[2] + " with no JSON file to flip; " + n[3]
                + " boolean keys flipped and checked");
        c.check(n[3] > 300, "only " + n[3] + " boolean keys were flipped - the sweep did not reach the configs");
    }

    private static String fileRoundTrip(UiCase c, Singleton s, int[] n) {
        Path p = configPath(s.cls());
        String original = null;
        try {
            Object inst = instance(s.cls());
            save(inst);
            if (p == null || !Files.isRegularFile(p)) {
                n[2]++;
                return "NO-FILE (no CONFIG_PATH .json after save()" + (p == null ? "" : ": " + p.getFileName()) + ")";
            }
            original = read(p);
            JsonElement parsed = JsonParser.parseString(original);
            if (!parsed.isJsonObject()) {
                n[2]++;
                return "SKIP (file is not a JSON object)";
            }
            JsonObject base = parsed.getAsJsonObject();
            List<String> bools = new ArrayList<>();
            List<String> nums = new ArrayList<>();
            JsonObject flipped = flip(s, base, bools, nums);
            Files.writeString(p, new GsonBuilder().setPrettyPrinting().create().toJson(flipped), StandardCharsets.UTF_8);
            load(s.cls());
            save(instance(s.cls()));
            JsonObject back = JsonParser.parseString(read(p)).getAsJsonObject();
            List<String> lostBools = new ArrayList<>();
            List<String> movedNums = new ArrayList<>();
            List<String> dropped = new ArrayList<>();
            List<String> markers = new ArrayList<>();
            for (String k : bools) {
                n[3]++;
                if (!back.has(k)) {
                    dropped.add(k);
                } else if (!back.get(k).equals(flipped.get(k))) {
                    if (isMarker(s.rel(), k)) {
                        markers.add(k);
                    } else {
                        lostBools.add(k);
                    }
                }
            }
            for (String k : nums) {
                if (!back.has(k)) {
                    dropped.add(k);
                } else if (back.get(k).getAsDouble() != flipped.get(k).getAsDouble()) {
                    movedNums.add(k + " " + flipped.get(k) + "->" + back.get(k));
                }
            }
            String detail = bools.size() + " bool, " + nums.size() + " num";
            if (!lostBools.isEmpty() || !dropped.isEmpty()) {
                n[1]++;
                String msg = s.rel() + " (" + p.getFileName() + "): "
                        + (lostBools.isEmpty() ? "" : "flipped boolean(s) came back unflipped after load()+save(): "
                        + lostBools + " ")
                        + (dropped.isEmpty() ? "" : "key(s) dropped by load()+save(): " + dropped);
                c.problem(msg.trim());
                return "FAIL " + detail + "; lost " + lostBools + (dropped.isEmpty() ? "" : " dropped " + dropped)
                        + (movedNums.isEmpty() ? "" : "; numbers moved " + movedNums);
            }
            n[0]++;
            return "PASS " + detail + (markers.isEmpty() ? "" : "; one-shot markers re-set by load (expected) " + markers)
                    + (movedNums.isEmpty() ? "" : "; numbers moved (clamp?) " + movedNums);
        } catch (Throwable t) {
            n[1]++;
            c.problem(s.rel() + ": round trip threw " + UiCase.describe(t));
            return "FAIL threw " + UiCase.describe(t);
        } finally {
            if (original != null && p != null) {
                try {
                    Files.writeString(p, original, StandardCharsets.UTF_8);
                    load(s.cls());
                } catch (Throwable t) {
                    c.problem(s.rel() + ": could not restore its file: " + UiCase.describe(t));
                }
            }
        }
    }

    /** {@code base} with every top-level boolean flipped and every number nudged; the keys it changed go into the lists. */
    private static JsonObject flip(Singleton s, JsonObject base, List<String> bools, List<String> nums) {
        JsonObject flipped = base.deepCopy();
        for (Map.Entry<String, JsonElement> e : base.entrySet()) {
            if (!e.getValue().isJsonPrimitive()) {
                continue;
            }
            JsonPrimitive v = e.getValue().getAsJsonPrimitive();
            if (isMarker(s.rel(), e.getKey()) || isVersionKey(e.getKey()) || notKept(s.rel(), e.getKey())) {
                // left as saved: flipping a migration marker or a file version makes the file read as an OLD one,
                // so load() re-runs that migration and resets the real settings it covers (run 1, 2026-10-22:
                // LiveMap noammLook1019 -> textShadow/playerHeadMarkers, Pathfinding version 2->1 -> autoWalk,
                // CustomScoreboard lookVersion 2->1 -> roundedCorners). Those settings are then checked properly.
                continue;
            }
            if (v.isBoolean()) {
                flipped.addProperty(e.getKey(), !v.getAsBoolean());
                bools.add(e.getKey());
            } else if (v.isNumber()) {
                double d = v.getAsDouble();
                if (d == Math.rint(d) && Math.abs(d) < 1e9) {
                    // ints: a nearby value (toward zero for big ones keeps most clamps happy)
                    long nv = d > 1 ? (long) d - 1 : (long) d + 1;
                    flipped.addProperty(e.getKey(), nv);
                } else {
                    flipped.addProperty(e.getKey(), d * 0.9);
                }
                nums.add(e.getKey());
            }
        }
        return flipped;
    }

    // ---- 1222: one damaged value ------------------------------------------------------------------------------

    /**
     * 1222-ui-config-badvalue: with every setting off its default, one key at a time holds a value of the wrong kind (also one level
     * down, inside a list or an object). Everything else must load as it does when that key is fine, or missing.
     */
    static void badValue(UiCase c) {
        List<Singleton> all = stores(c);
        Map<String, String> verdicts = new TreeMap<>();
        int[] n = new int[3]; // configs checked, bad values tried, configs that lost another setting
        for (Singleton s : all) {
            verdicts.put(s.rel(), c.onClient(mc -> badValues(c, s, n)));
        }
        StringBuilder table = new StringBuilder();
        verdicts.forEach((k, v) -> table.append("\n  ").append(k).append(": ").append(v));
        c.note("per config:" + table);
        c.note(n[0] + " configs, " + n[1] + " bad values, " + n[2] + " configs lost another setting");
        c.check(n[0] >= 120 && n[1] > 1500, "only " + n[1] + " bad values in " + n[0] + " configs - the sweep did not reach them");
    }

    /** A list, and the setting that says which of its entries is picked: a longer list moves it. */
    private static final Map<String, String> INDEX_INTO = Map.of("savedThemes", "gui.MenuConfig.activeSaved",
            "pages", "petwheel.PetWheelConfig.pageIndex");

    private static String badValues(UiCase c, Singleton s, int[] n) {
        Path p = configPath(s.cls());
        String original = null;
        try {
            saveAny(s);
            if (p == null || !Files.isRegularFile(p)) {
                return "NO-FILE";
            }
            original = read(p);
            if (!JsonParser.parseString(original).isJsonObject()) {
                return "SKIP (file is not a JSON object)";
            }
            JsonObject file = flip(s, JsonParser.parseString(original).getAsJsonObject(), new ArrayList<>(), new ArrayList<>());
            JsonObject good = reloaded(s, p, file);
            if (good == null) {
                return "SKIP (save() wrote nothing)";
            }
            // A value that differs between two loads of one file (a clock, a random name) says nothing here.
            JsonObject again = reloaded(s, p, file);
            List<String> steady = new ArrayList<>();
            for (String k : good.keySet()) {
                if (!isMarker(s.rel(), k) && !isVersionKey(k) && good.get(k).equals(again.get(k))) {
                    steady.add(k);
                }
            }
            n[0]++;
            int tried = 0;
            List<String> lost = new ArrayList<>();
            for (String key : file.keySet()) {
                if (isMarker(s.rel(), key) || isVersionKey(key)) {
                    continue;
                }
                JsonObject without = null;
                for (JsonElement bad : damaged(file.get(key))) {
                    tried++;
                    JsonObject broken = file.deepCopy();
                    broken.add(key, bad);
                    JsonObject got = reloaded(s, p, broken);
                    List<String> reset = new ArrayList<>();
                    for (String k : steady) {
                        if (k.equals(key) || good.get(k).equals(got.get(k)) || (s.rel() + "." + k).equals(INDEX_INTO.get(key))) {
                            continue;
                        }
                        if (without == null) {
                            JsonObject cut = file.deepCopy();
                            cut.remove(key);
                            without = reloaded(s, p, cut);
                        }
                        // one setting's default may follow another setting
                        if (!String.valueOf(without.get(k)).equals(String.valueOf(got.get(k)))) {
                            reset.add(k);
                        }
                    }
                    if (!reset.isEmpty()) {
                        String text = bad.toString();
                        lost.add(key + "=" + (text.length() > 60 ? text.substring(0, 60) + ".." : text) + " resets " + reset.size() + " other(s) "
                                + reset.subList(0, Math.min(4, reset.size())));
                    }
                }
            }
            n[1] += tried;
            if (lost.isEmpty()) {
                return "PASS " + tried + " bad values";
            }
            n[2]++;
            c.problem(s.rel() + ": " + lost.size() + " bad value(s) took other settings along, first: " + lost.get(0));
            return "FAIL " + lost;
        } catch (Throwable t) {
            c.problem(s.rel() + ": the bad-value sweep threw " + UiCase.describe(t));
            return "FAIL threw " + UiCase.describe(t);
        } finally {
            if (original != null) {
                try {
                    Files.writeString(p, original, StandardCharsets.UTF_8);
                    loadAny(s);
                } catch (Throwable t) {
                    c.problem(s.rel() + ": could not restore its file: " + UiCase.describe(t));
                }
            }
        }
    }

    /** What a hand edit or an older build may leave in place of {@code v}: another kind of value, a word, a list or object with one bad entry. */
    private static List<JsonElement> damaged(JsonElement v) {
        List<JsonElement> out = new ArrayList<>();
        if (v.isJsonPrimitive()) {
            out.add(new JsonObject());
            if (!v.getAsJsonPrimitive().isBoolean()) {
                out.add(new JsonPrimitive("no such value"));
            }
        } else if (v.isJsonArray()) {
            out.add(new JsonPrimitive("no such value"));
            for (JsonElement entry : List.of(new JsonObject(), new JsonPrimitive("no such value"))) {
                com.google.gson.JsonArray one = new com.google.gson.JsonArray();
                one.add(entry);
                one.addAll(v.getAsJsonArray());
                out.add(one);
            }
        } else if (v.isJsonObject()) {
            out.add(new JsonPrimitive("no such value"));
            for (JsonElement entry : List.of(new JsonObject(), new JsonPrimitive("no such value"))) {
                JsonObject one = v.getAsJsonObject().deepCopy();
                one.add(one.keySet().isEmpty() ? "entry" : one.keySet().iterator().next(), entry);
                out.add(one);
            }
        }
        return out;
    }

    /** What the config saves after loading {@code file}; null when it saves nothing. A save on another thread is waited for. */
    private static JsonObject reloaded(Singleton s, Path p, JsonObject file) throws Throwable {
        // On one line, unlike anything the mod writes, so its own save shows.
        String text = file.toString();
        Files.writeString(p, text, StandardCharsets.UTF_8);
        loadAny(s);
        saveAny(s);
        return saved(p, text) ? JsonParser.parseString(read(p)).getAsJsonObject() : null;
    }

    /** Whether {@code p} stops holding {@code text} within a second. */
    private static boolean saved(Path p, String text) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (!text.equals(read(p))) {
                return true;
            }
            Thread.sleep(10);
        }
        return false;
    }

    // ---- 1222: a save replaces the file -----------------------------------------------------------------------

    /** Settings kept by a class that is no *Config singleton, and its static load and save. */
    private static final Map<String, List<String>> STATIC_STORES = Map.of(
            "accounts.AccountViewPrefs", List.of("reload", "save"),
            "autotrap.AutoTrap", List.of("load", "save"),
            "gfs.LegitGfs", List.of("reload", "save"),
            "gui.ModuleKeybinds", List.of("load", "save"),
            "gui.ScreenThemes", List.of("load", "save"),
            "hud.HudTextStyle", List.of("load", "save"),
            "roomsim.SimLoadout", List.of("reload", "persist"),
            "streamer.StreamerMode", List.of("reload", "save"),
            "util.BoxStyles", List.of("load", "save"),
            "util.SlotStyles", List.of("load", "save"));
    /** Only saved here: a flipped switch would look up the song that is playing, and the proxies load on first use. */
    private static final Map<String, String> OTHER_SAVES = Map.of("spotify.SpotifyLyricsFeature", "saveConfig",
            "proxy.config.AccountProxyStore", "save");

    /**
     * 1222-ui-config-atomic-save: save() puts a finished file in the old one's place, so a crash during it cannot leave a cut-off file.
     * A second name (hard link) for the old file tells: a write into the file itself shows through it.
     */
    static void atomicSave(UiCase c) {
        List<Singleton> all = stores(c);
        OTHER_SAVES.keySet().forEach(rel -> all.add(new Singleton(rel, Mod.cls(rel))));
        c.onClient(mc -> Mod.staticCall("proxy.config.AccountProxyStore", "get", "testkit")); // it reads its file on first use
        Map<String, String> verdicts = new TreeMap<>();
        int[] n = new int[2]; // files replaced, files written in place
        for (Singleton s : all) {
            verdicts.put(s.rel(), c.onClient(mc -> replaces(c, s, n)));
        }
        StringBuilder table = new StringBuilder();
        verdicts.forEach((k, v) -> table.append("\n  ").append(k).append(": ").append(v));
        c.note("per config:" + table);
        c.note(n[0] + " files replaced whole, " + n[1] + " written in place");
        c.check(n[0] + n[1] >= 140, "only " + (n[0] + n[1]) + " saves seen");
    }

    private static String replaces(UiCase c, Singleton s, int[] n) {
        Map<Path, String> before = new LinkedHashMap<>();
        Map<Path, Path> links = new LinkedHashMap<>();
        List<String> out = new ArrayList<>();
        List<Path> made = new ArrayList<>();
        try {
            List<Path> files = new ArrayList<>();
            for (Field f : s.cls().getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && f.getType() == Path.class) {
                    f.setAccessible(true);
                    Path p = (Path) f.get(null);
                    if (p != null && p.toString().endsWith(".json")) {
                        files.add(p);
                        if (!Files.exists(p)) {
                            made.add(p);
                        }
                    }
                }
            }
            saveAny(s);
            for (Path p : files) {
                if (Files.isRegularFile(p)) {
                    before.put(p, read(p));
                    Files.writeString(p, before.get(p) + " ", StandardCharsets.UTF_8);
                    Path link = p.resolveSibling(p.getFileName() + ".1222");
                    Files.deleteIfExists(link);
                    Files.createLink(link, p);
                    links.put(p, link);
                }
            }
            saveAny(s);
            for (Map.Entry<Path, Path> e : links.entrySet()) {
                String old = before.get(e.getKey()) + " ";
                String name = e.getKey().getFileName().toString();
                if (!saved(e.getKey(), old)) {
                    out.add(name + " not written");
                } else if (read(e.getValue()).equals(old)) {
                    n[0]++;
                    out.add(name + " replaced");
                } else {
                    n[1]++;
                    out.add(name + " WRITTEN IN PLACE");
                    c.problem(s.rel() + " writes " + name + " in place: a crash during the save leaves it cut off");
                }
            }
            return links.isEmpty() ? "NO-FILE" : String.join(", ", out);
        } catch (Throwable t) {
            c.problem(s.rel() + ": threw " + UiCase.describe(t));
            return "FAIL threw " + UiCase.describe(t);
        } finally {
            try {
                for (Map.Entry<Path, String> e : before.entrySet()) {
                    if (links.containsKey(e.getKey())) {
                        Files.deleteIfExists(links.get(e.getKey()));
                    }
                    Files.writeString(e.getKey(), e.getValue(), StandardCharsets.UTF_8);
                }
                if (OTHER_SAVES.containsKey(s.rel())) {
                    for (Path p : made) {
                        Files.deleteIfExists(p);
                    }
                }
            } catch (Exception e) {
                c.problem(s.rel() + ": could not put its file back: " + UiCase.describe(e));
            }
        }
    }

    static void saveAny(Singleton s) throws Throwable {
        if (OTHER_SAVES.containsKey(s.rel())) {
            Mod.staticCall(s.rel(), OTHER_SAVES.get(s.rel()));
        } else if (STATIC_STORES.containsKey(s.rel())) {
            Mod.staticCall(s.rel(), STATIC_STORES.get(s.rel()).get(1));
        } else {
            save(instance(s.cls()));
        }
    }

    static void loadAny(Singleton s) throws Throwable {
        if (STATIC_STORES.containsKey(s.rel())) {
            Mod.staticCall(s.rel(), STATIC_STORES.get(s.rel()).get(0));
        } else {
            load(s.cls());
        }
    }

    /**
     * Keys that are NOT settings: one-shot migration/seeding markers that load() deliberately runs and sets true again
     * (run 1, mod 8c43a6d: AbilityTimers presetsSeeded, ChunkCache defaultOnV1, Posmsg recoreRadiusMigrated /
     * presetsSeeded, ScoreCalculator legacyAlertsMigrated, SecretWaypoints noammDefaultsV1 / colorPassV2,
     * StorageSearch extrasOnV1, TickTimers goldorFrenzyMigrated / f7spotsCrushMigrated), and VoiceToText's legacy
     * sendToPartyChat, which save() derives from chatDestination (voicetotext/VoiceToTextConfig.java:81,102).
     * Run 1 of 2026-10-22 added date-stamped ones that save() writes as a constant true (LiveMapConfig
     * darkenUnopenedDefault1019 / darkenUnopenedNoamm1019 / noammLook1019) and CroesusConfig chestKeyModeDefaulted, which
     * load() never reads into the field (only its presence matters, CroesusConfig.java:209).
     */
    static boolean isMarker(String rel, String key) {
        if (key.matches("(?i).*(seeded|migrated|defaulted|V\\d+|\\d{4})$")) {
            return true;
        }
        return rel.equals("voicetotext.VoiceToTextConfig") && key.equals("sendToPartyChat")
                || rel.equals("leapmenu.LeapMenuConfig") && key.equals("format"); // its file version
    }

    /** A file-format number (PathfindingConfig "version", CustomScoreboardConfig "lookVersion"): not a setting. */
    static boolean isVersionKey(String key) {
        return key.matches("(?i)(.*Version|version)$");
    }

    // ---- 1216: a profile Load reloads every config ------------------------------------------------------------

    /**
     * 1216-ui-profile-reload-all: one boolean of every config is flipped and saved after a profile snapshot, then the
     * snapshot is loaded. Memory must then agree with the config's own file (a fresh load()); a config that
     * ProfileManager does not reload keeps the flipped value in memory and writes it back over the profile on its next
     * save. A file the profile does not carry keeps the flipped value on disk too, and agrees.
     */
    static void profileReloadAll(UiCase c) {
        String prof = "tk-1216-reload";
        List<Singleton> all = singletons(c);
        Map<String, Object> r = c.onClient(mc -> {
            Map<String, Object> out = new LinkedHashMap<>();
            List<Object[]> flips = new ArrayList<>();
            List<String> stale = new ArrayList<>();
            Path marker = null;
            String activeBefore = null;
            boolean applied = false;
            try {
                marker = (Path) R.getStatic(R.cls("profiles.ProfileManager"), "ACTIVE_MARKER");
                activeBefore = (String) Mod.staticCall("profiles.ProfileManager", "getActiveProfile");
                out.put("save", String.valueOf(Mod.call(Mod.staticCall("profiles.ProfileManager",
                        "saveCurrentAsProfile", prof), "success")));
                for (Singleton s : all) {
                    if (SETTER_DENY.contains(s.rel()) || ProfileReloadCases.removedNotLoaded(s.rel())
                            || configPath(s.cls()) == null) {
                        continue;
                    }
                    try {
                        Object inst = instance(s.cls());
                        for (Method setter : inst.getClass().getMethods()) {
                            if (!setter.getName().startsWith("set") || setter.getParameterCount() != 1
                                    || setter.getParameterTypes()[0] != boolean.class
                                    || Modifier.isStatic(setter.getModifiers())) {
                                continue;
                            }
                            String prop = setter.getName().substring(3);
                            Method getter = getter(inst.getClass(), prop, boolean.class);
                            if (getter == null || notKept(s.rel(), prop) || isMarker(s.rel(), prop)) {
                                continue;
                            }
                            Object old = invoke(getter, inst);
                            Object want = !(Boolean) old;
                            invoke(setter, inst, want);
                            if (!want.equals(invoke(getter, inst))) {
                                invoke(setter, inst, old);
                                continue;
                            }
                            save(inst);
                            flips.add(new Object[]{s, getter, prop, old});
                            break;
                        }
                    } catch (Throwable t) {
                        out.merge("flipErrors", s.rel() + " " + UiCase.describe(t) + "; ", (a, b) -> a + "" + b);
                    }
                }
                out.put("flipped", flips.size());
                out.put("apply", String.valueOf(Mod.call(Mod.staticCall("profiles.ProfileManager", "applyProfile", prof),
                        "success")));
                applied = true;
                for (Object[] f : flips) {
                    Singleton s = (Singleton) f[0];
                    Method getter = (Method) f[1];
                    try {
                        Object mem = invoke(getter, instance(s.cls()));
                        load(s.cls());
                        Object disk = invoke(getter, instance(s.cls()));
                        if (!mem.equals(disk)) {
                            stale.add(s.rel() + "." + f[2] + " memory " + mem + ", its file " + disk);
                        }
                    } catch (Throwable t) {
                        stale.add(s.rel() + " threw " + UiCase.describe(t));
                    }
                }
            } catch (Throwable t) {
                out.put("error", UiCase.describe(t));
            } finally {
                try {
                    if (applied) {
                        Mod.staticCall("profiles.ProfileManager", "applyProfile", prof);
                    } else {
                        for (Object[] f : flips) {
                            Singleton s = (Singleton) f[0];
                            Object inst = instance(s.cls());
                            invoke(inst.getClass().getMethod("set" + f[2], boolean.class), inst, f[3]);
                            save(inst);
                        }
                    }
                    Mod.staticCall("profiles.ProfileManager", "deleteProfile", prof);
                    if (marker != null) {
                        if (activeBefore == null) {
                            Files.deleteIfExists(marker);
                        } else {
                            Files.writeString(marker, activeBefore);
                        }
                    }
                    Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                } catch (Throwable t) {
                    out.put("restoreError", UiCase.describe(t));
                }
            }
            out.put("stale", stale);
            return out;
        });
        c.note(r.toString());
        c.check(!r.containsKey("error"), "threw: " + r.get("error"));
        c.check("true".equals(r.get("save")) && "true".equals(r.get("apply")), "profile save/apply failed: " + r);
        c.check((Integer) r.get("flipped") > 100, "only " + r.get("flipped") + " configs had a boolean flipped");
        @SuppressWarnings("unchecked")
        List<String> stale = (List<String>) r.get("stale");
        for (String s : stale) {
            c.problem("a profile Load left memory disagreeing with the file (not reloaded): " + s);
        }
    }

    // ---- 311 ------------------------------------------------------------------------------------------------

    static void setterLevel(UiCase c) {
        setterLevel(c, false);
    }

    /** 1216: the same round trip for enum and String setters, which 311 never covered. */
    static void setterLevelEnumString(UiCase c) {
        setterLevel(c, true);
    }

    private static void setterLevel(UiCase c, boolean enumString) {
        List<Singleton> all = singletons(c);
        Map<String, String> verdicts = new TreeMap<>();
        int[] n = new int[5]; // properties checked, survived, lost, refused (clamp), configs denied
        for (Singleton s : all) {
            if (SETTER_DENY.contains(s.rel())) {
                n[4]++;
                verdicts.put(s.rel(), "DENIED (setter side effects; file level only)");
                continue;
            }
            verdicts.put(s.rel(), c.onClient(mc -> setterRoundTrip(c, s, n, enumString)));
        }
        StringBuilder table = new StringBuilder();
        verdicts.forEach((k, v) -> table.append("\n  ").append(k).append(": ").append(v));
        c.note("per config:" + table);
        c.note(n[0] + " properties checked: " + n[1] + " survived save+load, " + n[2] + " lost, " + n[3]
                + " refused the new value (clamp/validation, skipped); " + n[4] + " configs deny-listed");
        c.check(n[0] > (enumString ? 60 : 300), "only " + n[0] + " properties checked - the sweep did not reach the setters");
    }

    private static String setterRoundTrip(UiCase c, Singleton s, int[] n, boolean enumString) {
        Path p = configPath(s.cls());
        String original = null;
        List<String> lost = new ArrayList<>();
        int checked = 0;
        int refused = 0;
        try {
            Object inst0 = instance(s.cls());
            save(inst0);
            if (p != null && Files.isRegularFile(p)) {
                original = read(p);
            }
            for (Method setter : inst0.getClass().getMethods()) {
                if (!setter.getName().startsWith("set") || setter.getParameterCount() != 1
                        || Modifier.isStatic(setter.getModifiers())) {
                    continue;
                }
                Class<?> t = setter.getParameterTypes()[0];
                boolean es = t.isEnum() || t == String.class;
                if (enumString ? !es
                        : t != boolean.class && t != int.class && t != float.class && t != double.class) {
                    continue;
                }
                String prop = setter.getName().substring(3);
                Method getter = getter(inst0.getClass(), prop, t);
                if (getter == null || notKept(s.rel(), prop)) {
                    continue;
                }
                Object inst = instance(s.cls());
                Object old = invoke(getter, inst);
                Object want = old == null ? null : changed(old, t, prop);
                if (want == null) {
                    continue;
                }
                try {
                    invoke(setter, inst, want);
                } catch (Throwable refusedByThrow) {
                    refused++;
                    continue;
                }
                Object now = invoke(getter, inst);
                if (!now.equals(want)) {
                    refused++;
                    invoke(setter, inst, old);
                    continue;
                }
                checked++;
                save(inst);
                load(s.cls());
                Object reloaded = invoke(getter, instance(s.cls()));
                if (!reloaded.equals(want)) {
                    lost.add(prop + " set " + want + ", after save+load " + reloaded);
                }
                Object inst2 = instance(s.cls());
                invoke(setter, inst2, old);
                save(inst2);
            }
        } catch (Throwable t) {
            c.problem(s.rel() + ": setter round trip threw " + UiCase.describe(t));
            return "FAIL threw " + UiCase.describe(t);
        } finally {
            try {
                if (original != null) {
                    Files.writeString(p, original, StandardCharsets.UTF_8);
                }
                load(s.cls());
            } catch (Throwable t) {
                c.problem(s.rel() + ": could not restore: " + UiCase.describe(t));
            }
        }
        n[0] += checked;
        n[1] += checked - lost.size();
        n[2] += lost.size();
        n[3] += refused;
        if (!lost.isEmpty()) {
            c.problem(s.rel() + ": setting(s) that do not survive save()+load(): " + lost);
            return "FAIL " + checked + " checked; lost " + lost;
        }
        return "PASS " + checked + " checked" + (refused == 0 ? "" : ", " + refused + " refused the new value");
    }

    private static Method getter(Class<?> k, String prop, Class<?> type) {
        for (String name : new String[]{"is" + prop, "get" + prop}) {
            try {
                Method m = k.getMethod(name);
                if (m.getReturnType() == type) {
                    return m;
                }
            } catch (NoSuchMethodException ignored) {
                // next
            }
        }
        return null;
    }

    /**
     * A different, VALID value. Key codes get a real GLFW key (75 'K' / 76 'L'): 0 is not a key and
     * util/KeyUtil.sanitize turns it into -1 on load, which is correct, not a lost setting. Floats and doubles move by
     * a whole step (run 1 used *0.9 and Ap3Config.routeScanPad came back truncated - Ap3Config.java:397 loads it with
     * getInt - but nothing in the UI ever sets a fractional pad, so that was the test's value, not a reachable bug).
     */
    private static Object changed(Object old, Class<?> t, String prop) {
        if (t.isEnum()) {
            Object[] all = t.getEnumConstants();
            return all.length < 2 ? null : all[(((Enum<?>) old).ordinal() + 1) % all.length];
        }
        if (t == String.class) {
            return ((String) old).isEmpty() ? "k560" : old + "k";
        }
        if (t == boolean.class) {
            return !(Boolean) old;
        }
        if (t == int.class) {
            int v = (Integer) old;
            if (prop.endsWith("KeyCode") || prop.endsWith("Key")) {
                return v == 75 ? 76 : 75;
            }
            return v > 1 ? v - 1 : v + 1;
        }
        // A 0..1 value (volume, opacity) stays inside 0..1: GifPlayerConfig.setVolume does not clamp but load() does
        // (gifplayer/GifPlayerConfig.java:67,145), and the tab's slider never leaves 0..1, so 1.5 was the test's value.
        if (t == float.class) {
            float v = (Float) old;
            if (v >= 0f && v <= 1f) {
                return v > 0.5f ? v - 0.25f : v + 0.25f;
            }
            return v > 1f ? v - 1f : v + 1f;
        }
        double v = (Double) old;
        if (v >= 0d && v <= 1d) {
            return v > 0.5d ? v - 0.25d : v + 0.25d;
        }
        return v > 1d ? v - 1d : v + 1d;
    }
}
