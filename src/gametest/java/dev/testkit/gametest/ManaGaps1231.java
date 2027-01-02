package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;

/**
 * 62-argrim-1231-fullhand*: an automation pauses at a full bar with the Aspect of the Void in hand. The server is still told the
 * Hyperion, the pulses go above the Aspect's maximum, and the Aspect is back ahead of the next use in its own tick.
 */
final class ManaGaps1231 {

    private ManaGaps1231() {
    }

    static void register(Session s) {
        s.test("62-argrim-1231-fullhand", c -> GrimAutoRoutesTests.caseIdleHand(c, null, false, "full"));
        for (String act : new String[] {"use", "attack", "swap", "openclick", "tp", "second"}) {
            s.test("62-argrim-1231-same-fullhand-" + act, c -> GrimAutoRoutesTests.caseIdleHand(c, act, false, "full"));
        }
    }
}
