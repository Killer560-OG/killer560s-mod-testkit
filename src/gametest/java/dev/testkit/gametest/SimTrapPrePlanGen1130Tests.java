package dev.testkit.gametest;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * 1130-sim-trap-preplan-gen (trap-preplan-1130): NOT a check - the generator of the mod's
 * {@code assets/killer560smod/autotrap/preplans.bin} (mod tools/trap-preplans/README.md). For each trap and rotation the
 * bundled route is played in the sim until its first PATH pair begins (Old Trap: after #1's Superboom), the route is
 * stopped and Auto Routes turned off, and the mod's dev tool {@code Ap3TrapPrePlanGen} runs: in rotation 0 it searches
 * every PATH pair for every speed, in every rotation it replays the kept plans in that rotation's world. At the end it
 * packs the table into env {@code TESTKIT_PREPLAN_OUT} (a file path). Env: {@code TESTKIT_PREPLAN_LO}/{@code _HI}
 * (speeds, default 100/700), {@code _THREADS} (default 10), {@code _BUDGET} (search budget scale, default 1.0),
 * {@code TESTKIT_PREPLAN_TRAPS} (default "New Trap,Old Trap"); {@code TESTKIT_PREPLAN_MERGE} (any value) keeps the jar's
 * bundled walks for every pair and speed this run did not search or found longer.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPrePlanGen1130Tests implements FabricClientGameTest {

    private static final String NAME = "1130-sim-trap-preplan-gen";
    private static final String GEN = "com.killer560.hub.ap3.Ap3TrapPrePlanGen";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        String out = System.getenv("TESTKIT_PREPLAN_OUT");
        if (out == null) {
            Scenario.skipped(NAME, "a generator: set TESTKIT_PREPLAN_OUT to run it");
            return;
        }
        int lo = env("TESTKIT_PREPLAN_LO", 100);
        int hi = env("TESTKIT_PREPLAN_HI", 700);
        int threads = env("TESTKIT_PREPLAN_THREADS", 10);
        double budget = System.getenv("TESTKIT_PREPLAN_BUDGET") == null ? 1.0
                : Double.parseDouble(System.getenv("TESTKIT_PREPLAN_BUDGET").trim());
        String traps = System.getenv("TESTKIT_PREPLAN_TRAPS") == null ? "New Trap,Old Trap" : System.getenv("TESTKIT_PREPLAN_TRAPS");
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            for (String trap : traps.split(",")) {
                for (int rot = 0; rot < 360; rot += 90) {
                    final int r = rot;
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap.trim(), rot, (c, f, t, rr, tag, north) ->
                            gen(c, f, t, r, tag, lo, hi, threads, budget));
                }
            }
            String line = ctx.computeOnClient(mc -> {
                try {
                    return (String) ModUnderTest.staticCall(GEN, "pack", new Class<?>[]{Path.class, boolean.class},
                            new Object[]{Path.of(out), System.getenv("TESTKIT_PREPLAN_MERGE") != null});
                } catch (Exception e) {
                    return "pack failed: " + e;
                }
            });
            System.out.println("[" + NAME + "] packed: " + line);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static int env(String k, int d) {
        String v = System.getenv(k);
        return v == null ? d : Integer.parseInt(v.trim());
    }

    private static void gen(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag, int lo,
                            int hi, int threads, double budget) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", true));
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        int room = -1;
        for (int i = 0; i < 300 && room < 0; i++) {
            room = ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(ModUnderTest.staticCall(LAYOUT, "capture"), trap));
            ctx.waitTicks(1);
        }
        if (room < 0) {
            failures.add(tag + ": the map does not know " + trap);
            return;
        }
        final int trapRoom = room;
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), trapRoom}));
        String first = trap.equals("New Trap") ? "Node #1 " : "Node #2 ";
        boolean began = false;
        for (int t = 0; t < 1200 && warping && !began; t++) {
            ctx.waitTicks(1);
            began = LogTap.since(mark).stream().anyMatch(l -> l.contains(first) && l.contains(" begins: player ("));
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(ROUTE_EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test: preplan gen"});
            ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", false);
        });
        if (!began) {
            failures.add(tag + ": the route never reached its first PATH pair (warping " + warping + ")");
            return;
        }
        ctx.waitTicks(20);
        String probe = System.getenv("TESTKIT_PREPLAN_PROBE");
        String started = probe != null ? (rot != 0 ? "skipped" : ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(GEN,
                "probe", new Class<?>[]{net.minecraft.client.Minecraft.class, net.minecraft.client.player.LocalPlayer.class,
                        String.class, double.class}, new Object[]{mc, mc.player, probe, budget})))
                : ctx.computeOnClient(mc -> rot == 0
                ? (String) ModUnderTest.staticCall(GEN, "plan", new Class<?>[]{net.minecraft.client.Minecraft.class,
                        net.minecraft.client.player.LocalPlayer.class, int.class, int.class, int.class, double.class},
                new Object[]{mc, mc.player, lo, hi, threads, budget})
                : (String) ModUnderTest.staticCall(GEN, "verify", new Class<?>[]{net.minecraft.client.Minecraft.class,
                        net.minecraft.client.player.LocalPlayer.class, int.class}, new Object[]{mc, mc.player, threads}));
        System.out.println("[" + NAME + "] " + tag + ": " + started);
        if (started.equals("skipped")) {
            return;
        }
        if (!started.startsWith("started")) {
            failures.add(tag + ": " + started);
            return;
        }
        for (int t = 0; t < 20 * 60 * 120; t++) {
            ctx.waitTicks(20);
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(GEN, "busy"))) {
                break;
            }
            if (t % 60 == 0) {
                System.out.println("[" + NAME + "] " + tag + ": " + ctx.computeOnClient(mc -> ModUnderTest.staticCall(GEN, "status")));
            }
        }
        String st = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(GEN, "status"));
        System.out.println("[" + NAME + "] " + tag + ": " + st);
        if (st.startsWith("failed")) {
            failures.add(tag + ": " + st);
        }
    }
}
