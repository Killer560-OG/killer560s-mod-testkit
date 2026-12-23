package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.command;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.tp;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1222-boss-sphere-glass} (diorite-glass-cutoff-1222, killer560 2026-12-22: "Why is this cutting off the glass too"):
 * F7 Phase 1 with I Hate Diorite on, standing where he stood beside the red pillar and looking at the purple one, Maxor a
 * few blocks ahead and a little below, so the Aggro Sphere (Through Walls, alone: its surface passes through the player's
 * feet) lies between the camera and the pillar. Improved Transparency off, as he plays.
 * <p>
 * Two screenshots from the same pose, sphere off and on. For every sample on the pillar's near face that the sphere covers,
 * the pixel with the sphere must be the sphere's tint over the SAME pixel without it: the glass is still drawn under the
 * sphere. Before the fix the sphere's depth draw ran before translucent terrain and the glass inside its outline was gone,
 * so those pixels were the tint over the room behind the pillar. Samples the sphere does not cover are the open-air
 * control: unchanged. The sphere must have drawn, tinted its samples, and the sampled blocks must be purple glass.
 */
final class SimBossSphereGlass1222 {

    static final String NAME = "1222-boss-sphere-glass";
    private static final String CFG = "com.killer560.hub.maxor.MaxorConfig";
    private static final String SPH = "com.killer560.hub.maxor.MaxorAggroSphere";
    private static final String GLASS_CFG = "com.killer560.hub.diorite.DioriteGlassConfig";
    private static final String GLASS = "com.killer560.hub.diorite.DioriteGlassFeature";
    private static final int ID = 9_001_222;
    /** His feet, yaw and pitch in the third screenshot of his report. */
    private static final double[] FEET = {98.3, 169.0, 47.9};
    private static final float YAW = 0f, PITCH = -24f;
    /**
     * Maxor: 6 ahead and 1.2 below the feet, so the eye is half a block outside the sphere and its outline crosses the
     * visible glass (y 177 to 189; a wall hides the pillar below) near y 183: about nine sample rows under it, six above.
     */
    private static final double[] BOSS = {98.3, 167.8, 53.9};
    /** The purple pillar's column (I Hate Diorite's third pillar) and the plane of its face toward the player. */
    private static final int PILLAR_X0 = 97, PILLAR_X1 = 103, PILLAR_Z0 = 62, PILLAR_Z1 = 68;

    private SimBossSphereGlass1222() {
    }

    private static Boolean improvedTransparency(Minecraft mc, Boolean set) {
        try {
            Object opt = mc.options.getClass().getMethod("improvedTransparency").invoke(mc.options);
            Boolean old = (Boolean) opt.getClass().getMethod("get").invoke(opt);
            if (set != null) {
                opt.getClass().getMethod("set", Object.class).invoke(opt, set);
            }
            return old;
        } catch (ReflectiveOperationException e) {
            return null; // 26.2 has no such option: it always draws the classic way
        }
    }

    /** Keeps the stand-in wither where it was put for {@code ticks} ticks. */
    private static void hold(ClientGameTestContext ctx, int ticks) {
        for (int i = 0; i < ticks; i++) {
            ctx.runOnClient(mc -> {
                Entity w = mc.level.getEntity(ID);
                if (w != null) {
                    w.setPos(BOSS[0], BOSS[1], BOSS[2]);
                    w.xo = BOSS[0];
                    w.yo = BOSS[1];
                    w.zo = BOSS[2];
                    w.setDeltaMovement(Vec3.ZERO);
                }
            });
            ctx.waitTick();
        }
    }

    private static long frames(ClientGameTestContext ctx) {
        return (Long) ctx.computeOnClient(mc -> call(SPH, "framesDrawn"));
    }

    private static int[] project(Minecraft mc, Vec3 p) {
        var cam = mc.gameRenderer.mainCamera();
        Vec3 d = p.subtract(cam.position());
        var fw = cam.forwardVector();
        var up = cam.upVector();
        var left = cam.leftVector();
        double depth = d.x * fw.x() + d.y * fw.y() + d.z * fw.z();
        if (depth <= 0.05) {
            return null;
        }
        double u = -(d.x * left.x() + d.y * left.y() + d.z * left.z());
        double v = d.x * up.x() + d.y * up.y() + d.z * up.z();
        double fpx = (mc.getWindow().getHeight() / 2.0) / Math.tan(Math.toRadians(cam.getFov()) / 2.0);
        return new int[]{(int) Math.round(mc.getWindow().getWidth() / 2.0 + u / depth * fpx),
                (int) Math.round(mc.getWindow().getHeight() / 2.0 - v / depth * fpx)};
    }

    /** One sample on the pillar's face: window pixel, and whether the sphere covers it (1), clearly does not (0), or is too near its edge (-1). */
    private record Sample(int x, int y, int covered) {
    }

    /** By registry name: the block constants moved between game versions. */
    private static boolean purpleGlass(Minecraft mc, BlockPos pos) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(mc.level.getBlockState(pos).getBlock()).getPath()
                .equals("purple_stained_glass");
    }

    private static List<Sample> samples(Minecraft mc, double radius) {
        List<Sample> out = new ArrayList<>();
        int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
        for (int y = 150; y <= 230; y++) {
            if (purpleGlass(mc, new BlockPos(100, y, PILLAR_Z0))) {
                lo = Math.min(lo, y);
                hi = Math.max(hi, y);
            }
        }
        if (lo > hi) {
            return out;
        }
        Vec3 eye = mc.gameRenderer.mainCamera().position();
        Vec3 boss = new Vec3(BOSS[0], BOSS[1], BOSS[2]);
        for (double y = lo + 0.75; y <= hi + 0.25; y += 0.5) {
            for (double x = PILLAR_X0 + 1.25; x <= PILLAR_X1 - 0.25; x += 0.5) {
                Vec3 s = new Vec3(x, y, PILLAR_Z0);
                if (!purpleGlass(mc, BlockPos.containing(x, y, PILLAR_Z0 + 0.5))) {
                    continue;
                }
                // Only a face the camera really sees: the first block on the way must be the pillar itself.
                BlockHitResult hit = mc.level.clip(new ClipContext(eye, s.add(0, 0, 0.5), ClipContext.Block.OUTLINE,
                        ClipContext.Fluid.NONE, mc.player));
                BlockPos at = hit.getBlockPos();
                if (hit.getType() != HitResult.Type.BLOCK || at.getX() < PILLAR_X0 || at.getX() > PILLAR_X1
                        || at.getZ() < PILLAR_Z0 || at.getZ() > PILLAR_Z1) {
                    continue;
                }
                int[] px = project(mc, s);
                if (px == null || px[0] < 2 || px[1] < 2 || px[0] >= mc.getWindow().getWidth() - 2
                        || px[1] >= mc.getWindow().getHeight() - 2) {
                    continue;
                }
                Vec3 d = s.subtract(eye).normalize();
                double t = boss.subtract(eye).dot(d);
                double miss = eye.add(d.scale(t)).distanceTo(boss);
                // The drawn sphere is a 16 x 32 polyhedron at most 1 % inside the true one: keep 3 % clear of its outline
                // on both sides (about a block and a half on the pillar).
                int covered = t > 0 && miss < radius * 0.97 ? 1 : t <= 0 || miss > radius * 1.03 ? 0 : -1;
                out.add(new Sample(px[0], px[1], covered));
            }
        }
        return out;
    }

    private static int greenness(int rgb) {
        return ((rgb >> 8) & 255) - Math.max((rgb >> 16) & 255, rgb & 255);
    }

    /** Largest channel error of {@code with} against {@code tint} laid over {@code without} keeping {@code keep} of it. */
    private static double tintError(int without, int with, int tint, double keep) {
        double worst = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            double want = ((without >> shift) & 255) * keep + ((tint >> shift) & 255) * (1 - keep);
            worst = Math.max(worst, Math.abs(((with >> shift) & 255) - want));
        }
        return worst;
    }

    static void run(ClientGameTestContext ctx, List<String> f) throws Exception {
        Object cfg = ctx.computeOnClient(mc -> ModUnderTest.config(CFG));
        Object glassCfg = ctx.computeOnClient(mc -> ModUnderTest.config(GLASS_CFG));
        boolean hudBefore = ctx.computeOnClient(McCompat::hudHidden);
        Boolean itBefore = ctx.computeOnClient(mc -> improvedTransparency(mc, null));
        ParticleStatus particlesBefore = ctx.computeOnClient(mc -> mc.options.particles().get());
        long mark = start(ctx, "P1", true);
        try {
            if (!SimBossTests.waitChat(ctx, mark, "[BOSS] Maxor: WELL! WELL! WELL! LOOK WHO'S HERE!", 40)) {
                f.add("Phase 1 never started");
                return;
            }
            ctx.runOnClient(mc -> {
                ModUnderTest.set(glassCfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setAggroSphere", false);
                ModUnderTest.set(cfg, "setAggroThroughWalls", true);
                mc.options.particles().set(ParticleStatus.MINIMAL);
                McCompat.setHudHidden(mc, true);
                McCompat.clearChatAndToasts(mc);
                improvedTransparency(mc, false);
            });
            // Footing at his spot whatever the arena has there (a barrier draws nothing).
            command(ctx, "fill 97 168 47 99 168 48 minecraft:barrier replace minecraft:air");
            tp(ctx, FEET[0], FEET[1], FEET[2], YAW, PITCH);
            ctx.waitTicks(Boolean.TRUE.equals(itBefore) ? 80 : 20);
            Vec3 feet = ctx.computeOnClient(mc -> mc.player.position());
            if (feet.distanceTo(new Vec3(FEET[0], FEET[1], FEET[2])) > 0.3) {
                f.add("the player is at " + feet + ", not at his spot");
                return;
            }
            if (!until(ctx, "I Hate Diorite to swap the pillars", mc -> (Integer) call(GLASS, "swapped") > 0, 100)) {
                f.add("I Hate Diorite swapped no block in Phase 1");
                return;
            }
            ctx.runOnClient(mc -> {
                WitherBoss w = new WitherBoss(EntityTypes.WITHER, mc.level);
                w.setId(ID);
                w.setCustomName(Component.literal("Maxor"));
                w.setPos(BOSS[0], BOSS[1], BOSS[2]);
                mc.level.addEntity(w);
            });
            hold(ctx, 30);
            long off = frames(ctx);
            hold(ctx, 5);
            expect(f, "no sphere drawn while the switch is off", frames(ctx), off);
            Path shotOff = ctx.takeScreenshot(Report.fileName(NAME + "-sphere-off"));
            Report.screenshot(NAME + "-sphere-off", shotOff);

            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setAggroSphere", true));
            hold(ctx, 25);
            long on = frames(ctx);
            hold(ctx, 5);
            double radius = (Double) ctx.computeOnClient(mc -> call(SPH, "lastRadius"));
            expect(f, "the sphere drew", frames(ctx) > on, true);
            expect(f, "alone it is the 'you closest' sphere", ctx.computeOnClient(mc -> call(SPH, "lastSelfClosest")), true);
            double wantRadius = new Vec3(BOSS[0], BOSS[1], BOSS[2]).distanceTo(new Vec3(FEET[0], FEET[1], FEET[2]));
            if (Math.abs(radius - wantRadius) > 0.4) {
                f.add(String.format(Locale.ROOT, "the sphere's radius was %.2f, wanted %.2f (to the stand-in Maxor)", radius, wantRadius));
                return;
            }
            Path shotOn = ctx.takeScreenshot(Report.fileName(NAME + "-sphere-on"));
            Report.screenshot(NAME + "-sphere-on", shotOn);

            int[] window = ctx.computeOnClient(mc -> new int[]{mc.getWindow().getWidth(), mc.getWindow().getHeight()});
            List<Sample> samples = ctx.computeOnClient(mc -> samples(mc, radius));
            int tint = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(cfg, "getAggroSelfColor", new Class<?>[]{}, new Object[]{}));
            BufferedImage a = javax.imageio.ImageIO.read(shotOff.toFile());
            BufferedImage b = javax.imageio.ImageIO.read(shotOn.toFile());
            double sx = a.getWidth() / (double) window[0], sy = a.getHeight() / (double) window[1];
            // One layer keeps 82 % of what is behind it (the sphere's fill is 18 %); from outside the camera looks through two.
            double one = 0.82, two = one * one;
            int covered = 0, tinted = 0, kept = 0, open = 0, same = 0;
            long[] sum = new long[6];
            for (Sample s : samples) {
                int x = Math.min(a.getWidth() - 1, (int) (s.x() * sx)), y = Math.min(a.getHeight() - 1, (int) (s.y() * sy));
                int pa = a.getRGB(x, y), pb = b.getRGB(x, y);
                if (s.covered() == 1) {
                    covered++;
                    if (greenness(pb) - greenness(pa) >= 15) {
                        tinted++;
                    }
                    if (Math.min(tintError(pa, pb, tint, one), tintError(pa, pb, tint, two)) <= 10) {
                        kept++;
                    }
                    for (int i = 0; i < 3; i++) {
                        sum[i] += (pa >> (16 - 8 * i)) & 255;
                        sum[3 + i] += (pb >> (16 - 8 * i)) & 255;
                    }
                } else if (s.covered() == 0) {
                    open++;
                    if (tintError(pa, pb, tint, 1.0) <= 6) {
                        same++;
                    }
                }
            }
            println(NAME, String.format(Locale.ROOT, "radius %.2f, %d samples on the purple pillar: %d under the sphere (%d tinted, "
                            + "%d still glass), %d in the open (%d unchanged); mean under the sphere off rgb %d,%d,%d on rgb %d,%d,%d",
                    radius, samples.size(), covered, tinted, kept, open, same,
                    covered == 0 ? 0 : sum[0] / covered, covered == 0 ? 0 : sum[1] / covered, covered == 0 ? 0 : sum[2] / covered,
                    covered == 0 ? 0 : sum[3] / covered, covered == 0 ? 0 : sum[4] / covered, covered == 0 ? 0 : sum[5] / covered));
            if (covered < 30 || open < 10) {
                f.add("the scene is wrong: " + covered + " pillar samples under the sphere and " + open + " in the open (wanted 30 and 10)");
                return;
            }
            if (tinted < covered * 0.9) {
                f.add("the sphere tinted only " + tinted + " of its " + covered + " samples: it is not where the test put it");
            }
            if (same < open * 0.85) {
                f.add("control: only " + same + " of " + open + " pillar samples outside the sphere stayed as they were");
            }
            if (kept < covered * 0.85) {
                f.add("the purple pillar's glass is cut off under the Aggro Sphere: only " + kept + " of " + covered
                        + " samples are the sphere's tint over the glass that is there without it");
            }
        } finally {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(cfg, "setAggroSphere", false);
                ModUnderTest.set(cfg, "setAggroThroughWalls", false);
                ModUnderTest.set(glassCfg, "setEnabled", false);
                if (mc.level != null) {
                    mc.level.removeEntity(ID, Entity.RemovalReason.DISCARDED);
                }
                mc.options.particles().set(particlesBefore);
                McCompat.setHudHidden(mc, hudBefore);
                if (itBefore != null) {
                    improvedTransparency(mc, itBefore);
                }
            });
        }
    }
}
