package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * 1231-sim-blazepole (mod blazesides-fail-1231): Hypixel sends the lone iron bars of a Blaze room's middle pole as full
 * crosses, yet its arrows fly past the thin post. With the client's bars as Hypixel sends them, every shot Auto Blaze takes
 * must stay clear of the other blazes with the pole gone too: first the shot that failed Higher Blaze on the alpha server, at
 * its own positions, then the shots from the table's spots in both rooms.
 */
public class SimBlazePole1231Tests implements FabricClientGameTest {
    private static final String NAME = "1231-sim-blazepole";
    private static final String BLAZE = "com.killer560.hub.autopuzzles.AutoBlaze";
    private static final String MODEL = "com.killer560.hub.dungeon.DungeonModel";
    private static final Class<?>[] CLEAR = {Minecraft.class, LocalPlayer.class, Vec3.class, float.class, float.class, List.class,
            boolean.class};
    private static final Class<?>[] HIT = {Minecraft.class, LocalPlayer.class, Vec3.class, List.class, boolean.class, boolean.class};

    private record Shot(Vec3 eye, float[] aim, Object boxes, String at) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        if (!SimPuzzleSolveTests.seedRooms(ctx)) {
            throw new AssertionError("premise: no room captures on this machine");
        }
        List<String> wrong = new ArrayList<>();
        int judged = 0;
        for (boolean higher : new boolean[]{true, false}) {
            judged += room(ctx, higher, wrong);
        }
        SimMapPrecomputeTests.leaveSim(ctx);
        wrong.stream().limit(20).forEach(w -> say("WRONG " + w));
        if (judged < 200) {
            throw new AssertionError("only " + judged + " shots were judged");
        }
        if (!wrong.isEmpty()) {
            throw new AssertionError(wrong.size() + " of " + judged + " shots can kill a blaze out of turn, e.g. " + wrong.get(0));
        }
        say("PASS " + judged + " shots stay clear of the other blazes with the pole gone");
    }

    private static int room(ClientGameTestContext ctx, boolean higher, List<String> wrong) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, higher ? "Higher Blaze" : "Lower Blaze"})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        // The build is done before the player and the chunks are there: until then the room reads as air and every shot as clear.
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(100);
        ctx.waitFor(mc -> ModUnderTest.staticCall(MODEL, "currentRoomClayAndRotation") != null, 1800);
        ctx.waitFor(mc -> stands(mc).size() == 10, 1800);
        return ctx.computeOnClient(mc -> {
            int[] cr = (int[]) ModUnderTest.staticCall(MODEL, "currentRoomClayAndRotation");
            BlockState cross = Blocks.IRON_BARS.defaultBlockState().setValue(CrossCollisionBlock.NORTH, true)
                    .setValue(CrossCollisionBlock.EAST, true).setValue(CrossCollisionBlock.SOUTH, true)
                    .setValue(CrossCollisionBlock.WEST, true);
            List<BlockPos> pole = new ArrayList<>();
            for (int y = 0; y < 160; y++) {
                BlockPos at = SimBlazeWalk1230Tests.real(new int[]{15, y, 15}, cr);
                if (mc.level.getBlockState(at).is(Blocks.IRON_BARS)) {
                    pole.add(at);
                    mc.level.setBlock(at, cross, 18);
                }
            }
            if (pole.size() < 8) {
                wrong.add("premise: only " + pole.size() + " bars on the pole");
            }
            List<Shot> shots = new ArrayList<>();
            if (higher) {
                alphaShot(mc, cr, shots, wrong);
            }
            Random random = new Random(1231);
            for (int[] spot : SimBlazeWalk1230Tests.spots(higher ? "H" : "L")) {
                BlockPos block = SimBlazeWalk1230Tests.real(spot, cr);
                Vec3 eye = new Vec3(block.getX() + 0.5, block.getY() + 1 + 1.27, block.getZ() + 0.5);
                List<Entity> order = stands(mc);
                Collections.shuffle(order, random);
                for (int dead = 0; dead < order.size() - 1; dead++) {
                    List<Entity> left = order.subList(dead, order.size());
                    Object boxes = ModUnderTest.staticCall(BLAZE, "hitboxes", new Class<?>[]{List.class, Entity.class},
                            new Object[]{left, left.get(0)});
                    aim(mc, eye, boxes, "from " + block.toShortString() + " with " + left.size() + " left", shots);
                }
            }
            pole.forEach(at -> mc.level.setBlock(at, Blocks.AIR.defaultBlockState(), 18));
            int bad = 0;
            for (Shot s : shots) {
                if (!clear(mc, s.eye, s.aim[0], s.aim[1], s.boxes)) {
                    bad++;
                    wrong.add(String.format(Locale.ROOT, "%s: the volley at %.2f/%.2f flies through another blaze past the pole",
                            s.at, s.aim[0], s.aim[1]));
                }
            }
            say((higher ? "Higher" : "Lower") + " Blaze: " + pole.size() + " bars, " + shots.size() + " shots, " + bad + " unsafe");
            return shots.size();
        });
    }

    /** The volley that failed the room: aimed at the blaze due, its left side arrow killed the last one 6 ticks later. */
    private static void alphaShot(Minecraft mc, int[] cr, List<Shot> shots, List<String> wrong) {
        Vec3 eye = at(cr, 16.5, 104.086, 8.5);
        List<Object> boxes = new ArrayList<>();
        try {
            var make = Class.forName(BLAZE + "$BlazeHitbox").getDeclaredConstructor(AABB.class, boolean.class);
            make.setAccessible(true);
            for (double[] stand : new double[][]{{15, 95, 14}, {15, 111, 14}, {15, 87, 18}}) {
                boolean due = boxes.isEmpty();
                Vec3 c = at(cr, stand[0], stand[1] - 1, stand[2]);
                boxes.add(make.newInstance(AABB.ofSize(c, due ? 0.7 : 1.5, due ? 1.6 : 2.9, due ? 0.7 : 1.5), due));
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        Vec3 to = at(cr, 15, 95, 14).subtract(eye);
        float yaw = (float) Math.toDegrees(Math.atan2(to.z, to.x)) - 90;
        if (clear(mc, eye, yaw, 60.497f, boxes)) {
            wrong.add("the volley that failed Higher Blaze on the alpha server is called clear");
        }
        aim(mc, eye, boxes, "the alpha server's failed shot", shots);
    }

    private static void aim(Minecraft mc, Vec3 eye, Object boxes, String at, List<Shot> shots) {
        for (boolean margin : new boolean[]{true, false}) {
            float[] aim = (float[]) ModUnderTest.staticCall(BLAZE, "canHit", HIT, new Object[]{mc, mc.player, eye, boxes, true, margin});
            if (aim != null) {
                shots.add(new Shot(eye, aim, boxes, at));
            }
        }
    }

    private static boolean clear(Minecraft mc, Vec3 eye, float yaw, float pitch, Object boxes) {
        return (Boolean) ModUnderTest.staticCall(BLAZE, "volleyClear", CLEAR,
                new Object[]{mc, mc.player, eye.add(0, -0.1, 0), yaw, pitch, boxes, true});
    }

    /** A point of the room (block columns as the database counts them) in the world, whichever way the room is turned. */
    private static Vec3 at(int[] cr, double x, double y, double z) {
        Vec3 o = Vec3.atLowerCornerOf(SimBlazeWalk1230Tests.real(new int[]{0, 0, 0}, cr)).add(0.5, 0, 0.5);
        Vec3 ex = Vec3.atLowerCornerOf(SimBlazeWalk1230Tests.real(new int[]{1, 0, 0}, cr)).add(0.5, 0, 0.5).subtract(o);
        Vec3 ez = Vec3.atLowerCornerOf(SimBlazeWalk1230Tests.real(new int[]{0, 0, 1}, cr)).add(0.5, 0, 0.5).subtract(o);
        return o.add(ex.scale(x - 0.5)).add(ez.scale(z - 0.5)).add(0, y, 0);
    }

    private static List<Entity> stands(Minecraft mc) {
        List<Entity> out = new ArrayList<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof ArmorStand && e.getName().getString().contains("Blaze")) {
                out.add(e);
            }
        }
        out.sort(java.util.Comparator.comparingInt(Entity::getId));
        return out;
    }

    private static void say(String line) {
        System.out.println("[" + NAME + "] " + line);
    }
}
