package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.network.chat.Component;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** 1225-logic-ss-eta: Simon Says Party Progress works its time left out from the rounds seen, and counts it down. */
final class SsEta1225Cases {

    private static final String F = "simonsays.SimonSaysFeature";
    private static final String WHO = "Alpha1225";

    private SsEta1225Cases() {
    }

    private static void say(String progress) {
        Mod.staticCall(F, "onChatMessage", Component.literal("Party > [MVP+] " + WHO + ": SS " + progress));
    }

    static void eta(LogicCase c) throws Exception {
        Field f = Mod.cls(F).getDeclaredField("partyProgress");
        f.setAccessible(true);
        Map<?, ?> all = (Map<?, ?>) f.get(null);
        Method text = Mod.cls(F + "$PartyProgressHudElement").getDeclaredMethod("lineText", Map.Entry.class, long.class);
        text.setAccessible(true);
        boolean toggled = false;
        boolean gate = (Boolean) Mod.staticCall("util.SkyblockGate", "isEnabled");
        Mod.staticCall("util.SkyblockGate", "setEnabled", false);
        try (AutoCloseable master = Mod.with("simonsays.SimonSaysConfig", "Enabled", true);
             AutoCloseable on = Mod.with("simonsays.SimonSaysConfig", "PartyProgressTrackerEnabled", true)) {
            if (!(Boolean) Mod.staticCall("secrets.DungeonState", "isF7OrM7")) {
                Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
                toggled = true;
            }
            all.remove(WHO);
            say("1/5");
            Object p = all.get(WHO);
            if (!c.check("setup: the round 1 line is taken", p != null, "" + all.keySet())) {
                return;
            }
            Field start = p.getClass().getDeclaredField("startedAtMs");
            Field last = p.getClass().getDeclaredField("lastUpdateMs");
            start.setAccessible(true);
            last.setAccessible(true);
            String t = line(text, p, last.getLong(p) + 5_000);
            c.check("one round seen says nothing about the time left", t.equals(WHO + ": 1/5"), t);
            say("2/5");
            long at = last.getLong(p);
            start.setLong(p, at - 10_000);   // round 2 took 10 s
            t = line(text, p, at);
            c.check("10 s a round and three to go is 30 s", t.equals(WHO + ": 2/5 (~30.0s)"), t);
            t = line(text, p, at + 5_000);
            c.check("5 s later it is 25 s", t.equals(WHO + ": 2/5 (~25.0s)"), t);
            t = line(text, p, at + 60_000);
            c.check("it stops at zero", t.equals(WHO + ": 2/5 (~0.0s)"), t);
            say("1/5");
            t = line(text, p, last.getLong(p) + 5_000);
            c.check("a new try starts over", t.equals(WHO + ": 1/5"), t);
        } finally {
            all.remove(WHO);
            Mod.staticCall("util.SkyblockGate", "setEnabled", gate);
            if (toggled) {
                Mod.staticCall("secrets.DungeonState", "toggleSimOverride");
            }
        }
    }

    private static String line(Method text, Object progress, long now) throws Exception {
        return (String) text.invoke(null, Map.entry(WHO, progress), now);
    }
}
