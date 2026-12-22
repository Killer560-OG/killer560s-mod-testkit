package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1216-sim-begin-twice-mobs</b> (mod simold-1216, WORKQUEUE sim-double-begin-mobs-1128): a second run start on a floor
 * whose run already went (/simbuild run, the menu, a test's begin after the build's own) counts down and says GO again
 * but keeps the live mobs the first GO placed. Before, every mob was placed a second time on top (16 instead of 8).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBeginTwice1216Tests implements FabricClientGameTest {

    private static final String NAME = "1216-sim-begin-twice-mobs";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        String failure;
        String detail = "";
        try {
            String[] out = new String[1];
            failure = body(ctx, out);
            detail = out[0];
        } catch (Throwable t) {
            failure = "threw " + t;
            t.printStackTrace(System.out);
        } finally {
            leave(ctx);
        }
        boolean pass = failure == null;
        String text = pass ? detail : failure + " (" + detail + ")";
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private static String body(ClientGameTestContext ctx, String[] out) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{1, 1.0, false, false}));
        long before = Scenario.simBuildCount(ctx);
        long mark0 = LogTap.mark();
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        // The build's own run: its GO places the floor's live mobs.
        if (!awaitPlaced(ctx, mark0, 600)) {
            out[0] = "no GO placement";
            return "setup: the build's run placed no live mobs";
        }
        ctx.waitTicks(20);
        int first = liveMobs(ctx);
        long mark1 = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_RUN, "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall(BUILDER, "entranceDoor")}));
        boolean restarted = ctx.computeOnClient(mc -> !(Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning")
                && (Boolean) ModUnderTest.staticCall(SIM_RUN, "isArmed"));
        boolean wentAgain = false;
        for (int i = 0; i < 200 && !wentAgain; i++) {
            ctx.waitTicks(1);
            wentAgain = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "isRunning"));
        }
        ctx.waitTicks(40);
        int second = liveMobs(ctx);
        boolean placedAgain = LogTap.since(mark1).stream().anyMatch(l -> l.contains("[Sim] live mobs placed"));
        out[0] = "live mobs after the first GO " + first + ", after the second " + second + "; begin re-armed the countdown "
                + restarted + ", second GO " + wentAgain + ", placed again " + placedAgain;
        System.out.println("[" + NAME + "] " + out[0]);
        if (first <= 0) {
            return "setup: no live mob stood after the first GO";
        }
        if (!restarted || !wentAgain) {
            return "the second begin did not count down and go again";
        }
        if (second != first || placedAgain) {
            return "the second GO changed the floor's live mobs (" + first + " -> " + second + ")";
        }
        return null;
    }

    private static boolean awaitPlaced(ClientGameTestContext ctx, long mark, int ticks) {
        for (int i = 0; i < ticks; i += 5) {
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] live mobs placed"))) {
                return true;
            }
            ctx.waitTicks(5);
        }
        return false;
    }

    /** Living sim zombies and skeletons on the server (the live mobs; minibosses are off). */
    private static int liveMobs(ClientGameTestContext ctx) {
        AtomicReference<Integer> n = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                int c = 0;
                for (var e : server.overworld().getAllEntities()) {
                    if (e.isAlive() && (e instanceof net.minecraft.world.entity.monster.zombie.Zombie
                            || e instanceof net.minecraft.world.entity.monster.skeleton.Skeleton)) {
                        c++;
                    }
                }
                n.set(c);
            });
        });
        ctx.waitFor(mc -> n.get() != null, 200);
        return n.get();
    }

    private static void leave(ClientGameTestContext ctx) {
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                    boolean.class, boolean.class}, new Object[]{0, 1.0, false, true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2400);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        } catch (Throwable e) {
            System.out.println("[" + NAME + "] leaving the sim threw: " + e);
        }
    }
}
