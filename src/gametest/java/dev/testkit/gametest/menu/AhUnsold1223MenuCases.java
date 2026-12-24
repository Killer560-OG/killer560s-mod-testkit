package dev.testkit.gametest.menu;

import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.AbstractWidget;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * flipsettings-1223: the AH Flipper's Max Unsold Copies Per Item. In his log of 12-15 seven Lantern Helmets listed in one
 * scan were all bought, 1.5 to 3 s apart, and six of them never sold.
 * <ul>
 *   <li>1223-menu-ah-flipper-max-unsold: the real macro on a fake /viewauction. No Limit (the default) buys all three
 *       copies of a scan. A limit of 2 buys two of four; after a restart (the counts dropped, the file read again) it buys
 *       no third, while another item is still bought. A sale line frees one place and its collected line not a second one;
 *       a collected line alone (sold while he was away) frees one; an expired or canceled auction frees none; a copy
 *       bought by hand off the flip's chat line counts.</li>
 *   <li>1223-menu-ah-flipper-unsold-rows: the slider (1 to 10, then No Limit) saved and read back, the hovers, Forget
 *       Unsold Copies, and the file: another game's copy counts and stays, one older than 30 days goes.</li>
 *   <li>1223-menu-ah-flipper-hold-clock (flipfollow-1223): Hold Time Scoring's clock on a bought flip ends when it sold
 *       while he was away (the collected line alone, the first thing a new game hears) and when he sold it reforged; the
 *       collected line of a sale already counted leaves the next copy's clock running.</li>
 * </ul>
 */
final class AhUnsold1223MenuCases {

    private static final String CFG = "ahflip.AhFlipConfig";
    private static final String MACRO = "ahflip.AhFlipMacro";
    private static final String UNSOLD = "ahflip.AhUnsold";
    private static final String SPEED = "fliphub.FlipSpeed";
    private static final String TAB = "gui.tab.AhFlipperTab";
    private static final String LIMIT_ROW = "Max Unsold Copies Per Item";
    private static final String FORGET_ROW = "Forget Unsold Copies";
    /** Long enough for the macro to buy the next copy, checked against the gap between two buys without a limit. */
    private static final long IDLE_MS = 5_000;

    private AhUnsold1223MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-ah-flipper-max-unsold", AhUnsold1223MenuCases::limit);
        MenuSuite.test(s, "1223-menu-ah-flipper-unsold-rows", AhUnsold1223MenuCases::rows);
        MenuSuite.test(s, "1223-menu-ah-flipper-hold-clock", AhUnsold1223MenuCases::holdClock);
    }

    private record Item(String key, String name, long price, JsonObject auction) {
    }

    private interface Body {
        void run(MenuKit.Cfg cfg, Item a, Item b) throws Exception;
    }

    /** {@code body} with the AH Flipper on, without a limit, on a market of two items; all of it is put back after. */
    private static void flipping(Session c, Body body) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        MenuKit.reset(c);
        boolean gate = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            LogTap.install();
            c.ctx().runOnClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
            });
            List<Item> two = items(c);
            cfg.set(CFG, "MinListings", 1).set(CFG, "MinSellPrice", 0L).set(CFG, "MinProfit", 0L)
                    .set(CFG, "MinProfitPercent", 2).set(CFG, "MaxBuyPrice", 0L).set(CFG, "MacroMaxBuys", 0)
                    .set(CFG, "AutoRelist", false).set(CFG, "AdvisorEnabled", false).set(CFG, "MaxUnsold", 0)
                    .set(CFG, "FlipperEnabled", true);
            forget(c);
            body.run(cfg, two.get(0), two.get(1));
        } finally {
            c.ctx().runOnClient(mc -> {
                if ((Boolean) Mod.staticCall(MACRO, "isRunning")) {
                    Mod.staticCall(MACRO, "toggle");
                }
                Mod.staticCall(UNSOLD, "forget");
                Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
                Mod.staticCall("ahflip.AhFlipper", "resetForTest");
                Mod.staticCall("ahflip.AhRelistMacro", "resetForTest");
                Mod.staticCall("ahflip.AhPriceCopier", "resetForTest");
                if (McCompat.screen(mc) != null) {
                    McCompat.setScreen(mc, null);
                }
            });
            c.hx().call("menu.onCommand", Hx.args("name", "viewauction", "menu", JsonNull.INSTANCE));
            MenuKit.reset(c);
        }
    }

    // ---- the limit --------------------------------------------------------------------------------------------------

    static void limit(Session c) throws Exception {
        flipping(c, (cfg, a, b) -> {
            // 1. No Limit: the whole scan is bought, and counted although the limit is off.
            onSale(c, a);
            restartMacro(c);
            List<String> free = scan(c, a, 3);
            long gap = awaitBuys(c, 3);
            c.check(opened(c, free) == 3, "No Limit opened " + opened(c, free) + " of the 3 copies: " + c.commands());
            c.check(copies(c, a, false) == 3, "No Limit: the file holds " + file(c));
            c.check(gap < IDLE_MS, "premise: the macro takes " + gap + " ms from one buy to the next, the case waits "
                    + IDLE_MS + " ms for one that must not come");

            // 2. A limit of 2, four copies in one scan.
            forget(c);
            c.check(copies(c, a, false) == 0, "Forget left " + file(c));
            cfg.set(CFG, "MaxUnsold", 2);
            restartMacro(c);
            long mark = LogTap.mark();
            List<String> four = scan(c, a, 4);
            awaitBuys(c, 2);
            Flip1101MenuCases.sleepTicks(c, IDLE_MS);
            c.check(buys(c) == 2 && opened(c, four) == 2, "limit 2, four copies in a scan: " + buys(c) + " bought, "
                    + opened(c, four) + " opened; " + file(c));
            c.check(skipped(mark, a, 2), "no line in the log says why " + a.name() + " was passed over");

            // 3. A restart: nothing in memory, the file is read again.
            restartGame(c);
            restartMacro(c);
            mark = LogTap.mark();
            List<String> third = scan(c, a, 1);
            Flip1101MenuCases.sleepTicks(c, IDLE_MS);
            c.check(opened(c, third) == 0 && buys(c) == 0, "after a restart a third copy was bought: " + file(c));
            c.check(skipped(mark, a, 2), "after a restart " + a.name() + " was not passed over for its 2 unsold copies");

            // 4. Another item is still bought.
            onSale(c, b);
            List<String> other = scan(c, b, 1);
            awaitBuys(c, 1);
            c.check(opened(c, other) == 1, b.name() + " was not opened: " + c.commands());
            c.check(copies(c, b, false) == 1 && copies(c, a, false) == 2, "after buying " + b.name() + ": " + file(c));

            // 5. One sells while he is online: one place, not two once its coins are collected.
            onSale(c, a);
            sold(c, a.name());
            c.check(copies(c, a, false) == 1, "after the sale line: " + file(c));
            List<String> freed = scan(c, a, 2);
            awaitBuys(c, 2);
            Flip1101MenuCases.sleepTicks(c, IDLE_MS);
            c.check(opened(c, freed) == 1, "one sold, two listed: " + opened(c, freed) + " opened; " + file(c));
            collected(c, "Groovy " + a.name(), "[MVP§c++§6] Theresa_owo");
            c.check(copies(c, a, false) == 2 && copies(c, a, true) == 0,
                    "the collected line of a sale already counted: " + file(c));
            List<String> again = scan(c, a, 1);
            Flip1101MenuCases.sleepTicks(c, IDLE_MS);
            c.check(opened(c, again) == 0, "bought over the limit after collecting: " + file(c));

            // 6. One sold while he was away: the collected line is all he sees. Then two lines that sell nothing.
            collected(c, a.name(), "Beans0123");
            c.check(copies(c, a, false) == 1, "after a collected line alone: " + file(c));
            c.hx().chat("§eYou claimed §f" + a.name() + " §eback from your expired auction!");
            c.hx().chat("§eYou canceled your auction for §f" + a.name() + "§e!");
            c.ctx().waitTicks(5);
            c.check(copies(c, a, false) == 1, "an expired and a canceled auction changed the count: " + file(c));

            // 7. The copy step 5 passed over, bought by hand off its chat line.
            c.hx().chat("§eYou purchased §f" + a.name() + " §efor §6" + coins(a.price()) + " coins§e!");
            c.ctx().waitTicks(5);
            c.check(copies(c, a, false) == 2, "after a flip bought by hand: " + file(c));
            c.note("No Limit bought 3 of 3 (longest gap " + gap + " ms); limit 2 bought 2 of 4 " + a.name()
                    + ", none after a restart, " + b.name() + " still bought, one more after a sale; the file at the end: "
                    + file(c));
        });
    }

    // ---- how long a flip was held -----------------------------------------------------------------------------------

    static void holdClock(Session c) throws Exception {
        flipping(c, (cfg, a, b) -> {
            onSale(c, a);
            restartMacro(c);

            // 1. Bought, the game closed, sold while he was away: its collected line is the first thing the next game hears.
            scan(c, a, 1);
            awaitBuys(c, 1);
            JsonObject bought = hold(c, "ah", a.key());
            long held = num(bought, "n");
            c.check(num(bought, "start") > 0, "premise: no clock runs after the buy: " + bought);
            restartGame(c);
            collected(c, a.name(), "Beans0123");
            JsonObject away = hold(c, "ah", a.key());
            c.check(num(away, "start") == 0 && num(away, "n") == held + 1,
                    "sold while he was away and collected, yet its clock runs on: " + away);

            // 2. He reforged the next one: its sale line has one more word than the flip he bought.
            scan(c, a, 1);
            awaitBuys(c, 2);
            JsonObject second = hold(c, "ah", a.key());
            c.check(num(second, "start") > 0, "premise: no clock runs after the second buy: " + second);
            sold(c, "Groovy " + a.name());
            JsonObject reforged = hold(c, "ah", a.key());
            c.check(num(reforged, "start") == 0 && num(reforged, "n") == held + 2, "sold reforged, yet its clock runs on: " + reforged);

            // 3. A third is bought before those coins are collected: their line is not its sale.
            scan(c, a, 1);
            awaitBuys(c, 3);
            JsonObject third = hold(c, "ah", a.key());
            collected(c, "Groovy " + a.name(), "Theresa_owo");
            JsonObject still = hold(c, "ah", a.key());
            c.check(num(third, "start") > 0 && num(still, "start") == num(third, "start") && num(still, "n") == held + 2,
                    "the collected line of a sale already counted ended the next copy's clock: " + third + ", then " + still);
            collected(c, a.name(), "Beans0123");
            JsonObject last = hold(c, "ah", a.key());
            c.check(num(last, "start") == 0 && num(last, "n") == held + 3, "the third one sold while he was away: " + last);
            c.note(a.name() + ": " + away + " after a sale while away, " + reforged + " after a reforged one, " + last + " at the end");
        });
    }

    /** An item's entry in the shared hold history ("ah" or "bz"), once every line so far has got there; empty without one. */
    static JsonObject hold(Session c, String side, String key) throws Exception {
        for (int i = 0; i < 3; i++) { // the copies on the writer, the clock on the client thread, the save on the writer
            drain();
            c.ctx().waitTicks(2);
        }
        Path p = path(c, "FLIP_SPEED");
        JsonObject items = Files.exists(p) ? JsonParser.parseString(Files.readString(p)).getAsJsonObject().getAsJsonObject(side) : null;
        return items == null || !items.has(key) ? new JsonObject() : items.getAsJsonObject(key);
    }

    /** "n": the holds counted; "start": when the running clock began, 0 without one. */
    static long num(JsonObject hold, String key) {
        return hold.has(key) ? hold.get(key).getAsLong() : 0;
    }

    /** Two items of the fixture market, each at half its lowest BIN; neither name holds the other. */
    private static List<Item> items(Session c) {
        c.check(Flip1101MenuCases.seedMarket(c, 1, false) != null, "no item with a BIN in the fixture");
        List<Object[]> markets = c.onClient(mc -> {
            List<Object[]> out = new ArrayList<>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) Mod.field("ahflip.AhMarketIndex", "markets")).entrySet()) {
                out.add(new Object[]{e.getKey(), ((Number) Mod.call(e.getValue(), "lowest")).longValue(),
                        Mod.call(e.getValue(), "lowestUuid").toString().replace("-", "")});
            }
            return out;
        });
        List<Item> out = new ArrayList<>();
        for (Object[] m : markets) {
            String key = (String) m[0];
            long lowest = (Long) m[1];
            JsonObject auction = key.startsWith("PET_") || lowest < 1_000 ? null : Flip1101MenuCases.fixtureAuction((String) m[2]);
            if (auction == null) {
                continue;
            }
            String name = auction.get("item_name").getAsString().replaceAll("§.", "");
            if (out.isEmpty() || !loose(name).contains(loose(out.get(0).name())) && !loose(out.get(0).name()).contains(loose(name))) {
                out.add(new Item(key, name, Math.max(1, lowest / 2), auction));
            }
            if (out.size() == 2) {
                return out;
            }
        }
        throw new AssertionError("no two different items with a BIN in the fixture: " + out);
    }

    private static String loose(String s) {
        return s.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** /viewauction opens {@code it}'s BIN Auction View; Confirm says Hypixel's purchase line and closes. */
    private static void onSale(Session c, Item it) {
        JsonObject confirm = FlipCroesusCases.menu("Confirm Purchase", 3, Map.of(
                11, FlipCroesusCases.item("minecraft:green_terracotta", "§aConfirm Purchase"),
                13, FlipCroesusCases.item("minecraft:paper", "§eBUYING ITEM:"),
                15, FlipCroesusCases.item("minecraft:red_terracotta", "§cCancel")),
                Map.of(11, FlipCroesusCases.closeWith("You purchased " + it.name() + " for " + coins(it.price()) + " coins!")));
        JsonObject view = FlipCroesusCases.menu("BIN Auction View", 6, Map.of(
                13, FlipCroesusCases.item("minecraft:paper", "§f" + it.name()),
                31, FlipCroesusCases.item("minecraft:gold_nugget", "§6Buy Item Right Now",
                        "§7Price: §6" + coins(it.price()) + " coins"),
                49, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")),
                Map.of(31, FlipCroesusCases.open(confirm)));
        c.hx().call("menu.onCommand", Hx.args("name", "viewauction", "menu", view));
    }

    private static String coins(long n) {
        return String.format(java.util.Locale.US, "%,d", n);
    }

    /** One scan of page 0 that lists {@code n} new auctions of {@code it}; returns their ids. */
    private static List<String> scan(Session c, Item it, int n) {
        JsonObject[] listed = new JsonObject[n];
        List<String> ids = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ids.add(UUID.randomUUID().toString().replace("-", ""));
            listed[i] = it.auction().deepCopy();
            listed[i].addProperty("uuid", ids.get(i));
            listed[i].addProperty("auctioneer", UUID.randomUUID().toString().replace("-", ""));
            listed[i].addProperty("starting_bid", it.price());
        }
        String body = Flip1101MenuCases.page(listed);
        int found = c.onClient(mc -> (Integer) Mod.staticCall("ahflip.AhFlipper", "judgePageForTest", body, 0L));
        c.check(found == n, "premise: " + found + " of the " + n + " " + it.name() + " listed are flips");
        return ids;
    }

    private static long opened(Session c, List<String> ids) {
        List<String> sent = c.commands();
        return ids.stream().filter(id -> sent.contains("viewauction " + id)).count();
    }

    private static int buysNow() {
        return Integer.parseInt(String.valueOf(Mod.staticCall(MACRO, "statusForTest")).split("\\|", -1)[0]);
    }

    private static int buys(Session c) {
        return c.onClient(mc -> buysNow());
    }

    /** Waits for the {@code n}th buy since Start; returns the longest time between two of them in ms. */
    private static long awaitBuys(Session c, int n) {
        long[] s = {0, 0, 0}; // buys seen, when the last came, the longest gap
        c.waitUntil("the macro's buy number " + n, mc -> {
            int now = buysNow();
            long t = System.currentTimeMillis();
            if (now > s[0]) {
                s[2] = s[0] == 0 ? 0 : Math.max(s[2], t - s[1]);
                s[0] = now;
                s[1] = t;
            }
            return now >= n;
        }, 400 * n);
        return s[2];
    }

    /** Stop (when it runs) and Start: the session's buys begin at 0 again. */
    private static void restartMacro(Session c) {
        c.ctx().runOnClient(mc -> {
            Mod.staticCall("ahflip.AhFlipper", "resetForTest");
            if ((Boolean) Mod.staticCall(MACRO, "isRunning")) {
                Mod.staticCall(MACRO, "toggle");
            }
            Mod.staticCall(MACRO, "toggle");
        });
        c.check(c.onClient(mc -> (Boolean) Mod.staticCall(MACRO, "isRunning")), "Start did not start the macro");
    }

    /** What a new game starts with: no counts, nothing asked for, no buy on its way to the file, no hold history read. */
    private static void restartGame(Session c) {
        drain();
        c.ctx().runOnClient(mc -> {
            Mod.setField(UNSOLD, "counts", null);
            Mod.setField(UNSOLD, "asked", false);
            ((Map<?, ?>) Mod.field(UNSOLD, "LANDING")).clear();
            holdsUnread();
        });
    }

    /** The hold history as a new game has it: not read yet. On the client thread, with nothing left to write. */
    static void holdsUnread() {
        for (Object side : (Object[]) Mod.field(SPEED, "HISTORY")) {
            ((Map<?, ?>) side).clear();
        }
        Mod.setField(SPEED, "loaded", false);
        Mod.setField(SPEED, "loading", false);
    }

    /** One of his auctions sold while he is online. */
    private static void sold(Session c, String name) {
        c.hx().chat("§6[Auction] §6Theresa_owo §ebought §f" + name + " §efor §61,234,567 coins §lCLICK");
        c.ctx().waitTicks(5);
    }

    private static void collected(Session c, String name, String buyer) {
        c.hx().chat("§eYou collected §61,234,567 coins §efrom selling §f" + name + " §eto §6" + buyer + " §ein an auction!");
        c.ctx().waitTicks(5);
    }

    private static boolean skipped(long mark, Item it, int held) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains("Skipped " + it.name() + ": " + held + " unsold"));
    }

    private static void drain() {
        Mod.staticCall("shared.SharedWriter", "drain", 10_000L);
    }

    private static void forget(Session c) {
        c.ctx().runOnClient(mc -> Mod.staticCall(UNSOLD, "forget"));
        drain();
    }

    private static Path path(Session c) {
        return path(c, "AH_UNSOLD");
    }

    private static Path path(Session c, String record) {
        Object kind = Mod.field("shared.RecordCatalog", record);
        return c.onClient(mc -> (Path) Mod.staticCall("shared.SharedRecords", "pathOf", kind));
    }

    /** The copies in the shared file, once every change so far is written. */
    private static List<JsonObject> file(Session c) throws Exception {
        drain();
        Path p = path(c);
        List<JsonObject> out = new ArrayList<>();
        if (Files.exists(p)) {
            for (JsonElement e : JsonParser.parseString(Files.readString(p)).getAsJsonObject().getAsJsonArray("copies")) {
                out.add(e.getAsJsonObject());
            }
        }
        return out;
    }

    private static long copies(Session c, Item it, boolean sold) throws Exception {
        return file(c).stream().filter(o -> o.get("key").getAsString().equals(it.key())
                && o.has("sold") == sold).count();
    }

    // ---- the card's rows and the file -------------------------------------------------------------------------------

    static void rows(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        MenuKit.reset(c);
        boolean wasOn = c.onClient(mc -> (Boolean) Mod.call(Mod.staticCall(CFG, "getInstance"), "isFlipperEnabledRaw"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            int fresh = c.onClient(mc -> {
                try {
                    Constructor<?> make = Mod.cls(CFG).getDeclaredConstructor();
                    make.setAccessible(true);
                    return (Integer) Mod.call(make.newInstance(), "getMaxUnsold");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(fresh == 0, "a new config holds a limit of " + fresh + ", want 0 (No Limit)");
            cfg.set(CFG, "MaxUnsold", 0).set(CFG, "FlipperEnabled", false);
            c.check(c.onClient(mc -> plain(LIMIT_ROW) == null && plain(FORGET_ROW) == null), "rows shown with AH Flipper off");
            cfg.set(CFG, "FlipperEnabled", true);

            // The slider, each value saved and read back over another one in memory.
            StringBuilder got = new StringBuilder();
            for (double at : new double[]{-1, 0.0, 0.1, 0.9, 1.0}) {
                got.append(c.<String>onClient(mc -> {
                    String shown = Relist1102MenuCases.slide(TAB, LIMIT_ROW, at, CFG, "getMaxUnsold");
                    Object now = Mod.staticCall(CFG, "getInstance");
                    Mod.call(now, "save");
                    Mod.call(now, "setMaxUnsold", 7);
                    Mod.staticCall(CFG, "load");
                    return shown.substring(LIMIT_ROW.length() + 2) + "|"
                            + Mod.call(Mod.staticCall(CFG, "getInstance"), "getMaxUnsold") + "  ";
                }));
            }
            c.check(got.toString().equals("No Limit|0|0  1|1|1  2|2|2  10|10|10  No Limit|0|0  "),
                    "label|setting|after save and load, from left to right: " + got);
            String clamped = c.onClient(mc -> {
                Object now = Mod.staticCall(CFG, "getInstance");
                Mod.call(now, "setMaxUnsold", 50);
                Object high = Mod.call(now, "getMaxUnsold");
                Mod.call(now, "setMaxUnsold", -3);
                return high + " " + Mod.call(now, "getMaxUnsold");
            });
            c.check(clamped.equals("10 0"), "50 and -3 read back as " + clamped);
            for (String row : List.of(LIMIT_ROW, FORGET_ROW)) {
                c.check(c.onClient(mc -> Mod.staticCall("gui.SettingTooltips", "describeScoped", "AH Flipper", "Items", row)) != null,
                        "no hover text for \"" + row + "\"");
            }

            // The file, as another game left it: one copy of 31 days ago, one of an hour ago.
            forget(c);
            long now = System.currentTimeMillis();
            Files.createDirectories(path(c).getParent());
            Files.writeString(path(c), "{\"copies\":[" + entry(now - 31L * 24 * 3_600_000) + "," + entry(now - 3_600_000)
                    + "]}", StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall(UNSOLD, "refresh"));
            c.onClient(mc -> Mod.staticCall(UNSOLD, "held", "TESTKIT_HELMET")); // asks for the file
            drain();
            c.check(held(c) == 1, "a copy of 31 days ago and one of an hour ago count as " + held(c));
            int[] atOnce = c.onClient(mc -> {
                Mod.staticCall(UNSOLD, "bought", "TESTKIT_HELMET", "Testkit Helmet");
                Mod.staticCall(UNSOLD, "bought", "TESTKIT_HELMET", "Testkit Helmet");
                return new int[]{(Integer) Mod.staticCall(UNSOLD, "held", "TESTKIT_HELMET")};
            });
            c.check(atOnce[0] == 3, "two buys in one tick are not counted at once: " + atOnce[0]);
            c.check(file(c).size() == 3, "want the other game's copy and the two new ones, the old one gone: " + file(c));
            c.check(held(c) == 3, "held once written: " + held(c));

            String label = c.onClient(mc -> ChatFormatting.stripFormatting(plain(FORGET_ROW).getMessage().getString()));
            c.check(label.equals(FORGET_ROW + ": 3"), "the button reads \"" + label + "\"");
            String after = c.onClient(mc -> {
                AbstractWidget b = plain(FORGET_ROW);
                Mod.call(b, "press");
                return b.getMessage().getString();
            });
            c.check(after.equals(FORGET_ROW), "once pressed the button reads \"" + after + "\"");
            c.check(file(c).isEmpty() && held(c) == 0, "after Forget: " + file(c) + ", held " + held(c));
            c.note("slider " + got.toString().trim() + "; clamps " + clamped + "; " + label + ", then " + after);
        } finally {
            forget(c);
            c.ctx().runOnClient(mc -> { // load() made a new instance, which Cfg does not restore
                Object now = Mod.staticCall(CFG, "getInstance");
                Mod.call(now, "setFlipperEnabled", wasOn);
                Mod.call(now, "setMaxUnsold", 0);
                Mod.call(now, "save");
            });
            MenuKit.reset(c);
        }
    }

    private static String entry(long t) {
        return "{\"t\":" + t + ",\"key\":\"TESTKIT_HELMET\",\"name\":\"Testkit Helmet\"}";
    }

    private static int held(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(UNSOLD, "held", "TESTKIT_HELMET"));
    }

    /** The AH Flipper card's row whose plain label starts with {@code label}, built fresh; null when it has none. */
    private static AbstractWidget plain(String label) {
        for (AbstractWidget w : BazaarFlipCustomCases.build(TAB)) {
            if (ChatFormatting.stripFormatting(w.getMessage().getString()).startsWith(label)) {
                return w;
            }
        }
        return null;
    }
}
