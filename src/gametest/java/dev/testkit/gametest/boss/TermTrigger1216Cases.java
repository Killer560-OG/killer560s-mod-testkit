package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.HxKit;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.world.phys.Vec3;

/**
 * Terminal Triggerbot (audit-boss2-1216 #4, mod ab2-puzzlegate-1216). The stand under his crosshair in P3 on GrimAC:
 * <ul>
 *   <li>1216-same-termtrigger-use / -swap: his right click or hotbar swap in the bot's ticks (SameTick): the use may share
 *       the tick, the swap must go apart (the bot waits for it), GrimAC silent. A left click on the stand never reaches
 *       the wire there, so it has no case.</li>
 *   <li>1216-termtrigger-retry: the first click opens no window (from below the stand's line); once it can open, the bot
 *       clicks again and the window comes. It marked a stand done on the click itself, so a dropped click never retried.</li>
 * </ul>
 */
final class TermTrigger1216Cases {
    private static final String TT_CFG = "terminaltrigger.TerminalTriggerbotConfig";

    private TermTrigger1216Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.SWAP}) {
            s.test("1216-same-termtrigger-" + a.name().toLowerCase(java.util.Locale.ROOT), c -> same(c, a));
        }
        s.test("1216-termtrigger-retry", TermTrigger1216Cases::retry);
    }

    /** The stand built and spawned, P3 on, him facing it; returns the stand's entity id. */
    private static int stand(Session c) {
        int x = TerminalAuraCases.X;
        int z = TerminalAuraCases.Z;
        int g = TerminalAuraCases.G;
        c.hx().call("boss.term.build", "x", x, "z", z, "groundY", g);
        TerminalAuraCases.tp(c, x - 1.5, g + 3, z + 0.5, 90f);
        c.ctx().waitTicks(20);
        int standId = c.hx().call("boss.term.spawn").getAsJsonObject().get("standId").getAsInt();
        c.hx().call("boss.term.config", "line", true);
        c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
        BossTriggerDelayCases.p3(c);
        return standId;
    }

    private static void look(Session c, int standId) {
        c.onClient(mc -> {
            Vec3 at = mc.level.getEntity(standId).position().add(0, 1.0, 0);
            mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, at);
            return null;
        });
    }

    private static void same(Session c, SameTick.Act act) throws Exception {
        SameTick st = null;
        try (HxKit.Settings off = BossTriggerDelayCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(TerminalAuraCases.CONFIG, "Enabled", false)
                     .with(TT_CFG, "Enabled", false).with(TT_CFG, "DelayMs", 0)) {
            SameTickCases.sticks(c);
            int standId = stand(c);
            look(c, standId);
            c.ctx().waitTicks(3);
            int before = c.events("term.interact").size();
            st = SameTickCases.start(c, act, p -> p instanceof ServerboundInteractPacket);
            c.onClient(mc -> {
                Mod.set(TT_CFG, "setEnabled", true);
                return null;
            });
            c.waitUntil("the bot's click reaching the server", mc -> c.events("term.interact").size() > before, 100);
            c.ctx().waitTicks(5);
            c.onClient(mc -> {
                Mod.set(TT_CFG, "setEnabled", false);
                return null;
            });
            // His hotbar key: the click waits for a tick without it (a swap after the interact is PacketOrderE).
            if (act == SameTick.Act.SWAP) SameTick.judge(c, st, "terminal triggerbot", SameTick.Expect.APART);
            else SameTickCases.judge(c, st, "terminal triggerbot");
            st = null;
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            TerminalAuraCases.closeScreen(c);
            c.hx().call("boss.term.clear");
            c.server().command("clear @a stick");
            GrimTickCases.home(c);
        }
    }

    private static void retry(Session c) throws Exception {
        try (HxKit.Settings off = BossTriggerDelayCases.gateOff(c);
             HxKit.Settings on = new HxKit.Settings(c).with(TerminalAuraCases.CONFIG, "Enabled", false)
                     .with(TT_CFG, "Enabled", false).with(TT_CFG, "DelayMs", 0)) {
            int standId = stand(c);
            c.hx().call("boss.term.config", "minDy", 50.0); // "You can't open a terminal from below it!": no window
            look(c, standId);
            c.ctx().waitTicks(3);
            int before = c.events("term.interact").size();
            c.onClient(mc -> {
                Mod.set(TT_CFG, "setEnabled", true);
                return null;
            });
            c.waitUntil("the bot's first click", mc -> c.events("term.interact").size() > before, 100);
            c.ctx().waitTicks(10);
            boolean early = c.onClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu);
            c.check(!early, "a window opened from below the line (nothing tested)");
            c.hx().call("boss.term.config", "minDy", 0.0);
            int first = c.events("term.interact").size();
            boolean opened = false;
            for (int i = 0; i < 80 && !opened; i++) {
                c.ctx().waitTick();
                opened = c.onClient(mc -> mc.player.containerMenu != mc.player.inventoryMenu);
            }
            int clicks = c.events("term.interact").size() - before;
            c.note("terminal triggerbot retry: " + clicks + " click(s), window " + opened + " (first refused at " + (first - before) + ")");
            c.check(clicks >= 2, "the bot never clicked the stand again after its click opened no window");
            c.check(opened, "no terminal window after the retry");
            c.onClient(mc -> {
                Mod.set(TT_CFG, "setEnabled", false);
                return null;
            });
        } finally {
            c.hx().call("boss.term.config", "minDy", 0.0);
            TerminalAuraCases.closeScreen(c);
            c.hx().call("boss.term.clear");
            GrimTickCases.home(c);
        }
    }
}
