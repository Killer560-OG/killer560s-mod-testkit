package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 1216-logic-auditnet (mod auditnet-fix-1216, audit-net-1216 findings 3, 4, 5 and #9):
 * (5) Mod Chat's cleaner drops bidi overrides, isolates, zero-width, C1 and tag characters, not only C0 and section signs;
 * (4) the relay login signs "killer560smod-relay-auth-v1\n" + challenge (never the bare challenge) and refuses a
 * challenge that is not the relay's base64url.base64url shape; (3) Kugou's lyric search and download are https;
 * (9) a relay socket (RelayClient and RelayTap) holds at most 1 MB of an unfinished message and drops a longer one whole.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class AuditNet1216LogicTests implements FabricClientGameTest {
    private static final String NAME = "1216-logic-auditnet";
    private static final String GOOD_CHALLENGE = "eyJ1dWlkIjoiYSIsImV4cCI6MSwibiI6ImIifQ.abcdefghijklmnopqrstuvwxyz0123456789ABCDEFG";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        List<String> problems = new ArrayList<>();
        try {
            modChat(problems);
        } catch (Throwable t) {
            problems.add("mod chat: " + t);
        }
        try {
            relayAuth(problems);
        } catch (Throwable t) {
            problems.add("relay auth: " + t);
        }
        try {
            kugou(problems);
        } catch (Throwable t) {
            problems.add("kugou: " + t);
        }
        for (String owner : new String[]{"RelayClient", "RelayTap"}) {
            try {
                socketBound(owner, problems);
            } catch (Throwable t) {
                problems.add(owner + " socket: " + t);
            }
        }
        try {
            frameBuffer(problems);
        } catch (Throwable t) {
            problems.add("frame buffer: " + t);
        }
        if (!problems.isEmpty()) {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", problems));
            throw new AssertionError(String.join("; ", problems));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static String clean(String s) {
        return String.valueOf(ModUnderTest.staticCall("com.killer560.hub.modchat.ModChatFeature", "clean",
                new Class<?>[]{String.class, int.class}, new Object[]{s, 256}));
    }

    private static void modChat(List<String> problems) {
        String got = clean("hel\u202Elo\u200B \u00A7cx\u0085\u2066y\uDB40\uDC41z\u200F\uFEFF");
        if (!got.equals("hello cxyz")) {
            problems.add("clean kept hidden or direction characters: " + escape(got));
        }
        String plain = clean("ok: caf\u00E9 \u4F60\u597D \uD83D\uDE00\nnext");
        if (!plain.equals("ok: caf\u00E9 \u4F60\u597D \uD83D\uDE00next")) {
            problems.add("clean dropped visible text: " + escape(plain));
        }
    }

    private static void relayAuth(List<String> problems) throws Exception {
        KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
        gen.initialize(2048);
        KeyPair pair = gen.generateKeyPair();
        String sig = String.valueOf(ModUnderTest.staticCall("com.killer560.hub.relay.RelayAuth", "sign",
                new Class<?>[]{PrivateKey.class, String.class}, new Object[]{pair.getPrivate(), GOOD_CHALLENGE}));
        boolean prefixed = verify(pair, "killer560smod-relay-auth-v1\n" + GOOD_CHALLENGE, sig);
        boolean bare = verify(pair, GOOD_CHALLENGE, sig);
        if (!prefixed || bare) {
            problems.add("the login signature is not over the prefixed challenge (prefixed " + prefixed + ", bare " + bare + ")");
        }
        Field shapeField = Class.forName("com.killer560.hub.relay.RelayAuth").getDeclaredField("CHALLENGE_SHAPE");
        shapeField.setAccessible(true);
        Pattern shape = (Pattern) shapeField.get(null);
        if (!shape.matcher(GOOD_CHALLENGE).matches()) {
            problems.add("a relay-shaped challenge is refused");
        }
        for (String bad : new String[]{"hx579-1-123", "", "a.b", GOOD_CHALLENGE + "\n", "x".repeat(600) + ".abcdefghijklmnopqrst",
                "\u0000\u0001chat-shaped bytes." + "a".repeat(20)}) {
            if (shape.matcher(bad).matches()) {
                problems.add("challenge shape accepts " + escape(bad.length() > 30 ? bad.substring(0, 30) + "..." : bad));
            }
        }
    }

    private static boolean verify(KeyPair pair, String text, String sigB64) throws Exception {
        Signature v = Signature.getInstance("SHA256withRSA");
        v.initVerify(pair.getPublic());
        v.update(text.getBytes(StandardCharsets.UTF_8));
        return v.verify(Base64.getDecoder().decode(sigB64));
    }

    private static void kugou(List<String> problems) throws Exception {
        Class<?> k = Class.forName("com.killer560.hub.spotify.KugouLyrics");
        String bytes;
        try (InputStream in = k.getResourceAsStream("KugouLyrics.class")) {
            if (in == null) {
                problems.add("KugouLyrics.class not readable");
                return;
            }
            bytes = new String(in.readAllBytes(), StandardCharsets.ISO_8859_1);
        }
        for (String want : new String[]{"https://lyrics.kugou.com/search", "https://lyrics.kugou.com/download"}) {
            if (!bytes.contains(want)) {
                problems.add("Kugou lyrics URL is not " + want);
            }
        }
        if (bytes.contains("http://lyrics.kugou.com")) {
            problems.add("Kugou lyrics still fetched over http://lyrics.kugou.com");
        }
    }

    /** Three unfinished 600,000-char parts into the real socket listener: it may not keep them all. */
    private static void socketBound(String owner, List<String> problems) throws Exception {
        Class<?> socketClass = Class.forName("com.killer560.hub.relay." + owner + "$Socket");
        Constructor<?> ctor = socketClass.getDeclaredConstructor(long.class);
        ctor.setAccessible(true);
        WebSocket.Listener listener = (WebSocket.Listener) ctor.newInstance(-12345L);
        WebSocket ws = (WebSocket) Proxy.newProxyInstance(WebSocket.class.getClassLoader(), new Class<?>[]{WebSocket.class},
                (proxy, method, args) -> method.getReturnType() == boolean.class ? Boolean.FALSE
                        : method.getReturnType() == String.class ? "" : null);
        String part = "x".repeat(600_000);
        for (int i = 0; i < 3; i++) {
            listener.onText(ws, part, false);
        }
        long held = heldChars(listener, 0, new IdentityHashMap<>());
        if (held > (1 << 20)) {
            problems.add(owner + " socket held " + held + " chars of one unfinished message (cap 1048576)");
        }
        listener.onText(ws, "}", true);
        long after = heldChars(listener, 0, new IdentityHashMap<>());
        if (after != 0) {
            problems.add(owner + " socket still held " + after + " chars after the message ended");
        }
    }

    /** Chars in every StringBuilder reachable from {@code o} through the mod's own objects (two levels). */
    private static long heldChars(Object o, int depth, Map<Object, Boolean> seen) throws Exception {
        if (o == null || seen.put(o, Boolean.TRUE) != null) {
            return 0;
        }
        if (o instanceof StringBuilder sb) {
            return sb.length();
        }
        if (depth > 2 || !o.getClass().getName().startsWith("com.killer560.")) {
            return 0;
        }
        long sum = 0;
        for (Class<?> c = o.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) || f.getType().isPrimitive()) {
                    continue;
                }
                f.setAccessible(true);
                sum += heldChars(f.get(o), depth + 1, seen);
            }
        }
        return sum;
    }

    private static void frameBuffer(List<String> problems) throws Exception {
        Class<?> fb = Class.forName("com.killer560.hub.relay.FrameBuffer");
        Constructor<?> ctor = fb.getDeclaredConstructor();
        ctor.setAccessible(true);
        Object b = ctor.newInstance();
        var add = fb.getDeclaredMethod("add", CharSequence.class, boolean.class);
        add.setAccessible(true);
        Object split = null;
        add.invoke(b, "{\"type\":", false);
        split = add.invoke(b, "\"pong\"}", true);
        if (!"{\"type\":\"pong\"}".equals(split)) {
            problems.add("a message in two parts came out as " + split);
        }
        String big = "y".repeat(700_000);
        Object r1 = add.invoke(b, big, false);
        Object r2 = add.invoke(b, big, true);
        if (r1 != null || r2 != null) {
            problems.add("an oversized message was not dropped");
        }
        Object next = add.invoke(b, "{\"a\":1}", true);
        if (!"{\"a\":1}".equals(next)) {
            problems.add("the message after a dropped one came out as " + next);
        }
    }

    private static String escape(String s) {
        StringBuilder out = new StringBuilder();
        for (char ch : s.toCharArray()) {
            out.append(ch < 0x20 || ch > 0x7E ? String.format("\\u%04X", (int) ch) : String.valueOf(ch));
        }
        return out.toString();
    }
}
