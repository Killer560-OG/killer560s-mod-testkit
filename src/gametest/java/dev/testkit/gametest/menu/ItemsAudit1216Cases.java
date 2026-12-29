package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Field;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * items-fix-1216: item and price findings of audit-items-1216.
 * <ul>
 *   <li>1216-logic-listinghelper-samekey: Listing Helper copies the lowest BIN of the exact item (a Golden Dragon, an
 *       Ultimate Wise V book), never the cheapest pet or book on the AH.</li>
 *   <li>1216-logic-ahflip-scroll-key: a Hyperion with no ability scrolls under three scrolled ones is not a flip; a cheap
 *       scrolled one still is.</li>
 *   <li>1216-logic-ah-packdisabler-icon: with a pack disabler loaded, a decoded listing keeps its stars, lore and data,
 *       so the AH market index still prices it.</li>
 * </ul>
 */
public final class ItemsAudit1216Cases {

    private ItemsAudit1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-logic-listinghelper-samekey", ItemsAudit1216Cases::listingHelperSameKey);
        MenuSuite.test(s, "1216-logic-ahflip-scroll-key", ItemsAudit1216Cases::scrollKey);
        MenuSuite.test(s, "1216-logic-ah-packdisabler-icon", ItemsAudit1216Cases::packDisablerIcon);
    }

    /** Hypixel's item_bytes: one legacy item {@code legacyId} with these ExtraAttributes, name and lore. */
    public static String itemBytes(int legacyId, CompoundTag extra, String name, List<String> lore, int count) throws Exception {
        CompoundTag t = new CompoundTag();
        t.putShort("id", (short) legacyId);
        t.putByte("Count", (byte) count);
        t.putShort("Damage", (short) 0);
        CompoundTag tag = new CompoundTag();
        tag.put("ExtraAttributes", extra);
        CompoundTag display = new CompoundTag();
        display.putString("Name", name);
        ListTag l = new ListTag();
        for (String line : lore) {
            l.add(StringTag.valueOf(line));
        }
        display.put("Lore", l);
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

    public static JsonObject bin(String itemName, String itemBytes, long price) {
        long now = System.currentTimeMillis();
        JsonObject a = new JsonObject();
        a.addProperty("uuid", UUID.randomUUID().toString().replace("-", ""));
        a.addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
        a.addProperty("item_name", itemName);
        a.addProperty("tier", "LEGENDARY");
        a.addProperty("category", "misc");
        a.addProperty("starting_bid", price);
        a.addProperty("bin", true);
        a.addProperty("start", now - 60_000L);
        a.addProperty("end", now + 3_600_000L);
        a.add("bids", new JsonArray());
        a.addProperty("item_bytes", itemBytes);
        return a;
    }

    static JsonObject market(JsonObject... auctions) {
        JsonObject m = new JsonObject();
        JsonArray a = new JsonArray();
        for (JsonObject o : auctions) {
            a.add(o);
        }
        m.add("auctions", a);
        m.addProperty("lastUpdated", System.currentTimeMillis());
        return m;
    }

    static CompoundTag pet(String type) {
        CompoundTag e = new CompoundTag();
        e.putString("id", "PET");
        e.putString("petInfo", "{\"type\":\"" + type + "\",\"active\":false,\"exp\":25000000.0,\"tier\":\"LEGENDARY\"}");
        return e;
    }

    static CompoundTag book(String enchant, int level) {
        CompoundTag e = new CompoundTag();
        e.putString("id", "ENCHANTED_BOOK");
        CompoundTag en = new CompoundTag();
        en.putInt(enchant, level);
        e.put("enchantments", en);
        return e;
    }

    static CompoundTag hyperion(boolean scrolled) {
        CompoundTag e = new CompoundTag();
        e.putString("id", "HYPERION");
        e.putInt("upgrade_level", 5);
        if (scrolled) {
            ListTag s = new ListTag();
            for (String id : List.of("IMPLOSION_SCROLL", "SHADOW_WARP_SCROLL", "WITHER_SHIELD_SCROLL")) {
                s.add(StringTag.valueOf(id));
            }
            e.put("ability_scroll", s);
        }
        return e;
    }

    /** What Copy Lowest - 1 would copy plus one: the fixed jar's total, or the old jar's matched listing price. */
    static long helperPrice(ItemStack listed) {
        Object r = Mod.staticCall("auction.ListingHelperFeature", "bestMatch", listed);
        if (r == null) {
            return -1;
        }
        if (r instanceof Long l) {
            return l;
        }
        return ((Number) Mod.call(Mod.call(r, "listing"), "startingBid")).longValue();
    }

    static ItemStack stack(CompoundTag extra, String name) {
        ItemStack st = new ItemStack(Items.PLAYER_HEAD);
        st.set(DataComponents.CUSTOM_DATA, CustomData.of(extra));
        st.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return st;
    }

    static void listingHelperSameKey(Session c) throws Exception {
        long gd = 600_000_000L;
        long uw = 3_000_000L;
        JsonObject m = market(
                bin("[Lvl 100] Golden Dragon", itemBytes(397, pet("GOLDEN_DRAGON"), "§7[Lvl 100] §6Golden Dragon", List.of(), 1), gd),
                bin("[Lvl 100] Golden Dragon", itemBytes(397, pet("GOLDEN_DRAGON"), "§7[Lvl 100] §6Golden Dragon", List.of(), 1), gd + 50_000_000L),
                bin("[Lvl 100] Bee", itemBytes(397, pet("BEE"), "§7[Lvl 100] §6Bee", List.of(), 1), 900_000L),
                bin("Enchanted Book", itemBytes(403, book("ultimate_wise", 5), "§fEnchanted Book", List.of("§d§lWise V"), 1), uw),
                bin("Enchanted Book", itemBytes(403, book("sharpness", 1), "§fEnchanted Book", List.of("§9Sharpness I"), 1), 10_000L));
        String body = Flip1101MenuCases.page(m.getAsJsonArray("auctions").asList().stream()
                .map(e -> e.getAsJsonObject()).toArray(JsonObject[]::new));
        int n = AuctionHouseCases.offClient(c, "parse", () -> (Integer) Mod.staticCall("auction.AuctionHouseApi", "applyPagesForTest", List.of(body)));
        c.check(n == 5, "the AH parser kept " + n + " of 5 listings");
        long[] got = c.onClient(mc -> {
            if (Mod.has("ahflip.AhMarketIndex")) {
                Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.staticCall("auction.AuctionHouseApi", "getListings"));
            }
            return new long[]{
                    helperPrice(stack(pet("GOLDEN_DRAGON"), "[Lvl 100] Golden Dragon")),
                    helperPrice(stack(book("ultimate_wise", 5), "Enchanted Book"))};
        });
        c.note("Listing Helper price: Golden Dragon " + got[0] + " (want " + gd + "), Ultimate Wise V book " + got[1]
                + " (want " + uw + "); the cheapest pet is 900,000 and the cheapest book 10,000");
        c.check(got[0] == gd, "Golden Dragon priced at " + got[0] + ", want the lowest Golden Dragon " + gd);
        c.check(got[1] == uw, "Ultimate Wise V book priced at " + got[1] + ", want the lowest Ultimate Wise V " + uw);
    }

    static void scrollKey(Session c) throws Exception {
        if (!Mod.has("ahflip.AhMarketIndex")) {
            c.note("no AH Flipper in this jar");
            return;
        }
        String name = "Heroic Hyperion ✪✪✪✪✪";
        JsonObject m = market(
                bin(name, itemBytes(267, hyperion(true), "§6" + name, List.of(), 1), 1_000_000_000L),
                bin(name, itemBytes(267, hyperion(true), "§6" + name, List.of(), 1), 1_010_000_000L),
                bin(name, itemBytes(267, hyperion(true), "§6" + name, List.of(), 1), 1_020_000_000L));
        String stripped = Flip1101MenuCases.page(bin(name, itemBytes(267, hyperion(false), "§6" + name, List.of(), 1), 380_000_000L));
        String cheap = Flip1101MenuCases.page(bin(name, itemBytes(267, hyperion(true), "§6" + name, List.of(), 1), 700_000_000L));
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
            c.ctx().runOnClient(mc -> {
                Object page = Mod.staticCall("auction.AuctionHouseApi", "decodePage", m);
                Mod.staticCall("ahflip.AhMarketIndex", "rebuild", Mod.call(page, "listings"));
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
            });
            int strippedFound = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", stripped, 0L));
            int cheapFound = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", cheap, 0L));
            c.note("market: 3 scrolled 5-star Hyperions from 1B; bare at 380M -> " + strippedFound
                    + " flips (want 0), scrolled at 700M -> " + cheapFound + " (want 1)");
            c.check(strippedFound == 0, "a Hyperion with no scrolls at 380M was judged a flip against scrolled ones at 1B ("
                    + strippedFound + " found)");
            c.check(cheapFound == 1, "a scrolled Hyperion at 700M under scrolled ones at 1B: " + cheapFound + " flips, want 1");
            c.ctx().runOnClient(mc -> Mod.staticCall("ahflip.AhFlipper", "resetForTest"));
        }
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> fabricModMap() throws Exception {
        Class<?> impl = Class.forName("net.fabricmc.loader.impl.FabricLoaderImpl");
        Object loader = impl.getField("INSTANCE").get(null);
        Field f = impl.getDeclaredField("modMap");
        f.setAccessible(true);
        return (Map<String, Object>) f.get(loader);
    }

    static void packDisablerIcon(Session c) throws Exception {
        String name = "Heroic Hyperion ✪✪✪✪✪";
        JsonObject m = market(bin(name, itemBytes(267, hyperion(true), "§6" + name,
                List.of("§7Gear Score: §d1000", "§6§lLEGENDARY DUNGEON SWORD"), 1), 900_000_000L));
        Object[] got = c.onClient(mc -> {
            boolean already = Boolean.TRUE.equals(Mod.staticCall("interop.DetectedMods", "isPackDisablerActive"));
            Map<String, Object> mods = null;
            try {
                if (!already) {
                    mods = fabricModMap();
                    mods.put("packdisabler", mods.get("minecraft"));
                }
                boolean on = Boolean.TRUE.equals(Mod.staticCall("interop.DetectedMods", "isPackDisablerActive"));
                Object page = Mod.staticCall("auction.AuctionHouseApi", "decodePage", m);
                List<Object> ls = (List<Object>) Mod.call(page, "listings");
                ItemStack icon = (ItemStack) Mod.call(ls.get(0), "icon");
                CustomData data = icon.get(DataComponents.CUSTOM_DATA);
                int stars = data == null ? -1 : data.copyTag().getIntOr("upgrade_level", -1);
                ItemLore lore = icon.get(DataComponents.LORE);
                int loreLines = lore == null ? 0 : lore.lines().size();
                String key = Mod.has("ahflip.AhItemKey") ? (String) Mod.staticCall("ahflip.AhItemKey", "of", icon, name) : "?";
                int indexed = -1;
                if (Mod.has("ahflip.AhMarketIndex")) {
                    Mod.staticCall("ahflip.AhMarketIndex", "rebuild", ls);
                    indexed = ((Number) Mod.staticCall("ahflip.AhMarketIndex", "size")).intValue();
                }
                return new Object[]{on, stars, loreLines, key, indexed, icon.getItem().toString()};
            } catch (Exception e) {
                throw new RuntimeException(e);
            } finally {
                if (mods != null) {
                    mods.remove("packdisabler");
                }
            }
        });
        c.note("pack disabler on=" + got[0] + ": listing icon " + got[5] + " stars " + got[1] + ", lore lines " + got[2]
                + ", key " + got[3] + ", index items " + got[4]);
        c.check(Boolean.TRUE.equals(got[0]), "could not turn the pack disabler on for the case");
        c.check((Integer) got[1] == 5, "the listing icon lost its upgrade_level (" + got[1] + ")");
        c.check((Integer) got[2] >= 2, "the listing icon lost its lore (" + got[2] + " lines)");
        c.check(!"".equals(got[3]), "AhItemKey of the listing is empty: no AH price feature can price it");
        c.check((Integer) got[4] != 0, "the AH market index holds " + got[4] + " items after indexing the listing");
    }
}
