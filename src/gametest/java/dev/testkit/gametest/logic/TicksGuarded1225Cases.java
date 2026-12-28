package dev.testkit.gametest.logic;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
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
            Map.entry("ModBoot", "Chest Windows' tick, the start-up has its own guard"),
            Map.entry("ap3.Ap3Feature", "gives his held clicks back; switched off, it would hold them for good"),
            Map.entry("bazaaradvisor.BazaarAdvisorFeature", "still to be done, its lines are being changed"),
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

    /** The listener the mod registered: with a 95-perf case in the run, PerfProbe holds each one behind a proxy. */
    private static Object registered(Object handler) throws Exception {
        if (!Proxy.isProxyClass(handler.getClass())) {
            return handler;
        }
        InvocationHandler probe = Proxy.getInvocationHandler(handler);
        Field delegate = probe.getClass().getDeclaredField("delegate");
        delegate.setAccessible(true);
        return delegate.get(probe);
    }

    static void run(LogicCase c) throws Exception {
        int guarded = 0;
        Set<String> bare = new TreeSet<>();
        for (Object event : new Object[] {ClientTickEvents.START_CLIENT_TICK, ClientTickEvents.END_CLIENT_TICK}) {
            Field handlers = event.getClass().getDeclaredField("handlers");
            handlers.setAccessible(true);
            for (Object handler : (Object[]) handlers.get(event)) {
                String name = registered(handler).getClass().getName();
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
    }
}
