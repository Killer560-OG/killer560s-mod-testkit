package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * A floor with its Tic Tac Toe solved, then the next floor: SimBlessingChests must not let the solved board's wall fall on
 * the floor being built. The wall falls 56 client ticks after the solve, so its ticks are run as soon as the new board
 * stands: a build that took that long. Once after leaving the sim world, once for a floor built into the open one.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTttWiped1231Tests implements FabricClientGameTest {
    private static final String NAME = "1231-sim-ttt-wiped";
    private static final String TTT = "com.killer560.hub.roomsim.puzzles.SimTicTacToePuzzle";
    private static final String PUZZLES = "com.killer560.hub.roomsim.puzzles.SimPuzzles";
    private static final String CHESTS = "com.killer560.hub.roomsim.SimBlessingChests";
    private static final String QUEUE = "com.killer560.hub.roomsim.SimBuildQueue";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";

    /** The board as the server has it: buttons, wall blocks that are neither air nor barrier. */
    private record Board(int buttons, int wall) { }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        int warm = SimPlannerGapsTests.warmWaitTicks;
        SimPlannerGapsTests.warmWaitTicks = 100;
        String code = SimBeamsExit1129Tests.floorCode(false, false, "Tic Tac Toe");
        SimBeamsExit1129Tests.onFloor(ctx, NAME, () -> code, failures -> body(ctx, code, failures),
                () -> SimPlannerGapsTests.warmWaitTicks = warm);
    }

    private static void body(ClientGameTestContext ctx, String code, List<String> failures) {
        ctx.waitTicks(20);
        BlockPos[] cells = ((BlockPos[]) field(TTT, "cellPos")).clone();
        List<BlockPos> wall = ctx.computeOnClient(mc -> SimBlessingChests1226Tests.wall());
        Board first = board(ctx, cells, wall);
        ctx.runOnClient(mc -> solve());
        ctx.waitTicks(70);
        Board fallen = board(ctx, cells, wall);
        System.out.println("[" + NAME + "] first floor " + first + ", after its solve " + fallen);
        if (first.buttons < 8 || first.wall != 12 || fallen.wall != 0 || fallen.buttons != 0) {
            failures.add("the solved board's wall did not fall on its own floor (" + first + " -> " + fallen
                    + ") - nothing measured");
            return;
        }
        // As the full clear sims leave: the sim's flag first, then the world.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
        ctx.runOnClient(mc -> mc.execute(() -> {
            mc.level.disconnect(net.minecraft.network.chat.Component.literal("next floor"));
            mc.disconnectWithSavingScreen();
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2400);
        ctx.waitTicks(40);
        next(ctx, "after leaving", code, cells, wall, failures);
        next(ctx, "built into the open world", code, cells, wall, failures);
    }

    /** Builds the floor again with its last board solved and watches the new board from its paste to its arming. */
    private static void next(ClientGameTestContext ctx, String how, String code, BlockPos[] cells, List<BlockPos> wall,
                             List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        boolean open = ctx.computeOnClient(mc -> mc.getSingleplayerServer() != null);
        ctx.runOnClient(mc -> {
            solve();
            java.util.function.Consumer<Minecraft> build = c -> ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimBuilder", "build", new Class<?>[]{Minecraft.class, String.class},
                    new Object[]{c, code});
            if (open) {
                mc.execute(() -> build.accept(mc));
            } else {
                mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open",
                        new Class<?>[]{Minecraft.class, String.class, java.util.function.Consumer.class, String.class},
                        new Object[]{mc, code, build, "Generating Floor 7"}));
            }
        });
        boolean cleared = !open;
        boolean ran = false;
        boolean solvedWhileBuilding = false;
        Board seen = null;
        Board least = null;
        for (int t = 0; t < 6000 && Scenario.simBuildCount(ctx) <= before; t++) {
            if (!ctx.computeOnClient(mc -> mc.getSingleplayerServer() != null && mc.level != null && mc.player != null
                    && (Boolean) ModUnderTest.staticCall(QUEUE, "isBusy"))) {
                ctx.waitTicks(1);
                continue;
            }
            Board now = board(ctx, cells, wall);
            cleared |= now.wall == 0;
            if (cleared && now.buttons >= 8 && now.wall == 12) {
                seen = seen == null ? now : seen;
            }
            if (seen != null) {
                least = least == null || now.buttons + now.wall < least.buttons + least.wall ? now : least;
                if (!ran) {
                    ran = true;
                    solvedWhileBuilding = ctx.computeOnClient(mc -> {
                        boolean solved = (Boolean) ModUnderTest.staticCall(PUZZLES, "isRoomComplete",
                                new Class<?>[]{String.class}, new Object[]{"Tic Tac Toe"});
                        for (int i = 0; i < 60; i++) {
                            ModUnderTest.staticCall(CHESTS, "tick", new Class<?>[]{Minecraft.class}, new Object[]{mc});
                        }
                        return solved;
                    });
                }
            }
            ctx.waitTicks(1);
        }
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        Board after = board(ctx, cells, wall);
        BlockPos empty = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(TTT, "emptyCellForTest"));
        System.out.println("[" + NAME + "] " + how + ": new board " + seen + ", least before arming " + least
                + ", solved while building " + solvedWhileBuilding + ", armed " + after + ", empty square " + empty);
        if (!ran) {
            failures.add(how + ": the new board was never seen standing during the build - nothing measured");
            return;
        }
        if (solvedWhileBuilding) {
            failures.add(how + ": the floor being built already read as solved");
        }
        if (least.buttons < 8 || least.wall != 12) {
            failures.add(how + ": the last floor's solve took the new board down: " + seen + " -> " + least);
        }
        if (after.buttons < 8 || after.wall != 12 || empty == null) {
            failures.add(how + ": no whole board to play after the build: " + after + ", empty square " + empty);
        }
    }

    /** Client thread. The board reads as tied, as the ninth mark leaves it. */
    private static void solve() {
        try {
            Field f = Class.forName(TTT).getDeclaredField("complete");
            f.setAccessible(true);
            f.setBoolean(null, true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object field(String type, String name) {
        try {
            Field f = Class.forName(type).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Board board(ClientGameTestContext ctx, BlockPos[] cells, List<BlockPos> wall) {
        var server = ctx.computeOnClient(mc -> mc.getSingleplayerServer());
        var read = server.submit(() -> {
            var level = server.overworld();
            int buttons = 0;
            for (BlockPos p : cells) {
                buttons += level.getBlockState(p).is(Blocks.STONE_BUTTON) ? 1 : 0;
            }
            return new Board(buttons, (int) wall.stream().map(level::getBlockState)
                    .filter(s -> !s.isAir() && !s.is(Blocks.BARRIER)).count());
        });
        ctx.waitFor(mc -> read.isDone(), 600);
        return read.join();
    }
}
