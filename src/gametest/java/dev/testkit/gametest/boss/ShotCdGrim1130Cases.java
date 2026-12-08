package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for the automatic shortbow shot interval (shotcd-auto-1130; killer560 2026-11-30: "There shouldn't be
 * a blaze shot cooldown. It should just auto-detect how long I can go between shots based off of my current attack speed").
 * The Blaze, Beams and Ice Path autos fire a rotated use whenever {@code AttackCooldown.shotReady} says the shot cooldown
 * at his Attack Speed has passed (5 ticks at the cap, the test world has no stat widget), twice as often as the old fixed
 * 500 ms. This drives that exact gate and the autos' own shot ({@code AutoPuzzleUtil.useItemRotated}, a new look each
 * shot) on GrimAC's default and experimental checks, with his own action in the same ticks ({@link SameTick}): a right
 * click, a hotbar swap and a teleport accept; {@code move} holds his forward key, {@code again} runs it back to back.
 * GrimAC must say nothing, at least 8 shots must have gone, none closer than the computed interval, and on USE the wire
 * must carry his click and a shot in one server tick.
 */
final class ShotCdGrim1130Cases {

    private static boolean hooked;
    private static volatile boolean driving;
    private static final List<Long> SHOTS = new ArrayList<>();
    private static long lastShot = Long.MIN_VALUE / 4;

    private ShotCdGrim1130Cases() {
    }

    static void register(Session s) {
        for (String act : new String[]{"use", "swap", "tp", "move", "again"}) {
            if (Mod.isCheat()) {
                s.test("1130-same-shotcd-" + act, c -> run(c, act)); // 1130-same-shotcd-use, 1130-same-shotcd-swap, 1130-same-shotcd-tp, 1130-same-shotcd-move, 1130-same-shotcd-again
            } else {
                s.shelved("1130-same-shotcd-" + act, "the puzzle autos are cheat build only", c -> run(c, act));
            }
        }
    }

    private static volatile boolean again;

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null || mc.level == null || mc.player.getInventory().getSelectedSlot() != 0) {
                return;
            }
            long now = mc.level.getGameTime();
            long since = Math.min(now - lastShot, 1000L) * 50L;
            if (!(Boolean) Mod.staticCall("util.AttackCooldown", "shotReady", mc, since)) {
                return;
            }
            float yaw = (SHOTS.size() % 2 == 0 ? -25f : 25f) + 10f * (SHOTS.size() % 3);
            if ((Boolean) Mod.staticCall("autopuzzles.AutoPuzzleUtil", "useItemRotated", mc, mc.player, yaw, 5f)) {
                SHOTS.add(now);
                lastShot = now;
                if (again) {
                    // The feature runs a second time in the same tick (a feature run again on top of itself).
                    Mod.staticCall("autopuzzles.AutoPuzzleUtil", "useItemRotated", mc, mc.player, -yaw, 5f);
                }
            }
        });
    }

    private static void run(Session c, String act) throws Exception {
        SameTick st = null;
        SameTick.Act a = switch (act) {
            case "use" -> SameTick.Act.USE;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> SameTick.Act.MOVE; // move and again: his walking shares the feature's ticks
        };
        try (var off = GrimTickCases.gateOff(c); var ip = GrimTickCases.hypixelIp(c)) {
            c.server().command("item replace entity @a hotbar.0 with minecraft:diamond_shovel");
            c.server().command("item replace entity @a hotbar.1 with minecraft:stick");
            c.onClient(mc -> {
                hook();
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            c.waitUntil("shovel in hand", mc -> mc.player.getMainHandItem().getItem() == net.minecraft.world.item.Items.DIAMOND_SHOVEL, 40);
            int flags0 = c.scenario().flags().size();
            int interval = (Integer) Mod.staticCall("util.AttackCooldown", "shotTicks", 100, false);
            int laps = "again".equals(act) ? 3 : 2;
            WireCapture.start();
            {
                SameTick.Act aa = a;
                st = c.onClient(mc -> SameTick.start(aa, 1, p -> p instanceof ServerboundUseItemPacket && driving, 0, 1));
            }
            SHOTS.clear();
            lastShot = Long.MIN_VALUE / 4;
            boolean move = a == SameTick.Act.MOVE;
            again = "again".equals(act);
            for (int lap = 0; lap < laps; lap++) {
                c.ctx().waitTicks(8);
                c.onClient(mc -> {
                    mc.options.keyUp.setDown(move);
                    driving = true;
                    return null;
                });
                for (int k = 0; k < 40; k++) {
                    if (a == SameTick.Act.TP && k % 3 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                }
                driving = false;
                c.onClient(mc -> {
                    mc.options.keyUp.setDown(false);
                    mc.player.getInventory().setSelectedSlot(0);
                    return null;
                });
                c.ctx().waitTicks(5);
            }
            WireCapture.stop();
            long minGap = Long.MAX_VALUE;
            for (int i = 1; i < SHOTS.size(); i++) {
                long g = SHOTS.get(i) - SHOTS.get(i - 1);
                if (g > 0) {
                    minGap = Math.min(minGap, g);
                }
            }
            c.note(String.format(Locale.ROOT, "%s: %d shot(s) over %d lap(s), interval %d tick(s), closest %s", act, SHOTS.size(),
                    laps, interval, minGap == Long.MAX_VALUE ? "n/a" : minGap + " tick(s)"));
            c.check(interval == 5, "shot interval at the cap is " + interval + ", not 5");
            c.check(SHOTS.size() >= 8, "only " + SHOTS.size() + " shot(s) went - the feature did not act");
            c.check(minGap >= interval, "two shots " + minGap + " tick(s) apart, closer than the computed " + interval);
            if (st != null) {
                SameTick s2 = st;
                st = null;
                SameTick.judge(c, s2, "shortbow shot at the computed interval", a == SameTick.Act.USE || a == SameTick.Act.TP ? SameTick.Expect.ACTED
                        : SameTick.Expect.SHARE);
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged the shots at the computed interval (" + act + ")");
        } finally {
            driving = false;
            again = false;
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                mc.options.keyUp.setDown(false);
                return null;
            });
            c.server().command("clear @p minecraft:diamond_shovel");
            c.server().command("clear @p minecraft:stick");
        }
    }
}
