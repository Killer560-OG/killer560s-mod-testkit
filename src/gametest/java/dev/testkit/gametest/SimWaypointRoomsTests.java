package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import static dev.testkit.gametest.SimKit.enumClass;

/**
 * 1101-wp-*: Secret Waypoints' lever, crypt and prince waypoints against his to-do Doc of 2026-11-01 (mod branch
 * doc-secrets-1101). Every room is built on its own in the dungeon sim from his captures; every expected block comes from
 * the capture (capture coordinates, resolved through the sim's own placement with {@code SimRoomLevers.capturedWorld}),
 * never from the mod.
 * <ul>
 *   <li>{@code 1101-wp-pressure-levers}: Pressure Plates shows exactly its two real levers (by the item at capture 6,71,26
 *       and on the oak log at 22,83,16), none of the sixteen cauldron levers at y 97 - which are on the client (premise).</li>
 *   <li>{@code 1101-wp-mines-levers}: Mines' crypt over two levers: the lower floor lever (15,80,4) is shown, the wall
 *       lever on red wool above it (15,81,5) is not; the crypt's box reaches down over its stair legs to y 81.</li>
 *   <li>{@code 1101-wp-waterboard}: Water Board's seven puzzle levers are on the client and no lever waypoint is drawn,
 *       and the mod's log says it skipped the room's levers (the feature acted).</li>
 *   <li>{@code 1101-wp-prison-crypt}: Prison Cell has exactly one crypt, the 4x1 row of slabs (capture x 24..27, y 70,
 *       z 21), boxed from the polished andesite under it (y 69) to the slab tops (y 70.5) and nothing to the side.</li>
 *   <li>{@code 1101-wp-teleport-nocrypt}: Teleport Maze has no crypt: its 3x2 slab run on the floor is on the client and
 *       the scanner logs it rejected as a floor mat.</li>
 *   <li>{@code 1101-wp-flags}: Flags' brazier prince is boxed y 69 .. 70.5 (its stair legs whole, not their top half);
 *       a lid with a raised row of double slabs (capture 44..46, 88, 47..50) reaches y 89; a crypt blown open on the
 *       server leaves the waypoint list within 2 client ticks of its blocks going on the client; 5 crypts in the tab list
 *       hide the crypts (and switching Hide Crypts After 5 off brings them back); "A Prince falls" hides the prince.</li>
 *   <li>{@code 1102-diag-wp-roomchange} (mod diag-1101, owner evidence for "if i leave trap then it still keeps their
 *       waypoints loaded"): walking out of Pressure Plates writes ONE "room change" line naming the room left and 0
 *       waypoints outside the room he is in, and no "still drawing" line; walking back in writes one more; six doorway
 *       flips as fast as the server moves him write fewer lines than flips (at most one a second); the waypoints back in
 *       the room are the ones before (the log changes nothing).</li>
 *   <li>{@code 1102-diag-wp-gold} (owner evidence for Flags' gold prince, p08): a gold block set beside the raised-row
 *       crypt's legs (one out, one down) makes the lid's "PRINCE found (gold beside a lid)" line list the gold's
 *       coordinates and draws the prince waypoint there (the goldBeside rule, which no capture exercises, acted); since
 *       timerbugs-1216 no scan writes a "[CryptScan] gold block" line (one per gold block was log spam).</li>
 *   <li>{@code 1101-wp-item-walkaway}: an item secret's entity is removed while he stands outside the room (no waypoints
 *       there), and its waypoint is gone when he comes back while the room's other item waypoint stays.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimWaypointRoomsTests implements FabricClientGameTest {

    private static final String NAME = "1101-wp";
    private static final String[] CASES = {"1223-wp-ether-add-refused", "1101-wp-pressure-levers", "1101-wp-mines-levers", "1101-wp-waterboard",
            "1101-wp-prison-crypt", "1101-wp-teleport-nocrypt", "1101-wp-item-walkaway", "1101-wp-flags",
            "1102-diag-wp-roomchange", "1102-diag-wp-gold", "1113-wp-community", "1113-wp-community-fetch", "1118-wp-gold-essence", "1211-wp-own-routes", "1214-wp-ether-nodefaults",
            "1213-wp-ether-odin-import", "1223-wp-ether-commands"};

    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_LEVERS = "com.killer560.hub.roomsim.SimRoomLevers";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String CFG = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
    private static final String FEATURE = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
    private static final String SCORE = "com.killer560.hub.scorecalc.ScoreCalculatorFeature";
    private static final String LIVE_MAP = "com.killer560.hub.livemap.LiveMapFeature";

    private static UUID playerId;
    private static String currentRoom;
    private static final List<String> RESULTS = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> selected = new ArrayList<>();
        for (String c : CASES) {
            if (!Scenario.skip(c)) {
                selected.add(c);
            }
        }
        if (selected.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            for (String c : selected) {
                Scenario.skipped(c, "needs room captures and room database");
            }
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        Object cfg = ModUnderTest.config(CFG);
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setShowCrypts", true);
                ModUnderTest.set(cfg, "setShowPrinces", true);
            });
            for (String c : selected) {
                long mark = LogTap.mark();
                try {
                    say("---- " + c + " ----");
                    switch (c) {
                        case "1223-wp-ether-add-refused" -> etherAddRefused(ctx);
                        case "1101-wp-pressure-levers" -> pressureLevers(ctx);
                        case "1101-wp-mines-levers" -> minesLevers(ctx);
                        case "1101-wp-waterboard" -> waterBoard(ctx, mark);
                        case "1101-wp-prison-crypt" -> prisonCrypt(ctx);
                        case "1101-wp-teleport-nocrypt" -> teleportMaze(ctx, mark);
                        case "1101-wp-item-walkaway" -> itemWalkAway(ctx);
                        case "1101-wp-flags" -> flags(ctx, cfg);
                        case "1102-diag-wp-roomchange" -> roomChange(ctx);
                        case "1102-diag-wp-gold" -> goldPrince(ctx);
                        case "1113-wp-community" -> communityRoute(ctx);
                        case "1113-wp-community-fetch" -> communityFetch();
                        case "1211-wp-own-routes" -> ownRoutes(ctx);
                        case "1214-wp-ether-nodefaults" -> etherNoDefaults(ctx);
                        case "1213-wp-ether-odin-import" -> etherImport(ctx);
                        case "1223-wp-ether-commands" -> etherCommands(ctx);
                        case "1118-wp-gold-essence" -> goldEssence(ctx);
                        default -> throw new AssertionError("no such case " + c);
                    }
                    RESULTS.add(c + " PASS");
                    System.out.println("[" + c + "] PASS");
                } catch (Throwable t) {
                    RESULTS.add(c + " FAIL: " + t.getMessage());
                    System.out.println("[" + c + "] FAIL: " + t);
                    List<String> since = LogTap.since(mark);
                    for (String l : since.subList(Math.max(0, since.size() - 40), since.size())) {
                        System.out.println("[" + c + "]   log: " + l);
                    }
                    dev.testkit.harness.SuiteVerdict.failCase(c, t);
                    if (ctx.computeOnClient(mc -> mc.level == null && mc.getSingleplayerServer() == null)) {
                        // nothing else depends on a world; the next case builds its own
                        say("no world after " + c);
                    }
                }
            }
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.set(cfg, "setShowCrypts", false);
                    ModUnderTest.set(cfg, "setShowPrinces", false);
                    ModUnderTest.set(cfg, "setHideCryptsAfterFive", true);
                    ModUnderTest.set(cfg, "setHidePrincesAfterOne", true);
                    ModUnderTest.set(cfg, "setEnabled", false);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            teardown(ctx);
        }
        say("SUMMARY");
        for (String r : RESULTS) {
            say("  " + r);
        }
    }

    // ============================================================================================ cases

    private void pressureLevers(ClientGameTestContext ctx) {
        build(ctx, "Pressure Plates");
        BlockPos byItem = capW(ctx, 6, 71, 26);
        BlockPos onLog = capW(ctx, 22, 83, 16);
        List<BlockPos> cauldron = new ArrayList<>();
        for (int x : new int[]{17, 18, 25, 26, 38, 39, 46, 47}) {
            cauldron.add(capW(ctx, x, 97, 15));
            cauldron.add(capW(ctx, x, 97, 17));
        }
        // Premise: all eighteen levers are on the client.
        List<BlockPos> all = new ArrayList<>(cauldron);
        all.add(byItem);
        all.add(onLog);
        standNear(ctx, onLog);
        ctx.waitFor(mc -> all.stream().allMatch(p -> mc.level.getBlockState(p).is(Blocks.LEVER)), 600);
        List<BlockPos> levers = waitFor(ctx, "LEVER", l -> l.contains(onLog) && l.contains(byItem), 100);
        say("Pressure Plates lever waypoints " + levers);
        check(levers.contains(onLog) && levers.contains(byItem), "the two real levers are not both shown: " + levers);
        List<BlockPos> wrong = new ArrayList<>();
        for (BlockPos p : cauldron) {
            if (levers.contains(p)) {
                wrong.add(p);
            }
        }
        check(wrong.isEmpty(), wrong.size() + " cauldron lever(s) shown: " + wrong);
        check(levers.size() == 2, "expected exactly 2 lever waypoints, got " + levers);
    }

    private void minesLevers(ClientGameTestContext ctx) {
        build(ctx, "Mines");
        BlockPos lower = capW(ctx, 15, 80, 4);
        BlockPos upper = capW(ctx, 15, 81, 5);
        standNear(ctx, lower);
        ctx.waitFor(mc -> mc.level.getBlockState(lower).is(Blocks.LEVER) && mc.level.getBlockState(upper).is(Blocks.LEVER),
                600);
        List<BlockPos> levers = waitFor(ctx, "LEVER", l -> l.contains(lower), 100);
        say("Mines lever waypoints " + levers + " (lower " + lower.toShortString() + ", upper " + upper.toShortString() + ")");
        check(levers.contains(lower), "the lower lever under the crypt is not shown");
        check(!levers.contains(upper), "the upper lever on red wool is shown");
        // The crypt over them: lid capture x 14..16, y 82, z 3..6 on stair legs at y 81.
        double[] box = findBox(ctx, "CRYPT", lid(ctx, 14, 16, 82, 3, 6), 100);
        say("Mines crypt over the levers: box " + fmt(box));
        int y = capW(ctx, 14, 82, 3).getY();
        check(box[1] == y - 1, "the crypt box starts at y " + box[1] + ", not over its legs at " + (y - 1));
        // This lid has a raised row of double slabs: its top is the double slabs' top.
        check(box[4] == y + 1.0, "the crypt box top is " + box[4] + ", not the double slabs' top " + (y + 1));
    }

    private void waterBoard(ClientGameTestContext ctx, long mark) {
        build(ctx, "Water Board");
        BlockPos floorLever = capW(ctx, 6, 60, 16);
        List<BlockPos> puzzle = List.of(floorLever, capW(ctx, 11, 61, 11), capW(ctx, 16, 61, 11), capW(ctx, 21, 61, 11),
                capW(ctx, 11, 61, 21), capW(ctx, 16, 61, 21), capW(ctx, 21, 61, 21));
        standNear(ctx, floorLever);
        // The sim lays the puzzle out per run, so not every capture lever need stand; at least some must (premise).
        int onClient = 0;
        for (int t = 0; t < 100 && onClient < puzzle.size(); t++) {
            ctx.waitTicks(1);
            onClient = ctx.computeOnClient(mc -> (int) puzzle.stream().filter(p -> mc.level.getBlockState(p).is(Blocks.LEVER))
                    .count());
        }
        say("Water Board: " + onClient + " of the capture's 7 levers are on the client");
        check(onClient >= 1, "none of Water Board's levers is on the client (nothing to measure)");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        boolean skipped = false;
        for (int t = 0; t < 100 && !skipped; t++) {
            ctx.waitTicks(1);
            skipped = LogTap.since(mark).stream().anyMatch(l -> l.contains("lever scan skipped: Water Board"));
        }
        List<BlockPos> levers = positions(ctx, "LEVER");
        say("Water Board: lever waypoints " + levers + ", skip logged " + skipped);
        check(skipped, "the mod never logged skipping Water Board's levers (the feature did not act there)");
        check(levers.isEmpty(), "Water Board shows lever waypoints: " + levers);
    }

    private void prisonCrypt(ClientGameTestContext ctx) {
        build(ctx, "Prison Cell");
        BlockPos a = capW(ctx, 24, 70, 21);
        standNear(ctx, a);
        ctx.waitFor(mc -> mc.level.getBlockState(a).is(Blocks.SMOOTH_STONE_SLAB), 600);
        double[] want = lid(ctx, 24, 27, 70, 21, 21);
        double[] box = findBox(ctx, "CRYPT", want, 100);
        List<double[]> all = boxes(ctx, "CRYPT");
        say("Prison Cell crypts " + all.size() + ": " + fmtAll(all));
        check(all.size() == 1, "Prison Cell should have exactly 1 crypt, has " + all.size());
        check(box[1] == a.getY() - 1 && box[4] == a.getY() + 0.5,
                "the box is not the slabs and the blocks right under them: " + fmt(box));
        check(box[0] == want[0] && box[3] == want[3] && box[2] == want[2] && box[5] == want[5],
                "the box reaches to the side: " + fmt(box) + " vs the row " + fmt(want));
    }

    /** A small fixture route (no download) for Andesite, in two room rotations, drawn from the room's own frame. */
    private static final String COMMUNITY = "com.killer560.hub.secretwaypoints.CommunityRoutes";
    private static final String COMMUNITY_FIXTURE = "{\"Version\":\"x\",\"Andesite-2\":[{\"locations\":[[1,70,28],[5,70,24]],"
            + "\"etherwarps\":[[2,69,28]],\"mines\":[],\"interacts\":[[6,69,22]],\"tnts\":[],\"enderpearls\":[],"
            + "\"secret\":{\"type\":\"interact\",\"location\":[6,69,22]}}]}";

    /** The download path end to end against a fake local server: parsed, cached on disk, and offline reads the cache. */
    private void communityFetch() {
        com.sun.net.httpserver.HttpServer server = null;
        String prop = "killer560.net.community-routes";
        String old = System.getProperty(prop);
        try {
            server = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
            final int[] hits = {0};
            server.createContext("/", ex -> {
                hits[0]++;
                byte[] body = COMMUNITY_FIXTURE.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                ex.sendResponseHeaders(200, body.length);
                try (java.io.OutputStream o = ex.getResponseBody()) { o.write(body); }
            });
            server.start();
            System.setProperty(prop, "http://127.0.0.1:" + server.getAddress().getPort());
            int rooms = (Integer) ModUnderTest.staticCall(COMMUNITY, "reloadForTest");
            check(hits[0] == 1, "the fake server was asked " + hits[0] + " times, want 1");
            check(rooms == 1, "download loaded " + rooms + " rooms, want 1");
            System.setProperty("killer560.net.offline", "true");
            int again = (Integer) ModUnderTest.staticCall(COMMUNITY, "roomCountForTest");
            check(again == 1, "rooms gone after the download: " + again);
            say("fetch: " + hits[0] + " request, " + rooms + " room, kept " + again);
        } catch (java.io.IOException e) {
            throw new AssertionError("fake server: " + e);
        } finally {
            System.clearProperty("killer560.net.offline");
            if (old == null) System.clearProperty(prop); else System.setProperty(prop, old);
            if (server != null) server.stop(0);
        }
    }

    private void communityRoute(ClientGameTestContext ctx) {
        Object cfg = ModUnderTest.config(CFG);
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setCommunityRoutes", true));
        double[] endToStart = new double[2];
        double[] endToEther = new double[2];
        try {
            for (int i = 0; i < 2; i++) {
                int rot = i * 90;
                ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest",
                        new Class<?>[]{int.class}, new Object[]{rot}));
                build(ctx, "Andesite");
                ctx.runOnClient(mc -> ModUnderTest.staticCall(COMMUNITY, "loadForTest",
                        new Class<?>[]{String.class}, new Object[]{COMMUNITY_FIXTURE}));
                List<BlockPos> wither = waitFor(ctx, "WITHER", l -> !l.isEmpty(), 600);
                check(wither.size() == 1, "Andesite has no wither waypoint at rotation " + rot);
                standNear(ctx, wither.get(0));
                for (int t = 0; t < 200 && (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(FEATURE,
                        "routePointsForTest")) == 0; t++) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
                    ctx.waitTicks(2);
                }
                int pts = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(FEATURE, "routePointsForTest"));
                check(pts == 3, "rotation " + rot + ": route line has " + pts + " points, want 3");
                net.minecraft.world.phys.Vec3 end = ctx.computeOnClient(mc -> (net.minecraft.world.phys.Vec3)
                        ModUnderTest.staticCall(FEATURE, "routePointForTest", new Class<?>[]{boolean.class}, new Object[]{true}));
                net.minecraft.world.phys.Vec3 start = ctx.computeOnClient(mc -> (net.minecraft.world.phys.Vec3)
                        ModUnderTest.staticCall(FEATURE, "routePointForTest", new Class<?>[]{boolean.class}, new Object[]{false}));
                BlockPos w = wither.get(0);
                check(Math.abs(end.x - (w.getX() + 0.5)) < 1e-6 && end.y == w.getY() + 0.5 && Math.abs(end.z - (w.getZ() + 0.5)) < 1e-6,
                        "rotation " + rot + ": the route ends at " + end + " but the room's own secret is at " + w.toShortString());
                List<double[]> ether = boxes(ctx, "ROUTE");
                check(ether.size() == 2, "rotation " + rot + ": want an etherwarp and a click box, have " + fmtAll(ether));
                endToStart[i] = end.distanceTo(start);
                double[] b = ether.get(0);
                endToEther[i] = Math.hypot(b[0] + 0.5 - end.x, b[2] + 0.5 - end.z);
                say("rotation " + rot + ": line " + start + " -> " + end + ", boxes " + fmtAll(ether));
            }
            check(Math.abs(endToStart[0] - endToStart[1]) < 1e-6 && Math.abs(endToEther[0] - endToEther[1]) < 1e-6,
                    "the route changed shape between rotations: " + endToStart[0] + "/" + endToStart[1] + " " + endToEther[0] + "/" + endToEther[1]);
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setCommunityRoutes", false));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
            ctx.waitTicks(30);
            check((Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(FEATURE, "routePointsForTest")) == 0
                    && boxes(ctx, "ROUTE").isEmpty(), "the route still draws with Community Routes OFF");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setCommunityRoutes", false);
                ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest", new Class<?>[]{int.class}, new Object[]{0});
            });
        }
    }

    private static final String EW = "com.killer560.hub.etherwarp.";

    /** Etherwarp Waypoints ships none: a fresh config draws nothing; an old config naming the removed Default set loads,
     *  draws and numbers his own waypoint, and /ew add works. */
    private void etherNoDefaults(ClientGameTestContext ctx) {
        Object cfg = ModUnderTest.config(EW + "EtherwarpWaypointsConfig");
        ctx.runOnClient(mc -> {
            ewClear();
            try {
                java.nio.file.Files.deleteIfExists(ewConfigFile());
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            ModUnderTest.staticCall(EW + "EtherwarpWaypointsConfig", "load");
            ModUnderTest.set(ModUnderTest.config(EW + "EtherwarpWaypointsConfig"), "setHighlightBlocks", true);
        });
        try {
            build(ctx, "Redstone Crypt");
            standNear(ctx, capW(ctx, 16, 69, 16));
            ctx.waitTicks(100);
            check(ewDrawn(ctx).isEmpty(), "a fresh config draws waypoints: " + ewDrawn(ctx));
            ctx.runOnClient(mc -> {
                ewAdd("tk-ew", "Redstone Crypt", 3, 90, 3);
                try {
                    java.nio.file.Files.createDirectories(ewConfigFile().getParent());
                    java.nio.file.Files.writeString(ewConfigFile(),
                            "{\"highlightBlocks\":true,\"set\":\"DEFAULT\",\"numbered\":false}");
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                ModUnderTest.staticCall(EW + "EtherwarpWaypointsConfig", "load");
            });
            for (int t = 0; t < 100 && ewDrawn(ctx).size() != 1; t++) {
                ctx.waitTicks(2);
            }
            check(ewDrawn(ctx).size() == 1, "his 1 waypoint is not what is drawn: " + ewDrawn(ctx));
            check(ewNumbers(ctx).equals(List.of("#1")), "his waypoint is numbered " + ewNumbers(ctx));
            command(ctx, "ew waypoint add here");
            ctx.waitTicks(10);
            check(ewDrawn(ctx).size() == 2, "after /ew waypoint add it draws " + ewDrawn(ctx));
            List<String> rows = ewRows(ctx);
            check(rows.stream().anyMatch(r -> r.contains("Import Odin")), "the import button is gone: " + rows);
            check(rows.stream().noneMatch(r -> r.startsWith("Set:") || r.contains("Number Waypoints")),
                    "a default set row is left: " + rows);
        } finally {
            ewReset(ctx);
        }
    }

    /** /ew delete, remove, clear, undo and redo: the right waypoint goes, the other room's stays, a refusal deletes nothing,
     *  and what is left is what the file holds. */
    private void etherCommands(ClientGameTestContext ctx) {
        String room = "Redstone Crypt";
        ctx.runOnClient(mc -> {
            ewClear();
            ModUnderTest.set(ModUnderTest.config(EW + "EtherwarpWaypointsConfig"), "setHighlightBlocks", true);
            ewAdd("tk-far", room, 3, 90, 3);
            ewAdd("tk-other", "Andesite", 4, 80, 4);
        });
        try {
            build(ctx, room);
            standNear(ctx, capW(ctx, 16, 69, 16));
            ctx.waitTicks(20);
            command(ctx, "ew waypoint add near");
            ewWant(ctx, room, "after /ew waypoint add", "#1 mine", "#2 near");

            ewSay(ctx, "ew delete 99", "No waypoint #99 in " + room);
            ewWant(ctx, room, "after a number that is not there", "#1 mine", "#2 near");
            ewSay(ctx, "ew delete", "Deleted #2 near");
            ewWant(ctx, room, "after /ew delete beside #2", "#1 mine");
            ewSay(ctx, "ew undo", "Undid delete #2 near");
            ewWant(ctx, room, "after /ew undo", "#1 mine", "#2 near");
            ewSay(ctx, "ew redo", "Redid delete #2 near");
            ewWant(ctx, room, "after /ew redo", "#1 mine");
            ewSay(ctx, "ew waypoint undo", "Undid delete #2 near");
            ewSay(ctx, "ew waypoint redo", "Redid delete #2 near");
            ewWant(ctx, room, "after /ew waypoint redo", "#1 mine");
            ewSay(ctx, "ew undo", "Undid delete #2 near");
            ewSay(ctx, "ew remove 1", "Deleted #1 mine");
            ewWant(ctx, room, "after /ew remove 1", "#2 near");
            ewSay(ctx, "ew undo", "Undid delete #1 mine");

            command(ctx, "ew waypoint add twin");
            ewSay(ctx, "ew remove", "Two waypoints are about as close");
            ewWant(ctx, room, "with two on one block", "#1 mine", "#2 near", "#3 twin");
            standNear(ctx, ctx.computeOnClient(mc -> mc.player.blockPosition()), 5);
            ewSay(ctx, "ew delete", "No waypoint within 3 blocks");
            ewWant(ctx, room, "with none in reach", "#1 mine", "#2 near", "#3 twin");
            command(ctx, "ew waypoint remove");
            ewWant(ctx, room, "after /ew waypoint remove (the closest at any distance)", "#1 mine", "#3 twin");
            ewSay(ctx, "ew undo", "Undid delete #2 near");

            ctx.waitTicks(10);
            check(!ewDrawn(ctx).isEmpty(), "no waypoint is drawn before the clear");
            ewSay(ctx, "ew waypoint clear", "Cleared 3 waypoints in " + room);
            ewWant(ctx, room, "after /ew waypoint clear");
            ctx.waitTicks(10);
            check(ewDrawn(ctx).isEmpty(), "still drawn after the clear: " + ewDrawn(ctx));
            ewSay(ctx, "ew clear", "No waypoints in " + room + " to clear");
            ewSay(ctx, "ew undo", "Undid clear (3 waypoints)");
            ewWant(ctx, room, "after undoing the clear", "#1 mine", "#2 near", "#3 twin");
            ewSay(ctx, "ew clear", "Cleared 3 waypoints in " + room);
            ewSay(ctx, "ew undo", "Undid clear (3 waypoints)");
            command(ctx, "ew waypoint add last");
            ewSay(ctx, "ew redo", "Nothing to redo.");

            // A reload drops the history: undo then takes the last waypoint of this room, and redo brings it back.
            ctx.runOnClient(mc -> ewStore("load"));
            ewWant(ctx, room, "read back from the file", "#1 mine", "#2 near", "#3 twin", "#4 last");
            ewSay(ctx, "ew undo", "Deleted #4 last");
            ewWant(ctx, room, "after undo with no history", "#1 mine", "#2 near", "#3 twin");
            ewSay(ctx, "ew redo", "Redid add #4 last");
            ewWant(ctx, room, "after that redo", "#1 mine", "#2 near", "#3 twin", "#4 last");
            ewWant(ctx, "Andesite", "through every command", "#1 mine");
        } finally {
            ewReset(ctx);
        }
    }

    /** Runs a client command on a cleared chat and waits for the mod's line with {@code part}. */
    private static void ewSay(ClientGameTestContext ctx, String cmd, String part) {
        ctx.runOnClient(mc -> McCompat.clearChatAndToasts(mc));
        command(ctx, cmd);
        List<String> said = List.of();
        for (int t = 0; t < 20; t++) {
            said = ctx.computeOnClient(SimWaypointRoomsTests::chatNow);
            if (said.stream().anyMatch(l -> l.contains(part))) {
                return;
            }
            ctx.waitTicks(1);
        }
        check(false, "/" + cmd + " did not say \"" + part + "\": " + said);
    }

    @SuppressWarnings("unchecked")
    private static List<String> chatNow(Minecraft mc) {
        List<String> out = new ArrayList<>();
        for (var g : (List<net.minecraft.client.multiplayer.chat.GuiMessage>) dev.testkit.gametest.mod.Mod.field(McCompat.chat(mc), "allMessages")) {
            out.add(g.content().getString().replaceAll("§.", ""));
        }
        return out;
    }

    private static void ewWant(ClientGameTestContext ctx, String room, String when, String... want) {
        List<String> got = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object w : (List<?>) ModUnderTest.staticCall(EW + "EtherwarpWaypointsStore", "forRoom",
                    new Class<?>[]{String.class}, new Object[]{room})) {
                out.add("#" + dev.testkit.gametest.mod.Mod.field(w, "order") + " " + dev.testkit.gametest.mod.Mod.field(w, "name"));
            }
            return out;
        });
        check(got.equals(List.of(want)), when + " " + room + " holds " + got + ", want " + List.of(want));
    }

    /** /ew import of a real Odin export (file, then export string): counts, positions, his own waypoint kept, a second
     *  import adds nothing, undo takes it back. */
    private void etherImport(ClientGameTestContext ctx) {
        ModUnderTest.config(EW + "EtherwarpWaypointsConfig");
        java.nio.file.Path file;
        com.google.gson.JsonObject odin;
        try (var in = SimWaypointRoomsTests.class.getResourceAsStream("/testkit-ew/odin-clay.json")) {
            byte[] bytes = in.readAllBytes();
            file = java.nio.file.Files.createTempFile("odin export ", ".json");
            java.nio.file.Files.write(file, bytes);
            odin = com.google.gson.JsonParser.parseString(new String(bytes, java.nio.charset.StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        int total = odin.entrySet().stream().mapToInt(e -> e.getValue().getAsJsonArray().size()).sum();
        int rooms = (int) odin.entrySet().stream().filter(e -> !e.getValue().getAsJsonArray().isEmpty()).count();
        ctx.runOnClient(mc -> {
            ewClear();
            ewAdd("tk-ew", "Redstone Crypt", 3, 90, 3);
        });
        build(ctx, "Redstone Crypt");
        try {
            command(ctx, "ew import " + file);
            ctx.waitTicks(5);
            int now = ctx.computeOnClient(mc -> ewAll().size());
            check(total == 851 && now == total + 1, "after importing " + total + " (in " + rooms + " rooms) he has " + now);
            for (String room : new String[]{"Andesite", "Melon", "Criss Cross"}) {
                String key = room.replace("Criss Cross", "Criss-Cross");
                java.util.Set<String> want = new java.util.TreeSet<>();
                for (var el : odin.getAsJsonArray(key)) {
                    var o = el.getAsJsonObject();
                    want.add(o.get("x").getAsInt() + " " + o.get("y").getAsInt() + " " + o.get("z").getAsInt());
                }
                java.util.Set<String> have = ctx.computeOnClient(mc -> ewRoom(room));
                check(have.equals(want), room + ": saved " + have + ", the export has " + want);
            }
            check(ctx.computeOnClient(mc -> ewRoom("Redstone Crypt")).contains("3 90 3"), "his own waypoint is gone");
            command(ctx, "ew import " + file);
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> ewAll().size()) == total + 1, "a second import added waypoints");
            command(ctx, "ew undo");
            ctx.waitTicks(5);
            check(ctx.computeOnClient(mc -> ewAll().size()) == 1, "undo left " + ctx.computeOnClient(mc -> ewAll().size()));
            String json = "{\"Nope Room\":[{\"x\":1.0,\"y\":70.0,\"z\":2.0,\"color\":\"#00FF00FF\",\"filled\":true,\"depth\":true}]}";
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            try (var gz = new java.util.zip.GZIPOutputStream(out)) {
                gz.write(json.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
            String export = java.util.Base64.getEncoder().encodeToString(out.toByteArray());
            String line = (String) ctx.computeOnClient(mc -> ModUnderTest.staticCall(EW + "EtherwarpFeature", "importOdin",
                    new Class<?>[]{String.class}, new Object[]{export}));
            say("export string import said: " + line);
            check(line.contains("Imported 1 waypoints in 1 rooms") && line.contains("Unknown rooms: Nope Room"),
                    "export string import said: " + line);
        } finally {
            ewReset(ctx);
        }
    }

    private static List<String> ewRows(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Object tab = Class.forName("com.killer560.hub.gui.tab.EtherwarpTab").getConstructor().newInstance();
                Object built = tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class, Runnable.class)
                        .invoke(tab, 0, 0, 300, (Runnable) () -> { });
                return ((List<?>) built).stream()
                        .map(w -> ((net.minecraft.client.gui.components.AbstractWidget) w).getMessage().getString()).toList();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static List<String> ewNumbers(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (List<String>) ModUnderTest.staticCall(EW + "EtherwarpFeature", "numbersForTest"));
    }

    /** A /ew waypoint add that cannot work says why and saves nothing; one that works says nothing. */
    private void etherAddRefused(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ewClear();
            ModUnderTest.set(ModUnderTest.config(EW + "EtherwarpWaypointsConfig"), "setHighlightBlocks", false);
        });
        try {
            build(ctx, "Redstone Crypt");
            standNear(ctx, capW(ctx, 16, 69, 16));
            ctx.waitTicks(20);
            String off = overlayAfter(ctx, "ew waypoint add lost");
            check(ctx.computeOnClient(mc -> ewAll().isEmpty()), "a waypoint was saved with Etherwarp Waypoints off");
            check(off.contains("Etherwarp Waypoints is off"), "the refused add said: " + off);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(EW + "EtherwarpWaypointsConfig"), "setHighlightBlocks", true));
            String on = overlayAfter(ctx, "ew waypoint add here");
            check(ctx.computeOnClient(mc -> ewAll().size()) == 1, "/ew waypoint add saved nothing with the feature on");
            check(!on.contains("Etherwarp"), "an add that worked said: " + on);
        } finally {
            ewReset(ctx);
        }
    }

    /** The mod's overlay line right after {@code cmd}, with whatever stood there before taken down first. */
    private static String overlayAfter(ClientGameTestContext ctx, String cmd) {
        String overlay = "com.killer560.hub.notify.ModOverlayMessage";
        ctx.runOnClient(mc -> ModUnderTest.staticCall(overlay, "show", new Class<?>[]{String.class, long.class}, new Object[]{"", 1L}));
        ctx.waitTicks(5);
        command(ctx, cmd);
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(overlay, "current")));
    }

    private static List<?> ewAll() {
        return (List<?>) ModUnderTest.staticCall(EW + "EtherwarpWaypointsStore", "all");
    }

    private static java.util.Set<String> ewRoom(String room) {
        java.util.Set<String> out = new java.util.TreeSet<>();
        for (Object w : ewAll()) {
            try {
                if (room.equals(w.getClass().getField("roomName").get(w))) {
                    out.add(w.getClass().getField("relX").get(w) + " " + w.getClass().getField("relY").get(w) + " "
                            + w.getClass().getField("relZ").get(w));
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }
        return out;
    }

    private static void ewClear() {
        for (Object w : new ArrayList<>(ewAll())) {
            ewStore("remove", String.class, ewId(w));
        }
        ewStore("save");
    }

    private static void ewAdd(String id, String room, int x, int y, int z) {
        try {
            Class<?> type = Class.forName(EW + "EtherwarpWaypoint");
            ewStore("add", type, type.getConstructor(String.class, String.class, String.class, int.class, int.class,
                    int.class, int.class).newInstance(id, "mine", room, x, y, z, 1));
            ewStore("save");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static java.nio.file.Path ewConfigFile() {
        return (java.nio.file.Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "config",
                new Class<?>[]{String.class}, new Object[]{"killer560smod-etherwarp.json"});
    }

    private static void ewReset(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            ewClear();
            ModUnderTest.set(ModUnderTest.config(EW + "EtherwarpWaypointsConfig"), "setHighlightBlocks", false);
            ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest", new Class<?>[]{int.class}, new Object[]{0});
        });
    }

    private static String ewId(Object waypoint) {
        try {
            return (String) waypoint.getClass().getField("id").get(waypoint);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void ewStore(String method) {
        ModUnderTest.staticCall(EW + "EtherwarpWaypointsStore", method);
    }

    private static void ewStore(String method, Class<?> type, Object arg) {
        ModUnderTest.staticCall(EW + "EtherwarpWaypointsStore", method, new Class<?>[]{type}, new Object[]{arg});
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> ewDrawn(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (List<BlockPos>) ModUnderTest.staticCall(EW + "EtherwarpFeature", "drawnForTest"));
    }

    private static final String OWN = "com.killer560.hub.secretwaypoints.OwnRoutes";

    /** /route: own waypoints replace the community route of that room, survive a reload, undo and clear, and draw with Secret Waypoints OFF. */
    private void ownRoutes(ClientGameTestContext ctx) {
        Object cfg = ModUnderTest.config(CFG);
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setCommunityRoutes", true));
        try {
            build(ctx, "Andesite");
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(COMMUNITY, "loadForTest", new Class<?>[]{String.class}, new Object[]{COMMUNITY_FIXTURE});
                ModUnderTest.staticCall(OWN, "clear", new Class<?>[]{String.class}, new Object[]{"Andesite"});
            });
            List<BlockPos> wither = waitFor(ctx, "WITHER", l -> !l.isEmpty(), 600);
            standNear(ctx, wither.get(0));
            int base = pointsAfterRefresh(ctx);
            check(base == 3, "community route draws " + base + " points before any /route, want 3");
            command(ctx, "route add first");
            ctx.waitTicks(5);
            command(ctx, "route add second one");
            int own = pointsAfterRefresh(ctx);
            check(own == 2, "two /route add draw " + own + " line points, want 2 (his route, not the community's 3)");
            check(boxes(ctx, "ROUTE").size() == 2, "want one box per own waypoint, have " + fmtAll(boxes(ctx, "ROUTE")));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(OWN, "reload"));
            check(((List<?>) ctx.computeOnClient(mc -> ModUnderTest.staticCall(OWN, "forRoom", new Class<?>[]{String.class},
                    new Object[]{"Andesite"}))).size() == 2, "own route did not survive a reload from disk");
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", false));
            check(pointsAfterRefresh(ctx) == 2, "own route stopped drawing with Secret Waypoints OFF");
            check(boxes(ctx, "WITHER").isEmpty(), "secret boxes still draw with Secret Waypoints OFF");
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            command(ctx, "route undo");
            check(pointsAfterRefresh(ctx) == 0 && boxes(ctx, "ROUTE").size() == 1, "after undo want his one waypoint and no community route");
            command(ctx, "route clear");
            int back = pointsAfterRefresh(ctx);
            check(back == 3, "after /route clear the community route draws " + back + " points, want 3");
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(OWN, "clear", new Class<?>[]{String.class}, new Object[]{"Andesite"});
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setCommunityRoutes", false);
            });
        }
    }

    private static void command(ClientGameTestContext ctx, String cmd) {
        String err = ctx.computeOnClient(mc -> {
            try {
                @SuppressWarnings({"unchecked", "rawtypes"})
                com.mojang.brigadier.CommandDispatcher<Object> d = (com.mojang.brigadier.CommandDispatcher) Class
                        .forName("net.fabricmc.fabric.impl.command.client.ClientCommandInternals")
                        .getMethod("getActiveDispatcher").invoke(null);
                d.execute(cmd, mc.player.connection.getSuggestionsProvider());
                return "";
            } catch (Exception e) {
                return String.valueOf(e);
            }
        });
        check(err.isEmpty(), "/" + cmd + " did not run as a client command: " + err);
    }

    private static int pointsAfterRefresh(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        ctx.waitTicks(25);
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(FEATURE, "routePointsForTest"));
    }

    private void teleportMaze(ClientGameTestContext ctx, long mark) {
        build(ctx, "Teleport Maze");
        BlockPos slab = capW(ctx, 15, 69, 20);
        standNear(ctx, slab);
        ctx.waitFor(mc -> mc.level.getBlockState(slab).is(Blocks.SMOOTH_STONE_SLAB), 600);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        boolean rejected = false;
        for (int t = 0; t < 100 && !rejected; t++) {
            ctx.waitTicks(1);
            rejected = LogTap.since(mark).stream().anyMatch(l -> l.contains("crypt rejected (floor mat"));
        }
        List<BlockPos> crypts = positions(ctx, "CRYPT");
        say("Teleport Maze: floor-mat rejection logged " + rejected + ", crypt waypoints " + crypts);
        check(rejected, "the scanner never judged the slab run on the floor (nothing measured)");
        check(crypts.isEmpty(), "Teleport Maze shows crypts: " + crypts);
    }

    private void itemWalkAway(ClientGameTestContext ctx) {
        build(ctx, "Pressure Plates");
        List<BlockPos> items = waitFor(ctx, "ITEM", l -> l.size() >= 2, 200);
        check(items.size() >= 2, "Pressure Plates should show 2 item waypoints, shows " + items);
        int[] bounds = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(LIVE_MAP, "roomWorldBounds",
                new Class<?>[]{int.class}, new Object[]{(Integer) ModUnderTest.staticCall(LIVE_MAP, "currentRoomIndex")}));
        // The item nearest the room's edge, and a spot just outside the room within 24 blocks of it.
        BlockPos item = null;
        BlockPos spot = null;
        for (BlockPos p : items) {
            int[][] outs = {{bounds[0] - 6, p.getZ()}, {bounds[2] + 6, p.getZ()}, {p.getX(), bounds[1] - 6},
                    {p.getX(), bounds[3] + 6}};
            for (int[] o : outs) {
                BlockPos s = new BlockPos(o[0], p.getY(), o[1]);
                if (s.distSqr(p) <= 20 * 20 && (spot == null || s.distSqr(p) < spot.distSqr(item))) {
                    item = p;
                    spot = s;
                }
            }
        }
        check(item != null, "no item waypoint within 20 blocks of the room's edge: " + items + " bounds "
                + java.util.Arrays.toString(bounds));
        BlockPos it = item;
        BlockPos other = items.stream().filter(p -> !p.equals(it)).findFirst().orElse(null);
        BlockPos out = spot;
        say("item " + it.toShortString() + ", stand-outside spot " + out.toShortString() + ", other item " + other);
        // Stand 4 blocks off the item (no pickup), and lay a never-picked-up item entity at its waypoint.
        // 6+ blocks off: the sim's Magnetic Talisman picks items up from three times vanilla's reach, and its own secret item
        // at this spot must not be taken (and so collect the waypoint) before the walk-away (the base jar did, 2026-11-01).
        standNear(ctx, it, 6);
        int id = onServer(ctx, (level, sp) -> {
            var e = new net.minecraft.world.entity.item.ItemEntity(level, it.getX() + 0.5, it.getY() + 0.1, it.getZ() + 0.5,
                    new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE));
            e.setPickUpDelay(32767);
            e.setDeltaMovement(0, 0, 0);
            level.addFreshEntity(e);
            return e.getId();
        });
        ctx.waitFor(mc -> mc.level.getEntity(id) != null, 200);
        ctx.waitTicks(10);
        check(positions(ctx, "ITEM").contains(it), "the item waypoint went before the walk-away (taken early - nothing measured)");
        // Out of the room: a platform outside it, where no waypoint stands.
        onServer(ctx, (level, sp) -> {
            level.setBlockAndUpdate(out.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(out, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(out.above(), Blocks.AIR.defaultBlockState());
            return null;
        });
        tp(ctx, out.getX() + 0.5, out.getY(), out.getZ() + 0.5);
        ctx.waitTicks(10);
        int total = 0;
        for (String k : new String[]{"CHEST", "ITEM", "BAT", "WITHER", "LEVER", "CRYPT", "PRINCE"}) {
            total += positions(ctx, k).size();
        }
        say("outside the room: " + total + " waypoint(s) in the snapshot, item entity still on the client "
                + ctx.computeOnClient(mc -> mc.level.getEntity(id) != null));
        check(total == 0, "standing outside the room still has waypoints - the walk-away state was not reached");
        // The pickup: the server removes the item entity while he is out of the room.
        onServer(ctx, (level, sp) -> {
            var e = level.getEntity(id);
            if (e != null) {
                e.discard();
            }
            return null;
        });
        ctx.waitFor(mc -> mc.level.getEntity(id) == null, 200);
        ctx.waitTicks(5);
        standNear(ctx, it, 6);
        List<BlockPos> after = waitFor(ctx, "ITEM", l -> other == null || l.contains(other), 100);
        say("back in the room: item waypoints " + after);
        check(other == null || after.contains(other), "the other item waypoint is missing (snapshot not rebuilt)");
        check(!after.contains(it), "the item taken while he was outside the room kept its waypoint");
    }

    /** goldessence-1118: Gold's tile center carries a gold block one above the roof row of blue terracotta, so the
     *  live corner search (roof height read at a tile center) found no marker, Gold never got a rotation and its
     *  wither essence had no waypoint. At each of the 4 rotations: the corner search at the high roof height finds
     *  the room's own corner, the database essence resolves to a real skull block, and the waypoint is drawn, is gone
     *  once collected and still shows with the counted secret already credited. */
    private void goldEssence(ClientGameTestContext ctx) {
        String rdb = "com.killer560.hub.roomdatabase.RoomDatabase";
        Object entry = ctx.computeOnClient(mc -> ModUnderTest.staticCall(rdb, "lookupByName",
                new Class<?>[]{String.class}, new Object[]{"Gold"}));
        check(entry != null, "room database has no Gold");
        for (int rot = 0; rot < 360; rot += 90) {
            int r = rot;
            ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest",
                    new Class<?>[]{int.class}, new Object[]{r}));
            build(ctx, "Gold");
            List<BlockPos> wither = waitFor(ctx, "WITHER", l -> !l.isEmpty(), 600);
            check(wither.size() == 1, "rotation " + r + ": Gold shows " + wither.size() + " essence waypoints");
            check(ctx.computeOnClient(mc -> mc.level.getBlockState(wither.get(0)).is(Blocks.PLAYER_HEAD)
                    || mc.level.getBlockState(wither.get(0)).is(Blocks.PLAYER_WALL_HEAD)),
                    "rotation " + r + ": no skull at the waypoint " + wither.get(0).toShortString());
            standNear(ctx, wither.get(0));
            ctx.waitTicks(20);
            int[] b = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(LIVE_MAP, "roomWorldBounds",
                    new Class<?>[]{int.class}, new Object[]{(Integer) ModUnderTest.staticCall(LIVE_MAP, "currentRoomIndex")}));
            // roomWorldBounds is the tiles' 32x32 footprints: the first tile center is 16 in, the last 16 from the far edge.
            int[] c0 = {b[0] + 16, b[1] + 16};
            int[] c1 = {b[2] - 16, b[3] - 16};
            int top = ctx.computeOnClient(mc -> {
                int best = Integer.MIN_VALUE;
                for (int[] c : new int[][]{c0, c1}) {
                    for (int y = mc.level.getMaxY(); y >= mc.level.getMinY(); y--) {
                        if (!mc.level.getBlockState(new BlockPos(c[0], y, c[1])).isAir()) {
                            best = Math.max(best, y);
                            break;
                        }
                    }
                }
                return best;
            });
            // The sim frames its rooms with diamond blocks where a real dungeon has the 1-block air gap between rooms;
            // the corner search needs that gap (isOuterRoofCorner), so open it beside each corner like the live game.
            onServer(ctx, (level, sp) -> {
                int[] xs = {Math.min(c0[0], c1[0]) - 15, Math.max(c0[0], c1[0]) + 15};
                int[] zs = {Math.min(c0[1], c1[1]) - 15, Math.max(c0[1], c1[1]) + 15};
                for (int x : xs) for (int z : zs) for (int y = top - 1; y <= top; y++) {
                    level.setBlockAndUpdate(new BlockPos(x + (x == xs[0] ? -1 : 1), y, z), Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(new BlockPos(x, y, z + (z == zs[0] ? -1 : 1)), Blocks.AIR.defaultBlockState());
                }
                return null;
            });
            ctx.waitTicks(5);
            int[] found = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(rdb, "findRotationAndCorner",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int.class, int.class, int.class, int.class, int.class},
                    new Object[]{mc.level, Math.min(c0[0], c1[0]), Math.min(c0[1], c1[1]),
                            Math.max(c0[0], c1[0]), Math.max(c0[1], c1[1]), top}));
            check(found != null, "rotation " + r + ": no corner marker found at roof height " + top + " (bounds "
                    + java.util.Arrays.toString(b) + ", centers " + java.util.Arrays.toString(c0) + java.util.Arrays.toString(c1)
                    + ", player " + ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString())
                    + ", corners " + ctx.computeOnClient(mc -> {
                        StringBuilder sb = new StringBuilder();
                        int[] xs = {Math.min(c0[0], c1[0]) - 15, Math.max(c0[0], c1[0]) + 15};
                        int[] zs = {Math.min(c0[1], c1[1]) - 15, Math.max(c0[1], c1[1]) + 15};
                        for (int x : new int[]{xs[0] - 1, xs[0], xs[1], xs[1] + 1}) for (int z : new int[]{zs[0] - 1, zs[0], zs[1], zs[1] + 1}) for (int y = top; y >= top - 1; y--)
                            sb.append(x).append(",").append(y).append(",").append(z).append("=")
                              .append(mc.level.getBlockState(new BlockPos(x, y, z)).getBlock().getDescriptionId()).append(" ");
                        return sb.toString();
                    }) + ")");
            BlockPos real = ctx.computeOnClient(mc -> {
                try {
                    Object sc = entry.getClass().getField("secretCoords").get(entry);
                    Object pos = ((List<?>) sc.getClass().getField("wither").get(sc)).get(0);
                    return (BlockPos) ModUnderTest.staticCall(rdb, "toRealCoord",
                            new Class<?>[]{pos.getClass(), int.class, int.class, int.class},
                            new Object[]{pos, found[0], found[1], found[2]});
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            say("rotation " + r + ": roof " + top + ", corner " + found[0] + "," + found[1] + " rot " + found[2]
                    + " -> essence " + real.toShortString() + ", waypoint " + wither.get(0).toShortString());
            check(real.getX() == wither.get(0).getX() && real.getZ() == wither.get(0).getZ(), "rotation " + r + ": the live corner puts the essence at "
                    + real.toShortString() + " but the waypoint stands at " + wither.get(0).toShortString());
            check(ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(FEATURE, "drawnForTest")) > 0,
                    "rotation " + r + ": nothing is drawn for the essence");
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets",
                    new Class<?>[]{String.class, int.class}, new Object[]{"Gold", 1}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
            ctx.waitTicks(10);
            check(positions(ctx, "WITHER").size() == 1, "rotation " + r + ": the essence waypoint went with the counted secret");
            ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "markSimEssenceCollected",
                    new Class<?>[]{BlockPos.class}, new Object[]{wither.get(0)}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
            List<BlockPos> gone = waitFor(ctx, "WITHER", List::isEmpty, 100);
            check(gone.isEmpty(), "rotation " + r + ": a collected essence kept its waypoint " + gone);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest",
                new Class<?>[]{int.class}, new Object[]{0}));
    }

    private void flags(ClientGameTestContext ctx, Object cfg) {
        build(ctx, "Flags");
        BlockPos princeLid = capW(ctx, 5, 70, 27);
        standNear(ctx, princeLid);
        ctx.waitFor(mc -> mc.level.getBlockState(princeLid).is(Blocks.SMOOTH_STONE_SLAB), 600);
        // The brazier prince: legs whole, lid's half-slab top.
        double[] pbox = findBox(ctx, "PRINCE", lid(ctx, 5, 7, 70, 27, 30), 100);
        say("Flags prince box " + fmt(pbox));
        check(pbox[1] == princeLid.getY() - 1 && pbox[4] == princeLid.getY() + 0.5,
                "the prince box is not its stair legs and lid (y " + (princeLid.getY() - 1) + " .. "
                        + (princeLid.getY() + 0.5) + "): " + fmt(pbox));
        // A lid with a raised row of double slabs.
        BlockPos raised = capW(ctx, 44, 88, 47);
        standNear(ctx, raised);
        double[] rbox = findBox(ctx, "CRYPT", lid(ctx, 44, 46, 88, 47, 50), 100);
        say("Flags raised-row crypt box " + fmt(rbox));
        check(rbox[4] == raised.getY() + 1.0 && rbox[1] == raised.getY() - 1,
                "the raised-row crypt box is not y " + (raised.getY() - 1) + " .. " + (raised.getY() + 1) + ": " + fmt(rbox));

        // Instant: blow the raised-row crypt open on the server and count client ticks until its waypoint leaves.
        List<BlockPos> lidCells = new ArrayList<>();
        for (int x = 44; x <= 46; x++) {
            for (int z = 47; z <= 50; z++) {
                lidCells.add(capW(ctx, x, 88, z));
            }
        }
        List<BlockPos> before = positions(ctx, "CRYPT");
        BlockPos anchor = before.stream().filter(lidCells::contains).findFirst().orElse(null);
        check(anchor != null, "the raised-row crypt's anchor is not among the crypt waypoints " + before);
        onServer(ctx, (level, sp) -> {
            for (BlockPos p : lidCells) {
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            }
            return null;
        });
        int seenGone = -1;
        int listGone = -1;
        for (int t = 0; t < 40 && listGone < 0; t++) {
            boolean blocksGone = ctx.computeOnClient(mc -> lidCells.stream().allMatch(p -> mc.level.getBlockState(p).isAir()));
            if (blocksGone && seenGone < 0) {
                seenGone = t;
            }
            if (!positions(ctx, "CRYPT").contains(anchor)) {
                listGone = t;
            }
            ctx.waitTicks(1);
        }
        say("blown crypt: blocks gone on the client at tick " + seenGone + ", waypoint gone at tick " + listGone);
        check(seenGone >= 0, "the lid never went on the client (nothing measured)");
        check(listGone >= 0 && listGone - seenGone <= 2, "the waypoint left " + (listGone - seenGone)
                + " tick(s) after the lid went (want at most 2)");

        // Hide after 5 crypts: the sim's tab list counts them.
        List<BlockPos> shown = waitFor(ctx, "CRYPT", l -> !l.isEmpty(), 60);
        check(!shown.isEmpty(), "no crypt waypoints left to hide (nothing measured)");
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 5; i++) {
                ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
            }
        });
        int tab = -1;
        for (int t = 0; t < 200 && tab < 5; t += 5) {
            ctx.waitTicks(5);
            tab = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SCORE, "tabCrypts",
                    new Class<?>[]{Minecraft.class}, new Object[]{mc}));
        }
        check(tab >= 5, "the tab list never showed 5 crypts (" + tab + ")");
        List<BlockPos> hidden = waitFor(ctx, "CRYPT", List::isEmpty, 60);
        List<BlockPos> princeStill = positions(ctx, "PRINCE");
        say("tab Crypts " + tab + ": crypt waypoints " + hidden + ", prince waypoints " + princeStill);
        check(hidden.isEmpty(), "crypt waypoints still shown with 5 crypts counted: " + hidden);
        check(!princeStill.isEmpty(), "the prince went with the crypts");
        ctx.runOnClient(mc -> {
            ModUnderTest.set(cfg, "setHideCryptsAfterFive", false);
            ModUnderTest.staticCall(FEATURE, "invalidateCache");
        });
        List<BlockPos> back = waitFor(ctx, "CRYPT", l -> !l.isEmpty(), 60);
        say("Hide Crypts After 5 off: crypt waypoints " + back.size());
        check(!back.isEmpty(), "switching Hide Crypts After 5 off did not bring the crypts back");
        ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setHideCryptsAfterFive", true));

        // Hide after 1 prince: Hypixel's line, sent by the server.
        onServer(ctx, (level, sp) -> {
            sp.sendSystemMessage(net.minecraft.network.chat.Component.literal("A Prince falls. +1 Bonus Score"));
            return null;
        });
        List<BlockPos> princesAfter = waitFor(ctx, "PRINCE", List::isEmpty, 60);
        say("after \"A Prince falls\": prince waypoints " + princesAfter);
        check(princesAfter.isEmpty(), "the prince waypoint stayed after a prince fell");
    }

    private void roomChange(ClientGameTestContext ctx) {
        build(ctx, "Pressure Plates");
        List<BlockPos> items = waitFor(ctx, "ITEM", l -> l.size() >= 2, 200);
        check(!items.isEmpty(), "Pressure Plates shows no item waypoints (nothing to measure)");
        BlockPos inside = ctx.computeOnClient(mc -> mc.player.blockPosition());
        List<String> before = allWaypoints(ctx);
        int[] bounds = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(LIVE_MAP, "roomWorldBounds",
                new Class<?>[]{int.class}, new Object[]{(Integer) ModUnderTest.staticCall(LIVE_MAP, "currentRoomIndex")}));
        BlockPos out = new BlockPos(bounds[0] - 6, inside.getY(), inside.getZ());
        onServer(ctx, (level, sp) -> {
            level.setBlockAndUpdate(out.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(out, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(out.above(), Blocks.AIR.defaultBlockState());
            return null;
        });
        ctx.waitTicks(30); // past the one-a-second gap from the build's own room change
        long m1 = LogTap.mark();
        tp(ctx, out.getX() + 0.5, out.getY(), out.getZ() + 0.5);
        ctx.waitTicks(10);
        List<String> outLines = lines(m1, "[SecretWaypoints] room change");
        say("walked out: " + outLines);
        check(outLines.size() == 1, "want 1 room change line on walking out, got " + outLines.size());
        check(outLines.get(0).contains("(Pressure Plates) ->") && outLines.get(0).contains(" 0 outside"),
                "the line does not name the room left with 0 waypoints outside: " + outLines.get(0));
        check(lines(m1, "still drawing").isEmpty(), "a stray-waypoint line with no waypoint outside the room");
        check(allWaypoints(ctx).isEmpty(), "waypoints still drawn outside the room (premise of the walk-out)");

        ctx.waitTicks(30);
        long m2 = LogTap.mark();
        tp(ctx, inside.getX() + 0.5, inside.getY(), inside.getZ() + 0.5);
        ctx.waitTicks(10);
        List<String> inLines = lines(m2, "[SecretWaypoints] room change");
        say("walked in: " + inLines);
        check(inLines.size() == 1 && inLines.get(0).contains("(Pressure Plates): snapshot")
                && inLines.get(0).contains(" 0 outside"), "want 1 line into Pressure Plates with 0 outside: " + inLines);

        // Six flips as fast as the server moves him: at most one line a second.
        ctx.waitTicks(30);
        long m3 = LogTap.mark();
        long t0 = System.currentTimeMillis();
        for (int i = 0; i < 6; i++) {
            BlockPos to = i % 2 == 0 ? out : inside;
            fastTp(ctx, to);
            ctx.waitTicks(1);
        }
        long ms = System.currentTimeMillis() - t0;
        ctx.waitTicks(10);
        int flipLines = lines(m3, "[SecretWaypoints] room change").size();
        say("6 flips in " + ms + " ms: " + flipLines + " line(s)");
        check(flipLines >= 1 && flipLines < 6 && flipLines <= ms / 1000 + 1,
                flipLines + " line(s) for 6 flips in " + ms + " ms (want 1 .. one a second)");

        List<String> after = waitForAll(ctx, before, 100);
        check(after.equals(before), "the room's waypoints changed: before " + before + ", after " + after);
    }

    private void goldPrince(ClientGameTestContext ctx) {
        build(ctx, "Flags");
        BlockPos raised = capW(ctx, 44, 88, 47);
        standNear(ctx, raised);
        double[] rbox = findBox(ctx, "CRYPT", lid(ctx, 44, 46, 88, 47, 50), 100);
        say("raised-row crypt box " + fmt(rbox) + " (a crypt before the gold)");
        Set<BlockPos> lidCells = new HashSet<>();
        for (int x = 44; x <= 46; x++) {
            for (int z = 47; z <= 50; z++) {
                lidCells.add(capW(ctx, x, 88, z));
            }
        }
        int y = raised.getY();
        BlockPos gold = onServer(ctx, (level, sp) -> {
            for (BlockPos l : lidCells) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos q = new BlockPos(l.getX() + dx, y - 1, l.getZ() + dz);
                        if (lidCells.contains(new BlockPos(q.getX(), y, q.getZ()))) {
                            continue;
                        }
                        if (level.getBlockState(q).isAir() && !level.getBlockState(q.below()).isAir()) {
                            return q;
                        }
                    }
                }
            }
            return null;
        });
        check(gold != null, "no free spot one out and one down from the raised-row lid");
        long m = LogTap.mark();
        onServer(ctx, (level, sp) -> {
            level.setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
            return null;
        });
        ctx.waitFor(mc -> mc.level.getBlockState(gold).is(Blocks.GOLD_BLOCK), 200);
        String at = "at [" + gold.toShortString() + "]";
        for (int t = 0; t < 100 && lines(m, "[CryptScan] PRINCE found (gold beside a lid) at", at).isEmpty(); t++) {
            if (t % 20 == 0) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
            }
            ctx.waitTicks(1);
        }
        for (int i = 0; i < 3; i++) { // three more scans
            ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
            ctx.waitTicks(25);
        }
        List<String> goldLines = lines(m, "[CryptScan] gold block");
        List<String> princeLines = lines(m, "[CryptScan] PRINCE found (gold beside a lid) at", at);
        List<BlockPos> princes = positions(ctx, "PRINCE");
        say("gold at " + gold.toShortString() + ": " + goldLines + " | " + princeLines + " | prince waypoints " + princes);
        try {
            check(goldLines.isEmpty(), "want no per-gold-block line over 4 scans, got " + goldLines.size() + ": "
                    + (goldLines.isEmpty() ? "" : goldLines.get(0)));
            check(princeLines.size() == 1, "the lid's PRINCE line does not list the gold's coordinates: " + princeLines);
            // The prince's anchor is its lowest x/z block, which can be the gold beside the lid.
            check(princes.contains(gold) || princes.stream().anyMatch(lidCells::contains),
                    "no prince waypoint on the lid or its gold: " + princes);
        } finally {
            onServer(ctx, (level, sp) -> {
                level.setBlockAndUpdate(gold, Blocks.AIR.defaultBlockState());
                return null;
            });
        }
    }

    // ============================================================================================ helpers

    private static List<String> lines(long mark, String... parts) {
        List<String> out = new ArrayList<>();
        for (String l : LogTap.since(mark)) {
            boolean all = true;
            for (String p : parts) {
                all &= l.contains(p);
            }
            if (all) {
                out.add(l);
            }
        }
        return out;
    }

    /** Every waypoint in the snapshot as "KIND@x,y,z", sorted. */
    private static List<String> allWaypoints(ClientGameTestContext ctx) {
        List<String> out = new ArrayList<>();
        for (String k : new String[]{"CHEST", "ITEM", "BAT", "WITHER", "LEVER", "CRYPT", "PRINCE"}) {
            for (BlockPos p : positions(ctx, k)) {
                out.add(k + "@" + p.toShortString());
            }
        }
        java.util.Collections.sort(out);
        return out;
    }

    private static List<String> waitForAll(ClientGameTestContext ctx, List<String> want, int ticks) {
        List<String> l = allWaypoints(ctx);
        for (int t = 0; t < ticks && !l.equals(want); t++) {
            ctx.waitTicks(1);
            l = allWaypoints(ctx);
        }
        return l;
    }

    /** A server teleport, waited for only until the client stands there. */
    private static void fastTp(ClientGameTestContext ctx, BlockPos to) {
        onServer(ctx, (level, sp) -> {
            sp.teleportTo(level, to.getX() + 0.5, to.getY(), to.getZ() + 0.5, Set.<net.minecraft.world.entity.Relative>of(),
                    sp.getYRot(), sp.getXRot(), false);
            return null;
        });
        ctx.waitFor(mc -> mc.player != null && Math.abs(mc.player.getX() - (to.getX() + 0.5)) < 0.3
                && Math.abs(mc.player.getZ() - (to.getZ() + 0.5)) < 0.3, 100);
    }

    /** World box {minX, minY, minZ, maxX, maxY, maxZ} of a capture lid's cells at its own layer (y not used). */
    private static double[] lid(ClientGameTestContext ctx, int x0, int x1, int y, int z0, int z1) {
        BlockPos a = capW(ctx, x0, y, z0);
        BlockPos b = capW(ctx, x1, y, z1);
        return new double[]{Math.min(a.getX(), b.getX()), y, Math.min(a.getZ(), b.getZ()),
                Math.max(a.getX(), b.getX()) + 1, y, Math.max(a.getZ(), b.getZ()) + 1};
    }

    /** The waypoint box of {@code kind} whose x/z footprint is {@code want}'s, waited for. */
    private static double[] findBox(ClientGameTestContext ctx, String kind, double[] want, int ticks) {
        for (int t = 0; t <= ticks; t++) {
            for (double[] b : boxes(ctx, kind)) {
                if (b[0] == want[0] && b[2] == want[2] && b[3] == want[3] && b[5] == want[5]) {
                    return b;
                }
            }
            ctx.waitTicks(1);
        }
        throw new AssertionError("no " + kind + " waypoint with the footprint " + fmt(want) + "; have "
                + fmtAll(boxes(ctx, kind)));
    }

    private static List<BlockPos> waitFor(ClientGameTestContext ctx, String kind,
                                          java.util.function.Predicate<List<BlockPos>> ok, int ticks) {
        List<BlockPos> l = positions(ctx, kind);
        for (int t = 0; t < ticks && !ok.test(l); t++) {
            ctx.waitTicks(1);
            l = positions(ctx, kind);
        }
        return l;
    }

    @SuppressWarnings("unchecked")
    private static List<BlockPos> positions(ClientGameTestContext ctx, String kind) {
        return ctx.computeOnClient(mc -> new ArrayList<>((List<BlockPos>) ModUnderTest.staticCall(FEATURE,
                "cachedPositions", new Class<?>[]{String.class}, new Object[]{kind})));
    }

    @SuppressWarnings("unchecked")
    private static List<double[]> boxes(ClientGameTestContext ctx, String kind) {
        return ctx.computeOnClient(mc -> new ArrayList<>((List<double[]>) ModUnderTest.staticCall(FEATURE,
                "cachedBoxes", new Class<?>[]{String.class}, new Object[]{kind})));
    }

    private static String fmt(double[] b) {
        return String.format(Locale.ROOT, "[%.1f,%.1f,%.1f .. %.1f,%.1f,%.1f]", b[0], b[1], b[2], b[3], b[4], b[5]);
    }

    private static String fmtAll(List<double[]> l) {
        List<String> s = new ArrayList<>();
        for (double[] b : l) {
            s.add(fmt(b));
        }
        return s.toString();
    }

    private static void build(ClientGameTestContext ctx, String room) {
        currentRoom = room;
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        for (int t = 0; t < 1800; t++) {
            boolean ok = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (ok) {
                break;
            }
            ctx.waitTicks(1);
        }
        ctx.waitTicks(40);
        playerId = ctx.computeOnClient(mc -> mc.player.getUUID());
        say("built " + room);
    }

    /** Teleports him onto the nearest standable spot 3..6 blocks from {@code p}, searching the server's blocks. */
    private static void standNear(ClientGameTestContext ctx, BlockPos p) {
        standNear(ctx, p, 3);
    }

    /** As {@link #standNear(ClientGameTestContext, BlockPos)}, at least {@code minD} blocks off. */
    private static void standNear(ClientGameTestContext ctx, BlockPos p, double minD) {
        BlockPos feet = onServer(ctx, (level, sp) -> {
            BlockPos best = null;
            double bestD = Double.MAX_VALUE;
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    for (int dy = -6; dy <= 4; dy++) {
                        BlockPos f = p.offset(dx, dy, dz);
                        double d = Math.sqrt(f.distSqr(p));
                        if (d < minD || d > minD + 3.5) {
                            continue;
                        }
                        if (level.getBlockState(f).getCollisionShape(level, f).isEmpty()
                                && level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty()
                                && level.getBlockState(f).getFluidState().isEmpty()
                                && level.getBlockState(f.below()).isCollisionShapeFullBlock(level, f.below())
                                && d < bestD) {
                            best = f;
                            bestD = d;
                        }
                    }
                }
            }
            return best;
        });
        check(feet != null, "no standing spot near " + p.toShortString() + " in " + currentRoom);
        tp(ctx, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5);
        ctx.waitFor(mc -> mc.player != null && Math.abs(mc.player.getX() - (feet.getX() + 0.5)) < 0.3
                && Math.abs(mc.player.getZ() - (feet.getZ() + 0.5)) < 0.3, 400);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        ctx.waitTicks(5);
    }

    private static BlockPos capW(ClientGameTestContext ctx, int x, int y, int z) {
        BlockPos p = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM_LEVERS, "capturedWorld",
                new Class<?>[]{String.class, int.class, int.class, int.class}, new Object[]{currentRoom, x, y, z}));
        check(p != null, currentRoom + " is not placed");
        return p;
    }

    private static void tp(ClientGameTestContext ctx, double x, double y, double z) {
        onServer(ctx, (level, sp) -> {
            sp.teleportTo(level, x, y, z, Set.<net.minecraft.world.entity.Relative>of(), sp.getYRot(), sp.getXRot(), false);
            return null;
        });
        ctx.waitTicks(10);
    }

    @SuppressWarnings("unchecked")
    private static <T> T onServer(ClientGameTestContext ctx, java.util.function.BiFunction<ServerLevel, ServerPlayer, T> f) {
        AtomicReference<Object[]> box = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = playerId != null ? playerId : mc.player.getUUID();
            server.execute(() -> {
                try {
                    box.set(new Object[]{f.apply(server.overworld(), server.getPlayerList().getPlayer(id)), null});
                } catch (Throwable t) {
                    box.set(new Object[]{null, t});
                }
            });
        });
        ctx.waitFor(mc -> box.get() != null, 400);
        if (box.get()[1] != null) {
            throw new AssertionError("server task threw", (Throwable) box.get()[1]);
        }
        return (T) box.get()[0];
    }

    private static void teardown(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(SIM_STATE, "leave", new Class<?>[]{}, new Object[]{});
            } catch (Throwable ignored) {
                // never let cleanup replace the verdict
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

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError(what);
        }
    }

    private static void say(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
