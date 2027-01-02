package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import com.google.gson.JsonObject;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static dev.testkit.gametest.SimAutoRoutesTests.*;

/**
 * 0101-ar-keyawait-item (alpha, 01-01, Redstone Key): an item picked up just before node #4 met its wait, so the route
 * warped away with the key 2.5 blocks from it and the chest behind the key stayed shut. Here #1 waits for one secret with
 * an item already got beside it and the key in Secret Aura's reach: the key has to be taken before the warp, and the item
 * left for #2, the next wait.
 */
final class ArKeyItem0101Cases {

    private ArKeyItem0101Cases() {
    }

    private static final String AURA = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    static void run(ClientGameTestContext ctx) {
        if (!Mod.isCheat()) {
            return;
        }
        resetRoutes(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
        JsonObject first = ew(12, 12, 16, 12, true);
        JsonObject second = node("USE_ITEM", 16, 12, 0f, 80f);
        for (JsonObject o : List.of(first, second)) {
            o.addProperty("awaitEnabled", true);
            o.addProperty("await", "SECRET");
            o.addProperty("amount", 1);
        }
        writeRoute(ctx, List.of(first, second));
        // The key 4 blocks from #1 (in reach), 6 from where he starts from and 5.7 from where #1 lands.
        BlockPos key = realNow(ctx, 12, F, 16);
        BlockPos redstone = realNow(ctx, 22, F, 22);
        serverRun(ctx, (server, sp) -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRedstoneKey", "armForTest",
                new Class<?>[]{net.minecraft.server.level.ServerLevel.class, BlockPos.class, BlockPos.class, String.class},
                new Object[]{server.overworld(), key, redstone, "Testkit Key Room"}));
        try {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(AURA);
                ModUnderTest.set(cfg, "setAuraRedstoneKey", true);
                ModUnderTest.set(cfg, "setAuraPlaceRedstoneKey", false);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            // His item, got where he stands before the route: beside both nodes, no wait has used it.
            forgetRunMemory(ctx);
            // an earlier case's clicked chest at this spot would make the drop its loot
            SimAutoRoutesTests.forgetChestClicks(ctx);
            tpRel(ctx, 12.5, 10.5, 0f, 30f);
            ctx.waitTicks(5);
            long before = LogTap.mark();
            BlockPos drop = realNow(ctx, 12, F, 10);
            serverRun(ctx, (server, sp) -> {
                var item = new net.minecraft.world.entity.item.ItemEntity(server.overworld(), drop.getX() + 0.5,
                        drop.getY(), drop.getZ() + 0.5, secretDrop(net.minecraft.world.item.Items.PAPER));
                item.setNoPickUpDelay();
                item.setDeltaMovement(Vec3.ZERO);
                server.overworld().addFreshEntity(item);
            });
            ctx.waitTicks(10);
            check(logHas(before, "item picked up by you"), "premise: the item was not picked up before the route");
            check(!serverAir(ctx, key), "premise: the key was taken before the route started");
            keepRunMemory = true;
            long m = LogTap.mark();
            check(arm(ctx, 12, 12, 0f, 30f), "the route did not start");
            ctx.waitTicks(60);
            boolean taken = serverAir(ctx, key);
            boolean second2 = logHas(m, "Node #2 USE_ITEM: await 1/1 secrets met");
            System.out.println("0101-ar-keyawait-item: #1 met " + logHas(m, "Node #1 ETHERWARP: await") + ", key taken "
                    + taken + ", #2 met by the item " + second2);
            check(logHas(m, "Node #1 ETHERWARP: await"), "premise: #1 never reached its wait");
            check(taken, "the route left the Redstone Key behind: an item met the wait with the key in reach");
            check(second2, "the item was spent on the key's wait, so the next wait never met");
        } finally {
            keepRunMemory = false;
            ctx.runOnClient(mc -> ModUnderTest.turnOff(AURA, "setSecretAuraEnabled"));
            stopRoute(ctx);
        }
    }

    private static boolean serverAir(ClientGameTestContext ctx, BlockPos p) {
        AtomicReference<Boolean> air = new AtomicReference<>();
        serverRun(ctx, (server, sp) -> air.set(server.overworld().getBlockState(p).isAir()));
        return Boolean.TRUE.equals(air.get());
    }
}
