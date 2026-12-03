package dev.testkit.harness;

/**
 * GrimAC's resync of a block click it dropped (a teleport of its own still unanswered) writes the item the SERVER thread still
 * holds into the slot the client has just selected ({@code CheckManagerListener}: {@code SetSlot(lastSlotSelected, getItemInHand())}
 * off the server thread): the warp item turned up in the stick's slot on the client alone, for the rest of the case
 * (hopclick-flags-1203). While {@link #keep} names a slot, a warp item written into it is refused and counted.
 */
public final class GhostSlot {
    public static volatile int keep = -1;
    public static volatile int refused;

    private GhostSlot() {
    }
}
