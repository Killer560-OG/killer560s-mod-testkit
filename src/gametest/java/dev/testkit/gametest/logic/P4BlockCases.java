package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * 1209-logic-p4platform-per-block: the P4 platform highlight is per block. With the real 3x3 placed in the client
 * level, breaking one block drops exactly that block's box, the rest still draw, and putting it back restores it.
 * On a jar before the fix the presence mask does not exist and the case fails.
 */
final class P4BlockCases {

    private static final String F = "p4platform.P4PlatformHighlightFeature";

    private P4BlockCases() {
    }

    static void perBlock(LogicCase c) throws Exception {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            c.check("a level exists", false, "no client level");
            return;
        }
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        List<BlockPos> cells = new ArrayList<>();
        List<BlockState> before = new ArrayList<>();
        for (int z = 113; z < 116; z++) {
            for (int x = 53; x < 56; x++) {
                BlockPos p = new BlockPos(x, 63, z);
                cells.add(p);
                before.add(level.getBlockState(p));
            }
        }
        Predicate<BlockPos> solid = p -> !level.getBlockState(p).isAir();
        try {
            for (BlockPos p : cells) {
                level.setBlock(p, stone, 19);
            }
            int full = (Integer) Mod.staticCall(F, "presentMask", solid);
            c.eq("all nine blocks present: one merged box", 1, ((List<?>) Mod.staticCall(F, "boxesFor", full)).size());
            level.setBlock(cells.get(4), air, 19);
            int mask = (Integer) Mod.staticCall(F, "presentMask", solid);
            c.eq("the broken middle block's bit is clear", 0, mask >> 4 & 1);
            c.eq("eight blocks still draw", 8, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
            level.setBlock(cells.get(0), air, 19);
            mask = (Integer) Mod.staticCall(F, "presentMask", solid);
            c.eq("seven blocks draw after a second break", 7, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
            level.setBlock(cells.get(4), stone, 19);
            level.setBlock(cells.get(0), stone, 19);
            mask = (Integer) Mod.staticCall(F, "presentMask", solid);
            c.eq("both blocks back: the whole platform draws again", 1, ((List<?>) Mod.staticCall(F, "boxesFor", mask)).size());
            for (BlockPos p : cells) {
                level.setBlock(p, air, 19);
            }
            c.eq("all blocks gone: nothing draws", 0,
                    ((List<?>) Mod.staticCall(F, "boxesFor", Mod.staticCall(F, "presentMask", solid))).size());
        } finally {
            for (int i = 0; i < cells.size(); i++) {
                level.setBlock(cells.get(i), before.get(i), 19);
            }
        }
    }
}
