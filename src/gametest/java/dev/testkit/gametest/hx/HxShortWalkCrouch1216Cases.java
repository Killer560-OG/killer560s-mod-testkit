package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;

import java.util.Locale;

/**
 * blazewalk-crouch-1216: at Hypixel's speed (movement_speed 0.6) one walking key press from a stand moves ~0.6 blocks, past
 * the stopping speed of a short stretch, so ShortWalk scored "no key" best and stood until it gave up stuck (Auto Blaze's
 * 0.7-block walks in Higher Blaze, 1204-sim-blazewalk-higher). It now crouches that step.
 * <ul>
 *   <li>1216-hx-shortwalk-highspeed: four 0.71-block walks at speed 0.6, each must arrive and crouch at least once.</li>
 *   <li>1216-same-shortwalk-crouch-use / -swap: the same walks with his right click / scroll in every tick; a server tick
 *       must carry both his packet and the walk's crouch input.</li>
 * </ul>
 */
final class HxShortWalkCrouch1216Cases {

    private static final String WALK = "com.killer560.hub.pathfinding.ShortWalk";
    private static final int X = 300, Y = 150, Z = 300;
    private static volatile boolean driving;
    private static volatile String status = "";
    private static volatile boolean sneakSeen;
    private static boolean hooked;

    private HxShortWalkCrouch1216Cases() {
    }

    static void register(Session s) {
        s.test("1216-hx-shortwalk-highspeed", c -> run(c, null));
        s.test("1216-same-shortwalk-crouch-use", c -> run(c, SameTick.Act.USE));
        s.test("1216-same-shortwalk-crouch-swap", c -> run(c, SameTick.Act.SWAP));
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null) return;
            Object st = dev.testkit.gametest.ModUnderTest.staticCall(WALK, "tick",
                    new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                            java.util.function.Consumer.class},
                    new Object[]{mc.level, mc.player, (java.util.function.Consumer<Float>) yaw -> mc.player.setYRot(yaw)});
            try {
                if ((Boolean) Mod.staticCall("pathfinding.ShortWalk", "wantSneak")) sneakSeen = true;
            } catch (Throwable older) {
                // a jar from before this job
            }
            String s = String.valueOf(st);
            if (!"WALKING".equals(s)) {
                status = s;
                driving = false;
            }
        });
    }

    private static void run(Session c, SameTick.Act act) {
        hook();
        // A fill in an unloaded chunk fails (then survival in the air is kicked for flying); a creative-to-survival fall draws experimental Simulation.
        c.server().command(String.format(Locale.ROOT, "forceload add %d %d %d %d", X - 4, Z - 4, X + 4, Z + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", X - 4, Y - 1, Z - 4, X + 4, Y - 1, Z + 4));
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", X - 4, Y, Z - 4, X + 4, Y + 3, Z + 4));
        c.server().command("gamemode survival @p");
        c.server().command("attribute @p minecraft:movement_speed base set 0.6");
        c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f 90 0", X + 0.21, Y, Z + 0.5));
        c.waitUntil("the platform on the client", mc -> !mc.level.getBlockState(new BlockPos(X, Y - 1, Z)).isAir(), 100);
        SameTick st = null;
        int arrived = 0, crouched = 0;
        try {
            c.waitUntil("speed 0.6 on the client", mc -> Math.abs(mc.player.getAttributeValue(
                    net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED) - 0.6) < 0.01, 100);
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundPlayerInputPacket i && i.input().shift(), 4, 5));
            }
            for (int walk = 0; walk < 4; walk++) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.2f %d %.2f 90 0", X + 0.21, Y, Z + 0.5));
                c.waitUntil("standing at the start", mc -> mc.player.onGround()
                        && Math.abs(mc.player.getX() - (X + 0.21)) < 0.01 && mc.player.getDeltaMovement().horizontalDistance() < 0.001, 100);
                c.ctx().waitTicks(3);
                boolean planned = c.onClient(mc -> {
                    Object plan = dev.testkit.gametest.ModUnderTest.staticCall(WALK, "plan",
                            new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.client.player.LocalPlayer.class,
                                    BlockPos.class, java.util.function.Predicate.class},
                            new Object[]{mc.level, mc.player, new BlockPos(X - 1, Y, Z), null});
                    if (plan == null) return false;
                    dev.testkit.gametest.ModUnderTest.staticCall(WALK, "start",
                            new Class<?>[]{plan.getClass(), String.class}, new Object[]{plan, "Testkit"});
                    status = "";
                    sneakSeen = false;
                    driving = true;
                    return true;
                });
                c.check(planned, "walk " + walk + ": ShortWalk found no plan to the next block");
                if (!planned) break;
                c.waitUntil("walk " + walk + " over", mc -> !driving, 80);
                double left = c.onClient(mc -> Math.hypot(mc.player.getX() - (X - 0.5), mc.player.getZ() - (Z + 0.5)));
                c.note(String.format(Locale.ROOT, "walk %d: %s, crouched %s, %.2f blocks from the goal", walk, status, sneakSeen, left));
                if ("ARRIVED".equals(status)) arrived++;
                if (sneakSeen) crouched++;
            }
            c.check(arrived == 4, "ShortWalk arrived " + arrived + " of 4 short walks at speed 0.6 (want 4; it stood still and gave up stuck)");
            c.check(crouched == 4, "the walk crouched in " + crouched + " of 4 walks (want 4: the step that a full key overshoots)");
            if (st != null) {
                SameTick.judge(c, st, "crouch walk", SameTick.Expect.SHARE);
                st = null;
            }
        } finally {
            driving = false;
            SameTick left = st;
            c.onClient(mc -> {
                if (left != null) left.close();
                dev.testkit.gametest.ModUnderTest.staticCall(WALK, "stop", new Class<?>[]{String.class}, new Object[]{"testkit"});
                return null;
            });
            c.server().command("attribute @p minecraft:movement_speed base set 0.1");
            c.server().command("gamemode creative @p");
        }
    }
}
