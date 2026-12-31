package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1231-logic-ether-stale (mod etherstale-1231): Dungeon Autopilot stood 14 s behind the wall its own Superboom had just
 * opened. A planner thread was reading that section as the blocks changed and kept the old copy for 15 s. Every block change
 * must be seen by the next search, also one that lands in the middle of a read, and the floor graph must be told of it.
 */
final class EtherStale1231Cases {

    private static final int ROUNDS = 3000;

    static ClientGameTestContext ctx;

    private EtherStale1231Cases() {
    }

    static void stale(LogicCase c) {
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(40);
            int[] out = new int[3];
            ctx.runOnClient(mc -> {
                try {
                    Class<?> grid = Mod.cls("livemap.autoclear.LevelEtherGrid");
                    Constructor<?> make = grid.getDeclaredConstructor(Level.class);
                    make.setAccessible(true);
                    Method flags = grid.getMethod("flags", int.class, int.class, int.class);
                    flags.setAccessible(true);
                    Method changed = grid.getMethod("invalidate", BlockPos.class, BlockState.class);
                    Method pending = grid.getDeclaredMethod("hasPendingChanges");
                    pending.setAccessible(true);
                    Method compare = grid.getDeclaredMethod("processChanges", Level.class);
                    compare.setAccessible(true);
                    // The lowest layer of the section is read first: a change to it during the rest of the read is missed.
                    BlockPos at = new BlockPos(mc.player.getBlockX(), (mc.player.getBlockY() - 1) >> 4 << 4, mc.player.getBlockZ());
                    BlockState[] states = {Blocks.STONE.defaultBlockState(), Blocks.AIR.defaultBlockState()};
                    int[] want = new int[2];
                    for (int i = 0; i < 2; i++) {
                        mc.level.setBlock(at, states[i], 0);
                        changed.invoke(null, at, states[i]);
                        want[i] = (int) flags.invoke(make.newInstance(mc.level), at.getX(), at.getY(), at.getZ());
                    }
                    c.check("stone and air read differently", want[0] != want[1], want[0] + " " + want[1]);
                    for (int i = 0; i < ROUNDS; i++) {
                        BlockState next = states[i & 1];
                        changed.invoke(null, at, next);   // no copy of the section is kept: the reader has to fill one
                        compare.invoke(null, mc.level);
                        changed.invoke(null, at, next);
                        AtomicInteger read = new AtomicInteger(-1);
                        AtomicInteger go = new AtomicInteger();
                        Object reader = make.newInstance(mc.level);
                        Thread t = new Thread(() -> {
                            try {
                                go.set(1);
                                read.set((int) flags.invoke(reader, at.getX(), at.getY(), at.getZ()));
                            } catch (ReflectiveOperationException e) {
                                read.set(-2);
                            }
                        });
                        t.start();
                        while (go.get() == 0) {
                            Thread.onSpinWait();
                        }
                        for (long until = System.nanoTime() + (i % 40) * 1000L; System.nanoTime() < until; ) {
                            Thread.onSpinWait();
                        }
                        mc.level.setBlock(at, next, 0);
                        changed.invoke(null, at, next);
                        boolean during = read.get() == -1;
                        t.join();
                        if (during && read.get() == want[1 - (i & 1)]) {
                            out[0]++;
                            // The searches after it, told of the change first as the planner is.
                            out[2] += (boolean) pending.invoke(null) ? 0 : 1;
                        }
                        int now = (int) flags.invoke(make.newInstance(mc.level), at.getX(), at.getY(), at.getZ());
                        out[1] += now == want[i & 1] ? 0 : 1;
                    }
                } catch (ReflectiveOperationException | InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            });
            c.check("block changes landed in the middle of a read", out[0] >= 20, out[0] + " of " + ROUNDS);
            c.check("the next search sees every block as it is now", out[1] == 0, out[1] + " old copies kept");
            c.check("the floor graph is told of every such change", out[2] == 0, out[2] + " not told");
            c.note("RESULT ether stale: " + out[0] + " overlaps, " + out[1] + " old copies, " + out[2] + " not told");
        }
    }
}
