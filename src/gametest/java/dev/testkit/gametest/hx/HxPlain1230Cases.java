package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.zip.GZIPInputStream;

/**
 * landings-1230: where the mod expects two teleports to put him.
 * <ul>
 *   <li>1230-hx-plain-leaves: plain teleports recorded on Hypixel, their blocks put into the client's world: the three
 *       that leaves over the cell ended, every one that was walked past another block there, and a random set. Per line:
 *       kind, feet, yaw and pitch, eye height, range, the server's cell, blocks as palette index = x,y,z; cells count from
 *       the cell of his feet.</li>
 *   <li>1230-hx-ether-fence: an etherwarp onto a fence with a block on it stands him two up; the map's executor must
 *       expect that spot, cheat jar only.</li>
 * </ul>
 */
final class HxPlain1230Cases {

    private static final int UP = 60;
    private static final int KEEP_SHAPE = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;
    private static final String CE = "livemap.autoclear.ClearExecutor";

    private HxPlain1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-plain-leaves", HxPlain1230Cases::leaves);
        s.test("1230-hx-ether-fence", HxPlain1230Cases::fence);
    }

    private static BlockPos cell(String s) {
        String[] p = s.split(",");
        return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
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

    private static void leaves(Session c) {
        List<String> lines = new ArrayList<>();
        try (InputStream in = HxPlain1230Cases.class.getResourceAsStream("/testkit-logic/plainleaves1230-casts.txt.gz");
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            r.lines().forEach(lines::add);
        } catch (java.io.IOException e) {
            throw new AssertionError("the recorded casts cannot be read", e);
        }
        StringBuilder misses = new StringBuilder();
        int[] n = new int[4];   // leaves, leaves right, others, others right
        // A block set in a chunk the client does not have yet is lost, and the walk then reads void air there.
        for (int i = 0; i < 200 && !c.onClient(mc -> around(mc.level, mc.player.blockPosition())); i++) {
            c.ctx().waitTick();
        }
        c.onClient(mc -> {
            c.check(around(mc.level, mc.player.blockPosition()), "the chunks around him never came");
            ClientLevel level = mc.level;
            BlockPos base = mc.player.blockPosition().above(UP);
            String[] names = lines.get(0).split(";");
            BlockState[] pal = new BlockState[names.length];
            for (int i = 0; i < names.length; i++) {
                try {
                    pal[i] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, names[i], false).blockState();
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    throw new AssertionError(names[i], e);
                }
            }
            for (String line : lines.subList(1, lines.size())) {
                String[] f = line.split(" ");
                List<BlockPos> put = new ArrayList<>();
                try {
                    for (String b : f[6].equals("-") ? new String[0] : f[6].split(";")) {
                        int eq = b.indexOf('=');
                        BlockPos at = base.offset(cell(b.substring(eq + 1)));
                        put.add(at);
                        level.setBlock(at, pal[Integer.parseInt(b.substring(0, eq))], KEEP_SHAPE);
                    }
                    String[] p = f[1].split(",");
                    String[] a = f[2].split(",");
                    Object look = Mod.staticCall("util.RightClick", "look", Float.parseFloat(a[0]), Float.parseFloat(a[1]));
                    Vec3 from = Vec3.atLowerCornerOf(base).add(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]));
                    Vec3 land = (Vec3) Mod.staticCall("dungeon.DashModel", "plainLanding", level, from,
                            Double.parseDouble(f[3]), look, Double.parseDouble(f[4]));
                    BlockPos got = land == null ? null : BlockPos.containing(land).subtract(base);
                    int at = f[0].equals("leaves") ? 0 : 2;
                    n[at]++;
                    if (cell(f[5]).equals(got)) {
                        n[at + 1]++;
                    } else if (misses.length() < 1500) {
                        misses.append(" | ").append(f[0]).append(" look ").append(f[2]).append(" server ").append(f[5])
                                .append(" got ").append(got);
                    }
                } finally {
                    for (BlockPos at : put) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), KEEP_SHAPE);
                    }
                }
            }
            return null;
        });
        c.note("leaves " + n[1] + " of " + n[0] + ", others " + n[3] + " of " + n[2] + "; misses:" + misses);
        c.check(n[0] == 3 && n[2] == 77, "the recorded casts were replayed: " + n[0] + " + " + n[2]);
        c.check(n[1] == n[0], "with leaves over the cell he lands where the server put him: " + n[1] + " of " + n[0] + misses);
        c.check(n[3] == n[2], "every other recorded landing is where the server put him: " + n[3] + " of " + n[2] + misses);
    }

    private static void fence(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the map's warps are cheat-only");
            return;
        }
        BlockPos post = HxShortHop1225Cases.B.above();
        try {
            HxShortHop1225Cases.stage(c);
            c.server().command("setblock " + post.getX() + " " + post.getY() + " " + post.getZ() + " spruce_fence");
            c.server().command("setblock " + post.getX() + " " + (post.getY() + 1) + " " + post.getZ() + " stone");
            HxShortHop1225Cases.stand(c, HxShortHop1225Cases.S);
            int corr0 = HxShortHop1225Cases.count(c, "serverCorrections");
            Vec3[] expected = new Vec3[1];
            c.onClient(mc -> {
                HxStray1125Cases.run(mc, HxShortHop1225Cases.nodes(mc.player.position(), post));
                return null;
            });
            for (int i = 0; i < 30; i++) {
                c.onClient(mc -> {
                    List<?> issued = (List<?>) Mod.field(CE, "issued");
                    if (!issued.isEmpty()) {
                        expected[0] = (Vec3) issued.get(issued.size() - 1);
                    }
                    return null;
                });
                c.ctx().waitTick();
            }
            Vec3 end = c.onClient(mc -> mc.player.position());
            int corr = HxShortHop1225Cases.count(c, "serverCorrections") - corr0;
            c.note(String.format(Locale.ROOT, "fence at %s: expected %s, ended %.2f,%.2f,%.2f, %d correction(s)",
                    post.toShortString(), expected[0], end.x, end.y, end.z, corr));
            c.check(end.y > post.getY() + 1.9 && Math.abs(end.x - post.getX() - 0.5) < 0.1,
                    "the server did not put him on the fence: " + end);
            c.check(expected[0] != null && Math.abs(expected[0].y - end.y) < 0.1,
                    "expected " + expected[0] + " but the server put him at " + end);
            c.check(corr == 0, "a correction: " + corr);
        } finally {
            HxStray1125Cases.cleanup(c);
        }
    }
}
