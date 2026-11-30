package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/**
 * 1129-sim-trap-nowarp (ac-trap-nowarp-1129): killer560's run 9 of 2026-11-29 (01:45:02). New Trap's walk onto node #6
 * could not align (0.6082 off for 101 ticks at the room spot +0.2 / +0.608 from the node), #6 fired from there beside the
 * hole it drops him through, the route then waited on a walk to #7 at the hole's bottom, and Auto Secret warped onto #7
 * INSIDE the trap room, where no ability works: "Stopped - in New Trap, a trap room".
 *
 * <p>Per rotation the bundled route is played, he is put on that same spot as the align starts (env
 * {@code TESTKIT_TRAP_NOPUSH1=1} skips it) and again as #6 fires if the align got him onto the point after all, the test
 * counts #6's secret, and Auto Secret's own route tick ({@code AutoSecretFeature.tickRoute}) is run while the route stands
 * beside the hole. Asserted: the route walked onto #7 itself ({@code RouteExecutor.trapGapWalks} went up and Auto Secret
 * said so), no warp was started and no ability refused, he dropped through the hole and the last node began. On an origin
 * jar Auto Secret starts the warp and the case fails.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapNoWarp1129Tests implements FabricClientGameTest {

    private static final String NAME = "1129-sim-trap-nowarp";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String ROUTE_COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AUTO_SECRET = "com.killer560.hub.autosecret.AutoSecretFeature";
    /** Node #6's point in room coordinates, and the spot of his run 9 beside it. */
    private static final Vec3 NODE6 = new Vec3(27.5, 90.0, 14.5);
    private static final Vec3 SPOT = new Vec3(27.7, 90.0, 15.108);
    private static final boolean PUSH1 = !"1".equals(System.getenv("TESTKIT_TRAP_NOPUSH1"));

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
        dev.testkit.harness.PearlSpread.set(true);   // the pearl is 1129-sim-trap-pearl-spread's subject, not this case's
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapNoWarp1129Tests::body);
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
        Object[] info = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] cr = room < 0 ? null
                    : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            if (cr == null) {
                return null;
            }
            Object frame = SimTrapRoutes1121Tests.newFrame(trap, cr);
            return new Object[]{room, real(frame, NODE6), real(frame, SPOT)};
        });
        if (info == null) {
            failures.add(tag + ": the live map does not know " + trap);
            return;
        }
        int trapRoom = (Integer) info[0];
        Vec3 node6 = (Vec3) info[1];
        Vec3 spot = (Vec3) info[2];
        int gapsBefore = gapWalks(ctx);
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), trapRoom}));
        if (!warping) {
            failures.add(tag + ": warpToStartNode refused");
            return;
        }
        int seen = 0;
        int n6At = -1;
        boolean pushed1 = false;
        boolean pushed2 = false;
        boolean secret = false;
        boolean n6Done = false;
        boolean done = false;
        int secretTicks = 0;
        double minY = Double.MAX_VALUE;
        String ticked = null;
        String firedFrom = "?";
        for (int t = 0; t < 1400 && !done; t++) {
            ctx.waitTicks(1);
            minY = Math.min(minY, ctx.computeOnClient(mc -> mc.player.getY()));
            List<String> lines = LogTap.since(mark);
            for (; seen < lines.size(); seen++) {
                String l = lines.get(seen);
                if (PUSH1 && !pushed1 && l.contains("walk reached node #6 ")) {
                    pushed1 = true;
                    put(ctx, spot);
                    println(tag + ": put on his run 9 spot " + fmt(spot) + " as the walk-onto align starts");
                }
                if (n6At < 0 && l.contains("Node #6 ") && l.contains(" begins: player (")) {
                    n6At = t;
                    Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
                    if (Math.hypot(at.x - node6.x, at.z - node6.z) < 0.45) {
                        pushed2 = true;
                        put(ctx, spot);
                        println(tag + ": the align reached the point - put on " + fmt(spot) + " as #6 fires");
                    }
                }
                n6Done |= l.contains("Node #6 ") && l.contains(" finished ");
                done |= l.contains("Node #8 ") && l.contains(" begins: player (") || l.contains("[AutoTrap] left " + trap);
            }
            if (n6At >= 0 && !secret && t >= n6At + 12) {
                secret = true;
                firedFrom = fmt(ctx.computeOnClient(mc -> mc.player.position()));
                ctx.runOnClient(mc -> {
                    BlockPos lever = mc.player.blockPosition().above(4);
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState(), 3);
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.AwaitEvents", "onLocalBlockClick",
                            new Class<?>[]{BlockPos.class}, new Object[]{lever});
                    mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
                });
            }
            if (n6Done && secretTicks < 200 && gapWalks(ctx) == gapsBefore && grepNone(mark, "warping onto #")) {
                // Auto Secret's own route tick, as it runs every client tick while it plays a room's route.
                secretTicks++;
                String err = ctx.computeOnClient(mc -> tickAutoSecret(trap));
                ticked = err == null ? ticked : err;
            }
            done |= !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ROUTE_EXEC, "isRunning")) && n6At >= 0;
        }
        ctx.waitTicks(10);
        int gaps = gapWalks(ctx) - gapsBefore;
        List<String> lines = LogTap.since(mark);
        boolean said = lines.stream().anyMatch(l -> l.contains("the route walks onto it (trap room)"));
        boolean warped = lines.stream().anyMatch(l -> l.contains("warping onto #") || l.contains("warping onto it"));
        boolean refused = lines.stream().anyMatch(l -> l.contains("You cannot use abilities in this room!")
                || l.contains("No abilities in a trap room"));
        boolean lastBegan = lines.stream().anyMatch(l -> l.contains("Node #8 ") && l.contains(" begins: player ("));
        boolean seven = lines.stream().anyMatch(l -> l.contains("Node #7 ") && l.contains(" begins: player ("));
        double drop = node6.y - minY;
        String res = String.format("put on the spot at the align %s / at #6 %s, #6 fired from %s, Auto Secret ticked %d time(s)"
                        + "%s, gap walks %d, said %s, warp started %s, ability refused %s, dropped %.1f, #7 began %s, last node"
                        + " began %s", pushed1, pushed2, firedFrom, secretTicks, ticked == null ? "" : " (" + ticked + ")", gaps,
                said, warped, refused, drop, seven, lastBegan);
        println(tag + ": " + res);
        for (String l : SimTrapRoutes1121Tests.grep(mark, "Walk onto #6", "Walk gap onto", "walk gap in", "walk onto node #")) {
            println(tag + ":   " + l);
        }
        if (gaps < 1) { // Auto Trap (6 still ticks) or Auto Secret (its own call) starts it; "said" tells which
            failures.add(tag + ": the route never walked onto the node itself (" + res + ")");
        }
        if (warped || refused) {
            failures.add(tag + ": a warp was started in the trap room (" + res + ")");
        }
        boolean left = lines.stream().anyMatch(l -> l.contains("[AutoTrap] left " + trap)); // trap-preplan-1130: #8 lies past the door
        if (drop < 10 || !seven || !(lastBegan || left)) {
            failures.add(tag + ": he did not drop onto #7 and play the route out (" + res + ")");
        }
    }

    private static Vec3 real(Object frame, Vec3 rel) {
        return (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                new Object[]{frame, rel});
    }

    private static boolean grepNone(long mark, String needle) {
        return LogTap.since(mark).stream().noneMatch(l -> l.contains(needle));
    }

    /** RouteExecutor.trapGapWalks, -1 on a jar without it. */
    private static int gapWalks(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) ModUnderTest.staticCall(ROUTE_EXEC, "trapGapWalks")).intValue();
            } catch (Throwable t) {
                return -1;
            }
        });
    }

    /** One AutoSecretFeature.tickRoute with the trap as its room; null, or why it could not be called. */
    private static String tickAutoSecret(String trap) {
        try {
            Class<?> c = Class.forName(AUTO_SECRET);
            Field target = c.getDeclaredField("target");
            target.setAccessible(true);
            target.set(null, trap);
            Method m = c.getDeclaredMethod("tickRoute");
            m.setAccessible(true);
            m.invoke(null);
            return null;
        } catch (Throwable t) {
            return String.valueOf(t.getCause() == null ? t : t.getCause());
        }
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

    private static String fmt(Vec3 v) {
        return String.format("%.3f, %.2f, %.3f", v.x, v.y, v.z);
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
