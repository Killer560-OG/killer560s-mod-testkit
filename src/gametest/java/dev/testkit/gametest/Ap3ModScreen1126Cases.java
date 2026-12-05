package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;

/**
 * mod automation-in-mod-screens-1126 (killer560, 2026-11-26: "make sure that everything related to automation keeps
 * working in our custom menus ... for every single feature"). A short AP3 route - his walk into a RUN, a WALK further
 * east, a STOP at the end - with the mod's settings menu opened the tick AP3 takes over. AP3 must carry him the whole
 * way to the STOP under the open menu (judged on his position), and the menu must still be up. Before 1126 AP3 stopped
 * with "a screen opened" and he stood still at the RUN.
 */
final class Ap3ModScreen1126Cases {

    static final String NAME = "1126-ap3-modscreen-menu";

    private Ap3ModScreen1126Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            s.test(NAME, c -> c.skipLegit("AP3 is cheat-only: nothing runs on a legit jar (checked by its absence)"));
            return;
        }
        s.test(NAME, Ap3ModScreen1126Cases::menu);
    }

    private static void menu(Session c) {
        ClientGameTestContext ctx = c.ctx();
        ctx.getInput().pressKey(options -> options.keyHotbarSlots[0]);
        ctx.waitTicks(2);
        double z = Ap3RuntimeTests.lane();
        Object run = Ap3RuntimeTests.runNode(z);
        Object walk = node("WALK", LANE_X0 + 12.5, z, -90f, 0f, 1.0, 3.0);
        Object stop = node("STOP", LANE_X0 + 30.0, z, -90f, 0f, 3.0, 3.0);
        long mark = LogTap.mark();
        try {
            Ap3RuntimeTests.walkIntoRun(c, z, run, walk, stop);
            double x0 = onClient(ctx, mc -> {
                ModScreenOpen.open(mc, ModScreenOpen.Which.MENU);
                return mc.player.getX();
            });
            double x = x0;
            boolean reached = false;
            for (int t = 0; t < 140 && !reached; t++) {
                ctx.waitTick();
                x = onClient(ctx, mc -> mc.player.getX());
                reached = x >= LANE_X0 + 28.5;
            }
            ctx.waitTicks(10);
            String shown = onClient(ctx, ModScreenOpen::shown);
            boolean stopped = false;
            for (String l : LogTap.since(mark)) {
                if (l.contains("[AP3]") && l.contains("screen")) {
                    c.note("  " + l.trim());
                    stopped |= l.contains("a screen opened");
                }
            }
            c.note(String.format(Locale.ROOT, "AP3 under the settings menu: x %.2f -> %.2f, reached the STOP %b, screen %s",
                    x0, x, reached, shown));
            c.check(x - x0 > 15.0, String.format(Locale.ROOT, "AP3 did not move him under the settings menu (%.2f blocks)",
                    x - x0));
            c.check(reached, String.format(Locale.ROOT, "AP3 never carried him to the STOP (ended at x %.2f)", x));
            c.check(!stopped, "AP3 stopped because a screen opened");
            c.check("ModScreen".equals(shown), "the settings menu did not stay open: " + shown);
        } finally {
            onClient(ctx, mc -> {
                McCompat.setScreen(mc, null);
                Ap3RuntimeTests.staticCallStop();
                return null;
            });
        }
    }
}
