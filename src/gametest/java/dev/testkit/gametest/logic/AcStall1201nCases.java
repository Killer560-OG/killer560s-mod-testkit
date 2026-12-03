package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

/**
 * acstall-1201n (his 12-01 11 PM Supertall run: a walking Shadow Assassin across a gap no warp crosses from where he stood;
 * six roam trips of ~10 ticks each, every one onto a new stand block near it and every one ending where it began). Once a
 * trip ends where it began, stands within 12 blocks of its goal are no-land from that block, and only from that block.
 */
final class AcStall1201nCases {
    private AcStall1201nCases() {
    }

    static void noLandRegion(LogicCase c) {
        BlockPos from = new BlockPos(-110, 68, -58);
        BlockPos goal = new BlockPos(-149, 71, -89);
        BlockPos near = new BlockPos(-154, 66, -80);
        BlockPos far = new BlockPos(-100, 68, -58);
        BlockPos elsewhere = new BlockPos(-150, 68, -90);
        int bits;
        try {
            bits = ((Number) Mod.staticCall("autoclear.AutoClearFeature", "noLandRegionForTest", from, goal, near, far,
                    elsewhere)).intValue();
        } catch (AssertionError e) {
            skipIfAbsent(c, e);
            return;
        }
        c.note("no-land bits (1 near here, 2 far here, 4 near elsewhere): " + bits);
        c.check("a stand near a goal the trip could not leave for reads as no-land from the same block", (bits & 1) != 0,
                String.valueOf(bits));
        c.check("a stand far from that goal is still tried", (bits & 2) == 0, String.valueOf(bits));
        c.check("from another block the same stand is tried", (bits & 4) == 0, String.valueOf(bits));
    }

    /**
     * His 12-01 run and the lane's 12-02 failure: the same Terminator aim went out twice from x -122.5 z -111.5 because the stand
     * block ceil(y-1) moved from -29 (feet y -28.95) to -30 (-29.00) when he sneaked, which counted as a new spot and reset the
     * shot count. The old comparison (block equals) calls that a new spot; the mod must call it the same one and refuse the repeat.
     */
    static void missRepeatSpot(LogicCase c) {
        try {
            Mod.staticCall("autopuzzles.AutoBlaze", "repeatsMissForTest", BlockPos.ZERO, null, 0f, 0f);
        } catch (AssertionError e) {
            skipIfAbsent(c, e);
            return;
        }
        BlockPos shotFrom = BlockPos.containing(-122.5, Math.ceil(-28.95 - 1.0), -111.5);
        BlockPos sneaked = BlockPos.containing(-122.5, Math.ceil(-29.00 - 1.0), -111.5);
        c.check("recorded stand blocks are -29 then -30", shotFrom.getY() == -29 && sneaked.getY() == -30, shotFrom + " " + sneaked);
        c.check("the old block equality sees a new spot (the bug)", !shotFrom.equals(sneaked), "equals");
        c.check("the same aim at the same x z, y one block lower, is refused as a repeat",
                repeats(sneaked, shotFrom), "refused");
        c.check("the identical stand is refused too", repeats(shotFrom, shotFrom), "refused");
        c.check("another x is a new spot, never refused", !repeats(shotFrom.east(), shotFrom), "x");
        c.check("another z is a new spot, never refused", !repeats(shotFrom.north(), shotFrom), "z");
        c.check("a y change over one block is a new spot, never refused", !repeats(shotFrom.below(2), shotFrom), "y 2");
        c.check("a stand with no earlier shot is never refused", !repeatsFrom(shotFrom, null), "null");
    }

    /** The two acstall-1201n changes ship as two branches; a jar without this case's change skips it, any other error fails. */
    private static void skipIfAbsent(LogicCase c, AssertionError e) {
        if (e.getMessage() == null || !e.getMessage().startsWith("[mod] no static method")) {
            throw e;
        }
        c.skip("mod change not in this jar", e.getMessage());
    }

    private static boolean repeats(BlockPos standing, BlockPos from) {
        return repeatsFrom(standing, from);
    }

    private static boolean repeatsFrom(BlockPos standing, BlockPos from) {
        return (Boolean) Mod.staticCall("autopuzzles.AutoBlaze", "repeatsMissForTest", standing, from, -164.7f, 56.0f);
    }
}
