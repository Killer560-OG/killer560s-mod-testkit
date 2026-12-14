package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static dev.testkit.gametest.InvWalkCampaignTests.*;

/**
 * Inventory Walk walks only in his own inventory. 1213-iw-own-walk: he keeps walking with it open, and a click of his in
 * the tick of a movement packet reaches the server once, never while it has him moving, with GrimAC clean.
 * 1213-iw-own-server: a menu the server opened is not walked in, whether he stands or was walking in his inventory when it
 * came. Run on default and experimental checks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class InvWalkOwnTests implements FabricClientGameTest {

    static final int X = -12200;
    static final int Z = -9000;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        own(ctx, "1213-iw-own-walk", true);
        own(ctx, "1213-iw-own-server", false);
    }

    private static void own(ClientGameTestContext ctx, String nm, boolean inventory) {
        if (!Mod.isCheat()) {
            Scenario.skipped(nm, "legit jar");
            return;
        }
        Scenario.runJudgingOwnFlags(ctx, nm, (server, scenario) -> arena(server, X, Z), (server, scenario) -> {
            boolean gate = gateOff(ctx);
            Rows rows = new Rows(ctx, server, scenario);
            try (Hx hx = Hx.connect()) {
                iwOn(ctx, true, 0);
                if (inventory) {
                    walkRow(ctx, server, hx, rows);
                    clickRow(ctx, server, hx, rows, SameTick.Act.CLICK);
                    clickRow(ctx, server, hx, rows, SameTick.Act.SCREEN_CLICK);
                } else {
                    serverRow(ctx, server, hx, rows, "SkyBlock Menu", false);
                    serverRow(ctx, server, hx, rows, "Chest", false);
                    serverRow(ctx, server, hx, rows, "SkyBlock Menu", true);
                }
            } finally {
                WireCapture.stop();
                WireCapture.describe = null;
                tearDown(ctx, gate);
            }
            rows.finish(nm);
        });
    }

    private static void runUp(ClientGameTestContext ctx, TestServer server) {
        keys(ctx, Set.of());
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        tp(server, ctx, X - 15.5, SURFACE_Y, Z + 0.5, -90f);
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.getInput().holdKey(o -> o.keySprint);
        keys(ctx, SPRINT);
        ctx.waitTicks(8);
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        keys(ctx, Set.of());
        closeScreen(ctx);
        ctx.waitTicks(15);
    }

    private static boolean active(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(IW, "isActive"));
    }

    private static void walkRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        rows.begin();
        runUp(ctx, server);
        openInventory(ctx);
        double[] c0 = cpos(ctx);
        double[] s0 = spos(state(hx));
        ctx.waitTicks(30);
        double client = flat(c0, cpos(ctx));
        double serverMoved = flat(s0, spos(state(hx)));
        boolean on = active(ctx);
        stop(ctx);
        rows.end("walks on in his inventory", on && client > 4 && serverMoved > 4, String.format(Locale.ROOT,
                "active %s, client %.2f, server %.2f", on, client, serverMoved), null);
    }

    private static void clickRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows, SameTick.Act act) {
        rows.begin();
        long since = hx.head();
        runUp(ctx, server);
        openInventory(ctx);
        ctx.waitTicks(3);
        double[] c0 = cpos(ctx);
        WireCapture.describe = o -> o.getClass().getSimpleName();
        WireCapture.start();
        SameTick[] st = {ctx.computeOnClient(mc -> SameTick.start(act, 1,
                (Packet<?> p) -> p instanceof ServerboundMovePlayerPacket, 13, 13))};
        for (int t = 0; t < 10 && st[0].done() == 0; t++) {
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> st[0].close());
        for (int t = 0; t < 40 && hx.events(since, "container.click").isEmpty(); t++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(15);
        int sent = (int) WireCapture.snapshot().stream()
                .filter(s -> s.className().contains("ServerboundContainerClickPacket")).count();
        WireCapture.stop();
        List<JsonObject> clicks = hx.events(since, "container.click");
        double moved = flat(c0, cpos(ctx));
        int moving = movingClicks(clicks);
        stop(ctx);
        rows.end("same tick " + act, sent == 1 && clicks.size() == 1 && moving == 0 && moved > 1.5, String.format(Locale.ROOT,
                "%d click(s) on the wire, %d at the server (%d while it had him moving), walked %.2f; %s", sent, clicks.size(),
                moving, moved, st[0].report()), null);
    }

    /** A server menu: keys held for 20 ticks after any slide, he stays put and Inventory Walk is off. */
    private static void serverRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows, String title,
                                  boolean fromInventory) {
        rows.begin();
        boolean walking = true;
        if (fromInventory) {
            runUp(ctx, server);
            openInventory(ctx);
            ctx.waitTicks(10);
            walking = active(ctx);
        } else {
            keys(ctx, Set.of());
            tp(server, ctx, X - 15.5, SURFACE_Y, Z + 0.5, -90f);
        }
        hx.menu(title, title.equals("Chest") ? 3 : 6, Map.of(13, "minecraft:diamond"), null);
        boolean up = false;
        for (int t = 0; t < 30 && !up; t++) {
            ctx.waitTicks(1);
            up = ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s
                    && s.getMenu().containerId != 0);
        }
        ctx.getInput().holdKey(o -> o.keyUp);
        ctx.getInput().holdKey(o -> o.keySprint);
        keys(ctx, SPRINT);
        ctx.waitTicks(15);
        double[] c0 = cpos(ctx);
        double[] s0 = spos(state(hx));
        ctx.waitTicks(20);
        double client = flat(c0, cpos(ctx));
        double serverMoved = flat(s0, spos(state(hx)));
        boolean on = active(ctx);
        stop(ctx);
        rows.end((fromInventory ? "walking, then " : "") + title + ": no walk", walking && up && !on && client < 0.1
                && serverMoved < 0.1, String.format(Locale.ROOT, "menu up %s, active %s, client %.2f, server %.2f", up, on,
                client, serverMoved), null);
    }
}
