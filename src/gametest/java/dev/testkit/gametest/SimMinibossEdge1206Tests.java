package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;

/**
 * 1206-sim-miniboss-edge: a miniboss first seen on the one-block line between two map tiles (the map has no room there)
 * belongs to the room beside it. One placed on the edge of an ignored room must not be in the starred list; the control,
 * one placed the same way on the edge of a miniboss room that is not ignored, must be (so "not listed" is the room rule
 * and not a mob the list never saw). Both must stand where the map names no room while they are judged.
 */
public class SimMinibossEdge1206Tests implements FabricClientGameTest {

    private static final String CASE = "1206-sim-miniboss-edge";
    private static final String MAP = "com.killer560.hub.livemap.LiveMapFeature";
    private static final int[][] PROBES = {{0, 0}, {2, 0}, {-2, 0}, {0, 2}, {0, -2}, {4, 0}, {-4, 0}, {0, 4}, {0, -4}};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        List<String> problems = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SimMinibossIgnored1129Tests.LIB, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SimMinibossIgnored1129Tests.LIB, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setEnabled", true);
        });
        Report.caseStarted(CASE);
        try {
            body(ctx, problems, facts);
        } catch (Throwable t) {
            problems.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                SimBloodCampTests.prefs(false, false, false);
                ModUnderTest.staticCall(SimBloodRushTests.LOOKS, "resetForTest", new Class<?>[]{boolean.class}, new Object[]{true});
            });
            SimMobFloorTests.leave(ctx);
        }
        String detail = String.join("; ", problems.isEmpty() ? facts : problems);
        System.out.println("[" + CASE + "] " + (problems.isEmpty() ? "PASS " : "FAIL ") + detail);
        Report.caseFinished(CASE, problems.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(CASE);
        if (!problems.isEmpty()) {
            throw new AssertionError(CASE + ": " + detail);
        }
    }

    @SuppressWarnings("unchecked")
    private static void body(ClientGameTestContext ctx, List<String> problems, List<String> facts) {
        String other = ctx.computeOnClient(mc -> {
            for (String n : (List<String>) ModUnderTest.staticCall(SimMinibossIgnored1129Tests.LIB, "names")) {
                if (!SimMinibossIgnored1129Tests.LISTED.contains(n)
                        && "CHAMPION".equalsIgnoreCase((String) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimFloorGen", "typeOf",
                        new Class<?>[]{String.class}, new Object[]{n}))
                        && (Boolean) ModUnderTest.staticCall(SimMinibossIgnored1129Tests.LIB, "isUsable", new Class<?>[]{String.class}, new Object[]{n})
                        && (Integer) ModUnderTest.staticCall(SimMinibossIgnored1129Tests.LIB, "cellFootprint", new Class<?>[]{String.class}, new Object[]{n}) == 1) {
                    return n;
                }
            }
            return null;
        });
        if (other == null) {
            problems.add("no usable one-cell miniboss room outside the ignored list");
            return;
        }
        int control = onEdge(ctx, other, problems, facts);
        if (control == -2) {
            problems.add(other + " could not be pinned on a grid-edge cell with a block off the map beside it");
            return;
        }
        if (control >= 0 && control != 1) {
            problems.add(other + " (not ignored): its edge miniboss should be in the starred list, saw " + control
                    + " (the list never saw the mob: the case proves nothing)");
        }
        int tried = 0;
        for (String room : SimMinibossIgnored1129Tests.LISTED) {
            if (tried >= 2 || !problems.isEmpty()) {
                break;
            }
            int n = onEdge(ctx, room, problems, facts);
            if (n == -2) {
                continue;
            }
            tried++;
            if (n > 0) {
                problems.add(room + " (ignored): its miniboss standing on the tile edge is in the starred list (" + n + ")");
            }
        }
        if (tried == 0 && problems.isEmpty()) {
            problems.add("none of the ignored rooms could be pinned");
        }
    }

    private static String roomAt(double x, double z) {
        return (String) ModUnderTest.staticCall(MAP, "roomNameAt", new Class<?>[]{double.class, double.class}, new Object[]{x, z});
    }

    /** The first room the mod's own probe order finds from a spot. */
    private static String probed(double x, double z) {
        for (int[] p : PROBES) {
            String r = roomAt(x + p[0], z + p[1]);
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    /**
     * Pins {@code room}, puts a Shadow Assassin on the tile edge beside it and reads the starred list.
     * @return how many minibosses on the edge spot are listed; -1 a problem was recorded; -2 the room cannot be pinned
     */
    private static int onEdge(ClientGameTestContext ctx, String room, List<String> problems, List<String> facts) {
        // Cells on the grid's west column or north row: the map names a room for every block between two filled tiles
        // (the gap goes to the nearer tile), so the only block beside a room it names nothing for is past the grid's edge.
        for (int cell : new int[]{12, 18, 2, 3, 6, 24, 1, 4}) {
            String code = ctx.computeOnClient(mc -> SimMiniSpawn1121Tests.plan(room, cell));
            if (code == null) {
                continue;
            }
            SimMinibossIgnored1129Tests.buildFloor(ctx, code);
            double[] at = SimMinibossIgnored1129Tests.spotIn(ctx, room);
            if (at == null) {
                problems.add(room + ": no starred mob stands in it to borrow a spot from");
                return -1;
            }
            // Walk west and north from the mob's spot to the first block the map has no room for and whose probes name this room.
            double[] edge = ctx.computeOnClient(mc -> {
                for (int[] dir : new int[][]{{-1, 0}, {0, -1}}) {
                    for (int d = 1; d <= 40; d++) {
                        double x = Math.floor(at[0]) + 0.5 + dir[0] * d;
                        double z = Math.floor(at[2]) + 0.5 + dir[1] * d;
                        String r = roomAt(x, z);
                        if (r == null) {
                            if (room.equals(probed(x, z))) {
                                return new double[]{x, z};
                            }
                            break;
                        }
                        if (!room.equals(r)) {
                            break;
                        }
                    }
                }
                return null;
            });
            if (edge == null) {
                facts.add(room + " in cell " + cell + ": no block beside it where the map names no room");
                continue;
            }
            int y = (int) Math.floor(at[1]);
            BlockPos feet = BlockPos.containing(edge[0], y, edge[1]);
            Object name = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", "SHADOW_ASSASSIN");
            SimBloodRushTests.onServer(ctx, (level, sp) -> {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        level.setBlockAndUpdate(feet.offset(dx, -1, dz), Blocks.STONE.defaultBlockState());
                        level.setBlockAndUpdate(feet.offset(dx, 0, dz), Blocks.AIR.defaultBlockState());
                        level.setBlockAndUpdate(feet.offset(dx, 1, dz), Blocks.AIR.defaultBlockState());
                    }
                }
                sp.teleportTo(at[0], at[1], at[2]);
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "placeBoss", new Class<?>[]{
                        net.minecraft.server.level.ServerLevel.class, BlockPos.class, name.getClass(), double.class, float.class},
                        new Object[]{level, feet, name, 20.0, 0f});
                return true;
            });
            ctx.waitTicks(40);
            // {on the edge spot on the client, of those where the map names no room, of those in the starred list}
            int[] seen = ctx.computeOnClient(mc -> {
                int[] n = new int[3];
                @SuppressWarnings("unchecked")
                List<Object> starred = (List<Object>) ModUnderTest.staticCall("com.killer560.hub.mobesp.MobEspFeature", "starredMobs",
                        new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc});
                for (net.minecraft.world.entity.player.Player p : mc.level.players()) {
                    if (p == mc.player || !SimMinibossIgnored1129Tests.NAMES.contains(p.getName().getString())
                            || Math.hypot(p.getX() - edge[0], p.getZ() - edge[1]) > 1.5) {
                        continue;
                    }
                    n[0]++;
                    if (roomAt(p.getX(), p.getZ()) == null) {
                        n[1]++;
                    }
                    if (starred.contains(p)) {
                        n[2]++;
                    }
                }
                return n;
            });
            facts.add(room + ": miniboss on the edge at " + feet.toShortString() + " seen " + seen[0] + ", off every room " + seen[1]
                    + ", listed " + seen[2]);
            if (seen[0] != 1 || seen[1] != 1) {
                problems.add(room + ": the placed miniboss is not standing on the tile edge on the client (seen " + seen[0]
                        + ", where the map names no room " + seen[1] + "): the case did not act");
                return -1;
            }
            return seen[2];
        }
        return -2;
    }
}
