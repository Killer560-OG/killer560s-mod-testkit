package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.PhoneKit;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * Phone App paired with the PC (mod phonepair-pc-1226) at the title screen.
 *
 * <pre>
 * 1226-logic-phonelink-pc   the shared key file: an instance's old phones move in with the same key, a removed one stays out, another
 *                           game's changes are picked up; a frame naming another game; the short state; stop.txt; the device list,
 *                           rename, remove; letting a device in, its limits, and one that never came
 * 1226-logic-phonelink-app  the site's own client against this game through a local relay, with a second game beside it: pairing,
 *                           both listed, Stop, a second device let in and removed; SKIP without -PnetOverride=relay=http://127.0.0.1:port,
 *                           TOKEN_SECRET song-e2e-secret-not-real and PHONE_DRIVER (the relay's test/phonemod-driver.mjs)
 * </pre>
 */
final class Phone1226Cases {

    static ClientGameTestContext ctx;
    private static final String SECRET = "song-e2e-secret-not-real";

    private Phone1226Cases() {
    }

    private static Object crypto(String method, Object... args) { return Mod.staticCall(PhoneKit.CRYPTO, method, args); }

    private static byte[] none() { return (byte[]) Mod.field(PhoneKit.CRYPTO, "NONE"); }

    private static String hex(byte[] b) { return HexFormat.of().formatHex(b); }

    private static byte[] random(int n) {
        byte[] b = new byte[n];
        new SecureRandom().nextBytes(b);
        return b;
    }

    private static String deviceId(byte[] root) { return hex((byte[]) crypto("hkdf", root, none(), "id", 8)); }

    private static String room(byte[] root) { return (String) crypto("linkRoom", (Object) root); }

    private static Path keys() { return (Path) Mod.staticCall(PhoneKit.STORE, "file", "keys.txt"); }

    private static JsonObject disk() {
        try {
            return JsonParser.parseString(Files.readString(keys())).getAsJsonObject();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static void write(Path f, String s) {
        try {
            Files.createDirectories(f.getParent());
            Files.writeString(f, s);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject device(byte[] root, String name, long pairedAt, long seenAt) {
        JsonObject o = new JsonObject();
        o.addProperty("name", name);
        o.addProperty("root", hex(root));
        o.addProperty("pairedAt", pairedAt);
        o.addProperty("seenAt", seenAt);
        return o;
    }

    /** A test write on the link's own thread: another game writes under a lock and at once, never into a read or a change here. */
    private static void onLink(Runnable r) {
        java.util.concurrent.CompletableFuture<Void> done = new java.util.concurrent.CompletableFuture<>();
        Mod.staticCall(PhoneKit.APP, "run", (Runnable) () -> {
            try {
                r.run();
                done.complete(null);
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        });
        done.orTimeout(10, TimeUnit.SECONDS).join();
    }

    private static void otherGame(java.util.function.Consumer<JsonObject> change) {
        onLink(() -> {
            JsonObject d = disk();
            change.accept(d);
            write(keys(), d.toString());
        });
    }

    private static List<?> paired() { return (List<?>) Mod.staticCall(PhoneKit.APP, "paired"); }

    private static Object pairedBy(String room) {
        return paired().stream().filter(p -> Mod.field(p, "id").equals(room)).findFirst().orElse(null);
    }

    private static boolean wait(java.util.function.BooleanSupplier ok) { return PhoneKit.waitFor(ctx, ok, 80); }

    private static boolean hasField(String cls, String field) {
        try {
            Mod.field(cls, field);
            return true;
        } catch (AssertionError older) {
            return false;
        }
    }

    /** As a game that just started: nothing read, no shared file. */
    private static void forgetStore() {
        ctx.runOnClient(mc -> {
            Mod.setField(PhoneKit.STORE, "phones", null);
            if (Mod.has("phonelink.PhoneState") && hasField(PhoneKit.STORE, "pc")) Mod.setField(PhoneKit.STORE, "pc", null);
            ((Collection<?>) Mod.field(PhoneKit.STORE, "history")).clear();
            if (hasField(PhoneKit.APP, "ADDED")) ((Collection<?>) Mod.field(PhoneKit.APP, "ADDED")).clear();
            if (hasField(PhoneKit.APP, "USED")) ((Collection<?>) Mod.field(PhoneKit.APP, "USED")).clear();
        });
        try {
            Files.deleteIfExists(keys());
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static JsonObject answer(LogicCase c, PhoneKit p, long id) {
        String code = p.code(ctx, id);
        JsonObject r = p.result(id);
        if (r == null) c.check("an answer to " + id, false, code);
        return r == null ? new JsonObject() : r;
    }

    static void pc(LogicCase c) {
        if (!PhoneKit.here()) {
            c.skip("the shared pairing", "not in this jar");
            return;
        }
        PhoneKit.clean(ctx);
        forgetStore();
        long now = System.currentTimeMillis();
        byte[] mine = random(32), gone = random(32);
        Path old = (Path) Mod.field(PhoneKit.STORE, "FILE");
        JsonObject saved = new JsonObject();
        JsonArray phones = new JsonArray(), history = new JsonArray();
        phones.add(device(mine, "Old", now, now));
        phones.add(device(gone, "Gone", now, now));
        JsonObject line = new JsonObject();
        line.addProperty("what", "warp hub");
        history.add(line);
        saved.add("phones", phones);
        saved.add("history", history);
        write(old, saved.toString());
        write(keys(), "{\"pc\":\"" + hex(random(32)) + "\",\"devices\":[],\"removed\":[\"" + deviceId(gone) + "\"]}");
        try {
            // Migration.
            ctx.runOnClient(mc -> Mod.set(PhoneKit.CFG, "setEnabled", true));
            wait(() -> !paired().isEmpty());
            c.eq("one phone moved, the removed one stayed out", 1, paired().size());
            c.check("in the same room: nobody pairs again", pairedBy(room(mine)) != null, "");
            String file = disk().toString();
            c.check("with the same key, without the removed one", file.contains(hex(mine)) && !file.contains(hex(gone)), "");
            String left = read(old);
            c.check("the old file keeps only the history", !left.contains("phones") && left.contains("warp hub") && !left.contains(hex(mine)), left);

            // The game names itself, and hears only what names it.
            PhoneKit p = PhoneKit.attach(ctx, false, false);
            String game = (String) Mod.field(PhoneKit.APP, "GAME");
            JsonObject named = p.state("game").getAsJsonObject();
            c.eq("the state names this game", game, named.get("id").getAsString());
            c.eq("and this PC", Mod.staticCall(PhoneKit.STORE, "pcId"), named.get("pc").getAsString());
            c.check("by an instance name, not the player's folder", !named.get("inst").getAsString().isEmpty()
                    && !named.get("inst").getAsString().equalsIgnoreCase(Path.of(System.getProperty("user.home")).getFileName().toString()), named.toString());
            long wrong = p.act("history", "g", "0123456789abcdef");
            ctx.waitTicks(20);
            c.check("a message for another game gets nothing done", p.result(wrong) == null, String.valueOf(p.result(wrong)));
            c.eq("one for this game does", "ok", p.code(ctx, p.act("history", "g", game)));
            c.eq("a Stop is done whatever it names", "ok", p.code(ctx, p.act("stop", "g", "0123456789abcdef")));

            // The short state.
            ctx.waitTicks(10);
            int at = p.got.size();
            p.say(PhoneKit.body("sync", "brief", true));
            wait(() -> p.got.stream().skip(at).anyMatch(o -> PhoneKit.is(o, "state")));
            ctx.waitTicks(30);
            Set<?> brief = (Set<?>) Mod.field("phonelink.PhoneState", "BRIEF");
            List<String> told = p.got.stream().skip(at).filter(o -> PhoneKit.is(o, "state")).flatMap(o -> o.getAsJsonObject("s").keySet().stream()).toList();
            c.check("a game not looked at tells only the short state", told.contains("game") && brief.containsAll(told), told.toString());
            int full = p.got.size();
            p.say(PhoneKit.body("sync"));
            wait(() -> p.got.stream().skip(full).anyMatch(o -> PhoneKit.is(o, "state") && !brief.containsAll(o.getAsJsonObject("s").keySet())));
            c.check("the chosen one tells everything", p.got.stream().skip(full).anyMatch(o -> PhoneKit.is(o, "state") && !brief.containsAll(o.getAsJsonObject("s").keySet())), "");

            // The list, a name.
            JsonObject list = answer(c, p, p.act("devices"));
            JsonArray items = list.getAsJsonArray("items");
            c.eq("both devices are listed", 2, items.size());
            c.check("without any key or room", !list.toString().contains(hex(mine)) && !list.toString().contains(p.room) && !list.toString().contains(room(mine)), "");
            String theirs = deviceId(mine);
            c.eq("another device is renamed", "ok", p.code(ctx, p.act("dev.name", "dev", theirs, "name", "Laptop")));
            c.eq("in the list", "Laptop", Mod.field(pairedBy(room(mine)), "name"));
            c.check("and in the file every game reads", disk().toString().contains("Laptop"), "");
            c.eq("a name too long", "args", p.code(ctx, p.act("dev.name", "dev", theirs, "name", "x".repeat(25))));
            c.eq("a device that is not there", "args", p.code(ctx, p.act("dev.name", "dev", "00", "name", "x")));

            // Remove: asks first.
            long rm = p.act("dev.remove", "dev", theirs);
            String cid = p.cid(ctx, rm);
            c.check("a removal asks first", cid != null && paired().size() == 2, String.valueOf(p.result(rm)));
            p.say(PhoneKit.body("confirm", "cid", cid));
            c.eq("confirmed", "ok", p.code(ctx, rm));
            wait(() -> paired().size() == 1);
            c.eq("and gone", 1, paired().size());
            c.check("for every game, and not to come back", disk().getAsJsonArray("removed").toString().contains(theirs) && !disk().toString().contains(hex(mine)), "");

            // Letting devices in.
            Object keys = crypto("keyPair");
            byte[] pub = (byte[]) crypto("rawPublic", keys), n = random(16);
            long add = p.act("dev.add", "pub", (String) crypto("b64", (Object) pub), "n", (String) crypto("b64", (Object) n), "name", "Desk");
            JsonObject added = answer(c, p, add);
            JsonObject dev = added.getAsJsonObject("dev");
            c.check("a device is let in", dev != null, added.toString());
            if (dev == null) return;
            byte[] pubP = (byte[]) crypto("unb64", dev.get("pub").getAsString()), nP = (byte[]) crypto("unb64", dev.get("n").getAsString());
            byte[] t = (byte[]) Mod.staticCall(PhoneKit.CRYPTO, "sha", (Object) new Object[]{"k560phone-dev-v1", pub, n, pubP, nP, dev.get("pc").getAsString()});
            byte[] root = (byte[]) crypto("hkdf", crypto("agree", keys, pubP), t, "root", 32);
            c.check("both sides hold the same new key, not seen yet", pairedBy(room(root)) != null && ((Long) Mod.field(pairedBy(room(root)), "seenAt")) == 0, "");
            c.check("the voucher is not told it", !added.toString().contains(hex(root)), "");
            c.eq("the same device twice", "refused", p.code(ctx, p.act("dev.add", "pub", (String) crypto("b64", (Object) pub), "n", (String) crypto("b64", (Object) n), "name", "Desk")));
            c.eq("a key off the curve", "args", p.code(ctx, p.act("dev.add", "pub", (String) crypto("b64", (Object) random(65)), "n", (String) crypto("b64", (Object) n), "name", "x")));
            for (int i = 0; i < 3; i++) c.eq("another device " + i, "ok", p.code(ctx, letIn(p)));
            c.eq("five now, one more fits", 5, paired().size());
            c.eq("the fifth of the hour", "ok", p.code(ctx, letIn(p)));
            c.eq("six devices at most", "refused", p.code(ctx, letIn(p)));
            ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "unpair", room(root)));
            wait(() -> paired().size() == 5);
            c.eq("five adds an hour at most", "rate", p.code(ctx, letIn(p)));

            // One that never came.
            otherGame(d -> d.getAsJsonArray("devices").forEach(e -> {
                JsonObject o = e.getAsJsonObject();
                if (o.get("seenAt").getAsLong() == 0) o.addProperty("pairedAt", System.currentTimeMillis() - 11 * 60_000);
            }));
            wait(() -> paired().size() == 1);
            c.check("devices let in and never seen are dropped, the seen one stays", paired().size() == 1 && pairedBy(p.room) != null, paired().toString());

            // Another game's changes.
            byte[] other = random(32);
            otherGame(d -> d.getAsJsonArray("devices").add(device(other, "From another game", now, now)));
            wait(() -> pairedBy(room(other)) != null);
            c.check("a device another game let in is here", pairedBy(room(other)) != null, "");
            otherGame(d -> {
                JsonArray keep = new JsonArray();
                for (JsonElement e : d.getAsJsonArray("devices")) {
                    if (!e.getAsJsonObject().get("root").getAsString().equals(hex(p.root))) keep.add(e);
                }
                d.add("devices", keep);
            });
            wait(() -> p.find(o -> PhoneKit.is(o, "unpaired")) != null);
            c.check("one it removed is told and dropped here", p.find(o -> PhoneKit.is(o, "unpaired")) != null && pairedBy(p.room) == null, paired().toString());

            // Stop from another game.
            ctx.waitTicks(30);
            int stops = stops();
            onLink(() -> write(keys().resolveSibling("stop.txt"), System.currentTimeMillis() + " ffffffffffffffff"));
            wait(() -> stops() > stops);
            c.eq("a Stop in another game stops this one", stops + 1, stops());
            onLink(() -> write(keys().resolveSibling("stop.txt"), (System.currentTimeMillis() + 1) + " " + game));
            ctx.waitTicks(45);
            c.eq("its own note does not", stops + 1, stops());

            // The instance's name.
            Path home = Path.of("C:/Users/someone");
            c.eq("a Prism instance", "26.3", instance(Path.of("C:/x/instances/26.3/minecraft"), home));
            c.eq("the vanilla folder", "Minecraft", instance(home.resolve("AppData/Roaming/.minecraft"), home));
            c.eq("a folder of its own", "MyPack", instance(Path.of("D:/games/MyPack"), home));
            c.eq("never the user's name", "Minecraft", instance(home, home));
        } finally {
            PhoneKit.clean(ctx);
        }
    }

    private static String read(Path f) {
        try {
            return Files.readString(f);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static int stops() { return ctx.computeOnClient(mc -> (Integer) Mod.field(PhoneKit.APP, "stops")); }

    private static Object instance(Path dir, Path home) { return Mod.staticCall("phonelink.PhoneState", "instanceName", dir, home); }

    private static long letIn(PhoneKit p) {
        byte[] pub = (byte[]) crypto("rawPublic", crypto("keyPair"));
        return p.act("dev.add", "pub", (String) crypto("b64", (Object) pub), "n", (String) crypto("b64", (Object) random(16)), "name", "Extra");
    }

    static void app(LogicCase c) throws Exception {
        String base = System.getProperty("killer560.net.relay", ""), driver = System.getenv("PHONE_DRIVER");
        if (!PhoneKit.here() || !base.startsWith("http://127.0.0.1") || driver == null) {
            c.skip("the real client", "needs a local relay and PHONE_DRIVER");
            return;
        }
        PhoneKit.clean(ctx);
        forgetStore();
        String body = b64(("{\"uuid\":\"00000000-0000-4000-8000-000000000001\",\"name\":\"Tester\",\"exp\":" + (System.currentTimeMillis() + 3_600_000L) + "}")
                .getBytes(StandardCharsets.UTF_8));
        javax.crypto.Mac mac = javax.crypto.Mac.getInstance("HmacSHA256");
        mac.init(new javax.crypto.spec.SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String token = body + "." + b64(mac.doFinal(body.getBytes(StandardCharsets.US_ASCII)));
        Process node = null;
        try {
            ctx.runOnClient(mc -> {
                Mod.staticCall("relay.RelayCalls", "setTokenForTest", token);
                Mod.set(PhoneKit.CFG, "setEnabled", true);
                Mod.staticCall(PhoneKit.APP, "startPairing");
            });
            PhoneKit.waitFor(ctx, () -> state().equals("CODE"), 400);
            c.eq("the relay took the pairing", "CODE", state());
            ProcessBuilder b = new ProcessBuilder("node", "--no-warnings", driver, base, keys().toString()).redirectErrorStream(true);
            b.environment().put("PHONE_SECRET", SECRET);
            node = b.start();
            Process running = node;
            Thread watchdog = new Thread(() -> {
                try {
                    if (!running.waitFor(150, TimeUnit.SECONDS)) running.destroyForcibly();
                } catch (InterruptedException ignored) {
                    // the case is over
                }
            });
            watchdog.setDaemon(true);
            watchdog.start();
            Writer to = new OutputStreamWriter(node.getOutputStream(), StandardCharsets.UTF_8);
            say(to, String.valueOf(Mod.field(Mod.staticCall(PhoneKit.APP, "pair"), "code")).replace("-", ""));
            boolean finished = false;
            StringBuilder other = new StringBuilder();
            // Read beside the test thread: the client only ticks while this thread lets it.
            java.util.concurrent.LinkedBlockingQueue<String> lines = new java.util.concurrent.LinkedBlockingQueue<>();
            Thread reader = new Thread(() -> {
                try (BufferedReader from = new BufferedReader(new InputStreamReader(running.getInputStream(), StandardCharsets.UTF_8))) {
                    from.lines().forEach(lines::add);
                } catch (IOException | java.io.UncheckedIOException ignored) {
                    // the process was ended
                }
                lines.add("END");
            });
            reader.setDaemon(true);
            reader.start();
            while (true) {
                String l = lines.poll();
                if (l == null) {
                    ctx.waitTick();
                    continue;
                }
                if (l.equals("END")) break;
                if (l.startsWith("PASS  ")) {
                    c.check(l.substring(6), true, "");
                } else if (l.startsWith("FAIL  ")) {
                    c.check(l.substring(6), false, "");
                } else if (l.startsWith("DIGITS ")) {
                    String digits = l.substring(7);
                    PhoneKit.waitFor(ctx, () -> state().equals("DIGITS"), 200);
                    ctx.runOnClient(mc -> Mod.staticCall(PhoneKit.APP, "typeDigits", digits));
                } else if (l.startsWith("SYNC ")) {
                    switch (l.substring(5)) {
                        case "paired" -> {
                            wait(() -> paired().size() == 1);
                            c.eq("the game has one device", 1, paired().size());
                        }
                        case "named" -> c.eq("renamed in the game", "Pocket", Mod.field(paired().getFirst(), "name"));
                        case "let in" -> c.eq("the game has two devices", 2, paired().size());
                        default -> {
                            wait(() -> paired().size() == 1);
                            c.eq("the game has one device again", 1, paired().size());
                        }
                    }
                    say(to, "ok");
                } else if (l.endsWith(" failed") && l.contains(" checks, ")) {
                    finished = true;
                } else if (other.length() < 2000) {
                    other.append(l).append(" | ");
                }
            }
            c.check("the client ran to its end", finished, other.toString());
        } finally {
            if (node != null) node.destroyForcibly();
            PhoneKit.clean(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("relay.RelayCalls", "setTokenForTest", (Object) null));
        }
    }

    private static void say(Writer to, String line) throws IOException {
        to.write(line + "\n");
        to.flush();
    }

    private static String state() { return String.valueOf(Mod.field(Mod.staticCall(PhoneKit.APP, "pair"), "state")); }

    private static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }
}
