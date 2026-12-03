package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import java.util.ArrayList;
import java.util.List;

/**
 * trapwall-1203 (killer560 12-03: "the traps are very slow they always run into the wall trying to leave the room").
 * His own New Trap exit, PATH #7 -> #8, in four rotations: its saved walk stops 10 blocks short, then he stood for a live
 * re-plan and walked the last blocks in pieces (63-94 ticks in his 12-02/12-03 runs, 10 ticks pressed on a wall). Counts, per
 * rotation, the ticks the leg took, the ticks the player was against a wall (horizontal collision) and the ticks he stood
 * still on the ground inside the leg, and fails over the limits.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapExitWall1203Tests implements FabricClientGameTest {

    static final String NAME = "1203-sim-trap-exit-wall";
    private static final String PAIR = "[TrapWalk] Path #7 -> #8 in New Trap";
    /** Limits: ticks of the leg, ticks on a wall, ticks standing, live re-plans. His base jar: 64-94 ticks, 6-14 standing, 8-13 on a wall, a re-plan every run (12-02/12-03 logs); the fixed leg is a free run. */
    static final int MAX_LEG = Integer.getInteger("tk.trapwall.maxLeg", 75);
    static final int MAX_WALL = Integer.getInteger("tk.trapwall.maxWall", 3);
    static final int MAX_STAND = Integer.getInteger("tk.trapwall.maxStand", 2);
    static final int MAX_REPLANS = Integer.getInteger("tk.trapwall.maxReplans", 0);

    private static boolean armed;
    private static boolean inLeg;
    private static int wall, stand;
    private static double lx, ly, lz;
    private static long seen;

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
        arm();
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            String own = ctx.computeOnClient(mc -> SimTrapExit1202Tests.installExitRoute());
            System.out.println("[" + NAME + "] New Trap with a PATH exit: " + own);
            if (!own.startsWith("ok")) {
                failures.add("could not install the New Trap PATH-exit route (" + own + ")");
            } else {
                for (int rot = 0; rot < 360; rot += 90) {
                    legRun(ctx, failures, rot);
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
        System.out.println("[" + NAME + "] PASS");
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
                    lx = Double.NaN;
                } else if (l.contains(PAIR + ": walk ends")) {
                    inLeg = false;
                }
            }
            seen = LogTap.mark();
            var p = mc.player;
            if (!inLeg || p == null) {
                return;
            }
            if (p.horizontalCollision) {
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

    private static void legRun(ClientGameTestContext ctx, List<String> failures, int rot) {
        long mark = LogTap.mark();
        int before = failures.size();
        wall = 0;
        stand = 0;
        SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
        List<String> lines = LogTap.since(mark);
        int leg = -1;
        for (String l : lines) {
            if (l.contains(PAIR + ": walk ends")) {
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("after (\\d+) tick").matcher(l);
                if (m.find()) {
                    leg = Integer.parseInt(m.group(1));
                }
            }
        }
        long replans = lines.stream().filter(l -> l.contains("[TrapWalk] re-plan:")).count();
        long ranOut = lines.stream().filter(l -> l.contains(PAIR) && l.contains("the plan ran out")).count();
        String res = "New Trap r" + rot + " exit leg: " + leg + " ticks, on a wall " + wall + ", standing " + stand
                + ", ran out " + ranOut + ", live re-plans " + replans;
        System.out.println("[" + NAME + "] " + res);
        if (failures.size() == before && (leg < 0 || leg > MAX_LEG || wall > MAX_WALL || stand > MAX_STAND || replans > MAX_REPLANS
                || ranOut > 0)) {
            failures.add(res);
        }
    }
}
