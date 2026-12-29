package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.world.phys.AABB;

import java.util.Locale;
import java.util.function.Consumer;

/**
 * Auto Boulder's Secret Aura run on the client's own ticks, read at the end of each: a case's watch loop starts some ticks after
 * the run does. Its own waits are what is judged here ({@link #waits}); the run itself is his speed.
 */
final class BoulderTape {

    private static volatile BoulderTape active;
    private static boolean hooked;

    private final BlockPos chest;
    private final BlockPos dir;
    private final double reach;
    private long seen = LogTap.mark();
    private int tick;
    private float lastYaw = Float.NaN;
    private Consumer<Packet<?>> tapBefore;
    private Consumer<Packet<?>> tap;
    /** The ticks it said started, ran down the room, had the chest in reach, was clicked first and last, ran out after each, was
     *  answered, went back for the chest and finished. */
    int start = -1;
    int in = -1;
    int reached = -1;
    int click = -1;
    int lastClick = -1;
    int out = -1;
    int lastOut = -1;
    /** Ticks without forward after the last run out began: a held close keeps his keys up. */
    int stood;
    int answered = -1;
    int back = -1;
    int end = -1;
    /** The tick the last container close left on (a held one is seen when it is held and again when it leaves). */
    int closed = -1;
    int clicks;
    /** Degrees the body turned in a tick that clicked the chest: GrimAC judges the click by that tick's look too. */
    float clickTurn;

    private BoulderTape(BlockPos chest, BlockPos dir, double reach) {
        this.chest = chest;
        this.dir = dir;
        this.reach = reach;
    }

    /** Client thread; {@code dir} is the one-block step from the doorway toward the chest. */
    static BoulderTape start(BlockPos chest, BlockPos dir, double reach) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.END_CLIENT_TICK.register(mc -> {
                BoulderTape t = active;
                if (t != null && mc.player != null) {
                    t.sample(mc);
                }
            });
        }
        BoulderTape t = new BoulderTape(chest, dir, reach);
        t.tapBefore = PacketTrace.tap;
        t.tap = p -> {
            if (t.tapBefore != null) {
                t.tapBefore.accept(p);
            }
            if (p instanceof ServerboundContainerClosePacket) {
                t.closed = t.tick;
            }
        };
        PacketTrace.tap = t.tap;
        return active = t;
    }

    /** Ticks since the first click on the chest, -1 before it. */
    int ticksSinceClick() {
        return click < 0 ? -1 : tick - click;
    }

    /** After anything that tapped the packets later has let go. */
    void stop() {
        active = null;
        if (PacketTrace.tap == tap) {
            PacketTrace.tap = tapBefore;
        }
    }

    private void sample(Minecraft mc) {
        tick++;
        long now = LogTap.mark();
        boolean clicked = false;
        for (String l : LogTap.between(seen, now)) {
            if (start < 0 && l.contains("Boulder: started")) {
                start = tick;
            } else if (l.contains("[SecretAura] click sent: kind=chest")) {
                clicked = true;
            } else if (l.contains("Boulder: chest ") && l.contains(" taken ")) {
                answered = tick;
            } else if (l.contains("Boulder: EXIT -> RUN_TO_BARS")) {
                back = tick;
            } else if (l.contains("Boulder: finished")) {
                end = tick;
            }
        }
        seen = now;
        float yaw = mc.player.getYRot();
        if (clicked) {
            clicks++;
            click = click < 0 ? tick : click;
            lastClick = tick;
            lastOut = -1;
            stood = 0;
            clickTurn = Math.max(clickTurn, Math.abs(yaw - lastYaw));
        }
        lastYaw = yaw;
        double ahead = -Math.sin(Math.toRadians(yaw)) * dir.getX() + Math.cos(Math.toRadians(yaw)) * dir.getZ(); // 1 down the room
        if (start < 0 || end >= 0) {
            return;
        }
        if (mc.options.keyUp.isDown() && ahead > 0.98 && in < 0) {
            in = tick;
        }
        if (reached < 0 && Math.sqrt(new AABB(chest).distanceToSqr(mc.player.getEyePosition())) <= reach) {
            reached = tick;
        }
        if (lastOut >= 0 && back < 0 && !mc.options.keyUp.isDown()) {
            stood++;
        }
        if (mc.options.keyUp.isDown() && ahead < -0.98 && click >= 0) {
            out = out < 0 ? tick : out;
            lastOut = lastOut < 0 ? tick : lastOut;
        }
    }

    /** Null when no tick of the run was the auto's own to wait: forward from the start, the click on the first tick in reach, out
     *  on the tick after the click with the answer still due, and no turn in the click's own tick. */
    String waits() {
        String bad = "";
        if (start < 0 || in < 0 || reached < 0 || click < 0 || out < 0 || answered < 0 || end < 0) {
            return "a step of the run is missing";
        }
        if (in > start + 1) {
            bad += "; " + (in - start) + " ticks from the start to forward down the room";
        }
        if (click > reached + 1) {
            bad += "; " + (click - reached) + " ticks in reach before the click";
        }
        // Its answer in by the next tick already: the window shows, or its close takes that one still tick (then the mod reads
        // the answer only after it, so the close on the wire is the evidence).
        if (out > click + (answered <= click + 1 || closed == click ? 2 : 1) || lastOut < 0
                || lastOut > lastClick + (answered <= lastClick + 1 || closed == lastClick ? 2 : 1)) {
            bad += "; " + (out - click) + " and " + (lastOut - lastClick) + " ticks from a click to forward out";
        }
        if (stood > 2) {
            bad += "; " + stood + " ticks without forward on the way out";
        }
        if (clickTurn > 0.01f) {
            bad += "; the body turned " + clickTurn + " deg in the click's own tick";
        }
        return bad.isEmpty() ? null : bad.substring(2);
    }

    @Override
    public String toString() {
        return String.format(Locale.ROOT, "client ticks from the start: forward %d, in reach %d, click %d (of %d), out %d, last click %d, "
                        + "out %d, back for it %d, answered %d, window closed %d, finished %d, stood %d; turned %.2f deg in the click's tick", in - start, reached - start,
                click - start, clicks, out - start, lastClick - start, lastOut - start, back < 0 ? -1 : back - start, answered - start,
                closed - start, end - start, stood, clickTurn);
    }
}
