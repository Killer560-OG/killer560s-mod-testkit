package dev.testkit.harness;

import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What the mod's puzzle solvers handed to the renderer, recorded by {@code mixin/probe/ProbeSolverDraws} at the point
 * {@code SolverEspRender} passes a box or a line on (after its own Highlight switch said yes). A case arms it, lets a few
 * frames render and reads the distinct draws: which solver, which color slot, an outline / filled box or a line strip,
 * and the color the solver asked for (before the player's own color override). Render thread writes, test thread reads.
 */
public final class SolverDrawProbe {

    /** {@code kind}: OUTLINE, FILLED or LINE. {@code box} is null and {@code points} the strip's length for a LINE. */
    public record Draw(String kind, String solver, int slot, AABB box, int points, float r, float g, float b) {
    }

    private static final Object LOCK = new Object();
    private static final Set<Draw> DRAWS = new LinkedHashSet<>();
    private static volatile boolean armed;
    private static volatile long total;

    private SolverDrawProbe() {
    }

    public static void arm() {
        synchronized (LOCK) {
            DRAWS.clear();
        }
        armed = true;
    }

    /** Stops recording and returns the distinct draws since {@link #arm}. */
    public static List<Draw> disarm() {
        armed = false;
        synchronized (LOCK) {
            return new ArrayList<>(DRAWS);
        }
    }

    /** Every draw seen since the client started, armed or not: zero means the probe mixin never applied. */
    public static long total() {
        return total;
    }

    public static void box(String kind, Object solver, int slot, AABB box, float r, float g, float b) {
        add(new Draw(kind, String.valueOf(solver), slot, box, 0, r, g, b));
    }

    public static void line(Object solver, int slot, List<?> points, float r, float g, float b) {
        add(new Draw("LINE", String.valueOf(solver), slot, null, points == null ? 0 : points.size(), r, g, b));
    }

    private static void add(Draw d) {
        total++;
        if (!armed) {
            return;
        }
        synchronized (LOCK) {
            DRAWS.add(d);
        }
    }
}
