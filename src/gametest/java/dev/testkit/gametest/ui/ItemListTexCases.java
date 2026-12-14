package dev.testkit.gametest.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.GZIPInputStream;

/**
 * 1213-ui-itemlist-textures: every entry of the item list (Hypixel's whole catalog as of 2026-12-13, bundled here) is
 * built with Pack Disabler ON and must not be a placeholder: no blank paper, no skinless head, no unloaded Hypixel
 * model, and the legacy damage values give their own item. NO_TEXTURE are items that exist only in Hypixel's pack, plus ones that really were paper before it.
 */
final class ItemListTexCases {

    private static final String REPO = "itembrowser.SkyblockItemRepository";

    /** No pre-pack look, skin or vanilla form anywhere (Hypixel items resource and NEU name them paper). */
    private static final Set<String> NO_TEXTURE = Set.of(("ARCHITECT_FIRST_DRAFT DIAMOND_FLESH COD_SINKER EPIC_HOOK UNCOMMON_HOOK RARE_HOOK "
            + "BOX_OF_FISHING_BAIT_BASIC BOX_OF_FISHING_BAIT_CARROT BOX_OF_FISHING_BAIT_COMMON "
            + "BOX_OF_FISHING_BAIT_LEGENDARY BOX_OF_FISHING_BAIT_UNCOMMON BOX_OF_FISHING_BAIT_ICE "
            + "BOX_OF_FISHING_BAIT_RARE BOX_OF_FISHING_BAIT_FISH BOX_OF_FISHING_BAIT_EPIC BOX_OF_FISHING_BAIT_MYTHIC "
            + "BOX_OF_FISHING_BAIT_WHALE BOX_OF_FISHING_BAIT_SPOOKY RARE_BAIT COMMON_BAIT UNCOMMON_BAIT MYTHIC_BAIT "
            + "ENCHANTED_COOKED_TROPICAL_FISH ENCHANTED_COOKED_PUFFERFISH ENCHANTED_INK_PUDDLE "
            + "WEATHERED_POCKET_LIGHTNING_ROD WATERMENS_ENCYCLOPEDIA SLIMERALD CATACOMBS_GOBBLER TRADE_TOKEN "
            + "SMELTING_TALISMAN MEDIUM_COPPER_ENGINE EXPOSED_POCKET_LIGHTNING_ROD LIVING_ALLOY SPECKLED_BELT "
            + "SPECKLED_NECKLACE EXPERIENCE_RING SPECKLED_GAUNTLET LARGE_COPPER_ENGINE MEDIUM_ANDESITE_CHUNK "
            + "OXIDIZING_SUBSTANCE GOLEMHEART REDSTONE_REPULSOR SMALL_COPPER_ENGINE SPECKLED_CLOAK GIANT_ANDESITE_CHUNK "
            + "POCKET_LIGHTNING_ROD FOUR_LEAF_CLOVER GIANT_IRON_ENGINE DIVINE_GIFT SMALL_ANDESITE_CHUNK "
            + "STRONG_WOLF_CATALYST MEDIUM_IRON_ENGINE SMALL_IRON_ENGINE BLADE_OIL GIANT_COPPER_ENGINE GORDIAN_KNOT "
            + "LIQUID_TUNING ENDLESS_BUSHEL LARGE_IRON_ENGINE CROSSGUARD_POLISH LARGE_ANDESITE_CHUNK ORE_LASER "
            + "LAZULIAN_BRAIN AUTOSTEP_TALISMAN GOLEMHEART_CHAMBER OXIDIZED_POCKET_LIGHTNING_ROD INFERNO_FRAGMENT "
            + "VOIDGLOOM_FRAGMENT TARANTULA_FRAGMENT REVENANT_FRAGMENT VENGEFUL_MONARCH_GLOVES BLOOD_INJECTOR "
            + "STARRED_VENGEFUL_MONARCH_GLOVES NATURE_SPIRIT POINTY_EYE WOLF_REPELLENT UNFINISHED_BUSINESS "
            + "SOUL_OF_THE_OMEGA EVER_REGENERATING_HEART BOWL_OF_FRESH_AIR SLAYER_PROMOTION GUARDIAN_SPIRIT_STONE "
            + "SVEN_FRAGMENT ETHOLOGIST_ARTIFACT SLAYENT_RING LARGE_DOLPHIN_CHARM MEDIUM_DOLPHIN_CHARM "
            + "SMALL_DOLPHIN_CHARM MASSIVE_DOLPHIN_CHARM GIANT_DOLPHIN_CHARM WALKER_SCUTE GLISTENING_SCALE LEECH_SUCKER "
            + "HYDRA_HEART SOGGY_SKULL").split(" "));

    /** Legacy material + damage value items and the vanilla thing each is. */
    private static final Map<String, String> DAMAGE = Map.of("INK_SACK:4", "lapis_lazuli", "LOG:1", "spruce_log",
            "RAW_FISH:3", "pufferfish", "SKULL_ITEM:2", "zombie_head", "STAINED_GLASS_PANE:13", "green_stained_glass_pane",
            "RED_ROSE:2", "allium", "LOG_2:1", "dark_oak_log", "WOOL:14", "red_wool");

    private ItemListTexCases() {
    }

    private static JsonArray catalog() {
        try (InputStream in = new GZIPInputStream(ItemListTexCases.class.getResourceAsStream(
                "/testkit-fixtures/itemlist-catalog-1213.json.gz"))) {
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonArray();
        } catch (Exception e) {
            throw new AssertionError("could not read the item fixture: " + e, e);
        }
    }

    static void walk(UiCase c) {
        boolean old = c.onClient(mc -> PackDisablerCases.savedEnabled());
        Object oldItems = c.onClient(mc -> Mod.field(REPO, "items"));
        try {
            JsonArray array = catalog();
            PackDisablerCases.setEnabled(c, true);
            List<String> bad = new ArrayList<>();
            List<String> wrong = new ArrayList<>();
            int[] counts = c.onClient(mc -> {
                Mod.setField(REPO, "triedCache", true);
                Mod.setField(REPO, "lastFetchAtMs", System.currentTimeMillis());
                List<?> entries = (List<?>) Mod.staticCall(REPO, "parseHypixelItems", array);
                Mod.staticCall(REPO, "setItems", entries);
                int damage = 0;
                int excepted = 0;
                for (Object e : entries) {
                    String id = (String) Mod.call(e, "id");
                    String material = (String) Mod.call(e, "material");
                    ItemStack s = (ItemStack) Mod.staticCall("itembrowser.SkyblockItemStackFactory", "build", e);
                    Identifier model = s.get(DataComponents.ITEM_MODEL);
                    String item = BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
                    String shown = model == null ? "none" : model.toString();
                    boolean paper = shown.equals("minecraft:paper")
                            && !(material.equals("PAPER") && Mod.call(e, "itemModel") == null);
                    boolean head = shown.equals("minecraft:player_head") && s.get(DataComponents.PROFILE) == null
                            && !id.equals("SKULL_ITEM:3");
                    boolean unloaded = model == null
                            || !model.getNamespace().equals("minecraft") && !model.getNamespace().equals("killer560smod");
                    if (paper || head || unloaded) {
                        if (NO_TEXTURE.contains(id)) {
                            excepted++;
                        } else {
                            bad.add(id + " (" + material + ") -> " + item + " / " + shown);
                        }
                    }
                    String want = DAMAGE.get(id);
                    if (want != null) {
                        damage++;
                        if (!item.equals(want) && !shown.equals("minecraft:" + want)) {
                            wrong.add(id + " -> " + item + " / " + shown + ", expected " + want);
                        }
                    }
                }
                return new int[]{entries.size(), damage, excepted};
            });
            c.note(counts[0] + " entries, " + bad.size() + " placeholders, " + counts[2] + " with no texture at all, "
                    + wrong.size() + " of " + counts[1] + " damage-value items wrong");
            bad.stream().limit(400).forEach(b -> c.note("placeholder " + b));
            c.check(counts[0] > 5000, "only " + counts[0] + " entries parsed");
            c.check(counts[1] >= 6, "only " + counts[1] + " damage-value items found");
            c.check(bad.isEmpty(), bad.size() + " placeholders, first " + bad.stream().limit(10).toList());
            c.check(wrong.isEmpty(), "wrong items: " + wrong);
        } finally {
            c.onClient(mc -> {
                Mod.call(Mod.cfg("packdisabler.PackDisablerConfig"), "setEnabled", old);
                Mod.staticCall(REPO, "setItems", oldItems == null ? List.of() : oldItems);
                return null;
            });
        }
    }
}
