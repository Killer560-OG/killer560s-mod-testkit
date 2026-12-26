package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 1215-logic-bzflip-orders: the Bazaar Flip Autopilot's decisions about the orders already in Manage Orders, on a fake
 * book of two products (answers: NPC, best percentage, Buy Order).
 * <ul>
 *   <li>An order of the player's that the session did not place keeps its product: no second order beside it, and a
 *       relist matches it instead of bidding over it.</li>
 *   <li>A buy order is relisted only while the new bid still pays, canceled when its own bid no longer pays, and canceled
 *       when it has not filled after the stale limit; a filled one is claimed.</li>
 *   <li>Fourteen orders the session did not place do not end the session (his account has 21 slots; "nothing on the
 *       Bazaar is profitable" at start, his 12-16 report); the slot stop names the slots once Hypixel has named the cap.</li>
 *   <li>Hypixel's order cooldown line and what may run during it.</li>
 * </ul>
 */
final class BzOrders1215Cases {

    private static final String AP = "bazaarflip.autopilot.FlipAutopilot";
    private static final String ACT = "bazaarflip.autopilot.FlipAction$";
    private static final String A = "ENCHANTED_PUFFERFISH";
    private static final String B = "LUMP_OF_MAGMA";
    private static final double NPC_A = 2_400.0;
    private static final double NPC_B = 50.0;

    private BzOrders1215Cases() {
    }

    private static JsonArray levels(double price) {
        JsonArray a = new JsonArray();
        JsonObject o = new JsonObject();
        o.addProperty("pricePerUnit", price);
        o.addProperty("amount", 5_000);
        o.addProperty("orders", 3);
        a.add(o);
        return a;
    }

    private static void product(JsonObject all, String id, double topBid, double cheapestOffer) {
        JsonObject qs = new JsonObject();
        qs.addProperty("productId", id);
        qs.addProperty("buyPrice", cheapestOffer);
        qs.addProperty("sellPrice", topBid);
        qs.addProperty("buyVolume", 100_000);
        qs.addProperty("sellVolume", 100_000);
        qs.addProperty("buyMovingWeek", 700_000);
        qs.addProperty("sellMovingWeek", 700_000);
        qs.addProperty("buyOrders", 5);
        qs.addProperty("sellOrders", 5);
        JsonObject o = new JsonObject();
        o.addProperty("product_id", id);
        o.add("quick_status", qs);
        o.add("buy_summary", levels(cheapestOffer));
        o.add("sell_summary", levels(topBid));
        all.add(id, o);
    }

    /** The two products with {@code topBidA} as A's best buy order. */
    private static List<?> market(double topBidA) {
        return market(topBidA, 2_500.0);
    }

    private static List<?> market(double topBidA, double offerA) {
        JsonObject all = new JsonObject();
        product(all, A, topBidA, offerA);
        product(all, B, 30.0, 60.0);
        JsonObject root = new JsonObject();
        root.addProperty("success", true);
        root.addProperty("lastUpdated", System.currentTimeMillis());
        root.add("products", all);
        return (List<?>) Mod.staticCall("auction.BazaarApi", "parseResponse", root.toString());
    }

    static Object lookups() {
        Class<?> itf = Mod.cls("bazaarflip.autopilot.FlipPricing$Lookups");
        return Proxy.newProxyInstance(itf.getClassLoader(), new Class<?>[]{itf}, (proxy, m, args) -> switch (m.getName()) {
            case "npcPrice" -> A.equals(args[0]) ? (Double) NPC_A : B.equals(args[0]) ? (Double) NPC_B : null;
            case "stackSize" -> 64;
            case "room" -> -1L;
            case "npcRemaining" -> 500_000_000.0;
            case "orderLimit" -> 71_680L;
            case "hashCode" -> 1;
            case "equals" -> proxy == args[0];
            default -> "lookups";
        });
    }

    private static Object buyOrder(String id, String name, long amount, long filled, double price, boolean claimable,
                                   long ageMs, boolean ours) {
        return Flip1101LogicCases.record("bazaarflip.autopilot.FlipOrder", true, id, name, amount, filled, price,
                claimable ? filled : 0L, 0.0, claimable, false, ageMs, 0, ours);
    }

    private static Object decide(List<?> products, Object limits, Object... orders) {
        return decide(false, products, limits, orders);
    }

    /**
     * 1216-logic-bzflip-order-fallback: with the Insta Buy answer and no Insta Buy that pays (every offer is over the NPC
     * price), the autopilot places buy orders instead of ending with "nothing is profitable"; an Insta Buy that pays
     * still goes first.
     */
    static void fallback(LogicCase c) {
        Object limits = Mod.staticCall(AP + "$Limits", "defaults");
        Object pays = decide(true, market(1_000.0, 2_000.0), limits);
        c.check("an Insta Buy under the NPC price goes first", is(pays, "InstaBuy") && A.equals(Mod.call(pays, "productId")),
                String.valueOf(pays));
        List<?> calm = market(1_000.0);
        Object order = decide(true, calm, limits);
        c.check("no Insta Buy pays: a buy order, not a stop", is(order, "PlaceBuyOrder"), String.valueOf(order));
        if (!is(order, "PlaceBuyOrder")) {
            return;
        }
        c.eq("the order is on the pufferfish", A, Mod.call(order, "productId"));
        c.near("bid one tick over the best", 1_000.1, (Double) Mod.call(order, "price"), 0.001);
        Object open = buyOrder(A, "Enchanted Pufferfish", (Long) Mod.call(order, "amount"), 0, 1_000.1, false, 5_000, true);
        Object next = decide(true, calm, limits, open);
        c.check("its order is open: no Insta Buy on that product, never a stop", !is(next, "Stop") && !is(next, "InstaBuy"),
                String.valueOf(next));
        Object filled = buyOrder(A, "Enchanted Pufferfish", 300, 300, 1_000.1, true, 30_000, true);
        c.check("the filled fallback order is claimed", is(decide(true, calm, limits, filled), "Collect"));
        Object[] three = new Object[3];
        for (int i = 0; i < three.length; i++) {
            three[i] = buyOrder(null, "Other Thing " + i, 64, 0, 5.0 + i, false, -1, false);
        }
        Object full = decide(true, calm, Mod.call(limits, "withMaxOpenOrders", 3), three);
        c.check("no order slot free: a stop, no order placed", is(full, "Stop"), String.valueOf(full));
    }

    /**
     * 1216-logic-bzflip-junk-bids: a buy order is never placed on a product whose best bid is under 1% of what a unit
     * sells for (his 12-15 log: Respite V at 1.1 against a 719k sale, Blessing VI at 0.5); a bid at 1% or more still is.
     */
    static void junk(LogicCase c) {
        Object limits = Mod.staticCall(AP + "$Limits", "defaults");
        Object junk = decide(market(10.0), limits);
        c.check("a 10-coin bid on a 2,400 sale: the other product", is(junk, "PlaceBuyOrder")
                && B.equals(Mod.call(junk, "productId")), String.valueOf(junk));
        Object fair = decide(market(30.0), limits);
        c.check("a 30-coin bid on a 2,400 sale still pays: the pufferfish", is(fair, "PlaceBuyOrder")
                && A.equals(Mod.call(fair, "productId")), String.valueOf(fair));
        Object bazaar = Flip1101LogicCases.record("bazaarflip.autopilot.FlipPricing$Answers", false, false, false, false);
        String P = "bazaarflip.autopilot.FlipPricing";
        Object book = market(1.0, 719_000.0).stream().filter(p -> A.equals(Mod.call(p, "productId"))).findFirst().orElse(null);
        c.check("junk book: no buy order price", Mod.staticCall(P, "price", book, bazaar, lookups(), 40_000_000.0) == null);
        Object real = market(10_000.0, 719_000.0).stream().filter(p -> A.equals(Mod.call(p, "productId"))).findFirst().orElse(null);
        c.check("a real bid on the same sale is priced", Mod.staticCall(P, "price", real, bazaar, lookups(), 40_000_000.0) != null);
    }

    /**
     * 1222-logic-bzflip-cooldown-instant: during Hypixel's order cooldown the decision passes over what places an order
     * (a buy order, the Insta Buy answer's buy-order fallback, a sell offer, a relist) and still takes an Insta Buy, an
     * Insta Sell or a cancel; without the cooldown the same books give the order.
     */
    static void cooldownInstant(LogicCase c) {
        List<?> cheapA = market(1_000.0, 2_000.0);
        List<?> calm = market(1_000.0);
        for (boolean cooling : new boolean[]{false, true}) {
            String when = cooling ? "on cooldown: " : "no cooldown: ";
            Object bid = decide(cooling, answers(true, false, false), calm, Map.of(), Map.of());
            c.check(when + "a buy order is " + (cooling ? "not placed" : "placed"), is(bid, "PlaceBuyOrder") != cooling,
                    String.valueOf(bid));
            Object buy = decide(cooling, answers(true, true, false), cheapA, Map.of(), Map.of());
            c.check(when + "an Insta Buy that pays runs", is(buy, "InstaBuy") && A.equals(Mod.call(buy, "productId")),
                    String.valueOf(buy));
            Object fallback = decide(cooling, answers(true, true, false), calm, Map.of(), Map.of());
            c.check(when + "the buy-order fallback is " + (cooling ? "not placed" : "placed"),
                    is(fallback, "PlaceBuyOrder") != cooling, String.valueOf(fallback));
            Object offer = decide(cooling, answers(false, false, false), calm, Map.of(A, 64L), Map.of(A, 900.0));
            c.check(when + "stock for a sell offer is " + (cooling ? "kept, never dumped" : "listed"), cooling
                    ? !is(offer, "PlaceSellOffer") && !is(offer, "InstaSell") : is(offer, "PlaceSellOffer"), String.valueOf(offer));
            Object sell = decide(cooling, answers(false, true, true), calm, Map.of(A, 64L), Map.of(A, 900.0));
            c.check(when + "an Insta Sell runs", is(sell, "InstaSell"), String.valueOf(sell));
            Object outbid = buyOrder(B, "Lump of Magma", 300, 0, 20.0, false, 120_000, true);
            Object relist = decide(cooling, answers(true, true, false), cheapA, Map.of(), Map.of(), outbid);
            c.check(when + (cooling ? "the outbid order waits, the Insta Buy runs" : "the outbid order is relisted"),
                    is(relist, cooling ? "InstaBuy" : "Relist"), String.valueOf(relist));
            Object noPay = buyOrder(A, "Enchanted Pufferfish", 300, 0, NPC_A, false, 120_000, true);
            Object cancel = decide(cooling, answers(true, true, false), market(NPC_A), Map.of(), Map.of(), noPay);
            c.check(when + "an order that no longer pays is canceled", is(cancel, "Cancel"), String.valueOf(cancel));
        }
        Object insta = Flip1101LogicCases.record(ACT + "InstaSell", A, "Enchanted Pufferfish", 64L, 990.0, "held");
        c.check("on cooldown: an Insta Sell may run", (Boolean) Mod.staticCall(AP, "runsOnCooldown", insta));
    }

    private static Object answers(boolean npc, boolean instaBuy, boolean instaSell) {
        return Flip1101LogicCases.record("bazaarflip.autopilot.FlipPricing$Answers", npc, true, instaBuy, instaSell);
    }

    private static Object decide(boolean cooling, Object answers, List<?> products, Map<String, Long> held,
                                 Map<String, Double> cost, Object... orders) {
        Object s = Flip1101LogicCases.record(AP + "$Situation", products, 40_000_000.0, held, cost, List.of(orders),
                answers, lookups(), Mod.staticCall(AP + "$Limits", "defaults"), 0, Set.of());
        return Mod.staticCall(AP, "decide", s, cooling);
    }

    private static Object decide(boolean instaBuy, List<?> products, Object limits, Object... orders) {
        Object answers = Flip1101LogicCases.record("bazaarflip.autopilot.FlipPricing$Answers", true, true, instaBuy, false);
        Object s = Flip1101LogicCases.record(AP + "$Situation", products, 40_000_000.0, Map.of(), Map.of(),
                List.of(orders), answers, lookups(), limits, 0, Set.of());
        return Mod.staticCall(AP, "decide", s);
    }

    private static boolean is(Object action, String kind) {
        return Mod.cls(ACT + kind).isInstance(action);
    }

    static void run(LogicCase c) {
        Object limits = Mod.staticCall(AP + "$Limits", "defaults");
        List<?> calm = market(1_000.0);

        Object first = decide(calm, limits);
        c.check("an empty book of his own: a buy order", is(first, "PlaceBuyOrder"), String.valueOf(first));
        if (!is(first, "PlaceBuyOrder")) {
            return;
        }
        String firstId = (String) Mod.call(first, "productId");
        c.eq("the best percentage is the pufferfish", A, firstId);
        c.near("bid one tick over the best", 1_000.1, (Double) Mod.call(first, "price"), 0.001);

        // His own order from before the session sits on the pufferfish at the best bid.
        Object his = buyOrder(A, "Enchanted Pufferfish", 500, 0, 1_000.0, false, -1, false);
        Object beside = decide(calm, limits, his);
        c.check("no second order on a product he already bids on", is(beside, "PlaceBuyOrder")
                && B.equals(Mod.call(beside, "productId")), String.valueOf(beside));

        // The session's order is outbid by his own other order: the relist matches it.
        Object outbid = buyOrder(A, "Enchanted Pufferfish", 300, 0, 900.0, false, 120_000, true);
        Object relist = decide(calm, limits, outbid, his);
        c.check("outbid: relisted", is(relist, "Relist"), String.valueOf(relist));
        if (is(relist, "Relist")) {
            c.near("the relist matches his own best bid", 1_000.0, (Double) Mod.call(relist, "newPrice"), 0.001);
        }
        Object relistAlone = decide(calm, limits, outbid);
        c.check("outbid by a stranger: one tick over", is(relistAlone, "Relist")
                && Math.abs((Double) Mod.call(relistAlone, "newPrice") - 1_000.1) < 0.001, String.valueOf(relistAlone));

        // The best bid has reached the NPC price: a relist would not pay.
        Object noPay = decide(market(NPC_A), limits, outbid);
        c.check("outbid past the sale price: canceled, not relisted", is(noPay, "Cancel"), String.valueOf(noPay));
        Object ownTop = buyOrder(A, "Enchanted Pufferfish", 300, 0, NPC_A, false, 120_000, true);
        Object topNoPay = decide(market(NPC_A), limits, ownTop);
        c.check("best bid but it no longer pays: canceled", is(topNoPay, "Cancel")
                && String.valueOf(Mod.call(topNoPay, "why")).contains("no longer pays"), String.valueOf(topNoPay));

        // Not filling.
        long stale = (Long) Mod.staticField(AP, "STALE_ORDER_MS");
        Object old = buyOrder(A, "Enchanted Pufferfish", 300, 0, 1_000.0, false, stale + 1_000, true);
        Object cancel = decide(calm, limits, old);
        c.check("best bid, nothing filled after the stale limit: canceled", is(cancel, "Cancel")
                && String.valueOf(Mod.call(cancel, "why")).contains("not filling"), String.valueOf(cancel));
        Object young = buyOrder(A, "Enchanted Pufferfish", 300, 0, 1_000.0, false, stale - 60_000, true);
        c.check("under the stale limit: kept", !is(decide(calm, limits, young), "Cancel"));
        Object filling = buyOrder(A, "Enchanted Pufferfish", 300, 150, 1_000.0, false, stale + 1_000, true);
        c.check("half filled after the stale limit: kept", !is(decide(calm, limits, filling), "Cancel"));
        Object partStale = buyOrder(A, "Enchanted Pufferfish", 300, 150, 1_000.0, true, stale + 1_000, true);
        c.check("a waiting part fill is claimed", is(decide(calm, limits, partStale), "Collect"));
        Object done = buyOrder(A, "Enchanted Pufferfish", 300, 300, 1_000.0, true, 30_000, true);
        c.check("a filled order is claimed", is(decide(calm, limits, done), "Collect"));

        // Fourteen orders he placed himself on other things.
        List<Object> fourteen = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            fourteen.add(buyOrder(null, "Other Thing " + i, 64, 0, 5.0 + i, false, -1, false));
        }
        Object many = decide(calm, limits, fourteen.toArray());
        c.check("14 orders of his own: still places one", is(many, "PlaceBuyOrder"), String.valueOf(many));
        Object capped = decide(calm, Mod.call(limits, "withMaxOpenOrders", 14), fourteen.toArray());
        c.check("14 of 14 slots: the stop names the slots", is(capped, "Stop") && String.valueOf(Mod.call(capped, "why"))
                .startsWith((String) Mod.staticField(AP, "STOP_SLOTS_TAKEN")), String.valueOf(capped));

        // Hypixel's order cooldown.
        String line = "[Bazaar] Placing orders is on cooldown for up to 1 minute!";
        Pattern cooldown = Mod.pattern("bazaarflip.BazaarFlipAutopilot", "ORDER_COOLDOWN");
        c.check("his cooldown line", cooldown.matcher(line).matches());
        c.check("cooldown line, forged", !cooldown.matcher("[MVP+] Bob: " + line).matches());
        c.eq("up to 1 minute", 60_000L, Mod.staticCall("bazaarflip.BazaarFlipAutopilot", "cooldownMs", line));
        c.eq("up to 3 minutes", 180_000L, Mod.staticCall("bazaarflip.BazaarFlipAutopilot", "cooldownMs",
                "[Bazaar] Placing orders is on cooldown for up to 3 minutes!"));
        c.check("on cooldown: a claim runs", (Boolean) Mod.staticCall(AP, "runsOnCooldown", decide(calm, limits, done)));
        c.check("on cooldown: a cancel runs", (Boolean) Mod.staticCall(AP, "runsOnCooldown", cancel));
        c.check("on cooldown: no new order", !(Boolean) Mod.staticCall(AP, "runsOnCooldown", first));
        c.check("on cooldown: no relist", !(Boolean) Mod.staticCall(AP, "runsOnCooldown", relistAlone));
        Object npcSale = Flip1101LogicCases.record(ACT + "SellToNpc", A, "Enchanted Pufferfish", 64L, NPC_A, "held");
        c.check("on cooldown: an NPC sale runs", (Boolean) Mod.staticCall(AP, "runsOnCooldown", npcSale));
    }
}
