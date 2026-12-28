package dev.testkit.gametest.boss;

import java.util.List;
import dev.testkit.gametest.SameTick;
import dev.testkit.harness.WireCapture;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.compat.McCompat;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;

/**
 * {@code 1214-same-autoi4release-*}: Auto i4's own bow release (the tick after its shot) with his own use, attack or
 * hotbar swap in that same tick. GrimAC must say nothing, PacketOrderI included. Run with experimental checks too.
 * {@code 1225-same-autoi4shot-screen}: his inventory key pressed between ticks while a shot is due. The screen lets every key
 * go later in that tick, so a shot of that tick would be let go in it (experimental PacketOrderI).
 */
final class I4Release1214Cases {

    static final String PREFIX = "1214-same-autoi4release-";
    static final String SCREEN = "1225-same-autoi4shot-screen";
    private static final String CFG = GrimTickCases.I4_CFG;
    private static final SameTick.Act[] ACTS = {SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP};

    private I4Release1214Cases() {
    }

    static void register(Session s) {
        for (SameTick.Act a : ACTS) {
            s.test(PREFIX + a.name().toLowerCase(java.util.Locale.ROOT), c -> run(c, a));
        }
        s.test(SCREEN, I4Release1214Cases::screen);
    }

    private static void screen(Session c) throws Exception {
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", false)
                     .with(CFG, "StunGoldor", false).with(CFG, "AutoI4Rotate", true).with(CFG, "AutoI4Enabled", false)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            c.hx().call("dungeon.shortbow", "enabled", true, "cooldownTicks", 6);
            long since = c.hx().head();
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            c.server().command("setblock " + GrimTickCases.I4_TARGETS[0].getX() + " " + GrimTickCases.I4_TARGETS[0].getY()
                    + " " + GrimTickCases.I4_TARGETS[0].getZ() + " emerald_block");
            c.ctx().waitTicks(20);
            c.check(!c.hx().events(since, "shortbow.shot").isEmpty(), "Auto i4 never shot - nothing tested");
            WireCapture.start();
            boolean pressed = false;
            for (int i = 0; i < 100 && !pressed; i++) {
                pressed = c.onClient(mc -> {
                    long due = ((Number) Mod.staticField("i4sensors.AutoI4Feature", "nextClickAtMs")).longValue();
                    if (McCompat.screen(mc) != null || mc.player.isUsingItem() || System.currentTimeMillis() < due) {
                        return false;
                    }
                    KeyMapping.click(mc.options.keyInventory.getDefaultKey()); // between ticks, as a real key press
                    return true;
                });
                c.ctx().waitTicks(1);
            }
            c.check(pressed, "no tick with a shot due (nothing tested)");
            c.ctx().waitTicks(5);
            WireCapture.stop();
            c.check(c.onClient(mc -> McCompat.screen(mc) instanceof InventoryScreen), "his inventory never opened (nothing tested)");
            boolean use = false;
            boolean release = false;
            for (WireCapture.Sent w : WireCapture.snapshot()) {
                use |= w.type().endsWith("use_item");
                release |= w.type().endsWith("player_action");
                if (w.type().endsWith("client_tick_end")) {
                    c.check(!(use && release), "Auto i4 shot and let the bow go in the tick his inventory opened");
                    use = release = false;
                }
            }
            List<String> flags = c.scenario().flags();
            List<String> mine = List.copyOf(flags.subList(flags0, flags.size()));
            c.check(mine.isEmpty(), "GrimAC flagged his inventory key on a due shot: " + mine);
        } finally {
            WireCapture.stop();
            c.onClient(mc -> {
                McCompat.setScreen(mc, null);
                return null;
            });
            GrimTickCases.i4Cleanup(c);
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
            long since = c.hx().head(); // before its first shot: his swap takes the bow away in the first drawn tick
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(0);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            WireCapture.start();
            st = c.onClient(mc -> {
                // Armed at the end of a shot's tick (the bow is drawing), so his action lands in the release's tick. His use is
                // counted from slot 4: from slot 0 every shot of Auto i4's own counted as his.
                SameTick s = SameTick.start(act == SameTick.Act.USE ? SameTick.Act.USE_KEY : act, 1,
                        p -> p instanceof ServerboundPlayerActionPacket a
                                && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM,
                        act == SameTick.Act.USE ? 4 : 0, 4);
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
            // Vanilla drops a use or attack click while an item is in use, so the wire can carry only his swap with the release: his
            // click is pressed for the release's tick.
            SameTick.judge(c, s2, "auto i4 release " + act, act == SameTick.Act.SWAP ? SameTick.Expect.SHARE : SameTick.Expect.INPUT);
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
