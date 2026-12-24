package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1223-sim-roomcount (Logs, 4 secrets): the map's count of a room against the action bar's, which is right but late. The sim
 * sends "x/4 Secrets" every ten ticks, so a line can be one that has not heard of the secret he just took.
 * <ul>
 * <li>A secret the server counts eight ticks later never drops out of the count in between.
 * <li>One the server never counts is taken back by the bar, but not by the first late line.
 * <li>The count goes up when Hypixel's does: not for a Redstone Key's pickup, for a bat as it dies and not as it spawns, for a
 * trapped chest on its click and not again at the mimic's death.
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimRoomCount1223Tests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-roomcount";
    private static final String ROOM = "Logs";
    private static final int TOTAL = 4;
    private static final String MEMORY = "com.killer560.hub.autoroutes.RouteRunMemory";
    private static final String AWAIT = "com.killer560.hub.autoroutes.AwaitEvents";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Routes is cheat build only");
            return;
        }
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
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        StringBuilder did = new StringBuilder();
        try {
            enter(ctx);
            counts(ctx, failures, did);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            SimMobFloorTests.leave(ctx);
        }
        boolean pass = failures.isEmpty();
        String detail = (pass ? "" : String.join("; ", failures) + " | ") + did;
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(NAME + ": " + detail);
        }
    }

    private static void counts(ClientGameTestContext ctx, List<String> failures, StringBuilder did) {
        for (int t = 0; t < 400 && count(ctx) != 0; t++) {
            ctx.waitTicks(1);
        }
        if (count(ctx) != 0) {
            failures.add("premise: the client never read \"0/" + TOTAL + " Secrets\" (count " + count(ctx) + ")");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(MEMORY, "reset"));

        // ---- the server counts it eight ticks later, with a line in between that has not heard of it ----
        beforeLine(ctx);
        int late = took(ctx, "item 990001", "item picked up by you");
        int low = late;
        for (int t = 0; t < 40; t++) {
            if (t == 8) {
                serverFound(ctx);
            }
            ctx.waitTicks(1);
            low = Math.min(low, count(ctx));
        }
        if (late != 1 || low != 1 || count(ctx) != 1) {
            failures.add("a secret the bar shows 8 ticks late read " + late + " at once, " + low + " at the lowest, " + count(ctx)
                    + " at the end (want 1 all along)");
        }
        did.append("late bar: ").append(late).append(", lowest ").append(low);

        // ---- the server never counts it: a late line does not take it back, a later one does ----
        beforeLine(ctx);
        long at = System.currentTimeMillis();
        int extra = took(ctx, "item 990002", "item picked up by you");
        long back = -1;
        for (int t = 0; t < 400 && back < 0 && System.currentTimeMillis() - at < 4000; t++) {
            ctx.waitTicks(1);
            if (count(ctx) == 1) {
                back = System.currentTimeMillis() - at;
            }
        }
        if (extra != 2 || back < 550) {
            failures.add("a secret the server never counted read " + extra + " (want 2) and was " + (back < 0 ? "never taken back"
                    : "taken back after " + back + " ms (a line within 600 ms can be a late one)"));
        }
        did.append("; never counted: taken back after ").append(back).append(" ms");

        // ---- what Hypixel counts, and when ----
        String keyWhat = ctx.computeOnClient(mc -> (String) Mod.field(AWAIT, "KEY_PICKUP_WHAT"));
        int key = took(ctx, "keypickup 990003", keyWhat + " at the test's spot");
        int spawned = took(ctx, "bat 990004", "bat spawned at the test's spot");
        int died = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(MEMORY, "batDied", new Class<?>[]{int.class, Vec3.class}, new Object[]{990004, mc.player.position()});
            return count(mc);
        });
        serverFound(ctx);
        if (key != 1 || spawned != 1 || died != 2) {
            failures.add("a Redstone Key's pickup read " + key + " (want 1), a bat's spawn " + spawned + " (want 1), its death " + died
                    + " (want 2)");
        }
        ctx.waitTicks(30);
        BlockPos chest = ctx.computeOnClient(mc -> {
            BlockPos p = mc.player.blockPosition().above(3);
            mc.level.setBlock(p, Blocks.TRAPPED_CHEST.defaultBlockState(), 3);
            return p;
        });
        int before = count(ctx);
        int clicked = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(AWAIT, "onLocalBlockClick", new Class<?>[]{BlockHitResult.class},
                    new Object[]{new BlockHitResult(Vec3.atCenterOf(chest), Direction.DOWN, chest, false)});
            return count(mc);
        });
        serverFound(ctx);
        int killed = took(ctx, "mimic " + chest.asLong(), "mimic killed at the test's spot");
        ctx.waitTicks(30);
        int end = count(ctx);
        int[] told = ctx.computeOnClient(mc -> (int[]) Mod.staticCall("autosecret.AutoSecretFeature", "hudRoomCount", ROOM));
        ctx.runOnClient(mc -> mc.level.setBlock(chest, Blocks.AIR.defaultBlockState(), 3));
        if (before != 2 || clicked != 3 || killed != 3 || end != 3) {
            failures.add("a trapped chest: " + before + " before (want 2), " + clicked + " on its click (want 3), " + killed
                    + " at the mimic's death (want 3), " + end + " at the end (want 3)");
        }
        if (told == null || told[0] != end || told[1] != TOTAL) {
            failures.add("Auto Secret counts " + (told == null ? "nothing" : told[0] + "/" + told[1]) + ", the map " + end + "/" + TOTAL);
        }
        did.append("; key pickup ").append(key).append(", bat ").append(spawned).append(" -> ").append(died)
                .append(", trapped chest ").append(before).append(" -> ").append(clicked).append(" -> ").append(killed);
    }

    /** Waits until the sim's next action bar line is about five ticks away. */
    private static void beforeLine(ClientGameTestContext ctx) {
        for (int t = 0; t < 40; t++) {
            if (ctx.computeOnClient(mc -> (Integer) Mod.field("roomsim.SimActionBar", "tick")) % 10 == 5) {
                return;
            }
            ctx.waitTicks(1);
        }
        throw new AssertionError("the sim's action bar clock never came round");
    }

    /** Files one secret of his where he stands; the room's count right after it. */
    private static int took(ClientGameTestContext ctx, String key, String what) {
        return ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(MEMORY, "gotSecret", new Class<?>[]{String.class, Vec3.class, String.class},
                    new Object[]{key, mc.player.position(), what});
            return count(mc);
        });
    }

    private static void serverFound(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{BlockPos.class},
                new Object[]{mc.player.blockPosition()}));
    }

    private static int count(ClientGameTestContext ctx) {
        return ctx.computeOnClient(SimRoomCount1223Tests::count);
    }

    /** The map's count of the room, -1 before the first action bar line. */
    private static int count(Minecraft mc) {
        Object n = ((Map<?, ?>) Mod.field("livemap.LiveMapFeature", "foundSecretsByRoom")).get(ROOM);
        return n == null ? -1 : (Integer) n;
    }

    private static void enter(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(60);
    }
}
