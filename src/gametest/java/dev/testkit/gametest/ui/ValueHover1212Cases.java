package dev.testkit.gametest.ui;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * 1212-ui-valuehover (storagevalue-hover-1212): the real cursor over a row of a value list lights exactly that row's
 * slots - Chest Value (two stacks in one row, the Storage Overlay on too), Minion Value, Craft Cost and Croesus Chest
 * Profit - and nothing over the title or off the list.
 */
final class ValueHover1212Cases {

    private static final String CV = "chestvalue.ChestValue";
    private static final String CFG = "chestvalue.ChestValueConfig";
    private static final String CRAFT = "craftcost.CraftCost";
    private static final String HOVER = "hud.RowHover";
    private static final String OVERLAY = "storageoverlay.StorageOverlayConfig";

    private ValueHover1212Cases() {
    }

    private static ItemStack item(String id, String name, int count) {
        ItemStack s = new ItemStack(Items.PLAYER_HEAD, count);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    private static void open(UiCase c, String title, int rows, Map<Integer, ItemStack> items) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(rows * 9);
            items.forEach((i, s) -> box.setItem(i, s.copy()));
            ChestMenu menu = rows == 3 ? ChestMenu.threeRows(0, mc.player.getInventory(), box)
                    : ChestMenu.sixRows(0, mc.player.getInventory(), box);
            McCompat.setScreen(mc, new ContainerScreen(menu, mc.player.getInventory(), Component.literal(title)));
            return null;
        });
        c.ticks(8);
    }

    private static void close(UiCase c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ticks(2);
    }

    /** The real cursor to a GUI point, then a few frames. */
    private static void point(UiCase c, double x, double y) {
        double[] at = c.onClient(mc -> new double[]{
                x * mc.getWindow().getScreenWidth() / (double) mc.getWindow().getGuiScaledWidth(),
                y * mc.getWindow().getScreenHeight() / (double) mc.getWindow().getGuiScaledHeight()});
        c.ctx().getInput().setCursorPos(at[0], at[1]);
        c.ticks(5);
    }

    @SuppressWarnings("unchecked")
    private static List<Integer> lit(UiCase c) {
        return c.onClient(mc -> List.copyOf((List<Integer>) Mod.staticCall(HOVER, "slotsForTest")));
    }

    /** The middle of line {@code row} of a panel as drawn: Chest Value has 8 px pad, 11 px lines and a rule under the title. */
    private static List<Integer> panelRow(UiCase c, String id, int row) {
        double[] at = c.onClient(mc -> {
            Object e = Mod.staticCall("hud.HudElementRegistry", "byId", id);
            float scale = (Float) Mod.call(e, "drawnScale");
            return new double[]{(Integer) Mod.call(e, "drawnX") + 12 * scale,
                    (Integer) Mod.call(e, "drawnY") + (id.startsWith("chest_value") ? 8 + (row == 0 ? 0 : 7) + row * 11 + 5 : 4 + row * 10 + 5) * scale, scale};
        });
        c.note(id + " row " + row + " at " + java.util.Arrays.toString(at));
        point(c, at[0], at[1]);
        return lit(c);
    }

    private static List<Integer> valueRow(UiCase c, int row) {
        return panelRow(c, "chest_value_panel", row);
    }

    private static void expect(UiCase c, String what, List<Integer> got, Integer... want) {
        c.check(got.equals(List.of(want)), what + ": lit " + got + ", expected " + List.of(want));
    }

    private static void shot(UiCase c, String name) throws Exception {
        Path p = c.ctx().takeScreenshot(name);
        c.note("screenshot " + p.toAbsolutePath());
    }

    private static List<?> profitLines() {
        try {
            java.lang.reflect.Field f = Mod.cls("croesus.ChestProfitFeature").getDeclaredField("lastLines");
            f.setAccessible(true);
            return (List<?>) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void hover(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        Object craftCfg = Mod.cfg("craftcost.CraftCostConfig");
        Object croesus = Mod.cfg("croesus.CroesusConfig");
        Object overlay = Mod.cfg(OVERLAY);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        boolean wasMinions = (Boolean) Mod.call(cfg, "isMinions");
        boolean wasCraft = (Boolean) Mod.call(craftCfg, "isEnabled");
        boolean wasProfit = (Boolean) Mod.call(croesus, "isChestProfitEnabled");
        boolean wasOverlay = (Boolean) Mod.call(overlay, "isEnabled");
        Object wasSort = Mod.call(cfg, "getSort");
        int wasLines = (Integer) Mod.call(cfg, "getMaxLines");
        Class<?> price = Mod.cls("pricetooltip.PriceData");
        try {
            Mod.staticCall("pricetooltip.PriceData", "markStartedForTest");
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
            R.setStatic(price, "lowestBin", Map.of("ALPHA", 1000.0, "BETA", 250.0, "GAMMA", 1.0));
            R.setStatic(price, "bazaarSell", Map.of("ELB", 95999.9, "AEP", 11999.9, "TEP", 3999.9));
            R.setStatic(price, "bazaarBuy", Map.of("ELB", 100000.0, "AEP", 12500.0, "TEP", 4100.0));
            Mod.set(CFG, "setSort", Mod.enumValue(CFG + "$Sort", "VALUE"));
            Mod.set(CFG, "setMaxLines", 10);
            Mod.set(CFG, "setEnabled", true);
            Mod.set(CFG, "setMinions", true);
            Mod.set(OVERLAY, "setEnabled", false);

            // Rows: title, Alpha (slots 2 and 14), Beta (7), Gamma (20).
            Map<Integer, ItemStack> chest = Map.of(2, item("ALPHA", "Alpha", 3), 7, item("BETA", "Beta", 4),
                    14, item("ALPHA", "Alpha", 2), 20, item("GAMMA", "Gamma", 1));
            open(c, "Chest", 3, chest);
            expect(c, "Alpha row (two stacks)", valueRow(c, 1), 2, 14);
            shot(c, "storagevalue-hover-1212");
            expect(c, "Beta row", valueRow(c, 2), 7);
            expect(c, "Gamma row", valueRow(c, 3), 20);
            expect(c, "title row", valueRow(c, 0));
            valueRow(c, 1);
            point(c, 2, 2);
            expect(c, "cursor off the list", lit(c));
            close(c);

            // Storage page under the Storage Overlay: the hidden slots' cells in the grid light instead.
            Mod.set(OVERLAY, "setEnabled", true);
            open(c, "Ender Chest (1/9)", 6, Map.of(11, item("ALPHA", "Alpha", 3), 30, item("BETA", "Beta", 4),
                    31, item("ALPHA", "Alpha", 2)));
            expect(c, "Ender Chest Alpha row", panelRow(c, "chest_value_storage", 1), 11, 31);
            shot(c, "storagevalue-hover-1212-overlay");
            close(c);
            Mod.set(OVERLAY, "setEnabled", false);

            // Minion: title, storage (slot 30), Fuel (19).
            open(c, "Glowstone Minion III", 6, Map.of(19, item("BETA", "Lava", 1), 30, item("ALPHA", "Alpha", 3)));
            expect(c, "Minion storage row", valueRow(c, 1), 30);
            expect(c, "Minion Fuel row", valueRow(c, 2), 19);
            close(c);
            Mod.set(CFG, "setEnabled", false);

            // Craft Cost: the Lapis block row is the four grid slots holding it.
            Mod.set("craftcost.CraftCostConfig", "setEnabled", true);
            java.util.Map<Integer, ItemStack> recipe = new java.util.HashMap<>();
            for (int i : new int[]{10, 12, 28, 30}) {
                recipe.put(i, item("ELB", "Enchanted Lapis Lazuli Block", 8));
            }
            for (int i : new int[]{11, 19, 20, 21, 29}) {
                recipe.put(i, item("AEP", "Absolute Ender Pearl", 16));
            }
            recipe.put(25, item("TEP", "Tessellated Ender Pearl", 1));
            recipe.put(23, new ItemStack(Items.CRAFTING_TABLE));
            for (int i : new int[]{14, 15, 16, 22, 24}) {
                recipe.put(i, new ItemStack(Items.STICK));
            }
            open(c, "Tessellated Ender Pearl", 6, recipe);
            @SuppressWarnings("unchecked")
            List<int[]> rows = c.onClient(mc -> (List<int[]>) Mod.staticCall(CRAFT, "rowsForTest"));
            c.check(rows.size() > 2, "no Craft Cost panel: " + rows.size() + " rows");
            if (rows.size() > 2) {
                point(c, rows.get(1)[2] + 2, rows.get(1)[1]);
                expect(c, "Craft Cost first ingredient", lit(c), 10, 12, 28, 30);
                point(c, rows.get(2)[2] + 2, rows.get(2)[1]);
                expect(c, "Craft Cost second ingredient", lit(c), 11, 19, 20, 21, 29);
            }
            close(c);
            Mod.set("craftcost.CraftCostConfig", "setEnabled", false);

            // Croesus Chest Profit: the reward's row lights the reward's slot.
            Mod.set("croesus.CroesusConfig", "setChestProfitEnabled", true);
            ItemStack button = new ItemStack(Items.CHEST);
            button.set(DataComponents.CUSTOM_NAME, Component.literal("Open Reward Chest"));
            button.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Cost"),
                    Component.literal("2,000 Coins"))));
            ItemStack essence = new ItemStack(Items.PLAYER_HEAD);
            essence.set(DataComponents.CUSTOM_NAME, Component.literal("Undead Essence x10"));
            open(c, "Bedrock Chest", 6, Map.of(11, item("ALPHA", "Alpha", 1), 13, essence, 31, button));
            List<?> profit = c.onClient(mc -> profitLines());
            int at = -1;
            for (int i = 0; i < profit.size(); i++) {
                if (String.valueOf(profit.get(i)).contains("Alpha")) {
                    at = i;
                }
            }
            c.check(at > 0, "no Alpha line in Chest Profit: " + profit);
            if (at > 0) {
                expect(c, "Chest Profit reward row", panelRow(c, "croesus_profit_panel", at), 11);
                shot(c, "storagevalue-hover-1212-croesus");
            }
            close(c);
        } finally {
            close(c);
            Mod.set(CFG, "setEnabled", wasOn);
            Mod.set(CFG, "setMinions", wasMinions);
            Mod.set(CFG, "setSort", wasSort);
            Mod.set(CFG, "setMaxLines", wasLines);
            Mod.set("craftcost.CraftCostConfig", "setEnabled", wasCraft);
            Mod.set("croesus.CroesusConfig", "setChestProfitEnabled", wasProfit);
            Mod.set(OVERLAY, "setEnabled", wasOverlay);
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
        }
    }
}
