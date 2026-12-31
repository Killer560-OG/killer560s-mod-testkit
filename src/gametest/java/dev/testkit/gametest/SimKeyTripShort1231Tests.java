package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-keytrip-short</b> (mod keytrip-short-1231): a Wither Key 6.5 blocks off that no warp can end within reach
 * of (flower pots on every block round it, so none is a landing). Auto Secret must still pick it up and must not write it
 * off. FAILS on a jar whose warps end short twice and give the key up.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimKeyTripShort1231Tests implements FabricClientGameTest {

    private static final String CASE = "1231-sim-keytrip-short";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String SIM_KEYS = "com.killer560.hub.roomsim.SimKeys";
    private static final String KEYS = "com.killer560.hub.doorkeys.DungeonKeys";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.Autopilot";
    private static UUID playerId;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(CASE, "Auto Secret is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        Throwable failed = null;
        try {
            body(ctx);
            System.out.println("[" + CASE + "] PASS");
        } catch (Throwable t) {
            System.out.println("[" + CASE + "] FAIL: " + t);
            failed = t;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"case over", true}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "leave"));
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        if (failed != null) {
            throw new AssertionError(CASE + ": " + failed.getMessage(), failed);
        }
    }

    private void body(ClientGameTestContext ctx) {
        build(ctx, "Bridges");
        BlockPos feet = ctx.computeOnClient(mc -> mc.player.blockPosition());
        // A platform of our own, east of where he stands: the key 6.4 blocks off, a flower pot on every block within 6 of it.
        double kx = feet.getX() + 6.9;
        double kz = feet.getZ() + 0.5;
        onServer(ctx, (level, sp) -> {
            for (int x = -3; x <= 14; x++) {
                for (int z = -7; z <= 7; z++) {
                    BlockPos at = feet.offset(x, 0, z);
                    level.setBlock(at.below(), Blocks.STONE.defaultBlockState(), 2);
                    for (int y = 0; y <= 5; y++) {
                        level.setBlock(at.above(y), Blocks.AIR.defaultBlockState(), 2);
                    }
                    level.setBlock(at.above(6), Blocks.STONE.defaultBlockState(), 2);
                    double dx = at.getX() + 0.5 - kx;
                    double dz = at.getZ() + 0.5 - kz;
                    if (Math.sqrt(dx * dx + dz * dz) <= 6.0) {
                        level.setBlock(at, Blocks.FLOWER_POT.defaultBlockState(), 2);
                    }
                }
            }
            return null;
        });
        tp(ctx, feet.getX() + 0.5, feet.getY(), feet.getZ() + 0.5, -90f, 0f);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "clear"));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_KEYS, "drop",
                new Class<?>[]{Minecraft.class, Vec3.class, boolean.class},
                new Object[]{mc, new Vec3(kx, feet.getY() + 1.0, kz), false}));
        ctx.waitFor(mc -> !((List<?>) ModUnderTest.staticCall(KEYS, "known", new Class<?>[]{Minecraft.class},
                new Object[]{mc})).isEmpty(), 200);
        ctx.waitTicks(10);
        check(lying(ctx) == 1, "premise: the key is not lying there before the trip");
        int id = ctx.computeOnClient(mc -> {
            Object key = ((List<?>) ModUnderTest.staticCall(KEYS, "known", new Class<?>[]{Minecraft.class},
                    new Object[]{mc})).get(0);
            boolean started = (Boolean) ModUnderTest.staticCall(AS, "start", new Class<?>[]{boolean.class},
                    new Object[]{true});
            check(started, "premise: Auto Secret did not start");
            try {
                ModUnderTest.staticCall(AS, "goKey", new Class<?>[]{Class.forName(KEYS + "$Dropped"), String.class},
                        new Object[]{key, "test"});
                return (Integer) key.getClass().getMethod("id").invoke(key);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        boolean got = false;
        for (int t = 0; t < 400 && !got; t++) {
            got = lying(ctx) == 0;
            ctx.waitTicks(1);
        }
        boolean givenUp = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PILOT, "keyGivenUp",
                new Class<?>[]{int.class}, new Object[]{id}));
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        System.out.println("[" + CASE + "] key picked up " + got + ", given up " + givenUp + ", he ended "
                + end.distanceTo(new Vec3(kx, feet.getY() + 1.0, kz)) + " from where it lay");
        check(got, "the key still lies there" + (givenUp ? " and was written off" : ""));
        check(!givenUp, "the key was written off");
        check(end.distanceTo(new Vec3(kx, feet.getY() + 1.0, kz)) <= 6.05, "he is not where a pickup happens: " + end);
    }

    private static int lying(ClientGameTestContext ctx) {
        return onServer(ctx, (level, sp) -> level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ArmorStand.class,
                sp.getBoundingBox().inflate(20), a -> a.getCustomName() != null
                        && a.getCustomName().getString().contains("Wither Key")).size());
    }

    /** Builds one room on its own (from the title screen or in the open sim) and waits until he stands in it. */
    private static void build(ClientGameTestContext ctx, String room) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        int landed = -1;
        for (int t = 0; t < 1800; t++) {
            boolean ok = ctx.computeOnClient(mc -> mc.player != null && mc.player.onGround()
                    && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir());
            if (ok) {
                landed = t;
                break;
            }
            ctx.waitTicks(1);
        }
        check(landed >= 0, "the client never stood in " + room);
        ctx.waitTicks(20);
        playerId = ctx.computeOnClient(mc -> mc.player.getUUID());
        say("built " + room + " (stood after " + landed + " ticks)");
    }

    /** Server teleport to world feet (x, y, z) with this yaw/pitch, the client turned the same way. */
    private static void tp(ClientGameTestContext ctx, double x, double y, double z, float yaw, float pitch) {
        onServer(ctx, (level, sp) -> {
            sp.teleportTo(level, x, y, z, java.util.Set.<net.minecraft.world.entity.Relative>of(), yaw, pitch, false);
            return null;
        });
        ctx.runOnClient(mc -> {
            mc.player.setYRot(yaw);
            mc.player.setXRot(pitch);
        });
        ctx.waitTicks(5);
    }

    private static <T> T onServer(ClientGameTestContext ctx, java.util.function.BiFunction<ServerLevel, ServerPlayer, T> f) {
        AtomicReference<Object[]> box = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = playerId != null ? playerId : mc.player.getUUID();
            server.execute(() -> {
                try {
                    box.set(new Object[]{f.apply(server.overworld(), server.getPlayerList().getPlayer(id)), null});
                } catch (Throwable t) {
                    box.set(new Object[]{null, t});
                }
            });
        });
        ctx.waitFor(mc -> box.get() != null, 400);
        if (box.get()[1] != null) {
            throw new AssertionError("server task threw", (Throwable) box.get()[1]);
        }
        return (T) box.get()[0];
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    private static void say(String s) {
        System.out.println("[" + CASE + "] " + s);
    }
}
