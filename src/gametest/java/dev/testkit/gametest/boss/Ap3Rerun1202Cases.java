package dev.testkit.gametest.boss;

import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;

import java.util.ArrayList;
import java.util.List;

/**
 * 1202-ap3-rerun-solved (killer560, 2026-12-02: "there should be no reset needed ever it just runs whatever node it steps onto
 * the tick it steps onto it"). A rerun of a section meets a terminal that already reads "Terminal Active": no completion
 * line will come, and TERMINAL held the node behind it for good. Here the node behind it is a second TERMINAL, then the chain
 * ends. Inactive stand (control): the chain still waits after 40 ticks. The same stand renamed solved: it finishes at once.
 */
final class Ap3Rerun1202Cases {

    private Ap3Rerun1202Cases() {
    }

    static void register(Session s) {
        if (Mod.isCheat()) {
            s.test("1202-ap3-rerun-solved", Ap3Rerun1202Cases::run);
        }
    }

    private static void run(Session c) throws Exception {
        String ex = Ap3TermAuraCases.EXEC;
        double px = Ap3TermAuraCases.X - 1.5;
        double pz = Ap3TermAuraCases.Z + 0.5;
        int g = Ap3TermAuraCases.G;
        List<AutoCloseable> undo = new ArrayList<>();
        try {
            c.hx().call("boss.term.build", "x", Ap3TermAuraCases.X, "z", Ap3TermAuraCases.Z, "groundY", g);
            TerminalAuraCases.tp(c, px, g + 3, pz, 90f);
            c.ctx().waitTicks(10);
            int standId = c.hx().call("boss.term.spawn").getAsJsonObject().get("standId").getAsInt();
            c.waitUntil("the client to have the terminal stand", mc -> mc.level.getEntity(standId) != null, 200);
            c.hx().sidebar("SKYBLOCK", "The Catac§combs §7(F7)");
            c.waitUntil("DungeonState F7", mc -> Boolean.TRUE.equals(Mod.staticCall("secrets.DungeonState", "isF7OrM7")), 100);
            c.hx().chat(TerminalAuraCases.GOLDOR);
            c.waitUntil("Floor7Tracker phase P3",
                    mc -> "P3".equals(String.valueOf(Mod.staticCall(TerminalAuraCases.TRACKER, "getPhase"))), 100);
            undo.add(c.onClient(mc -> Mod.with(TerminalAuraCases.CONFIG, "Enabled", false)));
            undo.add(c.onClient(mc -> Mod.with(Ap3TermAuraCases.AP3_CONFIG, "Enabled", true)));
            c.onClient(mc -> {
                Mod.staticCall(ex, "stop", "test lane");
                Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", true);
                Ap3TermAuraCases.setChain();
                return null;
            });
            TerminalAuraCases.closeScreen(c);
            Object first = Ap3TermAuraCases.node("TERMINAL", px, g + 3, pz);
            Object second = Ap3TermAuraCases.node("TERMINAL", px, g + 3, pz);
            c.onClient(mc -> {
                Ap3TermAuraCases.setChain(first, second);
                return null;
            });
            c.waitUntil("the chain to start", mc -> (Boolean) Mod.staticCall(ex, "isRunning"), 40);
            c.ctx().waitTicks(40);
            c.check((Boolean) c.onClient(mc -> Mod.staticCall(ex, "isRunning")),
                    "control: TERMINAL finished at a terminal nobody has solved");
            String solved = "Terminal Active";
            c.onClient(mc -> {
                System.out.println("[ap3-rerun] stand reads " + mc.level.getEntity(standId).getDisplayName().getString());
                return null;
            });
            c.server().command("execute as @e[type=armor_stand] if entity @s[x=" + Ap3TermAuraCases.X + ",y=" + g + ",z="
                    + Ap3TermAuraCases.Z + ",distance=..10] run data merge entity @s {CustomName:\"" + solved + "\"}");
            c.waitUntil("the stand to read solved on the client",
                    mc -> mc.level.getEntity(standId).getDisplayName().getString().contains(solved), 60);
            c.ctx().waitTicks(3);
            c.check(!(Boolean) c.onClient(mc -> Mod.staticCall(ex, "isRunning")),
                    "a solved terminal still holds the chain behind TERMINAL");
            String reason = c.onClient(mc -> String.valueOf(Mod.staticCall(ex, "stopReason")));
            c.check("test lane".equals(reason), "the chain ended by a stop, not by finishing: " + reason);
        } finally {
            TerminalAuraCases.closeScreen(c);
            c.onClient(mc -> {
                try {
                    Mod.staticCall(ex, "stop", "test end");
                    Ap3TermAuraCases.setChain();
                    Mod.staticCall(Ap3TermAuraCases.FEATURE, "setForceDungeon", false);
                } catch (Throwable t) {
                    System.out.println("[ap3-rerun] AP3 reset failed: " + t);
                }
                BossAuraTurnCases.restore(undo);
                return null;
            });
            c.hx().call("boss.term.clear");
            c.hx().sidebarClear();
            GrimTickCases.home(c);
        }
    }
}
