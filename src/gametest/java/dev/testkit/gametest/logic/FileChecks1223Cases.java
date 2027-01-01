package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * 1223-logic-profile-file-checks: which names a profile carries, as data and as setting files.
 *
 * <p>1223-logic-updater-file-checks: the updater keeps, cuts and installs only a jar this session checked against the
 * release's signed checksums. A real stage in one folder gives the expected jar; a second folder starts with another jar
 * whose staged.json agrees with that release, and a third with another kept release jar. The first parts use only what
 * older builds have too, so there they fail on the result, not on a missing method.
 *
 * <p>1223-logic-picks-file: what the next picked jar holds is the player's own waiting change or this jar's pick, never a
 * file lying in the staging folder.
 *
 * <p>1223-logic-web-address: the Video Browser's custom address is a plain http or https address, or none.
 *
 * <p>1223-logic-updater-folder: a folder lying where the download, the picked jar or the installer's own jar goes does
 * not stop an update.
 */
final class FileChecks1223Cases {

    private FileChecks1223Cases() {
    }

    private static final String PD = "profiles.ProfileData";
    private static final String PM = "profiles.ProfileManager";
    private static final String UPD = "autoupdate.AutoUpdater";
    private static final String FP = "autoupdate.FeaturePicks";

    static void webAddress(LogicCase c) {
        String[][] kept = {{"https://www.youtube.com/shorts", "https://www.youtube.com/shorts"},
                {"youtube.com/shorts", "https://youtube.com/shorts"}, {"  example.com  ", "https://example.com"},
                {"http://example.com/a?b=c&d=e#f", "http://example.com/a?b=c&d=e#f"},
                {"HTTPS://Example.com", "HTTPS://Example.com"}, {"example.com:8443/x", "https://example.com:8443/x"},
                {"https://example.com/%22x%22", "https://example.com/%22x%22"},
                {"https://example.com/caf\u00e9", "https://example.com/caf%C3%A9"},
                {"example.com/\ud83d\ude00", "https://example.com/%F0%9F%98%80"}};
        for (String[] k : kept) {
            c.eq("address kept: " + shown(k[0]), k[1], address(k[0]));
        }
        for (String s : new String[]{"", "   ", "example.com/a b", "https://example.com/\"x\"", "https://example.com/a\\b",
                "https://example.com/\nx", "https://", "https:///x", "--x", "https://name:word@example.com/",
                "file:///C:/x.html", "javascript://x/%0ay", "other-program://x", "x".repeat(2049),
                "https://example.com/\ud83d", "example.com/?q=\ude00x", "example.com/\ude00\ud83d"}) {
            c.eq("no web address: " + shown(s), null, address(s));
        }
    }

    /** What the address becomes, or the error it ends in. */
    private static Object address(String text) {
        try {
            return Mod.staticCall("shorts.BrowserLauncher", "normalizeUrl", text);
        } catch (RuntimeException | Error e) {
            return "an error: " + e;
        }
    }

    /** The text in plain letters: a report file cannot hold half of a letter pair. */
    private static String shown(String s) {
        if (s.length() > 60) {
            return s.length() + " letters";
        }
        StringBuilder out = new StringBuilder();
        for (char ch : s.toCharArray()) {
            out.append(ch >= ' ' && ch < 0x7f ? String.valueOf(ch) : String.format("\\u%04x", (int) ch));
        }
        return out.toString();
    }

    static void picks(LogicCase c) throws Exception {
        Path staging = (Path) Mod.staticCall("autoupdate.AutoUpdateConfig", "stagingDir");
        Path lying = staging.resolve("picks.json");
        Path own = (Path) Mod.staticCall(FP, "file");
        byte[] lyingBefore = bytes(lying);
        byte[] ownBefore = bytes(own);
        String variant = PickedJarCases.variant();
        String other = variant.equals("cheat") ? "legit" : "cheat";
        try {
            Files.createDirectories(staging);
            Files.deleteIfExists(own);
            Files.writeString(lying, "{\"pending\": [\"zoom\", \"dvd\"], \"variant\": \"" + other + "\"}");
            c.eq("the next jar's variant is this jar's own", variant, Mod.staticCall(FP, "variant"));
            c.eq("and so are its features", Mod.staticCall("modules.Modules", "picked"), Mod.staticCall(FP, "wanted"));
            Mod.staticCall(FP, "setPending", List.of("zoom"), other);
            c.eq("the player's own change waits: variant", other, Mod.staticCall(FP, "variant"));
            c.eq("the player's own change waits: features", List.of("zoom"), Mod.staticCall(FP, "wanted"));
            c.eq("outside the staging folder", false, own.startsWith(staging));
        } finally {
            putBack(lying, lyingBefore);
            putBack(own, ownBefore);
        }
    }

    private static byte[] bytes(Path p) throws Exception {
        return Files.isRegularFile(p) ? Files.readAllBytes(p) : null;
    }

    private static void putBack(Path p, byte[] before) throws Exception {
        if (before == null) {
            Files.deleteIfExists(p);
        } else {
            Files.write(p, before);
        }
    }

    static void profiles(LogicCase c) throws Exception {
        for (String n : new String[]{"killer560smod-crosshair-presets", "killer560smod-customscoreboard"}) {
            c.eq("carried data folder: " + n, true, Mod.staticCall(PD, "isDataName", n, true));
            c.eq("but not as a flat file: " + n, false, Mod.staticCall(PD, "isDataName", n, false));
        }
        for (String n : new String[]{"killer560smod-autoupdate-staging", "killer560smod-autoupdate-STAGING",
                "killer560smod-Autoupdate-Staging", "killer560smod-autoupdate-staging.",
                "killer560smod-autoupdate-staging ", "killer560smod-voice-model", "killer560smod-VOICE-MODEL",
                "killer560smod-shorts-profile", "killer560smod-Shorts-Profile", "killer560smod-reboot",
                "killer560smod-REBOOT", "killer560smod-rooms", "killer560smod-roomdata", "killer560smod-Cringe", "killer560smod-cringe",
                "killer560smod-crosshair-presets.", "killer560smod-unknown-future-feature",
                "killer560smod-carry-records"}) {
            c.eq("not carried as data: " + n, false, Mod.staticCall(PD, "isDataName", n, true));
        }
        for (String rel : new String[]{"killer560smod-crosshair-presets/My Preset.json",
                "killer560smod-customscoreboard/background.png"}) {
            c.eq("carried file: " + rel, true, Mod.staticCall(PD, "isCarriedRelative", rel));
        }
        for (String rel : new String[]{"killer560smod-customscoreboard/data.json",
                "killer560smod-crosshair-presets/../../x/y.json", "killer560smod-crosshair-presets/sub/a.json",
                "killer560smod-crosshair-presets/tk.txt", "killer560smod-cringe/cringe-lines.txt",
                "killer560smod-customscoreboard/background.png:extra", "killer560smod-crosshair-presets/a\\b.json",
                "killer560smod-customscoreboard/background.PNG"}) {
            c.eq("not a carried file: " + rel, false, Mod.staticCall(PD, "isCarriedRelative", rel));
        }
        for (String n : new String[]{"killer560smod-hud.json", "killer560smod-blink.json", "killer560smod-gifplayer.json",
                "killer560smod-autoupdate.json"}) {
            c.eq("setting file: " + n, true, Mod.staticCall(PM, "isSettingFileName", n));
        }
        for (String n : new String[]{"killer560smod-Autoupdate.json", "killer560smod-SESSION-LOGIN.json",
                "killer560smod-session-login.json", "killer560smod-account-proxies.json", "killer560smod-hud.json.",
                "killer560smod-hud.json ", "killer560smod-..json", "killer560smod-a/b.json", "KILLER560SMOD-hud.json",
                "killer560smod-profileviewer-token.txt"}) {
            c.eq("not a setting file: " + n, false, Mod.staticCall(PM, "isSettingFileName", n));
        }
    }

    static void updaterFolder(LogicCase c) throws Exception {
        String mc = PickedJarCases.mc();
        String variant = PickedJarCases.variant();
        Path dir = AutoUpdateCases.tempDir("filechecks-folder");
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            String name = AutoUpdateCases.jarName(mc, variant);
            AutoUpdateCases.Release rel = new AutoUpdateCases.Release("dev-latest", true, 13);
            byte[] jar = Files.readAllBytes(PickedJarCases.ownJar());
            rel.jars.put(name, jar);
            rel.publish(f);
            for (String folder : List.of(name, "old.jar", "old.jar.part")) {
                Files.createDirectories(dir.resolve(folder).resolve("sub"));
                Files.writeString(dir.resolve(folder).resolve("sub/tk.txt"), "a note");
            }
            Files.createDirectories(dir.resolve("helper"));
            f.reset();
            String out = AutoUpdateCases.check("BETA", false, null, mc, variant, AutoUpdateCases.CUR, dir);
            c.check("an update stages with folders in the way", out.startsWith("STAGED"), out);
            c.eq("the staged jar is the release's", AutoUpdateCases.sha(jar),
                    Files.isRegularFile(dir.resolve(name)) ? AutoUpdateCases.sha(Files.readAllBytes(dir.resolve(name))) : null);
            c.eq("no folder of a jar's name is left", false, Files.exists(dir.resolve("old.jar"))
                    || Files.exists(dir.resolve("old.jar.part")));
            c.eq("other folders stay", true, Files.isDirectory(dir.resolve("helper")));

            // The installer, with a folder where its own jar goes.
            Path mods = Files.createDirectories(dir.resolve("tk-mods"));
            Path old = Files.write(mods.resolve("killer560smod-tk-old.jar"), new byte[]{1});
            Files.createDirectories(dir.resolve("helper/SwapHelper.jar/sub"));
            String log;
            try {
                log = AutoUpdateCases.waitHelper(AutoUpdateCases.spawn(999_999_999L, old, dir.resolve(name), dir,
                        AutoUpdateCases.sha(jar)), dir);
            } catch (Throwable t) {
                log = t.toString();
            }
            c.eq("the installer runs and swaps the jar in (" + log.lines().reduce((a, b) -> b).orElse("") + ")", List.of(name),
                    AutoUpdateCases.modJars(mods));

            // A picked jar, with a folder of such a name in its way.
            Files.createDirectories(dir.resolve("tk-picked-1/sub"));
            f.reset();
            out = PickedJarCases.picks(mc, variant, dir, "zoom", false, null);
            c.check("a picked update stages with a folder in the way", out.startsWith("STAGED"), out);
        } finally {
            AutoUpdateCases.deleteTree(dir);
        }
    }

    static void updater(LogicCase c) throws Exception {
        String mc = PickedJarCases.mc();
        String variant = PickedJarCases.variant();
        Object channel = Mod.enumValue("autoupdate.AutoUpdateConfig$Channel", "BETA");
        Path real = AutoUpdateCases.tempDir("filechecks");
        Path other = AutoUpdateCases.tempDir("filechecks-other");
        Path kept = AutoUpdateCases.tempDir("filechecks-kept");
        Path full = AutoUpdateCases.tempDir("filechecks-full");
        try (AutoUpdateCases.Fake f = new AutoUpdateCases.Fake()) {
            AutoUpdateCases.Release rel = new AutoUpdateCases.Release("dev-latest", true, 12);
            rel.jars.put(AutoUpdateCases.jarName(mc, variant), Files.readAllBytes(PickedJarCases.ownJar()));
            rel.publish(f);
            f.reset();

            String out = PickedJarCases.picks(mc, variant, real, "zoom", false, null);
            c.check("a picked update stages", out.startsWith("STAGED"), out);
            Path good = PickedJarCases.stagedJar(real);
            c.check("its jar is there", good != null, String.valueOf(AutoUpdateCases.list(real)));
            if (good == null) {
                return;
            }
            String goodSha = AutoUpdateCases.sha(Files.readAllBytes(good));

            // Another jar under the same name, with a staged.json that names the release, its source and its own hash.
            byte[] otherJar = "not the release's jar".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            Path planted = other.resolve(good.getFileName());
            Files.write(planted, otherJar);
            JsonObject info = JsonParser.parseString(Files.readString(real.resolve("staged.json"))).getAsJsonObject();
            info.addProperty("sha256", AutoUpdateCases.sha(otherJar));
            Files.writeString(other.resolve("staged.json"), info.toString());
            out = PickedJarCases.picks(mc, variant, other, "zoom", false, null);
            boolean same = c.eq("the check leaves the jar cut from the release, whatever staged.json said (" + out + ")",
                    goodSha, AutoUpdateCases.sha(Files.readAllBytes(planted)));

            // A kept release jar that is not the one this session checked is never cut.
            Files.copy(good, kept.resolve("source-full.jar"));
            Object cut = Mod.staticCall(UPD, "stageLocalPick", kept.resolve("source-full.jar"), mc, variant, channel,
                    List.of("zoom"), kept);
            same &= c.eq("an unchecked kept release jar is not cut", null, cut);
            same &= c.eq("and nothing is staged from it", null, PickedJarCases.stagedJar(kept));
            if (!same) {
                return; // a build that fails here has no installable() to ask
            }

            // What an exit may install.
            f.reset();
            out = AutoUpdateCases.check("BETA", false, null, mc, variant, AutoUpdateCases.CUR, full);
            c.check("a full update stages", out.startsWith("STAGED"), out);
            Path jar = full.resolve(AutoUpdateCases.jarName(mc, variant));
            Object staged = Mod.staticCall(UPD, "installable", full);
            c.check("an exit may install it", staged != null && jar.equals(Mod.call(staged, "jar")), String.valueOf(staged));
            c.eq("with the release's checksum", AutoUpdateCases.sha(rel.jars.get(jar.getFileName().toString())),
                    staged == null ? null : Mod.call(staged, "sha256"));
            c.eq("a jar staged in another folder is not installed", null, Mod.staticCall(UPD, "installable", real));
            c.eq("and is deleted; the kept release jar stays", List.of("source-full.jar"), AutoUpdateCases.list(real));

            out = AutoUpdateCases.check("BETA", false, null, mc, variant, AutoUpdateCases.CUR, full);
            c.check("the next check takes the downloaded jar by its checksum", out.startsWith("ALREADY_STAGED"), out);
            c.check("and an exit may install it again", Mod.staticCall(UPD, "installable", full) != null);
            Files.write(jar, otherJar);
            c.eq("a jar changed after the check is not installed", null, Mod.staticCall(UPD, "installable", full));
            c.eq("and nothing staged is left", List.of(), AutoUpdateCases.list(full));
        } finally {
            for (Path p : List.of(real, other, kept, full)) {
                AutoUpdateCases.deleteTree(p);
            }
        }
    }
}
