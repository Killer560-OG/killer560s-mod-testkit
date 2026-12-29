package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 1222-logic-datafix: SkyBlock 0.28 values in the bundled data. The Wolf slayer table has Sven Packmaster V's 1,500 XP,
 * the Bazaar groups are the ones Hypixel's own Oddities, Mining (2026-12-15) and Woods &amp; Fishes (2026-11-27) pages list,
 * in their order, with known products inside, a name two products share finds the one that trades, and the item ids that
 * alone say "cosmetic" leave out the rune sacks and the two mob drops named skin.
 */
public final class DataFix1222Cases {

    private static final String CATALOG = "auction.BazaarCatalog";

    /** The recorded pages: category, then its group items in slot order. */
    private static final String[][] PAGES = {
            {"Oddities", "Booster Cookie;Modifiers;Enchantments;EXP Bottles;Shards;Reforge Stones;Power Stones;Stock of Stonks;"
                    + "Pet Upgrades;Minion Upgrades;Other Fuels;Essence;Events;Consumables;Cross-Dimensional;Upgrade Fragments"},
            {"Mining", "Cobblestone;Coal;Copper;Iron;Gold;Diamond;Lapis;Emerald;Redstone;Obsidian;End Stone;Flint & Gravel;Sand;Ice;"
                    + "Snow;Hard Stone;Gemstones;Goblin Eggs;Dwarven Mines;Forge;Crystal Hollows;Crimson Isle;Glacite Tunnels;Fossils"},
            {"Woods & Fishes", "Wood;Fish;Flowers;Prismarine;Clay;Sponge;Lily Pad;Ink Sac;Baits;Mob Drops;Magmafish;Lava Fishing;"
                    + "Water Orbs;Chum Fishing;Backwater Bayou;Moonglade Marsh;Torrhus Canyon;Lotus Atoll"}};

    private static final String[][] PLACES = {
            {"ENCHANTED_LAVA_BUCKET", "Oddities", "Minion Upgrades › Fuel"}, {"BUDGET_HOPPER", "Oddities", "Minion Upgrades › Automated Shipping"},
            {"DIAMOND_SPREADING", "Oddities", "Minion Upgrades › Upgrade Slot"}, {"INFERNO_VERTEX", "Oddities", "Minion Upgrades › Inferno Minion"},
            {"VOLTA", "Oddities", "Other Fuels"}, {"STOCK_OF_STONKS", "Oddities", "Stock of Stonks"},
            {"ENCHANTMENT_LOOTING_NEW_6", "Oddities", "Enchantments"}, {"COPPER_INGOT", "Mining", "Copper"}, {"HELIX", "Mining", "Fossils"},
            {"MAGMA_FISH_GOLD", "Woods & Fishes", "Magmafish"}, {"RUBY_VEILSHROOM", "Woods & Fishes", "Torrhus Canyon"},
            {"LOTUS_GOLD", "Woods & Fishes", "Lotus Atoll"}, {"VINESAP", "Woods & Fishes", "Moonglade Marsh"},
            {"COMMON_BAIT", "Woods & Fishes", "Baits"}, {"DOUBLE_PLANT", "Farming", "Sunflower"}, {"WILD_ROSE", "Farming", "Wild Rose"}};

    private DataFix1222Cases() {
    }

    private static Object group(String id) {
        Object row = Mod.staticCall(CATALOG, "get", id);
        return row == null ? null : Mod.staticCall(CATALOG, "group", (Integer) Mod.call(row, "group"));
    }

    @SuppressWarnings("unchecked")
    static void run(LogicCase c) throws Exception {
        int[] wolf = null;
        for (Object s : (List<?>) Mod.staticCall("profileviewer.data.LevelTables", "slayers")) {
            if ("wolf".equals(Mod.call(s, "apiId"))) {
                wolf = (int[]) Mod.call(s, "bossXp");
            }
        }
        c.check("Wolf slayer XP is 5, 25, 100, 500, 1500", Arrays.equals(wolf, new int[]{5, 25, 100, 500, 1500}), Arrays.toString(wolf));

        Set<String> ids = (Set<String>) Mod.staticCall(CATALOG, "ids");
        List<String> all = new ArrayList<>();
        int other = 0;
        for (String id : ids) {
            Object g = group(id);
            all.add(Mod.call(g, "category") + " > " + Mod.call(g, "name"));
            other += "Other".equals(Mod.call(g, "name")) ? 1 : 0;
        }
        c.check("the product table is loaded and at most a handful are unplaced", ids.size() > 2200 && other < 10, ids.size() + " products, " + other + " in Other");
        c.check("no group of a page Hypixel never had", !all.contains("Combat > Hunting") && !all.contains("Woods & Fishes > Galatea"), "");
        for (String[] page : PAGES) {
            Set<String> mine = new LinkedHashSet<>();
            for (int i = 0; i < 200; i++) {
                Object g = Mod.staticCall(CATALOG, "group", i);
                if (g != null && page[0].equals(Mod.call(g, "category")) && all.contains(page[0] + " > " + Mod.call(g, "name"))) {
                    mine.add(String.valueOf(Mod.call(g, "name")).split(" › ")[0]);
                }
            }
            mine.removeAll(List.of("Faction Rabbits", "Other")); // on no recorded page
            c.check(page[0] + " has Hypixel's groups in Hypixel's order", String.join(";", mine).equals(page[1]), String.join(";", mine));
        }
        for (String[] p : PLACES) {
            Object g = group(p[0]);
            c.check(p[0] + " is under " + p[1] + " > " + p[2], g != null && p[1].equals(Mod.call(g, "category")) && p[2].equals(Mod.call(g, "name")), String.valueOf(g));
        }

        String[][] shared = {{"Looting VI", "ENCHANTMENT_LOOTING_NEW_6"}, {"Looting VII", "ENCHANTMENT_LOOTING_NEW_7"}, {"Enchanted Hay Bale", "ENCHANTED_HAY_BALE"}};
        for (String[] s : shared) {
            Object id = Mod.staticCall(CATALOG, "idForName", s[0]);
            c.check("'" + s[0] + "' finds the product that trades", s[1].equals(id), String.valueOf(id));
        }

        for (String id : new String[]{"PET_SKIN_ENDERMAN_X", "DYE_AQUAMARINE", "RUNE", "UNIQUE_RUNE", "SNOWMAN_PERSONALITY"}) {
            c.check(id + " is cosmetic by its id", (boolean) Mod.staticCall("profileviewer.data.Networth", "isCosmeticItem", id), "");
        }
        for (String id : new String[]{"ALLIGATOR_SKIN", "WEREWOLF_SKIN", "RUNE_SACK", "LARGE_RUNES_SACK", "HYPERION"}) {
            c.check(id + " is not cosmetic", !(boolean) Mod.staticCall("profileviewer.data.Networth", "isCosmeticItem", id), "");
        }
    }
}
