package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 1224-sim-autosecret-stale-sweep: an Autopilot run ends while it sweeps (with trap points given up), then a plain Auto
 * Secret run with Fastest Total + Skip Unneeded Secrets must still leave the unneeded rooms out. The two statics are set as
 * the run sets them; it ends by the real stop.
 */
public final class SimStaleSweep1224Tests implements FabricClientGameTest {
    private static final String NAME = "1224-sim-autosecret-stale-sweep";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SCORE_CONFIG = "com.killer560.hub.scorecalc.ScoreCalculatorConfig";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String SCORE = "autosecret.AutopilotScore";
    private static final String SKIPPING = "[AutoSecret] skipping the secrets of";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "Dungeons Autopilot is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean scoreWasOn = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(SCORE_CONFIG), "isEnabled"));
        boolean routesWereOn = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(AR_CONFIG), "isEnabled"));
        Path routesFile = ctx.computeOnClient(mc -> (Path) ModUnderTest.staticCall(STORE, "routesFile"));
        String routesBefore = read(routesFile);
        String floorBefore = System.getProperty("testkit.mobfloorCode", "");
        String fail = null;
        String detail = "";
        try {
            if (floorBefore.isBlank()) {
                System.setProperty("testkit.mobfloorCode", SimAcBloodFirst1118Tests.FIXED_FLOOR);
            }
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", true);
            });
            detail = run(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            fail = String.valueOf(t.getMessage());
        } finally {
            stop(ctx);
            SimMobFloorTests.leave(ctx);
            if (floorBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                Mod.staticCall(SCORE, "setSweep", false);
                Mod.staticCall(SCORE, "setUndone", 0);
                Object as = ModUnderTest.config(AS_CONFIG);
                ModUnderTest.set(as, "setSkipUnneededSecrets", false);
                paul("AUTO");
                ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", routesWereOn);
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", scoreWasOn);
                mc.options.renderDistance().set(renderBefore);
                try {
                    if (routesBefore == null) {
                        Files.deleteIfExists(routesFile);
                    } else {
                        Files.writeString(routesFile, routesBefore, StandardCharsets.UTF_8);
                    }
                } catch (Exception ignored) {
                    // the sandbox is emptied next start anyway
                }
                ModUnderTest.staticCall(STORE, "reload");
            });
        }
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, fail == null ? "PASS" : "FAIL", "n/a (singleplayer)", fail == null ? detail : fail,
                List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (fail != null) {
            throw new AssertionError(NAME + ": " + fail);
        }
    }

    private String run(ClientGameTestContext ctx) throws AssertionError {
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        check(ctx.computeOnClient(mc -> mc.level != null), "the floor did not load: " + problems);
        Map<String, JsonObject> routes = new HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.unfound() > 0 && !SimAutopilotTests.strands(s.name())) {
                JsonObject route = SimAutopilotTests.routeFor(ctx, s);
                if (route != null) {
                    routes.put(s.name(), route);
                }
            }
        }
        SimAutopilotTests.writeRoutes(ctx, routes);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            set(as, "setMode", "Mode", "SOLO_300");
            set(as, "setRoomPlan", "RoomPlan", "FASTEST_TOTAL");
            ModUnderTest.set(as, "setSkipUnneededSecrets", true);
            ModUnderTest.set(as, "setAutoClearRooms", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setChatFeedback", true);
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", true);
            paul("FORCE_ON");
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        // Bonus 17 (crypts, mimic, Paul) and half the secrets in hand: the S+ needs only a few more.
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 5; i++) {
                ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
            }
            ModUnderTest.staticCall(SIM_SCORE, "mimicKilled");
            int half = (int) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal") / 2;
            for (int i = 0; i < half; i++) {
                ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{}, new Object[]{});
            }
        });
        ctx.waitTicks(40);   // the tab line the score reads

        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")), "Autopilot refused to start");
        ctx.runOnClient(mc -> {
            Mod.staticCall(SCORE, "setSweep", true);
            Mod.staticCall(SCORE, "setUndone", 10);
        });
        stop(ctx);
        ctx.waitTicks(20);
        boolean left = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(SCORE, "sweeping"));
        // 45 needed + 1 margin - 40 found with nothing given up (1129-logic-autopilot-score-overshoot's state).
        int useful = ctx.computeOnClient(mc -> usefulOfHisState());

        long mark = LogTap.mark();
        check(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start")), "Auto Secret refused to start");
        String skipped = null;
        for (int t = 0; t < 200 && skipped == null; t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                if (l.contains(SKIPPING)) {
                    skipped = l.substring(l.indexOf(SKIPPING));
                }
            }
        }
        check(skipped != null && !left && useful == 6, "after a stopped Autopilot run: sweeping=" + left
                + ", useful secrets of a fixed state " + useful + " (6 wanted), plain run "
                + (skipped == null ? "skipped nothing" : "said: " + skipped));
        return skipped;
    }

    private static int usefulOfHisState() {
        try {
            Class<?>[] sig = new Class<?>[11];
            sig[0] = String.class;
            for (int i = 1; i < 11; i++) {
                sig[i] = int.class;
            }
            Object s = Mod.cls(SCORE + "$State").getConstructor(sig).newInstance("F7", 33, 30, 58, 40, 9, 0, 0, 100, 274, 5);
            return (Integer) Mod.staticCall(SCORE, "usefulSecrets", s);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    private static void set(Object cfg, String setter, String type, String value) {
        Object v = ModUnderTest.enumValue(AS_CONFIG + "$" + type, value);
        ModUnderTest.call(cfg, setter, new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static void paul(String mode) {
        Object v = ModUnderTest.enumValue(SCORE_CONFIG + "$PaulMode", mode);
        ModUnderTest.call(ModUnderTest.config(SCORE_CONFIG), "setPaulMode", new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
