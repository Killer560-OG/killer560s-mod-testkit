package dev.testkit.gametest.logic;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1223-logic-itemlist-oldcache (networth-cosmetic-1222): Hypixel's item list as the Price Tooltip keeps it on disk for 12
 * hours. One that an older version saved a minute ago names no cosmetic item, so the first pass after the update fetches it
 * again; the list saved then is whole and waits out its 12 hours. A server on this PC answers as Hypixel. TEST thread: a pass
 * blocks on the network.
 */
final class ItemListCache1223Cases {
    private static final String DATA = "pricetooltip.PriceData";
    private static final List<String> STATE = List.of("items", "itemsFetchedAt", "pricesFetchedAt", "lastAttemptAt", "lastOtherUseAt");
    private static final String RING = "{\"id\":\"TK_RING\",\"name\":\"Zz Ring\",\"category\":\"ACCESSORY\",\"origin\":\"RIFT\",\"obtainment\":\"Found\"}";
    private static final String SKIN = "{\"id\":\"TK_SKIN\",\"name\":\"Zz Skin\",\"category\":\"COSMETIC\"}";

    private ItemListCache1223Cases() {
    }

    static void oldCache(LogicCase c) throws Exception {
        Path dir = (Path) Mod.field(DATA, "CACHE_DIR");
        Map<Path, byte[]> files = new HashMap<>();
        for (Path p : List.of(dir.resolve("items.json"), dir.resolve("prices.json"))) {
            files.put(p, Files.exists(p) ? Files.readAllBytes(p) : null);
        }
        Map<String, Object> state = new HashMap<>();
        STATE.forEach(f -> state.put(f, Mod.field(DATA, f)));
        AtomicInteger asked = new AtomicInteger();
        HttpServer hypixel = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        hypixel.createContext("/", ex -> {
            boolean list = ex.getRequestURI().getPath().endsWith("/resources/skyblock/items");
            if (list) {
                asked.incrementAndGet();
            }
            byte[] body = (list ? "{\"success\":true,\"items\":[" + RING + "," + SKIN + "]}" : "{}").getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, body.length);
            ex.getResponseBody().write(body);
            ex.close();
        });
        hypixel.start();
        String property = Mod.field("util.ModNet", "PROPERTY_PREFIX") + "hypixel";
        String was = System.getProperty(property);
        try {
            System.setProperty(property, "http://127.0.0.1:" + hypixel.getAddress().getPort());
            Files.createDirectories(dir);
            Files.writeString(dir.resolve("items.json"), "{\"fetchedAt\":" + (System.currentTimeMillis() - 60_000) + ",\"items\":[" + RING + "]}");
            start();
            c.check("the old list serves until the first pass", items().containsKey("TK_RING"), "items " + items().keySet());
            Mod.staticCall(DATA, "maybeRefresh");
            c.eq("an old list saved a minute ago is fetched again by the first pass", 1, asked.get());
            c.check("so the cosmetic items are known", cosmetic(), "items " + items());

            start();
            c.check("the list saved then still knows them after a restart", cosmetic(), "items " + items());
            Mod.staticCall(DATA, "maybeRefresh");
            c.eq("and is not fetched again within its 12 hours", 1, asked.get());
        } finally {
            if (was == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, was);
            }
            hypixel.stop(0);
            state.forEach((f, v) -> Mod.setField(DATA, f, v));
            for (Map.Entry<Path, byte[]> e : files.entrySet()) {
                if (e.getValue() == null) {
                    Files.deleteIfExists(e.getKey());
                } else {
                    Files.write(e.getKey(), e.getValue());
                }
            }
        }
    }

    /** A game start as far as the item list goes: read from disk, a feature wants prices, the prices themselves are fresh. */
    private static void start() {
        long now = System.currentTimeMillis();
        Mod.setField(DATA, "items", Map.of());
        Mod.setField(DATA, "itemsFetchedAt", 0L);
        Mod.setField(DATA, "pricesFetchedAt", now);
        Mod.setField(DATA, "lastAttemptAt", 0L);
        Mod.setField(DATA, "lastOtherUseAt", now);
        Mod.staticCall(DATA, "loadDiskCache");
    }

    private static Map<?, ?> items() {
        return (Map<?, ?>) Mod.field(DATA, "items");
    }

    private static boolean cosmetic() {
        Object skin = items().get("TK_SKIN");
        return skin != null && (Boolean) Mod.call(skin, "cosmetic");
    }
}
