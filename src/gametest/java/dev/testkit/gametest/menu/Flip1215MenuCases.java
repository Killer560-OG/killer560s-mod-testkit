package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * bzsmall-1215: three flipper faults from one session of the owner's.
 * <ul>
 *   <li>1215-menu-bzflip-purse-settle: the sidebar shows a sale's coins a second late; the next Insta Buy is sized by
 *       the purse with the sale in it, not by the stale line.</li>
 *   <li>1215-menu-bzflip-npc-count-repeat: the same "You sold" line three times in a row (one per stack) is three
 *       sales on today's NPC count; a single line still counts once.</li>
 *   <li>1215-menu-ah-relist-same-item: three bought copies of one item are three listings.</li>
 * </ul>
 */
final class Flip1215MenuCases {

    private Flip1215MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1215-menu-bzflip-purse-settle", Flip1215MenuCases::purseSettle);
        MenuSuite.test(s, "1215-menu-bzflip-npc-count-repeat", Flip1215MenuCases::npcCountRepeat);
        MenuSuite.test(s, "1215-menu-ah-relist-same-item", Flip1215MenuCases::relistSameItem);
    }

    static void sidebar(Session c, long purse) {
        c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ §bVillage", "", String.format("Purse: §6%,d", purse),
                "", "§ewww.hypixel.net");
    }

    static void purseSettle(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        double each = 1_900.0;
        double npc = 2_400.0;
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.PUFFER;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, 5_000, each, npc, 0, 10, false)) {
            JsonObject page = BazaarFlipCustomCases.instant(p, BazaarFlipCustomCases.PUFFER_CUT, each, "71,680",
                    BazaarFlipCustomCases.Sign.normal(), 3);
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", BazaarFlipCustomCases.bazaar(p, page)));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            // 1,000,000 / 1.04 (the quote) / 1,900.
            long first = 506;
            for (int i = 0; i < 900 && BazaarFlipCustomCases.given(c) < first && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            c.check(BazaarFlipCustomCases.given(c) == first, "first buy delivered " + BazaarFlipCustomCases.given(c)
                    + ", sign " + BazaarFlipCustomCases.signAmounts(c) + ", stopped with " + BazaarFlipCustomCases.stopReason(c));
            long afterBuy = 1_000_000L - (long) (first * each);
            sidebar(c, afterBuy);
            for (int i = 0; i < 900 && BazaarFlipCustomCases.sold(c) < first && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            c.check(BazaarFlipCustomCases.sold(c) == first, "sold " + BazaarFlipCustomCases.sold(c));
            // Hypixel's sidebar: the sale's coins show a second after the last "You sold" line.
            c.ctx().waitTicks(20);
            long afterSale = afterBuy + (long) (first * npc);
            sidebar(c, afterSale);
            for (int i = 0; i < 400 && BazaarFlipCustomCases.signAmounts(c).size() < 2 && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            FlipCroesusCases.requestStop(c);
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            long second = (long) Math.floor(afterSale / 1.04 / each);
            c.check(FlipCroesusCases.first(amounts, 2).equals(List.of(Long.toString(first), Long.toString(second))),
                    "amounts typed " + amounts + ", want " + first + " then " + second + " (purse " + afterSale
                            + " once the sidebar shows the sale; the stale line read " + afterBuy + ")");
            c.note("sidebar a second behind the sale: amounts typed " + amounts + " (purse 1,000,000 -> " + afterBuy
                    + " -> " + afterSale + ")");
        }
    }

    static void npcCountRepeat(Session c) throws Exception {
        if (!Mod.has("bazaarflip.BazaarFlipNpcLimit")) {
            c.note("mod before the NPC sale count: nothing to check");
            return;
        }
        String limit = "bazaarflip.BazaarFlipNpcLimit";
        try {
            c.ctx().runOnClient(mc -> Mod.staticCall(limit, "setSoldTodayForTest", 0.0));
            c.ctx().waitTicks(10);
            String line = "tellraw @a {\"text\":\"You sold Enchanted Ancient Claw x64 for 2,048,000 Coins!\"}";
            c.server().command(line);
            c.ctx().waitTicks(20);
            double one = c.onClient(mc -> ((Number) Mod.staticCall(limit, "soldToday")).doubleValue());
            c.check(one == 2_048_000.0, "one line counted " + one + ", want 2,048,000");
            // One per stack, as fast as the NPC takes them.
            c.server().command(line);
            c.server().command(line);
            c.server().command(line);
            c.ctx().waitTicks(20);
            double four = c.onClient(mc -> ((Number) Mod.staticCall(limit, "soldToday")).doubleValue());
            c.check(four == 4 * 2_048_000.0, "after three more of the same line the count is " + four + ", want "
                    + 4 * 2_048_000.0);
            c.note("NPC count: one line " + one + ", three more of the same line in a row " + four);
        } finally {
            c.ctx().runOnClient(mc -> Mod.staticCall(limit, "setSoldTodayForTest", 0.0));
        }
    }

    static void relistSameItem(Session c) throws Exception {
        if (!Relist1102MenuCases.newMod(c)) {
            return;
        }
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Relist never active (2798 checks it)");
            return;
        }
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            List<Object[]> m = Relist1102MenuCases.twoMarkets(c);
            c.check(!m.isEmpty(), "no plain item with a BIN in the fixture");
            if (m.isEmpty()) {
                return;
            }
            String bought = (String) m.get(0)[0];
            long sellAt = 4_321_000L;
            int copies = 3;
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "remember", bought, sellAt);
                for (int i = 0; i < copies; i++) {
                    Mod.staticCall("ahflip.AhRelistMacro", "noteBoughtForTest", bought, "Paper");
                }
            });
            // Three separate stacks of the one item, as three BIN buys leave them.
            for (int i = 0; i < copies; i++) {
                c.server().command("give @a minecraft:paper[minecraft:max_stack_size=1,minecraft:custom_data={id:\""
                        + bought + "\"}]");
            }
            c.ctx().waitTicks(10);
            JsonObject createConfirm = FlipCroesusCases.menu("Confirm BIN Auction", 3, Map.of(
                    11, FlipCroesusCases.item("minecraft:green_terracotta", "§aConfirm"),
                    15, FlipCroesusCases.item("minecraft:red_terracotta", "§cCancel")),
                    Map.of(11, FlipCroesusCases.closeWith("BIN Auction started for Paper!")));
            JsonObject createPriced = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item Price", "§7Buy it now: §6{price} coins"),
                    29, FlipCroesusCases.item("minecraft:green_terracotta", "§aCreate BIN Auction"),
                    33, FlipCroesusCases.item("minecraft:clock", "§aAuction Duration", "§7Duration: §e6 Hours")),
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
            JsonObject create = FlipCroesusCases.menu("Create BIN Auction", 6, Map.of(
                    13, FlipCroesusCases.item("minecraft:stone_button", "§eClick an item in your inventory!"),
                    31, FlipCroesusCases.item("minecraft:gold_ingot", "§6Item Price", "§7Buy it now: §60 coins"),
                    29, FlipCroesusCases.item("minecraft:red_terracotta", "§cCreate BIN Auction"),
                    33, FlipCroesusCases.item("minecraft:clock", "§aAuction Duration")),
                    Map.of(31, signAction));
            create.addProperty("listSlot", 13);
            JsonObject manageEmpty = FlipCroesusCases.menu("Manage Auctions", 6, Map.of(
                    24, FlipCroesusCases.item("minecraft:golden_horse_armor", "§aCreate Auction"),
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                    Map.of(24, FlipCroesusCases.open(create)));
            JsonObject bidsEmpty = FlipCroesusCases.menu("Your Bids", 6, Map.of(
                    49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), new HashMap<>());
            JsonObject close = new JsonObject();
            close.addProperty("close", true);
            bidsEmpty.getAsJsonObject("on").add("49", close);
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", Relist1102MenuCases.mainMenu(bidsEmpty, manageEmpty)));

            cfg.set("ahflip.AhFlipConfig", "CopierUndercut", 1L)
                    .set("ahflip.AhFlipConfig", "CopierOwnPrice", true)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false)
                    .set("ahflip.AhFlipConfig", "AutoRelist", true);
            c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhRelistMacro", "requestNow"));
            c.waitUntil("the relist cycle to finish", mc -> {
                String s = String.valueOf(Mod.staticCall("ahflip.AhRelistMacro", "statusForTest"));
                return s.contains("|IDLE|") && !s.endsWith("|");
            }, 3600);
            String status = Relist1102MenuCases.status(c);
            List<String> listed = new ArrayList<>();
            for (JsonObject e : c.events("menu.list")) {
                listed.add(e.get("skyblockId").getAsString());
            }
            c.check(status.startsWith(copies + "|"), "listed " + status + " (want " + copies + "); clicks "
                    + FlipCroesusCases.allClicks(c) + "; commands " + c.commands());
            c.check(listed.equals(List.of(bought, bought, bought)), "items put up " + listed + ", want three " + bought);
            c.check(FlipCroesusCases.clicksOn(c, "Confirm BIN Auction").equals(List.of(11, 11, 11)),
                    "Confirm BIN Auction clicks " + FlipCroesusCases.clicksOn(c, "Confirm BIN Auction"));
            c.note("three bought copies of " + bought + ": " + status + "; put up " + listed + " at "
                    + Relist1102MenuCases.signLines(c));
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            c.hx().call("menu.onCommand", Hx.args("name", "ah", "menu", JsonNull.INSTANCE));
            c.server().command("clear @a");
            MenuKit.reset(c);
        }
    }
}
