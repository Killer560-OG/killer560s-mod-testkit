package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;

import dev.testkit.gametest.FakeWebSocketServer;
import dev.testkit.gametest.mod.Mod;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * The relay is asked only when there is a reason (mod usage-savings-1227). Every case runs the mod's own clients against
 * servers of this PC and judges by what those servers received.
 * <ul>
 *   <li>1228-usage-online-asked: with the sim-invite socket up the game sends no word about where it is until the relay asks;
 *       each question gets exactly one {type, location} with the island of that moment. Receive Sim Invites off: it reports
 *       itself; back on: it takes that report back and is silent again.</li>
 *   <li>1228-usage-socket-dead: a socket whose pings stay unanswered is dropped and made anew, with the same sign-in.</li>
 *   <li>1228-usage-list-pushed: a signed safety list sent over the socket is taken and saved, one with a wrong signature is
 *       not, the next connect names its number, and the check that runs without a socket names it too.</li>
 *   <li>1228-usage-supporters: the poll names the version it has and keeps the list on "unchanged"; a player's own change
 *       still asks for the whole list.</li>
 *   <li>1228-usage-retry-spread: a thousand games dropped at once come back spread over 15 s, later tries over minutes.</li>
 * </ul>
 */
final class HxUsage1228Cases {

    private static final String P = "onlinecount.OnlinePresence", REACH = "roomsim.SimReach", KS = "killswitch.KillSwitch";

    private HxUsage1228Cases() {
    }

    static void register(Session s) {
        s.test("1228-usage-online-asked", HxUsage1228Cases::asked);
        s.test("1228-usage-socket-dead", HxUsage1228Cases::dead);
        s.test("1228-usage-list-pushed", HxUsage1228Cases::pushed);
        s.test("1228-usage-supporters", HxUsage1228Cases::supporters);
        s.test("1228-usage-retry-spread", HxUsage1228Cases::spread);
    }

    /** An HTTP server that keeps "METHOD path?query body" of each request. */
    private static final class Http implements AutoCloseable {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final List<String> got = new CopyOnWriteArrayList<>();
        volatile int status = 204;
        volatile String body = "";

        Http() throws java.io.IOException {
            server.createContext("/", ex -> {
                got.add(ex.getRequestMethod() + " " + ex.getRequestURI() + " " + new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
                byte[] out = body.getBytes(StandardCharsets.UTF_8);
                ex.sendResponseHeaders(status, status == 200 ? out.length : -1);
                if (status == 200) ex.getResponseBody().write(out);
                ex.close();
            });
            server.start();
        }

        String url() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

        @Override
        public void close() { server.stop(0); }
    }

    private static void invites(Session c, boolean on) {
        run(c, () -> Mod.call(Mod.staticCall("roomsim.SimCoopConfig", "get"), "setReceiveInvites", on));
    }

    /** The mod's own sim-invite client connected to {@code relay}. */
    private static void connect(Session c, FakeWebSocketServer relay) {
        System.setProperty("killer560.net.simrooms-relay", "http://127.0.0.1:" + relay.port());
        Mod.staticCall("relay.RelayCalls", "setTokenForTest", "usage-1228");
        invites(c, true);
        run(c, () -> Mod.staticCall(REACH, "reconnectForTest"));
        c.waitUntil("the sim-invite socket is up", mc -> relay.open() == 1 && (Boolean) Mod.staticCall(REACH, "connectedForTest"), 200);
    }

    private static void reset(Session c) {
        System.clearProperty("killer560.net.simrooms-relay");
        System.clearProperty("killer560.net.presence-relay");
        System.clearProperty("killer560.net.blocklist-relay");
        System.clearProperty("killer560.net.supporters-relay");
        System.clearProperty("killer560.test.presence");
        System.clearProperty("killer560.test.presenceIntervalMs");
        System.clearProperty("killer560.blocklist.testPubKey");
        Mod.staticCall("relay.RelayCalls", "setTokenForTest", (Object) null);
        invites(c, true);
        run(c, () -> Mod.staticCall(REACH, "reconnectForTest"));
        hub(c);
    }

    private static List<JsonObject> answers(FakeWebSocketServer relay) {
        return relay.frames().stream().map(f -> JsonParser.parseString(f).getAsJsonObject())
                .filter(o -> !"blocks".equals(o.get("type").getAsString())).toList();
    }

    private static void ask(Session c, FakeWebSocketServer relay, int nth, String island) throws Exception {
        relay.send("{\"type\":\"where\"}");
        c.waitUntil("answer " + nth, mc -> answers(relay).size() >= nth, 100);
        c.ctx().waitTicks(20);
        List<JsonObject> all = answers(relay);
        JsonObject last = all.get(all.size() - 1);
        c.check(all.size() == nth, "one question, not one answer: " + all);
        c.check(last.keySet().equals(Set.of("type", "location")) && "at".equals(last.get("type").getAsString()), "the answer is " + last);
        c.check(island.equals(last.get("location").getAsString()), "answered " + last + " on " + island);
    }

    private static void asked(Session c) throws Exception {
        Mod.Mark mark = Mod.mark();
        try (FakeWebSocketServer relay = new FakeWebSocketServer(); Http presence = new Http()) {
            hub(c);
            connect(c, relay);
            Mod.staticCall(P, "clearForTest");
            System.setProperty("killer560.net.presence-relay", presence.url());
            System.setProperty("killer560.test.presenceIntervalMs", "1000");
            System.setProperty("killer560.test.presence", "true");
            c.ctx().waitTicks(200);
            c.check(presence.got.isEmpty() && answers(relay).isEmpty(), "sent with nobody asking: " + presence.got + answers(relay));
            String path = relay.requests().get(0).path();
            c.check(path.contains("&where=1") && path.contains("&list="), "the socket does not say it answers: " + path.replaceAll("token=[^&]*", "token"));
            ask(c, relay, 1, "Hub");
            c.hx().sidebar("SKYBLOCK", "Late Winter 3rd", "\u23e3 Lava Springs", "Purse: 0");
            c.hx().tab(List.of("Area: Dwarven Mines", "Profile: Test"), null, null);
            c.ctx().waitTicks(60);
            c.check(answers(relay).size() == 1, "an island change was sent unasked: " + answers(relay));
            ask(c, relay, 2, "Dwarven Mines");
            c.check(presence.got.isEmpty(), "reported by itself with the socket up: " + presence.got);

            invites(c, false);
            c.waitUntil("two reports of its own", mc -> presence.got.size() >= 2, 200);
            JsonObject own = JsonParser.parseString(presence.got.get(0).split(" ", 3)[2]).getAsJsonObject();
            c.check(own.keySet().equals(Set.of("session", "location", "slow")) && own.get("slow").getAsBoolean()
                    && "Dwarven Mines".equals(own.get("location").getAsString()), "its own report is " + own);
            invites(c, true);
            c.waitUntil("the report is taken back", mc -> presence.got.get(presence.got.size() - 1).contains("\"Offline\""), 200);
            int n = presence.got.size();
            c.ctx().waitTicks(100);
            c.check(presence.got.size() == n, "still reporting with the socket up: " + presence.got.subList(n, presence.got.size()));
            c.note("asked twice, answered " + answers(relay) + "; own reports " + (n - 1));
        } finally {
            reset(c);
        }
        Mod.assertHealthy(mark);
    }

    private static void dead(Session c) throws Exception {
        Mod.Mark mark = Mod.mark();
        try (FakeWebSocketServer relay = new FakeWebSocketServer()) {
            hub(c);
            connect(c, relay);
            run(c, () -> Mod.setField(REACH, "lastPongMs", System.currentTimeMillis() - 120_000L));
            c.waitUntil("the dead socket is given up", mc -> !(Boolean) Mod.staticCall(REACH, "connectedForTest"), 60);
            long wait = c.onClient(mc -> (Long) Mod.field(REACH, "nextTryMs") - System.currentTimeMillis());
            c.check(wait > -1_000 && wait <= 15_000, "the first retry is " + wait + " ms away");
            c.waitUntil("a new socket", mc -> relay.requests().size() == 2 && (Boolean) Mod.staticCall(REACH, "connectedForTest"), 400);
            c.note("first retry was " + wait + " ms away");
        } finally {
            reset(c);
        }
        Mod.assertHealthy(mark);
    }

    private static String signed(KeyPair pair, long number) throws Exception {
        String json = "{\"number\":" + number + ",\"entries\":[]}";
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pair.getPrivate());
        s.update(("killer560smod-blocklist-v1\n" + json).getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(s.sign()) + "\n" + json;
    }

    private static String listMessage(String file) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "blocklist");
        o.addProperty("file", file);
        return o.toString();
    }

    private static void pushed(Session c) throws Exception {
        Mod.Mark mark = Mod.mark();
        KeyPair ours = KeyPairGenerator.getInstance("Ed25519").generateKeyPair(), other = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        Object before = Mod.field(KS, "list");
        Path file = (Path) Mod.field(KS, "FILE");
        byte[] saved = Files.exists(file) ? Files.readAllBytes(file) : null;
        try (FakeWebSocketServer relay = new FakeWebSocketServer(); Http lists = new Http()) {
            System.setProperty("killer560.blocklist.testPubKey", Base64.getEncoder().encodeToString(ours.getPublic().getEncoded()));
            System.setProperty("killer560.net.blocklist-relay", lists.url());
            connect(c, relay);
            relay.send(listMessage(signed(other, 900_002)));
            relay.send(listMessage(signed(ours, 900_001)));
            c.waitUntil("the pushed list is taken", mc -> ((Number) Mod.staticCall(KS, "number")).longValue() == 900_001L, 100);
            c.check(Files.exists(file) && Files.readString(file).contains("900001"), "the pushed list was not saved");
            run(c, () -> Mod.staticCall(REACH, "reconnectForTest"));
            c.waitUntil("a new socket", mc -> relay.requests().size() == 2, 200);
            String path = relay.requests().get(1).path();
            c.check(path.endsWith("&list=900001"), "the new socket does not name the list: " + path.replaceAll("token=[^&]*", "token"));

            c.waitUntil("the socket is up", mc -> (Boolean) Mod.staticCall(REACH, "connectedForTest"), 100);
            Mod.setField(KS, "checkedAt", System.currentTimeMillis());
            Mod.staticCall(KS, "checkIfDue");
            c.check(lists.got.isEmpty(), "checked with the socket up: " + lists.got);
            Mod.setField(KS, "checkedAt", System.currentTimeMillis() - 61 * 60_000L);
            Mod.staticCall(KS, "checkIfDue");
            c.check(lists.got.size() == 1, "no hourly check: " + lists.got);
            invites(c, false);
            c.waitUntil("the socket is down", mc -> !(Boolean) Mod.staticCall(REACH, "connectedForTest"), 100);
            lists.status = 304;
            Mod.staticCall(KS, "checkIfDue");
            c.check(lists.got.size() == 2 && lists.got.get(1).startsWith("GET /blocklist?n=900001 "), "without a socket it asked " + lists.got);
            c.check(((Number) Mod.staticCall(KS, "number")).longValue() == 900_001L, "\"unchanged\" lost the list");
        } finally {
            Mod.setField(KS, "list", before);
            if (saved == null) Files.deleteIfExists(file);
            else Files.write(file, saved);
            reset(c);
        }
        Mod.assertHealthy(mark);
    }

    /** The scheduled poll, off the test thread as in the game: what takes its answer asks for the client. */
    private static Object poll(String fetcher, String feature) {
        Object taker = Mod.field(feature, "ON_FETCHED");
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> Mod.staticCall(fetcher, "fetchOnce", taker, false))
                .orTimeout(20, java.util.concurrent.TimeUnit.SECONDS).join();
    }

    private static void supporters(Session c) throws Exception {
        Mod.Mark mark = Mod.mark();
        String fetcher = "supporters.SupportersFetcher", feature = "supporters.SupportersFeature";
        Object byUuid = Mod.field(feature, "byUuid");
        Object held = Mod.field(fetcher, "held");
        java.util.UUID who = java.util.UUID.randomUUID();
        try (Http relay = new Http()) {
            System.setProperty("killer560.net.supporters-relay", relay.url());
            relay.status = 200;
            relay.body = "{\"version\":77,\"supporters\":[{\"uuid\":\"" + who + "\",\"name\":\"Tester\",\"scale\":1}]}";
            Mod.staticCall(feature, "refreshNow");
            c.waitUntil("the whole list", mc -> (Boolean) Mod.staticCall(feature, "isSupporter", who), 100);
            c.check(relay.got.equals(List.of("GET /supporters ")), "a refresh asked " + relay.got);
            relay.status = 304;
            Object ok = poll(fetcher, feature);
            c.check(Boolean.TRUE.equals(ok) && relay.got.get(1).equals("GET /supporters?v=77 "), "the poll asked " + relay.got);
            c.check((Boolean) Mod.staticCall(feature, "isSupporter", who), "\"unchanged\" lost the list");
            relay.status = 500;
            c.check(Boolean.FALSE.equals(poll(fetcher, feature)), "a 500 counted as a good answer");
            c.check((Boolean) Mod.staticCall(feature, "isSupporter", who), "a failed poll lost the list");
        } finally {
            Mod.setField(feature, "byUuid", byUuid);
            Mod.setField(fetcher, "held", held);
            reset(c);
        }
        Mod.assertHealthy(mark);
    }

    private static void spread(Session c) {
        long[] quarter = new long[4];
        for (int i = 0; i < 1000; i++) {
            long ms = (Long) Mod.staticCall("relay.RelayRetry", "delayMs", 1, 120_000L);
            c.check(ms >= 1_000 && ms <= 15_000, "the first retry is after " + ms + " ms");
            quarter[(int) Math.min(3, (ms - 1_000) / 3_500)]++;
        }
        for (long q : quarter) c.check(q > 150, "a thousand games did not spread: " + List.of(quarter[0], quarter[1], quarter[2], quarter[3]));
        List<Long> later = new ArrayList<>();
        for (int n : new int[]{2, 3, 4, 12}) {
            long ms = (Long) Mod.staticCall("relay.RelayRetry", "delayMs", n, 120_000L), base = Math.min(120_000L, 15_000L << (n - 1));
            c.check(ms >= base * 3 / 5 && ms <= base * 7 / 5, "try " + n + " waits " + ms + " ms");
            later.add(ms);
        }
        c.note("later tries " + later);
    }
}
