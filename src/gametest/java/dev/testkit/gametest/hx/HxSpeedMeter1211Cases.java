package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/** Speed Meter (speedmeter-1211): blocks per second from the player's own tick-to-tick movement, airtime, teleports ignored. */
final class HxSpeedMeter1211Cases {

    private static final String CFG = "speedmeter.SpeedMeterConfig";
    private static final String F = "speedmeter.SpeedMeterFeature";

    private HxSpeedMeter1211Cases() {
    }

    static void register(Session s) {
        s.test("1211-hx-speedmeter-walk", HxSpeedMeter1211Cases::walk);
        s.test("1211-hx-speedmeter-air-teleport", HxSpeedMeter1211Cases::airAndTeleport);
    }

    private static double speed(Session c) {
        return c.onClient(mc -> (Double) Mod.staticCall(F, "speed"));
    }

    private static int air(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(F, "airTicks"));
    }

    /** Standing reads zero; walking forward reads a real walking speed (about 4.3 blocks per second); off reads nothing new. */
    private static void walk(Session c) throws Exception {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "ShowGraph", true)) {
            c.ctx().waitTicks(10);
            double still = speed(c);
            c.check(still < 0.2, "standing still reads " + still);
            c.ctx().getInput().holdKey(o -> o.keyUp);
            double top = 0;
            for (int i = 0; i < 30; i++) {
                c.ctx().waitTick();
                top = Math.max(top, speed(c));
            }
            c.ctx().getInput().releaseKey(o -> o.keyUp);
            c.note("standing " + still + " b/s, walking forward up to " + top + " b/s");
            c.check(top > 3.0 && top < 8.0, "walking forward read " + top + " blocks per second");
        } finally {
            c.ctx().getInput().releaseKey(o -> o.keyUp);
        }
    }

    /** Off the ground counts up; a teleport of 30 blocks in one tick is not a speed. */
    private static void airAndTeleport(Session c) throws Exception {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "ShowAirtime", true)) {
            c.ctx().waitTicks(10);
            c.check(air(c) == 0, "airtime on the ground is " + air(c));
            c.ctx().getInput().holdKey(o -> o.keyJump);
            int top = 0;
            for (int i = 0; i < 20; i++) {
                c.ctx().waitTick();
                top = Math.max(top, air(c));
            }
            c.ctx().getInput().releaseKey(o -> o.keyJump);
            c.ctx().waitTicks(30);
            c.note("longest airtime while jumping: " + top + " ticks");
            c.check(top >= 3, "airtime while jumping peaked at " + top);
            double x0 = c.onClient(mc -> mc.player.getX());
            double[] at = c.onClient(mc -> new double[] {mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.2f %.2f %.2f", self(c), at[0] + 30, at[1], at[2]));
            double peak = 0;
            for (int i = 0; i < 6; i++) {
                c.ctx().waitTick();
                peak = Math.max(peak, speed(c));
            }
            double moved = c.onClient(mc -> mc.player.getX()) - x0;
            c.note("moved " + moved + " blocks, peak speed read " + peak);
            c.check(moved > 20, "the server teleport did not happen (moved " + moved + ")");
            c.check(peak < 60.0, "the teleport read as speed " + peak);
        }
    }
}
