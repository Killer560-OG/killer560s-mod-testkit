package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.input.MouseButtonInfo;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.Map;

/**
 * Quick Drop (quickdrop-1130, the Auto Sell tab's inventory dropper). Cheat jar only; each case asserts the feature acted
 * by the server's own container.click THROW events.
 * <ul>
 *   <li>1130-menu-quickdrop-idle: the list items stay while the player idles under the delay, his click (through Fabric's
 *       screen mouse event, as MouseHandler runs it) restarts the wait, then only list items go, one stack per server tick.</li>
 *   <li>1130-menu-quickdrop-zero: delay 0 drops as soon as the inventory opens, and never in a chest-type container.</li>
 *   <li>1130-menu-quickdrop-close: closing the inventory mid-drop stops it at once.</li>
 *   <li>1130-same-quickdrop-click: his container click in every client tick while Quick Drop throws (Grim, both configs).</li>
 * </ul>
 */
final class QuickDrop1130Cases {

    private static final String CFG = "autosell.AutoSellConfig";

    private QuickDrop1130Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1130-menu-quickdrop-idle", QuickDrop1130Cases::idle);
        MenuSuite.test(s, "1130-menu-quickdrop-zero", QuickDrop1130Cases::zero);
        MenuSuite.test(s, "1130-menu-quickdrop-close", QuickDrop1130Cases::close);
        MenuSuite.test(s, "1130-same-quickdrop-click", QuickDrop1130Cases::sameTick);
    }

    private static void fill(Session c, int listed) {
        InventoryCases.clearInv(c);
        for (int i = 0; i < listed; i++) {
            c.hx().give(i, i % 2 == 0 ? "minecraft:diamond" : "minecraft:iron_ingot");
        }
        c.hx().give(listed, "minecraft:emerald");
        c.hx().give(listed + 1, "minecraft:gold_ingot");
        c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(listed + 1).is(net.minecraft.world.item.Items.GOLD_INGOT), 60);
    }

    private static void list(Session c, Object cfgObj) {
        c.ctx().runOnClient(mc -> {
            Mod.call(cfgObj, "addDropIdentity", "DIAMOND");
            Mod.call(cfgObj, "addDropIdentity", "IRON_INGOT");
        });
    }

    private static void unlist(Session c, Object cfgObj) {
        c.ctx().runOnClient(mc -> {
            Mod.call(cfgObj, "removeDropIdentity", "DIAMOND");
            Mod.call(cfgObj, "removeDropIdentity", "IRON_INGOT");
        });
    }

    private static void openInventory(Session c) {
        c.ctx().runOnClient(mc -> McCompat.setScreen(mc, new InventoryScreen(mc.player)));
        c.ctx().waitTicks(1);
    }

    /** His click as MouseHandler delivers it to the screen: Fabric's screen mouse event (slot 9 of nothing, off the slots). */
    private static void hisClick(Session c) {
        c.ctx().runOnClient(mc -> {
            var s = McCompat.screen(mc);
            var ev = new MouseButtonEvent(2, 2, new MouseButtonInfo(dev.testkit.compat.McKeys.mouse(0), 0));
            ScreenMouseEvents.allowMouseClick(s).invoker().allowMouseClick(s, ev);
        });
    }

    private static List<JsonObject> throwsSince(Session c) {
        List<JsonObject> out = new ArrayList<>();
        for (JsonObject e : c.events("container.click")) {
            if ("THROW".equals(e.get("input").getAsString())) {
                out.add(e);
            }
        }
        return out;
    }

    private static int count(Session c, int from, int to) {
        return c.onClient(mc -> {
            int n = 0;
            for (int i = from; i < to; i++) {
                n += mc.player.getInventory().getItem(i).isEmpty() ? 0 : 1;
            }
            return n;
        });
    }

    static void idle(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 20);
            list(c, cfgObj);
            fill(c, 4);
            openInventory(c);
            c.ctx().waitTicks(25);
            c.check(throwsSince(c).isEmpty(), "dropped before the 2.0 s delay: " + throwsSince(c).size());
            hisClick(c);
            c.ctx().waitTicks(25);
            c.check(throwsSince(c).isEmpty(), "dropped 1.25 s after his click (delay 2.0 s): " + throwsSince(c).size());
            int waited = 0;
            while (throwsSince(c).isEmpty() && waited < 60) {
                c.ctx().waitTicks(1);
                waited++;
            }
            c.check(waited + 25 >= 38, "first drop only " + (waited + 25) + " ticks after his click, under the 2.0 s delay");
            c.waitUntil("all four list stacks thrown", mc -> throwsSince(c).size() >= 4, 100);
            c.ctx().waitTicks(15);
            List<JsonObject> th = throwsSince(c);
            Map<Long, Integer> perTick = new TreeMap<>();
            th.forEach(e -> perTick.merge(e.get("tick").getAsLong(), 1, Integer::sum));
            c.note("threw " + th.size() + " stacks, per server tick " + perTick + " (first came " + (waited + 25) + " ticks after his click)");
            c.check(th.size() == 4, "expected 4 throws, got " + th.size());
            c.check(perTick.values().stream().allMatch(n -> n == 1), "more than one throw in a server tick: " + perTick);
            c.check(count(c, 0, 4) == 0, "a list stack is still in the hotbar");
            c.check(count(c, 4, 6) == 2, "an unlisted stack was dropped");
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void zero(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 3);
            MenuKit.show(c, MenuKit.menu("menus.sell"));
            MenuKit.awaitScreen(c, "Sell", 100);
            c.ctx().waitTicks(40);
            c.check(throwsSince(c).isEmpty(), "dropped while a chest-type container was open: " + throwsSince(c).size());
            MenuKit.reset(c);
            openInventory(c);
            c.waitUntil("three list stacks thrown at delay 0", mc -> throwsSince(c).size() >= 3, 60);
            c.ctx().waitTicks(15);
            c.check(throwsSince(c).size() == 3, "expected 3 throws, got " + throwsSince(c).size());
            c.check(count(c, 3, 5) == 2, "an unlisted stack was dropped");
            c.note("delay 0: 3 throws on the open inventory, none in the chest container");
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void close(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 8);
            openInventory(c);
            c.waitUntil("the first throw", mc -> !throwsSince(c).isEmpty(), 60);
            MenuKit.closeClient(c);
            c.ctx().waitTicks(2);
            int atClose = throwsSince(c).size();
            c.ctx().waitTicks(30);
            int later = throwsSince(c).size();
            c.note("closed after " + atClose + " throws, " + later + " 30 ticks later");
            c.check(atClose < 8, "all 8 went before the screen closed (nothing tested): " + atClose);
            c.check(later - atClose <= 1, "kept dropping after the inventory closed: " + atClose + " -> " + later);
            c.check(count(c, 0, 8) >= 8 - later, "stacks vanished that the server never saw thrown");
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void sameTick(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 6);
            // His click goes to the screen's last slot every tick, straight into Screen.mouseClicked (not through Fabric's
            // screen events), so it does not restart Quick Drop's wait: both container clicks share server ticks.
            st = SameTickMenu1105Cases.start(c);
            openInventory(c);
            c.waitUntil("six list stacks thrown", mc -> throwsSince(c).size() >= 6, 200);
            c.note("threw " + throwsSince(c).size() + "; " + MenuKit.cadence(c));
            SameTick.judge(c, st, "quick drop", SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTickMenu1105Cases.stop(c, st);
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }
}
