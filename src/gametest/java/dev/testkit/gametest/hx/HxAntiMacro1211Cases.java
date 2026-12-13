package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;

import java.lang.reflect.Proxy;
import java.util.function.BooleanSupplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Anti Macro Check (mod branch antimacro-1211), 1211-antimacro-*: with a fake automation registered through
 * modules.Activities (the real "automation active" signal), each trigger (server move, server camera turn, server
 * hotbar switch, private message line) raises exactly one alert; idle, switched off, small moves, the same slot, a
 * move right after an own item use and a forged "Party > From" line raise none; nothing is stopped.
 */
final class HxAntiMacro1211Cases {

    private static final String CFG = "antimacro.AntiMacroConfig";
    private static final String F = "antimacro.AntiMacroCheck";
    private static final boolean[] BUSY = new boolean[1];

    private HxAntiMacro1211Cases() {
    }

    static void register(Session s) {
        boolean held = Mod.removedFor20() || !Mod.isCheat();
        String why = "Anti Macro Check is not in this jar (Remove for 2.0, then cheat only)";
        if (held) {
            s.shelved("1211-antimacro-triggers", why, HxAntiMacro1211Cases::triggers);
            s.shelved("1211-antimacro-quiet", why, HxAntiMacro1211Cases::quiet);
            s.shelved("1211-antimacro-idle", why, HxAntiMacro1211Cases::idle);
            return;
        }
        s.test("1211-antimacro-triggers", HxAntiMacro1211Cases::triggers);
        s.test("1211-antimacro-quiet", HxAntiMacro1211Cases::quiet);
        s.test("1211-antimacro-idle", HxAntiMacro1211Cases::idle);
    }

    private static void automation(Session c, boolean busy) {
        run(c, () -> {
            BUSY[0] = busy;
            BooleanSupplier sup = (BooleanSupplier) Proxy.newProxyInstance(HxAntiMacro1211Cases.class.getClassLoader(),
                    new Class<?>[]{BooleanSupplier.class}, (p, m, a) -> BUSY[0]);
            java.util.function.Consumer<String> stop = why -> { throw new AssertionError("stopped: " + why); };
            Mod.staticCall("modules.Activities", "register", "hx-antimacro", sup, stop);
            Mod.staticCall(F, "reset");
        });
    }

    private static int alerts(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(F, "alerts"));
    }

    private static String last(Session c) {
        return c.onClient(mc -> (String) Mod.staticCall(F, "lastAlert"));
    }

    private static void move(Session c, double dx, float dyaw) {
        run(c, () -> Mod.staticCall(F, "onServerPosition", dx, 0.0, 0.0, dyaw, 0f));
    }

    private static void quietActions(Session c) {
        c.waitUntil("no recent automated action", mc -> !(Boolean) Mod.staticCall("util.ActionGate", "actedWithin", 3000L), 200);
    }

    private static void triggers(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            automation(c, true);
            int a0 = alerts(c);
            move(c, 5.0, 0f);
            c.check(alerts(c) == a0 + 1 && last(c).startsWith("TELEPORT"), "teleport alert: " + alerts(c) + " " + last(c));
            move(c, 0.0, 45f);
            c.check(alerts(c) == a0 + 2 && last(c).startsWith("CAMERA"), "camera alert: " + alerts(c) + " " + last(c));
            run(c, () -> Mod.staticCall(F, "onServerHeldSlot", false));
            c.check(alerts(c) == a0 + 3 && last(c).startsWith("HOTBAR"), "hotbar alert: " + alerts(c) + " " + last(c));
            c.hx().chat("§dFrom §b[MVP§c+§b] HxStaffA§7: §7are you there?");
            c.waitUntil("the message alert", mc -> (Integer) Mod.staticCall(F, "alerts") == a0 + 4, 60);
            c.check(last(c).startsWith("MESSAGE"), "message alert: " + last(c));
            automation(c, false);
        }
    }

    private static void quiet(Session c) {
        try (Settings set = new Settings(c).with(CFG, "Enabled", true)) {
            automation(c, true);
            int a0 = alerts(c);
            move(c, 0.3, 4f);
            run(c, () -> Mod.staticCall(F, "onServerHeldSlot", true));
            c.hx().chat("§bParty §8> §b[MVP§c+§b] HxStaffA§f: From HxStaffB: not a whisper");
            run(c, () -> Mod.staticCall(F, "onOwnUse"));
            move(c, 20.0, 90f);
            c.ctx().waitTicks(20);
            c.check(alerts(c) == a0, "a quiet case alerted: " + (alerts(c) - a0) + " " + last(c));
            automation(c, false);
        }
    }

    private static void idle(Session c) {
        quietActions(c);
        try (Settings on = new Settings(c).with(CFG, "Enabled", true)) {
            automation(c, false);
            int a0 = alerts(c);
            move(c, 20.0, 90f);
            run(c, () -> Mod.staticCall(F, "onServerHeldSlot", false));
            c.hx().chat("§dFrom §7HxStaffA§7: hi");
            c.ctx().waitTicks(20);
            c.check(alerts(c) == a0, "idle alerted: " + (alerts(c) - a0) + " " + last(c));
        }
        try (Settings off = new Settings(c).with(CFG, "Enabled", false)) {
            automation(c, true);
            int a0 = alerts(c);
            move(c, 20.0, 90f);
            run(c, () -> Mod.staticCall(F, "onServerHeldSlot", false));
            c.hx().chat("§dFrom §7HxStaffA§7: hi again");
            c.ctx().waitTicks(20);
            c.check(alerts(c) == a0, "switched off alerted: " + (alerts(c) - a0));
            automation(c, false);
        }
    }
}
