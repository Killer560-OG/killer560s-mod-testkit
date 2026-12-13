package dev.testkit.gametest;

import dev.testkit.gametest.hx.Session;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.Locale;

import static dev.testkit.gametest.Ap3RuntimeTests.EXEC;
import static dev.testkit.gametest.Ap3RuntimeTests.lane;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;
import static dev.testkit.gametest.Ap3RuntimeTests.runNode;
import static dev.testkit.gametest.Ap3RuntimeTests.walkIntoRun;

/** Mod answers-ghost-1212: AP3 does nothing while he is a dungeon ghost. */
final class Ap3Ghost1212Cases {

    private Ap3Ghost1212Cases() {
    }

    static void register(Session s) {
        if (!Ap3Crystal1109Cases.cheatBuild()) { // AP3 does not run on a legit jar
            Scenario.skipped("1212-ap3-ghost-stops", "AP3 is cheat-only (legit jar)");
            return;
        }
        s.test("1212-ap3-ghost-stops", Ap3Ghost1212Cases::ghost);
    }

    /** Mod answers-ghost-1212 (killer560 12-12: routes do nothing while you're a dungeon ghost): the ghost's "Haunt" item
     *  in hotbar slot 1 stops a running route at once, and the held walk lets go. */
    private static void ghost(Session c) {
        ClientGameTestContext ctx = c.ctx();
        try {
            double z = lane();
            walkIntoRun(c, z, runNode(z));
            c.server().command("item replace entity @p hotbar.0 with minecraft:bone[custom_name=\"Haunt\"]");
            boolean stopped = false;
            int ticks = 0;
            for (; ticks < 10 && !stopped; ticks++) {
                ctx.waitTick();
                stopped = !onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isRunning"));
            }
            String held = onClient(ctx, mc -> mc.player.getInventory().getItem(0).getHoverName().getString());
            double x0 = onClient(ctx, mc -> mc.player.getX());
            ctx.waitTicks(10);
            double drift = onClient(ctx, mc -> mc.player.getX()) - x0;
            c.note(String.format(Locale.ROOT, "slot 1 '%s': AP3 stopped=%s after %d tick(s), drift %.2f in the 10 ticks after", held,
                    stopped, ticks, drift));
            if (!held.contains("Haunt")) {
                throw new AssertionError("the Haunt item never reached slot 1 ('" + held + "') - the case proves nothing");
            }
            if (!stopped || drift > 0.6) {
                throw new AssertionError(String.format(Locale.ROOT, "AP3 kept running as a ghost (stopped=%s, drift %.2f)", stopped, drift));
            }
        } finally {
            c.server().command("item replace entity @p hotbar.0 with minecraft:air");
            onClient(ctx, mc -> {
                ModUnderTest.staticCall(EXEC, "stop", new Class<?>[]{String.class}, new Object[]{"test end"});
                return null;
            });
        }
    }
}
