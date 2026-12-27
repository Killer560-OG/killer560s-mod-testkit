package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;

import java.util.List;

/**
 * Wardrobe Keybinds and Auto Close On Change (killer560, 2026-12-13: "can you add in wardrobe keybinds ... with an option
 * for auto close on change"; mod branch wardrobekeys-1213). The fake Wardrobe page: slot 1 (menu slot 36) Ready, 2 (37)
 * Equipped, 3 (38) Empty, 4 (39) Locked, 5 (40) Ready, next page 53; a click on a Ready dye turns it Equipped, as
 * Hypixel does. Every case runs on the session's GrimAC server and fails on any flag.
 * <ul>
 *   <li>1366: Only In Menu: nothing outside the menu; Ready slots are clicked, Equipped/Empty/Locked never; the arrow.</li>
 *   <li>1367: Auto Close On Change: the menu closes on a later tick than the click once the set reads Equipped; a second
 *       press before that is swallowed; a swap the server never confirms leaves the menu open.</li>
 *   <li>1368: Open, Swap, Close: one /wardrobe, one click, one close; an equipped or empty slot is not clicked.</li>
 *   <li>1369: Loadout Keybinds with Auto Close On Change: closes after Hypixel's equip line; off (default) stays open.</li>
 *   <li>1370: off by default, nine mode rows, the Auto Close On Change row on both tabs saves.</li>
 *   <li>1371/1372: HIS click in the menu in every tick while Open, Swap, Close / auto close click and close.</li>
 *   <li>1374: an opened wardrobe page is searchable (armor only) and never enters the Storage Overlay's cache.</li>
 *   <li>1375: the Storage Overlay drops a wardrobe page (and its custom name) an older version saved, from memory and
 *       from the file, draws only Ender Chest pages and backpacks, and opening the wardrobe adds no panel.</li>
 *   <li>1376: a loadout that offers "click to equip" stays open until the server says it is on (killer560: keep that
 *       wait), sends nothing else meanwhile, and closes once the equip line comes.</li>
 *   <li>1377: HIS click in the menu in every tick while that close goes out.</li>
 * </ul>
 */
final class WardrobeKeyCases {

    private static final String WCFG = "loadoutkeybinds.WardrobeKeybindsConfig";
    private static final String LCFG = "loadoutkeybinds.LoadoutKeybindsConfig";
    private static final String MODE = LCFG + "$Mode";
    private static final String TITLE = "Wardrobe (1/2)";
    /** GLFW number-row codes: 1 is 49. */
    private static final int KEY_1 = 49;
    private static final int RIGHT = 262;
    private static final int LEFT = 263;

    private WardrobeKeyCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1366-menu-wardrobe-keys", WardrobeKeyCases::keys);
        MenuSuite.test(s, "1367-menu-wardrobe-autoclose", WardrobeKeyCases::autoClose);
        MenuSuite.test(s, "1368-menu-wardrobe-osc", WardrobeKeyCases::openSwapClose);
        MenuSuite.test(s, "1369-menu-loadout-autoclose", WardrobeKeyCases::loadoutAutoClose);
        MenuSuite.test(s, "1370-menu-wardrobe-settings", WardrobeKeyCases::settings);
        MenuSuite.test(s, "1371-menu-wardrobe-same-osc", c -> sameTick(c, true));
        MenuSuite.test(s, "1372-menu-wardrobe-same-autoclose", c -> sameTick(c, false));
        MenuSuite.test(s, "1373-menu-wardrobe-armorsets", WardrobeKeyCases::armorSets);
        MenuSuite.test(s, "1374-menu-wardrobe-armor-cache", WardrobeKeyCases::armorCache);
        MenuSuite.test(s, "1375-menu-storageoverlay-no-wardrobe", WardrobeKeyCases::overlayNoWardrobe);
        MenuSuite.test(s, "1223-menu-keymenu-pages", WardrobeKeyCases::pageLimits);
        MenuSuite.test(s, "1223-menu-wardrobe-open-key", WardrobeKeyCases::openKey);
        MenuSuite.test(s, "1376-menu-loadout-autoclose-waits", WardrobeKeyCases::loadoutWaits);
        MenuSuite.test(s, "1377-menu-loadout-same-autoclose", WardrobeKeyCases::loadoutSameTick);
    }

    // ---- fixtures ------------------------------------------------------------------------------------------------

    private static String dye(String item, String name, String lore) {
        return "{\"item\":\"minecraft:" + item + "\",\"name\":\"" + name + "\",\"lore\":[\"" + lore + "\"]}";
    }

    private static JsonObject wardrobe(boolean confirms) {
        String on1 = confirms ? "\"on\":{\"36\":{\"set\":{\"36\":" + dye("lime_dye", "§7Slot 1: §aEquipped", "§7On") + "}},"
                + "\"40\":{\"set\":{\"40\":" + dye("lime_dye", "§7Slot 5: §aEquipped", "§7On") + "}}}," : "";
        return MenuKit.obj("{\"title\":\"" + TITLE + "\",\"rows\":6,\"fill\":true," + on1 + "\"slots\":{"
                + "\"36\":" + dye("pink_dye", "§7Slot 1: §dReady", "§eClick to equip this set!") + ","
                + "\"37\":" + dye("lime_dye", "§7Slot 2: §aEquipped", "§eClick to unequip this set!") + ","
                + "\"38\":" + dye("gray_dye", "§7Slot 3: §cEmpty", "§7Nothing here") + ","
                + "\"39\":" + dye("red_dye", "§7Slot 4: §cLocked", "§7Requires a rank") + ","
                + "\"40\":" + dye("pink_dye", "§7Slot 5: §dReady", "§eClick to equip this set!") + ","
                + "\"53\":{\"item\":\"minecraft:arrow\",\"name\":\"§aNext Page\"}}}");
    }

    /** Runs {@code body} with {@code cfgName} on, {@code autoClose} and slot 1/2/3/5 in {@code mode}; restores after. */
    private static void with(Session c, String cfgName, String command, boolean autoClose, String mode, Session.Case body)
            throws Exception {
        MenuKit.reset(c);
        int held = c.onClient(mc -> mc.player.getInventory().getSelectedSlot());
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(cfgName, "Enabled", true).set(cfgName, "AutoClose", autoClose);
            modes(c, cfgName, mode);
            body.run(c);
        } finally {
            c.hx().call("menu.onCommand", "name", command, "menu", null);
            modes(c, cfgName, "ONLY_IN_MENU");
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(held));
            MenuKit.reset(c);
        }
    }

    private static void modes(Session c, String cfgName, String mode) {
        c.ctx().runOnClient(mc -> {
            Object o = Mod.cfg(cfgName);
            for (int i = 0; i < 9; i++) {
                Mod.call(o, "setSlotMode", i, Mod.enumValue(MODE, mode));
            }
        });
    }

    private static void press(Session c, int glfw) {
        c.ctx().getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(glfw), 3);
    }

    private static void key(Session c, int slot) {
        press(c, KEY_1 + slot - 1);
    }

    private static long sent(Session c, String command) {
        return c.commands().stream().filter(command::equals).count();
    }

    private static int clicks(Session c) {
        return c.events("container.click").size();
    }

    private static void open(Session c, JsonObject spec) {
        MenuKit.show(c, spec);
        MenuKit.awaitScreen(c, spec.get("title").getAsString(), 100);
        c.ctx().waitTicks(5);
    }

    private static void awaitClosed(Session c) {
        c.waitUntil("the menu closed", mc -> !c.events("container.close").isEmpty() && McCompat.screen(mc) == null, 200);
        c.ctx().waitTicks(5);
    }

    private static void closedAfterClick(Session c, int slot) {
        List<JsonObject> clicks = c.events("container.click");
        List<JsonObject> closes = c.events("container.close");
        c.check(clicks.size() == 1 && clicks.get(0).get("slot").getAsInt() == slot, "want one click on " + slot + ": " + clicks);
        c.check(closes.size() == 1, "want one close: " + closes);
        c.check(closes.get(0).get("tick").getAsLong() > clicks.get(0).get("tick").getAsLong(),
                "close not after the click: " + clicks + " " + closes);
    }

    // ---- cases ---------------------------------------------------------------------------------------------------

    static void keys(Session c) throws Exception {
        with(c, WCFG, "wardrobe", false, "ONLY_IN_MENU", s -> {
            c.ctx().waitTicks(3);
            key(c, 1);
            c.ctx().waitTicks(20);
            c.check(sent(c, "wardrobe") == 0 && clicks(c) == 0, "a key outside the menu acted: " + c.commands());
            open(c, wardrobe(true));
            for (int slot = 2; slot <= 4; slot++) {
                key(c, slot);
                c.ctx().waitTicks(8);
                c.check(clicks(c) == 0, "slot " + slot + " (equipped/empty/locked) was clicked: " + c.events("container.click"));
            }
            key(c, 1);
            c.waitUntil("the click on slot 1", mc -> clicks(c) >= 1, 60);
            c.ctx().waitTicks(10);
            key(c, 1); // now equipped: a second press would unequip it
            c.ctx().waitTicks(10);
            List<JsonObject> got = c.events("container.click");
            c.check(got.size() == 1 && got.get(0).get("slot").getAsInt() == 36
                    && got.get(0).get("input").getAsString().equals("PICKUP"), "want one PICKUP on 36: " + got);
            c.check(TITLE.equals(c.onClient(MenuKit::screenTitle)), "the menu closed with Auto Close off");
            press(c, RIGHT);
            c.waitUntil("the page arrow", mc -> clicks(c) >= 2, 60);
            c.check(c.events("container.click").get(1).get("slot").getAsInt() == 53, "the arrow clicked "
                    + c.events("container.click").get(1));
            c.note("Ready clicked once; Equipped, Empty and Locked never; arrow 53; menu stayed open");
        });
    }

    static void autoClose(Session c) throws Exception {
        with(c, WCFG, "wardrobe", true, "ONLY_IN_MENU", s -> {
            open(c, wardrobe(true));
            c.ctx().getInput().holdKey(dev.testkit.compat.McKeys.nat(KEY_1 + 4));
            c.ctx().getInput().releaseKey(dev.testkit.compat.McKeys.nat(KEY_1 + 4));
            c.ctx().getInput().holdKey(dev.testkit.compat.McKeys.nat(KEY_1));
            c.ctx().getInput().releaseKey(dev.testkit.compat.McKeys.nat(KEY_1));
            awaitClosed(c);
            closedAfterClick(c, 40);
        });
        with(c, WCFG, "wardrobe", true, "ONLY_IN_MENU", s -> {
            int clicksBefore = clicks(c);
            int closesBefore = c.events("container.close").size();
            open(c, wardrobe(false));
            key(c, 1);
            c.waitUntil("the click", mc -> clicks(c) == clicksBefore + 1, 60);
            Thread.sleep(3500);
            c.ctx().waitTicks(20);
            c.check(c.events("container.close").size() == closesBefore, "closed although the swap never showed");
            c.check(TITLE.equals(c.onClient(MenuKit::screenTitle)), "the menu is gone");
            c.note("closed once the set read Equipped, second press swallowed; unconfirmed swap left the menu open");
        });
    }

    static void openSwapClose(Session c) throws Exception {
        with(c, WCFG, "wardrobe", false, "OPEN_SWAP_CLOSE", s -> {
            c.hx().call("menu.onCommand", "name", "wardrobe", "menu", wardrobe(true));
            c.ctx().runOnClient(mc -> mc.player.getInventory().setSelectedSlot(3));
            c.ctx().waitTicks(3);
            key(c, 1);
            awaitClosed(c);
            closedAfterClick(c, 36);
            c.check(sent(c, "wardrobe") == 1, "want one /wardrobe: " + c.commands());
            c.check(c.onClient(mc -> mc.player.getInventory().getSelectedSlot()) == 3, "the key switched the hotbar");
            for (int slot = 2; slot <= 3; slot++) {
                LogTap.install();
                long mark = LogTap.mark();
                int closes = c.events("container.close").size();
                key(c, slot);
                c.waitUntil("closed again", mc -> c.events("container.close").size() > closes && McCompat.screen(mc) == null, 200);
                c.ctx().waitTicks(5);
                c.check(clicks(c) == 1, "slot " + slot + " was clicked: " + c.events("container.click"));
                boolean said = LogTap.since(mark).stream().anyMatch(l -> l.contains("is empty or locked"));
                c.check(said == (slot == 3), "slot " + slot + " chat line said=" + said);
            }
            c.note("/wardrobe, one click on 36, closed; equipped slot 2 and empty slot 3 never clicked");
        });
    }

    static void loadoutAutoClose(Session c) throws Exception {
        JsonObject menu = MenuKit.menu("menus.loadout");
        menu.add("on", MenuKit.obj("{\"14\":{\"chat\":\"§aYou equipped Loadout 1!\"}}"));
        menu.add("slots", MenuKit.obj("{\"14\":{\"item\":\"minecraft:diamond_helmet\",\"name\":\"Loadout 1\"}}"));
        with(c, LCFG, "loadouts", false, "ONLY_IN_MENU", s -> {
            open(c, menu);
            key(c, 1);
            c.waitUntil("the click", mc -> clicks(c) == 1, 60);
            c.ctx().waitTicks(20);
            c.check(c.events("container.close").isEmpty(), "closed with Auto Close off");
        });
        with(c, LCFG, "loadouts", true, "ONLY_IN_MENU", s -> {
            int before = clicks(c);
            open(c, menu);
            key(c, 1);
            awaitClosed(c);
            List<JsonObject> closes = c.events("container.close");
            c.check(clicks(c) == before + 1 && !closes.isEmpty(), "no click then close: " + c.events("container.click"));
            c.check(closes.get(closes.size() - 1).get("tick").getAsLong()
                    > c.events("container.click").get(before).get("tick").getAsLong(), "close not after the click");
            c.note("off: stayed open; on: closed after the equip line");
        });
    }

    private static JsonObject equippableLoadout() {
        JsonObject menu = MenuKit.menu("menus.loadout");
        menu.add("on", MenuKit.obj("{}"));
        menu.add("slots", MenuKit.obj("{\"14\":{\"item\":\"minecraft:diamond_helmet\",\"name\":\"Loadout 1\","
                + "\"lore\":[\"§eLeft-click to equip!\",\"§eRight-click to edit!\"]}}"));
        return menu;
    }

    private static void refuseClicks(Session c, boolean on) {
        c.hx().call("click.refuse", "on", on, "input", "PICKUP", "delayTicks", 0);
    }

    static void loadoutWaits(Session c) throws Exception {
        with(c, LCFG, "loadouts", true, "ONLY_IN_MENU", s -> {
            try {
                refuseClicks(c, true);
                open(c, equippableLoadout());
                key(c, 1);
                c.waitUntil("the loadout's click", mc -> clicks(c) == 1, 40);
                c.ctx().waitTicks(30);
                c.check(c.events("container.close").isEmpty(), "the menu closed before the server answered the click");
                c.hx().call("chat", "text", "§aYou equipped Loadout 1!");
                awaitClosed(c);
                c.check(clicks(c) == 1 && sent(c, "loadouts") == 0, "more than one click went out: " + c.commands());
                c.note("open 30 ticks without an answer, closed after the equip line");
            } finally {
                refuseClicks(c, false);
            }
        });
    }

    static void loadoutSameTick(Session c) throws Exception {
        with(c, LCFG, "loadouts", true, "ONLY_IN_MENU", s -> {
            SameTick st = null;
            try {
                JsonObject menu = equippableLoadout();
                menu.add("on", MenuKit.obj("{\"14\":{\"chat\":\"§aYou equipped Loadout 1!\"}}"));
                st = c.onClient(mc -> SameTick.start(SameTick.Act.SCREEN_CLICK, 1,
                        p -> p instanceof ServerboundContainerClickPacket || p instanceof ServerboundContainerClosePacket, 4, 5));
                open(c, menu);
                key(c, 1);
                awaitClosed(c);
                c.check(c.events("container.click").stream().anyMatch(e -> e.get("slot").getAsInt() == 14),
                        "the loadout was never clicked: " + c.events("container.click"));
                SameTick.judge(c, st, "loadout auto close", SameTick.Expect.SHARE);
                st = null;
            } finally {
                if (st != null) {
                    SameTick left = st;
                    c.onClient(mc -> {
                        left.close();
                        return null;
                    });
                }
            }
        });
    }

    /** Hypixel's renamed menu as captured on 12-14: "(1/3) Armor Sets", gray Ready dyes, previous 45, next 53. */
    private static JsonObject armorSets(int page) {
        String worn = dye("lime_dye", "§7Slot 2: §aEquipped", "§eClick to unequip!");
        return MenuKit.obj("{\"title\":\"(" + page + "/3) Armor Sets\",\"rows\":6,\"fill\":true,"
                + "\"on\":{\"37\":{\"set\":{\"37\":" + worn + "}}},\"slots\":{"
                + "\"36\":" + dye("lime_dye", "§7Slot 1: §aEquipped", "§eClick to unequip!") + ","
                + "\"37\":" + dye("gray_dye", "§7Slot 2: §aReady", "§eClick to equip!") + ","
                + "\"38\":" + dye("gray_dye", "§7Slot 3: §cEmpty", "§7This slot contains no items.") + ","
                + "\"40\":" + dye("red_dye", "§7Slot 5: §cLocked", "§7Unlock more slots from:") + ","
                + "\"45\":{\"item\":\"minecraft:arrow\",\"name\":\"§aPrevious Page\"},"
                + "\"49\":{\"item\":\"minecraft:barrier\",\"name\":\"§cClose\"},"
                + "\"53\":{\"item\":\"minecraft:arrow\",\"name\":\"§aNext Page\"}}}");
    }

    static void armorSets(Session c) throws Exception {
        with(c, WCFG, "wardrobe", false, "OPEN_SWAP_CLOSE", s -> {
            c.hx().call("menu.onCommand", "name", "wardrobe", "menu", armorSets(1));
            c.ctx().waitTicks(3);
            key(c, 2);
            awaitClosed(c);
            closedAfterClick(c, 37);
        });
        with(c, WCFG, "wardrobe", false, "ONLY_IN_MENU", s -> {
            int before = clicks(c);
            open(c, armorSets(2));
            for (int slot : new int[] {1, 3, 5}) {
                key(c, slot);
                c.ctx().waitTicks(8);
            }
            c.check(clicks(c) == before, "an equipped/empty/locked slot was clicked: " + c.events("container.click"));
            key(c, 2);
            c.waitUntil("the click on slot 2", mc -> clicks(c) == before + 1, 60);
            c.ctx().waitTicks(8);
            press(c, RIGHT);
            c.waitUntil("next page", mc -> clicks(c) == before + 2, 60);
            press(c, LEFT);
            c.waitUntil("previous page", mc -> clicks(c) == before + 3, 60);
            List<JsonObject> got = c.events("container.click");
            int[] want = {37, 53, 45};
            for (int i = 0; i < 3; i++) {
                c.check(got.get(before + i).get("slot").getAsInt() == want[i], "click " + i + ": " + got.get(before + i));
            }
        });
        String[][] keys = {{"(2/3) Armor Sets", "|wardrobe_2"}, {"(1/3) Pets", "|pets_1"},
                {"(2/2) Equipment Sets", "|eqwardrobe_2"}};
        for (String[] k : keys) {
            String got = c.onClient(mc -> (String) Mod.staticCall("storagesearch.StorageSearchFeature", "extraKeyForTitle", k[0]));
            c.check(got != null && got.endsWith(k[1]), "Storage Search does not read '" + k[0] + "': " + got);
        }
        c.note("Armor Sets: Ready clicked (menu slot 37), others never, arrows 53/45; Storage Search reads the new titles");
    }

    /** In both menus the page keys do nothing past the first and the last page, and click the right arrow otherwise. */
    static void pageLimits(Session c) throws Exception {
        for (boolean wardrobe : new boolean[] {false, true}) {
            JsonObject first = wardrobe ? armorSets(1) : MenuKit.menu("menus.loadout");
            JsonObject last = wardrobe ? armorSets(3) : MenuKit.menu("menus.loadout");
            if (!wardrobe) {
                last.addProperty("title", "(2/2) Loadout");
            }
            with(c, wardrobe ? WCFG : LCFG, wardrobe ? "wardrobe" : "loadouts", false, "ONLY_IN_MENU", s -> {
                int before = clicks(c);
                open(c, first);
                press(c, LEFT);
                c.ctx().waitTicks(10);
                c.check(clicks(c) == before, "Previous Page clicked on the first page: " + c.events("container.click"));
                press(c, RIGHT);
                c.waitUntil("the next page click", mc -> clicks(c) == before + 1, 60);
                open(c, last);
                press(c, RIGHT);
                c.ctx().waitTicks(10);
                c.check(clicks(c) == before + 1, "Next Page clicked on the last page: " + c.events("container.click"));
                press(c, LEFT);
                c.waitUntil("the previous page click", mc -> clicks(c) == before + 2, 60);
                List<Integer> slots = c.events("container.click").subList(before, before + 2).stream()
                        .map(e -> e.get("slot").getAsInt()).toList();
                c.check(slots.equals(wardrobe ? List.of(53, 45) : List.of(44, 17)), first.get("title") + ": arrows " + slots);
                c.note(first.get("title") + " and " + last.get("title") + ": clicked only " + slots);
            });
        }
    }

    /** Open Wardrobe key: /wardrobe once per press, held or not; nothing with a menu open or no key set. */
    static void openKey(Session c) throws Exception {
        int open = 327; // keypad 7
        with(c, WCFG, "wardrobe", false, "ONLY_IN_MENU", s -> {
            c.hx().call("menu.onCommand", "name", "wardrobe", "menu", armorSets(1));
            c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(WCFG), "setOpenKey", open));
            try {
                c.ctx().waitTicks(3);
                c.ctx().getInput().holdKeyFor(dev.testkit.compat.McKeys.nat(open), 15);
                MenuKit.awaitScreen(c, "(1/3) Armor Sets", 100);
                press(c, open);
                c.ctx().waitTicks(10);
                c.check(sent(c, "wardrobe") == 1, "one held press, then one with the menu open: " + c.commands());
                MenuKit.reset(c);
                press(c, open);
                MenuKit.awaitScreen(c, "(1/3) Armor Sets", 100);
                c.check(sent(c, "wardrobe") == 2, "a second press: " + c.commands());
                MenuKit.reset(c);
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(WCFG), "setOpenKey", -1));
                press(c, open);
                c.ctx().waitTicks(10);
                c.check(sent(c, "wardrobe") == 2 && clicks(c) == 0, "with no key set: " + c.commands());
                c.note("/wardrobe once per press, none with the menu open or no key set");
            } finally {
                c.ctx().runOnClient(mc -> Mod.call(Mod.cfg(WCFG), "setOpenKey", -1));
            }
        });
    }

    private static String piece(String item, String name) {
        return "{\"item\":\"minecraft:" + item + "\",\"name\":\"" + name + "\"}";
    }

    private static final String OCACHE = "storageoverlay.StorageOverlayCache";
    private static final String OCFG = "storageoverlay.StorageOverlayConfig";

    /** Armor in rows 0-35 (a set per column), panes for empty/locked sets, dyes in 36-44. */
    private static JsonObject armorPage() {
        return MenuKit.obj("{\"title\":\"(1/3) Armor Sets\",\"rows\":6,\"fill\":true,\"slots\":{"
                    + "\"0\":" + piece("leather_helmet", "Zorpal Helm") + ","
                    + "\"9\":" + piece("leather_chestplate", "Zorpal Plate") + ","
                    + "\"18\":" + piece("leather_leggings", "Zorpal Legs") + ","
                    + "\"27\":" + piece("leather_boots", "Zorpal Boots") + ","
                    + "\"2\":" + piece("yellow_stained_glass_pane", "Slot 3 Helmet") + ","
                    + "\"36\":" + dye("lime_dye", "§7Slot 1: §aEquipped", "§eClick to unequip!") + ","
                    + "\"37\":" + dye("gray_dye", "§7Slot 2: §aReady", "§eClick to equip!") + "}}");
    }

    /** The overlay's keys for this account and profile that are not an Ender Chest page or a backpack. */
    private static String overlayOthers(Session c) {
        return c.onClient(mc -> {
            List<String> out = new java.util.ArrayList<>();
            for (Object k : (List<?>) Mod.call(Mod.staticCall(OCACHE, "getInstance"), "knownKeysFor",
                    Mod.staticCall(Mod.storagePages(), "accountProfilePrefix"))) {
                String local = k.toString().substring(k.toString().lastIndexOf('|') + 1);
                if (!local.startsWith("enderchest_") && !local.startsWith("backpack_")) out.add(local);
            }
            return out.toString();
        });
    }

    static void armorCache(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set("storagesearch.StorageSearchConfig", "Enabled", true);
            MenuKit.show(c, armorPage());
            MenuKit.awaitScreen(c, "(1/3) Armor Sets", 100);
            c.ctx().waitTicks(10);
            MenuKit.reset(c); // the close is what records the search's page
            c.check(overlayOthers(c).equals("[]"), "the Storage Overlay cached the wardrobe: " + overlayOthers(c));
            c.check(hits(c, "zorpal") == 4, "Storage Search armor hits: " + hits(c, "zorpal"));
            c.check(hits(c, "slot") == 0 && hits(c, "ready") == 0,
                    "Storage Search lists dyes or panes: " + hits(c, "slot") + " / " + hits(c, "ready"));
            c.note("4 armor hits in Storage Search; nothing but storage pages in the overlay's cache");
        } finally {
            MenuKit.reset(c);
        }
    }

    /** The panels the overlay laid out last frame, by local key. */
    private static String panels() {
        List<String> out = new java.util.ArrayList<>();
        for (Object k : ((java.util.Map<?, ?>) Mod.field("storageoverlay.StorageOverlayFeature", "lastPanelBounds")).keySet()) {
            out.add(k.toString().substring(k.toString().lastIndexOf('|') + 1));
        }
        return out.toString();
    }

    private static boolean fileHas(String key) {
        java.nio.file.Path file = (java.nio.file.Path) Mod.field(OCACHE, "CACHE_PATH");
        try {
            return java.nio.file.Files.exists(file) && java.nio.file.Files.readString(file).contains(key);
        } catch (java.io.IOException e) {
            return false; // mid-write: asked again next tick
        }
    }

    static void overlayNoWardrobe(Session c) throws Exception {
        MenuKit.reset(c);
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            // What an older version left behind: a wardrobe page in the cache file and a custom name for it.
            String ward = c.onClient(mc -> {
                String key = (String) Mod.staticCall(Mod.storagePages(), "storageKey", "wardrobe_1");
                Mod.call(Mod.staticCall(OCACHE, "getInstance"), "put", key,
                        List.of(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.LEATHER_HELMET)));
                Mod.call(Mod.cfg(OCFG), "setCustomName", key, "Old Wardrobe");
                Mod.call(Mod.cfg(OCFG), "save");
                return key;
            });
            c.waitUntil("the old wardrobe page to reach the cache file", mc -> fileHas(ward), 100);
            c.onClient(mc -> {
                Mod.staticCall(OCACHE, "load");
                Mod.staticCall(OCFG, "load");
                return null;
            });
            c.check(overlayOthers(c).equals("[]"), "a saved wardrobe page was loaded: " + overlayOthers(c));
            c.check(c.onClient(mc -> Mod.call(Mod.cfg(OCFG), "getCustomName", ward)) == null,
                    "the wardrobe page's custom name was loaded");
            c.waitUntil("the wardrobe page to leave the cache file", mc -> !fileHas(ward), 100);
            c.onClient(mc -> Mod.call(Mod.cfg(OCFG), "save")); // the name leaves the settings file too
            cfg.set(OCFG, "Enabled", true);

            MenuKit.show(c, MenuKit.menu("menus.ender-chest-1"));
            MenuKit.awaitScreen(c, "Ender Chest (1/9)", 100);
            c.waitUntil("the overlay to draw Ender Chest 1", mc -> panels().contains("enderchest_1"), 100);
            String before = c.onClient(mc -> panels());
            c.check(!before.contains("wardrobe"), "the overlay drew a wardrobe panel: " + before);

            MenuKit.reset(c);
            MenuKit.show(c, armorPage());
            MenuKit.awaitScreen(c, "(1/3) Armor Sets", 100);
            c.ctx().waitTicks(10);
            MenuKit.reset(c);
            c.check(overlayOthers(c).equals("[]"), "opening the wardrobe added a page: " + overlayOthers(c));
            MenuKit.show(c, MenuKit.menu("menus.ender-chest-1"));
            MenuKit.awaitScreen(c, "Ender Chest (1/9)", 100);
            c.ctx().waitTicks(10);
            String after = c.onClient(mc -> panels());
            c.check(after.contains("enderchest_1") && after.equals(before),
                    "panels changed after the wardrobe was opened: " + before + " -> " + after);
            c.note("old wardrobe page dropped from memory and file; panels " + after + " before and after opening the wardrobe");
        } finally {
            MenuKit.reset(c);
        }
    }

    private static int hits(Session c, String query) {
        return c.onClient(mc -> ((List<?>) Mod.call(Mod.staticCall("storagesearch.StorageSearchIndex", "build", false),
                "filter", query, false, false)).size());
    }

    static void settings(Session c) throws Exception {
        MenuKit.reset(c);
        String report = c.onClient(mc -> {
            Object cfg = Mod.cfg(WCFG);
            boolean wasOn = (Boolean) Mod.call(cfg, "isAutoClose");
            Object fresh;
            try {
                java.lang.reflect.Constructor<?> k = Mod.cls(WCFG).getDeclaredConstructor();
                k.setAccessible(true);
                fresh = k.newInstance();
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            if ((Boolean) Mod.call(fresh, "isEnabled") || (Boolean) Mod.call(fresh, "isAutoClose")) {
                throw new AssertionError("Wardrobe Keybinds is not off by default");
            }
            Mod.call(cfg, "setEnabled", true);
            Mod.call(cfg, "setAutoClose", false);
            // A tab leaves its key rows out while its feature is off.
            Object loadout = Mod.cfg("loadoutkeybinds.LoadoutKeybindsConfig");
            boolean loadoutOn = (Boolean) Mod.call(loadout, "isEnabled");
            Mod.call(loadout, "setEnabled", true);
            for (String tabName : new String[]{"WardrobeKeybindsTab", "LoadoutKeybindsTab"}) {
                Object tab;
                try {
                    tab = Mod.cls("gui.tab." + tabName).getConstructor().newInstance();
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(tabName + ": " + e, e);
                }
                @SuppressWarnings("unchecked")
                List<AbstractWidget> all = (List<AbstractWidget>) Mod.call(tab, "buildWidgets", 0, 0, 300, (Runnable) () -> {
                });
                long modeRows = all.stream().filter(w -> w.getMessage().getString().matches("Slot \\d+ Mode: .*")).count();
                if (modeRows != (tabName.startsWith("Wardrobe") ? 9 : 12)) {
                    throw new AssertionError(tabName + " has " + modeRows + " mode rows");
                }
                AbstractWidget auto = all.stream().filter(w -> w.getMessage().getString().startsWith("Auto Close On Change"))
                        .findFirst().orElseThrow(() -> new AssertionError(tabName + " has no Auto Close On Change row"));
                if (tabName.startsWith("Wardrobe")) {
                    Mod.call(auto, "press");
                    Mod.staticCall(WCFG, "load");
                    if (!(Boolean) Mod.call(Mod.cfg(WCFG), "isAutoClose")) {
                        throw new AssertionError("Auto Close On Change was not saved");
                    }
                }
            }
            Mod.call(Mod.cfg("loadoutkeybinds.LoadoutKeybindsConfig"), "setEnabled", loadoutOn);
            Object now = Mod.cfg(WCFG);
            Mod.call(now, "setAutoClose", wasOn);
            Mod.call(now, "setEnabled", false);
            Mod.call(now, "save");
            return "off by default; 9 and 12 mode rows; Auto Close On Change saves";
        });
        c.note(report);
    }

    static void sameTick(Session c, boolean osc) throws Exception {
        with(c, WCFG, "wardrobe", !osc, osc ? "OPEN_SWAP_CLOSE" : "ONLY_IN_MENU", s -> {
            SameTick st = null;
            try {
                c.hx().call("menu.onCommand", "name", "wardrobe", "menu", wardrobe(true));
                st = c.onClient(mc -> SameTick.start(SameTick.Act.SCREEN_CLICK, 1,
                        p -> p instanceof ServerboundContainerClickPacket || p instanceof ServerboundContainerClosePacket, 4, 5));
                if (!osc) {
                    open(c, wardrobe(true));
                }
                key(c, 1);
                awaitClosed(c);
                c.check(c.events("container.click").stream().anyMatch(e -> e.get("slot").getAsInt() == 36),
                        "the set was never clicked: " + c.events("container.click"));
                SameTick.judge(c, st, osc ? "wardrobe open swap close" : "wardrobe auto close", SameTick.Expect.SHARE);
                st = null;
            } finally {
                if (st != null) {
                    SameTick left = st;
                    c.onClient(mc -> {
                        left.close();
                        return null;
                    });
                }
            }
        });
    }
}
