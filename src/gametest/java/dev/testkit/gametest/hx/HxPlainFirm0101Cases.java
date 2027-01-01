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
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * 0101-hx-plainfirm: a plain teleport recorded on Hypixel that landed one short, its landing changing within 0.005 of the
 * look sent. {@code PlainHop.look} must take no look that thin for the block, and still takes one on an open floor.
 */
final class HxPlainFirm0101Cases {

    private static final int KEEP_SHAPE = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final double OFF = 0.005;

    private HxPlainFirm0101Cases() {
    }

    static void register(Session s) {
        s.test("0101-hx-plainfirm", HxPlainFirm0101Cases::run);
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        String[] lines;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(
                HxPlainFirm0101Cases.class.getResourceAsStream("/testkit-logic/plainfirm0101-cast.txt.gz")), StandardCharsets.UTF_8))) {
            lines = new String[]{r.readLine(), r.readLine()};
        } catch (java.io.IOException e) {
            throw new AssertionError("the recorded cast cannot be read", e);
        }
        HxStray1125Cases.area(c);
        // No tuners, as recorded: the teleport's range is 8, not the area items' 12.
        c.hx().give(2, HxStray1125Cases.AOTV.replace(",tuned_transmission:4", ""));
        c.server().command(String.format(java.util.Locale.ROOT, "tp @p %.2f %.2f %.2f -90 0", HxStray1125Cases.XA,
                HxStray1125Cases.Y, HxStray1125Cases.ZA));
        c.ctx().waitTicks(40);
        double range = c.onClient(mc -> (Double) Mod.staticCall("livemap.autoclear.TeleportUtils", "etherRange"));
        c.check(range == 57.0, "the premise failed: ether range " + range + " with an untuned Aspect of the Void");
        String[] out = c.onClient(mc -> {
            ClientLevel level = mc.level;
            BlockPos base = mc.player.blockPosition().above(60);
            String[] names = lines[0].split(";");
            BlockState[] pal = new BlockState[names.length];
            for (int i = 0; i < names.length; i++) {
                try {
                    pal[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, names[i], false).blockState();
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    throw new AssertionError(names[i], e);
                }
            }
            String[] f = lines[1].split(" ");
            String[] p = f[0].split(",");
            String[] a = f[1].split(",");
            Vec3 from = Vec3.atLowerCornerOf(base).add(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]));
            BlockPos block = base.offset(cell(f[2])).below();
            Object sent = Mod.staticCall("util.RightClick", "look", Float.parseFloat(a[0]), Float.parseFloat(a[1]));
            List<BlockPos> put = new ArrayList<>();
            try {
                for (String b : f[4].split(";")) {
                    int eq = b.indexOf('=');
                    BlockPos at = base.offset(cell(b.substring(eq + 1)));
                    put.add(at);
                    level.setBlock(at, pal[Integer.parseInt(b.substring(0, eq))], KEEP_SHAPE);
                }
                Vec3 land = Vec3.atBottomCenterOf(block.above());
                boolean premise = land.equals(landing(level, from, (Vec3) sent));
                float[] took = look(level, from, block);
                String thin = took == null ? "none" : thin(level, from, land,
                        (Vec3) Mod.staticCall("util.RightClick", "look", took[0], took[1]));
                // An open floor: nothing on the way, so a look there is firm and must still be taken.
                for (BlockPos at : put) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), KEEP_SHAPE);
                }
                for (int x = -2; x <= 10; x++) {
                    for (int z = -3; z <= 3; z++) {
                        BlockPos floor = base.offset(x, -1, z);
                        put.add(floor);
                        level.setBlock(floor, Blocks.STONE.defaultBlockState(), KEEP_SHAPE);
                    }
                }
                StringBuilder lost = new StringBuilder();
                for (int x : new int[]{3, 8}) { // the only distances where a look lands the same from both eyes
                    if (look(level, Vec3.atBottomCenterOf(base), base.offset(x, -1, 0)) == null) {
                        lost.append(' ').append(x);
                    }
                }
                return new String[]{String.valueOf(premise), thin, took == null ? "etherwarp" : took[0] + "/" + took[1],
                        lost.toString()};
            } finally {
                for (BlockPos at : put) {
                    level.setBlock(at, Blocks.AIR.defaultBlockState(), KEEP_SHAPE);
                }
            }
        });
        c.note("recorded spot: took " + out[2] + ", thin at " + out[1] + ", open floor distances refused:" + out[3]);
        c.check(out[0].equals("true"), "the premise failed: the recorded look no longer predicts the block above");
        c.check(out[1].equals("none"), "a plain look that misses by " + OFF + " was taken: " + out[2] + " " + out[1]);
        c.check(out[3].isEmpty(), "no plain teleport on an open floor, blocks ahead:" + out[3]);
    }

    private static BlockPos cell(String s) {
        String[] p = s.split(",");
        return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }

    private static Vec3 landing(Level level, Vec3 from, Vec3 look) {
        return (Vec3) Mod.staticCall("dungeon.DashModel", "plainLanding", level, from, 1.62, look, 8.0);
    }

    /** "none", or the shift of his feet that changes where {@code look} lands. */
    private static String thin(Level level, Vec3 from, Vec3 land, Vec3 look) {
        for (int side = 0; side < 6; side++) {
            double by = side < 3 ? OFF : -OFF;
            Vec3 at = from.add(side % 3 == 0 ? by : 0.0, side % 3 == 1 ? by : 0.0, side % 3 == 2 ? by : 0.0);
            if (!land.equals(landing(level, at, look))) {
                return "axis " + side % 3 + " by " + by;
            }
        }
        return "none";
    }

    private static float[] look(Level level, Vec3 from, BlockPos block) {
        try {
            var m = Mod.cls("livemap.autoclear.PlainHop").getDeclaredMethod("look", Level.class, Vec3.class, BlockPos.class);
            m.setAccessible(true);
            return (float[]) m.invoke(null, level, from, block);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("PlainHop.look: " + e, e);
        }
    }
}
