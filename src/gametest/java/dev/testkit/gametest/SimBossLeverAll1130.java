package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import dev.testkit.compat.McCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.Vec3;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1130-boss-leverall} and {@code 1130-boss-leverall-secret} (leveraura-allp3-1130, killer560 2026-11-30: "Should Lever
 * Aura handle every P3 lever (S1-S4)?" - "Yes, all P3 levers"). In the dungeon sim's boss fight, started at each of S1 to S4
 * in turn (S2 gets S1's end lines first, as Hypixel says them before S2), the player stands beside each of the section's two levers
 * with Lever Aura's P3 Levers on; every lever is flipped by Lever Aura (one flick line each, never a second) and the sim's
 * stand reads Activated. The -secret case has Secret Aura on too: it must click none of them (no bossLever click line), and
 * a control run with P3 Levers off shows Secret Aura does click a P3 lever when it is the one left to do it.
 */
final class SimBossLeverAll1130 {

    static final String NAME = "1130-boss-leverall";
    static final String SECRET = "1130-boss-leverall-secret";
    private static final String LEVER_CFG = "com.killer560.hub.leveraura.LeverAuraConfig";
    private static final String CHEAT_CFG = "com.killer560.hub.cheatutils.CheatUtilsConfig";
    private static final BlockPos[][] SECTIONS = {
            {new BlockPos(106, 124, 113), new BlockPos(94, 124, 113)},
            {new BlockPos(27, 124, 127), new BlockPos(23, 132, 138)},
            {new BlockPos(2, 122, 55), new BlockPos(14, 122, 55)},
            {new BlockPos(84, 121, 34), new BlockPos(86, 128, 46)}};

    private SimBossLeverAll1130() {
    }

    private static void config(ClientGameTestContext ctx, boolean p3Levers, boolean secret) {
        ctx.runOnClient(mc -> {
            Object lever = ModUnderTest.config(LEVER_CFG);
            Object cu = ModUnderTest.config(CHEAT_CFG);
            ModUnderTest.set(lever, "setSectionLevers", p3Levers);
            ModUnderTest.set(lever, "setSectionLeversEarly", false);
            ModUnderTest.set(lever, "setChatFeedback", false);
            ModUnderTest.set(lever, "setRange", 4.5);
            ModUnderTest.set(lever, "setCooldownMs", 50);
            ModUnderTest.set(lever, "setEnabled", true);
            ModUnderTest.set(cu, "setSecretAuraEnabled", secret);
            ModUnderTest.set(cu, "setAuraPauseWhileSneaking", false);
            ModUnderTest.set(cu, "setAuraRange", 4.5);
        });
    }

    /** The standing cell (floor below, two free blocks) nearest the lever with its center inside 3.2 of the eye. */
    private static double[] spot(ClientGameTestContext ctx, BlockPos lv) {
        return ctx.computeOnClient(mc -> {
            double[] best = null;
            for (BlockPos f : BlockPos.betweenClosed(lv.getX() - 3, lv.getY() - 3, lv.getZ() - 3, lv.getX() + 3, lv.getY() + 1, lv.getZ() + 3)) {
                BlockPos below = f.below();
                if (mc.level.getBlockState(below).getCollisionShape(mc.level, below).isEmpty()
                        || !mc.level.getBlockState(f).getCollisionShape(mc.level, f).isEmpty()
                        || !mc.level.getBlockState(f.above()).getCollisionShape(mc.level, f.above()).isEmpty()) {
                    continue;
                }
                double sy = below.getY() + mc.level.getBlockState(below).getCollisionShape(mc.level, below)
                        .max(net.minecraft.core.Direction.Axis.Y);
                double d = new Vec3(f.getX() + 0.5, sy + 1.62, f.getZ() + 0.5).distanceTo(Vec3.atCenterOf(lv));
                if (d <= 3.2 && (best == null || d < best[3])) {
                    best = new double[]{f.getX() + 0.5, sy, f.getZ() + 0.5, d};
                }
            }
            return best;
        });
    }

    private static boolean on(ClientGameTestContext ctx, BlockPos p) {
        return ctx.computeOnClient(mc -> mc.level.getBlockState(p).getBlock() instanceof LeverBlock
                && mc.level.getBlockState(p).getValue(LeverBlock.POWERED));
    }

    /** The stand over the lever reads Activated (not "Not Activated"). */
    private static boolean activatedStand(ClientGameTestContext ctx, BlockPos lv) {
        return ctx.computeOnClient(mc -> mc.level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                new net.minecraft.world.phys.AABB(lv.above()).inflate(1.5)).stream().anyMatch(st -> st.getCustomName() != null
                && st.getCustomName().getString().contains("Activated") && !st.getCustomName().getString().contains("Not")));
    }

    private static long lines(long mark, String needle) {
        return LogTap.since(mark).stream().filter(l -> l.contains(needle)).count();
    }

    /** Stands by each lever of section {@code s} until it flips; the tick count it took, or -1. */
    private static void visit(ClientGameTestContext ctx, List<String> f, String what, BlockPos lv, boolean want) {
        double[] at = spot(ctx, lv);
        if (at == null) {
            f.add(what + ": no standing cell within reach of " + lv.toShortString());
            return;
        }
        SimBossTests.tp(ctx, at[0], at[1], at[2], 0f, 0f);
        boolean flipped = until(ctx, what + " flipped", mc -> mc.level.getBlockState(lv).getBlock() instanceof LeverBlock
                && mc.level.getBlockState(lv).getValue(LeverBlock.POWERED), 80);
        ctx.waitTicks(12);
        expect(f, what + " flipped", flipped, want);
    }

    static void run(ClientGameTestContext ctx, List<String> f, boolean secret) {
        try {
            for (int s = 1; s <= 4; s++) {
                start(ctx, "S" + s, false);
                config(ctx, true, secret);
                if (s == 2) {
                    // The sim jumps into P3 at S2 and says Goldor's opening line, but not S1's end; Hypixel said both before S2.
                    ctx.runOnClient(mc -> {
                        McCompat.chat(mc).addClientSystemMessage(Component.literal("Tester activated a terminal! (7/7)"));
                        McCompat.chat(mc).addClientSystemMessage(Component.literal("The gate has been destroyed!"));
                    });
                    ctx.waitTicks(4);
                }
                int section = ((Number) ModUnderTest.staticCall("com.killer560.hub.leveraura.P3SectionTracker", "section")).intValue();
                println(NAME, "S" + s + " started, tracker section " + section);
                if (s == 2) {
                    expect(f, "S2 tracker section after S1's end lines", section, 2);
                }
                long mark = LogTap.mark();
                for (BlockPos lv : SECTIONS[s - 1]) {
                    if (on(ctx, lv)) {
                        f.add("S" + s + " lever " + lv.toShortString() + " already flipped at the start");
                    }
                    visit(ctx, f, "S" + s + " lever " + lv.toShortString(), lv, true);
                    expect(f, "S" + s + " lever " + lv.toShortString() + " flick lines", lines(mark, "flick sent: lever " + lv.toShortString()), 1L);
                    expect(f, "S" + s + " lever " + lv.toShortString() + " stand", activatedStand(ctx, lv), true);
                }
                if (secret) {
                    expect(f, "S" + s + " Secret Aura bossLever clicks", lines(mark, "click sent: kind=bossLever"), 0L);
                }
                SimBossTests.cleanup(ctx);
            }
            if (secret) {
                // Control: P3 Levers off, Secret Aura on - Secret Aura is then the one that clicks, so the 0 above means something.
                start(ctx, "S1", false);
                config(ctx, false, true);
                long mark = LogTap.mark();
                visit(ctx, f, "control S1 lever", SECTIONS[0][0], true);
                expect(f, "control: Secret Aura bossLever click", lines(mark, "click sent: kind=bossLever") >= 1, true);
                expect(f, "control: Lever Aura flicks", lines(mark, "[LeverAura] flick sent"), 0L);
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.turnOff(LEVER_CFG, "setSectionLevers");
                ModUnderTest.turnOff(LEVER_CFG, "setEnabled");
                ModUnderTest.turnOff(CHEAT_CFG, "setSecretAuraEnabled");
            });
        }
    }
}
