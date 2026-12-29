package dev.testkit.gametest.logic;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.Authenticator;
import java.net.CookieHandler;
import java.net.InetSocketAddress;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpHeaders;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;

/**
 * 1223-logic-gamedata-*: the bundled game data against what SkyBlock 0.28 ships, and what each parser does with a slow,
 * empty, changed or failed answer (no wrong number kept as right, no table lost, no failure remembered for good).
 */
public final class GameData1223Cases {

    private static final String A = "/assets/killer560smod/";
    private static final String PRICES = "rngmeter.HypixelMarketPrices";

    private GameData1223Cases() {
    }

    private static JsonObject resource(String path) throws Exception {
        try (InputStream in = Mod.cls("auction.BazaarCatalog").getResourceAsStream(A + path)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private static Set<String> strings(JsonElement a) {
        Set<String> out = new java.util.LinkedHashSet<>();
        a.getAsJsonArray().forEach(e -> out.add(e.getAsString()));
        return out;
    }

    private static int sum(JsonObject o, String... keys) {
        int n = 0;
        for (String k : keys) {
            n += o.get(k).getAsInt();
        }
        return n;
    }

    // ---- 1223-logic-gamedata-tables ----------------------------------------------------------------------------------

    static void tables(LogicCase c) throws Exception {
        Map<String, Double> cyclamen = new HashMap<>();
        for (JsonElement e : resource("rngtracker/drop-table.json").getAsJsonArray("drops")) {
            JsonObject d = e.getAsJsonObject();
            if ("Cyclamen Dye".equals(d.get("name").getAsString())) {
                cyclamen.put(d.get("activity").getAsString(), d.get("chance").getAsDouble());
            }
        }
        c.check("Cyclamen Dye has 0.28's doubled odds", Double.valueOf(8e-6).equals(cyclamen.get("mob:Bladesoul"))
                && Double.valueOf(2e-7).equals(cyclamen.get("mob:Blaze")) && cyclamen.size() > 25, cyclamen.toString());

        JsonObject extras = resource("profileviewer/extras.json");
        JsonObject minions = extras.getAsJsonObject("sbpv_minions");
        Set<String> max11 = strings(minions.get("max11"));
        JsonObject levels = resource("profileviewer/sblevels.json");
        JsonObject minionXp = levels.getAsJsonObject("minion_xp");
        Set<String> all = new java.util.LinkedHashSet<>();
        int craft = 0;
        for (JsonElement cat : minions.getAsJsonArray("categories")) {
            for (String m : strings(cat.getAsJsonObject().get("minions"))) {
                c.check("minion " + m + " is listed once", all.add(m), "twice");
                for (int t = 1; !"FISHING".equals(m) && t <= (max11.contains(m) ? 11 : 12); t++) {
                    craft += minionXp.get(String.valueOf(t)).getAsInt();
                }
            }
        }
        c.check("the Minions page has 0.28's nine new minions", all.containsAll(Set.of("COPPER", "SVEN", "COD", "LILY_PAD", "SPONGE", "SQUID",
                "SALMON", "PUFFERFISH", "TROPICAL_FISH")) && all.size() == 69, all.size() + " " + all);
        c.check("the minions without a Tier XII stone stop at XI", max11.containsAll(Set.of("SPONGE", "SQUID", "SALMON", "PUFFERFISH", "TROPICAL_FISH"))
                && !max11.contains("COD") && !max11.contains("SVEN"), max11.toString());
        JsonObject visitors = extras.getAsJsonObject("sbpv_garden").getAsJsonObject("visitors");
        c.check("Garden visitors have their 0.28 names", visitors.get("jack").getAsString().endsWith("Farmer Jack")
                && visitors.get("vex").getAsString().endsWith("Cleric Vex") && visitors.get("lynn").getAsString().endsWith("Librarian Lynn"),
                visitors.get("jack") + " " + visitors.get("vex") + " " + visitors.get("lynn"));

        // The SkyBlock Level caps follow from the other bundled tables.
        JsonObject core = levels.getAsJsonObject("core_task");
        JsonObject skills = resource("profileviewer/skills.json");
        if (skills.has("skills")) {
            skills = skills.getAsJsonObject("skills");
        }
        int skillXp = 0;
        for (String id : List.of("TAMING", "MINING", "FORAGING", "ENCHANTING", "CARPENTRY", "FARMING", "COMBAT", "FISHING", "ALCHEMY", "HUNTING")) {
            for (int n = 1; n <= skills.getAsJsonObject(id).get("maxLevel").getAsInt(); n++) {
                skillXp += n <= 10 ? 5 : n <= 25 ? 10 : n <= 50 ? 20 : 30;
            }
        }
        int tiers = 0;
        for (var cat : resource("collectiontracker/collections.json").getAsJsonObject("collections").entrySet()) {
            for (var it : cat.getValue().getAsJsonObject().getAsJsonObject("items").entrySet()) {
                tiers += it.getValue().getAsJsonObject().getAsJsonArray("tiers").size();
            }
        }
        c.check("Skill Level Up's cap is the sum over the ten skills", core.get("skill_level_up").getAsInt() == skillXp, core.get("skill_level_up") + " vs " + skillXp);
        c.check("Collections' cap is 4 XP a tier", core.get("collections").getAsInt() == tiers * 4, core.get("collections") + " vs " + tiers * 4);
        c.check("Craft Minions' cap is the sum over the minions", core.get("craft_minions").getAsInt() == craft, core.get("craft_minions") + " vs " + craft);
        JsonObject cat = levels.getAsJsonObject("category_xp"), slay = levels.getAsJsonObject("slaying_task"), misc = levels.getAsJsonObject("miscellaneous_task");
        c.check("Core Task's total is the sum of its tasks", cat.get("core_task").getAsInt() == sum(core, "skill_level_up", "fairy_souls", "collections",
                "craft_minions", "bank_upgrades", "fast_travel_unlocked"), cat.toString());
        c.check("Slaying Task's total is the sum of its tasks", cat.get("slaying_task").getAsInt() == sum(slay, "slayer_level_up", "boss_collections",
                "slay_dragons", "defeat_slayers", "defeat_kuudra", "defeat_arachne", "mythological_kills", "bestiary_progress"), cat.toString());
        c.check("Misc. Task's total is the sum of its tasks", cat.get("miscellaneous_task").getAsInt() == sum(misc, "the_dojo", "harp_songs",
                "abiphone_contacts", "community_shop_upgrades", "timecharm", "personal_bank_upgrades", "unlocking_relays", "consumable_items"), cat.toString());
        int shops = 0;
        for (var e : levels.getAsJsonObject("essence_shop_task").entrySet()) {
            shops += e.getKey().endsWith("_shop") ? e.getValue().getAsInt() : 0;
        }
        c.check("Essence's total counts every shop that has perks", cat.get("essence_shop_task").getAsInt() == shops
                && levels.getAsJsonObject("essence_shop_task").has("essence_forest_shop"), shops + " " + levels.getAsJsonObject("essence_shop_task"));

        JsonObject related = levels.getAsJsonObject("skill_related_task"), mine = related.getAsJsonObject("mining"), fish = related.getAsJsonObject("fishing");
        c.check("Skill Related Task's total is the sum of its tasks", cat.get("skill_related_task").getAsInt() == sum(mine, "hotm", "commission_milestone",
                "potm", "crystal_nucleus", "fossil_research") + sum(related.getAsJsonObject("farming"), "anita_shop_upgrades") + sum(fish, "trophy_fish"),
                cat.get("skill_related_task") + " vs " + related);
        c.check("the removed Rock and Dolphin milestones give no XP", !mine.has("rock_milestone") && !fish.has("dolphin_milestone"), related.toString());
        Set<String> safari = strings(levels.getAsJsonObject("essence_perks").get("ESSENCE_SAFARI"));
        c.check("the Safari shop's eagle perk counts under either spelling", safari.containsAll(Set.of("eagle_advantage", "eagles_advantage")), safari.toString());

        Object drops = Mod.staticCall("luck.DropTable", "get");
        for (Object[] w : new Object[][] {{"Superior Dragon", 367, "Power VII", 450, 12_500}, {"End Stone Protector", 310, "Protection VII", 240, 50_000}}) {
            String act = "mob:" + w[0], book = "Enchanted Book (" + w[2] + ")";
            c.check("the table knows the " + w[0], act.equals(Mod.call(drops, "mobActivity", w[0], w[1])), String.valueOf(Mod.call(drops, "mobActivity", w[0], w[1])));
            Object d = Mod.call(drops, "find", act, book), dye = Mod.call(drops, "find", act, "Pearlescent Dye");
            c.check(w[0] + " shows " + w[2] + "'s odds with their Quality and expects none", d != null && !(Boolean) Mod.call(d, "tracked")
                    && ("1% per kill with " + w[3] + " Quality or more").equals(Mod.call(d, "chanceText")), String.valueOf(d));
            c.check(w[0] + " drops the Pearlescent Dye at 1 in " + w[4], dye != null && Math.abs((Double) Mod.call(dye, "chance") * (Integer) w[4] - 1) < 1e-9,
                    String.valueOf(dye));
            Object key = Mod.staticCall("luck.LuckDetector", "keyFor", drops, book);
            c.check("a " + w[2] + " drop line is given to the " + w[0], (act + "|" + book).equals(key), String.valueOf(key));
        }
        List<String> markup = new ArrayList<>();
        for (Object d : (List<?>) Mod.call(drops, "drops")) {
            if (String.valueOf(Mod.call(d, "chanceText")).contains("[[")) {
                markup.add(String.valueOf(d));
            }
        }
        c.check("no odds are shown with wiki markup in them", markup.isEmpty(), markup.toString());
        weights(c);

        JsonObject ench = resource("skyblock/missing-enchants.json");
        JsonObject types = ench.getAsJsonObject("types");
        List<String> gone = new ArrayList<>();
        for (var t : types.entrySet()) {
            for (String id : strings(t.getValue())) {
                if (Set.of("luck", "chance", "smelting_touch", "divine_gift", "frost_walker").contains(id)) {
                    gone.add(t.getKey() + ":" + id);
                }
            }
        }
        c.check("no enchant that left the game is called missing", gone.isEmpty(), gone.toString());
        List<String> lacks = new ArrayList<>();
        for (String[] w : new String[][] {{"BOW", "looting"}, {"AXE", "looting"}, {"AXE", "arcane"}, {"PICKAXE", "looting"}, {"DRILL", "looting"},
                {"SWORD", "butcher"}, {"FISHING_WEAPON", "butcher"}, {"GAUNTLET", "butcher"}, {"HELMET", "scuba"}, {"CHESTPLATE", "forest_pledge"},
                {"BOOTS", "stealth"}, {"VACUUM", "bug_blender"}}) {
            if (!types.has(w[0]) || !strings(types.get(w[0])).contains(w[1])) {
                lacks.add(w[0] + ":" + w[1]);
            }
        }
        c.check("the new enchants are known per item type", lacks.isEmpty(), "missing " + lacks);
        boolean lifeWithDrain = false;
        for (JsonElement p : ench.getAsJsonArray("pools")) {
            lifeWithDrain |= strings(p).containsAll(Set.of("life_steal", "syphon"));
        }
        c.check("Life Steal and Drain are no longer exclusive", !lifeWithDrain, ench.get("pools").toString());
        @SuppressWarnings("unchecked")
        Map<String, int[]> tops = (Map<String, int[]>) Mod.field("enchantcolors.EnchantColorsDefaults", "TIERS");
        c.check("Butcher tops out at VII and Smoldering at VI", tops.get("butcher")[1] == 7 && tops.get("smoldering")[1] == 6,
                tops.get("butcher")[1] + " " + tops.get("smoldering")[1]);
        c.check("Auto Anvil knows Butcher", Boolean.TRUE.equals(Mod.staticCall("autoanvil.AnvilBooks", "known", "butcher")), "unknown");

        JsonObject eggs = resource("egg_locations.json");
        c.check("egg spots for the two rebuilt islands and the Hub", eggs.has("GOLD_MINES") && eggs.getAsJsonArray("GOLD_MINES").size() == 15
                && eggs.has("DEEP_CAVERNS") && eggs.getAsJsonArray("DEEP_CAVERNS").size() == 15 && eggs.getAsJsonArray("HUB").size() == 18, eggs.keySet().toString());
        Object forge = Mod.staticCall("pathfinding.IslandDetector", "byDisplayName", "Golemforge");
        c.check("the Golemforge is the old Gold Mine's graph", "GOLD_MINES".equals(forge), String.valueOf(forge));
        Object golem = Mod.enumValue("abilitycooldown.ItemAbility", "GOLEM_SWORD"), tuba = Mod.enumValue("abilitycooldown.ItemAbility", "WEIRDER_TUBA");
        c.check("Golem Sword cools down for 60 s, Weirder Tuba for 20 s", (Integer) Mod.call(golem, "cooldownSeconds") == 60
                && (Integer) Mod.call(tuba, "cooldownSeconds") == 20, Mod.call(golem, "cooldownSeconds") + " " + Mod.call(tuba, "cooldownSeconds"));
        Object power = Mod.staticCall("accadvisor.AccessoryRanker", "mp", "SOME_ID", "VERY_SPECIAL");
        c.check("a Very Special accessory gives no power", ((Number) power).intValue() == 0, String.valueOf(power));
    }

    /** Both weights of one made-up profile, against numbers worked out apart from the mod with the two formulas' own published tables. */
    private static void weights(LogicCase c) throws Exception {
        Map<String, Double> skills = Map.of("mining", 130_000_000.0, "foraging", 60_000_000.0, "enchanting", 111_672_425.0, "farming", 20_000_000.0,
                "combat", 250_000_000.0, "fishing", 3_000_000.0, "alchemy", 55_172_425.0, "taming", 70_000_000.0);
        Map<String, Double> classes = Map.of("healer", 1_000_000.0, "mage", 600_000_000.0, "berserk", 20_000_000.0, "archer", 0.0, "tank", 123_456.0);
        Map<Integer, Double> normal = Map.of(0, 5.0, 1, 30.0, 4, 120.0, 5, 1500.0, 7, 2500.0), master = Map.of(1, 10.0, 3, 40.0, 5, 900.0, 6, 1400.0, 7, 19.0);
        Map<String, Double> slayers = Map.of("zombie", 2_500_000.0, "spider", 1_100_000.0, "wolf", 400_000.0, "enderman", 1_000_000.0, "blaze", 60_000.0);
        Constructor<?> input = Mod.cls("profileviewer.data.SkyblockWeight$Input").getDeclaredConstructors()[0];
        input.setAccessible(true);
        Object in = input.newInstance(skills, 900_000_000.0, classes, normal, master, slayers);
        for (Object[] w : new Object[][] {
                {"senither", 5560.6231241327705, 519.5243054001877, 1828.2163800279648, 317.77085838888206, 9762.200541283004, 1094.6614630668607},
                {"lily", 7649.517658934378, 234.67380910240956, 2399.6629728088365, 0.0, 14648.130961202492, 0.0}}) {
            Object result = Mod.staticCall("profileviewer.data.SkyblockWeight", (String) w[0], in);
            int at = 1;
            for (String group : List.of("skills", "slayers", "dungeons")) {
                Object g = Mod.call(result, group);
                double weight = (Double) Mod.call(g, "weight"), over = (Double) Mod.call(g, "overflow");
                double wantWeight = (Double) w[at++], wantOver = (Double) w[at++];
                c.check(w[0] + " weight: " + group, Math.abs(weight - wantWeight) < 1e-6 && Math.abs(over - wantOver) < 1e-6,
                        weight + " + " + over + ", expected " + wantWeight + " + " + wantOver);
            }
        }
    }

    // ---- 1223-logic-gamedata-names -----------------------------------------------------------------------------------

    private static Object item(String id, String name) throws Exception {
        Constructor<?> k = Mod.cls("itembrowser.SkyblockItemEntry").getDeclaredConstructors()[0];
        k.setAccessible(true);
        return k.newInstance(id, name, "STONE", null, null, null, "RARE", null, null, null, null, null, 0, List.of(), null, 0);
    }

    static void names(LogicCase c) throws Exception {
        String repo = "itembrowser.SkyblockItemRepository", overlay = "rngmeter.RngMeterOverlay";
        Map<?, ?> ids = (Map<?, ?>) Mod.field("rngmeter.RngItemNames", "BY_NAME");
        List<String> dead = new ArrayList<>();
        for (String[] k : new String[][] {{"Combo I", "ENCHANTMENT_ULTIMATE_COMBO_1"}, {"No Pain No Gain I", "ENCHANTMENT_ULTIMATE_NO_PAIN_NO_GAIN_1"},
                {"Last Stand I", "ENCHANTMENT_ULTIMATE_LAST_STAND_1"}, {"Bank II", "ENCHANTMENT_ULTIMATE_BANK_2"}, {"Wisdom I", "ENCHANTMENT_ULTIMATE_WISDOM_1"},
                {"Soul Eater I", "ENCHANTMENT_ULTIMATE_SOUL_EATER_1"}, {"One For All", "ENCHANTMENT_ULTIMATE_ONE_FOR_ALL_1"}, {"Spirit Bow", "ITEM_SPIRIT_BOW"},
                {"Ancient Rose", "GOLEM_POPPY"}, {"Vampire Fang", "PET_ITEM_VAMPIRE_FANG"}}) {
            if (!k[1].equals(ids.get(k[0]))) {
                dead.add(k[0] + "=" + ids.get(k[0]));
            }
        }
        c.check("the RNG Meter's own rewards carry ids Hypixel sells or lists", dead.isEmpty(), dead.toString());
        Object before = Mod.staticCall(repo, "getItems");
        List<Object> list = new ArrayList<>();
        String[][] known = {{"NATURE_SPIRIT", "§9Nature Spirit"}, {"POINTY_EYE", "Pointy Eye"}, {"ETHERWARP_MERGER", "Etherwarp Merger"},
                {"EXCEEDINGLY_RARE_ENDER_ARTIFACT_UPGRADER", "Exceedingly Rare Ender Artifact Upgrade"}, {"SINFUL_DICE", "Sinful Dice"},
                {"ARROW_BUNDLE_MAGMA", "Bundle of Magma Arrows"}, {"CHOCOLATE_CHIP", "Fang-tastic Chocolate Chip"}};
        for (String[] k : known) {
            list.add(item(k[0], k[1]));
        }
        list.add(item("BOOK_BUNDLE_A", "Enchanted Book Bundle"));
        list.add(item("BOOK_BUNDLE_B", "Enchanted Book Bundle"));
        try {
            Mod.staticCall(repo, "setItems", list);
            for (String[] k : known) {
                String plain = k[1].replace("§9", "");
                Object id = Mod.staticCall(overlay, "resolveId", plain);
                c.check("the RNG Meter prices '" + plain + "'", k[0].equals(id), String.valueOf(id));
            }
            Object dye = Mod.staticCall(overlay, "resolveId", "Necron Dye");
            c.check("a dye is priced by its color", "DYE_NECRON".equals(dye), String.valueOf(dye));
            Object two = Mod.staticCall(overlay, "resolveId", "Enchanted Book Bundle");
            c.check("a name two items share stays unknown", two == null, String.valueOf(two));
            Object none = Mod.staticCall(overlay, "resolveId", "No Such Thing");
            c.check("a name no item has stays unknown", none == null, String.valueOf(none));
            Object chest = Mod.staticCall("croesus.DungeonChestValuer", "priceLine", "Exceedingly Rare Ender Artifact Upgrade");
            c.check("a chest line finds the same id", String.valueOf(chest).contains("EXCEEDINGLY_RARE_ENDER_ARTIFACT_UPGRADER"), String.valueOf(chest));
            Object exp = Mod.staticCall("experiments.ExperimentsProfitTracker", "resolveId", "Fang-tastic Chocolate Chip");
            c.check("the Experiments tracker finds the same id", "CHOCOLATE_CHIP".equals(exp), String.valueOf(exp));
        } finally {
            Mod.staticCall(repo, "setItems", before);
        }
    }

    // ---- 1223-logic-gamedata-pricefeed -------------------------------------------------------------------------------

    /** Answers a URL by its ending; anything else is a 404. */
    private static final class FakeHttp extends HttpClient {
        final Map<String, String> bodies = new ConcurrentHashMap<>();

        @Override public Optional<CookieHandler> cookieHandler() { return Optional.empty(); }
        @Override public Optional<Duration> connectTimeout() { return Optional.empty(); }
        @Override public Redirect followRedirects() { return Redirect.NEVER; }
        @Override public Optional<ProxySelector> proxy() { return Optional.empty(); }
        @Override public SSLContext sslContext() { return null; }
        @Override public SSLParameters sslParameters() { return null; }
        @Override public Optional<Authenticator> authenticator() { return Optional.empty(); }
        @Override public Version version() { return Version.HTTP_1_1; }
        @Override public Optional<Executor> executor() { return Optional.empty(); }

        @Override
        @SuppressWarnings("unchecked")
        public <T> HttpResponse<T> send(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            String url = request.uri().toString();
            String body = bodies.entrySet().stream().filter(e -> url.endsWith(e.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
            return (HttpResponse<T>) new Answer(request, body);
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler) {
            return CompletableFuture.completedFuture(send(request, handler));
        }

        @Override
        public <T> CompletableFuture<HttpResponse<T>> sendAsync(HttpRequest request, HttpResponse.BodyHandler<T> handler,
                                                                HttpResponse.PushPromiseHandler<T> push) {
            return sendAsync(request, handler);
        }
    }

    private record Answer(HttpRequest request, String text) implements HttpResponse<String> {
        @Override public int statusCode() { return text == null ? 404 : 200; }
        @Override public Optional<HttpResponse<String>> previousResponse() { return Optional.empty(); }
        @Override public HttpHeaders headers() { return HttpHeaders.of(Map.of(), (a, b) -> true); }
        @Override public String body() { return text; }
        @Override public Optional<SSLSession> sslSession() { return Optional.empty(); }
        @Override public URI uri() { return request.uri(); }
        @Override public HttpClient.Version version() { return HttpClient.Version.HTTP_1_1; }
    }

    private static JsonObject bin(String id, long price) throws Exception {
        CompoundTag extra = new CompoundTag();
        extra.putString("id", id);
        CompoundTag tag = new CompoundTag();
        tag.put("ExtraAttributes", extra);
        CompoundTag stack = new CompoundTag();
        stack.putByte("Count", (byte) 1);
        stack.put("tag", tag);
        ListTag items = new ListTag();
        items.add(stack);
        CompoundTag root = new CompoundTag();
        root.put("i", items);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, out);
        JsonObject a = new JsonObject();
        a.addProperty("bin", true);
        a.addProperty("starting_bid", price);
        a.addProperty("item_bytes", Base64.getEncoder().encodeToString(out.toByteArray()));
        return a;
    }

    private static JsonObject page(Integer totalPages, JsonObject... auctions) {
        JsonObject p = new JsonObject();
        p.addProperty("success", true);
        if (totalPages != null) {
            p.addProperty("totalPages", totalPages);
        }
        JsonArray list = new JsonArray();
        for (JsonObject a : auctions) {
            list.add(a);
        }
        p.add("auctions", list);
        return p;
    }

    private static Object price(Object prices, String id) {
        return Mod.call(prices, "getPrice", id, false);
    }

    private static void refresh(Object prices) throws Exception {
        Mod.call(prices, "refreshAsync");
        for (int i = 0; i < 400 && (Boolean) Mod.call(prices, "isRefreshing"); i++) {
            Thread.sleep(25);
        }
    }

    static void priceFeed(LogicCase c) throws Exception {
        String offline = System.getProperty("killer560.net.offline");
        String repo = "itembrowser.SkyblockItemRepository";
        Object next = Mod.field(repo, "retryAtMs"), failed = Mod.field(repo, "failures"), fetched = Mod.field(repo, "lastFetchAtMs");
        Mod.setField(repo, "retryAtMs", System.currentTimeMillis() + 3_600_000L); // the list never asks Hypixel while the next lines let calls out
        Object items = Mod.staticCall(repo, "getItems");
        System.clearProperty("killer560.net.offline"); // the client below answers itself, nothing leaves the PC
        try {
            // Hypixel's item list knows all of these but the dye.
            Mod.staticCall(repo, "setItems", List.of(item("TK_FRONT", "Front"), item("TK_BACK", "Back"), item("TK_NO_ORDERS", "No Orders")));
            Constructor<?> k = Mod.cls(PRICES).getDeclaredConstructor();
            k.setAccessible(true);
            Object prices = k.newInstance();
            FakeHttp web = new FakeHttp();
            Mod.setField(prices, "http", web);
            web.bodies.put("/skyblock/bazaar", "{\"success\":true,\"products\":{"
                    + "\"TK_TRADED\":{\"quick_status\":{\"sellPrice\":90.4,\"buyPrice\":120.6}},"
                    + "\"TK_NO_ORDERS\":{\"quick_status\":{\"sellPrice\":0.0,\"buyPrice\":0.0}}}}");
            web.bodies.put("auctions?page=0", page(2, bin("TK_FRONT", 500), bin("DYE_TK_TEST", 7_000)).toString());
            web.bodies.put("auctions?page=1", page(2, bin("TK_BACK", 1_000_000), bin("TK_NO_ORDERS", 4_000)).toString());
            refresh(prices);
            c.check("a full scan prices both pages", Long.valueOf(500).equals(price(prices, "TK_FRONT")) && Long.valueOf(1_000_000).equals(price(prices, "TK_BACK")),
                    price(prices, "TK_FRONT") + " " + price(prices, "TK_BACK") + " " + Mod.call(prices, "getLastError"));
            c.check("an item no list names is priced too", Long.valueOf(7_000).equals(price(prices, "DYE_TK_TEST")), String.valueOf(price(prices, "DYE_TK_TEST")));
            c.check("a Bazaar product still has its Bazaar price", Long.valueOf(90).equals(price(prices, "TK_TRADED")), String.valueOf(price(prices, "TK_TRADED")));
            Constructor<?> meter = Mod.cls("rngmeter.RngItem").getDeclaredConstructors()[0];
            meter.setAccessible(true);
            Object star = meter.newInstance("F7", "Traded", "TK_TRADED", Mod.enumValue("rngmeter.RngSource", "AH"), 1_000, false);
            c.check("a meter reward that moved to the Bazaar has its Bazaar price", Long.valueOf(90).equals(Mod.call(prices, "getPrice", star)),
                    String.valueOf(Mod.call(prices, "getPrice", star)));
            c.check("a Bazaar product with no orders takes its lowest BIN, not 0", Long.valueOf(4_000).equals(price(prices, "TK_NO_ORDERS")),
                    String.valueOf(price(prices, "TK_NO_ORDERS")));

            JsonObject broken = new JsonObject();
            broken.addProperty("bin", true);
            broken.addProperty("item_bytes", bin("TK_FRONT", 1).get("item_bytes").getAsString());
            web.bodies.put("auctions?page=0", page(2, broken, bin("TK_FRONT", 600)).toString());
            refresh(prices);
            c.check("a listing without its price does not end the scan", Long.valueOf(600).equals(price(prices, "TK_FRONT"))
                    && Long.valueOf(1_000_000).equals(price(prices, "TK_BACK")), price(prices, "TK_FRONT") + " " + price(prices, "TK_BACK"));

            seed(prices, "TK_BACK", 1_000_000);
            web.bodies.put("auctions?page=0", page(null, bin("TK_FRONT", 9_999)).toString());
            refresh(prices);
            c.check("an answer without its page count is not taken for the whole house", Long.valueOf(1_000_000).equals(price(prices, "TK_BACK"))
                    && !Long.valueOf(9_999).equals(price(prices, "TK_FRONT")), price(prices, "TK_FRONT") + " " + price(prices, "TK_BACK"));
            c.check("and it is reported", Mod.call(prices, "getLastError") != null, "no error");

            seed(prices, "TK_BACK", 1_000_000);
            web.bodies.put("auctions?page=0", page(2, bin("TK_FRONT", 700)).toString());
            web.bodies.put("auctions?page=1", "{\"success\":false,\"cause\":\"changed\"}");
            refresh(prices);
            c.check("a page without listings counts as failed: the old prices stay", Long.valueOf(1_000_000).equals(price(prices, "TK_BACK")),
                    String.valueOf(price(prices, "TK_BACK")));

            web.bodies.clear();
            refresh(prices);
            c.check("no answer at all keeps every price", Long.valueOf(1_000_000).equals(price(prices, "TK_BACK"))
                    && Long.valueOf(90).equals(price(prices, "TK_TRADED")), price(prices, "TK_BACK") + " " + price(prices, "TK_TRADED"));

            // This is the client thread, and it waits here: only the feed's own thread can have read the list (4 MB on a player's disk).
            System.setProperty("killer560.net.offline", "true");
            Mod.setField(repo, "triedCache", false);
            refresh(prices);
            c.check("the price feed reads the item list before a menu asks for it", (Boolean) Mod.field(repo, "triedCache"), "not read");
            Mod.setField(repo, "lastFetchAtMs", 0L);
            Mod.setField(repo, "retryAtMs", 0L);
            refresh(prices);
            // The fetch ends on its own thread and only then sets the next time it may start.
            for (int i = 0; i < 200 && (Long) Mod.field(repo, "retryAtMs") == 0; i++) {
                Thread.sleep(25);
            }
            c.check("and has a list over 12 hours old fetched again", (Long) Mod.field(repo, "retryAtMs") > 0, "Hypixel was not asked");
        } finally {
            Mod.staticCall(repo, "setItems", items);
            Mod.setField(repo, "retryAtMs", next);
            Mod.setField(repo, "failures", failed);
            Mod.setField(repo, "lastFetchAtMs", fetched);
            if (offline == null) {
                System.clearProperty("killer560.net.offline");
            } else {
                System.setProperty("killer560.net.offline", offline);
            }
        }
    }

    /** Puts one auction price in as if an earlier scan had found it. */
    @SuppressWarnings("unchecked")
    private static void seed(Object prices, String id, long price) {
        ((Map<String, Long>) Mod.field(prices, "ahLowestBin")).put(id, price);
    }

    // ---- 1223-logic-gamedata-parsers ---------------------------------------------------------------------------------

    /** Calls the static method that takes an answer body: {@code name}, or the lambda inside {@code owner} an older jar has. */
    private static Object feed(Class<?> cls, String name, String owner, Class<?> returns, JsonObject body) throws Exception {
        for (Method m : cls.getDeclaredMethods()) {
            if (Modifier.isStatic(m.getModifiers()) && m.getParameterCount() == 1 && m.getParameterTypes()[0] == JsonObject.class
                    && (returns == null || m.getReturnType() == returns)
                    && (m.getName().equals(name) || m.getName().startsWith("lambda$" + owner + "$"))) {
                m.setAccessible(true);
                return m.invoke(null, body);
            }
        }
        throw new AssertionError("no " + name + " or lambda$" + owner + " in " + cls.getName());
    }

    private static JsonObject skillsBody(Map<String, ?> from, String without, String empty) {
        JsonObject in = new JsonObject();
        for (Map.Entry<String, ?> e : from.entrySet()) {
            if (e.getKey().equals(without)) {
                continue;
            }
            JsonObject s = new JsonObject();
            s.addProperty("name", e.getKey());
            s.addProperty("maxLevel", (Integer) Mod.call(e.getValue(), "maxLevel"));
            JsonArray levels = new JsonArray();
            for (long xp : e.getKey().equals(empty) ? new long[0] : (long[]) Mod.call(e.getValue(), "totalXp")) {
                JsonObject l = new JsonObject();
                l.addProperty("totalExpRequired", xp + 1);
                levels.add(l);
            }
            s.add("levels", levels);
            in.add(e.getKey(), s);
        }
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.add("skills", in);
        return body;
    }

    private static long farming10() {
        return ((long[]) Mod.call(Mod.staticCall("profileviewer.data.LevelTables", "skill", "FARMING"), "totalXp"))[9];
    }

    /** Off the client thread: the room database part waits for the network. */
    @SuppressWarnings("unchecked")
    static void parsers(LogicCase c) throws Exception {
        // Hypixel's live skill table over the bundled one
        String lt = "profileviewer.data.LevelTables";
        Mod.staticCall(lt, "skill", "FARMING"); // loads the bundled table
        Object kept = Mod.field(lt, "skills");
        long ten = farming10();
        try {
            for (String[] bad : new String[][] {{"HUNTING", ""}, {"", "MINING"}}) {
                feed(Mod.cls(lt), "applyLiveSkills", "requestLiveSkills", null, skillsBody((Map<String, ?>) kept, bad[0], bad[1]));
                c.check("a live skill table " + (bad[0].isEmpty() ? "with no levels for " + bad[1] : "without " + bad[0]) + " is not taken",
                        farming10() == ten, farming10() + " vs " + ten);
                Mod.setField(lt, "skills", kept);
            }
            feed(Mod.cls(lt), "applyLiveSkills", "requestLiveSkills", null, skillsBody((Map<String, ?>) kept, "", ""));
            c.check("a whole live skill table still is", farming10() == ten + 1, farming10() + " vs " + ten);
        } finally {
            Mod.setField(lt, "skills", kept);
        }

        // Collections: a tier without its amount
        String et = "profileviewer.data.ExtraTables";
        JsonObject body = resource("collectiontracker/collections.json");
        int whole = 0;
        for (Object cat : (List<?>) Mod.staticCall(et, "parseCollections", body)) {
            whole += ((List<?>) Mod.call(cat, "items")).size();
        }
        int listed = 0;
        for (var cat : body.getAsJsonObject("collections").entrySet()) {
            listed += cat.getValue().getAsJsonObject().getAsJsonObject("items").size();
        }
        c.check("every bundled collection is read", whole == listed && whole > 80, whole + " of " + listed);
        JsonObject wheat = body.getAsJsonObject("collections").getAsJsonObject("FARMING").getAsJsonObject("items").getAsJsonObject("WHEAT");
        wheat.getAsJsonArray("tiers").get(3).getAsJsonObject().remove("amountRequired");
        long low = Long.MAX_VALUE;
        for (Object cat : (List<?>) Mod.staticCall(et, "parseCollections", body)) {
            for (Object it : (List<?>) Mod.call(cat, "items")) {
                for (long t : (long[]) Mod.call(it, "tiers")) {
                    low = Math.min(low, t);
                }
            }
        }
        c.check("a collection tier without its amount is not shown as reached", low > 0, "lowest tier amount " + low);
        JsonObject noMuseum = JsonParser.parseString("{\"items\":{},\"max_values\":{}}").getAsJsonObject();
        Object museum = feed(Mod.cls(et), "parseMuseum", "static", Mod.cls("profileviewer.data.ExtraTables$MuseumTables"), noMuseum);
        c.check("an empty museum table counts as a failed one", museum == null, String.valueOf(museum));

        // The accessory upgrade table
        String cat = "accadvisor.AccessoryCatalog";
        Object fam = Mod.field(cat, "familyOf"), skip = Mod.field(cat, "ignored"), loaded = Mod.field(cat, "familiesLoaded");
        try {
            Mod.setField(cat, "familiesLoaded", false);
            feed(Mod.cls(cat), "applyFamilies", "loadFamilies", null, JsonParser.parseString("{\"talisman_upgrades\":{}}").getAsJsonObject());
            c.check("an empty accessory upgrade table is asked for again", Boolean.FALSE.equals(Mod.field(cat, "familiesLoaded")), "taken as loaded");
        } finally {
            Mod.setField(cat, "familyOf", fam);
            Mod.setField(cat, "ignored", skip);
            Mod.setField(cat, "familiesLoaded", loaded);
        }

        // One item file that did not arrive
        String neu = "itembrowser.NeuItemData", id = "KM_TESTKIT_NO_SUCH_ITEM";
        CompletableFuture<?> first = (CompletableFuture<?>) Mod.staticCall(neu, "future", id);
        Object got = first.get(60, TimeUnit.SECONDS);
        c.check("the test item has no data", got == null, String.valueOf(got));
        c.check("it is not asked for again at once", Mod.staticCall(neu, "future", id) == first, "a new request");
        boolean again = false;
        try {
            Map<String, Long> at = (Map<String, Long>) Mod.field(neu, "EMPTY_AT");
            at.computeIfPresent(id, (k, v) -> v - 10 * 60_000L);
            again = Mod.staticCall(neu, "future", id) != first;
        } catch (AssertionError older) {
            // no memory of when it failed: never asked again
        }
        c.check("a failed item is asked for again after a while", again, "kept as empty all session");
        ((Map<String, ?>) Mod.field(neu, "CACHE")).remove(id);

        election(c);
        rooms(c);
    }

    /** The saved mayor of a term that has ended is not shown while the election cannot be read. */
    private static void election(LogicCase c) throws Exception {
        String sb = "scoreboard.ScoreboardExtraData";
        Path file = (Path) Mod.field(sb, "DATA_PATH");
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        Object mayor = Mod.field(sb, "mayor"), minister = Mod.field(sb, "minister"), json = Mod.field(sb, "electionJson"),
                at = Mod.field(sb, "electionFetchedAtMs"), loaded = Mod.field(sb, "loaded");
        try {
            List<String> shown = new ArrayList<>();
            for (long hours : new long[] {0, 125}) { // a SkyBlock year is 124 hours
                JsonObject data = new JsonObject();
                data.addProperty("electionJson", "{\"success\":true,\"mayor\":{\"name\":\"Testkit\",\"perks\":[]}}");
                data.addProperty("electionFetchedAtMs", System.currentTimeMillis() - hours * 3_600_000L);
                Files.createDirectories(file.getParent());
                Files.writeString(file, data.toString(), StandardCharsets.UTF_8);
                Mod.setField(sb, "mayor", null);
                Mod.setField(sb, "loaded", false);
                Mod.staticCall(sb, "load");
                Object now = Mod.staticCall(sb, "mayor");
                shown.add(now == null ? "none" : String.valueOf(Mod.call(now, "name")));
            }
            c.check("this term's saved mayor is used, last term's is not", shown.equals(List.of("Testkit", "none")), shown.toString());
        } finally {
            if (was == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, was);
                Mod.setField(sb, "loaded", false);
                Mod.staticCall(sb, "load");
            }
            Mod.setField(sb, "mayor", mayor);
            Mod.setField(sb, "minister", minister);
            Mod.setField(sb, "electionJson", json);
            Mod.setField(sb, "electionFetchedAtMs", at);
            Mod.setField(sb, "loaded", loaded);
        }
    }

    private static void restore(Path file, byte[] was) throws Exception {
        if (was == null) {
            Files.deleteIfExists(file);
        } else {
            Files.write(file, was);
        }
    }

    /** The room data's site as a server here: only a whole archive with a readable list replaces the rooms already on disk. */
    private static void rooms(LogicCase c) throws Exception {
        String db = "roomdatabase.RoomDatabase", property = "killer560.net.noamm", wasSite = System.getProperty(property);
        List<String> asked = Collections.synchronizedList(new ArrayList<>());
        byte[][] answer = {null};
        HttpServer site = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        site.createContext("/", x -> {
            String path = x.getRequestURI().getPath();
            asked.add(path);
            byte[] body = path.endsWith("/version") ? "testkit-new\n".getBytes(StandardCharsets.UTF_8) : answer[0];
            x.sendResponseHeaders(body == null ? 503 : 200, body == null || body.length == 0 ? -1 : body.length);
            if (body != null && body.length > 0) {
                x.getResponseBody().write(body);
            }
            x.close();
        });
        site.start();
        System.setProperty(property, "http://127.0.0.1:" + site.getAddress().getPort());
        Path dir = (Path) Mod.staticCall(db, "dataDir");
        Path version = dir.resolve("version.txt"), rooms = dir.resolve("rooms-modern.json");
        byte[] wasVersion = Files.exists(version) ? Files.readAllBytes(version) : null, wasRooms = Files.exists(rooms) ? Files.readAllBytes(rooms) : null;
        Object cores = Mod.field(db, "byCoreHash"), names = Mod.field(db, "byName");
        try {
            String old = "[{\"name\":\"Testkit Room\",\"cores\":[560]}]";
            StringBuilder list = new StringBuilder("[{\"name\":\"Testkit New Room\",\"cores\":[561]}");
            for (int i = 1; i <= 300; i++) {
                list.append(",{\"name\":\"Testkit ").append(Integer.toHexString(i * 7919)).append("\",\"cores\":[").append(i * 104729).append("]}");
            }
            byte[] whole = archive("rooms-modern.json", list + "]");
            Map<String, byte[]> bad = new LinkedHashMap<>();
            bad.put("an error", null);
            bad.put("an empty file", new byte[0]);
            bad.put("a web page", "<html>Just a moment...</html>".getBytes(StandardCharsets.UTF_8));
            bad.put("a cut-off archive", Arrays.copyOf(whole, whole.length / 2));
            bad.put("an archive without the room list", archive("rooms-next.json", list + "]"));
            bad.put("a room list that is no JSON", archive("rooms-modern.json", list.toString()));
            bad.put("a room list with other field names", archive("rooms-modern.json", "[{\"id\":\"Testkit New Room\",\"hashes\":[561]}]"));
            Files.createDirectories(dir);
            for (Map.Entry<String, byte[]> e : bad.entrySet()) {
                answer[0] = e.getValue();
                Set<?> now = roomsAfter(db, asked, version, "testkit-old", rooms, old);
                c.check("a room download answered with " + e.getKey() + " keeps the rooms already here",
                        asked.equals(List.of("/na/data/version", "/na/data/download")) && now.equals(Set.of("Testkit Room"))
                                && old.equals(Files.readString(rooms)) && "testkit-old".equals(Files.readString(version)),
                        "asked " + asked + ", rooms " + few(now) + ", on disk " + Files.size(rooms) + " bytes as " + Files.readString(version));
            }
            answer[0] = whole;
            Set<?> now = roomsAfter(db, asked, version, "testkit-old", rooms, old);
            c.check("a whole new room list is used and saved", asked.size() == 2 && now.size() == 301 && now.contains("Testkit New Room")
                    && (list + "]").equals(Files.readString(rooms)) && "testkit-new".equals(Files.readString(version)), "asked " + asked + ", rooms " + few(now));
            now = roomsAfter(db, asked, version, "testkit-new", rooms, old);
            c.check("the newest room list is not downloaded again", asked.equals(List.of("/na/data/version")) && now.equals(Set.of("Testkit Room")),
                    "asked " + asked + ", rooms " + few(now));
            now = roomsAfter(db, asked, version, "testkit-new", rooms, list.toString());
            c.check("a damaged room list on disk is downloaded again", asked.size() == 2 && now.size() == 301, "asked " + asked + ", rooms " + few(now));
        } finally {
            if (wasSite == null) {
                System.clearProperty(property);
            } else {
                System.setProperty(property, wasSite);
            }
            site.stop(0);
            restore(version, wasVersion);
            restore(rooms, wasRooms);
            Mod.setField(db, "byCoreHash", cores);
            Mod.setField(db, "byName", names);
        }
    }

    /** One load with these files on disk: the names of the rooms in use after it (none = nothing loaded). */
    private static Set<?> roomsAfter(String db, List<String> asked, Path version, String hash, Path rooms, String list) throws Exception {
        asked.clear();
        Files.writeString(version, hash, StandardCharsets.UTF_8);
        Files.writeString(rooms, list, StandardCharsets.UTF_8);
        Mod.setField(db, "byCoreHash", null);
        Mod.setField(db, "byName", null);
        Mod.staticCall(db, "loadBlocking");
        Map<?, ?> now = (Map<?, ?>) Mod.field(db, "byName");
        return now == null ? Set.of() : now.keySet();
    }

    private static String few(Set<?> rooms) {
        return rooms.size() + (rooms.size() < 4 ? " " + rooms : "");
    }

    /** A download like the real one: a folder of data files, the room list somewhere in the middle. */
    private static byte[] archive(String file, String text) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (String[] e : new String[][] {{"", ""}, {"enchants.json", "{}"}, {file, text}, {"runSplits.json", "{}"}}) {
                zip.putNextEntry(new ZipEntry("Testkit-data/" + e[0]));
                zip.write(e[1].getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
