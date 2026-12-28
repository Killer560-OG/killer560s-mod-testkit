package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

/**
 * 1225-logic-pet-star: the Pets menu puts a star before a favorite pet's name. The Pet Wheel's scan, the price key, the
 * Auction House key, Wiki Lookup's page and the rarity read from the name are the same with and without it.
 */
final class PetStar1225Cases {

    private PetStar1225Cases() {
    }

    private static ItemStack pet(boolean star) {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "PET");
        tag.putString("uuid", "12250000-1225-4225-8225-122500000001");
        tag.putString("petInfo", "{\"type\":\"ENDER_DRAGON\",\"tier\":\"LEGENDARY\",\"exp\":30000000.0}");
        ItemStack s = new ItemStack(Items.PLAYER_HEAD);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.empty()
                .append(Component.literal(star ? "⭐ " : "").withStyle(ChatFormatting.YELLOW))
                .append(Component.literal("[Lvl 100] ").withStyle(ChatFormatting.GRAY))
                .append(Component.literal("Ender Dragon").withStyle(ChatFormatting.GOLD)));
        return s;
    }

    static void star(LogicCase c) throws Exception {
        for (boolean star : new boolean[]{false, true}) {
            String which = star ? "favorite: " : "plain: ";
            ItemStack s = pet(star);
            String name = s.getHoverName().getString();
            c.check(which + "setup, the shown name", name.equals((star ? "⭐ " : "") + "[Lvl 100] Ender Dragon"), name);
            CompoundTag tag = s.get(DataComponents.CUSTOM_DATA).copyTag();
            Object e = Mod.staticCall("petwheel.PetsMenuScanner", "scanSlot", s);
            if (c.check(which + "the Pet Wheel reads the pet", e != null)) {
                c.check(which + "Pet Wheel name", "Ender Dragon".equals(Mod.call(e, "name")), "" + Mod.call(e, "name"));
                c.check(which + "Pet Wheel level", Integer.valueOf(100).equals(Mod.call(e, "level")), "" + Mod.call(e, "level"));
            }
            is(c, which + "price key", "LVL_100_LEGENDARY_ENDER_DRAGON", Mod.staticCall("pricetooltip.ItemKeys", "priceKey", tag, name));
            is(c, which + "Auction House key", "PET_ENDER_DRAGON_LEGENDARY_L100",
                    Mod.staticCall("ahflip.AhItemKey", "petKey", tag.getStringOr("petInfo", ""), name));
            is(c, which + "wiki page", "Ender Dragon Pet", Mod.staticCall("qol.WikiLookupFeature", "searchTerm", s));
            is(c, which + "rarity from the name", "LEGENDARY",
                    Mod.staticCall("itemrarity.ItemRarityFeature", "fromPetName", s.getHoverName()));
        }
    }

    private static void is(LogicCase c, String label, String want, Object got) {
        String g = got instanceof Enum<?> e ? e.name() : String.valueOf(got);
        c.check(label + " is " + want, want.equals(g), g);
    }
}
