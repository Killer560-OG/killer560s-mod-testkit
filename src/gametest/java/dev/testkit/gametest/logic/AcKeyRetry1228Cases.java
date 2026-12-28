package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A key nobody can get to is gone for again at a door for as long as it lies there, ever less often: never every tick. */
final class AcKeyRetry1228Cases {
    private static final String AC = "autoclear.AutoClearFeature";
    private static final int ID = -1228;

    private AcKeyRetry1228Cases() {
    }

    @SuppressWarnings("unchecked")
    static void pace(LogicCase c) {
        long tickWas = (Long) Mod.field(AC, "keyLeftTick");
        boolean coldWas = (Boolean) Mod.field(AC, "keyLeftCold");
        Map<Integer, Integer> tries = (Map<Integer, Integer>) Mod.field(AC, "keysRetried");
        try {
            Mod.setField(AC, "keyLeftCold", false);
            Mod.setField(AC, "keyLeftTick", 1000L);
            List<Long> at = new ArrayList<>();
            for (long now = 1000; now < 4000; now++) {
                if ((Boolean) Mod.staticCall(AC, "keyRetryDue", ID, now)) {
                    at.add(now - 1000);
                    Mod.setField(AC, "keyLeftTick", now);   // left again at once
                }
            }
            c.note("retried on ticks " + at);
            c.check("the first retry is at once", !at.isEmpty() && at.getFirst() == 0, at.toString());
            c.check("each wait is twice the last, 320 ticks at most", at.size() > 6 && at.subList(0, 6).equals(
                    List.of(0L, 40L, 120L, 280L, 600L, 920L)), at.toString());
            c.check("it is never given up", at.getLast() >= 4000 - 1000 - 320, at.toString());
        } finally {
            tries.remove(ID);
            Mod.setField(AC, "keyLeftTick", tickWas);
            Mod.setField(AC, "keyLeftCold", coldWas);
        }
    }
}
