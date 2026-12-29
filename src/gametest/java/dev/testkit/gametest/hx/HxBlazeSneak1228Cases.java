package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;

import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Blaze's entry sneak (onetick2-1228): {@code AutoBlaze.entrySneak} is driven at the client
 * tick's START, down and up in turn, while his right click, left click on a zombie, hotbar scroll or teleport accept goes into
 * the ticks. Both the tick the sneak starts and the tick it ends must carry his action on the wire; GrimAC (default and
 * experimental checkouts) must stay silent.
 */
final class HxBlazeSneak1228Cases {

    private static final String BLAZE = "autopuzzles.AutoBlaze";
    private static volatile boolean driving;
    private static volatile int tick;
    private static volatile int span;
    private static boolean hooked;
    /** What the tick hook threw (a jar without the method): a hook that throws takes the whole client down. */
    private static volatile Throwable broke;

    private HxBlazeSneak1228Cases() {
    }

    static void register(Session s) {
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.TP}) {
            s.test("1228-hx-blazesneak-same-" + a.name().toLowerCase(Locale.ROOT), c -> run(c, a));
        }
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null) {
                return;
            }
            // Within the entry's 40 ticks it holds the sneak, past them it lets go.
            try {
                Mod.setField(BLAZE, "ticks", tick++ / span % 2 == 0 ? 1 : 99);
                Mod.setField(BLAZE, "endedSent", false);
                Mod.staticCall(BLAZE, "entrySneak", mc, mc.player, "Lower Blaze");
            } catch (Throwable t) {
                broke = t;
                driving = false;
            }
        });
    }

    private static void run(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        broke = null;
        BlockPos door = null;
        SameTick st = null;
        try (HxKit.Settings on = new HxKit.Settings(c).with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", true)
                .with("autopuzzles.AutoPuzzlesConfig", "EtherwarpReposition", true)) {
            c.server().command("gamemode survival @p");
            door = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            for (boolean start : new boolean[]{true, false}) {
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                c.ctx().waitTicks(5);
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.ATTACK ? 3 : 1,
                        p -> p instanceof ServerboundPlayerInputPacket in && in.input().shift() == start, 4, 5));
                // His click every 3rd tick: every 2nd falls on one half of an odd span only, never on the start.
                // Spans of 3, 4 and 5 ticks, so his action (and the server's teleport) meets each edge at every offset.
                for (int n = 3; n <= 5; n++) {
                    tick = 0;
                    span = n;
                    driving = true;
                    for (int t = 0; t < 8 * n; t++) {
                        if (act == SameTick.Act.TP && t % 3 == 0) {
                            c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        }
                        c.ctx().waitTick();
                    }
                    driving = false;
                }
                c.check(broke == null, "the entry sneak hook threw: " + broke);
                SameTick s2 = st;
                st = null;
                SameTick.judge(c, s2, "blaze entry sneak " + (start ? "start" : "end"), SameTick.Expect.SHARE);
                c.note((start ? "start" : "end") + " ticks shared: " + SameTick.lastBoth());
            }
        } finally {
            driving = false;
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                Mod.staticCall("autopuzzles.AutoReposition", "releaseSneak", mc);
                return null;
            });
            if (door != null) {
                HxAcDoorOnly1115Cases.clean(c, door);
            }
        }
    }
}
