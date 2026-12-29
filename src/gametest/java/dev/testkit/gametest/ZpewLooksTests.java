package dev.testkit.gametest;

import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * 1027-zpewlk-* - etherwarps at DIFFERENT looks inside one client tick (killer560, 2026-10-27: "Can you make it etherwarp
 * different directions during the same tick?"). On a 16 x 24 floor each warp of a burst goes 8 blocks a new way (+x, +z,
 * -x, +z, +x), cast by the server from the landing before, so every landing is known in advance.
 *
 * <p>Shapes measured against GrimAC 2.3.74, each shot on its own server mark so its flags are its own:
 * <ul>
 *   <li>{@code bare} (harness): n uses at n looks, nothing between. Expected BadPacketsJ.</li>
 *   <li>{@code before} (harness): look packet THEN use, per warp (how a 1.8 server picks up a look). Expected BadPacketsJ:
 *       the check wants each use's look reported by the NEXT tick packet.</li>
 *   <li>{@code after} (harness, no bank): use then a look-only packet carrying that look, the last use reported by the
 *       tick's own move. Every look packet is an extra tick for Timer; the flags are recorded, not demanded.</li>
 *   <li>{@code aimed} (the mod: ZPEW Aimed Warps with a Blink Charge bank): n presses queued in one tick at n looks; the mod
 *       sends each in a banked tick. Must be clean, every warp landing where planned.</li>
 *   <li>{@code aimed-nobank}: the same presses with Charge off - the mod must leave them to vanilla (one look).</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class ZpewLooksTests implements FabricClientGameTest {

    static final String ZP = ZpewCampaignTests.ZP;
    static final String ZP_CFG = ZpewCampaignTests.ZP_CFG;
    static final int X0 = ZpewMultiTickTests.X0;
    static final int Y = ZpewMultiTickTests.Y;
    static final int SQ_Z = ZpewMultiTickTests.SQ_Z;
    // A zigzag, not a square: five turns of a whole circle put a 360 between the first press and the last, and a client
    // whose look jumps 360 in one move is GrimAC AimModulo360 with or without the mod (1027-zpewlk n=5, first runs).
    static final int[][] DIRS = {{1, 0}, {0, 1}, {-1, 0}, {0, 1}, {1, 0}};
    static final int[] LATENCIES = {0, 50, 150, 300};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (Runnable r : new Runnable[]{() -> lcewSame(ctx, 0), () -> lcewSame(ctx, 150),
                () -> startSame(ctx, "water", dev.testkit.gametest.SameTick.Act.SWAP),
                () -> startSame(ctx, "water", dev.testkit.gametest.SameTick.Act.TP),
                () -> startSame(ctx, "slab", dev.testkit.gametest.SameTick.Act.SWAP),
                () -> startSame(ctx, "slab", dev.testkit.gametest.SameTick.Act.TP)}) {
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

    /** Feet after k warps of the square (k = 0: the start). */
    static Vec3 feet(int k) {
        double x = X0 + 0.5;
        double z = SQ_Z + 0.5;
        for (int i = 0; i < k; i++) {
            x += 8 * DIRS[i][0];
            z += 8 * DIRS[i][1];
        }
        return new Vec3(x, k == 0 ? Y : Y + 0.05, z);
    }

    /** The look (absolute yaw, pitch) for warp k (1-based) from warp k-1's landing to the floor 8 ahead. */
    static float[] lookFor(int k) {
        Vec3 from = feet(k - 1);
        Vec3 to = feet(k);
        return ZpewCampaignTests.aim(from.add(0, 1.27, 0), new Vec3(to.x, Y, to.z));
    }

    /** {@code yaw} as a turn from his running yaw (never an absolute jump across the seam: AimModulo360). */
    static float rel(Minecraft mc, float yaw) {
        return mc.player.getYRot() + Mth.wrapDegrees(yaw - mc.player.getYRot());
    }

    static void use(Minecraft mc, float yaw, float pitch) {
        try {
            var getter = net.minecraft.client.multiplayer.ClientLevel.class.getDeclaredMethod("getBlockStatePredictionHandler");
            getter.setAccessible(true);
            var handler = (net.minecraft.client.multiplayer.prediction.BlockStatePredictionHandler) getter.invoke(mc.level);
            try (var h = handler.startPredicting()) {
                mc.getConnection().send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, h.currentSequence(), yaw, pitch));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    static void rot(Minecraft mc, float yaw, float pitch) {
        mc.getConnection().send(new ServerboundMovePlayerPacket.Rot(yaw, pitch, mc.player.onGround(), mc.player.horizontalCollision));
    }


    /** Set for the mod's bursts: {@link #shot} waits for the burst to go before its fixed wait. */
    static boolean waitAimed;

    /** {@code flags}: the checks GrimAC failed in the shot's window; {@code before}: since the window before it (the
     *  teleports to the start, the bank's fill, the look). {@code held}: the ping answers that went out right before the
     *  confirm of each teleport to the start. */
    record Result(int uses, int ticks, int warps, List<Vec3> tps, List<String> flags, List<String> before, List<Integer> held) {
        boolean clean() {
            return flags.isEmpty() && before.isEmpty();
        }

        /** Charge held a second of answers through the teleport to the start and sent them with its confirm. */
        boolean keptTeleport() {
            return held.stream().anyMatch(n -> n >= 6);
        }
    }

    /** The checks GrimAC failed since the last mark, one entry a line ("*": an experimental check). */
    static List<String> failed(Scenario scenario) {
        List<String> out = new ArrayList<>();
        for (String f : scenario.flags()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("failed ([A-Za-z0-9]+\\*?)").matcher(f);
            out.add(m.find() ? m.group(1) : f);
        }
        return out;
    }

    static Result shot(ClientGameTestContext ctx, TestServer server, Hx hx, Scenario scenario, String who, int lat, String label,
                       Runnable fire, int n) {
        Vec3 s = feet(0);
        dev.testkit.harness.WireCapture.start();
        ZpewCampaignTests.tpTo(ctx, server, who, s.x, s.y, s.z, true);
        float[] l1 = lookFor(1);
        ZpewCampaignTests.look(ctx, l1[0], l1[1]);
        ctx.waitTicks(3);
        List<Integer> held = BlinkTests.heldAtTeleports(dev.testkit.harness.WireCapture.snapshot());
        List<String> before = failed(scenario);
        server.mark();
        int w0 = ZpewCampaignTests.counters(ctx, hx).warps();
        ctx.runOnClient(mc -> ZpewMultiTickTests.USES.clear());
        ZpewCampaignTests.captureStart(ctx);
        long sent0 = ZpewCampaignTests.num(ctx, "aimedWarpsSent");
        ctx.runOnClient(mc -> {
            dev.testkit.harness.WireCapture.describe = ZpewLooksTests::describe;
            dev.testkit.harness.WireCapture.start();
        });
        fire.run();
        if (waitAimed) {
            // A burst after a kept teleport waits for Blink's bank to be covered (at most 3 s): wait for it to go.
            for (int i = 0; i < 100 && ZpewCampaignTests.num(ctx, "aimedWarpsSent") == sent0; i++) {
                ctx.waitTicks(1);
            }
        }
        ctx.waitTicks(30 + lat / 25 + 2 * n);
        ZpewCampaignTests.captureStop(ctx);
        int warps = ZpewCampaignTests.counters(ctx, hx).warps() - w0;
        List<ZpewMultiTickTests.Use> uses;
        synchronized (ZpewMultiTickTests.USES) {
            uses = new ArrayList<>(ZpewMultiTickTests.USES);
        }
        TreeSet<Long> ticks = new TreeSet<>();
        uses.forEach(u -> ticks.add(u.tick()));
        List<Vec3> tps;
        synchronized (ZpewCampaignTests.TELEPORTS) {
            tps = new ArrayList<>(ZpewCampaignTests.TELEPORTS);
        }
        List<String> flags = failed(scenario);
        server.mark();
        StringBuilder at = new StringBuilder();
        for (Vec3 t : tps) {
            at.append(String.format(Locale.ROOT, " (%+.1f,%+.1f)", t.x - X0, t.z - SQ_Z));
        }
        scenario.log(String.format(Locale.ROOT, "%s: %d use(s) in client tick(s) %s, %d server warp(s), landings [%s ], flags %s, "
                + "before it %s, answers behind the teleport to the start %s", label, uses.size(), ticks, warps, at, flags, before, held));
        ctx.runOnClient(mc -> {
            dev.testkit.harness.WireCapture.stop();
            dev.testkit.harness.WireCapture.describe = null;
        });
        if (label.startsWith("aimed")) {
            lastTurns = useTurns(dev.testkit.harness.WireCapture.snapshot());
            wireLog(scenario, label);
        }
        return new Result(uses.size(), ticks.size(), warps, tps, flags, before, held);
    }

    /** The serverbound packets as the encoder wrote them (the real wire order, after Blink's holds): move and use
     *  packets with their rotation. zpew263-1101: a BadPacketsJ seen only at 0 ms needed the wire, not the hand-off. */
    static String describe(Object p) {
        if (p instanceof ServerboundUseItemPacket u) {
            return String.format(Locale.ROOT, "USE %.4f/%.4f seq %d", dev.testkit.compat.McPackets.useItemYRot(u),
                    dev.testkit.compat.McPackets.useItemXRot(u), dev.testkit.compat.McPackets.useItemSequence(u));
        }
        if (p instanceof ServerboundMovePlayerPacket m) {
            String k = m.hasPosition() ? (m.hasRotation() ? "posrot" : "pos") : (m.hasRotation() ? "rot" : "status");
            return m.hasRotation() ? String.format(Locale.ROOT, "move-%s %.4f/%.4f", k, m.getYRot(0), m.getXRot(0)) : "move-" + k;
        }
        String n = p.getClass().getSimpleName();
        return n.startsWith("Serverbound") ? n.substring(11).replace("Packet", "") : n;
    }

    /**
     * The yaw turns GrimAC's DuplicateRotPlace judges item uses by, from a wire written with {@link #describe}: for each
     * move carrying a look that follows a use, its turn from the look before it (one per move, as GrimAC judges only the
     * first place after a rotation). Small turns stay in: GrimAC compares a click with the click before it, whatever its turn.
     */
    static List<Float> useTurns(List<dev.testkit.harness.WireCapture.Sent> wire) {
        List<Float> out = new ArrayList<>();
        float last = Float.NaN;
        boolean used = false;
        for (dev.testkit.harness.WireCapture.Sent w : wire) {
            String t = w.text();
            if (t.startsWith("USE")) {
                used = true;
            } else if (t.startsWith("move-") && t.contains("/")) {
                float yaw = Float.parseFloat(t.substring(t.indexOf(' ') + 1).split("/")[0]);
                float turn = Math.abs(yaw - last);
                if (used && !Float.isNaN(turn)) {
                    out.add(turn);
                }
                used = false;
                last = yaw;
            }
        }
        return out;
    }

    /** The first of {@link #useTurns} over 2 degrees that equals the one before it (what DuplicateRotPlace flags), or null. */
    static String repeatedUseTurn(List<Float> turns) {
        for (int i = 1; i < turns.size(); i++) {
            if (turns.get(i) > 2f && Math.abs(turns.get(i) - turns.get(i - 1)) < 0.0005f) {
                return "#" + (i + 1) + " " + turns.get(i);
            }
        }
        return null;
    }

    /** {@link #useTurns} of the last aimed {@link #shot}. */
    static List<Float> lastTurns = List.of();

    /** One line per wire packet from the first use_item -3 packets to the end of the window, with a BadPacketsJ replay. */
    static void wireLog(Scenario scenario, String label) {
        List<dev.testkit.harness.WireCapture.Sent> w = dev.testkit.harness.WireCapture.snapshot();
        int first = -1;
        for (int i = 0; i < w.size(); i++) {
            if (w.get(i).text().startsWith("USE")) {
                first = i;
                break;
            }
        }
        if (first < 0) {
            scenario.log("  wire " + label + ": no use_item on the wire (" + w.size() + " packets)");
            return;
        }
        long t0 = w.get(first).nanos();
        StringBuilder sb = new StringBuilder();
        int shown = 0;
        float[] held = null;
        boolean tpAnswer = false;
        boolean moved = false;
        float yaw = Float.NaN;
        float pitch = Float.NaN;
        for (int i = Math.max(0, first - 3); i < w.size() && shown < 80; i++, shown++) {
            String t = w.get(i).text();
            String mark = "";
            if (t.startsWith("USE")) {
                String[] a = t.substring(4).split(" ")[0].split("/");
                held = new float[]{Float.parseFloat(a[0]), Float.parseFloat(a[1])};
            } else if (t.startsWith("move-")) {
                if (t.contains("/")) {
                    String[] a = t.substring(t.indexOf(' ') + 1).split("/");
                    yaw = Float.parseFloat(a[0]);
                    pitch = Float.parseFloat(a[1]);
                }
                if (tpAnswer) {
                    tpAnswer = false;
                } else {
                    moved = true;
                    if (held != null && (Math.abs(held[0] - yaw) > 0.005f || Math.abs(held[1] - pitch) > 0.005f)) {
                        mark = "  <-- J? use " + held[0] + "/" + held[1];
                    }
                    held = null;
                }
            } else if (t.equals("AcceptTeleportation")) {
                tpAnswer = true;
            } else if (t.equals("ClientTickEnd")) {
                if (!moved && held != null && (Math.abs(held[0] - yaw) > 0.005f || Math.abs(held[1] - pitch) > 0.005f)) {
                    mark = "  <-- J? (tick-end) use " + held[0] + "/" + held[1];
                }
                if (!moved) {
                    held = null;
                }
                moved = false;
            }
            sb.append(String.format(Locale.ROOT, "%n    %+7.1f ms %s%s", (w.get(i).nanos() - t0) / 1e6, t, mark));
        }
        scenario.log("  wire " + label + ":" + sb);
    }

    /**
     * True when every landing is the planned square corner, in order. A position packet repeating the one before it is the
     * vanilla server re-sending a teleport whose confirm Blink Charge still holds behind its ping answer (more than 20
     * ticks: {@code ServerGamePacketListenerImpl} re-sends), "in place (re-sync)" in Blink's log - not a warp.
     */
    static boolean landedAll(Result r, int n) {
        List<Vec3> tps = new ArrayList<>();
        for (Vec3 t : r.tps()) {
            if (tps.isEmpty() || tps.get(tps.size() - 1).distanceTo(t) > 0.1) {
                tps.add(t);
            }
        }
        if (r.warps() != n || tps.size() != n) {
            return false;
        }
        for (int k = 1; k <= n; k++) {
            Vec3 want = feet(k);
            Vec3 got = tps.get(k - 1);
            if (Math.abs(got.x - want.x) > 0.01 || Math.abs(got.z - want.z) > 0.01) {
                return false;
            }
        }
        return true;
    }



    /**
     * 1110-zpew-lcew-same-swap[-lagN] (flaghunt-1110): Left Click Etherwarp (a predicted warp from his left click with the
     * AOTV) while HIS scroll between two AOTVs goes into every client tick ({@link dev.testkit.gametest.SameTick}); with
     * and without latency. Each of three clicks must warp once on the server, a GrimAC tick must carry the feature's use
     * and his slot change, and GrimAC says nothing (default and experimental checkouts). Cheat jar only.
     */
    static void lcewSame(ClientGameTestContext ctx, int lat) {
        String name = "1110-zpew-lcew-same-swap" + (lat > 0 ? "-lag" + lat : "");
        if (!Mod.isCheat()) {
            Scenario.skipped(name, "Left Click Etherwarp is cheat-only");
            return;
        }
        List<ZpewCampaignTests.Station> lanes = List.of(new ZpewCampaignTests.Station("lcew", 4, List.of(), null, 0, 0, true, ""));
        Scenario.run(ctx, name, (server, scenario) -> ZpewCampaignTests.buildStations(server, lanes), (server, scenario) -> {
            Hx hx = null;
            dev.testkit.gametest.SameTick[] st = {null};
            List<String> problems = new ArrayList<>();
            try {
                hx = ZpewCampaignTests.setUp(ctx, 4);
                String who = ZpewCampaignTests.name(ctx);
                hx.give(1, ZpewCampaignTests.aotv(4));
                ctx.runOnClient(mc -> Mod.set(ZpewCampaignTests.LC_CFG, "setEnabled", true));
                ctx.runOnClient(mc -> Mod.call(Mod.cfg(ZP_CFG), "setWorksForByName", "LEFT_CLICK", true));
                ZpewCampaignTests.latency(ctx, lat);
                ctx.getInput().holdKey(o -> o.keyShift);
                st[0] = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(dev.testkit.gametest.SameTick.Act.SWAP, 1,
                        p -> p instanceof ServerboundUseItemPacket, 0, 1));
                for (int rep = 0; rep < 3; rep++) {
                    ZpewCampaignTests.tpTo(ctx, server, who, ZpewCampaignTests.X0 + 0.5, ZpewCampaignTests.Y,
                            ZpewCampaignTests.Z0 + 0.5, true);
                    ZpewCampaignTests.Shot sh = ZpewCampaignTests.shot(ctx, hx, "lcew-same rep " + rep, () -> {
                        float[] a = ZpewCampaignTests.aim(new Vec3(ZpewCampaignTests.X0 + 0.5, ZpewCampaignTests.Y + 1.27,
                                ZpewCampaignTests.Z0 + 0.5), new Vec3(ZpewCampaignTests.X0 + 16.5, ZpewCampaignTests.Y,
                                ZpewCampaignTests.Z0 + 0.5));
                        ZpewCampaignTests.look(ctx, a[0], a[1]);
                        ctx.getInput().pressKey(o -> o.keyAttack);
                    }, lat);
                    scenario.log(sh.line());
                    if (sh.warps() != 1) {
                        problems.add("rep " + rep + ": " + sh.warps() + " server warp(s) (want 1): " + sh.line());
                    }
                }
                dev.testkit.gametest.SameTick done = st[0];
                ctx.runOnClient(mc -> done.close());
                st[0] = null;
                scenario.log(name + ": " + done.report());
                String why = done.verdict("left click etherwarp");
                if (why != null) {
                    problems.add(why);
                }
            } finally {
                if (st[0] != null) {
                    dev.testkit.gametest.SameTick open = st[0];
                    ctx.runOnClient(mc -> open.close());
                }
                ZpewCampaignTests.latency(ctx, 0);
                ctx.runOnClient(mc -> Mod.set(ZpewCampaignTests.LC_CFG, "setEnabled", false));
                ZpewCampaignTests.tearDown(ctx, hx);
            }
            if (!problems.isEmpty()) {
                throw new AssertionError(name + ": " + problems);
            }
        });
    }
    /**
     * 1111-zpew-start-&lt;water|slab&gt;-same-&lt;swap|tp&gt; (fhA2-1111): a Zero Ping Etherwarp started from a pool tile (feet in
     * water) or from a bottom slab (feet half a block up), three times, while HIS scroll between two AOTVs goes into every
     * client tick, or a server teleport in place lands with each press (his accept goes out around the use). Each press must
     * warp once on the server, a GrimAC tick must carry the use with his slot change (swap), and GrimAC says nothing
     * (default and experimental checkouts). Cheat jar only.
     */
    static void startSame(ClientGameTestContext ctx, String terrain, dev.testkit.gametest.SameTick.Act act) {
        String name = "1111-zpew-start-" + terrain + "-same-" + act.name().toLowerCase(Locale.ROOT);
        if (!Mod.isCheat()) {
            Scenario.skipped(name, "Zero Ping Etherwarp is cheat-only");
            return;
        }
        boolean water = terrain.equals("water");
        int x0 = ZpewCampaignTests.X0;
        int z0 = ZpewCampaignTests.Z0;
        int y = ZpewCampaignTests.Y;
        List<String> setup = water
                ? List.of(ZpewCampaignTests.fill(x0 - 1, y - 2, z0 - 1, x0 + 1, y - 2, z0 + 1, "stone"),
                        ZpewCampaignTests.fill(x0 - 1, y - 1, z0 - 1, x0 + 1, y - 1, z0 + 1, "water"))
                : List.of(ZpewCampaignTests.sb(x0, y - 1, z0, "stone_slab[type=bottom]"));
        double feetY = water ? y - 1 : y - 0.5;
        List<ZpewCampaignTests.Station> lanes = List.of(new ZpewCampaignTests.Station("start-" + terrain, 4, setup, null, 0, 0, true, ""));
        Scenario.run(ctx, name, (server, scenario) -> ZpewCampaignTests.buildStations(server, lanes), (server, scenario) -> {
            Hx hx = null;
            dev.testkit.gametest.SameTick[] st = {null};
            List<String> problems = new ArrayList<>();
            try {
                hx = ZpewCampaignTests.setUp(ctx, 4);
                String who = ZpewCampaignTests.name(ctx);
                hx.give(1, ZpewCampaignTests.aotv(4));
                ctx.getInput().holdKey(o -> o.keyShift);
                st[0] = ctx.computeOnClient(mc -> dev.testkit.gametest.SameTick.start(act, 1,
                        p -> p instanceof ServerboundUseItemPacket, 0, 1));
                // A teleport case runs six presses, the press 0, 1 or 2 ticks behind the /tp, so some accept shares the use's tick.
                int reps = act == dev.testkit.gametest.SameTick.Act.TP ? 6 : 3;
                for (int rep = 0; rep < reps; rep++) {
                    ZpewCampaignTests.tpTo(ctx, server, who, x0 + 0.5, feetY, z0 + 0.5, true);
                    boolean there = ctx.computeOnClient(mc -> water ? mc.player.isInWater() : Math.abs(mc.player.getY() - feetY) < 0.01);
                    if (!there) {
                        problems.add("rep " + rep + ": he did not start " + (water ? "in the water" : "on the slab") + " (nothing tested)");
                    }
                    int behind = rep % 3;
                    ZpewCampaignTests.Shot sh = ZpewCampaignTests.shot(ctx, hx, terrain + "-same rep " + rep, () -> {
                        float[] a = ZpewCampaignTests.aim(new Vec3(x0 + 0.5, feetY + 1.27, z0 + 0.5),
                                new Vec3(x0 + 16.5, y, z0 + 0.5));
                        ZpewCampaignTests.look(ctx, a[0], a[1]);
                        if (act == dev.testkit.gametest.SameTick.Act.TP) {
                            server.command("execute as " + who + " at @s run tp @s ~ ~ ~");
                            ctx.waitTicks(behind);
                        }
                        ctx.getInput().pressKey(o -> o.keyUse);
                    }, 0);
                    scenario.log(sh.line());
                    if (sh.warps() < 1) {
                        problems.add("rep " + rep + ": no server warp (want 1): " + sh.line());
                    }
                }
                dev.testkit.gametest.SameTick done = st[0];
                ctx.runOnClient(mc -> done.close());
                st[0] = null;
                scenario.log(name + ": " + done.report());
                String why = act == dev.testkit.gametest.SameTick.Act.TP
                        ? (done.done() > 0 && done.both() > 0 ? null
                        : "zpew from " + terrain + ": no server tick carried his accept and the use (" + done.report() + ")")
                        : done.verdict("zpew from " + terrain);
                if (why != null) {
                    problems.add(why);
                }
            } finally {
                if (st[0] != null) {
                    dev.testkit.gametest.SameTick open = st[0];
                    ctx.runOnClient(mc -> open.close());
                }
                ZpewCampaignTests.tearDown(ctx, hx);
            }
            if (!problems.isEmpty()) {
                throw new AssertionError(name + ": " + problems);
            }
        });
    }

    static final String MS = "macrostop.MacroStop";
    static final String MS_CFG = "macrostop.MacroStopConfig";
    /** GLFW K, the Emergency Cancel Key for the case (mod settings keep GLFW numbers; pressed through McKeys.nat). */
    static final int K = 75;

    static boolean held(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(MS, "emergencyHeld"));
    }

    static void pressK(ClientGameTestContext ctx) {
        ctx.getInput().pressKey(dev.testkit.compat.McKeys.nat(K));
        ctx.waitTicks(2);
    }


    /** BlinkCharge.spentLooksReported (zpew263-1101), -1 on a jar without it. */
    static long lookReports(ClientGameTestContext ctx) {
        try {
            return BlinkTests.cnum(ctx, "spentLooksReported");
        } catch (RuntimeException e) {
            return -1;
        }
    }

    static boolean cheat(ClientGameTestContext ctx) {
        return ZpewMultiTickTests.cheatJar(ctx);
    }
}
