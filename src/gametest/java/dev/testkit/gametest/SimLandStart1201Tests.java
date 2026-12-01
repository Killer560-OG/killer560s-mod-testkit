package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;

/**
 * Mod landcast-1201 (ledger item 4, Dungeons Autopilot half): the route a start-node trip ends on starts on the trip's last
 * warp while the server has not answered it ({@code Start On Predicted Landing}), 2 to 3 ticks sooner per trip.
 * <b>1201-sim-ap-landstart</b>: Dungeons Autopilot on SimEntranceExit1126Tests' seeded floor for {@link #AP_TICKS} ticks, twice
 * on the same seed, the switch off and then on. A probe at the END of every tick dates each route start
 * ({@code RouteExecutor.starts}) from the last warp the trip sent ({@code ClearExecutor.hopSendTicks}); only a start within
 * {@link #NEAR} ticks of a warp counts as a trip's. Pass: both runs have at least {@link #MIN_STARTS} such starts, the on run
 * started routes on a landing in flight ({@code ClearExecutor.arrivalsAhead}, origin none) at least {@link #MIN_AHEAD} times,
 * its mean gap is at least one tick under the off run's, and it drew no more server corrections than the off run plus
 * {@link #EXTRA_CORRECTIONS}. Prints both gap histograms. A jar without the switch fails on the missing counter.
 * On a legit jar the row passes by checking Auto Clear refuses to start.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimLandStart1201Tests implements FabricClientGameTest {

    private static final String CASE = "1201-sim-ap-landstart";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String ROUTES = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final int AP_TICKS = 20 * 90;
    private static final int MIN_STARTS = 4;
    private static final int MIN_AHEAD = 2;
    private static final int NEAR = 8;
    private static final int EXTRA_CORRECTIONS = 1;

    private static boolean registered;
    private static boolean on;
    private static int lastStarts = -1;
    private static int starts;
    private static long gapTicks;
    private static final Map<Integer, Integer> GAPS = new TreeMap<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE) || System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            boolean busy = ctx.computeOnClient(mc -> {
                ModUnderTest.staticCall(AUTO, "start");
                return (Boolean) ModUnderTest.staticCall(AUTO, "isBusy");
            });
            finish(busy ? "legit jar: Auto Clear started" : null, "legit jar: Auto Clear is cheat-only and did not start");
            return;
        }
        try {
            run(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            finish("threw " + t, "");
        }
    }

    private static void run(ClientGameTestContext ctx) {
        LogTap.install();
        ctx.runOnClient(mc -> install());
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            Object cfg = ModUnderTest.config(AC_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            Object w = ModUnderTest.enumValue(AC_CONFIG + "$Weapon", "HYPERION");
            ModUnderTest.call(cfg, "setWeapon", new Class<?>[]{w.getClass()}, new Object[]{w});
        });
        List<String> problems = new ArrayList<>();
        String[] shape = new String[2];
        int[] startsBy = new int[2];
        long[] gapBy = new long[2];
        int[] corrBy = new int[2];
        int[] aheadBy = new int[2];
        for (int pass = 0; pass < 2; pass++) {
            boolean switchOn = pass == 1;
            int ahead0 = counter(ctx, EXEC, "arrivalsAhead");
            int corr0 = counter(ctx, EXEC, "serverCorrections");
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartOnLanding", switchOn));
            try {
                if (SimEntranceExit1126Tests.stage(ctx, SimEntranceExit1126Tests.SEED + 1, problems) == null) {
                    finish(String.join("; ", problems), "floor not staged");
                    return;
                }
                ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
                ctx.waitTicks(40);
                ctx.runOnClient(mc -> {
                    GAPS.clear();
                    starts = 0;
                    gapTicks = 0;
                    lastStarts = -1;
                    on = true;
                    SimEntranceExit1126Tests.setTicksLeft(1);
                });
                for (int i = 0; i < AP_TICKS / 20; i++) {
                    ctx.waitTicks(20);
                    if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning")) && i > 5) {
                        break;
                    }
                }
            } finally {
                ctx.runOnClient(mc -> {
                    on = false;
                    ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.staticCall(AUTO, "cancel");
                    if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                                new Object[]{"test over", true});
                    }
                });
                SimEntranceExit1126Tests.leave(ctx);
            }
            int p = pass;
            startsBy[p] = ctx.computeOnClient(mc -> starts);
            gapBy[p] = ctx.computeOnClient(mc -> gapTicks);
            shape[p] = ctx.computeOnClient(mc -> "switch " + (switchOn ? "ON" : "off") + ": " + starts + " route starts after a warp, gap ticks "
                    + gapTicks + ", histogram " + GAPS);
            aheadBy[p] = counter(ctx, EXEC, "arrivalsAhead") - Math.max(ahead0, 0);
            corrBy[p] = counter(ctx, EXEC, "serverCorrections") - Math.max(corr0, 0);
            System.out.println("[" + CASE + "] " + shape[p] + ", routes started on a landing in flight " + aheadBy[p]
                    + ", server corrections " + corrBy[p]);
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setStartOnLanding", false));
        double off = startsBy[0] == 0 ? 0 : gapBy[0] / (double) startsBy[0];
        double onMean = startsBy[1] == 0 ? 0 : gapBy[1] / (double) startsBy[1];
        if (startsBy[0] < MIN_STARTS || startsBy[1] < MIN_STARTS) {
            problems.add("route starts after a trip's warp: off " + startsBy[0] + ", on " + startsBy[1] + ", want at least " + MIN_STARTS);
        }
        if (counter(ctx, EXEC, "arrivalsAhead") < 0) {
            problems.add("this jar has no Start On Predicted Landing (no arrivalsAhead counter)");
        } else if (aheadBy[1] < MIN_AHEAD) {
            problems.add("routes started on a landing in flight with the switch on: " + aheadBy[1] + ", want at least " + MIN_AHEAD);
        }
        if (aheadBy[0] > 0) {
            problems.add("the switch was off and " + aheadBy[0] + " route(s) still started on a landing in flight");
        }
        if (off - onMean < 1.0) {
            problems.add(String.format(java.util.Locale.US, "mean ticks from a trip's last warp to its route start: off %.2f, on %.2f, want at least 1 less", off, onMean));
        }
        if (corrBy[1] > corrBy[0] + EXTRA_CORRECTIONS) {
            problems.add("server corrections off " + corrBy[0] + ", on " + corrBy[1]);
        }
        finish(problems.isEmpty() ? null : String.join("; ", problems), String.format(java.util.Locale.US,
                "mean gap off %.2f -> on %.2f ticks over %d / %d starts; %s | %s; on-run landings started ahead %d, corrections %d / %d",
                off, onMean, startsBy[0], startsBy[1], shape[0], shape[1], aheadBy[1], corrBy[0], corrBy[1]));
    }

    private static void install() {
        if (registered) {
            return;
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SimLandStart1201Tests::probe);
    }

    private static void probe(Minecraft mc) {
        if (!on || mc.player == null) {
            return;
        }
        try {
            int s = (Integer) ModUnderTest.staticCall(ROUTES, "starts");
            if (lastStarts < 0) {
                lastStarts = s;
                return;
            }
            if (s == lastStarts) {
                return;
            }
            lastStarts = s;
            long tick = (Long) ModUnderTest.staticCall(EXEC, "clientTick");
            @SuppressWarnings("unchecked")
            List<Long> hops = (List<Long>) ModUnderTest.staticCall(EXEC, "hopSendTicks");
            if (hops.isEmpty()) {
                return;
            }
            long gap = tick - hops.get(hops.size() - 1);
            if (gap >= 0 && gap <= NEAR) {
                starts++;
                gapTicks += gap;
                GAPS.merge((int) gap, 1, Integer::sum);
            }
        } catch (RuntimeException e) {
            // a jar without the probe's reads: nothing counted
        }
    }

    private static int counter(ClientGameTestContext ctx, String cls, String name) {
        return ctx.computeOnClient(mc -> {
            try {
                return ((Number) ModUnderTest.staticCall(cls, name)).intValue();
            } catch (RuntimeException | Error e) {
                return -1;
            }
        });
    }

    private static void finish(String failure, String detail) {
        boolean pass = failure == null;
        String text = pass ? detail : failure + " | " + detail;
        System.out.println("[" + CASE + "] " + (pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(CASE);
        Report.caseFinished(CASE, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(CASE);
    }
}
