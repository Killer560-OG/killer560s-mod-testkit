package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.Random;

/**
 * autopilot-pauses-1130 (killer560 11-30: "it does not have to open blood room last it can do it at any point during the
 * clear whatever is most optimal"). Pure planner math, no world:
 * <ul>
 *   <li>1130-logic-ap-bloodany: {@code AutopilotPlanner.bloodOpenAt(steps, detour, watcher)} picks where on the tour the
 *       blood door goes. The run ends when both the clear and the Watcher's ~56 s of mobs are done, so the door opened with
 *       70 s of clear left and the same trip as at the end goes NOW (56 s saved); a door far from here but on the way two
 *       steps later goes there; a door that costs more trip than the overlap saves stays at the end (-1); a door that cannot
 *       be reached now never goes now. 2,000 random tours: the pick is always the place with the earliest finish by a
 *       brute-force simulation of the run (clear time + trip + whatever of the Watcher is still running at the end).
 *       Origin had no such method: blood was always the last step (Autopilot.finish).</li>
 * </ul>
 */
final class BloodAny1130Cases {
    private static final String P = "autosecret.AutopilotPlanner";

    private BloodAny1130Cases() {
    }

    private static int at(double[] steps, double[] detour, double watcher) {
        return (Integer) Mod.staticCall(P, "bloodOpenAt", steps, detour, watcher);
    }

    /** The run's end with the blood door before step {@code i} ({@code steps.length} = at the end). */
    private static double finish(double[] steps, double[] detour, double watcher, int i) {
        double clear = 0;
        double before = 0;
        for (int k = 0; k < steps.length; k++) {
            clear += steps[k];
            if (k < i) {
                before += steps[k];
            }
        }
        double open = before + detour[i];
        double end = clear + detour[i];
        return Math.max(end, open + watcher);
    }

    static void bloodAny(LogicCase c) throws Exception {
        try {
            Mod.cls(P).getMethod("bloodOpenAt", double[].class, double[].class, double.class);
        } catch (NoSuchMethodException e) {
            c.check("the planner can place the blood door anywhere on the tour", false,
                    "no AutopilotPlanner.bloodOpenAt: the blood door is always the last step");
            return;
        }
        double w = 56;
        c.eq("70 s of clear left, same trip now as at the end: open it now", 0,
                at(new double[]{20, 15, 25, 10}, new double[]{3, 3, 3, 3, 3}, w));
        c.eq("far now, on the way after the first step: open it there", 1,
                at(new double[]{20, 15, 25, 10}, new double[]{20, 2, 9, 9, 2}, w));
        c.eq("5 s of clear left and 10 s more trip than at the end: keep it last", -1,
                at(new double[]{5}, new double[]{10, 0}, w));
        c.eq("unreachable now: never now", 1,
                at(new double[]{30, 30}, new double[]{Double.NaN, 1, 1}, w));
        c.eq("end unreachable: priced against no trip", 0,
                at(new double[]{30, 30}, new double[]{4, 6, Double.NaN}, w));
        Random rnd = new Random(1130);
        int bad = 0;
        String first = null;
        for (int t = 0; t < 2000; t++) {
            int n = 1 + rnd.nextInt(8);
            double[] steps = new double[n];
            double[] detour = new double[n + 1];
            for (int k = 0; k < n; k++) {
                steps[k] = 2 + rnd.nextDouble() * 30;
            }
            for (int k = 0; k <= n; k++) {
                detour[k] = rnd.nextInt(10) == 0 && k < n ? Double.NaN : rnd.nextDouble() * 25;
            }
            int pick = at(steps, detour, w);
            double last = finish(steps, detour, w, n);
            double best = last;
            for (int k = 0; k < n; k++) {
                if (!Double.isNaN(detour[k])) {
                    best = Math.min(best, finish(steps, detour, w, k));
                }
            }
            double got = pick < 0 ? last : finish(steps, detour, w, pick);
            if (got > best + 1e-6 || pick >= 0 && got >= last - 1e-9) {
                bad++;
                if (first == null) {
                    first = "tour " + java.util.Arrays.toString(steps) + " detour " + java.util.Arrays.toString(detour)
                            + ": pick " + pick + " ends " + got + ", best " + best + ", last " + last;
                }
            }
        }
        c.check("2,000 random tours: the pick is the earliest finish", bad == 0, bad + " wrong, first: " + first);
        c.note("bloodOpenAt matched the brute-force finish on 2,000 random tours");
    }
}
