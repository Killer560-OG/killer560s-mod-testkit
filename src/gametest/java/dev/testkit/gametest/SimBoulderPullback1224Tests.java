package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * boulder-pullback-1224 (his alpha run 12-24 22:16): a server stall, the Autopilot's warp chain sent from just outside
 * Boulder, and the server puts him back ~7 blocks inside, where Hypixel refuses etherwarp. Case
 * {@code 1224-sim-boulder-pullback}: Auto Secret sends its chain from Boulder's doorway spot (the puzzle over, so the map
 * permits leaving), the server teleports him inside in that tick. He must walk out, send no warp while inside, and the
 * trip must arrive; then a press of his own from inside says so and sends nothing. Origin warps from inside.
 * {@code 1224-sim-boulder-pullback-done} is his run's exact shape: Auto Boulder plays the room and runs out, the live map
 * files him outside, the chain goes out in one tick (Multi Warps, No Blink) and only then is he put back.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBoulderPullback1224Tests implements FabricClientGameTest {

    private static final String NAME = "1224-sim-boulder-pullback";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String UTILS = "com.killer560.hub.livemap.autoclear.AutoClearUtils";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String MAP = "com.killer560.hub.livemap.InteractiveMapFeature";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    /** How far in from the doorway spot the server puts him back (his log: 7.45). */
    private static final int BACK = 7;

    private static final String ZPEW = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";
    private static final String PUZZLES = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        try {
            run(ctx, NAME, false);
        } finally {
            run(ctx, NAME + "-done", true);
        }
    }

    private void run(ClientGameTestContext ctx, String name, boolean done) {
        if (Scenario.skip(name)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            Object puz = ModUnderTest.config(PUZZLES);
            ModUnderTest.set(puz, "setAutoPuzzlesMasterEnabled", done);
            ModUnderTest.set(puz, "setAutoBoulderEnabled", done);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.BoulderSolverConfig"), "setEnabled", done);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"), "setSecretAuraEnabled", false);
            multiWarps(done);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            SimPlannerGapsTests.buildFloor(ctx, NAME, SimLeaveWaits1129Tests.WATER_FLOOR);
            body(ctx, failures, done);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            WireCapture.stop();
            stopAutoSecret(ctx);
            ctx.runOnClient(mc -> {
                multiWarps(false);
                ModUnderTest.set(ModUnderTest.config(PUZZLES), "setAutoBoulderEnabled", false);
                ModUnderTest.set(ModUnderTest.config(PUZZLES), "setAutoPuzzlesMasterEnabled", false);
            });
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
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
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void multiWarps(boolean on) {
        Object z = ModUnderTest.config(ZPEW);
        ModUnderTest.set(z, "setEnabled", on);
        ModUnderTest.set(z, "setMultiWarps", on);
        ModUnderTest.set(z, "setNoBlink", on);
        ModUnderTest.call(z, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                new Object[]{"INTERACTIVE_MAP", on});
    }

    private static void stopAutoSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"scenario over", true});
            }
        });
        ctx.waitTicks(5);
    }

    private static String roomAt(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                new Object[]{mc.player.getX(), mc.player.getZ()});
        return room < 0 ? "none" : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{room});
    }

    private static int uses() {
        return (int) WireCapture.snapshot().stream().filter(s -> s.className().endsWith("ServerboundUseItemPacket")).count();
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, boolean done) {
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room boulder = rooms.stream().filter(r -> r.name().equals("Boulder")).findFirst().orElse(null);
        if (boulder == null) {
            failures.add("no Boulder on the floor: " + rooms);
            return;
        }
        BlockPos[] spots = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            BlockPos door = (BlockPos) ModUnderTest.staticCall(UTILS, "overrideGoal",
                    new Class<?>[]{layout.getClass(), int.class, int.class, boolean.class},
                    new Object[]{layout, boulder.id(), boulder.mainTile(), true});
            BlockPos centre = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{boulder.mainTile()});
            int dx = centre.getX() - door.getX();
            int dz = centre.getZ() - door.getZ();
            return new BlockPos[]{door, Math.abs(dx) > Math.abs(dz) ? door.offset(Integer.signum(dx) * BACK, 0, 0)
                    : door.offset(0, 0, Integer.signum(dz) * BACK)};
        });
        Vec3 door = Vec3.atBottomCenterOf(spots[0].above());
        Vec3 inside = ctx.computeOnClient(mc -> {
            for (int dy = 0; dy >= -8; dy--) {
                BlockPos floor = spots[1].above(dy);
                if (!mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).isEmpty()
                        && mc.level.getBlockState(floor.above()).isAir() && mc.level.getBlockState(floor.above(2)).isAir()) {
                    return new Vec3(floor.getX() + 0.5,
                            floor.getY() + mc.level.getBlockState(floor).getCollisionShape(mc.level, floor).max(net.minecraft.core.Direction.Axis.Y),
                            floor.getZ() + 0.5);
                }
            }
            return null;
        });
        ctx.waitTicks(100);   // the floor graph's warm-up
        long auto = LogTap.mark();
        if (inside == null || !SimPlannerGapsTests.place(ctx, door) && !done) {
            failures.add("not set up: doorway " + door + ", inside " + inside);
            return;
        }
        if (done) {
            boolean finished = false;
            for (int t = 0; t < 900 && !finished; t++) {
                ctx.waitTicks(1);
                finished = LogTap.since(auto).stream().anyMatch(l -> l.contains("Boulder: finished"));
            }
            String at = ctx.computeOnClient(SimBoulderPullback1224Tests::roomAt);
            println("Auto Boulder finished " + finished + ", now filed under " + at);
            if (!finished || at.equals("Boulder")) {
                failures.add("Auto Boulder never ran out of the room (finished " + finished + ", " + at + ")");
                return;
            }
        }
        SimAutoSecretTests.Room out = null;
        JsonObject route = null;
        for (SimAutoSecretTests.Room r : rooms.stream().filter(r -> r.unfound() > 0 && r.reachable()
                        && !r.type().equalsIgnoreCase("PUZZLE") && !r.type().equalsIgnoreCase("TRAP"))
                .sorted(java.util.Comparator.comparingDouble(r -> ctx.computeOnClient(mc -> Vec3.atCenterOf((BlockPos)
                        ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{r.mainTile()}))
                        .distanceTo(door)))).toList()) {
            route = SimAutoSecretTests.routeFor(ctx, r);
            if (route != null) {
                out = r;
                break;
            }
        }
        if (out == null) {
            failures.add("no room to make a trip to: " + rooms);
            return;
        }
        String target = out.name();
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put(target, route);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        println("doorway " + door + ", inside " + inside + ", trip to " + target);
        long mark = LogTap.mark();
        WireCapture.start();
        Boolean started = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(UTILS, "permitLeave", new Class<?>[]{String.class}, new Object[]{"Boulder"});
            return (Boolean) ModUnderTest.staticCall(AS, "start");
        });
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Auto Secret refused to start");
            return;
        }
        boolean pulled = false;
        boolean wasInside = false;
        boolean left = false;
        boolean arrived = false;
        int before = 0;
        int seen = 0;
        int refusedInside = 0;
        for (int t = 0; t < 600 && !arrived; t++) {
            ctx.waitTicks(1);
            int now = uses();
            String room = ctx.computeOnClient(SimBoulderPullback1224Tests::roomAt);
            if (!pulled && now > 0) {
                pulled = true;
                before = now;
                println("tick " + t + ": " + now + " warp use(s) out - the server puts him back inside");
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    var me = mc.player.getUUID();
                    server.execute(() -> server.getPlayerList().getPlayer(me).teleportTo(server.overworld(), inside.x,
                            inside.y, inside.z, java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                                    net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false));
                });
            } else if (pulled && room.equals("Boulder")) {
                if (wasInside && now > seen) {
                    refusedInside += now - seen;
                }
                wasInside = true;
            } else if (wasInside) {
                left = true;
                arrived = room.equals(target);
            }
            seen = now;
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoSecret]") || l.contains("[Path]") || l.contains("cannot do that")) {
                println("log: " + l.substring(0, Math.min(260, l.length())));
            }
        }
        long walks = log.stream().filter(l -> l.contains("etherwarp is refused in this room - walking out")).count();
        println("RESULT pulled back " + wasInside + " (" + before + " use(s) before), " + refusedInside
                + " use(s) sent while inside, walks " + walks + ", left " + left + ", arrived in " + target + " " + arrived);
        if (!wasInside) {
            failures.add("he was never put back inside Boulder - not a reproduction");
            return;
        }
        if (refusedInside > 0) {
            failures.add(refusedInside + " warp use(s) sent from inside Boulder after the pull-back");
        }
        if (walks < 1 || !left) {
            failures.add("he never walked out of Boulder (walks " + walks + ")");
        }
        if (!arrived) {
            failures.add("the trip to " + target + " never arrived");
        }

        // His own press from inside: one line, no warp.
        stopAutoSecret(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
        if (!SimPlannerGapsTests.place(ctx, inside)) {
            failures.add("could not put him back inside for the press");
            return;
        }
        long press = LogTap.mark();
        int sent = uses();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(MAP, "pathToCurrentRoomStart", new Class<?>[0], new Object[0]));
        ctx.waitTicks(60);
        long said = LogTap.since(press).stream().filter(l -> l.contains("does not work in this room")).count();
        println("RESULT press inside: " + (uses() - sent) + " use(s), " + said + " line(s)");
        if (uses() != sent || said < 1) {
            failures.add("a press inside Boulder sent " + (uses() - sent) + " warp use(s) and said " + said + " line(s)");
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
