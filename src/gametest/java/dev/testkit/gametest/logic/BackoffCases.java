package dev.testkit.gametest.logic;

import com.mojang.blaze3d.systems.RenderSystem;
import com.sun.net.httpserver.HttpServer;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** A download that keeps failing is asked for ever later. */
final class BackoffCases {

    private static final long OLD_MS = 16 * 60_000L;

    private BackoffCases() {
    }

    // ---- the shared downloads ----------------------------------------------------------------------------------

    static int asked(String url) {
        return (int) asked().stream().filter(url::equals).count();
    }

    @SuppressWarnings("unchecked")
    private static List<String> asked() {
        return (List<String>) Mod.staticCall("util.ModNet", "attemptsForTest");
    }

    static void forgetAsked() {
        Mod.staticCall("util.ModNet", "clearAttemptsForTest");
    }

    static boolean await(BooleanSupplier done, long ms) throws InterruptedException {
        long end = System.currentTimeMillis() + ms;
        while (!done.getAsBoolean() && System.currentTimeMillis() < end) {
            if (RenderSystem.isOnRenderThread()) { // Minecraft.getInstance() throws on the test thread
                LogicCase.waitUntil(System.currentTimeMillis() + 20); // keeps the window answering
            } else {
                Thread.sleep(20);
            }
        }
        return done.getAsBoolean();
    }

    /** A local Hypixel, Skyblocker and Coflnet: 503 to every path that starts with a part of {@link #down}. */
    private static final class Fake implements AutoCloseable {
        private static final List<String> SERVICES = List.of("hypixel", "hysky", "coflnet");
        final Map<String, Integer> hits = new ConcurrentHashMap<>();
        volatile List<String> down = List.of();
        private final Map<String, String> before = new ConcurrentHashMap<>();
        private final HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);

        Fake(Map<String, String> bodies) throws IOException {
            server.createContext("/", x -> {
                String path = x.getRequestURI().getPath();
                hits.merge(path, 1, Integer::sum);
                String body = down.stream().anyMatch(path::startsWith) ? null : bodies.get(path);
                byte[] out = (body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8);
                x.sendResponseHeaders(body == null ? 503 : 200, out.length);
                x.getResponseBody().write(out);
                x.close();
            });
            server.start();
            for (String s : SERVICES) {
                String old = System.setProperty("killer560.net." + s, "http://127.0.0.1:" + server.getAddress().getPort() + "/" + s);
                if (old != null) {
                    before.put(s, old);
                }
            }
        }

        int hits(String path) {
            return hits.getOrDefault(path, 0);
        }

        @Override
        public void close() {
            for (String s : SERVICES) {
                if (before.containsKey(s)) {
                    System.setProperty("killer560.net." + s, before.get(s));
                } else {
                    System.clearProperty("killer560.net." + s);
                }
            }
            server.stop(0);
        }
    }

    private static final String ITEMS = "/hypixel/v2/resources/skyblock/items";
    private static final String BAZAAR = "/hypixel/v2/skyblock/bazaar";

    static void backoffPrices(LogicCase c) throws Exception {
        String data = "pricetooltip.PriceData";
        Map<String, String> bodies = Map.of(
                ITEMS, "{\"success\":true,\"items\":[{\"id\":\"STABBOOT\",\"name\":\"Stabboot\",\"material\":\"STONE\",\"npc_sell_price\":5}]}",
                BAZAAR, "{\"success\":true,\"products\":{\"STABBOOT\":{\"quick_status\":{\"buyPrice\":2,\"sellPrice\":1}}}}",
                "/hysky/api/auctions/lowestbins", "{\"STABBOOT\":7}", "/hysky/api/auctions/lowestbins/average", "{\"STABBOOT\":7}");
        AtomicBoolean started = (AtomicBoolean) Mod.field(data, "started");
        boolean wasStarted = started.getAndSet(true); // its own loop stays out of the case
        Map<Path, byte[]> cache = new HashMap<>();
        for (String name : List.of("items.json", "prices.json")) {
            Path file = ((Path) Mod.field(data, "CACHE_DIR")).resolve(name);
            cache.put(file, Files.exists(file) ? Files.readAllBytes(file) : null);
        }
        try (Fake fake = new Fake(bodies)) {
            Mod.staticCall(data, "clearForTest");
            Mod.setField(data, "lastOtherUseAt", System.currentTimeMillis()); // something shows prices
            fake.down = List.of(ITEMS);
            Mod.staticCall(data, "maybeRefresh");
            c.eq("asked for at first: items, prices", List.of(1, 1), List.of(fake.hits(ITEMS), fake.hits(BAZAAR)));
            due(data);
            Mod.staticCall(data, "maybeRefresh");
            c.eq("the items resource is down, so it is asked again", 2, fake.hits(ITEMS));
            c.eq("... and prices that have just landed are not", 1, fake.hits(BAZAAR));
            if (!c.check("each part keeps its own wait", field(data, "ITEMS") != null, "one wait for both")) {
                return;
            }
            c.eq("seconds to the next try of the items after 2, 3, .. failures", List.of(120L, 240L, 480L, 960L, 1920L, 3600L, 3600L),
                    waits(data, "ITEMS", 7));
            int items = fake.hits(ITEMS);
            Mod.staticCall(data, "maybeRefresh");
            c.eq("requests before that wait is over", List.of(items, 1), List.of(fake.hits(ITEMS), fake.hits(BAZAAR)));
            c.check("the tab says what failed", String.valueOf(Mod.staticCall(data, "lastError")).contains("items"),
                    String.valueOf(Mod.staticCall(data, "lastError")));

            fake.down = List.of(BAZAAR, "/hysky", "/coflnet");
            due(data);
            Mod.staticCall(data, "maybeRefresh");
            c.eq("the items come back", 1, ((Map<?, ?>) Mod.staticCall(data, "items")).size());
            c.eq("... and nothing has failed any more", null, Mod.staticCall(data, "lastError"));
            Mod.setField(data, "pricesFetchedAt", 0L);
            Mod.staticCall(data, "maybeRefresh");
            long period = ((Number) Mod.get("pricetooltip.PriceTooltipConfig", "getRefreshMinutes")).longValue() * 60;
            List<Long> want = new ArrayList<>();
            for (long s = 60; want.size() < 6; s *= 2) {
                want.add(Math.min(s, period));
            }
            c.eq("seconds to the next try of the prices after 1, 2, .. failures, up to the refresh period", want, waits(data, "PRICES", 6));
            c.eq("the items were not asked for meanwhile", items + 1, fake.hits(ITEMS));
            c.note("asked: " + fake.hits);
        } finally {
            Mod.staticCall(data, "clearForTest");
            Mod.setField(data, "lastOtherUseAt", 0L);
            started.set(wasStarted);
            for (Map.Entry<Path, byte[]> e : cache.entrySet()) { // the prices above are not real
                if (e.getValue() == null) {
                    Files.deleteIfExists(e.getKey());
                } else {
                    Files.write(e.getKey(), e.getValue());
                }
            }
        }
    }

    /** The current wait of one part of the Price Tooltip's data in seconds, then the one after each further try. */
    private static List<Long> waits(String data, String part, int count) {
        List<Long> out = new ArrayList<>();
        while (out.size() < count) {
            if (!out.isEmpty()) {
                due(data);
                Mod.staticCall(data, "maybeRefresh");
            }
            out.add(secondsTo((Long) Mod.field(Mod.field(data, part), "retryAt")));
        }
        return out;
    }

    /** The Price Tooltip's wait after a failure is over. */
    static void due(String data) {
        if (field(data, "ITEMS") == null) {
            Mod.setField(data, "lastAttemptAt", 0L);
            return;
        }
        Mod.setField(Mod.field(data, "ITEMS"), "retryAt", 0L);
        Mod.setField(Mod.field(data, "PRICES"), "retryAt", 0L);
    }

    static void backoffLists(LogicCase c) throws Exception {
        List<Object> waits = new ArrayList<>();
        for (int failures : new int[]{0, 1, 2, 3, 7, 1000}) {
            waits.add(c.noThrow("the wait after " + failures + " failures", () -> Mod.staticCall("util.Backoff", "ms", failures, 100L, 5_000L)));
        }
        c.eq("the wait after 0, 1, 2, 3, 7 and 1000 failures", List.<Object>of(100L, 100L, 200L, 400L, 5_000L, 5_000L), waits);

        String catalog = "accadvisor.AccessoryCatalog";
        boolean loaded = (Boolean) Mod.field(catalog, "familiesLoaded");
        Mod.setField(catalog, "familiesLoaded", false);
        reset(catalog, "familiesFailed", "familiesRetryAt");
        try {
            tries(c, "the Accessory Advisor's upgrade list", "https://raw.githubusercontent.com/NotEnoughUpdates/NotEnoughUpdates-REPO/master/constants/misc.json",
                    catalog, "familiesRetryAt", "familiesTriedAt", 60, () -> Mod.staticCall(catalog, "loadFamilies"),
                    () -> !(Boolean) Mod.field(catalog, "familiesLoading"));
        } finally {
            Mod.setField(catalog, "familiesLoaded", loaded);
            reset(catalog, "familiesFailed", "familiesRetryAt");
        }

        String items = "itembrowser.SkyblockItemRepository";
        Mod.setField("pricetooltip.PriceData", "lastUseAt", 0L); // its loop asks for the same list
        Mod.setField("pricetooltip.PriceData", "lastOtherUseAt", 0L);
        Object fetchedAt = Mod.field(items, "lastFetchAtMs");
        Mod.staticCall(items, "getItems"); // reads the disk cache now, not in the middle of the count
        await(() -> !((AtomicBoolean) Mod.field(items, "refreshing")).get(), 5_000);
        reset(items, "failures", "retryAtMs");
        try {
            tries(c, "the Item Browser's catalog", "https://api.hypixel.net/v2/resources/skyblock/items", items, "retryAtMs",
                    "lastAttemptAtMs", 300, () -> {
                        Mod.setField(items, "lastFetchAtMs", 0L); // out of date
                        Mod.staticCall(items, "getItems");
                    }, () -> !((AtomicBoolean) Mod.field(items, "refreshing")).get());
        } finally {
            Mod.setField(items, "lastFetchAtMs", fetchedAt);
            reset(items, "failures", "retryAtMs");
        }
    }

    /**
     * Three tries in a row fail (the test game is offline), then the time since the third is planted: at the first wait
     * nothing may be asked, at four times that it is asked again.
     *
     * @param next where the mod keeps when the next try may start; {@code last}, on an older mod: when the last one did
     */
    private static void tries(LogicCase c, String what, String url, String cls, String next, String last, long firstSeconds, Runnable ask,
            BooleanSupplier over) throws Exception {
        boolean older = field(cls, next) == null;
        String at = older ? last : next;
        forgetAsked();
        for (int i = 0; i < 3; i++) {
            Mod.setField(cls, at, 0L);
            ask.run();
            await(over, 5_000);
        }
        c.eq("requests for " + what + " in three due tries", 3, asked(url));
        for (int i = 0; i < 20; i++) {
            ask.run();
        }
        c.eq("... and in the next frames", 3, asked(url));
        Mod.setField(cls, at, (Long) Mod.field(cls, at) - (firstSeconds + 1) * 1000);
        ask.run();
        await(over, 5_000);
        c.eq("... " + firstSeconds + " s after the third failure", 3, asked(url));
        if (older) {
            return;
        }
        Mod.setField(cls, at, (Long) Mod.field(cls, at) - 3 * firstSeconds * 1000);
        ask.run();
        await(over, 5_000);
        c.eq("... " + 4 * firstSeconds + " s after it", 4, asked(url));
        long longest = 0;
        for (int i = 0; i < 8; i++) {
            Mod.setField(cls, at, 0L);
            ask.run();
            await(over, 5_000);
            longest = secondsTo((Long) Mod.field(cls, at));
        }
        c.eq("the longest wait in seconds", 3_600L, longest);
    }

    private static void reset(String cls, String failures, String next) {
        if (field(cls, next) != null) {
            Mod.setField(cls, failures, 0);
            Mod.setField(cls, next, 0L);
        }
    }

    /** Whole seconds until {@code atMs}, rounded over the moment since it was set. */
    private static long secondsTo(long atMs) {
        return Math.round((atMs - System.currentTimeMillis()) / 10_000.0) * 10;
    }

    /** A static field's value; null when this jar has none of that name. */
    static Object field(String cls, String name) {
        try {
            return Mod.field(cls, name);
        } catch (AssertionError e) {
            return null;
        }
    }
}
