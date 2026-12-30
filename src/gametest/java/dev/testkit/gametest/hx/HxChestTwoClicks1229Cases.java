package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.Locale;

/**
 * acloss-1229: an aura clicks a puzzle's chest and the puzzle clicks it again before the first window is back (Auto Close
 * Chest OFF). Each click's own count then read the two windows as one of his, neither closed, and every warp after waited
 * under it. 1229-chest-twoclicks-blaze / -boulder / -maze: both clicks on the wire under 150 ms, the window shut after.
 */
final class HxChestTwoClicks1229Cases {

    private static final String UTIL = "autopuzzles.AutoPuzzleUtil";
    private static final String CLOSE_CONFIG = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static volatile String puzzle;
    private static volatile String click;
    private static volatile int sent;
    private static volatile BlockPos chest;
    private static boolean hooked;

    private HxChestTwoClicks1229Cases() {
    }

    static void register(Session s) {
        s.test("1229-chest-twoclicks-blaze", c -> run(c, "autopuzzles.AutoBlaze", "secretClickForTest"));
        s.test("1229-chest-twoclicks-boulder", c -> run(c, "autopuzzles.AutoBoulder", "ownClickForTest"));
        s.test("1229-chest-twoclicks-maze", c -> run(c, "autopuzzles.AutoTeleportMaze", "ownClickForTest"));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (puzzle == null || mc.player == null) {
                return;
            }
            // The aura's click first, the puzzle's from the next tick on (each retried while the action gate holds it).
            if (sent == 0 && Boolean.TRUE.equals(Mod.staticCall(UTIL, "chestClickForTest", chest))) {
                sent = 1;
            } else if (sent == 1 && Boolean.TRUE.equals(Mod.staticCall(puzzle, click, chest))) {
                sent = 2;
            }
            Mod.staticCall(puzzle, "closeTickForTest");
        });
    }

    private static void run(Session c, String owner, String method) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        int[] wire = new int[2];
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
        try {
            HxStray1125Cases.area(c);
            HxStray1125Cases.standAt(c, HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA);
            chest = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA - 1).above();
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]",
                    chest.getX(), chest.getY(), chest.getZ()));
            c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chest)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            c.ctx().waitTicks(5);
            c.onClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setEnabled", false); // the window must open
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) {
                        prev.accept(p);
                    }
                    if (p instanceof ServerboundUseItemOnPacket) {
                        wire[0]++;
                    } else if (p instanceof ServerboundContainerClosePacket) {
                        wire[1]++;
                    }
                };
                dev.testkit.harness.Latency.install(150);
                sent = 0;
                click = method;
                puzzle = owner;
                return null;
            });
            boolean opened = false;
            for (int t = 0; t < 60; t++) {
                c.ctx().waitTick();
                opened |= c.onClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu);
            }
            boolean open = c.onClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu);
            c.note("clicks on the wire " + wire[0] + ", closes " + wire[1] + ", window seen " + opened + ", still open " + open);
            c.check(wire[0] == 2 && opened, "the two clicks did not both go out and open a window (nothing tested)");
            c.check(!open, "the chest window stayed open after two of our clicks on one chest");
        } finally {
            puzzle = null;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prev;
                dev.testkit.harness.Latency.remove();
                if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chest.getX(), chest.getY(), chest.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }
}
