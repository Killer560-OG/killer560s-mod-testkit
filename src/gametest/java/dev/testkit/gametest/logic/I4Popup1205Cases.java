package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;

/** 1205-logic-i4-popup: the I4 Solved Popup fires for a device line from the i4 pad, only when on, and with Bers Only only as Berserker. */
final class I4Popup1205Cases {

    private static final String CFG = "i4sensors.I4SensorsConfig";
    private static final String FEATURE = "i4sensors.I4SensorsFeature";
    private static final String CLS = "dungeonclass.DungeonClass";
    private static final String OVERRIDES = "dungeonclass.ClassOverrides";

    private I4Popup1205Cases() {
    }

    /** Puts the player at (x, y, z) client-side, feeds the line in the same tick, returns the popups it raised. */
    private static int feed(LogicCase c, double x, double y, double z, String name) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        int before = (Integer) Mod.staticCall(FEATURE, "solvedPopups");
        mc.player.setPos(x, y, z);
        String who = name != null ? name : mc.player.getGameProfile().name();
        Mod.staticCall(FEATURE, "onDeviceLine", mc, who + " completed a device! (3/7)");
        return (Integer) Mod.staticCall(FEATURE, "solvedPopups") - before;
    }

    static void popup(LogicCase c) throws Exception {
        String[] me = {Minecraft.getInstance().player.getGameProfile().name()};
        c.check("defaults: popup and Bers Only off", !(Boolean) Mod.get(CFG, "isSolvedPopup") && !(Boolean) Mod.get(CFG, "isSolvedPopupBersOnly"), "a default is on");
        c.eq("popup off: silent on the pad", 0, feed(c, 63.5, 127, 35.5, null));
        try (AutoCloseable on = Mod.with(CFG, "SolvedPopup", true)) {
            c.eq("popup on, own line on the pad: fires", 1, feed(c, 63.5, 127, 35.5, null));
            c.eq("popup on, line off the pad (another device): silent", 0, feed(c, 10.5, 127, 100.5, null));
            c.eq("popup on, unknown player: silent", 0, feed(c, 63.5, 127, 35.5, "NoSuchPlayerXyz"));
            try (AutoCloseable b = Mod.with(CFG, "SolvedPopupBersOnly", true)) {
                Mod.staticCall(OVERRIDES, "set", me[0], Mod.enumValue(CLS, "TANK"));
                c.eq("Bers Only as Tank: silent", 0, feed(c, 63.5, 127, 35.5, null));
                Mod.staticCall(OVERRIDES, "set", me[0], Mod.enumValue(CLS, "BERSERKER"));
                c.eq("Bers Only as Berserker: fires", 1, feed(c, 63.5, 127, 35.5, null));
            } finally {
                Mod.staticCall(OVERRIDES, "clear", me[0]);
            }
        }
    }
}
