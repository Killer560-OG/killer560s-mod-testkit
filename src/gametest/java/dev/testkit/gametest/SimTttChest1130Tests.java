package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * sim-tttchest-1130: in the sim the Tic Tac Toe room's secret chest was missing (the chest spot read stone bricks), so
 * Auto Tic Tac Toe's secret never existed. SimSecrets puts a puzzle room's chests into the world at once (no deferral);
 * on a built F7 (the one {@link SimTttGaps1129Tests} plays) every chest the sim placed in a PUZZLE room must be a chest block,
 * and Tic Tac Toe's must be one of them.
 */
public class SimTttChest1130Tests implements FabricClientGameTest {
    private static final String NAME = "1130-sim-tttchest";
    private static final String SECRETS = "com.killer560.hub.roomsim.SimSecrets";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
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
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        Report.caseStarted(NAME);
        String before = System.getProperty("testkit.mobfloorCode", "");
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
            ctx.waitTicks(200);
            check(ctx, failures);
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobFloor", "setEnabled",
                    new Class<?>[]{boolean.class}, new Object[]{false}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (String f : failures) {
                System.out.println("[" + NAME + "] FAIL: " + f);
            }
            Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(NAME);
        }
    }

    private static Object placedField() {
        try {
            return Class.forName(SECRETS).getField("PLACED_CHESTS").get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void check(ClientGameTestContext ctx, List<String> failures) {
        net.minecraft.core.BlockPos cell = ctx.computeOnClient(mc -> (net.minecraft.core.BlockPos) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle", "emptyCellForTest"));
        if (cell == null) {
            failures.add("the floor has no Tic Tac Toe board bound");
            return;
        }
        var server = ctx.computeOnClient(mc -> mc.getSingleplayerServer());
        List<String> nearest = new ArrayList<>();
        int[] total = new int[1];
        try {   // on the server thread, loading each chunk; this thread is neither client nor server
            var done = server.submit(() -> {
                var level = server.overworld();
                List<net.minecraft.core.BlockPos> placed = new ArrayList<>(
                        (List<net.minecraft.core.BlockPos>) placedField());
                total[0] = placed.size();
                placed.sort(java.util.Comparator.comparingDouble(p -> p.distSqr(cell)));
                for (net.minecraft.core.BlockPos p : placed.subList(0, Math.min(3, placed.size()))) {
                    var chunk = level.getChunk(p.getX() >> 4, p.getZ() >> 4);
                    nearest.add(p.toShortString() + "="
                            + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(p).getBlock()).getPath()
                            + "@" + (int) Math.sqrt(p.distSqr(cell)));
                }
            });
            ctx.waitFor(mc -> done.isDone(), 1200);   // the client keeps ticking while the server loads the chunks
            done.get();
        } catch (Exception e) {
            failures.add("reading the chests threw " + e);
            return;
        }
        System.out.println("[" + NAME + "] placed chests " + total[0] + ", Tic Tac Toe cell " + cell.toShortString()
                + ", nearest chest spots " + nearest);
        if (total[0] == 0) {
            failures.add("the sim placed no chests");
        } else if (!nearest.get(0).contains("=chest@")) {
            failures.add("Tic Tac Toe's secret chest is not a chest block (nearest placed chest spots: " + nearest + ")");
        }
    }
}
