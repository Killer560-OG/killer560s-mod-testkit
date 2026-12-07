package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch icefillid-1203 (killer560's 12-03 11:19 AM F7: the live map never identified Ice Fill, so Auto Routes, Auto
 * Ice Fill and the puzzle dispatcher did nothing there). Ice Fill's floor layouts change single blocks in the tile's
 * center column, and Hypixel produced a core the room database never listed (640497648, one block from a known one).
 * <ul>
 *   <li>1203-hx-mapscan-icefill-variant: a room column at tile 10,10 one block (y 72) off the core the database maps to
 *       Ice Fill. The tile must be identified as Ice Fill (the old jar logs "no room database match" and never
 *       identifies it), and the real database must now list 640497648 as Ice Fill.</li>
 * </ul>
 * Names: 1203-hx-mapscan-icefill-variant.
 */
final class HxMapScan1203Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final int TX = 10;
    private static final int TZ = 10;
    private static final int TOP = 100;

    private HxMapScan1203Cases() {
    }

    static void register(Session s) {
        s.test("1203-hx-mapscan-icefill-variant", HxMapScan1203Cases::icefillVariant);
    }

    private static void icefillVariant(Session c) {
        int wx = -185 + TX * 16;
        int wz = -185 + TZ * 16;
        int idx = TX + TZ * 11;
        String me = self(c);
        Object dbBefore = null;
        try {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.server().command("forceload add " + (wx - 3) + " " + (wz - 3) + " " + (wx + 3) + " " + (wz + 3));
            c.server().command(String.format("fill %d %d %d %d 255 %d air", wx - 2, TOP + 1, wz - 2, wx + 2, wz + 2));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", wx - 2, TOP, wz - 2, wx + 2, TOP, wz + 2));
            c.server().command(String.format("fill %d 12 %d %d %d %d stone", wx, wz, wx, TOP, wz));
            c.server().command(String.format("setblock %d 72 %d air", wx, wz));   // the layout the database never saw
            dungeon(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            c.waitUntil("the world scan running", mc -> "scanning".equals(Mod.field(MAP, "loggedScanState")), 100);
            // The database's Ice Fill is mapped to the column WITHOUT the air gap, so the world's column is one block off it.
            int known = (Integer) Mod.staticCall(DB, "coreOfColumn",
                    (java.util.function.IntFunction<String>) y -> y <= TOP ? "minecraft:stone" : "minecraft:air");
            Object iceFill = ((Map<?, ?>) Mod.field(DB, "byName")).get("Ice Fill");
            c.check(iceFill != null, "the room database has no Ice Fill");
            dbBefore = Mod.field(DB, "byCoreHash");
            Map<Object, Object> db = new HashMap<>((Map<?, ?>) dbBefore);
            db.put(known, iceFill);
            Object dbFinal = db;
            run(c, () -> Mod.setField(DB, "byCoreHash", dbFinal));
            c.check(c.onClient(mc -> ((Object[]) Mod.field(MAP, "roomEntryGrid"))[idx]) == null,
                    "tile " + TX + "," + TZ + " is identified before the player is near");
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.1f %d %.1f", me, wx + 0.5, TOP + 1, wz + 0.5));
            Object name = null;
            for (int i = 0; i < 300 && name == null; i++) {
                c.ctx().waitTicks(1);
                name = c.onClient(mc -> {
                    Object e = ((Object[]) Mod.field(MAP, "roomEntryGrid"))[idx];
                    return e == null ? null : Mod.field(e, "name");
                });
            }
            c.check("Ice Fill".equals(name), "tile " + TX + "," + TZ + " one block off Ice Fill's core was identified as " + name
                    + " (wanted Ice Fill)");
            Object real = c.onClient(mc -> {
                Object e = Mod.staticCall(DB, "lookup", 640497648);
                return e == null ? null : Mod.field(e, "name");
            });
            c.check("Ice Fill".equals(real) , "the database does not list core 640497648 as Ice Fill (" + real + ")");
            c.note("one-block variant identified as " + name + "; core 640497648 -> " + real);
        } finally {
            Object dbRestore = dbBefore;
            run(c, () -> {
                if (dbRestore != null) {
                    Mod.setField(DB, "byCoreHash", dbRestore);
                }
            });
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            c.server().command("forceload remove all");
            hub(c);
        }
    }
}
