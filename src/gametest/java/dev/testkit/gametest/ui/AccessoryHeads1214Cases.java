package dev.testkit.gametest.ui;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Items;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 1214-ui-pack-disabler-accessory-heads (autostep-head-style-1214): accessories that only had the mod's flat drawing
 * (Autostep Talisman and 13 more) draw as a player head wearing their own bundled 64x64 skin with Pack Disabler ON, by
 * id and as a menu shows them (model only); every skin is a distinct file; OFF leaves them to Hypixel's model.
 * 1216-ui-pack-disabler-flatart-heads (flatart-126-heads): the same for the 126 other items that had only the mod's
 * flat drawing (0.28 bait, boxes, hooks, charms, wolf slayer drops, Golemforge parts, Galatea items).
 */
final class AccessoryHeads1214Cases {

    static final String[] IDS = {"AUTOSTEP_TALISMAN", "BAIT_TALISMAN", "BAIT_ARTIFACT", "EMERALD_TALISMAN",
            "ETHOLOGIST_ARTIFACT", "EXPERIENCE_RING", "FOUR_LEAF_CLOVER", "HASTE_TALISMAN", "INFINIPOT", "SLAYENT_RING",
            "SMELTING_TALISMAN", "SPIKED_RING", "SPIKED_TALISMAN", "WOLF_ARTIFACT"};

    static final String[] FLAT_ART = {
        "BAG_OF_SEEDS", "BLADE_OIL", "BLOOD_INJECTOR", "BLOOMING_THORNS", "BOOGER_THE_FISH", "BOTTLED_MISCHIEF",
        "BOWL_OF_FRESH_AIR", "BOX_OF_FISHING_BAIT_BASIC", "BOX_OF_FISHING_BAIT_CARROT", "BOX_OF_FISHING_BAIT_COMMON",
        "BOX_OF_FISHING_BAIT_EPIC", "BOX_OF_FISHING_BAIT_FISH", "BOX_OF_FISHING_BAIT_ICE",
        "BOX_OF_FISHING_BAIT_LEGENDARY", "BOX_OF_FISHING_BAIT_MYTHIC", "BOX_OF_FISHING_BAIT_RARE",
        "BOX_OF_FISHING_BAIT_SPOOKY", "BOX_OF_FISHING_BAIT_UNCOMMON", "BOX_OF_FISHING_BAIT_WHALE", "BRINE_TONIC",
        "COD_SINKER", "COMMON_BAIT", "CONTRABAND", "CROSSGUARD_POLISH", "CRUNCHY_BUG", "DIAMOND_FLESH", "DIVINE_GIFT",
        "ENDLESS_BUSHEL", "EPIC_HOOK", "EVER_REGENERATING_HEART", "FEAST_BURGER", "FELINE_BLUEPRINT_SCRAP",
        "FOOLS_BLUEPRINT_SCRAP", "FORESTS_FAVOR", "GATEWAY_WAND", "GHOSTFLY_SOUL", "GIANT_ANDESITE_CHUNK",
        "GIANT_COPPER_ENGINE", "GIANT_DOLPHIN_CHARM", "GIANT_HONEY_DIPPER", "GIANT_IRON_ENGINE", "GIANT_SLOTH_CLAW",
        "GLISTENING_SCALE", "GOLD_GOLEM_PET_BLUEPRINT", "GOLEMHEART", "GOLEMHEART_CHAMBER", "GORDIAN_KNOT",
        "GUARDIAN_SPIRIT_STONE", "HEARTY_BLUEPRINT_SCRAP", "HIDDEN_BLUEPRINT_SCRAP", "HYDRA_HEART", "INFERNO_FRAGMENT",
        "ISOPOD_HUSK", "LARGE_ANDESITE_CHUNK", "LARGE_COPPER_ENGINE", "LARGE_DOLPHIN_CHARM", "LARGE_HONEY_DIPPER",
        "LARGE_IRON_ENGINE", "LARGE_SLOTH_CLAW", "LAZULIAN_BRAIN", "LEAFY_BLUEPRINT_SCRAP", "LEECH_SUCKER",
        "LIQUID_TUNING", "LIVING_ALLOY", "MARSHROOM", "MASSIVE_DOLPHIN_CHARM", "MEDIUM_ANDESITE_CHUNK",
        "MEDIUM_COPPER_ENGINE", "MEDIUM_DOLPHIN_CHARM", "MEDIUM_HONEY_DIPPER", "MEDIUM_IRON_ENGINE", "MEDIUM_SLOTH_CLAW",
        "MINING_OFF_CAMERA", "MIRIA_PRIZE", "MORNING_DEW", "MYTHIC_BAIT", "NATURE_SPIRIT", "ORE_LASER",
        "OXIDIZING_SUBSTANCE", "POINTY_EYE", "RARE_BAIT", "RARE_HOOK", "REDSTONE_REPULSOR", "REFRACTIVE_PAINT_PALETTE",
        "REINFORCED_NETTING", "RESONATING_BLUEPRINT_SCRAP", "REVENANT_FRAGMENT", "RIPPED_BLUEPRINT_SCRAP",
        "RUBBER_SNORKEL", "SCATHA_IN_A_BOTTLE", "SLAYER_PROMOTION", "SLIMERALD", "SMALL_ANDESITE_CHUNK",
        "SMALL_COPPER_ENGINE", "SMALL_DOLPHIN_CHARM", "SMALL_HONEY_DIPPER", "SMALL_IRON_ENGINE", "SMALL_SLOTH_CLAW",
        "SOGGY_SKULL", "SOOTHING_INCENSE", "SOUL_OF_THE_OMEGA", "SPARKLING_PODIUM", "SPECKLED_BELT", "SPECKLED_CLOAK",
        "SPECKLED_GAUNTLET", "SPECKLED_NECKLACE", "STARRED_VENGEFUL_MONARCH_GLOVES", "STRONG_WOLF_CATALYST",
        "SUBLIME_SILK", "SUPER_JACOB_SYSTEM", "SVEN_FRAGMENT", "TARANTULA_FRAGMENT", "TIMED_BLUEPRINT_SCRAP",
        "TRADE_TOKEN", "UNCOMMON_BAIT", "UNCOMMON_HOOK", "UNFINISHED_BUSINESS", "VENGEFUL_MONARCH_GLOVES",
        "VOIDED_BLUEPRINT_SCRAP", "VOIDGLOOM_FRAGMENT", "WALKER_SCUTE", "WATERMENS_ENCYCLOPEDIA", "WATER_HYACINTH",
        "WINDING_IVY", "WOLF_REPELLENT", "WRIGGLEWORM"};

    private AccessoryHeads1214Cases() {
    }

    static void run(UiCase c) {
        check(c, IDS);
    }

    static void flatArt(UiCase c) {
        check(c, FLAT_ART);
    }

    private static void check(UiCase c, String[] ids) {
        boolean old = c.onClient(mc -> PackDisablerCases.savedEnabled());
        try {
            JsonObject items = c.onClient(mc -> PackDisabler028Cases.table());
            PackDisablerCases.setEnabled(c, true);
            List<String> bad = new ArrayList<>();
            Set<Integer> skins = new HashSet<>();
            for (String id : ids) {
                JsonObject row = items.getAsJsonObject(id);
                if (row == null || !row.has("m")) {
                    bad.add(id + ": no table row with a pack model");
                    continue;
                }
                String key = id.toLowerCase();
                String model = row.get("m").getAsString();
                String got = c.onClient(mc -> PackDisablerCases.drawn(mc,
                        PackDisablerCases.skyblockStack(Items.PAPER, id, model)));
                c.note(id + " -> " + got);
                if (!got.equals("head:bundled:" + key)) {
                    bad.add(id + " drew " + got);
                }
                Object one = c.onClient(mc -> Mod.staticCall("packdisabler.ItemLooks", "idForModel",
                        Identifier.parse(model)));
                if (one != null) {
                    String menu = c.onClient(mc -> PackDisablerCases.drawn(mc,
                            PackDisablerCases.menuStack(Items.PAPER, model, id)));
                    if (!menu.equals("head:bundled:" + key)) {
                        bad.add(id + " in a menu drew " + menu);
                    }
                }
                int[] info = c.onClient(mc -> {
                    var res = mc.getResourceManager().getResource(
                            Identifier.fromNamespaceAndPath("killer560smod", "textures/entity/packdisabler/" + key + ".png"));
                    if (res.isEmpty()) {
                        return new int[]{0, 0, 0};
                    }
                    try (InputStream in = res.get().open()) {
                        byte[] png = in.readAllBytes();
                        int w = (png[16] & 0xff) << 24 | (png[17] & 0xff) << 16 | (png[18] & 0xff) << 8 | png[19] & 0xff;
                        int h = (png[20] & 0xff) << 24 | (png[21] & 0xff) << 16 | (png[22] & 0xff) << 8 | png[23] & 0xff;
                        return new int[]{w, h, java.util.Arrays.hashCode(png)};
                    } catch (Exception e) {
                        return new int[]{-1, -1, 0};
                    }
                });
                if (info[0] != 64 || info[1] != 64) {
                    bad.add(id + " skin " + info[0] + "x" + info[1]);
                } else if (!skins.add(info[2])) {
                    bad.add(id + " skin is a copy of another one");
                }
                boolean flat = c.onClient(mc -> mc.getResourceManager().getResource(Identifier.fromNamespaceAndPath(
                        "killer560smod", "textures/item/packdisabler/" + key + ".png")).isPresent());
                if (flat) {
                    bad.add(id + " still ships its flat texture");
                }
            }
            c.note(ids.length + " ids checked");
            c.check(bad.isEmpty(), bad.size() + " items not drawn as their own head: " + bad);

            PackDisablerCases.setEnabled(c, false);
            String first = ids[0];
            JsonObject row = items.getAsJsonObject(first);
            String model = row == null ? "hypixel_skyblock:item/uncategorized/" + first.toLowerCase() : row.get("m").getAsString();
            var stack = c.onClient(mc -> PackDisablerCases.skyblockStack(Items.PAPER, first, model));
            String off = c.onClient(mc -> PackDisablerCases.drawn(mc, stack));
            String unloaded = c.onClient(mc -> PackDisablerCases.unloaded(mc, stack));
            c.note("OFF: " + first + " -> " + off);
            c.check(off.equals(unloaded), "with the setting OFF " + first + " drew " + off);
        } finally {
            c.onClient(mc -> {
                Mod.call(Mod.cfg("packdisabler.PackDisablerConfig"), "setEnabled", old);
                return null;
            });
        }
    }
}
