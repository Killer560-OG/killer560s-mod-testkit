package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Auto Creeper Beams, Melee, against the clock (mod puzzlespeed-beams-1223, cheat build). His Hypixel run of 2026-12-23
 * 11:35 AM: rotation 270, his five lit pairs, a teleport that sets him down on room-relative 15, 68, 5 from outside with the
 * auto already on, and 40 ms before his client hears the server. Odd runs of {@code -PsolveRepeat=N} have step height 0.6,
 * even ones 1.0.
 * <ul>
 *   <li>{@code 1223-beams-melee-speed}: ticks from that landing to the first etherwarp ({@link #FIRST_MAX}) and to the last
 *       hit ({@link #LAST_MAX}; his run took 62), and every hit that follows a warp on its landing tick ({@link #LANDING_HITS}:
 *       one of the eight goes from the stand of the one before). Fails on a jar from before that branch.</li>
 *   <li>{@code 1223-beams-melee-miss}: one hit gets no answer (sim knob {@code SimCreeperPuzzle.setTestDropNext}): the first
 *       one, sent on its landing tick, in odd runs, the joining hit of the second pair in even ones. The room is still solved
 *       with no wrong pair hit, and once a landing-tick hit went unanswered no later hit goes on its landing tick.</li>
 * </ul>
 */
public final class SimBeamsSpeed1223Tests {

    private SimBeamsSpeed1223Tests() {
    }

    private static final String PUZZLE = "roomsim.puzzles.SimCreeperPuzzle";
    private static final String BEAMS = "autopuzzles.AutoBeams";
    /** His five lit pairs, room-relative. */
    private static final int[][][] HIS_LIT = {
            {{15, 74, 15}, {15, 84, 13}}, {{15, 78, 3}, {15, 76, 27}}, {{27, 78, 14}, {2, 75, 16}},
            {{26, 78, 12}, {3, 76, 18}}, {{9, 81, 20}, {26, 70, 7}}};
    private static final int PING_MS = 40;
    /** The watch tick he is teleported into the room on. */
    private static final int IN = 3;
    static final int FIRST_MAX = 3;
    static final int LAST_MAX = 52;
    static final int LANDING_HITS = 7;

    public static final class Speed extends SimBeamsMeleeTests.MeleeBase {
        public Speed() {
            super("speed");
        }

        @Override
        String scenarioName() {
            return "1223-beams-melee-speed";
        }

        @Override
        int rotation() {
            return 270;
        }

        @Override
        SolveExtra extra() {
            return new SpeedWatch(runNo);
        }
    }

    public static final class Miss extends SimBeamsMeleeTests.MeleeBase {
        public Miss() {
            super("miss");
        }

        @Override
        String scenarioName() {
            return "1223-beams-melee-miss";
        }

        @Override
        int rotation() {
            return 270;
        }

        @Override
        SolveExtra extra() {
            return new MissWatch(runNo);
        }
    }

    static class SpeedWatch extends SimBeamsMeleeTests.MeleeWatch {
        final double step;
        private double[] start;
        private int arrived = -1;
        private int firstWarp = -1;
        private boolean wrong;
        private final List<Integer> hitAt = new ArrayList<>();
        int landingHits;

        SpeedWatch(int runNo) {
            step = runNo % 2 == 1 ? 0.6 : 1.0;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            start = ctx.computeOnClient(mc -> feet(mc, 15, 69, 5));
            double[] out = ctx.computeOnClient(mc -> feet(mc, 15, 69, -6));
            String done = SimBeamsMeleeTests.keepLit(ctx, HIS_LIT, (level, sp) -> {
                sp.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(step);
                BlockPos under = BlockPos.containing(out[0], out[1] - 1, out[2]);
                for (BlockPos p : BlockPos.betweenClosed(under.offset(-1, 0, -1), under.offset(1, 0, 1))) {
                    level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
                }
                sp.teleportTo(out[0], out[1], out[2]);
            });
            ctx.waitTicks(20);
            String room = ctx.computeOnClient(mc -> {
                Object e = Mod.staticCall("livemap.LiveMapFeature", "currentRoomEntry");
                return e == null ? "none" : String.valueOf(Mod.field(e, "name"));
            });
            double has = ctx.computeOnClient(mc -> mc.player.getAttributeValue(Attributes.STEP_HEIGHT));
            say("setup " + done + "; waiting outside in room '" + room + "', step height " + has);
            if (!done.startsWith("ok") || "Creeper Beams".equals(room) || Math.abs(has - step) > 1e-6) {
                throw new AssertionError("setup: " + done + ", room outside '" + room + "', step height " + has + " for " + step);
            }
            ctx.runOnClient(mc -> {
                Latency.install(PING_MS);
                if (hasField("landingHitMissed")) { // kept for the session: what an earlier run learned must not decide this one
                    Mod.setField(BEAMS, "landingHitMissed", false);
                    Mod.setField(BEAMS, "landingHitWorks", false);
                }
            });
            super.beforeAutoOn(ctx);
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (t == IN) {
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    var uuid = mc.player.getUUID();
                    server.execute(() -> server.getPlayerList().getPlayer(uuid).teleportTo(start[0], start[1], start[2]));
                });
            }
            long before = seen;
            int hits0 = hits.size();
            super.tick(ctx, t, solvedAt, container);
            if (arrived < 0 && ctx.computeOnClient(mc -> mc.player.distanceToSqr(start[0], start[1], start[2]) < 1.0)) {
                arrived = t;
            }
            if (firstWarp < 0 && warps > 0) {
                firstWarp = t;
            }
            for (int k = hits0; k < hits.size(); k++) {
                hitAt.add(t);
            }
            wrong |= ctx.computeOnClient(mc -> !((List<?>) Mod.field(PUZZLE, "wrongBeams")).isEmpty());
            if (seen > before) {
                for (String l : LogTap.since(before)) {
                    line(l);
                }
            }
        }

        void line(String l) {
            if (l.contains("Beams (melee): hit ") && l.contains(" on its landing tick")) {
                landingHits++;
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            ctx.runOnClient(mc -> Latency.remove());
            String v = super.verdict(ctx, solvedAt);
            if (v != null) {
                return v;
            }
            if (arrived < 0) {
                return "he never arrived on the start spot";
            }
            return wrong ? "a wrong pair was hit" : judge();
        }

        String judge() {
            int first = firstWarp - arrived;
            int last = last();
            if (first > FIRST_MAX || last > LAST_MAX || landingHits < LANDING_HITS) {
                return "first etherwarp " + first + " tick(s) after the landing (limit " + FIRST_MAX + "), last hit " + last
                        + " (limit " + LAST_MAX + "), " + landingHits + " hit(s) on their landing tick (want " + LANDING_HITS + ")";
            }
            return null;
        }

        private int last() {
            return hitAt.isEmpty() || arrived < 0 ? -1 : hitAt.get(hitAt.size() - 1) - arrived;
        }

        void say(String l) {
            SimBeamsMeleeTests.say(name, l);
        }

        @Override
        String summary() {
            List<Integer> from = new ArrayList<>();
            for (int h : hitAt) {
                from.add(h - arrived);
            }
            String l = super.summary() + String.format(Locale.ROOT, "; SPEED step %.1f, landing -> first etherwarp %d tick(s), "
                    + "-> last hit %d, hits at %s, %d on their landing tick", step, firstWarp - arrived, last(), from, landingHits);
            say(l);
            return l;
        }
    }

    static final class MissWatch extends SpeedWatch {
        private int dropped;
        private boolean learned;
        private int landingAfter;

        MissWatch(int runNo) {
            super(runNo);
        }

        private boolean onLanding() {
            return step < 1.0;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            super.beforeAutoOn(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(Mod.ROOT + PUZZLE, "setTestDropNext",
                    new Class<?>[]{int.class, int.class}, new Object[]{onLanding() ? 0 : 3, 1}));
        }

        @Override
        void line(String l) {
            int had = landingHits;
            super.line(l);
            if (learned) {
                landingAfter += landingHits - had;
            }
            dropped += l.contains("Sim creeper beams: the hit on ") && l.contains("dropped (test knob") ? 1 : 0;
            learned |= l.contains("a hit on its landing tick went unanswered");
        }

        @Override
        String judge() {
            say("MISS dropped " + dropped + ", retried " + retries + ", landing-tick hits " + landingHits + ", given up " + learned
                    + ", after that " + landingAfter);
            if (dropped != 1 || retries < 1) {
                return "the dropped hit was not played: " + dropped + " dropped, " + retries + " retried";
            }
            if (learned != onLanding() || landingAfter > 0) {
                return "landing-tick hits given up: " + learned + " (want " + onLanding() + "), " + landingAfter + " went after that";
            }
            return null;
        }
    }

    private static double[] feet(Minecraft mc, int x, int y, int z) {
        BlockPos p = SimPuzzleSolveTests.rel(mc, x, y, z);
        return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
    }

    private static boolean hasField(String f) {
        try {
            Mod.cls(BEAMS).getDeclaredField(f);
            return true;
        } catch (NoSuchFieldException e) {
            return false;
        }
    }
}
