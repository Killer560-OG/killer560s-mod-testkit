package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import dev.testkit.gametest.hx.Session;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;

/**
 * Kill Mimic's Wither Impact straight down moves him a few hundredths, and on a slow answer that move lands after the next
 * warp's use has gone. It is the cast's own, not a correction: no alarm and no second warp.
 */
final class MimicImpact1230Cases {

    private static final String AR = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final int LATENCY_MS = 300;

    private MimicImpact1230Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        Pairs1222.both(s, "62-argrim-1230-mimicimpact", MimicImpact1230Cases::run);
        Pairs1222.both(s, "62-argrim-1230-mimicimpact-onspot", MimicImpact1230Cases::onSpot);
    }

    private static void killMimic(ClientGameTestContext ctx, String mode) {
        ctx.runOnClient(mc -> {
            try {
                Class<?> k = Class.forName(AR + "$KillMimic", true, ModUnderTest.config(AR).getClass().getClassLoader());
                ModUnderTest.call(ModUnderTest.config(AR), "setKillMimic", new Class<?>[]{k},
                        new Object[]{ModUnderTest.enumValue(AR + "$KillMimic", mode)});
            } catch (ClassNotFoundException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void run(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        c.hx().give(4, "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]");
        killMimic(ctx, "HYPERION");
        int f = GrimAutoRoutesTests.F;
        try {
            GrimAutoRoutesTests.setBlocks(ctx, Map.of(new int[]{13, f, 22}, "minecraft:trapped_chest"));
            JsonObject warp = GrimAutoRoutesTests.ew(10, 22, 10, 15, true);
            warp.addProperty("awaitEnabled", true);
            warp.addProperty("await", "SECRET");
            warp.addProperty("amount", 1);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(warp));
            long m = LogTap.mark();
            GrimAutoRoutesTests.startSampling(ctx);
            GrimAutoRoutesTests.walkOnto(ctx, 7.5, 22.5, 10, 22);
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 60, () -> GrimAutoRoutesTests.logHas(m, "secret wait start")),
                    "the warp node never began its wait");
            ctx.waitTicks(5);
            ctx.runOnClient(mc -> {
                BlockPos chest = GrimAutoRoutesTests.real(ModUnderTest.staticCall(
                        "com.killer560.hub.autoroutes.RouteCoords$Frame", "current"), 13, f, 22);
                mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, new BlockHitResult(
                        new Vec3(chest.getX() + 0.5, chest.getY() + 0.875, chest.getZ() + 0.5), Direction.UP, chest, false));
            });
            // The chest's window first, then the slow answers: a window that lands later than the warp would stop the route.
            GrimAutoRoutesTests.waitFor(ctx, 20, () -> ctx.computeOnClient(mc -> McCompat.screen(mc) != null));
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                Latency.install(LATENCY_MS);
            });
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.waitFor(ctx, 80, () -> GrimAutoRoutesTests.logHas(m, "used straight down")),
                    "Kill Mimic never used the Hyperion (nothing tested)");
            // Hypixel answers a Wither Impact straight down by setting him a few hundredths up; this server's does not move
            // him, so the answer is sent here.
            c.server().command("execute as @a at @s run tp @s ~ ~0.05 ~");
            // His left click skips the wait while the cast's answer is still on its way, so the warp goes right behind it.
            ctx.runOnClient(mc -> {
                mc.player.setXRot(-60f);
            });
            ctx.getInput().pressMouse(InputConstants.MOUSE_BUTTON_LEFT);
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, 10, 15, 80);
            ctx.waitTicks(20);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            int uses = 0;
            for (GrimAutoRoutesTests.Sample x : s) {
                for (String p : x.out()) {
                    if (p.equals("use_item")) {
                        uses++;
                    }
                }
            }
            c.note("mimicimpact: landed " + (landed != null) + ", " + uses + " use_item (the cast and the warp)");
            GrimAutoRoutesTests.check(!GrimAutoRoutesTests.logHas(m, "Server correction"),
                    "the Wither Impact's own move was called a server correction");
            GrimAutoRoutesTests.check(landed != null, "the warp never landed");
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.logHas(m, "cast on the spot"),
                    "the cast's answer did not arrive behind the warp (nothing tested)");
            GrimAutoRoutesTests.check(uses == 2, uses + " use_item, want the cast and one warp");
            GrimAutoRoutesTests.noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> Latency.remove());
            killMimic(ctx, "OFF");
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }

    /**
     * The same move from a warp onto the block he stands on: taken as landed at once, its answer arrives behind the next
     * warp and is that warp's own, not a correction.
     */
    private static void onSpot(Session c) {
        ClientGameTestContext ctx = c.ctx();
        GrimAutoRoutesTests.resetRoutes(ctx);
        GrimAutoRoutesTests.arena(ctx, false);
        try {
            JsonObject down = GrimAutoRoutesTests.ew(10, 22, 10, 22, true);
            down.addProperty("pitch", 90f);
            JsonObject again = GrimAutoRoutesTests.ew(10, 22, 10, 22, false);
            again.addProperty("pitch", 90f);
            // A short wait of its own, so the second warp's late answer arrives while this one is out.
            JsonObject on = GrimAutoRoutesTests.ew(10, 22, 10, 15, false);
            on.addProperty("awaitEnabled", true);
            on.addProperty("await", "DELAY");
            on.addProperty("amount", 150);
            GrimAutoRoutesTests.writeRoute(ctx, List.of(down, again, on));
            long m = LogTap.mark();
            GrimAutoRoutesTests.startSampling(ctx);
            ctx.runOnClient(mc -> Latency.install(LATENCY_MS));
            GrimAutoRoutesTests.walkOnto(ctx, 7.5, 22.5, 10, 22);
            Vec3 landed = GrimAutoRoutesTests.waitLanded(ctx, 10, 15, 100);
            ctx.waitTicks(20);
            List<GrimAutoRoutesTests.Sample> s = GrimAutoRoutesTests.stopSampling(ctx);
            c.note("mimicimpact-onspot: landed " + (landed != null));
            GrimAutoRoutesTests.check(!GrimAutoRoutesTests.logHas(m, "Server correction"),
                    "the warp's own move onto his spot was called a server correction");
            GrimAutoRoutesTests.check(landed != null, "the second warp never landed");
            GrimAutoRoutesTests.check(GrimAutoRoutesTests.logHas(m, "cast on the spot"),
                    "the first warp's answer did not arrive behind the second (nothing tested)");
            GrimAutoRoutesTests.noteFlags(c, s);
        } finally {
            ctx.runOnClient(mc -> Latency.remove());
            GrimAutoRoutesTests.resetRoutes(ctx);
        }
    }
}
