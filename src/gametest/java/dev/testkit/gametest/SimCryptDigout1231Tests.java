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
 * Gravel's upper chamber (killer560 12-31: "you just got stuck in a room trying to get crypts so amke sure it can dig itself out"):
 * a warp leads up into it beside a crypt's tomb and none leads out, though a vine shaft joins it to the room. He starts in it.
 * <ul>
 *   <li>1231-sim-digout-crypt: Dungeons Autopilot with two crypts short: the block in the way out is dug and both are blown.</li>
 *   <li>1231-sim-digout-charges: the breaker is empty for its first 20 ticks: the trip waits for a charge, then digs and arrives.</li>
 *   <li>1231-sim-digout-walk: no breaker: he goes out through the shaft on foot.</li>
 *   <li>1231-sim-digout-stuck: no tool and the shaft shut with bedrock: one chat line says so.</li>
 * </ul>
 * The first three stay in the chamber on a jar without the dig out.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimCryptDigout1231Tests implements FabricClientGameTest {

    private static final String PREFIX = "1231-sim-digout-";
    private static final String CLEAR = "livemap.autoclear.ClearExecutor";
    private static final String BREAKER = "roomsim.SimBreakerState";
    private static final String CRYPTS = "com.killer560.hub.roomsim.SimScore";
    /** Room-relative: his feet beside the tomb, the wall block whose dig opens the chamber, the shaft. */
    private static final double[] STAND = {34.5, 88.0, 13.5};
    private static final int[][] SHAFT = {{35, 86, 9}, {35, 85, 9}, {35, 84, 9}, {35, 83, 9}};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError red = null;
        for (String c : new String[]{"crypt", "charges", "walk", "stuck", "cold"}) {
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
                SimAutoCryptPrince1225Tests.bareFloor(ctx, SimAcBloodFirst1118Tests.FIXED_FLOOR);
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
        switch (c) {
            case "crypt" -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "HYPERION", "SUPERBOOM_TNT",
                    "DUNGEONBREAKER", "ENDER_PEARL");
            case "charges", "cold" -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "DUNGEONBREAKER");
            default -> SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID");
        }
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob() || "TRAP".equalsIgnoreCase(r.type())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.runOnClient(mc -> {
            SimAutoCryptPrince1225Tests.paul("FORCE_OFF");
            ModUnderTest.staticCall(CRYPTS, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                    new Object[]{"test", ((Integer) SimAutoCryptPrince1225Tests.score("secretsTotal") * 35 + 39) / 40});
            Mod.setField("roomsim.SimScore", "cryptsBlown", 3);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        BlockPos goal = ctx.computeOnClient(mc -> mc.player.blockPosition().below());   // the green room's floor he starts on
        Vec3 stand = ctx.computeOnClient(mc -> gravel(STAND));
        if (c.equals("stuck")) {
            for (int[] s : SHAFT) {
                BlockPos b = ctx.computeOnClient(mc -> BlockPos.containing(gravel(s[0] + 0.5, s[1] + 0.5, s[2] + 0.5)));
                onServer(ctx, mc -> mc.setBlockAndUpdate(b, Blocks.BEDROCK.defaultBlockState()));
            }
        }
        for (int i = 0; !c.equals("cold") && i < 3600 && !ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("livemap.autoclear.EtherwarpPathfinder",
                "fullWarm")); i++) {
            ctx.waitTicks(1);   // from the green room, as in a run: it starts where he stands
        }
        if (!SimPlannerGapsTests.place(ctx, stand)) {
            bad.add("could not stand him in Gravel's chamber at " + stand);
            return "";
        }
        ctx.runOnClient(mc -> SimAutoCryptPrince1225Tests.configure(c.equals("crypt"), false, "SOLO_300"));
        long mark = LogTap.mark();
        boolean pilot = !c.equals("charges");
        if (pilot) {
            if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autosecret.AutoSecretFeature", "startAutopilot")))) {
                bad.add("Dungeons Autopilot refused to start");
                return "";
            }
        } else {
            for (int i = 0; i < 20; i++) {   // until the breaker's lore reads 0
                ctx.runOnClient(mc -> spend());
                ctx.waitTicks(1);
            }
            ctx.runOnClient(mc -> {
                spend();
                ModUnderTest.staticCall("com.killer560.hub." + CLEAR, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                        new Object[]{goal, null});
            });
        }
        int left = -1;
        int early = 0;
        int cap = c.equals("crypt") ? 1200 : 400;
        int blown = 3;
        for (int t = 1; t <= cap; t++) {
            if (!pilot && t == 21) {
                ctx.runOnClient(mc -> Mod.staticCall("dungeonbreaker.BreakerCharges", "setTestClock", -1L));
            }
            if (!pilot && t <= 20) {
                ctx.runOnClient(mc -> spend());
                early = digs(mark);
            }
            ctx.waitTicks(1);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            if (left < 0 && Math.hypot(at.x - stand.x, at.z - stand.z) > 16) {
                left = t;
            }
            blown = ctx.computeOnClient(mc -> (Integer) SimAutoCryptPrince1225Tests.score("cryptsBlown"));
            if (left >= 0 && (!c.equals("crypt") || blown >= 5)) {
                break;
            }
        }
        List<String> log = LogTap.since(mark);
        int digs = digs(mark);
        long stuck = log.stream().filter(l -> l.contains("[CHAT]") && l.contains("Stuck at")).count();
        long walks = log.stream().filter(l -> l.contains("[AutoSecret] walking to ")).count();
        log.stream().filter(l -> l.contains("shut in:") || l.contains("[Path] digging") || l.contains("walking to ")
                || l.contains("Stuck at") || l.contains("trip to ")).limit(30).forEach(l -> System.out.println("[" + name + "] " + l));
        if (c.equals("stuck")) {
            if (left >= 0) {
                bad.add("he got out after " + left + " tick(s) - not a reproduction");
            }
            if (stuck != 1) {
                bad.add(stuck + " line(s) say he is stuck, want 1");
            }
        } else {
            if (left < 0) {
                bad.add("still in the chamber after " + cap + " tick(s)");
            }
            if (stuck != 0) {
                bad.add("said he is stuck");
            }
        }
        if (c.equals("cold") && log.stream().noneMatch(l -> l.contains("shut in while the floor graph warms up"))) {
            bad.add("the graph was warm already, or he waited for it");
        }
        if ((c.equals("crypt") || c.equals("charges") || c.equals("cold")) && digs < 1) {
            bad.add("no block was dug");
        }
        if (c.equals("crypt") && blown < 5) {
            bad.add("only " + blown + " crypts counted, want 5 of 3 at the start");
        }
        if (early > 0) {
            bad.add("dug " + early + " block(s) with an empty breaker");
        }
        if (c.equals("walk") && walks < 1) {
            bad.add("he never walked");
        }
        return "out after " + left + " tick(s), " + digs + " dig(s), " + walks + " walk(s), crypts " + blown + ", stuck line(s) " + stuck;
    }

    private static int digs(long mark) {
        return (int) LogTap.since(mark).stream().filter(l -> l.contains("[Path] digging ")).count();
    }

    /** Client thread: no charge, and none comes back this tick, neither in the sim nor in the mod's own count. */
    private static void spend() {
        Mod.setField(BREAKER, "charges", 0);
        Mod.setField(BREAKER, "rechargeCounter", 0);
        Mod.staticCall("dungeonbreaker.BreakerCharges", "setTestClock", 1000L);
    }

    /** Client thread. */
    private static Vec3 gravel(double... rel) {
        Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
        for (int r = 0; r < (Integer) Mod.call(layout, "roomCount"); r++) {
            if ("Gravel".equals(Mod.call(layout, "name", r))) {
                int[] cr = (int[]) Mod.call(layout, "clayRotation", r);
                try {
                    Object frame = Mod.cls("autoroutes.RouteCoords$Frame").getConstructor(String.class, int.class, int.class,
                            int.class).newInstance("Gravel", cr[0], cr[1], cr[2]);
                    return (Vec3) Mod.staticCall("autoroutes.RouteCoords", "toReal", frame, rel[0], rel[1], rel[2]);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new AssertionError("no Gravel on the map");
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
