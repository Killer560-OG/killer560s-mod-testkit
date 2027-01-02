package dev.testkit.gametest;

import dev.testkit.gametest.ui.SimTermPickMenu;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static dev.testkit.gametest.SimBossTests.call;
import static dev.testkit.gametest.SimBossTests.expect;
import static dev.testkit.gametest.SimBossTests.println;
import static dev.testkit.gametest.SimBossTests.start;
import static dev.testkit.gametest.SimBossTests.until;

/**
 * {@code 1301-sim-termpick}: Sim Settings "Terminals". A type switched off never comes up over many seeds, one type on
 * gives only that, all on draws as before for the same seed, the switches survive a reload, the last one on stays on
 * (its hover says why), and the sim's P3 stands open only the types left on, an open window staying as it is.
 */
final class SimTermPick0101 {
    static final String NAME = "1301-sim-termpick";
    private static final String PREFS = "com.killer560.hub.roomsim.SimMenuPrefs";
    private static final String TERMS = "com.killer560.hub.bosssim.BossTerminals";
    private static final String TYPE = "com.killer560.hub.terminals.TerminalType";
    private static final String[] TYPES = {"NUMBERS", "PANES", "RUBIX", "STARTS_WITH", "SELECT", "MELODY"};
    private static final Map<String, String> TITLES = Map.of("NUMBERS", "Click in order!", "PANES", "Correct all the panes!",
            "RUBIX", "Change all to same color!", "STARTS_WITH", "What starts with", "SELECT", "Select all the",
            "MELODY", "Click the button on time!");

    private SimTermPick0101() {
    }

    static void run(ClientGameTestContext ctx, List<String> f) {
        System.clearProperty("killer560.bosssim.terminal");
        try {
            expect(f, "all on by default", off(ctx), "[]");
            draws(f);
            persist(ctx, f);
            menu(ctx, f);
            stands(ctx, f);
        } finally {
            ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
            only(ctx, TYPES);
        }
    }

    /** The mod's own draw, over many seeded draws. */
    private static void draws(List<String> f) {
        Set<String> all = Set.of(TYPES);
        int same = 0;
        for (long seed = 0; seed < 200; seed++) {
            Random mod = new Random(seed);
            Random before = new Random(seed);
            for (int i = 0; i < 50; i++) {
                if (pick(mod, Set.of()).equals(TYPES[before.nextInt(TYPES.length)])) {
                    same++;
                }
            }
        }
        expect(f, "all on: draws equal to the old mix for the same seed", same, 10000);
        for (String type : TYPES) {
            Map<String, Integer> without = tally(Set.of(type));
            Set<String> want = new LinkedHashSet<>(all);
            want.remove(type);
            expect(f, type + " off alone: never drawn", without.getOrDefault(type, 0), 0);
            expect(f, type + " off alone: the other five all come up evenly " + without,
                    without.keySet().equals(want) && without.values().stream().allMatch(n -> n > 1000 && n < 1400), true);
            Set<String> others = new LinkedHashSet<>(all);
            others.remove(type);
            expect(f, type + " alone on: only it", tally(others).toString(), "{" + type + "=6000}");
        }
    }

    private static Map<String, Integer> tally(Set<String> off) {
        Map<String, Integer> n = new java.util.TreeMap<>();
        for (long seed = 0; seed < 60; seed++) {
            Random rng = new Random(seed * 7919);
            for (int i = 0; i < 100; i++) {
                n.merge(pick(rng, off), 1, Integer::sum);
            }
        }
        return n;
    }

    private static String pick(Random rng, Set<String> off) {
        Set<Object> set = new LinkedHashSet<>();
        off.forEach(t -> set.add(ModUnderTest.enumValue(TYPE, t)));
        return String.valueOf(ModUnderTest.staticCall(TERMS, "pick", new Class<?>[]{Random.class, Set.class},
                new Object[]{rng, set}));
    }

    private static void persist(ClientGameTestContext ctx, List<String> f) {
        only(ctx, "RUBIX");
        ctx.runOnClient(mc -> call(PREFS, "reload"));
        expect(f, "five off survive a reload", off(ctx), "[PANES, NUMBERS, STARTS_WITH, SELECT, MELODY]");
        set(ctx, "RUBIX", false);
        ctx.runOnClient(mc -> call(PREFS, "reload"));
        expect(f, "the last type on cannot be turned off", off(ctx), "[PANES, NUMBERS, STARTS_WITH, SELECT, MELODY]");
        only(ctx, TYPES);
        ctx.runOnClient(mc -> call(PREFS, "reload"));
        expect(f, "all back on after a reload", off(ctx), "[]");
    }

    private static void menu(ClientGameTestContext ctx, List<String> f) {
        ctx.runOnClient(SimTermPickMenu::open);
        ctx.waitTicks(5);
        dev.testkit.harness.Report.screenshot(NAME, ctx.takeScreenshot(dev.testkit.harness.Report.fileName(NAME)));
        expect(f, "Melody row pressed", ctx.computeOnClient(mc -> SimTermPickMenu.press(mc, "Melody Terminal")),
                "Melody Terminal: OFF");
        expect(f, "Melody off after the press", off(ctx), "[MELODY]");
        for (String row : new String[]{"Panes", "Rubix", "Numbers", "Starts With"}) {
            ctx.runOnClient(mc -> SimTermPickMenu.press(mc, row + " Terminal"));
        }
        expect(f, "only Select left", off(ctx), "[PANES, RUBIX, NUMBERS, STARTS_WITH, MELODY]");
        expect(f, "last row pressed stays on", ctx.computeOnClient(mc -> SimTermPickMenu.press(mc, "Select Terminal")),
                "Select Terminal: ON");
        expect(f, "Select still on", off(ctx), "[PANES, RUBIX, NUMBERS, STARTS_WITH, MELODY]");
        String why = ctx.computeOnClient(mc -> SimTermPickMenu.hover(mc, "Select Terminal"));
        expect(f, "its hover says why: " + why, why.contains("last terminal type left on"), true);
        String other = ctx.computeOnClient(mc -> SimTermPickMenu.hover(mc, "Melody Terminal"));
        expect(f, "an off row keeps its own hover: " + other, other.contains("Click the button on time"), true);
        ctx.runOnClient(mc -> McCompat.setScreen(mc, null));
        only(ctx, TYPES);
    }

    private static void stands(ClientGameTestContext ctx, List<String> f) {
        only(ctx, "RUBIX");
        start(ctx, "S1", true);
        for (String t : new String[]{"T1", "T2", "T3", "T4"}) {
            expect(f, "only Rubix on: S1 " + t, opened(ctx, t), "RUBIX");
            close(ctx);
        }
        expect(f, "S1 T1 again", opened(ctx, "T1"), "RUBIX");
        only(ctx, "MELODY");
        ctx.waitTicks(20);
        expect(f, "the open window stays as it is", title(ctx), "RUBIX");
        close(ctx);
        expect(f, "the next open follows the change", opened(ctx, "T1"), "MELODY");
        close(ctx);
        only(ctx, "PANES", "NUMBERS");
        for (String t : new String[]{"T1", "T2", "T3", "T4"}) {
            String got = opened(ctx, t);
            expect(f, "Panes and Numbers on: S1 " + t + " " + got, got.equals("PANES") || got.equals("NUMBERS"), true);
            close(ctx);
        }
        println(NAME, "stands done");
    }

    private static String opened(ClientGameTestContext ctx, String label) {
        if (!SimBossTests.clickTerminal(ctx, 1, label, "Inactive Terminal")
                || !until(ctx, label + " opened", mc -> McCompat.screen(mc) != null, 20)) {
            return "no window";
        }
        return title(ctx);
    }

    private static String title(ClientGameTestContext ctx) {
        String title = ctx.computeOnClient(mc -> McCompat.screen(mc) == null ? "" : McCompat.screen(mc).getTitle().getString());
        return TITLES.entrySet().stream().filter(e -> title.startsWith(e.getValue())).map(Map.Entry::getKey)
                .findFirst().orElse("'" + title + "'");
    }

    private static void close(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if (mc.player.containerMenu != mc.player.inventoryMenu) {
                mc.player.closeContainer();
            }
        });
        ctx.waitTicks(3);
    }

    /** Sets every switch: the named types on, the rest off. */
    private static void only(ClientGameTestContext ctx, String... on) {
        List<String> keep = List.of(on);
        for (String t : keep) {
            set(ctx, t, true);
        }
        for (String t : TYPES) {
            if (!keep.contains(t)) {
                set(ctx, t, false);
            }
        }
    }

    private static void set(ClientGameTestContext ctx, String type, boolean on) {
        ctx.runOnClient(mc -> {
            Object prefs = call(PREFS, "load");
            try {
                prefs.getClass().getMethod("setTerminal", Class.forName(TYPE), boolean.class)
                        .invoke(prefs, ModUnderTest.enumValue(TYPE, type), on);
                prefs.getClass().getMethod("save").invoke(prefs);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static String off(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                Object prefs = call(PREFS, "cached");
                return String.valueOf(prefs.getClass().getField("termsOff").get(prefs));
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }
}
