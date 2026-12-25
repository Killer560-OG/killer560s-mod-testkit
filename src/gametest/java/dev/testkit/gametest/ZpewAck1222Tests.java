package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.ZpewCampaignTests.Station;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.LagSpike;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockChangedAckPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

import static dev.testkit.gametest.ZpewCampaignTests.*;

/**
 * 1222-zpew-ack-*: Zero Ping Etherwarp and the server's ack of a use. The server acks every use after the teleport the use
 * made, so an ack with no teleport is a refused warp: its prediction ends there, not a second later at Give Up After, and
 * an ack never ends a right one. The test server answers in Hypixel's order, a block click included (teleport, resent
 * blocks, ack); the ack-first orders are ones Hypixel never sends.
 * <ul>
 *   <li><b>refused</b>: a bare use and a block click the server refuses, at 0/50/150/300 ms, right ones between them; a use
 *       it never answers still waits out Give Up After, and so does every use on p3sim.</li>
 *   <li><b>orders</b>: right warps, alone and three in flight, with the ack behind the teleport, right before it and 30 ms
 *       before it.</li>
 *   <li><b>flight</b>: refused and right warps mixed, up to four in flight: the ones behind a refused one are cast again and
 *       land exactly there, and the camera shows it before they land.</li>
 *   <li><b>spike</b>: a 300 ms stall over the uses, and over their answers.</li>
 *   <li><b>bank</b>: Blink Charge holding a bank, a burst out of it, and an ack that comes while Blink holds a later use.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewAck1222Tests implements FabricClientGameTest {

    /** An answer as it came in: a teleport or block (n = its x) or an ack (n = its sequence), the client ticks ended before it. */
    private record In(String what, double n, int tick, long ms) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, what.equals("ack") ? "%s%.0f@%d" : "%s%+.1f@%d", what, what.equals("ack") ? n : n - X0, tick);
        }
    }

    /** One client tick's end: warps pending, where the last lands, whether the server had acked the oldest, Blink holding. */
    private record Tick(int pending, double end, boolean acked, boolean holding, long ms) {
    }

    private static volatile boolean recording;
    private static volatile int tick;
    private static final List<In> IN = Collections.synchronizedList(new ArrayList<>());
    private static final List<Integer> SEQS = Collections.synchronizedList(new ArrayList<>());
    private static final List<Tick> TRACE = Collections.synchronizedList(new ArrayList<>());
    private static boolean hooked;
    private static final IntConsumer NOTHING = k -> {
    };

    private interface Body {
        void run(TestServer server, Scenario scenario, Hx hx, List<String> problems);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Mod.has("BuildVariant") && !Mod.isCheat()) {
            Scenario.skipped("1222-zpew-ack", "Zero Ping Etherwarp is cheat-only");
            return;
        }
        AssertionError first = null;
        for (Runnable r : new Runnable[]{() -> refused(ctx), () -> orders(ctx), () -> flight(ctx), () -> spike(ctx), () -> bank(ctx)}) {
            try {
                r.run();
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    /** A flat lane, him sneaking on it, and the taps on. */
    private static void scenario(ClientGameTestContext ctx, String name, Body body) {
        Scenario.run(ctx, name, (server, scenario) -> buildStations(server, List.of(new Station("ack", 4, List.of(), null, 0, 0, true, ""))),
                (server, scenario) -> {
            scenario.assertDetectorWorks();
            Hx hx = null;
            List<String> problems = new ArrayList<>();
            try {
                hx = setUp(ctx, 4);
                tap(ctx);
                ctx.getInput().holdKey(o -> o.keyShift);
                body.run(server, scenario, hx, problems);
            } finally {
                ctx.runOnClient(mc -> recording = false);
                tearDown(ctx, hx);
            }
            check(problems.isEmpty(), name + ": " + problems);
        });
    }

    private static void tap(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            boolean acks = Arrays.stream(Mod.cls(ZP).getDeclaredFields()).anyMatch(f -> f.getName().equals("acked"));
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.register(client -> {
                    if (recording) {
                        List<Object> pend = pendingRecords();
                        TRACE.add(new Tick(pend.size(), pend.isEmpty() ? Double.NaN : landingOf(pend.get(pend.size() - 1)).x,
                                acks && !pend.isEmpty() && seq(pend.get(0)) <= (Integer) Mod.field(ZP, "acked"),
                                (Boolean) Mod.staticCall("blink.BlinkFeature", "isHolding"), ms()));
                        tick++;
                    }
                });
            }
            Consumer<Packet<?>> positions = PacketTrace.inTap;
            PacketTrace.inTap = p -> {
                positions.accept(p);
                if (!recording) {
                    return;
                }
                if (p instanceof ClientboundPlayerPositionPacket tp) {
                    IN.add(new In("tp", tp.change().position().x, tick, ms()));
                } else if (p instanceof ClientboundBlockChangedAckPacket ack) {
                    IN.add(new In("ack", ack.sequence(), tick, ms()));
                } else if (p instanceof ClientboundBlockUpdatePacket b && b.getPos().getY() == Y - 1) {
                    IN.add(new In("block", b.getPos().getX() + 0.5, tick, ms()));
                }
            };
            PacketTrace.tap = p -> {
                if (recording && p instanceof ServerboundUseItemPacket u) {
                    int seq = dev.testkit.compat.McPackets.useItemSequence(u);
                    if (!SEQS.contains(seq)) { // a use Blink held passes here again at its release; the server's count tells a real second one
                        SEQS.add(seq);
                    }
                }
            };
        });
    }

    private static long ms() {
        return System.nanoTime() / 1_000_000L;
    }

    private static int seq(Object prediction) {
        try {
            Method m = prediction.getClass().getDeclaredMethod("seq");
            m.setAccessible(true);
            return (Integer) m.invoke(prediction);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    // ==== one run ==================================================================================================

    /** {@code zp}: gained predictions, hits, misses, timeouts, refused, camera frames. {@code srv}: warps, refused, lost. */
    private record Run(String label, String[] casts, long[] zp, int[] srv, double err, double x, double endX, double endCam,
                       List<In> in, List<Integer> seqs, List<Tick> trace) {

        int count(char fate) {
            return (int) Arrays.stream(casts).filter(c -> c.charAt(1) == fate).count();
        }

        List<Integer> teleports() {
            List<Integer> out = new ArrayList<>();
            for (int i = 0; i < in.size(); i++) {
                if (in.get(i).what.equals("tp")) {
                    out.add(i);
                }
            }
            return out;
        }

        /** Index of the first ack that covers a cast, -1 none. */
        int ack(int cast) {
            for (int i = 0; i < in.size() && cast < seqs.size(); i++) {
                if (in.get(i).what.equals("ack") && in.get(i).n >= seqs.get(cast)) {
                    return i;
                }
            }
            return -1;
        }

        /** The first tick end with nothing pending any more; the trace's size: still pending at its end. */
        int done() {
            int empty = trace.size();
            while (empty > 0 && trace.get(empty - 1).pending == 0) {
                empty--;
            }
            return empty;
        }

        /** Milliseconds from the last cast's ack to the end of the wait (-1: no ack, or still pending). */
        long msAfterAck() {
            int ack = ack(casts.length - 1);
            return ack < 0 || done() == trace.size() ? -1 : trace.get(done()).ms - in.get(ack).ms;
        }

        /**
         * A stall made this another situation than the one asked for: the client lost 120 ms while warps were pending, a
         * right warp ran in the same server tick as a refused one before it, or an early ack came long before its teleport.
         */
        boolean disturbed() {
            for (int i = 1; i <= Math.min(done(), trace.size() - 1); i++) {
                if (trace.get(i - 1).pending > 0 && trace.get(i).ms - trace.get(i - 1).ms > 120) {
                    return true;
                }
            }
            List<Integer> tps = teleports();
            int refused = -1;
            for (int k = 0, t = 0; k < casts.length && t < tps.size(); k++) {
                refused = casts[k].endsWith("r") ? k : refused;
                if (casts[k].endsWith("w")) {
                    int tp = tps.get(t++);
                    if (refused >= 0 && (ack(refused) < 0 || ack(refused) > tp)
                            || ack(k) >= 0 && ack(k) < tp && in.get(tp).ms - in.get(ack(k)).ms > 40) {
                        return true;
                    }
                }
            }
            return false;
        }

        /** Ticks the last pending landing was the one he really ends on, before the teleport that puts him there came. */
        int trueEndShown() {
            List<Integer> tps = teleports();
            int until = tps.isEmpty() ? 0 : Math.min(trace.size(), in.get(tps.get(tps.size() - 1)).tick);
            return (int) trace.subList(0, until).stream().filter(t -> t.pending > 0 && Math.abs(t.end - endX) < 0.01).count();
        }

        /** A right cast was acked and still waited a tick for its teleport. */
        boolean waitedPastAck() {
            return trace.stream().anyMatch(t -> t.acked);
        }

        String line() {
            StringBuilder p = new StringBuilder();
            for (int i = 0; i < trace.size(); i++) {
                Tick t = trace.get(i);
                if (t.pending > 0 || !p.isEmpty()) {
                    p.append(p.isEmpty() ? "from " + i + ": " : " ").append(t.pending).append(t.acked ? "a" : "")
                            .append(t.holding ? "h" : "");
                }
            }
            return String.format(Locale.ROOT, "%s [%s]: zpew predictions %d hits %d misses %d timeouts %d refused %d, %d camera "
                            + "frame(s), last hit %.3f off; server %d warp(s) %d refused %d lost; seqs %s in %s; pending per tick %s; "
                            + "%d ms past the last ack; true end shown %d tick(s); end x %+.2f (expected %+.2f), camera %.3f "
                            + "from his eye", label, String.join(" ", casts), zp[0], zp[1], zp[2], zp[3], zp[4], zp[5], err, srv[0],
                    srv[1], srv[2], seqs, in, p, msAfterAck(), trueEndShown(), x - X0, endX - X0, endCam);
        }
    }

    private static long[] zpew(ClientGameTestContext ctx) {
        return new long[]{num(ctx, "predictions"), num(ctx, "hits"), num(ctx, "misses"), num(ctx, "timeouts"),
                Math.max(0, numOr(ctx, "refused")), num(ctx, "cameraFrames")};
    }

    private static int[] served(Hx hx) {
        JsonObject s = stats(hx);
        return new int[]{s.get("etherwarps").getAsInt(), s.get("warpsRefused").getAsInt(), s.get("usesLost").getAsInt()};
    }

    /**
     * One chain down the lane from its start, each cast aimed from where the one before is predicted to land.
     * {@code spec}: a jump in blocks and its fate per cast - {@code 8w} warps, {@code 5r} is refused, {@code 5l} is never
     * heard by the server; a jump of 3 is a click on a block, a longer one a use in the air. {@code gap}: ticks from one
     * press to the next, 0: only the first is pressed and the mod sends the rest. {@code at} runs before each press and,
     * with the number of presses, after the last. A run a stall disturbed is flown again, twice at most.
     */
    private static Run fly(ClientGameTestContext ctx, TestServer server, Hx hx, int lat, String label, String spec, int gap,
                           int ackLeadMs, IntConsumer at) {
        Run r = once(ctx, server, hx, lat, label, spec, gap, ackLeadMs, at);
        for (int i = 0; i < 2 && r.disturbed(); i++) {
            System.out.println("[testkit] zpew-ack: a stall disturbed it, again: " + r.line());
            r = once(ctx, server, hx, lat, label, spec, gap, ackLeadMs, at);
        }
        return r;
    }

    private static Run once(ClientGameTestContext ctx, TestServer server, Hx hx, int lat, String label, String spec, int gap,
                            int ackLeadMs, IntConsumer at) {
        String[] casts = spec.split(" ");
        StringBuilder refuse = new StringBuilder();
        int heard = 0;
        int lose = 0;
        double real = X0 + 0.5;
        for (String c : casts) {
            if (c.endsWith("l")) {
                lose++;
                continue;
            }
            heard++;
            if (c.endsWith("r")) {
                refuse.append(heard).append(',');
            } else {
                real += c.charAt(0) - '0';
            }
        }
        tpTo(ctx, server, name(ctx), X0 + 0.5, Y, Z0 + 0.5, true);
        hx.call("dungeon.answers", "refuse", refuse.toString(), "lose", lose, "blockHalf", spec.startsWith("3"), "ackLeadMs", ackLeadMs);
        long[] z0 = zpew(ctx);
        int[] s0 = served(hx);
        ctx.runOnClient(mc -> {
            IN.clear();
            SEQS.clear();
            TRACE.clear();
            tick = 0;
            recording = true;
        });
        Vec3 from = new Vec3(X0 + 0.5, Y, Z0 + 0.5);
        int presses = gap == 0 ? 1 : casts.length;
        for (int k = 0; k < presses; k++) {
            int d = casts[k].charAt(0) - '0';
            Vec3 to = new Vec3(from.x + d, Y, from.z);
            if (d < 4) { // the server casts a block click along the look it heard before it
                float[] a = aim(from.add(0, 1.27, 0), to);
                look(ctx, a[0], a[1]);
                ctx.waitTicks(3);
            }
            at.accept(k);
            pressFrom(ctx, from, to);
            from = new Vec3(to.x, Y + 0.05, to.z);
            if (gap > 1 && k < presses - 1) {
                ctx.waitTicks(gap - 1);
            }
        }
        at.accept(presses);
        for (int t = 0, quiet = 0; t < 60 && quiet < 8 + lat / 50; t++) {
            ctx.waitTicks(1);
            quiet = ctx.computeOnClient(mc -> pendingRecords().isEmpty()) ? quiet + 1 : 0;
        }
        ctx.runOnClient(mc -> recording = false);
        long[] z1 = zpew(ctx);
        int[] s1 = served(hx);
        double[] end = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), camera(mc).distanceTo(playerEye(mc)),
                ((Number) Mod.staticCall(ZP, "lastErrorBlocks")).doubleValue()});
        for (int i = 0; i < z1.length; i++) {
            z1[i] -= z0[i];
        }
        for (int i = 0; i < s1.length; i++) {
            s1[i] -= s0[i];
        }
        return new Run(label + " " + lat + " ms", casts, z1, s1, end[2], end[0], real, end[1], new ArrayList<>(IN),
                new ArrayList<>(SEQS), new ArrayList<>(TRACE));
    }

    /**
     * Every right cast hit exactly, every refused one gone within 200 ms of its ack, nothing left to Give Up After but a
     * use the server never answered, the camera away while a warp was pending and back on him at the end.
     */
    private static Run judge(Scenario scenario, List<String> problems, Run r) {
        scenario.log(r.line());
        int right = r.count('w');
        int no = r.count('r');
        int lost = r.count('l');
        List<String> bad = new ArrayList<>();
        if (r.srv[0] != right || r.srv[1] != no || r.srv[2] != lost || r.seqs.size() != r.casts.length
                || r.teleports().size() != right || Math.abs(r.x - r.endX) > 0.01) {
            bad.add("nothing tested: the server did not answer as asked, or more was sent or moved him than the casts");
        }
        if (r.zp[0] != r.casts.length || r.zp[1] != right || r.zp[2] != 0 || r.zp[4] != no || r.zp[3] != (lost > 0 ? 1 : 0)) {
            bad.add("predictions/hits/misses/timeouts/refused " + r.zp[0] + "/" + r.zp[1] + "/" + r.zp[2] + "/" + r.zp[3] + "/"
                    + r.zp[4] + ", expected " + r.casts.length + "/" + right + "/0/" + (lost > 0 ? 1 : 0) + "/" + no);
        }
        if (r.casts[r.casts.length - 1].endsWith("r") && (r.msAfterAck() < 0 || r.msAfterAck() > 200)) {
            bad.add("the camera went back " + r.msAfterAck() + " ms after the ack of a refused warp, expected at most 200");
        }
        if (right > 0 && r.err > 0.01) {
            bad.add("the last hit was " + r.err + " blocks off");
        }
        if (r.zp[5] == 0 || r.endCam > 0.05) {
            bad.add(r.zp[5] + " camera frame(s), the camera ended " + r.endCam + " from his eye");
        }
        if (!bad.isEmpty()) {
            problems.add(r.label + " [" + String.join(" ", r.casts) + "]: " + bad);
        }
        return r;
    }

    /** The server's order for every right cast: its teleport before its ack, or (ackFirst) behind it. */
    private static void order(List<String> problems, Run r, boolean ackFirst) {
        List<Integer> tps = r.teleports();
        for (int k = 0, t = 0; k < r.casts.length && t < tps.size(); k++) {
            if (r.casts[k].endsWith("w")) {
                int tp = tps.get(t++);
                if (r.ack(k) < 0 || r.ack(k) < tp != ackFirst) {
                    problems.add(r.label + ": nothing tested, cast " + (k + 1) + " was not answered "
                            + (ackFirst ? "ack" : "teleport") + " first: " + r.in);
                }
            }
        }
    }

    // ==== the cases ================================================================================================

    private static void refused(ClientGameTestContext ctx) {
        scenario(ctx, "1222-zpew-ack-refused", (server, scenario, hx, problems) -> {
            for (int lat : LATENCIES) {
                latency(ctx, lat);
                judge(scenario, problems, fly(ctx, server, hx, lat, "refused use", "5r", 1, -1, NOTHING));
                order(problems, judge(scenario, problems, fly(ctx, server, hx, lat, "right use", "8w", 1, -1, NOTHING)), false);
                for (String click : new String[]{"3r", "3w"}) {
                    Run r = judge(scenario, problems, fly(ctx, server, hx, lat, "block click", click, 1, -1, NOTHING));
                    // Hypixel's order for a block click: the teleport it made, the clicked block again, the ack
                    int block = -1;
                    for (int i = r.in.size() - 1; i >= 0; i--) {
                        block = r.in.get(i).what.equals("block") && Math.abs(r.in.get(i).n - X0 - 3.5) < 0.01 ? i : block;
                    }
                    if (block < 0 || r.seqs.isEmpty() || block > r.ack(0) || click.equals("3w") && !r.teleports().isEmpty()
                            && r.teleports().get(0) > block) {
                        problems.add(r.label + " " + click + ": nothing tested, not Hypixel's order: " + r.in);
                    }
                }
                if (lat % 300 == 0) {
                    lost(scenario, problems, fly(ctx, server, hx, lat, "use never answered", "5l", 1, -1, NOTHING));
                }
            }
            latency(ctx, 0);
            String ip = ctx.computeOnClient(mc -> {
                ServerData s = mc.getCurrentServer();
                String was = s.ip;
                s.ip = "p3sim.net";
                return was;
            });
            try {
                Run r = fly(ctx, server, hx, 0, "refused on p3sim", "5r", 1, -1, NOTHING);
                scenario.log(r.line());
                if (r.srv[1] != 1 || r.zp[0] != 1 || r.zp[3] != 1 || r.zp[4] != 0) {
                    problems.add(r.label + ": expected Give Up After to end it, not the ack: " + r.line());
                }
            } finally {
                ctx.runOnClient(mc -> mc.getCurrentServer().ip = ip);
            }
        });
    }

    private static void lost(Scenario scenario, List<String> problems, Run r) {
        judge(scenario, problems, r);
        long waited = r.trace.stream().filter(t -> t.pending > 0).count();
        if (waited < 17 || waited > 24) {
            problems.add(r.label + ": pending " + waited + " tick(s), expected Give Up After's 20");
        }
    }

    private static void orders(ClientGameTestContext ctx) {
        scenario(ctx, "1222-zpew-ack-orders", (server, scenario, hx, problems) -> {
            for (int lat : new int[]{0, 150}) {
                latency(ctx, lat);
                for (int lead : new int[]{-1, 0, 30}) {
                    String label = lead < 0 ? "teleport, then ack" : "ack " + lead + " ms before the teleport";
                    int waited = 0;
                    for (int i = 0; i < (lead > 0 ? 10 : 2) && waited < 2; i++) {
                        Run r = judge(scenario, problems, fly(ctx, server, hx, lat, label, "5w", 1, lead, NOTHING));
                        order(problems, r, lead >= 0);
                        waited += r.waitedPastAck() ? 1 : 0;
                    }
                    if (lead > 0 && waited < 2) {
                        problems.add(label + " " + lat + " ms: nothing tested, no tick passed between an ack and its teleport");
                    }
                    order(problems, judge(scenario, problems, fly(ctx, server, hx, lat, label, "5w 7w 6w", 2, lead, NOTHING)), lead >= 0);
                    judge(scenario, problems, fly(ctx, server, hx, lat, label, "5r", 1, lead, NOTHING));
                }
            }
        });
    }

    private static void flight(ClientGameTestContext ctx) {
        scenario(ctx, "1222-zpew-ack-flight", (server, scenario, hx, problems) -> {
            latency(ctx, 300);
            for (String spec : new String[]{"5r 8w 6w 9w", "5w 8r 6w 9w", "5r 8r 6w 9w", "5w 8w 6r", "5r 8r 6r"}) {
                Run r = judge(scenario, problems, fly(ctx, server, hx, 300, "in flight", spec, 2, -1, NOTHING));
                int most = r.trace.stream().mapToInt(Tick::pending).max().orElse(0);
                if (most < 3) {
                    problems.add(r.label + " [" + spec + "]: nothing tested, only " + most + " in flight");
                }
                if (spec.contains("r") && spec.endsWith("w") && r.trueEndShown() < 2) {
                    problems.add(r.label + " [" + spec + "]: the camera showed where he really ends for " + r.trueEndShown()
                            + " tick(s) before he landed there, expected 2 or more");
                }
            }
            // A server that runs only the first use of a tick: his own warp lands and the mod's extras are refused.
            ZpewMultiTickTests.setWpt(ctx, 3);
            try {
                judge(scenario, problems, fly(ctx, server, hx, 300, "Warps Per Tick 3", "7w 7r 7r", 0, -1, NOTHING));
            } finally {
                oneWarp(ctx);
            }
        });
    }

    private static void oneWarp(ClientGameTestContext ctx) {
        ZpewMultiTickTests.setWpt(ctx, 1);
        ctx.runOnClient(mc -> ZpewMultiTickTests.multiWarps(false));
    }

    private static void spike(ClientGameTestContext ctx) {
        scenario(ctx, "1222-zpew-ack-spike", (server, scenario, hx, problems) -> {
            latency(ctx, 100);
            for (int rep = 0; rep < 2; rep++) {
                // the server stalls 300 ms from the first use on and runs all three together
                stalled(problems, judge(scenario, problems, fly(ctx, server, hx, 100, "stall over the uses", "5w 8w 6r", 1, -1, k -> {
                    if (k == 0) {
                        LagSpike.armOnNextUse(300);
                    }
                })), 3, 3);
                for (String spec : new String[]{"5w", "5r"}) {
                    // the use gets through and its answers sit out the stall
                    stalled(problems, judge(scenario, problems, fly(ctx, server, hx, 100, "stall over the answers", spec, 1, -1, k -> {
                        if (k == 1) {
                            ctx.runOnClient(mc -> LagSpike.start(300));
                        }
                    })), 1, 5);
                }
            }
        });
    }

    /** The stall really held packets for 300 ms, and all {@code pending} warps waited through it for {@code ticks}. */
    private static void stalled(List<String> problems, Run r, int pending, int ticks) {
        long ms = LagSpike.releasedAt() - LagSpike.startedAt();
        long waited = r.trace.stream().filter(t -> t.pending == pending).count();
        if (LagSpike.held() < 1 || ms < 290 || waited < ticks) {
            problems.add(r.label + " [" + String.join(" ", r.casts) + "]: nothing tested, " + LagSpike.held() + " packet(s) held for "
                    + ms + " ms, " + waited + " tick(s) with " + pending + " pending");
        }
    }

    private static void bank(ClientGameTestContext ctx) {
        scenario(ctx, "1222-zpew-ack-bank", (server, scenario, hx, problems) -> {
            boolean gate = BlinkTests.setUp(ctx, 10);
            try {
                latency(ctx, 150);
                BlinkTests.chargeOn(ctx);
                long[] bank = {0, 0};
                IntConsumer banked = k -> bank[k == 0 ? 0 : 1] = k == 0 ? ZpewMultiTickTests.fillBank(ctx) : BlinkTests.cnum(ctx, "banked");
                for (Object[] c : new Object[][]{{"5r", -1}, {"5w", -1}, {"5w", 0}, {"5w", 30}, {"5w 8r 6w", -1}}) {
                    Run r = judge(scenario, problems, fly(ctx, server, hx, 150, "bank held, ack lead " + c[1], (String) c[0], 2,
                            (Integer) c[1], banked));
                    order(problems, r, (Integer) c[1] >= 0);
                    if (bank[0] < 10 || bank[1] < 10) {
                        problems.add(r.label + ": nothing tested, bank " + bank[0] + " before the uses and " + bank[1] + " behind them");
                    }
                }
                // three warps in one real tick, each in a banked tick of its own, the last one refused
                ZpewMultiTickTests.setWpt(ctx, 3);
                judge(scenario, problems, fly(ctx, server, hx, 150, "burst from the bank", "7w 7w 7r", 0, -1, banked));
                scenario.log("burst: bank " + bank[0] + " before, " + bank[1] + " behind it");
                if (bank[0] < 10) {
                    problems.add("burst: nothing tested, bank " + bank[0]);
                }
                oneWarp(ctx);
                BlinkTests.chargeOff(ctx);
                // the first warp's ack comes while Blink holds the second one's use, which must outlive it
                latency(ctx, 200);
                Run r = judge(scenario, problems, fly(ctx, server, hx, 200, "ack during a Hold", "5r 8w", 1, -1, k -> {
                    if (k == 1) {
                        BlinkTests.holdDown(ctx);
                        ctx.waitTicks(2);
                    } else if (k == 2) {
                        for (int i = 0; i < 20 && BlinkTests.holding(ctx); i++) { // to the hold's own limit
                            ctx.waitTicks(1);
                        }
                        BlinkTests.holdUp(ctx);
                    }
                }));
                if (r.trace.stream().noneMatch(t -> t.holding && t.pending == 2) || r.trace.stream().noneMatch(t -> t.holding
                        && t.pending == 1 && Math.abs(t.end - r.endX) < 0.01)) {
                    problems.add(r.label + ": the held use was not alone and cast again while Blink held it");
                }
            } finally {
                oneWarp(ctx);
                BlinkTests.chargeOff(ctx);
                BlinkTests.tearDown(ctx, gate);
            }
        });
    }
}
