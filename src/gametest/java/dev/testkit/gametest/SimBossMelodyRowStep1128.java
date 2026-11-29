package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.List;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1128-boss-melody-row-at-step} (melody-edge-skip-1128, killer560 2026-11-28: "why did it not get every single
 * melody term they were all 1 and it should have insta done all 3 for the edge skip?" and "if it is ever on edge then it
 * should click all 3 such that it would get all 3"). Hypixel makes the next row active at the click that finished a row
 * and shows it only at the pane's next step; a click on the next row's button in the same pane stay is taken when that
 * row's target is the same column (his logs 11-10..19). The mod had stopped sending those early clicks (11-23/11-26).
 * Boss sim Melody boards with Auto Terminals (Edges, Lookahead 2, his settings), targets from the harness property
 * {@code killer560.bosssim.melodyTargets}:
 * <ul>
 *   <li>1,1,1 and 5,5,5: three clicks on the wire in three ticks, two of them EARLY, solved inside the pane's stay;</li>
 *   <li>1,2,4 (his second board): the two early clicks are not taken, the rows are then clicked as they show: no slower
 *       than one row a pass;</li>
 *   <li>1,1,1 on the strict board ({@code killer560.bosssim.melodyModel=strict}: nothing taken before the step): the mod
 *       sees each early click not taken and still solves it a bounce at a time.</li>
 * </ul>
 * An origin jar sends no early click and its sim knows neither property: the case fails there.
 */
final class SimBossMelodyRowStep1128 {

    static final String NAME = "1128-boss-melody-row-at-step";
    private static final String TERMS = "com.killer560.hub.bosssim.BossTerminals";
    private static final String TERM_CFG = "com.killer560.hub.terminals.TerminalSolverConfig";

    private SimBossMelodyRowStep1128() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            println(NAME, "legit jar: Auto Terminals is cheat-only");
            return;
        }
        start(ctx, "S1", true);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(TERM_CFG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setMelodyEnabled", true);
            ModUnderTest.set(cfg, "setAutoTerminalsEnabled", true);
            ModUnderTest.set(cfg, "setAutoMelodyEnabled", true);
            ModUnderTest.set(cfg, "setMelodyLookaheadClicks", 2);
        });
        ctx.waitTicks(5);
        System.setProperty("killer560.bosssim.terminal", "MELODY");
        try {
            board(ctx, f, "T1", "1,1,1", 0);
            board(ctx, f, "T2", "5,5,5", 0);
            board(ctx, f, "T3", "1,2,4", 1);
            System.setProperty("killer560.bosssim.melodyModel", "strict");
            board(ctx, f, "T4", "1,1,1", 2);
        } finally {
            System.clearProperty("killer560.bosssim.terminal");
            System.clearProperty("killer560.bosssim.melodyTargets");
            System.clearProperty("killer560.bosssim.melodyModel");
        }
    }

    private static int intField(Object o, String name) {
        Object v = o == null ? null : SimBossTermNumbers1119.field(o, name);
        return v instanceof Integer i ? i : -1;
    }

    private static void board(ClientGameTestContext ctx, List<String> f, String label, String targets, int kind) {
        String tag = label + " targets " + targets;
        System.setProperty("killer560.bosssim.melodyTargets", targets);
        int solvedBefore = (Integer) call(TERMS, "solvedCount");
        int openedBefore = (Integer) call(TERMS, "openedCount");
        long mark = LogTap.mark();
        SimBossTermNumbers1119.Wire wire = new SimBossTermNumbers1119.Wire();
        ctx.runOnClient(wire::install);
        if (!SimBossTests.clickTerminal(ctx, 1, label, "Inactive Terminal")
                || !until(ctx, label + " opened", mc -> (Integer) call(TERMS, "openedCount") > openedBefore, 20)) {
            ctx.runOnClient(mc -> wire.remove());
            f.add(tag + ": never opened");
            return;
        }
        // Per client tick, the sim's own state (plain int reads off the server thread): row, pane, frozen steps.
        int[] st = new int[5]; // server tick, row, pane, frozen, valid
        int openTick = -1, firstRowStartTick = -1, lastTick = -1, row = 0, pane = -1;
        int rowStarts = 0, rowStartsWithoutStep = 0, frozenSeen = 0;
        boolean solved = false;
        StringBuilder trace = new StringBuilder();
        for (int i = 0; i < 700 && !solved; i++) {
            ctx.runOnClient(mc -> {
                var s = mc.getSingleplayerServer();
                st[0] = s.getTickCount();
                Object term = s.getPlayerList().getPlayers().isEmpty() ? null
                        : SimBossTermNumbers1119.field(s.getPlayerList().getPlayers().get(0).containerMenu, "term");
                st[4] = term == null ? 0 : 1;
                st[1] = intField(term, "melodyRow");
                st[2] = intField(term, "melodyLime");
                st[3] = intField(term, "melodyFrozen");
            });
            lastTick = st[0];
            if (st[4] == 1) {
                if (openTick < 0) {
                    openTick = st[0];
                    row = st[1];
                    pane = st[2];
                }
                if (st[3] > 0) {
                    frozenSeen++;
                }
                if (st[1] > row) {
                    rowStarts++;
                    if (firstRowStartTick < 0) {
                        firstRowStartTick = st[0];
                    }
                    boolean stepped = st[2] != pane;
                    if (!stepped) {
                        rowStartsWithoutStep++;
                    }
                    trace.append(" row").append(st[1]).append("@+").append(st[0] - openTick).append(stepped ? "(step, pane " : "(NO step, pane ")
                            .append(st[2]).append(')');
                }
                row = st[1];
                pane = st[2];
            }
            solved = (Integer) call(TERMS, "solvedCount") > solvedBefore;
            if (!solved) {
                ctx.waitTicks(1);
            }
        }
        ctx.waitTicks(4);
        ctx.runOnClient(mc -> wire.remove());
        int took = lastTick - openTick;
        List<String> log = LogTap.since(mark);
        long bursts = log.stream().filter(l -> l.contains("[Melody] burst after row")).count();
        long early = log.stream().filter(l -> l.contains("[Melody] lookahead click row") && l.contains("EARLY")).count();
        long notTaken = log.stream().filter(l -> l.contains("[Melody] burst result") && l.contains("NOT taken")).count();
        println(NAME, tag + ": solved=" + solved + " in " + took + " server ticks, " + wire.clicks + " click(s) on the wire,"
                + trace + ", frozen samples " + frozenSeen + ", bursts " + bursts + ", early clicks " + early
                + ", 'NOT taken' lines " + notTaken);
        if (!solved) {
            f.add(tag + ": Auto Terminals never solved it");
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            return;
        }
        if (kind == 0) {
            // The whole board inside one pane stay: the first row's click, then one early click a tick.
            int cap = targets.startsWith("1") ? 12 : 48;
            expect(f, tag + ": clicks on the wire (the feature acted, nothing wasted)", wire.clicks, 3);
            expect(f, tag + ": early clicks sent (rows 2 and 3 before the board showed them)", early, 2L);
            expect(f, tag + ": solved inside the pane's stay on the edge (<= " + cap + " server ticks, took " + took + ")",
                    took <= cap, true);
            expect(f, tag + ": no early click reported as not taken", notTaken, 0L);
        } else if (kind == 1) {
            // Row 1 on the edge bursts; rows 2 and 3 have other targets, so both early clicks are lost, at no cost: row 2 is
            // clicked as it shows (pane 2), row 3 two steps later (pane 4).
            expect(f, tag + ": clicks on the wire (3 rows + 2 early clicks not taken)", wire.clicks, 5);
            expect(f, tag + ": the mod saw its early click not taken", notTaken >= 1, true);
            expect(f, tag + ": no slower than a row a pass (<= 36 server ticks, took " + took + ")", took <= 36, true);
            expect(f, tag + ": samples with the pane held by a punished click", frozenSeen, 0);
        } else {
            // The strict board takes nothing before the step: every early click is seen not taken and the row waits its bounce.
            expect(f, tag + ": the strict board was in force (two bounces, >= 140 server ticks, took " + took + ")", took >= 140, true);
            expect(f, tag + ": the mod saw its early clicks not taken", notTaken >= 2, true);
            expect(f, tag + ": samples with the pane held by a punished click", frozenSeen, 0);
        }
    }
}
