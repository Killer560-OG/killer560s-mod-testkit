package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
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
 * </ul>
 */
final class HxEnderNode1128Cases {

    private static final String K = "endernodes.EnderNodes";
    private static final int DOWN = 0, UP = 1, EAST = 5;

    private HxEnderNode1128Cases() {
    }

    static void register(Session s) {
        s.test("1128-endernode-detect", HxEnderNode1128Cases::detect);
        s.test("1128-endernode-render", HxEnderNode1128Cases::render);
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
        for (String key : new String[]{"enabled", "boxes", "debug", "throughWalls", "tracers"}) {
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

    /** {@code portal} portal and {@code witch} witch particles a quarter block off {@code face} of the block. */
    private static void mark(Session c, BlockPos b, int face, int portal, int witch) {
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
            // particles stop: the near one goes (3 s + the once-a-second sweep), the far one is kept
            c.waitUntil("the near node whose particles stopped is dropped",
                    mc -> !has((long[]) Mod.staticCall(K, "nodePositions"), b), 120);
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
            c.check(!c.onClient(mc -> (Boolean) Mod.staticCall(K, "lastThroughWalls")),
                    "the boxes were drawn through walls with Through Walls off");
            c.check(num(c, "tracerFrames") == line, "tracers were drawn with only Highlight Boxes on");

            set(c, "throughWalls", true);
            c.ctx().waitTicks(10);
            boolean thru = c.onClient(mc -> (Boolean) Mod.staticCall(K, "lastThroughWalls"));
            c.check(thru == cheat, cheat ? "Through Walls on did not draw the boxes through walls"
                    : "a legit jar drew the boxes through walls");
            set(c, "throughWalls", false);

            set(c, "boxes", false);
            c.ctx().waitTicks(3);
            box = num(c, "boxFrames");
            set(c, "tracers", true);
            c.ctx().waitTicks(12);
            c.check(num(c, "boxFrames") == box, "boxes were drawn with only Tracer Lines on");
            if (cheat) {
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
            } else {
                c.check(num(c, "tracerFrames") == line, "a legit jar drew tracer lines");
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
}
