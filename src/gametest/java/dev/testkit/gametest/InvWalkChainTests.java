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
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.ContainerInput;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.testkit.gametest.InvWalkCampaignTests.*;

/**
 * 1210-iw-chain-* (mod invwalk-reopen-1210, killer560: Inventory Walk on Hypixel main): Menu Chain. The server plays main's
 * measured close (Hx menu.mainClose: a menu that takes in a moving position at 8+ server ticks old is closed; with
 * inputClose, 2 ticks after an input change), a SKYBLOCK_MENU star opens "SkyBlock Menu" on use whatever is open, and its
 * slot 19 opens "Your Skills", whose Go Back arrow (48) opens it again. Every row asserts the chain ACTED (its use_items or
 * hop clicks counted) and that GrimAC stayed clean; run on default and experimental checks. The wire is read at the
 * encoder: no player_input or sprint command while the menu is up, and every container click and close is placed where
 * GrimAC exempts it (the last of pong / movement / tick_end before it is a pong).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class InvWalkChainTests implements FabricClientGameTest {

    static final String MC = "invwalk.MenuChain";
    static final String STAR = "minecraft:nether_star[custom_data={id:\"SKYBLOCK_MENU\"}]";
    static final String SBM = "{\"title\":\"SkyBlock Menu\",\"rows\":6,\"fill\":true,\"slots\":{\"13\":\"minecraft:diamond\","
            + "\"19\":{\"item\":\"minecraft:diamond_sword\",\"name\":\"§aYour Skills\"}},\"on\":{\"19\":{\"opens\":\"hxskills\"}}}";
    static final String SKILLS = "{\"title\":\"Your Skills\",\"rows\":6,\"fill\":true,\"slots\":{\"48\":{\"item\":\"minecraft:arrow\","
            + "\"name\":\"§aGo Back\"}},\"on\":{\"48\":{\"opens\":\"hxsbmenu\"}}}";
    static final int X = -12200;
    static final int Z = -9000;
    static final int WALK = 60;
    /** Not hotbar 9: SameTick CLICK clicks that (empty) slot. */
    static final int STAR_SLOT = 4;

    interface Body {
        void run(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        kase(ctx, "1210-iw-chain-control", InvWalkChainTests::control);
        kase(ctx, "1210-iw-chain-use", InvWalkChainTests::use);
        kase(ctx, "1210-iw-chain-same", InvWalkChainTests::same);
        kase(ctx, "1210-iw-chain-cursor", InvWalkChainTests::cursor);
        kase(ctx, "1210-iw-chain-r2", InvWalkChainTests::r2);
    }

    private static void kase(ClientGameTestContext ctx, String nm, Body body) {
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
                    Mod.set(IW_CFG, "setMenuChain", true);
                });
                hx.call("menu.onUse", "id", "SKYBLOCK_MENU", "menu", JsonParser.parseString(SBM).getAsJsonObject());
                hx.call("menu.onCommand", "name", "hxsbmenu", "menu", JsonParser.parseString(SBM).getAsJsonObject());
                hx.call("menu.onCommand", "name", "hxskills", "menu", JsonParser.parseString(SKILLS).getAsJsonObject());
                hx.call("menu.mainClose", "on", true, "age", 8);
                hx.give(STAR_SLOT, STAR);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(STAR_SLOT));
                ctx.waitTicks(5);
                body.run(ctx, server, hx, rows);
            } finally {
                WireCapture.stop();
                WireCapture.describe = null;
                ctx.runOnClient(mc -> {
                    Mod.set(IW_CFG, "setMenuWalk", false);
                    Mod.set(IW_CFG, "setMenuChain", false);
                });
                try (Hx hx = Hx.connect()) {
                    hx.call("menu.mainClose", "on", false);
                    hx.call("menu.onUse", "id", "SKYBLOCK_MENU", "menu", null);
                }
                tearDown(ctx, gate);
            }
            rows.finish(nm);
        });
    }

    // ============================================================================================================ cases

    /** Chain off: the walk is closed by main's rule (the emulation acts). */
    private static void control(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        chain(ctx, false);
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        int down = walk(ctx, 40, "SkyBlock Menu");
        int closes = hx.events(since, "menu.mainclose").size();
        stop(ctx);
        rows.end("control: chain off", opened && down > 0 && closes >= 1, String.format(Locale.ROOT,
                "opened %s, screen down %d of 40 tick(s), %d server close(s)", opened, down, closes), null);
    }

    /** A star chain at 0 / 100 / 200 ms keeps the menu up at full sprint; at 300 ms it does not start. */
    private static void use(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        chain(ctx, false);
        rows.begin();
        double base = sprintOnly(ctx, server, hx);
        rows.end("baseline sprint, no menu", base > WALK * 0.2, String.format(Locale.ROOT, "%.2f block(s) in %d tick(s)", base,
                WALK), null);
        chain(ctx, true);
        for (int lat : new int[]{0, 100, 200}) {
            latency(ctx, lat);
            useRow(ctx, server, hx, rows, "L" + lat + " star chain", base, null);
        }
        latency(ctx, 300);
        rows.begin();
        long since = hx.head();
        long u0 = num(ctx, "uses");
        boolean opened = sprintOpen(ctx, server);
        int down = walk(ctx, 40, "SkyBlock Menu");
        long uses = num(ctx, "uses") - u0;
        int closes = hx.events(since, "menu.mainclose").size();
        stop(ctx);
        latency(ctx, 0);
        rows.end("L300 refuses", opened && uses == 0 && closes >= 1 && down > 0, String.format(Locale.ROOT,
                "opened %s, %d use(s), %d server close(s), screen down %d tick(s)", opened, uses, closes, down), null);
    }

    /** His own acts while the chain runs: clicks, a number-key swap click, a teleport, his own star use, a hotbar swap,
     *  Escape, and a second chain right after. */
    private static void same(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        hx.call("give", "slot", 0, "stack", "minecraft:dirt", "count", 16);
        for (SameTick.Act act : List.of(SameTick.Act.TP, SameTick.Act.USE)) {
            useRow(ctx, server, hx, rows, "same tick " + act, 0, act);
        }
        // His click (on a menu slot, on the screen, a number-key swap onto his inventory) in the tick of a chain use: Menu Walk
        // holds it for its still tick while the chain keeps the menu, then it lands in the copy shown by then and the chain
        // ends; it must reach the server with nothing flagged.
        for (SameTick.Act act : List.of(SameTick.Act.CLICK, SameTick.Act.SCREEN_CLICK)) {
            clickRow(ctx, server, hx, rows, "same tick " + act, act, null);
        }
        clickRow(ctx, server, hx, rows, "number-key swap click", null, "SWAP");

        // A hotbar swap off the star (an automation; a person cannot with a menu up): the chain stops, nothing flags.
        rows.begin();
        boolean opened = sprintOpen(ctx, server);
        SameTick[] s = {ctx.computeOnClient(mc -> SameTick.start(SameTick.Act.SWAP, 9, InvWalkChainTests::isUse, STAR_SLOT, STAR_SLOT - 1))};
        walk(ctx, 30, "SkyBlock Menu");
        ctx.runOnClient(mc -> s[0].close());
        boolean running = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(MC, "running"));
        stop(ctx);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(STAR_SLOT));
        ctx.waitTicks(5);
        rows.end("hotbar swap off the star", opened && s[0].done() > 0 && !running, String.format(Locale.ROOT,
                "opened %s, chain still running %s; %s", opened, running, s[0].report()), null);

        // Escape mid-chain (the close goes with the next open, or at once with none on its way; Still Hold keeps it while he
        // moves), the menu never comes back on screen, then a second chain at once.
        rows.begin();
        long since = hx.head();
        opened = sprintOpen(ctx, server);
        walk(ctx, 12, "SkyBlock Menu");
        long c0 = num(ctx, "closesSent");
        wireStart();
        closeScreen(ctx);
        int reshown = 0;
        for (int t = 0; t < 12; t++) {
            ctx.waitTicks(1);
            reshown += ctx.computeOnClient(mc -> McCompat.screen(mc) != null) ? 1 : 0;
        }
        Wire we = Wire.read();
        boolean shut = serverClosed(hx);
        long closesSent = num(ctx, "closesSent") - c0;
        boolean clientClosed = ctx.computeOnClient(mc -> McCompat.screen(mc) == null);
        rows.end("Escape mid-chain", opened && shut && clientClosed && closesSent == 1 && reshown == 0 && we.closes <= 1
                        && we.inputs <= 1 && we.sprints == 0, String.format(Locale.ROOT, "opened %s, client closed %s, server closed %s, "
                        + "%d close(s) by the chain, screen back %d tick(s); wire %s [%s]", opened, clientClosed, shut, closesSent,
                reshown, we, we.order), null);
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        useRow(ctx, server, hx, rows, "second chain right after", 0, null);
    }

    /** An item on the cursor: no re-open, nothing dropped, and the chain lets the menu go. */
    private static void cursor(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        hx.call("give", "slot", 0, "stack", "minecraft:dirt", "count", 16);
        rows.begin();
        boolean opened = sprintOpen(ctx, server);
        walk(ctx, 3, "SkyBlock Menu");
        // His pick-up of the dirt (player slot 0 = the menu's slot size-9).
        ctx.runOnClient(mc -> {
            var menu = mc.player.containerMenu;
            mc.gameMode.handleContainerInput(menu.containerId, menu.slots.size() - 9, 0, ContainerInput.PICKUP, mc.player);
        });
        walk(ctx, 25, "SkyBlock Menu");
        long u0 = num(ctx, "uses");
        boolean running = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(MC, "running"));
        walk(ctx, 10, "SkyBlock Menu");
        long later = num(ctx, "uses") - u0;
        stop(ctx);
        ctx.waitTicks(20);
        int dirt = dirt(hx);
        rows.end("cursor stops the chain", opened && !running && later == 0 && dirt == 16, String.format(Locale.ROOT,
                "opened %s, chain running with the item up %s, %d use(s) after, dirt at the server %d of 16", opened, running,
                later, dirt), null);
    }

    /** Main's input-change close on top: a key pressed inside the chain sends nothing, nothing flags, no fight. */
    private static void r2(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows) {
        hx.call("menu.mainClose", "on", true, "age", 8, "inputClose", true);
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        walk(ctx, 15, "SkyBlock Menu");
        wireStart();
        keys(ctx, Set.of("key.forward", "key.sprint", "key.left"));
        ctx.getInput().holdKey(o -> o.keyLeft);
        int down = walk(ctx, 25, "SkyBlock Menu");
        ctx.getInput().releaseKey(o -> o.keyLeft);
        Wire w = Wire.read();
        List<JsonObject> closes = hx.events(since, "menu.mainclose");
        long u0 = num(ctx, "uses");
        ctx.waitTicks(10);
        long after = num(ctx, "uses") - u0;
        stop(ctx);
        rows.end("key pressed inside", opened && w.inputs == 0 && (closes.isEmpty() ? down == 0 : after == 0),
                String.format(Locale.ROOT, "opened %s, %d server close(s), screen down %d, %d use(s) after; wire %s", opened,
                        closes.size(), down, after, w), null);
    }

    // ========================================================================================================== helpers

    /** Sprints into the menu, walks {@link #WALK} ticks with {@code act} put in (null: none), and judges the chain. */
    private static void useRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows, String label, double base,
                               SameTick.Act act) {
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        long u0 = num(ctx, "uses");
        long r0 = num(ctx, "reopens");
        hx.call("menu.mainClose.stats", "reset", true);
        double[] s0 = spos(state(hx));
        wireStart();
        SameTick[] st = {act == null ? null : ctx.computeOnClient(mc -> SameTick.start(act, 6, InvWalkChainTests::isUse, STAR_SLOT, STAR_SLOT))};
        int down = 0;
        for (int t = 0; t < WALK; t++) {
            if (act == SameTick.Act.TP && t % 9 == 4) {
                // At him, not at the console (a bare "~" is the world origin there).
                server.command("execute as " + name(ctx) + " at @s run tp @s ~ ~ ~0.3");
            }
            ctx.waitTicks(1);
            down += titleUp(ctx, "SkyBlock Menu") ? 0 : 1;
        }
        if (st[0] != null) {
            ctx.runOnClient(mc -> st[0].close());
        }
        Wire w = Wire.read();
        long uses = num(ctx, "uses") - u0;
        long reopens = num(ctx, "reopens") - r0;
        double moved = flat(s0, spos(state(hx)));
        JsonObject ms = hx.call("menu.mainClose.stats").getAsJsonObject();
        int closes = hx.events(since, "menu.mainclose").size();
        List<JsonObject> clicks = hx.events(since, "menu.click");
        stop(ctx);
        boolean shut = serverClosed(hx);
        boolean ok = opened && down == 0 && closes == 0 && uses >= WALK / 8 && reopens >= WALK / 8
                && ms.get("movingMaxAge").getAsInt() < 8 && w.clean() && (base <= 0 || moved >= base * 0.95) && shut;
        String extra = "";
        if (st[0] != null) {
            int his = st[0].done();
            boolean clicked = act == SameTick.Act.CLICK || act == SameTick.Act.SCREEN_CLICK;
            ok &= his > 0 && (!clicked || clicks.size() == his && w.clicks == his);
            extra = String.format(Locale.ROOT, "; his %s x%d, %d click(s) at the server; %s", act, his, clicks.size(), st[0].report());
        }
        rows.end(label, ok, String.format(Locale.ROOT, "opened %s, screen down %d of %d, %d use(s), %d fresh open(s), %d server "
                        + "close(s), oldest moving menu %d tick(s), walked %.2f%s, closed both sides %s; wire %s%s", opened, down, WALK,
                uses, reopens, closes, ms.get("movingMaxAge").getAsInt(), moved, base > 0 ? String.format(Locale.ROOT,
                        " (no-menu %.2f)", base) : "", shut, w, extra), null);
    }

    /** One click of his while the chain runs ({@code act} in a chain use's tick, else a number-key {@code input} click). */
    private static void clickRow(ClientGameTestContext ctx, TestServer server, Hx hx, Rows rows, String label, SameTick.Act act,
                                 String input) {
        rows.begin();
        long since = hx.head();
        boolean opened = sprintOpen(ctx, server);
        long u0 = num(ctx, "uses");
        walk(ctx, 8, "SkyBlock Menu");
        long before = num(ctx, "uses") - u0;
        String report = "";
        if (act != null) {
            SameTick[] st = {ctx.computeOnClient(mc -> SameTick.start(act, 1, InvWalkChainTests::isUse, STAR_SLOT, STAR_SLOT))};
            for (int t = 0; t < 20 && st[0].done() == 0; t++) {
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
        boolean up = titleUp(ctx, "SkyBlock Menu");
        walk(ctx, 4, "SkyBlock Menu");
        boolean running = ctx.computeOnClient(mc -> (Boolean) Mod.staticCall(MC, "running"));
        ctx.waitTicks(6);
        List<JsonObject> clicks = hx.events(since, "menu.click");
        int closes = hx.events(since, "menu.mainclose").size();
        stop(ctx);
        rows.end(label, opened && before >= 1 && !running && clicks.size() == 1 && up && closes == 0, String.format(Locale.ROOT,
                "opened %s, %d chain use(s) before, chain still running %s, %d click(s) at the server (%s) after %d tick(s), "
                        + "menu up then %s, %d server close(s)%s", opened, before, running, clicks.size(),
                clicks.isEmpty() ? "-" : clicks.get(0).get("input").getAsString(), waited, up, closes,
                report.isEmpty() ? "" : "; " + report), null);
    }

    /** The no-menu sprint over {@link #WALK} ticks, from the same run-up. */
    private static double sprintOnly(ClientGameTestContext ctx, TestServer server, Hx hx) {
        runUp(ctx, server);
        ctx.waitTicks(3);
        double[] s0 = spos(state(hx));
        ctx.waitTicks(WALK);
        double d = flat(s0, spos(state(hx)));
        stop(ctx);
        return d;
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

    /** Sprinting, he right-clicks the star; true once the SkyBlock Menu shows. */
    private static boolean sprintOpen(ClientGameTestContext ctx, TestServer server) {
        runUp(ctx, server);
        ctx.runOnClient(mc -> mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND));
        return awaitTitle(ctx, "SkyBlock Menu", 30);
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.getInput().releaseKey(o -> o.keyUp);
        ctx.getInput().releaseKey(o -> o.keySprint);
        keys(ctx, Set.of());
        closeScreen(ctx);
        ctx.waitTicks(15);
    }

    private static int walk(ClientGameTestContext ctx, int ticks, String title) {
        int down = 0;
        for (int t = 0; t < ticks; t++) {
            ctx.waitTicks(1);
            down += titleUp(ctx, title) ? 0 : 1;
        }
        return down;
    }

    private static boolean awaitTitle(ClientGameTestContext ctx, String title, int ticks) {
        for (int i = 0; i < ticks; i++) {
            ctx.waitTicks(1);
            if (titleUp(ctx, title)) {
                return true;
            }
        }
        return false;
    }

    private static boolean titleUp(ClientGameTestContext ctx, String title) {
        return ctx.computeOnClient(mc -> McCompat.screen(mc) instanceof AbstractContainerScreen<?> s && s.getMenu().containerId != 0
                && title.equals(s.getTitle().getString()));
    }

    private static boolean serverClosed(Hx hx) {
        return hx.call("menu.current").getAsJsonObject().get("containerId").getAsInt() == 0;
    }

    private static int dirt(Hx hx) {
        int n = 0;
        for (String s : serverSlots(state(hx))) {
            if (s.contains("dirt")) {
                n += Integer.parseInt(s.substring(s.lastIndexOf('*') + 1));
            }
        }
        return n;
    }

    private static void chain(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> Mod.set(IW_CFG, "setMenuChain", on));
    }

    private static long num(ClientGameTestContext ctx, String getter) {
        return ctx.computeOnClient(mc -> ((Number) Mod.staticCall(MC, getter)).longValue());
    }

    static boolean isUse(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundContainerClickPacket;
    }

    private static void wireStart() {
        WireCapture.describe = o -> o.getClass().getSimpleName();
        WireCapture.start();
    }

    /** The encoded wire since {@link #wireStart}: counts, and click/close placement against GrimAC's open exemption. */
    static final class Wire {
        int uses;
        int clicks;
        int closes;
        int inputs;
        int sprints;
        int misplaced;
        int moves;
        /** The packets other than movement, in order (for a row that fails). */
        final StringBuilder order = new StringBuilder();

        static Wire read() {
            List<WireCapture.Sent> sent = WireCapture.snapshot();
            WireCapture.stop();
            Wire w = new Wire();
            String last = "";
            for (WireCapture.Sent s : sent) {
                String c = s.className();
                if (!c.contains("Move") && !c.contains("TickEnd") && w.order.length() < 400) {
                    w.order.append(c.substring(c.lastIndexOf('.') + 1).replace("Serverbound", "").replace("Packet", "")).append(' ');
                }
                if (c.contains("ServerboundPongPacket")) {
                    last = "pong";
                } else if (c.contains("ServerboundMovePlayerPacket") || c.contains("ServerboundClientTickEndPacket")) {
                    last = "tick";
                    w.moves += c.contains("Move") ? 1 : 0;
                } else if (c.contains("ServerboundUseItemPacket")) {
                    w.uses++;
                } else if (c.contains("ServerboundContainerClickPacket") || c.contains("ServerboundContainerClosePacket")) {
                    if (c.contains("Click")) {
                        w.clicks++;
                    } else {
                        w.closes++;
                    }
                    w.misplaced += "pong".equals(last) ? 0 : 1;
                } else if (c.contains("ServerboundPlayerInputPacket")) {
                    w.inputs++;
                } else if (c.contains("ServerboundPlayerCommandPacket")) {
                    w.sprints++;
                }
            }
            return w;
        }

        /** No input or sprint change went out, and every click and close sat in an open's exempt window. */
        boolean clean() {
            return inputs == 0 && sprints == 0 && misplaced == 0;
        }

        @Override
        public String toString() {
            return String.format(Locale.ROOT, "%d use_item, %d click(s), %d close(s), %d misplaced, %d input, %d sprint cmd, %d move(s)",
                    uses, clicks, closes, misplaced, inputs, sprints, moves);
        }
    }
}
