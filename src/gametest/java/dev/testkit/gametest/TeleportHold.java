package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.resources.Identifier;

/**
 * ActionGate's one quiet tick after a server position packet (flaghunt-1110 B): a world actor that would act in the tick of a
 * teleport accept is refused and acts on a later tick. With it up, {@link SameTick.Act#TP} can never share a tick with such an
 * actor, so a case proves the hold instead. Once a client tick this reads the gate's own refusal of one actor (its target
 * chosen, aimed and ready: the gate is the last thing asked before its click) and what went out on the wire in that tick.
 * {@link #lift} takes the quiet away for a control run: the actor must then click in an accept's tick, or the teleports never
 * met its clicks and the held ticks prove nothing.
 */
public final class TeleportHold implements AutoCloseable {
    private static final Identifier EARLY = Identifier.parse("testkit:tphold_early");
    private static final Identifier LATE = Identifier.parse("testkit:tphold_late");
    private static final String GATE = "util.ActionGate";
    private static final String QUIET = "a server position packet this tick";
    private static boolean hooked;
    private static volatile TeleportHold active;

    private final SameTick st;
    private final int actor;
    private final String[] reasons;
    private boolean lifted;
    private int acceptsSeen;
    private int packetsSeen;
    private volatile int held;
    private int odd;
    private volatile int shared;
    private int actedAfter;
    private boolean owed;
    private int unheard;

    private TeleportHold(SameTick st, String actorName) {
        this.st = st;
        this.actor = ((Enum<?>) Mod.enumValue(GATE + "$Actor", actorName)).ordinal();
        this.reasons = (String[]) Mod.field(GATE, "LAST_LOG_REASON");
    }

    /** Client thread. {@code actorName}: the ActionGate actor whose refusals are read; {@code st} a running TP SameTick. */
    public static TeleportHold start(SameTick st, String actorName) {
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(EARLY, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(EARLY, mc -> {
                TeleportHold h = active;
                if (h != null) h.before();
            });
            ClientTickEvents.END_CLIENT_TICK.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
            ClientTickEvents.END_CLIENT_TICK.register(LATE, mc -> {
                TeleportHold h = active;
                if (h != null) h.after();
            });
        }
        TeleportHold h = new TeleportHold(st, actorName);
        h.reset();
        active = h;
        return h;
    }

    /** New counts from here on. Client thread. */
    public void reset() {
        acceptsSeen = st.done();
        packetsSeen = st.featurePackets();
        held = odd = shared = actedAfter = unheard = 0;
        owed = false;
    }

    /** The control: from here on the gate does not see the position packets. Client thread. */
    public void lift() {
        lifted = true;
    }

    private void before() {
        reasons[actor] = null;
        if (lifted) Mod.setField(GATE, "prevPackets", Mod.staticCall("util.ServerCorrections", "packetCount"));
    }

    private void after() {
        boolean accept = st.done() != acceptsSeen;
        boolean sent = st.featurePackets() != packetsSeen;
        acceptsSeen = st.done();
        packetsSeen = st.featurePackets();
        if (accept && sent) shared++;
        // A click whose look the server never heard: the teleport's echo carried another look, and his turn back to the look
        // sent before it is no change to vanilla's sendPosition (yRotLast), so nothing reports it. GrimAC BadPacketsJ.
        float[] heard = sent ? (float[]) Mod.staticCall("util.RightClick", "heardLook") : null;
        var p = net.minecraft.client.Minecraft.getInstance().player;
        if (heard != null && p != null && (heard[0] != p.getYRot() || heard[1] != p.getXRot())) unheard++;
        if (QUIET.equals(reasons[actor])) {
            if (accept && !sent) held++;
            else odd++;
            owed = true;
        } else if (sent && owed) {
            owed = false;
            actedAfter++;
        }
    }

    /** Accept ticks in which the actor was ready and the gate refused it, and nothing of it went out. */
    public int held() {
        return held;
    }

    /** Refusals for the quiet with no accept in that tick, or with the feature's packet sent all the same (want 0). */
    public int odd() {
        return odd;
    }

    /** Client ticks with an accept and the feature's packet. */
    public int shared() {
        return shared;
    }

    /** Times the feature's packet went out after one or more held ticks. */
    public int actedAfter() {
        return actedAfter;
    }

    public String report() {
        return "held accept ticks " + held + ", acted after a hold " + actedAfter + ", shared " + shared + ", odd refusals " + odd
                + ", clicks at a look the server had not heard " + unheard;
    }

    @Override
    public void close() {
        active = null;
    }
}
