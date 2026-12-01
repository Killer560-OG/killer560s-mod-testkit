package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;

/**
 * 1130-logic-shotcd-auto (shotcd-auto-1130; killer560 2026-11-30: "There shouldn't be a blaze shot cooldown. It should
 * just auto-detect how long I can go between shots based off of my current attack speed."): the Blaze, Beams and Ice Path
 * shot interval is the shortbow cooldown {@code ceil(base / (1 + AS/100))} (base 10, Spirit Shortbow 15;
 * hypixelskyblock.minecraft.wiki/w/Attack_Speed) at the Attack Speed the tab list shows, and the Shoot cooldown setting is
 * gone. Two Attack Speed values read off tab lines give two intervals; the gate never opens early. On a jar before the
 * change the setting getter exists and {@code shotTicks} does not.
 */
final class ShotCd1130Cases {

    private static final String AC = "util.AttackCooldown";

    private ShotCd1130Cases() {
    }

    static void shotCd(LogicCase c) throws Exception {
        boolean gone = false;
        try {
            Class.forName("com.killer560.hub.autopuzzles.AutoPuzzlesConfig").getMethod("getShootCooldownMs");
        } catch (NoSuchMethodException e) {
            gone = true;
        }
        c.check("the Shoot cooldown setting is gone", gone, "AutoPuzzlesConfig.getShootCooldownMs still exists");
        int low = (Integer) Mod.staticCall(AC, "parseTabLine", "Attack Speed: ⚔" + 45);
        int cap = (Integer) Mod.staticCall(AC, "parseTabLine", "Attack Speed: ⚔" + 100);
        c.eq("tab line 45", 45, low);
        c.eq("tab line 100", 100, cap);
        c.eq("interval at Attack Speed 45", 7, Mod.staticCall(AC, "shotTicks", low, false));
        c.eq("interval at Attack Speed 100", 5, Mod.staticCall(AC, "shotTicks", cap, false));
        c.eq("interval at Attack Speed 0", 10, Mod.staticCall(AC, "shotTicks", 0, false));
        c.eq("interval at Attack Speed 66", 7, Mod.staticCall(AC, "shotTicks", 66, false));
        c.eq("interval at Attack Speed 67", 6, Mod.staticCall(AC, "shotTicks", 67, false));
        c.eq("Spirit Shortbow at 100", 8, Mod.staticCall(AC, "shotTicks", 100, true));
        c.eq("Spirit Shortbow at 0", 15, Mod.staticCall(AC, "shotTicks", 0, true));
        // Earlier cases in this client (a smoke run before this one) may have left a tab reading or a learned back-off: clear both.
        for (String fld : new String[]{"backoff", "remembered"}) {
            java.lang.reflect.Field ff = Class.forName("com.killer560.hub." + AC).getDeclaredField(fld);
            ff.setAccessible(true);
            ff.setInt(null, "backoff".equals(fld) ? 0 : -1);
        }
        // The live gate, with no stat widget in this world: taken as the cap, 5 ticks = 250 ms.
        Minecraft mc = Minecraft.getInstance();
        c.eq("gate shut 200 ms after a shot", false, Mod.staticCall(AC, "shotReady", mc, 200L));
        c.eq("gate open 250 ms after a shot", true, Mod.staticCall(AC, "shotReady", mc, 250L));
        c.eq("gate open long after a shot", true, Mod.staticCall(AC, "shotReady", mc, 50_000L));
    }
}
