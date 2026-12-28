package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Phone App (mod phone-app-link-1225) at the title screen.
 *
 * <pre>
 * 1225-logic-phonelink-pair    pairing: the right digits, one wrong try, a second key, a key off the curve; a channel that refuses
 *                              repeated, renumbered, changed and old-session frames
 * 1225-logic-phonelink-remote  a paired phone against the running feature: the allowlist, the switches, late, confirm (dismissed, used
 *                              twice, timed out, stopped), the rate limit, Stop past all of them, both unpairs, off
 * 1225-logic-phonelink-relay   the same through a real relay (wrangler dev), pairing from the card's button to an answer; SKIP without
 *                              -PnetOverride=relay=http://127.0.0.1:port and TOKEN_SECRET song-e2e-secret-not-real
 * </pre>
 */
final class Phone1225Cases {

    static ClientGameTestContext ctx;
    private static final String PAIRING = "phonelink.PhonePairing", CHANNEL = "phonelink.PhoneChannel";

    private Phone1225Cases() {
    }

    private static Object make(String cls, Object arg) {
        try {
            return Mod.cls(cls).getConstructor(arg.getClass()).newInstance(arg);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject json(Object s) { return s == null ? null : JsonParser.parseString((String) s).getAsJsonObject(); }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    /** What a phone derives, from its own key and what the PC sent: {root, digits}. */
    private static Object[] phoneSide(Object keys, byte[] pub, byte[] n, String code, JsonObject p1, JsonObject p3) {
        byte[] h = Base64.getUrlDecoder().decode(p1.get("h").getAsString()), theirs = Base64.getUrlDecoder().decode(p3.get("pub").getAsString()),
                pn = Base64.getUrlDecoder().decode(p3.get("n").getAsString());
        byte[] z = (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "agree", keys, theirs);
        byte[] t = (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "sha", (Object) new Object[]{"k560phone-pair-v1", code, h, pub, n, theirs, pn});
        return new Object[]{Mod.staticCall(PhoneKit.CRYPTO, "hkdf", z, t, "root", 32), Mod.staticCall(PhoneKit.CRYPTO, "digits", z, t),
                java.util.Arrays.equals(h, (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "sha", (Object) new Object[]{"k560phone-commit-v1", theirs, pn}))};
    }

    static void pair(LogicCase c) {
        if (!PhoneKit.here()) {
            c.skip("Phone App", "not in this jar");
            return;
        }
        for (boolean right : new boolean[]{true, false}) {
            Object p = make(PAIRING, "0123456789");
            Object keys = Mod.staticCall(PhoneKit.CRYPTO, "keyPair");
            byte[] pub = (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "rawPublic", keys), n = new byte[16];
            JsonObject p1 = json(Mod.call(p, "first"));
            JsonObject bad = new JsonObject();
            byte[] off = pub.clone();
            off[64] ^= 1;
            bad.addProperty("pub", b64(off));
            bad.addProperty("n", b64(n));
            c.check("a key that is not on the curve is not answered", Mod.call(p, "answer", bad) == null);
            JsonObject p2 = new JsonObject();
            p2.addProperty("pub", b64(pub));
            p2.addProperty("n", b64(n));
            JsonObject p3 = json(Mod.call(p, "answer", p2));
            c.check("the phone's key is answered", p3 != null);
            c.check("a second key is not answered", Mod.call(p, "answer", p2) == null);
            Object[] mine = phoneSide(keys, pub, n, "0123456789", p1, p3);
            c.eq("the PC's key is the one it committed to", true, mine[2]);
            if (right) {
                c.eq("the phone's digits are taken", true, Mod.call(p, "typed", mine[1]));
                c.check("both sides hold the same key", java.util.Arrays.equals((byte[]) mine[0], (byte[]) Mod.call(p, "root")));
            } else {
                String wrong = String.valueOf(((String) mine[1]).charAt(0) == '1' ? '2' : '1') + ((String) mine[1]).substring(1);
                c.eq("wrong digits are refused", false, Mod.call(p, "typed", wrong));
                c.eq("and the right ones after them too: one try", false, Mod.call(p, "typed", mine[1]));
            }
        }
        // The line itself.
        byte[] root = new byte[32];
        root[0] = 7;
        Object ch = make(CHANNEL, root);
        PhoneKit phone = new PhoneKit(root);
        phone.to = f -> {
            JsonObject m = json(f);
            if (m.get("t").getAsString().equals("hi")) phone.frame((String) Mod.call(ch, "hello", m));
            else phone.got.add(orEmpty(Mod.call(ch, "open", m)));
        };
        c.eq("nothing may be sent before the phone has proven itself", false, Mod.call(ch, "ready"));
        phone.hello();
        c.eq("the phone's first message opens the line", true, Mod.call(ch, "ready"));
        phone.act("history");
        c.eq("a message is read", "history", phone.got.getLast().get("a").getAsString());
        JsonObject last = json(phone.sent.getLast());
        c.check("the same frame again is refused", Mod.call(ch, "open", last) == null);
        JsonObject next = last.deepCopy();
        next.addProperty("c", last.get("c").getAsLong() + 1);
        c.check("the same frame under the next number is refused", Mod.call(ch, "open", next) == null);
        List<String> old = List.copyOf(phone.sent);
        int read = 0;
        Mod.call(ch, "hello", json(old.getFirst()));
        for (String f : old.subList(1, old.size())) {
            if (Mod.call(ch, "open", json(f)) != null) read++;
        }
        c.eq("the whole recorded session played again does nothing", 0, read);
        phone.act("name", "name", "x");
        c.eq("and did not break the real line", "name", phone.got.getLast().get("a").getAsString());
    }

    private static JsonObject orEmpty(Object o) { return o == null ? new JsonObject() : (JsonObject) o; }

    static void remote(LogicCase c) {
        if (!PhoneKit.here()) {
            c.skip("Phone App", "not in this jar");
            return;
        }
        Object enabledDefault = ctx.computeOnClient(mc -> Mod.get(PhoneKit.CFG, "isEnabled"));
        c.eq("the card is off by default", false, enabledDefault);
        PhoneKit.clean(ctx);
        String flipCfg = "ahflip.AhFlipConfig";
        boolean cheat = Mod.isCheat();
        long[] undercut = {0};
        try {
            PhoneKit p = PhoneKit.attach(ctx, false, false);
            c.check("the state came", p.state("where") != null && p.state("can") != null, String.valueOf(p.got));
            c.eq("at the title screen the game is not online", false, p.state("where").getAsJsonObject().get("online").getAsBoolean());
            String all = p.got.toString(), home = System.getProperty("user.home"), token = ctx.computeOnClient(mc -> mc.getUser().getAccessToken());
            c.check("no path, account id, session token or key in the state", !all.contains(home) && !all.contains(home.replace("\\", "\\\\"))
                    && (token.length() < 8 || !all.contains(token)) && !all.contains(p.room)
                    && !all.contains(ctx.computeOnClient(mc -> mc.getUser().getProfileId().toString())), "");

            // Nothing that is not on the list, and nothing while the switch is off.
            c.eq("a made-up action", "unknown", p.code(ctx, p.act("exec", "cmd", "op Someone")));
            c.eq("a macro name as an action", "unknown", p.code(ctx, p.act("autoroutes.start")));
            c.eq("a warp with Phone Can Control off", "off", p.code(ctx, p.act("warp", "to", "hub")));
            c.eq("chat with its switch off", cheat ? "off" : "build", p.code(ctx, p.act("chat", "to", "all", "text", "hi")));
            c.eq("Stop works with it off", "ok", p.code(ctx, p.act("stop")));
            c.check("the phone is told what it may do", !p.state("can").toString().contains("warp") && p.state("can").toString().contains("stop"),
                    p.state("can").toString());

            // The same frame twice does nothing the second time.
            int before = p.got.size();
            p.to.accept(p.sent.getLast());
            ctx.waitTicks(5);
            c.eq("a repeated frame gets no answer", 0L, p.got.stream().skip(before).filter(o -> PhoneKit.is(o, "result")).count());

            JsonObject late = PhoneKit.body("history", "id", 900, "at", System.currentTimeMillis() - 31_000);
            p.say(late);
            c.eq("31 s old", "late", p.code(ctx, 900));
            p.say(PhoneKit.body("stop", "id", 901, "at", System.currentTimeMillis() - 31_000));
            c.eq("a Stop is never too late", "ok", p.code(ctx, 901));

            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setControl", true));
            c.eq("a warp outside a server", "notingame", p.code(ctx, p.act("warp", "to", "hub")));
            c.eq("a name with colors and line ends", "ok", p.code(ctx, p.act("name", "name", "\u00a7cMy\n Phone")));
            c.eq("the card shows it cleaned", "cMy Phone", ctx.computeOnClient(mc -> Mod.field(((List<?>) Mod.staticCall(PhoneKit.APP, "paired")).getFirst(), "name")));
            c.eq("25 letters", "args", p.code(ctx, p.act("name", "name", "x".repeat(25))));

            if (cheat) {
                undercut[0] = ctx.computeOnClient(mc -> ((Number) Mod.get(flipCfg, "getUndercutTenths")).longValue());
                long to = undercut[0] == 20 ? 30 : 20;
                c.eq("a setting that is not on the list", "args", p.code(ctx, p.act("flip.set", "k", "hub.webhook", "v", 1)));
                c.eq("a value past its end", "args", p.code(ctx, p.act("flip.set", "k", "ah.undercut", "v", 1_000_000)));
                c.eq("a text for a number", "args", p.code(ctx, p.act("flip.set", "k", "ah.undercut", "v", "20")));
                c.eq("half a step", "args", p.code(ctx, p.act("flip.set", "k", "ah.undercut", "v", 20.5)));
                c.eq("a flipper that is off is not started", "off", p.code(ctx, p.act("flip.start", "side", "bazaar")));
                long id = p.act("flip.set", "k", "ah.undercut", "v", to);
                String cid = p.cid(ctx, id);
                c.check("a change asks first", cid != null && p.result(id) == null, String.valueOf(p.result(id)));
                c.eq("nothing changed before the confirm", undercut[0], undercut());
                p.say(PhoneKit.body("dismiss", "cid", cid));
                c.eq("dismissed", "dismissed", p.code(ctx, id));
                p.say(PhoneKit.body("confirm", "cid", cid));
                ctx.waitTicks(5);
                c.eq("a confirm after the dismiss does nothing", undercut[0], undercut());

                id = p.act("flip.set", "k", "ah.undercut", "v", to);
                cid = p.cid(ctx, id);
                p.say(PhoneKit.body("confirm", "cid", cid));
                c.eq("confirmed", "ok", p.code(ctx, id));
                c.eq("the setting changed", to, undercut());
                ctx.runOnClient(mc -> Mod.set(flipCfg, "setUndercutTenths", (int) undercut[0]));
                p.say(PhoneKit.body("confirm", "cid", cid));
                ctx.waitTicks(5);
                c.eq("one confirm runs once", undercut[0], undercut());

                id = p.act("flip.set", "k", "ah.undercut", "v", to);
                cid = p.cid(ctx, id);
                long stop = p.act("stop");
                c.eq("Stop answers", "ok", p.code(ctx, stop));
                c.eq("Stop drops what waits for a confirm", "stopped", p.code(ctx, id));
                p.say(PhoneKit.body("confirm", "cid", cid));
                ctx.waitTicks(5);
                c.eq("its confirm does nothing any more", undercut[0], undercut());

                id = p.act("flip.set", "k", "ah.undercut", "v", to);
                cid = p.cid(ctx, id);
                long left = p.confirm(id).get("until").getAsLong() - System.currentTimeMillis();
                c.check("a confirm waits 30 s", left > 25_000 && left <= 30_000, left + " ms");
                runOut();
                c.eq("a confirm nobody pressed runs out", "expired", p.code(ctx, id));
                p.say(PhoneKit.body("confirm", "cid", cid));
                ctx.waitTicks(5);
                c.eq("and does nothing after that", undercut[0], undercut());
            }
            long h = p.act("history");
            c.eq("the history", "ok", p.code(ctx, h));
            JsonArray items = p.result(h).getAsJsonArray("items");
            c.check("the history has the actions", items.size() > 3 && items.toString().contains("Stop Everything"), items.toString());
            c.check("no key in the history", !items.toString().contains(java.util.HexFormat.of().formatHex(p.root)), "");
            if (cheat) {
                // A chat line's words are in no record of the PC's; removing the last phone empties the history.
                ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setChat", true));
                p.code(ctx, p.act("chat", "to", "all", "text", "plsecretwords"));
                h = p.act("history");
                p.code(ctx, h);
                String said = p.result(h).getAsJsonArray("items").toString();
                c.check("the history names the chat line's channel only", said.contains("chat all") && !said.contains("plsecretwords"), said);
                ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "unpair", p.room));
                PhoneKit.waitFor(ctx, () -> paired() == 0, 40);
                c.eq("no phone left: no history", 0, ((JsonArray) ctx.computeOnClient(mc -> Mod.staticCall(PhoneKit.STORE, "history"))).size());
            }

            // A flood: the 31st waits, a Stop still runs. (A second phone, so the first one's minute does not count.)
            PhoneKit.clean(ctx);
            PhoneKit q = PhoneKit.attach(ctx, true, false);
            Consumer<String> to = q.to;
            long first = 0;
            for (int i = 0; i < 32; i++) {
                long n = q.act("exec");
                if (i == 0) first = n;
            }
            long f = first;
            c.eq("the 30th action is looked at", "unknown", q.code(ctx, f + 29));
            c.eq("the 31st is too many", "rate", q.code(ctx, f + 30));
            int stops = ctx.computeOnClient(mc -> (Integer) Mod.staticField(PhoneKit.APP, "stops"));
            q.act("stop");
            PhoneKit.waitFor(ctx, () -> (Integer) Mod.staticField(PhoneKit.APP, "stops") > stops, 40);
            c.eq("Stop runs past the limit", stops + 1, Mod.staticField(PhoneKit.APP, "stops"));

            // Unpaired by the phone, then by the card.
            PhoneKit.clean(ctx);
            PhoneKit u = PhoneKit.attach(ctx, true, false);
            c.eq("the phone unpairs itself", "ok", u.code(ctx, u.act("unpair")));
            PhoneKit.waitFor(ctx, () -> paired() == 0, 40);
            c.eq("its key is gone", 0, paired());
            int heard = u.got.size();
            u.act("history");
            u.hello();
            ctx.waitTicks(10);
            c.eq("nothing it sends is heard any more", heard, (int) u.got.stream().filter(o -> !PhoneKit.is(o, "unpaired")).count()
                    + (int) u.got.stream().limit(heard).filter(o -> PhoneKit.is(o, "unpaired")).count());

            PhoneKit w = PhoneKit.attach(ctx, true, false);
            ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "unpair", w.room));
            PhoneKit.waitFor(ctx, () -> w.find(o -> PhoneKit.is(o, "unpaired")) != null, 40);
            c.check("Unpair on the card tells the phone", w.find(o -> PhoneKit.is(o, "unpaired")) != null, "");
            c.eq("and removes it", 0, paired());

            PhoneKit z = PhoneKit.attach(ctx, true, false);
            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setEnabled", false));
            ctx.waitTicks(5);
            int n = z.got.size();
            z.act("history");
            ctx.waitTicks(25);
            c.eq("off: nothing is heard or told", n, z.got.size());
        } finally {
            if (cheat) ctx.runOnClient(mc -> {
                Mod.set(flipCfg, "setUndercutTenths", (int) undercut[0]);
                Mod.call(Mod.cfg(flipCfg), "save");
            });
            PhoneKit.clean(ctx);
        }
    }

    /** Puts every waiting confirm's end in the past, on the feature's own thread: its once-a-second sweep does the rest. */
    private static void runOut() {
        try {
            ((ExecutorService) Mod.staticField(PhoneKit.APP, "IO")).submit(() -> {
                for (Object link : ((java.util.Map<?, ?>) Mod.staticField(PhoneKit.APP, "LINKS")).values()) {
                    @SuppressWarnings("unchecked")
                    java.util.Map<String, Object> confirms = (java.util.Map<String, Object>) Mod.field(link, "confirms");
                    confirms.replaceAll((cid, was) -> endedNow(was));
                }
            }).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("could not end the confirms", e);
        }
    }

    private static Object endedNow(Object confirm) {
        try {
            var make = confirm.getClass().getDeclaredConstructors()[0];
            make.setAccessible(true);
            return make.newInstance(Mod.field(confirm, "id"), Mod.field(confirm, "action"), Mod.field(confirm, "args"),
                    System.currentTimeMillis() - 1);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static long undercut() {
        return ctx.computeOnClient(mc -> ((Number) Mod.get("ahflip.AhFlipConfig", "getUndercutTenths")).longValue());
    }

    private static int paired() { return ((List<?>) Mod.staticCall(PhoneKit.APP, "paired")).size(); }

    private static Object pairNow(String part) { return Mod.field(Mod.staticCall(PhoneKit.APP, "pair"), part); }

    private static String state() { return String.valueOf(pairNow("state")); }

    /** The page's socket: its Origin, no token. */
    private static WebSocket phoneSocket(String base, String kind, String room, Consumer<String> heard) throws Exception {
        StringBuilder part = new StringBuilder();
        return HttpClient.newHttpClient().newWebSocketBuilder().header("Origin", "https://killer560smod.pages.dev")
                .buildAsync(URI.create(base.replaceFirst("^http", "ws") + "/phone/ws?role=phone&kind=" + kind + "&room=" + room), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
                        part.append(data);
                        if (last) {
                            String s = part.toString();
                            part.setLength(0);
                            heard.accept(s);
                        }
                        ws.request(1);
                        return null;
                    }
                }).get(15, TimeUnit.SECONDS);
    }

    static void relay(LogicCase c) throws Exception {
        String base = System.getProperty("killer560.net.relay", "");
        if (!PhoneKit.here() || !base.startsWith("http://127.0.0.1")) {
            c.skip("the round trip", "needs a local relay");
            return;
        }
        PhoneKit.clean(ctx);
        String body = b64(("{\"uuid\":\"00000000-0000-4000-8000-000000000001\",\"name\":\"Tester\",\"exp\":" + (System.currentTimeMillis() + 3_600_000L) + "}")
                .getBytes(StandardCharsets.UTF_8));
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec("song-e2e-secret-not-real".getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String token = body + "." + b64(mac.doFinal(body.getBytes(StandardCharsets.US_ASCII)));
        WebSocket ws = null;
        try {
            ctx.runOnClient(mc -> {
                Mod.staticCall("relay.RelayCalls", "setTokenForTest", token);
                Mod.set(PhoneKit.CFG, "setEnabled", true);
                Mod.staticCall(PhoneKit.APP, "startPairing");
            });
            PhoneKit.waitFor(ctx, () -> state().equals("CODE"), 400);
            c.eq("the relay took the pairing", "CODE", state());
            String code = String.valueOf(pairNow("code")).replace("-", "");
            c.eq("a code of 10", 10, code.length());

            Object keys = Mod.staticCall(PhoneKit.CRYPTO, "keyPair");
            byte[] pub = (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "rawPublic", keys), n = new byte[16];
            n[3] = 9;
            JsonObject[] seen = new JsonObject[4];
            Consumer<String> heard = t -> {
                JsonObject m = json(t);
                switch (m.get("t").getAsString()) {
                    case "p1" -> seen[0] = m;
                    case "p3" -> seen[1] = m;
                    case "p4" -> seen[2] = m;
                    default -> {
                    }
                }
            };
            ws = phoneSocket(base, "pair", (String) Mod.staticCall(PhoneKit.CRYPTO, "pairRoom", code), heard);
            PhoneKit.waitFor(ctx, () -> seen[0] != null, 200);
            c.check("the mod's commitment came through", seen[0] != null, "");
            ws.sendText("{\"t\":\"p2\",\"v\":1,\"pub\":\"" + b64(pub) + "\",\"n\":\"" + b64(n) + "\"}", true).get(5, TimeUnit.SECONDS);
            PhoneKit.waitFor(ctx, () -> seen[1] != null && state().equals("DIGITS"), 200);
            c.eq("the card asks for the numbers", "DIGITS", state());
            Object[] mine = phoneSide(keys, pub, n, code, seen[0], seen[1]);
            ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "typeDigits", mine[1]));
            PhoneKit.waitFor(ctx, () -> seen[2] != null && paired() == 1, 200);
            c.check("the phone is paired on both sides", seen[2] != null && paired() == 1, state());

            PhoneKit phone = new PhoneKit((byte[]) mine[0]);
            WebSocket[] link = new WebSocket[1];
            phone.to = f -> link[0].sendText(f, true).join();
            java.util.concurrent.ExecutorService one = java.util.concurrent.Executors.newSingleThreadExecutor();
            link[0] = ws = phoneSocket(base, "link", phone.room, t -> one.execute(() -> {
                JsonElement kind = json(t).get("t");
                if (kind.getAsString().equals("peer")) {
                    if (json(t).get("on").getAsBoolean() && link[0] != null) phone.hello();
                } else {
                    phone.frame(t);
                }
            }));
            if (!PhoneKit.waitFor(ctx, () -> phone.state("where") != null, 60)) phone.hello();
            PhoneKit.waitFor(ctx, () -> phone.state("where") != null, 400);
            c.check("the state came through the relay", phone.state("where") != null, String.valueOf(phone.got));
            c.eq("an answer came through the relay", "ok", phone.code(ctx, phone.act("stop")));
            c.eq("an action that is not on the list", "unknown", phone.code(ctx, phone.act("exec")));
            ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "unpair", phone.room));
            PhoneKit.waitFor(ctx, () -> phone.find(o -> PhoneKit.is(o, "unpaired")) != null, 100);
            c.check("Unpair reached the phone before the line closed", phone.find(o -> PhoneKit.is(o, "unpaired")) != null, "");
            one.shutdown();
        } finally {
            if (ws != null) ws.abort();
            PhoneKit.clean(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("relay.RelayCalls", "setTokenForTest", (Object) null));
        }
    }
}
