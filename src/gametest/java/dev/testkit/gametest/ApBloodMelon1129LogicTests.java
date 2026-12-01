package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * 1129-logic-ap-blood-melon (mod ap-blood-melon-1129, his 11-29 F7 runs).
 * <ol>
 *   <li><b>stale trip</b>: Auto Secret's clear of Tomioka was marked done, its map trip failed before it began, and the
 *       failure was booked against the trip before it (Creeper Beams' PUZZLE): Tomioka stayed in clearsDone, was never a
 *       candidate again, and blood opened at 293. With trip = PUZZLE and Tomioka in clearsDone, a pathToRoom(..., CLEAR)
 *       that fails at once must take Tomioka out of clearsDone and leave puzzlesDone alone.</li>
 *   <li><b>roam pick</b>: Auto Clear's Basement roam, 21:47:09: after looking from three places every one of the five
 *       spots left was 1.4-7.6 blocks off, under the 8-block separation, so it gave up after one spot. With one spot tried
 *       the farthest one at least 4 off must be taken; with four tried the 8-block rule stands.</li>
 * </ol>
 * Cheat build only (Auto Secret and Auto Clear are).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ApBloodMelon1129LogicTests implements FabricClientGameTest {
    private static final String NAME = "1129-logic-ap-blood-melon";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AC = "com.killer560.hub.autoclear.AutoClearFeature";

    private static Field field(String cls, String name) throws ReflectiveOperationException {
        Field f = Class.forName(cls).getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    @SuppressWarnings("unchecked")
    private static void staleTrip(List<String> problems) throws ReflectiveOperationException {
        Field trip = field(AS, "trip");
        Field target = field(AS, "target");
        Field phase = field(AS, "phase");
        Set<String> clears = (Set<String>) field(AS, "clearsDone").get(null);
        Set<String> puzzles = (Set<String>) field(AS, "puzzlesDone").get(null);
        Class<?> tripType = trip.getType();
        Object was = phase.get(null);
        try {
            trip.set(null, ModUnderTest.enumValue(tripType.getName(), "PUZZLE"));
            target.set(null, "Tomioka");
            clears.add("Tomioka");
            puzzles.add("Tomioka");
            Class<?> roomCls = Class.forName("com.killer560.hub.livemap.RoomStatus$Room");
            Object room = roomCls.getConstructors()[0].newInstance(-1, "Tomioka", "MOB", 0, 0, false, false, -1,
                    new int[0], new int[0]);
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            Object ok = ModUnderTest.staticCall(AS, "pathToRoom", new Class<?>[]{layout.getClass(), roomCls, tripType},
                    new Object[]{layout, room, ModUnderTest.enumValue(tripType.getName(), "CLEAR")});
            System.out.println("[" + NAME + "] stale trip: pathToRoom " + ok + ", trip now " + trip.get(null)
                    + ", clearsDone has Tomioka " + clears.contains("Tomioka") + ", puzzlesDone has it "
                    + puzzles.contains("Tomioka"));
            if (!Boolean.FALSE.equals(ok)) {
                problems.add("stale trip: the map trip did not fail (nothing tested): " + ok);
            }
            if (clears.contains("Tomioka")) {
                problems.add("stale trip: Tomioka is still in clearsDone after its clear trip failed (never retried)");
            }
            if (!puzzles.contains("Tomioka")) {
                problems.add("stale trip: the CLEAR trip's failure took Tomioka out of puzzlesDone (booked to the last trip)");
            }
        } finally {
            clears.remove("Tomioka");
            puzzles.remove("Tomioka");
            ((java.util.Map<?, ?>) field(AS, "tripFailures").get(null)).remove("Tomioka");
            target.set(null, null);
            trip.set(null, null);
            phase.set(null, was);
        }
    }

    private static BlockPos roamPick(Collection<BlockPos> spots, Collection<Vec3> looked, int tried, double[] sep) {
        return (BlockPos) ModUnderTest.staticCall(AC, "roamPick", new Class<?>[]{Collection.class, Collection.class,
                Collection.class, int.class, double[].class}, new Object[]{spots, looked, List.of(), tried, sep});
    }

    private static void roam(List<String> problems) {
        List<BlockPos> spots = List.of(new BlockPos(-55, 70, -58), new BlockPos(-65, 70, -49), new BlockPos(-66, 70, -62),
                new BlockPos(-69, 68, -57), new BlockPos(-57, 68, -45));
        List<Vec3> looked = List.of(new Vec3(-61.5, 69, -59.5), new Vec3(-63.5, 71.05, -49.5),
                new Vec3(-53.5, 69.05, -48.5));
        double[] sep = new double[1];
        BlockPos one = roamPick(spots, looked, 1, sep);
        System.out.println("[" + NAME + "] roam: after 1 spot -> " + one + " at " + String.format("%.1f", sep[0]));
        if (one == null || sep[0] < 4.0) {
            problems.add("roam: with 1 of 4 spots tried and five spots 1.4-7.6 blocks off it gave up (" + one + ", "
                    + sep[0] + ")");
        }
        BlockPos four = roamPick(spots, looked, 4, sep);
        if (four != null) {
            problems.add("roam: with 4 spots tried a spot under 8 blocks off was still taken: " + four);
        }
        List<Vec3> close = new ArrayList<>(looked);
        for (BlockPos s : spots) {
            close.add(new Vec3(s.getX() + 0.5, s.getY() + 1.0, s.getZ() + 0.5));
        }
        if (roamPick(spots, close, 1, sep) != null) {
            problems.add("roam: a spot already looked from was taken again");
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Secret and Auto Clear are cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        ctx.runOnClient(mc -> {
            try {
                staleTrip(problems);
            } catch (ReflectiveOperationException | RuntimeException | Error e) {
                problems.add("stale trip threw " + e);
            }
            try {
                roam(problems);
            } catch (RuntimeException | Error e) {
                problems.add("roam threw " + e);
            }
        });
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }
}
