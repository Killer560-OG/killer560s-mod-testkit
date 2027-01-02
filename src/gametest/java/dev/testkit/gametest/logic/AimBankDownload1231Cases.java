package dev.testkit.gametest.logic;

import dev.testkit.gametest.AimBankFixture;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ui.ThemeAssetFeed;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Map;
import java.util.Random;

/**
 * 1231-logic-aimbank-download: the published aim bank, from {@link ThemeAssetFeed}. The 4.4 MB release file is not in the
 * testkit, so the feed serves the subset bank: first under the jar's own manifest record, whose hash it does not match
 * (thrown away, the formula stays), then under that record with the subset's hash and size. It is fetched once, loads
 * through the same {@code TurnBank.get()} Blood Camp asks, and is read from the cache the next time.
 */
final class AimBankDownload1231Cases {

    private static final String A = "mainmenu.ThemeAssets";
    private static final String NAME = "turns-7ms.kmab.gz";

    private AimBankDownload1231Cases() {
    }

    @SuppressWarnings("unchecked")
    static void download(LogicCase c) throws Exception {
        ThemeAssetFeed.start();
        Map<String, Object> manifest = (Map<String, Object>) Mod.staticCall(A, "assets");
        Object real = manifest.get(NAME);
        c.eq("the jar says the release is published", true, Mod.call(real, "published"));
        c.eq("its release", "aim-bank-1", Mod.call(real, "release"));
        Path served = AimBankFixture.place();
        ThemeAssetFeed.SERVE.put(NAME, served);
        Path cached = (Path) Mod.staticCall(A, "fileForTest", NAME);
        forget();
        Files.deleteIfExists(cached);
        try {
            int hits = ThemeAssetFeed.hits(NAME);
            c.check("a file with the wrong hash: no bank", look() == null);
            c.eq("it was asked for", 1, ThemeAssetFeed.hits(NAME) - hits);
            c.eq("its hash was refused", 1, Mod.staticCall(A, "rejectedForTest"));
            c.check("nothing kept", !Files.exists(cached) && !Files.exists(cached.resolveSibling(cached.getFileName() + ".part")));

            var make = real.getClass().getDeclaredConstructors()[0];
            make.setAccessible(true);
            manifest.put(NAME, make.newInstance(NAME, sha256(served), Files.size(served), Mod.call(real, "release"),
                    Mod.call(real, "folder"), Mod.call(real, "published")));
            cached = (Path) Mod.staticCall(A, "fileForTest", NAME);
            forget();
            Files.deleteIfExists(cached);
            hits = ThemeAssetFeed.hits(NAME);
            Object bank = look();
            c.check("the bank downloads and loads", bank != null, String.valueOf(Mod.staticCall(A, "lastResultForTest")));
            c.eq("one download", 1, ThemeAssetFeed.hits(NAME) - hits);
            c.check("kept in the cache", Files.exists(cached), String.valueOf(cached));
            if (bank != null) {
                c.eq("every path of the served file", 1211, Mod.call(bank, "size"));
            }

            forget();
            hits = ThemeAssetFeed.hits(NAME);
            c.check("next start: loads from the cache", look() != null);
            c.eq("with no download", hits, ThemeAssetFeed.hits(NAME));
        } finally {
            ThemeAssetFeed.SERVE.remove(NAME);
            forget();
            Files.deleteIfExists(cached);
            manifest.put(NAME, real);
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
