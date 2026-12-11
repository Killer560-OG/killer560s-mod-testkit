package dev.testkit.gametest.menu;

import com.sun.net.httpserver.HttpServer;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.awt.image.BufferedImage;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1750-1754 Price Tooltip (mod pricetooltip/, killer560 2026-10-15): Skyblocker-style price lines on item tooltips.
 *
 * <p>Every price comes from an in-client HTTP fake on {@code testkit.fakeHttp.port} (server port + 6, the listener
 * 400/406/410 use), which the case points the mod's {@code hypixel} and {@code hysky} services at for its own duration
 * (the Price Tooltip resolves its URLs at fetch time). The case then runs one real fetch ({@code PriceData.refreshNow})
 * and asserts the fake was asked, so a green line can never come from an empty price table.
 * <ol>
 *   <li>1750 lines: a Hyperion shows exactly "NPC Sell Price: 56,000.0 Coins", "Lowest BIN Price: 5,900,000.0 Coins",
 *       "3 Day Avg. Price: 4,790,000.0 Coins", "Obtained: April 24, 2026", "Museum (Combat): Donated" with yellow labels,
 *       aqua values and a red date; a Bazaar item shows Buy/Sell, and with Shift the whole stack (64x).</li>
 *   <li>1751 value: Est. Item Value of a built Hyperion (recomb, 15 potato books, two enchants, 7 stars, a gem and its
 *       slot, Art of War, a scroll) is 191,500,000.0 at full price and 178,637,500.0 networth-weighted, and Shift lists
 *       the parts.</li>
 *   <li>1752 obtained: the long-millis timestamp and the old "M/d/yy h:mm a" string both read April 24, 2026.</li>
 *   <li>1753 off: switched off no line is added; a plain vanilla item never gets one; the settings survive a reload.</li>
 *   <li>1754 shot: the real inventory screen hovering the Hyperion draws the lines (screenshot in the report).</li>
 *   <li>1104-pricetip-recomb (recombprice-1104, killer560: "it says an items value that a recomb is 7m but on bazaar it
 *       is 9m"): Value Mode defaults to Full Price (also over an old file's saved NETWORTH), the recomb line is the
 *       Bazaar Buy price (9,000,000 in the fake), Networth shows 80% of it, and the Profile Viewer's
 *       networth of the item equals the tooltip's Est. Item Value in both modes.</li>
 *   <li>1104-pricetip-pet (petvalue-1104, killer560: "for pets it should go off of the level of the pet ... percent to
 *       100 and similar listings"): fake LVL_1/LVL_100/LVL_200 lowest BINs; a Legendary Enderman (1M at 1, 21M at 100)
 *       is 1,000,000 at 0 XP, 11,000,000 at half the XP to 100 (level 91) and 21,000,000 at 100 in both modes; 3 candy
 *       take 2,500,000 off in Networth only (5,000,000 at 100); a Tier Boost is its held item on the stored tier's
 *       price; a bare listing within 3 levels wins over the line, one 4 levels away does not; a Golden Dragon is
 *       800,000,000 at level 150 (600M at 100, 1B at 200) and 1B at 200, candy never discounted; a pet with only the
 *       level-100 price uses it; a pet with no price has no Est. Item Value line. The Profile Viewer's pet list
 *       (Networth.calculate) prices an API pet the same way: a half-XP Enderman with 3 candy and a level 100 one make
 *       Pets 32,000,000 at Full Price and 29,500,000 in Networth, not the level-blind ENDERMAN;4 price.</li>
 * </ol>
 */
final class PriceTooltipCases {

    private PriceTooltipCases() {
    }

    static final String CFG = "pricetooltip.PriceTooltipConfig";
    static final String DATA = "pricetooltip.PriceData";
    static final String FEATURE = "pricetooltip.PriceTooltipFeature";
    static final String MUSEUM = "pricetooltip.MuseumDonations";

    static final String HYPERION = "minecraft:iron_sword[custom_data={id:\"HYPERION\",timestamp:1777032000000L}]";
    static final String HYPERION_BUILT = "minecraft:iron_sword[custom_data={id:\"HYPERION\",timestamp:1777032000000L,"
            + "rarity_upgrades:1,hot_potato_count:15,enchantments:{ultimate_wise:5,sharpness:6},upgrade_level:7,"
            + "art_of_war_count:1,ability_scroll:[\"WITHER_SHIELD_SCROLL\"],"
            + "gems:{COMBAT_0:\"PERFECT\",COMBAT_0_gem:\"SAPPHIRE\",unlocked_slots:[\"COMBAT_0\"]}}]";
    static final String DIAMONDS = "minecraft:diamond[custom_data={id:\"ENCHANTED_DIAMOND\"}]";
    static final String VALKYRIE = "minecraft:iron_sword[custom_data={id:\"VALKYRIE\"}]";
    static final String LEGACY_DATE = "minecraft:iron_sword[custom_data={id:\"HYPERION\",timestamp:\"4/24/26 12:00 PM\"}]";

    static void register(Session s) {
        MenuSuite.test(s, "1750-menu-pricetip-lines", PriceTooltipCases::lines);
        MenuSuite.test(s, "1751-menu-pricetip-value", PriceTooltipCases::value);
        MenuSuite.test(s, "1752-menu-pricetip-obtained", PriceTooltipCases::obtained);
        MenuSuite.test(s, "1753-menu-pricetip-off", PriceTooltipCases::off);
        MenuSuite.test(s, "1754-menu-pricetip-shot", PriceTooltipCases::shot);
        MenuSuite.test(s, "1202-menu-pricetip-museum", PriceTooltipCases::museum);
        MenuSuite.test(s, "1104-pricetip-recomb", PriceTooltipCases::recomb);
        MenuSuite.test(s, "1104-pricetip-pet", PriceTooltipCases::pet);
    }

    // ---- the fake -----------------------------------------------------------------------------------------------

    static final class Fake implements AutoCloseable {
        final HttpServer server;
        final Map<String, AtomicInteger> hits = new ConcurrentHashMap<>();
        private final String oldHypixel;
        private final String oldHysky;

        Fake() throws Exception {
            int port = Integer.getInteger("testkit.fakeHttp.port", 0);
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", port), 0);
            server.createContext("/", ex -> {
                String path = ex.getRequestURI().toString();
                hits.computeIfAbsent(path.replaceAll("\\?.*", ""), k -> new AtomicInteger()).incrementAndGet();
                String body = route(path);
                byte[] out = (body == null ? "{}" : body).getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(body == null ? 404 : 200, out.length);
                try (OutputStream os = ex.getResponseBody()) {
                    os.write(out);
                }
            });
            server.start();
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            oldHypixel = System.getProperty("killer560.net.hypixel");
            oldHysky = System.getProperty("killer560.net.hysky");
            System.setProperty("killer560.net.hypixel", base + "/hx");
            System.setProperty("killer560.net.hysky", base + "/hy");
        }

        static String route(String path) {
            if (path.startsWith("/hx/v2/resources/skyblock/items")) {
                String i = itemsOverride;
                return i != null ? i : ITEMS;
            }
            if (path.startsWith("/hx/v2/skyblock/bazaar")) {
                String b = bazaarOverride;
                return b != null ? b : BAZAAR;
            }
            if (path.startsWith("/hy/api/auctions/lowestbins/average")) {
                return path.contains("days=3") ? "{\"HYPERION\":4790000}" : "{\"HYPERION\":4500000}";
            }
            if (path.startsWith("/hy/api/auctions/lowestbins")) {
                String o = lbinOverride;
                if (o != null) return o;
                return "{\"HYPERION\":5900000,\"SHINY_HYPERION\":9000000}";
            }
            return null;
        }

        int hits(String prefix) {
            int n = 0;
            for (var e : hits.entrySet()) {
                if (e.getKey().startsWith(prefix)) {
                    n += e.getValue().get();
                }
            }
            return n;
        }

        /** A case's own Bazaar body (same row count as {@link #BAZAAR}); null serves BAZAAR. Cleared on close. */
        static volatile String bazaarOverride;
        /** A case's own lowest-BIN body (flat id -> coins); null serves the two Hyperion keys. Cleared on close. */
        static volatile String lbinOverride;
        /** A case's own items-resource body; null serves ITEMS. Cleared on close. */
        static volatile String itemsOverride;

        @Override
        public void close() {
            itemsOverride = null;
            bazaarOverride = null;
            lbinOverride = null;
            restore("killer560.net.hypixel", oldHypixel);
            restore("killer560.net.hysky", oldHysky);
            server.stop(0);
        }

        private static void restore(String key, String old) {
            if (old == null) {
                System.clearProperty(key);
            } else {
                System.setProperty(key, old);
            }
        }
    }

    static final String ITEMS = "{\"success\":true,\"items\":["
            + "{\"id\":\"HYPERION\",\"name\":\"Hyperion\",\"material\":\"IRON_SWORD\",\"npc_sell_price\":56000,"
            + "\"museum_data\":{\"donation_xp\":5,\"category\":\"COMBAT\",\"parent\":{}},"
            + "\"upgrade_costs\":[[{\"type\":\"ESSENCE\",\"essence_type\":\"WITHER\",\"amount\":150}],"
            + "[{\"type\":\"ESSENCE\",\"essence_type\":\"WITHER\",\"amount\":300}],"
            + "[{\"type\":\"ESSENCE\",\"essence_type\":\"WITHER\",\"amount\":500}],"
            + "[{\"type\":\"ESSENCE\",\"essence_type\":\"WITHER\",\"amount\":900}],"
            + "[{\"type\":\"ESSENCE\",\"essence_type\":\"WITHER\",\"amount\":1500}]],"
            + "\"gemstone_slots\":[{\"slot_type\":\"SAPPHIRE\",\"costs\":[{\"type\":\"COINS\",\"coins\":250000}]},"
            + "{\"slot_type\":\"COMBAT\",\"costs\":[{\"type\":\"COINS\",\"coins\":250000},"
            + "{\"type\":\"ITEM\",\"item_id\":\"FLAWLESS_JASPER_GEM\",\"amount\":1},"
            + "{\"type\":\"ITEM\",\"item_id\":\"FLAWLESS_SAPPHIRE_GEM\",\"amount\":1},"
            + "{\"type\":\"ITEM\",\"item_id\":\"FLAWLESS_RUBY_GEM\",\"amount\":1},"
            + "{\"type\":\"ITEM\",\"item_id\":\"FLAWLESS_AMETHYST_GEM\",\"amount\":1}]}]},"
            + "{\"id\":\"VALKYRIE\",\"name\":\"Valkyrie\",\"material\":\"IRON_SWORD\","
            + "\"museum_data\":{\"donation_xp\":5,\"category\":\"COMBAT\",\"parent\":{\"VALKYRIE\":\"HYPERION\"}}},"
            + "{\"id\":\"ENCHANTED_DIAMOND\",\"name\":\"Enchanted Diamond\",\"material\":\"DIAMOND\",\"npc_sell_price\":1280}"
            + "]}";

    static final String BAZAAR = bazaar(new Object[][]{
            {"ENCHANTED_DIAMOND", 1700.5, 1600.5},
            {"RECOMBOBULATOR_3000", 10_000_000, 9_000_000},
            {"HOT_POTATO_BOOK", 80_000, 70_000},
            {"FUMING_POTATO_BOOK", 1_500_000, 1_400_000},
            {"ENCHANTMENT_ULTIMATE_WISE_5", 1_000_000, 900_000},
            {"ENCHANTMENT_SHARPNESS_6", 2_000_000, 1_900_000},
            {"ESSENCE_WITHER", 3_000, 2_500},
            {"FIRST_MASTER_STAR", 10_000_000, 9_000_000},
            {"SECOND_MASTER_STAR", 20_000_000, 19_000_000},
            {"THE_ART_OF_WAR", 4_000_000, 3_500_000},
            {"WITHER_SHIELD_SCROLL", 100_000_000, 90_000_000},
            {"PERFECT_SAPPHIRE_GEM", 12_000_000, 11_000_000},
            {"FLAWLESS_JASPER_GEM", 2_000_000, 1_000_000},
            {"FLAWLESS_SAPPHIRE_GEM", 2_000_000, 1_000_000},
            {"FLAWLESS_RUBY_GEM", 2_000_000, 1_000_000},
            {"FLAWLESS_AMETHYST_GEM", 2_000_000, 1_000_000},
            {"DYE_AQUAMARINE", 5_000_000, 4_000_000},
            {"PET_SKIN_ENDERMAN_X", 3_000_000, 2_000_000},
    });

    static String bazaar(Object[][] rows) {
        StringBuilder sb = new StringBuilder("{\"success\":true,\"products\":{");
        for (int i = 0; i < rows.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('"').append(rows[i][0]).append("\":{\"product_id\":\"").append(rows[i][0])
                    .append("\",\"quick_status\":{\"buyPrice\":").append(rows[i][1]).append(",\"sellPrice\":")
                    .append(rows[i][2]).append("}}");
        }
        return sb.append("}}").toString();
    }

    /** Fresh state, the fakes up, one real fetch; returns the fake (close it). */
    static Fake loadPrices(Session c, MenuKit.Cfg cfg) throws Exception {
        cfg.set(CFG, "Enabled", true);
        cfg.set(CFG, "NumberFormat", Mod.enumValue(CFG + "$NumberFormat", "EXACT"));
        cfg.set(CFG, "AverageDays", 3);
        cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", "FULL"));
        cfg.set(CFG, "Breakdown", Mod.enumValue(CFG + "$When", "SHIFT"));
        Fake fake = new Fake();
        Mod.staticCall(DATA, "markStartedForTest");
        Mod.staticCall(DATA, "clearForTest");
        boolean ok = (Boolean) Mod.staticCall(DATA, "refreshNow", true);
        c.check(ok, "PriceData.refreshNow against the fake fetched nothing (" + Mod.staticCall(DATA, "lastError") + ")");
        c.check(fake.hits("/hx/v2/resources/skyblock/items") == 1 && fake.hits("/hx/v2/skyblock/bazaar") == 1
                        && fake.hits("/hy/api/auctions/lowestbins") >= 2,
                "the fake was not asked for every source: " + fake.hits);
        int bins = (Integer) Mod.staticCall(DATA, "lowestBinCount");
        int bz = (Integer) Mod.staticCall(DATA, "bazaarCount");
        int wantBins = Fake.lbinOverride == null ? 2 : Fake.lbinOverride.split(",").length;
        c.check(bins == wantBins && bz == BAZAAR_ROWS, "loaded " + bins + " BIN and " + bz + " Bazaar prices from the fake, expected "
                + wantBins + " and " + BAZAAR_ROWS);
        c.note("fake asked: " + fake.hits + "; loaded " + bins + " BIN, " + bz + " Bazaar");
        return fake;
    }

    static final int BAZAAR_ROWS = 18;

    /** The lines the feature added (raw text, section codes kept), from the vanilla tooltip builder. */
    static List<String> priceLines(Session c, ItemStack stack) {
        return c.onClient(mc -> {
            // The feature's lines are the only ones starting with a yellow label or the breakdown's dash; the vanilla
            // lines of these test items (name, attack stats) carry no section codes.
            List<String> out = new ArrayList<>();
            for (Component line : Screen.getTooltipFromItem(mc, stack)) {
                String s = line.getString();
                if (s.startsWith("§e") || s.startsWith(" §8- ")) {
                    out.add(s);
                }
            }
            return out;
        });
    }

    /** Put a literal stack in hotbar slot {@code slot} and return the client's copy once it arrived. */
    static ItemStack give(Session c, int slot, String stack) {
        return give(c, slot, stack, 1);
    }

    static ItemStack give(Session c, int slot, String stack, int count) {
        c.hx().call("give", "slot", slot, "stack", stack, "count", count);
        c.waitUntil(stack + " in slot " + slot, mc -> !mc.player.getInventory().getItem(slot).isEmpty(), 60);
        c.ctx().waitTicks(2);
        return c.onClient(mc -> mc.player.getInventory().getItem(slot));
    }

    static void shift(Boolean down) {
        Mod.staticCall(FEATURE, "setShiftForTest", down);
    }

    // ---- cases --------------------------------------------------------------------------------------------------

    static void lines(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            Mod.staticCall(MUSEUM, "setDonated", Set.of("HYPERION"));
            shift(false);
            ItemStack hype = give(c, 0, HYPERION);
            List<String> got = priceLines(c, hype);
            List<String> want = List.of(
                    "§eNPC Sell Price: §b56,000.0 Coins",
                    "§eLowest BIN Price: §b5,900,000.0 Coins",
                    "§e3 Day Avg. Price: §b4,790,000.0 Coins",
                    "§eEst. Item Value: §b5,900,000.0 Coins",
                    "§eObtained: §cApril 24, 2026",
                    "§eMuseum (Combat): §bDonated");
            c.note("Hyperion lines: " + got);
            c.check(got.equals(want), "Hyperion lines " + got + ", expected " + want);

            Mod.staticCall(MUSEUM, "setDonated", Set.of());
            List<String> notDonated = priceLines(c, hype);
            c.check(notDonated.contains("§eMuseum (Combat): §cNot Donated"), "empty museum: " + notDonated);

            ItemStack dia = give(c, 1, DIAMONDS, 64);
            List<String> one = priceLines(c, dia);
            // Buy and Sell are two lines since mod 7feff06b ("Bazaar buy and sell on separate tooltip lines").
            // Owner 2026-11-03: a stack shows the whole price and the unit price on every line, Shift or not.
            List<String> stackWant = List.of("§eNPC Sell Price: §b81,920.0 Coins §8(64x 1,280.0 each)",
                    "§eBazaar Buy: §b108,832.0 Coins §8(64x 1,700.5 each)", "§eBazaar Sell: §b102,432.0 Coins §8(64x 1,600.5 each)");
            c.check(one.equals(stackWant), "64 Enchanted Diamonds without Shift: " + one);
            shift(true);
            List<String> stack = priceLines(c, dia);
            c.check(stack.equals(stackWant), "64 Enchanted Diamonds with Shift: " + stack);
            ItemStack single = give(c, 2, DIAMONDS, 1);
            List<String> oneItem = priceLines(c, single);
            c.check(oneItem.equals(List.of("§eNPC Sell Price: §b1,280.0 Coins", "§eBazaar Buy: §b1,700.5 Coins",
                    "§eBazaar Sell: §b1,600.5 Coins")), "one Enchanted Diamond: " + oneItem);
            c.note("diamonds: " + one + " / shift " + stack);
        } finally {
            shift(null);
            Mod.staticCall(MUSEUM, "clearForTest");
            ItemCases.clear(c, 0, 1, 2);
        }
    }

    /** Donated-status line: an upgrade donated stands for the item under it, borrowed reads Borrowed, an unknown or absent museum never reads Not Donated. */
    static void museum(Session c) throws Exception {
        String uuid = "0123456789abcdef0123456789abcdef";
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            shift(false);
            ItemStack valk = give(c, 0, VALKYRIE);
            // Hypixel's museum answer: the member's items keyed by what was donated (Valkyrie's parent is Hyperion).
            Mod.staticCall(MUSEUM, "setDonated", Set.of("HYPERION"));
            List<String> up = priceLines(c, valk);
            c.check(up.contains("§eMuseum (Combat): §bDonated"), "Hyperion donated, Valkyrie hover: " + up);
            ItemStack hype = give(c, 1, HYPERION);
            Mod.staticCall(MUSEUM, "applyJson", "{\"" + uuid + "\":{\"items\":{\"VALKYRIE\":{\"donated_time\":1}}}}", uuid);
            List<String> low = priceLines(c, hype);
            c.check(low.contains("§eMuseum (Combat): §cNot Donated"), "Valkyrie donated does not cover Hyperion above it: " + low);
            Mod.staticCall(MUSEUM, "applyJson", "{\"" + uuid + "\":{\"items\":{\"HYPERION\":{\"borrowing\":true}}}}", uuid);
            List<String> bor = priceLines(c, hype);
            c.check(bor.contains("§eMuseum (Combat): §eBorrowed"), "borrowed Hyperion: " + bor);
            Mod.staticCall(MUSEUM, "applyJson", "{\"" + uuid + "\":{\"items\":{}}}", uuid);
            List<String> none = priceLines(c, hype);
            c.check(none.contains("§eMuseum (Combat): §cNot Donated"), "empty museum: " + none);
            // No entry for this player (museum API off or never opened): unknown, so the line shows only the category.
            Mod.staticCall(MUSEUM, "applyJson", "{\"ffffffffffffffffffffffffffffffff\":{\"items\":{}}}", uuid);
            List<String> unknown = priceLines(c, hype);
            c.check(unknown.contains("§eMuseum (Combat)"), "no museum data for you: " + unknown);
        } finally {
            shift(null);
            Mod.staticCall(MUSEUM, "clearForTest");
            ItemCases.clear(c, 0, 1);
        }
    }

    static void value(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            cfg.set(CFG, "NpcPrice", false);
            cfg.set(CFG, "Obtained", false);
            cfg.set(CFG, "Museum", false);
            shift(false);
            ItemStack built = give(c, 0, HYPERION_BUILT);
            List<String> full = priceLines(c, built);
            c.check(full.contains("§eEst. Item Value: §b191,500,000.0 Coins"), "full price: " + full);
            c.check(full.size() == 3, "without Shift no breakdown is listed: " + full);

            shift(true);
            List<String> parts = priceLines(c, built);
            List<String> want = List.of(
                    " §8- §7Base: §b5,900,000.0",
                    " §8- §7Recombobulator: §b10,000,000.0",
                    " §8- §7Hot Potato Books (10): §b800,000.0",
                    " §8- §7Fuming Potato Books (5): §b7,500,000.0",
                    " §8- §7Enchantments (2): §b3,000,000.0",
                    " §8- §7Wither Essence (3350): §b10,050,000.0",
                    " §8- §7Master Stars (2): §b30,000,000.0",
                    " §8- §7Gemstones (1): §b12,000,000.0",
                    " §8- §7Gemstone Slots (1): §b8,250,000.0",
                    " §8- §7Art of War: §b4,000,000.0",
                    " §8- §7Ability Scrolls (1): §b100,000,000.0");
            c.note("breakdown: " + parts);
            c.check(parts.containsAll(want) && parts.size() == 3 + want.size(), "Shift breakdown " + parts + ", expected " + want);

            cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", "NETWORTH"));
            shift(false);
            List<String> nw = priceLines(c, built);
            c.check(nw.contains("§eEst. Item Value: §b178,637,500.0 Coins"), "networth: " + nw);
            c.note("Est. Item Value full 191,500,000.0, networth " + nw);
        } finally {
            shift(null);
            ItemCases.clear(c, 0);
        }
    }

    static void recomb(Session c) throws Exception {
        // Default: a file from before recombprice-1104 saved "valueMode":"NETWORTH" (the old default); it must load FULL.
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-pricetooltip.json"));
        byte[] old = java.nio.file.Files.exists(file) ? java.nio.file.Files.readAllBytes(file) : null;
        Object mode;
        try {
            java.nio.file.Files.createDirectories(file.getParent());
            java.nio.file.Files.writeString(file, "{\"enabled\":true,\"valueMode\":\"NETWORTH\"}");
            mode = c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return Mod.get(CFG, "getValueMode");
            });
        } finally {
            if (old != null) {
                java.nio.file.Files.write(file, old);
            } else {
                java.nio.file.Files.deleteIfExists(file);
            }
            c.onClient(mc -> Mod.staticCall(CFG, "load"));
        }
        c.check(String.valueOf(mode).equals("FULL"), "Value Mode after loading an old NETWORTH file: " + mode + ", expected FULL");
        c.check("Full Price".equals(Mod.field(Mod.enumValue(CFG + "$ValueMode", "FULL"), "label"))
                        && "Networth".equals(Mod.field(Mod.enumValue(CFG + "$ValueMode", "NETWORTH"), "label")),
                "Value Mode labels");

        Fake.bazaarOverride = BAZAAR.replace("\"RECOMBOBULATOR_3000\",\"quick_status\":{\"buyPrice\":10000000,\"sellPrice\":9000000}",
                "\"RECOMBOBULATOR_3000\",\"quick_status\":{\"buyPrice\":9000000,\"sellPrice\":8500000}");
        c.check(!Fake.bazaarOverride.equals(BAZAAR), "the recomb row of the fake Bazaar was not rewritten");
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            cfg.set(CFG, "ValueMode", mode);
            cfg.set(CFG, "NpcPrice", false);
            cfg.set(CFG, "Obtained", false);
            cfg.set(CFG, "Museum", false);
            double bz = c.onClient(mc -> ((Number) Mod.staticCall(DATA, "unitPrice", "RECOMBOBULATOR_3000")).doubleValue());
            c.check(bz == 9_000_000.0, "the fake Bazaar Buy price of the recomb loaded as " + bz);
            ItemStack built = give(c, 0, HYPERION_BUILT);
            shift(true);
            List<String> full = priceLines(c, built);
            c.note("default mode tooltip: " + full);
            c.check(full.contains(" §8- §7Recombobulator: §b9,000,000.0"), "the recomb part is not the Bazaar price 9,000,000: " + full);
            c.check(full.contains("§eEst. Item Value: §b190,500,000.0 Coins"), "full total: " + full);
            sameAsNetworth(c, built, full);

            cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", "NETWORTH"));
            List<String> nw = priceLines(c, built);
            c.note("Networth tooltip: " + nw);
            c.check(nw.contains(" §8- §7Recombobulator: §b7,200,000.0"), "Networth recomb is not 80%: " + nw);
            sameAsNetworth(c, built, nw);
        } finally {
            Fake.bazaarOverride = null;
            shift(null);
            ItemCases.clear(c, 0);
        }
    }

    /** A pet stack: {@code petInfo} as Hypixel writes it (a JSON string). */
    static String pet(String type, String tier, double exp, int candy, String held) {
        String json = "{\"type\":\"" + type + "\",\"tier\":\"" + tier + "\",\"exp\":" + exp + ",\"candyUsed\":" + candy
                + (held == null ? "" : ",\"heldItem\":\"" + held + "\"") + "}";
        return "minecraft:player_head[custom_data={id:\"PET\",petInfo:'" + json + "'}]";
    }

    /** An Auction House listing (the mod's AuctionListing) of a Legendary Enderman, its icon the stack given in {@code slot}. */
    static Object listing(Session c, int slot, String stack, int level, long price, boolean bin) throws Exception {
        ItemStack icon = give(c, slot, stack).copy();
        return Mod.cls("auction.AuctionListing").getConstructors()[0].newInstance(java.util.UUID.randomUUID(),
                java.util.UUID.randomUUID(), "[Lvl " + level + "] Enderman", "PET", "LEGENDARY", "misc", price, bin, 0L, 0,
                0L, level, null, 0, true, icon);
    }

    static final double LEG_XP_100 = 25_353_230;

    /** The Pets category of Networth.calculate for a profile holding a half-XP Enderman (3 candy) and a level 100 one. */
    static long profilePets(Session c) {
        String profile = "{\"profiles\":[{\"profile_id\":\"p1\",\"cute_name\":\"Test\",\"selected\":true,"
                + "\"members\":{\"00000000000000000000000000000001\":{\"pets_data\":{\"pets\":["
                + "{\"type\":\"ENDERMAN\",\"tier\":\"LEGENDARY\",\"exp\":" + LEG_XP_100 / 2 + ",\"candyUsed\":3},"
                + "{\"type\":\"ENDERMAN\",\"tier\":\"LEGENDARY\",\"exp\":" + LEG_XP_100 + "}]}}}}]}";
        return c.onClient(mc -> {
            Object p = ((List<?>) Mod.staticCall("profileviewer.data.SbProfile", "parseAll",
                    com.google.gson.JsonParser.parseString(profile).getAsJsonObject(),
                    java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"))).get(0);
            try {
                Object inv = Mod.cls("profileviewer.data.SbProfile$Inventories").getDeclaredConstructors()[0].newInstance(
                        List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), 0, List.of(), List.of(), List.of(),
                        List.of(), List.of());
                Object r = Mod.staticCall("profileviewer.data.Networth", "calculate", p, inv, null,
                        Map.of("ENDERMAN;4", 99_000_000.0), null);
                return Networth1104Cases.categoryTotal(r, false, "Pets");
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
    static final double GD_XP_MAX = 214_023_230;

    static void pet(Session c) throws Exception {
        Fake.lbinOverride = "{\"LVL_1_LEGENDARY_ENDERMAN\":1000000,\"LVL_100_LEGENDARY_ENDERMAN\":21000000,"
                + "\"LVL_1_LEGENDARY_GOLDEN_DRAGON\":400000000,\"LVL_100_LEGENDARY_GOLDEN_DRAGON\":600000000,"
                + "\"LVL_200_LEGENDARY_GOLDEN_DRAGON\":1000000000,\"LVL_100_LEGENDARY_GRIFFIN\":50000000,"
                + "\"PET_ITEM_TIER_BOOST\":20000000}";
        String ah = "auction.ah.AhMarket";
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            Mod.staticCall(ah, "setPetListingsForTest", List.of());
            cfg.set(CFG, "NpcPrice", false);
            cfg.set(CFG, "Obtained", false);
            cfg.set(CFG, "Museum", false);
            cfg.set(CFG, "LowestBin", false);
            cfg.set(CFG, "AverageBin", false);
            shift(true);
            Object[][] rows = {
                    // stack, Full Price, Networth
                    {pet("ENDERMAN", "LEGENDARY", 0, 0, null), "1,000,000.0", "1,000,000.0"},
                    {pet("ENDERMAN", "LEGENDARY", LEG_XP_100 / 2, 0, null), "11,000,000.0", "11,000,000.0"},
                    {pet("ENDERMAN", "LEGENDARY", LEG_XP_100, 0, null), "21,000,000.0", "21,000,000.0"},
                    {pet("ENDERMAN", "LEGENDARY", LEG_XP_100 / 2, 3, null), "11,000,000.0", "8,500,000.0"},
                    {pet("ENDERMAN", "LEGENDARY", LEG_XP_100 + 5_000_000, 10, null), "21,000,000.0", "16,000,000.0"},
                    {pet("ENDERMAN", "LEGENDARY", LEG_XP_100 / 2, 0, "PET_ITEM_TIER_BOOST"), "31,000,000.0", "31,000,000.0"},
                    {pet("GOLDEN_DRAGON", "LEGENDARY", LEG_XP_100 + (GD_XP_MAX - LEG_XP_100) / 2, 50, null), "800,000,000.0", "800,000,000.0"},
                    {pet("GOLDEN_DRAGON", "LEGENDARY", GD_XP_MAX, 0, null), "1,000,000,000.0", "1,000,000,000.0"},
                    {pet("GOLDEN_DRAGON", "LEGENDARY", LEG_XP_100, 0, null), "600,000,000.0", "600,000,000.0"},
                    {pet("GRIFFIN", "LEGENDARY", LEG_XP_100 / 2, 0, null), "50,000,000.0", "50,000,000.0"},
            };
            for (String mode : new String[]{"FULL", "NETWORTH"}) {
                cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", mode));
                for (int i = 0; i < rows.length; i++) {
                    ItemStack st = give(c, 0, (String) rows[i][0]);
                    List<String> got = priceLines(c, st);
                    String want = "§eEst. Item Value: §b" + rows[i][mode.equals("FULL") ? 1 : 2] + " Coins";
                    c.note(mode + " row " + i + ": " + got);
                    c.check(got.contains(want), mode + " row " + i + " " + rows[i][0] + ": " + got + ", expected " + want);
                    sameAsNetworth(c, st, got);
                }
            }
            // The breakdown names the level: 3 candy at half XP (level 91) in Networth.
            List<String> nwParts = priceLines(c, give(c, 0, (String) rows[3][0]));
            c.check(nwParts.contains(" §8- §7Base (Lvl 91): §b11,000,000.0") && nwParts.contains(" §8- §7Pet Candy (3): §b-2,500,000.0"),
                    "Networth breakdown of the candied level 91 Enderman: " + nwParts);
            List<String> boostParts = priceLines(c, give(c, 0, (String) rows[5][0]));
            c.check(boostParts.contains(" §8- §7Base (Lvl 91): §b11,000,000.0") && boostParts.contains(" §8- §7Pet Item: §b20,000,000.0"),
                    "Tier Boost breakdown: " + boostParts);

            // The Profile Viewer's pet list prices API pets with the same method (not the level-blind NEU price).
            for (String mode : new String[]{"FULL", "NETWORTH"}) {
                cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", mode));
                long pets = profilePets(c);
                long want = mode.equals("FULL") ? 32_000_000L : 29_500_000L;
                c.note("Profile Viewer Pets " + mode + ": " + pets);
                c.check(pets == want, "Profile Viewer Pets category in " + mode + " is " + pets + ", expected " + want);
            }

            // A real bare listing within 3 levels is the base; one 4 levels away is not. The listings go through the
            // scan's own index: a BIN with a held item, a skinned one and a bid auction at closer levels are skipped.
            cfg.set(CFG, "ValueMode", Mod.enumValue(CFG + "$ValueMode", "FULL"));
            String bare = pet("ENDERMAN", "LEGENDARY", 1000, 0, null);
            Mod.staticCall(ah, "setPetListingsForTest", List.of(
                    listing(c, 1, bare, 89, 9_000_000L, true),
                    listing(c, 2, pet("ENDERMAN", "LEGENDARY", 1000, 0, "PET_ITEM_TIER_BOOST"), 90, 1_000_000L, true),
                    listing(c, 3, bare.replace("\"candyUsed\"", "\"skin\":\"ENDERMAN\",\"candyUsed\""), 91, 1_000_000L, true),
                    listing(c, 4, bare, 92, 500_000L, false),
                    listing(c, 5, bare, 95, 30_000_000L, true)));
            List<String> listed = priceLines(c, give(c, 0, (String) rows[5][0]));
            c.check(listed.contains("§eEst. Item Value: §b29,000,000.0 Coins") && listed.contains(" §8- §7Base (Lvl 91, listed Lvl 89): §b9,000,000.0"),
                    "a level 89 listing for the level 91 pet: " + listed);
            Mod.staticCall(ah, "setPetListingsForTest", List.of(listing(c, 1, bare, 87, 9_000_000L, true)));
            List<String> far = priceLines(c, give(c, 0, (String) rows[5][0]));
            c.check(far.contains("§eEst. Item Value: §b31,000,000.0 Coins"), "a listing 4 levels away was used: " + far);
            c.note("listing near: " + listed + "; far: " + far);

            List<String> none = priceLines(c, give(c, 0, pet("BLAZE", "EPIC", 1000, 0, null)));
            c.check(none.stream().noneMatch(l -> l.startsWith("§eEst. Item Value")), "a pet with no price has a value line: " + none);
        } finally {
            Fake.lbinOverride = null;
            Mod.staticCall(ah, "setPetListingsForTest", List.of());
            shift(null);
            ItemCases.clear(c, 0, 1, 2, 3, 4, 5);
        }
    }

    /** The Profile Viewer's networth of {@code stack} must be the tooltip's Est. Item Value (one shared calculation). */
    private static void sameAsNetworth(Session c, ItemStack stack, List<String> lines) {
        String est = null;
        for (String l : lines) {
            if (l.startsWith("§eEst. Item Value: §b")) {
                est = l.substring("§eEst. Item Value: §b".length(), l.length() - " Coins".length()).replace(",", "");
            }
        }
        c.check(est != null, "no Est. Item Value line: " + lines);
        double tip = Double.parseDouble(est);
        double nw = c.onClient(mc -> ((Number) Mod.call(Mod.staticCall("profileviewer.data.Networth", "itemValue", stack, Map.of()), "total")).doubleValue());
        c.note("tooltip " + tip + ", networth " + nw);
        c.check(Math.abs(tip - nw) < 0.5, "networth " + nw + " differs from the tooltip's Est. Item Value " + tip);
    }

    static void obtained(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true);
            ItemStack modern = give(c, 0, HYPERION);
            ItemStack legacy = give(c, 1, LEGACY_DATE);
            String a = c.onClient(mc -> String.valueOf(Mod.staticCall(FEATURE, "obtainedDate", customData(modern))));
            String b = c.onClient(mc -> String.valueOf(Mod.staticCall(FEATURE, "obtainedDate", customData(legacy))));
            c.check("April 24, 2026".equals(a), "long timestamp 1777032000000 read as " + a);
            c.check("April 24, 2026".equals(b), "string timestamp \"4/24/26 12:00 PM\" read as " + b);
            List<String> lines = priceLines(c, legacy);
            c.check(lines.contains("§eObtained: §cApril 24, 2026"), "legacy item lines: " + lines);
            c.note("obtained: long -> " + a + ", string -> " + b);
        } finally {
            ItemCases.clear(c, 0, 1);
        }
    }

    static Object customData(ItemStack stack) {
        return stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag();
    }

    static void off(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            ItemStack hype = give(c, 0, HYPERION);
            List<String> on = priceLines(c, hype);
            c.check(on.size() >= 4, "switched on, the Hyperion should have lines: " + on);
            cfg.set(CFG, "Enabled", false);
            List<String> off = priceLines(c, hype);
            c.check(off.isEmpty(), "switched off, lines were still added: " + off);
            cfg.set(CFG, "Enabled", true);
            c.hx().give(1, "minecraft:diamond");
            c.ctx().waitTicks(5);
            ItemStack plain = c.onClient(mc -> mc.player.getInventory().getItem(1));
            List<String> none = priceLines(c, plain);
            c.check(none.isEmpty(), "a vanilla diamond got lines: " + none);

            // Survives a restart: save non-defaults, re-read the file.
            Object cfgObj = Mod.cfg(CFG);
            Mod.call(cfgObj, "setAverageDays", 1);
            Mod.call(cfgObj, "setRefreshMinutes", 15);
            Mod.call(cfgObj, "setMuseum", false);
            Mod.call(cfgObj, "save");
            Mod.staticCall(CFG, "load");
            Object reloaded = Mod.cfg(CFG);
            int days = (Integer) Mod.call(reloaded, "getAverageDays");
            int mins = (Integer) Mod.call(reloaded, "getRefreshMinutes");
            boolean museum = (Boolean) Mod.call(reloaded, "isMuseum");
            c.check(days == 1 && mins == 15 && !museum, "after a reload: days " + days + ", minutes " + mins + ", museum " + museum);
            Mod.call(reloaded, "setAverageDays", 3);
            Mod.call(reloaded, "setRefreshMinutes", 5);
            Mod.call(reloaded, "setMuseum", true);
            Mod.call(reloaded, "save");
            c.note("off: no lines; vanilla diamond: no lines; settings survive load()");
        } finally {
            ItemCases.clear(c, 0, 1);
        }
    }

    static void shot(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); Fake fake = loadPrices(c, cfg)) {
            Mod.staticCall(MUSEUM, "setDonated", Set.of("HYPERION"));
            shift(false);
            give(c, 0, HYPERION);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.waitUntil("inventory open", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
            c.ctx().waitTicks(3);
            double[] at = c.onClient(mc -> {
                AbstractContainerScreen<?> scr = (AbstractContainerScreen<?>) McCompat.screen(mc);
                Slot slot = scr.getMenu().slots.get(36); // hotbar slot 0
                int left = (Integer) Mod.field(scr, "leftPos");
                int top = (Integer) Mod.field(scr, "topPos");
                double scale = mc.getWindow().getScreenWidth() / (double) scr.width;
                return new double[]{(left + slot.x + 8) * scale, (top + slot.y + 8) * scale};
            });
            c.ctx().getInput().setCursorPos(at[0], at[1]);
            c.ctx().waitTicks(5);
            // The container path (getTooltipFromContainerItem) must carry the lines, not only Screen.getTooltipFromItem.
            List<String> containerLines = c.onClient(mc -> {
                AbstractContainerScreen<?> scr = (AbstractContainerScreen<?>) McCompat.screen(mc);
                ItemStack st = scr.getMenu().slots.get(36).getItem();
                @SuppressWarnings("unchecked")
                List<Component> l = (List<Component>) Mod.call(scr, "getTooltipFromContainerItem", st);
                List<String> s = new ArrayList<>();
                for (Component x : l) {
                    s.add(x.getString());
                }
                return s;
            });
            c.check(containerLines.contains("§eLowest BIN Price: §b5,900,000.0 Coins"), "container tooltip: " + containerLines);
            int[] on = colourCounts(c, c.name() + "-hyperion");
            // The same screen with the feature off: toasts and the diamond icon count the same in both, so only the
            // difference is the price lines.
            cfg.set(CFG, "Enabled", false);
            c.ctx().waitTicks(3);
            int[] off = colourCounts(c, c.name() + "-off");
            c.note("aqua/yellow px: on " + on[0] + "/" + on[1] + ", off " + off[0] + "/" + off[1]);
            c.check(on[0] - off[0] > 150 && on[1] - off[1] > 150, "the drawn tooltip gained only " + (on[0] - off[0])
                    + " aqua and " + (on[1] - off[1]) + " yellow pixels with the feature on - the price lines were not drawn");
        } finally {
            shift(null);
            Mod.staticCall(MUSEUM, "clearForTest");
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            ItemCases.clear(c, 0);
        }
    }
    /** Screenshot (kept in the report) and its {aqua, yellow} text-pixel counts. */
    static int[] colourCounts(Session c, String name) throws Exception {
        Path taken = c.ctx().takeScreenshot(Report.fileName(name));
        Report.screenshot(name, taken);
        BufferedImage img = javax.imageio.ImageIO.read(taken.toFile());
        int aqua = 0;
        int yellow = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int rgb = img.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (r < 0x70 && g > 0xE8 && b > 0xE8) {
                    aqua++;
                } else if (r > 0xE8 && g > 0xE8 && b < 0x70) {
                    yellow++;
                }
            }
        }
        return new int[]{aqua, yellow};
    }
}
