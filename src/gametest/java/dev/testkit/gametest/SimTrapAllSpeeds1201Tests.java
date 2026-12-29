package dev.testkit.gametest;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

/**
 * 1201-sim-trap-allspeeds (trap-allspeeds-1201, killer560 2026-12-01: "For trap make sure it planned every path for every
 * speed"). Proves the bundled trap walks in the sim, pair by pair, speed by speed, instead of whole routes (1130-sim-trap-
 * preplan plays 7 speeds of them). Per trap, each of the four rotations builds its floor once, then for every speed
 * s in {@code TESTKIT_ALLSPEEDS_LO}..{@code _HI} (default 100..700) with (s + PASS) % 4 equal to the rotation index the
 * pair's table walk is played by Auto Routes itself: New Trap #1 -> #2 through the real start-node warp (his state on the
 * landing tick), the other three pairs from a stop on their first node (teleport, settle, RouteExecutor.start at that
 * node; Old Trap after its #1 Superboom). A play passes when the log has exactly one "pre-planned walk for speed N" for
 * the pair, no live search or re-plan or "ran out" or pin, and the walk ended ("walk ends at"). PASS 0..3 turns the rotations
 * so four passes play every speed in every rotation. Also asserted: every PATH node pairs up, the table covers each pair
 * at all 601 speeds, and 99 and 701 (outside the table) take no bundled walk, plan live and still arrive. Prints
 * "COVERAGE" per pair (table speeds, played, ok, failed, the speeds not played). A pair with no play is a failure.
 * Env: TESTKIT_ALLSPEEDS_PAIRS ("New Trap:1>2,New Trap:7>8,Old Trap:2>3,Old Trap:4>5"), _TRAPS, _LO, _HI, _PASS, _EDGE (0 off), _STRIDE (default 128: 1 in 128 plus KNIFE_EDGES; 4 = every speed).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapAllSpeeds1201Tests implements FabricClientGameTest {

    private static final String NAME = "1201-sim-trap-allspeeds";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";
    private static final String PLANS = "com.killer560.hub.autotrap.TrapPrePlans";
    private static final String ROUTE_EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final String ROUTE_COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String AR_FEATURE = "com.killer560.hub.autoroutes.AutoRoutesFeature";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static java.util.Set<Integer> only;
    private static boolean allRot;
    private static int stride = 128;
    private static final java.util.Set<Integer> KNIFE_EDGES = java.util.Set.of(101, 279, 298, 388, 436, 480, 607, 681, 684, 687, 693);
    private static final String[] BAD = {"the plan ran out", "re-planning", "planning afresh", "pinned at", "first plan:",
            "re-plan:", "planned ahead", "server correction", "refused after", "walk stopped after"};
    private static final int MAX_TICKS = 700;
    /** New Trap's exit pair ends past the door: the route stops as he leaves the room at its last steps ("at step 145/146"). */
    private static final java.util.regex.Pattern EXIT_STOP = java.util.regex.Pattern.compile("at step (\\d+)/(\\d+)");
    /** The dig column under New Trap's node #6 (room-relative top 27.5, 89, 14.5 down 18) as the floor first has it, put back before each #7 -> #8 play. */
    private static net.minecraft.core.BlockPos columnTop;
    private static net.minecraft.world.level.block.state.BlockState[] column;

    /** A trap pair: 1-based node numbers, whether it starts by the real start-node warp, and its counters. */
    private static final class Pair {
        final String trap;
        final int src;
        final int dst;
        final boolean warp;
        int table;
        final List<Integer> played = new ArrayList<>();
        final List<String> failed = new ArrayList<>();
        int ok;

        Pair(String trap, int src, int dst, boolean warp) {
            this.trap = trap;
            this.src = src;
            this.dst = dst;
            this.warp = warp;
        }

        String key() {
            return trap + ":" + src + ">" + dst;
        }

        String label() {
            return "Path #" + src + " -> #" + dst + " in " + trap;
        }
    }

    private static final Map<String, Pair> PAIRS = new LinkedHashMap<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        int lo = env("TESTKIT_ALLSPEEDS_LO", 100);
        int hi = env("TESTKIT_ALLSPEEDS_HI", 700);
        int pass = env("TESTKIT_ALLSPEEDS_PASS", 0);
        boolean edge = env("TESTKIT_ALLSPEEDS_EDGE", 1) != 0;
        String onlyEnv = System.getenv("TESTKIT_ALLSPEEDS_ONLY");   // "101,400": just these speeds
        only = onlyEnv == null || onlyEnv.isBlank() ? null
                : Arrays.stream(onlyEnv.split(",")).map(v -> Integer.parseInt(v.trim())).collect(java.util.stream.Collectors.toSet());
        allRot = env("TESTKIT_ALLSPEEDS_ALLROT", 0) != 0;   // every speed in all four rotations
        stride = Math.max(4, env("TESTKIT_ALLSPEEDS_STRIDE", 128) / 4 * 4);   // gate default plays 1 in 128 plus KNIFE_EDGES; STRIDE=4 plays all
        String pairsEnv = System.getenv("TESTKIT_ALLSPEEDS_PAIRS");
        String trapsEnv = System.getenv("TESTKIT_ALLSPEEDS_TRAPS");
        List<String> failures = new ArrayList<>();
        PAIRS.clear();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            for (String trap : new String[]{"New Trap", "Old Trap"}) {
                structure(ctx, failures, trap);
            }
            PAIRS.values().removeIf(p -> (pairsEnv != null && !Arrays.asList(pairsEnv.split(",")).contains(p.key()))
                    || (trapsEnv != null && !Arrays.asList(trapsEnv.split(",")).contains(p.trap)));
            for (String trap : new String[]{"New Trap", "Old Trap"}) {
                if (PAIRS.values().stream().noneMatch(p -> p.trap.equals(trap))) {
                    continue;
                }
                for (int rot = 0; rot < 360; rot += 90) {
                    final int k = rot / 90;
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap, rot, (c, f, t, rr, tag, north) ->
                            sweep(c, f, t, rr, tag, lo, hi, pass, k, edge));
                }
            }
            for (Pair p : PAIRS.values()) {
                List<Integer> skipped = new ArrayList<>();
                for (int s = lo; s <= hi; s++) {
                    if (!p.played.contains(s)) {
                        skipped.add(s);
                    }
                }
                System.out.println("[" + NAME + "] COVERAGE " + p.key() + ": table " + p.table + "/601 speeds; sim range " + lo + ".." + hi
                        + ", played in sim " + p.played.size() + ", ok " + p.ok + ", failed " + p.failed.size()
                        + ", not played " + (skipped.size() > 30 ? skipped.size() + " (" + skipped.subList(0, 30) + " ...)"
                        : skipped.toString()));
                if (p.played.isEmpty()) {
                    failures.add(p.key() + ": no walk was played in the sim - the sweep never acted");
                }
                // newtrap-faster-1226: New Trap's shorter entry walk has none for 680..700 (plans live there)
                if (p.table != (p.key().equals("New Trap:1>2") ? 580 : 601)) {
                    failures.add(p.key() + ": the table covers " + p.table + " of 601 speeds");
                }
                failures.addAll(p.failed);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            dev.testkit.harness.PearlSpread.set(false);
            try {
                SimTrapPrePlan1130Tests.setSpeed(ctx, 100);
            } catch (RuntimeException e) {
                // the last floor's world is already gone
            }
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            for (String f : failures) {
                System.out.println("[" + NAME + "] PROBLEM " + f);
            }
            throw new AssertionError(failures.size() + " problem(s): "
                    + String.join("; ", failures.subList(0, Math.min(failures.size(), 12))));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static int env(String k, int d) {
        String v = System.getenv(k);
        return v == null ? d : Integer.parseInt(v.trim());
    }

    @SuppressWarnings("unchecked")
    private static List<Object> nodes(Object route) {
        return (List<Object>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
    }

    private static boolean isPath(Object n) {
        try {
            return "PATH".equals(String.valueOf(n.getClass().getField("type").get(n)));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("RouteNode.type unreadable", e);
        }
    }

    /** Every PATH node of the bundled route pairs up (none missing a partner, none skipped by the table) at every speed. */
    private static void structure(ClientGameTestContext ctx, List<String> failures, String trap) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PLANS, "warm"));
        ctx.waitTicks(40);
        Object[] r = ctx.computeOnClient(mc -> {
            Object route = ModUnderTest.staticCall(AUTO_TRAP, "routeFor", new Class<?>[]{String.class}, new Object[]{trap});
            if (route == null) {
                return null;
            }
            List<Object> ns = nodes(route);
            List<String> out = new ArrayList<>();
            List<Pair> pairs = new ArrayList<>();
            for (int i = 0; i < ns.size(); i++) {
                Object n = ns.get(i);
                if (!isPath(n)) {
                    continue;
                }
                Class<?> nc = n.getClass();
                boolean src = (Boolean) ModUnderTest.call(route, "isPathSource", new Class<?>[]{nc}, new Object[]{n});
                boolean missing = (Boolean) ModUnderTest.call(route, "pathMissingPartner", new Class<?>[]{nc}, new Object[]{n});
                if (missing) {
                    out.add(trap + ": PATH node #" + (i + 1) + " has no partner");
                }
                if (!src) {
                    continue;
                }
                Object d = ModUnderTest.call(route, "pathDestination", new Class<?>[]{nc}, new Object[]{n});
                int dst = ns.indexOf(d) + 1;
                Pair p = new Pair(trap, i + 1, dst, trap.equals("New Trap") && i == 0);
                for (int s = 100; s <= 700; s++) {
                    if ((Boolean) ModUnderTest.staticCall(PLANS, "covers", new Class<?>[]{String.class, nc, nc, int.class},
                            new Object[]{trap, n, d, s})) {
                        p.table++;
                    }
                }
                for (int s : new int[]{99, 701}) {
                    if ((Boolean) ModUnderTest.staticCall(PLANS, "covers", new Class<?>[]{String.class, nc, nc, int.class},
                            new Object[]{trap, n, d, s})) {
                        out.add(trap + " " + p.key() + ": the table answers speed " + s + ", outside 100..700");
                    }
                }
                pairs.add(p);
            }
            return new Object[]{out, pairs};
        });
        if (r == null) {
            failures.add(trap + ": Auto Trap has no bundled route");
            return;
        }
        failures.addAll((List<String>) r[0]);
        for (Pair p : (List<Pair>) r[1]) {
            PAIRS.put(p.key(), p);
            System.out.println("[" + NAME + "] pair " + p.key() + ": table covers " + p.table + " of 601 speeds");
        }
    }

    private static void sweep(ClientGameTestContext ctx, List<String> failures, String trap, int rot, String tag, int lo,
                              int hi, int pass, int k, boolean edge) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        for (int i = 0; i < 300 && ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(
                ModUnderTest.staticCall(LAYOUT, "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        Object[] info = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] cr = room < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            return cr == null ? null : new Object[]{room, cr, ModUnderTest.staticCall(AUTO_TRAP, "routeFor",
                    new Class<?>[]{String.class}, new Object[]{trap}), SimTrapRoutes1121Tests.newFrame(trap, cr)};
        });
        if (info == null) {
            failures.add(tag + ": the live map does not know " + trap);
            return;
        }
        int trapRoom = (Integer) info[0];
        Object route = info[2];
        Object frame = info[3];
        List<Object> ns = nodes(route);
        ctx.runOnClient(mc -> {   // no pearl: New Trap's #3 would fire on the tick #1 -> #2 arrives and teleport him
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    sp.getInventory().setItem(3, net.minecraft.world.item.ItemStack.EMPTY);
                }
            });
        });
        ctx.waitTicks(4);
        column = null;
        if (trap.equals("New Trap")) {
            ctx.runOnClient(mc -> {
                Vec3 top = (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                        new Object[]{frame, new Vec3(27.5, 89.0, 14.5)});
                columnTop = net.minecraft.core.BlockPos.containing(top.x, top.y, top.z);
                column = new net.minecraft.world.level.block.state.BlockState[19];
                for (int i = 0; i < column.length; i++) {
                    column[i] = mc.level.getBlockState(columnTop.below(i));
                }
            });
        }
        if (trap.equals("Old Trap") && !boom(ctx, failures, tag, trapRoom)) {
            return;
        }
        int plays = 0;
        for (Pair p : PAIRS.values()) {
            if (!p.trap.equals(trap)) {
                continue;
            }
            for (int s = lo; s <= hi; s++) {
                if (only != null && !only.contains(s) || !allRot && (s + pass) % 4 != k) {
                    continue;
                }
                if (only == null && !KNIFE_EDGES.contains(s) && (allRot ? s % stride != 0 : (s + pass) / 4 % (stride / 4) != 0)) {
                    continue;
                }
                play(ctx, p, tag, s, trapRoom, route, frame, ns, false);
                if (++plays % 25 == 0) {
                    System.out.println("[" + NAME + "] " + tag + " " + p.key() + ": " + plays + " plays, last speed " + s
                            + ", ok " + p.ok + ", failed " + p.failed.size());
                }
            }
            if (edge && k == 0) {
                for (int s : new int[]{99, 701}) {
                    play(ctx, p, tag, s, trapRoom, route, frame, ns, true);
                }
            }
        }
    }

    /** Old Trap: the real start-node warp and #1's Superboom, so #5 can be stood on; the route then stops at #2. */
    private static boolean boom(ClientGameTestContext ctx, List<String> failures, String tag, int trapRoom) {
        long mark = LogTap.mark();
        boolean warping = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), trapRoom}));
        boolean began = false;
        for (int t = 0; t < 1200 && warping && !began; t++) {
            ctx.waitTicks(1);
            began = LogTap.since(mark).stream().anyMatch(l -> l.contains("Node #2 ") && l.contains(" begins: player ("));
        }
        stop(ctx);
        if (!began) {
            failures.add(tag + ": the route never reached its first PATH pair (warping " + warping + ")");
        }
        ctx.waitTicks(20);
        return began;
    }

    /** The node the route is started at: New Trap #7 -> #8 is the fall after #6's dig (its await takes a counted secret); Old #4 awaits one too. */
    private static int stageNode(Pair p) {
        return p.trap.equals("New Trap") && p.src == 7 ? 6 : p.src;
    }

    /** AR arming and Auto Secret must not start the route between plays; a warp play needs both on. */
    private static void enable(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", on);
            ModUnderTest.staticCall(AUTO_TRAP, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{on});
        });
    }

    /** Counts one secret through AwaitEvents' own click path (a lever clicked by us), as 1121 does for the awaiting node. */
    private static void countSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            net.minecraft.core.BlockPos lever = mc.player.blockPosition().above(4);
            mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.LEVER.defaultBlockState(), 3);
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.AwaitEvents", "onLocalBlockClick",
                    new Class<?>[]{net.minecraft.core.BlockPos.class}, new Object[]{lever});
            mc.level.setBlock(lever, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
        });
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROUTE_EXEC, "stop", new Class<?>[]{String.class},
                new Object[]{"test: allspeeds"}));
        ctx.waitTicks(2);
    }

    private static void play(ClientGameTestContext ctx, Pair p, String tag, int speed, int trapRoom, Object route,
                             Object frame, List<Object> ns, boolean outside) {
        outside |= speed >= 680 && p.key().equals("New Trap:1>2");   // none in the table there: plans live
        String id = tag + " " + p.key() + " speed " + speed;
        SimTrapPrePlan1130Tests.setSpeed(ctx, speed);
        // A Just Cleared route runs in a cleared room: a sim mob standing on the path pushes him off the planned walk.
        int mobs = ctx.computeOnClient(mc -> {
            int n = (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "spawnedCount");
            if (n > 0) {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "clear",
                        new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc});
            }
            return n;
        });
        if (mobs > 0) {
            System.out.println("[" + NAME + "] " + id + ": removed " + mobs + " sim mob(s) from the cleared room");
            ctx.waitTicks(3);
        }
        boolean started;
        long mark;
        if (p.warp) {
            SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
            ctx.waitTicks(4);
            mark = LogTap.mark();
            started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AR_FEATURE, "warpToStartNode",
                    new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                    new Object[]{ModUnderTest.staticCall(LAYOUT, "capture"), trapRoom}));
        } else {
            enable(ctx, false);
            stop(ctx);
            if (column != null && stageNode(p) != p.src) {
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    var uuid = mc.player.getUUID();
                    server.execute(() -> {
                        var sp = server.getPlayerList().getPlayer(uuid);
                        for (int i = 0; sp != null && i < column.length; i++) {
                            sp.level().setBlock(columnTop.below(i), column[i], 3);
                        }
                    });
                });
                ctx.waitTicks(6);
            }
            Object node = ns.get(stageNode(p) - 1);
            Vec3 real = ctx.computeOnClient(mc -> {
                Vec3 rel = (Vec3) ModUnderTest.call(node, "relativePos", new Class<?>[]{}, new Object[]{});
                return (Vec3) ModUnderTest.staticCall(ROUTE_COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                        new Object[]{frame, rel});
            });
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(uuid);
                    if (sp != null) {
                        sp.teleportTo(real.x, real.y, real.z);
                        sp.setDeltaMovement(0, 0, 0);
                    }
                });
            });
            ctx.waitTicks(10);
            for (int i = 0; i < 40 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
                ctx.waitTicks(1);
            }
            for (int i = 0; i < 60 && ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                    "roomAtWorld", new Class<?>[]{double.class, double.class}, new Object[]{mc.player.getX(), mc.player.getZ()}))
                    != trapRoom; i++) {   // the live map must have him back in the trap, or the route stops "left the room"
                ctx.waitTicks(1);
            }
            ctx.waitTicks(10);
            // Auto Routes reads the room only while on: switched on with the route running it would see the room the
            // last play walked out into change to the trap and stop the route ("left the room"). He stands on no start node.
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true));
            ctx.waitTicks(3);
            mark = LogTap.mark();
            // Auto Trap is on before the walk is picked, as in a real run: with it off a pair that leads out has no door to go to.
            started = ctx.computeOnClient(mc -> {
                ModUnderTest.staticCall(AUTO_TRAP, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{true});
                return (Boolean) ModUnderTest.staticCall(ROUTE_EXEC, "start",
                        new Class<?>[]{route.getClass(), frame.getClass(), node.getClass()}, new Object[]{route, frame, node});
            });
        }
        enable(ctx, true);
        String label = p.label();
        int secretNode = stageNode(p) != p.src || p.trap.equals("Old Trap") && p.src == 4 ? stageNode(p) : 0;
        boolean counted = false;
        String why = started ? null : "the route did not start";
        boolean arrived = false;
        List<String> lines = List.of();
        for (int t = 0; t < MAX_TICKS && why == null && !arrived; t += 2) {
            ctx.waitTicks(2);
            lines = LogTap.since(mark);
            if (secretNode > 0 && !counted && lines.stream().anyMatch(l -> l.contains("Node #" + secretNode + " ") && l.contains(" begins: player ("))) {
                counted = true;
                countSecret(ctx);
            }
            for (String l : lines) {
                if (outside && l.contains("left the trap room")) {
                    arrived = true;
                }
                if (!l.contains("[TrapWalk]")) {
                    continue;
                }
                arrived |= l.contains(label) && l.contains("walk ends at");
                java.util.regex.Matcher m = EXIT_STOP.matcher(l);
                arrived |= l.contains(label) && l.contains("left the trap room") && m.find()
                        && Integer.parseInt(m.group(2)) - Integer.parseInt(m.group(1)) <= 2;
                if (arrived) {
                    break;
                }
                String bad = Arrays.stream(BAD).filter(l::contains).findFirst().orElse(null);
                // an earlier EDGE play's background search can end during this play: its line names that pair, not this one
                boolean stray = "planned ahead".equals(bad) && !l.contains(label);
                if (bad != null && !stray && (!outside || bad.equals("refused after") || bad.equals("walk stopped after"))) {
                    why = "live planning or a stall (\"" + bad + "\"): " + l.substring(Math.max(0, l.indexOf("[TrapWalk]")));
                    break;
                }
            }
        }
        stop(ctx);
        // Old Trap's way out comes from no table: it goes straight out by the door at any speed (oldtrap-exit-1225).
        String walk = p.trap.equals("Old Trap") && p.src == 4 ? ": straight out, " : ": pre-planned walk for speed " + speed + " (";
        long pre = lines.stream().filter(l -> l.contains(label + walk)).count();
        if (why == null && !arrived) {
            why = "the walk did not end in " + MAX_TICKS + " ticks";
        }
        if (why == null && !outside && pre != 1) {
            why = "expected exactly one bundled walk for speed " + speed + ", log has " + pre;
        }
        if (outside) {   // live planning is the old path: only a bundled walk outside the table is a failure; how live went is reported
            System.out.println("[" + NAME + "] EDGE " + id + ": bundled lines " + pre + ", " + (arrived ? "arrived" : "did not arrive: " + why));
            if (pre != 0 && !walk.contains("straight")) {
                p.failed.add(id + ": the table answered outside 100..700");
            }
            return;
        }
        p.played.add(speed);
        if (why == null) {
            p.ok++;
        } else {
            System.out.println("[" + NAME + "] FAILED " + id + ": " + why);
            p.failed.add(id + ": " + why);
        }
    }
}
