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
        c.check("defaults: popup on, Bers Only off", (Boolean) Mod.get(CFG, "isSolvedPopup") && !(Boolean) Mod.get(CFG, "isSolvedPopupBersOnly"), "a default is wrong");
        try (AutoCloseable off = Mod.with(CFG, "SolvedPopup", false)) {
            c.eq("popup off: silent on the pad", 0, feed(c, 63.5, 127, 35.5, null));
        }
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
        return chat(Minecraft.getInstance().player.getGameProfile().name(), x, z, overlay);
    }

    private static String chat(String who, double x, double z, boolean overlay) throws Exception {
        Minecraft mc = Minecraft.getInstance();
        Mod.staticCall("dungeonalerts.DungeonAlertsFeature", "showTitle", "sentinel", "", 0, 30, 5);
        mc.player.setPos(x, 127, z);
        mc.getConnection().handleSystemChat(new net.minecraft.network.protocol.game.ClientboundSystemChatPacket(
                net.minecraft.network.chat.Component.literal("§a" + who + "§a completed a device! §7(§c" + ++lineNo + "§7/7)"), overlay));
        return shown(mc);
    }

    /** vacuous-i4popup-chat: the line goes in as chat and the title is read off the HUD, not the mod's counter. */
    static void popupChat(LogicCase c) throws Exception {
        String me = Minecraft.getInstance().player.getGameProfile().name();
        // The logic world is singleplayer; the feature's server gate reads this cached flag while the server ip is unchanged (null).
        Mod.setField(FEATURE, "cachedHypixelOrSim", true);
        try {
            try (AutoCloseable off = Mod.with(CFG, "SolvedPopup", false)) {
                c.eq("popup off: the chat line leaves the HUD title alone", "sentinel|", chat(63.5, 35.5, false));
            }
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

    /** Hypixel's own title for a completion, sent right after the chat line: times 0/40/0, an empty title, the line as subtitle. */
    private static String hypixelTitle(String sub) {
        Minecraft mc = Minecraft.getInstance();
        new net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket(0, 40, 0).handle(mc.getConnection());
        new net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket(net.minecraft.network.chat.Component.literal("")).handle(mc.getConnection());
        new net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket(net.minecraft.network.chat.Component.literal(sub)).handle(mc.getConnection());
        return shown(mc);
    }

    /**
     * 1215-logic-i4-popup-title: with default settings and a class that is not Berserk the popup shows, Hypixel's empty
     * title after the chat line does not wipe it, and a finisher too far to be loaded counts in section 4 only.
     */
    static void popupTitle(LogicCase c) throws Exception {
        String me = Minecraft.getInstance().player.getGameProfile().name();
        String tracker = "leveraura.P3SectionTracker";
        Object section = Mod.field(tracker, "section");
        Mod.setField(FEATURE, "cachedHypixelOrSim", true);
        Mod.staticCall(OVERRIDES, "set", me, Mod.enumValue(CLS, "TANK"));
        try {
            c.check("defaults: popup on, Bers Only off", (Boolean) Mod.get(CFG, "isSolvedPopup") && !(Boolean) Mod.get(CFG, "isSolvedPopupBersOnly"), "a default is wrong");
            c.eq("default settings as Tank, own line on the pad: the HUD shows the title", "I4 Solved|" + me, chat(63.5, 35.5, false));
            String after = hypixelTitle(me + " completed a device! (1/7)");
            c.check("Hypixel's empty title after the line leaves the popup up", after.startsWith("I4 Solved|"), after);
            c.check("Hypixel's subtitle still lands under it", after.endsWith("completed a device! (1/7)"), after);
            Mod.setField("util.Alerts", "titleUntilMs", 0L);
            String wiped = hypixelTitle("later");
            c.check("an empty server title with no mod title up still replaces the title", wiped.startsWith("|"), wiped);

            Mod.setField(tracker, "section", 4);
            c.eq("a finisher who is not loaded, section 4: the popup shows", "I4 Solved|FarMate1215", chat("FarMate1215", 10.5, 100.5, false));
            c.eq("own line off the pad in section 4: title untouched", "sentinel|", chat(10.5, 100.5, false));
            Mod.setField(tracker, "section", 1);
            c.eq("a finisher who is not loaded, section 1: title untouched", "sentinel|", chat("FarMate1215", 63.5, 35.5, false));
        } finally {
            Mod.setField(tracker, "section", section);
            Mod.staticCall(OVERRIDES, "clear", me);
            Mod.setField(FEATURE, "cachedHypixelOrSim", false);
        }
    }
}
