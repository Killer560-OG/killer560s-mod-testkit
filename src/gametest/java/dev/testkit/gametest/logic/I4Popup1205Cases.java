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

    /** The title and subtitle on the HUD, formatting stripped. */
    private static String shown(Minecraft mc) {
        Object hud = dev.testkit.compat.McCompat.hud(mc);
        Object t = Mod.field(hud, "title"), sub = Mod.field(hud, "subtitle");
        return net.minecraft.ChatFormatting.stripFormatting((t == null ? "" : ((net.minecraft.network.chat.Component) t).getString())
                + "|" + (sub == null ? "" : ((net.minecraft.network.chat.Component) sub).getString()));
    }

    /** The device line as a received system chat packet (the real listener path) with the player at (x, z); returns what the HUD then shows. */
    /** Each line differs: the mod drops a line repeated within a moment as the second copy of one delivery. */
    private static int lineNo;

    private static String chat(double x, double z, boolean overlay) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "sentinel", "", 0, 30, 5);
        mc.player.setPos(x, 127, z);
        mc.getConnection().handleSystemChat(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                net.minecraft.network.chat.Component.literal("§a" + mc.player.getGameProfile().name() + "§a completed a device! §7(§c" + ++lineNo + "§7/7)"), overlay));
        return shown(mc);
    }

    /** vacuous-i4popup-chat: the line goes in as chat and the title is read off the HUD, not the mod's counter. */
    static void popupChat(LogicCase c) throws Exception {
        String me = Minecraft.getInstance().player.getGameProfile().name();
        // The logic world is singleplayer; the feature's server gate reads this cached flag while the server ip is unchanged (null).
        Mod.setField(FEATURE, "cachedHypixelOrSim", true);
        try {
            c.eq("popup off: the chat line leaves the HUD title alone", "sentinel|", chat(63.5, 35.5, false));
            try (AutoCloseable on = Mod.with(CFG, "SolvedPopup", true)) {
                int before = (Integer) Mod.staticCall(FEATURE, "solvedPopups");
                c.eq("popup on, chat line on the pad: the HUD shows the title", "I4 Solved|" + me, chat(63.5, 35.5, false));
                c.eq("the chat listener raised exactly one popup", 1, (Integer) Mod.staticCall(FEATURE, "solvedPopups") - before);
                c.eq("popup on, line off the pad: title untouched", "sentinel|", chat(10.5, 100.5, false));
                c.eq("popup on, the line as an action bar: title untouched", "sentinel|", chat(63.5, 35.5, true));
                Mod.setField(FEATURE, "cachedHypixelOrSim", false);
                c.eq("popup on, not a dungeon server: title untouched", "sentinel|", chat(63.5, 35.5, false));
            }
        } finally {
            Mod.setField(FEATURE, "cachedHypixelOrSim", false);
        }
    }
}
