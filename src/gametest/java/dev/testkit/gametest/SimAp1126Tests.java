package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dungeons Autopilot, mod autopilot-tracker-quiz-1126 (killer560, 2026-11-26 8:56 PM, his F7 on jar 104060208). Sim F7s,
 * Autopilot solo with Do Puzzles, Auto Ice Fill and Ice Fill First on.
 * <ul>
 *   <li>1126-sim-ap-quiz-mid-icefill: the Quiz is hidden from the map (RoomStatus.hiddenForTest) until he first stands in
 *   Ice Fill, then shown. Auto Ice Fill must finish the section it is on and stop there (the "section N done ... opening
 *   the Quiz first" line), the Quiz is opened next, and Ice Fill is finished after the Quiz is open; both get solved. Two
 *   floors: Quiz First off (the Autopilot's own pick) and on (Quiz First's).</li>
 *   <li>1223-sim-ap-icefill-hold (mod icefill-hold-ended-1223): the same with his settings, Ice Fill First off and Quiz
 *   First on, so Ice Fill is an ordinary puzzle pick. The stop between two sections read as the puzzle's end and the rest of
 *   Ice Fill was never done. It must also be left in the tick Auto Ice Fill stops.</li>
 *   <li>1126-sim-ap-tracker-alldoors: Ice Fill sits behind a shut wither door, no key held: the published plan the
 *   Progress HUD draws lists it anyway, the header has the time left, and a plan longer than the shown rows ends in
 *   "+N more".</li>
 *   <li>1126-sim-ap-witherdoor-puzzle: the same floor, a key given: the Autopilot picks that wither door for Ice Fill
 *   (the "Puzzle Ice Fill behind it, a key held" line) within 30 s, the door opens and Ice Fill is solved.</li>
 * </ul>
 */
public class SimAp1126Tests implements FabricClientGameTest {

    private static final String MID = "1126-sim-ap-quiz-mid-icefill";
    private static final String HOLD = "1223-sim-ap-icefill-hold";
    private static final String TRACK = "1126-sim-ap-tracker-alldoors";
    private static final String DOOR = "1126-sim-ap-witherdoor-puzzle";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String QUIZ_STATE = "com.killer560.hub.puzzlesolvers.QuizState";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String ROOM_STATUS = "com.killer560.hub.livemap.RoomStatus";
    private static final String FILLED = "Sim ice fill: fill crossed";
    /** {Entrance cell, Ice Fill cell, Quiz cell, Room Order, Quiz First}, as 1126-sim-acquiz-before-icefill. */
    private static final String[][] MID_FLOORS = {{"0", "1", "35", "LEAST_ETHERWARPS", "false"},
            {"5", "4", "30", "EDGES_IN", "true"}};
    /** His Room Order and Quiz First (config of 12-23). */
    private static final String[][] HOLD_FLOORS = {{"0", "1", "35", "LEAST_ETHERWARPS", "true"},
            {"5", "4", "30", "LEAST_ETHERWARPS", "true"}};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        boolean mid = !Scenario.skip(MID);
        boolean hold = !Scenario.skip(HOLD);
        boolean track = !Scenario.skip(TRACK);
        boolean door = !Scenario.skip(DOOR);
        if (!mid && !hold && !track && !door) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            for (String n : List.of(MID, HOLD, TRACK, DOOR)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "the Autopilot is cheat build only");
            }
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            for (String n : List.of(MID, HOLD, TRACK, DOOR)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "needs real room captures and room database");
            }
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        try {
            if (mid) {
                mid(ctx, MID, MID_FLOORS, failures);
            }
            if (hold) {
                mid(ctx, HOLD, HOLD_FLOORS, failures);
            }
            if (track || door) {
                doorCases(ctx, track, door, failures);
            }
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            hide(null);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    // ---- 1126-sim-ap-quiz-mid-icefill ----------------------------------------------------------------------------------

    private static void mid(ClientGameTestContext ctx, String name, String[][] floors, List<String> allFailures) {
        boolean iceFillFirst = !name.equals(HOLD);
        List<String> failures = new ArrayList<>();
        int judged = 0;
        for (String[] v : floors) {
            for (int attempt = 0; attempt < 3; attempt++) {
                String tag = "floor E" + v[0] + " I" + v[1] + " Q" + v[2] + " " + v[3] + " quizFirst=" + v[4];
                Map<Integer, String> pins = new HashMap<>();
                pins.put(Integer.parseInt(v[0]), "Entrance");
                pins.put(Integer.parseInt(v[1]), "Ice Fill");
                pins.put(Integer.parseInt(v[2]), "Quiz");
                if (!build(ctx, name, pins, tag, failures)) {
                    break;
                }
                try {
                    hide("Quiz");
                    configure(ctx, Boolean.parseBoolean(v[4]), true, v[3]);
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                            "setIceFillFirst", iceFillFirst));
                    long mark = LogTap.mark();
                    if (!start(ctx)) {
                        failures.add(tag + ": the Autopilot refused to start");
                        break;
                    }
                    int revealAt = -1;
                    int heldAt = -1;
                    int yieldAt = -1;
                    boolean leftAsDone = false;
                    int quizAt = -1;
                    int iceDoneAt = -1;
                    boolean quizDone = false;
                    String yieldLine = "";
                    int t = 0;
                    int limit = (iceFillFirst ? 7 : 5) * 1200;
                    while (t < limit && !(quizDone && iceDoneAt >= 0) && !leftAsDone) {
                        int step = revealAt >= 0 && yieldAt < 0 ? 1 : 2;   // every tick while the stop is watched for
                        ctx.waitTicks(step);
                        t += step;
                        if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                            break;
                        }
                        if (revealAt < 0 && "Ice Fill".equals(ctx.computeOnClient(SimAp1126Tests::roomHere))) {
                            revealAt = t;
                            hide(null);   // the Quiz shows on the map while Ice Fill is under way
                            println(name, tag + ": in Ice Fill at " + t / 20.0 + " s - the Quiz shown on the map");
                        }
                        List<String> log = LogTap.since(mark);
                        if (heldAt < 0 && log.stream().anyMatch(l -> l.contains("holding here, asked to stop between sections"))) {
                            heldAt = t;
                        }
                        leftAsDone = yieldAt < 0 && heldAt >= 0 && log.stream().anyMatch(l -> l.contains("puzzle Ice Fill: its auto"
                                + " ended its last step"));
                        if (yieldAt < 0) {
                            for (String l : log) {
                                if (l.contains("Ice Fill: section") && l.contains("opening the Quiz first")) {
                                    yieldAt = t;
                                    yieldLine = l.substring(l.indexOf("Ice Fill: section"));
                                    break;
                                }
                            }
                        }
                        if (quizAt < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "started"))) {
                            quizAt = t;
                        }
                        if (iceDoneAt < 0 && log.stream().anyMatch(l -> l.contains(FILLED))) {
                            iceDoneAt = t;
                        }
                        quizDone |= ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(QUIZ_STATE, "done"));
                    }
                    String result = String.format(Locale.US, "%s: Quiz shown at %.1f s, Ice Fill stopped at %.1f s (%s), Quiz"
                            + " opened at %.1f s, Ice Fill solved at %.1f s, Quiz %s, %.1f s", tag, revealAt / 20.0,
                            yieldAt / 20.0, yieldLine, quizAt / 20.0, iceDoneAt / 20.0, quizDone ? "done" : "NOT done", t / 20.0);
                    println(name, result);
                    if (leftAsDone) {
                        judged++;
                        failures.add(tag + ": Ice Fill stopped between sections at " + heldAt / 20.0 + " s and was left as done");
                        break;
                    }
                    if (revealAt < 0 && !iceFillFirst) {
                        println(name, tag + ": Ice Fill was not picked in " + limit / 1200 + " min - floor not judged, building another");
                        continue;
                    }
                    if (quizAt >= 0 && (revealAt < 0 || quizAt < revealAt)) {
                        // The run found the hidden Quiz itself (an unexplored room it went to) before Ice Fill: not the
                        // case under test, so this floor is not judged and a new one is built (floors are random past the pins).
                        println(name, tag + ": the Quiz was opened before Ice Fill showed it - floor not judged, building another");
                        continue;
                    }
                    judged++;
                    if (heldAt >= 0 && yieldAt > heldAt) {
                        failures.add(tag + ": left " + (yieldAt - heldAt) + " tick(s) after Auto Ice Fill stopped");
                    }
                    if (revealAt < 0 || yieldAt <= revealAt || quizAt <= yieldAt || iceDoneAt <= quizAt || !quizDone) {
                        failures.add(result);
                    }
                    break;
                } catch (Throwable th) {
                    failures.add(tag + ": threw " + th);
                    th.printStackTrace(System.out);
                } finally {
                    cleanup(ctx);
                }
            }
        }
        if (judged < 2) {
            failures.add("only " + judged + " of 2 floors ran (the case needs both)");
        }
        verdict(name, failures, allFailures);
    }

    // ---- 1126-sim-ap-tracker-alldoors and 1126-sim-ap-witherdoor-puzzle ------------------------------------------------

    private static void doorCases(ClientGameTestContext ctx, boolean track, boolean door, List<String> allFailures) {
        List<String> trackFails = new ArrayList<>();
        List<String> doorFails = new ArrayList<>();
        Map<Integer, String> pins = new HashMap<>();
        pins.put(0, "Entrance");
        pins.put(1, "Ice Fill");
        String tag = "floor E0 I1";
        if (!build(ctx, TRACK, pins, tag, trackFails)) {
            doorFails.addAll(trackFails);
        } else {
            try {
                doorBody(ctx, door, tag, trackFails, doorFails);
            } catch (Throwable th) {
                trackFails.add("threw: " + th);
                doorFails.add("threw: " + th);
                th.printStackTrace(System.out);
            } finally {
                cleanup(ctx);
            }
        }
        if (track) {
            verdict(TRACK, trackFails, allFailures);
        }
        if (door) {
            verdict(DOOR, doorFails, allFailures);
        }
    }

    private static void doorBody(ClientGameTestContext ctx, boolean door, String tag, List<String> trackFails,
                                 List<String> doorFails) {
                // The door into Ice Fill (its only one) is made a shut wither door.
                int witherDoor = ctx.computeOnClient(SimAp1126Tests::doorIntoIceFill);
                if (witherDoor < 0) {
                    trackFails.add(tag + ": no door into Ice Fill on the map");
                    doorFails.add(tag + ": no door into Ice Fill on the map");
                    return;
                }
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor",
                        new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, witherDoor}));
                ctx.waitFor(mc -> locked(witherDoor), 200);
                configure(ctx, false, false, "LEAST_ETHERWARPS");
                // Ice Fill First would go and get the key itself (1225-sim-quizkey-icefill): these two are the Autopilot's own.
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                        "setIceFillFirst", false));
                long mark = LogTap.mark();
                if (!start(ctx)) {
                    trackFails.add(tag + ": the Autopilot refused to start");
                    doorFails.add(tag + ": the Autopilot refused to start");
                    return;
                }
                // ---- tracker: no key, Ice Fill behind the shut door is still in the plan ----
                String plan = "";
                int planned = 0;
                boolean listed = false;
                List<String> shown = List.of();
                for (int t = 0; t < 400 && !listed; t += 5) {
                    ctx.waitTicks(5);
                    Object snap = ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RunPlan", "active"));
                    if (snap == null) {
                        continue;
                    }
                    @SuppressWarnings("unchecked")
                    List<String> rooms = (List<String>) ModUnderTest.call(snap, "rooms", new Class<?>[0], new Object[0]);
                    plan = ModUnderTest.call(snap, "source", new Class<?>[0], new Object[0]) + " " + rooms;
                    planned = rooms.size();
                    listed = rooms.contains("Ice Fill") && ctx.computeOnClient(mc -> locked(witherDoor));
                    @SuppressWarnings("unchecked")
                    List<String> s = (List<String>) ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                            "com.killer560.hub.autoroutes.AutoRoutesProgressHud", "shownText"));
                    shown = s;
                }
                boolean timed = !shown.isEmpty() && shown.get(0).contains(" left");
                int rows = Math.max(0, shown.size() - 1);
                boolean more = shown.stream().anyMatch(l -> l.matches("\\+\\d+ more"));
                boolean moreOk = more || planned <= rows;
                String tr = "plan " + plan + "; HUD " + shown + "; door shut " + ctx.computeOnClient(mc -> locked(witherDoor));
                println(TRACK, tr);
                if (!listed || !timed || !moreOk) {
                    trackFails.add("Ice Fill behind the shut wither door listed " + listed + ", time left shown " + timed
                            + ", +N more where needed " + moreOk + ": " + tr);
                }
                if (!door) {
                    return;
                }
                // ---- key given: the door is picked for Ice Fill early, opened, Ice Fill solved ----
                long keyMark = LogTap.mark();
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    java.util.UUID me = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(me);
                        if (sp != null) {
                            sp.getInventory().setItem(7, (ItemStack) ModUnderTest.staticCall(SIM_DOORS, "createWitherKey"));
                        }
                    });
                });
                int pickAt = -1;
                int openAt = -1;
                int iceDoneAt = -1;
                int t = 0;
                for (; t < 4 * 1200 && iceDoneAt < 0; t += 2) {
                    ctx.waitTicks(2);
                    if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                        break;
                    }
                    List<String> log = LogTap.since(keyMark);
                    if (pickAt < 0 && log.stream().anyMatch(l -> l.contains("Puzzle Ice Fill behind it, a key held"))) {
                        pickAt = t;
                    }
                    if (openAt < 0 && !ctx.computeOnClient(mc -> locked(witherDoor))) {
                        openAt = t;
                    }
                    if (log.stream().anyMatch(l -> l.contains(FILLED))) {
                        iceDoneAt = t;
                    }
                }
                String dr = String.format(Locale.US, "%s: key given; door picked for Ice Fill at %.1f s, opened at %.1f s,"
                        + " Ice Fill solved at %.1f s (%.1f s watched)", tag, pickAt / 20.0, openAt / 20.0, iceDoneAt / 20.0, t / 20.0);
                println(DOOR, dr);
                if (pickAt < 0 || pickAt > 600 || openAt < 0 || iceDoneAt < 0) {
                    doorFails.add(dr);
                }
                LogTap.since(mark).stream().filter(l -> l.contains("(wither)")).limit(3).forEach(l -> println(DOOR, "log: " + l));
    }

    // ---- helpers -------------------------------------------------------------------------------------------------------

    static boolean build(ClientGameTestContext ctx, String name, Map<Integer, String> pins, String tag,
                                 List<String> failures) {
        String code = null;
        for (int i = 0; i < 8 && code == null; i++) {
            code = ctx.computeOnClient(mc -> planPinned(name, pins));
        }
        if (code == null) {
            failures.add(tag + ": no F7 kept the pins");
            return false;
        }
        System.setProperty("testkit.mobfloorCode", code);
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            failures.add(tag + ": the floor did not load: " + problems);
            cleanup(ctx);
            return false;
        }
        println(name, tag + ": map code " + code);
        return true;
    }

    private static String planPinned(String name, Map<Integer, String> pins) {
        Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
        Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                Map.class}, new Object[]{floor, 2, 6, pins});
        if (planned == null) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<String> kept = (List<String>) ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0]);
        if (kept == null || kept.size() < pins.size()) {
            println(name, "planned an F7, pins kept: " + kept);
            return null;
        }
        return (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
    }

    static void configure(ClientGameTestContext ctx, boolean quizFirst, boolean autoQuiz, String order) {
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setEtherwarpReposition", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            ModUnderTest.set(auto, "setAutoQuizEnabled", autoQuiz);
            ModUnderTest.set(auto, "setAutoIceFillEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", true);
            // Auto Ice Fill acts only with its solver on; an earlier case of the session may have left it off.
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"), "setEnabled", true);
            // An earlier case may leave Auto Close Chest off, and the Ice Fill reward chest window then stalls the run
            // (rewardchest-screen-stall-1127 owns that fix): the Quiz after Ice Fill is what this case judges.
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setQuizFirst", quizFirst);
            ModUnderTest.set(as, "setIceFillFirst", true);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
            Object o = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$SecretOrder", order);
            ModUnderTest.call(as, "setSecretOrder", new Class<?>[]{o.getClass()}, new Object[]{o});
            ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
    }

    static boolean start(ClientGameTestContext ctx) {
        return Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")));
    }

    static void cleanup(ClientGameTestContext ctx) {
        hide(null);
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                ModUnderTest.set(auto, "setAutoQuizEnabled", false);
                ModUnderTest.set(auto, "setAutoIceFillEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"), "setIceFillFirst", true);
                ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
            } catch (Throwable ignored) {
                // cleanup must not replace the verdict
            }
        });
        SimMobFloorTests.leave(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false}));
        System.clearProperty("testkit.mobfloorCode");
    }

    /** The map shows the room named {@code name} as not identified yet (null: shows every room). */
    private static void hide(String name) {
        try {
            Class.forName(ROOM_STATUS).getField("hiddenForTest").set(null, name);
        } catch (ReflectiveOperationException e) {
            if (name != null) {
                println(MID, "no RoomStatus.hiddenForTest on this jar: the Quiz stays on the map from the start");
            }
        }
    }

    private static String roomHere(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        return here < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{here});
    }

    /**
     * The 11x11 index of the last door on the map's way from the Entrance into Ice Fill, or -1. Rooms are found by name,
     * and the door is the one taken out of the step BEFORE Ice Fill: a RoomStep's door is the way out of its room, -1 in
     * the goal room (the first version read the goal's -1 and every run stopped "no door into Ice Fill").
     */
    static int doorIntoIceFill(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int entrance = roomNamed(layout, "Entrance");
        int ice = roomNamed(layout, "Ice Fill");
        if (entrance < 0 || ice < 0) {
            return -1;
        }
        try {
            Class<?> lc = Class.forName(LAYOUT);
            var find = Class.forName("com.killer560.hub.livemap.autoclear.DungeonMapPathfinder")
                    .getMethod("findPath", lc, int.class, int.class, boolean.class);
            List<?> path = (List<?>) find.invoke(null, layout, entrance, ice, true);
            if (path == null || path.size() < 2) {
                return -1;
            }
            Object before = path.get(path.size() - 2);
            return (Integer) before.getClass().getMethod("door").invoke(before);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("could not read the way into Ice Fill", e);
        }
    }

    private static int roomNamed(Object layout, String name) {
        int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
        for (int i = 0; i < n; i++) {
            if (name.equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{i}))) {
                return i;
            }
        }
        return -1;
    }

    static boolean locked(int door) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        return (Boolean) ModUnderTest.call(layout, "isLocked", new Class<?>[]{int.class}, new Object[]{door});
    }

    static void verdict(String name, List<String> failures, List<String> allFailures) {
        for (String f : failures) {
            println(name, "FAIL: " + f);
        }
        println(name, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
        for (String f : failures) {
            allFailures.add(name + ": " + f);
        }
    }

    static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
