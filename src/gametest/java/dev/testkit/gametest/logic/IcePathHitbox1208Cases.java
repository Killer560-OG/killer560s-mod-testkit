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

    /** 1209-logic-icepath-hitbox-style: the style and Hide Silverfish save, reload and default as the brief says. */
    static void style(LogicCase c) {
        String enumName = "puzzlesolvers.IcePathSolverConfig$HitboxStyle";
        Object wasStyle = Mod.call(Mod.staticCall(C, "getInstance"), "getHitboxStyle");
        Object wasHide = Mod.call(Mod.staticCall(C, "getInstance"), "isHideSilverfish");
        try {
            Mod.staticCall(C, "load");
            Object cfg0 = Mod.staticCall(C, "getInstance");
            Object[] fresh = {Mod.call(cfg0, "getHitboxStyle"), Mod.call(cfg0, "isHideSilverfish")};
            Object[][] want = {{"FILL", true, false}, {"OUTLINE", false, true}, {"FILL_OUTLINE", true, true}};
            for (Object[] w : want) {
                Object style = Mod.enumValue(enumName, (String) w[0]);
                Object cfg = Mod.staticCall(C, "getInstance");
                Mod.call(cfg, "setHitboxStyle", style);
                Mod.call(cfg, "setHideSilverfish", true);
                Mod.call(cfg, "save");
                Mod.staticCall(C, "load");
                Object now = Mod.staticCall(C, "getInstance");
                Object got = Mod.call(now, "getHitboxStyle");
                c.eq(w[0] + " survives reload", style, got);
                c.eq("hide survives reload", true, Mod.call(now, "isHideSilverfish"));
                c.eq(w[0] + " fills", w[1], Mod.call(got, "fills"));
                c.eq(w[0] + " outlines", w[2], Mod.call(got, "outlines"));
            }
            c.note("defaults before the case: style " + fresh[0] + ", hide " + fresh[1]);
        } finally {
            Object now = Mod.staticCall(C, "getInstance");
            Mod.call(now, "setHitboxStyle", wasStyle);
            Mod.call(now, "setHideSilverfish", wasHide);
            Mod.call(now, "save");
        }
    }
}
