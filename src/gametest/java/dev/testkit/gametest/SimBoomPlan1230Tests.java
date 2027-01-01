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
 * Dungeons Autopilot with few Superbooms: a room whose route opens with a boom he cannot make is never gone to, one with a boom
 * for a crypt in the middle is run to its end without it (NONE), a lone Superboom goes where it buys the most (ONE), and with a
 * full stack the plan is the one an infinite Superboom gets (FULL). With more tombs known than the crypt bonus pays for, ten
 * Superbooms are enough and nothing is left out (CRYPTS).
 */
public class SimBoomPlan1230Tests implements FabricClientGameTest {

    private static final String NONE = "1230-sim-boomplan-none";
    private static final String ONE = "1230-sim-boomplan-one";
    private static final String FULL = "1230-sim-boomplan-full";
    private static final String CRYPTS = "1230-sim-boomplan-crypts";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String COORDS = "autoroutes.RouteCoords";
    private static final String OVER = "the run is over";
    private static final String ROOM = "Museum";
    private static final int DEEP = 8;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : new String[]{NONE, ONE, FULL, CRYPTS}) {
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
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob() || r.name().equals("New Trap")) {
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimRoomState", "markCleared", r.name()));
            }
        }
        boolean full = name.equals(FULL);
        SimAutopilotTests.Status room = null;
        SimAutopilotTests.Status other = null;
        Map<String, JsonObject> routes = new java.util.HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            JsonObject plain = s.unfound() > 0 && s.type().equals("NORMAL") && !s.name().equals("Flags")
                    ? SimAutopilotTests.routeFor(ctx, s) : null;
            if (s.name().equals(ROOM)) {
                room = s;
            } else if (plain != null && (full || other == null)) {
                other = s;
                routes.put(s.name(), withCrypt(plain));
            } else if (s.unfound() > 0) {
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimScore", "creditRoomSecrets", s.name(), s.unfound()));
            }
        }
        BlockPos land = room == null || room.unfound() <= 0 ? null : SimAutopilotTests.standOf(ctx, room);
        if (land == null || other == null) {
            failures.add("premise: no " + ROOM + " or no second room with a secret left: " + ctx.computeOnClient(SimAutopilotTests::readStatus));
            return;
        }
        SimGreenRoom1227Tests.openDoors(ctx);
        BlockPos in = land.above().offset(1 - DEEP, 0, 0);   // the tunnel's near end (feet)
        BlockPos lead = in.offset(-2, 0, 0);    // the open spot before its wall
        AtomicBoolean built = new AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (int dx = -4; dx <= DEEP + 5; dx++) {
                    for (int dz = -6; dz <= 6; dz++) {
                        for (int dy = -1; dy <= 9; dy++) {
                            boolean shell = dx >= -1 && dy <= 8;
                            boolean inside = dx >= 0 && dx < DEEP && dz == 0 && dy >= 0 && dy <= 1;
                            boolean wall = dx >= -1 && dx <= 0 && dz >= 0 && dz <= 1 && dy >= 0 && dy <= 1;
                            server.overworld().setBlockAndUpdate(in.offset(dx, dy, dz),
                                    (wall ? Blocks.CRACKED_STONE_BRICKS : dy == -1 || shell && !inside ? Blocks.STONE : Blocks.AIR)
                                            .defaultBlockState());
                        }
                    }
                }
                built.set(true);
            });
        });
        ctx.waitFor(mc -> built.get(), 200);
        SimAutopilotTests.Status at = room;
        routes.put(ROOM, ctx.computeOnClient(mc -> route(at, in, lead)));
        SimAutoSecretTests.writeRoutes(ctx, routes);
        Vec3 stand = null;
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.name().equals("Flags")) {
                BlockPos p = SimAutopilotTests.standOf(ctx, s);
                stand = p == null ? null : Vec3.atBottomCenterOf(p.above());
            }
        }
        if (stand == null || !SimPlannerGapsTests.place(ctx, stand)) {
            failures.add("premise: he does not stand in Flags (" + stand + ")");
            return;
        }
        kit(ctx, name.equals(NONE) ? 0 : name.equals(ONE) ? 1 : 64, false);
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
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        SimAutoSecretOptimizeTests.awaitWarmGraph(ctx, name);
        if (full) {
            firstPlan(ctx, stand);   // the first asks for the trips between the rooms: the ones after it read them all
            String stack = firstPlan(ctx, stand);
            kit(ctx, 1, true);
            String infinite = firstPlan(ctx, stand);
            facts.append(routes.size()).append(" routes with a boom; 64: ").append(stack).append("; infinite: ").append(infinite);
            if (stack == null || !stack.equals(infinite)) {
                failures.add("the plan with 64 Superbooms is not the one with an infinite one");
            }
            return;
        }
        if (name.equals(CRYPTS)) {
            kit(ctx, 10, false);
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setAutoCrypt", true));
            firstPlan(ctx, stand);   // the tombs are found and the trips between the rooms read
            long from = LogTap.mark();
            String tour = firstPlan(ctx, stand);
            int known = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("autosecret.AutoCrypt", "knownCount"));
            List<String> plans = LogTap.since(from).stream().filter(l -> l.contains("[BoomPlan]")).toList();
            facts.append(known).append(" tombs known, 10 Superbooms, plan ").append(tour).append(", ").append(plans);
            if (known < 9 || tour == null) {
                failures.add("premise: " + known + " tomb(s) known, plan " + tour);
            }
            if (!plans.isEmpty()) {
                failures.add("something was left out with Superbooms enough for every route and five crypts");
            }
            return;
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        int over = -1;
        boolean spent = false;
        for (int t = 0; t < 1600 && over < 0; t++) {
            ctx.waitTicks(1);
            over = logged(mark, OVER) ? t : -1;
            if (name.equals(ONE) && !spent && logged(mark, " BOOM PREP")) {
                spent = true;   // the sim takes none out of the stack
                ctx.waitTicks(1);
                ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                        .getPlayers().get(0).getInventory().setItem(4, net.minecraft.world.item.ItemStack.EMPTY)));
            }
        }
        List<String> targets = LogTap.since(mark).stream().filter(l -> l.contains("[AutoSecret] target ")).map(l -> {
            String s = l.substring(l.indexOf("target ") + 7);
            return s.substring(0, s.indexOf(':'));
        }).toList();
        long stops = LogTap.since(mark).stream().filter(l -> l.contains("no Superboom in the hotbar")).count();
        boolean ran = logged(mark, "Route \"" + other.name() + "\" complete");
        facts.append("went to ").append(targets).append(", ").append(stops).append(" route(s) stopped for a Superboom, ")
                .append(other.name()).append(ran ? " ran to its end" : " did not run to its end").append(", run over at tick ").append(over);
        if (over < 0) {
            failures.add("the run was not over after 1600 ticks");
        }
        if (stops > 0) {
            failures.add("a route was run into a boom he could not make");
        }
        if (!ran) {
            failures.add(other.name() + "'s route did not run on past its boom");
        }
        if (name.equals(NONE) && targets.contains(ROOM)) {
            failures.add("it went to " + ROOM + ", which opens with a boom he cannot make");
        }
        if (name.equals(ONE)) {
            int blew = first(mark, " BOOM PREP");
            int left = first(mark, "BOOM: left out");
            facts.append(", first boom made at line ").append(blew).append(", first left out at line ").append(left);
            if (!targets.contains(ROOM) || !logged(mark, "Route \"" + ROOM + "\" complete")) {
                failures.add(ROOM + " did not get the one Superboom");
            }
            if (left < 0) {
                failures.add(other.name() + "'s crypt boom was not left out while " + ROOM + " wanted it");
            }
        }
    }

    /** The first plan from {@code stand}: its rooms in order, without the times. */
    private static String firstPlan(ClientGameTestContext ctx, Vec3 stand) {
        SimPlannerGapsTests.place(ctx, stand);
        ctx.waitTicks(60);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        String tour = null;
        for (int t = 0; t < 100 && tour == null; t++) {
            ctx.waitTicks(1);
            tour = LogTap.since(mark).stream().filter(l -> l.contains("[Autopilot] tour: ")).findFirst().orElse(null);
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
            ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"next plan", true});
        });
        ctx.waitTicks(20);
        return tour == null ? null : tour.substring(tour.indexOf("tour: ") + 6);
    }

    /** The tools, with {@code booms} Superbooms in the last slot; {@code infinite}: the infinite one. */
    private static void kit(ClientGameTestContext ctx, int booms, boolean infinite) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "DUNGEONBREAKER", "ENDER_PEARL", "SUPERBOOM_TNT");
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var inv = mc.getSingleplayerServer().getPlayerList().getPlayers().get(0).getInventory();
            var stack = inv.getItem(4);
            stack.setCount(booms);
            if (infinite) {
                var tag = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
                tag.putString("id", "INFINITE_SUPERBOOM_TNT");
                stack.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
            }
        }));
        ctx.waitTicks(10);
    }

    /** {@code plain}'s one stand with a boom and a crypt on it, then a node after them. */
    private static JsonObject withCrypt(JsonObject plain) {
        JsonArray nodes = plain.getAsJsonArray("nodes");
        for (String type : new String[]{"BOOM", "CRYPT", "UNSNEAK"}) {
            JsonObject n = nodes.get(0).getAsJsonObject().deepCopy();
            n.addProperty("type", type);
            n.addProperty("pitch", 60f);
            n.remove("start");
            nodes.add(n);
        }
        return plain;
    }

    /** Boom the wall, warp in, a node inside. */
    private static JsonObject route(SimAutopilotTests.Status room, BlockPos in, BlockPos lead) {
        int[] cr = (int[]) Mod.call(Mod.staticCall("livemap.DungeonLayout", "capture"), "clayRotation", room.id());
        Object frame;
        try {
            frame = Mod.cls(COORDS + "$Frame").getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(ROOM, cr[0], cr[1], cr[2]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        JsonArray nodes = new JsonArray();
        JsonObject boom = node(frame, "BOOM", lead, -90f, 20f);
        boom.addProperty("start", true);
        nodes.add(boom);
        // The crouched eye 1.27 up, the floor of the tunnel's end DEEP + 1 away.
        nodes.add(node(frame, "ETHERWARP", lead, -90f, (float) Math.toDegrees(Math.atan2(1.27, DEEP + 1))));
        nodes.add(node(frame, "ROTATE", in.offset(DEEP - 1, 0, 0), 0f, 0f));
        JsonObject route = new JsonObject();
        route.add("nodes", nodes);
        return route;
    }

    private static int first(long mark, String part) {
        List<String> lines = LogTap.since(mark);
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i).contains(part)) {
                return i;
            }
        }
        return -1;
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
