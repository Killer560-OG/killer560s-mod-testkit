package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * Water Board doors (mod water-doors-1213, killer560 12-13: a color's door opens or closes each time water enters its
 * area, water stopping changes nothing, and all must be open when the water finishes).
 * <ul>
 *   <li>93-solve-waterboard-doorsrule1213: the back lever alone, on, off and on again (auto off): every outlet the water
 *       enters flips its door, stopping the water moves none, and entering again flips it back.</li>
 *   <li>93-solve-waterboard-doorsplan1213a/b/c: the three wools whose bundled clicks once left a door shut on the sim's board
 *       (124 standard, 024 and 014 optimized): Auto Water Board must end with all five doors open and still open 10 s later.</li>
 * </ul>
 */
public final class SimWaterDoors1213Tests {

    private SimWaterDoors1213Tests() {
    }

    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.WaterSolverFeature";
    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimWaterPuzzle";
    private static final String AUTO = "com.killer560.hub.autopuzzles.AutoWater";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.WaterSolverConfig";
    /** Outlet x of red, green, blue, orange, purple: the order {@code waterLayers} counts the doors in. */
    private static final int[] OUTLET_X = {6, 10, 15, 20, 24};

    private static SimPuzzleSolveTests.Spec spec(String slug, int seconds) {
        return new SimPuzzleSolveTests.Spec(slug, "Water Board", "setAutoWaterEnabled", "isAutoWaterEnabled",
                "WaterSolverConfig", "SimWaterPuzzle", 0, false, seconds, SimPuzzleSolveTests.Approach.NONE,
                "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks",
                "WaterSolverFeature.getOpenedWaterTick", "WaterSolverFeature.getTickCounter");
    }

    /** Forces the room's own board with {@code slots} shut, and has the solver read it once the client shows it. */
    private abstract static class Doors extends SolveExtra {
        private final String slots;
        private final boolean optimized;
        private boolean was;
        String summary = "not evaluated";

        Doors(String slots, boolean optimized) {
            this.slots = slots;
            this.optimized = optimized;
        }

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            ModUnderTest.staticCall(SIM, "forceBoardForTest", new Class<?>[]{int.class, String.class}, new Object[]{-1, slots});
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            Object cfg = ModUnderTest.config(CONFIG);
            ctx.runOnClient(mc -> {
                was = (Boolean) ModUnderTest.call(cfg, "isOptimizedPath", new Class<?>[0], new Object[0]);
                ModUnderTest.set(cfg, "setOptimizedPath", optimized);
                ModUnderTest.set(cfg, "setEnabled", false);
                ModUnderTest.staticCall(SOLVER, "forgetBoard");
            });
            ctx.waitTicks(3);
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setEnabled", true));
            ctx.waitTicks(5);
        }

        void restore(ClientGameTestContext ctx) {
            Object cfg = ModUnderTest.config(CONFIG);
            ctx.runOnClient(mc -> ModUnderTest.set(cfg, "setOptimizedPath", was));
            ModUnderTest.staticCall(SIM, "clearForTest");
        }

        @Override
        String summary() {
            return summary;
        }
    }

    public static final class Rule extends SimPuzzleSolveTests.Base {
        public Rule() {
            super(spec("waterboard-doorsrule1213", 70));
        }

        @Override
        SolveExtra extra() {
            return new Doors("012", false) {
                /** The first outlet gets wet 164 ticks after the lever, and is dry again up to 185 after the water is shut. */
                private static final int SETTLE = 230;
                private int step;
                private int stepAt;
                private boolean done;
                private String start;
                private final String[] doors = new String[3];
                private final String[] wet = new String[3];

                @Override
                boolean autoOff() {
                    return true;
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return done;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (done) return;
                    BlockPos lever = ctx.computeOnClient(mc -> ((List<BlockPos>) ModUnderTest.staticCall(SOLVER,
                            "leverPositionsForTest")).get(6));
                    if (step == 0) {
                        SimPuzzleRoundTests.serverTeleport(ctx, lever.getX() + 0.5, lever.getY(), lever.getZ() + 0.5);
                        start = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
                        step = 1;
                        stepAt = t;
                        return;
                    }
                    if (t < stepAt + (step == 1 ? 10 : SETTLE)) return;
                    if (step > 1) {
                        doors[step - 2] = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
                        wet[step - 2] = ctx.computeOnClient(Rule::wetOutlets);
                        SimPuzzleRoundTests.say(name, "water " + (step == 3 ? "stopped" : "running") + ": doors "
                                + doors[step - 2] + ", wet " + wet[step - 2]);
                    }
                    if (step == 4) {
                        done = true;
                        return;
                    }
                    // False while the body still turns onto the lever: try again next tick.
                    boolean sent = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO, "leverClickForTest",
                            new Class<?>[]{BlockPos.class}, new Object[]{lever}));
                    if (!sent) return;
                    step++;
                    stepAt = t;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    restore(ctx);
                    if (!done) return "the lever script did not finish";
                    summary = "doors " + start + " -> " + doors[0] + " -> " + doors[1] + " -> " + doors[2] + ", wet "
                            + wet[0] + " / " + wet[1] + " / " + wet[2];
                    if (!wet[0].contains("1")) return "the water reached no outlet: " + summary;
                    if (wet[1].contains("1")) return "the water did not drain: " + summary;
                    String[] s = start.split(",");
                    String[] a = doors[0].split(",");
                    String[] c = doors[2].split(",");
                    for (int i = 0; i < 5; i++) {
                        boolean entered = wet[0].split(",")[i].equals("1");
                        if (entered == a[i].equals(s[i])) return "door " + i + " did not follow the water entering: " + summary;
                        boolean again = wet[2].split(",")[i].equals("1");
                        if (again == c[i].equals(a[i])) return "door " + i + " did not flip on the second entry: " + summary;
                    }
                    return doors[1].equals(doors[0]) ? null : "a door moved when the water stopped: " + summary;
                }
            };
        }

        /** "1" per outlet with water, in {@code waterLayers}' order. */
        static String wetOutlets(Minecraft mc) {
            StringBuilder s = new StringBuilder();
            for (int x : OUTLET_X) {
                boolean wet = !mc.level.getFluidState(SimPuzzleSolveTests.rel(mc, x, 58, 26)).isEmpty();
                s.append(s.length() == 0 ? "" : ",").append(wet ? "1" : "0");
            }
            return s.toString();
        }
    }

    /**
     * forget() arriving from another thread in the middle of a water tick (a world load on the client thread) crashed the
     * server in judgeWater with a null outlet. The gate list below calls it from inside runWater.
     */
    public static final class ForgetRace extends SimPuzzleSolveTests.Base {
        public ForgetRace() {
            super(spec("waterboard-forgetrace1225", 40));
        }

        @Override
        SolveExtra extra() {
            return new Doors("012", false) {
                private final java.util.concurrent.atomic.AtomicReference<String> out =
                        new java.util.concurrent.atomic.AtomicReference<>();
                private boolean sent;

                @Override
                boolean autoOff() {
                    return true;
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return out.get() != null;
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (sent || t < 20) return;
                    sent = true;
                    ctx.runOnClient(mc -> {
                        var server = mc.getSingleplayerServer();
                        server.execute(() -> out.set(race(server)));
                    });
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    restore(ctx);
                    summary = "a water tick with forget() called inside it: " + out.get();
                    return "clean".equals(out.get()) ? null : summary;
                }
            };
        }

        /** Server thread: one water tick whose gate walk hands forget() to another thread. */
        @SuppressWarnings("unchecked")
        private static String race(net.minecraft.server.MinecraftServer server) {
            try {
                Class<?> sim = Class.forName(SIM);
                if (field(sim, "water") == null) return "the board was not armed - not a reproduction";
                java.util.Map<Object, List<Object>> gates = (java.util.Map<Object, List<Object>>) field(sim, "GATES");
                boolean[] fired = new boolean[1];
                List<Object> trap = new java.util.AbstractList<Object>() {
                    @Override
                    public Object get(int i) {
                        throw new IndexOutOfBoundsException();
                    }

                    @Override
                    public int size() {
                        return 0;
                    }

                    @Override
                    public java.util.Iterator<Object> iterator() {
                        if (!fired[0]) {
                            fired[0] = true;
                            Thread other = new Thread(() -> ModUnderTest.staticCall(SIM, "forget"));
                            other.start();
                            try {
                                other.join(500);   // held off by the fix, done at once without it
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                        }
                        return java.util.Collections.emptyIterator();
                    }
                };
                gates.replaceAll((lever, slots) -> trap);
                java.lang.reflect.Method run = sim.getDeclaredMethod("runWater", net.minecraft.server.MinecraftServer.class);
                run.setAccessible(true);
                run.invoke(null, server);
                return fired[0] ? "clean" : "the water tick never walked the gates - not a reproduction";
            } catch (java.lang.reflect.InvocationTargetException e) {
                return "the water tick threw " + e.getCause();
            } catch (ReflectiveOperationException e) {
                return "could not run it: " + e;
            }
        }

        private static Object field(Class<?> c, String name) throws ReflectiveOperationException {
            java.lang.reflect.Field f = c.getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        }
    }

    private abstract static class Plan extends SimPuzzleSolveTests.Base {
        private final String slots;
        private final boolean optimized;

        Plan(String slug, String slots, boolean optimized) {
            super(spec(slug, 70));
            this.slots = slots;
            this.optimized = optimized;
        }

        @Override
        SolveExtra extra() {
            return new Doors(slots, optimized) {
                private int solved = -1;
                private int now;

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    now = t;
                    if (solvedAt >= 0 && solved < 0) solved = t;
                }

                @Override
                boolean satisfied() {
                    return solved >= 0 && now >= solved + 200;
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String doors = ctx.computeOnClient(SimPuzzleSolveTests::waterLayers);
                    restore(ctx);
                    summary = "wool " + slots + (optimized ? " optimized" : " standard") + ": solved " + (solvedAt >= 0)
                            + ", doors 10 s later " + doors;
                    if (solvedAt < 0) return "not solved: " + summary;
                    return doors.equals("0,0,0,0,0") ? null : "a door is shut after the water finished: " + summary;
                }
            };
        }
    }

    public static final class Plan124 extends Plan {
        public Plan124() { super("waterboard-doorsplan1213a", "124", false); }
    }

    public static final class Plan024 extends Plan {
        public Plan024() { super("waterboard-doorsplan1213b", "024", true); }
    }

    public static final class Plan014 extends Plan {
        public Plan014() { super("waterboard-doorsplan1213c", "014", true); }
    }
}
