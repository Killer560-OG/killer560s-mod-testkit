package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1223-menu-autopilot-sellfull (mod ac-autosell-full-1223): the Dungeons Autopilot tab has a Sell When Nearly Full switch,
 * OFF on a fresh config, with its Free Slots Left slider right under it only while it is ON (the menu search scan finds it
 * while it is OFF), reading 2 by default and holding to 1-5; both values save and load back. An origin jar has no row: FAIL.
 * Legit jar: the tab builds nothing.
 * <p>
 * 1227-menu-autopilot-sellstart (mod sell-at-start-1227): the Sell at Run Start switch, OFF on a fresh config, right under
 * Sell When Nearly Full while that is OFF and under its slider while it is ON, its own value, saved and loaded back.
 */
final class SellFull1223MenuCases {

    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String TAB = "com.killer560.hub.gui.tab.AutoClearTab";
    private static final String SWITCH = "Sell When Nearly Full:";
    private static final String SLOTS = "Free Slots Left";

    private SellFull1223MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-autopilot-sellfull", SellFull1223MenuCases::sellFull);
        MenuSuite.test(s, "1227-menu-autopilot-sellstart", SellFull1223MenuCases::sellStart);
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
                    out.add(String.valueOf(msg.getClass().getMethod("getString").invoke(msg)).replaceAll("\u00a7.", "").trim());
                }
            } catch (ReflectiveOperationException e) {
                out.add("ERROR " + e);
            }
            return out;
        });
    }

    private static int at(List<String> labels, String prefix) {
        for (int i = 0; i < labels.size(); i++) {
            if (labels.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    private static Object get(Session c, String getter) {
        return c.onClient(mc -> Mod.get(AS, getter));
    }

    static void sellStart(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.check(labels(c, false).isEmpty(), "the legit jar's Dungeons Autopilot tab should build nothing");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-autosecret.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            Files.deleteIfExists(file);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            List<String> off = labels(c, false);
            int sw = at(off, SWITCH);
            int start = at(off, "Sell at Run Start:");
            c.check(start >= 0 && off.get(start).contains("OFF"), "a Sell at Run Start switch reading OFF: " + off);
            c.check(start == sw + 1, "right under Sell When Nearly Full (" + sw + ", " + start + "): " + off);
            c.ctx().runOnClient(mc -> Mod.set(AS, "setSellWhenFull", true));
            List<String> on = labels(c, false);
            c.check(at(on, "Sell at Run Start:") == at(on, SLOTS) + 1, "under the slider while Nearly Full is ON: " + on);
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setSellWhenFull", false);
                Mod.set(AS, "setSellAtRunStart", true);
                Mod.call(Mod.cfg(AS), "save");
                Mod.set(AS, "setSellAtRunStart", false);
                Mod.staticCall(AS, "load");
            });
            c.check(Files.readString(file, StandardCharsets.UTF_8).contains("\"sellAtRunStart\": true"), "not saved");
            c.check(Boolean.TRUE.equals(get(c, "isSellAtRunStart")) && Boolean.FALSE.equals(get(c, "isSellWhenFull")),
                    "Sell at Run Start should load back on its own");
        } finally {
            if (was != null) {
                Files.write(file, was);
            } else {
                Files.deleteIfExists(file);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
        }
    }

    static void sellFull(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.check(labels(c, false).isEmpty(), "the legit jar's Dungeons Autopilot tab should build nothing");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-autosecret.json"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            Files.deleteIfExists(file);
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
            List<String> off = labels(c, false);
            c.note("tab off: " + off);
            int sw = at(off, SWITCH);
            c.check(sw >= 0 && off.get(sw).contains("OFF"), "a Sell When Nearly Full switch reading OFF on a fresh config: " + off);
            c.check(at(off, SLOTS) < 0, "Free Slots Left should be hidden while the switch is OFF: " + off);
            List<String> scan = labels(c, true);
            c.check(at(scan, SLOTS) >= 0, "the menu search scan should still find Free Slots Left: " + scan);
            c.ctx().runOnClient(mc -> Mod.set(AS, "setSellWhenFull", true));
            List<String> on = labels(c, false);
            int s = at(on, SWITCH);
            int slots = at(on, SLOTS);
            c.check(s >= 0 && on.get(s).contains("ON"), "the switch should read ON: " + on);
            c.check(slots == s + 1, "Free Slots Left right under the switch (" + s + ", " + slots + "): " + on);
            c.check(on.get(slots).equals("Free Slots Left: 2"), "Free Slots Left should default to 2: " + on);
            c.ctx().runOnClient(mc -> Mod.set(AS, "setSellFreeSlots", 0));
            c.check(Integer.valueOf(1).equals(get(c, "getSellFreeSlots")), "the slider should hold at 1 at the bottom");
            c.ctx().runOnClient(mc -> Mod.set(AS, "setSellFreeSlots", 9));
            c.check(Integer.valueOf(5).equals(get(c, "getSellFreeSlots")), "the slider should hold at 5 at the top");
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setSellFreeSlots", 4);
                Mod.call(Mod.cfg(AS), "save");
                Mod.set(AS, "setSellWhenFull", false);
                Mod.set(AS, "setSellFreeSlots", 2);
                Mod.staticCall(AS, "load");
            });
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            c.check(saved.contains("\"sellWhenFull\": true") && saved.contains("\"sellFreeSlots\": 4"),
                    "the saved file should carry both values: " + saved);
            c.check(Boolean.TRUE.equals(get(c, "isSellWhenFull")) && Integer.valueOf(4).equals(get(c, "getSellFreeSlots")),
                    "the saved values should load back");
        } finally {
            if (was != null) {
                Files.write(file, was);
            } else {
                Files.deleteIfExists(file);
            }
            c.ctx().runOnClient(mc -> Mod.staticCall(AS, "load"));
        }
    }
}
