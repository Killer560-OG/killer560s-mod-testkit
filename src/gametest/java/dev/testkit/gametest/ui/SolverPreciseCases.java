package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Solver Precise Outline (samechange-1215): with it on, a solver's box around a stair is traced in the stair's own shape
 * through the shared SolverEspRender (many edges), with it off no shape is drawn. Every solver that highlights blocks
 * shares the one code path, so each of them is asserted: its row exists as a setting and drew the shape.
 */
final class SolverPreciseCases {

    private static final String CFG = "puzzlesolvers.SolverEspConfig";
    private static final String RENDER = "puzzlesolvers.SolverEspRender";
    private static final String SOLVER = CFG + "$Solver";
    private static final String[] SOLVERS = {"BOULDER", "QUIZ", "ICE_PATH", "WEIRDOS", "WATER", "BEAMS", "TELEPORT_MAZE",
            "TIC_TAC_TOE"};

    private static volatile boolean probeOn;
    private static volatile Object probeSolver;
    private static volatile boolean probeFill;
    private static volatile AABB probeBox;
    private static boolean registered;

    private SolverPreciseCases() {
    }

    static void run(UiCase c) throws Exception {
        if (!Mod.has(RENDER) || !Mod.has("util.BlockOutline")) {
            c.problem("this jar has no SolverEspRender / BlockOutline");
            return;
        }
        try {
            Mod.call(Mod.cfg(CFG), "isPrecise", Mod.enumValue(SOLVER, "BOULDER"));
        } catch (AssertionError e) {
            c.problem("SolverEspConfig has no Precise Outline setting: " + e.getMessage());
            return;
        }
        if (!registered) {
            registered = true;
            LevelRenderEvents.COLLECT_SUBMITS.register(ctx -> {
                if (!probeOn) return;
                if (probeFill) {
                    Mod.staticCall(RENDER, "renderFilledBox", probeSolver, ctx, probeBox, 1f, 0f, 1f, 0.4f);
                } else {
                    Mod.staticCall(RENDER, "renderOutlineBox", probeSolver, ctx, probeBox, 1f, 0f, 1f, 1f, 2f);
                }
            });
        }
        BlockPos at = c.onClient(mc -> mc.player.blockPosition().above(3));
        BlockPos stairs = at.east(2);
        server(c, level -> level.setBlockAndUpdate(stairs, Blocks.OAK_STAIRS.defaultBlockState()));
        c.ctx().waitFor(mc -> mc.level.getBlockState(stairs).is(Blocks.OAK_STAIRS), 200);
        Object cfg = Mod.cfg(CFG);
        probeBox = new AABB(stairs);
        try {
            for (String name : SOLVERS) {
                Object solver = Mod.enumValue(SOLVER, name);
                Object enabledWas = Mod.call(cfg, "isEnabled", solver);
                Object preciseWas = Mod.call(cfg, "isPrecise", solver);
                try {
                    c.onClient(mc -> {
                        Mod.call(cfg, "setEnabled", solver, true);
                        Mod.call(cfg, "setPrecise", solver, false);
                        probeSolver = solver;
                        return null;
                    });
                    for (boolean fill : new boolean[]{false, true}) {
                        probeFill = fill;
                        int before = draws(c);
                        probeOn = true;
                        c.ticks(5);
                        probeOn = false;
                        if (draws(c) != before) c.problem(name + (fill ? " fill" : " outline") + ": off still drew a block shape");
                        c.onClient(mc -> Mod.call(cfg, "setPrecise", solver, true));
                        before = draws(c);
                        probeOn = true;
                        c.ticks(5);
                        probeOn = false;
                        int now = draws(c);
                        c.note(name + (fill ? " fill" : " outline") + ": " + (now - before) + " shape draws");
                        if (!fill) {
                            if (now <= before) c.problem(name + ": Precise Outline on drew no shape");
                            int edges = c.onClient(mc -> ((float[]) Mod.staticCall("util.BlockOutline", "lastDrawnEdges")).length / 6);
                            if (edges <= 12) c.problem(name + ": the stairs' outline has " + edges + " edges - a plain box");
                        }
                        c.onClient(mc -> Mod.call(cfg, "setPrecise", solver, false));
                    }
                } finally {
                    probeOn = false;
                    c.onClient(mc -> {
                        Mod.call(cfg, "setEnabled", solver, enabledWas);
                        Mod.call(cfg, "setPrecise", solver, preciseWas);
                        return null;
                    });
                }
            }
        } finally {
            server(c, level -> level.setBlockAndUpdate(stairs, Blocks.AIR.defaultBlockState()));
        }
    }

    private static int draws(UiCase c) {
        return c.onClient(mc -> (Integer) Mod.staticCall("util.BlockOutline", "draws"));
    }

    private interface LevelJob {
        void run(net.minecraft.server.level.ServerLevel level);
    }

    private static void server(UiCase c, LevelJob job) {
        AtomicBoolean done = new AtomicBoolean();
        c.onClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    job.run(server.overworld());
                } finally {
                    done.set(true);
                }
            });
            return null;
        });
        c.ctx().waitFor(mc -> done.get(), 200);
    }
}
