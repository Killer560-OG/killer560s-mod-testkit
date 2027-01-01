package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

/**
 * Secret Aura's "No Rotate (flags Grim)" left on by a case that ran earlier: the aura then clicks without turning, so the
 * lever's click leaves under the warp's look (GrimAC RotationPlace) and every row that judges the turn goes red. Each case
 * of the room session starts with the switch off, as a player has it.
 */
final class NoRotateLeft1231Cases {

    private static final String CHEAT = "com.killer560.hub.cheatutils.CheatUtilsConfig";

    private NoRotateLeft1231Cases() {
    }

    static void register(Session s) {
        if (Mod.isCheat()) {
            Pairs1222.both(s, "62-argrim-1231-norotate-left", NoRotateLeft1231Cases::left);
        }
    }

    private static void left(Session c) {
        c.ctx().runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(CHEAT), "setAuraNoRotate", true));
        try {
            GrimAutoRoutesTests.caseAwaitSneak(c, null, 1, true);   // one click on the wire, on the look the server heard
        } finally {
            c.ctx().runOnClient(mc -> ModUnderTest.turnOff(CHEAT, "setAuraNoRotate"));
        }
    }
}
