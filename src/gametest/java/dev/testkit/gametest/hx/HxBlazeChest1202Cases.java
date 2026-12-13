package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * blazechest-1202: Auto Blaze's secret chest click with Auto Close Chest OFF leaves the chest window on screen; the window
 * released the sneak and every etherwarp after it waited on a sneak the server never heard. The mod closes that window
 * itself (AutoBlaze.closeSecretWindow, the container close packet is the feature's packet here), and these cases run the
 * mod's own click and close ({@code AutoBlaze.secretClickForTest}, ticked at START where the autos run) with his action in
 * the close's tick, GrimAC (default and experimental) silent, then send an etherwarp through the map's executor that must land.
 * <ul>
 *   <li>1202-same-blazechest-use / -swap / -click / -attack / -tp: his right click, scroll 4-5, container click on the chest
 *       window, left click on an entity, teleport accept, in every tick. A server tick must carry the close AND his packet.
 *       tp repeats the click until one close shares a tick with an accept: the accepts arrive as the server's teleports do,
 *       and the server drops a chest click while a teleport is unanswered.</li>
 *   <li>1202-same-blazechest-twice: a second Blaze chest click from the very tick the close goes out (the action gate
 *       holds it a tick): it goes out after the close and its window is shut too.</li>
 *   <li>1202-blazechest-his-window: a chest window he opens himself a second after the click is never closed by the mod.</li>
 * </ul>
 * Each ends with the etherwarp from the spot: it must be sent and land on its block (the symptom: "the sneak never reached
 * the server"). Cheat jar only.
 */
final class HxBlazeChest1202Cases {

    private static final String BLAZE = "autopuzzles.AutoBlaze";
    private static final String CLOSE_CONFIG = "com.killer560.hub.autoclosechest.AutoCloseChestConfig";
    private static volatile boolean driving;
    private static volatile boolean again;
    private static volatile boolean tpAct;
    private static volatile boolean sawOpen;
    /** CLICK / ATTACK: his action, injected in the START tick the window is open in, ahead of the mod's close. */
    private static volatile SameTick his;
    private static volatile boolean forceHis;
    private static volatile int tpLeft;
    private static volatile Session tpSession;
    /** ATTACK: ticks left that carry his left click (vanilla drops it in the tick a screen closes, so it lands in the next one). */
    private static volatile int attackTail;
    private static volatile boolean tailDone;
    private static volatile boolean attacking;
    private static volatile int hisDelay = -1;
    /** The mod's secret click is retried every tick until it goes out (the first try may only turn the body, as in the real flow). */
    private static volatile boolean pendingClick;
    private static volatile int hisAfter = -1;
    private static volatile BlockPos hisPos;
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
    private static volatile int tickNo;
    private static boolean hooked;
    private static volatile BlockPos chestPos;
    private static final java.util.List<int[]> WIRE = java.util.Collections.synchronizedList(new java.util.ArrayList<>());

    private HxBlazeChest1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-same-blazechest-use", c -> same(c, SameTick.Act.USE, false));
        s.test("1202-same-blazechest-swap", c -> same(c, SameTick.Act.SWAP, false));
        s.test("1202-same-blazechest-click", c -> same(c, SameTick.Act.CLICK, false));
        s.test("1202-same-blazechest-attack", c -> same(c, SameTick.Act.ATTACK, false));
        s.test("1202-same-blazechest-tp", c -> same(c, SameTick.Act.TP, false));
        s.test("1202-same-blazechest-twice", c -> same(c, null, true));
        s.test("1202-blazechest-his-window", HxBlazeChest1202Cases::hisWindow);
        s.test("1202-blazechest-his-same", c -> hisChest(c, 0, false));
        s.test("1202-blazechest-his-after1", c -> hisChest(c, 1, false));
        s.test("1202-blazechest-his-after3", c -> hisChest(c, 3, false));
        s.test("1202-blazechest-his-after5", c -> hisChest(c, 5, false));
        s.test("1202-blazechest-his-locked", c -> hisChest(c, 2, true));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        Identifier early = Identifier.parse("testkit:blazechest_early");
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(early, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(early, mc -> {
            tickNo++;
            if (!driving || mc.player == null) {
                return;
            }
            SameTick h = his;
            if (windowOpen(mc)) {
                sawOpen = true;
                if (h != null && attackTail == 0 && !tailDone) {
                    attackTail = attacking ? 3 : 1;
                    tailDone = true;
                }
            }
            if (h != null && attackTail > 0) {
                attackTail--;
                forceHis = true;
                h.injectNow(mc); // his click comes before the autos run: the mod's close then goes out in his tick (an attack: vanilla drops it there, so it goes in the next two)
                forceHis = false;
            }
        });
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (driving && mc.player != null) {
                if (pendingClick && hisAfter == 0) {
                    hisAfter = -2;
                    hisClick(mc); // his right click is queued before the autos run, as his key press is: the gate holds the mod's click back
                }
                if (pendingClick && Boolean.TRUE.equals(Mod.staticCall(BLAZE, "secretClickForTest", chestPos))) {
                    pendingClick = false;
                    if (hisAfter > 0) {
                        hisDelay = hisAfter;
                    }
                }
                if (tpAct && !pendingClick && tpLeft > 0 && tpSession != null) {
                    tpLeft--; // from the tick the click went out, one a tick: his teleport accept lands in the close's tick
                    tpSession.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                Mod.staticCall(BLAZE, "closeTickForTest");
                if (hisDelay == 0) {
                    hisClick(mc);
                }
                if (hisDelay > 0) {
                    hisDelay--;
                }
                if (again && sawOpen && !windowOpen(mc)) { // closed this tick: the second Blaze chest click, retried while the gate holds it
                    again = !Boolean.TRUE.equals(Mod.staticCall(BLAZE, "secretClickForTest", chestPos));
                }
            }
        });
    }

    /** His own right click on his own chest, as the player makes it. */
    private static void hisClick(net.minecraft.client.Minecraft mc) {
        hisDelay = -1;
        net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
    }

    private static boolean windowOpen(net.minecraft.client.Minecraft mc) {
        return mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu;
    }

    private static void tap(Session c) {
        WIRE.clear();
        c.onClient(mc -> {
            java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
            prevTap = prev;
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (prev != null) {
                    prev.accept(p);
                }
                int kind = p instanceof ServerboundContainerClosePacket ? 1 : p instanceof ServerboundUseItemOnPacket ? 2 : 0;
                if (kind != 0) {
                    WIRE.add(new int[]{kind, tickNo});
                }
            };
            return null;
        });
    }

    /** Two chest clicks and two closes on the wire, the second click no earlier than the first close. */
    private static boolean secondClickAndClose() {
        synchronized (WIRE) {
            List<Integer> clicks = WIRE.stream().filter(w -> w[0] == 2).map(w -> w[1]).toList();
            List<Integer> closes = WIRE.stream().filter(w -> w[0] == 1).map(w -> w[1]).toList();
            return clicks.size() == 2 && closes.size() == 2 && clicks.get(1) >= closes.get(0);
        }
    }

    private static void setup(Session c, boolean sticks) {
        HxStray1125Cases.area(c);
        HxStray1125Cases.standAt(c, HxStray1125Cases.XA, HxStray1125Cases.Y, HxStray1125Cases.ZA);
        if (sticks) {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
        }
        c.onClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CLOSE_CONFIG), "setEnabled", false); // the window must open
            return null;
        });
        c.ctx().getInput().releaseKey(o -> o.keyShift); // a sneaking click with an item in hand never opens a chest
        chestPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA - 1).above();
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]",
                chestPos.getX(), chestPos.getY(), chestPos.getZ()));
        c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chestPos)
                .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
    }

    /** The mod's secret click on the chest, then up to 60 ticks of its close; true when the window opened and shut again. */
    private static boolean clickAndClose(Session c, boolean[] opened) {
        pendingClick = true;
        driving = true;
        for (int t = 0; t < 60; t++) {
            c.ctx().waitTick();
            boolean open = c.onClient(HxBlazeChest1202Cases::windowOpen);
            opened[0] |= open | sawOpen;
            if (opened[0] && !open && !again && !(tpAct && tpLeft > 0)) {
                break;
            }
        }
        c.ctx().waitTicks(3);
        return opened[0] && !c.onClient(HxBlazeChest1202Cases::windowOpen);
    }

    /** The etherwarp the window used to block: sent through the map's executor from the spot, it must land on its block. */
    private static void warpLands(Session c) {
        driving = false;
        int warps0 = HxStray1125Cases.warps(c);
        BlockPos block = HxStray1125Cases.floor(HxStray1125Cases.XA + 8, HxStray1125Cases.ZA);
        c.hx().give(2, "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,tuned_transmission:4},unbreakable={}]");
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(2);
            return null;
        });
        c.ctx().getInput().holdKey(o -> o.keyShift);
        c.ctx().waitTicks(3);
        c.onClient(mc -> {
            HxStray1125Cases.run(mc, HxStray1125Cases.nodes(mc.player.position(), block));
            return null;
        });
        for (int i = 0; i < 80 && HxStray1125Cases.warps(c) == warps0; i++) {
            c.ctx().waitTick();
        }
        c.ctx().waitTicks(10);
        Vec3 end = c.onClient(mc -> mc.player.position());
        int sent = HxStray1125Cases.warps(c) - warps0;
        c.note(String.format(Locale.ROOT, "etherwarp after the chest: %d server warp(s), ended %.2f,%.2f", sent, end.x, end.z));
        c.check(sent >= 1, "no etherwarp reached the server after the secret chest (the sneak was never heard)");
        c.check(Math.abs(end.x - (block.getX() + 0.5)) < 0.1 && Math.abs(end.z - (block.getZ() + 0.5)) < 0.1,
                "the etherwarp after the secret chest did not land on its block");
    }

    private static final int TP_TRIALS = 15;

    private static void same(Session c, SameTick.Act act, boolean twice) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        SameTick st = null;
        tpAct = act == SameTick.Act.TP;
        sawOpen = false;
        tpSession = c;
        tpLeft = 40;
        attackTail = 0;
        tailDone = false;
        attacking = act == SameTick.Act.ATTACK;
        try {
            setup(c, true);
            if (act == SameTick.Act.ATTACK) {
                // a big interaction entity around him, so his left click has a target whatever look he has
                c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %.2f %.2f "
                        + "{width:6f,height:6f,response:true,Tags:[\"sametick\"]}", HxStray1125Cases.XA, HxStray1125Cases.Y - 2,
                        HxStray1125Cases.ZA));
            }
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.ctx().waitTicks(3);
            tap(c);
            if (act != null) {
                boolean now = act == SameTick.Act.CLICK || act == SameTick.Act.ATTACK; // his action only in the tick the window is open: one every tick holds the mod's click back at the gate
                st = c.onClient(mc -> SameTick.start(act, now ? Integer.MAX_VALUE : 1,
                        p -> p instanceof ServerboundContainerClosePacket, 4, 5).forceWhen(() -> forceHis));
                if (now) {
                    his = st;
                }
            }
            // TP: which tick an accept lands in is the server's timing, so the click is repeated until one close shares its tick
            int trials = tpAct ? TP_TRIALS : 1;
            boolean anyOpened = false;
            for (int trial = 0; trial < trials; trial++) {
                boolean[] opened = {false};
                sawOpen = false;
                tpLeft = 40;
                again = twice;
                boolean closed = clickAndClose(c, opened);
                again = false;
                anyOpened |= opened[0];
                // TP: a click that reaches the server while a teleport is unanswered is dropped, so no window then
                c.check(!opened[0] || closed, "trial " + trial + ": the secret chest's window is still open");
                c.ctx().waitTicks(20); // the lid shuts before the next click
                if (tpAct && st.both() > 0) {
                    break;
                }
            }
            c.check(anyOpened, "the chest window never opened (nothing tested)");
            if (twice) {
                c.check(secondClickAndClose(), "the second chest click did not go out after the first close, or its window was not shut");
            }
            if (st != null) {
                boolean atk = act == SameTick.Act.ATTACK;
                SameTick.judge(c, st, "blaze chest close", atk ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                if (atk) {
                    c.check(st.playerWithinTwoAfterFeature() > 0, "his left click never went out in the two ticks after the close");
                }
                st.close();
                st = null;
            }
            if (act == SameTick.Act.TP) {
                c.server().command("execute as @a at @s run tp @s ~ ~ ~");
            }
            warpLands(c);
        } finally {
            driving = false;
            pendingClick = false;
            his = null;
            again = false;
            tpAct = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                if (s2 != null) {
                    s2.close();
                }
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /** A chest window he opens himself a second after the click (the chest's window already closed by the mod) stays open. */
    private static void hisWindow(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        try {
            setup(c, false);
            c.onClient(mc -> {
                mc.player.setYRot(0f);
                return null;
            });
            boolean[] opened = {false};
            boolean closed = clickAndClose(c, opened);
            c.check(opened[0] && closed, "the secret chest's window did not open and close (nothing tested)");
            // his own chest, opened by his own use (as a player does) after the mark was spent
            c.onClient(mc -> {
                mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                        new net.minecraft.world.phys.BlockHitResult(Vec3.atCenterOf(chestPos), net.minecraft.core.Direction.UP,
                                chestPos, false));
                return null;
            });
            c.ctx().waitTicks(20);
            c.check(c.onClient(HxBlazeChest1202Cases::windowOpen),
                    "the mod closed a chest window he opened himself");
        } finally {
            driving = false;
            pendingClick = false;
            c.onClient(mc -> {
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air",
                    chestPos.getX(), chestPos.getY(), chestPos.getZ()));
            HxStray1125Cases.cleanup(c);
        }
    }

    /**
     * His own chest, opened {@code after} ticks after the mod's secret click (0: in the same tick), with 150 ms of latency so
     * both answers come after both clicks, or, {@code locked}, with the puzzle chest blocked (its window never comes). The
     * mod must send no close at all: a window is on screen 20 ticks later and the wire holds no close packet.
     */
    private static void hisChest(Session c, int after, boolean locked) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        try {
            setup(c, false);
            hisPos = HxStray1125Cases.floor(HxStray1125Cases.XA + 2, HxStray1125Cases.ZA + 2).above();
            c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=north]",
                    hisPos.getX(), hisPos.getY(), hisPos.getZ()));
            if (locked) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:stone",
                        chestPos.getX(), chestPos.getY() + 1, chestPos.getZ()));
            }
            c.waitUntil("his chest on the client", mc -> mc.level.getBlockState(hisPos)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            c.onClient(mc -> {
                mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, Vec3.atCenterOf(hisPos));
                return null;
            });
            c.ctx().waitTicks(5); // he is already facing his chest, as a player is when he clicks it
            tap(c);
            c.onClient(mc -> {
                dev.testkit.harness.Latency.install(150);
                hisAfter = after;
                pendingClick = true;
                driving = true;
                return null;
            });
            c.ctx().waitTicks(40);
            boolean open = c.onClient(HxBlazeChest1202Cases::windowOpen);
            int closes;
            synchronized (WIRE) {
                closes = (int) WIRE.stream().filter(a -> a[0] == 1).count();
            }
            c.note("after " + after + " tick(s), locked " + locked + ": window open " + open + ", close packets " + closes);
            c.check(open, "no chest window is on screen: the mod closed the one he opened (or none ever opened)");
            c.check(closes == 0, "the mod sent " + closes + " container close(s) with a chest of his in play");
        } finally {
            driving = false;
            pendingClick = false;
            pendingClick = false;
            hisAfter = -1;
            hisDelay = -1;
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = prevTap;
                dev.testkit.harness.Latency.remove();
                if (mc.player != null && windowOpen(mc)) {
                    mc.player.closeContainer();
                }
                return null;
            });
            for (BlockPos b : new BlockPos[]{chestPos, chestPos.above(), hisPos}) {
                c.server().command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:air", b.getX(), b.getY(), b.getZ()));
            }
            HxStray1125Cases.cleanup(c);
        }
    }
}
