package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;

/**
 * {@code 1231-sim-gateboom}: with Only My Class's Terminals on, a teammate Superbooms P3 gate 1 / 2 / 3 (Mage, Tank,
 * Archer) 60 / 120 / 160 ticks into the section; a player of that class gets no boom. Off, nothing blows a gate of an
 * unfinished section.
 */
final class SimGateBoom1231 {
    static final String NAME = "1231-sim-gateboom";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final Pattern BLOWN = Pattern.compile("gate (\\d) destroyed at P3 t (\\d+)");
    private static final String[] CLASSES = {"HEALER", "BERSERKER", "ARCHER", "MAGE", "TANK"};
    private static final String[] BOOMER = {"MAGE", "TANK", "ARCHER"};
    private static final int[] AT = {60, 120, 160};

    private SimGateBoom1231() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        String was = ctx.computeOnClient(mc -> {
            try {
                Object p = call(PREFS, "cached");
                return String.valueOf(p.getClass().getField("simClass").get(p));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        try {
            SimLeapSpots1117.pick(ctx, "HEALER");
            long off = LogTap.mark();
            start(ctx, "S1", true);
            ctx.waitTicks(250);
            expect(f, "off: no gate blown", blownAt(off, 1), -1);

            set(ctx, true);
            for (int sec = 1; sec <= 3; sec++) {
                for (String cls : CLASSES) {
                    SimLeapSpots1117.pick(ctx, cls);
                    long mark = LogTap.mark();
                    start(ctx, "S" + sec, true);
                    ctx.waitTicks(220);
                    int at = blownAt(mark, sec);
                    // Berserk has nothing in S1 and Mage nothing in S3: the 5 s countdown of a finished section runs too.
                    boolean empty = sec == 1 && cls.equals("BERSERKER") || sec == 3 && cls.equals("MAGE");
                    boolean own = cls.equals(BOOMER[sec - 1]);
                    int want = own ? -1 : empty ? Math.min(100, AT[sec - 1]) : AT[sec - 1];
                    String what = cls + " gate " + sec;
                    println(NAME, what + " blown at " + at + ", want " + want);
                    if (want < 0) {
                        expect(f, what + " is left to him", at, -1);
                    } else {
                        expect(f, what + " blown at about " + want + " (was " + at + ")", Math.abs(at - want) <= 5, true);
                    }
                }
            }
        } finally {
            set(ctx, false);
            SimLeapSpots1117.pick(ctx, was);
        }
    }

    /** The P3 tick gate {@code sec} was destroyed at since {@code mark}, or -1. */
    private static int blownAt(long mark, int sec) {
        for (String line : LogTap.since(mark)) {
            Matcher m = BLOWN.matcher(line);
            if (m.find() && Integer.parseInt(m.group(1)) == sec) {
                return Integer.parseInt(m.group(2));
            }
        }
        return -1;
    }

    private static void set(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField("myClassTerms").setBoolean(p, on);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
