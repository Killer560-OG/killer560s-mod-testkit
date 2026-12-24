package dev.testkit.gametest.boss;

import java.util.List;
import java.util.Locale;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;

/**
 * {@code 1213-same-autoi4stun-<use|attack|swap>-<in|shot|back>}: Auto Stun Goldor on the i4 platform after this case's own
 * Storm death line, with his own right click, left click, or hotbar key and right click in the very server tick of its swap to
 * the Last Breath (in), its release (shot) or its swap back (back). GrimAC must say nothing. Run with experimental checks too.
 *
 * <p>In the shot's tick vanilla drops his clicks (a bow is drawn), so no wire can carry both. He clicks in every tick from the
 * planned one there: the stun waits his clicks out for {@link #LATE} ticks, then releases with his click in that same tick, and
 * his next one goes out in the tick after it, the swap back's. A hotbar key ends a draw, and the stun waits for it too, so his
 * held-item change goes out with the release only in that late tick; his left clicks hold the shot until then.
 */
final class I4Stun1213Cases {

    static final String PREFIX = "1213-same-autoi4stun-";
    private static final String CFG = GrimTickCases.I4_CFG;
    private static final String STUN = "i4sensors.GoldorStun";
    private static final String SENSORS = "i4sensors.I4SensorsFeature";
    private static final int BOW = 0;
    private static final int LAST_BREATH = 1;
    private static final int STICK = 4;
    /** GoldorStun.LATE_TICKS. */
    private static final int LATE = 4;

    private enum When { IN, SHOT, BACK }

    /** Ticks' ends this run found the stun waiting to swap back. */
    private static int backs;

    private I4Stun1213Cases() {
    }

    static void register(Session s) {
        for (When w : When.values()) {
            String at = "-" + w.name().toLowerCase(Locale.ROOT);
            s.test(PREFIX + "use" + at, c -> run(c, SameTick.Act.USE_KEY, w));
            s.test(PREFIX + "attack" + at, c -> run(c, SameTick.Act.ATTACK, w));
            s.test(PREFIX + "swap" + at, c -> run(c, SameTick.Act.HOTBAR_USE, w));
        }
    }

    private static long stormDeath() {
        return (Long) Mod.staticCall(SENSORS, "stormDeathAtMs");
    }

    private static int sinceStormDeath() {
        return (Integer) Mod.staticCall(SENSORS, "ticksSinceStormDeath");
    }

    private static int releaseAt() {
        return (Integer) Mod.staticField(STUN, "releaseAt");
    }

    private static int releasedAt() {
        return (Integer) Mod.staticCall(STUN, "lastReleaseTick");
    }

    /** The one packet of the stun's that {@code when} names (Auto i4's own shots end in releases too). */
    private static boolean feature(When when, Packet<?> p) {
        return when == When.SHOT
                ? p instanceof ServerboundPlayerActionPacket a && a.getAction() == ServerboundPlayerActionPacket.Action.RELEASE_USE_ITEM
                        && releasedAt() == sinceStormDeath()
                : p instanceof ServerboundSetCarriedItemPacket h && h.getSlot() == (when == When.IN ? LAST_BREATH : BOW);
    }

    /** Asked at every tick's end: whether his action goes in now, for the next tick. */
    private static boolean now(SameTick.Act act, When when) {
        Minecraft mc = Minecraft.getInstance();
        String step = String.valueOf(Mod.staticField(STUN, "step"));
        if (when == When.IN) {
            return step.equals("SWAP") && mc.player.getInventory().getSelectedSlot() != LAST_BREATH;
        }
        if (when == When.BACK) {
            return step.equals("BACK") && ++backs == 2; // ActionGate gives away the tick after the stun's own release
        }
        // How late the stun is at the next tick's START, which reads this same count.
        int late = step.equals("DRAW") ? sinceStormDeath() - releaseAt() : -1;
        if (act != SameTick.Act.HOTBAR_USE) {
            return late >= 0 || step.equals("BACK");
        }
        if (late >= 0 && late < LATE) {
            KeyMapping.click(mc.options.keyAttack.getDefaultKey());
        }
        return late == LATE;
    }

    private static void run(Session c, SameTick.Act act, When when) throws Exception {
        SameTick st = null;
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(CFG, "AutoSwapToBow", false).with(CFG, "AutoMask", false)
                     .with(CFG, "StunGoldor", true).with(CFG, "AutoI4Enabled", false)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            c.server().command("item replace entity @a hotbar.1 with bow[custom_data={id:\"LAST_BREATH\"}]");
            c.server().command("give @a arrow 64");
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(BOW);
                Mod.set(CFG, "setAutoI4Enabled", true);
                return null;
            });
            c.ctx().waitTicks(10);
            int flags0 = c.scenario().flags().size();
            int shots0 = c.onClient(mc -> (Integer) Mod.staticCall(STUN, "shots"));
            // The slot his packets go out from, so none of the stun's own count as his (its draw is a use of the Last Breath's).
            int his = act == SameTick.Act.USE_KEY ? when == When.IN ? LAST_BREATH : BOW : STICK;
            st = c.onClient(mc -> {
                backs = 0;
                long before = stormDeath(); // the last case's death still counts: only a new one starts his action
                SameTick s = SameTick.start(act, Integer.MAX_VALUE, p -> feature(when, p), his, his)
                        .armedBy(() -> stormDeath() != before).digAnywhereWhen(() -> true).forceWhen(() -> now(act, when));
                if (when != When.SHOT) {
                    s.allow(1);
                }
                return s;
            });
            c.hx().chat("[BOSS] Storm: I should have known that I stood no chance.");
            c.ctx().waitTicks(80);
            int shots = c.onClient(mc -> (Integer) Mod.staticCall(STUN, "shots")) - shots0;
            int released = releasedAt();
            c.note("releases " + shots + " at Storm death + " + released + ", planned + " + releaseAt());
            c.check(shots == 1, "Auto Stun Goldor released " + shots + " times, want 1");
            int late = when == When.SHOT ? LATE : 0;
            c.check(released - releaseAt() == late, "the release came " + (released - releaseAt()) + " ticks after its planned one, want " + late);
            SameTick s2 = st;
            st = null;
            boolean dropped = when == When.SHOT && act != SameTick.Act.HOTBAR_USE;
            SameTick.judge(c, s2, "auto stun goldor " + act + " " + when, dropped ? SameTick.Expect.INPUT : SameTick.Expect.SHARE);
            // Auto i4's own right clicks look like his on the wire: the tick he pressed for must be the stun's.
            c.check(s2.inputMet() > 0, "his " + act + " was not pressed for the stun's own tick (" + s2.report() + ")");
            c.check(!dropped || s2.playerRightAfterFeature() > 0, "his click after the shot's tick did not go out in the next one (" + s2.report() + ")");
            List<String> flags = c.scenario().flags();
            List<String> mine = List.copyOf(flags.subList(flags0, flags.size()));
            c.check(mine.isEmpty(), "GrimAC flagged Auto Stun Goldor (" + act + " " + when + "): " + mine);
        } finally {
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
