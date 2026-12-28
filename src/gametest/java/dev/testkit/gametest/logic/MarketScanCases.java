package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import dev.testkit.gametest.menu.AuctionHouseCases;
import dev.testkit.gametest.menu.ItemsAudit1216Cases;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.zip.GZIPOutputStream;

/** Market prices come from the auction scan when one was already made. */
final class MarketScanCases {

    private static final String NET = "util.ModNet";
    private static final String API = "auction.AuctionHouseApi";
    private static final String MARKET = "rngmeter.HypixelMarketPrices";

    private MarketScanCases() {
    }

    // ---- a local server ----------------------------------------------------------------------------------------

    /** {@code packed}: labelled gzip; {@code pieces}: its first and last bytes arrive one at a time. */
    private record Answer(int status, byte[] body, boolean packed, boolean pieces) {
        static Answer plain(byte[] body) {
            return new Answer(200, body, false, false);
        }

        static Answer packed(byte[] body) {
            return new Answer(200, body, true, false);
        }
    }

    /** Stands in for {@code service}, which the mod then reaches although the game is offline. */
    private static final class Server implements AutoCloseable {
        /** Every request: its path and query, then the encoding it asked for. */
        final List<String> asked = Collections.synchronizedList(new ArrayList<>());
        private final HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        private final String property;
        private final String before;

        Server(String service, Function<HttpExchange, Answer> answers) throws IOException {
            http.createContext("/", x -> {
                asked.add(x.getRequestURI() + " " + x.getRequestHeaders().getFirst("Accept-Encoding"));
                try {
                    send(x, answers.apply(x));
                } finally {
                    x.close();
                }
            });
            http.start();
            property = "killer560.net." + service;
            before = System.setProperty(property, url(""));
        }

        String url(String path) {
            return "http://127.0.0.1:" + http.getAddress().getPort() + "/" + path;
        }

        private static void send(HttpExchange x, Answer a) throws IOException {
            if (a.packed) {
                x.getResponseHeaders().set("Content-Encoding", "gzip");
            }
            x.sendResponseHeaders(a.status, a.body.length == 0 ? -1 : a.pieces ? 0 : a.body.length); // 0: chunks, no length
            if (a.body.length == 0) {
                return;
            }
            OutputStream out = x.getResponseBody();
            int end = a.body.length - 12;
            for (int at = 0, n; at < a.body.length; at += n) {
                n = !a.pieces ? a.body.length : at < 60 || at >= end ? 1 : Math.min(997, end - at);
                out.write(a.body, at, n);
                out.flush();
                if (n == 1) {
                    try {
                        Thread.sleep(1); // or the next byte joins this one on the way
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }

        @Override
        public void close() {
            if (before == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, before);
            }
            http.stop(0);
        }
    }

    private static byte[] gzip(byte[] plain) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream gz = new GZIPOutputStream(out)) {
            gz.write(plain);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        return out.toByteArray();
    }

    // ---- packed answers ----------------------------------------------------------------------------------------

    /** The market knows it whatever the item list holds: it is an RNG Meter item. */
    private static final String STACKED = "RECOMBOBULATOR_3000";

    @SuppressWarnings("unchecked")
    static void marketScan(LogicCase c) throws Exception {
        Object shared = Mod.field(MARKET, "SHARED"); // loads the class: its address is Hypixel's own from here on
        String page = (String) Mod.field(MARKET, "AUCTIONS_URL");
        Map<String, Long> prices = (Map<String, Long>) Mod.field(shared, "ahLowestBin");
        Map<String, Long> pricesBefore = Map.copyOf(prices);
        Object refreshedBefore = Mod.field(shared, "lastRefreshedAtMs");
        Object errorBefore = Mod.field(shared, "lastError");
        Path cache = (Path) Mod.field(API, "CACHE_PATH");
        byte[] cacheBefore = Files.exists(cache) ? Files.readAllBytes(cache) : null;
        boolean older = StabBoot1223Cases.field(API, "wholeScanMs") == null; // the scan is never shared there
        List<JsonObject> pages = pages();
        int all = pages.stream().mapToInt(p -> p.getAsJsonArray("auctions").size()).sum();
        Map<String, Long> want = lowest(pages);
        Set<Integer> down = ConcurrentHashMap.newKeySet();
        try (Server hypixel = new Server("hypixel", x -> {
            if (!x.getRequestURI().getPath().endsWith("/skyblock/auctions")) {
                return new Answer(503, new byte[0], false, false);
            }
            int asked = Integer.parseInt(x.getRequestURI().getQuery().replaceAll("\\D", ""));
            return down.contains(asked) ? new Answer(503, new byte[0], false, false)
                    : Answer.packed(gzip(pages.get(asked).toString().getBytes(StandardCharsets.UTF_8)));
        })) {
            if (!older) {
                Mod.staticCall(API, "release");
                c.eq("auction pages the market prices ask for without a scan", 1, refresh(shared, page, "refreshIfStale"));
            }
            hypixel.asked.clear();
            scan(pages);
            c.eq("listings of a scan whose pages come packed", all, listings());
            c.eq("... and how it asked for them", List.of("page=0 gzip", "page=1 gzip", "page=2 gzip"),
                    hypixel.asked.stream().filter(s -> s.contains("auctions?")).map(s -> s.substring(s.indexOf('?') + 1)).toList());
            Object first = Mod.staticCall(API, "fetchPageZero", (Object) null);
            c.eq("the flipper's own look at page 0", pages.getFirst().getAsJsonArray("auctions").size(),
                    first == null ? null : ((List<?>) Mod.call(first, "listings")).size());

            c.eq("auction pages asked for after a whole scan", 0, refresh(shared, page, "refreshIfStale"));
            Map<String, Long> got = new TreeMap<>(prices);
            c.eq("prices from it that are not the lowest BIN", Map.of(), differing(want, got));
            c.eq("pets, runes and the stacked item it has no price for", List.of(), want.keySet().stream()
                    .filter(id -> (id.startsWith("PET_") || id.startsWith("RUNE_") || id.equals(STACKED)) && !got.containsKey(id)).toList());
            c.eq("one of a stack of four", 5_000_000L, got.get(STACKED));
            Mod.setField(shared, "ahScanInFlight", new ConcurrentHashMap<>());
            for (JsonObject p : pages) {
                Mod.call(shared, "processAuctionPage", p, want.keySet());
            }
            Map<String, Long> read = (Map<String, Long>) Mod.field(shared, "ahScanInFlight");
            c.eq("items priced by reading the pages", want.size(), read.size());
            c.eq("... and prices that are not the lowest BIN", Map.of(), differing(want, read));
            c.note(all + " listings, " + got.size() + " market prices from the scan, " + read.size() + " by reading every item");

            c.eq("auction pages asked for on Refresh Now", 1, refresh(shared, page, "refreshAsync"));
            if (older) {
                return;
            }
            Mod.setField(API, "wholeScanMs", System.currentTimeMillis() - 8 * 60_000L);
            c.eq("... with a scan from 8 minutes ago", 1, refresh(shared, page, "refreshIfStale"));
            Mod.staticCall(API, "release");
            c.eq("... with a scan that was dropped", 1, refresh(shared, page, "refreshIfStale"));
            down.add(1);
            scan(pages);
            c.check("a first scan with a page missing shows what came", listings() > 0 && listings() < all, listings() + " of " + all);
            c.eq("... and prices nothing: auction pages asked for", 1, refresh(shared, page, "refreshIfStale"));
        } finally {
            if (!older) {
                Mod.staticCall(API, "release");
            }
            prices.clear();
            prices.putAll(pricesBefore);
            Mod.setField(shared, "lastRefreshedAtMs", refreshedBefore);
            Mod.setField(shared, "lastError", errorBefore);
            if (cacheBefore == null) {
                Files.deleteIfExists(cache);
            } else {
                Files.write(cache, cacheBefore);
            }
        }
    }

    /** The real page in two, and a third with an item sold in a stack, alone, and by bids for next to nothing. */
    private static List<JsonObject> pages() throws Exception {
        JsonArray real = AuctionHouseCases.apiPage().getAsJsonArray("auctions");
        List<JsonArray> parts = List.of(new JsonArray(), new JsonArray(), new JsonArray());
        for (int i = 0; i < real.size(); i++) {
            parts.get(i * 2 / real.size()).add(real.get(i));
        }
        CompoundTag extra = new CompoundTag();
        extra.putString("id", STACKED);
        parts.get(2).add(ItemsAudit1216Cases.bin("Recombobulator 3000", ItemsAudit1216Cases.itemBytes(397, extra, "§6Recombobulator 3000", List.of(), 4), 20_000_000L));
        String alone = ItemsAudit1216Cases.itemBytes(397, extra, "§6Recombobulator 3000", List.of(), 1);
        parts.get(2).add(ItemsAudit1216Cases.bin("Recombobulator 3000", alone, 6_000_000L));
        JsonObject bids = ItemsAudit1216Cases.bin("Recombobulator 3000", alone, 1L);
        bids.addProperty("bin", false);
        parts.get(2).add(bids);
        List<JsonObject> pages = new ArrayList<>();
        for (JsonArray auctions : parts) {
            JsonObject page = new JsonObject();
            page.addProperty("success", true);
            page.addProperty("totalPages", parts.size());
            page.add("auctions", auctions);
            pages.add(page);
        }
        return pages;
    }

    /** The lowest BIN of one item by price id, read here from {@code item_bytes}, independent of the mod. */
    private static Map<String, Long> lowest(List<JsonObject> pages) throws IOException {
        Map<String, Long> out = new TreeMap<>();
        for (JsonObject page : pages) {
            for (JsonElement e : page.getAsJsonArray("auctions")) {
                JsonObject a = e.getAsJsonObject();
                if (!a.get("bin").getAsBoolean()) {
                    continue;
                }
                CompoundTag item = NbtIo.readCompressed(new ByteArrayInputStream(Base64.getDecoder().decode(a.get("item_bytes").getAsString())),
                        NbtAccounter.unlimitedHeap()).getListOrEmpty("i").getCompoundOrEmpty(0);
                CompoundTag extra = item.getCompoundOrEmpty("tag").getCompoundOrEmpty("ExtraAttributes");
                long each = a.get("starting_bid").getAsLong() / Math.max(1, item.getByteOr("Count", (byte) 1));
                String id = extra.getStringOr("id", "");
                if (id.equals("PET")) {
                    JsonObject pet = JsonParser.parseString(extra.getStringOr("petInfo", "{}")).getAsJsonObject();
                    id = "PET_" + pet.get("type").getAsString();
                    out.merge(id + "_" + pet.get("tier").getAsString(), each, Math::min);
                } else if (id.equals("RUNE")) {
                    CompoundTag runes = extra.getCompoundOrEmpty("runes");
                    String type = runes.keySet().iterator().next();
                    id = "RUNE_" + type + "_" + runes.getIntOr(type, 1);
                }
                if (!id.isEmpty()) {
                    out.merge(id, each, Math::min);
                }
            }
        }
        return out;
    }

    /** What {@code got} says otherwise than {@code want}: price got, price wanted. */
    private static Map<String, List<Long>> differing(Map<String, Long> want, Map<String, Long> got) {
        Map<String, List<Long>> out = new TreeMap<>();
        got.forEach((id, price) -> {
            if (!price.equals(want.get(id))) {
                out.put(id, Arrays.asList(price, want.get(id)));
            }
        });
        return out;
    }

    /** One whole scan of the Auction House; Hypixel's snapshot is a new one. */
    private static void scan(List<JsonObject> pages) throws Exception {
        pages.getFirst().addProperty("lastUpdated", System.currentTimeMillis());
        ((CompletableFuture<?>) Mod.staticCall(API, "refreshAsync")).get(30, TimeUnit.SECONDS);
    }

    private static int listings() {
        return ((List<?>) Mod.field(API, "listings")).size();
    }

    /** One refresh of the market prices that is due; how many auction pages it asked Hypixel for (the game is offline: the first fails). */
    private static int refresh(Object shared, String page, String how) throws InterruptedException {
        Mod.setField(shared, "lastRefreshedAtMs", 0L);
        StabBoot1223Cases.forgetAsked();
        Mod.call(shared, how);
        StabBoot1223Cases.await(() -> !(Boolean) Mod.call(shared, "isRefreshing"), 20_000);
        return StabBoot1223Cases.asked(page);
    }
}
