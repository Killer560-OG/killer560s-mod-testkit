package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * New Trap's exit, PATH #7 -> #8 (a PATH pair with a WALK on #8's tile), in four rotations. Counts, per rotation, the
 * ticks the leg took, the ticks the player was against a wall (horizontal collision), the ticks he stood still on the
 * ground and the live re-plans inside the leg, and fails over the limits. 1205-sim-newtrap-hisroute runs the same on his own
 * route (16-block exit, a saved walk planned at another speed).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapExitWall1203Tests implements FabricClientGameTest {

    static final String NAME = "1203-sim-trap-exit-wall";
    private static final String PAIR = "[TrapWalk] Path #7 -> #8 in New Trap";
    static final int MAX_LEG = Integer.getInteger("tk.trapwall.maxLeg", 75);
    static final int MAX_WALL = Integer.getInteger("tk.trapwall.maxWall", 3);
    static final int MAX_STAND = Integer.getInteger("tk.trapwall.maxStand", 2);
    static final int MAX_REPLANS = Integer.getInteger("tk.trapwall.maxReplans", 0);

    /** A walk that would not carry from where he stands aligns onto its start first: at most once a case, this many ticks. */
    static final int LEAD_TICKS = Integer.getInteger("tk.trapwall.leadTicks", 12);
    private static final String LEAD = "aligning onto it, then playing it";

    private static boolean armed;
    private static boolean inLeg;
    private static int wall, stand, replans;
    private static double lx, ly, lz;
    private static long seen;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        runCase(ctx, NAME, SimTrapExit1202Tests::installExitRoute, MAX_LEG, List.of());
    }

    /** The whole case for one route: {@code mustLog} lines must each appear at least once over the four rotations. */
    static void runCase(ClientGameTestContext ctx, String name, Supplier<String> install, int maxLeg, List<String> mustLog) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(name)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, name);
        if (renderBefore == null) {
            return;
        }
        arm();
        List<String> failures = new ArrayList<>();
        List<String> all = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            String own = ctx.computeOnClient(mc -> install.get());
            System.out.println("[" + name + "] New Trap with a PATH exit: " + own);
            if (!own.startsWith("ok")) {
                failures.add("could not install the New Trap PATH-exit route (" + own + ")");
            } else {
                for (int rot = 0; rot < 360; rot += 90) {
                    all.addAll(legRun(ctx, failures, name, rot, maxLeg));
                }
                long leads = all.stream().filter(l -> l.contains(PAIR) && l.contains(LEAD)).count();
                if (leads > 1) {
                    failures.add("aligned onto the saved walk's start in " + leads + " rotations (the walk planned from where he stands was not kept)");
                }
                for (String want : mustLog) {
                    if (all.stream().noneMatch(l -> l.contains(want))) {
                        failures.add("never logged \"" + want + "\"");
                    }
                }
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"),
                    "remove", new Class<?>[]{String.class}, new Object[]{"New Trap"}));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    /** One client-tick sampler for the whole case: it reads only the log lines since its last look, and the player. */
    private static void arm() {
        if (armed) {
            return;
        }
        armed = true;
        seen = LogTap.mark();
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            for (String l : LogTap.since(seen)) {
                if (l.contains(PAIR + ": walk starts")) {
                    inLeg = true;
                    wall = 0;
                    stand = 0;
                    replans = 0;
                    lx = Double.NaN;
                } else if (legEnds(l)) {
                    inLeg = false;
                } else if (inLeg && l.contains("[TrapWalk] re-plan:")) {
                    replans++;
                }
            }
            seen = LogTap.mark();
            var p = mc.player;
            if (!inLeg || p == null) {
                return;
            }
            // A plan may run flush along a wall: the same walk reads 0 or 4 such ticks by rotation with the same end. Count
            // only the ticks a block really stops him.
            if (p.horizontalCollision && !p.minorHorizontalCollision) {
                wall++;
            }
            if (!Double.isNaN(lx) && p.onGround() && Math.hypot(p.getX() - lx, p.getZ() - lz) < 0.03 && Math.abs(p.getY() - ly) < 0.01) {
                stand++;
            }
            lx = p.getX();
            ly = p.getY();
            lz = p.getZ();
        });
    }

    /** The pair's walk got there, or it had him out of the room before its end and Auto Trap ended the route. */
    private static boolean legEnds(String l) {
        return l.contains(PAIR + ": walk ends") || l.contains(PAIR + ": walk stopped") && l.contains("(left the trap room)");
    }

    private static List<String> legRun(ClientGameTestContext ctx, List<String> failures, String name, int rot, int maxLeg) {
        long mark = LogTap.mark();
        int before = failures.size();
        wall = 0;
        stand = 0;
        replans = 0;
        SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
        List<String> lines = LogTap.since(mark);
        int leg = -1;
        for (String l : lines) {
            if (legEnds(l)) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("after (\\d+) tick").matcher(l);
                if (m.find()) {
                    leg = Integer.parseInt(m.group(1));
                }
            }
        }
        long ranOut = lines.stream().filter(l -> l.contains(PAIR) && l.contains("the plan ran out")).count();
        int lead = lines.stream().anyMatch(l -> l.contains(PAIR) && l.contains(LEAD)) ? LEAD_TICKS : 0;
        String res = "New Trap r" + rot + " exit leg: " + leg + " ticks, on a wall " + wall + ", standing " + stand
                + ", ran out " + ranOut + ", live re-plans " + replans + (lead > 0 ? ", aligned onto the walk's start first" : "");
        System.out.println("[" + name + "] " + res);
        if (failures.size() == before && (leg < 0 || leg > maxLeg + lead || wall > MAX_WALL || stand > MAX_STAND + lead || replans > MAX_REPLANS
                || ranOut > 0)) {
            failures.add(res);
        }
        return lines;
    }
}
