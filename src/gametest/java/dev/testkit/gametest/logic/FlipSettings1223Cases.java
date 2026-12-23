package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.User;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * flipsettings-1223, the pure half.
 * <ul>
 *   <li>1223-logic-ahflip-unsold-names: which bought copy a sale means. He sells flips reforged (his log of 12-15: a Helix
 *       Chestplate bought, "Groovy Helix Chestplate" sold), so the sold name holds the bought one; the longest bought name
 *       wins, then a copy whose sale line was seen, then the oldest. The collected line with his recorded wording.</li>
 *   <li>1223-logic-bzflip-claims-his: which open orders Claim My Sell Offers claims.</li>
 *   <li>1223-logic-bzflip-order-owner (flipfollow-1223): whose order it is from the co-op's By line, under a rank the mod
 *       has never seen too: an order without an owner counts as his own.</li>
 *   <li>1223-logic-ahflip-unsold-account (flipfollow-1223): a buy still waiting on the writer when he switches accounts in game
 *       stays with the account that made it, in the file and in the count.</li>
 * </ul>
 */
final class FlipSettings1223Cases {

    private static final String UNSOLD = "ahflip.AhUnsold";

    private FlipSettings1223Cases() {
    }

    static void owner(LogicCase c) {
        String[][] rows = {{null, null}, {"§7By: §a[VIP] Steve", "Steve"}, {"§7By: §b[MVP§c+§b] Beans0123", "Beans0123"},
                {"§7By: §7Steve", "Steve"}, {"§7By: §c[§fYOUTUBE§c] Steve", "Steve"}, {"§7By: §c[ዞ] Steve", "Steve"},
                {"§7By: §6[MVP++ 2] Steve", "Steve"}};
        for (String[] r : rows) {
            List<String> lore = new ArrayList<>(List.of("§7Offer amount: §a64§7x", "§7Price per unit: §61,000.0 coins"));
            if (r[0] != null) {
                lore.add(r[0]);
            }
            Object got = Mod.call(Mod.staticCall("auction.BazaarOrderParser", "parse", "§6§lSELL §aMagmag", lore), "owner");
            c.check("owner of " + r[0], java.util.Objects.equals(got, r[1]), "read " + got + ", want " + r[1]);
        }
    }

    static void unsoldAccount(LogicCase c) throws Exception {
        String key = "ZZ_SWITCH";
        User first = Minecraft.getInstance().getUser();
        Path a = unsoldFile();
        Path b = null;
        try {
            Mod.staticCall(UNSOLD, "forget");
            drain();
            CountDownLatch hold = new CountDownLatch(1);
            Mod.staticCall("shared.SharedWriter", "submit", (Runnable) () -> {
                try {
                    hold.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
            });
            Mod.staticCall(UNSOLD, "bought", key, "Zz Switch");
            signIn(new User("TkBravo", UUID.fromString("b2b2b2b2-0000-4000-8000-000000001223"), "0", Optional.empty(), Optional.empty()));
            b = unsoldFile();
            hold.countDown();
            drain();
            c.check("a buy waiting at the switch is in the file of the account that made it", !a.equals(b) && holds(a, key) && !holds(b, key),
                    "first account " + holds(a, key) + ", second " + holds(b, key));
            c.check("the second account counts none", held(key) == 0, "it counts " + held(key));
            signIn(first);
            c.check("the first counts it again on the way back", held(key) == 1, "it counts " + held(key));
        } finally {
            signIn(first);
            Mod.staticCall(UNSOLD, "forget");
            drain();
            if (b != null) {
                Files.deleteIfExists(b);
            }
        }
    }

    /** Asked twice: the first answer after a switch is that the file is still being read. */
    private static int held(String key) {
        Mod.staticCall(UNSOLD, "held", key);
        drain();
        return (Integer) Mod.staticCall(UNSOLD, "held", key);
    }

    private static boolean holds(Path file, String key) throws java.io.IOException {
        return Files.exists(file) && Files.readString(file).contains("\"" + key + "\"");
    }

    private static Path unsoldFile() {
        return (Path) Mod.staticCall("shared.SharedRecords", "pathOf", Mod.field("shared.RecordCatalog", "AH_UNSOLD"));
    }

    private static void drain() {
        Mod.staticCall("shared.SharedWriter", "drain", 30_000L);
    }

    /** What the in-game account switcher does as far as the records go. */
    private static void signIn(User user) throws ReflectiveOperationException {
        Field f = Minecraft.class.getDeclaredField("user");
        f.setAccessible(true);
        if (f.get(Minecraft.getInstance()) != user) {
            f.set(Minecraft.getInstance(), user);
            Mod.staticCall("shared.SharedRecords", "accountChanged");
        }
    }

    private static JsonObject copy(long t, String name) {
        JsonObject o = new JsonObject();
        o.addProperty("t", t);
        o.addProperty("key", "KEY" + t);
        o.addProperty("name", name);
        return o;
    }

    static void unsoldNames(LogicCase c) {
        List<JsonObject> held = new ArrayList<>(List.of(copy(1, "Helix Chestplate"), copy(2, "Helix Chestplate"),
                copy(3, "Goblin Omelette"), copy(4, "Sunny Side Goblin Omelette"),
                copy(5, "Travel Scroll to the Dwarven Forge"), copy(6, "Helix Chopper")));
        find(c, held, "Groovy Helix Chestplate", false, 1, "a reforged copy, the oldest");
        held.get(1).addProperty("sold", true);
        find(c, held, "Groovy Helix Chestplate", true, 2, "collected: the copy its sale line marked");
        find(c, held, "Groovy Helix Chestplate", false, 1, "a second sale line: the copy not marked yet");
        find(c, held, "Goblin Omelette", true, 3, "the plain name");
        find(c, held, "Sunny Side Goblin Omelette", true, 4, "the longest bought name in it");
        find(c, held, "Moonglade Helix Chopper ✪✪✪✪✪", true, 6, "reforged and starred");
        find(c, held, "Travel Scroll to the Dwarven Forge", true, 5, "a name with \" to \" in it");
        find(c, held, "Lantern Helmet", true, 0, "an item never bought");
        find(c, List.of(copy(1, "")), "Lantern Helmet", true, 0, "a copy without a name matches nothing");

        Pattern line = (Pattern) Mod.field(UNSOLD, "COLLECTED_LINE");
        String[][] rows = {
                {"You collected 999,999 coins from selling Lantern Helmet to [MVP++] Theresa_owo in an auction!", "Lantern Helmet"},
                {"You collected 1,234,567 coins from selling Groovy Helix Chestplate to Beans0123 in an auction!",
                        "Groovy Helix Chestplate"},
                {"You collected 5,000,000 coins from selling Travel Scroll to the Dwarven Forge to [VIP] Steve in an auction!",
                        "Travel Scroll to the Dwarven Forge"},
                {"You claimed Lantern Helmet back from your expired auction!", null},
                {"You canceled your auction for Lantern Helmet!", null},
                {"[MVP+] Steve: You collected 1 coins from selling Lantern Helmet to Steve in an auction!", null},
                {"You purchased Lantern Helmet for 555,000 coins!", null}};
        for (String[] r : rows) {
            Matcher m = line.matcher(r[0]);
            String got = m.matches() ? m.group(1) : null;
            c.check("collected line: " + r[0], java.util.Objects.equals(got, r[1]), "read " + got);
        }
    }

    /** Hypixel's price pages say "Unit price", its confirm pages "Price per unit" (fixtures reskin-bazaar-offer-price, -confirm-sell). */
    static void unitPrice(LogicCase c) {
        Object[][] rows = {
                {"Unit price: 4.7 coins", 4.7}, {"Unit price: 1,924.1 coins", 1_924.1}, {"Unit price: 1 coin", 1.0},
                {"Price per unit: 4.7 coins", 4.7}, {"Total: 3,008 coins", -1.0}, {"You earn: 3,008 coins", -1.0}};
        for (Object[] r : rows) {
            double got = (Double) Mod.staticCall("bazaarflip.BazaarFlipAutopilot", "lorePerUnit",
                    List.of("Sell Offer Setup", "", "Selling: 640x", (String) r[0], "", "Click to proceed!"));
            c.check("a unit's price: " + r[0], got == (Double) r[1], "read " + got);
        }
    }

    static void claimsHis(LogicCase c) {
        claims(c, true, "sold out", false, 62, 62, 4_530.3, 277_719, false, false);
        claims(c, true, "a third sold", false, 64, 21, 1_000, 20_737, false, false);
        claims(c, false, "under a quarter sold", false, 64, 10, 1_000, 9_875, false, false);
        claims(c, false, "nearly sold out, all but two of them claimed before", false, 64, 60, 1_000, 1_975, false, false);
        claims(c, false, "sold out and claimed", false, 64, 64, 1_000, -1, false, false);
        claims(c, false, "nothing sold", false, 64, 0, 1_000, -1, false, false);
        claims(c, true, "expired after it sold out", false, 64, 64, 1_000, 63_200, true, false);
        claims(c, false, "expired with items left", false, 64, 40, 1_000, 39_500, true, false);
        claims(c, false, "a filled buy order", true, 64, 64, 1_000, -1, false, false);
        claims(c, false, "the session's own sell offer", false, 64, 64, 1_000, 63_200, false, true);
    }

    private static void claims(LogicCase c, boolean want, String what, boolean buy, long amount, long filled, double price,
                               double coins, boolean expired, boolean ours) {
        Object order = Flip1101LogicCases.record("bazaarflip.autopilot.FlipOrder", buy, "MAGMAG", "Magmag", amount, filled, price,
                buy ? filled : -1L, coins, buy || coins > 0, expired, -1L, 0, ours);
        String ap = "bazaarflip.autopilot.FlipAutopilot";
        c.check((want ? "claimed: " : "left alone: ") + what, (Boolean) Mod.staticCall(ap, "claimsHis", order,
                Mod.staticCall(ap + "$Limits", "defaults")) == want, String.valueOf(order));
    }

    /** {@code want} is the copy's {@code t}, 0 for none. */
    private static void find(LogicCase c, List<JsonObject> held, String sold, boolean soldToo, long want, String what) {
        JsonObject got = (JsonObject) Mod.staticCall(UNSOLD, "find", held, sold, soldToo);
        c.check("\"" + sold + "\": " + what, (got == null ? 0 : got.get("t").getAsLong()) == want, "got " + got);
    }
}
