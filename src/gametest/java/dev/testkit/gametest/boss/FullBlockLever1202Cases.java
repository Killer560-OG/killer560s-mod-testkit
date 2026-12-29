package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * fullblock-levers-1202 (killer560 2026-12-02: Full Block's lever shape gets Full / 1.8.9 / Custom). The 1.8.9 numbers are
 * Minecraft 1.8.9's BlockLever.setBlockBoundsBasedOnState (MCP 9.19), written out here on their own, not read from the mod.
 * <ul>
 *   <li>1202-fullblock-lever-box: each of the six lever mounts (wall N/E/S/W, floor, ceiling) shows the exact 1.8.9 box,
 *       the whole cube on Full, vanilla's own box on Custom 0/0/0 and the cube on Custom 100/100/100; 1.8.9 differs from
 *       vanilla on every mount (the feature acted).</li>
 *   <li>1202-fullblock-lever-click-&lt;floor|wall&gt;: his crosshair, aimed where only the 1.8.9 box is (vanilla's own misses),
 *       is on the lever, the real right click goes out as use_item_on on the wire, and with Full Block off the same aim
 *       hits nothing. GrimAC (default and experimental) must say nothing.</li>
 *   <li>1202-fullblock-lever-same-&lt;use|swap|attack|tp|click&gt;: that click again in rounds with his own use, hotbar swap,
 *       attack (a mob in front of the lever), teleport accept or inventory click landing in the same ticks.</li>
 * </ul>
 */
final class FullBlockLever1202Cases {

    private static final String SECRETS = "secrets.SecretsConfig";
    private static final String SHAPE = SECRETS + "$Shape";
    private static final BlockPos FLOOR = BossAuraTurnCases.LEVER; // 27 124 127, made by LeverBest1112Cases.arena
    private static final BlockPos WALL = new BlockPos(20, 125, 127); // facing east, on the stone at 19 125 127

    /** Mount name, position, block state, then 1.8.9's box (min x y z, max x y z) as BlockLever.setBlockBoundsBasedOnState sets it. */
    private record Mount(String name, BlockPos pos, String state, BlockPos backing, double[] box) {
    }

    private static final Mount[] MOUNTS = {
            new Mount("wall north", new BlockPos(18, 125, 130), "face=wall,facing=north", new BlockPos(18, 125, 131),
                    new double[]{0.3125, 0.2, 0.625, 0.6875, 0.8, 1.0}),
            new Mount("wall east", new BlockPos(21, 125, 130), "face=wall,facing=east", new BlockPos(20, 125, 130),
                    new double[]{0.0, 0.2, 0.3125, 0.375, 0.8, 0.6875}),
            new Mount("wall south", new BlockPos(24, 125, 130), "face=wall,facing=south", new BlockPos(24, 125, 129),
                    new double[]{0.3125, 0.2, 0.0, 0.6875, 0.8, 0.375}),
            new Mount("wall west", new BlockPos(27, 125, 130), "face=wall,facing=west", new BlockPos(28, 125, 130),
                    new double[]{0.625, 0.2, 0.3125, 1.0, 0.8, 0.6875}),
            new Mount("floor", new BlockPos(30, 124, 130), "face=floor,facing=north", null,
                    new double[]{0.25, 0.0, 0.25, 0.75, 0.6, 0.75}),
            new Mount("ceiling", new BlockPos(29, 128, 128), "face=ceiling,facing=north", new BlockPos(29, 129, 128),
                    new double[]{0.25, 0.4, 0.25, 0.75, 1.0, 0.75}),
    };

    private FullBlockLever1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-fullblock-lever-box", FullBlockLever1202Cases::box);
        s.test("1202-fullblock-lever-click-floor", c -> click(c, FLOOR, null));
        s.test("1202-fullblock-lever-click-wall", c -> click(c, WALL, null));
        // No ATTACK row: both clicks are his own, and vanilla sends an attack before a use (the injected order flags PacketOrderI on its own).
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP, SameTick.Act.TP,
                SameTick.Act.CLICK}) {
            s.test("1202-fullblock-lever-same-" + a.name().toLowerCase(Locale.ROOT), c -> click(c, FLOOR, a));
        }
    }

    private static void setup(Session c, List<AutoCloseable> undo) {
        LeverBest1112Cases.arena(c);
        LeverBest1112Cases.quiet(c, undo);
        LeverBest1112Cases.p3(c);
        undo.add(c.onClient(mc -> Mod.with(SECRETS, "MasterEnabled", true)));
        undo.add(c.onClient(mc -> Mod.with(SECRETS, "LeversEnabled", true)));
        undo.add(c.onClient(mc -> Mod.with(SECRETS, "DungeonsOnly", false)));
        undo.add(c.onClient(mc -> Mod.with(SECRETS, "BossOnly", false)));
    }

    private static void shape(Session c, List<AutoCloseable> undo, String name) {
        undo.add(c.onClient(mc -> Mod.with(SECRETS, "LeverShape", Mod.enumValue(SHAPE, name))));
        c.ctx().waitTicks(2);
    }

    private static AABB bounds(Minecraft mc, BlockPos p) {
        return mc.level.getBlockState(p).getShape(mc.level, p).bounds().move(p);
    }

    private static boolean same(AABB b, BlockPos p, double[] r) {
        double e = 1e-4;
        return Math.abs(b.minX - p.getX() - r[0]) < e && Math.abs(b.minY - p.getY() - r[1]) < e
                && Math.abs(b.minZ - p.getZ() - r[2]) < e && Math.abs(b.maxX - p.getX() - r[3]) < e
                && Math.abs(b.maxY - p.getY() - r[4]) < e && Math.abs(b.maxZ - p.getZ() - r[5]) < e;
    }

    private static String rel(AABB b, BlockPos p) {
        return String.format(Locale.ROOT, "[%.4f %.4f %.4f - %.4f %.4f %.4f]", b.minX - p.getX(), b.minY - p.getY(),
                b.minZ - p.getZ(), b.maxX - p.getX(), b.maxY - p.getY(), b.maxZ - p.getZ());
    }

    private static void box(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Full Block levers are cheat-only");
            return;
        }
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            setup(c, undo);
            for (Mount m : MOUNTS) {
                if (m.backing() != null) {
                    c.server().command("setblock " + m.backing().getX() + " " + m.backing().getY() + " " + m.backing().getZ()
                            + " minecraft:stone");
                }
                c.server().command("setblock " + m.pos().getX() + " " + m.pos().getY() + " " + m.pos().getZ()
                        + " minecraft:lever[" + m.state() + ",powered=false]");
            }
            c.waitUntil("every lever on the client", mc -> {
                for (Mount m : MOUNTS) {
                    if (!(mc.level.getBlockState(m.pos()).getBlock() instanceof LeverBlock)) return false;
                }
                return true;
            }, 100);
            // Vanilla's own boxes, read with Full Block off.
            AutoCloseable off = c.onClient(mc -> Mod.with(SECRETS, "MasterEnabled", false));
            c.ctx().waitTicks(2);
            AABB[] vanilla = c.onClient(mc -> {
                AABB[] v = new AABB[MOUNTS.length];
                for (int i = 0; i < v.length; i++) v[i] = bounds(mc, MOUNTS[i].pos());
                return v;
            });
            c.onClient(mc -> {
                try {
                    off.close();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return null;
            });
            c.ctx().waitTicks(2);
            StringBuilder report = new StringBuilder();
            shape(c, undo, "V1_8_9");
            for (int i = 0; i < MOUNTS.length; i++) {
                Mount m = MOUNTS[i];
                AABB got = c.onClient(mc -> bounds(mc, m.pos()));
                c.check(same(got, m.pos(), m.box()), m.name() + " on 1.8.9: " + rel(got, m.pos()) + ", want " + java.util.Arrays.toString(m.box()));
                c.check(!got.equals(vanilla[i]), m.name() + ": the 1.8.9 box equals vanilla's, so the shape did nothing");
                report.append(String.format(Locale.ROOT, "%n  %s: 1.8.9 %s, vanilla %s", m.name(), rel(got, m.pos()), rel(vanilla[i], m.pos())));
            }
            shape(c, undo, "FULL");
            for (Mount m : MOUNTS) {
                AABB got = c.onClient(mc -> bounds(mc, m.pos()));
                c.check(same(got, m.pos(), new double[]{0, 0, 0, 1, 1, 1}), m.name() + " on Full: " + rel(got, m.pos()));
            }
            shape(c, undo, "CUSTOM");
            for (String k : new String[]{"Width", "Height", "Length"}) {
                undo.add(c.onClient(mc -> Mod.with(SECRETS, "Lever" + k + "Pct", 100)));
            }
            c.ctx().waitTicks(2);
            for (Mount m : MOUNTS) {
                AABB got = c.onClient(mc -> bounds(mc, m.pos()));
                c.check(same(got, m.pos(), new double[]{0, 0, 0, 1, 1, 1}), m.name() + " on Custom 100/100/100: " + rel(got, m.pos()));
            }
            for (String k : new String[]{"Width", "Height", "Length"}) {
                undo.add(c.onClient(mc -> Mod.with(SECRETS, "Lever" + k + "Pct", 0)));
            }
            c.ctx().waitTicks(2);
            for (int i = 0; i < MOUNTS.length; i++) {
                Mount m = MOUNTS[i];
                AABB got = c.onClient(mc -> bounds(mc, m.pos()));
                c.check(got.equals(vanilla[i]), m.name() + " on Custom 0/0/0: " + rel(got, m.pos()) + ", vanilla " + rel(vanilla[i], m.pos()));
            }
            c.note("lever boxes per mount:" + report);
        } finally {
            LeverBest1112Cases.cleanup(c, undo);
        }
    }

    /** First aim from {@code eye} that the 1.8.9 shape strikes and vanilla's does not: {point on the ray, look yaw/pitch}, or null. */
    private static float[] aim(Minecraft mc, BlockPos p, VoxelShape v189, VoxelShape vanilla, Vec3 eye) {
        AABB b = v189.bounds().move(p);
        for (int ix = 0; ix <= 8; ix++) {
            for (int iy = 0; iy <= 8; iy++) {
                for (int iz = 0; iz <= 8; iz++) {
                    Vec3 at = new Vec3(b.minX + (b.maxX - b.minX) * ix / 8.0, b.minY + (b.maxY - b.minY) * iy / 8.0,
                            b.minZ + (b.maxZ - b.minZ) * iz / 8.0);
                    Vec3 d = at.subtract(eye);
                    float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                    float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
                    Vec3 end = eye.add(d.normalize().scale(6));
                    if (v189.clip(eye, end, p) != null && vanilla.clip(eye, end, p) == null) {
                        return new float[]{yaw, pitch};
                    }
                }
            }
        }
        return null;
    }

    private static String leverText(List<String> wire, BlockPos p) {
        return wire.stream().filter(w -> w.startsWith("use_item_on") && w.contains(p.toShortString())).findFirst().orElse(null);
    }

    private static long leverUses(List<String> wire, BlockPos p) {
        return wire.stream().filter(w -> w.startsWith("use_item_on") && w.contains(p.toShortString())).count();
    }

    /** One lever click that only the 1.8.9 box catches; with {@code act} his own action rides the same ticks (12 rounds). */
    private static void click(Session c, BlockPos lever, SameTick.Act act) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Full Block levers are cheat-only");
            return;
        }
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        boolean wall = lever.equals(WALL);
        try {
            setup(c, undo);
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            if (wall) {
                c.server().command("setblock 19 125 127 minecraft:stone");
                c.server().command("setblock 20 125 127 minecraft:lever[face=wall,facing=east,powered=false]");
            }
            c.waitUntil("the lever on the client", mc -> mc.level.getBlockState(lever).getBlock() instanceof LeverBlock, 100);
            double sx = wall ? 23.5 : 24.5;
            LeverBest1112Cases.standAt(c, sx, 124, 127.5, 90f, 0f);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            AutoCloseable off = c.onClient(mc -> Mod.with(SECRETS, "MasterEnabled", false));
            c.ctx().waitTicks(2);
            VoxelShape vanilla = c.onClient(mc -> mc.level.getBlockState(lever).getShape(mc.level, lever));
            c.onClient(mc -> {
                try {
                    off.close();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
                return null;
            });
            shape(c, undo, "V1_8_9");
            VoxelShape v189 = c.onClient(mc -> mc.level.getBlockState(lever).getShape(mc.level, lever));
            float[] look = c.onClient(mc -> aim(mc, lever, v189, vanilla, mc.player.getEyePosition()));
            c.check(look != null, "no aim from the standing spot strikes the 1.8.9 box and misses vanilla's: nothing to test");
            if (act == SameTick.Act.ATTACK) {
                // A mob between him and the lever, on his ray: his attack lands on it while the click goes to the lever behind.
                Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
                double zx = eye.x + (lever.getX() + 0.5 - eye.x) * 0.45;
                double zz = eye.z + (lever.getZ() + 0.5 - eye.z) * 0.45;
                c.server().command("summon zombie " + zx + " 124 " + zz + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"leverbest\"]}");
            }
            c.onClient(mc -> {
                mc.player.setYRot(look[0]);
                mc.player.setXRot(look[1]);
                return null;
            });
            c.ctx().waitTicks(4);
            // His real crosshair is on the lever only because of the 1.8.9 box; with Full Block off the same look misses it.
            boolean onWith = c.onClient(mc -> mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK
                    && h.getBlockPos().equals(lever));
            if (act != SameTick.Act.ATTACK) {
                c.check(onWith, "with the 1.8.9 shape his crosshair is not on the lever (" + c.onClient(mc -> String.valueOf(mc.hitResult)) + ")");
                AutoCloseable off2 = c.onClient(mc -> Mod.with(SECRETS, "MasterEnabled", false));
                c.ctx().waitTicks(2);
                boolean onWithout = c.onClient(mc -> mc.hitResult instanceof BlockHitResult h && h.getType() == HitResult.Type.BLOCK
                        && h.getBlockPos().equals(lever));
                c.onClient(mc -> {
                    try {
                        off2.close();
                    } catch (Exception e) {
                        throw new IllegalStateException(e);
                    }
                    return null;
                });
                c.ctx().waitTicks(2);
                c.check(!onWithout, "with Full Block off the same look still strikes the lever: the aim proves nothing");
            }
            int flags0 = c.scenario().flags().size();
            WireCapture.describe = LeverBest1112Cases::describe;
            WireCapture.start();
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof ServerboundUseItemOnPacket, 4, 5));
            }
            int rounds = act == null ? 1 : 12;
            int flipped = 0;
            for (int r = 0; r < rounds; r++) {
                c.server().command("setblock " + lever.getX() + " " + lever.getY() + " " + lever.getZ() + " "
                        + (wall ? "minecraft:lever[face=wall,facing=east,powered=false]" : "minecraft:lever[face=floor,facing=north,powered=false]"));
                c.waitUntil("the lever reset", mc -> !mc.level.getBlockState(lever).getValue(LeverBlock.POWERED), 60);
                if (act == SameTick.Act.CLICK) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        return null;
                    });
                    c.ctx().waitTicks(3);
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc, null);
                        return null;
                    });
                }
                if (act == SameTick.Act.TP) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
                String sent = c.onClient(mc -> {
                    Vec3 e = mc.player.getEyePosition();
                    BlockHitResult h = mc.level.getBlockState(lever).getShape(mc.level, lever)
                            .clip(e, e.add(mc.player.getViewVector(1f).scale(6)), lever);
                    if (h == null) return null;
                    mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
                    return h.getLocation().toString();
                });
                c.check(sent != null, "round " + r + ": the look no longer strikes the lever's 1.8.9 box");
                c.ctx().waitTicks(6);
                if (c.onClient(mc -> mc.level.getBlockState(lever).getValue(LeverBlock.POWERED))) flipped++;
            }
            WireCapture.stop();
            List<String> wire = WireCapture.snapshot().stream().map(WireCapture.Sent::text).toList();
            c.note("rounds " + rounds + ", lever use_item_on on the wire: " + leverUses(wire, lever) + ", lever flipped by the server in "
                    + flipped + "; first: " + leverText(wire, lever));
            c.check(leverUses(wire, lever) >= rounds, "want " + rounds + " use_item_on on the lever, wire has " + leverUses(wire, lever));
            if (st != null) {
                SameTick s2 = st;
                st = null;
                // CLICK has not met yet (1 server tick apart at the nearest), so only that both acted is required.
                SameTick.judge(c, s2, "Full Block 1.8.9 lever click with his " + act, act == SameTick.Act.CLICK ? SameTick.Expect.ACTED : SameTick.Expect.MET);
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged the 1.8.9 lever click"
                    + (act == null ? "" : " with his " + act) + ": " + c.scenario().flags().subList(flags0, c.scenario().flags().size()));
        } finally {
            WireCapture.describe = null;
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            LeverBest1112Cases.cleanup(c, undo);
        }
    }
}
