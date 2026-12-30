package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * An essence clicked and the sim world left before it is taken (1.1 s): the take must go with the world. Kept, it ran
 * in the next world's server against the closed one and froze that server for good.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimEssenceLeave1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-essence-leave";
    private static final String SIM_SECRETS = "com.killer560.hub.roomsim.SimSecrets";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || !Scenario.named(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        String failure = null;
        try {
            SimResetTests.build(ctx, "Bridges");
            BlockPos essence = (BlockPos) ((Collection<?>) SimResetTests.staticField(SIM_SECRETS, "PLACED_WITHER"))
                    .iterator().next();
            SimResetTests.standNear(ctx, essence);
            ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                    new BlockHitResult(Vec3.atCenterOf(essence), Direction.UP, essence, false)));
            ctx.waitTicks(3);
            int counting = taking().size();
            SimResetTests.teardown(ctx);
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
            int left = taking().size();
            System.out.println("[" + NAME + "] takes counting at the leave " + counting + ", after it " + left);
            if (counting != 1) {
                failure = "the premise failed: " + counting + " take(s) counting when the world was left";
            } else if (left != 0) {
                // not opened: the next server would freeze on it and take every later case with it
                failure = left + " essence take(s) outlived their world";
            } else {
                SimResetTests.build(ctx, "Bridges");
                long before = serverTick(ctx);
                ctx.waitTicks(60);
                long ran = serverTick(ctx) - before;
                if (ran < 30) {
                    failure = "the next world's server ran " + ran + " tick(s) in 60";
                }
            }
        } catch (Throwable t) {
            failure = "threw " + t;
            t.printStackTrace(System.out);
        } finally {
            taking().clear();
            SimResetTests.teardown(ctx);
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        }
        boolean pass = failure == null;
        String detail = pass ? "the take went with its world" : failure;
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(detail);
        }
    }

    private static Map<?, ?> taking() {
        return (Map<?, ?>) SimResetTests.staticField(SIM_SECRETS, "TAKING");
    }

    private static long serverTick(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (long) mc.getSingleplayerServer().getTickCount());
    }
}
