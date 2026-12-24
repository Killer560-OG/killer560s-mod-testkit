package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.NumberFormat;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 1223-logic-pv-numbers: the numbers on the Profile Viewer's SkyBlockPV pages (cleanfix-1223), written every frame. Each text is
 * the one a fresh format gives, whatever was written before and with a second thread writing too, and a number the page wrote
 * a frame ago takes under 1 KB. The mod before made a format per number: 70 KB for a compact one, 2 KB for the others.
 */
final class PvNumbers1223Cases {

    private static final double[] VALUES = {0, 0.004, 0.005, 1, 9.995, 12.345, 42, 999, 999.5, 1000, 1234.5, 1499, 1500, 1999, 12_345,
            99_950, 999_499, 999_999, 1_000_000, 1_250_000, 123_456_789, 1e9, 2_345_678_901d, 7.5e12, -1, -1500, -2_499_999};

    private PvNumbers1223Cases() {
    }

    private static Method helper(String name, Class<?>... args) throws ReflectiveOperationException {
        Method m = Mod.cls("profileviewer.screen.SbpvPages").getDeclaredMethod(name, args);
        m.setAccessible(true);
        return m;
    }

    private static String compact(double v, int digits, RoundingMode rounding) {
        NumberFormat f = NumberFormat.getCompactNumberInstance(Locale.US, NumberFormat.Style.SHORT);
        f.setMaximumFractionDigits(digits);
        f.setRoundingMode(rounding);
        return f.format(v);
    }

    static void numbers(LogicCase c) throws Exception {
        Method fmt = helper("fmt", double.class), round = helper("round", double.class);
        Method shorten = helper("shorten", double.class, int.class), floor = helper("compactFloor", long.class);
        List<String> wrong = new CopyOnWriteArrayList<>();
        Runnable all = () -> {
            try {
                for (int i = 0; i < 20; i++) {
                    for (double v : VALUES) {
                        same(wrong, "fmt " + v, NumberFormat.getNumberInstance(Locale.US).format(v), fmt.invoke(null, v));
                        same(wrong, "round " + v, new DecimalFormat("#.##", DecimalFormatSymbols.getInstance(Locale.US)).format(v), round.invoke(null, v));
                        for (int digits = 0; digits < 3; digits++) {
                            same(wrong, "shorten " + v + " to " + digits, compact(v, digits, RoundingMode.HALF_EVEN), shorten.invoke(null, v, digits));
                        }
                        same(wrong, "stack count " + (long) v, compact((long) v, 0, RoundingMode.FLOOR), floor.invoke(null, (long) v));
                    }
                }
            } catch (ReflectiveOperationException e) {
                wrong.add(String.valueOf(e.getCause()));
            }
        };
        Thread second = new Thread(all, "pv-numbers-1223");
        second.start();
        all.run();
        second.join();
        c.check("every number reads as with a fresh format", wrong.isEmpty(), wrong.size() + " differ: " + wrong.stream().limit(5).toList());
        c.eq("a number of the Collections page", "1.2M", shorten.invoke(null, 1_234_567d, 1));

        var memory = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        for (Method m : List.of(shorten, fmt, round)) {
            long before = 0;
            for (int frame = 0; frame < 101; frame++) {
                if (frame == 1) {
                    before = memory.getCurrentThreadAllocatedBytes(); // the first frame may make its formats and texts
                }
                for (double v : VALUES) {
                    Object text = m == shorten ? m.invoke(null, v, 1) : m.invoke(null, v);
                }
            }
            long each = (memory.getCurrentThreadAllocatedBytes() - before) / (100L * VALUES.length);
            c.check("a number written again is not a new format (" + m.getName() + ")", each < 1024, each + " bytes each");
            c.note(m.getName() + ": " + each + " bytes a number");
        }
    }

    private static void same(List<String> wrong, String what, String want, Object got) {
        if (!want.equals(got)) {
            wrong.add(what + ": " + got + ", want " + want);
        }
    }
}
