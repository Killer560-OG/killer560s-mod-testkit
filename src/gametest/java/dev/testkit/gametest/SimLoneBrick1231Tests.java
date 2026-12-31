package dev.testkit.gametest;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/**
 * Which cracked stone bricks a sim Superboom opens, as Hypixel's do. STAYS: in a clear arena a lone brick, hit or in reach, and a
 * plate one block thick stay, a 2x2x2 goes and the brick sticking out of it stays, and the reach is a block's low corner within
 * 3 of the block in front of the face (so a wall counts one block further east than west). WALLS: in real rooms, at two
 * rotations, a boom at each recorded wall takes exactly that wall's blocks and no other cracked brick round it.
 */
public class SimLoneBrick1231Tests implements FabricClientGameTest {

    private static final String STAYS = "1231-sim-lonebrick-stays";
    private static final String WALLS = "1231-sim-lonebrick-walls";
    private static final String[] ROOMS = {"Waterfall", "Cathedral", "Pipes", "Redstone Crypt"};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : new String[]{STAYS, WALLS}) {
            if (!Scenario.skip(name)) {
                one(ctx, name);
            }
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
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
        String roomBefore = SimAutoRoutesTests.room;
        try {
            if (name.equals(STAYS)) {
                stays(ctx, failures, facts);
            } else {
                walls(ctx, failures, facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimAutoRoutesTests.room = roomBefore;
            SimWorldTests.teardown(ctx);
            String text = String.join("; ", failures) + (failures.isEmpty() ? "" : " | ") + facts;
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static List<BlockPos> box(BlockPos at, int x0, int y0, int z0, int x1, int y1, int z1) {
        return BlockPos.betweenClosedStream(at.offset(x0, y0, z0), at.offset(x1, y1, z1)).map(BlockPos::immutable).toList();
    }

    private static void stays(ClientGameTestContext ctx, List<String> failures, StringBuilder facts) {
        SimWorldTests.build(ctx, "Mossy");
        BlockPos hit = SimWorldTests.arena(ctx).offset(0, -1, 5);   // boomed on its top face
        List<BlockPos> cube = box(hit, 0, 0, 1, 1, 1, 2);
        trial(ctx, failures, facts, "a lone brick, hit", hit, List.of(hit), List.of());
        trial(ctx, failures, facts, "a lone brick beside the hit", hit, List.of(hit.east(2)), List.of());
        trial(ctx, failures, facts, "a plate one block thick", hit, box(hit, 0, 0, 1, 2, 2, 1), List.of());
        trial(ctx, failures, facts, "a 2x2x2", hit, cube, cube);
        List<BlockPos> stub = new ArrayList<>(cube);
        stub.add(hit.offset(0, 0, 3));
        trial(ctx, failures, facts, "a 2x2x2 with a brick sticking out", hit, stub, cube);
        List<BlockPos> east = box(hit, 3, 0, 0, 4, 1, 1);
        trial(ctx, failures, facts, "a wall 3 east", hit, east, east);
        trial(ctx, failures, facts, "a wall 4 east", hit, box(hit, 4, 0, 0, 5, 1, 1), List.of());
        trial(ctx, failures, facts, "a wall 3 west", hit, box(hit, -4, 0, 0, -3, 1, 1), List.of());
        List<BlockPos> west = box(hit, -3, 0, 0, -2, 1, 1);
        trial(ctx, failures, facts, "a wall 2 west", hit, west, west);
    }

    /** Lays {@code bricks}, booms the top of {@code hit}, and wants {@code goes} gone and every other brick standing. */
    private static void trial(ClientGameTestContext ctx, List<String> failures, StringBuilder facts, String what, BlockPos hit,
                              List<BlockPos> bricks, List<BlockPos> goes) {
        SimWorldTests.onServer(ctx, (level, sp) -> {
            for (BlockPos p : bricks) {
                level.setBlockAndUpdate(p, Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
            }
            return null;
        });
        ctx.waitTicks(2);
        String line = SimWorldTests.boom(ctx, hit, Direction.UP);
        Set<BlockPos> left = SimWorldTests.onServer(ctx, (level, sp) -> {
            Set<BlockPos> out = new HashSet<>();
            for (BlockPos p : bricks) {
                if (level.getBlockState(p).is(Blocks.CRACKED_STONE_BRICKS)) {
                    out.add(p);
                }
                level.setBlockAndUpdate(p, (p.getY() <= hit.getY() ? Blocks.STONE : Blocks.AIR).defaultBlockState());
            }
            return out;
        });
        Set<BlockPos> want = new HashSet<>(bricks);
        want.removeAll(goes);
        facts.append(what).append(": ").append(left.size()).append(" of ").append(bricks.size()).append(" left; ");
        if (line.isEmpty()) {
            failures.add(what + ": the Superboom never went off");
        } else if (!left.equals(want)) {
            failures.add(what + ": " + left.size() + " of " + bricks.size() + " bricks left, wanted " + want.size());
        }
    }

    private static void walls(ClientGameTestContext ctx, List<String> failures, StringBuilder facts) throws Exception {
        Map<String, int[][][]> recorded;
        var in = SimLoneBrick1231Tests.class.getResourceAsStream("/assets/killer560smod/boomwalls.json");
        if (in == null) {   // a jar from before the walls were recorded has none
            in = SimLoneBrick1231Tests.class.getResourceAsStream("/lonebrick-walls-1231.json");
        }
        try (var r = new InputStreamReader(in, StandardCharsets.UTF_8)) {
            recorded = new Gson().fromJson(r, new TypeToken<Map<String, int[][][]>>() {}.getType());
        }
        for (String room : ROOMS) {
            for (int rotation : new int[]{0, 90}) {
                String label = room + " at " + rotation;
                SimAutoRoutesTests.room = room;
                SimAutoRoutesTests.buildRoom(ctx, rotation);
                SimWorldTests.playerId = ctx.computeOnClient(mc -> mc.player.getUUID());
                List<List<BlockPos>> walls = ctx.computeOnClient(mc -> inWorld(room, recorded.get(room)));
                Set<BlockPos> gone = new HashSet<>();
                for (int w = 0; w < walls.size(); w++) {
                    List<BlockPos> wall = walls.get(w);
                    if (gone.containsAll(wall)) {
                        continue;   // it went with the one before it
                    }
                    Set<BlockPos> before = cracked(ctx, wall);
                    if (!before.containsAll(wall)) {
                        failures.add(label + " wall " + w + ": not all its " + wall.size() + " blocks are cracked brick in the room");
                        continue;
                    }
                    BlockPos hit = null;
                    Direction face = Direction.UP;
                    for (BlockPos p : wall) {
                        for (Direction d : Direction.values()) {
                            if (hit == null && SimWorldTests.onServer(ctx, (level, sp) -> level.getBlockState(p.relative(d)).isAir())) {
                                hit = p;
                                face = d;
                            }
                        }
                    }
                    if (hit == null) {
                        failures.add(label + " wall " + w + ": no open face to boom");
                        continue;
                    }
                    Set<BlockPos> want = new HashSet<>(wall);
                    Vec3 boom = Vec3.atCenterOf(hit.relative(face));
                    for (List<BlockPos> other : walls) {
                        if (other.stream().anyMatch(p -> Vec3.atLowerCornerOf(p).distanceTo(boom) <= 3)) {
                            want.addAll(other);
                        }
                    }
                    want.removeAll(gone);
                    SimWorldTests.boom(ctx, hit, face);
                    Set<BlockPos> went = new HashSet<>(before);
                    went.removeAll(cracked(ctx, wall));
                    want.retainAll(before);
                    gone.addAll(went);
                    facts.append(label).append(" wall ").append(w).append(": ").append(went.size()).append(" of ").append(before.size())
                            .append(" cracked bricks went; ");
                    if (!went.equals(want)) {
                        failures.add(label + " wall " + w + " (hit " + hit.toShortString() + " " + face + "): " + went.size()
                                + " bricks went, the wall is " + want.size());
                    }
                    if (before.size() <= want.size()) {
                        failures.add(label + " wall " + w + ": no other cracked brick near it (nothing tested)");
                    }
                }
            }
        }
    }

    /** Every cracked brick within 8 blocks of {@code wall}. */
    private static Set<BlockPos> cracked(ClientGameTestContext ctx, List<BlockPos> wall) {
        return SimWorldTests.onServer(ctx, (level, sp) -> {
            Set<BlockPos> out = new HashSet<>();
            BlockPos lo = wall.stream().reduce(BlockPos::min).orElseThrow();
            BlockPos hi = wall.stream().reduce(BlockPos::max).orElseThrow();
            for (BlockPos p : BlockPos.betweenClosed(lo.offset(-8, -8, -8), hi.offset(8, 8, 8))) {
                if (level.getBlockState(p).is(Blocks.CRACKED_STONE_BRICKS)) {
                    out.add(p.immutable());
                }
            }
            return out;
        });
    }

    private static List<List<BlockPos>> inWorld(String room, int[][][] walls) {
        Object placed = ((Collection<?>) Mod.staticCall("roomsim.SimRoomIndex", "placed")).stream()
                .filter(r -> room.equals(Mod.call(r, "name"))).findFirst().orElseThrow();
        int up = (Integer) Mod.staticCall("secrets.DungeonState", "simYOffset");
        Map<Integer, List<BlockPos>> out = new HashMap<>();
        try {
            Class<?> pos = Mod.cls("roomdatabase.RoomEntry$Pos");
            var real = Mod.cls("roomdatabase.RoomDatabase").getMethod("toRealCoord", pos, int.class, int.class, int.class);
            for (int w = 0; w < walls.length; w++) {
                List<BlockPos> cells = new ArrayList<>();
                for (int[] b : walls[w]) {
                    for (BlockPos p : BlockPos.betweenClosed(b[0], b[1] + up, b[2], b[3], b[4] + up, b[5])) {
                        Object at = pos.getConstructor().newInstance();
                        pos.getField("x").setInt(at, p.getX());
                        pos.getField("y").setInt(at, p.getY());
                        pos.getField("z").setInt(at, p.getZ());
                        cells.add(((BlockPos) real.invoke(null, at, Mod.call(placed, "clayX"), Mod.call(placed, "clayZ"),
                                Mod.call(placed, "rotation"))).immutable());
                    }
                }
                out.put(w, cells);
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        return new ArrayList<>(new java.util.TreeMap<>(out).values());
    }
}
