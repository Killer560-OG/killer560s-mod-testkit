package dev.testkit.gametest;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

/**
 * 1130-sim-trap-startwalk (trap-runs-1130): killer560's Old Trap of 2026-11-30 07:11:58. The start-node etherwarp from the
 * room before landed 3.6 short, INSIDE Old Trap, where no warp or ability works; Auto Trap armed nothing ("in no node of
 * Old Trap (start only)") and Auto Secret stopped ("in Old Trap, a trap room ... walk out").
 *
 * <p>Per rotation he is put 3.6 off the bundled route's start node (room 9.5/6.5 against 12.5/4.5) on the room floor and
 * Auto Secret's own decide runs. Asserted: the route walked onto its start node itself (the "walking onto it" line), fired
 * #1 and went on to #2, and Auto Secret never said it stops in a trap room. On an origin jar decide stops and the route
 * never starts.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapStartWalk1130Tests implements FabricClientGameTest {

    private static final String NAME = "1130-sim-trap-startwalk";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String ROUTE_COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AUTO_SECRET = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final Vec3 START = new Vec3(12.5, 69.0, 4.5);
    private static final Vec3 SPOT = new Vec3(9.5, 69.0, 6.5);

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
            for (int rot = 0; rot < 360; rot += 90) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", rot, SimTrapStartWalk1130Tests::body);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag,
                             String north) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        for (int i = 0; i < 300 && ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(
                ModUnderTest.staticCall(LAYOUT, "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        Vec3[] at = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] cr = room < 0 ? null
                    : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            if (cr == null) {
                return null;
            }
            Object frame = SimTrapRoutes1121Tests.newFrame(trap, cr);
            return new Vec3[]{real(frame, START), real(frame, SPOT)};
        });
        if (at == null) {
            failures.add(tag + ": the live map does not know " + trap);
            return;
        }
        put(ctx, at[1]);
        boolean there = false;
        for (int i = 0; i < 60 && !there; i++) {
            ctx.waitTicks(1);
            there = ctx.computeOnClient(mc -> mc.player.onGround()
                    && Math.hypot(mc.player.getX() - at[1].x, mc.player.getZ() - at[1].z) < 0.3);
        }
        // His room by the live map (it must read the trap before decide runs).
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> newRun(tag));
        long mark = LogTap.mark();
        String err = ctx.computeOnClient(mc -> decide(mc));
        boolean n1 = false;
        boolean n2 = false;
        for (int t = 0; t < 400 && !n2; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                n1 |= l.contains("Node #1 ") && l.contains(" begins: player");
                n2 |= l.contains("Node #2 ") && l.contains(" begins: player");
            }
        }
        List<String> lines = LogTap.since(mark);
        boolean walked = lines.stream().anyMatch(l -> l.contains("walking onto it (no warp works here)"));
        boolean stopped = lines.stream().anyMatch(l -> l.contains("a trap room: no etherwarp or ability works"));
        double off = Math.hypot(at[1].x - at[0].x, at[1].z - at[0].z);
        String res = String.format("put %.1f off the start (on ground %s), decide %s, walked on %s, #1 began %s, #2 began %s,"
                + " stopped in the trap room %s", off, there, err == null ? "ran" : err, walked, n1, n2, stopped);
        println(tag + ": " + res);
        for (String l : SimTrapRoutes1121Tests.grep(mark, "off its start node", "Stopped", "trap room", "[TrapWalk]")) {
            println(tag + ":   " + l);
        }
        if (!walked || !n1 || !n2 || stopped) {
            failures.add(tag + ": the route did not walk onto its start node from inside the trap (" + res + ")");
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(ROUTE_EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"scenario"});
            ModUnderTest.staticCall(AUTO_SECRET, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"scenario", false});
        });
        ctx.waitTicks(5);
    }

    /** decide is called without start(), so what an earlier case's run left is cleared as start() would: a trap room it
     *  marked as done is otherwise walked out of instead of onto its start node. */
    private static void newRun(String tag) {
        try {
            for (String name : new String[]{"secreted", "revisited"}) {
                java.lang.reflect.Field f = Class.forName(AUTO_SECRET).getDeclaredField(name);
                f.setAccessible(true);
                java.util.Collection<?> left = (java.util.Collection<?>) f.get(null);
                println(tag + ": left by earlier cases in " + name + ": " + left);
                left.clear();
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** AutoSecretFeature.decide(client), as its tick runs it; null, or why it could not be called. */
    private static String decide(net.minecraft.client.Minecraft mc) {
        try {
            Method m = Class.forName(AUTO_SECRET).getDeclaredMethod("decide", net.minecraft.client.Minecraft.class);
            m.setAccessible(true);
            m.invoke(null, mc);
            return null;
        } catch (Throwable t) {
            return String.valueOf(t.getCause() == null ? t : t.getCause());
        }
    }

    private static Vec3 real(Object frame, Vec3 rel) {
        return (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                new Object[]{frame, rel});
    }

    private static void put(ClientGameTestContext ctx, Vec3 at) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    sp.teleportTo(at.x, at.y, at.z);
                }
            });
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
