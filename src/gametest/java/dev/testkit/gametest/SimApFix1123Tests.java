package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dungeons Autopilot fixes from his 11-22 F7 runs (apfix-1123):
 * <ul>
 *   <li>1123-sim-ap-walkgap (ap-stop289-1122): a path-less route whose next node needs a walk was given up ("waits for a
 *   walk to its next node - moving on") and its secrets never got; his Atlas, Archway, Bridges and Market routes left 13
 *   of the S+'s secrets and the run stopped at 289. A two-node route (start node, then a node across the room he would
 *   walk to) in a sim room: Auto Secret must warp onto the second node and the route must run to its end.</li>
 *   <li>1123-sim-ap-nopath-hold (ap-tripfail-done-1122): a trip that found no warp chain from the block he stands on is
 *   left out of the Autopilot's candidates while anything else is still worth trying from that block (his Hall, three
 *   tries from one block in 2 s, then skipped for the run), kept when it is the only thing left, and a failed trip is
 *   logged as failed, not as "done".</li>
 *   <li>1223-sim-ap-walkgap-go (aclt-presneak-1223): {@link #WALK_GO}.</li>
 * </ul>
 */
public class SimApFix1123Tests implements FabricClientGameTest {
    private static final String WALK = "1123-sim-ap-walkgap";
    private static final String HOLD = "1123-sim-ap-nopath-hold";
    /** diagonal-short-1127: nodes numbered BELOW the start node (his Diagonal: start #12 of 14, #1-#11 never ran). */
    private static final String BELOW = "1127-sim-ap-start-below";
    /** diagonal-short-1127: one node below the start and two above it with a walk gap between each. */
    private static final String ABOVE = "1127-sim-ap-start-gap-above";
    /** goback-partial-1127: a go-back runs only the node whose secret wait was never met, not the whole route. */
    private static final String PARTIAL = "1127-sim-ap-goback-partial";
    /**
     * goback-replay-1224 (his 12-24 Altar go-back, 23:58:15: one node named, all 22 fired): the named node warps onto a
     * node that already ran, and that landing must not fire it again.
     */
    private static final String CARRIED = "1224-sim-ap-goback-carried";
    /** ap-startnode-arm-1129: a start-node warp chain that stops short in the room is tried again at once. */
    private static final String SHORT = "1130-sim-ap-startnode-short";
    /** ap-startnode-arm-1129: a start-node warp that lands off the node is left at once, not after 40 ticks. */
    private static final String OFF = "1130-sim-ap-startnode-off";
    /** afterblood-1203: from 300 a room whose route ran with nothing to name is gone back to once more, never blood. */
    private static final String AFTER = "1203-sim-ap-afterblood";
    private static final String ZERO = "1229-sim-ap-zerolearned";
    /** ap-unknown-rotation-1202: a routed room whose rotation is not known yet is gone to first, then its route runs. */
    private static final String UNKROT = "1203-sim-ap-unknown-rotation";
    /**
     * acperfect-1204 (his 12-03 Buttons go-back, 16:00:16): the walk node is shut in a 7x7 stone shell (walls 3 blocks out, a floor
     * under it, a roof 3 above), so it still reads as a block to stand on but no warp reaches it: the planner can only land near it,
     * on the roof, 3 blocks off. That landing is where the plan ends: no second warp
     * onto the same goal (origin warped again twice, "already there", about 2 s).
     */
    private static final String WALK_NEAR = "1204-sim-ap-walkgap-near";
    /**
     * aclt-presneak-1223: {@link #WALK}'s route, judged on how soon the warp onto the walk node leaves. The sneak goes down in
     * the tick he first stands before the gap and the trip starts at the next START, so the first warp leaves within
     * {@link #GO_BOUND} ticks of it (origin: 3 or more). Read off the wire; three rooms at most, the best one is judged, since
     * a slow plan is not what this is about.
     */
    private static final String WALK_GO = "1223-sim-ap-walkgap-go";
    private static final int GO_BOUND = 2;
    /** {@link #WALK_GO}'s last route: ticks from the first still tick to the first warp (-1 none), and whether he sneaked in that still tick. */
    private static int goTicks;
    private static boolean goSneak;
    /**
     * pitwarp-1205 (his 12-05 Pit go-back): the missed node stands in a pocket only the stack before it leads into, shut again
     * by the time of the go-back. The go-back must start at that stack and fire the node from its own spot; origin fired it
     * from the nearest landing, 3+ blocks off.
     */
    private static final String SEALED = "1205-sim-ap-goback-sealed";
    /** pitwarp-1205: a warp no look can land on (its block shut in before the run) is left after 60 held ticks, not at Route Stall. */
    private static final String GIVEUP = "1205-sim-ap-aim-giveup";
    /**
     * covsecrets-1205: a routed room is worth the secrets its route reaches. A route standing on every bundled secret of a
     * room but the one farthest from the rest: the Autopilot's candidate for that room must be worth one secret less than
     * the room holds (a jar that values it by every unfound secret reads the full count).
     */
    private static final String COVERAGE = "1216-sim-ap-covsecrets";
    /**
     * aclt-settle-1223 (his ten newest runs: ~25 ticks each stood out in 10-tick settles after steps that had already ended):
     * {@link #UNKROT} and {@link #GIVEUP} again, timed. EXPLORE: once the room he went to see reads, at most
     * {@link #SETTLE_LEFT} ticks of settle are left (an origin jar: the rest of the 10). LEFT: a route left because its
     * warp can land nowhere is followed by the next decision in that tick (an origin jar: 10 ticks of settle first).
     */
    private static final String EXPLORE = "1223-sim-ap-stepover-explore";
    private static final String LEFT = "1223-sim-ap-stepover-giveup";
    private static final int SETTLE_LEFT = 1;
    /** ap-roomtimes-1223: a whole run teaches its room the ticks it took, a run cut short and a go-back nothing. */
    private static final String ROOMTIME = "1223-sim-ap-roomtime";
    /**
     * autopilot-sweep-leftover-1225: a plain Auto Secret run after a pilot run that reached the sweep (and gave up a trap
     * room) must count only the secrets an S+ needs. An origin jar kept both until the next pilot start.
     */
    private static final String LEFTOVER = "1225-sim-ap-sweep-leftover";
    /**
     * sim300-real-1225 (nine 20 s stalls in three sim floors): a path-less go-back that starts at its last node, an
     * UNSNEAK, never led to the earlier missed node and stood until Route Stall.
     */
    private static final String GOSTALL = "1225-sim-ap-goback-stall";
    /** sim300-real-1225: more walk gaps than the walk warp limit, each warp firing a node: all of them are warped. */
    private static final String MANY = "1225-sim-ap-walk-many";
    private static final List<String> ALL = List.of(WALK, HOLD, BELOW, ABOVE, PARTIAL, SHORT, OFF, AFTER, ZERO, UNKROT, WALK_NEAR,
            SEALED, GIVEUP, COVERAGE, CARRIED, EXPLORE, LEFT, ROOMTIME, LEFTOVER, GOSTALL, MANY);
    /** The walk node of the last {@link #twoNodeRoute}. */
    private static BlockPos lastWalkNode;
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AP = "com.killer560.hub.autosecret.Autopilot";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String TELEPORT_UTILS = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String COORDS = "com.killer560.hub.autoroutes.RouteCoords";
    private static final String FRAME = "com.killer560.hub.autoroutes.RouteCoords$Frame";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean any = Scenario.named(WALK_GO);
        for (String n : ALL) {
            any |= !System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n);
        }
        if (!any) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            for (String n : ALL) {
                Scenario.skipped(n, "Auto Secret and Dungeons Autopilot are cheat build only");
            }
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            for (String n : ALL) {
                Scenario.skipped(n, "needs real room captures and room database");
            }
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
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);   // the walk node must fire though it is not a start
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{0.1f});
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        try {
            floor(ctx);
        } finally {
            // The sim world goes before the class ends: a client gametest that ends with its server still running fails
            // the whole run (lane1123-0517, the cases after this class were NOTRUN).
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
            });
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
    }

    private static net.minecraft.world.phys.Vec3 home;

    /** A case that stopped a run between two rooms leaves him in none, from which no room is reachable: back to the start. */
    private static void standSomewhere(ClientGameTestContext ctx) {
        for (int i = 0; i < 60 && ctx.computeOnClient(SimApFix1123Tests::nowhere); i++) {
            ctx.waitTicks(1);
        }
        if (!ctx.computeOnClient(SimApFix1123Tests::nowhere)) {
            return;
        }
        System.out.println("[SimApFix1123] no room to reach from " + ctx.computeOnClient(mc -> mc.player.position())
                + " - back to the start");
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(id).teleportTo(home.x, home.y, home.z));
        });
        ctx.waitTicks(40);
    }

    private static boolean nowhere(Minecraft mc) {
        int here = (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"), "currentRoom",
                new Class<?>[]{}, new Object[]{});
        return here < 0 || SimAutoSecretTests.readRooms(mc).stream().noneMatch(r -> r.id() != here && r.reachable());
    }

    private static void floor(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        SimAutoSecretTests.giveAotv(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(40);
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
            ctx.waitTicks(1);
        }
        home = ctx.computeOnClient(mc -> mc.player.position());
        if (Scenario.named(HOLD)) {
            row(HOLD, ctx.computeOnClient(SimApFix1123Tests::holdCase));
        }
        if (Scenario.named(LEFTOVER)) {
            row(LEFTOVER, ctx.computeOnClient(mc -> leftoverCase()));
        }
        if (Scenario.named(COVERAGE)) {
            coverageCase(ctx);
        }
        if (Scenario.named(WALK)) {
            walkCase(ctx, WALK, null);
        }
        if (Scenario.named(WALK_NEAR)) {
            nearTried.clear();
            if (Scenario.named(WALK)) {
                nearTried.add(lastWalkRoom);
            }
            walkCase(ctx, WALK_NEAR, null);
        }
        if (Scenario.named(WALK_GO)) {
            if (lastWalkRoom != null) {
                nearTried.add(lastWalkRoom);
            }
            StringBuilder per = new StringBuilder();
            boolean ok = false;
            for (int i = 0; i < 3 && !ok; i++) {
                goTicks = -1;
                goSneak = false;
                lastWalkRoom = null;
                walkCase(ctx, WALK_GO, null);
                if (lastWalkRoom == null) {
                    break;
                }
                nearTried.add(lastWalkRoom);
                per.append(" [").append(lastWalkRoom).append(": first warp ").append(goTicks < 0 ? "never" : "+" + goTicks)
                        .append(", sneaking in the still tick ").append(goSneak).append(']');
                ok = goSneak && goTicks >= 1 && goTicks <= GO_BOUND;
            }
            row(WALK_GO, (ok ? "PASS" : "FAIL") + "|the first warp over a walk gap, ticks after he first stood before it (bound "
                    + GO_BOUND + "):" + per);
        }
        // A room a walk case ran in this client reads as already done: a second route there starts as a go-back.
        Set<String> used = new HashSet<>(nearTried);
        if (lastWalkRoom != null) {
            used.add(lastWalkRoom);
        }
        if (Scenario.named(BELOW)) {
            wrapCase(ctx, BELOW, 3, 2, used);
        }
        if (Scenario.named(ABOVE)) {
            wrapCase(ctx, ABOVE, 4, 1, used);
        }
        if (Scenario.named(PARTIAL)) {
            partialCase(ctx, used);
        }
        if (Scenario.named(CARRIED)) {
            carriedCase(ctx, used);
        }
        if (Scenario.named(SEALED)) {
            sealedCase(ctx, used, 0);
        }
        for (String name : List.of(GIVEUP, LEFT)) {
            if (Scenario.named(name)) {
                giveUpCase(ctx, name, used, 0);
            }
        }
        for (String name : List.of(UNKROT, EXPLORE)) {
            if (Scenario.named(name)) {
                unknownRotationCase(ctx, name, used);
            }
        }
        if (Scenario.named(SHORT)) {
            startNodeCase(ctx, SHORT, used);
        }
        if (Scenario.named(OFF)) {
            startNodeCase(ctx, OFF, used);
        }
        if (Scenario.named(ROOMTIME)) {
            roomTimeCase(ctx, used);
        }
        for (String name : List.of(AFTER, ZERO)) {
            if (Scenario.named(name)) {
                afterBloodCase(ctx, name, used);
            }
        }
        if (Scenario.named(GOSTALL)) {
            walkStallCase(ctx, GOSTALL, 4, used);
        }
        if (Scenario.named(MANY)) {
            walkStallCase(ctx, MANY, 6, used);
        }
    }

    /**
     * A path-less route of {@code count} nodes a walk apart. GOSTALL: #2 and the last node (an UNSNEAK) wait for a secret
     * that never comes, so the go-back names both, starts at the last (he stands on it) and must warp to #2 from there.
     * MANY: nothing waits; every node fires though there are more walk gaps than the warp limit.
     */
    private static void walkStallCase(ClientGameTestContext ctx, String name, int count, Set<String> used) {
        boolean back = GOSTALL.equals(name);
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            route = ctx.computeOnClient(mc -> spreadRoute(r, name, count, 0, back ? 1 : -1));
            if (route != null) {
                room = r.name();
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                walkStallCase(ctx, name, count, used);
                return;
            }
            row(name, "FAIL|no reachable room on this floor has " + count + " standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        if (back) {
            JsonArray nodes = route.getAsJsonArray("nodes");
            JsonObject early = nodes.get(1).getAsJsonObject();
            JsonObject last = nodes.get(count - 1).getAsJsonObject();
            // The first redo node ends on a sneak let-go: that shape used to hide the walk to the node after it.
            early.addProperty("type", "UNSNEAK");
            for (String k : new String[]{"awaitEnabled", "await", "amount"}) {
                last.add(k, early.get(k));
            }
        }
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        freshRun(ctx);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        int finishes = 0;
        boolean gaveUp = false;
        boolean stopped = false;
        for (int t = 0; t < 20 * 180 && finishes < (back ? 2 : 1) && !gaveUp && !stopped && Boolean.TRUE.equals(started); t += 5) {
            ctx.waitTicks(5);
            List<String> lines = LogTap.since(mark);
            finishes = (int) lines.stream().filter(l -> l.contains("[AutoSecret] route " + target + " finished")).count();
            gaveUp = lines.stream().anyMatch(l -> l.contains("[AutoSecret] route " + target + " stalled")
                    || l.contains("[AutoSecret] route " + target + " waits for a walk"));
            stopped = !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        int[] first = new int[count];
        int[] again = new int[count];
        boolean went = false;
        boolean named = false;
        boolean warped = false;
        for (String l : LogTap.since(mark)) {
            went |= l.contains("[AutoSecret] endgame: " + target + " ended its route short");
            named |= went && l.contains("going back for 2 node(s) of its route");
            // The go-back enters at whichever redo node is nearer and is led to the other.
            warped |= went && (l.contains("[AutoRoutes] walk gap in " + target + ": warping onto #2 ")
                    || l.contains("[AutoRoutes] walk gap in " + target + ": warping onto #4 "));
            for (int k = 0; k < count; k++) {
                String type = back && k == 1 ? "UNSNEAK" : "ROTATE";
                if (l.contains("[AutoRoutes] Node #" + (k + 1) + " " + type + " finished")) {
                    (went ? again : first)[k]++;
                }
            }
        }
        boolean firstAll = java.util.Arrays.stream(first).allMatch(n -> n >= 1);
        boolean pass = Boolean.TRUE.equals(started) && firstAll && !gaveUp && finishes >= (back ? 2 : 1)
                && (!back || went && named && warped && again[1] >= 1 && again[count - 1] >= 1 && again[0] == 0 && again[2] == 0);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + room + " (" + count + " nodes a walk apart): started " + started
                + ", first run fired " + java.util.Arrays.toString(first) + (back ? ", went back " + went + ", named #2 and #4 "
                + named + ", warped on to the other " + warped + ", go-back fired " + java.util.Arrays.toString(again)
                + " (want #2 and #4)" : "") + ", route given up " + gaveUp + ", route finished " + finishes + " time(s)");
    }

    /**
     * ap-startnode-arm-1129 (his 11-29 Autopilot run, Well 21:53:01-03: the start-node warp chain stopped after "Failed
     * from ..." with him still in the room, off the node; Auto Secret took that as an arrival, waited 40 ticks, "The start
     * node of Well did not arm - skipped", then a go-back: 5.4 s). A two-node ROTATE route; he stands in its room on the
     * second node's block. SHORT: his Aspect of the Void is taken away, so the start-node warp's hop cannot go and the
     * chain ends bare in the room; it is given back the moment that is seen. The trip must count as failed and be tried
     * again at once: the route starts and its start node fires within 30 ticks of the bare end, and nothing says "did not
     * arm". OFF: the start node floats 3 blocks over its block, so the warp lands under it, outside its ring: the room
     * must be left within 5 ticks of the landing (origin waited 40). Ticks are this test's client ticks.
     */
    private static void startNodeCase(ClientGameTestContext ctx, String name, Set<String> used) {
        boolean off = OFF.equals(name);
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        Vec3 stand = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            JsonObject rt = ctx.computeOnClient(mc -> spreadRoute(r, name, 2, 0, -1));
            Vec3 second = rt == null ? null : ctx.computeOnClient(mc -> realOf(r, rt.getAsJsonArray("nodes").get(1)
                    .getAsJsonObject()));
            if (second != null) {
                room = r.name();
                route = rt;
                stand = second;
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                startNodeCase(ctx, name, used);
                return;
            }
            row(name, "FAIL|no reachable room on this floor has 2 standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        if (off) {
            JsonObject start = route.getAsJsonArray("nodes").get(0).getAsJsonObject();
            start.addProperty("y", start.get("y").getAsDouble() + 3);
        }
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        Vec3 at = stand;
        String tp = String.format(Locale.US, "tp @a %.3f %.3f %.3f 0 0", at.x, at.y, at.z);
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(), tp));
        });
        ctx.waitFor(mc -> mc.player.position().distanceTo(at) < 0.5, 200);
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        if (!off) {
            setAotv(ctx, false);
        }
        freshRun(ctx);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        int tick = 0;
        int endTick = -1;
        int fireTick = -1;
        int leftTick = -1;
        boolean notArmed = false;
        boolean retried = false;
        boolean given = off;
        for (; tick < 20 * 60 && Boolean.TRUE.equals(started) && (off ? leftTick < 0 && !notArmed : fireTick < 0 && !notArmed);
             tick++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                if (endTick < 0 && (off ? l.contains("[AutoRoutes] Start-node warp landed")
                        : l.contains("[AutoRoutes] Start-node / Go To warp ended without its arrival callback"))) {
                    endTick = tick;
                }
                notArmed |= l.contains("[AutoSecret] " + target + ": landed, but its start node did not arm");
                retried |= l.contains("[AutoSecret] trip to " + target + " failed (the warp ended short of the start node)");
                if (leftTick < 0 && l.contains("[AutoSecret] " + target + ": landed off its start node (at ")) {
                    leftTick = tick;
                }
                if (fireTick < 0 && l.contains("[AutoRoutes] Node #1 ROTATE finished")) {
                    fireTick = tick;
                }
            }
            if (!given && endTick >= 0) {
                given = true;
                ctx.runOnClient(mc -> serverAotv(mc, true));
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        if (!off) {
            SimAutoSecretTests.giveAotv(ctx);
        }
        int took = (off ? leftTick : fireTick) - endTick;
        boolean pass = Boolean.TRUE.equals(started) && endTick >= 0 && !notArmed
                && (off ? leftTick >= 0 && took <= 5 : retried && fireTick >= 0 && took <= 30);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + room + (off ? " (start node 3 blocks over its block)"
                : " (Aspect of the Void away until the chain ended)") + ": started " + started + ", chain "
                + (off ? "landed" : "ended bare") + " at tick " + endTick + ", " + (off ? "room left at tick " + leftTick
                : "tried again " + retried + ", start node fired at tick " + fireTick) + " (" + took + " tick(s) after; "
                + (off ? "5" : "30") + " allowed), \"did not arm\" after the 40-tick wait " + notArmed);
    }

    /**
     * ap-unknown-rotation-1202 (his Pipes, 12-02 11:05 PM: picked with 3 of 4 tiles loaded, no rotation, "could not warp
     * to its start node - skipped", the room lost for the run). A two-node route in a sim room whose rotation reads
     * unknown until he stands in it (DungeonLayout.rotationHiddenForTest): the Autopilot must go to the room (the
     * "exploring" line), never skip it, and once there run its route (node 1 fires).
     */
    private static void unknownRotationCase(ClientGameTestContext ctx, String name, Set<String> used) {
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            JsonObject rt = ctx.computeOnClient(mc -> spreadRoute(r, UNKROT, 2, 0, -1));
            if (rt != null) {
                room = r.name();
                route = rt;
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                unknownRotationCase(ctx, name, used);
                return;
            }
            row(name, "FAIL|no reachable room on this floor has 2 standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        String target = room;
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        freshRun(ctx);
        setHidden(target);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setDoPuzzles", false);
            Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
        });
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        boolean skipped = false;
        boolean explored = false;
        boolean fired = false;
        boolean revealed = false;
        int settled = 0;
        int tick = 0;
        for (; tick < 20 * 120 && Boolean.TRUE.equals(started) && !skipped && !fired; tick++) {
            ctx.waitTicks(1);
            settled += revealed && settling(ctx) ? 1 : 0;
            if (!revealed && target.equals(ctx.computeOnClient(SimApFix1123Tests::roomHere))) {
                revealed = true;
                setHidden(null);   // its last tile has loaded now that he is in it
            }
            for (String l : LogTap.since(mark)) {
                skipped |= l.contains("[AutoSecret] " + target + ": could not warp to its start node - skipped");
                explored |= l.contains("[AutoSecret] autopilot: exploring the unidentified room");
                fired |= l.contains("[AutoRoutes] Node #1 ROTATE finished");
            }
        }
        setHidden(null);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        boolean pass = Boolean.TRUE.equals(started) && explored && revealed && fired && !skipped
                && (!name.equals(EXPLORE) || settled <= SETTLE_LEFT);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + target + " (rotation unknown until he stands in it): started "
                + started + ", went to the room (exploring line) " + explored + ", in the room " + revealed
                + ", settle ticks once it read " + settled + ", route node 1 fired " + fired
                + ", skipped for no start-node warp " + skipped + " after " + tick + " tick(s)");
    }

    /** Auto Secret stands in its settle wait now. */
    private static boolean settling(ClientGameTestContext ctx) {
        return "SETTLE".equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "phaseName")));
    }

    private static void setHidden(String name) {
        try {
            Class.forName(LAYOUT).getField("rotationHiddenForTest").set(null, name);
        } catch (ReflectiveOperationException e) {
            if (name != null) {
                System.out.println("[" + UNKROT + "] no DungeonLayout.rotationHiddenForTest on this jar");
            }
        }
    }

    private static String roomHere(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        return here < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{here});
    }

    /** Where a route node of {@code r} stands in the world, or null. */
    private static Vec3 realOf(SimAutoSecretTests.Room r, JsonObject node) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r.id()});
        try {
            Object frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(r.name(), cr[0], cr[1], cr[2]);
            return (Vec3) ModUnderTest.staticCall(COORDS, "toReal", new Class<?>[]{frame.getClass(), Vec3.class},
                    new Object[]{frame, new Vec3(node.get("x").getAsDouble(), node.get("y").getAsDouble(),
                            node.get("z").getAsDouble())});
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void setAotv(ClientGameTestContext ctx, boolean give) {
        ctx.runOnClient(mc -> serverAotv(mc, give));
        ctx.waitTicks(5);
    }

    /** Puts his Aspect of the Void in hotbar slot 0 or takes it away, on the sim server. */
    private static void serverAotv(Minecraft mc, boolean give) {
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var sp = server.getPlayerList().getPlayer(uuid);
            if (sp != null) {
                sp.getInventory().setItem(0, give ? (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                        "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class},
                        new Object[]{"ASPECT_OF_THE_VOID"}) : net.minecraft.world.item.ItemStack.EMPTY);
            }
        });
    }

    /** A new dungeon run for the route memory: an earlier case on this floor may have run the same room (Mines). */
    private static void freshRun(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset",
                new Class<?>[]{}, new Object[]{}));
    }

    /**
     * diagonal-short-1127 (killer560 11-27: "it keeps struggling to secret diagonal", then "the number for the node does
     * not matter"): a path-less route of {@code count} ROTATE nodes on separate blocks of one room, its start flag on node
     * {@code startIdx} (0-based), the rest a walk apart. Auto Secret enters at the start node; every other node, numbered
     * below or above it, must fire too (the warp across each walk gap), the start node exactly once, the route finish,
     * and the run memory must then hold every node as fired (the go-back guard). On origin the run ended at the last
     * number and the nodes before the start never fired.
     */
    private static void wrapCase(ClientGameTestContext ctx, String name, int count, int startIdx, Set<String> used) {
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            route = ctx.computeOnClient(mc -> spreadRoute(r, name, count, startIdx, -1));
            if (route != null) {
                room = r.name();
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                wrapCase(ctx, name, count, startIdx, used);
                return;
            }
            row(name, "FAIL|no reachable room on this floor has " + count + " standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        long mark = LogTap.mark();
        freshRun(ctx);
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        boolean finished = false;
        boolean gaveUp = false;
        for (int t = 0; t < 20 * 120 && !finished && !gaveUp && Boolean.TRUE.equals(started); t += 5) {
            ctx.waitTicks(5);
            for (String l : LogTap.since(mark)) {
                finished |= l.contains("[AutoSecret] route " + target + " finished");
                gaveUp |= l.contains("[AutoSecret] route " + target + " waits for a walk")
                        || l.contains("[AutoSecret] route " + target + ": the warp onto its next node failed")
                        || l.contains("[AutoSecret] route " + target + " stalled");
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        int[] fired = new int[count];
        for (String l : LogTap.since(mark)) {
            for (int k = 0; k < count; k++) {
                if (l.contains("[AutoRoutes] Node #" + (k + 1) + " ROTATE finished")) {
                    fired[k]++;
                }
            }
        }
        boolean all = true;
        for (int k = 0; k < count; k++) {
            all &= k == startIdx ? fired[k] == 1 : fired[k] >= 1;
        }
        Boolean memory = ctx.computeOnClient(mc -> {
            try {
                Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance");
                Object r = ModUnderTest.call(store, "forRoom", new Class<?>[]{String.class}, new Object[]{target});
                return (Boolean) Class.forName("com.killer560.hub.autoroutes.RouteRunMemory")
                        .getMethod("everyNodeFired", Class.forName("com.killer560.hub.autoroutes.Route")).invoke(null, r);
            } catch (Throwable e) {
                return false;   // origin has no such memory
            }
        });
        boolean pass = Boolean.TRUE.equals(started) && finished && !gaveUp && all && Boolean.TRUE.equals(memory);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + room + " (" + count + " nodes, start #" + (startIdx + 1)
                + "): started " + started + ", fired per node " + java.util.Arrays.toString(fired) + " (start once, every"
                + " other at least once), route finished " + finished + ", given up " + gaveUp
                + ", run memory has every node fired " + memory);
    }

    /**
     * goback-partial-1127 (killer560 11-27: "itll miss a secret and redo the whole room wasting a bunch of time"): four
     * ROTATE nodes a walk apart, #3 waiting for a secret that never comes (it lets go). The only route on the floor, so
     * Auto Secret reaches its endgame and goes back for the room's missing secrets: the go-back must name that one node,
     * warp onto it and run it alone - no other node fires again - and the route must finish. On origin the go-back
     * reruns the whole route from its start node.
     */
    private static void partialCase(ClientGameTestContext ctx, Set<String> used) {
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            route = ctx.computeOnClient(mc -> spreadRoute(r, PARTIAL, 4, 0, 2));
            if (route != null) {
                room = r.name();
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                partialCase(ctx, used);
                return;
            }
            row(PARTIAL, "FAIL|no reachable room on this floor has 4 standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        freshRun(ctx);
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.staticCall(TIMES, "resetForTest"));   // an earlier case's times for this room
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        int finishes = 0;
        long goBack = -1;
        boolean stopped = false;
        for (int t = 0; t < 20 * 180 && finishes < 2 && !stopped && Boolean.TRUE.equals(started); t += 5) {
            ctx.waitTicks(5);
            finishes = 0;
            List<String> lines = LogTap.since(mark);
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                if (l.contains("[AutoSecret] route " + target + " finished")) {
                    finishes++;
                }
                if (goBack < 0 && l.contains("[AutoSecret] endgame: " + target + " ended its route short")) {
                    goBack = i;
                }
            }
            stopped = !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        List<String> lines = LogTap.since(mark);
        int[] first = new int[4];
        int[] again = new int[4];
        boolean named = false;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            named |= goBack >= 0 && i > goBack && l.contains("going back for 1 node(s) of its route");
            for (int k = 0; k < 4; k++) {
                if (l.contains("[AutoRoutes] Node #" + (k + 1) + " ROTATE finished")) {
                    (goBack >= 0 && i > goBack ? again : first)[k]++;
                }
            }
        }
        boolean firstAll = first[0] >= 1 && first[1] >= 1 && first[2] >= 1 && first[3] >= 1;
        boolean onlyMissed = again[2] >= 1 && again[0] == 0 && again[1] == 0 && again[3] == 0;
        double[] timed = timedRuns(target);   // every leg of this route starts mid-way or is a go-back: none is a whole run
        boolean pass = Boolean.TRUE.equals(started) && firstAll && goBack >= 0 && named && onlyMissed && finishes >= 2
                && timed != null && timed[0] == 0;
        row(PARTIAL, (pass ? "PASS" : "FAIL") + "|route in " + room + " (4 nodes, #3 waits for a secret that never comes):"
                + " started " + started + ", first run fired " + java.util.Arrays.toString(first) + ", went back "
                + (goBack >= 0) + ", named only #3 " + named + ", go-back fired " + java.util.Arrays.toString(again)
                + " (want only #3), route finished " + finishes + " time(s), {runs timed, ticks} "
                + java.util.Arrays.toString(timed) + " (want none)");
    }

    /**
     * {@link #sealedRoute} without the shell and the stacked node, the wait on the warp: #1 start, #2 ETHERWARP waiting for
     * a secret that never comes, warping onto #3, then #4 and #5 a walk apart. The go-back names #2 alone; its landing in
     * #3 must not fire #3 (or anything else) again. On origin #3 fires a second time.
     */
    private static void carriedCase(ClientGameTestContext ctx, Set<String> used) {
        Map.Entry<String, JsonObject> pick = sealedPick(ctx, used);
        if (pick == null) {
            row(CARRIED, "FAIL|no reachable room on this floor fits the route");
            return;
        }
        String room = pick.getKey();
        JsonArray nodes = pick.getValue().getAsJsonArray("nodes");
        JsonObject warp = nodes.get(2).getAsJsonObject();
        JsonObject landed = nodes.get(3).getAsJsonObject();
        for (String k : new String[]{"awaitEnabled", "await", "amount"}) {
            warp.add(k, landed.remove(k));
        }
        nodes.remove(1);
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, pick.getValue()));
        long mark = LogTap.mark();
        freshRun(ctx);
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        int finishes = 0;
        boolean stopped = false;
        for (int t = 0; t < 20 * 180 && finishes < 2 && !stopped && Boolean.TRUE.equals(started); t += 5) {
            ctx.waitTicks(5);
            finishes = (int) LogTap.since(mark).stream()
                    .filter(l -> l.contains("[AutoSecret] route " + room + " finished")).count();
            stopped = !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        // A replayed node would fire on the go-back's landing, after the finish count: let it show.
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        List<String> lines = LogTap.since(mark);
        int[] first = new int[5];
        int[] again = new int[5];
        boolean back = false;
        boolean named = false;
        for (String l : lines) {
            back |= l.contains(room + " ended its route short");
            named |= back && l.contains("going back for 1 node(s) of its route");
            for (int k = 0; k < 5; k++) {
                if (l.contains("[AutoRoutes] Node #" + (k + 1) + " " + (k == 1 ? "ETHERWARP" : "ROTATE") + " finished")) {
                    (back ? again : first)[k]++;
                }
            }
        }
        boolean firstAll = true;
        for (int k = 0; k < 5; k++) {
            firstAll &= first[k] >= 1;
        }
        boolean only = again[1] >= 1 && again[0] + again[2] + again[3] + again[4] == 0;
        boolean pass = Boolean.TRUE.equals(started) && firstAll && back && named && only && finishes >= 2;
        row(CARRIED, (pass ? "PASS" : "FAIL") + "|route in " + room + " (#2 warps onto #3 and waits for a secret that never"
                + " comes): started " + started + ", first run fired " + java.util.Arrays.toString(first) + ", went back "
                + back + ", named only #2 " + named + ", go-back fired " + java.util.Arrays.toString(again)
                + " (want only #2), route finished " + finishes + " time(s)");
    }

    private static final java.util.regex.Pattern BEGINS = java.util.regex.Pattern.compile(
            "Node #4 ROTATE begins: player \\((-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+)\\)");
    /** The pocket node's block of the last {@link #sealedRoute}. */
    private static BlockPos sealedNode;

    /**
     * Six nodes: #1 start, #2 ROTATE and #3 ETHERWARP stacked on one block, #3 warping onto #4's block; #4 waits for a secret
     * that never comes; #5 and #6 a walk apart. Once he has left #4 its block is shut in a stone shell, so the go-back for
     * #4 can only land on the shell. The shell is opened when the go-back says it starts at the stack before (the dig or
     * boom of a real route). Passes when #2 and #3 ran again, #4 began on its own block and the route finished twice.
     */
    private static void sealedCase(ClientGameTestContext ctx, Set<String> used, int tries) {
        Map.Entry<String, JsonObject> pick = sealedPick(ctx, used);
        if (pick == null) {
            row(SEALED, "FAIL|no reachable room on this floor fits the six-node route (try " + (tries + 1) + ")");
            return;
        }
        String room = pick.getKey();
        JsonObject route = pick.getValue();
        BlockPos c = sealedNode;
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        long mark = LogTap.mark();
        freshRun(ctx);
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        int finishes = 0;
        long goBack = -1;
        boolean stopped = false;
        boolean shut = false;
        boolean opened = false;
        for (int t = 0; t < 20 * 180 && finishes < 2 && !stopped && Boolean.TRUE.equals(started); t++) {
            ctx.waitTicks(1);
            finishes = 0;
            boolean fourDone = false;
            boolean lead = false;
            List<String> lines = LogTap.since(mark);
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                finishes += l.contains("[AutoSecret] route " + target + " finished") ? 1 : 0;
                fourDone |= l.contains("[AutoRoutes] Node #4 ROTATE finished");
                lead |= l.contains("takes no warp - starting at #");
                if (goBack < 0 && l.contains(target + " ended its route short")) {
                    goBack = i;
                }
            }
            if (!shut && fourDone && ctx.computeOnClient(mc -> mc.player.blockPosition().distChessboard(c) > 4)) {
                shell(ctx, c, true);
                shut = true;
            }
            if (shut && !opened && lead) {
                shell(ctx, c, false);
                opened = true;
            }
            stopped = !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        List<String> lines = LogTap.since(mark);
        int[] first = new int[6];
        int[] again = new int[6];
        int far = 0;
        int onSpot = 0;
        int offSpot = 0;
        String began = "";
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            boolean back = goBack >= 0 && i > goBack;
            for (int k = 0; k < 6; k++) {
                if (l.contains("[AutoRoutes] Node #" + (k + 1) + " " + (k == 2 ? "ETHERWARP" : "ROTATE") + " finished")) {
                    (back ? again : first)[k]++;
                }
            }
            java.util.regex.Matcher s = STOP.matcher(l);
            far += back && s.find() && Integer.parseInt(s.group(1)) > 2 ? 1 : 0;
            java.util.regex.Matcher b = BEGINS.matcher(l);
            if (back && b.find()) {
                double d = new Vec3(Double.parseDouble(b.group(1)), Double.parseDouble(b.group(2)),
                        Double.parseDouble(b.group(3))).distanceTo(new Vec3(c.getX() + 0.5, c.getY() + 1, c.getZ() + 0.5));
                onSpot += d <= 1.0 ? 1 : 0;
                offSpot += d <= 1.0 ? 0 : 1;
                began += String.format(Locale.US, " %.2f", d);
            }
        }
        if (Boolean.TRUE.equals(started) && goBack >= 0 && far == 0 && tries < 2) {
            // The go-back's first warp still reached the node (the shell came late or a way in was missed): nothing to act on.
            System.out.println("[" + SEALED + "] " + room + ": the go-back reached the shut-in node, trying another room");
            shell(ctx, c, false);
            sealedCase(ctx, used, tries + 1);
            return;
        }
        boolean firstAll = true;
        for (int k = 0; k < 6; k++) {
            firstAll &= first[k] >= 1;
        }
        boolean lead = again[1] >= 1 && again[2] >= 1 && again[0] == 0 && again[4] == 0 && again[5] == 0;
        boolean pass = Boolean.TRUE.equals(started) && firstAll && goBack >= 0 && shut && far > 0 && opened && lead
                && onSpot >= 1 && offSpot == 0 && finishes >= 2;
        row(SEALED, (pass ? "PASS" : "FAIL") + "|route in " + room + ", #4 on " + c.toShortString() + ": started " + started
                + ", first run fired " + java.util.Arrays.toString(first) + ", went back " + (goBack >= 0) + ", shell shut "
                + shut + ", go-back landings >2 blocks off " + far + " (want 1+: the setup took), go-back started at the stack"
                + " before " + opened + ", go-back fired " + java.util.Arrays.toString(again) + " (want #2, #3, #4 only), #4"
                + " began on its block " + onSpot + " time(s), off it " + offSpot + " (blocks off:" + began
                + "), route finished " + finishes + " time(s)");
    }

    /** A room that fits {@link #sealedRoute} and its route (marked used), or null. */
    /** A room whose nodes a warp leads to from one another; without one on the floor, any whose blocks fit. */
    private static Map.Entry<String, JsonObject> sealedPick(ClientGameTestContext ctx, Set<String> used) {
        Map.Entry<String, JsonObject> led = pick(ctx, used, r -> sealedRoute(r, true));
        return led != null ? led : pick(ctx, used, r -> sealedRoute(r, false));
    }

    /** The look of one etherwarp from standing on {@code from} onto {@code to}, null without one. */
    private static Object warpLook(BlockPos from, BlockPos to) {
        double eye = (Double) ModUnderTest.staticCall(TELEPORT_UTILS, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
        return ModUnderTest.staticCall(TELEPORT_UTILS, "getEtherwarpDirection",
                new Class<?>[]{Vec3.class, BlockPos.class, double.class},
                new Object[]{new Vec3(from.getX() + 0.5, from.getY() + 1 + eye, from.getZ() + 0.5), to, 61.0});
    }

    /**
     * {start, first, second} of {@code others} that the run and its go-back reach by one warp each: the start from {@code b}
     * and back, the two last from {@code c} and from each other (the nearer one is taken first). Null when none are.
     */
    private static List<BlockPos> ledTo(List<BlockPos> others, BlockPos b, BlockPos c) {
        for (BlockPos s : others) {
            if (warpLook(b, s) == null || warpLook(s, b) == null) {
                continue;
            }
            for (BlockPos x : others) {
                for (BlockPos y : others) {
                    if (x != s && y != s && x != y && warpLook(c, x) != null && warpLook(c, y) != null
                            && warpLook(x, y) != null && warpLook(y, x) != null) {
                        return List.of(s, x, y);
                    }
                }
            }
        }
        return null;
    }

    private static Map.Entry<String, JsonObject> pick(ClientGameTestContext ctx, Set<String> used,
                                                      java.util.function.Function<SimAutoSecretTests.Room, JsonObject> maker) {
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            JsonObject route = ctx.computeOnClient(mc -> maker.apply(r));
            if (route != null) {
                used.add(r.name());
                return Map.entry(r.name(), route);
            }
        }
        if (!used.isEmpty()) {
            used.clear();   // the cases before took every room: one is run again
            return pick(ctx, used, maker);
        }
        return null;
    }

    /** The room's {whole runs timed, median ticks}, null on a jar that times none. */
    static double[] timedRuns(String room) {
        try {
            Object runs = getStatic(TIMES, "RUNS");
            double[] m = (double[]) ModUnderTest.call(runs, "median", new Class<?>[]{String.class}, new Object[]{room});
            return m == null ? new double[]{0, 0} : new double[]{m[1], m[0] * 20};
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Three ROTATE nodes on one block, the second waiting half a second: Auto Secret runs the route from its start node to its end, so the room
     * must hold one run of the ticks it took (its last node's run tick is in the log) and be priced at that time and its nodes' averaged. The same
     * route started again and stopped at its wait must leave both as they are.
     */
    private static void roomTimeCase(ClientGameTestContext ctx, Set<String> used) {
        Map.Entry<String, JsonObject> pick = pick(ctx, used, r -> spreadRoute(r, ROOMTIME, 1, 0, -1));
        if (pick == null) {
            row(ROOMTIME, "FAIL|no reachable room on this floor has a standable block in its main tile");
            return;
        }
        String room = pick.getKey();
        JsonArray nodes = pick.getValue().getAsJsonArray("nodes");
        for (int i = 0; i < 2; i++) {
            JsonObject n = nodes.get(0).deepCopy().getAsJsonObject();
            n.remove("start");
            if (i == 0) {
                n.addProperty("awaitEnabled", true);
                n.addProperty("await", "DELAY");
                n.addProperty("amount", 500);
            }
            nodes.add(n);
        }
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, pick.getValue()));
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.staticCall(TIMES, "resetForTest"));
        freshRun(ctx);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        boolean finished = false;
        for (int t = 0; t < 20 * 120 && !finished && Boolean.TRUE.equals(started); t++) {
            ctx.waitTicks(1);
            finished = LogTap.since(mark).stream().anyMatch(l -> l.contains("[AutoSecret] route " + room + " finished"));
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        int last = -1;
        for (String l : LogTap.since(mark)) {
            java.util.regex.Matcher m = LAST_TICK.matcher(l);
            last = m.find() ? Integer.parseInt(m.group(1)) : last;
        }
        double[] once = timedRuns(room);
        double[] price = ctx.computeOnClient(mc -> prices(room));
        String again = ctx.computeOnClient(mc -> startAgain(room));
        ctx.waitTicks(4);
        boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"300 score reached"}));
        ctx.waitTicks(2);
        double[] twice = timedRuns(room);
        boolean timed = once != null && once[0] == 1 && last >= 10 && once[1] >= last && once[1] <= last + 5;
        boolean priced = timed && price != null && Math.abs(price[0] - (once[1] / 20 + price[1]) / 2) < 0.03;
        boolean cut = running && twice != null && java.util.Arrays.equals(once, twice);
        row(ROOMTIME, (finished && timed && priced && cut ? "PASS" : "FAIL") + "|route in " + room + " finished " + finished
                + ", its last node began at run tick " + last + " (want 10+), {runs timed, ticks} " + java.util.Arrays.toString(once)
                + " (want one of that many ticks), {price, its nodes'} " + java.util.Arrays.toString(price) + " (want the time and"
                + " the nodes averaged); started again (" + again + ", running " + running + ") and stopped at its wait: "
                + java.util.Arrays.toString(twice) + " (want the same)");
    }

    private static final String TIMES = "com.killer560.hub.autoroutes.RouteTimes";
    private static final String EXEC = "com.killer560.hub.autoroutes.RouteExecutor";
    private static final java.util.regex.Pattern LAST_TICK = java.util.regex.Pattern.compile("Node #3 ROTATE begins: .*run tick (\\d+)");

    private static Object routeOf(String room) {
        return ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "forRoom",
                new Class<?>[]{String.class}, new Object[]{room});
    }

    /** {the room's route as it is priced, its nodes' price alone}. */
    private static double[] prices(String room) {
        try {
            Object route = routeOf(room);
            List<?> nodes = (List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{});
            return new double[]{(Double) dev.testkit.gametest.mod.Mod.staticCall(TIMES, "seconds", route),
                    (Double) dev.testkit.gametest.mod.Mod.staticCall(TIMES, "nodeSeconds", route, nodes)};
        } catch (Throwable t) {
            return null;
        }
    }

    /** Starts the room's route from its start node where he stands. */
    private static String startAgain(String room) {
        try {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{here});
            Object frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(room, cr[0], cr[1], cr[2]);
            Object route = routeOf(room);
            return "started " + dev.testkit.gametest.mod.Mod.staticCall(EXEC, "start", route, frame,
                    ((List<?>) ModUnderTest.call(route, "nodes", new Class<?>[]{}, new Object[]{})).get(0));
        } catch (Throwable t) {
            return "threw " + t;
        }
    }

    /**
     * {@link #sealedRoute} with #4's block shut in its shell before the run, so #3's warp has no landing look from #2/#3's
     * block. Passes when the route is left with "cannot aim its warp" 55-90 ticks after the hold began and #4 never fired;
     * origin held until Route Stall (10 s here) or his click.
     */
    private static void giveUpCase(ClientGameTestContext ctx, String name, Set<String> used, int tries) {
        Map.Entry<String, JsonObject> pick = sealedPick(ctx, used);
        if (pick == null) {
            row(name, "FAIL|no reachable room on this floor fits the six-node route");
            return;
        }
        String room = pick.getKey();
        BlockPos c = sealedNode;
        // A recorded landing names #3's target block; without one a warp into the shell has no target to hold for.
        JsonArray nodes = pick.getValue().getAsJsonArray("nodes");
        JsonObject four = nodes.get(3).getAsJsonObject();
        nodes.get(2).getAsJsonObject().addProperty("landing", String.format(Locale.US, "%.6f %.6f %.6f",
                four.get("x").getAsDouble(), four.get("y").getAsDouble() + 0.05, four.get("z").getAsDouble()));
        shell(ctx, c, true);
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, pick.getValue()));
        long mark = LogTap.mark();
        freshRun(ctx);
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        int held = -1;
        int left = -1;
        boolean stalled = false;
        boolean fourFired = false;
        boolean offStart = false;
        for (int t = 0; t < 20 * 60 && left < 0 && !stalled && !offStart && Boolean.TRUE.equals(started); t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                if (held < 0 && l.contains("[AutoRoutes] Etherwarp (node #3): no look from")) {
                    held = t;
                }
                if (left < 0 && l.contains("[AutoSecret] route " + room + ": a warp has had no landing look")) {
                    left = t;
                }
                offStart |= l.contains("[AutoSecret] " + room + ": landed off its start node")
                        || l.contains("[AutoSecret] " + room + ": could not warp to its start node");
                stalled |= l.contains("[AutoSecret] route " + room + " stalled");
                fourFired |= l.contains("[AutoRoutes] Node #4 ROTATE finished");
            }
        }
        int settled = 0;
        // Up to the next trip: a later step's own settle is not the give-up's.
        for (int t = 0; t < 20 && left >= 0 && !"TRAVEL".equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "phaseName"))); t++) {
            settled += settling(ctx) ? 1 : 0;
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        shell(ctx, c, false);
        if (offStart && tries < 2) {
            // No warp leads to this room's start node with the shell up: the scene never began.
            System.out.println("[" + name + "] " + room + ": no warp onto the start node, trying another room");
            giveUpCase(ctx, name, used, tries + 1);
            return;
        }
        int after = held >= 0 && left >= 0 ? left - held : -1;
        boolean pass = Boolean.TRUE.equals(started) && held >= 0 && after >= 55 && after <= 90 && !fourFired && !stalled
                && (!name.equals(LEFT) || settled <= SETTLE_LEFT);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + room + ", #4 shut in on " + c.toShortString() + ": started "
                + started + ", #3's warp held at tick " + held + ", route left for no landing look at tick " + left + " ("
                + after + " ticks after the hold, want 55-90), settle ticks after that " + settled + ", stalled instead "
                + stalled + ", #4 fired " + fourFired);
    }

    /** {@link #sealedCase}'s route; null when the room's main tile does not fit it. Client thread. */
    private static JsonObject sealedRoute(SimAutoSecretTests.Room r, boolean led) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r.id()});
        if (cr == null) {
            return null;
        }
        BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                new Object[]{r.mainTile()});
        List<BlockPos> spots = new ArrayList<>();
        for (int[] d : new int[][]{{0, 0}, {10, 10}, {-10, -10}, {10, -10}, {-10, 10}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}}) {
            BlockPos p = inTile(centre, Vec3.atCenterOf(centre).add(d[0], 0, d[1]));
            boolean apart = p != null;
            for (BlockPos o : spots) {
                apart &= p != null && p.distSqr(o) >= 36;
            }
            if (apart) {
                spots.add(p);
            }
        }
        // b warps onto c; every other node stands clear of c's shell.
        for (BlockPos c : spots) {
            List<BlockPos> rest = new ArrayList<>();
            for (BlockPos o : spots) {
                if (o != c && o.distChessboard(c) >= 6) {
                    rest.add(o);
                }
            }
            for (BlockPos b : rest) {
                Object look = warpLook(b, c);
                if (look == null || rest.size() < 4) {
                    continue;
                }
                List<BlockPos> others = new ArrayList<>(rest);
                others.remove(b);
                if (led && (others = ledTo(others, b, c)) == null) {
                    continue;
                }
                try {
                    Object frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                            .newInstance(r.name(), cr[0], cr[1], cr[2]);
                    float yaw = (Float) ModUnderTest.staticCall(COORDS, "toRelativeYaw",
                            new Class<?>[]{frame.getClass(), float.class},
                            new Object[]{frame, look.getClass().getMethod("yaw").invoke(look)});
                    float pitch = (Float) look.getClass().getMethod("pitch").invoke(look);
                    BlockPos[] at = {others.get(0), b, b, c, others.get(1), others.get(2)};
                    JsonArray nodes = new JsonArray();
                    for (int i = 0; i < 6; i++) {
                        Vec3 rel = (Vec3) ModUnderTest.staticCall(COORDS, "toRelative",
                                new Class<?>[]{frame.getClass(), Vec3.class},
                                new Object[]{frame, new Vec3(at[i].getX() + 0.5, at[i].getY() + 1, at[i].getZ() + 0.5)});
                        JsonObject node = new JsonObject();
                        node.addProperty("type", i == 2 ? "ETHERWARP" : "ROTATE");
                        node.addProperty("x", rel.x);
                        node.addProperty("y", rel.y);
                        node.addProperty("z", rel.z);
                        node.addProperty("yaw", i == 2 ? yaw : 0f);
                        node.addProperty("pitch", i == 2 ? pitch : 0f);
                        if (i == 0) {
                            node.addProperty("start", true);
                        }
                        if (i == 3) {
                            node.addProperty("awaitEnabled", true);
                            node.addProperty("await", "SECRET");
                            node.addProperty("amount", 1);
                        }
                        nodes.add(node);
                    }
                    JsonObject route = new JsonObject();
                    route.add("nodes", nodes);
                    sealedNode = c;
                    System.out.println("[" + SEALED + "] route for " + r.name() + ": #1 " + at[0].toShortString() + ", #2/#3 "
                            + b.toShortString() + ", #4 " + c.toShortString() + ", #5 " + at[4].toShortString() + ", #6 "
                            + at[5].toShortString());
                    return route;
                } catch (ReflectiveOperationException e) {
                    return null;
                }
            }
        }
        return null;
    }

    /** {@link #roofOver}'s shell round {@code node} put up, or its walls and roof taken away again (the floor stays).
     *  The floor is two thick: a warp from a basement under one layer lands on top of it, inside the shell. */
    private static void shell(ClientGameTestContext ctx, BlockPos node, boolean shut) {
        AtomicBoolean done = new AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var key = mc.level.dimension();
            server.execute(() -> {
                var level = server.getLevel(key);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dy = shut ? -2 : 0; dy <= 3; dy++) {
                            if (dy == 3 || Math.abs(dx) == 3 || Math.abs(dz) == 3 || dy < 0) {
                                level.setBlock(node.offset(dx, dy, dz), (shut ? net.minecraft.world.level.block.Blocks.STONE
                                        : net.minecraft.world.level.block.Blocks.AIR).defaultBlockState(), 3);
                            }
                        }
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
        System.out.println("[" + SEALED + "] shell round " + node.toShortString() + (shut ? " shut" : " opened"));
    }

    /**
     * afterblood-1203 (killer560 12-03: "it just entered blood with 307 score. it should have opened blood then gone to do
     * more secrets left after getting the 300"): Solo Dungeons Autopilot with the score calculator held at 305 from the
     * start and the Blood Key held, so it goes for the blood door first ("300 reached: the blood door"); the floor's only
     * route has three ROTATE nodes and no secret wait, so every node fires and nothing can be named as missed while the
     * room stays short. After the route's first run it must go back to that room once more ("the sweep's one more visit")
     * and fire its nodes again, and he must never stand in the blood room. Origin ends after the first run ("no node can
     * be named").
     *
     * <p>ZERO: the same run, but the route's one earlier run counted none of the room's secrets. It must still go there and
     * run the route; on origin the room was worth nothing from then on ("1 candidate(s), none worth score") in every run.
     */
    private static void afterBloodCase(ClientGameTestContext ctx, String name, Set<String> used) {
        boolean zero = ZERO.equals(name);
        // What an earlier case's run of a route in the same room taught would decide this one.
        ctx.runOnClient(mc -> forgetCoverage());
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || used.contains(r.name()) || !SimAutoSecretTests.pathsOut(r)
                    || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())) {
                continue;
            }
            // The route must stand by one of the room's secrets: the sweep does not go back for a route that has none.
            String spot = zero ? "" : ctx.computeOnClient(mc -> firstSecretSpot(r.name()));
            route = spot == null ? null : ctx.computeOnClient(mc -> spreadRoute(r, name, 3, 0, -1));
            if (route != null && zero) {
                SimAutoSecretTests.writeRoutes(ctx, Map.of(r.name(), route));
                if (!ctx.computeOnClient(mc -> learnsNothing(r))) {
                    route = null;   // the room's data decides: what a run counted is never asked
                    continue;
                }
                room = r.name();
                break;
            }
            if (route != null) {
                route.getAsJsonArray("nodes").get(0).getAsJsonObject().addProperty("landing", spot);
                room = r.name();
                break;
            }
        }
        if (room == null) {
            if (!used.isEmpty()) {
                used.clear();   // the cases before took every room: one is run again
                afterBloodCase(ctx, name, used);
                return;
            }
            row(name, "FAIL|no reachable room on this floor has 3 standable blocks 6+ apart in its main tile");
            return;
        }
        used.add(room);
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, route));
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO").getClass()},
                    new Object[]{ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO")});
            ModUnderTest.call(as, "setMode", new Class<?>[]{ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300").getClass()},
                    new Object[]{ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300")});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setDoPuzzles", false);
            ModUnderTest.set(as, "setAutoClearRooms", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
        });
        freshRun(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys", "onChat",
                new Class<?>[]{String.class}, new Object[]{"Tester has obtained Blood Key!"}));
        long mark = LogTap.mark();
        // 305 before the first decision: one taken on the floor's real score may open the blood door on the way ("blood
        // any time (Solo 300)"), and then no "300 reached: the blood door" step is left to see.
        ctx.waitFor(mc -> force305(), 200);
        ctx.runOnClient(mc -> {
            force305();
            ModUnderTest.staticCall(AS, "startAutopilot");
        });
        String target = room;
        int finishes = 0;
        long blood = -1;
        long sweep = -1;
        boolean inBlood = false;
        int held = 0;
        boolean stopped = false;
        for (int t = 0; t < 20 * 240 && finishes < (zero ? 1 : 2) && !stopped; t++) {
            ctx.waitTicks(1);
            held += Boolean.TRUE.equals(ctx.computeOnClient(mc -> force305())) ? 1 : 0;
            if (t % 5 != 0) {
                continue;
            }
            inBlood |= "BLOOD".equals(ctx.computeOnClient(SimApFix1123Tests::roomTypeHere));
            finishes = 0;
            List<String> lines = LogTap.since(mark);
            for (int i = 0; i < lines.size(); i++) {
                String l = lines.get(i);
                finishes += l.contains("[AutoSecret] route " + target + " finished") ? 1 : 0;
                if (blood < 0 && l.contains("300 reached: the blood door")) {
                    blood = i;
                }
                if (sweep < 0 && l.contains(target + " ended its route short") && l.contains("the sweep's one more visit")) {
                    sweep = i;
                }
            }
            stopped = t > 40 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        List<String> lines = LogTap.since(mark);
        int[] again = new int[3];
        int firstDone = -1;
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i);
            if (firstDone < 0 && l.contains("[AutoSecret] route " + target + " finished")) {
                firstDone = i;
            }
            for (int k = 0; k < 3; k++) {
                if (sweep >= 0 && i > sweep && l.contains("[AutoRoutes] Node #" + (k + 1) + " ROTATE finished")) {
                    again[k]++;
                }
            }
        }
        boolean refired = again[0] + again[1] + again[2] >= 1;
        boolean pass = held > 0 && firstDone >= 0 && !inBlood
                && (zero || blood >= 0 && firstDone > blood && sweep > firstDone && refired && finishes >= 2);
        row(name, (pass ? "PASS" : "FAIL") + "|route in " + room + " (3 nodes, no waits): calculator held at 305 on "
                + held + " tick(s); blood door step " + (blood >= 0) + " (line " + blood + "), first run finished at line "
                + firstDone + ", the sweep went back " + (sweep >= 0) + " (line " + sweep + "), nodes fired again "
                + java.util.Arrays.toString(again) + ", route finished " + finishes + " time(s), stood in the blood room "
                + inBlood);
    }

    private static void forgetCoverage() {
        String cov = "autoroutes.SecretCoverage";
        dev.testkit.gametest.mod.Mod.call(dev.testkit.gametest.mod.Mod.field(cov, "LEARNED"), "clearForTest");
        ((Map<?, ?>) dev.testkit.gametest.mod.Mod.field(cov, "CACHE")).clear();
    }

    /** One run of {@code r}'s written route that counted nothing is recorded; false when the room's data decides instead. */
    private static boolean learnsNothing(SimAutoSecretTests.Room r) {
        String cov = "autoroutes.SecretCoverage";
        Object store = ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance");
        Object route = ModUnderTest.call(store, "forRoom", new Class<?>[]{String.class}, new Object[]{r.name()});
        dev.testkit.gametest.mod.Mod.staticCall(cov, "learn", r.name(), route, r.unfound(), 0);
        return (Integer) dev.testkit.gametest.mod.Mod.staticCall(cov, "covered", r.name(), route, r.unfound()) == 0;
    }

    /** "x y z" (room-relative) of one secret of a room whose bundled spots are its whole secret count, or null. */
    private static String firstSecretSpot(String name) {
        try {
            Object entry = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName",
                    new Class<?>[]{String.class}, new Object[]{name});
            Object sc = entry == null ? null : entry.getClass().getField("secretCoords").get(entry);
            List<Object> spots = new ArrayList<>();
            for (String kind : List.of("chest", "wither", "item", "bat")) {
                Object ps = sc == null ? null : sc.getClass().getField(kind).get(sc);
                if (ps != null) {
                    spots.addAll((List<?>) ps);
                }
            }
            if (spots.isEmpty() || spots.size() != (Integer) entry.getClass().getField("secrets").get(entry)) {
                return null;
            }
            Object p = spots.get(0);
            return (p.getClass().getField("x").getInt(p) + 0.5) + " " + p.getClass().getField("y").getInt(p) + " "
                    + (p.getClass().getField("z").getInt(p) + 0.5);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** The calculator's last result held at 305 (it recalculates about once a second); false while it has none. */
    static boolean force305() {
        try {
            Class<?> f = Class.forName("com.killer560.hub.scorecalc.ScoreCalculatorFeature");
            java.lang.reflect.Field last = f.getDeclaredField("lastResult");
            last.setAccessible(true);
            Object r = last.get(null);
            if (r == null) {
                return false;
            }
            java.lang.reflect.RecordComponent[] comps = r.getClass().getRecordComponents();
            Object[] vals = new Object[comps.length];
            Class<?>[] types = new Class<?>[comps.length];
            for (int i = 0; i < comps.length; i++) {
                types[i] = comps[i].getType();
                vals[i] = comps[i].getAccessor().invoke(r);
            }
            if ((Integer) vals[0] >= 300) {
                return true;
            }
            vals[0] = 305;
            java.lang.reflect.Constructor<?> c = r.getClass().getDeclaredConstructor(types);
            c.setAccessible(true);
            last.set(null, c.newInstance(vals));
            return true;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** The map type of the room he stands in ("" off the map). */
    private static String roomTypeHere(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int cur = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        for (Object r : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "rooms")) {
            if ((Integer) ModUnderTest.call(r, "room", new Class<?>[]{}, new Object[]{}) == cur) {
                return (String) ModUnderTest.call(r, "type", new Class<?>[]{}, new Object[]{});
            }
        }
        return "";
    }

    /** {@code count} ROTATE nodes on standable blocks 6+ apart in the room's main tile, start flag on {@code startIdx}. */
    static JsonObject spreadRoute(SimAutoSecretTests.Room r, String name, int count, int startIdx,
                                          int awaitIdx) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r.id()});
        if (cr == null) {
            return null;
        }
        BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                new Object[]{r.mainTile()});
        BlockPos a = inTile(centre, Vec3.atCenterOf(centre));
        if (a == null) {
            return null;
        }
        double eye = (Double) ModUnderTest.staticCall(TELEPORT_UTILS, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
        List<BlockPos> others = new ArrayList<>();
        // More than four nodes rarely fit six blocks apart: they may stand three apart, on more candidates.
        int apartSqr = count > 4 ? 9 : 36;
        List<int[]> spots = new ArrayList<>(List.of(new int[][]{{10, 10}, {-10, -10}, {10, -10}, {-10, 10}, {8, 0}, {-8, 0},
                {0, 8}, {0, -8}}));
        if (count > 4) {
            spots.addAll(List.of(new int[][]{{4, 4}, {-4, -4}, {4, -4}, {-4, 4}, {12, 0}, {-12, 0}, {0, 12}, {0, -12},
                    {4, 0}, {-4, 0}, {0, 4}, {0, -4}}));
        }
        for (int[] d : spots) {
            BlockPos c = inTile(centre, Vec3.atCenterOf(centre).add(d[0], 0, d[1]));
            boolean apart = c != null && c.distSqr(a) >= apartSqr;
            for (BlockPos o : others) {
                apart &= c != null && c.distSqr(o) >= apartSqr;
            }
            if (apart && others.size() < count - 1 && ModUnderTest.staticCall(TELEPORT_UTILS, "getEtherwarpDirection",
                    new Class<?>[]{Vec3.class, BlockPos.class, double.class},
                    new Object[]{new Vec3(a.getX() + 0.5, a.getY() + 1 + eye, a.getZ() + 0.5), c, 61.0}) != null) {
                others.add(c);
            }
        }
        if (others.size() < count - 1) {
            return null;
        }
        try {
            Object frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(r.name(), cr[0], cr[1], cr[2]);
            JsonArray nodes = new JsonArray();
            StringBuilder where = new StringBuilder();
            int o = 0;
            for (int i = 0; i < count; i++) {
                BlockPos p = i == startIdx ? a : others.get(o++);
                Vec3 rel = (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                        new Object[]{frame, new Vec3(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5)});
                JsonObject node = new JsonObject();
                node.addProperty("type", "ROTATE");
                node.addProperty("x", rel.x);
                node.addProperty("y", rel.y);
                node.addProperty("z", rel.z);
                node.addProperty("yaw", 0f);
                node.addProperty("pitch", 0f);
                if (i == startIdx) {
                    node.addProperty("start", true);
                }
                if (i == awaitIdx) {
                    node.addProperty("awaitEnabled", true);
                    node.addProperty("await", "SECRET");
                    node.addProperty("amount", 1);
                }
                nodes.add(node);
                where.append(" #").append(i + 1).append(i == startIdx ? "(start)" : "").append(' ').append(p.toShortString());
            }
            JsonObject route = new JsonObject();
            route.add("nodes", nodes);
            System.out.println("[" + name + "] route for " + r.name() + ":" + where);
            return route;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    /** The Autopilot's {@code candidates} arguments on this floor from where he stands: layout, rooms, map distances, score state, the method. */
    @SuppressWarnings("unchecked")
    private static Object[] planArgs() throws ReflectiveOperationException {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        List<Object> rooms = (List<Object>) ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "rooms");
        Map<Integer, Integer> dist = new HashMap<>();
        for (Object r : rooms) {
            int id = (Integer) ModUnderTest.call(r, "room", new Class<?>[]{}, new Object[]{});
            List<?> path = id == here ? List.of(1) : (List<?>) ModUnderTest.staticCall(
                    "com.killer560.hub.livemap.autoclear.DungeonMapPathfinder", "findPath",
                    new Class<?>[]{layout.getClass(), int.class, int.class, boolean.class},
                    new Object[]{layout, here, id, true});
            if (path != null) {
                dist.put(id, path.size() - 1);
            }
        }
        Object state = ModUnderTest.staticCall(AP, "scoreState", new Class<?>[]{layout.getClass(), List.class},
                new Object[]{layout, rooms});
        java.lang.reflect.Method cands = null;
        for (java.lang.reflect.Method m : Class.forName(AP).getDeclaredMethods()) {
            if (m.getName().equals("candidates")) {
                cands = m;
            }
        }
        cands.setAccessible(true);
        return new Object[]{layout, rooms, dist, state, cands};
    }

    private static void coverageCase(ClientGameTestContext ctx) {
        // {room, route} for the first room whose bundled spots are its whole secret count and one lies 14+ blocks off the rest
        Object[] pick = ctx.computeOnClient(SimApFix1123Tests::coveragePick);
        if (pick[1] == null) {
            row(COVERAGE, "FAIL|" + pick[0]);
            return;
        }
        String room = (String) pick[0];
        SimAutoSecretTests.writeRoutes(ctx, Map.of(room, (JsonObject) pick[1]));
        try {
            row(COVERAGE, ctx.computeOnClient(mc -> coverageJudge(room, (Integer) pick[2])));
        } finally {
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
        }
    }

    @SuppressWarnings("unchecked")
    private static Object[] coveragePick(Minecraft mc) {
        try {
            Object[] a = planArgs();
            int here = (Integer) ModUnderTest.call(a[0], "currentRoom", new Class<?>[]{}, new Object[]{});
            String preBlood = SimAutoSecretTests.preBloodName(mc);
            StringBuilder seen = new StringBuilder();
            for (Object r : (List<Object>) a[1]) {
                String name = (String) ModUnderTest.call(r, "name", new Class<?>[]{}, new Object[]{});
                String type = (String) ModUnderTest.call(r, "type", new Class<?>[]{}, new Object[]{});
                int id = (Integer) ModUnderTest.call(r, "room", new Class<?>[]{}, new Object[]{});
                int total = (Integer) ModUnderTest.call(r, "secrets", new Class<?>[]{}, new Object[]{});
                int unfound = (Integer) ModUnderTest.call(r, "unfound", new Class<?>[]{}, new Object[]{});
                if (total < 2 || unfound != total || id == here || !((Map<Integer, Integer>) a[2]).containsKey(id)
                        || "Unknown".equals(name) || name.equals(preBlood)
                        || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(type.toUpperCase(Locale.ROOT))) {
                    continue;
                }
                Object entry = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName",
                        new Class<?>[]{String.class}, new Object[]{name});
                Object sc = entry == null ? null : entry.getClass().getField("secretCoords").get(entry);
                if (sc == null) {
                    continue;
                }
                List<int[]> spots = new ArrayList<>();
                for (String kind : List.of("chest", "wither", "item", "bat")) {
                    List<Object> ps = (List<Object>) sc.getClass().getField(kind).get(sc);
                    for (Object p : ps == null ? List.<Object>of() : ps) {
                        spots.add(new int[]{p.getClass().getField("x").getInt(p), p.getClass().getField("y").getInt(p),
                                p.getClass().getField("z").getInt(p)});
                    }
                }
                seen.append(' ').append(name).append(' ').append(spots.size()).append('/').append(total);
                if (spots.size() != total) {
                    continue;
                }
                int skip = -1;
                double best = 0;
                for (int i = 0; i < spots.size(); i++) {
                    double min = Double.MAX_VALUE;
                    for (int j = 0; j < spots.size(); j++) {
                        if (j != i) {
                            int[] s = spots.get(i);
                            int[] t = spots.get(j);
                            min = Math.min(min, Math.sqrt(Math.pow(s[0] - t[0], 2) + Math.pow(s[1] - t[1], 2)
                                    + Math.pow(s[2] - t[2], 2)));
                        }
                    }
                    if (min > best) {
                        best = min;
                        skip = i;
                    }
                }
                if (best < 14) {
                    continue;
                }
                // A node standing on each other spot: within reach of every kind (a bat within 10, an item within 3).
                JsonArray nodes = new JsonArray();
                for (int i = 0; i < spots.size(); i++) {
                    if (i != skip) {
                        JsonObject node = new JsonObject();
                        node.addProperty("type", "ROTATE");
                        node.addProperty("x", spots.get(i)[0] + 0.5);
                        node.addProperty("y", spots.get(i)[1] + 1.0);
                        node.addProperty("z", spots.get(i)[2] + 0.5);
                        node.addProperty("yaw", 0f);
                        node.addProperty("pitch", 0f);
                        if (nodes.isEmpty()) {
                            node.addProperty("start", true);
                        }
                        nodes.add(node);
                    }
                }
                JsonObject route = new JsonObject();
                route.add("nodes", nodes);
                int[] s = spots.get(skip);
                System.out.println("[" + COVERAGE + "] " + name + ": " + total + " secrets, route leaves out " + s[0] + "," + s[1]
                        + "," + s[2] + " (" + String.format(Locale.US, "%.1f", best) + " blocks from the rest)");
                return new Object[]{name, route, total};
            }
            return new Object[]{"no reachable unfound room with whole bundled spots and one 14+ blocks apart:" + seen, null};
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            return new Object[]{"threw " + t, null};
        }
    }

    @SuppressWarnings("unchecked")
    private static String coverageJudge(String room, int total) {
        try {
            Object[] a = planArgs();
            Set<String> none = new HashSet<>();
            Object gainOf = null;
            for (Object c : (List<Object>) ((java.lang.reflect.Method) a[4]).invoke(null, a[0], a[1], a[2], none, none, none,
                    a[3], false)) {
                String kind = String.valueOf(ModUnderTest.call(c, "kind", new Class<?>[]{}, new Object[]{}));
                if (room.equals(ModUnderTest.call(c, "room", new Class<?>[]{}, new Object[]{}))
                        && (kind.equals("SECRET") || kind.equals("EXPLORE"))) {
                    gainOf = ModUnderTest.call(c, "gain", new Class<?>[]{}, new Object[]{});
                }
            }
            if (gainOf == null) {
                return "FAIL|no SECRET/EXPLORE candidate for " + room + " with its route saved";
            }
            double gain = (Double) gainOf;
            Class<?>[] sig = {a[3].getClass(), int.class, boolean.class};
            String score = "com.killer560.hub.autosecret.AutopilotScore";
            double want = (Double) ModUnderTest.staticCall(score, "secretGain", sig, new Object[]{a[3], total - 1, false});
            double all = (Double) ModUnderTest.staticCall(score, "secretGain", sig, new Object[]{a[3], total, false});
            if (Math.abs(want - all) < 1e-9) {
                return "FAIL|this run's score state does not tell " + (total - 1) + " secrets from " + total + " (" + want + ")";
            }
            boolean pass = Math.abs(gain - want) < 1e-9;
            return (pass ? "PASS" : "FAIL") + "|" + room + " candidate worth " + gain + "; " + (total - 1) + " of " + total
                    + " secrets = " + want + ", all " + total + " = " + all;
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            return "FAIL|threw " + t;
        }
    }

    /** Two candidate lists from the Autopilot on this floor: as is, and with the first one's trip failed from here. */
    @SuppressWarnings("unchecked")
    private static String holdCase(Minecraft mc) {
        try {
            if (getStatic(AS, "noPathTargets") == null) {
                return "FAIL|this jar has no no-path hold (AutoSecretFeature.noPathTargets)";
            }
            // Clears make every mob room a candidate from the entrance (no saved routes in the sandbox, unknown rooms
            // behind doors not yet opened): the floor needs two or more for the hold to be judged at all.
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
            Object[] a = planArgs();
            Object layout = a[0];
            List<Object> rooms = (List<Object>) a[1];
            Map<Integer, Integer> dist = (Map<Integer, Integer>) a[2];
            Object state = a[3];
            java.lang.reflect.Method cands = (java.lang.reflect.Method) a[4];
            Set<String> none = new HashSet<>();
            setStatic(AS, "noPathFrom", null);
            ((Set<String>) getStatic(AS, "noPathTargets")).clear();
            List<String> first = keys((List<Object>) cands.invoke(null, layout, rooms, dist, none, none, none, state, false));
            if (first.size() < 2) {
                return "FAIL|only " + first.size() + " candidate(s) on this floor: " + first;
            }
            String failed = first.get(0);
            // As tripFailed records it: the block he stands on, the target that found no warp chain from it.
            setStatic(AS, "noPathFrom", mc.player.blockPosition());
            ((Set<String>) getStatic(AS, "noPathTargets")).add(failed);
            List<String> held = keys((List<Object>) cands.invoke(null, layout, rooms, dist, none, none, none, state, false));
            ((Set<String>) getStatic(AS, "noPathTargets")).addAll(first);
            List<String> allHeld = keys((List<Object>) cands.invoke(null, layout, rooms, dist, none, none, none, state, false));
            setStatic(AS, "noPathFrom", mc.player.blockPosition().above(5));
            List<String> moved = keys((List<Object>) cands.invoke(null, layout, rooms, dist, none, none, none, state, false));
            setStatic(AS, "noPathFrom", null);
            ((Set<String>) getStatic(AS, "noPathTargets")).clear();
            // The failed trip's log line: "trip failed:", never "done".
            Object cand = ((List<Object>) cands.invoke(null, layout, rooms, dist, none, none, none, state, false)).get(0);
            long mark = LogTap.mark();
            setStatic(AP, "current", cand);
            setStatic(AP, "currentStartMs", System.currentTimeMillis() - 2500);
            setStatic(AP, "currentFailed", true);
            java.lang.reflect.Method close = Class.forName(AP).getDeclaredMethod("closeCurrent");
            close.setAccessible(true);
            close.invoke(null);
            String line = "";
            for (String l : LogTap.since(mark)) {
                if (l.contains("[Autopilot] ") && l.contains(String.valueOf(ModUnderTest.call(cand, "room",
                        new Class<?>[]{}, new Object[]{})))) {
                    line = l.substring(l.indexOf("[Autopilot]"));
                }
            }
            boolean pass = !held.contains(failed) && held.size() == first.size() - 1 && allHeld.equals(first)
                    && moved.equals(first) && line.contains("trip failed:") && !line.contains(" done ");
            return (pass ? "PASS" : "FAIL") + "|candidates " + first + "; with " + failed + "'s trip failed from here "
                    + held + " (want it left out); with every one failed from here " + allHeld + " (want all kept); after he"
                    + " moved " + moved + " (want all back); failed trip logged as: " + line;
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            return "FAIL|threw " + t;
        } finally {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
        }
    }

    private static List<String> keys(List<Object> cands) {
        List<String> out = new ArrayList<>();
        for (Object c : cands) {
            out.add(String.valueOf(ModUnderTest.call(c, "room", new Class<?>[]{}, new Object[]{})));
        }
        return out;
    }

    /** A two-node path-less route in one reachable room, with a walk between the nodes; Auto Secret runs it. */
    private static String lastWalkRoom;
    /** Rooms the near case already used (its own tries, and the plain case's room). */
    private static final Set<String> nearTried = new HashSet<>();

    private static void walkCase(ClientGameTestContext ctx, String name, String skipRoom) {
        boolean near = name.equals(WALK_NEAR);
        boolean go = name.equals(WALK_GO);
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        standSomewhere(ctx);
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        String room = null;
        JsonObject route = null;
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        rooms.sort((a, b) -> Integer.compare(b.unfound(), a.unfound()));
        for (SimAutoSecretTests.Room r : rooms) {
            if (!r.reachable() || r.id() == here || r.unfound() <= 0 || r.name().equals("Unknown") || r.name().equals(preBlood)
                    || !SimAutoSecretTests.pathsOut(r) || List.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE").contains(r.type())
                    || r.name().equals(skipRoom) || ((near || go) && nearTried.contains(r.name()))) {
                continue;
            }
            route = ctx.computeOnClient(mc -> twoNodeRoute(r));
            if (route != null) {
                room = r.name();
                break;
            }
        }
        if (room == null) {
            if (!go) {
                row(name, "FAIL|no reachable room on this floor has two standable blocks 6+ apart in its main tile");
            }
            return;
        }
        lastWalkRoom = room;
        BlockPos goal = lastWalkNode;
        if (near) {
            roofOver(ctx, goal);
        }
        Map<String, JsonObject> routes = new HashMap<>();
        routes.put(room, route);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        long mark = LogTap.mark();
        // go: what left, in order (use, shift, up, end = the client tick's end), and "still" after a tick he stood before the gap.
        List<String> wire = java.util.Collections.synchronizedList(new ArrayList<>());
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> tap = dev.testkit.harness.PacketTrace.tap;
        if (go) {
            ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = p -> {
                if (tap != null) {
                    tap.accept(p);
                }
                if (p instanceof net.minecraft.network.protocol.game.ServerboundClientTickEndPacket) {
                    wire.add("end");
                } else if (p instanceof net.minecraft.network.protocol.game.ServerboundUseItemPacket) {
                    wire.add("use");
                } else if (p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket in) {
                    wire.add(in.input().shift() ? "shift" : "up");
                }
            });
        }
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
        String target = room;
        boolean warped = false;
        boolean second = false;
        boolean finished = false;
        boolean gaveUp = false;
        int farRetries = 0;
        int farStops = 0;
        String far = "";
        // arstall-1202: still ticks before the warp onto the node (his Pipes stood 10 for nothing).
        int waited = 0;
        for (int t = 0; t < 20 * 90 && !finished && !gaveUp && Boolean.TRUE.equals(started); t++) {
            ctx.waitTicks(1);
            if (!warped && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autoroutes.RouteExecutor", "awaitingWalk") && mc.player.onGround()
                    && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1.0E-4)) {
                waited++;
                wire.add("still");
            }
            for (String l : LogTap.since(mark)) {
                warped |= l.contains("[AutoSecret] route " + target + ": its next node needs a walk - warping onto it");
                second |= l.contains("[AutoRoutes] Node #2 ROTATE finished");
                finished |= l.contains("[AutoSecret] route " + target + " finished");
                gaveUp |= l.contains("[AutoSecret] route " + target + " waits for a walk")
                        || l.contains("[AutoSecret] route " + target + ": the warp onto its next node failed");
            }
            if (near) {
                // Counted over the whole log so far each time: the last pass's counts stand.
                farRetries = 0;
                farStops = 0;
                for (String l : LogTap.since(mark)) {
                    java.util.regex.Matcher m = RETRY.matcher(l);
                    if (m.find() && Math.max(Math.abs(Integer.parseInt(m.group(1)) - goal.getX()), Math.max(
                            Math.abs(Integer.parseInt(m.group(2)) - 1 - goal.getY()),
                            Math.abs(Integer.parseInt(m.group(3)) - goal.getZ()))) > 2) {
                        farRetries++;
                        far = l.substring(l.indexOf("walk gap"));
                    }
                    java.util.regex.Matcher s = STOP.matcher(l);
                    if (s.find() && Integer.parseInt(s.group(1)) > 2) {
                        farStops++;
                        far = l.substring(l.indexOf("walk gap"));
                    }
                }
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
        if (go) {
            ctx.runOnClient(mc -> dev.testkit.harness.PacketTrace.tap = tap);
            int still = wire.indexOf("still");
            List<String> after = still < 0 ? List.of() : wire.subList(still, wire.size());
            int use = after.indexOf("use");
            goTicks = use < 0 ? -1 : 1 + java.util.Collections.frequency(after.subList(0, use), "end");
            goSneak = still >= 0 && wire.subList(0, still).lastIndexOf("shift") > wire.subList(0, still).lastIndexOf("up");
            System.out.println("[" + WALK_GO + "] route in " + room + ": started " + started + ", warped onto the walk node " + warped
                    + ", node #2 fired " + second + ", route finished " + finished + "; from the still tick on: "
                    + after.subList(0, Math.min(after.size(), 24)));
            return;
        }
        if (near && farRetries + farStops == 0 && finished && nearTried.size() < 3) {
            // The warp still reached the node inside its shell (a way in the shell missed): the setup did not take, so the
            // feature had nothing to act on. Another room, at most three.
            System.out.println("[" + WALK_NEAR + "] " + room + ": the warp reached the boxed-in node, trying another room");
            nearTried.add(room);
            walkCase(ctx, name, null);
            return;
        }
        if (near) {
            // The feature acted: a landing more than 2 blocks off the goal was seen (a stop or a retry), and none warped again.
            boolean ok = Boolean.TRUE.equals(started) && warped && farRetries + farStops > 0 && farRetries == 0;
            row(name, (ok ? "PASS" : "FAIL") + "|route in " + room + ", walk node " + goal.toShortString() + " boxed in:"
                    + " started " + started + ", warped onto it " + warped + ", landings >2 blocks off that warped again "
                    + farRetries + " (want 0), that stopped there " + farStops + ", route finished " + finished + ", given up "
                    + gaveUp + "; last: " + far);
            return;
        }
        boolean pass = Boolean.TRUE.equals(started) && warped && second && finished && !gaveUp && waited >= 1 && waited <= 4;
        row(WALK, (pass ? "PASS" : "FAIL") + "|route in " + room + " (start node, then a node across the room): started "
                + started + ", warped onto the walk node " + warped + " after " + waited + " still tick(s) (4 allowed), node #2 fired " + second + ", route finished "
                + finished + ", given up " + gaveUp);
    }

    /** Start node on one standable block of the room's main tile, a second node on one 6+ blocks away. Client thread. */
    private static JsonObject twoNodeRoute(SimAutoSecretTests.Room r) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r.id()});
        if (cr == null) {
            return null;
        }
        BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                new Object[]{r.mainTile()});
        BlockPos a = inTile(centre, Vec3.atCenterOf(centre));
        BlockPos b = null;
        // The walk node is one a single etherwarp from the start node reaches: the case is the warp onto it, not the
        // planner's room search (Flags' 17.7-block pick timed out there, mine3 11-23).
        double eye = (Double) ModUnderTest.staticCall(TELEPORT_UTILS, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
        for (int[] d : new int[][]{{10, 10}, {-10, -10}, {10, -10}, {-10, 10}, {8, 0}, {-8, 0}, {0, 8}, {0, -8}}) {
            BlockPos c = a == null ? null : inTile(centre, Vec3.atCenterOf(centre).add(d[0], 0, d[1]));
            if (c != null && c.distSqr(a) >= 36 && (b == null || c.distSqr(a) > b.distSqr(a))
                    && ModUnderTest.staticCall(TELEPORT_UTILS, "getEtherwarpDirection",
                    new Class<?>[]{Vec3.class, BlockPos.class, double.class},
                    new Object[]{new Vec3(a.getX() + 0.5, a.getY() + 1 + eye, a.getZ() + 0.5), c, 61.0}) != null) {
                b = c;
            }
        }
        if (a == null || b == null) {
            return null;
        }
        lastWalkNode = b;
        try {
            Object frame = Class.forName(FRAME).getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(r.name(), cr[0], cr[1], cr[2]);
            JsonArray nodes = new JsonArray();
            for (BlockPos p : new BlockPos[]{a, b}) {
                Vec3 rel = (Vec3) ModUnderTest.staticCall(COORDS, "toRelative", new Class<?>[]{frame.getClass(), Vec3.class},
                        new Object[]{frame, new Vec3(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5)});
                JsonObject node = new JsonObject();
                node.addProperty("type", "ROTATE");
                node.addProperty("x", rel.x);
                node.addProperty("y", rel.y);
                node.addProperty("z", rel.z);
                node.addProperty("yaw", 0f);
                node.addProperty("pitch", 0f);
                if (p == a) {
                    node.addProperty("start", true);
                }
                nodes.add(node);
            }
            JsonObject route = new JsonObject();
            route.add("nodes", nodes);
            System.out.println("[" + WALK + "] route for " + r.name() + ": start node on " + a.toShortString()
                    + ", walk node on " + b.toShortString() + String.format(Locale.US, " (%.1f apart)", Math.sqrt(a.distSqr(b))));
            return route;
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static final java.util.regex.Pattern RETRY = java.util.regex.Pattern.compile(
            "walk gap warp landed at (-?\\d+), (-?\\d+), (-?\\d+), not on .* - warping again");
    private static final java.util.regex.Pattern STOP = java.util.regex.Pattern.compile(
            "walk gap warp landed at -?\\d+, -?\\d+, -?\\d+, (\\d+) block\\(s\\) off");

    /** A closed 7x7 stone shell round {@code node}: walls 3 blocks out from y-1 to y+3, a roof at y+3 and a floor at y-1
     *  (all of it: a node over the void or water was reached from under it, Bridges and Mines). The node keeps its two blocks of headroom
     *  (still a block to stand on) but no line reaches it, so the nearest landing is the roof, 3 blocks off. */
    private static void roofOver(ClientGameTestContext ctx, BlockPos node) {
        AtomicBoolean done = new AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var key = mc.level.dimension();
            server.execute(() -> {
                var level = server.getLevel(key);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        for (int dy = -1; dy <= 3; dy++) {
                            BlockPos at = node.offset(dx, dy, dz);
                            if (dy == 3 || Math.abs(dx) == 3 || Math.abs(dz) == 3 || dy == -1) {
                                level.setBlock(at, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                            }
                        }
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
        ctx.waitTicks(10);
        System.out.println("[" + WALK_NEAR + "] roofed over " + node.toShortString() + " (closed 7x7 shell, roof y+3)");
    }

    private static BlockPos inTile(BlockPos centre, Vec3 near) {
        return (BlockPos) ModUnderTest.staticCall(TELEPORT_UTILS, "etherwarpableInTile",
                new Class<?>[]{BlockPos.class, Vec3.class}, new Object[]{centre, near});
    }

    private static Object getStatic(String cls, String field) {
        try {
            java.lang.reflect.Field f = Class.forName(cls).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            return null;
        }
    }

    private static void setStatic(String cls, String field, Object value) throws ReflectiveOperationException {
        java.lang.reflect.Field f = Class.forName(cls).getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, value);
    }

    /** {@code result} is "PASS|detail" or "FAIL|detail". */
    /** Secrets still worth score in his 11-29 F7 state: 6 on a fresh run, all 18 left while sweeping. */
    private static int usefulNow() {
        Class<?>[] sig = new Class<?>[11];
        java.util.Arrays.fill(sig, int.class);
        sig[0] = String.class;
        try {
            Object state = dev.testkit.gametest.mod.Mod.cls("autosecret.AutopilotScore$State").getConstructor(sig)
                    .newInstance("F7", 33, 30, 58, 40, 9, 0, 0, 100, 274, 5);
            return (Integer) dev.testkit.gametest.mod.Mod.staticCall("autosecret.AutopilotScore", "usefulSecrets", state);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static String leftoverCase() {
        String score = "com.killer560.hub.autosecret.AutopilotScore";
        int fresh = usefulNow();
        // What a pilot run at 300 with a trap room left out leaves behind.
        ModUnderTest.staticCall(score, "setSweep", new Class<?>[]{boolean.class}, new Object[]{true});
        ModUnderTest.staticCall(score, "setUndone", new Class<?>[]{int.class}, new Object[]{5});
        int left = usefulNow();
        if (fresh != 6 || left <= fresh) {
            return "FAIL|premise: useful secrets " + fresh + " fresh, " + left + " with a pilot run's leftovers";
        }
        if (!(Boolean) ModUnderTest.staticCall(AS, "start")) {
            return "FAIL|plain Auto Secret did not start";
        }
        boolean sweeping = (Boolean) ModUnderTest.staticCall(score, "sweeping");
        int after = usefulNow();
        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"leftover case", true});
        String says = "useful secrets " + after + " after a plain start (fresh " + fresh + ", leftover " + left
                + "), sweeping=" + sweeping;
        return (!sweeping && after == fresh ? "PASS|" : "FAIL|") + says;
    }

    private static void row(String name, String result) {
        if (!Scenario.named(name)) {
            return;
        }
        boolean pass = result.startsWith("PASS");
        String detail = result.substring(result.indexOf('|') + 1);
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
    }
}
