package com.github.noamm9.utils.dungeons.map.handlers;

/**
 * Test stand-in for NoammAddons' Kotlin {@code object ScoreTracker} (1.3.x, re-read 2026-12-02): a public static
 * {@code INSTANCE} with the getters Party Interop's LocalModBridge reads. Used only by 1202-logic-interopcheck.
 */
public final class ScoreTracker {
    public static final ScoreTracker INSTANCE = new ScoreTracker();

    public boolean getMimicKilled() { return true; }
    public boolean getPrinceKilled() { return false; }
    public int getBatCount() { return 2; }
    public int getFoundSecrets() { return 17; }
    public int getCryptsCount() { return 5; }
    public int getDeathCount() { return 1; }
}
