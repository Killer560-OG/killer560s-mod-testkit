package dev.testkit.gametest;

import com.google.gson.JsonObject;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import static dev.testkit.gametest.Ap3RuntimeTests.LANE_X0;
import static dev.testkit.gametest.Ap3RuntimeTests.node;
import static dev.testkit.gametest.Ap3RuntimeTests.onClient;

/**
 * With Inventory Walk on, AP3 keeps running while his own inventory is open. Two USE nodes down a lane, the inventory
 * opened as AP3 takes over, one click of his in the tick of a node's use (or of a movement packet): both nodes act, the
 * click reaches the server once and never while it has him moving, GrimAC quiet (run on experimental checks too).
 * A server menu, or Inventory Walk off, still stops the route.
 */
final class Ap3InvWalkCases {

    private static final String IW = "com.killer560.hub.invwalk.InventoryWalkFeature";
    private static final String IW_CFG = "com.killer560.hub.invwalk.InventoryWalkConfig";

    private Ap3InvWalkCases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1213-ap3-inv-click-use", c -> run(c, SameTick.Act.CLICK, p -> p instanceof ServerboundUseItemPacket, true, null));
        s.test("1213-ap3-inv-click-move", c -> run(c, SameTick.Act.SCREEN_CLICK,
                p -> p instanceof ServerboundMovePlayerPacket, true, null));
        s.test("1213-ap3-inv-server-menu", c -> run(c, null, null, true, "SkyBlock Menu"));
        s.test("1213-ap3-inv-off", c -> run(c, null, null, false, null));
    }

    private static boolean running(ClientGameTestContext ctx) {
        return onClient(ctx, mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.ap3.Ap3Executor", "isRunning"));
    }

    private static void run(Session c, SameTick.Act act, Predicate<Packet<?>> feature, boolean walkOn, String serverMenu) {
        ClientGameTestContext ctx = c.ctx();
        double z = Ap3RuntimeTests.lane();
        onClient(ctx, mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            Mod.set(IW_CFG, "setEnabled", walkOn);
            Mod.set(IW_CFG, "setStopToClick", true);
            Mod.setField(IW, "heldForTest", Set.of());
            return null;
        });
        Ap3SameTick1105Cases.restock(c);
        Object first = node("USE", LANE_X0 + 10.0, z, 20f, -35f, 1.0, 3.0);
        Object second = node("USE", LANE_X0 + 16.0, z, 20f, -35f, 1.0, 3.0);
        Ap3RuntimeTests.set(first, "useItemId", "AP3_TEST_WAND");
        Ap3RuntimeTests.set(second, "useItemId", "AP3_TEST_WAND");
        Object stop = node("STOP", LANE_X0 + 22.0, z, -90f, 0f, 2.0, 3.0);
        SameTick st = null;
        try {
            long since = c.hx().head();
            Ap3RuntimeTests.walkIntoRun(c, z, Ap3RuntimeTests.runNode(z), first, second, stop);
            double from = onClient(ctx, mc -> mc.player.getX());
            if (serverMenu != null) {
                c.hx().menu(serverMenu, 6, Map.of(13, "minecraft:diamond"), null);
            } else {
                onClient(ctx, mc -> {
                    dev.testkit.compat.McCompat.setScreen(mc, new InventoryScreen(mc.player));
                    return null;
                });
            }
            if (act != null) {
                st = onClient(ctx, mc -> {
                    // His one click goes in between the tick that takes him into the first node and the tick the node acts in.
                    SameTick s = SameTick.start(act, 1, feature, 7, 8)
                            .armedBy(() -> Ap3RuntimeTests.contains(first, mc.player.position()));
                    s.untilMet(10);
                    return s;
                });
            }
            for (int t = 0; t < 120 && (t < 40 || running(ctx)); t++) {
                ctx.waitTick();
            }
            ctx.waitTicks(10);
            double moved = onClient(ctx, mc -> mc.player.getX()) - from;
            boolean inInventory = onClient(ctx, mc -> dev.testkit.compat.McCompat.screen(mc) instanceof InventoryScreen);
            int uses = (int) c.hx().events(since, "use_item").stream()
                    .filter(e -> "minecraft:stick".equals(e.get("item").getAsString())).count();
            List<JsonObject> clicks = c.hx().events(since, "container.click");
            c.note(String.format(Locale.ROOT, "walk on %s, menu %s: %d node use(s), moved %.2f, inventory open %s, %d click(s)"
                    + " (%d moving)%s", walkOn, serverMenu, uses, moved, inInventory, clicks.size(),
                    InvWalkCampaignTests.movingClicks(clicks), st == null ? "" : "; " + st.report()));
            if (act == null) {
                c.check(!running(ctx) && uses == 0, "the route did not stop for the screen: " + uses + " node use(s)");
            } else {
                c.check(inInventory, "the inventory did not stay open");
                c.check(uses == 2 && moved > 8, "the route did not carry on under his inventory: " + uses + " node use(s), moved "
                        + moved);
                c.check(st.done() > 0 && st.met(), "his click never met the feature's packet (nothing tested): " + st.report());
                c.check(clicks.size() == st.done() && InvWalkCampaignTests.movingClicks(clicks) == 0, "his " + st.done()
                        + " click(s) did not reach the server once each, standing: " + clicks.size());
            }
        } finally {
            SameTick done = st;
            onClient(ctx, mc -> {
                if (done != null) {
                    done.close();
                }
                Ap3RuntimeTests.staticCallStop();
                if (mc.player.containerMenu != mc.player.inventoryMenu) {
                    mc.player.closeContainer();
                }
                dev.testkit.compat.McCompat.setScreen(mc, null);
                Mod.set(IW_CFG, "setEnabled", false);
                Mod.setField(IW, "heldForTest", null);
                return null;
            });
        }
    }
}
