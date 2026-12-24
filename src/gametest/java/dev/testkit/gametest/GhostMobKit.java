package dev.testkit.gametest;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

/**
 * Dead bodies as Hypixel leaves them (mod ghost-mobs-uncleared-1223): mobs that exist on this client only, so nothing is
 * ever sent about them, and the packets that come with a cast's answer (recorded 12-23: a death sound at the mob's spot
 * for each kill, the hit line only when somebody was hit, then the blast's own sound at his feet). Client thread only.
 */
public final class GhostMobKit {

    private GhostMobKit() {
    }

    /** A client-only mob {@code id} with a name tag stand at {@code id + tagOffset} (1; 3 over a wither skeleton). */
    public static void mob(Minecraft mc, String type, int id, Vec3 at, int tagOffset, String tag) {
        Entity e = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.withDefaultNamespace(type)).create(mc.level,
                EntitySpawnReason.COMMAND);
        e.setNoGravity(true);
        add(mc, e, id, at);
        if (tag != null) {
            ArmorStand stand = new ArmorStand(EntityTypes.ARMOR_STAND, mc.level);
            stand.setInvisible(true);
            stand.setNoGravity(true);
            stand.setCustomName(Component.literal(tag));
            stand.setCustomNameVisible(true);
            add(mc, stand, id + tagOffset, at.add(0, e.getBbHeight() + 0.1, 0));
        }
    }

    private static void add(Minecraft mc, Entity e, int id, Vec3 at) {
        e.setId(id);
        e.setPos(at);
        e.setOldPosAndRot();
        e.syncPacketPositionCodec(at.x, at.y, at.z);
        mc.level.addEntity(e);
    }

    public static void remove(Minecraft mc, int... ids) {
        for (int id : ids) {
            if (mc.level != null && mc.level.getEntity(id) != null) {
                mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
            }
        }
    }

    public static void sound(Minecraft mc, String path, Vec3 at, float pitch) {
        mc.getConnection().handleSoundEvent(new ClientboundSoundPacket(BuiltInRegistries.SOUND_EVENT.get(
                Identifier.withDefaultNamespace(path)).orElseThrow(), SoundSource.HOSTILE, at.x, at.y, at.z, 1f, pitch, 0L));
    }

    public static void line(Minecraft mc, String text) {
        mc.getConnection().handleSystemChat(new ClientboundSystemChatPacket(Component.literal(text), false));
    }

    /** The server's answer to a Wither Impact of his that went off where he stands and hit {@code hits} mobs. */
    public static void impact(Minecraft mc, int hits) {
        if (hits > 0) {
            line(mc, "Your Implosion hit " + hits + (hits == 1 ? " enemy" : " enemies") + " for 27,379,260.6 damage.");
        }
        sound(mc, "entity.generic.explode", mc.player.position(), 1f);
    }
}
