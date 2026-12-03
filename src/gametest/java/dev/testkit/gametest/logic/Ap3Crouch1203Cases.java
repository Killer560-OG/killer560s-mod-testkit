package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.entity.player.Input;

/**
 * 1203-logic-ap3-crouch-servertick (mod branch ap3crouch-1203; killer560, 2026-12-03, on AP3's crouch:<n> modifier: "make sure
 * it is serverside ticks so if it lags it wont mess up"). A crouch:3 hold starts at server tick 5000; while the server
 * stalls (10 client ticks with no server tick) every installed input record keeps sneak; then it stays on for server
 * ticks 5001 and 5002 and is off from 5003, so the hold spans exactly 3 server ticks however many client ticks pass.
 */
final class Ap3Crouch1203Cases {

    private static final String EX = "ap3.Ap3Executor";
    private static final String CLOCK = "witherdragons.ServerTickClock";

    private Ap3Crouch1203Cases() {
    }

    private static boolean sneak() {
        return ((Input) Mod.staticCall(EX, "drivenInput")).shift();
    }

    static void crouchServerTick(LogicCase c) {
        Object was = R.get(CLOCK, "totalTicks");
        try {
            R.set(CLOCK, "totalTicks", 5000L);
            c.check("no hold before the node", !sneak(), "sneak on before startCrouch");
            Mod.staticCall(EX, "startCrouch", 3);
            int lagged = 0;
            for (int i = 0; i < 10; i++) {
                if (sneak()) {
                    lagged++;
                }
            }
            c.check("sneak held through a 10-client-tick server stall", lagged == 10, lagged + " of 10 records had sneak");
            R.set(CLOCK, "totalTicks", 5001L);
            boolean t1 = sneak();
            R.set(CLOCK, "totalTicks", 5002L);
            boolean t2 = sneak();
            R.set(CLOCK, "totalTicks", 5003L);
            boolean t3 = sneak();
            c.check("held on server ticks 5001 and 5002", t1 && t2, "5001=" + t1 + " 5002=" + t2);
            c.check("released at server tick 5003 (3 server ticks)", !t3, "5003=" + t3);
        } finally {
            R.set(EX, "crouchUntilServerTick", 0L);
            R.set(CLOCK, "totalTicks", was);
        }
    }
}
