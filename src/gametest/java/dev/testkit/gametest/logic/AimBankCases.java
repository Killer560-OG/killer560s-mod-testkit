package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.AimBankFixture;
import dev.testkit.gametest.mod.Mod;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Random;

/**
 * The aim bank's Java player (mod aimbank-player-1127) against the Python reference player it was specified from
 * (aimmodel-1127 eval/b4_player.py; numbers in {@code testkit-logic/aimbank-ref.json}, written by eval/b7_javaref.py from
 * the same subset bank the case loads).
 * <ul>
 *   <li>ref: six fixed (path, turn, sensitivity, irregular frame times) replays through BankTurn (decode, scale, rotate,
 *       blend two samples) and CountLook (whole mouse counts, fraction carried): every frame's count step equal to the
 *       reference's, the final look within 1e-6 degrees, the path offsets at fixed times within 1e-9. And TurnBank's pick
 *       filter: the candidate count of eight fixed requests equal to the reference's, at the same widening stage.</li>
 *   <li>fallback: with no bank on disk and its release out of reach the bank stays unloaded (turns use the formula),
 *       nothing lands in the cache, and the manifest names the download in its aim-bank folder.</li>
 * </ul>
 */
final class AimBankCases {

    private static final String TURN = "util.aimbank.BankTurn";
    private static final String LOOK = "util.aimbank.CountLook";

    private AimBankCases() {
    }

    private static double dpc(double sens) {
        double f = sens * 0.6 + 0.2;
        return f * f * f * 8 * 0.15;
    }

    static void ref(LogicCase c) throws Exception {
        JsonObject ref;
        try (InputStream in = AimBankCases.class.getResourceAsStream("/testkit-logic/aimbank-ref.json")) {
            ref = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
        Path file = AimBankFixture.place();
        Mod.staticCall(AimBankFixture.BANK, "loadForTest", file);
        try {
            Object bank = Mod.staticCall(AimBankFixture.BANK, "get");
            c.check("the subset bank loaded", bank != null);
            if (bank == null) {
                return;
            }
            int n = (Integer) Mod.call(bank, "size");
            c.check("path count", n == ref.getAsJsonObject("bank").get("n").getAsInt(), "mod " + n);
            int cap = (Integer) Mod.call(bank, "maxSamples");
            int frames = 0;
            int stepMismatch = 0;
            for (JsonElement e : ref.getAsJsonArray("cases")) {
                JsonObject k = e.getAsJsonObject();
                int i = k.get("i").getAsInt();
                Object turn = Mod.cls(TURN).getConstructor(int.class).newInstance(cap);
                boolean ok = (Boolean) Mod.call(turn, "load", bank, i, k.get("dyaw").getAsDouble(), k.get("dpitch").getAsDouble());
                c.check("path " + i + " loads", ok);
                double dur = (Double) Mod.call(turn, "duration");
                c.near("path " + i + " duration ms", k.get("duration").getAsDouble(), dur, 1e-9);
                for (JsonElement pe : k.getAsJsonArray("probes")) {
                    JsonArray p = pe.getAsJsonArray();
                    Mod.call(turn, "at", p.get(0).getAsDouble());
                    c.near("path " + i + " yaw at " + p.get(0).getAsDouble(), p.get(1).getAsDouble(), (Double) Mod.call(turn, "yaw"), 1e-9);
                    c.near("path " + i + " pitch at " + p.get(0).getAsDouble(), p.get(2).getAsDouble(), (Double) Mod.call(turn, "pitch"), 1e-9);
                }
                Object look = Mod.cls(LOOK).getConstructor().newInstance();
                double d = dpc(k.get("sens").getAsDouble());
                Mod.call(look, "begin", k.get("yaw0").getAsDouble(), k.get("pitch0").getAsDouble(), d);
                int bad = 0;
                String first = null;
                for (JsonElement fe : k.getAsJsonArray("frames")) {
                    JsonArray f = fe.getAsJsonArray();
                    Mod.call(turn, "at", f.get(0).getAsDouble());
                    Mod.call(look, "to", (Double) Mod.call(turn, "yaw"), (Double) Mod.call(turn, "pitch"));
                    long sx = (Long) Mod.call(look, "stepX");
                    long sy = (Long) Mod.call(look, "stepY");
                    frames++;
                    if (sx != f.get(1).getAsLong() || sy != f.get(2).getAsLong()) {
                        bad++;
                        if (first == null) {
                            first = String.format(Locale.ROOT, "t=%.3f mod %d/%d ref %d/%d", f.get(0).getAsDouble(), sx, sy,
                                    f.get(1).getAsLong(), f.get(2).getAsLong());
                        }
                    }
                }
                stepMismatch += bad;
                c.check("path " + i + " (sens " + k.get("sens").getAsDouble() + "): every frame's count step matches", bad == 0,
                        bad + " frame(s) differ, first " + first);
                c.near("path " + i + " final yaw", k.get("yaw").getAsDouble(), (Double) Mod.call(look, "yaw"), 1e-6);
                c.near("path " + i + " final pitch", k.get("pitch").getAsDouble(), (Double) Mod.call(look, "pitch"), 1e-6);
            }
            c.note(frames + " frames replayed against the reference player, " + stepMismatch + " differ");
            c.check("frames replayed", frames > 200, String.valueOf(frames));
            for (JsonElement e : ref.getAsJsonArray("picks")) {
                JsonObject p = e.getAsJsonObject();
                double amp = p.get("amp").getAsDouble();
                double dir = p.get("dir").getAsDouble();
                double width = p.get("width").getAsDouble();
                double d = dpc(p.get("sens").getAsDouble());
                int stage = p.get("stage").getAsInt();
                String label = String.format(Locale.ROOT, "pick %.1f deg toward %.0f, width %.0f", amp, dir, width);
                for (int s = 0; s < stage; s++) {
                    int none = (Integer) Mod.call(bank, "candidates", s, amp, dir, width, d);
                    c.check(label + ": stage " + s + " empty as in the reference", none == 0, String.valueOf(none));
                }
                if (stage >= 0) {
                    int count = (Integer) Mod.call(bank, "candidates", stage, amp, dir, width, d);
                    c.check(label + ": " + p.get("count").getAsInt() + " candidates at stage " + stage, count == p.get("count").getAsInt(),
                            "mod " + count);
                    int picked = (Integer) Mod.call(bank, "pick", amp, dir, width, d, new Random(7));
                    c.check(label + ": pick finds a path", picked >= 0, String.valueOf(picked));
                }
            }
            // Out of the bank's range: no path, the caller keeps its formula turn.
            int tiny = (Integer) Mod.call(bank, "pick", 0.5, 0.0, 4.0, dpc(0.5), new Random(7));
            c.check("a 0.5 degree turn finds no path (formula)", tiny < 0, String.valueOf(tiny));
        } finally {
            AimBankFixture.unload();
        }
    }

    static void fallback(LogicCase c) throws Exception {
        // No release in reach (the run is offline without the feed's override) and nothing cached.
        String feed = System.getProperty("killer560.net.theme-assets");
        System.clearProperty("killer560.net.theme-assets");
        try {
            missing(c);
        } finally {
            if (feed != null) {
                System.setProperty("killer560.net.theme-assets", feed);
            }
        }
    }

    private static void missing(LogicCase c) throws Exception {
        AimBankFixture.unload();
        Mod.staticCall("mainmenu.ThemeAssets", "resetForTest");
        Path cached = (Path) Mod.staticCall("mainmenu.ThemeAssets", "fileForTest", "turns-7ms.kmab.gz");
        if (cached != null) {
            java.nio.file.Files.deleteIfExists(cached);
        }
        Object first = Mod.staticCall(AimBankFixture.BANK, "get");
        Mod.staticCall("mainmenu.ThemeAssets", "awaitIdleForTest");
        Object after = Mod.staticCall(AimBankFixture.BANK, "get");
        c.check("no bank on disk: get() gives null at once", first == null);
        c.check("no bank on disk: still null after the background look", after == null);
        c.check("no bank on disk: nothing loaded", !(Boolean) Mod.staticCall(AimBankFixture.BANK, "isLoadedForTest"));
        Object path = Mod.staticCall("mainmenu.ThemeAssets", "fileForTest", "turns-7ms.kmab.gz");
        c.check("the manifest names the bank download", path != null, String.valueOf(path));
        c.check("kept in the aim-bank folder of the cache", path != null && path.toString().replace('\\', '/').contains("/aim-bank/"),
                String.valueOf(path));
        String state = (String) Mod.staticCall("mainmenu.ThemeAssets", "stateForTest", "turns-7ms.kmab.gz");
        c.note("download state " + state + ", downloads " + Mod.staticCall("mainmenu.ThemeAssets", "downloadsForTest"));
        c.eq("release out of reach: the download failed", "FAILED", state);
        c.check("nothing cached", path != null && !java.nio.file.Files.exists((Path) path));
        AimBankFixture.unload();
        Mod.staticCall("mainmenu.ThemeAssets", "resetForTest");
    }
}
