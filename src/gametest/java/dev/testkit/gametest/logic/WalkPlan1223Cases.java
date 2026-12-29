package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import java.util.List;

/**
 * 1223-logic-walkplan-far-goal (automation-start-hitches-1223), cheat jar only: Auto Livid's start on Livid's welcome line with
 * the mid spot 42 blocks away froze the game for 104 ms (killer560's log). The walk search has a small box (24 blocks) and
 * a wide one (64); mid was outside the small box, and its part of the room had not arrived for the wide one, so both looked
 * through everything they could reach and found nothing, and did it again every 20 ticks. A goal that cannot be reached
 * costs no block read now; one that can, up to the very edge of the box, is still found.
 */
final class WalkPlan1223Cases {

    private static final BlockPos START = new BlockPos(5, 70, 0), MID = new BlockPos(5, 70, 42);

    private WalkPlan1223Cases() {
    }

    /** A floor at y 69 (y 61 from {@code pitZ} on) with a pillar every 12 blocks; what lies at {@code loadedZ} or past it has not arrived. */
    private static final class Arena extends ClientLevel {
        private int loadedZ;
        private int pitZ;
        private long reads;

        private Arena() { // never called: the object is made without a constructor
            super(null, null, null, null, 0, 0, null, false, 0L, 0);
        }

        @Override
        public boolean isLoaded(BlockPos p) {
            return p.getZ() < loadedZ;
        }

        @Override
        public BlockState getBlockState(BlockPos p) {
            reads++;
            boolean pillar = Math.floorMod(p.getX(), 12) < 2 && Math.floorMod(p.getZ() + 5, 12) < 2;
            return (p.getY() <= (p.getZ() < pitZ ? 69 : 61) || pillar && p.getY() < 80 ? Blocks.STONE : Blocks.AIR).defaultBlockState();
        }

        @Override
        public FluidState getFluidState(BlockPos p) {
            return getBlockState(p).getFluidState();
        }
    }

    static void farGoal(LogicCase c) throws Exception {
        if (!Mod.isCheat()) {
            c.skip("walk search", "legit jar: only cheat features walk");
            return;
        }
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        var field = unsafe.getDeclaredField("theUnsafe");
        field.setAccessible(true);
        Arena a = (Arena) unsafe.getMethod("allocateInstance", Class.class).invoke(field.get(null), Arena.class);

        a.loadedZ = 200;
        a.pitZ = 200;
        c.eq("mid outside the small box: no way", List.of(), small(c, a, "mid 42 blocks away, small box", MID));
        c.check("nothing is searched for a goal outside the box", a.reads == 0, a.reads + " block reads");
        a.loadedZ = 16;
        c.eq("mid's part of the room not there yet: no way", List.of(), wide(c, a, "mid not there yet, wide box", MID));
        c.check("nothing is searched for a goal that has not arrived", a.reads == 0, a.reads + " block reads");

        a.loadedZ = 200;
        reaches(c, "mid with the room there, wide box", wide(c, a, "mid there, wide box", MID), MID);
        c.check("control: a search reads the blocks through the made-up world", a.reads > 1000, a.reads + " block reads");
        reaches(c, "a goal in the small box", small(c, a, "20 blocks away", MID.north(22)), MID.north(22));
        // One block past the box still counts as reached from the cell beside it.
        BlockPos edge = START.south(25);
        reaches(c, "a goal one past the small box", small(c, a, "25 blocks away", edge), edge);
        // The last cell that has arrived is beside the goal.
        a.loadedZ = 21;
        reaches(c, "a goal beside the last cell there", small(c, a, "one past what is there", START.south(21)), START.south(21));
        a.loadedZ = 200;
        List<BlockPos> two = plan(c, a, "two goals, one in reach", List.of(MID, START.south(10)), 24, 16, 12_000);
        reaches(c, "the goal in reach of two", two, START.south(10));
        // A fall may end below the box.
        a.pitZ = 5;
        BlockPos under = new BlockPos(5, 62, 6);
        reaches(c, "a goal a fall below the box", plan(c, a, "8 blocks down, box 4 high", List.of(under), 24, 4, 12_000), under);
    }

    private static List<BlockPos> small(LogicCase c, Arena a, String what, BlockPos goal) {
        return plan(c, a, what, List.of(goal), 24, 16, 12_000);
    }

    private static List<BlockPos> wide(LogicCase c, Arena a, String what, BlockPos goal) {
        return plan(c, a, what, List.of(goal), 64, 32, 40_000);
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> plan(LogicCase c, Arena a, String what, List<BlockPos> goals, int radius, int height, int most) {
        a.reads = 0;
        long t0 = System.nanoTime();
        List<BlockPos> way = (List<BlockPos>) Mod.staticCall("pathfinding.LocalPlanner", "plan", a, START, goals, 1.25, false,
                radius, height, most);
        c.note(String.format(java.util.Locale.ROOT, "%s: %d cells, %d block reads, %.1f ms", what, way.size(), a.reads,
                (System.nanoTime() - t0) / 1e6));
        return way;
    }

    private static void reaches(LogicCase c, String label, List<BlockPos> way, BlockPos goal) {
        BlockPos end = way.isEmpty() ? null : way.get(way.size() - 1);
        c.check(label + " is found", end != null && way.get(0).equals(START) && end.distChessboard(goal) <= 1,
                "goal " + goal + ", the way ends at " + end);
    }
}
