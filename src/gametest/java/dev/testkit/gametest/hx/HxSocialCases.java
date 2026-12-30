package dev.testkit.gametest.hx;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Chat commands, party commands, typed-chat features, social and name features: 120-134. The server side of most of
 * these is a COMMAND the client sends ({@code cmd} events, see {@link Session#commands()}), and Hypixel's answers come
 * from WP2's responders ({@code surface.respond}). Sources: killer560s-mod f40ec89.
 */
final class HxSocialCases {

    private HxSocialCases() {
    }

    static void register(Session s) {
        chatCommands(s);
        partyCommands(s);
        partyList(s);
        autoAcceptInvites(s);
        autoAcceptWho(s);
        guildList(s);
        guildApi(s);
        commandShortcuts(s);
        commandKeybinds(s);
        autoJoinSkyblock(s);
        autoJoinOnce(s);
        autoCorrect(s);
        autoCorrectSwap(s);
        emotes(s);
        cringe(s);
        autoMeow(s);
        leapMessage(s);
        players(s);
        friendsList(s);
        nameChanger(s);
        lagDisplay(s);
    }

    // ---- 120 chatcommands ---------------------------------------------------------------------------------------

    private static void chatCommands(Session s) {
        // 1111-pc-discord: exactly !discord, !dc, !killer and !k560 answer, each with the invite link and nothing else.
        s.test("1111-pc-discord-triggers", c -> {
            for (String w : new String[] {"discord", "dc", "killer", "k560"}) {
                Object cmd = c.onClient(mc -> Mod.staticCall("partycommands.PartyCommandsFeature", "commandFor", w));
                c.check(cmd != null && cmd.toString().equals("DISCORD"), "!" + w + " -> " + cmd);
            }
            for (String w : new String[] {"odin", "od", "killer560"}) {
                Object cmd = c.onClient(mc -> Mod.staticCall("partycommands.PartyCommandsFeature", "commandFor", w));
                c.check(cmd == null, "!" + w + " -> " + cmd);
            }
            Object discord = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Command", "DISCORD"));
            String reply = (String) c.onClient(mc -> Mod.staticCall("partycommands.InfoReplies", "reply", discord));
            c.check("discord.gg/hkQMF5fE84".equals(reply), "Discord reply: " + reply);
            c.note("4 triggers -> DISCORD; reply: " + reply);
        });
        // bangdiscord-1213: in party chat each trigger sends exactly the link, also under Hypixel's link warning.
        s.test("1213-hx-pc-discord", c -> {
            Object partyCh = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Channel", "PARTY"));
            Object cfg = c.onClient(mc -> Mod.cfg("partycommands.PartyCommandsConfig"));
            boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", partyCh));
            String head = "§9Party §8> §a[VIP] HxMateA§f: §r";
            try (Settings set = new Settings(c).with("partycommands.PartyCommandsConfig", "Enabled", true)
                    .custom(() -> Mod.call(cfg, "setChannelOn", partyCh, true), () -> Mod.call(cfg, "setChannelOn", partyCh, wasCh))) {
                dungeon(c);
                for (String word : new String[] {"odin", "od", "killer560"}) {
                    c.hx().chat(head + "!" + word);
                    assertNoCommand(c, 30, "pc ");
                }
                for (String line : new String[] {head + "!discord§r\n§r§cPlease be mindful of Discord links in chat as they may pose a security risk",
                        head + "!dc", head + "!killer", head + "!k560"}) {
                    c.hx().chat(line);
                    String cmd = awaitCommand(c, "pc ", 60);
                    c.check(cmd.equals("pc discord.gg/hkQMF5fE84"), "reply /" + cmd);
                    c.note("answered /" + cmd);
                    c.ctx().waitTicks(30);
                }
            }
        });
        // catfact-1130: !catfact is an INFO command, ON by default, and answers a one-line plain-ASCII cat fact.
        s.test("1130-pc-catfact", c -> {
            Object cmd = c.onClient(mc -> Mod.staticCall("partycommands.PartyCommandsFeature", "commandFor", "catfact"));
            c.check(cmd != null && cmd.toString().equals("CAT_FACT"), "!catfact -> " + cmd);
            Object catFact = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Command", "CAT_FACT"));
            Object cfg = c.onClient(mc -> Mod.cfg("partycommands.PartyCommandsConfig"));
            boolean on = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", catFact));
            c.check(on, "Cat Fact is not on by default");
            java.util.Set<String> seen = new java.util.HashSet<>();
            for (int i = 0; i < 40; i++) {
                String r = (String) c.onClient(mc -> Mod.staticCall("partycommands.InfoReplies", "reply", catFact));
                c.check(r != null && !r.isBlank() && r.length() < 200 && r.chars().allMatch(ch -> ch >= 32 && ch < 127),
                        "bad cat fact: " + r);
                seen.add(r);
            }
            c.check(seen.size() > 5, "only " + seen.size() + " distinct facts in 40 replies");
            c.note("!catfact -> CAT_FACT, on by default, " + seen.size() + " distinct: " + seen.iterator().next());
        });
        // vacuous-catfact-send: "!catfact" in party chat sends one /pc line holding a built-in fact; with the command off, none.
        s.test("1206-hx-pc-catfact-send", c -> {
            Object catFact = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Command", "CAT_FACT"));
            Object partyCh = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Channel", "PARTY"));
            Object cfg = c.onClient(mc -> Mod.cfg("partycommands.PartyCommandsConfig"));
            boolean wasOn = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", catFact));
            boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", partyCh));
            java.util.List<String> facts = java.util.List.of((String[]) c.onClient(mc -> Mod.field("partycommands.InfoReplies", "CAT_FACTS")));
            String line = "§9Party §8> §b[MVP§c+§b] HxMateA§f: !catfact";
            try (Settings set = new Settings(c).with("partycommands.PartyCommandsConfig", "Enabled", true)
                    .custom(() -> Mod.call(cfg, "setChannelOn", partyCh, true), () -> Mod.call(cfg, "setChannelOn", partyCh, wasCh))
                    .custom(() -> Mod.call(cfg, "setOn", catFact, false), () -> Mod.call(cfg, "setOn", catFact, wasOn))) {
                dungeon(c);
                c.hx().chat(line);
                assertNoCommand(c, 40, "pc ");
                c.onClient(mc -> Mod.call(cfg, "setOn", catFact, true));
                c.hx().chat("§7[VIP] HxEvil§f: Party > HxMateA: !catfact");
                assertNoCommand(c, 30, "pc ");
                c.hx().chat(line);
                String cmd = awaitCommand(c, "pc ", 60);
                c.check(facts.contains(cmd.substring(3)), "/" + cmd + " is not one of the " + facts.size() + " built-in cat facts");
                c.ctx().waitTicks(30);
                c.check(commandsStarting(c, "pc ").size() == 1, "one !catfact drew " + commandsStarting(c, "pc "));
                c.note("off: nothing; an all-chat quote: nothing; party !catfact -> /" + cmd);
            }
        });
        // The informational replies are Party Commands' since mod modchat-party (2026-10-08): one config, one list.
        s.test("120-hx-chatcommands-coords", c -> {
            Object coords = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Command", "COORDS"));
            Object partyCh = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Channel", "PARTY"));
            Object cfg = c.onClient(mc -> Mod.cfg("partycommands.PartyCommandsConfig"));
            boolean wasOn = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", coords));
            boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", partyCh));
            try (Settings set = new Settings(c).with("partycommands.PartyCommandsConfig", "Enabled", true)
                    .custom(() -> Mod.call(cfg, "setChannelOn", partyCh, true), () -> Mod.call(cfg, "setChannelOn", partyCh, wasCh))
                    .custom(() -> Mod.call(cfg, "setOn", coords, true), () -> Mod.call(cfg, "setOn", coords, wasOn))) {
                dungeon(c);
                send(c, "hostile.allchat-party-warp");
                c.hx().chat("§7[VIP] HxEvil§f: Party > HxMateA: !coords");
                assertNoCommand(c, 30, "pc ");
                send(c, "chat.party-coords");
                String cmd = awaitCommand(c, "pc ", 60);
                double[] at = c.scenario().playerPosition();
                String want = String.format(java.util.Locale.US, "pc %.0f, %.0f, %.0f", at[0], at[1], at[2]);
                c.check(cmd.equals(want), "/" + cmd + " != /" + want);
                c.note("all-chat quotes ignored; party !coords -> /" + cmd);
            }
        });
    }

    // ---- 121 partycommands -------------------------------------------------------------------------------------

    private static void partyCommands(Session s) {
        s.test("121-hx-partycommands-warp", c -> {
            Object warp = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Command", "WARP"));
            Object partyCh = c.onClient(mc -> Mod.enumValue("partycommands.PartyCommandsConfig$Channel", "PARTY"));
            Object cfg = c.onClient(mc -> Mod.cfg("partycommands.PartyCommandsConfig"));
            boolean wasOn = c.onClient(mc -> (Boolean) Mod.call(cfg, "isOn", warp));
            boolean wasCh = c.onClient(mc -> (Boolean) Mod.call(cfg, "isChannelOn", partyCh));
            try (Settings set = new Settings(c).with("partycommands.PartyCommandsConfig", "Enabled", true)
                    .custom(() -> Mod.call(cfg, "setChannelOn", partyCh, true), () -> Mod.call(cfg, "setChannelOn", partyCh, wasCh))
                    .custom(() -> Mod.call(cfg, "setOn", warp, true), () -> Mod.call(cfg, "setOn", warp, wasOn))) {
                dungeon(c);
                c.check(c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "leader")) == null,
                        "premise: a party leader is already known");
                send(c, "hostile.allchat-party-warp");
                assertNoCommand(c, 30, "p warp");
                send(c, "chat.party-warp");
                String cmd = awaitCommand(c, "p warp", 60);
                c.note("all-chat '!warp' quote ignored; HxMateA (dungeon tab teammate) '!warp' -> /" + cmd);
            }
        });
    }

    // ---- 122 party list responder -> PartyTracker -------------------------------------------

    @SuppressWarnings("unchecked")
    private static void partyList(Session s) {
        s.test("122-hx-party-list-responder", c -> {
            try (Settings set = new Settings(c).with("partycommands.PartyCommandsConfig", "Enabled", true)) {
              try {
                hub(c);
                c.hx().call("tab.clear");
                c.hx().chat("§eYou left the party.");
                c.waitUntil("PartyTracker empty after 'You left the party.' (PartyTracker :60)",
                        mc -> ((List<String>) Mod.staticCall("leapmenu.PartyTracker", "teammates")).isEmpty(), 60);
                c.hx().chat("§7[VIP] HxEvil§f: Party Members: HxEvil ●");
                c.ctx().waitTicks(6);
                respond(c, "p", "p list",
                        text(fx(c, "chat.party-list-header")), text(fx(c, "chat.party-list-leader")),
                        text(fx(c, "chat.party-list-members")));
                run(c, () -> Mod.staticCall("util.ServerCommands", "toServer", "p list"));
                c.waitUntil("a surface.reply for /p list", mc -> !c.events("surface.reply").isEmpty(), 60);
                c.waitUntil("PartyTracker.teammates() has HxMateA and HxMateB from the /p list answer", mc -> {
                    List<String> mates = (List<String>) Mod.staticCall("leapmenu.PartyTracker", "teammates");
                    return mates.contains("HxMateA") && mates.contains("HxMateB");
                }, 60);
                List<String> mates = c.onClient(mc -> List.copyOf((List<String>) Mod.staticCall("leapmenu.PartyTracker", "teammates")));
                c.check(!mates.contains("HxEvil"), "an all-chat 'Party Members:' quote added HxEvil: " + mates);
                Object leader = c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "leader"));
                c.check("HxLead".equals(leader), "PartyTracker leader " + leader);
                c.note("/p list answered by the responder -> teammates " + mates + ", leader " + leader
                        + "; all-chat quote ignored");
              } finally {
                // Leave while Party Commands is still ON: its leader tracker only reads lines while the feature is
                // enabled, so a leave sent after Settings put it back OFF left "HxLead" as the known leader for the
                // rest of the session, and 578's teammate !warp was refused "you are not the party leader".
                c.hx().call("surface.respond.clear", "root", "p");
                c.hx().chat("§eYou left the party.");
                c.ctx().waitTicks(6);
              }
              Object left = c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "leader"));
              c.check(left == null, "PartyTracker still names " + left + " after 'You left the party.'");
            }
        });
    }

    // ---- 1117 Auto Accept Invites (audit-acceptinv-1117) --------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void autoAcceptInvites(Session s) {
        s.test("1117-hx-autoacceptinvites", c -> {
            String invite = framed("HxInviter");
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            try (Settings set = new Settings(c)) {
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
                c.hx().chat("§eYou left the party.");
                c.ctx().waitTicks(4);
                run(c, () -> {
                    Mod.staticCall("lfg.LfgCommandGate", "resetForTest");
                    Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest");
                });
                // Off by default: an invite is answered with nothing.
                c.hx().chat(invite);
                c.ctx().waitTicks(6);
                List<String> sentOff = c.onClient(mc -> (List<String>) Mod.staticCall("lfg.LfgCommandGate", "sent"));
                c.check(sentOff.isEmpty(), "Auto Accept Invites OFF still sent " + sentOff);
                List<String> evOff = c.onClient(mc -> (List<String>) Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "events"));
                c.check(evOff.stream().anyMatch(e -> e.contains("HxInviter") && e.endsWith("OFF")), "the OFF invite never reached the feature: " + evOff);
                set.with("partyinvites.AutoAcceptInvitesConfig", "Enabled", true);
                c.hx().chat(framed("HxInviterB"));
                c.ctx().waitTicks(10);
                List<String> events = c.onClient(mc -> (List<String>) Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "events"));
                List<String> sentOn = c.onClient(mc -> (List<String>) Mod.staticCall("lfg.LfgCommandGate", "sent"));
                c.check(sentOn.contains("/party accept HxInviterB"), "no accept sent; sent " + sentOn + ", events " + events
                        + ", teammates " + c.onClient(mc -> Mod.staticCall("leapmenu.PartyTracker", "teammates")));
                // In a party: never accepted.
                c.hx().chat("§eYou have joined HxLeader's party!");
                c.ctx().waitTicks(4);
                run(c, () -> Mod.staticCall("lfg.LfgCommandGate", "resetForTest"));
                c.hx().chat(framed("HxOther"));
                c.ctx().waitTicks(6);
                List<String> sentIn = c.onClient(mc -> (List<String>) Mod.staticCall("lfg.LfgCommandGate", "sent"));
                c.check(sentIn.isEmpty(), "accepted an invite while in a party: " + sentIn);
                List<String> evIn = c.onClient(mc -> (List<String>) Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "events"));
                c.check(evIn.stream().anyMatch(e -> e.contains("HxOther") && e.endsWith("IN_PARTY")), "the in-party invite was not seen and refused: " + evIn);
                c.note("off ->" + sentOff + "; on -> accepted HxInviter; later invite sent " + sentIn + "; events " + events);
            } finally {
                c.hx().chat("§eYou left the party.");
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
    }

    // ---- 1118 Auto Accept Invites: who (autoaccept-who-1118) ------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void autoAcceptWho(Session s) {
        s.test("1118-hx-autoaccept-who", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            String cfgCls = "partyinvites.AutoAcceptInvitesConfig";
            try (Settings set = new Settings(c)) {
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", false));
                c.hx().chat("§eYou left the party.");
                c.ctx().waitTicks(4);
                set.with(cfgCls, "Enabled", true);
                // The three groups' data: a friend (Friends List mirror), a guild member (a guild chat line), a best friend (store record).
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg("social.FriendsListConfig"), "applyRealSync", List.of("HxWhoFriend"), false));
                c.hx().chat("§2Guild > §b[MVP§c+§b] HxWhoGuild §e[Officer]§f: hi");
                run(c, () -> Mod.staticCall("social.BestFriendsStore", "getOrCreate", java.util.UUID.nameUUIDFromBytes("HxWhoBest".getBytes()), "HxWhoBest"));
                c.ctx().waitTicks(4);
                String[] who = {"HxWhoFriend", "HxWhoGuild", "HxWhoBest", "HxWhoStranger"};
                String[] keys = {"FromFriends", "FromGuild", "FromBestFriends"};
                // Row 0: every switch OFF accepts all four. Rows 1-3: one switch ON accepts only its own group.
                for (int row = 0; row <= 3; row++) {
                    for (int k = 0; k < 3; k++) {
                        set.with(cfgCls, keys[k], row == k + 1);
                    }
                    for (int i = 0; i < 4; i++) {
                        String name = who[i];
                        run(c, () -> {
                            Mod.staticCall("lfg.LfgCommandGate", "resetForTest");
                            Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest");
                        });
                        // resetForTest clears the guild set too: put the guild member back.
                        c.hx().chat("§2Guild > §b[MVP§c+§b] HxWhoGuild §e[Officer]§f: hi");
                        c.hx().chat(framed(name));
                        c.ctx().waitTicks(8);
                        List<String> sent = c.onClient(mc -> (List<String>) Mod.staticCall("lfg.LfgCommandGate", "sent"));
                        List<String> ev = c.onClient(mc -> (List<String>) Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "events"));
                        boolean want = row == 0 || i == row - 1;
                        boolean got = sent.contains("/party accept " + name);
                        c.check(ev.stream().anyMatch(e -> e.contains(name)), "row " + row + ": the invite from " + name + " never reached the feature: " + ev);
                        c.check(got == want, "row " + row + " (" + (row == 0 ? "all off" : keys[row - 1] + " on") + "): invite from " + name
                                + (want ? " was not accepted" : " was accepted") + "; sent " + sent + ", events " + ev);
                        c.check(sent.size() == (want ? 1 : 0), "row " + row + ": " + name + " sent " + sent.size() + " commands: " + sent);
                    }
                }
                c.note("who groups: all-off accepts everyone; each switch alone accepts only its own group");
            } finally {
                c.hx().chat("§eYou left the party.");
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
    }

    // ---- 1118 Auto Accept Invites: /guild list (guildtag-1118) ------------------------------------------------------------

    private static final String BAR = "-----------------------------------------------------";
    /** Hypixel's /guild list reply, one chat line each (the form the parser reads: headers, "[RANK] Name ●" lines). */
    private static final String[] GUILD_REPLY = {BAR, "Guild Name: Hx Guild", "", "-- Guild Master --", "[MVP+] HxGuildMaster ● ",
            "", "-- Officer --", "[VIP] HxOfficer ●  HxOff2 ● ", "", "-- Member --", "HxMem ● ", "",
            "Total Members: 4", "Online Members: 1", BAR};

    private static void reply(Session c, String... lines) {
        for (String l : lines) {
            c.hx().chat(l);
        }
        c.ctx().waitTicks(6);
    }

    private static int shown(Session c, String needle) {
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            List<net.minecraft.client.multiplayer.chat.GuiMessage> all = (List<net.minecraft.client.multiplayer.chat.GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages");
            int n = 0;
            for (net.minecraft.client.multiplayer.chat.GuiMessage m : all) {
                n += m.content().getString().contains(needle) ? 1 : 0;
            }
            return n;
        });
    }

    private static int guildSent(Session c) {
        return c.onClient(mc -> ((Number) Mod.staticCall("partyinvites.GuildListRequest", "sentForTest")).intValue());
    }

    private static boolean member(Session c, String name) {
        return c.onClient(mc -> (Boolean) Mod.staticCall("partyinvites.GuildMembers", "contains", name));
    }

    @SuppressWarnings("unchecked")
    private static boolean accepted(Session c, String name) {
        run(c, () -> Mod.staticCall("lfg.LfgCommandGate", "resetForTest"));
        c.hx().chat(framed(name));
        c.ctx().waitTicks(8);
        return c.onClient(mc -> (List<String>) Mod.staticCall("lfg.LfgCommandGate", "sent")).contains("/party accept " + name);
    }

    private static final String CALLS = "relay.RelayCalls";
    private static final String REQ = "partyinvites.GuildListRequest";

    /** Points the guild relay read at a loopback port nothing listens on (the fallback path) with a test token. */
    private static void relayDown(Session c) {
        System.setProperty("killer560.net.guild-relay", "http://127.0.0.1:1");
        run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", "hx-guildapi-token"));
    }

    private static void relayClear(Session c) {
        System.clearProperty("killer560.net.guild-relay");
        run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", (Object) null));
    }

    /** A fake relay for GET /hypixel/guild: status and body are set per case; every request is recorded as "path auth". */
    private static final class GuildStub implements AutoCloseable {
        final List<String> calls = new CopyOnWriteArrayList<>();
        volatile int status = 200;
        volatile String body = "{}";
        final HttpServer server;

        GuildStub() throws java.io.IOException {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", ex -> {
                try {
                    calls.add(ex.getRequestURI().toString() + " " + ex.getRequestHeaders().getFirst("Authorization"));
                    byte[] b = body.getBytes(StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("Content-Type", "application/json");
                    ex.sendResponseHeaders(status, b.length);
                    ex.getResponseBody().write(b);
                } catch (RuntimeException ignored) {
                    // never throw inside the stub
                } finally {
                    ex.close();
                }
            });
            server.start();
            System.setProperty("killer560.net.guild-relay", "http://127.0.0.1:" + server.getAddress().getPort());
        }

        @Override
        public void close() {
            System.clearProperty("killer560.net.guild-relay");
            server.stop(0);
        }
    }

    private static final String API_M = "aa".repeat(16);
    private static final String API_O = "bb".repeat(16);
    private static final String API_BODY = "{\"success\":true,\"guild\":{\"name\":\"Hx Guild\",\"tag\":\"HXG\",\"members\":["
            + "{\"uuid\":\"" + API_M + "\",\"rank\":\"Guild Master\"},{\"uuid\":\"" + API_O + "\",\"rank\":\"Officer\"}]}}";

    private static void guildList(Session s) {
        s.test("1118-hx-guildlist-request", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            String cfgCls = "partyinvites.AutoAcceptInvitesConfig";
            try (Settings set = new Settings(c)) {
                relayDown(c);
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", true));
                sidebar(c, "template", "hub");
                c.waitUntil("on Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.hx().chat("§eYou left the party.");
                set.with(cfgCls, "Enabled", true);
                set.with(cfgCls, "FromGuild", false);
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                c.ctx().waitTicks(60);
                c.check(guildSent(c) == 0 && c.commands().stream().noneMatch(x -> x.startsWith("guild")),
                        "/guild list went out with Only From Guild Members OFF: " + c.commands());
                // ON: sent once, and the reply the mod asked for is read but not shown.
                set.with(cfgCls, "FromGuild", true);
                c.waitUntil("/guild list sent", mc -> ((Number) Mod.staticCall("partyinvites.GuildListRequest", "sentForTest")).intValue() == 1, 100);
                awaitCommand(c, "guild list", 40);
                c.check(((Number) c.onClient(mc -> Mod.staticCall(REQ, "apiCallsForTest"))).intValue() == 1,
                        "the relay was not tried before the /guild list fallback");
                reply(c, GUILD_REPLY);
                c.check(member(c, "HxOfficer") && member(c, "HxOff2") && member(c, "HxMem") && member(c, "HxGuildMaster"), "the reply was not read into the list");
                c.check(!member(c, "HxStranger"), "a stranger is in the list");
                String rank = c.onClient(mc -> (String) Mod.staticCall("partyinvites.GuildMembers", "rankOf", "HxOff2"));
                c.check("Officer".equals(rank), "HxOff2's rank read as '" + rank + "'");
                c.check(shown(c, "Guild Name:") == 0 && shown(c, "HxMem") == 0 && shown(c, "Online Members") == 0,
                        "the mod-requested reply is still in chat");
                c.ctx().waitTicks(200);
                c.check(guildSent(c) == 1, "sent more than once after a reply: " + guildSent(c));
                // A member invite from another lobby is accepted, a stranger is not (the switch is the only group on).
                set.with(cfgCls, "FromFriends", false);
                set.with(cfgCls, "FromBestFriends", false);
                c.check(accepted(c, "HxOfficer"), "member HxOfficer's invite was not accepted");
                c.check(!accepted(c, "HxStranger"), "stranger's invite was accepted");
                // Saved and read back.
                run(c, () -> Mod.staticCall("shared.SharedWriter", "drain", Long.valueOf(3000L)));
                run(c, () -> Mod.staticCall("partyinvites.GuildMembers", "reload"));
                c.check(member(c, "HxMem") && !member(c, "HxStranger"), "the saved list did not come back after a reload");
                // A list he types himself is shown (no request waiting) and still read.
                set.with(cfgCls, "FromGuild", false); // else the reset session asks for the list again and hides this reply
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                reply(c, GUILD_REPLY);
                c.check(shown(c, "Guild Name: Hx Guild") >= 1, "a typed /guild list reply was hidden");
                c.check(member(c, "HxOfficer"), "a typed reply was not read");
                // Not in a guild: the list empties.
                reply(c, "You are not in a guild!");
                c.check(!member(c, "HxOfficer"), "list kept its members after 'not in a guild'");
                // Join / kick lines keep it current.
                reply(c, "[MVP+] HxNewbie joined the guild!");
                c.check(member(c, "HxNewbie"), "a guild join line did not add the member");
                reply(c, "HxNewbie was kicked from the guild by HxOfficer!");
                c.check(!member(c, "HxNewbie"), "a kick line did not remove the member");
                c.note("guild list: sent once with the switch on and never off, hidden when requested and shown when typed, parsed with ranks, saved, member accepted and stranger refused, not-in-guild empties, join/kick lines applied");
            } finally {
                relayClear(c);
                c.hx().chat("§eYou left the party.");
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
        s.test("1118-hx-guildlist-retry", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            String cfgCls = "partyinvites.AutoAcceptInvitesConfig";
            try (Settings set = new Settings(c)) {
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", true));
                sidebar(c, "template", "hub");
                c.waitUntil("on Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                relayDown(c);
                set.with(cfgCls, "Enabled", true);
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                set.with(cfgCls, "FromGuild", true);
                // No reply: one retry after 8 s, then never again.
                c.waitUntil("retry sent", mc -> ((Number) Mod.staticCall("partyinvites.GuildListRequest", "sentForTest")).intValue() == 2, 400);
                c.ctx().waitTicks(260);
                c.check(guildSent(c) == 2, "guild list sent " + guildSent(c) + " times with no reply (want exactly 2)");
                c.note("no reply: retried once, then stopped");
            } finally {
                relayClear(c);
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
    }

    // ---- 1119 guild list from the relay (guildapi-1119) -------------------------------------------------------------------

    private static void guildApi(Session s) {
        s.test("1119-hx-guildapi-relay", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            String cfgCls = "partyinvites.AutoAcceptInvitesConfig";
            try (Settings set = new Settings(c); GuildStub stub = new GuildStub()) {
                stub.body = API_BODY;
                run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", "hx-guildapi-token"));
                // The relay names members by uuid only; the mod knows their names from the tab list / its name cache.
                run(c, () -> Mod.staticCall("players.PlayerNames", "noteKnown", UUID.fromString(API_M.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5")), "HxApiMaster"));
                run(c, () -> Mod.staticCall("players.PlayerNames", "noteKnown", UUID.fromString(API_O.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5")), "HxApiOff"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", true));
                sidebar(c, "template", "hub");
                c.waitUntil("on Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.hx().chat("§eYou left the party.");
                set.with(cfgCls, "Enabled", true);
                set.with(cfgCls, "FromGuild", false);
                set.with(cfgCls, "FromFriends", false);
                set.with(cfgCls, "FromBestFriends", false);
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                c.ctx().waitTicks(60);
                c.check(stub.calls.isEmpty(), "the relay was read with Only From Guild Members OFF: " + stub.calls);
                set.with(cfgCls, "FromGuild", true);
                c.waitUntil("relay read", mc -> !stub.calls.isEmpty(), 200);
                c.waitUntil("list applied", mc -> (Boolean) Mod.staticCall("partyinvites.GuildMembers", "haveList"), 100);
                c.check(stub.calls.size() == 1 && stub.calls.get(0).matches("/hypixel/guild\\?id=[0-9a-f]{32} Bearer hx-guildapi-token"),
                        "the relay call was wrong: " + stub.calls);
                c.check(member(c, "HxApiMaster") && member(c, "HxApiOff") && !member(c, "HxApiStranger"), "the relay's list was not read");
                String rank = c.onClient(mc -> (String) Mod.staticCall("partyinvites.GuildMembers", "rankOf", "HxApiOff"));
                c.check("Officer".equals(rank), "rank read as '" + rank + "'");
                // No /guild list went out, and no second relay read inside the cache window.
                c.ctx().waitTicks(260);
                c.check(guildSent(c) == 0 && c.commands().stream().noneMatch(x -> x.startsWith("guild")), "/guild list went out: " + c.commands());
                c.check(stub.calls.size() == 1 && ((Number) c.onClient(mc -> Mod.staticCall(REQ, "apiCallsForTest"))).intValue() == 1,
                        "the relay was read again inside the cache window: " + stub.calls);
                c.check(accepted(c, "HxApiOff"), "relay-listed member's invite was not accepted");
                c.check(!accepted(c, "HxApiStranger"), "a stranger's invite was accepted");
                c.check(stub.calls.size() == 1, "an invite caused another relay read: " + stub.calls);
                c.note("relay list: one read, tag members by uuid-resolved name, no /guild list, stranger refused, no repeat inside the window");
            } finally {
                run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", (Object) null));
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
        s.test("1119-hx-guildapi-down", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            String cfgCls = "partyinvites.AutoAcceptInvitesConfig";
            try (Settings set = new Settings(c); GuildStub stub = new GuildStub()) {
                stub.status = 503;
                stub.body = "{\"error\":\"no shared key\"}";
                run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", "hx-guildapi-token"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", true));
                sidebar(c, "template", "hub");
                c.waitUntil("on Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                c.hx().chat("§eYou left the party.");
                set.with(cfgCls, "Enabled", true);
                set.with(cfgCls, "FromGuild", false);
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                set.with(cfgCls, "FromGuild", true);
                c.waitUntil("fallback sent", mc -> ((Number) Mod.staticCall(REQ, "sentForTest")).intValue() >= 1, 300);
                c.check(stub.calls.size() == 1, "relay read " + stub.calls.size() + " times before the fallback");
                awaitCommand(c, "guild list", 40);
                reply(c, GUILD_REPLY);
                c.check(member(c, "HxOfficer") && !member(c, "HxStranger"), "the fallback reply was not read");
                c.ctx().waitTicks(200);
                c.check(stub.calls.size() == 1, "relay retried inside the 10 minute window: " + stub.calls);
                c.note("relay answered 503: /guild list fallback sent and parsed, relay not retried inside the window");
            } finally {
                run(c, () -> Mod.staticCall(CALLS, "setTokenForTest", (Object) null));
                run(c, () -> Mod.staticCall("partyinvites.AutoAcceptInvitesFeature", "resetForTest"));
                run(c, () -> Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas));
            }
        });
    }

    /** Hypixel's framed party invite: bar, the invite line, the accept line, bar (the mod needs all four). */
    private static String framed(String name) {
        String bar = "§9§m-----------------------------------------------------";
        return bar + "\n§7[MVP§c+§7] " + name + "§e has invited you to join their party!\n§eYou have §c60 §eseconds to accept. §6Click here to join!\n" + bar;
    }

    private static String text(dev.testkit.gametest.Fixtures.Fixture f) {
        return f.payload().getAsString();
    }

    // ---- 123 commandshortcuts (+ SkyblockGate pausing them) -----------------------------------------------------

    private static void commandShortcuts(Session s) {
        s.test("123-hx-commandshortcuts-f7", c -> {
            boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
            boolean masterWas = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg("commandshortcuts.CommandShortcutsConfig"), "isEnabledRaw"));
            try {
                // Chat Keybinds is off by default, and the built-in shortcuts register when a world is joined.
                run(c, () -> {
                    Mod.call(Mod.cfg("commandshortcuts.CommandShortcutsConfig"), "setEnabled", true);
                    Mod.staticCall("util.SkyblockGate", "setEnabled", true);
                });
                c.scenario().reconnect();
                // Off Skyblock: paused, nothing sent.
                sidebar(c, "template", "hub", "title", "§e§lBED WARS");
                c.waitUntil("off Skyblock", mc -> !(Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                long mark = LogTap.mark();
                type(c, "/f7");
                assertNoCommand(c, 20, "joininstance");
                c.check(!logLines(mark, "paused outside Skyblock").isEmpty(), "no 'paused' message for /f7 off Skyblock");
                sidebar(c, "template", "hub");
                c.waitUntil("on Skyblock", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 40);
                type(c, "/f7");
                String cmd = awaitCommand(c, "joininstance", 40);
                c.check(cmd.equals("joininstance catacombs_floor_seven"), "/" + cmd);
                c.check(c.commands().stream().noneMatch(x -> x.equals("f7")), "the literal /f7 reached the server");
                c.note("/f7 off Skyblock -> paused, nothing sent; on Skyblock -> /" + cmd + " (never /f7)");
            } finally {
                run(c, () -> {
                    Mod.call(Mod.cfg("commandshortcuts.CommandShortcutsConfig"), "setEnabled", masterWas);
                    Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
                });
            }
        });
    }

    // ---- 124 commandkeybinds -------------------------------------------------------------------------------------

    private static void commandKeybinds(Session s) {
        s.test("124-hx-commandkeybinds-send", c -> {
            // The key poll is GLFW state a test cannot press; this drives the send step the tick calls (:46-66).
            run(c, () -> {
                Mod.staticCall("commandkeybinds.CommandKeybindsFeature", "send", Minecraft.getInstance(), "   ");
                Mod.staticCall("commandkeybinds.CommandKeybindsFeature", "send", Minecraft.getInstance(), "/");
            });
            c.ctx().waitTicks(10);
            c.check(c.commands().isEmpty(), "a blank or bare-slash bind sent " + c.commands());
            c.check(c.events("chat").isEmpty(), "a blank bind sent chat " + c.events("chat"));
            run(c, () -> Mod.staticCall("commandkeybinds.CommandKeybindsFeature", "send", Minecraft.getInstance(), " /warp dh "));
            String cmd = awaitCommand(c, "warp", 40);
            c.check(cmd.equals("warp dh"), "/" + cmd);
            run(c, () -> Mod.staticCall("commandkeybinds.CommandKeybindsFeature", "send", Minecraft.getInstance(), "hx bind chat"));
            c.waitUntil("a player chat event 'hx bind chat'", mc -> c.events("chat").stream()
                    .anyMatch(e -> e.get("text").getAsString().equals("hx bind chat")), 40);
            c.note("blank and '/' binds send nothing; ' /warp dh ' -> /" + cmd + "; 'hx bind chat' -> chat");
        });
    }

    // ---- 125 autojoinskyblock ------------------------------------------------------------------------------------

    private static void autoJoinSkyblock(Session s) {
        s.test("125-hx-autojoinskyblock", c -> {
            try (Settings set = new Settings(c).with("autojoinskyblock.AutoJoinSkyblockConfig", "Enabled", true)) {
                // Negative first: a pending auto-join is canceled by any command the player sends (:19-23).
                run(c, () -> {
                    Mod.setField("autojoinskyblock.AutoJoinSkyblockFeature", "pending", true);
                    Mod.setField("autojoinskyblock.AutoJoinSkyblockFeature", "fireAtMs", System.currentTimeMillis() + 1500L);
                    Minecraft.getInstance().player.connection.sendCommand("hxcancel");
                });
                assertNoCommand(c, 60, "skyblock");
                // Positive: a real join to a server labeled mc.hypixel.net.
                c.scenario().reconnect();
                String cmd = awaitCommand(c, "skyblock", 100);
                c.note("own command cancels a pending auto-join; re-joining 'mc.hypixel.net' -> /" + cmd);
            }
        });
    }

    // ---- 1209 autojoinskyblock: once per connection ----------------------------------------------------------------

    private static void autoJoinOnce(Session s) {
        s.test("1209-hx-autojoin-once", c -> {
            try (Settings set = new Settings(c).with("autojoinskyblock.AutoJoinSkyblockConfig", "Enabled", true)) {
                int base = commandsStarting(c, "skyblock").size();
                c.scenario().reconnect();
                c.waitUntil("/skyblock on connect", mc -> commandsStarting(c, "skyblock").size() > base, 100);
                c.check(commandsStarting(c, "skyblock").size() == base + 1, "one /skyblock on the connect: " + commandsStarting(c, "skyblock"));
                // Hypixel sends another join over the same connection on every lobby / limbo / SkyBlock switch.
                for (int i = 0; i < 3; i++) {
                    c.onClient(mc -> {
                        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.invoker().onPlayReady(
                                mc.getConnection(), net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.getSender(), mc);
                        return null;
                    });
                    c.ctx().waitTicks(200);
                }
                c.check(commandsStarting(c, "skyblock").size() == base + 1,
                        "a join inside the same connection re-sent /skyblock: " + commandsStarting(c, "skyblock"));
                // A new connection arms it again, and a plain chat line in the join tick does not cancel it.
                int before = base + 1;
                c.scenario().reconnect();
                c.ctx().runOnClient(mc -> mc.player.connection.sendChat("hx chat in the join tick"));
                c.waitUntil("/skyblock on the second connection", mc -> commandsStarting(c, "skyblock").size() > before, 100);
                c.ctx().waitTicks(100);
                c.check(commandsStarting(c, "skyblock").size() == before + 1, "second connection sent " + commandsStarting(c, "skyblock"));
                c.note("one /skyblock per connection; same-connection joins send none; a reconnect arms it again");
            }
        });
    }

    // ---- 126 autocorrect -----------------------------------------------------------------------------------------

    private static void autoCorrect(Session s) {
        s.test("126-hx-autocorrect", c -> {
            try (Settings set = new Settings(c).with("autocorrect.AutoCorrectConfig", "CorrectCommands", true)
                    .with("autocorrect.AutoCorrectConfig", "Enabled", true)
                    .with("emotes.ChatEmoteConfig", "Enabled", false)) {
                type(c, "/wardorbe");
                String cmd = awaitCommand(c, "wardrobe", 40);
                // A whisper's recipient is never corrected (TranslateFeature :139-146), the message is.
                type(c, "/msg Teh teh");
                String msg = awaitCommand(c, "msg ", 40);
                c.check(msg.equals("msg Teh the"), "/" + msg + " (want /msg Teh the)");
                c.check(c.commands().stream().noneMatch(x -> x.startsWith("wardorbe")), "the typo reached the server");
                c.note("/wardorbe -> /" + cmd + "; /msg Teh teh -> /" + msg);
            }
        });
    }

    private static void autoCorrectSwap(Session s) {
        s.test("1116-hx-autocorrect-swap", c -> {
            try (Settings set = new Settings(c).with("autocorrect.AutoCorrectConfig", "CorrectCommands", true)
                    .with("autocorrect.AutoCorrectConfig", "Enabled", false)
                    .with("emotes.ChatEmoteConfig", "Enabled", false)) {
                String[][] cases = {{"/zb", "bz"}, {"/ha", "ah"}, {"/ZB", "bz"}, {"/wrap hub", "warp hub"},
                        {"/pc hi", "pc hi"}, {"/xq", "xq"}, {"/bz", "bz"},
                        {"/warp bsae", "warp base"}, {"/warp base", "warp base"}, {"/warp hbu", "warp hub"},
                        {"/warp xqzv", "warp xqzv"}, {"/msg bsae hi", "msg bsae hi"}, {"/warp hub now", "warp hub now"},
                        {"/warpo base", "warp base"}, {"/warpbase", "warp base"}, {"//bz", "bz"}, {"/BZ", "bz"},
                        {"/wrap bsae", "warp base"}, {"/bzz", "bz"}};
                for (String[] t : cases) {
                    int before = c.commands().size();
                    type(c, t[0]);
                    c.waitUntil("the command for " + t[0], mc -> c.commands().size() > before, 40);
                    String sent = c.commands().get(before);
                    c.check(sent.equals(t[1]), t[0] + " went out as /" + sent + " (want /" + t[1] + ")");
                    c.ctx().waitTicks(22); // vanilla kicks "for spamming" at about 10 messages in a burst
                }
                c.note("swap fixes /zb->/bz, /ha->/ah, /wrap->/warp, /warp bsae->/warp base; /pc, /xq, /bz, valid warps, names and extra words untouched");
            }
        });
    }

    // ---- 127 emotes -----------------------------------------------------------------------------------------------

    private static void emotes(Session s) {
        s.test("127-hx-emotes", c -> {
            try (Settings set = new Settings(c).with("emotes.ChatEmoteConfig", "Enabled", true)
                    .with("autocorrect.AutoCorrectConfig", "Enabled", false)) {
                type(c, "/pc hi o/ there");
                String middle = awaitCommand(c, "pc hi", 40);
                c.check(middle.equals("pc hi o/ there"), "a trigger in the middle was replaced: /" + middle);
                type(c, "/pc o/ hello o/");
                c.waitUntil("an emote-converted /pc", mc -> c.commands().stream().anyMatch(x -> x.contains("◡")), 40);
                String cmd = c.commands().stream().filter(x -> x.contains("◡")).findFirst().orElseThrow();
                c.check(cmd.equals("pc ( ﾟ◡ﾟ)/ hello ( ﾟ◡ﾟ)/"), "/" + cmd);
                c.note("'o/' in the middle kept; leading/trailing 'o/' -> ( ﾟ◡ﾟ)/ (ChatEmoteFeature :90): /" + cmd);
            }
        });
    }

    // ---- 128 cringe -----------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void cringe(Session s) {
        s.test("128-hx-cringe", c -> {
            try (Settings set = new Settings(c).with("emotes.ChatEmoteConfig", "Enabled", false)) {
                type(c, "/cringe nosuchchannel");
                assertNoCommand(c, 20, "pc ", "gc ");
                c.check(c.events("chat").isEmpty(), "an unknown channel still sent chat");
                type(c, "/cringe pc");
                String cmd = awaitCommand(c, "pc ", 40);
                List<String> lines = c.onClient(mc -> List.copyOf((List<String>) Mod.staticCall("cringe.CringeLines", "all")));
                c.check(lines.contains(cmd.substring(3)), "/" + cmd + " is not one of the " + lines.size() + " cringe lines");
                c.note("unknown channel -> nothing; /cringe pc -> /" + cmd);
            }
        });
    }

    // ---- 129 automeow ---------------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void autoMeow(Session s) {
        s.test("129-hx-automeow", c -> {
            try (Settings set = new Settings(c).with("automeow.AutoMeowConfig", "Enabled", true)
                    .with("automeow.AutoMeowConfig", "PlayCatNoises", false)
                    .with("emotes.ChatEmoteConfig", "Enabled", false)) {
                run(c, () -> Mod.setField("automeow.AutoMeowFeature", "lastReplyAtMs", 0L));
                // Own line: never a trigger (AutoMeowFeature :93-96).
                c.hx().chat("§9Party §8> §b[MVP§c+§b] " + self(c) + "§f: meow");
                assertNoCommand(c, 20, "pc ");
                run(c, () -> Mod.setField("automeow.AutoMeowFeature", "lastReplyAtMs", 0L));
                send(c, "chat.party-meow");
                String cmd = awaitCommand(c, "pc ", 40);
                List<String> all = c.onClient(mc -> List.copyOf((List<String>) Mod.field("automeow.AutoMeowLines", "ALL")));
                c.check(all.contains(cmd.substring(3)), "/" + cmd + " is not an AutoMeow line");
                c.note("own 'meow' ignored; HxMateA's party 'meow' -> /" + cmd);
            }
        });
    }

    // ---- 130 leapmessage ------------------------------------------------------------------------------------------

    private static void leapMessage(Session s) {
        s.test("130-hx-leapmessage", c -> {
            try (Settings set = new Settings(c).with("leapmessage.LeapMessageConfig", "Enabled", true)
                    .with("leapmessage.LeapMessageConfig", "LeapingToEnabled", true)
                    .with("leapmessage.LeapMessageConfig", "CringeEnabled", false)
                    .with("leapmessage.LeapMessageConfig", "CustomMessage", "Hx leaping to {name}")
                    .with("emotes.ChatEmoteConfig", "Enabled", false)) {
                send(c, "hostile.allchat-leap");
                assertNoCommand(c, 20, "pc ");
                send(c, "chat.leap-teleported");
                String cmd = awaitCommand(c, "pc ", 40);
                c.check(cmd.equals("pc Hx leaping to HxMateA"), "/" + cmd);
                c.note("forged all-chat leap ignored; real leap line -> /" + cmd);
            }
        });
    }

    // ---- 131 players ----------------------------------------------------------------------------------------------

    private static void players(Session s) {
        s.test("131-hx-players-names", c -> {
            dungeon(c);
            c.ctx().waitTicks(10);
            UUID self = c.onClient(mc -> mc.player.getUUID());
            UUID found = c.onClient(mc -> (UUID) Mod.staticCall("players.PlayerNames", "uuidFor", mc.player.getGameProfile().name()));
            c.check(self.equals(found), "PlayerNames.uuidFor(self) = " + found + ", not " + self);
            String back = c.onClient(mc -> (String) Mod.staticCall("players.PlayerNames", "nameFor", self));
            c.check(self(c).equals(back), "nameFor(self uuid) = " + back);
            // Tab DISPLAY names ("[42] HxMateA (Mage L)") are not profiles: they must not resolve.
            Object mate = c.onClient(mc -> Mod.staticCall("players.PlayerNames", "uuidFor", "HxMateA"));
            c.check(mate == null, "a tab display name resolved to a UUID: " + mate);
            Object fake = c.onClient(mc -> Mod.staticCall("players.PlayerNames", "uuidFor", "!A-a"));
            c.note("self <-> uuid both ways; display-only HxMateA -> null; the fake column profile '!A-a' -> " + fake
                    + " (Hypixel's fake entries are v2 UUIDs, which noteKnown skips; the Hx tab uses v3 - see docs/requests/hx.md)");
        });
    }

    // ---- 132 social: friends list sync through the /fl responder -----------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void friendsList(Session s) {
        s.test("132-hx-friendslist-paged-fl", c -> {
            String sep = text(fx(c, "chat.fl-separator"));
            // Page 1 as ONE multi-line message (FriendsListSync :213-218 handles a whole block per message):
            // separator, header with the '>>' click event (fixture chat.fl-header-page1), two friends, separator.
            JsonArray header1 = fx(c, "chat.fl-header-page1").payload().getAsJsonObject().getAsJsonArray("json");
            JsonArray page1 = new JsonArray();
            page1.add("");
            page1.add(sep + "\n");
            for (int i = 1; i < header1.size(); i++) {
                page1.add(header1.get(i).deepCopy());
            }
            page1.add("\n" + text(fx(c, "chat.fl-friend-online")) + "\n" + text(fx(c, "chat.fl-friend-offline")) + "\n" + sep);
            JsonArray header2 = fx(c, "chat.fl-header-page2").payload().getAsJsonObject().getAsJsonArray("json");
            JsonArray page2 = new JsonArray();
            page2.add("");
            page2.add(sep + "\n");
            for (int i = 1; i < header2.size(); i++) {
                page2.add(header2.get(i).deepCopy());
            }
            page2.add("\n" + text(fx(c, "chat.fl-friend-page2")) + "\n" + sep);
            // A forged header from another player arrives first; it must not be read as the block.
            JsonObject forged = new JsonObject();
            forged.addProperty("text", text(fx(c, "hostile.allchat-fl-header")));
            JsonObject p1 = new JsonObject();
            p1.add("textJson", page1);
            JsonObject p2 = new JsonObject();
            p2.add("textJson", page2);
            try {
                respond(c, "fl", "fl", forged, p1);
                respond(c, "friend", "friend list 2", p2);
                boolean started = c.onClient(mc -> (Boolean) Mod.staticCall("social.FriendsListSync", "requestSync", true));
                c.check(started, "FriendsListSync.requestSync refused to start");
                c.waitUntil("the sync to walk both pages and finish",
                        mc -> !(Boolean) Mod.staticCall("social.FriendsListSync", "isSyncing"), 300);
                List<String> cmds = c.commands();
                c.check(cmds.contains("fl") && cmds.contains("friend list 2"), "pages requested: " + cmds);
                List<String> names = c.onClient(mc -> {
                    List<String> out = new java.util.ArrayList<>();
                    for (Object f : (List<Object>) Mod.call(Mod.cfg("social.FriendsListConfig"), "friends")) {
                        out.add((String) Mod.field(f, "name"));
                    }
                    return out;
                });
                c.check(names.contains("HxFriendA") && names.contains("HxFriendB") && names.contains("HxFriendC"),
                        "synced friends " + names);
                c.check(!names.contains("HxEvil"), "a forged line added HxEvil: " + names);
                boolean truncated = c.onClient(mc -> (Boolean) Mod.call(Mod.cfg("social.FriendsListConfig"), "isLastSyncTruncated"));
                c.check(!truncated, "sync marked incomplete");
                c.note("/fl -> page 1 (forged header ignored) -> '>>' click /friend list 2 -> page 2; friends " + names);
            } finally {
                c.hx().call("surface.respond.clear", "root", "fl");
                c.hx().call("surface.respond.clear", "root", "friend");
            }
        });
    }

    // ---- 133 namechanger -----------------------------------------------------------------------------------------

    @SuppressWarnings("unchecked")
    private static void nameChanger(Session s) {
        s.test("133-hx-namechanger", c -> {
            dev.testkit.gametest.TestEnemy bot = null;
            try (Settings set = new Settings(c).with("namechanger.NameChangerConfig", "Enabled", true)
                    .with("namechanger.NameChangerConfig", "OwnNameEnabled", true)
                    .with("namechanger.NameChangerConfig", "OwnDisplayName", "HxNick")
                    .with("namechanger.NameChangerConfig", "RandomizeOthers", true)) {
                dungeon(c);
                double[] at = c.scenario().playerPosition();
                bot = dev.testkit.gametest.TestEnemy.named("Nm", "B").at(at[0] - 2, at[1], at[2]).frozen(true)
                        .spawn(c.ctx(), c.server());
                String self = self(c);
                c.waitUntil("NameReplacer paints the own name as HxNick", mc -> {
                    String out = (String) Mod.staticCall("namechanger.NameReplacer", "replace", "hello " + self + "!");
                    return out != null && out.contains("HxNick") && !out.contains(self);
                }, 60);
                c.waitUntil("randomize-others collected the bot player (premise)", mc -> {
                    Object set2 = Mod.field("namechanger.NameChangerFeature", "SEEN_PLAYERS");
                    synchronized (set2) {
                        return !((java.util.Set<String>) set2).isEmpty();
                    }
                }, 80);
                java.util.Set<String> seen = c.onClient(mc -> {
                    Object set2 = Mod.field("namechanger.NameChangerFeature", "SEEN_PLAYERS");
                    synchronized (set2) {
                        return java.util.Set.copyOf((java.util.Set<String>) set2);
                    }
                });
                c.check(seen.stream().noneMatch(n -> n.startsWith("!")), "fake tab columns were collected as players: " + seen);
                c.note("own name -> HxNick in painted text; randomize-others saw " + seen + " (no '!' columns)");
            } finally {
                if (bot != null) {
                    bot.remove();
                }
            }
        });
    }

    /** The Performance HUD's ping, checked in the same client task against the measurement it is meant to show. */
    private static int measured(Session c) {
        int[] v = c.onClient(mc -> new int[]{((Number) Mod.staticCall("lagdisplay.LagDisplayFeature", "ping")).intValue(),
                ((Number) Mod.staticCall("util.PingTracker", "measuredMs")).intValue()});
        c.check(v[0] == v[1], "LagDisplay ping " + v[0] + " vs the measured round trip " + v[1]);
        return v[0];
    }

    // ---- 134 lagdisplay --------------------------------------------------------------------------------------------

    private static void lagDisplay(Session s) {
        s.test("134-hx-lagdisplay-ping", c -> {
            // The ping is a measured round trip (Hypixel never fills in the own tab latency), asked for only while the line shows.
            try (Settings set = new Settings(c).with("lagdisplay.LagDisplayConfig", "Enabled", true)
                    .with("lagdisplay.LagDisplayConfig", "ShowPing", true)) {
                int pongs = c.onClient(mc -> (Integer) Mod.staticCall("util.PingTracker", "pongsReceived"));
                c.waitUntil("a ping of our own answered",
                        mc -> (Integer) Mod.staticCall("util.PingTracker", "pongsReceived") > pongs, 100);
                int ping = measured(c);
                c.check(ping >= 0, "LagDisplay ping " + ping + " after a measured round trip");
                // Fake tab entries with a huge latency are someone else's row, not ours.
                JsonArray entries = new JsonArray();
                for (int i = 0; i < 5; i++) {
                    JsonObject e = new JsonObject();
                    e.addProperty("text", "§r[42] §r§aHxLag" + i + " §r§f(§r§dMage L§r§f)");
                    e.addProperty("latency", 9999);
                    entries.add(e);
                }
                c.hx().call("tab.set", Hx.args("entries", entries));
                c.ctx().waitTicks(10);
                int after = measured(c);
                c.check(after >= 0 && after < 9999, "fake rows with latency 9999 changed the ping to " + after);
                c.note("ping() is the measured round trip (" + ping + " ms); 9999-ms fake rows ignored");
            }
        });
    }
}
