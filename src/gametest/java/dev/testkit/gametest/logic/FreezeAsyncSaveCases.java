package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 1215-logic-freeze-async-save (freezeasync-1215): vanilla CommandHistory.save (after a command) and the testing-only
 * TestedFeatures.save blocked the render thread 15 s on a loaded disk. With the shared writer held busy, both saves must
 * return at once and leave the file alone; after the writer runs the file holds the data.
 */
final class FreezeAsyncSaveCases {

    private static final String WRITER = "shared.SharedWriter";

    private FreezeAsyncSaveCases() {
    }

    static void run(LogicCase c) throws Exception {
        Path dir = Files.createTempDirectory("km-freeze");
        Mod.staticCall(WRITER, "drain", 5000L);
        CountDownLatch hold = new CountDownLatch(1);
        CountDownLatch holding = new CountDownLatch(1);
        Mod.staticCall(WRITER, "submit", (Runnable) () -> {
            holding.countDown();
            try {
                hold.await(20, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
        });
        Path hist = dir.resolve("command_history.txt");
        Path marks = null;
        try {
            c.check("the writer thread is held busy", holding.await(5, TimeUnit.SECONDS), "");
            Constructor<?> k = Class.forName("net.minecraft.client.CommandHistory").getConstructor(Path.class);
            Object h = k.newInstance(dir);
            long t0 = System.nanoTime();
            Mod.call(h, "addCommand", "ac freezetest");
            long ms = (System.nanoTime() - t0) / 1_000_000L;
            c.check("addCommand returns while the writer is blocked", ms < 1500, ms + " ms");
            c.check("command history not written yet", !Files.exists(hist), "");
            if (Mod.has("testing.TestedFeatures")) {
                marks = (Path) Mod.staticCall("testing.TestedFeatures", "marksFile");
                Files.deleteIfExists(marks);
                t0 = System.nanoTime();
                Mod.staticCall("testing.TestedFeatures", "save");
                ms = (System.nanoTime() - t0) / 1_000_000L;
                c.check("TestedFeatures.save returns while the writer is blocked", ms < 1500, ms + " ms");
                c.check("marks file not written yet", !Files.exists(marks), "");
            } else {
                c.skip("TestedFeatures", "no testing class in this jar");
            }
        } finally {
            hold.countDown();
        }
        Mod.staticCall(WRITER, "drain", 10000L);
        c.check("after the writer ran, command history holds the command",
                Files.exists(hist) && Files.readString(hist, StandardCharsets.UTF_8).contains("ac freezetest"), "");
        if (marks != null) {
            c.check("after the writer ran, the marks file exists", Files.exists(marks), "");
        }
    }
}
