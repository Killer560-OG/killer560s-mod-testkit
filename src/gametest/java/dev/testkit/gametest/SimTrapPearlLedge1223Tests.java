package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1223-sim-trap-pearl-ledge (trappearl-1223): a New Trap pearl that flies too far strikes the south face of the platform it
 * was to land on, and Hypixel puts him on the ledge under that platform with the next node over his head: more than half
 * of the throws that still miss with the look picked by its clearance.
 *
 * <p>The sim's own pearl flies differently, so per rotation the first pearl is taken out of the air and the server puts him
 * where Hypixel's flight of such a throw ends ({@link #SPOTS}); he drops onto the ledge from there. The route must climb
 * from it onto the platform (ShortWalk's plan and jumps), begin node #4 up there and then play the whole of 1121's New Trap
 * body, with no second pearl. On the origin jar the gap walk slides him under the platform and the route ends there.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlLedge1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-trap-pearl-ledge";
    private static final String WALK = "com.killer560.hub.pathfinding.ShortWalk";
    /** Where such throws put him, from the pearl node along the throw: right, forward, up. One per rotation. */
    private static final double[][] SPOTS = {{0.14, 4.07, 12.7}, {0.43, 4.05, 12.7}, {0.05, 4.10, 12.6}, {0.28, 4.15, 12.9}};
    /** Ticks from the throw to the strike. */
    private static final int FLIGHT = 14;
    /** The ledge's two floors, over the pearl node: route y 86 and 87 against its 75. */
    private static final double LEDGE_LOW = 11.0;
    private static final double LEDGE_HIGH = 12.0;
    /** Most ticks from the ledge to the platform (his Speed 400: 15 to 27, the slowest walk 33). */
    private static final int CLIMB_MAX = 45;
    private static final Pattern CLIMBED = Pattern.compile("\\[ShortWalk\\] Walk gap onto #4 in New Trap: walk to \\S+ \\S+ \\S+ "
            + "ended - (.*?) \\(sprinted (\\d+) of (\\d+) tick");
    private static final Pattern FOUR = Pattern.compile("Node #4 \\S+ begins: player \\((-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+)\\)");

    // The server thread's while armed; the test arms and reads between runs.
    private static volatile double[] spot;
    private static volatile int pearls;
    private static volatile double restedUp;
    private static volatile double pearlY;
    private static volatile ServerPlayer him;
    private static Entity pearl;
    private static double[] from;
    private static int age;
    private static double lastY;
    private static int still;
    private static boolean listening;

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
        listen();
        int climbed = 0;
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                long mark = LogTap.mark();
                int before = failures.size();
                int jumps0 = jumps(ctx);
                arm(SPOTS[rot / 90]);
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                double up = restedUp;
                int thrown = pearls;
                arm(null);
                climbed += judge(rot, LogTap.since(mark), thrown, up, jumps(ctx) - jumps0, failures.size() == before,
                        failures) ? 1 : 0;
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            arm(null);
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        System.out.println("[" + NAME + "] climbed off the ledge in " + climbed + " of 4 New Trap runs");
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static boolean judge(int rot, List<String> log, int thrown, double up, int jumps, boolean played,
                                 List<String> failures) {
        String tag = "rot " + rot + ": ";
        int before = failures.size();
        if (thrown != 1) {
            failures.add(tag + thrown + " pearl(s) thrown, not exactly 1");
        }
        if (!(Math.abs(up - LEDGE_LOW) < 0.1 || Math.abs(up - LEDGE_HIGH) < 0.1)) {
            failures.add(tag + String.format(Locale.ROOT, "he came to rest %.2f over the pearl node, not on the ledge at %.0f or "
                    + "%.0f - this run tested nothing", up, LEDGE_LOW, LEDGE_HIGH));
        }
        int climbs = 0;
        int ticks = 0;
        String end = "no climb";
        double four = Double.NaN;
        for (String l : log) {
            Matcher m = CLIMBED.matcher(l);
            if (m.find()) {
                climbs++;
                end = m.group(1);
                ticks += Integer.parseInt(m.group(3));
            }
            m = FOUR.matcher(l);
            if (m.find() && Double.isNaN(four)) {
                four = Double.parseDouble(m.group(2)) - pearlY;
            }
        }
        if (climbs == 0 || !end.equals("arrived")) {
            failures.add(tag + "no climb onto #4 that got there (" + climbs + " begun, the last: " + end + ")");
        } else if (ticks > CLIMB_MAX) {
            failures.add(tag + "the climb took " + ticks + " ticks, over " + CLIMB_MAX);
        }
        if (jumps < 1) {
            failures.add(tag + "no jump was pressed");
        }
        if (Double.isNaN(four) || Math.abs(four - 14.0) > 0.1) {
            failures.add(tag + String.format(Locale.ROOT, "node #4 began %.2f over the pearl node, not standing on its platform "
                    + "at 14", four));
        }
        System.out.println(String.format(Locale.ROOT, "[%s] %s%s | rested %.2f over the pearl node | %d climb(s), %d tick(s), "
                + "%d jump(s), %s | #4 began %.2f over it", NAME, tag, played ? "route played" : "route FAILED", up,
                climbs, ticks, jumps, end, four));
        return failures.size() == before;
    }

    private static int jumps(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(WALK, "jumpsPressed"));
    }

    /** For the next route's first pearl; null: the listeners rest. */
    private static void arm(double[] at) {
        spot = null;
        him = null;
        pearl = null;
        pearls = 0;
        restedUp = Double.NaN;
        spot = at;
    }

    private static void listen() {
        if (listening) {
            return;
        }
        listening = true;
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // by its name: the constant's holder class differs between the two game versions
            if (spot == null || entity.tickCount != 0 || !entity.getType().getDescriptionId().endsWith(".ender_pearl")
                    || !(entity instanceof Projectile p) || !(p.getOwner() instanceof ServerPlayer sp)) {
                return;
            }
            if (pearls++ == 0) {
                pearl = entity;
                from = new double[]{sp.getX(), sp.getY(), sp.getZ(), sp.getYRot()};
                pearlY = sp.getY();
                age = 0;
                him = sp;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            double[] s = spot;
            if (him == null || s == null) {
                return;
            }
            age++;
            if (pearl != null) {
                pearl.discard();
                pearl = null;
            }
            if (age == FLIGHT) {
                double yc = Math.toRadians(90.0 * Math.round(from[3] / 90.0));
                double fx = -Math.sin(yc);
                double fz = Math.cos(yc);
                him.teleportTo(Math.floor(from[0]) + 0.5 - fz * s[0] + fx * s[1], from[1] + s[2],
                        Math.floor(from[2]) + 0.5 + fx * s[0] + fz * s[1]);
            } else if (age > FLIGHT && Double.isNaN(restedUp)) {
                // the server has him on the ground a tick before his feet are down: he rests once his height stays the same
                still = him.getY() == lastY ? still + 1 : 0;
                lastY = him.getY();
                if (still >= 2 && him.onGround() && lastY < from[1] + s[2] - 0.3) {
                    restedUp = lastY - from[1];
                }
            }
        });
    }
}
