package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * His own New Trap route (copied from his 26.3 Auto Routes file 12-05): the exit pair #7 -> #8 is 16 blocks and carries
 * a 23-tick saved walk planned at a faster movement speed, which at his speed turned into the wall and ran out 10 blocks
 * short in every real run (46-155 ticks). The mod must see the walk ends short, plan a fresh one ahead, and walk out
 * with no wall, no stand and no live re-plan, in all four rotations. The bundled walks are off: they would take him out
 * past #8 (1223-sim-trap-wayout), and a room they do not cover still needs this.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimNewTrapHisRoute1205Tests implements FabricClientGameTest {

    static final String NAME = "1205-sim-newtrap-hisroute";
    /** Exit leg limit: a fresh plan at his speed is 36-37 ticks (his stale walk: 46-155 real, 107-115 at speed 100 in the sim). */
    static final int MAX_LEG = Integer.getInteger("tk.newtrap.maxLeg", 40);
    /** His speed in his 12-05 runs: about 0.49 blocks a tick sprinting on flat ground (vanilla 100 is 0.28). */
    static final int HIS_SPEED = Integer.getInteger("tk.newtrap.speed", 175);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        // Not selected: no sim call (a core-only jar has no sim, and its boot case reads the log for missing classes).
        if (dev.testkit.harness.ScenarioList.active() || !(System.getProperty("testkit.scenario", "").isBlank() || Scenario.named(NAME))) {
            Scenario.skip(NAME);
            return;
        }
        speed(ctx, HIS_SPEED);
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("com.killer560.hub.autotrap.TrapPrePlans", "testOff", true));
        try {
            SimTrapExitWall1203Tests.runCase(ctx, NAME, SimNewTrapHisRoute1205Tests::install, MAX_LEG,
                    List.of("its saved trap walk ends short at this speed"));
        } finally {
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("com.killer560.hub.autotrap.TrapPrePlans", "testOff", false));
            speed(ctx, 100);
        }
    }

    /** The sim speed every floor starts with (SimSpeed's saved value; the floor build applies it). */
    private static void speed(ClientGameTestContext ctx, int hypixelSpeed) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSpeed", "remember",
                new Class<?>[]{int.class}, new Object[]{hypixelSpeed}));
    }

    static String install() {
        return install("New Trap", "newtrap-hisroute-1205.json");
    }

    /** Puts {@code fixture} in as his own route of {@code trap}. @return "ok ..." or what is wrong */
    static String install(String trap, String fixture) {
        Object bundled = ModUnderTest.staticCall("com.killer560.hub.autotrap.AutoTrap", "routeFor",
                new Class<?>[]{String.class}, new Object[]{trap});
        if (bundled == null) {
            return "no bundled " + trap + " route";
        }
        JsonObject json;
        try (var in = SimNewTrapHisRoute1205Tests.class.getResourceAsStream("/testkit-fixtures/" + fixture)) {
            if (in == null) {
                return "fixture missing";
            }
            json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (Exception e) {
            return "fixture unreadable: " + e;
        }
        String store = "com.killer560.hub.autoroutes.RouteStore";
        Object route = ModUnderTest.staticCall(store, "routeFromJson", new Class<?>[]{String.class, JsonObject.class},
                new Object[]{trap, json});
        Object s = ModUnderTest.staticCall(store, "getInstance");
        ModUnderTest.call(s, "put", new Class<?>[]{bundled.getClass()}, new Object[]{route});
        Object back = ModUnderTest.call(s, "ownRoute", new Class<?>[]{String.class}, new Object[]{trap});
        return back == null ? "ownRoute is still empty" : "ok, his route, " + json.getAsJsonArray("nodes").size() + " nodes";
    }
}
