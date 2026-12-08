package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.Locale;

/**
 * acperfect-icefill-1202 (killer560's 2026-12-02 alpha floors: Ice Fill took 13.9 s, 3 ticks a hop, each hop waiting for
 * the last one's landing = one round trip). His config has Adaptive on, Delay 2. The sim answers every hop through a
 * round trip of {@code testkit.icefillchain.pingMs} (default 100 ms, his alpha ping was 82 ms).
 * <ul>
 *   <li>{@code 1202-sim-icefill-chain}: Zero Ping Etherwarp on and working for Auto Puzzles, Adaptive on, Delay 2: the
 *   hops go ahead of the landings and the room must be solved in at most {@code testkit.icefillchain.bound} ticks (the
 *   origin jar waits each landing: well over it). The auto must really have sent hops ahead (its own "ahead" counter).</li>
 *   <li>{@code 1202-sim-icefill-noahead}: the same with Zero Ping Etherwarp OFF: measures the round-trip floor and
 *   asserts nothing went ahead (the setting is the owner's: "ice fill depends on the setting").</li>
 * </ul>
 */
public final class SimIceFillChain1202Tests {

    private SimIceFillChain1202Tests() {
    }

    static final int PING_MS = Integer.getInteger("testkit.icefillchain.pingMs", 100);
    static final int BOUND = Integer.getInteger("testkit.icefillchain.bound", 330);
    private static final String ZP = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";

    abstract static class Chain extends SimPuzzleSolveTests.Base {
        final boolean zpe;
        final String scenario;

        Chain(String slug, String scenario, boolean zpe) {
            super(new SimPuzzleSolveTests.Spec(slug, "Ice Fill", "setAutoIceFillEnabled",
                    "isAutoIceFillEnabled", "IceFillSolverConfig", "SimIceFillPuzzle", SimPuzzleSolveTests.AOTV_SLOT,
                    false, 90, SimPuzzleSolveTests.Approach.NONE, "IceFillSolverFeature.getCurrentPath"));
            this.zpe = zpe;
            this.scenario = scenario;
        }

        @Override
        String scenarioName() {
            return scenario;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                int ticksTaken = -1;
                int ahead;

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(auto, "setIceFillAdaptive", true);
                    ModUnderTest.set(auto, "setIceFillDelayTicks", 2);
                    Object z = ModUnderTest.config(ZP);
                    ModUnderTest.set(z, "setEnabled", zpe);
                    ModUnderTest.call(z, "setWorksForByName", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"AUTO_PUZZLES", true});
                }

                @Override
                void beforeAutoOn(ClientGameTestContext ctx) {
                    ctx.runOnClient(mc -> dev.testkit.harness.Latency.install(PING_MS));
                    ctx.waitTicks(20);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    if (solvedAt >= 0) {
                        return;
                    }
                    ahead = Math.max(ahead, (Integer) ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                            "com.killer560.hub.autopuzzles.AutoIceFill", "aheadForTest", new Class<?>[0], new Object[0])));
                }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    ctx.runOnClient(mc -> {
                        dev.testkit.harness.Latency.remove();
                        ModUnderTest.set(ModUnderTest.config(ZP), "setEnabled", false);
                    });
                    ticksTaken = solvedAt;
                    if (solvedAt <= 0) {
                        return "Ice Fill was not solved";
                    }
                    if (!zpe) {
                        return ahead == 0 ? null : ahead + " hop(s) went ahead of a landing with Zero Ping Etherwarp off";
                    }
                    if (ahead < 1) {
                        return "no hop went ahead of a landing - the chain never ran";
                    }
                    return solvedAt <= BOUND ? null : "took " + solvedAt + " ticks (over " + BOUND + ")";
                }

                @Override
                String summary() {
                    String s = String.format(Locale.ROOT, "SPEED icefill zpe %s, ping %d ms: solved in %d ticks, most hops"
                            + " ahead of a landing at once %d (bound %d)", zpe, PING_MS, ticksTaken, ahead, BOUND);
                    SimPuzzleSpeedTests.say(name, s);
                    return s;
                }
            };
        }
    }

    public static final class On extends Chain {
        public On() {
            super("icefill-chain-1202", "1202-sim-icefill-chain", true);
        }
    }

    public static final class Off extends Chain {
        public Off() {
            super("icefill-noahead-1202", "1202-sim-icefill-noahead", false);
        }
    }
}
