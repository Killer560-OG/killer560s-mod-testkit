package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.set;

/**
 * mod ap3-s2ee3-1027. killer560, 2026-10-27: "if I have a blink charge blink release, and a run node all in the same block
 * the second I step onto it I should be frozen till blink is charged then the tick it is charged it should release while
 * holding the run."
 * <p>
 * A Blink Charge (20, momentum kept), a Blink Release (all) and a Run along the lane share one 2x2 box 5 blocks into the
 * lane; a Stop 22 blocks on ends the route. The lead-in is the lane's run (sprinting). Every movement tick is recorded
 * (Ap3ShotSteer1027Cases' recorder: real ticks, shot ticks, physics-paused ticks). Each case adds the three nodes in a
 * different order (all six), since the order he placed them in must not matter.
 * <ul>
 *   <li>Frozen at once: the first paused tick is the tick he is first inside the box, or the one after (the box is
 *       seen at END; the charge pauses from the next tick); no position change across the paused ticks.</li>
 *   <li>20 paused ticks, then the very next recorded tick is a shot tick: no idle tick between full and release.</li>
 *   <li>The release fires along the Run: its log line says "along the run" at the Run's yaw, and every shot tick moves
 *       him at least 0.2 blocks along +x (the run's keys, not a standing release).</li>
 *   <li>GrimAC clean (Session.test), and the server has him where the client does, with the server's own distance from
 *       the box to the end over 4 blocks.</li>
 * </ul>
 */
final class Ap3BlinkCombo1027Cases {

    private Ap3BlinkCombo1027Cases() {
    }

    private static final String[][] ORDERS = {
            {"C", "R", "N"}, {"C", "N", "R"}, {"R", "C", "N"}, {"R", "N", "C"}, {"N", "C", "R"}, {"N", "R", "C"}};

    static void register(Session s) {
        for (String[] o : ORDERS) {
            String name = "1027-ap3-blink-combo-" + String.join("", o).toLowerCase(Locale.ROOT);
            s.test(name, c -> combo(c, o));
        }
        s.test("1204-ap3-charge-term-leave", Ap3BlinkCombo1027Cases::chargeTermLeave);
    }

    private static void combo(Session c, String[] order) {
        ClientGameTestContext ctx = c.ctx();
        c.server().command("attribute @p minecraft:movement_speed base set 0.10");
        double z = Ap3RuntimeTests.lane();
        boolean gate = Ap3ShotSteer1027Cases.blinkOn(ctx);
        long mark = LogTap.mark();
        double bx = LANE_X0 + 8.0; // the box: x 7..9
        try {
            List<Object> nodes = new ArrayList<>();
            for (String k : order) {
                switch (k) {
                    case "C" -> {
                        Object charge = node("BLINK_CHARGE", bx, z, 0f, 0f, 2.0, 2.0);
                        set(charge, "blinkTicks", 20);
                        nodes.add(charge);
                    }
                    case "R" -> nodes.add(node("BLINK_RELEASE", bx, z, 0f, 0f, 2.0, 2.0));
                    default -> nodes.add(node("RUN", bx, z, -90f, 0f, 2.0, 2.0));
                }
            }
            nodes.add(node("STOP", LANE_X0 + 30.5, z, 0f, 0f, 2.0, 2.0));
            String name = BlinkTests.playerName(ctx);
            List<Ap3ShotSteer1027Cases.Pt> pts = Ap3ShotSteer1027Cases.runLane(c, z, Ap3RuntimeTests.runNode(z), nodes, 260);
            Ap3ShotSteer1027Cases.note(c, "order " + String.join(",", order) + " (F paused, S shot)", pts, z);
            for (String l : Ap3ShotSteer1027Cases.logSince(mark, "blinkrelease #")) {
                c.note("  " + l);
            }
            for (String l : Ap3ShotSteer1027Cases.logSince(mark, "blinkcharge #")) {
                c.note("  " + l);
            }
            int enter = -1;
            int firstF = -1;
            int lastF = -1;
            int frozen = 0;
            for (int i = 0; i < pts.size(); i++) {
                Ap3ShotSteer1027Cases.Pt p = pts.get(i);
                if (enter < 0 && !p.shot() && p.x() >= bx - 1.0 && Math.abs(p.z() - z) <= 1.0) {
                    enter = i;
                }
                if (p.frozen()) {
                    frozen++;
                    if (firstF < 0) {
                        firstF = i;
                    }
                    lastF = i;
                }
            }
            c.note(String.format(Locale.ROOT, "first tick inside the box %d, paused ticks %d (%d..%d)", enter, frozen, firstF, lastF));
            c.check(enter >= 0 && firstF >= 0, "he never entered the box, or never paused");
            c.check(firstF - enter <= 1, "the charge paused him " + (firstF - enter) + " tick(s) after he was in the box");
            c.check(frozen == 20 && lastF - firstF == 19, "expected 20 paused ticks in a row, got " + frozen + " over "
                    + (lastF - firstF + 1));
            double drift = 0;
            for (int i = firstF; i <= lastF; i++) {
                Ap3ShotSteer1027Cases.Pt p = pts.get(i);
                Ap3ShotSteer1027Cases.Pt a = pts.get(firstF);
                drift = Math.max(drift, Math.hypot(p.x() - a.x(), p.z() - a.z()));
            }
            c.check(drift < 1e-6, String.format(Locale.ROOT, "he drifted %.4f while paused", drift));
            c.check(lastF + 1 < pts.size() && pts.get(lastF + 1).shot(), "the tick after the bank was full was not a shot tick");
            int shots = 0;
            double minStep = Double.MAX_VALUE;
            Ap3ShotSteer1027Cases.Pt prev = pts.get(lastF);
            for (int i = lastF + 1; i < pts.size() && pts.get(i).shot(); i++) {
                Ap3ShotSteer1027Cases.Pt p = pts.get(i);
                minStep = Math.min(minStep, p.x() - prev.x());
                prev = p;
                shots++;
            }
            c.note(String.format(Locale.ROOT, "shot ticks right after the charge %d, smallest +x step %.4f", shots, minStep));
            c.check(shots >= 10, "the shot after the charge ran only " + shots + " tick(s)");
            c.check(minStep >= 0.2, String.format(Locale.ROOT, "a shot tick moved only %.4f along the run", minStep));
            List<String> rel = Ap3ShotSteer1027Cases.logSince(mark, "blinkrelease #");
            c.check(!rel.isEmpty() && rel.get(0).contains("along the run at yaw -90.0"), "the release did not fire along the Run");
            Ap3ShotSteer1027Cases.serverAgrees(c);
            double[] sp = BlinkTests.serverPos(c.server(), ctx, name);
            c.note(String.format(Locale.ROOT, "server: from the box (x %.2f) to x %.3f", pts.get(firstF).x(), sp[0]));
            c.check(sp[0] - pts.get(firstF).x() > 4.0, "the server did not see him carried on by the shot");
        } finally {
            Ap3ShotSteer1027Cases.blinkOff(ctx, gate);
        }
    }

    /**
     * 1204-ap3-charge-term-leave (s4midair-1204, his 26.3 12:17 PM: "I just randomly started charging midair"): a Blink Charge
     * behind a Terminal in the same box starts banking under the terminal (no completion line ever comes here). He walks on
     * out of the box onto a Stop: the terminal is dropped, and the charge begun under it must end there. Origin: the queued
     * charge node began outside its box and banked 20 ticks wherever he stood.
     */
    private static void chargeTermLeave(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: AP3 Blink is cheat-only");
            return;
        }
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        boolean gate = Ap3ShotSteer1027Cases.blinkOn(ctx);
        long mark = LogTap.mark();
        double bx = LANE_X0 + 8.0;
        try {
            Object term = node("TERMINAL", bx, z, 0f, 0f, 2.0, 2.0);
            Object charge = node("BLINK_CHARGE", bx, z, 0f, 0f, 2.0, 2.0);
            set(charge, "blinkTicks", 20);
            Object stop = node("STOP", bx + 6.0, z, 0f, 0f, 2.0, 2.0);
            Ap3RuntimeTests.walkIntoRun(c, z, Ap3RuntimeTests.runNode(z), term, charge, stop);
            c.waitUntil("the charge to start under the terminal", mc -> !Ap3ShotSteer1027Cases.logSince(mark,
                    "charge started under terminal").isEmpty(), 80);
            // The server moves him out (his lava bounce); a held key would be "you moved" and stop AP3 outright.
            c.server().command(String.format(Locale.ROOT, "execute as @p at @s run tp @s %.1f ~ ~", bx + 6.0));
            c.waitUntil("the server move to land", mc -> mc.player.getX() > bx + 5.3, 60);
            c.check(onClient(ctx, mc -> mc.player.getX()) > bx + 5.3, "the push did not carry him onto the Stop beyond the box");
            ctx.waitTicks(30);
            boolean active = onClient(ctx, mc -> (Boolean) Mod.staticCall("blink.BlinkCharge", "isActive"));
            List<String> late = Ap3ShotSteer1027Cases.logSince(mark, "blinkcharge #");
            late.forEach(l -> c.note("  " + l));
            long starts = late.stream().filter(l -> l.contains("charge started - banking")).count();
            c.check(late.stream().anyMatch(l -> l.contains("charge started under terminal")), "the charge never started under the terminal");
            c.check(starts == 0, "the charge node began a charge of its own after he left its box (" + starts + ")");
            c.check(!active, "a charge is still banking after he left the box");
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
            Ap3ShotSteer1027Cases.blinkOff(ctx, gate);
        }
    }
}
