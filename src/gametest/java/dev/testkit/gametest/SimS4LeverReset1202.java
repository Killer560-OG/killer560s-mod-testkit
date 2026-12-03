package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.List;

/**
 * 1202-boss-leverreset-* (s4leverreset-1202, his logger session 20261202-171717): Secret Aura's done set kept the S4 low
 * lever 84,121,34 "done" after the boss sim restarted its fight (the sim rebuilds the arena in the same world, so neither
 * a world change nor a map reset fired), and the lever was never clicked again.
 * <ul>
 *   <li>restart: S4 fight, Secret Aura (boss levers, No Rotate) clicks the low lever once; the fight is restarted; the
 *       lever stands unpowered again and must be clicked a second time.</li>
 *   <li>late: the same click, but the client keeps showing the lever unpowered for 12 ticks (a late powered state, as on
 *       a ping): exactly one click in the next 80 ticks, and the lever ends powered.</li>
 * </ul>
 */
final class SimS4LeverReset1202 {
    static final String RESTART = "1202-boss-leverreset-restart";
    static final String LATE = "1202-boss-leverreset-late";
    private static final String CU = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final BlockPos LEVER = new BlockPos(84, 121, 34);
    private static final String CLICK = "click sent: kind=bossLever pos=84,121,34";

    private SimS4LeverReset1202() {
    }

    private static void say(String line) {
        System.out.println("[1202-boss-leverreset] " + line);
    }

    private static boolean powered(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(LEVER).getValue(BlockStateProperties.POWERED));
    }

    private static long clicks(long mark) {
        return LogTap.since(mark).stream().filter(l -> l.contains(CLICK)).count();
    }

    private static void aura(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object cu = ModUnderTest.staticCall(CU, "getInstance");
            for (String s : new String[]{"setSecretAuraEnabled", "setAuraBossLevers", "setAuraLevers", "setAuraNoRotate"}) {
                ModUnderTest.call(cu, s, new Class<?>[]{boolean.class}, new Object[]{true});
            }
            ModUnderTest.call(cu, "setAuraNoRotateBossOnly", new Class<?>[]{boolean.class}, new Object[]{false});
        });
    }

    /** At his spot under the low lever, looking at it: waits up to {@code max} ticks for the lever to read powered. */
    private static boolean stoodAndPulled(ClientGameTestContext ctx, int max) {
        SimBossTests.tp(ctx, 84.76, 121.0, 35.0, 0f, 0f);
        for (int t = 0; t < max; t++) {
            if (powered(ctx)) {
                return true;
            }
            ctx.waitTick();
        }
        return powered(ctx);
    }

    static void run(ClientGameTestContext ctx, List<String> f, String name) {
        boolean late = name.equals(LATE);
        SimBossTests.start(ctx, "S4", true);
        aura(ctx);
        ctx.waitTicks(10);
        if (powered(ctx)) {
            f.add(name + ": setup - the low lever already stands powered at the start");
            return;
        }
        long mark = LogTap.mark();
        if (late) {
            // The client shows the lever unpowered for 12 ticks after the aura's click (the powered state arrives late).
            SimBossTests.tp(ctx, 84.76, 121.0, 35.0, 0f, 0f);
            int clickedAt = -1;
            for (int t = 0; t < 100 && clickedAt < 0; t++) {
                if (clicks(mark) > 0) {
                    clickedAt = t;
                } else {
                    ctx.waitTick();
                }
            }
            if (clickedAt < 0) {
                f.add(name + ": the aura never clicked the low lever");
                return;
            }
            for (int t = 0; t < 12; t++) {
                ctx.runOnClient(mc -> mc.level.setBlock(LEVER, mc.level.getBlockState(LEVER).setValue(BlockStateProperties.POWERED, false), 18));
                ctx.waitTick();
            }
            // the late powered state arrives (the server's lever is powered; only the client copy was held back)
            ctx.runOnClient(mc -> mc.level.setBlock(LEVER, mc.level.getBlockState(LEVER).setValue(BlockStateProperties.POWERED, true), 18));
            ctx.waitTicks(80);
            long n = clicks(mark);
            say(name + ": clicks " + n + ", powered " + powered(ctx));
            if (n != 1) {
                f.add(name + ": " + n + " click(s) on the lever while its powered state was late, expected exactly 1");
            }
            if (!powered(ctx)) {
                f.add(name + ": the lever does not end powered");
            }
            return;
        }
        if (!stoodAndPulled(ctx, 120)) {
            f.add(name + ": first run - the aura never pulled the low lever");
            return;
        }
        long first = clicks(mark);
        say(name + ": first run pulled, clicks " + first);
        long mark2 = LogTap.mark();
        SimBossTests.start(ctx, "S4", true);
        aura(ctx);
        ctx.waitTicks(10);
        if (powered(ctx)) {
            f.add(name + ": setup - the restart left the low lever powered");
            return;
        }
        boolean again = stoodAndPulled(ctx, 120);
        say(name + ": after the restart pulled=" + again + ", clicks " + clicks(mark2));
        if (!again || clicks(mark2) < 1) {
            f.add(name + ": after the fight restarted the aura never clicked the unpowered low lever again (done set kept)");
        }
    }
}
