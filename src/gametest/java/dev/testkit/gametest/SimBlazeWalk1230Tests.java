package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1230-sim-blazewalk (mod blaze-lastspot-1230): Auto Blaze prices the trip from the last shot's spot to the secret
 * chest from a column of its table. Each spot's number must be what the mod's own planner plans from that spot to the
 * chest stand, in both rooms turned two ways.
 */
public class SimBlazeWalk1230Tests implements FabricClientGameTest {
    private static final String NAME = "1230-sim-blazewalk";
    private static final String MODEL = "com.killer560.hub.dungeon.DungeonModel";
    private static final String PATHFINDER = "com.killer560.hub.livemap.autoclear.EtherwarpPathfinder";
    private static final String CLEAR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String PLAN = "com.killer560.hub.autopuzzles.BlazePlan";

    private record Spot(int[] at, int walk) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Scenario.ensureRoomDatabase(ctx);
        if (!SimPuzzleSolveTests.seedRooms(ctx)) {
            throw new AssertionError("premise: no room captures on this machine");
        }
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        for (boolean higher : new boolean[]{false, true}) {
            String room = higher ? "Higher Blaze" : "Lower Blaze";
            List<Spot> spots = table(higher ? "H" : "L");
            int[] stand = higher ? new int[]{6, 116, 25} : new int[]{6, 66, 25};
            for (int turn = 0; turn < 4; turn += 2) {
                int rotation = turn;
                ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest",
                        new Class<?>[]{int.class}, new Object[]{rotation}));
                long before = Scenario.simBuildCount(ctx);
                ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                        new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
                ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
                Scenario.awaitSimBuild(ctx, before);
                ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
                ctx.waitTicks(100);
                ctx.waitFor(mc -> ModUnderTest.staticCall(MODEL, "currentRoomClayAndRotation") != null, 600);
                List<Vec3[]> pairs = ctx.computeOnClient(mc -> {
                    int[] cr = (int[]) ModUnderTest.staticCall(MODEL, "currentRoomClayAndRotation");
                    Vec3 to = feet(real(stand, cr));
                    List<Vec3[]> out = new ArrayList<>();
                    for (Spot spot : spots) {
                        out.add(new Vec3[]{feet(real(spot.at(), cr)), to});
                    }
                    return out;
                });
                for (double range : new double[]{57}) {
                    int[] warps = plan(ctx, pairs, range);
                    StringBuilder said = new StringBuilder();
                    for (int i = 0; i < warps.length; i++) {
                        int[] at = spots.get(i).at();
                        said.append(at[0]).append(',').append(at[1]).append(',').append(at[2]).append('=')
                                .append(warps[i]).append(' ');
                        if (range == 57) {
                            checked++;
                            if (warps[i] >= 0 && warps[i] != spots.get(i).walk()) {
                                wrong.add(room + " turn " + turn + " spot " + i + ": table " + spots.get(i).walk()
                                        + ", planner " + warps[i]);
                            }
                        }
                    }
                    println("WALK " + (higher ? "H" : "L") + " turn " + turn + " range " + (int) range + ": " + said);
                }
            }
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest",
                new Class<?>[]{int.class}, new Object[]{0}));
        SimMapPrecomputeTests.leaveSim(ctx);
        wrong.stream().limit(20).forEach(SimBlazeWalk1230Tests::println);
        if (!wrong.isEmpty()) {
            throw new AssertionError(wrong.size() + " of " + checked + " walk(s) of the table are not the planner's, e.g. "
                    + wrong.get(0));
        }
        println("PASS " + checked + " walk(s) of the table are the planner's");
    }

    /** The table's spots of one room: database block, and the walk column (-99 when the line has none). */
    private static List<Spot> table(String room) {
        List<Spot> out = new ArrayList<>();
        try (InputStream in = Class.forName(PLAN).getResourceAsStream("/assets/killer560smod/puzzles/blaze-plan.txt");
             BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            boolean on = false;
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                String[] p = line.split(" ");
                if (p[0].equals("room")) {
                    on = p[1].equals(room);
                } else if (on && p[0].equals("s")) {
                    out.add(new Spot(new int[]{Integer.parseInt(p[1]), Integer.parseInt(p[2]), Integer.parseInt(p[3])},
                            p.length > 5 ? Integer.parseInt(p[5]) : -99));
                }
            }
        } catch (IOException | ClassNotFoundException e) {
            throw new AssertionError(e);
        }
        return out;
    }

    /** The table's spots of one room ("L" or "H"), as database blocks. */
    static List<int[]> spots(String room) {
        return table(room).stream().map(Spot::at).toList();
    }

    static BlockPos real(int[] rel, int[] cr) {
        return (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class},
                new Object[]{rel[0], rel[1], rel[2], cr});
    }

    private static Vec3 feet(BlockPos p) {
        return new Vec3(p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5);
    }

    /** Warps of every pair (-1 = no plan), on the planner thread as a path pair is planned. */
    private static int[] plan(ClientGameTestContext ctx, List<Vec3[]> pairs, double range) {
        AtomicReference<int[]> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            Object cfg = ModUnderTest.staticCall(CLEAR, "pathConfig");
            Runnable task = () -> {
                int[] res = new int[pairs.size()];
                for (int i = 0; i < res.length; i++) {
                    Vec3[] pr = pairs.get(i);
                    BlockPos goal = BlockPos.containing(pr[1].x, pr[1].y - 0.5, pr[1].z);
                    List<?> path = (List<?>) ModUnderTest.staticCall(PATHFINDER, "findOptimalPath",
                            new Class<?>[]{Vec3.class, BlockPos.class, cfg.getClass(), double.class, layout.getClass(),
                                    long.class},
                            new Object[]{pr[0], goal, cfg, range, layout, 2_000_000_000L});
                    res[i] = path == null || path.isEmpty() ? -1 : path.size();
                }
                out.set(res);
            };
            ModUnderTest.staticCall(CLEAR, "onPlanner", new Class<?>[]{Runnable.class}, new Object[]{task});
        });
        for (int i = 0; i < 20 * 60 * 10 && out.get() == null; i++) {
            ctx.waitTicks(1);
        }
        if (out.get() == null) {
            throw new AssertionError("the planner did not answer " + pairs.size() + " plan(s)");
        }
        return out.get();
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
