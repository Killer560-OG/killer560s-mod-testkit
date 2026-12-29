package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.List;

/**
 * Mod job stab-boot2-1223 with the real timer, in a world: 1223-menu-feeds. The Auction House scan, the market prices and
 * the Bazaar are each downloaded within seconds of a feature that reads them being switched on, never while all of them
 * are off, and the Listing Helper starts its scan with the first Auction House menu. The test game is offline: what is
 * counted is what the mod asked for.
 */
final class FeedLoopMenuCases {

    private static final String AUCTION_CONFIG = "auction.AuctionConfig";
    private static final String AUCTIONS = "https://api.hypixel.net/v2/skyblock/auctions";
    /** Only the market prices read this one; they ask for the Bazaar first. */
    private static final String MARKET = "https://api.hypixel.net/skyblock/auctions";
    private static final String BAZAAR = "https://api.hypixel.net/v2/skyblock/bazaar";
    private static final List<String> PRICES = List.of(AUCTIONS, MARKET, BAZAAR);
    /** Config class, property: every switch that needs one of them. */
    private static final List<String[]> SWITCHES = List.of(new String[]{AUCTION_CONFIG, "AhEnabled"},
            new String[]{AUCTION_CONFIG, "BazaarEnabled"}, new String[]{AUCTION_CONFIG, "ListingHelperEnabled"},
            new String[]{"ahflip.AhFlipConfig", "AdvisorEnabled"}, new String[]{"ahflip.AhFlipConfig", "FlipperEnabled"},
            new String[]{"ahflip.AhFlipConfig", "AutoRelist"}, new String[]{"ahflip.AhFlipConfig", "PriceButtonsEnabled"},
            new String[]{"bazaaradvisor.BazaarAdvisorConfig", "Enabled"}, new String[]{"rngmeter.RngMeterConfig", "Enabled"},
            new String[]{"itembrowser.ItemBrowserConfig", "Enabled"}, new String[]{"experiments.ExperimentsConfig", "ProfitTrackerEnabled"},
            new String[]{"experiments.ExperimentsConfig", "SuperpairsExploreFirst"}, new String[]{"croesus.CroesusConfig", "ChestProfitEnabled"},
            new String[]{"croesus.CroesusConfig", "LoggerEnabled"}, new String[]{"croesus.CroesusConfig", "AutoCroesusEnabled"},
            new String[]{"croesus.CroesusConfig", "HideOpenedRuns"}, new String[]{"croesus.CroesusConfig", "RerollProtection"},
            new String[]{"croesus.CroesusConfig", "RerollAdvice"});
    /** The loop looks every 5 s. */
    private static final long LOOKED_MS = 7_000;

    private FeedLoopMenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-feeds", FeedLoopMenuCases::feeds);
    }

    static void feeds(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            for (String[] s : SWITCHES) {
                cfg.set(s[0], s[1], false);
            }
            c.hx().sidebar("SKYBLOCK", "Late Winter 3rd", "⏣ Village", "Purse: 0");
            c.waitUntil("a Skyblock sidebar", mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isOnSkyblock"), 120);
            due(c);
            Flip1101MenuCases.sleepTicks(c, LOOKED_MS);
            c.check(asked(c).isEmpty(), "every feature off on Skyblock, and the mod asked for " + asked(c));

            started(c, cfg, "the Bazaar", AUCTION_CONFIG, "BazaarEnabled", List.of(BAZAAR));
            started(c, cfg, "the RNG Meter", "rngmeter.RngMeterConfig", "Enabled", List.of(BAZAAR, MARKET));
            started(c, cfg, "the Auction House", AUCTION_CONFIG, "AhEnabled", List.of(AUCTIONS));

            cfg.set(AUCTION_CONFIG, "ListingHelperEnabled", true);
            due(c);
            Flip1101MenuCases.sleepTicks(c, LOOKED_MS);
            c.check(asked(c).isEmpty(), "all off again but the Listing Helper, no menu open, and the mod asked for " + asked(c));
            MenuKit.show(c, MenuKit.menu("menus.create-bin-auction"));
            MenuKit.awaitScreen(c, "Create BIN Auction", 100);
            long ms = until(c, AUCTIONS);
            c.check(ms >= 0, "an Auction House menu opened with the Listing Helper on, and no scan was asked for in 12 s");
            c.note("Listing Helper: scan asked for " + ms + " ms after the menu opened");
        } finally {
            MenuKit.reset(c);
            c.hx().sidebarClear();
            due(c);
        }
    }

    /** Switches one feature on, waits for its download, switches it off; {@code urls} are all it may ask for. */
    private static void started(Session c, MenuKit.Cfg cfg, String what, String cls, String property, List<String> urls) throws Exception {
        due(c);
        cfg.set(cls, property, true);
        long ms = until(c, urls.get(urls.size() - 1));
        cfg.set(cls, property, false);
        List<String> asked = asked(c);
        c.check(ms >= 0, what + " was switched on, and its prices were not asked for in 12 s");
        c.check(urls.containsAll(asked), what + " alone made the mod ask for " + asked);
        c.note(what + ": prices asked for " + ms + " ms after it was switched on");
    }

    /** Ms until {@code url} was asked for; -1 after 12 s without. */
    private static long until(Session c, String url) throws Exception {
        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < 12_000) {
            if (asked(c).contains(url)) {
                return System.currentTimeMillis() - start;
            }
            Flip1101MenuCases.sleepTicks(c, 50);
        }
        return -1;
    }

    /** As in a new game: nothing downloaded yet, no menu seen, and nothing counted. */
    private static void due(Session c) {
        c.ctx().runOnClient(mc -> {
            Mod.setField("auction.AuctionHouseApi", "lastScanFinishedMs", 0L);
            Mod.setField("auction.BazaarApi", "lastFetchedMs", 0L);
            Mod.setField(Mod.field("rngmeter.HypixelMarketPrices", "SHARED"), "lastRefreshedAtMs", 0L);
            for (String cls : List.of("auction.AuctionHouseApi", "auction.BazaarApi", "rngmeter.HypixelMarketPrices")) {
                Mod.setField(Mod.field(cls, "FEED"), "usedAtMs", 0L);
            }
            Mod.staticCall("util.ModNet", "clearAttemptsForTest");
        });
    }

    @SuppressWarnings("unchecked")
    private static List<String> asked(Session c) {
        return c.onClient(mc -> ((List<String>) Mod.staticCall("util.ModNet", "attemptsForTest")).stream().filter(PRICES::contains).toList());
    }
}
