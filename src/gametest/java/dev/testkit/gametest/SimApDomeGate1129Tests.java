package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * dome-ledge-nochain-1129 (his 11-29 runs 4 and 5, Dome ledge at y 77). On Hypixel a lever's gate turns to BARRIER
 * 3 ticks after the click and to air 25 ticks later (his logger session: Dome's oak door 5387 barrier, 5412 air; 21
 * lever gates 24-26 ticks). Standing sealed behind it, every trip the Autopilot planned in those 25 ticks failed (the
 * planner was right: no way), and each failure sent it to its next pick: Doors, Hallway, Creeper Beams, then a clear
 * handed to Auto Clear that burned its 4 tries in 11 ticks and stopped.
 *
 * <p>Two parts, on the Dome case's floor ({@link SimAcDomeLever1128Tests}) with the Autopilot started on the Dome's top:
 * <ol>
 *   <li><b>the test's gate</b>: the door shut, the Autopilot's first trip fails; the test then turns the door to barrier
 *       through the integrated server and to air {@link #BARRIER_TICKS} later, as Hypixel does. While it is barrier at
 *       most {@link #MAX_FAILS_IN_BARRIER} trip may fail, no Auto Clear give up, and the first warp out goes within
 *       {@link #MAX_AFTER_AIR} ticks of the air (origin: a plan every settle, picks moved on, Auto Clear stopped).</li>
 *   <li><b>the sim's lever</b>: a click on the Dome's lever turns its door to barrier first and to air 20-30 ticks later
 *       (origin's sim took it away at once).</li>
 * </ol>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimApDomeGate1129Tests implements FabricClientGameTest {

    static final String NAME = "1129-sim-ap-dome-gate";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final String OUT_ROOM = "Long Hall";
    private static final int BARRIER_TICKS = 25;
    private static final int MAX_FAILS_IN_BARRIER = 1;
    private static final int MAX_AFTER_AIR = 6;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "the Autopilot is cheat build only");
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
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.set(as, "setBloodFirst", false);
            // Auto Clear goes on only once the floor is built: on while it builds, the floor graph warmed on the half-built
            // floor (1802 nodes) and buildFloor never saw it warm (first run, 11-30 1:00 AM).
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config(CHEAT_CFG), "setSecretAuraEnabled", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            String code = ctx.computeOnClient(mc -> SimAcDomeLever1128Tests.floorCode());
            SimPlannerGapsTests.buildFloor(ctx, NAME, code);
            testGate(ctx, failures);
            stop(ctx);
            SimPlannerGapsTests.buildFloor(ctx, NAME, code);
            simLever(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            stop(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"scenario over", true});
            }
        });
        ctx.waitTicks(5);
    }

    /** The Dome door's blocks (SimRoomLevers' Dome rule, capture x 21..22, y 77..81, z 4..6) in the world. */
    private static List<BlockPos> door() {
        List<BlockPos> out = new ArrayList<>();
        for (int x = 21; x <= 22; x++) {
            for (int y = 77; y <= 81; y++) {
                for (int z = 4; z <= 6; z++) {
                    BlockPos p = SimAsDomeNoWay1128Tests.captured(x, y, z);
                    if (p != null) {
                        out.add(p);
                    }
                }
            }
        }
        return out;
    }

    /** Sets the door's blocks that are not air (or all that are barrier) on the integrated server. */
    private static void setDoor(ClientGameTestContext ctx, List<BlockPos> blocks, boolean barrier) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                for (BlockPos p : blocks) {
                    if (barrier ? !level.getBlockState(p).isAir() : level.getBlockState(p).is(Blocks.BARRIER)) {
                        level.setBlockAndUpdate(p, (barrier ? Blocks.BARRIER : Blocks.AIR).defaultBlockState());
                    }
                }
            });
        });
    }

    private static boolean placeOnTop(ClientGameTestContext ctx, List<String> failures, String label) {
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room dome = rooms.stream().filter(r -> r.name().equals("Dome")).findFirst().orElse(null);
        SimAutoSecretTests.Room out = rooms.stream().filter(r -> r.name().equals(OUT_ROOM)).findFirst().orElse(null);
        if (dome == null || out == null || out.unfound() < 1) {
            failures.add(label + ": Dome " + dome + " / " + OUT_ROOM + " " + out + " - not a reproduction");
            return false;
        }
        Vec3 feet = new Vec3(-80.5, 77.0 + off, -67.5);
        ctx.waitTicks(100);   // the floor graph's warm-up
        JsonObject outRoute = SimAutoSecretTests.routeFor(ctx, out);
        if (outRoute == null) {
            failures.add(label + ": no stand for a route in " + OUT_ROOM);
            return false;
        }
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put(OUT_ROOM, outRoute);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        if (!SimPlannerGapsTests.place(ctx, feet)) {
            failures.add(label + ": could not put him on the Dome's top");
            return false;
        }
        return true;
    }

    private static void testGate(ClientGameTestContext ctx, List<String> failures) {
        String label = "the test's gate";
        if (!placeOnTop(ctx, failures, label)) {
            return;
        }
        List<BlockPos> door = ctx.computeOnClient(mc -> door());
        BlockPos probe = door.isEmpty() ? null : door.get(door.size() / 2);
        if (probe == null || ctx.computeOnClient(mc -> mc.level.getBlockState(probe).isAir())) {
            failures.add(label + ": the Dome's door is not shut (" + door.size() + " block(s)) - not a reproduction");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"),
                "setEnabled", true));
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add(label + ": the Autopilot refused to start");
            return;
        }
        long barrierSent = -1;
        long barrierSeen = -1;
        long airSent = -1;
        long airSeen = -1;
        int failsBefore = 0;
        int failsInBarrier = 0;
        int clearGiveUps = 0;
        int holds = 0;
        int seen = 0;
        for (int t = 0; t < 400; t++) {
            ctx.waitTicks(1);
            long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(EXECUTOR, "clientTick"));
            boolean isBarrier = ctx.computeOnClient(mc -> mc.level.getBlockState(probe).is(Blocks.BARRIER));
            boolean isAir = ctx.computeOnClient(mc -> mc.level.getBlockState(probe).isAir());
            if (barrierSeen < 0 && isBarrier) {
                barrierSeen = now;
            }
            if (airSeen < 0 && isAir) {
                airSeen = now;
            }
            List<String> log = LogTap.since(mark);
            for (; seen < log.size(); seen++) {
                String l = log.get(seen);
                if (l.contains("[Autopilot] trip failed")) {
                    if (barrierSeen < 0) {
                        failsBefore++;
                    } else if (airSeen < 0) {
                        failsInBarrier++;
                    }
                }
                if (l.contains("[AutoClear] gave up") && barrierSeen >= 0 && airSeen < 0) {
                    clearGiveUps++;
                }
                if (l.contains("a gate near him is opening")) {
                    holds++;
                }
            }
            if (barrierSent < 0 && failsBefore > 0) {
                setDoor(ctx, door, true);   // the lever registered: barrier
                barrierSent = now;
            }
            if (airSent < 0 && barrierSeen >= 0 && now - barrierSeen >= BARRIER_TICKS) {
                setDoor(ctx, door, false);
                airSent = now;
            }
            if (airSeen >= 0 && now - airSeen > 40
                    || !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        @SuppressWarnings("unchecked")
        List<Long> hops = ctx.computeOnClient(mc -> (List<Long>) ModUnderTest.staticCall(EXECUTOR, "hopSendTicks"));
        long firstOut = -1;
        for (long h : hops) {
            if (airSeen >= 0 && h >= airSeen) {
                firstOut = h;
                break;
            }
        }
        long firstInBarrier = -1;
        for (long h : hops) {
            if (barrierSeen >= 0 && h >= barrierSeen && (airSeen < 0 || h < airSeen)) {
                firstInBarrier = h;
                break;
            }
        }
        String endRoom = ctx.computeOnClient(SimAsDomeNoWay1128Tests::roomAt);
        for (String l : LogTap.since(mark)) {
            if (l.contains("[Autopilot] trip failed") || l.contains("[Autopilot] decide") || l.contains("[AutoClear] gave up")
                    || l.contains("[AutoSecret] no way out") || l.contains("[AutoSecret] trip to")
                    || l.contains("going back to") || l.contains("[Path] running ")) {
                String p = l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[AutoClear\\]|\\[Path\\])", "$1");
                println(label + " log: " + (p.length() > 240 ? p.substring(0, 240) + "..." : p));
            }
        }
        println(label + ": RESULT " + failsBefore + " failed trip(s) before the barrier, barrier seen " + barrierSeen
                + ", air seen " + airSeen + " (+" + (airSeen - barrierSeen) + "), " + failsInBarrier
                + " failed trip(s) and " + clearGiveUps + " Auto Clear give up(s) while barrier, " + holds
                + " gate hold(s), first warp out " + (firstOut < 0 ? "never" : firstOut + " (" + (firstOut - airSeen)
                + " tick(s) after the air, " + (firstOut - barrierSeen) + " after the barrier)") + ", ended in " + endRoom);
        if (failsBefore < 1 || barrierSeen < 0 || airSeen < 0) {
            failures.add(label + ": not a reproduction (" + failsBefore + " failed trip(s) before the gate, barrier "
                    + barrierSeen + ", air " + airSeen + ")");
            return;
        }
        if (firstInBarrier >= 0) {
            failures.add(label + ": a warp went at " + firstInBarrier + " while the door was barrier - the gate was not shut");
        }
        if (failsInBarrier > MAX_FAILS_IN_BARRIER) {
            failures.add(label + ": " + failsInBarrier + " trip(s) failed while the gate was barrier (at most "
                    + MAX_FAILS_IN_BARRIER + "): it planned again into a shut gate instead of waiting for it");
        }
        if (clearGiveUps > 0) {
            failures.add(label + ": Auto Clear gave up " + clearGiveUps + " time(s) while the gate was barrier");
        }
        if (firstOut < 0 || "Dome".equals(endRoom)) {
            failures.add(label + ": he never got out through the opened gate (ended in " + endRoom + ")");
        } else if (firstOut - airSeen > MAX_AFTER_AIR) {
            failures.add(label + ": the first warp out went " + (firstOut - airSeen) + " tick(s) after the gate opened"
                    + " (at most " + MAX_AFTER_AIR + ")");
        }
    }

    private static void simLever(ClientGameTestContext ctx, List<String> failures) {
        String label = "the sim's lever";
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"),
                "setEnabled", false));
        BlockPos lever = ctx.computeOnClient(mc -> SimAsDomeNoWay1128Tests.captured(22, 75, 7));
        BlockPos probe = ctx.computeOnClient(mc -> SimAsDomeNoWay1128Tests.captured(21, 79, 5));
        if (lever == null || probe == null || !placeOnTop(ctx, failures, label)) {
            failures.add(label + ": no Dome lever or door on the floor");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                "setEnabled", false));
        String click = ctx.computeOnClient(mc -> SimAsDomeNoWay1128Tests.click(mc, lever));
        long clicked = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(EXECUTOR, "clientTick"));
        long barrier = -1;
        long air = -1;
        for (int t = 0; t < 80 && air < 0; t++) {
            ctx.waitTicks(1);
            long now = ctx.computeOnClient(mc -> (Long) ModUnderTest.staticCall(EXECUTOR, "clientTick"));
            if (barrier < 0 && ctx.computeOnClient(mc -> mc.level.getBlockState(probe).is(Blocks.BARRIER))) {
                barrier = now;
            }
            if (ctx.computeOnClient(mc -> mc.level.getBlockState(probe).isAir())) {
                air = now;
            }
        }
        println(label + ": RESULT click " + click + " at " + clicked + ", barrier " + (barrier < 0 ? "never" : "+"
                + (barrier - clicked)) + ", air " + (air < 0 ? "never" : "+" + (air - clicked)));
        if (!click.startsWith("ok")) {
            failures.add(label + ": the lever click did not go: " + click);
        } else if (barrier < 0 || air < 0 || air - clicked < 20 || air - clicked > 32) {
            failures.add(label + ": the door went barrier " + barrier + " / air " + air + " after the click at " + clicked
                    + " (Hypixel: barrier at once, air 25 ticks later)");
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                "setEnabled", true));
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
