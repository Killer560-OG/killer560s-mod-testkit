package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1222-sim-trap-pearl-margin: New Trap's pearl node must throw with the look that Hypixel's random throw spread cannot
 * carry into a block. killer560's sessions: 4 of his first throws there struck the underside of the slab ring in the
 * shaft, because the look thrown passed its edge by 1.9 deviations of the spread.
 *
 * <p>The sim's server is a current one and its pearl flies differently, so the case judges the look by a flight of
 * its own: {@link Throw} copies the blocks around the thrower as boxes at the moment the server spawns the pearl, and
 * {@link #fly} flies Hypixel's throw through them (starts 0.16 beside the eye, moves then slows, he is put at the last
 * spot on the way where he fits). That flight reproduces his sessions: with the look he threw, exactly the four throws
 * that missed in his game miss here ({@link #LOGGED} holds the spread of 18 of his first throws, solved from where
 * each put him). The mod is told to pick for Hypixel ({@code PearlAim.legacyForTest}); the sim's own pearl is thrown
 * with its spread removed, so the route plays on.
 *
 * <p>Per rotation: one pearl only, thrown from the node's own point or on the run to it (Hypixel adds none of his
 * movement to a throw), in the route tick the node began, or in the next one when the walk onto it ended
 * sneaking (the look is picked for the standing eye); with the look the server got every one of his 18 logged throws
 * lands, the look is clear of every miss by 2.4 deviations ({@link #CLEAR_FLOOR_TENTHS}) and at most {@link #MISS_MAX} of
 * {@link #DRAWS} random throws miss; and the whole of 1121's New Trap body passes. On the origin jar the four throws that
 * missed in his game miss.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapPearlMargin1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-trap-pearl-margin";
    private static final String PEARL_AIM = "com.killer560.hub.autoroutes.PearlAim";
    /** One deviation of a 1.8 server's throw spread, on each axis of the unit direction. */
    private static final double SIGMA = 0.0075;
    /** The look thrown must be at least this far, in tenths of a deviation, from a throw that misses (his old look: 20). */
    private static final int CLEAR_FLOOR_TENTHS = 24;
    private static final int DRAWS = 4000;
    private static final int MISS_MAX = 40;
    /** The farthest from the node's point a pearl goes on the run; one that is not on the run goes from the point itself. */
    private static final double ON_THE_RUN = 3.0;
    /** The look his game threw with from the node's point, as an offset from the throw's cardinal direction. */
    private static final double HIS_YAW_OFF = 0.4264;
    private static final double HIS_PITCH = -73.6338;
    /** His throws that missed, as 1-based rows of {@link #LOGGED}. */
    private static final String HIS_MISSES = "[3, 4, 5, 8]";
    /** The spread of 18 of his first throws in deviations, on the route's own axes (x to the right of the throw, y up, z back). */
    private static final double[][] LOGGED = {
            {-0.35, -1.21, -0.03}, {-0.57, -0.16, -2.61}, {0.08, -0.34, 2.27}, {0.39, 0.60, 2.18}, {0.80, 2.05, 1.50},
            {-2.32, -0.87, 0.20}, {-0.35, 0.17, 0.08}, {-1.57, 0.20, 2.20}, {-1.31, -0.82, 0.02}, {-0.38, -1.34, -1.13},
            {-0.23, 0.44, 0.94}, {-0.13, -0.74, -0.67}, {0.82, -1.17, 1.34}, {0.94, -0.52, -0.12}, {0.48, -1.49, 2.10},
            {-0.77, 0.04, 0.05}, {-0.75, 0.51, 1.22}, {0.34, 0.19, -1.28}};

    private static final Pattern LOOK = Pattern.compile("Node (#\\d+) USE_ITEM pearl look (-?[\\d.]+) / (-?[\\d.]+):");
    private static final Pattern BEGAN = Pattern.compile("Node (#\\d+) USE_ITEM begins: .* node \\((-?[\\d.]+), (-?[\\d.]+), (-?[\\d.]+)\\).*run tick (\\d+)");
    private static final Pattern USED = Pattern.compile("use sent \\(obvious\\) at tick (\\d+): \\S*PEARL\\S* with body look");
    /** The walk onto the node ended sneaking: the use waits for the packet that lets go. */
    private static final String SHIFT_UP = "waiting for the server to have shift up";
    private static final Pattern CLEAR = Pattern.compile("clear of every block by (-?[\\d.]+) deviation");
    private static final Pattern FLOWN = Pattern.compile("flown in (\\d+) ms");

    private static final List<Throw> THROWS = new CopyOnWriteArrayList<>();
    private static volatile boolean armed;
    private static boolean listening;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        listen();
        boolean hooked = ctx.computeOnClient(mc -> hook(Boolean.TRUE));
        System.out.println("[" + NAME + "] " + (hooked ? "the mod picks its pearl look for Hypixel's throw (PearlAim.legacyForTest)"
                : "this jar has no PearlAim.legacyForTest: its pick is whatever it throws with on every server"));
        dev.testkit.harness.PearlSpread.set(true);
        int floors = 0;
        try {
            for (int rot = 0; rot < 360; rot += 90) {
                long mark = LogTap.mark();
                int before = failures.size();
                THROWS.clear();
                armed = true;
                SimTrapRoutes1121Tests.oneFloor(ctx, failures, "New Trap", rot, SimTrapRoutes1121Tests::body);
                armed = false;
                floors++;
                String played = failures.size() == before ? "route played" : "route FAILED";
                judge(rot, new ArrayList<>(THROWS), LogTap.since(mark), hooked, played, failures);
            }
            if (dev.testkit.harness.PearlSpread.removed == 0) {
                failures.add("no pearl was thrown with the sim's own spread removed: the route never threw");
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            armed = false;
            dev.testkit.harness.PearlSpread.set(false);
            if (hooked) {
                ctx.computeOnClient(mc -> hook(null));
            }
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        System.out.println("[" + NAME + "] " + floors + " New Trap run(s), one per rotation");
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** Sets the mod's test hook on the client thread; false on a jar without it. */
    private static boolean hook(Boolean legacy) {
        try {
            ModUnderTest.staticCall(PEARL_AIM, "legacyForTest", new Class<?>[]{Boolean.class}, new Object[]{legacy});
            return true;
        } catch (AssertionError e) {
            return false;
        }
    }

    private static synchronized void listen() {
        if (listening) {
            return;
        }
        listening = true;
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            // by its name: the constant's holder class differs between the two game versions
            if (armed && entity.tickCount == 0 && entity.getType().getDescriptionId().endsWith(".ender_pearl")
                    && entity instanceof Projectile pearl && pearl.getOwner() instanceof ServerPlayer thrower) {
                THROWS.add(new Throw(level, thrower));
                // Hypixel adds none of his movement to a throw; the sim's server does, and he may throw on the run
                pearl.setDeltaMovement(thrower.getLookAngle().scale(1.5));
            }
        });
    }

    private static void judge(int rot, List<Throw> seen, List<String> log, boolean hooked, String played,
                              List<String> failures) {
        String tag = "rot " + rot + ": ";
        // ---- the mod's own lines: the look it picked, and the route tick of the node and of the use -------------------
        String lookLine = null;
        String nodeTag = null;
        int began = -1;
        int gap = Integer.MIN_VALUE;
        int shiftWait = 0;
        double[] point = null;
        boolean onTheRun = false;
        for (String l : log) {
            Matcher m = LOOK.matcher(l);
            if (m.find()) {
                lookLine = l.substring(m.start());
                nodeTag = m.group(1);
            }
            m = BEGAN.matcher(l);
            if (m.find() && (nodeTag == null || nodeTag.equals(m.group(1)))) {
                began = Integer.parseInt(m.group(5));
                point = new double[]{Double.parseDouble(m.group(2)), Double.parseDouble(m.group(4))};
            }
            onTheRun |= l.contains(" thrown on the run from ");
            if (began >= 0 && gap == Integer.MIN_VALUE && l.contains(SHIFT_UP)) {
                shiftWait = 1;
            }
            m = USED.matcher(l);
            if (m.find() && gap == Integer.MIN_VALUE && began >= 0) {
                gap = Integer.parseInt(m.group(1)) - began;
            }
        }
        if (lookLine == null) {
            failures.add(tag + "no \"pearl look\" line - the aim never acted");
        } else if (hooked && !CLEAR.matcher(lookLine).find()) {
            failures.add(tag + "the pearl look line names no clearance: " + lookLine);
        }
        if (gap == Integer.MIN_VALUE) {
            failures.add(tag + "no \"begins\" and \"use sent\" pair for the pearl node in the log");
        } else if (gap < 0 || gap > shiftWait) {
            failures.add(tag + "the pearl went out " + gap + " route tick(s) after its node began, not in "
                    + (shiftWait == 0 ? "the same tick" : "the tick after the sneak was let go"));
        }
        if (seen.size() != 1) {
            failures.add(tag + seen.size() + " pearl(s) reached the server on this floor, not exactly 1");
        }
        if (seen.isEmpty()) {
            System.out.println("[" + NAME + "] " + tag + played + " | no throw to judge | " + lookLine);
            return;
        }
        // ---- Hypixel's flight of the look the server got ----------------------------------------------------------------
        Throw t = seen.get(0);
        double yc = 90.0 * Math.round(t.yaw / 90.0);
        double rad = Math.toRadians(yc);
        double[] fwd = {-Math.sin(rad), Math.cos(rad)};
        double[] right = {-Math.cos(rad), -Math.sin(rad)};
        double cx = point == null ? Math.floor(t.x) + 0.5 : point[0];
        double cz = point == null ? Math.floor(t.z) + 0.5 : point[1];
        double[] land = {cx + 5 * fwd[0], Math.rint(t.y) + 14, cz + 5 * fwd[1]};
        double off = Math.hypot(t.x - cx, t.z - cz);
        if (off > (onTheRun ? ON_THE_RUN : 0.05)) {
            failures.add(tag + String.format(Locale.ROOT, "the pearl was thrown %.3f off its node's point", off));
        }
        List<Integer> hisMisses = new ArrayList<>();
        List<Integer> misses = new ArrayList<>();
        for (int i = 0; i < LOGGED.length; i++) {
            double[] s = world(LOGGED[i], fwd, right, 1);
            if (!lands(t, fly(t, cx, t.y, cz, yc + HIS_YAW_OFF, HIS_PITCH, s), land)) {
                hisMisses.add(i + 1);
            }
            if (!lands(t, fly(t, t.x, t.y, t.z, t.yaw, t.pitch, s), land)) {
                misses.add(i + 1);
            }
        }
        if (!hisMisses.toString().equals(HIS_MISSES)) {
            failures.add(tag + "the case's flight does not reproduce his sessions: with his look his throws " + hisMisses
                    + " miss here, in his game " + HIS_MISSES + " did");
        }
        if (!misses.isEmpty()) {
            failures.add(tag + misses.size() + " of his " + LOGGED.length + " logged first throws miss with the look thrown "
                    + "(rows " + misses + ")");
        }
        // the nearest spread that misses, in tenths of a deviation, over 400 directions spread evenly on a sphere
        int tenths = lands(t, fly(t, t.x, t.y, t.z, t.yaw, t.pitch, new double[3]), land) ? 60 : 0;
        for (int i = 0; i < 400; i++) {
            double up = 1 - 2 * (i + 0.5) / 400;
            double flat = Math.sqrt(1 - up * up);
            double[] dir = {flat * Math.cos(i * 2.399963), up, flat * Math.sin(i * 2.399963)};
            for (int n = 1; n < tenths; n++) {
                double r = n * 0.1;
                if (!lands(t, fly(t, t.x, t.y, t.z, t.yaw, t.pitch, new double[]{dir[0] * r, dir[1] * r, dir[2] * r}), land)) {
                    tenths = n;
                }
            }
        }
        double clear = tenths / 10.0;
        if (tenths < CLEAR_FLOOR_TENTHS) {
            failures.add(tag + String.format(Locale.ROOT, "the look thrown is %.1f deviation(s) from a throw that misses, "
                    + "under %.1f", clear, CLEAR_FLOOR_TENTHS / 10.0));
        }
        Random rnd = new Random(1222);
        int random = 0;
        int wide = 0;
        for (int i = 0; i < DRAWS; i++) {
            double[] s = {rnd.nextGaussian(), rnd.nextGaussian(), rnd.nextGaussian()};
            random += lands(t, fly(t, t.x, t.y, t.z, t.yaw, t.pitch, world(s, fwd, right, 1)), land) ? 0 : 1;
            wide += lands(t, fly(t, t.x, t.y, t.z, t.yaw, t.pitch, world(s, fwd, right, 1.4)), land) ? 0 : 1;
        }
        if (random > MISS_MAX) {
            failures.add(tag + random + " of " + DRAWS + " random throws miss with the look thrown, over " + MISS_MAX);
        }
        Matcher flown = lookLine == null ? null : FLOWN.matcher(lookLine);
        System.out.println(String.format(Locale.ROOT, "[%s] %s%s | thrown %.3f / %.3f from (%.3f, %.2f, %.3f), %.3f off "
                        + "the node's point, %d route tick(s) after the node began (%d for the sneak) | his %d logged throws: "
                        + "%d land (his own look: %d) | clear of every miss by %.1f deviation(s) | random throws that miss: "
                        + "%d of %d, %d at 1.4 times the spread up and along | pick %s ms | %s", NAME, tag, played, t.yaw,
                t.pitch, t.x, t.y, t.z, off, gap, shiftWait, LOGGED.length, LOGGED.length - misses.size(),
                LOGGED.length - hisMisses.size(), clear, random, DRAWS, wide,
                flown != null && flown.find() ? flown.group(1) : "?", lookLine));
    }

    /** A spread on the route's axes turned onto the world's; {@code stretch} widens it up and along the throw. */
    private static double[] world(double[] s, double[] fwd, double[] right, double stretch) {
        return new double[]{s[0] * right[0] - s[2] * stretch * fwd[0], s[1] * stretch, s[0] * right[1] - s[2] * stretch * fwd[1]};
    }

    /** Where a 1.8 server puts him for one throw from feet (px, py, pz), or null when it strikes nothing or he fits nowhere. */
    private static double[] fly(Throw t, double px, double py, double pz, double yaw, double pitch, double[] spread) {
        double ry = Math.toRadians(yaw);
        double rp = Math.toRadians(pitch);
        double[] v = {(-Math.sin(ry) * Math.cos(rp) + spread[0] * SIGMA) * 1.5, (-Math.sin(rp) + spread[1] * SIGMA) * 1.5,
                (Math.cos(ry) * Math.cos(rp) + spread[2] * SIGMA) * 1.5};
        double[][] way = new double[81][];
        way[0] = new double[]{px - Math.cos(ry) * 0.16, py + 1.62 - 0.1, pz - Math.sin(ry) * 0.16};
        for (int n = 1; n <= 80; n++) {
            double[] pos = way[n - 1];
            double[] next = {pos[0] + v[0], pos[1] + v[1], pos[2] + v[2]};
            if (t.strikes(pos, next)) {
                for (int k = n - 1; k >= 0; k--) {
                    if (t.fits(way[k])) {
                        return way[k];
                    }
                }
                return null;
            }
            way[n] = next;
            v[0] *= 0.99;
            v[1] = v[1] * 0.99 - 0.03;
            v[2] *= 0.99;
        }
        return null;
    }

    /** He is put at {@code spot} and drops: true when the first floor under his box is the landing node's, near it. */
    private static boolean lands(Throw t, double[] spot, double[] land) {
        if (spot == null) {
            return false;
        }
        double floor = t.floorUnder(spot);
        return Math.abs(floor - land[1]) <= 0.6 && Math.hypot(spot[0] - land[0], spot[2] - land[2]) <= 3.0;
    }

    /** One pearl thrown on the sim's server: where from, with what look, and the blocks around it as boxes. */
    private static final class Throw {
        private static final int REACH = 9;
        private static final int WIDE = 2 * REACH + 1;
        private static final int TALL = 26;
        final double x;
        final double y;
        final double z;
        final float yaw;
        final float pitch;
        private final int ox;
        private final int oy;
        private final int oz;
        /** Per block, its collision boxes as min x, y, z and max x, y, z in world coordinates; null where there is none. */
        private final double[][] cells = new double[WIDE * WIDE * TALL][];

        Throw(ServerLevel level, Entity thrower) {
            x = thrower.getX();
            y = thrower.getY();
            z = thrower.getZ();
            yaw = thrower.getYRot();
            pitch = thrower.getXRot();
            ox = (int) Math.floor(x) - REACH;
            oy = (int) Math.floor(y) - 2;
            oz = (int) Math.floor(z) - REACH;
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (int i = 0; i < cells.length; i++) {
                at.set(ox + i % WIDE, oy + i / (WIDE * WIDE), oz + i / WIDE % WIDE);
                VoxelShape shape = level.getBlockState(at).getCollisionShape(level, at);
                if (shape.isEmpty()) {
                    continue;
                }
                List<AABB> boxes = shape.toAabbs();
                double[] b = new double[boxes.size() * 6];
                for (int k = 0; k < boxes.size(); k++) {
                    AABB box = boxes.get(k);
                    b[6 * k] = at.getX() + box.minX;
                    b[6 * k + 1] = at.getY() + box.minY;
                    b[6 * k + 2] = at.getZ() + box.minZ;
                    b[6 * k + 3] = at.getX() + box.maxX;
                    b[6 * k + 4] = at.getY() + box.maxY;
                    b[6 * k + 5] = at.getZ() + box.maxZ;
                }
                cells[i] = b;
            }
        }

        private double[] boxes(int bx, int by, int bz) {
            int dx = bx - ox;
            int dy = by - oy;
            int dz = bz - oz;
            return dx < 0 || dx >= WIDE || dz < 0 || dz >= WIDE || dy < 0 || dy >= TALL ? null
                    : cells[dx + WIDE * (dz + WIDE * dy)];
        }

        /** The segment p to q enters or touches a block's box. */
        boolean strikes(double[] p, double[] q) {
            for (int bx = fl(Math.min(p[0], q[0])); bx <= fl(Math.max(p[0], q[0])); bx++) {
                for (int by = fl(Math.min(p[1], q[1])); by <= fl(Math.max(p[1], q[1])); by++) {
                    for (int bz = fl(Math.min(p[2], q[2])); bz <= fl(Math.max(p[2], q[2])); bz++) {
                        double[] b = boxes(bx, by, bz);
                        for (int k = 0; b != null && k < b.length; k += 6) {
                            double t0 = 0;
                            double t1 = 1;
                            boolean in = true;
                            for (int a = 0; a < 3 && in; a++) {
                                double d = q[a] - p[a];
                                if (Math.abs(d) < 1e-12) {
                                    in = p[a] >= b[k + a] && p[a] <= b[k + 3 + a];
                                } else {
                                    double ta = (b[k + a] - p[a]) / d;
                                    double tb = (b[k + 3 + a] - p[a]) / d;
                                    t0 = Math.max(t0, Math.min(ta, tb));
                                    t1 = Math.min(t1, Math.max(ta, tb));
                                    in = t0 <= t1;
                                }
                            }
                            if (in) {
                                return true;
                            }
                        }
                    }
                }
            }
            return false;
        }

        /** His standing box (0.6 wide, 1.8 tall) with its feet at {@code spot} touches no block. */
        boolean fits(double[] spot) {
            double e = 1e-7;
            for (int bx = fl(spot[0] - 0.3); bx <= fl(spot[0] + 0.3); bx++) {
                for (int by = fl(spot[1]); by <= fl(spot[1] + 1.8); by++) {
                    for (int bz = fl(spot[2] - 0.3); bz <= fl(spot[2] + 0.3); bz++) {
                        double[] b = boxes(bx, by, bz);
                        for (int k = 0; b != null && k < b.length; k += 6) {
                            if (spot[0] - 0.3 < b[k + 3] - e && spot[0] + 0.3 > b[k] + e && spot[1] < b[k + 4] - e
                                    && spot[1] + 1.8 > b[k + 1] + e && spot[2] - 0.3 < b[k + 5] - e && spot[2] + 0.3 > b[k + 2] + e) {
                                return false;
                            }
                        }
                    }
                }
            }
            return true;
        }

        /** The top of the first block his box comes down on from {@code spot}; NaN when none is in the copied blocks. */
        double floorUnder(double[] spot) {
            double e = 1e-7;
            for (int by = fl(spot[1]); by >= oy; by--) {
                double top = Double.NaN;
                for (int bx = fl(spot[0] - 0.3); bx <= fl(spot[0] + 0.3); bx++) {
                    for (int bz = fl(spot[2] - 0.3); bz <= fl(spot[2] + 0.3); bz++) {
                        double[] b = boxes(bx, by, bz);
                        for (int k = 0; b != null && k < b.length; k += 6) {
                            if (spot[0] - 0.3 < b[k + 3] - e && spot[0] + 0.3 > b[k] + e && spot[2] - 0.3 < b[k + 5] - e
                                    && spot[2] + 0.3 > b[k + 2] + e && b[k + 4] <= spot[1] + 1e-6
                                    && !(b[k + 4] <= top)) {
                                top = b[k + 4];
                            }
                        }
                    }
                }
                if (!Double.isNaN(top)) {
                    return top;
                }
            }
            return Double.NaN;
        }

        private static int fl(double v) {
            return (int) Math.floor(v);
        }
    }
}
