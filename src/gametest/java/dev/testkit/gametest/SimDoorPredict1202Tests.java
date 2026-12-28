package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * 1208-sim-doorpredict-map: a fixed sim F7 where every gap round the entrance is hidden from the mod ({@link SimReveal}).
 * The map draws the entrance's real door (livemap/DoorPredictor) although its chunk is hidden, keeps it out of the layout
 * the planners read, and drops the prediction once the door is read.
 */
public class SimDoorPredict1202Tests implements FabricClientGameTest {
    private static final String MAP = "1208-sim-doorpredict-map";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String PREDICTOR = "com.killer560.hub.livemap.DoorPredictor";
    private static final int G = 11;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(MAP)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(MAP, "the sim floor is built by the cheat jar's cases only");
            return;
        }
        one(ctx, MAP);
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

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, String name, SimReveal[] out, List<String> failures) {
        // The entrance's tile and its real door.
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
            for (int d : new int[]{-1, 1, -G, G}) {
                int gap = tile + d;
                int far = gap + d;
                if (tile < 0 || far < 0 || far >= G * G || Math.abs(d) == 1 && far / G != tile / G) {
                    continue;
                }
                if (r.isDoor(gap)) {
                    door = gap;
                }
            }
            for (int i = 0; tile >= 0 && i < G * G; i++) {
                boolean beside = i == tile - 1 || i == tile + 1 || i == tile - G || i == tile + G;
                if (i != tile && beside) {
                    r.hide(i);
                }
            }
            return new int[]{tile, door};
        });
        println(name, "entrance tile " + at[0] + ", its door " + at[1]);
        if (at[0] < 0 || at[1] < 0) {
            failures.add("this floor has no entrance with a door toward a room");
            return;
        }
        int gap = at[1];
        ctx.waitTicks(5);
        List<Integer> sure = ctx.computeOnClient(mc -> (List<Integer>) Mod.staticCall(PREDICTOR, "sure",
                ModUnderTest.staticCall(LAYOUT, "capture")));
        println(name, "sure doors: " + sure);
        if (!sure.equals(List.of(gap))) {
            failures.add("the predictor should name exactly cell " + gap + ", it named " + sure);
            return;
        }
        mapDoor(ctx, name, out[0], gap, failures);
    }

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
