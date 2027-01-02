package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Getting out of a trap room (trapspeed-1225, trapexit-1225; his New Trap runs of 12-25 10:10 and 10:20).
 * <ul>
 * <li>{@code 1225-sim-trap-speedgain}: the chest's blessing makes him faster two ticks into the walk out (chat line, then
 * the server's new movement speed), at three speeds in both traps, two of the runs with every other core kept busy. He never stands and is out in the ticks
 * the walk takes at the new speed. Origin played keys made for the old speed until it was "lost - holding still".</li>
 * <li>{@code 1225-sim-trap-exitwarp}: Dungeons Autopilot with one more room. On the wire: no jump once a move packet has him
 * past the server's edge of the trap, and the next trip's first use goes out at the start of the very next tick, before its
 * move packet, and is taken. Origin jumped outside and warped 8 to 14 ticks later. A fifth run takes the next room's chunks
 * off the client for the walk out and the first warp, with Interactive Map and Chunk Cache off.</li>
 * <li>{@code 1225-sim-trap-giveup}: the trap's route is stopped in the middle of the walk out. He still walks out by the door
 * and the Autopilot plays the other room's route to its end. Origin stopped the Autopilot inside the trap.</li>
 * </ul>
 */
public final class SimTrapLeave1225Tests {

    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    /** What "+18.3 Speed" adds to the movement speed attribute on Hypixel. */
    private static final double GAIN = 0.0134;

    private SimTrapLeave1225Tests() {
    }

    @dev.testkit.harness.RequiresMod("killer560smod")
    public static final class SpeedGain implements FabricClientGameTest {
        /** Trap, map turn, speed, most ticks from the first step to outside, other cores busy. */
        private record Run(String trap, int rot, int speed, int most, boolean load) {
        }

        private static final List<Run> RUNS = List.of(new Run("New Trap", 0, 274, 33, false), new Run("New Trap", 90, 303, 31, true),
                new Run("New Trap", 180, 400, 27, false), new Run("New Trap", 270, 500, 25, false),
                new Run("Old Trap", 0, 274, 18, false), new Run("Old Trap", 90, 400, 14, true), new Run("Old Trap", 180, 500, 12, false));

        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1225-sim-trap-speedgain", (failures, name) -> {
                for (Run r : RUNS) {
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, r.trap, r.rot, (c, f, trap, rot, tag, north) -> {
                        if (trap.equals("New Trap")) {
                            String own = c.computeOnClient(mc -> SimNewTrapHisRoute1205Tests.install());
                            if (!own.startsWith("ok")) {
                                f.add(tag + ": could not install his New Trap route (" + own + ")");
                            }
                        }
                        SimTrapPrePlan1130Tests.setSpeed(c, r.speed);
                        Watch w = new Watch(trap);
                        w.speed = r.speed / 1000.0;
                        w.gain = GAIN;
                        List<Thread> load = r.load ? busyCores() : List.of();
                        try {
                            playAlone(c, w);
                        } finally {
                            load.forEach(Thread::interrupt);
                        }
                        String res = String.format(Locale.ROOT, "%s speed %d%s: faster at tick %d of the walk, out after %d ticks (at most %d), "
                                        + "stood %d, jumped outside %d, lost %d", tag, r.speed, r.load ? " cores busy" : "",
                                w.gainAt < 0 ? -1 : w.gainAt - w.first() + 1, w.exitTicks(), r.most, w.stood(), w.jumpsOutside(w.tick), w.lost);
                        println(name, res);
                        if (w.gainAt < 0 || w.exitTicks() < 0 || w.exitTicks() > r.most || w.stood() > 0 || w.lost > 0) {
                            f.add(res);
                            w.said.forEach(l -> println(name, "  " + l));
                        }
                    });
                }
            });
        }
    }

    @dev.testkit.harness.RequiresMod("killer560smod")
    public static final class ExitWarp implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1225-sim-trap-exitwarp", (failures, name) -> {
                for (int run = 0; run < 5; run++) {
                    int rot = run % 4 * 90;
                    boolean gone = run == 4;
                    String of = rot == 0 || rot == 270 ? "New Trap" : "Old Trap";
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, of, rot, (c, f, trap, r, where, north) -> {
                        String tag = where + (gone ? " next room's chunks gone" : "");
                        SimTrapPrePlan1130Tests.setSpeed(c, 288);
                        Watch w = new Watch(trap);
                        w.wire = true;
                        w.gone = gone;
                        String auto;
                        if (gone) {
                            c.runOnClient(mc -> noKeptChunks(false));
                        }
                        try {
                            auto = autopilot(c, w, north);
                        } finally {
                            if (gone) {
                                c.runOnClient(mc -> noKeptChunks(true));
                            }
                        }
                        if (gone && (w.forgot.size() < 2 || w.cameBack)) {
                            f.add(tag + ": premise: " + w.forgot.size() + " chunks of the next room taken off, back too early " + w.cameBack);
                        }
                        int[] use = w.firstUseOutside();
                        double leap = w.out < 0 || use[0] < 0 ? 0 : w.farthestStep(use[0], use[0] + 6);
                        String res = String.format(Locale.ROOT, "%s: out after %d ticks, first use %d tick(s) after the first move packet outside, "
                                        + "before that tick's own move packet %s, jump keys on the wire outside %d, warped %.1f, refused %d, %s", tag,
                                w.exitTicks(), use[0] < 0 ? -1 : use[0] - w.out, use[1] == 0, use[2], leap, w.refused, auto);
                        println(name, res);
                        w.state.subList(Math.max(0, w.state.size() - 10), w.state.size()).forEach(l -> println(name, "  " + l));
                        if (w.out < 0 || use[0] != w.out + 1 || use[1] != 0 || use[2] > 0 || leap < 3 || w.refused > 0 || !auto.startsWith("ok")) {
                            f.add(res);
                            w.said.forEach(l -> println(name, "  " + l));
                        }
                    });
                }
            });
        }
    }

    @dev.testkit.harness.RequiresMod("killer560smod")
    public static final class GiveUp implements FabricClientGameTest {
        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1225-sim-trap-giveup", (failures, name) -> {
                for (String of : new String[]{"New Trap", "Old Trap"}) {
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, of, of.equals("New Trap") ? 0 : 90, (c, f, trap, r, tag, north) -> {
                        SimTrapPrePlan1130Tests.setSpeed(c, 288);
                        Watch w = new Watch(trap);
                        w.giveUp = true;
                        String auto = autopilot(c, w, north);
                        String res = tag + ": route stopped at tick " + (w.gaveUpAt < 0 ? -1 : w.gaveUpAt - w.first() + 1) + " of the walk out at "
                                + w.gaveUpFrom + ", outside after " + w.exitTicks() + " ticks, " + auto;
                        println(name, res);
                        if (w.gaveUpAt < 0 || w.out < 0 || !auto.startsWith("ok")) {
                            f.add(res);
                            w.said.forEach(l -> println(name, "  " + l));
                        }
                    });
                }
            });
        }
    }

    /** New Trap and Old Trap draw no route nodes while their route plays; the room next door still draws its own. */
    @dev.testkit.harness.RequiresMod("killer560smod")
    public static final class NoNodes implements FabricClientGameTest {
        private static long[] drawStats(ClientGameTestContext c) {
            return c.computeOnClient(mc -> (long[]) ModUnderTest.staticCall("com.killer560.hub.autoroutes.AutoRoutesRenderer",
                    "renderStats", new Class<?>[0], new Object[0]));
        }

        @Override
        public void runTest(ClientGameTestContext ctx) {
            run(ctx, "1226-sim-trap-nonodes", (failures, name) -> {
                for (String of : new String[]{"New Trap", "Old Trap"}) {
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, of, of.equals("New Trap") ? 0 : 90, (c, f, trap, r, tag, north) -> {
                        c.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                                "setShowNodeNumbers", true));
                        if (trap.equals("New Trap")) {
                            String own = c.computeOnClient(mc -> SimNewTrapHisRoute1205Tests.install());
                            if (!own.startsWith("ok")) {
                                f.add(tag + ": could not install his New Trap route (" + own + ")");
                            }
                        }
                        SimTrapPrePlan1130Tests.setSpeed(c, 288);
                        Watch w = new Watch(trap);
                        long[] before = drawStats(c);
                        playAlone(c, w);
                        long[] in = drawStats(c);
                        // The room next door, with a route of its own, must still draw.
                        SimTrapRoutes1121Tests.standOnTile(c, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
                        c.waitTicks(20);
                        JsonObject other = c.computeOnClient(mc -> SimAutoSecretTests.readRooms(mc).stream()
                                .filter(room -> room.name().equals(north)).findFirst()
                                .map(room -> SimApFix1123Tests.spreadRoute(room, "1226-nonodes", 2, 0, -1)).orElse(null));
                        long[] outBefore = null;
                        if (other != null) {
                            SimAutoSecretTests.writeRoutes(c, Map.of(north, other));
                            outBefore = drawStats(c);
                            c.waitTicks(60);
                        }
                        long[] after = drawStats(c);
                        String res = String.format(Locale.ROOT, "%s: walked out after %d ticks, in the trap %d route frames, %d nodes, %d labels;"
                                        + " in %s %d frames, %d nodes", tag, w.exitTicks(), in[3] - before[3], in[4] - before[4],
                                in[9] - before[9], north, outBefore == null ? -1 : after[3] - outBefore[3],
                                outBefore == null ? -1 : after[4] + after[5] - outBefore[4] - outBefore[5]);
                        println(name, res);
                        if (w.exitTicks() < 0 || in[3] != before[3] || in[4] != before[4] || in[9] != before[9]
                                || outBefore == null || after[4] + after[5] <= outBefore[4] + outBefore[5]) {
                            f.add(res);
                        }
                        SimAutoSecretTests.writeRoutes(c, Map.of());
                    });
                }
            });
        }
    }

    interface Body {
        void run(List<String> failures, String name);
    }

    /** One case: both traps' setup, {@code body}, everything put back. */
    static void run(ClientGameTestContext ctx, String name, Body body) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(name)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, name);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        dev.testkit.harness.PearlSpread.set(true);
        try {
            body.run(failures, name);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            watch = null;
            dev.testkit.harness.PearlSpread.set(false);
            stopAutopilot(ctx);
            ctx.runOnClient(mc -> {
                WireCapture.stop();
                ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "remove",
                        new Class<?>[]{String.class}, new Object[]{"New Trap"});
                ModUnderTest.call(ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteStore", "getInstance"), "remove",
                        new Class<?>[]{String.class}, new Object[]{"Old Trap"});
            });
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }

    private static List<Thread> busyCores() {
        List<Thread> out = new ArrayList<>();
        for (int i = 0; i < Runtime.getRuntime().availableProcessors() - 2; i++) {
            Thread t = new Thread(() -> {
                double x = 1;
                while (!Thread.currentThread().isInterrupted()) {
                    x = Math.sin(x) + 1;
                }
                if (x == 7) {
                    System.out.println(x);
                }
            }, "testkit-busy-" + i);
            t.setDaemon(true);
            t.start();
            out.add(t);
        }
        return out;
    }

    /** What happens to him from the trap's secret to past its edge, a tick at a time (sampled at the end of each client tick). */
    static final class Watch {
        final String trap;
        final String awaitNode;
        final String exit;
        double speed;
        double gain;
        /** The connection freezes (LagSpike) this long once, as he falls below {@link #hitchBelow} with the secret taken. */
        int hitchMs;
        double hitchBelow;
        int hitchAt = -1;
        /** Done there and every tick after in place of the freeze, on the client thread. */
        Runnable atHitch;
        boolean giveUp;
        boolean wire;
        private final double x0 = -200 + 32 * SimTrapRoutes1121Tests.TRAP_X;
        private final double z0 = -200 + 32 * SimTrapRoutes1121Tests.TRAP_Z;
        private final List<Vec3> at = new ArrayList<>();
        private final List<Boolean> jumps = new ArrayList<>();
        final List<String> said = new ArrayList<>();
        private long seen = LogTap.mark();
        int tick = -1;
        int awaitAt = -1;
        int landAt = -1;
        /** The room's own chest is taken by Secret Aura: nothing is counted for him, and all is noted from the landing on. */
        boolean real;
        int secretAt = -1;
        int walkAt = -1;
        int gainAt = -1;
        int gaveUpAt = -1;
        Vec3 gaveUpFrom;
        int out = -1;
        int wireFrom = -1;
        int lost;
        int refused;
        boolean left;
        /** Takes the next room's own chunks off the client from the walk out's start to six ticks after he is outside. */
        boolean gone;
        boolean cameBack;
        final List<int[]> forgot = new ArrayList<>();
        final List<String> state = new ArrayList<>();

        Watch(String trap) {
            this(trap, trap.equals("New Trap") ? 6 : 4, trap.equals("New Trap") ? "Path #7 -> #8" : "Path #4 -> #5");
        }

        /** {@code awaitNode} waits for the secret; {@code exit} names the walk out in the log, null: it starts with the secret. */
        Watch(String trap, int awaitNode, String exit) {
            this.trap = trap;
            this.awaitNode = "Node #" + awaitNode + " ";
            this.exit = exit;
        }

        boolean outside(Vec3 p) {
            return p.x < x0 || p.x > x0 + 30 || p.z < z0 || p.z > z0 + 30;
        }

        /** Where he was on the first tick outside, or null. */
        Vec3 outAt() {
            return out < 0 ? null : at.get(out);
        }

        /** Out over the edge with the smaller coordinate, a block farther from the room's middle than the other two. */
        boolean lowSide(Vec3 p) {
            return p.x < x0 || p.z < z0;
        }

        private double step(int t) {
            return t <= 0 || t >= at.size() ? 0 : Math.hypot(at.get(t).x - at.get(t - 1).x, at.get(t).z - at.get(t - 1).z);
        }

        /** The first tick of the walk out that moved him over the ground. */
        int first() {
            for (int t = Math.max(walkAt, 1); walkAt >= 0 && t < at.size(); t++) {
                if (step(t) > 0.02 && Math.abs(at.get(t).y - at.get(t - 1).y) < 0.7) {
                    return t;
                }
            }
            return -1;
        }

        int exitTicks() {
            return out < 0 || first() < 0 ? -1 : out - first() + 1;
        }

        /** Ticks he stood between the first step and the way out, the second one on (the first ones are slow). */
        int stood() {
            int n = 0;
            int end = out < 0 ? at.size() : out;
            for (int t = first() + 2; first() >= 0 && t < end; t++) {
                n += step(t) < 0.05 ? 1 : 0;
            }
            return n;
        }

        int jumpsOutside(int until) {
            int n = 0;
            for (int t = out; out >= 0 && t < Math.min(until, jumps.size()); t++) {
                n += jumps.get(t) ? 1 : 0;
            }
            return n;
        }

        /** What the next warp waits on, at the end of this tick. */
        private String state(Minecraft mc) {
            StringBuilder b = new StringBuilder("state t" + tick + (out == tick ? " OUT" : "") + " held "
                    + mc.player.getMainHandItem().getHoverName().getString() + " sneakSent " + mc.player.getLastSentInput().shift());
            try {
                Class<?> ce = Class.forName("com.killer560.hub.livemap.autoclear.ClearExecutor");
                for (String n : new String[]{"clientTicks", "swappedOnTick", "swappedInTickOn", "sendNow", "pendingInteract",
                        "waitReason", "handBack"}) {
                    var field = ce.getDeclaredField(n);
                    field.setAccessible(true);
                    Object v = field.get(null);
                    b.append(' ').append(n).append('=').append(v instanceof float[] a ? Arrays.toString(a) : v);
                }
            } catch (ReflectiveOperationException e) {
                b.append(' ').append(e);
            }
            return b.toString();
        }

        double farthestStep(int from, int to) {
            double d = 0;
            for (int t = from; t <= to; t++) {
                d = Math.max(d, step(t));
            }
            return d;
        }

        /** {tick of the first item use after the first move packet outside (-1 none), move packets before it in its tick, jump keys pressed between the two}. */
        int[] firstUseOutside() {
            int t = wireFrom + 1;
            int moves = 0;
            int jumped = 0;
            for (WireCapture.Sent s : WireCapture.snapshot()) {
                if (s.type().contains("client_tick_end")) {
                    t++;
                    moves = 0;
                } else if (s.type().contains("move_player")) {
                    moves++;
                } else if (s.type().contains("player_input") && out >= 0 && t > out) {
                    jumped += (s.bytes()[s.bytes().length - 1] & 0x10) != 0 ? 1 : 0;
                } else if (s.className().endsWith("ServerboundUseItemPacket") && out >= 0 && t > out) {
                    return new int[]{t, moves, jumped};
                }
            }
            return new int[]{-1, 0, jumped};
        }

        /** Every loaded chunk of the room behind the trap's door that is no chunk of the trap's. */
        private void forgetNextRoom(Minecraft mc) {
            int nx = (int) x0 + 32 * (SimTrapRoutes1121Tests.NX - 2);
            int nz = (int) z0 + 32 * (SimTrapRoutes1121Tests.NZ - 2);
            for (int cx = nx >> 4; cx <= nx + 30 >> 4; cx++) {
                for (int cz = nz >> 4; cz <= nz + 30 >> 4; cz++) {
                    boolean traps = cx >= (int) x0 >> 4 && cx <= (int) x0 + 30 >> 4 && cz >= (int) z0 >> 4 && cz <= (int) z0 + 30 >> 4;
                    if (!traps && mc.level.getChunkSource().hasChunk(cx, cz)) {
                        mc.getConnection().handleForgetLevelChunk(new ClientboundForgetLevelChunkPacket(new ChunkPos(cx, cz)));
                        if (!mc.level.getChunkSource().hasChunk(cx, cz)) {
                            forgot.add(new int[]{cx, cz});
                        }
                    }
                }
            }
        }

        private void resend(Minecraft mc) {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            List<int[]> back = List.copyOf(forgot);
            server.execute(() -> {
                var level = server.overworld();
                for (int[] k : back) {
                    server.getPlayerList().getPlayer(id).connection.send(new ClientboundLevelChunkWithLightPacket(
                            level.getChunk(k[0], k[1]), level.getLightEngine(), null, null));
                }
            });
        }

        private void sample(Minecraft mc) {
            tick++;
            at.add(mc.player.position());
            jumps.add(mc.player.input.keyPresses.jump());
            long from = LogTap.mark(); // real: what the server thread logs during the loop belongs to the next tick
            for (String l : LogTap.since(seen)) {
                if (landAt < 0 && l.contains("Start-node warp landed")) {
                    landAt = tick;
                    walkAt = real ? tick : walkAt;
                }
                if (real && secretAt < 0 && landAt >= 0 && l.contains("Sim secret counted: ")) {
                    secretAt = tick;
                }
                if (awaitAt < 0 && l.contains(awaitNode) && l.contains(" begins: player (")) {
                    awaitAt = tick;
                }
                // Autopilot lets the await go by itself, so the walk can start before the lever below.
                if (awaitAt >= 0 && walkAt < 0 && l.contains("[TrapWalk] " + exit) && l.contains("walk starts at")) {
                    walkAt = tick;
                    if (wire) {
                        wireFrom = tick;
                        WireCapture.start();
                    }
                }
                lost += walkAt >= 0 && l.contains("holding still") ? 1 : 0;
                refused += walkAt >= 0 && l.contains("cannot use abilities in this room") ? 1 : 0;
                left |= l.contains("[AutoTrap] left " + trap);
                if (walkAt >= 0 && said.size() < (real ? 900 : 60) && (l.contains("[TrapWalk]") || l.contains("[AutoTrap]") || l.contains("[AutoSecret]")
                        || l.contains("[AutoRoutes] Node #") || real && (l.contains("[AutoRoutes]") || l.contains("Sim secret")))) {
                    said.add("t" + (tick - walkAt) + " " + l.substring(Math.max(0, l.indexOf('['))));
                }
            }
            seen = real ? from : LogTap.mark();
            if (!real && awaitAt >= 0 && secretAt < 0 && walkAt < 0 && tick >= awaitAt + 10) {
                // The sim's trap places no secret: one is counted through AwaitEvents' own click path.
                BlockPos lever = mc.player.blockPosition().above(4);
                mc.level.setBlock(lever, Blocks.LEVER.defaultBlockState(), 3);
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.AwaitEvents", "onLocalBlockClick",
                        new Class<?>[]{BlockPos.class}, new Object[]{lever});
                mc.level.setBlock(lever, Blocks.AIR.defaultBlockState(), 3);
                secretAt = tick;
                if (exit == null) {
                    walkAt = tick;
                }
            }
            if (walkAt >= 0 && out < 0 && outside(at.get(tick))) {
                out = tick;
            }
            if (wire && walkAt >= 0 && (out < 0 || tick <= out + 6)) {
                state.add(state(mc));
            }
            if (gone && tick == walkAt) {
                forgetNextRoom(mc);
            }
            if (gone && out >= 0 && tick <= out + 6) {
                cameBack |= forgot.stream().anyMatch(k -> mc.level.getChunkSource().hasChunk(k[0], k[1]));
            }
            if (gone && out >= 0 && tick == out + 7) {
                resend(mc);
            }
            int walked = first() < 0 ? -1 : tick - first();
            if (gain > 0 && gainAt < 0 && walked >= 1) {
                gainAt = tick + 1;
                var server = mc.getSingleplayerServer();
                var id = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(id);
                    sp.sendSystemMessage(Component.literal("     Granted you +18.3\u2726 Speed."));
                    sp.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(speed + gain);
                });
            }
            if (giveUp && gaveUpAt < 0 && walked >= 4) {
                gaveUpAt = tick;
                gaveUpFrom = at.get(tick);
                Mod.staticCall("modules.Activities", "stop", "autoroutes", "the testkit stopped it");
            }
        }
    }

    private static Watch watch;
    private static boolean registered;

    static void watch(ClientGameTestContext ctx, Watch w) {
        ctx.runOnClient(mc -> {
            watch = w;
            if (!registered) {
                registered = true;
                ClientTickEvents.END_CLIENT_TICK.register(c -> {
                    if (watch != null && c.player != null && c.level != null) {
                        watch.sample(c);
                    }
                });
            }
        });
    }

    /** The trap's route started from outside, until ten ticks after he is out of the room. */
    static void playAlone(ClientGameTestContext ctx, Watch w) {
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        String layout = "com.killer560.hub.livemap.DungeonLayout";
        for (int i = 0; i < 300 && ctx.computeOnClient(mc ->
                SimTrapRoutes1121Tests.roomNamed(ModUnderTest.staticCall(layout, "capture"), w.trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
        watch(ctx, w);
        ctx.runOnClient(mc -> {
            Object l = ModUnderTest.staticCall(layout, "capture");
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.AutoRoutesFeature", "warpToStartNode",
                    new Class<?>[]{SimTrapRoutes1121Tests.layoutClass(), int.class},
                    new Object[]{l, SimTrapRoutes1121Tests.roomNamed(l, w.trap)});
        });
        for (int t = 0; t < 1200 && !(w.out >= 0 && w.tick > w.out + 10) && !(w.walkAt >= 0 && w.tick > w.walkAt + 300); t++) {
            ctx.waitTicks(1);
            // atHitch: by the node alone, as a bat can meet its wait with the chest never shown and no secret counted.
            if (w.hitchMs > 0 && w.hitchAt < 0 && (w.secretAt >= 0 || w.atHitch != null && w.awaitAt >= 0)) {
                ctx.runOnClient(mc -> hitch(mc, w));
            }
            if (w.atHitch != null && w.hitchAt >= 0) {
                ctx.runOnClient(mc -> w.atHitch.run());
            }
        }
        ctx.runOnClient(mc -> watch = null);
    }

    private static void hitch(Minecraft mc, Watch w) {
        if (mc.player.getY() < w.hitchBelow) {
            w.hitchAt = w.tick;
            if (w.atHitch != null) {
                return;
            }
            dev.testkit.harness.LagSpike.start(w.hitchMs);
        }
    }

    /** Dungeons Autopilot over the trap and {@code north}, whose route is written once the trap's plays. @return "ok ..." when that route played to its end */
    private static String autopilot(ClientGameTestContext ctx, Watch w, String north) {
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setLegitMode", false);
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            for (String off : new String[]{"setBloodFirst", "setDoPuzzles", "setInstaClear", "setAutoClearRooms"}) {
                ModUnderTest.set(as, off, false);
            }
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
        });
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        JsonObject route = null;
        for (int i = 0; i < 300 && route == null; i += 10) {
            ctx.waitTicks(10);
            route = ctx.computeOnClient(mc -> SimAutoSecretTests.readRooms(mc).stream().filter(r -> r.name().equals(north))
                    .findFirst().map(r -> SimApFix1123Tests.spreadRoute(r, "1225-sim-trap", 2, 0, -1)).orElse(null));
        }
        if (route == null) {
            return "no two-node route fits " + north;
        }
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset");
            Mod.call(Mod.field("autoroutes.SecretCoverage", "LEARNED"), "clearForTest");
            ((Map<?, ?>) Mod.field("autoroutes.SecretCoverage", "CACHE")).clear();
        });
        watch(ctx, w);
        long mark = LogTap.mark();
        boolean started = Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "startAutopilot")));
        boolean written = false;
        String end = started ? null : "the Autopilot did not start";
        for (int t = 0; t < 20 * 90 && end == null; t++) {
            ctx.waitTicks(1);
            if (!written && "ROUTE".equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "phaseName")))
                    && w.trap.equals(SimTrapRoutes1121Tests.liveRoomName(ctx))) {
                written = true;
                SimAutoSecretTests.writeRoutes(ctx, Map.of(north, route));
            }
            for (String l : t % 5 == 0 ? LogTap.since(mark) : List.<String>of()) {
                if (l.contains("[AutoSecret] route " + north + " finished")) {
                    end = "ok, " + north + "'s route finished at " + t;
                } else if (end == null && l.contains("a trap room: no etherwarp or ability works in one")) {
                    end = "the Autopilot stopped in the trap room";
                }
            }
        }
        ctx.runOnClient(mc -> watch = null);
        stopAutopilot(ctx);
        return end != null ? end : north + "'s route (written " + written + ") never finished";
    }

    /** Interactive Map, its Keep Chunks Loaded and Chunk Cache off; {@code back}: the map on again, as the floors have it. */
    private static void noKeptChunks(boolean back) {
        Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
        ModUnderTest.set(map, "setInteractiveMapEnabled", back);
        if (!back) {
            ModUnderTest.set(map, "setKeepChunksLoaded", false);
            ModUnderTest.turnOff("com.killer560.hub.chunkcache.ChunkCacheConfig", "setEnabled");
        }
    }

    private static void stopAutopilot(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
            }
        });
        SimAutoSecretTests.writeRoutes(ctx, Map.of());
    }
}
