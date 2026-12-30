package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Acted;

/** 1229-logic-needs-before: a family's row refuses a case by the name of the switch that is off. */
final class NeedsBefore1229Cases {
    private static final String CFG = "terminalaura.TerminalAuraConfig";

    private NeedsBefore1229Cases() {
    }

    static void run(LogicCase c) {
        c.check("a case reported with no tick since its start is not judged", !Acted.watched(Acted.now()), "");
        Object was = Mod.field(Mod.cfg(CFG), "enabled");
        try {
            Mod.set(CFG, "setEnabled", false);
            String why = Acted.lacking("sametick", "1229-1105-same-termaura-probe");
            c.check("a switch that is off is named", why != null && why.contains("TerminalAuraConfig.enabled is off"), why);
            c.check("a case that says off is let through", Acted.lacking("sametick", "1105-same-termaura-off") == null, "");
            Mod.set(CFG, "setEnabled", true);
            c.check("on passes", Acted.lacking("sametick", "1105-same-termaura-probe") == null, "");
        } finally {
            Mod.set(CFG, "setEnabled", was);
        }
    }
}
