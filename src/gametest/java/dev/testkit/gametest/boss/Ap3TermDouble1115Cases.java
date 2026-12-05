package dev.testkit.gametest.boss;

import com.google.gson.JsonObject;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.network.protocol.game.ServerboundInteractPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * 1115-ap3-termdouble (mod ap3termdouble-1115): AP3's Term Aura node sent its terminal click TWICE when the server's
 * window open took more than the node's 2-tick retry gap (S4 sim trace: clicks at tick 31 and 35, opens at 34 and 36,
 * then "Stopped: a screen opened"). Here the Hx terminal opens {@code openDelay} server ticks after the interact; the
 * chain is TERM_AURA then TERMINAL. The server must see exactly ONE interact, the window must open once, AP3 must still
 * be running the chain (TERMINAL active, no stop) and finish on the completion line. The variants run the player's own
 * USE, ATTACK, SWAP and TP in the tick of the node's click (default and experimental Grim, zero lines expected).
 */
final class Ap3TermDouble1115Cases {

    private static final int OPEN_DELAY = 4;

    private Ap3TermDouble1115Cases() {
    }

    static void register(Session s) {
        if (!Mod.isCheat()) {
            return;
        }
        s.test("1115-ap3-termdouble", c -> run(c, null, false));
        // s4menustart-1202: his eye was 0.09 blocks from the S4 stand, inside its box, and the node's click was refused
        s.test("1202-ap3-term-eyeinside", c -> inside(c, null));
        // no USE / ATTACK here: from inside the stand his own click lands on the stand itself
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.SWAP, SameTick.Act.TP, SameTick.Act.OPEN_CLICK}) {
            s.test("1202-ap3-term-eyeinside-" + (a == SameTick.Act.OPEN_CLICK ? "click" : a.name().toLowerCase(java.util.Locale.ROOT)), c -> inside(c, a));
        }
        s.test("1115-ap3-termdouble-again", c -> run(c, null, true));
        for (SameTick.Act a : new SameTick.Act[]{SameTick.Act.USE, SameTick.Act.ATTACK, SameTick.Act.SWAP, SameTick.Act.TP, SameTick.Act.OPEN_CLICK}) {
            s.test("1115-ap3-termdouble-" + (a == SameTick.Act.OPEN_CLICK ? "click" : a.name().toLowerCase(java.util.Locale.ROOT)), c -> run(c, a, false));
        }
    }

    /** A TP or open-click case runs again (up to this many times) when no server tick carried both his action and the
     *  node's click (which tick the click fires in is timing luck against the test's every-tick action), or, for TP,
     *  when the server dropped every click behind a teleport still in flight. The last
     *  attempt still fails a case that tested nothing (Ap3SameTick1105Cases' TP pattern). */
    private static final int SHARE_ATTEMPTS = 10;

    /** Standing in the terminal's stand instead of 1.5 blocks in front of it. */
    private static boolean eyeInside;

    /** His /tp goes on every second tick from before the chain starts (the click fires a fixed tick after it and the node's window is only a few ticks); each attempt flips which ticks, so the accept lands in the click's tick on one of them. */
    private static int tpParity;

    private static void inside(Session c, SameTick.Act act) throws Exception {
        eyeInside = true;
        try {
            run(c, act, false);
        } finally {
            eyeInside = false;
        }
    }

    private static void run(Session c, SameTick.Act act, boolean again) throws Exception {
        boolean retry = act == SameTick.Act.TP || act == SameTick.Act.OPEN_CLICK;
        tpParity = 0;
        for (int attempt = 1; !runOnce(c, act, again, !retry || attempt == SHARE_ATTEMPTS); attempt++) {
            tpParity = attempt % 2;
            c.note("attempt " + attempt + ": no server tick shared his " + act + " with the node's click, again");
        }
    }

    /** Closes his action and judges it; false (and nothing judged) when it shared no tick and this is not the last try. */
    private static boolean judge(Session c, SameTick st, SameTick.Act act, boolean last) {
        c.onClient(mc -> {
            st.close();
            return null;
        });
        // A teleport's accept never shares the click's tick: ActionGate keeps one quiet tick after a server position
        // packet (diag 12-03: the click was always the tick right after his accept, both parities). The case then
        // asks for exactly that, his accept and the click within one tick of each other, with GrimAC silent.
        boolean met = act == SameTick.Act.TP ? st.firstFeatureMet() : st.both() > 0;
        if (!last && !met) {
            c.note("ap3 term click (not shared) " + st.report() + "; first feature tick: " + st.firstFeature());
            return false;
        }
        if (act == SameTick.Act.TP) {
            c.note("ap3 term click TP " + st.report() + "; first feature tick: " + st.firstFeature());
            c.check(st.done() > 0, "ap3 term click: his teleport accept never went in (nothing tested)");
            c.check(st.featureWindows() > 0, "ap3 term click: the node sent nothing (nothing tested)");
            c.check(met, "ap3 term click: the click was neither in his accept's tick nor the next (" + st.report() + ")");
            return true;
        }
        SameTickCases.judge(c, st, "ap3 term click");
        return true;
    }

    private static boolean runOnce(Session c, SameTick.Act act, boolean again, boolean last) throws Exception {
        String ex = Ap3TermAuraCases.EXEC;
        String cfg = TerminalAuraCases.CONFIG;
        double px = Ap3TermAuraCases.X + (eyeInside ? 0.35 : -1.5);
        double pz = Ap3TermAuraCases.Z + 0.5;
        int g = Ap3TermAuraCases.G;
        List<AutoCloseable> undo = new ArrayList<>();
        SameTick st = null;
        try {
            c.hx().call("boss.term.build", "x", Ap3TermAuraCases.X, "z", Ap3TermAuraCases.Z, "groundY", g);
            TerminalAuraCases.tp(c, px, g + 3, pz, 90f);
            c.ctx().waitTicks(10);
            SameTickCases.sticks(c);
            int standId = c.hx().call("boss.term.spawn").getAsJsonObject().get("standId").getAsInt();
            c.hx().call("boss.term.config", "openDelay", OPEN_DELAY);
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            undo.add(c.onClient(mc -> Mod.with(cfg, "Enabled", false)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "Range", 3.0)));
            undo.add(c.onClient(mc -> Mod.with(cfg, "TurnToTerminal", true)));
            undo.add(c.onClient(mc -> Mod.with(Ap3TermAuraCases.AP3_CONFIG, "Enabled", true)));
            c.onClient(mc -> {
                Mod.staticCall(ex, "stop", "test lane");
                Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", true);
                Ap3TermAuraCases.setChain();
                return null;
            });
            TerminalAuraCases.closeScreen(c);
            if (act == SameTick.Act.ATTACK) {
                c.server().command("summon zombie " + (px - 2.5) + " " + (g + 3) + " " + pz
                        + " {NoAI:1b,Invulnerable:1b,Silent:1b,Tags:[\"sametick\"]}");
                c.waitUntil("the zombie under his crosshair", mc -> mc.hitResult instanceof
                        net.minecraft.world.phys.EntityHitResult, 100);
            }
            if (eyeInside) {
                c.check(c.onClient(mc -> mc.level.getEntity(standId).getBoundingBox().inflate(0.1).contains(mc.player.getEyePosition())),
                        "the eye is not inside the stand's box, so this tests nothing");
            }
            int before = c.events("term.interact").size();
            Object termAura = Ap3TermAuraCases.node("TERM_AURA", px, g + 3, pz);
            Object terminal = Ap3TermAuraCases.node("TERMINAL", px, g + 3, pz);
            if (act != null) {
                st = SameTickCases.start(c, act, p -> p instanceof ServerboundInteractPacket);
            }
            for (int j = 0; act == SameTick.Act.TP && j < 6; j++) { // an even run-in, so the loop below carries on the same parity
                if (j % 2 == tpParity) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            c.onClient(mc -> {
                Ap3TermAuraCases.setChain(termAura, terminal);
                return null;
            });
            for (int i = 0; i < 80 && c.events("term.interact").size() <= before; i++) {
                if (act == SameTick.Act.TP && i % 2 == tpParity) { // his accepts share ticks with the node's click; every tick, a newer /tp was always in flight and the server dropped every click
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            if (act == SameTick.Act.TP && !last && c.events("term.interact").size() <= before) {
                // vanilla ignores an interact that reaches the server after a newer /tp it has not had the accept for
                // (the test teleports every second tick); the client cannot know of a teleport in flight (Ap3SameTick1105Cases)
                c.note("the server dropped every click behind an in-flight teleport");
                return false;
            }
            c.check(c.events("term.interact").size() > before, "the node's click never reached the server");
            if (act == SameTick.Act.OPEN_CLICK) { // his open-click-close would shut the terminal window: judge it before the window arrives
                SameTick s1 = st;
                st = null;
                if (!judge(c, s1, act, last)) {
                    return false;
                }
            }
            if (again) {
                // A second run inside the first click's wait: the route is stopped and loaded again (new node objects, as a
                // route reload makes) while he still stands on the node, so it starts at once. A teleport out and back in
                // was the earlier form: the client reads that jump as a leap and AP3 stops "you leapt", which is the
                // leap rule acting, not this bug.
                Object termAura2 = Ap3TermAuraCases.node("TERM_AURA", px, g + 3, pz);
                Object terminal2 = Ap3TermAuraCases.node("TERMINAL", px, g + 3, pz);
                c.onClient(mc -> {
                    Mod.staticCall(ex, "stop", "test lane");
                    Ap3TermAuraCases.setChain();
                    Ap3TermAuraCases.setChain(termAura2, terminal2);
                    return null;
                });
            }
            c.waitUntil("the terminal screen", mc -> dev.testkit.compat.McCompat.screen(mc) != null, 60);
            c.ctx().waitTicks(2 * OPEN_DELAY + 10); // a second click would land inside this window
            List<JsonObject> ev = c.events("term.interact");
            c.check(ev.size() - before == 1, "expected exactly one terminal click, the server saw " + (ev.size() - before));
            c.check(c.hx().call("boss.term.state").getAsJsonObject().get("opens").getAsInt() == 1,
                    "the terminal window was opened more than once: " + c.hx().call("boss.term.state"));
            String reason = c.onClient(mc -> String.valueOf(Mod.staticCall(ex, "stopReason")));
            c.check((Boolean) c.onClient(mc -> Mod.staticCall(ex, "isRunning")) && "test lane".equals(reason),
                    "AP3 stopped after the terminal click: '" + reason + "'");
            String self = c.onClient(mc -> mc.player.getGameProfile().name());
            c.hx().chat(self + " completed a terminal! (1/7)");
            c.waitUntil("the TERMINAL node to finish", mc -> !(Boolean) Mod.staticCall(ex, "isRunning"), 60);
            String after = c.onClient(mc -> String.valueOf(Mod.staticCall(ex, "stopReason")));
            c.check("test lane".equals(after), "the chain ended by a stop, not by finishing: " + after);
            if (st != null) {
                SameTick s1 = st;
                st = null;
                if (!judge(c, s1, act, last)) {
                    return false;
                }
            }
            return true;
        } finally {
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(ex, "stop", "test end");
                    Ap3TermAuraCases.setChain();
                    Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", false);
                } catch (Throwable t) {
                    System.out.println("[ap3-termdouble] AP3 reset failed: " + t);
                }
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.hx().call("boss.term.clear");
            c.server().command("kill @e[tag=sametick]");
            c.server().command("clear @a stick");
            c.hx().sidebarClear();
            GrimTickCases.home(c);
        }
    }
}
