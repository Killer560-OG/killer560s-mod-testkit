package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch aclt-corner-1223: a room's rotation marker sits on a roof corner that lies in the NEXT chunk over from the
 * tile's own, so the world scan's first look for it often comes before that chunk does. It then looked again only a second
 * later (his 12-03..05 runs: 127 rooms found exactly one retry late), and until then the room had no start node, no trip
 * planned ahead and no end to an EXPLORE visit.
 * <ul>
 *   <li>1223-hx-mapscan-corner-late: a fresh client world far from the grid and two one-tile rooms with their marker on the
 *       far corner: tile 4,4 (marker chunk inside the grid) and tile 10,10 (marker chunk one past the grid's edge). He is
 *       moved toward them a chunk at a time, so each room's own chunk comes first and is looked at without its marker, and
 *       the marker's chunk some ticks later. Each rotation must be known at most one client tick after its marker's chunk
 *       is loaded (the old jar: up to a second).</li>
 * </ul>
 * Names: 1223-hx-mapscan-corner-late.
 */
final class HxMapScan1223Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final int[] TILES = {4, 10};
    private static final int TOP = 100;
    private static final int FLOOR = 150;
    /** Client ticks he stands at each step: the marker's chunk comes this long after the room's own. */
    private static final int STEP_TICKS = 7;

    private HxMapScan1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-mapscan-corner-late", HxMapScan1223Cases::cornerLate);
    }

    private static BlockPos center(int tile) {
        return new BlockPos(-185 + tile * 16, TOP, -185 + tile * 16);
    }

    private static BlockPos marker(int tile) {
        return center(tile).offset(15, 0, 15);
    }

    private static void fill(Session c, BlockPos a, BlockPos b, String block) {
        c.server().command(String.format(Locale.ROOT, "fill %d %d %d %d %d %d %s", a.getX(), a.getY(), a.getZ(), b.getX(),
                b.getY(), b.getZ(), block));
    }

    private static void cornerLate(Session c) {
        String me = self(c);
        // The test's own teleports land him on pads whose chunk the client does not have yet; the scan sends nothing.
        dev.testkit.gametest.Scenario.acceptedFlag = l -> l.contains("GroundSpoof");
        try {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            // A new client world (and so an empty Chunk Cache) at the spawn far from the grid: no chunk of it was ever sent.
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            for (int t : TILES) {
                BlockPos m = marker(t);
                c.server().command(String.format(Locale.ROOT, "forceload add %d %d %d %d", center(t).getX() - 1,
                        center(t).getZ() - 1, m.getX() + 1, m.getZ() + 1));
                for (BlockPos p : List.of(center(t), m)) {
                    fill(c, p.offset(-1, 1, -1), new BlockPos(p.getX() + 1, 255, p.getZ() + 1), "air");
                    fill(c, p.offset(-1, 0, -1), p.offset(1, 0, 1), "air");
                }
                fill(c, new BlockPos(center(t).getX(), 12, center(t).getZ()), center(t), "stone");
                fill(c, m, m, "blue_terracotta");
            }
            for (int ch = -20; ch <= 0; ch++) {
                int at = ch * 16 + 3;
                c.server().command(String.format(Locale.ROOT, "forceload add %d %d", at, at));
                fill(c, new BlockPos(at - 1, FLOOR, at - 1), new BlockPos(at + 1, FLOOR, at + 1), "stone");
            }
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            dungeon(c);
            c.waitUntil("the world scan running", mc -> "scanning".equals(Mod.field(MAP, "loggedScanState")), 100);
            for (int t : TILES) {
                c.check(!c.onClient(mc -> mc.level.isLoaded(center(t))), "tile " + t + "," + t + "'s chunk is already on the client");
                c.check(rotation(c, t) < 0, "tile " + t + "," + t + " has a rotation before its chunk arrived");
            }
            long mark = LogTap.mark();
            int[] looked = {-1, -1};
            int[] came = {-1, -1};
            int[] known = {-1, -1};
            for (int ch = -20; ch <= 0 && (known[0] < 0 || known[1] < 0); ch++) {
                double at = ch * 16 + 3.5;
                c.server().command(String.format(Locale.ROOT, "tp %s %.1f %d %.1f", me, at, FLOOR + 1, at));
                for (int i = 0; i < STEP_TICKS; i++) {
                    c.ctx().waitTicks(1);
                    for (int r = 0; r < TILES.length; r++) {
                        int t = TILES[r];
                        int[] now = c.onClient(mc -> new int[]{(Integer) Mod.field(MAP, "tickCounter"),
                                mc.level.isLoaded(marker(t)) ? 1 : 0, rotationOf(t)});
                        if (looked[r] < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains(
                                "No blue-terracotta corner marker for room at cell (" + t + "," + t + ")"))) {
                            looked[r] = now[0];
                        }
                        if (came[r] < 0 && now[1] == 1) {
                            came[r] = now[0];
                        }
                        if (known[r] < 0 && now[2] >= 0) {
                            known[r] = now[0];
                        }
                    }
                }
            }
            // The last room's retry can still be running when he is at the last step.
            for (int i = 0; i < 40 && known[1] < 0; i++) {
                c.ctx().waitTicks(1);
                if (rotation(c, TILES[1]) >= 0) {
                    known[1] = c.onClient(mc -> (Integer) Mod.field(MAP, "tickCounter"));
                }
            }
            StringBuilder late = new StringBuilder();
            for (int r = 0; r < TILES.length; r++) {
                int t = TILES[r];
                String room = "tile " + t + "," + t;
                c.check(looked[r] >= 0 && came[r] > looked[r], room + ": its marker's chunk (LiveMap tick " + came[r]
                        + ") did not come after a look without it (" + looked[r] + ") - nothing to test");
                c.check(known[r] >= 0, room + ": its rotation was never found (marker chunk at tick " + came[r] + ")");
                c.note(room + ": looked without the marker at tick " + looked[r] + ", its chunk came at " + came[r]
                        + ", rotation known at " + known[r] + " (" + (known[r] - came[r]) + " tick(s))");
                BlockPos m = marker(t);
                int[] got = c.onClient(mc -> new int[]{rotationOf(t), ((int[]) Mod.field(MAP, "clayXGrid"))[t + t * 11],
                        ((int[]) Mod.field(MAP, "clayZGrid"))[t + t * 11]});
                c.check(got[0] == 180 && got[1] == m.getX() && got[2] == m.getZ(), room + ": rotation " + got[0] + " at "
                        + got[1] + "," + got[2] + ", not 180 at " + m.getX() + "," + m.getZ());
                if (known[r] - came[r] > 1) {
                    late.append(late.length() == 0 ? "" : "; ").append(room).append(" ").append(known[r] - came[r]).append(" ticks");
                }
            }
            c.check(late.length() == 0, "the rotation was known only this long after its marker's chunk came: " + late
                    + " (at most 1)");
        } finally {
            c.server().command(String.format(Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            for (int t : TILES) {
                fill(c, marker(t), marker(t), "air");
                fill(c, new BlockPos(center(t).getX(), 12, center(t).getZ()), center(t), "air");
            }
            for (int ch = -20; ch <= 0; ch++) {
                int at = ch * 16 + 3;
                fill(c, new BlockPos(at - 1, FLOOR, at - 1), new BlockPos(at + 1, FLOOR, at + 1), "air");
            }
            c.server().command("forceload remove all");
            hub(c);
        }
    }

    private static int rotation(Session c, int tile) {
        return c.onClient(mc -> rotationOf(tile));
    }

    private static int rotationOf(int tile) {
        return ((int[]) Mod.field(MAP, "rotationGrid"))[tile + tile * 11];
    }
}
