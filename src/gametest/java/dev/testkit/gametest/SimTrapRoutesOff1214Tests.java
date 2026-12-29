package dev.testkit.gametest;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * autotrap-1214 (killer560 12-14: "I have auto trap on, but when I tried to use interactive map to go into new trap, it
 * didn't work. Then I entered new trap and there weren't any nodes in it."). His instance: Auto Trap ON, Auto Routes OFF,
 * his own Auto Routes routes saved for both traps. One map press on the trap from the room by its door must etherwarp
 * onto the trap route's start node and play it (node #1 and #2 begin, Auto Routes still off), and its nodes must draw.
 * Fails on origin b3b8fbcb2a: the start-node warp is refused with Auto Routes off and the press lands outside the door.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapRoutesOff1214Tests implements FabricClientGameTest {

    static final String NAME = "1214-sim-autotrap-routesoff";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String IM_FEATURE = "com.killer560.hub.livemap.InteractiveMapFeature";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    /** The trap sits on room grid (2,2) in 1121's floors: map cell 2*2*11 + 2*2. */
    private static final int TRAP_CELL = 48;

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
            String own = ctx.computeOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
                return installOwn("New Trap") + " / " + installOwn("Old Trap");
            });
            System.out.println("[" + NAME + "] his own routes: " + own);
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", 180, SimTrapRoutesOff1214Tests::body);
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", 0, SimTrapRoutesOff1214Tests::body);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> {
                Object store = ModUnderTest.staticCall(STORE, "getInstance");
                for (String trap : new String[]{"New Trap", "Old Trap"}) {
                    ModUnderTest.call(store, "remove", new Class<?>[]{String.class}, new Object[]{trap});
                }
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
            });
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** His own Auto Routes route for the trap (a copy of the bundled one), as in his instance. */
    private static String installOwn(String trap) {
        Object bundled = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{trap});
        if (bundled == null) {
            return trap + ": no bundled route";
        }
        JsonObject json = (JsonObject) ModUnderTest.staticCall(STORE, "routeToJson", new Class<?>[]{bundled.getClass()},
                new Object[]{bundled});
        Object route = ModUnderTest.staticCall(STORE, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                new Object[]{trap, json});
        Object store = ModUnderTest.staticCall(STORE, "getInstance");
        ModUnderTest.call(store, "put", new Class<?>[]{bundled.getClass()}, new Object[]{route});
        return trap + ": ok";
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
        boolean arOff = ctx.computeOnClient(mc -> !(Boolean) ModUnderTest.call(ModUnderTest.config(AR_CONFIG), "isEnabled",
                new Class<?>[]{}, new Object[]{}));
        if (!arOff) {
            failures.add(tag + ": Auto Routes is on - the case must run with it off");
            return;
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(IM_FEATURE, "onMapPress", new Class<?>[]{int.class},
                new Object[]{TRAP_CELL}));
        boolean landed = false;
        boolean n1 = false;
        boolean n2 = false;
        boolean drawn = false;
        String inRoom = null;
        for (int t = 0; t < 600 && !n2; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                landed |= l.contains("Start-node warp landed");
                n1 |= l.contains("Node #1 ") && l.contains(" begins: player (");
                // New Trap's pearl may go on the run, past #2: there the node it lands him on is the proof
                n2 |= l.contains(trap.equals("New Trap") ? "Node #4 " : "Node #2 ") && l.contains(" begins: player (");
            }
            if (landed && !drawn) {
                drawn = ctx.computeOnClient(mc -> !(Boolean) ModUnderTest.staticCall(AR_FEATURE, "isRenderHidden",
                        new Class<?>[]{}, new Object[]{})
                        && trap.equals(ModUnderTest.staticCall(AUTO_TRAP, "inTrapRoom", new Class<?>[]{}, new Object[]{}))
                        && ModUnderTest.call(ModUnderTest.staticCall(STORE, "getInstance"), "forRoom",
                        new Class<?>[]{String.class}, new Object[]{trap}) != null);
                if (drawn) {
                    inRoom = SimTrapRoutes1121Tests.liveRoomName(ctx);
                }
            }
        }
        boolean busyLeft = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isBusy"));
        String played = ctx.computeOnClient(mc -> {
            Object r = ModUnderTest.call(ModUnderTest.staticCall(STORE, "getInstance"), "forRoom",
                    new Class<?>[]{String.class}, new Object[]{trap});
            Object at = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{trap});
            return r == null ? "none" : r == at ? "Auto Trap's" : "his own Auto Routes route";
        });
        System.out.println("[" + NAME + "] " + tag + ": start-node warp landed " + landed + ", node #1 began " + n1
                + ", next node began " + n2 + ", nodes drawn " + drawn + " in " + inRoom + ", route " + played
                + " | " + String.join(" | ", SimTrapRoutes1121Tests.grep(mark, "Start-node warp", "Map click on room")));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROUTE_EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test over"}));
        if (!landed) {
            failures.add(tag + ": one map press on " + trap + " with Auto Routes off did not warp onto the trap route's start node");
        }
        if (!n1 || !n2) {
            failures.add(tag + ": the trap route did not play with Auto Routes off (node #1 " + n1 + ", next node " + n2 + ")");
        }
        if (!drawn) {
            failures.add(tag + ": the trap route's nodes were not drawn in " + trap + " with Auto Routes off");
        }
        if (!"Auto Trap's".equals(played)) {
            failures.add(tag + ": with Auto Routes off the trap should play Auto Trap's route, played " + played);
        }
        if (busyLeft) {
            ctx.waitTicks(40);
        }
    }
}
