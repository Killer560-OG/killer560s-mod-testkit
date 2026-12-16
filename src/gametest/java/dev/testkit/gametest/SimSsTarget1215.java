package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import dev.testkit.compat.McCompat;
import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1215-sim-ss-target-fight} (autoss-overshoot-1215): the Dungeon Sim's F7 fight started at S1 with {@code /start s1}
 * while standing at Simon Says, Auto Start (3 clicks, 3 ticks) and Auto Solve (Rotate) on. The time Terminal Timers prints
 * on the "completed a device!" line runs from Goldor's line to that line. At a Timer Target the device allows (10.5 s) it
 * has to come out at the target, on the first restart and on the ones after it. At 8.1 s, under what the sim's reveals
 * allow, Auto Solve has to go flat out (turning to the next button at each click) and say the target was out of reach. Each run prints
 * where the time went.
 *
 * <p>{@code 1215-sim-ss-skip-cut} (ss-skip-lag-break-1215): the same fight with the reset reaching the device after its
 * first show began: that show is cut and the device shows round 1 of a new pattern. Runs 1-2: Auto Start 5 ticks apart
 * (the cut show's stale buttons come back before the reveal settles, and the old solver pressed the cut light into a
 * device that ignored it). Runs 3-4: the test presses start itself at 0, 6 and 10 ticks, as lag between the presses does
 * (the old solver pressed the cut light, into a device that ignored it or, once it took presses, broke in round 1; a third
 * press under 4 ticks after the second can meet the button still down and start nothing). The solver's diagnostic lines
 * are on, so a failed run can be read from its log. Auto Solve has to leave the cut
 * light alone: ten presses, no broken device. Under load the same happens to a run of the first case (the three presses
 * reach the server late); a cut costs about 1.4 s no plan can win back, so such a run is judged for the break only, and
 * at least one run at the reachable target has to be a landed skip judged on its time. No run, the first included, may
 * break the device.
 *
 * <p>{@code 1215-sim-ss-same-tick-order} (sslate-1215): two right presses that reach the sim in one server tick (a
 * stall between client and server) are judged in the order sent. The old device read them by cell number and broke when
 * the second step sat on a lower cell.
 *
 * <p>{@code 1215-sim-ss-start-retry} (sslate-1215): an Auto Start burst that leaves the device stopped (here two presses
 * 6 ticks apart: start, then a reset after the first show began; live, a third press lost to lag) is followed by a new
 * burst once no light has shown for a second, and the device is finished.
 */
final class SimSsTarget1215 {
    static final String NAME = "1215-sim-ss-target-fight";
    static final String CUT = "1215-sim-ss-skip-cut";
    static final String ORDER = "1215-sim-ss-same-tick-order";
    static final String RETRY = "1215-sim-ss-start-retry";
    private static final int[] CUT_TARGETS = {11_000, 11_000, 11_000, 11_000, 11_000};
    private static final net.minecraft.core.BlockPos START_BUTTON = new net.minecraft.core.BlockPos(110, 121, 91);
    private static final String B = "com.killer560.hub.bosssim.";
    private static final String SIM = B + "BossSim";
    private static final String FIGHT = B + "BossFight";
    private static final String DEVICES = B + "BossDevices";
    private static final String GOLDOR = "[BOSS] Goldor: Who dares trespass into my domain?";
    private static final int[] TARGETS = {10_500, 10_500, 10_500, 10_500, 8100, 8100};
    private static final int ALLOWED_MS = 200;
    private static final int EXTRA_RUNS = 4;
    // Of a 4-round skip's six hops inside a round.
    private static final int MIN_EARLY_TURNS = 4;

    // goldor line, loading screen down, device left IDLE (first start click), completion line
    private static final long[] at = new long[4];
    private static volatile boolean watching;
    private static boolean hooked;
    private static final String SS = "simonsays.SimonSaysFeature";
    private static final StringBuilder trace = new StringBuilder();
    private static int lastClicks;
    // The mod zeroes its count at completion.
    private static int peakClicks;
    private static boolean wasPreAim;
    private static int earlyTurns;

    private static long rel(String field) {
        return (Long) dev.testkit.gametest.mod.Mod.field(SS, field) - at[0];
    }

    private SimSsTarget1215() {
    }

    private static void hook() {
        if (hooked) return;
        hooked = true;
        net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.register((message, overlay) -> {
            if (!watching) return;
            String text = message.getString();
            if (text.contains(GOLDOR)) {
                at[0] = System.currentTimeMillis();
            } else if (text.contains(" completed a device! (") && at[0] != 0 && at[3] == 0) {
                at[3] = System.currentTimeMillis();
            }
        });
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!watching || at[0] == 0) return;
            if (at[1] == 0 && McCompat.screen(mc) == null) {
                at[1] = System.currentTimeMillis();
            }
            if (at[2] == 0 && !"IDLE".equals(call(DEVICES, "ssState")) && !"OFF".equals(call(DEVICES, "ssState"))) {
                at[2] = System.currentTimeMillis();
            }
            // The plan as it was after each booked click, all relative to Goldor's line.
            try {
                boolean preAim = false;
                try {
                    preAim = (Boolean) dev.testkit.gametest.mod.Mod.field(SS, "rotatePreAim");
                } catch (Throwable older) {
                    // a jar from before this job
                }
                if (preAim && !wasPreAim) earlyTurns++;
                wasPreAim = preAim;
                int clicks = (Integer) dev.testkit.gametest.mod.Mod.field(SS, "autoSolveClicksDoneThisAttempt");
                if (clicks != lastClicks) {
                    lastClicks = clicks;
                    peakClicks = Math.max(peakClicks, clicks);
                    if (clicks > 0) {
                        trace.append(" #").append(clicks).append("@").append(rel("lastAutoClickAtMs")).append("(next ")
                                .append(rel("autoSolveNextClickAtMs")).append(" dl ").append(rel("autoSolveDeadlineMs"))
                                .append(" ema ").append(dev.testkit.gametest.mod.Mod.field(SS, "autoApproachOverheadEmaMs"))
                                .append(")");
                    }
                }
            } catch (Throwable t) {
                if (trace.length() == 0) trace.append(" trace failed: ").append(t);
            }
        });
    }

    private static void start(ClientGameTestContext ctx) {
        java.util.Arrays.fill(at, 0L);
        trace.setLength(0);
        lastClicks = 0;
        peakClicks = 0;
        wasPreAim = false;
        earlyTurns = 0;
        watching = true;
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM, "command", new Class<?>[]{String.class, String.class},
                new Object[]{"s1", "floor7"}));
    }

    /** Shows the mod dropped as cut by the start button; -1 on a jar from before that. */
    private static int cuts() {
        try {
            return (Integer) call("com.killer560.hub.simonsays.SimonSaysFeature", "skipCutShows");
        } catch (Throwable older) {
            return -1;
        }
    }

    private static List<AutoCloseable> settings(ClientGameTestContext ctx, boolean auto) {
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            String cfg = "simonsays.SimonSaysConfig";
            String on = String.valueOf(auto);
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", on},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", on}, {"AutoStartEnabled", on},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", on},
                    {"AutoSolveFixedDelayMode", "false"}, {"DiagnosticLoggingEnabled", "true"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "ClickTimerVarianceMs", 0));
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "ClickTimerTargetMs", 11_000));
        });
        return undo;
    }

    private static void restore(ClientGameTestContext ctx, List<AutoCloseable> undo) {
        watching = false;
        ctx.runOnClient(mc -> {
            for (int i = undo.size() - 1; i >= 0; i--) {
                try {
                    undo.get(i).close();
                } catch (Exception e) {
                    System.out.println("[1215] restore failed: " + e);
                }
            }
        });
    }

    private static void fight(ClientGameTestContext ctx, boolean stand) {
        start(ctx);
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        if (!until(ctx, "the S1 fight running", mc -> !(Boolean) call(SIM, "isBuilding")
                && (Boolean) call(FIGHT, "running") && at[0] != 0, 2400)) {
            throw new AssertionError("the fight never started");
        }
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 600);
        if (stand) {
            SimBossTests.tp(ctx, 107.92, 120.0, 93.89, -90f, 0f);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<int[]> sequence() {
        return (List<int[]>) call(DEVICES, "ssSequence");
    }

    private static net.minecraft.core.BlockPos button(int[] step) {
        return new net.minecraft.core.BlockPos(110, step[1], step[2]);
    }

    static void order(ClientGameTestContext ctx, List<String> f) {
        hook();
        List<AutoCloseable> undo = settings(ctx, false);
        try {
            fight(ctx, true);
            boolean tested = false;
            for (int attempt = 0; attempt < 12 && !tested; attempt++) {
                long mark = LogTap.mark();
                SimBossTests.useBlock(ctx, START_BUTTON, net.minecraft.core.Direction.WEST);
                if (!until(ctx, "round 1 taking presses", mc -> (Boolean) call(DEVICES, "ssInput"), 80)) {
                    f.add("attempt " + attempt + ": round 1 never took presses (" + call(DEVICES, "ssState") + ")");
                    break;
                }
                SimBossTests.useBlock(ctx, button(sequence().get(0)), net.minecraft.core.Direction.WEST);
                if (!until(ctx, "round 2 taking presses", mc -> sequence().size() == 2 && (Boolean) call(DEVICES, "ssInput"), 200)) {
                    f.add("attempt " + attempt + ": round 2 never took presses (" + call(DEVICES, "ssState") + ")");
                    break;
                }
                List<int[]> seq = sequence();
                int c0 = (seq.get(0)[1] - 120) * 4 + seq.get(0)[2] - 92, c1 = (seq.get(1)[1] - 120) * 4 + seq.get(1)[2] - 92;
                if (c1 < c0) {
                    tested = true;
                    ctx.runOnClient(mc -> {
                        for (int[] step : seq) {
                            net.minecraft.core.BlockPos pos = button(step);
                            mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                                    new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(pos)
                                            .add(-0.5, 0, 0), net.minecraft.core.Direction.WEST, pos, false));
                        }
                    });
                    boolean round3 = until(ctx, "round 3 shown", mc -> sequence().size() == 3, 100);
                    println(ORDER, "attempt " + attempt + ": steps on cells " + c0 + " then " + c1
                            + " sent in one tick, round 3 shown " + round3 + ", state " + call(DEVICES, "ssState"));
                    expect(f, "both presses of round 2 sent in one tick (cells " + c0 + ", " + c1 + ") were taken in the order sent:"
                            + " round 3 shown", round3, true);
                    expect(f, "the device was not broken by them",
                            LogTap.since(mark).stream().anyMatch(l -> l.contains("Simon Says broken")), false);
                } else {
                    // Second step on a higher cell: cell order and sent order agree, so reset and draw again.
                    SimBossTests.useBlock(ctx, START_BUTTON, net.minecraft.core.Direction.WEST);
                    ctx.waitTicks(30);
                }
            }
            expect(f, "a pattern whose second step sits on a lower cell came up and was pressed", tested, true);
        } finally {
            restore(ctx, undo);
        }
    }

    static void retry(ClientGameTestContext ctx, List<String> f) {
        hook();
        List<AutoCloseable> undo = settings(ctx, true);
        String cfg = "simonsays.SimonSaysConfig";
        try {
            // Run 0 gets him to the device; runs 1-2 are judged.
            for (int run = 0; run < 3; run++) {
                boolean judged = run > 0;
                ctx.runOnClient(mc -> {
                    undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClicks", judged ? 2 : 3));
                    undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClickDelayTicks", judged ? 6 : 3));
                });
                long mark = LogTap.mark();
                fight(ctx, run == 0);
                if (!judged) {
                    until(ctx, "run 0 over", mc -> at[3] != 0, 400);
                    watching = false;
                    continue;
                }
                boolean shown = until(ctx, "the first show", mc -> at[2] != 0, 600);
                boolean stopped = shown && until(ctx, "the second press stopping the device",
                        mc -> "IDLE".equals(call(DEVICES, "ssState")), 60);
                expect(f, "run " + run + ": the two-press burst left the device stopped after its first show", stopped, true);
                // The burst ends on the tick after its last press; raising the count before that adds a third press to it.
                boolean burstOver = until(ctx, "the two-press burst over",
                        mc -> !(Boolean) dev.testkit.gametest.mod.Mod.field(SS, "autoStartRunning"), 40);
                expect(f, "run " + run + ": the two-press burst ended", burstOver, true);
                ctx.runOnClient(mc -> {
                    undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClicks", 3));
                    undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClickDelayTicks", 3));
                });
                boolean done = until(ctx, "Auto Start pressing again and Auto Solve finishing the device", mc -> at[3] != 0, 1200);
                watching = false;
                ctx.waitTicks(5);
                long again = LogTap.since(mark).stream().filter(l -> l.contains("[SimonSays] Auto Start again")).count();
                println(RETRY, "run " + run + ": stopped " + stopped + ", 'Auto Start again' lines " + again + ", finished " + done
                        + (done ? " in " + (at[3] - at[0]) + " ms" : " (" + call(DEVICES, "ssState") + ")"));
                expect(f, "run " + run + ": Auto Start pressed again after no light showed", again >= 1, true);
                expect(f, "run " + run + ": the device was finished", done, true);
                expect(f, "run " + run + ": the sim's device was never broken by a wrong press",
                        LogTap.since(mark).stream().anyMatch(l -> l.contains("Simon Says broken")), false);
                ctx.waitTicks(40);
            }
        } finally {
            restore(ctx, undo);
        }
    }

    static void run(String name, ClientGameTestContext ctx, List<String> f) {
        boolean cutCase = CUT.equals(name);
        final int[] TARGETS = cutCase ? CUT_TARGETS : SimSsTarget1215.TARGETS;
        hook();
        List<AutoCloseable> undo = new ArrayList<>();
        ctx.runOnClient(mc -> {
            String cfg = "simonsays.SimonSaysConfig";
            for (String[] s : new String[][]{{"SolverEnabled", "true"}, {"Enabled", "true"}, {"AutoSimonSaysEnabled", "true"},
                    {"AutoSolveRotate", "true"}, {"AutoSolveEnabled", "true"}, {"AutoStartEnabled", "true"},
                    {"AutoRestartEnabled", "false"}, {"TriggerBotEnabled", "false"}, {"PreventMisclicksEnabled", "true"},
                    {"AutoSolveFixedDelayMode", "false"}, {"DiagnosticLoggingEnabled", "true"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "ClickTimerVarianceMs", 0));
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClicks", 3));
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClickDelayTicks", cutCase ? 5 : 3));
        });
        try {
            int timed = 0;
            // A skip lands only when no lag falls between the start presses; under load none of the planned runs may land,
            // so up to EXTRA_RUNS more runs at the reachable target are added until one does.
            List<Integer> plan = new ArrayList<>();
            for (int t : TARGETS) plan.add(t);
            // Run 0 gets him to the device (the start teleports to S1's spawn); the judged runs restart from there, as he did.
            for (int run = 0; run < plan.size(); run++) {
                int target = plan.get(run);
                ctx.runOnClient(mc -> undo.add(dev.testkit.gametest.mod.Mod.with("simonsays.SimonSaysConfig",
                        "ClickTimerTargetMs", target)));
                boolean manual = cutCase && run >= 3;
                ctx.runOnClient(mc -> undo.add(dev.testkit.gametest.mod.Mod.with("simonsays.SimonSaysConfig",
                        "AutoStartEnabled", !manual)));
                long mark = LogTap.mark();
                int cuts0 = cuts();
                start(ctx);
                ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
                if (!until(ctx, "the S1 fight running", mc -> !(Boolean) call(SIM, "isBuilding")
                        && (Boolean) call(FIGHT, "running") && at[0] != 0, 2400)) {
                    throw new AssertionError("run " + run + ": the fight never started");
                }
                if (run == 0) {
                    ctx.waitFor(mc -> McCompat.screen(mc) == null, 600);
                    SimBossTests.tp(ctx, 107.92, 120.0, 93.89, -90f, 0f);
                }
                if (manual) {
                    ctx.waitFor(mc -> McCompat.screen(mc) == null, 600);
                    ctx.waitTicks(10);
                    for (int gap : new int[]{6, 4, 0}) {
                        SimBossTests.useBlock(ctx, START_BUTTON, net.minecraft.core.Direction.WEST);
                        ctx.waitTicks(gap);
                    }
                }
                // Run 0 may sit unstarted (Goldor's line came before he reached the device); the restarts are what is judged.
                boolean done = until(ctx, "Auto SS finishing the device", mc -> at[3] != 0, run == 0 ? 400 : 1200);
                watching = false;
                expect(f, "run " + run + ": the sim's device was never broken by a wrong press",
                        LogTap.since(mark).stream().anyMatch(l -> l.contains("Simon Says broken")), false);
                if (run == 0 && !done) {
                    println(name, "run 0: the device was not finished (Auto Start armed before he stood at it); restarting");
                    continue;
                }
                expect(f, "run " + run + ": Auto Start and Auto Solve finished Simon Says", done, true);
                if (!done) {
                    break;
                }
                ctx.waitTicks(5); // the mod's own completion lines
                long took = at[3] - at[0];
                String mod = LogTap.since(mark).stream().filter(l -> l.contains("Whole device completed")).findFirst().orElse("-");
                println(name, "run " + run + ": Goldor line to completion line " + took + " ms at Timer Target " + target
                        + " (loading screen down +" + (at[1] - at[0]) + " ms, first start click +" + (at[2] - at[0])
                        + " ms) | " + mod);
                println(name, "run " + run + " plan:" + trace + " | early turns " + earlyTurns);
                boolean said = LogTap.since(mark).stream().anyMatch(l -> l.contains("was out of reach"));
                int cut = cuts() - cuts0;
                if (run > 0 && cutCase) {
                    expect(f, "run " + run + ": the device ran from round 1 (4 rounds put in)",
                            mod.contains("transitions 1->2"), true);
                    expect(f, "run " + run + ": first shows the mod dropped as cut by the start button", cut, 1);
                    expect(f, "run " + run + ": grid presses Auto Solve sent (1+2+3+4, none on the cut light)", peakClicks, 10);
                }
                if (run > 0 && (cut > 0 || cutCase)) {
                    // 4 rounds from round 1, about 1.4 s more than a landed skip: judged for the break only.
                    println(name, "run " + run + ": the skip did not land (cut show), " + took + " ms is not judged");
                } else if (run > 0 && target > 9000) {
                    timed++;
                    expect(f, "run " + run + ": the announced time " + took + " ms is within " + ALLOWED_MS + " ms of the "
                            + target + " ms Timer Target", Math.abs(took - target) <= ALLOWED_MS, true);
                    expect(f, "run " + run + ": no 'out of reach' line at a target it met", said, false);
                } else if (run > 0) {
                    expect(f, "run " + run + ": flat out at " + target + " ms, the turn to the next button began at the click "
                            + earlyTurns + " time(s), want " + MIN_EARLY_TURNS + "+", earlyTurns >= MIN_EARLY_TURNS, true);
                    expect(f, "run " + run + ": it said the Timer Target was out of reach", said, true);
                }
                if (run > 0) {
                    expect(f, "run " + run + ": no 'Device BROKE'",
                            LogTap.since(mark).stream().anyMatch(l -> l.contains("Device BROKE")), false);
                }
                ctx.waitTicks(40);
                if (run == plan.size() - 1 && !cutCase) {
                    if (timed == 0 && plan.size() < TARGETS.length + EXTRA_RUNS) {
                        plan.add(TARGETS[1]);
                        println(name, "no landed skip yet; one more run at " + TARGETS[1] + " ms");
                    } else {
                        expect(f, "landed skips judged on their time at the reachable target, at least 1", timed >= 1, true);
                    }
                }
            }
        } finally {
            watching = false;
            ctx.runOnClient(mc -> {
                for (int i = undo.size() - 1; i >= 0; i--) {
                    try {
                        undo.get(i).close();
                    } catch (Exception e) {
                        System.out.println("[1215] restore failed: " + e);
                    }
                }
            });
        }
    }
}
