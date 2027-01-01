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
 *
 * <p>1223-ui-profile-import-sizes: a zip with a far too large preset, or with thousands of them, does not import.
 *
 * <p>1223-ui-scoreboard-large-picture: a background picture of 64 million pixels is not loaded, a small one is.
 */
final class ProfileFiles1223Cases {

    private ProfileFiles1223Cases() {
    }

    static final String IMPORT = "1223-ui-profile-import-shorts";
    static final String ON_DISK = "1223-ui-profile-on-disk";
    static final String SIZES = "1223-ui-profile-import-sizes";
    static final String PICTURE = "1223-ui-scoreboard-large-picture";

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

    static void sizes(UiCase c) throws Exception {
        String presets = "data/killer560smod-crosshair-presets/";
        ProfileDataCases.Restore restore = ProfileDataCases.Restore.begin(c, "tk-1223-sizes-orig");
        Path tmp = Files.createTempDirectory("tk-1223");
        List<String> wrong = new ArrayList<>();
        try {
            String good = importZip(c, tmp, "tk-1223-good", 3, 200);
            c.check(good.startsWith("true"), "a normal zip did not import: " + good);
            Path kept = ProfileDataCases.profilesDir().resolve("tk-1223-good").resolve(presets + "tk0.json");
            c.check(Files.isRegularFile(kept) && Files.size(kept) == 200, "its presets did not come with it");
            String large = importZip(c, tmp, "tk-1223-large", 1, 2 * 1024 * 1024);
            String many = importZip(c, tmp, "tk-1223-many", 1001, 2);
            c.note("one preset of 2 MB: " + large + "; 1001 presets: " + many);
            if (large.startsWith("true")) {
                wrong.add("a preset of 2 MB imported");
            }
            if (many.startsWith("true")) {
                wrong.add("1001 presets imported");
            }
            c.check(wrong.isEmpty(), "too much came in: " + wrong);
        } finally {
            ProfileDataCases.deleteTree(tmp);
            restore.end(c, "tk-1223-good", "tk-1223-large", "tk-1223-many");
        }
    }

    /** Imports a zip of {@code count} crosshair presets of {@code size} letters each as profile {@code name}. */
    private static String importZip(UiCase c, Path tmp, String name, int count, int size) throws Exception {
        Path zip = tmp.resolve(name + ".zip");
        try (OutputStream out = Files.newOutputStream(zip); ZipOutputStream z = new ZipOutputStream(out)) {
            ProfileDataCases.put(z, "profile.json", "{\"format\": 2, \"modVersion\": \"1.1.0\"}");
            ProfileDataCases.put(z, FILE, "{\"zoomPercent\": 150}");
            for (int i = 0; i < count; i++) {
                ProfileDataCases.put(z, "data/killer560smod-crosshair-presets/tk" + i + ".json",
                        "{" + " ".repeat(size - 2) + "}");
            }
        }
        return c.onClient(mc -> HudMenuProfilesCases.resultText(Mod.staticCall(PM, "importProfile", zip.toString(), name)));
    }

    static void picture(UiCase c) throws Exception {
        String image = "scoreboard.ScoreboardBackgroundImage";
        Path file = c.onClient(mc -> (Path) Mod.staticField(image, "FILE"));
        byte[] before = Files.isRegularFile(file) ? Files.readAllBytes(file) : null;
        try {
            Files.createDirectories(file.getParent());
            draw(file, 64, 64);
            c.check(shown(c, image), "a picture of 64 x 64 does not load");
            draw(file, 8000, 8000);
            c.check(!shown(c, image), "a picture of 8000 x 8000 is decoded and shown");
        } finally {
            if (before == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, before);
            }
            shown(c, image);
        }
    }

    private static void draw(Path file, int w, int h) throws Exception {
        javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_BYTE_BINARY),
                "png", file.toFile());
    }

    /** Whether the board has a background after reading the file again (the read is on another thread). */
    private static boolean shown(UiCase c, String image) {
        c.onClient(mc -> {
            Mod.staticCall(image, "reload");
            return Mod.staticCall(image, "texture");
        });
        for (int i = 0; i < 600 && c.onClient(mc -> (Boolean) Mod.field(Mod.staticField(image, "FILE_POLL"), "reading")); i++) {
            c.ticks(1);
        }
        return c.onClient(mc -> Mod.staticCall(image, "texture") != null);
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
