package dev.testkit.gametest.hx;

import com.google.gson.JsonPrimitive;
import dev.testkit.gametest.FakeWebSocketServer;
import dev.testkit.gametest.FakeWebSocketServer.Request;
import dev.testkit.gametest.hx.HxSpotifyDocCases.Peer;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.net.URLDecoder;
import java.net.http.WebSocketHandshakeException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import static dev.testkit.gametest.hx.HxKit.*;

/**
 * partyroom-proof-1222: the id of a party's relay room is a hash of its members' public names, so the relay wants to see
 * the names behind it and lets in only an account that is on them. In the first three a local server stands in for the relay
 * and sees the mod's own connect, which {@link FakeRelay} skips; each fails on origin 75e448ec59.
 * <ul>
 *   <li>1222-hx-partyroom-names: the connect to a party's room carries exactly the names its id is the hash of, and the new
 *       names once a member left; no other request (lobby room, lobby link, direct messages) carries any.</li>
 *   <li>1222-hx-partyroom-refused: after close code 4003, a 403 or a 426 the mod does not ask again for this party, and
 *       asks at once for the next one. A dropped line and a lobby room that says 403 are still tried again.</li>
 *   <li>1222-hx-partyroom-nick: no names are sent when the server knows the player by another name than his account's (the
 *       relay could not find him on them); one no is enough there too, and an account swap asks again.</li>
 *   <li>1222-hx-partyroom-relay-live (needs TESTKIT_RELAYS, else SKIP): the same join on real relays.</li>
 * </ul>
 */
final class HxPartyRoomProof1222Cases {
    private HxPartyRoomProof1222Cases() { }

    private static final String RC = "relay.RelayClient";
    private static final String CALLS = "relay.RelayCalls";
    private static final String HL = "relay.HypixelLocation";
    private static final String PT = "leapmenu.PartyTracker";
    private static final String MUC = "modusers.ModUserConfig";
    private static final String TAGC = "spotify.SongShareConfig";
    private static final String RELAY = "killer560.net.relay";
    private static final String HEADER = "x-room-names";
    /** Data no feature of the mod reads. */
    private static final String DATA = "tk.v1.party";

    static void register(Session s) {
        s.test("1222-hx-partyroom-names", HxPartyRoomProof1222Cases::names);
        s.test("1222-hx-partyroom-refused", HxPartyRoomProof1222Cases::refused);
        s.test("1222-hx-partyroom-nick", HxPartyRoomProof1222Cases::nick);
        String live = "1222-hx-partyroom-relay-live";
        String relays = System.getenv("TESTKIT_RELAYS");
        if (relays == null) {
            s.shelved(live, "needs TESTKIT_RELAYS=<url>[,<url>]: local relays as 2867 wants one", c -> { });
        } else {
            s.test(live, c -> {
                for (String url : relays.split(",")) {
                    live(c, url);
                }
            });
        }
    }

    // ---- the relay's side --------------------------------------------------------------------------------------------

    /** What a party's room answers; a lobby room always says 403 and anything else is not there. */
    private static volatile int partyAnswer;

    private static FakeWebSocketServer relay() throws IOException {
        partyAnswer = 101;
        return new FakeWebSocketServer(r -> room(r).startsWith("party:") ? partyAnswer : room(r).startsWith("lobby:") ? 403 : 404);
    }

    /** The room a request asks for, "" when it is no room's. */
    private static String room(Request r) {
        String start = "/ws?room=";
        return r.path().startsWith(start)
                ? URLDecoder.decode(r.path().substring(start.length()).split("&")[0], StandardCharsets.UTF_8) : "";
    }

    /** The requests for this room, or for any lobby room with "lobby:". */
    private static List<Request> asked(FakeWebSocketServer relay, String room) {
        return relay.requests().stream().filter(r -> room(r).startsWith(room)).toList();
    }

    /** The room the relay's rule gives these names (its src/room.ts, provesParty). */
    private static String roomOf(String names) throws Exception {
        byte[] hash = MessageDigest.getInstance("SHA-256").digest(names.getBytes(StandardCharsets.UTF_8));
        return "party:" + HexFormat.of().formatHex(hash, 0, 16);
    }

    // ---- the client's side -------------------------------------------------------------------------------------------

    private static Settings base(Session c, FakeWebSocketServer relay) {
        return base(c, "http://127.0.0.1:" + relay.port(), "testkit");
    }

    /** No party, Mod Chat on (it wants the party's room), Mod Tag on (it wants the lobby's), and the mod's relay is {@code url}. */
    private static Settings base(Session c, String url, String token) {
        HxSpotifyDocCases.noParty(c);
        String was = System.getProperty(RELAY);
        return HxSpotifyDocCases.noData(new Settings(c)).with("modchat.ModChatConfig", "Enabled", true)
                .with(TAGC, "ShareSong", false).with(TAGC, "ShowOthers", false)
                .with(MUC, "SeeOthers", true).with(MUC, "Share", true)
                .custom(() -> {
                    Mod.setField(HL, "lastLevel", Minecraft.getInstance().level);
                    Mod.setField(HL, "serverId", "mini1222PR");
                    Mod.staticCall(CALLS, "setTokenForTest", token);
                    System.setProperty(RELAY, url);
                }, () -> {
                    if (was == null) {
                        System.clearProperty(RELAY);
                    } else {
                        System.setProperty(RELAY, was);
                    }
                    Mod.staticCall(CALLS, "setTokenForTest", (Object) null);
                    Mod.setField(HL, "serverId", null);
                    Mod.staticCall(PT, "clearParty");
                });
    }

    /** Hypixel's /p list of you, HxMateB and HxMateA; returns the names as the relay wants them. */
    private static String party(Session c) {
        c.hx().chat("Party Members (3)");
        c.hx().chat("Party Leader: [MVP+] " + self(c) + " ●");
        c.hx().chat("Party Members: HxMateB ● [VIP] HxMateA ● ");
        c.waitUntil("PartyTracker lists both mates", mc -> ((List<?>) Mod.staticCall(PT, "teammates")).size() == 2, 60);
        return names(c, "HxMateA", "HxMateB");
    }

    private static String names(Session c, String... mates) {
        TreeSet<String> all = new TreeSet<>();
        for (String mate : mates) {
            all.add(mate.toLowerCase(Locale.ROOT));
        }
        all.add(self(c).toLowerCase(Locale.ROOT));
        return String.join(",", all);
    }

    /** The first request for this room; the mod looks at its room every 40 ticks. */
    private static Request awaitAsked(Session c, FakeWebSocketServer relay, String room, String what) {
        c.waitUntil(what, mc -> !asked(relay, room).isEmpty(), 200);
        return asked(relay, room).get(0);
    }

    private static void awaitConnected(Session c, String room) {
        c.waitUntil("connected to " + room, mc -> (Boolean) Mod.staticCall(RC, "isConnected") && room.equals(Mod.staticCall(RC, "room")), 200);
    }

    /** Waits up to {@code ms} on the real clock (the mod's retries run on it) for {@code count} requests for this room. */
    private static int askedWithin(Session c, FakeWebSocketServer relay, String room, int count, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (asked(relay, room).size() < count && System.currentTimeMillis() < end) {
            c.ctx().waitTicks(5);
        }
        return asked(relay, room).size();
    }

    private static String state(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.staticCall(RC, "state")));
    }

    /** After a no: 6 s without another try (an outage's first retry comes after 1.6 to 2.4 s). */
    private static void staysOut(Session c, FakeWebSocketServer relay, String room, String after) {
        int tries = askedWithin(c, relay, room, 2, 17_000); // past the latest first retry
        c.note("after " + after + ": " + tries + " request(s) for the room in all, state " + state(c));
        c.check(tries == 1, "after " + after + " the mod asked for the same party's room again");
        c.check("NO_ROOM".equals(state(c)), "after " + after + " the relay client reads " + state(c));
    }

    // ---- cases -------------------------------------------------------------------------------------------------------

    private static void names(Session c) throws Exception {
        try (FakeWebSocketServer relay = relay(); Settings s = base(c, relay)) {
            awaitAsked(c, relay, "lobby:", "the lobby room (no party yet)");
            String three = party(c);
            Request first = awaitAsked(c, relay, roomOf(three), "the room of " + three);
            c.note("party of three: " + room(first) + ", names " + first.headers().get(HEADER));
            c.check(three.equals(first.headers().get(HEADER)), "the relay was not shown the names behind the room: " + first.headers().get(HEADER));
            awaitConnected(c, roomOf(three));

            c.hx().chat("HxMateB has left the party.");
            String two = names(c, "HxMateA");
            Request second = awaitAsked(c, relay, roomOf(two), "the room of " + two);
            c.check(two.equals(second.headers().get(HEADER)), "after HxMateB left the relay was shown " + second.headers().get(HEADER));
            awaitConnected(c, roomOf(two));

            List<Request> others = relay.requests().stream().filter(r -> !room(r).startsWith("party:")).toList();
            c.check(others.stream().noneMatch(r -> (r.path() + r.headers()).toLowerCase(Locale.ROOT).contains("hxmate")),
                    "the party's names went out with another request: " + others);
            c.note(others.size() + " requests that are no party room's, none with a name");
        }
    }

    private static void refused(Session c) throws Exception {
        try (FakeWebSocketServer relay = relay(); Settings s = base(c, relay)) {
            String room = roomOf(party(c));
            awaitAsked(c, relay, room, "the party's room");
            awaitConnected(c, room);
            relay.closeAll(4003, "not in this party");
            staysOut(c, relay, room, "close code 4003");

            // The party changed: another room, so another answer is possible.
            c.hx().chat("HxMateB has left the party.");
            room = roomOf(names(c, "HxMateA"));
            awaitAsked(c, relay, room, "the room without HxMateB");
            awaitConnected(c, room);

            // Control: an outage is no answer, so it is tried again.
            relay.dropAll();
            c.check(askedWithin(c, relay, room, 2, 18_000) == 2, "a dropped line was not tried again");
            awaitConnected(c, room);

            partyAnswer = 403;
            c.hx().chat("[VIP] HxMateC joined the party.");
            room = roomOf(names(c, "HxMateA", "HxMateC"));
            awaitAsked(c, relay, room, "the room with HxMateC");
            staysOut(c, relay, room, "a 403");

            partyAnswer = 426;
            c.hx().chat("[VIP] HxMateD joined the party.");
            room = roomOf(names(c, "HxMateA", "HxMateC", "HxMateD"));
            awaitAsked(c, relay, room, "the room with HxMateD");
            staysOut(c, relay, room, "a 426");

            // Control: only a party's no is final. Without a party the main link goes to the lobby room, which says 403. Three
            // more requests: the first try, a retry, and one that may still be the lobby link's.
            // The waits are spread out: up to 15 s before the first retry and 42 s before the second.
            int want = asked(relay, "lobby:").size() + 3;
            c.onClient(mc -> Mod.staticCall(PT, "clearParty"));
            c.check(askedWithin(c, relay, "lobby:", want, 65_000) >= want, "a lobby room's 403 was not tried again");
        }
    }

    private static void nick(Session c) throws Exception {
        try (FakeWebSocketServer relay = relay(); Settings s = base(c, relay)) {
            User own = c.onClient(Minecraft::getUser);
            c.check(own.getName().equals(self(c)), "premise: the account is " + own.getName() + ", the profile " + self(c));
            partyAnswer = 403;
            String names;
            try {
                user(c, new User("HxRealName", UUID.randomUUID(), "x", Optional.empty(), Optional.empty()));
                names = party(c);
                Request r = awaitAsked(c, relay, roomOf(names), "the party's room under a nick");
                c.check(!r.headers().containsKey(HEADER), "names without the account on them went out: " + r.headers().get(HEADER));
                staysOut(c, relay, roomOf(names), "a 403 under a nick");
            } finally {
                user(c, own);
            }
            partyAnswer = 101;
            c.onClient(mc -> Mod.staticCall(RC, "forgetToken"));
            c.check(askedWithin(c, relay, roomOf(names), 2, 5_000) == 2, "an account swap did not ask again");
            c.check(names.equals(asked(relay, roomOf(names)).get(1).headers().get(HEADER)), "the account on the names did not show them");
            awaitConnected(c, roomOf(names));
        }
    }

    private static void user(Session c, User user) {
        c.onClient(mc -> {
            Mod.setField(mc, "user", user);
            return null;
        });
    }

    // ---- real relays -------------------------------------------------------------------------------------------------

    /** Whether this relay checks the names: one that does says 403 to a list the room is not the hash of. */
    private static boolean checksNames(String url) throws Exception {
        try (Peer probe = new Peer(url, "party:" + "0".repeat(32), UUID.randomUUID(), "HxProbe", HEADER, "hxprobe,hxmatea")) {
            return false;
        } catch (ExecutionException e) {
            if (e.getCause() instanceof WebSocketHandshakeException h && h.getResponse().statusCode() == 403) {
                return true;
            }
            throw e;
        }
    }

    /**
     * A stranger who knows the names and a mate whose mod shows none wait in the room, then this mod joins. The mod and the
     * mate hear each other on any relay. One that checks the names closes the stranger before he hears or says a thing, and
     * its one no keeps the mod out; on one that does not he is heard, which shows that the case would notice him.
     */
    private static void live(Session c, String url) throws Exception {
        String me = self(c);
        UUID id = c.onClient(mc -> mc.getUser().getProfileId());
        boolean checks = checksNames(url);
        String room = roomOf(names(c, "HxMateA", "HxMateB"));
        List<String> heard = new CopyOnWriteArrayList<>();
        Object ears = ears(heard);
        try (Settings s = base(c, url, HxSpotifyDocCases.token(id, me)).custom(() -> Mod.staticCall(RC, "addListener", ears),
                     () -> ((List<?>) Mod.field(RC, "extraListeners")).removeIf(l -> l == ears));
             Peer stranger = new Peer(url, room, UUID.randomUUID(), "HxStranger");
             Peer mate = new Peer(url, room, UUID.randomUUID(), "HxMateA")) {
            c.waitUntil("the stranger and the mate are in the room", mc -> stranger.saw("join", "HxMateA"), 200);
            party(c);
            awaitConnected(c, room);
            c.waitUntil("the mate hears the mod join", mc -> mate.saw("join", me), 200);
            c.onClient(mc -> Mod.staticCall(RC, "sendData", DATA, new JsonPrimitive("from the mod")));
            c.waitUntil("the mate reads the mod's data", mc -> mate.got.stream().anyMatch(m -> m.contains("from the mod")), 200);
            if (checks) {
                c.waitUntil("the relay closes the stranger", mc -> stranger.closed == 4003, 200);
            }
            for (Peer peer : List.of(stranger, mate)) {
                peer.ws.sendText("{\"type\":\"data\",\"key\":\"" + DATA + "\",\"value\":\"from " + (peer == mate ? "the mate" : "a stranger") + "\"}", true);
            }
            c.waitUntil("the mod reads the mate's data", mc -> heard.contains("HxMateA"), 200);
            if (checks) {
                c.check(!heard.contains("HxStranger"), "the mod read a stranger's data: " + heard);
                c.check(!stranger.saw("join", me) && stranger.got.stream().noneMatch(m -> m.contains("from the mod")), "the stranger heard the party: " + stranger.got);
            } else {
                c.waitUntil("a relay that ignores the names lets the stranger in (control)", mc -> heard.contains("HxStranger"), 200);
            }
            c.note(url + (checks ? " checks" : " ignores") + " the names: the mod heard " + heard + ", the stranger was closed with " + stranger.closed);

            c.hx().chat("HxMateB has left the party.");
            awaitConnected(c, roomOf(names(c, "HxMateA")));
            if (checks) {
                // The names are right, but the account that signed in is not on them.
                c.onClient(mc -> Mod.staticCall(CALLS, "setTokenForTest", newToken()));
                c.hx().chat("[VIP] HxMateC joined the party.");
                c.waitUntil("the relay's no is final", mc -> "NO_ROOM".equals(String.valueOf(Mod.staticCall(RC, "state"))), 200);
            }
        }
    }

    private static String newToken() {
        try {
            return HxSpotifyDocCases.token(UUID.randomUUID(), "HxSomeoneElse");
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    /** A listener of the mod's relay link that writes down whose {@link #DATA} it got. */
    private static Object ears(List<String> heard) {
        Class<?> type = Mod.cls("relay.RelayListener");
        return Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, args) -> {
            if (method.getName().equals("onData") && DATA.equals(args[1])) {
                heard.add((String) args[0]);
            }
            return null;
        });
    }
}
