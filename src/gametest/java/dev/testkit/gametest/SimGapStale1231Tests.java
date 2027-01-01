package dev.testkit.gametest;

import dev.testkit.gametest.SimAutoCryptPrince1225Tests.Line;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * gapplan-stale-1231: the plan a puzzle's wait goes by names nothing that is over. Leaves, on the floor of
 * 1225-sim-autocrypt-prince-gap, is cleared and its Prince dies while the board waits; its secrets are had, so from there on no plan
 * may name Leaves, and when the board comes first in the plan he goes back to it.
 * <ul>
 *   <li>1231-sim-gapstale-ttt: Tic Tac Toe's reply wait.</li>
 *   <li>1231-sim-gapstale-quiz: the Quiz's countdown.</li>
 *   <li>1231-sim-gapstale-away: Leaves was cleared long ago and its Prince still lives: the reply wait goes for him alone.</li>
 * </ul>
 * An origin jar still puts the dead Prince first in the next plan ("the plan's order 999.0 s") and goes to the room behind the board.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimGapStale1231Tests implements FabricClientGameTest {
    private static final String TTT = "1231-sim-gapstale-ttt";
    private static final String QUIZ = "1231-sim-gapstale-quiz";
    private static final String AWAY = "1231-sim-gapstale-away";
    private static final String ROOM = "Leaves";
    private static final Set<String> ROOMS = Set.of(ROOM, "Crypt", "Andesite");
    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    /** The order a plan settled on, room by room. */
    private static final Pattern ORDER = Pattern.compile("(?:the run played on ends sooner|the plan's own order stays): (.+?) \\| all in");
    private static final Pattern NEXT = Pattern.compile("(?:gap: .* done - (.+?) before the board|opens; (?:clearing|doing) (.+?) meanwhile)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : List.of(TTT, QUIZ, AWAY)) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            boolean routes = ctx.computeOnClient(mc -> (Boolean) Mod.get("autoroutes.AutoRoutesConfig", "isEnabled"));
            Object mode = ctx.computeOnClient(mc -> Mod.get("autosecret.AutoSecretConfig", "getMode"));
            Integer render = SimTrapRoutes1121Tests.setUp(ctx, name);
            if (render == null) {
                continue;
            }
            Report.caseStarted(name);
            List<String> bad = new ArrayList<>();
            String detail = "";
            List<AutoCloseable> back = new ArrayList<>();
            try {
                // Only with these is the run played on weighed in a wait.
                ctx.runOnClient(mc -> {
                    back.add(Mod.with("autosecret.AutoSecretConfig", "SkipUnneededSecrets", true));
                    back.add(Mod.with("autosecret.AutoSecretConfig", "ClearBeforeSecret", false));
                    back.add(Mod.with("autosecret.AutoSecretConfig", "LeaveQuiz", true));
                });
                SimAutoSecretTests.writeRoutes(ctx, Map.of());
                detail = gap(ctx, name, bad);
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                bad.add("threw: " + t);
            } finally {
                ctx.runOnClient(mc -> {
                    SimAutoCryptPrince1225Tests.stop();
                    for (AutoCloseable c : back) {
                        try {
                            c.close();
                        } catch (Exception e) {
                            bad.add("a setting was not put back: " + e);
                        }
                    }
                    SimAutoCryptPrince1225Tests.configure(false, false, "SOLO_300");
                    SimAutoCryptPrince1225Tests.paul("AUTO");
                    Mod.set("autosecret.AutoSecretConfig", "setDoPuzzles", true);
                    Mod.set("autosecret.AutoSecretConfig", "setMode", mode);
                    Mod.set("autoclear.AutoClearConfig", "setEnabled", false);
                    Mod.set("autoroutes.AutoRoutesConfig", "setEnabled", routes);
                    Mod.staticCall("roomsim.SimMobFloor", "setEnabled", false);
                });
                SimTrapRoutes1121Tests.tearDown(ctx, render);
                System.out.println("[" + name + "] " + (bad.isEmpty() ? "PASS " + detail : "FAIL " + String.join("; ", bad)));
                Report.caseFinished(name, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                        bad.isEmpty() ? detail : String.join("; ", bad), List.of(), List.of());
                SuiteVerdict.finished(name);
            }
        }
    }

    private static String gap(ClientGameTestContext ctx, String name, List<String> bad) {
        boolean quiz = name.equals(QUIZ);
        boolean away = name.equals(AWAY);
        Set<String> rooms = away ? Set.of("Crypt", "Andesite") : ROOMS;
        String board = quiz ? "Quiz" : "Tic Tac Toe";
        if (!SimAutoCryptPrince1225Tests.board(ctx, rooms, bad)) {
            return "";
        }
        ctx.runOnClient(mc -> {
            SimAutoCryptPrince1225Tests.configure(true, true, "SOLO_300");
            Mod.set(AP, "setAutoTicTacToeEnabled", !quiz);
            Mod.set(AP, "setAutoQuizEnabled", quiz);
            if (quiz) {
                Mod.set("puzzlesolvers.QuizSolverConfig", "setEnabled", true);
                Mod.set("autosecret.AutoSecretConfig", "setQuizFirst", true);   // else he stays for every question
            }
        });
        if (quiz) {
            SimAutoClearTests.openShutDoors(ctx);
            BlockPos zero = ctx.computeOnClient(mc -> (BlockPos) Mod.staticCall("livemap.DungeonLayout", "cellCenter", 0));
            SimAutoClearTests.Room r = SimAutoClearTests.floor(ctx).stream().filter(x -> x.name().equals("Quiz")).findFirst().orElseThrow();
            String in = SimAutoCryptPrince1225Tests.stand(ctx, "Quiz", Math.round((r.x() - zero.getX()) / 32f),
                    Math.round((r.z() - zero.getZ()) / 32f));
            if (!"Quiz".equals(in)) {
                bad.add("he stands in " + in + ", not in the Quiz");
                return "";
            }
        }
        // His tomb is known before the first decision, as it is after a few rooms of a real run: only then a plan holds his step.
        long mark = LogTap.mark();
        for (int i = 0; i < 40 && LogTap.since(mark).stream().noneMatch(l -> l.contains("a Prince's tomb in " + ROOM)); i++) {
            ctx.runOnClient(mc -> Mod.staticCall("autosecret.AutoCrypt", "learn", mc.level,
                    Mod.staticCall("livemap.DungeonLayout", "capture"), Mod.staticCall("livemap.RoomStatus", "rooms")));
            ctx.waitTicks(1);
        }
        if (LogTap.since(mark).stream().noneMatch(l -> l.contains("a Prince's tomb in " + ROOM))) {
            bad.add("the tomb in " + ROOM + " was not found");
            return "";
        }
        boolean[] looked = {!quiz};
        List<Line> log = SimAutoCryptPrince1225Tests.run(ctx, name, "", 3000, false, bad, l -> {
            if (!looked[0]) {
                looked[0] = true;
                // What a decision before the Quiz leaves behind: Quiz First goes there without one when it is open from the start.
                ctx.runOnClient(mc -> Mod.staticCall("autosecret.AutoCrypt", "look",
                        Mod.staticCall("livemap.DungeonLayout", "capture"), Mod.staticCall("livemap.RoomStatus", "rooms"), Map.of()));
            }
            return SimAutoCryptPrince1225Tests.cleared(l, rooms) && l.get(l.size() - 1).tick()
                        > l.get(SimAutoCryptPrince1225Tests.at(l, 0, "[Sim] room cleared: ")).tick() + 100;
        });
        int fell = SimAutoCryptPrince1225Tests.at(log, 0, SimAutoCryptPrince1225Tests.PRINCE_FELL);
        if (away) {
            int over = Math.max(SimAutoCryptPrince1225Tests.at(log, 0, "TicTacToeSolver] game over"),
                    SimAutoCryptPrince1225Tests.at(log, 0, "TicTacToe: game over"));
            int went = SimAutoCryptPrince1225Tests.at(log, 0, "- the Prince in " + ROOM + " meanwhile");
            if (fell < 0 || over >= 0 && over < fell) {
                bad.add("the Prince of " + ROOM + " was not taken while the board waited (dead at line " + fell + ", game over at " + over + ")");
            } else if (went < 0 || went > fell) {
                bad.add("nothing proved: no wait went for him alone (" + went + ", dead at " + fell + ")");
            }
        }
        int clear = away ? 0 : SimAutoCryptPrince1225Tests.at(log, 0, "[Sim] room cleared: " + ROOM + " (");
        if (fell < 0 || clear < 0) {
            bad.add("nothing proved: " + ROOM + " cleared at line " + clear + ", its Prince dead at " + fell);
            return "";
        }
        int from = Math.max(fell, clear);
        // The first plan after it must be the wait's own: a decision between would have looked at the tomb again.
        int plans = 0;
        String order = "";
        String first = "";
        for (Line l : log.subList(from, log.size())) {
            Matcher m = ORDER.matcher(l.text());
            if (m.find()) {
                plans++;
                order = m.group(1);
                first = first.isEmpty() ? order : first;
                if (List.of(order.split(" > ")).contains(ROOM)) {
                    bad.add("tick " + l.tick() + ": a plan still names " + ROOM + ": " + order);
                }
            }
            Matcher n = NEXT.matcher(l.text());
            if (n.find() && order.startsWith(board)) {
                bad.add("tick " + l.tick() + ": the board comes first in the plan, he goes to " + (n.group(1) == null ? n.group(2) : n.group(1)));
            }
        }
        int gapPlan = SimAutoCryptPrince1225Tests.at(log, from, quiz ? "until question " : "Tic Tac Toe gap, the plan: ");
        int decide = SimAutoCryptPrince1225Tests.at(log, from, "[Autopilot] decide (SOLO)");
        if (gapPlan < 0 || decide >= 0 && decide < gapPlan) {
            bad.add("nothing proved: no plan of the wait between the Prince's death and the next decision (" + gapPlan + ", " + decide + ")");
        }
        if (plans == 0) {
            bad.add("nothing proved: no run was weighed after the Prince's death");
        }
        SimAutoCryptPrince1225Tests.everyRoom(log, rooms, "", bad);
        return plans + " plan(s) after the Prince of " + ROOM + " fell at tick " + log.get(from).tick() + ", the first: " + first
                + "; run over at tick " + log.get(log.size() - 1).tick();
    }
}
