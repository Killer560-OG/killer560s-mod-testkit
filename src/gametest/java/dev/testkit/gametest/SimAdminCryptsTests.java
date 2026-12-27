package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static dev.testkit.gametest.SimKit.copyDir;

/**
 * 1223-sim-admin-crypts: Admin's six big tombs are crypts too (killer560, 12-23: "in admin all those are considered
 * princes for those kind of crypt structure things as well" / "sorry i meant crypts"). The room database counts 34
 * crypts there: 28 small lids and six 5 x 5 ones. Built through the sim's own room paste; then one big tomb is
 * Superboomed by the sim's detonation and exactly that one crypt goes, with one undead.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAdminCryptsTests implements FabricClientGameTest {

    private static final String NAME = "1223-sim-admin-crypts";
    private static final String ROOM = "Admin";
    private static final int EXPECTED_CRYPTS = 34;
    private static final int EXPECTED_BIG = 6;

    private static final String CFG = "com.killer560.hub.secretwaypoints.SecretWaypointsConfig";
    private static final String FEATURE = "com.killer560.hub.secretwaypoints.SecretWaypointsFeature";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";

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
            play(ctx);
        } finally {
            ctx.runOnClient(mc -> {
                try {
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
    }

    @SuppressWarnings("unchecked")
    private void play(ClientGameTestContext ctx) {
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
            throw new AssertionError("the client never stood on " + ROOM);
        }
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(FEATURE, "invalidateCache"));
        ctx.waitTicks(40);

        List<BlockPos> crypts = SimCryptWaypointTests.positions(ctx, "CRYPT");
        List<BlockPos> princes = SimCryptWaypointTests.positions(ctx, "PRINCE");
        List<double[]> big = big(ctx);
        System.out.println("[" + NAME + "] crypts " + crypts.size() + " (" + big.size() + " of 5x5), princes "
                + princes.size());
        if (crypts.size() != EXPECTED_CRYPTS || big.size() != EXPECTED_BIG || !princes.isEmpty()) {
            throw new AssertionError(ROOM + " should show " + EXPECTED_CRYPTS + " crypts, " + EXPECTED_BIG
                    + " of them 5x5, and no prince; got " + crypts.size() + ", " + big.size() + " 5x5, "
                    + princes.size() + " prince(s): " + crypts);
        }

        // One Superboom on the corner slab of one big lid, as the sim detonates it.
        double[] box = big.get(0);
        BlockPos hit = BlockPos.containing(box[0], box[4] - 0.25, box[2]);
        int mobsBefore = mobs(ctx, hit);
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> done.set((Boolean) ModUnderTest.staticCall(SIM_ITEMS, "superboom",
                    new Class<?>[]{net.minecraft.server.level.ServerPlayer.class, BlockPos.class,
                            net.minecraft.core.Direction.class},
                    new Object[]{server.getPlayerList().getPlayers().get(0), hit, net.minecraft.core.Direction.UP})));
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(30);
        List<BlockPos> after = SimCryptWaypointTests.positions(ctx, "CRYPT");
        int bigAfter = big(ctx).size();
        int undead = mobs(ctx, hit) - mobsBefore;
        System.out.println("[" + NAME + "] Superboom at " + hit.toShortString() + " (" + done.get() + "): crypts "
                + after.size() + " (" + bigAfter + " of 5x5), new mobs " + undead);
        if (!done.get() || after.size() != EXPECTED_CRYPTS - 1 || bigAfter != EXPECTED_BIG - 1 || undead != 1) {
            throw new AssertionError("one Superboom on a big tomb should open one crypt with one undead: crypts "
                    + after.size() + ", 5x5 " + bigAfter + ", new mobs " + undead);
        }
        System.out.println("[" + NAME + "] PASS - " + EXPECTED_CRYPTS + " crypts in " + ROOM + " with " + EXPECTED_BIG
                + " big tombs, and one Superboom opens one of them");
    }

    @SuppressWarnings("unchecked")
    private static List<double[]> big(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((List<double[]>) ModUnderTest.staticCall(FEATURE, "cachedBoxes",
                new Class<?>[]{String.class}, new Object[]{"CRYPT"})).stream()
                .filter(b -> b[3] - b[0] == 5 && b[5] - b[2] == 5).toList());
    }

    /** Living non-player mobs within 6 blocks of {@code at}, on the server. */
    private static int mobs(ClientGameTestContext ctx, BlockPos at) {
        AtomicReference<Integer> n = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> n.set(server.overworld().getEntitiesOfClass(
                    net.minecraft.world.entity.LivingEntity.class,
                    new net.minecraft.world.phys.AABB(at).inflate(6),
                    e -> e.isAlive() && !(e instanceof net.minecraft.world.entity.player.Player)
                            && !(e instanceof net.minecraft.world.entity.decoration.ArmorStand)).size()));
        });
        ctx.waitFor(mc -> n.get() != null, 200);
        return n.get();
    }
}
