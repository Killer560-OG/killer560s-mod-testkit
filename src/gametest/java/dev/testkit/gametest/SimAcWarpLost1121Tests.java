package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WarpDrop;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * 1121-sim-acgaps2-warp-lost (mod acgaps2-1121). His acslow-1121 log, door 81: Auto Clear's one-warp path sent use seq 15,
 * Hypixel never answered it, and the path stood still until its 20-tick stall deadline ran out before it planned again
 * and warped (seq 16). A route waiting on something retries on a real signal and never idles: a warp with no answer is
 * judged by Auto Routes' refused-warp wait (twice the slowest recent landing + 2, at least the eaten-use wait).
 *
 * <p>A generated sim F7, an Aspect of the Void, the Interactive Map at 1 tick between etherwarps. A map press to a far
 * room is flown once with every sneaking use counted (H hops), he is put back on the same spot, and the same press is
 * flown again while the sim server drops the H-th (last) use unanswered ({@link WarpDrop}). Measured on the wire: the
 * client ticks from the dropped use to the next use (the retry). It must be at most twice the clean flight's last landing + 6 (at least {@code testkit.warpLostMax}, 12) and
 * never 21 or more (the old 20-tick stall deadline),
 * the drop must have happened, a retry must have gone out, and he must end in the tile the clean flight ended in.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcWarpLost1121Tests implements FabricClientGameTest {

    private static final String NAME = "1121-sim-acgaps2-warp-lost";
    /**
     * mod warpack-1223. The server refuses a trip's last warp (acked, no teleport) while the recent landings read 12 ticks: the
     * trip is planned again at the ack, not three ticks past those 12. Then it refuses every warp from that one on until the
     * third "never landed": the trip still gets there (two tries were all it had).
     */
    private static final String REFUSED = "1223-sim-map-refused";
    private static final int REFUSED_MAX = 10;
    /**
     * mod slowtrip-1228. The connection stands still {@link #STALL_MS} under a trip's warp; the next trip's last warp gets no
     * answer at all. The stall is no part of the pace the lost warp is judged by: the next use goes within {@link #STALL_MAX}
     * ticks of the lost one, not after another 80.
     */
    private static final String STALL = "1228-sim-map-stall-lost";
    private static final long STALL_MS = 4000L;
    private static final int STALL_MAX = 25;
    /**
     * mod slowtrip-1228. The server moves him into a trap room under a trip: no trip can ever start there, so the trip is given
     * up within {@link #TRAP_MAX} ticks (he waited 60 for a plan that could not come).
     */
    private static final String TRAP = "1228-sim-map-trap-giveup";
    private static final int TRAP_MAX = 20;
    private static final String ZPEW_CONFIG = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";
    private static String name = NAME;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String CLEAR_UTILS = "com.killer560.hub.livemap.autoclear.AutoClearUtils";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AUTO_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final int MAX = Integer.getInteger("testkit.warpLostMax", 12);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        runCase(ctx, NAME);
        runCase(ctx, REFUSED);
        runCase(ctx, STALL);
        runCase(ctx, TRAP);
    }

    /** One scenario of this class's sim flight set-up. */
    static void runCase(ClientGameTestContext ctx, String NAME) {
        runCase(ctx, NAME, NAME.equals(REFUSED) ? SimAcWarpLost1121Tests::measureRefused : NAME.equals(STALL)
                ? SimAcWarpLost1121Tests::measureStall : NAME.equals(TRAP) ? SimAcWarpLost1121Tests::measureTrap
                : SimAcWarpLost1121Tests::measure);
    }

    /** {@code flights} on this class's floor, one warp a tick: what it saw, its problems added to the list. */
    static void runCase(ClientGameTestContext ctx, String NAME,
                        java.util.function.BiFunction<ClientGameTestContext, List<String>, String> flights) {
        if (Scenario.skip(NAME)) {
            return;
        }
        name = NAME;
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "legit jar: no Interactive Map");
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
        int oldGap = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.config(LIVE_MAP_CONFIG),
                "getEtherwarpTickGap", new Class<?>[]{}, new Object[]{}));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        List<String> failures = new ArrayList<>();
        String detail = "";
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setAutoPuzzlesMasterEnabled", false);
                Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
                ModUnderTest.set(map, "setEnabled", true);
                ModUnderTest.set(map, "setInteractiveMapEnabled", true);
                ModUnderTest.set(map, "setEtherwarpTickGap", 1);
                mc.options.renderDistance().set(16);
            });
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"}));
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> {
                Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
                ModUnderTest.staticCall(FLOOR_GEN, "generate",
                        new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                        new Object[]{mc, floor, 3, 4});
            }));
            ctx.waitFor(mc -> mc.level != null, 2400);
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
            ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(),
                    2400);
            FloorChunks.await(ctx);
            SimEtherTicksTests.giveAotv(ctx, failures);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
            for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(100);   // the floor graph warms (Interactive Map on, in a dungeon)
            detail = flights.apply(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            WarpDrop.dropAt = -1;
            WarpDrop.plainToo = false;
            precompute(true);
            WarpDrop.oneLook = false;
            WarpDrop.unanswered = false;
            dev.testkit.harness.LagSpike.disarm();
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(LIVE_MAP_CONFIG), "setEtherwarpTickGap", oldGap);
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall(SIM_STATE, "leave");
            });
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
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 2400);
        }
        System.out.println("[" + NAME + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - "
                + (failures.isEmpty() ? detail : String.join("; ", failures)));
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /**
     * A warm-up flight (the first press may plan live, later ones use the trip planned from the same spot), a clean flight
     * that counts H hops and times its last landing (L ticks), then the same flight with use H dropped. A flight that came
     * out shorter drops nothing; it is flown again with its own count (twice at most).
     */
    private static String measure(ClientGameTestContext ctx, List<String> failures) {
        List<int[]> rooms = ctx.computeOnClient(SimEtherTicksTests::farthestRooms);
        for (int attempt = 0; attempt < Math.min(5, rooms.size()); attempt++) {
            int[] t = rooms.get(attempt);
            awaitGround(ctx);
            Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
            float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
            WarpDrop.arm(0);
            Flight warm = fly(ctx, t);
            if (!warm.taken || WarpDrop.seen < 1 || start.distanceTo(warm.end) < 10) {
                println("press to room " + t[1] + ": " + (warm.taken ? "taken" : "REFUSED") + ", " + WarpDrop.seen
                        + " use(s), moved " + String.format(java.util.Locale.US, "%.1f", start.distanceTo(warm.end)));
                continue;
            }
            backTo(ctx, start, yaw);
            WarpDrop.arm(0);
            Flight clean = fly(ctx, t);
            int hops = WarpDrop.seen;
            int land = clean.wire.isEmpty() ? -1 : clean.landTick - clean.wire.get(clean.wire.size() - 1);
            println(String.format(java.util.Locale.US, "warm-up %d use(s); clean flight %d use(s), wire uses %s, last landing"
                    + " %d tick(s) after its use", warm.wire.size(), hops, clean.wire, land));
            Flight lost = null;
            int dropped = 0;
            int[] slow = {0};
            for (int tryNo = 0; tryNo < 3 && dropped == 0 && hops >= 1; tryNo++) {
                backTo(ctx, start, yaw);
                WarpDrop.arm(hops);
                lost = fly(ctx, t, () -> slow[0] = Math.max(slow[0], ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                        "com.killer560.hub.livemap.autoclear.WarpPace", "slowestRecentLanding", new Class<?>[]{}, new Object[]{}))));
                dropped = WarpDrop.dropped;
                if (dropped == 0) {
                    println("flight " + (tryNo + 1) + " made only " + WarpDrop.seen + " use(s), none dropped; again with that count");
                    hops = WarpDrop.seen;
                }
            }
            WarpDrop.dropAt = -1;
            // The old rule waited STALL_TICKS (20) after the last landing before planning again, so its retry is 21+. The mod
            // waits the slowest of its last landings + 3 from the landing before the lost one, which itself comes up to as late
            // after the lost use, and plans and turns for 3 more ticks. The ring is read all flight long: it holds 5 landings.
            int limit = Math.min(20, Math.max(MAX, 2 * Math.max(land, slow[0]) + 6));
            double offEnd = lost == null ? -1 : lost.end.distanceTo(clean.end);
            int retry = lost != null && dropped == 1 && lost.wire.size() > hops ? lost.wire.get(hops) - lost.wire.get(hops - 1) : -1;
            String facts = String.format(java.util.Locale.US, "%d hop(s); dropped use %d (%d dropped), wire uses %s, retry %d"
                    + " tick(s) after the dropped use (limit %d, clean last landing %d, slowest recent %d), ended %.1f blocks from the"
                    + " clean flight's end", hops, hops, dropped, lost == null ? List.of() : lost.wire, retry, limit, land, slow[0], offEnd);
            println(facts);
            if (dropped != 1) {
                failures.add("the sim dropped " + dropped + " use(s), not 1: " + facts);
            } else if (retry < 0) {
                failures.add("no use went out after the dropped warp: " + facts);
            } else if (retry > limit) {
                failures.add("the retry of the unanswered warp waited " + retry + " tick(s), over " + limit + ": " + facts);
            }
            if (lost == null || !sameTile(ctx, t, lost.end, clean.end)) {
                failures.add("the flight with the lost warp did not get where the clean one did: " + facts);
            }
            return facts;
        }
        failures.add("no press made 1+ hops over 10+ blocks to measure");
        return "";
    }

    /** Puts him back on the start spot and look through the sim server, then lets him settle. */
    private static String measureRefused(ClientGameTestContext ctx, List<String> failures) {
        // A precomputed trip can have one warp more or fewer than the one before it, and the drop is armed by
        // the count: every flight here is searched at the press.
        precompute(false);
        WarpDrop.plainToo = true;
        // And only on the full graph: it has fewer warps than the quick one a flight may be measured on.
        SimAutoSecretOptimizeTests.awaitWarmGraph(ctx, name);
        for (int[] t : ctx.computeOnClient(SimEtherTicksTests::farthestRooms)) {
            awaitGround(ctx);
            Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
            float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
            WarpDrop.arm(0);
            Flight clean = fly(ctx, t);
            if (!clean.taken || WarpDrop.seen < 1 || start.distanceTo(clean.end) < 10) {
                continue;
            }
            backTo(ctx, start, yaw);
            WarpDrop.arm(0);
            clean = fly(ctx, t); // the trip planned from the same spot, as the ones after it
            int hops = WarpDrop.seen;
            Runnable slow = () -> ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.WarpPace",
                    "noteLandingTicks", new Class<?>[]{int.class}, new Object[]{12}));
            backTo(ctx, start, yaw);
            WarpDrop.arm(hops);
            Flight once = fly(ctx, t, slow);
            int refused = WarpDrop.dropped;
            int retry = once.wire.size() > hops ? once.wire.get(hops) - once.wire.get(hops - 1) : -1;
            backTo(ctx, start, yaw);
            long m = LogTap.mark();
            WarpDrop.arm(hops);
            WarpDrop.count = 1000;
            Flight more = fly(ctx, t, () -> {
                if (LogTap.since(m).stream().filter(l -> l.contains("off the plan") && l.contains("never landed")).count() >= 3) {
                    WarpDrop.count = 0;
                }
            });
            String facts = String.format(java.util.Locale.US, "%d hop(s); the last refused (%d): next warp %d tick(s) after it, ended %.1f"
                    + " blocks from the clean end; %d refused in a row: ended %.1f blocks from it", hops, refused, retry,
                    once.end.distanceTo(clean.end), WarpDrop.dropped, more.end.distanceTo(clean.end));
            println(facts);
            if (refused != 1 || WarpDrop.dropped < 3) {
                failures.add("too few warps refused (nothing tested): " + facts);
            }
            if (retry < 0 || retry > REFUSED_MAX) {
                failures.add("the refused warp was not planned again at its ack (over " + REFUSED_MAX + " ticks): " + facts);
            }
            if (!sameTile(ctx, t, once.end, clean.end)) {
                failures.add("the trip with one refused warp did not get there: " + facts);
            }
            if (!sameTile(ctx, t, more.end, clean.end)) {
                failures.add("the trip refused three times did not get there: " + facts);
            }
            return facts;
        }
        failures.add("no press made 1+ hops over 10+ blocks to measure");
        return "";
    }

    static void precompute(boolean on) {
        try {
            Class.forName("com.killer560.hub.livemap.autoclear.TripCache").getField("testDisabled").set(null, !on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("TripCache.testDisabled", e);
        }
    }

    private static int slowestLanding(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.WarpPace",
                "slowestRecentLanding", new Class<?>[]{}, new Object[]{}));
    }

    private static String measureStall(ClientGameTestContext ctx, List<String> failures) {
        for (int[] t : ctx.computeOnClient(SimEtherTicksTests::farthestRooms)) {
            awaitGround(ctx);
            Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
            float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
            WarpDrop.arm(0);
            Flight clean = fly(ctx, t);
            if (!clean.taken || WarpDrop.seen < 1 || start.distanceTo(clean.end) < 10) {
                continue;
            }
            backTo(ctx, start, yaw);
            WarpDrop.arm(0);
            clean = fly(ctx, t);
            int hops = WarpDrop.seen;
            int before = slowestLanding(ctx);
            backTo(ctx, start, yaw);
            WarpDrop.arm(0);
            ctx.runOnClient(mc -> dev.testkit.harness.LagSpike.armOnNextUse(STALL_MS));
            Flight stalled = fly(ctx, t);
            long spike = dev.testkit.harness.LagSpike.releasedAt() - dev.testkit.harness.LagSpike.startedAt();
            long seen = SimServerLagTests.lagLongest(ctx);
            int after = slowestLanding(ctx);
            Flight lost;
            int tries = 0;
            do {   // the background search may have found a shorter way since: then the last warp of that one is the lost one
                backTo(ctx, start, yaw);
                WarpDrop.arm(hops);
                WarpDrop.unanswered = true;
                lost = fly(ctx, t);
                if (WarpDrop.dropped == 0 && WarpDrop.seen > 0) {
                    hops = WarpDrop.seen;
                }
            } while (WarpDrop.dropped == 0 && ++tries < 3);   // the ring holds five trips' landings: the stalled one's is still in it
            int retry = lost.wire.size() > hops ? lost.wire.get(hops) - lost.wire.get(hops - 1) : -1;
            String facts = String.format(java.util.Locale.US, "%d hop(s); stall of %d ms (%d ms measured), its flight ended %.1f blocks"
                    + " from the clean end; slowest recent landing %d tick(s) before it, %d after; then use %d unanswered (%d dropped):"
                    + " the next use %d tick(s) after it (at most %d), ended %.1f blocks from the clean end", hops, spike, seen,
                    stalled.end.distanceTo(clean.end), before, after, hops, WarpDrop.dropped, retry, STALL_MAX,
                    lost.end.distanceTo(clean.end));
            println(facts);
            if (spike < STALL_MS - 100 || seen < STALL_MS - 1000) {
                failures.add("no stall under the trip (nothing tested): " + facts);
            }
            if (WarpDrop.dropped != 1) {
                failures.add("the lost warp was not dropped once: " + facts);
            }
            if (retry < 0 || retry > STALL_MAX) {
                failures.add("the warp lost after the stall was not sent again in time: " + facts);
            }
            if (!sameTile(ctx, t, stalled.end, clean.end) || !sameTile(ctx, t, lost.end, clean.end)) {
                failures.add("a flight did not get where the clean one did: " + facts);
            }
            return facts;
        }
        failures.add("no press made 1+ hops over 10+ blocks to measure");
        return "";
    }

    /** The middle of the floor's trap room, over its floor, or null. */
    private static BlockPos trapSpot(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int rooms = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[]{}, new Object[]{});
        for (int r = 0; r < rooms; r++) {
            if (!(Boolean) ModUnderTest.staticCall(CLEAR_UTILS, "isTrap", new Class<?>[]{layout.getClass(), int.class},
                    new Object[]{layout, r})) {
                continue;
            }
            int tile = ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r}))[0];
            return ((BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{tile})).atY(80);
        }
        return null;
    }

    private static double flat(Vec3 at, BlockPos to) {
        return Math.hypot(at.x - to.getX() - 0.5, at.z - to.getZ() - 0.5);
    }

    private static String measureTrap(ClientGameTestContext ctx, List<String> failures) {
        BlockPos trap = ctx.computeOnClient(SimAcWarpLost1121Tests::trapSpot);
        if (trap == null) {
            failures.add("no trap room on this map (nothing tested)");
            return "";
        }
        for (int[] t : ctx.computeOnClient(SimEtherTicksTests::farthestRooms)) {
            awaitGround(ctx);
            Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
            float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
            WarpDrop.arm(0);
            Flight clean = fly(ctx, t);
            backTo(ctx, start, yaw);
            if (!clean.taken || WarpDrop.seen < 3) {
                continue;
            }
            WarpDrop.arm(0);
            long m = LogTap.mark();
            int[] tick = {0, -1, -1};   // ticks flown, off the plan, given up
            boolean[] moved = {false};
            String tp = "tp @a " + (trap.getX() + 0.5) + " " + trap.getY() + " " + (trap.getZ() + 0.5);
            fly(ctx, t, () -> {
                tick[0]++;
                if (!moved[0] && WarpDrop.seen >= 1) {
                    moved[0] = true;
                    ctx.runOnClient(mc -> {
                        var server = mc.getSingleplayerServer();
                        server.execute(() -> server.getCommands().performPrefixedCommand(
                                server.createCommandSourceStack().withSuppressedOutput(), tp));
                    });
                }
                if (tick[1] < 0 && LogTap.since(m).stream().anyMatch(l -> l.contains("off the plan"))) {
                    tick[1] = tick[0];
                }
                if (tick[2] < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "lastPathFailed"))) {
                    tick[2] = tick[0];
                }
            });
            Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
            String facts = String.format(java.util.Locale.US, "moved into the trap room at %s under a trip of %d use(s): off the plan at"
                    + " tick %d, given up at tick %d (at most %d later), he stands %.1f blocks from there", trap.toShortString(),
                    WarpDrop.seen, tick[1], tick[2], TRAP_MAX, flat(end, trap));
            println(facts);
            if (tick[1] < 0 || flat(end, trap) > 6) {
                failures.add("he was not moved into the trap room under the trip (nothing tested): " + facts);
            } else if (tick[2] < 0 || tick[2] - tick[1] > TRAP_MAX) {
                failures.add("the trip that can never start again was not given up in time: " + facts);
            }
            return facts;
        }
        failures.add("no trip of 3+ warps to measure");
        return "";
    }

    /** A warp that never landed is not planned again from that spot, so a retry may land on another block of the tile. */
    static boolean sameTile(ClientGameTestContext ctx, int[] t, Vec3 a, Vec3 b) {
        BlockPos cell = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{t[0]}));
        return Math.round((a.x - cell.getX()) / 32.0) == Math.round((b.x - cell.getX()) / 32.0)
                && Math.round((a.z - cell.getZ()) / 32.0) == Math.round((b.z - cell.getZ()) / 32.0);
    }

    static void backTo(ClientGameTestContext ctx, Vec3 start, float yaw) {
        String tp = String.format(java.util.Locale.US, "tp @a %.3f %.3f %.3f %.2f 0", start.x, start.y, start.z, yaw);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(), tp));
        });
        ctx.waitFor(mc -> mc.player.position().distanceTo(start) < 0.5, 200);
        awaitGround(ctx);
        ctx.waitTicks(40);
    }

    /** {@code landTick}: the trace tick he first stood within a block of where the flight ended. */
    record Flight(boolean taken, List<Integer> wire, Vec3 end, int landTick, int most) {
    }

    static Flight fly(ClientGameTestContext ctx, int[] t) {
        return fly(ctx, t, () -> { });
    }

    static Flight fly(ClientGameTestContext ctx, int[] t, Runnable eachTick) {
        ctx.runOnClient(mc -> PacketTrace.start());
        Boolean ok = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            return (Boolean) ModUnderTest.staticCall(CLEAR_UTILS, "pathToRoom",
                    new Class<?>[]{layout.getClass(), int.class, int.class, int.class},
                    new Object[]{layout, t[1], t[0], 0});
        });
        List<Vec3> spots = new ArrayList<>();
        boolean busySeen = false;
        for (int i = 0; i < 900 && Boolean.TRUE.equals(ok); i++) {
            ctx.waitTicks(1);
            eachTick.run();
            spots.add(ctx.computeOnClient(mc -> mc.player.position()));
            boolean busy = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isBusy"));
            busySeen |= busy;
            if (busySeen && !busy) {
                break;
            }
        }
        ctx.waitTicks(10);
        int[] most = {0};
        List<Integer> wire = ctx.computeOnClient(mc -> {
            PacketTrace.stop();
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < PacketTrace.tickCount(); i++) {
                int n = java.util.Collections.frequency(PacketTrace.sentOn(i), "use_item");
                most[0] = Math.max(most[0], n);
                if (n > 0) {
                    out.add(i);
                }
            }
            return out;
        });
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        int landTick = -1;
        for (int i = 0; i < spots.size(); i++) {
            if (spots.get(i).distanceTo(end) < 1.0) {
                landTick = i + 1;   // spots[0] is read after the first tick of the trace
                break;
            }
        }
        return new Flight(Boolean.TRUE.equals(ok), wire, end, landTick, most[0]);
    }

    static void awaitGround(ClientGameTestContext ctx) {
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
            ctx.waitTicks(1);
        }
    }

    private static void println(String s) {
        System.out.println("[" + name + "] " + s);
    }
}
