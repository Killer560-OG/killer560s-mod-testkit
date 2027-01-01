package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The secret chamber of Prison Cell on the route's own stand (alpha, 12-31 4:11 PM: 19 rooms cleared, then every trip out of it
 * failed and the Autopilot gave up on eight rooms): with its opening shut, so warps lead in and none out.
 * <ul>
 *   <li>1231-sim-prisonstuck-dig: one trip out of it with a Dungeon Breaker.</li>
 *   <li>1231-sim-prisonstuck-pilot: Dungeons Autopilot with three mob rooms left: out at once, no room given up on.</li>
 *   <li>1231-sim-prisonstuck-walk: the same without a tool, the opening shut all along: out on foot (down the vines), no room blamed.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimPrisonStuck1231Tests implements FabricClientGameTest {

    private static final String PREFIX = "1231-sim-prisonstuck-";
    private static final String CLEAR = "livemap.autoclear.ClearExecutor";
    /** Room-relative: where the route takes the chest. */
    private static final double[] STAND = {6.5, 76.0, 22.5};
    /** The lower of the opening's two blocks, open in the bundled capture. Shut, the planner's counts are the live log's (45 landings). */
    private static final double[] OPENING = {2.5, 75.5, 17.5};
    static final String CODE = "MC2:CxUISWNlIEZpbGwIRW50cmFuY2UEUXVpeglTdXBlcnRhbGwFRmFpcnkHQnV0dG9ucwZNdXNldW0ETG9ncwpBcnJvdyBUcmFwBlJpdHVhbAVCbG9vZANQaXQIT2xkIFRyYXAJT3Zlcmdyb3duCVF1YWQgTGF2YQtQcmlzb24gQ2VsbAtTYXJjb3BoYWd1cw9QcmVzc3VyZSBQbGF0ZXMHR3Jhbml0ZQZHcmF2ZWwESGFsbAAUAQAUAQAUAQAUAQAUAQEAAAAVAgEAAAABAgAAAAACAQEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAMAwAAAAAGAgAGAgAGAgEAAAAFAwEAAAAEAgAEAgAEAgAMAwAAAAAGAgAGAgAGAgAAAAAAAAAAAAAEAgAEAgAEAgAMAwEAAAAGAgAGAgAGAgAAAAARAQAAAAAEAgAEAgAEAgAMAwAAAAAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAEAAAAMAwAAAAAPAwEAAAAHAwAHAwAHAwAAAAATAwAAAAANAwAMAwAAAAAAAAAAAAAHAwAHAwAHAwAAAAEAAAAAAAAAAAAMAwAAAAAOAgEAAAAHAwAHAwAHAwEAAAASAgASAgASAgAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAAAAADAgEAAAAQAgAAAAAIAQEAAAAJAAEAAAAKAwMAAAALAA";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError red = null;
        for (String c : new String[]{"dig", "pilot", "walk"}) {
            String name = PREFIX + c;
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!Mod.isCheat()) {
                Scenario.skipped(name, "the Dungeon Breaker way is cheat build only");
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
                SimAutoCryptPrince1225Tests.bareFloor(ctx, CODE);
                did = one(ctx, c, name, bad);
            } catch (Throwable t) {
                t.printStackTrace(System.out);
                bad.add("threw: " + t);
            } finally {
                ctx.runOnClient(mc -> {
                    SimAutoCryptPrince1225Tests.stop();
                    Mod.staticCall(CLEAR, "cancel");
                    Mod.staticCall("dungeonbreaker.BreakerCharges", "setTestClock", -1L);
                    SimAutoCryptPrince1225Tests.configure(false, false, "SOLO_300");
                    SimAutoCryptPrince1225Tests.paul("AUTO");
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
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
        boolean pilot = !c.equals("dig");
        if (c.equals("walk")) {
            SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        } else {
            SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "DUNGEONBREAKER");
        }
        int kept = 0;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            boolean keep = pilot && r.mob() && !r.name().equals("Prison Cell") && kept < 3;
            kept += keep ? 1 : 0;
            if (!keep && (r.mob() || "TRAP".equalsIgnoreCase(r.type()))) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        if (pilot) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimScore", "creditRoomSecrets",
                    new Class<?>[]{String.class, int.class}, new Object[]{"test", SimAutoCryptPrince1225Tests.score("secretsTotal")}));
        }
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        BlockPos goal = ctx.computeOnClient(mc -> mc.player.blockPosition().below());   // the green room's floor he starts on
        Vec3 stand = ctx.computeOnClient(mc -> prison(STAND));
        BlockPos opening = ctx.computeOnClient(mc -> BlockPos.containing(prison(OPENING)));
        opening(ctx, opening, Blocks.STONE_BRICKS);
        // From the green room first, as live: mapped from the shut chamber alone, the "warm" graph is its own 21 nodes and knows no outside.
        if (!mapped(ctx)) {
            bad.add("the floor was never mapped from the green room - not a reproduction");
            return "";
        }
        if (!SimPlannerGapsTests.place(ctx, stand)) {
            bad.add("could not stand him in the chamber at " + stand);
            return "";
        }
        if (!mapped(ctx) || ctx.computeOnClient(mc -> mc.player.position()).distanceTo(stand) > 1) {
            bad.add("the floor did not stay mapped with him on the stand - not a reproduction");
            return "";
        }
        long mark = LogTap.mark();
        if (pilot) {
            ctx.runOnClient(mc -> SimAutoCryptPrince1225Tests.configure(false, false, "SOLO_300"));
            if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autosecret.AutoSecretFeature", "startAutopilot")))) {
                bad.add("Dungeons Autopilot refused to start");
                return "";
            }
        } else {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub." + CLEAR, "etherPath",
                    new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{goal, null}));
        }
        int left = -1;
        boolean walk = c.equals("walk");
        for (int t = 1; t <= 240 && left < 0; t++) {
            ctx.waitTicks(1);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            if (Math.hypot(at.x - stand.x, at.z - stand.z) > 16) {
                left = t;
            }
        }
        List<String> log = LogTap.since(mark);
        log.stream().filter(l -> l.contains("[Path]") || l.contains("[AutoSecret] trip to ") || l.contains("trip failed") || l.contains("walking to ")
                || l.contains("Stuck at") || l.contains("iving up") || l.contains("] stopped")).limit(120)
                .forEach(l -> System.out.println("[" + name + "] " + l));
        long shut = log.stream().filter(l -> l.contains("shut in:")).count();
        long wrong = log.stream().filter(l -> l.contains("from the open floor") || l.contains("Giving up on")
                || l.contains("Couldn't get to")).count();
        int digs = (int) log.stream().filter(l -> l.contains("[Path] digging ")).count();
        if (shut == 0) {
            bad.add("he was never shut in - not a reproduction");
        }
        if (left < 0) {
            bad.add("still in the chamber");
        } else if (!walk && left > 60) {
            bad.add("out only after " + left + " tick(s)");
        }
        if (wrong > 0) {
            bad.add(wrong + " line(s) blame a room he could not set out for");
        }
        if (walk ? log.stream().noneMatch(l -> l.contains("[AutoSecret] walking to ")) : digs < 1) {
            bad.add(walk ? "he did not walk" : "no block was dug");
        }
        return "out after " + left + " tick(s), " + digs + " dig(s), shut in " + shut + " time(s), blamed " + wrong + ", rooms left " + kept;
    }

    /** Waits until the mod says its graph is warm and holds the whole floor (15283 nodes on this one), for a second on end. */
    private static boolean mapped(ClientGameTestContext ctx) {
        int held = 0;
        for (int i = 0; i < 3600 && held < 20; i++) {
            ctx.waitTicks(1);
            held = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("livemap.autoclear.EtherwarpPathfinder", "fullWarm")
                    && (Integer) Mod.staticCall("livemap.autoclear.EtherwarpPathfinder", "fullKnown") > 10_000) ? held + 1 : 0;
        }
        return held == 20;
    }

    private static void opening(ClientGameTestContext ctx, BlockPos low, net.minecraft.world.level.block.Block block) {
        onServer(ctx, l -> {
            l.setBlockAndUpdate(low, block.defaultBlockState());
            l.setBlockAndUpdate(low.above(), block.defaultBlockState());
        });
    }

    /** Client thread. */
    private static Vec3 prison(double... rel) {
        Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
        for (int r = 0; r < (Integer) Mod.call(layout, "roomCount"); r++) {
            if ("Prison Cell".equals(Mod.call(layout, "name", r))) {
                int[] cr = (int[]) Mod.call(layout, "clayRotation", r);
                try {
                    Object frame = Mod.cls("autoroutes.RouteCoords$Frame").getConstructor(String.class, int.class, int.class,
                            int.class).newInstance("Prison Cell", cr[0], cr[1], cr[2]);
                    return (Vec3) Mod.staticCall("autoroutes.RouteCoords", "toReal", frame, rel[0], rel[1], rel[2]);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new AssertionError("no Prison Cell on the map");
    }

    private static void onServer(ClientGameTestContext ctx, java.util.function.Consumer<net.minecraft.server.level.ServerLevel> act) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                act.accept(server.overworld());
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(2);
    }
}
