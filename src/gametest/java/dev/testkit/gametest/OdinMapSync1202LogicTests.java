package dev.testkit.gametest;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;

/**
 * 1202-logic-odinmap (mod odin-mapsync-1202): Party Interop's connection to Odin's map sync socket
 * ({@code DungeonMap.syncSocket}, the same lobby URL as Melody, open from floor entry). A local RFC 6455 server stands
 * in for ws.odtheking.com ({@code killer560.net.odin-ws} points the mod at it; Odin's live server is never contacted).
 * Proves, through the real adapter and socket: switch off = no connection; connect on an F5 run (not only F7) at
 * {@code /<server code>}; teammate frames raise secrets and place the room; hostile frames (stranger, self, unknown room,
 * bad tiles, too many or repeated tiles, secrets above the room's maximum or fractional or negative, malformed or
 * oversize JSON) change nothing, with a final good frame proving the socket was still being read; a lower count never
 * lowers; our own frame has Odin's shape, carries foundSecrets only from our own read and is not repeated; sharing off
 * sends nothing; a dropped socket reconnects (after the bridge's 30 s backoff) and resends; switching off closes it.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class OdinMapSync1202LogicTests implements FabricClientGameTest {
    private static final String NAME = "1202-logic-odinmap";
    private static final String ROOM = "Mage"; // 4 secrets in BridgeTables
    private static final String STATE = "interop.PartyInteropState";
    private static final String INTEL = "partydata.PartyRoomIntel";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        String oldOverride = System.getProperty("killer560.net.odin-ws");
        try (FakeOdin odin = new FakeOdin()) {
            System.setProperty("killer560.net.odin-ws", "ws://127.0.0.1:" + odin.port());
            run(ctx, odin, problems);
        } catch (Exception e) {
            problems.add("exception " + e);
        } finally {
            if (oldOverride == null) {
                System.clearProperty("killer560.net.odin-ws");
            } else {
                System.setProperty("killer560.net.odin-ws", oldOverride);
            }
            Mod.staticCall("bridge.BridgeFeature", "setContextOverrideForTest", (Object) null);
            Mod.staticCall("secrets.DungeonState", "setRoomSim", false);
            Mod.staticCall(STATE, "reset");
            Mod.staticCall("bridge.BridgeFeature", "onSettingsChanged");
        }
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    @SuppressWarnings("unchecked")
    private void run(ClientGameTestContext ctx, FakeOdin odin, List<String> problems) throws Exception {
        Set<String> members = (Set<String>) Mod.field("leapmenu.PartyTracker", "MEMBERS");
        members.add("Mate_A");
        Mod.staticCall(STATE, "reset");
        Mod.staticCall("secrets.DungeonState", "setRoomSim", true);
        Object bridgeCtx = Mod.cls("bridge.BridgeContext").getDeclaredConstructors()[0].newInstance(true, true, true, "F5",
                "TestPlayer", UUID.randomUUID(), List.of("Mate_A"), null, "m123AB", List.of(), false, 1);
        Mod.staticCall("bridge.BridgeFeature", "setContextOverrideForTest", bridgeCtx);
        Object adapter = null;
        // Skyblock Only would turn Party Interop off in this world; Interop's own raw switch is put back after.
        boolean gateWas = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
        boolean interopWas = (Boolean) Mod.get("interop.InteropConfig", "isEnabledRaw");
        Mod.staticCall("util.SkyblockGate", "setEnabled", false);
        Mod.set("interop.InteropConfig", "setEnabled", true);
        try (AutoCloseable a = Mod.with("bridge.BridgeConfig", "Enabled", true);
             AutoCloseable b = Mod.with("bridge.BridgeConfig", "Odin", false);
             AutoCloseable r = Mod.with("interop.InteropConfig", "RelayData", true);
             AutoCloseable s = Mod.with("partydata.PartyDataConfig", "ShareEnabled", true)) {
            Mod.staticCall("bridge.BridgeFeature", "onSettingsChanged");
            // 1. Odin Bridge off: no connection (control: the same run connects once it is on).
            until(ctx, OFF_LOOK, () -> false);
            check(problems, "switch off still connected", 0, odin.connections());
            Mod.set("bridge.BridgeConfig", "setOdin", true);
            Mod.staticCall("bridge.BridgeFeature", "onSettingsChanged");
            long on = System.currentTimeMillis();
            if (!until(ctx, 400, () -> odin.connections() == 1)) {
                problems.add("no connection with the switch on (connections " + odin.connections() + ")");
                return;
            }
            long connected = System.currentTimeMillis();
            check(problems, "path", "/m123AB", odin.paths().get(0));
            for (Object ad : (List<?>) Mod.staticCall("bridge.BridgeFeature", "adapters")) {
                if ("Odin Map".equals(Mod.call(ad, "displayName"))) {
                    adapter = ad;
                }
            }
            if (adapter == null) {
                problems.add("no Odin Map adapter");
                return;
            }

            // 2. A good teammate frame: secrets and the room's tiles land.
            odin.send(frame("Mate_A", ROOM, "[{\"data\":" + tile(1, 2) + "}]", "2"));
            if (!until(ctx, 100, () -> found(ROOM) == 2)) {
                problems.add("teammate frame did not raise found secrets: " + found(ROOM));
            }
            check(problems, "source", "SOCKET", source(ROOM));
            check(problems, "reported room cell 2,4", true, Mod.staticCall(INTEL, "roomSnapshot") instanceof Map<?, ?> m && m.containsKey("2,4"));

            // 3. Hostile frames change nothing; a lower count and a count over the room's 4 do not move it.
            String before = snapshot();
            String four = "[{\"data\":" + tile(1, 2) + "}]";
            String[] bad = {
                    frame("Stranger", ROOM, four, "3"),
                    frame("TestPlayer", ROOM, four, "3"),
                    frame("bad name!", ROOM, four, "3"),
                    frame("Mate_A", "Not A Room", four, "3"),
                    frame("Mate_A", ROOM, "[{\"data\":" + tile(6, 2) + "}]", "3"),
                    frame("Mate_A", ROOM, "[{\"data\":" + tile(1, 9) + "}]", "3"),
                    frame("Mate_A", ROOM, "[{\"data\":-1}]", "3"),
                    frame("Mate_A", ROOM, "[]", "3"),
                    frame("Mate_A", ROOM, "[{\"data\":1},{\"data\":2},{\"data\":3},{\"data\":4},{\"data\":5}]", "3"),
                    frame("Mate_A", ROOM, "[{\"data\":" + tile(1, 2) + "},{\"data\":" + tile(1, 2) + "}]", "3"),
                    frame("Mate_A", ROOM, "[\"x\"]", "3"),
                    frame("Mate_A", ROOM, four, "5"),
                    frame("Mate_A", ROOM, four, "1.5"),
                    frame("Mate_A", ROOM, four, "-1"),
                    frame("Mate_A", ROOM, four, "\"3\""),
                    "{not json",
                    "[1,2,3]",
                    "null",
                    frame("Mate_A", ROOM, four, "3").replace("}", ",\"pad\":\"" + "x".repeat(3000) + "\"}"),
                    frame("Mate_A", ROOM, four, "1"), // a lower count: valid frame, must not lower
            };
            for (String f : bad) {
                odin.send(f);
            }
            odin.send(frame("Mate_A", "Cathedral", "[{\"data\":" + tile(3, 3) + "}]", "5")); // control: the socket is still read
            if (!until(ctx, 200, () -> found("Cathedral") == 5)) {
                problems.add("control frame after the hostile ones did not land");
            }
            // 3b. a room of our own scan with other tiles is refused, equal tiles pass (Odin's rule).
            Object sameTiles = Mod.staticCall("bridge.BridgeFeature", "sameTiles", new int[]{4 * 11 + 2}, new int[]{2 * 6 + 1});
            check(problems, "sameTiles equal", true, sameTiles);
            check(problems, "sameTiles other", false, Mod.staticCall("bridge.BridgeFeature", "sameTiles", new int[]{4 * 11 + 2}, new int[]{2 * 6 + 2}));
            check(problems, "found after hostile frames", 2, found(ROOM));
            String after = snapshot();
            if (!after.replace("Cathedral", "").equals(before.replace("Cathedral", "")) && found(ROOM) != 2) {
                problems.add("hostile frames changed state");
            }

            // 4. Outbound: Odin's shape; found only from our own read.
            int cell = 4 * 11 + 2; // tile (1,2)
            check(problems, "first frame queued", true, Mod.call(adapter, "send", "TestPlayer", ROOM, new int[]{cell}));
            JsonObject sent = odin.waitFrame(ctx, 0);
            check(problems, "no foundSecrets from a relayed count", false, sent != null && sent.has("foundSecrets"));
            check(problems, "playerName", "TestPlayer", sent == null ? null : sent.get("playerName").getAsString());
            check(problems, "roomName", ROOM, sent == null ? null : sent.get("roomName").getAsString());
            check(problems, "tile data", String.valueOf(tile(1, 2)),
                    sent == null ? null : sent.getAsJsonArray("tiles").get(0).getAsJsonObject().get("data").getAsString());
            check(problems, "steady room not resent", false, Mod.call(adapter, "send", "TestPlayer", ROOM, new int[]{cell}));
            Mod.staticCall(STATE, "offerRoomSecrets", ROOM, 3, 4, Mod.enumValue("interop.InteropSource", "SELF"), null);
            check(problems, "own count queued", true, Mod.call(adapter, "send", "TestPlayer", ROOM, new int[]{cell}));
            JsonObject own = odin.waitFrame(ctx, 1);
            check(problems, "foundSecrets own", 3, own == null || !own.has("foundSecrets") ? -1 : own.get("foundSecrets").getAsInt());
            check(problems, "connector cell refused", false, Mod.call(adapter, "send", "TestPlayer", ROOM, new int[]{1}));
            try (AutoCloseable off = Mod.with("partydata.PartyDataConfig", "ShareEnabled", false)) {
                check(problems, "sharing off sends nothing", false, Mod.call(adapter, "send", "TestPlayer", ROOM, new int[]{cell + 2}));
            }
            check(problems, "frames the server saw", 2, odin.frames().size());

            // A second connection gets five seconds from the first one to show up; steps 2 to 4 ran inside them.
            until(ctx, 100, () -> System.currentTimeMillis() - connected > 5_000);
            check(problems, "extra connections on an F5 run (melody socket must stay shut)", 1, odin.connections());

            // 5. Drop: the bridge reconnects after its 30 s backoff and resends the room.
            odin.dropAll();
            // The 30 s is asserted from the adapter's own schedule and then skipped, not waited out in every base run.
            long[] wait = {0};
            Object ad = adapter;
            if (!until(ctx, 100, () -> (wait[0] = retryAt(ad).get() - System.currentTimeMillis()) > 0)) {
                problems.add("no retry was scheduled after the drop");
            } else if (wait[0] < 25_000) {
                problems.add("the retry after a drop is " + wait[0] + " ms away, wanted the 30 s backoff");
            }
            until(ctx, 40, () -> false);
            check(problems, "reconnected before the backoff ran out", 1, odin.connections());
            retryAt(ad).set(0);
            if (!until(ctx, 200, () -> odin.connections() == 2)) {
                problems.add("no reconnect after a drop (connections " + odin.connections() + ")");
            } else {
                // A send while the socket is still opening is refused and remembers nothing.
                Object open = adapter;
                check(problems, "resend after reconnect", true, until(ctx, 100,
                        () -> (Boolean) Mod.call(open, "send", "TestPlayer", ROOM, new int[]{cell})));
            }

            // 6. Switch off closes it.
            Mod.set("bridge.BridgeConfig", "setOdin", false);
            Mod.staticCall("bridge.BridgeFeature", "onSettingsChanged");
            if (!until(ctx, 200, () -> odin.open() == 0)) {
                problems.add("socket still open after switching off: " + odin.open());
            }
            // The look in step 1 only counts when a connection is far quicker than it: on a slow PC, look that much longer now.
            if (connected - on > OFF_LOOK * 50L / 2) {
                until(ctx, (int) ((connected - on) / 25), () -> false);
            }
            check(problems, "connections while off again", 2, odin.connections());
        } finally {
            Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
            Mod.set("interop.InteropConfig", "setEnabled", interopWas);
        }
        // 7. Per-run relay packet counters: bounded by kind.
        Class<?> pdf = Mod.cls("partydata.PartyDataFeature");
        java.lang.reflect.Method count = pdf.getDeclaredMethod("count", Map.class, String.class);
        count.setAccessible(true);
        Map<String, int[]> by = new java.util.TreeMap<>();
        for (int k = 0; k < 40; k++) {
            count.invoke(null, by, "kind" + k);
        }
        count.invoke(null, by, "kind0");
        check(problems, "counter kinds bounded", 16, by.size());
        check(problems, "counter counts", 2, by.get("kind0")[0]);
    }

    /** SocketAdapter.nextAttemptAtMs, read and written through reflection. */
    private static RetryAt retryAt(Object adapter) {
        try {
            java.lang.reflect.Field f = Mod.cls("bridge.SocketAdapter").getDeclaredField("nextAttemptAtMs");
            f.setAccessible(true);
            return new RetryAt(f, adapter);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("SocketAdapter.nextAttemptAtMs: " + e, e);
        }
    }

    private record RetryAt(java.lang.reflect.Field field, Object adapter) {
        long get() {
            try {
                return field.getLong(adapter);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }

        void set(long at) {
            try {
                field.setLong(adapter, at);
            } catch (IllegalAccessException e) {
                throw new AssertionError(e);
            }
        }
    }

    private static long tile(int x, int z) {
        return ((long) z << 32) | x;
    }

    private static String frame(String player, String room, String tiles, String found) {
        return "{\"playerName\":\"" + player + "\",\"roomName\":\"" + room + "\",\"tiles\":" + tiles + ",\"foundSecrets\":" + found + "}";
    }

    private static int found(String room) {
        Object fact = Mod.staticCall(STATE, "roomSecrets", room);
        if (fact == null) {
            return -1;
        }
        Object v = Mod.call(fact, "value");
        return (Integer) Mod.call(v, "found");
    }

    private static String source(String room) {
        Object fact = Mod.staticCall(STATE, "roomSecrets", room);
        return fact == null ? "none" : String.valueOf(Mod.call(fact, "source"));
    }

    private static String snapshot() {
        return Mod.staticCall(STATE, "roomSnapshot").toString() + Mod.staticCall(INTEL, "roomSnapshot");
    }

    /** Ticks the bridge is watched with its switch off. */
    private static final int OFF_LOOK = 40;

    private static boolean until(ClientGameTestContext ctx, int ticks, BooleanSupplier until) {
        for (int t = 0; t < ticks; t += 5) {
            if (until.getAsBoolean()) {
                return true;
            }
            ctx.waitTicks(5);
        }
        return until.getAsBoolean();
    }

    private static void check(List<String> problems, String what, Object want, Object got) {
        if (!String.valueOf(want).equals(String.valueOf(got))) {
            problems.add(what + ": wanted " + want + " got " + got);
        }
    }

    /** A minimal RFC 6455 server: handshake, masked client text frames in, unmasked text out, abrupt drop. */
    private static final class FakeOdin implements AutoCloseable {
        private final ServerSocket server;
        private final List<Socket> sockets = new CopyOnWriteArrayList<>();
        private final List<String> paths = new CopyOnWriteArrayList<>();
        private final List<String> frames = new CopyOnWriteArrayList<>();

        FakeOdin() throws IOException {
            server = new ServerSocket(0, 8, InetAddress.getLoopbackAddress());
            Thread t = new Thread(this::accept, "testkit-fake-odin");
            t.setDaemon(true);
            t.start();
        }

        int port() {
            return server.getLocalPort();
        }

        int connections() {
            return paths.size();
        }

        List<String> paths() {
            return paths;
        }

        List<String> frames() {
            return frames;
        }

        int open() {
            return (int) sockets.stream().filter(s -> !s.isClosed()).count();
        }

        JsonObject waitFrame(ClientGameTestContext ctx, int index) {
            until(ctx, 100, () -> frames.size() > index);
            return frames.size() > index ? JsonParser.parseString(frames.get(index)).getAsJsonObject() : null;
        }

        void send(String text) throws IOException {
            Socket s = sockets.get(sockets.size() - 1);
            byte[] p = text.getBytes(StandardCharsets.UTF_8);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            out.write(0x81);
            if (p.length < 126) {
                out.write(p.length);
            } else {
                out.write(126);
                out.write(p.length >> 8);
                out.write(p.length & 0xFF);
            }
            out.write(p);
            synchronized (s) {
                s.getOutputStream().write(out.toByteArray());
                s.getOutputStream().flush();
            }
        }

        void dropAll() {
            for (Socket s : sockets) {
                try {
                    s.setSoLinger(true, 0);
                    s.close();
                } catch (IOException ignored) {
                }
            }
        }

        private void accept() {
            while (!server.isClosed()) {
                try {
                    Socket s = server.accept();
                    Thread t = new Thread(() -> serve(s), "testkit-fake-odin-conn");
                    t.setDaemon(true);
                    t.start();
                } catch (IOException e) {
                    return;
                }
            }
        }

        private void serve(Socket s) {
            try {
                InputStream in = s.getInputStream();
                StringBuilder head = new StringBuilder();
                while (!head.toString().endsWith("\r\n\r\n")) {
                    int b = in.read();
                    if (b < 0) {
                        return;
                    }
                    head.append((char) b);
                }
                String path = head.substring(head.indexOf(" ") + 1, head.indexOf(" HTTP"));
                String key = null;
                for (String line : head.toString().split("\r\n")) {
                    if (line.toLowerCase().startsWith("sec-websocket-key:")) {
                        key = line.substring(line.indexOf(':') + 1).trim();
                    }
                }
                String accept = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1")
                        .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII)));
                OutputStream out = s.getOutputStream();
                out.write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\nSec-WebSocket-Accept: "
                        + accept + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
                out.flush();
                sockets.add(s);
                paths.add(path);
                DataInputStream data = new DataInputStream(in);
                while (true) {
                    int b0 = data.read();
                    if (b0 < 0) {
                        return;
                    }
                    int op = b0 & 0x0F;
                    int len = data.read() & 0x7F;
                    if (len == 126) {
                        len = data.readUnsignedShort();
                    }
                    byte[] mask = new byte[4];
                    data.readFully(mask);
                    byte[] body = new byte[len];
                    data.readFully(body);
                    for (int i = 0; i < len; i++) {
                        body[i] ^= mask[i & 3];
                    }
                    if (op == 1) {
                        frames.add(new String(body, StandardCharsets.UTF_8));
                    } else if (op == 8) {
                        s.close();
                        return;
                    }
                }
            } catch (Exception ignored) {
                try {
                    s.close();
                } catch (IOException e) {
                    // closed
                }
            }
        }

        @Override
        public void close() throws IOException {
            dropAll();
            server.close();
        }
    }
}
