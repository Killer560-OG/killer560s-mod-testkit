package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * corrections3-1231: landings the server gave and the mod did not expect.
 * <ul>
 *   <li>1231-hx-hopper-end: six plain teleports recorded on Hypixel, each ended by a hopper over a cell with no room for his
 *       feet; before, they were walked past it. Per line: feet, yaw and pitch, eye, range, the server's cell, blocks.</li>
 *   <li>1231-hx-hook-eye: with a tripwire hook in his eye's cell an etherwarp stands him on the hook; one further along
 *       stands him there too. A warp planner never stops him with a hook at his eye.</li>
 * </ul>
 * The stalled server (sneak and warp heard together) is 1231-hx-standeye-stalled in {@link HxStandEye1123Cases}.
 */
final class HxCorrections1231Cases {

    private static final int UP = 60;
    private static final int KEEP_SHAPE = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final String AC = "livemap.autoclear.";

    private HxCorrections1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-hopper-end", HxCorrections1231Cases::hopper);
        s.test("1231-hx-hook-eye", HxCorrections1231Cases::hook);
    }

    private static void chunks(Session c) {
        for (int i = 0; i < 200 && !c.onClient(mc -> around(mc.level, mc.player.blockPosition())); i++) {
            c.ctx().waitTick();
        }
        c.onClient(mc -> {
            c.check(around(mc.level, mc.player.blockPosition()), "the chunks around him never came");
            return null;
        });
    }

    private static boolean around(ClientLevel level, BlockPos at) {
        for (int x = -16; x <= 16; x += 16) {
            for (int z = -16; z <= 16; z += 16) {
                if (!level.getChunkSource().hasChunk((at.getX() + x) >> 4, (at.getZ() + z) >> 4)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static double[] nums(String s) {
        return java.util.Arrays.stream(s.split(",")).mapToDouble(Double::parseDouble).toArray();
    }

    private static BlockPos cell(String s) {
        double[] p = nums(s);
        return BlockPos.containing(p[0], p[1], p[2]);
    }

    private static void hopper(Session c) {
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(HxCorrections1231Cases.class
                .getResourceAsStream("/testkit-logic/hopper1231-casts.txt"), StandardCharsets.UTF_8))) {
            r.lines().forEach(lines::add);
        } catch (IOException e) {
            throw new AssertionError("the recorded casts cannot be read", e);
        }
        chunks(c);
        StringBuilder misses = new StringBuilder();
        int[] right = new int[1];
        c.onClient(mc -> {
            ClientLevel level = mc.level;
            BlockPos base = mc.player.blockPosition().above(UP);
            String[] names = lines.get(0).split(";");
            for (String line : lines.subList(1, lines.size())) {
                String[] f = line.split(" ");
                List<BlockPos> put = new ArrayList<>();
                try {
                    for (String b : f[5].split(";")) {
                        int eq = b.indexOf('=');
                        BlockPos at = base.offset(cell(b.substring(eq + 1)));
                        put.add(at);
                        level.setBlock(at, BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK,
                                names[Integer.parseInt(b.substring(0, eq))], false).blockState(), KEEP_SHAPE);
                    }
                    double[] p = nums(f[0]);
                    double[] a = nums(f[1]);
                    Object look = Mod.staticCall("util.RightClick", "look", (float) a[0], (float) a[1]);
                    Vec3 land = (Vec3) Mod.staticCall("dungeon.DashModel", "plainLanding", level,
                            Vec3.atLowerCornerOf(base).add(p[0], p[1], p[2]), Double.parseDouble(f[2]), look, Double.parseDouble(f[3]));
                    BlockPos got = land == null ? null : BlockPos.containing(land).subtract(base);
                    if (cell(f[4]).equals(got)) {
                        right[0]++;
                    } else {
                        misses.append(" | look ").append(f[1]).append(" server ").append(f[4]).append(" got ").append(got);
                    }
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    throw new AssertionError(line, e);
                } finally {
                    for (BlockPos at : put) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), KEEP_SHAPE);
                    }
                }
            }
            return null;
        });
        c.note("hopper landings right: " + right[0] + " of " + (lines.size() - 1) + misses);
        c.check(lines.size() == 7, "six recorded casts, got " + (lines.size() - 1));
        c.check(right[0] == 6, "with a hopper over the cell he lands where the server put him: " + right[0] + " of 6" + misses);
    }

    private static void hook(Session c) {
        chunks(c);
        c.onClient(mc -> {
            ClientLevel level = mc.level;
            BlockPos feet = mc.player.blockPosition().above(UP);
            BlockPos floor = feet.below();
            BlockPos own = feet.above();
            BlockPos far = feet.offset(6, 1, 0);
            BlockPos mid = own.offset(3, 0, 0);
            BlockState hook = Blocks.TRIPWIRE_HOOK.defaultBlockState();
            double ex = feet.getX() + 0.5;
            double ey = feet.getY() + 0.05 + 1.27;
            double ez = feet.getZ() + 0.5;
            try {
                put(level, floor, Blocks.STONE.defaultBlockState());
                put(level, far, Blocks.STONE.defaultBlockState());
                Object clear = server(level, ex, ey, ez);
                c.check(far.equals(Mod.call(clear, "pos")) && (boolean) Mod.call(clear, "succeeded"),
                        "with no hook the warp must land on the far block, got " + clear);
                put(level, own, hook);
                Object eye = server(level, ex, ey, ez);
                c.note("hook at his eye: " + eye);
                c.check(own.equals(Mod.call(eye, "pos")) && (boolean) Mod.call(eye, "succeeded"),
                        "a hook at his eye must stand him on it, got " + eye);
                int past = (int) Mod.call(search(level), "cast", ex, ey, ez, ex + 20.0, ey, ez);
                c.check(past == 2, "a trip that starts with a hook at his eye must still find a way (2), got " + past);
                c.check(!stopOver(level, floor), "a planner must not stop him on a block with a hook at his eye");
                put(level, own, Blocks.AIR.defaultBlockState());
                c.check(stopOver(level, floor), "with the hook gone the block is a stop again");
                put(level, mid, hook);
                Object way = server(level, ex, ey, ez);
                c.note("hook on the way: " + way);
                c.check(mid.equals(Mod.call(way, "pos")) && (boolean) Mod.call(way, "succeeded"),
                        "a hook on the way must stand him on it, got " + way);
                Object ray = search(level);
                int cast = (int) Mod.call(ray, "cast", ex, ey, ez, ex + 20.0, ey, ez);
                int at = (int) Mod.field(ray, "hitX");
                c.check(cast == 2 && at == mid.getX(), "the planner's cast must end on the hook too, got " + cast + " at x " + at);
            } finally {
                for (BlockPos at : List.of(floor, far, own, mid)) {
                    put(level, at, Blocks.AIR.defaultBlockState());
                }
            }
            return null;
        });
    }

    /** Sets a block and tells the planner, whose block cache only block packets drop. */
    private static void put(Level level, BlockPos at, BlockState state) {
        level.setBlock(at, state, KEEP_SHAPE);
        Mod.staticCall(AC + "LevelEtherGrid", "invalidate", at, state);
    }

    /** The etherwarp as the server casts it, straight along x. */
    private static Object server(Level level, double x, double y, double z) {
        return Mod.staticCall(AC + "TeleportUtils", "traverseVoxels", level, x, y, z, x + 20.0, y, z, true);
    }

    private static boolean stopOver(Level level, BlockPos block) {
        return (boolean) Mod.call(search(level), "stopOver", block.getX(), block.getY(), block.getZ());
    }

    private static Object search(Level level) {
        try {
            Constructor<?> grid = Mod.cls(AC + "LevelEtherGrid").getDeclaredConstructor(Level.class);
            grid.setAccessible(true);
            Constructor<?> search = Mod.cls(AC + "EtherSearch").getDeclaredConstructor(Mod.cls(AC + "EtherSearch$Grid"));
            return search.newInstance(grid.newInstance(level));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("the planner's ray cannot be made", e);
        }
    }
}
