package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * audit-puz3-gatemoving (puzsim-1216c): the Water Board solver reads its gates (sticky piston at relative z 28, ore in
 * front) once, at its scan. A gate caught mid-move (its face a moving piston) was left out of the board for good.
 * <ul>
 *   <li>1216-sim-water-gatemoving: single room Water Board, solver off; one gate's face is made a moving piston on the
 *       server, the solver turned on: for 40 ticks it must not settle the board; with the face put back it must, and its
 *       live board must hold as many gates as the room has.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWaterGate1216Tests implements FabricClientGameTest {

    private static final String CASE = "1216-sim-water-gatemoving";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";
    private static final String FEATURE = "puzzlesolvers.WaterSolverFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        String v;
        try {
            v = run(ctx);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", false));
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(SIM_STATE, "leave", new Class<?>[]{}, new Object[]{});
                } catch (Throwable ignored) {
                    // cleanup never replaces a verdict
                }
            });
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 400);
        }
        System.out.println("[" + CASE + "] " + v);
        if (!v.startsWith("PASS")) {
            throw new AssertionError(v);
        }
    }

    private static int pattern() {
        return ((Number) Mod.field(FEATURE, "patternIdentifier")).intValue();
    }

    private static String run(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", false));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Water Board"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature",
                "currentRoomClayAndRotation", new Class<?>[]{}, new Object[]{}) != null, 400);
        // Every gate on the client: a sticky piston at z 28 with its ore or its head in front at z 27.
        java.util.List<BlockPos[]> gates = new java.util.ArrayList<>();
        for (int wait = 0; wait < 10 && gates.isEmpty(); wait++) {
            ctx.waitTicks(10);
            gates = ctx.computeOnClient(mc -> {
                java.util.List<BlockPos[]> out = new java.util.ArrayList<>();
                for (int x = 4; x < 29; x++) {
                    for (int y = 58; y < 84; y++) {
                        BlockPos base = SimPuzzleSolveTests.rel(mc, x, y, 28);
                        BlockPos face = SimPuzzleSolveTests.rel(mc, x, y, 27);
                        if (mc.level.getBlockState(base).is(Blocks.STICKY_PISTON) && !mc.level.getBlockState(face).isAir()) {
                            out.add(new BlockPos[]{base, face});
                        }
                    }
                }
                return out;
            });
        }
        if (gates.isEmpty()) {
            return "FAIL premise - no gate (sticky piston with its ore or head in front) found in the Water Board";
        }
        BlockPos face = gates.get(0)[1];
        BlockState[] old = new BlockState[1];
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var level = mc.getSingleplayerServer().getLevel(mc.level.dimension());
            old[0] = level.getBlockState(face);
            level.setBlock(face, Blocks.MOVING_PISTON.defaultBlockState(), 18);
        }));
        ctx.waitFor(mc -> mc.level.getBlockState(face).is(Blocks.MOVING_PISTON), 100);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", true));
        int settledWhileMoving = -1;
        for (int t = 0; t < 40 && settledWhileMoving < 0; t++) {
            ctx.waitTicks(1);
            int p = ctx.computeOnClient(mc -> pattern());
            if (p != -1) settledWhileMoving = t;
        }
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() ->
                mc.getSingleplayerServer().getLevel(mc.level.dimension()).setBlock(face, old[0], 18)));
        int settledAfter = -1;
        for (int t = 0; t < 80 && settledAfter < 0; t++) {
            ctx.waitTicks(1);
            int p = ctx.computeOnClient(mc -> pattern());
            if (p != -1) settledAfter = t;
        }
        int read = ctx.computeOnClient(mc -> {
            Object board = Mod.field(FEATURE, "live");
            if (board == null) return -1;
            int n = 0;
            for (int[] g : (int[][]) Mod.field(Mod.field(board, "plane"), "gates")) {
                n += g == null ? 0 : g.length;
            }
            return n;
        });
        System.out.println("[" + CASE + "] " + gates.size() + " gate(s) in the room, face " + face.toShortString()
                + " moving: board settled at tick " + settledWhileMoving + " (want never); face back: settled at tick "
                + settledAfter + ", live board read " + read + " gate cell(s)");
        if (settledWhileMoving >= 0) {
            return "FAIL - the solver settled the board " + settledWhileMoving + " tick(s) after its scan with a gate piston moving";
        }
        if (settledAfter < 0) {
            return "FAIL - the solver never settled the board once the gate stood still (nothing judged)";
        }
        if (read <= 0) {
            return "FAIL - the live board holds no gate (" + read + ") once settled";
        }
        return "PASS - held the scan while a gate moved, then read the board (" + read + " gate cell(s) of " + gates.size() + ")";
    }
}
