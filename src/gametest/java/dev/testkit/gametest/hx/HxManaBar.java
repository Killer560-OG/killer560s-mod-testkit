package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.util.Locale;
import java.util.function.BooleanSupplier;

/** An action bar that runs out of mana and comes back every 40 ticks, for cases outside this package. */
public final class HxManaBar {

    private static boolean hooked;
    private static int t = -1;
    private static BooleanSupplier from;

    private HxManaBar() {
    }

    /** Client thread. Off also forgets the mana the bar said. */
    public static void run(boolean on) {
        t = on ? 0 : -1;
        from = null;
        if (on && !hooked) {
            hooked = true;
            ClientTickEvents.END_CLIENT_TICK.register(HxManaBar::tick);
        }
        if (!on) {
            Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading");
        }
    }

    /** Client thread. The mana lore of every warp sword in the hotbar. */
    public static void lore(Minecraft mc) {
        HxStray1125Cases.manaLore(mc);
    }

    /** Client thread. The bar says nothing before {@code when} holds, and runs out in that tick. */
    public static void runFrom(BooleanSupplier when) {
        run(true);
        from = when;
    }

    /** Out at 0, NOT ENOUGH MANA until 24 (a held warp goes after one second of it), a full figure from then on. */
    private static void tick(Minecraft mc) {
        if (t < 0 || mc.player == null || from != null && !from.getAsBoolean()) {
            return;
        }
        from = null;
        int at = t++ % 40;
        HxStray1125Cases.manaLore(mc);
        if (at == 0) {
            HxStray1125Cases.bar(mc, String.format(Locale.ROOT, HxStray1125Cases.FIGURE, "20"));
        }
        if (at < 24 && at % 8 == 0) {
            HxStray1125Cases.bar(mc, HxStray1125Cases.NOT_ENOUGH);
        } else if (at == 24) {
            HxStray1125Cases.bar(mc, String.format(Locale.ROOT, HxStray1125Cases.FIGURE, "9,000"));
        }
    }
}
