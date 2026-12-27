package dev.testkit.gametest.menu;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 1223-menu-stun-ping-parent (tooltip-truth-1223): Auto Stun Goldor is a row under Auto i4, so left on with Auto i4 off it must
 * not ask for ping packets. Counts the PingTracker demands that answer true. Cheat jar only.
 */
final class ParentOff1223Cases {

    private static final String I4 = "i4sensors.I4SensorsConfig";

    private ParentOff1223Cases() {
    }

    static void register(Session s) {
        MenuSuite.test(s, "1223-menu-stun-ping-parent", ParentOff1223Cases::stunPing);
    }

    private static void stunPing(Session c) throws Exception {
        if (!MenuKit.cheat()) {
            c.skipLegit("legit jar: Auto i4 does not exist");
            return;
        }
        try (MenuKit.Cfg cfg = new MenuKit.Cfg(c)) {
            cfg.set(I4, "AutoI4Enabled", false).set(I4, "StunGoldor", false);
            int none = wanting(c);
            cfg.set(I4, "StunGoldor", true);
            int parentOff = wanting(c);
            c.check(parentOff == none, "Auto Stun Goldor asks for pings with Auto i4 off (" + none + " -> " + parentOff + " demands)");
            cfg.set(I4, "AutoI4Enabled", true);
            int both = wanting(c);
            c.check(both == none + 1, "control: with Auto i4 on it must ask for pings (" + none + " -> " + both + " demands)");
            c.note("ping demands: " + none + " with both off, " + parentOff + " with only Auto Stun Goldor on, " + both + " with both on");
        }
    }

    @SuppressWarnings("unchecked")
    private static int wanting(Session c) {
        return c.onClient(mc -> (int) ((List<BooleanSupplier>) Mod.field("util.PingTracker", "DEMAND")).stream()
                .filter(BooleanSupplier::getAsBoolean).count());
    }
}
