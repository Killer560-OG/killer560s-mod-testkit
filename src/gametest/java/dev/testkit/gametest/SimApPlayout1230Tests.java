package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.SuiteVerdict;
import dev.testkit.harness.Report;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1230-sim-everymap-playout}: on a real sim floor in Solo 300 every decision weighs the run played on against the plan's own order, takes
 * the one that ends sooner, and goes to that one's first room.
 */
@SuppressWarnings("UnstableApiUsage")
public class SimApPlayout1230Tests implements FabricClientGameTest {
    private static final String NAME = "1230-sim-everymap-playout";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String ASC = "autosecret.AutoSecretConfig";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final Pattern WEIGHED = Pattern.compile("\\[Autopilot] (the plan's own order stays|the run played on ends sooner): (.*) \\| (.*)$");
    private static final Pattern ENDS = Pattern.compile("all in ([\\d.]+) s, the plan's order ([\\d.]+|NaN) s");
    private static final Pattern PICK = Pattern.compile("decide \\(.*?\\| pick (SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/");
    private static final int DECISIONS = 14;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "the Dungeons Autopilot is cheat build only");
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
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        Path routesFile = ctx.computeOnClient(mc -> (Path) ModUnderTest.staticCall(STORE, "routesFile"));
        String routesBefore = read(routesFile);
        String floorBefore = System.getProperty("testkit.mobfloorCode", "");
        Deque<AutoCloseable> back = new ArrayDeque<>();
        String fail = null;
        String detail = "";
        try {
            System.setProperty("testkit.mobfloorCode", SimAcBloodFirst1118Tests.FIXED_FLOOR);
            ctx.runOnClient(mc -> settings(back));
            detail = run(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            fail = String.valueOf(t.getMessage());
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true}));
            ctx.waitTicks(5);
            SimMobFloorTests.leave(ctx);
            if (floorBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", floorBefore);
            }
            ctx.runOnClient(mc -> {
                while (!back.isEmpty()) {
                    try {
                        back.pop().close();
                        if (back.isEmpty()) {
                            if (routesBefore == null) {
                                Files.deleteIfExists(routesFile);
                            } else {
                                Files.writeString(routesFile, routesBefore, StandardCharsets.UTF_8);
                            }
                        }
                    } catch (Exception e) {
                        e.printStackTrace(System.out);
                    }
                }
                ModUnderTest.staticCall(STORE, "reload");
            });
        }
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, fail == null ? "PASS" : "FAIL", "n/a (singleplayer)", fail == null ? detail : fail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (fail != null) {
            throw new AssertionError(NAME + ": " + fail);
        }
    }

    private static void settings(Deque<AutoCloseable> back) {
        back.push(Mod.with("scorecalc.ScoreCalculatorConfig", "Enabled", true));
        back.push(Mod.with(ASC, "Mode", Mod.enumValue(ASC + "$Mode", "SOLO_300")));
        back.push(Mod.with(ASC, "BloodRush", Mod.enumValue(ASC + "$BloodRush", "NONE")));
        back.push(Mod.with(ASC, "SkipUnneededSecrets", true));
        back.push(Mod.with(ASC, "AutoEnable", false));
        back.push(Mod.with(ASC, "DoPuzzles", false));
        back.push(Mod.with(ASC, "InstaClear", false));
        back.push(Mod.with(ASC, "SaveRoomBeforeBlood", false));
        back.push(Mod.with(ASC, "ClearBeforeSecret", false));
        back.push(Mod.with(ASC, "AutoCrypt", false));
        back.push(Mod.with(ASC, "AutoClearRooms", true));
        back.push(Mod.with(ASC, "ChatFeedback", true));
        back.push(Mod.with("autoroutes.AutoRoutesConfig", "Enabled", true));
        back.push(Mod.with("autoroutes.AutoRoutesConfig", "LegitMode", false));
        back.push(Mod.with("autoclear.AutoClearConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "InteractiveMapEnabled", true));
    }

    @SuppressWarnings("unchecked")
    private static String run(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        check(ctx.computeOnClient(mc -> mc.level != null), "the floor did not load: " + problems);
        ctx.runOnClient(mc -> {
            for (int cell : (List<Integer>) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobFloor", "witherDoorCellsForTest")) {
                Mod.staticCall("roomsim.SimDoors", "openDoorAtCell", mc, cell);
            }
        });
        ctx.waitTicks(60);
        Map<String, JsonObject> routes = new HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            JsonObject route = s.unfound() <= 0 || SimAutopilotTests.strands(s.name()) ? null : SimAutopilotTests.routeFor(ctx, s);
            if (route != null) {
                routes.put(s.name(), route);
            }
        }
        SimAutopilotTests.writeRoutes(ctx, routes);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> check((Boolean) ModUnderTest.staticCall(AS, "startAutopilot"), "Autopilot refused to start"));
        int weighed = 0;
        int ended = 0;
        int won = 0;
        int seen = 0;
        int followed = 0;
        String goes = null;
        List<String> bad = new ArrayList<>();
        for (int t = 0; t < 2400 && weighed < DECISIONS; t++) {
            ctx.waitTicks(1);
            List<String> log = LogTap.since(mark);
            for (; seen < log.size(); seen++) {
                String l = log.get(seen);
                if (l.contains("[Autopilot]")) {
                    System.out.println("[" + NAME + "]   " + l.substring(0, Math.min(300, l.length())));
                }
                Matcher w = WEIGHED.matcher(l);
                if (w.find()) {
                    weighed++;
                    goes = w.group(1).startsWith("the run") ? w.group(2).split(" > ")[0] : null;
                    won += goes == null ? 0 : 1;
                    Matcher e = ENDS.matcher(w.group(3));
                    if (e.find()) {
                        ended++;
                        double plan = Double.parseDouble(e.group(2));
                        if (!Double.isNaN(plan) && Double.parseDouble(e.group(1)) > plan + 0.11) {
                            bad.add("took a run that ends later: " + w.group(3));
                        }
                    }
                }
                Matcher p = PICK.matcher(l);
                if (p.find() && goes != null) {
                    followed += goes.equals(p.group(2)) ? 1 : 0;
                    if (!goes.equals(p.group(2))) {
                        bad.add("the run played on goes to " + goes + ", he went to " + p.group(2));
                    }
                    goes = null;
                }
            }
        }
        String facts = weighed + " decision(s) weighed it, " + ended + " played to its end, " + won + " went by it, " + followed + " to its first room";
        check(weighed >= DECISIONS, "too few decisions weighed the run played on: " + facts);
        check(ended >= DECISIONS / 2, "the run was seldom played to its end between decisions: " + facts);
        check(followed > 0, "no decision went by the run played on: " + facts);
        check(bad.isEmpty(), bad + " | " + facts);
        return facts;
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }
}
