package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.world.entity.player.Input;

/**
 * 1203-logic-ap3-crouch-servertick (mod branch ap3crouch-1203; killer560, 2026-12-03, on AP3's crouch:<n> modifier: "make sure
 * it is serverside ticks so if it lags it wont mess up"). A crouch:3 hold starts; a ping from before the node does not count;
 * then a 2 s server stall: the server-tick clock falls back to client ticks (40 clock ticks with no ping) and the hold must
 * count none of them, so every input record keeps sneak. Then real server ticks (a ping, then the clock tick): sneak stays
 * on through the first two and is off after the third, so the hold spans exactly 3 server ticks.
 */
final class Ap3Crouch1203Cases {

    private static final String EX = "ap3.Ap3Executor";

    private Ap3Crouch1203Cases() {
    }

    private static boolean sneak() {
        return ((Input) Mod.staticCall(EX, "drivenInput")).shift();
    }

    private static void serverTick() {
        Mod.staticCall(EX, "onServerPing");
        Mod.staticCall(EX, "onServerTick");
    }

    static void crouchServerTick(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("crouch hold", "AP3 is cheat-only");
            return;
        }
        try {
            R.set(EX, "crouchLeft", 0);
            c.check("no hold before the node", !sneak(), "sneak on before startCrouch");
            Mod.staticCall(EX, "onServerPing"); // a ping just before the node fired
            Mod.staticCall(EX, "startCrouch", 3);
            int held = 0;
            for (int i = 0; i < 40; i++) { // 2 s stall: the clock ticks on client ticks, no ping comes
                Mod.staticCall(EX, "onServerTick");
                if (sneak()) {
                    held++;
                }
            }
            c.check("sneak held through a 2 s server stall (no tick counted)", held == 40, held + " of 40 records had sneak");
            serverTick();
            boolean t1 = sneak();
            serverTick();
            boolean t2 = sneak();
            serverTick();
            boolean t3 = sneak();
            c.check("held after server ticks 1 and 2", t1 && t2, "after1=" + t1 + " after2=" + t2);
            c.check("released after server tick 3", !t3, "after3=" + t3);
            // A server tick that lands between the node and its first sneak input does not count: crouch:1 still sends one.
            Mod.staticCall(EX, "startCrouch", 1);
            serverTick();
            boolean first = sneak();
            serverTick();
            boolean after = sneak();
            c.check("crouch:1 sends its sneak input though a server tick came first", first && !after, "first=" + first + " after=" + after);
        } finally {
            R.set(EX, "crouchLeft", 0);
        }
    }
}
