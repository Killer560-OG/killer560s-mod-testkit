package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;

/**
 * 1202-logic-ap-tourtie (mod tourtie-1202): the order of the rooms must not depend on how many trips the Interactive Map
 * had precomputed when it was decided. One walled floor of 16 rooms (a snake: each row opens into the next at one end) with
 * a real WarpGraph warmed on it; 16, 5, 3 and 0 of its trips are known beforehand, as in the five alpha runs, and the order
 * is decided each time. With RoomTour.priceColumn every trip is priced off the graph first. A jar without it decides on the
 * precomputed trips and the straight-line estimate, as it did, and the orders differ. Pure, both jars, off the client thread.
 */
final class TourTie1202Cases {
    private static final String AC = "livemap.autoclear.";
    private static final String TOUR = "autosecret.RoomTour";
    private static final double RANGE = 57.0;
    private static final int FLOOR_Y = 64;
    private static final int HALF = 90;
    private static final int ROOM = 45;
    private static final int STEP = 6;

    private TourTie1202Cases() {
    }

    static void sameOrder(LogicCase c, net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx) throws Exception {
        Class<?> gridI = Mod.cls(AC + "EtherSearch$Grid");
        Class<?> ruleI = Mod.cls(AC + "WarpGraph$LandingRule");
        Class<?> tilesI = Mod.cls(AC + "WarpGraph$Tiles");
        Object grid = proxy(gridI, (name, a) -> name.equals("flags")
                ? wall((int) a[0], (int) a[2]) || pillar((int) a[0], (int) a[1], (int) a[2]) ? 1 << 4 : 9 : null);
        Object rule = proxy(ruleI, (name, a) -> name.equals("ok") ? pillar((int) a[1], (int) a[2], (int) a[3]) : null);
        Object tiles = proxy(tilesI, (name, a) -> switch (name) {
            case "tileOf" -> pillar((int) a[0], (int) a[1], (int) a[2]) ? room((int) a[0], (int) a[2]) : -1;
            case "cellOf" -> Math.abs((int) a[0]) <= HALF && Math.abs((int) a[1]) <= HALF
                    ? room((int) a[0], (int) a[1]) : -1;
            case "count" -> 16;
            default -> null;
        });
        Class<?> wgc = Mod.cls(AC + "WarpGraph");
        Constructor<?> wc = wgc.getDeclaredConstructor(double.class, double.class, int.class, ruleI, int.class, int.class);
        wc.setAccessible(true);
        Object g = wc.newInstance(RANGE, 1.05, 2, rule, FLOOR_Y - 20, FLOOR_Y + 45);
        wgc.getMethod("setTiles", tilesI).invoke(g, tiles);
        Method warm = wgc.getMethod("warm", gridI, Supplier.class, ExecutorService.class, int.class, double.class,
                double.class, double.class, long.class);
        Supplier<Object> grids = () -> grid;
        List<BlockPos> spots = new ArrayList<>();
        for (int r = 0; r < 16; r++) {
            spots.add(spot(r));
        }
        ExecutorService workers = Executors.newFixedThreadPool(2, r -> {
            Thread t = new Thread(r, "tourtie-worker");
            t.setDaemon(true);
            return t;
        });
        try {
            long end = System.nanoTime() + 90_000_000_000L;
            while (System.nanoTime() < end && (boolean) warm.invoke(g, grid, grids, workers, 2,
                    spots.get(0).getX() + 0.5, FLOOR_Y + 1.05, spots.get(0).getZ() + 0.5, 50_000_000L)) {
                // the whole floor
            }
        } finally {
            workers.shutdownNow();
        }
        c.check("the floor graph is warm", (boolean) wgc.getMethod("warmDone").invoke(g));

        // The planner's own warps for every trip: what "precomputed" holds, and what the order must be judged by.
        Class<?> hopC = Mod.cls(AC + "EtherSearch$Hop");
        Class<?> goalC = Mod.cls(AC + "WarpGraph$Goal");
        Method plan = wgc.getMethod("plan", gridI, hopC, goalC, long.class, int.class);
        int n = 15;   // he stands in room 0, the sites are rooms 1-15
        double fixed = (Double) Mod.field(TOUR, "TRIP_FIXED_TICKS");
        double warp = (Double) Mod.field(TOUR, "TICKS_PER_WARP");
        double[][] real = new double[16][16];
        int walled = 0;
        for (int a = 0; a < 16; a++) {
            for (int b = 1; b < 16; b++) {
                if (a == b) {
                    continue;
                }
                List<?> p = (List<?>) plan.invoke(g, grid, hop(hopC, feet(spots.get(a))), goal(goalC, spots.get(b)),
                        Long.MAX_VALUE, 64);
                if (p == null) {
                    c.check("the planner finds every trip", false, "none from room " + a + " to room " + b);
                    return;
                }
                real[a][b] = p.isEmpty() ? 0 : fixed + warp * p.size();
                Vec3 ef = feet(spots.get(a));
                BlockPos et = spots.get(b);
                // the estimate reads the player's warp settings, which live on the client thread
                double est = ctx.computeOnClient(mc -> (Double) Mod.staticCall(TOUR, "estimate", ef, et, null));
                walled += Math.abs(est - real[a][b]) > 1 ? 1 : 0;
            }
        }
        c.check("the walls matter (the estimate is off for a fifth of the trips or more)", walled >= 45,
                walled + " of 225 trips");

        Class<?> siteC = Mod.cls(TOUR + "$Site");
        Constructor<?> site = siteC.getDeclaredConstructors()[0];
        site.setAccessible(true);
        List<Object> sites = new ArrayList<>();
        List<Vec3> starts = new ArrayList<>();
        starts.add(feet(spots.get(0)));
        for (int r = 1; r < 16; r++) {
            sites.add(site.newInstance("Room" + r, spots.get(r), -1, true, feet(spots.get(r)), 1.0, 20.0));
            starts.add(feet(spots.get(r)));
        }
        Method price = null;
        for (Method m : Mod.cls(TOUR).getDeclaredMethods()) {
            if (m.getName().equals("priceColumn")) {
                price = m;
                price.setAccessible(true);
            }
        }
        int[] first = null;
        boolean same = true;
        int wrong = 0;
        double[] lengths = new double[4];
        int[] known = {16, 5, 3, 0};
        for (int run = 0; run < known.length; run++) {
            Mod.staticCall(TOUR, "reset");
            precomputed(real, spots, starts, known[run], 560 + run);
            if (price != null) {
                Method ready = wgc.getMethod("priceReady", gridI);
                c.check("the graph prices trips", (boolean) ready.invoke(g, grid));
                Method labels = wgc.getMethod("labelsTo", goalC, BitSet.class);
                Method landings = wgc.getMethod("landingsFrom", hopC);
                Method warps = wgc.getMethod("warps", hopC, int[].class, goalC, byte[].class);
                for (int s = 0; s < n; s++) {
                    Object to = goal(goalC, spots.get(s + 1));
                    Object f = labels.invoke(g, to, new BitSet());
                    ToIntFunction<Vec3> from = v -> {
                        try {
                            Object h = hop(hopC, v);
                            return (int) warps.invoke(g, h, landings.invoke(g, h), to, f);
                        } catch (ReflectiveOperationException e) {
                            throw new IllegalStateException(e);
                        }
                    };
                    price.invoke(null, starts, s, sites.get(s), from);
                }
            }
            Object m = ctx.computeOnClient(mc -> Mod.staticCall(TOUR, "matrix", starts.get(0), sites, false, null));
            double[] fromHere = (double[]) Mod.call(m, "fromHere");
            double[][] between = (double[][]) Mod.call(m, "between");
            for (int a = 0; a < n; a++) {
                wrong += Math.abs(fromHere[a] - real[0][a + 1]) > warp + 0.01 ? 1 : 0;
                for (int b = 0; b < n; b++) {
                    wrong += a != b && Math.abs(between[a][b] - real[a + 1][b + 1]) > warp + 0.01 ? 1 : 0;
                }
            }
            int[] order = (int[]) Mod.staticCall("autosecret.AutopilotPlanner", "leastTravel", fromHere, between, 3_000_000L);
            double len = real[0][order[0] + 1];
            for (int i = 1; i < n; i++) {
                len += real[order[i - 1] + 1][order[i] + 1];
            }
            lengths[run] = len;
            c.note(known[run] + " trip(s) precomputed: " + Arrays.toString(order) + ", really " + len + " ticks of travel");
            if (first == null) {
                first = order;
            }
            same &= Arrays.equals(first, order);
        }
        Mod.staticCall(TOUR, "reset");
        c.check("the same order however many trips were precomputed", same, Arrays.toString(lengths));
        // One warp: the planner's exact-aim shortcut saves one on some trips, its firm aims cost one on others.
        c.check("every trip is priced within a warp of the planner's own plan", wrong == 0,
                wrong + " price(s) further off over the four runs");
    }

    /** {@code k} of the floor's trips as a finished search leaves them in RoomTour's rows. */
    @SuppressWarnings("unchecked")
    private static void precomputed(double[][] real, List<BlockPos> spots, List<Vec3> starts, int k, long seed)
            throws Exception {
        var cost = (java.util.Map<String, java.util.Map<String, Double>>) Mod.field(TOUR, "COST");
        var leaves = (java.util.Map<String, Vec3>) Mod.field(TOUR, "LEAVES");
        Random rng = new Random(seed);
        for (Vec3 v : starts) {
            leaves.put(key(v), v);
        }
        for (int i = 0; i < k; i++) {
            int a = i % 3 == 0 ? 0 : 1 + rng.nextInt(15);
            int b = 1 + rng.nextInt(15);
            if (a == b) {
                continue;
            }
            BlockPos to = spots.get(b);
            cost.computeIfAbsent(key(starts.get(a)), x -> new java.util.concurrent.ConcurrentHashMap<>())
                    .put("B" + to.getX() + "," + to.getY() + "," + to.getZ(), real[a][b]);
        }
    }

    private static String key(Vec3 v) {
        return (int) Math.floor(v.x) + "," + (int) Math.floor(v.y) + "," + (int) Math.floor(v.z);
    }

    private static Object hop(Class<?> hopC, Vec3 v) throws ReflectiveOperationException {
        Constructor<?> k = hopC.getDeclaredConstructor(double.class, double.class, double.class, int.class, int.class,
                int.class, float.class, float.class);
        k.setAccessible(true);
        return k.newInstance(v.x, v.y, v.z, (int) Math.floor(v.x), (int) Math.floor(v.y), (int) Math.floor(v.z), 0f, 0f);
    }

    private static Object goal(Class<?> goalC, BlockPos p) throws ReflectiveOperationException {
        Object o = goalC.getDeclaredConstructor().newInstance();
        goalC.getField("x").setInt(o, p.getX());
        goalC.getField("y").setInt(o, p.getY());
        goalC.getField("z").setInt(o, p.getZ());
        return o;
    }

    private static Vec3 feet(BlockPos p) {
        return new Vec3(p.getX() + 0.5, p.getY() + 1.05, p.getZ() + 0.5);
    }

    /** The pillar nearest the middle of room {@code r}. */
    private static BlockPos spot(int r) {
        return new BlockPos(snap(-HALF + ROOM * (r % 4) + ROOM / 2), FLOOR_Y, snap(-HALF + ROOM * (r / 4) + ROOM / 2));
    }

    private static int snap(int v) {
        return Math.floorDiv(v + STEP / 2, STEP) * STEP;
    }

    private static int room(int x, int z) {
        return Math.min(3, (x + HALF) / ROOM) + 4 * Math.min(3, (z + HALF) / ROOM);
    }

    /** The walls at -45, 0 and 45: along a row a 7-wide way in the middle of each, between rows one way at alternating ends. */
    private static boolean wall(int x, int z) {
        if (Math.abs(x) > HALF || Math.abs(z) > HALF) {
            return false;
        }
        int r = room(x, z);
        if (Math.floorMod(x + HALF, ROOM) == 0 && Math.abs(x) < HALF) {
            return Math.abs(z - spot(r).getZ()) > 3;
        }
        if (Math.floorMod(z + HALF, ROOM) == 0 && Math.abs(z) < HALF) {
            int above = r / 4 - 1;
            return r % 4 != (above % 2 == 0 ? 3 : 0) || Math.abs(x - spot(r).getX()) > 3;
        }
        return false;
    }

    private static boolean pillar(int x, int y, int z) {
        return y == FLOOR_Y && Math.abs(x) <= HALF && Math.abs(z) <= HALF && Math.floorMod(x, STEP) == 0
                && Math.floorMod(z, STEP) == 0 && !wall(x, z);
    }

    private interface Answer {
        Object of(String method, Object[] args);
    }

    private static Object proxy(Class<?> type, Answer answer) {
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (p, m, a) -> switch (m.getName()) {
            case "hashCode" -> System.identityHashCode(p);
            case "equals" -> p == a[0];
            case "toString" -> type.getSimpleName();
            default -> answer.of(m.getName(), a);
        });
    }
}
