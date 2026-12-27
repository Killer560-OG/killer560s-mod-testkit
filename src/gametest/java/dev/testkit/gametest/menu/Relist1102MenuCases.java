package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 2798-2800 (ahrelist-1101, the Doc audit's P3): the AH Flipper's Auto Relist against a fake
 * Hypixel Auction House built from the best-known menu names (public mods; no recording of the real menus existed yet).
 * Judged by what the SERVER recorded: menu.click, menu.list (an inventory item moved into Create BIN Auction), sign.update.
 * <ul>
 *   <li>2798 one whole cycle: /ah, View Bids -> a won auction's Collect Auction, Manage Auctions -> Claim All (a sold and an
 *       expired listing), then Create Auction -> Create BIN Auction twice: the bought flip at its remembered price less
 *       the copier's Undercut, the expired item at its lowest BIN less the Undercut; each price typed into the sign, read
 *       back off the menu, then Create BIN Auction and Confirm.</li>
 *   <li>2799 the Emergency Cancel Key while the price sign is open: the relist stops and no price reaches the server.</li>
 *   <li>2801 the Bazaar Flipper's Insta Buy delivered over two parts six ticks apart (his "Bought 1,472x Gravel" was first
 *       counted as 832, 2026-10-30): the cycle records and sells every unit delivered, not the first part.</li>
 *   <li>1215-menu-ah-relist-14-days: the same cycle with Relist Duration at 14 Days. The fake's Auction Duration page,
 *       its Custom Duration sign ("Auction" / "hours") and the "Duration: 14 Days" the menu then shows are from the real
 *       menus recorded on 2026-11-03: 336 is typed into the hours sign before each price, and nothing is listed
 *       before the menu reads 14 Days.</li>
 *   <li>1215-menu-ahadv-sliders: AH Advisor's six numeric rows, AH Price Buttons' Undercut and Accessory Advisor's Rows
 *       are sliders: each moves its setting end to end, a value saved by the old stepping rows still shows, and a moved
 *       slider's value is in the file after a reload.</li>
 * </ul>
 */
final class Relist1102MenuCases {

    private Relist1102MenuCases() {
    }

    static void register(Session s) {
        Phone1225MenuCases.register(s);
        MenuSuite.test(s, "2798-menu-ah-relist", c -> relist(c, false, 0));
        MenuSuite.test(s, "2799-menu-ah-relist-stop", c -> relist(c, true, 0));
        MenuSuite.test(s, "1215-menu-ah-relist-14-days", c -> relist(c, false, 336));
        MenuSuite.test(s, "1215-menu-ahadv-sliders", Relist1102MenuCases::sliders);
        MenuSuite.test(s, "2801-menu-bzflip-split-delivery", Relist1102MenuCases::splitDelivery);
    }

    static boolean newMod(Session c) {
        if (!Mod.has("ahflip.AhRelistMacro") && !Mod.has("ahflip.AhMenuRecorder")) {
            c.note("mod before ahrelist-1101: nothing to check");
            return false;
        }
        return true;
    }

    static final String AH = "Auction House";
    static final String PANE = "minecraft:black_stained_glass_pane";

    static String stack(String key) {
        return "minecraft:paper[minecraft:custom_data={id:\"" + key + "\"}]";
    }

    /** Two plain items (no stars, no recomb, no pet) with a lowest BIN, from the fixture AH. {key, lowest} pairs. */
    static List<Object[]> twoMarkets(Session c) {
        AuctionHouseCases.feedApi(c);
        AuctionHouseCases.offClient(c, "index", () ->
                Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.staticCall("auction.AuctionHouseApi", "getListings")));
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            Map<String, Object> markets = (Map<String, Object>) Mod.field("ahflip.AhMarketIndex", "markets");
            List<Object[]> out = new ArrayList<>();
            for (Map.Entry<String, Object> e : markets.entrySet()) {
                String key = e.getKey();
                if (key.contains("*") || key.contains("+") || key.startsWith("PET_") || !key.matches("[A-Z0-9_]{1,60}")) {
                    continue;
                }
                long lowest = ((Number) Mod.call(e.getValue(), "lowest")).longValue();
                if (lowest >= 1_000 && lowest < 1_000_000_000L) {
                    out.add(new Object[]{key, lowest});
                    if (out.size() == 2) {
                        break;
                    }
                }
            }
            return out;
        });
    }

    static JsonObject rebind(JsonObject action, JsonObject main) {
        JsonObject rb = new JsonObject();
        rb.addProperty("name", "ah");
        rb.add("menu", main);
        action.add("rebind", rb);
        return action;
    }

    static JsonObject mainMenu(JsonObject bids, JsonObject manage) {
        Map<Integer, JsonObject> slots = new HashMap<>();
        Map<Integer, JsonObject> on = new HashMap<>();
        slots.put(11, FlipCroesusCases.item("minecraft:gold_block", "§6Browse Auction House"));
        slots.put(13, FlipCroesusCases.item("minecraft:golden_carrot", "§aView Bids"));
        slots.put(15, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aManage Auctions"));
        on.put(13, FlipCroesusCases.open(bids));
        on.put(15, FlipCroesusCases.open(manage));
        return FlipCroesusCases.menu(AH, 4, slots, on);
    }

    static void relist(Session c, boolean stopInSign, int hours) throws Exception {
        if (!newMod(c)) {
            return;
        }
        if (!Mod.isCheat()) {
            boolean active = c.onClient(mc -> {
                Object cfg = Mod.staticCall("ahflip.AhFlipConfig", "getInstance");
                Mod.call(cfg, "setAutoRelist", true);
                Mod.call(cfg, "setFlipperEnabled", true);
                boolean a = (Boolean) Mod.call(cfg, "isRelistActive");
                Mod.call(cfg, "setAutoRelist", false);
                Mod.call(cfg, "setFlipperEnabled", false);
                return a;
            });
            c.check(!active, "the legit jar's Auto Relist is active");
            c.skipLegit("legit jar: Auto Relist never active");
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            List<Object[]> m = twoMarkets(c);
            c.check(m.size() == 2, "two plain items with a BIN in the fixture: " + m.size());
            if (m.size() < 2) {
                return;
            }
            String bought = (String) m.get(0)[0];
            String expired = (String) m.get(1)[0];
            long expiredLowest = (Long) m.get(1)[1];
            long sellAt = 4_321_000L;
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                // What the buying macro leaves behind after a buy: the flip's sale price and the item to relist.
                Mod.staticCall("ahflip.AhPriceCopier", "remember", bought, sellAt);
                Mod.staticCall("ahflip.AhPriceCopier", "remember", expired, 99_000_000L); // an old price that did not sell
                Mod.staticCall("ahflip.AhRelistMacro", "noteBoughtForTest", bought, "Paper");
            });
            // The fake Auction House. After each claim the next /ah shows the page without it (rebind).
            Map<Integer, JsonObject> backOnly = new HashMap<>();
            JsonObject createConfirm = FlipCroesusCases.menu("Confirm BIN Auction", 3, Map.of(
                    11, FlipCroesusCases.item("minecraft:green_terracotta", "§aConfirm"),
                    15, FlipCroesusCases.item("minecraft:red_terracotta", "§cCancel")),
                    Map.of(11, FlipCroesusCases.closeWith("BIN Auction started for Paper!")));
            // After the price sign: the same page with the item kept and the price as typed.
            JsonObject createPriced = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item Price", "§7Buy it now: §6{price} coins"),
                    29, FlipCroesusCases.item("minecraft:green_terracotta", "§aCreate BIN Auction"),
                    33, hours > 0 ? FlipCroesusCases.item("minecraft:clock", "§aDuration: §e14 Days")
                            : FlipCroesusCases.item("minecraft:clock", "§aAuction Duration", "§7Duration: §e6 Hours")),
                    Map.of(29, FlipCroesusCases.open(createConfirm)));
            createPriced.addProperty("listSlot", 13);
            createPriced.addProperty("keepListed", true);
            JsonObject sign = new JsonObject();
            JsonArray lines = new JsonArray();
            lines.add("");
            lines.add("^^^^^^^^^^^^^^^");
            lines.add("Your auction");
            lines.add("starting bid");
            sign.add("lines", lines);
            sign.add("then", createPriced);
            JsonObject signAction = new JsonObject();
            signAction.add("sign", sign);
            // Auction Duration -> Custom Duration's hours sign -> Create BIN Auction again, item kept, now 14 Days.
            JsonObject createLong = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item price: §60 coins"),
                    29, FlipCroesusCases.item("minecraft:red_terracotta", "§cCreate BIN Auction"),
                    33, FlipCroesusCases.item("minecraft:clock", "§aDuration: §e14 Days")),
                    Map.of(31, com.google.gson.JsonParser.parseString(
                            signAction.toString().replace("{price}", "{next:price}")).getAsJsonObject()));
            createLong.addProperty("listSlot", 13);
            createLong.addProperty("keepListed", true);
            JsonObject hoursSign = new JsonObject();
            JsonArray hoursLines = new JsonArray();
            hoursLines.add("");
            hoursLines.add("^^^^^^^^^^^^^^^");
            hoursLines.add("Auction");
            hoursLines.add("hours");
            hoursSign.add("lines", hoursLines);
            hoursSign.add("then", createLong);
            JsonObject hoursAction = new JsonObject();
            hoursAction.add("sign", hoursSign);
            JsonObject duration = FlipCroesusCases.menu("Auction Duration", 4, Map.of(
                    14, FlipCroesusCases.item("minecraft:white_terracotta", "§a2 Days"),
                    16, FlipCroesusCases.item("minecraft:clock", "§aCustom Duration"),
                    31, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(16, hoursAction));
            JsonObject create = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    13, FlipCroesusCases.item("minecraft:stone_button", "§eClick an item in your inventory!"),
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item Price", "§7Buy it now: §60 coins"),
                    29, FlipCroesusCases.item("minecraft:red_terracotta", "§cCreate BIN Auction"),
                    33, FlipCroesusCases.item("minecraft:clock", "§aDuration: §e6 Hours")),
                    Map.of(31, signAction, 33, FlipCroesusCases.open(duration)));
            create.addProperty("listSlot", 13);
            JsonObject manageEmpty = FlipCroesusCases.menu("Manage Auctions", 6, Map.of(
                    24, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aCreate Auction"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(24, FlipCroesusCases.open(create)));
            JsonObject bidsEmpty = FlipCroesusCases.menu("Your Bids", 6, Map.of(
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), backOnly);
            JsonObject mainDone = mainMenu(bidsEmpty, manageEmpty);
            JsonObject manageClaimAll = rebind(FlipCroesusCases.closeWith("You collected 2,000,000 coins from selling Paper to Bob in an auction!"), mainDone);
            JsonArray give = new JsonArray();
            give.add(FlipCroesusCases.item(stack(expired), "§fExpired Paper"));
            manageClaimAll.add("give", give);
            JsonObject manage = FlipCroesusCases.menu("Manage Auctions", 6, Map.of(
                    10, FlipCroesusCases.item("minecraft:paper", "§fSold Paper", "§7Buyer: §bBob", "", "§7Status: §aSold!"),
                    11, FlipCroesusCases.item(stack(expired), "§fExpired Paper", "§7Status: §cExpired!"),
                    22, FlipCroesusCases.item("minecraft:cauldron", "§aClaim All"),
                    24, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aCreate Auction"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(22, manageClaimAll, 24, FlipCroesusCases.open(create)));
            JsonObject mainClaimed = mainMenu(bidsEmpty, manage);
            // Go Back just closes (a spec cannot hold the main page that holds it: the JSON would be a cycle); the
            // relist then opens /ah again, as it does after any closed page.
            JsonObject close = new JsonObject();
            close.addProperty("close", true);
            bidsEmpty.getAsJsonObject("on").add("49", close);
            JsonObject collect = rebind(FlipCroesusCases.closeWith("You claimed Paper from Alice's auction!"), mainClaimed);
            JsonArray giveWon = new JsonArray();
            giveWon.add(FlipCroesusCases.item(stack(bought), "§fPaper"));
            collect.add("give", giveWon);
            JsonObject view = FlipCroesusCases.menu("BIN Auction View", 6, Map.of(
                    13, FlipCroesusCases.item(stack(bought), "§fPaper"),
                    31, FlipCroesusCases.item("minecraft:gold_nugget", "§6Collect Auction", "§7Price: §61,000 coins"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(31, collect));
            JsonObject bids = FlipCroesusCases.menu("Your Bids", 6, Map.of(
                    10, FlipCroesusCases.item(stack(bought), "§fPaper", "§7Seller: §bAlice", "", "§7Status: §aEnded!"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(10, FlipCroesusCases.open(view)));
            JsonObject main = mainMenu(bids, manage);
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", main));

            cfg.set("ahflip.AhFlipConfig", "CopierUndercut", 1L)
                    .set("ahflip.AhFlipConfig", "CopierOwnPrice", true)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false)
                    .set("ahflip.AhFlipConfig", "AutoRelist", true);
            if (hours > 0) {
                cfg.set("ahflip.AhFlipConfig", "RelistHours", hours);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhRelistMacro", "requestNow"));

            if (stopInSign) {
                c.waitUntil("the price sign to open", mc -> McCompat.screen(mc) instanceof AbstractSignEditScreen, 1200);
                c.ctx().runOnClient(mc -> Mod.set("macrostop.MacroStopConfig", "setEmergencyCancelKeyCode", 74));
                c.ctx().getInput().pressKey(dev.testkit.compat.McKeys.nat(74)); // J
                c.waitUntil("the relist to stop on the key", mc -> !(Boolean) Mod.staticCall("ahflip.AhRelistMacro",
                        "isRunning"), 40);
                c.ctx().runOnClient(mc -> {
                    Mod.set("macrostop.MacroStopConfig", "setEmergencyCancelKeyCode", -1);
                    Mod.staticCall("macrostop.MacroStop", "release", "testkit");
                });
                c.ctx().waitTicks(40);
                String status = status(c);
                List<String> typed = signLines(c);
                c.check(status.contains("|false|IDLE|") || status.contains("|true|IDLE|"), "status " + status);
                c.check(status.contains("Emergency Cancel Key"), "stop reason: " + status);
                c.check(typed.stream().noneMatch(l -> !l.isEmpty()), "a price reached the server: " + typed);
                c.check(c.events("sign.opened").size() == 1, "sign prompts: " + c.events("sign.opened").size());
                boolean signOpen = c.onClient(mc -> McCompat.screen(mc) instanceof AbstractSignEditScreen);
                c.check(!signOpen, "the sign is still open");
                c.note("stopped in the sign: " + status + "; sign lines sent " + typed + "; clicks " + FlipCroesusCases.allClicks(c));
                return;
            }

            c.waitUntil("the relist cycle to finish", mc -> {
                String s = String.valueOf(Mod.staticCall("ahflip.AhRelistMacro", "statusForTest"));
                return s.contains("|IDLE|") && !s.endsWith("|");
            }, 2400);
            String status = status(c);
            List<String> typed = signLines(c);
            List<String> listed = new ArrayList<>();
            for (JsonObject e : c.events("menu.list")) {
                listed.add(e.get("skyblockId").getAsString());
            }
            long wantBought = sellAt - 1;
            long wantExpired = expiredLowest - 1;
            c.check(status.startsWith("2|"), "listed " + status + "; clicks " + FlipCroesusCases.allClicks(c)
                    + "; commands " + c.commands());
            c.check(c.commands().contains("ah"), "server commands " + c.commands());
            c.check(FlipCroesusCases.clicksOn(c, "Your Bids").contains(10), "Your Bids clicks " + FlipCroesusCases.clicksOn(c, "Your Bids"));
            c.check(FlipCroesusCases.clicksOn(c, "BIN Auction View").equals(List.of(31)),
                    "BIN Auction View clicks " + FlipCroesusCases.clicksOn(c, "BIN Auction View"));
            c.check(FlipCroesusCases.clicksOn(c, "Manage Auctions").contains(22),
                    "Manage Auctions clicks " + FlipCroesusCases.clicksOn(c, "Manage Auctions"));
            c.check(listed.equals(List.of(bought, expired)), "items put up " + listed + ", want " + bought + ", " + expired);
            List<String> wantTyped = hours > 0
                    ? List.of("" + hours, Long.toString(wantBought), "" + hours, Long.toString(wantExpired))
                    : List.of(Long.toString(wantBought), Long.toString(wantExpired));
            c.check(typed.equals(wantTyped), "signs typed " + typed + ", want " + wantTyped
                    + " (sale price - 1, lowest BIN - 1" + (hours > 0 ? ", the hours before each" : "") + ")");
            List<Integer> durationClicks = FlipCroesusCases.clicksOn(c, "Auction Duration");
            c.check(durationClicks.equals(hours > 0 ? List.of(16, 16) : List.of()), "Auction Duration clicks " + durationClicks);
            c.check(FlipCroesusCases.clicksOn(c, "Create BIN Auction").stream().filter(s -> s == 29).count() == 2,
                    "Create BIN Auction clicks " + FlipCroesusCases.clicksOn(c, "Create BIN Auction"));
            c.check(FlipCroesusCases.clicksOn(c, "Confirm BIN Auction").equals(List.of(11, 11)),
                    "Confirm BIN Auction clicks " + FlipCroesusCases.clicksOn(c, "Confirm BIN Auction"));
            c.note("cycle: " + status + "; put up " + listed + " at " + typed + "; clicks " + FlipCroesusCases.allClicks(c));
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
            c.server().command("clear @a");
            MenuKit.reset(c);
        }
    }

    // ---- 1215-menu-ahadv-sliders ------------------------------------------------------------------------------------

    static final String AHCFG = "ahflip.AhFlipConfig";

    static net.minecraft.client.gui.components.AbstractWidget row(String tab, String label) {
        for (var w : BazaarFlipCustomCases.build(tab)) {
            String text = net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString());
            if (text.startsWith(label + ":")) {
                return w;
            }
        }
        throw new AssertionError(tab + " has no row \"" + label + "\"");
    }

    /** Builds the tab, moves the row's slider to {@code at} (0..1); returns "label text|setting", or why it is no slider. */
    static String slide(String tab, String label, double at, String cls, String getter) {
        var w = row(tab, label);
        if (!Mod.cls("gui.ThemedSliderButton").isInstance(w)) {
            return "NOT A SLIDER (" + w.getClass().getSimpleName() + ")";
        }
        if (at >= 0) {
            Mod.call(w, "setValue", at);
        }
        return net.minecraft.ChatFormatting.stripFormatting(w.getMessage().getString()) + "|"
                + Mod.call(Mod.staticCall(cls, "getInstance"), getter);
    }

    static void sliders(Session c) {
        String adv = "gui.tab.AhAdvisorTab";
        String acc = "accadvisor.AccessoryAdvisorConfig";
        List<String> bad = c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            Object cfg = Mod.staticCall(AHCFG, "getInstance");
            Object accCfg = Mod.staticCall(acc, "getInstance");
            String[] longs = {"MinProfit", "MinSellPrice", "MaxBuyPrice", "CopierUndercut"};
            String[] ints = {"MinProfitPercent", "UndercutTenths", "MinListings"};
            Map<String, Object> old = new HashMap<>();
            for (String k : longs) {
                old.put(k, Mod.call(cfg, "get" + k));
            }
            for (String k : ints) {
                old.put(k, Mod.call(cfg, "get" + k));
            }
            boolean buttons = (Boolean) Mod.call(cfg, "isPriceButtonsEnabledRaw");
            boolean advisor = (Boolean) Mod.call(cfg, "isAdvisorEnabledRaw");
            boolean accOn = (Boolean) Mod.call(accCfg, "isEnabled");
            int rows = (Integer) Mod.call(accCfg, "getRows");
            try {
                Mod.call(cfg, "setPriceButtonsEnabled", true);
                // The rows under a card's switch are built only while it is on.
                Mod.call(cfg, "setAdvisorEnabled", true);
                Mod.call(accCfg, "setEnabled", true);
                // What the old stepping rows could have saved, 3.00M among them (not a stop of the old or the new rows).
                Mod.call(cfg, "setMinProfitPercent", 7);
                Mod.call(cfg, "setUndercutTenths", 75);
                Mod.call(cfg, "setMinProfit", 250_000L);
                Mod.call(cfg, "setMinSellPrice", 3_000_000L);
                Mod.call(cfg, "setMaxBuyPrice", 0L);
                Mod.call(cfg, "setMinListings", 5);
                Mod.call(cfg, "setCopierUndercut", 1_000L);
                Mod.call(accCfg, "setRows", 5);
                String[][] want = {
                        // tab, label, knob (-1 = as built), getter, label text|setting
                        {adv, "Min Profit %", "-1", "getMinProfitPercent", "Min Profit %: 7%|7"},
                        {adv, "Undercut", "-1", "getUndercutTenths", "Undercut: 7.5%|75"},
                        {adv, "Min Profit", "-1", "getMinProfit", "Min Profit: 250.0k|250000"},
                        {adv, "Min Sell Price", "-1", "getMinSellPrice", "Min Sell Price: 3.00M|3000000"},
                        {adv, "Max Buy Price", "-1", "getMaxBuyPrice", "Max Buy Price: Your purse|0"},
                        {adv, "Min Listings", "-1", "getMinListings", "Min Listings: 5|5"},
                        {adv, "Min Profit %", "1", "getMinProfitPercent", "Min Profit %: 100%|100"},
                        {adv, "Min Profit %", "0", "getMinProfitPercent", "Min Profit %: 1%|1"},
                        {adv, "Undercut", "1", "getUndercutTenths", "Undercut: 10.0%|100"},
                        {adv, "Undercut", "0.03", "getUndercutTenths", "Undercut: 0.3%|3"},
                        {adv, "Min Profit", "1", "getMinProfit", "Min Profit: 1.00B|1000000000"},
                        {adv, "Min Profit", "0", "getMinProfit", "Min Profit: Off|0"},
                        {adv, "Min Sell Price", "0", "getMinSellPrice", "Min Sell Price: Off|0"},
                        {adv, "Min Sell Price", "1", "getMinSellPrice", "Min Sell Price: 1.00B|1000000000"},
                        {adv, "Max Buy Price", "0", "getMaxBuyPrice", "Max Buy Price: 10.0k|10000"},
                        {adv, "Max Buy Price", "1", "getMaxBuyPrice", "Max Buy Price: Your purse|0"},
                        {adv, "Min Listings", "0", "getMinListings", "Min Listings: 1|1"},
                        {adv, "Min Listings", "1", "getMinListings", "Min Listings: 20|20"},
                        {"gui.tab.AhPriceButtonsTab", "Undercut", "-1", "getCopierUndercut", "Undercut: 1,000 coins|1000"},
                        {"gui.tab.AhPriceButtonsTab", "Undercut", "0", "getCopierUndercut", "Undercut: None (exact price)|0"},
                        {"gui.tab.AhPriceButtonsTab", "Undercut", "1", "getCopierUndercut", "Undercut: 1,000,000 coins|1000000"},
                };
                for (String[] w : want) {
                    String got = slide(w[0], w[1], Double.parseDouble(w[2]), AHCFG, w[3]);
                    if (!got.equals(w[4])) {
                        out.add(w[1] + " at " + w[2] + ": " + got + ", want " + w[4]);
                    }
                }
                for (String[] w : new String[][]{{"-1", "Rows: 5|5"}, {"0", "Rows: 3|3"}, {"1", "Rows: 15|15"}}) {
                    String got = slide("gui.tab.AccessoryAdvisorTab", "Rows", Double.parseDouble(w[0]), acc, "getRows");
                    if (!got.equals(w[1])) {
                        out.add("Rows at " + w[0] + ": " + got + ", want " + w[1]);
                    }
                }
                // A rebuilt row's knob sits where the saved value is (Max Buy Price was left on Your purse: far right).
                Object knob = Mod.call(row(adv, "Max Buy Price"), "sliderValue");
                if (((Number) knob).doubleValue() != 1.0) {
                    out.add("Max Buy Price knob on Your purse: " + knob);
                }
                // Every amount the old rows stepped through is still a stop.
                long[] stops = (long[]) Mod.field(AHCFG, "COIN_STEPS");
                for (long v : new long[]{50_000L, 100_000L, 250_000L, 500_000L, 1_000_000L, 2_500_000L, 5_000_000L,
                        10_000_000L, 25_000_000L, 50_000_000L, 100_000_000L, 250_000_000L, 500_000_000L, 1_000_000_000L}) {
                    if (java.util.Arrays.stream(stops).noneMatch(x -> x == v)) {
                        out.add("the old stop " + v + " is gone: " + java.util.Arrays.toString(stops));
                    }
                }
                // A slider moved with no press held saves at once: the file holds it after a reload.
                Mod.staticCall(AHCFG, "load");
                Object re = Mod.staticCall(AHCFG, "getInstance");
                String saved = Mod.call(re, "getMinListings") + "|" + Mod.call(re, "getMinSellPrice") + "|"
                        + Mod.call(re, "getUndercutTenths") + "|" + Mod.call(re, "getCopierUndercut");
                if (!saved.equals("20|1000000000|3|1000000")) {
                    out.add("after a reload " + saved + ", want 20|1000000000|3|1000000");
                }
            } finally {
                Object live = Mod.staticCall(AHCFG, "getInstance");
                for (Map.Entry<String, Object> e : old.entrySet()) {
                    Mod.call(live, "set" + e.getKey(), e.getValue());
                }
                Mod.call(live, "setPriceButtonsEnabled", buttons);
                Mod.call(live, "setAdvisorEnabled", advisor);
                Mod.call(live, "save");
                Mod.call(accCfg, "setEnabled", accOn);
                Mod.call(accCfg, "setRows", rows);
                Mod.call(accCfg, "save");
            }
            return out;
        });
        c.check(bad.isEmpty(), "sliders: " + bad);
        c.note("21 AH slider moves and 3 Accessory Advisor ones checked: " + (bad.isEmpty() ? "all as wanted" : bad));
    }

    static String status(Session c) {
        return c.onClient(mc -> String.valueOf(Mod.staticCall("ahflip.AhRelistMacro", "statusForTest")));
    }

    /** Line 1 of every sign update the server received. */
    static List<String> signLines(Session c) {
        List<String> out = new ArrayList<>();
        for (JsonObject e : c.events("sign.update")) {
            out.add(e.getAsJsonArray("lines").get(0).getAsString());
        }
        return out;
    }

    // ---- 2801 -------------------------------------------------------------------------------------------------------

    static void splitDelivery(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null || !Mod.has("bazaarflip.BazaarStackSizes")) {
            return;
        }
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.MAGMA;
        double each = 300.0;
        double npc = 500.0;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, 10_000, each, npc, 0, 10, false)) {
            c.ctx().runOnClient(mc -> Mod.staticCall("bazaarflip.BazaarStackSizes", "clearLearnedForTest"));
            JsonObject page = BazaarFlipCustomCases.instant(p, p.instantTitle(), each, "71,680",
                    BazaarFlipCustomCases.Sign.normal(), 1);
            // Both purchases arrive in two parts, the second six server ticks (300 ms) after the first: Custom Amount's,
            // and Fill my inventory!'s (2,304, the page's own amount; his Gravel was bought that way).
            JsonObject amount = page.getAsJsonObject("on").getAsJsonObject("16").getAsJsonObject("sign")
                    .getAsJsonObject("amount");
            amount.addProperty("splitTicks", 6);
            JsonObject fill = amount.deepCopy();
            fill.remove("reopen");
            fill.remove("max");
            fill.remove("confirm");
            fill.addProperty("n", 2304);
            JsonObject fillAction = new JsonObject();
            fillAction.add("deliver", fill);
            page.getAsJsonObject("on").add("14", fillAction);
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(p, page)));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            int before = BazaarFlipCustomCases.profitCycles(c);
            BazaarFlipCustomCases.startAndAwaitSale(c, before, 1500);
            FlipCroesusCases.requestStop(c);
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            int gives = c.events("menu.give").size();
            int given = BazaarFlipCustomCases.given(c);
            Object cyc = BazaarFlipCustomCases.cycleAt(c, before);
            c.check(given > 64, "delivered " + given + " (need more than a stack to split); typed " + amounts);
            c.check(gives > 1, "the delivery came in " + gives + " stack(s)");
            c.check(cyc != null && BazaarFlipCustomCases.units(cyc, "bought") == given, "record " + cyc + ", delivered " + given);
            c.check(BazaarFlipCustomCases.sold(c) == given, "sold " + BazaarFlipCustomCases.sold(c) + " of " + given);
            c.note("typed " + amounts + ", delivered " + given + " in two parts, record " + cyc + ", sold " + BazaarFlipCustomCases.sold(c));
        }
    }
}
