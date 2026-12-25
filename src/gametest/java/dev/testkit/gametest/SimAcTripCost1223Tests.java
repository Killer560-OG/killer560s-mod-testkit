package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketWatch;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1223-sim-ac-tripcost-*</b> (mod ac-tripcost-1223; killer560 2026-12-23: "Why did it just run in Waterfall? There is no
 * world in which that was faster than ether warping"): Waterfall, the spot he stood on at 11:48:17 AM, the starred mobs of
 * that moment and his speed.
 * <ul>
 *   <li>waterfall: the run's first trip takes about 27 ticks (here his inventory holds it up; his went by a prince's tomb),
 *       then that spot: the move to the group is a warp, priced as one. Origin prices it by that one trip (25) and walks.</li>
 *   <li>offroute: the same walk with every trip priced out: it ends with the group in reach, near its planned ticks. His
 *       ended "off route" four blocks short although he was on his way.</li>
 *   <li>walk: the mob stands one step out of reach and no warp lands on that step or past it: he walks.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTripCost1223Tests implements FabricClientGameTest {

    private static final String WATERFALL = "1223-sim-ac-tripcost-waterfall";
    private static final String OFF_ROUTE = "1223-sim-ac-tripcost-offroute";
    private static final String WALK = "1223-sim-ac-tripcost-walk";
    private static final String ROOM = "Waterfall";
    /** Room-relative (his Waterfall: rotation 90, clay -10,-168): his spot, the mobs, and the first trip's two ends. */
    private static final double[] SPOT = {99.5, 71, 19.5};
    private static final double[][] MOBS = {{113.5, 69, 11.5}, {112.5, 69, 17.5}, {112.5, 69, 19.5}, {114.5, 69, 13.5},
            {115.5, 69, 12.5}, {74.5, 60, 12.5}, {74.5, 60, 16.5}, {73.5, 60, 15.5}};
    private static final double[] FAR = {101.5, 71, 9.5};
    private static final double[] BY_THE_TOMB = {100.5, 39, 6.5};
    /** Speed: his 0.79 blocks a tick there, and his usual 1.15. */
    private static final int SLOW = 281;
    private static final int FAST = 410;
    /** What two warps to the group may be priced at most (they take about 6). */
    private static final int DEAR = 8;

    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String PRICE = "livemap.autoclear.TripPrice";

    private static final Pattern MOVE = Pattern.compile("\\[AutoClear\\] move to (.+?): walk (?:~(\\d+) ticks \\(.*\\)|none.*)"
            + " vs etherwarp ~(\\d+) ticks \\((\\d+) warp\\(s\\), ([\\d.]+) blocks straight\\) - (walking|etherwarp)");
    private static final Pattern TRIP = Pattern.compile("\\[AutoClear\\] trip time: (.+) - (\\d+) tick\\(s\\), (\\d+) use\\(s\\) sent");
    private static final Pattern WALKED = Pattern.compile("\\[ShortWalk\\] Auto Clear: walk to .+? ended - (.+) \\(sprinted \\d+ of (\\d+) tick");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (String n : List.of(WATERFALL, OFF_ROUTE, WALK)) {
            if (!Scenario.skip(n)) {
                names.add(n);
            }
        }
        if (names.isEmpty()) {
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        String none = !Mod.isCheat() ? "Auto Clear is cheat build only"
                : SimMapTests.copyRoomsForOthers() < 20 ? "needs real room captures and room database" : null;
        if (none != null) {
            names.forEach(n -> Scenario.skipped(n, none));
            return;
        }
        int renderBefore = enter(ctx);
        List<String> failed = new ArrayList<>();
        try {
            build(ctx);
            for (String n : names) {
                List<String> facts = new ArrayList<>();
                List<String> bad = new ArrayList<>();
                try {
                    if (n.equals(WATERFALL)) {
                        waterfall(ctx, facts, bad);
                    } else if (n.equals(OFF_ROUTE)) {
                        offRoute(ctx, facts, bad);
                    } else {
                        walk(ctx, facts, bad);
                    }
                } catch (Throwable t) {
                    bad.add("threw " + t);
                    t.printStackTrace(System.out);
                }
                String detail = (bad.isEmpty() ? "" : String.join("; ", bad) + " | ") + String.join("; ", facts);
                System.out.println("[" + n + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
                Report.caseStarted(n);
                Report.caseFinished(n, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
                SuiteVerdict.finished(n);
                if (!bad.isEmpty()) {
                    failed.add(n + ": " + String.join("; ", bad));
                }
            }
        } finally {
            leave(ctx, renderBefore);
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" || ", failed));
        }
    }

    // ------------------------------------------------------------------------------------------------ the rows

    private static void waterfall(ClientGameTestContext ctx, List<String> facts, List<String> bad) {
        speed(ctx, SLOW);
        SimKit.pinTripPrice(ctx, 0);
        stand(ctx, real(ctx, FAR));
        List<SimAutoClearTests.Placed> deep = spawn(ctx, BY_THE_TOMB);
        int[] menu = {0, 0, 0};
        long m = LogTap.mark();
        clear(ctx, "first trip", t -> hold(ctx, menu), new AtomicReference<>());
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        int[] odd = {0, 0};
        for (int[] trip : trips(m)) {
            odd = trip[0] > odd[0] ? trip : odd;
        }
        facts.add("the run's first trip took " + odd[0] + " ticks with " + odd[1] + " uses");
        if (odd[0] < 20 || odd[1] < 3 || !dead(ctx, deep)) {
            bad.add("premise: no long first trip (" + odd[0] + " ticks, " + odd[1] + " uses, mob dead " + dead(ctx, deep) + ")");
        }
        if (Mod.has(PRICE)) {
            // His sample itself: 27 ticks with 12 uses moves the price of two warps by a tick at most.
            int[] g = ctx.computeOnClient(mc -> {
                int was = (Integer) Mod.staticCall(PRICE, "guess", 2, 12.2);
                Mod.staticCall(PRICE, "learn", 6, false, 27);
                return new int[]{was, (Integer) Mod.staticCall(PRICE, "guess", 2, 12.2)};
            });
            facts.add("two warps priced " + g[0] + ", after a 27 tick sample " + g[1]);
            if (g[0] > DEAR || Math.abs(g[1] - g[0]) > 1) {
                bad.add("one odd trip moved the price of two warps from " + g[0] + " to " + g[1]);
            }
        }

        stand(ctx, real(ctx, SPOT));
        List<SimAutoClearTests.Placed> mobs = spawn(ctx, MOBS);
        AtomicReference<String> end = new AtomicReference<>();
        m = LogTap.mark();
        SimAutoClearTests.Result r = clear(ctx, "his spot", t -> { }, end);
        Matcher move = first(m, MOVE);
        List<int[]> trips = trips(m);
        facts.add("his spot: " + (move == null ? "no walk-or-warp choice" : move.group()) + "; trips {ticks, uses} "
                + java.util.Arrays.deepToString(trips.toArray()) + "; " + r.ticks + " ticks, " + r.uses + " uses, " + end.get());
        if (move == null) {
            bad.add("Auto Clear never weighed a walk against the etherwarp at his spot");
        } else if (move.group(6).equals("walking")) {
            bad.add("it walked ~" + move.group(2) + " ticks against " + move.group(4) + " warps priced " + move.group(3));
        } else if (Integer.parseInt(move.group(3)) > DEAR) {
            bad.add(move.group(4) + " warps over " + move.group(5) + " blocks priced " + move.group(3));
        }
        if (trips.isEmpty() || trips.get(0)[1] < 1 || trips.get(0)[0] > 12) {
            bad.add("the first move to the group was no quick etherwarp trip");
        }
        ended(ctx, mobs, end, bad);
    }

    private static void offRoute(ClientGameTestContext ctx, List<String> facts, List<String> bad) {
        speed(ctx, SLOW);
        stand(ctx, real(ctx, SPOT));
        List<SimAutoClearTests.Placed> mobs = spawn(ctx, MOBS);
        AtomicReference<String> end = new AtomicReference<>();
        long m = LogTap.mark();
        SimKit.pinTripPrice(ctx, 40);
        try {
            clear(ctx, "the walk", t -> { }, end);
        } finally {
            SimKit.pinTripPrice(ctx, 0);
        }
        walked(m, 3, facts, bad);
        ended(ctx, mobs, end, bad);
    }

    private static void walk(ClientGameTestContext ctx, List<String> facts, List<String> bad) {
        speed(ctx, FAST);
        SimKit.pinTripPrice(ctx, 0);
        tunnel(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setHyperionHops", false));
        AtomicReference<String> end = new AtomicReference<>();
        stand(ctx, real(ctx, new double[]{TUNNEL[0] + 0.5, TUNNEL[1], TUNNEL[2] + 0.5}));
        List<SimAutoClearTests.Placed> mob = spawn(ctx, new double[]{TUNNEL[0] + 6.5, TUNNEL[1], TUNNEL[2] + 0.5});
        long m = LogTap.mark();
        clear(ctx, "the step", t -> { }, end);
        int took = walked(m, 1, facts, bad);
        Matcher move = first(m, MOVE);
        if (move != null && took >= Integer.parseInt(move.group(3))) {
            bad.add("the walk took " + took + " ticks, the etherwarp was priced " + move.group(3));
        }
        ended(ctx, mob, end, bad);
    }

    /** The first move was a walk that ended with the mob in reach, at most {@code late} ticks over its plan; its ticks. */
    private static int walked(long mark, int late, List<String> facts, List<String> bad) {
        Matcher move = first(mark, MOVE);
        Matcher walk = first(mark, WALKED);
        facts.add((move == null ? "no walk-or-warp choice" : move.group()) + "; " + (walk == null ? "no walk" : walk.group() + "(s))"));
        if (move == null || walk == null || !move.group(6).equals("walking")) {
            bad.add("Auto Clear did not walk");
            return 0;
        }
        int ticks = Integer.parseInt(walk.group(2));
        if (!walk.group(1).startsWith("in reach")) {
            bad.add("the walk ended " + walk.group(1) + " after " + ticks + " ticks");
        } else if (ticks > Integer.parseInt(move.group(2)) + late) {
            bad.add("the walk took " + ticks + " ticks, planned " + move.group(2));
        }
        return ticks;
    }

    private static void ended(ClientGameTestContext ctx, List<SimAutoClearTests.Placed> mobs, AtomicReference<String> end,
                              List<String> bad) {
        if (!dead(ctx, mobs) || !"done".equals(end.get())) {
            bad.add("the room was not cleared (" + SimAutoClearTests.aliveReport(ctx, mobs).values() + ", " + end.get() + ")");
        }
    }

    // ------------------------------------------------------------------------------------------------ the log

    private static Matcher first(long mark, Pattern p) {
        for (String l : LogTap.since(mark)) {
            Matcher x = p.matcher(l);
            if (x.find()) {
                return x;
            }
        }
        return null;
    }

    /** {ticks, uses} of every etherwarp trip Auto Clear timed since {@code mark}. */
    private static List<int[]> trips(long mark) {
        List<int[]> out = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            Matcher x = TRIP.matcher(l);
            if (x.find() && !x.group(1).startsWith("walking")) {
                out.add(new int[]{Integer.parseInt(x.group(2)), Integer.parseInt(x.group(3))});
            }
        }
        return out;
    }

    // ------------------------------------------------------------------------------------------------ the scene

    /**
     * His inventory opens on the trip's first use for 15 ticks and on the next one for 12: a path waits for it, and gives up
     * only after 20 ticks without a landing. {@code s}: the step, its ticks, the uses sent when it began.
     */
    private static void hold(ClientGameTestContext ctx, int[] s) {
        int uses = PacketWatch.itemUses();
        s[1]++;
        boolean open = (s[0] == 0 || s[0] == 2) && uses > s[2];
        boolean close = s[0] == 1 && s[1] >= 15 || s[0] == 3 && s[1] >= 12;
        if (open || close) {
            ctx.runOnClient(mc -> McCompat.setScreen(mc, open
                    ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player) : null));
            s[0]++;
            s[1] = 0;
            s[2] = uses;
        }
    }

    /** The first air block of a tunnel inside solid stone, eight long; its second block holds two signs: no warp lands
     *  there, no look gets past them, and he walks through. */
    private static final int[] TUNNEL = {40, 80, 16};

    private static void tunnel(ClientGameTestContext ctx) {
        List<BlockPos> stone = new ArrayList<>();
        List<BlockPos> air = new ArrayList<>();
        List<BlockPos> signs = new ArrayList<>();
        for (int x = -7; x <= 14; x++) {
            for (int y = -7; y <= 8; y++) {
                for (int z = -7; z <= 7; z++) {
                    boolean open = z == 0 && (y == 0 || y == 1) && x >= 0 && x < 8;
                    (open ? x == 1 ? signs : air : stone).add(new BlockPos(TUNNEL[0] + x, TUNNEL[1] + y, TUNNEL[2] + z));
                }
            }
        }
        List<BlockPos> real = new ArrayList<>();
        ctx.runOnClient(mc -> {
            for (List<BlockPos> l : List.of(stone, air, signs)) {
                l.forEach(b -> real.add(BlockPos.containing(toReal(b.getX() + 0.5, b.getY(), b.getZ() + 0.5))));
            }
        });
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (int i = 0; i < real.size(); i++) {
                    var to = i < stone.size() ? Blocks.STONE : i < stone.size() + air.size() ? Blocks.AIR : Blocks.OAK_SIGN;
                    server.overworld().setBlock(real.get(i), to.defaultBlockState(), 2 | 16);
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 400);
        ctx.waitTicks(40);
    }

    private static SimAutoClearTests.Result clear(ClientGameTestContext ctx, String label, IntConsumer perTick,
                                                  AtomicReference<String> end) {
        return SimAutoClear1020Tests.runCaseWith(ctx, label, () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> end.set("done"), (Consumer<String>) w -> end.set("gave up: " + w)}), perTick);
    }

    /** The room is uncleared again and holds a starred mob on each spot. */
    private static List<SimAutoClearTests.Placed> spawn(ClientGameTestContext ctx, double[]... spots) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class}, new Object[]{ROOM}));
        List<BlockPos> at = new ArrayList<>();
        for (double[] s : spots) {
            at.add(BlockPos.containing(real(ctx, s)));
        }
        List<SimAutoClearTests.Placed> placed = SimAutoClear1020Tests.spawnAt(ctx, ROOM, at);
        ctx.waitTicks(20);
        if (placed.size() != spots.length || SimKit.starred(ctx) != spots.length) {
            throw new AssertionError("premise: " + placed.size() + " of " + spots.length + " mobs placed, " + SimKit.starred(ctx) + " seen");
        }
        return placed;
    }

    private static boolean dead(ClientGameTestContext ctx, List<SimAutoClearTests.Placed> mobs) {
        return SimAutoClearTests.aliveReport(ctx, mobs).values().stream().allMatch("dead"::equals);
    }

    private static Vec3 toReal(double x, double y, double z) {
        Object f = ModUnderTest.staticCall(COORDS + "$Frame", "current");
        return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{f.getClass(), double.class, double.class,
                double.class}, new Object[]{f, x, y, z});
    }

    private static Vec3 real(ClientGameTestContext ctx, double[] r) {
        return ctx.computeOnClient(mc -> toReal(r[0], r[1], r[2]));
    }

    private static void stand(ClientGameTestContext ctx, Vec3 at) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(server.overworld(), at.x, at.y, at.z,
                    Set.of(Relative.Y_ROT, Relative.X_ROT), 0f, 0f, false));
        });
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround() && mc.player.position().distanceTo(at) < 0.1); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(30);
        Vec3 now = ctx.computeOnClient(mc -> mc.player.position());
        if (now.distanceTo(at) > 0.1) {
            throw new AssertionError("premise: he does not stand on " + at + " but at " + now);
        }
    }

    private static void speed(ClientGameTestContext ctx, int hypixel) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSpeed", "set",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, hypixel}));
        ctx.waitTicks(5);
    }

    // ------------------------------------------------------------------------------------------------ the world

    private static int enter(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
            mc.options.renderDistance().set(16);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{false});
        });
        return renderBefore;
    }

    private static void build(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && ModUnderTest.staticCall(COORDS + "$Frame", "current") != null, 1800);
        ctx.waitTicks(60);
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(id).getInventory();
                for (int i = 0; i < 36; i++) {
                    String item = i == 0 ? "ASPECT_OF_THE_VOID" : i == 1 ? "HYPERION" : null;
                    inv.setItem(i, item == null ? ItemStack.EMPTY : (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build",
                            new Class<?>[]{String.class}, new Object[]{item}));
                }
                given.set(true);
            });
            mc.player.getInventory().setSelectedSlot(0);
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
            ModUnderTest.set(cfg, "setWalkWhenFaster", true);
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.runOnClient(mc -> Mod.setField("scorecalc.ScoreCalculatorFeature", "princeKilled", true));   // no tomb trips
    }

    private static void leave(ClientGameTestContext ctx, int renderBefore) {
        SimKit.pinTripPrice(ctx, 0);
        speed(ctx, 100);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(AUTO, "cancel");
            ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setHyperionHops", true);
            ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{true});
            ModUnderTest.staticCall(SIM_STATE, "leave");
            mc.options.renderDistance().set(renderBefore);
            mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            });
        });
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() -> McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
    }
}
