package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * leverreach-rest-1202 (SAME-TICK GRIM CASES for the aura reach change): Secret Aura at its HIGHEST reach (Range and Skull
 * Range at the 4.5 slider end, which clicks go out inside 4.48 of the block's edge) on a lever, a chest and an essence skull,
 * each stood at 4.47 from the edge, twice over (the second run of the feature), with his own action in the SAME tick as the
 * aura's click: a right click use, a hotbar swap, an attack, a teleport accept and a container click. Run on default and
 * experimental GrimAC by the checkout's config. Asserts the aura acted (blocks clicked), his action went in, the two shared
 * ticks (SameTick windows) and no GrimAC line.
 */
final class LeverReachAuraAct1202Cases {

    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final String PLATFORM = "fill -432 150 -445 -394 150 -415 ";
    private static final int Z = -431;
    private static final String ESSENCE_ID = "[I;677717835,815216974,-2125861790,-1670195120]";
    private static final String[] KINDS = {"lever", "chest", "skull", "lever", "chest", "skull"};
    private static final double D = 4.47;

    private LeverReachAuraAct1202Cases() {
    }

    static void register(Session s) {
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.ATTACK, SameTick.Act.TP,
                SameTick.Act.OPEN_CLICK}) {
            s.test("1202-leverreach-auraact-" + a.name().toLowerCase(Locale.ROOT), c -> run(c, a));
        }
    }

    private static BlockPos cell(int i) {
        return new BlockPos(-428 + 6 * i, 152, Z);
    }

    private static void place(Session c, int i) {
        BlockPos p = cell(i);
        String at = p.getX() + " " + p.getY() + " " + p.getZ();
        switch (KINDS[i]) {
            case "lever" -> {
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + (p.getZ() + 1) + " minecraft:stone");
                c.server().command("setblock " + at + " minecraft:lever[face=wall,facing=north,powered=false]");
            }
            case "chest" -> c.server().command("setblock " + at + " minecraft:chest[facing=north]");
            default -> c.server().command("setblock " + at + " minecraft:player_head[rotation=8]{profile:{id:" + ESSENCE_ID
                    + ",name:\"WitherEssence\"}}");
        }
    }

    private static void run(Session c, SameTick.Act act) {
        int n = KINDS.length;
        Set<Long> cells = new HashSet<>();
        for (int i = 0; i < n; i++) {
            cells.add(cell(i).asLong());
        }
        SameTick st = null;
        double[] home = c.scenario().playerPosition();
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CU, "SecretAuraEnabled", true).with(CU, "AuraCooldownMs", 50)
                     .with(CU, "AuraRange", 4.5).with(CU, "AuraSkullRange", 4.5).with(CU, "AuraChests", true)
                     .with(CU, "AuraLevers", true).with(CU, "AuraEssence", true).with(CU, "AuraPauseWhileSneaking", false)) {
            c.server().command(PLATFORM + "minecraft:stone replace minecraft:air");
            c.server().command("forceload add -432 -445 -394 -415");
            c.server().sync(20);
            c.server().command("item replace entity @a hotbar.4 with stick");
            c.server().command("item replace entity @a hotbar.5 with stick");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(10);
            for (int i = 0; i < n; i++) {
                place(c, i);
            }
            c.waitUntil("the blocks on the client", mc -> mc.level.getBlockState(cell(n - 1)).getBlock()
                    != net.minecraft.world.level.block.Blocks.AIR, 100);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            int f0 = c.scenario().flags().size();
            st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1, p -> p instanceof ServerboundUseItemOnPacket u
                    && cells.contains(dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().asLong()), 4, 5));
            SameTick cur = st;
            int hit = 0;
            List<String> rows = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                BlockPos p = cell(i);
                double z = p.getZ() - D;
                // before the teleport: the aura clicks within two ticks of landing
                int w0 = c.onClient(mc -> cur.featureWindows());
                c.hx().call("dungeon.tp", "x", p.getX() + 0.5, "y", 151.0, "z", z, "yaw", 0f, "pitch", 0f);
                c.ctx().waitTicks(8);
                if (act == SameTick.Act.ATTACK) {
                    c.server().command("kill @e[type=zombie,tag=leverreach2]");
                    c.server().command(String.format(Locale.ROOT, "summon zombie %.2f 151 %.2f {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"leverreach2\"]}",
                            p.getX() + 0.5, z + 1.8));
                    c.ctx().waitTicks(4);
                }
                double box = c.onClient(mc -> Math.sqrt(new AABB(p).distanceToSqr(mc.player.getEyePosition())));
                boolean ok = false;
                for (int t = 0; t < 60 && !ok; t++) {
                    c.ctx().waitTicks(1);
                    ok = c.onClient(mc -> cur.featureWindows()) > w0;
                }
                c.ctx().waitTicks(6);
                HxTriggerDelayCases.closeScreen(c);
                if (ok) {
                    hit++;
                }
                rows.add(String.format(Locale.ROOT, "%s box %.3f %s windows+%d", KINDS[i], box, ok ? "clicked" : "NOT clicked",
                        c.onClient(mc -> cur.featureWindows()) - w0));
                c.ctx().waitTicks(4);
            }
            st = null;
            c.onClient(mc -> {
                cur.close();
                return null;
            });
            List<String> all = c.scenario().flags();
            List<String> flags = new ArrayList<>(all.subList(Math.min(f0, all.size()), all.size()));
            c.note("1202 aura reach same-tick (" + act + "): " + rows + ", " + cur.report() + ", aura clicks " + hit + " of " + n
                    + ", flags " + flags);
            if (!Mod.isCheat()) {
                c.check(hit == 0 && cur.featureWindows() == 0, "a legit jar clicked a block by itself");
                return;
            }
            c.check(hit >= 4, "Secret Aura clicked only " + hit + " of " + n + " blocks at 4.47 from the edge (the feature did not act): " + rows);
            c.check(cur.done() > 0, "his " + act + " never went in (nothing tested)");
            // an attack holds the actor for its tick, so the aura click goes apart from it (SameTick.verdict)
            String v = act == SameTick.Act.TP ? null : cur.verdict("Secret Aura with his " + act);
            c.check(v == null, v);
            c.check(flags.isEmpty(), "GrimAC flagged at the highest aura reach beside his " + act + ": " + flags);
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            HxTriggerDelayCases.closeScreen(c);
            c.server().command("kill @e[type=zombie,tag=leverreach2]");
            // Back before the platform goes: left on it he falls, and the next case builds around a falling player.
            c.hx().call("dungeon.tp", "x", home[0], "y", home[1], "z", home[2], "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(10);
            c.server().command(PLATFORM + "minecraft:air replace minecraft:stone");
            for (int i = 0; i < n; i++) {
                BlockPos p = cell(i);
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + p.getZ() + " air");
                c.server().command("setblock " + p.getX() + " " + p.getY() + " " + (p.getZ() + 1) + " air");
            }
            c.server().command("forceload remove -432 -445 -394 -415");
            c.server().command("item replace entity @a hotbar.4 with air");
            c.server().command("item replace entity @a hotbar.5 with air");
        }
    }
}
