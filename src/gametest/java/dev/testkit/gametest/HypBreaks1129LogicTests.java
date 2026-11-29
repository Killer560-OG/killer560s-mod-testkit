package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * mod hyp-breaks-1129 (SkyBlock 0.27.x text changes the mod had not followed).
 * <ul>
 *   <li>1129-logic-hyp-bagtitle: the Accessory Bag titles "(1/6) Accessory Bag" and the old "Accessory Bag (1/2)" give their
 *       page and count, the Rift's plain "Accessory Bag" and other menus give null.</li>
 *   <li>1129-logic-hyp-enchants: looting_new reads as Looting in Luck Detector, Enchant Colors and Missing Enchants; the new
 *       Butcher has a color range and a Slot Text abbreviation; the old looting id still counts.</li>
 *   <li>1129-logic-hyp-abilityline: every sim item's "Ability:" lore line has ONE space before its activation.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class HypBreaks1129LogicTests implements FabricClientGameTest {

    private static final String BAG = "1129-logic-hyp-bagtitle";
    private static final String ENCH = "1129-logic-hyp-enchants";
    private static final String LINE = "1129-logic-hyp-abilityline";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        if (!Scenario.skip(BAG)) row(BAG, bag(), failed);
        if (!Scenario.skip(ENCH)) row(ENCH, ench(), failed);
        if (!Scenario.skip(LINE)) row(LINE, line(), failed);
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void row(String name, List<String> problems, List<String> failed) {
        for (String p : problems) {
            System.out.println("[" + name + "] FAIL: " + p);
        }
        boolean pass = problems.isEmpty();
        dev.testkit.harness.Report.caseStarted(name);
        dev.testkit.harness.Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (logic)",
                pass ? "ok" : String.join("; ", problems), List.of(), List.of());
        dev.testkit.harness.SuiteVerdict.finished(name);
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL"));
        if (!pass) {
            failed.add(name);
        }
    }

    private static void page(List<String> p, String title, int[] want) {
        int[] got = (int[]) Mod.staticCall("accadvisor.AccessoryAdvisor", "page", title);
        boolean ok = want == null ? got == null : got != null && got.length == 2 && got[0] == want[0] && got[1] == want[1];
        if (!ok) {
            p.add("page(\"" + title + "\") = " + (got == null ? "null" : got[0] + "/" + got[1]) + ", expected "
                    + (want == null ? "null" : want[0] + "/" + want[1]));
        }
    }

    private static List<String> bag() {
        List<String> p = new ArrayList<>();
        page(p, "(1/6) Accessory Bag", new int[]{1, 6});
        page(p, "(6/6) Accessory Bag", new int[]{6, 6});
        page(p, "Accessory Bag (1/2)", new int[]{1, 2});
        page(p, "Accessory Bag (2/2)", new int[]{2, 2});
        page(p, "Accessory Bag", null);
        page(p, "(1/6) Accessory Bag Thaumaturgy", null);
        page(p, "Your Bags", null);
        return p;
    }

    private static int looting(String key, int level) throws Exception {
        CompoundTag ench = new CompoundTag();
        ench.putInt(key, level);
        CompoundTag tag = new CompoundTag();
        tag.put("enchantments", ench);
        ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        java.lang.reflect.Method m = Mod.cls("luck.LuckKills").getDeclaredMethod("looting", ItemStack.class);
        m.setAccessible(true);
        return (Integer) m.invoke(null, s);
    }

    @SuppressWarnings("unchecked")
    private static List<String> ench() {
        List<String> p = new ArrayList<>();
        try {
            if (looting("looting_new", 7) != 7) p.add("Luck Detector read looting_new 7 as " + looting("looting_new", 7));
            if (looting("looting", 5) != 5) p.add("Luck Detector read the old looting 5 as " + looting("looting", 5));
        } catch (Exception e) {
            p.add("LuckKills.looting threw " + e);
        }
        String lore = (String) Mod.staticCall("enchantcolors.EnchantColorsFeature", "loreName", "looting_new");
        if (!"looting".equals(lore)) p.add("loreName(looting_new) = " + lore + ", expected looting");
        Map<String, int[]> tiers = (Map<String, int[]>) Mod.field("enchantcolors.EnchantColorsDefaults", "TIERS");
        int[] looting = tiers.get("looting");
        if (looting == null || looting[1] != 7) p.add("Enchant Colors' Looting top is " + (looting == null ? "missing" : looting[1]) + ", expected 7");
        int[] butcher = tiers.get("butcher");
        if (butcher == null || butcher[1] != 6) p.add("Enchant Colors has no Butcher range (1-6): " + (butcher == null ? "missing" : butcher[1]));
        Map<String, String> abbr = (Map<String, String>) Mod.field("slottext.SlotTextFeature", "ABBREVIATIONS");
        if (!"LO".equals(abbr.get("looting_new"))) p.add("Slot Text has no looting_new abbreviation: " + abbr.get("looting_new"));
        if (abbr.get("butcher") == null) p.add("Slot Text has no butcher abbreviation");
        if (!"LO".equals(abbr.get("looting"))) p.add("Slot Text lost the old looting abbreviation");
        return p;
    }

    @SuppressWarnings("unchecked")
    private static List<String> line() {
        List<String> p = new ArrayList<>();
        Map<String, String[]> all = (Map<String, String[]>) Mod.field("roomsim.SimItemLore", "LORE");
        int seen = 0;
        for (Map.Entry<String, String[]> e : all.entrySet()) {
            for (String l : e.getValue()) {
                if (l.contains("Ability: ")) {
                    seen++;
                    if (l.contains("  ")) p.add(e.getKey() + " ability line has two spaces: " + l);
                }
            }
        }
        if (seen < 5) p.add("only " + seen + " ability lines found - the table was not read");
        return p;
    }
}
