package dev.testkit.gametest;

import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1227-sim-trap-run: both traps are played on the run. Old Trap: he runs from the boom's tap on, the chest is clicked in
 * passing and he turns straight for the door. New Trap: the pearl goes while he climbs, the logs are dug while he falls, the
 * chest is clicked on the way to the hole. From the start node's landing to outside, over speeds, rotations and both routes
 * (the bundled one and his), with the server's random pearl spread on.
 * 1228-sim-trap-shaft-hitch: the server stands still while he falls down New Trap's shaft, so he lands on the column before
 * its digs are answered and is walked onto the next node over it; beside the column is a ledge, and he must still fall and get out.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public final class SimTrapRun1227Tests implements FabricClientGameTest {
    private record Run(String trap, boolean own, int rot, int speed, int most) {
    }

    private static final List<Run> RUNS = List.of(
            new Run("Old Trap", true, 0, 288, 30), new Run("Old Trap", true, 90, 274, 33), new Run("Old Trap", false, 180, 311, 33),
            new Run("Old Trap", false, 270, 400, 28), new Run("Old Trap", true, 270, 650, 25), new Run("Old Trap", true, 180, 100, 65),
            new Run("Old Trap", false, 0, 200, 37),
            new Run("New Trap", true, 0, 288, 122), new Run("New Trap", true, 90, 311, 122), new Run("New Trap", false, 180, 311, 122),
            new Run("New Trap", true, 270, 311, 122), new Run("New Trap", false, 0, 400, 113), new Run("New Trap", true, 180, 500, 112),
            new Run("New Trap", false, 90, 650, 105), new Run("New Trap", true, 90, 200, 137), new Run("New Trap", true, 270, 100, 182));

    /** Real height a few blocks over the column he digs through, and a hitch that outlasts his landing on it. */
    private static final double SHAFT_HITCH_Y = -26.5;
    private static final int SHAFT_HITCH_MS = 700;

    private static void shaftHitch(ClientGameTestContext ctx) {
        SimTrapLeave1225Tests.run(ctx, "1228-sim-trap-shaft-hitch", (failures, name) -> {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"), "setSecretAuraEnabled", true));
            boolean burst = ctx.computeOnClient(mc -> burst(true));
            for (int n = 0; n < 8; n++) {
                boolean own = n % 2 == 0;
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", (n % 4 + n / 4) % 4 * 90, (c, f, trap, rot, tag, north) -> {
                    c.computeOnClient(mc -> own ? SimNewTrapHisRoute1205Tests.install() : ModUnderTest.call(
                            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "remove",
                            new Class<?>[]{String.class}, new Object[]{trap}));
                    SimTrapPrePlan1130Tests.setSpeed(c, 311);
                    SimTrapLeave1225Tests.Watch w = new SimTrapLeave1225Tests.Watch(trap, 6, null);
                    w.speed = 0.311;
                    w.real = true;
                    w.hitchMs = SHAFT_HITCH_MS;
                    w.hitchBelow = SHAFT_HITCH_Y;
                    SimTrapLeave1225Tests.playAlone(c, w);
                    long gaps = w.said.stream().filter(l -> l.contains("walk gap in a trap room: walking onto #7")).count();
                    String res = String.format(Locale.ROOT, "%s, %s route: hitch at t%d, %d gap walk(s) onto #7, out at t%d (landed t%d)", tag,
                            own ? "his" : "the bundled", w.hitchAt, gaps, w.out, w.landAt);
                    SimTrapLeave1225Tests.println(name, res);
                    if (w.hitchAt < 0 || gaps == 0 || w.out < 0) {
                        f.add(res);
                        w.said.forEach(l -> SimTrapLeave1225Tests.println(name, "  ! " + l));
                    }
                });
            }
            ctx.runOnClient(mc -> burst(burst));
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled"));
        });
    }

    /** Sets Burst Multi Break. @return what it was */
    private static boolean burst(boolean on) {
        Object cfg = ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig");
        boolean was = (Boolean) ModUnderTest.call(cfg, "isBreakerAuraBurstMultiBreakRaw", new Class<?>[]{}, new Object[]{});
        ModUnderTest.set(cfg, "setBreakerAuraBurstMultiBreak", on);
        return was;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        shaftHitch(ctx);
        SimTrapLeave1225Tests.run(ctx, "1227-sim-trap-run", (failures, name) -> {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"), "setSecretAuraEnabled", true));
            boolean burst = ctx.computeOnClient(mc -> burst(true)); // as he plays: every block of a node in one tick
            for (Run r : RUNS) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, r.trap, r.rot, (c, f, trap, rot, tag, north) -> {
                    boolean old = trap.equals("Old Trap");
                    String route = c.computeOnClient(mc -> {
                        if (r.own) {
                            return old ? SimNewTrapHisRoute1205Tests.install(trap, "oldtrap-hisroute-1225.json")
                                    : SimNewTrapHisRoute1205Tests.install();
                        }
                        ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "remove",
                                new Class<?>[]{String.class}, new Object[]{trap});
                        return "ok, the bundled route";
                    });
                    SimTrapPrePlan1130Tests.setSpeed(c, r.speed);
                    SimTrapLeave1225Tests.Watch w = new SimTrapLeave1225Tests.Watch(trap, old ? 4 : 6, null);
                    w.speed = r.speed / 1000.0;
                    w.real = true;
                    SimTrapLeave1225Tests.playAlone(c, w);
                    int took = w.out < 0 || w.landAt < 0 ? -1 : w.out - w.landAt;
                    String[] acts = old ? new String[]{"trap run: on to the chest", "trap run: the chest is taken"}
                            : new String[]{"thrown on the run from", "begins on the run to it"};
                    long acted = java.util.Arrays.stream(acts).filter(a -> w.said.stream().anyMatch(l -> l.contains(a))).count();
                    String res = String.format(Locale.ROOT, "%s, %s, speed %d: landed -> secret %d, out %d ticks (at most %d), %d of 2 acts on the run",
                            tag, route, r.speed, w.secretAt < 0 ? -1 : w.secretAt - w.landAt, took, r.most, acted);
                    SimTrapLeave1225Tests.println(name, res);
                    boolean bad = !route.startsWith("ok") || took < 0 || took > r.most || w.secretAt < 0 || acted < 2 || w.lost > 0;
                    if (bad) {
                        f.add(res);
                    }
                    w.said.forEach(l -> SimTrapLeave1225Tests.println(name, (bad ? "  ! " : "    ") + l));
                });
            }
            ctx.runOnClient(mc -> burst(burst));
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled"));
        });
    }
}
