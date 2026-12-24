package dev.testkit.gametest.hx;

import dev.testkit.harness.AmbientParticles;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * endernode-1128 (killer560 11-28: "add ender node esp ... make an option for normal mode or cheat which is esp. add tracer
 * lines ... make it all toggleable"): Ender Nodes, The End. A node is a block the server marks with portal and witch
 * particles a quarter block off its faces; the cases send those with the server's own particle command.
 * <ul>
 *   <li>1128-endernode-detect: look-alike particles (wrong offset, no block behind, one kind only) mark nothing; a block is a
 *       node only at five of each kind on one face; more particles on it stay one node; a second block is a second node; a
 *       mined node goes at once; one whose particles stop goes while the player is near and is kept when far; leaving The End
 *       forgets everything and nothing is read outside it or with the switch off</li>
 *   <li>1128-endernode-render: each part draws only while its own switch is on (boxes; through walls and tracers in the cheat
 *       jar only, the nearest N first), nothing is drawn with every part off, outside The End or with the feature off</li>
 *   <li>1213-endernode-seen: with Through Walls off a node is shown and pointed to only while he can see it</li>
 *   <li>1214-endernode-particles: Hide Node Particles drops a found node's particles and no others</li>
 * </ul>
 * With Through Walls off a node shows only once looked at, so {@link #mark} looks at each block it marks.
 */
final class HxEnderNode1128Cases {

    private static final String K = "endernodes.EnderNodes";
    private static final int DOWN = 0, UP = 1, EAST = 5;

    private HxEnderNode1128Cases() {
    }

    static void register(Session s) {
        s.test("1128-endernode-detect", HxEnderNode1128Cases::detect);
        s.test("1128-endernode-render", HxEnderNode1128Cases::render);
        s.test("1128-endernode-path", HxEnderNode1128Cases::path); // endernode-path-1128
        s.test("1128-endernode-style", HxEnderNode1128Cases::style); // endernode-style-1128
        s.test("1213-endernode-seen", HxEnderNode1128Cases::seen); // endernodes-through-walls-1214
        s.test("1214-endernode-particles", HxEnderNode1128Cases::hideParticles);
        s.test("1215-endernode-remember", HxEnderNode1128Cases::remember); // endernode-wpstyle-1215
    }

    private static Object cfg(Session c) {
        return c.onClient(mc -> Mod.field(K, "CFG"));
    }

    private static void island(Session c, String area, String graph) {
        sidebar(c, "template", "hub");
        tab(c, "template", "area", "area", area);
        c.waitUntil("IslandDetector reads " + graph, mc -> graph.equals(Mod.staticCall("pathfinding.IslandDetector",
                "graphIsland")), 100);
    }

    /** The feature on in The End with every part switch off; everything restored on close. */
    private static Settings on(Session c) {
        Object cfg = cfg(c);
        Settings s = new Settings(c);
        for (String key : new String[]{"enabled", "boxes", "debug", "throughWalls", "tracers", "path", "hideParticles"}) {
            boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "on", key));
            s.custom(() -> Mod.call(cfg, "set", key, key.equals("enabled")), () -> Mod.call(cfg, "set", key, was));
        }
        int count = c.onClient(mc -> ((Number) Mod.call(cfg, "num", "tracerCount")).intValue());
        s.custom(() -> Mod.call(cfg, "set", "tracerCount", 2), () -> Mod.call(cfg, "set", "tracerCount", count));
        island(c, "The End", "THE_END");
        c.ctx().waitTicks(3);
        return s;
    }

    private static void set(Session c, String key, Object value) {
        Object cfg = cfg(c);
        c.onClient(mc -> Mod.call(cfg, "set", key, value));
    }

    private static int num(Session c, String method) {
        return c.onClient(mc -> ((Number) Mod.staticCall(K, method)).intValue());
    }

    private static long[] nodes(Session c) {
        return c.onClient(mc -> (long[]) Mod.staticCall(K, "nodePositions"));
    }

    private static boolean has(long[] nodes, BlockPos pos) {
        for (long n : nodes) {
            if (n == pos.asLong()) {
                return true;
            }
        }
        return false;
    }

    private static boolean air(Session c, BlockPos pos) {
        return c.onClient(mc -> mc.level.getBlockState(pos).isAir());
    }

    private static void block(Session c, BlockPos pos, String id) {
        c.server().command("setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + id);
    }

    private static void particle(Session c, String kind, double x, double y, double z) {
        c.server().command(String.format(Locale.ROOT, "particle %s %.3f %.3f %.3f 0 0 0 0 1 force", kind, x, y, z));
    }

    /** Turns the player to the point and gives the mod a few ticks of frames to see it. */
    private static void look(Session c, double x, double y, double z) {
        c.onClient(mc -> {
            mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, new Vec3(x, y, z));
            return null;
        });
        c.ctx().waitTicks(8);
    }

    private static void mark(Session c, BlockPos b, int face, int portal, int witch) {
        particles(c, b, face, portal, witch);
        look(c, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5);
    }

    /** {@code portal} portal and {@code witch} witch particles a quarter block off {@code face} of the block. */
    private static void particles(Session c, BlockPos b, int face, int portal, int witch) {
        double x = b.getX() + 0.5, y = b.getY() + 0.5, z = b.getZ() + 0.5;
        if (face == UP) {
            y = b.getY() + 1.25;
        } else if (face == DOWN) {
            y = b.getY() - 0.25;
        } else {
            x = b.getX() + 1.25;
        }
        for (int i = 0; i < Math.max(portal, witch); i++) {
            if (i < portal) {
                particle(c, "portal", x, y, z);
            }
            if (i < witch) {
                particle(c, "witch", x, y, z);
            }
        }
        c.ctx().waitTicks(4);
    }

    private static void detect(Session c) {
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        BlockPos a = p.offset(3, 2, 0), b = p.offset(-3, 2, 2), plain = p.offset(0, 2, 4), far = p.offset(12, 2, 0);
        BlockPos empty = p.offset(5, 4, 5);
        BlockPos[] mine = {a, b, plain, far};
        for (BlockPos q : new BlockPos[]{a, b, plain, far, empty, empty.above()}) {
            if (!air(c, q)) {
                c.check(false, "the test spot " + q + " is not air here");
                return;
            }
        }
        try (Settings set = on(c)) {
            block(c, a, "end_stone");
            block(c, b, "obsidian");
            block(c, plain, "end_stone");
            block(c, far, "end_stone");
            c.waitUntil("the test blocks are placed", mc -> !mc.level.getBlockState(far).isAir()
                    && !mc.level.getBlockState(a).isAir(), 60);
            c.check(nodes(c).length == 0, "nodes before any particle: " + nodes(c).length);

            // look-alikes: wrong offset over a real block, right offset over no block, one kind only
            for (int i = 0; i < 8; i++) {
                particle(c, "portal", a.getX() + 0.5, a.getY() + 1.4, a.getZ() + 0.5);
                particle(c, "witch", a.getX() + 0.37, a.getY() + 1.1, a.getZ() + 0.61);
                particle(c, "portal", empty.getX() + 0.5, empty.getY() + 1.25, empty.getZ() + 0.5);
                particle(c, "witch", empty.getX() + 0.5, empty.getY() + 1.25, empty.getZ() + 0.5);
            }
            mark(c, plain, UP, 8, 0);
            c.check(nodes(c).length == 0, "a look-alike particle made a node: " + nodes(c).length);
            c.check(num(c, "trackedCount") == 1, "blocks marked by the look-alikes: " + num(c, "trackedCount")
                    + " (want 1: the block with portal particles only; this also shows the particles reached the mod)");

            mark(c, a, UP, 4, 4);
            c.check(nodes(c).length == 0, "a node at 4 portal + 4 witch particles (needs 5 of each)");
            mark(c, a, UP, 1, 1);
            long[] got = nodes(c);
            c.check(got.length == 1 && has(got, a), "5 portal + 5 witch on one face did not make exactly that block a node: "
                    + got.length);
            mark(c, a, UP, 6, 6);
            mark(c, a, EAST, 6, 6);
            c.check(nodes(c).length == 1, "more particles on a known node made " + nodes(c).length + " nodes");
            mark(c, b, EAST, 5, 5);
            mark(c, far, DOWN, 5, 5);
            got = nodes(c);
            c.check(got.length == 3 && has(got, b) && has(got, far), "three marked blocks are not three nodes: " + got.length);

            // mined: the block update drops it at once
            block(c, a, "air");
            c.waitUntil("the mined node is dropped", mc -> !has((long[]) Mod.staticCall(K, "nodePositions"), a), 15);
            // particles stop: the near one goes (3 s + the once-a-second sweep) once he can see it has, the far one is kept
            c.ctx().waitTicks(100);
            c.check(has(nodes(c), b), "a seen node behind him was dropped before he could see it is gone");
            look(c, b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5);
            c.waitUntil("the near node whose particles stopped is dropped once looked at",
                    mc -> !has((long[]) Mod.staticCall(K, "nodePositions"), b), 30);
            c.ctx().waitTicks(40);
            got = nodes(c);
            c.check(got.length == 1 && has(got, far), "the node 12 blocks away was not kept after its particles stopped: "
                    + got.length);
            // a near node that keeps its particles stays
            mark(c, b, EAST, 5, 5);
            for (int i = 0; i < 6; i++) {
                particle(c, "witch", b.getX() + 1.25, b.getY() + 0.5, b.getZ() + 0.5);
                c.ctx().waitTicks(20);
            }
            c.check(has(nodes(c), b), "a near node was dropped while its particles kept coming");

            island(c, "Hub", "HUB");
            c.waitUntil("leaving The End forgets every node", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 0
                    && ((Number) Mod.staticCall(K, "trackedCount")).intValue() == 0, 40);
            mark(c, b, EAST, 6, 6);
            c.check(nodes(c).length == 0 && num(c, "trackedCount") == 0, "particles were read outside The End");
            island(c, "The End", "THE_END");
            c.ctx().waitTicks(3);
            mark(c, b, EAST, 5, 5);
            c.check(has(nodes(c), b), "back in The End the node was not found again");
            set(c, "enabled", false);
            c.waitUntil("the switch off forgets every node", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 0, 40);
            mark(c, b, EAST, 6, 6);
            c.check(nodes(c).length == 0 && num(c, "trackedCount") == 0, "particles were read with the feature off");
        } finally {
            for (BlockPos q : mine) {
                block(c, q, "air");
            }
            island(c, "Hub", "HUB");
        }
    }

    private static void render(Session c) {
        boolean cheat = Mod.isCheat();
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        // all farther than 8 blocks: never dropped for silence during the case
        BlockPos n1 = p.offset(9, 2, 0), n2 = p.offset(0, 2, 11), n3 = p.offset(-13, 2, 0);
        BlockPos[] mine = {n1, n2, n3};
        for (BlockPos q : mine) {
            if (!air(c, q)) {
                c.check(false, "the test spot " + q + " is not air here");
                return;
            }
        }
        try (Settings set = on(c)) {
            for (BlockPos q : mine) {
                block(c, q, "end_stone");
            }
            c.waitUntil("the test blocks are placed", mc -> !mc.level.getBlockState(n3).isAir(), 60);
            for (BlockPos q : mine) {
                mark(c, q, UP, 5, 5);
            }
            c.check(nodes(c).length == 3, "nodes found: " + nodes(c).length + " (want 3)");

            int box = num(c, "boxFrames"), line = num(c, "tracerFrames");
            c.ctx().waitTicks(10);
            c.check(num(c, "boxFrames") == box && num(c, "tracerFrames") == line,
                    "something was drawn with every part switch off");

            set(c, "boxes", true);
            c.ctx().waitTicks(10);
            c.note("box frames in 10 ticks with Highlight Boxes on: " + (num(c, "boxFrames") - box));
            c.check(num(c, "boxFrames") > box, "Highlight Boxes on drew no boxes");
            c.check(num(c, "lastBoxes") == 3, "boxes drawn: " + num(c, "lastBoxes") + " (want 3)");
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(K, "lastThroughWalls")),
                    "the boxes of seen nodes were not drawn through blocks (they flicker and get cut off as he walks)");
            c.check(num(c, "tracerFrames") == line, "tracers were drawn with only Highlight Boxes on");
            look(c, n1.getX() + 0.5, n1.getY() + 0.5, n1.getZ() + 0.5);

            set(c, "throughWalls", true);
            c.ctx().waitTicks(10);
            boolean thru = c.onClient(mc -> (Boolean) Mod.staticCall(K, "lastThroughWalls"));
            c.check(thru, "Through Walls on did not draw the boxes through walls (cheat " + cheat + ")");
            set(c, "throughWalls", false);

            set(c, "boxes", false);
            c.ctx().waitTicks(3);
            box = num(c, "boxFrames");
            set(c, "tracers", true);
            c.ctx().waitTicks(12);
            c.check(num(c, "boxFrames") == box, "boxes were drawn with only Tracer Lines on");
            {
                c.note("tracer frames in 12 ticks with Tracer Lines on: " + (num(c, "tracerFrames") - line));
                c.check(num(c, "tracerFrames") > line, "Tracer Lines on drew no line");
                Vec3[] pts = c.onClient(mc -> (Vec3[]) Mod.staticCall(K, "tracerPoints"));
                c.check(num(c, "lastTracers") == 2 && pts.length == 2, "tracers drawn: " + num(c, "lastTracers")
                        + " (want 2, Tracer Count)");
                c.check(pts.length == 2 && pts[0].distanceTo(Vec3.atCenterOf(n1)) < 0.1
                        && pts[1].distanceTo(Vec3.atCenterOf(n2)) < 0.1, "the tracers are not on the two nearest nodes, nearest first");
                set(c, "tracerCount", 8);
                c.ctx().waitTicks(12);
                c.check(num(c, "lastTracers") == 3, "with Tracer Count 8 and 3 nodes, tracers drawn: " + num(c, "lastTracers"));
                // the nearest is mined: its line goes with it
                block(c, n1, "air");
                c.waitUntil("the mined node's tracer is gone", mc -> ((Vec3[]) Mod.staticCall(K, "tracerPoints")).length == 2, 30);
            }

            // every part on: nothing outside The End, nothing with the feature off
            set(c, "boxes", true);
            set(c, "throughWalls", true);
            c.ctx().waitTicks(5);
            island(c, "Hub", "HUB");
            c.waitUntil("leaving The End forgets every node", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 0, 40);
            c.ctx().waitTicks(3);
            box = num(c, "boxFrames");
            line = num(c, "tracerFrames");
            mark(c, n2, UP, 6, 6);
            c.ctx().waitTicks(10);
            c.check(num(c, "boxFrames") == box && num(c, "tracerFrames") == line && nodes(c).length == 0,
                    "something was drawn outside The End");
            island(c, "The End", "THE_END");
            c.ctx().waitTicks(3);
            mark(c, n2, UP, 5, 5);
            c.ctx().waitTicks(5);
            c.check(num(c, "boxFrames") > box, "back in The End nothing was drawn (the off checks would prove nothing)");
            set(c, "enabled", false);
            c.ctx().waitTicks(5);
            box = num(c, "boxFrames");
            line = num(c, "tracerFrames");
            mark(c, n2, UP, 6, 6);
            c.ctx().waitTicks(10);
            c.check(num(c, "boxFrames") == box && num(c, "tracerFrames") == line, "something was drawn with the feature off");
        } finally {
            for (BlockPos q : mine) {
                block(c, q, "air");
            }
            island(c, "Hub", "HUB");
        }
    }

    /**
     * 1213-endernode-seen (his 12-14 report: "for the tracer atleast"): with Through Walls off, both builds. A node behind
     * him and then behind a stone wall is never shown or pointed to, while a second node in view is; it shows once in view,
     * and from then on stays (box and tracer) when he looks away and when the wall comes back, Through Walls on or off.
     */
    private static void seen(Session c) {
        boolean cheat = Mod.isCheat();
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        // both beyond 8 blocks: a node is not dropped for silent particles there
        BlockPos n = p.offset(0, 2, -11), m = p.offset(10, 2, 1);
        int x = p.getX(), y = p.getY(), z = p.getZ();
        for (BlockPos q : BlockPos.betweenClosed(x - 3, y, z - 11, x + 3, y + 5, z - 3)) {
            if (!air(c, q) || !air(c, m)) {
                c.check(false, "the test spot " + q + " or " + m + " is not air here");
                return;
            }
        }
        try (Settings set = on(c)) {
            set(c, "boxes", true);
            set(c, "tracers", true);
            look(c, x + 0.5, y + 1.6, z + 20);
            block(c, n, "end_stone");
            block(c, m, "end_stone");
            c.waitUntil("the test blocks are placed", mc -> !mc.level.getBlockState(n).isAir()
                    && !mc.level.getBlockState(m).isAir(), 60);
            particles(c, n, UP, 5, 5);
            particles(c, m, UP, 5, 5);
            look(c, m.getX() + 0.5, m.getY() + 0.5, m.getZ() + 0.5);
            c.check(num(c, "trackedCount") == 2, "the particles did not reach the mod: " + num(c, "trackedCount"));
            sees(c, "behind him, never on screen", m, n, false);

            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "stone");
            c.waitUntil("the wall is placed", mc -> !mc.level.getBlockState(new BlockPos(x, y + 2, z - 3)).isAir(), 60);
            look(c, n.getX() + 0.5, n.getY() + 0.5, n.getZ() + 0.5);
            sees(c, "behind a wall, never seen", m, n, false);

            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "air");
            c.waitUntil("the node in plain view is shown", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 2, 40);
            c.ctx().waitTicks(8);
            sees(c, "in plain view", m, n, true);
            look(c, x + 0.5, y + 1.6, z + 20);
            sees(c, "looked away, nothing in between", m, n, true);

            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "stone");
            c.waitUntil("the wall is back", mc -> !mc.level.getBlockState(new BlockPos(x, y + 2, z - 3)).isAir(), 60);
            c.ctx().waitTicks(8);
            sees(c, "seen before, now behind a wall", m, n, true);
            if (cheat) {
                set(c, "throughWalls", true);
                c.ctx().waitTicks(8);
                sees(c, "Through Walls on", m, n, true);
                set(c, "throughWalls", false);
                c.ctx().waitTicks(8);
                sees(c, "Through Walls off again", m, n, true);
            }
            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "air");
            c.waitUntil("the node shows again once the wall goes",
                    mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 2, 40);
        } finally {
            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "air");
            block(c, n, "air");
            block(c, m, "air");
            island(c, "Hub", "HUB");
        }
    }

    /** The tracers first, then the shown nodes and drawn boxes: {@code m} always, {@code n} only when {@code both}. */
    private static void sees(Session c, String when, BlockPos m, BlockPos n, boolean both) {
        int box = num(c, "boxFrames"), line = num(c, "tracerFrames");
        c.ctx().waitTicks(5);
        Vec3[] pts = c.onClient(mc -> (Vec3[]) Mod.staticCall(K, "tracerPoints"));
        boolean toN = false, toM = false;
        for (Vec3 t : pts) {
            toN |= t.distanceTo(Vec3.atCenterOf(n)) < 0.1;
            toM |= t.distanceTo(Vec3.atCenterOf(m)) < 0.1;
        }
        c.note(when + ": " + pts.length + " tracers, to the far node " + toN + ", boxes " + num(c, "lastBoxes"));
        c.check(toN == both, when + ": a tracer " + (toN ? "points at" : "is missing for") + " the node");
        c.check(toM && num(c, "tracerFrames") > line, when + ": no tracer to the node in the open");
        c.check(has(nodes(c), n) == both && has(nodes(c), m), when + ": nodes shown " + nodes(c).length);
        c.check(num(c, "boxFrames") > box && num(c, "lastBoxes") == (both ? 2 : 1), when + ": boxes " + num(c, "lastBoxes"));
    }

    /**
     * 1215-endernode-remember: with Through Walls off, both builds. A node found in view stays marked (box drawn through
     * blocks, tracer) at every step while a wall closes in front of it and the look sweeps across it; mined behind the
     * wall it stays, and with the wall gone it still stays while he looks away; it goes once its spot is in sight. A node
     * mined in view goes at once.
     */
    private static void remember(Session c) {
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        BlockPos n = p.offset(0, 2, -11), m = p.offset(10, 2, 1);
        int x = p.getX(), y = p.getY(), z = p.getZ();
        for (BlockPos q : BlockPos.betweenClosed(x - 3, y, z - 11, x + 3, y + 5, z - 3)) {
            if (!air(c, q) || !air(c, m)) {
                c.check(false, "the test spot " + q + " or " + m + " is not air here");
                return;
            }
        }
        try (Settings set = on(c)) {
            set(c, "boxes", true);
            set(c, "tracers", true);
            block(c, n, "end_stone");
            block(c, m, "end_stone");
            c.waitUntil("the test blocks are placed", mc -> !mc.level.getBlockState(n).isAir()
                    && !mc.level.getBlockState(m).isAir(), 60);
            mark(c, m, UP, 5, 5);
            mark(c, n, UP, 5, 5);
            c.waitUntil("both nodes are found in view", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 2, 40);

            // the wall closes one column a step while the look sweeps off the node: the marker never drops or changes.
            // The sweep stays east of north: a look across the yaw seam there is a 360 degree turn to the anticheat.
            for (int i = 0; i < 7; i++) {
                fill(c, x - 3 + i, y, z - 3, x - 3 + i, y + 5, z - 3, "stone");
                look(c, n.getX() + 0.5 + i, n.getY() + 0.5, n.getZ() + 0.5);
                sees(c, "wall step " + i, m, n, true);
            }
            c.check(!air(c, new BlockPos(x, y + 2, z - 3)), "the wall is not there (the steps above would prove nothing)");
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(K, "lastThroughWalls")),
                    "behind the wall the boxes were not drawn through blocks");

            block(c, n, "air");
            c.waitUntil("the node behind the wall is mined", mc -> mc.level.getBlockState(n).isAir(), 60);
            c.ctx().waitTicks(30);
            sees(c, "mined behind the wall, not seen to be gone", m, n, true);
            look(c, x + 0.5, y + 1.6, z + 20);
            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "air");
            c.waitUntil("the wall is gone", mc -> mc.level.getBlockState(new BlockPos(x, y + 2, z - 3)).isAir(), 60);
            c.ctx().waitTicks(30);
            c.check(has(nodes(c), n), "a gone node was dropped while he looked away from it");
            look(c, n.getX() + 0.5, n.getY() + 0.5, n.getZ() + 0.5);
            c.waitUntil("the gone node is dropped once its spot is in sight",
                    mc -> !has((long[]) Mod.staticCall(K, "nodePositions"), n), 20);
            c.ctx().waitTicks(8);
            c.check(num(c, "lastBoxes") == 1 && num(c, "lastTracers") == 1, "after the drop: boxes " + num(c, "lastBoxes")
                    + ", tracers " + num(c, "lastTracers") + " (want 1 and 1)");

            look(c, m.getX() + 0.5, m.getY() + 0.5, m.getZ() + 0.5);
            block(c, m, "air");
            c.waitUntil("a node mined in view is dropped", mc -> ((long[]) Mod.staticCall(K, "nodePositions")).length == 0, 15);
        } finally {
            fill(c, x - 3, y, z - 3, x + 3, y + 5, z - 3, "air");
            block(c, n, "air");
            block(c, m, "air");
            island(c, "Hub", "HUB");
        }
    }

    private static int drawnParticles(Session c) {
        // "SQ <drawn quads> T <emitters>"
        return c.onClient(mc -> Integer.parseInt(mc.particleEngine.countParticles().split(" ")[1]));
    }

    /** How many particles the client's engine gained from one packet of 30 at the spot (old ones are left to die first). */
    private static int burst(Session c, String kind, double x, double y, double z) {
        c.ctx().waitTicks(100);
        int before = drawnParticles(c);
        c.server().command(String.format(Locale.ROOT, "particle %s %.3f %.3f %.3f 0 0 0 0 30 force", kind, x, y, z));
        c.ctx().waitTicks(4);
        return drawnParticles(c) - before;
    }

    /**
     * 1214-endernode-particles (his 12-14 "add an option to hide thier particles"): off, a found node's particles are drawn;
     * on, neither kind is, while the same particles elsewhere (off a plain block) and other offsets still are, and a new node
     * is still found from particles that are being hidden.
     */
    private static void hideParticles(Session c) {
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        // the nodes are beyond 8 blocks: not dropped for silence while old particles die out
        BlockPos a = p.offset(10, 2, 0), b = p.offset(-10, 2, 2), plain = p.offset(0, 2, 4);
        for (BlockPos q : new BlockPos[]{a, b, plain}) {
            if (!air(c, q)) {
                c.check(false, "the test spot " + q + " is not air here");
                return;
            }
        }
        AmbientParticles.off = true;
        try (Settings set = on(c)) {
            set(c, "hideParticles", false);
            for (BlockPos q : new BlockPos[]{a, b, plain}) {
                block(c, q, "end_stone");
            }
            c.waitUntil("the test blocks are placed", mc -> !mc.level.getBlockState(plain).isAir(), 60);
            mark(c, a, UP, 5, 5);
            c.check(has(nodes(c), a), "the node was not found");
            double x = a.getX() + 0.5, y = a.getY() + 1.25, z = a.getZ() + 0.5;
            int dropped = num(c, "hiddenParticles");
            int off = burst(c, "portal", x, y, z);
            c.check(off >= 20 && num(c, "hiddenParticles") == dropped, "switch off: drawn " + off + ", dropped "
                    + (num(c, "hiddenParticles") - dropped));

            set(c, "hideParticles", true);
            c.ctx().waitTicks(2);
            for (String kind : new String[]{"portal", "witch"}) {
                c.check(has(nodes(c), a), "the node went before the " + kind + " burst");
                dropped = num(c, "hiddenParticles");
                int drawn = burst(c, kind, x, y, z);
                c.note(kind + " on the node with the switch on: drawn " + drawn + " of 30");
                c.check(drawn <= 0 && num(c, "hiddenParticles") == dropped + 1, kind + " off the node was drawn: " + drawn);
            }
            dropped = num(c, "hiddenParticles");
            int other = burst(c, "portal", plain.getX() + 0.5, plain.getY() + 1.25, plain.getZ() + 0.5);
            int loose = burst(c, "portal", x, y + 0.4, z);
            c.check(other >= 20 && loose >= 20 && num(c, "hiddenParticles") == dropped,
                    "unrelated particles were hidden: off a plain block " + other + ", above the node " + loose);
            mark(c, b, UP, 5, 5);
            c.check(has(nodes(c), b), "with Hide Node Particles on a new node was not found");
        } finally {
            AmbientParticles.off = false;
            for (BlockPos q : new BlockPos[]{a, b, plain}) {
                block(c, q, "air");
            }
            island(c, "Hub", "HUB");
        }
    }

    private static Vec3[] pathPoints(Session c) {
        return c.onClient(mc -> (Vec3[]) Mod.staticCall(K, "pathPoints"));
    }

    /** Null when every quarter block of the line is a place to stand (feet and head free, a block under the feet). */
    private static String walkable(Session c, Vec3[] pts) {
        return c.onClient(mc -> {
            for (int i = 0; i + 1 < pts.length; i++) {
                double len = pts[i].distanceTo(pts[i + 1]);
                for (double d = 0; d <= len; d += 0.25) {
                    Vec3 v = pts[i].add(pts[i + 1].subtract(pts[i]).scale(len == 0 ? 0 : d / len));
                    BlockPos feet = BlockPos.containing(v.x, v.y, v.z);
                    if (!mc.level.getBlockState(feet).isAir() || !mc.level.getBlockState(feet.above()).isAir()
                            || mc.level.getBlockState(feet.below()).isAir()) {
                        return String.format(Locale.ROOT, "the line is not walkable at %.2f %.2f %.2f", v.x, v.y, v.z);
                    }
                }
            }
            return null;
        });
    }

    private static boolean through(Vec3[] pts, int x, int z) {
        for (int i = 0; i + 1 < pts.length; i++) {
            double len = pts[i].distanceTo(pts[i + 1]);
            for (double d = 0; d <= len; d += 0.25) {
                Vec3 v = pts[i].add(pts[i + 1].subtract(pts[i]).scale(len == 0 ? 0 : d / len));
                if ((int) Math.floor(v.x) == x && (int) Math.floor(v.z) == z) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void fill(Session c, int x0, int y0, int z0, int x1, int y1, int z1, String id) {
        c.server().command("fill " + x0 + " " + y0 + " " + z0 + " " + x1 + " " + y1 + " " + z1 + " " + id);
    }

    /**
     * 1128-endernode-path: on a platform built 20 blocks up (stone, 15 x 7, nothing around it) with a node 10 blocks along
     * it. Path Line off: no search, no line. On (cheat jar): a line from the player to beside the node, every quarter block
     * of it a place to stand, and it is drawn. A wall across the whole platform: no line (never through solid blocks). A
     * door in the wall: the line comes back and goes through the door. Off again: nothing drawn. Both builds.
     */
    private static void path(Session c) {
        BlockPos p = c.onClient(mc -> mc.player.blockPosition());
        Vec3 home = c.onClient(mc -> mc.player.position());
        int x0 = p.getX(), y0 = p.getY() + 20, z0 = p.getZ();
        BlockPos node = new BlockPos(x0 + 10, y0, z0);
        boolean clear = c.onClient(mc -> {
            for (BlockPos q : BlockPos.betweenClosed(x0 - 2, y0 - 1, z0 - 3, x0 + 12, y0 + 2, z0 + 3)) {
                if (!mc.level.getBlockState(q).isAir()) {
                    return false;
                }
            }
            return true;
        });
        if (!clear) {
            c.check(false, "the space 20 blocks over the player is not empty here");
            return;
        }
        try (Settings set = on(c)) {
            fill(c, x0 - 2, y0 - 1, z0 - 3, x0 + 12, y0 - 1, z0 + 3, "stone");
            c.server().command(String.format(Locale.ROOT, "tp @a %.1f %d %.1f", x0 + 0.5, y0, z0 + 0.5));
            c.waitUntil("the player stands on the platform", mc -> mc.player.blockPosition().equals(new BlockPos(x0, y0, z0))
                    && mc.player.onGround() && !mc.level.getBlockState(new BlockPos(x0 + 12, y0 - 1, z0 + 3)).isAir(), 100);
            block(c, node, "end_stone");
            c.waitUntil("the node block is placed", mc -> !mc.level.getBlockState(node).isAir(), 60);
            mark(c, node, UP, 5, 5);
            c.check(has(nodes(c), node), "the node on the platform was not found");

            int searches = num(c, "pathSearches"), frames = num(c, "pathFrames");
            c.ctx().waitTicks(15);
            c.check(num(c, "pathSearches") == searches && pathPoints(c).length == 0, "a path was searched with Path Line off");
            set(c, "path", true);
            c.waitUntil("a line to the node", mc -> ((Vec3[]) Mod.staticCall(K, "pathPoints")).length >= 2, 60);
            Vec3[] pts = pathPoints(c);
            String bad = walkable(c, pts);
            c.check(bad == null, bad);
            Vec3 first = pts[0], last = pts[pts.length - 1];
            c.check(Math.abs(first.x - (x0 + 0.5)) < 1.6 && Math.abs(first.z - (z0 + 0.5)) < 1.6,
                    "the line does not start at the player: " + first);
            c.check(Math.abs(last.x - (node.getX() + 0.5)) < 1.01 && Math.abs(last.z - (node.getZ() + 0.5)) < 1.01,
                    "the line does not end beside the node: " + last);
            c.ctx().waitTicks(10);
            c.note("path frames in 10 ticks: " + (num(c, "pathFrames") - frames) + ", searches so far: "
                    + (num(c, "pathSearches") - searches) + ", corner points: " + pts.length);
            c.check(num(c, "pathFrames") > frames, "Path Line on drew no line");
            int pathWas = c.onClient(mc -> ((Number) Mod.call(Mod.field(K, "CFG"), "num", "pathColor")).intValue());
            set(c, "pathColor", 0xFFCC33AA);
            c.ctx().waitTicks(6);
            float[] drawn = c.onClient(mc -> (float[]) Mod.staticCall(K, "lastPathRgb"));
            c.check(drawn.length == 3 && Math.abs(drawn[0] - 0.8f) < 0.01f && Math.abs(drawn[1] - 0.2f) < 0.01f && Math.abs(drawn[2] - 0xAA / 255f) < 0.01f,
                    "the picked Path Color is not what the path line is drawn with");
            set(c, "pathColor", pathWas);
            int steady = num(c, "pathSearches");
            c.ctx().waitTicks(60);
            c.check(num(c, "pathSearches") == steady, "the path was searched again while nothing changed: "
                    + (num(c, "pathSearches") - steady) + " searches in 60 ticks");

            // a wall across the whole platform, 3 high: no way on foot. Through Walls keeps the node behind it a target.
            set(c, "throughWalls", true);
            fill(c, x0 + 5, y0, z0 - 3, x0 + 5, y0 + 2, z0 + 3, "stone");
            c.waitUntil("no line through the wall", mc -> ((Vec3[]) Mod.staticCall(K, "pathPoints")).length == 0, 80);
            c.ctx().waitTicks(30);
            c.check(pathPoints(c).length == 0, "a line was drawn although the wall closes the platform");
            // a door at one end: the line comes back through it
            fill(c, x0 + 5, y0, z0 + 3, x0 + 5, y0 + 1, z0 + 3, "air");
            c.waitUntil("the line comes back through the door", mc -> ((Vec3[]) Mod.staticCall(K, "pathPoints")).length >= 2, 200);
            pts = pathPoints(c);
            bad = walkable(c, pts);
            c.check(bad == null, bad);
            c.check(through(pts, x0 + 5, z0 + 3), "the line does not go through the door");
            c.check(pts.length >= 3, "a line around the wall has only " + pts.length + " corner points");

            set(c, "path", false);
            c.waitUntil("Path Line off drops the line", mc -> ((Vec3[]) Mod.staticCall(K, "pathPoints")).length == 0, 20);
            frames = num(c, "pathFrames");
            c.ctx().waitTicks(10);
            c.check(num(c, "pathFrames") == frames, "the line was drawn with Path Line off");
        } finally {
            c.server().command(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", home.x, home.y, home.z));
            c.ctx().waitTicks(10);
            fill(c, x0 - 2, y0 - 1, z0 - 3, x0 + 12, y0 + 2, z0 + 3, "air");
            island(c, "Hub", "HUB");
        }
    }

    private static boolean is(float[] c, int rgb) {
        return c.length == 3 && Math.abs(c[0] - ((rgb >> 16) & 255) / 255f) < 0.01f
                && Math.abs(c[1] - ((rgb >> 8) & 255) / 255f) < 0.01f && Math.abs(c[2] - (rgb & 255) / 255f) < 0.01f;
    }

    private static float[] rgb(Session c, String method) {
        return c.onClient(mc -> (float[]) Mod.staticCall(K, method));
    }

    private static int cfgNum(Session c, String key) {
        Object cfg = cfg(c);
        return c.onClient(mc -> ((Number) Mod.call(cfg, "num", key)).intValue());
    }

    private static float alpha(Session c) {
        return c.onClient(mc -> ((Number) Mod.staticCall(K, "lastFillAlpha")).floatValue());
    }

    /**
     * 1128-endernode-style: one node, Highlight Boxes on. Outline (the default) draws only the outline pass in the theme
     * color; Fill only the filled pass at Fill Opacity; Fill + Outline both. A picked Box Color is what the next frames
     * draw with, and Auto (0) goes back to the theme color. Tracer lines are always in the Box Color (no
     * Tracer Color option, doorkeys-tracer-1209). Style, opacity and colors survive a re-read of the file.
     */
    private static void style(Session c) {
        Object cfg = cfg(c);
        String[] keys = {"style", "fillOpacity", "color", "pathColor"};
        int[] was = new int[keys.length];
        for (int i = 0; i < keys.length; i++) {
            was[i] = cfgNum(c, keys[i]);
        }
        BlockPos n1 = c.onClient(mc -> mc.player.blockPosition()).offset(9, 2, 0);
        if (!air(c, n1)) {
            c.check(false, "the test spot " + n1 + " is not air here");
            return;
        }
        final int green = 0xFF33CC66;
        try (Settings set = on(c)) {
            set(c, "style", 0);
            set(c, "fillOpacity", 35);
            set(c, "color", 0);
            set(c, "pathColor", 0);
            block(c, n1, "end_stone");
            c.waitUntil("the test block is placed", mc -> !mc.level.getBlockState(n1).isAir(), 60);
            mark(c, n1, UP, 5, 5);
            c.check(nodes(c).length == 1, "nodes found: " + nodes(c).length + " (want 1)");
            set(c, "boxes", true);
            c.ctx().waitTicks(4);

            int theme = c.onClient(mc -> ((Number) Mod.staticCall(K, "color", "color")).intValue());
            int fill = num(c, "fillFrames"), line = num(c, "outlineFrames");
            c.ctx().waitTicks(10);
            c.check(num(c, "outlineFrames") > line && num(c, "fillFrames") == fill && num(c, "lastStyle") == 0,
                    "Outline: outline frames +" + (num(c, "outlineFrames") - line) + ", fill frames +" + (num(c, "fillFrames") - fill));
            c.check(is(rgb(c, "lastBoxRgb"), theme), "with no Box Color set the boxes are not in the menu theme color");

            set(c, "style", 1);
            c.ctx().waitTicks(4);
            fill = num(c, "fillFrames");
            line = num(c, "outlineFrames");
            c.ctx().waitTicks(10);
            c.check(num(c, "fillFrames") > fill && num(c, "outlineFrames") == line && num(c, "lastStyle") == 1,
                    "Fill: fill frames +" + (num(c, "fillFrames") - fill) + ", outline frames +" + (num(c, "outlineFrames") - line));
            c.check(Math.abs(alpha(c) - 0.35f) < 0.001f, "Fill Opacity 35% drew at " + alpha(c));
            set(c, "fillOpacity", 80);
            c.ctx().waitTicks(6);
            c.check(Math.abs(alpha(c) - 0.8f) < 0.001f, "Fill Opacity 80% drew at " + alpha(c));

            set(c, "style", 2);
            c.ctx().waitTicks(4);
            fill = num(c, "fillFrames");
            line = num(c, "outlineFrames");
            c.ctx().waitTicks(10);
            c.note("Fill + Outline in 10 ticks: fill frames +" + (num(c, "fillFrames") - fill) + ", outline frames +"
                    + (num(c, "outlineFrames") - line));
            c.check(num(c, "fillFrames") > fill && num(c, "outlineFrames") > line && num(c, "lastStyle") == 2,
                    "Fill + Outline did not draw both passes");

            set(c, "color", green);
            c.ctx().waitTicks(6);
            c.check(is(rgb(c, "lastBoxRgb"), green), "the picked Box Color is not what the boxes are drawn with");
            c.check(num(c, "lastBoxes") == 1, "boxes drawn after the color change: " + num(c, "lastBoxes"));

            int frames = num(c, "tracerFrames");
            set(c, "tracers", true);
            c.ctx().waitTicks(12);
            c.check(num(c, "tracerFrames") > frames, "Tracer Lines on drew no line");
            c.check(is(rgb(c, "lastTracerRgb"), green), "the tracer lines are not in the Box Color");

            c.onClient(mc -> Mod.call(cfg, "save"));
            set(c, "style", 0);
            set(c, "fillOpacity", 35);
            set(c, "color", 0);
            c.onClient(mc -> Mod.call(cfg, "load"));
            c.check(cfgNum(c, "style") == 2 && cfgNum(c, "fillOpacity") == 80 && cfgNum(c, "color") == green,
                    "after a re-read of the file: style " + cfgNum(c, "style") + ", opacity " + cfgNum(c, "fillOpacity")
                            + ", color " + Integer.toHexString(cfgNum(c, "color")));
            set(c, "enabled", true);
            set(c, "boxes", true);

            set(c, "color", 0);
            c.ctx().waitTicks(6);
            c.check(is(rgb(c, "lastBoxRgb"), theme), "Auto did not bring the menu theme color back");
        } finally {
            for (int i = 0; i < keys.length; i++) {
                set(c, keys[i], was[i]);
            }
            c.onClient(mc -> Mod.call(cfg, "save"));
            block(c, n1, "air");
            island(c, "Hub", "HUB");
        }
    }
}
