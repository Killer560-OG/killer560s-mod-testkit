package dev.testkit.gametest;

import static dev.testkit.gametest.SimAutoRoutesTests.*;
import static dev.testkit.gametest.SimKit.waitFor;

import com.google.gson.JsonObject;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundUpdateAttributesPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ambient.Bat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 96-ar-1231-batalive (mod batdead-1231; Pipes, the sim's bat unpaired and paired again a few ticks after it appeared): a
 * counted secret bat the client loses while he stands still and gets back is alive, so the bat node attacks it, and its
 * real death is still counted. The loss is the remove and add packets handled on the client.
 */
final class ArBatAliveCases {

    private ArBatAliveCases() {
    }

    static void batAlive(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        keepRunMemory = true;
        try {
            forgetRunMemory(ctx);
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            int x = 19;
            tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
            // ---- 1: a route waiting on two secrets counts the bat, then the client loses it for 10 ticks ----
            JsonObject wait = node("AWAIT", x, 10, 0f, 30f);
            wait.addProperty("start", true);
            wait.addProperty("awaitEnabled", true);
            wait.addProperty("await", "SECRET");
            wait.addProperty("amount", 2);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(wait));
            check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), "the await route never loaded");
            long m = LogTap.mark();
            check(arm(ctx, x, 10, 0f, 30f), "the await route did not start");
            spawnBatAt(ctx, x, F + 2, 13);
            check(waitFor(ctx, 80, () -> logHas(m, "secret signal: bat spawned")), "the bat was never counted");
            AtomicReference<Runnable> back = new AtomicReference<>();
            long lost = LogTap.mark();
            ctx.runOnClient(mc -> {
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof Bat b && b.getMaxHealth() == 100f) {
                        var add = new ClientboundAddEntityPacket(b.getId(), b.getUUID(), b.getX(), b.getY(), b.getZ(),
                                b.getXRot(), b.getYRot(), b.getType(), 0, b.getDeltaMovement(), b.getYHeadRot());
                        var data = new ClientboundSetEntityDataPacket(b.getId(), b.getEntityData().getNonDefaultValues());
                        var attributes = new ClientboundUpdateAttributesPacket(b.getId(), b.getAttributes().getSyncableAttributes());
                        mc.getConnection().handleRemoveEntities(new ClientboundRemoveEntitiesPacket(b.getId()));
                        back.set(() -> {
                            mc.getConnection().handleAddEntity(add);
                            mc.getConnection().handleSetEntityData(data);
                            mc.getConnection().handleUpdateAttributes(attributes);
                        });
                        break;
                    }
                }
            });
            check(back.get() != null, "no secret bat on the client to take away");
            check(waitFor(ctx, 20, () -> logHas(lost, "died at")), "the mod never missed the bat - nothing measured");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> back.get().run());
            ctx.waitTicks(10);
            stopRoute(ctx);
            // ---- 2: the bat node of that bat: it attacks, and the real death counts ----
            tpRel(ctx, x + 0.5, 8.5, 0f, 30f);   // off the node, or the loaded route fires before the mark
            JsonObject bat = node("BAT", x, 10, 0f, 30f);
            bat.addProperty("start", true);
            long w2 = LogTap.mark();
            writeRoute(ctx, List.of(bat));
            check(waitFor(ctx, 100, () -> logHas(w2, "Loaded 1 route")), "the bat route never loaded");
            long m2 = LogTap.mark();
            check(arm(ctx, x, 10, 0f, 30f), "the bat route did not start");
            boolean acted = waitFor(ctx, 40, () -> logHas(m2, "BAT acted"));
            boolean killed = acted && waitFor(ctx, 100, () -> logHas(m2, "BAT: 1 kill(s)"));
            System.out.println("[96-ar] batalive: acted " + acted + ", kill " + killed + ", skipped "
                    + logHas(m2, "already died within"));
            check(acted, "the bat node did not attack a bat that is alive (read as dead)");
            check(killed, "the real death of the bat was not counted");
            check(logHas(m2, "died at"), "the real death was not remembered");
        } finally {
            keepRunMemory = false;
            stopRoute(ctx);
            clearSecretBats(ctx);
            forgetRunMemory(ctx);
        }
    }
}
