package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.zip.GZIPInputStream;

/**
 * 1211-logic-shareextra-*: Share Extra Data (mod shareextra-mod-1211). The relay is an in-process stub on
 * {@code killer560.net.shareextra-relay}; the wish list is signed by a key pair made here, whose public half goes in
 * {@code killer560.shareextra.testPubKey} (honored only in a client gametest). Every step asserts what the STUB got.
 *
 * <pre>
 * 1211-logic-shareextra-default    a fresh config is OFF and writes no file; profile imports can never change it
 * 1211-logic-shareextra-sig        good signature: the wish is active; bad, tampered body, missing header, other key: nothing
 * 1211-logic-shareextra-inactive   a wish for a collector this jar lacks: the gate stays false, an offer collects nothing
 * 1211-logic-shareextra-upload     one item: one POST /share/upload, gzip ndjson, headers, X-Hash, "h", no X-Ident-Token
 * 1211-logic-shareextra-dedupe     the same item (and the same map at another time) twice: one upload line
 * 1211-logic-shareextra-daily      a second item the same day waits; the next day it goes; maxItemsPerDay caps the queue
 * 1211-logic-shareextra-blocklist  items carrying an email, a token key, the live access token, a .claude path: dropped
 * 1211-logic-shareextra-off        OFF: the gate is false, nothing is collected, fetched or uploaded
 * 1211-logic-shareextra-delete     Delete: POST /share/delete with X-Install-Token, and the waiting queue is forgotten
 * 1211-logic-shareextra-perf       no active wish: 200k offers collect nothing and cost one boolean read each
 * 1211-logic-shareextra-map        the dungeon-map collector is registered (jar with the map) and its item has the fields
 * </pre>
 */
public final class ShareExtra1211Cases {

    static final String FEATURE = "shareextra.ShareExtra";
    public static final String FEATURE_NAME = FEATURE;
    static final String CONFIG = "shareextra.ShareExtraConfig";
    static final String MAP = "livemap.MapShareCollector";
    static final String PROP = "killer560.net.shareextra-relay";
    static final String KEY_PROP = "killer560.shareextra.testPubKey";
    static volatile ClientGameTestContext ctx;

    private ShareExtra1211Cases() {
    }

    /** One request the stub got. */
    public record Call(String method, String path, Map<String, String> headers, byte[] body) {
        public String header(String name) {
            return headers.get(name.toLowerCase());
        }

        /** The upload's lines (gunzipped). */
        public List<JsonObject> lines() {
            List<JsonObject> out = new ArrayList<>();
            try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(body))) {
                for (String l : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n")) {
                    if (!l.isBlank()) {
                        out.add(JsonParser.parseString(l).getAsJsonObject());
                    }
                }
            } catch (IOException e) {
                throw new AssertionError("upload body is not gzip: " + e);
            }
            return out;
        }
    }

    /** The stub relay: serves a signed wish list, records every request, answers uploads with {@link #uploadStatus}. */
    public static final class Stub implements AutoCloseable {
        public final List<Call> calls = new CopyOnWriteArrayList<>();
        public final Map<String, Integer> status = new ConcurrentHashMap<>();
        public volatile byte[] wishes = new byte[0];
        public volatile String sig;
        final KeyPair keys;
        final HttpServer server;
        final String before;
        final String beforeKey;

        public Stub() throws Exception {
            before = System.getProperty(PROP);
            beforeKey = System.getProperty(KEY_PROP);
            keys = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                try {
                    Map<String, String> h = new ConcurrentHashMap<>();
                    ex.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(), String.join(",", v)));
                    String path = ex.getRequestURI().getPath();
                    calls.add(new Call(ex.getRequestMethod(), path, h, ex.getRequestBody().readAllBytes()));
                    byte[] b = path.equals("/share/wishes") ? wishes : new byte[0];
                    if (path.equals("/share/wishes") && sig != null) {
                        ex.getResponseHeaders().add("X-Share-Sig", sig);
                    }
                    int code = status.getOrDefault(path, 200);
                    ex.sendResponseHeaders(code, code == 204 || b.length == 0 ? -1 : b.length);
                    if (b.length > 0 && code != 204) {
                        ex.getResponseBody().write(b);
                    }
                } catch (RuntimeException ignored) {
                    // never throw inside the stub
                } finally {
                    ex.close();
                }
            });
            server.start();
            System.setProperty(PROP, "http://127.0.0.1:" + server.getAddress().getPort());
            System.setProperty(KEY_PROP, Base64.getEncoder().encodeToString(keys.getPublic().getEncoded()));
            setEnabled(true);
            Mod.staticCall(FEATURE, "resetForTest");
        }

        /** Serves {@code json} signed with this stub's key. */
        public void serve(String json) throws Exception {
            byte[] body = json.getBytes(StandardCharsets.UTF_8);
            sig = sign(keys, body);
            wishes = body;
        }

        public List<Call> to(String path) {
            return calls.stream().filter(k -> k.path().equals(path)).toList();
        }

        @Override
        public void close() {
            try {
                Mod.staticCall(FEATURE, "resetForTest");
                setEnabled(false);
            } finally {
                restore(PROP, before);
                restore(KEY_PROP, beforeKey);
                server.stop(0);
            }
        }
    }

    static void restore(String k, String v) {
        if (v == null) System.clearProperty(k);
        else System.setProperty(k, v);
    }

    static String sign(KeyPair kp, byte[] body) throws Exception {
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(kp.getPrivate());
        s.update(body);
        return Base64.getEncoder().encodeToString(s.sign());
    }

    static Object cfg() {
        return Mod.staticCall(CONFIG, "getInstance");
    }

    public static void setEnabled(boolean on) {
        Mod.call(cfg(), "setEnabled", on);
        Mod.call(cfg(), "save");
    }

    public static boolean enabled() {
        return (Boolean) Mod.call(cfg(), "isEnabled");
    }

    /** A one-wish list for {@code collector} (the testkit's own collector by default). */
    public static String list(String collector, int maxItems) {
        return "{\"v\":1,\"ttl\":86400,\"wishes\":[{\"id\":\"tk-wish\",\"collector\":\"" + collector
                + "\",\"sampleRate\":1,\"maxBytesPerDay\":200000,\"maxItemsPerDay\":" + maxItems + ",\"note\":\"testkit items\"}]}";
    }

    static final String TEST_COLLECTOR = "diagnostic:testkit";

    static String counts() {
        return (String) Mod.staticCall(FEATURE, "countsForTest");
    }

    public static int count(String name) {
        for (String p : counts().split(" ")) {
            if (p.startsWith(name + "=")) {
                return Integer.parseInt(p.substring(name.length() + 1));
            }
        }
        return -1;
    }

    static String fetch() {
        return (String) Mod.staticCall(FEATURE, "fetchNowForTest");
    }

    static void offer(String json) {
        Mod.staticCall(FEATURE, "offerForTest", json);
    }

    static Path file() {
        return (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-shareextra.json");
    }

    // ---- cases ------------------------------------------------------------------------------------------------------

    static void defaults(LogicCase c) throws Exception {
        Path f = file();
        byte[] saved = Files.exists(f) ? Files.readAllBytes(f) : null;
        try {
            Files.deleteIfExists(f);
            Mod.staticCall(CONFIG, "load");
            c.check("a fresh config is OFF (only the tour or its skip turns it on)", !enabled());
            c.check("with no skip notice waiting", !(Boolean) Mod.call(cfg(), "isSkipNotice"));
            c.check("and no account name shared", !(Boolean) Mod.call(cfg(), "isShareIdent"));
            c.check("and no player names", !(Boolean) Mod.call(cfg(), "isShareNames"));
            c.check("loading defaults wrote no file", !Files.exists(f));
            c.check("the gate is false", !(Boolean) Mod.staticCall(FEATURE, "gateForTest"));
            Object locked = Mod.field("profiles.ProfileManager", "IMPORT_LOCKED_FIELDS");
            c.check("someone else's profile can never switch it", String.valueOf(locked).contains("killer560smod-shareextra.json"),
                    String.valueOf(locked));
            Object keys = ((Map<?, ?>) locked).get("killer560smod-shareextra.json");
            c.check("nor its player names", ((java.util.Collection<?>) keys).containsAll(List.of("shareNames", "namesKnown")), String.valueOf(keys));
            Object excluded = Mod.field("profiles.ProfileData", "EXCLUDED_NAMES");
            c.check("the install id never rides in a profile", String.valueOf(excluded).contains("shareextra-id.txt"),
                    String.valueOf(excluded));
        } finally {
            if (saved != null) Files.write(f, saved);
            else Files.deleteIfExists(f);
            Mod.staticCall(CONFIG, "load");
        }
    }

    static void sig(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            String body = list(TEST_COLLECTOR, 100);
            s.serve(body);
            c.eq("a good signature makes the wish active", TEST_COLLECTOR, fetch());
            c.check("the stub served the list", s.to("/share/wishes").size() == 1, String.valueOf(s.calls.size()));
            c.check("and the gate is on", (Boolean) Mod.staticCall(FEATURE, "gateForTest"));

            Mod.staticCall(FEATURE, "resetForTest");
            s.serve(body);
            byte[] other = new byte[64];
            other[0] = 1;
            s.sig = Base64.getEncoder().encodeToString(other);
            c.eq("a bad signature: nothing active", "", fetch());
            c.check("and it says why", String.valueOf(Mod.staticCall(FEATURE, "lastResultForTest")).contains("signature"),
                    String.valueOf(Mod.staticCall(FEATURE, "lastResultForTest")));

            Mod.staticCall(FEATURE, "resetForTest");
            s.serve(body);
            s.wishes = body.replace("\"sampleRate\":1", "\"sampleRate\":1.0").getBytes(StandardCharsets.UTF_8);
            c.eq("a body changed after signing: nothing active", "", fetch());

            Mod.staticCall(FEATURE, "resetForTest");
            s.serve(body);
            s.sig = null;
            c.eq("no signature header: nothing active", "", fetch());

            Mod.staticCall(FEATURE, "resetForTest");
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            s.wishes = b;
            s.sig = sign(KeyPairGenerator.getInstance("Ed25519").generateKeyPair(), b);
            c.eq("signed by another key: nothing active", "", fetch());
            c.check("and the gate stays false", !(Boolean) Mod.staticCall(FEATURE, "gateForTest"));
            c.check("5 fetches reached the stub (the feature did ask)", s.to("/share/wishes").size() == 5,
                    String.valueOf(s.to("/share/wishes").size()));
        }
    }

    static void inactive(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list("diagnostic:not-in-this-jar", 100));
            c.eq("a wish for a collector this jar lacks is not active", "", fetch());
            c.check("the list was fetched", s.to("/share/wishes").size() == 1);
            c.check("the gate stays false", !(Boolean) Mod.staticCall(FEATURE, "gateForTest"));
            offer("{\"a\":1}");
            c.eq("an offer collects nothing", 0, count("collects"));
            c.eq("and keeps nothing", 0, count("collected"));
            c.check("nothing was uploaded", s.to("/share/upload").isEmpty());
        }
    }

    static void upload(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 100));
            c.eq("active", TEST_COLLECTOR, fetch());
            offer("{\"kind\":\"one\",\"n\":7}");
            List<Call> up = s.to("/share/upload");
            c.check("one POST /share/upload", up.size() == 1 && up.get(0).method().equals("POST"), s.calls.toString());
            if (up.isEmpty()) {
                return;
            }
            Call u = up.get(0);
            String id = (String) Mod.staticCall(FEATURE, "installIdForTest");
            c.eq("X-Install is the install id", id, u.header("X-Install-Token"));
            c.eq("X-Wish", "tk-wish", u.header("X-Wish"));
            c.check("X-Variant is cheat or legit", "cheat".equals(u.header("X-Variant")) || "legit".equals(u.header("X-Variant")),
                    u.header("X-Variant"));
            c.check("X-Mod is set", u.header("X-Mod") != null && !u.header("X-Mod").isBlank());
            c.eq("X-Hash is the sha256 of the body", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(u.body())),
                    u.header("X-Hash"));
            c.check("no X-Ident while the account switch is off", u.header("X-Ident-Token") == null);
            c.check("no Authorization header (anonymous)", u.header("Authorization") == null);
            List<JsonObject> lines = u.lines();
            c.eq("one ndjson line", 1, lines.size());
            c.check("the item came through with its hash", lines.size() == 1 && lines.get(0).get("n").getAsInt() == 7
                    && lines.get(0).has("h"), lines.toString());
            c.eq("counted as one upload", 1, count("uploads"));
            c.eq("and nothing waits", 0, count("pending"));
        }
    }

    static void dedupe(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 100));
            c.eq("active", TEST_COLLECTOR, fetch());
            Mod.staticCall(FEATURE, "setDayForTest", 1000);
            offer("{\"kind\":\"same\"}");
            offer("{\"kind\":\"same\"}");
            c.eq("the same item twice is one", 1, count("collected"));
            c.eq("and one dupe", 1, count("dupes"));
            // The same map seen at another time is the same item: its dedupeKey decides.
            if (Mod.has(MAP)) {
                String a = (String) Mod.staticCall(MAP, "itemForTest", 3, "F7");
                JsonObject later = JsonParser.parseString(a).getAsJsonObject();
                later.addProperty("endMs", 999_999L);
                Mod.staticCall(FEATURE, "setDayForTest", 1001);
                offer(a);
                offer(later.toString());
                c.eq("the same map at another time is one item", 2, count("collected"));
                c.eq("two dupes now", 2, count("dupes"));
                List<Call> up = s.to("/share/upload");
                JsonObject sent = up.isEmpty() ? null : up.get(up.size() - 1).lines().get(0);
                c.check("the map went up without its dedupeKey", sent != null && !sent.has("dedupeKey") && sent.has("pixelsGz"),
                        String.valueOf(sent == null ? null : sent.keySet()));
            } else {
                c.note("no dungeon map in this jar: map dedupe not checked");
            }
        }
    }

    static void daily(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 3));
            c.eq("active", TEST_COLLECTOR, fetch());
            Mod.staticCall(FEATURE, "setDayForTest", 2000);
            offer("{\"n\":1}");
            c.eq("the first item goes up at once", 1, s.to("/share/upload").size());
            offer("{\"n\":2}");
            offer("{\"n\":3}");
            offer("{\"n\":4}");
            offer("{\"n\":5}");
            c.eq("the same day nothing more goes up", 1, s.to("/share/upload").size());
            c.eq("three wait (maxItemsPerDay 3)", 3, count("pending"));
            c.eq("the fourth found the queue full", 1, count("full"));
            Mod.staticCall(FEATURE, "setDayForTest", 2001);
            List<Call> up = s.to("/share/upload");
            c.eq("the next day the waiting items go in one upload", 2, up.size());
            c.check("with the three items", up.size() == 2 && up.get(1).lines().size() == 3,
                    up.size() == 2 ? String.valueOf(up.get(1).lines()) : "");
            c.eq("nothing waits after", 0, count("pending"));

            // The relay's "done for today" (429) keeps the items for tomorrow.
            s.status.put("/share/upload", 429);
            Mod.staticCall(FEATURE, "setDayForTest", 2002);
            offer("{\"n\":6}");
            c.eq("a 429 keeps the item", 1, count("pending"));
            c.eq("the 429 upload was tried once", 3, s.to("/share/upload").size());
            offer("{\"n\":7}");
            c.eq("and nothing more is sent that day", 3, s.to("/share/upload").size());
            c.eq("two wait", 2, count("pending"));
            s.status.put("/share/upload", 200);
            Mod.staticCall(FEATURE, "setDayForTest", 2003);
            c.eq("the next day they go", 4, s.to("/share/upload").size());
            c.eq("nothing waits", 0, count("pending"));
        }
    }

    static void blocklist(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 100));
            c.eq("active", TEST_COLLECTOR, fetch());
            String token = ctx.computeOnClient(mc -> mc.getUser().getAccessToken());
            String[] bad = {
                "{\"contact\":\"someone@example.com\"}",
                "{\"accessToken\":\"x\"}",
                "{\"nested\":{\"sessionId\":\"abc\"}}",
                "{\"path\":\"C:/Users/x/.claude/secrets/k.txt\"}",
                "{\"file\":\"launcher_accounts.json\"}",
                "{\"auth\":\"Bearer abc.def\"}",
                "{\"jwt\":\"eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.abcdEFGH\"}",
                "{\"profile\":\"0123abcd-0123-4567-89ab-0123456789ab\"}",
            };
            if (token != null && token.length() >= 8) {
                bad = java.util.Arrays.copyOf(bad, bad.length + 1);
                bad[bad.length - 1] = "{\"anything\":\"x" + token + "x\"}";
            } else {
                c.note("the test session's token is too short to look for: live-token check not exercised");
            }
            for (String b : bad) {
                offer(b);
            }
            c.eq("every item with a secret shape was dropped", bad.length, count("blocked"));
            c.eq("none kept", 0, count("collected"));
            c.check("nothing went up", s.to("/share/upload").isEmpty(), s.calls.toString());
            offer("{\"secrets\":5,\"room\":\"Trap\"}");
            c.eq("a plain item (a room's secret count) still goes", 1, count("collected"));
        }
    }

    static void off(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 100));
            c.eq("active while ON", TEST_COLLECTOR, fetch());
            setEnabled(false);
            c.check("OFF drops the gate at once", !(Boolean) Mod.staticCall(FEATURE, "gateForTest"));
            offer("{\"n\":1}");
            c.eq("OFF collects nothing", 0, count("collects"));
            s.calls.clear();
            fetch();
            Mod.staticCall(FEATURE, "setDayForTest", 3000);
            c.check("OFF neither fetches nor uploads", s.calls.isEmpty(), s.calls.toString());
            c.check("OFF is saved", Files.readString(file()).contains("\"enabled\": false"));
        }
    }

    static void delete(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 100));
            c.eq("active", TEST_COLLECTOR, fetch());
            Mod.staticCall(FEATURE, "setDayForTest", 4000);
            offer("{\"n\":1}");
            offer("{\"n\":2}");
            c.eq("one waits", 1, count("pending"));
            int status = (Integer) Mod.staticCall(FEATURE, "deleteForTest");
            c.eq("the relay answered the delete", 200, status);
            List<Call> del = s.to("/share/delete");
            c.check("one POST /share/delete", del.size() == 1 && del.get(0).method().equals("POST"), s.calls.toString());
            c.eq("with the install id", Mod.staticCall(FEATURE, "installIdForTest"), del.isEmpty() ? null : del.get(0).header("X-Install-Token"));
            c.eq("the waiting item is forgotten", 0, count("pending"));
            List<String> lines = (List<String>) Mod.staticCall(FEATURE, "statusLines");
            c.check("the card says it was deleted", String.join(" | ", lines).toLowerCase().contains("delet"), lines.toString());
        }
    }

    static void perf(LogicCase c) throws Exception {
        try (Stub s = new Stub()) {
            c.check("ON with no wish list: the gate is false", !(Boolean) Mod.staticCall(FEATURE, "gateForTest"));
            Mod.staticCall(FEATURE, "timeOffersForTest", 200_000); // warm up
            long ns = (Long) Mod.staticCall(FEATURE, "timeOffersForTest", 200_000);
            c.eq("200k offers ran no collector", 0, count("collects"));
            c.check("and made no request", s.calls.isEmpty(), s.calls.toString());
            double each = ns / 200_000.0;
            c.note(String.format("offer with no active wish: %.1f ns each", each));
            c.check("each offer costs under 200 ns (one boolean read)", each < 200, String.format("%.1f ns", each));
            // A dungeon map's pixels are 21,848 characters with no @ in them: the email search took 1 to 5 s of CPU on one.
            String pixels = Base64.getEncoder().encodeToString(new byte[128 * 128]);
            long t0 = System.nanoTime();
            c.eq("a dungeon map holds nothing blocked", null, Mod.staticCall("shareextra.ShareBlocklist", "value", pixels, null));
            double ms = (System.nanoTime() - t0) / 1e6;
            c.check("and is checked in under 100 ms", ms < 100, String.format("%.1f ms", ms));
            c.eq("an email inside a long text is still found", "an email",
                    Mod.staticCall("shareextra.ShareBlocklist", "value", pixels.substring(0, 2_000) + " a@b.com " + pixels.substring(0, 2_000), null));
        }
    }

    static void map(LogicCase c) throws Exception {
        if (!Mod.has(MAP)) {
            c.note("this jar has no dungeon map module: nothing to check");
            return;
        }
        c.check("the dungeon-map collector is registered", (Boolean) Mod.staticCall(MAP, "hookedForTest"),
                String.valueOf(Mod.staticCall(FEATURE, "collectorsForTest")));
        List<?> fields = (List<?>) Mod.staticCall(MAP, "fieldsForTest");
        for (String f : new String[] {"floor", "pixelsGz", "rooms", "predicted", "dedupeKey", "roomSize", "cornerX", "cornerZ"}) {
            c.check("the map item has " + f, fields.contains(f), fields.toString());
        }
        JsonObject o = JsonParser.parseString((String) Mod.staticCall(MAP, "itemForTest", 5, "F7")).getAsJsonObject();
        c.eq("the pixels are the 128x128 map", 128 * 128,
                new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(o.get("pixelsGz").getAsString()))).readAllBytes().length);
        String all = o.toString().toLowerCase();
        c.check("no player name or uuid field", !all.contains("\"name\":\"" + ctx.computeOnClient(mc -> mc.getUser().getName()).toLowerCase()),
                all.length() > 300 ? all.substring(0, 300) : all);
    }

    /** A day's maps all wait for the next upload: unpacked pictures filled the 512 KB queue after about twenty. */
    static void mapQueue(LogicCase c) throws Exception {
        if (!Mod.has(MAP)) {
            c.note("this jar has no dungeon map module: nothing to check");
            return;
        }
        try (Stub s = new Stub()) {
            s.serve(list(TEST_COLLECTOR, 300));
            c.eq("active", TEST_COLLECTOR, fetch());
            Mod.staticCall(FEATURE, "setDayForTest", 5000);
            for (int i = 0; i < 60; i++) {
                offer((String) Mod.staticCall(MAP, "itemForTest", i, "F7"));
            }
            c.eq("all sixty maps were taken", 60, count("collected"));
            c.eq("none found the queue full", 0, count("full"));
            c.eq("fifty-nine wait for tomorrow", 59, count("pending"));
        }
    }

    static void register(ClientGameTestContext c) {
        ctx = c;
        LogicCase.runOffClient(c, "1211-logic-shareextra-default", ShareExtra1211Cases::defaults);
        LogicCase.runOffClient(c, "1211-logic-shareextra-sig", ShareExtra1211Cases::sig);
        LogicCase.runOffClient(c, "1211-logic-shareextra-inactive", ShareExtra1211Cases::inactive);
        LogicCase.runOffClient(c, "1211-logic-shareextra-upload", ShareExtra1211Cases::upload);
        LogicCase.runOffClient(c, "1211-logic-shareextra-dedupe", ShareExtra1211Cases::dedupe);
        LogicCase.runOffClient(c, "1211-logic-shareextra-daily", ShareExtra1211Cases::daily);
        LogicCase.runOffClient(c, "1211-logic-shareextra-blocklist", ShareExtra1211Cases::blocklist);
        LogicCase.runOffClient(c, "1211-logic-shareextra-off", ShareExtra1211Cases::off);
        LogicCase.runOffClient(c, "1211-logic-shareextra-delete", ShareExtra1211Cases::delete);
        LogicCase.runOffClient(c, "1211-logic-shareextra-perf", ShareExtra1211Cases::perf);
        LogicCase.runOffClient(c, "1211-logic-shareextra-map", ShareExtra1211Cases::map);
        LogicCase.runOffClient(c, "1227-logic-shareextra-mapqueue", ShareExtra1211Cases::mapQueue);
    }
}
