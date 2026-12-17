package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1216-logic-tpmaze-yawwrap (mod auditboss-tpmaze-1216, audit-boss-1216 finding 2): Teleport Maze's best-pad fallback
 * (no candidate is a known exit) must pick the pad most AHEAD of the look. It compared wrapped yaws without wrapping the
 * difference, so facing north (yaw near +-180) 179 against -180 read 359 and it picked the pad behind. One cell: the pad
 * he stands on, one north, one south, one east; facing yaw 179 (and 181, -179) the north pad must win.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class TpMazeYaw1216LogicTests implements FabricClientGameTest {
    private static final String NAME = "1216-logic-tpmaze-yawwrap";
    private static final String TM = "com.killer560.hub.puzzlesolvers.TeleportMazeSolverFeature";

    private static Field field(String name) throws ReflectiveOperationException {
        Field f = Class.forName(TM).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings("unchecked")
    private static void check(List<String> problems) throws ReflectiveOperationException {
        Field pads = field("tpPads");
        Field cells = field("realCells");
        Field correct = field("correctPortals");
        Set<BlockPos> visited = (Set<BlockPos>) field("visited").get(null);
        Object padsWas = pads.get(null);
        Object cellsWas = cells.get(null);
        Object correctWas = correct.get(null);
        Set<BlockPos> visitedWas = new LinkedHashSet<>(visited);
        BlockPos here = new BlockPos(0, 70, 0);
        BlockPos north = new BlockPos(0, 70, -5);
        BlockPos south = new BlockPos(0, 70, 5);
        BlockPos east = new BlockPos(5, 70, 0);
        try {
            Set<BlockPos> cell = new LinkedHashSet<>(List.of(here, north, south, east));
            pads.set(null, new LinkedHashSet<>(cell));
            List<Set<BlockPos>> list = new ArrayList<>();
            list.add(cell);
            cells.set(null, list);
            correct.set(null, new LinkedHashSet<BlockPos>());
            visited.clear();
            Vec3 pos = new Vec3(0.5, 71.0, 0.5);
            for (float yaw : new float[]{179f, 181f, -179f, -180f}) {
                Object best = ModUnderTest.staticCall(TM, "getBestPad", new Class<?>[]{Vec3.class, float.class},
                        new Object[]{pos, yaw});
                System.out.println("[" + NAME + "] facing yaw " + yaw + " -> best pad " + best);
                if (!north.equals(best)) {
                    problems.add("facing north (yaw " + yaw + ") the best pad was " + best + ", not the one ahead " + north);
                }
            }
            Object southBest = ModUnderTest.staticCall(TM, "getBestPad", new Class<?>[]{Vec3.class, float.class},
                    new Object[]{pos, 2f});
            if (!south.equals(southBest)) {
                problems.add("facing south (yaw 2) the best pad was " + southBest + ", not " + south);
            }
        } finally {
            pads.set(null, padsWas);
            cells.set(null, cellsWas);
            correct.set(null, correctWas);
            visited.clear();
            visited.addAll(visitedWas);
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                check(problems);
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
