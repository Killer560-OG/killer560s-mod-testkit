package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * A floor with one room left whose route lies in a sealed pocket, him standing on the open floor: no spot he could warp to
 * changes that, so Dungeons Autopilot must end the run at once (START), go back in by the Breaker node before the pocket when
 * only the node inside is missing (GOBACK), and take the room once its wall opens (REOPEN).
 */
public class SimEndStall1230Tests implements FabricClientGameTest {

    private static final String START = "1230-sim-endstall-start";
    private static final String GOBACK = "1230-sim-endstall-goback";
    private static final String REOPEN = "1230-sim-endstall-reopen";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String COORDS = "autoroutes.RouteCoords";
    private static final String OVER = "the run is over";
    private static final String ROOM = "Museum";
    /** Blocks from the wall to the node: past five a landing outside no longer counts as near it. */
    private static final int DEEP = 8;
    /** From the first trip that found no way to the run being over: "within a second". */
    private static final int OVER_TICKS = 20;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : new String[]{START, GOBACK, REOPEN}) {
            if (!Scenario.skip(name)) {
                one(ctx, name);
            }
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(name, "Dungeons Autopilot is cheat-only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        String before = System.getProperty("testkit.mobfloorCode");
        System.setProperty("testkit.mobfloorCode", SimTttGaps1129Tests.FIXED_FLOOR);
        try {
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
            } else {
                body(ctx, name, failures, facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"test over", true});
            });
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            if (before == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            String text = String.join("; ", failures) + (failures.isEmpty() ? "" : " | ") + facts;
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static void body(ClientGameTestContext ctx, String name, List<String> failures, StringBuilder facts) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "DUNGEONBREAKER", "SUPERBOOM_TNT", "ENDER_PEARL");
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob() || r.name().equals("New Trap")) {
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimRoomState", "markCleared", r.name()));
            }
        }
        SimAutopilotTests.Status room = null;
        SimAutopilotTests.Status other = null;   // REOPEN: its route waits three seconds, during which the wall opens
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals(ROOM)) {
                room = s;
            } else if (name.equals(REOPEN) && other == null && s.unfound() > 0 && s.type().equals("NORMAL")
                    && !s.name().equals("Flags") && SimAutopilotTests.routeFor(ctx, s) != null) {
                other = s;
            } else if (s.unfound() > 0) {
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimScore", "creditRoomSecrets", s.name(), s.unfound()));
            }
        }
        BlockPos land = room == null || room.unfound() <= 0 ? null : SimAutopilotTests.standOf(ctx, room);
        if (land == null) {
            failures.add("premise: no " + ROOM + " with a secret left on this floor: " + ctx.computeOnClient(SimAutopilotTests::readStatus));
            return;
        }
        SimGreenRoom1227Tests.openDoors(ctx);
        BlockPos in = land.above().offset(1 - DEEP, 0, 0);   // the tunnel's near end (feet)
        BlockPos lead = in.offset(-2, 0, 0);    // the open spot before its wall
        BlockPos[] wall = {in.offset(-1, 0, 0), in.offset(-1, 1, 0)};
        AtomicBoolean built = new AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (int dx = -4; dx <= DEEP + 5; dx++) {
                    for (int dz = -6; dz <= 6; dz++) {
                        for (int dy = -1; dy <= 9; dy++) {
                            boolean shell = dx >= -1 && dy <= 8;
                            boolean inside = dx >= 0 && dx < DEEP && dz == 0 && dy >= 0 && dy <= 1;
                            server.overworld().setBlockAndUpdate(in.offset(dx, dy, dz),
                                    (dy == -1 || shell && !inside ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                        }
                    }
                }
                built.set(true);
            });
        });
        ctx.waitFor(mc -> built.get(), 200);
        SimAutopilotTests.Status at = room;
        Map<String, JsonObject> routes = new java.util.HashMap<>();
        routes.put(ROOM, ctx.computeOnClient(mc -> route(at, name, in, lead, wall)));
        if (other != null) {
            JsonObject wait = SimAutopilotTests.routeFor(ctx, other);
            JsonObject n = wait.getAsJsonArray("nodes").get(0).getAsJsonObject();
            n.addProperty("awaitEnabled", true);
            n.addProperty("await", "DELAY");
            n.addProperty("amount", 3000);
            routes.put(other.name(), wait);
        }
        SimAutoSecretTests.writeRoutes(ctx, routes);
        List<BlockPos> open = new ArrayList<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Flags")) {
                open.add(SimAutopilotTests.standOf(ctx, s));
            }
        }
        Vec3 stand = open.isEmpty() || open.get(0) == null ? null : Vec3.atBottomCenterOf(open.get(0).above());
        if (stand == null || !SimPlannerGapsTests.place(ctx, stand)) {
            failures.add("premise: he does not stand in Flags (" + stand + ")");
            return;
        }
        String oracle = SimPlannerGapsTests.bfsOracle(ctx, Vec3.atBottomCenterOf(in), lead.below());
        facts.append("the pocket: ").append(oracle).append("; ");
        if (!oracle.startsWith("sealed")) {
            failures.add("premise: the pocket is not sealed");
            return;
        }
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            for (String off : new String[]{"setBloodFirst", "setDoPuzzles", "setQuizFirst", "setIceFillFirst",
                    "setInstaClear", "setAutoCrypt", "setMissedSecrets"}) {
                ModUnderTest.set(as, off, false);
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            if (name.equals(GOBACK)) {
                Object route = Mod.call(Mod.staticCall("autoroutes.RouteStore", "getInstance"), "forRoom", ROOM);
                List<?> nodes = (List<?>) Mod.call(route, "nodes");
                for (Object n : nodes.subList(0, 2)) {
                    Mod.staticCall("autoroutes.RouteRunMemory", "nodeFired", Mod.staticCall("autoroutes.RouteRunMemory", "nodeKey", route, n));
                }
                Mod.staticCall("autoroutes.RouteRunMemory", "testMarkRouted", ROOM);
            }
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        SimAutoSecretOptimizeTests.awaitWarmGraph(ctx, name);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        int failed = -1;
        int over = -1;
        int inside = -1;
        for (int t = 0; t < 1600 && over < 0; t++) {
            ctx.waitTicks(1);
            if (failed < 0 && (logged(mark, "trip to " + ROOM + " failed") || logged(mark, "no warp chain out of") || logged(mark, "going back in by another node"))) {
                failed = t;
                if (name.equals(REOPEN)) {
                    ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
                        for (BlockPos p : wall) {
                            mc.getSingleplayerServer().overworld().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
                        }
                    }));
                }
            }
            if (inside < 0 && ctx.computeOnClient(mc -> mc.player.blockPosition().distManhattan(in) < DEEP
                    && mc.player.blockPosition().getX() >= in.getX() && mc.player.blockPosition().getZ() == in.getZ()
                    && mc.player.blockPosition().getY() == in.getY())) {
                inside = t;
            }
            if (logged(mark, OVER)) {
                over = t;
            }
        }
        long tries = LogTap.since(mark).stream().filter(l -> l.contains("trip to " + ROOM + " failed")).count();
        facts.append("first failed trip at tick ").append(failed).append(", ").append(tries).append(" failed, in the pocket at tick ")
                .append(inside).append(", run over at tick ").append(over);
        if (name.equals(REOPEN) && other == null) {
            failures.add("premise: no second room with a route");
        }
        if (name.equals(REOPEN) && failed < 0) {
            failures.add("premise: no trip to " + ROOM + " failed before its wall opened");
        }
        if (over < 0) {
            failures.add("the run was not over after 1600 ticks");
        }
        if (name.equals(START)) {
            if (failed < 0) {
                failures.add("premise: no trip to " + ROOM + " failed");
            } else if (over - failed > OVER_TICKS) {
                failures.add("it stood " + (over - failed) + " ticks after the first trip found no way (limit " + OVER_TICKS + ")");
            }
        } else if (inside < 0) {
            failures.add(name.equals(GOBACK) ? "it never got back into the pocket by the Breaker node before it"
                    : "the wall opened, and it never went in");
        }
    }

    /** GOBACK: Breaker and etherwarp on the spot before the wall, a third node inside; else the start node inside. */
    private static JsonObject route(SimAutopilotTests.Status room, String name, BlockPos in, BlockPos lead, BlockPos[] wall) {
        int[] cr = (int[]) Mod.call(Mod.staticCall("livemap.DungeonLayout", "capture"), "clayRotation", room.id());
        Object frame;
        try {
            frame = Mod.cls(COORDS + "$Frame").getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(ROOM, cr[0], cr[1], cr[2]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        JsonArray nodes = new JsonArray();
        if (name.equals(GOBACK)) {
            JsonObject dig = node(frame, "DUNGEON_BREAKER", lead, -90f, 20f);
            dig.addProperty("start", true);
            JsonArray blocks = new JsonArray();
            for (BlockPos p : wall) {
                BlockPos rel = (BlockPos) Mod.staticCall(COORDS, "toRelativeBlock", frame, p);
                blocks.add(rel.getX() + " " + rel.getY() + " " + rel.getZ());
            }
            dig.add("blocks", blocks);
            nodes.add(dig);
            // The crouched eye 1.27 up, the floor of the tunnel's end DEEP + 1 away.
            nodes.add(node(frame, "ETHERWARP", lead, -90f, (float) Math.toDegrees(Math.atan2(1.27, DEEP + 1))));
            nodes.add(node(frame, "ROTATE", in.offset(DEEP - 1, 0, 0), 0f, 0f));
        } else {
            JsonObject start = node(frame, "ROTATE", in.offset(DEEP - 1, 0, 0), 0f, 0f);
            start.addProperty("start", true);
            nodes.add(start);
        }
        JsonObject route = new JsonObject();
        route.add("nodes", nodes);
        return route;
    }

    private static JsonObject node(Object frame, String type, BlockPos feet, float yaw, float pitch) {
        Vec3 rel = (Vec3) Mod.staticCall(COORDS, "toRelative", frame, Vec3.atBottomCenterOf(feet));
        JsonObject n = new JsonObject();
        n.addProperty("type", type);
        n.addProperty("x", rel.x);
        n.addProperty("y", rel.y);
        n.addProperty("z", rel.z);
        n.addProperty("yaw", (Float) Mod.staticCall(COORDS, "toRelativeYaw", frame, yaw));
        n.addProperty("pitch", pitch);
        return n;
    }

    private static boolean logged(long mark, String part) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(part));
    }
}
