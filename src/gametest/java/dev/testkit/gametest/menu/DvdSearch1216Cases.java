package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1216-menu-dvd-search-off (dvdsearch-1216): with DVD OFF the tab shows only its switch, but the menu search scan still
 * holds the list page and the per-DVD rows (Speed, Corner Sound, change color on corner hit), so a search finds them.
 * An origin jar's scan holds only the switch: FAIL.
 */
final class DvdSearch1216Cases {

    private static final String CFG = "dvd.DvdConfig";
    private static final String TAB = "com.killer560.hub.gui.tab.DvdTab";

    private DvdSearch1216Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1216-menu-dvd-search-off", DvdSearch1216Cases::searchOff);
    }

    private static List<String> labels(Session c, boolean scan) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                List<?> w = scan ? (List<?>) tab.getClass().getMethod("searchScanWidgets").invoke(tab)
                        : (List<?>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                        Runnable.class).invoke(tab, 0, 0, 360, (Runnable) () -> { });
                for (Object o : w) {
                    Object msg = o.getClass().getMethod("getMessage").invoke(o);
                    out.add(String.valueOf(msg.getClass().getMethod("getString").invoke(msg)).replaceAll("§.", "").trim());
                }
            } catch (ReflectiveOperationException e) {
                out.add("ERROR " + e);
            }
            return out;
        });
    }

    private static boolean has(List<String> labels, String prefix) {
        return labels.stream().anyMatch(l -> l.startsWith(prefix));
    }

    static void searchOff(Session c) throws Exception {
        Object was = c.onClient(mc -> Mod.get(CFG, "isDvdEnabled"));
        try {
            c.ctx().runOnClient(mc -> Mod.set(CFG, "setDvdEnabled", false));
            List<String> off = labels(c, false);
            c.note("tab off: " + off);
            c.check(off.size() == 1 && off.get(0).startsWith("DVD") && off.get(0).contains("OFF"),
                    "with DVD OFF the tab should show only its switch: " + off);
            List<String> scan = labels(c, true);
            c.note("scan: " + scan);
            for (String row : new String[]{"+ Add New DVD", "Speed", "Corner Sound", "Change color on corner hit", "Background"}) {
                c.check(has(scan, row), "the menu search scan should find '" + row + "' while DVD is OFF: " + scan);
            }
            c.ctx().runOnClient(mc -> Mod.set(CFG, "setDvdEnabled", true));
            List<String> on = labels(c, false);
            c.check(has(on, "+ Add New DVD") && !has(on, "Corner Sound"),
                    "with DVD ON the tab shows the list page, not the per-DVD pages: " + on);
        } finally {
            c.ctx().runOnClient(mc -> Mod.set(CFG, "setDvdEnabled", Boolean.TRUE.equals(was)));
        }
    }
}
