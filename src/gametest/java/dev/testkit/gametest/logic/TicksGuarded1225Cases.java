package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * 1225-logic-ticks-guarded: an error in a tick handler closes the game unless the handler sits behind the mod's own guard, so every
 * handler the mod has registered does, except the few below that cannot throw or catch their own.
 */
final class TicksGuarded1225Cases {

    /** Class that registers a bare handler, and why it may. */
    private static final Map<String, String> BARE = Map.ofEntries(
            Map.entry("ModBoot", "Chest Windows' tick, guarded with the rest of the start-up"),
            Map.entry("ap3.Ap3Feature", "gives his held clicks back; switched off, it would hold them for good"),
            Map.entry("bazaaradvisor.BazaarAdvisorFeature", "guarded with the rest of the Bazaar reads"),
            Map.entry("commandshortcuts.CommandShortcutsFeature", "catches its own"),
            Map.entry("livemap.autoclear.ClearExecutor", "counts ticks"),
            Map.entry("menuthemes.ThemeMusic", "catches its own"),
            Map.entry("roomsim.SimAbilities", "counts ticks"),
            Map.entry("smoothtp.SmoothTeleport", "counts ticks"),
            Map.entry("util.BeforeMove", "catches each queued send"),
            Map.entry("util.BootTimer", "says when the title screen came"),
            Map.entry("util.HotbarSelect", "notes that a tick runs"),
            Map.entry("util.TickAudit", "development tool"),
            Map.entry("zpew.ZeroPingEtherwarp", "catches its own"));

    private TicksGuarded1225Cases() {
    }

    static void run(LogicCase c) throws Exception {
        int guarded = 0;
        Set<String> bare = new TreeSet<>();
        for (Object event : new Object[] {ClientTickEvents.START_CLIENT_TICK, ClientTickEvents.END_CLIENT_TICK}) {
            Field handlers = event.getClass().getDeclaredField("handlers");
            handlers.setAccessible(true);
            for (Object handler : (Object[]) handlers.get(event)) {
                String name = handler.getClass().getName();
                int at = name.indexOf("$$Lambda");
                name = at < 0 ? name : name.substring(0, at);
                if (!name.startsWith("com.killer560.hub.")) {
                    continue;
                }
                name = name.substring("com.killer560.hub.".length());
                if (name.equals("util.FeatureGuard")) {
                    guarded++;
                } else if (!BARE.containsKey(name)) {
                    bare.add(name);
                }
            }
        }
        c.check("control: the mod's guarded tick handlers are seen: " + guarded, guarded > 100);
        c.check("no tick handler of the mod can close the game with an error; bare: " + bare, bare.isEmpty());

        ClientTickEvents.EndTick broken = (ClientTickEvents.EndTick) Mod.staticCall("util.FeatureGuard", "end", "testkit1225",
                (ClientTickEvents.EndTick) mc -> {
                    throw new IllegalStateException("planted by the testkit");
                });
        Minecraft mc = Minecraft.getInstance();
        for (int i = 0; i < 4; i++) {
            broken.onEndTick(mc);
        }
        c.check("a handler behind the guard that keeps throwing is switched off and the game goes on",
                Mod.guardDisabled().contains("testkit1225"));
        Mod.staticCall("util.FeatureGuard", "reset", "testkit1225");
    }
}
