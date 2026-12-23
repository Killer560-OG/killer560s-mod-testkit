package dev.testkit.gametest.logic;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;

/**
 * 1211-logic-mw-backoff (mod ewaim-mwbackoff-1211): Multi Warp's burst width backs off one after a partial grant (the server
 * answered fewer warps than the burst sent), never below 2, and recovers one after 6 clean bursts at the ceiling. It only
 * ever trims, so No Blink <= Blink <= Off stays. On an origin jar the methods do not exist and the case fails.
 */
final class MwBackoff1211Cases {
    private static final String Z = "zpew.ZeroPingEtherwarp";

    private MwBackoff1211Cases() {
    }

    private static int cap(int cap) {
        return ((Number) Mod.staticCall(Z, "burstCap", cap)).intValue();
    }

    static void backoff(LogicCase c) throws Exception {
        int start = cap(10);
        c.check("fresh: the cap stands", start == 10 && cap(20) == 20, "cap(10)=" + start + " cap(20)=" + cap(20));
        Mod.staticCall(Z, "partialGrant", 10);
        c.check("a partial grant of 10 backs the width off to 9 (the back-off acted)", cap(10) == 9 && cap(20) == 9,
                "cap(10)=" + cap(10) + " cap(20)=" + cap(20));
        Mod.staticCall(Z, "partialGrant", 9);
        c.check("a second one backs off again", cap(10) == 8, "cap(10)=" + cap(10));
        for (int i = 0; i < 5; i++) {
            Mod.staticCall(Z, "cleanBurst", 8);
        }
        c.check("5 clean bursts do not recover yet", cap(10) == 8, "cap(10)=" + cap(10));
        Mod.staticCall(Z, "cleanBurst", 3);
        c.check("a narrower clean burst does not count", cap(10) == 8, "cap(10)=" + cap(10));
        Mod.staticCall(Z, "cleanBurst", 8);
        c.check("the 6th clean full-width burst recovers one", cap(10) == 9, "cap(10)=" + cap(10));
        for (int i = 0; i < 120; i++) {
            Mod.staticCall(Z, "cleanBurst", cap(20));
        }
        c.check("clean bursts bring the full width back", cap(10) == 10 && cap(20) == 20,
                "cap(10)=" + cap(10) + " cap(20)=" + cap(20));
        for (int i = 0; i < 30; i++) {
            Mod.staticCall(Z, "partialGrant", 3);
        }
        c.check("never below 2", cap(10) == 2, "cap(10)=" + cap(10));
        for (int i = 0; i < 120; i++) {
            Mod.staticCall(Z, "cleanBurst", cap(20));
        }
        c.check("recovers from the floor", cap(10) == 10, "cap(10)=" + cap(10));
    }

    /**
     * 1223-logic-mw-main-address (mod mw-latch-1223): Hypixel main runs one warp a tick and is known by its address, so no
     * chain is lost finding out; alpha runs chains. A world change on main keeps it, a disconnect clears it, one chat line.
     */
    static void mainAddress(LogicCase c) throws Exception {
        String cfg = "zpew.ZeroPingEtherwarpConfig";
        try (AutoCloseable multi = Mod.with(cfg, "MultiWarps", true); AutoCloseable noBlink = Mod.with(cfg, "NoBlink", true);
                AutoCloseable width = Mod.with(cfg, "WarpsPerTick", 1)) {
            c.eq("a chain goes in one tick (premise)", true, chains());
            join("alpha.hypixel.net");
            c.eq("on alpha too", true, chains());
            join("mc.hypixel.net");
            c.eq("not on main", false, chains());
            try (TestSingleplayerContext sp = ManaResetCases.ctx.worldBuilder().create()) {
                ManaResetCases.ctx.waitTicks(3);
                c.eq("a world change keeps it", false, chains());
                long m = LogTap.mark();
                ManaResetCases.ctx.runOnClient(mc -> {
                    for (int i = 0; i < 3; i++) {
                        Mod.staticCall(Z, "chainWentSingle", Mod.enumValue("zpew.ZpewSource", "AUTO_ROUTES"));
                    }
                });
                ManaResetCases.ctx.waitTicks(3);
                var said = LogTap.since(m).stream().filter(l -> l.contains("[CHAT]") && l.contains("one warp a tick")).toList();
                c.check("chat says so once", said.size() == 1, said.toString());
            }
            ManaResetCases.ctx.waitTicks(3);
            c.eq("a disconnect clears it", true, chains());
            c.note("chains on alpha, none on main through a world change, again after leaving");
        }
    }

    /** Whether a No Blink chain leaves in one tick. */
    private static boolean chains() {
        return ManaResetCases.ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.cfg("zpew.ZeroPingEtherwarpConfig"),
                "effectiveNoBlink") && (Integer) Mod.staticCall(Z, "chainMax") > 1);
    }

    private static void join(String address) {
        ManaResetCases.ctx.runOnClient(mc -> Mod.staticCall(Z, "joined", address));
    }
}
