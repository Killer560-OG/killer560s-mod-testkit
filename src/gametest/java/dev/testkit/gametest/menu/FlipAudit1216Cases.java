package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * flipaudit-1216: AH Flipper correctness found by the overnight flipper audit.
 * <ul>
 *   <li>1216-logic-ahflip-stack-unit: the market is priced per item. Three BINs of 64 at 64,000 (1,000 each) are the
 *       market; one item listed alone at 10,000 is NOT a flip (it was: the 64-stack's 64,000 was read as one item's sale),
 *       a stack of 64 at 32,000 is one and relists at 999 each, and the AH Price Buttons' lowest BIN of one reads 1,000.</li>
 * </ul>
 */
final class FlipAudit1216Cases {

    private static final String ID = "TK_STACK_ITEM";

    private FlipAudit1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-logic-ahflip-stack-unit", FlipAudit1216Cases::stackUnit);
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
}
