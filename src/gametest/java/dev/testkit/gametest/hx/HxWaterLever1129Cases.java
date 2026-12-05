package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Water Board's lever clicks, which the board recovery (mod waterboard-fail-1129: a failed
 * board's levers clicked back, then its solution again) sends many more of. {@code AutoWater.leverClickForTest} sends one
 * click the way the lever step does (ActionGate's gate, then the use; a held click retried next tick) on a floor lever two blocks in front of him, every
 * 4 ticks (ticked at START where the autos run). Cheat jar only.
 * <ul>
 *   <li>1129-same-waterlever-use / -swap: his right click / scroll 4-5 every tick: both reach the wire in one server tick.</li>
 *   <li>1129-same-waterlever-attack: his left click every other tick: both reach the wire (ActionGate may keep them apart).</li>
 *   <li>1129-same-waterlever-twice: the click step run TWICE in every client tick: never two lever clicks in one tick.</li>
 * </ul>
 * Each needs at least 8 use_block served, and GrimAC (default and experimental checks) silent.
 */
final class HxWaterLever1129Cases {

    private static final String WATER = "autopuzzles.AutoWater";
    private static volatile boolean driving;
    private static volatile boolean twice;
    private static volatile BlockPos lever;
    private static volatile int tickNo;
    private static volatile int nextLever;
    private static final java.util.List<Integer> CLICK_TICKS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static boolean hooked;
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;

    private HxWaterLever1129Cases() {
    }

    static void register(Session s) {
        s.test("1129-same-waterlever-use", c -> same(c, SameTick.Act.USE, false));
        s.test("1129-same-waterlever-swap", c -> same(c, SameTick.Act.SWAP, false));
        s.test("1129-same-waterlever-attack", c -> same(c, SameTick.Act.ATTACK, false));
        s.test("1129-same-waterlever-twice", c -> same(c, SameTick.Act.USE, true));
    }

    private static void same(Session c, SameTick.Act act, boolean runTwice) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                tickNo++;
                BlockPos at = lever;
                // A click ActionGate holds (his attack took the tick) is tried again next tick, as the lever step does.
                if (driving && at != null && mc.player != null && tickNo >= nextLever) {
                    if (Boolean.TRUE.equals(Mod.staticCall(WATER, "leverClickForTest", at))) {
                        nextLever = tickNo + 4;
                    }
                    if (twice) {
                        Mod.staticCall(WATER, "leverClickForTest", at);
                    }
                }
            });
        }
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]) + 2;
        SameTick st = null;
        twice = runTwice;
        try {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            setblock(c, x, y, z, "minecraft:lever[face=floor,facing=north]");
            c.waitUntil("the lever on the client", mc -> mc.level.getBlockState(new BlockPos(x, y, z))
                    .getBlock() instanceof net.minecraft.world.level.block.LeverBlock, 100);
            boolean attack = act == SameTick.Act.ATTACK;
            if (attack) {
                // His left click needs an entity under the crosshair: an armor stand on the lever's block, whose box covers the lever, so his look stays on the lever
                // and the step needs no body turn (survival, so his hits never break it). x + 0.5, not "%d.5": "-116.5" sits in block -117.
                c.server().command("gamemode survival @p");
                c.server().command(String.format(Locale.ROOT, "summon armor_stand %.1f %d %.1f {Invulnerable:1b,NoGravity:1b}", x + 0.5, y, z + 0.5));
                c.waitUntil("the armor stand on the client", mc -> !mc.level.getEntitiesOfClass(
                        net.minecraft.world.entity.decoration.ArmorStand.class, new net.minecraft.world.phys.AABB(x, y, z, x + 1, y + 2, z + 1)).isEmpty(), 100);
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                double dx = x + 0.5 - mc.player.getX(), dy = y + 0.2 - mc.player.getEyeY(), dz = z + 0.5 - mc.player.getZ();
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(yaw - mc.player.getYRot()));
                mc.player.setXRot((float) -Math.toDegrees(Math.atan2(dy, Math.hypot(dx, dz))));
                return null;
            });
            c.ctx().waitTicks(3);
            long since = c.hx().head();
            CLICK_TICKS.clear();
            st = c.onClient(mc -> {
                lever = new BlockPos(x, y, z);
                driving = true;
                java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
                prevTap = prev;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    if (p instanceof ServerboundUseItemOnPacket u && dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().equals(lever)) {
                        CLICK_TICKS.add(tickNo);
                    }
                };
                return SameTick.start(act, act == SameTick.Act.USE || act == SameTick.Act.SWAP ? 1 : 2,
                        p -> p instanceof ServerboundUseItemOnPacket, 4, 5);
            });
            c.ctx().waitTicks(60);
            driving = false;
            c.ctx().waitTicks(3);
            int served = c.hx().events(since, "use_block").size();
            java.util.List<Integer> ct;
            synchronized (CLICK_TICKS) {
                ct = new java.util.ArrayList<>(CLICK_TICKS);
            }
            long distinct = ct.stream().distinct().count();
            c.note("lever clicks on the wire " + ct.size() + " in " + distinct + " client tick(s), server use_block " + served);
            c.check(ct.size() >= 8 && served >= 8, "the lever step clicked " + ct.size() + " time(s), the server saw " + served);
            if (runTwice) {
                c.check(distinct == ct.size(), "two lever clicks left in one client tick: " + ct);
            }
            SameTick.judge(c, st, "water board lever", act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED
                    : SameTick.Expect.SHARE);
            if (act == SameTick.Act.SWAP) {
                c.check(st.playerAfterFeature() == 0, "his slot went out after the lever click in a server tick: " + st.report());
            }
            st = null;
        } finally {
            driving = false;
            twice = false;
            lever = null;
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close();
                }
                dev.testkit.harness.PacketTrace.tap = prevTap;
                return null;
            });
            setblock(c, x, y, z, "minecraft:air");
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[type=armor_stand]");
                c.server().command("gamemode creative @p");
            }
            for (int s : new int[]{4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    private static void setblock(Session c, int x, int y, int z, String block) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d %s", x, y, z, block));
    }
}
