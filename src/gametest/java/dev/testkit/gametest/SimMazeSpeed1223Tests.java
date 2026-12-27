package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Auto Teleport Maze against the clock (mod puzzlespeed-maze-1223, cheat build), in the sim's maze with Hypixel's landing
 * spots, pad clock and chest, 40 ms before his client hears the server. {@code -PsolveRepeat=6} plays 300, 500 and 100 speed,
 * each with step height 0.6 (odd runs) and 1.0; every run draws a new maze.
 * <ul>
 *   <li>{@code 1223-maze-speed}: a movement key is down in every landing's own tick; in the last cell the chest is clicked
 *       within {@link #CLICK_MAX} ticks of the landing, he is in the end pad's block within {@link #PAD_MAX} ticks of the
 *       chest's answer and never before it, he is sent out within {@link #OUT_MAX} ticks of the landing, and the auto walks on
 *       (or is done) in that tick; at 100 speed the way into reach and onto the pad alone takes longer. Fails on a jar from
 *       before that branch.</li>
 *   <li>{@code 1223-maze-slowpad}: only the third click on the chest is answered and the pad ignores its first check: he waits
 *       right beside the pad's block without entering it, then stands in it, steps off and on once and is sent out.</li>
 * </ul>
 */
public final class SimMazeSpeed1223Tests {

    private SimMazeSpeed1223Tests() {
    }

    private static final String SIM = "roomsim.puzzles.SimTeleportMazePuzzle";
    private static final String SOLVER = "puzzlesolvers.TeleportMazeSolverFeature";
    private static final String MAZE = "autopuzzles.AutoTeleportMaze";
    private static final int END = 28;
    private static final int PING_MS = 40;
    private static final int[] SPEEDS = {300, 300, 500, 500, 100, 100};
    static final int CLICK_MAX = 2;
    static final int PAD_MAX = 3;
    static final int OUT_MAX = 12;
    /** At 100 speed: ticks from the landing to the click, and to being sent out. */
    static final int SLOW_CLICK_MAX = 8;
    static final int SLOW_OUT_MAX = 20;

    private static boolean hooked;
    private static volatile Watch active;

    private abstract static class MazeBase extends SimPuzzleSolveTests.Base {
        private final String scenario;

        MazeBase(String slug) {
            super(SimMazeStuck1202Tests.maze(slug + "-1223", SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD));
            scenario = "1223-maze-" + slug;
        }

        @Override
        String scenarioName() {
            return scenario;
        }

        @Override
        int simSpeed() {
            return SPEEDS[(runNo - 1) % SPEEDS.length];
        }
    }

    public static final class Speed extends MazeBase {
        public Speed() {
            super("speed");
        }

        @Override
        SolveExtra extra() {
            return new Watch(runNo);
        }
    }

    public static final class SlowPad extends MazeBase {
        public SlowPad() {
            super("slowpad");
        }

        @Override
        SolveExtra extra() {
            return new SlowPadWatch(runNo);
        }
    }

    /** One row a client tick, read on START_CLIENT_TICK after the mod's own handlers, so a row shows what the auto did in it. */
    static class Watch extends SolveExtra {
        final double step;
        final int speed;
        private int n;
        private int seq;
        private int landAt = -1;
        private int windows;
        private Vec3 last;
        private int landings;
        private int keyless;
        private final List<Integer> hops = new ArrayList<>();
        private boolean leftPad;
        int endAt = -1;
        int clickAt = -1;
        int answerAt = -1;
        int padAt = -1;
        int offAt = -1;
        int outAt = -1;
        int doneAt = -1;
        boolean early;
        /** Farthest from the end pad's block while the chest had not answered, from 8 ticks after the first click. */
        double farWait;
        private final StringBuilder rows = new StringBuilder();

        Watch(int runNo) {
            step = runNo % 2 == 1 ? 0.6 : 1.0;
            speed = SPEEDS[(runNo - 1) % SPEEDS.length];
        }

        @Override
        boolean keepsWindows() {
            return true; // the auto closes the window its own click opened
        }

        @Override
        boolean endsWhenSatisfied() {
            return true;
        }

        @Override
        boolean satisfied() {
            return doneAt >= 0 && n > doneAt + 5;
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> server.getPlayerList().getPlayer(uuid).getAttribute(Attributes.STEP_HEIGHT).setBaseValue(step));
            });
            ctx.waitTicks(10);
            double has = ctx.computeOnClient(mc -> mc.player.getAttributeValue(Attributes.STEP_HEIGHT));
            if (Math.abs(has - step) > 1e-6) {
                throw new AssertionError("setup: step height " + has + " for " + step);
            }
            if (!hooked) {
                hooked = true;
                ClientTickEvents.START_CLIENT_TICK.register(mc -> {
                    Watch w = active;
                    if (w != null && mc.player != null && mc.level != null) {
                        w.row(mc);
                    }
                });
            }
            ctx.runOnClient(mc -> {
                Latency.install(PING_MS);
                seq = teleports();
                last = mc.player.position();
                active = this;
            });
        }

        private static int teleports() {
            return (Integer) Mod.staticCall(SOLVER, "getTeleportSeq");
        }

        private static int windowCount() {
            return (Integer) Mod.staticCall("util.ChestWindows", "count");
        }

        private void row(Minecraft mc) {
            n++;
            Vec3 at = mc.player.position();
            boolean keys = mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown()
                    || mc.options.keyRight.isDown();
            BlockPos[] pads = (BlockPos[]) Mod.field(SIM, "boundPads");
            BlockPos end = pads.length > END ? pads[END] : null;
            int s = teleports();
            if (s != seq) {
                seq = s;
                if (landAt >= 0) {
                    hops.add(n - landAt);
                }
                landAt = n;
                if (end != null && at.distanceTo(Vec3.atBottomCenterOf(end)) < 3.0) {
                    endAt = n;
                    windows = windowCount();
                } else {
                    landings++;
                    keyless += keys ? 0 : 1;
                }
            }
            if (endAt >= 0 && outAt < 0) {
                cell(mc, at, end);
            }
            if (outAt >= 0 && doneAt < 0 && (keys || (Boolean) Mod.field(MAZE, "mazeFinished"))) {
                doneAt = n;
            }
            last = at;
        }

        private void cell(Minecraft mc, Vec3 at, BlockPos end) {
            if (n > endAt && at.distanceTo(last) > 3.0) {
                outAt = n;
                return;
            }
            boolean inPad = mc.player.blockPosition().equals(end);
            leftPad |= !inPad;
            if (clickAt < 0 && (Integer) Mod.field(MAZE, "chestClicks") > 0) {
                clickAt = n;
            }
            if (answerAt < 0 && windowCount() > windows) {
                answerAt = n;
            }
            double off = Math.hypot(Math.max(Math.abs(at.x - end.getX() - 0.5) - 0.5, 0.0),
                    Math.max(Math.abs(at.z - end.getZ() - 0.5) - 0.5, 0.0));
            if (answerAt < 0) {
                early |= leftPad && inPad;
                if (clickAt >= 0 && n >= clickAt + 8) {
                    farWait = Math.max(farWait, off);
                }
            } else if (padAt < 0) {
                padAt = inPad ? n : -1;
            } else if (offAt < 0 && !inPad) {
                offAt = n;
            }
            if (rows.length() < 1500) {
                rows.append(String.format(Locale.ROOT, " %d:%.2f%s%s", n - endAt, off, inPad ? "P" : "", answerAt >= 0 ? "a" : ""));
            }
        }

        private int after(int from, int to) {
            return from < 0 || to < 0 ? -1 : to - from;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            ctx.runOnClient(mc -> {
                active = null;
                Latency.remove();
            });
            if (landings == 0 || endAt < 0) {
                return "he never reached the last cell (" + landings + " landing(s)) - nothing was measured";
            }
            if (clickAt < 0 || answerAt < 0) {
                return "the chest was not clicked and answered: click " + after(endAt, clickAt) + ", answer " + after(endAt, answerAt);
            }
            if (early) {
                return "he was in the end pad's block before the chest had answered";
            }
            if (padAt < 0 || outAt < 0 || doneAt < 0) {
                return "he was not sent out and walked on: on the pad " + after(endAt, padAt) + ", out " + after(endAt, outAt)
                        + ", on from there " + after(outAt, doneAt);
            }
            return judge();
        }

        String judge() {
            List<String> bad = new ArrayList<>();
            int clickMax = speed == 100 ? SLOW_CLICK_MAX : CLICK_MAX;
            int outMax = speed == 100 ? SLOW_OUT_MAX : OUT_MAX;
            if (keyless > 0) {
                bad.add(keyless + " of " + landings + " landings had no movement key down in their own tick");
            }
            if (after(endAt, clickAt) > clickMax) {
                bad.add("the chest was clicked " + after(endAt, clickAt) + " ticks after the last landing (limit " + clickMax + ")");
            }
            if (after(answerAt, padAt) > PAD_MAX) {
                bad.add("on the end pad " + after(answerAt, padAt) + " ticks after the chest's answer (limit " + PAD_MAX + ")");
            }
            if (after(endAt, outAt) > outMax) {
                bad.add("sent out " + after(endAt, outAt) + " ticks after the last landing (limit " + outMax + ")");
            }
            if (doneAt != outAt) {
                bad.add("walked on " + after(outAt, doneAt) + " tick(s) after he was sent out");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String l = String.format(Locale.ROOT, "MAZE step %.1f: %d landings, %d without a key in their own tick, hops %s; last "
                            + "cell: click %d, answer %d, on the pad %d, off it %d, sent out %d, on from there +%d; farthest wait %.2f",
                    step, landings, keyless, hops, after(endAt, clickAt), after(endAt, answerAt), after(endAt, padAt),
                    after(endAt, offAt), after(endAt, outAt), after(outAt, doneAt), farWait);
            System.out.println("[" + name + "] " + l);
            System.out.println("[" + name + "] last cell, tick:blocks from the pad's block (P in it, a answered):" + rows);
            return l;
        }
    }

    static final class SlowPadWatch extends Watch {
        SlowPadWatch(int runNo) {
            super(runNo);
        }

        private static void knobs(int refuse, int ignore) {
            Mod.setField(SIM, "chestRefuse", refuse);
            Mod.setField(SIM, "endPadIgnore", ignore);
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            knobs(2, 1);
            super.beforeAutoOn(ctx);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int refused = 2 - (Integer) Mod.field(SIM, "chestRefuse");
            int ignored = 1 - (Integer) Mod.field(SIM, "endPadIgnore");
            knobs(0, 0);
            String v = super.verdict(ctx, solvedAt);
            return v != null ? v : refused == 2 && ignored == 1 ? null : "the case did not play its part: " + refused
                    + " click(s) refused, " + ignored + " pad check(s) ignored";
        }

        @Override
        String judge() {
            if (farWait > (speed == 500 ? 1.1 : 0.8)) { // one push is a block and more at 500 speed
                return String.format(Locale.ROOT, "he waited up to %.2f blocks away from the end pad", farWait);
            }
            if (offAt < 0 || offAt - padAt < 20) {
                return "he did not stand on the pad: stepped on at " + (padAt - endAt) + ", off at " + (offAt - endAt);
            }
            return outAt - answerAt <= 60 && doneAt == outAt ? null : "sent out " + (outAt - answerAt)
                    + " ticks after the chest's answer (limit 60), on from there +" + (doneAt - outAt);
        }
    }
}
