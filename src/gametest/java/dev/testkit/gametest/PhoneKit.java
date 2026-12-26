package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The phone's end of the Phone App (mod phone-app-link-1225), written from its contract: one paired phone attached to the mod in this
 * JVM, or behind any wire its owner sets. The page's own JavaScript client is proven against the mod's crypto outside the game.
 */
public final class PhoneKit {

    public static final String APP = "phonelink.PhoneApp", STORE = "phonelink.PhoneStore", CFG = "phonelink.PhoneConfig", CRYPTO = "phonelink.PhoneCrypto";

    public final byte[] root;
    public final String room;
    /** Everything the game said, and each frame the phone sent, in order. */
    public final List<JsonObject> got = new CopyOnWriteArrayList<>();
    public final List<String> sent = new CopyOnWriteArrayList<>();
    public Consumer<String> to;
    private byte[] nonce, in, out;
    private long inCount, outCount, id;

    public PhoneKit(byte[] root) {
        this.root = root;
        this.room = (String) Mod.staticCall(CRYPTO, "linkRoom", (Object) root);
    }

    public static boolean here() { return Mod.has(APP); }

    /** A phone the mod takes for a paired one, connected and online. Phone App is switched on. */
    @SuppressWarnings("unchecked")
    public static PhoneKit attach(ClientGameTestContext ctx, boolean control, boolean chat) {
        byte[] root = new byte[32];
        new SecureRandom().nextBytes(root);
        PhoneKit p = new PhoneKit(root);
        ctx.runOnClient(mc -> {
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setControl", control);
            Mod.set(CFG, "setChat", chat);
            p.to = (Consumer<String>) Mod.staticCall(APP, "attachForTest", root, (Consumer<String>) p::frame);
        });
        p.hello();
        waitFor(ctx, () -> !p.got.isEmpty(), 100);
        return p;
    }

    /** Off, and the phone and its history gone. */
    public static void clean(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            for (Object p : (List<?>) Mod.staticCall(APP, "paired")) Mod.staticCall(APP, "unpair", Mod.field(p, "id"));
        });
        waitFor(ctx, () -> ((List<?>) Mod.staticCall(APP, "paired")).isEmpty(), 100);
        ctx.runOnClient(mc -> {
            Mod.set(CFG, "setEnabled", false);
            Mod.set(CFG, "setControl", false);
            Mod.set(CFG, "setChat", false);
            Mod.staticCall("macrostop.MacroStop", "release", "testkit"); // a Stop from the phone holds like the Emergency Cancel Key
        });
        ctx.waitTicks(3);
    }

    public static boolean waitFor(ClientGameTestContext ctx, BooleanSupplier ok, int ticks) {
        for (int i = 0; i < ticks && !ok.getAsBoolean(); i++) ctx.waitTick();
        return ok.getAsBoolean();
    }

    private void push(String frame) {
        sent.add(frame);
        to.accept(frame);
    }

    public synchronized void hello() {
        nonce = new byte[16];
        new SecureRandom().nextBytes(nonce);
        push("{\"t\":\"hi\",\"v\":1,\"n\":\"" + b64(nonce) + "\"}");
    }

    /** One frame from the game. */
    public synchronized void frame(String text) {
        JsonObject m = JsonParser.parseString(text).getAsJsonObject();
        if (m.get("t").getAsString().equals("hi")) {
            byte[] salt = (byte[]) Mod.staticCall(CRYPTO, "cat", (Object) new Object[]{unb64(m.get("n").getAsString()), nonce});
            out = (byte[]) Mod.staticCall(CRYPTO, "hkdf", root, salt, "p2c", 32);
            in = (byte[]) Mod.staticCall(CRYPTO, "hkdf", root, salt, "c2p", 32);
            inCount = outCount = 0;
            say(body("sync"));
        } else if (m.get("t").getAsString().equals("m")) {
            long c = m.get("c").getAsLong();
            byte[] plain = (byte[]) Mod.staticCall(CRYPTO, "open", in, c, "k560phone|1|c2p|" + room + "|" + c, unb64(m.get("d").getAsString()));
            if (plain == null || c != inCount + 1) throw new AssertionError("the game's frame " + c + " after " + inCount + " does not open");
            inCount = c;
            got.add(JsonParser.parseString(new String(plain, StandardCharsets.UTF_8)).getAsJsonObject());
        }
    }

    public static JsonObject body(String action, Object... kv) {
        JsonObject o = new JsonObject();
        o.addProperty("a", action);
        for (int i = 0; i < kv.length; i += 2) {
            String k = (String) kv[i];
            if (kv[i + 1] instanceof Boolean b) o.addProperty(k, b);
            else if (kv[i + 1] instanceof Number n) o.addProperty(k, n);
            else o.addProperty(k, (String) kv[i + 1]);
        }
        return o;
    }

    public synchronized void say(JsonObject body) {
        if (!body.has("at")) body.addProperty("at", System.currentTimeMillis());
        long c = ++outCount;
        byte[] d = (byte[]) Mod.staticCall(CRYPTO, "seal", out, c, "k560phone|1|p2c|" + room + "|" + c, body.toString().getBytes(StandardCharsets.UTF_8));
        push("{\"t\":\"m\",\"c\":" + c + ",\"d\":\"" + b64(d) + "\"}");
    }

    public synchronized long act(String action, Object... kv) {
        JsonObject b = body(action, kv);
        b.addProperty("id", ++id);
        say(b);
        return id;
    }

    public JsonObject find(Predicate<JsonObject> p) { return got.stream().filter(p).findFirst().orElse(null); }

    public JsonObject result(long id) { return find(o -> is(o, "result") && o.get("id").getAsLong() == id); }

    public JsonObject confirm(long id) { return find(o -> is(o, "confirm") && o.get("id").getAsLong() == id); }

    /** The result's code, waited for; "none" when none came. */
    public String code(ClientGameTestContext ctx, long id) {
        waitFor(ctx, () -> result(id) != null, 60);
        JsonObject r = result(id);
        return r == null ? "none" : r.get("code").getAsString();
    }

    /** The confirm the game asks for, waited for: its cid, or null. */
    public String cid(ClientGameTestContext ctx, long id) {
        waitFor(ctx, () -> confirm(id) != null || result(id) != null, 60);
        JsonObject c = confirm(id);
        return c == null ? null : c.get("cid").getAsString();
    }

    public static boolean is(JsonObject o, String kind) { return o.get("r").getAsString().equals(kind); }

    /** A section of the state as last told, or null. */
    public com.google.gson.JsonElement state(String section) {
        com.google.gson.JsonElement last = null;
        for (JsonObject o : got) {
            if (is(o, "state") && o.getAsJsonObject("s").has(section)) last = o.getAsJsonObject("s").get(section);
        }
        return last;
    }

    private static String b64(byte[] b) { return (String) Mod.staticCall(CRYPTO, "b64", (Object) b); }

    private static byte[] unb64(String s) { return (byte[]) Mod.staticCall(CRYPTO, "unb64", s); }

}
