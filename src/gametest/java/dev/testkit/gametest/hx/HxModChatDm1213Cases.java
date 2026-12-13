package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import dev.testkit.gametest.hx.HxKit.Settings;
import static dev.testkit.gametest.hx.HxKit.run;
import static dev.testkit.gametest.hx.HxKit.type;

/**
 * Mod Chat without a room setting (modchat-dm-1213, killer560 2026-12-13: "i cannot use mod chat to message someone ...
 * even if they arent in my party but have my mod i should be able to message them", and "not be party or lobby ... just
 * anyone in the lobby always then if i do it in party chat ... itll go to that ... if muted messages that i send do not go
 * to main but instead auto go to our chat"). All three fail on origin 26.3 ecc554db4: no ModChatDm, a /kc msg was a
 * marked room line refused with no party, /kc went to the main room whatever the channel, and no mute redirect.
 */
final class HxModChatDm1213Cases {
    private HxModChatDm1213Cases() { }

    private static final String MC = "modchat.ModChatConfig";
    private static final String DM = "modchat.ModChatDm";
    private static final String CHAN = "modchat.ModChatChannel";

    static void register(Session s) {
        s.test("1213-hx-modchat-dm", HxModChatDm1213Cases::dm);
        s.test("1213-hx-modchat-target", HxModChatDm1213Cases::target);
        s.test("1213-hx-modchat-muted", HxModChatDm1213Cases::muted);
    }

    /** No party, Mod Chat at its defaults: /kc msg goes to the DM socket only, replies, failures and hostile input. */
    private static void dm(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)) {
            c.waitUntil("the DM socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            long mark = LogTap.mark();
            type(c, "/kc msg HxBob hello dm 1213");
            c.waitUntil("the dm packet", mc -> fake.sent.size() >= 1, 40);
            JsonObject p = fake.sent.get(0);
            c.check("dm".equals(str(p, "type")) && "HxBob".equals(str(p, "to")) && "hello dm 1213".equals(str(p, "text")),
                    "/kc msg sent " + p);
            c.check(LogTap.since(mark).stream().noneMatch(l -> l.contains("nothing was sent")),
                    "/kc msg with no party was refused: " + LogTap.since(mark));
            c.check(c.commands().stream().noneMatch(x -> x.startsWith("kc") || x.startsWith("msg")),
                    "a DM reached the server as a command: " + c.commands());

            fake.deliver("{\"type\":\"dm-sent\",\"to\":\"HxBob\",\"text\":\"hello dm 1213\"}");
            fake.deliver("{\"type\":\"dm\",\"from\":\"HxAlice\",\"fromUuid\":\"x\",\"text\":\"hi back §cred\u0007 1213\",\"at\":1}");
            fake.deliver("{\"type\":\"dm\",\"from\":\"bad name!\",\"text\":\"spoof 1213\"}");
            fake.deliver("{\"type\":\"dm-fail\",\"to\":\"HxCarl\",\"reason\":\"offline\"}");
            c.waitUntil("the four DM lines handled", mc -> LogTap.since(mark).stream()
                    .anyMatch(l -> l.contains("HxCarl is not online with Mod Chat on - nothing was sent.")), 60);
            List<String> log = LogTap.since(mark);
            c.check(log.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("To HxBob: hello dm 1213")), "no 'To HxBob' line");
            c.check(log.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("From HxAlice: hi back cred 1213")),
                    "no cleaned 'From HxAlice' line: " + log);
            c.check(log.stream().noneMatch(l -> l.contains("spoof 1213")), "a DM from a bad name was shown");

            type(c, "/kc r reply 1213");
            c.waitUntil("the reply packet", mc -> fake.sent.size() >= 2, 40);
            c.check("HxAlice".equals(str(fake.sent.get(1), "to")) && "reply 1213".equals(str(fake.sent.get(1), "text")),
                    "/kc r went to " + fake.sent.get(1) + ", want HxAlice");

            run(c, () -> Mod.call(Mod.cfg(MC), "setEnabled", false));
            type(c, "/kc msg HxBob off 1213");
            c.ctx().waitTicks(10);
            c.check(fake.sent.size() == 2, "a DM went out with Mod Chat off: " + fake.sent);
            c.note("dm out " + fake.sent + "; lines To/From/offline shown, bad sender dropped, /kc r to the last sender");
            fake.close(c);
        }
    }

    /** /kc reaches the lobby while Hypixel's channel is all chat, only the party while it is party chat (/chat p). */
    private static void target(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        String self = HxKit.self(c);
        FakeRelay main = null;
        FakeRelay tap = null;
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)
                .custom(() -> {
                    Mod.setField("relay.HypixelLocation", "lastLevel", net.minecraft.client.Minecraft.getInstance().level);
                    Mod.setField("relay.HypixelLocation", "serverId", "mini1213MC");
                }, () -> Mod.setField("relay.HypixelLocation", "serverId", null))) {
            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.waitUntil("the lobby room wanted", mc -> FakeRelay.wantedRoom().startsWith("lobby:"), 100);
            main = FakeRelay.install(List.of(self, "HxLob"));
            type(c, "/kc lobby line 1213");
            FakeRelay m0 = main;
            c.waitUntil("the lobby line sent", mc -> chats(m0).contains("lobby line 1213"), 40);

            // Party chat with no party: refused, nothing sent anywhere.
            c.hx().chat("§aYou are now in the §6PARTY§a channel");
            c.ctx().waitTicks(5);
            long mark = LogTap.mark();
            type(c, "/kc solo party 1213");
            c.waitUntil("the red refusal", mc -> LogTap.since(mark).stream().anyMatch(l -> l.contains("nothing was sent")), 40);
            c.check(!chats(main).contains("solo party 1213"), "a party-chat line reached the lobby room with no party");
            main.close();
            main = null;

            // Partied: main socket in the party room, the lobby link beside it.
            c.hx().chat("§eYou have joined §b[MVP§c+§b] HxMate's §eparty!");
            c.waitUntil("the party room wanted", mc -> FakeRelay.wantedRoom().startsWith("party:"), 100);
            main = FakeRelay.install(List.of(self, "HxMate"));
            c.ctx().waitTicks(50);
            c.check(FakeRelay.wantedTapRoom().startsWith("lobby:"), "partied, no lobby link: '" + FakeRelay.wantedTapRoom() + "'");
            tap = FakeRelay.installTap(List.of(self, "HxLob"));
            FakeRelay pm = main;
            FakeRelay lt = tap;
            type(c, "/kc to party 1213");
            c.waitUntil("the party line in the party room", mc -> chats(pm).contains("to party 1213"), 40);
            c.check(!chats(lt).contains("to party 1213"), "a party-chat line reached the lobby room");

            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.ctx().waitTicks(5);
            type(c, "/kc to lobby 1213");
            c.waitUntil("the all-chat line in the lobby room", mc -> chats(lt).contains("to lobby 1213"), 40);
            c.check(!chats(pm).contains("to lobby 1213"), "an all-chat line reached the party room");

            // Received: the party room's line is marked (Party), the lobby's is not.
            long rm = LogTap.mark();
            run(c, () -> Mod.call(Mod.field("relay.RelayClient", "listener"), "onChat", "HxMate", "party in 1213"));
            run(c, () -> Mod.call(Mod.field("relay.RelayClient", "listener"), "onLobbyChat", "HxLob", "lobby in 1213"));
            c.waitUntil("both lines shown", mc -> LogTap.since(rm).stream().anyMatch(l -> l.contains("HxLob: lobby in 1213")), 60);
            List<String> got = LogTap.since(rm);
            c.check(got.stream().anyMatch(l -> l.contains("(Party) HxMate: party in 1213")), "no (Party) mark: " + got);
            c.check(got.stream().noneMatch(l -> l.contains("(Party) HxLob")), "a lobby line was marked (Party)");
            c.check(chatTexts(c).stream().noneMatch(t -> t.contains("1213")), "Mod Chat text reached Hypixel");
            c.note("lobby " + chats(lt) + ", party " + chats(pm));
        } finally {
            if (tap != null) tap.close();
            if (main != null) main.close();
            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
        }
    }

    /** When Muted Send To Mod Chat: Hypixel's mute line sends the refused all-chat line to Mod Chat, later lines too. */
    private static void muted(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        String self = HxKit.self(c);
        FakeRelay main = null;
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)
                .with(MC, "MutedToModChat", true)
                .custom(() -> {
                    Mod.setField("relay.HypixelLocation", "lastLevel", net.minecraft.client.Minecraft.getInstance().level);
                    Mod.setField("relay.HypixelLocation", "serverId", "mini1213MU");
                }, () -> {
                    Mod.setField("relay.HypixelLocation", "serverId", null);
                    Mod.setField(CHAN, "muteUntil", 0L);
                })) {
            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.waitUntil("the lobby room wanted", mc -> FakeRelay.wantedRoom().startsWith("lobby:"), 100);
            main = FakeRelay.install(List.of(self));
            FakeRelay m = main;
            type(c, "before mute 1213");
            c.waitUntil("the unmuted line at Hypixel", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("before mute 1213")), 40);
            // A party mute is not his mute.
            c.hx().chat("§cThis party is currently muted.");
            type(c, "party muted 1213");
            c.waitUntil("a line at Hypixel during a party mute", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("party muted 1213")), 40);

            type(c, "bounced 1213");
            c.waitUntil("the bounced line at Hypixel", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("bounced 1213")), 40);
            c.hx().chat("§c§m-----------------------------------------------------");
            c.hx().chat("§cYou are currently muted for Inappropriate Language.");
            c.hx().chat("§7Your mute will expire in §c6d 23h 59m 59s");
            c.waitUntil("the bounced line sent to Mod Chat", mc -> chats(m).contains("bounced 1213"), 40);
            type(c, "while muted 1213");
            c.waitUntil("the muted line sent to Mod Chat", mc -> chats(m).contains("while muted 1213"), 40);
            c.check(chatTexts(c).stream().noneMatch(t -> t.contains("while muted 1213")), "a line reached Hypixel while muted");
            long left = c.onClient(mc -> (Long) Mod.field(CHAN, "muteUntil")) - System.currentTimeMillis();
            c.check(left > 6 * 86_400_000L && left < 7 * 86_400_000L, "mute end not read from the expiry line: " + left + " ms");

            // Party chat and commands still go to Hypixel while muted.
            c.hx().chat("§aYou are now in the §6PARTY§a channel");
            c.ctx().waitTicks(5);
            type(c, "party while muted 1213");
            c.waitUntil("party chat at Hypixel", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("party while muted 1213")), 40);
            c.hx().chat("§aYou are now in the §6ALL§a channel");

            // Switch off: all chat goes to Hypixel again.
            run(c, () -> Mod.call(Mod.cfg(MC), "setMutedToModChat", false));
            type(c, "switch off 1213");
            c.waitUntil("the line at Hypixel with the switch off", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("switch off 1213")), 40);
            // Mute over: back to Hypixel with the switch on too.
            run(c, () -> {
                Mod.call(Mod.cfg(MC), "setMutedToModChat", true);
                Mod.setField(CHAN, "muteUntil", System.currentTimeMillis() - 1);
            });
            type(c, "mute over 1213");
            c.waitUntil("the line at Hypixel after the mute", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("mute over 1213")), 40);
            c.check(!chats(m).contains("mute over 1213") && !chats(m).contains("before mute 1213"),
                    "an unmuted line also went to Mod Chat: " + chats(m));
            c.note("Mod Chat got " + chats(m));
        } finally {
            if (main != null) main.close();
        }
    }

    private static List<String> chats(FakeRelay f) {
        List<String> out = new ArrayList<>();
        for (JsonObject p : f.sent()) {
            if ("chat".equals(str(p, "type"))) out.add(str(p, "message"));
        }
        return out;
    }

    private static List<String> chatTexts(Session c) {
        List<String> out = new ArrayList<>();
        for (JsonObject e : c.events("chat")) {
            out.add(e.has("text") ? e.get("text").getAsString() : "");
        }
        return out;
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : "";
    }

    /** A fake of ModChatDm's /dm socket: records what the mod sends, feeds relay replies into ModChatDm.onMessage. */
    static final class FakeDm implements WebSocket {
        final List<JsonObject> sent = new CopyOnWriteArrayList<>();

        static FakeDm install(Session c) {
            FakeDm f = new FakeDm();
            run(c, () -> {
                Mod.setField(DM, "generation", ((Integer) Mod.field(DM, "generation")) + 1);
                Mod.setField(DM, "connecting", false);
                Mod.setField(DM, "account", String.valueOf(net.minecraft.client.Minecraft.getInstance().getUser().getProfileId()));
                Mod.setField(DM, "socket", f);
            });
            return f;
        }

        void deliver(String json) throws Exception {
            CompletableFuture.runAsync(() -> Mod.staticCall(DM, "onMessage", json)).get(10, TimeUnit.SECONDS);
        }

        void close(Session c) {
            run(c, () -> Mod.setField(DM, "socket", null));
        }

        @Override
        public CompletableFuture<WebSocket> sendText(CharSequence data, boolean last) {
            sent.add(JsonParser.parseString(data.toString()).getAsJsonObject());
            return CompletableFuture.completedFuture(this);
        }

        @Override
        public CompletableFuture<WebSocket> sendBinary(ByteBuffer data, boolean last) { return CompletableFuture.completedFuture(this); }

        @Override
        public CompletableFuture<WebSocket> sendPing(ByteBuffer message) { return CompletableFuture.completedFuture(this); }

        @Override
        public CompletableFuture<WebSocket> sendPong(ByteBuffer message) { return CompletableFuture.completedFuture(this); }

        @Override
        public CompletableFuture<WebSocket> sendClose(int statusCode, String reason) { return CompletableFuture.completedFuture(this); }

        @Override
        public void request(long n) { }

        @Override
        public String getSubprotocol() { return ""; }

        @Override
        public boolean isOutputClosed() { return false; }

        @Override
        public boolean isInputClosed() { return false; }

        @Override
        public void abort() { }
    }
}
