package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.Suggestions;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandSignedPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ServerboundCommandSuggestionPacket;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Mod warpout-reason-1222: {@code /warpout <ign> [reason]} asks the relay (a stub here) and types nothing in the game, so it works
 * for an account in no guild. Judged on the packets the client encoded (WireCapture), on what the server received and on the
 * calls the stub got, never on the mod's own word: one signed-in POST per typed command with the name and the reason as typed,
 * nothing said before the answer, then the relay's line as it is, then how it ended, once. Refused, a relay without the route,
 * no relay at all, and a relay that forgot the request each say so.
 * Mod warpout-autofill-1222 ({@code -suggest}): the names it offers while typing, in their order, with nothing asked of the
 * server; Tab in the real chat box fills one in and Enter asks for that player.
 */
final class HxWarpout1222Cases {

    private static final String CMD = "warpout.WarpOutCommand";
    private static final String CALLS = "relay.RelayCalls";
    private static final String PROP = "killer560.net.warpout-relay";
    private static final String TOKEN = "hx-warpout-token";

    private HxWarpout1222Cases() {
    }

    static void register(Session s) {
        s.test("1222-hx-warpout-command", HxWarpout1222Cases::command);
        s.test("1222-hx-warpout-suggest", HxWarpout1222Cases::suggest);
    }

    private static void capture() {
        WireCapture.describe = p -> p instanceof ServerboundChatCommandPacket cp ? "cmd:" + cp.command()
                : p instanceof ServerboundChatCommandSignedPacket sp ? "cmd:" + sp.command()
                : p instanceof ServerboundCommandSuggestionPacket ? "ask"
                : p instanceof ServerboundChatPacket m ? "chat:" + m.message() : "";
    }

    /** What the chat box offers for {@code line}, in its order. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private static List<String> offered(Session c, String line) {
        return c.onClient(mc -> {
            CommandDispatcher d = mc.getConnection().getCommands();
            List<String> out = new ArrayList<>();
            try {
                ((Suggestions) d.getCompletionSuggestions(d.parse(line, mc.getConnection().getSuggestionsProvider()))
                        .get(5, TimeUnit.SECONDS)).getList().forEach(s -> out.add(s.getText()));
            } catch (Exception e) {
                throw new AssertionError("no suggestions for " + line + ": " + e, e);
            }
            return out;
        });
    }

    private static String chatBox(Session c) {
        return c.onClient(mc -> McCompat.screen(mc) instanceof ChatScreen s && s.getFocused() instanceof EditBox b ? b.getValue() : null);
    }

    @SuppressWarnings("unchecked")
    private static void suggest(Session c) throws IOException {
        String[] tab = {"4LobbyZed", "4lobbyAnn", "1LobbyNick", "2LobbyNpc", "4!Lobby-row"};
        List<UUID> ids = new ArrayList<>();
        UUID best = UUID.fromString("5f1c0a2e-3b4d-4222-8f10-122200000099");
        String cfg = "social.FriendsListConfig", store = "social.BestFriendsStore";
        List<String> friends = c.onClient(mc -> ((List<?>) Mod.call(Mod.cfg(cfg), "friends")).stream()
                .map(f -> (String) Mod.field(f, "name")).toList());
        capture();
        Stub relay = new Stub();
        try {
            relay.on(c);
            c.ctx().runOnClient(mc -> {
                for (String t : tab) {
                    UUID id = UUID.fromString("5f1c0a2e-3b4d-" + t.charAt(0) + "222-8f10-12220000010" + ids.size());
                    ids.add(id);
                    HxKit.tabPlayer(mc, id, t.substring(1));
                }
                Mod.call(Mod.cfg(cfg), "applyRealSync", List.of("LobbyZed", "FriendFay"), false);
                Mod.staticCall(store, "getOrCreate", best, "BestieBob");
            });
            c.hx().chat("\u00a7bPartyPal \u00a7ejoined the party.");
            c.waitUntil("PartyPal in the party", mc -> ((List<?>) Mod.staticCall("leapmenu.PartyTracker", "chatNames")).contains("PartyPal"), 60);
            asks(c, relay, "warpout Steve_01", "{'ign':'Steve_01'}", asked("Steve_01"));

            String me = c.onClient(mc -> mc.getUser().getName());
            WireCapture.start();
            List<String> all = offered(c, "warpout ");
            c.note("/warpout offers " + all);
            List<String> want = List.of(me, "lobbyAnn", "LobbyNick", "LobbyZed", "PartyPal", "FriendFay", "BestieBob", "Steve_01");
            List<String> mine = new ArrayList<>(all);
            mine.retainAll(want);
            c.check(mine.equals(want), "/warpout offers " + mine + ", wanted yours, the lobby, the party, friends, best friends, asked: " + want);
            c.check(all.indexOf(me) == 0, "your own name is not first: " + all);
            c.check(!all.contains("LobbyNpc") && all.stream().noneMatch(n -> n.contains("!")), "an NPC or a tab row is offered: " + all);
            c.check(all.stream().map(n -> n.toLowerCase(Locale.ROOT)).distinct().count() == all.size(), "a name is offered twice: " + all);
            c.check(offered(c, "warpout lob").equals(List.of("lobbyAnn", "LobbyNick", "LobbyZed")), "lob offers " + offered(c, "warpout lob"));
            c.check(offered(c, "warpout LOBBYZ").equals(List.of("LobbyZed")), "LOBBYZ offers " + offered(c, "warpout LOBBYZ"));
            c.check(offered(c, "warpout not-a-name").isEmpty(), "a text no name starts with offers " + offered(c, "warpout not-a-name"));
            c.check(offered(c, "warpout Steve_01 lob").isEmpty(), "the reason is filled in with names: " + offered(c, "warpout Steve_01 lob"));

            // The same in the real chat box: type, Tab, Enter.
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new ChatScreen("", false)));
            c.ctx().waitTicks(3);
            int from = relay.posts.size();
            c.ctx().getInput().typeChars("/warpout lobbyz");
            c.ctx().waitTicks(5);
            c.check("/warpout lobbyz".equals(chatBox(c)), "control: the chat box holds '" + chatBox(c) + "'");
            c.ctx().getInput().pressKey(InputConstants.KEY_TAB);
            c.ctx().waitTicks(3);
            c.check("/warpout LobbyZed".equals(chatBox(c)), "Tab left '" + chatBox(c) + "' in the chat box");
            c.check(wire().isEmpty(), "typing a name put " + wire() + " on the wire");
            c.ctx().getInput().pressKey(InputConstants.KEY_RETURN);
            c.waitUntil("the relay asked for a player", mc -> relay.posts.size() > from, 60);
            c.ctx().waitTicks(15);
            c.check(relay.posts.size() == from + 1 && relay.posts.get(from).equals(json("{'ign':'LobbyZed'}")),
                    "Enter asked the relay " + relay.posts.subList(from, relay.posts.size()) + ", wanted one request for LobbyZed");
            c.check(wire().isEmpty(), "Enter put " + wire() + " on the wire, wanted nothing");
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            c.hx().chat("\u00a7eYou left the party.");
            c.ctx().runOnClient(mc -> {
                McCompat.setScreen(mc, null);
                HxKit.tabGone(mc, ids);
                Mod.call(Mod.cfg(cfg), "applyRealSync", friends, false);
                ((Map<UUID, ?>) Mod.field(store, "RECORDS")).remove(best);
            });
            relay.off(c);
        }
    }

    /** Every chat line and command the client encoded since the capture started. */
    private static List<String> wire() {
        List<String> out = new ArrayList<>();
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (!s.text().isEmpty()) {
                out.add(s.text());
            }
        }
        return out;
    }

    /** Every chat line and command the server received since {@code head}. */
    private static List<String> server(Session c, long head) {
        List<String> out = new ArrayList<>();
        for (JsonObject e : c.hx().events(head, "cmd", "chat")) {
            out.add(e.has("command") ? e.get("command").getAsString() : "chat:" + e.get("text").getAsString());
        }
        return out;
    }

    private static GuiMessage newest(Session c) {
        GuiMessage[] out = new GuiMessage[1];
        c.ctx().runOnClient(mc -> {
            List<GuiMessage> all = HxSplitChat1102Cases.allMessages(mc);
            out[0] = all.isEmpty() ? null : all.get(0);
        });
        return out[0];
    }

    /** The chat lines added after {@code mark} (newest first). Client thread. */
    private static List<String> lines(Minecraft mc, GuiMessage mark) {
        List<String> out = new ArrayList<>();
        for (GuiMessage g : HxSplitChat1102Cases.allMessages(mc)) {
            if (g == mark) {
                break;
            }
            out.add(g.content().getString());
        }
        return out;
    }

    private static List<String> since(Session c, GuiMessage mark) {
        return c.onClient(mc -> lines(mc, mark));
    }

    private static void type(Session c, String command) {
        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(command));
    }

    private static JsonObject json(String body) {
        return JsonParser.parseString(body).getAsJsonObject();
    }

    private static String asked(String ign) {
        return "Asked. " + ign + " gets a party invite from the bridge account in a few seconds and has 60 seconds to accept it.";
    }

    /** The mod's own chat lines after {@code mark}, oldest first. */
    private static List<String> said(Session c, GuiMessage mark) {
        return since(c, mark).stream().filter(l -> l.startsWith("[Warp Out] ")).toList().reversed();
    }

    /** The command asks nobody: no call to the relay, no packet encoded, none at the server, and {@code line} in chat. */
    private static void silent(Session c, Stub relay, String command, String line) {
        long head = c.hx().head();
        GuiMessage mark = newest(c);
        int from = relay.posts.size();
        WireCapture.start();
        type(c, command);
        c.ctx().waitTicks(15);
        List<String> said = said(c, mark);
        c.note("/" + command + " -> wire " + wire() + ", chat " + said);
        c.check(relay.posts.size() == from, "/" + command + " asked the relay " + relay.posts.subList(from, relay.posts.size()));
        c.check(wire().isEmpty() && server(c, head).isEmpty(), "/" + command + " put " + wire() + " on the wire, " + server(c, head) + " at the server");
        c.check(said.size() == 1 && said.get(0).startsWith("[Warp Out] " + line), "/" + command + " printed " + said + ", wanted \"" + line + "\"");
    }

    /**
     * One typed command: exactly one signed-in POST of {@code body}, nothing typed in the game, nothing said while the relay
     * has not answered, then exactly {@code line}.
     */
    private static void asks(Session c, Stub relay, String command, String body, String line) {
        long head = c.hx().head();
        GuiMessage mark = newest(c);
        int from = relay.posts.size();
        relay.gate = new CountDownLatch(1);
        WireCapture.start();
        type(c, command);
        c.waitUntil("a request by /" + command, mc -> relay.posts.size() > from || !wire().isEmpty(), 60);
        c.check(relay.posts.size() > from, "/" + command + " asked the relay nothing and sent the game " + wire());
        c.ctx().waitTicks(10);
        c.check(said(c, mark).isEmpty(), "/" + command + " said " + said(c, mark) + " before the relay answered");
        relay.gate.countDown();
        c.waitUntil("a line in chat", mc -> lines(mc, mark).stream().anyMatch(l -> l.startsWith("[Warp Out] ")), 60);
        c.ctx().waitTicks(5);
        List<JsonObject> got = relay.posts.subList(from, relay.posts.size());
        c.note("/" + command + " -> relay " + got + ", chat " + said(c, mark));
        c.check(got.equals(List.of(json(body))), "/" + command + " asked the relay " + got + ", wanted exactly " + body);
        c.check(relay.tokens.equals(Set.of("Bearer " + TOKEN)), "the calls carry " + relay.tokens);
        c.check(wire().isEmpty() && server(c, head).isEmpty(), "/" + command + " put " + wire() + " on the wire, " + server(c, head) + " at the server");
        c.check(said(c, mark).get(0).equals("[Warp Out] " + line), "/" + command + " printed " + said(c, mark) + ", wanted first \"" + line + "\"");
    }

    /** The relay answers {@code status} and {@code answer}: {@code line} is all that is said, and nobody asks how it ended. */
    private static void refused(Session c, Stub relay, int status, String answer, String line) {
        relay.status = status;
        relay.answer = answer;
        GuiMessage mark = newest(c);
        int polls = relay.polls.size();
        asks(c, relay, "warpout Steve_01 zq", "{'ign':'Steve_01','reason':'zq'}", line);
        c.ctx().waitTicks(30);
        c.check(said(c, mark).size() == 1 && relay.polls.size() == polls, "after HTTP " + status + ": said " + said(c, mark) + ", polled " + relay.polls);
        relay.status = 200;
        relay.answer = null;
    }

    private static void command(Session c) throws IOException {
        capture();
        String label = c.onClient(mc -> mc.getConnection().getServerData().ip);
        Stub relay = new Stub();
        try {
            relay.on(c);
            // Accepted: the relay's own line, then how it ended, asked for until it is over and said once.
            GuiMessage first = newest(c);
            relay.open.add("id1");
            asks(c, relay, "warpout Steve_01", "{'ign':'Steve_01'}", asked("Steve_01"));
            c.waitUntil("a second look at how it ended", mc -> relay.polls.stream().filter("id=id1"::equals).count() >= 2, 100);
            c.check(said(c, first).size() == 1, "said before it was over: " + said(c, first));
            relay.open.clear();
            c.waitUntil("how it ended", mc -> lines(mc, first).contains("[Warp Out] Steve_01 joined the party and was warped out."), 80);
            int done = relay.polls.size();
            c.ctx().waitTicks(50);
            c.check(relay.polls.size() == done && said(c, first).size() == 2, "after the end: " + (relay.polls.size() - done) + " more polls, said " + said(c, first));

            // A bare /warpout and a text that is no Minecraft name ask nobody.
            silent(c, relay, "warpout", "Usage: /warpout <ign> [reason]");
            silent(c, relay, "warpout not-a-name", "That is not a Minecraft name. Usage: /warpout <ign> [reason]");
            silent(c, relay, "warpout SeventeenLetters_ come here", "That is not a Minecraft name. Usage: /warpout <ign> [reason]");

            // With a reason, exactly as typed; two at once, the later one over first.
            GuiMessage both = newest(c);
            relay.open.addAll(List.of("id2", "id3"));
            asks(c, relay, "warpout Steve_01 come to  my lobby, it's \"bugged\" \\o/ \u00e9", "{'ign':'Steve_01','reason':'come to  my lobby, it\\'s \"bugged\" \\\\o/ \u00e9'}",
                    asked("Steve_01") + " Your reason goes to them in a private message.");
            asks(c, relay, "warpout Alex_02", "{'ign':'Alex_02'}", asked("Alex_02"));
            relay.open.remove("id3");
            c.waitUntil("the second one over", mc -> lines(mc, both).contains("[Warp Out] Alex_02 joined the party and was warped out."), 80);
            c.check(said(c, both).size() == 3, "the first one is over too: " + said(c, both));
            relay.open.remove("id2");
            c.waitUntil("the first one over", mc -> lines(mc, both).contains("[Warp Out] Steve_01 joined the party and was warped out."), 80);

            // Refused: the relay's reason and nothing else.
            String link = "Only guild members and players linked to killer560's Discord can use this. Join it, get a code in the mod menu under Discord Link, and type /link with that code in the Discord.";
            refused(c, relay, 403, "{'ok':false,'text':\"" + link + "\"}", link);
            refused(c, relay, 429, "{'ok':false,'text':'You can ask again in 42 s.'}", "You can ask again in 42 s.");
            refused(c, relay, 503, "{'ok':false,'text':'The guild bridge is offline right now.'}", "The guild bridge is offline right now.");
            // A relay without the route, one that fails, and one that forgot the request.
            refused(c, relay, 404, "{'error':'not found'}", "Nothing was asked: the mod's server does not take warp outs from the mod yet. Type !warpout Steve_01 in the guild chat of Killer560s Tavern, or use /warpout in the Discord.");
            refused(c, relay, 500, "<html>", "The mod's server gave no clear answer (relay returned HTTP 500), so nothing may have been asked. If no party invite comes in a few seconds, try again.");
            GuiMessage lost = newest(c);
            relay.gone = true;
            asks(c, relay, "warpout Steve_01", "{'ign':'Steve_01'}", asked("Steve_01"));
            c.waitUntil("the lost request", mc -> lines(mc, lost).contains("[Warp Out] There is no word on how the warp out of Steve_01 ended."), 60);
            relay.gone = false;

            // It asks nothing of the game, so it works off Hypixel too.
            c.ctx().runOnClient(mc -> mc.getConnection().getServerData().ip = "127.0.0.1");
            asks(c, relay, "warpout Steve_01", "{'ign':'Steve_01'}", asked("Steve_01"));
            c.ctx().waitTicks(30);

            // No relay at all.
            GuiMessage down = newest(c);
            relay.server.stop(0);
            WireCapture.start();
            type(c, "warpout Steve_01");
            c.waitUntil("a line without a relay", mc -> lines(mc, down).stream().anyMatch(l -> l.startsWith("[Warp Out] The mod's server gave no clear answer (")), 200);
            c.check(said(c, down).size() == 1 && wire().isEmpty(), "without a relay: said " + said(c, down) + ", wire " + wire());
            c.check(relay.odd.isEmpty(), "calls to nowhere: " + relay.odd);
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            c.ctx().runOnClient(mc -> mc.getConnection().getServerData().ip = label);
            relay.off(c);
        }
    }

    /**
     * The relay's /warpout. A POST answers {@link #status} and {@link #answer} (null: accepted, as "id" and a number) once {@link #gate}
     * is open. GET ?id= answers that it is over, or not yet while {@link #open} holds the id.
     */
    private static final class Stub implements AutoCloseable {
        final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final ExecutorService pool = Executors.newCachedThreadPool();
        final List<JsonObject> posts = new CopyOnWriteArrayList<>();
        final List<String> polls = new CopyOnWriteArrayList<>();
        final List<String> odd = new CopyOnWriteArrayList<>();
        final Set<String> tokens = ConcurrentHashMap.newKeySet();
        final Set<String> open = ConcurrentHashMap.newKeySet();
        final Map<String, String> names = new ConcurrentHashMap<>();
        volatile CountDownLatch gate = new CountDownLatch(0);
        volatile int status = 200;
        volatile String answer;
        volatile boolean gone;

        Stub() throws IOException {
            server.setExecutor(pool);
            server.createContext("/", ex -> {
                try (ex) {
                    String in = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                    tokens.add(String.valueOf(ex.getRequestHeaders().getFirst("Authorization")));
                    int code = 200;
                    String out;
                    if (!ex.getRequestURI().getPath().equals("/warpout")) {
                        odd.add(ex.getRequestMethod() + " " + ex.getRequestURI());
                        code = 404;
                        out = "{}";
                    } else if (ex.getRequestMethod().equals("POST")) {
                        JsonObject body = json(in);
                        String ign = body.get("ign").getAsString();
                        CountDownLatch wait = gate;
                        posts.add(body);
                        wait.await(5, TimeUnit.SECONDS);
                        code = status;
                        out = answer;
                        if (out == null) {
                            String id = "id" + (names.size() + 1);
                            names.put(id, ign);
                            out = "{\"ok\":true,\"id\":\"" + id + "\",\"text\":\"" + asked(ign) + (body.has("reason") ? " Your reason goes to them in a private message." : "") + "\"}";
                        }
                    } else {
                        String id = ex.getRequestURI().getQuery().replace("id=", "");
                        polls.add("id=" + id);
                        code = gone ? 404 : 200;
                        out = gone ? "{\"error\":\"unknown\"}" : open.contains(id) ? "{\"done\":false}"
                                : "{\"done\":true,\"text\":\"" + names.get(id) + " joined the party and was warped out.\"}";
                    }
                    byte[] bytes = out.getBytes(StandardCharsets.UTF_8);
                    ex.sendResponseHeaders(code, bytes.length);
                    ex.getResponseBody().write(bytes);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            server.start();
        }

        void on(Session c) {
            System.setProperty(PROP, "http://127.0.0.1:" + server.getAddress().getPort());
            c.ctx().runOnClient(mc -> Mod.staticCall(CALLS, "setTokenForTest", TOKEN));
        }

        /** Every request over, so no later case hears of one. */
        void off(Session c) {
            open.clear();
            gone = false;
            gate.countDown();
            c.ctx().waitTicks(30);
            c.ctx().runOnClient(mc -> Mod.staticCall(CALLS, "setTokenForTest", (Object) null));
            System.clearProperty(PROP);
            close();
        }

        @Override
        public void close() {
            server.stop(0);
            pool.shutdownNow();
        }
    }
}
