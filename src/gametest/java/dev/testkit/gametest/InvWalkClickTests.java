package dev.testkit.gametest;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.testkit.gametest.InvWalkCampaignTests.*;

/**
 * 1212-iw-click-walk (invwalk-click-1212, killer560 12-12: "if I try to click on something in the menu page while already
 * walking, then it bugs out"; "it can never close the menu itself or open it"). Menu Walk on, the server plays Hypixel
 * main's measured close (Hx menu.mainClose: a menu that takes in a moving position at 8+ server ticks old is closed). He
 * sprints into the SkyBlock Menu (his star) and clicks while still sprinting. Rows assert on the encoder wire and the
 * server: the mod sends no use_item and no close of its own while the menu is up, his click reaches the server within
 * 4 ticks (one keyless tick, not a wait for the slide to end, which lost the click to the close), never while the server
 * had him moving, and GrimAC stays clean. Run on default and experimental checks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class InvWalkClickTests implements FabricClientGameTest {

    static final String STAR = "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]";
    static final String SBM = "{\"title\":\"SkyBlock Menu\",\"rows\":6,\"fill\":true,\"slots\":{\"13\":\"minecraft:diamond\"}}";
    static final int X = -12200;
    static final int Z = -9000;
    /** Not hotbar 9: SCREEN_CLICK clicks that (empty) slot. */
    static final int STAR_SLOT = 4;
    /** His click must reach the server within this many ticks of his press. */
    static final int CLICK_TICKS = 4;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String nm = "1212-iw-click-walk";
        if (!Mod.isCheat()) {
            Scenario.skipped(nm, "legit jar");
            return;
        }
        Scenario.runJudgingOwnFlags(ctx, nm, (server, scenario) -> arena(server, X, Z), (server, scenario) -> {
            boolean gate = gateOff(ctx);
            Rows rows = new Rows(ctx, server, scenario);
            try (Hx hx = Hx.connect()) {
                iwOn(ctx, true, 0);
                ctx.runOnClient(mc -> {
                    Mod.set(IW_CFG, "setMenuWalk", true);
                    oldChain(true);
                });
                hx.call("menu.onUse", "id", "SKYBLOCK_MENU", "menu", JsonParser.parseString(SBM).getAsJsonObject());
                hx.call("menu.mainClose", "on", true, "age", 8);
                hx.give(STAR_SLOT, STAR);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(STAR_SLOT));
                ctx.waitTicks(5);
                walkRow(ctx, server, hx, rows);
                clickRow(ctx, server, hx, rows, "same tick SCREEN_CLICK", SameTick.Act.SCREEN_CLICK, null);
                clickRow(ctx, server, hx, rows, "same tick CLICK", SameTick.Act.CLICK, null);
                clickRow(ctx, server, hx, rows, "number-key swap click", null, "SWAP");
                escapeRow(ctx, server, hx, rows);
                starRow(ctx, server, hx, rows);
            } finally {
                WireCapture.stop();
                WireCapture.describe = null;
                ctx.runOnClient(mc -> {
                    Mod.set(IW_CFG, "setMenuWalk", false);
                    oldChain(false);
                });
                try (Hx hx = Hx.connect()) {
                    hx.call("menu.mainClose", "on", false);
                    hx.call("menu.onUse", "id", "SKYBLOCK_MENU", "menu", null);
                    hx.call("menu.onInvClick", "id", "SKYBLOCK_MENU", "menu", null);
                }
                tearDown(ctx, gate);
            }
            rows.finish(nm);
        });
    }

    /** An older jar's Menu Chain switch, when it still has one (the row then shows its own opens and closes). */
    private static void oldChain(boolean on) {
        try {
            Mod.set(IW_CFG, "setMenuChain", on);
        } catch (AssertionError | RuntimeException | LinkageError gone) {
            // removed: the mod has no switch that opens or closes a menu
        }
    }

    /** He walks on in the menu: the mod neither re-opens nor closes it (main's own close is the server's). */
    private static void walkRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        wireStart();
        walk(ctx, 30);
        Wire w = Wire.read();
        int closes = hx.events(since, "menu.mainclose").size();
        stop(ctx);
        rows.end("walk, no click", opened && w.uses == 0 && w.closes == 0, String.format(Locale.ROOT,
                "opened %s, %d server close(s) by main's rule; wire while up: %s", opened, closes, w), null);
    }

    /** One click of his while he sprints ({@code act} in the tick of a movement packet, else a number-key {@code input}). */
    private static void clickRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows, String label, SameTick.Act act,
                                 String input) {
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        wireStart();
        walk(ctx, 2);
        String report = "";
        if (act != null) {
            SameTick[] st = {ctx.computeOnClient(mc -> SameTick.start(act, 1, p -> p instanceof ServerboundMovePlayerPacket, 13, 13))};
            for (int t = 0; t < 10 && st[0].done() == 0; t++) {
                ctx.waitTicks(1);
            }
            ctx.runOnClient(mc -> st[0].close());
            report = st[0].report();
        } else {
            ctx.runOnClient(mc -> {
                var menu = mc.player.containerMenu;
                mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 2, 0, ContainerInput.valueOf(input), mc.player);
            });
        }
        int waited = 0;
        while (waited < 40 && hx.events(since, "menu.click").isEmpty()) {
            ctx.waitTicks(1);
            waited++;
        }
        ctx.waitTicks(4);
        Wire w = Wire.read();
        List<JsonObject> clicks = hx.events(since, "menu.click");
        int moving = movingClicks(hx.events(since, "container.click"));
        stop(ctx);
        boolean ok = opened && clicks.size() == 1 && waited <= CLICK_TICKS && moving == 0 && w.uses == 0 && w.closes == 0;
        rows.end(label, ok, String.format(Locale.ROOT, "opened %s, %d click(s) at the server (%s) %d tick(s) after his press "
                        + "(%d while it had him moving); wire: %s%s", opened, clicks.size(),
                clicks.isEmpty() ? "-" : clicks.get(0).get("input").getAsString(), waited, moving, w,
                report.isEmpty() ? "" : "; " + report), null);
    }

    /** His Escape while he sprints: exactly his one close goes, after its keyless tick, and nothing re-opens it. */
    private static void escapeRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        rows.begin();
        boolean opened = sprintOpen(ctx, server);
        walk(ctx, 3);
        wireStart();
        closeScreen(ctx);
        int reshown = 0;
        for (int t = 0; t < 12; t++) {
            ctx.waitTicks(1);
            reshown += ctx.computeOnClient(mc -> McCompat.screen(mc) != null) ? 1 : 0;
        }
        Wire w = Wire.read();
        boolean shut = hx.call("menu.current").getAsJsonObject().get("containerId").getAsInt() == 0;
        stop(ctx);
        rows.end("Escape while sprinting", opened && shut && reshown == 0 && w.closes == 1 && w.uses == 0, String.format(
                Locale.ROOT, "opened %s, server closed %s, screen back %d tick(s); wire %s [%s]", opened, shut, reshown, w,
                w.order), null);
    }

    /**
     * Sprinting in his own inventory, he clicks his star: main opens the SkyBlock Menu at once (12-12 13:06:04 in his log), and
     * the close of container 0 the mod adds after inventory clicks then shut it on the server.
     */
    private static void starRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        rows.begin();
        hx.call("menu.onInvClick", "id", "SKYBLOCK_MENU", "menu", JsonParser.parseString(SBM).getAsJsonObject());
        runUp(ctx, server);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player)));
        ctx.waitTicks(3);
        wireStart();
        ctx.runOnClient(mc -> mc.gameMode.handleContainerInput(0, 36 + STAR_SLOT, 0, ContainerInput.PICKUP, mc.player));
        int t = 0;
        while (t < 20 && !titleUp(ctx)) {
            ctx.waitTicks(1);
            t++;
        }
        ctx.waitTicks(3);
        boolean up = titleUp(ctx);
        int serverId = hx.call("menu.current").getAsJsonObject().get("containerId").getAsInt();
        Wire w = Wire.read();
        stop(ctx);
        hx.call("menu.onInvClick", "id", "SKYBLOCK_MENU", "menu", null);
        rows.end("star click in his inventory while sprinting", up && serverId != 0 && w.closes == 0 && w.clicks == 1,
                String.format(Locale.ROOT, "menu up after %d tick(s): %s, server container %d; wire %s [%s]", t, up, serverId, w,
                        w.order), null);
    }

    private static boolean titleUp(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s
                && s.getMenu().containerId != 0 && "SkyBlock Menu".equals(s.getTitle().getString()));
    }

    // ========================================================================================================== helpers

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

    /** Sprinting, he right-clicks the star; true once the SkyBlock Menu shows. */
    private static boolean sprintOpen(ClientGameTestContext ctx, TestServer server) {
        runUp(ctx, server);
        ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
        for (int i = 0; i < 30; i++) {
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s
                    && s.getMenu().containerId != 0 && "SkyBlock Menu".equals(s.getTitle().getString()))) {
                return true;
            }
        }
        return false;
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        keys(ctx, Set.of());
        closeScreen(ctx);
        ctx.waitTicks(15);
    }

    private static void walk(ClientGameTestContext ctx, int ticks) {
        ctx.waitTicks(ticks);
    }

    private static void wireStart() {
        WireCapture.describe = o -> o.getClass().getSimpleName();
        WireCapture.start();
    }

    /** The encoded wire since {@link #wireStart}. */
    static final class Wire {
        int uses;
        int clicks;
        int closes;
        final StringBuilder order = new StringBuilder();

        static Wire read() {
            List<WireCapture.Sent> sent = WireCapture.snapshot();
            WireCapture.stop();
            Wire w = new Wire();
            for (WireCapture.Sent s : sent) {
                String c = s.className();
                if (!c.contains("Move") && !c.contains("TickEnd") && w.order.length() < 400) {
                    w.order.append(c.substring(c.lastIndexOf('.') + 1).replace("Serverbound", "").replace("Packet", "")).append(' ');
                }
                if (c.contains("ServerboundUseItemPacket")) {
                    w.uses++;
                } else if (c.contains("ServerboundContainerClickPacket")) {
                    w.clicks++;
                } else if (c.contains("ServerboundContainerClosePacket")) {
                    w.closes++;
                }
            }
            return w;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d use_item, %d click(s), %d close(s)", uses, clicks, closes);
        }
    }
}
