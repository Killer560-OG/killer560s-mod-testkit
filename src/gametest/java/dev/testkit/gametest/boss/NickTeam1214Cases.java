package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.UUID;

/**
 * nickteam-v1-1214: Hypixel lists a nicked player under a version 1 UUID, and BloodCamp, Iced Mobs and Crypt mobs
 * took every non-version-4 player for a mob, so a nicked teammate was one. A version 2 player is the control: still
 * a mob to each of them.
 */
final class NickTeam1214Cases {
    private static final int ID_NICK = 9_001_214;
    private static final int ID_NPC = 9_001_215;

    private NickTeam1214Cases() {
    }

    static void register(Session s) {
        s.test("1214-boss-nick-teammate", NickTeam1214Cases::nick);
    }

    private static RemotePlayer spawn(Session c, int id, UUID uuid, String name, double x) {
        return c.onClient(mc -> {
            RemotePlayer p = new RemotePlayer(mc.level, new com.mojang.authlib.GameProfile(uuid, name));
            p.setId(id);
            p.setPos(x, mc.player.getY(), mc.player.getZ() + 3);
            mc.level.addEntity(p);
            return p;
        });
    }

    static void nick(Session c) throws Exception {
        try {
            RemotePlayer nick = spawn(c, ID_NICK, new UUID(0x123456789abc1defL, 0x8000_0000_0000_0001L),
                    "Polar_Unicorn", c.onClient(mc -> mc.player.getX()) + 1);
            RemotePlayer npc = spawn(c, ID_NPC, new UUID(0x2000L, 0x8000_0000_0000_0002L), "Lost Adventurer",
                    c.onClient(mc -> mc.player.getX()) - 1);
            c.onClient(mc -> {
                c.check(nick.getUUID().version() == 1 && npc.getUUID().version() == 2, "test UUID versions");
                List<String> party = List.of("Polar_Unicorn");
                for (Object[] q : new Object[][]{
                        {"Iced Mobs mob", Mod.staticCall("dungeonqol.IcedMobsFeature", "mob", nick),
                                Mod.staticCall("dungeonqol.IcedMobsFeature", "mob", npc)},
                        {"Blood Camp attackable mob", Mod.staticCall("bloodcamp.BloodCampFeature", "isAttackableMob0", nick),
                                Mod.staticCall("bloodcamp.BloodCampFeature", "isAttackableMob0", npc)},
                        {"Crypt mob candidate", Mod.staticCall("autoroutes.CryptMobs", "candidate", mc, nick),
                                Mod.staticCall("autoroutes.CryptMobs", "candidate", mc, npc)}}) {
                    c.note(q[0] + ": nick " + q[1] + ", npc " + q[2]);
                    c.check(Boolean.TRUE.equals(q[2]), q[0] + " no longer counts a version 2 mob (control)");
                    c.check(Boolean.FALSE.equals(q[1]), q[0] + " takes a nicked teammate for a mob");
                }
                c.check(Boolean.TRUE.equals(Mod.staticCall("teammates.TeammatesFeature", "isTeammate", nick, party)),
                        "Teammates does not count a nicked party member");
                c.check(Boolean.TRUE.equals(Mod.staticCall("leapcounter.LeapTracker", "isTeammate", nick, party)),
                        "Leap Counter does not count a nicked party member");
                return null;
            });
        } finally {
            c.onClient(mc -> {
                mc.level.removeEntity(ID_NICK, Entity.RemovalReason.DISCARDED);
                mc.level.removeEntity(ID_NPC, Entity.RemovalReason.DISCARDED);
                return null;
            });
        }
    }
}
