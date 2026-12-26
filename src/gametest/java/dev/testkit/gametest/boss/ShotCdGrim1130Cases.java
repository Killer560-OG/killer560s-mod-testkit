package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;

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
        if (Mod.isCheat()) {
            s.test("1225-shotcd-samekill", ShotCdGrim1130Cases::sameTickKill);
        } else {
            s.shelved("1225-shotcd-samekill", "the puzzle autos are cheat build only", ShotCdGrim1130Cases::sameTickKill);
        }
    }

    // ---- 1225-shotcd-samekill ----------------------------------------------------------------------------------------

    /** Hypixel's cooldown packet for a Spirit Shortbow at Attack Speed 11. */
    private static final int SERVER_TICKS = 14;
    /** The arrow comes this long after its shot (his recordings: 2 to 5). */
    private static final int ANSWER_TICKS = 3;
    private static boolean killHooked;
    /** Shots still to fire. */
    private static volatile int killShots;
    private static volatile boolean answer;
    private static long serverTook = Long.MIN_VALUE / 4;
    private static int refused;
    private static int arrows;
    private static long arrowDue = -1;
    private static Vec3 arrowDir;

    /**
     * His Higher Blaze of 12-24 and 12-25: the server took every shot, but an arrow that killed its blaze in the tick it
     * appeared was added and removed again before anything looked, so the shot read as refused and the bow slowed from 14 to
     * 19 ticks a shot. The server here takes a shot {@link #SERVER_TICKS} after the last it took and sends that arrow's add
     * and remove together, every other one without a speed. Ten shots must go exactly that far apart, none refused and nothing learned; an eleventh that
     * really makes no arrow must still be learned.
     */
    private static void sameTickKill(Session c) throws Exception {
        try (var off = GrimTickCases.gateOff(c); var ip = GrimTickCases.hypixelIp(c)) {
            c.server().command("item replace entity @a hotbar.0 with minecraft:diamond_shovel[custom_name=\"Precise Spirit Shortbow\"]");
            c.hx().tab(List.of("\u00a7r\u00a7e\u00a7lStats:", "\u00a7r Attack Speed: \u00a7r\u00a7e\u269411"), null, null);
            c.onClient(mc -> {
                killHook();
                mc.player.getInventory().setSelectedSlot(0);
                Mod.setField("util.AttackCooldown", "backoff", 0);
                ((java.util.Collection<?>) Mod.field("util.AttackCooldown", "PENDING")).clear();
                return null;
            });
            c.waitUntil("the bow in hand and Attack Speed 11 read", mc -> mc.player.getMainHandItem().getHoverName().getString().contains("Spirit")
                    && Integer.valueOf(11).equals(Mod.staticCall("util.AttackCooldown", "attackSpeed", mc)), 80);
            int flags0 = c.scenario().flags().size();
            SHOTS.clear();
            lastShot = serverTook = Long.MIN_VALUE / 4;
            refused = arrows = 0;
            arrowDue = -1;
            answer = true;
            WireCapture.start();
            killShots = 10;
            c.waitUntil("ten shots", mc -> killShots == 0, 10 * 25);
            c.ctx().waitTicks(12);
            int learned = c.onClient(mc -> (Integer) Mod.staticCall("util.AttackCooldown", "backoffTicks"));
            List<Long> gaps = new ArrayList<>();
            for (int i = 1; i < SHOTS.size(); i++) {
                gaps.add(SHOTS.get(i) - SHOTS.get(i - 1));
            }
            c.note(SHOTS.size() + " shots, ticks between them " + gaps + ", refused by the server " + refused + ", arrows " + arrows
                    + ", learned +" + learned);
            answer = false;
            killShots = 1;
            c.waitUntil("the shot without an arrow", mc -> killShots == 0, 40);
            c.ctx().waitTicks(20);
            int after = c.onClient(mc -> (Integer) Mod.staticCall("util.AttackCooldown", "backoffTicks"));
            long uses = WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:use_item")).count();
            WireCapture.stop();
            c.note("one shot no arrow answered: learned +" + after + "; uses on the wire " + uses);
            c.check(SHOTS.size() == 11 && uses == 11, "fired " + SHOTS.size() + " shots and sent " + uses + " uses, not 11");
            c.check(arrows == 10 && refused == 0, "the server took " + arrows + " of 10 shots and refused " + refused);
            c.check(gaps.stream().allMatch(g -> g == SERVER_TICKS), "ticks between shots " + gaps + ", not " + SERVER_TICKS + " each");
            c.check(learned == 0, "learned +" + learned + " tick(s) from shots the server took");
            c.check(after == 1, "a shot that made no arrow taught +" + after + " tick(s), not 1");
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged the shots");
        } finally {
            killShots = 0;
            WireCapture.stop();
            c.hx().tabClear();
            c.onClient(mc -> {
                Mod.setField("util.AttackCooldown", "backoff", 0);
                Mod.setField("util.AttackCooldown", "remembered", -1);
                return null;
            });
            c.server().command("clear @p minecraft:diamond_shovel");
        }
    }

    private static void killHook() {
        if (killHooked) {
            return;
        }
        killHooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (mc.player == null || mc.level == null) {
                return;
            }
            long now = (Long) Mod.staticCall("util.ActionGate", "currentTick");
            if (arrowDue == now) {
                Vec3 at = mc.player.getEyePosition().add(arrowDir.scale(3));
                int id = 1_225_000 + arrows++;
                mc.getConnection().handleAddEntity(new ClientboundAddEntityPacket(id, java.util.UUID.randomUUID(), at.x, at.y, at.z,
                        0f, 0f, EntityTypes.ARROW, mc.player.getId(), arrows % 2 == 0 ? arrowDir.scale(3) : Vec3.ZERO, 0d));
                mc.getConnection().handleRemoveEntities(new ClientboundRemoveEntitiesPacket(id));
            }
            if (killShots <= 0 || !(Boolean) Mod.staticCall("util.AttackCooldown", "shotReady", mc, Math.min(now - lastShot, 1000L) * 50L)
                    || !(Boolean) Mod.staticCall("autopuzzles.AutoPuzzleUtil", "useItemRotated", mc, mc.player,
                    (SHOTS.size() % 2 == 0 ? -25f : 25f) + 10f * (SHOTS.size() % 3), 5f)) {
                return;
            }
            Mod.staticCall("util.AttackCooldown", "shotFired", mc);
            SHOTS.add(now);
            lastShot = now;
            if (now - serverTook < SERVER_TICKS) {
                refused++;
            } else if (answer) {
                serverTook = now;
                arrowDue = now + ANSWER_TICKS;
                arrowDir = mc.player.getLookAngle();
            }
            killShots--;
        });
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
