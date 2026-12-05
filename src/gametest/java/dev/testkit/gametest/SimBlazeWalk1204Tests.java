package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * blazewalk-1204 (killer560, 2026-12-02: "with higher lower, it should be able to walk around to reposition as well, if
 * that would be better than ether warping somewhere. Because maybe it only needs to walk a quarter of a block and then
 * it can fully see everything", and "it should never miss a blaze shot"). The room is solved in the sim on the cheat
 * build; Auto Blaze must have walked at least once instead of warping, every walk must end where the shot is seen
 * (never "stuck" or "off route"), and no volley may be called a miss on a blaze that was alive (no "still alive").
 */
public final class SimBlazeWalk1204Tests {

    private SimBlazeWalk1204Tests() {
    }

    static final class Walk extends SimPuzzleSpeedTests.BlazeTimed {
        int walks;
        int walkEnds;
        int walkBad;
        int stillAlive;

        boolean blocked;
        final boolean mustWalk;

        Walk(boolean mustWalk) {
            this.mustWalk = mustWalk;
        }

        /**
         * The first time the auto moves to a standing spot, two stone blocks go into the client's world one block from
         * the eye (sneaking and standing) on the line to the first blaze, so that spot has no clean shot and a step
         * sideways has one (the sim's server is not told: its arrows are not blocked).
         */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            java.util.regex.Pattern at = java.util.regex.Pattern.compile("Blaze: (?:moving to standing spot \\d+|moving to) (-?\\d+), (-?\\d+), (-?\\d+)");
            dev.testkit.gametest.LogTap.onModLine = msg -> {
                java.util.regex.Matcher m = at.matcher(msg);
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (blocked || !m.find() || mc.level == null || !mc.isSameThread()) {
                    return;
                }
                Object list = ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes");
                if (!(list instanceof List<?> l) || l.isEmpty() || !(l.get(0) instanceof net.minecraft.world.entity.Entity e)) {
                    return;
                }
                blocked = true;
                net.minecraft.world.phys.Vec3 aim = e.position().add(0, -1.0, 0);
                for (double eyeY : new double[] {1.27, 1.62}) {
                    net.minecraft.world.phys.Vec3 eye = new net.minecraft.world.phys.Vec3(Integer.parseInt(m.group(1)) + 0.5,
                            Integer.parseInt(m.group(2)) + 1 + eyeY, Integer.parseInt(m.group(3)) + 0.5);
                    net.minecraft.core.BlockPos p = net.minecraft.core.BlockPos.containing(eye.add(aim.subtract(eye).normalize()));
                    if (mc.level.getBlockState(p).isAir()) {
                        mc.level.setBlock(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                    }
                }
            };
        }

        @Override
        void line(int t, String l) {
            if (l.contains("[AutoPuzzles] Blaze: walking to ") && l.contains("instead of warping")) {
                walks++;
            }
            if (l.contains("[AutoPuzzles] Blaze: walk ended - ")) {
                walkEnds++;
                if (l.contains("walk ended - stuck") || l.contains("walk ended - off route")) {
                    walkBad++;
                }
            }
            if (l.contains("and it is still alive - trying another spot")) {
                stillAlive++;
            }
            super.line(t, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            String base = super.verdict(ctx, solvedAt);
            if (base != null) {
                bad.add(base);
            }
            dev.testkit.gametest.LogTap.onModLine = null;
            if (!blocked) {
                bad.add("the auto never moved to a spot, so no line of fire was blocked - nothing was tested");
            }
            if (mustWalk && walks == 0) {
                bad.add("Auto Blaze never walked to reposition (0 'walking to' lines): the feature did not act");
            }
            if (walkEnds < walks) {
                bad.add(walks + " walk(s) started, only " + walkEnds + " ended");
            }
            if (walkBad > 0) {
                bad.add(walkBad + " walk(s) ended stuck or off route");
            }
            if (stillAlive > 0) {
                bad.add(stillAlive + " volley(s) called a miss on a blaze that was alive");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String s = super.summary() + " | walks " + walks + ", ended " + walkEnds + ", bad " + walkBad;
            SimPuzzleSpeedTests.say(name, s);
            return s;
        }
    }

    abstract static class WalkBase extends SimPuzzleSpeedTests.BlazeSpeedBase {
        final boolean mustWalk;

        WalkBase(String slug, String room, boolean mustWalk) {
            super(slug, room);
            this.mustWalk = mustWalk;
        }

        @Override
        SolveExtra extra() {
            return new Walk(mustWalk);
        }
    }

    public static final class Higher extends WalkBase {
        public Higher() {
            super("blazewalk-higher-1204", "Higher Blaze", false);
        }

        @Override
        String scenarioName() {
            return "1204-sim-blazewalk-higher";
        }
    }

    public static final class Lower extends WalkBase {
        public Lower() {
            super("blazewalk-lower-1204", "Lower Blaze", true);
        }

        @Override
        String scenarioName() {
            return "1204-sim-blazewalk-lower";
        }
    }
}
