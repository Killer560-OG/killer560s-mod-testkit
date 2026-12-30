package dev.testkit.gametest;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * The Beams hop an Auto Routes flight landed a block off (1015-sim-pathland, floor 3): planned from a landing 0.05 up,
 * sent from where he settled. From there the planned look meets another block, every sample point of the target gives
 * at best an aim through its neighbor's edge, and the clear window is narrower than a sixteenth of a block. The five
 * blocks are the only ones of the room any of those rays can meet, at his heights plus 100.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class BeamsReaim1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-logic-beams-reaim";
    private static final String PKG = "com.killer560.hub.";
    private static final int[][] BLOCKS = {{-28, 101, -113}, {-27, 100, -114}, {-23, 94, -117}, {-22, 94, -118},
            {-22, 95, -117}};
    private static final BlockPos TARGET = new BlockPos(-23, 94, -117);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        try (TestSingleplayerContext sp = ctx.worldBuilder().create()) {
            ctx.waitTicks(20);
            sp.getServer().runCommand("gamemode creative @a");
            // Twice over: the first teleport loads the chunks, so that the blocks can be set at all.
            sp.getServer().runCommand("tp @a -29.5 105 -110.5");
            ctx.waitTicks(60);
            // Under his feet, clear of every ray: they leave this column well above it.
            sp.getServer().runCommand("setblock -30 104 -111 minecraft:stone");
            for (int[] b : BLOCKS) {
                sp.getServer().runCommand("setblock " + b[0] + " " + b[1] + " " + b[2] + " minecraft:stone");
            }
            ctx.waitTicks(20);
            sp.getServer().runCommand("tp @a -29.5 105 -110.5");
            ctx.waitTicks(20);
            String failure = ctx.computeOnClient(mc -> run(mc.player));
            if (failure != null) {
                throw new AssertionError(failure);
            }
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static String run(LocalPlayer player) {
        try {
            if (player.position().distanceTo(new Vec3(-29.5, 105, -110.5)) > 0.001) {
                return "he is not on the spot: " + player.position();
            }
            Class<?> ex = Class.forName(PKG + "autoroutes.RouteExecutor");
            Class<?> tu = Class.forName(PKG + "livemap.autoclear.TeleportUtils");
            Method holds = tu.getMethod("holdsOn", Vec3.class, float.class, float.class, double.class, BlockPos.class);
            Method range = Class.forName(PKG + "livemap.autoclear.ClearExecutor").getMethod("hopRange");
            double dist = (double) range.invoke(null) + 1.0;
            Vec3 eye = new Vec3(-29.5, 105 + 1.27, -110.5);
            float planned = -130.89f;
            float pitch = 48.91f;
            if (!(boolean) holds.invoke(null, new Vec3(eye.x, eye.y + 0.05, eye.z), planned, pitch, dist, TARGET)) {
                return "setup: the planned look does not land from the landing it was planned from";
            }
            if ((boolean) holds.invoke(null, eye, planned, pitch, dist, TARGET)) {
                return "setup: the planned look still holds from where he settled";
            }
            field(ex, "warpTarget").set(null, TARGET);
            field(ex, "warpAimFrom").set(null, new Vec3(-29.5, 105.05, -110.5));
            field(ex, "warpYaw").setFloat(null, planned);
            field(ex, "warpPitch").setFloat(null, pitch);
            Method reaim = ex.getDeclaredMethod("reaimIfMoved", LocalPlayer.class, String.class);
            reaim.setAccessible(true);
            reaim.invoke(null, player, "path hop 2");
            float yaw = field(ex, "warpYaw").getFloat(null);
            float p = field(ex, "warpPitch").getFloat(null);
            boolean ok = (boolean) holds.invoke(null, eye, yaw, p, dist, TARGET);
            System.out.println("[" + NAME + "] re-aimed " + yaw + " / " + p + ", holds " + ok);
            field(ex, "warpTarget").set(null, null);
            field(ex, "warpAimFrom").set(null, null);
            return ok ? null : "the re-aim " + yaw + " / " + p + " runs through a block edge";
        } catch (ReflectiveOperationException e) {
            return "threw " + e + (e.getCause() == null ? "" : " - " + e.getCause());
        }
    }

    private static Field field(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
