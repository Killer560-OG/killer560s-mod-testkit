package dev.testkit.gametest.menu;

import com.google.gson.JsonNull;
import com.google.gson.JsonObject;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Inventory Sorter "Sell/Drop Listed Items Before Sorting" (invsort-selldrop-1204, killer560 12-04: "if i do invsort with
 * something in my inventory that is a sell item or drop item thing then have it sell/drop it before it sorts"). Cheat jar
 * only. Every case checks the layout was reached AND that the feature acted (the server's own container.click / sell.sold
 * events), never only that nothing broke.
 * <ul>
 *   <li>1204-invsort-selldrop-drop: Auto Sell off, Quick Drop on: a listed diamond is thrown before the first sort click, the
 *       emerald lands in slot 0, an unlisted gold stack stays.</li>
 *   <li>1204-invsort-selldrop-sell: a sell-listed Enchanted Diamond is sold in the /trades menu (opened by the sorter), the
 *       menu is closed, and the sort follows.</li>
 *   <li>1204-invsort-selldrop-nosell: /trades never opens a menu: one chat line says so, nothing is thrown (Quick Drop on) and
 *       the sort runs.</li>
 *   <li>1210-invsort-selldrop-bothoff: Auto Sell and Quick Drop off: nothing thrown, one chat line, the sort runs.</li>
 *   <li>1204-invsort-selldrop-protect: an Item Protect item and a never-sell item on the lists are kept.</li>
 *   <li>1204-invsort-selldrop-off: switch off, nothing thrown, no /trades, the sort still runs.</li>
 *   <li>1204-same-invsort-selldrop-click: his container click in every tick while the sold stacks go (Grim, both configs).</li>
 * </ul>
 */
final class SellDrop1204Cases {

    private static final String ISC = "invsort.InventorySorterConfig";
    private static final String EXEC = "invsort.InventorySorterExecutor";
    private static final String SELL = "autosell.AutoSellConfig";
    private static final String IPC = "itemprotect.ItemProtectConfig";

    private SellDrop1204Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1204-invsort-selldrop-drop", c -> body(c, "drop"));
        MenuSuite.test(s, "1204-invsort-selldrop-sell", c -> body(c, "sell"));
        MenuSuite.test(s, "1204-invsort-selldrop-nosell", c -> body(c, "nosell"));
        MenuSuite.test(s, "1204-invsort-selldrop-protect", c -> body(c, "protect"));
        MenuSuite.test(s, "1204-invsort-selldrop-off", c -> body(c, "off"));
        MenuSuite.test(s, "1210-invsort-selldrop-bothoff", c -> body(c, "bothoff"));
        MenuSuite.test(s, "1204-same-invsort-selldrop-click", SellDrop1204Cases::sameTick);
        MenuSuite.test(s, "1214-menu-invsort-drop-refused", SellDrop1204Cases::refused);
    }

    private static int chatCount(Session c) {
        return c.onClient(mc -> {
            ((List<?>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")).clear();   // the chat keeps 100 lines, so count from an empty one
            return 0;
        });
    }

    private static List<String> chatSince(Session c, int before) {
        return c.onClient(mc -> {
            @SuppressWarnings("unchecked")
            List<net.minecraft.client.multiplayer.chat.GuiMessage> all = (List<net.minecraft.client.multiplayer.chat.GuiMessage>) Mod.field(
                    dev.testkit.compat.McCompat.chat(mc), "allMessages");
            List<String> out = new ArrayList<>();
            for (int i = all.size() - before - 1; i >= 0; i--) {
                out.add(all.get(i).content().getString());
            }
            return out;
        });
    }

    private static Object layout(Session c) {
        return c.onClient(mc -> {
            try {
                return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class)
                        .newInstance("hx-selldrop", Map.of(0, "EMERALD"));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void fill(Session c, boolean sell, boolean protect) {
        InventoryCases.clearInv(c);
        c.hx().give(5, "minecraft:emerald");
        c.hx().give(6, protect ? MenuKit.item("items.hyperion-protected-uuid") : "minecraft:diamond");
        c.hx().give(7, "minecraft:gold_ingot");
        c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
        if (sell) {
            c.hx().call("give", "slot", 10, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
        }
        c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(7).is(Items.GOLD_INGOT)
                && mc.player.getInventory().getItem(8).is(Items.NETHER_STAR)
                && (!sell || !mc.player.getInventory().getItem(10).isEmpty()), 80);
    }

    private static List<JsonObject> clicks(Session c, int from) {
        List<JsonObject> all = c.events("container.click");
        return new ArrayList<>(all.subList(from, all.size()));
    }

    private static String input(JsonObject e) {
        return e.get("input").getAsString();
    }

    private static void body(Session c, String mode) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the sorter is cheat-only");
            return;
        }
        boolean sell = mode.equals("sell") || mode.equals("nosell") || mode.equals("protect");
        boolean protect = mode.equals("protect");
        Object sellCfg = c.onClient(mc -> Mod.cfg(SELL));
        java.nio.file.Path p = c.onClient(mc -> (java.nio.file.Path) Mod.field(ISC, "CONFIG_PATH"));
        byte[] old = c.onClient(mc -> {
            try {
                return java.nio.file.Files.exists(p) ? java.nio.file.Files.readAllBytes(p) : null;
            } catch (java.io.IOException e) {
                throw new AssertionError(e);
            }
        });
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ISC, "TicksBetweenMoves", 2).set(ISC, "RandomExtraTicks", 0).set(ISC, "Instant", false)
                    .set(ISC, "FetchSacks", false).set(ISC, "SellDropFirst", !mode.equals("off"))
                    .set(SELL, "Enabled", !mode.equals("drop") && !mode.equals("bothoff"))
                    .set(SELL, "QuickDropEnabled", !mode.equals("bothoff"));
            c.ctx().runOnClient(mc -> {
                Mod.call(sellCfg, "setScreenTitlePattern", "(?i).*sell.*");
                if (!mode.equals("sell")) {
                    Mod.call(sellCfg, "addSellIdentity", protect ? "HYPERION" : "DIAMOND");
                }
                if (sell) {
                    Mod.call(sellCfg, "addSellIdentity", "ENCHANTED_DIAMOND");
                }
                if (protect) {
                    Object ip = Mod.cfg(IPC);
                    Mod.call(ip, "setEnabled", true);
                    Mod.call(ip, "setProtectItemEnabled", true);
                    Mod.call(ip, "addProtectedKey", "hx-hyp-1");
                    Mod.call(sellCfg, "addNeverSellIdentity", "ENCHANTED_DIAMOND");
                }
            });
            if (mode.equals("sell")) {
                c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", MenuKit.menu("menus.sell")));
            } else {
                c.hx().stub(null, "trades");
            }
            fill(c, sell, protect);
            Object layout = layout(c);
            long since = c.hx().head();
            int before = c.events("container.click").size();
            int chat = chatCount(c);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall(EXEC, "isRunning"), 800);
            c.ctx().waitTicks(10);
            List<JsonObject> cl = clicks(c, before);
            List<JsonObject> throwsOut = cl.stream().filter(e -> input(e).equals("THROW")).toList();
            List<String> cmds = c.hx().commands(since);
            boolean trades = cmds.stream().anyMatch(x -> x.equals("trades"));
            List<String> chats = chatSince(c, chat);
            int firstSort = -1;
            int lastThrow = -1;
            for (int i = 0; i < cl.size(); i++) {
                String in = input(cl.get(i));
                if (in.equals("THROW")) {
                    lastThrow = i;
                } else if ((in.equals("PICKUP") || in.equals("SWAP")) && firstSort < 0) {
                    firstSort = i;
                }
            }
            c.note(mode + ": clicks " + cl.stream().map(e -> e.get("slot").getAsInt() + ":" + input(e)).toList() + ", commands "
                    + cmds + ", sold " + c.events("sell.sold").size());
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD)), "the layout was not reached: no emerald in slot 0");
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(7).is(Items.GOLD_INGOT)
                    || mc.player.getInventory().getItem(1).is(Items.GOLD_INGOT)
                    || !mc.player.getInventory().getItem(7).isEmpty()), "the unlisted gold stack is gone");
            if (mode.equals("off")) {
                c.check(throwsOut.isEmpty(), "switch OFF but something was thrown: " + throwsOut.size());
                c.check(!trades, "switch OFF but /trades was sent: " + cmds);
                c.check(c.onClient(mc -> mc.player.getInventory().getItem(6).is(Items.DIAMOND)), "switch OFF but the diamond is gone");
                c.check(firstSort >= 0, "the sort made no clicks (nothing tested)");
                return;
            }
            if (protect) {
                c.check(throwsOut.isEmpty(), "a protected item was thrown: " + throwsOut.size());
                c.check(c.events("sell.sold").isEmpty(), "a never-sell item was sold: " + c.events("sell.sold"));
                c.check(c.onClient(mc -> mc.player.getInventory().getItem(6).is(Items.DIAMOND_SWORD)), "the protected Hyperion is gone");
                return;
            }
            int want = mode.equals("drop") ? 1 : 0; // a sale that fails or is switched off never throws
            c.check(throwsOut.size() == want, "want " + want + " throw(s), got " + throwsOut.size());
            if (mode.equals("nosell") || mode.equals("bothoff")) {
                c.check(c.onClient(mc -> mc.player.getInventory().getItem(6).is(Items.DIAMOND)), "the listed diamond left slot 6");
                c.check(chats.stream().anyMatch(t -> t.contains("nothing was sold")), "no 'nothing was sold' chat line: " + chats);
                c.check(firstSort >= 0, "the sort made no clicks (nothing tested)");
            }
            c.check(firstSort > lastThrow, "a sort click went out before the last throw: " + cl.stream().map(e -> input(e)).toList());
            if (mode.equals("drop")) {
                c.check(!trades, "Auto Sell is off but /trades was sent: " + cmds);
                c.check(c.onClient(mc -> !mc.player.getInventory().getItem(6).is(Items.DIAMOND)), "the listed diamond is still in slot 6");
            }
            if (mode.equals("bothoff")) {
                c.check(!trades, "Auto Sell is off but /trades was sent: " + cmds);
            }
            if (mode.equals("sell")) {
                c.check(trades, "the sorter never sent /trades: " + cmds);
                c.check(c.events("sell.sold").size() == 1 && c.events("sell.sold").get(0).get("skyblockId").getAsString()
                        .equals("ENCHANTED_DIAMOND"), "want the Enchanted Diamond sold once: " + c.events("sell.sold"));
                c.check(c.onClient(mc -> dev.testkit.compat.McCompat.screen(mc) == null), "a menu is still open after the sort");
            }
            if (mode.equals("nosell")) {
                c.check(trades, "the sorter never tried /trades: " + cmds);
                c.check(c.events("sell.sold").isEmpty(), "something was sold with no Trades menu");
                c.check(c.onClient(mc -> !mc.player.getInventory().getItem(10).isEmpty()), "the unsold Enchanted Diamonds are gone");
            }
        } finally {
            if ((Boolean) c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "isRunning"))) {
                c.ctx().runOnClient(mc -> Mod.staticCall(EXEC, "requestStop"));
            }
            c.ctx().runOnClient(mc -> {
                for (String id : new String[] {"DIAMOND", "HYPERION"}) {
                    Mod.call(sellCfg, "removeSellIdentity", id);
                }
                Mod.call(sellCfg, "removeSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(sellCfg, "removeNeverSellIdentity", "ENCHANTED_DIAMOND");
                if (protect) {
                    Mod.call(Mod.cfg(IPC), "toggleProtectedKey", "hx-hyp-1");
                }
            });
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", JsonNull.INSTANCE));
            MenuKit.reset(c);
            c.ctx().runOnClient(mc -> {
                try {
                    if (old == null) {
                        java.nio.file.Files.deleteIfExists(p);
                    } else {
                        java.nio.file.Files.write(p, old);
                    }
                } catch (java.io.IOException e) {
                    throw new AssertionError(e);
                }
                Mod.staticCall(ISC, "load");
            });
            InventoryCases.clearInv(c);
        }
    }

    /** The server refuses the sorter's first drop (puts the stack back): it goes again, and only then does the sort run. */
    static void refused(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the sorter is cheat-only");
            return;
        }
        Object sellCfg = c.onClient(mc -> Mod.cfg(SELL));
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ISC, "TicksBetweenMoves", 2).set(ISC, "RandomExtraTicks", 0).set(ISC, "Instant", false)
                    .set(ISC, "FetchSacks", false).set(ISC, "SellDropFirst", true).set(SELL, "Enabled", false)
                    .set(SELL, "QuickDropEnabled", true);
            c.ctx().runOnClient(mc -> Mod.call(sellCfg, "addSellIdentity", "DIAMOND"));
            fill(c, false, false);
            Object layout = layout(c);
            int before = c.events("container.click").size();
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the first drop", mc -> clicks(c, before).stream().anyMatch(e -> input(e).equals("THROW")), 100);
            c.hx().give(6, "minecraft:diamond");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall(EXEC, "isRunning"), 800);
            c.ctx().waitTicks(10);
            List<String> inputs = clicks(c, before).stream().map(SellDrop1204Cases::input).toList();
            long throwsOut = inputs.stream().filter("THROW"::equals).count();
            c.note("refused drop: clicks " + inputs);
            c.check(throwsOut == 2, "expected the refused drop once more (2 throws), got " + throwsOut);
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(0).is(Items.EMERALD)), "the layout was not reached");
        } finally {
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(EXEC, "requestStop");
                Mod.call(sellCfg, "removeSellIdentity", "DIAMOND");
            });
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }

    /** His container click in every tick while the sorter's own Trades visit sells six stacks, then drops (Grim, both configs). */
    static void sameTick(Session c) throws Exception {
        MenuKit.reset(c);
        InventoryCases.clearInv(c);
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: the sorter is cheat-only");
            return;
        }
        Object sellCfg = c.onClient(mc -> Mod.cfg(SELL));
        SameTick st = null;
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(ISC, "TicksBetweenMoves", 2).set(ISC, "RandomExtraTicks", 0).set(ISC, "Instant", false)
                    .set(ISC, "FetchSacks", false).set(ISC, "SellDropFirst", true).set(SELL, "Enabled", true);
            c.ctx().runOnClient(mc -> {
                Mod.call(sellCfg, "setScreenTitlePattern", "(?i).*sell.*");
                Mod.call(sellCfg, "addSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(sellCfg, "addSellIdentity", "DIAMOND");
            });
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", MenuKit.menu("menus.sell")));
            for (int i = 0; i < 6; i++) {
                c.hx().call("give", "slot", 9 + i, "stack", MenuKit.item("items.enchanted-diamond"), "count", 16);
            }
            c.hx().give(0, "minecraft:diamond");
            c.hx().give(1, "minecraft:emerald");
            c.hx().give(8, "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]");
            c.waitUntil("the stacks arrived", mc -> mc.player.getInventory().getItem(14).getCount() > 0
                    && mc.player.getInventory().getItem(8).is(Items.NETHER_STAR), 80);
            Object layout = c.onClient(mc -> {
                try {
                    return Mod.cls("invsort.InventoryLayout").getConstructor(String.class, Map.class)
                            .newInstance("hx-selldrop-same", Map.of(2, "EMERALD"));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
            st = SameTickMenu1105Cases.start(c);
            c.check(c.onClient(mc -> (Boolean) Mod.staticCall(EXEC, "start", layout)), "start returned false");
            c.waitUntil("the sorter to finish", mc -> !(Boolean) Mod.staticCall(EXEC, "isRunning"), 800);
            c.ctx().waitTicks(10);
            c.check(c.events("sell.sold").size() >= 6, "sold only " + c.events("sell.sold").size() + " of 6 stacks");
            c.check(c.onClient(mc -> mc.player.getInventory().getItem(2).is(Items.EMERALD)), "the layout was not reached");
            SameTick.judge(c, st, "sorter sell/drop", SameTick.Expect.SHARE);
            st = null;
        } finally {
            SameTickMenu1105Cases.stop(c, st);
            c.ctx().runOnClient(mc -> {
                Mod.staticCall(EXEC, "requestStop");
                Mod.call(sellCfg, "removeSellIdentity", "ENCHANTED_DIAMOND");
                Mod.call(sellCfg, "removeSellIdentity", "DIAMOND");
            });
            c.hx().call("menu.onCommand", Hx.args("name", "trades", "menu", JsonNull.INSTANCE));
            MenuKit.reset(c);
            InventoryCases.clearInv(c);
        }
    }
}
