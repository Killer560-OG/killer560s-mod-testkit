package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;

/**
 * oldtrap-stop-1202: 1202-sim-acbloodrush's Autopilot warped into Old Trap with no Superboom in the hotbar; the route's
 * start node (BOOM) ended at once and the run stopped "in Old Trap, a trap room, can't warp out". A trap whose route
 * opens with a BOOM is not one Dungeon Autopilot may take without a Superboom (AutoTrap.usable), so it goes on to the
 * next room instead. Old Trap: not usable without one, usable with one; New Trap (starts on a PATH) usable either way.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapNoBoom1202Tests implements FabricClientGameTest {

    static final String NAME = "1202-sim-trap-noboom";
    private static final String AUTO_TRAP = "com.killer560.hub.autotrap.AutoTrap";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (Scenario.legitSkip(NAME)) {
            return;
        }
        Integer renderBefore = SimTrapRoutes1121Tests.setUp(ctx, NAME);
        if (renderBefore == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        try {
            SimTrapRoutes1121Tests.oneFloor(ctx, failures, "Old Trap", 0, (c, f, trap, rot, tag, north) -> {
                emptyInventory(c);   // oneFloor hands him the sim gear, a Superboom included
                boolean without = usable(c, "Old Trap");
                boolean newWithout = usable(c, "New Trap");
                SimTrapRoutes1121Tests.giveItems(c);
                boolean with = usable(c, "Old Trap");
                String res = tag + ": Old Trap usable without a Superboom " + without + ", with one " + with
                        + "; New Trap without " + newWithout;
                System.out.println("[" + NAME + "] " + res);
                if (without || !with || !newWithout) {
                    f.add(res + " (want false, true; New Trap true)");
                }
            });
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            SimTrapRoutes1121Tests.tearDown(ctx, renderBefore);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    private static void emptyInventory(ClientGameTestContext ctx) {
        java.util.concurrent.atomic.AtomicBoolean done = new java.util.concurrent.atomic.AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp != null) {
                    for (int i = 0; i < 36; i++) {
                        sp.getInventory().setItem(i, net.minecraft.world.item.ItemStack.EMPTY);
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
        ctx.waitTicks(10);
    }

    private static boolean usable(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO_TRAP, "usable",
                new Class<?>[]{String.class}, new Object[]{room}));
    }
}
