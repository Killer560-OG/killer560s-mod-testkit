package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 0101-hx-shutboom-same-*: Auto Clear's own way out with a Superboom (swap, turn, tap on the cracked bricks) on GrimAC, default
 * and experimental checkouts. Six legs. -idle: nothing of his. -use, -dig, -swap, -click: his right click, left click, scroll or
 * inventory click in the server tick of a tap. -tp: a server teleport he answers in the middle of it. -twice: asked for twice
 * in one tick. -use looks at the floor behind him, with the server's Superboom on: a click with one in hand is refused there
 * as on Hypixel, never placed as a TNT block.
 */
final class HxShutBoom0101Cases {

    private static final String CLEAR = "autoclear.AutoClearFeature";
    private static final String OUT = "autosecret.PocketBreakOut";
    private static final String BOOM = "minecraft:tnt[custom_data={id:\"SUPERBOOM_TNT\"},item_name=\"Superboom TNT\"]";
    private static final int BOOM_SLOT = 2;
    private static final int STICK_SLOT = 4;
    private static final int LEGS = 6;

    private static volatile BlockPos wall = BlockPos.ZERO;
    private static volatile int taps;

    private HxShutBoom0101Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "click", "tp", "twice"}) {
            s.test("0101-hx-shutboom-same-" + a, c -> same(c, a));
        }
    }

    private static boolean tap(Packet<?> p) {
        var pl = Minecraft.getInstance().player;
        if (p instanceof ServerboundPlayerActionPacket d && d.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                && wall.equals(d.getPos()) && pl != null && pl.getInventory().getSelectedSlot() == BOOM_SLOT) {
            taps++;
            return true;
        }
        return false;
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only");
            return;
        }
        if (!Mod.has("autosecret.ShutWay")) {
            c.check(false, "this jar's Auto Clear has no way out of its own");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        SameTick st = null;
        try (Settings set = new Settings(c).with("autoclear.AutoClearConfig", "Enabled", true)) {
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, s == BOOM_SLOT ? BOOM + " 64" : s == 8 ? "minecraft:air" : "minecraft:stick");
            }
            dungeon(c);
            c.server().command("gamemode survival @p");
            if (act == SameTick.Act.USE_CLICK) {
                c.hx().call("dungeon.abilities", "enabled", true);
                c.onClient(mc -> {
                    mc.player.setYRot(180f);
                    mc.player.setXRot(60f);
                    return null;
                });
            }
            Vec3 at = c.onClient(mc -> mc.player.position());
            BlockPos feet = BlockPos.containing(at);
            wall = feet.offset(0, 1, 2);
            BlockPos w = wall;
            st = c.onClient(mc -> SameTick.start(act == null ? SameTick.Act.SWAP : act, act == SameTick.Act.TP
                    || act == SameTick.Act.OPEN_CLICK ? 1 : 2, HxShutBoom0101Cases::tap, STICK_SLOT, STICK_SLOT + 1));
            SameTick his = st;
            his.allow(0);
            int tapped = 0;
            for (int leg = 0; leg < LEGS; leg++) {
                c.server().command(String.format("setblock %d %d %d minecraft:cracked_stone_bricks", w.getX(), w.getY(), w.getZ()));
                c.waitUntil("the cracked bricks are there and he stands", mc -> !mc.level.getBlockState(w).isAir() && mc.player.onGround(), 200);
                c.ctx().waitTicks(40);   // past the Superboom's own cooldown
                c.onClient(mc -> {
                    taps = 0;
                    mc.player.getInventory().setSelectedSlot(STICK_SLOT);
                    Mod.staticCall("autosecret.ShutWay", "reset");
                    for (int i = 0; i < ("twice".equals(a) ? 2 : 1); i++) {
                        Mod.staticCall(OUT, "beginShut", mc.player, way(feet, w));
                    }
                    Mod.setField(CLEAR, "running", true);
                    Mod.setField(CLEAR, "phase", Mod.enumValue(CLEAR + "$Phase", "BREAK_OUT"));
                    if (act != null) {
                        his.allow(3);
                    }
                    return null;
                });
                boolean done = false;
                for (int t = 1; t <= 60 && !done; t++) {
                    if (act == SameTick.Act.TP && t == 2 + leg) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                    done = c.onClient(mc -> taps > 0 && !(Boolean) Mod.staticCall(CLEAR, "breakingOut") || !(Boolean) Mod.staticCall(OUT, "active"));
                }
                int n = taps;
                tapped += n > 0 ? 1 : 0;
                c.note("leg " + (leg + 1) + ": " + n + " tap(s)");
                c.onClient(mc -> {
                    his.allow(0);
                    Mod.staticCall(CLEAR, "stop", "the leg is over");
                    return null;
                });
                c.ctx().waitTicks(8);
            }
            // His inventory click opens a screen, which ends the way out: its taps are then the legs' first ones alone.
            c.check(tapped >= (act == SameTick.Act.OPEN_CLICK ? 1 : LEGS - 1), "a Superboom tap went out in only " + tapped + " of " + LEGS + " legs");
            if (act != null) {
                SameTick.judge(c, st, "shut boom", act == SameTick.Act.TP || act == SameTick.Act.OPEN_CLICK ? SameTick.Expect.ACTED
                        : SameTick.Expect.MET);
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                Mod.staticCall(CLEAR, "stop", "the case is over");
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("gamemode creative @p");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }

    private static Object way(BlockPos feet, BlockPos w) {
        try {
            return Mod.cls("livemap.autoclear.DigOut$Way").getDeclaredConstructors()[0].newInstance(Vec3.atBottomCenterOf(feet), feet.below(),
                    List.of(w), w.offset(0, 0, 4), 0f, 0f);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }
}
