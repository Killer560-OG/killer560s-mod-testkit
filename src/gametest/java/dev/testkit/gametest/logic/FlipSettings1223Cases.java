package dev.testkit.gametest.logic;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * flipsettings-1223, the pure half.
 * <ul>
 *   <li>1223-logic-ahflip-unsold-names: which bought copy a sale means. He sells flips reforged (his log of 12-15: a Helix
 *       Chestplate bought, "Groovy Helix Chestplate" sold), so the sold name holds the bought one; the longest bought name
 *       wins, then a copy whose sale line was seen, then the oldest. The collected line with his recorded wording.</li>
 *   <li>1223-logic-bzflip-claims-his: which open orders Claim My Sell Offers claims.</li>
 * </ul>
 */
final class FlipSettings1223Cases {

    private static final String UNSOLD = "ahflip.AhUnsold";

    private FlipSettings1223Cases() {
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
