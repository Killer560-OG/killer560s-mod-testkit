package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1212-menu-search-offswitch: with a feature's switch OFF its tab hides the settings under it, and
 * the menu search scan must still list them. An origin jar's scan leaves them out: FAIL.
 */
final class SearchOffSwitch1212Cases {

    /** Tab, config, the switch's setter and getter, one setting under the switch. */
    private static final String[][] ROWS = {
            {"LiveMapTab", "livemap.LiveMapConfig", "setEnabled", "isEnabledRaw", "Room Labels"},
            {"InteractiveMapTab", "livemap.LiveMapConfig", "setInteractiveMapEnabled", "isInteractiveMapEnabledRaw", "Open Key"},
            {"WitherDragonsTab", "witherdragons.WitherDragonsConfig", "setEnabled", "isEnabled", "Spawn Timers"},
            {"LeapMenuTab", "spiritleap.SpiritLeapOverlayConfig", "setEnabled", "isEnabled", "Use Class Colors"},
            {"CroesusTab", "croesus.CroesusConfig", "setChestProfitEnabled", "isChestProfitEnabled", "Include Essence"},
            {"DungeonQueueTab", "dungeonqueue.DungeonQueueConfig", "setEnabled", "isEnabledRaw", "Disable on Leave"},
            {"ArrowAlignTab", "arrowalign.ArrowAlignConfig", "setSolverEnabled", "getSolverRaw", "Highlight Frames"},
            {"CroesusTab", "croesus.CroesusConfig", "setRerollProtection", "isRerollProtectionRaw", "Protect Above"},
            {"TerminalSolverTab", "terminals.TerminalQolConfig", "setProtectionEnabled", "isProtectionEnabledRaw", "Subtract Ping"},
            {"AutoTerminalTab", "terminals.TerminalSolverConfig", "setHoverTerminalsEnabled", "isHoverTerminalsEnabledRaw", "Hover Delay"},
            {"TerminalAuraTab", "terminalaura.TerminalAuraConfig", "setLeapDelayEnabled", "isLeapDelayEnabled", "Leap Delay Time"},
            {"AutoI4Tab", "i4sensors.I4SensorsConfig", "setStunGoldor", "isStunGoldor", "Stun Release Offset"},
    };

    private SearchOffSwitch1212Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1212-menu-search-offswitch", SearchOffSwitch1212Cases::run);
    }

    private static void run(Session c) {
        List<String> missing = new ArrayList<>();
        for (String[] row : ROWS) {
            Object was = c.onClient(mc -> Mod.get(row[1], row[3]));
            try {
                c.ctx().runOnClient(mc -> Mod.set(row[1], row[2], false));
                List<String> shown = labels(c, row[0], false);
                List<String> scan = labels(c, row[0], true);
                c.check(shown.stream().noneMatch(l -> l.startsWith(row[4])), row[0] + " still shows '" + row[4]
                        + "' with its switch off, so the row proves nothing: " + shown);
                if (scan.stream().noneMatch(l -> l.startsWith(row[4]))) {
                    missing.add(row[0] + " '" + row[4] + "' " + scan);
                }
            } finally {
                c.ctx().runOnClient(mc -> Mod.set(row[1], row[2], was));
            }
        }
        c.check(missing.isEmpty(), "the search scan leaves out settings under an off switch: " + missing);
    }

    private static List<String> labels(Session c, String tab, boolean scan) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object t = Class.forName("com.killer560.hub.gui.tab." + tab).getConstructor().newInstance();
                List<?> w = scan ? (List<?>) t.getClass().getMethod("searchScanWidgets").invoke(t)
                        : (List<?>) t.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                        Runnable.class).invoke(t, 0, 0, 360, (Runnable) () -> { });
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
}
