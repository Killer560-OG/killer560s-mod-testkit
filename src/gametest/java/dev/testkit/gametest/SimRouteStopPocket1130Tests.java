package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 1130-sim-ap-routestop-pocket (autopilot-pauses-1130, killer560 11-30: "make sure it can never stop a secret route in a
 * spot that it cannot get out of"). The Autopilot cuts a running route early at 300 or when the S+ needs no more secrets;
 * it may do so only where he can get out. On 1127-sim-strand-cages' floor (Cages' iron-bar pocket, the block no etherwarp
 * leaves by the server's own walk) {@code AutoSecretFeature.routeStopEscapableHere()} must say no in the pocket and yes on
 * Cages' tile landing, and the server's walk must agree on both blocks (else the case says it is not a reproduction).
 * Origin had no such check: a route was cut wherever he stood.
 */
public class SimRouteStopPocket1130Tests implements FabricClientGameTest {

    static final String NAME = "1130-sim-ap-routestop-pocket";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";

    private static final String CODE = SimStrandCagesTests.CODE;
    /** The evidence run's sim y offset and blocks in it. */
    private static final int EVIDENCE_OFF = -87;
    private static final BlockPos EVIDENCE_STAND = new BlockPos(-153, -16, -53);
    private static final BlockPos EVIDENCE_QUIZ = new BlockPos(-113, -19, -121);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only: its floor graph never warms on a legit jar
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        Object mapCfg = ctx.computeOnClient(mc -> ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(mapCfg, "setEnabled", true);
            ModUnderTest.set(mapCfg, "setInteractiveMapEnabled", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            SimPlannerGapsTests.buildFloor(ctx, NAME, CODE);
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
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
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        int dy = off - EVIDENCE_OFF;
        SimAutopilotTests.Status cages = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Cages")) {
                cages = s;
            }
        }
        if (cages == null) {
            failures.add("Cages is not on the rebuilt floor - not a reproduction");
            return;
        }
        BlockPos pocket = EVIDENCE_STAND.above(dy);
        BlockPos quiz = EVIDENCE_QUIZ.above(dy);
        Vec3 inPocket = new Vec3(pocket.getX() + 0.5, pocket.getY() + 1.0, pocket.getZ() + 0.5);
        if (!SimPlannerGapsTests.place(ctx, inPocket)) {
            failures.add("could not stand him in the pocket " + pocket.toShortString());
            return;
        }
        ctx.waitTicks(10);
        String pocketTruth = SimPlannerGapsTests.bfsOracle(ctx, inPocket, quiz);
        boolean pocketOk = escapable(ctx);
        println("pocket " + pocket.toShortString() + ": server walk " + pocketTruth + "; route may stop here " + pocketOk);
        if (!pocketTruth.startsWith("sealed")) {
            failures.add("the evidence block is not a pocket on this floor (" + pocketTruth + ") - not a reproduction");
        } else if (pocketOk) {
            failures.add("a route could be cut in the pocket " + pocket.toShortString() + " no etherwarp leaves");
        }
        BlockPos land = SimAutopilotTests.standOf(ctx, cages);
        if (land == null) {
            failures.add("no landing in Cages' main tile");
            return;
        }
        Vec3 onLand = new Vec3(land.getX() + 0.5, land.getY() + 1.0, land.getZ() + 0.5);
        if (!SimPlannerGapsTests.place(ctx, onLand)) {
            failures.add("could not stand him on Cages' tile landing " + land.toShortString());
            return;
        }
        ctx.waitTicks(10);
        String landTruth = SimPlannerGapsTests.bfsOracle(ctx, onLand, quiz);
        boolean landOk = escapable(ctx);
        println("Cages' landing " + land.toShortString() + ": server walk " + landTruth + "; route may stop here " + landOk);
        if (!landTruth.startsWith("REACHABLE") && !landTruth.startsWith("unsure")) {
            failures.add("Cages' tile landing is not open on this floor (" + landTruth + ") - not a reproduction");
        } else if (!landOk) {
            failures.add("a route could not be cut on Cages' open landing " + land.toShortString());
        }
    }

    private static boolean escapable(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.autosecret.AutoSecretFeature", "routeStopEscapableHere"));
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
