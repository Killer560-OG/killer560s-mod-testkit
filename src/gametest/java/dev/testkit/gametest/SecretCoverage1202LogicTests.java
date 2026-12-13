package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1202-logic-secret-coverage (mod covsecrets-1202): a room is valued by the secrets his route can take, not by every unfound
 * one. Real numbers: Bridges (6 secrets; the chest at 41,52,21 is 11.5 blocks from every point of his route, and its lever is
 * one of the route's six secret waits, so waits less the lever are 5) must read 5; Archway (3; the item at 10,85,27 is 22
 * blocks from every point, but the route waits for 4) is not decided by position alone. No world. On origin there is no
 * {@code SecretCoverage}.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SecretCoverage1202LogicTests implements FabricClientGameTest {

    private static final String NAME = "1202-logic-secret-coverage";
    private static final String COV = "com.killer560.hub.autoroutes.SecretCoverage";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                cases(problems);
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            }
        });
        for (String p : problems) {
            println("FAIL: " + p);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private static int count(double[][] secrets, double[][] points) {
        return (Integer) ModUnderTest.staticCall(COV, "count", new Class<?>[]{double[][].class, double[][].class},
                new Object[]{secrets, points});
    }

    private static int decide(int total, int spots, int waits) {
        return (Integer) ModUnderTest.staticCall(COV, "decide", new Class<?>[]{int.class, int.class, int.class},
                new Object[]{total, spots, waits});
    }

    private static void cases(List<String> problems) {
        // kind: 0 chest or wither essence, 1 item, 2 bat; then the block
        double[][] bridges = {{0, 53, 53, 13}, {0, 53, 52, 17}, {2, 48, 97, 2}, {1, 55, 81, 17}, {0, 41, 52, 21}, {0, 3, 82, 15}};
        double[][] bridgesRoute = {{55.5, 59, 28.5}, {54.5, 58.05, 20.5}, {52.5, 52, 16.5}, {53.5, 58, 20.5}, {50.5, 58.05, 22.5},
                {43.5, 69.05, 23.5}, {30.5, 89.05, 18.5}, {5.5, 81.05, 16.5}, {51.5, 85.05, 14.5}, {46.5, 93.05, 4.5},
                {48.5, 81.05, 10.5}, {51.5, 81, 16.5}, {55.5, 81.05, 16.5}, {49.5, 81.05, 16.5}};
        int spots = count(bridges, bridgesRoute);
        println("Bridges: " + spots + " of 6 secrets within reach of his route");
        check(problems, "Bridges: five of six within reach (the chest at 41,52,21 is not)", spots == 5);
        check(problems, "Bridges: five waits (six less the lever) and five spots read 5", decide(6, spots, 5) == 5);
        check(problems, "Bridges: six waits would not shrink the room", decide(6, spots, 6) == -1);
        check(problems, "a room whose every spot is reached reads its total", decide(6, 6, 3) == 6);

        double[][] archwayItem = {{1, 10, 85, 27}};
        double[][] archwayRoute = {{4.5, 69, 13.5}, {3.5, 69, 2.5}, {54.5, 90, 13.5}, {51.5, 83, 20.5}};
        check(problems, "Archway: the item at 10,85,27 is out of reach of every point", count(archwayItem, archwayRoute) == 0);
        check(problems, "Archway: two spots of three but four waits is undecided, not two", decide(3, 2, 4) == -1);
        check(problems, "Archway: two spots and two waits would read two", decide(3, 2, 2) == 2);
    }

    private static void check(List<String> problems, String what, boolean ok) {
        println((ok ? "ok: " : "FAIL: ") + what);
        if (!ok) {
            problems.add(what);
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
