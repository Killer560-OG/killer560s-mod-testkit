package dev.testkit.gametest.boss;

import java.util.List;

import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.core.BlockPos;

/**
 * {@code 1224-i4prevent-togglesneak}: I4 Leap's Prevent Inputs with Sneak on Toggle, where setDown(false) does nothing. A sneak
 * toggled on while Auto i4 still has shots must be let go. GrimAC must say nothing. Run with experimental checks too.
 */
final class I4PreventToggle1224Cases {

    private static final String LEAP = "fastleap.I4LeapConfig", FEATURE = "fastleap.I4LeapFeature";

    private I4PreventToggle1224Cases() {
    }

    static void register(Session s) {
        s.test("1224-i4prevent-togglesneak", I4PreventToggle1224Cases::run);
    }

    private static void run(Session c) throws Exception {
        if (!Mod.isCheat()) {
            c.skipLegit("Auto i4 is cheat build only");
            return;
        }
        boolean toggleWas = c.onClient(mc -> mc.options.toggleCrouch().get());
        try (HxKit.Settings off = GrimTickCases.gateOff(c);
             HxKit.Settings ip = GrimTickCases.hypixelIp(c);
             HxKit.Settings on = new HxKit.Settings(c).with(LEAP, "Enabled", true).with(LEAP, "PreventInputs", true)) {
            GrimTickCases.i4Platform(c, "TERMINATOR");
            // Prevent Inputs only runs in the F7 boss; alone, no earlier case has put him there.
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("Floor7Tracker.inF7Boss", mc -> Boolean.TRUE.equals(Mod.staticCall("fastleap.Floor7Tracker", "inF7Boss")), 100);
            int flags0 = c.scenario().flags().size();
            c.onClient(mc -> {
                mc.options.toggleCrouch().set(true);
                Mod.set(GrimTickCases.I4_CFG, "setAutoI4Enabled", true);
                return null;
            });
            BlockPos t = GrimTickCases.I4_TARGETS[0];
            c.server().command("setblock " + t.getX() + " " + t.getY() + " " + t.getZ() + " emerald_block");
            c.waitUntil("Prevent Inputs holding", mc -> (Boolean) Mod.staticCall(FEATURE, "blocksInput"), 60);
            boolean before = c.onClient(mc -> {
                mc.options.keyShift.setDown(true);
                return mc.options.keyShift.isDown();
            });
            c.check(before, "the toggled sneak was not down before - nothing tested");
            c.ctx().waitTicks(5);
            boolean down = c.onClient(mc -> mc.options.keyShift.isDown());
            boolean still = c.onClient(mc -> (Boolean) Mod.staticCall(FEATURE, "blocksInput"));
            c.note("sneak " + (down ? "DOWN" : "up") + " five ticks into Prevent Inputs, still holding " + still);
            c.check(still, "Prevent Inputs ended during the case - nothing tested");
            c.check(!down, "Prevent Inputs did not let go of the toggled sneak");
            List<String> flags = c.scenario().flags();
            c.check(flags.size() == flags0, "GrimAC flagged: " + List.copyOf(flags.subList(flags0, flags.size())));
        } finally {
            c.onClient(mc -> {
                Mod.set(GrimTickCases.I4_CFG, "setAutoI4Enabled", false);
                mc.options.keyShift.setDown(false);
                if (mc.options.keyShift.isDown()) {
                    mc.options.keyShift.setDown(true);
                }
                mc.options.toggleCrouch().set(toggleWas);
                return null;
            });
            GrimTickCases.i4Cleanup(c);
        }
    }
}
