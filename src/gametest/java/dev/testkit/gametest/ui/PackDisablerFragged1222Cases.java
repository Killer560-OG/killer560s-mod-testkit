package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import com.google.gson.JsonObject;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 1222-ui-pack-disabler-fragged (mod packdisabler-fragged-1222): a fragged (STARRED_) item draws what the item it was
 * made from draws, in every state.
 * <ul>
 *   <li>The Heartfire and Heartmaw Daggers, plain and fragged, draw their attuned sword (gold, diamond) and their
 *       plain one otherwise; the Atomsplit Katana, plain and fragged, is a diamond sword, a gold one while its ability
 *       cools down, and a diamond sword again after.</li>
 *   <li>Every fragged row of the item table carries its base item's look (the Atomsplit Katana was a blaze rod, the
 *       Terminator had lost its glint), and every fragged item on a pack model draws what its base item draws. The
 *       Vengeful Monarch Gloves keep the head of their own.</li>
 *   <li>A menu's picture of these items (Hypixel's model, no SkyBlock id) gets the old look too: a model shared by a
 *       plain and a fragged item, or by rows spelled differently (Spirit Bow, the rods), names one look again.</li>
 *   <li>OFF leaves a fragged item alone.</li>
 * </ul>
 */
final class PackDisablerFragged1222Cases {

    private static final String HP = "hypixel_skyblock:item/";
    private static final String KATANA = HP + "slayer/enderman/weapons/katanas/atomsplit_katana";
    private static final String[] LOOK_KEYS = {"s", "i", "l", "e", "k", "g"};

    private PackDisablerFragged1222Cases() {
    }

    /** A SkyBlock stack with one more number in its custom data ({@code key} null: the id alone). */
    private static ItemStack stack(Item base, String id, String model, String key, int value) {
        ItemStack s = PackDisablerCases.skyblockStack(base, id, model);
        if (key != null) {
            CompoundTag tag = new CompoundTag();
            tag.putString("id", id);
            tag.putInt(key, value);
            s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return s;
    }

    private static String look(JsonObject row) {
        StringBuilder sb = new StringBuilder();
        for (String k : LOOK_KEYS) {
            if (row.has(k)) {
                sb.append(k).append('=').append(row.get(k).getAsString()).append(' ');
            }
        }
        return sb.toString().trim();
    }

    static void run(UiCase c) {
        boolean old = c.onClient(mc -> PackDisablerCases.savedEnabled());
        try {
            PackDisablerCases.setEnabled(c, true);
            List<String> wrong = new ArrayList<>();

            // The daggers by attunement: {id, item Hypixel sends, model, td_attune_mode (-1 none), the sword drawn}.
            String fire = HP + "slayer/blaze/swords/pyrochaos_dagger";
            String maw = HP + "slayer/blaze/swords/deathripper_dagger";
            Object[][] daggers = {
                    {"HEARTFIRE_DAGGER", Items.STONE_SWORD, fire, -1, Items.STONE_SWORD},
                    {"HEARTFIRE_DAGGER", Items.STONE_SWORD, fire, 0, Items.STONE_SWORD},
                    {"HEARTFIRE_DAGGER", Items.STONE_SWORD, fire, 1, Items.GOLDEN_SWORD},
                    {"HEARTMAW_DAGGER", Items.IRON_SWORD, maw, -1, Items.IRON_SWORD},
                    {"HEARTMAW_DAGGER", Items.IRON_SWORD, maw, 2, Items.IRON_SWORD},
                    {"HEARTMAW_DAGGER", Items.IRON_SWORD, maw, 3, Items.DIAMOND_SWORD}};
            int attuned = 0;
            for (Object[] d : daggers) {
                int mode = (Integer) d[3];
                String want = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack((Item) d[4])));
                for (String id : new String[]{(String) d[0], "STARRED_" + d[0]}) {
                    String got = c.onClient(mc -> PackDisablerCases.drawn(mc,
                            stack((Item) d[1], id, (String) d[2], mode < 0 ? null : "td_attune_mode", mode)));
                    c.note(id + " attune " + mode + " -> " + got + " (want " + want + ")");
                    if (!got.equals(want)) {
                        wrong.add(id + " with td_attune_mode " + mode + " drew " + got + ", expected " + want);
                    } else if (d[4] != d[1]) {
                        attuned++;
                    }
                }
            }

            // The katana: Hypixel sends a blaze rod; it was a diamond sword, a gold one while the ability cools down.
            String diamond = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack(Items.DIAMOND_SWORD)));
            String gold = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack(Items.GOLDEN_SWORD)));
            int cooled = 0;
            for (String id : new String[]{"ATOMSPLIT_KATANA", "STARRED_ATOMSPLIT_KATANA"}) {
                ItemStack katana = PackDisablerCases.skyblockStack(Items.BLAZE_ROD, id, KATANA);
                String ready = c.onClient(mc -> PackDisablerCases.drawn(mc, katana));
                String cooling = c.onClient(mc -> {
                    mc.player.getCooldowns().addCooldown(katana, 3);
                    return mc.player.getCooldowns().isOnCooldown(katana) ? PackDisablerCases.drawn(mc, katana) : "(no cooldown)";
                });
                c.ticks(8);
                String after = c.onClient(mc -> {
                    var cooldowns = mc.player.getCooldowns();
                    boolean still = cooldowns.isOnCooldown(katana);
                    // Never leave a cooldown on blaze rods for the next case.
                    cooldowns.removeCooldown(cooldowns.getCooldownGroup(katana));
                    return still ? "(still cooling)" : PackDisablerCases.drawn(mc, katana);
                });
                c.note(id + " -> " + ready + ", cooling down " + cooling + ", after " + after);
                if (!ready.equals(diamond) || !cooling.equals(gold) || !after.equals(diamond)) {
                    wrong.add(id + " drew " + ready + " / cooling down " + cooling + " / after " + after + ", expected "
                            + diamond + " / " + gold + " / " + diamond);
                } else {
                    cooled++;
                }
            }
            c.check(wrong.isEmpty(), wrong.size() + " state looks are wrong: " + wrong);
            c.check(attuned == 4 && cooled == 2, "only " + attuned + " attuned daggers and " + cooled + " katanas were drawn");

            // The table: a fragged row carries its base item's look, and draws it.
            JsonObject items = c.onClient(mc -> PackDisabler028Cases.table());
            int rows = 0;
            int drawnAlike = 0;
            for (Map.Entry<String, com.google.gson.JsonElement> e : items.entrySet()) {
                String id = e.getKey();
                if (!id.startsWith("STARRED_") || !items.has(id.substring(8))) {
                    continue;
                }
                rows++;
                JsonObject row = e.getValue().getAsJsonObject();
                JsonObject base = items.getAsJsonObject(id.substring(8));
                boolean own = id.equals("STARRED_VENGEFUL_MONARCH_GLOVES");
                if (own != !look(row).equals(look(base))) {
                    wrong.add(id + " row is [" + look(row) + "], its base item's [" + look(base) + "]");
                }
                if (row.has("m") && base.has("m") && !own) {
                    String got = c.onClient(mc -> PackDisablerCases.drawn(mc, PackDisablerCases.skyblockStack(Items.PAPER, id,
                            row.get("m").getAsString())));
                    String want = c.onClient(mc -> PackDisablerCases.drawn(mc, PackDisablerCases.skyblockStack(Items.PAPER,
                            id.substring(8), base.get("m").getAsString())));
                    if (!got.equals(want) || got.equals(PackDisablerCases.MISSINGNO) || got.equals("minecraft:item/paper")) {
                        wrong.add(id + " drew " + got + ", its base item " + want);
                    } else {
                        drawnAlike++;
                    }
                }
            }
            c.note(rows + " fragged rows with a base row, " + drawnAlike + " drawn like their base item; wrong: " + wrong);
            c.check(wrong.isEmpty(), wrong.size() + " fragged rows differ from their base item: " + wrong);
            c.check(rows >= 30 && drawnAlike >= 29, "only " + rows + " fragged rows read and " + drawnAlike + " drawn");
            String fraggedKatana = c.onClient(mc -> PackDisablerCases.drawn(mc,
                    PackDisablerCases.skyblockStack(Items.BLAZE_ROD, "STARRED_ATOMSPLIT_KATANA", KATANA)));
            String blazeRod = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack(Items.BLAZE_ROD)));
            c.check(fraggedKatana.equals(diamond) && !fraggedKatana.equals(blazeRod),
                    "the fragged Atomsplit Katana drew " + fraggedKatana + " (a blaze rod is " + blazeRod + ")");
            boolean glint = c.onClient(mc -> (Boolean) Mod.call(Mod.staticCall("packdisabler.ItemLooks", "get",
                    "STARRED_TERMINATOR"), "glint"));
            c.check(glint, "the fragged Terminator's row has no glint");

            // A menu's picture: Hypixel's model and a name, no SkyBlock id. {model, the old item}.
            Object[][] menu = {
                    {fire, Items.STONE_SWORD}, {maw, Items.IRON_SWORD}, {KATANA, Items.DIAMOND_SWORD},
                    {HP + "slayer/enderman/weapons/terminator", Items.BOW},
                    {HP + "slayer/spider/weapons/mosquito_shortbow", Items.BOW},
                    {HP + "slayer/spider/weapons/sting", Items.IRON_SWORD},
                    {HP + "slayer/wolf/weapons/pooch_sword", Items.GOLDEN_SWORD},
                    {HP + "slayer/zombie/weapons/halberd_of_the_shredded", Items.DIAMOND_SWORD},
                    {HP + "island_relevant/dungeons/spirit_shortbow", Items.BOW},
                    {HP + "fishing/rod/broken_rod", Items.FISHING_ROD}};
            for (Object[] m : menu) {
                String model = (String) m[0];
                String want = c.onClient(mc -> PackDisablerCases.drawn(mc, new ItemStack((Item) m[1])));
                String got = c.onClient(mc -> PackDisablerCases.drawn(mc, PackDisablerCases.menuStack(Items.PAPER, model, "Menu Item")));
                boolean shared = PackDisablerCases.sharedModel(c, model);
                c.note("menu " + model.substring(HP.length()) + " -> " + got + (shared ? " (names no single look)" : ""));
                if (shared || !got.equals(want)) {
                    wrong.add(model.substring(HP.length()) + " in a menu drew " + got + ", expected " + want);
                }
            }
            c.check(wrong.isEmpty(), wrong.size() + " menu pictures kept Hypixel's model: " + wrong);

            PackDisablerCases.setEnabled(c, false);
            ItemStack katana = PackDisablerCases.skyblockStack(Items.BLAZE_ROD, "STARRED_ATOMSPLIT_KATANA", KATANA);
            String off = c.onClient(mc -> PackDisablerCases.drawn(mc, katana));
            String plain = c.onClient(mc -> PackDisablerCases.unloaded(mc, katana));
            c.note("OFF: STARRED_ATOMSPLIT_KATANA -> " + off + " (unloaded " + plain + ")");
            c.check(off.equals(plain) && !off.equals(diamond), "with the setting OFF the fragged katana drew " + off);
        } finally {
            c.onClient(mc -> {
                Mod.call(Mod.cfg("packdisabler.PackDisablerConfig"), "setEnabled", old);
                return null;
            });
        }
    }
}
