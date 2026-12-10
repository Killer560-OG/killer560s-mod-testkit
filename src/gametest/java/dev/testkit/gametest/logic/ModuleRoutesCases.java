package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1210-modules-routes (mod ms1210-routes): Auto Routes and Auto Trap are one module (autoroutes), and the Dungeons
 * Autopilot requires it. The module's presence must agree with what it contributes (its two Dungeons cards, its activity
 * label, its sim slot), and what it handed to shared code must answer in a jar without it: the click-gap clock, the
 * warp landing ring, the rotation engine and the bug report.
 */
final class ModuleRoutesCases {

    static final String NAME = "1210-modules-routes";

    private ModuleRoutesCases() {
    }

    static void run(LogicCase c) {
        if (!Mod.has("util.ClickGap")) {
            c.note("SKIP: needs a jar from ms1210-routes on (no util.ClickGap)");
            return;
        }
        boolean cheat = (Boolean) Mod.field("BuildVariant", "CHEAT_FEATURES_ENABLED");
        boolean routes = installed("autoroutes");
        boolean clear = installed("autoclear");
        c.eq("Modules.installed(autoroutes) agrees with its class", Mod.has("autoroutes.AutoRoutesModule"), routes);
        c.eq("Auto Trap goes where Auto Routes goes", routes, Mod.has("autotrap.AutoTrap"));
        c.check("autoclear never without autoroutes (it requires it)", !clear || routes);
        List<String> dungeons = new ArrayList<>();
        for (Object t : (List<?>) Mod.staticCall("gui.tab.MenuCategories", "build")) {
            if (String.valueOf(Mod.field(t, "name")).equals("Dungeons")) {
                for (Object leaf : (List<?>) Mod.call(t, "subTabs")) {
                    dungeons.add(String.valueOf(Mod.field(leaf, "name")));
                }
            }
        }
        for (String card : List.of("Auto Routes", "Auto Trap")) {
            c.eq(card + " card iff the module is in a cheat jar", routes && cheat, dungeons.contains(card));
            c.check(card + " card is listed once", dungeons.stream().filter(card::equals).count() <= 1, dungeons.toString());
        }
        c.eq("Activities: the autoroutes label comes with the module", routes ? "Auto Routes" : "",
                Mod.staticCall("modules.Activities", "label", "autoroutes"));
        c.eq("Activities: autoroutes not running at the title screen", false,
                Mod.staticCall("modules.Activities", "isRunning", "autoroutes"));
        String slot = Mod.field("dungeon.SimHost", "routeNodes").getClass().getName();
        c.eq("SimHost.routeNodes set by the module iff it is in the jar (" + slot + ")", routes,
                slot.startsWith("com.killer560.hub.autoroutes.AutoRoutesModule"));
        int wire = (Integer) Mod.staticCall("util.ClickGap", "tickEndsSent");
        c.check("the click-gap clock answers (" + wire + ")", wire >= 0);
        int retry = (Integer) Mod.staticCall("livemap.autoclear.WarpPace", "refusedRetryTicks");
        c.check("the warp landing ring answers (" + retry + " ticks)", retry >= 10);
        c.eq("the rotation engine is in the jar without a turn running", false,
                Mod.staticCall("autoroutes.RouteRotation", "isActive"));
        c.note("autoroutes " + routes + ", autoclear " + clear + ", cheat " + cheat + ", Dungeons cards " + dungeons.size());
    }

    private static boolean installed(String id) {
        return (Boolean) Mod.staticCall("modules.Modules", "installed", id);
    }
}
