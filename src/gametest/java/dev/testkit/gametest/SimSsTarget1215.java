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
 * <p>{@code 1215-sim-ss-skip-cut} (ss-skip-lag-break-1215): the same fight with the start presses 5 ticks apart, so the
 * reset reaches the device after its first show began: that show is cut and the device shows round 1 of a new pattern.
 * Auto Solve has to leave the cut light alone (no broken device) and still land on the Timer Target. Under load the same
 * happens to a run of the first case (the three presses reach the server late), which is then judged as a cut run.
 */
final class SimSsTarget1215 {
    static final String NAME = "1215-sim-ss-target-fight";
    static final String CUT = "1215-sim-ss-skip-cut";
    private static final int[] CUT_TARGETS = {12_000, 12_000, 12_000, 12_000};
    private static final String B = "com.killer560.hub.bosssim.";
    private static final String SIM = B + "BossSim";
    private static final String FIGHT = B + "BossFight";
    private static final String DEVICES = B + "BossDevices";
    private static final String GOLDOR = "[BOSS] Goldor: Who dares trespass into my domain?";
    private static final int[] TARGETS = {10_500, 10_500, 10_500, 10_500, 8100, 8100};
    private static final int ALLOWED_MS = 200;
    // Of a 4-round skip's six hops inside a round.
    private static final int MIN_EARLY_TURNS = 4;

    // goldor line, loading screen down, device left IDLE (first start click), completion line
    private static final long[] at = new long[4];
    private static volatile boolean watching;
    private static boolean hooked;
    private static final String SS = "simonsays.SimonSaysFeature";
    private static final StringBuilder trace = new StringBuilder();
    private static int lastClicks;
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
                    {"AutoSolveFixedDelayMode", "false"}}) {
                undo.add(dev.testkit.gametest.mod.Mod.with(cfg, s[0], Boolean.parseBoolean(s[1])));
            }
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "ClickTimerVarianceMs", 0));
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClicks", 3));
            undo.add(dev.testkit.gametest.mod.Mod.with(cfg, "AutoStartClickDelayTicks", cutCase ? 5 : 3));
        });
        try {
            // Run 0 gets him to the device (the start teleports to S1's spawn); the judged runs restart from there, as he did.
            for (int run = 0; run < TARGETS.length; run++) {
                int target = TARGETS[run];
                ctx.runOnClient(mc -> undo.add(dev.testkit.gametest.mod.Mod.with("simonsays.SimonSaysConfig",
                        "ClickTimerTargetMs", target)));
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
                // Run 0 may sit unstarted (Goldor's line came before he reached the device); the restarts are what is judged.
                boolean done = until(ctx, "Auto SS finishing the device", mc -> at[3] != 0, run == 0 ? 400 : 1200);
                watching = false;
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
                if (run > 0) {
                    expect(f, "run " + run + ": the sim's device was never broken by a wrong press",
                            LogTap.since(mark).stream().anyMatch(l -> l.contains("Simon Says broken")), false);
                }
                if (run > 0 && cutCase) {
                    expect(f, "run " + run + ": the device ran from round 1 (4 rounds put in)",
                            mod.contains("transitions 1->2"), true);
                    expect(f, "run " + run + ": first shows the mod dropped as cut by the start button", cut, 1);
                }
                if (run > 0 && cut > 0 && !cutCase) {
                    // The presses reached the server late (load): 4 rounds from round 1, about 1.4 s more than a landed skip.
                    println(name, "run " + run + ": the skip did not land (cut show), judged as a cut run");
                    expect(f, "run " + run + ": the announced time " + took + " ms is no more than " + ALLOWED_MS + " ms over the "
                            + target + " ms Timer Target, or it said out of reach", took <= target + ALLOWED_MS || said, true);
                } else if (run > 0 && target > 9000) {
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
