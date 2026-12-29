package dev.testkit.gametest.logic;

import com.mojang.blaze3d.systems.RenderSystem;

import dev.testkit.gametest.menu.AuctionHouseCases;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.ClientChain;
import dev.testkit.harness.Report;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

/** Price downloads (auction scan, market prices, Bazaar) run only while something reads them. */
final class FeedLoopCases {

    private static final long OLD_MS = 16 * 60_000L;

    private FeedLoopCases() {
    }

    // ---- the shared downloads ----------------------------------------------------------------------------------

    /** One shared download: the class with its {@code FEED} and the path only its fetch asks Hypixel for. */
    private enum Feed {
        AUCTIONS("auction.AuctionHouseApi", "/v2/skyblock/auctions"),
        MARKET("rngmeter.HypixelMarketPrices", "/skyblock/auctions"),
        BAZAAR("auction.BazaarApi", "/v2/skyblock/bazaar");

        final String cls;
        final String url;

        Feed(String cls, String path) {
            this.cls = cls;
            this.url = "https://api.hypixel.net" + path;
        }

        Object loop() {
            return Mod.field(cls, "FEED");
        }

        String users() {
            return (String) Mod.call(loop(), "users");
        }

        /** Plants when the last fetch ended. */
        void ended(long atMs) {
            switch (this) {
                case AUCTIONS -> Mod.setField(cls, "lastScanFinishedMs", atMs);
                case MARKET -> Mod.setField(Mod.field(cls, "SHARED"), "lastRefreshedAtMs", atMs);
                case BAZAAR -> Mod.setField(cls, "lastFetchedMs", atMs);
            }
        }

        /** Plants when something last used it: a menu, and any user at all. */
        void used(long menuMs, long anyMs) {
            Mod.setField(loop(), "usedAtMs", menuMs);
            Mod.setField(loop(), "neededAtMs", anyMs);
        }

        /** One check of the loop, on its own thread as in play. */
        void check() throws Exception {
            ((ScheduledExecutorService) Mod.field("util.FeedLoop", "TIMER")).submit(() -> Mod.call(loop(), "check")).get(10, TimeUnit.SECONDS);
        }
    }

    /** A switch that needs a download, under the name the loop knows it by. */
    private record Switch(Feed feed, String user, String cfg, String property, boolean cheat) {
        void set(boolean on) {
            Mod.set(cfg, "set" + property, on);
        }
    }

    private static final String FLIPS = "AH Advisor, Flipper, Auto Relist or Price Buttons";
    private static final String CROESUS = "croesus.CroesusConfig";
    private static final String EXPERIMENTS = "experiments.ExperimentsConfig";
    private static final List<Switch> SWITCHES = List.of(
            new Switch(Feed.AUCTIONS, "Auction House", "auction.AuctionConfig", "AhEnabled", false),
            new Switch(Feed.AUCTIONS, FLIPS, "ahflip.AhFlipConfig", "AdvisorEnabled", false),
            new Switch(Feed.AUCTIONS, FLIPS, "ahflip.AhFlipConfig", "PriceButtonsEnabled", false),
            new Switch(Feed.AUCTIONS, FLIPS, "ahflip.AhFlipConfig", "FlipperEnabled", true),
            new Switch(Feed.AUCTIONS, FLIPS, "ahflip.AhFlipConfig", "AutoRelist", true),
            new Switch(Feed.BAZAAR, "Bazaar", "auction.AuctionConfig", "BazaarEnabled", false),
            new Switch(Feed.BAZAAR, "Bazaar Advisor", "bazaaradvisor.BazaarAdvisorConfig", "Enabled", false),
            new Switch(Feed.MARKET, "RNG Meter", "rngmeter.RngMeterConfig", "Enabled", false),
            new Switch(Feed.MARKET, "Item Browser", "itembrowser.ItemBrowserConfig", "Enabled", false),
            new Switch(Feed.MARKET, "Experiments", EXPERIMENTS, "ProfitTrackerEnabled", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "ChestProfitEnabled", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "LoggerEnabled", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "HideOpenedRuns", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "RerollProtection", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "RerollAdvice", false),
            new Switch(Feed.MARKET, "Croesus", CROESUS, "AutoCroesusEnabled", true));

    /** On Skyblock with every feature that reads a download off; closing puts the switches back and forgets the uses. */
    private static final class AllOff implements AutoCloseable {
        private final List<AutoCloseable> undo = new ArrayList<>();

        AllOff() {
            for (Switch s : SWITCHES) {
                undo.add(Mod.with(s.cfg, s.property, false));
            }
            for (String more : List.of("Enabled", "SuperpairsExploreFirst", "AutonomousMode")) {
                undo.add(Mod.with(EXPERIMENTS, more, false));
            }
            // The Flipper card's switch gates its parts, and a UI toggle sweep leaves it explicitly off.
            if (Mod.has("fliphub.FlipHubConfig")) {
                Object hub = Mod.cfg("fliphub.FlipHubConfig");
                Object was = Mod.field(hub, "enabled");
                Mod.setField(hub, "enabled", true);
                undo.add(() -> Mod.setField(hub, "enabled", was));
            }
            skyblock(true);
        }

        @Override
        public void close() throws Exception {
            for (int i = undo.size() - 1; i >= 0; i--) {
                undo.get(i).close();
            }
            skyblock(false);
            for (Feed f : Feed.values()) {
                f.used(0, 0);
            }
        }
    }

    private static void skyblock(boolean on) {
        Mod.setField("util.SkyblockGate", "onSkyblock", on);
    }

    @SuppressWarnings("unchecked")
    private static List<String> asked() {
        return (List<String>) Mod.staticCall("util.ModNet", "attemptsForTest");
    }

    static int asked(String url) {
        return (int) asked().stream().filter(url::equals).count();
    }

    /** The feeds' requests since the last clear, in order. */
    private static List<String> feedRequests() {
        return asked().stream().filter(u -> List.of(Feed.values()).stream().anyMatch(f -> f.url.equals(u))).toList();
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

    static void feedsOff(LogicCase c) throws Exception {
        // Some cases file a SKIP row whatever the filter is.
        if (!ClientChain.reused() && Report.rows().stream().allMatch(r -> "SKIP".equals(r.status()))) {
            c.eq("auction and Bazaar downloads since the game started, with every feature off", List.of(), feedRequests());
        } else {
            c.skip("no download since the game started", "other cases ran in this game first");
        }
        if (field(Feed.MARKET.cls, "FEED") == null) {
            return; // an older mod
        }
        try (AllOff off = new AllOff()) {
            forgetAsked();
            for (Feed f : Feed.values()) {
                f.used(0, 0); // an earlier case's price read
                f.ended(0); // never fetched, so due
                c.eq("what uses " + f, "", f.users());
                f.check();
            }
            await(() -> !feedRequests().isEmpty(), 1_000);
            c.eq("downloads that are due and nobody reads", List.of(), feedRequests());
        }
    }

    static void feedsUsers(LogicCase c) throws Exception {
        try (AllOff off = new AllOff()) {
            for (Switch s : SWITCHES) {
                if (s.cheat && !Mod.isCheat()) {
                    continue;
                }
                s.set(true);
                c.eq(s.cfg + " " + s.property + " on: what uses " + s.feed, s.user, s.feed.users());
                skyblock(false);
                c.eq("... away from Skyblock", "", s.feed.users());
                skyblock(true);
                s.set(false);
                c.eq("... switched off again", "", s.feed.users());
            }
            Mod.set(EXPERIMENTS, "setSuperpairsExploreFirst", true);
            c.eq("Explore First without the solver uses", "", Feed.MARKET.users());
            Mod.set(EXPERIMENTS, "setEnabled", true);
            c.eq("Explore First with it uses", "Experiments", Feed.MARKET.users());
        }
    }

    static void feedsIdle(LogicCase c) throws Exception {
        String api = "auction.AuctionHouseApi";
        String market = "auction.ah.AhMarket";
        String index = "ahflip.AhMarketIndex";
        try (AllOff off = new AllOff()) {
            // Both in use, then their data and last use aged by 16 minutes.
            Mod.set("auction.AuctionConfig", "setAhEnabled", true);
            Mod.set("auction.AuctionConfig", "setBazaarEnabled", true);
            Mod.staticCall(api, "applyPagesForTest", List.of(AuctionHouseCases.apiPage().toString()));
            List<?> scan = (List<?>) Mod.staticCall(api, "peekListings");
            Mod.staticCall(index, "rebuild", scan);
            Mod.staticCall("auction.BazaarApi", "applyResponseForTest", "{\"success\":true,\"lastUpdated\":" + System.currentTimeMillis()
                    + ",\"products\":{\"ENCHANTED_DIAMOND\":{\"product_id\":\"ENCHANTED_DIAMOND\",\"sell_summary\":[],\"buy_summary\":[],"
                    + "\"quick_status\":{\"sellPrice\":1600.5,\"buyPrice\":1700.5,\"sellVolume\":5,\"buyVolume\":5,"
                    + "\"sellMovingWeek\":5,\"buyMovingWeek\":5,\"sellOrders\":1,\"buyOrders\":1}}}}");
            String id = null;
            for (Object key : ((Map<?, ?>) Mod.field(market, "stats")).keySet()) {
                if (id == null && (Long) Mod.staticCall(market, "lowestBin", key) > 0) {
                    id = (String) key;
                }
            }
            String item = id;
            c.check("the planted scan and Bazaar are there", item != null && !scan.isEmpty() && size(index) > 0 && bazaar() == 1,
                    scan.size() + " listings, " + size(index) + " indexed, " + bazaar() + " products, priced " + item);
            if (item == null) {
                return;
            }
            c.check("a scan of this session is acted on", (Long) Mod.staticCall(market, "liveLowestBin", item) > 0, item);
            forgetAsked();
            for (Feed f : List.of(Feed.AUCTIONS, Feed.BAZAAR)) {
                age(f);
                f.check();
            }
            c.check("data a feature still reads is kept, however old", listings() > 0 && size(index) > 0 && bazaar() == 1,
                    listings() + " listings, " + size(index) + " indexed, " + bazaar() + " products");

            Mod.set("auction.AuctionConfig", "setAhEnabled", false);
            Mod.set("auction.AuctionConfig", "setBazaarEnabled", false);
            for (Feed f : List.of(Feed.AUCTIONS, Feed.BAZAAR)) {
                f.check();
            }
            c.check("just switched off, it is still there", listings() > 0 && bazaar() == 1, listings() + " listings, " + bazaar() + " products");
            for (Feed f : List.of(Feed.AUCTIONS, Feed.BAZAAR)) {
                age(f);
                f.check();
            }
            c.eq("listings 16 minutes after the last use", 0, listings());
            c.eq("... items the flipper has a price for", 0, size(index));
            c.eq("... and what it would buy " + item + " by", -1L, Mod.staticCall(index, "lowestBin", item));
            c.eq("... Bazaar products the advisor sizes a buy by", 0, bazaar());
            c.eq("downloads asked for by all that", List.of(), feedRequests());

            Mod.staticCall(market, "onScan", scan, false); // what loading the disk cache does
            c.check("prices of an earlier session are shown", (Long) Mod.staticCall(market, "lowestBin", item) > 0, item);
            c.eq("... and never acted on", -1L, Mod.staticCall(index, "lowestBin", item));
            Mod.staticCall(market, "clear");

            forgetAsked();
            Mod.call(Feed.AUCTIONS.loop(), "used"); // a menu that shows listings opens
            c.check("a menu that opens gets its scan at once", await(() -> asked(Feed.AUCTIONS.url) > 0, 3_000), String.valueOf(asked()));
            c.eq("... which counts as a use", "an open menu", Feed.AUCTIONS.users());
            await(() -> !((AtomicBoolean) Mod.field(api, "scanning")).get(), 3_000);
            int first = asked(Feed.AUCTIONS.url);
            Mod.call(Feed.AUCTIONS.loop(), "used");
            Feed.AUCTIONS.check();
            await(() -> asked(Feed.AUCTIONS.url) > first, 500);
            c.eq("scans right after one ended", first, asked(Feed.AUCTIONS.url));
        }
    }

    /** Its data and its last use were 16 minutes ago. */
    private static void age(Feed f) {
        long then = System.currentTimeMillis() - OLD_MS;
        f.ended(then);
        f.used(then, then);
    }

    private static int listings() {
        return ((List<?>) Mod.staticCall("auction.AuctionHouseApi", "peekListings")).size();
    }

    private static int bazaar() {
        return ((List<?>) Mod.staticCall("auction.BazaarApi", "peekProducts")).size();
    }

    private static int size(String index) {
        return (Integer) Mod.staticCall(index, "size");
    }

    // ---- tries again, ever later -------------------------------------------------------------------------------

    /** A static field's value; null when this jar has none of that name. */
    static Object field(String cls, String name) {
        try {
            return Mod.field(cls, name);
        } catch (AssertionError e) {
            return null;
        }
    }
}
