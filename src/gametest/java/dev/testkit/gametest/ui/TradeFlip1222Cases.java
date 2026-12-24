package dev.testkit.gametest.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.Consumer;

/**
 * Trade Log flips (mod lowball-fliptracker): an item got in a trade and later sold on the Auction House (Hypixel's "You
 * collected N coins from selling ITEM to NAME in an auction!") is written onto its trade, and /tradelog shows what the
 * flip really made.
 * <ul>
 *   <li>1222-ui-tradelog-flip: a sale stamps the one trade that still holds the item (soldFor, soldAt) and the list shows
 *       its sale price, the AH fees and the real profit; a two-item trade reads "1 of 2" until both are sold and then
 *       its loss; an item name holding " to " is read whole; a sale with no trade, a second sale of a sold item, a
 *       stack and an item two trades hold are kept as unmatched and stamp nothing; a trade whose window was not seen
 *       takes its sale but shows no real profit; with the switch off a sale changes nothing.</li>
 * </ul>
 */
final class TradeFlip1222Cases {

    private static final String CFG = "lowball.LowballConfig";
    private static final String LOG = "lowball.TradeLog";
    private static final String CALC = "lowball.LowballCalc";
    private static final String TT_CFG = "chestvalue.TradeTotalConfig";

    private TradeFlip1222Cases() {
    }

    private static String coins(long v) {
        return (String) Mod.staticCall(CALC, "coins", v);
    }

    private static String signed(long v) {
        return ((Component) Mod.staticCall(CALC, "signed", v)).getString();
    }

    /** One trade with its window seen: I give {@code myCoins}, the partner gives {@code items}. */
    private static void trade(UiCase c, String with, String myCoins, String gaveLine, String... items) {
        net.minecraft.world.item.ItemStack[] stacks = new net.minecraft.world.item.ItemStack[items.length];
        for (int i = 0; i < items.length; i++) {
            int x = items[i].indexOf("x ");
            stacks[i] = Lowball1216Cases.item("FLIP_" + i, items[i].substring(x + 2), Integer.parseInt(items[i].substring(0, x)));
        }
        Lowball1216Cases.open(c, myCoins, stacks);
        Lowball1216Cases.close(c);
        lines(c, with, gaveLine, items);
    }

    private static void lines(UiCase c, String with, String gaveLine, String... items) {
        Lowball1216Cases.say(c, "Trade completed with " + with + "!");
        for (String item : items) {
            Lowball1216Cases.say(c, " + " + item);
        }
        Lowball1216Cases.say(c, " - " + gaveLine);
        Lowball1216Cases.end(c);
    }

    private static void sale(UiCase c, String collected, String item, String buyer) {
        Lowball1216Cases.say(c, "You collected " + collected + " coins from selling " + item + " to " + buyer + " in an auction!");
    }

    private static JsonObject tradeWith(String with) {
        JsonObject found = null;
        for (JsonElement e : Lowball1216Cases.trades()) {
            if (e.getAsJsonObject().get("with").getAsString().equals(with)) {
                found = e.getAsJsonObject();
            }
        }
        if (found == null) {
            throw new AssertionError("no saved trade with " + with);
        }
        return found;
    }

    private static long soldFor(JsonObject t, int slot) {
        JsonElement by = t.get("soldFor");
        JsonElement v = by == null ? null : by.getAsJsonObject().get(Integer.toString(slot));
        return v == null ? 0 : v.getAsLong();
    }

    /** The chat window, newest line first. Client thread. */
    @SuppressWarnings("unchecked")
    private static List<GuiMessage> chat(net.minecraft.client.Minecraft mc) {
        return (List<GuiMessage>) Mod.field(McCompat.chat(mc), "allMessages");
    }

    /**
     * The chat lines added by {@code action}, as one text: every line newer than the newest one seen before it. The window
     * keeps only its newest 100 lines, so its size says nothing in a long run.
     */
    private static String said(UiCase c, Runnable action) {
        GuiMessage mark = c.onClient(mc -> chat(mc).isEmpty() ? null : chat(mc).get(0));
        action.run();
        Lowball1216Cases.trades(); // the writer thread has run what the action queued
        c.ticks(4);
        return c.onClient(mc -> {
            StringBuilder out = new StringBuilder();
            for (GuiMessage m : chat(mc)) {
                if (m == mark) {
                    break;
                }
                out.append(m.content().getString()).append('\n');
            }
            return out.toString();
        });
    }

    private static void has(UiCase c, String text, String part, String what) {
        c.check(text.contains(part), what + ": no '" + part + "' in\n" + text);
    }

    static void flip(UiCase c) throws Exception {
        boolean wasTotal = (Boolean) Mod.call(Mod.cfg(TT_CFG), "isEnabled");
        boolean wasLog = (Boolean) Mod.call(Mod.cfg(CFG), "isTradeLog");
        boolean wasSummary = (Boolean) Mod.call(Mod.cfg(CFG), "isTradeSummary");
        Consumer<JsonObject> empty = r -> {
            r.add("trades", new JsonArray());
            r.remove("unmatched");
        };
        try {
            Lowball1216Cases.prices();
            Mod.set(TT_CFG, "setEnabled", false);
            Mod.set(CFG, "setTradeLog", true);
            Mod.set(CFG, "setTradeSummary", true);
            Mod.staticCall(LOG, "update", Mod.staticCall(LOG, "log"), empty, (Runnable) () -> { });
            c.check(Lowball1216Cases.trades().isEmpty(), "the log did not start empty");

            trade(c, "Bob", "2,000,000", "2M coins", "1x Wither Helmet");
            JsonObject bob = tradeWith("Bob");
            c.check(bob.get("priced").getAsBoolean() && bob.get("gaveValue").getAsLong() == 2_000_000L,
                    "the trade with Bob was not saved with its window: " + bob);
            trade(c, "Dan", "5,000,000", "5M coins", "1x Alpha Blade", "1x Travel Scroll to the Dwarven Forge");
            trade(c, "Fay", "100,000", "100k coins", "1x Tier Boost");
            trade(c, "Gus", "120,000", "120k coins", "1x Tier Boost");
            trade(c, "Hal", "50,000", "50k coins", "5x Enchanted Diamond");

            // One trade holds the item: the sale is written onto it and the chat summary shows the flip.
            String flipBob = "sold for " + coins(2_790_000L) + ", fees " + coins(55_800L) + ", real profit " + signed(734_200L);
            String summary = said(c, () -> sale(c, "2,762,100", "Wither Helmet", "[VIP] Carl"));
            bob = tradeWith("Bob");
            c.note("after the sale: " + bob);
            c.check(soldFor(bob, 0) == 2_762_100L, "the Wither Helmet sale was not written onto its trade (soldFor): " + bob);
            c.check(bob.has("soldAt") && bob.getAsJsonObject("soldAt").get("0").getAsLong() >= bob.get("t").getAsLong(),
                    "no soldAt on the sold trade: " + bob);
            has(c, summary, "Wither Helmet (Bob): " + flipBob, "the chat summary of the sale");

            // Two items: one sold is not a finished flip.
            sale(c, "2,970,000", "Alpha Blade", "Carl");
            String partial = said(c, () -> Mod.staticCall(LOG, "show"));
            has(c, partial, "flip: 1 of 2 items sold so far for " + coins(3_000_000L), "/tradelog with one of Dan's two items sold");
            has(c, partial, "flip: " + flipBob, "/tradelog after the first flip");
            has(c, partial, "1 flips sold on the Auction House, real profit " + signed(734_200L), "/tradelog totals after the first flip");
            sale(c, "450,000", "Travel Scroll to the Dwarven Forge", "[MVP+] Eve");
            JsonObject dan = tradeWith("Dan");
            c.check(soldFor(dan, 0) == 2_970_000L && soldFor(dan, 1) == 450_000L, "Dan's two sales: " + dan);

            // Sales the log cannot place: no trade, a sold item sold again, a stack, and an item two trades hold.
            sale(c, "70,000", "Pickonimbus 2000", "[VIP+] Eve");
            sale(c, "2,762,100", "Wither Helmet", "Zed");
            sale(c, "800,000", "Enchanted Diamond", "Eve");
            sale(c, "500,000", "Tier Boost", "Eve");
            JsonArray lost = (JsonArray) Mod.staticCall(LOG, "unmatchedForTest");
            c.note("unmatched: " + lost);
            c.check(lost.size() == 4, lost.size() + " unmatched sales, expected 4: " + lost);
            for (JsonElement e : lost) {
                JsonObject u = e.getAsJsonObject();
                int want = u.get("item").getAsString().equals("Tier Boost") ? 2 : 0;
                c.check(u.get("holders").getAsInt() == want, u.get("item") + " unmatched with holders " + u.get("holders") + ", expected " + want);
            }
            c.check(soldFor(tradeWith("Bob"), 0) == 2_762_100L && !tradeWith("Fay").has("soldFor") && !tradeWith("Gus").has("soldFor")
                    && !tradeWith("Hal").has("soldFor"), "an unmatched sale was written onto a trade: " + Lowball1216Cases.trades());

            // A trade whose window was not seen takes its sale, but its cost is not known.
            c.ticks(130);
            lines(c, "Ivy", "2M coins", "1x Jaded Boots");
            c.check(!tradeWith("Ivy").get("priced").getAsBoolean(), "the trade with Ivy should have no window: " + tradeWith("Ivy"));
            sale(c, "1,980,000", "Jaded Boots", "Eve");
            c.check(soldFor(tradeWith("Ivy"), 0) == 1_980_000L, "the Jaded Boots sale: " + tradeWith("Ivy"));

            // Switch off: a sale changes nothing.
            Mod.set(CFG, "setTradeLog", false);
            sale(c, "500,000", "Tier Boost", "Eve");
            c.check(((JsonArray) Mod.staticCall(LOG, "unmatchedForTest")).size() == 4, "a sale was recorded with Trade Log off");

            String list = said(c, () -> Mod.staticCall(LOG, "show"));
            c.note("/tradelog:\n" + list);
            has(c, list, "flip: " + flipBob, "the finished flip");
            has(c, list, "flip: sold for " + coins(3_450_000L) + ", fees " + coins(64_500L) + ", real profit " + signed(-1_614_500L),
                    "Dan's two-item flip sold at a loss");
            has(c, list, "flip: sold for " + coins(2_000_000L) + ", fees " + coins(40_000L)
                    + ", real profit not known (the trade window was not seen)", "the flip of a trade whose window was not seen");
            has(c, list, "2 flips sold on the Auction House, real profit " + signed(-880_300L), "the flip totals");
            has(c, list, "4 auction sales unmatched, newest Tier Boost for " + coins(500_000L) + " (2 logged trades hold one)",
                    "the unmatched sales line");
        } finally {
            Lowball1216Cases.close(c);
            Mod.staticCall(LOG, "update", Mod.staticCall(LOG, "log"), empty, (Runnable) () -> { });
            Mod.set(TT_CFG, "setEnabled", wasTotal);
            Mod.set(CFG, "setTradeLog", wasLog);
            Mod.set(CFG, "setTradeSummary", wasSummary);
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
        }
    }
}
