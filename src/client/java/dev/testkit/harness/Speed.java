package dev.testkit.harness;

import dev.testkit.warp.TimeWarp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

/**
 * Runs the listed test classes on a clock that goes {@code testkit.speed} times as fast (docs/speed.md). Only a client started
 * with the time warp agent can; without {@code testkit.speed} this does nothing. A class is listed in testkit-speed.txt after
 * its cases gave the same results at both speeds. Never one that measures time, frames or the network, or that joins the
 * anticheat server, which keeps the PC's time: {@link #real} takes such a class back to it.
 */
public final class Speed {

    private static final double RATE = Double.parseDouble(System.getProperty("testkit.speed", "1"));
    private static final int MAX_FPS = Integer.getInteger("testkit.maxFps", 1000);
    private static List<String> listed;
    private static String running;
    private static long real;
    private static long shown;

    private Speed() {
    }

    public static void begin(String testClass) {
        if (RATE != 1 && listed().stream().anyMatch(l -> l.equals(testClass) || l.equals("*"))) {
            running = testClass;
            real = System.nanoTime();
            shown = TimeWarp.nanoTime();
            TimeWarp.rate(RATE);
        }
    }

    public static void end() {
        if (running != null) {
            real();
        }
    }

    /** A case the list names as {@code -name} keeps the PC's time inside a class that does not. */
    public static void caseBegins(String name) {
        if (running != null && listed().contains("-" + name)) {
            TimeWarp.rate(1);
        }
    }

    public static void caseEnds() {
        if (running != null) {
            TimeWarp.rate(RATE);
        }
    }

    /** The time a file written now gets, which the client's clock may be ahead of. */
    public static long fileMillis() {
        return System.currentTimeMillis();
    }

    /** Every client tick: the clock runs ahead one tick at a time, see {@link TimeWarp#tick}. */
    public static void tick() {
        if (running != null) {
            TimeWarp.tick();
        }
    }

    /** Frames a second of the client's own clock: three a tick are enough on a fast one, where 120 would be 360 real ones. */
    public static int frames(int limit) {
        return Math.min(limit, running != null ? Math.min(MAX_FPS, 60) : MAX_FPS);
    }

    /** Back to the PC's time until the next test class. */
    public static void real() {
        if (running != null) {
            TimeWarp.rate(1);
            System.out.println(String.format(Locale.ROOT, "[speed] %s: %.1f s of ticks in %.1f s", running,
                    (TimeWarp.nanoTime() - shown) / 1e9, (System.nanoTime() - real) / 1e9));
            running = null;
        }
    }

    private static List<String> listed() {
        if (listed == null) {
            String own = System.getProperty("testkit.speedClasses");
            if (own != null) {
                return listed = List.of(own.split(","));
            }
            try (InputStream in = Speed.class.getResourceAsStream("/testkit-speed.txt")) {
                listed = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().map(String::strip)
                        .filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        return listed;
    }
}
