package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.LogTap;
import net.minecraft.core.BlockPos;

/**
 * 1231-hx-homehold (mod f2stalls-1231; his F2, 12-31 12:54:14): a route ends with a chest still being taken, so the warp
 * queue is held, and the run is over, so the green-room trip queues behind that hold. The last-node wait must still end
 * it; the old jar left it to the 200-tick safety. The end of the route is set by hand: hold, wait and trip.
 */
final class HxHomeHold1231Cases {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String HIDE = "autosecret.HideWhenLow";

    private HxHomeHold1231Cases() {
    }

    static void register(Session s) {
        s.test("1231-hx-homehold", HxHomeHold1231Cases::run);
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret is cheat-only");
            return;
        }
        try {
            BlockPos goal = HxGreenWarp1126Cases.stage(c, false)[0];
            long m = LogTap.mark();
            c.onClient(mc -> {
                Mod.setField(AS, "phase", Mod.enumValue(AS + "$Phase", "DECIDE"));
                // Without the run's world Auto Secret takes it for a world change and cancels the trip.
                Mod.setField(AS, "level", mc.level);
                Mod.setField(AS, "leaveWaitRoom", "Nowhere");
                Mod.setField(AS, "leaveWaitTicks", 0);
                Mod.staticCall(CE, "setHold", true);
                Mod.staticCall(HIDE, "testGoHome", goal);
                return null;
            });
            int ticks = 0;
            while (ticks < 260 && !c.onClient(mc -> mc.player.blockPosition().equals(goal))) {
                c.ctx().waitTick();
                ticks++;
            }
            c.note("at the goal after " + ticks + " tick(s)");
            c.check(ticks < 260, "the trip home never got there");
            c.check(ticks < 60, "the trip home waited " + ticks + " ticks behind the route's hold");
            c.check(LogTap.since(m).stream().anyMatch(l -> l.contains("of the last-node wait")),
                    "the last-node wait never ended the hold");
        } finally {
            c.onClient(mc -> {
                Mod.staticCall(HIDE, "testGoHome", (Object) null);
                Mod.staticCall(AS, "stop", "test over", true);
                Mod.staticCall(CE, "setHold", false);
                return null;
            });
            HxGreenWarp1126Cases.clean(c);
        }
    }
}
