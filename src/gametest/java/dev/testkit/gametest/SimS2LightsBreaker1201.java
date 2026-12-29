package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Locale;

/**
 * 1201-sim-s2-lights-breaker (ap3-s2s3-1201, killer560 12-01: "the S2 keeps breaking as well whenever I teleport to it").
 * His live log: after a sim start at S2, Lights Aura (ActionGate actor above Breaker Aura) claimed the gate every tick while
 * its no-look click on an unlit Lights lever was held by GrimAC RotationPlace's buffer (GrimHitBuffer), sent nothing, and
 * Breaker Aura got no tick: the EE3 wall picks 53,132,140 / 53,133,140 broke from 0.3 blocks instead of 4.3 and AP3 ran him
 * into the wall at x 52.8 until he pressed a key.
 * <p>
 * Here: the boss started at S2, his Brute Combined EE3 start (nodes 38-62, fixture sim-s3/s2-ee3start-1201.route.txt) from
 * the S2 start, the real Breaker Aura on those two picks with his settings (Zero Ping, Auto Swap, Burst Multi Break, swap
 * delay 1), Lights Aura turned on in the tick AP3 goes on (on earlier it lights the last lever before the route) and the
 * place buffer held up every tick (as an earlier no-look click leaves it), so the Lights click is held. Standing on the
 * picks he is held at z 139.70, walks off the z 140 floor and stops on the quartz stair at x 52.80, his live spot. Judged: the Lights Aura did hold a
 * no-look click (else nothing was tested), both picks were air on the client while he was still at x >= 55 (a block and a
 * half before the wall), and he passed x 50 with AP3 still running.
 */
final class SimS2LightsBreaker1201 {

    static final String NAME = "1201-sim-s2-lights-breaker";
    private static final BlockPos[] PICKS = {new BlockPos(53, 132, 140), new BlockPos(53, 133, 140)};
    private static final int[][] LIGHTS = {{62, 136}, {58, 136}, {60, 135}, {60, 134}, {62, 133}, {58, 133}};

    private SimS2LightsBreaker1201() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        Path route = Files.createTempFile("s2lights1201", ".json");
        try (InputStream in = SimS2LightsBreaker1201.class.getResourceAsStream("/testkit-fixtures/sim-s3/s2-ee3start-1201.route.txt")) {
            if (in == null) {
                f.add("fixture s2-ee3start-1201.route.txt is missing from the testkit jar");
                return;
            }
            Files.copy(in, route, StandardCopyOption.REPLACE_EXISTING);
        }
        SimBossTests.start(ctx, "S2", true);
        // The route's nodes are his positions at dungeon speed: at the sim's default 100 he drifts past them and stalls.
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimSpeed", "set",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 600}));
        try {
            body(ctx, f, route);
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test over"});
                ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setEnabled", false);
                Object dx = ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig");
                ModUnderTest.set(dx, "setBreakerAuraEnabled", false);
                ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", false);
                ModUnderTest.call(dx, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{4});
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.lightsdevice.LightsDeviceConfig"), "setAuraEnabled", false);
                dev.testkit.gametest.mod.Mod.setField("util.GrimHitBuffer", "place", 0.0);
            });
            SimBossTests.cleanup(ctx);
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> f, Path route) throws Exception {
        String file = "trace-s2lights1201.json";
        ctx.runOnClient(mc -> {
            try {
                Object cfg = ModUnderTest.config(Ap3RuntimeTests.CONFIG);
                ModUnderTest.set(cfg, "setStrafe45", true);
                ModUnderTest.set(cfg, "setEnabled", false);
                ModUnderTest.staticCall(Ap3RuntimeTests.FEATURE, "setForceDungeon", new Class<?>[]{boolean.class}, new Object[]{false});
                Path dir = (Path) ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "directory");
                Files.createDirectories(dir);
                Files.copy(route, dir.resolve(file), StandardCopyOption.REPLACE_EXISTING);
                ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "select", new Class<?>[]{String.class}, new Object[]{file});
                ModUnderTest.staticCall(Ap3RuntimeTests.STORE, "reload");
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "give",
                        new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "DUNGEONBREAKER"});
                Object dx = ModUnderTest.config("com.killer560.hub.dungeonextras.DungeonExtrasConfig");
                ModUnderTest.set(dx, "setBreakerAuraEnabled", true);
                ModUnderTest.set(dx, "setBreakerAuraMultiBreak", false);
                // His live settings (26.3, 12-01): Burst Multi Break on, swap delay 1.
                ModUnderTest.set(dx, "setBreakerAuraBurstMultiBreak", true);
                ModUnderTest.call(dx, "setBreakerAuraSwapDelayTicks", new Class<?>[]{int.class}, new Object[]{1});
                ModUnderTest.set(dx, "setBreakerAuraZeroPing", true);
                ModUnderTest.set(dx, "setBreakerAuraAutoSwap", true);
                ModUnderTest.call(dx, "setBreakerAuraReach", new Class<?>[]{double.class}, new Object[]{4.5});
                Object store = ModUnderTest.staticCall("com.killer560.hub.dungeonextras.BreakerAuraStore", "getInstance");
                ModUnderTest.call(store, "clear", new Class<?>[0], new Object[0]);
                for (BlockPos q : PICKS) {
                    ModUnderTest.call(store, "addPick", new Class<?>[]{String.class}, new Object[]{q.getX() + "," + q.getY() + "," + q.getZ()});
                }
                // Lights Aura stays off until AP3 goes on: on before, it lights the last lever during the wait and no click is held.
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.lightsdevice.LightsDeviceConfig"), "setAuraEnabled", false);
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        SimBossTests.tp(ctx, 60.5, 132, 139, 117f, 0f);
        ctx.waitTicks(10);
        String solid = ctx.computeOnClient(mc -> {
            StringBuilder b = new StringBuilder();
            for (BlockPos q : PICKS) {
                b.append(mc.level.getBlockState(q).isAir() ? 'a' : 's');
            }
            return b.toString();
        });
        int unlit = ctx.computeOnClient(mc -> {
            int n = 0;
            for (int[] l : LIGHTS) {
                BlockState s = mc.level.getBlockState(new BlockPos(l[0], l[1], 142));
                if (s.getBlock() instanceof LeverBlock && !s.getValue(LeverBlock.POWERED)) {
                    n++;
                }
            }
            return n;
        });
        SimBossTests.println(NAME, "picks at the start " + solid + ", unlit Lights levers " + unlit);
        SimBossTests.expect(f, "both wall picks solid before the route", solid, "ss");
        // The sim lights its levers on its own schedule: whether the aura had a lever to click is judged by "held" below.
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            // An earlier no-look click leaves RotationPlace's buffer up (his log: "place buffer 0.9"): the Lights click is held.
            dev.testkit.gametest.mod.Mod.setField("util.GrimHitBuffer", "place", 0.9);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.lightsdevice.LightsDeviceConfig"), "setAuraEnabled", true);
            ModUnderTest.set(ModUnderTest.config(Ap3RuntimeTests.CONFIG), "setEnabled", true);
        });
        double airAtX = Double.NaN;
        double minX = 99;
        boolean stoppedEarly = false;
        int t = 0;
        for (; t < 100; t++) {
            // An earlier no-look click leaves RotationPlace's buffer up (his log: "place buffer 0.9"): the Lights click is held.
            ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("util.GrimHitBuffer", "place", 0.9));
            ctx.waitTick();
            Object[] s = ctx.computeOnClient(mc -> new Object[]{mc.player.getX(), mc.level.getBlockState(PICKS[0]).isAir()
                    && mc.level.getBlockState(PICKS[1]).isAir(), ModUnderTest.staticCall(Ap3RuntimeTests.EXEC, "isRunning")});
            double x = (Double) s[0];
            minX = Math.min(minX, x);
            if ((Boolean) s[1] && Double.isNaN(airAtX)) {
                airAtX = x;
            }
            if (x < 50) {
                break;
            }
            if (!(Boolean) s[2] && t > 5) {
                stoppedEarly = true;
                break;
            }
        }
        List<String> lines = LogTap.since(mark);
        boolean held = lines.stream().anyMatch(l -> l.contains("[TurnFirst] no-look click on") && l.contains("held"));
        long refused = lines.stream().filter(l -> l.contains("Breaker Aura idle: the action gate gave this tick to something else")).count();
        SimBossTests.println(NAME, String.format(Locale.ROOT, "picks air at x %.2f, lowest x %.2f after %d tick(s), AP3 stopped early %s, "
                + "Lights click held %s, Breaker ticks given away %d", airAtX, minX, t, stoppedEarly, held, refused));
        SimBossTests.expect(f, "the Lights Aura held a no-look click during the run (nothing tested without it)", held, true);
        SimBossTests.expect(f, "both wall picks air on the client while he was still at x >= 55 (air at x " + airAtX + ")",
                !Double.isNaN(airAtX) && airAtX >= 55.0, true);
        SimBossTests.expect(f, "he passed x 50 with AP3 running (lowest x " + String.format(Locale.ROOT, "%.2f", minX) + ")", minX < 50, true);
    }
}
