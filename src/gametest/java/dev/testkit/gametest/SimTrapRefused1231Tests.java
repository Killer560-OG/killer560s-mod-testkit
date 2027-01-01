package dev.testkit.gametest;

import java.util.Locale;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1231-sim-trap-refused: the server has two breaker charges left as he falls into New Trap's shaft, fewer than the client
 * counted, so it refuses a dig in the middle of the column (Hypixel's "You don't have enough charges" line) and the block comes
 * back under him. He must dig it again and get out well before the dug blocks around him come back (200 ticks), or he
 * suffocates in the shaft as on the live server.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public final class SimTrapRefused1231Tests implements FabricClientGameTest {
    /** Real height a few blocks over the column he digs through. */
    private static final double SHAFT_Y = -26.5;
    /** From the refused dig to outside: the walk out and a few seconds of charges. */
    private static final int MOST_TICKS = 160;
    private static final int MISCOUNT_TICKS = 14;
    private static final String BREAKER = "com.killer560.hub.roomsim.SimBreakerState";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimTrapLeave1225Tests.run(ctx, "1231-sim-trap-refused", (failures, name) -> {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"), "setSecretAuraEnabled", true));
            boolean burst = ctx.computeOnClient(mc -> SimTrapRun1227Tests.burst(true));
            for (int n = 0; n < 4; n++) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", n * 90, (c, f, trap, rot, tag, north) -> {
                    c.computeOnClient(mc -> SimNewTrapHisRoute1205Tests.install());
                    SimTrapPrePlan1130Tests.setSpeed(c, 311);
                    SimTrapLeave1225Tests.Watch w = new SimTrapLeave1225Tests.Watch(trap, 6, null);
                    w.speed = 0.311;
                    w.real = true;
                    w.hitchMs = 1;
                    w.hitchBelow = SHAFT_Y;
                    int[] tick = {0};
                    w.atHitch = () -> miscount(tick[0]++);
                    long mark = LogTap.mark();
                    SimTrapLeave1225Tests.playAlone(c, w);
                    long refused = LogTap.since(mark).stream().filter(l -> l.contains("no Dungeonbreaker charges left")).count();
                    int took = w.hitchAt < 0 || w.out < 0 ? -1 : w.out - w.hitchAt;
                    String res = String.format(Locale.ROOT, "%s: charges cut at t%d, %d refused dig(s), out %d ticks later (at most %d)",
                            tag, w.hitchAt, refused, took, MOST_TICKS);
                    SimTrapLeave1225Tests.println(name, res);
                    if (w.hitchAt < 0 || refused == 0 || took < 0 || took > MOST_TICKS) {
                        f.add(res);
                        w.said.forEach(l -> SimTrapLeave1225Tests.println(name, "  ! " + l));
                    }
                });
            }
            ctx.runOnClient(mc -> SimTrapRun1227Tests.burst(burst));
            ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.cheatutils.CheatUtilsConfig", "setSecretAuraEnabled"));
        });
    }

    /**
     * The server has two charges left, and for the ticks of the column the client's count runs ahead of it: its clock, by which
     * it counts the ones that come back, goes a second a tick (the sim's item tells the true count, Hypixel's does not).
     */
    private static void miscount(int tick) {
        if (tick > MISCOUNT_TICKS) {
            return;
        }
        ModUnderTest.staticCall("com.killer560.hub.dungeonbreaker.BreakerCharges", "setTestClock", new Class<?>[]{long.class},
                new Object[]{tick == MISCOUNT_TICKS ? -1L : System.nanoTime() / 1_000_000L + (tick + 1) * 1000L});
        if (tick > 0) {
            return;
        }
        try {
            java.lang.reflect.Field f = Class.forName(BREAKER).getDeclaredField("charges");
            f.setAccessible(true);
            f.setInt(null, 2);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
