package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import dev.testkit.harness.Report;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1230-sim-quiz-lastanswer} (killer560 2026-12-30: "it doesnt actually need to do the final quiz answer instantly only it
 * can get it at any time"): a sim F7 with live mobs, Dungeon Autopilot in Solo 300 with Quiz First. Once question 3 is open the
 * last answer is one more stop of the route: rooms are taken between its opening and the press, he does not turn back after the
 * one he is in, and the Quiz is still answered before the run ends. The origin jar goes straight back.
 */
public class SimQuizLast1230Tests implements FabricClientGameTest {
    static final String NAME = "1230-sim-quiz-lastanswer";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String QUIZ_STATE = "com.killer560.hub.puzzlesolvers.QuizState";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    /** Ticks after the opening the answer comes at the soonest when a room was done first. */
    private static final int LATE = 20;
    private static final Pattern ONWARD = Pattern.compile("Quiz: (-?\\d+) tick\\(s\\) until question 3 opens; (?:clearing|doing) (.+?) meanwhile");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        Report.caseStarted(NAME);
        List<String> failures = new ArrayList<>();
        String before = System.getProperty("testkit.mobfloorCode", "");
        if (before.isBlank()) {
            System.setProperty("testkit.mobfloorCode", SimAcQuiz1117Tests.returnFloor());
        }
        try {
            SimMobFloorTests.buildMobFloor(ctx, failures, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load");
            } else {
                body(ctx, failures);
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoQuizEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                        "setAutoPuzzlesMasterEnabled", false);
            });
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false}));
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
        }
        for (String f : failures) {
            println("FAIL: " + f);
        }
        println(failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
        String detail = failures.isEmpty() ? "PASS" : failures.size() + " problem(s): " + String.join("; ", failures);
        Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        dev.testkit.harness.SuiteVerdict.finished(NAME);
        if (!failures.isEmpty()) {
            dev.testkit.harness.SuiteVerdict.failCase(NAME, new AssertionError(detail));
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setEtherwarpReposition", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            ModUnderTest.set(auto, "setAutoQuizEnabled", true);
            ModUnderTest.set(auto, "setAutoIceFillEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setQuizFirst", true);
            ModUnderTest.setIfPresent(as, "setLeaveQuiz", true);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setAutoClearRooms", true);
            Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        // Behind a shut wither door no room is open to him, so he is back at the Quiz before question 3 opens and the case proves nothing.
        SimGreenRoom1227Tests.openDoors(ctx);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("the Autopilot refused to start");
            return;
        }
        int openAt = -1;
        int doneAt = -1;
        List<String> log = new ArrayList<>();
        for (int t = 0; t < 6 * 1200 && doneAt < 0; t += 5) {
            ctx.waitTicks(5);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add("the world went away");
                return;
            }
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "done"))) {
                doneAt = t;
                log = LogTap.since(mark);
            } else if (openAt < 0 && ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(QUIZ_STATE, "question") == 3
                    && (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "answerable"))) {
                openAt = t;
            }
            if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        Set<String> onward = new LinkedHashSet<>();
        String in = null;   // the room he was in as it opened: every jar finishes that one
        for (String l : log) {
            Matcher m = ONWARD.matcher(l);
            if (m.find()) {
                if (Integer.parseInt(m.group(1)) > 0) {
                    in = m.group(2);
                } else if (!m.group(2).equals(in)) {
                    onward.add(m.group(2));
                    println("log: " + l);
                }
            }
        }
        println("question 3 open at " + openAt / 20.0 + " s, answered at " + doneAt / 20.0 + " s, set out once it was open for " + onward);
        if (openAt < 0) {
            failures.add("question 3 never opened");
        } else if (doneAt < 0) {
            failures.add("the last answer was never given (set out after it opened for " + onward + ")");
        } else if (onward.isEmpty() || doneAt - openAt < LATE) {
            failures.add("the last answer timed the route: set out for " + onward + " once it was open, answered "
                    + (doneAt - openAt) + " tick(s) after it opened");
        }
    }

    private static void println(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
