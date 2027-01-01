package dev.testkit.gametest;

import static dev.testkit.gametest.mod.Mod.staticCall;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SimSeed;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

/**
 * The sim's floors look like Hypixel's (mod sim-real-maps-1231). The bounds are from 1,855 logged floors, wide enough for the
 * number of floors drawn here; the seeds are fixed ({@link SimSeed#replay}), so a red run is the same floor again.
 *
 * <ol>
 *   <li>1231-sim-real-floors, planned only. Every floor: one miniboss, one trap from F3 on and none before, a tree of doors,
 *       no room twice, every ordinary 1x1 with exactly as many doors as it has doorways, the Entrance on the edge, the whole
 *       main grid filled, puzzles and nothing else of a room's kind in the sixth column of F4-F6. Over all of them: how many
 *       puzzles, rooms to blood, rare rooms, how often the common rooms turn up. Then the sliders, a pin and a filter win.</li>
 *   <li>1231-sim-real-doors: two such F7s and one with Duncan (a landing with stairs to the sides behind one doorway) built, and every door of every room can be walked through both ways.</li>
 * </ol>
 * Sim only, so no GrimAC.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimRealFloors1231Tests implements FabricClientGameTest {
    private static final String PLAN = "1231-sim-real-floors";
    private static final String DOORS = "1231-sim-real-doors";
    private static final String GEN = "roomsim.SimFloorGen";
    private static final int ANY = Integer.MIN_VALUE;
    private static final int GRID = 11;
    private static final int F7_FLOORS = 240;
    private static final int OTHER_FLOORS = 25;
    private static final int[] MAIN_COLUMNS = {4, 4, 5, 5, 5, 5, 5, 6};
    private static final int[] ROWS = {4, 5, 5, 5, 5, 6, 6, 6};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Scenario.skip(PLAN)) {
            judge(PLAN, plan(ctx));
        }
        if (!Scenario.skip(DOORS)) {
            judge(DOORS, doors(ctx));
        }
    }

    static void judge(String name, List<String> wrong) {
        SimSeed.replay("");
        SuiteVerdict.expect(name);
        Report.caseStarted(name);
        if (!wrong.isEmpty()) {
            String why = wrong.size() + " problem(s): " + String.join("; ", wrong.subList(0, Math.min(12, wrong.size())));
            System.out.println("[" + name + "] FAIL: " + why);
            throw new AssertionError(why);
        }
        System.out.println("[" + name + "] PASS");
        Report.caseFinished(name, "PASS", "n/a (singleplayer)", "floors like Hypixel's", List.of(), List.of());
        SuiteVerdict.finished(name);
    }

    static void prepare(ClientGameTestContext ctx, String name, int seeds) {
        ctx.waitTicks(20);
        SimMapTests.copyRoomsForOthers();
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        SimSeed.caseStarted(name);
        SimSeed.replay("*=" + LongStream.rangeClosed(1, seeds).mapToObj(Long::toString).collect(Collectors.joining("+")));
    }

    /** A planned floor, its rooms counted by type and by doors. */
    static final class Drawn {
        String[] names;
        String[] types;
        int[] room;
        int[] door;
        int[] doors;
        int toBlood;
        String code;

        int count(String type) {
            return (int) Arrays.stream(types).filter(type::equals).count();
        }

        String at(int column, int row) {
            int id = room[row * 2 * GRID + column * 2];
            return id < 0 ? null : types[id];
        }
    }

    static Drawn draw(int floor, int puzzles, int toBlood, Map<Integer, String> pins, Predicate<String> allow) {
        Object f = Mod.enumValue(GEN + "$Floor", floor == 0 ? "ENTRANCE" : "F" + floor);
        Object planned = ModUnderTest.staticCall(Mod.ROOT + GEN, "plan", new Class<?>[]{f.getClass(), int.class, int.class, Map.class,
                Predicate.class}, new Object[]{f, puzzles, toBlood, pins, allow});
        if (planned == null) {
            throw new AssertionError("no floor was laid out");
        }
        Object decoded = Mod.field(planned, "decoded");
        Drawn d = new Drawn();
        d.code = (String) Mod.field(planned, "code");
        d.toBlood = (Integer) Mod.field(planned, "bloodDistance");
        d.names = (String[]) Mod.field(decoded, "nameTable");
        d.room = (int[]) Mod.field(decoded, "cellRoom");
        d.door = (int[]) Mod.field(decoded, "cellDoor");
        d.types = new String[d.names.length];
        d.doors = new int[d.names.length];
        for (int i = 0; i < d.names.length; i++) {
            d.types[i] = ((String) staticCall(GEN, "typeOf", d.names[i])).toUpperCase(java.util.Locale.ROOT);
        }
        for (int c = 0; c < GRID * GRID; c++) {
            if (d.door[c] != 0) {
                int step = c % GRID % 2 == 1 ? 1 : GRID;
                d.doors[d.room[c - step]]++;
                d.doors[d.room[c + step]]++;
            }
        }
        return d;
    }

    private static List<String> plan(ClientGameTestContext ctx) {
        prepare(ctx, PLAN, 4000);
        List<String> wrong = new ArrayList<>();
        Map<String, Integer> seen = new HashMap<>();
        double[] sums = new double[3];
        for (int floor = 0; floor < 8; floor++) {
            int floors = floor == 7 ? F7_FLOORS : OTHER_FLOORS;
            for (int i = 0; i < floors; i++) {
                int n = floor;
                String at = "F" + floor + " #" + i + ": ";
                ctx.runOnClient(mc -> {
                    Drawn d = draw(n, ANY, ANY, null, null);
                    structure(d, n, at, wrong);
                    if (n == 7) {
                        sums[0] += d.count("PUZZLE");
                        sums[1] += d.toBlood;
                        sums[2] += d.count("RARE");
                        for (String name : d.names) {
                            seen.merge(name, 1, Integer::sum);
                        }
                    }
                });
            }
        }
        // F7, real: 3.22 puzzles, 4.61 rooms to blood, a rare room on 3%.
        within("puzzles", sums[0] / F7_FLOORS, 2.9, 3.55, wrong);
        within("rooms to blood", sums[1] / F7_FLOORS, 4.1, 5.0, wrong);
        within("rare rooms", sums[2] / F7_FLOORS, 0, 0.08, wrong);
        // Real: Default 40%, New Trap 66%, a puzzle about 29%, a 1x1 corner room 12%.
        within("Default", seen.getOrDefault("Default", 0) / (double) F7_FLOORS, 0.27, 0.53, wrong);
        within("New Trap", seen.getOrDefault("New Trap", 0) / (double) F7_FLOORS, 0.53, 0.79, wrong);
        for (String puzzle : List.of("Boulder", "Creeper Beams", "Ice Fill", "Ice Path", "Quiz", "Teleport Maze", "Three Weirdos",
                "Tic Tac Toe", "Water Board", "Higher Blaze", "Lower Blaze")) {
            within(puzzle, seen.getOrDefault(puzzle, 0) / (double) F7_FLOORS, 0.15, 0.43, wrong);
        }
        for (String room : List.of("Mushroom", "Raccoon", "Locked Away", "Zodd", "Duncan", "Dip", "Admin", "Spikes")) {
            within(room, seen.getOrDefault(room, 0) / (double) F7_FLOORS, 0.02, 0.22, wrong);
        }
        System.out.println("[" + PLAN + "] F7: " + sums[0] / F7_FLOORS + " puzzles, " + sums[1] / F7_FLOORS + " to blood, "
                + sums[2] + " rare; " + seen);
        ctx.runOnClient(mc -> asked(wrong));
        return wrong;
    }

    private static void within(String what, double got, double low, double high, List<String> wrong) {
        if (got < low || got > high) {
            wrong.add(what + " " + got + " a floor, wanted " + low + " to " + high);
        }
    }

    private static void structure(Drawn d, int floor, String at, List<String> wrong) {
        if (d.count("CHAMPION") != 1 || d.count("TRAP") != (floor >= 3 ? 1 : 0) || d.count("BLOOD") != 1 || d.count("FAIRY") != 1) {
            wrong.add(at + "its special rooms are " + Arrays.toString(d.types));
        }
        if (new HashSet<>(List.of(d.names)).size() != d.names.length || List.of(d.names).containsAll(List.of("Higher Blaze", "Lower Blaze"))) {
            wrong.add(at + "a room twice, or both blazes: " + Arrays.toString(d.names));
        }
        int doors = (int) Arrays.stream(d.door).filter(k -> k != 0).count();
        if (doors != d.names.length - 1) {
            wrong.add(at + doors + " doors for " + d.names.length + " rooms");
        }
        for (int i = 0; i < d.names.length; i++) {
            if (d.types[i].equals("NORMAL") && (Integer) staticCall("roomsim.RoomLibrary", "cellFootprint", d.names[i]) == 1) {
                int kind = (Integer) staticCall("livemap.predict.RoomDoorways", "of", d.names[i]);
                int doorways = kind == doorways("THREE") ? 3 : kind == doorways("FOUR") ? 4 : 2;
                if (d.doors[i] != doorways) {
                    wrong.add(at + d.names[i] + " has " + d.doors[i] + " doors, not its " + doorways);
                }
            }
        }
        for (int r = 0; r < ROWS[floor]; r++) {
            for (int c = 0; c < 6; c++) {
                String type = d.at(c, r);
                if (c < MAIN_COLUMNS[floor] ? type == null : type != null && !type.equals("PUZZLE")) {
                    wrong.add(at + "cell " + c + "," + r + " holds " + type);
                }
                if ("ENTRANCE".equals(type) && c > 0 && r > 0 && c < MAIN_COLUMNS[floor] - 1 && r < ROWS[floor] - 1) {
                    wrong.add(at + "the Entrance is inside at " + c + "," + r);
                }
            }
        }
    }

    private static int doorways(String kind) {
        return (Integer) Mod.field("livemap.predict.RoomDoorways", kind);
    }

    /** What he sets wins over the odds: both sliders (also where no real floor goes), a pinned room, a filter. */
    private static void asked(List<String> wrong) {
        for (int i = 0; i < 12; i++) {
            for (int toBlood : new int[]{2, 5, 8}) {
                Drawn d = draw(7, 2 + i % 4, toBlood, null, null);
                if (d.toBlood != toBlood || d.count("PUZZLE") != 2 + i % 4) {
                    wrong.add("F7 asked for " + (2 + i % 4) + " puzzles, " + toBlood + " to blood: " + d.count("PUZZLE") + ", " + d.toBlood);
                }
            }
            Drawn low = draw(1, 3, 6, null, null);
            if (low.toBlood != 6 || low.count("PUZZLE") != 3) {
                wrong.add("F1 asked for 3 puzzles, 6 to blood: " + low.count("PUZZLE") + ", " + low.toBlood);
            }
            Drawn pinned = draw(7, ANY, ANY, Map.of(14, "Quiz"), null);
            int id = pinned.room[4 * GRID + 4];
            if (!pinned.names[id].equals("Quiz")) {
                wrong.add("the pinned Quiz's cell holds " + pinned.names[id]);
            }
            Drawn filtered = draw(7, 3, ANY, null, n -> !Set.of("Supertall", "Quiz", "Default", "Mossy").contains(n));
            for (String gone : List.of("Supertall", "Quiz", "Default", "Mossy")) {
                if (List.of(filtered.names).contains(gone)) {
                    wrong.add("a filtered room was used: " + gone);
                }
            }
        }
    }

    /** Keeps what a door check found, but for the doors the run itself opens: a wither, blood or entrance door is shut. */
    static void walkable(SimDoorHeightTests.Check check, String at, List<String> wrong) {
        for (String f : check.failures()) {
            String label = f.substring(0, f.indexOf(": "));
            boolean shut = f.contains("the passage is blocked") && check.lines().stream().anyMatch(l -> l.startsWith(label)
                    && l.matches(".*\\(first [^)]*(coal_block|red_terracotta|infested_chiseled_stone_bricks).*"));
            if (!shut) {
                wrong.add(at + f);
            }
        }
    }

    private static List<String> doors(ClientGameTestContext ctx) {
        prepare(ctx, DOORS, 8);
        List<String> wrong = new ArrayList<>();
        int doors = 0;
        for (int i = 0; i < 3; i++) {
            Map<Integer, String> pins = i == 2 ? Map.of(14, "Duncan") : null;
            Drawn d = ctx.computeOnClient(mc -> draw(7, ANY, ANY, pins, null));
            SimDoorHeightTests.build(ctx, d.code);
            for (String name : d.names) {
                SimDoorHeightTests.Check check = SimDoorHeightTests.check(ctx, d.code, name);
                doors += check.doors();
                walkable(check, "floor " + i + " ", wrong);
            }
            SimDoorHeightTests.teardown(ctx);
        }
        System.out.println("[" + DOORS + "] " + doors / 2 + " doors walked from both sides on 3 floors");
        if (doors < 90) {
            wrong.add("only " + doors + " door sides were looked at");
        }
        return wrong;
    }
}
