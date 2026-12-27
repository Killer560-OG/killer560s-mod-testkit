package dev.testkit.gametest.hx;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.chicken.Chicken;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/** 1223-hx-thorn-overkill-party-only: the Spirit Bear's overkill party line with Overkill To Party as the only Thorn switch on. */
final class HxThornParty1223Cases {

    private static final String TH = "thorn.ThornConfig";
    private static final String BEAR = "thorn.SpiritBearTracker";

    private HxThornParty1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-thorn-overkill-party-only", HxThornParty1223Cases::thornPartyOnly);
    }

    private static boolean chatHas(String part) {
        return ((List<GuiMessage>) Mod.field(McCompat.chat(net.minecraft.client.Minecraft.getInstance()), "allMessages"))
                .stream().anyMatch(g -> g.content().getString().contains(part));
    }

    private static void clearChat(Session c) {
        run(c, () -> McCompat.chat(net.minecraft.client.Minecraft.getInstance()).clearMessages(true));
    }

    /** Fails unless exactly {@code n} commands starting with {@code prefix} reached the server this case. */
    private static void sent(Session c, String prefix, int n, String when) {
        List<String> got = commandsStarting(c, prefix);
        c.check(got.size() == n, when + ": want " + n + " of /" + prefix + ", the server saw " + got + " in " + c.commands());
    }

    private static BlockPos[] ring(Session c) {
        return c.onClient(mc -> (BlockPos[]) Mod.staticField(BEAR, "F4_RING"));
    }

    /** Every ring block to {@code block} on the server, then on the client. */
    private static void ring(Session c, BlockPos[] ring, Block block, String name) {
        for (BlockPos p : ring) {
            c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:" + name);
        }
        c.waitUntil("the whole ring as " + name, mc -> {
            for (BlockPos p : ring) {
                if (!mc.level.getBlockState(p).is(block)) {
                    return false;
                }
            }
            return true;
        }, 200);
    }

    /** One bear cycle: the ring fills, {@code extra} more animals die, the ring's last block goes out. */
    private static void bearCycle(Session c, BlockPos[] ring, int extra) {
        ring(c, ring, Blocks.COAL_BLOCK, "coal_block");
        c.ctx().waitTicks(5);
        ring(c, ring, Blocks.SEA_LANTERN, "sea_lantern");
        c.ctx().waitTicks(45); // the lit blocks no longer wait for the deaths that lit them
        for (int i = 0; i < extra; i++) {
            c.server().command("summon chicken " + (3.5 + i) + " 76 8.5 {NoAI:1b,Silent:1b,Tags:[\"hxbear\"]}");
        }
        c.waitUntil(extra + " spirit animals in sight", mc -> {
            int n = 0;
            for (Entity e : mc.level.entitiesForRendering()) {
                if (e instanceof Chicken k && k.isAlive()) {
                    n++;
                }
            }
            return n == extra;
        }, 100);
        c.server().command("kill @e[tag=hxbear]");
        c.waitUntil("the overkill to read " + extra, mc -> ((Number) Mod.staticField(BEAR, "overkill")).intValue() == extra, 60);
        c.server().command("setblock 7 77 34 minecraft:coal_block");
        c.waitUntil("the bear cycle to end", mc -> ((Number) Mod.staticField(BEAR, "lastOverkill")).intValue() == extra
                && ((Number) Mod.staticField(BEAR, "overkill")).intValue() == 0, 60);
        c.ctx().waitTicks(10);
    }

    /** The F4 boss room around the ring's middle, him on a floor in it, in the fight. */
    private static BlockPos[] thornStage(Session c) {
        c.server().command("forceload add -32 -32 47 47");
        c.server().command("fill 0 75 0 11 80 11 minecraft:air");
        c.server().command("fill 0 75 0 11 75 11 minecraft:stone");
        built(c);
        c.server().command("tp @a 5.5 76 3.5 0 0");
        dungeon(c);
        sidebar(c, "template", "dungeon", "floor", "F4");
        c.waitUntil("in F4", mc -> "F4".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
        c.waitUntil("standing in the arena", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 76) < 0.01, 200);
        c.hx().chat("[BOSS] Thorn: Welcome Adventurers! I am Thorn, the Spirit! And host of the Vegan Trials!");
        c.waitUntil("in the Thorn fight", mc -> (Boolean) Mod.staticCall("thorn.ThornFeature", "inThornBoss"), 100);
        return ring(c);
    }

    private static void thornEnd(Session c, BlockPos[] ring) {
        c.server().command("kill @e[tag=hxbear]");
        c.server().command("kill @e[type=item]");
        if (ring != null) {
            for (BlockPos p : ring) {
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " minecraft:air");
            }
        }
        c.server().command("tp @a -419.5 151 -419.5");
        c.server().command("forceload remove -32 -32 47 47");
        hub(c);
    }

    /** Overkill To Party as the only Thorn switch on: the party gets the line, his own chat does not. */
    private static void thornPartyOnly(Session c) {
        BlockPos[] ring = null;
        try (Settings set = new Settings(c).custom(() -> {
            Mod.set(TH, "setBearHud", false);
            Mod.set(TH, "setOverkillChat", false);
            Mod.set(TH, "setOverkillToParty", true);
        }, () -> Mod.set(TH, "setOverkillToParty", false))) {
            c.hx().stub(null, "pc");
            ring = thornStage(c);
            clearChat(c);
            bearCycle(c, ring, 3);
            c.check(awaitCommand(c, "pc", 40).equals("pc Spirit Bear #1 overkill: 3"), "the party line reads " + commandsStarting(c, "pc"));
            c.ctx().waitTicks(10);
            sent(c, "pc", 1, "one bear");
            c.check(!c.onClient(mc -> chatHas("overkill")), "Overkill Chat is off, yet his own chat got the line");
        } finally {
            thornEnd(c, ring);
        }
    }
}
