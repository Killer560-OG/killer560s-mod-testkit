package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * ap-score-overshoot-1129 (killer560 11-30: "it just finished my run with 303 score again. why does it keep finishing so
 * far above 300 score?"). Pure score model, no world (AutopilotScore is in both jars, so this runs on legit too):
 * <ul>
 *   <li>1129-logic-autopilot-score-overshoot: his 11-29 21:49:37 F7 state (58 secrets, 40 found, bonus 9, speed 100, six
 *       useful secrets with the margin), Spider's route with 9 unfound and no crypt node. Walking the route a secret at a
 *       time, the route must stop the moment the S+ needs no more (6 taken), and the run's final score by Hypixel's formula
 *       (skill 100 + rooms 60 + floor(40 x found / 58) + speed 100 + bonus) must be 300-301. Origin had no stop: the route
 *       ran to its end, 9 taken, 302 here (303 in his run). A route with a crypt node the bonus still pays, Party, and a
 *       run whose secrets cannot reach S+ any more never stop; every F7/M7 floor from 40 to 70 secrets with bonus 0-10 and
 *       speed 95-100 stops at a final of 300 or 301 (the margin is one secret, under one point there).</li>
 * </ul>
 */
final class ScoreOvershoot1129Cases {
    private static final String S = "autosecret.AutopilotScore";

    private ScoreOvershoot1129Cases() {
    }

    private static Object state(String floor, int totalSecrets, int found, int bonus, int speed, int crypts, int deaths)
            throws Exception {
        Class<?>[] sig = new Class<?>[11];
        sig[0] = String.class;
        for (int i = 1; i < 11; i++) {
            sig[i] = int.class;
        }
        // rooms 33 of 33 done but blood: the calculator reads under 300 (274 in his run), so the 300 finish does not fire.
        return Mod.cls(S + "$State").getConstructor(sig).newInstance(floor, 33, 30, totalSecrets, found, bonus, deaths, 0,
                speed, 274, crypts);
    }

    private static boolean done(Object s, boolean party, int cryptNodes) {
        return (Boolean) Mod.staticCall(S, "routeDoneAtNeed", s, party, cryptNodes);
    }

    /** Hypixel's score with every room and puzzle done: skill 100 - deaths, explore 60 + secrets, speed, bonus. */
    private static int finalScore(int totalSecrets, int found, int bonus, int speed, int deaths, double req) {
        int secretScore = Math.min(40, (int) Math.floor(40.0 * found / (totalSecrets * req) + 1e-9));
        return 100 - deaths + 60 + secretScore + speed + bonus;
    }

    /** Secrets the route takes: one at a time from {@code found}, stopping when the model says the S+ needs no more. */
    private static int walk(String floor, int total, int found, int unfound, int bonus, int speed, int crypts, int cryptNodes,
                            boolean party, int deaths) throws Exception {
        int taken = 0;
        while (taken < unfound && !done(state(floor, total, found + taken, bonus, speed, crypts, deaths), party, cryptNodes)) {
            taken++;
        }
        return taken;
    }

    static void overshoot(LogicCase c) throws Exception {
        try {
            Mod.cls(S).getMethod("routeDoneAtNeed", Mod.cls(S + "$State"), boolean.class, int.class);
        } catch (NoSuchMethodException e) {
            c.check("a secret route stops at the S+ need", false, "no AutopilotScore.routeDoneAtNeed: the route runs to its"
                    + " end, 9 of Spider's 9 secrets taken for 6 useful, final " + finalScore(58, 49, 9, 100, 0, 1.0));
            return;
        }
        // His run was under 300 with no trap left out. Both are statics a sim Autopilot run earlier in the session leaves set.
        Mod.staticCall(S, "setSweep", false);
        Mod.staticCall(S, "setUndone", 0);
        int useful =(Integer) Mod.staticCall(S, "usefulSecrets", state("F7", 58, 40, 9, 100, 5, 0));
        c.eq("his state: useful secrets (45 needed + 1 margin - 40 found)", 6, useful);
        int taken = walk("F7", 58, 40, 9, 9, 100, 5, 0, false, 0);
        int fin = finalScore(58, 40 + taken, 9, 100, 0, 1.0);
        c.note("Spider: " + taken + " of 9 taken, final " + fin + " (origin: 9 taken, final " + finalScore(58, 49, 9, 100, 0, 1.0)
                + ")");
        c.eq("Spider stops at the need", 6, taken);
        c.check("final 300-301", fin >= 300 && fin <= 301, "final " + fin);
        // acscore-1202 (killer560 12-02: it finished at 305): a crypt is spare work once the need is met, so the route stops at
        // the need whatever its crypt nodes; the run sweeps the rest from 300 (crypts and secrets left count then).
        c.eq("a crypt node the bonus pays (3 of 5 blown) no longer keeps the route past the need", 6,
                walk("F7", 58, 40, 9, 9, 100, 3, 1, false, 0));
        c.eq("a crypt node with 5 blown pays nothing: stops at the need", 6, walk("F7", 58, 40, 9, 9, 100, 5, 1, false, 0));
        c.eq("Party never stops a route at the need", 9, walk("F7", 58, 40, 9, 9, 100, 5, 0, true, 0));
        // Bonus 0, speed 60: 40 + 40 of speed short - secrets alone cannot reach S+, every secret still counts.
        c.eq("S+ out of reach: the route runs on", 9, walk("F7", 58, 40, 9, 0, 60, 0, 0, false, 0));
        // A late death (2 points) raises the need: the same state needs 3 more secrets, the route takes them.
        int afterDeath = walk("F7", 58, 40, 9, 9, 100, 5, 0, false, 2);
        c.check("a death raises the need and the route takes it", afterDeath > 6 && finalScore(58, 40 + afterDeath, 9, 100, 2, 1.0)
                >= 300, afterDeath + " taken, final " + finalScore(58, 40 + afterDeath, 9, 100, 2, 1.0));
        int worst = 999;
        int best = 0;
        String worstAt = "";
        for (String floor : new String[]{"F7", "M7"}) {
            for (int total = 40; total <= 70; total++) {
                for (int bonus = 0; bonus <= 10; bonus++) {
                    for (int speed = 95; speed <= 100; speed++) {
                        if (40 - bonus + 100 - speed > 40) {
                            continue;   // S+ out of reach on secrets: covered above
                        }
                        int need = (int) Math.ceil(total * (40.0 - bonus + 100 - speed) / 40.0);
                        int start = Math.max(0, need - 8);
                        int t = walk(floor, total, start, total - start, bonus, speed, 5, 0, false, 0);
                        int f = finalScore(total, start + t, bonus, speed, 0, 1.0);
                        if (f < worst || f > best) {
                            worstAt = f < worst ? floor + " " + total + " secrets bonus " + bonus + " speed " + speed : worstAt;
                        }
                        worst = Math.min(worst, f);
                        best = Math.max(best, f);
                    }
                }
            }
        }
        c.check("F7/M7 sweep: never under 300", worst >= 300, "lowest " + worst + " at " + worstAt);
        c.check("F7/M7 sweep: never over 301", best <= 301, "highest " + best);
    }
}
