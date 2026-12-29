package dev.testkit.gametest;

import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;

/**
 * Auto Boulder waits for nothing of its own with Secret Aura on (killer560 2026-12-25: every auto puzzle as fast as possible).
 * The run down the roof and back out is his speed; around it {@link BoulderTape} wants forward on the first tick whichever way he
 * faces, the chest clicked on the first tick in reach whatever the Click Delay, and the way out on the tick after the click with
 * its answer still on the way. A click the server loses sends him back for the chest. {@code -PsolveRepeat=N} takes the next
 * speed, start yaw and ping each run.
 */
public final class SimBoulderFast1225Tests {

    /** His own speed first. */
    private static final int[] SPEEDS = {350, 600, 315, 500};
    private static final float[] AWAY = {135f, -172f, 0f, 60f};
    private static final int[] PING_MS = {40, 120, 150, 40};

    private static boolean hooked;
    /** The sim server ignores uses of this block while {@link #toLose} lasts, as Hypixel now and then loses a click. */
    private static volatile BlockPos losing;
    private static volatile int toLose;

    private SimBoulderFast1225Tests() {
    }

    private static void lose(BlockPos chest) {
        if (!hooked) {
            hooked = true;
            Identifier first = Identifier.fromNamespaceAndPath("testkit", "boulderlost1225");
            UseBlockCallback.EVENT.addPhaseOrdering(first, Event.DEFAULT_PHASE);
            UseBlockCallback.EVENT.register(first, (player, level, hand, hit) -> {
                if (player instanceof ServerPlayer && toLose > 0 && hit.getBlockPos().equals(losing)) {
                    toLose--;
                    return InteractionResult.FAIL;
                }
                return InteractionResult.PASS;
            });
        }
        losing = chest;
        toLose = 1;
    }

    private static final class FastRun extends SimBoulderStep1223Tests.AuraRun {
        private final float away;
        private final int pingMs;
        private final boolean loseFirst;
        private BoulderTape tape;

        FastRun(boolean talisman, int run, int cooldownMs, boolean loseFirst) {
            super(talisman, false, SPEEDS[run % SPEEDS.length], cooldownMs);
            this.away = AWAY[run % AWAY.length];
            this.pingMs = PING_MS[run % PING_MS.length];
            this.loseFirst = loseFirst;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            super.beforeAutoOn(ctx);
            if (loseFirst) {
                lose(chest);
            }
            ctx.runOnClient(mc -> {
                Latency.install(pingMs);
                mc.player.setYRot(mc.player.getYRot() + away);
            });
            ctx.waitTicks(3);
            tape = ctx.computeOnClient(mc -> BoulderTape.start(chest, dir, SimBoulderStep1223Tests.REACH));
        }

        @Override
        void end() {
            toLose = 0;
            if (tape != null) {
                tape.stop();
            }
            super.end();
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            String bad = super.verdict(ctx, solvedAt);
            System.out.println("[" + name + "] BOULDERFAST speed " + speed + ", talisman " + (talisman ? "on" : "off") + ", "
                    + pingMs + " ms ping, turned " + away + " deg away, click delay " + cooldownMs + " ms: " + tape);
            String own = tape.waits();
            if (own == null && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.puzzles.SimBoulderPuzzle", "isRewardChestOpened"))) {
                own = "the sim never recorded the reward chest being opened";
            }
            if (own == null && (tape.clicks != (loseFirst ? 2 : 1) || loseFirst && (toLose > 0 || tape.back < 0) || !loseFirst && tape.back >= 0)) {
                own = tape.clicks + " chest click(s), " + (loseFirst ? (toLose > 0 ? "none lost" : "one lost") : "none lost") + ", went back for it "
                        + (tape.back >= 0);
            }
            return own == null ? bad : (bad == null ? "" : bad + "; ") + own + " (" + tape + ")";
        }
    }

    /** With the Autostep Talisman, his Click Delay of 50 ms. */
    public static class Fast extends SimBoulderStep1223Tests.StepUp {
        public Fast() {
            this("boulder-fast-1225");
        }

        Fast(String slug) {
            super(slug);
        }

        /** Which of the speeds, yaws and pings this run takes. */
        int run() {
            return runNo - 1;
        }

        boolean loseFirst() {
            return false;
        }

        @Override
        int simSpeed() {
            return SPEEDS[run() % SPEEDS.length];
        }

        @Override
        SolveExtra extra() {
            ran = true;
            return new FastRun(talisman(), run(), talisman() ? 50 : 150, loseFirst());
        }
    }

    /** No talisman, a longer round trip and the default Click Delay. */
    public static final class FastOff extends Fast {
        public FastOff() {
            super("boulder-fast600-1225");
        }

        @Override
        int run() {
            return runNo;
        }

        @Override
        boolean talisman() {
            return false;
        }
    }

    /** The server loses the first click: he comes back, and the second one takes the chest. */
    public static final class LostClick extends Fast {
        public LostClick() {
            super("boulder-lostclick-1225");
        }

        @Override
        boolean loseFirst() {
            return true;
        }
    }
}
