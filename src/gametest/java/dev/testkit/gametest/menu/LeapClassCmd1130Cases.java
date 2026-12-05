package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import java.nio.file.Files;
import java.nio.file.Path;

/** leapcmd-ee-1130: /hee2../tee2 and /hee3../tee3 point the EE2 (S1) or EE3 (S2) leap at a class: on every Set Class page while
 *  Targets is Set Class, on the Universal page while it is Universal; saved at once. Cheat build only. */
final class LeapClassCmd1130Cases {

    private static final String FLC = "fastleap.FastLeapConfig";
    private static final String LT = FLC + "$LeapTarget";
    private static final String[] LETTERS = {"h", "a", "m", "b", "t"};
    private static final String[] CLASSES = {"HEALER", "ARCHER", "MAGE", "BERSERKER", "TANK"};

    private LeapClassCmd1130Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1130-menu-leap-class-commands", LeapClassCmd1130Cases::run);
    }

    private static void run(Session c) {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Fast Leap and its class commands are cheat-only, nothing to check");
            return;
        }
        Object cfg = c.onClient(mc -> Mod.cfg(FLC));
        boolean was = c.onClient(mc -> (Boolean) Mod.call(cfg, "isUseClassTargets"));
        Object[] classes = new Object[5];
        for (int i = 0; i < 5; i++) {
            classes[i] = Mod.enumValue("dungeonclass.DungeonClass", CLASSES[i]);
        }
        Path file = c.onClient(mc -> (Path) Mod.staticCall("util.ModPaths", "config", "killer560smod-fastleap.json"));
        try {
            for (boolean setClass : new boolean[] {true, false}) {
                c.ctx().runOnClient(mc -> Mod.call(cfg, "setUseClassTargets", setClass));
                for (int ee = 2; ee <= 3; ee++) {
                    Object target = Mod.enumValue(LT, ee == 2 ? "S1" : "S2");
                    Object other = Mod.enumValue(LT, ee == 2 ? "S2" : "S1");
                    for (int i = 0; i < 5; i++) {
                        int idx = i;
                        String cmd = LETTERS[i] + "ee" + ee;
                        // a different pick first, so the command has to change it
                        Object before = classes[(i + 1) % 5];
                        c.ctx().runOnClient(mc -> {
                            Mod.call(cfg, "setTargetPickClass", target, before);
                            for (Object mine : classes) {
                                Mod.call(cfg, "setClassTargetClass", target, mine, before);
                            }
                            Mod.call(cfg, "clearClassTarget", other, classes[0]);
                            Mod.call(cfg, "setTargetPickClass", other, before);
                        });
                        c.ctx().runOnClient(mc -> mc.player.connection.sendCommand(cmd));
                        c.ctx().waitTicks(2);
                        Object uni = c.onClient(mc -> Mod.call(cfg, "getTargetClass", target));
                        c.check(setClass ? uni == before : uni == classes[idx],
                                "/" + cmd + " Universal pick " + uni + " with Set Class " + setClass);
                        for (Object mine : classes) {
                            Object pick = c.onClient(mc -> Mod.call(cfg, "getClassTarget", target, mine));
                            Object got = pick == null ? null : Mod.call(pick, "clazz");
                            c.check(setClass ? got == classes[idx] : got == before,
                                    "/" + cmd + " Set Class page of " + mine + " holds " + got + " with Set Class " + setClass);
                        }
                        Object untouched = c.onClient(mc -> Mod.call(cfg, "getTargetClass", other));
                        c.check(untouched == before, "/" + cmd + " changed the other EE leap: " + untouched);
                        com.google.gson.JsonObject t = com.google.gson.JsonParser.parseString(Files.readString(file)).getAsJsonObject()
                                .getAsJsonObject("targets").getAsJsonObject(ee == 2 ? "S1" : "S2");
                        String saved = setClass ? t.getAsJsonObject("classTargets").getAsJsonObject("TANK").get("class").getAsString()
                                : t.get("class").getAsString();
                        c.check(CLASSES[i].equals(saved), "/" + cmd + " saved " + saved + " on disk");
                    }
                }
            }
            c.note("all 10 forms checked in Set Class and Universal mode");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        } finally {
            c.ctx().runOnClient(mc -> Mod.call(cfg, "setUseClassTargets", was));
        }
    }
}
