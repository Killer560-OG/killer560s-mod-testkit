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
 *   <li>1203-menu-quickdrop-books (quickdrop-books-1203): a book is listed by its enchant and tier, so only that book goes.</li>
 *   <li>1203-menu-quickdrop-key: the select key over a book in his inventory puts ENCHANTMENT_ULTIMATE_WISE_5 on the one Auto Sell
 *       list (Quick Drop has none of its own), shown as "Ultimate Wise 5", and Quick Drop then throws that book only; with both switches off the key does nothing.</li>
 *   <li>1203-menu-quickdrop-migrate: an old saved Quick Drop list (dropIdentities) folds into the Auto Sell list on load and is not written back.</li>
 *   <li>1203-same-quickdrop-books: his click in every tick while a listed book is thrown (Grim, both configs).</li>
 *   <li>1214-menu-quickdrop-doubletap: "cannot drop items yet", then "double tap": the stack put back is pressed again and goes.
 *       Hypixel's double-tap rule on the server side is in {@link DropTap1222Cases}.</li>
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
        MenuSuite.test(s, "1203-menu-quickdrop-books", QuickDrop1130Cases::books);
        MenuSuite.test(s, "1203-menu-quickdrop-key", QuickDrop1130Cases::key);
        MenuSuite.test(s, "1203-same-quickdrop-books", QuickDrop1130Cases::sameTickBooks);
        MenuSuite.test(s, "1203-menu-quickdrop-migrate", QuickDrop1130Cases::migrate);
        MenuSuite.test(s, "1204-menu-quickdrop-notyet", QuickDrop1130Cases::notYet);
        MenuSuite.test(s, "1208-menu-quickdrop-restore", QuickDrop1130Cases::restored);
        MenuSuite.test(s, "1210-menu-quickdrop-chat", QuickDrop1130Cases::playerChat);
        MenuSuite.test(s, "1214-menu-quickdrop-doubletap", QuickDrop1130Cases::doubleTap);
        MenuSuite.test(s, "1216-menu-quickdrop-kinds", QuickDrop1130Cases::kinds);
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
            Mod.call(cfgObj, "addSellIdentity", "DIAMOND");
            Mod.call(cfgObj, "addSellIdentity", "IRON_INGOT");
        });
    }

    private static void unlist(Session c, Object cfgObj) {
        c.ctx().runOnClient(mc -> {
            Mod.call(cfgObj, "removeSellIdentity", "DIAMOND");
            Mod.call(cfgObj, "removeSellIdentity", "IRON_INGOT");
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

    /** The server silently refuses a throw (no chat line) and puts the stack back: it must be thrown again, once, with no click of his. */
    static void restored(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 1);
            openInventory(c);
            c.waitUntil("the first throw", mc -> throwsSince(c).size() >= 1, 60);
            c.hx().give(0, "minecraft:diamond");
            c.waitUntil("the refused stack thrown again", mc -> throwsSince(c).size() >= 2, 100);
            c.ctx().waitTicks(40);
            c.check(throwsSince(c).size() == 2, "expected exactly 2 throws of slot 0, got " + throwsSince(c).size());
            c.check(count(c, 0, 1) == 0, "the stack is still in slot 0");
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void notYet(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 1);
            openInventory(c);
            c.waitUntil("the first throw", mc -> throwsSince(c).size() >= 1, 60);
            c.ctx().runOnClient(mc -> net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.invoker()
                    .onReceiveGameMessage(net.minecraft.network.chat.Component.literal("You cannot drop items yet!"), false));
            c.hx().give(0, "minecraft:diamond");
            int waited = 0;
            while (throwsSince(c).size() < 2 && waited < 100) {
                c.ctx().waitTicks(1);
                waited++;
            }
            c.check(throwsSince(c).size() >= 2, "the slot the server said 'cannot drop items yet' for was never thrown again");
            c.check(waited >= 30, "retry came after only " + waited + " ticks, no hold");
            c.note("retried after " + waited + " ticks");
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** Another player typing "cannot drop" must not stop the thrown item from being dropped again. */
    static void playerChat(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 1);
            openInventory(c);
            c.waitUntil("the first throw", mc -> throwsSince(c).size() >= 1, 60);
            c.ctx().runOnClient(mc -> net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.invoker()
                    .onReceiveGameMessage(net.minecraft.network.chat.Component.literal("Party > [MVP+] Eve: i cannot drop this"), false));
            c.ctx().runOnClient(mc -> McCompat.setScreen(mc, null));
            c.ctx().waitTicks(10);
            c.hx().give(0, "minecraft:diamond");
            c.ctx().waitTicks(10);
            int before = throwsSince(c).size();
            openInventory(c);
            c.waitUntil("the diamond thrown again after a player's 'cannot drop' message", mc -> throwsSince(c).size() > before, 100);
        } finally {
            unlist(c, cfgObj);
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    private static void serverSays(Session c, String line) {
        c.ctx().runOnClient(mc -> net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents.GAME.invoker()
                .onReceiveGameMessage(net.minecraft.network.chat.Component.literal(line), false));
    }

    private static long slotThrows(Session c, int menuSlot) {
        return throwsSince(c).stream().filter(e -> e.get("slot").getAsInt() == menuSlot).count();
    }

    /** His 12-14 log: the first throw meets "cannot drop items yet", the retry meets "double tap". The stack the server put
     *  back is then pressed once more, the second tap, and goes (autosell-drop-fail-1222; it used to be left). */
    static void doubleTap(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            list(c, cfgObj);
            fill(c, 2);
            openInventory(c);
            c.waitUntil("the first throw", mc -> slotThrows(c, 36) >= 1, 60);
            serverSays(c, "You cannot drop items yet!");
            c.hx().give(0, "minecraft:diamond");
            c.waitUntil("the retry after the hold", mc -> slotThrows(c, 36) >= 2, 100);
            serverSays(c, "You must double tap the drop button to drop this item!");
            c.hx().give(0, "minecraft:diamond");
            c.waitUntil("the second tap on the stack the server put back", mc -> slotThrows(c, 36) >= 3, 60);
            c.ctx().waitTicks(60);
            c.check(slotThrows(c, 36) == 3, "want 3 throws of slot 0 (the first, the retry, the second tap), got " + slotThrows(c, 36));
            c.check(count(c, 0, 1) == 0, "the double-tap stack is still in slot 0");
            c.check(count(c, 1, 2) == 0, "the other listed stack was not dropped");
            c.check(count(c, 2, 4) == 2, "an unlisted stack was dropped");
            c.note("yet, then double tap: 3 throws of slot 0 and it is gone; the other listed stack dropped, the unlisted two kept");
        } finally {
            DropTap1222Cases.forget(c);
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

    private static final String WISE5 = "ENCHANTMENT_ULTIMATE_WISE_5";

    private static String book(String enchants) {
        return "minecraft:enchanted_book[custom_data={id:\"ENCHANTED_BOOK\",enchantments:{" + enchants + "}}]";
    }

    /** Slot 0 Ultimate Wise 5 (listed), 1 Ultimate Wise 4, 2 two enchants, 3 Sharpness 5, 4 a plain emerald. */
    private static void fillBooks(Session c) {
        InventoryCases.clearInv(c);
        c.hx().give(0, book("ultimate_wise:5"));
        c.hx().give(1, book("ultimate_wise:4"));
        c.hx().give(2, book("ultimate_wise:5,sharpness:5"));
        c.hx().give(3, book("sharpness:5"));
        c.hx().give(4, "minecraft:emerald");
        c.waitUntil("the books arrived", mc -> mc.player.getInventory().getItem(4).is(net.minecraft.world.item.Items.EMERALD), 60);
    }

    static void books(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", WISE5));
            fillBooks(c);
            openInventory(c);
            c.waitUntil("the listed book thrown", mc -> !throwsSince(c).isEmpty(), 100);
            c.ctx().waitTicks(30);
            c.note("threw " + throwsSince(c).size() + " stack(s)");
            c.check(throwsSince(c).size() == 1, "expected exactly 1 throw (Ultimate Wise 5), got " + throwsSince(c).size());
            c.check(count(c, 0, 1) == 0, "the Ultimate Wise 5 book is still in the inventory");
            c.check(count(c, 1, 5) == 4, "another book (other tier, two enchants, other enchant) or the emerald was dropped: " + count(c, 1, 5) + " of 4 left");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", WISE5));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void key(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 50).set(CFG, "ToggleKeyCode", 59);
            fillBooks(c);
            openInventory(c);
            // the inventory menu's hotbar slot 0 is menu slot 36
            double[] g = c.onClient(mc -> {
                var s = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) McCompat.screen(mc);
                var sl = s.getMenu().slots.get(36);
                return new double[]{((Number) Mod.field(s, "leftPos")).doubleValue() + sl.x + 8,
                        ((Number) Mod.field(s, "topPos")).doubleValue() + sl.y + 8, mc.getWindow().getGuiScale()};
            });
            c.ctx().getInput().setCursorPos(g[0] * g[2], g[1] * g[2]);
            c.ctx().waitTicks(6);
            // With Auto Sell and Quick Drop both off nothing uses the list, so the key is not taken (tooltip-truth-1223).
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setQuickDropEnabled", false));
            boolean off = c.onClient(mc -> (Boolean) Mod.staticCall("autosell.AutoSellToggleKey", "handle", McCompat.screen(mc), 59));
            c.check(!off, "the toggle key acted with Auto Sell and Quick Drop off");
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setQuickDropEnabled", true));
            boolean took = c.onClient(mc -> (Boolean) Mod.staticCall("autosell.AutoSellToggleKey", "handle", McCompat.screen(mc), 59));
            c.check(took, "the toggle key did nothing over the book");
            boolean onSell = c.onClient(mc -> ((java.util.Set<?>) Mod.call(cfgObj, "getSellIdentities")).contains(WISE5));
            c.check(onSell, "the book is not on the one list: " + c.onClient(mc -> Mod.call(cfgObj, "getSellIdentities")));
            c.check("Ultimate Wise 5".equals(c.onClient(mc -> Mod.staticCall("autosell.AutoSellFeature", "label", WISE5))), "label is not 'Ultimate Wise 5'");
            // Quick Drop throws what Auto Sell would sell: the selected book goes, the other tier does not
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "setQuickDropDelayTenths", 0));
            c.waitUntil("the selected book thrown", mc -> !throwsSince(c).isEmpty(), 100);
            c.ctx().waitTicks(20);
            c.check(throwsSince(c).size() == 1, "expected exactly 1 throw, got " + throwsSince(c).size());
            c.check(count(c, 0, 1) == 0, "the selected book is still in the inventory");
            c.check(count(c, 1, 5) == 4, "something else was dropped: " + count(c, 1, 5) + " of 4 left");
            c.onClient(mc -> Mod.staticCall("autosell.AutoSellToggleKey", "handle", McCompat.screen(mc), 59));
            c.note("key over an Ultimate Wise 5 book: added to the one list as " + WISE5 + " and thrown by Quick Drop");
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", WISE5));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void sameTickBooks(Session c) throws Exception {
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
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "addSellIdentity", WISE5));
            fillBooks(c);
            st = SameTickMenu1105Cases.start(c);
            openInventory(c);
            c.waitUntil("the listed book thrown", mc -> !throwsSince(c).isEmpty(), 200);
            c.ctx().waitTicks(10);
            c.check(count(c, 0, 1) == 0, "the listed book is still in the inventory");
            SameTick.judge(c, st, "quick drop books", SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTickMenu1105Cases.stop(c, st);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "removeSellIdentity", WISE5));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    private static String rune(String key, String name) {
        return "minecraft:player_head[custom_data={id:\"RUNE\",runes:{" + key + ":1}},custom_name={text:\"" + name + "\"}]";
    }

    private static String pet(String type, String tier, String name) {
        return "minecraft:player_head[custom_data={id:\"PET\",petInfo:'{\"type\":\"" + type + "\",\"tier\":\"" + tier
                + "\"}'},custom_name={text:\"" + name + "\"}]";
    }

    /**
     * 1216-menu-quickdrop-kinds (sellkinds-1216): every rune shares the id RUNE and every pet PET, so one junk rune on the list
     * sold every rune for 1 coin (his 26.3 Untested Cheat list holds RUNE). Listed BLOOD_RUNE_I and PET_ROCK_COMMON: the Blood
     * Rune and the Rock pet are thrown, the Rainbow Rune, the Golden Dragon and the emerald stay. A saved bare RUNE entry loads
     * as the level I dungeon runes only.
     */
    static void kinds(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
        java.nio.file.Path path = (java.nio.file.Path) c.onClient(mc -> Mod.staticCall("util.ModPaths", "config", "killer560smod-autosell.json"));
        String saved = java.nio.file.Files.exists(path) ? java.nio.file.Files.readString(path) : null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            InventoryCases.clearInv(c);
            c.hx().give(0, rune("BLOOD_2", "◆ Blood Rune I"));
            c.hx().give(1, rune("RAINBOW", "◆ Rainbow Rune I"));
            c.hx().give(2, pet("ROCK", "COMMON", "[Lvl 1] Rock"));
            c.hx().give(3, pet("GOLDEN_DRAGON", "LEGENDARY", "[Lvl 200] Golden Dragon"));
            c.hx().give(4, "minecraft:emerald");
            c.waitUntil("the items arrived", mc -> mc.player.getInventory().getItem(4).is(net.minecraft.world.item.Items.EMERALD), 60);
            String[] ids = c.onClient(mc -> {
                String[] out = new String[4];
                for (int i = 0; i < 4; i++) {
                    out[i] = (String) Mod.staticCall("autosell.AutoSellFeature", "identityOf", mc.player.getInventory().getItem(i));
                }
                return out;
            });
            c.note("identities: " + String.join(", ", ids));
            c.check(!ids[0].equals(ids[1]) && !ids[2].equals(ids[3]), "two runes or two pets share one identity: " + String.join(", ", ids));
            cfg.set(CFG, "QuickDropEnabled", true).set(CFG, "QuickDropDelayTenths", 0);
            c.ctx().runOnClient(mc -> {
                Mod.call(cfgObj, "addSellIdentity", "BLOOD_RUNE_I");
                Mod.call(cfgObj, "addSellIdentity", "PET_ROCK_COMMON");
            });
            openInventory(c);
            c.waitUntil("the listed rune and pet thrown", mc -> throwsSince(c).size() >= 2, 100);
            c.ctx().waitTicks(30);
            c.check(throwsSince(c).size() == 2, "expected exactly 2 throws, got " + throwsSince(c).size());
            c.check(count(c, 0, 1) == 0 && count(c, 2, 3) == 0, "the Blood Rune or the Rock pet is still in the inventory");
            c.check(count(c, 1, 2) == 1 && count(c, 3, 5) == 2, "the Rainbow Rune, the Golden Dragon or the emerald was thrown");
            MenuKit.reset(c);

            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, "{\"enabled\":true,\"sellIdentities\":[\"RUNE\",\"EMERALD\"]}");
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            Object loaded = c.onClient(mc -> Mod.cfg(CFG));
            java.util.Set<?> sell = c.onClient(mc -> new java.util.HashSet<>((java.util.Set<?>) Mod.call(loaded, "getSellIdentities")));
            c.check(!sell.contains("RUNE") && sell.contains("BLOOD_RUNE_I") && sell.contains("EMERALD") && !sell.contains("RAINBOW_RUNE_I"),
                    "a saved bare RUNE entry did not become the dungeon runes: " + sell);
        } finally {
            if (saved == null) {
                java.nio.file.Files.deleteIfExists(path);
            } else {
                java.nio.file.Files.writeString(path, saved);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            c.ctx().runOnClient(mc -> {
                Object o = Mod.cfg(CFG);
                Mod.call(o, "removeSellIdentity", "BLOOD_RUNE_I");
                Mod.call(o, "removeSellIdentity", "PET_ROCK_COMMON");
            });
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    static void migrate(Session c) throws Exception {
        MenuKit.reset(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Quick Drop does not exist");
            return;
        }
        java.nio.file.Path path = (java.nio.file.Path) c.onClient(mc -> Mod.staticCall("util.ModPaths", "config", "killer560smod-autosell.json"));
        String saved = java.nio.file.Files.exists(path) ? java.nio.file.Files.readString(path) : null;
        try {
            java.nio.file.Files.createDirectories(path.getParent());
            java.nio.file.Files.writeString(path, "{\"enabled\":true,\"sellIdentities\":[\"EMERALD\"],\"quickDropAlsoSell\":false,\"dropIdentities\":[\"DIAMOND\",\"" + WISE5 + "\"]}");
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            Object cfgObj = c.onClient(mc -> Mod.cfg(CFG));
            java.util.Set<?> sell = c.onClient(mc -> new java.util.HashSet<>((java.util.Set<?>) Mod.call(cfgObj, "getSellIdentities")));
            c.check(sell.contains("DIAMOND") && sell.contains(WISE5) && sell.contains("EMERALD"), "old drop list not folded into the sell list: " + sell);
            c.ctx().runOnClient(mc -> Mod.call(cfgObj, "save"));
            c.check(!java.nio.file.Files.readString(path).contains("dropIdentities"), "the old drop list is still written back");
            c.note("migrated: sell list now " + sell);
        } finally {
            if (saved == null) {
                java.nio.file.Files.deleteIfExists(path);
            } else {
                java.nio.file.Files.writeString(path, saved);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall("autosell.AutoSellConfig", "load"));
            MenuKit.reset(c);
        }
    }
}
