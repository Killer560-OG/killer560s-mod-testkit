package dev.testkit.gametest.ui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipOutputStream;

/**
 * 1223-ui-profile-import-shorts: an imported profile brings the Video Browser's look, never its page or its key.
 *
 * <p>1223-ui-profile-on-disk: a profile folder already on disk (another build may have written it) loads its settings,
 * opens YouTube Shorts when its address is no web address, and leaves the update folder as it was.
 */
final class ProfileFiles1223Cases {

    private ProfileFiles1223Cases() {
    }

    static final String IMPORT = "1223-ui-profile-import-shorts";
    static final String ON_DISK = "1223-ui-profile-on-disk";

    private static final String PM = "profiles.ProfileManager";
    private static final String CFG = "shorts.ShortsConfig";
    private static final String FILE = "killer560smod-shorts.json";
    private static final String SHORTS_URL = "https://www.youtube.com/shorts";
    private static final String NOTE = "tk-1223.txt";

    static void importShorts(UiCase c) throws Exception {
        String name = "tk-1223-import";
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1223-import-orig");
        Path tmp = Files.createTempDirectory("tk-1223");
        try {
            c.onClient(mc -> {
                Object cfg = Mod.cfg(CFG);
                Mod.call(cfg, "setSite", Mod.enumValue("shorts.ShortsConfig$Site", "TWITCH"));
                Mod.call(cfg, "setCustomUrl", "https://example.com/mine");
                Mod.call(cfg, "setToggleKey", 75);
                Mod.call(cfg, "setZoomPercent", 100);
                Mod.call(cfg, "save");
                return null;
            });
            JsonObject mine = json(ProfileDataCases.modPath(c, FILE));
            Path zip = tmp.resolve("shorts.zip");
            try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
                ProfileDataCases.put(z, "profile.json", "{\"format\": 2, \"modVersion\": \"1.1.0\"}");
                ProfileDataCases.put(z, FILE, "{\"site\": \"CUSTOM\", \"customUrl\": \"https://example.com/theirs\", "
                        + "\"toggleKey\": 74, \"zoomPercent\": 150}");
            }
            String imported = c.onClient(mc -> HudMenuProfilesCases.resultText(
                    Mod.staticCall(PM, "importProfile", zip.toString(), name)));
            c.note("import: " + imported);
            c.check(imported.startsWith("true"), "the zip did not import: " + imported);
            JsonObject got = json(ProfileDataCases.profilesDir().resolve(name).resolve(FILE));
            List<String> wrong = new ArrayList<>();
            for (String k : List.of("site", "customUrl", "toggleKey")) {
                if (mine.get(k) == null || !mine.get(k).equals(got.get(k))) {
                    wrong.add("the imported " + k + " is " + got.get(k) + ", live " + mine.get(k));
                }
            }
            String applied = ProfileDataCases.apply(c, name);
            c.check(applied.startsWith("true"), "loading the imported profile failed: " + applied);
            c.check(live(c, "getZoomPercent").equals(150), "the zip's zoom did not load: " + live(c, "getZoomPercent"));
            String page = page(c);
            c.note("after loading it: site " + live(c, "getSite") + ", address " + live(c, "getCustomUrl") + ", key "
                    + live(c, "getToggleKey") + ", opens " + page);
            if (!"https://www.twitch.tv/".equals(page)) {
                wrong.add("it opens " + page);
            }
            if (!live(c, "getToggleKey").equals(75)) {
                wrong.add("the key is " + live(c, "getToggleKey"));
            }
            c.check(wrong.isEmpty(), "an imported profile chose the page or the key: " + wrong);
        } finally {
            ProfileDataCases.deleteTree(tmp);
            restore.end(c, name);
        }
    }

    static void onDisk(UiCase c) throws Exception {
        String orig = "tk-1223-disk-orig";
        String name = "tk-1223-disk";
        String text = "example.com/a b";
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, orig);
        Path staging = c.onClient(mc -> (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir"));
        try {
            Path dir = ProfileDataCases.profilesDir().resolve(name);
            ProfileDataCases.copyTree(ProfileDataCases.profilesDir().resolve(orig), dir);
            Files.writeString(dir.resolve(FILE), "{\"site\": \"CUSTOM\", \"customUrl\": \"" + text + "\", \"zoomPercent\": 150}");
            ProfileDataCases.plant(dir.resolve("data/killer560smod-autoupdate-STAGING").resolve(NOTE), "a note");
            Map<String, String> before = ProfileDataCases.tree(staging);
            c.check(!before.containsKey(NOTE), "the update folder already holds the note: " + before.keySet());

            String applied = ProfileDataCases.apply(c, name);
            c.note("load: " + applied);
            c.check(applied.startsWith("true"), "the profile did not load: " + applied);
            c.check(live(c, "getZoomPercent").equals(150) && live(c, "getCustomUrl").equals(text),
                    "its Video Browser settings did not load: zoom " + live(c, "getZoomPercent") + ", address "
                            + live(c, "getCustomUrl"));
            List<String> wrong = new ArrayList<>();
            String page = page(c);
            if (!SHORTS_URL.equals(page)) {
                wrong.add("it opens " + page);
            }
            Map<String, String> after = ProfileDataCases.tree(staging);
            if (!after.equals(before)) {
                wrong.add("the update folder holds " + after.keySet() + ", before " + before.keySet());
            }
            c.note("opens " + page + ", update folder " + after.keySet());
            c.check(wrong.isEmpty(), "a profile already on disk changed what it may not: " + wrong);
        } finally {
            Files.deleteIfExists(staging.resolve(NOTE));
            restore.end(c, name);
        }
    }

    /** The address the Video Browser would open now. */
    private static String page(UiCase c) {
        return c.onClient(mc -> (String) Mod.staticCall("shorts.ShortsFeature", "resolveUrl", Mod.cfg(CFG)));
    }

    private static Object live(UiCase c, String getter) {
        return c.onClient(mc -> Mod.get(CFG, getter));
    }

    private static JsonObject json(Path file) throws Exception {
        return JsonParser.parseString(Files.readString(file)).getAsJsonObject();
    }
}
