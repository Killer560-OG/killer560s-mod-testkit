package dev.testkit.gametest;

import com.mojang.datafixers.util.Pair;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/** Sends the client an entity a second time under its own id, as Hypixel does with a room's mobs after a warp in. */
public final class Resent {
    private Resent() {
    }

    /** On the client thread. Returns the copy now in the world; the given one reads as removed. */
    public static Entity twice(Minecraft mc, Entity e) {
        var data = e.getEntityData().getNonDefaultValues();
        var net = mc.player.connection;
        net.handleAddEntity(new ClientboundAddEntityPacket(e.getId(), e.getUUID(), e.getX(), e.getY(), e.getZ(), e.getXRot(), e.getYRot(),
                e.getType(), 0, e.getDeltaMovement(), e.getYHeadRot()));
        if (data != null) {
            net.handleSetEntityData(new ClientboundSetEntityDataPacket(e.getId(), data));
        }
        if (e instanceof LivingEntity l) {
            List<Pair<EquipmentSlot, ItemStack>> worn = new ArrayList<>();
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                if (!l.getItemBySlot(slot).isEmpty()) {
                    worn.add(Pair.of(slot, l.getItemBySlot(slot).copy()));
                }
            }
            if (!worn.isEmpty()) {
                net.handleSetEquipment(new ClientboundSetEquipmentPacket(e.getId(), worn));
            }
        }
        Entity now = mc.level.getEntity(e.getId());
        if (!e.isRemoved() || now == null || now == e) {
            throw new AssertionError("premise: entity " + e.getId() + " was not replaced (old removed " + e.isRemoved() + ", now " + now + ")");
        }
        return now;
    }
}
