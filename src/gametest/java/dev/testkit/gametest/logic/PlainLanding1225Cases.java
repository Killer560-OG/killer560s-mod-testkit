package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * shorttp-1225: killer560's recorded Hypixel Aspect of the Void casts (blocks rebuilt from the room captures) replayed through
 * the mod's {@code DashModel.plainLanding}; the cell must be the one the server gave. Columns: set, item, range, feet,
 * yaw/pitch, the law's cell, the server's cell, blocks, a gate verdict, and why the rebuilt blocks cannot be what the server
 * saw ('-' when nothing does; the rules are in tools/tplanding1202-tag.py, which writes that column and the range).
 */
final class PlainLanding1225Cases {
    static final String NAME = "1225-logic-plain-landing";

    private PlainLanding1225Cases() {
    }
    private static BlockPos cell(String s) {
        if (s.equals("-")) {
            return null;
        }
        String[] p = s.split(",");
        return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }

    static void casts(LogicCase c) throws Exception {
        int n = 0;
        int right = 0;
        int left = 0;
        StringBuilder misses = new StringBuilder();
        try (InputStream in = PlainLanding1225Cases.class.getResourceAsStream("/testkit-logic/tplanding1202-casts.txt.gz");
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            String[] names = r.readLine().split(";");
            BlockState[] pal = new BlockState[names.length];
            for (int i = 0; i < names.length; i++) {
                pal[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, names[i], false).blockState();
            }
            for (String line; (line = r.readLine()) != null; ) {
                String[] f = line.split(" ");
                Map<BlockPos, BlockState> blocks = new HashMap<>();
                if (!f[7].equals("-")) {
                    for (String b : f[7].split(";")) {
                        int eq = b.indexOf('=');
                        blocks.put(cell(b.substring(eq + 1)), pal[Integer.parseInt(b.substring(0, eq))]);
                    }
                }
                BlockGetter world = world(blocks);
                if (!f[1].equals("ASPECT_OF_THE_VOID") || cell(f[6]) == null) {
                    continue;
                }
                if (!f[9].equals("-")) {
                    left++;
                    continue;
                }
                String[] p = f[3].split(",");
                String[] a = f[4].split(",");
                double yaw = Math.toRadians(Double.parseDouble(a[0]));
                double pitch = Math.toRadians(Double.parseDouble(a[1]));
                Vec3 from = new Vec3(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]));
                Vec3 look = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
                BlockPos got = landing(world, from, look, Double.parseDouble(f[2]));
                if (java.util.Objects.equals(got, cell(f[6]))) {
                    right++;
                } else {
                    misses.append(" | look ").append(f[4]).append(" server ").append(f[6]).append(" got ").append(got);
                }
                n++;
            }
        }
        c.note(right + " of " + n + " recorded landings predicted to the block, " + left + " left out; misses:" + misses);
        c.check("the recorded casts were replayed", n > 250 && left <= 40, n + " replayed, " + left + " left out");
        c.check("at least 97 in 100 land where the server put him", right * 100 >= n * 97, right + " of " + n);

        // A cobblestone wall under the cell below the look's end: its top half fills that cell, so he lands one up.
        Map<BlockPos, BlockState> wall = Map.of(new BlockPos(0, -1, 5), Blocks.COBBLESTONE_WALL.defaultBlockState());
        BlockPos over = landing(world(wall), new Vec3(0.5, 0.0, 0.5), new Vec3(0.0, 0.0, 1.0), 5);
        c.check("no landing in the cell a wall reaches into", new BlockPos(0, 1, 5).equals(over), String.valueOf(over));
        // Looking level over a wall one block lower: the line passes through the wall's upper half and ends there.
        Map<BlockPos, BlockState> across = Map.of(new BlockPos(0, 0, 4), Blocks.COBBLESTONE_WALL.defaultBlockState());
        BlockPos before = landing(world(across), new Vec3(0.5, 0.0, 0.5), new Vec3(0.0, 0.0, 1.0), 8);
        c.check("the cell over a wall ends the teleport", new BlockPos(0, 0, 3).equals(before), String.valueOf(before));
    }

    /**
     * acwarp-1229: two of his plain teleports of 2026-12-27/28 that Hypixel cut short beside a hopper (it is a whole block to
     * the server's line of sight, whatever its model shows); each came back as a server correction because the plan went on.
     */
    static void hoppers(LogicCase c) {
        BlockState stairs = Blocks.STONE_BRICK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP);
        BlockState stone = Blocks.STONE.defaultBlockState();
        BlockState hopper = Blocks.HOPPER.defaultBlockState();
        cut(c, "22:42:13", new Vec3(-189.5, 72.0, -38.5), -117.299576f, 31.645588f, new BlockPos(-185, 69, -41),
                Map.of(new BlockPos(-185, 70, -42), hopper, new BlockPos(-185, 68, -42), stairs));
        cut(c, "01:04:43", new Vec3(-28.5, 71.0, -167.5), 244.44003f, 32.910267f, new BlockPos(-26, 69, -169),
                Map.of(new BlockPos(-25, 70, -170), hopper, new BlockPos(-25, 69, -170), stairs, new BlockPos(-24, 69, -170), stairs,
                        new BlockPos(-24, 68, -171), stone, new BlockPos(-24, 69, -171), stone));
    }

    private static void cut(LogicCase c, String when, Vec3 from, float yaw, float pitch, BlockPos server, Map<BlockPos, BlockState> blocks) {
        double y = Math.toRadians(yaw);
        double p = Math.toRadians(pitch);
        Vec3 look = new Vec3(-Math.sin(y) * Math.cos(p), -Math.sin(p), Math.cos(y) * Math.cos(p));
        BlockPos open = landing(world(Map.of()), from, look, 8);
        BlockPos got = landing(world(blocks), from, look, 8);
        c.check(when + ": with nothing in the way he goes further", !server.equals(open), String.valueOf(open));
        c.check(when + ": the hopper ends the teleport where the server did", server.equals(got), got + ", server " + server);
    }

    private static BlockPos landing(BlockGetter world, Vec3 from, Vec3 look, double range) {
        Vec3 land = (Vec3) Mod.staticCall("dungeon.DashModel", "plainLanding", world, from, 1.62, look, range);
        return land == null ? null : BlockPos.containing(land);
    }

    private static BlockGetter world(Map<BlockPos, BlockState> blocks) {
        return new BlockGetter() {
            @Override
            public BlockEntity getBlockEntity(BlockPos pos) {
                return null;
            }

            @Override
            public BlockState getBlockState(BlockPos pos) {
                return blocks.getOrDefault(pos, Blocks.AIR.defaultBlockState());
            }

            @Override
            public FluidState getFluidState(BlockPos pos) {
                return getBlockState(pos).getFluidState();
            }

            @Override
            public int getHeight() {
                return 2048;
            }

            @Override
            public int getMinY() {
                return -1024;
            }
        };
    }
}
