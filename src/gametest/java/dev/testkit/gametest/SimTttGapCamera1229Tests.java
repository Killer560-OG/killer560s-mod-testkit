package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;

/**
 * 1229-sim-tttgaps-camera: an auto puzzle's free camera that is still held after the Autopilot released the puzzle (a Tic Tac
 * Toe gap) does not start a new "puzzle working" spell, which held Auto Clear for two seconds; while the spell runs the camera
 * still renews it. 1129-sim-tttgaps only meets this when a gap happens to open with the camera held, so it cannot prove it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTttGapCamera1229Tests implements FabricClientGameTest {
    private static final String NAME = "1229-sim-tttgaps-camera";
    private static final String PKG = "com.killer560.hub.autopuzzles.";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            Object camera = ctx.computeOnClient(mc -> {
                Constructor<?> make = Class.forName(PKG + "FreeCam").getDeclaredConstructor(String.class);
                make.setAccessible(true);
                return make.newInstance("TicTacToe");
            });
            call(ctx, camera, "engage");
            require(working(ctx), "the held camera never started a spell (nothing tested)");
            // The spell is renewed by the camera alone, past its own 40-tick grace.
            for (int i = 0; i < 60; i++) {
                ctx.waitTicks(1);
                call(ctx, camera, "keep");
            }
            require(working(ctx), "a held camera stopped renewing its running spell");
            ctx.runOnClient(mc -> Class.forName(PKG + "AutoPuzzleActivity").getMethod("release", String.class)
                    .invoke(null, "test: Tic Tac Toe gap"));
            require(!working(ctx), "release left the spell running (nothing tested)");
            call(ctx, camera, "keep");
            boolean restarted = working(ctx);
            call(ctx, camera, "release");
            require(!restarted, "the camera still held after the release started a new puzzle spell");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(NAME, e);
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void call(ClientGameTestContext ctx, Object camera, String name) throws ReflectiveOperationException {
        ctx.runOnClient(mc -> {
            Method m = camera.getClass().getDeclaredMethod(name, LocalPlayer.class);
            m.setAccessible(true);
            m.invoke(camera, mc.player);
        });
    }

    private static boolean working(ClientGameTestContext ctx) throws ReflectiveOperationException {
        return ctx.computeOnClient(mc -> (Boolean) Class.forName(PKG + "AutoPuzzleActivity").getMethod("isWorking").invoke(null));
    }

    private static void require(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(NAME + ": " + why);
        }
    }
}
