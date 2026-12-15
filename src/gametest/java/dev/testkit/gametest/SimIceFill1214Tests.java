package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * {@code 93-solve-icefill-1214-protect} (mod icefill-overblock-1214, his 12-14 12:58 run: 208 blocked warps, two "Don't move
 * diagonally! Bad!"). He plays the whole room by hand with Etherwarp Protection and Zero Ping Etherwarp on, 150 ms of latency,
 * right clicking every tick at the next spot of the drawn line. As on Hypixel, the first tile of floors 2 and 3 never turns to
 * packed ice. Fails when the room is not crossed, a section breaks, a server tick handles two warps, or a click is refused for any
 * reason but "your last warp has not landed yet", the few ticks a fresh landing turns, or the server's last-tick look.
 */
public final class SimIceFill1214Tests {

    private static final String P = "com.killer560.hub.roomsim.puzzles.SimIceFillPuzzle";
    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.IceFillSolverFeature";

    private SimIceFill1214Tests() {
    }

    /** Set while the case runs: the server puts the first tile of sections 2 and 3 back to ice in the tick the sim marks it. */
    private static volatile boolean entriesStayIce;
    private static boolean hooked;

    private static void hookEntries() {
        if (hooked) return;
        hooked = true;
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!entriesStayIce) return;
            for (int s = 1; s <= 2; s++) {
                BlockPos e;
                try {
                    e = (BlockPos) ModUnderTest.staticCall(P, "entryTile", new Class<?>[]{int.class}, new Object[]{s});
                } catch (AssertionError err) {
                    return;
                }
                if (e != null && server.overworld().getBlockState(e).is(Blocks.PACKED_ICE)) {
                    server.overworld().setBlockAndUpdate(e, Blocks.ICE.defaultBlockState());
                }
            }
        });
    }

    public static final class Protect extends SimPuzzleSolveTests.Base {
        public Protect() {
            super(new SimPuzzleSolveTests.Spec("icefill-1214-protect", "Ice Fill", "setAutoIceFillEnabled",
                    "isAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", SimPuzzleSolveTests.AOTV_SLOT,
                    false, 90, SimPuzzleSolveTests.Approach.NONE, "IceFillSolverFeature.getCurrentPath"));
        }

        /** No auto runs: he plays the room, so nothing ever reads "working". */
        @Override
        boolean workingMayBeInstant() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int breaks0;
                int blocked0;
                int clicks;
                int sent;
                int lastBlocked;
                final Map<String, Integer> refused = new TreeMap<>();
                final Map<String, Integer> wrong = new TreeMap<>();

                @Override
                boolean autoOff() {
                    return true;
                }

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"),
                            "setEtherwarpProtection", true);
                    Object z = ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig");
                    ModUnderTest.set(z, "setEnabled", true);
                    ModUnderTest.set(z, "setDungeonsOnly", false);
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    hookEntries();
                    entriesStayIce = true;
                    ctx.runOnClient(mc -> {
                        SimIceFill1118Tests.watchTicks();
                        dev.testkit.harness.Latency.install(150);
                        mc.options.keyShift.setDown(true);
                    });
                    breaks0 = sim(ctx, "breaks");
                    blocked0 = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "blockedWarps"));
                    lastBlocked = blocked0;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (solvedAt >= 0) return;
                    ctx.runOnClient(this::clickNext);
                }

                @SuppressWarnings("unchecked")
                private void clickNext(Minecraft mc) {
                    if (mc.player == null || mc.level == null) return;
                    mc.options.keyShift.setDown(true);
                    List<Vec3> path = (List<Vec3>) ModUnderTest.staticCall(SOLVER, "getCurrentPath");
                    if (path.isEmpty()) return;
                    List<BlockPos> tiles = (List<BlockPos>) ModUnderTest.staticCall(SOLVER, "pathTiles",
                            new Class<?>[]{List.class}, new Object[]{path});
                    Vec3 feet = mc.player.position();
                    BlockPos here = BlockPos.containing(feet.x, feet.y + 0.01, feet.z);
                    int at = -1;
                    for (int i = 0; i < tiles.size(); i++) {
                        BlockPos p = tiles.get(i);
                        if (p.getX() == here.getX() && p.getZ() == here.getZ() && Math.abs(p.getY() - here.getY()) <= 1) at = i;
                    }
                    // Like a player following the line: the path tile after his own (off it, the first still ice).
                    BlockPos next = null;
                    if (at >= 0) {
                        if (at + 1 >= tiles.size()) return;
                        next = tiles.get(at + 1).below();
                    }
                    for (int j = 0; j < tiles.size() && next == null; j++) {
                        if (mc.level.getBlockState(tiles.get(j).below()).is(Blocks.ICE)) next = tiles.get(j).below();
                    }
                    if (next == null) return;
                    Vec3 d = Vec3.atCenterOf(next).add(0, 0.5, 0).subtract(mc.player.getEyePosition());
                    float want = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
                    float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
                    float now = mc.player.getYRot();
                    float turn = net.minecraft.util.Mth.wrapDegrees(want - now);
                    if (Math.abs(turn) > 0.5f || Math.abs(pitch - mc.player.getXRot()) > 0.5f) {
                        // Crosshair onto the tile this tick, spam clicks from the next (the server has the look by then).
                        mc.player.setYRot(now + turn);
                        mc.player.setXRot(pitch);
                        return;
                    }
                    try {
                        Method m = Minecraft.class.getDeclaredMethod("startUseItem");
                        m.setAccessible(true);
                        m.invoke(mc);
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                    clicks++;
                    int b = (Integer) ModUnderTest.staticCall(SOLVER, "blockedWarps");
                    if (b == lastBlocked) sent++;
                    if (b > lastBlocked) {
                        String v = String.valueOf(ModUnderTest.staticCall(SOLVER, "lastVerdict"));
                        String key = v.replaceAll("-?\\d+, -?\\d+, -?\\d+", "X").replaceAll(" \\(the server still.*", " (last-tick look)");
                        refused.merge(key, b - lastBlocked, Integer::sum);
                        boolean ok = v.contains("your last warp has not landed yet")
                                || v.contains("has not turned to packed ice yet") || v.contains("the server still has last tick's look");
                        if (!ok) wrong.merge(key + " from " + here.toShortString() + " to next " + next.above().toShortString(), 1, Integer::sum);
                        lastBlocked = b;
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    entriesStayIce = false;
                    ctx.runOnClient(mc -> {
                        dev.testkit.harness.Latency.remove();
                        mc.options.keyShift.setDown(false);
                        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"),
                                "setEtherwarpProtection", false);
                    });
                    int broke = sim(ctx, "breaks") - breaks0;
                    String b = SimIceFill1118Tests.bunchedVerdict();
                    if (solvedAt < 0) return "the room was not crossed - refusals " + refused;
                    if (sent < 20) return "only " + sent + " warp(s) went out - nothing measured";
                    if (!refused.containsKey("block: your last warp has not landed yet")) {
                        return "no click was held for a warp still on its way - the protection never acted on the spam";
                    }
                    if (!wrong.isEmpty()) return "correct click(s) refused: " + wrong;
                    if (broke != 0) return "the sim broke a section " + broke + " time(s)";
                    return b;
                }

                @Override
                String summary() {
                    return clicks + " click(s), " + sent + " sent, refused " + refused;
                }
            };
        }
    }

    /**
     * {@code 93-solve-icefill-1214-auto-entry}: Auto Ice Fill under 150 ms with the first tile of sections 2 and 3 kept plain
     * ice, as Hypixel does. Fails when the room is not crossed (the auto waiting on a tile that never turns), a section breaks
     * or a server tick handles two hops; the entry tiles must still be ice at the end, or the case proved nothing.
     */
    public static final class AutoEntry extends SimPuzzleSolveTests.Base {
        public AutoEntry() {
            super(new SimPuzzleSolveTests.Spec("icefill-1214-auto-entry", "Ice Fill", "setAutoIceFillEnabled",
                    "isAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", SimPuzzleSolveTests.AOTV_SLOT,
                    false, 90, SimPuzzleSolveTests.Approach.NONE, "IceFillSolverFeature.getCurrentPath"));
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int breaks0;

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    hookEntries();
                    entriesStayIce = true;
                    ctx.runOnClient(mc -> {
                        SimIceFill1118Tests.watchTicks();
                        dev.testkit.harness.Latency.install(150);
                    });
                    breaks0 = sim(ctx, "breaks");
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    entriesStayIce = false;
                    ctx.runOnClient(mc -> dev.testkit.harness.Latency.remove());
                    String still = ctx.computeOnClient(mc -> {
                        StringBuilder s = new StringBuilder();
                        for (int i = 1; i <= 2; i++) {
                            BlockPos e = (BlockPos) ModUnderTest.staticCall(P, "entryTile", new Class<?>[]{int.class}, new Object[]{i});
                            if (e == null || !mc.level.getBlockState(e).is(Blocks.ICE)) s.append(" ").append(i + 1);
                        }
                        return s.toString();
                    });
                    int broke = sim(ctx, "breaks") - breaks0;
                    if (solvedAt < 0) return "the room was not crossed - the auto stopped on an entry tile that never turns";
                    if (!still.isEmpty()) return "entry tile of section(s)" + still + " turned - the Hypixel case was not played";
                    if (broke != 0) return "the sim broke a section " + broke + " time(s)";
                    return SimIceFill1118Tests.bunchedVerdict();
                }
            };
        }
    }

    private static int sim(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(P, method, new Class<?>[]{}, new Object[]{}));
    }
}
