package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Three Grim findings (doorclick-moved-1226), each on the wire.
 * <ul>
 *   <li>1226-hx-doorclick-moved: Auto Secret's wither door right click is held by the action gate after its aim, the
 *       server moves him 3 blocks aside (look kept), the gate lets go: the look the server heard before the click must
 *       meet the door (RotationPlace, experimental).</li>
 *   <li>1226-hx-tpturn-look: a teleport turns him while something holds the look last sent; it is put back and used in
 *       the same tick as the accept, and that tick's movement packet must carry it (BadPacketsJ).</li>
 *   <li>1226-hx-hisuse-leftclick: his left and right click in one tick on a lever with Left Click Opens Secrets on:
 *       two block clicks never in one server tick (MultiPlace, experimental), and none of his is lost.</li>
 * </ul>
 */
final class HxDoorMoved1226Cases {

    private static final String OPENER = "autosecret.WitherDoorOpener";
    private static final int CYCLES = 4;
    private static final int PRESSES = 8;
    private static final float HOLD_YAW = 180f;
    private static final float HOLD_PITCH = 20f;

    /** The put-back and use of 1226-hx-tpturn-look, on while true. */
    private static volatile boolean holding;
    private static volatile int putBacks;
    private static boolean hooked;

    private HxDoorMoved1226Cases() {
    }

    static void register(Session s) {
        s.test("1226-hx-doorclick-moved", HxDoorMoved1226Cases::moved);
        s.test("1226-hx-tpturn-look", HxDoorMoved1226Cases::turned);
        s.test("1226-hx-hisuse-leftclick", HxDoorMoved1226Cases::hisUse);
    }

    private static String describe(Object p) {
        if (p instanceof ServerboundMovePlayerPacket m && m.hasRotation()) {
            return String.format(Locale.ROOT, "%.2f/%.2f", m.getYRot(0f), m.getXRot(0f));
        }
        if (p instanceof ServerboundUseItemPacket u) {
            return String.format(Locale.ROOT, "%.2f/%.2f", angle(u, "yRot", "getYRot"), angle(u, "xRot", "getXRot"));
        }
        return "";
    }

    /** 26.3's packet accessor name, else 26.2's. */
    private static float angle(ServerboundUseItemPacket u, String... names) {
        for (String n : names) {
            try {
                return (Float) ServerboundUseItemPacket.class.getMethod(n).invoke(u);
            } catch (NoSuchMethodException e) {
                // the other name
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        throw new AssertionError("no look accessor on ServerboundUseItemPacket");
    }

    private static List<WireCapture.Sent> play() {
        List<WireCapture.Sent> out = new ArrayList<>();
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (s.phase().equals("play")) out.add(s);
        }
        return out;
    }

    private static String type(WireCapture.Sent s) {
        return s.type().substring(s.type().indexOf(':') + 1);
    }

    private static void moved(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret is cheat-only");
            return;
        }
        BlockPos lock = null;
        try {
            lock = HxAcDoorOnly1115Cases.stage(c, false);
            BlockPos at = lock;
            int struck = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                c.server().command(String.format(Locale.ROOT, "tp @a %.1f 69 %.1f 180 0", at.getX() + 0.5, at.getZ() + 3.5));
                c.waitUntil("in front of the door", mc -> mc.player.onGround()
                        && mc.player.position().distanceTo(new Vec3(at.getX() + 0.5, 69, at.getZ() + 3.5)) < 0.3, 60);
                c.ctx().waitTicks(10);
                c.onClient(mc -> {
                    Mod.setField("util.ActionGate", "settleUntilTick", Long.MAX_VALUE);
                    Mod.staticCall(OPENER, "click", at, false);
                    return null;
                });
                c.ctx().waitTicks(3);
                c.check((Boolean) c.onClient(mc -> Mod.staticCall(OPENER, "isBusy")), "the click was not held after its aim: "
                        + c.onClient(mc -> String.valueOf(Mod.staticCall(OPENER, "lastResult"))));
                double aside = at.getX() + 0.5 + (n % 2 == 0 ? 3 : -3);
                c.server().command(String.format(Locale.ROOT, "tp @a %.1f 69 %.1f", aside, at.getZ() + 3.5));
                c.waitUntil("moved aside", mc -> Math.abs(mc.player.getX() - aside) < 0.3, 60);
                c.onClient(mc -> {
                    WireCapture.describe = HxDoorMoved1226Cases::describe;
                    WireCapture.start();
                    Mod.setField("util.ActionGate", "settleUntilTick", Long.MIN_VALUE);
                    return null;
                });
                c.ctx().waitTicks(15);
                Vec3 eye = c.onClient(mc -> mc.player.getEyePosition());
                c.onClient(mc -> {
                    WireCapture.stop();
                    return null;
                });
                // The look the server holds when the click arrives: the last one a movement packet carried, or the aim's.
                String heard = null;
                boolean used = false;
                for (WireCapture.Sent s : play()) {
                    String t = type(s);
                    if (t.equals("use_item_on")) {
                        used = true;
                        break;
                    }
                    if (t.startsWith("move_player") && !s.text().isEmpty()) heard = s.text();
                }
                c.check(used, "cycle " + n + ": no use_item_on went out after he was moved");
                float[] look = heard != null ? new float[]{Float.parseFloat(heard.split("/")[0]), Float.parseFloat(heard.split("/")[1])}
                        : new float[]{HOLD_YAW, c.onClient(mc -> mc.player.getXRot())};
                Vec3 end = eye.add(Vec3.directionFromRotation(look[1], look[0]).scale(4.5));
                boolean meets = new AABB(at).clip(eye, end).isPresent()
                        || new AABB(at.above()).clip(eye, end).isPresent() || new AABB(at.below()).clip(eye, end).isPresent();
                struck += meets ? 1 : 0;
                per.append(" [").append(heard == null ? "old look" : heard).append(meets ? " meets" : " misses").append(']');
            }
            c.note("door clicks after a move, the server's look on the door in " + struck + " of " + CYCLES + ":" + per);
            c.check(struck == CYCLES, "the click went on a look that misses the door:" + per);
        } finally {
            c.onClient(mc -> {
                WireCapture.stop();
                WireCapture.describe = null;
                Mod.setField("util.ActionGate", "settleUntilTick", Long.MIN_VALUE);
                Mod.staticCall(OPENER, "cancel");
                return null;
            });
            HxAcDoorOnly1115Cases.clean(c, lock);
        }
    }

    private static void turned(Session c) {
        if (!hooked) {
            hooked = true;
            c.onClient(mc -> {
                ClientTickEvents.START_CLIENT_TICK.register(m -> {
                    if (holding && m.player != null && m.gameMode != null && m.player.getYRot() != HOLD_YAW) {
                        m.player.setYRot(HOLD_YAW);
                        m.player.setXRot(HOLD_PITCH);
                        m.gameMode.useItem(m.player, InteractionHand.MAIN_HAND);
                        putBacks++;
                    }
                });
                return null;
            });
        }
        try {
            c.server().command("item replace entity @a hotbar.4 with stick");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                mc.player.setYRot(HOLD_YAW);
                mc.player.setXRot(HOLD_PITCH);
                return null;
            });
            c.ctx().waitTicks(10);
            int good = 0;
            int met = 0;
            StringBuilder per = new StringBuilder();
            String want = String.format(Locale.ROOT, "%.2f/%.2f", HOLD_YAW, HOLD_PITCH);
            for (int n = 0; n < CYCLES; n++) {
                c.onClient(mc -> {
                    holding = true;
                    WireCapture.describe = HxDoorMoved1226Cases::describe;
                    WireCapture.start();
                    return null;
                });
                c.ctx().waitTicks(2);
                c.server().command("execute as @a at @s run tp @s ~ ~ ~ 90 5");
                c.ctx().waitTicks(12);
                c.onClient(mc -> {
                    holding = false;
                    WireCapture.stop();
                    return null;
                });
                boolean accepted = false;
                boolean use = false;
                boolean look = false;
                for (WireCapture.Sent s : play()) {
                    String t = type(s);
                    if (t.equals("accept_teleportation")) {
                        accepted = true;
                    } else if (accepted && t.equals("use_item")) {
                        use = s.text().equals(want);
                    } else if (accepted && t.startsWith("move_player") && s.text().equals(want)) {
                        look = true;
                    } else if (accepted && t.equals("client_tick_end")) {
                        break;
                    }
                }
                met += accepted && use ? 1 : 0;
                good += accepted && use && look ? 1 : 0;
                per.append(" [accept ").append(accepted).append(", use ").append(use).append(", look ").append(look).append(']');
                c.ctx().waitTicks(5);
            }
            c.note("turned back in the accept's tick " + putBacks + " time(s):" + per);
            c.check(met >= CYCLES - 1, "the put-back and use shared the accept's tick only " + met + " time(s):" + per);
            c.check(good == met, "the use went with a look no movement packet of that tick carried:" + per);
        } finally {
            holding = false;
            c.onClient(mc -> {
                WireCapture.stop();
                WireCapture.describe = null;
                return null;
            });
            c.server().command("clear @a stick");
        }
    }

    /** An attack press and a use press queued in one tick, on the lever under his crosshair. */
    private static void hisUse(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("Left Click Opens Secrets is cheat-only");
            return;
        }
        BlockPos lever = new BlockPos(-420, 151, -418);
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings on = new HxKit.Settings(c)
                .with("leftclicksecrets.LeftClickSecretsConfig", "Enabled", true)) {
            c.server().command("setblock -420 151 -418 minecraft:lever[face=floor,facing=south]");
            c.server().command("item replace entity @a hotbar.4 with stick");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
            c.waitUntil("the lever on the client", mc -> mc.level.getBlockState(lever)
                    .is(net.minecraft.world.level.block.Blocks.LEVER) && mc.player.onGround(), 200);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                TriggerTiming.aim(mc, new Vec3(-419.5, 151.15, -417.5));
                return null;
            });
            c.ctx().waitTicks(10);
            long uses = c.onClient(mc -> ((Number) Mod.staticCall("leftclicksecrets.LeftClickSecrets", "uses")).longValue());
            c.onClient(mc -> {
                WireCapture.start();
                return null;
            });
            for (int n = 0; n < PRESSES; n++) {
                c.onClient(mc -> {
                    net.minecraft.client.KeyMapping.click(mc.options.keyAttack.getDefaultKey());
                    net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                    return null;
                });
                c.ctx().waitTicks(5);
            }
            c.onClient(mc -> {
                WireCapture.stop();
                return null;
            });
            long acted = c.onClient(mc -> ((Number) Mod.staticCall("leftclicksecrets.LeftClickSecrets", "uses")).longValue()) - uses;
            int sent = 0;
            int inTick = 0;
            int doubled = 0;
            for (WireCapture.Sent s : play()) {
                String t = type(s);
                if (t.equals("use_item_on")) {
                    sent++;
                    doubled += ++inTick == 2 ? 1 : 0;
                } else if (t.equals("client_tick_end")) {
                    inTick = 0;
                }
            }
            c.note(PRESSES + " attack + use presses: the feature clicked " + acted + " time(s), " + sent
                    + " use_item_on on the wire, " + doubled + " tick(s) with two");
            c.check(acted == PRESSES, "Left Click Opens Secrets acted " + acted + " time(s) of " + PRESSES);
            c.check(sent == 2 * PRESSES, "his right click was lost: " + sent + " block clicks on the wire of " + 2 * PRESSES);
            c.check(doubled == 0, "two block clicks went in one server tick " + doubled + " time(s)");
        } finally {
            c.onClient(mc -> {
                WireCapture.stop();
                return null;
            });
            c.server().command("setblock -420 151 -418 minecraft:air");
            c.server().command("clear @a stick");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        }
    }
}
