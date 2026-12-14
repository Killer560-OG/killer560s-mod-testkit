package dev.testkit.gametest.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.compat.McKeys;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Accessory Advisor rework (accadvisor-1202, killer560 2026-12-02: "It should only be in the actual accessory bag", "It's
 * missing some prices", "an option to only buy maxed").
 * <p>
 * {@code costs} uses only what the old jar had too, with real ids and the bundled recipes, so it fails there on each wrong
 * price or rank; every number is worked out by hand in the comment beside it. {@code options} clicks the panel's own
 * buttons, {@code plan} checks goals against every possible combination.
 */
final class AccAdvisor1202Cases {

    private static final String CFG = "accadvisor.AccessoryAdvisorConfig";
    private static final String ADV = "accadvisor.AccessoryAdvisor";
    private static final String PRICE = "pricetooltip.PriceData";
    private static final String BAG = "(1/1) Accessory Bag";

    private AccAdvisor1202Cases() {
    }

    private interface Body {
        void run() throws Exception;
    }

    private static void with(UiCase c, Body body) throws Exception {
        boolean was = (Boolean) Mod.call(Mod.cfg(CFG), "isEnabled");
        Object modeWas = Mod.call(Mod.cfg(CFG), "getMode");
        try {
            Mod.staticCall(PRICE, "markStartedForTest");
            Mod.staticCall(PRICE, "clearForTest");
            c.onClient(mc -> Mod.staticCall(ADV, "clearForTest"));
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setMode", Mod.enumValue(CFG + "$Mode", "CHEAPEST_PER_MP"));
            Mod.set(CFG, "setRows", 15);
            Mod.staticCall(ADV, "resetPosition");
            body.run();
        } finally {
            AccAdvisor1113Cases.close(c);
            Mod.set(CFG, "setEnabled", was);
            Mod.set(CFG, "setMode", modeWas);
            Mod.set(CFG, "setRows", 8);
            if (R.field(Mod.cls(CFG), "goal") != null) {
                Mod.set(CFG, "setOnlyMaxed", false);
                Mod.set(CFG, "setRecombs", false);
                Mod.set(CFG, "setGoal", Mod.enumValue(CFG + "$Goal", "OFF"));
            }
            Mod.call(Mod.cfg(CFG), "save");
            c.onClient(mc -> Mod.staticCall(ADV, "clearForTest"));
            Mod.staticCall(PRICE, "clearForTest");
        }
    }

    private static ItemStack stack(Item item, String id, boolean recombed, String name, String... lore) {
        ItemStack s = new ItemStack(item);
        if (id != null) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id);
            if (recombed) {
                tag.putInt("rarity_upgrades", 1);
            }
            s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        s.set(DataComponents.LORE, new ItemLore(Arrays.stream(lore).map(l -> (Component) Component.literal(l)).toList()));
        return s;
    }

    private static ItemStack acc(String id, boolean recombed, int power, String rarity) {
        return stack(Items.PLAYER_HEAD, id, recombed, id, "§7Accessory Power: §d+" + power, "", "§l" + rarity + " ACCESSORY");
    }

    private static void open(UiCase c, String title, List<ItemStack> items) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(27);
            for (int i = 0; i < items.size(); i++) {
                box.setItem(i, items.get(i));
            }
            ChestMenu menu = ChestMenu.threeRows(0, mc.player.getInventory(), box);
            McCompat.setScreen(mc, new ContainerScreen(menu, mc.player.getInventory(), Component.literal(title)));
            return null;
        });
        c.ticks(8);
    }

    /** Hypixel's items list as the mod reads it. */
    private static void items(String json) throws Exception {
        Method parse = Mod.cls(PRICE).getDeclaredMethod("parseItems", JsonArray.class);
        parse.setAccessible(true);
        R.setStatic(Mod.cls(PRICE), "items", parse.invoke(null, JsonParser.parseString(json).getAsJsonArray()));
    }

    private static String item(String id, String name, String tier, String rest) {
        return "{\"id\":\"" + id + "\",\"name\":\"" + name + "\",\"tier\":\"" + tier + "\",\"category\":\"ACCESSORY\"" + rest + "}";
    }

    @SuppressWarnings("unchecked")
    private static String panel(UiCase c) {
        return String.join("\n", (List<String>) c.onClient(mc -> Mod.staticCall(ADV, "linesForTest")));
    }

    /** "ID+gain@price" of every row, in order. */
    private static List<String> rows(Object result) {
        List<String> out = new ArrayList<>();
        for (Object r : (List<?>) Mod.call(result, "rows")) {
            out.add(Mod.call(r, "id") + "+" + Mod.call(r, "mpGain") + "@" + Math.round(((Number) Mod.call(r, "price")).doubleValue()));
        }
        return out;
    }

    private static List<String> shown(UiCase c) {
        Object r = c.onClient(mc -> Mod.staticCall(ADV, "lastResultForTest"));
        c.check(r != null, "the panel never built - the feature never acted");
        return rows(r);
    }

    private static final String HOW = ",\"obtainment\":\"Found.\"";

    private static void realFixture(UiCase c) throws Exception {
        items("[" + String.join(",",
                item("BEASTMASTER_CREST_UNCOMMON", "Beastmaster Crest", "UNCOMMON", HOW),
                item("BEASTMASTER_CREST_RARE", "Beastmaster Crest", "RARE", HOW),
                item("MASTER_SKULL_TIER_4", "Master Skull - Tier 4", "RARE", HOW),
                item("MASTER_SKULL_TIER_5", "Master Skull - Tier 5", "EPIC", HOW),
                item("SOULFLOW_PILE", "Soulflow Pile", "UNCOMMON", HOW),
                item("SOULFLOW_BATTERY", "Soulflow Battery", "RARE", HOW),
                item("ABICASE", "Abicase", "EPIC", HOW),
                item("EMPEROR_TALISMAN", "Emperor's Talisman", "UNCOMMON", HOW),
                item("KING_TALISMAN", "King Talisman", "COMMON", ",\"soulbound\":\"SOLO\",\"obtainment\":"
                        + "\"Earned by speaking to all %%gold%%7 Dwarven Kings%%gray%% in the {zone:dwarven_mines} with {item:ABICASE|s}.\""),
                item("SHADY_RING", "Shady Ring", "UNCOMMON", ",\"soulbound\":\"SOLO\",\"obtainment\":\"Earned at {zone:dark_auction}s.\""),
                item("ARGOFAY_TRINKET", "Argofay Trinket", "COMMON", ",\"origin\":\"RIFT\"")) + "]");
        Map<String, Double> bin = new HashMap<>(Map.of("BEASTMASTER_CREST_RARE", 12_100_000.0, "MASTER_SKULL_TIER_4", 9_000_000.0,
                "MASTER_SKULL_TIER_5", 99_000_000.0, "SOULFLOW_BATTERY", 4_000_000.0, "EMPEROR_TALISMAN", 5_000_000.0,
                // The King Talisman is soulbound: a stray price for it must not make it a buy.
                "KING_TALISMAN", 10.0));
        R.setStatic(Mod.cls(PRICE), "lowestBin", bin);
        R.setStatic(Mod.cls(PRICE), "bazaarBuy", Map.of("GRIFFIN_FEATHER", 100_000.0, "ANCIENT_CLAW", 10_000.0,
                "NULL_OVOID", 250_000.0, "RECOMBOBULATOR_3000", 10_000_000.0));
        c.onClient(mc -> {
            Mod.staticCall(ADV, "setFamilies", Map.of("BEASTMASTER_CREST_UNCOMMON", List.of("BEASTMASTER_CREST_RARE"),
                    "MASTER_SKULL_TIER_4", List.of("MASTER_SKULL_TIER_5"), "SOULFLOW_PILE", List.of("SOULFLOW_BATTERY")), Set.of());
            return null;
        });
        loadRecipes();
    }

    private static void loadRecipes() {
        try {
            Mod.staticCall("accadvisor.AccessoryRecipes", "load");
        } catch (RuntimeException | Error e) {
            // The old jar has no recipe table; the ranks below then show what it got wrong.
        }
    }

    private static List<ItemStack> realBag() {
        return List.of(acc("BEASTMASTER_CREST_UNCOMMON", true, 8, "RARE"), acc("MASTER_SKULL_TIER_4", true, 12, "EPIC"),
                acc("SOULFLOW_PILE", false, 5, "UNCOMMON"), acc("ABICASE", false, 15, "EPIC"),
                stack(Items.REDSTONE_TORCH, null, false, "Need more room?", "§7Current Accessory Bag Slots: §e4§7/§e4"));
    }

    static void costs(UiCase c) throws Exception {
        with(c, () -> {
            realFixture(c);
            // Jacobus' menu first: 9.5M for two slots, so 4.75M for each new family while the bag is full.
            open(c, "Accessory Bag Upgrades", List.of(stack(Items.PLAYER_HEAD, null, false, "Accessory Bag Upgrade",
                    "§7Buying: §a+2 Slots", "", "§7Cost", "§7Cost: §69,500,000 Coins")));
            AccAdvisor1113Cases.close(c);
            open(c, BAG, realBag());
            List<String> got = shown(c);
            String p = panel(c);
            c.note("rows " + got + "\n" + p);
            c.check(p.contains("4 owned, 40 MP"), "power must be what each item says (8 + 12 + 5 + 15 = 40, Abicase's own line included): " + p);
            c.check(p.contains("Bag full"), "the full bag is not said: " + p);
            // Battery: BIN 4M, or the owned Pile + 8 Null Ovoid at 250k = 2M. Rare 8 - 5 = +3.
            // Beastmaster Rare: BIN 12.1M gives Rare 8 = +0; crafted from the recombobulated Uncommon it is Epic 12, +4, for
            // 32 feathers + 256 claws = 3.2M + 2.56M = 5.76M.
            // Emperor: 5M + the 4.75M slot = 9.75M, +5.
            // Skull 5: 4 of Tier 4, one owned: 27M; Epic kept recombobulated = Legendary 16, +4 (BIN 99M gives +0).
            c.check(got.equals(List.of("SOULFLOW_BATTERY+3@2000000", "BEASTMASTER_CREST_RARE+4@5760000",
                    "EMPEROR_TALISMAN+5@9750000", "MASTER_SKULL_TIER_5+4@27000000")), "rows " + got);
            c.check(p.contains("2 not for sale"), "King Talisman and Shady Ring are earned, Argofay Trinket has no source: " + p);
            c.check(!p.contains("have no price"), "a bare 'no price' is still shown: " + p);
            @SuppressWarnings("unchecked")
            List<String> tip = c.onClient(mc -> (List<String>) Mod.staticCall(ADV, "tipForTest", -1));
            String t = String.join("\n", tip);
            c.note("not for sale: " + t);
            c.check(t.contains("Earned by speaking to all 7 Dwarven Kings in the Dwarven Mines with Abicases."), "how it is earned: " + t);
            c.check(t.contains("Earned at Dark Auctions."), "how the Shady Ring is earned: " + t);
            @SuppressWarnings("unchecked")
            List<String> row = c.onClient(mc -> (List<String>) Mod.staticCall(ADV, "tipForTest", 0));
            c.check(String.join("\n", row).contains("Needs Enderman Slayer 5"), "the Battery's requirement: " + row);
            FontsMainMenuSuite.shot(c, "costs");

            // Chains the upgrade table stops short of or lacks, the items list's old name for Divine, a current recipe table.
            Map<?, ?> fam = (Map<?, ?>) c.onClient(mc -> Mod.staticCall("accadvisor.AccessoryCatalog", "families"));
            c.check(fam.get("MASTER_SKULL_TIER_10") != null
                    && fam.get("MASTER_SKULL_TIER_10").equals(fam.get("MASTER_SKULL_TIER_4")), "Master Skull 10 is its own family");
            c.check(fam.get("CRUX_TALISMAN_7") != null && fam.get("CRUX_TALISMAN_7").equals(fam.get("CRUX_TALISMAN_1")),
                    "the Celestial Starstone is not in the Crux family");
            Object divine = Mod.staticCall("accadvisor.AccessoryRanker", "mp", "CRUX_TALISMAN_7", "SUPREME");
            c.check(((Number) divine).intValue() == 28, "a SUPREME (Divine) accessory counts " + divine + " power, not 28");
            Map<?, ?> recipes = (Map<?, ?>) Mod.staticCall("accadvisor.AccessoryRecipes", "all");
            c.check(String.valueOf(recipes.get("EXPERIENCE_ARTIFACT")).contains("EXPERIENCE_RING")
                    && recipes.containsKey("AUTOSTEP_TALISMAN"), "the recipe table is old: " + recipes.get("EXPERIENCE_ARTIFACT"));
        });
    }

    private static void click(UiCase c, int button, int mouse) {
        int[] at = c.onClient(mc -> (int[]) Mod.staticCall(ADV, "buttonCenterForTest", button));
        Screen s = c.onClient(mc -> McCompat.screen(mc));
        double[] a = c.onClient(mc -> {
            float f = ((Number) Mod.staticCall("hud.AutoScale", "appliedFactor", s)).floatValue();
            var w = mc.getWindow();
            return new double[]{at[0] * f * w.getScreenWidth() / (double) w.getGuiScaledWidth(),
                    at[1] * f * w.getScreenHeight() / (double) w.getGuiScaledHeight()};
        });
        c.ctx().getInput().setCursorPos(a[0], a[1]);
        c.ticks(2);
        c.ctx().getInput().pressMouse(McKeys.mouse(mouse));
        c.ticks(5);
    }

    static void options(UiCase c) throws Exception {
        with(c, () -> {
            @SuppressWarnings("unchecked")
            List<AbstractWidget> tab = c.onClient(mc -> {
                try {
                    Object t = Mod.cls("gui.tab.AccessoryAdvisorTab").getConstructor().newInstance();
                    return (List<AbstractWidget>) Mod.call(t, "buildWidgets", 0, 0, 300, (Runnable) () -> { });
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            List<String> labels = tab.stream().map(w -> w.getMessage().getString()).toList();
            c.check(labels.stream().anyMatch(l -> l.startsWith("Rows")), "the tab built no rows: " + labels);
            c.check(labels.stream().noneMatch(l -> l.startsWith("Mode") || l.contains("Maxed") || l.contains("Recomb") || l.contains("Goal")),
                    "the panel's choices must not be in the tab: " + labels);

            c.check(!(Boolean) Mod.get(CFG, "isOnlyMaxed") && !(Boolean) Mod.get(CFG, "isRecombs")
                    && "OFF".equals(String.valueOf(Mod.get(CFG, "getGoal"))), "the new choices must start off");
            AccAdvisor1113Cases.fixture(c);
            R.setStatic(Mod.cls(PRICE), "bazaarBuy", Map.of("RECOMBOBULATOR_3000", 60_000.0));
            AccAdvisor1113Cases.open(c, BAG, 2);
            c.ticks(8);
            c.check(shown(c).equals(List.of("C_R+5@50000", "A_R2+2@100000", "A_A3+5@300000", "B_T+12@1200000")), "start " + shown(c));

            // Only Maxed: the Alpha Ring is a step below the Alpha Artifact.
            click(c, 1, 0);
            c.check(shown(c).equals(List.of("C_R+5@50000", "A_A3+5@300000", "B_T+12@1200000")), "only maxed " + shown(c));
            // Recombs (60k): Common to Uncommon is +2 for the owned Alpha and Delta Talismans, but Alpha is not its top tier.
            // Gamma 50k for +5 beats 110k for +8; Delta +2@60k = 30k/MP; Alpha Artifact 360k for +9 = 40k/MP;
            // Beta 1.26M for +16 = 78.75k/MP.
            click(c, 2, 0);
            c.check(shown(c).equals(List.of("C_R+5@50000", "D_T+2@60000", "A_A3+9@360000", "B_T+16@1260000")),
                    "only maxed with recombobulators " + shown(c));
            FontsMainMenuSuite.shot(c, "options");
            click(c, 1, 0);
            c.check(shown(c).contains("A_T1+2@60000") && shown(c).contains("A_R2+5@160000"), "recombobulators with every tier " + shown(c));
            // Right click steps the goal back from Off to its last value.
            click(c, 3, 1);
            c.check("MP_200".equals(String.valueOf(Mod.get(CFG, "getGoal"))), "goal after a right click " + Mod.get(CFG, "getGoal"));
            c.check(panel(c).contains("Plan: ") && panel(c).contains("(all there is)"), "the plan line: " + panel(c));
            click(c, 1, 0);

            Mod.staticCall(CFG, "load");
            c.check((Boolean) Mod.get(CFG, "isOnlyMaxed") && (Boolean) Mod.get(CFG, "isRecombs")
                    && "MP_200".equals(String.valueOf(Mod.get(CFG, "getGoal"))), "the panel's choices did not survive a reload");
        });
    }

    static void plan(UiCase c) throws Exception {
        with(c, () -> {
            // Families X (Talisman 3, Artifact 8), Y, Z, W; nothing owned of them. Millions.
            Map<String, Double> bin = Map.of("X_T", 4e6, "X_A", 21e6, "Y_R", 10e6, "Z_A", 17e6, "W_T", 5e6, "W_E", 30e6);
            c.onClient(mc -> {
                Mod.staticCall(ADV, "catalogForTest", Map.of("X_T", "Xa Talisman|COMMON", "X_A", "Xa Artifact|RARE", "Y_R", "Ya Ring|UNCOMMON",
                        "Z_A", "Za Artifact|RARE", "W_T", "Wa Talisman|COMMON", "W_E", "Wa Relic|EPIC"));
                Mod.staticCall(ADV, "setFamilies", Map.of("X_T", List.of("X_A"), "W_T", List.of("W_E")), Set.of());
                return null;
            });
            R.setStatic(Mod.cls(PRICE), "lowestBin", bin);
            AccAdvisor1113Cases.open(c, BAG, 0);
            c.ticks(8);
            // Every combination: X {0,3@4,8@21} Y {0,5@10} Z {0,8@17} W {0,3@5,12@30}.
            int[][][] fam = {{{0, 0}, {3, 4}, {8, 21}}, {{0, 0}, {5, 10}}, {{0, 0}, {8, 17}}, {{0, 0}, {3, 5}, {12, 30}}};
            for (String goal : List.of("COINS_10M", "COINS_25M", "COINS_50M", "MP_10", "MP_25")) {
                Object g = Mod.enumValue(CFG + "$Goal", goal);
                long budget = ((Number) R.get(g, "coins")).longValue() / 1_000_000;
                int target = ((Number) R.get(g, "mp")).intValue();
                int bestMp = 0;
                int bestCoins = target > 0 ? Integer.MAX_VALUE : 0;
                for (int[] x : fam[0]) for (int[] y : fam[1]) for (int[] z : fam[2]) for (int[] w : fam[3]) {
                    int mp = x[0] + y[0] + z[0] + w[0];
                    int coins = x[1] + y[1] + z[1] + w[1];
                    if (target > 0 ? mp >= target && coins < bestCoins : coins <= budget && (mp > bestMp || mp == bestMp && coins < bestCoins)) {
                        bestMp = mp;
                        bestCoins = coins;
                    }
                }
                Object r = c.onClient(mc -> Mod.staticCall(ADV, "rankForTest", Mod.enumValue(CFG + "$Mode", "BEST_OVERALL"), false, false, g));
                long coins = Math.round(((Number) Mod.call(r, "planCoins")).doubleValue() / 1e6);
                int mp = (Integer) Mod.call(r, "planMp");
                c.note(goal + ": " + rows(r) + " = +" + mp + " for " + coins + "M, best of all combinations +" + bestMp + " for " + bestCoins + "M");
                c.check(mp == bestMp && coins == bestCoins, goal + " planned +" + mp + " for " + coins + "M, best is +" + bestMp + " for " + bestCoins + "M");
            }
            // A whole empty bag's worth: 160 families of 4 tiers, the biggest plan there is, must not stall a frame.
            Map<String, String> cat = new HashMap<>();
            Map<String, Double> prices = new HashMap<>();
            Map<String, List<String>> up = new HashMap<>();
            String[] tiers = {"COMMON", "UNCOMMON", "RARE", "EPIC"};
            for (int f = 0; f < 160; f++) {
                for (int t = 0; t < 4; t++) {
                    cat.put("F" + f + "_" + t, "Fam" + f + " " + t + "|" + tiers[t]);
                    prices.put("F" + f + "_" + t, (1 + t * t * 3 + f % 13) * 0.5e6);
                }
                up.put("F" + f + "_0", List.of("F" + f + "_1", "F" + f + "_2", "F" + f + "_3"));
            }
            R.setStatic(Mod.cls(PRICE), "lowestBin", prices);
            double ms = c.onClient(mc -> {
                Mod.staticCall(ADV, "catalogForTest", cat);
                Mod.staticCall(ADV, "setFamilies", up, Set.of());
                double best = Double.MAX_VALUE;
                for (int i = 0; i < 6; i++) {
                    long t0 = System.nanoTime();
                    Object r = Mod.staticCall(ADV, "rankForTest", Mod.enumValue(CFG + "$Mode", "BEST_OVERALL"), false, true,
                            Mod.enumValue(CFG + "$Goal", "COINS_5B"));
                    best = Math.min(best, (System.nanoTime() - t0) / 1e6);
                    if ((Integer) Mod.call(r, "planMp") != 160 * 12) {
                        throw new IllegalStateException("5B must buy every top tier, got +" + Mod.call(r, "planMp"));
                    }
                }
                return best;
            });
            c.note("largest plan: " + ms + " ms");
            c.check(ms < 40, "the largest plan took " + ms + " ms");
        });
    }
}
