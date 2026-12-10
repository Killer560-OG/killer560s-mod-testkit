package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch doorkeys-tracer-1209 (killer560, 2026-12-09: "do not have a tracer color option for door keys it should just be
 * the same as the sphere color"). 1209-doorkeys-tracer-color: for a Wither Key and a Blood Key, each with its own circle color
 * set, the last frame's tracer color equals its sphere color, the tracer is drawn, and the config has no tracer color option.
 */
final class HxDoorKeyTracer1209Cases {

    private static final String KEYS = "doorkeys.DoorKeysConfig";
    private static final String FEATURE = "doorkeys.DoorKeysFeature";
    private static final double CX = -300.5, CY = 150.0, CZ = -300.5;

    private HxDoorKeyTracer1209Cases() {
    }

    static void register(Session s) {
        s.test("1209-doorkeys-tracer-color", HxDoorKeyTracer1209Cases::body);
    }

    private static void body(Session c) throws Exception {
        c.check(Mod.cfg(KEYS).getClass().getMethods().length > 0
                        && java.util.Arrays.stream(Mod.cfg(KEYS).getClass().getMethods()).noneMatch(m -> m.getName().toLowerCase().contains("tracercolor")),
                "Door Keys still has a tracer color option");
        c.server().command("forceload add -320 -320 -280 -280");
        c.server().command("gamemode creative @p");
        c.server().command("attribute @p minecraft:gravity base set 0");
        c.server().command("tp @p " + CX + " " + (CY - 1.62) + " " + (CZ - 4) + " 0 0");
        c.ctx().runOnClient(mc -> mc.player.getAbilities().flying = true);
        c.ctx().waitTicks(60);
        run(c, () -> Mod.setField("secrets.DungeonState", "bossPhaseActive", false));
        int[] colors = {0xCC2244EE, 0xAAEE8822};
        String[] names = {"Wither Key", "Blood Key"};
        try (Settings set = new Settings(c).with(KEYS, "Enabled", true).with(KEYS, "HighlightBlood", true)
                .with(KEYS, "HighlightWither", true).with(KEYS, "ShowTracer", true).with(KEYS, "ThroughWalls", false)
                .with(KEYS, "RangeStyle", 1)
                .custom(() -> Mod.staticCall("secrets.DungeonState", "setRoomSim", true),
                        () -> Mod.staticCall("secrets.DungeonState", "setRoomSim", false))) {
            for (int i = 0; i < 2; i++) {
                final boolean blood = i == 1;
                final int argb = colors[i];
                run(c, () -> Mod.call(Mod.cfg(KEYS), "setCircleColor", blood, argb));
                c.server().command("kill @e[tag=ktrace]");
                c.server().command("summon armor_stand " + CX + " " + CY + " " + CZ
                        + " {Tags:[\"ktrace\"],NoGravity:1b,Invisible:1b,CustomNameVisible:0b,CustomName:\"" + names[i] + "\"}");
                c.ctx().waitTicks(10);
                float[] want = {((argb >> 16) & 0xFF) / 255f, ((argb >> 8) & 0xFF) / 255f, (argb & 0xFF) / 255f, ((argb >>> 24) & 0xFF) / 255f};
                c.waitUntil(names[i] + " frame drawn in its own color", mc -> {
                    float[][] f = (float[][]) Mod.staticCall(FEATURE, "lastColors");
                    return f != null && Math.abs(f[0][0] - want[0]) < 0.01f && Math.abs(f[0][2] - want[2]) < 0.01f;
                }, 200);
                float[][] f = c.onClient(mc -> (float[][]) Mod.staticCall(FEATURE, "lastColors"));
                c.note(names[i] + ": sphere " + java.util.Arrays.toString(f[0]) + ", tracer " + java.util.Arrays.toString(f[1]));
                c.check(java.util.Arrays.equals(f[0], f[1]), names[i] + " tracer color " + java.util.Arrays.toString(f[1])
                        + " is not its sphere color " + java.util.Arrays.toString(f[0]));
            }
        } finally {
            c.server().command("kill @e[tag=ktrace]");
            run(c, () -> Mod.call(Mod.cfg(KEYS), "resetColors"));
        }
    }
}
