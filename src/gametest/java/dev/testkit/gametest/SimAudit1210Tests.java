package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * simfix-1210 (mod branch simfix-1210, audit-1210-sim):
 * {@code 1210-sim-instascore} (each of the three insta clears counts one completed room),
 * {@code 1210-sim-rewardchest} (Ice Fill, Three Weirdos and Teleport Maze reward chests are not secrets; an ordinary chest
 * beside them still is), {@code 1210-sim-historyfloor} (a past M7 run rebuilt after an F3 is an F7 with a mimic).
 */
public final class SimAudit1210Tests {

    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String KEY_ROOM = "com.killer560.hub.roomsim.SimKeyRoom";
    private static final String DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String MIMIC = "com.killer560.hub.roomsim.SimMimic";
    private static final String HISTORY = "com.killer560.hub.roomsim.SimRunHistory";
    private static final String RECORD = "com.killer560.hub.runsummary.RunRecord";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    private SimAudit1210Tests() {
    }

    abstract static class Base implements FabricClientGameTest {
        abstract String name();

        abstract void body(ClientGameTestContext ctx, List<String> failures);

        @Override
        public void runTest(ClientGameTestContext ctx) {
            String name = name();
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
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
            ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
            ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase",
                    "isReady"), 2400);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                    new Object[]{"gametest"}));
            setClearOnEntry(ctx, false);
            List<String> failures = new ArrayList<>();
            try {
                body(ctx, failures);
            } catch (Throwable t) {
                failures.add("scenario threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOM, "disarm"));
                setClearOnEntry(ctx, true);
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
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
            if (!failures.isEmpty()) {
                System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
                throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
            }
            System.out.println("[" + name + "] PASS");
        }

        void say(String line) {
            System.out.println("[" + name() + "] " + line);
        }
    }

    private static void setClearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    private static void generate(ClientGameTestContext ctx, String floorName) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", floorName);
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(60);
    }

    private static void server(ClientGameTestContext ctx, java.util.function.BiConsumer<ServerLevel, ServerPlayer> what) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> what.accept(server.overworld(), server.getPlayerList().getPlayer(me)));
        });
        ctx.waitTicks(2);
    }

    private static void tp(ClientGameTestContext ctx, double x, double y, double z) {
        server(ctx, (level, sp) -> sp.teleportTo(level, x, y, z, Set.of(), 0f, 0f, false));
    }

    // ------------------------------------------------------------------ insta clears

    public static final class InstaScore extends Base {
        @Override
        String name() {
            return "1210-sim-instascore";
        }

        record Room(String name, BlockPos centre, String neighbour, int door) {
        }

        @Override
        void body(ClientGameTestContext ctx, List<String> failures) {
            generate(ctx, "F7");
            List<Room> rooms = ctx.computeOnClient(mc -> rooms());
            if (rooms.size() < 3) {
                failures.add("the premise failed (" + rooms.size() + " ordinary rooms with a neighbor)");
                return;
            }
            Room a = rooms.get(0);
            Room b = rooms.get(1);
            Room c = rooms.get(2);
            say("rooms " + a + ", " + b + ", " + c);

            // 1: a teleport in that stays.
            Room away = rooms.stream().filter(r -> r.centre().distSqr(a.centre()) > 1600).findFirst().orElse(null);
            if (away == null) {
                failures.add("the premise failed (no room 40 blocks from " + a.name() + ")");
                return;
            }
            int y = a.centre().getY() + 1;
            tp(ctx, away.centre().getX() + 0.5, y, away.centre().getZ() + 0.5);
            ctx.waitTicks(10);
            int before = cleared(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOM, "armForTest",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, a.name()}));
            ctx.waitTicks(5);
            tp(ctx, a.centre().getX() + 0.5, y, a.centre().getZ() + 0.5);
            ctx.waitTicks(15);
            expect(ctx, failures, "teleport in", a, before);

            // 2: its door clicked before its mobs were made.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOM, "disarm"));
            before = cleared(ctx);
            arm(ctx, b);
            server(ctx, (level, sp) -> ModUnderTest.staticCall(KEY_ROOM, "doorClicked",
                    new Class<?>[]{net.minecraft.server.MinecraftServer.class, List.class},
                    new Object[]{level.getServer(), List.of(cellCentre(b.door()))}));
            ctx.waitTicks(10);
            expect(ctx, failures, "door click", b, before);

            // 3: its wither door opened before its mobs were made.
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOM, "disarm"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(DOORS, "makeWitherDoor",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, c.door()}));
            ctx.waitTicks(20);
            before = cleared(ctx);
            arm(ctx, c);
            ctx.waitTicks(10);
            server(ctx, (level, sp) -> {
                BlockPos mid = cellCentre(c.door());
                for (int h = level.getMinY(); h <= level.getMaxY(); h++) {   // the sim floor's height varies per floor
                    level.setBlockAndUpdate(new BlockPos(mid.getX(), h, mid.getZ()), Blocks.AIR.defaultBlockState());
                }
            });
            ctx.waitTicks(10);
            expect(ctx, failures, "door opened", c, before);
        }

        private static BlockPos cellCentre(int cell) {
            return (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{cell});
        }

        private static void arm(ClientGameTestContext ctx, Room r) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(KEY_ROOM, "arm",
                    new Class<?>[]{Minecraft.class, String.class, boolean.class, String.class, int.class},
                    new Object[]{mc, r.name(), false, r.neighbour(), r.door()}));
        }

        private static int cleared(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "roomsCleared"));
        }

        private void expect(ClientGameTestContext ctx, List<String> failures, String how, Room r, int before) {
            boolean marked = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ROOM_STATE, "isCleared",
                    new Class<?>[]{String.class}, new Object[]{r.name()}));
            int now = cleared(ctx);
            say(how + ": " + r.name() + " checkmark=" + marked + ", completed rooms " + before + " -> " + now);
            if (!marked) {
                failures.add(how + ": " + r.name() + " was not insta cleared, nothing was tested");
            } else if (now != before + 1) {
                failures.add(how + ": " + r.name() + " has its checkmark but completed rooms went " + before + " -> " + now);
            }
        }

        /** Every ordinary room with a door to another room, one entry per room. */
        private static List<Room> rooms() {
            try {
                Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
                Class<?> cls = layout.getClass();
                int count = (Integer) cls.getMethod("roomCount").invoke(layout);
                int grid = Class.forName(LAYOUT).getField("GRID").getInt(null);
                var nameOf = cls.getMethod("name", int.class);
                var tilesOf = cls.getMethod("tiles", int.class);
                var entryOf = cls.getMethod("entry", int.class);
                List<Room> out = new ArrayList<>();
                for (int r = 0; r < count; r++) {
                    Object entry = entryOf.invoke(layout, r);
                    String name = (String) nameOf.invoke(layout, r);
                    if (entry == null || name == null
                            || !"NORMAL".equalsIgnoreCase((String) entry.getClass().getField("type").get(entry))) {
                        continue;
                    }
                    int[] tiles = (int[]) tilesOf.invoke(layout, r);
                    Room found = null;
                    for (int t : tiles) {
                        for (int step : new int[]{1, -1, grid, -grid}) {
                            int door = t + step;
                            if (found != null || door < 0 || door >= grid * grid || t + 2 * step < 0
                                    || t + 2 * step >= grid * grid
                                    || (Math.abs(step) == 1 && (t + 2 * step) / grid != t / grid)) {
                                continue;
                            }
                            for (int o = 0; o < count; o++) {
                                for (int other : (int[]) tilesOf.invoke(layout, o)) {
                                    if (found == null && o != r && other == t + 2 * step) {
                                        found = new Room(name, cellCentre(tiles[0]), (String) nameOf.invoke(layout, o), door);
                                    }
                                }
                            }
                        }
                    }
                    if (found != null) {
                        out.add(found);
                    }
                }
                return out;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not read the floor's layout", e);
            }
        }
    }

    // ------------------------------------------------------------------ reward chests

    public static final class RewardChest extends Base {
        /** Every block the sim server was asked to use, recorded ahead of the mod's own handlers. */
        private static final Set<BlockPos> USED = ConcurrentHashMap.newKeySet();
        private static boolean hooked;

        @Override
        String name() {
            return "1210-sim-rewardchest";
        }

        private static void hook() {
            if (hooked) {
                return;
            }
            hooked = true;
            Identifier first = Identifier.fromNamespaceAndPath("testkit", "simfix1210");
            UseBlockCallback.EVENT.addPhaseOrdering(first, Event.DEFAULT_PHASE);
            UseBlockCallback.EVENT.register(first, (player, level, hand, hit) -> {
                if (player instanceof ServerPlayer) {
                    USED.add(hit.getBlockPos().immutable());
                }
                return InteractionResult.PASS;
            });
        }

        @Override
        void body(ClientGameTestContext ctx, List<String> failures) {
            hook();
            room(ctx, failures, "Ice Fill", 2);
            room(ctx, failures, "Three Weirdos", 3);
            room(ctx, failures, "Teleport Maze", 1);
        }

        private void room(ClientGameTestContext ctx, List<String> failures, String room, int expected) {
            long builds = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
            ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
            Scenario.awaitSimBuild(ctx, builds);
            ctx.waitTicks(80);
            List<BlockPos> chests = ctx.computeOnClient(mc -> {
                List<BlockPos> out = new ArrayList<>();
                BlockPos at = mc.player.blockPosition();
                for (BlockPos p : BlockPos.betweenClosed(at.offset(-48, -30, -48), at.offset(48, 40, 48))) {
                    if (mc.level.getBlockState(p).is(Blocks.CHEST)) {
                        out.add(p.immutable());
                    }
                }
                return out;
            });
            say(room + ": chests " + chests);
            if (chests.size() != expected) {
                failures.add(room + ": expected " + expected + " reward chest(s), found " + chests);
                return;
            }
            for (BlockPos chest : chests) {
                int before = secrets(ctx);
                if (!use(ctx, chest)) {
                    failures.add(room + ": the click on " + chest.toShortString() + " never reached the server");
                    continue;
                }
                int now = secrets(ctx);
                say(room + ": reward chest " + chest.toShortString() + " secrets " + before + " -> " + now);
                if (now != before) {
                    failures.add(room + ": opening the reward chest at " + chest.toShortString() + " counted a secret");
                }
            }
            // Control: an ordinary chest still counts, so the clicks above would have.
            BlockPos plain = chests.get(0).above(3);
            server(ctx, (level, sp) -> level.setBlockAndUpdate(plain, Blocks.CHEST.defaultBlockState()));
            ctx.waitTicks(5);
            int before = secrets(ctx);
            if (!use(ctx, plain) || secrets(ctx) != before + 1) {
                failures.add(room + ": control - an ordinary chest at " + plain.toShortString() + " did not count a secret ("
                        + before + " -> " + secrets(ctx) + ")");
            }
        }

        /** Stands him beside the block and right clicks it; true once the server saw the use. */
        private static boolean use(ClientGameTestContext ctx, BlockPos p) {
            USED.remove(p);
            for (int attempt = 0; attempt < 3 && !USED.contains(p); attempt++) {
                tp(ctx, p.getX() + 0.5, p.getY(), p.getZ() - 0.7);
                ctx.waitTicks(1);
                ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(Vec3.atCenterOf(p), Direction.NORTH, p, false)));
                ctx.waitTicks(6);
                ctx.runOnClient(mc -> {
                    if (McCompat.screen(mc) != null) {
                        mc.player.closeContainer();
                    }
                });
                ctx.waitTicks(2);
            }
            return USED.contains(p);
        }

        private static int secrets(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound"));
        }
    }

    // ------------------------------------------------------------------ a past run's floor

    public static final class HistoryFloor extends Base {
        @Override
        String name() {
            return "1210-sim-historyfloor";
        }

        @Override
        void body(ClientGameTestContext ctx, List<String> failures) {
            generate(ctx, "F7");
            Object snapshot = ctx.computeOnClient(SimSavedRunTests::snapshot);
            Object run = ctx.computeOnClient(mc -> SimSavedRunTests.makeRun(snapshot, "M7"));
            generate(ctx, "F3");
            say("after the F3: floor " + label(ctx) + ", mimic " + mimic(ctx));
            if (!"F3".equals(label(ctx)) || mimic(ctx) != null) {
                failures.add("the premise failed (the F3 reads " + label(ctx) + ", mimic " + mimic(ctx) + ")");
                return;
            }
            long builds = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> {
                try {
                    ModUnderTest.staticCall(HISTORY, "load",
                            new Class<?>[]{Minecraft.class, Class.forName(RECORD)}, new Object[]{mc, run});
                } catch (ClassNotFoundException e) {
                    throw new AssertionError(e);
                }
            }));
            ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
            Scenario.awaitSimBuild(ctx, builds);
            ctx.waitTicks(60);
            say("the M7 run rebuilt: floor " + label(ctx) + ", mimic " + mimic(ctx));
            if (!"F7".equals(label(ctx))) {
                failures.add("the rebuilt M7 run reads floor " + label(ctx));
            }
            if (mimic(ctx) == null) {
                failures.add("the rebuilt M7 run has no mimic");
            }
        }

        private static String label(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(SIM_STATE, "floorLabel"));
        }

        private static Object mimic(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> ModUnderTest.staticCall(MIMIC, "chosen"));
        }
    }
}
