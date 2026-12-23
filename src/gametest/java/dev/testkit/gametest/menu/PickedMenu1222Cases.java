package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.logic.PickedLoader;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.item.Items;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Features of a jar picked without a module they used to call, on the pick's own classes ({@link PickedLoader}): the game's
 * own copy of the feature is off, the pick's is ticked once per client tick.
 * <ul>
 *   <li>1222-menu-picked-autosell: Auto Sell without Chest Value sells the listed stack in a Trades menu and offers nothing
 *       in a trade with Russell or in Legacy Trades, with a title pattern that matches all three.</li>
 * </ul>
 */
final class PickedMenu1222Cases {

    private static final String CFG = "autosell.AutoSellConfig";
    private static final String SELL = "autosell.AutoSellFeature";

    private PickedMenu1222Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1222-menu-picked-autosell", PickedMenu1222Cases::autoSell);
    }

    private static JsonObject shop(String title) {
        JsonObject m = MenuKit.menu("menus.sell");
        m.addProperty("title", title);
        return m;
    }

    /** Ticks the pick's Auto Sell, as its own client tick listener does, until {@code done} or for {@code ticks}. */
    private static void tick(Session c, PickedLoader pick, int ticks, BooleanSupplier done) {
        for (int i = 0; i < ticks && !done.getAsBoolean(); i++) {
            Throwable t = c.onClient(mc -> {
                try {
                    pick.call("util.ActionGate", "onClientTick", mc);
                    pick.call(SELL, "tick", mc);
                    return null;
                } catch (Throwable e) {
                    return e;
                }
            });
            c.check(t == null, "Auto Sell without Chest Value threw " + t);
            c.ctx().waitTicks(1);
        }
    }

    static void autoSell(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto Sell does not exist - nothing to check");
            return;
        }
        if (PickedLoader.cannot() != null) {
            c.skipCase(PickedLoader.cannot());
            return;
        }
        PickedLoader pick = PickedLoader.of("autosell");
        c.check(pick.holds("autosell/AutoSellFeature.class") && !pick.holds("chestvalue/"), "the pick is not Auto Sell without Chest Value");
        Object own = c.onClient(mc -> {
            try {
                Object o = pick.call(CFG, "getInstance");
                // In memory only: a setter of the lists could save over the game's own file.
                pick.field(CFG, "enabled").set(o, true);
                pick.field(CFG, "screenTitlePattern").set(o, "(?i).*(sell|trade).*");
                @SuppressWarnings("unchecked")
                java.util.Set<String> list = (java.util.Set<String>) pick.field(CFG, "sellIdentities").get(o);
                list.clear();
                list.add("ENCHANTED_DIAMOND");
                return o;
            } catch (Throwable e) {
                throw new AssertionError(e);
            }
        });
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "Enabled", false);
            c.check(!own.getClass().equals(Mod.cls(CFG)), "the pick's Auto Sell is the game's own class");
            c.hx().call("give", "slot", 0, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            c.hx().call("give", "slot", 1, "stack", "minecraft:stone", "count", 3);
            c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(1).is(Items.STONE), 80);
            for (String title : List.of("You            Russell", "Legacy Trades")) {
                MenuKit.show(c, shop(title));
                MenuKit.awaitScreen(c, title, 100);
                tick(c, pick, 40, () -> false);
                c.check(c.events("container.click").isEmpty(), "Auto Sell clicked in \"" + title + "\": " + c.events("container.click"));
                MenuKit.reset(c);
            }
            MenuKit.show(c, shop("Trades"));
            MenuKit.awaitScreen(c, "Trades", 100);
            tick(c, pick, 200, () -> !c.events("sell.sold").isEmpty());
            tick(c, pick, 40, () -> false);
            List<JsonObject> sold = c.events("sell.sold");
            c.note("a jar picked without Chest Value: sold " + sold + ", clicks " + c.events("container.click").size());
            c.check(sold.size() == 1 && sold.get(0).get("skyblockId").getAsString().equals("ENCHANTED_DIAMOND")
                    && sold.get(0).get("count").getAsInt() == 16, "want the 16 Enchanted Diamonds sold once, got " + sold);
            c.check(c.events("container.click").size() == 1, "want one click, got " + c.events("container.click"));
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(1).is(Items.STONE)), "the stone (not on the list) is gone");
        } finally {
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }
}
