package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;

import java.util.HashSet;
import java.util.Set;

/**
 * Hides cells of a published sim floor from the mod's map and gives them back later. The sim hands the whole floor over at
 * once; on Hypixel a cell is read when its chunk comes. What a revealed cell holds is exactly what the sim published; an
 * empty one is marked "read and nothing there", as the world scan marks it. Client thread only.
 */
final class SimReveal {
    private static final String MAP = "com.killer560.hub.livemap.LiveMapFeature";
    private static final int G = 11;

    private final Object[] grid = (Object[]) Mod.field(MAP, "grid");
    private final Object[] entries = (Object[]) Mod.field(MAP, "roomEntryGrid");
    private final int[] rotation = (int[]) Mod.field(MAP, "rotationGrid");
    private final boolean[] empty = (boolean[]) Mod.field(MAP, "seenEmpty");
    private final Object[] wasGrid = grid.clone();
    private final Object[] wasEntries = entries.clone();
    private final int[] wasRotation = rotation.clone();
    private final Object unknown;
    final Set<Integer> hidden = new HashSet<>();

    SimReveal() {
        unknown = ((Class<?>) grid.getClass().getComponentType()).getEnumConstants()[0];
        if (!"UNKNOWN".equals(String.valueOf(unknown))) {
            throw new AssertionError("LiveMapFeature.Tile's first value is " + unknown + ", not UNKNOWN");
        }
    }

    boolean isDoor(int idx) {
        return wasGrid[idx].toString().startsWith("DOOR");
    }

    boolean isRoom(int idx) {
        return wasGrid[idx].toString().equals("ROOM");
    }

    void hide(int idx) {
        if (hidden.add(idx)) {
            grid[idx] = unknown;
            entries[idx] = null;
            rotation[idx] = -1;
            empty[idx] = false;
            dirty();
        }
    }

    void show(int idx) {
        if (hidden.remove(idx)) {
            grid[idx] = wasGrid[idx];
            entries[idx] = wasEntries[idx];
            rotation[idx] = wasRotation[idx];
            empty[idx] = wasGrid[idx] == unknown;
            dirty();
        }
    }

    void showAll() {
        for (int i : Set.copyOf(hidden)) {
            show(i);
        }
    }

    /** Gives back every hidden cell whose probe column's chunk is within {@code chunks} of his chunk. */
    void showNear(Minecraft mc, int chunks) {
        if (mc.player == null) {
            return;
        }
        int px = mc.player.blockPosition().getX() >> 4;
        int pz = mc.player.blockPosition().getZ() >> 4;
        for (int i : Set.copyOf(hidden)) {
            if (Math.max(Math.abs((-185 + 16 * (i % G) >> 4) - px), Math.abs((-185 + 16 * (i / G) >> 4) - pz)) <= chunks) {
                show(i);
            }
        }
    }

    private static void dirty() {
        Mod.setField(MAP, "groupsDirty", true);
        Mod.setField(MAP, "mapVersion", (Integer) Mod.field(MAP, "mapVersion") + 1);
    }
}
