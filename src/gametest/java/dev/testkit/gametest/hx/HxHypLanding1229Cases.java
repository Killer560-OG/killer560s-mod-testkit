package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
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
import java.util.Objects;
import java.util.zip.GZIPInputStream;

/**
 * 1229-hx-hyperion-landings: 400 Wither Impacts recorded on Hypixel (picked at random from sessions the rule was never
 * fitted on), their blocks put one after another into the client's world over the test arena and answered by the dash the
 * dungeon sim and Auto Clear's planner use. The cell must be the one the server gave. Per line: feet, yaw and pitch, the
 * server's cell, blocks as palette index = x,y,z; cells count from the cell of his feet. A search over many looks from one
 * spot shares what the eye sees of each block: it must land every look where a cast worked out alone does.
 */
final class HxHypLanding1229Cases {

    private static final String DASH = "dungeon.DashModel";
    private static final int UP = 60;
    private static final int KEEP_SHAPE = Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private HxHypLanding1229Cases() {
    }

    static void register(Session s) {
        s.test("1229-hx-hyperion-landings", HxHypLanding1229Cases::landings);
    }

    private static BlockPos cell(String s) {
        String[] p = s.split(",");
        return new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
    }

    private static Vec3 dash(Level level, Player player, Vec3 from, Vec3 look) {
        return (Vec3) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimAbilities", "dashTarget",
                new Class<?>[]{Level.class, Player.class, Vec3.class, Vec3.class, double.class},
                new Object[]{level, player, from, look, 10.0});
    }

    private static void shared(Level level, Vec3 from, float yaw, float pitch, int[] n) {
        if (!Mod.has(DASH + "$Landings")) {
            return;
        }
        Object all;
        try {
            all = Mod.cls(DASH + "$Landings").getConstructors()[0].newInstance(level, from, 1.62, 10.0);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        for (int y = -2; y <= 2; y++) {
            for (int p = -1; p <= 1; p++) {
                Object look = Mod.staticCall("util.RightClick", "look", yaw + y * 12f, pitch + p * 15f);
                n[3]++;
                if (!Objects.equals(Mod.call(all, "along", look), Mod.staticCall(DASH, "plainLanding", level, from, 1.62, look, 10.0))) {
                    n[4]++;
                }
            }
        }
    }

    private static void landings(Session c) {
        List<String> lines = new ArrayList<>();
        try (InputStream in = HxHypLanding1229Cases.class.getResourceAsStream("/testkit-logic/hyplanding1229-casts.txt.gz");
             BufferedReader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(in), StandardCharsets.UTF_8))) {
            r.lines().forEach(lines::add);
        } catch (java.io.IOException e) {
            throw new AssertionError("the recorded casts cannot be read", e);
        }
        StringBuilder misses = new StringBuilder();
        int[] n = new int[5];   // replayed, right, server cells reached that are not the start's, shared looks, of them otherwise
        long ns = c.onClient(mc -> {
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
            long t = 0;
            for (String line : lines.subList(1, lines.size())) {
                String[] f = line.split(" ");
                List<BlockPos> put = new ArrayList<>();
                try {
                    for (String b : f[3].equals("-") ? new String[0] : f[3].split(";")) {
                        int eq = b.indexOf('=');
                        BlockPos at = base.offset(cell(b.substring(eq + 1)));
                        put.add(at);
                        level.setBlock(at, pal[Integer.parseInt(b.substring(0, eq))], KEEP_SHAPE);
                    }
                    String[] p = f[0].split(",");
                    String[] a = f[1].split(",");
                    double yaw = Math.toRadians(Double.parseDouble(a[0]));
                    double pitch = Math.toRadians(Double.parseDouble(a[1]));
                    Vec3 look = new Vec3(-Math.sin(yaw) * Math.cos(pitch), -Math.sin(pitch), Math.cos(yaw) * Math.cos(pitch));
                    Vec3 from = Vec3.atLowerCornerOf(base).add(Double.parseDouble(p[0]), Double.parseDouble(p[1]), Double.parseDouble(p[2]));
                    long t0 = System.nanoTime();
                    Vec3 land = dash(level, mc.player, from, look);
                    t += System.nanoTime() - t0;
                    shared(level, from, Float.parseFloat(a[0]), Float.parseFloat(a[1]), n);
                    BlockPos got = land == null ? null : BlockPos.containing(land).subtract(base);
                    BlockPos server = cell(f[2]);
                    n[0]++;
                    n[2] += server.equals(BlockPos.ZERO) ? 0 : 1;
                    if (server.equals(got)) {
                        n[1]++;
                    } else if (misses.length() < 1500) {
                        misses.append(" | look ").append(f[1]).append(" server ").append(f[2]).append(" got ").append(got);
                    }
                } finally {
                    for (BlockPos at : put) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), KEEP_SHAPE);
                    }
                }
            }
            return t;
        });
        c.note(n[1] + " of " + n[0] + " recorded Wither Impacts landed to the block, " + ns / 1000 / Math.max(1, n[0])
                + " us each; misses:" + misses);
        c.check(n[0] == 400 && n[2] >= 395, "the recorded casts were replayed: " + n[0] + ", " + n[2] + " of them moved him");
        c.check(n[3] == 400 * 15 && n[4] == 0, "a shared search lands every look like a cast alone: " + n[4] + " of " + n[3] + " differ");
        c.check(n[1] * 100 >= n[0] * 99, "at least 99 in 100 land where the server put him: " + n[1] + " of " + n[0]);
    }
}
