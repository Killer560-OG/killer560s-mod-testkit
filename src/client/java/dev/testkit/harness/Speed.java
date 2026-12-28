package dev.testkit.harness;

import dev.testkit.warp.TimeWarp;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Runs the listed test classes on a clock that leaves out the waiting between frames and ticks (docs/speed.md). Only a client
 * started with the time warp agent can; without {@code testkit.speed} this does nothing. A class is listed in testkit-speed.txt
 * after its cases gave the same results on both clocks. Never one that measures time, frames or the network, or that joins the
 * anticheat server, which keeps the PC's time: {@link #real} takes such a class back to it.
 */
public final class Speed {

    private static final boolean ON = !System.getProperty("testkit.speed", "1").equals("1");
    private static final int MAX_FPS = Integer.getInteger("testkit.maxFps", 1000);
    private static List<String> listed;
    private static String running;
    private static long real;
    private static long shown;
    private static long lastFrame;

    private Speed() {
    }

    public static void begin(String testClass) {
        if (ON && listed().stream().anyMatch(l -> l.equals(testClass) || l.equals("*"))) {
            running = testClass;
            real = System.nanoTime();
            shown = TimeWarp.nanoTime();
            TimeWarp.forget();
            TimeWarp.skip(true);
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
            TimeWarp.skip(false);
        }
    }

    public static void caseEnds() {
        if (running != null) {
            TimeWarp.skip(true);
        }
    }

    public static boolean fast() {
        return running != null;
    }

    /** The PC's own clock, for what must not go by the client's. */
    public static long pcNanos() {
        return System.nanoTime();
    }

    /** The time a file written now gets, which the client's clock may be ahead of. */
    public static long fileMillis() {
        return System.currentTimeMillis();
    }

    /** Frames a second of the client's own clock: three a tick are enough when each of them holds up the next tick. */
    public static int frames(int limit) {
        return Math.min(limit, running != null ? Math.min(MAX_FPS, 60) : MAX_FPS);
    }

    /** Before the game's frame limiter: the wait for the next frame, which the clock may leave out. */
    public static void frame(int limit) {
        if (running != null) {
            TimeWarp.frame(lastFrame + 1_000_000_000L / limit);
            lastFrame = TimeWarp.nanoTime();
        }
    }

    /** Back to the PC's time until the next test class. */
    public static void real() {
        if (running != null) {
            TimeWarp.skip(false);
            System.out.println(String.format(Locale.ROOT, "[speed] %s: %.1f s of ticks in %.1f s, busy: %s", running,
                    (TimeWarp.nanoTime() - shown) / 1e9, (System.nanoTime() - real) / 1e9, held()));
            running = null;
        }
    }

    /** The threads that kept the clock at the PC's pace longest since the class began, with their seconds. */
    public static String held() {
        return TimeWarp.held().entrySet().stream().sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(6)
                .map(e -> String.format(Locale.ROOT, "%s %.1f", e.getKey(), e.getValue() / 1e9)).collect(Collectors.joining(", "));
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
