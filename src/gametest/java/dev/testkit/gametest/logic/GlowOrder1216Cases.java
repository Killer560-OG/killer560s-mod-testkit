package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;

import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * 1216-logic-glow-order (mod perffix-1216c): the vanilla glow outline our highlights force, asked through the real
 * {@code Minecraft.shouldEntityAppearGlowing} and {@code Entity.getTeamColor} hooks. Commission Mobs' hook
 * (MiningHooks) answers before Hide Glow Outlines, Hide Glow Outlines before Thorn ESP, and the outline color is Commission
 * Mobs' before Thorn's. The order the two separate mixin pairs had before they were merged into one; run in a throwaway world.
 */
final class GlowOrder1216Cases {

    private static final int MINING = 0x112233;
    private static final int THORN = 0x445566;

    private GlowOrder1216Cases() {
    }

    static void run(LogicCase c) {
        Minecraft mc = Minecraft.getInstance();
        ArmorStand stand = new ArmorStand(EntityTypes.ARMOR_STAND, mc.level);
        stand.setId(1216001); // never added to the level, so it has no id of its own
        Object cfg = Mod.staticCall("objecthider.ObjectHiderConfig", "getInstance");
        boolean enabled = (Boolean) Mod.call(cfg, "isObjectHiderEnabled");
        boolean noGlow = (Boolean) Mod.call(cfg, "getNoGlowRaw");
        Object shouldGlow = Mod.field("util.MiningHooks", "shouldGlow");
        Object glowColor = Mod.field("util.MiningHooks", "glowColor");
        Object thorn = Mod.field("thorn.ThornEspFeature", "glowTargets");
        try {
            Mod.call(cfg, "setObjectHiderEnabled", true);
            c.check("vanilla: no glow, white", !glows(mc, stand, false, false, false, false)
                    && stand.getTeamColor() == 0xFFFFFF, "color " + Integer.toHexString(stand.getTeamColor()));
            c.check("Commission Mobs glows, its color wins over Thorn's", glows(mc, stand, true, true, true, false)
                    && stand.getTeamColor() == MINING, "color " + Integer.toHexString(stand.getTeamColor()));
            c.check("Commission Mobs glows under Hide Glow Outlines", glows(mc, stand, true, true, true, true));
            c.check("Thorn alone glows in Thorn's color", glows(mc, stand, false, false, true, false)
                    && stand.getTeamColor() == THORN, "color " + Integer.toHexString(stand.getTeamColor()));
            c.check("Commission glow with no color: Thorn's color", glows(mc, stand, true, false, true, false)
                    && stand.getTeamColor() == THORN, "color " + Integer.toHexString(stand.getTeamColor()));
            c.check("Hide Glow Outlines hides Thorn's glow", !glows(mc, stand, false, false, true, true));
            c.check("Hide Glow Outlines alone: no glow", !glows(mc, stand, false, false, false, true));
        } finally {
            Mod.setField("util.MiningHooks", "shouldGlow", shouldGlow);
            Mod.setField("util.MiningHooks", "glowColor", glowColor);
            Mod.setField("thorn.ThornEspFeature", "glowTargets", thorn);
            Mod.call(cfg, "setObjectHiderEnabled", enabled);
            Mod.call(cfg, "setNoGlow", noGlow);
        }
    }

    private static boolean glows(Minecraft mc, ArmorStand stand, boolean mining, boolean miningColor, boolean thorn,
                                 boolean noGlow) {
        Predicate<Entity> p = e -> mining && e == stand;
        Function<Entity, Integer> f = e -> miningColor && e == stand ? MINING : null;
        Mod.setField("util.MiningHooks", "shouldGlow", p);
        Mod.setField("util.MiningHooks", "glowColor", f);
        Mod.setField("thorn.ThornEspFeature", "glowTargets", thorn ? Map.of(stand.getId(), THORN) : Map.of());
        Mod.call(Mod.staticCall("objecthider.ObjectHiderConfig", "getInstance"), "setNoGlow", noGlow);
        return mc.shouldEntityAppearGlowing(stand);
    }
}
