package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

import dev.testkit.gametest.hx.HxKit.Settings;
import static dev.testkit.gametest.hx.HxKit.run;
import static dev.testkit.gametest.hx.HxKit.type;

/**
 * Mod Chat as one channel for every mod user (modchat-dm-1213, modchat-kc-1213): /kc global, /kc msg and /kc r, the muted
 * redirect, a party left inside its dungeon dropping the party room, and Party Commands refusing non-members on it.
 */
final class HxModChatDm1213Cases {
    private HxModChatDm1213Cases() { }

    private static final String MC = "modchat.ModChatConfig";
    private static final String DM = "modchat.ModChatDm";
    private static final String CHAN = "modchat.ModChatChannel";
    private static final String PCC = "partycommands.PartyCommandsConfig";

    static void register(Session s) {
        s.test("1213-hx-modchat-dm", HxModChatDm1213Cases::dm);
        s.test("1213-hx-modchat-global", HxModChatDm1213Cases::global);
        s.test("1213-hx-modchat-leftparty", HxModChatDm1213Cases::leftParty);
        s.test("1213-hx-modchat-stranger-cmd", HxModChatDm1213Cases::strangerCommand);
        s.test("1213-hx-modchat-muted", HxModChatDm1213Cases::muted);
        s.test("1228-hx-modchat-ignore", HxModChatDm1213Cases::ignore);
        s.test("1228-hx-modchat-hidden", HxModChatDm1213Cases::hidden);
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

    /** /kc goes to every mod user whatever Hypixel's channel or party; bare /kc and /chat k switch nothing. */
    private static void global(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        c.hx().stub(null, "chat");
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)) {
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            type(c, "/kc solo 1213");
            c.waitUntil("the line with no party", mc -> fake.chats().contains("solo 1213"), 40);
            c.hx().chat("§aYou are now in the §6PARTY§a channel");
            c.hx().chat("§eYou have joined §b[MVP§c+§b] HxMate's §eparty!");
            c.ctx().waitTicks(45);
            type(c, "/kc partied 1213");
            c.waitUntil("the line partied and in party chat", mc -> fake.chats().contains("partied 1213"), 40);

            long mark = LogTap.mark();
            type(c, "/kc");
            c.waitUntil("the usage line", mc -> LogTap.since(mark).stream()
                    .anyMatch(l -> l.contains("/kc msg <name> <message>")), 40);
            type(c, "after bare 1213");
            c.waitUntil("plain chat at Hypixel after bare /kc", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("after bare 1213")), 40);
            type(c, "/chat k");
            c.waitUntil("/chat k left to Hypixel", mc -> c.commands().contains("chat k"), 60);
            type(c, "after k 1213");
            c.waitUntil("plain chat at Hypixel after /chat k", mc -> chatTexts(c).stream().anyMatch(t -> t.contains("after k 1213")), 40);
            c.check(fake.chats().size() == 2, "Mod Chat got lines it should not have: " + fake.chats());
            c.check(chatTexts(c).stream().noneMatch(t -> t.contains("solo 1213") || t.contains("partied 1213")),
                    "a /kc line reached Hypixel: " + chatTexts(c));

            long rm = LogTap.mark();
            fake.chat("HxFar", "from far \u00a7c1213");
            fake.chat("bad name!", "spoof global 1213");
            fake.deliver("{\"type\":\"chat-fail\",\"reason\":\"slow\"}");
            fake.deliver("{\"type\":\"chat-fail\",\"reason\":\"slow\"}");
            c.ctx().waitTicks(10);
            List<String> got = LogTap.since(rm);
            c.check(got.stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("HxFar: from far c1213")), "no line from HxFar: " + got);
            c.check(got.stream().noneMatch(l -> l.contains("spoof global")), "a line from a bad name was shown");
            c.check(got.stream().filter(l -> l.contains("[CHAT]") && l.contains("Slow down")).count() == 1, "want one slow line: " + got);

            run(c, () -> Mod.call(Mod.cfg(MC), "setEnabled", false));
            type(c, "/kc off global 1213");
            c.ctx().waitTicks(10);
            c.check(fake.chats().size() == 2, "a line went out with Mod Chat off: " + fake.chats());
            c.note("global chat " + fake.chats() + "; bare /kc and /chat k switch nothing");
            fake.close(c);
        } finally {
            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
        }
    }

    /** Leaving a party inside its dungeon: the tab still lists the old members, which must not bring the party back. */
    private static void leftParty(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        String self = HxKit.self(c);
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true)) {
            String joined = "§eYou have joined §b[MVP§c+§b] HxMateA's §eparty!";
            c.hx().chat(joined);
            HxKit.dungeon(c);
            c.waitUntil("the party room wanted", mc -> FakeRelay.wantedRoom().startsWith("party:"), 100);
            for (String gone : new String[]{"§eYou left the party.",
                    "§eThe party was transferred to §b[MVP§c+§b] HxMateA §ebecause §b[MVP§c+§b] " + self + " §eleft"}) {
                c.hx().chat(gone);
                c.ctx().waitTicks(60); // past the tab re-read and the room check (every 40 ticks)
                c.check(!c.onClient(mc -> (Boolean) Mod.staticCall("leapmenu.PartyTracker", "inParty")),
                        "still in a party after '" + gone + "'");
                String room = c.onClient(mc -> FakeRelay.wantedRoom());
                c.check(!room.startsWith("party:"), "the party room is still wanted after '" + gone + "': " + room);
                c.hx().chat(joined);
                c.waitUntil("the party room again after rejoining", mc -> FakeRelay.wantedRoom().startsWith("party:"), 100);
            }
            c.note("left and transfer+leave both drop the party and its room inside the dungeon; a join brings it back");
        } finally {
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
            HxKit.hub(c);
        }
    }

    /** Party Commands on Mod Chat: the channel is worldwide, so only the current party may run anything. */
    private static void strangerCommand(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        Object cfg = c.onClient(mc -> Mod.cfg(PCC));
        Object modChat = c.onClient(mc -> Mod.enumValue(PCC + "$Channel", "MOD_CHAT"));
        Object coords = c.onClient(mc -> Mod.enumValue(PCC + "$Command", "COORDS"));
        Object warp = c.onClient(mc -> Mod.enumValue(PCC + "$Command", "WARP"));
        boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", modChat));
        boolean wasCoords = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", coords));
        boolean wasWarp = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", warp));
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(PCC, "Enabled", true)
                .with(MC, "Enabled", true).with(MC, "LogToChat", true)) {
            run(c, () -> {
                Mod.call(cfg, "setChannelOn", modChat, true);
                Mod.call(cfg, "setOn", coords, true);
                Mod.call(cfg, "setOn", warp, true);
                Mod.setField("leapmenu.PartyTracker", "leader", null);
            });
            HxKit.dungeon(c);
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            long head = c.hx().head();
            long mark = LogTap.mark();
            fake.chat("HxStranger", "!warp");
            fake.chat("HxStranger", "!coords");
            c.ctx().waitTicks(40);
            c.check(c.hx().commands(head).stream().noneMatch(x -> x.startsWith("p warp") || x.startsWith("pc ")),
                    "a stranger's Mod Chat command ran: " + c.hx().commands(head));
            c.check(fake.sent.isEmpty(), "a stranger's Mod Chat command was answered: " + fake.sent);
            c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("HxStranger") && l.contains("not in your party")),
                    "the stranger's command was not refused");
            fake.chat("HxMateA", "!coords");
            c.waitUntil("the party member's !coords answered into Mod Chat", mc -> !fake.chats().isEmpty(), 60);
            fake.chat("HxMateA", "!warp");
            c.waitUntil("the party member's !warp", mc -> c.hx().commands(head).contains("p warp"), 60);
            c.hx().chat("§eYou left the party.");
            c.ctx().waitTicks(60);
            long after = c.hx().head();
            fake.chat("HxMateA", "!warp");
            c.ctx().waitTicks(40);
            c.check(!c.hx().commands(after).contains("p warp"), "an ex-member's !warp ran after leaving the party");
            c.note("stranger and ex-member refused; party member answered " + fake.chats() + " and warped");
            fake.close(c);
        } finally {
            run(c, () -> {
                Mod.call(cfg, "setChannelOn", modChat, wasCh);
                Mod.call(cfg, "setOn", coords, wasCoords);
                Mod.call(cfg, "setOn", warp, wasWarp);
            });
            c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "clearParty"));
            HxKit.hub(c);
        }
    }

    /** When Muted Send To Mod Chat: Hypixel's mute line sends the refused all-chat line to Mod Chat, later lines too. */
    private static void muted(Session c) throws Exception {
        HxSpotifyDocCases.noParty(c);
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)
                .with(MC, "MutedToModChat", true)
                .custom(() -> { }, () -> Mod.setField(CHAN, "muteUntil", 0L))) {
            c.hx().chat("§aYou are now in the §6ALL§a channel");
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm m = FakeDm.install(c);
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
            c.waitUntil("the bounced line sent to Mod Chat", mc -> m.chats().contains("bounced 1213"), 40);
            type(c, "while muted 1213");
            c.waitUntil("the muted line sent to Mod Chat", mc -> m.chats().contains("while muted 1213"), 40);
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
            c.check(!m.chats().contains("mute over 1213") && !m.chats().contains("before mute 1213"),
                    "an unmuted line also went to Mod Chat: " + m.chats());
            c.note("Mod Chat got " + m.chats());
            m.close(c);
        }
    }

    private static boolean shown(long mark, String text) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains(text));
    }

    /** /kc ignore hides a player's lines and private messages, survives a restart of the list, and is no word stolen from a message. */
    private static void ignore(Session c) throws Exception {
        String ign = "modchat.ModChatIgnore";
        java.nio.file.Path file = c.onClient(mc -> (java.nio.file.Path) Mod.staticCall(ign, "path"));
        byte[] his = java.nio.file.Files.exists(file) ? java.nio.file.Files.readAllBytes(file) : null;
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)) {
            java.nio.file.Files.deleteIfExists(file);
            run(c, () -> Mod.setField(ign, "names", null));
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            long mark = LogTap.mark();
            fake.chat("HxNoisy", "before 1228");
            c.waitUntil("a line before ignoring", mc -> shown(mark, "HxNoisy: before 1228"), 40);
            type(c, "/kc ignore HxNoisy");
            c.waitUntil("ignored", mc -> shown(mark, "HxNoisy is ignored in Mod Chat"), 40);
            c.check(java.nio.file.Files.readString(file).contains("HxNoisy"), "the ignored player is not in " + file);
            run(c, () -> Mod.setField(ign, "names", null)); // as after a restart: read from the file again
            fake.chat("HXNOISY", "hidden 1228");
            fake.deliver("{\"type\":\"dm\",\"from\":\"HxNoisy\",\"text\":\"hidden dm 1228\"}");
            fake.chat("HxCalm", "others 1228");
            c.waitUntil("another player's line", mc -> shown(mark, "HxCalm: others 1228"), 40);
            c.check(!shown(mark, "hidden 1228") && !shown(mark, "hidden dm 1228"), "an ignored player was shown");
            type(c, "/kc ignore");
            c.waitUntil("the list", mc -> shown(mark, "You ignore: HxNoisy."), 40);
            type(c, "/kc ignore " + HxKit.self(c));
            c.waitUntil("not yourself", mc -> shown(mark, "You cannot ignore yourself."), 40);
            type(c, "/kc ignore him he is new 1228");
            c.waitUntil("a message that starts with the word", mc -> fake.chats().contains("ignore him he is new 1228"), 40);
            type(c, "/kc unignore hxnoisy");
            c.waitUntil("unignored", mc -> shown(mark, "is no longer ignored."), 40);
            fake.chat("HxNoisy", "back 1228");
            c.waitUntil("their line again", mc -> shown(mark, "HxNoisy: back 1228"), 40);
            c.check(fake.chats().size() == 1, "a command went out as a message: " + fake.chats());
            c.note("ignored over a re-read of the list, any case, chat and private; unignore brings the lines back");
            fake.close(c);
        } finally {
            if (his == null) java.nio.file.Files.deleteIfExists(file);
            else java.nio.file.Files.write(file, his);
            run(c, () -> Mod.setField(ign, "names", null));
        }
    }

    /** Lines with a listed word are not shown, honest ones that contain its letters are; the answer "muted" has its own text. */
    private static void hidden(Session c) throws Exception {
        try (Settings s = HxSpotifyDocCases.noData(new Settings(c)).with(MC, "Enabled", true).with(MC, "LogToChat", true)) {
            c.waitUntil("the Mod Chat socket wanted", mc -> (Boolean) Mod.field(DM, "wanted"), 100);
            FakeDm fake = FakeDm.install(c);
            long mark = LogTap.mark();
            String[] bad = {"you cracker 12281", "CR4CKERS!! 12282", "c r a c k e r 12283", "craaacker, 12284"};
            String[] good = {"greetings from Pakistan 12291", "a spicy, suspicious raccoon 12292", "shenanigans in Niger and Nigeria 12293",
                    "firecrackers in a cocoon 12294", "the con of S+ is F 7 4 5 12295", "chinchilla 12296"};
            for (String b : bad) fake.chat("HxTalker", b);
            for (String g : good) fake.chat("HxTalker", g);
            c.waitUntil("every honest line", mc -> java.util.Arrays.stream(good).allMatch(g -> shown(mark, g)), 60);
            for (String b : bad) c.check(!shown(mark, b), "shown: " + b);
            fake.chat(HxKit.self(c), bad[0]);
            c.waitUntil("you are told about your own", mc -> shown(mark, "That line has a word Mod Chat hides"), 40);
            run(c, () -> Mod.setField(DM, "slowSaidMs", 0L));
            fake.deliver("{\"type\":\"chat-fail\",\"reason\":\"muted\"}");
            c.waitUntil("the muted line", mc -> shown(mark, "Staff muted you in Mod Chat."), 40);
            c.check(!shown(mark, "Slow down"), "a mute reads as a rate limit");
            c.note(bad.length + " hidden, " + good.length + " honest shown");
            fake.close(c);
        }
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
}
