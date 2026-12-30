package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The status HUD's "time to full clear" (mod cleartime-est-1230). {@code 1230-sim-clear-eta} and {@code -held}: Dungeons
 * Autopilot clears a whole recorded floor with mobs; the number the HUD shows is read every tick and held against the time
 * the run really took from there. {@code 1230-logic-clear-eta}: 16 recorded F7
 * clears through the mod's estimate and countdown, learning from finished runs, and the countdown's steps.
 */
public class SimClearEta1230Tests implements FabricClientGameTest {

    private static final String MAIN = "1230-sim-clear-eta";
    private static final String HELD = "1230-sim-clear-eta-held";
    private static final String LOGIC = "1230-logic-clear-eta";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    /** Seconds the shown number may be off on average over a run, and may climb in one tick. */
    private static final double MEAN_BOUND = 14.0;
    private static final double JUMP_BOUND = 2.0;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        if (!Scenario.skip(LOGIC)) {
            run(ctx, LOGIC, null);
        }
        if (!Scenario.skip(MAIN)) {
            run(ctx, MAIN, SimTttGaps1129Tests.FIXED_FLOOR);
        }
        if (!Scenario.skip(HELD)) {
            run(ctx, HELD, SimTttGaps1129Tests.LAST_FLOOR);
        }
    }

    private static void run(ClientGameTestContext ctx, String name, String floor) {
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(name, "Dungeons Autopilot is cheat-only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        if (floor != null) {
            if (SimMapTests.copyRoomsForOthers() < 20) {
                Scenario.skipped(name, "needs real room captures and room database");
                return;
            }
            Scenario.ensureRoomDatabase(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        }
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        String before = System.getProperty("testkit.mobfloorCode");
        try {
            if (floor == null) {
                logic(ctx, failures);
            } else {
                System.setProperty("testkit.mobfloorCode", floor);
                clear(ctx, name, failures, facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (floor != null) {
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                });
                if (before == null) {
                    System.clearProperty("testkit.mobfloorCode");
                } else {
                    System.setProperty("testkit.mobfloorCode", before);
                }
                ctx.waitTicks(2);
                SimMobFloorTests.leave(ctx);
            }
            String text = String.join("; ", failures) + (failures.isEmpty() ? "" : " | ") + facts;
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static void clear(ClientGameTestContext ctx, String name, List<String> failures, StringBuilder facts) {
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            failures.add("the floor did not load: " + problems);
            return;
        }
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        // A route of one look at a warpable spot in every room with secrets: the secret visits are planned and made.
        Map<String, com.google.gson.JsonObject> routes = new java.util.LinkedHashMap<>();
        for (SimAutopilotTests.Status room : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            com.google.gson.JsonObject route = room.unfound() > 0 ? SimAutopilotTests.routeFor(ctx, room) : null;
            if (route != null) {
                routes.put(room.name(), route);
            }
        }
        facts.append(routes.size()).append(" rooms with a route; ");
        SimAutoSecretTests.writeRoutes(ctx, routes);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            for (String off : new String[]{"setBloodFirst", "setDoPuzzles", "setQuizFirst", "setIceFillFirst",
                    "setAutoCrypt", "setMissedSecrets"}) {
                ModUnderTest.set(as, off, false);
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        List<double[]> seen = new ArrayList<>();   // {wall ms, the HUD's seconds}
        long end = 0;
        for (int t = 0; t < 9600 && end == 0; t++) {
            ctx.waitTicks(1);
            double[] now = ctx.computeOnClient(mc -> {
                Object plan = Mod.staticCall("autoroutes.RunPlan", "of",
                        Mod.enumValue("autoroutes.RunPlan$Source", "AUTOPILOT"));
                long ms = System.currentTimeMillis();
                boolean none = plan == null || ((List<?>) Mod.call(plan, "rooms")).isEmpty();
                return new double[]{ms, none ? -1 : (Double) Mod.call(plan, "secondsLeft", ms)};
            });
            if (now[1] >= 0) {
                seen.add(now);
            }
            if (t % 10 == 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("the run is over (")
                    || l.contains("[AutoSecret] stopped:"))) {
                end = (long) now[0];
            }
        }
        String why = LogTap.since(mark).stream().filter(l -> l.contains("the run is over (")
                || l.contains("[AutoSecret] stopped:")).findFirst().orElse("never ended");
        facts.append("ended: ").append(why.replaceAll("^.*?\\] (?=the run|stopped)", "")).append("; ");
        if (end == 0 || seen.size() < 200) {
            failures.add("premise: no full run to judge (" + seen.size() + " readings)");
            return;
        }
        long from = (long) seen.get(0)[0];
        double sum = 0;
        double signed = 0;
        double jump = 0;
        int n = 0;
        StringBuilder trace = new StringBuilder();
        double last = seen.get(0)[1];
        for (double[] s : seen) {
            double truth = Math.max(0, (end - s[0]) / 1000.0);
            sum += Math.abs(s[1] - truth);
            signed += s[1] - truth;
            jump = Math.max(jump, s[1] - last);
            last = s[1];
            if (n++ % 100 == 0) {
                trace.append(String.format(Locale.US, " %.0f/%.0f", s[1], truth));
            }
        }
        double mean = sum / n;
        facts.append(String.format(Locale.US, "run %.0f s, shown at start %.0f, mean error %.1f s (bias %+.1f), biggest "
                + "rise %.1f s; shown/real every 100 ticks:%s", (end - from) / 1000.0, seen.get(0)[1], mean, signed / n,
                jump, trace));
        if (mean > MEAN_BOUND) {
            failures.add(String.format(Locale.US, "mean error %.1f s over %.0f s", mean, MEAN_BOUND));
        }
        if (jump > JUMP_BOUND) {
            failures.add(String.format(Locale.US, "the number rose %.1f s in one step", jump));
        }
    }

    private static void logic(ClientGameTestContext ctx, List<String> failures) {
        JsonArray runs;
        try (var in = SimClearEta1230Tests.class.getResourceAsStream("/testkit-fixtures/cleartimes-f7-1230.json")) {
            runs = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject()
                    .getAsJsonArray("runs");
        } catch (Exception e) {
            throw new AssertionError("fixture cleartimes-f7-1230.json: " + e);
        }
        ctx.runOnClient(mc -> {
            Mod.staticCall("autosecret.ClearEta", "clearForTest");
            recorded(runs, failures);
            // His own runs replace the built-in figures: three runs of 200 s move the first reading off them.
            double builtIn = estimate(0, 20);
            for (int i = 0; i < 3; i++) {
                Mod.staticCall("autosecret.ClearEta", "record", "F7", 200.0,
                        List.of(new double[]{0, 20}, new double[]{1, 19}, new double[]{2, 18}));
            }
            double learned = estimate(0, 20);
            if (learned < builtIn + 40) {
                failures.add("three runs of 200 s left the reading at " + learned + " (built in " + builtIn + ")");
            }
            if (!Double.isNaN(estimate("F1", 0, 8, Double.NaN)) || estimate("F1", 0, 8, 33.0) != 33.0) {
                failures.add("a floor with no record does not show the plan's price");
            }
            Mod.staticCall("autosecret.ClearEta", "clearForTest");
            Object source = Mod.enumValue("autoroutes.RunPlan$Source", "AUTOPILOT");
            List<String> rooms = List.of("A", "B", "C");
            Mod.staticCall("autoroutes.RunPlan", "publish", source, rooms, null, 0, 30.0);
            Mod.staticCall("autoroutes.RunPlan", "publish", source, rooms, null, 1, 80.0);
            expect(failures, "a longer estimate does not leap", 30.0, left(source, 0));
            expect(failures, "it climbs a second a second toward it", 35.0, left(source, 5000));
            Mod.staticCall("autoroutes.RunPlan", "publish", source, rooms, null, 2, 5.0);
            expect(failures, "a shorter estimate does not drop at once", 30.0, left(source, 0));
            expect(failures, "it runs down four times as fast", 10.0, left(source, 5000));
            expect(failures, "never under a warp a room while rooms are left", 0.6, left(source, 60000));
            Mod.staticCall("autoroutes.RunPlan", "clear", source);
        });
    }

    private static double estimate(double elapsed, int left) {
        return estimate("F7", elapsed, left, Double.NaN);
    }

    private static double estimate(String floor, double elapsed, int left, double plan) {
        return (Double) Mod.staticCall("autosecret.ClearEta", "estimate", floor, elapsed, left, plan);
    }

    /** 16 of his recorded F7 clears, decision by decision, through the mod's estimate and its countdown. */
    private static void recorded(JsonArray runs, List<String> failures) {
        Object source = Mod.enumValue("autoroutes.RunPlan$Source", "AUTOPILOT");
        var ctor = Mod.cls("autoroutes.RunPlan$Snapshot").getDeclaredConstructors();
        var full = java.util.Arrays.stream(ctor).filter(k -> k.getParameterCount() == 7).findFirst().orElseThrow();
        full.setAccessible(true);
        double[] at = {0, 0.5, 0.85};
        double[] abs = new double[3];
        double[] bias = new double[3];
        double[] then = new double[3];
        double leap = 0;
        for (var element : runs) {
            JsonObject run = element.getAsJsonObject();
            double took = run.get("took").getAsDouble();
            JsonArray decisions = run.getAsJsonArray("decisions");
            List<Object> plans = new ArrayList<>();
            Object before = null;
            for (var d : decisions) {
                JsonArray row = d.getAsJsonArray();
                long ms = 1_000_000 + Math.round(row.get(0).getAsDouble() * 1000);
                int left = row.get(1).getAsInt();
                double shown = before == null ? Double.NaN : (Double) Mod.call(before, "secondsLeft", ms);
                double eta = estimate(row.get(0).getAsDouble(), left);
                try {
                    Object next = full.newInstance(source, java.util.Collections.nCopies(left, "Room"), List.of(), 0,
                            eta, ms, shown);
                    if (before != null) {
                        leap = Math.max(leap, Math.abs((Double) Mod.call(next, "secondsLeft", ms) - shown));
                    }
                    before = next;
                } catch (ReflectiveOperationException e) {
                    throw new RuntimeException(e);
                }
                plans.add(before);
            }
            for (int k = 0; k < 3; k++) {
                double second = Math.floor(took * at[k]);
                int i = 0;
                while (i + 1 < decisions.size() && decisions.get(i + 1).getAsJsonArray().get(0).getAsDouble() <= second) {
                    i++;
                }
                JsonArray row = decisions.get(i).getAsJsonArray();
                double truth = took - second;
                double now = (Double) Mod.call(plans.get(i), "secondsLeft", 1_000_000 + Math.round(second * 1000));
                abs[k] += Math.abs(now - truth) / runs.size();
                bias[k] += (now - truth) / runs.size();
                then[k] += Math.abs(Math.max(0, row.get(2).getAsDouble() - (second - row.get(0).getAsDouble())) - truth)
                        / runs.size();
            }
        }
        double[] bound = {8, 9, 7.5};
        String[] names = {"start", "half", "85%"};
        for (int k = 0; k < 3; k++) {
            System.out.println(String.format(Locale.US, "[%s] %s: mean error %.1f s (bias %+.1f), shown then %.1f s",
                    LOGIC, names[k], abs[k], bias[k], then[k]));
            if (abs[k] > bound[k] || Math.abs(bias[k]) > 3) {
                failures.add(String.format(Locale.US, "%s: mean error %.1f s, bias %+.1f", names[k], abs[k], bias[k]));
            }
        }
        System.out.println(String.format(Locale.US, "[%s] biggest step at a decision %.2f s", LOGIC, leap));
        if (leap > 3) {
            failures.add("the number leapt " + leap + " s at a decision");
        }
    }

    private static double left(Object source, long after) {
        Object plan = Mod.staticCall("autoroutes.RunPlan", "of", source);
        return (Double) Mod.call(plan, "secondsLeft", (Long) Mod.call(plan, "atMs") + after);
    }

    private static void expect(List<String> failures, String what, double want, double got) {
        System.out.println("[" + LOGIC + "] " + what + ": " + got);
        if (Math.abs(want - got) > 0.3) {
            failures.add(what + ": " + got + ", want " + want);
        }
    }
}
