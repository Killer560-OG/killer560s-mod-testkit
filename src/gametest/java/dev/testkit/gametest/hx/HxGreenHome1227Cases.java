package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for the end-of-run trip to the green room (clear-end-greenroom-1227, cheat jar only): the trip
 * Dungeons Autopilot makes when a Solo run has nothing left it can reach (HideWhenLow's, the Interactive Map's warps). The
 * Hx server has no Entrance, so {@code HideWhenLow.testGoHome} sends it to stands 10 blocks apart, back and forth, a new
 * trip each time the last ended. His actions are put into the trips' ticks.
 * <ul>
 *   <li>1227-hx-greenhome-same-&lt;use|attack&gt;: his right click or a hit ends the trip at once ("you clicked"), and his
 *       packet and ours never draw a flag.</li>
 *   <li>1227-hx-greenhome-same-&lt;swap|click|tp|again&gt;: his hotbar scroll, inventory click, the server's teleport accept
 *       or a second start of the trip mid-way; at least 3 warps land.</li>
 * </ul>
 */
final class HxGreenHome1227Cases {

    private static final String HIDE = "autosecret.HideWhenLow";

    private HxGreenHome1227Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "attack", "swap", "click", "tp", "again"}) {
            s.test("1227-hx-greenhome-same-" + a, c -> same(c, a));
        }
    }

    private static void go(Session c, BlockPos goal) {
        c.onClient(mc -> {
            Mod.staticCall(HIDE, "testGoHome", goal);
            return null;
        });
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Dungeons Autopilot is cheat-only");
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
        boolean ends = a.equals("use") || a.equals("attack");
        SameTick st = null;
        LogTap.install();
        try {
            BlockPos[] stands = HxGreenWarp1126Cases.stage(c, act == SameTick.Act.ATTACK);
            int warps0 = HxGreenWarp1126Cases.warps(c);
            long mark = LogTap.mark();
            if (act != null) {
                // A click every 7th tick leaves a trip time to warp between two of them.
                st = c.onClient(mc -> SameTick.start(act, ends ? 7 : 2, HxGreenWarp1126Cases::feature, 4, 5));
            }
            int trips = 0;
            for (int i = 0; i < 240; i++) {
                boolean idle = c.onClient(mc -> "IDLE".equals(String.valueOf(Mod.staticCall(HIDE, "state"))));
                if (a.equals("again") ? i % 3 == 0 : idle && i % 2 == 0) {
                    go(c, stands[trips++ % 2]);
                }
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
            int landed = HxGreenWarp1126Cases.warps(c) - warps0;
            long arrived = LogTap.since(mark).stream().filter(l -> l.contains("end trip is over: arrived")).count();
            long clicked = LogTap.since(mark).stream().filter(l -> l.contains("you clicked")).count();
            c.note("green room trip " + a + ": " + trips + " trip(s), " + landed + " warp(s) landed, " + arrived
                    + " arrived, " + clicked + " ended by his click");
            c.check(landed >= 3 || arrived >= 3, "only " + landed + " warp(s) landed, " + arrived + " arrived (nothing tested)");
            if (ends) {
                c.check(clicked >= 3, "his click ended only " + clicked + " trip(s)");
            }
            if (st != null) {
                SameTick.judge(c, st, "green room trip", SameTick.Expect.ACTED);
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
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testGoHome", (Object) null);
                return null;
            });
            HxGreenWarp1126Cases.clean(c);
        }
    }
}
