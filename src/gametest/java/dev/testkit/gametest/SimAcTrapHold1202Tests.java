package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1202-sim-ac-trap-hold</b> (mod ac-stray-traphold-1202; 1129-sim-ac-stray-solved run 1 of candidate eed07f01d held
 * 'waiting to land before the trip to Museum' for 2337 ticks). Ability use is refused in a trap room and
 * AutoClearUtils.canPath is always false there, so a clear that starts with him standing in one held forever. On an F7
 * sim floor he is put on the floor of its Trap room and clearRoom(nearest mob room) runs: asserted that he is out of the
 * trap room again within 600 ticks Origin never leaves.
 *
 * <p><b>1206-sim-ac-maze-hold</b> (mod ac-telemaze-landing-1206): the same hold in the Teleport Maze, where the server
 * refuses every ability too. A drawn floor Entrance - Andesite - Teleport Maze; part 1 puts him on the maze's floor spot
 * nearest Andesite and clears Andesite (asserted: out of the maze within 600 ticks). Part 2 puts Andesite's only starred
 * zombie about 5 blocks into the maze and clears Andesite from inside Andesite (asserted: he never stands in the maze
 * and the clear ends within 800 ticks; origin lands on the maze's doorway and holds there).
 *
 * <p><b>1228-sim-ac-maze-far</b> (mod roomclear-noentry-1228): the drawn maze floor again, Andesite's only starred zombie
 * held some 12 blocks into the maze, out of reach from Andesite (his Carpets of 12-28: two trips of 26 and 28 ticks into the
 * maze, every last warp refused). Asserted: no trip onto a block of the maze and no tick standing in it; put back into
 * Andesite {@link #HELD} ticks later the zombie is killed within {@link #BACK} ticks.
 *
 * <p><b>1216-sim-ac-trap-walkstuck</b> (mod ac2-trapwalkout-1216, audit-ac2-1216.md #3): the trap case with Slowness 255
 * on him, so every walk out gets stuck. The walk-outs are capped and the handed-over clear gives up (origin walked out
 * again for ever, charging each stuck walk to the next room's key-room tries).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcTrapHold1202Tests implements FabricClientGameTest {

    private static final String TRAP = "1202-sim-ac-trap-hold";
    private static final String MAZE = "1206-sim-ac-maze-hold";
    private static final String FAR = "1228-sim-ac-maze-far";
    private static final int HELD = 60;
    private static final int BACK = 60;
    private static boolean far;
    private static final String STUCK = "1216-sim-ac-trap-walkstuck";
    /** The walk-stuck case: Slowness 255 while he stands in the trap room. */
    private static boolean stuck;
    private static final String MAZE_ROOM = "Teleport Maze";
    private static final int ROOM_GRID = 6;
    private static String NAME = TRAP;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final int GRID = 11;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, TRAP);
        run(ctx, MAZE);
        run(ctx, STUCK);
        run(ctx, FAR);
    }

    private static void run(ClientGameTestContext ctx, String name) {
        NAME = name;
        stuck = name.equals(STUCK);
        far = name.equals(FAR);
        boolean maze = far || name.equals(MAZE);
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) { // Auto Clear is cheat build only
            if ((Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "isAvailable"))) {
                throw new AssertionError("Auto Clear is available on a legit jar");
            }
            println("PASS (legit jar: Auto Clear is not available)");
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
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures, maze);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            if (stuck) {
                command(ctx, "effect clear @a");
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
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
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, boolean maze) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (maze) {
                Map<Integer, String> drawn = new java.util.LinkedHashMap<>();
                drawn.put(ROOM_GRID + 1, "Entrance");
                drawn.put(ROOM_GRID + 2, "Andesite");
                drawn.put(ROOM_GRID + 3, MAZE_ROOM);
                ModUnderTest.staticCall(FLOOR_GEN, "buildExplicit", new Class<?>[]{Minecraft.class, Map.class},
                        new Object[]{mc, drawn});
                return;
            }
            // Old Trap pinned (a random F7 drew New Trap about half the time, and only Old Trap held: its floor lies below the doors).
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            String code = null;
            for (int cell : new int[]{0, 5, 30, 35, 2, 33, 12, 17}) {
                Object planned = ModUnderTest.staticCall(FLOOR_GEN, "plan", new Class<?>[]{floor.getClass(), int.class, int.class,
                        Map.class}, new Object[]{floor, 3, 4, Map.of(cell, "Old Trap")});
                if (planned != null && String.valueOf(ModUnderTest.call(planned, "keptPins", new Class<?>[0], new Object[0])).contains("Old Trap")) {
                    code = (String) ModUnderTest.call(planned, "code", new Class<?>[0], new Object[0]);
                    break;
                }
            }
            if (code == null) {
                throw new AssertionError("no F7 with Old Trap pinned could be planned");
            }
            final String floorCode = code;
            ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            java.util.function.Consumer<Minecraft> build = c -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                    "build", new Class<?>[]{Minecraft.class, String.class}, new Object[]{c, floorCode});
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                    java.util.function.Consumer.class, String.class}, new Object[]{mc, floorCode, build, "Generating Floor 7"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        println("MAP CODE: " + ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(SIM_STATE, "mapCode"))));
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
            }
        }
        mobRooms.sort((a, b) -> Double.compare(SimAutoClearTests.dist(me, a), SimAutoClearTests.dist(me, b)));
        // Every mob room cleared first; each part un-clears the rooms it uses.
        for (SimAutoClearTests.Room r : mobRooms) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
        }
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        int y = (int) Math.floor(me.y);
        // The first Trap room (or the maze) and the nearest other mob room that really have a floor spot inside them.
        String held = maze ? MAZE_ROOM : "Trap";
        SimAutoClearTests.Room trapRoom = null;
        BlockPos at = null;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (trapRoom == null && r.name().contains(held) && (at = spotIn(ctx, r, y, true, null)) != null) {
                trapRoom = r;
            }
        }
        if (trapRoom == null) {
            failures.add("setup: no " + held + " room with a floor spot on this floor");
            return;
        }
        final SimAutoClearTests.Room trapR = trapRoom;
        List<SimAutoClearTests.Room> cand = new ArrayList<>();
        for (SimAutoClearTests.Room r : mobRooms) {
            if (!r.name().contains("Trap") && !r.name().equals(standing)) {
                cand.add(r);
            }
        }
        cand.sort((m, n) -> Double.compare(Math.hypot(m.x() - trapR.x(), m.z() - trapR.z()),
                Math.hypot(n.x() - trapR.x(), n.z() - trapR.z())));
        SimAutoClearTests.Room target = null;
        BlockPos mobAt = null;
        for (SimAutoClearTests.Room r : cand) {
            if (target == null && (mobAt = spotIn(ctx, r, y, false, null)) != null) {
                target = r;
            }
        }
        if (target == null) {
            failures.add("setup: no mob room with a floor spot on this floor");
            return;
        }
        final String targetName = target.name();
        if (maze) {
            // By the door: the maze's chambers are barred, only the spot nearest the mob room can be walked out of.
            at = spotIn(ctx, trapRoom, y, false, mobAt);
        }
        final BlockPos trapAt = at;
        final BlockPos zombieAt = mobAt;
        if (far) {
            farInMaze(ctx, failures, trapRoom, targetName, at, mobAt, y);
            return;
        }
        println("setup: trap room " + trapRoom.name() + " at " + at.toShortString() + ", mob room " + targetName
                + " at " + mobAt.toShortString());
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(id);
                if (sp != null) {
                    sp.teleportTo(trapAt.getX() + 0.5, trapAt.getY(), trapAt.getZ() + 0.5);
                }
            });
        });
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround() && trapR.name().equals(
                SimAutoClear1020Tests.roomNameAt(mc.player.getX(), mc.player.getZ()))); i++) {
            ctx.waitTicks(1);
        }
        String now = SimAutoClear1020Tests.standingIn(ctx);
        println("standing in " + now + " at " + trapAt.toShortString() + ", clearing " + targetName);
        if (!trapR.name().equals(now)) {
            failures.add("setup: he is in " + now + ", not " + trapR.name());
            return;
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, zombieAt, k});
        });
        ctx.waitTicks(3);
        if (stuck) {
            walkStuck(ctx, failures, trapR, targetName);
            return;
        }
        final int[] outAt = {-1};
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{targetName}));
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "trap hold " + targetName,
                () -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        Consumer.class}, new Object[]{targetName, (Runnable) () -> { }, (Consumer<String>) s -> { }}), t -> {
                    if (outAt[0] < 0 && !trapR.name().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                        outAt[0] = t;
                    }
                });
        println("left the trap room at tick " + outAt[0] + " (case ran " + r.ticks + " ticks, uses " + r.uses + ")");
        if (outAt[0] < 0 || outAt[0] > 600) {
            failures.add("he did not leave " + trapR.name() + " within 600 ticks (left at " + outAt[0] + "): Auto Clear held there");
        }
        if (maze && failures.isEmpty()) {
            strayInMaze(ctx, failures, trapR, targetName, trapAt, zombieAt, y);
        }
    }

    /** The walk-stuck case: no walk out can move him; the clear must give up within 600 ticks, not walk out for ever. */
    private static void walkStuck(ClientGameTestContext ctx, List<String> failures, SimAutoClearTests.Room trapR,
                                  String targetName) {
        command(ctx, "effect give @a minecraft:slowness 600 255 true");
        ctx.waitTicks(5);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{targetName}));
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "trap walk stuck " + targetName,
                () -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        Consumer.class}, new Object[]{targetName, (Runnable) () -> { }, (Consumer<String>) s -> { }}), t -> { });
        int walkOuts = 0;
        int stuckWalks = 0;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoClear] in " + trapR.name() + ": walking out toward")) {
                walkOuts++;
            }
            if (l.contains("[ShortWalk]") && l.toLowerCase(Locale.ROOT).contains("stuck")) {
                stuckWalks++;
            }
        }
        println("walk stuck: " + walkOuts + " walk-out(s), " + stuckWalks + " stuck line(s); clear "
                + (r.finished ? "ended" : "still running") + " after " + r.ticks + " ticks (" + r.lastLine + ")");
        if (walkOuts == 0) {
            failures.add("walk stuck: the premise failed - no walk out of " + trapR.name() + " started");
        }
        if (!r.finished || r.ticks > 600) {
            failures.add("walk stuck: the clear was still walking out of " + trapR.name() + " after " + r.ticks
                    + " ticks (" + walkOuts + " walk-outs): no cap");
        }
    }

    private static void command(ClientGameTestContext ctx, String cmd) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), cmd);
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 100);
    }

    /** Part 2 of the maze case: the mob room's only starred zombie stands about 5 blocks into the maze. */
    private static void strayInMaze(ClientGameTestContext ctx, List<String> failures, SimAutoClearTests.Room mazeRoom,
                                    String targetName, BlockPos doorway, BlockPos start, int y) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "clear", new Class<?>[]{Minecraft.class}, new Object[]{mc}));
        ctx.waitTicks(5);
        int dx = Integer.signum(doorway.getX() - start.getX());
        int dz = Integer.signum(doorway.getZ() - start.getZ());
        boolean alongX = Math.abs(doorway.getX() - start.getX()) >= Math.abs(doorway.getZ() - start.getZ());
        BlockPos deep = spotIn(ctx, mazeRoom, y, false, doorway.offset(alongX ? dx * 5 : 0, 0, alongX ? 0 : dz * 5));
        if (deep == null || deep.distManhattan(doorway) < 3) {
            failures.add("setup: no maze floor spot about 5 blocks past the doorway " + doorway.toShortString() + " (" + deep + ")");
            return;
        }
        teleport(ctx, start);
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround() && targetName.equals(
                SimAutoClear1020Tests.roomNameAt(mc.player.getX(), mc.player.getZ()))); i++) {
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, deep, k});
        });
        ctx.waitTicks(3);
        println("part 2: standing in " + SimAutoClear1020Tests.standingIn(ctx) + ", " + targetName + "'s zombie at "
                + deep.toShortString() + " in the maze (doorway " + doorway.toShortString() + ")");
        final int[] inMaze = {0, -1};
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{targetName}));
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "maze stray " + targetName,
                () -> ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class,
                        Consumer.class}, new Object[]{targetName, (Runnable) () -> { }, (Consumer<String>) s -> { }}), t -> {
                    if (mazeRoom.name().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                        inMaze[0]++;
                        inMaze[1] = inMaze[1] < 0 ? t : inMaze[1];
                    }
                });
        println("part 2: " + inMaze[0] + " tick(s) standing in the maze (first at " + inMaze[1] + "), clear ended "
                + r.finished + " after " + r.ticks + " ticks, uses " + r.uses + ", traveled "
                + String.format(Locale.ROOT, "%.1f", r.travelled));
        if (inMaze[0] > 0) {
            failures.add("part 2: he stood in " + mazeRoom.name() + " for " + inMaze[0] + " tick(s) from tick " + inMaze[1]
                    + " - no ability works there, so no stand may be picked in it");
        }
        if (!r.finished || r.ticks > 800) {
            failures.add("part 2: the clear did not end within 800 ticks (" + r.ticks + ", ended " + r.finished + ")");
        }
    }

    private static void farInMaze(ClientGameTestContext ctx, List<String> failures, SimAutoClearTests.Room mazeRoom,
                                  String targetName, BlockPos doorway, BlockPos start, int y) {
        int dx = Integer.signum(doorway.getX() - start.getX());
        int dz = Integer.signum(doorway.getZ() - start.getZ());
        boolean alongX = Math.abs(doorway.getX() - start.getX()) >= Math.abs(doorway.getZ() - start.getZ());
        BlockPos deep = spotIn(ctx, mazeRoom, y, false, doorway.offset(alongX ? dx * 12 : 0, 0, alongX ? 0 : dz * 12));
        if (deep == null || deep.distManhattan(doorway) < 9) {
            failures.add("setup: no maze floor spot about 12 blocks past the doorway " + doorway.toShortString() + " (" + deep + ")");
            return;
        }
        teleport(ctx, start);
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround() && targetName.equals(
                SimAutoClear1020Tests.roomNameAt(mc.player.getX(), mc.player.getZ()))); i++) {
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{targetName}));
        UUID[] zombie = SimAcStraySolved1129Tests.spawn(ctx, targetName, start);
        if (zombie == null) {
            failures.add("setup: could not spawn the zombie");
            return;
        }
        SimAutoClear1020Tests.moveMob(ctx, zombie, Vec3.atBottomCenterOf(deep));
        ctx.waitTicks(3);
        // {ticks in the maze, tick the zombie went back, tick it was dead}
        final int[] at = {0, -1, -1};
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "maze far " + targetName, () -> {
            ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                    new Object[]{targetName, (Runnable) () -> { }, (Consumer<String>) s -> { }});
        }, t -> {
            if (mazeRoom.name().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                at[0]++;
            }
            if (t < HELD) {
                SimAutoClear1020Tests.moveMob(ctx, zombie, Vec3.atBottomCenterOf(deep));
            } else if (at[1] < 0) {
                at[1] = t;
                SimAutoClear1020Tests.moveMob(ctx, zombie, Vec3.atBottomCenterOf(start));
            } else if (at[2] < 0 && !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, zombie[0]))) {
                at[2] = t;
            }
        });
        List<String> log = LogTap.since(mark);
        List<String> trips = log.stream().filter(l -> l.contains("etherwarp toward") && l.contains(": stand ")).toList();
        long into = trips.stream().filter(l -> {
            String[] c = l.substring(l.indexOf(": stand ") + 8).split(" \\(")[0].split(", ");
            return mazeRoom.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(
                    Integer.parseInt(c[0]) + 0.5, Integer.parseInt(c[2]) + 0.5)));
        }).count();
        long skipped = log.stream().filter(l -> l.contains("no block to stand on within")).count();
        String line = String.format(Locale.US, "%s's zombie %s in the maze (doorway %s): %d trip(s) into the maze, %d tick(s) in it,"
                        + " %d skip line(s), put back at tick %d, dead at %d, clear ended %s after %d, uses %d", targetName,
                deep.toShortString(), doorway.toShortString(), into, at[0], skipped, at[1], at[2], r.finished, r.ticks, r.uses);
        println(line);
        if (into > 0 || at[0] > 0) {
            failures.add("Auto Clear went for a block of a room that refuses abilities: " + line);
        }
        if (at[1] < 0) {
            failures.add("the clear was over before the zombie came back: " + line);
        } else if (at[2] < 0 || at[2] - at[1] > BACK || r.uses == 0) {
            failures.add("the zombie back in " + targetName + " was not killed within " + BACK + " ticks: " + line);
        }
    }

    private static void teleport(ClientGameTestContext ctx, BlockPos to) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(id);
                if (sp != null) {
                    sp.teleportTo(to.getX() + 0.5, to.getY(), to.getZ() + 0.5);
                }
            });
        });
    }

    /** A floor spot (solid below, three clear blocks) inside the room's own bounds, nearest its center (a trap room: on the level most of its floor spots share, not in its pit); null if none. */
    private static BlockPos spotIn(ClientGameTestContext ctx, SimAutoClearTests.Room room, int yHint, boolean top,
                                   BlockPos near) {
        int cx = near == null ? room.x() : near.getX();
        int cz = near == null ? room.z() : near.getZ();
        AtomicReference<List<BlockPos>> found = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                List<BlockPos> list = new ArrayList<>();
                for (int dx = -14; dx <= 14; dx++) {
                    for (int dz = -14; dz <= 14; dz++) {
                        for (int yy = yHint - 12; yy <= yHint + 12; yy++) {
                            BlockPos f = BlockPos.containing(room.x() + 0.5 + dx, yy, room.z() + 0.5 + dz);
                            if (!level.getBlockState(f.below()).getCollisionShape(level, f.below()).isEmpty()
                                    && level.getBlockState(f).getCollisionShape(level, f).isEmpty()
                                    && level.getBlockState(f.above()).getCollisionShape(level, f.above()).isEmpty()
                                    && level.getBlockState(f.above(2)).getCollisionShape(level, f.above(2)).isEmpty()) {
                                list.add(f);
                                break;
                            }
                        }
                    }
                }
                java.util.Map<Integer, Integer> ys = new java.util.HashMap<>();
                for (BlockPos f : list) {
                    ys.merge(f.getY(), 1, Integer::sum);
                }
                list.sort((a, b) -> top && !ys.get(a.getY()).equals(ys.get(b.getY())) ? Integer.compare(ys.get(b.getY()), ys.get(a.getY())) : Double.compare(Math.abs(a.getX() - cx) + Math.abs(a.getZ() - cz)
                        + Math.abs(a.getY() - yHint) * 0.1, Math.abs(b.getX() - cx) + Math.abs(b.getZ() - cz)
                        + Math.abs(b.getY() - yHint) * 0.1));
                found.set(list);
            });
        });
        ctx.waitFor(mc -> found.get() != null, 200);
        for (BlockPos f : found.get()) {
            if (room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(f.getX() + 0.5, f.getZ() + 0.5)))) {
                return f;
            }
        }
        return null;
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
