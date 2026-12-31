package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;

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
 * {@code 1227-sim-classterms}: Sim Settings "Only My Class's Terminals". Everything his class does not do (killer560's
 * table) is done as P3 begins, in all four sections, reads done from far away, and each section ends with his last entry.
 * EE3 swaps S2's high lever and terminal 1 between Healer and Tank; i3 / i4 Already Done take the S3 / S4 device from
 * everyone. A section with nothing of his opens its gate by itself. The settings survive a reload.
 */
final class SimClassTerms1227 {
    static final String NAME = "1227-sim-classterms";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String STATIONS = "com.killer560.hub.bosssim.BossStations";
    private static final String DEVICES = "com.killer560.hub.bosssim.BossDevices";
    private static final String FIGHT = "com.killer560.hub.bosssim.BossFight";
    private static final String TRACKER = "com.killer560.hub.leveraura.P3SectionTracker";
    private static final String[] SWITCHES = {"myClassTerms", "ee3Heal", "i3Done", "i4Done"};

    private static final String[] CLASSES = {"HEALER", "BERSERKER", "ARCHER", "MAGE", "TANK"};
    /** His table, by class then section. */
    private static final Map<String, List<Set<String>>> MINE = new LinkedHashMap<>();

    static {
        MINE.put("HEALER", List.of(Set.of("SS"), Set.of("T1"), Set.of("T2", "Arrows"), Set.of("T4", "low lever", "high lever")));
        MINE.put("BERSERKER", List.of(Set.of(), Set.of("T5", "T3"), Set.of("T3", "Arrows"),
                Set.of("T3", "low lever", "high lever", "Target")));
        MINE.put("ARCHER", List.of(Set.of("T4", "T3"), Set.of("T4", "low lever"), Set.of("T4", "west lever", "east lever"), Set.of("T2")));
        MINE.put("MAGE", List.of(Set.of("east lever", "west lever"), Set.of("Lights", "T2"), Set.of(), Set.of()));
        MINE.put("TANK", List.of(Set.of("T1", "T2"), Set.of("high lever"), Set.of("T1"), Set.of("T1")));
    }

    private SimClassTerms1227() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        String was = ctx.computeOnClient(mc -> String.valueOf(pref("simClass")));
        int[] far = ctx.computeOnClient(mc -> new int[]{mc.options.renderDistance().get(), mc.options.simulationDistance().get()});
        try {
            distances(ctx, 16, 5);
            expect(f, "off by default", ctx.computeOnClient(mc -> pref("myClassTerms")), false);
            SimLeapSpots1117.pick(ctx, "TANK");
            start(ctx, "S1", true);
            ctx.waitTicks(320);
            expect(f, "off: nothing done after 320 ticks", undone(ctx, 1).size(), 7);
            // A start at S3 has S1 and S2 done: their stands, far behind him, must read so without him going there.
            start(ctx, "S3", true);
            ctx.waitTicks(40);
            readsDone(ctx, f, "off, start S3");

            for (String field : SWITCHES) {
                expect(f, field + " off by default", ctx.computeOnClient(mc -> pref(field)), false);
                set(ctx, field, true);
                ctx.runOnClient(mc -> call(PREFS, "reload"));
                expect(f, field + " survives a reload", ctx.computeOnClient(mc -> pref(field)), true);
                set(ctx, field, false);
            }
            set(ctx, "myClassTerms", true);

            quiet(ctx, f);
            for (String cls : CLASSES) {
                floor(ctx, f, cls, "S1", 1, MINE.get(cls), cls);
            }
            expect(f, "the mod's section tracker followed the empty sections", ctx.computeOnClient(mc -> call(TRACKER, "section")), 5);
            ee3(ctx, f);
            early(ctx, f);
            nothingLeft(ctx, f);
        } finally {
            for (String field : SWITCHES) {
                set(ctx, field, false);
            }
            SimLeapSpots1117.pick(ctx, was);
            distances(ctx, far[0], far[1]);
        }
    }

    private static void distances(ClientGameTestContext ctx, int render, int simulation) {
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(render);
            mc.options.simulationDistance().set(simulation);
        });
    }

    /** No teammate line at the start, his sections all open, and the texts read done from where he stands. */
    private static void quiet(ClientGameTestContext ctx, List<String> f) {
        SimLeapSpots1117.pick(ctx, "TANK");
        long mark = LogTap.mark();
        start(ctx, "S1", true);
        ctx.waitTicks(60);
        for (int s = 1; s <= 4; s++) {
            expect(f, "TANK at the start, S" + s, undone(ctx, s), new TreeSet<>(MINE.get("TANK").get(s - 1)));
        }
        expect(f, "no teammate lines", chatSeen(mark, "activated a ") || chatSeen(mark, "completed a device"), false);
        readsDone(ctx, f, "TANK, start S1");
    }

    /** Every done station's stands, as this client has them, read done; several of them are far outside simulation. */
    private static void readsDone(ClientGameTestContext ctx, List<String> f, String what) {
        List<String> stale = new ArrayList<>();
        int[] far = {0};
        ctx.runOnClient(mc -> {
            for (String part : String.valueOf(call(STATIONS, "describe")).split(", ")) {
                if (!part.endsWith("=true")) {
                    continue;
                }
                String id = part.substring(0, part.length() - "=true".length());
                double[] at = (double[]) ModUnderTest.staticCall(STATIONS, "position", new Class<?>[]{int.class, String.class},
                        new Object[]{id.charAt(1) - '0', id.substring(3)});
                List<String> names = new ArrayList<>();
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof ArmorStand && Math.abs(e.getX() - at[0]) < 0.3 && Math.abs(e.getZ() - at[2]) < 0.3
                            && Math.abs(e.getY() - at[1]) < 1 && e.getCustomName() != null) {
                        names.add(e.getCustomName().getString());
                    }
                }
                if (names.stream().anyMatch(n -> n.contains("Inactive") || n.contains("CLICK") || n.contains("Not "))) {
                    stale.add(id + " " + names);
                }
                if (!names.isEmpty() && Math.hypot(mc.player.getX() - at[0], mc.player.getZ() - at[2]) > 96) {
                    far[0]++;
                }
            }
        });
        expect(f, what + ": done stations that read undone", stale, List.of());
        expect(f, what + ": saw done stands over 96 blocks away", far[0] > 0, true);
        println(NAME, what + ": " + far[0] + " far done stands read");
    }

    /** From {@code from}: exactly his entries are open from the first tick, nobody helps, and his last ends each section. */
    private static void floor(ClientGameTestContext ctx, List<String> f, String cls, String from, int first,
                              List<Set<String>> want, String tag) {
        SimLeapSpots1117.pick(ctx, cls);
        start(ctx, from, true);
        for (int s = first; s <= 4; s++) {
            expect(f, tag + " at the start, S" + s, undone(ctx, s), new TreeSet<>(want.get(s - 1)));
        }
        for (int s = first; s <= 4; s++) {
            int sec = s;
            String what = tag + " S" + sec;
            Set<String> mine = want.get(sec - 1);
            if (!mine.isEmpty()) {
                if (!until(ctx, what + " begun", mc -> section() == sec, 600)) {
                    f.add(what + ": never began (" + section() + ")");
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
            }
            if (!until(ctx, what + " over", mc -> section() > sec, 600)) {
                f.add(what + ": did not end, left " + undone(ctx, sec));
                return;
            }
        }
        println(NAME, tag + " done: " + call(STATIONS, "describe"));
    }

    private static void ee3(ClientGameTestContext ctx, List<String> f) {
        for (boolean heal : new boolean[]{false, true}) {
            set(ctx, "ee3Heal", heal);
            for (String cls : new String[]{"HEALER", "TANK"}) {
                SimLeapSpots1117.pick(ctx, cls);
                start(ctx, "S1", true);
                boolean lever = cls.equals("HEALER") == heal;
                expect(f, "EE3 " + (heal ? "Heal" : "Tank") + ", " + cls + " S2", undone(ctx, 2),
                        Set.of(lever ? "high lever" : "T1"));
                for (int s : new int[]{1, 3, 4}) {
                    expect(f, "EE3 " + (heal ? "Heal" : "Tank") + ", " + cls + " S" + s, undone(ctx, s),
                            new TreeSet<>(MINE.get(cls).get(s - 1)));
                }
            }
        }
        set(ctx, "ee3Heal", false);
    }

    /** i3 / i4 Already Done, alone and together: only the device goes, and his last entry still ends the section. */
    private static void early(ClientGameTestContext ctx, List<String> f) {
        for (int mask = 1; mask <= 3; mask++) {
            boolean i3 = (mask & 1) != 0, i4 = (mask & 2) != 0;
            set(ctx, "i3Done", i3);
            set(ctx, "i4Done", i4);
            for (String cls : new String[]{"HEALER", "BERSERKER"}) {
                List<Set<String>> want = new ArrayList<>(MINE.get(cls));
                if (i3) {
                    want.set(2, without(want.get(2), "Arrows"));
                }
                if (i4) {
                    want.set(3, without(want.get(3), "Target"));
                }
                String tag = cls + (i3 ? " i3" : "") + (i4 ? " i4" : "");
                floor(ctx, f, cls, "S3", 3, want, tag);
            }
        }
        set(ctx, "i3Done", false);
        set(ctx, "i4Done", false);
    }

    /** Mage has nothing in S3 or S4: started there, the fight runs to the core by itself with one line a section. */
    private static void nothingLeft(ClientGameTestContext ctx, List<String> f) {
        SimLeapSpots1117.pick(ctx, "MAGE");
        long mark = LogTap.mark();
        start(ctx, "S3", true);
        if (!until(ctx, "MAGE S3 start reaches the core", mc -> section() == 5, 600)) {
            f.add("MAGE from S3: stuck in S" + section());
        }
        expect(f, "MAGE: the one line per empty section", chatSeen(mark, "(7/7)"), true);
    }

    private static Set<String> without(Set<String> set, String label) {
        Set<String> out = new TreeSet<>(set);
        out.remove(label);
        return out;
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

    private static void set(ClientGameTestContext ctx, String field, boolean on) {
        ctx.runOnClient(mc -> {
            try {
                Object p = ModUnderTest.staticCall(PREFS, "load");
                p.getClass().getField(field).setBoolean(p, on);
                ModUnderTest.call(p, "save", new Class<?>[]{}, new Object[]{});
            } catch (NoSuchFieldException e) {
                if (on) {
                    throw new AssertionError("no SimMenuPrefs." + field + " in this jar", e);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
