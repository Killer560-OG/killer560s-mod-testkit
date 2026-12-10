package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/** keyroom-leave-1205: a handed-over key room is left at its last death the moment its own key is picked up. */
final class KeyRoomLeave1205Cases {
    private static final String A = "autoclear.AutoClearFeature";

    private KeyRoomLeave1205Cases() {
    }

    static void leave(LogicCase c) {
        c.check("a handed-over key room still holding its key waits for the map's clear",
                (Boolean) Mod.staticCall(A, "keyRoomHolds", true, true, false), "");
        c.check("the key picked up: no wait, the room is left at its last death",
                !(Boolean) Mod.staticCall(A, "keyRoomHolds", true, true, true), "");
        c.check("a room with no key is never held by this rule",
                !(Boolean) Mod.staticCall(A, "keyRoomHolds", true, false, false), "");
        c.check("a full clear (not handed over) never waits here",
                !(Boolean) Mod.staticCall(A, "keyRoomHolds", false, true, false), "");
    }
}
