package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch mapscan-trap-1129 (killer560, 2026-11-29, his 17:31 F7: "it didnt scan that room for a very long time figure
 * out why"). Hypixel sent the chunk under Old Trap's center column 19 s after the run started; the world scan, which only
 * read the grid every 250 ms, then had to wait for its next pass on top of that. The mod now reads a cell on the tick its
 * chunk arrives ({@code LiveMapFeature.onChunkArrived}, called from the chunk packet).
 * <ul>
 *   <li>1129-hx-mapscan-chunkarrival: a fresh client world far from the grid, a room column built at tile 10,10 (its core
 *       mapped to Old Trap in the room database for the case), the 250 ms pass held off, then he is teleported onto it.
 *       The tile must be identified as Old Trap at most one client tick after its chunk is loaded, with the full pass
 *       never having run (the old jar never identifies it while the pass is held).</li>
 * </ul>
 * Names: 1129-hx-mapscan-chunkarrival.
 */
final class HxMapScan1129Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final int TX = 10;
    private static final int TZ = 10;
    private static final int TOP = 100;

    private HxMapScan1129Cases() {
    }

    static void register(Session s) {
        s.test("1129-hx-mapscan-chunkarrival", HxMapScan1129Cases::chunkArrival);
    }

    private static void chunkArrival(Session c) {
        int wx = -185 + TX * 16;
        int wz = -185 + TZ * 16;
        int idx = TX + TZ * 11;
        BlockPos probe = new BlockPos(wx, 70, wz);
        String me = self(c);
        Object dbBefore = null;
        try {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            // A new client world (and so an empty Chunk Cache) at the spawn far from the grid: the tile's chunk was never sent.
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.server().command("forceload add " + (wx - 3) + " " + (wz - 3) + " " + (wx + 3) + " " + (wz + 3));
            c.server().command(String.format("fill %d %d %d %d 255 %d air", wx - 2, TOP + 1, wz - 2, wx + 2, wz + 2));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", wx - 2, TOP, wz - 2, wx + 2, TOP, wz + 2));
            c.server().command(String.format("fill %d 12 %d %d %d %d stone", wx, wz, wx, TOP, wz));
            // A case before this one can leave a dungeon sidebar up: the run it began is held across the new world, and
            // the scan waits on a held run.
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            dungeon(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            c.waitUntil("the world scan running", mc -> "scanning".equals(Mod.field(MAP, "loggedScanState")), 100);
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("chunkcache.ChunkCacheManager", "isLoadedOrCached",
                    mc.level, probe)), "the tile's chunk is already on the client before the teleport");
            // The column's core, by the database's own rule, stands for Old Trap in this case only.
            int core = (Integer) Mod.staticCall(DB, "coreOfColumn",
                    (java.util.function.IntFunction<String>) y -> y <= TOP ? "minecraft:stone" : "minecraft:air");
            Object trap = ((Map<?, ?>) Mod.field(DB, "byName")).get("Old Trap");
            c.check(trap != null, "the room database has no Old Trap");
            dbBefore = Mod.field(DB, "byCoreHash");
            Map<Object, Object> db = new HashMap<>((Map<?, ?>) dbBefore);
            db.put(core, trap);
            Object dbFinal = db;
            run(c, () -> {
                Mod.setField(DB, "byCoreHash", dbFinal);
                Mod.setField(MAP, "lastScanAtMs", Long.MAX_VALUE);   // the 250 ms pass never runs from here
            });
            c.check(entry(c, idx) == null, "tile " + TX + "," + TZ + " is identified before its chunk arrived");
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.1f %d %.1f", me, wx + 0.5, TOP + 1, wz + 0.5));
            int loadedAt = -1;
            int identifiedAt = -1;
            for (int i = 0; i < 300 && identifiedAt < 0; i++) {
                c.ctx().waitTicks(1);
                int[] seen = c.onClient(mc -> new int[]{(Integer) Mod.field(MAP, "tickCounter"),
                        mc.level.isLoaded(probe) ? 1 : 0, entryOf(idx) != null ? 1 : 0});
                if (loadedAt < 0 && seen[1] == 1) {
                    loadedAt = seen[0];
                }
                if (seen[2] == 1) {
                    identifiedAt = seen[0];
                }
            }
            c.check(loadedAt >= 0, "the tile's chunk never reached the client after the teleport");
            long passAt = c.onClient(mc -> (Long) Mod.field(MAP, "lastScanAtMs"));
            c.check(passAt == Long.MAX_VALUE, "the 250 ms pass ran during the case (lastScanAtMs " + passAt + ")");
            c.check(identifiedAt >= 0, "tile " + TX + "," + TZ + " was never identified after its chunk arrived (LiveMap tick "
                    + loadedAt + ") with the 250 ms pass held off");
            Object name = c.onClient(mc -> Mod.field(entryOf(idx), "name"));
            c.check("Old Trap".equals(name), "tile identified as " + name + ", not Old Trap");
            c.check(identifiedAt - loadedAt <= 1, "identified " + (identifiedAt - loadedAt)
                    + " LiveMap ticks after its chunk arrived (at most 1)");
            c.note("chunk loaded at LiveMap tick " + loadedAt + ", Old Trap identified at tick " + identifiedAt
                    + " (" + (identifiedAt - loadedAt) + " tick(s)), full pass held off");
        } finally {
            Object dbRestore = dbBefore;
            run(c, () -> {
                if (dbRestore != null) {
                    Mod.setField(DB, "byCoreHash", dbRestore);
                }
                Mod.setField(MAP, "lastScanAtMs", 0L);
            });
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            c.server().command("forceload remove all");
            hub(c);
        }
    }

    private static Object entry(Session c, int idx) {
        return c.onClient(mc -> entryOf(idx));
    }

    private static Object entryOf(int idx) {
        return ((Object[]) Mod.field(MAP, "roomEntryGrid"))[idx];
    }
}
