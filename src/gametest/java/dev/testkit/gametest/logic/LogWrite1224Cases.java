package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.CrashReport;
import net.minecraft.ReportType;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.OutputStreamAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 1224-logic-logwrite-slowdisk: a disk that takes 400 ms per log line (a log file whose stream sleeps on whichever thread writes, with
 * the file's own lock held) does not hold the render thread, neither for a line of the mod nor for one of the game, and the lines still
 * reach latest.log whole, in order, under the thread that logged them, before an ERROR returns and before a crash report is saved. The
 * run's other cases write inline ({@code killer560.test.logInline}).
 */
final class LogWrite1224Cases {

    private static final String SLOW = "[logwrite-slow]";
    private static final long SLEEP_MS = 400;

    private LogWrite1224Cases() {
    }

    static void slowDisk(LogicCase c) throws Exception {
        c.check("runs on the render thread", "Render thread".equals(Thread.currentThread().getName()));
        org.slf4j.Logger log = (org.slf4j.Logger) Mod.staticCall("util.ModLog", "get", "killer560smod-logwritecase");
        Path latest = FabricLoader.getInstance().getGameDir().resolve("logs").resolve("latest.log");
        String run = Long.toString(System.nanoTime(), 36);
        List<String> writers = new CopyOnWriteArrayList<>();
        AtomicBoolean slow = new AtomicBoolean(true);
        OutputStreamAppender disk = OutputStreamAppender.newBuilder().setName("testkit-slowdisk").setLayout(
                PatternLayout.newBuilder().withPattern("%msg%n").build()).setTarget(new OutputStream() {
                    @Override
                    public void write(int b) {
                        write(new byte[] {(byte) b}, 0, 1);
                    }

                    @Override
                    public void write(byte[] bytes, int from, int length) {
                        String text = new String(bytes, from, length, StandardCharsets.UTF_8);
                        if (!slow.get() || !text.contains(SLOW) || !text.contains(run)) {
                            return;
                        }
                        writers.add(Thread.currentThread().getName());
                        try {
                            Thread.sleep(SLEEP_MS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                        }
                    }
                }).build();
        disk.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        context.getRootLogger().addAppender(disk);
        String queue = "util.LogQueue";
        boolean switched = false;
        try {
            Mod.staticCall(queue, "install");
        } catch (Throwable older) {
            queue = "util.ModLog"; // a jar that queues its own lines only, or none
        }
        try {
            Object was = Mod.staticField(queue, "inline");
            Mod.setField(queue, "inline", false);
            switched = Boolean.TRUE.equals(was);
        } catch (Throwable noSwitch) {
            // a jar that always writes on the caller
        }
        try {
            List<String> arg = new ArrayList<>(List.of("one"));
            long t0 = System.nanoTime();
            log.info(SLOW + " " + run + " first {}", arg);
            arg.add("two");
            log.warn(SLOW + " " + run + " second");
            long ms = (System.nanoTime() - t0) / 1_000_000;
            c.check("two lines on a slow disk held the render thread " + ms + " ms (under 200)", ms < 200);
            Thread.sleep(50); // the first line is being written now
            t0 = System.nanoTime();
            LogManager.getLogger("net.minecraft.client.Minecraft").info(run + " a line of the game");
            ms = (System.nanoTime() - t0) / 1_000_000;
            c.check("a line of the game behind them held it " + ms + " ms (under 200)", ms < 200);

            log.error("planted " + run + " third");
            String text = read(latest);
            int first = text.indexOf(run + " first [one]");
            int second = text.indexOf(run + " second");
            int game = text.indexOf(run + " a line of the game");
            int third = text.indexOf("planted " + run + " third");
            c.check("the line is written as it was when logged, not with what the list got later", first >= 0);
            c.check("INFO, WARN, the game's line and the ERROR are in latest.log in order once the ERROR returns: " + first + " "
                    + second + " " + game + " " + third, first >= 0 && first < second && second < game && game < third);
            c.check("under the thread that logged it", second >= 0
                    && text.substring(text.lastIndexOf('\n', second) + 1, second).contains("Render thread"));
            c.check("the slow disk was hit by both lines: " + writers, writers.size() == 2);
            c.check("neither was written by the render thread: " + writers, !writers.contains("Render thread"));

            log.info(SLOW + " " + run + " fourth");
            log.info(run + " fifth, behind it");
            Path report = Files.createTempFile("testkit-logwrite", ".txt");
            Files.delete(report);
            boolean saved = new CrashReport("testkit logwrite", new RuntimeException("planted")).saveToFile(report,
                    ReportType.TEST);
            c.check("the crash report was saved", saved);
            c.check("the queued line is in latest.log when the crash report is saved", read(latest).contains(run + " fifth"));
            Files.deleteIfExists(report);
        } finally {
            slow.set(false);
            context.getRootLogger().removeAppender(disk);
            if (switched) {
                Mod.setField(queue, "inline", true);
            }
        }
    }

    private static String read(Path file) throws java.io.IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
