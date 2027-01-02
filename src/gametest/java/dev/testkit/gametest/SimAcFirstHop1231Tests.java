package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-ac-firsthop-*</b> (mod firsthop-reaim-1231). A trip planned ahead from a landing 0.05 up, flown once he has
 * settled: the planned look then lands short of its block. {@code settle}: two posts leave a slit onto the block, between the
 * sample points, which only the fine aim finds, so that warp must go at once. {@code blocked}: a low wall hides the block
 * from the settled eye, so the trip is planned anew. {@code plain}: planned from exactly where he stands, as before.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcFirstHop1231Tests implements FabricClientGameTest {

    private static final String SETTLE = "1231-sim-ac-firsthop-settle";
    private static final String BLOCKED = "1231-sim-ac-firsthop-blocked";
    private static final String PLAIN = "1231-sim-ac-firsthop-plain";

    enum Kind { SETTLE, BLOCKED, PLAIN }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, SETTLE, (c, f, n) -> flight(c, f, n, Kind.SETTLE));
        SimAcAudit1216Kit.run(ctx, BLOCKED, (c, f, n) -> flight(c, f, n, Kind.BLOCKED));
        SimAcAudit1216Kit.run(ctx, PLAIN, (c, f, n) -> flight(c, f, n, Kind.PLAIN));
    }

    private static void flight(ClientGameTestContext ctx, List<String> failures, String name, Kind kind) {
        Vec3 base = ctx.computeOnClient(mc -> mc.player.position());
        int x = (int) Math.floor(base.x);
        int y = (int) Math.floor(base.y) + 40;
        int z = (int) Math.floor(base.z);
        int edge = z;   // the far face of the wall
        List<BlockPos> stone = new ArrayList<>();
        if (kind == Kind.SETTLE) {
            for (int dy = 0; dy < 2; dy++) {
                stone.add(new BlockPos(x - 1, y + dy, z + POST_NEAR));
                stone.add(new BlockPos(x, y + dy, z + POST_FAR));
            }
        } else {
            for (int dx = -3; dx <= 3; dx++) {
                stone.add(new BlockPos(x + dx, y, edge - 1));
            }
        }
        platform(ctx, x, y, z, stone);
        Object[] way = null;
        Vec3 at = null;
        if (kind == Kind.SETTLE) {
            double[] fit = ctx.computeOnClient(mc -> slit((f, fz) -> new Vec3(x + f, y, z + fz),
                    d -> new BlockPos(x - 1, y - 1, z + d), name));
            if (fit != null) {
                place(ctx, new Vec3(x + fit[0], y, z + fit[1]));
                at = ctx.computeOnClient(mc -> mc.player.position());
                Vec3 here = at;
                way = ctx.computeOnClient(mc -> look(here, here.add(0, 0.05, 0),
                        new BlockPos(x - 1, y - 1, z + (int) fit[2]), kind, name, true));
            }
        } else {
            for (double w : kind == Kind.PLAIN ? new double[]{0.5} : new double[]{-0.1, -0.3}) {
                double back = ctx.computeOnClient(mc -> (FAR - w) * (eyeHeight() - 1));
                place(ctx, new Vec3(x + 0.5, y, edge - back));
                at = ctx.computeOnClient(mc -> mc.player.position());
                Vec3 here = at;
                way = ctx.computeOnClient(mc -> look(here, kind == Kind.PLAIN ? here : here.add(0, 0.05, 0),
                        new BlockPos(x, y - 1, edge + FAR - 1), kind, name, true));
                if (way != null) {
                    break;
                }
            }
        }
        if (way == null) {
            failures.add("setup: no stand on the platform gives kind " + kind);
            return;
        }
        Vec3 from = kind == Kind.PLAIN ? at : at.add(0, 0.05, 0);
        Vec3 stood = at;
        Object[] found = way;
        BlockPos goal = (BlockPos) found[0];
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        int replans = replans(ctx);
        PacketWatch.start();
        ctx.runOnClient(mc -> go(from, goal, (Float) found[1], (Float) found[2], done));
        int firstUse = -1;
        int ticks = 0;
        while (ticks < 100 && done.get() == null) {
            ctx.waitTicks(1);
            ticks++;
            if (firstUse < 0 && PacketWatch.itemUses() > 0) {
                firstUse = ticks;
            }
        }
        PacketWatch.stop();
        replans = replans(ctx) - replans;
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        String line = String.format(Locale.US, "%s: from %s, planned from %s onto %s (%.1f off), yaw %.2f pitch %.2f:"
                        + " first warp on tick %d, done %s on tick %d, %d use(s), planned again %d, at %s", kind, stood, from,
                goal.toShortString(), Vec3.atCenterOf(goal).distanceTo(stood), found[1], found[2], firstUse, done.get(), ticks,
                PacketWatch.itemUses(), replans, end);
        System.out.println("[" + name + "] " + line);
        for (String l : LogTap.since(mark)) {
            if (l.contains("[Path]")) {
                System.out.println("[" + name + "]   " + l.substring(l.indexOf("[Path]")));
            }
        }
        if (LogTap.since(mark).stream().noneMatch(l -> l.contains("planned ahead"))) {
            failures.add("setup: the path planned ahead was never run: " + line);
        }
        if (kind != Kind.BLOCKED && (done.get() == null || BlockPos.containing(end).below().distManhattan(goal) > 1)) {
            failures.add("he did not get to the goal: " + line);
        }
        if (kind == Kind.BLOCKED) {
            // No floor graph up here, so the new search may find no way: only that it was planned anew, nothing sent.
            if (replans != 1 || PacketWatch.itemUses() != 0) {
                failures.add("a landing out of sight was not planned again: " + line);
            }
        } else if (replans != 0 || PacketWatch.itemUses() != 1) {
            failures.add("the first warp was thrown away and planned again: " + line);
        } else {
            // The same hop from the same spot, planned from exactly there: the warp must go on the same tick.
            place(ctx, stood);
            Object[] exact = ctx.computeOnClient(mc -> look(stood, stood, goal, Kind.PLAIN, name, true));
            if (exact == null) {
                failures.add("setup: no look planned from where he stands: " + line);
                return;
            }
            AtomicReference<String> again = new AtomicReference<>();
            PacketWatch.start();
            ctx.runOnClient(mc -> go(stood, goal, (Float) exact[1], (Float) exact[2], again));
            int control = -1;
            for (int t = 1; t <= 100 && again.get() == null; t++) {
                ctx.waitTicks(1);
                if (control < 0 && PacketWatch.itemUses() > 0) {
                    control = t;
                }
            }
            PacketWatch.stop();
            System.out.println("[" + name + "] first warp on tick " + firstUse + ", planned from the exact spot tick " + control);
            if (control < 0 || firstUse > control) {
                failures.add("the first warp went late, exact spot tick " + control + ": " + line);
            }
        }
    }

    /** How far past the wall's far face the target block ends. */
    private static final int FAR = 12;
    /** The two posts' rows past the stand's block: the near one's column is left of him, the far one's is his own. */
    static final int POST_NEAR = 3;
    static final int POST_FAR = 9;

    /**
     * Client thread. A stand behind the posts ({@code f} right of the far post's left face, {@code fz} into its block) and a
     * target row where the settle case holds: {f, fz, row}; null when none. The block shows through a slit 1.4 f wide.
     */
    static double[] slit(java.util.function.BiFunction<Double, Double, Vec3> stand, java.util.function.IntFunction<BlockPos> row,
                         String name) {
        for (int d = 10; d <= 13; d++) {
            for (double fz = 0.05; fz < 1; fz += 0.1) {
                for (double f : new double[]{0.08, 0.06, 0.1, 0.05, 0.12}) {
                    Vec3 at = stand.apply(f, fz);
                    if (look(at, at.add(0, 0.05, 0), row.apply(d), Kind.SETTLE, name, false) != null) {
                        return new double[]{f, fz, d};
                    }
                }
            }
        }
        return null;
    }

    private static double eyeHeight() {
        return (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
    }

    private static Object aim(Vec3 eye, BlockPos goal, double dist, float yaw, float pitch) {
        return ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "reaim", new Class<?>[]{Vec3.class, BlockPos.class,
                double.class, float.class, float.class}, new Object[]{eye, goal, dist, yaw, pitch});
    }

    /** Client thread. The look from {@code from} onto {@code goal} when it fits {@code kind} from {@code at}: {block, yaw,
     *  pitch}; else null. */
    static Object[] look(Vec3 at, Vec3 from, BlockPos goal, Kind kind, String name, boolean log) {
        double range = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "hopRange", new Class<?>[]{},
                new Object[]{});
        Vec3 eye = at.add(0, eyeHeight(), 0);
        Vec3 high = from.add(0, eyeHeight(), 0);
        Vec3 d = new Vec3(goal.getX() + 0.5, goal.getY() + 1, goal.getZ() + 0.5).subtract(high);
        Object planned = aim(high, goal, range + 1.0, (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) Math.toDegrees(Math.atan2(-d.y, d.horizontalDistance())));
        if (planned == null) {
            if (log) {
                System.out.println("[" + name + "] " + kind + ": " + goal.toShortString() + " not seen from " + from);
            }
            return null;
        }
        float yaw = (Float) ModUnderTest.call(planned, "yaw", new Class<?>[]{}, new Object[]{});
        float pitch = (Float) ModUnderTest.call(planned, "pitch", new Class<?>[]{}, new Object[]{});
        boolean lands = goal.equals(landing(eye, yaw, pitch));
        boolean coarse = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                BlockPos.class, double.class}, new Object[]{eye, goal, range + 1.0}) != null;
        boolean fine = aim(eye, goal, range + 1.0, yaw, pitch) != null;
        boolean fits = switch (kind) {
            case SETTLE -> !lands && !coarse && fine;
            case BLOCKED -> !lands && !coarse && !fine;
            case PLAIN -> lands;
        };
        if (log || fits) {
            System.out.println("[" + name + "] " + kind + ": from " + at + " onto " + goal.toShortString()
                    + ": planned look lands " + lands + ", sample points " + coarse + ", fine aim " + fine);
        }
        return fits ? new Object[]{goal, yaw, pitch} : null;
    }

    /** A stone floor under {@code y} with air over it, and {@code extra} stone on it. */
    private static void platform(ClientGameTestContext ctx, int x, int y, int z, List<BlockPos> extra) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (int bx = x - 4; bx <= x + 4; bx++) {
                    for (int bz = z - 10; bz <= z + FAR + 4; bz++) {
                        for (int by = y - 1; by <= y + 5; by++) {
                            BlockPos p = new BlockPos(bx, by, bz);
                            server.overworld().setBlockAndUpdate(p,
                                    (by == y - 1 || extra.contains(p) ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                        }
                    }
                }
            });
        });
        ctx.waitFor(mc -> extra.stream().allMatch(p -> mc.level.getBlockState(p).is(Blocks.STONE)), 200);
        ctx.waitTicks(20);
    }

    private static void place(ClientGameTestContext ctx, Vec3 feet) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            java.util.UUID me = mc.player.getUUID();
            server.execute(() -> server.getPlayerList().getPlayer(me).teleportTo(server.overworld(), feet.x, feet.y,
                    feet.z, java.util.Set.of(), 0f, 0f, false));
        });
        ctx.waitFor(mc -> mc.player.onGround() && mc.player.position().distanceTo(feet) < 0.1, 200);
        ctx.waitTicks(20);
    }

    private static BlockPos landing(Vec3 eye, float yaw, float pitch) {
        Object hit = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherPos", new Class<?>[]{Vec3.class, float.class,
                float.class, double.class}, new Object[]{eye, yaw, pitch, 61.0});
        return (Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{})
                ? (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{}) : null;
    }

    static int replans(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "firstHopReplans"));
    }

    /** Client thread: a one-warp path planned ahead from {@code from}, then asked for. */
    static void go(Vec3 from, BlockPos goal, float yaw, float pitch, AtomicReference<String> done) {
        Object node;
        try {
            var ctor = Class.forName(SimAcAudit1216Kit.NODE).getDeclaredConstructor(double.class, double.class,
                    double.class, BlockPos.class, float.class, float.class);
            ctor.setAccessible(true);
            node = ctor.newInstance(from.x, from.y, from.z, BlockPos.containing(from), yaw, pitch);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "offerPreplan", new Class<?>[]{Vec3.class, BlockPos.class,
                int.class, boolean.class, List.class}, new Object[]{from, goal, -1, false, List.of(node)});
        ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                new Object[]{goal, (Runnable) () -> done.set("done")});
    }
}
