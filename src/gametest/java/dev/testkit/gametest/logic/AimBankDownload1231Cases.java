package dev.testkit.gametest.logic;

import dev.testkit.gametest.AimBankFixture;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ui.ThemeAssetFeed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Random;

/**
 * 1231-logic-aimbank-download: the published aim bank. The release is {@link ThemeAssetFeed} serving the mod checkout's
 * real theme-assets/aim-bank file. A damaged copy is thrown away (the formula stays), the real one is fetched once, loads
 * through the same {@code TurnBank.get()} Blood Camp asks, and is read from the cache the next time.
 */
final class AimBankDownload1231Cases {

    private static final String A = "mainmenu.ThemeAssets";
    private static final String NAME = "turns-7ms.kmab.gz";

    private AimBankDownload1231Cases() {
    }

    static void download(LogicCase c) throws Exception {
        if (!ThemeAssetFeed.available()) {
            c.check("a mod checkout with theme-assets/ (TESTKIT_MOD_SOURCE)", false);
            return;
        }
        ThemeAssetFeed.start();
        Path cached = (Path) Mod.staticCall(A, "fileForTest", NAME);
        forget();
        Files.deleteIfExists(cached);
        try {
            int hits = ThemeAssetFeed.hits(NAME);
            ThemeAssetFeed.CORRUPT.add(NAME);
            c.check("a damaged download: no bank", look() == null);
            c.eq("it was asked for", 1, ThemeAssetFeed.hits(NAME) - hits);
            c.eq("its hash was refused", 1, Mod.staticCall(A, "rejectedForTest"));
            c.check("nothing kept", !Files.exists(cached) && !Files.exists(cached.resolveSibling(cached.getFileName() + ".part")));

            ThemeAssetFeed.CORRUPT.remove(NAME);
            forget();
            hits = ThemeAssetFeed.hits(NAME);
            Object bank = look();
            c.check("the bank downloads and loads", bank != null, String.valueOf(Mod.staticCall(A, "lastResultForTest")));
            c.eq("one download", 1, ThemeAssetFeed.hits(NAME) - hits);
            c.eq("kept in the cache, the release file", sha256(ThemeAssetFeed.folder().resolve("aim-bank").resolve(NAME)),
                    Files.exists(cached) ? sha256(cached) : "no file");
            if (bank != null) {
                c.eq("every path", 19368, Mod.call(bank, "size"));
                int i = (Integer) Mod.call(bank, "pick", 40.0, 0.0, 4.0, 0.15, new Random(7));
                c.check("it gives a path for a 40 degree turn", i >= 0, String.valueOf(i));
            }

            forget();
            hits = ThemeAssetFeed.hits(NAME);
            c.check("next start: loads from the cache", look() != null);
            c.eq("with no download", hits, ThemeAssetFeed.hits(NAME));
        } finally {
            ThemeAssetFeed.CORRUPT.remove(NAME);
            forget();
            Files.deleteIfExists(cached);
        }
    }

    /** Asks for the bank as Blood Camp does, waits for the background work, asks again. */
    private static Object look() throws Exception {
        Mod.staticCall(AimBankFixture.BANK, "get");
        Mod.staticCall(A, "awaitIdleForTest");
        return Mod.staticCall(AimBankFixture.BANK, "get");
    }

    private static void forget() throws Exception {
        Mod.staticCall(A, "resetForTest");
        AimBankFixture.unload();
    }

    private static String sha256(Path f) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(f)));
    }
}
