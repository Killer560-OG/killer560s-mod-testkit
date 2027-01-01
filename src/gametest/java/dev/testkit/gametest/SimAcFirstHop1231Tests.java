package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1231-sim-ac-firsthop-*</b> (mod firsthop-reaim-1231). A trip planned ahead from a landing 0.05 up, flown once he has
 * settled. A low wall hides the far floor up to its target block, of which only a strip {@code w} wide shows over the wall:
 * the planned look hits the wall from where he stands. {@code settle}: the strip is too narrow for the sample points but the
 * fine aim finds it, so that warp must go at once. {@code blocked}: nothing of the block shows, so the trip is planned
 * anew. {@code plain}: planned from exactly where he stands, as before.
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
        int edge = (int) Math.floor(base.z);   // the far face of the wall
        platform(ctx, x, y, edge);
        Object[] way = null;
        Vec3 at = null;
        for (double w : widths(kind)) {
            Vec3 stand = new Vec3(x + 0.5, y, edge - back(w));
            place(ctx, stand);
            at = ctx.computeOnClient(mc -> mc.player.position());
            Vec3 here = at;
            way = ctx.computeOnClient(mc -> look(here, kind == Kind.PLAIN ? here : here.add(0, 0.05, 0),
                    new BlockPos(x, y - 1, edge + FAR - 1), kind, name));
            if (way != null) {
                break;
            }
        }
        if (way == null) {
            failures.add("setup: no stand behind the wall gives kind " + kind);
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
        if (done.get() == null || BlockPos.containing(end).below().distManhattan(goal) > 1) {
            failures.add("he did not get to the goal: " + line);
        }
        if (kind == Kind.BLOCKED) {
            if (replans != 1) {
                failures.add("a landing out of sight was not planned again: " + line);
            }
        } else if (replans != 0 || PacketWatch.itemUses() != 1) {
            failures.add("the first warp was thrown away and planned again: " + line);
        } else if (firstUse > 2) {
            failures.add("the first warp went late: " + line);
        }
    }

    /** How far past the wall's far face the target block ends. */
    static final int FAR = 12;

    /** The strip widths (seen from where he stands) tried for {@code kind}, first fit taken. */
    static double[] widths(Kind kind) {
        return switch (kind) {
            case SETTLE -> new double[]{0.04, 0.03, 0.06, 0.02, 0.09, 0.012, 0.12};
            case BLOCKED -> new double[]{-0.1, -0.3};
            case PLAIN -> new double[]{0.5};
        };
    }

    /** How far behind the wall's far face he stands for {@code w} of the target block to show over its 1-block top. */
    static double back(double w) {
        return (FAR - w) * (eyeHeight() - 1);
    }

    private static double eyeHeight() {
        return (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "eyeHeight", new Class<?>[]{boolean.class},
                new Object[]{true});
    }

    /** Client thread. The look from {@code from} onto {@code goal} when it fits {@code kind} from {@code at}: {block, yaw,
     *  pitch}; else null. */
    static Object[] look(Vec3 at, Vec3 from, BlockPos goal, Kind kind, String name) {
        double range = (Double) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "hopRange", new Class<?>[]{},
                new Object[]{});
        Vec3 eye = at.add(0, eyeHeight(), 0);
        Object planned = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                BlockPos.class, double.class}, new Object[]{from.add(0, eyeHeight(), 0), goal, range + 1.0});
        if (planned == null) {
            System.out.println("[" + name + "] " + kind + ": " + goal.toShortString() + " not seen from " + from);
            return null;
        }
        float yaw = (Float) ModUnderTest.call(planned, "yaw", new Class<?>[]{}, new Object[]{});
        float pitch = (Float) ModUnderTest.call(planned, "pitch", new Class<?>[]{}, new Object[]{});
        boolean lands = goal.equals(landing(eye, yaw, pitch));
        boolean coarse = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                BlockPos.class, double.class}, new Object[]{eye, goal, range + 1.0}) != null;
        boolean fine = ModUnderTest.staticCall(SimAcAudit1216Kit.TP, "reaim", new Class<?>[]{Vec3.class, BlockPos.class,
                double.class, float.class, float.class}, new Object[]{eye, goal, range + 1.0, yaw, pitch}) != null;
        System.out.println("[" + name + "] " + kind + ": from " + at + " onto " + goal.toShortString()
                + ": planned look lands " + lands + ", sample points " + coarse + ", fine aim " + fine);
        boolean fits = switch (kind) {
            case SETTLE -> !lands && !coarse && fine;
            case BLOCKED -> !lands && !coarse && !fine;
            case PLAIN -> lands;
        };
        return fits ? new Object[]{goal, yaw, pitch} : null;
    }

    /** A stone floor under {@code y} with air over it and a wall one high across it, its far face at {@code edge}. */
    private static void platform(ClientGameTestContext ctx, int x, int y, int edge) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                for (int bx = x - 3; bx <= x + 3; bx++) {
                    for (int bz = edge - 10; bz <= edge + FAR + 3; bz++) {
                        for (int by = y - 1; by <= y + 5; by++) {
                            boolean stone = by == y - 1 || by == y && bz == edge - 1;
                            server.overworld().setBlockAndUpdate(new BlockPos(bx, by, bz),
                                    (stone ? Blocks.STONE : Blocks.AIR).defaultBlockState());
                        }
                    }
                }
            });
        });
        BlockPos wall = new BlockPos(x, y, edge - 1);
        ctx.waitFor(mc -> mc.level.getBlockState(wall).is(Blocks.STONE), 200);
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
