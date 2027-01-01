package dev.testkit.gametest;

import static dev.testkit.gametest.mod.Mod.staticCall;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 1231-sim-lrooms: generated sim floors have L rooms (mod sim-real-lrooms-1231), as often as Hypixel's: 1.48 on an F7.
 *
 * <p>Planned: an L has three cells, another room stands in the quarter it leaves out (the whole F7 stays filled), and doors open
 * through the two walls round that quarter too. Built, on a floor with two such Ls: the live map names every cell as planned, the
 * room in the quarter holds its own blocks and not the piece of a room the L's capture has there, and every door of the Ls and of
 * those rooms can be walked through both ways. A guest's sim and his own read the same code, which is checked to come back whole.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimLRooms1231Tests implements FabricClientGameTest {
    private static final String NAME = "1231-sim-lrooms";
    private static final int ANY = Integer.MIN_VALUE;
    private static final int GRID = 11;
    private static final int FLOORS = 150;
    /** Share of a room's sampled blocks that are its own (doors and secrets change a few). */
    private static final int WHOLE = 85;

    /** One L on a floor: its room id, and the room in the quarter it leaves out. */
    private record Ell(int id, int inside, int corner) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Scenario.skip(NAME)) {
            SimRealFloors1231Tests.judge(NAME, run(ctx));
        }
    }

    private static List<String> run(ClientGameTestContext ctx) {
        SimRealFloors1231Tests.prepare(ctx, NAME, FLOORS);
        List<String> wrong = new ArrayList<>();
        int[] sum = new int[3];
        SimRealFloors1231Tests.Drawn[] build = new SimRealFloors1231Tests.Drawn[1];
        for (int i = 0; i < FLOORS; i++) {
            int n = i;
            ctx.runOnClient(mc -> {
                SimRealFloors1231Tests.Drawn d = SimRealFloors1231Tests.draw(7, ANY, ANY, null, null);
                List<Ell> ells = ells(d, "F7 #" + n + ": ", wrong);
                sum[0] += ells.size();
                for (Ell e : ells) {
                    int x = e.corner % GRID;
                    int z = e.corner / GRID;
                    sum[1] += inward(d, e, x > 0, -1) || inward(d, e, x < GRID - 1, 1) || inward(d, e, z > 0, -GRID)
                            || inward(d, e, z < GRID - 1, GRID) ? 1 : 0;
                }
                if (build[0] == null && ells.size() == 2) {
                    build[0] = d;
                }
            });
        }
        System.out.println("[" + NAME + "] " + sum[0] + " L rooms on " + FLOORS + " F7s, " + sum[1]
                + " with a door into the quarter they leave out");
        if (sum[0] < 1.2 * FLOORS || sum[0] > 1.75 * FLOORS || sum[1] == 0) {
            wrong.add(sum[0] + " L rooms on " + FLOORS + " floors (Hypixel: 1.48 each), " + sum[1] + " with a door inward");
        }
        if (build[0] == null) {
            wrong.add("no floor with two L rooms");
        } else {
            SimDoorHeightTests.build(ctx, build[0].code);
            try {
                built(ctx, build[0], wrong);
            } finally {
                SimDoorHeightTests.teardown(ctx);
            }
        }
        return wrong;
    }

    /** A door from the L into its empty quarter, {@code step} cells from that quarter's middle. */
    private static boolean inward(SimRealFloors1231Tests.Drawn d, Ell e, boolean onMap, int step) {
        return onMap && d.door[e.corner + step] != 0 && d.room[e.corner + 2 * step] == e.id;
    }

    private static List<Ell> ells(SimRealFloors1231Tests.Drawn d, String at, List<String> wrong) {
        List<Ell> out = new ArrayList<>();
        for (int id = 0; id < d.names.length; id++) {
            List<Integer> tiles = new ArrayList<>();
            for (int c = 0; c < GRID * GRID; c++) {
                if (d.room[c] == id && c % GRID % 2 == 0 && c / GRID % 2 == 0) {
                    tiles.add(c);
                }
            }
            if (!"L".equals(staticCall("roomsim.SimFloorGen", "shapeOf", d.names[id]))) {
                continue;
            }
            int x = tiles.stream().mapToInt(c -> c % GRID).min().orElse(0);
            int z = tiles.stream().mapToInt(c -> c / GRID).min().orElse(0);
            int inside = -1;
            int corner = -1;
            for (int c : new int[]{z * GRID + x, z * GRID + x + 2, (z + 2) * GRID + x, (z + 2) * GRID + x + 2}) {
                if (!tiles.contains(c)) {
                    corner = c;
                    inside = d.room[c];
                }
            }
            if (tiles.size() != 3 || inside < 0 || inside == id) {
                wrong.add(at + d.names[id] + " stands on " + tiles + ", in its empty quarter: " + inside);
            } else {
                out.add(new Ell(id, inside, corner));
            }
        }
        return out;
    }

    private static void built(ClientGameTestContext ctx, SimRealFloors1231Tests.Drawn d, List<String> wrong) {
        List<Ell> ells = ctx.computeOnClient(mc -> ells(d, "", wrong));
        ctx.runOnClient(mc -> {
            Object decoded = staticCall("roomsim.MapCode", "decode", d.code);
            if (!Arrays.equals((int[]) Mod.field(decoded, "cellRoom"), d.room)) {
                wrong.add("the map code does not hold the floor it was made from");
            }
            Object layout = staticCall("livemap.DungeonLayout", "capture");
            for (int c = 0; c < d.room.length; c++) {
                int room = (Integer) Mod.call(layout, "roomOfCell", c);
                String is = room < 0 ? "no room" : (String) Mod.call(layout, "name", room);
                String want = d.room[c] < 0 ? "no room" : d.names[d.room[c]];
                if (!want.equals(is)) {
                    wrong.add("the map's cell " + c + " is " + is + ", want " + want);
                }
            }
            int judged = 0;
            for (Object s : (List<?>) staticCall("roomsim.SimBuildAudit", "lastScores")) {
                String[] kv = String.valueOf(s).split("=");
                for (Ell e : ells) {
                    if (kv[0].equals(d.names[e.inside]) || kv[0].equals(d.names[e.id])) {
                        judged++;
                        if (Integer.parseInt(kv[1]) < WHOLE) {
                            wrong.add(kv[0] + " is only " + kv[1] + "% its own blocks");
                        }
                    }
                }
            }
            if (judged < 4) {
                wrong.add("only " + judged + " of the Ls and the rooms in their quarters were compared with their captures");
            }
        });
        for (Ell e : ells) {
            for (int id : new int[]{e.id, e.inside}) {
                SimRealFloors1231Tests.walkable(SimDoorHeightTests.check(ctx, d.code, d.names[id]), "", wrong);
            }
        }
    }
}
