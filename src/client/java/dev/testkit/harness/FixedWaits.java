package dev.testkit.harness;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Where a run's time goes in {@code waitTicks(n)}, which costs 50 ms a tick however fast the PC is. The lines that waited
 * longest are printed after the verdict and tools/fixed-waits.py adds up many logs, so the waits worth turning into a wait
 * for a condition are read, not guessed. A polling helper shows up too: its second line says who polls.
 */
public final class FixedWaits {

    private static final int SHOWN = 15;
    /** Game test thread only. */
    private static final Map<String, Integer> TICKS = new HashMap<>();

    private FixedWaits() {
    }

    public static void count(int ticks) {
        TICKS.merge(StackWalker.getInstance().walk(s -> s.filter(f -> f.getClassName().startsWith("dev.testkit.gametest."))
                .limit(2).map(f -> f.getFileName() + ":" + f.getLineNumber()).collect(Collectors.joining(" < "))), ticks, Integer::sum);
    }

    public static void print() {
        System.out.println(String.format(Locale.ROOT, "[waits] %.1f s in waitTicks", TICKS.values().stream().mapToInt(t -> t).sum() / 20.0));
        TICKS.entrySet().stream().sorted(Map.Entry.comparingByValue(Comparator.reverseOrder())).limit(SHOWN)
                .forEach(e -> System.out.println(String.format(Locale.ROOT, "[waits] %.1f s %s", e.getValue() / 20.0, e.getKey())));
        TICKS.clear();
    }
}
