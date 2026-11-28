package dev.testkit.gametest.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.fixes.ItemIdFix;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * pv-item-textures-1128 (killer560, 2026-11-28: the Profile Viewer drew InfiniBoom TNT as a blank sheet of paper).
 * Hypixel's API inventory blobs now carry the look beside the 1.8 id, as {@code components."minecraft:item_model"}, and
 * the 1.8 id of such an item is often just paper (recorded off the public auctions feed that day: InfiniBoom TNT is
 * {@code id 339} with {@code minecraft:item_model "minecraft:tnt"}). The viewer read only the old {@code tag.ItemModel}.
 * <ol>
 *   <li>1128-logic-pv-item-looks: a profile whose inventory blob holds InfiniBoom TNT and Superboom TNT in Hypixel's
 *       shapes plus block and item samples by 1.8 id comes out of the viewer's own decode with the right vanilla look in
 *       every slot; every catalog item Hypixel gives a vanilla model ({@link #VANILLA_MODELS}, its items resource of
 *       2026-11-28) decodes to that item and the catalog's own stack agrees; and over the whole 1.8.9 id table (every
 *       numeric id, damage 0-15) the only ids left as the barrier stand-in are {@link #NO_ITEM}: blocks that have no item
 *       form.</li>
 * </ol>
 */
final class PvItems1128Cases {

    private PvItems1128Cases() {
    }

    static final String LEGACY = "profileviewer.item.LegacyItems";
    static final UUID ID = UUID.fromString("00000000-0000-0000-0000-0000000001b8");

    /** SkyBlock id = vanilla model, for every item of Hypixel's items resource whose item_model is a vanilla one
     *  (2026-11-28); a trailing ! marks the few whose material is not PAPER. */
    static final String VANILLA_MODELS = "AGGOURDIAN=goat_horn AMBER_POWER_SCROLL=writable_book AMETHYST_POWER_SCROLL=writable_book ASSISTANT=villager_spawn_egg! BAMBOO=bamboo! BANNER:10=lime_banner "
            + "BANNER:11=yellow_banner BANNER:12=light_blue_banner BANNER:13=magenta_banner BANNER:14=orange_banner BANNER:15=white_banner BANNER:1=red_banner "
            + "BANNER:2=green_banner BANNER:3=brown_banner BANNER:4=blue_banner BANNER:5=purple_banner BANNER:6=cyan_banner BANNER:7=light_gray_banner "
            + "BANNER:8=gray_banner BANNER:9=pink_banner BANNER=black_banner BARRIER=barrier BEDROCK=bedrock BOTROOT=weeping_vines "
            + "BUCKET_OF_FROGSPAWN=tadpole_bucket CACTUS_FLOWER=cactus_flower CANE_KNOT=kelp CARROT_ZEST=fire_coral CORNUCOPIA=nautilus_shell DESIGNER_COFFEE_BEANS=beetroot_seeds "
            + "DRAGON_EGG=dragon_egg ENCHANTED_BONE_BLOCK=bone_block ENCHANTED_BOOKSHELF=bookshelf ENCHANTED_FIG_LOG=stripped_spruce_log! ENCHANTED_HELIX_LOG=stripped_mangrove_log ENCHANTED_HONEYCOMB=honeycomb "
            + "ENCHANTED_HONEYCOMB_BLOCK=honeycomb_block ENCHANTED_MANGROVE_LOG=mangrove_log! ENDER_PORTAL_FRAME=end_portal_frame FIG_LOG=stripped_spruce_log! FLORAL_GELATIN=honey_bottle FROGS_SPIRIT_SCROLL=writable_book "
            + "FUMING_POTATO_BOOK=written_book! GAME_BREAKER=tnt HELIX_LOG=stripped_mangrove_log HONEYCOMB=honeycomb IMPLOSION_SCROLL=writable_book INFINITE_SUPERBOOM_TNT=tnt "
            + "ISLAND_NPC=wandering_trader_spawn_egg! JACOBS_PARTICIPATION_MEDAL=mangrove_hanging_sign JADE_POWER_SCROLL=writable_book JALAPENO_BOOK=knowledge_book! JASPER_POWER_SCROLL=writable_book LARGE_SCAFFOLDING=scaffolding! "
            + "LM_EGG_BOOTS=frog_spawn_egg! LM_EGG_CAP=witch_spawn_egg! LM_EGG_CHEST=warden_spawn_egg! LM_EGG_LEGS=cave_spider_spawn_egg! MANGROVE_LOG=mangrove_log! MEDIUM_SCAFFOLDING=scaffolding! "
            + "MELON_JUICE=beetroot_soup MOUND_OF_SEAGRASS=seagrass OMEGA_EGG=ghast_spawn_egg OPAL_POWER_SCROLL=writable_book PERSONAL_COMPACTOR_4000=dropper PERSONAL_COMPACTOR_5000=dropper "
            + "PERSONAL_COMPACTOR_6000=dropper PERSONAL_COMPACTOR_7000=dropper PERSONAL_COMPACTOR_COMBAT_4000=crafter PERSONAL_COMPACTOR_FARMING_4000=crafter PERSONAL_COMPACTOR_FISHING_4000=crafter PERSONAL_COMPACTOR_FORAGING_4000=crafter "
            + "PERSONAL_COMPACTOR_HUSBANDRY_4000=crafter PERSONAL_COMPACTOR_MINING_4000=crafter PERSONAL_DELETOR_4000=dispenser PERSONAL_DELETOR_5000=dispenser PERSONAL_DELETOR_6000=dispenser PERSONAL_DELETOR_7000=dispenser "
            + "POIGNANT_CARROT_BAIT=orange_candle POIGNANT_LUCKY_CLOVER=big_dripleaf QUALITY_MAP=map RED_CLAW_EGG=mooshroom_spawn_egg RUBY_POWER_SCROLL=writable_book SALTED_SUNFLOWER_SEEDS=yellow_bundle "
            + "SAM_ASSISTANT=rabbit_spawn_egg! SAPPHIRE_POWER_SCROLL=writable_book SHADOW_WARP_SCROLL=writable_book SUPER_EGG=turtle_egg TINY_SCAFFOLDING=scaffolding! TOPAZ_POWER_SCROLL=writable_book "
            + "TRAINING_DUMMY=iron_golem_spawn_egg! ULTIMATE_WITHER_SCROLL=writable_book VIBRANT_CORAL=tube_coral! VINYL_BEETLE=music_disc_mellohi VINYL_BUZZIN_BEATS=music_disc_ward VINYL_CICADA_SYMPHONY=music_disc_blocks "
            + "VINYL_CRICKET_CHOIR=music_disc_chirp VINYL_DYNAMITES=music_disc_strad VINYL_EARTHWORM_ENSEMBLE=music_disc_mall VINYL_FIREFLY=music_disc_pigstep VINYL_IMAGINE_DRAGONFLIES=music_disc_relic VINYL_PRAY_FOR_ME=music_disc_creator "
            + "VINYL_PRETTY_FLY=music_disc_stal VINYL_RODENT_REVOLUTION=music_disc_13 VINYL_SLOW_AND_GROOVY=music_disc_far VINYL_WINGS_OF_HARMONY=music_disc_wait WITHER_SHIELD_SCROLL=writable_book";

    /** The 1.8 numeric ids that are only a placed block, never an item a player can hold, so the decoder's barrier
     *  stand-in is right for them: water and lava (8-11), the bed block (26), piston head and moving piston (34, 36), double
     *  slabs (43, 125, 181), fire (51), redstone wire (55), crops and stems (59, 104, 105, 115, 127, 141, 142), lit furnace
     *  (62), sign blocks (63, 68), door blocks (64, 71, 193-197), lit redstone ore (74), unlit redstone torch (75), the
     *  sugar cane block (83), portals (90, 119), the cake block (92), repeater and comparator blocks (93, 94, 149, 150),
     *  brewing stand and cauldron blocks (117, 118), lit redstone lamp (124), tripwire (132), the flower pot and skull
     *  blocks (140, 144), banner blocks (176, 177), the inverted daylight sensor (178); 426 is not an id in 1.8.9.
     *  Everything else in the 1.8.9 table must resolve. */
    static final Set<Integer> NO_ITEM = Set.of(8, 9, 10, 11, 26, 34, 36, 43, 51, 55, 59, 62, 63, 64, 68, 71, 74, 75, 83, 90, 92, 93,
            94, 104, 105, 115, 117, 118, 119, 124, 125, 127, 132, 140, 141, 142, 144, 149, 150, 176, 177, 178, 181, 193, 194, 195,
            196, 197, 426);

    static void register(Session s) {
        MenuSuite.test(s, "1128-logic-pv-item-looks", PvItems1128Cases::looks);
    }

    /** One entry of Hypixel's blob: 1.8 id and damage, the item_model component ("" = none) and the SkyBlock id. */
    private static CompoundTag entry(int id, int damage, String model, String skyblockId) {
        CompoundTag t = new CompoundTag();
        t.putShort("id", (short) id);
        t.putByte("Count", (byte) 1);
        t.putShort("Damage", (short) damage);
        CompoundTag tag = new CompoundTag();
        if (skyblockId != null) {
            CompoundTag extra = new CompoundTag();
            extra.putString("id", skyblockId);
            tag.put("ExtraAttributes", extra);
            CompoundTag display = new CompoundTag();
            display.putString("Name", "§6" + skyblockId);
            tag.put("display", display);
        }
        t.put("tag", tag);
        if (!model.isEmpty()) {
            CompoundTag components = new CompoundTag();
            components.putString("minecraft:item_model", model);
            components.putString("minecraft:tooltip_style", "hypixel_skyblock:legendary");
            t.put("components", components);
        }
        return t;
    }

    private static String b64(List<CompoundTag> entries) throws Exception {
        ListTag list = new ListTag();
        list.addAll(entries);
        CompoundTag root = new CompoundTag();
        root.put("i", list);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        NbtIo.writeCompressed(root, out);
        return Base64.getEncoder().encodeToString(out.toByteArray());
    }

    /** What a stack draws as: its item model id. */
    private static String look(ItemStack stack) {
        Identifier model = stack.get(DataComponents.ITEM_MODEL);
        return model == null ? "none" : model.toString();
    }

    private static boolean fallback(ItemStack stack) {
        return stack.is(Items.BARRIER) || "minecraft:paper".equals(look(stack))
                || stack.is(Items.PLAYER_HEAD) && stack.get(DataComponents.PROFILE) == null && "minecraft:player_head".equals(look(stack));
    }

    static void looks(Session c) throws Exception {
        List<String> bad = new ArrayList<>(); // every finding, so one run shows all of them
        // ---- 1. the viewer's own decode of a profile's inventory blob ------------------------------------------------
        // name -> {1.8 id, damage, item_model, expected look}
        Map<String, Object[]> want = new LinkedHashMap<>();
        want.put("INFINITE_SUPERBOOM_TNT", new Object[]{339, 0, "minecraft:tnt", "tnt"});
        want.put("SUPERBOOM_TNT", new Object[]{339, 0, "hypixel_skyblock:item/uncategorized/superboom_tnt", "tnt"});
        want.put("OLD_SUPERBOOM_TNT", new Object[]{46, 0, "", "tnt"});
        want.put("PERSONAL_COMPACTOR_7000", new Object[]{339, 0, "minecraft:dropper", "dropper"});
        want.put("LARGE_SCAFFOLDING", new Object[]{397, 3, "minecraft:scaffolding", "scaffolding"});
        want.put("S_STONE", new Object[]{1, 0, "", "stone"});
        want.put("S_GRASS", new Object[]{2, 0, "", "grass_block"});
        want.put("S_PODZOL", new Object[]{3, 2, "", "podzol"});
        want.put("S_COBBLE", new Object[]{4, 0, "", "cobblestone"});
        want.put("S_SPRUCE_LOG", new Object[]{17, 1, "", "spruce_log"});
        want.put("S_RED_WOOL", new Object[]{35, 14, "", "red_wool"});
        want.put("S_POPPY", new Object[]{38, 0, "", "poppy"});
        want.put("S_STONE_SLAB", new Object[]{44, 0, "", "smooth_stone_slab"});
        want.put("S_CHEST", new Object[]{54, 0, "", "chest"});
        want.put("S_WORKBENCH", new Object[]{58, 0, "", "crafting_table"});
        want.put("S_SNOW_LAYER", new Object[]{78, 0, "", "snow"});
        want.put("S_SNOW_BLOCK", new Object[]{80, 0, "", "snow_block"});
        want.put("S_RED_GLASS", new Object[]{95, 14, "", "red_stained_glass"});
        want.put("S_MELON_BLOCK", new Object[]{103, 0, "", "melon"});
        want.put("S_NETHER_BRICKS", new Object[]{112, 0, "", "nether_bricks"});
        want.put("S_COBBLE_WALL", new Object[]{139, 0, "", "cobblestone_wall"});
        want.put("S_QUARTZ_BLOCK", new Object[]{155, 0, "", "quartz_block"});
        want.put("S_LIGHT_BLUE_CLAY", new Object[]{159, 3, "", "light_blue_terracotta"});
        want.put("S_ACACIA_LOG", new Object[]{162, 0, "", "acacia_log"});
        want.put("S_SLIME_BLOCK", new Object[]{165, 0, "", "slime_block"});
        want.put("S_HAY", new Object[]{170, 0, "", "hay_block"});
        want.put("S_SUNFLOWER", new Object[]{175, 0, "", "sunflower"});
        want.put("S_GOLDEN_APPLE", new Object[]{322, 1, "", "enchanted_golden_apple"});
        want.put("S_SIGN", new Object[]{323, 0, "", "oak_sign"});
        want.put("S_BOAT", new Object[]{333, 0, "", "oak_boat"});
        want.put("S_PUFFERFISH", new Object[]{349, 3, "", "pufferfish"});
        want.put("S_COCOA", new Object[]{351, 3, "", "cocoa_beans"});
        want.put("S_LAPIS", new Object[]{351, 4, "", "lapis_lazuli"});
        want.put("S_MELON_SLICE", new Object[]{360, 0, "", "melon_slice"});
        want.put("S_CREEPER_EGG", new Object[]{383, 50, "", "creeper_spawn_egg"});
        want.put("S_NETHER_BRICK", new Object[]{405, 0, "", "nether_brick"});
        want.put("S_RECORD_13", new Object[]{2256, 0, "", "music_disc_13"});
        want.put("S_DIAMOND_SWORD", new Object[]{276, 37, "", "diamond_sword"});
        // ids 1.8 added, which vanilla's own numeric table (it ends with 1.7) does not hold
        want.put("S_PRISMARINE", new Object[]{168, 0, "", "prismarine"});
        want.put("S_SEA_LANTERN", new Object[]{169, 0, "", "sea_lantern"});
        want.put("S_RED_SANDSTONE", new Object[]{179, 0, "", "red_sandstone"});
        want.put("S_SPRUCE_FENCE", new Object[]{188, 0, "", "spruce_fence"});
        want.put("S_PRISMARINE_SHARD", new Object[]{409, 0, "", "prismarine_shard"});
        want.put("S_RABBIT_FOOT", new Object[]{414, 0, "", "rabbit_foot"});
        want.put("S_ARMOR_STAND", new Object[]{416, 0, "", "armor_stand"});
        want.put("S_HORSE_ARMOR", new Object[]{417, 0, "", "iron_horse_armor"});
        want.put("S_NAME_TAG", new Object[]{421, 0, "", "name_tag"});
        want.put("S_MUTTON", new Object[]{423, 0, "", "mutton"});
        want.put("S_WHITE_BANNER", new Object[]{425, 15, "", "white_banner"});
        want.put("S_SPRUCE_DOOR", new Object[]{427, 0, "", "spruce_door"});
        List<CompoundTag> entries = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : want.entrySet()) {
            entries.add(entry((Integer) e.getValue()[0], (Integer) e.getValue()[1], (String) e.getValue()[2], e.getKey()));
        }
        String profile = "{\"success\":true,\"profiles\":[{\"profile_id\":\"p1\",\"cute_name\":\"Grapes\",\"selected\":true,"
                + "\"members\":{\"0000000000000000000000000000" + "01b8\":{\"currencies\":{\"coin_purse\":1000},"
                + "\"inventory\":{\"inv_contents\":{\"type\":0,\"data\":\"" + b64(entries) + "\"}}}}}]}";
        Object parsed = c.onClient(mc -> ((List<?>) Mod.staticCall("profileviewer.data.SbProfile", "parseAll",
                JsonParser.parseString(profile).getAsJsonObject(), ID)).get(0));
        Object inventories = ((CompletableFuture<?>) Mod.call(parsed, "inventories")).get(30, TimeUnit.SECONDS);
        List<?> slots = (List<?>) Mod.call(inventories, "inventory");
        Map<String, ItemStack> byId = new LinkedHashMap<>();
        for (Object o : slots) {
            ItemStack st = (ItemStack) o;
            if (!st.isEmpty()) {
                byId.put((String) Mod.staticCall(LEGACY, "skyblockId", st), st);
            }
        }
        chk(bad, byId.size() == want.size(), "the viewer decoded " + byId.size() + " of the blob's " + want.size() + " items: " + byId.keySet());
        List<String> wrong = new ArrayList<>();
        for (Map.Entry<String, Object[]> e : want.entrySet()) {
            ItemStack st = byId.get(e.getKey());
            String got = st == null ? "missing" : look(st);
            if (!("minecraft:" + e.getValue()[3]).equals(got) || fallback(st)) {
                wrong.add(e.getKey() + " (1.8 id " + e.getValue()[0] + ":" + e.getValue()[1] + ") draws " + got + ", want " + e.getValue()[3]);
            }
        }
        c.note("viewer slots: " + want.size() + " items, " + wrong.size() + " wrong");
        chk(bad, wrong.isEmpty(), wrong.size() + " of " + want.size() + " inventory slots draw the wrong item: " + wrong);
        ItemStack infini = byId.get("INFINITE_SUPERBOOM_TNT");
        chk(bad, infini != null && infini.is(Items.TNT) && infini.get(DataComponents.CUSTOM_NAME) != null
                        && infini.get(DataComponents.CUSTOM_NAME).getString().contains("INFINITE_SUPERBOOM_TNT"),
                "InfiniBoom TNT is not a TNT stack carrying its own name: " + infini);

        // ---- 2. every catalog item Hypixel gives a vanilla model -----------------------------------------------------
        List<String> modelWrong = new ArrayList<>();
        List<String> catalogWrong = new ArrayList<>();
        int models = 0;
        JsonArray catalog = new JsonArray();
        for (String row : VANILLA_MODELS.split(" ")) {
            boolean paper = !row.endsWith("!");
            String sbId = row.substring(0, row.indexOf('='));
            String model = "minecraft:" + row.substring(row.indexOf('=') + 1).replace("!", "");
            Item named = BuiltInRegistries.ITEM.getOptional(Identifier.parse(model)).orElse(null);
            if (named == null || named == Items.AIR) {
                c.note("this version has no item " + model + " (" + sbId + "): skipped");
                continue;
            }
            models++;
            CompoundTag tag = entry(paper ? 339 : 397, paper ? 0 : 3, model, sbId);
            ItemStack st = (ItemStack) Mod.staticCall(LEGACY, "fromLegacyTag", tag);
            if (!st.is(named) || !model.equals(look(st))) {
                modelWrong.add(sbId + " draws " + look(st) + ", want " + model);
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", sbId);
            item.addProperty("name", sbId);
            item.addProperty("material", paper ? "PAPER" : "SKULL_ITEM");
            item.addProperty("item_model", model);
            catalog.add(item);
        }
        c.note("vanilla-model catalog items: " + models + ", decoded wrong " + modelWrong.size());
        chk(bad, models >= 100, "only " + models + " vanilla-model catalog items were checked");
        chk(bad, modelWrong.isEmpty(), modelWrong.size() + " of " + models + " items Hypixel draws with a vanilla model decode to something else: " + modelWrong);
        List<?> parsedCatalog = c.onClient(mc -> (List<?>) Mod.staticCall("itembrowser.SkyblockItemRepository", "parseHypixelItems", catalog));
        chk(bad, parsedCatalog.size() == models, "the catalog parsed " + parsedCatalog.size() + " of " + models + " rows");
        for (Object entry : parsedCatalog) {
            ItemStack st = (ItemStack) Mod.staticCall("itembrowser.SkyblockItemStackFactory", "build", entry);
            String model = (String) Mod.call(entry, "itemModel");
            if (!model.equals(look(st)) || st.is(Items.PAPER)) {
                catalogWrong.add(Mod.call(entry, "id") + " draws " + look(st) + ", want " + model);
            }
        }
        chk(bad, catalogWrong.isEmpty(), catalogWrong.size() + " of " + models + " catalog stacks (Item Browser, AH, the viewer's stand-in rescue) do not draw their vanilla model: " + catalogWrong);

        // ---- 3. the whole 1.8.9 id table -----------------------------------------------------------------------------
        int[] counts = new int[3]; // ids in the table, id:damage pairs tried, pairs left as the stand-in
        Set<Integer> left = new TreeSet<>();
        List<String> leftNames = new ArrayList<>();
        for (int id = 1; id <= 2267; id++) {
            if (id > 197 && id < 256 || id > 431 && id < 2256) {
                continue; // 1.8.9 has blocks 1-197, items 256-431 and the records 2256-2267
            }
            String name = String.valueOf(ItemIdFix.getItem(id));
            counts[0]++;
            for (int damage = 0; damage < 16; damage++) {
                counts[1]++;
                CompoundTag tag = entry(id, damage, "", null);
                ItemStack st = (ItemStack) Mod.staticCall(LEGACY, "fromLegacyTag", tag);
                if (st.isEmpty() || st.is(Items.BARRIER) && id != 166) {
                    counts[2]++;
                    if (left.add(id)) {
                        leftNames.add(id + " " + name);
                    }
                }
            }
        }
        c.note("1.8.9 id table: " + counts[0] + " ids, " + counts[1] + " id:damage pairs, " + counts[2] + " pairs on " + left.size()
                + " ids left as the stand-in: " + leftNames);
        chk(bad, counts[0] == 385, counts[0] + " ids were tried, want all 385 of 1.8.9");
        Set<Integer> unexpected = new TreeSet<>(left);
        unexpected.removeAll(NO_ITEM);
        chk(bad, unexpected.isEmpty(), unexpected.size() + " 1.8 item ids fall back to the stand-in though they are real items: " + unexpected
                + " (all left: " + leftNames + ")");
        Set<Integer> stale = new TreeSet<>(NO_ITEM);
        stale.removeAll(left);
        chk(bad, stale.isEmpty(), "NO_ITEM names ids that do resolve now, take them out: " + stale);
        c.check(bad.isEmpty(), bad.size() + " finding(s): " + String.join(" || ", bad));
    }

    private static void chk(List<String> bad, boolean ok, String message) {
        if (!ok) {
            bad.add(message);
        }
    }
}
