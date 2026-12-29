package dev.testkit.gametest;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1227-sim-trap-switches (trap-settings-1227): one switch per trap room. With a trap's switch off Auto Trap leaves it alone
 * (no path, the start-node warp is refused, nothing runs, the other trap unaffected). With it on the built-in path plays
 * over his own saved route, the warp lands and node #1 begins, and neither /ar delete nor /ar add changes anything there.
 */
public class SimTrapSwitches1227Tests implements FabricClientGameTest {

    static final String NAME = "1227-sim-trap-switches";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String RECORDER = "com.killer560.hub.autoroutes.RouteRecorder";
    private static final String EXECUTOR = "com.killer560.hub.autoroutes.RouteExecutor";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", 180, SimTrapSwitches1227Tests::body);
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", 0, SimTrapSwitches1227Tests::body);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> {
                for (String trap : new String[]{"New Trap", "Old Trap"}) {
                    ModUnderTest.call(store(), "remove", new Class<?>[]{String.class}, new Object[]{trap});
                    switchRoom(trap, true);
                }
            });
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static Object store() {
        return ModUnderTest.staticCall(STORE, "getInstance");
    }

    private static void switchRoom(String trap, boolean on) {
        ModUnderTest.staticCall(AUTO_TRAP, "setRoomOn", new Class<?>[]{String.class, boolean.class}, new Object[]{trap, on});
    }

    private static Object builtIn(String trap) {
        return ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{trap});
    }

    private static Object played(String trap) {
        return ModUnderTest.call(store(), "forRoom", new Class<?>[]{String.class}, new Object[]{trap});
    }

    private static int nodes(Object route) {
        return route == null ? 0 : ((List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{})).size();
    }

    private static boolean warp(String trap) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        return (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                new Class<?>[]{layout.getClass(), int.class},
                new Object[]{layout, SimTrapRoutes1121Tests.roomNamed(layout, trap)});
    }

    static void body(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag, String north) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        for (int i = 0; i < 300 && !north.equals(SimTrapRoutes1121Tests.liveRoomName(ctx)); i++) {
            ctx.waitTicks(1);
        }
        for (int i = 0; i < 300 && ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(
                ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        String other = trap.equals("New Trap") ? "Old Trap" : "New Trap";

        // ---- switch off: left alone --------------------------------------------------------------------------------
        String off = ctx.computeOnClient(mc -> {
            switchRoom(trap, false);
            return "path " + (builtIn(trap) != null) + ", played " + (played(trap) != null) + ", warp " + warp(trap)
                    + ", other " + (builtIn(other) != null);
        });
        ctx.waitTicks(40);
        boolean busy = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isRunning"));
        System.out.println("[" + NAME + "] " + tag + " off: " + off + ", busy " + busy);
        if (!off.equals("path false, played false, warp false, other true") || busy) {
            failures.add(tag + ": " + trap + " off should be left alone, got " + off + ", busy " + busy);
        }

        // ---- switch on, with his own route saved: the built-in path plays -------------------------------------------
        String over = ctx.computeOnClient(mc -> {
            switchRoom(trap, true);
            Object path = builtIn(trap);
            if (path == null) {
                return "no built-in path";
            }
            JsonObject json = (JsonObject) ModUnderTest.staticCall(STORE, "routeToJson", new Class<?>[]{path.getClass()},
                    new Object[]{path});
            json.getAsJsonArray("nodes").remove(json.getAsJsonArray("nodes").size() - 1);
            Object own = ModUnderTest.staticCall(STORE, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                    new Object[]{trap, json});
            ModUnderTest.call(store(), "put", new Class<?>[]{path.getClass()}, new Object[]{own});
            return played(trap) == builtIn(trap) ? "built-in" : "his own";
        });
        if (!over.equals("built-in")) {
            failures.add(tag + ": with the switch on the built-in path should play over his own route, got " + over);
            return;
        }
        long mark = LogTap.mark();
        if (!ctx.computeOnClient(mc -> warp(trap))) {
            failures.add(tag + ": the start-node warp was refused with the switch on");
            return;
        }
        boolean landed = false;
        boolean began = false;
        for (int t = 0; t < 600 && !began; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                landed |= l.contains("Start-node warp landed");
                began |= l.contains("Node #1 ") && l.contains(" begins: player (");
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "stop", new Class<?>[]{String.class}, new Object[]{"test over"}));
        ctx.waitTicks(2);
        String locked = ctx.computeOnClient(mc -> {
            int before = nodes(builtIn(trap));
            int ownBefore = nodes(ModUnderTest.call(store(), "ownRoute", new Class<?>[]{String.class}, new Object[]{trap}));
            boolean deleted = (Boolean) ModUnderTest.staticCall(AR_FEATURE, "deleteNode", new Class<?>[]{int.class},
                    new Object[]{0});
            Class<?> type;
            Class<?> mods;
            try {
                type = Class.forName("com.killer560.hub.autoroutes.RouteNode$Type");
                mods = Class.forName(RECORDER + "$NodeModifiers");
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
            String added = (String) ModUnderTest.staticCall(RECORDER, "addNode",
                    new Class<?>[]{type, mods, String.class, double[].class},
                    new Object[]{ModUnderTest.enumValue("com.killer560.hub.autoroutes.RouteNode$Type", "WALK"), null, null, null});
            int ownAfter = nodes(ModUnderTest.call(store(), "ownRoute", new Class<?>[]{String.class}, new Object[]{trap}));
            boolean same = before > 0 && nodes(builtIn(trap)) == before && ownAfter == ownBefore;
            // null is a refused add (it says why in chat)
            return (!deleted && added == null && same) ? "ok" : "deleted " + deleted + ", add said " + added
                    + ", nodes " + before + "->" + nodes(builtIn(trap)) + ", own " + ownBefore + "->" + ownAfter;
        });
        System.out.println("[" + NAME + "] " + tag + " on: landed " + landed + ", node #1 " + began + ", edit " + locked);
        if (!landed || !began) {
            failures.add(tag + ": with the switch on the path did not play (landed " + landed + ", node #1 " + began + ")");
        }
        if (!locked.equals("ok")) {
            failures.add(tag + ": the built-in path could be changed: " + locked);
        }
        ctx.runOnClient(mc -> ModUnderTest.call(store(), "remove", new Class<?>[]{String.class}, new Object[]{trap}));
    }
}
