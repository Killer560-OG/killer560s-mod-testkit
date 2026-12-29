package dev.testkit.gametest.menu;

import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonInfo;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.Consumer;

/**
 * grim-sametick-gaps-1222: his own actions in the server ticks of Bazaar Flip and Slot Binds.
 * <ul>
 *   <li>1222-menu-bzflip-same-*: one whole autopilot round (buy, then sell from /trades) with his click in its menus or a teleport
 *       every three ticks around its clicks, or his hotbar key, right click or left click in the tick of its first command.</li>
 *   <li>1222-menu-slotbinds-same-*: a drag's swap goes out the tick after the key comes up. In that tick: his own click in the
 *       inventory, his close of it (the swap is dropped), a teleport's answer (it waits a tick), and his shift-click on another
 *       bound slot. With the inventory open he has no right click, left click or hotbar key.</li>
 * </ul>
 */
final class SameTickGaps1222Cases {

    private static final String BINDS = "slotbinds.SlotBindsConfig";

    private SameTickGaps1222Cases() {
    }

    static void register(Session s) {
        for (String how : List.of("click", "tp", "swap", "use", "attack")) {
            MenuSuite.test(s, "1222-menu-bzflip-same-" + how, c -> bazaarFlip(c, how));
        }
        for (String how : List.of("click", "close", "tp", "second")) {
            MenuSuite.test(s, "1222-menu-slotbinds-same-" + how, c -> slotBinds(c, how));
        }
    }

    private static void bazaarFlip(Session c, String how) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        try (AutoCloseable w = FlipCroesusCases.flipWorld(c, true, false, 50.0)) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", FlipMarket.withManageOrders(FlipCroesusCases.bazaar(35.0))));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", FlipCroesusCases.trades()));
            int records = BazaarFlipCustomCases.profitCycles(c);
            try (SameTickActs.Round r = SameTickActs.menuRound(c, how)) {
                String refusal = FlipCroesusCases.start(c);
                c.check(refusal == null, "start refused: " + refusal);
                r.until("one Insta Buy bought and sold (a profit record)", mc -> ((List<?>) Mod.staticCall(
                        "bazaarflip.BazaarFlipProfitLog", "cycles", (Object) null)).size() > records
                        || !(Boolean) Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning"), 1200);
                r.judgeMenu("Bazaar Flip, his " + how);
            }
            String stopped = FlipCroesusCases.running(c) ? "" : "; it stopped: " + BazaarFlipCustomCases.stopReason(c);
            FlipCroesusCases.requestStop(c);
            c.check(BazaarFlipCustomCases.profitCycles(c) > records, "no sale logged" + stopped + "; commands " + c.commands()
                    + "; clicks " + FlipCroesusCases.allClicks(c));
            int sold = c.events("sell.sold").stream().mapToInt(e -> e.get("count").getAsInt()).sum();
            c.check(sold == 128, "sold " + sold + " units, want 128");
        }
    }

    private static void slotBinds(Session c, String how) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        Object binds = c.onClient(mc -> Mod.cfg(BINDS));
        Consumer<Packet<?>> tapBefore = c.onClient(mc -> PacketTrace.tap);
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(BINDS, "Enabled", true);
            c.ctx().runOnClient(mc -> Mod.call(binds, "addBind", 10, 37));
            c.hx().give(9, "minecraft:diamond");
            c.hx().give(10, "minecraft:emerald");
            c.waitUntil("a diamond and an emerald in his inventory", mc -> has(mc, 9, Items.DIAMOND) && has(mc, 10, Items.EMERALD), 60);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.waitUntil("the inventory screen", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
            c.ctx().waitTicks(3);
            switch (how) {
                case "click" -> {
                    st = c.onClient(mc -> dragAnd(mc, SameTick.Act.SCREEN_CLICK));
                    c.waitUntil("the diamond on the hotbar", mc -> has(mc, 0, Items.DIAMOND), 20);
                    c.ctx().waitTicks(3);
                    SameTick.judge(c, st, "Slot Binds drag with his click", SameTick.Expect.SHARE);
                }
                case "close" -> {
                    c.onClient(mc -> {
                        drag(mc);
                        return null;
                    });
                    c.waitUntil("the drag to work with the inventory open", mc -> has(mc, 0, Items.DIAMOND), 20);
                    SameTick closing = c.onClient(mc -> dragAnd(mc, SameTick.Act.CLOSE));
                    st = closing;
                    c.ctx().waitTicks(8);
                    c.onClient(mc -> {
                        closing.close();
                        return null;
                    });
                    c.note("Slot Binds drag, then his close " + closing.report());
                    c.check(closing.playerWindows() == 1, "his close never reached the wire: " + closing.report());
                    c.check(closing.featurePackets() == 0, "the swap went out after he closed the inventory: " + closing.report());
                    c.check(c.onClient(mc -> has(mc, 0, Items.DIAMOND)), "the diamond left the hotbar");
                }
                case "tp" -> {
                    boolean[] asked = {false};
                    st = c.onClient(mc -> {
                        PacketTrace.tap = p -> {
                            if (tapBefore != null) {
                                tapBefore.accept(p);
                            }
                            if (!asked[0] && p instanceof ServerboundAcceptTeleportationPacket) {
                                asked[0] = true;
                                drag(mc);
                            }
                        };
                        return SameTick.start(SameTick.Act.TP, Integer.MAX_VALUE, SameTickGaps1222Cases::swap, -1, -1);
                    });
                    c.server().command(SameTickActs.TP_HERE);
                    c.waitUntil("the diamond on the hotbar", mc -> has(mc, 0, Items.DIAMOND), 40);
                    c.ctx().waitTicks(3);
                    SameTick.judge(c, st, "Slot Binds drag at a teleport", SameTick.Expect.APART);
                    int gap = SameTickActs.gap(st);
                    c.check(gap == 1 || gap == 2, "the swap came " + gap + " server tick(s) after the teleport's answer: " + st.report());
                }
                default -> {
                    double[] at = c.onClient(mc -> {
                        Object screen = McCompat.screen(mc);
                        Slot slot = mc.player.containerMenu.slots.get(10);
                        double scale = mc.getWindow().getGuiScale();
                        return new double[]{((Integer) Mod.field(screen, "leftPos") + slot.x + 8) * scale,
                                ((Integer) Mod.field(screen, "topPos") + slot.y + 8) * scale};
                    });
                    c.ctx().getInput().setCursorPos(at[0], at[1]);
                    c.ctx().waitTicks(3);
                    SameTick both = c.onClient(mc -> {
                        SameTick watch = SameTickActs.watch(SameTickGaps1222Cases::swap);
                        drag(mc);
                        long window = mc.getWindow().handle();
                        Mod.call(mc.mouseHandler, "onButton", window, new MouseButtonInfo(McKeys.mouse(0), 1), 1); // 1: Shift held
                        Mod.call(mc.mouseHandler, "onButton", window, new MouseButtonInfo(McKeys.mouse(0), 1), 0);
                        return watch;
                    });
                    st = both;
                    c.waitUntil("both items on the hotbar", mc -> has(mc, 0, Items.DIAMOND) && has(mc, 1, Items.EMERALD), 40);
                    c.ctx().waitTicks(3);
                    c.onClient(mc -> {
                        both.close();
                        return null;
                    });
                    c.note("drag and shift-click: " + both.featurePackets() + " swaps in " + both.featureWindows() + " server tick(s)");
                    c.check(both.featurePackets() == 2 && both.featureWindows() == 1, "want the drag's swap and the shift-click's in one"
                            + " server tick, got " + both.featurePackets() + " in " + both.featureWindows());
                }
            }
            long swaps = c.events("container.click").stream().filter(e -> "SWAP".equals(e.get("input").getAsString())).count();
            c.check(swaps == ("second".equals(how) ? 2 : 1), "the server got " + swaps + " swap(s)");
        } finally {
            SameTick open = st;
            c.ctx().runOnClient(mc -> {
                if (open != null) {
                    open.close();
                }
                PacketTrace.tap = tapBefore;
                Mod.call(binds, "removeBind", 10);
            });
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** The bind key let go over hotbar slot 1 after a drag from inventory slot 9: the swap is queued for the next tick. */
    private static void drag(Minecraft mc) {
        List<Slot> slots = mc.player.containerMenu.slots;
        Mod.staticCall("slotbinds.SlotBindsFeature", "queueDrag", McCompat.screen(mc), slots.get(9), slots.get(36));
    }

    /** The drag and, before the tick it goes out in, one action of his. Client thread. */
    private static SameTick dragAnd(Minecraft mc, SameTick.Act act) {
        SameTick st = SameTick.start(act, 1, SameTickGaps1222Cases::swap, -1, -1);
        st.allow(1);
        drag(mc);
        st.injectNow(mc);
        return st;
    }

    private static boolean swap(Packet<?> p) {
        return p instanceof ServerboundContainerClickPacket k && k.containerInput() == ContainerInput.SWAP;
    }

    private static boolean has(Minecraft mc, int slot, Item item) {
        return mc.player.getInventory().getItem(slot).is(item);
    }
}
