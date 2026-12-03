package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;

/**
 * {@code 1202-sim-blaze-hydra} (acalpha-1202: a sim floor failed Higher Blaze because Terror's outermost arrow, 10 degrees
 * out and 30% faster, killed a blaze that was not due). Auto Blaze's own shot check is asked for a shot at a target with a
 * second blaze on that lane only: without armor the shot is taken, with Terror on no shot it returns may touch the second.
 */
final class SimBlazeHydra1202 {

    static final String NAME = "1202-sim-blaze-hydra";
    private static final String BLAZE = "com.killer560.hub.autopuzzles.AutoBlaze";
    private static final String LOADOUT = "com.killer560.hub.roomsim.SimLoadout";

    private SimBlazeHydra1202() {
    }

    private static void select(ClientGameTestContext ctx, String set) {
        Object v = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimArmor", set);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LOADOUT, "setArmor", new Class<?>[]{v.getClass()}, new Object[]{v}));
        ctx.waitTicks(6);
    }

    /** Positions of an arrow, one per tick from the bow (drag 0.99, gravity 0.05). */
    private static List<Vec3> flight(Vec3 eye, float yaw, float pitch, double speed) {
        List<Vec3> out = new ArrayList<>();
        Vec3 p = eye;
        double y = Math.toRadians(yaw);
        double x = Math.toRadians(pitch);
        Vec3 m = new Vec3(-Math.sin(y) * Math.cos(x), -Math.sin(x), Math.cos(y) * Math.cos(x)).scale(speed);
        for (int i = 0; i <= 12; i++) {
            out.add(p);
            p = p.add(m);
            m = new Vec3(m.x * 0.99, m.y * 0.99 - 0.05, m.z * 0.99);
        }
        return out;
    }

    private static boolean touches(List<Vec3> flight, AABB box) {
        for (int i = 1; i < flight.size(); i++) {
            if (box.clip(flight.get(i - 1), flight.get(i)).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private static Object box(AABB b, boolean target) {
        try {
            var c = Class.forName(BLAZE + "$BlazeHitbox").getDeclaredConstructor(AABB.class, boolean.class);
            c.setAccessible(true);
            return c.newInstance(b, target);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no BlazeHitbox", e);
        }
    }

    private static float[] canHit(ClientGameTestContext ctx, Vec3 eye, List<Object> boxes) {
        return ctx.computeOnClient(mc -> (float[]) ModUnderTest.staticCall(BLAZE, "canHit",
                new Class<?>[]{Minecraft.class, LocalPlayer.class, Vec3.class, List.class, boolean.class},
                new Object[]{mc, mc.player, eye, boxes, true}));
    }

    /** The failed shot itself: where he stood and the six blazes left (5 due), moved into open air. Terror is on. */
    private static void shotFive(ClientGameTestContext ctx, List<String> f, Vec3 feet) {
        Vec3 eye = new Vec3(feet.x, 290, feet.z);
        Vec3 move = eye.subtract(-113.5, 275.27, -150.5);
        double[][] at = {{-118.5, 291.9, -151.5}, {-122.5, 286.9, -149.5}, {-120.5, 256.9, -153.5},
                {-120.5, 301.9, -153.5}, {-118.5, 296.9, -149.5}, {-120.5, 281.9, -149.5}};
        List<Object> boxes = new ArrayList<>();
        List<AABB> others = new ArrayList<>();
        for (int i = 0; i < at.length; i++) {
            Vec3 c = new Vec3(at[i][0], at[i][1], at[i][2]).add(move);
            double w = i == 0 ? 0.35 : 0.75;
            double h = i == 0 ? 0.8 : 1.45;
            AABB b = new AABB(c.x - w, c.y - h, c.z - w, c.x + w, c.y + h, c.z + w);
            boxes.add(box(b, i == 0));
            if (i > 0) {
                others.add(b);
            }
        }
        float[] shot = canHit(ctx, eye, boxes);
        println(NAME, "shot five with Terror " + java.util.Arrays.toString(shot));
        for (int lane = -2; shot != null && lane <= 2; lane++) {
            for (int i = 0; i < others.size(); i++) {
                expect(f, "shot five: the arrow at " + lane * 5 + " misses blaze " + (i + 6),
                        touches(flight(eye, shot[0] + lane * 5f, shot[1], 3.9), others.get(i)), false);
            }
        }
        select(ctx, "NONE");
        float[] bare = canHit(ctx, eye, boxes);
        println(NAME, "shot five without armor " + java.util.Arrays.toString(bare));
        expect(f, "shot five: without armor there is a shot (the floor took yaw 101.3 pitch -73.1)", bare != null, true);
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        start(ctx, "S1", true);
        try {
            select(ctx, "NONE");
            Vec3 feet = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 eye = new Vec3(feet.x, 290, feet.z);
            Vec3 t = eye.add(-12, 6, 0);
            Object target = box(new AABB(t.x - 0.35, t.y - 0.8, t.z - 0.35, t.x + 0.35, t.y + 0.8, t.z + 0.35), true);
            float[] alone = canHit(ctx, eye, List.of(target));
            expect(f, "a lone target gets a shot", alone != null, true);
            if (alone == null) {
                return;
            }
            Vec3 o = flight(eye, alone[0] + 10f, alone[1], 3.9).get(8);
            AABB other = new AABB(o.x - 0.75, o.y - 1.45, o.z - 0.75, o.x + 0.75, o.y + 1.45, o.z + 0.75);
            for (float lane : new float[]{-5f, 0f, 5f}) {
                expect(f, "the base arrow at " + lane + " misses the second blaze",
                        touches(flight(eye, alone[0] + lane, alone[1], 3.0), other), false);
            }
            List<Object> both = List.of(target, box(other, false));
            float[] none = canHit(ctx, eye, both);
            expect(f, "no armor: the same shot is taken", none != null && none[0] == alone[0] && none[1] == alone[1], true);

            select(ctx, "TERROR");
            float[] terror = canHit(ctx, eye, both);
            println(NAME, "alone " + java.util.Arrays.toString(alone) + ", Terror " + java.util.Arrays.toString(terror));
            expect(f, "Terror: a lone target still gets a shot", canHit(ctx, eye, List.of(target)) != null, true);
            if (terror != null) {
                for (int lane = -2; lane <= 2; lane++) {
                    expect(f, "Terror: the arrow at " + lane * 5 + " misses the second blaze",
                            touches(flight(eye, terror[0] + lane * 5f, terror[1], 3.9), other), false);
                }
            }
            shotFive(ctx, f, feet);
        } finally {
            SimArmor1115.selectNone(ctx);
        }
    }
}
