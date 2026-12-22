package dev.testkit.gametest.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.util.List;
import java.util.Map;

/**
 * Lowball tools (mod lowball-1216). The fake trade "You   Bob": you offer a coin button of 7,000; Bob offers Beta 1
 * (lowest BIN 10,000) and Gamma 3 (no price). By hand you pay 7000 / 10000 = 70% of the value.
 * <ul>
 * <li>1216-ui-lowball-traderating: Trade Total's Deal Rating reads Lowball at 85, Fair at 60, Overpay once you offer
 *     12,000, and Item Values lists Beta; both absent with their switches off.</li>
 * <li>1216-ui-lowball-calc: the quote of 100M at 70-85% (70M, 85M, resale 96.5M after 2.5% + 1%), the three market
 *     bases, and the tooltip line only with its switches on.</li>
 * <li>1216-ui-tradelog: with Trade Total OFF and Trade Log on, the window is still summed; Hypixel's completed lines
 *     save one trade (gave 7000, got 10000, priced); a later trade with no window counts coins only; off saves nothing.</li>
 * </ul>
 */
final class Lowball1216Cases {

    private static final String TT_CFG = "chestvalue.TradeTotalConfig";
    private static final String TT = "chestvalue.TradeTotal";
    private static final String CFG = "lowball.LowballConfig";
    private static final String CALC = "lowball.LowballCalc";
    private static final String LOG = "lowball.TradeLog";
    private static final String PRICES = "pricetooltip.PriceData";

    private Lowball1216Cases() {
    }

    static ItemStack item(String id, String name, int count) {
        ItemStack s = new ItemStack(Items.PLAYER_HEAD, count);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    private static ItemStack coins(String lore) {
        ItemStack s = new ItemStack(Items.GOLD_NUGGET);
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Coins transaction"));
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(lore))));
        return s;
    }

    private static void open(UiCase c, String myCoins) {
        open(c, myCoins, item("BETA", "Beta", 1), item("GAMMA", "Gamma", 3));
    }

    /** A trade window: my coins, and the partner's items down his first column. */
    static void open(UiCase c, String myCoins, ItemStack... theirs) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(54);
            for (int i = 0; i < theirs.length; i++) {
                box.setItem(5 + 9 * i, theirs[i]);
            }
            box.setItem(36, coins("Total coins offered: " + myCoins));
            McCompat.setScreen(mc, new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), box),
                    mc.player.getInventory(), Component.literal("You       Bob")));
            return null;
        });
        c.ticks(6);
    }

    static void close(UiCase c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ticks(2);
    }

    static void prices() {
        Mod.staticCall(PRICES, "markStartedForTest");
        Mod.staticCall(PRICES, "clearForTest");
        R.setStatic(Mod.cls(PRICES), "lowestBin", Map.of("ALPHA", 1000.0, "BETA", 10000.0));
        R.setStatic(Mod.cls(PRICES), "average3", Map.of("ALPHA", 800.0));
    }

    @SuppressWarnings("unchecked")
    private static String panel(UiCase c) {
        return String.join("\n", (List<String>) c.onClient(mc -> Mod.staticCall(TT, "linesForTest")));
    }

    static void tradeRating(UiCase c) throws Exception {
        Object cfg = Mod.cfg(TT_CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        boolean wasRating = (Boolean) Mod.call(cfg, "isDealRating");
        boolean wasItems = (Boolean) Mod.call(cfg, "isItemValues");
        int wasAt = (Integer) Mod.call(cfg, "getLowballPercent");
        try {
            prices();
            Mod.set(TT_CFG, "setEnabled", true);
            Mod.set(TT_CFG, "setDealRating", false);
            Mod.set(TT_CFG, "setItemValues", false);
            open(c, "7,000");
            String off = panel(c);
            c.check(off.contains("You give"), "the panel never built on the trade window - the feature never acted: " + off);
            c.check(!off.contains("You pay") && !off.contains("Beta"), "rating or item lines shown with their switches off: " + off);
            close(c);

            Mod.set(TT_CFG, "setDealRating", true);
            Mod.set(TT_CFG, "setItemValues", true);
            Mod.set(TT_CFG, "setLowballPercent", 85);
            open(c, "7,000");
            String on = panel(c);
            c.note("panel: " + on.replace('\n', '|'));
            Object res = c.onClient(mc -> Mod.staticCall(TT, "lastResultForTest"));
            int pct = (Integer) Mod.staticCall(TT, "paidPercent", res);
            c.check(pct == 70, "paid percent " + pct + ", expected 70");
            c.check(on.contains("You pay") && on.contains("70%") && on.contains("Lowball"), "no Lowball verdict at 70% of value: " + on);
            c.check(on.contains("1x §fBeta") && on.contains("3x §fGamma") && on.contains("§8?"), "their items are not listed with values: " + on);

            Mod.set(TT_CFG, "setLowballPercent", 60);
            c.ticks(4);
            String fair = panel(c);
            c.check(fair.contains("Fair") && !fair.contains("Lowball"), "70% with Lowball At 60 is not Fair: " + fair);
            close(c);

            open(c, "12,000");
            String over = panel(c);
            c.check(over.contains("120%") && over.contains("Overpay"), "12,000 for 10,000 is not Overpay at 120%: " + over);
            close(c);
        } finally {
            close(c);
            Mod.set(TT_CFG, "setEnabled", wasOn);
            Mod.set(TT_CFG, "setDealRating", wasRating);
            Mod.set(TT_CFG, "setItemValues", wasItems);
            Mod.set(TT_CFG, "setLowballPercent", wasAt);
            Mod.staticCall(PRICES, "clearForTest");
        }
    }

    private static long num(Object quote, String part) {
        return ((Number) Mod.call(quote, part)).longValue();
    }

    static void calc(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isCalculator");
        boolean wasLine = (Boolean) Mod.call(cfg, "isTooltipLine");
        Object wasBasis = Mod.call(cfg, "getBasis");
        int wasLow = (Integer) Mod.call(cfg, "getLowPercent");
        int wasHigh = (Integer) Mod.call(cfg, "getHighPercent");
        try {
            prices();
            Object q = Mod.staticCall(CALC, "quote", 100_000_000.0, 70, 85, false);
            c.check(num(q, "low") == 70_000_000L && num(q, "high") == 85_000_000L, "offers " + num(q, "low") + " / " + num(q, "high"));
            c.check(num(q, "resale") == 96_500_000L, "resale after tax " + num(q, "resale") + ", expected 96,500,000");
            c.check(num(q, "profitLow") == 26_500_000L && num(q, "profitHigh") == 11_500_000L,
                    "profit " + num(q, "profitLow") + " / " + num(q, "profitHigh"));
            Object bz = Mod.staticCall(CALC, "quote", 1_000_000.0, 70, 85, true);
            c.check(num(bz, "resale") == 987_500L, "Bazaar resale " + num(bz, "resale") + ", expected 987,500");

            ItemStack alpha = item("ALPHA", "Alpha", 1);
            CompoundTag tag = alpha.get(DataComponents.CUSTOM_DATA).copyTag();
            for (String[] want : new String[][]{{"ITEM_VALUE", "1000"}, {"LOWEST_BIN", "1000"}, {"SAFE", "800"}}) {
                double got = (Double) c.onClient(mc -> Mod.staticCall(CALC, "market", tag, "ALPHA",
                        Mod.enumValue(CFG + "$Basis", want[0])));
                c.check(Math.round(got) == Long.parseLong(want[1]), want[0] + " market " + got + ", expected " + want[1]);
            }

            Mod.set(CFG, "setLowPercent", 10);
            Mod.set(CFG, "setHighPercent", 85);
            Mod.set(CFG, "setLowPercent", 70);
            Mod.set(CFG, "setBasis", Mod.enumValue(CFG + "$Basis", "SAFE"));
            Mod.set(CFG, "setCalculator", true);
            Mod.set(CFG, "setTooltipLine", false);
            c.check(!tooltip(c, alpha).contains("Lowball"), "tooltip line shown with its switch off: " + tooltip(c, alpha));
            Mod.set(CFG, "setTooltipLine", true);
            String tip = tooltip(c, alpha);
            c.note("tooltip: " + tip.replace('\n', '|'));
            c.check(tip.contains("Lowball 70-85%") && tip.contains("560") && tip.contains("680"),
                    "tooltip line missing or wrong (800 at 70-85% = 560 - 680): " + tip);
            Mod.set(CFG, "setCalculator", false);
            c.check(!tooltip(c, alpha).contains("Lowball"), "tooltip line shown with the calculator off");
            Mod.set(CFG, "setHighPercent", 20);
            c.check((Integer) Mod.call(Mod.cfg(CFG), "getHighPercent") == 70, "the high offer went under the low offer");
        } finally {
            Mod.set(CFG, "setLowPercent", 10);
            Mod.set(CFG, "setHighPercent", wasHigh);
            Mod.set(CFG, "setLowPercent", wasLow);
            Mod.set(CFG, "setBasis", wasBasis);
            Mod.set(CFG, "setTooltipLine", wasLine);
            Mod.set(CFG, "setCalculator", wasOn);
            Mod.staticCall(PRICES, "clearForTest");
        }
    }

    @SuppressWarnings("unchecked")
    private static String tooltip(UiCase c, ItemStack stack) {
        CompoundTag tag = (CompoundTag) c.onClient(mc -> Mod.staticCall("util.ItemNbt", "view", stack));
        List<Component> lines = (List<Component>) c.onClient(mc -> Mod.staticCall("pricetooltip.PriceTooltipFeature",
                "linesFor", stack, tag));
        StringBuilder sb = new StringBuilder();
        for (Component l : lines) {
            sb.append(l.getString()).append('\n');
        }
        return sb.toString();
    }

    static void say(UiCase c, String line) {
        c.onClient(mc -> Mod.staticCall(LOG, "messageForTest", line));
    }

    static void end(UiCase c) {
        c.onClient(mc -> Mod.staticCall(LOG, "endLinesForTest"));
    }

    static JsonArray trades() {
        return (JsonArray) Mod.staticCall(LOG, "tradesForTest");
    }

    static void tradeLog(UiCase c) throws Exception {
        boolean wasTotal = (Boolean) Mod.call(Mod.cfg(TT_CFG), "isEnabled");
        boolean wasLog = (Boolean) Mod.call(Mod.cfg(CFG), "isTradeLog");
        try {
            prices();
            Mod.set(TT_CFG, "setEnabled", false);
            Mod.set(CFG, "setTradeLog", false);
            int n0 = trades().size();
            say(c, "Trade completed with [MVP+] Bob!");
            say(c, " + 1x Beta");
            end(c);
            c.check(trades().size() == n0, "a trade was saved with Trade Log off");

            Mod.set(CFG, "setTradeLog", true);
            open(c, "7,000");
            c.check(c.onClient(mc -> Mod.staticCall(TT, "lastResultForTest")) != null,
                    "the trade window was not summed for the log while Trade Total is off - the feature never acted");
            close(c);
            say(c, "Trade completed with [MVP+] Bob!");
            say(c, " + 1x Beta");
            say(c, " + 3x Gamma");
            say(c, " - 7k coins");
            end(c);
            JsonArray all = trades();
            c.check(all.size() == n0 + 1, "trades saved " + (all.size() - n0) + ", expected 1");
            JsonObject t = all.get(all.size() - 1).getAsJsonObject();
            c.note("saved: " + t);
            c.check(t.get("with").getAsString().equals("Bob"), "partner " + t.get("with"));
            c.check(t.get("gaveValue").getAsLong() == 7000 && t.get("gotValue").getAsLong() == 10000 && t.get("priced").getAsBoolean(),
                    "values gave " + t.get("gaveValue") + " got " + t.get("gotValue") + " priced " + t.get("priced"));
            c.check(t.getAsJsonArray("got").size() == 2 && t.getAsJsonArray("got").get(0).getAsString().equals("1x Beta")
                    && t.getAsJsonArray("gave").get(0).getAsString().equals("7k coins"), "moved lines: " + t);

            c.ticks(130); // past the 5 s in which a closed window belongs to a trade
            say(c, "Trade completed with autowd!");
            say(c, " - 2M coins");
            say(c, "Some other chat line");
            all = trades();
            c.check(all.size() == n0 + 2, "second trade not saved: " + (all.size() - n0));
            t = all.get(all.size() - 1).getAsJsonObject();
            c.check(t.get("with").getAsString().equals("autowd") && t.get("gaveValue").getAsLong() == 2_000_000L
                    && t.get("gotValue").getAsLong() == 0 && !t.get("priced").getAsBoolean(), "coins-only trade: " + t);
        } finally {
            close(c);
            Mod.set(TT_CFG, "setEnabled", wasTotal);
            Mod.set(CFG, "setTradeLog", wasLog);
            Mod.staticCall(PRICES, "clearForTest");
        }
    }

    /**
     * 1216-ui-lowball-partner: Trade Total's Partner Info line. OFF: no line. ON: Bob reads stranger, then friend once he
     * is on the friends list, then friend and party once in the party; a nicked name reads nicked.
     */
    @SuppressWarnings("unchecked")
    static void partner(UiCase c) throws Exception {
        Object cfg = Mod.cfg(TT_CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        boolean wasPartner = (Boolean) Mod.call(cfg, "isPartnerInfo");
        Object friends = Mod.cfg("social.FriendsListConfig");
        List<String> oldFriends = new java.util.ArrayList<>();
        for (Object f : (List<Object>) Mod.call(friends, "friends")) {
            oldFriends.add((String) Mod.field(f, "name"));
        }
        java.util.Set<String> members = (java.util.Set<String>) R.getStatic(Mod.cls("leapmenu.PartyTracker"), "MEMBERS");
        try {
            prices();
            Mod.set(TT_CFG, "setEnabled", true);
            Mod.set(TT_CFG, "setPartnerInfo", false);
            c.onClient(mc -> Mod.call(friends, "applyRealSync", oldFriends.stream().filter(n -> !n.equalsIgnoreCase("Bob")).toList(), false));
            open(c, "7,000");
            String off = panel(c);
            c.check(off.contains("You give"), "the panel never built on the trade window: " + off);
            c.check(!off.contains("Partner"), "Partner line shown with the switch off: " + off);
            close(c);

            Mod.set(TT_CFG, "setPartnerInfo", true);
            open(c, "7,000");
            String stranger = panel(c);
            c.check(stranger.contains("Partner: \u00a7fBob") && stranger.contains("stranger")
                    && !stranger.contains("friend") && !stranger.contains("party"), "unknown Bob is not a stranger: " + stranger);
            close(c);

            List<String> withBob = new java.util.ArrayList<>(oldFriends);
            withBob.add("Bob");
            c.onClient(mc -> Mod.call(friends, "applyRealSync", withBob, false));
            open(c, "7,000");
            String friend = panel(c);
            c.check(friend.contains("friend") && !friend.contains("stranger"), "a friend reads: " + friend);
            close(c);

            c.onClient(mc -> members.add("Bob"));
            open(c, "7,000");
            String party = panel(c);
            c.note("partner line: " + party.split("\n")[1]);
            c.check(party.contains("friend") && party.contains("party"), "a friend in the party reads: " + party);
            close(c);

            String nick = (String) Mod.staticCall(TT, "partnerLine", "Zed", false, false, true);
            c.check(nick.contains("stranger") && nick.contains("nicked"), "a nicked stranger reads: " + nick);
        } finally {
            close(c);
            c.onClient(mc -> members.remove("Bob"));
            c.onClient(mc -> Mod.call(friends, "applyRealSync", oldFriends, false));
            Mod.set(TT_CFG, "setEnabled", wasOn);
            Mod.set(TT_CFG, "setPartnerInfo", wasPartner);
            Mod.staticCall(PRICES, "clearForTest");
        }
    }
}
