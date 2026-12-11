package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;

/**
 * {@code 1211-sim-talismans} (talisman-1211, killer560 2026-12-11: "to the sim you now need to add in the autostep talisman
 * and gravity talisman"). Sim Settings' Autostep Talisman (step height 1 block, off while sneaking) and Gravity Talisman
 * (gravity 0.2 a tick), saved with the sim loadout. Every check reads what the client's own physics did on a test pad
 * built at y 300 over the boss: whether a walk climbed a one-block step, and how high a plain jump went.
 */
final class SimTalisman1211 {

    static final String NAME = "1211-sim-talismans";
    private static final String LOADOUT = "com.killer560.hub.roomsim.SimLoadout";
    private static final int Y = 300;

    private SimTalisman1211() {
    }

    private static void cmd(ClientGameTestContext ctx, String c) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> server.getCommands().performPrefixedCommand(
                    server.createCommandSourceStack().withSuppressedOutput(), c));
        });
        ctx.waitTicks(3);
    }

    private static void set(ClientGameTestContext ctx, String method, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LOADOUT, method, new Class<?>[]{boolean.class}, new Object[]{on}));
        ctx.waitTicks(4);
    }

    /** Stands him on the pad, a block-and-a-half short of the step, facing it (+X). */
    private static void toPad(ClientGameTestContext ctx, int bx, int bz) {
        cmd(ctx, "tp @p " + (bx + 0.5) + " " + Y + " " + (bz + 0.5) + " -90 0");
        ctx.waitFor(mc -> mc.player.onGround() && Math.abs(mc.player.getY() - Y) < 1e-6, 100);
        ctx.waitTicks(2);
    }

    /** Holds forward (and sneak if asked) for 20 ticks; returns the feet y he ends at. */
    private static double walk(ClientGameTestContext ctx, boolean sneak) {
        if (sneak) ctx.getInput().holdKey(o -> o.keyShift);
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.waitTicks(20);
        ctx.getInput().releaseKey(o -> o.keyUp);
        if (sneak) ctx.getInput().releaseKey(o -> o.keyShift);
        ctx.waitTicks(3);
        return ctx.computeOnClient(mc -> mc.player.getY());
    }

    /** One plain jump from the pad; returns {peak height above the pad, vertical speed after the jump tick}. */
    private static double[] jump(ClientGameTestContext ctx) {
        ctx.getInput().holdKey(o -> o.keyJump);
        ctx.waitTick();
        ctx.getInput().releaseKey(o -> o.keyJump);
        double peak = 0;
        double v1 = Double.NaN;
        for (int i = 0; i < 30; i++) {
            double[] s = ctx.computeOnClient(mc -> new double[]{mc.player.getY(), mc.player.getDeltaMovement().y});
            if (Double.isNaN(v1) && s[0] > Y + 1e-6) v1 = s[1];
            peak = Math.max(peak, s[0] - Y);
            ctx.waitTick();
        }
        return new double[]{peak, v1};
    }

    private static String file() throws Exception {
        var fld = Class.forName(LOADOUT).getDeclaredField("FILE");
        fld.setAccessible(true);
        Path p = (Path) fld.get(null);
        return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : "";
    }

    private static String round(double v) {
        return String.format(java.util.Locale.ROOT, "%.4f", v);
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        start(ctx, "S1", true);
        int[] b = ctx.computeOnClient(mc -> new int[]{mc.player.getBlockX(), mc.player.getBlockZ()});
        int bx = b[0], bz = b[1];
        String pad = (bx - 1) + " " + (Y - 1) + " " + (bz - 1) + " " + (bx + 5) + " " + (Y + 6) + " " + (bz + 1);
        try {
            set(ctx, "setAutostep", false);
            set(ctx, "setGravity", false);
            cmd(ctx, "fill " + pad + " minecraft:air");
            cmd(ctx, "fill " + (bx - 1) + " " + (Y - 1) + " " + (bz - 1) + " " + (bx + 5) + " " + (Y - 1) + " " + (bz + 1) + " minecraft:stone");
            cmd(ctx, "fill " + (bx + 2) + " " + Y + " " + (bz - 1) + " " + (bx + 5) + " " + Y + " " + (bz + 1) + " minecraft:stone");

            toPad(ctx, bx, bz);
            expect(f, "Off: step height", round(ctx.computeOnClient(mc -> (double) mc.player.maxUpStep())), "0.6000");
            expect(f, "Off: gravity", round(ctx.computeOnClient(mc -> mc.player.getGravity())), "0.0800");
            expect(f, "Off: a walk into the one-block step stays below it (feet y)", round(walk(ctx, false)), round(Y));
            toPad(ctx, bx, bz);
            double[] plain = jump(ctx);
            println(NAME, "Off: jump peak " + round(plain[0]) + ", speed after the jump tick " + round(plain[1]));
            expect(f, "Off: plain jump peak", round(plain[0]), "1.2522");

            set(ctx, "setAutostep", true);
            toPad(ctx, bx, bz);
            expect(f, "Autostep: step height", round(ctx.computeOnClient(mc -> (double) mc.player.maxUpStep())), "1.0000");
            expect(f, "Autostep: the walk climbs the step without a jump (feet y)", round(walk(ctx, false)), round(Y + 1));
            toPad(ctx, bx, bz);
            ctx.getInput().holdKey(o -> o.keyShift);
            ctx.waitTicks(4);
            expect(f, "Autostep, sneaking: step height back to vanilla", round(ctx.computeOnClient(mc -> (double) mc.player.maxUpStep())), "0.6000");
            ctx.getInput().releaseKey(o -> o.keyShift);
            expect(f, "Autostep, sneaking: the walk stays below the step (feet y)", round(walk(ctx, true)), round(Y));
            expect(f, "Autostep: saved in the loadout file", file().contains("\"autostepTalisman\": true"), true);

            set(ctx, "setAutostep", false);
            set(ctx, "setGravity", true);
            toPad(ctx, bx, bz);
            expect(f, "Gravity: gravity", round(ctx.computeOnClient(mc -> mc.player.getGravity())), "0.2000");
            double[] heavy = jump(ctx);
            println(NAME, "Gravity: jump peak " + round(heavy[0]) + ", speed after the jump tick " + round(heavy[1]));
            expect(f, "Gravity: speed after the jump tick (0.42 - 0.2) * 0.98", round(heavy[1]), "0.2156");
            expect(f, "Gravity: plain jump peak", round(heavy[0]), "0.6509");
            expect(f, "Gravity: saved in the loadout file", file().contains("\"gravityTalisman\": true"), true);
            ctx.runOnClient(mc -> call(LOADOUT, "reload"));
            expect(f, "Gravity: reload (a restart) reads it back", ctx.computeOnClient(mc -> String.valueOf(call(LOADOUT, "gravity"))), "true");

            set(ctx, "setGravity", false);
            expect(f, "Both off again: gravity back to vanilla", round(ctx.computeOnClient(mc -> mc.player.getGravity())), "0.0800");
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.getInput().releaseKey(o -> o.keyShift);
            try {
                set(ctx, "setAutostep", false);
                set(ctx, "setGravity", false);
            } catch (Throwable ignored) {
                // a jar without the talismans
            }
            cmd(ctx, "fill " + pad + " minecraft:air");
        }
    }
}
