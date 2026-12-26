package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * flipolder-1223: the Bazaar Flipper lists at the price it decided. It always clicked Best Offer -0.1, so stock it meant to
 * hold at cost went up at a loss, and nothing looked at the price on Confirm Sell Offer.
 * <ul>
 *   <li>1223-menu-bzflip-offer-held: the best offer is under what the stock cost. The offer goes up at cost through Custom
 *       Price; one the flipper decided to sell under cost goes up at the price it decided, not at the best offer.</li>
 *   <li>1223-menu-bzflip-offer-undercut: undercut between the price page and the confirm page. It goes back instead of
 *       confirming, then lists at cost. A best offer that moved but still pays is undercut as before.</li>
 *   <li>1223-menu-bzflip-offer-own: the best offer is his own, placed by hand: matched, as decided.</li>
 *   <li>1223-menu-bzflip-offer-refused: Hypixel sends the price page again instead of taking the price. The stock is left
 *       with him and named in chat; the session goes on without it (here: ends, the market has one product).</li>
 *   <li>1223-menu-bzflip-live-bid: the price page's own "Unit price" says the buy no longer pays: skipped there.</li>
 * </ul>
 * The two pages are the fixtures reskin-bazaar-offer-price and reskin-bazaar-confirm-sell. The words on Hypixel's price sign
 * are not known; the ones here are made up.
 */
final class BzOfferPrice1223Cases {

    private static final String AP = "bazaarflip.BazaarFlipAutopilot";
    private static final String ACTION = "bazaarflip.autopilot.FlipAction$";
    private static final String OFFER_PRICE = "At what price are you selling?";
    private static final String BID_PRICE = "How much do you want to pay?";
    private static final String CONFIRM = "Confirm Sell Offer";
    private static final BazaarFlipCustomCases.Product PUFFER = BazaarFlipCustomCases.PUFFER;
    private static final double EACH = 1_900.0;
    private static final double NPC = 2_400.0;
    /** What {@link #EACH} is after the Bazaar's 1.25% tax: 1,924.05, up to the next 0.1. */
    private static final double AT_COST = 1_924.1;

    private BzOfferPrice1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-bzflip-offer-held", BzOfferPrice1223Cases::held);
        MenuSuite.test(s, "1223-menu-bzflip-offer-undercut", BzOfferPrice1223Cases::undercut);
        MenuSuite.test(s, "1223-menu-bzflip-offer-own", BzOfferPrice1223Cases::own);
        MenuSuite.test(s, "1223-menu-bzflip-offer-refused", BzOfferPrice1223Cases::refused);
        MenuSuite.test(s, "1223-menu-bzflip-live-bid", BzOfferPrice1223Cases::liveBid);
    }

    // ---- the pages --------------------------------------------------------------------------------------------------

    private static String coins(double price) {
        return String.format(Locale.US, "%,.1f", price);
    }

    private static JsonObject pick(String item, String name, String price) {
        return FlipCroesusCases.item(item, "§6" + name, "§8Sell Offer Setup", "", "§7Selling: §a500§7x",
                "§7Unit price: §6" + price + " coins", "", "§eClick to proceed!");
    }

    /** Confirm Sell Offer at {@code price}. Its button takes the offer: {@link #listed} reads the price off the action. */
    private static JsonObject confirm(String price) {
        JsonObject place = new JsonObject();
        place.addProperty("close", true);
        place.addProperty("listedAt", price);
        return FlipCroesusCases.menu(CONFIRM, 4, Map.of(
                13, FlipCroesusCases.item("minecraft:map", "§6Sell Offer", "§8Bazaar", "", "§7Price per unit: §6" + price + " coins",
                        "", "§7Selling: §a500§7x §f" + PUFFER.name(), "", "§8Current tax: 1.25%", "", "§eClick to submit order!"),
                30, FlipCroesusCases.item("minecraft:arrow", "§aGo Back", "§7To picking price."),
                31, FlipCroesusCases.item("minecraft:barrier", "§cCancel Sell Offer")),
                Map.of(13, place));
    }

    /** The price page with the best offer at {@code best}. Custom Price asks on a sign, then opens {@code typed}. */
    private static JsonObject pricePage(double best, JsonObject typed) {
        JsonArray lines = new JsonArray();
        List.of("", "^^^^^^^^^^^^^^^", "Set the price", "of one unit").forEach(lines::add);
        JsonObject sign = new JsonObject();
        sign.add("lines", lines);
        sign.add("then", typed);
        JsonObject custom = new JsonObject();
        custom.add("sign", sign);
        double under = best - 0.1;
        return FlipCroesusCases.menu(OFFER_PRICE, 4, Map.of(
                10, pick("minecraft:gold_nugget", "Same as Best Offer", coins(best)),
                12, pick("minecraft:gold_nugget", "Best Offer -0.1", coins(under)),
                14, pick("minecraft:golden_horse_armor", "10% of Spread", coins(best - 5)),
                16, FlipCroesusCases.item("minecraft:oak_sign", "§6Custom Price", "§8Sell Offer Setup", "", "§7Selling: §a500§7x",
                        "", "§eClick to specify!"),
                30, FlipCroesusCases.item("minecraft:arrow", "§aGo Back", "§7To " + PUFFER.name()),
                31, FlipCroesusCases.item("minecraft:barrier", "§cCancel Sell Offer")),
                Map.of(10, FlipCroesusCases.open(confirm(coins(best))), 12, FlipCroesusCases.open(confirm(coins(under))), 16, custom));
    }

    /** The Bazaar's search page of the product, whose product page opens {@code next} from {@code slot}. */
    private static JsonObject bazaar(int slot, JsonObject next) {
        JsonObject front = BazaarFlipCustomCases.bazaar(PUFFER, BazaarFlipCustomCases.instant(PUFFER,
                BazaarFlipCustomCases.PUFFER_CUT, EACH, "71,680", BazaarFlipCustomCases.Sign.normal(), 3));
        front.getAsJsonObject("on").getAsJsonObject("11").getAsJsonObject("open").getAsJsonObject("on")
                .add(String.valueOf(slot), FlipCroesusCases.open(next));
        return front;
    }

    private static AutoCloseable world(Session c, JsonObject bazaar) {
        AutoCloseable w = BazaarFlipCustomCases.world(c, PUFFER, 5_000, EACH, NPC, 0, 10, false);
        c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", bazaar));
        c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(NPC, 0, null)));
        return w;
    }

    // ---- the session ------------------------------------------------------------------------------------------------

    private static Object make(String type, Object... args) {
        try {
            Constructor<?> k = Mod.cls(type).getDeclaredConstructors()[0];
            k.setAccessible(true);
            return k.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(type, e);
        }
    }

    private static String stopped(Session c) {
        return (BazaarFlipCustomCases.running(c) ? "" : "; it stopped with " + BazaarFlipCustomCases.stopReason(c)) + "; clicks "
                + FlipCroesusCases.allClicks(c);
    }

    /** Starts a session and, between its first buy and the sale of it, queues {@code next} as a relist does. */
    private static void queue(Session c, Object next, List<?> orders) {
        String refusal = FlipCroesusCases.start(c);
        c.check(refusal == null, "start refused: " + refusal);
        boolean queued = false;
        for (int i = 0; i < 1200 && !queued && BazaarFlipCustomCases.running(c); i++) {
            queued = c.onClient(mc -> {
                Object n = ((Map<?, ?>) Mod.field(AP, "holdings")).get(PUFFER.id());
                if (n == null || ((Number) n).longValue() < 1 || Mod.field(AP, "action") != null) {
                    return false;
                }
                Mod.setField(AP, "followUp", next);
                Mod.setField(AP, "followUpRelists", 1);
                if (orders != null) {
                    Mod.setField(AP, "orders", orders);
                }
                return true;
            });
            c.ctx().waitTicks(1);
        }
        c.check(queued, "premise: it never held stock" + stopped(c));
    }

    private static Object offer(double price) {
        return make(ACTION + "PlaceSellOffer", PUFFER.id(), PUFFER.name(), price, 500L, "relist of SELL|" + price);
    }

    /** The prices the server took a sell offer at. */
    private static List<String> listed(Session c) {
        List<String> out = new ArrayList<>();
        for (JsonObject e : c.events("menu.action")) {
            if (e.getAsJsonObject("action").has("listedAt")) {
                out.add(e.getAsJsonObject("action").get("listedAt").getAsString());
            }
        }
        return out;
    }

    /** Offers and clicks add up over the whole case, and some cases run two sessions: those after the first {@code had}. */
    private static <T> List<T> since(List<T> all, int had) {
        return List.copyOf(all.subList(had, all.size()));
    }

    /** Waits for one offer more than the {@code had} of before, takes its units as Hypixel does, and ends the session. */
    private static List<String> awaitListed(Session c, int had) {
        for (int i = 0; i < 600 && listed(c).size() == had && BazaarFlipCustomCases.running(c); i++) {
            c.ctx().waitTicks(1);
        }
        c.server().command("clear @a");
        c.ctx().waitTicks(20);
        FlipCroesusCases.requestStop(c);
        c.ctx().waitTicks(5);
        return since(listed(c), had);
    }

    /** What the session typed on price signs: every sign line but the whole amounts of its buys. */
    private static List<String> prices(Session c, int buys) {
        List<String> all = BazaarFlipCustomCases.signAmounts(c);
        return all.subList(Math.min(buys, all.size()), all.size());
    }

    /** One listing decided at {@code decided} with the best offer at {@code best}: the clicks on the price page and the price listed. */
    private static void listing(Session c, String what, double decided, double best, List<?> orders, int slot, String want)
            throws Exception {
        int had = listed(c).size();
        int clicked = FlipCroesusCases.clicksOn(c, OFFER_PRICE).size();
        try (AutoCloseable w = world(c, bazaar(16, pricePage(best, confirm("{line}"))))) {
            queue(c, offer(decided), orders);
            int buys = BazaarFlipCustomCases.signAmounts(c).size();
            List<String> got = awaitListed(c, had);
            List<Integer> clicks = since(FlipCroesusCases.clicksOn(c, OFFER_PRICE), clicked);
            c.check(!clicks.isEmpty(), what + ": it never reached the price page" + stopped(c));
            c.check(got.equals(List.of(want)), what + ": decided " + decided + ", best offer " + best + ", bought at " + EACH
                    + ", listed at " + got + ", want " + want + " (price page clicks " + clicks + ", typed " + prices(c, buys) + ")"
                    + stopped(c));
            c.check(clicks.equals(List.of(slot)), what + ": price page clicks " + clicks + ", want " + slot);
            c.note(what + ": decided " + decided + ", best offer " + best + ": clicked " + clicks + ", listed at " + got);
        }
    }

    // ---- the cases --------------------------------------------------------------------------------------------------

    static void held(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        listing(c, "held at cost", AT_COST, 1_500.0, null, 16, String.valueOf(AT_COST));
        listing(c, "decided under cost", 1_700.0, 1_500.0, null, 16, "1700");
    }

    static void undercut(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        listing(c, "the market moved, it still pays", 2_500.0, 2_300.0, null, 12, "2,299.9");
        JsonObject late = pricePage(2_300.0, confirm("{line}"));
        JsonObject lower = FlipCroesusCases.open(confirm("1,499.9"));
        JsonObject rebind = new JsonObject();
        rebind.addProperty("name", "bz");
        rebind.add("menu", bazaar(16, pricePage(1_500.0, confirm("{line}"))));
        lower.add("rebind", rebind);
        late.getAsJsonObject("on").add("12", lower);
        int had = listed(c).size();
        int clicked = FlipCroesusCases.clicksOn(c, OFFER_PRICE).size();
        try (AutoCloseable w = world(c, bazaar(16, late))) {
            queue(c, offer(2_299.9), null);
            List<String> got = awaitListed(c, had);
            List<Integer> clicks = since(FlipCroesusCases.clicksOn(c, OFFER_PRICE), clicked);
            c.check(clicks.equals(List.of(12, 16)) && got.equals(List.of(String.valueOf(AT_COST))), "undercut to 1,500 after the"
                    + " price page: price page clicks " + clicks + ", listed at " + got + ", want 12 then 16 and " + AT_COST + stopped(c));
            c.note("undercut to 1,500 between the pages: clicks " + clicks + ", listed at " + got);
        }
    }

    static void own(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        Object his = make("bazaarflip.autopilot.FlipOrder", false, PUFFER.id(), PUFFER.name(), 64L, 0L, 2_300.0, 0L, 0.0, false,
                false, -1L, 0, false);
        listing(c, "his own offer is the best", 2_300.0, 2_300.0, List.of(his), 10, "2,300.0");
    }

    static void refused(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        JsonObject again = pricePage(1_500.0, confirm("{line}"));
        try (AutoCloseable w = world(c, bazaar(16, pricePage(1_500.0, again)))) {
            long mark = LogTap.mark();
            queue(c, offer(AT_COST), null);
            for (int i = 0; i < 600 && listed(c).isEmpty() && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            boolean ran = BazaarFlipCustomCases.running(c);
            String how = stopped(c);
            FlipCroesusCases.requestStop(c);
            c.check(FlipCroesusCases.clicksOn(c, OFFER_PRICE).equals(List.of(16)) && listed(c).isEmpty(), "price page clicks "
                    + FlipCroesusCases.clicksOn(c, OFFER_PRICE) + ", listed at " + listed(c) + ", want one try and no offer" + how);
            c.check(FlipMarket.logged(mark, "Hypixel did not take " + AT_COST + " each"), "nothing said about the stock it kept" + how);
            c.check(!ran, "still running 30 s later with nothing left to trade" + how);
            c.note("refused once: clicks " + FlipCroesusCases.clicksOn(c, OFFER_PRICE) + ", then ended: "
                    + BazaarFlipCustomCases.stopReason(c));
        }
    }

    static void liveBid(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        JsonObject confirm = FlipCroesusCases.menu("Confirm Buy Order", 4, Map.of(13, FlipCroesusCases.item("minecraft:map",
                "§aBuy Order", "§8Bazaar", "", "§7Price per unit: §62,500.1 coins", "", "§7Order: §a64§7x §f" + PUFFER.name())), Map.of());
        JsonObject price = FlipCroesusCases.menu(BID_PRICE, 4, Map.of(
                10, pick("minecraft:gold_nugget", "Same as Top Order", "2,500.0"),
                12, pick("minecraft:gold_nugget", "Top Order +0.1", "2,500.1"),
                16, FlipCroesusCases.item("minecraft:oak_sign", "§6Custom Price")),
                Map.of(10, FlipCroesusCases.open(confirm), 12, FlipCroesusCases.open(confirm)));
        JsonObject amount = FlipCroesusCases.menu("How many do you want?", 4, Map.of(
                10, FlipCroesusCases.item("minecraft:map", "§aBuy a stack!", "§8Buy Order Setup", "", "§7Amount: §a64§7x"),
                16, FlipCroesusCases.item("minecraft:oak_sign", "§aCustom Amount")),
                Map.of(10, FlipCroesusCases.open(price)));
        try (AutoCloseable w = world(c, bazaar(15, amount))) {
            long mark = LogTap.mark();
            queue(c, make(ACTION + "PlaceBuyOrder", PUFFER.id(), PUFFER.name(), 1_950.0, 64L, "relist of BUY"), null);
            for (int i = 0; i < 600 && !FlipMarket.logged(mark, "Skipping " + PUFFER.name()) && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            String how = stopped(c);
            FlipCroesusCases.requestStop(c);
            c.check(FlipCroesusCases.clicksOn(c, "How many do you want?").equals(List.of(10)), "premise: it never got to the price page" + how);
            c.check(FlipCroesusCases.clicksOn(c, BID_PRICE).isEmpty(), "the live bid of 2,500.1 sells to the NPC at 2,400, yet it clicked "
                    + FlipCroesusCases.clicksOn(c, BID_PRICE) + " on the price page" + how);
            c.check(FlipMarket.logged(mark, "the live bid (2,500.1) no longer sells at a profit"), "no reason said" + how);
            c.note("a live bid of 2,500.1 against the NPC's 2,400: skipped on the price page");
        }
    }
}
