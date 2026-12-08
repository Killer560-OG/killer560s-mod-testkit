package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * Dungeons Autopilot's Predict Doors (ac-doorpredict-1202; killer560 12-01: "should be able to do some sort of room
 * prediction"). A fixed sim F7 whose map is hidden from the mod except what a case shows ({@link SimReveal}), so the
 * Autopilot has nothing left it can reach while he stands in the entrance:
 * <ul>
 *   <li>1202-sim-doorpredict-right: every gap round the entrance is hidden, the rest shown. The predictor names the
 *   entrance's real door and nothing else, the run goes to look, the gap is given back when he stands within 12 blocks,
 *   and the run picks work in another room.</li>
 *   <li>1202-sim-doorpredict-wrong: only the entrance is shown and a gap that holds no door is called sure (test hook). One
 *   trip, then the wall is read; the floor is given back in that tick and the run picks work in another room.</li>
 *   <li>1202-sim-doorpredict-wrongend: the same wrong call, nothing given back: one trip, then the run's normal end.</li>
 *   <li>1202-sim-doorpredict-off: the first case with the switch off: no predicted trip, the run's normal end.</li>
 * </ul>
 */
public class SimDoorPredict1202Tests implements FabricClientGameTest {
    private static final String RIGHT = "1202-sim-doorpredict-right";
    private static final String WRONG = "1202-sim-doorpredict-wrong";
    private static final String WRONG_END = "1202-sim-doorpredict-wrongend";
    private static final String OFF = "1202-sim-doorpredict-off";
    private static final String MAP = "1208-sim-doorpredict-map";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String PREDICTOR = "com.killer560.hub.livemap.DoorPredictor";
    private static final int G = 11;
    private static final String LOOK = "but a door must be at cell ";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : new String[]{RIGHT, WRONG, WRONG_END, OFF, MAP}) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            one(ctx, name);
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        List<String> failures = new ArrayList<>();
        Report.caseStarted(name);
        String before = System.getProperty("testkit.mobfloorCode", "");
        SimReveal[] reveal = new SimReveal[1];
        try {
            if (before.isBlank()) {
                System.setProperty("testkit.mobfloorCode", SimTttGaps1129Tests.FIXED_FLOOR);
            }
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return;
            }
            body(ctx, name, reveal, failures);
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                try {
                    stop();
                    Mod.setField(PREDICTOR, "forcedForTest", -1);
                    ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setPredictDoors", false);
                    if (reveal[0] != null) {
                        reveal[0].showAll();
                    }
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobFloor", "setEnabled",
                    new Class<?>[]{boolean.class}, new Object[]{false}));
            failures.forEach(f -> println(name, "FAIL: " + f));
            println(name, failures.isEmpty() ? "PASS" : "FAIL (" + failures.size() + ")");
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static void stop() {
        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, String name, SimReveal[] out, List<String> failures) {
        boolean wrong = name.equals(WRONG) || name.equals(WRONG_END);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setDoPuzzles", false);
            ModUnderTest.set(as, "setQuizFirst", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(as, "setPredictDoors", !name.equals(OFF));
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        // The entrance's tile, its real door and a gap beside it that holds none.
        int[] at = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            SimReveal r = new SimReveal();
            out[0] = r;
            int tile = -1;
            for (int i = 0; i < G * G; i++) {
                int room = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{i});
                if (room >= 0 && "Entrance".equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{room}))) {
                    tile = i;
                }
            }
            int door = -1;
            int wall = -1;
            for (int d : new int[]{-1, 1, -G, G}) {
                int gap = tile + d;
                int far = gap + d;
                if (tile < 0 || far < 0 || far >= G * G || Math.abs(d) == 1 && far / G != tile / G) {
                    continue;
                }
                if (r.isDoor(gap)) {
                    door = gap;
                } else if (r.isRoom(far)) {
                    wall = gap;
                }
            }
            for (int i = 0; tile >= 0 && i < G * G; i++) {
                boolean beside = i == tile - 1 || i == tile + 1 || i == tile - G || i == tile + G;
                if (i != tile && (wrong || beside)) {
                    r.hide(i);
                }
            }
            return new int[]{tile, door, wall};
        });
        println(name, "entrance tile " + at[0] + ", its door " + at[1] + ", a wall beside it " + at[2]);
        if (at[0] < 0 || at[1] < 0 || wrong && at[2] < 0) {
            failures.add("this floor has no entrance with a door and a wall toward a room");
            return;
        }
        int gap = wrong ? at[2] : at[1];
        ctx.waitTicks(5);
        if (wrong) {
            ctx.runOnClient(mc -> Mod.setField(PREDICTOR, "forcedForTest", gap));
        }
        List<Integer> sure = ctx.computeOnClient(mc -> (List<Integer>) Mod.staticCall(PREDICTOR, "sure",
                ModUnderTest.staticCall(LAYOUT, "capture")));
        println(name, "sure doors before the start: " + sure);
        if (!sure.equals(List.of(gap))) {
            failures.add("the predictor should name exactly cell " + gap + ", it named " + sure);
            return;
        }
        if (name.equals(MAP)) {
            mapDoor(ctx, name, out[0], gap, failures);
            return;
        }
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeons Autopilot refused to start");
            return;
        }
        int look = -1;
        int read = -1;
        int next = -1;
        int end = -1;
        int tick = 0;
        double gx = -185 + 16 * (gap % G);
        double gz = -185 + 16 * (gap / G);
        for (; tick < 400 && next < 0 && end < 0; tick++) {
            ctx.waitTicks(1);
            if (look < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains(LOOK))) {
                look = tick;
            }
            if (look >= 0 && read < 0 && ctx.computeOnClient(mc -> {
                // His client has the gap's chunk once he stands at it: the stand is 9 blocks short of the gap.
                if (mc.player == null || Math.max(Math.abs(mc.player.getX() - gx), Math.abs(mc.player.getZ() - gz)) > 12) {
                    return false;
                }
                out[0].show(gap);
                if (name.equals(WRONG)) {
                    out[0].showAll();
                }
                return true;
            })) {
                read = tick;
            }
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("| pick ") && !l.contains("pick none"))) {
                next = tick;
            }
            if (!(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                end = tick;
            }
        }
        ctx.runOnClient(mc -> stop());
        List<String> log = LogTap.since(mark);
        log.stream().filter(l -> l.contains("[AutoSecret]") || l.contains("[Autopilot] decide")).limit(40)
                .forEach(l -> println(name, "  " + l.substring(0, Math.min(260, l.length()))));
        long looks = log.stream().filter(l -> l.contains(LOOK)).count();
        println(name, "look sent at tick " + look + ", gap read at " + read + ", next pick at " + next + ", run ended at " + end
                + ", looks " + looks);
        if (name.equals(OFF)) {
            if (looks != 0) {
                failures.add("a predicted trip with the switch off");
            }
            if (end < 0) {
                failures.add("with nothing to reach the run did not end (next pick at " + next + ")");
            }
            return;
        }
        if (looks != 1 || read < 0) {
            failures.add("wanted one look at cell " + gap + " that got there, had " + looks + " (read at " + read + ")");
            return;
        }
        if (name.equals(WRONG_END)) {
            if (end < 0 || next >= 0) {
                failures.add("after the wrong look the run should end as usual (next pick " + next + ", end " + end + ")");
            } else if (log.stream().noneMatch(l -> l.contains("over to you"))) {
                failures.add("the run ended, but not with its usual end line");
            } else if (end - read > 12) {
                failures.add("the end came " + (end - read) + " ticks after the wall was read, over the 10-tick settle");
            }
        } else if (next < 0) {
            failures.add("no work was picked after the look (run ended at tick " + end + ")");
        } else if (next - read > 12) {
            failures.add("the next pick came " + (next - read) + " ticks after the gap was read, over the 10-tick settle");
        }
    }

    /** 1208: the map draws the proven door although its chunk is hidden, keeps it out of the layout, and drops it once it is read. */
    private static void mapDoor(ClientGameTestContext ctx, String name, SimReveal reveal, int gap, List<String> failures) {
        ctx.waitTicks(25);
        int[] shown = ctx.computeOnClient(mc -> (int[]) Mod.staticCall(PREDICTOR, "shown", ModUnderTest.staticCall(LAYOUT, "capture")));
        boolean inLayout = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"), "isDoor",
                new Class<?>[]{int.class}, new Object[]{gap}));
        println(name, "map doors " + java.util.Arrays.toString(shown) + ", in layout " + inLayout);
        if (shown.length != 1 || shown[0] != gap) {
            failures.add("the map should draw exactly the proven door " + gap + ", it has " + java.util.Arrays.toString(shown));
        }
        if (inLayout) {
            failures.add("a predicted door is in the layout the planners read");
        }
        ctx.runOnClient(mc -> reveal.show(gap));
        ctx.waitTicks(25);
        int[] after = ctx.computeOnClient(mc -> (int[]) Mod.staticCall(PREDICTOR, "shown", ModUnderTest.staticCall(LAYOUT, "capture")));
        if (after.length != 0) {
            failures.add("the door was read but the map still draws it as predicted: " + java.util.Arrays.toString(after));
        }
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
