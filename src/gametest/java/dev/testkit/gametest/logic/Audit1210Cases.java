package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * Mod ac-auditfix-1210. 1210-logic-actripreset: Auto Clear's failed-trip count was never cleared by a good trip, so
 * leftovers gave a wither door up after one failure. 1210-logic-apgiveup: Auto Secret left a route whose warp had no
 * landing look (or whose secret Secret Aura could not click) without recording it, so Autopilot kept going back.
 */
final class Audit1210Cases {

    private static final String AC = "autoclear.AutoClearFeature";
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String RE = "autoroutes.RouteExecutor";
    private static final String MEM = "autoroutes.RouteRunMemory";
    private static final String ROOM = "K560 Stuck 1210";

    private Audit1210Cases() {
    }

    static void tripReset(LogicCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skip("actripreset", "Auto Clear is cheat build only");
            return;
        }
        Object before = Mod.field(AC, "pathFailures");
        try {
            for (String f : new String[]{"quizTrip", "keyTrip", "keyRoomTrip", "roamTrip"}) {
                Mod.setField(AC, f, false);
            }
            Mod.setField(AC, "doorTarget", -1);
            Mod.setField(AC, "pathFailures", 3);
            Mod.setField(AC, "travelStarted", true);
            Mod.staticCall(AC, "tripEnded", null, false);
            int left = (Integer) Mod.field(AC, "pathFailures");
            c.check("a trip that ends well clears the failed trips (3 before)", left == 0, "still " + left);
        } finally {
            Mod.setField(AC, "pathFailures", before);
            Mod.setField(AC, "travelStarted", false);
        }
    }

    static void giveUp(LogicCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skip("apgiveup", "Autopilot is cheat build only");
            return;
        }
        ClassLoader l = Thread.currentThread().getContextClassLoader();
        Class<?> routeClass = Class.forName("com.killer560.hub.autoroutes.Route", true, l);
        Object route = routeClass.getConstructor(String.class).newInstance(ROOM);
        Class<?> typeClass = Class.forName("com.killer560.hub.autoroutes.RouteNode$Type", true, l);
        Object node = Class.forName("com.killer560.hub.autoroutes.RouteNode", true, l)
                .getConstructor(typeClass, double.class, double.class, double.class, float.class, float.class, int.class)
                .newInstance(Mod.enumValue("autoroutes.RouteNode$Type", "ETHERWARP"), 1.5, 70.0, 1.5, 0f, 0f, 0);
        @SuppressWarnings("unchecked")
        java.util.List<Object> nodes = (java.util.List<Object>) Mod.call(route, "nodes");
        nodes.add(node);
        Object phase = Mod.field(AS, "phase");
        Object target = Mod.field(AS, "target");
        try {
            Mod.setField(RE, "route", route);
            Mod.setField(RE, "activeNode", node);
            Mod.setField(RE, "running", true);
            Mod.setField(AS, "target", ROOM);
            Mod.setField(AS, "routeActions", Mod.staticCall(RE, "actionsBegun"));
            Mod.setField(AS, "routeIdleTicks", 0);
            Mod.setField(AS, "walkWaitTicks", 0);
            Mod.setField(RE, "warpAimHoldTicks", 61);
            c.check("the room is not given up before", !(Boolean) Mod.staticCall(MEM, "givenUpIn", ROOM));
            // A logic case sits on the title screen, which holds a route like any screen of his: none while it ticks.
            Runnable reopen = hideScreen();
            try {
                Mod.staticCall(AS, "tickRoute");
            } finally {
                reopen.run();
            }
            c.check("Auto Secret left the route (the warp had no landing look)", !(Boolean) Mod.field(RE, "running"),
                    "still running");
            c.check("it recorded the give-up, so no go-back returns to the room",
                    (Boolean) Mod.staticCall(MEM, "givenUpIn", ROOM), "givenUpIn is false");
            c.check("the sweep counts that node as given up",
                    (Integer) Mod.staticCall(MEM, "givenUpCount", route) == 1, "count is not 1");
        } finally {
            Mod.setField(RE, "running", false);
            Mod.setField(RE, "activeNode", null);
            Mod.setField(RE, "route", null);
            Mod.setField(AS, "target", target);
            Mod.setField(AS, "phase", phase);
            ((java.util.Set<?>) Mod.field(AS, "secreted")).remove(ROOM);
        }
    }

    /** Empties the client's screen field without opening anything ({@code setScreen(null)} with no world shows the title). */
    private static Runnable hideScreen() throws Exception {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        Object open = dev.testkit.compat.McCompat.screen(mc);
        for (Object holder : new Object[]{mc, mc.gui}) {
            for (Class<?> k = holder.getClass(); open != null && k != null; k = k.getSuperclass()) {
                for (java.lang.reflect.Field f : k.getDeclaredFields()) {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) || !net.minecraft.client.gui.screens.Screen.class.isAssignableFrom(f.getType())) {
                        continue;
                    }
                    f.setAccessible(true);
                    if (f.get(holder) == open) {
                        f.set(holder, null);
                        return () -> {
                            try {
                                f.set(holder, open);
                            } catch (IllegalAccessException e) {
                                throw new IllegalStateException(e);
                            }
                        };
                    }
                }
            }
        }
        if (open != null) {
            throw new AssertionError("no field holds the open screen " + open);
        }
        return () -> { };
    }
}
