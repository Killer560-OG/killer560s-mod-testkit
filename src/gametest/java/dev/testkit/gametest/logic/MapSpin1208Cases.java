package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/** Branch mapspin-1208: his own map marker turns with the frame-eased yaw, the short way round, never the 20 Hz tick yaw. */
final class MapSpin1208Cases {

    private MapSpin1208Cases() {
    }

    private static float lerp(float prev, float cur, float t) {
        return (Float) Mod.staticCall("livemap.MapPainter", "lerpYaw", prev, cur, t);
    }

    static void selfYaw(LogicCase c) {
        c.check("halfway between two tick yaws", Math.abs(lerp(10f, 30f, 0.5f) - 20f) < 1e-3, "" + lerp(10f, 30f, 0.5f));
        c.check("short way across the 180 seam", Math.abs(lerp(170f, -170f, 0.5f) - 180f) < 1e-3, "" + lerp(170f, -170f, 0.5f));
        c.check("partial 0 is the previous tick", lerp(40f, 90f, 0f) == 40f);
        c.check("partial 1 is the current tick", Math.abs(lerp(40f, 90f, 1f) - 90f) < 1e-3);
        Object yaw = Mod.staticCall("livemap.MapPainter", "selfYaw");
        c.check("selfYaw reads without a player", yaw instanceof Float);
    }
}
