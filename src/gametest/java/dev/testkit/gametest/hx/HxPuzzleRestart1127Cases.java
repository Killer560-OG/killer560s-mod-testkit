package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Restart Failed Puzzles (mod blazefail-restart-1127pm): the swap to the Architect's First
 * Draft and its right click. The mod's own step ({@code PuzzleRestart.useStepForTest}: hold the hotbar's draft, or right
 * click it once held) is ticked at START with no dungeon room around it, on a paper carrying the draft's id in slot 7
 * (a paper's use passes, so the draft is never used up and the uses keep coming). His held slot goes back to a stick
 * every 8th tick (the step is skipped that tick, so vanilla sends his slot), which makes the step swap again. Cheat jar.
 * <ul>
 *   <li>1127-same-puzzlerestart-use / -dig / -tp: his right click every tick / left click on a stone every other tick
 *       (survival) / a server teleport every 5 ticks. At least 8 draft uses and 3 swaps must go out, his action and the
 *       step's packets must reach the wire (his use in one server tick with the step's), GrimAC silent (default and
 *       experimental checks).</li>
 *   <li>1127-same-puzzlerestart-attack / -click: his left click on a zombie two blocks ahead every other tick / his
 *       inventory opened, one click on an empty slot and closed inside every other tick's end, right behind the step's
 *       packets. Same counts, both on the wire, GrimAC silent.</li>
 *   <li>1127-same-puzzlerestart-swap: his scroll between two sticks every third tick, so the step swaps back and uses
 *       between his scrolls; on the wire the swap to the draft and a draft use never leave in one client tick.</li>
 *   <li>1127-same-puzzlerestart-twice: as -swap with the step run TWICE in every client tick (a second run of the feature
 *       in its own tick): still never two of its packets in one client tick.</li>
 * </ul>
 */
final class HxPuzzleRestart1127Cases {

    private static final String RESTART = "autopuzzles.PuzzleRestart";
    private static final int DRAFT_SLOT = 6;
    private static volatile boolean driving;
    private static volatile boolean twice;
    /** His slot goes back to the stick every this many ticks (0: never; -swap and -twice scroll themselves). */
    private static volatile int backEvery;
    private static volatile int tickNo;
    private static volatile int swaps;
    private static volatile int uses;
    private static volatile int secondActed;
    /** Client tick of every step packet on the wire (-swap, -twice: every use_item and every slot-7 change is the step's). */
    private static final List<Integer> STEP_TICKS = Collections.synchronizedList(new ArrayList<>());
    private static boolean hooked;

    private HxPuzzleRestart1127Cases() {
    }

    static void register(Session s) {
        s.test("1127-same-puzzlerestart-use", c -> same(c, SameTick.Act.USE, false));
        s.test("1127-same-puzzlerestart-dig", c -> same(c, SameTick.Act.DIG, false));
        s.test("1127-same-puzzlerestart-tp", c -> same(c, SameTick.Act.TP, false));
        s.test("1127-same-puzzlerestart-attack", c -> same(c, SameTick.Act.ATTACK, false));
        s.test("1127-same-puzzlerestart-click", c -> same(c, SameTick.Act.OPEN_CLICK, false));
        s.test("1127-same-puzzlerestart-swap", c -> same(c, SameTick.Act.SWAP, false));
        s.test("1127-same-puzzlerestart-twice", c -> same(c, SameTick.Act.SWAP, true));
    }

    private static int step() {
        return (Integer) Mod.staticCall(RESTART, "useStepForTest", net.minecraft.client.Minecraft.getInstance());
    }

    private static void count(int r) {
        if (r == 1) {
            swaps++;
        } else if (r == 2) {
            uses++;
        }
    }

    private static boolean stepPacket(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == DRAFT_SLOT;
    }

    private static void same(Session c, SameTick.Act act, boolean two) {
        if (!Mod.isCheat()) {
            c.note("legit jar: Auto Restart Failed Puzzles is cheat-only");
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                int t = ++tickNo;
                if (!driving || mc.player == null) {
                    return;
                }
                if (backEvery > 0 && t % backEvery == 0) {
                    mc.player.getInventory().setSelectedSlot(4); // his scroll back; vanilla sends it this tick
                    return;
                }
                int first = step();
                count(first);
                if (twice) {
                    int second = step();
                    count(second);
                    if (first != 0 && second != 0) {
                        secondActed++;
                    }
                }
            });
        }
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]) + 2;
        String tp = String.format(Locale.ROOT, "tp @p %.3f %.3f %.3f ~ ~", at[0], at[1], at[2]);
        boolean wire = act == SameTick.Act.SWAP;
        SameTick st = null;
        try {
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().give(DRAFT_SLOT, "minecraft:paper[custom_data={id:\"ARCHITECT_FIRST_DRAFT\"}]");
            if (act == SameTick.Act.DIG) {
                c.server().command("gamemode survival @p"); // creative breaks the stone on his first left click
                setblock(c, x, y + 1, z, "minecraft:stone");
                c.waitUntil("the stone on the client", mc -> !mc.level.getBlockState(
                        new net.minecraft.core.BlockPos(x, y + 1, z)).isAir(), 100);
            }
            if (act == SameTick.Act.ATTACK) {
                HxSameTick1105Cases.zombie(c);
            }
            c.waitUntil("the draft in the hotbar", mc -> !mc.player.getInventory().getItem(DRAFT_SLOT).isEmpty(), 100);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                if (act == SameTick.Act.DIG) {
                    mc.player.setYRot(mc.player.getYRot() + net.minecraft.util.Mth.wrapDegrees(-mc.player.getYRot()));
                    mc.player.setXRot(0f); // eye level, south: the stone two blocks ahead
                }
                return null;
            });
            c.ctx().waitTicks(3);
            long since = c.hx().head();
            STEP_TICKS.clear();
            swaps = 0;
            uses = 0;
            secondActed = 0;
            st = c.onClient(mc -> {
                twice = two;
                backEvery = wire ? 0 : 8;
                SameTick s = SameTick.start(act, act == SameTick.Act.USE ? 1 : act == SameTick.Act.SWAP ? 3 : 2,
                        HxPuzzleRestart1127Cases::stepPacket, 4, 5);
                if (wire) {
                    java.util.function.Consumer<Packet<?>> prev = dev.testkit.harness.PacketTrace.tap;
                    dev.testkit.harness.PacketTrace.tap = p -> {
                        if (prev != null) prev.accept(p);
                        if (stepPacket(p)) STEP_TICKS.add(tickNo);
                    };
                }
                driving = true;
                return s;
            });
            for (int t = 0; t < 80; t += 5) {
                if (act == SameTick.Act.TP) {
                    c.server().command(tp);
                }
                c.ctx().waitTicks(5);
            }
            driving = false;
            c.ctx().waitTicks(3);
            int served = c.hx().events(since, "use_item").size();
            c.note("draft step: " + swaps + " swap(s), " + uses + " use(s); server use_item " + served
                    + (two ? "; second run acted " + secondActed + " time(s)" : ""));
            c.check(uses >= 8 && swaps >= 3, "the draft step swapped " + swaps + " time(s) and used " + uses
                    + " time(s) in 80 ticks (want 3+ and 8+): nothing to judge");
            // A teleport pending on the server discards a use; every other case's uses must all arrive.
            c.check(served >= (act == SameTick.Act.TP ? 1 : uses), "the server took " + served + " use_item of "
                    + uses + " draft uses");
            if (wire) {
                List<Integer> ticks;
                synchronized (STEP_TICKS) {
                    ticks = new ArrayList<>(STEP_TICKS);
                }
                long distinct = ticks.stream().distinct().count();
                c.note(ticks.size() + " step packet(s) on the wire in " + distinct + " distinct client tick(s)");
                c.check(ticks.size() >= 11 && distinct == ticks.size(), "two packets of the draft step (swap and use,"
                        + " or two uses) left in one client tick, or too few to judge: " + ticks);
                c.check(secondActed == 0, "the second run of the step in one tick acted " + secondActed + " time(s)");
                // His scroll rarely reaches the wire here: the step swaps back to the draft at the next tick's start,
                // before vanilla has sent his slot. Both acted; GrimAC judges what did go out.
                SameTick s3 = st;
                c.onClient(mc -> {
                    s3.close();
                    return null;
                });
                c.note("draft step " + st.report());
                c.check(st.done() > 0 && st.featureWindows() > 0, "nothing tested: " + st.report());
            } else {
                // His use_item follows the step's packet in the same server tick; his dig is queued where the action gate
                // sees it and his teleport accept lands on either side: both on the wire, GrimAC judges the tick.
                SameTick.judge(c, st, "draft step", act == SameTick.Act.USE ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
            }
            st = null;
        } finally {
            driving = false;
            twice = false;
            SameTick s2 = st;
            c.onClient(mc -> {
                if (s2 != null) {
                    s2.close();
                }
                return null;
            });
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[tag=sametick]");
            }
            if (act == SameTick.Act.DIG) {
                setblock(c, x, y + 1, z, "minecraft:air");
                c.server().command("gamemode creative @p");
            }
            for (int s : new int[]{4, 5, DRAFT_SLOT}) {
                c.hx().give(s, "minecraft:air");
            }
        }
    }

    private static void setblock(Session c, int x, int y, int z, String block) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d %s", x, y, z, block));
    }
}
