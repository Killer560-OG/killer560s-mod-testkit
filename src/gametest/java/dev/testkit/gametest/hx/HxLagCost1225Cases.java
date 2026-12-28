package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.chat.GuiMessage;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1225-hx-lag-cost (mod lagcost-1225): in an F7 run, on the test's own wall clock, the server stands still for 0.8 s and never
 * catches up, then the client freezes for 0.6 s with the server's packets queued, then the connection holds 0.5 s of them while
 * the client ticks on. At the run's EXTRA STATS line one chat line gives each moment to its own cause, once. Also: a run
 * without lag says so, a server clock that cannot be read is named, a run left before its end and the card OFF say nothing.
 */
final class HxLagCost1225Cases {

    private static final String F = "lagcost.LagCost";
    private static final String CLOCK = "util.PerTickServerClock";
    private static final long BASE = 20_000_000L;
    private static final String THREE = "Lost 1.9 s: server 0.8, your PC 0.6, connection 0.5";

    /** The test's wall clock, in ms. */
    private static long wall;

    private HxLagCost1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-hx-lag-cost", HxLagCost1225Cases::lagCost);
    }

    private static void to(long ms) {
        wall = ms;
        Mod.staticCall(CLOCK, "wallForTest", ms);
    }

    private static void pings(int n) {
        for (int i = 0; i < n; i++) {
            Mod.staticCall(CLOCK, "pingForTestTimed");
        }
    }

    private static void clientTick(Minecraft mc) {
        Mod.staticCall(F, "tick", mc);
    }

    /** {@code n} client ticks, 50 ms apart, each with the server's ping or none. */
    private static void play(Minecraft mc, int n, boolean served) {
        for (int i = 0; i < n; i++) {
            to(wall + 50L);
            pings(served ? 1 : 0);
            clientTick(mc);
        }
    }

    private static void serverStall(Minecraft mc) {
        play(mc, 16, false);
        play(mc, 60, true);
    }

    /** Nothing runs for 0.6 s; then the 13 pings that waited are handled and the client catches its ticks up. */
    private static void clientFreeze(Minecraft mc, boolean served) {
        to(wall + 650L);
        pings(served ? 13 : 0);
        for (int i = 0; i < 13; i++) {
            clientTick(mc);
        }
        play(mc, 60, served);
    }

    private static void connectionStall(Minecraft mc) {
        play(mc, 10, false);
        to(wall + 50L);
        pings(11);
        clientTick(mc);
        play(mc, 60, true);
    }

    @SuppressWarnings("unchecked")
    private static List<String> said(Session c) {
        return c.onClient(mc -> {
            List<String> out = new ArrayList<>();
            for (GuiMessage g : (List<GuiMessage>) Mod.field(dev.testkit.compat.McCompat.chat(mc), "allMessages")) {
                if (g.content().getString().contains("Lag Cost")) {
                    out.add(g.content().getString());
                }
            }
            return out;
        });
    }

    private interface Lag {
        void on(Minecraft mc);
    }

    /** One run on the test's clock with this lag in it, ended by its EXTRA STATS line or left; the new lines it said. */
    private static List<String> aRun(Session c, boolean ends, Lag lag) {
        run(c, () -> Mod.staticCall("secrets.DungeonRun", "resetForTest"));
        c.waitUntil("a run is underway by its sidebar", mc -> (Boolean) Mod.staticCall("secrets.DungeonRun", "underway"), 100);
        int before = said(c).size();
        c.ctx().runOnClient(mc -> {
            try {
                Mod.staticCall(CLOCK, "hypixelForTest", Boolean.TRUE);
                Mod.staticCall(CLOCK, "untrustForTest");
                Mod.staticCall("util.StallLag", "reset");
                to(BASE);
                newRun();
                lag.on(mc);
                if (ends) {
                    Mod.staticCall("util.ChatObserver", "onChatComponentAdd", Component.literal("                             > EXTRA STATS <"));
                } else {
                    newRun();
                    Mod.staticCall("secrets.DungeonRun", "resetForTest");
                }
                clientTick(mc);
            } finally {
                Mod.staticCall(CLOCK, "hypixelForTest", (Object) null);
                Mod.staticCall(CLOCK, "untrustForTest");
                Mod.staticCall("util.StallLag", "reset");
            }
        });
        c.ctx().waitTicks(40);
        List<String> now = said(c);
        return now.subList(0, now.size() - before);
    }

    private static void newRun() {
        Mod.setField("secrets.DungeonRun", "generation", (Integer) Mod.staticCall("secrets.DungeonRun", "generation") + 1);
    }

    private static void expect(Session c, String what, List<String> lines, String expected) {
        c.check(expected == null ? lines.isEmpty() : lines.size() == 1 && lines.get(0).endsWith(expected),
                what + " said " + lines + ", not " + (expected == null ? "nothing" : "'" + expected + "'"));
    }

    private static void lagCost(Session c) {
        Object cfg = Mod.field(F, "CFG");
        Lag all = mc -> {
            play(mc, 60, true);
            serverStall(mc);
            clientFreeze(mc, true);
            connectionStall(mc);
        };
        try {
            dungeon(c);
            run(c, () -> Mod.call(cfg, "setEnabled", false));
            expect(c, "the card OFF", aRun(c, true, all), null);
            run(c, () -> Mod.call(cfg, "setEnabled", true));
            expect(c, "a run with all three", aRun(c, true, all), THREE);
            expect(c, "a run without lag", aRun(c, true, mc -> play(mc, 200, true)), "No time lost to lag");
            expect(c, "a run with a server stall alone", aRun(c, true, mc -> {
                play(mc, 60, true);
                serverStall(mc);
            }), "Lost 0.8 s: server 0.8");
            expect(c, "a run whose server ticks cannot be read", aRun(c, true, mc -> {
                play(mc, 60, false);
                clientFreeze(mc, false);
            }), "Lost 0.6 s: your PC 0.6 (the server's lag could not be read)");
            expect(c, "a run left before its end", aRun(c, false, all), null);
            c.note(THREE + "; a clean run, one cause alone, an unread server clock; nothing when left or OFF");
        } finally {
            run(c, () -> {
                Mod.call(cfg, "load");
                Mod.staticCall("secrets.DungeonRun", "resetForTest");
            });
        }
    }
}
