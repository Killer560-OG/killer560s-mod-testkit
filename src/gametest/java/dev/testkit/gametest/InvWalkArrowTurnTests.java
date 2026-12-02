package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import dev.testkit.gametest.hx.Hx;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import java.util.List;
import java.util.Locale;
import java.util.Set;

import static dev.testkit.gametest.InvWalkCampaignTests.*;
import static dev.testkit.gametest.InvWalkCarryTests.look;

/**
 * 1201-iw-arrowturn (mod invwalk-main-1201, killer560 2026-12-01: "Nor is there a way to turn when I'm actually in that
 * menu. There should be a way for me to turn."): Inventory Walk's Arrow Keys Turn. With a menu open the arrow keys turn him
 * at Arrow Turn Speed, in whole mouse counts at his sensitivity through vanilla's {@code player.turn}. Rows: held arrows
 * turn the client AND the server look while the cursor stays put; the turn is on the mouse's grid (a whole number of counts);
 * the switch off turns nothing; pitch stays inside -90..90 and yaw is not wrapped; turning while walking in a chest. SAME-TICK
 * GRIM rows (wire split by {@link SameTick}; the feature's packet is a movement packet that carries a turn): a container click,
 * a hotbar swap, a click made while walking (held by Stop To Click until his still tick, which still turns), and Escape in the
 * tick of a turn followed by his right click. A use cannot share a tick with the turn: vanilla sends no use while a menu is
 * open, and with no menu the arrows turn nothing. Every row must be GrimAC-clean; run on default and experimental checks.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class InvWalkArrowTurnTests implements FabricClientGameTest {

    static final int KEY_RIGHT = 262;
    static final int KEY_LEFT = 263;
    static final int KEY_DOWN = 264;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String nm = "1201-iw-arrowturn";
        if (!Mod.isCheat()) {
            Scenario.skipped(nm, "legit jar");
            return;
        }
        int x = -10700;
        int z = -9000;
        Scenario.run(ctx, nm, (server, scenario) -> arena(server, x, z), (server, scenario) -> {
            boolean gate = gateOff(ctx);
            Rows rows = new Rows(ctx, server, scenario);
            int right = dev.testkit.compat.McKeys.nat(KEY_RIGHT);
            int left = dev.testkit.compat.McKeys.nat(KEY_LEFT);
            int down = dev.testkit.compat.McKeys.nat(KEY_DOWN);
            try (Hx hx = Hx.connect()) {
                iwOn(ctx, true, 0);
                ctx.runOnClient(mc -> {
                    Mod.set(IW_CFG, "setArrowTurn", true);
                    Mod.set(IW_CFG, "setArrowTurnSpeed", 180);
                });
                tp(server, ctx, x + 0.5, SURFACE_Y, z + 0.5, -90f);
                give(server, ctx);
                openInventory(ctx);
                ctx.waitTicks(3);

                // Held arrows turn him (client and server), the cursor stays, no click goes, the turn is whole mouse counts.
                rows.begin();
                long since = hx.head();
                double[] cur0 = ctx.computeOnClient(mc -> new double[]{mc.mouseHandler.xpos(), mc.mouseHandler.ypos()});
                float[] l0 = look(ctx);
                long t0 = turns(ctx);
                ctx.getInput().holdKey(right);
                ctx.getInput().holdKey(down);
                ctx.waitTicks(10);
                ctx.getInput().releaseKey(right);
                ctx.getInput().releaseKey(down);
                ctx.waitTicks(4);
                float[] l1 = look(ctx);
                JsonObject st = state(hx);
                double[] cur1 = ctx.computeOnClient(mc -> new double[]{mc.mouseHandler.xpos(), mc.mouseHandler.ypos()});
                double sens = ctx.computeOnClient(mc -> mc.options.sensitivity().get());
                double count = Math.pow(sens * 0.6 + 0.2, 3) * 8.0 * 0.15;
                float dyaw = l1[0] - l0[0];
                float dpitch = l1[1] - l0[1];
                double cy = dyaw / count;
                double cp = dpitch / count;
                boolean grid = Math.abs(cy - Math.rint(cy)) < 0.05 && Math.abs(cp - Math.rint(cp)) < 0.05;
                float syaw = st.get("yaw").getAsFloat();
                float spitch = st.get("pitch").getAsFloat();
                int clicks = hx.events(since, "container.click").size();
                boolean still = cur0[0] == cur1[0] && cur0[1] == cur1[1];
                long t1 = turns(ctx);
                rows.end("arrows held: turn, cursor still", dyaw > 10 && dpitch > 3 && Math.abs(syaw - l1[0]) < 0.5
                                && Math.abs(spitch - l1[1]) < 0.5 && still && clicks == 0 && t1 > t0 && grid,
                        String.format(Locale.ROOT, "client yaw %+.2f pitch %+.2f (%.2f / %.2f mouse counts), server %.2f %.2f "
                                        + "(client %.2f %.2f), cursor %s, %d click(s), %d turning frame(s)", dyaw, dpitch, cy, cp,
                                syaw, spitch, l1[0], l1[1], still ? "still" : "MOVED", clicks, t1 - t0), null);

                // Switch off: the arrows turn nothing.
                rows.begin();
                ctx.runOnClient(mc -> Mod.set(IW_CFG, "setArrowTurn", false));
                float[] o0 = look(ctx);
                ctx.getInput().holdKey(left);
                ctx.waitTicks(6);
                ctx.getInput().releaseKey(left);
                float[] o1 = look(ctx);
                ctx.runOnClient(mc -> Mod.set(IW_CFG, "setArrowTurn", true));
                rows.end("switch off: arrows turn nothing", o0[0] == o1[0] && o0[1] == o1[1],
                        String.format(Locale.ROOT, "yaw %+.2f pitch %+.2f", o1[0] - o0[0], o1[1] - o0[1]), null);

                // Pitch stays inside -90..90 at the top speed; yaw is never wrapped.
                rows.begin();
                ctx.runOnClient(mc -> Mod.set(IW_CFG, "setArrowTurnSpeed", 720));
                ctx.getInput().holdKey(down);
                ctx.getInput().holdKey(right);
                ctx.waitTicks(20);
                ctx.getInput().releaseKey(down);
                ctx.getInput().releaseKey(right);
                ctx.waitTicks(4);
                float[] p2 = look(ctx);
                float sp2 = state(hx).get("pitch").getAsFloat();
                ctx.runOnClient(mc -> Mod.set(IW_CFG, "setArrowTurnSpeed", 180));
                rows.end("720 deg/s: pitch held to 90, yaw unwrapped", p2[1] <= 90f && p2[1] >= 89f && sp2 <= 90f
                                && p2[0] - l1[0] > 200,
                        String.format(Locale.ROOT, "client yaw %.2f pitch %.2f, server pitch %.2f", p2[0], p2[1], sp2), null);
                ctx.runOnClient(mc -> mc.player.setXRot(10f));
                ctx.waitTicks(3);

                // SAME TICK: his hotbar swap in the ticks the arrows turn him.
                sameTick(rows, ctx, hx, left, SameTick.Act.SWAP, "turn + his hotbar swap", null);

                // Turning while walking, a click halfway (Stop To Click holds it to his still tick, which still turns).
                rows.begin();
                since = hx.head();
                double[] w0 = spos(state(hx));
                float y0 = look(ctx)[0];
                ctx.getInput().holdKey(right);
                keys(ctx, Set.of("key.forward"));
                ctx.waitTicks(8);
                click(ctx, List.of(Click.shift(36)));
                ctx.waitTicks(8);
                for (int i = 0; i < 40 && ctx.computeOnClient(mc -> ((Number) Mod.staticCall(IW, "heldNow")).intValue()) > 0; i++) {
                    ctx.waitTicks(1);
                }
                ctx.waitTicks(6);
                keys(ctx, Set.of());
                ctx.getInput().releaseKey(right);
                ctx.waitTicks(4);
                double walked = flat(w0, spos(state(hx)));
                float wy = look(ctx)[0] - y0;
                int c2 = hx.events(since, "container.click").size();
                rows.end("turn while walking, with a click", walked > 2 && c2 == 1 && wy > 10, String.format(Locale.ROOT,
                        "server walked %.2f, yaw %+.2f, %d click(s)", walked, wy, c2), null);

                // Escape in a turning tick, then his right click (stick in hand) from vanilla's keybinds.
                rows.begin();
                server.command("item replace entity " + name(ctx) + " hotbar.8 with minecraft:stick");
                server.sync(5);
                ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(8));
                ctx.waitTicks(3);
                ctx.getInput().holdKey(right);
                ctx.waitTicks(4);
                SameTick[] use = new SameTick[1];
                use[0] = ctx.computeOnClient(mc -> SameTick.start(SameTick.Act.USE_KEY, 1, InvWalkArrowTurnTests::turning, 8, 8));
                use[0].allow(3);
                ctx.runOnClient(mc -> McCompat.screen(mc).onClose());
                ctx.waitTicks(8);
                ctx.getInput().releaseKey(right);
                ctx.runOnClient(mc -> use[0].close());
                boolean closed = ctx.computeOnClient(mc -> McCompat.screen(mc) == null);
                SameTick u = use[0];
                rows.end("turn + Escape, then his use", closed && u.done() > 0 && u.featureWindows() > 0 && u.playerWindows() > 0,
                        "screen closed " + closed + ", " + u.report(), null);

                // A chest (a server menu): turning while walking in it.
                rows.begin();
                server.command(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", x + 3, SURFACE_Y, z));
                server.sync(5);
                tp(server, ctx, x + 0.5, SURFACE_Y, z + 0.5, -90f);
                boolean opened = openBlock(ctx, x + 3, SURFACE_Y, z);
                double[] cw0 = spos(state(hx));
                float c0 = look(ctx)[0];
                keys(ctx, Set.of("key.back"));
                ctx.getInput().holdKey(left);
                ctx.waitTicks(12);
                ctx.getInput().releaseKey(left);
                keys(ctx, Set.of());
                ctx.waitTicks(5);
                float cl = look(ctx)[0] - c0;
                double cw = flat(cw0, spos(state(hx)));
                rows.end("turn while walking in a chest", opened && cl < -10 && cw > 1, String.format(Locale.ROOT,
                        "chest open %s, yaw %+.2f, server walked %.2f", opened, cl, cw), null);
                // SAME TICK: his container click (standing, in the chest) in the ticks the arrows turn him. Not in his own
                // inventory: there Inventory Walk holds a container-0 click for its vanilla-shaped keyless tick on purpose.
                ctx.waitTicks(5);
                sameTick(rows, ctx, hx, right, SameTick.Act.CLICK, "turn + his chest click", null);
                closeScreen(ctx);
                ctx.waitTicks(5);
            } finally {
                for (int k : new int[]{right, left, down}) {
                    ctx.getInput().releaseKey(k);
                }
                ctx.runOnClient(mc -> {
                    Mod.set(IW_CFG, "setArrowTurn", false);
                    Mod.set(IW_CFG, "setArrowTurnSpeed", 180);
                });
                tearDown(ctx, gate);
            }
            rows.finish(nm);
        });
    }

    /** A movement packet that carries a look: what the arrows' turn puts on the wire. */
    static boolean turning(net.minecraft.network.protocol.Packet<?> p) {
        return p instanceof ServerboundMovePlayerPacket m && m.hasRotation();
    }

    static long turns(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) Mod.staticCall(IW, "arrowTurns")).longValue());
    }

    /** His {@code act} put into every other tick while an arrow turns him with his inventory open: one tick must carry both. */
    private static void sameTick(Rows rows, ClientGameTestContext ctx, Hx hx, int key, SameTick.Act act, String label,
                                 String expect) {
        rows.begin();
        ctx.getInput().holdKey(key);
        ctx.waitTicks(2);
        SameTick[] s = new SameTick[1];
        s[0] = ctx.computeOnClient(mc -> SameTick.start(act, 2, InvWalkArrowTurnTests::turning, 0, 1));
        s[0].allow(4);
        ctx.waitTicks(12);
        ctx.getInput().releaseKey(key);
        ctx.runOnClient(mc -> s[0].close());
        ctx.waitTicks(3);
        SameTick st = s[0];
        rows.end(label + ", same tick", st.done() > 0 && st.featureWindows() > 0 && st.both() > 0, st.report(), expect);
    }
}
