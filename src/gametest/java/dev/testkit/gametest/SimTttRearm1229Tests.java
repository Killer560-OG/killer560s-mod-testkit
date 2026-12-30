package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * tttrearm-1229: one sim floor in 27 had no stone button on its Tic Tac Toe board when the board was armed, so it stayed
 * unarmed and Auto Tic Tac Toe stood 30 s with no move from the solver. Takes the buttons off a built floor's board, arms
 * the floor's puzzles again and requires a live board with its buttons back.
 */
public class SimTttRearm1229Tests implements FabricClientGameTest {
    private static final String NAME = "1229-sim-ttt-rearm";
    private static final String TTT = "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle";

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
            ctx.waitTicks(100);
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
            for (String f : failures) {
                System.out.println("[" + NAME + "] FAIL: " + f);
            }
            Report.caseFinished(NAME, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", String.join("; ", failures),
                    List.of(), List.of());
            SuiteVerdict.finished(NAME);
        }
    }

    private static BlockPos[] cells(String field) {
        try {
            java.lang.reflect.Field f = Class.forName(TTT).getDeclaredField(field);
            f.setAccessible(true);
            return (BlockPos[]) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static int buttons(net.minecraft.server.level.ServerLevel level, BlockPos[] cells) {
        int n = 0;
        for (BlockPos p : cells) {
            n += level.getBlockState(p).is(Blocks.STONE_BUTTON) ? 1 : 0;
        }
        return n;
    }

    private static void check(ClientGameTestContext ctx, List<String> failures) {
        BlockPos[] cells = cells("cellPos");
        BlockPos[] walls = cells("paintPos");
        if (cells == null || walls == null) {
            failures.add("the floor has no Tic Tac Toe board bound");
            return;
        }
        var server = ctx.computeOnClient(mc -> mc.getSingleplayerServer());
        int[] count = new int[3];
        var done = server.submit(() -> {
            var level = server.overworld();
            count[0] = buttons(level, cells);
            for (BlockPos p : cells) {
                level.setBlock(p, Blocks.AIR.defaultBlockState(), 2);
            }
            level.setBlock(walls[4], level.getBlockState(walls[3]), 2);   // the computer's opening mark off the wall
            count[1] = buttons(level, cells);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomPuzzles", "armFloor",
                    new Class<?>[]{net.minecraft.server.level.ServerLevel.class}, new Object[]{level});
            count[2] = buttons(level, cells);
        });
        ctx.waitFor(mc -> done.isDone(), 600);
        done.join();
        ctx.waitTicks(10);
        BlockPos empty = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(TTT, "emptyCellForTest"));
        System.out.println("[" + NAME + "] buttons " + count[0] + " -> " + count[1] + " taken off -> " + count[2]
                + " after arming again; a live empty square " + empty);
        if (count[0] < 8 || count[1] != 0) {
            failures.add("the board did not start armed with its buttons off afterward: " + count[0] + ", " + count[1]);
        } else if (empty == null || count[2] < 8) {
            failures.add("the board was not armed again: " + count[2] + " button(s), empty square " + empty);
        }
    }
}
