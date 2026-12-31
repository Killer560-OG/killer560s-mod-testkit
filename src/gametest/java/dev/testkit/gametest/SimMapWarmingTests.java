package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A map trip on a floor graph that has been warm and is re-warming with no distance fields (mod planner-warming-1225).
 *
 * <p>The fewest-warps search used to spend its whole 670 ms there and find nothing before the room-by-room planner, which
 * takes milliseconds, was asked. The state is made directly: the warm full graph drops every edge (it still counts as
 * once warm, the quick graph stays) in the same client task as the press. Every press the full graph finds nothing for
 * (the quick graph or room by room plans it) must have its plan within 450 ms of searching and he must end in the room;
 * at least one press must be of that kind.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMapWarmingTests extends SimMapWarpTests {

    private static final String NAME = "95-sim-map-warming";
    private static final String PATHFINDER = "com.killer560.hub.livemap.autoclear.EtherwarpPathfinder";
    private static final Pattern SEARCHED = Pattern.compile("searched (\\d+) ms\\)");
    private static final long MOST_MS = 450;

    @Override
    String name() {
        return NAME;
    }

    @Override
    void body(ClientGameTestContext ctx, long mark0, List<String> failures) {
        if (!takeVoid(ctx, failures)) {
            return;
        }
        List<int[]> targets = new ArrayList<>();
        int[] entrance = {-1, -1};
        ctx.runOnClient(mc -> chooseTargets(targets, entrance));
        openGate(ctx);
        // No precomputed trip may answer a press.
        ctx.runOnClient(mc -> field("com.killer560.hub.livemap.autoclear.TripCache", "testDisabled", true));
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"),
                "setInteractiveMapEnabled", true));
        int misses = 0;
        try {
            while (!targets.isEmpty() && misses < 2) {
                if (!awaitWarm(ctx)) {
                    failures.add("the floor graph was not warm and idle after 90 s");
                    return;
                }
                int[] t = farthest(ctx, targets);
                targets.remove(t);
                long mark = LogTap.mark();
                inPressTask = SimMapWarmingTests::dropEdges;
                String done = press(ctx, t[0], t[1], "warming press", new ArrayList<>(), false);
                inPressTask = null;
                boolean rooms = false;
                long searched = -1;
                for (String l : LogTap.since(mark)) {
                    rooms |= l.contains("room by room instead") || l.contains("- room by room first")
                            || l.contains("on the quick graph");
                    Matcher m = SEARCHED.matcher(l);
                    if (searched < 0 && m.find()) {
                        searched = Long.parseLong(m.group(1));
                    }
                }
                System.out.println("[" + NAME + "] tile " + t[0] + ": " + (rooms ? "quick graph or room by room" : "the full graph")
                        + ", searched " + searched + " ms, " + (done == null ? "NOT there" : "there"));
                if (!rooms) {
                    continue;
                }
                if (done == null && behindLock(mark)) {
                    // No planner gets through a locked door: said at once with the reason, never planned again.
                    if (said(mark, PLANNED_AGAIN)) {
                        failures.add("tile " + t[0] + ": a room behind a locked door was planned again");
                    }
                    continue;
                }
                misses++;
                if (searched < 0 || searched > MOST_MS) {
                    failures.add("tile " + t[0] + ": the plan took " + searched + " ms of searching (most " + MOST_MS + ")");
                }
                if (done == null) {
                    failures.add("tile " + t[0] + ": he did not get into the room");
                }
            }
            // A press whose search ran out of time on the half-built graph is planned again.
            int[] t = null;
            long mark = 0;
            String done = null;
            do {
                if (targets.isEmpty() || !awaitWarm(ctx)) {
                    failures.add("no room left, or no warm graph, for the press that finds nothing");
                    return;
                }
                t = farthest(ctx, targets);
                targets.remove(t);
                mark = LogTap.mark();
                inPressTask = () -> {
                    dropEdges();
                    field("com.killer560.hub.livemap.autoclear.ClearExecutor", "testColdMiss", true);
                };
                done = press(ctx, t[0], t[1], "press that finds nothing", new ArrayList<>(), false);
            } while (done == null && behindLock(mark));
            boolean again = said(mark, PLANNED_AGAIN);
            System.out.println("[" + NAME + "] tile " + t[0] + " with nothing found: planned again " + again + ", "
                    + (done == null ? "NOT there" : "there"));
            if (!again || done == null) {
                failures.add("tile " + t[0] + ": a press that found nothing on the warming graph was "
                        + (again ? "planned again and did not get there" : "given up"));
            }
        } finally {
            inPressTask = null;
            ctx.runOnClient(mc -> field("com.killer560.hub.livemap.autoclear.TripCache", "testDisabled", false));
        }
        if (misses == 0) {
            failures.add("every press was planned on the full graph without its fields - nothing was tested");
        }
    }

    private static final String PLANNED_AGAIN = "planning again once it is";

    private static boolean said(long mark, String what) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(what));
    }

    /** The mod's own chat line for a press no door lets through. */
    private static boolean behindLock(long mark) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains("Failed after")
                && l.contains("every door on the way reads as locked"));
    }

    private static boolean awaitWarm(ClientGameTestContext ctx) {
        for (int i = 0; i < 1800; i++) {
            boolean warm = ctx.computeOnClient(mc -> {
                Object g = field(PATHFINDER, "graph");
                Object full = g == null ? null : member(g, "full");
                return full != null && (Boolean) ModUnderTest.call(g, "idle", new Class<?>[]{}, new Object[]{})
                        && (Integer) ModUnderTest.call(full, "warmedNodes", new Class<?>[]{}, new Object[]{}) >= 3000;
            });
            if (warm) {
                ctx.waitTicks(5);
                return true;
            }
            ctx.waitTicks(1);
        }
        return false;
    }

    /** Waits for the planner to be idle, then makes the floor graph cold and has the next trip's search run out of time. */
    static void coldTrip(ClientGameTestContext ctx) {
        ctx.waitFor(mc -> {
            Object g = field(PATHFINDER, "graph");
            if (g == null || !(Boolean) ModUnderTest.call(g, "idle", new Class<?>[]{}, new Object[]{})) {
                return false;
            }
            dropEdges();
            field("com.killer560.hub.livemap.autoclear.ClearExecutor", "testColdMiss", true);
            return true;
        }, 1200);
    }

    /** Client thread, the planner idle: the full graph loses every edge and its fields; the quick graph is not told. */
    private static void dropEdges() {
        Object full = member(field(PATHFINDER, "graph"), "full");
        Object quick = member(full, "follower");
        set(full, "follower", null);
        ModUnderTest.call(full, "clear", new Class<?>[]{}, new Object[]{});
        ModUnderTest.call(full, "applyChanges", new Class<?>[]{}, new Object[]{});
        set(full, "follower", quick);
    }

    private static Object field(String cls, String name) {
        try {
            java.lang.reflect.Field f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(cls + "." + name, e);
        }
    }

    static void field(String cls, String name, Object value) {
        try {
            java.lang.reflect.Field f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(cls + "." + name, e);
        }
    }

    private static Object member(Object on, String name) {
        try {
            java.lang.reflect.Field f = on.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(on);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }

    private static void set(Object on, String name, Object value) {
        try {
            java.lang.reflect.Field f = on.getClass().getDeclaredField(name);
            f.setAccessible(true);
            f.set(on, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(name, e);
        }
    }
}
