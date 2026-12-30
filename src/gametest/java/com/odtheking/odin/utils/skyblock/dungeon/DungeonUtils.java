package com.odtheking.odin.utils.skyblock.dungeon;

/**
 * Test stand-in for Odin's Kotlin {@code object DungeonUtils} (0.3.6 for 26.2, where the bat getter is a count): a public
 * static {@code INSTANCE} with the getters Party Interop's LocalModBridge reads. Used only by 1202-logic-interopcheck.
 */
public final class DungeonUtils {
    public static final DungeonUtils INSTANCE = new DungeonUtils();

    public boolean getMimicKilled() { return false; }
    public boolean getPrinceKilled() { return true; }
    public int getBatKilled() { return 1; }
    public boolean getBloodDone() { return false; }
    public int getSecretCount() { return 9; }
    public int getCryptCount() { return 4; }
    public int getDeathCount() { return 2; }
}
