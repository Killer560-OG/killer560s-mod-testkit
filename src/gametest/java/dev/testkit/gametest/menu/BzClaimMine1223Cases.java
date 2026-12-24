package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;

import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * flipsettings-1223: the Bazaar Flipper's Claim My Sell Offers. On 12-15 the coins of his own filled sell offers, 24.46M,
 * lay unclaimed from 10:55 to 11:03 PM while the flipper ran on a 16 to 20M purse.
 * <ul>
 *   <li>1223-menu-bzflip-claim-my-offers: a session with six orders in Manage Orders. Off: read once, not one click. Turned
 *       on in the same session: his part sold offer and his sold out one are claimed with one click each and the next buy
 *       waits for the coins; his buy order, an expired offer with items left, a co-op member's offer and one with too
 *       little sold are never clicked. That last one is claimed once it sells out. No claim gets into the profit log.</li>
 *   <li>1223-menu-bzflip-claim-stuck: an offer whose click does nothing and one whose click opens Order options are tried
 *       twice and left, two offers that read exactly the same are both claimed, and the session trades on. An offer left
 *       alone is claimed once it reads differently.</li>
 *   <li>1223-menu-bzflip-claim-row: the switch, off by default, saved and read back, its hover.</li>
 *   <li>1223-menu-bzflip-claim-sametick-*: his own use, attack, swap or container click in the claim's server tick, on the
 *       wire; two claims never share one. His teleport accept (-tp): the mod's gate keeps a click out of its client tick, and
 *       the claims go out between the teleports.</li>
 *   <li>1224-menu-bzflip-moved: the server moves him again and again while the click on the session's own sold offer is due.
 *       The gate holds the click for all of it; it goes out once afterwards and the session trades on. It used to count the
 *       held tries as clicks and stop.</li>
 *   <li>1223-menu-bzflip-coop-order (flipfollow-1223): in the minute the session placed two offers and a bid, a co-op member
 *       placed the same, and hers are listed first, one of them reading exactly like his. Only his two offers are claimed
 *       and booked; the session used to take hers for its own.</li>
 *   <li>1223-menu-bzflip-hold-clock (flipfollow-1223): an earlier game's offer sold while he was away. The session that claims it
 *       ends its hold clock, though that is the first thing this game reports and Hold Time Scoring is off.</li>
 *   <li>1223-menu-bzflip-ending-rebuy (flipfollow-1223): a buy order is canceled to be placed again higher, then the session has to
 *       end. It sells the stock it holds and orders nothing.</li>
 * </ul>
 */
final class BzClaimMine1223Cases {

    private static final String CFG = "bazaarflip.BazaarFlipConfig";
    private static final String AP = "bazaarflip.BazaarFlipAutopilot";
    private static final String FEATURE = "bazaarflip.BazaarFlipFeature";
    private static final String TAB = "gui.tab.BazaarFlipTab";
    private static final String ROW = "Claim My Sell Offers";
    private static final String ORDERS = "Co-op Bazaar Orders";
    private static final int ORDER_ROWS = 4;
    private static final BazaarFlipCustomCases.Product PUFFER = BazaarFlipCustomCases.PUFFER;
    private static final double EACH = 1_900.0;
    private static final double NPC = 2_400.0;
    private static final long PURSE = 1_000_000;
    private static final int FIRST = units(PURSE);

    private BzClaimMine1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-bzflip-claim-my-offers", BzClaimMine1223Cases::claim);
        MenuSuite.test(s, "1223-menu-bzflip-claim-stuck", BzClaimMine1223Cases::stuck);
        MenuSuite.test(s, "1223-menu-bzflip-claim-row", BzClaimMine1223Cases::row);
        MenuSuite.test(s, "1223-menu-bzflip-coop-order", BzClaimMine1223Cases::coop);
        MenuSuite.test(s, "1223-menu-bzflip-hold-clock", BzClaimMine1223Cases::holdClock);
        MenuSuite.test(s, "1223-menu-bzflip-ending-rebuy", BzClaimMine1223Cases::endingRebuy);
        MenuSuite.test(s, "1224-menu-bzflip-moved", BzClaimMine1223Cases::moved);
        MenuSuite.test(s, "1223-menu-bzflip-claim-sametick-use", c -> sameTick(c, SameTick.Act.USE, "use_item"));
        MenuSuite.test(s, "1223-menu-bzflip-claim-sametick-attack", c -> sameTick(c, SameTick.Act.ATTACK, "attack"));
        MenuSuite.test(s, "1223-menu-bzflip-claim-sametick-swap", c -> sameTick(c, SameTick.Act.SWAP, "set_carried_item"));
        MenuSuite.test(s, "1223-menu-bzflip-claim-sametick-click", c -> sameTick(c, SameTick.Act.CLICK, "container_click"));
        MenuSuite.test(s, "1223-menu-bzflip-claim-sametick-tp", c -> sameTick(c, SameTick.Act.TP, "accept_teleportation"));
    }

    /** What one Insta Buy takes with this purse (Hypixel quotes the book price plus 4%). */
    private static int units(long purse) {
        return (int) (purse / FlipCroesusCases.Q / EACH);
    }

    // ---- the fake Bazaar --------------------------------------------------------------------------------------------

    /** An order as Manage Orders lists it (his pages of 12-15). {@code owner}: the co-op's By line; {@code claim}: "277,719 coins". */
    private static JsonObject order(boolean buy, String name, int amount, int filled, String price, String owner,
                                    boolean expired, String claim) {
        List<String> lore = new ArrayList<>(List.of("§8Worth 277.7k coins", "",
                "§7" + (buy ? "Order" : "Offer") + " amount: §a" + amount + "§7x",
                "§7Filled: §6" + filled + "§7/" + amount + (filled == amount ? " §a§l100%!" : " §e(" + 100 * filled / amount + "%)"),
                "", "§7Price per unit: §6" + price + " coins", ""));
        if (owner != null) {
            lore.addAll(List.of("§7By: " + owner, ""));
        }
        if (expired) {
            lore.addAll(List.of("§cExpired!", ""));
        }
        lore.addAll(claim == null ? List.of("§eClick to view options!")
                : List.of("§eYou have §6" + claim + " §eto claim!", "", "§eClick to claim!"));
        return FlipCroesusCases.item("minecraft:magma_cream", (buy ? "§a§lBUY §f" : "§6§lSELL §a") + name,
                lore.toArray(String[]::new));
    }

    /** Manage Orders with these orders, by slot. No click on it does anything until {@link #claims} says so. */
    private static JsonObject page(Map<Integer, JsonObject> orders) {
        Map<Integer, JsonObject> slots = new HashMap<>(orders);
        slots.put(31, FlipCroesusCases.item("minecraft:arrow", "§aGo Back", "§7To Bazaar"));
        return FlipCroesusCases.menu(ORDERS, ORDER_ROWS, slots, Map.of());
    }

    /** {@code orders} with another item in {@code slot} (null: none). */
    private static Map<Integer, JsonObject> but(Map<Integer, JsonObject> orders, int slot, JsonObject item) {
        Map<Integer, JsonObject> out = new HashMap<>(orders);
        if (item == null) {
            out.remove(slot);
        } else {
            out.put(slot, item);
        }
        return out;
    }

    /** A click on {@code slot} of {@code page} claims {@code said}: the open page, and every /bz after it, shows {@code next}. */
    private static void claims(JsonObject page, int slot, JsonObject next, String said) {
        JsonObject set = new JsonObject();
        JsonObject gone = new JsonObject();
        gone.addProperty("filler", true);
        for (String at : page.getAsJsonObject("slots").keySet()) {
            JsonObject now = next.getAsJsonObject("slots").getAsJsonObject(at);
            set.add(at, now == null ? gone : now);
        }
        JsonObject action = new JsonObject();
        action.add("set", set);
        JsonObject rebind = new JsonObject();
        rebind.addProperty("name", "bz");
        rebind.add("menu", bazaar(next));
        action.add("rebind", rebind);
        JsonArray chat = new JsonArray();
        chat.add("[Bazaar] Claiming order...");
        chat.add("[Bazaar] Claimed " + said + " each!");
        action.add("chat", chat);
        page.getAsJsonObject("on").add(String.valueOf(slot), action);
    }

    /** The search page of the one product worth flipping, its Manage Orders opening {@code orders}. */
    private static JsonObject bazaar(JsonObject orders) {
        JsonObject front = BazaarFlipCustomCases.bazaar(PUFFER, BazaarFlipCustomCases.instant(PUFFER,
                BazaarFlipCustomCases.PUFFER_CUT, EACH, "71,680", BazaarFlipCustomCases.Sign.normal(), 3));
        front.getAsJsonObject("on").add("50", FlipCroesusCases.open(orders));
        return front;
    }

    private static void orders(Session c, JsonObject page) {
        c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu", bazaar(page)));
    }

    private static AutoCloseable world(Session c, JsonObject orders) {
        AutoCloseable w = BazaarFlipCustomCases.world(c, PUFFER, 5_000, EACH, NPC, 0, 10, false);
        orders(c, orders);
        c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(NPC, 0, null)));
        return w;
    }

    // ---- what the session did ---------------------------------------------------------------------------------------

    /** Claim My Sell Offers off. The cases of older faults also run on a jar from before that switch, which has nothing to turn off. */
    private static void claimsOff(MenuKit.Cfg cfg) {
        if (Arrays.stream(Mod.cls(CFG).getMethods()).anyMatch(m -> m.getName().equals("setClaimMyOffers"))) {
            cfg.set(CFG, "ClaimMyOffers", false);
        }
    }

    private static void start(Session c) {
        String refusal = FlipCroesusCases.start(c);
        c.check(refusal == null, "start refused: " + refusal);
    }

    private static String stopped(Session c) {
        return BazaarFlipCustomCases.running(c) ? "" : "; it stopped with " + BazaarFlipCustomCases.stopReason(c);
    }

    /** The clicks the server got on his orders (a click of his own in these cases lands on his inventory). */
    private static List<Integer> clicks(Session c) {
        return FlipCroesusCases.clicksOn(c, ORDERS).stream().filter(slot -> slot < ORDER_ROWS * 9).toList();
    }

    private static List<Integer> awaitClicks(Session c, int n) {
        for (int i = 0; i < 1200 && clicks(c).size() < n && BazaarFlipCustomCases.running(c); i++) {
            c.ctx().waitTicks(1);
        }
        return clicks(c);
    }

    /** How often Manage Orders was opened. */
    private static long looks(Session c) {
        return FlipCroesusCases.clicksOn(c, PUFFER.searchTitle()).stream().filter(slot -> slot == 50).count();
    }

    private static void awaitSold(Session c, int units) {
        for (int i = 0; i < 1200 && BazaarFlipCustomCases.sold(c) < units && BazaarFlipCustomCases.running(c); i++) {
            c.ctx().waitTicks(1);
        }
        c.check(BazaarFlipCustomCases.sold(c) >= units, "sold " + BazaarFlipCustomCases.sold(c) + " of " + units + ", bought "
                + BazaarFlipCustomCases.given(c) + stopped(c) + "; clicks " + FlipCroesusCases.allClicks(c));
    }

    /** The last look at his orders is a minute old. */
    private static void minuteLater(Session c) {
        c.ctx().runOnClient(mc -> Mod.setField(AP, "ordersReadAtMs", System.currentTimeMillis() - 61_000L));
    }

    // ---- his offers are claimed -------------------------------------------------------------------------------------

    static void claim(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String me = "§a[VIP] " + c.onClient(mc -> mc.getUser().getName());
        Map<Integer, JsonObject> at = Map.of(
                10, order(false, "Precursor Gear", 640, 192, "1,000.0", me, false, "189,600 coins"),
                11, order(false, "Fuming Potato Book", 64, 10, "8,000.0", me, false, "79,000 coins"),
                12, order(true, "Sludge Juice", 640, 640, "60.1", me, false, "640 items"),
                13, order(false, "Enchanted Hard Stone", 100, 40, "1,000.0", me, true, "39,500 coins"),
                14, order(false, "Wisdom I", 64, 64, "2,000.0", "§b[MVP§c+§b] Alice", false, "126,400 coins"),
                16, order(false, "Magmag", 62, 62, "4,530.3", null, false, "277,719 coins"));
        Map<Integer, JsonObject> gearClaimed = but(at, 10, order(false, "Precursor Gear", 640, 192, "1,000.0", me, false, null));
        Map<Integer, JsonObject> bothClaimed = but(gearClaimed, 16, null);
        JsonObject last = page(bothClaimed);
        JsonObject second = page(gearClaimed);
        claims(second, 16, last, "277,719 coins from selling 62x Magmag at 4,530.3");
        JsonObject first = page(at);
        claims(first, 10, second, "189,600 coins from selling 192x Precursor Gear at 1,000.0");
        JsonObject bookSold = page(but(bothClaimed, 11, order(false, "Fuming Potato Book", 64, 64, "8,000.0", me, false,
                "505,600 coins")));
        claims(bookSold, 11, page(but(bothClaimed, 11, null)), "505,600 coins from selling 64x Fuming Potato Book at 8,000.0");

        try (AutoCloseable w = world(c, first); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "ClaimMyOffers", false);
            int before = BazaarFlipCustomCases.profitCycles(c);
            long mark = LogTap.mark();
            start(c);

            // Off: his orders are read once, at the start, and none is clicked.
            awaitSold(c, FIRST);
            minuteLater(c);
            awaitSold(c, 2 * FIRST);
            c.check(clicks(c).isEmpty(), "off, yet it clicked " + clicks(c) + " on his orders");
            c.check(looks(c) == 1, "off: Manage Orders opened " + looks(c) + " times, want only the one at the start");

            // On, between a sale and the next buy.
            cfg.set(CFG, "ClaimMyOffers", true);
            List<Integer> got = awaitClicks(c, 2);
            c.check(got.equals(List.of(10, 16)), "on: clicked " + got + " on his orders, want 10 and 16 once each" + stopped(c));
            int typed = BazaarFlipCustomCases.signAmounts(c).size();
            Flip1101MenuCases.sleepTicks(c, 1_000); // Hypixel's sidebar follows late
            c.check(BazaarFlipCustomCases.signAmounts(c).size() == typed, "a buy went out before the claimed coins were in"
                    + " the purse: " + BazaarFlipCustomCases.signAmounts(c));
            long purse = PURSE + 189_600 + 277_719;
            c.hx().sidebar("§e§lSKYBLOCK", "§710/16/26 §8m12AB", "", " §7⏣ §bVillage", "",
                    String.format(Locale.US, "Purse: §6%,d", purse), "", "§ewww.hypixel.net");
            for (int i = 0; i < 400 && BazaarFlipCustomCases.signAmounts(c).size() <= typed && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            List<String> amounts = BazaarFlipCustomCases.signAmounts(c);
            c.check(amounts.size() > typed, "no buy after the claims" + stopped(c));
            c.check(amounts.get(typed).equals(String.valueOf(units(purse))), "the buy after the claims took " + amounts.get(typed)
                    + ", want " + units(purse) + " for a purse of " + purse + "; all " + amounts);

            // The offer that had too little sold sells out: claimed at the next look, a minute after the last.
            orders(c, bookSold);
            minuteLater(c);
            got = awaitClicks(c, 3);
            c.check(got.equals(List.of(10, 16, 11)), "once slot 11 sold out: clicks " + got + stopped(c));
            awaitSold(c, 2 * FIRST + units(purse));
            c.ctx().waitTicks(20);
            c.check(BazaarFlipCustomCases.running(c), "the session ended" + stopped(c));
            FlipCroesusCases.requestStop(c);
            c.check(clicks(c).equals(List.of(10, 16, 11)), "clicks on his orders at the end: " + clicks(c));
            c.check(FlipMarket.logged(mark, "clicked your own sell offer of Magmag to claim it"), "no line in the log for the claim");
            int records = BazaarFlipCustomCases.profitCycles(c) - before;
            c.check(records >= 3, "only " + records + " profit records for three sales");
            for (int i = 0; i < records; i++) {
                Object r = BazaarFlipCustomCases.cycleAt(c, before + i);
                c.check(PUFFER.id().equals(Mod.call(r, "productId")) && BazaarFlipCustomCases.num(r, "received")
                        == BazaarFlipCustomCases.units(r, "sold") * NPC, "a claim of his is in the profit log: " + r);
            }
            c.note("off: 2 cycles, no click; on: clicks " + clicks(c) + " in " + looks(c) + " looks, buys " + amounts + ", "
                    + records + " profit records, all of the flips");
        }
    }

    // ---- a claim that does not go through ---------------------------------------------------------------------------

    static void stuck(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        JsonObject dead = order(false, "Sludge Juice", 64, 32, "8,000.0", null, false, "252,800 coins");
        JsonObject options = order(false, "Precursor Gear", 64, 64, "1,000.0", null, false, "63,200 coins");
        JsonObject twin = order(false, "Magmag", 62, 62, "4,530.3", null, false, "277,719 coins");
        JsonObject optionsPage = FlipCroesusCases.menu("Order options", 4, Map.of(
                13, FlipCroesusCases.item("minecraft:green_terracotta", "§cCancel Order", "§7Refund the remaining items."),
                31, FlipCroesusCases.item("minecraft:arrow", "§aGo Back")), Map.of());
        JsonObject none = page(Map.of(10, dead, 11, options));
        JsonObject one = page(Map.of(10, dead, 11, options, 12, twin));
        JsonObject two = page(Map.of(10, dead, 11, options, 12, twin, 13, twin)); // the second moves up once the first is claimed
        JsonObject deadSold = page(Map.of(10, order(false, "Sludge Juice", 64, 64, "8,000.0", null, false, "505,600 coins"),
                11, options));
        claims(one, 12, none, "277,719 coins from selling 62x Magmag at 4,530.3");
        claims(two, 12, one, "277,719 coins from selling 62x Magmag at 4,530.3");
        claims(deadSold, 10, page(Map.of(11, options)), "505,600 coins from selling 64x Sludge Juice at 8,000.0");
        for (JsonObject p : List.of(none, one, two, deadSold)) {
            p.getAsJsonObject("on").add("11", FlipCroesusCases.open(optionsPage));
        }
        // bazaar(..) copied nothing: the rebinds above hold these same pages, their slot 11 included.

        try (AutoCloseable w = world(c, two); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "ClaimMyOffers", true);
            start(c);
            awaitSold(c, FIRST);
            c.check(perSlot(c).equals(Map.of(10, 2L, 11, 2L, 12, 2L)), "clicks by slot " + perSlot(c)
                    + ", want the dead one (10) and the one with options (11) twice, and each twin (12) once: " + clicks(c));
            long looks = looks(c);
            minuteLater(c);
            awaitSold(c, 2 * FIRST);
            c.check(looks(c) > looks, "premise: no new look at his orders");
            c.check(clicks(c).size() == 6, "tried again though nothing changed: " + clicks(c));
            orders(c, deadSold);
            minuteLater(c);
            List<Integer> got = awaitClicks(c, 7);
            c.check(got.size() == 7 && got.get(6) == 10, "slot 10 reads differently now, clicks " + got + stopped(c));
            awaitSold(c, 3 * FIRST);
            c.check(BazaarFlipCustomCases.running(c), "the session ended" + stopped(c));
            FlipCroesusCases.requestStop(c);
            c.check(clicks(c).size() == 7, "clicks at the end " + clicks(c));
            c.check(FlipCroesusCases.clicksOn(c, "Order options").isEmpty(), "clicked on Order options: "
                    + FlipCroesusCases.clicksOn(c, "Order options"));
            c.note("clicks on his orders " + clicks(c) + " in " + looks(c) + " looks; sold " + BazaarFlipCustomCases.sold(c)
                    + " meanwhile");
        }
    }

    private static Map<Integer, Long> perSlot(Session c) {
        Map<Integer, Long> out = new HashMap<>();
        clicks(c).forEach(slot -> out.merge(slot, 1L, Long::sum));
        return out;
    }

    // ---- a co-op member's orders ------------------------------------------------------------------------------------

    static void coop(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String me = "§a[VIP] " + c.onClient(mc -> mc.getUser().getName());
        String alice = "§b[MVP§c+§b] Alice";
        Map<Integer, JsonObject> both = Map.of(
                10, order(false, "Magmag", 62, 62, "4,530.3", alice, false, "277,719 coins"),
                11, order(false, "Magmag", 64, 64, "4,530.2", me, false, "286,671 coins"),
                12, order(false, "Precursor Gear", 64, 64, "1,000.0", alice, false, "63,200 coins"),
                13, order(false, "Precursor Gear", 64, 64, "1,000.0", me, false, "63,200 coins"),
                14, order(true, "Sludge Juice", 640, 640, "60.1", alice, false, "640 items"));
        Map<Integer, JsonObject> magmagClaimed = but(both, 11, null);
        JsonObject second = page(magmagClaimed);
        claims(second, 13, page(but(magmagClaimed, 13, null)), "63,200 coins from selling 64x Precursor Gear at 1,000.0");
        JsonObject first = page(both);
        claims(first, 11, second, "286,671 coins from selling 64x Magmag at 4,530.2");

        try (AutoCloseable w = world(c, page(Map.of())); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            claimsOff(cfg);
            int before = BazaarFlipCustomCases.profitCycles(c);
            start(c);
            awaitSold(c, FIRST); // Manage Orders was read with nothing in it: what it lists next is new

            orders(c, first);
            c.ctx().runOnClient(mc -> { // what the session notes when Hypixel takes an order
                Mod.staticCall(AP, "notePending", false, "Magmag");
                Mod.staticCall(AP, "notePending", false, "Precursor Gear");
                Mod.staticCall(AP, "notePending", true, "Sludge Juice");
            });
            minuteLater(c);
            List<Integer> got = awaitClicks(c, 2);
            c.check(got.equals(List.of(11, 13)), "clicked " + got + " on the orders, want his own two offers (11, 13) and none of"
                    + " the co-op member's (10, 12, 14)" + stopped(c));
            awaitSold(c, 2 * FIRST);
            minuteLater(c);
            awaitSold(c, 3 * FIRST);
            c.check(BazaarFlipCustomCases.running(c), "the session ended" + stopped(c));
            FlipCroesusCases.requestStop(c);
            c.check(clicks(c).equals(List.of(11, 13)), "clicks on the orders at the end: " + clicks(c));
            Map<String, Integer> booked = new HashMap<>();
            for (int i = before; i < BazaarFlipCustomCases.profitCycles(c); i++) {
                Object r = BazaarFlipCustomCases.cycleAt(c, i);
                booked.merge(String.valueOf(Mod.call(r, "productId")), BazaarFlipCustomCases.units(r, "sold"), Integer::sum);
            }
            booked.remove(PUFFER.id());
            c.check(booked.equals(Map.of("MAGMAG", 64, "PRECURSOR_GEAR", 64)), "the profit log holds " + booked
                    + " beside the flips, want 64 of each of his two offers");
            c.note("clicks " + clicks(c) + "; booked " + booked + "; " + looks(c) + " looks at the orders");
        }
    }

    // ---- how long a flip was held -----------------------------------------------------------------------------------

    static void holdClock(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String speed = "fliphub.FlipSpeed";
        JsonObject sold = page(Map.of(11, order(false, "Magmag", 64, 64, "4,530.2", null, false, "286,671 coins")));
        claims(sold, 11, page(Map.of()), "286,671 coins from selling 64x Magmag at 4,530.2");
        Path held = (Path) Mod.staticField(AP, "HELD_FILE");
        String was = Files.exists(held) ? Files.readString(held) : null;
        try (AutoCloseable w = world(c, sold); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "ClaimMyOffers", false).set("fliphub.FlipHubConfig", "HoldScoring", false);

            // The earlier game: bought, listed, closed.
            c.ctx().runOnClient(mc -> Mod.staticCall(speed, "started", Mod.enumValue("fliphub.FlipHub$Side", "BAZAAR"), "MAGMAG", "Magmag"));
            JsonObject open = AhUnsold1223MenuCases.hold(c, "bz", "MAGMAG");
            c.check(AhUnsold1223MenuCases.num(open, "start") > 0, "premise: no clock runs: " + open);
            JsonArray order = new JsonArray();
            order.add(System.currentTimeMillis() - 3_600_000L);
            order.add(0);
            JsonObject orders = new JsonObject();
            orders.add("SELL|magmag|4530.2|64", order);
            JsonObject file = new JsonObject();
            String account = c.onClient(mc -> mc.player.getUUID().toString());
            file.addProperty("uuid", account);
            file.add("held", new JsonObject());
            file.add("orders", orders);
            Files.createDirectories(held.getParent());
            Files.writeString(held, file.toString());
            c.ctx().runOnClient(mc -> AhUnsold1223MenuCases.holdsUnread());

            // This game: the session finds it sold out and claims it.
            start(c);
            c.check(awaitClicks(c, 1).equals(List.of(11)), "premise: the earlier offer was not claimed: " + clicks(c) + stopped(c));
            awaitSold(c, FIRST);
            JsonObject done = AhUnsold1223MenuCases.hold(c, "bz", "MAGMAG");
            c.check(AhUnsold1223MenuCases.num(done, "start") == 0
                    && AhUnsold1223MenuCases.num(done, "n") == AhUnsold1223MenuCases.num(open, "n") + 1,
                    "sold while he was away and claimed, yet its clock runs on: " + done);
            FlipCroesusCases.requestStop(c);
            c.note("before " + open + ", after the claim " + done);
        } finally {
            Mod.staticCall("shared.SharedWriter", "drain", 10_000L);
            if (was == null) {
                Files.deleteIfExists(held);
            } else {
                Files.writeString(held, was);
            }
        }
    }

    // ---- an ending session ------------------------------------------------------------------------------------------

    static void endingRebuy(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        String why = "time to end";
        Constructor<?> make = Mod.cls("bazaarflip.autopilot.FlipAction$PlaceBuyOrder").getDeclaredConstructors()[0];
        make.setAccessible(true);
        Object again = make.newInstance("MAGMAG", "Magmag", 4_000.0, 64L, "relist of BUY|magmag|3999.9|64");
        try (AutoCloseable w = world(c, page(Map.of())); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            claimsOff(cfg);
            start(c);
            boolean ending = false;
            for (int i = 0; i < 1200 && !ending && BazaarFlipCustomCases.running(c); i++) {
                ending = c.onClient(mc -> {
                    if (!(Boolean) Mod.staticCall(AP, "holdsStock")) {
                        return false;
                    }
                    Mod.setField(AP, "followUp", again); // what a relist leaves once its cancel went through
                    Mod.setField(AP, "followUpRelists", 1);
                    return (Boolean) Mod.staticCall(AP, "endSoon", why);
                });
                c.ctx().waitTicks(1);
            }
            c.check(ending, "premise: it never held stock" + stopped(c));
            for (int i = 0; i < 1200 && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            List<String> asked = c.commands().stream().filter(s -> s.startsWith("bz")).toList();
            c.check(asked.stream().noneMatch(s -> s.contains("Magmag")), "ending, yet it went to place the buy order again: " + asked);
            c.check(!BazaarFlipCustomCases.running(c) && BazaarFlipCustomCases.stopReason(c).equals(why), "it did not end as asked"
                    + stopped(c) + ", stop reason " + BazaarFlipCustomCases.stopReason(c));
            c.check(BazaarFlipCustomCases.given(c) > 0 && BazaarFlipCustomCases.sold(c) == BazaarFlipCustomCases.given(c), "sold "
                    + BazaarFlipCustomCases.sold(c) + " of the " + BazaarFlipCustomCases.given(c) + " it held");
            c.note("ended after selling " + BazaarFlipCustomCases.sold(c) + "; commands " + asked);
        }
    }

    // ---- the server moves him while a click on his order is due -----------------------------------------------------

    static void moved(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        JsonObject sold = page(Map.of(19, order(false, "Magmag", 62, 62, "4,530.3", null, false, "277,719 coins")));
        claims(sold, 19, page(Map.of()), "277,719 coins from selling 62x Magmag at 4,530.3");
        WireCapture.describe = BzClaimMine1223Cases::wireName;
        try (AutoCloseable w = world(c, page(Map.of())); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            claimsOff(cfg);
            start(c);
            awaitSold(c, FIRST); // Manage Orders was read with nothing in it: what it lists next is new
            orders(c, sold);
            c.ctx().runOnClient(mc -> Mod.staticCall(AP, "notePending", false, "Magmag"));
            minuteLater(c);
            c.waitUntil("the session on its way to collect its offer", mc -> {
                Object doing = Mod.staticField(AP, "action");
                return doing != null && doing.getClass().getSimpleName().equals("Collect");
            }, 1200);
            long looks = looks(c);
            for (int i = 0; i < 600 && looks(c) == looks && BazaarFlipCustomCases.running(c); i++) {
                c.ctx().waitTicks(1);
            }
            WireCapture.start();
            int due = 0;
            for (int i = 0; i < 20 && BazaarFlipCustomCases.running(c); i++) {
                if (i % 4 == 0) {
                    MenuSuite.stand(c, i % 8 == 0 ? 5 : -5);
                }
                due += c.onClient(BzClaimMine1223Cases::clickDue) ? 1 : 0;
                c.ctx().waitTicks(1);
            }
            c.check(BazaarFlipCustomCases.running(c), "the server moved him while the click on his order was due" + stopped(c));
            c.check(due >= 4 && clicks(c).isEmpty(), "premise: the click was due in " + due + " ticks while he was moved, and it"
                    + " clicked " + clicks(c));
            List<Integer> got = awaitClicks(c, 1);
            c.check(got.equals(List.of(19)), "after the moves: clicks on his orders " + got + ", want 19 once" + stopped(c));
            awaitSold(c, 2 * FIRST);
            FlipCroesusCases.requestStop(c);
            c.check(clicks(c).equals(List.of(19)), "clicks on his orders at the end " + clicks(c) + ", want 19 once");
            int[] wire = wire("accept_teleportation");
            c.check(wire[0] == 1 && wire[2] == 0 && wire[3] >= 5, "on the wire: " + wire[0] + " claims, " + wire[2]
                    + " of them in the client tick of one of the " + wire[3] + " teleport accepts, want 1, 0 and at least 5");
            c.note("the click was held for " + due + " ticks through " + wire[3] + " teleports, then went out once");
        } finally {
            WireCapture.stop();
            WireCapture.describe = null;
            MenuSuite.stand(c, 0);
        }
    }

    /** Whether the flipper stands on Manage Orders with the page read and its own pause over: only the gate holds the click. */
    private static boolean clickDue(Minecraft mc) {
        return McCompat.screen(mc) instanceof AbstractContainerScreen<?> s && s.getTitle().getString().equals(ORDERS)
                && (Boolean) Mod.staticCall(FEATURE, "paced") && (Boolean) Mod.staticCall(FEATURE, "settled", s);
    }

    // ---- the switch -------------------------------------------------------------------------------------------------

    static void row(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        MenuKit.reset(c);
        boolean wasOn = c.onClient(mc -> (Boolean) Mod.call(Mod.staticCall(CFG, "getInstance"), "isEnabledRaw"));
        Path file = (Path) Mod.staticField(CFG, "CONFIG_PATH");
        try {
            boolean fresh = c.onClient(mc -> {
                try {
                    Constructor<?> make = Mod.cls(CFG).getDeclaredConstructor();
                    make.setAccessible(true);
                    return (Boolean) Mod.call(make.newInstance(), "isClaimMyOffers");
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            c.check(!fresh, "a new config has the switch on");
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.staticCall(CFG, "getInstance");
                Mod.call(cfg, "setClaimMyOffers", false);
                Mod.call(cfg, "setEnabled", false);
            });
            c.check(c.onClient(mc -> shown() == null), "the row shows with the Bazaar Flipper off");
            c.ctx().runOnClient(mc -> Mod.call(Mod.staticCall(CFG, "getInstance"), "setEnabled", true));
            String off = c.onClient(mc -> label(shown()));
            String on = c.onClient(mc -> {
                AbstractWidget b = shown();
                Mod.call(b, "press");
                Mod.staticCall(CFG, "load"); // only what the press saved
                return label(b) + ", then " + label(shown());
            });
            c.check(off.equals(ROW + ": OFF") && on.equals(ROW + ": ON, then " + ROW + ": ON"), "the row reads \"" + off
                    + "\", pressed and loaded again \"" + on + "\"");

            // A file from before the switch.
            JsonObject json = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            c.check(json.has("claimMyOffers") && json.remove("claimMyOffers").getAsBoolean(), "the file after ON: " + json);
            Files.writeString(file, json.toString(), StandardCharsets.UTF_8);
            String old = c.onClient(mc -> {
                Mod.staticCall(CFG, "load");
                return label(shown());
            });
            c.check(old.equals(ROW + ": OFF"), "a file without the setting reads \"" + old + "\"");
            Object hover = c.onClient(mc -> Mod.staticCall("gui.SettingTooltips", "describeScoped", "Bazaar Flipper", "Items", ROW));
            c.check(hover != null, "no hover text for \"" + ROW + "\"");
            c.note(off + "; pressed and loaded again: " + on + "; from an older file: " + old + "; hover: " + hover);
        } finally {
            c.ctx().runOnClient(mc -> {
                Object cfg = Mod.staticCall(CFG, "getInstance");
                Mod.call(cfg, "setClaimMyOffers", false);
                Mod.call(cfg, "setEnabled", wasOn);
                Mod.call(cfg, "save");
            });
            MenuKit.reset(c);
        }
    }

    /** The card's row, built fresh; null when it shows none. */
    private static AbstractWidget shown() {
        for (AbstractWidget w : BazaarFlipCustomCases.build(TAB)) {
            if (label(w).startsWith(ROW)) {
                return w;
            }
        }
        return null;
    }

    private static String label(AbstractWidget w) {
        return ChatFormatting.stripFormatting(w.getMessage().getString());
    }

    // ---- his own actions in the claim's tick ------------------------------------------------------------------------

    /** Slots no other page the flipper clicks on uses. */
    private static boolean claimClick(Object p) {
        return p instanceof ServerboundContainerClickPacket k && (k.slotNum() == 19 || k.slotNum() == 20);
    }

    private static String wireName(Object p) {
        return claimClick(p) ? "claim" : p instanceof Packet<?> k ? k.type().id().getPath() : "";
    }

    private static void sameTick(Session c, SameTick.Act act, String hisPacket) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        JsonObject gear = order(false, "Precursor Gear", 64, 64, "1,000.0", null, false, "63,200 coins");
        JsonObject one = page(Map.of(20, gear));
        claims(one, 20, page(Map.of()), "63,200 coins from selling 64x Precursor Gear at 1,000.0");
        JsonObject two = page(Map.of(19, order(false, "Magmag", 62, 62, "4,530.3", null, false, "277,719 coins"), 20, gear));
        claims(two, 19, one, "277,719 coins from selling 62x Magmag at 4,530.3");
        SameTick st = null;
        boolean tp = act == SameTick.Act.TP;
        WireCapture.describe = BzClaimMine1223Cases::wireName;
        try (AutoCloseable w = world(c, two); MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "ClaimMyOffers", true);
            TermBurstMode1116Cases.prepare(c, act);
            WireCapture.start();
            start(c);
            MenuKit.awaitScreen(c, PUFFER.searchTitle(), 600);
            st = c.onClient(mc -> SameTick.start(act, 1, BzClaimMine1223Cases::claimClick, 0, 1));
            if (act == SameTick.Act.ATTACK) {
                TermBurstMode1116Cases.attackWhileOpen();
            }
            for (int i = 0; i < 1200 && clicks(c).size() < 2 && BazaarFlipCustomCases.running(c); i++) {
                if (tp && i % 3 == 0) { // one every tick would leave the gate no tick for any click
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTicks(1);
            }
            TermBurst1111Cases.perTick = null;
            SameTick done = st;
            st = null;
            SameTick.judge(c, done, "claim with his " + act, tp ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
            c.check(BazaarFlipCustomCases.running(c), "his " + act + " ended the session" + stopped(c));
            FlipCroesusCases.requestStop(c);
            c.check(clicks(c).equals(List.of(19, 20)), "clicks on his orders " + clicks(c) + ", want 19 and 20 once each");
            int[] wire = wire(hisPacket);
            c.check(wire[0] == 2 && wire[1] == 2, wire[0] + " claims on the wire in " + wire[1] + " client ticks, want 2 in 2");
            c.check(wire[3] > 0, "premise: no " + hisPacket + " of his on the wire");
            c.check(tp == (wire[2] == 0), wire[2] + " client ticks on the wire carried a claim and his " + hisPacket + ", want "
                    + (tp ? "none" : "one at least"));
            c.note("on the wire: 2 claims in 2 client ticks, " + wire[2] + " of them with one of his " + wire[3] + " " + hisPacket);
        } finally {
            TermBurst1111Cases.perTick = null;
            SameTick open = st;
            if (open != null) {
                c.ctx().runOnClient(mc -> open.close());
            }
            WireCapture.stop();
            WireCapture.describe = null;
            if (act == SameTick.Act.ATTACK) {
                c.server().command("kill @e[type=armor_stand,tag=tbm1116]");
            }
        }
    }

    /** From the encoded packets: claims, client ticks with a claim, those of them that also carried {@code his}, all of {@code his}. */
    private static int[] wire(String his) {
        int[] out = new int[4];
        int claims = 0;
        boolean acted = false;
        for (WireCapture.Sent s : WireCapture.snapshot()) {
            if (s.text().equals("claim")) {
                claims++;
            } else if (s.text().equals(his)) {
                out[3]++;
                acted = true;
            } else if (s.text().equals("client_tick_end")) {
                out[0] += claims;
                out[1] += claims > 0 ? 1 : 0;
                out[2] += claims > 0 && acted ? 1 : 0;
                claims = 0;
                acted = false;
            }
        }
        return out;
    }
}
