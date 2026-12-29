package dev.testkit.gametest.menu;

import com.mojang.datafixers.DataFixerUpper;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.TreeSet;

/**
 * datafixer-firstuse-1223: killer560's F4 boss stood still for 593 ms (12-13, 2:34:37 PM) in the frame that first drew the
 * Spirit Bow: Pack Disabler looked its 1.8 item name up through vanilla's data fixer, whose rules cost about a second of
 * CPU, 800 MB of garbage and 206 MB kept until the game closes.
 * <ol>
 *   <li>1223-logic-item-names-no-fixer: the look of every SkyBlock id Pack Disabler knows, catalog and Bazaar style Bukkit
 *       names and Hypixel's numeric blobs all resolve to the right item, and the fixer has built no rule that starts at
 *       1.8's data version. Every modern name in the mod's own table is an item of this version (a rename in a new
 *       Minecraft version shows up here: edit that line of legacy_items.properties).</li>
 * </ol>
 */
final class LegacyNames1223Cases {

    private LegacyNames1223Cases() {
    }

    private static final String LOOKS = "packdisabler.ItemLooks", LEGACY = "profileviewer.item.LegacyItems";
    private static final String TABLE = "/assets/killer560smod/skyblock/legacy_items.properties";
    /** 1.8's item data, times ten as the fixer keys its rules. */
    private static final int VERSION_1_8 = 990;

    /** SkyBlock ids whose look was only a 1.8 name, with the item drawn for them. */
    private static final Map<String, String> LOOK = Map.of("BOSS_SPIRIT_BOW", "bow", "STARRED_TERMINATOR", "bow",
            "GIANTS_EYE_SWORD", "iron_sword");
    /** Bukkit material and durability (Hypixel's catalog) = modern item. */
    private static final String BUKKIT = "INK_SACK:4=lapis_lazuli INK_SACK:0=ink_sac INK_SACK:3=cocoa_beans WOOL:14=red_wool "
            + "SKULL_ITEM:1=wither_skeleton_skull COOKED_FISH:1=cooked_salmon RAW_FISH:3=pufferfish LOG_2:1=dark_oak_log "
            + "STAINED_CLAY:11=blue_terracotta GOLD_SWORD:0=golden_sword WOOD_AXE:0=wooden_axe MELON:0=melon_slice "
            + "STEP:0=smooth_stone_slab DOUBLE_PLANT:4=rose_bush RED_ROSE:2=allium DIAMOND_SPADE:0=diamond_shovel BANNER:15=white_banner "
            + "BED:0=red_bed SIGN:0=oak_sign FIREWORK:0=firework_rocket ENDER_PEARL:0=ender_pearl";
    /** 1.8 number and damage (Hypixel's inventory blobs) = modern item; 351 and 276 from vanilla's old table, 409 and 425 are 1.8's own. */
    private static final String NUMBERS = "351:4=lapis_lazuli 276:0=diamond_sword 276:900=diamond_sword 261:12=bow 383:54=zombie_spawn_egg "
            + "350:1=cooked_salmon 397:3=player_head 409:0=prismarine_shard 425:1=red_banner 160:14=red_stained_glass_pane 322:1=enchanted_golden_apple "
            + "2:0=grass_block 162:1=dark_oak_log 175:5=peony 2256:0=music_disc_13";

    static void register(Session s) {
        MenuSuite.test(s, "1223-logic-item-names-no-fixer", LegacyNames1223Cases::names);
    }

    private static String id(Item item) {
        return item == null ? "none" : BuiltInRegistries.ITEM.getKey(item).getPath();
    }

    /** The from-version (times ten) of every rule the game's data fixer has built since the client started. */
    private static TreeSet<Long> fixerRules() {
        DataFixerUpper fixer = (DataFixerUpper) DataFixers.getDataFixer();
        TreeSet<Long> from = new TreeSet<>();
        for (long key : ((Long2ObjectMap<?>) Mod.field(fixer, "rules")).keySet().toLongArray()) {
            from.add(key >> 32);
        }
        return from;
    }

    static void names(Session c) throws Exception {
        List<String> bad = new ArrayList<>();
        int[] resolved = new int[1];
        c.onClient(mc -> {
            ((Map<?, ?>) Mod.staticField(LOOKS, "MODEL_CACHE")).clear(); // answers of an earlier case would hide the lookups
            Mod.staticCall(LOOKS, "ensureLoaded");
            for (Object row : ((Map<?, ?>) Mod.staticField(LOOKS, "rows")).keySet()) {
                Object model = Mod.staticCall(LOOKS, "modelFor", (String) row);
                resolved[0] += model == null ? 0 : 1;
                String want = LOOK.get((String) row);
                if (want != null && !("minecraft:" + want).equals(String.valueOf(model))) {
                    bad.add(row + " looks like " + model + ", want " + want);
                }
            }
            for (String row : BUKKIT.split(" ")) {
                String[] p = row.split("[:=]");
                String got = id((Item) Mod.staticCall("profileviewer.item.ItemIcons", "bukkitItem", p[0], Integer.parseInt(p[1])));
                if (!got.equals(p[2])) bad.add("Bukkit " + p[0] + ":" + p[1] + " is " + got + ", want " + p[2]);
            }
            for (String row : NUMBERS.split(" ")) {
                String[] p = row.split("[:=]");
                CompoundTag tag = new CompoundTag();
                tag.putShort("id", Short.parseShort(p[0]));
                tag.putByte("Count", (byte) 1);
                tag.putShort("Damage", Short.parseShort(p[1]));
                String got = id(((ItemStack) Mod.staticCall(LEGACY, "fromLegacyTag", tag)).getItem());
                if (!got.equals(p[2])) bad.add("number " + p[0] + ":" + p[1] + " is " + got + ", want " + p[2]);
            }
            return null;
        });
        c.note("looks resolved: " + resolved[0]);
        c.check(resolved[0] > 2500, "only " + resolved[0] + " SkyBlock ids got a look: the lookups did not run");
        TreeSet<Long> rules = fixerRules();
        c.note("data fixer rules built, by data version times ten: " + rules);
        if (rules.contains((long) VERSION_1_8)) {
            bad.add("an item name lookup built the data fixer's rules for 1.8 (a freeze of half a second and 206 MB kept)");
        }
        try (InputStream in = Mod.cls(LEGACY).getResourceAsStream(TABLE)) {
            if (in == null) {
                bad.add("no table of 1.8 item names in the jar");
            } else {
                Properties table = new Properties();
                table.load(in);
                List<String> gone = new ArrayList<>();
                for (String key : table.stringPropertyNames()) {
                    String name = table.getProperty(key);
                    boolean number = Character.isDigit(key.charAt(0)); // a 1.8 name, itself renamed by another row or not
                    Identifier modern = Identifier.parse(number ? table.getProperty(name, name) : name);
                    if (BuiltInRegistries.ITEM.getOptional(modern).isEmpty()) gone.add(key + "=" + name);
                }
                c.note("table rows: " + table.size() + ", not an item of this version: " + gone);
                if (table.size() < 600 || !gone.isEmpty()) bad.add(gone.size() + " of " + table.size() + " table rows name no item: " + gone);
            }
        }
        c.check(bad.isEmpty(), bad.size() + " finding(s): " + String.join(" || ", bad));
    }
}
