package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 1209-logic-p4platform-per-block: the P4 platform highlight is per block. With the 3x3 in a block set, breaking one block drops exactly that block's box, the rest still draw, and putting it back restores it.
 * On a jar before the fix the presence mask does not exist and the case fails.
 */
final class P4BlockCases {

    private static final String F = "p4platform.P4PlatformHighlightFeature";

    private P4BlockCases() {
    }

    static void perBlock(LogicCase c) {
        java.util.Set<BlockPos> world = new java.util.HashSet<>();
        List<BlockPos> cells = new ArrayList<>();
        for (int z = 113; z < 116; z++) {
            for (int x = 53; x < 56; x++) {
                cells.add(new BlockPos(x, 63, z));
            }
        }
        Predicate<BlockPos> solid = world::contains;
        world.addAll(cells);
        int full = (Integer) Mod.staticCall(F, "presentMask", solid);
        c.eq("all nine blocks present: one merged box", 1, ((List<?>) Mod.staticCall(F, "boxesFor", full)).size());
        world.remove(cells.get(4));
        int mask = (Integer) Mod.staticCall(F, "presentMask", solid);
        c.eq("the broken middle block's bit is clear", 0, mask >> 4 & 1);
        c.eq("eight blocks still draw", 8, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
        world.remove(cells.get(0));
        mask = (Integer) Mod.staticCall(F, "presentMask", solid);
        c.eq("seven blocks draw after a second break", 7, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
        world.add(cells.get(4));
        world.add(cells.get(0));
        mask = (Integer) Mod.staticCall(F, "presentMask", solid);
        c.eq("both blocks back: the whole platform draws again", 1, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
        world.clear();
        c.eq("all blocks gone: nothing draws", 0,
                ((List<?>) Mod.staticCall(F, "boxesFor", Mod.staticCall(F, "presentMask", solid))).size());
    }
}
