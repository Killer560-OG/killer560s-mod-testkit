package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * step-after-tp-1226: GrimAC refuses a step up in the first position packet after any teleport. A walk is under way and the
 * server puts him flush against slabs in its way: silent, and over them he goes.
 * <ul>
 *   <li>1226-hx-step-shortwalk: ShortWalk (Auto Clear's short walks and doors, Auto Blaze, Green Room start, Walk Out).</li>
 *   <li>1226-hx-step-walker: AutoWalker (Auto Fairy Souls), its path a straight line with no island graph.</li>
 * </ul>
 */
final class HxStepAfterTp1226Cases {

    private static final String WALK = "com.killer560.hub.pathfinding.ShortWalk";
    private static final int X = 340, Y = 150, Z = 340;
    private static volatile boolean driving;
    private static boolean hooked;

    private HxStepAfterTp1226Cases() {
    }

    static void register(Session s) {
        s.test("1226-hx-step-shortwalk", c -> run(c, true));
        s.test("1226-hx-step-walker", c -> run(c, false));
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
            if (!"WALKING".equals(String.valueOf(st))) driving = false;
        });
    }

    private static void run(Session c, boolean shortWalk) {
        hook();
        c.server().command(String.format(Locale.ROOT, "forceload add %d %d %d %d", X - 12, Z - 4, X + 4, Z + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", X - 12, Y - 1, Z - 4, X + 4, Y - 1, Z + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", X - 12, Y, Z - 4, X + 4, Y + 3, Z + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:smooth_stone_slab", X - 5, Y, Z - 4, X - 4, Y, Z + 4));
        c.server().command("gamemode survival @p");
        c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f 90 0", X + 0.5, Y, Z + 0.5));
        try {
            c.waitUntil("standing on the platform", mc -> mc.player.onGround() && Math.abs(mc.player.getX() - (X + 0.5)) < 0.01
                    && !mc.level.getBlockState(new BlockPos(X - 4, Y, Z)).isAir(), 200);
            c.ctx().waitTicks(20);
            boolean started = c.onClient(mc -> {
                if (!shortWalk) {
                    Object cfg = ModUnderTest.config("com.killer560.hub.pathfinding.PathfindingConfig");
                    ModUnderTest.set(cfg, "setEnabled", true);
                    ModUnderTest.set(cfg, "setAutoWalk", true);
                    Mod.staticCall("pathfinding.NavigationManager", "navigate", "Testkit", new Vec3(X - 9.5, Y, Z + 0.5), true, null);
                    Mod.staticCall("pathfinding.AutoWalker", "startSession");
                    Mod.staticCall("pathfinding.AutoWalker", "setWalking", true);
                    return true;
                }
                Object plan = ModUnderTest.staticCall(WALK, "plan",
                        new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                                BlockPos.class, java.util.function.Predicate.class},
                        new Object[]{mc.level, mc.player, new BlockPos(X - 10, Y, Z), null});
                if (plan == null) return false;
                ModUnderTest.staticCall(WALK, "start", new Class<?>[]{plan.getClass(), String.class}, new Object[]{plan, "Testkit"});
                driving = true;
                return true;
            });
            c.check(started, "no walk was started");
            boolean sent = false;
            double top = 0;
            double min = X + 1;
            for (int t = 0; t < 100; t++) {
                double[] p = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
                if (!sent && p[0] < X - 1.5) {
                    c.server().command(String.format(Locale.ROOT, "tp @p %.3f %d %.3f", X - 3 + 0.32, Y, p[2]));
                    sent = true;
                }
                top = Math.max(top, p[1]);
                min = Math.min(min, p[0]);
                c.ctx().waitTick();
            }
            c.ctx().waitTicks(10);
            String res = String.format(Locale.ROOT, "teleported %s, walked %.2f blocks, top y %.2f, GrimAC %s", sent,
                    X + 0.5 - min, top - Y, c.scenario().flags());
            c.note(res);
            c.check(sent && min < X - 7 && top > Y + 0.49 && c.scenario().flags().isEmpty(), res);
        } finally {
            driving = false;
            c.onClient(mc -> {
                ModUnderTest.staticCall(WALK, "stop", new Class<?>[]{String.class}, new Object[]{"testkit"});
                Mod.staticCall("pathfinding.AutoWalker", "endSession", "testkit");
                Mod.staticCall("pathfinding.NavigationManager", "stop", "testkit", false);
                return null;
            });
            c.server().command("gamemode creative @p");
        }
    }
}
