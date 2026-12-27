package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.serverRun;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;
import static dev.testkit.gametest.SimKit.chatSeen;

/**
 * {@code 1227-sim-classterms}: Sim Settings "Only My Class's Terminals". For each class, every P3 section waits for exactly
 * the entries of killer560's table (2026-12-27), teammates of the other classes do the rest, and his last one ends the
 * section. Off (the default) nobody helps; the setting survives a reload.
 */
final class SimClassTerms1227 {
    static final String NAME = "1227-sim-classterms";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String STATIONS = "com.killer560.hub.bosssim.BossStations";
    private static final String DEVICES = "com.killer560.hub.bosssim.BossDevices";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";

    private static final String[] CLASSES = {"HEALER", "BERSERKER", "ARCHER", "MAGE", "TANK"};
    /** His table, by class then section. */
    private static final Map<String, List<Set<String>>> MINE = new LinkedHashMap<>();

    static {
        MINE.put("HEALER", List.of(Set.of("SS"), Set.of("T1"), Set.of("T3", "Arrows"), Set.of("T4", "low lever", "high lever")));
        MINE.put("BERSERKER", List.of(Set.of(), Set.of("T5", "T3"), Set.of("T2", "Arrows"),
                Set.of("T3", "low lever", "high lever", "Target")));
        MINE.put("ARCHER", List.of(Set.of("T4", "T3"), Set.of("T4", "low lever"), Set.of("T4", "west lever", "east lever"), Set.of("T2")));
        MINE.put("MAGE", List.of(Set.of("east lever", "west lever"), Set.of("Lights", "T2"), Set.of(), Set.of()));
        MINE.put("TANK", List.of(Set.of("T1", "T2"), Set.of("high lever"), Set.of("T1"), Set.of("T1")));
    }

    private SimClassTerms1227() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        String was = ctx.computeOnClient(mc -> String.valueOf(pref("simClass")));
        try {
            expect(f, "off by default", ctx.computeOnClient(mc -> pref("myClassTerms")), false);
            SimLeapSpots1117.pick(ctx, "TANK");
            start(ctx, "S1", true);
            ctx.waitTicks(320);
            expect(f, "off: nothing done after 320 ticks", undone(ctx, 1).size(), 7);

            set(ctx, true);
            ctx.runOnClient(mc -> call(PREFS, "reload"));
            expect(f, "setting survives a reload", ctx.computeOnClient(mc -> pref("myClassTerms")), true);

            rush(ctx, f);
            for (String cls : CLASSES) {
                floor(ctx, f, cls);
            }
        } finally {
            set(ctx, false);
            SimLeapSpots1117.pick(ctx, was);
        }
    }

    /** His first entry alone hurries nothing; his last brings all the others at once. */
    private static void rush(ClientGameTestContext ctx, List<String> f) {
        SimLeapSpots1117.pick(ctx, "TANK");
        start(ctx, "S1", true);
        complete(ctx, 1, "T1");
        ctx.waitTicks(5);
        expect(f, "rush: with T2 left the others are still pacing", undone(ctx, 1).size() > 1, true);
        complete(ctx, 1, "T2");
        ctx.waitTicks(5);
        expect(f, "rush: all 7 done 5 ticks after his last", undone(ctx, 1), Set.of());
    }

    private static void floor(ClientGameTestContext ctx, List<String> f, String cls) {
        SimLeapSpots1117.pick(ctx, cls);
        long mark = LogTap.mark();
        start(ctx, "S1", true);
        String own = cls.equals("BERSERKER") ? "Berserk" : cls.charAt(0) + cls.substring(1).toLowerCase(java.util.Locale.ROOT);
        for (int s = 1; s <= 4; s++) {
            int sec = s;
            String what = cls + " S" + sec;
            Set<String> mine = MINE.get(cls).get(sec - 1);
            if (!until(ctx, what + " begun", mc -> section() == sec, 300)) {
                f.add(what + ": never began (" + section() + ")");
                return;
            }
            if (mine.isEmpty()) {
                ctx.waitTicks(60);
                expect(f, what + ": nothing of his, so never hurried", !undone(ctx, sec).isEmpty(), true);
                if (!until(ctx, what + " done by teammates", mc -> section() > sec, 600)) {
                    f.add(what + ": teammates never finished it, left " + undone(ctx, sec));
                    return;
                }
                continue;
            }
            if (!until(ctx, what + " teammates done", mc -> mine.containsAll(undoneOn(sec)), 400)) {
                f.add(what + ": left " + undone(ctx, sec) + ", want only " + new TreeSet<>(mine));
                return;
            }
            ctx.waitTicks(60);
            expect(f, what + ": waits for exactly his", undone(ctx, sec), new TreeSet<>(mine));
            expect(f, what + ": section still in progress", ctx.computeOnClient(mc -> section()), sec);
            String devices = ctx.computeOnClient(mc -> String.valueOf(call(DEVICES, "describe")));
            if (sec == 1) {
                expect(f, what + ": Simon Says device", devices.contains("ss=DONE"), !mine.contains("SS"));
            } else if (sec == 2) {
                expect(f, what + ": Lights device", devices.contains("lights=true"), !mine.contains("Lights"));
            } else if (sec == 3) {
                expect(f, what + ": Arrows device", devices.contains("arrows=true"), !mine.contains("Arrows"));
            }
            for (String label : mine) {
                complete(ctx, sec, label);
            }
            if (!until(ctx, what + " ended by his last", mc -> section() > sec, 300)) {
                f.add(what + ": did not end after his entries, left " + undone(ctx, sec));
                return;
            }
        }
        boolean mates = false;
        for (String other : new String[]{"Healer", "Berserk", "Archer", "Mage", "Tank"}) {
            if (!other.equals(own)) {
                mates |= chatSeen(mark, other + " activated a ");
            }
        }
        expect(f, cls + ": teammates named by class in chat", mates, true);
        expect(f, cls + ": no teammate line under his own class", chatSeen(mark, own + " activated a "), false);
        println(NAME, cls + " done: " + call(STATIONS, "describe"));
    }

    private static int section() {
        return (Integer) call(FIGHT, "section");
    }

    private static Set<String> undone(ClientGameTestContext ctx, int sec) {
        return ctx.computeOnClient(mc -> undoneOn(sec));
    }

    private static Set<String> undoneOn(int sec) {
        Set<String> out = new TreeSet<>();
        String prefix = "S" + sec + " ";
        for (String part : String.valueOf(call(STATIONS, "describe")).split(", ")) {
            if (part.startsWith(prefix) && part.endsWith("=false")) {
                out.add(part.substring(prefix.length(), part.length() - "=false".length()));
            }
        }
        return out;
    }

    private static void complete(ClientGameTestContext ctx, int sec, String label) {
        serverRun(ctx, s -> ModUnderTest.staticCall(STATIONS, "testComplete",
                new Class<?>[]{MinecraftServer.class, int.class, String.class}, new Object[]{s, sec, label}));
    }

    private static Object pref(String field) {
        try {
            Object p = call(PREFS, "cached");
            return p.getClass().getField(field).get(p);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no SimMenuPrefs." + field + " in this jar", e);
        }
    }

    private static void set(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField("myClassTerms").setBoolean(p, on);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (NoSuchFieldException e) {
                if (on) {
                    throw new AssertionError("no SimMenuPrefs.myClassTerms in this jar", e);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
