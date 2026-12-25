package dev.testkit.gametest;

import dev.testkit.compat.McPackets;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.function.Consumer;

/**
 * Tic Tac Toe reached by an Interactive Map trip the auto did not ask for (as Auto Secret and the Autopilot make it): the
 * auto's first click must not be held by ActionGate's teleport settle. Counts client ticks from the landing to the click.
 */
final class SimPuzzleSettle1225Extra extends SolveExtra {
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final Identifier LATE = Identifier.parse("testkit:puzzlesettle");
    private static boolean hooked;
    private static volatile SimPuzzleSettle1225Extra active;

    private int tick;
    private Vec3 prev;
    private boolean wasBusy;
    private volatile int landed = -1;
    private volatile int tripEnd = -1;
    private volatile int clicked = -1;
    private volatile String denied;
    private BlockPos spot;
    private double startDist;
    private Consumer<Packet<?>> prevTap;

    @Override
    void beforeAutoOn(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object cr = Mod.staticCall("dungeon.DungeonModel", "currentRoomClayAndRotation");
            spot = (BlockPos) Mod.staticCall("autopuzzles.AutoTicTacToe", "boardSpot", mc, cr);
            startDist = Math.sqrt(mc.player.blockPosition().distSqr(spot));
            prevTap = PacketTrace.tap;
            PacketTrace.tap = this::onSent;
            hook();
            active = this;
            Mod.staticCall(CE, "etherPathArrive", spot, null);
        });
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
        ClientTickEvents.START_CLIENT_TICK.register(LATE, mc -> {
            SimPuzzleSettle1225Extra s = active;
            if (s != null) s.watch(mc);
        });
    }

    private void watch(Minecraft mc) {
        if (mc.player == null) return;
        tick++;
        Vec3 pos = mc.player.position();
        if (prev != null && pos.distanceToSqr(prev) > 16.0) landed = tick;
        prev = pos;
        if (tripEnd < 0) Mod.staticCall(CE, "finishArrivalEarly", mc); // as Auto Secret and the Autopilot end their trips
        boolean busy = (Boolean) Mod.staticCall(CE, "isBusy");
        if (wasBusy && !busy) tripEnd = tick;
        wasBusy = busy;
        if (landed >= 0 && clicked < 0 && denied == null) {
            Object actor = Mod.enumValue("com.killer560.hub.util.ActionGate$Actor", "PUZZLE_WORLD");
            Object reason = Mod.staticCall("util.ActionGate", "lastDenial", actor);
            if (reason != null) denied = (String) reason;
        }
    }

    private void onSent(Packet<?> p) {
        if (prevTap != null) prevTap.accept(p);
        if (p instanceof ServerboundUseItemOnPacket u && landed >= 0 && clicked < 0
                && McPackets.useItemOnHitResult(u).getBlockPos().distSqr(spot) <= 64) {
            clicked = tick;
        }
    }

    @Override
    void end() {
        active = null;
        if (prevTap != null) {
            PacketTrace.tap = prevTap;
        }
    }

    @Override
    String verdict(ClientGameTestContext ctx, int solvedAt) {
        String facts = summary();
        if (startDist <= 4.0) return "the trip to the board was too short to be a teleport: " + facts;
        if (landed < 0 || clicked < 0) return "no landing or no click after it: " + facts;
        if (tripEnd < 0 || tripEnd - landed > 3) return "the trip did not end on its landing: " + facts;
        if (clicked - landed >= 6) return "the first click waited out the teleport settle: " + facts;
        if (tripEnd >= 0 && clicked - Math.max(landed, tripEnd) > 3) return "the first click was held after the trip: " + facts;
        return null;
    }

    @Override
    String summary() {
        return String.format(java.util.Locale.US, "trip of %.1f blocks, landed tick %d, trip over tick %d, first click tick %d "
                + "(%d after the landing); the gate's last denial after the landing: %s", startDist, landed, tripEnd, clicked,
                clicked - landed, denied);
    }
}
