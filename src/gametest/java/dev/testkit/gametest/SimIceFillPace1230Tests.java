package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.WarpDrop;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * icefill-everytick-1230 (killer560 2026-12-30: "for 1 tick it should just be every tick. 2 ticks would be every 2 and so
 * on"): Auto Ice Fill in the sim behind 150 ms of server latency, Zero Ping Etherwarp off, the hops read off the wire (plain
 * uses, counted per client tick by client_tick_end).
 * <ul>
 *   <li>{@code pace1/2/3}: Adaptive off, one hop exactly every 1, 2, 3 client ticks through the whole path, never two in a
 *   tick, no section broken, and done only once he stands on the last tile.</li>
 *   <li>{@code drop}: the server drops one hop (acked, no teleport); the fill must still be solved, going on from where he
 *   stands.</li>
 *   <li>{@code break}: pace 1 with a mistake forced into sections 1 and 2 while hops are in flight (the 93 sim break check).</li>
 *   <li>{@code hold}: pace 1, asked to stop after the section: no hop past its last tile, then on again.</li>
 *   <li>{@code adaptive}: Adaptive on, unchanged: each hop waits for the server (the same wire before and after).</li>
 *   <li>{@code jitter1/2/3}: a tenth of the uses a server tick late and one in fifty two; reports the sections broken.</li>
 * </ul>
 */
public final class SimIceFillPace1230Tests {

    private SimIceFillPace1230Tests() {
    }

    private static final String SIM = "com.killer560.hub.roomsim.puzzles.SimIceFillPuzzle";
    private static final String PUZZLES = "com.killer560.hub.autopuzzles.AutoPuzzlesFeature";

    enum Kind { PACE, DROP, BREAK, HOLD, ADAPTIVE, JITTER }

    abstract static class Fill extends SimPuzzleSolveTests.Base {
        private final Kind kind;
        private final int delay;
        private final String scenario;

        Fill(Kind kind, int delay) {
            super(new SimPuzzleSolveTests.Spec("icefill-pace-1230", "Ice Fill", "setAutoIceFillEnabled",
                    "isAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", SimPuzzleSolveTests.AOTV_SLOT,
                    false, 120, SimPuzzleSolveTests.Approach.NONE, "IceFillSolverFeature.getCurrentPath"));
            this.kind = kind;
            this.delay = delay;
            this.scenario = "1230-sim-icefill-" + kind.name().toLowerCase(java.util.Locale.ROOT)
                    + (kind == Kind.PACE || kind == Kind.JITTER ? Integer.toString(delay) : "");
        }

        @Override
        String scenarioName() {
            return scenario;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                private volatile int tickNo;
                private volatile boolean shift;
                private final List<Integer> uses = new ArrayList<>();
                private Consumer<Packet<?>> before;
                private Consumer<Packet<?>> tap;
                private String doneAt;
                private int breaks;
                private int heldTick = -1;
                private int usesAtHold;
                private String holdBad;
                private String gaps = "";

                private void sent(Packet<?> p) {
                    if (p instanceof ServerboundClientTickEndPacket) {
                        tickNo++;
                    } else if (p instanceof ServerboundPlayerInputPacket in) {
                        shift = in.input().shift();
                    } else if (p instanceof ServerboundUseItemPacket && !shift) {
                        synchronized (uses) {
                            uses.add(tickNo);
                        }
                    }
                }

                private int hops() {
                    synchronized (uses) {
                        return uses.size();
                    }
                }

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setIceFillAdaptive", kind == Kind.ADAPTIVE);
                    ModUnderTest.set(auto, "setIceFillDelayTicks", delay);
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"),
                            "setEnabled", false);
                    if (kind == Kind.BREAK) {
                        System.setProperty("testkit.icefillControl", "true");
                    }
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> {
                        dev.testkit.harness.Latency.install(150);
                        before = PacketTrace.tap;
                        Consumer<Packet<?>> prev = before;
                        tap = p -> {
                            if (prev != null) {
                                prev.accept(p);
                            }
                            sent(p);
                        };
                        PacketTrace.tap = tap;
                    });
                    ctx.waitTicks(20);
                    if (kind == Kind.DROP) {
                        WarpDrop.armPlain(10, null, 0);
                    } else if (kind == Kind.JITTER) {
                        WarpDrop.armPlain(-1, new java.util.Random(1230L), 0.10);
                    }
                }

                private Object auto(ClientGameTestContext ctx, String method) {
                    return ctx.computeOnClient(mc -> ModUnderTest.staticCall(PUZZLES, method, new Class<?>[0],
                            new Object[0]));
                }

                private void hold(ClientGameTestContext ctx, boolean on) {
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(PUZZLES, "holdIceFillAfterSection",
                            new Class<?>[]{boolean.class}, new Object[]{on}));
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (doneAt == null && (Boolean) auto(ctx, "isIceFillDone")) {
                        // The finish tile is (15, 71, 26): done counts only with him standing on it.
                        doneAt = ctx.computeOnClient(mc -> {
                            BlockPos finish = SimPuzzleSolveTests.rel(mc, 15, 71, 26);
                            BlockPos under = mc.player.blockPosition().below();
                            return under.equals(finish) ? "" : "done while standing on " + under.toShortString()
                                    + ", not the finish tile " + finish.toShortString();
                        });
                    }
                    breaks = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SIM, "breaks", new Class<?>[0],
                            new Object[0]));
                    if (kind != Kind.HOLD) {
                        return;
                    }
                    if (heldTick < 0 && hops() == 2) {
                        hold(ctx, true);
                    }
                    if (heldTick < 0 && (Integer) auto(ctx, "iceFillHeldAfterSection") > 0) {
                        heldTick = t;
                        usesAtHold = hops();
                    }
                    if (heldTick >= 0 && t == heldTick + 40) {
                        int active = (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(SIM, "activeSection",
                                new Class<?>[0], new Object[0]));
                        String under = ctx.computeOnClient(mc -> mc.level.getBlockState(mc.player.blockPosition().below())
                                .getBlock() == Blocks.PACKED_ICE ? "" : "not on packed ice");
                        if (hops() != usesAtHold || active != 1 || !under.isEmpty() || solvedAt >= 0) {
                            holdBad = "held after section 1: " + (hops() - usesAtHold) + " hop(s) after it, sim section "
                                    + (active + 1) + " live, " + under;
                        }
                        hold(ctx, false);
                    }
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    ctx.runOnClient(mc -> {
                        dev.testkit.harness.Latency.remove();
                        if (PacketTrace.tap == tap) {
                            PacketTrace.tap = before;
                        }
                    });
                    int dropped = WarpDrop.dropped;
                    WarpDrop.armPlain(-1, null, 0);
                    System.clearProperty("testkit.icefillControl");
                    List<Integer> sent;
                    synchronized (uses) {
                        sent = new ArrayList<>(uses);
                    }
                    Map<Integer, Integer> spread = new TreeMap<>();
                    for (int i = 1; i < sent.size(); i++) {
                        spread.merge(sent.get(i) - sent.get(i - 1), 1, Integer::sum);
                    }
                    gaps = spread.toString();
                    breaksSeen = breaks;
                    fill = sent.isEmpty() ? 0 : sent.get(sent.size() - 1) - sent.get(0);
                    hopCount = sent.size();
                    if (solvedAt <= 0) {
                        return "Ice Fill was not solved (" + sent.size() + " hop(s), gaps " + gaps + ", " + breaks
                                + " break(s))";
                    }
                    if (sent.size() < 45) {
                        return "only " + sent.size() + " hop(s) seen - the feature did not act";
                    }
                    if (spread.containsKey(0)) {
                        return "two hops in one client tick: gaps " + gaps;
                    }
                    if (doneAt != null && !doneAt.isEmpty()) {
                        return doneAt;
                    }
                    return switch (kind) {
                        case PACE -> spread.size() != 1 || !spread.containsKey(delay)
                                ? "not one hop every " + delay + " tick(s): gaps (ticks=count) " + gaps
                                : breaks != 0 ? breaks + " section break(s)" : doneAt == null ? "never done" : null;
                        case DROP -> dropped != 1 ? "no hop was dropped (" + dropped + ")" : null;
                        case HOLD -> heldTick < 0 ? "never held after a section" : holdBad;
                        case ADAPTIVE -> spread.keySet().stream().anyMatch(g -> g < 3)
                                ? "a hop did not wait for the server: gaps " + gaps
                                : breaks != 0 ? breaks + " section break(s)" : null;
                        case BREAK, JITTER -> null;
                    };
                }

                private int breaksSeen;
                private int fill;
                private int hopCount;

                @Override
                String summary() {
                    String s = "SPEED icefill " + scenario + ": " + hopCount + " hop(s), first to last " + fill
                            + " ticks, gaps (ticks=count) " + gaps + ", " + breaksSeen + " section break(s)";
                    SimPuzzleSpeedTests.say(name, s);
                    return s;
                }
            };
        }
    }

    public static final class Pace1 extends Fill {
        public Pace1() {
            super(Kind.PACE, 1);
        }
    }

    public static final class Pace2 extends Fill {
        public Pace2() {
            super(Kind.PACE, 2);
        }
    }

    public static final class Pace3 extends Fill {
        public Pace3() {
            super(Kind.PACE, 3);
        }
    }

    public static final class Drop extends Fill {
        public Drop() {
            super(Kind.DROP, 2);
        }
    }

    public static final class Break extends Fill {
        public Break() {
            super(Kind.BREAK, 1);
        }
    }

    public static final class Hold extends Fill {
        public Hold() {
            super(Kind.HOLD, 1);
        }
    }

    public static final class Adaptive extends Fill {
        public Adaptive() {
            super(Kind.ADAPTIVE, 2);
        }
    }

    public static final class Jitter1 extends Fill {
        public Jitter1() {
            super(Kind.JITTER, 1);
        }
    }

    public static final class Jitter2 extends Fill {
        public Jitter2() {
            super(Kind.JITTER, 2);
        }
    }

    public static final class Jitter3 extends Fill {
        public Jitter3() {
            super(Kind.JITTER, 3);
        }
    }
}
