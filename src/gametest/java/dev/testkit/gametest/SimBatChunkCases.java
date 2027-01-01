package dev.testkit.gametest;

import static dev.testkit.gametest.SimAutoRoutesTests.*;
import static dev.testkit.gametest.SimKit.waitFor;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.PlayerChunkSender;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;

import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 96-ar-1231-batchunk (mod batdead-sim-1231; Pipes, a secret bat unpaired just after it appeared and paired again): while
 * the chunk of a due secret bat and item is still waiting to be sent to the player, neither is spawned; both reach the
 * client once it is sent. The sender is stopped by filling its unanswered-batch count.
 */
final class SimBatChunkCases {

    private static final String ITEMS = "com.killer560.hub.roomsim.SimSecretItems";

    private SimBatChunkCases() {
    }

    static void batChunk(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        AtomicReference<Integer> held = new AtomicReference<>();
        try {
            int x = 19;
            tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
            BlockPos bat = realNow(ctx, x, F + 2, 13);
            BlockPos me = ctx.computeOnClient(mc -> mc.player.blockPosition());
            BlockPos item = me.above(4);   // inside the sim's reveal range, above the magnetic pickup
            serverRun(ctx, (server, sp) -> {
                held.set(unanswered(sp, 1000));
                var level = server.overworld();
                for (BlockPos p : new BlockPos[]{bat, item}) {
                    sp.connection.chunkSender.markChunkPendingToSend(level.getChunk(p.getX() >> 4, p.getZ() >> 4));
                }
                ModUnderTest.staticCall(ITEMS, "registerBat", new Class<?>[]{BlockPos.class}, new Object[]{bat});
                ModUnderTest.staticCall(ITEMS, "register", new Class<?>[]{BlockPos.class}, new Object[]{item});
            });
            ctx.waitTicks(30);
            int[] early = new int[3];
            serverRun(ctx, (server, sp) -> {
                var level = server.overworld();
                early[0] = level.getEntitiesOfClass(Bat.class, new AABB(bat).inflate(3)).size();
                early[1] = level.getEntitiesOfClass(ItemEntity.class, new AABB(item).inflate(1)).size();
                early[2] = sp.connection.chunkSender.isPending(ChunkPos.pack(bat.getX() >> 4, bat.getZ() >> 4)) ? 1 : 0;
                unanswered(sp, held.getAndSet(null));
            });
            System.out.println("[96-ar] batchunk: chunk pending " + early[2] + ", bats " + early[0] + ", items " + early[1]);
            check(early[2] == 1, "the bat's chunk was sent although the sender was stopped - nothing measured");
            check(early[0] == 0, "the secret bat spawned into a chunk the player did not have");
            check(early[1] == 0, "the secret item spawned into a chunk the player did not have");
            check(waitFor(ctx, 60, () -> onClient(ctx, bat, item)), "the bat and item did not reach the client once the chunk was sent");
        } finally {
            if (held.get() != null) {
                serverRun(ctx, (server, sp) -> unanswered(sp, held.get()));
            }
            clearSecretBats(ctx);
        }
    }

    private static boolean onClient(ClientGameTestContext ctx, BlockPos bat, BlockPos item) {
        return ctx.computeOnClient(mc -> !mc.level.getEntitiesOfClass(Bat.class, new AABB(bat).inflate(3)).isEmpty()
                && !mc.level.getEntitiesOfClass(ItemEntity.class, new AABB(item).inflate(1)).isEmpty());
    }

    /** Sets the sender's unanswered batches, returning what it was. */
    private static int unanswered(ServerPlayer sp, int value) {
        try {
            Field f = PlayerChunkSender.class.getDeclaredField("unacknowledgedBatches");
            f.setAccessible(true);
            int old = f.getInt(sp.connection.chunkSender);
            f.setInt(sp.connection.chunkSender, value);
            return old;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
