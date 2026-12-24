package dev.testkit.gametest.menu;

import com.google.gson.JsonObject;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import net.minecraft.client.gui.screens.Screen;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>1223-menu-closed-screens</b> (mod leakstate-screens-1223): a closed chest is free to go. Chest Profit and others draw in
 * every container through {@code gui/BelowTooltip}, whose static map held each callback, the callback its screen, and the
 * screen its items, player and world. Six chests opened and closed: at most two may still be reachable (a feature's "last
 * screen" field each).
 */
final class ClosedScreens1223Cases {

    private static final int CHESTS = 6;

    private ClosedScreens1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-closed-screens", ClosedScreens1223Cases::closedScreens);
    }

    static void closedScreens(Session c) throws Exception {
        MenuKit.reset(c);
        List<WeakReference<Screen>> closed = new ArrayList<>();
        try {
            for (int i = 1; i <= CHESTS; i++) {
                String title = "Closed Chest " + i;
                Map<Integer, JsonObject> slots = new LinkedHashMap<>();
                slots.put(13, FlipCroesusCases.item("minecraft:diamond_sword", "§aItem " + i, "§7One line"));
                MenuKit.show(c, FlipCroesusCases.menu(title, 6, slots, Map.of()));
                MenuKit.awaitScreen(c, title, 100);
                c.ctx().waitTicks(4);
                closed.add(c.onClient(mc -> new WeakReference<>(McCompat.screen(mc))));
                MenuKit.reset(c);
                MenuKit.awaitNoScreen(c, 40);
            }
            WeakReference<Object> canary = new WeakReference<>(new Object());
            long alive = CHESTS;
            for (int i = 0; i < 12 && (canary.get() != null || alive > 0); i++) {
                System.gc();
                c.ctx().waitTicks(5);
                alive = closed.stream().filter(r -> r.get() != null).count();
            }
            c.note(alive + " of " + CHESTS + " closed chests are still reachable");
            c.check(canary.get() == null, "no garbage collection ran - nothing tested");
            c.check(alive <= 2, alive + " of " + CHESTS + " closed chests are still in memory");
        } finally {
            MenuKit.reset(c);
        }
    }
}
