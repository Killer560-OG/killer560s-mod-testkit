package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Auto Restart Failed Puzzles with the sack's draft in the main inventory (archslot-1210; killer560 12-10: "make sure if
 * it puts an architects draft into my inventory that it puts the item it moved back into my hotbar", and "it just limbod
 * me because it tried to do it while i was walking"). The restart is started every tick in a room the mod's dispatcher
 * says he is not in, so it also ends as an aborted one ("you left the room"); the draft is a paper that is never used up.
 * <ul>
 *   <li>1210-draftrestart-walk: forward and sprint held throughout. The held item must be back in its slot and the draft
 *       back in slot 20; exactly two inventory clicks, no movement packet with a new position from the first to the last,
 *       and he walks before the first and again after the last with the keys still held.</li>
 *   <li>1210-same-draftgiveback-use / -swap / -attack / -tp: four rounds of pull and give-back with his right click
 *       every tick / hotbar swap right behind the mod's click / attack on a zombie / a server teleport every 5 ticks.
 *       Items back every round, both on the wire, GrimAC silent.</li>
 *   <li>1210-same-draftgiveback-click: the same rounds; right behind every click of the mod's, in that tick, he opens his
 *       inventory, clicks an empty slot and closes it.</li>
 * </ul>
 */
final class HxPuzzleRestart1210Cases {

    private static final String RESTART = "autopuzzles.PuzzleRestart";
    private static final String ROOM = "Tic Tac Toe";
    private static volatile boolean driving;
    private static boolean hooked;
    private static final net.minecraft.resources.Identifier LATE =
            net.minecraft.resources.Identifier.parse("testkit:draftgiveback_late");
    private static volatile boolean clickBehind;
    private static volatile boolean modClicked;
    private static boolean hisClicking;

    private HxPuzzleRestart1210Cases() {
    }

    static void register(Session s) {
        s.test("1210-draftrestart-walk", HxPuzzleRestart1210Cases::walk);
        s.test("1210-same-draftgiveback-use", c -> same(c, SameTick.Act.USE));
        s.test("1210-same-draftgiveback-swap", c -> same(c, SameTick.Act.SWAP));
        s.test("1210-same-draftgiveback-click", HxPuzzleRestart1210Cases::click);
        s.test("1210-same-draftgiveback-attack", c -> same(c, SameTick.Act.ATTACK));
        s.test("1210-same-draftgiveback-tp", c -> same(c, SameTick.Act.TP));
    }

    private static boolean has(Minecraft mc, int slot, Item item) {
        return mc.player.getInventory().getItem(slot).is(item);
    }

    private static void setUp(Session c) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                if (!driving || mc.player == null) {
                    return;
                }
                Mod.staticCall(RESTART, "begin", mc, ROOM);
                Mod.staticCall(RESTART, "tick", mc, ROOM);
                if (has(mc, 4, Items.PAPER) || has(mc, 5, Items.PAPER)) {
                    Mod.staticCall(RESTART, "tick", mc, ROOM);
                }
            });
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
            ClientTickEvents.START_CLIENT_TICK.register(LATE, mc -> {
                if (!clickBehind || !modClicked || mc.player == null) {
                    return;
                }
                modClicked = false;
                hisClicking = true;
                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                mc.gameMode.handleContainerInput(mc.player.containerMenu.containerId, 44, 0,
                        net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                mc.player.closeContainer();
                hisClicking = false;
            });
        }
        c.server().command("gamemode survival @p");
        c.waitUntil("survival on the client", mc -> mc.gameMode.getPlayerMode()
                == net.minecraft.world.level.GameType.SURVIVAL, 100);
        c.onClient(mc -> {
            mc.player.closeContainer();
            return null;
        });
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
    }

    /** A stick in slot 5, a bone in slot 6 (hotbar index 4 and 5), the draft in inventory slot 20. */
    private static void items(Session c) {
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:bone");
        c.hx().give(20, "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]");
        c.waitUntil("the items in place", mc -> has(mc, 4, Items.STICK) && has(mc, 5, Items.BONE)
                && has(mc, 20, Items.PAPER), 100);
    }

    /** One pull and the give-back after it; fails unless the hotbar item came back. */
    private static void round(Session c, int n) {
        c.onClient(mc -> {
            driving = true;
            return null;
        });
        c.waitUntil("round " + n + ": the draft swapped into his hotbar",
                mc -> has(mc, 4, Items.PAPER) || has(mc, 5, Items.PAPER), 80);
        c.ctx().waitTicks(3);
        c.onClient(mc -> {
            driving = false;
            return null;
        });
        try {
            c.waitUntil("restored", mc -> has(mc, 4, Items.STICK) && has(mc, 5, Items.BONE) && has(mc, 20, Items.PAPER), 60);
        } catch (AssertionError e) {
            c.check(false, "round " + n + ": the item the draft pushed out was not put back: " + c.onClient(mc ->
                    "hotbar 5 " + mc.player.getInventory().getItem(4) + ", hotbar 6 " + mc.player.getInventory().getItem(5)
                            + ", slot 20 " + mc.player.getInventory().getItem(20)));
        }
        c.ctx().waitTicks(4);
    }

    private static void cleanUp(Session c) {
        driving = false;
        c.onClient(mc -> {
            Mod.staticCall(RESTART, "cancel");
            mc.player.closeContainer();
            return null;
        });
        c.ctx().waitTicks(5);
        for (int slot : new int[]{4, 5, 20}) {
            c.hx().give(slot, "minecraft:air");
        }
        c.server().command("gamemode creative @p");
    }

    private static void walk(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        // "M" a movement packet with a new position, "C" a container click, in the order they left.
        StringBuilder wire = new StringBuilder();
        double[] last = {Double.NaN, 0, 0};
        Consumer<Packet<?>> before = null;
        boolean tapped = false;
        double[] home = null;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            setUp(c);
            items(c);
            home = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            before = dev.testkit.harness.PacketTrace.tap;
            Consumer<Packet<?>> prev = before;
            tapped = true;
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    synchronized (wire) {
                        if (p instanceof ServerboundContainerClickPacket) {
                            wire.append('C');
                        } else if (p instanceof ServerboundMovePlayerPacket m && m.hasPosition()) {
                            double x = m.getX(0), y = m.getY(0), z = m.getZ(0);
                            if (x != last[0] || y != last[1] || z != last[2]) wire.append('M');
                            last[0] = x;
                            last[1] = y;
                            last[2] = z;
                        }
                    }
                };
                mc.options.keyUp.setDown(true);
                mc.options.keySprint.setDown(true);
                return null;
            });
            c.ctx().waitTicks(15);
            round(c, 1);
            c.ctx().waitTicks(12);
            String seen;
            synchronized (wire) {
                seen = wire.toString();
            }
            c.note("wire (M moved, C inventory click): " + seen);
            int first = seen.indexOf('C'), lastClick = seen.lastIndexOf('C');
            long clicks = seen.chars().filter(ch -> ch == 'C').count();
            c.check(clicks == 2, "want 2 inventory clicks (pull and give-back), saw " + clicks);
            String between = seen.substring(first, lastClick);
            c.check(between.indexOf('M') < 0, "he moved between the first and the last inventory click: " + between);
            c.check(first >= 5, "he was not walking before the first click (" + first + " moves): nothing tested");
            c.check(seen.length() - lastClick - 1 >= 5, "he did not walk on after the last click with the key still held");
        } finally {
            if (tapped) {
                Consumer<Packet<?>> restore = before;
                c.onClient(mc -> {
                    dev.testkit.harness.PacketTrace.tap = restore;
                    mc.options.keyUp.setDown(false);
                    mc.options.keySprint.setDown(false);
                    return null;
                });
            }
            cleanUp(c);
            if (home != null) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f", home[0], home[1], home[2]));
                c.ctx().waitTicks(10);
            }
        }
    }

    private static void click(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        // "F" the mod's click, "P" his, "T" a packet that ends the server's tick.
        StringBuilder wire = new StringBuilder();
        Consumer<Packet<?>> before = null;
        boolean tapped = false;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            setUp(c);
            items(c);
            before = dev.testkit.harness.PacketTrace.tap;
            Consumer<Packet<?>> prev = before;
            tapped = true;
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                modClicked = false;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prev != null) prev.accept(p);
                    synchronized (wire) {
                        if (p instanceof ServerboundContainerClickPacket) {
                            wire.append(hisClicking ? 'P' : 'F');
                            modClicked |= !hisClicking;
                        } else if (p instanceof ServerboundMovePlayerPacket
                                || p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) {
                            wire.append('T');
                        }
                    }
                };
                clickBehind = true;
                return null;
            });
            for (int i = 1; i <= 4; i++) {
                round(c, i);
            }
            String seen;
            synchronized (wire) {
                seen = wire.toString().replaceAll("T+", "T");
            }
            c.note("wire (F mod click, P his, T tick end): " + seen);
            long mod = seen.chars().filter(ch -> ch == 'F').count();
            int shared = seen.split("FP", -1).length - 1;
            c.check(mod == 8 && shared == 8, "want 8 mod clicks, each with his click in its tick: " + mod + " mod, "
                    + shared + " shared");
        } finally {
            clickBehind = false;
            if (tapped) {
                Consumer<Packet<?>> restore = before;
                c.onClient(mc -> {
                    dev.testkit.harness.PacketTrace.tap = restore;
                    return null;
                });
            }
            cleanUp(c);
        }
    }

    private static void same(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        SameTick st = null;
        try (HxKit.Settings set = new HxKit.Settings(c).with("architect.ArchitectDraftConfig", "AutoRestart", true)) {
            setUp(c);
            if (act == SameTick.Act.ATTACK) {
                HxSameTick1105Cases.zombie(c);
            }
            items(c);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
            String tp = String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]);
            boolean behind = act == SameTick.Act.SWAP;
            st = c.onClient(mc -> {
                SameTick s = SameTick.start(act, act == SameTick.Act.ATTACK ? 2 : 1,
                        p -> p instanceof ServerboundContainerClickPacket, 4, 5);
                return behind ? s.behindFeature() : s;
            });
            for (int i = 1; i <= 4; i++) {
                if (act == SameTick.Act.TP) {
                    c.server().command(tp);
                }
                round(c, i);
            }
            SameTick.judge(c, st, "draft give-back", act == SameTick.Act.ATTACK || act == SameTick.Act.TP
                    ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                return null;
            });
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            cleanUp(c);
        }
    }
}
