package dev.testkit.gametest;

import dev.testkit.harness.SimSeed;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;

/**
 * <b>1231-sim-map-long-slow-line</b>: the 1230 map trips at {@value #SLOW_MS} ms a round trip, where a long trip has more
 * warps than go out before the first answer. Each still goes a tick after the last: the trip takes one round trip more than
 * on a fast line, not two, and no warp on its way is read as a correction. The floor is held and the Aspect of the Void
 * shortened to {@value #TUNERS} tuners, so that the trips have {@value #LONG_TRIP}+ warps on a warm graph too.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimSlowLine2100Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-map-long-slow-line";
    private static final int SLOW_MS = 2100;
    private static final int LONG_TRIP = 26;
    private static final int TUNERS = -30;
    private static final long FLOOR = 1138318523638011512L;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        SimSeed.replay("*=" + FLOOR);
        SimAcWarpLost1121Tests.runCase(ctx, NAME, (c, f) -> {
            tune(c, TUNERS);
            try {
                return SimSlowLine1230Tests.trips(c, f, NAME, SLOW_MS, LONG_TRIP);
            } finally {
                tune(c, 4);
            }
        });
    }

    /** Sets the Transmission Tuners of every tuned item in the server's hotbar; the client plans by the synced tag. */
    private static void tune(ClientGameTestContext ctx, int tuners) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            server.execute(() -> {
                var inventory = server.getPlayerList().getPlayer(id).getInventory();
                for (int slot = 0; slot < 9; slot++) {
                    var stack = inventory.getItem(slot);
                    var data = stack.get(DataComponents.CUSTOM_DATA);
                    if (data != null && data.copyTag().contains("tuned_transmission")) {
                        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putInt("tuned_transmission", tuners));
                    }
                }
            });
        });
        ctx.waitTicks(10);
    }
}
