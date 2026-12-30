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
        boolean walking;
        final List<net.minecraft.core.BlockPos> stones = new ArrayList<>();
        final boolean mustWalk;

        Walk(boolean mustWalk) {
            this.mustWalk = mustWalk;
        }

        /**
         * Each time the auto moves to a standing spot for a shot, until it has walked once, one stone goes into the client's
         * world on the line from that spot to the blaze it is for, where a step of 0.45 or 0.9 block clears it: the spot has no
         * clean shot and a step sideways has one. The stone goes in on the arrival line (logged before that tick's shot
         * check): placed earlier, the auto saw it and chose another spot. It goes when a new spot is chosen or a walk ends.
         */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            java.util.regex.Pattern at = java.util.regex.Pattern.compile("Blaze: (?:moving to standing spot \\d+ (-?\\d+), (-?\\d+), (-?\\d+), which has a shot at '[^']*?(Blaze \\d+/\\d+)"
                    + "|no listed spot has a clean shot at '[^']*?(Blaze \\d+/\\d+)[^']*'.*? - moving to (-?\\d+), (-?\\d+), (-?\\d+))");
            // A move of the room's plan names no blaze: the one it is for is the first listed one not already shot at.
            java.util.regex.Pattern plan = java.util.regex.Pattern.compile("Blaze: moving to (-?\\d+), (-?\\d+), (-?\\d+) for the plan of the room");
            java.util.regex.Pattern shot = java.util.regex.Pattern.compile("Blaze: shot at '[^']*?(Blaze \\d+/\\d+)");
            String[] shotAt = {null};
            String[] pending = {null, null}; // the "arrived on x, y, z" text awaited, and the blaze it is for
            dev.testkit.gametest.LogTap.onModLine = msg -> {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc.level == null || !mc.isSameThread()) {
                    return;
                }
                if (msg.contains("Blaze: walking to ")) {
                    walking = true;
                }
                if (msg.contains("walk ended - ")) {
                    clearStones(mc);
                    return;
                }
                if (walking) {
                    return;
                }
                java.util.regex.Matcher s = shot.matcher(msg);
                if (s.find()) {
                    shotAt[0] = s.group(1);
                }
                java.util.regex.Matcher p = plan.matcher(msg);
                if (p.find()) {
                    clearStones(mc);
                    pending[0] = "Blaze: arrived on " + p.group(1) + ", " + p.group(2) + ", " + p.group(3) + " (";
                    pending[1] = null;
                    return;
                }
                java.util.regex.Matcher m = at.matcher(msg);
                if (m.find()) {
                    clearStones(mc);
                    boolean listed = m.group(1) != null;
                    int g = listed ? 1 : 6;
                    pending[0] = "Blaze: arrived on " + m.group(g) + ", " + m.group(g + 1) + ", " + m.group(g + 2) + " (";
                    pending[1] = listed ? m.group(4) : m.group(5);
                    return;
                }
                if (pending[0] == null || !msg.contains(pending[0])) {
                    return;
                }
                java.util.regex.Matcher a = java.util.regex.Pattern.compile("arrived on (-?\\d+), (-?\\d+), (-?\\d+)").matcher(msg);
                if (!a.find()) {
                    return;
                }
                String name = pending[1];
                pending[0] = null;
                Object list = ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes");
                if (!(list instanceof List<?> l)) {
                    return;
                }
                net.minecraft.world.entity.Entity e = null;
                for (Object o : l) {
                    if (o instanceof net.minecraft.world.entity.Entity en && (name != null ? en.getDisplayName().getString().contains(name)
                            : shotAt[0] == null || !en.getDisplayName().getString().contains(shotAt[0]))) {
                        e = en;
                        break;
                    }
                }
                if (e == null) {
                    return;
                }
                blocked |= place(mc, Integer.parseInt(a.group(1)), Integer.parseInt(a.group(2)), Integer.parseInt(a.group(3)),
                        e.getBoundingBox().getCenter());
            };
        }

        private void clearStones(net.minecraft.client.Minecraft mc) {
            for (net.minecraft.core.BlockPos p : stones) {
                mc.level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            stones.clear();
        }

        /**
         * One stone block in the client's world on the shot from the spot's standing and sneaking eyes, placed where a step of
         * 0.45 or 0.9 block to a neighbor with floor takes the standing eye's shot clear of it (a spot with none gets nothing).
         */
        private boolean place(net.minecraft.client.Minecraft mc, int x, int y, int z, net.minecraft.world.phys.Vec3 aim) {
            net.minecraft.world.phys.Vec3 stand = new net.minecraft.world.phys.Vec3(x + 0.5, y + 1 + 1.62, z + 0.5);
            net.minecraft.world.phys.Vec3 sneak = new net.minecraft.world.phys.Vec3(x + 0.5, y + 1 + 1.27, z + 0.5);
            net.minecraft.world.phys.Vec3 dir = aim.subtract(stand).normalize();
            int[][] steps = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
            net.minecraft.core.BlockPos feet = new net.minecraft.core.BlockPos(x, y + 1, z);
            for (double t = 0.6; t < 4.0; t += 0.02) {
                net.minecraft.core.BlockPos c = net.minecraft.core.BlockPos.containing(stand.add(dir.scale(t)));
                if (c.equals(feet) || c.equals(feet.above()) // never inside his own body on the spot
                        || !mc.level.getBlockState(c).isAir() || !crosses(stand, aim, c) || !crosses(sneak, aim, c)) {
                    continue;
                }
                for (int[] st : steps) {
                    net.minecraft.core.BlockPos goal = new net.minecraft.core.BlockPos(x + st[0], y + 1, z + st[1]);
                    if (mc.level.getBlockState(goal.below()).isAir() || !mc.level.getBlockState(goal).isAir()
                            || !mc.level.getBlockState(goal.above()).isAir() || c.equals(goal) || c.equals(goal.above())) {
                        continue;
                    }
                    double len = Math.sqrt(st[0] * st[0] + st[1] * st[1]);
                    if (!crosses(stand.add(st[0] * 0.45 / len, 0, st[1] * 0.45 / len), aim, c)
                            || !crosses(stand.add(st[0] * 0.9 / len, 0, st[1] * 0.9 / len), aim, c)) {
                        mc.level.setBlock(c, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                        stones.add(c);
                        SimPuzzleSpeedTests.say(name, "blocked the shot from spot " + x + ", " + y + ", " + z + " with stone at " + c.toShortString() + " (a step " + st[0] + "," + st[1] + " clears it)");
                        return true;
                    }
                }
            }
            SimPuzzleSpeedTests.say(name, "no stone could be placed for spot " + x + ", " + y + ", " + z + " (no step of 0.45 or 0.9 clears one)");
            return false;
        }

        private static boolean crosses(net.minecraft.world.phys.Vec3 from, net.minecraft.world.phys.Vec3 to, net.minecraft.core.BlockPos c) {
            return new net.minecraft.world.phys.AABB(c).clip(from, to).isPresent();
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

        @Override
        Long blazeSeed() {
            return 4L; // first blaze mid-shaft: the auto moves to standing spots, which is what gets blocked
        }
    }
}
