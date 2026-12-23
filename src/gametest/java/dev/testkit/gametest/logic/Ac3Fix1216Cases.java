package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Random;

/**
 * 1216-logic-ac3fix (mod ac3fix-1216, audit-ac3-1216): TripCache.segmentHitsBox lost its per-call arrays and must answer
 * as a plain slab test; Auto Clear's learned bat floor (second highest one-bat kill) is read without a sort; the cached
 * no-way-out check exists and answers as the plain one. Fails on origin before ac3fix-1216 (no hasWayOutCached).
 */
final class Ac3Fix1216Cases {

    private static final String TC = "livemap.autoclear.TripCache";
    private static final String TU = "livemap.autoclear.TeleportUtils";
    private static final String AC = "autoclear.AutoClearFeature";

    private Ac3Fix1216Cases() {
    }

    static void ac3fix(LogicCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skip("auto clear", "legit jar: Auto Clear is cheat only");
            return;
        }
        Random r = new Random(1216);
        int wrong = 0;
        String first = "";
        for (int i = 0; i < 2000; i++) {
            double[] s = new double[12];
            for (int k = 0; k < 6; k++) {
                s[k] = r.nextInt(5) == 0 ? Math.floor(r.nextDouble() * 20) : r.nextDouble() * 20;
            }
            double[] b = {r.nextDouble() * 15, r.nextDouble() * 15, r.nextDouble() * 15};
            s[6] = b[0];
            s[7] = b[1];
            s[8] = b[2];
            s[9] = b[0] + 1 + r.nextDouble() * 5;
            s[10] = b[1] + 1 + r.nextDouble() * 5;
            s[11] = b[2] + 1 + r.nextDouble() * 5;
            if (i % 7 == 0) {
                s[3] = s[0];   // an axis-parallel segment
            }
            boolean mod = (Boolean) Mod.staticCall(TC, "segmentHitsBox", s[0], s[1], s[2], s[3], s[4], s[5], s[6], s[7],
                    s[8], s[9], s[10], s[11]);
            if (mod != reference(s)) {
                wrong++;
                if (first.isEmpty()) {
                    first = java.util.Arrays.toString(s) + " mod " + mod;
                }
            }
        }
        c.check("segmentHitsBox matches a slab test on 2000 segments", wrong == 0, wrong + " wrong, first " + first);

        @SuppressWarnings("unchecked")
        List<Double> kills = (List<Double>) Mod.staticField(AC, "oneBatKills");
        List<Double> saved = new java.util.ArrayList<>(kills);
        try {
            kills.clear();
            kills.add(400.0);
            c.near("bat floor with one kill", -1, (Double) Mod.staticCall(AC, "learnedBatFloor"), 1e-9);
            kills.add(900.0);
            kills.add(300.0);
            kills.add(1200.0);
            kills.add(1200.0);
            c.near("bat floor = second highest (a tie counts twice)", 1200, (Double) Mod.staticCall(AC, "learnedBatFloor"),
                    1e-9);
            kills.remove(4);
            c.near("bat floor = second highest", 900, (Double) Mod.staticCall(AC, "learnedBatFloor"), 1e-9);
        } finally {
            kills.clear();
            kills.addAll(saved);
        }

        net.minecraft.core.BlockPos at = new net.minecraft.core.BlockPos(5, 70, 5);
        boolean plain = (Boolean) Mod.staticCall(TU, "hasWayOut", at);
        boolean cached = (Boolean) Mod.staticCall(TU, "hasWayOutCached", at);
        c.eq("hasWayOutCached answers as hasWayOut", plain, cached);
        c.eq("hasWayOutCached again", plain, (Boolean) Mod.staticCall(TU, "hasWayOutCached", at));
    }

    private static boolean reference(double[] s) {
        double t0 = 0;
        double t1 = 1;
        for (int k = 0; k < 3; k++) {
            double a = s[k];
            double d = s[k + 3] - a;
            double lo = s[k + 6];
            double hi = s[k + 9];
            if (Math.abs(d) < 1e-12) {
                if (a < lo || a > hi) {
                    return false;
                }
                continue;
            }
            double ta = (lo - a) / d;
            double tb = (hi - a) / d;
            t0 = Math.max(t0, Math.min(ta, tb));
            t1 = Math.min(t1, Math.max(ta, tb));
            if (t0 > t1) {
                return false;
            }
        }
        return true;
    }
}
