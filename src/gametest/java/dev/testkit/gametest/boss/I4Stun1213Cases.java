package dev.testkit.gametest.boss;

import java.util.List;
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
                // The release goes in vanilla's own place (handleKeybinds), so his action is queued around it. His click while
                // drawing is dropped by vanilla and the release waits on a queued one; a swap before the release would cancel the
                // shot, so his lands with the swap back.
                SameTick s = SameTick.start(act == SameTick.Act.USE ? SameTick.Act.USE_KEY : act, 1,
                        p -> p instanceof ServerboundPlayerActionPacket, 1, 4);
                if (act == SameTick.Act.ATTACK) {
                    s.digAnywhereWhen(() -> true).armedBy(() -> since() >= 56).allow(20);
                } else if (act == SameTick.Act.USE) {
                    s.armedBy(() -> since() >= 56).allow(3);
                } else {
                    s.armedBy(() -> since() >= 58).allow(1);
                }
                return s;
            });
            c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
            c.ctx().waitTicks(80);
            WireCapture.stop();
            int shots = c.onClient(mc -> (Integer) Mod.staticCall("i4sensors.GoldorStun", "shots")) - shots0;
            c.note("releases " + shots + " at Storm death + " + Mod.staticCall("i4sensors.GoldorStun", "lastReleaseTick"));
            c.check(shots == 1, "Auto Stun Goldor released " + shots + " times, want 1");
            SameTick s2 = st;
            st = null;
            SameTick.judge(c, s2, "auto stun goldor " + act, SameTick.Expect.ACTED);
            // Auto i4's own shots release in the tick of the use (PacketOrderI, its own job); everything else counts.
            List<String> flags = c.scenario().flags();
            List<String> mine = flags.subList(flags0, flags.size()).stream().filter(f -> !(f.contains("PacketOrderI")
                    && f.contains("type=release") && f.contains("rightClicking=true"))).toList();
            c.check(mine.isEmpty(), "GrimAC flagged Auto Stun Goldor (" + act + "): " + mine);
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
            GrimTickCases.i4Cleanup(c);
        }
    }
}
