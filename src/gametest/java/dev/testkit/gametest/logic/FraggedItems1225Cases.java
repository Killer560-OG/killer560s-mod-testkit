package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * 1225-logic-fragged-items: Hypixel gives a fragged item its own id, {@code STARRED_} before the plain one, and the same
 * name (its item list has 58). Every feature that knows an item by its id treats both as the same item: here each is asked
 * with the plain id, the fragged id and an item it must refuse, through the feature's own method. The stacks carry an id and
 * no lore, so nothing but the id can answer.
 */
final class FraggedItems1225Cases {

    private FraggedItems1225Cases() {
    }

    private static final String BOWS = "trajectories.Shortbows";
    private static final String AB = "abilitycooldown.ItemAbility";

    static void fragged(LogicCase c) {
        bows(c);
        abilities(c);
        prices(c);
        hotbar(c);
    }

    private static void bows(LogicCase c) {
        for (String id : new String[]{"TERMINATOR", "STARRED_TERMINATOR"}) {
            c.eq(id + " is a Terminator", true, Mod.staticCall(BOWS, "isTerminator", bow(id)));
            c.eq(id + " is a shortbow", true, Mod.staticCall(BOWS, "isShortbow", bow(id)));
            c.eq(id + " shoots 3 arrows", 3, Mod.staticCall(BOWS, "arrowCount", bow(id)));
        }
        // "No Shortbow Swing" asks by id alone. These are Hypixel's shortbows whose id does not say so, and both spellings of one.
        for (String id : new String[]{"JUJU_SHORTBOW", "ITEM_SPIRIT_BOW", "STARRED_ITEM_SPIRIT_BOW", "MACHINE_GUN_BOW",
                "MOSQUITO_BOW", "STARRED_MOSQUITO_BOW", "SCORPION_BOW", "STARRED_TERMINATOR"}) {
            c.eq(id + " is a shortbow by its id", true, Mod.staticCall(BOWS, "isShortbowId", bow(id)));
        }
        for (String id : new String[]{"LAST_BREATH", "STARRED_LAST_BREATH", "SULPHUR_BOW", "STARRED_VENOMS_TOUCH"}) {
            c.eq(id + " is no shortbow", false, Mod.staticCall(BOWS, "isShortbow", bow(id)));
            c.eq(id + " is no Terminator", false, Mod.staticCall(BOWS, "isTerminator", bow(id)));
        }
        c.eq("an empty hand is no shortbow", false, Mod.staticCall(BOWS, "isShortbow", ItemStack.EMPTY));
    }

    private static void abilities(LogicCase c) {
        String[][] same = {{"ATOMSPLIT_KATANA", "ATOMSPLIT_KATANA"}, {"ATOMSPLIT_KATANA", "STARRED_ATOMSPLIT_KATANA"},
                {"ICE_SPRAY_WAND", "ICE_SPRAY_WAND"}, {"ICE_SPRAY_WAND", "STARRED_ICE_SPRAY_WAND"},
                {"SHADOW_FURY", "SHADOW_FURY"}, {"SHADOW_FURY", "STARRED_SHADOW_FURY"},
                {"GYROKINETIC_WAND_LEFT", "GYROKINETIC_WAND"}};
        for (String[] s : same) {
            c.eq(s[1] + " has the ability " + s[0], true, Mod.call(Mod.enumValue(AB, s[0]), "matchesItem", s[1]));
        }
        c.eq("STARRED_BAT_WAND is no Shadow Fury", false,
                Mod.call(Mod.enumValue(AB, "SHADOW_FURY"), "matchesItem", "STARRED_BAT_WAND"));
    }

    private static void prices(LogicCase c) {
        for (String id : new String[]{"BONZO_MASK", "STARRED_BONZO_MASK"}) {
            ItemStack s = stack(Items.PLAYER_HEAD, id);
            c.eq(id + " in the item value tooltip", "BONZO_MASK", Mod.staticCall("itembrowser.SkyblockItemValue", "extractId", s));
            c.eq(id + " as armor to dye", "BONZO_MASK", Mod.staticCall("armourdye.ArmourDye", "identityOf", s));
            c.eq(id + " as a route's item", "BONZO_MASK", Mod.staticCall("autoroutes.ItemIdentity", "of", s));
        }
        c.eq("LAST_BREATH's own sound", true, Mod.staticCall("sounddisabler.SoundDisabler", "isLastBreath", bow("LAST_BREATH")));
        c.eq("STARRED_LAST_BREATH's own sound", true,
                Mod.staticCall("sounddisabler.SoundDisabler", "isLastBreath", bow("STARRED_LAST_BREATH")));
        c.eq("STARRED_TERMINATOR is no Last Breath", false,
                Mod.staticCall("sounddisabler.SoundDisabler", "isLastBreath", bow("STARRED_TERMINATOR")));
        ItemStack staff = stack(Items.BLAZE_ROD, "STARRED_BONZO_STAFF");
        c.eq("STARRED_BONZO_STAFF's own sound", true, Mod.staticCall("sounddisabler.SoundDisabler", "isBonzoStaff", staff));
        if (Mod.has("roomsim.SimItems")) {
            // A loadout saved from the real hotbar holds the ids found there.
            for (String id : new String[]{"BAT_WAND", "STARRED_BAT_WAND"}) {
                ItemStack built = (ItemStack) Mod.staticCall("roomsim.SimItems", "build", id);
                c.eq("the sim's item for " + id, "BAT_WAND", Mod.staticCall("util.ItemNbt", "skyblockId", built));
            }
            c.eq("no sim item for an id it has none for", true,
                    ((ItemStack) Mod.staticCall("roomsim.SimItems", "build", "STARRED_STING")).isEmpty());
        }
        if (Mod.has("bloodcamp.BloodWeapon")) {
            c.eq("STARRED_ICE_SPRAY_WAND is held for its ability", true,
                    Mod.staticCall("bloodcamp.BloodWeapon", "isUtility", stack(Items.STICK, "STARRED_ICE_SPRAY_WAND")));
            c.eq("STARRED_MIDAS_SWORD is a weapon", false,
                    Mod.staticCall("bloodcamp.BloodWeapon", "isUtility", stack(Items.GOLDEN_SWORD, "STARRED_MIDAS_SWORD")));
        }
    }

    /** The features that look through the hotbar, on the client's own one (put back after). */
    private static void hotbar(LogicCase c) {
        var player = Minecraft.getInstance().player;
        Inventory inv = player.getInventory();
        int selected = inv.getSelectedSlot();
        ItemStack[] before = new ItemStack[9];
        for (int i = 0; i < 9; i++) {
            before[i] = inv.getItem(i);
        }
        try {
            String find = "findHotbarSlotById";
            for (String id : new String[]{"TERMINATOR", "STARRED_TERMINATOR"}) {
                bar(inv, "HYPERION", "JUJU_SHORTBOW", null, id);
                c.eq("Auto Blaze shoots three arrows with " + id, true,
                        Mod.staticCall("autopuzzles.AutoPuzzleUtil", "hasTerminator", player));
                for (String saved : new String[]{"TERMINATOR", "STARRED_TERMINATOR"}) {
                    c.eq("an AP3 Use node saved with " + saved + " finds " + id, 3,
                            Mod.staticCall("autoroutes.ItemIdentity", find, player, new String[]{saved}));
                }
                c.eq("an AP3 Use node saved with LAST_BREATH does not find " + id, -1,
                        Mod.staticCall("autoroutes.ItemIdentity", find, player, new String[]{"LAST_BREATH"}));
            }
            bar(inv, "HYPERION", "JUJU_SHORTBOW", null, "STARRED_LAST_BREATH");
            c.eq("one arrow without a Terminator", false, Mod.staticCall("autopuzzles.AutoPuzzleUtil", "hasTerminator", player));

            // A door is clicked with an item whose right click does nothing: slot 8 here, every other one has an ability.
            for (String id : new String[]{"TERMINATOR", "STARRED_TERMINATOR", "LAST_BREATH", "STARRED_LAST_BREATH", "BAT_WAND",
                    "STARRED_BAT_WAND", "STARRED_ICE_SPRAY_WAND", "STARRED_BONZO_STAFF"}) {
                bar(inv, id, "HYPERION", "ASPECT_OF_THE_VOID", "SUPERBOOM_TNT", "DUNGEONBREAKER", "JUJU_SHORTBOW", "SKYBLOCK_MENU",
                        "SPRING_BOOTS", "SHADOW_ASSASSIN_HELMET");
                inv.setSelectedSlot(0);
                c.eq("the slot to click a door with while " + id + " is held", 8,
                        Mod.staticCall("autosecret.WitherDoorOpener", "quietSlot", player));
            }
        } finally {
            for (int i = 0; i < 9; i++) {
                inv.setItem(i, before[i]);
            }
            inv.setSelectedSlot(selected);
        }
    }

    private static void bar(Inventory inv, String... ids) {
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, i < ids.length && ids[i] != null ? bow(ids[i]) : ItemStack.EMPTY);
        }
    }

    private static ItemStack bow(String id) { return stack(Items.BOW, id); }

    private static ItemStack stack(Item item, String id) {
        ItemStack s = new ItemStack(item);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }
}
