package dev.testkit.gametest.hx;

import dev.testkit.compat.McPackets;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for leaving Water Board at its last lever and coming back for its chest (ap-water-gap-1223, cheat jar only). As the mod does
 * it ({@code AutoSecretFeature.leaveForChest}, inside Auto Water's tick), the lever's click and the start of the map trip out are one client tick;
 * from ten blocks off he warps back and the reward chest step starts where he lands. Three rounds of that between a floor lever and a chest, run
 * ahead of the mod's own START handlers, with his action in the click ticks. GrimAC (default and experimental checkouts) must stay silent; every
 * round's lever click and chest must have gone out and its warps landed on the server.
 * <ul>
 *   <li>1223-hx-waterleave-same-use: his use right behind the lever's click. -swap: his scroll in the click's tick. Both must share a server tick
 *       with a click of the feature.</li>
 *   <li>1223-hx-waterleave-same-attack: his left click queued for the first three click ticks (ActionGate keeps the mod's click
 *       back for his, so it goes in the tick after his last one).</li>
 *   <li>1223-hx-waterleave-same-again: the click and the trip asked twice in the tick: one lever click a tick, and the warp still goes.</li>
 * </ul>
 */
final class HxWaterLeave1223Cases {
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String WATER = "autopuzzles.AutoWater";
    private static final Identifier EARLY = Identifier.parse("testkit:waterleave_early");
    private static final int ROUNDS = 3;

    private enum Step { OFF, READY, LEVER, OUT, BACK, CHEST, DONE }

    private static volatile Step step = Step.OFF;
    private static volatile boolean twice;
    private static BlockPos lever;
    private static BlockPos chest;
    private static BlockPos near;
    private static BlockPos far;
    private static int idle;
    private static volatile int rounds;
    private static boolean hooked;
    private static int tickNo;
    /** Ticks in a row his attack was queued in this step: the mod's click waits for his, so after {@link #ATTACK_TICKS} he stops. */
    private static int attacks;
    private static final int ATTACK_TICKS = 3;
    /** Client ticks of the lever clicks on the wire, and the ticks from each to the first warp after it. */
    private static final List<Integer> LEVER_TICKS = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> FIRST_WARP = Collections.synchronizedList(new ArrayList<>());
    private static Consumer<Packet<?>> prevTap;

    private HxWaterLeave1223Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "swap", "attack", "again"}) {
            s.test("1223-hx-waterleave-same-" + a, c -> same(c, a));
        }
    }

    private static boolean feature(Packet<?> p) {
        if (!(p instanceof ServerboundUseItemOnPacket u)) {
            return false;
        }
        BlockPos at = McPackets.useItemOnHitResult(u).getBlockPos();
        return at.equals(lever) || at.equals(chest);
    }

    private static void onSent(Packet<?> p) {
        if (prevTap != null) prevTap.accept(p);
        if (p instanceof ServerboundUseItemOnPacket u && McPackets.useItemOnHitResult(u).getBlockPos().equals(lever)) {
            LEVER_TICKS.add(tickNo);
        }
        if (p instanceof ServerboundUseItemPacket && step == Step.OUT && FIRST_WARP.size() < LEVER_TICKS.size()
                && Minecraft.getInstance().player.getMainHandItem().is(Items.DIAMOND_SHOVEL)) {
            FIRST_WARP.add(tickNo - LEVER_TICKS.get(LEVER_TICKS.size() - 1));
        }
    }

    private static void setblock(Session c, BlockPos at, String block) {
        c.server().command("setblock " + at.getX() + " " + at.getY() + " " + at.getZ() + " " + block);
    }

    private static void trip(BlockPos goal) {
        Mod.staticCall(CE, "setExternalOwner", true);
        Mod.staticCall(CE, "etherPathArrive", goal, null);
        idle = 0;
    }

    /** At {@code goal}, or the trip there asked again when it ended somewhere else. */
    private static boolean arrived(Minecraft mc, BlockPos goal) {
        if ((Boolean) Mod.staticCall(CE, "isBusy")) {
            idle = 0;
            return false;
        }
        if (mc.player.onGround() && mc.player.blockPosition().equals(goal.above())) {
            return true;
        }
        if (++idle > 10) {
            trip(goal);
        }
        return false;
    }

    private static void drive(Minecraft mc) {
        tickNo++;
        if (mc.player == null) {
            return;
        }
        switch (step) {
            case READY -> step = Step.LEVER; // his scroll or click for the lever's tick goes in at this tick's end
            case LEVER -> {
                for (int n = twice ? 2 : 1; n > 0; n--) {
                    if ((Boolean) Mod.staticCall(WATER, "leverClickForTest", lever) || step == Step.OUT) {
                        step = Step.OUT;
                        trip(far);
                    }
                }
            }
            case OUT -> {
                if (arrived(mc, far)) {
                    step = Step.BACK;
                    trip(near);
                }
            }
            case BACK -> {
                if (arrived(mc, near)) {
                    step = Step.CHEST;
                    Mod.staticCall(WATER, "chestStartAtForTest", chest);
                    Mod.staticCall(WATER, "chestTickForTest");
                }
            }
            case CHEST -> {
                Mod.staticCall(WATER, "chestTickForTest");
                if (!(Boolean) Mod.staticCall(WATER, "chestActiveForTest")) {
                    step = Step.DONE;
                    rounds++;
                }
            }
            default -> {
            }
        }
    }

    private static void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE;
            case "swap" -> SameTick.Act.SWAP;
            case "attack" -> SameTick.Act.ATTACK;
            default -> null;
        };
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(EARLY, Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(EARLY, HxWaterLeave1223Cases::drive);
        }
        SameTick st = null;
        try {
            BlockPos[] ends = HxLeaveWaits1129Cases.stage(c, act == SameTick.Act.ATTACK);
            near = ends[1];
            far = ends[0];
            lever = near.offset(2, 1, 0);
            chest = near.offset(-2, 1, 0);
            setblock(c, lever, "minecraft:lever[face=floor,facing=north]");
            int warps0 = HxLeaveWaits1129Cases.warps(c);
            long since = c.hx().head();
            c.onClient(mc -> {
                LEVER_TICKS.clear();
                FIRST_WARP.clear();
                rounds = 0;
                twice = a.equals("again");
                prevTap = PacketTrace.tap;
                PacketTrace.tap = HxWaterLeave1223Cases::onSent;
                // No board here, so no gate says the chest is open; with the score wanted by an earlier case it would read locked.
                Mod.staticCall(WATER, "setUnlockForTest", Boolean.TRUE);
                return null;
            });
            if (act == SameTick.Act.USE) {
                st = c.onClient(mc -> SameTick.start(act, 1, HxWaterLeave1223Cases::feature, 4, 5).behindFeature().heldOnly());
            } else if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, Integer.MAX_VALUE, HxWaterLeave1223Cases::feature, 4, 5)
                        .forceWhen(() -> {
                            boolean click = step == Step.LEVER || step == Step.CHEST;
                            attacks = click ? attacks + 1 : 0;
                            return click && (act != SameTick.Act.ATTACK || attacks <= ATTACK_TICKS);
                        }));
            }
            for (int r = 0; r < ROUNDS; r++) {
                setblock(c, chest, "minecraft:air");
                c.ctx().waitTicks(2);
                setblock(c, chest, "minecraft:chest[facing=north]");
                c.waitUntil("the lever and the chest on the client", mc -> !mc.level.getBlockState(lever).isAir()
                        && !mc.level.getBlockState(chest).isAir(), 100);
                c.onClient(mc -> {
                    if (act == SameTick.Act.USE) {
                        mc.player.getInventory().setSelectedSlot(4); // a stick: his use is no warp of its own
                    }
                    return null;
                });
                c.ctx().waitTicks(3);
                step = Step.READY;
                for (int t = 0; t < 300 && step != Step.DONE; t++) {
                    c.ctx().waitTick();
                }
                c.check(step == Step.DONE, "round " + (r + 1) + " never opened its chest (stood at step " + step + ")");
                if (step != Step.DONE) {
                    break;
                }
                c.ctx().waitTicks(10);
            }
            int landed = HxLeaveWaits1129Cases.warps(c) - warps0;
            int served = c.hx().events(since, "use_block").size();
            List<Integer> ticks = List.copyOf(LEVER_TICKS);
            c.note("water leave " + a + ": " + rounds + " round(s), lever clicks at ticks " + ticks + ", first warp " + FIRST_WARP
                    + " tick(s) after them, " + landed + " warp(s) landed, server use_block " + served);
            c.check(rounds == ROUNDS && ticks.size() >= ROUNDS && served >= 2 * ROUNDS, rounds + " round(s), " + ticks.size()
                    + " lever click(s), " + served + " use_block on the server");
            c.check(FIRST_WARP.size() == ROUNDS && landed >= 2 * ROUNDS, "warps out after the lever " + FIRST_WARP + ", landed " + landed);
            c.check(ticks.stream().distinct().count() == ticks.size(), "two lever clicks in one client tick: " + ticks);
            if (st != null) {
                SameTick judged = st;
                st = null;
                SameTick.judge(c, judged, "water leave", act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
                if (act == SameTick.Act.SWAP) {
                    c.check(judged.playerAfterFeature() == 0, "his slot went out after a click of the feature in a server tick: " + judged.report());
                }
            }
        } finally {
            step = Step.OFF;
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) open.close();
                PacketTrace.tap = prevTap;
                Mod.staticCall(WATER, "setUnlockForTest", (Object) null);
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                if (mc.player != null && mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                return null;
            });
            HxLeaveWaits1129Cases.leave(c);
        }
    }
}
