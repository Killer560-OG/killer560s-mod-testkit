package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;

import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import static dev.testkit.gametest.hx.HxKit.run;

/** A fake of ModChatDm's /dm socket: records what the mod sends, feeds relay replies into ModChatDm.onMessage. */
final class FakeDm implements WebSocket {
    final List<JsonObject> sent = new CopyOnWriteArrayList<>();

    private static final String DM = "modchat.ModChatDm";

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

    void deliver(String json) {
        try {
            CompletableFuture.runAsync(() -> Mod.staticCall(DM, "onMessage", json)).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new AssertionError("ModChatDm.onMessage failed", e);
        }
    }

    /** A global channel line from {@code from}, as the relay sends it. */
    void chat(String from, String text) {
        JsonObject o = new JsonObject();
        o.addProperty("type", "chat");
        o.addProperty("from", from);
        o.addProperty("text", text);
        deliver(o.toString());
    }

    /** The texts of the chat packets the mod sent. */
    List<String> chats() {
        return sent.stream().filter(p -> p.has("type") && "chat".equals(p.get("type").getAsString()))
                .map(p -> p.get("text").getAsString()).toList();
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
