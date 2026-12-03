package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch mapgrid-transfer-1202: after "Sending to server" the Live Map's old grid took the NEXT dungeon's map cells for
 * up to a second before the world change reset it (3 of 289 recorded floors). The scan now waits from that line to the
 * world change. Here a room column (Old Trap by the database rule, as in 1129-hx-mapscan-chunkarrival) is loaded in the
 * old world AFTER the line: it must stay unidentified, and after the world change the new floor must read it at once.
 * <ul>
 *   <li>1202-hx-mapgrid-transfer-requeue: the world change lands in a dungeon again (same-floor requeue).</li>
 *   <li>1202-hx-mapgrid-transfer-hop: the world change is a hub hop (no dungeon), then a dungeon again.</li>
 * </ul>
 */
final class HxMapGridTransfer1202Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final int TX = 10;
    private static final int TZ = 10;
    private static final int TOP = 100;
    private static final int WX = -185 + TX * 16;
    private static final int WZ = -185 + TZ * 16;
    private static final int IDX = TX + TZ * 11;
    private static final String LINE = "Sending to server mini1AB...";

    private HxMapGridTransfer1202Cases() {
    }

    static void register(Session s) {
        s.test("1202-hx-mapgrid-transfer-requeue", c -> body(c, false));
        s.test("1202-hx-mapgrid-transfer-hop", c -> body(c, true));
    }

    private static Object entryOf() {
        return ((Object[]) Mod.field(MAP, "roomEntryGrid"))[IDX];
    }

    private static void body(Session c, boolean hop) {
        String me = self(c);
        Object dbBefore = null;
        try {
            run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
            hub(c);
            HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
            c.server().command("forceload add " + (WX - 3) + " " + (WZ - 3) + " " + (WX + 3) + " " + (WZ + 3));
            c.server().command(String.format("fill %d %d %d %d 255 %d air", WX - 2, TOP + 1, WZ - 2, WX + 2, WZ + 2));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", WX - 2, TOP, WZ - 2, WX + 2, TOP, WZ + 2));
            c.server().command(String.format("fill %d 12 %d %d %d %d stone", WX, WZ, WX, TOP, WZ));
            dungeon(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            c.waitUntil("the world scan running", mc -> "scanning".equals(Mod.field(MAP, "loggedScanState")), 100);
            int core = (Integer) Mod.staticCall(DB, "coreOfColumn",
                    (java.util.function.IntFunction<String>) y -> y <= TOP ? "minecraft:stone" : "minecraft:air");
            Object trap = ((Map<?, ?>) Mod.field(DB, "byName")).get("Old Trap");
            c.check(trap != null, "the room database has no Old Trap");
            dbBefore = Mod.field(DB, "byCoreHash");
            Map<Object, Object> db = new HashMap<>((Map<?, ?>) dbBefore);
            db.put(core, trap);
            Object dbFinal = db;
            run(c, () -> Mod.setField(DB, "byCoreHash", dbFinal));
            c.check(c.onClient(mc -> entryOf()) == null, "the tile is identified before anything was sent");

            c.hx().chat(LINE);
            c.ctx().waitTicks(5);
            // The next dungeon's cells reach the old world: the column's chunk arrives, with ample time for the 250 ms pass.
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.1f %d %.1f", me, WX + 0.5, TOP + 1, WZ + 0.5));
            c.waitUntil("the column's chunk on the client", mc -> mc.level != null && mc.level.isLoaded(new BlockPos(WX, 70, WZ)), 200);
            c.ctx().waitTicks(30);
            Object during = c.onClient(mc -> entryOf());
            c.check(during == null, "the old grid took the next dungeon's cell after \"Sending to server\"");

            if (hop) {
                HxRejoin1111Cases.awayAndBack(c, -419.5, 151, -419.5);
                int left = c.onClient(mc -> (Integer) Mod.field(MAP, "transferTick"));
                c.check(left == -1, "the transfer wait outlived the world change (" + left + ")");
                dungeon(c);
                c.server().command(String.format(java.util.Locale.ROOT, "tp %s %.1f %d %.1f", me, WX + 0.5, TOP + 1, WZ + 0.5));
            } else {
                HxRejoin1111Cases.awayAndBack(c, WX + 0.5, TOP + 1, WZ + 0.5);
                dungeon(c);
            }
            c.waitUntil("the new floor's tile read after the world change", mc -> entryOf() != null, 200);
            Object name = c.onClient(mc -> Mod.field(entryOf(), "name"));
            c.check("Old Trap".equals(name), "tile identified as " + name + ", not Old Trap");
            c.check(c.onClient(mc -> (Integer) Mod.field(MAP, "transferTick")) == -1, "the transfer wait never ended");
            c.note((hop ? "hub hop" : "requeue") + ": held while waiting, read after the world change as " + name);
        } finally {
            Object dbRestore = dbBefore;
            run(c, () -> {
                if (dbRestore != null) {
                    Mod.setField(DB, "byCoreHash", dbRestore);
                }
                try {
                    Mod.setField(MAP, "transferTick", -1);
                } catch (Throwable originJar) { // a jar without the fix has no such field
                }
            });
            c.server().command(String.format(java.util.Locale.ROOT, "tp %s -419.5 151 -419.5", me));
            c.server().command("forceload remove all");
            hub(c);
        }
    }
}
