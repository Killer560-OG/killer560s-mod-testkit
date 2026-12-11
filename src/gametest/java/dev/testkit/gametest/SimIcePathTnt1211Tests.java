package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

/**
 * 1211-sim-icepath-tnt: Hide Silverfish also skips the TNT stand or entity on the silverfish head. The render
 * hook (the one {@code ObjectHiderRenderMixin} asks for every entity) skip exactly that entity, only with the solver on, the
 * hitbox on and the switch on. The cases that judge Auto Ice Path (93-solve-icepath) run with the switch off by default.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimIcePathTnt1211Tests implements FabricClientGameTest {

    private static final String NAME = "1211-sim-icepath-tnt";
    private static final String CFG = "puzzlesolvers.IcePathSolverConfig";
    private static final String FEATURE = "puzzlesolvers.IcePathSolverFeature";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (!SimPuzzleSolveTests.seedRooms(ctx)) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                "setAutoPuzzlesMasterEnabled", false));
        List<String> failures = new ArrayList<>();
        Object cfg = Mod.cfg(CFG);
        Object[] was = {Mod.call(cfg, "isEnabled"), Mod.call(cfg, "isShowHitbox"), Mod.call(cfg, "isHideSilverfish")};
        try {
            body(ctx, failures, cfg);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
        } finally {
            Mod.call(cfg, "setEnabled", was[0]);
            Mod.call(cfg, "setShowHitbox", was[1]);
            Mod.call(cfg, "setHideSilverfish", was[2]);
            SimPuzzleSolveTests.teardown(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, Object cfg) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Ice Path"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(40);
        for (int t = 0; t < 1800; t++) {
            if (ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir())) {
                break;
            }
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> {
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setShowHitbox", true);
            Mod.call(cfg, "setHideSilverfish", false);
        });
        Object fish = null;
        for (int t = 0; t < 400 && fish == null; t++) {
            fish = ctx.computeOnClient(mc -> Mod.staticCall(FEATURE, "getSilverfish"));
            if (fish == null) {
                ctx.waitTicks(5);
            }
        }
        if (fish == null) {
            failures.add("the Ice Path Solver never tracked a silverfish in the sim room");
            return;
        }
        Object f = fish;
        Object near = ctx.computeOnClient(mc -> {
            net.minecraft.world.entity.Entity fe = (net.minecraft.world.entity.Entity) f;
            var st = new net.minecraft.world.entity.decoration.ArmorStand(net.minecraft.world.entity.EntityTypes.ARMOR_STAND, mc.level);
            st.setPos(fe.getX(), fe.getY() + 0.8, fe.getZ());
            return st;
        });
        Object tnt = ctx.computeOnClient(mc -> {
            net.minecraft.world.entity.Entity fe = (net.minecraft.world.entity.Entity) f;
            var t = new net.minecraft.world.entity.item.PrimedTnt(net.minecraft.world.entity.EntityTypes.TNT, mc.level);
            t.setPos(fe.getX(), fe.getY() + 1.0, fe.getZ());
            return t;
        });
        Object far = ctx.computeOnClient(mc -> {
            net.minecraft.world.entity.Entity fe = (net.minecraft.world.entity.Entity) f;
            var st = new net.minecraft.world.entity.decoration.ArmorStand(net.minecraft.world.entity.EntityTypes.ARMOR_STAND, mc.level);
            st.setPos(fe.getX() + 6, fe.getY() + 0.8, fe.getZ());
            return st;
        });
        check(ctx, failures, near, "switch off: TNT-head stand drawn", false, true, true, false);
        check(ctx, failures, near, "switch on: stand on the head skipped", true, true, true, true);
        check(ctx, failures, tnt, "switch on: primed TNT on the head skipped", true, true, true, true);
        check(ctx, failures, far, "switch on: stand 6 blocks away drawn", true, true, true, false);
        check(ctx, failures, tnt, "hitbox off: TNT still drawn", true, false, true, false);
        check(ctx, failures, f, "switch on: silverfish skipped", true, true, true, true);
        System.out.println("silverfish hide: render hook skips what stands on the silverfish");
    }

    private static void check(ClientGameTestContext ctx, List<String> failures, Object fish, String what, boolean hide,
                              boolean hitbox, boolean enabled, boolean expect) {
        boolean got = ctx.computeOnClient(mc -> {
            Object cfg = Mod.cfg(CFG);
            Mod.call(cfg, "setHideSilverfish", hide);
            Mod.call(cfg, "setShowHitbox", hitbox);
            Mod.call(cfg, "setEnabled", enabled);
            return (Boolean) Mod.staticCall(FEATURE, "shouldHideEntity", fish);
        });
        if (got != expect) {
            failures.add(what + ": render hook said " + got + ", wanted " + expect);
        }
    }
}
