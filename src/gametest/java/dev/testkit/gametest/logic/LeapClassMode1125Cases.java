package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/**
 * 1125-logic-leapclassmode (per-class Fast Leap): a class's own Off / Fast / Auto wins over the overall value for that
 * class only, a class with none inherits, a P3 row works the same, and clearing the class value inherits again.
 */
final class LeapClassMode1125Cases {

    private static final String FLC = "fastleap.FastLeapConfig";

    private LeapClassMode1125Cases() {
    }

    private static Object mode(String n) {
        return Mod.enumValue(FLC + "$LeapMode", n);
    }

    static void classMode(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("per-class leap modes", "legit jar: Fast/Auto Leap is cheat-only");
            return;
        }
        Object cfg = Mod.staticCall(FLC, "getInstance");
        Object group = Mod.enumValue(FLC + "$LeapGroup", "P1");
        Object row = Mod.enumValue(FLC + "$LeapTarget", "S1");
        Object mage = Mod.enumValue("dungeonclass.DungeonClass", "MAGE");
        Object tank = Mod.enumValue("dungeonclass.DungeonClass", "TANK");
        Object wasGroup = Mod.call(cfg, "getLeapMode", group);
        Object wasRow = Mod.call(cfg, "getRowLeapMode", row);
        Mod.call(cfg, "setLeapMode", group, mode("FAST"));
        Mod.call(cfg, "setRowLeapMode", row, mode("FAST"));
        c.eq("overall Fast: Mage inherits", "FAST", String.valueOf(Mod.call(cfg, "effectiveLeapMode", group, mage)));
        Mod.call(cfg, "setClassLeapMode", group, mage, mode("AUTO"));
        c.eq("Mage's own Auto wins over the overall Fast", "AUTO", String.valueOf(Mod.call(cfg, "effectiveLeapMode", group, mage)));
        c.eq("Tank (no value of its own) still gets the overall Fast", "FAST", String.valueOf(Mod.call(cfg, "effectiveLeapMode", group, tank)));
        c.eq("the overall value is untouched", "FAST", String.valueOf(Mod.call(cfg, "getLeapMode", group)));
        Mod.call(cfg, "setClassLeapMode", group, mage, mode("OFF"));
        c.eq("Mage's own Off wins over the overall Fast", "OFF", String.valueOf(Mod.call(cfg, "effectiveLeapMode", group, mage)));
        Mod.call(cfg, "setClassRowMode", row, tank, mode("OFF"));
        c.eq("P3 row: Tank's own Off wins over the row's Fast", "OFF", String.valueOf(Mod.call(cfg, "effectiveRowMode", row, tank)));
        c.eq("P3 row: Mage inherits the row's Fast", "FAST", String.valueOf(Mod.call(cfg, "effectiveRowMode", row, mage)));
        Mod.call(cfg, "setClassLeapMode", group, mage, null);
        Mod.call(cfg, "setClassRowMode", row, tank, null);
        c.eq("cleared: Mage inherits again", "FAST", String.valueOf(Mod.call(cfg, "effectiveLeapMode", group, mage)));
        c.eq("cleared: Tank's row inherits again", "FAST", String.valueOf(Mod.call(cfg, "effectiveRowMode", row, tank)));
        Mod.call(cfg, "setLeapMode", group, wasGroup);
        Mod.call(cfg, "setRowLeapMode", row, wasRow);
    }
}
