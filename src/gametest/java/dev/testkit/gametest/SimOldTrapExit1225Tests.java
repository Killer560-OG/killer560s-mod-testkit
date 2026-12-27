package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * The way out of Old Trap (oldtrap-exit-1225; his report of 12-25 11:40: "It swings kind of wide around the door"). His own
 * route (walk nodes #4 and #5 after the secret) and the bundled one (pair #4 -> #5), in all four turns of the room and at
 * speeds 274 to 650, once with a speed blessing on the way: from the first step after the secret to the first tick past the
 * server's edge of the room he takes at most one tick more than the tightest line round the doorway's corner needs, and
 * never stands. Origin ran his nodes' lines, out past the door's middle and back, 2 to 3 ticks longer.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public final class SimOldTrapExit1225Tests implements FabricClientGameTest {

    /** His route or the bundled one, map turn, speed, and the ticks the tightest line takes from rest to the low and to the high edge. */
    private record Run(boolean own, int rot, int speed, double gain, int low, int high) {
    }

    private static final List<Run> RUNS = List.of(new Run(true, 0, 274, 0, 15, 14), new Run(true, 90, 400, 0, 11, 10),
            new Run(true, 180, 500, 0, 9, 8), new Run(true, 270, 288, 0, 14, 13), new Run(true, 0, 650, 0, 7, 7),
            new Run(true, 180, 288, 0.0134, 14, 13), new Run(false, 90, 274, 0, 15, 14), new Run(false, 270, 400, 0, 11, 10),
            new Run(false, 0, 500, 0, 9, 8));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimTrapLeave1225Tests.run(ctx, "1225-sim-oldtrap-exit", (failures, name) -> {
            for (Run r : RUNS) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", r.rot, (c, f, trap, rot, tag, north) -> {
                    String route = c.computeOnClient(mc -> {
                        if (r.own) {
                            return SimNewTrapHisRoute1205Tests.install(trap, "oldtrap-hisroute-1225.json");
                        }
                        ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "remove",
                                new Class<?>[]{String.class}, new Object[]{trap});
                        return "ok, the bundled route";
                    });
                    SimTrapPrePlan1130Tests.setSpeed(c, r.speed);
                    SimTrapLeave1225Tests.Watch w = new SimTrapLeave1225Tests.Watch(trap, 4, null);
                    w.speed = r.speed / 1000.0;
                    w.gain = r.gain;
                    SimTrapLeave1225Tests.playAlone(c, w);
                    Vec3 end = w.outAt();
                    boolean low = end != null && w.lowSide(end);
                    int most = (low ? r.low : r.high) + 1;
                    String res = String.format(Locale.ROOT, "%s, %s, speed %d%s: out by the %s side after %d ticks (at most %d), stood %d, "
                                    + "first step %d tick(s) after the secret, jumped outside %d", tag, route, r.speed, r.gain > 0 ? " with a blessing" : "",
                            low ? "low" : "high", w.exitTicks(), most, w.stood(), w.first() < 0 ? -1 : w.first() - w.secretAt,
                            w.jumpsOutside(w.tick));
                    SimTrapLeave1225Tests.println(name, res);
                    if (!route.startsWith("ok") || w.exitTicks() < 0 || w.exitTicks() > most || w.stood() > 0) {
                        f.add(res);
                        w.said.forEach(l -> SimTrapLeave1225Tests.println(name, "  " + l));
                    }
                });
            }
        });
    }
}
