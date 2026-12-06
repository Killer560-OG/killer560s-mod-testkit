package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;

/**
 * acrun-1204-insta: Block Insta Clear's "someone has stood in this tile" count took a dungeon mob with a player model (Lost
 * Adventurer in the Well, version 2 UUID, which Hypixel gives a tab entry) for a party member, so a key room's neighbor
 * tile read as stood in and its door was opened before the room's mobs existed (his 12-04 3:45 PM Hallway). A real
 * player (version 4) in one tile counts; a version 2 one with a tab entry in another does not.
 */
final class InstaNpcTile1204Cases {
    private static final String BIC = "instaclearwarning.BlockInstaClear";
    private static final String CFG = "instaclearwarning.InstaClearWarningConfig";
    private static final int ID_REAL = 9_001_204;
    private static final int ID_NPC = 9_001_205;
    private static final int REAL_CELL = 92;
    private static final int NPC_CELL = 90;

    private InstaNpcTile1204Cases() {
    }

    static void register(Session s) {
        s.test("1204-boss-instatile-npc", InstaNpcTile1204Cases::npc);
    }

    @SuppressWarnings("unchecked")
    private static RemotePlayer spawn(Session c, int id, UUID uuid, String name, double x, double z) {
        return c.onClient(mc -> {
            com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(uuid, name);
            RemotePlayer p = new RemotePlayer(mc.level, profile);
            p.setId(id);
            p.setPos(x, 70, z);
            mc.level.addEntity(p);
            try {
                Object conn = mc.getConnection();
                for (Field f : conn.getClass().getDeclaredFields()) {
                    if (Map.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        Map<Object, Object> m = (Map<Object, Object>) f.get(conn);
                        if (m.values().stream().anyMatch(v -> v instanceof PlayerInfo)) {
                            m.put(uuid, new PlayerInfo(profile, false));
                        }
                    }
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return p;
        });
    }

    static void npc(Session c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabledRaw");
        boolean wasBlock = (Boolean) Mod.call(cfg, "isBlockDoors");
        UUID real = UUID.randomUUID();
        UUID npc = new UUID(0x0000_0000_0000_2000L, 0x8000_0000_0000_0002L);
        try {
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setBlockDoors", true);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            spawn(c, ID_REAL, real, "TkRealGuy", -121.5, -57.5);
            spawn(c, ID_NPC, npc, "Lost Adventurer", -153.5, -57.5);
            c.waitUntil("a real player stood 15 ticks in tile " + REAL_CELL,
                    mc -> (Boolean) Mod.staticCall(BIC, "testReady", REAL_CELL), 120);
            int npcStood = (Integer) Mod.staticCall(BIC, "testStood", NPC_CELL);
            boolean npcReady = (Boolean) Mod.staticCall(BIC, "testReady", NPC_CELL);
            c.note("real tile " + REAL_CELL + " ready; npc tile " + NPC_CELL + " stood " + npcStood + " ready " + npcReady);
            c.check(npcStood == 0 && !npcReady, "a version 2 UUID player (a dungeon mob with a tab entry) counted as someone"
                    + " standing in tile " + NPC_CELL + " (stood " + npcStood + ", ready " + npcReady + ")");
        } finally {
            c.onClient(mc -> {
                mc.level.removeEntity(ID_REAL, Entity.RemovalReason.DISCARDED);
                mc.level.removeEntity(ID_NPC, Entity.RemovalReason.DISCARDED);
                return null;
            });
            Mod.call(cfg, "setBlockDoors", wasBlock);
            Mod.call(cfg, "setEnabled", wasOn);
        }
    }
}
