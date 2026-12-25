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
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for a puzzle auto's click right after an Interactive Map trip it did not ask for (cheat jar only): the
 * gate's teleport settle no longer holds that click. Three rounds of a trip 10 blocks out and back, then a lever click through
 * the auto puzzles' own gate as soon as the trip is over, with his action in the click ticks. GrimAC (default and experimental
 * checkouts) must stay silent, and the click must go out less than 6 ticks after the landing (the settle).
 * <ul>
 *   <li>1225-hx-mapsettle-same-use, -swap: his use (the stick back in hand first) / scroll in the click's tick. -attack: his left click queued for the first
 *       click ticks. -again: the click asked twice in one tick, one goes. -tp: the server teleports him where he stands as
 *       the trip ends and the click is asked in the tick of his accept; none may go out in that tick.</li>
 * </ul>
 */
final class HxMapSettle1225Cases {
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String WATER = "autopuzzles.AutoWater";
    private static final Identifier LATE = Identifier.parse("testkit:mapsettle");
    private static final int ROUNDS = 3;

    private enum Step { OFF, OUT, BACK, CLICK, DONE }

    private static volatile Step step = Step.OFF;
    private static volatile boolean twice;
    private static volatile BlockPos lever;
    private static BlockPos near;
    private static boolean hooked;
    private static int tickNo;
    private static Vec3 prev;
    private static volatile int landed;
    private static int tripEnd;
    private static int idle;
    private static int attacks;
    /** His use: the stick goes back into his hand when the trip is over (the trip leaves the warp item there). */
    private static volatile boolean stickFirst;
    /** Teleport rounds: the click is first asked in the client tick a teleport accept went out in, where the gate holds it. */
    private static volatile boolean tpFirst;
    private static volatile boolean askedInAccept;
    private static volatile int accepted;
    /** Client ticks as the wire has them: one per client_tick_end (a teleport is answered ahead of this class's own START). */
    private static volatile int wireTick;
    private static final List<Integer> ASKED = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> CLICK_TICKS = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> ACCEPT_TICKS = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> AFTER_LANDING = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> AFTER_TRIP = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> LAND_TO_END = Collections.synchronizedList(new ArrayList<>());
    private static Consumer<Packet<?>> prevTap;

    private HxMapSettle1225Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"use", "swap", "attack", "again", "tp"}) {
            s.test("1225-hx-mapsettle-same-" + a, c -> same(c, a));
        }
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemOnPacket u && McPackets.useItemOnHitResult(u).getBlockPos().equals(lever);
    }

    private static void onSent(Packet<?> p) {
        if (prevTap != null) prevTap.accept(p);
        if (p instanceof ServerboundAcceptTeleportationPacket) {
            ACCEPT_TICKS.add(wireTick);
            accepted = wireTick;
        }
        if (p instanceof ServerboundClientTickEndPacket) {
            wireTick++;
        }
        if (feature(p)) {
            CLICK_TICKS.add(wireTick);
            AFTER_LANDING.add(tickNo - landed);
            AFTER_TRIP.add(tickNo - tripEnd);
        }
    }

    private static void trip(BlockPos goal) {
        Mod.staticCall(CE, "setExternalOwner", true);
        Mod.staticCall(CE, "etherPathArrive", goal, null);
        idle = 0;
    }

    private static boolean arrived(Minecraft mc, BlockPos goal) {
        Mod.staticCall(CE, "finishArrivalEarly", mc); // as Auto Secret and the Autopilot end theirs, on the landing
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

    /** After every mod's START handler, where a puzzle auto's own click is by then. */
    private static void drive(Minecraft mc) {
        tickNo++;
        if (mc.player == null) {
            return;
        }
        Vec3 pos = mc.player.position();
        if (prev != null && pos.distanceToSqr(prev) > 16.0) {
            landed = tickNo;
        }
        prev = pos;
        if (step == Step.OUT && arrived(mc, lever.offset(-2, -1, 10))) {
            step = Step.BACK;
            trip(near);
        } else if (step == Step.BACK && arrived(mc, near)) {
            step = Step.CLICK;
            tripEnd = tickNo;
            LAND_TO_END.add(tripEnd - landed);
            askedInAccept = false;
            accepted = -1;
            if (stickFirst) {
                mc.player.getInventory().setSelectedSlot(4);
                return; // vanilla sends the slot this tick; the click and his use go in the next
            }
        }
        if (step == Step.CLICK) {
            if (tpFirst && !askedInAccept) {
                if (accepted != wireTick) {
                    return;
                }
                askedInAccept = true;
                ASKED.add(wireTick);
            }
            for (int n = twice ? 2 : 1; n > 0; n--) {
                if ((Boolean) Mod.staticCall(WATER, "leverClickForTest", lever)) {
                    step = Step.DONE;
                }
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
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(LATE, Identifier.parse("testkit:sametick_late"));
            ClientTickEvents.START_CLIENT_TICK.register(LATE, HxMapSettle1225Cases::drive);
        }
        SameTick st = null;
        try {
            BlockPos[] ends = HxLeaveWaits1129Cases.stage(c, act == SameTick.Act.ATTACK);
            near = ends[1];
            lever = near.offset(2, 1, 0);
            c.server().command("setblock " + lever.getX() + " " + lever.getY() + " " + lever.getZ()
                    + " minecraft:lever[face=floor,facing=north]");
            c.waitUntil("the lever on the client", mc -> !mc.level.getBlockState(lever).isAir(), 100);
            int warps0 = HxLeaveWaits1129Cases.warps(c);
            long since = c.hx().head();
            c.onClient(mc -> {
                CLICK_TICKS.clear();
                ACCEPT_TICKS.clear();
                AFTER_LANDING.clear();
                AFTER_TRIP.clear();
                LAND_TO_END.clear();
                ASKED.clear();
                stickFirst = act == SameTick.Act.USE;
                tpFirst = act == SameTick.Act.TP;
                twice = a.equals("again");
                prev = null;
                prevTap = PacketTrace.tap;
                PacketTrace.tap = HxMapSettle1225Cases::onSent;
                return null;
            });
            if (act == SameTick.Act.USE) {
                st = c.onClient(mc -> SameTick.start(act, 1, HxMapSettle1225Cases::feature, 4, 5).behindFeature().heldOnly());
            } else if (act == SameTick.Act.TP) {
                st = c.onClient(mc -> SameTick.start(act, 1, HxMapSettle1225Cases::feature, 4, 5));
            } else if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, Integer.MAX_VALUE, HxMapSettle1225Cases::feature, 4, 5)
                        .forceWhen(() -> {
                            boolean click = step == Step.CLICK;
                            attacks = click ? attacks + 1 : 0;
                            return click && (act != SameTick.Act.ATTACK || attacks <= 3);
                        }));
            }
            int rounds = 0;
            for (int r = 0; r < ROUNDS; r++) {
                c.onClient(mc -> {
                    if (act == SameTick.Act.USE) {
                        mc.player.getInventory().setSelectedSlot(4); // a stick: his use is no warp of its own
                    }
                    return null;
                });
                c.ctx().waitTicks(3);
                step = Step.OUT;
                c.onClient(mc -> {
                    trip(lever.offset(-2, -1, 10));
                    return null;
                });
                boolean tpSent = false;
                for (int t = 0; t < 300 && step != Step.DONE; t++) {
                    if (act == SameTick.Act.TP && !tpSent && step == Step.CLICK) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        tpSent = true;
                    }
                    c.ctx().waitTick();
                }
                c.check(step == Step.DONE, "round " + (r + 1) + " never clicked its lever (stood at step " + step + ")");
                if (step != Step.DONE) {
                    break;
                }
                rounds++;
                c.ctx().waitTicks(10);
            }
            int warped = HxLeaveWaits1129Cases.warps(c) - warps0;
            int served = c.hx().events(since, "use_block").size();
            List<Integer> ticks = List.copyOf(CLICK_TICKS);
            c.note("map settle " + a + ": " + rounds + " round(s), lever clicks " + AFTER_LANDING + " tick(s) after the landing, "
                    + AFTER_TRIP + " after the trip was over, " + warped + " warp(s) landed, server use_block " + served);
            c.check(rounds == ROUNDS && ticks.size() >= ROUNDS && served >= ROUNDS, rounds + " round(s), " + ticks.size()
                    + " lever click(s), " + served + " use_block on the server");
            c.check(warped >= 2 * ROUNDS, "warps landed " + warped);
            c.check(ticks.stream().distinct().count() == ticks.size(), "two lever clicks in one client tick: " + ticks);
            c.check(Collections.disjoint(ticks, ACCEPT_TICKS), "a lever click in the tick of a teleport accept: clicks " + ticks
                    + ", accepts " + ACCEPT_TICKS);
            if (act != SameTick.Act.TP) {
                c.check(LAND_TO_END.stream().allMatch(d -> d <= 3), "the trip did not end on its landing, so the settle was "
                        + "never in play: " + LAND_TO_END);
            }
            if (act == SameTick.Act.TP) {
                c.check(ASKED.size() == ROUNDS && ACCEPT_TICKS.containsAll(ASKED), "the click was not asked in the tick of a "
                        + "teleport accept in every round: asked " + ASKED + ", accepts " + ACCEPT_TICKS);
                c.note("map settle tp: asked in the accept's tick " + ASKED + ", clicked " + ticks);
            }
            if (act != SameTick.Act.TP && act != SameTick.Act.ATTACK) {
                c.check(AFTER_LANDING.stream().allMatch(d -> d < 6), "the teleport settle held the click: " + AFTER_LANDING
                        + " tick(s) after the landing");
            }
            if (st != null) {
                SameTick judged = st;
                st = null;
                SameTick.judge(c, judged, "map settle", act == SameTick.Act.USE || act == SameTick.Act.SWAP
                        ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
                if (act == SameTick.Act.SWAP) {
                    c.check(judged.playerAfterFeature() == 0, "his slot went out after the click in a server tick: " + judged.report());
                }
            }
        } finally {
            step = Step.OFF;
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) open.close();
                PacketTrace.tap = prevTap;
                Mod.staticCall(CE, "cancel");
                Mod.staticCall(CE, "setExternalOwner", false);
                return null;
            });
            HxLeaveWaits1129Cases.leave(c);
        }
    }
}
