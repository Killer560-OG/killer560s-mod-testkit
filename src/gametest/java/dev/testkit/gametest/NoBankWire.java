package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** noblink-remove-1225: an old config naming the removed bankless Multi Warp mode, and the tick ends on the wire. */
final class NoBankWire {

    private static final String CFG = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";
    private static final String KEY = "multiWarpNoBlink";

    private static volatile int ticks;
    private static boolean hooked;

    /** Client ticks run while {@link WireCapture} is armed count from here. */
    static void watch(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (!hooked) {
                hooked = true;
                ClientTickEvents.END_CLIENT_TICK.register(c -> ticks += WireCapture.armed() ? 1 : 0);
            }
            ticks = 0;
        });
    }

    /** Tick ends on the wire beyond one a client tick; 2 is the slack of the capture's two edges. */
    static int extraEnds() {
        return (int) WireCapture.snapshot().stream().filter(x -> x.type().equals("minecraft:client_tick_end")).count() - ticks;
    }

    /** Writes the removed mode's key into the saved config and loads it; Multi Warps must stay as it was. */
    static void oldConfig(ClientGameTestContext ctx, boolean value) {
        String bad = ctx.computeOnClient(mc -> {
            Object z = Mod.staticCall("zpew.ZeroPingEtherwarpConfig", "getInstance");
            boolean multi = (Boolean) Mod.call(z, "isMultiWarps");
            Mod.call(z, "save");
            try {
                Path file = (Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "config",
                        new Class<?>[]{String.class}, new Object[]{"killer560smod-zpew.json"});
                JsonObject o = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
                o.addProperty(KEY, value);
                Files.writeString(file, o.toString());
                ModUnderTest.staticCall(CFG, "load");
                z = Mod.staticCall("zpew.ZeroPingEtherwarpConfig", "getInstance");
                boolean after = (Boolean) Mod.call(z, "isMultiWarps");
                return after == multi ? "" : "Multi Warps was " + multi + ", the old config loads as " + after;
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        if (!bad.isEmpty()) {
            throw new AssertionError(bad);
        }
    }

    /** The saved file no longer carries the key. */
    static boolean savesKey(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Mod.call(Mod.staticCall("zpew.ZeroPingEtherwarpConfig", "getInstance"), "save");
            try {
                return Files.readString((Path) ModUnderTest.staticCall("com.killer560.hub.util.ModPaths", "config",
                        new Class<?>[]{String.class}, new Object[]{"killer560smod-zpew.json"})).contains(KEY);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }
}
