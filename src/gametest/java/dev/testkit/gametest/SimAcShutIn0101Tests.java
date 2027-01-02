package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Auto Clear alone, no Autopilot, in the shut chamber of {@link SimPrisonStuck1231Tests} with three mob rooms left: no room is
 * given up on from a spot no warp leaves.
 * <ul>
 *   <li>0101-sim-acshut-dig: out with the Dungeon Breaker.</li>
 *   <li>0101-sim-acshut-walk: no tool: out on foot.</li>
 *   <li>0101-sim-acshut-boom: the opening shut with a wall of cracked bricks (2x2x2: fewer are decoration) and a Superboom in the hotbar: out through it.</li>
 *   <li>0101-sim-acshut-stuck: walled in two blocks thick with no tool: it stops and says where he is stuck, naming no room.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcShutIn0101Tests implements FabricClientGameTest {

    private static final String PREFIX = "0101-sim-acshut-";
    private static final String CLEAR = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError red = null;
        for (String c : new String[]{"dig", "walk", "boom", "stuck"}) {
            String name = PREFIX + c;
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!Mod.isCheat()) {
                Scenario.skipped(name, "Auto Clear is cheat build only");
                continue;
            }
            Integer render = SimTrapRoutes1121Tests.setUp(ctx, name);
            if (render == null) {
                continue;
            }
            Report.caseStarted(name);
            List<String> bad = new ArrayList<>();
            String did = "";
            try {
                SimAutoSecretTests.writeRoutes(ctx, Map.of());
                SimAutoCryptPrince1225Tests.bareFloor(ctx, SimPrisonStuck1231Tests.CODE);
                did = one(ctx, c, name, bad);
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                bad.add("threw: " + t);
            } finally {
                ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", false));
                ctx.waitTicks(2);
                ctx.runOnClient(mc -> {
                    Mod.staticCall("livemap.autoclear.ClearExecutor", "cancel");
                    Mod.staticCall("dungeonbreaker.BreakerCharges", "setTestClock", -1L);
                });
                SimTrapRoutes1121Tests.tearDown(ctx, render);
            }
            String detail = (bad.isEmpty() ? "" : String.join("; ", bad) + " | ") + did;
            String verdict = bad.isEmpty() ? "PASS" : "FAIL";
            System.out.println("[" + name + "] " + verdict + " - " + detail);
            Report.caseFinished(name, verdict, "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!bad.isEmpty()) {
                red = red == null ? new AssertionError(detail) : red;
            }
        }
        if (red != null) {
            throw red;
        }
    }

    private static String one(ClientGameTestContext ctx, String c, String name, List<String> bad) {
        switch (c) {
            case "dig" -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "DUNGEONBREAKER");
            case "boom" -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT");
            default -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        }
        int kept = 0;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            boolean keep = r.mob() && !r.name().equals("Prison Cell") && kept < 3;
            kept += keep ? 1 : 0;
            if (!keep && (r.mob() || "TRAP".equalsIgnoreCase(r.type()))) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        Vec3 stand = ctx.computeOnClient(mc -> SimPrisonStuck1231Tests.prison(SimPrisonStuck1231Tests.STAND));
        BlockPos opening = ctx.computeOnClient(mc -> BlockPos.containing(SimPrisonStuck1231Tests.prison(SimPrisonStuck1231Tests.OPENING)));
        if (c.equals("boom")) {
            crackedWall(ctx, opening, stand);
        } else {
            SimPrisonStuck1231Tests.opening(ctx, opening, Blocks.STONE_BRICKS);
        }
        if (c.equals("stuck")) {
            box(ctx, BlockPos.containing(stand));
        }
        // From the green room first: mapped from the shut chamber alone, the graph knows no outside.
        if (!SimPrisonStuck1231Tests.mapped(ctx)) {
            bad.add("the floor was never mapped from the green room - not a reproduction");
            return "";
        }
        if (!SimPlannerGapsTests.place(ctx, stand)) {
            bad.add("could not stand him in the chamber at " + stand);
            return "";
        }
        if (!SimPrisonStuck1231Tests.mapped(ctx) || ctx.computeOnClient(mc -> mc.player.position()).distanceTo(stand) > 1) {
            bad.add("the floor did not stay mapped with him on the stand - not a reproduction");
            return "";
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(CONFIG), "setEnabled", true);
            ModUnderTest.staticCall(CLEAR, "start");
        });
        boolean stuck = c.equals("stuck");
        int left = -1;
        int over = -1;
        for (int t = 1; t <= 300 && left < 0 && over < 0; t++) {
            ctx.waitTicks(1);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            left = Math.hypot(at.x - stand.x, at.z - stand.z) > 16 ? t : -1;
            over = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(CLEAR, "isStandaloneRun")) ? -1 : t;
        }
        List<String> log = LogTap.since(mark);
        log.stream().filter(l -> l.contains("[Path]") || l.contains("[AutoClear]") || l.contains("no warp leaves") || l.contains("pocket")
                || l.contains("iving up") || l.contains("topped")).limit(120).forEach(l -> System.out.println("[" + name + "] " + l));
        long shut = count(log, "shut in:");
        long wrong = log.stream().filter(l -> l.contains("Giving up on") || l.contains("gave up on")).count();
        long digs = count(log, "[Path] digging ");
        long walks = count(log, "- walking to ");
        long booms = count(log, ": Superboom on ");
        if (shut == 0 && !c.equals("dig")) {
            bad.add("he was never shut in - not a reproduction");
        }
        if (wrong > 0) {
            bad.add(wrong + " line(s) give up a room he could not set out for");
        }
        if (stuck) {
            if (over < 0 || left >= 0 || count(log, "stuck at ") == 0) {
                bad.add("it did not stop and say he is stuck");
            }
        } else if (left < 0) {
            bad.add("still in the chamber" + (over < 0 ? "" : ", Auto Clear ended after " + over + " tick(s)"));
        }
        if (c.equals("dig") && digs == 0 || c.equals("walk") && walks == 0 || c.equals("boom") && booms == 0) {
            bad.add("he did not " + c);
        }
        return "out after " + left + " tick(s), ended after " + over + ", shut in " + shut + " time(s), " + digs + " dig(s), " + walks
                + " walk(s), " + booms + " Superboom(s), given up " + wrong + ", rooms left " + kept;
    }

    private static long count(List<String> log, String what) {
        return log.stream().filter(l -> l.contains(what)).count();
    }

    /** The opening's two blocks, the two beside them and the four behind those on the far side from {@code stand}. */
    private static void crackedWall(ClientGameTestContext ctx, BlockPos low, Vec3 stand) {
        SimPrisonStuck1231Tests.onServer(ctx, l -> {
            Direction out = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (open(l, low.relative(d)) && open(l, low.relative(d.getOpposite()))
                        && (out == null || Vec3.atCenterOf(low.relative(d)).distanceTo(stand) > Vec3.atCenterOf(low.relative(out)).distanceTo(stand))) {
                    out = d;
                }
            }
            if (out == null) {
                throw new AssertionError("nothing leads through the opening at " + low);
            }
            Direction side = open(l, low.relative(out.getClockWise())) ? out.getCounterClockWise() : out.getClockWise();
            System.out.println("[" + PREFIX + "boom] cracked wall at " + low + ", out " + out + ", beside " + side);
            for (BlockPos b : List.of(low, low.relative(side), low.relative(out), low.relative(side).relative(out))) {
                l.setBlockAndUpdate(b, Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
                l.setBlockAndUpdate(b.above(), Blocks.CRACKED_STONE_BRICKS.defaultBlockState());
            }
        });
    }

    private static boolean open(ServerLevel l, BlockPos b) {
        return l.getBlockState(b).getCollisionShape(l, b).isEmpty();
    }

    /** A 3x3x3 space round {@code feet} in two layers of stone bricks: a thin lid would be landed on from below. */
    private static void box(ClientGameTestContext ctx, BlockPos feet) {
        SimPrisonStuck1231Tests.onServer(ctx, l -> {
            for (int y = -2; y <= 4; y++) {
                for (int x = -3; x <= 3; x++) {
                    for (int z = -3; z <= 3; z++) {
                        boolean in = Math.abs(x) <= 1 && Math.abs(z) <= 1 && y >= 0 && y <= 2;
                        l.setBlockAndUpdate(feet.offset(x, y, z), (in ? Blocks.AIR : Blocks.STONE_BRICKS).defaultBlockState());
                    }
                }
            }
        });
    }
}
