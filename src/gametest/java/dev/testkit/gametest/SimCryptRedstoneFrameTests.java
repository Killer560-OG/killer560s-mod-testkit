package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import static dev.testkit.gametest.SimKit.copyDir;

/**
 * 1209-sim-crypt-redstone-frame: Redstone Crypt's centerpiece (a ring of smooth stone slabs round four redstone blocks)
 * is not a crypt; the real crypt on the room's side still is (killer560, 12-09: "In the middle of redstone skull that
 * is not a crypt. the one on the side is one though."). Built at all four rotations through the sim's own room paste;
 * the expected count (one crypt, none within 3 blocks of a redstone block) comes from his words, not from the mod.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimCryptRedstoneFrameTests implements FabricClientGameTest {

    private static final String NAME = "1209-sim-crypt-redstone-frame";
    private static final String ROOM = "Redstone Crypt";

    private static final String CFG = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
    private static final String FEATURE = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";

    private static final String SOURCE_ROOMS = ModUnderTest.instanceConfig(
            Machine.roomsConfigDir(),
            "killer560smod-rooms");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (copyDir(SOURCE_ROOMS, "killer560smod-rooms", ".json") < 20 || Scenario.ensureRoomDatabase(ctx) == 0) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);

        Object cfg = ModUnderTest.config(CFG);
        boolean wasEnabled = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(cfg, "isEnabled",
                new Class<?>[]{}, new Object[]{}));
        ctx.runOnClient(mc -> {
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setShowCrypts", true);
            ModUnderTest.set(cfg, "setShowPrinces", true);
            ModUnderTest.set(cfg, "setHideCryptsAfterFive", false);
            ModUnderTest.set(cfg, "setHidePrincesAfterOne", false);
        });
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                play(ctx, rot);
            }
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest", new Class<?>[]{int.class},
                            new Object[]{0});
                    ModUnderTest.set(cfg, "setShowCrypts", false);
                    ModUnderTest.set(cfg, "setShowPrinces", false);
                    ModUnderTest.set(cfg, "setHideCryptsAfterFive", true);
                    ModUnderTest.set(cfg, "setHidePrincesAfterOne", true);
                    ModUnderTest.set(cfg, "setEnabled", wasEnabled);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            SimCryptWaypointTests.teardown(ctx);
        }
        System.out.println("[" + NAME + "] PASS - at all four rotations exactly one crypt is drawn in " + ROOM
                + " and none beside its redstone blocks");
    }

    private void play(ClientGameTestContext ctx, int rot) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(BUILDER, "setSingleRoomRotationForTest", new Class<?>[]{int.class},
                new Object[]{rot}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, ROOM})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        boolean landed = false;
        for (int t = 0; t < 1800 && !landed; t++) {
            landed = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (!landed) {
                ctx.waitTicks(1);
            }
        }
        if (!landed) {
            throw new AssertionError("rotation " + rot + ": the client never stood on " + ROOM);
        }
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        ctx.waitTicks(40);

        List<BlockPos> redstone = ctx.computeOnClient(mc -> {
            List<BlockPos> out = new ArrayList<>();
            BlockPos c = mc.player.blockPosition();
            for (int dx = -20; dx <= 20; dx++) {
                for (int dz = -20; dz <= 20; dz++) {
                    for (int dy = -12; dy <= 12; dy++) {
                        BlockPos p = c.offset(dx, dy, dz);
                        if (mc.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.REDSTONE_BLOCK)) {
                            out.add(p);
                        }
                    }
                }
            }
            return out;
        });
        List<BlockPos> crypts = SimCryptWaypointTests.positions(ctx, "CRYPT");
        List<BlockPos> princes = SimCryptWaypointTests.positions(ctx, "PRINCE");
        System.out.println("[" + NAME + "] rotation " + rot + ": " + redstone.size() + " redstone block(s), crypts "
                + crypts + ", princes " + princes);
        if (redstone.size() < 4) {
            throw new AssertionError("rotation " + rot + ": found " + redstone.size()
                    + " redstone blocks - the centerpiece is not there, so 'no crypt beside it' proves nothing");
        }
        if (crypts.isEmpty()) {
            throw new AssertionError("rotation " + rot + ": the side crypt is not drawn (or the feature never ran)");
        }
        for (BlockPos c : crypts) {
            for (BlockPos r : redstone) {
                if (Math.abs(c.getX() - r.getX()) <= 3 && Math.abs(c.getZ() - r.getZ()) <= 3
                        && Math.abs(c.getY() - r.getY()) <= 3) {
                    throw new AssertionError("rotation " + rot + ": a crypt is drawn at " + c.toShortString()
                            + " beside redstone block " + r.toShortString() + " - the centerpiece is not a crypt");
                }
            }
        }
        if (crypts.size() != 1 || !princes.isEmpty()) {
            throw new AssertionError("rotation " + rot + ": expected exactly the one side crypt, got crypts " + crypts
                    + " princes " + princes);
        }
        SimCryptWaypointTests.teardown(ctx);
    }
}
