package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Auto Blaze never takes a shot that only just passes when one move gives a shot with room to spare. Each time the auto
 * arrives on a spot, one stone goes into the client's world beside its line of fire, chosen with the mod's own judge
 * ({@code AutoBlaze.testShot}) so that the shot still passes but has no margin. The auto must then move first ("has no
 * margin - moving first", or a move of the room's plan), never shoot from the grazed spot, and the room must be solved in
 * order with no volley missed (one shot per blaze).
 */
public final class SimBlazeSure1206Tests {

    private static final String AUTO_BLAZE = "com.killer560.hub.autopuzzles.AutoBlaze";

    private SimBlazeSure1206Tests() {
    }

    static final class Sure extends SimPuzzleSpeedTests.BlazeTimed {
        int grazed;
        int sureMoves;
        int unsureShots;
        int stillAlive;
        boolean hookMissing;
        int shotGrazed;
        private boolean onGrazed; // a stone took the margin here and he has neither moved nor shot since
        final List<BlockPos> stones = new ArrayList<>();

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            dev.testkit.gametest.LogTap.onModLine = msg -> {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (mc.level == null || mc.player == null || !mc.isSameThread() || !msg.contains("Blaze: ")) {
                    return;
                }
                if (onGrazed && (msg.contains("has no margin - moving first") || msg.contains("for the plan of the room")
                        || msg.contains("Blaze: walking to "))) {
                    onGrazed = false;
                    sureMoves++;
                }
                if (msg.contains("Blaze: shot at") || msg.contains("walk ended - ")) {
                    if (onGrazed && msg.contains("Blaze: shot at")) {
                        shotGrazed++;
                    }
                    onGrazed = false;
                    clearStones(mc);
                    return;
                }
                if (msg.contains("Blaze: arrived on ") && grazed < 3) {
                    clearStones(mc);
                    graze(mc);
                }
            };
        }

        private void clearStones(net.minecraft.client.Minecraft mc) {
            for (BlockPos p : stones) {
                mc.level.setBlock(p, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            stones.clear();
        }

        private boolean[] shot() {
            Object r;
            try {
                r = ModUnderTest.staticCall(AUTO_BLAZE, "testShot", new Class<?>[]{}, new Object[]{});
            } catch (RuntimeException e) {
                r = null;
            }
            if (!(r instanceof boolean[] b)) {
                hookMissing = true;
                return null;
            }
            return b;
        }

        /** Tries each air block beside the line from his eye to the next blaze and keeps the first that leaves a shot with no margin. */
        private void graze(net.minecraft.client.Minecraft mc) {
            boolean[] before = shot();
            if (before == null || !before[1]) {
                return; // no shot with a margin from here anyway: nothing to take away
            }
            Object list = ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes");
            if (!(list instanceof List<?> l) || l.isEmpty()) {
                return;
            }
            Vec3 eye = mc.player.getEyePosition();
            BlockPos feet = mc.player.blockPosition();
            Set<BlockPos> near = new LinkedHashSet<>();
            for (Object o : l) {
                if (!(o instanceof net.minecraft.world.entity.Entity e)) {
                    continue;
                }
                Vec3 aim = e.getBoundingBox().getCenter().add(0, -1, 0);
                Vec3 dir = aim.subtract(eye).normalize();
                double len = Math.min(aim.distanceTo(eye) - 2.5, 12.0);
                for (double t = 1.5; t < len; t += 0.25) {
                    BlockPos c = BlockPos.containing(eye.add(dir.scale(t)));
                    for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                        near.add(c.relative(d));
                    }
                }
            }
            for (BlockPos c : near) {
                if (!mc.level.getBlockState(c).isAir() || c.distManhattan(feet) <= 2) {
                    continue;
                }
                mc.level.setBlock(c, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                boolean[] now = shot();
                if (now != null && now[0] && !now[1]) {
                    stones.add(c);
                    grazed++;
                    onGrazed = true;
                    SimPuzzleSpeedTests.say(name, "stone at " + c.toShortString() + " leaves the shot from "
                            + feet.toShortString() + " with no margin");
                    return;
                }
                mc.level.setBlock(c, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            SimPuzzleSpeedTests.say(name, "no stone beside the line from " + feet.toShortString() + " takes only the margin ("
                    + near.size() + " tried)");
        }

        @Override
        void line(int t, String l) {
            if (l.contains("[AutoPuzzles] Blaze: shot at") && l.contains(", with no margin")) {
                unsureShots++;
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
            if (hookMissing) {
                bad.add("AutoBlaze.testShot is missing from this jar: the mod has no margin rule");
            }
            if (grazed == 0) {
                bad.add("no shot was left without a margin - nothing was tested");
            } else if (sureMoves == 0) {
                bad.add("a shot was left with no margin " + grazed + " time(s) and Auto Blaze never moved first");
            }
            if (shotGrazed > 0) {
                bad.add(shotGrazed + " shot(s) taken from a spot the stone had left with no margin");
            }
            if (stillAlive > 0) {
                bad.add(stillAlive + " volley(s) called a miss on a blaze that was alive");
            }
            if (total > 0 && shots > total) {
                bad.add(shots + " shot(s) for " + total + " blaze(s): a volley missed");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String s = super.summary() + " | grazed " + grazed + ", moved first " + sureMoves + ", shots with no margin "
                    + unsureShots;
            SimPuzzleSpeedTests.say(name, s);
            return s;
        }
    }

    abstract static class SureBase extends SimPuzzleSpeedTests.BlazeSpeedBase {
        SureBase(String slug, String room) {
            super(slug, room);
        }

        @Override
        SolveExtra extra() {
            return new Sure();
        }
    }

    public static final class Higher extends SureBase {
        public Higher() {
            super("blazesure-higher-1206", "Higher Blaze");
        }

        @Override
        String scenarioName() {
            return "1206-sim-blazesure-higher";
        }
    }

    public static final class Lower extends SureBase {
        public Lower() {
            super("blazesure-lower-1206", "Lower Blaze");
        }

        @Override
        String scenarioName() {
            return "1206-sim-blazesure-lower";
        }
    }
}
