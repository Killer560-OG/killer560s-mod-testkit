package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1225-sim-acquiz-puzzlegap} (ac-roomorder-1225, killer560 2026-12-25: "Why would it go towards Boulder but not do Boulder?"): the
 * Dungeons Autopilot at Solo 300 on {@link RushFloors1223#QUIZ} with Boulder one room from the Quiz and every other room done. Boulder
 * is priced at about 5 s and the first question opens after 11 s, so Boulder is done in a countdown. It takes longer here (he walks out of
 * the room), and a visit once begun is finished: the question is answered as soon as he is back. An origin jar's countdown lists no
 * puzzle: it stands at the Quiz and does Boulder after it.
 */
public class SimAcQuizPuzzleGap1225Tests implements FabricClientGameTest {
    private static final String NAME = "1225-sim-acquiz-puzzlegap";
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String ASC = "autosecret.AutoSecretConfig";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    private static final String STATE = "roomsim.SimRoomState";
    private static final String PUZZLE = "Boulder";
    /** The wither doors on the way to the Quiz, open from the start. */
    private static final int[] OPEN = {83, 61, 37};
    /** Ticks an answer may come after its question opened, or after Boulder was done when that is later (the trip back and the click). */
    private static final int LATE = 60;
    private static final Pattern ANSWERED = Pattern.compile("Sim quiz: question (\\d) answered at server tick (\\d+) \\(open from (\\d+)");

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
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        List<String> bad = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        Deque<AutoCloseable> back = new ArrayDeque<>();
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            ctx.runOnClient(mc -> settings(back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(floor(),
                    Map.of("Three Weirdos", "Ice Fill", "Steps", PUZZLE))));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
            } else {
                SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
                ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
                run(ctx, bad, facts);
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    Mod.staticCall(AS, "stop", "test over", true);
                } finally {
                    SimAcRushFirst1223Tests.putBack(back);
                }
            });
            SimMobFloorTests.leave(ctx);
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
            String detail = String.join("; ", facts) + (bad.isEmpty() ? "" : " | FAILED: " + String.join("; ", bad));
            System.out.println("[" + NAME + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
            Report.caseStarted(NAME);
            Report.caseFinished(NAME, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(NAME);
        }
        if (!bad.isEmpty()) {
            throw new AssertionError(String.join("; ", bad));
        }
    }

    /** That floor with the room next to the Quiz's neighbor made a dead end, as a puzzle is: Hall hangs off Redstone Warrior instead. */
    private static RushFloors1223.Floor floor() {
        RushFloors1223.Floor f = RushFloors1223.QUIZ;
        return new RushFloors1223.Floor(f.rooms().stream().map(r -> r.replace("Steps|NORMAL", "Steps|PUZZLE")).toList(),
                f.doors().replace(" 3N ", " 13N "));
    }

    private static void settings(Deque<AutoCloseable> back) {
        back.push(Mod.with(ASC, "AutoEnable", false));
        back.push(Mod.with(ASC, "QuizFirst", true));
        back.push(Mod.with(ASC, "IceFillFirst", false));
        back.push(Mod.with(ASC, "DoPuzzles", true));
        back.push(Mod.with(ASC, "AutoClearRooms", true));
        back.push(Mod.with(ASC, "Mode", Mod.enumValue(ASC + "$Mode", "SOLO_300")));
        back.push(Mod.with(ASC, "BloodRush", Mod.enumValue(ASC + "$BloodRush", "NONE")));
        back.push(Mod.with("autoclear.AutoClearConfig", "Enabled", true));
        back.push(Mod.with("autoroutes.AutoRoutesConfig", "Enabled", false));
        for (String on : List.of("AutoPuzzlesMasterEnabled", "EtherwarpReposition", "AutoPuzzlePathingEnabled", "AutoQuizEnabled", "AutoBoulderEnabled")) {
            back.push(Mod.with(AP, on, true));
        }
        for (String off : List.of("AutoIceFillEnabled", "AutoWeirdosEnabled", "AutoBlazeEnabled", "AutoBeamsEnabled", "AutoIcePathEnabled",
                "AutoWaterEnabled", "AutoTicTacToeEnabled", "AutoTeleportMazeEnabled")) {
            back.push(Mod.with(AP, off, false));
        }
        back.push(Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true));
        back.push(Mod.with("puzzlesolvers.BoulderSolverConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "Enabled", true));
        back.push(Mod.with("livemap.LiveMapConfig", "InteractiveMapEnabled", true));
    }

    private static void run(ClientGameTestContext ctx, List<String> bad, List<String> facts) {
        List<String> mobs = SimAutoClearTests.floor(ctx).stream().filter(r -> r.mob() && !r.cleared()).map(SimAutoClearTests.Room::name).toList();
        ctx.runOnClient(mc -> {
            for (int door : OPEN) {
                Mod.staticCall("roomsim.SimDoors", "openDoorAtCell", mc, door);
            }
            mobs.forEach(n -> Mod.staticCall(STATE, "markCleared", n));
            Mod.staticCall(STATE, "markCleared", "New Trap");
        });
        ctx.waitTicks(60);
        long seen = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(AS, "startAutopilot")))) {
            bad.add("the Autopilot refused to start");
            return;
        }
        List<String> late = new ArrayList<>();
        List<String> said = new ArrayList<>();
        int worst = 0;
        int outAt = -1;
        int quizAt = -1;
        int puzzleAt = -1;
        int t = 0;
        for (; t < 3000 && (quizAt < 0 || puzzleAt < 0); t++) {
            ctx.waitTicks(1);
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                Matcher a = ANSWERED.matcher(l);
                if (a.find()) {
                    int by = Integer.parseInt(a.group(2)) - Integer.parseInt(a.group(3));
                    late.add(a.group(1) + ": " + by);
                    worst = Math.max(worst, outAt < 0 ? by : Math.min(by, t - outAt));
                } else if (l.contains("[Autopilot] done PUZZLE " + PUZZLE)) {
                    outAt = t;
                } else if (l.contains("[AutoSecret] Quiz: ")) {
                    said.add(l.replaceAll("^.*\\[AutoSecret\\] Quiz: ", "") + " at " + t);
                }
            }
            seen = upTo;
            quizAt = quizAt < 0 && done(ctx, "Quiz") ? t : quizAt;
            puzzleAt = puzzleAt < 0 && done(ctx, PUZZLE) ? t : puzzleAt;
        }
        int idle = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(AS, "quizIdleTicks"));
        facts.add("Quiz done at tick " + quizAt + ", " + PUZZLE + " at " + puzzleAt + ", out of it at " + outAt + "; answers after their question opened " + late
                + "; stood at the Quiz " + idle + " ticks; countdowns " + said);
        if (quizAt < 0 || puzzleAt < 0) {
            bad.add("want both the Quiz and " + PUZZLE + " done within " + t + " ticks");
            return;
        }
        if (puzzleAt >= quizAt) {
            bad.add("want " + PUZZLE + ", one room from the Quiz, done in a countdown, not after the Quiz");
        }
        if (late.size() != 3 || worst > LATE) {
            bad.add("want all three questions answered, each within " + LATE + " ticks of its opening or of the end of " + PUZZLE);
        }
    }

    private static boolean done(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("roomsim.puzzles.SimPuzzles", "isRoomComplete", room));
    }
}
