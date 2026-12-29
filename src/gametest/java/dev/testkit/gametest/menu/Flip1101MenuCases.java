package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.charset.StandardCharsets;
import java.net.InetSocketAddress;
import java.io.IOException;
import dev.testkit.gametest.chat.ChatBatchSuite;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTickActs;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;

import java.util.Arrays;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * 2790-2796 (doc-flip-1101): the to-do Doc's "BAZAAR FLIPPER" and "AH FLIPPER" items of 2026-11-01. Every Bazaar case is
 * judged by what the SERVER recorded (sign.update, menu.click, menu.give), as {@link BazaarFlipCustomCases}' are.
 * <ul>
 *   <li>2790 Kaleidoscopic Mineral (his 2026-10-30 log: "Insta Buy 254 Kaleidoscopic Mineral", "typed 254"): a product that
 *       does not stack is sized one per free slot - 36 with an empty inventory - never 254.</li>
 *   <li>2791 the Confirm Instant Buy price over the purse above the Reserve (his "isnt accounting for the reserve"): the
 *       page is never confirmed; the buy is tried again smaller and the purchase made fits the reserve.</li>
 *   <li>2792 Min Profit Per Cycle: the best flip by percentage makes 1,000 a cycle and is passed over at a 5,000 minimum;
 *       the next one is bought.</li>
 *   <li>2793 Stop At Max Orders: on, a cap of one order ends the session after its cycle; off, a second round starts.</li>
 *   <li>2794 AH Price Copier (mods before ahbuttons-1103; the AH Price Buttons' 2802-2804 replace it): an item in Create
 *       BIN Auction copies its lowest BIN less one; after "BIN Auction started for
 *       NAME!" the same item copies the price it was just listed at.</li>
 *   <li>2795 AH Flipper, Background: a new BIN at half the item's lowest is announced with a clickable [Open] running
 *       /viewauction, and that command opens the auction.</li>
 *   <li>2796 AH Flipper, Main (cheat): the macro opens the flip, clicks Buy Item Right Now then Confirm, and counts the
 *       purchase from "You purchased NAME for N coins!".</li>
 * </ul>
 */
final class Flip1101MenuCases {

    private Flip1101MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "2790-menu-bzflip-unstackable", Flip1101MenuCases::unstackable);
        MenuSuite.test(s, "2791-menu-bzflip-confirm-reserve", Flip1101MenuCases::confirmReserve);
        MenuSuite.test(s, "2792-menu-bzflip-min-profit", Flip1101MenuCases::minProfit);
        MenuSuite.test(s, "2793-menu-bzflip-max-orders-rounds", Flip1101MenuCases::maxOrderRounds);
        MenuSuite.test(s, "2794-menu-ah-price-copier", Flip1101MenuCases::priceCopier);
        MenuSuite.test(s, "2795-menu-ah-flipper-chat", c -> ahFlipper(c, false, false));
        MenuSuite.test(s, "2796-menu-ah-flipper-macro", c -> ahFlipper(c, true, false));
        MenuSuite.test(s, "3172-menu-ah-flipper-start-button", c -> ahFlipper(c, true, true));
        // audit-auto-ahflip (12-16): the auction view that comes up is not the queued flip's: never bought
        MenuSuite.test(s, "1216-menu-ah-flipper-other-auction", c -> ahFlipper(c, true, false, "BIN Auction View"));
        // cookie-commands-1222: a menu of his own comes up instead: never clicked, never closed
        MenuSuite.test(s, "1222-menu-ah-flipper-foreign-menu", c -> ahFlipper(c, true, false, AhCookie1222MenuCases.HARP));
        // grim-sametick-gaps-1222: his own action in the ticks of the macro's command and clicks
        for (String how : List.of("click", "tp", "swap", "use", "attack")) {
            MenuSuite.test(s, "1222-menu-ahflip-same-" + how, c -> ahFlipper(c, true, false, null, how));
        }
        // flipcooldown-1222: /viewauction answered "This auction wasn't found!": dropped at once, no failed buy counted
        MenuSuite.test(s, "1222-menu-ah-flipper-auction-gone", c -> ahFlipper(c, true, false, GONE));
        MenuSuite.test(s, "2797-menu-ah-split-migrate", Flip1101MenuCases::splitMigrate);
        MenuSuite.test(s, "3171-menu-ah-flipper-instant", Flip1101MenuCases::ahInstant);
        AhPurse1222Cases.register(s);
        AhUnsold1223MenuCases.register(s);
        BzClaimMine1223Cases.register(s);
        BzOfferPrice1223Cases.register(s);
    }

    static boolean newMod(Session c) {
        if (!Mod.has("bazaarflip.BazaarStackSizes")) {
            c.note("mod before doc-flip-1101: nothing to check");
            return false;
        }
        return true;
    }

    static final BazaarFlipCustomCases.Product KALEIDO = new BazaarFlipCustomCases.Product("SALMON_OPAL",
            "Kaleidoscopic Mineral", "paper", "Reforge Stones");

    // ---- 2790 -------------------------------------------------------------------------------------------------------

    static void unstackable(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !newMod(c)) {
            return;
        }
        double each = 1_351.0;
        double npc = 2_000.0;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, KALEIDO, 254, each, npc, 0, 10, false)) {
            // The catalog's "unstackable" mark (Kaleidoscopic Mineral is a reforge stone: REFORGE_STONE in the real catalog).
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("bazaarflip.BazaarStackSizes", "clearLearnedForTest");
                @SuppressWarnings("unchecked")
                Set<String> set = (Set<String>) Mod.field("itembrowser.SkyblockItemRepository", "UNSTACKABLE");
                set.add(KALEIDO.id());
            });
            JsonObject page = BazaarFlipCustomCases.instant(KALEIDO, KALEIDO.instantTitle(), each, "71,680",
                    BazaarFlipCustomCases.Sign.normal(), 1);
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(KALEIDO, page)));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            long mark = LogTap.mark();
            int before = BazaarFlipCustomCases.profitCycles(c);
            BazaarFlipCustomCases.startAndAwaitSale(c, before, 900);
            FlipCroesusCases.requestStop(c);
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            c.check(!amounts.isEmpty() && Long.parseLong(amounts.get(0)) <= 36 && Long.parseLong(amounts.get(0)) >= 1,
                    "typed " + amounts + " for an item that holds one per slot (36 free)");
            c.check(FlipMarket.logged(mark, "Insta Buy 36 Kaleidoscopic Mineral"), "the decision was not 36: "
                    + LogTap.since(mark).stream().filter(l -> l.contains("Insta Buy")).toList());
            c.check(BazaarFlipCustomCases.given(c) == 36, "delivered " + BazaarFlipCustomCases.given(c));
            Object cyc = BazaarFlipCustomCases.cycleAt(c, before);
            c.check(BazaarFlipCustomCases.units(cyc, "bought") == 36, "record " + cyc);
            c.note("unstackable, 254 offered, empty inventory: typed " + amounts + ", delivered "
                    + BazaarFlipCustomCases.given(c) + ", sold " + BazaarFlipCustomCases.sold(c));
        } finally {
            c.ctx().runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                Set<String> set = (Set<String>) Mod.field("itembrowser.SkyblockItemRepository", "UNSTACKABLE");
                set.remove(KALEIDO.id());
            });
        }
    }

    // ---- 2791 -------------------------------------------------------------------------------------------------------

    /**
     * Purse 1,000,000, Reserve 50%: 500,000 to spend. The snapshot and the page's presets price Lump of Magma at 300 (NPC
     * 500), so 1,602 fit (1,602 x 312 = 499,824). The Confirm Instant Buy page then asks 1,602 x 400 x 1.04 = 666,432 - the
     * purchase that would have taken the purse to 333,568, under the reserve. It must not be confirmed; the buy is resized
     * to 1,201 (1,201 x 416 = 499,616), confirmed, and the 1,201 are sold.
     */
    static void confirmReserve(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !newMod(c)) {
            return;
        }
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.MAGMA;
        double book = 300.0;
        double charged = 400.0;
        double npc = 500.0;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, 10_000, book, npc, 0, 10, false);
             MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("bazaarflip.BazaarFlipConfig", "AutopilotReservePercent", 50);
            c.ctx().runOnClient(mc -> Mod.staticCall("bazaarflip.BazaarStackSizes", "clearLearnedForTest"));
            JsonObject page = BazaarFlipCustomCases.instant(p, p.instantTitle(), charged, book, "71,680",
                    new BazaarFlipCustomCases.Sign(false, true, 71_680), 1);
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(p, page)));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            long mark = LogTap.mark();
            int before = BazaarFlipCustomCases.profitCycles(c);
            BazaarFlipCustomCases.startAndAwaitSale(c, before, 1500);
            FlipCroesusCases.requestStop(c);
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            List<Integer> confirms = FlipCroesusCases.clicksOn(c, "Confirm Instant Buy");
            c.check(FlipCroesusCases.first(amounts, 2).equals(List.of("1602", "1201")), "sign amounts " + amounts
                    + " (want 1602, then 1201 after the confirm price came out over the reserve)");
            c.check(confirms.size() == 1, "Confirm Instant Buy clicked " + confirms.size() + " time(s) before the sale: "
                    + FlipCroesusCases.allClicks(c));
            int given = BazaarFlipCustomCases.given(c);
            c.check(given == 1201, "delivered " + given);
            c.check(given * charged <= 500_000.0, "spent " + given * charged + ", over the 500,000 above the reserve");
            c.check(FlipMarket.logged(mark, "Buying fewer Lump of Magma"), "no resize line");
            c.note("reserve 50% of 1,000,000: typed " + amounts + ", confirmed " + confirms.size() + "x, delivered " + given
                    + " at " + charged + " = " + given * charged);
        }
    }

    // ---- 2792 -------------------------------------------------------------------------------------------------------

    static void minProfit(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !newMod(c)) {
            return;
        }
        BazaarFlipCustomCases.Product a = BazaarFlipCustomCases.PUFFER; // 10 at 100 under NPC 200: +1,000, 100%
        BazaarFlipCustomCases.Product b = BazaarFlipCustomCases.MAGMA;  // 1,000 at 100 under NPC 120: +20,000, 20%
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, a, 10, 100.0, 200.0, 0, 10, false, b.market(120.0, 100.0, 1_000));
             MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            String adv = "bazaaradvisor.BazaarAdvisorConfig";
            cfg.set(adv, "Goal", Mod.enumValue(adv + "$Goal", "PROFIT_PERCENT"))
                    .set("bazaarflip.BazaarFlipConfig", "MinProfitPerCycle", 5_000L);
            JsonObject aInstant = BazaarFlipCustomCases.instant(a, BazaarFlipCustomCases.PUFFER_CUT, 100.0, "71,680",
                    BazaarFlipCustomCases.Sign.normal(), 1);
            JsonObject bInstant = BazaarFlipCustomCases.instant(b, b.instantTitle(), 100.0, "71,680",
                    BazaarFlipCustomCases.Sign.normal(), 1);
            String searchTitle = "Bazaar ➜ \"Flip\"";
            JsonObject search = FlipMarket.withManageOrders(FlipCroesusCases.menu(searchTitle, 6, Map.of(
                    11, BazaarFlipCustomCases.priced(a), 12, BazaarFlipCustomCases.priced(b),
                    45, FlipCroesusCases.item("minecraft:oak_sign", "§aSearch"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back"),
                    50, FlipCroesusCases.item("minecraft:book", "§aManage Orders")),
                    Map.of(11, FlipCroesusCases.open(BazaarFlipCustomCases.productPage(a, aInstant)),
                            12, FlipCroesusCases.open(BazaarFlipCustomCases.productPage(b, bInstant)))));
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", search));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(120.0, 0, null)));
            // The Advisor's own tip obeys Min Profit Per Cycle: a minimum nothing reaches leaves it with no pick.
            for (long min : new long[]{0L, 1_000_000_000_000L}) {
                cfg.set("bazaarflip.BazaarFlipConfig", "MinProfitPerCycle", min);
                Object tip = c.onClient(mc -> Mod.staticCall("bazaaradvisor.BazaarAdvisorFeature", "recommend",
                        Mod.staticCall("auction.BazaarApi", "getProducts"), Mod.staticCall(adv, "getInstance"), null, null));
                c.check(min == 0 ? tip != null : tip == null, "the Advisor's tip at minimum " + min + ": " + tip);
            }
            cfg.set("bazaarflip.BazaarFlipConfig", "MinProfitPerCycle", 5_000L);
            int before = BazaarFlipCustomCases.profitCycles(c);
            BazaarFlipCustomCases.startAndAwaitSale(c, before, 1200);
            FlipCroesusCases.requestStop(c);
            c.check(FlipMarket.sent(c, "bz " + a.name()) == 0, "opened the 1,000-coin flip: " + c.commands());
            c.check(FlipMarket.sent(c, "bz " + b.name()) >= 1, "never opened the 20,000-coin flip: " + c.commands());
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            c.check(FlipCroesusCases.first(amounts, 1).equals(List.of("1000")), "sign amounts " + amounts);
            Object cyc = BazaarFlipCustomCases.cycleAt(c, before);
            c.check(b.id().equals(Mod.call(cyc, "productId")), "first record " + cyc);
            c.note("min profit 5,000, best by % makes 1,000: commands " + c.commands() + ", typed " + amounts);
        }
    }

    // ---- 2793 -------------------------------------------------------------------------------------------------------

    static void maxOrderRounds(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !newMod(c)) {
            return;
        }
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.PUFFER;
        for (boolean stop : new boolean[]{true, false}) {
            try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, 100, 1_900.0, 2_400.0, 0, 10, false);
                 MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
                cfg.set("bazaarflip.BazaarFlipConfig", "AutopilotMaxOrdersOn", true)
                        .set("bazaarflip.BazaarFlipConfig", "AutopilotMaxOrders", 1)
                        .set("bazaarflip.BazaarFlipConfig", "StopAtMaxOrders", stop);
                JsonObject page = BazaarFlipCustomCases.instant(p, BazaarFlipCustomCases.PUFFER_CUT, 1_900.0, "40",
                        BazaarFlipCustomCases.Sign.normal(), 4);
                c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(p, page)));
                c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu",
                        BazaarFlipCustomCases.trades(2_400.0, 0, null)));
                long mark = LogTap.mark();
                int base = BazaarFlipCustomCases.signAmounts(c).size(); // events run from the case's start
                int before = BazaarFlipCustomCases.profitCycles(c);
                BazaarFlipCustomCases.startAndAwaitSale(c, before, 1200);
                c.waitUntil("a second Insta Buy or the stop", mc -> BazaarFlipCustomCases.signAmounts(c).size() >= base + 2
                        || !(Boolean) Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning"), 900);
                String reason = BazaarFlipCustomCases.stopReason(c);
                boolean running = BazaarFlipCustomCases.running(c);
                FlipCroesusCases.requestStop(c);
                List<String> all = BazaarFlipCustomCases.signAmounts(c);
                List<String> amounts = all.subList(base, all.size());
                if (stop) {
                    c.check(!running && reason.contains("order cap"), "Stop At Max Orders on: stopped with \"" + reason
                            + "\", running " + running);
                    c.check(amounts.size() == 1, "on: sign amounts " + amounts);
                } else {
                    c.check(amounts.size() >= 2, "off: sign amounts " + amounts + " (no second round); stop: " + reason);
                    c.check(FlipMarket.logged(mark, "Round 2"), "off: no \"Round 2\" line");
                }
                c.note("Stop At Max Orders " + (stop ? "on" : "off") + ", cap 1: typed " + amounts + ", stop \"" + reason + "\"");
            }
        }
    }

    // ---- AH helpers -------------------------------------------------------------------------------------------------

    /** Feeds the real API page, indexes it, and returns {key, lowest, lowestUuid(undashed), count} of the first item that
     *  qualifies ({@code plain}: no stars, no Recombobulator, not a pet), or null. */
    static Object[] seedMarket(Session c, int minCount, boolean plain) {
        AuctionHouseCases.feedApi(c);
        return c.onClient(mc -> {
            Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.staticCall("auction.AuctionHouseApi", "getListings"));
            @SuppressWarnings("unchecked")
            Map<String, Object> markets = (Map<String, Object>) Mod.field("ahflip.AhMarketIndex", "markets");
            for (Map.Entry<String, Object> e : markets.entrySet()) {
                String key = e.getKey();
                if (plain && (key.contains("*") || key.contains("+") || key.startsWith("PET_"))) {
                    continue;
                }
                if (key.startsWith("PET_")) {
                    continue;
                }
                int count = ((Number) Mod.call(e.getValue(), "count")).intValue();
                long lowest = ((Number) Mod.call(e.getValue(), "lowest")).longValue();
                if (count >= minCount && lowest >= 1_000) {
                    UUID u = (UUID) Mod.call(e.getValue(), "lowestUuid");
                    return new Object[]{key, lowest, u.toString().replace("-", ""), count};
                }
            }
            return null;
        });
    }

    /** The fixture auction with this id, with its times moved to now (as the feed did). */
    static JsonObject fixtureAuction(String undashed) {
        for (JsonElement e : AuctionHouseCases.apiPage().getAsJsonArray("auctions")) {
            if (e.getAsJsonObject().get("uuid").getAsString().equals(undashed)) {
                return e.getAsJsonObject();
            }
        }
        return null;
    }

    static String page(JsonObject... auctions) {
        JsonObject root = new JsonObject();
        root.addProperty("success", true);
        root.addProperty("page", 0);
        root.addProperty("totalPages", 1);
        root.addProperty("totalAuctions", auctions.length);
        root.addProperty("lastUpdated", System.currentTimeMillis());
        JsonArray a = new JsonArray();
        for (JsonObject o : auctions) {
            a.add(o);
        }
        root.add("auctions", a);
        return root.toString();
    }

    // ---- 2794 -------------------------------------------------------------------------------------------------------

    static void priceCopier(Session c) throws Exception {
        if (!newMod(c)) {
            return;
        }
        if (Mod.has("ahflip.AhPriceButtons")) {
            // mod ahbuttons-1103: the copy-on-insert became the AH Price Buttons (2802-2804 check them).
            c.note("the AH Price Copier became the AH Price Buttons (ahbuttons-1103): 2802-2804 cover it");
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String oldClip = c.onClient(mc -> mc.keyboardHandler.getClipboard());
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            cfg.set("ahflip.AhFlipConfig", "CopierEnabled", true)
                    .set("ahflip.AhFlipConfig", "CopierUndercut", 1L)
                    .set("ahflip.AhFlipConfig", "CopierOwnPrice", true);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                mc.keyboardHandler.setClipboard("before");
            });
            Object[] m = seedMarket(c, 1, true);
            c.check(m != null, "no plain item with a BIN in the fixture");
            if (m == null) {
                return;
            }
            String key = (String) m[0];
            long lowest = (Long) m[1];
            String stack = "minecraft:paper[minecraft:custom_data={id:\"" + key + "\"}]";
            JsonObject create = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    13, FlipCroesusCases.item(stack, "§aTest Item"),
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item Price", "§7Buy it now: §61,234,567 coins")),
                    Map.of());
            MenuKit.show(c, create);
            c.waitUntil("the lowest BIN copied", mc -> Long.toString(lowest - 1).equals(mc.keyboardHandler.getClipboard()), 100);
            String first = c.onClient(mc -> mc.keyboardHandler.getClipboard());
            c.check(Long.toString(lowest - 1).equals(first), "clipboard \"" + first + "\", lowest BIN of " + key + " is " + lowest);
            // He lists it: Hypixel says so in chat.
            c.server().command("tellraw @a {\"text\":\"BIN Auction started for Test Item!\"}");
            c.ctx().waitTicks(10);
            c.ctx().runOnClient(mc -> {
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            c.ctx().waitTicks(5);
            long remembered = c.onClient(mc -> (Long) Mod.staticCall("ahflip.AhPriceCopier", "remembered", key));
            c.check(remembered == 1_234_567L, "remembered " + remembered + " after BIN Auction started");
            // The next one of the same item copies the price just listed at, over the lowest BIN.
            MenuKit.show(c, create);
            c.waitUntil("the listed price copied", mc -> "1234566".equals(mc.keyboardHandler.getClipboard()), 100);
            String second = c.onClient(mc -> mc.keyboardHandler.getClipboard());
            c.check("1234566".equals(second), "clipboard \"" + second + "\" after listing at 1,234,567");
            c.note(key + ": lowest BIN " + lowest + " -> copied " + first + "; listed at 1,234,567 -> copied " + second);
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                mc.keyboardHandler.setClipboard(oldClip == null ? "" : oldClip);
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            MenuKit.reset(c);
        }
    }

    // ---- 2797 -------------------------------------------------------------------------------------------------------

    /** The one-card file (Run Mode) splits into the two switches; nothing that buys comes on that was not on. */
    static void splitMigrate(Session c) throws Exception {
        if (!newMod(c)) {
            return;
        }
        String problems = c.onClient(mc -> {
            try {
                Mod.staticCall("ahflip.AhFlipConfig", "getInstance");
                Path file = (Path) Mod.field("ahflip.AhFlipConfig", "CONFIG_PATH");
                byte[] kept = Files.exists(file) ? Files.readAllBytes(file) : null;
                int advisorKey = (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", "AhAdvisorTab");
                int flipperKey = (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", "AhFlipperTab");
                StringBuilder bad = new StringBuilder();
                // enabled, Run Mode, saved max buys -> advisor, flipper, auto relist, max buys, key moved
                Object[][] rows = {
                        {true, "BACKGROUND", 50, true, false, true, 10, true},
                        {true, "MAIN", 3, true, true, true, 3, false},
                        {false, "MAIN", 0, false, false, false, 0, false}};
                for (Object[] r : rows) {
                    Mod.staticCall("gui.ModuleKeybinds", "set", "AhAdvisorTab", -1);
                    Mod.staticCall("gui.ModuleKeybinds", "set", "AhFlipperTab", 75);
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, "{\"flipperEnabled\":" + r[0] + ",\"runMode\":\"" + r[1]
                            + "\",\"macroMaxBuys\":" + r[2] + ",\"autoRelist\":true}");
                    Mod.staticCall("ahflip.AhFlipConfig", "load");
                    Object cfg = Mod.staticCall("ahflip.AhFlipConfig", "getInstance");
                    boolean moved = (Integer) Mod.staticCall("gui.ModuleKeybinds", "get", "AhAdvisorTab") == 75;
                    Object[] got = {Mod.call(cfg, "isAdvisorEnabledRaw"), Mod.call(cfg, "isFlipperEnabledRaw"),
                            Mod.call(cfg, "isAutoRelist"), Mod.call(cfg, "getMacroMaxBuys"), moved};
                    // The keybind column: a Main file keeps its key on the cheat card.
                    Object[] want = {r[3], r[4], r[5], r[6], r[1].equals("MAIN") ? !Mod.isCheat() : r[7]};
                    if (!Arrays.equals(want, got)) {
                        bad.append(Arrays.toString(r)).append(" got ").append(Arrays.toString(got)).append("; ");
                    }
                }
                Mod.staticCall("gui.ModuleKeybinds", "set", "AhAdvisorTab", advisorKey);
                Mod.staticCall("gui.ModuleKeybinds", "set", "AhFlipperTab", flipperKey);
                if (kept == null) {
                    Files.deleteIfExists(file);
                } else {
                    Files.write(file, kept);
                }
                Mod.staticCall("ahflip.AhFlipConfig", "load");
                return bad.toString();
            } catch (Exception e) {
                return e.toString();
            }
        });
        c.check(problems.isEmpty(), "split migration: " + problems);
    }

    // ---- 2795 / 2796 ------------------------------------------------------------------------------------------------

    // ---- 3171 -------------------------------------------------------------------------------------------------------

    /** A fake page 0 rebuilt once a minute: each new listing is announced within ~2 s and the requests stay few. */
    static void ahInstant(Session c) throws Exception {
        if (!newMod(c)) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String oldUrl = System.getProperty("killer560.net.hypixel");
        FakePage fake = new FakePage();
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            // A flip is judged against the purse (ahadvisor-purse-1222: with none on the sidebar nothing is offered).
            c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ §bVillage", "", "Purse: §61,000,000,000", "",
                    "§ewww.hypixel.net");
            // The full scan starts (and fails, offline) before the fake exists, so it cannot replace the seeded index.
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("auction.AuctionHouseApi", "ensureAutoScanStarted");
            });
            c.ctx().waitTicks(100);
            Object[] m = seedMarket(c, 1, false);
            JsonObject auction = m == null ? null : fixtureAuction((String) m[2]);
            c.check(auction != null, "no item with a BIN in the fixture");
            if (auction == null) {
                return;
            }
            long price = Math.max(1, (Long) m[1] / 2);
            cfg.set("ahflip.AhFlipConfig", "MinListings", 1)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfit", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfitPercent", 2)
                    .set("ahflip.AhFlipConfig", "MaxBuyPrice", 0L)
                    .set("ahflip.AhFlipConfig", "AdvisorEnabled", false)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false);
            System.setProperty("killer560.net.hypixel", fake.url());
            fake.publish(page());
            c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipper", "resetForTest"));
            cfg.set("ahflip.AhFlipConfig", "AdvisorEnabled", true);
            sleepTicks(c, 5_000);
            long first = publishFlip(c, fake, auction, price);
            long t1 = awaitFlip(c, first);
            int asked = fake.requests.get();
            sleepTicks(c, 60_000 - (System.currentTimeMillis() - first));
            long second = publishFlip(c, fake, auction, price);
            long t2 = awaitFlip(c, second);
            int perMinute = fake.requests.get() - asked;
            c.check(t2 <= 2_500, "announced " + t2 + " ms after the rebuild, want about 2000 at most");
            c.check(perMinute <= 10, perMinute + " requests in one rebuild cycle");
            // Rate limited from here: across the next expected rebuild only the 15 s poll is left.
            fake.status = 429;
            sleepTicks(c, 50_000);
            asked = fake.requests.get();
            sleepTicks(c, 30_000);
            int limited = fake.requests.get() - asked;
            c.check(limited <= 3, limited + " requests in 30 s while rate limited");
            c.note("announced " + t1 + " ms (first, seeking) and " + t2 + " ms (in rhythm) after the rebuild; "
                    + perMinute + " requests that minute, " + fake.unchanged.get() + " unchanged (304) in all, "
                    + limited + " in 30 s under 429");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
            });
            c.hx().sidebarClear();
            if (oldUrl == null) {
                System.clearProperty("killer560.net.hypixel");
            } else {
                System.setProperty("killer560.net.hypixel", oldUrl);
            }
            fake.server.stop(0);
        }
    }

    private static long publishFlip(Session c, FakePage fake, JsonObject auction, long price) {
        JsonObject clone = auction.deepCopy();
        clone.addProperty("uuid", UUID.randomUUID().toString().replace("-", ""));
        clone.addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
        clone.addProperty("starting_bid", price);
        fake.publish(page(clone));
        return System.currentTimeMillis();
    }

    /** Milliseconds from {@code since} until a flip line newer than the last one is announced. */
    private static long awaitFlip(Session c, long since) throws Exception {
        Object before = c.onClient(mc -> Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest"));
        while (System.currentTimeMillis() - since < 20_000) {
            if (c.onClient(mc -> Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest")) != before) {
                return System.currentTimeMillis() - since;
            }
            sleepTicks(c, 50);
        }
        c.check(false, "the new listing was not announced in 20 s");
        return 20_000;
    }

    static void sleepTicks(Session c, long ms) throws Exception {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            Thread.sleep(25);
            c.ctx().waitTicks(1);
        }
    }

    /** Page 0 as Hypixel serves it: Last-Modified, 304 to an If-Modified-Since that still matches. */
    static final class FakePage {
        final com.sun.net.httpserver.HttpServer server;
        final AtomicInteger requests = new AtomicInteger();
        final AtomicInteger unchanged = new AtomicInteger();
        volatile int status = 200;
        private volatile String body;
        private volatile String modified;
        private int version;

        FakePage() throws IOException {
            server = com.sun.net.httpserver.HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", x -> {
                if (!x.getRequestURI().getPath().endsWith("/skyblock/auctions")) {
                    x.sendResponseHeaders(404, -1);
                    x.close();
                    return;
                }
                requests.incrementAndGet();
                if (status != 200) {
                    x.sendResponseHeaders(status, -1);
                } else if (modified.equals(x.getRequestHeaders().getFirst("If-Modified-Since"))) {
                    unchanged.incrementAndGet();
                    x.sendResponseHeaders(304, -1);
                } else {
                    byte[] out = body.getBytes(StandardCharsets.UTF_8);
                    x.getResponseHeaders().add("Last-Modified", modified);
                    x.sendResponseHeaders(200, out.length);
                    x.getResponseBody().write(out);
                }
                x.close();
            });
            server.start();
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }

        synchronized void publish(String page) {
            body = page;
            modified = "v" + ++version;
        }
    }

    /** His clicks: every wrapped row of the flip line, then the same flip stacked "(x2)" by Chat Hider. */
    private static void clickWholeLine(Session c, String id, String body) throws Exception {
        ChatBatchSuite.openChat(c);
        int rows = ChatBatchSuite.rows(c, "[AH Advisor]").size();
        c.check(rows > 0, "no AH Advisor line in chat");
        for (int i = 0; i < rows; i++) {
            clickRow(c, id, i);
        }
        try (HxKit.Settings hider = new HxKit.Settings(c).with("chattidy.ChatTidyConfig", "Enabled", true)
                .with("chattidy.ChatTidyConfig", "StackDuplicates", true)) {
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            for (int i = 0; i < 2; i++) {
                c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipper", "resetForTest"));
                c.onClient(mc -> Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", body, 0L));
                c.waitUntil("the flip announced again",
                        mc -> Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest") != null, 100);
                c.ctx().waitTicks(2);
            }
            c.check(c.onClient(mc -> String.valueOf(Mod.staticCall("chattidy.ChatTidy", "testChatLines", 6)))
                    .contains("(x"), "premise: the repeated flip line stacked");
            clickRow(c, id, 0);
        }
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
    }

    /** One plain left click near the start of the newest flip line's row {@code i}; it must send the command once. */
    private static void clickRow(Session c, String id, int i) throws Exception {
        String want = "viewauction " + id;
        long before = c.commands().stream().filter(want::equals).count();
        ChatBatchSuite.openChat(c);
        ChatBatchSuite.Row r = ChatBatchSuite.rows(c, "[AH Advisor]").get(i);
        ChatBatchSuite.click(c, r.x() * 2, r.y(), 0, 0);
        c.waitUntil("a click on row " + i + " (\"" + r.line() + "\") to run /" + want,
                mc -> c.commands().stream().filter(want::equals).count() == before + 1, 60);
        // The auction it opens would otherwise land on the chat screen of the next click.
        c.waitUntil("the auction to open", mc -> McCompat.screen(mc) != null
                && McCompat.screen(mc).getTitle().getString().contains("BIN Auction View"), 100);
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
    }

    /** The AH Flipper card's row whose label starts with {@code label}, built fresh. */
    private static net.minecraft.client.gui.components.AbstractWidget flipperRow(String label) {
        for (net.minecraft.client.gui.components.AbstractWidget w : BazaarFlipCustomCases.build("gui.tab.AhFlipperTab")) {
            if (w.getMessage().getString().startsWith(label)) {
                return w;
            }
        }
        return null;
    }

    private static boolean macroRunning(Session c) {
        return c.onClient(mc -> (Boolean) Mod.staticCall("ahflip.AhFlipMacro", "isRunning"));
    }

    /**
     * {@code card} (3172, mod ahflip-start-1215): the switch only arms the macro. A flip found with it on is not bought;
     * the card's Start button starts it, the next flip is bought, and Stop ends it. 2796 starts through the same toggle.
     */
    /** {@code his} for an auction that is gone: /viewauction opens nothing and Hypixel says so (his 12-15 log, 11:05 PM). */
    private static final String GONE = "gone";

    private static void auctionGone(Session c, String id, long mark) {
        for (int i = 0; i < 200 && !c.commands().contains("viewauction " + id); i++) {
            c.ctx().waitTicks(1);
        }
        c.check(c.commands().contains("viewauction " + id), "premise: the macro never sent /viewauction: " + c.commands());
        c.hx().chat("§cThis auction wasn't found!");
        long t0 = System.currentTimeMillis();
        String status = "";
        while (System.currentTimeMillis() - t0 < 8_000 && !status.endsWith("|IDLE")) {
            c.ctx().waitTicks(1);
            status = c.onClient(mc -> String.valueOf(Mod.staticCall("ahflip.AhFlipMacro", "statusForTest")));
        }
        long ms = System.currentTimeMillis() - t0;
        c.check(status.startsWith("0|false|") && status.endsWith("|IDLE"), "macro status " + status);
        c.check(ms < 2_000, "the macro waited " + ms + " ms on an auction Hypixel said is gone");
        c.check(LogTap.since(mark).stream().noneMatch(l -> l.contains("Macro failed on")), "counted as a failed buy: "
                + LogTap.since(mark).stream().filter(l -> l.contains("Macro failed on")).toList());
        c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("Macro dropped")), "no drop line in the log");
        c.check(macroRunning(c), "the macro stopped");
        c.note("auction gone: dropped after " + ms + " ms, not counted, still running");
    }

    static void ahFlipper(Session c, boolean macro, boolean card) throws Exception {
        ahFlipper(c, macro, card, null);
    }

    /** {@code his} (1216, 1222): the title of a menu he opened himself in the window, a BIN Auction View of another item
     *  at another price or no auction at all: the macro must not click in it, must leave it open, and buys nothing. */
    static void ahFlipper(Session c, boolean macro, boolean card, String his) throws Exception {
        ahFlipper(c, macro, card, his, null);
    }

    /** {@code how} (1222-menu-ahflip-same-*): his own action beside the macro's, see {@link SameTickActs#menuRound}. */
    static void ahFlipper(Session c, boolean macro, boolean card, String his, String how) throws Exception {
        if (!newMod(c)) {
            return;
        }
        if (card && !Mod.isCheat()) {
            c.skipLegit("legit jar: no AH Flipper card rows");
            return;
        }
        if (macro && !Mod.isCheat()) {
            c.note("legit jar: no macro");
            boolean main = c.onClient(mc -> {
                Object cfg = Mod.staticCall("ahflip.AhFlipConfig", "getInstance");
                Mod.call(cfg, "setFlipperEnabled", true);
                boolean active = (Boolean) Mod.call(cfg, "isFlipperEnabled");
                Mod.call(cfg, "setFlipperEnabled", false);
                return active;
            });
            c.check(!main, "the legit jar's macro is active");
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        SameTickActs.Round round = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
            });
            Object[] m = seedMarket(c, 1, false);
            c.check(m != null, "no item with a BIN in the fixture");
            if (m == null) {
                return;
            }
            long lowest = (Long) m[1];
            JsonObject clone = fixtureAuction((String) m[2]);
            c.check(clone != null, "fixture auction " + m[2] + " not found");
            if (clone == null) {
                return;
            }
            String id = UUID.randomUUID().toString().replace("-", "");
            clone = clone.deepCopy();
            clone.addProperty("uuid", id);
            clone.addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
            long price = Math.max(1, lowest / 2);
            clone.addProperty("starting_bid", price);
            String name = clone.get("item_name").getAsString().replaceAll("§.", "");
            cfg.set("ahflip.AhFlipConfig", "MinListings", 1)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfit", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfitPercent", 2)
                    .set("ahflip.AhFlipConfig", "MaxBuyPrice", 0L)
                    // Each card alone: the macro buys with the Advisor off.
                    .set("ahflip.AhFlipConfig", "AdvisorEnabled", false)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false);
            if (macro) {
                cfg.set("ahflip.AhFlipConfig", "MacroMaxBuys", 0); // Infinite: a buy must not halt it
                JsonObject confirm = FlipCroesusCases.menu("Confirm Purchase", 3, Map.of(
                        11, FlipCroesusCases.item("minecraft:green_terracotta", "§aConfirm Purchase"),
                        13, FlipCroesusCases.item("minecraft:paper", "§eBUYING ITEM:"),
                        15, FlipCroesusCases.item("minecraft:red_terracotta", "§cCancel")),
                        Map.of(11, FlipCroesusCases.closeWith(String.format("You purchased %s for %,d coins!", name, price))));
                JsonObject view = FlipCroesusCases.menu(his == null ? "BIN Auction View" : his, 6, Map.of(
                        13, FlipCroesusCases.item("minecraft:paper", his != null ? "§fSomeone Else's Thing" : "§f" + name),
                        31, FlipCroesusCases.item("minecraft:gold_nugget", "§6Buy Item Right Now",
                                String.format("§7Price: §6%,d coins", his != null ? price * 3 + 11 : price)),
                        49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                        Map.of(31, FlipCroesusCases.open(confirm)));
                c.hx().call("menu.onCommand", Hx.args("name", "viewauction", "menu", GONE.equals(his) ? JsonNull.INSTANCE : view));
            } else {
                JsonObject view = FlipCroesusCases.menu("BIN Auction View", 6, Map.of(
                        13, FlipCroesusCases.item("minecraft:paper", "§f" + name)), Map.of());
                c.hx().call("menu.onCommand", Hx.args("name", "viewauction", "menu", view));
            }
            String body = page(clone);
            int found = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", body, 0L));
            c.check(found == 1, "flips found in a page with one BIN at half its lowest (" + price + " vs " + lowest + "): "
                    + found);
            long mark = LogTap.mark();
            cfg.set("ahflip.AhFlipConfig", macro ? "FlipperEnabled" : "AdvisorEnabled", true);
            if (!macro) {
                c.waitUntil("the flip announced", mc -> Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest") != null, 100);
                Component open = c.onClient(mc -> (Component) Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest"));
                ClickEvent click = open == null ? null : open.getStyle().getClickEvent();
                String command = click instanceof ClickEvent.RunCommand rc ? rc.command() : String.valueOf(click);
                c.check(("/viewauction " + id).equals(command), "the [Open] runs \"" + command + "\", want /viewauction " + id);
                c.check(LogTap.since(mark).stream().anyMatch(l -> l.contains("[CHAT]") && l.contains("[Open]")),
                        "no chat line with [Open]");
                clickWholeLine(c, id, body);
                c.note("Background: " + name + " at " + price + " (lowest " + lowest + ") announced; a click on any row "
                        + "of the line, and on its stack, ran " + command);
                return;
            }
            boolean startable = c.onClient(mc -> {
                try {
                    Mod.cls("ahflip.AhFlipMacro").getMethod("isRunning");
                    return true;
                } catch (ReflectiveOperationException e) {
                    return false;
                }
            });
            if (card) {
                c.check(startable, "AhFlipMacro has no isRunning: the card has no Start");
                if (!startable) {
                    return;
                }
            }
            if (startable) {
                // Armed, not started: the flip judged above drains and nothing is sent.
                sleepTicks(c, 1500);
                c.check(!macroRunning(c), "the macro runs with the switch on and Start never pressed");
                c.check(c.commands().stream().noneMatch(x -> x.startsWith("viewauction")),
                        "bought without Start: " + c.commands());
                if (card) {
                    c.check(c.onClient(mc -> flipperRow("Start Key") != null), "no Start Key row on the AH Flipper card");
                    boolean pressed = c.onClient(mc -> {
                        Object b = flipperRow("Start");
                        if (b == null || flipperRow("Stop") != null) {
                            return false;
                        }
                        Mod.call(b, "press");
                        return true;
                    });
                    c.check(pressed, "no Start button on the AH Flipper card (or it reads Stop while idle)");
                    if (!pressed) {
                        return;
                    }
                    c.check(c.onClient(mc -> flipperRow("Stop") != null && flipperRow("Start Key") != null),
                            "the card does not show Stop once started");
                } else {
                    c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipMacro", "toggle"));
                }
                c.check(macroRunning(c), "Start did not start the macro");
                round = how == null ? null : SameTickActs.menuRound(c, how);
                c.ctx().runOnClient(mc -> {
                    Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                    Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", body, 0L);
                });
            }
            if (GONE.equals(his)) {
                auctionGone(c, id, mark);
                return;
            }
            if (his != null) {
                c.waitUntil("his menu up", mc -> McCompat.screen(mc) != null
                        && McCompat.screen(mc).getTitle().getString().contains(his), 200);
                sleepTicks(c, 3000);
                String status = c.onClient(mc -> String.valueOf(Mod.staticCall("ahflip.AhFlipMacro", "statusForTest")));
                boolean stillOpen = c.onClient(mc -> McCompat.screen(mc) != null
                        && McCompat.screen(mc).getTitle().getString().contains(his));
                c.note(his + ": status " + status + ", clicks " + FlipCroesusCases.allClicks(c) + ", commands "
                        + c.commands() + ", still open " + stillOpen);
                c.check(c.commands().contains("viewauction " + id), "premise: the macro never sent /viewauction: " + c.commands());
                c.check(FlipCroesusCases.clicksOn(c, his).isEmpty(),
                        "the macro clicked in a menu that is not the flip's: " + FlipCroesusCases.clicksOn(c, his));
                c.check(status.startsWith("0|") && status.endsWith("|IDLE"), "the macro bought or is still mid-buy: " + status);
                c.check(stillOpen, "the macro closed the menu he had open");
                return;
            }
            Predicate<Minecraft> bought = mc -> String.valueOf(Mod.staticCall("ahflip.AhFlipMacro", "statusForTest")).startsWith("1|");
            if (round == null) {
                c.waitUntil("the macro to buy", bought, 400);
            } else {
                round.until("the macro to buy", bought, 400);
                round.judgeMenu("AH Flipper, his " + how);
            }
            String status = c.onClient(mc -> String.valueOf(Mod.staticCall("ahflip.AhFlipMacro", "statusForTest")));
            c.check(status.startsWith("1|false|"), "macro status " + status + "; clicks " + FlipCroesusCases.allClicks(c)
                    + "; commands " + c.commands());
            c.check(c.commands().contains("viewauction " + id), "server commands " + c.commands());
            // his own click ("click") goes in the last slot of his inventory, under the menu's rows
            List<Integer> onView = FlipCroesusCases.clicksOn(c, "BIN Auction View").stream().filter(slot -> slot < 54).toList();
            List<Integer> onConfirm = FlipCroesusCases.clicksOn(c, "Confirm Purchase").stream().filter(slot -> slot < 27).toList();
            c.check(onView.equals(List.of(31)), "BIN Auction View clicks " + onView);
            c.check(onConfirm.equals(List.of(11)), "Confirm Purchase clicks " + onConfirm);
            String key = (String) m[0];
            long relist = c.onClient(mc -> (Long) Mod.staticCall("ahflip.AhPriceCopier", "remembered", key));
            c.check(relist > price, "relist price left for the copier: " + relist);
            c.check(c.onClient(mc -> Mod.staticCall("ahflip.AhFlipper", "lastOpenForTest")) == null,
                    "a flip line was announced with the AH Advisor off");
            if (card) {
                c.ctx().runOnClient(mc -> Mod.call(flipperRow("Stop"), "press"));
                c.check(!macroRunning(c), "Stop on the card left the macro running");
                c.check(c.onClient(mc -> flipperRow("Start") != null && flipperRow("Stop") == null),
                        "the card does not show Start again after Stop");
                int sent = c.commands().size();
                c.ctx().runOnClient(mc -> {
                    Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                    Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", body, 0L);
                });
                sleepTicks(c, 1500);
                c.check(c.commands().size() == sent, "bought after Stop: " + c.commands());
            }
            c.note("Macro: bought " + name + " at " + price + " (lowest " + lowest + "), clicks "
                    + FlipCroesusCases.allClicks(c) + "; relist at " + relist);
        } finally {
            if (round != null) {
                round.close();
                c.server().command("clear @a");
            }
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            c.hx().call("menu.onCommand", Hx.args("name", "viewauction", "menu", JsonNull.INSTANCE));
            MenuKit.reset(c);
        }
    }
}
