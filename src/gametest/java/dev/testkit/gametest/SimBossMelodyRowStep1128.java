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
 * melody term they were all 1 and it should have insta done all 3 for the edge skip?"). His Hypixel logs 11-23..28 (58
 * "row N showed" lines): the next row shows at the pane's NEXT STEP after the click (307-572 ms; click age + show delay =
 * one step), with the pane already one column on, and a click sent before a row shows is not taken (0 of 16, and the
 * 11-25 12:14:44 board: two blind clicks on a repeated first column, both ignored). So a repeated target waits a whole
 * bounce for any hand. The boss sim started the next row AT the click and never repeated a target, so it could not show
 * his board at all. This case plays three boss sim Melody boards with Auto Terminals (Edges, Lookahead 2, his settings):
 * <ul>
 *   <li>targets 1,1,1 and 5,5,5 (the harness property {@code killer560.bosssim.melodyTargets}): every row starts with a
 *       pane step, exactly three clicks go out and none is punished, each repeated row waits its bounce (7 steps), and the
 *       mod logs why no burst took the repeated row;</li>
 *   <li>targets 1,2,4 (his second board, 0/1/3 in the mod's columns): solved inside 3 steps after the first click's
 *       step, the lookahead click taking row 2 as it shows.</li>
 * </ul>
 * On an origin jar the rows start at the click (no pane step) and the targets never repeat: the case fails.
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
            board(ctx, f, "T1", "1,1,1", true);
            board(ctx, f, "T2", "5,5,5", true);
            board(ctx, f, "T3", "1,2,4", false);
        } finally {
            System.clearProperty("killer560.bosssim.terminal");
            System.clearProperty("killer560.bosssim.melodyTargets");
        }
    }

    private static int intField(Object o, String name) {
        Object v = o == null ? null : SimBossTermNumbers1119.field(o, name);
        return v instanceof Integer i ? i : -1;
    }

    private static void board(ClientGameTestContext ctx, List<String> f, String label, String targets, boolean repeated) {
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
        long noBurst = LogTap.since(mark).stream().filter(l -> l.contains("[Melody] no burst for row")).count();
        println(NAME, tag + ": solved=" + solved + " in " + took + " server ticks, " + wire.clicks + " click(s) on the wire,"
                + trace + ", frozen samples " + frozenSeen + ", 'no burst' lines " + noBurst);
        if (!solved) {
            f.add(tag + ": Auto Terminals never solved it");
            ctx.runOnClient(mc -> {
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
            });
            return;
        }
        expect(f, tag + ": clicks on the wire (the feature acted, nothing wasted)", wire.clicks, 3);
        expect(f, tag + ": samples with the pane frozen by a punished click", frozenSeen, 0);
        expect(f, tag + ": rows 2 and 3 seen starting", rowStarts, 2);
        expect(f, tag + ": rows that started without a pane step (Hypixel starts a row at the step)", rowStartsWithoutStep, 0);
        if (repeated) {
            // Each repeated row waits its bounce: 7 more steps of 10 ticks after the row's own start, twice.
            expect(f, tag + ": two bounces waited (>= 140 ticks)", took >= 140, true);
            expect(f, tag + ": the mod said why no burst took each repeated row", noBurst, 2L);
        } else {
            // Row 2 is clicked as it shows (pane 2), row 3 one step later (pane 4 after 3): 2 steps after the first row start.
            int afterFirst = lastTick - firstRowStartTick;
            println(NAME, tag + ": " + afterFirst + " server ticks from the second row's start to solved");
            expect(f, tag + ": solved within 3 steps of the second row's start", afterFirst <= 30, true);
            expect(f, tag + ": no 'no burst' line on a board without a repeat", noBurst, 0L);
        }
    }
}
