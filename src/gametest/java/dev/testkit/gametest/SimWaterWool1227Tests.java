package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/**
 * waterboard-presolve-1227: Hypixel shuts three of the five doors 0 to 0.6 s after he enters. The top wool of all three comes in one update, the
 * pistons under it settle about 3 ticks later (81 of his visits, logger sessions). The solver has to have its clicks up within a tick of the first
 * update, and Auto Water Board must not click a lever before the last piston is still.
 * <ul>
 *   <li>93-solve-waterboard-woolwarp1227: the diamond lever is first, a warp away: the clicks are up before the doors are still.</li>
 *   <li>93-solve-waterboard-woolhold1227: board 0, the water lever is first and in reach; the doors take 12 ticks, the click waits for them.</li>
 * </ul>
 */
public final class SimWaterWool1227Tests {

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";
    /** Relative z of the five doors, by the solver's color index. */
    private static final int[] DOOR_Z = {19, 18, 17, 16, 15};
    /** Ticks the auto has to reach the lever floor before the doors move. */
    private static final int SHUT_AT = 60;

    private static volatile Watch watch;
    private static boolean hooked;

    private SimWaterWool1227Tests() {
    }

    /** What each client tick saw, after the mod's own START handlers. */
    private static final class Watch {
        final BlockPos[] top = new BlockPos[5];
        final BlockPos[] mid = new BlockPos[5];
        int tick, topAt = -1, clicksAt = -1, stillAt = -1, leverAt = -1;
        int early = -1;

        void see(Minecraft mc) {
            tick++;
            int tops = 0, stood = 0;
            for (int i = 0; i < 5; i++) {
                if (!mc.level.getBlockState(top[i]).isAir()) tops++;
                BlockState m = mc.level.getBlockState(mid[i]);
                if (!m.isAir() && !m.is(Blocks.MOVING_PISTON)) stood++;
            }
            boolean clicks = ModUnderTest.staticCall(SOLVER, "nextClick") != null;
            if (tops == 0 && clicks && early < 0) early = tick;
            if (topAt < 0 && tops == 3) topAt = tick;
            if (topAt >= 0 && clicksAt < 0 && clicks) clicksAt = tick;
            if (stillAt < 0 && tops == 3 && stood == 3) stillAt = tick;
            if (leverAt < 0 && (Integer) ModUnderTest.staticCall(SOLVER, "getCountedClicks") > 0) leverAt = tick;
        }
    }

    private abstract static class Wool extends SimPuzzleSolveTests.Base {
        private final int board;
        private final String slots;
        private final int settleTicks;
        private final int leverWithin;

        /** The doors stand {@code settleTicks} server ticks after the top wool; the first lever has to be clicked within {@code leverWithin} of that. */
        Wool(String slug, int board, String slots, int settleTicks, int leverWithin) {
            super(new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                    "WaterSolverConfig", "SimWaterPuzzle", 0, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                    "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.getTickCounter"));
            this.board = board;
            this.slots = slots;
            this.settleTicks = settleTicks;
            this.leverWithin = leverWithin;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                private boolean was;
                private Watch w;
                private String summary = "not evaluated";

                @Override
                void begin(String name, long mark) {
                    super.begin(name, mark);
                    ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{board, slots});
                }

                @Override
                void end() {
                    watch = null;
                    ModUnderTest.staticCall(SIM, "clearForTest");
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    Object cfg = ModUnderTest.config(CONFIG);
                    w = new Watch();
                    ctx.runOnClient(mc -> {
                        was = (Boolean) ModUnderTest.call(cfg, "isOptimizedPath", new Class<?>[0], new Object[0]);
                        ModUnderTest.set(cfg, "setOptimizedPath", false);
                        ModUnderTest.set(cfg, "setEnabled", false);
                        for (int i = 0; i < 5; i++) {
                            w.top[i] = SimPuzzleSolveTests.rel(mc, 15, 57, DOOR_Z[i]).immutable();
                            w.mid[i] = SimPuzzleSolveTests.rel(mc, 15, 56, DOOR_Z[i]).immutable();
                        }
                        var server = mc.getSingleplayerServer();
                        server.execute(() -> doors(server.overworld(), "01234", false));
                        if (!hooked) {
                            hooked = true;
                            ClientTickEvents.START_CLIENT_TICK.register(c -> {
                                Watch now = watch;
                                if (now != null && c.level != null) now.see(c);
                            });
                        }
                    });
                    ctx.waitTicks(10);
                    ctx.runOnClient(mc -> {
                        ModUnderTest.set(cfg, "setEnabled", true);
                        watch = w;
                    });
                    ctx.waitTicks(3);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    int since = t - SHUT_AT;
                    if (since != 0 && since != 1 && since != settleTicks) return;
                    ctx.runOnClient(mc -> {
                        var server = mc.getSingleplayerServer();
                        server.execute(() -> {
                            ServerLevel level = server.overworld();
                            if (since == settleTicks) {
                                doors(level, slots, true);
                                return;
                            }
                            for (int i = 0; i < slots.length(); i++) {
                                int c = slots.charAt(i) - '0';
                                level.setBlock(since == 0 ? w.top[c] : w.mid[c],
                                        since == 0 ? wool(c).defaultBlockState() : Blocks.MOVING_PISTON.defaultBlockState(), 2 | 16);
                            }
                        });
                    });
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CONFIG), "setOptimizedPath", was));
                    summary = "board " + board + " wool " + slots + ": top wool at client tick " + w.topAt + ", clicks up +" + (w.clicksAt - w.topAt)
                            + ", doors still +" + (w.stillAt - w.topAt) + ", first lever +" + (w.leverAt - w.topAt);
                    SimPuzzleRoundTests.say(name, summary);
                    if (w.early >= 0) return "clicks were up with every door open: " + summary;
                    if (w.topAt < 0 || w.stillAt < 0) return "the doors never shut on the client - not a reproduction: " + summary;
                    if (w.stillAt - w.topAt < 2) return "the doors shut in one go - not a reproduction: " + summary;
                    if (w.clicksAt < 0 || w.clicksAt - w.topAt > 1) return "the clicks came late: " + summary;
                    if (w.leverAt < 0) return "no lever was clicked: " + summary;
                    if (w.leverAt < w.stillAt) return "a lever was clicked while a door still moved: " + summary;
                    if (w.leverAt - w.stillAt > leverWithin) return "the first lever came late: " + summary;
                    return solvedAt < 0 ? "not solved: " + summary : null;
                }

                @Override
                String summary() {
                    return summary;
                }
            };
        }
    }

    private static Block wool(int color) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.parse(
                "minecraft:" + new String[]{"purple", "orange", "blue", "lime", "red"}[color] + "_wool"));
    }

    /** The sim's own whole doors, out or in. Server thread. */
    private static void doors(ServerLevel level, String slots, boolean out) {
        try {
            Class<?> color = Class.forName("com.killer560.hub.puzzlesolvers.WaterBoards$WoolColor");
            java.lang.reflect.Method set = Class.forName(SIM).getDeclaredMethod("setWool", ServerLevel.class, color, boolean.class);
            set.setAccessible(true);
            for (int i = 0; i < slots.length(); i++) set.invoke(null, level, color.getEnumConstants()[slots.charAt(i) - '0'], out);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SimWaterPuzzle.setWool", e);
        }
    }

    public static final class Warp extends Wool {
        public Warp() { super("waterboard-woolwarp1227", 0, "134", 3, 6); }
    }

    public static final class Hold extends Wool {
        public Hold() { super("waterboard-woolhold1227", 0, "014", 12, 3); }
    }
}
