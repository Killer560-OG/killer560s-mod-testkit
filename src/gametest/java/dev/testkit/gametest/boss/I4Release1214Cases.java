package dev.testkit.gametest.boss;

import java.util.List;
import dev.testkit.gametest.SameTick;
import dev.testkit.harness.WireCapture;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

/**
 * {@code 1214-same-autoi4release-*}: Auto i4's own bow release (the tick after its shot) with his own use, attack or
 * hotbar swap in that same tick. GrimAC must say nothing, PacketOrderI included. Run with experimental checks too.
 */
final class I4Release1214Cases {

    static final String PREFIX = "1214-same-autoi4release-";
    private static final String CFG = GrimTickCases.I4_CFG;
    private static final SameTick.Act[] ACTS = {SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP};

    private I4Release1214Cases() {
    }

    static void register(Session s) {
        for (SameTick.Act a : ACTS) {
            s.test(PREFIX + a.name().toLowerCase(java.util.Locale.ROOT), c -> run(c, a));
        }
    }

    private static void run(Session c, SameTick.Act act) throws Exception {
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", false)
                     .with(CFG, "StunGoldor", false).with(CFG, "AutoI4Rotate", true).with(CFG, "AutoI4Enabled", false)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            c.hx().call("dungeon.shortbow", "enabled", true, "cooldownTicks", 6);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            long since = c.hx().head();
            WireCapture.start();
            st = c.onClient(mc -> {
                // Armed at the end of a shot's tick (the bow is drawing), so his action lands in the release's tick.
                SameTick s = SameTick.start(act == SameTick.Act.USE ? SameTick.Act.USE_KEY : act, 1,
                        p -> p instanceof ServerboundPlayerActionPacket a
                                && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM, 0, 4);
                s.armedBy(() -> Minecraft.getInstance().player.isUsingItem()).allow(act == SameTick.Act.ATTACK ? 8 : 1);
                if (act == SameTick.Act.ATTACK) {
                    s.digAnywhereWhen(() -> true);
                }
                return s;
            });
            c.server().command("setblock " + GrimTickCases.I4_TARGETS[0].getX() + " " + GrimTickCases.I4_TARGETS[0].getY()
                    + " " + GrimTickCases.I4_TARGETS[0].getZ() + " emerald_block");
            c.ctx().waitTicks(60);
            WireCapture.stop();
            int shots = c.hx().events(since, "shortbow.shot").size();
            c.note("server fired " + shots + " Auto i4 shots");
            c.check(shots > 0, "Auto i4 never shot - nothing tested");
            SameTick s2 = st;
            st = null;
            if (act == SameTick.Act.ATTACK) {
                // Vanilla drops an attack click while an item is in use, so his click cannot share the release's tick: it
                // is pressed while the bow draws and around the shots after it.
                c.note(s2.verdict("auto i4 release ATTACK"));
                c.check(s2.done() > 0 && s2.featurePackets() > 0, "clicks " + s2.done() + ", releases " + s2.featurePackets());
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            } else {
                SameTick.judge(c, s2, "auto i4 release " + act, SameTick.Expect.ACTED);
            }
            List<String> flags = c.scenario().flags();
            List<String> mine = List.copyOf(flags.subList(flags0, flags.size()));
            c.check(mine.isEmpty(), "GrimAC flagged Auto i4's release (" + act + "): " + mine);
        } finally {
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            GrimTickCases.i4Cleanup(c);
        }
    }
}
