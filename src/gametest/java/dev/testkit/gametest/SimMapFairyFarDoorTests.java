package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1213-map-fairy-far-wither (mod mapfairydoor-1213), killer560 12-13: "the end of fairy touching wizard has a wither door.
 * but it isnt shown." The Dungeon Map painted EVERY shut wither door beside the Fairy room in the Fairy pink, so the real
 * wither door out of Fairy (on toward Blood) never read as one.
 *
 * <p>Sim floor Entrance (1,1) - Banners (2,1) - Fairy (2,2) - Andesite (3,2), a coal block in the Fairy | Andesite doorway.
 * Read from what the Dungeon Map HUD draws (cheat jar, Funny Map, Real Map colors): the Banners | Fairy door (the way in)
 * stays the Fairy pink, and the Fairy | Andesite door is the wither door's #000000. Cheat only (Funny Map, world scan).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMapFairyFarDoorTests implements FabricClientGameTest {

    private static final String NAME = "1213-map-fairy-far-wither";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final int ROOM_GRID = 6;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "cheat build only: Funny Map and the world door scan");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> Scenario.loadRoomDatabaseNow());
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "isReady"),
                1000);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        List<AutoCloseable> restore = new ArrayList<>();
        SimMapItemTests.lastOrigin = null;
        Report.caseStarted(NAME);
        String verdict = null;
        boolean pass = false;
        try {
            ctx.runOnClient(mc -> {
                restore.add(0, Mod.with("hud.HudConfig", "AutoScale", false));
                restore.add(0, Mod.with(MAP, "Enabled", true));
                restore.add(0, Mod.with(MAP, "RoomLabels", 0));
                restore.add(0, Mod.with(MAP, "ColourByType", true));
                SimMapItemTests.tryWith(restore, MAP, "CustomCheckmarks", false);
                SimMapItemTests.tryWith(restore, MAP, "FunnyMap", true);
                SimMapItemTests.tryWith(restore, MAP, "WitherDoorOutline", false);
                Mod.set(MAP, "setMapThemeName", "REAL");
                restore.add(0, Mod.with(MAP, "DarkenUnopened", 0f));
                restore.add(0, Mod.with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", false));
                restore.add(0, Mod.with("mapping.MappingConfig", "ExtraInfoEnabled", false));
                restore.add(0, Mod.with("livemap.predict.PredictiveRoomsConfig", "Enabled", false));
            });
            Map<Integer, String> placements = new LinkedHashMap<>();
            placements.put(1 * ROOM_GRID + 1, "Entrance");
            placements.put(1 * ROOM_GRID + 2, "Banners");
            placements.put(2 * ROOM_GRID + 2, "Fairy");
            placements.put(2 * ROOM_GRID + 3, "Andesite");
            SimMapItemTests.build(ctx, placements);
            ctx.waitTicks(20);

            int inCell = SimMapDoorColorTests.cell(2, 1, false);  // Banners over Fairy: the way in
            int farCell = SimMapDoorColorTests.cell(2, 2, true);  // Fairy | Andesite: on, out of Fairy
            BlockPos coal = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                    new Class<?>[]{int.class}, new Object[]{farCell}));
            AtomicReference<String> placed = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    ServerLevel level = (ServerLevel) server.getPlayerList().getPlayers().get(0).level();
                    level.setBlockAndUpdate(coal, net.minecraft.world.level.block.Blocks.COAL_BLOCK.defaultBlockState());
                    placed.set("ok");
                });
            });
            ctx.waitFor(mc -> placed.get() != null, 200);
            ctx.waitFor(mc -> !(mc.level.getChunkAt(coal) instanceof net.minecraft.world.level.chunk.EmptyLevelChunk), 2400);
            ctx.waitFor(mc -> !mc.level.getBlockState(coal).isAir(), 200);

            byte[] px = new byte[128 * 128];
            SimMapItemTests.room(px, 1, 1, 30);
            SimMapItemTests.door(px, 2, 2, 119);
            SimMapItemTests.giveMap(ctx, px);
            Boolean calibrated = false;
            for (int i = 0; i < 60 && !Boolean.TRUE.equals(calibrated); i++) {
                ctx.waitTicks(5);
                calibrated = SimMapItemTests.hook(ctx, "livemap.MapPainter", "mapItemCalibrated");
            }
            // The layout must hold the far door as a shut wither door, or the drawing proves nothing.
            String premise = "";
            for (int i = 0; i < 40; i++) {
                premise = ctx.computeOnClient(mc -> {
                    Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
                    return Mod.call(layout, "doorType", farCell) + "/" + Mod.call(layout, "isLocked", farCell) + "/"
                            + Mod.call(layout, "isDoor", inCell);
                });
                if (premise.equals("2/true/true")) {
                    break;
                }
                ctx.waitTicks(5);
            }
            ctx.waitTicks(10);
            List<int[]> fills = SimMapItemTests.allFills(ctx);
            int[] o = SimMapItemTests.lastOrigin;
            if (!Boolean.TRUE.equals(calibrated) || o == null || !premise.equals("2/true/true")) {
                verdict = "PREMISE not met: map read " + calibrated + ", Entrance drawn " + (o != null)
                        + ", far door type/locked/way-in door " + premise + " (want 2/true/true)";
            } else {
                Integer fairyRoom = SimMapDoorColorTests.at(fills, SimMapDoorColorTests.roomCentre(o, 2, 2), true);
                Integer inDoor = SimMapDoorColorTests.at(fills, SimMapDoorColorTests.gapCentre(o, 2, 1, false), false);
                Integer farDoor = SimMapDoorColorTests.at(fills, SimMapDoorColorTests.gapCentre(o, 2, 2, true), false);
                pass = fairyRoom != null && inDoor != null && inDoor.equals(fairyRoom)
                        && SimMapDoorColorTests.pinkish(inDoor) && farDoor != null && farDoor == 0xFF000000;
                verdict = String.format(Locale.ROOT, "Fairy room %s; door into Fairy %s (want the room's pink); wither "
                                + "door out of Fairy %s (want #FF000000)", SimMapItemTests.hexOrNone(fairyRoom),
                        SimMapItemTests.hexOrNone(inDoor), SimMapItemTests.hexOrNone(farDoor));
            }
        } catch (Throwable t) {
            verdict = "scenario threw: " + t;
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                for (AutoCloseable r : restore) {
                    try {
                        r.close();
                    } catch (Exception e) {
                        System.out.println("[" + NAME + "] restore failed: " + e);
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
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + verdict);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", verdict, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(NAME + ": " + verdict);
        }
    }
}
