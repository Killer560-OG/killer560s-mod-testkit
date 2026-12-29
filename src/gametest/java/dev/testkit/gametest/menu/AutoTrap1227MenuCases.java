package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Auto Trap is three switches (mod trap-settings-1227): Auto Trap, New Trap and Old Trap, no Mode, Capture or Clear.
 * <ul>
 *   <li>1227-menu-autotrap-card: with no file Auto Trap is off and both traps are on; the card shows one row off and exactly
 *       three on, plus the line that it collects no secrets; a file of the older shape keeps its switch and gets both traps
 *       on; a trap switched off survives a config reload, and saving keeps what an older version left in the file.</li>
 * </ul>
 */
final class AutoTrap1227MenuCases {

    private static final String AT = "autotrap.AutoTrap";
    private static final String TAB = "com.killer560.hub.gui.tab.AutoTrapTab";

    private AutoTrap1227MenuCases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1227-menu-autotrap-card", AutoTrap1227MenuCases::card);
    }

    /** Every label the Auto Trap tab builds now. */
    private static List<String> labels(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            try {
                Object tab = Class.forName(TAB).getConstructor().newInstance();
                List<?> w = (List<?>) tab.getClass().getMethod("buildWidgets", int.class, int.class, int.class,
                        Runnable.class).invoke(tab, 0, 0, 360, (Runnable) () -> { });
                for (Object o : w) {
                    Object msg = o.getClass().getMethod("getMessage").invoke(o);
                    out.add(String.valueOf(msg.getClass().getMethod("getString").invoke(msg)).replaceAll("§.", ""));
                }
            } catch (ReflectiveOperationException e) {
                out.add("ERROR " + e);
            }
            return out;
        });
    }

    private static String switches(Session c) {
        return c.onClient(mc -> Mod.staticCall(AT, "isEnabledRaw") + " " + Mod.staticCall(AT, "isRoomOn", "New Trap") + " "
                + Mod.staticCall(AT, "isRoomOn", "Old Trap"));
    }

    private static void load(Session c) {
        c.ctx().runOnClient(mc -> Mod.staticCall(AT, "load"));
    }

    static void card(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("Auto Trap is cheat build only");
            return;
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall(AT, "settingsFile"));
        byte[] was = Files.exists(file) ? Files.readAllBytes(file) : null;
        try {
            Files.deleteIfExists(file);
            load(c);
            c.check(switches(c).equals("false true true"), "with no file: off, both traps on; reads " + switches(c));
            List<String> off = labels(c);
            c.note("off: " + off);
            c.check(off.size() == 2 && off.get(0).equals("Auto Trap: OFF"), "off shows the switch and the note only: " + off);

            Files.createDirectories(file.getParent());
            Files.writeString(file, "{\"enabled\": true, \"modes\": {\"New Trap\": \"CLEARED\"}, \"routes\": {}}",
                    StandardCharsets.UTF_8);
            load(c);
            c.check(switches(c).equals("true true true"), "an older file keeps its switch, both traps on; reads " + switches(c));
            List<String> on = labels(c);
            c.note("on: " + on);
            c.check(on.size() == 4 && on.subList(0, 3).equals(List.of("Auto Trap: ON", "New Trap: ON", "Old Trap: ON")),
                    "on shows exactly the three switches, Auto Trap first: " + on);
            c.check(on.get(on.size() - 1).contains("collects no secrets") && on.get(on.size() - 1).contains("built in"),
                    "the card must say it collects no secrets and the paths are built in: " + on);

            c.ctx().runOnClient(mc -> Mod.staticCall(AT, "setRoomOn", "New Trap", false));
            String saved = Files.readString(file);
            c.check(saved.contains("\"modes\""), "saving dropped what an older version left in the file: " + saved);
            load(c);
            c.check(switches(c).equals("true false true"), "New Trap off did not survive a reload: " + switches(c));
            c.ctx().runOnClient(mc -> Mod.staticCall(AT, "setRoomOn", "New Trap", true));
            Files.writeString(file, "{\"enabled\": true, \"newTrap\": true, \"oldTrap\": false}", StandardCharsets.UTF_8);
            c.ctx().runOnClient(mc -> Mod.staticCall("profiles.ProfileManager", "reloadAllConfigs"));
            c.check(switches(c).equals("true true false"), "reloadAllConfigs did not re-read the trap switches: " + switches(c));
        } finally {
            if (was == null) {
                Files.deleteIfExists(file);
            } else {
                Files.write(file, was);
            }
            load(c);
        }
    }
}
