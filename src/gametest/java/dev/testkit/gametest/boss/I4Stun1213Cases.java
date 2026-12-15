package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.harness.WireCapture;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

/**
 * {@code 1213-same-autoi4stun-*}: Auto Stun Goldor's Last Breath release with his own use, attack or hotbar swap in the
 * same tick, after a Storm death line on the i4 platform. GrimAC must say nothing. Run with experimental checks too.
 */
final class I4Stun1213Cases {

    static final String PREFIX = "1213-same-autoi4stun-";
    private static final String CFG = GrimTickCases.I4_CFG;
    private static final SameTick.Act[] ACTS = {SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP};

    private I4Stun1213Cases() {
    }

    static void register(Session s) {
        for (SameTick.Act a : ACTS) {
            s.test(PREFIX + a.name().toLowerCase(java.util.Locale.ROOT), c -> run(c, a));
        }
    }

    private static int since() {
        return (Integer) Mod.staticCall("i4sensors.I4SensorsFeature", "ticksSinceStormDeath");
    }

    private static void run(Session c, SameTick.Act act) throws Exception {
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", false)
                     .with(CFG, "StunGoldor", true).with(CFG, "AutoI4Enabled", false)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
            c.server().command("give @a arrow 64");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            int shots0 = c.onClient(mc -> (Integer) Mod.staticCall("i4sensors.GoldorStun", "shots"));
            WireCapture.start();
            st = c.onClient(mc -> {
                SameTick s = SameTick.start(act, 1, p -> p instanceof ServerboundPlayerActionPacket, 1, 4);
                if (act == SameTick.Act.ATTACK) {
                    // His click is queued a few ticks around the release (planned near tick 58 at no ping).
                    // Vanilla drops a click made while drawing, so they go on past the release.
                    s.armedBy(() -> since() >= 56).allow(20);
                } else {
                    s.behindFeature().allow(1);
                }
                return s;
            });
            c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
            if (act == SameTick.Act.ATTACK) {
                c.ctx().waitTicks(10); // until then since() may still read the last case's Storm death
                for (int i = 0; i < 70 && c.onClient(mc -> since()) < 40; i++) c.ctx().waitTicks(1);
                // All round him, only once he is drawing (it would take his right click): the body turns, his crosshair does not.
                c.server().command("summon interaction 63.5 125.5 40.5 {width:6f,height:6f,response:1b,Tags:[\"i4stun\"]}");
            }
            c.ctx().waitTicks(80);
            WireCapture.stop();
            int shots = c.onClient(mc -> (Integer) Mod.staticCall("i4sensors.GoldorStun", "shots")) - shots0;
            c.note("releases " + shots + " at Storm death + " + Mod.staticCall("i4sensors.GoldorStun", "lastReleaseTick"));
            c.check(shots == 1, "Auto Stun Goldor released " + shots + " times, want 1");
            SameTick s2 = st;
            st = null;
            SameTick.judge(c, s2, "auto stun goldor " + act,
                    act == SameTick.Act.ATTACK ? SameTick.Expect.ACTED : SameTick.Expect.SHARE);
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged Auto Stun Goldor (" + act + ")");
        } finally {
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                Mod.set(CFG, "setAutoI4Enabled", false);
                return null;
            });
            c.server().command("kill @e[tag=i4stun]");
            GrimTickCases.i4Cleanup(c);
        }
    }
}
