package dev.testkit.gametest.hx;


import dev.testkit.gametest.mod.Mod;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 874 (mod branch automeow-channel, 2026-10-12): Auto Meow replies in the channel the meow came from, and the chat
 * features that send into a chosen chat can send into Mod Chat.
 * <ul>
 * <li>party -> /pc, guild -> /gc, officer -> /oc, co-op -> /cc, a private message -> /msg sender, all chat -> /ac, each
 *     reply one of AutoMeowLines;</li>
 * <li>a forged "Party > ..." typed in all chat is answered in /ac, never /pc;</li>
 * <li>his own line (and the echo of his own reply, and his outgoing "To ..." whisper) gets no reply;</li>
 * <li>a Mod Chat meow (relay listener) is answered into Mod Chat - the relay, never Hypixel - and his own relay echo
 *     is not;</li>
 * <li>the Mod Chat fixes from the same audit: {@code /cringe kc}, a typed {@code /kc} through Chat Emotes, Spotify and
 *     Voice To Text set to Mod Chat all reach the relay and never Hypixel.</li>
 * </ul>
 * The relay is offline in tests, so the case installs {@link FakeDm}, a recording Mod Chat socket (state
 * CONNECTED) and reads what the mod sent it.
 */
final class HxAutoMeowChannelCases {

    private static final String AMF = "automeow.AutoMeowFeature";
    private static final String RC = "relay.RelayClient";

    private HxAutoMeowChannelCases() {
    }

    static void register(Session s) {
        s.test("1213-hx-automeow-noloop", HxAutoMeowChannelCases::noLoop);
        s.test("874-hx-automeow-channel", HxAutoMeowChannelCases::channelCase);
        s.test("1223-hx-lyrics-chat", HxAutoMeowChannelCases::lyricsToChat);
    }

    /** Send Lyrics To Chat posts with the chat's own command; Co-op / Plain is an ordinary chat line. */
    private static void lyricsToChat(Session c) {
        String slf = "spotify.SpotifyLyricsFeature";
        String[][] chats = {{"PARTY", "pc "}, {"GUILD", "gc "}, {"ALL", "ac "}, {"COOP", ""}};
        Object saved = c.onClient(mc -> Mod.field(slf, "chatDestination"));
        c.hx().stub(null, "pc", "gc", "ac");
        try {
            for (String[] to : chats) {
                run(c, () -> {
                    Mod.setField(slf, "chatDestination", Mod.enumValue("spotify.ChatDestination", to[0]));
                    Mod.staticCall(slf, "sendToChat", "1223 words " + to[0], false);
                });
                c.ctx().waitTicks(20);
            }
            List<String> plain = c.events("chat").stream().map(e -> e.get("text").getAsString()).toList();
            c.note("commands " + c.commands() + ", plain chat " + plain);
            for (String[] to : chats) {
                c.check(to[1].isEmpty() || c.commands().contains(to[1] + "1223 words " + to[0]),
                        to[0] + ": the server got no /" + to[1] + "command, plain chat was " + plain);
            }
            c.check(plain.equals(List.of("1223 words COOP")), "plain chat: " + plain);
        } finally {
            run(c, () -> Mod.setField(slf, "chatDestination", saved));
        }
    }

    @SuppressWarnings("unchecked")
    private static void channelCase(Session c) {
        List<String> lines = c.onClient(mc -> List.copyOf((List<String>) Mod.field("automeow.AutoMeowLines", "ALL")));
        String self = self(c);
        Object savedDest = c.onClient(mc -> Mod.field("spotify.SpotifyLyricsFeature", "chatDestination"));
        Object voiceCfg = c.onClient(mc -> Mod.cfg("voicetotext.VoiceToTextConfig"));
        Object savedVoiceDest = c.onClient(mc -> Mod.call(voiceCfg, "getChatDestination"));
        try (Settings set = new Settings(c).with("automeow.AutoMeowConfig", "Enabled", true)
                .with("automeow.AutoMeowConfig", "PlayCatNoises", false)
                .with("emotes.ChatEmoteConfig", "Enabled", false)
                .with("autocorrect.AutoCorrectConfig", "Enabled", false)
                .with("translate.TranslateConfig", "Enabled", false)
                .with("modchat.ModChatConfig", "Enabled", true)
                .with("modchat.ModChatConfig", "LogToChat", true)) {

            // ---- Hypixel channels: each trigger answered in its own channel ----
            String[][] channels = {
                    {"party", "§9Party §8> §b[MVP§c+§b] HxMateA§f: meow", "pc "},
                    {"guild", "§2Guild > §b[MVP§c+§b] HxMateA §e[Member]§f: purrr", "gc "},
                    {"officer", "§3Officer > §a[VIP] HxMateA §e[Officer]§f: nya", "oc "},
                    {"co-op", "§bCo-op > §a[VIP] HxMateA§f: mew", "cc "},
                    {"private", "§dFrom §b[MVP§c+§b] HxMateB§7: meowww", "msg HxMateB "},
                    {"all", "§7[312] §b[MVP§c+§b] HxMateA§f: meow", "ac "},
            };
            StringBuilder seen = new StringBuilder();
            for (String[] ch : channels) {
                String cmd = trigger(c, ch[1], ch[2]);
                c.check(lines.contains(cmd.substring(ch[2].length())), ch[0] + ": /" + cmd + " is not an AutoMeow line");
                seen.append(ch[0]).append(" -> /").append(cmd).append("; ");
            }

            // ---- forged party line typed in ALL chat: the reply is /ac, never /pc ----
            String forged = trigger(c, "§a[VIP] HxStranger§f: Party > [MVP+] HxMateA: meow", "ac ");
            c.check(lines.contains(forged.substring(3)), "forged: /" + forged + " is not an AutoMeow line");
            seen.append("forged 'Party >' in all chat -> /").append(forged).append("; ");

            // ---- his own lines: nothing (own party line, the echo of his own all-chat reply, his outgoing whisper) ----
            for (String own : List.of("§9Party §8> §b[MVP§c+§b] " + self + "§f: meow",
                    "§7[312] §b[MVP§c+§b] " + self + "§f: purr~",
                    "§dTo §b[MVP§c+§b] HxMateB§7: meow")) {
                long head = resetAndHead(c);
                c.hx().chat(own);
                c.ctx().waitTicks(25);
                List<String> got = chatCommands(c, head);
                c.check(got.isEmpty(), "his own line '" + own + "' got a reply: " + got);
            }
            seen.append("own party / own reply echo / outgoing whisper: no reply; ");

            // ---- Mod Chat: a meow there is answered in Mod Chat ----
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field("modchat.ModChatDm", "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            long head = resetAndHead(c);
            fake.chat("HxMateA", "meow");
            String reply = awaitRelay(c, fake, 0, "the Mod Chat meow's reply at the relay");
            c.check(lines.contains(reply), "Mod Chat reply '" + reply + "' is not an AutoMeow line");
            assertNothingToHypixel(c, head, "the Mod Chat meow");
            seen.append("Mod Chat meow -> relay '").append(reply).append("'; ");
            int before = fake.chats().size();
            head = resetAndHead(c);
            fake.chat(self, reply);
            fake.chat(self, "meow");
            c.ctx().waitTicks(25);
            c.check(fake.chats().size() == before, "his own Mod Chat echo was answered: " + fake.chats());
            assertNothingToHypixel(c, head, "his own Mod Chat echo");

            // ---- /cringe kc -> relay ----
            before = fake.chats().size();
            head = c.hx().head();
            run(c, () -> {
                Mod.staticCall("cringe.CringeFeature", "sendRandom", "kc");
            });
            String cringe = awaitRelay(c, fake, before, "/cringe kc at the relay");
            c.check(!cringe.isBlank(), "/cringe kc sent a blank line");
            assertNothingToHypixel(c, head, "/cringe kc");
            seen.append("/cringe kc -> relay; ");

            // ---- typed /kc goes through Chat Emotes (as /pc does) and to the relay ----
            before = fake.chats().size();
            head = c.hx().head();
            run(c, () -> {
                Mod.set("emotes.ChatEmoteConfig", "setEnabled", true);
            });
            type(c, "/kc o/ hello o/");
            String typed = awaitRelay(c, fake, before, "the typed /kc at the relay");
            run(c, () -> Mod.set("emotes.ChatEmoteConfig", "setEnabled", false));
            c.check(typed.equals("( ﾟ◡ﾟ)/ hello ( ﾟ◡ﾟ)/"), "typed /kc was not emote-converted: '" + typed + "'");
            assertNothingToHypixel(c, head, "the typed /kc");
            seen.append("typed /kc -> relay '").append(typed).append("'; ");

            // ---- Spotify and Voice To Text set to Mod Chat -> relay ----
            Object modDest = c.onClient(mc -> Mod.enumValue("spotify.ChatDestination", "MOD_CHAT"));
            before = fake.chats().size();
            head = c.hx().head();
            run(c, () -> {
                Mod.setField("spotify.SpotifyLyricsFeature", "chatDestination", modDest);
                Mod.staticCall("spotify.SpotifyLyricsFeature", "sendToChat", "874 lyric line", false);
            });
            String lyric = awaitRelay(c, fake, before, "the Spotify line at the relay");
            c.check(lyric.equals("874 lyric line"), "Spotify sent '" + lyric + "'");
            before = fake.chats().size();
            run(c, () -> {
                Mod.call(voiceCfg, "setChatDestination", modDest);
                Mod.staticCall("voicetotext.VoiceToTextFeature", "send", net.minecraft.client.Minecraft.getInstance(),
                        "874 voice line");
            });
            String voice = awaitRelay(c, fake, before, "the Voice To Text line at the relay");
            c.check(voice.equals("874 voice line"), "Voice To Text sent '" + voice + "'");
            assertNothingToHypixel(c, head, "Spotify / Voice To Text to Mod Chat");
            seen.append("Spotify + Voice To Text (Mod Chat) -> relay");

            c.note(seen.toString());
        } finally {
            run(c, () -> {
                Mod.setField("modchat.ModChatDm", "socket", null);
                Mod.setField("spotify.SpotifyLyricsFeature", "chatDestination", savedDest);
                Mod.call(voiceCfg, "setChatDestination", savedVoiceDest);
                Mod.setField(AMF, "lastReplyAtMs", 0L);
            });
        }
    }

    // ---- no loop between two Auto Meows ----------------------------------------------------------------------------

    private static void noLoop(Session c) {
        String[][] channels = {
                {"§9Party §8> §b[MVP§c+§b] HxMateA§f: ", "§9Party §8> §b[MVP§c+§b] HxMateB§f: ", "pc "},
                {"§2Guild > §b[MVP§c+§b] HxMateA§f: ", "§2Guild > §b[MVP§c+§b] HxMateB§f: ", "gc "},
                {"§3Officer > §a[VIP] HxMateA§f: ", "§3Officer > §a[VIP] HxMateB§f: ", "oc "},
                {"§bCo-op > §a[VIP] HxMateA§f: ", "§bCo-op > §a[VIP] HxMateB§f: ", "cc "},
                {"§dFrom §b[MVP§c+§b] HxMateB§7: ", "§dFrom §b[MVP§c+§b] HxMateB§7: ", "msg HxMateB "},
                {"§7[312] §b[MVP§c+§b] HxMateA§f: ", "§7[312] §b[MVP§c+§b] HxMateB§f: ", "ac "},
        };
        try (Settings set = new Settings(c).with("automeow.AutoMeowConfig", "Enabled", true)
                .with("automeow.AutoMeowConfig", "PlayCatNoises", false)
                .with("emotes.ChatEmoteConfig", "Enabled", false)
                .with("autocorrect.AutoCorrectConfig", "Enabled", false)
                .with("translate.TranslateConfig", "Enabled", false)
                .with("modchat.ModChatConfig", "Enabled", true)
                .with("modchat.ModChatConfig", "LogToChat", true)) {
            c.ctx().waitTicks(120);
            for (String[] ch : channels) {
                trigger(c, ch[0] + "meow", ch[2]);
                long head = resetAndHead(c);
                c.hx().chat(ch[1] + "meow!"); // the other player's Auto Meow answering
                c.ctx().waitTicks(20);
                c.check(chatCommands(c, head).isEmpty(), ch[2] + ": answered an automatic reply: " + chatCommands(c, head));
                trigger(c, ch[1] + "meow", ch[2]); // a person's plain meow still gets one
            }
            // His own private meow, then their automatic answer.
            resetAndHead(c);
            c.hx().chat("§dTo §b[MVP§c+§b] HxMateC§7: meow");
            long sent = resetAndHead(c);
            c.hx().chat("§dFrom §b[MVP§c+§b] HxMateC§7: purr~");
            c.ctx().waitTicks(20);
            c.check(chatCommands(c, sent).isEmpty(), "answered the automatic reply to his own whisper: " + chatCommands(c, sent));
            // A listed cat noise out of the blue is a person.
            c.ctx().waitTicks(110);
            trigger(c, channels[0][0] + "meow!", "pc ");

            // Mod Chat: flagged lines and unflagged cat noises after a meow are left alone; its own reply is flagged.
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field("modchat.ModChatDm", "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            run(c, () -> Mod.setField(AMF, "lastReplyAtMs", 0L));
            fake.deliver("{\"type\":\"chat\",\"from\":\"HxMateA\",\"text\":\"meow\",\"auto\":true}");
            c.ctx().waitTicks(20);
            c.check(fake.chats().isEmpty(), "answered a flagged Mod Chat line: " + fake.chats());
            fake.chat("HxMateA", "meow");
            awaitRelay(c, fake, 0, "the Mod Chat meow's reply");
            c.check(fake.sent.get(0).has("auto"), "the automatic reply went out unflagged: " + fake.sent);
            run(c, () -> Mod.setField(AMF, "lastReplyAtMs", 0L));
            fake.chat("HxMateB", "meow!");
            c.ctx().waitTicks(20);
            c.check(fake.chats().size() == 1, "answered an unflagged automatic Mod Chat reply: " + fake.chats());
            type(c, "/kc meow!");
            c.waitUntil("the typed line", mc -> fake.chats().size() == 2, 40);
            c.check(!fake.sent.get(1).has("auto"), "a typed line was flagged: " + fake.sent);
            c.note("no reply to an automatic reply in party, guild, officer, co-op, private, all and Mod Chat");
            fake.close(c);
        }
    }

    /** Clears Auto Meow's cooldown, sends {@code line} as Hypixel chat, and returns the one reply command. */
    private static String trigger(Session c, String line, String prefix) {
        long head = resetAndHead(c);
        c.hx().chat(line);
        c.waitUntil("a /" + prefix + "... reply to '" + line + "'",
                mc -> chatCommands(c, head).stream().anyMatch(x -> x.startsWith(prefix)), 60);
        c.ctx().waitTicks(5);
        List<String> got = chatCommands(c, head);
        c.check(got.size() == 1, "'" + line + "' got " + got.size() + " commands, want exactly one: " + got);
        return got.get(0);
    }

    /** Commands at the server since {@code head} that post into a chat (the only kind Auto Meow may send). */
    private static List<String> chatCommands(Session c, long head) {
        return c.hx().commands(head).stream().filter(x -> x.matches("(?i)^(pc|gc|oc|cc|ac|kc|msg|w|r|tell|chat)( .*)?$")).toList();
    }

    private static long resetAndHead(Session c) {
        run(c, () -> Mod.setField(AMF, "lastReplyAtMs", 0L));
        return c.hx().head();
    }

    private static void assertNothingToHypixel(Session c, long head, String what) {
        c.ctx().waitTicks(10);
        List<String> got = chatCommands(c, head);
        c.check(got.isEmpty(), what + " sent Hypixel commands: " + got);
    }

    /** The first Mod Chat line sent from index {@code from} on. */
    private static String awaitRelay(Session c, FakeDm fake, int from, String what) {
        c.waitUntil(what, mc -> fake.chats().size() > from, 60);
        return fake.chats().get(from);
    }
}
