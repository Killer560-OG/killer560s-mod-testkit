package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Item Compare (itemcompare-1211): two synthetic SkyBlock stacks, the tooltip read through {@code Screen.getTooltipFromItem}.
 * Armor is compared with the piece worn in its slot, a weapon with the item in the main hand. Checks the OFF tooltip is unchanged,
 * every differing stat shows with its sign, the verdict, nothing for the compared item itself, an accessory, or an empty slot.
 */
final class ItemCompare1211Cases {

    private static final String CFG = "itemcompare.ItemCompareConfig";
    private static final String FEATURE = "itemcompare.ItemCompareFeature";

    private ItemCompare1211Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1211-itemcompare-logic", ItemCompare1211Cases::logic);
    }

    private static String stack(String item, String id, String rarityLine, String... stats) {
        StringBuilder lore = new StringBuilder();
        for (String st : stats) {
            lore.append("{text:\"").append(st).append("\",color:\"gray\",italic:false},");
        }
        return "minecraft:" + item + "[custom_data={id:\"" + id + "\"},lore=[" + lore + "{text:\"\"},{text:\"" + rarityLine
                + "\",color:\"gold\",bold:true,italic:false}]]";
    }

    private static void give(Session c, int slot, String stack) {
        c.hx().give(slot, stack);
        c.waitUntil("stack in slot " + slot, mc -> !mc.player.getInventory().getItem(slot).isEmpty(), 60);
        c.ctx().waitTicks(2);
    }

    private static List<String> tip(Session c, int slot) {
        return c.onClient(mc -> {
            Mod.staticCall(FEATURE, "clearCache");
            List<String> out = new ArrayList<>();
            for (Component line : Screen.getTooltipFromItem(mc, mc.player.getInventory().getItem(slot))) {
                out.add(line.getString());
            }
            return out;
        });
    }

    static void logic(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", false);
            ItemCases.clear(c, 0);
            ItemCases.clear(c, 1);
            ItemCases.clear(c, 2);
            give(c, 0, stack("leather_helmet", "WORN_HELM", "EPIC DUNGEON HELMET", "Health: +50", "Defense: +40", "Strength: +10"));
            give(c, 1, stack("leather_helmet", "NEW_HELM", "LEGENDARY DUNGEON HELMET", "Health: +75", "Defense: +30", "Strength: +10", "Crit Chance: +5%"));
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                mc.player.setItemSlot(EquipmentSlot.HEAD, mc.player.getInventory().getItem(0).copy());
                return null;
            });
            List<String> off = tip(c, 1);
            c.check(off.stream().noneMatch(t -> t.startsWith("Compared to")), "OFF added a section: " + off);
            c.ctx().runOnClient(mc -> Mod.with(CFG, "Enabled", true));
            List<String> on = tip(c, 1);
            c.check(on.contains("Health: +25"), "Health difference +25 missing: " + on);
            c.check(on.contains("Defense: -10"), "Defense difference -10 missing: " + on);
            c.check(on.stream().filter(t -> t.equals("Crit Chance: +5%")).count() == 2, "stat only on the new piece missing: " + on);
            c.check(on.stream().anyMatch(t -> t.equals("Mixed: 2 up, 1 down")), "verdict missing: " + on);
            c.check(on.size() > off.size() + 4, "section added no lines: " + on.size() + " vs " + off.size());
            // the worn piece itself and a hover with an empty slot get nothing
            c.check(tip(c, 0).stream().noneMatch(t -> t.startsWith("Compared to")), "the worn piece compared with itself");
            c.onClient(mc -> {
                mc.player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                return null;
            });
            c.check(tip(c, 1).stream().noneMatch(t -> t.startsWith("Compared to")), "compared against an empty slot");
            // weapon against the held weapon, an accessory never
            ItemCases.clear(c, 0);
            ItemCases.clear(c, 1);
            give(c, 0, stack("iron_sword", "OLD_BLADE", "RARE SWORD", "Damage: +100", "Strength: +50"));
            give(c, 1, stack("diamond_sword", "NEW_BLADE", "LEGENDARY SWORD", "Damage: +100", "Strength: +20"));
            give(c, 2, stack("stick", "SOME_RING", "EPIC ACCESSORY", "Strength: +3"));
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            List<String> w = tip(c, 1);
            c.check(w.contains("Strength: -30") && w.stream().anyMatch(t -> t.equals("Worse: 1 stat down")), "weapon compare wrong: " + w);
            c.check(tip(c, 2).stream().noneMatch(t -> t.startsWith("Compared to")), "an accessory was compared");
            c.note("itemcompare: armor Mixed 2 up 1 down, weapon Worse 1 down, own piece / empty slot / accessory unchanged");
        } finally {
            for (int i = 0; i < 3; i++) {
                ItemCases.clear(c, i);
            }
            c.onClient(mc -> {
                mc.player.setItemSlot(EquipmentSlot.HEAD, ItemStack.EMPTY);
                return null;
            });
        }
    }
}
