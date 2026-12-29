package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.compat.McCompat;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.inventory.Slot;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Missing Enchants (missingench-1118): a real stack with SkyBlock custom data and a rarity line, its tooltip read through
 * {@code Screen.getTooltipFromItem} with Shift forced up and down. Logic: Sharpness sword lists Smite and Bane of Arthropods,
 * never Knockback, never an ultimate, never a conflicting enchant (First Strike held: no Triple-Strike; Life Steal held: no Drain or
 * Mana Steal), below-max list only when asked. UI: OFF unchanged, hint only without Shift, section only with Shift, an unknown item
 * type, an enchanted book and a plain item get nothing. Without Shift nothing at all is added.
 *
 * <p>{@code 1210-missingench-hover} (mefix-1210): the owner's own item shapes, hovered in the real inventory through the container
 * tooltip path with Enchant Colors, Item Quality and Price Tooltip on beside it. All of them must show on one tooltip, once each.
 */
final class MissingEnch1118Cases {

    private static final String CFG = "missingenchants.MissingEnchantsConfig";
    private static final String FEATURE = "missingenchants.MissingEnchantsFeature";

    private MissingEnch1118Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1118-missingench-logic", MissingEnch1118Cases::logic);
        MenuSuite.test(s, "1118-missingench-tooltip", MissingEnch1118Cases::tooltip);
        MenuSuite.test(s, "1210-missingench-hover", MissingEnch1118Cases::hover);
        MenuSuite.test(s, "1213-missingench-key", MissingEnch1118Cases::showKey);
    }

    private static String stack(String id, String enchants, String rarityLine) {
        return "minecraft:stick[custom_data={id:\"" + id + "\",enchantments:{" + enchants + "}},lore=[{text:\"Damage: +100\",color:\"gray\","
                + "italic:false},{text:\"\"},{text:\"" + rarityLine + "\",color:\"gold\",bold:true,italic:false}]]";
    }

    private static ItemStack give(Session c, String stack) {
        c.hx().give(0, stack);
        c.waitUntil("test stack in slot 0", mc -> !mc.player.getInventory().getItem(0).isEmpty(), 60);
        c.ctx().waitTicks(2);
        return c.onClient(mc -> mc.player.getInventory().getItem(0));
    }

    /** The tooltip lines with Shift forced to {@code shift}. */
    private static List<String> tip(Session c, ItemStack stack, boolean shift) {
        return c.onClient(mc -> {
            Mod.setField(FEATURE, "shiftForTest", shift);
            Mod.staticCall(FEATURE, "clearCache");
            List<String> out = new ArrayList<>();
            for (Component line : Screen.getTooltipFromItem(mc, stack)) {
                out.add(line.getString());
            }
            return out;
        });
    }

    /** The text after the "Missing Enchants" header up to the next blank line, or "" when there is no section. */
    private static String section(List<String> tip, String header) {
        int i = tip.indexOf(header);
        if (i < 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int j = i + 1; j < tip.size() && !tip.get(j).isEmpty(); j++) {
            sb.append(tip.get(j)).append(", ");
        }
        return sb.toString();
    }

    private static boolean has(String section, String name) {
        for (String s : section.split(", ")) {
            if (s.equals(name)) {
                return true;
            }
        }
        return false;
    }

    static void logic(Session c) throws Exception {
        c.onClient(mc -> Mod.staticCall(FEATURE, "loadNow")); // the tooltip path loads the data on a worker thread
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "BelowMax", false);
            ItemStack sword = give(c, stack("HYPERION", "sharpness:5,critical:5,ultimate_wise:5,first_strike:4,life_steal:3", "LEGENDARY DUNGEON SWORD"));
            List<String> t = tip(c, sword, true);
            String miss = section(t, "Missing Enchants");
            c.check(!miss.isEmpty(), "no Missing Enchants section on a sword: " + t);
            c.check(has(miss, "Smite") && has(miss, "Bane of Arthropods"), "Smite and Bane of Arthropods must be listed beside Sharpness: " + miss);
            c.check(has(miss, "Looting") && has(miss, "Vampirism"), "ordinary missing enchants not listed: " + miss);
            c.check(!has(miss, "Knockback"), "Knockback must never be listed: " + miss);
            c.check(!has(miss, "Sharpness") && !has(miss, "Critical"), "an enchant the item has was listed: " + miss);
            c.check(!has(miss, "Triple-Strike"), "Triple-Strike conflicts with First Strike: " + miss);
            c.check(!has(miss, "Mana Steal"), "Mana Steal conflicts with Life Steal: " + miss);
            c.check(has(miss, "Drain"), "Drain no longer conflicts with Life Steal: " + miss);
            c.check(!has(miss, "Luck") && !has(miss, "Divine Gift"), "an enchant that left the game was listed: " + miss);
            c.check(!miss.toLowerCase().contains("soul eater") && !miss.toLowerCase().contains("chimera") && !miss.toLowerCase().contains("ultimate"),
                    "an ultimate was listed: " + miss);
            c.check(section(t, "Below Max Level").isEmpty(), "below-max list shown while its switch is off: " + t);
            // below max on: Sharpness V is under its true top level, the ultimate is never listed there
            c.ctx().runOnClient(mc -> Mod.with(CFG, "BelowMax", true));
            List<String> t2 = tip(c, sword, true);
            String below = section(t2, "Below Max Level");
            c.check(below.contains("Sharpness 5 -> "), "Sharpness 5 not in the below-max list: " + t2);
            c.check(!below.toLowerCase().contains("wise"), "an ultimate was in the below-max list: " + below);
            // a Triple-Strike-free item with none of First Strike: Triple-Strike is listed
            ItemStack plain = give(c, stack("ASPECT_OF_THE_END", "sharpness:5", "RARE SWORD"));
            String m3 = section(tip(c, plain, true), "Missing Enchants");
            c.check(has(m3, "Triple-Strike") && has(m3, "First Strike"), "no conflict held, both strikes should be listed: " + m3);
            c.note("missingench logic: sword lists " + miss.split(", ").length + " missing (Smite, Bane, Looting yes; Knockback, Triple-Strike, Drain, ultimates no); below max: " + below);
        } finally {
            Mod.setField(FEATURE, "shiftForTest", null);
            ItemCases.clear(c, 0);
        }
    }

    static void tooltip(Session c) throws Exception {
        c.onClient(mc -> Mod.staticCall(FEATURE, "loadNow")); // the tooltip path loads the data on a worker thread
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", false).set(CFG, "BelowMax", false);
            ItemStack sword = give(c, stack("HYPERION", "sharpness:5", "LEGENDARY DUNGEON SWORD"));
            List<String> off = tip(c, sword, true);
            c.check(section(off, "Missing Enchants").isEmpty(), "OFF changed the tooltip: " + off);
            c.ctx().runOnClient(mc -> Mod.with(CFG, "Enabled", true));
            List<String> up = tip(c, sword, false);
            c.check(up.equals(off), "something was added with Shift up: " + up);
            List<String> down = tip(c, sword, true);
            c.check(!section(down, "Missing Enchants").isEmpty(), "section missing with Shift down: " + down);
            c.check(down.size() > off.size() + 2, "section added no lines: " + down.size() + " vs " + off.size());
            // nothing for a book, an item type with no enchants, or a plain item
            ItemStack book = give(c, stack("ENCHANTED_BOOK", "sharpness:6", "RARE"));
            c.check(tip(c, book, true).equals(tip(c, book, false)), "a book got a section or hint");
            ItemStack misc = give(c, stack("SOME_ORB", "", "EPIC REFORGE STONE"));
            c.check(section(tip(c, misc, true), "Missing Enchants").isEmpty(), "an unenchantable type got a section");
            ItemStack vanilla = give(c, "minecraft:stick");
            c.check(section(tip(c, vanilla, true), "Missing Enchants").isEmpty(), "a plain item got a section");
            c.note("missingench tooltip: OFF " + off.size() + " lines, the same with Shift up, " + down.size() + " lines with Shift down");
        } finally {
            Mod.setField(FEATURE, "shiftForTest", null);
            ItemCases.clear(c, 0);
        }
    }

    /** The tooltip lines read with the real keys ({@code shiftForTest} null). */
    private static boolean shows(Session c, ItemStack stack) {
        c.ctx().waitTicks(3);
        return c.onClient(mc -> Screen.getTooltipFromItem(mc, stack).stream().anyMatch(l -> l.getString().equals("Missing Enchants")));
    }

    private static boolean showsHolding(Session c, ItemStack stack, int glfw) {
        c.ctx().getInput().holdKey(dev.testkit.compat.McKeys.nat(glfw));
        try {
            return shows(c, stack);
        } finally {
            c.ctx().getInput().releaseKey(dev.testkit.compat.McKeys.nat(glfw));
        }
    }

    /** What the card's Show Key row stores for {@code code}, through the tab's own capture. */
    private static int bind(Session c, int code) {
        return c.onClient(mc -> {
            try {
                Object tab = Class.forName("com.killer560.hub.gui.tab.MissingEnchantsTab").getConstructor().newInstance();
                Mod.call(tab, "onKeyCaptured", code);
                Object cfg = Mod.staticCall(CFG, "getInstance");
                Mod.staticCall(CFG, "load"); // saved: a restart reads the same key
                Object again = Mod.staticCall(CFG, "getInstance");
                int kept = (Integer) Mod.call(again, "getKeyCode");
                return kept == (Integer) Mod.call(cfg, "getKeyCode") ? kept : Integer.MIN_VALUE;
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("no Show Key row on the Missing Enchants card: " + e);
            }
        });
    }

    /** missing-enchants-key: the Show Key (default either Shift, any key or mouse button, cleared = always), with a screen open. */
    static void showKey(Session c) throws Exception {
        final int lshift = 340, rshift = 344, k = 75, mouse4 = -103, none = -1;
        c.onClient(mc -> Mod.staticCall(FEATURE, "loadNow"));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "BelowMax", false).set(CFG, "KeyCode", lshift);
            Mod.setField(FEATURE, "shiftForTest", null);
            ItemStack sword = give(c, stack("HYPERION", "sharpness:5", "LEGENDARY DUNGEON SWORD"));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
            c.waitUntil("inventory open", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
            c.check(!shows(c, sword), "default: section shown with nothing held");
            c.check(showsHolding(c, sword, lshift), "default: Left Shift does not show it");
            c.check(showsHolding(c, sword, rshift), "default: Right Shift does not show it");

            c.check(bind(c, k) == k, "K was not stored and saved");
            c.check(!showsHolding(c, sword, lshift), "bound to K: Shift still shows it");
            c.check(showsHolding(c, sword, k), "bound to K: holding K does not show it");
            c.check(!shows(c, sword), "bound to K: shown after K was released");

            c.check(bind(c, mouse4) == mouse4, "Mouse 4 was not stored and saved");
            c.check(!shows(c, sword), "bound to Mouse 4: shown with nothing held");
            c.ctx().getInput().holdMouse(dev.testkit.compat.McKeys.mouse(3));
            try {
                c.check(shows(c, sword), "bound to Mouse 4: holding it does not show it");
            } finally {
                c.ctx().getInput().releaseMouse(dev.testkit.compat.McKeys.mouse(3));
            }

            c.check(bind(c, none) == none, "a cleared key was not stored and saved");
            c.check(shows(c, sword), "cleared: not shown with nothing held");

            c.check(bind(c, rshift) == lshift, "Right Shift must be stored as Shift (either)");
            c.check(!shows(c, sword), "back on Shift: shown with nothing held");
            c.check(showsHolding(c, sword, rshift), "back on Shift: Right Shift does not show it");
            c.note("missingench key: Shift (either), K, Mouse 4 and cleared all read with the inventory open");
        } finally {
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            ItemCases.clear(c, 0);
        }
    }

    private static String part(String text, String color, String extra) {
        return "{text:\"" + text + "\",color:\"" + color + "\",italic:false" + extra + "}";
    }

    private static String line(String... parts) {
        return "{text:\"\",italic:false,extra:[" + String.join(",", parts) + "]}";
    }

    /** A helmet as Hypixel sends it (lore copied from the owner's session): enchant lines in lore, obfuscated marks round the rarity. */
    private static String helmet(String id) {
        return "minecraft:leather_helmet[custom_data={id:\"" + id + "\",baseStatBoostPercentage:48,item_tier:7,"
                + "enchantments:{ultimate_refrigerate:1,growth:5,protection:5,rejuvenate:5}},lore=["
                + line(part("Gear Score: ", "gray", ""), part("465", "light_purple", "")) + ","
                + line(part("Health: ", "gray", ""), part("+75", "red", "")) + ",\"\","
                + line(part("Refrigerate I", "light_purple", ",bold:true"), part(", ", "blue", ""), part("Growth V, Protection V", "blue", "")) + ","
                + line(part("Rejuvenate V", "blue", "")) + ",\"\","
                + line(part("a", "gold", ",bold:true,obfuscated:true"), part(" LEGENDARY DUNGEON HELMET ", "gold", ",bold:true"),
                        part("a", "gold", ",bold:true,obfuscated:true")) + "]]";
    }

    /** What a hover over hotbar slot 0 shows in the open inventory. */
    private static List<String> hovered(Session c, boolean shift) {
        c.ctx().runOnClient(mc -> {
            Mod.setField(FEATURE, "shiftForTest", shift);
            PriceTooltipCases.shift(shift);
        });
        c.ctx().waitTicks(3);
        return c.onClient(mc -> {
            AbstractContainerScreen<?> scr = (AbstractContainerScreen<?>) McCompat.screen(mc);
            @SuppressWarnings("unchecked")
            List<Component> l = (List<Component>) Mod.call(scr, "getTooltipFromContainerItem", scr.getMenu().slots.get(36).getItem());
            List<String> out = new ArrayList<>();
            l.forEach(x -> out.add(x.getString()));
            return out;
        });
    }

    private static long count(List<String> tip, String start) {
        return tip.stream().filter(t -> t.startsWith(start)).count();
    }

    static void hover(Session c) throws Exception {
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c); PriceTooltipCases.Fake fake = PriceTooltipCases.loadPrices(c, cfg)) {
            cfg.set(CFG, "Enabled", true).set(CFG, "BelowMax", true);
            cfg.set("enchantcolors.EnchantColorsConfig", "Enabled", true);
            cfg.set("dungeonqol.DungeonQolConfig", "ItemQuality", true);
            // no loadNow here: the game's own path loads the data on its first hover
            for (String id : new String[]{"WITHER_GOGGLES", "HYPERION"}) {
                ItemCases.clear(c, 0);
                give(c, helmet(id));
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
                c.waitUntil("inventory open", mc -> McCompat.screen(mc) instanceof InventoryScreen, 40);
                c.ctx().waitTicks(3);
                double[] at = c.onClient(mc -> {
                    AbstractContainerScreen<?> scr = (AbstractContainerScreen<?>) McCompat.screen(mc);
                    Slot slot = scr.getMenu().slots.get(36);
                    double scale = mc.getWindow().getScreenWidth() / (double) scr.width;
                    return new double[]{((Integer) Mod.field(scr, "leftPos") + slot.x + 8) * scale,
                            ((Integer) Mod.field(scr, "topPos") + slot.y + 8) * scale};
                });
                c.ctx().getInput().setCursorPos(at[0], at[1]);
                c.ctx().waitTicks(10);
                List<String> down = hovered(c, true);
                c.note(id + " Shift held: " + down);
                String miss = section(down, "Missing Enchants");
                c.check(count(down, "Missing Enchants") == 1, id + ": Missing Enchants not shown exactly once with Shift held: " + down);
                c.check(has(miss, "Aqua Affinity") && !has(miss, "Growth"), id + ": wrong enchants listed: " + miss);
                c.check(count(down, "Below Max Level") == 1, id + ": no below-max list: " + down);
                c.check(count(down, "Item Quality: ") == 1, id + ": Item Quality not shown exactly once beside Enchant Colors: " + down);
                if (id.equals("HYPERION")) {
                    c.check(count(down, "§eLowest BIN Price") == 1, "price lines not shown exactly once beside Enchant Colors: " + down);
                }
                c.ctx().takeScreenshot("1210-missingench-" + id.toLowerCase() + "-shift");
                List<String> up = hovered(c, false);
                c.check(up.stream().noneMatch(t -> t.toLowerCase().contains("missing enchants") || t.startsWith("Below Max Level")),
                        id + ": Missing Enchants shows without Shift: " + up);
                c.check(count(up, "Item Quality: ") == 1, id + ": Item Quality gone without Shift: " + up);
                c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            }
        } finally {
            Mod.setField(FEATURE, "shiftForTest", null);
            PriceTooltipCases.shift(null);
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            ItemCases.clear(c, 0);
        }
    }
}
