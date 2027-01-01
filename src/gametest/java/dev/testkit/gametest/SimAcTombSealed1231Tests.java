package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1231-sim-ac-tomb-sealed (Supertall): the prince's tomb stands on a floor of the room that only a 4 block cracked wall parts from the rest. The trip
 * to it ends at once instead of after the whole search, no later visit searches for that tomb again, and once the walls are
 * open the tomb is gone for again and opened.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTombSealed1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-ac-tomb-sealed";
    /** The press, the search's answer and the tick that reads it, with room for a loaded PC. */
    private static final int MOST_TICKS = 8;
    private static final Pattern TRIP_TIME = Pattern.compile("\\[AutoClear] trip time: etherwarp to the .*prince's tomb in Supertall - (\\d+) tick");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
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
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        List<String> failures = new ArrayList<>();
        String did = "";
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"}));
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, false);
            if (SimAutoClearTomb1223Tests.enter(ctx, "Supertall", failures)) {
                SimMapWarmingTests.coldTrip(ctx);
                ctx.runOnClient(mc -> SimMapWarmingTests.field("com.killer560.hub.livemap.autoclear.ClearExecutor", "testColdMiss", false));
                List<String> first = SimAutoClearTomb1223Tests.clear(ctx, "Supertall", failures);
                Set<String> tomb = SimAutoClearTomb1223Tests.tombs(first);
                int stood = tripTicks(first);
                if (tomb.size() != 1 || stood < 0) {
                    failures.add("the case did not act: tombs gone for " + tomb + ", trip ticks " + stood);
                }
                if (stood > MOST_TICKS) {
                    failures.add("stood " + stood + " ticks for a trip no warp chain can make, " + MOST_TICKS + " allowed");
                }
                Set<String> second = SimAutoClearTomb1223Tests.tombs(SimAutoClearTomb1223Tests.lastPhase(ctx, "Supertall", failures));
                if (!java.util.Collections.disjoint(tomb, second)) {
                    failures.add("the second visit searched for the shut in tomb again: " + second);
                }
                int walls = openWalls(ctx, tomb);
                List<String> third = SimAutoClearTomb1223Tests.lastPhase(ctx, "Supertall", failures);
                boolean again = SimAutoClearTomb1223Tests.tombs(third).containsAll(tomb);
                boolean opened = third.stream().anyMatch(l -> l.contains("[AutoClear] Prince: tomb at " + tomb.stream().findFirst()
                        .orElse("?") + " opened ("));
                if (walls < 1 || !again || !opened) {
                    failures.add("with " + walls + " wall block(s) gone: gone for again " + again + ", opened " + opened);
                }
                did = "tomb " + tomb + ": stood " + stood + " tick(s); second visit went for " + second + "; " + walls
                        + " wall block(s) opened, gone for again " + again + ", opened " + opened;
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            failures.add("threw: " + t);
        } finally {
            SimAutoClearTomb1223Tests.clearOnEntry(ctx, true);
            SimMobFloorTests.leave(ctx);
        }
        String detail = (failures.isEmpty() ? "" : String.join("; ", failures) + " | ") + did;
        String verdict = failures.isEmpty() ? "PASS" : "FAIL";
        System.out.println("[" + NAME + "] " + verdict + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, verdict, "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!failures.isEmpty()) {
            throw new AssertionError(detail);
        }
    }

    /** The ticks the first trip to the tomb (or the wall round it) took, -1 without one. */
    private static int tripTicks(List<String> log) {
        for (String l : log) {
            Matcher m = TRIP_TIME.matcher(l);
            if (m.find()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return -1;
    }

    /**
     * The server takes every cracked brick round the tomb's floor out, and one block more round the 4 that part it from the rest of
     * the room: no warp's line leads through a hole of only those 4. Places go by the tomb, as rooms stand at any height.
     */
    private static int openWalls(ClientGameTestContext ctx, Set<String> tomb) {
        Matcher at = Pattern.compile("(-?\\d+), (-?\\d+), (-?\\d+)").matcher(String.join(";", tomb));
        if (!at.find()) {
            return 0;
        }
        BlockPos t = new BlockPos(Integer.parseInt(at.group(1)), Integer.parseInt(at.group(2)), Integer.parseInt(at.group(3)));
        int y = t.getY();
        AtomicInteger gone = new AtomicInteger(-1);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            BlockPos me = mc.player.blockPosition();
            var dim = mc.level.dimension();
            server.execute(() -> {
                var level = server.getLevel(dim);
                int parting = 0;
                for (BlockPos p : BlockPos.betweenClosed(t.offset(38, -16, 25), t.offset(40, -16, 26))) {
                    parting += level.getBlockState(p).is(Blocks.CRACKED_STONE_BRICKS) ? 1 : 0;
                }
                if (parting != 4) {
                    gone.set(0);
                    return;
                }
                BlockPos.betweenClosed(t.offset(37, -17, 24), t.offset(41, -14, 27))
                        .forEach(p -> level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState()));
                int n = 0;
                for (BlockPos p : BlockPos.betweenClosed(me.getX() - 66, y - 39, me.getZ() - 66, me.getX() + 66, y + 17, me.getZ() + 66)) {
                    if (level.getBlockState(p).is(Blocks.CRACKED_STONE_BRICKS)) {
                        level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                        n++;
                    }
                }
                gone.set(n);
            });
        });
        ctx.waitFor(mc -> gone.get() >= 0, 200);
        ctx.waitTicks(40);
        return gone.get();
    }
}
