package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * 1225-logic-mask-newrun (mod sweepbugs-maskreset-1225): a new run is another server, where both masks are ready however
 * recently they saved the player (his logs: Bonzo's Mask saved him again 52 s and the Spirit Mask 25 s after a save in the run
 * before). So Mort's opening line ends both cooldowns: for the HUD, for Auto Mask and for Mask Keybinds. The Phoenix pet's
 * goes on, nothing shows that it comes back sooner.
 */
final class MaskNewRun1225Cases {

    private static final String MF = "maskinvincibility.MaskInvincibilityFeature";
    private static final String MC = "maskinvincibility.MaskInvincibilityConfig";

    private MaskNewRun1225Cases() {
    }

    @SuppressWarnings("unchecked")
    static void newRun(LogicCase c) throws Exception {
        Map<Object, Integer> active = (Map<Object, Integer>) Mod.field(MF, "activeRemaining");
        Map<Object, Integer> cooldown = (Map<Object, Integer>) Mod.field(MF, "cooldownRemaining");
        Map<Object, Integer> activeWas = new HashMap<>(active);
        Map<Object, Integer> cooldownWas = new HashMap<>(cooldown);
        try (AutoCloseable on = Mod.with(MC, "Enabled", true);
             AutoCloseable title = Mod.with(MC, "ProcTitle", false);
             AutoCloseable sound = Mod.with(MC, "ProcSound", false);
             AutoCloseable party = Mod.with(MC, "AnnounceToParty", false);
             AutoCloseable swap = Mod.with(MC, "AutoSwapEnabled", false);
             AutoCloseable bonzo = Mod.with(MC, "ShowBonzo", true);
             AutoCloseable spirit = Mod.with(MC, "ShowSpirit", true)) {
            say("Your Bonzo's Mask saved your life!");
            say("Second Wind Activated! Your Spirit Mask saved your life!");
            say("Your Phoenix Pet saved you from certain death!");
            say("[NPC] Mort: Good luck.");
            for (String mask : new String[]{"BONZO", "SPIRIT", "PHOENIX"}) {
                c.eq(mask + " is on cooldown after its save", true, ask("onCooldown", mask));
            }
            say("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            for (String mask : new String[]{"BONZO", "SPIRIT"}) {
                c.eq(mask + " is ready in the new run", false, ask("onCooldown", mask));
                c.eq(mask + " may be picked by Auto Mask", false, ask("unusable", mask));
                c.eq(mask + " has no seconds left", 0, ask("cooldownSecondsLeft", mask));
            }
            c.eq("the Phoenix pet's cooldown goes on", true, ask("onCooldown", "PHOENIX"));
            say("Your Bonzo's Mask saved your life!");
            c.eq("a save in the new run starts it again", true, ask("onCooldown", "BONZO"));
        } finally {
            active.putAll(activeWas);
            cooldown.putAll(cooldownWas);
        }
    }

    private static void say(String line) { Mod.staticCall(MF, "onChatMessage", Component.literal(line)); }

    private static Object ask(String method, String mask) {
        return Mod.staticCall(MF, method, Mod.enumValue("maskinvincibility.MaskSwapper$Target", mask));
    }
}
