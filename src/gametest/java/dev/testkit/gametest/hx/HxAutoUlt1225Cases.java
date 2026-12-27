package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;

import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1225-hx-autoult-lines: Auto Ult acts on the lines Hypixel really sends. Goldor's factory line ends in three dots (every one
 * of 117 in his logs): the ultimate must go out on it. A Wish is answered by "Your Wish healed ...": from then on another
 * ability's cooldown line is not the Wish's own, so no second Wish goes out while the first is on cooldown.
 */
final class HxAutoUlt1225Cases {
    private static final String CU_CFG = "cheatutils.CheatUtilsConfig";
    private static final String ULT = "cheatutils.AutoUltFeature";
    private static final String FACTORY = "[BOSS] Goldor: You have done it, you destroyed the factory";

    private HxAutoUlt1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-autoult-lines", HxAutoUlt1225Cases::lines);
    }

    private static int wishes(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(ULT, "wishesSent"));
    }

    private static boolean said(long mark, String what) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(what));
    }

    private static void lines(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Ult does not exist");
            return;
        }
        boolean gateWas = c.onClient(mc -> (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled"));
        String ipWas = c.onClient(mc -> mc.getCurrentServer().ip);
        try (Settings set = new Settings(c).with(CU_CFG, "AutoUltEnabled", true).with(CU_CFG, "WishOnClear", true)
                .with(CU_CFG, "UltGoldorFactory", true)) {
            c.onClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", false);
                mc.getCurrentServer().ip = "mc.hypixel.net";
                return null;
            });
            dungeon(c);
            HxKit.selfClass(c, "Healer");

            // The Wish and its answer, then a cooldown line of some other ability inside the 1.5 s an answer may take.
            c.hx().chat("Wish is ready to use! Press DROP to activate it!");
            int base = wishes(c);
            sidebar(c, "template", "dungeon", "floor", "F7", "extra", List.of("§e[M] §bHxMateA §c2,900§c❤", "§e[B] §6HxMateB §a30,100§c❤"));
            c.waitUntil("a Wish for HxMateA", mc -> (Integer) Mod.staticCall(ULT, "wishesSent") > base, 80);
            int first = wishes(c);
            c.hx().chat("Your Wish healed you for 1,234 health and granted you an absorption shield with 5,678 health!");
            c.hx().chat("This ability is on cooldown for 1s.");
            c.ctx().waitTicks(80);
            int second = wishes(c);
            c.check(second == first, (second - first) + " more Wish(es) went out in the 4 s after Hypixel answered the first");

            // Goldor's line in F7's boss room: a spot of the suite's catch floor inside the mod's F7 box. Over open air he
            // falls through the rest of the case, and default GrimAC flagged that fall (Simulation).
            c.hx().call("dungeon.tp", "x", 30.5, "y", 141.0, "z", 30.5, "yaw", 0f, "pitch", 0f);
            c.waitUntil("LiveMap boss latch in F7's boss room", mc -> (Boolean) Mod.staticCall("livemap.LiveMapFeature", "isInBoss"), 100);
            c.ctx().waitTicks(30); // past ActionGate's settle after the teleport
            c.check(c.onClient(mc -> mc.player.onGround()), "he does not stand on the catch floor");
            c.onClient(mc -> {
                PacketTrace.start();
                return null;
            });
            long mark = LogTap.mark();
            c.hx().chat(FACTORY + "...");
            for (int i = 0; i < 60 && !said(mark, "DROP_ITEM sent for 'Goldor factory destroyed'"); i++) {
                c.ctx().waitTick();
            }
            int drops = c.onClient(mc -> {
                int n = PacketTrace.sent("player_action");
                PacketTrace.stop();
                return n;
            });
            c.check(said(mark, "DROP_ITEM sent for 'Goldor factory destroyed'") && drops == 1,
                    "Goldor's factory line with three dots: " + drops + " drop packet(s) went out, wanted 1");
            // The one-character ending is the same line: seen, and refused only because it fires once a world.
            long again = LogTap.mark();
            c.hx().chat(FACTORY + "…");
            c.ctx().waitTicks(10);
            c.check(said(again, "'Goldor factory destroyed' skipped: already fired this world"), "the line with one ellipsis character was not recognized");
            c.note("one Wish for its answer, one drop packet for Goldor's line, both endings recognized");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall("util.SkyblockGate", "setEnabled", gateWas);
                mc.getCurrentServer().ip = ipWas;
                return null;
            });
            hub(c);
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
            c.ctx().waitTicks(10);
        }
    }
}
