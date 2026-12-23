package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1206-sim-boulder-reread: the Boulder Solver reads the floor again while no button has been clicked. In the sim's
 * Boulder room the solver's first answer is read (the case acted), the client's floor grid is then changed to another
 * known board, and the solver must show that board's buttons within a few scans. After one click the floor is changed
 * back, and the answer must stay (a board he is working on is never re-solved).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBoulderReread1206Tests implements FabricClientGameTest {

    private static final String NAME = "1206-sim-boulder-reread";
    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.BoulderSolverFeature";
    private static final String COORDS = "com.killer560.hub.puzzlesolvers.PuzzleCoords";
    private static final String MAP = "com.killer560.hub.livemap.LiveMapFeature";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (!SimPuzzleSolveTests.seedRooms(ctx)) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Report.caseStarted(NAME);
        SuiteVerdict.expect(NAME);
        List<String> problems = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.BoulderSolverConfig"), "setEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
            });
            body(ctx, problems, facts);
        } catch (Throwable t) {
            problems.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimPuzzleSolveTests.teardown(ctx);
        }
        String detail = String.join("; ", problems.isEmpty() ? facts : problems);
        System.out.println("[" + NAME + "] " + (problems.isEmpty() ? "PASS " : "FAIL ") + detail);
        Report.caseFinished(NAME, problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!problems.isEmpty()) {
            throw new AssertionError(NAME + ": " + detail);
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> problems, List<String> facts) throws Exception {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Boulder"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        for (int t = 0; t < 900 && ctx.computeOnClient(mc -> clicks().isEmpty()); t++) {
            ctx.waitTicks(1);
        }
        List<BlockPos> first = ctx.computeOnClient(mc -> clicks());
        if (first.isEmpty()) {
            problems.add("the Boulder Solver never read the sim's board (no buttons to click): the case cannot act");
            return;
        }
        int[] cr = ctx.computeOnClient(mc -> (int[]) ModUnderTest.staticCall(MAP, "currentRoomClayAndRotation"));
        String k1 = ctx.computeOnClient(mc -> key(mc, cr));
        Map<String, List<List<Integer>>> solutions = solutions();
        if (!solutions.containsKey(k1)) {
            problems.add("the test's own key " + k1 + " is not a known board (the grid read differs from the mod's)");
            return;
        }
        // PuzzleCoords.real reads the live map, which only the client thread may.
        String k2 = ctx.computeOnClient(mc -> {
            for (Map.Entry<String, List<List<Integer>>> e : solutions.entrySet()) {
                if (!e.getKey().equals(k1) && !e.getValue().isEmpty() && !want(e.getValue(), cr).equals(first)
                        && e.getValue().size() != first.size()) {
                    return e.getKey();
                }
            }
            return null;
        });
        if (k2 == null) {
            problems.add("no second known board with a different answer");
            return;
        }
        final String k2f = k2;
        List<BlockPos> second = ctx.computeOnClient(mc -> want(solutions.get(k2f), cr));
        facts.add("first board " + k1 + " (" + first.size() + " buttons), changed to " + k2 + " (" + second.size() + " buttons)");

        // The board changes before any click: the answer must follow it.
        final String to = k2;
        ctx.runOnClient(mc -> paint(mc, cr, to));
        boolean reread = false;
        for (int t = 0; t < 100 && !reread; t++) {
            ctx.waitTicks(1);
            reread = ctx.computeOnClient(mc -> clicks()).equals(second);
        }
        String seen = ctx.computeOnClient(mc -> key(mc, cr));
        if (!to.equals(seen)) {
            problems.add("the changed floor did not stay on the client (reads " + seen + "): the case did not act");
            return;
        }
        if (!reread) {
            problems.add("the floor changed before any click and the solver kept the old board's buttons: "
                    + ctx.computeOnClient(mc -> clicks()) + ", want " + second);
            return;
        }

        // One click in, the board is his: a floor change is not read again.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SOLVER, "onPlayerInteract", new Class<?>[]{BlockPos.class}, new Object[]{second.get(0)}));
        List<BlockPos> rest = ctx.computeOnClient(mc -> clicks());
        if (rest.size() != second.size() - 1) {
            problems.add("a click on the first button left " + rest.size() + " of " + second.size() + " buttons");
            return;
        }
        ctx.runOnClient(mc -> paint(mc, cr, k1));
        ctx.waitTicks(60);
        List<BlockPos> after = ctx.computeOnClient(mc -> clicks());
        if (!after.equals(rest)) {
            problems.add("after his first click a floor change re-solved the board: " + after + ", want " + rest);
        }
        facts.add("reread before a click, kept after one (" + rest.size() + " buttons left)");
    }

    /** The mod's floor key: 6 rows x 7 cells at y 66, air 0, anything else 1. */
    private static String key(Minecraft mc, int[] cr) {
        StringBuilder key = new StringBuilder(42);
        for (int z = 24; z >= 9; z -= 3) {
            for (int x = 24; x >= 6; x -= 3) {
                key.append(mc.level.getBlockState(real(x, 66, z, cr)).isAir() ? '0' : '1');
            }
        }
        return key.toString();
    }

    private static void paint(Minecraft mc, int[] cr, String key) {
        int i = 0;
        for (int z = 24; z >= 9; z -= 3) {
            for (int x = 24; x >= 6; x -= 3) {
                mc.level.setBlock(real(x, 66, z, cr), (key.charAt(i++) == '1' ? Blocks.OAK_PLANKS : Blocks.AIR).defaultBlockState(), 3);
            }
        }
    }

    private static BlockPos real(int x, int y, int z, int[] cr) {
        return (BlockPos) ModUnderTest.staticCall(COORDS, "real", new Class<?>[]{int.class, int.class, int.class, int[].class},
                new Object[]{x, y, z, cr});
    }

    private static List<BlockPos> want(List<List<Integer>> solution, int[] cr) {
        List<BlockPos> out = new ArrayList<>();
        for (List<Integer> s : solution) {
            out.add(real(((Number) s.get(2)).intValue(), 65, ((Number) s.get(3)).intValue(), cr));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, List<List<Integer>>> solutions() throws Exception {
        Field f = Class.forName(SOLVER).getDeclaredField("SOLUTIONS");
        f.setAccessible(true);
        return (Map<String, List<List<Integer>>>) f.get(null);
    }

    /** The solver's remaining buttons, in order. */
    private static List<BlockPos> clicks() {
        try {
            Field f = Class.forName(SOLVER).getDeclaredField("currentPositions");
            f.setAccessible(true);
            List<BlockPos> out = new ArrayList<>();
            for (Object p : new ArrayList<>((List<?>) f.get(null))) {
                Method m = p.getClass().getDeclaredMethod("click");
                m.setAccessible(true);
                out.add((BlockPos) m.invoke(p));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
