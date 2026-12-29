package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import static dev.testkit.gametest.SimKit.copyDir;

/**
 * floorsize-del-1209: the "Floor Size" chat line and its samples file are gone. The sim floor is entered and ticked 400
 * times, and neither chat nor the mod's log may carry a Floor Size line; an old samples file moves into retired/.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimNoFloorSizeChatTests implements FabricClientGameTest {

    private static final String NAME = "1209-sim-no-floorsize-chat";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String OLD_FILE = "killer560smod-floor-sizes.json";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (copyDir(Path.of(ModUnderTest.instanceConfig(Machine.roomsConfigDir(), "killer560smod-rooms")).resolveSibling("killer560smod-roomdata").toString(),
                "killer560smod-roomdata", "") == 0) {
            Scenario.skipped(NAME, "needs the room database");
            return;
        }
        LogTap.install();

        // The old samples file is planted where it used to live, then the migration runs.
        Path root = (Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "root");
        Path planted = root.resolve("dungeons/map").resolve(OLD_FILE);
        ctx.runOnClient(mc -> {
            try {
                Files.createDirectories(planted.getParent());
                Files.writeString(planted, "[{\"floor\":\"F7\",\"rooms\":12}]");
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "migrateAll");
        });
        Path retired = root.resolve("retired").resolve(OLD_FILE);
        if (Files.exists(planted) || !Files.exists(retired)) {
            throw new AssertionError("old floor-sizes file not moved to retired/: left=" + Files.exists(planted)
                    + " retired=" + Files.exists(retired));
        }

        ctx.runOnClient(mc -> Scenario.loadRoomDatabaseNow());
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "isReady"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter",
                new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(100);
        long mark = LogTap.mark();
        ctx.waitTicks(400);
        List<String> lines = LogTap.since(mark);
        long hits = lines.stream().filter(l -> l.contains("Floor Size") || l.contains("[FloorSize]")).count();
        boolean inSim = ctx.computeOnClient(mc -> mc.level != null);
        if (!inSim) {
            throw new AssertionError("left the sim floor during the wait, the check proves nothing");
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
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
        if (hits != 0) {
            throw new AssertionError(hits + " Floor Size line(s) in 400 ticks of a sim F7 floor");
        }
        System.out.println("[" + NAME + "] PASS - no Floor Size line in 400 ticks of a sim F7 floor ("
                + lines.size() + " lines read), old samples file moved to retired/");
    }
}
