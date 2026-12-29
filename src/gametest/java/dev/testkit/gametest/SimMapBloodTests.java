package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1018-map-blood-unopened (mod todo-map-blood-1018): killer560, 2026-10-18, to-do 20: "but like the light gray for blood
 * room that the funny map style uses for unopened rooms". The Blood Room behind the red door, still unopened, is drawn in
 * the plain unopened gray (undarkened), with no "?" over it. Every other room is left as it was.
 *
 * <p>Corrected the same day: grayed in both styles - Funny Map like every other unopened room (darkened), the regular map
 * in the light undarkened gray when its blood door is known.
 *
 * <p>Changed again by the owner on 2026-10-19 (mod 146ef2e1 / d287cbba, MapPainter.roomColor): "the map is not labeling
 * blood or showing it as red either for funny map". The room behind the blood door is now drawn in the BLOOD color,
 * darkened as unexplored ({@code color.darker().darker()}, then Darken Unexplored), in both styles; and a
 * Funny Map unopened room is its own type color darkened the same way. The expected colors are computed with the mod's
 * own {@code MapPainter.unexploredFill}/{@code unopenedFill} from the live config (tkdebt-1101), and the case still
 * checks the meaning: Blood reads red, Cell is not Blood's color, no "?" on Blood.
 *
 * <p>A sim floor (Entrance, Banners, Andesite, Cell, Blood) with 1015-sim-map-item-only's Hypixel-style map item,
 * plus a Blood room painted as an unopened gray square below Andesite with a red (color 18) door between them. Read from
 * what the Dungeon Map HUD draws: the Blood fill must equal the unopened gray exactly (Darken Unexplored 0.4 would make
 * it 0.6 of that), it carries no mark fills of its own, and Andesite - an ordinary unopened room - is still darkened.
 * The cheat build repeats it with Funny Map ON, where Cell (not on the item) must still be its own color darkened.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMapBloodTests implements FabricClientGameTest {

    static final String CASE = "1018-map-blood-unopened";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final int ROOM_GRID = 6;
    private static final int NORMAL = 0xFF724318;
    private static final int UNOPENED = 0xFF414141;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> Scenario.loadRoomDatabaseNow());
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "isReady"),
                1000);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);

        List<AutoCloseable> restore = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        boolean cheat = Mod.isCheat();
        SimMapItemTests.lastOrigin = null;
        try {
            ctx.runOnClient(mc -> {
                restore.add(0, Mod.with("hud.HudConfig", "AutoScale", false));
                restore.add(0, Mod.with(MAP, "Enabled", true));
                restore.add(0, Mod.with(MAP, "RoomLabels", 1));
                restore.add(0, Mod.with(MAP, "ColourByType", true));
                SimMapItemTests.tryWith(restore, MAP, "CustomCheckmarks", false);
                SimMapItemTests.tryWith(restore, MAP, "FunnyMap", false);
                try {
                    Mod.set(MAP, "setMapThemeName", "REAL");
                } catch (AssertionError oldJar) {
                    // a jar from before map-overhaul paints Real Map colors by default
                }
                restore.add(0, Mod.with(MAP, "DarkenUnopened", 0.4f));
                restore.add(0, Mod.with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", false));
                restore.add(0, Mod.with("mapping.MappingConfig", "ExtraInfoEnabled", false));
            });
            Map<Integer, String> placements = new LinkedHashMap<>();
            placements.put(1 * ROOM_GRID + 1, "Entrance");
            // Not a trap (one door): Andesite and Blood must stay reachable, and Blood a dead end behind the red door.
            placements.put(1 * ROOM_GRID + 2, "Banners");
            placements.put(1 * ROOM_GRID + 3, "Andesite");
            placements.put(2 * ROOM_GRID + 2, "Cell");      // below Banners: the Entrance has one door
            placements.put(2 * ROOM_GRID + 3, "Blood");
            SimMapItemTests.build(ctx, placements);
            ctx.waitTicks(20);

            byte[] px = SimMapItemTests.paintMap();
            SimMapItemTests.room(px, 3, 1, 63);              // Andesite opened: the room the red door is reached from
            SimMapItemTests.room(px, 2, 2, 85);              // Cell: an ordinary unopened room, with a plain door to it
            int[] e = SimMapItemTests.origin(2, 1);
            for (int y = 16; y < 20; y++) {
                for (int x = 5; x <= 10; x++) {
                    SimMapItemTests.set(px, e[0] + x, e[1] + y, 63);
                }
            }
            SimMapItemTests.room(px, 3, 2, 85);              // Blood: unopened gray, as the item shows a room not opened
            int[] o = SimMapItemTests.origin(3, 1);
            for (int y = 16; y < 20; y++) {                  // the red (18) door below Andesite, leading into it
                for (int x = 5; x <= 10; x++) {
                    SimMapItemTests.set(px, o[0] + x, o[1] + y, 18);
                }
            }
            SimMapItemTests.giveMap(ctx, px);
            Boolean calibrated = false;
            for (int i = 0; i < 60 && !Boolean.TRUE.equals(calibrated); i++) {
                ctx.waitTicks(5);
                calibrated = SimMapItemTests.hook(ctx, "livemap.MapPainter", "mapItemCalibrated");
            }
            if (!Boolean.TRUE.equals(calibrated)) {
                failures.add("the painted dungeon map was never read - the case cannot judge the map");
                return;
            }
            ctx.waitTicks(10);
            judge(ctx, failures, cheat ? "cheat, Funny Map OFF" : "legit", false);
            if (cheat) {
                ctx.runOnClient(mc -> Mod.set(MAP, "setFunnyMap", true));
                ctx.waitTicks(4);
                judge(ctx, failures, "cheat, Funny Map ON", true);
                ctx.runOnClient(mc -> Mod.set(MAP, "setFunnyMap", false));
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                for (AutoCloseable r : restore) {
                    try {
                        r.close();
                    } catch (Exception e) {
                        System.out.println("restore failed: " + e);
                    }
                }
            });
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        System.out.println("[" + CASE + "] " + (failures.isEmpty() ? "PASS" : "FAIL: " + String.join("; ", failures)));
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void judge(ClientGameTestContext ctx, List<String> failures, String tag, boolean funny) {
        List<int[]> every = SimMapItemTests.allFills(ctx);
        List<int[]> rooms = SimMapItemTests.roomFills(ctx);
        int[] r = SimMapItemTests.roomRect(3, 2);
        // The last fill drawn on the room is the one seen; roomFills drops a room drawn twice at the same size.
        Integer blood = null;
        for (int[] f : every) {
            int cx = (f[0] + f[2]) / 2;
            int cy = (f[1] + f[3]) / 2;
            if (f[2] - f[0] >= (r[2] - r[0]) / 2 && cx >= r[0] && cx < r[2] && cy >= r[1] && cy < r[3]) {
                blood = f[4];
            }
        }
        Integer andesite = SimMapItemTests.colourAt(rooms, 3, 1);
        Integer cell = SimMapItemTests.colourAt(rooms, 2, 2);
        int marks = 0;
        for (int[] f : every) {
            int w = f[2] - f[0];
            if (w < 10 * 2 && f[0] >= r[0] && f[2] <= r[2] && f[1] >= r[1] && f[3] <= r[3]) {
                marks++;
            }
        }
        System.out.println(String.format(Locale.ROOT, "[%s] %s: Blood %s, Andesite %s, Cell %s, %d small fill(s) on Blood",
                CASE, tag, SimMapItemTests.hexOrNone(blood), SimMapItemTests.hexOrNone(andesite),
                SimMapItemTests.hexOrNone(cell), marks));
        int[] want = ctx.computeOnClient(mc -> {
            Object cfg = Mod.cfg(MAP);
            int bloodColor = (Integer) Mod.call(cfg, "getColorBlood");
            int normal = (Integer) Mod.staticCall("livemap.MapPainter", "typeColor", "NORMAL", cfg);
            return new int[]{(Integer) Mod.staticCall("livemap.MapPainter", "unexploredFill", bloodColor, cfg),
                    (Integer) Mod.staticCall("livemap.MapPainter", "unexploredFill", normal, cfg),
                    (Integer) Mod.staticCall("livemap.MapPainter", "unopenedFill", cfg)};
        });
        if (blood == null || blood != want[0]) {
            failures.add(tag + ": the unopened Blood Room is " + SimMapItemTests.hexOrNone(blood) + ", want "
                    + SimMapItemTests.hexOrNone(want[0]) + " (the Blood color, darkened as unexplored - owner 2026-10-19)");
        } else if (((blood >> 16) & 0xFF) <= Math.max((blood >> 8) & 0xFF, blood & 0xFF)) {
            failures.add(tag + ": the unopened Blood Room " + SimMapItemTests.hexOrNone(blood) + " does not read red");
        }
        if (!funny && marks != 0) {
            failures.add(tag + ": " + marks + " mark fill(s) drawn on the unopened Blood Room (a \"?\")");
        }
        int wantCell = funny ? want[1] : want[2];
        if (cell == null || cell != wantCell || (blood != null && cell.intValue() == blood.intValue())) {
            failures.add(tag + ": an ordinary unopened room (Cell) is " + SimMapItemTests.hexOrNone(cell) + ", want "
                    + SimMapItemTests.hexOrNone(wantCell) + " - only the blood room changes");
        }
    }
}
