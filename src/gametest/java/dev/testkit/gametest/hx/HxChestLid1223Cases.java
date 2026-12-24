package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.world.level.block.Blocks;

import java.util.Locale;

/**
 * Hypixel opens a puzzle's reward chest with no window (his alpha runs of 12-03 to 12-05: 14 of 14): the lid's block event is
 * the whole answer to the click (aclt-chestlid-1223). The mod's own {@code RewardChest} runs on a chest two blocks in front
 * of him with a stone on top, so the test server acks the click and opens nothing; the block event is handled by the client
 * two ticks after the click, ahead of that tick's autos, as a packet is. Cheat jar only.
 * <ul>
 *   <li>1223-hx-chestlid: five claims; each must be over in the tick of the event, on one click, and
 *       {@code ChestWindows.lidOpen} must turn true with the event. Before the fix the step saw the lid two ticks later.</li>
 * </ul>
 */
final class HxChestLid1223Cases {

    private static final String WATER = "autopuzzles.AutoWater";
    private static final int ANSWER_TICKS = 2;
    private static final int CLAIMS = 5;

    private static volatile boolean driving;
    private static boolean hooked;
    private static BlockPos chest;
    private static int tick;
    private static int clickTick;
    private static int eventTick;
    private static int endTick;
    private static boolean lidBefore;
    private static boolean lidAfter;

    private HxChestLid1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-chestlid", HxChestLid1223Cases::run);
    }

    private static void lidEvent(Minecraft mc, int openers) {
        mc.getConnection().handleBlockEvent(new ClientboundBlockEventPacket(chest, Blocks.CHEST, 1, openers));
    }

    /** The mod's own reading of the chest; false on a jar without it. */
    private static boolean lidOpen(Minecraft mc) {
        try {
            return (Boolean) ModUnderTest.staticCall(Mod.ROOT + "util.ChestWindows", "lidOpen",
                    new Class<?>[]{net.minecraft.world.level.BlockGetter.class, BlockPos.class}, new Object[]{mc.level, chest});
        } catch (Throwable e) {
            return false;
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
            tick++;
            if (clickTick >= 0 && eventTick < 0 && tick == clickTick + ANSWER_TICKS) {
                eventTick = tick;
                lidBefore = lidOpen(mc);
                lidEvent(mc, 1);
                lidAfter = lidOpen(mc);
            }
            Mod.staticCall(WATER, "chestTickForTest");
            if (clickTick < 0 && (Integer) Mod.staticCall(WATER, "chestClicksForTest") > 0) {
                clickTick = tick;
            }
            if (endTick < 0 && !(Boolean) Mod.staticCall(WATER, "chestActiveForTest")) {
                endTick = tick;
            }
        });
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the auto puzzles are cheat-only");
            return;
        }
        hook();
        c.waitUntil("standing still", mc -> mc.player.onGround()
                && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-4, 200);
        double[] at = c.onClient(mc -> new double[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        int x = (int) Math.floor(at[0]), y = (int) Math.floor(at[1]), z = (int) Math.floor(at[2]) + 2;
        chest = new BlockPos(x, y, z);
        try {
            setblock(c, x, y + 1, z, "minecraft:stone");
            setblock(c, x, y, z, "minecraft:chest[facing=north]");
            c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chest)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            c.ctx().waitTicks(3);
            StringBuilder per = new StringBuilder();
            int late = 0;
            int extra = 0;
            for (int n = 0; n < CLAIMS; n++) {
                c.onClient(mc -> {
                    clickTick = -1;
                    eventTick = -1;
                    endTick = -1;
                    tick = 0;
                    ModUnderTest.staticCall(Mod.ROOT + WATER, "setUnlockForTest", new Class<?>[]{Boolean.class},
                            new Object[]{Boolean.TRUE});
                    Mod.staticCall(WATER, "chestStartAtForTest", chest);
                    driving = true;
                    return null;
                });
                for (int t = 0; t < 60 && c.onClient(mc -> endTick < 0); t++) {
                    c.ctx().waitTick();
                }
                int[] r = c.onClient(mc -> {
                    driving = false;
                    lidEvent(mc, 0);
                    return new int[]{clickTick, eventTick, endTick, (Integer) Mod.staticCall(WATER, "chestClicksForTest"),
                            lidBefore ? 1 : 0, lidAfter ? 1 : 0};
                });
                c.check(r[0] >= 0 && r[1] >= 0, "claim " + n + ": the chest was never clicked, so nothing was answered (" + r[0]
                        + ", " + r[1] + ")");
                c.check(r[2] >= 0, "claim " + n + ": the step never ended after its chest opened");
                c.check(r[4] == 0, "claim " + n + ": premise: the lid read open before the event");
                int d = r[2] - r[1];
                late += d;
                extra += r[3] - 1;
                per.append(" [click t").append(r[0]).append(", lid event t").append(r[1]).append(", over +").append(d)
                        .append(", ").append(r[3]).append(" click(s), read ").append(r[5] == 1 ? "at once" : "later").append(']');
                c.ctx().waitTicks(20); // the lid shuts before the next claim
            }
            c.note("reward chest answered by its lid alone: " + late + " tick(s) late over " + CLAIMS + " claims, " + extra
                    + " extra click(s):" + per);
            c.check(late == 0, "the step was over " + late + " tick(s) after the lid events of " + CLAIMS + " claims:" + per);
            c.check(extra == 0, extra + " extra click(s) went to a chest that was already open:" + per);
        } finally {
            driving = false;
            c.onClient(mc -> {
                ModUnderTest.staticCall(Mod.ROOT + WATER, "setUnlockForTest", new Class<?>[]{Boolean.class}, new Object[]{null});
                return null;
            });
            setblock(c, x, y, z, "minecraft:air");
            setblock(c, x, y + 1, z, "minecraft:air");
        }
    }

    private static void setblock(Session c, int x, int y, int z, String block) {
        c.server().command(String.format(Locale.ROOT, "setblock %d %d %d %s", x, y, z, block));
    }
}
