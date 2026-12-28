package dev.testkit.gametest.hx;

import java.util.List;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Hide When Low's wait (ac-hide-low-1129, cheat jar only): {@code HideWhenLow.testHealHere(true)}
 * starts the wait in place as a Healer, so for {@link #TICKS} ticks it holds the sneak, swaps to the wither blade in slot 2,
 * turns the body straight down and casts Wither Impact once a second, and sends Healing Circle (Drop Stack) every 2 s. His
 * own right click, a hit on an interaction entity round him, a hotbar scroll between slots 4 and 5, an inventory click or
 * the server's teleport accept land in the same ticks. Pass: GrimAC (default and experimental checkouts) silent, both on
 * the wire in shared ticks ({@code SameTick.Expect.ACTED}), at least 3 casts and 1 Healing Circle sent.
 * Names: 1129-hx-hidelow-same-idle, 1129-hx-hidelow-same-use, 1129-hx-hidelow-same-attack, 1129-hx-hidelow-same-swap,
 * 1129-hx-hidelow-same-click, 1129-hx-hidelow-same-tp.
 */
final class HxHideLow1129Cases {

    private static final String HIDE = "autosecret.HideWhenLow";
    private static final String BLADE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"}]";
    private static final int TICKS = 240;

    private HxHideLow1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp"}) {
            s.test("1129-hx-hidelow-same-" + a, c -> same(c, a));
        }
        s.test("1224-hx-hidelow-togglesneak", HxHideLow1129Cases::toggleSneak);
    }

    private static void stage(Session c, boolean target) {
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        c.server().command("forceload add " + (x - 8) + " " + (z - 8) + " " + (x + 8) + " " + (z + 8));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 6, z - 6, x + 6, z + 6));
        c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 6, z - 6, x + 6, z + 6));
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z + 0.5, "yaw", 90f, "pitch", 0f);
        c.hx().give(2, BLADE);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.server().command("kill @e[tag=sametick]");
        if (target) {
            c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.2f 66 %.2f "
                    + "{width:12f,height:8f,response:true,Tags:[\"sametick\"]}", x + 0.5, z + 0.5));
        }
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(new BlockPos(x, 68, z)).isAir(), 200);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.waitUntil("standing on the floor", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 69) < 0.01
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
        c.ctx().waitTicks(20);
    }

    private static void clean(Session c) {
        c.onClient(mc -> {
            Mod.staticCall(HIDE, "testHealHere", (Object) null);
            mc.options.keyShift.setDown(false);
            return null;
        });
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("kill @e[tag=sametick]");
        c.server().command("forceload remove all");
        for (int s : new int[]{2, 4, 5}) {
            c.hx().give(s, "minecraft:air");
        }
        hub(c);
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == 2
                || p instanceof ServerboundPlayerInputPacket in && in.input().shift()
                || p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS;
    }

    private static int count(Session c, String what) {
        return c.onClient(mc -> (Integer) Mod.staticCall(HIDE, what));
    }

    /** With Sneak on Toggle the Healer's sneak stays down through the wait and comes up when it ends. */
    private static void toggleSneak(Session c) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Hide When Low is cheat-only (Dungeons Autopilot)");
            return;
        }
        boolean was = c.onClient(mc -> mc.options.toggleCrouch().get());
        int flags0 = c.scenario().flags().size();
        try {
            stage(c, false);
            c.onClient(mc -> {
                mc.options.toggleCrouch().set(true);
                Mod.staticCall(HIDE, "testHealHere", Boolean.TRUE);
                return null;
            });
            c.ctx().waitTicks(5);
            int down = 0;
            for (int i = 0; i < 40; i++) {
                c.ctx().waitTick();
                down += c.onClient(mc -> mc.options.keyShift.isDown()) ? 1 : 0;
            }
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testHealHere", (Object) null);
                return null;
            });
            c.ctx().waitTicks(5);
            boolean after = c.onClient(mc -> mc.options.keyShift.isDown());
            c.note("sneak down on " + down + " of 40 ticks of the wait, " + (after ? "DOWN" : "up") + " after it");
            c.check(down >= 38, "the Healer's sneak was down on only " + down + " of 40 ticks");
            c.check(!after, "sneak is still down after the wait ended");
            List<String> flags = c.scenario().flags();
            c.check(flags.size() == flags0, "GrimAC flagged: " + List.copyOf(flags.subList(flags0, flags.size())));
        } finally {
            c.onClient(mc -> {
                mc.options.toggleCrouch().set(was);
                return null;
            });
            clean(c);
        }
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Hide When Low is cheat-only (Dungeons Autopilot)");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.SCREEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try {
            stage(c, act == SameTick.Act.ATTACK);
            if (act == SameTick.Act.USE_CLICK) {
                // After our first cast the blade stays in hand, so his click is a Wither Impact too. With nothing to stop
                // it each one moves him 10 blocks and our cast waits out a teleport settle that never ends. Walls 5 out
                // keep him on the floor and past his click's reach.
                BlockPos at = c.onClient(mc -> mc.player.blockPosition());
                for (int[] w : new int[][]{{-5, -5, -5, 5}, {5, -5, 5, 5}, {-5, -5, 5, -5}, {-5, 5, 5, 5}}) {
                    c.server().command(String.format("fill %d 69 %d %d 72 %d stone", at.getX() + w[0], at.getZ() + w[1],
                            at.getX() + w[2], at.getZ() + w[3]));
                }
                c.ctx().waitTicks(5);
            }
            int casts0 = count(c, "casts");
            int circles0 = count(c, "circles");
            if (act != null) {
                // His click every 3rd tick for a use or an attack: the wait gives his click its tick (the body goes back to
                // his look, our use waits), and its turn-then-use needs two ticks free of his click, which a click every
                // 2nd tick never leaves; the other acts stay every 2nd tick.
                int every = act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK ? 3 : 2;
                st = c.onClient(mc -> SameTick.start(act, every, HxHideLow1129Cases::feature, 4, 5));
            }
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testHealHere", Boolean.TRUE);
                return null;
            });
            for (int i = 0; i < TICKS; i++) {
                if (act == SameTick.Act.SCREEN_CLICK && i % 30 == 1) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc,
                                new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        return null;
                    });
                } else if (act == SameTick.Act.SCREEN_CLICK && i % 30 == 7) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc, null);
                        return null;
                    });
                }
                if (act == SameTick.Act.TP && i % 4 == 1) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            int casts = count(c, "casts") - casts0;
            int circles = count(c, "circles") - circles0;
            String state = c.onClient(mc -> String.valueOf(Mod.staticCall(HIDE, "state")));
            c.note("hide wait " + a + ": " + casts + " Wither Impact(s), " + circles + " Healing Circle(s), state " + state);
            c.check(casts >= 3, "only " + casts + " Wither Impact(s) in " + TICKS + " ticks (nothing tested)");
            c.check(circles >= 1, "no Healing Circle in " + TICKS + " ticks as Healer");
            if (st != null) {
                SameTick.judge(c, st, "Hide When Low wait", SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            clean(c);
        }
    }
}
