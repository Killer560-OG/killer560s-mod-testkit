package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.loader.api.FabricLoader;

import net.minecraft.CrashReport;
import net.minecraft.ReportType;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1224-logic-logwrite-slowdisk: a disk that takes 400 ms per log line (an appender that sleeps on whichever thread
 * writes) does not hold the render thread, and the lines still reach latest.log whole, in order, before an ERROR returns
 * and before a crash report is saved. The run's other cases write inline ({@code killer560.test.logInline}).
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
        AbstractAppender disk = new AbstractAppender("testkit-slowdisk", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String msg = event.getMessage().getFormattedMessage();
                if (!msg.startsWith(SLOW) || !msg.contains(run)) {
                    return;
                }
                writers.add(Thread.currentThread().getName());
                try {
                    Thread.sleep(SLEEP_MS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        disk.start();
        LoggerContext context = (LoggerContext) LogManager.getContext(false);
        boolean switched = false;
        try {
            Object was = Mod.staticField("util.ModLog", "inline");
            Mod.setField("util.ModLog", "inline", false);
            switched = Boolean.TRUE.equals(was);
        } catch (Throwable noSwitch) {
            // a jar that always writes on the caller
        }
        context.getRootLogger().addAppender(disk);
        try {
            List<String> arg = new ArrayList<>(List.of("one"));
            long t0 = System.nanoTime();
            log.info(SLOW + " " + run + " first {}", arg);
            arg.add("two");
            log.warn(SLOW + " " + run + " second");
            long ms = (System.nanoTime() - t0) / 1_000_000;
            c.check("two lines on a slow disk held the render thread " + ms + " ms (under 200)", ms < 200);

            log.error("planted " + run + " third");
            String text = read(latest);
            int first = text.indexOf(run + " first [one]");
            int second = text.indexOf(run + " second");
            int third = text.indexOf("planted " + run + " third");
            c.check("the line is written as it was when logged, not with what the list got later", first >= 0);
            c.check("INFO, WARN, ERROR are in latest.log in order once the ERROR returns: " + first + " " + second
                    + " " + third, first >= 0 && first < second && second < third);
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
            context.getRootLogger().removeAppender(disk);
            disk.stop();
            if (switched) {
                Mod.setField("util.ModLog", "inline", true);
            }
        }
    }

    private static String read(Path file) throws java.io.IOException {
        return new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
    }
}
