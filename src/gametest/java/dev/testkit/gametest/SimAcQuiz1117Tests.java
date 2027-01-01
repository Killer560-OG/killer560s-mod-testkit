package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Clear and the Quiz's countdown (acquiz-1117, killer560 2026-11-17: "if that timer isn't ready then don't go back to
 * click it or wait there have it go clear ... then come back"; "It can return a hair late as well if there are other things
 * to do"). A sim F7 with live mobs and the Quiz, Auto Clear alone (Quiz First, Auto Quiz, the Quiz Solver).
 * <ul>
 *   <li>1117-sim-acquiz-gap: while a question's lock runs it leaves to clear rooms (a gap line, a sim room clear between
 *   Oruo's start and the last answer), and still comes back and answers all three, each within {@link #LATE_BOUND} of its
 *   opening; prints the floor's clear time and map code. On a jar without the gap (no {@code quizGapCount}) it only prints
 *   the times: the baseline for the same floor, replayed with -PmobfloorCode.</li>
 *   <li>1117-sim-acquiz-wait: the same with every mob gone (nothing else to do): no gap, it waits at the Quiz and answers
 *   each on time.</li>
 * </ul>
 */
public class SimAcQuiz1117Tests implements FabricClientGameTest {
    private static final String GAP = "1117-sim-acquiz-gap";
    /** puzzlefix2-1210: a teammate was in the Quiz first, so Quiz First leaves it to them and goes on to the rooms. */
    private static final String MATE = "1210-sim-acquiz-mate";
    private static final String WAIT = "1117-sim-acquiz-wait";
    /** acquiz2-1118: the same floor under Auto Secret (Auto Clear Rooms on, no routes), his real run's setup. */
    private static final String SECRET = "1118-sim-acquiz-secret";
    /** acplan-1121 (audit S3): the same with a long secret route in every secret room, so no route fits a countdown: the gap
     *  must still clear rooms that have routes (it stood at the Quiz instead). */
    private static final String ROUTES = "1121-sim-acquiz-routes";
    /** acplan2-1121 (killer560 11-21: "come back essentially the second that it's ready for me to come back"): the same floor
     *  with short secret routes; it may wait at the Quiz only when every round trip left is marked too long, and
     *  a started gap task is finished before it goes back (no late bound, no cut; acquizlate-1123). */
    private static final String RETURN = "1121-sim-acquiz-return";
    /** The same under the Party Secrets goal. */
    private static final String RETURN_PARTY = "1121-sim-acquiz-return-party";

    /** acquizlate2-1123: the two floors that failed on 11-23 replayed by map code (the sim cannot otherwise repeat a floor):
     *  PIN_PARTY ended in the Dragon room on a block with no warp chain out (Auto Secret stopped, 0 of 3 answers); PIN_RETURN
     *  stood 96 ticks at the Quiz before answer 3 with a route that failed and only too-long candidates left. */
    private static final String PIN_PARTY = "1123-sim-acquiz-party-pinned";
    private static final String PIN_RETURN = "1123-sim-acquiz-return-pinned";
    /** acquizlate3-1123: PIN_PARTY's floor, Auto Clear alone on its Dragon room from the stand its 11-23 hop into the pocket
     *  left from (-70,-24,-181). The pocket's block -63,-23,-175 (barrier blocks and walls, a one-block slit) has no warp, walk
     *  or warp chain out: Auto Clear must weigh it and never land there. The origin jar lands him in it. */
    private static final String POCKET = "1123-sim-ac-pocket";
    /** quiz-early-1126 (his 11-26 3:56 PM: "it was going back to quiz way early again"): RETURN's setup with 30-node routes
     *  (longer than the later countdowns with their trips) and every mob removed on the server once Oruo begins (Auto
     *  Clear Rooms cannot be switched off since apmenu-1121), so only routes can fill a countdown. It must not go back to the Quiz with a room's route still listed while the
     *  countdown is over a second longer than the trip back (late over early, his 11-23 rule); the origin jar went back
     *  and stood out the countdown. */
    private static final String EARLY = "1126-sim-acquiz-early";
    private static final Pattern BACK = Pattern.compile("question (\\d) opens in (-?\\d+) tick\\(s\\) - back to the Quiz(?: \\(the trip back ~(\\d+))?");
    private static final Pattern WEIGHED = Pattern.compile("Quiz: (-?\\d+) tick\\(s\\) until question (\\d) opens; round trips \\(there \\+ route \\+ back\\): (.*)-> ");

    /** ptam-wayout-budget: the Dragon pocket clear at full speed; no trip waits more than 2 ticks for a way-out verdict. */
    private static final String NOWAIT = "1127-sim-ac-wayout-nowait";
    /**
     * The same floor, judged on the refusals: a way-out search that finds none refuses every block it reached, so the
     * whole clear refuses at most {@link #BATCH_MAX_REFUSALS} blocks one verdict at a time (17 before, 2 ticks each).
     */
    private static final String BATCH = "1203-sim-ac-wayout-batch";
    private static final int BATCH_MAX_REFUSALS = 4;
    /**
     * The pocket again, with a skull in his feet block: the block under him is then no landing, so a way-out
     * search back to it cannot end and every stand counted as having a way out (his 12-23 Basement run).
     */
    private static final String ANCHOR = "1224-sim-ac-wayout-anchor";
    /** autopilot-menu-1126 (killer560 2026-11-26: "it should always open quiz before icefill if both are on"): two F7s with
     *  Ice Fill pinned next to the Entrance and the Quiz in the far corner (Quiz First off, then
     *  on; Ice Fill First on in both): Oruo's first question opened before he first stood in Ice Fill, and both
     *  puzzles ended solved (the Quiz done, the sim's "fill crossed"). */
    private static final String QUIZ_ICE = "1126-sim-acquiz-before-icefill";
    /**
     * 1129-sim-acquiz-offspot (instaquiz-1129, killer560 2026-11-29: "it got stuck in quiz somehow"): his 17:05 Autopilot
     * reached the Quiz before Auto Quiz knew its answer spot, so the trip ended 2.5 blocks inside the room's edge; Oruo
     * did not begin there, and the retry 5 s later ("0 room(s) away") only waited again in the same place until he moved.
     * Here the sim's walk-in area is shrunk to the answer spot (3x3) and the Autopilot (Quiz First) starts 8 blocks off it
     * inside the room: Oruo must begin within 160 ticks (the fix warps onto the spot after 20 ticks there). Origin waits.
     */
    private static final String OFFSPOT = "1129-sim-acquiz-offspot";
    /**
     * aclt-presneak-1223: PIN_RETURN's floor, judged on how it leaves the Quiz: the next trip's sneak goes down in the tick of
     * an answer's click (origin: two ticks later, and a burst of warps waits until the server has heard it for some ticks),
     * so the first warp follows the click sooner. Read off the wire.
     */
    private static final String GO = "1223-sim-acquiz-go";
    /**
     * quizstart-1231: {@link #PIN_RETURN}'s floor, and the first two trips to the Quiz find no way from the block he stands on (a
     * live run: a pocket, while the floor was still being worked out). Oruo must still begin within {@link #LOSTWAY_BOUND}
     * ticks; the origin jar counts both as walk-ins, gives the Quiz up and starts it at the end of the run.
     */
    private static final String LOSTWAY = "1231-sim-acquiz-lostway";
    private static final int LOSTWAY_BOUND = 600;
    /** {@link #SECRET} with Leave Rooms Early's Quiz toggle off: it stays at the Quiz through every countdown. */
    private static final String STAY = "1225-sim-acquiz-stay";
    /**
     * quiz-leave-on-press-1225: {@link #GO} with everything from the server {@link #PRESS_DELAY_MS} late, as on Hypixel: the first
     * warp follows the press itself (3 ticks after a click with the same item), not Oruo's line, which origin waited for.
     */
    private static final String PRESS = "1227-sim-acquiz-press";
    private static final int PRESS_DELAY_MS = 200;
    /** The same floor with the first press on each question refused without a word: it goes back, presses again and all three count. */
    private static final String LOST = "1227-sim-acquiz-lostpress";
    private static final int LOST_LATE_BOUND = 400;
    private static final String SIM_QUIZ = "com.killer560.hub.roomsim.puzzles.SimQuizPuzzle";
    /** Ticks from an answer's click to the first warp away, allowed for the exits of {@link #GO} (origin: 3 for one or two warps, 6 for more). */
    private static final int GO_BOUND = 4;
    private static final int OFFSPOT_BOUND = 160;
    private static final java.util.Map<String, String> PINS = java.util.Map.of(
            PIN_PARTY, "MC2:CxcEUXVpeghFbnRyYW5jZQlTdXBlcnRhbGwFRmxhZ3MJTG9uZyBIYWxsDlJlZHN0b25lIENyeXB0BUZhaXJ5C0JsdWUgU2t1bGxzBUNyeXB0BUJsb29kBldpemFyZA1DcmVlcGVyIEJlYW1zBk11c2V1bQlPdmVyZ3Jvd24ITmV3IFRyYXAMR29sZGVuIE9hc2lzB1RvbWlva2EMUHVycGxlIEZsYWdzA0RpcA9TbWFsbCBXYXRlcmZhbGwGS25pZ2h0BkRyYWdvbg5SYXJlIE92ZXJncm93bgASAgAAAAACAAQAAAADAgADAgADAgAAAAAWAAEAAAAUAQASAgAAAAAAAAAAAAADAgADAgADAgAAAAAAAAAAAAEAAAASAgAAAAARAQAAAAADAgADAgADAgEAAAAEAQAEAQAEAQEAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAEAQAEAQAEAQAQAgEAAAAOAAAAAAABAwAAAAALAwEAAAAEAQAEAQAEAQAAAAAAAAEAAAAAAAEAAAAAAAALAwAAAAEAAAAAAAAAAAAPAQEAAAANAAANAAANAAEAAAALAwAAAAAFAAEAAAAGAgAAAAAAAAANAAANAAANAAAAAAALAwAAAAAAAAAAAAEAAAAXAQAAAAANAAANAAANAAAAAAALAwEAAAAMAwAAAAAHAAEAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAEAAAAVAAEAAAATAwAAAAAKAgMAAAAJAAAJAAAJAAEAAAAIAQ",
            PIN_RETURN, "MC2:CxcEUXVpeghFbnRyYW5jZQlXYXRlcmZhbGwHQnV0dG9ucwVGYWlyeQVDYWdlcwVXYXRlcgVNb3NzeQVTbG90aAVCbG9vZAhPbGQgVHJhcANQaXQLV2F0ZXIgQm9hcmQLUHJpc29uIENlbGwETWFnZQNFbmQFQWRtaW4GS25pZ2h0DFNtYWxsIFN0YWlycwZUZW1wbGUKQmxhY2sgRmxhZwRDZWxsBENhZ2UAFgEAAAAADQIAAAAADgABAAAAEAIBAAAAEQABAAAAEgIBAAAAAAABAAAAAAABAAAAAAAAAAAAAAAAAAAAAAABAAAACAMBAAAADAIADAIADAIADAIADAIADAIADAIAAAAAEwEACAMAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAACAMBAAAACwIAAAAAAQIBAAAADwIAAAAAFQIBAAAAFAEACAMAAAAAAAAAAAAAAAAAAAAADwIAAAAAAAAAAAAAAAAACAMBAAAACQADAAAACgAAAAAADwIBAAAABAIABAIABAIACAMAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAIABAIABAIACAMBAAAABwABAAAABgABAAAABQEBAAAABAIABAIABAIBAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAAFwAAAAAAAgAEAAAAAwIAAwIAAwIAAwIAAwIAAwIAAwI");

    /** {@link #EARLY}'s floor (quiz-early-1126b): a random F7 can put a room's test start node (one block of its main tile,
     *  the long route never walks off it) in a pocket no warp chain leaves, 11-26 22:20 in Cages, and the run then ends before
     *  the Quiz with "0 of 3 answers", which says nothing about the countdowns. This floor passed on 26.3 cheat (lane
     *  lane1126-1925, om-cases0-152). Not in PINS: those are the return cases. */
    private static final String EARLY_PIN = "MC2:CxUEUXVpeghFbnRyYW5jZQZDaGFpbnMFRmFpcnkFTW9zc3kLU2NhZmZvbGRpbmcGTXVzZXVtCUxvbmcgSGFsbANEaXAFQmxvb2QFRmxhZ3MDUGl0C1ByaXNvbiBDZWxsBEhhbGwITmV3IFRyYXAPU21hbGwgV2F0ZXJmYWxsB0J1dHRvbnMMSGlnaGVyIEJsYXplCU92ZXJncm93bgpSYWlsIFRyYWNrBFpvZGQAEgMAAAAADAAADAAADAAADAAADAAADAAADAABAAAADQEBAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAABAAAAEQEAEQEAEQEBAAAADgIBAAAACwIACwIACwIAAAAAEAMAEQEAEQEAEQEAAAAAAAAAAAAACwIACwIACwIAAAAAAAAAEQEAEQEAEQEAAAAAAQIBAAAACwIACwIACwIBAAAADwMBAAAAAAABAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAEwIAAAAAFQEAAAAABQAABQAABQAABQAABQAABQAABQABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAABAAAAFAEAAAAACAEBAAAABwEABwEABwEBAAAABgMAAAAABAAAAAAAAAABAAAAAAAABwEABwEABwEAAAAAAAAAAAABAAAACgIDAAAACQMAAAAABwEABwEABwEAAAAAAgAEAAAAAwA";

    /** {@link #PIN_RETURN}'s floor, for 1230-sim-quiz-lastanswer. */
    static String returnFloor() {
        return PINS.get(PIN_RETURN);
    }

    private static boolean isReturn(String name) {
        return name.equals(RETURN) || name.equals(RETURN_PARTY) || name.equals(GO) || name.equals(PRESS) || name.equals(LOST) || name.equals(LOSTWAY) || PINS.containsKey(name);
    }
    private static final Pattern GAP_START = Pattern.compile("\\[AutoSecret\\] Quiz: (-?\\d+) tick\\(s\\) until question \\d opens; (?:clearing|doing)");
    private static final Pattern GAP_ROOM = Pattern.compile("(?:clearing|doing) (.+?) meanwhile \\(");
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String QUIZ_STATE = "com.killer560.hub.puzzlesolvers.QuizState";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final Pattern ANSWERED = Pattern.compile("Sim quiz: question (\\d) answered at server tick (\\d+) \\(open from (\\d+)");
    /** Generous: a late return is fine while rooms remain, about one more room's clear. */
    private static final int LATE_BOUND = 300;
    /** With nothing else to do, Auto Quiz answers on the opening tick (0-1 ticks); allow load. */
    private static final int WAIT_LATE_BOUND = 10;
    /** Idle ticks at the Quiz over all three countdowns with rooms left (his run, before the fix: 405). */
    private static final int SECRET_IDLE_BOUND = 120;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        boolean gap = !Scenario.skip(GAP);
        boolean mate = !Scenario.skip(MATE);
        boolean wait = !Scenario.skip(WAIT);
        boolean secret = !Scenario.skip(SECRET);
        boolean routes = !Scenario.skip(ROUTES);
        boolean ret = !Scenario.skip(RETURN);
        boolean retParty = !Scenario.skip(RETURN_PARTY);
        boolean pinParty = !Scenario.skip(PIN_PARTY);
        boolean pinRet = !Scenario.skip(PIN_RETURN);
        boolean pocket = !Scenario.skip(POCKET);
        boolean early = !Scenario.skip(EARLY);
        boolean noWait = !Scenario.skip(NOWAIT);
        boolean batch = !Scenario.skip(BATCH);
        boolean anchor = !Scenario.skip(ANCHOR);
        boolean quizIce = !Scenario.skip(QUIZ_ICE);
        boolean offSpot = !Scenario.skip(OFFSPOT);
        boolean go = !Scenario.skip(GO);
        boolean stay = !Scenario.skip(STAY);
        boolean press = !Scenario.skip(PRESS);
        boolean lost = !Scenario.skip(LOST);
        boolean lostWay = !Scenario.skip(LOSTWAY);
        if (!gap && !wait && !secret && !routes && !ret && !retParty && !pinParty && !pinRet && !pocket && !early && !noWait && !batch && !quizIce
                && !offSpot && !mate && !anchor && !go && !stay && !press && !lost && !lostWay) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            if (gap) Scenario.skipped(GAP, "Auto Clear is cheat build only");
            if (go) Scenario.skipped(GO, "Auto Secret is cheat build only");
            if (stay) Scenario.skipped(STAY, "Auto Secret is cheat build only");
            if (press) Scenario.skipped(PRESS, "Auto Secret is cheat build only");
            if (lost) Scenario.skipped(LOST, "Auto Secret is cheat build only");
            if (lostWay) Scenario.skipped(LOSTWAY, "Auto Secret is cheat build only");
            if (mate) Scenario.skipped(MATE, "Auto Clear is cheat build only");
            if (wait) Scenario.skipped(WAIT, "Auto Clear is cheat build only");
            if (secret) Scenario.skipped(SECRET, "Auto Clear is cheat build only");
            if (routes) Scenario.skipped(ROUTES, "Auto Clear is cheat build only");
            if (ret) Scenario.skipped(RETURN, "Auto Clear is cheat build only");
            if (retParty) Scenario.skipped(RETURN_PARTY, "Auto Clear is cheat build only");
            if (pinParty) Scenario.skipped(PIN_PARTY, "Auto Clear is cheat build only");
            if (pinRet) Scenario.skipped(PIN_RETURN, "Auto Clear is cheat build only");
            if (pocket) Scenario.skipped(POCKET, "Auto Clear is cheat build only");
            if (early) Scenario.skipped(EARLY, "Auto Clear is cheat build only");

            if (noWait) Scenario.skipped(NOWAIT, "Auto Clear is cheat build only");
            if (batch) Scenario.skipped(BATCH, "Auto Clear is cheat build only");
            if (anchor) Scenario.skipped(ANCHOR, "Auto Clear is cheat build only");
            if (quizIce) Scenario.skipped(QUIZ_ICE, "Auto Clear is cheat build only");
            if (offSpot) Scenario.skipped(OFFSPOT, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            if (gap) Scenario.skipped(GAP, "needs real room captures and room database");
            if (go) Scenario.skipped(GO, "needs real room captures and room database");
            if (stay) Scenario.skipped(STAY, "needs real room captures and room database");
            if (press) Scenario.skipped(PRESS, "needs real room captures and room database");
            if (lost) Scenario.skipped(LOST, "needs real room captures and room database");
            if (lostWay) Scenario.skipped(LOSTWAY, "needs real room captures and room database");
            if (mate) Scenario.skipped(MATE, "needs real room captures and room database");
            if (wait) Scenario.skipped(WAIT, "needs real room captures and room database");
            if (secret) Scenario.skipped(SECRET, "needs real room captures and room database");
            if (routes) Scenario.skipped(ROUTES, "needs real room captures and room database");
            if (ret) Scenario.skipped(RETURN, "needs real room captures and room database");
            if (retParty) Scenario.skipped(RETURN_PARTY, "needs real room captures and room database");
            if (pinParty) Scenario.skipped(PIN_PARTY, "needs real room captures and room database");
            if (pinRet) Scenario.skipped(PIN_RETURN, "needs real room captures and room database");
            if (pocket) Scenario.skipped(POCKET, "needs real room captures and room database");
            if (early) Scenario.skipped(EARLY, "needs real room captures and room database");

            if (noWait) Scenario.skipped(NOWAIT, "needs real room captures and room database");
            if (batch) Scenario.skipped(BATCH, "needs real room captures and room database");
            if (anchor) Scenario.skipped(ANCHOR, "needs real room captures and room database");
            if (quizIce) Scenario.skipped(QUIZ_ICE, "needs real room captures and room database");
            if (offSpot) Scenario.skipped(OFFSPOT, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        try {
            if (wait) {
                one(ctx, WAIT, false);
            }
            if (gap) {
                one(ctx, GAP, true);
            }
            if (secret) {
                one(ctx, SECRET, true);
            }
            if (routes) {
                one(ctx, ROUTES, true);
            }
            if (ret) {
                one(ctx, RETURN, true);
            }
            if (retParty) {
                one(ctx, RETURN_PARTY, true);
            }
            if (pinParty) {
                one(ctx, PIN_PARTY, true);
            }
            if (pinRet) {
                one(ctx, PIN_RETURN, true);
            }
            if (pocket) {
                one(ctx, POCKET, true);
            }
            if (early) {
                one(ctx, EARLY, true);
            }
            if (noWait) {
                one(ctx, NOWAIT, true);
            }
            if (batch) {
                one(ctx, BATCH, true);
            }
            if (anchor) {
                one(ctx, ANCHOR, true);
            }
            if (quizIce) {
                quizIce(ctx);
            }
            if (offSpot) {
                one(ctx, OFFSPOT, true);
            }
            if (mate) {
                one(ctx, MATE, true);
            }
            if (go) {
                one(ctx, GO, true);
            }
            if (stay) {
                one(ctx, STAY, true);
            }
            if (press) {
                one(ctx, PRESS, true);
            }
            if (lost) {
                one(ctx, LOST, true);
            }
            if (lostWay) {
                one(ctx, LOSTWAY, true);
            }
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
    }

    private static void one(ClientGameTestContext ctx, String name, boolean withMobs) {
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        String before = System.getProperty("testkit.mobfloorCode", "");
        String pin = name.equals(EARLY) ? EARLY_PIN : PINS.get(name.equals(POCKET) || name.equals(NOWAIT) || name.equals(BATCH) || name.equals(ANCHOR) ? PIN_PARTY
                : name.equals(GO) || name.equals(PRESS) || name.equals(LOST) || name.equals(LOSTWAY) ? PIN_RETURN : name);
        boolean pinned = pin != null && before.isBlank();
        if (pinned) {
            System.setProperty("testkit.mobfloorCode", pin);
            before = pin;
        }
        try {
            if (before.isBlank()) {
                String code = null;
                for (int i = 0; i < 8 && code == null; i++) {
                    code = ctx.computeOnClient(mc -> planFloor(name));
                }
                if (code == null) {
                    failures.add("no F7 with the Quiz could be planned");
                    return;
                }
                System.setProperty("testkit.mobfloorCode", code);
            }
            List<String> problems = new ArrayList<>();
            List<String> facts = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, facts);
            for (String f : facts) {
                println(name, "FACT " + f);
            }
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            body(ctx, name, withMobs, failures);
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (before.isBlank() || pinned) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                try {
                    Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                    ModUnderTest.set(auto, "setAutoQuizEnabled", false);
                    ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", false);
                    ModUnderTest.setIfPresent(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setLeaveQuiz", true);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            for (String f : failures) {
                println(name, "FAIL: " + f);
            }
            println(name, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            row(name, failures);
        }
    }

    /** 1126-sim-acquiz-before-icefill: {Entrance cell, Ice Fill cell, Quiz cell, Quiz First}. */
    private static final String[][] QUIZ_ICE_FLOORS = {{"0", "1", "35", "false"}, {"5", "4", "30", "true"}};

    private static void quizIce(ClientGameTestContext ctx) {
        Report.caseStarted(QUIZ_ICE);
        List<String> failures = new ArrayList<>();
        String before = System.getProperty("testkit.mobfloorCode", "");
        int judged = 0;
        for (String[] v : QUIZ_ICE_FLOORS) {
            String tag = "floor E" + v[0] + " I" + v[1] + " Q" + v[2] + " quizFirst=" + v[3];
            String code = null;
            for (int i = 0; i < 8 && code == null; i++) {
                code = ctx.computeOnClient(mc -> planPinned(Integer.parseInt(v[0]), Integer.parseInt(v[1]),
                        Integer.parseInt(v[2])));
            }
            if (code == null) {
                failures.add(tag + ": no F7 kept all three pins");
                continue;
            }
            System.setProperty("testkit.mobfloorCode", code);
            try {
                List<String> problems = new ArrayList<>();
                SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
                if (ctx.computeOnClient(mc -> mc.level == null)) {
                    failures.add(tag + ": the floor did not load: " + problems);
                    continue;
                }
                ctx.runOnClient(mc -> {
                    Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                    ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
                    ModUnderTest.set(auto, "setEtherwarpReposition", true);
                    ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
                    ModUnderTest.set(auto, "setAutoQuizEnabled", true);
                    ModUnderTest.set(auto, "setAutoIceFillEnabled", true);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", true);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"), "setEnabled", true);
                    // As he plays: with Auto Close Chest off the Ice Fill reward chest's window stays open and the
                    // step waits on it (chain4 floor B sat 6 min); that stall is its own WORKQUEUE job.
                    Object close = ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig");
                    ModUnderTest.set(close, "setEnabled", true);
                    ModUnderTest.set(close, "setAuto", true);
                    Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
                    ModUnderTest.set(as, "setQuizFirst", Boolean.parseBoolean(v[3]));
                    ModUnderTest.set(as, "setIceFillFirst", true);
                    ModUnderTest.set(as, "setDoPuzzles", true);
                    ModUnderTest.set(as, "setBloodFirst", false);
                    Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "SOLO_300");
                    ModUnderTest.call(as, "setMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
                    ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true);
                });
                SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
                ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
                long mark = LogTap.mark();
                if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
                    failures.add(tag + ": the Autopilot refused to start");
                    continue;
                }
                int quizAt = -1;
                int iceAt = -1;
                boolean quizDone = false;
                boolean iceDone = false;
                int t = 0;
                for (; t < 7 * 1200 && !(quizDone && iceDone); t += 2) {
                    ctx.waitTicks(2);
                    if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                        break;
                    }
                    if (quizAt < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "started"))) {
                        quizAt = t;
                    }
                    if (iceAt < 0 && "Ice Fill".equals(ctx.computeOnClient(mc -> {
                        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
                        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
                        return here < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class},
                                new Object[]{here});
                    }))) {
                        iceAt = t;
                    }
                    quizDone |= ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "done"));
                    if (!iceDone) {
                        iceDone = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                                "com.killer560.hub.roomsim.puzzles.SimIceFillPuzzle", "isComplete"));
                    }
                }
                String held = LogTap.since(mark).stream().filter(l -> l.contains("Ice Fill waits: the Quiz is started first"))
                        .findFirst().map(l -> "; held: yes").orElse("; held: no line");
                String result = String.format(Locale.US, "%s: Quiz opened at %.1f s, first in Ice Fill at %.1f s, Quiz %s, Ice"
                        + " Fill %s, %.1f s%s", tag, quizAt / 20.0, iceAt / 20.0, quizDone ? "done" : "NOT done",
                        iceDone ? "solved" : "NOT solved", t / 20.0, held);
                println(QUIZ_ICE, result);
                judged++;
                if (quizAt < 0 || iceAt < 0 || quizAt >= iceAt || !quizDone || !iceDone) {
                    failures.add(result);
                }
            } finally {
                ctx.runOnClient(mc -> {
                    try {
                        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                                new Object[]{"test over", true});
                        Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                        ModUnderTest.set(auto, "setAutoQuizEnabled", false);
                        ModUnderTest.set(auto, "setAutoIceFillEnabled", false);
                        ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
                        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"),
                                "setEnabled", false);
                    } catch (Throwable ignored) {
                        // cleanup must not replace the verdict
                    }
                });
                SimMobFloorTests.leave(ctx);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                        new Object[]{false}));
                if (before.isBlank()) {
                    System.clearProperty("testkit.mobfloorCode");
                } else {
                    System.setProperty("testkit.mobfloorCode", before);
                }
            }
        }
        if (judged < 2) {
            failures.add("only " + judged + " of 2 floors ran (the case needs both)");
        }
        for (String f : failures) {
            println(QUIZ_ICE, "FAIL: " + f);
        }
        println(QUIZ_ICE, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
        row(QUIZ_ICE, failures);
    }

    /** An F7 with the Entrance, Ice Fill and the Quiz pinned at those cells; its code, or null unless all three were kept. */
    private static String planPinned(int entrance, int ice, int quiz) {
        Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Map<Integer, String> pins = new HashMap<>();
        pins.put(entrance, "Entrance");
        pins.put(ice, "Ice Fill");
        pins.put(quiz, "Quiz");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                Map.class}, new Object[]{floor, 2, 6, pins});
        if (planned == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        println(QUIZ_ICE, "planned an F7, pins kept: " + kept);
        if (kept == null || kept.size() < 3) {
            return null;
        }
        return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }

    private static void body(ClientGameTestContext ctx, String name, boolean withMobs, List<String> failures) {
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setEtherwarpReposition", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            ModUnderTest.set(auto, "setAutoQuizEnabled", true);
            ModUnderTest.set(auto, "setAutoIceFillEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setQuizFirst", true);
            ModUnderTest.setIfPresent(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setLeaveQuiz", !name.equals(STAY));
            ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true);
            if (name.equals(SECRET) || name.equals(STAY) || name.equals(ROUTES) || isReturn(name) || name.equals(EARLY)) {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setAutoClearRooms", true);
            }
            if (name.equals(ROUTES) || isReturn(name) || name.equals(EARLY)) {
                // Run alone nothing else switches Auto Routes on ("Auto Routes is off - no secret routes this run"): as 1017.
                Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
                ModUnderTest.set(ar, "setEnabled", true);
                ModUnderTest.set(ar, "setLegitMode", false);
                ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            }
            if (isReturn(name) || name.equals(EARLY)) {
                // The goal: Solo 300 or Party Secrets (the Mode setting since apmenu-1121, the Run Mode before it).
                Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
                boolean menu = java.util.Arrays.stream(as.getClass().getMethods()).anyMatch(m -> m.getName().equals("setMode"));
                boolean party = name.equals(RETURN_PARTY) || name.equals(PIN_PARTY);
                Object v = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$" + (menu ? "Mode" : "RunMode"),
                        menu ? (party ? "PARTY_SECRETS" : "SOLO_300") : (party ? "PARTY" : "SOLO"));
                ModUnderTest.call(as, menu ? "setMode" : "setRunMode", new Class<?>[]{v.getClass()}, new Object[]{v});
                ModUnderTest.set(as, "setBloodFirst", false);
            }
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        if (name.equals(OFFSPOT)) {
            int[] area = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimQuizPuzzle",
                    "oruoArea"));
            try {
                offSpot(ctx, area, failures);
            } finally {
                ctx.runOnClient(mc -> oruoArea(area));
                ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"test over", true}));
            }
            return;
        }
        if (name.equals(LOSTWAY)) {
            lostWay(ctx, failures);
            return;
        }
        if (name.equals(MATE)) {
            mate(ctx, failures);
            return;
        }
        if (name.equals(POCKET) || name.equals(NOWAIT) || name.equals(BATCH) || name.equals(ANCHOR)) {
            pocket(ctx, name, failures);
            return;
        }
        if (!withMobs) {
            java.util.concurrent.atomic.AtomicInteger removed = new java.util.concurrent.atomic.AtomicInteger(-1);
            ctx.runOnClient(mc -> removeMobs(mc, removed));
            ctx.waitFor(mc -> removed.get() >= 0, 400);
            int gone = removed.get();
            // A discarded mob is not a kill: the sim counts it dead only after it stays missing 200 checks (SimMobs
            // MISSING_TICKS, ~10 s), and until then its room reads uncleared and Auto Clear rightly goes there (acquiz-real-
            // fails-1127: Mines, Granite, Tomioka in Q1's countdown, then 14 rooms cleared at once 10 s in). Start only
            // once the sim has every starred mob dead and its rooms marked (every 10 ticks).
            int waited = 0;
            while (waited < 600 && !ctx.computeOnClient(mc -> allStarredDead())) {
                ctx.waitTicks(10);
                waited += 10;
            }
            ctx.waitTicks(20);
            if (waited >= 600) {
                failures.add("the sim still counts a starred mob alive 30 s after every mob was removed (setup)");
                return;
            }
            println(name, "removed " + gone + " mob(s) on the server, every starred mob counted dead: nothing else to clear");
            // A mob room the plan gave no starred mob never clears by a death: mark every mob room cleared, or Auto Clear
            // rightly goes to one in the countdown (acwait-1203b, 12-03: Cages on a random floor).
            int marked = 0;
            for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
                if (r.mob() && !r.cleared()) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                            new Class<?>[]{String.class}, new Object[]{r.name()}));
                    marked++;
                }
            }
            if (marked > 0) {
                println(name, marked + " mob room(s) with no starred mob marked cleared");
                ctx.waitTicks(5);
            }
            if (!placeInQuiz(ctx, name, failures)) {
                return;
            }
        }
        boolean baseline;
        try {
            ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "quizGapCount"));
            baseline = false;
        } catch (Throwable t) {
            baseline = true;
            println(name, "BASELINE jar (no Quiz gap hook): times only");
        }
        java.util.Set<String> routed = new java.util.HashSet<>();
        java.nio.file.Path routesFile = null;
        String routesBefore = null;
        if (name.equals(ROUTES) || isReturn(name) || name.equals(EARLY)) {
            routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.RouteStore", "routesFile"));
            try {
                routesBefore = java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
            } catch (java.io.IOException e) {
                throw new RuntimeException(e);
            }
            Map<String, com.google.gson.JsonObject> long30 = new HashMap<>();
            for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
                // Cages: routeFor's start block on its main tile is inside a cage that no warp chain leaves (quiz-early-1126b:
                // -153,-15,-53 on 11-26 22:20 and -121,-27,-53 on PIN_RETURN 11-27 04:56, each ending the run "nothing left it
                // can reach"); a player's own route never starts in one, and the test route never walks off its start.
                if (s.unfound() <= 0 || SimAutopilotTests.strands(s.name()) || s.name().equals("Cages")) {
                    continue;
                }
                com.google.gson.JsonObject route = SimAutopilotTests.routeFor(ctx, s);
                if (route == null) {
                    continue;
                }
                // ROUTES: 30 nodes, about 15 s of route work, more than any countdown (217 / 140 / 140 ticks). RETURN: 4, a
                // route that fits a countdown with its trips.
                com.google.gson.JsonArray nodes = route.getAsJsonArray("nodes");
                com.google.gson.JsonObject first = nodes.get(0).getAsJsonObject();
                for (int i = 1; i < (isReturn(name) ? 4 : 30); i++) {
                    com.google.gson.JsonObject copy = first.deepCopy();
                    copy.addProperty("start", false);
                    nodes.add(copy);
                }
                long30.put(s.name(), route);
                routed.add(s.name());
            }
            SimAutopilotTests.writeRoutes(ctx, long30);
            println(name, (isReturn(name) ? "short" : "long") + " routes in " + routed.size() + " room(s): " + routed);
        }
        try {
            body2(ctx, name, withMobs, failures, baseline, routed);
        } finally {
            if (routesFile != null) {
                java.nio.file.Path f = routesFile;
                String b = routesBefore;
                ctx.runOnClient(mc -> {
                    try {
                        if (b == null) {
                            java.nio.file.Files.deleteIfExists(f);
                        } else {
                            java.nio.file.Files.writeString(f, b);
                        }
                    } catch (java.io.IOException ignored) {
                        // cleanup must not replace the verdict
                    }
                    ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "reload");
                });
            }
        }
    }

    /** With no key a Quiz behind a wither door is never reached: put him inside it (walking in starts Oruo). */
    private static boolean placeInQuiz(ClientGameTestContext ctx, String name, List<String> failures) {
        // With no mobs no Wither Key drops, so a Quiz behind a wither door is never reached: start inside it (walking in
        // starts Oruo, as on Hypixel) and let Auto Clear take it from there.
        int[] area = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimQuizPuzzle",
                "oruoArea"));
        if (area == null) {
            failures.add("the sim has no Quiz area on this floor");
            return false;
        }
        // The Quiz's chunks are far from the spawn and not loaded yet (getBlockState reads air): go there first.
        SimMobFloorTests.teleport(ctx, (area[0] + area[2]) / 2 + 0.5, -37, (area[1] + area[3]) / 2 + 0.5);
        ctx.waitTicks(30);
        java.util.concurrent.atomic.AtomicReference<double[]> found = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean searched = new java.util.concurrent.atomic.AtomicBoolean();
        for (int tries = 0; tries < 5 && found.get() == null; tries++) {
            if (tries > 0) {
                ctx.waitTicks(40);
            }
            searched.set(false);
            ctx.runOnClient(mc -> standIn(mc, (area[0] + area[2]) / 2, (area[1] + area[3]) / 2, found, searched));
            ctx.waitFor(mc -> searched.get(), 400);
        }
        double[] spot = found.get();
        if (spot == null) {
            failures.add("no standable block in the Quiz around " + (area[0] + area[2]) / 2 + "," + (area[1] + area[3]) / 2);
            return false;
        }
        SimMobFloorTests.teleport(ctx, spot[0], spot[1], spot[2]);
        ctx.waitTicks(20);
        println(name, String.format(Locale.US, "placed in the Quiz at %.1f %.1f %.1f", spot[0], spot[1], spot[2]));
        return true;
    }

    private static final String OCC = "com.killer560.hub.autopuzzles.PartyOccupancy";

    /** A teammate seen in the Quiz this tick; {@code first} forgets every sighting and seats them 5 ticks before now. */
    private static String seatMate(ClientGameTestContext ctx, boolean first) {
        return ctx.computeOnClient(mc -> {
            int clock = (Integer) ModUnderTest.staticCall("com.killer560.hub.autopuzzles.AutoPuzzleActivity", "clock");
            Class<?>[] seat = {String.class, String.class, int.class};
            if (first) {
                ModUnderTest.staticCall(OCC, "reset", new Class<?>[0], new Object[0]);
                ModUnderTest.staticCall(OCC, "observe", seat, new Object[]{"Quiz", "Mate", clock - 5});
            }
            ModUnderTest.staticCall(OCC, "observe", seat, new Object[]{"Quiz", "Mate", clock});
            return (String) ModUnderTest.staticCall(OCC, "heldByOther", new Class<?>[]{String.class}, new Object[]{"Quiz"});
        });
    }

    private static String roomHere(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimAcQuiz1117Tests::roomHere);
    }

    private static String roomHere(Minecraft mc) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        return here < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{here});
    }

    private static void lostWay(ClientGameTestContext ctx, List<String> failures) {
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("the Autopilot refused to start");
            return;
        }
        int failed = 0;
        int secondAt = -1;
        int begunAt = -1;
        for (int t = 1; t <= 2400 && begunAt < 0 && (secondAt < 0 || t - secondAt <= LOSTWAY_BOUND); t++) {
            ctx.waitTicks(1);
            if (failed < 2 && ctx.computeOnClient(SimAcQuiz1117Tests::loseTheWay)) {
                failed++;
                println(LOSTWAY, "trip " + failed + " to the Quiz found no way, tick " + t);
                secondAt = failed == 2 ? t : -1;
            }
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "started"))) {
                begunAt = t;
            }
        }
        boolean gaveUp = LogTap.since(mark).stream().anyMatch(l -> l.contains("[AutoSecret] Quiz: Oruo never began after"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        println(LOSTWAY, "RESULT " + failed + " trip(s) found no way; Oruo began " + (begunAt < 0 ? "never"
                : begunAt - secondAt + " tick(s) after the second") + "; given up: " + gaveUp);
        if (failed < 2) {
            failures.add("setup: only " + failed + " trip(s) to the Quiz could be failed");
        } else if (begunAt < 0 || gaveUp) {
            failures.add("two trips that found no way, and the Quiz was " + (gaveUp ? "given up" : "not begun within " + LOSTWAY_BOUND + " ticks"));
        }
    }

    /** A trip to the Quiz is under way: it ends as one that found no path. */
    private static boolean loseTheWay(Minecraft mc) {
        if (!"Quiz".equals(dev.testkit.gametest.mod.Mod.field("autosecret.AutoSecretFeature", "target"))
                || !"TRAVEL".equals(String.valueOf(dev.testkit.gametest.mod.Mod.field("autosecret.AutoSecretFeature", "phase")))) {
            return false;
        }
        dev.testkit.gametest.mod.Mod.staticCall("modules.Activities", "stop", "mapwarps", "");
        dev.testkit.gametest.mod.Mod.staticCall("autosecret.AutoSecretFeature", "tripFailed", "no etherwarp path");
        return true;
    }

    private static void mate(ClientGameTestContext ctx, List<String> failures) {
        if (!placeInQuiz(ctx, MATE, failures)) {
            return;
        }
        String holder = seatMate(ctx, true);
        ctx.waitTicks(1);
        holder = seatMate(ctx, false);
        if (!"mate".equals(holder)) {
            failures.add("setup: the teammate does not hold the Quiz (holder " + holder + ")");
            return;
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        String left = null;
        int t = 0;
        for (; t < 900 && left == null; t++) {
            ctx.waitTicks(1);
            seatMate(ctx, false);
            String here = t % 5 == 0 ? roomHere(ctx) : null;
            if (here != null && !"Quiz".equals(here)) {
                left = here;
            }
        }
        List<String> log = LogTap.since(mark);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        boolean took = log.stream().anyMatch(l -> l.contains("[AutoClear] Quiz first: in it")
                || l.contains("[AutoClear] Quiz first: going to it") || l.contains("[AutoClear] at the Quiz"));
        boolean putOff = log.stream().anyMatch(l -> l.contains("[AutoClear] Quiz first: mate is already doing it"));
        println(MATE, "after " + t + " ticks: went for the Quiz=" + took + ", left it to the teammate=" + putOff
                + ", now clearing in " + left);
        if (took) {
            failures.add("Auto Clear took on a Quiz a teammate was already doing");
        }
        if (!putOff) {
            failures.add("Auto Clear never said it left the Quiz to the teammate");
        }
        if (left == null) {
            failures.add("Auto Clear never left the Quiz room for a room of its own");
        }
    }

    private static void body2(ClientGameTestContext ctx, String name, boolean withMobs, List<String> failures, boolean baseline,
                              java.util.Set<String> routed) {
        long mark = LogTap.mark();
        boolean secret = name.equals(SECRET) || name.equals(STAY) || name.equals(ROUTES) || isReturn(name) || name.equals(EARLY);
        int routedGaps = 0;
        String driver = secret ? AS : AUTO;
        if (name.equals(GO) || name.equals(PRESS)) {
            ctx.runOnClient(mc -> tapOn());
        }
        if (name.equals(PRESS)) {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(PRESS_DELAY_MS));
        }
        Loser loser = new Loser();
        if (secret) {
            if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
                failures.add("Auto Secret refused to start");
                return;
            }
        } else {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "start"));
        }
        int minutes = name.equals(LOST) ? 4 : Integer.getInteger("testkit.mobfloorMinutes", 12);
        int ticks = 0;
        int quizDoneAt = -1;
        long quizMark = -1;
        List<String> quizLog = null;   // the lines from Oruo's start to the Quiz done (LogTap keeps only the newest lines)
        boolean started = false;
        boolean stranded = false;
        int endedAt = -1;
        int inQuiz = 0;   // STAY: ticks in the Quiz between Oruo's start and the last answer, and the rooms he was in instead
        java.util.Set<String> away = new java.util.LinkedHashSet<>();
        for (; ticks < minutes * 1200; ticks += 5) {
            ctx.waitTicks(5);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add("the world went away");
                return;
            }
            boolean busy = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(driver, secret ? "isRunning" : "isBusy"));
            started |= busy;
            if (name.equals(LOST)) {
                ctx.runOnClient(mc -> loser.step());
            }
            if (name.equals(PIN_PARTY) && !stranded && inPocket(ctx)) {
                stranded = true;   // acquizlate3-1123: the 11-23 run ended a Dragon clear in the pocket no way leaves
                println(name, "in the Dragon pocket -63,-22,-175 at t=" + ticks / 20 + "s");
            }
            if (quizMark < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "started"))) {
                quizMark = LogTap.mark();
                if (name.equals(EARLY)) {
                    java.util.concurrent.atomic.AtomicInteger removed = new java.util.concurrent.atomic.AtomicInteger(-1);
                    ctx.runOnClient(mc -> removeMobs(mc, removed));
                    ctx.waitFor(mc -> removed.get() >= 0, 400);
                    // Auto Clear stays on (switching it off also stops the Autopilot's routes): every room counts as cleared
                    // for Auto Secret instead, so no clear is weighed in a countdown.
                    int marked = ctx.computeOnClient(mc -> markAllCleared());
                    println(name, "Oruo began: " + marked + " room(s) marked cleared for Auto Secret, removed " + removed.get() + " mob(s), only routes can fill the countdowns");
                }
            }
            if (name.equals(STAY) && quizMark >= 0 && quizDoneAt < 0) {
                // The mod's idle counter counts only countdowns it may leave in, so the room he stands in is judged.
                // Room and done flag are read in one tick: after the last answer he may leave within a tick or two.
                String here = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "done") ? null : roomHere(mc));
                if ("Quiz".equals(here)) {
                    inQuiz += 5;
                } else if (here != null) {
                    away.add(here);
                }
            }
            // Counted from Oruo's line, not from the press before it.
            if (quizDoneAt < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "done")
                    && (Boolean) ModUnderTest.staticCall(SIM_QUIZ, "isQuizComplete"))) {
                quizDoneAt = ticks;
                quizLog = LogTap.since(quizMark);
                if (!withMobs || secret) {
                    break;   // the wait case (and Auto Secret's, which then goes on to the whole floor) is over once the Quiz is
                }
            }
            if (started && !busy) {
                // With nothing else left it ends in the tick of the last press, before the sim has answered it.
                if (endedAt < 0) {
                    endedAt = ticks;
                }
                if (!secret || quizMark < 0 || ticks - endedAt >= 100) {
                    break;
                }
                println(name, "Auto Secret ended at tick " + endedAt + ", waiting for the sim to answer the last press (tick " + ticks + ")");
            }
            if (ticks % 1200 == 1195) {
                println(name, String.format(Locale.US, "t=%ds: %s", (ticks + 5) / 20,
                        ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(AUTO, "status")))));
            }
        }
        if (name.equals(GO) || name.equals(PRESS)) {
            ctx.waitTicks(20);   // the exit after the last answer
            ctx.runOnClient(mc -> tapOff());
        }
        if (name.equals(PRESS)) {
            ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
        }
        boolean stillBusy = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(driver, secret ? "isRunning" : "isBusy"));
        int idle = secret ? ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AS, "quizIdleTicks"))
                : baseline ? -1 : ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "quizIdleTicks"));
        int[] idleBy = null;
        if (secret) {
            try {
                idleBy = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(AS, "quizIdleByQuestion"));
            } catch (Throwable t) {
                println(name, "this jar has no quizIdleByQuestion: the total idle is judged");
            }
        }
        int gaps = secret ? 0 : baseline ? -1 : ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AUTO, "quizGapCount"));
        if (secret) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"test over", true}));
        } else {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        }
        List<String> log = quizLog != null ? quizLog : LogTap.since(mark);
        int lastAnswer = -1;
        int trips = 0;
        List<Integer> clears = new ArrayList<>();
        List<String> late = new ArrayList<>();
        List<Long> lateTicks = new ArrayList<>();
        for (int i = 0; i < log.size(); i++) {
            String l = log.get(i);
            if (l.contains("[Sim] room cleared:")) {
                clears.add(i);
            }
            if (l.contains("[AutoClear] Quiz countdown")) {
                println(name, "  " + l.replaceAll("^.*\\[AutoClear\\] ", ""));
            }
            // A countdown filled by clearing the room it already stands in ("... - fits, clearing it now") is a gap pick too.
            if (secret && l.contains("[AutoSecret] Quiz:") && (l.contains("meanwhile (") || l.contains("fits, clearing it now"))) {
                gaps++;
                println(name, "  " + l.substring(l.indexOf("[AutoSecret]")));
                Matcher g = GAP_ROOM.matcher(l);
                if (g.find() && routed.contains(g.group(1))) {
                    routedGaps++;
                }
            }
            if (isReturn(name) && l.contains("[AutoSecret] Quiz:") && l.contains("; doing ") && l.contains(" meanwhile (")) {
                trips++;   // counted as a gap above
            }
            if (isReturn(name) && l.contains("round trips (there + route + back)") && !l.contains("none fits")) {
                trips++;
                gaps++;   // a secret route taken in a countdown
                println(name, "  " + l.substring(l.indexOf("[AutoSecret]")));
            }
            Matcher m = ANSWERED.matcher(l);
            if (m.find()) {
                lastAnswer = i;
                long by = Long.parseLong(m.group(2)) - Long.parseLong(m.group(3));
                lateTicks.add(by);
                late.add("Q" + m.group(1) + " +" + by);
            }
        }
        // LOST is about refused presses: whether a round trip fits its countdowns is up to when he gets there, and it has its own proof.
        if (secret && !baseline && !name.equals(LOST) && (name.equals(ROUTES) || isReturn(name))) {
            // The route feature must have acted before anything else is judged (a run with Auto Routes off tests nothing route-related).
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("Auto Routes is off - no secret routes"))) {
                failures.add("Auto Routes was off: no route could run");
            }
            if (name.equals(ROUTES) ? routedGaps < 1 : trips < 1) {
                failures.add("Auto Routes never acted (" + (name.equals(ROUTES) ? "no countdown filled with a routed room" : "no round trip there + route + back was planned") + "): nothing below proves the route behavior");
            }
        }
        int between = 0;
        for (int c : clears) {
            between += quizLog != null && (lastAnswer < 0 || c < lastAnswer) ? 1 : 0;
        }
        String code = ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState",
                "mapCode")));
        println(name, String.format(Locale.US, "RESULT %s: floor %.1f s (%s), Quiz done at %s, answers %s, gap clears %d, rooms"
                        + " cleared during the Quiz %d, idle at the Quiz %d tick(s); map code %s", baseline ? "BASELINE" : "NEW",
                ticks / 20.0, stillBusy ? "still running at the limit" : "Auto Clear ended",
                quizDoneAt < 0 ? "never" : String.format(Locale.US, "%.1f s", quizDoneAt / 20.0), late, gaps, between, idle, code));
        if (idleBy != null) {
            println(name, "idle at the Quiz before answers 1/2/3: " + java.util.Arrays.toString(idleBy) + " tick(s)");
        }
        if (isReturn(name)) {
            try {
                println(name, "Quiz-gap clears cut for the trip back: "
                        + ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(AS, "quizGapCuts")));
            } catch (Throwable t) {
                println(name, "this jar has no quizGapCuts");
            }
        }
        if (lateTicks.size() != 3) {
            failures.add(lateTicks.size() + " of 3 Quiz answers (" + late + ")");
        }
        if (name.equals(PIN_PARTY) && stranded) {
            failures.add("landed in the Dragon pocket -63,-22,-175, which no warp or walk leaves");
        }
        if (name.equals(EARLY)) {
            early(name, log, failures);
            return;
        }
        if (name.equals(GO) || name.equals(PRESS)) {
            go(name, failures);
            return;
        }
        if (name.equals(LOST)) {
            long reopened = log.stream().filter(l -> l.contains("- it is open again")).count();
            for (String l : log) {
                if (l.contains("its last step got no answer") || l.contains("- it is open again")) {
                    println(name, "  " + l);
                }
            }
            println(name, "RESULT " + loser.lost + " press(es) refused, " + reopened + " question(s) opened again, answers " + late);
            if (loser.lost < 3 || reopened < 3) {
                failures.add(loser.lost + " press(es) lost and " + reopened + " question(s) opened again, want 3 of each");
            }
            for (int q = 0; q < lateTicks.size(); q++) {
                if (lateTicks.get(q) > LOST_LATE_BOUND) {
                    failures.add("question " + (q + 1) + " answered " + lateTicks.get(q) + " tick(s) after it opened (bound " + LOST_LATE_BOUND + ")");
                }
            }
            return;
        }
        if (isReturn(name)) {
            // acquizlate-1123 (killer560: "a second late rather than a second early ... no time limit"): a Quiz-gap task
            // that was started is finished: no cut (a), nothing started once the countdown is over but the rest of the room he
            // is in, its route after its clear (b), and an answer
            // is never early, so the return follows the task's end (c). Judged on every jar (the origin jar cuts).
            String in = null;
            for (String l : log) {
                in = l.contains("back to the Quiz") ? null : in;
                if (l.contains("cutting the clear of")) {
                    failures.add("a Quiz-gap clear was cut for the trip back: " + l.substring(l.indexOf("[AutoSecret]")));
                }
                Matcher g = GAP_START.matcher(l);
                Matcher to = GAP_ROOM.matcher(l);
                if (g.find()) {
                    String room = to.find() ? to.group(1) : "";
                    boolean due = Long.parseLong(g.group(1)) <= 0;
                    if (due && (room.isEmpty() || !room.equals(in))) {
                        failures.add("a gap task was started with the question already due: " + l);
                    }
                    in = due ? in : room;
                }
            }
            // Standing at the Quiz is judged by what it was weighing (acquizlate2-1123: the 96-tick stand of 11-23 had only
            // "(too long)" round trips left, nothing it could start, and flaked the old tick bound): it fails only when a
            // round trip that was NOT marked too long was passed over for "none fits, waiting at the Quiz".
            int waited = 0;
            for (String l : log) {
                int w = l.indexOf("-> none fits, waiting at the Quiz");
                int r = l.indexOf("round trips (there + route + back):");
                if (w < 0 || r < 0 || r > w) {
                    continue;
                }
                waited++;
                for (String cand : l.substring(r + 35, w).split(";")) {
                    if (!cand.isBlank() && !cand.contains("too long")) {
                        failures.add("it waited at the Quiz with a startable round trip left:" + cand + " (" + l.substring(l.indexOf("[AutoSecret]")) + ")");
                    }
                }
            }
            println(name, "waited at the Quiz " + waited + " time(s) with only too-long work left; idle ticks " + java.util.Arrays.toString(idleBy));
            if (gaps < 2 || between < 2) {
                failures.add("the countdowns were not filled with work (gap picks " + gaps + ", sim room clears " + between + ")");
            }
            return;
        }
        if (baseline) {
            return;
        }
        int bound = withMobs && !name.equals(STAY) ? LATE_BOUND : WAIT_LATE_BOUND;
        for (int q = 0; q < lateTicks.size(); q++) {
            if (lateTicks.get(q) > bound) {
                failures.add("question " + (q + 1) + " answered " + lateTicks.get(q) + " tick(s) after it opened (bound " + bound + ")");
            }
        }
        if (name.equals(STAY)) {
            if (gaps != 0 || between != 0 || !away.isEmpty() || inQuiz < 400) {
                failures.add("with the Quiz toggle off it did not stay (gap picks " + gaps + ", sim room clears between Oruo's start and"
                        + " the last answer " + between + ", in the Quiz " + inQuiz + " tick(s), want 400+, and in " + away + ")");
            }
        } else if (secret) {
            // His 11-18 run stood 128, 138 and 139 ticks at the Quiz with mob rooms uncleared; the three countdowns are 217 + 140 + 140.
            if (gaps < 2 || between < 2) {
                failures.add("Auto Secret did not fill the countdowns with clears (gap picks " + gaps + ", sim room clears between"
                        + " Oruo's start and the last answer " + between + ")");
            }
            if (name.equals(ROUTES) && routedGaps < 1) {
                failures.add("no countdown was filled with the clear of a room that has a secret route (gap clears " + gaps
                        + ", of rooms with routes " + routedGaps + ")");
            }
            if (idle > SECRET_IDLE_BOUND) {
                failures.add("it stood " + idle + " tick(s) at the Quiz waiting with rooms left (bound " + SECRET_IDLE_BOUND + ")");
            }
        } else if (withMobs) {
            if (gaps < 1 || between < 1) {
                failures.add("Auto Clear did not leave the Quiz to clear during a countdown (gap picks " + gaps
                        + ", sim room clears between Oruo's start and the last answer " + between + ")");
            }
            if (stillBusy) {
                failures.add("Auto Clear still running after " + minutes + " min");
            }
        } else {
            if (gaps != 0) {
                failures.add("with nothing to clear it still left the Quiz " + gaps + " time(s)");
            }
            if (idle < 100) {
                failures.add("it waited only " + idle + " tick(s) at the Quiz with nothing else to do (want the locks, 100+)");
            }
        }
    }

    /** {@link #LOST}: holds each question shut on the sim's side until one press on it was refused. */
    private static final class Loser {
        private int lost;
        private int question;
        private int refused;
        private long opens = -1;

        void step() {
            int now = (Integer) ModUnderTest.staticCall(SIM_QUIZ, "oruoRefused");
            if (opens >= 0) {
                if (now > refused) {
                    dev.testkit.gametest.mod.Mod.setField("roomsim.puzzles.SimQuizPuzzle", "oruoOpenAt", opens);
                    opens = -1;
                    lost++;
                }
                return;
            }
            int q = (Integer) ModUnderTest.staticCall(QUIZ_STATE, "question");
            long at = (Long) ModUnderTest.staticCall(SIM_QUIZ, "oruoOpenAt");
            if (q > question && q <= 3 && at > 0 && (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "awaitingAnswer")) {
                question = q;
                refused = now;
                opens = at;
                dev.testkit.gametest.mod.Mod.setField("roomsim.puzzles.SimQuizPuzzle", "oruoOpenAt", Long.MAX_VALUE / 2);
            }
        }
    }

    /** {@link #GO}'s wire, in the order the packets left: answer (a use on a button), use, shift, up, end (the client tick's end). */
    private static final List<String> WIRE = new ArrayList<>();
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
    private static boolean tapped;

    private static void tapOn() {
        WIRE.clear();
        prevTap = dev.testkit.harness.PacketTrace.tap;
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> chain = prevTap;
        dev.testkit.harness.PacketTrace.tap = p -> {
            if (chain != null) {
                chain.accept(p);
            }
            String what = p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket ? "end"
                    : p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket ? "use"
                    : p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket in ? in.input().shift() ? "shift" : "up"
                    : p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket u && Minecraft.getInstance().level != null
                    && Minecraft.getInstance().level.getBlockState(dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos())
                    .getBlock() instanceof net.minecraft.world.level.block.ButtonBlock ? "answer" : null;
            if (what != null) {
                synchronized (WIRE) {
                    WIRE.add(what);
                }
            }
        };
        tapped = true;
    }

    private static void tapOff() {
        if (tapped) {
            dev.testkit.harness.PacketTrace.tap = prevTap;
            tapped = false;
        }
    }

    /** {@link #GO}'s verdict: from each answer's click, the ticks to the sneak and to the first warp away. */
    private static void go(String name, List<String> failures) {
        List<String> wire;
        synchronized (WIRE) {
            wire = new ArrayList<>(WIRE);
        }
        int answers = 0;
        int withClick = 0;
        int inBound = 0;
        StringBuilder per = new StringBuilder();
        for (int i = 0; i < wire.size(); i++) {
            if (!wire.get(i).equals("answer")) {
                continue;
            }
            answers++;
            int ends = 0;
            int sneak = -1;
            int first = -1;
            int burst = 0;
            for (int j = i + 1; j < wire.size() && ends < 60; j++) {
                String w = wire.get(j);
                if (w.equals("end")) {
                    ends++;
                    if (first >= 0) {
                        break;
                    }
                } else if (w.equals("shift") && sneak < 0) {
                    sneak = ends;
                } else if (w.equals("use")) {
                    first = first < 0 ? ends : first;
                    burst++;
                }
            }
            withClick += sneak == 0 ? 1 : 0;
            inBound += first >= 0 && first <= GO_BOUND ? 1 : 0;
            per.append(" [answer ").append(answers).append(": sneak +").append(sneak).append(", first warp +").append(first)
                    .append(", ").append(burst).append(" in that tick]");
        }
        println(name, "RESULT left the Quiz after " + answers + " answer(s):" + per);
        if (answers < 3) {
            failures.add("only " + answers + " answer click(s) on the wire: nothing measured");
            return;
        }
        if (withClick < answers) {
            failures.add("the next trip's sneak went down with the answer's click only " + withClick + " of " + answers + " times:" + per);
        }
        if (inBound < 2) {
            failures.add("only " + inBound + " exit(s) had their first warp within " + GO_BOUND + " ticks of the answer's click:" + per);
        }
    }

    /**
     * {@link #EARLY}'s verdict: every "back to the Quiz" decision whose own countdown was weighed with a route listed (the
     * round-trips line of the same countdown and question) fails when the countdown is over the trip back + 20 (the jar's own
     * estimate; 40 on a jar that does not log it). The fix must also have acted: two countdowns filled with a route.
     */
    private static void early(String name, List<String> log, List<String> failures) {
        Map<String, Integer> listed = new HashMap<>();
        int filled = 0;
        int lateRuns = 0;
        boolean newJar = false;
        boolean planned = false;
        int backs = 0;
        for (String l : log) {
            Matcher w = WEIGHED.matcher(l);
            if (w.find()) {
                int rooms = 0;
                for (String cand : w.group(3).split(";")) {
                    rooms += cand.isBlank() ? 0 : 1;
                }
                listed.put(w.group(2) + "@" + w.group(1), rooms);
                if (!l.contains("none fits, waiting at the Quiz") && !l.contains("none fits with the spare")) {
                    filled++;
                    println(name, "  " + l.substring(l.indexOf("[AutoSecret]")));
                }
            }
            if (l.contains("[AutoSecret] Quiz:") && l.contains("; doing ") && l.contains(" meanwhile (")) {
                filled++;   // the plan's countdown (Solo 300): a late room is weighed inside it, there is no late rule to reach
                planned = true;
                println(name, "  " + l.substring(l.indexOf("[AutoSecret]")));
            }
            if (l.contains("- going rather than standing at the Quiz")) {
                filled++;
                lateRuns += l.contains("tick(s) late - going") ? 1 : 0;
                println(name, "  " + l.substring(l.indexOf("[AutoSecret]")));
            }
            Matcher b = BACK.matcher(l);
            if (b.find()) {
                backs++;
                long left = Long.parseLong(b.group(2));
                long trip = b.group(3) != null ? Long.parseLong(b.group(3)) : 20;
                newJar |= b.group(3) != null;
                Integer rooms = listed.get(b.group(1) + "@" + b.group(2));
                println(name, "  back to the Quiz with " + left + " tick(s) left, trip back ~" + trip + ", routes listed " + rooms);
                if (rooms != null && rooms > 0 && left > trip + 20) {
                    failures.add("went back to the Quiz " + left + " tick(s) before question " + b.group(1) + " opened (trip back ~"
                            + trip + ") with " + rooms + " route(s) still listed: " + l.substring(l.indexOf("[AutoSecret]")));
                }
            }
        }
        if (log.stream().anyMatch(l -> l.contains("Auto Routes is off - no secret routes"))) {
            failures.add("Auto Routes was off: no route could run");
        }
        println(name, "countdowns filled with a route " + filled + " (late " + lateRuns + "), returns to the Quiz " + backs);
        if (newJar && !planned && lateRuns < 1) {
            failures.add("no countdown was filled with a late route: the setup did not reach the late rule");
        }
        if (filled < 2) {
            failures.add("only " + filled + " countdown(s) were filled with a route (want 2+)");
        }
    }

    /** {@link #EARLY}: every room on the status list goes in Auto Secret's clearsDone (no gap clear is weighed). */
    @SuppressWarnings("unchecked")
    private static int markAllCleared() {
        try {
            java.lang.reflect.Field f = Class.forName(AS).getDeclaredField("clearsDone");
            f.setAccessible(true);
            java.util.Set<String> done = (java.util.Set<String>) f.get(null);
            int n = 0;
            for (SimAutopilotTests.Status st : SimAutopilotTests.readStatus(Minecraft.getInstance())) {
                n += done.add(st.name()) ? 1 : 0;
            }
            return n;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no clearsDone in " + AS, e);
        }
    }

    /** The sim's starred mob ids (a copy). */
    @SuppressWarnings("unchecked")
    private static java.util.Set<java.util.UUID> starredIds() {
        try {
            java.lang.reflect.Field s = Class.forName("com.killer560.hub.roomsim.SimMobs").getDeclaredField("STARRED");
            s.setAccessible(true);
            return new java.util.HashSet<>((java.util.Collection<java.util.UUID>) s.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no STARRED in SimMobs", e);
        }
    }

    /** Every starred mob the sim placed is in its dead set (SimMobs.STARRED / STARRED_DEAD). */
    @SuppressWarnings("unchecked")
    private static boolean allStarredDead() {
        try {
            Class<?> c = Class.forName("com.killer560.hub.roomsim.SimMobs");
            java.lang.reflect.Field s = c.getDeclaredField("STARRED");
            java.lang.reflect.Field d = c.getDeclaredField("STARRED_DEAD");
            s.setAccessible(true);
            d.setAccessible(true);
            return ((java.util.Set<java.util.UUID>) d.get(null)).containsAll((java.util.Collection<java.util.UUID>) s.get(null));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no STARRED / STARRED_DEAD in SimMobs", e);
        }
    }

    /** Server: every mob (not armor stands, not players) discarded; {@code out} gets the count when done. */
    private static void removeMobs(Minecraft mc, java.util.concurrent.atomic.AtomicInteger out) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            int n = 0;
            for (var level : server.getAllLevels()) {
                List<net.minecraft.world.entity.Entity> list = new ArrayList<>();
                java.util.Set<java.util.UUID> starred = starredIds();
                for (net.minecraft.world.entity.Entity e : level.getAllEntities()) {
                    boolean realPlayer = e instanceof net.minecraft.server.level.ServerPlayer sp
                            && server.getPlayerList().getPlayer(sp.getUUID()) == sp;
                    if (e instanceof net.minecraft.world.entity.Mob || !realPlayer && starred.contains(e.getUUID())) {
                        list.add(e);
                    }
                }
                for (net.minecraft.world.entity.Entity e : list) {
                    e.discard();
                    n++;
                }
            }
            out.set(n);
        });
    }

    /** Server: the lowest standable block (solid, two air above) at any height (Higher Blaze top-aligns the floor) in the column nearest (x, z), within 3. */
    /** Server area where walking in starts Oruo (the sim's private field; its getter hands back a copy). */
    private static void oruoArea(int[] area) {
        try {
            java.lang.reflect.Field f = Class.forName("com.killer560.hub.roomsim.puzzles.SimQuizPuzzle").getDeclaredField("oruoArea");
            f.setAccessible(true);
            f.set(null, area);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static double[] standNear(ClientGameTestContext ctx, int x, int z) {
        java.util.concurrent.atomic.AtomicReference<double[]> found = new java.util.concurrent.atomic.AtomicReference<>();
        java.util.concurrent.atomic.AtomicBoolean searched = new java.util.concurrent.atomic.AtomicBoolean();
        ctx.runOnClient(mc -> standIn(mc, x, z, found, searched));
        ctx.waitFor(mc -> searched.get(), 400);
        return found.get();
    }

    /** 1129-sim-acquiz-offspot: see {@link #OFFSPOT}. */
    private static void offSpot(ClientGameTestContext ctx, int[] area, List<String> failures) {
        if (area == null) {
            failures.add("the sim has no Quiz area on this floor");
            return;
        }
        // No walk-in anywhere while the case finds its spots.
        ctx.runOnClient(mc -> oruoArea(new int[]{1 << 24, 1 << 24, (1 << 24) + 1, (1 << 24) + 1}));
        int cx = (area[0] + area[2]) / 2;
        int cz = (area[1] + area[3]) / 2;
        SimMobFloorTests.teleport(ctx, cx + 0.5, -37, cz + 0.5);
        ctx.waitTicks(30);
        double[] mid = standNear(ctx, cx, cz);
        if (mid == null) {
            failures.add("no standable block in the Quiz around " + cx + "," + cz + " (setup)");
            return;
        }
        SimMobFloorTests.teleport(ctx, mid[0], mid[1], mid[2]);
        int waited = 0;
        while (waited < 400 && ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autopuzzles.AutoPuzzlesFeature",
                "quizAnswerSpot")) == null) {
            ctx.waitTicks(10);
            waited += 10;
        }
        net.minecraft.core.BlockPos spot = ctx.computeOnClient(mc -> (net.minecraft.core.BlockPos) ModUnderTest.staticCall(
                "com.killer560.hub.autopuzzles.AutoPuzzlesFeature", "quizAnswerSpot"));
        if (spot == null) {
            failures.add("Auto Quiz never found its answer spot in 20 s (the case could not act)");
            return;
        }
        double[] off = null;
        for (int[] d : new int[][]{{8, 0}, {-8, 0}, {0, 8}, {0, -8}}) {
            int x = spot.getX() + d[0];
            int z = spot.getZ() + d[1];
            if (x > area[0] + 2 && x < area[2] - 2 && z > area[1] + 2 && z < area[3] - 2) {
                off = standNear(ctx, x, z);
                if (off != null && Math.hypot(off[0] - spot.getX() - 0.5, off[2] - spot.getZ() - 0.5) > 3) {
                    break;
                }
                off = null;
            }
        }
        if (off == null) {
            failures.add("no standable block 8 off the answer spot " + spot.toShortString() + " (setup)");
            return;
        }
        SimMobFloorTests.teleport(ctx, off[0], off[1], off[2]);
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> oruoArea(new int[]{spot.getX() - 1, spot.getZ() - 1, spot.getX() + 1, spot.getZ() + 1}));
        println(OFFSPOT, String.format(Locale.US, "answer spot %s; walk-in shrunk to it; starting at %.1f %.1f %.1f",
                spot.toShortString(), off[0], off[1], off[2]));
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Auto Secret refused to start");
            return;
        }
        int began = -1;
        for (int t = 0; t < 400 && began < 0; t += 5) {
            ctx.waitTicks(5);
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "started"))) {
                began = t + 5;
            }
        }
        boolean hopped = LogTap.since(mark).stream().anyMatch(l -> l.contains("off the answer spot - warping onto it"));
        println(OFFSPOT, "Oruo began " + (began < 0 ? "never in 20 s" : began + " ticks after the start") + "; warped onto the"
                + " spot: " + hopped);
        if (began < 0 || began > OFFSPOT_BOUND) {
            failures.add("Oruo began " + (began < 0 ? "never in 400 ticks" : "after " + began + " ticks") + " (bound "
                    + OFFSPOT_BOUND + "): the Autopilot stood off the answer spot" + (hopped ? "" : " and never warped onto it"));
        }
    }

    private static void standIn(Minecraft mc, int x, int z, java.util.concurrent.atomic.AtomicReference<double[]> out,
                                java.util.concurrent.atomic.AtomicBoolean done) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> {
            try {
                var level = server.overworld();
                for (int r = 0; r <= 3 && out.get() == null; r++) {
                    for (int dx = -r; dx <= r && out.get() == null; dx++) {
                        for (int dz = -r; dz <= r && out.get() == null; dz++) {
                            for (int y = level.getMinY(); y < level.getMaxY() - 2; y++) {
                                net.minecraft.core.BlockPos b = new net.minecraft.core.BlockPos(x + dx, y, z + dz);
                                if (!level.getBlockState(b).getCollisionShape(level, b).isEmpty() && level.getBlockState(b.above()).isAir()
                                        && level.getBlockState(b.above(2)).isAir()) {
                                    out.set(new double[]{b.getX() + 0.5, y + 1, b.getZ() + 0.5});
                                    break;
                                }
                            }
                        }
                    }
                }
            } finally {
                if (out.get() == null) {
                    var level = server.overworld();
                    StringBuilder sb = new StringBuilder();
                    for (int y = level.getMinY(); y < level.getMaxY(); y++) {
                        var st = level.getBlockState(new net.minecraft.core.BlockPos(x, y, z));
                        if (!st.isAir()) {
                            sb.append(y).append('=').append(st.getBlock().getDescriptionId()).append(' ');
                        }
                    }
                    System.out.println("[1117-sim-acquiz-wait] DIAG column " + x + "," + z + " loaded="
                            + level.hasChunkAt(new net.minecraft.core.BlockPos(x, 70, z)) + ": " + sb);
                }
                done.set(true);
            }
        });
    }

    /** An F7 with the Quiz pinned; its code, or null when the pin was dropped. Client thread. */
    private static String planFloor(String name) {
        Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Map<Integer, String> pins = new HashMap<>();
        pins.put(14, "Quiz");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                Map.class}, new Object[]{floor, 2, 6, pins});
        if (planned == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        println(name, "planned an F7, pins kept: " + kept);
        if (kept == null || kept.isEmpty()) {
            return null;
        }
        return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }

    /**
     * Feet in the Dragon pocket system as the sim builds this floor (testkit block dump, 11-23): everything south of the
     * barrier row at z -177 from x -71 to -54 (the zombie's cavity, the one-block slit row z -176, the pocket over
     * -64..-60 x -175..-173 and the corridor z -172), closed by walls; no warp, walk or warp chain leads from it back out.
     */
    private static boolean inPocket(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.player != null && mc.player.getX() > -71.0 && mc.player.getX() < -54.0
                && mc.player.getZ() > -176.99 && mc.player.getZ() < -171.0 && mc.player.getY() > -25.0 && mc.player.getY() < -18.0);
    }

    private static void pocket(ClientGameTestContext ctx, String name, List<String> failures) {
        boolean noWait = name.equals(NOWAIT) || name.equals(BATCH);
        SimMobFloorTests.teleport(ctx, -69.5, -23, -180.5);
        ctx.waitTicks(40);
        if (name.equals(ANCHOR)) {
            net.minecraft.core.BlockPos feet = ctx.computeOnClient(mc -> mc.player.blockPosition());
            SimAutoSecretTests.setBlock(ctx, feet, net.minecraft.world.level.block.Blocks.SKELETON_SKULL.defaultBlockState());
            ctx.waitTicks(10);
            boolean landing = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.livemap.autoclear.TeleportUtils", "etherwarpable",
                    new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{feet.below()}));
            println(name, "skull at " + feet.toShortString() + ", block under him a landing: " + landing);
            if (landing || !ctx.computeOnClient(mc -> mc.player.blockPosition().equals(feet))) {
                failures.add("he is not standing on a block that is no landing (the case proves nothing)");
                return;
            }
        }
        // The Hyperion alone (sim bats blast through walls, and whether one lands near enough is chance) with hops off: the
        // only way to a mob is an etherwarp onto a block within the blast. A second starred zombie in the cavity at
        // -62,-22,-173 (the pocket's north side) is more than a blast from every block outside the pocket system, so only its blocks reach it: the
        // origin jar's plan lands him in there (the 11-23 trip did, for the cavity zombie its bats missed).
        java.util.concurrent.atomic.AtomicBoolean given = new java.util.concurrent.atomic.AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            java.util.UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems",
                            "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get(), 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setHyperionHops", false));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMobs$Kind", "ZOMBIE");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "spawnStarred", new Class<?>[]{Minecraft.class,
                    net.minecraft.core.BlockPos.class, k.getClass()}, new Object[]{mc, new net.minecraft.core.BlockPos(-62, -22, -173), k});
        });
        ctx.waitTicks(10);
        // acquiz-two-fails-1127: 0.2 ms way-out slices, so every chain search takes several ticks, as one did under load on
        // the main PC (11-27 lane: the first 2 ms slice did not answer and the trip went into the pocket before its verdict).
        // ptam-wayout-budget: the search runs off the client thread; its hook holds each search back 200 ms instead.
        String hook = noWait ? null : ctx.computeOnClient(mc -> slowExitHook(true));
        boolean sliceHook = hook != null;
        println(name, "slow way-out searches: " + (sliceHook ? "on (" + hook + ")" : noWait ? "off (full speed)" : "no hook in this jar"));
        long mark = LogTap.mark();
        java.util.concurrent.atomic.AtomicReference<String> end = new java.util.concurrent.atomic.AtomicReference<>();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, java.util.function.Consumer.class},
                new Object[]{"Dragon", (Runnable) () -> end.set("done"),
                        (java.util.function.Consumer<String>) why -> end.set("gave up: " + why)}));
        boolean in = false;
        int t = 0;
        int step = noWait ? 1 : 2;
        // NOWAIT: the tick each "trip onto X waits" line was first seen, and the longest a trip stood until X's verdict.
        java.util.Map<String, Integer> waitingSince = new java.util.HashMap<>();
        int longestWait = 0;
        String longestAt = "none";
        int seen = 0;
        int refusals = 0;
        for (; t < 1200 && end.get() == null && !in; t += step) {
            ctx.waitTicks(step);
            in = inPocket(ctx);
            if (noWait) {
                List<String> now = LogTap.since(mark);
                for (; seen < now.size(); seen++) {
                    String l = now.get(seen);
                    if (l.contains("[AutoClear] no way out of")) {
                        refusals++;
                    }
                    java.util.regex.Matcher w = WAITS.matcher(l);
                    if (w.find()) {
                        waitingSince.putIfAbsent(w.group(1), t);
                        continue;
                    }
                    java.util.regex.Matcher v = VERDICT.matcher(l);
                    if (v.find() && waitingSince.containsKey(v.group(1))) {
                        int waited = t - waitingSince.remove(v.group(1));
                        if (waited > longestWait) {
                            longestWait = waited;
                            longestAt = v.group(1);
                        }
                    }
                }
            }
        }
        for (var e : waitingSince.entrySet()) {   // still waiting at the end
            if (t - e.getValue() > longestWait) {
                longestWait = t - e.getValue();
                longestAt = e.getKey() + " (no verdict yet)";
            }
        }
        net.minecraft.world.phys.Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        if (sliceHook) {
            ctx.runOnClient(mc -> slowExitHook(false));
        }
        List<String> log = LogTap.since(mark);
        long acted = log.stream().filter(l -> l.contains("[Bat] decision for") || l.contains("[AutoClear] etherwarp toward")).count();
        boolean weighed = log.stream().anyMatch(l -> l.contains("[AutoClear] no way out of"));
        boolean landed = in;
        for (String l : log) {
            if (l.contains("way out of") || l.contains("no way back out") || l.contains("waits for its way-out check")) {
                println(name, "  " + l.substring(l.indexOf("[AutoClear]")));
            }
        }
        println(name, String.format(Locale.US, "RESULT after %.1f s: %s, at %.2f %.2f %.2f, %d Auto Clear decision(s), pocket"
                + " weighed %s, landed in it %s", t / 20.0, end.get() == null ? (in ? "in the pocket" : "still running") : end.get(),
                at.x, at.y, at.z, acted, weighed, landed));
        if (acted == 0) {
            failures.add("Auto Clear never acted in Dragon (the case proves nothing)");
        }
        // acpocket-perf-1124: the way-out search runs a slice a tick; its log line carries the slice count and longest slice.
        java.util.regex.Matcher sl = java.util.regex.Pattern.compile("slice\\(s\\), longest|on the way-out thread").matcher(String.join("\n", log));
        int judged = 0;
        while (sl.find()) {
            judged++;
        }
        double maxSlice = ctx.computeOnClient(mc -> (Double) ModUnderTest.staticCall(AUTO, "exitMaxSliceMs"));
        // ptam-wayout-budget: each verdict line carries its own client-thread share; the session's very first search also
        // pays one-time class and lambda set-up (26 ms once in the 11-27 run), so one line over 8 ms is allowed.
        java.util.regex.Matcher cm = java.util.regex.Pattern.compile("([\\d.]+) ms on the client thread").matcher(String.join("\n", log));
        int perLine = 0;
        List<String> slow = new ArrayList<>();
        while (cm.find()) {
            perLine++;
            if (Double.parseDouble(cm.group(1)) > 8.0) {
                slow.add(cm.group(1) + " ms");
            }
        }
        println(name, String.format(Locale.US, "way-out searches judged: %d, longest client-thread share %.1f ms (session),"
                + " lines over 8 ms: %s", judged, maxSlice, slow));
        if (judged == 0) {
            failures.add("no way-out chain search ran (the budget check proves nothing)");
        } else if (perLine > 0 ? slow.size() > 1 : maxSlice > 8.0) {
            failures.add("way-out searches took " + (perLine > 0 ? slow : maxSlice + " ms") + " of the client thread (allowed 8)");
        }
        if (noWait) {
            println(name, "longest trip wait for a way-out verdict: " + longestWait + " tick(s) at " + longestAt);
            if (longestWait > 2) {
                failures.add("a trip stood " + longestWait + " ticks waiting for the way-out verdict of " + longestAt
                        + " (allowed 2): the search must not hold him idle");
            }
        }
        if (name.equals(BATCH)) {
            println(name, refusals + " block(s) refused one verdict at a time");
            if (refusals == 0) {
                failures.add("no block was refused (the pocket was never weighed: the batch case proves nothing)");
            } else if (refusals > BATCH_MAX_REFUSALS) {
                failures.add(refusals + " blocks were refused one verdict at a time (allowed " + BATCH_MAX_REFUSALS
                        + "): the plan must not ask a pocket's blocks one by one");
            }
        }
        // A roam trip's wait has no line of its own, only the idle hold's.
        if (sliceHook && log.stream().noneMatch(l -> l.contains("waits for its way-out check")
                || l.contains("on 'waiting for a way-out check'"))) {
            failures.add("no trip waited for a way-out verdict with 0.2 ms slices (the race the 11-27 lane hit was not exercised)");
        }
        if (landed) {
            failures.add("Auto Clear landed him in the Dragon pocket (south of the barrier row, x -71..-54), which no warp or walk leaves");
        } else if (!weighed) {
            failures.add("no block was found with no way out (no 'no way out of' line): the case proves nothing");
        }
    }

    private static final java.util.regex.Pattern WAITS = java.util.regex.Pattern.compile("trip onto (-?\\d+, -?\\d+, -?\\d+) waits for its way-out check");
    private static final java.util.regex.Pattern VERDICT = java.util.regex.Pattern.compile("(?:no )?way out of (-?\\d+, -?\\d+, -?\\d+)[: ]");

    /** Makes way-out searches slow (on) or puts them back (off); the hook's name, or null when the jar has none. */
    private static String slowExitHook(boolean on) {
        try {
            ModUnderTest.staticCall(AUTO, "exitDelayMsForTest", new Class<?>[]{long.class}, new Object[]{on ? 200L : 0L});
            return "searches held back 200 ms";
        } catch (AssertionError e) {
            try {
                ModUnderTest.staticCall(AUTO, "exitSliceNsForTest", new Class<?>[]{long.class},
                        new Object[]{on ? 200_000L : 2_000_000L});
                return "0.2 ms slices";
            } catch (AssertionError e2) {
                return null;
            }
        }
    }

    /** One row and one verdict per case, so a failure is named by its own id and not by the last case that ran. */
    private static void row(String name, List<String> failures) {
        String detail = failures.isEmpty() ? "PASS" : failures.size() + " problem(s): " + String.join("; ", failures);
        Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!failures.isEmpty()) {
            SuiteVerdict.failCase(name, new AssertionError(detail));
        }
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
