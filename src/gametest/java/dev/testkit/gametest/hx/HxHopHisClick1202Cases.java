package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * HIS CLICK AFTER A HOP (ac-hop-hisclick-rotplace-1202, cheat jar only): the shared hop executor (ClearExecutor, the one Auto
 * Clear and the Interactive Map send their warps through) turns the body to the warp's look for its use and gives it back the
 * next tick, so the server's last heard look is the hop's while his own right click lands the tick after. When that tick's
 * movement packet leaves later than GrimAC's 15 ms lend (a slow tick: the client stalls 40 ms right after his click), the
 * click is judged by the hop's look and draws RotationPlace post-flying. The warp is Dungeons Autopilot's green room warp
 * (the stage of 1126-hx-greenwarp-same-*), a stone wall stands in his view so his click is a block click.
 * <p>
 * Names: 1202-hx-hopclick-use-1, 1202-hx-hopclick-use-2, 1202-hx-hopclick-use-3 (his block click 1, 2, 3 ticks after the
 * warp's use_item), 1202-hx-hopclick-attack-1, 1202-hx-hopclick-swap-1 (his hit round him / hotbar scroll the next tick).
 * Each must land at least 3 warps, put his action on the wire after a warp, and draw no GrimAC flag.
 */
final class HxHopHisClick1202Cases {

    private static final int GAP_MS = 40;
    /** He clicks 10 a second (every 2nd tick) in bursts of {@link #BURST} ticks with as many free: his clicks go first all through a
     *  burst (an unpaired click leaves the hop no tick to turn and go), and the hop must go within {@link #HOP_WITHIN} ticks of the last. */
    private static final int HELD_EVERY = 2;
    private static final int BURST = 12;
    private static final int HOP_WITHIN = 8;

    private HxHopHisClick1202Cases() {
    }

    static void register(Session s) {
        for (int n = 1; n <= 3; n++) {
            int after = n;
            s.test("1202-hx-hopclick-use-" + n, c -> run(c, SameTick.Act.USE_CLICK, after));
        }
        s.test("1202-hx-hopclick-attack-1", c -> run(c, SameTick.Act.ATTACK, 1));
        s.test("1202-hx-hopclick-swap-1", c -> run(c, SameTick.Act.SWAP, 1));
        // The same-tick set with his held block click (every other tick, a slow tick after it): a second hop request, a container
        // click and the server's teleport accept in the click's own tick; and the held write with no movement packet after it.
        s.test("1202-hx-hopclick-held-second", c -> held(c, "second"));
        s.test("1202-hx-hopclick-held-container", c -> held(c, "container"));
        s.test("1202-hx-hopclick-held-tp", c -> held(c, "tp"));
        s.test("1202-hx-hopclick-held-nomove", HxHopHisClick1202Cases::nomove);
    }

    private static void run(Session c, SameTick.Act act, int after) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Dungeons Autopilot is cheat-only");
            return;
        }
        SameTick st = null;
        String wall = null;
        AtomicInteger hops = new AtomicInteger();
        try {
            BlockPos[] ends = HxGreenWarp1126Cases.stage(c, act == SameTick.Act.ATTACK);
            forget(c);
            dev.testkit.harness.GhostSlot.written = 0;
            dev.testkit.harness.GhostSlot.keep = 4; // his stick
            int x = ends[0].getX();
            int z = (ends[0].getZ() + ends[1].getZ()) / 2;
            // His view (yaw 90, level) meets this wall 3 blocks away from both ends: his right click is a block click.
            c.server().command(String.format("fill %d 69 %d %d 72 %d stone", x - 3, z - 9, x - 3, z + 9));
            wall = String.format("fill %d 69 %d %d 72 %d air", x - 3, z - 9, x - 3, z + 9);
            c.waitUntil("the wall on the client", mc -> !mc.level.getBlockState(new BlockPos(x - 3, 70, z)).isAir(), 100);
            int[] since = {-1};
            boolean[] sawUse = {false};
            c.onClient(mc -> {
                blockUses.set(0);
                origTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (origTap != null) origTap.accept(p);
                    if (p instanceof ServerboundUseItemOnPacket) blockUses.incrementAndGet();
                };
                return null;
            });
            st = c.onClient(mc -> SameTick.start(act, Integer.MAX_VALUE, p -> {
                if (p instanceof ServerboundUseItemPacket) {
                    sawUse[0] = true;
                    hops.incrementAndGet();
                }
                return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
            }, 4, 5));
            SameTick st0 = st;
            c.onClient(mc -> {
                st0.forceWhen(() -> {
                    // Asked at each tick's END: 0 on the hop's own tick, so his action goes out at the next START for after = 1.
                    if (sawUse[0]) {
                        sawUse[0] = false;
                        since[0] = 0;
                    } else if (since[0] >= 0) {
                        since[0]++;
                    }
                    return since[0] == after - 1;
                });
                if (act == SameTick.Act.USE_CLICK) st0.gapMs(GAP_MS);
                return null;
            });
            int warps0 = HxGreenWarp1126Cases.warps(c);
            int legs = 0;
            int settled = 0;
            for (int i = 0; i < 240; i++) {
                String r = HxGreenWarp1126Cases.result(c);
                if (!"warping".equals(r) && !"armed".equals(r) && (settled++ > 6 || legs == 0)) {
                    HxGreenWarp1126Cases.go(c, ends[legs % 2]);
                    legs++;
                    settled = 0;
                }
                c.ctx().waitTick();
            }
            int landed = HxGreenWarp1126Cases.warps(c) - warps0;
            c.note(String.format(java.util.Locale.US, "hop + his %s %d tick(s) after: %d leg(s) asked, %d warp(s) landed, %d hop use(s), "
                    + "%d block click(s) of his on the wire", act, after, legs, landed, hops.get(), blockUses.get()));
            c.check(landed >= 3, "only " + landed + " warp(s) landed (nothing tested)");
            if (act == SameTick.Act.USE_CLICK) {
                c.check(blockUses.get() >= 3, "his block click reached the wire only " + blockUses.get() + " time(s) (nothing tested)");
            }
            if (act == SameTick.Act.USE_CLICK) c.check(st.offThread() >= 3, "only " + st.offThread() + " packet(s) from another thread inside his click's stall (nothing tested)");
            SameTick.judge(c, st, "hop " + after + " tick(s) before his action",
                    act == SameTick.Act.SWAP ? SameTick.Expect.NEXT : SameTick.Expect.MET);
            st = null;
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = origTap;
                return null;
            });
            if (wall != null) c.server().command(wall);
            dev.testkit.harness.GhostSlot.keep = -1;
            HxGreenWarp1126Cases.clean(c);
        }
    }

    /** A warp that never landed (origin's flagged clicks set him back) is remembered by the trip cache and refused as a direct trip; every case starts without it. */
    private static void forget(Session c) {
        c.onClient(mc -> {
            Mod.staticCall("livemap.autoclear.TripCache", "clear");
            return null;
        });
    }

    private static final String PILOT = "autosecret.DungeonsAutopilot";
    private static final String GRS = "autosecret.GreenRoomStart";
    private static final String BM = "util.BeforeMove";

    /** What shared a GrimAC tick (a window of packets closed by the movement packet) with his block click. */
    private static final class Tally {
        boolean blk, hop, cont, acc, echoNext, movedSinceEnd;
        int blkWin, withHop, withCont, withAcc, hops, rode; // rode: his clicks made with the warp item

        synchronized int hops() { return hops; }

        synchronized void on(Packet<?> p, net.minecraft.client.Minecraft mc) {
            boolean move = p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
            boolean echo = echoNext && move;
            if (!echo) echoNext = false;
            if (p instanceof net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket) {
                echoNext = true;
                acc = true;
            } else if (p instanceof ServerboundUseItemOnPacket) {
                blk = true;
                if (mc.player != null && mc.player.getInventory().getSelectedSlot() == 2) rode++;
            } else if (p instanceof net.minecraft.network.protocol.game.ServerboundContainerClickPacket) {
                cont = true;
            } else if (p instanceof ServerboundUseItemPacket && mc.player != null
                    && mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                hop = true;
                hops++;
            }
            boolean end = (move && !echo) || (p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket && !movedSinceEnd);
            if (move && !echo) movedSinceEnd = true;
            if (p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) movedSinceEnd = false;
            if (end) {
                if (blk) {
                    blkWin++;
                    withHop += hop ? 1 : 0;
                    withCont += cont ? 1 : 0;
                    withAcc += acc ? 1 : 0;
                }
                blk = hop = cont = acc = false;
            }
        }
    }

    /**
     * His block click every other tick in bursts ({@link #BURST}; the stall after it as in {@link #run}) while the feature hops, with a second action in the
     * click's own tick: "second" asks for another hop, "container" opens his inventory, clicks a slot and closes it,
     * "tp" has the server teleport him every 2nd tick (the accept is the action). The wire tally counts the GrimAC ticks that
     * carried his block click together with the action. A second hop request is held a tick by the mod behind his queued
     * click on purpose, so for it the count is a note; the other two must share at least one tick.
     */
    private static void held(Session c, String kind) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Dungeons Autopilot is cheat-only");
            return;
        }
        SameTick st = null;
        String wall = null;
        Tally t = new Tally();
        AtomicInteger legsA = new AtomicInteger();
        try {
            BlockPos[] ends = HxGreenWarp1126Cases.stage(c, false);
            forget(c);
            dev.testkit.harness.GhostSlot.written = 0;
            dev.testkit.harness.GhostSlot.keep = 4; // his stick
            int x = ends[0].getX();
            int z = (ends[0].getZ() + ends[1].getZ()) / 2;
            c.server().command(String.format("fill %d 69 %d %d 72 %d stone", x - 3, z - 9, x - 3, z + 9));
            wall = String.format("fill %d 69 %d %d 72 %d air", x - 3, z - 9, x - 3, z + 9);
            c.waitUntil("the wall on the client", mc -> !mc.level.getBlockState(new BlockPos(x - 3, 70, z)).isAir(), 100);
            c.onClient(mc -> {
                origTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (origTap != null) origTap.accept(p);
                    t.on(p, mc);
                };
                return null;
            });
            int[] n = {0};
            int[] last = {-1, 0}; // ticks since a burst's last click with a hop held (-1: none), hop uses seen then
            java.util.List<Integer> after = new java.util.concurrent.CopyOnWriteArrayList<>();
            st = c.onClient(mc -> SameTick.start(SameTick.Act.USE_CLICK, Integer.MAX_VALUE, p -> p instanceof ServerboundUseItemPacket
                    || p instanceof ServerboundPlayerInputPacket in && in.input().shift(), 4, 5));
            SameTick st0 = st;
            c.onClient(mc -> {
                st0.gapMs(GAP_MS);
                st0.forceWhen(() -> {
                    int at = n[0]++ % (2 * BURST);
                    if (last[0] >= 0) {
                        last[0]++;
                        if (t.hops() > last[1] || last[0] > 2 * BURST) {
                            after.add(last[0]);
                            last[0] = -1;
                        }
                    }
                    if (at == BURST - HELD_EVERY && Mod.field("livemap.autoclear.ClearExecutor", "pendingInteract") != null) {
                        last[0] = 0;
                        last[1] = t.hops();
                    }
                    if (at >= BURST || at % HELD_EVERY != 0) return false;
                    if (kind.equals("second")) {
                        Mod.staticCall(PILOT, "setOn", false);
                        Mod.staticCall(GRS, "testGoal", ends[(legsA.get() + 1) % 2]);
                        Mod.staticCall(PILOT, "setOn", true);
                    } else if (kind.equals("container") && n[0] % 8 == 1) { // a menu opened every other tick releases the sneak for good: no warp can go
                        dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                        var menu = mc.player.containerMenu;
                        mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 1, 0,
                                net.minecraft.world.inventory.ContainerInput.PICKUP, mc.player);
                        dev.testkit.compat.McCompat.setScreen(mc, null);
                    }
                    return true;
                });
                return null;
            });
            int warps0 = HxGreenWarp1126Cases.warps(c);
            int settled = 0;
            for (int i = 0; i < 240; i++) {
                String r = HxGreenWarp1126Cases.result(c);
                int at = n[0] % (2 * BURST);   // also right before a burst's last click, so that hop has to wait for it
                if (!"warping".equals(r) && !"armed".equals(r) && (settled++ > 6 || legsA.get() == 0 || at >= BURST - 4 && at < BURST - 1)) {
                    HxGreenWarp1126Cases.go(c, ends[legsA.getAndIncrement() % 2]);
                    settled = 0;
                }
                if (kind.equals("tp") && (i + i / (2 * BURST)) % 2 == 1) {   // every 2nd tick, the other parity each burst: both his click ticks and the ones between get an accept
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            int landed = HxGreenWarp1126Cases.warps(c) - warps0;
            int blkWin, withHop, withCont, withAcc, hops;
            synchronized (t) {
                blkWin = t.blkWin;
                withHop = t.withHop;
                withCont = t.withCont;
                withAcc = t.withAcc;
                hops = t.hops;
            }
            c.note(String.format(java.util.Locale.US, "held block click + %s: %d warp(s) landed, %d hop use(s), %d GrimAC tick(s) with "
                    + "his block click, of them %d with a hop use, %d with a container click, %d with a teleport accept (wire tally)",
                    kind, landed, hops, blkWin, withHop, withCont, withAcc));
            c.note("hops held through a burst went this many ticks after it: " + after);
            c.note("warp items the anticheat's resync wrote into his stick's slot (let through): " + dev.testkit.harness.GhostSlot.written);
            c.check(!after.isEmpty(), "no hop was held through a burst of his clicks (nothing tested)");
            c.check(after.stream().allMatch(k -> k <= HOP_WITHIN), "a held hop went later than " + HOP_WITHIN + " ticks after his last click: " + after);
            c.check(t.rode == 0, t.rode + " of his block clicks went with the warp item in hand, not his stick");
            c.check(landed >= 3, "only " + landed + " warp(s) landed (nothing tested)");
            c.check(blkWin >= 5, "his block click shared only " + blkWin + " tick(s) of the wire (nothing tested)");
            if (kind.equals("container")) c.check(withCont >= 3, "only " + withCont + " tick(s) carried his block click and his container click together");
            if (kind.equals("tp")) c.check(withAcc >= 1, "no tick carried his block click and the teleport accept together");
            if (kind.equals("second")) c.check(hops >= 3, "only " + hops + " hop use(s) (nothing tested)");
            c.check(st.offThread() >= 3, "only " + st.offThread() + " packet(s) from another thread inside his click's stall (nothing tested)");
            SameTick.judge(c, st, "held block click + " + kind, SameTick.Expect.MET);
            st = null;
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                dev.testkit.harness.PacketTrace.tap = origTap;
                return null;
            });
            if (wall != null) c.server().command(wall);
            dev.testkit.harness.GhostSlot.keep = -1;
            HxGreenWarp1126Cases.clean(c);
        }
    }

    /**
     * The held write with no movement packet after it: his block click made outside a tick, with the look off the one the server
     * heard, is written unflushed. The tick-end flush must send it (never left stranded, in the order written: its packets are
     * before the next movement packet on the wire), and a connection change must leave nothing held.
     */
    private static void nomove(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Dungeons Autopilot is cheat-only");
            return;
        }
        String wall = null;
        try {
            BlockPos[] ends = HxGreenWarp1126Cases.stage(c, false);
            forget(c);
            dev.testkit.harness.GhostSlot.written = 0;
            dev.testkit.harness.GhostSlot.keep = 4; // his stick
            int x = ends[0].getX();
            int z = (ends[0].getZ() + ends[1].getZ()) / 2;
            c.server().command(String.format("fill %d 69 %d %d 72 %d stone", x - 3, z - 9, x - 3, z + 9));
            wall = String.format("fill %d 69 %d %d 72 %d air", x - 3, z - 9, x - 3, z + 9);
            c.waitUntil("the wall on the client", mc -> !mc.level.getBlockState(new BlockPos(x - 3, 70, z)).isAir(), 100);
            c.ctx().waitTicks(5);
            java.util.List<String> wire = new java.util.ArrayList<>();
            int s0 = c.onClient(mc -> (Integer) Mod.staticCall(BM, "strandedFlushes"));
            Object[] r = c.onClient(mc -> {
                origTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (origTap != null) origTap.accept(p);
                    wire.add(p.type().id().getPath());
                };
                try {
                    mc.player.setXRot(mc.player.getXRot() + 2f); // the look the server heard is no longer his
                    java.lang.reflect.Method pick = net.minecraft.client.Minecraft.class.getDeclaredMethod("pick", float.class);
                    pick.setAccessible(true);
                    pick.invoke(mc, 1.0f);
                    boolean block = mc.hitResult instanceof net.minecraft.world.phys.BlockHitResult bh
                            && bh.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK;
                    java.lang.reflect.Method use = net.minecraft.client.Minecraft.class.getDeclaredMethod("startUseItem");
                    use.setAccessible(true);
                    use.invoke(mc);
                    boolean heldAfter = (Boolean) Mod.staticCall(BM, "holdFlush");
                    boolean flushed = (Boolean) Mod.staticCall(BM, "flushIfOwed", mc); // the tick's END with no movement packet
                    boolean again = (Boolean) Mod.staticCall(BM, "flushIfOwed", mc);
                    return new Object[]{block, heldAfter, flushed, again, new java.util.ArrayList<>(wire)};
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                } finally {
                    dev.testkit.harness.PacketTrace.tap = origTap;
                }
            });
            c.note("held click outside a tick: block under crosshair " + r[0] + ", flush still held after it " + r[1]
                    + ", tick-end flush sent it " + r[2] + ", a second one had nothing owed " + r[3] + ", wire " + r[4]);
            c.check((Boolean) r[0], "his crosshair was not on the wall (nothing tested)");
            c.check(!(Boolean) r[1], "the flush hold outlived his click");
            c.check((Boolean) r[2], "the held write was not flushed at the tick's end with no movement packet");
            c.check(!(Boolean) r[3], "a flush was still owed after the tick-end flush");
            @SuppressWarnings("unchecked")
            java.util.List<String> w = (java.util.List<String>) r[4];
            c.check(w.contains("use_item_on") && (!w.contains("use_item") || w.indexOf("use_item_on") < w.indexOf("use_item")),
                    "his block click did not go before its use on the wire: " + w);
            int s1 = c.onClient(mc -> (Integer) Mod.staticCall(BM, "strandedFlushes"));
            c.check(s1 == s0 + 1, "the stranded-flush count went " + s0 + " -> " + s1);
            // A world change / disconnect: a hold taken and not given back is dropped.
            boolean left = c.onClient(mc -> {
                Mod.staticCall(BM, "clear");
                return (Boolean) Mod.staticCall(BM, "holdFlush");
            });
            c.check(!left, "a flush hold survived the connection reset");
        } finally {
            if (wall != null) c.server().command(wall);
            dev.testkit.harness.GhostSlot.keep = -1;
            HxGreenWarp1126Cases.clean(c);
        }
    }

    /** use_item_on packets sent (his wall clicks; the hop's use is a use_item), counted ahead of SameTick's own tap. */
    private static final AtomicInteger blockUses = new AtomicInteger();
    private static java.util.function.Consumer<Packet<?>> origTap;
}
