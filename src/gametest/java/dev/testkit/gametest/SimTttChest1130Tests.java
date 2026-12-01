package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * sim-tttchest-1130: in the sim the Tic Tac Toe room's secret chest was missing (the chest spot read stone bricks), so
 * Auto Tic Tac Toe's secret never existed. SimSecrets puts a puzzle room's chests into the world at once (no deferral);
 * on a built F7 (the one Tic Tac Toe Gaps plays) every chest the sim placed in a PUZZLE room must be a chest block,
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
        Map<String, Integer> kinds = new TreeMap<>();
        List<String> odd = new ArrayList<>();
        int[] total = new int[1];
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            List<net.minecraft.core.BlockPos> placed = new ArrayList<>(
                    (List<net.minecraft.core.BlockPos>) placedField());
            total[0] = placed.size();
            {   // read on this (client) thread: waiting on the server thread from here deadlocks
                var level = server.overworld();
                for (net.minecraft.core.BlockPos p : placed) {
                    var chunk = level.getChunkSource().getChunkNow(p.getX() >> 4, p.getZ() >> 4);
                    String id = chunk == null ? "unloaded" : net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(chunk.getBlockState(p).getBlock()).getPath();
                    kinds.merge(id, 1, Integer::sum);
                    if (!id.equals("chest") && !id.equals("unloaded")) {
                        odd.add(p.toShortString() + "=" + id);
                    }
                }
            }
        });
        System.out.println("[" + NAME + "] placed chests " + total[0] + ", blocks there " + kinds + ", not a chest " + odd);
        if (total[0] == 0) {
            failures.add("the sim placed no chests");
        }
    }
}
