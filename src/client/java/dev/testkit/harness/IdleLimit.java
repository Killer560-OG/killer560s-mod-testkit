package dev.testkit.harness;

/**
 * The game's own limits for a player who went away: 30 frames a second after a minute without input, 10 after ten minutes
 * and in a minimized window. Fabric's gametest runs at most one tick a frame, so at 10 frames a case goes at half speed.
 * {@code MixinFramerateLimitTracker} frees every test client of them; a case that wants them back turns {@link #on} on.
 */
public final class IdleLimit {

    public static volatile boolean on;

    private IdleLimit() {
    }
}
