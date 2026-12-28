package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for the Quiz answer-spot warp (ac-instaclear-quiz-1129, cheat jar only): when Oruo has not begun
 * 20 ticks after the Autopilot reached the Quiz off its answer spot, {@code AutoSecretFeature.goToQuiz} warps onto the spot
 * through {@code ClearExecutor.etherPathExact(spot, null)} (item swap, sneak, turn, use). The Hx server has no Quiz, so the
 * case calls that same helper toward two floor blocks 10 apart on a flat floor, back and forth, with his actions in the
 * warp's ticks. GrimAC (default and experimental checkouts) must stay silent, and the warp's use_item must go out (the wire)
 * and land (the server's etherwarp count).
 * <ul>
 *   <li>1129-hx-quizwarp-same-use: his real right click (SameTick USE_CLICK) in the warp's ticks; none of his goes with
 *       the AOTV in hand (etherpath-click-1129).</li>
 *   <li>1129-hx-quizwarp-same-swap: his hotbar scroll in the warp's ticks.</li>
 *   <li>1129-hx-quizwarp-same-again: the warp asked twice in one tick (the retry landing on a warp already going).</li>
 *   <li>1227-hx-quizleave-plain, -use, -swap: he leaves on the press itself: Auto Quiz's own press on a button beside the spot
 *       and the warp to the other spot asked in the same tick, alone and with his click or scroll in those ticks.</li>
 * </ul>
 * Names: 1129-hx-quizwarp-same-use, 1129-hx-quizwarp-same-swap, 1129-hx-quizwarp-same-again.
 */
final class HxQuizWarp1129Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    /** use_item packets sent with the AOTV in hand, from the wire tap. */
    private static volatile int aotvUses;
    /** Of those, the ones on his level look (the warp's hops look down onto the floor): his click rode the warp item. */
    private static volatile int aotvLevelUses;
    private static java.util.function.Consumer<Packet<?>> prevTap;

    private HxQuizWarp1129Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "swap", "again"}) {
            s.test("1129-hx-quizwarp-same-" + a, c -> same(c, a));
        }
        s.test("1227-hx-quizleave-plain", c -> leave(c, null));
        s.test("1227-hx-quizleave-use", c -> leave(c, SameTick.Act.USE_CLICK));
        s.test("1227-hx-quizleave-swap", c -> leave(c, SameTick.Act.SWAP));
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the Dungeons Autopilot is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "swap" -> SameTick.Act.SWAP;
            default -> null;
        };
        SameTick st = null;
        try {
            BlockPos[] ends = stage(c);
            int warps0 = warps(c);
            c.onClient(mc -> {
                aotvUses = 0;
                aotvLevelUses = 0;
                prevTap = dev.testkit.harness.PacketTrace.tap;
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (prevTap != null) prevTap.accept(p);
                    if (p instanceof ServerboundUseItemPacket u && mc.player != null
                            && mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        aotvUses++;
                        if (dev.testkit.compat.McPackets.useItemXRot(u) == 0f) {
                            aotvLevelUses++;
                        }
                    }
                };
                return null;
            });
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, 2, HxQuizWarp1129Cases::feature, 4, 5));
            }
            int legs = 0;
            int idle = 0;
            for (int i = 0; i < 240; i++) {
                boolean busy = c.onClient(mc -> (Boolean) Mod.staticCall(CE, "isBusy"));
                if (!busy && (idle++ > 6 || legs == 0)) {
                    BlockPos goal = ends[legs % 2];
                    boolean twice = a.equals("again");
                    c.onClient(mc -> {
                        Mod.staticCall(CE, "setExternalOwner", true);
                        Mod.staticCall(CE, "etherPathExact", goal, null);
                        if (twice) {
                            Mod.staticCall(CE, "etherPathExact", goal, null);
                        }
                        return null;
                    });
                    legs++;
                    idle = 0;
                }
                c.ctx().waitTick();
            }
            int landed = warps(c) - warps0;
            int uses = aotvUses;
            c.note(String.format(java.util.Locale.US, "quiz warp %s: %d leg(s) asked, %d AOTV use_item(s) on the wire, %d warp(s)"
                    + " landed on the server, %d on his level look", a, legs, uses, landed, aotvLevelUses));
            c.check(uses >= 3, "only " + uses + " AOTV use_item(s) went out (nothing tested)");
            c.check(landed >= 3, "only " + landed + " warp(s) landed on the server");
            // His clicks never ride the warp item (etherpath-click-1129: on fe2b96797 115 AOTV uses went for 12 legs and
            // 27 warps landed, his right clicks as Instant Transmissions with the AOTV left in hand).
            c.check(aotvLevelUses == 0, aotvLevelUses + " use(s) went with the AOTV in hand on his level look (his click"
                    + " rode the warp item)");
            c.check(landed <= legs + 1, landed + " warps landed for " + legs + " leg(s) (his clicks warped him)");
            if (st != null) {
                SameTick.judge(c, st, "quiz warp", SameTick.Expect.ACTED);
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
                dev.testkit.harness.PacketTrace.tap = prevTap;
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s : new int[]{2, 4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }

    /** The next press and the spot it leaves for, taken at a client tick's START (where Auto Quiz runs) until the press goes. */
    private static volatile BlockPos leaveButton;
    private static volatile BlockPos leaveGoal;
    private static volatile int pressed;
    /** Tick ends on the wire so far: what the server counts the gap by (a hop goes at a tick's START, before our own hook there). */
    private static volatile int tickEnds;
    private static volatile int pressedAt = -1;
    /** Tick ends from each press to the first AOTV use after it. */
    private static final java.util.List<Integer> GAPS = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    private static boolean hooked;

    private static void leave(Session c, SameTick.Act act) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the Dungeons Autopilot is cheat-only");
            return;
        }
        if (!hooked) {
            hooked = true;
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                if (leaveButton != null && mc.player != null
                        && (Boolean) Mod.staticCall("autopuzzles.AutoPuzzlesFeature", "quizPressForTest", leaveButton)) {
                    leaveButton = null;
                    pressed++;
                    pressedAt = tickEnds;
                    Mod.staticCall(CE, "setExternalOwner", true);
                    Mod.staticCall(CE, "etherPathExact", leaveGoal, null);
                }
            });
        }
        SameTick st = null;
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        try {
            BlockPos[] ends = stage(c);
            for (BlockPos e : ends) {
                c.server().command(String.format("setblock %d 70 %d stone", e.getX() + 2, e.getZ()));
                c.server().command(String.format("setblock %d 70 %d stone_button[face=wall,facing=west]", e.getX() + 1, e.getZ()));
            }
            c.waitUntil("the buttons on the client", mc -> mc.level.getBlockState(ends[0].offset(1, 2, 0)).getBlock()
                    instanceof net.minecraft.world.level.block.ButtonBlock && mc.level.getBlockState(ends[1].offset(1, 2, 0)).getBlock()
                    instanceof net.minecraft.world.level.block.ButtonBlock, 100);
            int warps0 = warps(c);
            long since = c.hx().head();
            c.onClient(mc -> {
                pressed = 0;
                pressedAt = -1;
                GAPS.clear();
                dev.testkit.harness.PacketTrace.tap = p -> {
                    if (before != null) before.accept(p);
                    if (p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) tickEnds++;
                    if (p instanceof ServerboundUseItemPacket && pressedAt >= 0 && mc.player != null
                            && mc.player.getMainHandItem().is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                        GAPS.add(tickEnds - pressedAt);
                        pressedAt = -1;
                    }
                };
                return null;
            });
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, 2, HxQuizWarp1129Cases::feature, 4, 5));
            }
            int idle = 0;
            for (int i = 0; i < 300; i++) {
                boolean busy = leaveButton != null || c.onClient(mc -> (Boolean) Mod.staticCall(CE, "isBusy"));
                if (!busy && idle++ > 6) {
                    boolean south = c.onClient(mc -> mc.player.getZ() > ends[1].getZ() + 5);   // at ends[0]
                    BlockPos goal = ends[south ? 1 : 0];
                    BlockPos btn = ends[south ? 0 : 1].offset(1, 2, 0);
                    c.onClient(mc -> {
                        leaveGoal = goal;
                        leaveButton = btn;
                        return null;
                    });
                    idle = 0;
                }
                c.ctx().waitTick();
            }
            leaveButton = null;
            c.ctx().waitTicks(3);
            int landed = warps(c) - warps0;
            int served = c.hx().events(since, "use_block").size();
            c.note("quiz leave: " + pressed + " press(es), server use_block " + served + ", " + landed
                    + " warp(s) landed, tick ends from press to warp " + GAPS);
            c.check(pressed >= 5 && served >= 5 && landed >= 5, pressed + " press(es), " + served + " on the server, " + landed
                    + " warp(s) landed: want 5 of each");
            c.check(GAPS.stream().filter(g -> g <= 4).count() * 2 >= GAPS.size() && GAPS.stream().allMatch(g -> g >= 2),
                    "the warp did not follow the press in 2 to 4 ticks: " + GAPS);
            if (st != null) {
                SameTick.judge(c, st, "quiz leave", SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            leaveButton = null;
            SameTick st2 = st;
            c.onClient(mc -> {
                if (st2 != null) {
                    st2.close();
                }
                dev.testkit.harness.PacketTrace.tap = before;
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s : new int[]{2, 4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }

    /** The floor (as HxGreenWarp1126Cases); returns the two answer-spot floor blocks 10 apart. */
    private static BlockPos[] stage(Session c) {
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
        c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", x + 0.5, "y", 69.0, "z", z - 4.5, "yaw", 90f, "pitch", 0f);
        c.hx().give(2, AOTV);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(new BlockPos(x, 68, z + 5)).isAir(), 200);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.waitUntil("standing on the floor", mc -> mc.player.onGround() && Math.abs(mc.player.getY() - 69) < 0.01
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
        c.ctx().waitTicks(20);
        return new BlockPos[]{new BlockPos(x, 68, z + 5), new BlockPos(x, 68, z - 5)};
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }
}
