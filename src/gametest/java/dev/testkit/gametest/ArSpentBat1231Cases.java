package dev.testkit.gametest;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;

import java.util.List;

import static dev.testkit.gametest.SimAutoRoutesTests.*;
import static dev.testkit.gametest.SimKit.waitFor;

/**
 * 96-ar-1231-spentbat (mod f2stalls-1231; his Doors room, 12-31 12:59): a BAT node kills the secret bat, the next node
 * waits for two secrets that are two levers side by side. The bat already killed must not stand in for the second lever:
 * both are flipped before the warp away.
 */
final class ArSpentBat1231Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    private ArSpentBat1231Cases() {
    }

    static void spentBat(ClientGameTestContext ctx) {
        resetRoutes(ctx);
        clearSecretBats(ctx);
        arena(ctx, false);
        giveHotbar(ctx);
        giveSlot(ctx, 4, "HYPERION");
        keepRunMemory = true;
        int x = 19;
        BlockPos[] levers = {realNow(ctx, x - 1, F, 11), realNow(ctx, x + 1, F, 11)};
        try {
            forgetRunMemory(ctx);
            setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
            BlockState lever = Blocks.LEVER.defaultBlockState().setValue(LeverBlock.FACE, AttachFace.FLOOR);
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
                for (BlockPos at : levers) {
                    mc.getSingleplayerServer().overworld().setBlockAndUpdate(at, lever);
                }
            }));
            ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            tpRel(ctx, x + 0.5, 8.5, 0f, 30f);
            BlockPos spot = realNow(ctx, x, F + 2, 13);
            ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimSecretItems", "registerBat", new Class<?>[]{BlockPos.class},
                    new Object[]{spot})));
            JsonObject bat = node("BAT", x, 10, 0f, 30f);
            bat.addProperty("start", true);
            JsonObject wait = node("AWAIT", x, 10, 0f, 30f);
            wait.addProperty("awaitEnabled", true);
            wait.addProperty("await", "SECRET");
            wait.addProperty("amount", 2);
            long w = LogTap.mark();
            writeRoute(ctx, List.of(bat, wait, ew(x, 10, x, 22, false)));
            check(waitFor(ctx, 100, () -> logHas(w, "Loaded 1 route")), "the route never loaded");
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(CHEAT);
                ModUnderTest.set(cfg, "setAuraLevers", true);
                ModUnderTest.set(cfg, "setAuraPauseWhileSneaking", false);
                ModUnderTest.set(cfg, "setAuraCooldownMs", 100);
                ModUnderTest.set(cfg, "setSecretAuraEnabled", true);
            });
            long m = LogTap.mark();
            check(arm(ctx, x, 10, 0f, 30f), "the route did not start");
            check(waitFor(ctx, 200, () -> logHas(m, "BAT: 1 kill(s)")), "the bat node never killed the bat");
            check(waitFor(ctx, 200, () -> logHas(m, "secrets met")), "the await was never met");
            waitLanded(ctx, x, 22, 100);
            ctx.waitTicks(10);
            for (String l : LogTap.since(m)) {
                if (l.contains("await") || l.contains("click sent") || l.contains("bat")) {
                    System.out.println("[96-ar] spentbat: " + l);
                }
            }
            long flipped = java.util.Arrays.stream(levers).filter(at -> ctx.computeOnClient(mc ->
                    String.valueOf(mc.level.getBlockState(at))).contains("powered=true")).count();
            check(logHas(m, "remembered from earlier this run"), "the dead bat was never counted - nothing tested");
            check(flipped == 2, "he left with " + flipped + " of 2 levers flipped: the dead bat stood in for one");
        } finally {
            keepRunMemory = false;
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "setSecretAuraEnabled", false));
            stopRoute(ctx);
            clearSecretBats(ctx);
            forgetRunMemory(ctx);
        }
    }
}
