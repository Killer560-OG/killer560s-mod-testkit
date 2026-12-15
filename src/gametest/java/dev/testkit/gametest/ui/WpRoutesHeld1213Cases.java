package dev.testkit.gametest.ui;

import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1213-ui-wproutes-held (mod remove20-wproutes-1213): Waypoint Routes is held for after 2.0. No card, no search hit, no
 * tick or render listener, unless the jar has the Remove-for-2.0 features on.
 */
final class WpRoutesHeld1213Cases {

    private WpRoutesHeld1213Cases() {
    }

    static void check(UiCase c) throws Exception {
        boolean want = !Mod.removedFor20();
        try (AutoCloseable all = MenuLayoutCases.allTested(c)) {
            ModScreenDriver d = MenuLayoutCases.driver(c);
            List<ModScreenDriver.Node> flat = new ArrayList<>();
            ModScreenDriver.flatten(c.onClient(mc -> d.tree()), flat);
            long cards = flat.stream().filter(n -> n.path().contains("Waypoint Routes")).count();
            boolean bit = String.valueOf((Object) c.onClient(mc -> Mod.staticCall("util.FeatureBits", "snapshot")))
                    .contains("Waypoint Routes render");
            c.note("want " + want + "; flat tabs " + flat.size() + "; cards " + cards + "; render listener " + bit);
            c.check(flat.size() > 100, "the menu tree was not read: " + flat.size() + " tabs");
            c.check((cards > 0) == want, cards + " Waypoint Routes card(s), wanted " + want);
            c.check(bit == want, "Waypoint Routes render listener registered: " + bit + ", wanted " + want);
            MenuLayoutCases.close(c, d);
        }
    }
}
