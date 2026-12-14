package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.MouseHandler;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ServerboundClientInformationPacket;
import net.minecraft.network.protocol.game.ServerboundDebugSubscriptionRequestPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.ping.ServerboundPingRequestPacket;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ParticleStatus;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.ChatVisiblity;
import net.minecraft.world.entity.player.PlayerModelPart;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * Fingerprint Scramble (fpscramble-1208), read off the wire ({@link WireCapture}):
 * <ul>
 *   <li>{@code 1208-fpscramble-join} (both builds): switched on before the join, with the client set to a non-default
 *   language, render distance, main hand and skin, its jump key rebound and a language holding a control key injected.
 *   Brand must read "vanilla", no other custom payload may go out in any phase, every client_information must be the
 *   vanilla defaults, sign readback must come back as a vanilla en_us client with default keys answers, ping and debug
 *   requests never go out, chunk_batch_received carries a scrambled rate and a resource pack answer is held past its floor.</li>
 *   <li>{@code 1213-fpscramble-ping} (both builds): switched on, the mod's own ping request goes out, its pong is
 *   measured and the Performance HUD and automation ping follow an injected 200 ms; another ping request stays dropped.</li>
 *   <li>{@code 1213-fpscramble-coopchan} (both builds): on a private-address server that is not Hypixel (where a sim
 *   co-op host would be) the channel registration naming the sim's hello channel still goes out.</li>
 *   <li>{@code 1208-fpscramble-look-<act>} (cheat build): mouse turns driven through vanilla's {@code turnPlayer} every
 *   tick must be rounded to the session's fake sensitivity step, never stray from the mouse's look by more than one
 *   step, hide the real step, and draw no GrimAC flag with his own action in the same tick.</li>
 * </ul>
 */
public class FingerprintScrambleTests implements FabricClientGameTest {

    private static final String FP = "privacy.Fingerprint";
    private static final String DITHER = "privacy.LookDither";
    private static final String FALLBACK = "ABSENT";
    private static final int CX = -660, CZ = -660, Y = 150;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        // each case runs whatever an earlier one did; the first failure is thrown at the end
        AssertionError first = null;
        for (Runnable extra : List.<Runnable>of(() -> ping(ctx), () -> coopChannels(ctx))) {
            try {
                extra.run();
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        for (String act : List.of("join", "serverlist", "none", "use", "attack", "swap", "click", "tp")) {
            try {
                if (act.equals("join")) {
                    join(ctx);
                } else if (act.equals("serverlist")) {
                    serverList(ctx);
                } else {
                    look(ctx, act);
                }
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    // ---------------------------------------------------------------- server list

    /** With the scramble on, the multiplayer list's ping still gets its pong, and its value is not the PC's uptime clock. */
    private void serverList(ClientGameTestContext ctx) {
        String name = "1210-fpscramble-serverlist";
        if (Scenario.skip(name)) {
            return;
        }
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 6).survival().spawn(CX + 0.5, CZ + 0.5, 180f, 20f).build(),
                (server, scenario) -> {
                    ctx.waitTicks(20);
                    var pong = new java.util.concurrent.atomic.AtomicBoolean();
                    var pinger = new net.minecraft.client.multiplayer.ServerStatusPinger();
                    ctx.runOnClient(m -> Mod.staticCall(FP, "setForTest", true));
                    try {
                        ctx.waitTicks(40); // the game connection sends first, so the session is its own
                        int sessionBefore = ctx.computeOnClient(m -> (Integer) Mod.field(FP, "session"));
                        WireCapture.start();
                        long clock = ctx.computeOnClient(m -> {
                            var address = (java.net.InetSocketAddress) m.getConnection().getConnection().getRemoteAddress();
                            String ip = "127.0.0.1:" + address.getPort();
                            try {
                                pinger.pingServer(new net.minecraft.client.multiplayer.ServerData("list", ip,
                                                net.minecraft.client.multiplayer.ServerData.Type.OTHER), () -> { }, () -> pong.set(true),
                                        net.minecraft.server.network.EventLoopGroupHolder.remote(false));
                            } catch (java.net.UnknownHostException e) {
                                throw new AssertionError(e);
                            }
                            return net.minecraft.util.Util.getMillis();
                        });
                        for (int i = 0; i < 200 && !pong.get(); i++) {
                            ctx.runOnClient(m -> pinger.tick());
                            ctx.waitTicks(1);
                        }
                        List<WireCapture.Sent> pings = WireCapture.snapshot().stream()
                                .filter(s -> s.type().equals("minecraft:ping_request")).toList();
                        int sessionAfter = ctx.computeOnClient(m -> (Integer) Mod.field(FP, "session"));
                        long value = pings.isEmpty() ? -1 : java.nio.ByteBuffer.wrap(pings.get(0).bytes(),
                                pings.get(0).bytes().length - 8, 8).getLong();
                        scenario.log("pong " + pong.get() + ", ping_request x" + pings.size() + " value " + value + " (client clock "
                                + clock + "), session " + sessionBefore + " -> " + sessionAfter);
                        if (!pong.get()) {
                            throw new AssertionError("the server list ping got no pong in 200 ticks (ping_request x" + pings.size() + ")");
                        }
                        if (pings.size() != 1 || Math.abs(value - clock) < 60_000L) {
                            throw new AssertionError("ping_request x" + pings.size() + " carried " + value + ", client clock " + clock);
                        }
                        if (sessionBefore != sessionAfter) {
                            throw new AssertionError("the status connection started a new scramble session");
                        }
                    } finally {
                        WireCapture.stop();
                        ctx.runOnClient(m -> {
                            pinger.removeAll();
                            Mod.staticCall(FP, "setForTest", false);
                        });
                    }
                });
    }

    // ---------------------------------------------------------------- ping and co-op channels

    private static final long PROBE_PING = 1208L;
    private static final String PING = "util.PingTracker";

    private static long pingTime(WireCapture.Sent s) {
        return java.nio.ByteBuffer.wrap(s.bytes(), s.bytes().length - 8, 8).getLong();
    }

    private static int num(ClientGameTestContext ctx, String method) {
        return ((Number) ctx.computeOnClient(m -> Mod.staticCall(PING, method))).intValue();
    }

    private void ping(ClientGameTestContext ctx) {
        String name = "1213-fpscramble-ping";
        if (Scenario.skip(name)) {
            return;
        }
        boolean gate = ctx.computeOnClient(m -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        ctx.runOnClient(m -> {
            Object lag = Mod.staticCall("lagdisplay.LagDisplayConfig", "getInstance");
            Mod.staticCall("util.SkyblockGate", "setEnabled", false);
            Mod.call(lag, "setEnabled", true);
            Mod.call(lag, "setShowPing", true);
            Mod.staticCall(FP, "setForTest", true);
        });
        WireCapture.start();
        try {
            Scenario.run(ctx, name,
                    (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 6).survival().clearInventory()
                            .spawn(CX + 0.5, CZ + 0.5, 180f, 20f).build(),
                    (server, scenario) -> pingBody(ctx, scenario));
        } finally {
            WireCapture.stop();
            ctx.runOnClient(m -> {
                Latency.remove();
                Mod.staticCall(FP, "setForTest", false);
                Mod.call(Mod.staticCall("lagdisplay.LagDisplayConfig", "getInstance"), "setEnabled", false);
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            });
        }
    }

    private static void pingBody(ClientGameTestContext ctx, Scenario scenario) {
        int pongs = num(ctx, "pongsReceived");
        ctx.waitTicks(100);
        int got = num(ctx, "pongsReceived") - pongs;
        scenario.log(got + " pongs in 100 ticks with Fingerprint Scramble on, automation " + num(ctx, "automationMs") + " ms");
        if (got < 3) {
            throw new AssertionError("only " + got + " pongs in 100 ticks: the mod's ping request never reached the server");
        }
        ctx.runOnClient(m -> Latency.install(200));
        ctx.waitFor(m -> (Integer) Mod.staticCall(PING, "measuredMs") >= 180, 400);
        ctx.waitFor(m -> (Integer) Mod.staticCall(PING, "automationMs") >= 180, 400);
        ctx.waitTicks(5);
        String[] hud = ctx.computeOnClient(m -> {
            String line = null;
            for (Object l : (List<?>) Mod.staticCall("lagdisplay.LagDisplayFeature$LagHudElement", "lines")) {
                String t = String.valueOf(Mod.call(l, "text"));
                if (t.startsWith("Ping")) {
                    line = t;
                }
            }
            return new String[]{line, "Ping: " + Mod.staticCall(PING, "measuredMs") + "ms"};
        });
        scenario.log("with +200 ms: automation " + num(ctx, "automationMs") + " ms, HUD '" + hud[0] + "'");
        if (!hud[1].equals(hud[0])) {
            throw new AssertionError("the HUD line is '" + hud[0] + "', not '" + hud[1] + "'");
        }
        ctx.runOnClient(m -> {
            Latency.remove();
            m.getConnection().send(new ServerboundPingRequestPacket(PROBE_PING));
        });
        ctx.waitTicks(5);
        long own = 0, probe = 0;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (s.type().equals("minecraft:ping_request")) {
                if (pingTime(s) == PROBE_PING) {
                    probe++;
                } else {
                    own++;
                }
            }
        }
        if (own < 3 || probe != 0) {
            throw new AssertionError(own + " own ping requests and " + probe + " other ones on the wire (want 3 or more, and 0)");
        }
        scenario.log("PASS: own ping measured, another ping request dropped");
    }

    private void coopChannels(ClientGameTestContext ctx) {
        String name = "1213-fpscramble-coopchan";
        if (Scenario.skip(name)) {
            return;
        }
        ctx.runOnClient(m -> Mod.staticCall(FP, "setForTest", true));
        WireCapture.start();
        try {
            Scenario.run(ctx, name,
                    (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 6).survival().clearInventory()
                            .spawn(CX + 0.5, CZ + 0.5, 180f, 20f).build(),
                    (server, scenario) -> {
                        ctx.waitTicks(40);
                        boolean told = WireCapture.snapshot().stream()
                                .filter(s -> s.type().equals("minecraft:custom_payload"))
                                .anyMatch(s -> {
                                    String t = new String(s.bytes(), StandardCharsets.UTF_8);
                                    return t.contains("minecraft:register") && t.contains("killer560smod:sim_hello");
                                });
                        if (!told) {
                            throw new AssertionError("no channel registration naming killer560smod:sim_hello went out: "
                                    + "a sim co-op host could not reach this guest");
                        }
                        scenario.log("PASS: the sim's channels were registered with a private-address host");
                    });
        } finally {
            WireCapture.stop();
            ctx.runOnClient(m -> Mod.staticCall(FP, "setForTest", false));
        }
    }

    // ---------------------------------------------------------------- join

    private static String translate(String key) {
        return "{translate:\"" + key + "\",fallback:\"" + FALLBACK + "\"}";
    }

    private static String keybind(String key) {
        return "{keybind:\"" + key + "\"}";
    }

    private void join(ClientGameTestContext ctx) {
        String name = "1208-fpscramble-join";
        if (Scenario.skip(name)) {
            return;
        }
        if (!Mod.has("privacy.Fingerprint")) {
            throw new AssertionError("the mod jar has no privacy.Fingerprint");
        }
        PresenceProbe.Live live = ctx.computeOnClient(PresenceProbe::prepare);
        String modBind = PresenceProbe.PROBE_MAPPING;
        // probe -> what a vanilla en_us client with default keys sends back
        String[][] probes = {
                {translate("key.jump"), "Jump"},
                {keybind("key.jump"), "Space"},
                {translate(PresenceProbe.CONTROL_KEY), FALLBACK},
                {keybind(modBind), modBind},
                {translate("testkit.no.such.key"), FALLBACK},
                {keybind("key.testkit.nosuch"), "key.testkit.nosuch"},
                {"{translate:\"chat.type.text\",with:[{keybind:\"key.jump\"},\"x\"]}", "<Space> x"},
                {translate("key.forward"), "Walk Forward"},
        };
        Object[] saved = ctx.computeOnClient(m -> {
            Object[] s = {m.options.languageCode, m.options.renderDistance().get(), m.options.mainHand().get(),
                    m.options.isModelPartEnabled(PlayerModelPart.CAPE), m.options.keyJump.saveString()};
            m.options.languageCode = "de_de";
            m.options.renderDistance().set(5);
            m.options.mainHand().set(HumanoidArm.LEFT);
            m.options.setModelPart(PlayerModelPart.CAPE, false);
            m.options.keyJump.setKey(com.mojang.blaze3d.platform.InputConstants.getKey("key.keyboard.j"));
            KeyMapping.resetMapping();
            Mod.staticCall(FP, "setForTest", true);
            return s;
        });
        int[] before = (int[]) ctx.computeOnClient(m -> Mod.staticCall(FP, "stats"));
        WireCapture.start();
        Scenario.labelServerAs("mc.hypixel.net");
        try {
            Scenario.run(ctx, name,
                    (server, scenario) -> {
                        TestMap map = TestMap.on(server).platform(CX, Y, CZ, 6).survival().clearInventory();
                        for (int i = 0; i < probes.length / 4; i++) {
                            StringBuilder lines = new StringBuilder();
                            for (int l = 0; l < 4; l++) {
                                lines.append(l == 0 ? "" : ",").append(probes[i * 4 + l][0]);
                            }
                            map.command(String.format(Locale.ROOT,
                                    "setblock %d %d %d minecraft:oak_sign[rotation=0]{front_text:{messages:[%s]}}",
                                    CX - 2 + i, Y + 1, CZ - 3, lines));
                        }
                        map.spawn(CX + 0.5, CZ + 0.5, 180f, 20f).build();
                    },
                    (server, scenario) -> joinBody(ctx, server, scenario, probes, before));
        } finally {
            WireCapture.stop();
            ctx.runOnClient(m -> {
                Mod.staticCall(FP, "setForTest", false);
                m.options.languageCode = (String) saved[0];
                m.options.renderDistance().set((Integer) saved[1]);
                m.options.mainHand().set((HumanoidArm) saved[2]);
                m.options.setModelPart(PlayerModelPart.CAPE, (Boolean) saved[3]);
                m.options.keyJump.setKey(com.mojang.blaze3d.platform.InputConstants.getKey((String) saved[4]));
                KeyMapping.resetMapping();
                PresenceProbe.restore(m, live);
            });
        }
    }

    private static void joinBody(ClientGameTestContext ctx, TestServer server, Scenario scenario, String[][] probes, int[] before) {
        List<String> fails = new ArrayList<>();
        ctx.waitTicks(60);
        // the options a vanilla client would now report: his are de_de, 5 chunks, left hand, no cape
        ctx.runOnClient(m -> m.options.broadcastOptions());
        // F3 chart requests
        ctx.runOnClient(m -> {
            m.getConnection().send(new ServerboundPingRequestPacket(PROBE_PING));
            m.getConnection().send(new ServerboundDebugSubscriptionRequestPacket(Set.of()));
        });
        // a pack push with a bad URL: vanilla answers INVALID_URL in the same call
        UUID pack = UUID.randomUUID();
        long pushed = ctx.computeOnClient(m -> {
            long t = System.nanoTime();
            m.getConnection().handleResourcePackPush(new ClientboundResourcePackPushPacket(pack, "not a url", "", false, Optional.empty()));
            return t;
        });
        // the sign probes
        List<String> answers = new ArrayList<>();
        for (int i = 0; i < probes.length / 4; i++) {
            BlockPos pos = new BlockPos(CX - 2 + i, Y + 1, CZ - 3);
            ctx.waitFor(m -> m.level.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.SignBlockEntity, 200);
            int had = count("minecraft:sign_update");
            for (int tryNo = 1; ; tryNo++) {
                server.command(String.format(Locale.ROOT, "testkit opensign %d %d %d", pos.getX(), pos.getY(), pos.getZ()));
                try {
                    ctx.waitFor(m -> McCompat.screen(m) instanceof AbstractSignEditScreen, 200);
                    break;
                } catch (AssertionError e) {
                    if (tryNo >= 3) {
                        throw e;
                    }
                }
            }
            ctx.waitTicks(2);
            ctx.runOnClient(m -> McCompat.setScreen(m, null));
            ctx.waitFor(m -> count("minecraft:sign_update") > had, 100);
            List<WireCapture.Sent> ups = WireCapture.snapshot().stream().filter(s -> s.type().equals("minecraft:sign_update")).toList();
            answers.addAll(List.of(JoinFingerprintTest.decodeSignUpdate(ups.get(ups.size() - 1).bytes())));
        }
        long waitUntil = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < waitUntil) {
            ctx.waitTicks(10);
        }
        float realRate = ctx.computeOnClient(m -> realChunkRate(m));
        List<WireCapture.Sent> all = WireCapture.snapshot();

        String expectInfo = new ServerboundClientInformationPacket(new ClientInformation("en_us", 12, ChatVisiblity.FULL, true, 0x7F,
                HumanoidArm.RIGHT, false, true, ParticleStatus.ALL)).toString();
        String brand = null;
        int infos = 0, rates = 0, packAt = -1;
        float lastRate = -1;
        for (WireCapture.Sent s : all) {
            switch (s.type()) {
                case "minecraft:custom_payload" -> {
                    int[] p = {0};
                    readVarInt(s.bytes(), p);
                    String channel = readString(s.bytes(), p);
                    if (channel.equals("minecraft:brand")) {
                        brand = readString(s.bytes(), p);
                    } else {
                        fails.add(s.phase() + " custom payload " + channel + " went out");
                    }
                }
                case "minecraft:client_information" -> {
                    infos++;
                    if (!s.text().equals(expectInfo)) {
                        fails.add(s.phase() + " client_information was " + s.text());
                    }
                }
                case "minecraft:ping_request" -> {
                    if (pingTime(s) == PROBE_PING) {
                        fails.add("a ping request that was not the mod's own went out");
                    }
                }
                case "minecraft:debug_subscription_request" -> fails.add(s.type() + " went out");
                case "minecraft:chunk_batch_received" -> {
                    rates++;
                    String t = s.text();
                    lastRate = Float.parseFloat(t.substring(t.indexOf('=') + 1, t.indexOf(']')));
                    if (lastRate < 12 * 0.7f - 0.01f || lastRate > 48 * 1.3f + 0.01f) {
                        fails.add("chunk rate " + lastRate + " outside the scrambled band");
                    }
                }
                case "minecraft:resource_pack" -> {
                    if (s.text().contains(pack.toString())) {
                        packAt = (int) ((s.nanos() - pushed) / 1_000_000L);
                    }
                }
                default -> { }
            }
        }
        int[] after = (int[]) ctx.computeOnClient(m -> Mod.staticCall(FP, "stats"));
        scenario.log("brand \"" + brand + "\", client_information x" + infos + ", chunk_batch_received x" + rates + " (last " + lastRate
                + ", real " + realRate + "), pack answer after " + packAt + " ms, stats before " + java.util.Arrays.toString(before)
                + " after " + java.util.Arrays.toString(after));
        if (!"vanilla".equals(brand)) {
            fails.add("brand was \"" + brand + "\", not \"vanilla\"");
        }
        if (infos < 2) {
            fails.add("only " + infos + " client_information went out (login + the options broadcast expected)");
        }
        if (after[0] <= before[0]) {
            fails.add("the brand was never rewritten (it went out as vanilla by itself?)");
        }
        if (after[1] <= before[1]) {
            fails.add("no mod payload was dropped: the scramble never saw the channel registration");
        }
        if (after[2] <= before[2]) {
            fails.add("no client_information was rewritten");
        }
        if (rates == 0 || after[3] <= before[3]) {
            fails.add("no chunk_batch_received was scrambled");
        } else if (Math.abs(lastRate - realRate) < 1e-4f) {
            fails.add("the last chunk rate on the wire equals the client's measured one");
        }
        if (after[4] - before[4] < 2) {
            fails.add("the ping / debug requests were not dropped by the scramble");
        }
        if (packAt < 0) {
            fails.add("the resource pack answer never went out");
        } else if (packAt < 1000) {
            fails.add("the resource pack answer went out " + packAt + " ms after the push, under the 1000 ms floor");
        }
        if (after[6] <= before[6]) {
            fails.add("the sign readback never went through the scramble");
        }
        for (int i = 0; i < probes.length; i++) {
            String got = i < answers.size() ? answers.get(i) : "(none)";
            scenario.log(String.format(Locale.ROOT, "  %-70s -> \"%s\" (want \"%s\")", probes[i][0], got, probes[i][1]));
            if (!probes[i][1].equals(got)) {
                fails.add("probe " + probes[i][0] + " came back \"" + got + "\", not \"" + probes[i][1] + "\"");
            }
        }
        HumanoidArm hand = ctx.computeOnClient(m -> m.options.mainHand().get());
        if (hand != HumanoidArm.LEFT) {
            fails.add("the client's own main hand option changed to " + hand);
        }
        if (!fails.isEmpty()) {
            throw new AssertionError(String.join("; ", fails));
        }
        scenario.log("PASS: every leak checked went out scrambled");
    }

    private static float realChunkRate(Minecraft m) {
        try {
            Field f = m.getConnection().getClass().getDeclaredField("chunkBatchSizeCalculator");
            f.setAccessible(true);
            Object calc = f.get(m.getConnection());
            return (Float) calc.getClass().getMethod("getDesiredChunksPerTick").invoke(calc);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no chunkBatchSizeCalculator", e);
        }
    }

    private static int count(String type) {
        return (int) WireCapture.snapshot().stream().filter(s -> s.type().equals(type)).count();
    }

    private static int readVarInt(byte[] b, int[] p) {
        int v = 0;
        for (int shift = 0; ; shift += 7) {
            byte x = b[p[0]++];
            v |= (x & 0x7F) << shift;
            if ((x & 0x80) == 0) {
                return v;
            }
        }
    }

    private static String readString(byte[] b, int[] p) {
        int n = readVarInt(b, p);
        String s = new String(b, p[0], n, StandardCharsets.UTF_8);
        p[0] += n;
        return s;
    }

    // ---------------------------------------------------------------- look

    private static volatile boolean driving;
    private static boolean hooked;
    private static final Random RND = new Random(1208);
    /** Per turn: {wanted yaw, got yaw, wanted pitch, got pitch} in degrees. */
    private static final List<double[]> TURNS = new ArrayList<>();
    private static Field fieldDx, fieldDy;
    private static Method turnPlayer;

    private static double step(double s) {
        double f = s * 0.6 + 0.2;
        return f * f * f * 8.0 * 0.15;
    }

    /** One mouse frame through vanilla's own turnPlayer: {@code dx}/{@code dy} mouse counts. */
    private static void drive(Minecraft m) {
        try {
            if (turnPlayer == null) {
                fieldDx = MouseHandler.class.getDeclaredField("accumulatedDX");
                fieldDy = MouseHandler.class.getDeclaredField("accumulatedDY");
                turnPlayer = MouseHandler.class.getDeclaredMethod("turnPlayer", double.class);
                fieldDx.setAccessible(true);
                fieldDy.setAccessible(true);
                turnPlayer.setAccessible(true);
            }
            int dx = RND.nextInt(17) - 8, dy = RND.nextInt(5) - 2;
            double real = step(m.options.sensitivity().get());
            float y0 = m.player.getYRot(), p0 = m.player.getXRot();
            fieldDx.setDouble(m.mouseHandler, dx);
            fieldDy.setDouble(m.mouseHandler, dy);
            turnPlayer.invoke(m.mouseHandler, 1.0);
            fieldDx.setDouble(m.mouseHandler, 0);
            fieldDy.setDouble(m.mouseHandler, 0);
            synchronized (TURNS) {
                TURNS.add(new double[]{dx * real, m.player.getYRot() - y0, dy * real, m.player.getXRot() - p0});
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void look(ClientGameTestContext ctx, String act) {
        String name = "1208-fpscramble-look-" + act;
        if (Scenario.skip(name)) {
            return;
        }
        if (!hooked) {
            hooked = true;
            ClientTickEvents.START_CLIENT_TICK.register(m -> {
                if (driving && m.player != null) {
                    drive(m);
                }
            });
        }
        Scenario.run(ctx, name,
                (server, scenario) -> TestMap.on(server).platform(CX, Y, CZ, 8).survival().clearInventory()
                        .spawn(CX + 0.5, CZ + 0.5, 180f, 10f).build(),
                (server, scenario) -> lookBody(ctx, server, scenario, act));
    }

    private static void lookBody(ClientGameTestContext ctx, TestServer server, Scenario scenario, String act) {
        SameTick.Act a = switch (act) {
            case "use" -> SameTick.Act.USE;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        if (a == SameTick.Act.USE || a == SameTick.Act.SWAP) {
            server.command("item replace entity @p hotbar.0 with minecraft:blaze_rod");
            server.command("item replace entity @p hotbar.1 with minecraft:blaze_rod");
        }
        if (a == SameTick.Act.ATTACK) {
            server.command(String.format(Locale.ROOT, "summon minecraft:interaction %d %d %d {width:5f,height:5f,response:true}", CX, Y - 1, CZ - 2));
        }
        ctx.waitTicks(10);
        synchronized (TURNS) {
            TURNS.clear();
        }
        SameTick st = null;
        try {
            ctx.runOnClient(m -> {
                Mod.staticCall(FP, "setForTest", true);
            });
            ctx.waitTicks(2);
            if (a != null) {
                st = ctx.computeOnClient(m -> SameTick.start(a, 1, p -> p instanceof ServerboundMovePlayerPacket mp && mp.hasRotation(), 0, 1));
            }
            driving = true;
            for (int i = 0; i < 120; i++) {
                if (a == SameTick.Act.CLICK && i == 2) {
                    ctx.runOnClient(m -> McCompat.setScreen(m, new net.minecraft.client.gui.screens.inventory.InventoryScreen(m.player)));
                }
                if (a == SameTick.Act.CLICK && i == 60) {
                    ctx.runOnClient(m -> McCompat.setScreen(m, null));
                }
                if (a == SameTick.Act.TP && i % 10 == 5) {
                    server.command("execute as @a at @s run tp @s ~ ~ ~");
                }
                ctx.waitTick();
            }
            driving = false;
        } finally {
            driving = false;
            if (st != null) {
                SameTick s = st;
                ctx.runOnClient(m -> s.close());
            }
            ctx.runOnClient(m -> {
                Mod.staticCall(FP, "setForTest", false);
                McCompat.setScreen(m, null);
            });
        }
        double fake = ((Number) ctx.computeOnClient(m -> Mod.staticCall(DITHER, "fakeSensitivity"))).doubleValue();
        double realSens = ctx.computeOnClient(m -> m.options.sensitivity().get());
        List<String> fails = new ArrayList<>();
        List<double[]> turns;
        synchronized (TURNS) {
            turns = new ArrayList<>(TURNS);
        }
        double g = step(fake), real = step(realSens);
        int rounded = 0, offReal = 0, offFake = 0;
        double wantSum = 0, gotSum = 0, worstDrift = 0;
        for (double[] t : turns) {
            if (t[0] == 0) {
                continue;
            }
            wantSum += t[0];
            gotSum += t[1];
            worstDrift = Math.max(worstDrift, Math.abs(wantSum - gotSum));
            if (Math.abs(t[0] - t[1]) > 1e-4) {
                rounded++;
            }
            double kf = t[1] / g, kr = t[1] / real;
            if (Math.abs(kf - Math.rint(kf)) > 0.02) {
                offFake++;
            }
            if (Math.abs(kr - Math.rint(kr)) > 0.05) {
                offReal++;
            }
        }
        scenario.log(String.format(Locale.ROOT, "%d turns, sensitivity %.3f (step %.5f deg) read as %.3f (step %.5f deg); %d rounded, %d off the real step,"
                + " %d off the fake step, worst drift %.5f deg", turns.size(), realSens, real, fake, g, rounded, offReal, offFake, worstDrift));
        if (fake < 0 || fake >= realSens) {
            fails.add("no fake sensitivity below " + realSens + " was picked (" + fake + ")");
        }
        int min = a == SameTick.Act.CLICK ? 30 : 80;
        if (turns.size() < min) {
            fails.add("only " + turns.size() + " mouse turns were driven");
        }
        if (rounded < min / 4) {
            fails.add("only " + rounded + " turns were rounded: the scramble did not act");
        }
        if (offReal < min / 4) {
            fails.add("only " + offReal + " turns left the real step: it still shows");
        }
        if (offFake > 0) {
            fails.add(offFake + " turns were not whole fake steps");
        }
        if (worstDrift > g + 1e-3) {
            fails.add(String.format(Locale.ROOT, "the look strayed %.5f deg from the mouse's (one fake step is %.5f)", worstDrift, g));
        }
        if (st != null) {
            String v = st.verdict(name(act), false);
            scenario.log(st.report());
            if (v != null) {
                fails.add(v);
            }
        }
        if (!fails.isEmpty()) {
            throw new AssertionError(String.join("; ", fails));
        }
        scenario.log("PASS: turns rounded to the fake step, real step hidden");
    }

    private static String name(String act) {
        return "1208-fpscramble-look-" + act;
    }
}
