package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

/** 1208-logic-icepath-hitbox-config: Show Silverfish Hitbox survives save and reload. */
final class IcePathHitbox1208Cases {
    private static final String C = "puzzlesolvers.IcePathSolverConfig";

    private IcePathHitbox1208Cases() {
    }

    static void config(LogicCase c) {
        Object was = Mod.call(Mod.staticCall(C, "getInstance"), "isShowHitbox");
        try {
            for (boolean v : new boolean[]{true, false, true}) {
                Object cfg = Mod.staticCall(C, "getInstance");
                Mod.call(cfg, "setShowHitbox", v);
                Mod.call(cfg, "save");
                Mod.staticCall(C, "load");
                c.eq("hitbox " + v + " survives reload", v, Mod.call(Mod.staticCall(C, "getInstance"), "isShowHitbox"));
            }
        } finally {
            Object now = Mod.staticCall(C, "getInstance");
            Mod.call(now, "setShowHitbox", was);
            Mod.call(now, "save");
        }
    }
}
