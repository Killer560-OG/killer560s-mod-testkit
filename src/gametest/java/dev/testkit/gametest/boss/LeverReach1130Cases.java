package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

/**
 * leverreach-1130: how far, and how far off the look, a lever click can go on GrimAC (default and experimental) with no
 * turn. The click is the mod's own (Lever Aura / Secret Aura): {@code gameMode.useItemOn} with a hit clipped from the real
 * eye through the lever's cell. Vanilla's server takes it while the eye is within 4.5 + 1.0 of the cell's full cube
 * ({@code Player.isWithinBlockInteractionRange(pos, 1.0)}, strict), so what ends the reach is GrimAC, and the table the
 * case notes says where.
 * <ul>
 *   <li>{@code 1130-leverreach-dist*}: the look is aimed at the cube's nearest point (3% toward its middle) from a box
 *       distance of 4.5 to 5.5, with the lever level with, above and below the eye; the table gives box distance and the
 *       look's cube entry.</li>
 *   <li>{@code 1130-leverreach-angle*}: the look is turned 0-90 degrees off the lever (yaw, and pitch) while the click
 *       goes out as the aura sends it (eye to the cell's middle), at 4.5 and at {@code -Dtestkit.leverreach.dmax} (4.6).</li>
 * </ul>
 * The -use, -swap and -attack cases put his right click, a hotbar swap or an attack into the click's own tick (SameTick;
 * the click goes at START, his action after it, the attack a tick after it is queued). Every row asserts the click went
 * out on the wire; the table says whether the lever flipped and which GrimAC check fired. A flagged row is followed by
 * twelve striking clicks that empty GrimAC's RotationPlace buffer, so the next row is judged alone.
 */
final class LeverReach1130Cases {

    private static final double EYE = 1.62;
    private static final double FEET_Y = 124.0;
    private static final int LX = 32;
    private static final String LEVER = "minecraft:lever[face=wall,facing=west,powered=false]";
    private static final double DMAX = Double.parseDouble(System.getProperty("testkit.leverreach.dmax", "4.6"));
    private static final double[] DISTS = {4.5, 4.55, 4.6, 4.65, 4.7, 4.8, 4.9, 5.0, 5.1, 5.2, 5.3, 5.4, 5.45, 5.5};
    private static final double[] ANGLES = {0, 15, 30, 45, 60, 90};

    private record Elev(String name, int cellY, int z) {
        BlockPos cell() {
            return new BlockPos(LX, cellY, z);
        }
    }

    private static final Elev LEVEL = new Elev("level", 125, 125);
    private static final Elev ABOVE = new Elev("above", 128, 128);
    private static final Elev BELOW = new Elev("below", 121, 131);

    private record Row(String label, double box, double entry, double angle, int clicks, boolean flipped,
                       List<String> flags, String shared) {
        boolean clean() {
            return flags.isEmpty();
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%-34s box %.3f entry %.3f off %5.1f deg  clicks %d  lever %-3s  flags %d%s%s",
                    label, box, entry, angle, clicks, flipped ? "ON" : "off", flags.size(),
                    flags.isEmpty() ? "" : " " + String.join(" | ", flags.stream().limit(3).map(f -> trim(f)).toList()), shared.isEmpty() ? "" : "  [" + shared + "]");
        }
    }

    private LeverReach1130Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.testExpectingFlags("1130-leverreach-dist", c -> dist(c, null));
        s.testExpectingFlags("1130-leverreach-dist-use", c -> dist(c, SameTick.Act.USE));
        s.testExpectingFlags("1130-leverreach-dist-swap", c -> dist(c, SameTick.Act.SWAP));
        s.testExpectingFlags("1130-leverreach-dist-attack", c -> dist(c, SameTick.Act.ATTACK));
        s.testExpectingFlags("1130-leverreach-angle", c -> angle(c, null));
        s.testExpectingFlags("1130-leverreach-angle-use", c -> angle(c, SameTick.Act.USE));
        s.testExpectingFlags("1130-leverreach-angle-swap", c -> angle(c, SameTick.Act.SWAP));
        s.testExpectingFlags("1130-leverreach-angle-attack", c -> angle(c, SameTick.Act.ATTACK));
        s.testExpectingFlags("1130-leverreach-walkyaw", LeverReach1130Cases::walkYaw);
        s.testExpectingFlags("1130-leverreach-fine", LeverReach1130Cases::fine);
    }

    private static String trim(String s) {
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    // ------------------------------------------------------------------------------------------------------- the click

    private static volatile Function<net.minecraft.client.Minecraft, BlockHitResult> pending;
    private static volatile SameTick pendingFor;
    private static volatile int pendingDone;
    private static volatile boolean pendingSent;
    private static boolean hooked;

    /** One START handler: a click armed by a case goes out at the start of the next tick (after his queued attack, if any). */
    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            Function<net.minecraft.client.Minecraft, BlockHitResult> p = pending;
            if (p == null || mc.player == null || mc.gameMode == null) {
                return;
            }
            SameTick st = pendingFor;
            if (st != null && st.done() <= pendingDone) {
                return; // his action is not queued yet: the click shares the tick with it, so it waits for it
            }
            pending = null;
            BlockHitResult h = p.apply(mc);
            if (h != null) {
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
            }
            pendingSent = true;
        });
    }

    private static Vec3 center(BlockPos cell) {
        return Vec3.atCenterOf(cell);
    }

    /** The point of the cell's cube nearest the eye, pulled 3% toward the middle so a ray to it enters the cube cleanly. */
    private static Vec3 nearAim(BlockPos cell, Vec3 eye) {
        AABB b = new AABB(cell);
        Vec3 n = new Vec3(Mth.clamp(eye.x, b.minX, b.maxX), Mth.clamp(eye.y, b.minY, b.maxY), Mth.clamp(eye.z, b.minZ, b.maxZ));
        return n.add(center(cell).subtract(n).scale(0.03));
    }

    /** The surface hit of the ray from the eye through {@code at} on the cell's full cube, as the aura clips it. */
    private static BlockHitResult cubeHit(BlockPos cell, Vec3 eye, Vec3 at) {
        Vec3 dir = at.subtract(eye).normalize();
        return Shapes.block().clip(eye, eye.add(dir.scale(10)), cell);
    }

    private static float[] lookAt(Vec3 eye, Vec3 at) {
        Vec3 d = at.subtract(eye);
        return new float[]{(float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)))};
    }

    /** The eye (feet y 124 standing, z in line with the lever) whose distance to the cell's full cube is {@code d}. */
    private static Vec3 eyeFor(Elev e, double d) {
        AABB cube = new AABB(e.cell());
        double lo = LX - 14, hi = LX;
        double ez = e.z + 0.5;
        for (int i = 0; i < 60; i++) {
            double mid = (lo + hi) / 2;
            double dist = Math.sqrt(cube.distanceToSqr(new Vec3(mid, FEET_Y + EYE, ez)));
            if (dist > d) {
                lo = mid;
            } else {
                hi = mid;
            }
        }
        return new Vec3(hi, FEET_Y + EYE, ez);
    }

    // ------------------------------------------------------------------------------------------------------- the trial

    private static void setup(Session c, List<AutoCloseable> undo) {
        c.server().command("forceload add 16 118 40 140");
        c.server().sync(20);
        c.server().command("fill 17 118 118 40 140 140 minecraft:air");
        c.server().command("fill 17 123 123 31 123 132 minecraft:stone");
        for (Elev e : new Elev[]{LEVEL, ABOVE, BELOW}) {
            c.server().command("setblock " + (LX + 1) + " " + e.cellY + " " + e.z + " minecraft:stone");
            c.server().command("setblock " + LX + " " + e.cellY + " " + e.z + " " + LEVER);
        }
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.ctx().waitTicks(10);
        LeverBest1112Cases.standAt(c, 25.5, FEET_Y, 127.5, 90f, 0f);
        c.waitUntil("the levers on the client", mc -> mc.level.getBlockState(BELOW.cell()).getBlock() instanceof LeverBlock
                && mc.level.getBlockState(ABOVE.cell()).getBlock() instanceof LeverBlock, 100);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        hook();
    }

    private static void cleanup(Session c) {
        c.onClient(mc -> {
            pending = null;
            return null;
        });
        c.server().command("kill @e[type=zombie,tag=leverreach]");
        c.server().command("fill 17 118 118 40 140 140 minecraft:air");
        c.server().command("forceload remove 16 118 40 140");
        c.hx().give(4, "minecraft:air");
        c.hx().give(5, "minecraft:air");
        c.hx().call("dungeon.tp", "x", -619.5, "y", 151.0, "z", -619.5, "yaw", 0f, "pitch", 0f);
    }

    /**
     * One click. {@code off} NaN: the look is aimed at the cube's nearest point and the hit is on that ray (the distance
     * sweep). Otherwise the look is turned {@code off} degrees off the lever's middle (yaw, or pitch when {@code pitchOff})
     * and the hit is the eye-to-middle ray's, as an aura with no turn sends it.
     */
    private static Row trial(Session c, SameTick.Act act, Elev e, double d, double off, boolean pitchOff, String label) {
        BlockPos cell = e.cell();
        Vec3 eye0 = eyeFor(e, d);
        float[] look;
        if (Double.isNaN(off)) {
            look = lookAt(eye0, nearAim(cell, eye0));
        } else {
            look = lookAt(eye0, center(cell));
            if (pitchOff) {
                look[1] = (float) Mth.clamp(look[1] - off, -90, 90);
            } else {
                look[0] = Mth.wrapDegrees((float) (look[0] + off));
            }
        }
        float yaw = look[0], pitch = look[1];
        c.server().command("setblock " + LX + " " + e.cellY + " " + e.z + " " + LEVER);
        c.waitUntil("the lever reset", mc -> mc.level.getBlockState(cell).getBlock() instanceof LeverBlock
                && !mc.level.getBlockState(cell).getValue(LeverBlock.POWERED), 60);
        LeverBest1112Cases.standAt(c, eye0.x, FEET_Y, eye0.z, yaw, pitch);
        c.onClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
            return null;
        });
        c.ctx().waitTicks(4);
        if (act == SameTick.Act.ATTACK) {
            // A zombie on the look ray, so his queued left click has an entity under the crosshair.
            c.server().command("kill @e[type=zombie,tag=leverreach]");
            Vec3 at = c.onClient(mc -> mc.player.getEyePosition().add(mc.player.getViewVector(1f).scale(1.8)));
            c.server().command(String.format(Locale.ROOT, "summon zombie %.3f %.3f %.3f {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"leverreach\"]}",
                    at.x, at.y - 0.9, at.z));
            c.waitUntil("the zombie on the client", mc -> !mc.level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class,
                    mc.player.getBoundingBox().inflate(4)).isEmpty(), 100);
            c.ctx().waitTicks(2);
        }
        int f0 = c.scenario().flags().size();
        WireCapture.describe = LeverBest1112Cases::describe;
        WireCapture.start();
        SameTick st = null;
        if (act != null) {
            st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1,
                    p -> p instanceof ServerboundUseItemOnPacket, 4, 5));
        }
        double[] geo = new double[3];
        Function<net.minecraft.client.Minecraft, BlockHitResult> click = mc -> {
            Vec3 eye = mc.player.getEyePosition();
            Vec3 aim = Double.isNaN(off) ? nearAim(cell, eye) : center(cell);
            BlockHitResult h = cubeHit(cell, eye, aim);
            geo[0] = Math.sqrt(new AABB(cell).distanceToSqr(eye));
            geo[1] = h == null ? Double.NaN : eye.distanceTo(h.getLocation());
            geo[2] = Math.toDegrees(Math.acos(Mth.clamp(mc.player.getViewVector(1f).dot(center(cell).subtract(eye).normalize()), -1, 1)));
            return h;
        };
        if (act == null) {
            c.onClient(mc -> {
                BlockHitResult h = click.apply(mc);
                c.check(h != null, label + ": no cube hit to click");
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
                return null;
            });
        } else {
            SameTick s2 = st;
            c.onClient(mc -> {
                pendingSent = false;
                // His scroll and his attack are queued between ticks: the click waits for one, or it can leave before it.
                pendingFor = act == SameTick.Act.ATTACK || act == SameTick.Act.SWAP ? s2 : null;
                pendingDone = s2.done();
                pending = click;
                return null;
            });
            c.waitUntil("the armed click to go out beside his " + act, mc -> pendingSent, 80);
        }
        c.ctx().waitTicks(8);
        SameTick s3 = st;
        String shared = "";
        if (s3 != null) {
            c.onClient(mc -> {
                s3.close();
                return null;
            });
            shared = "his x" + s3.done() + ", SHARED " + s3.both();
        }
        WireCapture.stop();
        c.server().command("kill @e[type=zombie,tag=leverreach]");
        long clicks = WireCapture.snapshot().stream().map(WireCapture.Sent::text)
                .filter(w -> w.startsWith("use_item_on") && w.contains(cell.toShortString())).count();
        boolean flipped = c.onClient(mc -> mc.level.getBlockState(cell).getValue(LeverBlock.POWERED));
        List<String> all = c.scenario().flags();
        List<String> flags = new ArrayList<>(all.subList(Math.min(f0, all.size()), all.size()));
        return new Row(label, geo[0], geo[1], geo[2], (int) clicks, flipped, flags, shared);
    }

    /** Twelve striking clicks from 3 blocks: GrimAC's RotationPlace buffer is back to 0 for the next row. */
    private static void drain(Session c, Elev e) {
        BlockPos cell = e.cell();
        Vec3 eye0 = eyeFor(e, e == BELOW ? 4.2 : 3.0); // BELOW is never nearer than 3.62
        float[] look = lookAt(eye0, nearAim(cell, eye0));
        LeverBest1112Cases.standAt(c, eye0.x, FEET_Y, eye0.z, look[0], look[1]);
        c.onClient(mc -> {
            mc.player.setYRot(look[0]);
            mc.player.setXRot(look[1]);
            return null;
        });
        c.ctx().waitTicks(4);
        for (int i = 0; i < 12; i++) {
            c.onClient(mc -> {
                BlockHitResult h = cubeHit(cell, mc.player.getEyePosition(), nearAim(cell, mc.player.getEyePosition()));
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
                return null;
            });
            c.ctx().waitTicks(2);
        }
        c.ctx().waitTicks(4);
    }

    private static Row run(Session c, SameTick.Act act, Elev e, double d, double off, boolean pitchOff, String label,
                           List<Row> rows) {
        Row r = trial(c, act, e, d, off, pitchOff, label);
        rows.add(r);
        c.check(r.clicks() >= 1, label + ": no use_item_on on the wire (the click did not go out)");
        if (!r.clean()) {
            drain(c, e);
        }
        return r;
    }

    private static String actName(SameTick.Act act) {
        return act == null ? "no act" : "his " + act;
    }

    /** Hundredths, so 4.55 and 4.6 are told apart in a label. */
    private static String f2(double d) {
        return String.format(Locale.ROOT, "%.2f", d);
    }

    // ------------------------------------------------------------------------------------------------------- the cases

    private static void dist(Session c, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        try {
            setup(c, undo);
            Row ctl = run(c, act, LEVEL, 3.0, Double.NaN, false, "control level d=3.00", rows);
            c.check(ctl.clean() && ctl.flipped(), "the control click at 3.0 (" + actName(act) + ") flagged or did not flip: " + ctl);
            for (Elev e : new Elev[]{LEVEL, ABOVE, BELOW}) {
                for (double d : DISTS) {
                    run(c, act, e, d, Double.NaN, false, e.name() + " d=" + f2(d), rows);
                }
            }
            summarize(c, act, rows, "distance");
            long shared = rows.stream().filter(r -> r.shared().contains("SHARED") && !r.shared().endsWith("SHARED 0")).count();
            if (act != null) {
                c.check(shared * 5 >= rows.size() * 4L, "his " + act + " shared the click's server tick in only " + shared + " of "
                        + rows.size() + " rows");
            }
        } catch (Throwable t) {
            partial(c, act, rows, "distance", t);
            throw t;
        } finally {
            cleanup(c);
        }
    }

    /** 4.30 to 4.52 in hundredths, aimed at the cube's nearest point, no act: where the first flag is. */
    private static void fine(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        try {
            setup(c, undo);
            Row ctl = run(c, null, LEVEL, 3.0, Double.NaN, false, "control level d=3.00", rows);
            c.check(ctl.clean() && ctl.flipped(), "the control click at 3.0 flagged or did not flip: " + ctl);
            for (Elev e : new Elev[]{LEVEL, ABOVE, BELOW}) {
                for (double d : new double[]{4.30, 4.35, 4.40, 4.42, 4.44, 4.46, 4.48, 4.50, 4.52}) {
                    run(c, null, e, d, Double.NaN, false, e.name() + " d=" + f2(d), rows);
                }
            }
            summarize(c, null, rows, "fine");
        } catch (Throwable t) {
            partial(c, null, rows, "fine", t);
            throw t;
        } finally {
            cleanup(c);
        }
    }

    private static void angle(Session c, SameTick.Act act) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        try {
            setup(c, undo);
            Row ctl = run(c, act, LEVEL, 3.0, 0, false, "control level d=3.00 off 0", rows);
            c.check(ctl.clean() && ctl.flipped(), "the control click at 3.0 (" + actName(act) + ") flagged or did not flip: " + ctl);
            for (Elev e : new Elev[]{LEVEL, ABOVE}) {
                for (double d : act == null ? new double[]{4.4, 4.5, DMAX} : new double[]{4.5, DMAX}) {
                    for (boolean pitchOff : new boolean[]{false, true}) {
                        for (double n : ANGLES) {
                            Row r = run(c, act, e, d, n, pitchOff, e.name() + " d=" + f2(d) + (pitchOff ? " pitch " : " yaw ")
                                    + (int) n, rows);
                            if (n == 0 && d < 4.45) {
                                c.check(r.clean() && r.flipped(), "a click aimed at the lever's middle (" + actName(act) + ") did not go clean: " + r);
                            }
                        }
                    }
                }
            }
            summarize(c, act, rows, "angle");
        } catch (Throwable t) {
            partial(c, act, rows, "angle", t);
            throw t;
        } finally {
            cleanup(c);
        }
    }

    // -------------------------------------------------------------------------------------------------- walk yaw style

    private static final double[] CENTERS = {4.5, 5.0, 5.3, 5.5, 5.7, 6.0};
    private static final double[] OFFS = {0, 45, 90, 135, 180};

    /** The eye (feet y 124, z in line with the lever) whose distance to the cell's MIDDLE is {@code d}. */
    private static Vec3 eyeForCenter(Elev e, double d) {
        Vec3 mid = center(e.cell());
        double lo = LX - 14, hi = LX + 0.5;
        double ez = e.z + 0.5;
        for (int i = 0; i < 60; i++) {
            double m = (lo + hi) / 2;
            if (new Vec3(m, FEET_Y + EYE, ez).distanceTo(mid) > d) {
                lo = m;
            } else {
                hi = m;
            }
        }
        return new Vec3(hi, FEET_Y + EYE, ez);
    }

    /**
     * A click with no turn: the look stays on the walk yaw with the lever {@code off} degrees off
     * it, one use_item_on whose hit is where the eye-to-middle ray enters the cube. Standing, or with W held three ticks
     * before the click (the start is placed so the eye is at {@code cd} from the middle when the click goes out). The row's
     * "entry" is the eye-to-middle distance at the click.
     */
    private static Row walkYawTrial(Session c, Elev e, double cd, double off, boolean run, double step, String label) {
        BlockPos cell = e.cell();
        Vec3 want = eyeForCenter(e, cd);
        float yaw = Mth.wrapDegrees((float) (lookAt(want, center(cell))[0] + off));
        double dx = -Math.sin(Math.toRadians(yaw)), dz = Math.cos(Math.toRadians(yaw));
        Vec3 start = run ? new Vec3(want.x - dx * step, want.y, want.z - dz * step) : want;
        c.server().command("setblock " + LX + " " + e.cellY + " " + e.z + " " + LEVER);
        c.waitUntil("the lever reset", mc -> mc.level.getBlockState(cell).getBlock() instanceof LeverBlock
                && !mc.level.getBlockState(cell).getValue(LeverBlock.POWERED), 60);
        LeverBest1112Cases.standAt(c, start.x, FEET_Y, start.z, yaw, 0f);
        c.onClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(0f);
            return null;
        });
        c.ctx().waitTicks(4);
        int f0 = c.scenario().flags().size();
        WireCapture.describe = LeverBest1112Cases::describe;
        WireCapture.start();
        double[] geo = new double[3];
        try {
            if (run) {
                keys(c, true);
                c.ctx().waitTicks(3);
            }
            c.onClient(mc -> {
                Vec3 eye = mc.player.getEyePosition();
                BlockHitResult h = cubeHit(cell, eye, center(cell));
                geo[0] = Math.sqrt(new AABB(cell).distanceToSqr(eye));
                geo[1] = eye.distanceTo(center(cell));
                geo[2] = Math.toDegrees(Math.acos(Mth.clamp(mc.player.getViewVector(1f).dot(center(cell).subtract(eye).normalize()), -1, 1)));
                c.check(h != null, label + ": no cube hit to click");
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, h);
                return null;
            });
            c.ctx().waitTicks(2);
        } finally {
            keys(c, false);
        }
        c.ctx().waitTicks(8);
        WireCapture.stop();
        long clicks = WireCapture.snapshot().stream().map(WireCapture.Sent::text)
                .filter(w -> w.startsWith("use_item_on") && w.contains(cell.toShortString())).count();
        boolean flipped = c.onClient(mc -> mc.level.getBlockState(cell).getValue(LeverBlock.POWERED));
        List<String> all = c.scenario().flags();
        return new Row(label, geo[0], geo[1], geo[2], (int) clicks, flipped,
                new ArrayList<>(all.subList(Math.min(f0, all.size()), all.size())), "");
    }

    private static void keys(Session c, boolean forward) {
        c.onClient(mc -> {
            mc.options.keyUp.setDown(forward);
            return null;
        });
    }

    private static void walkYaw(Session c) throws Exception {
        List<AutoCloseable> undo = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        try {
            setup(c, undo);
            // W held three ticks from rest: how far the eye has moved when the click goes out.
            LeverBest1112Cases.standAt(c, 24.5, FEET_Y, 127.5, 90f, 0f);
            Vec3 p0 = c.onClient(mc -> mc.player.position());
            keys(c, true);
            c.ctx().waitTicks(3);
            Vec3 p1 = c.onClient(mc -> mc.player.position());
            keys(c, false);
            c.ctx().waitTicks(10);
            double step = Math.sqrt((p1.x - p0.x) * (p1.x - p0.x) + (p1.z - p0.z) * (p1.z - p0.z));
            c.note("W held 3 ticks from rest moves the player " + step);
            c.check(step > 0.1, "W moved the player only " + step);
            Row ctl = walkYawTrial(c, LEVEL, 3.5, 0, false, step, "control c=3.50 off 0 stand");
            rows.add(ctl);
            c.check(ctl.clean() && ctl.flipped() && ctl.clicks() >= 1, "the control click did not go clean: " + ctl);
            for (Elev e : new Elev[]{LEVEL, ABOVE}) {
                for (boolean run : new boolean[]{false, true}) {
                    for (double cd : CENTERS) {
                        for (double n : OFFS) {
                            Row r = walkYawTrial(c, e, cd, n, run, step, e.name() + (run ? " run" : " stand") + " c=" + f2(cd) + " off " + (int) n);
                            rows.add(r);
                            c.check(r.clicks() >= 1, r.label() + ": no use_item_on on the wire");
                            if (!r.clean()) {
                                drain(c, e);
                            }
                        }
                    }
                }
            }
            summarize(c, null, rows, "walkyaw (entry column = eye to the lever's middle)");
        } catch (Throwable t) {
            partial(c, null, rows, "walkyaw", t);
            throw t;
        } finally {
            keys(c, false);
            cleanup(c);
        }
    }

    /** Rows so far, printed even when a later arrival or check throws (the table is the result). */
    private static void partial(Session c, SameTick.Act act, List<Row> rows, String what, Throwable t) {
        if (t != null) {
            summarize(c, act, rows, what + " PARTIAL, stopped by " + t);
        }
    }

    private static void summarize(Session c, SameTick.Act act, List<Row> rows, String what) {
        StringBuilder sb = new StringBuilder("leverreach-1130 " + what + " (" + actName(act) + ", dmax " + DMAX + ")");
        for (Row r : rows) {
            sb.append("\n  ").append(r);
        }
        c.note(sb.toString());
        System.out.println(sb);
    }
}
