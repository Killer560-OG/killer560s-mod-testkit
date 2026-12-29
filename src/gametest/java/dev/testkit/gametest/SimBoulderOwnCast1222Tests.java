package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/** boulder-fairy-ownteleport-1222: case {@code 93-solve-boulderowncast-1222}. */
public final class SimBoulderOwnCast1222Tests {

    /**
     * He right clicks his Aspect of the Void while Auto Boulder walks him: the teleport is his own, so Auto Boulder reports no
     * server correction for it, plans its walk again from where it put him, and still solves the room.
     */
    public static final class BoulderOwnCast extends SimPuzzleSolveTests.Base {
        public BoulderOwnCast() {
            super(new SimPuzzleSolveTests.Spec("boulderowncast-1222", "Boulder", "setAutoBoulderEnabled", "isAutoBoulderEnabled",
                    "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true, 150,
                    SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick", "BoulderSolverFeature.getRemainingClicks"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int walked;
                int tries;
                int castAt = -1;
                boolean pressed;
                float yaw;
                double moved;
                Vec3 from = Vec3.ZERO;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    ctx.runOnClient(mc -> step(mc, t));
                }

                private void step(Minecraft mc, int t) {
                    var p = mc.player;
                    boolean walking = p != null && dev.testkit.compat.McCompat.screen(mc) == null && p.onGround()
                            && Boolean.TRUE.equals(dev.testkit.gametest.mod.Mod.field("autopuzzles.AutoBoulder", "walking"));
                    walked = walking ? walked + 1 : 0;
                    if (moved >= 3 || p == null) {
                        return;
                    }
                    if (castAt >= 0 && t <= castAt + 12) {
                        if (pressed) {
                            moved = Math.max(moved, p.position().subtract(from).dot(Vec3.directionFromRotation(0f, yaw)));
                        } else if (walking) { // his view is on the free lane since last tick: the click
                            pressed = true;
                            from = p.position();
                            net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                        }
                        return;
                    }
                    if (walked >= 3 && tries < 6 && freeLane(mc)) {
                        tries++;
                        castAt = t;
                        pressed = false;
                        // the mouse: a held camera takes it as his own view, the body keeps the walk's look
                        p.turn(Mth.wrapDegrees(yaw - p.getViewYRot(1f)) / 0.15, -p.getViewXRot(1f) / 0.15);
                    }
                }

                /** Sets {@link #yaw} to the level direction with the longest free floor ahead, 6 to 12 blocks. */
                private boolean freeLane(Minecraft mc) {
                    var p = mc.player;
                    double best = 0;
                    for (int y = -180; y < 180; y += 15) {
                        Vec3 dir = Vec3.directionFromRotation(0f, y);
                        double d = 12;
                        for (double h : new double[]{0.2, 1.0, 1.7}) {
                            Vec3 a = p.position().add(0, h, 0);
                            HitResult hit = mc.level.clip(new ClipContext(a, a.add(dir.scale(13)), ClipContext.Block.COLLIDER,
                                    ClipContext.Fluid.NONE, p));
                            d = Math.min(d, hit.getType() == HitResult.Type.MISS ? 12 : a.distanceTo(hit.getLocation()) - 1);
                        }
                        for (double k = 1; k <= d; k++) {
                            BlockPos under = BlockPos.containing(p.position().add(dir.scale(k)).add(0, -0.5, 0));
                            if (mc.level.getBlockState(under).getCollisionShape(mc.level, under).isEmpty()) {
                                d = k - 1;
                            }
                        }
                        if (d > best) {
                            best = d;
                            yaw = y;
                        }
                    }
                    return best >= 6;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    List<String> log = LogTap.since(mark);
                    if (moved < 3) {
                        return "his Aspect never moved him during a walk (nothing tested): " + summary();
                    }
                    if (log.stream().anyMatch(l -> l.contains("[Correction] Auto Boulder"))) {
                        return "his own teleport was reported as a server correction";
                    }
                    return log.stream().anyMatch(l -> l.contains("Boulder: his own item's teleport")) ? null
                            : "Auto Boulder never saw his teleport (nothing tested)";
                }

                @Override
                String summary() {
                    return String.format(Locale.US, "his cast %d at tick %d moved him %.1f blocks along yaw %.0f", tries, castAt, moved, yaw);
                }
            };
        }
    }
}
