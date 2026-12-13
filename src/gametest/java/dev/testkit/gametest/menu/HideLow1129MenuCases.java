package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 1129-menu-autopilot-hidelow (mod ac-hide-low-1129, killer560 2026-11-29: a "hide when low option" with a Wait Until slider
 * "from 20% to 100%"): the Dungeons Autopilot tab has a Hide When Low switch, OFF on a fresh config, with its Hide Below and
 * Wait Until sliders right under it only while it is ON (the menu search scan finds them while it is OFF), reading 30% and
 * 80% by default; the three values save and load back, and the sliders hold to 5-90% and 20-100%. An origin jar has no
 * row: FAIL. Legit jar: the tab builds nothing.
 */
final class HideLow1129MenuCases {

    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String TAB = "com.killer560.hub.gui.tab.AutoClearTab";

    private HideLow1129MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1129-menu-autopilot-hidelow", HideLow1129MenuCases::hideLow);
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

    private static int at(List<String> labels, String prefix) {
        for (int i = 0; i < labels.size(); i++) {
            if (labels.get(i).startsWith(prefix)) {
                return i;
            }
        }
        return -1;
    }

    static void hideLow(Session c) throws Exception {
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
            int sw = at(off, "Hide When Low:");
            c.check(sw >= 0 && off.get(sw).contains("OFF"), "a Hide When Low switch reading OFF on a fresh config: " + off);
            c.check(at(off, "Hide Below") < 0 && at(off, "Wait Until") < 0,
                    "Hide Below and Wait Until should be hidden while the switch is OFF: " + off);
            List<String> scan = labels(c, true);
            c.check(at(scan, "Hide Below") >= 0 && at(scan, "Wait Until") >= 0,
                    "the menu search scan should still find Hide Below and Wait Until: " + scan);
            c.ctx().runOnClient(mc -> Mod.set(AS, "setHideWhenLow", true));
            List<String> on = labels(c, false);
            int s = at(on, "Hide When Low:");
            int below = at(on, "Hide Below");
            int until = at(on, "Wait Until");
            c.check(s >= 0 && on.get(s).contains("ON"), "the switch should read ON: " + on);
            c.check(below == s + 1 && until == s + 2, "Hide Below then Wait Until right under the switch (" + s + ", " + below
                    + ", " + until + "): " + on);
            c.check(below >= 0 && on.get(below).equals("Hide Below: 30%"), "Hide Below should default to 30%: " + on);
            c.check(until >= 0 && on.get(until).equals("Wait Until: 80%"), "Wait Until should default to 80%: " + on);
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setHideBelowPercent", 1);
                Mod.set(AS, "setHideUntilPercent", 5);
            });
            c.check(Integer.valueOf(5).equals(c.onClient(mc -> Mod.get(AS, "getHideBelowPercent")))
                            && Integer.valueOf(20).equals(c.onClient(mc -> Mod.get(AS, "getHideUntilPercent"))),
                    "the sliders should hold at 5% and 20% at the bottom");
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setHideBelowPercent", 99);
                Mod.set(AS, "setHideUntilPercent", 120);
            });
            c.check(Integer.valueOf(90).equals(c.onClient(mc -> Mod.get(AS, "getHideBelowPercent")))
                            && Integer.valueOf(100).equals(c.onClient(mc -> Mod.get(AS, "getHideUntilPercent"))),
                    "the sliders should hold at 90% and 100% at the top");
            c.ctx().runOnClient(mc -> {
                Mod.set(AS, "setHideBelowPercent", 40);
                Mod.set(AS, "setHideUntilPercent", 95);
                Mod.call(Mod.cfg(AS), "save");
                Mod.set(AS, "setHideWhenLow", false);
                Mod.set(AS, "setHideBelowPercent", 30);
                Mod.staticCall(AS, "load");
            });
            String saved = Files.readString(file, StandardCharsets.UTF_8);
            c.check(saved.contains("\"hideWhenLow\": true") && saved.contains("\"hideBelow\": 40")
                    && saved.contains("\"hideUntil\": 95"), "the saved file should carry the three values: " + saved);
            c.check(Boolean.TRUE.equals(c.onClient(mc -> Mod.get(AS, "isHideWhenLow")))
                            && Integer.valueOf(40).equals(c.onClient(mc -> Mod.get(AS, "getHideBelowPercent")))
                            && Integer.valueOf(95).equals(c.onClient(mc -> Mod.get(AS, "getHideUntilPercent"))),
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
