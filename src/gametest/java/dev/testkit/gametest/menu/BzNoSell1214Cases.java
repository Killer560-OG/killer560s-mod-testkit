package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.world.item.ItemStack;


/**
 * bzflip-nosell-1214: the Bazaar Flipper bought stock it never sold (his log 12-14 15:54-15:59).
 * <ul>
 *   <li>1214-menu-bzflip-confirm-once: Confirm Instant Buy comes back after the purchase (and would buy again): it is
 *       clicked once, and every unit the Bought line names is sold.</li>
 *   <li>1214-menu-bzflip-sell-before-stop: "You cannot afford this!" right after a purchase stops the session only after
 *       the bought units are sold.</li>
 *   <li>1214-menu-bzflip-npc-pace-fast / -slow: the NPC sale goes at Auto Sell's tick pace (1/1 and 10/10), never faster,
 *       without waiting on each sale line.</li>
 *   <li>1214-menu-bzflip-order-slider: Max New Orders Per Session is 1-10, then Infinite, and survives a reload.</li>
 * </ul>
 */
final class BzNoSell1214Cases {
    private static final String CFG = "bazaarflip.BazaarFlipConfig";

    private BzNoSell1214Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1214-menu-bzflip-confirm-once", BzNoSell1214Cases::confirmOnce);
        MenuSuite.test(s, "1214-menu-bzflip-sell-before-stop", BzNoSell1214Cases::sellBeforeStop);
        MenuSuite.test(s, "1214-menu-bzflip-npc-pace-fast", c -> npcPace(c, 1));
        MenuSuite.test(s, "1214-menu-bzflip-npc-pace-slow", c -> npcPace(c, 10));
        MenuSuite.test(s, "1214-menu-bzflip-order-slider", BzNoSell1214Cases::orderSlider);
    }

    /** {@link BazaarFlipCustomCases#instant} with Custom Amount's purchase given {@code key: value}. */
    private static JsonObject instant(BazaarFlipCustomCases.Product p, double each, String key, Object value) {
        JsonObject page = BazaarFlipCustomCases.instant(p, p.instantTitle(), each, "71,680",
                new BazaarFlipCustomCases.Sign(false, true, 71_680), 0);
        JsonObject amount = page.getAsJsonObject("on").getAsJsonObject("16").getAsJsonObject("sign").getAsJsonObject("amount");
        if (value instanceof Boolean b) {
            amount.addProperty(key, b);
        } else if (value != null) {
            amount.addProperty(key, String.valueOf(value));
        }
        return page;
    }

    private static int confirmClicks(Session c) {
        return FlipCroesusCases.clicksOn(c, "Confirm Instant Buy").size();
    }

    static void confirmOnce(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        double each = 1_900.0;
        double npc = 2_400.0;
        int units = 100;
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.MAGMA;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, units, each, npc, 0, 10, false)) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu",
                    BazaarFlipCustomCases.bazaar(p, instant(p, each, "confirmAgain", true))));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            int before = BazaarFlipCustomCases.profitCycles(c);
            BazaarFlipCustomCases.startAndAwaitSale(c, before, 900);
            c.ctx().waitTicks(40); // a second confirm click would land here
            FlipCroesusCases.requestStop(c);
            int given = BazaarFlipCustomCases.given(c);
            int sold = BazaarFlipCustomCases.sold(c);
            c.check(confirmClicks(c) == 1, "Confirm Instant Buy clicked " + confirmClicks(c) + " times (want 1); all "
                    + FlipCroesusCases.allClicks(c));
            c.check(given == units, "the server delivered " + given + " (want " + units + ": one purchase)");
            c.check(sold == given, "sold " + sold + " of the " + given + " bought");
            Object cyc = BazaarFlipCustomCases.cycleAt(c, before);
            c.check(cyc != null && BazaarFlipCustomCases.units(cyc, "bought") == units
                    && BazaarFlipCustomCases.units(cyc, "sold") == units, "profit record " + cyc);
            c.note("confirm page shown again after the purchase: confirm clicks " + confirmClicks(c) + ", delivered "
                    + given + ", sold " + sold + ", record " + cyc);
        }
    }

    static void sellBeforeStop(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        double each = 1_900.0;
        double npc = 2_400.0;
        int units = 100;
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.MAGMA;
        try (AutoCloseable w = BazaarFlipCustomCases.world(c, p, units, each, npc, 0, 10, false)) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu",
                    BazaarFlipCustomCases.bazaar(p, instant(p, each, "afterChat", "[Bazaar] You cannot afford this!"))));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            c.waitUntil("the flipper to stop", mc -> !(Boolean) Mod.staticCall("bazaarflip.BazaarFlipFeature", "isRunning"),
                    900);
            int given = BazaarFlipCustomCases.given(c);
            int sold = BazaarFlipCustomCases.sold(c);
            String why = BazaarFlipCustomCases.stopReason(c);
            c.check(given == units, "delivered " + given);
            c.check(sold == given, "stopped (" + why + ") with " + (given - sold) + " of the " + given + " bought unsold");
            c.check(why.contains("cannot afford"), "stop reason " + why);
            c.check(c.commands().contains("trades"), "no /trades: " + c.commands());
            c.note("warning after the purchase: delivered " + given + ", sold " + sold + ", then stopped: " + why);
        }
    }

    /** Ticks from the first stack leaving the inventory to the last, selling 10 stacks at Auto Sell {@code ticks}/{@code ticks}. */
    static void npcPace(Session c, int ticks) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        double each = 100.0;
        double npc = 200.0;
        int units = 640;
        BazaarFlipCustomCases.Product p = BazaarFlipCustomCases.MAGMA;
        MenuKit.Cfg sell = new MenuKit.Cfg(c).set("autosell.AutoSellConfig", "MaxTicks", ticks)
                .set("autosell.AutoSellConfig", "MinTicks", ticks);
        try (sell; AutoCloseable w = BazaarFlipCustomCases.world(c, p, units, each, npc, 0, 10, false)) {
            c.hx().call("menu.onCommand", Hx.args("name", "bz", "menu",
                    BazaarFlipCustomCases.bazaar(p, instant(p, each, null, null))));
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", BazaarFlipCustomCases.trades(npc, 0, null)));
            long[] at = {-1, -1, 0};
            String refusal = FlipCroesusCases.start(c);
            c.check(refusal == null, "start refused: " + refusal);
            c.waitUntil("the 640 bought to be sold", mc -> {
                at[2]++;
                int have = 0;
                for (int i = 0; i < 36; i++) {
                    ItemStack st = mc.player.getInventory().getItem(i);
                    if (st.is(net.minecraft.world.item.Items.MAGMA_CREAM)) {
                        have += st.getCount();
                    }
                }
                if (have == units && at[0] < 0) {
                    at[0] = -2; // all bought
                }
                if (at[0] == -2 && have < units) {
                    at[0] = at[2];
                }
                if (at[0] >= 0 && have == 0 && at[1] < 0) {
                    at[1] = at[2];
                }
                return at[1] >= 0;
            }, 1200);
            FlipCroesusCases.requestStop(c);
            long span = at[1] - at[0];
            int sold = BazaarFlipCustomCases.sold(c);
            c.check(sold == units, "sold " + sold);
            // 10 stacks, a click every (ticks + 1) client ticks; the last stack leaves a tick or two after its click.
            long fastest = 9L * (ticks + 1);
            c.check(span >= fastest - 2, "10 stacks went in " + span + " ticks: faster than Auto Sell's " + ticks + "/" + ticks
                    + " (" + fastest + ")");
            c.check(span <= fastest + 16, "10 stacks took " + span + " ticks at Auto Sell " + ticks + "/" + ticks
                    + " (want about " + fastest + ")");
            c.note("Auto Sell " + ticks + "/" + ticks + ": 10 stacks (640) sold in " + span + " ticks (" + span * 50
                    + " ms; " + Math.round(span * 50 * 3.5) + " ms for 35 stacks / 2,240)");
        }
    }

    static void orderSlider(Session c) throws Exception {
        if (BazaarFlipCustomCases.cheatOnly(c) != null) {
            return;
        }
        Object[] r = c.onClient(mc -> {
            Object cfg = Mod.staticCall(CFG, "getInstance");
            Object on = Mod.call(cfg, "isAutopilotMaxOrdersOn");
            Object n = Mod.call(cfg, "getAutopilotMaxOrders");
            StringBuilder sb = new StringBuilder();
            for (double v : new double[]{0.0, 0.5, 0.9, 1.0}) {
                Mod.call(cfg, "setOrderCapFromSlider", v);
                Mod.call(cfg, "save");
                Mod.staticCall(CFG, "load");
                Object re = Mod.staticCall(CFG, "getInstance");
                sb.append(v).append("->").append((Boolean) Mod.call(re, "isAutopilotMaxOrdersOn")
                        ? String.valueOf(Mod.call(re, "getAutopilotMaxOrders")) : "Infinite").append(' ');
            }
            Object re = Mod.staticCall(CFG, "getInstance");
            Mod.call(re, "setAutopilotMaxOrders", 50);
            Object fifty = Mod.call(re, "getAutopilotMaxOrders");
            Mod.call(re, "setAutopilotMaxOrders", ((Number) n).intValue());
            Mod.call(re, "setAutopilotMaxOrdersOn", on);
            Mod.call(re, "save");
            return new Object[]{sb.toString().trim(), fifty};
        });
        c.check("0.0->1 0.5->6 0.9->10 1.0->Infinite".equals(r[0]), "slider steps after save and reload: " + r[0]);
        c.check(Integer.valueOf(10).equals(r[1]), "a cap of 50 reads " + r[1] + " (the slider tops out at 10)");
        c.note("slider steps " + r[0] + "; 50 clamps to " + r[1]);
    }
}
