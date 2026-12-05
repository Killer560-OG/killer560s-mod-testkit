package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod branch mapstale-1203 (his F7 run 12-03 11:05 PM): after a server transfer into a SECOND dungeon the Live Map kept the first
 * one's rooms and added the new one's doors on top, because a held run (left mid-run, not yet judged as a rejoin or another run)
 * kept the grid while the world scan already read the new world into it. Here a run is armed, left, and the new world's sidebar
 * still shows the old run's text (undecided): the column of a room loaded there must NOT be read into the held grid; once the
 * run is judged another one the grid resets and the column reads at once.
 */
final class HxMapStale1203Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String RUN = "secrets.DungeonRun";
    private static final String DB = "roomdatabase.RoomDatabase";
    private static final int TX = 10;
    private static final int TZ = 10;
    private static final int TOP = 100;
    private static final int WX = -185 + TX * 16;
    private static final int WZ = -185 + TZ * 16;
    private static final int IDX = TX + TZ * 11;

    private HxMapStale1203Cases() {
    }

    static void register(Session s) {
        s.test("1203-hx-mapstale-held-transfer", HxMapStale1203Cases::held);
    }

    private static Object entryOf() {
        return ((Object[]) Mod.field(MAP, "roomEntryGrid"))[IDX];
    }

    private static void held(Session c) {
        String me = self(c);
        Object dbBefore = null;
        try (Settings set = HxRejoin1111Cases.settings(c)) {
            HxRejoin1111Cases.pad(c);
            c.server().command("forceload add " + (WX - 3) + " " + (WZ - 3) + " " + (WX + 3) + " " + (WZ + 3));
            c.server().command(String.format("fill %d %d %d %d 255 %d air", WX - 2, TOP + 1, WZ - 2, WX + 2, WZ + 2));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", WX - 2, TOP, WZ - 2, WX + 2, TOP, WZ + 2));
            c.server().command(String.format("fill %d 12 %d %d %d %d stone", WX, WZ, WX, TOP, WZ));
            int[] before = HxRejoin1111Cases.armRun(c);
            c.check(dev.testkit.gametest.Scenario.ensureRoomDatabase(c.ctx()) > 0, "no saved room database to copy in");
            int core = (Integer) Mod.staticCall(DB, "coreOfColumn",
                    (java.util.function.IntFunction<String>) y -> y <= TOP ? "minecraft:stone" : "minecraft:air");
            Object trap = ((Map<?, ?>) Mod.field(DB, "byName")).get("Old Trap");
            c.check(trap != null, "the room database has no Old Trap");
            dbBefore = Mod.field(DB, "byCoreHash");
            Map<Object, Object> db = new HashMap<>((Map<?, ?>) dbBefore);
            db.put(core, trap);
            Object dbFinal = db;
            run(c, () -> Mod.setField(DB, "byCoreHash", dbFinal));

            // The transfer: a new world, the sidebar still the old run's text, so the run is held and undecided.
            HxRejoin1111Cases.awayAndBack(c, WX + 0.5, TOP + 1, WZ + 0.5);
            HxRejoin1111Cases.board(c, HxRejoin1111Cases.SERVER_LINE, "01m 23s");
            c.waitUntil("a dungeon floor in the new world", mc -> "F7".equals(Mod.staticCall("secrets.DungeonState", "getFloor")), 100);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(RUN, "holding")), "the run is not held in the new world: " + c.onClient(mc -> (String) Mod.staticCall(RUN, "describe")));
            c.waitUntil("the column's chunk on the client", mc -> mc.level != null && mc.level.isLoaded(new BlockPos(WX, 70, WZ)), 200);
            c.ctx().waitTicks(40);
            c.check(c.onClient(mc -> entryOf()) == null, "the held grid took the new world's room before the run was judged");
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(RUN, "holding")), "the run was judged too early to prove anything");

            // Judged another run: the grid resets and the new world reads at once.
            HxRejoin1111Cases.board(c, "§710/04/26 §8m99ZZ", "00m 05s");
            c.waitUntil("DungeonRun dropped the held run", mc -> (Integer) Mod.staticCall(RUN, "generation") != before[1], 100);
            c.waitUntil("the new world's room read after the drop", mc -> entryOf() != null, 200);
            Object name = c.onClient(mc -> Mod.field(entryOf(), "name"));
            c.check("Old Trap".equals(name), "tile identified as " + name + ", not Old Trap");
            int gen = c.onClient(mc -> (Integer) Mod.staticCall(MAP, "resetGeneration"));
            c.check(gen != before[0], "map generation unchanged after the held run was dropped: " + gen);
            c.note("held and undecided: not read; dropped: grid reset (gen " + before[0] + " -> " + gen + "), read as " + name);
        } finally {
            Object dbRestore = dbBefore;
            run(c, () -> {
                if (dbRestore != null) {
                    Mod.setField(DB, "byCoreHash", dbRestore);
                }
            });
            c.server().command(String.format(Locale.ROOT, "tp %s -59.5 100 -59.5", me));
            c.server().command("forceload remove all");
            HxRejoin1111Cases.cleanup(c);
        }
    }
}
