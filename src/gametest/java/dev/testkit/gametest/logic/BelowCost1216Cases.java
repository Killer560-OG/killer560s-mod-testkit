package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 1216-logic-bzflip-below-cost: the Bazaar Flip Autopilot holds stock at what it cost and sells under it only when an offer
 * at cost would take longer than the cut-loss time (his rule: "it can sell below if it is going to take forever to sell
 * normally"). 100 units bought at 1,000 each; the cheapest offers are 5,000 at 950 and 5,000 at 1,000, then 1,100; the
 * best bid is 900. At cost (1,012.7 before tax) 10,000 units sell first.
 * <ul>
 *   <li>20,000 instant buys a day (half a day at cost): listed at cost, never Insta Sold or offered under it, also with the
 *       Insta Sell answer; an offer already at cost that is undercut waits instead of chasing.</li>
 *   <li>1,000 a day (10 days at cost): the smallest loss that sells within the time, one tick under the cheapest, and the
 *       reason starts "below cost".</li>
 *   <li>10 a day (even the top takes 10 days): Insta Sell, "below cost".</li>
 * </ul>
 */
final class BelowCost1216Cases {

    private static final String AP = "bazaarflip.autopilot.FlipAutopilot";
    private static final String ACT = "bazaarflip.autopilot.FlipAction$";
    private static final String A = "ENCHANTED_PUFFERFISH";
    private static final double COST = 1_000.0;

    private BelowCost1216Cases() {
    }

    private static JsonObject level(double price, long amount) {
        JsonObject o = new JsonObject();
        o.addProperty("pricePerUnit", price);
        o.addProperty("amount", amount);
        o.addProperty("orders", 3);
        return o;
    }

    private static List<?> market(double perDay) {
        JsonObject qs = new JsonObject();
        qs.addProperty("productId", A);
        qs.addProperty("buyPrice", 950.0);
        qs.addProperty("sellPrice", 900.0);
        qs.addProperty("buyVolume", 15_000);
        qs.addProperty("sellVolume", 5_000);
        qs.addProperty("buyMovingWeek", (long) (perDay * 7));
        qs.addProperty("sellMovingWeek", (long) (perDay * 7));
        qs.addProperty("buyOrders", 5);
        qs.addProperty("sellOrders", 5);
        JsonArray offers = new JsonArray();
        offers.add(level(950.0, 5_000));
        offers.add(level(1_000.0, 5_000));
        offers.add(level(1_100.0, 5_000));
        JsonArray bids = new JsonArray();
        bids.add(level(900.0, 5_000));
        JsonObject p = new JsonObject();
        p.addProperty("product_id", A);
        p.add("quick_status", qs);
        p.add("buy_summary", offers);
        p.add("sell_summary", bids);
        JsonObject all = new JsonObject();
        all.add(A, p);
        JsonObject root = new JsonObject();
        root.addProperty("success", true);
        root.addProperty("lastUpdated", System.currentTimeMillis());
        root.add("products", all);
        return (List<?>) Mod.staticCall("auction.BazaarApi", "parseResponse", root.toString());
    }

    private static Object decide(List<?> products, boolean instaSell, Map<String, Long> held, Object... orders) {
        Object answers = Flip1101LogicCases.record("bazaarflip.autopilot.FlipPricing$Answers", false, true, false, instaSell);
        Object limits = Mod.staticCall(AP + "$Limits", "defaults");
        Object s = Flip1101LogicCases.record(AP + "$Situation", products, 40_000_000.0, held, Map.of(A, COST),
                List.of(orders), answers, BzOrders1215Cases.lookups(), limits, 0, Set.of(A));
        return Mod.staticCall(AP, "decide", s);
    }

    private static boolean is(Object action, String kind) {
        return Mod.cls(ACT + kind).isInstance(action);
    }

    private static String why(Object a) {
        return String.valueOf(Mod.call(a, "why"));
    }

    static void run(LogicCase c) {
        double atCost = Math.ceil(COST / (1 - 0.0125) / 0.1 - 1e-6) * 0.1;
        Map<String, Long> held = Map.of(A, 100L);

        Object fast = decide(market(20_000), false, held);
        c.check("fast market: a sell offer, not an Insta Sell at a loss", is(fast, "PlaceSellOffer"), String.valueOf(fast));
        if (is(fast, "PlaceSellOffer")) {
            double price = (Double) Mod.call(fast, "price");
            c.check("held at what it cost: offer at " + price + ", cost floor " + atCost, price >= atCost - 0.05,
                    String.valueOf(fast));
            c.check("no below-cost reason when it holds", !why(fast).startsWith("below cost"), why(fast));
        }
        Object fastInsta = decide(market(20_000), true, held);
        c.check("Insta Sell answer, fast market: not sold at a loss", !is(fastInsta, "InstaSell"), String.valueOf(fastInsta));
        c.check("Insta Sell answer, fast market: held on an offer at cost", is(fastInsta, "PlaceSellOffer")
                && (Double) Mod.call(fastInsta, "price") >= atCost - 0.05, String.valueOf(fastInsta));

        Object atFloor = Flip1101LogicCases.record("bazaarflip.autopilot.FlipOrder", false, A, "Enchanted Pufferfish", 100L,
                0L, Math.round(atCost * 10) / 10.0, 0L, 0.0, false, false, 120_000L, 0, true);
        Object wait = decide(market(20_000), false, Map.of(), atFloor);
        c.check("an offer at cost that is undercut waits there (no relist under cost, no cancel)",
                !is(wait, "Relist") && !is(wait, "Cancel"), String.valueOf(wait));

        Object slow = decide(market(1_000), false, held);
        c.check("10 days at cost: listed under it", is(slow, "PlaceSellOffer"), String.valueOf(slow));
        if (is(slow, "PlaceSellOffer")) {
            c.near("the smallest loss that sells in time: one tick under the cheapest", 949.9,
                    (Double) Mod.call(slow, "price"), 0.001);
            c.check("the reason names the loss", why(slow).startsWith("below cost"), why(slow));
        }
        Object slowRelist = decide(market(1_000), false, Map.of(), atFloor);
        c.check("10 days at cost: the offer at cost is relisted under it", is(slowRelist, "Relist")
                && why(slowRelist).startsWith("below cost"), String.valueOf(slowRelist));

        Object stuck = decide(market(10), false, held);
        c.check("even the top takes 10 days: Insta Sell below cost", is(stuck, "InstaSell")
                && why(stuck).startsWith("below cost"), String.valueOf(stuck));
    }
}
