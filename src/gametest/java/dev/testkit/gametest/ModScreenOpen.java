package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;

/**
 * automation-in-mod-screens-1126 (killer560, 2026-11-26: "make sure that everything related to automation keeps working
 * in our custom menus ... for every single feature"): opens one of the mod's own client-only screens over the world, as
 * his keys open them, so a case can assert that automation keeps acting under it. Client thread only.
 */
public final class ModScreenOpen {

    public enum Which { MAP, MENU }

    private ModScreenOpen() {
    }

    public static Screen open(Minecraft mc, Which which) {
        try {
            Screen s = which == Which.MAP
                    ? (Screen) Mod.cls("livemap.InteractiveMapScreen").getConstructor(boolean.class).newInstance(true)
                    : (Screen) Mod.cls("gui.ModScreen").getConstructor(Screen.class).newInstance((Object) null);
            McCompat.setScreen(mc, s);
            return s;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** The open screen's simple class name, or "none". */
    public static String shown(Minecraft mc) {
        Screen s = McCompat.screen(mc);
        return s == null ? "none" : s.getClass().getSimpleName();
    }

    /** True when the open screen is still the one {@link #open} put up. */
    public static boolean stillOpen(Minecraft mc, Which which) {
        String n = shown(mc);
        return which == Which.MAP ? n.equals("InteractiveMapScreen") : n.equals("ModScreen");
    }
}
