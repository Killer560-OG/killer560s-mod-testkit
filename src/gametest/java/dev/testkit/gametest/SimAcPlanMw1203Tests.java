package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1203-sim-acplan-mw</b> (mod acplan-mw-1203, killer560 2026-12-03: "you need to re-plan how the auto clear works,
 * depending on its multi warp") - whole sim floors cleared by Auto Clear alone (1020-sim-ac-speed's Hyperion loadout, 3
 * live starred mobs a tile) with Multi Warp OFF, in Blink mode (Auto Charge, Charge Ticks 10) and in No Blink mode, so a
 * jar's floor times can be compared mode by mode. Prints one {@code FLOOR <mode> <n> run <s> s, rooms <ticks>} line a
 * floor and a {@code TOTAL <mode>} line. Floors: 1127-sim-ac-hypehops', 1122-sim-ac-killplan's and 1127-sim-ac-presneak's
 * (-PacpFloors=1,2 picks some; -PacpModes=off,blink,noblink picks modes). Each floor and mode runs three times,
 * interleaved. Asserts every floor cleared, both Multi Warp modes acted, and per floor the median run time holds
 * No Blink <= Blink <= Off within {@link #NOISE}.
 */
public class SimAcPlanMw1203Tests implements FabricClientGameTest {

    private static final String NAME = "1203-sim-acplan-mw";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String ZP_CFG = "com.killer560.hub.zpew.ZeroPingEtherwarpConfig";
    private static final String BLINK_CFG = "com.killer560.hub.blink.BlinkConfig";
    private static final String[] FLOORS = {SimAcHypeHops1127Tests.CODE, SimAcKillPlanTests.CODE, SimAcPreSneakTests.CODE};
    private static final Pattern RUN = Pattern.compile("run ([0-9.]+) s");
    private static final int REPS = 3;
    /** Repeat runs of one floor and mode differ by about this much (the sim's fights). */
    private static final double NOISE = 1.03;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            if ((Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "isAvailable"))) {
                throw new AssertionError("Auto Clear is available on a legit jar");
            }
            println("PASS (legit jar: Auto Clear is not available)");
            return;
        }
        LogTap.install();
        ctx.runOnClient(mc -> AcTickProbe.install());
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        String[][] props = {{"testkit.acsHype", "true"}, {"testkit.acsHypeWeapon", "true"}, {"testkit.acsMobs", "3"},
                {"testkit.acsMinutes", "5"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        List<Integer> floors = new ArrayList<>();
        for (String f : System.getProperty("testkit.acpFloors", "1,2,3").split(",")) {
            floors.add(Integer.parseInt(f.trim()));
        }
        String[] modes = System.getProperty("testkit.acpModes", "off,blink,noblink").split(",");
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> problems = new ArrayList<>();
        int run = 0;
        try {
            Map<String, List<Double>> times = new LinkedHashMap<>();
            Map<String, Long> acted = new LinkedHashMap<>();
            for (int r = 0; r < REPS; r++) {
                for (int f : floors) {
                    for (String mode : modes) {
                        String m = mode.trim();
                        setMode(ctx, m);
                        run++;
                        long mark = LogTap.mark();
                        long nbBefore = noBlinkTicks(ctx);
                        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
                        String sum = SimAutoClearSpeedTests.oneFloor(ctx, run, FLOORS[f - 1], rooms, problems);
                        Matcher rm = RUN.matcher(sum);
                        double secs = rm.find() ? Double.parseDouble(rm.group(1)) : -1;
                        int roomTicks = rooms.stream().mapToInt(SimAutoClearSpeedTests.RoomTime::ticks).sum();
                        long notCleared = rooms.stream().filter(x -> !x.cleared()).count();
                        long bursts = LogTap.since(mark).stream().filter(l -> l.matches(".*chain, ([2-9]|\\d\\d) warp\\(s\\) sent in one tick \\(Blink Charge bank.*")).count();
                        long nbTicks = noBlinkTicks(ctx) - nbBefore;
                        acted.merge(m, m.equals("noblink") ? nbTicks : bursts, Long::sum);
                        println(String.format(Locale.US, "FLOOR %s %d run %.1f s, rooms %d ticks, %d room(s), %d not cleared,"
                                + " %d bank burst(s), %d No Blink tick(s)", m, f, secs, roomTicks, rooms.size(), notCleared,
                                bursts, nbTicks));
                        // Floor 1 (1127-sim-ac-hypehops') has Temple and Cages give up on origin too ("a mob may have left the
                        // room", WORKQUEUE acsim-giveup-1203): up to those two are let through there.
                        if (secs < 0 || rooms.size() < 8 || notCleared > (f == 1 ? 2 : 0)) {
                            problems.add(m + " floor " + f + ": " + rooms.size() + " room line(s), " + notCleared
                                    + " not cleared");
                        }
                        times.computeIfAbsent(m + " " + f, k -> new ArrayList<>()).add(secs);
                        SimAutoClearSpeedTests.leave(ctx);
                    }
                }
            }
            for (String mode : List.of("blink", "noblink")) {
                if (acted.containsKey(mode) && acted.get(mode) == 0) {
                    problems.add(mode + " never acted (no " + (mode.equals("blink") ? "bank burst" : "No Blink tick") + ")");
                }
            }
            for (int f : floors) {
                Map<String, Double> med = new LinkedHashMap<>();
                for (String mode : modes) {
                    List<Double> t = times.get(mode.trim() + " " + f);
                    med.put(mode.trim(), t.stream().sorted().toList().get(t.size() / 2));
                }
                println("MEDIAN floor " + f + " " + med);
                slower(problems, f, med, "blink", "off");
                slower(problems, f, med, "noblink", "blink");
            }
        } finally {
            setMode(ctx, "off");
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private static void slower(List<String> problems, int floor, Map<String, Double> med, String fast, String slow) {
        if (med.containsKey(fast) && med.containsKey(slow) && med.get(fast) > med.get(slow) * NOISE) {
            problems.add(String.format(Locale.US, "floor %d: %s %.1f s is slower than %s %.1f s", floor, fast, med.get(fast),
                    slow, med.get(slow)));
        }
    }

    private static long noBlinkTicks(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall("com.killer560.hub.blink.BlinkCharge",
                "noBlinkTicks")).longValue());
    }

    /** Multi Warp for Auto Routes (Auto Clear's trips) off, Blink (Auto Charge, Charge Ticks 10) or No Blink. */
    static void setMode(ClientGameTestContext ctx, String mode) {
        ctx.runOnClient(mc -> {
            Object zp = ModUnderTest.config(ZP_CFG);
            Object blink = ModUnderTest.config(BLINK_CFG);
            boolean on = !mode.equals("off");
            ModUnderTest.set(zp, "setMultiWarps", on);
            ModUnderTest.call(zp, "setMultiWarpsForByName", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"AUTO_ROUTES", on});
            ModUnderTest.set(zp, "setNoBlink", mode.equals("noblink"));
            ModUnderTest.set(zp, "setAutoCharge", mode.equals("blink"));
            ModUnderTest.set(blink, "setChargeTicks", 10);
            ModUnderTest.set(blink, "setChatMessages", false);
            ModUnderTest.set(blink, "setEnabled", mode.equals("blink"));
        });
    }

    private static volatile boolean draining;
    private static boolean drainHooked;

    /** Keeps Auto Charge's bank from filling, as the mobs of a live dungeon do: a full bank sends every tick and holds no turn. */
    static void drain(ClientGameTestContext ctx, boolean on) {
        draining = on;
        if (!on || drainHooked) {
            return;
        }
        drainHooked = true;
        ctx.runOnClient(mc -> net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK.register(c -> {
            if (draining && (Integer) dev.testkit.gametest.mod.Mod.field("blink.BlinkCharge", "banked") > 5) {
                dev.testkit.gametest.mod.Mod.setField("blink.BlinkCharge", "banked", 1);
            }
        }));
    }

    /** Ticks Auto Charge has banked so far; -1 when it is not charging. */
    static long charged(ClientGameTestContext ctx) {
        String charge = "com.killer560.hub.blink.BlinkCharge";
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(charge, "autoCharging")
                ? ((Number) ModUnderTest.staticCall(charge, "bankedTotal")).longValue() : -1L);
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
