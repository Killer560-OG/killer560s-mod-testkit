package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1223-sim-ap-stepover-trap (aclt-settle-1223; his ten newest runs: the Autopilot stood 10 ticks after every trap room its
 * route had just walked him out of). Dungeons Autopilot on a small floor with Old Trap, whose bundled route ends as he walks
 * out of the room, and one room with a route beside it (written once the trap's route runs, so the trap goes first). All
 * four rotations: no settle tick may follow "[AutoTrap] left Old Trap" (an origin jar: 10), the next decision must not find
 * him in the trap room still ("a trap room: no etherwarp" stops the run), and the other room's route must play to its end.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapStepOver1223Tests implements FabricClientGameTest {

    static final String NAME = "1223-sim-ap-stepover-trap";
    private static final String TRAP = "Old Trap";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    /** Settle ticks allowed after he has left the trap: the tick the test itself reads late. */
    private static final int SETTLE_LEFT = 1;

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
            ctx.runOnClient(mc -> {
                Object ar = ModUnderTest.config(AR_CONFIG);
                ModUnderTest.set(ar, "setLegitMode", false);
                Object as = ModUnderTest.config(AS_CONFIG);
                Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
                ModUnderTest.call(as, "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
                Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
                ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
                ModUnderTest.set(as, "setBloodFirst", false);
                ModUnderTest.set(as, "setDoPuzzles", false);
                ModUnderTest.set(as, "setInstaClear", false);
                ModUnderTest.set(as, "setAutoClearRooms", false);
                ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
                ModUnderTest.set(as, "setRouteStallSeconds", 10);
            });
            for (int rot = 0; rot < 360; rot += 90) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, TRAP, rot, SimTrapStepOver1223Tests::body);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            stop(ctx);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag, String north) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        JsonObject route = null;
        for (int i = 0; i < 300 && route == null; i += 10) {
            ctx.waitTicks(10);
            route = ctx.computeOnClient(mc -> SimAutoSecretTests.readRooms(mc).stream().filter(r -> r.name().equals(north))
                    .findFirst().map(r -> SimApFix1123Tests.spreadRoute(r, NAME, 2, 0, -1)).orElse(null));
        }
        if (route == null) {
            failures.add(tag + ": no two-node route fits " + north);
            return;
        }
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset");
            // The rotation before taught the mod that this route of plain nodes takes no secret, so its room was worth no trip.
            Mod.call(Mod.field("autoroutes.SecretCoverage", "LEARNED"), "clearForTest");
            ((Map<?, ?>) Mod.field("autoroutes.SecretCoverage", "CACHE")).clear();
        });
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        boolean written = false;
        boolean stopped = false;
        int left = -1;
        int settled = 0;
        int decided = -1;
        int finished = -1;
        for (int t = 0; t < 20 * 100 && Boolean.TRUE.equals(started) && finished < 0 && !stopped; t++) {
            ctx.waitTicks(1);
            String phase = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AS, "phaseName"));
            if (!written && "ROUTE".equals(phase) && trap.equals(SimTrapRoutes1121Tests.liveRoomName(ctx))) {
                written = true;
                SimAutoSecretTests.writeRoutes(ctx, Map.of(north, route));
            }
            settled += left >= 0 && decided < 0 && "SETTLE".equals(phase) ? 1 : 0;
            boolean out = false;
            for (String l : LogTap.since(mark)) {
                out |= l.contains("[AutoTrap] left " + trap);
                left = left < 0 && out ? t : left;
                decided = decided < 0 && out && l.contains("[AutoSecret] autopilot:") ? t : decided;
                finished = finished < 0 && l.contains("[AutoSecret] route " + north + " finished") ? t : finished;
                stopped |= l.contains("a trap room: no etherwarp or ability works in one");
            }
        }
        stop(ctx);
        String res = "started " + started + ", " + north + "'s route written in the trap " + written + ", left the trap at tick "
                + left + ", settle ticks after that " + settled + " (at most " + SETTLE_LEFT + "), decided at " + decided
                + ", stopped in the trap room " + stopped + ", " + north + "'s route finished at " + finished;
        System.out.println("[" + NAME + "] " + tag + ": " + res);
        if (left < 0 || settled > SETTLE_LEFT || decided < 0 || stopped || finished < 0) {
            failures.add(tag + ": " + res);
            for (String l : SimTrapRoutes1121Tests.grep(mark, "[AutoSecret]", "[Autopilot]", "[AutoTrap]")) {
                System.out.println("[" + NAME + "]   " + l);
            }
        }
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
            }
        });
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
    }
}
