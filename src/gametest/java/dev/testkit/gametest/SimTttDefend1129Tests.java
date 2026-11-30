package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * {@code 1129-sim-ttt-defend} (mod ac-defend-1129, killer560 2026-11-29: "if it is waiting in a puzzle room like tictactoe
 * and something is attacking it then it should be able to kill mobs attacking it so long as it doesnt slow down the
 * puzzle"). Auto Tic Tac Toe plays the sim's board as {@code 93-solve-tictactoe} does, with the case standing in for Dungeon
 * Autopilot ({@code DefendMelee.setStandInForTest}). After his first mark a zombie (no AI, 4 health) is put 1.6 blocks
 * behind him and the sim server hurts him "by" it every 25 ticks while it lives.
 * <p>
 * Asserted, besides the solve: Auto Clear's melee hit the zombie at least once ({@code DefendMelee.puzzleHits}) and it
 * died; no hit went in a tick of a board click or the tick before it (the click's turn); and every board click came at
 * most {@value #MAX_GAP} tick(s) after the solver's move for it, as with no mob (the auto's own turn + click). An origin
 * jar has no DefendMelee: the case fails on "no melee".
 */
public final class SimTttDefend1129Tests {

    private SimTttDefend1129Tests() {
    }

    static final String NAME = "1129-sim-ttt-defend";
    private static final String DEFEND = "com.killer560.hub.autoclear.DefendMelee";
    /** Solver move to its click, in ticks: the turn tick and the click tick. */
    static final int MAX_GAP = 2;
    private static final int HURT_EVERY = 25;
    private static final Pattern MOVE = Pattern.compile("TicTacToe: solver move .{1,40} -> (.{1,40}) \\(\\d{1,2} placed so far, "
            + "(\\d{1,6}) tick\\(s\\) into the visit\\)");
    private static final Pattern CLICK = Pattern.compile("TicTacToe: clicked .{1,200}\\(tick (\\d{1,9}), (\\d{1,6}) tick\\(s\\) "
            + "into the visit\\)");

    public static final class Defend extends SimPuzzleSolveTests.Base {
        public Defend() {
            super(new SimPuzzleSolveTests.Spec("ttt-defend", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", SimPuzzleSolveTests.AOTV_SLOT,
                    false, 60, SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        String scenarioName() {
            return NAME;
        }

        @Override
        SolveExtra extra() {
            return new Watch();
        }
    }

    static final class Watch extends SolveExtra {
        boolean noClass;
        boolean spawned;
        int lastHurt = -1000;
        int hurts;
        int hits0;
        String mobState = "never put";

        @Override
        void configure(Object auto, Object cheat) {
            ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", false);
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            noClass = !ctx.computeOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(DEFEND, "setStandInForTest", new Class<?>[]{boolean.class}, new Object[]{true});
                    return true;
                } catch (RuntimeException | Error e) {
                    return false;
                }
            });
            hits0 = hits(ctx);
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (solvedAt >= 0) {
                return;
            }
            if (!spawned) {
                boolean placed = LogTap.since(mark).stream().anyMatch(l -> l.contains("TicTacToe: clicked "));
                if (!placed) {
                    return;
                }
                spawned = true;
                command(ctx, null);
                mobState = "put";
                return;
            }
            if (t - lastHurt >= HURT_EVERY && alive(ctx)) {
                lastHurt = t;
                hurts++;
                command(ctx, "damage @p 1 minecraft:mob_attack by @e[type=zombie,tag=acdef,limit=1]");
            }
        }

        /** Summons the zombie behind him (null) or runs {@code cmd}, on the sim server as the console. */
        private static void command(ClientGameTestContext ctx, String cmd) {
            ctx.runOnClient(mc -> {
                String c = cmd;
                if (c == null) {
                    double yaw = Math.toRadians(mc.player.getYRot());
                    double x = mc.player.getX() + Math.sin(yaw) * 1.6;
                    double z = mc.player.getZ() - Math.cos(yaw) * 1.6;
                    c = String.format(Locale.US, "summon zombie %.2f %.2f %.2f {NoAI:1b,Silent:1b,Health:4f,"
                            + "PersistenceRequired:1b,Tags:[\"acdef\"]}", x, mc.player.getY(), z);
                }
                String run = c;
                var server = mc.getSingleplayerServer();
                server.execute(() -> server.getCommands().performPrefixedCommand(
                        server.createCommandSourceStack().withSuppressedOutput(), run));
            });
        }

        private static boolean alive(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                // Tags are not sent to the client; a puzzle room holds no other zombie.
                for (var e : mc.level.entitiesForRendering()) {
                    if (e.getType().getDescriptionId().equals("entity.minecraft.zombie") && e.isAlive()
                            && e.distanceTo(mc.player) < 6.0) {
                        return true;
                    }
                }
                return false;
            });
        }

        private static int hits(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                try {
                    return (Integer) ModUnderTest.staticCall(DEFEND, "puzzleHits");
                } catch (RuntimeException | Error e) {
                    return 0;
                }
            });
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int hits = hits(ctx) - hits0;
            boolean mobAlive = spawned && alive(ctx);
            mobState = !spawned ? "never put" : mobAlive ? "alive" : "dead";
            List<Long> hitTicks = new ArrayList<>();
            if (!noClass) {
                ctx.runOnClient(mc -> {
                    @SuppressWarnings("unchecked")
                    List<long[]> h = (List<long[]>) ModUnderTest.staticCall(DEFEND, "hits");
                    for (long[] x : h) {
                        if (x[2] == 0) {
                            hitTicks.add(x[0]);
                        }
                    }
                    ModUnderTest.staticCall(DEFEND, "setStandInForTest", new Class<?>[]{boolean.class},
                            new Object[]{false});
                });
            }
            Set<Long> clickTicks = new HashSet<>();
            List<String> gaps = new ArrayList<>();
            int maxGap = 0;
            Integer moveAt = null;
            for (String l : LogTap.since(mark)) {
                Matcher m = MOVE.matcher(l);
                if (m.find()) {
                    moveAt = Integer.parseInt(m.group(2));
                    continue;
                }
                Matcher c = CLICK.matcher(l);
                if (c.find()) {
                    clickTicks.add(Long.parseLong(c.group(1)));
                    if (moveAt != null) {
                        int g = Integer.parseInt(c.group(2)) - moveAt;
                        gaps.add(String.valueOf(g));
                        maxGap = Math.max(maxGap, g);
                        moveAt = null;
                    }
                }
            }
            long shared = hitTicks.stream().filter(h -> clickTicks.contains(h) || clickTicks.contains(h + 1)).count();
            summary = String.format(Locale.US, "DEFEND melee hits %d, zombie %s, hurts %d, hit ticks %s, click ticks %s, "
                    + "move-to-click gaps %s (max %d)", hits, mobState, hurts, hitTicks, clickTicks, gaps, maxGap);
            System.out.println("[" + NAME + "] " + summary);
            if (noClass) {
                return "no melee: this jar has no DefendMelee - " + summary;
            }
            if (!spawned || hurts == 0) {
                return "setup: the zombie was never put or never hurt him - " + summary;
            }
            if (hits < 1) {
                return "no melee hit on the zombie hitting him - " + summary;
            }
            if (mobAlive) {
                return "the zombie hitting him is still alive - " + summary;
            }
            if (shared > 0) {
                return shared + " hit(s) in a board click's tick or its turn tick - " + summary;
            }
            if (maxGap > MAX_GAP) {
                return "a board click came " + maxGap + " ticks after its move (limit " + MAX_GAP + ") - " + summary;
            }
            return null;
        }

        private String summary = "";

        @Override
        String summary() {
            return summary;
        }
    }
}
