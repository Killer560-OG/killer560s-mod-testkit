package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * The aim bank for the Human Turn Paths cases (mod aimbank-player-1127). The real bank (turns-7ms.kmab.gz, 4.4 MB) is a
 * theme-asset download and not in the testkit; {@code testkit-logic/aimbank-subset.kmab.gz} holds every 16th of its
 * 19,368 paths (1,211, written by aimmodel-1127 eval/b7_javaref.py together with the reference numbers in
 * {@code aimbank-ref.json}). {@link #load} copies it into the client's sandbox store and has the mod read it there in
 * place of the download; {@link #unload} makes the mod forget it again (the formula turn until a bank is found).
 */
public final class AimBankFixture {

    public static final String BANK = "util.aimbank.TurnBank";
    public static final String RESOURCE = "/testkit-logic/aimbank-subset.kmab.gz";

    private AimBankFixture() {
    }

    /** The subset bank, copied into the sandbox store's aim-bank-test folder. */
    public static Path place() throws Exception {
        Path root = (Path) Mod.staticCall("shared.SharedRecords", "root");
        Path file = root.resolve("aim-bank-test").resolve("aimbank-subset.kmab.gz");
        Files.createDirectories(file.getParent());
        try (InputStream in = AimBankFixture.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new AssertionError("testkit resource " + RESOURCE + " is missing");
            }
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }

    /** Places the subset bank and loads it into the mod. Client thread. */
    public static void load() throws Exception {
        Mod.staticCall(BANK, "loadForTest", place());
    }

    /** The mod forgets any loaded bank. Client thread. */
    public static void unload() {
        Mod.staticCall(BANK, "resetForTest");
    }
}
