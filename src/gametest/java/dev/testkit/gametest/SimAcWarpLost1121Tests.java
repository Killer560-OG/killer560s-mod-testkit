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
     * mod mwbreak-1205. His 12-05 7:02 PM run was the first with Multi Warp No Blink on Hypixel main: every chain's uses
     * left in one tick and main answered only the first (alpha answers all), so each chain ended "warp 2 never landed".
     * The sim server runs only a client tick's uses at its first look ({@link WarpDrop#oneLook}). A press flown with
     * Multi Warps off is the reference; the first No Blink flight must burst (3+ uses in a tick) and lose warps; the next
     * must send one use a tick, lose none, end where the reference did and take no longer from its first use.
     */
    static final String ONE_USE = "1205-sim-mw-oneuse-noblink";
    /**
     * mod warpack-1223. The server refuses a trip's last warp (acked, no teleport) while the recent landings read 12 ticks: the
     * trip is planned again at the ack, not three ticks past those 12. Then it refuses every warp from that one on until the
     * third "never landed": the trip still gets there (two tries were all it had).
     */
    private static final String REFUSED = "1223-sim-map-refused";
    private static final int REFUSED_MAX = 10;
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
    }

    /** One scenario of this class's sim flight set-up; {@code SimMwOneUse1205Tests} runs {@link #ONE_USE} through it. */
    static void runCase(ClientGameTestContext ctx, String NAME) {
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
            SimEtherTicksTests.awaitFloorChunks(ctx);
            SimEtherTicksTests.giveAotv(ctx, failures);
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
            for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(100);   // the floor graph warms (Interactive Map on, in a dungeon)
            detail = NAME.equals(ONE_USE) ? measureOneUse(ctx, failures)
                    : NAME.equals(REFUSED) ? measureRefused(ctx, failures) : measure(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            WarpDrop.dropAt = -1;
            WarpDrop.oneLook = false;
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
        if (!name.equals(NAME)) {
            return measureLatch(ctx, failures);
        }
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

    private static void multiWarp(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            Object z = ModUnderTest.config(ZPEW_CONFIG);
            ModUnderTest.set(z, "setMultiWarps", on);
            ModUnderTest.set(z, "setNoBlink", on);
            ModUnderTest.call(z, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"INTERACTIVE_MAP", on});
        });
    }

    private static String measureOneUse(ClientGameTestContext ctx, List<String> failures) {
        List<int[]> rooms = ctx.computeOnClient(SimEtherTicksTests::farthestRooms);
        boolean[] saved = ctx.computeOnClient(mc -> {
            Object z = ModUnderTest.config(ZPEW_CONFIG);
            return new boolean[]{(Boolean) dev.testkit.gametest.mod.Mod.call(z, "isMultiWarps"),
                    (Boolean) dev.testkit.gametest.mod.Mod.call(z, "isNoBlink"),
                    (Boolean) ModUnderTest.call(z, "getMultiWarpsForByName", new Class<?>[]{String.class},
                            new Object[]{"INTERACTIVE_MAP"})};
        });
        try {
            for (int attempt = 0; attempt < Math.min(5, rooms.size()); attempt++) {
                int[] t = rooms.get(attempt);
                awaitGround(ctx);
                Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
                float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
                multiWarp(ctx, false);
                WarpDrop.oneLook = true;
                WarpDrop.arm(-1);
                Flight warm = fly(ctx, t);
                if (!warm.taken || warm.wire.size() < 3 || start.distanceTo(warm.end) < 10) {
                    println("press to room " + t[1] + ": " + (warm.taken ? "taken" : "REFUSED") + ", uses on " + warm.wire);
                    backTo(ctx, start, yaw);
                    continue;
                }
                backTo(ctx, start, yaw);
                WarpDrop.arm(-1);
                Flight off = fly(ctx, t);
                int offDropped = WarpDrop.dropped;
                backTo(ctx, start, yaw);
                multiWarp(ctx, true);
                WarpDrop.arm(-1);
                Flight burst = fly(ctx, t);
                int burstDropped = WarpDrop.dropped;
                if (burst.most < 3) {
                    println("press to room " + t[1] + ": the No Blink flight sent at most " + burst.most + " use(s) a tick");
                    backTo(ctx, start, yaw);
                    continue;
                }
                backTo(ctx, start, yaw);
                WarpDrop.arm(-1);
                Flight after = fly(ctx, t);
                int afterDropped = WarpDrop.dropped;
                int offTicks = off.wire.isEmpty() ? -1 : off.landTick - off.wire.get(0);
                int afterTicks = after.wire.isEmpty() ? -1 : after.landTick - after.wire.get(0);
                String facts = String.format(java.util.Locale.US, "Multi Warps off: uses on %s, %d lost, %d tick(s) first use"
                        + " to landing; first No Blink flight: up to %d use(s) a tick, %d lost, uses on %s; next No Blink"
                        + " flight: up to %d use(s) a tick, %d lost, uses on %s, %d tick(s), ended %.1f from the reference",
                        off.wire, offDropped, offTicks, burst.most, burstDropped, burst.wire, after.most, afterDropped,
                        after.wire, afterTicks, after.end.distanceTo(off.end));
                println(facts);
                if (offDropped != 0 || off.most != 1) {
                    failures.add("the reference flight was not one answered use a tick: " + facts);
                }
                if (burstDropped < 1) {
                    failures.add("the sim lost none of the burst's uses: " + facts);
                }
                if (after.most != 1 || afterDropped != 0) {
                    failures.add("No Blink still sent uses this server does not run (same tick): " + facts);
                }
                if (after.end.distanceTo(off.end) > 3 || burst.end.distanceTo(off.end) > 3) {
                    failures.add("a No Blink flight did not get where the reference did: " + facts);
                }
                if (afterTicks < 0 || afterTicks > offTicks + 2) {
                    failures.add("No Blink was slower than Multi Warps off: " + facts);
                }
                return facts;
            }
            failures.add("no press made 3+ hops over 10+ blocks with a No Blink burst to measure");
            return "";
        } finally {
            WarpDrop.oneLook = false;
            ctx.runOnClient(mc -> {
                Object z = ModUnderTest.config(ZPEW_CONFIG);
                ModUnderTest.set(z, "setMultiWarps", saved[0]);
                ModUnderTest.set(z, "setNoBlink", saved[1]);
                ModUnderTest.call(z, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"INTERACTIVE_MAP", saved[2]});
            });
        }
    }

    /** Puts him back on the start spot and look through the sim server, then lets him settle. */
    private static String measureRefused(ClientGameTestContext ctx, List<String> failures) {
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

    /** A warp that never landed is not planned again from that spot, so a retry may land on another block of the tile. */
    private static boolean sameTile(ClientGameTestContext ctx, int[] t, Vec3 a, Vec3 b) {
        BlockPos cell = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{t[0]}));
        return Math.round((a.x - cell.getX()) / 32.0) == Math.round((b.x - cell.getX()) / 32.0)
                && Math.round((a.z - cell.getZ()) / 32.0) == Math.round((b.z - cell.getZ()) / 32.0);
    }

    private static void backTo(ClientGameTestContext ctx, Vec3 start, float yaw) {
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
    private record Flight(boolean taken, List<Integer> wire, Vec3 end, int landTick, int most) {
    }

    private static Flight fly(ClientGameTestContext ctx, int[] t) {
        return fly(ctx, t, () -> { });
    }

    private static Flight fly(ClientGameTestContext ctx, int[] t, Runnable eachTick) {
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

    private static void awaitGround(ClientGameTestContext ctx) {
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
            ctx.waitTicks(1);
        }
    }

    private static void println(String s) {
        System.out.println("[" + name + "] " + s);
    }

    // ---- mod mw-latch-1223: 1223-sim-mw-latch-* (SimMwLatch1223Tests) ----

    /**
     * His 12-23 floors on alpha: 56 of 57 No Blink chains landed whole, one had mana for its first warp only, and every chain
     * after it went one warp a tick until he disconnected. Each case is a connection of its own.
     *
     * <p>KEEP: a chain lands, the next is refused behind its first warp: the one after it leaves in one tick again.
     * WORLD: the first chain is refused: one chat line, one warp a tick; in the next world of the connection chains are back.
     * MANA: the server has mana for one warp. A bar that lags lets the chain go, and its loss is put down to mana; a bar
     * that is right (106, his 72 a warp) lets one warp go and holds the rest. The chain after them leaves in one tick.
     */
    static final String KEEP = "1223-sim-mw-latch-keep";
    static final String WORLD = "1223-sim-mw-latch-world";
    static final String MANA = "1223-sim-mw-latch-mana";
    private static final String ZPEW = "zpew.ZeroPingEtherwarp";

    private static String measureLatch(ClientGameTestContext ctx, List<String> failures) {
        hisLore(ctx, true);
        try {
            for (int[] t : ctx.computeOnClient(SimEtherTicksTests::farthestRooms)) {
                awaitGround(ctx);
                Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
                float yaw = ctx.computeOnClient(mc -> mc.player.getYRot());
                multiWarp(ctx, true);
                zpew(ctx, "setMultiWarps", false); // a whole chain would be proof
                bar(ctx, 9000);
                WarpDrop.arm(0);
                Flight off = fly(ctx, t);
                backTo(ctx, start, yaw);
                if (!off.taken || off.wire.size() < 5 || !arrived(ctx, t, off)) {
                    println("press to room " + t[1] + ": " + (off.taken ? "taken" : "REFUSED") + ", uses on " + off.wire);
                    continue;
                }
                multiWarp(ctx, true);
                long m = LogTap.mark();
                return name.equals(KEEP) ? keep(ctx, failures, t, start, yaw, m)
                        : name.equals(WORLD) ? nextWorld(ctx, failures, t, start, yaw, m) : mana(ctx, failures, t, start, yaw, m);
            }
            failures.add("no press made 5+ hops to measure");
            return "";
        } finally {
            zpew(ctx, "setMultiWarps", false);
            zpew(ctx, "setNoBlink", false);
            hisLore(ctx, false);
            ctx.runOnClient(mc -> Mod.staticCall("playerstats.PlayerStatsFeature", "resetManaReading"));
        }
    }

    private static String keep(ClientGameTestContext ctx, List<String> failures, int[] t, Vec3 start, float yaw, long m) {
        WarpDrop.arm(0);
        Flight whole = fly(ctx, t);
        int[] chain = firstChain(ctx);
        backTo(ctx, start, yaw);
        WarpDrop.arm(chain[0] + 1);
        WarpDrop.count = chain[1] - 1;
        Flight lost = fly(ctx, t);
        int refused = WarpDrop.dropped;
        backTo(ctx, start, yaw);
        WarpDrop.arm(0);
        Flight next = fly(ctx, t);
        String facts = "a chain of " + chain[1] + " landed whole; the next flight sent " + lost.most + " in a tick and had " + refused
                + " refused; the flight after it sent " + next.most + " in a tick; chat " + fallbacks(m);
        println(facts);
        if (whole.most < 3 || lost.most < 3 || refused < 2) {
            failures.add("no whole chain and refused chain (nothing tested): " + facts);
        }
        if (next.most < 3) {
            failures.add("one refused chain switched chains off on a server that had just run one whole: " + facts);
        }
        if (!fallbacks(m).isEmpty()) {
            failures.add("chat says chains go one warp a tick: " + facts);
        }
        if (!arrived(ctx, t, whole) || !arrived(ctx, t, lost) || !arrived(ctx, t, next)) {
            failures.add("a flight did not get there: " + facts);
        }
        return facts;
    }

    private static String nextWorld(ClientGameTestContext ctx, List<String> failures, int[] t, Vec3 start, float yaw, long m) {
        WarpDrop.arm(2);
        WarpDrop.count = 1000;
        Flight lost = fly(ctx, t, () -> {
            if (LogTap.since(m).stream().anyMatch(l -> l.contains("never landed"))) {
                WarpDrop.count = 0;
            }
        });
        int refused = WarpDrop.dropped;
        backTo(ctx, start, yaw);
        WarpDrop.arm(0);
        Flight same = fly(ctx, t);
        List<String> said = fallbacks(m);
        Object[] floor = ctx.computeOnClient(mc -> publishedFloor());
        command(ctx, "execute in minecraft:the_end run tp @a 1000.5 100 1000.5");
        ctx.waitFor(mc -> mc.level != null && mc.level.dimension() == net.minecraft.world.level.Level.END, 400);
        ctx.waitTicks(5);
        backTo(ctx, start, yaw);
        SimEtherTicksTests.awaitFloorChunks(ctx);
        // The level change emptied the live map, and the sim tells it the floor only as it builds one.
        ctx.runOnClient(mc -> Mod.staticCall("livemap.LiveMapFeature", "publishSimFloor", floor));
        ctx.waitTicks(100);
        bar(ctx, 9000);
        WarpDrop.arm(0);
        Flight next = fly(ctx, t);
        int lines = fallbacks(m).size();   // before the facts are printed: they quote the line
        String facts = "first chain: " + lost.most + " in a tick, " + refused + " refused, chat " + said + "; same world: up to "
                + same.most + " in a tick; next world of the connection: up to " + next.most + " in a tick, chat lines in all "
                + lines;
        println(facts);
        if (lost.most < 3 || refused < 2) {
            failures.add("the first chain was not refused (nothing tested): " + facts);
        }
        if (same.most != 1) {
            failures.add("the fallback did not act in the same world: " + facts);
        }
        if (said.size() != 1 || lines != 1) {
            failures.add("not one chat line about the fallback: " + facts);
        }
        if (next.most < 3) {
            failures.add("the next world of the connection started without Multi Warps: " + facts);
        }
        if (!arrived(ctx, t, lost) || !arrived(ctx, t, same) || !arrived(ctx, t, next)) {
            failures.add("a flight did not get there: " + facts);
        }
        return facts;
    }

    private static String mana(ClientGameTestContext ctx, List<String> failures, int[] t, Vec3 start, float yaw, long m) {
        int cap = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(ZPEW, "burstCap", 20));
        Flight stale = poorFlight(ctx, t, 9000, "\u00a7c\u00a7lNOT ENOUGH MANA", new int[2]);
        long unpaid = LogTap.since(m).stream().filter(l -> l.contains("was not paid for (mana)")).count();
        int capAfter = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(ZPEW, "burstCap", 20));
        backTo(ctx, start, yaw);
        int[] poor = new int[2];
        long cost = warpCost(ctx);
        Flight held = poorFlight(ctx, t, 106, manaBar(34), poor);
        backTo(ctx, start, yaw);
        WarpDrop.arm(0);
        Flight next = fly(ctx, t);
        String facts = "bar 9000, mana for one: " + stale.most + " in a tick, " + unpaid + " loss(es) put down to mana, width cap " + cap
                + " -> " + capAfter + "; bar 106 at " + cost + " a warp: " + poor[0] + " sent before the refill, " + poor[1] + " of them refused;"
                + " the next flight sent " + next.most + " in a tick; chat " + fallbacks(m);
        println(facts);
        if (stale.most < 3) {
            failures.add("the chain on the stale bar never left (nothing tested): " + facts);
        }
        if (unpaid < 1 || capAfter != cap) {
            failures.add("a loss for lack of mana counted against the server: " + facts);
        }
        if (poor[0] != 1 || poor[1] != 0) {
            failures.add("warps left that the mana did not pay for: " + facts);
        }
        if (next.most < 3 || !fallbacks(m).isEmpty()) {
            failures.add("running out of mana switched chains off: " + facts);
        }
        if (!arrived(ctx, t, stale) || !arrived(ctx, t, held) || !arrived(ctx, t, next)) {
            failures.add("a flight did not get there: " + facts);
        }
        return facts;
    }

    /** A flight while the server has mana for its first warp only: the bar shows {@code before}, {@code after} a tick behind
     *  that warp, and 30 ticks later mana is back. {@code poor}: the uses sent and refused until then. */
    private static Flight poorFlight(ClientGameTestContext ctx, int[] t, int before, String after, int[] poor) {
        bar(ctx, before);
        WarpDrop.arm(2);
        WarpDrop.count = 1000;
        int[] ticks = {0};
        return fly(ctx, t, () -> {
            if (WarpDrop.seen == 0) {
                return;
            }
            if (++ticks[0] == 1) {
                bar(ctx, after);
            } else if (ticks[0] == 30) {
                poor[0] = WarpDrop.seen;
                poor[1] = WarpDrop.dropped;
                WarpDrop.count = 0;
                bar(ctx, 9000);
            }
        });
    }

    /** Of the flight just flown: the 1-based number of the first use of its first tick with three or more, and how many. */
    private static int[] firstChain(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            int before = 0;
            for (int i = 0; i < PacketTrace.tickCount(); i++) {
                int n = java.util.Collections.frequency(PacketTrace.sentOn(i), "use_item");
                if (n > 2) {
                    return new int[]{before + 1, n};
                }
                before += n;
            }
            return new int[]{0, 0};
        });
    }

    static List<String> fallbacks(long m) {
        return LogTap.since(m).stream().filter(l -> l.contains("[CHAT]") && l.contains("one warp a tick")).toList();
    }

    /** Whether the flight ended in the tile it was pressed to (its center to a corner is 22.6 blocks). */
    private static boolean arrived(ClientGameTestContext ctx, int[] t, Flight f) {
        BlockPos cell = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{t[0]}));
        return Math.hypot(f.end.x - cell.getX(), f.end.z - cell.getZ()) < 23;
    }

    private static void zpew(ClientGameTestContext ctx, String setter, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(ZPEW_CONFIG), setter, on));
    }

    /** His action bar, with Hypixel's own icons behind the numbers. */
    static String manaBar(int mana) {
        return String.format(java.util.Locale.US, "\u00a7c9,983/12,382\uE010     \u00a7a4,395\uE008     \u00a7b%,d/9,494\uE003", mana);
    }

    static void bar(ClientGameTestContext ctx, int mana) {
        bar(ctx, manaBar(mana));
    }

    static void bar(ClientGameTestContext ctx, String text) {
        ctx.runOnClient(mc -> Mod.staticCall("playerstats.PlayerStatsFeature", "onActionBar",
                (Object) net.minecraft.network.chat.Component.literal(text)));
    }

    /** The live map's floor as the arguments of {@code LiveMapFeature.publishSimFloor}. Client thread. */
    private static Object[] publishedFloor() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cells = new int[121];
        int[] doors = new int[121];
        for (int i = 0; i < 121; i++) {
            cells[i] = (Integer) Mod.call(layout, "roomOfCell", i);
            doors[i] = (Integer) Mod.call(layout, "doorType", i);
        }
        String[] names = new String[(Integer) Mod.call(layout, "roomCount")];
        int[][] clay = new int[names.length][];
        for (int i = 0; i < names.length; i++) {
            names[i] = (String) Mod.call(layout, "name", i);
            clay[i] = (int[]) Mod.call(layout, "clayRotation", i);
        }
        return new Object[]{cells, doors, names, clay};
    }

    private static volatile boolean loreOn;
    private static boolean loreHooked;

    /** While on, every Aspect of the Void wears his own one's ability lines (a recorder session; U+E003 is Hypixel's mana
     *  icon), put back each tick: the sim writes its own tooltip, 10 mana a warp, over them every second. */
    static void hisLore(ClientGameTestContext ctx, boolean on) {
        loreOn = on;
        if (!loreHooked) {
            loreHooked = true;
            var lore = new net.minecraft.world.item.component.ItemLore(java.util.stream.Stream.of(
                    "Ability: Instant Transmission RIGHT CLICK", "Mana Cost: 18\uE003",
                    "Ability: Ether Transmission SNEAK RIGHT CLICK", "Soulflow Cost: 1", "Mana Cost: 72\uE003")
                    .map(s -> (net.minecraft.network.chat.Component) net.minecraft.network.chat.Component.literal(s)).toList());
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
                if (!loreOn) {
                    return;
                }
                for (var player : server.getPlayerList().getPlayers()) {
                    for (var stack : player.getInventory().getNonEquipmentItems()) {
                        if (stack.is(net.minecraft.world.item.Items.DIAMOND_SHOVEL)) {
                            stack.set(net.minecraft.core.component.DataComponents.LORE, lore);
                        }
                    }
                }
            });
        }
        ctx.waitTicks(10);
    }

    /** What the held item's tooltip says one etherwarp costs, as the mod reads it. */
    static long warpCost(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) Mod.staticCall("playerstats.PlayerStatsFeature", "abilityCost",
                mc.player.getMainHandItem(), true)).longValue());
    }

    private static void command(ClientGameTestContext ctx, String command) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(), command));
        });
    }
}
