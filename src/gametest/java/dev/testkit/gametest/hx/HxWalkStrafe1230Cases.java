package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * walk-strafe45-1230: ShortWalk turns the body 45 degrees off the way and holds forward plus a side key (1.00 input against
 * W's 0.98). Every walk is walked twice, strafing and straight ({@code Strafe45.offForTest}): the strafed one may never
 * arrive later, and together they must arrive sooner.
 * <ul>
 *   <li>1230-hx-walkstrafe-flat: distances 2 to 28, speeds 100 to 500, many angles, open ground.</li>
 *   <li>1230-hx-walkstrafe-walkout: walks that never sprint, as Auto Clear's walk out of a room's post is.</li>
 *   <li>1230-hx-walkstrafe-ways: corners, a doorway, jumps up steps, a drop, lava beside the way.</li>
 *   <li>1230-same-walkstrafe-*: the walk with his right click / attack / scroll / container click in every tick, or a server
 *       teleport of where he stands during it.</li>
 * </ul>
 */
final class HxWalkStrafe1230Cases {

    private static final String WALK = "com.killer560.hub.pathfinding.ShortWalk";
    private static final int X = 700, Y = 150, Z = 700, R = 34;

    private static volatile boolean driving;
    private static volatile String status = "";
    private static volatile int ticks;
    private static volatile int near;
    private static volatile int strafed;
    private static volatile Vec3 goal;
    /** Each tick of the walk, noted for a pair that was slower. */
    private static final StringBuilder TRACE = new StringBuilder();
    private static boolean hooked;

    private record Run(String status, int ticks, int near, int strafed, String trace) {
    }

    private HxWalkStrafe1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1230-hx-walkstrafe-flat", HxWalkStrafe1230Cases::flat);
        s.test("1230-hx-walkstrafe-ways", HxWalkStrafe1230Cases::ways);
        s.test("1230-hx-walkstrafe-walkout", HxWalkStrafe1230Cases::walkOut);
        s.test("1230-same-walkstrafe-use", c -> same(c, SameTick.Act.USE));
        s.test("1230-same-walkstrafe-attack", c -> same(c, SameTick.Act.ATTACK));
        s.test("1230-same-walkstrafe-swap", c -> same(c, SameTick.Act.SWAP));
        s.test("1230-same-walkstrafe-openclick", c -> same(c, SameTick.Act.OPEN_CLICK));
        s.test("1230-same-walkstrafe-tp", c -> same(c, SameTick.Act.TP));
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null) return;
            Object st = ModUnderTest.staticCall(WALK, "tick",
                    new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                            java.util.function.Consumer.class},
                    new Object[]{mc.level, mc.player, (java.util.function.Consumer<Float>) yaw -> mc.player.setYRot(yaw)});
            ticks++;
            String keys = "";
            for (String k : new String[]{"Forward", "Back", "Left", "Right", "Sprint", "Jump", "Sneak"}) {
                if ((Boolean) Mod.staticCall("pathfinding.ShortWalk", "want" + k)) keys += k.charAt(0) == 'S' ? k.substring(0, 2) : k.substring(0, 1);
            }
            TRACE.append(String.format(Locale.ROOT, " %d:d%.3f v%.3f y%.0f %s%s%s;", ticks,
                    Math.hypot(mc.player.getX() - goal.x, mc.player.getZ() - goal.z),
                    mc.player.getDeltaMovement().horizontalDistance(), mc.player.getYRot(), keys,
                    mc.player.isSprinting() ? " sprinting" : "", mc.player.onGround() ? "" : " air"));
            if (near < 0 && mc.player.position().distanceTo(goal) < 3) near = ticks;
            if ((Boolean) Mod.staticCall("pathfinding.ShortWalk", "wantLeft")
                    || (Boolean) Mod.staticCall("pathfinding.ShortWalk", "wantRight")) {
                strafed++;
            }
            String s = String.valueOf(st);
            if (!"WALKING".equals(s)) {
                status = s;
                driving = false;
            }
        });
    }

    /** The switch this job adds; a jar without it walks straight both times. */
    private static void straight(boolean off) {
        try {
            Mod.setField("pathfinding.Strafe45", "offForTest", off);
        } catch (Throwable older) {
            // the origin jar
        }
    }

    private static void cmd(Session c, String format, Object... args) {
        c.server().command(String.format(Locale.ROOT, format, args));
    }

    private static void fill(Session c, int x1, int y1, int z1, int x2, int y2, int z2, String block) {
        cmd(c, "fill %d %d %d %d %d %d minecraft:%s", X + x1, Y + y1, Z + z1, X + x2, Y + y2, Z + z2, block);
    }

    private static void arena(Session c) {
        hook();
        cmd(c, "forceload add %d %d %d %d", X - R, Z - R, X + R, Z + R);
        c.ctx().waitTicks(10);
        fill(c, -R, -3, -R, R, -2, R, "stone");
        fill(c, -R, -1, -R, R, -1, R, "stone");
        for (int y = 0; y < 5; y++) fill(c, -R, y, -R, R, y, R, "air");
        cmd(c, "gamemode survival @p");
        cmd(c, "tp @p %d.5 %d %d.5 90 0", X, Y, Z);
        c.waitUntil("the arena on the client", mc -> !mc.level.getBlockState(new BlockPos(X + R - 1, Y - 1, Z + R - 1)).isAir()
                && !mc.level.getBlockState(new BlockPos(X - R + 1, Y - 1, Z - R + 1)).isAir(), 200);
    }

    private static void done(Session c) {
        driving = false;
        straight(false);
        c.onClient(mc -> ModUnderTest.staticCall(WALK, "stop", new Class<?>[]{String.class}, new Object[]{"testkit"}));
        cmd(c, "attribute @p minecraft:movement_speed base set 0.1");
        cmd(c, "gamemode creative @p");
    }

    private static void place(Session c, double fx, double fy, double fz, int speed) {
        cmd(c, "attribute @p minecraft:movement_speed base set %.2f", speed / 1000.0);
        cmd(c, "tp @p %.3f %.3f %.3f 90 0", fx, fy, fz);
        c.waitUntil("standing at the start", mc -> mc.player.onGround()
                && Math.abs(mc.player.getX() - fx) < 0.01 && Math.abs(mc.player.getZ() - fz) < 0.01
                && Math.abs(mc.player.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED)
                        - (mc.player.isSprinting() ? 1.3 : 1) * speed / 1000.0) < 0.001
                && !mc.player.isSprinting() && mc.player.getDeltaMovement().horizontalDistance() < 0.001, 100);
        c.ctx().waitTicks(2);
    }

    /** Starts the walk to {@code to}; false: no plan. */
    private static boolean start(Session c, BlockPos to, boolean sprint) {
        return c.onClient(mc -> {
            Object plan = ModUnderTest.staticCall(WALK, "plan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                            BlockPos.class, java.util.function.Predicate.class},
                    new Object[]{mc.level, mc.player, to, null});
            if (plan == null) return false;
            ModUnderTest.staticCall(WALK, "start", new Class<?>[]{plan.getClass(), String.class, boolean.class},
                    new Object[]{plan, "Testkit", sprint});
            goal = Vec3.atBottomCenterOf(to);
            status = "";
            ticks = 0;
            near = -1;
            strafed = 0;
            TRACE.setLength(0);
            driving = true;
            return true;
        });
    }

    private static Run walk(Session c, String what, double fx, double fy, double fz, BlockPos to, int speed, boolean off,
                            boolean sprint) {
        straight(off);
        place(c, fx, fy, fz, speed);
        if (!start(c, to, sprint)) return new Run("NO PLAN", 0, 0, 0, "");
        c.waitUntil(what + " over", mc -> !driving, 400);
        return new Run(status, ticks, near, strafed, TRACE.toString());
    }

    private static final class Tally {
        int walks, straightTicks, strafeTicks, strafed, straightStrafed;
        final List<String> slower = new ArrayList<>();
        final List<String> failed = new ArrayList<>();
        boolean sprint = true;

        void pair(Session c, String what, double fx, double fy, double fz, BlockPos to, int speed) {
            Run off = walk(c, what, fx, fy, fz, to, speed, true, sprint);
            Run on = walk(c, what, fx, fy, fz, to, speed, false, sprint);
            walks++;
            straightTicks += off.ticks;
            strafeTicks += on.ticks;
            strafed += on.strafed;
            straightStrafed += off.strafed;
            String line = what + ": straight " + off.status + " " + off.ticks + " (near " + off.near + "), strafe "
                    + on.status + " " + on.ticks + " (near " + on.near + ", " + on.strafed + " strafed)";
            c.note(line);
            if (!"ARRIVED".equals(off.status) || !"ARRIVED".equals(on.status)) failed.add(line);
            if (on.ticks > off.ticks || on.near > off.near) {
                slower.add(line);
                c.note("TRACE straight " + what + ":" + off.trace);
                c.note("TRACE strafe " + what + ":" + on.trace);
            }
        }

        void judge(Session c) {
            c.note(walks + " walks, " + straightTicks + " ticks straight, " + strafeTicks + " strafing, " + strafed
                    + " strafed ticks, " + slower.size() + " slower, " + failed.size() + " not arrived");
            c.check(walks > 0 && strafed > strafeTicks / 5, "the walks did not strafe: " + strafed + " of " + strafeTicks + " ticks");
            c.check(failed.isEmpty(), "walks that did not arrive: " + failed);
            c.check(slower.isEmpty(), "walks that were slower strafing: " + slower);
            c.check(strafeTicks < straightTicks, "strafing saved nothing: " + strafeTicks + " against " + straightTicks);
        }
    }

    private static void flat(Session c) {
        arena(c);
        Tally t = new Tally();
        double[] lengths = {2, 3, 4, 5.5, 7, 9, 12, 15.5, 19, 25};
        int[] speeds = {100, 200, 300, 400, 500};
        double[] angles = {0, 17, 45, 90, 133, 180, 222, 270, 315, 341};
        try {
            int i = 0;
            for (double len : lengths) {
                for (int speed : speeds) {
                    for (int k = 0; k < 2; k++, i++) {
                        double a = Math.toRadians(angles[(i * 3 + k) % angles.length]);
                        double fx = X + 0.5 + 0.11 * (i % 4), fz = Z + 0.5 - 0.07 * (i % 5);
                        // The walk goes through the middle of the arena, so the long ones stay on it.
                        fx -= Math.sin(a) * -len / 2;
                        fz -= Math.cos(a) * len / 2;
                        BlockPos to = BlockPos.containing(fx - Math.sin(a) * len, Y, fz + Math.cos(a) * len);
                        t.pair(c, String.format(Locale.ROOT, "flat %.0f blocks at %d from %.2f,%.2f to %d,%d", len, speed,
                                fx - X, fz - Z, to.getX() - X, to.getZ() - Z), fx, Y, fz, to, speed);
                    }
                }
            }
            t.judge(c);
        } finally {
            done(c);
        }
    }

    private static void walkOut(Session c) {
        arena(c);
        Tally t = new Tally();
        t.sprint = false;
        double[] lengths = {2, 3, 4.5, 6, 8, 11, 15};
        double[] angles = {0, 17, 45, 90, 133, 180, 222, 270, 315, 341};
        try {
            int i = 0;
            for (double len : lengths) {
                for (int speed : new int[]{100, 200, 300, 400, 500}) {
                    for (int k = 0; k < 2; k++, i++) {
                        double a = Math.toRadians(angles[(i * 3 + k) % angles.length]);
                        double fx = X + 0.5 + 0.11 * (i % 4) + Math.sin(a) * len / 2;
                        double fz = Z + 0.5 - 0.07 * (i % 5) - Math.cos(a) * len / 2;
                        BlockPos to = BlockPos.containing(fx - Math.sin(a) * len, Y, fz + Math.cos(a) * len);
                        t.pair(c, String.format(Locale.ROOT, "walkout %.1f blocks at %d from %.2f,%.2f to %d,%d", len, speed,
                                fx - X, fz - Z, to.getX() - X, to.getZ() - Z), fx, Y, fz, to, speed);
                    }
                }
            }
            t.judge(c);
        } finally {
            done(c);
        }
    }

    private static void ways(Session c) {
        arena(c);
        Tally t = new Tally();
        try {
            // A corner: a wall from the start side, the goal behind it.
            fill(c, -8, 0, 6, 8, 2, 6, "stone");
            // A one wide doorway in a long wall.
            fill(c, -30, 0, -8, 30, 2, -8, "stone");
            fill(c, 3, 0, -8, 3, 2, -8, "air");
            // Steps up to a ledge three high, and the drop off its far side.
            fill(c, 14, 0, -4, 14, 0, 4, "stone");
            fill(c, 15, 0, -4, 15, 1, 4, "stone");
            fill(c, 16, 0, -4, 19, 2, 4, "stone");
            // Lava beside the way.
            fill(c, -18, -1, -3, -14, -1, -1, "lava");
            fill(c, -18, -1, 2, -14, -1, 4, "lava");
            c.waitUntil("the layouts on the client", mc -> !mc.level.getBlockState(new BlockPos(X - 14, Y - 1, Z + 4)).isAir()
                    && !mc.level.getBlockState(new BlockPos(X + 16, Y + 2, Z)).isAir(), 100);
            for (int speed : new int[]{100, 200, 300, 400, 500}) {
                t.pair(c, "corner at " + speed, X + 0.7, Y, Z + 0.3, new BlockPos(X - 2, Y, Z + 12), speed);
                t.pair(c, "doorway at " + speed, X - 3.6, Y, Z - 2.4, new BlockPos(X + 5, Y, Z - 14), speed);
                t.pair(c, "steps up at " + speed, X + 7.3, Y, Z + 0.6, new BlockPos(X + 17, Y + 3, Z + 1), speed);
                t.pair(c, "drop at " + speed, X + 17.5, Y + 3, Z + 0.4, new BlockPos(X + 27, Y, Z - 2), speed);
                t.pair(c, "lava at " + speed, X - 8.6, Y, Z + 0.5, new BlockPos(X - 26, Y, Z), speed);
            }
            t.judge(c);
        } finally {
            done(c);
        }
    }

    private static void same(Session c, SameTick.Act act) {
        arena(c);
        SameTick st = null;
        try {
            straight(false);
            cmd(c, "item replace entity @p hotbar.4 with minecraft:stick");
            cmd(c, "item replace entity @p hotbar.5 with minecraft:stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            int strafes = 0, arrived = 0;
            st = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundPlayerInputPacket i
                    && (i.input().left() || i.input().right()), 4, 5));
            if (act == SameTick.Act.ATTACK) st.armedBy(() -> true).digAnywhereWhen(() -> true);
            for (int n = 0; n < 4; n++) {
                double a = Math.toRadians(30 + 77 * n);
                place(c, X + 0.5, Y, Z + 0.5, 100 + 100 * n);
                boolean planned = start(c, BlockPos.containing(X + 0.5 - Math.sin(a) * 14, Y, Z + 0.5 + Math.cos(a) * 14), true);
                c.check(planned, "walk " + n + ": no plan");
                if (!planned) break;
                if (act == SameTick.Act.TP) {
                    for (int k = 0; k < 4; k++) {
                        c.ctx().waitTicks(5);
                        cmd(c, "execute at @p run tp @p ~ ~ ~");
                    }
                }
                c.waitUntil("walk " + n + " over", mc -> !driving, 400);
                c.note("walk " + n + ": " + status + " in " + ticks + " ticks, " + strafed + " strafed");
                strafes += strafed;
                if ("ARRIVED".equals(status)) arrived++;
            }
            c.check(strafes > 0, "no walk strafed");
            c.check(arrived == 4, "arrived " + arrived + " of 4 walks");
            SameTick.judge(c, st, "strafing walk", act == SameTick.Act.TP ? SameTick.Expect.MET : SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTick left = st;
            if (left != null) c.onClient(mc -> {
                left.close();
                return null;
            });
            done(c);
        }
    }
}
