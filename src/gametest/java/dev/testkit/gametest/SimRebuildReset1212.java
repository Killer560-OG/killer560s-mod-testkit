package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;

/**
 * {@code 1212-sim-rebuild-cooldowns}: a mask cooldown does not follow him onto a floor rebuilt in the same world.
 * {@code 1224-sim-rebuild-score}: nor do the Score Calculator's kills and in-boss latch, while the boss built from a floor keeps them.
 */
final class SimRebuildReset1212 {

    static final String NAME = "1212-sim-rebuild-cooldowns";

    static final String SCORE_NAME = "1224-sim-rebuild-score";
    private static final String SCORE = "com.killer560.hub.scorecalc.ScoreCalculatorFeature";

    private SimRebuildReset1212() {
    }

    /** Wears a Bonzo's Mask and takes one lethal hit; true when it killed. */
    private static boolean lethalInMask(ClientGameTestContext ctx) {
        serverRun(ctx, sv -> {
            ServerPlayer p = sv.getPlayerList().getPlayers().get(0);
            p.setItemSlot(EquipmentSlot.HEAD, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                    new Class<?>[]{String.class}, new Object[]{"BONZO_MASK"}));
            p.setHealth(p.getMaxHealth());
        });
        ctx.waitTicks(4);
        int before = (Integer) call("com.killer560.hub.roomsim.SimSurvival", "deaths");
        serverRun(ctx, sv -> {
            ServerPlayer p = sv.getPlayerList().getPlayers().get(0);
            p.hurtServer(p.level(), p.damageSources().generic(), 100000f);
        });
        ctx.waitTicks(4);
        return (Integer) call("com.killer560.hub.roomsim.SimSurvival", "deaths") > before;
    }

    private static void load(ClientGameTestContext ctx) {
        long built = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildSingleRoom", new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Entrance"})));
        Scenario.awaitSimBuild(ctx, built);
        ctx.waitTicks(100);
    }

    private static String flags(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> "prince=" + Mod.staticCall(SCORE, "isPrinceKilled") + " bat=" + Mod.staticCall(SCORE, "isBatKilled")
                + " mimic=" + Mod.staticCall(SCORE, "isMimicKilled") + " boss=" + Mod.field(SCORE, "inBoss") + " said270=" + Mod.field(SCORE, "said270"));
    }

    static void score(ClientGameTestContext ctx, List<String> f) {
        try (AutoCloseable on = Mod.with("com.killer560.hub.scorecalc.ScoreCalculatorConfig", "Enabled", true)) {
            load(ctx);
            expect(f, "the calculator tracks the first floor", ctx.computeOnClient(mc -> (Integer) Mod.field(SCORE, "runTicks") > 0), true);
            serverRun(ctx, sv -> {
                sv.getPlayerList().broadcastSystemMessage(Component.literal("A Prince falls. +1 Bonus Score"), false);
                sv.getPlayerList().broadcastSystemMessage(Component.literal("A Bat has been slain. +1 Bonus Score"), false);
            });
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Mod.setField(SCORE, "mimicKilled", true);
                Mod.setField(SCORE, "said270", true);
            });
            start(ctx, "S1", true);
            ctx.waitTicks(80);
            expect(f, "the boss built from the floor keeps the run", flags(ctx), "prince=true bat=true mimic=true boss=true said270=true");
            load(ctx);
            expect(f, "a floor built in the same world starts a new run", flags(ctx), "prince=false bat=false mimic=false boss=false said270=false");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
        println(SCORE_NAME, "done");
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        start(ctx, "S1", true);
        ctx.runOnClient(mc -> call("com.killer560.hub.roomsim.SimMasks", "reset"));
        expect(f, "the mask saves on the first map", lethalInMask(ctx), false);
        ctx.waitTicks(80);
        long built = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder",
                "buildSingleRoom", new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Entrance"})));
        Scenario.awaitSimBuild(ctx, built);
        ctx.waitTicks(100);
        expect(f, "the mask saves again after the rebuild (cooldown went with the old floor)", lethalInMask(ctx), false);
        println(NAME, "done");
    }
}
