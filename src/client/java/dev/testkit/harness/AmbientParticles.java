package dev.testkit.harness;

/**
 * Turns off the particles that blocks around the player make by themselves (falling leaves, drips, fireflies) while a
 * case counts particles ({@code dev.testkit.mixin.MixinClientLevelAmbient}): the test server's world has a new seed
 * every start, so what stands around the platform differs from run to run.
 */
public final class AmbientParticles {
    public static volatile boolean off;

    private AmbientParticles() {
    }
}
