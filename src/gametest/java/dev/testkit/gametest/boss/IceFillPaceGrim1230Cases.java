package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * icefill-everytick-1230: SAME-TICK GRIM CASES for the paced hops at Ice Fill Delay 1 (Adaptive off). The mod's own pacing
 * ({@code AutoIceFill.paceForTest}: follow and pace, one call a client tick) runs along a lane of ice; the server answers
 * each hop with a teleport one block on a few ticks late, so hops and teleport accepts are in flight together. His own use,
 * container click, attack, swap or a teleport accept goes into the same ticks ({@link SameTick}). GrimAC must say nothing
 * (default and experimental checks).
 */
final class IceFillPaceGrim1230Cases {

    static final String PREFIX = "1230-same-icefill-pace-";
    private static final String AUTO = "autopuzzles.AutoIceFill";
    private static final String CFG = "autopuzzles.AutoPuzzlesConfig";
    private static final int Y = 150;
    private static final int Z = -640;
    private static final int X0 = -620;
    private static final int TILES = 12;

    private static boolean hooked;
    private static volatile boolean driving;
    private static volatile List<Vec3> lane;
    private static volatile int hops;
    private static volatile Throwable broke;

    private IceFillPaceGrim1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return; // Auto Ice Fill is cheat build only
        }
        for (String act : new String[]{"none", "use", "click", "attack", "swap", "tp"}) {
            s.test(PREFIX + act, c -> run(c, act));
        }
    }

    private static Vec3 point(int i) {
        return new Vec3(X0 + i + 0.5, Y + 1.1, Z + 0.5);
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || broke != null || mc.player == null || mc.player.getInventory().getSelectedSlot() != 0) {
                return; // the auto waits for its Aspect of the Void in hand
            }
            try {
                hops = (Integer) Mod.staticCall(AUTO, "paceForTest", mc, lane);
            } catch (Throwable t) {
                broke = t;
            }
        });
    }

    private static void run(Session c, String act) throws Exception {
        SameTick st = null;
        SameTick.Act a = switch (act) {
            case "use" -> SameTick.Act.USE;
            case "click" -> SameTick.Act.OPEN_CLICK; // his inventory opened, a click, closed
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        Object cfg = Mod.staticCall(CFG, "getInstance");
        boolean adaptive = (Boolean) Mod.call(cfg, "isIceFillAdaptive");
        int delay = (Integer) Mod.call(cfg, "getIceFillDelayTicks");
        try (var off = GrimTickCases.gateOff(c); var ip = GrimTickCases.hypixelIp(c)) {
            Mod.call(cfg, "setIceFillAdaptive", false);
            Mod.call(cfg, "setIceFillDelayTicks", 1);
            for (int i = 0; i < TILES; i++) {
                c.server().command("setblock " + (X0 + i) + " " + Y + " " + Z + " minecraft:ice");
            }
            c.server().command("item replace entity @a hotbar.0 with minecraft:diamond_shovel");
            c.server().command("item replace entity @a hotbar.1 with minecraft:stick");
            c.onClient(mc -> {
                hook();
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            int flags0 = c.scenario().flags().size();
            broke = null;
            int laps = 3;
            int total = 0;
            WireCapture.start();
            if (a != null) {
                SameTick.Act aa = a;
                // His use and attack click hold the hop for their tick, so every other tick: every tick would hold them all.
                int every = aa == SameTick.Act.USE || aa == SameTick.Act.ATTACK ? 2 : 1;
                st = c.onClient(mc -> SameTick.start(aa, every, p -> driving && p instanceof ServerboundUseItemPacket, 0, 1));
                if (aa == SameTick.Act.ATTACK) {
                    st.digAnywhereWhen(() -> driving); // nothing under the crosshair: his click is a swing
                }
            }
            for (int lap = 0; lap < laps; lap++) {
                c.hx().call("dungeon.tp", "x", X0 + 0.5, "y", (double) Y + 1, "z", Z + 0.5, "yaw", -90f, "pitch", 30f);
                c.waitUntil("on the first tile", mc -> Math.abs(mc.player.getX() - (X0 + 0.5)) < 0.01
                        && Math.abs(mc.player.getZ() - (Z + 0.5)) < 0.01, 60);
                c.ctx().waitTicks(8);
                c.waitUntil("shovel in hand", mc -> mc.player.getMainHandItem().getItem()
                        == net.minecraft.world.item.Items.DIAMOND_SHOVEL, 40);
                List<Vec3> points = new ArrayList<>();
                for (int i = 0; i < TILES; i++) {
                    points.add(point(i));
                }
                lane = points;
                hops = 0;
                driving = true;
                int answered = 0;
                int lag = 0;
                for (int k = 0; k < 160 && answered < TILES - 1; k++) {
                    if (a == SameTick.Act.TP && k % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    // The server's answer to the oldest hop, three ticks behind: a teleport one block on.
                    if (hops > answered && (++lag >= 3)) {
                        Vec3 p = point(++answered);
                        c.server().command(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", p.x, (double) Y + 1, p.z));
                    }
                    c.ctx().waitTick();
                }
                c.ctx().waitTicks(5);
                driving = false;
                total += hops;
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(0);
                    return null;
                });
                c.ctx().waitTicks(5);
            }
            c.onClient(mc -> {
                Mod.staticCall(AUTO, "endHopsForTest", mc);
                return null;
            });
            c.ctx().waitTicks(5);
            WireCapture.stop();
            c.check(broke == null, "the paced hop threw: " + broke);
            c.note(String.format(Locale.ROOT, "%s: %d hop(s) over %d lap(s)", act, total, laps));
            c.check(total >= (TILES - 1) * 2, "only " + total + " hop(s) went - the feature did not act");
            if (st != null) {
                SameTick s2 = st;
                st = null;
                // His use and attack click make the hop wait for him (the gate): met, not shared.
                SameTick.judge(c, s2, "auto ice fill paced hop", a == SameTick.Act.USE || a == SameTick.Act.ATTACK
                        ? SameTick.Expect.MET : SameTick.Expect.SHARE);
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged Auto Ice Fill's paced hops (" + act + ")");
        } finally {
            driving = false;
            Mod.call(cfg, "setIceFillAdaptive", adaptive);
            Mod.call(cfg, "setIceFillDelayTicks", delay);
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            for (int i = 0; i < TILES; i++) {
                c.server().command("setblock " + (X0 + i) + " " + Y + " " + Z + " minecraft:stone");
            }
            c.server().command("clear @p minecraft:diamond_shovel");
            c.server().command("clear @p minecraft:stick");
        }
    }
}
