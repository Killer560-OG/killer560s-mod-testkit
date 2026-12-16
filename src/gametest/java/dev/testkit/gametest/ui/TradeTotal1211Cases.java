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

import java.util.List;
import java.util.Map;

/**
 * 1211-ui-tradetotal (tradetotal-1211): a fake six-row trade titled "You   Bob". Yours: Alpha 2 (1000 each) and a coin
 * button offering 1,500; theirs: Beta 1 (250), Gamma 3 (no price) and a coin button offering 2.5k. By hand: you give
 * 2000 + 1500 = 3500, you get 250 + 2500 = 2750, difference -750, 3 unpriced. Checks the switch off builds nothing, a
 * non-trade title builds nothing, the sums, the Difference switch, and a recompute only when a slot changes.
 */
final class TradeTotal1211Cases {

    private static final String CFG = "chestvalue.TradeTotalConfig";
    private static final String TT = "chestvalue.TradeTotal";

    private TradeTotal1211Cases() {
    }

    private static ItemStack item(String id, String name, int count) {
        ItemStack s = new ItemStack(Items.PLAYER_HEAD, count);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    private static ItemStack button(String name, String lore) {
        ItemStack s = new ItemStack(Items.GOLD_NUGGET);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        if (lore != null) {
            s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal(lore))));
        }
        return s;
    }

    static void open(UiCase c, String title) {
        c.onClient(mc -> {
            SimpleContainer box = new SimpleContainer(54);
            box.setItem(0, item("ALPHA", "Alpha", 2));
            box.setItem(5, item("BETA", "Beta", 1));
            box.setItem(14, item("GAMMA", "Gamma", 3));
            box.setItem(36, button("Coins transaction", "Total coins offered: 1,500"));
            box.setItem(41, button("Bob's coins offer: 2.5k coins", null));
            box.setItem(40, button("Accept Trade", null));
            McCompat.setScreen(mc, new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), box),
                    mc.player.getInventory(), Component.literal(title)));
            return null;
        });
        c.ticks(6);
    }

    private static void close(UiCase c) {
        c.onClient(mc -> {
            McCompat.setScreen(mc, null);
            return null;
        });
        c.ticks(2);
    }

    private static Object last(UiCase c) {
        return c.onClient(mc -> Mod.staticCall(TT, "lastResultForTest"));
    }

    private static long total(Object res, String side) {
        return Math.round((Double) Mod.call(Mod.call(res, side), "total"));
    }

    @SuppressWarnings("unchecked")
    private static String panel(UiCase c) {
        return String.join("\n", (List<String>) c.onClient(mc -> Mod.staticCall(TT, "linesForTest")));
    }

    private static ItemStack coinHead(String name, int count) {
        ItemStack s = new ItemStack(Items.PLAYER_HEAD, count);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return s;
    }

    /**
     * 1216-ui-tradetotal-gridcoins: Hypixel's real trade window (logger session 20261117-221330) puts offered coins in the
     * grid as an id-less head named "100k coins" (stack size 10, decoration only) and the bottom row holds only buttons
     * with no amount. Yours: Alpha 2 (1000 each) + 100k coins; theirs: Beta 1 (250) + 2.5M coins (x25). Expected you give
     * 102,000 and get 2,500,250; origin read both coin heads as 0.
     */
    static void gridCoins(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        try {
            Mod.staticCall("pricetooltip.PriceData", "markStartedForTest");
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
            dev.testkit.gametest.ui.R.setStatic(Mod.cls("pricetooltip.PriceData"), "lowestBin",
                    Map.of("ALPHA", 1000.0, "BETA", 250.0));
            Mod.set(CFG, "setEnabled", true);
            c.onClient(mc -> {
                SimpleContainer box = new SimpleContainer(54);
                box.setItem(0, item("ALPHA", "Alpha", 2));
                box.setItem(1, coinHead("100k coins", 10));
                box.setItem(5, item("BETA", "Beta", 1));
                box.setItem(6, coinHead("2.5M coins", 25));
                box.setItem(36, button("Coins transaction", null));
                box.setItem(39, button("Trading!", null));
                box.setItem(41, button("Deal timer...", null));
                McCompat.setScreen(mc, new ContainerScreen(ChestMenu.sixRows(0, mc.player.getInventory(), box),
                        mc.player.getInventory(), Component.literal("You       Bob")));
                return null;
            });
            c.ticks(6);
            Object res = last(c);
            c.check(res != null, "the panel never built on the trade window - the feature never acted");
            c.note("mine " + total(res, "mine") + " theirs " + total(res, "theirs") + " | " + panel(c).replace('\n', '|'));
            c.check(total(res, "mine") == 102_000, "you give " + total(res, "mine") + ", expected 102000 (100k coin head missed)");
            c.check(total(res, "theirs") == 2_500_250, "you get " + total(res, "theirs") + ", expected 2500250 (2.5M coin head missed)");
            c.check((Integer) Mod.call(Mod.call(res, "theirs"), "unpriced") == 0, "a coin head counted as unpriced");
        } finally {
            close(c);
            Mod.set(CFG, "setEnabled", wasOn);
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
        }
    }

    static void tradeTotal(UiCase c) throws Exception {
        Object cfg = Mod.cfg(CFG);
        boolean wasOn = (Boolean) Mod.call(cfg, "isEnabled");
        boolean wasDiff = (Boolean) Mod.call(cfg, "isDifference");
        try {
            Mod.staticCall("pricetooltip.PriceData", "markStartedForTest");
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
            dev.testkit.gametest.ui.R.setStatic(Mod.cls("pricetooltip.PriceData"), "lowestBin",
                    Map.of("ALPHA", 1000.0, "BETA", 250.0));
            Mod.set(CFG, "setDifference", true);

            Mod.set(CFG, "setEnabled", false);
            open(c, "You       Bob");
            c.check(last(c) == null, "the panel was built with the switch off");
            close(c);

            Mod.set(CFG, "setEnabled", true);
            open(c, "Chest");
            c.check(last(c) == null, "a plain Chest was read as a trade");
            close(c);

            open(c, "You       Bob");
            Object res = last(c);
            c.check(res != null, "the panel never built on the trade window - the feature never acted");
            c.check(total(res, "mine") == 3500, "you give " + total(res, "mine") + ", expected 3500");
            c.check(total(res, "theirs") == 2750, "you get " + total(res, "theirs") + ", expected 2750");
            c.check((Integer) Mod.call(Mod.call(res, "theirs"), "unpriced") == 3, "unpriced not 3");
            String text = panel(c);
            c.note("panel: " + text.replace('\n', '|'));
            c.check(text.contains("Difference") && text.contains("-750") && text.contains("3 unpriced"), "panel text: " + text);

            int n0 = (Integer) c.onClient(mc -> Mod.staticCall(TT, "computesForTest"));
            c.ticks(20);
            int n1 = (Integer) c.onClient(mc -> Mod.staticCall(TT, "computesForTest"));
            c.check(n1 == n0, "recomputed " + (n1 - n0) + " times with no slot change");
            c.onClient(mc -> {
                ((ContainerScreen) McCompat.screen(mc)).getMenu().getSlot(1).set(item("BETA", "Beta", 4));
                return null;
            });
            c.ticks(6);
            int n2 = (Integer) c.onClient(mc -> Mod.staticCall(TT, "computesForTest"));
            c.check(n2 == n1 + 1, "a slot change caused " + (n2 - n1) + " computes, expected 1");
            c.check(total(last(c), "mine") == 4500, "you give after change " + total(last(c), "mine") + ", expected 4500");
            close(c);

            Mod.set(CFG, "setDifference", false);
            open(c, "You       Bob");
            c.check(!panel(c).contains("Difference"), "Difference line shown with its switch off: " + panel(c));
            close(c);
        } finally {
            close(c);
            Mod.set(CFG, "setEnabled", wasOn);
            Mod.set(CFG, "setDifference", wasDiff);
            Mod.staticCall("pricetooltip.PriceData", "clearForTest");
        }
    }
}
