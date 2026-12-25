package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * flipaudit-1216: AH Flipper correctness found by the overnight flipper audit.
 * <ul>
 *   <li>1216-logic-ahflip-stack-unit: the market is priced per item. Three BINs of 64 at 64,000 (1,000 each) are the
 *       market; one item listed alone at 10,000 is NOT a flip (it was: the 64-stack's 64,000 was read as one item's sale),
 *       a stack of 64 at 32,000 is one and relists at 999 each, and the AH Price Buttons' lowest BIN of one reads 1,000.</li>
 *   <li>1216-menu-ah-relist-own-copy: Auto Relist lists the copy the flipper bought (its Skyblock uuid), never his own
 *       copy of the same item that sits before it in the inventory (the item key ignores enchants, reforges, gems).</li>
 *   <li>1216-menu-ah-relist-floor: a flip bought for 8,000 whose lowest BIN fell to 5,000 survives a restart (its owed
 *       relist is read back from disk) and is relisted at what it cost, not under it; once it has been held at cost past
 *       the cut-loss time it goes at the market price (his rule: below cost only when it would take forever).</li>
 * </ul>
 */
final class FlipAudit1216Cases {

    private static final String ID = "TK_STACK_ITEM";

    private FlipAudit1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-logic-ahflip-stack-unit", FlipAudit1216Cases::stackUnit);
        MenuSuite.test(s, "1216-menu-ah-relist-own-copy", FlipAudit1216Cases::relistOwnCopy);
        MenuSuite.test(s, "1216-menu-ah-relist-floor", FlipAudit1216Cases::relistFloor);
    }

    /** Hypixel's item_bytes for {@code count} of a plain SkyBlock item {@code id}. */
    static String itemBytes(String id, String name, int count) throws Exception {
        CompoundTag t = new CompoundTag();
        t.putShort("id", (short) 339); // paper
        t.putByte("Count", (byte) count);
        t.putShort("Damage", (short) 0);
        CompoundTag tag = new CompoundTag();
        CompoundTag extra = new CompoundTag();
        extra.putString("id", id);
        tag.put("ExtraAttributes", extra);
        CompoundTag display = new CompoundTag();
        display.putString("Name", "§f" + name);
        tag.put("display", display);
        t.put("tag", tag);
        ListTag list = new ListTag();
        list.add(t);
        CompoundTag root = new CompoundTag();
        root.put("i", list);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** One BIN auction as the API lists it. */
    static JsonObject bin(String id, String name, int count, long price) throws Exception {
        long now = System.currentTimeMillis();
        JsonObject a = new JsonObject();
        a.addProperty("uuid", UUID.randomUUID().toString().replace("-", ""));
        a.addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
        a.addProperty("item_name", name);
        a.addProperty("tier", "COMMON");
        a.addProperty("category", "misc");
        a.addProperty("starting_bid", price);
        a.addProperty("bin", true);
        a.addProperty("start", now - 60_000L);
        a.addProperty("end", now + 3_600_000L);
        a.add("bids", new JsonArray());
        a.addProperty("item_bytes", itemBytes(id, name, count));
        return a;
    }

    static void stackUnit(Session c) throws Exception {
        if (!Mod.has("ahflip.AhMarketIndex")) {
            c.note("no AH Flipper in this jar");
            return;
        }
        String name = "TK Stack Item";
        JsonObject market = new JsonObject(); // the full scan: three stacks of 64 at 1,000 each
        JsonArray auctions = new JsonArray();
        for (int i = 0; i < 3; i++) {
            auctions.add(bin(ID, name, 64, 64_000L));
        }
        market.add("auctions", auctions);
        market.addProperty("lastUpdated", System.currentTimeMillis());
        String single = Flip1101MenuCases.page(bin(ID, name, 1, 10_000L));
        String stack = Flip1101MenuCases.page(bin(ID, name, 64, 32_000L));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("ahflip.AhFlipConfig", "MinListings", 1)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfit", 0L)
                    .set("ahflip.AhFlipConfig", "MinProfitPercent", 2)
                    .set("ahflip.AhFlipConfig", "MaxBuyPrice", 0L)
                    .set("ahflip.AhFlipConfig", "UndercutTenths", 0)
                    .set("ahflip.AhFlipConfig", "AdvisorEnabled", false)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false);
            if (Mod.has("fliphub.FlipHubConfig")) {
                cfg.set("fliphub.FlipHubConfig", "HoldScoring", false);
            }
            long lowest = c.onClient(mc -> {
                Object page = Mod.staticCall("auction.AuctionHouseApi", "decodePage", market);
                Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.call(page, "listings"));
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                return (Long) Mod.staticCall("ahflip.AhMarketIndex", "lowestBin", ID);
            });
            c.check(lowest == 1_000L, "lowest BIN of one " + ID + " with only stacks of 64 at 64,000 listed: " + lowest
                    + ", want 1,000 (each)");
            int singleFound = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", single, 0L));
            c.check(singleFound == 0, "one item at 10,000 against stacks at 1,000 each was judged a flip (" + singleFound
                    + " found): it would be bought at 10x what it sells for");
            int stackFound = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", stack, 0L));
            c.check(stackFound == 1, "a stack of 64 at 32,000 (500 each) against 1,000 each: " + stackFound
                    + " flips found, want 1");
            long[] sale = c.onClient(mc -> {
                @SuppressWarnings("unchecked")
                List<Object> q = (List<Object>) Mod.staticCall("ahflip.AhFlipper", "queued");
                if (q.isEmpty()) {
                    return new long[]{-1, -1};
                }
                Object flip = Mod.call(q.get(q.size() - 1), "flip");
                return new long[]{((Number) Mod.call(flip, "sellAt")).longValue(), ((Number) Mod.call(flip, "price")).longValue()};
            });
            c.check(sale[0] == 64 * 999L, "the stack's sale: " + sale[0] + ", want 63,936 (64 at 999)");
            c.note("Market 3 x64 at 64,000: lowest of one " + lowest + "; one at 10,000 -> " + singleFound
                    + " flips; 64 at 32,000 -> " + stackFound + " (sells " + sale[0] + ")");
            c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipper", "resetForTest"));
        }
    }

    /** Skyblock uuids of the paper of {@code id} in his inventory, in slot order. */
    static List<String> paperUuids(net.minecraft.client.Minecraft mc, String id) {
        List<String> out = new ArrayList<>();
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            net.minecraft.world.item.ItemStack st = inv.getItem(i);
            var data = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            if (data != null && id.equals(data.copyTag().getStringOr("id", ""))) {
                out.add(data.copyTag().getStringOr("uuid", "?"));
            }
        }
        return out;
    }

    static void relistOwnCopy(Session c) throws Exception {
        if (!Relist1102MenuCases.newMod(c)) {
            return;
        }
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Relist never active (2798 checks it)");
            return;
        }
        String key = "TK_OWN_COPY";
        String mine = "aaaaaaaa-0000-4000-8000-000000000001";
        String bought = "bbbbbbbb-0000-4000-8000-000000000002";
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            // His own copy first (an earlier slot), then the one the flipper bought: same id, so the same item key.
            for (String u : List.of(mine, bought)) {
                c.server().command("give @a minecraft:paper[minecraft:max_stack_size=1,minecraft:custom_data={id:\""
                        + key + "\",uuid:\"" + u + "\"}]");
            }
            c.ctx().waitTicks(10);
            List<String> before = c.onClient(mc -> paperUuids(mc, key));
            c.check(before.equals(List.of(mine, bought)), "inventory before: " + before);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "remember", key, 5_000L);
                try {
                    Mod.staticCall("ahflip.AhRelistMacro", "noteBoughtCopyForTest", key, "Paper", bought);
                } catch (Throwable older) { // a jar from before the uuid: only the key is known
                    Mod.staticCall("ahflip.AhRelistMacro", "noteBoughtForTest", key, "Paper");
                }
            });
            showRelistMenus(c);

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
            c.ctx().waitTicks(10);
            String status = Relist1102MenuCases.status(c);
            List<String> after = c.onClient(mc -> paperUuids(mc, key));
            c.note("relist with his own copy first: " + status + "; left " + after + "; clicks "
                    + FlipCroesusCases.allClicks(c) + "; prices " + Relist1102MenuCases.signLines(c));
            c.check(status.startsWith("1|"), "listed " + status + ", want 1");
            c.check(after.equals(List.of(mine)), "his own copy " + mine + " must stay and the bought " + bought
                    + " be listed; inventory after: " + after);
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
    static void relistFloor(Session c) throws Exception {
        if (!Relist1102MenuCases.newMod(c)) {
            return;
        }
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Relist never active (2798 checks it)");
            return;
        }
        String key = "TK_FLOOR_ITEM";
        String M = "ahflip.AhRelistMacro";
        MenuKit.reset(c);
        c.server().command("clear @a");
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            c.server().command("give @a minecraft:paper[minecraft:max_stack_size=1,minecraft:custom_data={id:\""
                    + key + "\",uuid:\"cccccccc-0000-4000-8000-000000000003\"}]");
            c.ctx().waitTicks(10);
            long now = System.currentTimeMillis();
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall(M, "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "remember", key, 5_000L); // the market fell to 5,000
                Mod.staticCall(M, "noteBoughtPaidForTest", key, "Paper", 8_000L, 0L);
            });
            c.ctx().waitTicks(40); // the save is written off-thread
            c.ctx().runOnClient(mc -> Mod.staticCall(M, "reloadForTest")); // as after a restart: memory gone
            c.ctx().waitTicks(5);
            String owed = c.onClient(mc -> String.valueOf(Mod.staticCall(M, "owedForTest")));
            c.check(owed.contains(key + "=1"), "owed relist read back from disk after the restart: " + owed);
            long floor = c.onClient(mc -> (Long) Mod.staticCall(M, "floorPrice", key, 1));
            c.check(floor >= 8_000L && floor < 9_000L, "floor for an 8,000 buy after fees: " + floor);

            showRelistMenus(c);
            cfg.set("ahflip.AhFlipConfig", "CopierUndercut", 1L)
                    .set("ahflip.AhFlipConfig", "CopierOwnPrice", true)
                    .set("ahflip.AhFlipConfig", "MinSellPrice", 0L)
                    .set("ahflip.AhFlipConfig", "FlipperEnabled", false)
                    .set("ahflip.AhFlipConfig", "AutoRelist", true);
            c.ctx().runOnClient(mc -> Mod.staticCall(M, "requestNow"));
            c.waitUntil("the relist cycle to finish", mc -> {
                String s = String.valueOf(Mod.staticCall(M, "statusForTest"));
                return s.contains("|IDLE|") && !s.endsWith("|");
            }, 3600);
            String status = Relist1102MenuCases.status(c);
            List<String> typed = Relist1102MenuCases.signLines(c);
            c.note("relist at the floor: " + status + "; prices " + typed + "; floor " + floor);
            c.check(status.startsWith("1|"), "listed " + status + ", want 1");
            c.check(typed.equals(List.of(Long.toString(floor))), "price typed " + typed + ", want the floor " + floor
                    + " (never the market's 4,999 under what it cost)");

            // Held at cost past the cut-loss time: the market price goes, a loss it names.
            long market = c.onClient(mc -> {
                Mod.staticCall(M, "noteBoughtPaidForTest", "TK_OLD_FLOOR", "Old", 8_000L, now - 100 * 3_600_000L);
                return (Long) Mod.staticCall(M, "priceWithFloor", "TK_OLD_FLOOR", "Old", 1, 4_999L, now);
            });
            c.check(market == 4_999L, "held 100 h at cost: sold at the market 4,999, got " + market);
            long fresh = c.onClient(mc -> {
                Mod.staticCall(M, "noteBoughtPaidForTest", "TK_NEW_FLOOR", "New", 8_000L, now - 3_600_000L);
                return (Long) Mod.staticCall(M, "priceWithFloor", "TK_NEW_FLOOR", "New", 1, 4_999L, now);
            });
            c.check(fresh >= 8_000L, "held 1 h at cost: still at the floor, got " + fresh);
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall(M, "resetForTest");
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

    /** Auto Relist's menus: empty Your Bids and Manage Auctions whose Create Auction lists one item (sign, confirm). */
    static void showRelistMenus(Session c) throws Exception {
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
    }
}
