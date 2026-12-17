package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;

/** {@code 1212-sim-rebuild-cooldowns}: a mask cooldown does not follow him onto a floor rebuilt in the same world. */
final class SimRebuildReset1212 {

    static final String NAME = "1212-sim-rebuild-cooldowns";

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
