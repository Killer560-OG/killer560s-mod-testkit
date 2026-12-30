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

import static dev.testkit.gametest.menu.WardrobeKeyCases.*;

/** 1223-menu-keymenu-pages and 1223-menu-wardrobe-open-key. */
final class MenuPageKeys1229Cases {

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-keymenu-pages", MenuPageKeys1229Cases::pageLimits);
        MenuSuite.test(s, "1223-menu-wardrobe-open-key", MenuPageKeys1229Cases::openKey);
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
}
