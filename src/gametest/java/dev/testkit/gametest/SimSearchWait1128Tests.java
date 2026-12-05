package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1128-sim-ac-searchwait</b> (mod rlfe-searchtime-1128, ledger item 3 of killer560's 11-27 11:18 PM run: 41 searched
 * trips, 1,303 ms, about 26 ticks standing while a trip's path was searched): a trip does not stand still waiting on its
 * search.
 * <p>
 * One Dungeon Autopilot run on 1118-sim-acbloodfirst's fixed F7 (the same floor for a branch and its base) from GO until the
 * blood door opens, so wither doors open in front of him as on Hypixel: every door (and every chunk that arrives) changes
 * blocks the floor graph has read, and the trip asked for right after it is the one that stood (his log: 87, 166 and 87 ms
 * for the three trips after his three doors, "exact heuristic no" on five more). A probe reads at the END of every tick
 * whether a trip's search is still out ({@code ClearExecutor.pathPending}): each such tick is a tick he stood waiting on
 * the planner. The trips' own log lines give each search's time from the press to the first warp's turn.
 * <p>
 * Asserts the run acted (doors opened, starred kills, at least {@link #MIN_SEARCHED} searched trips), that no trip waited
 * more than {@link #MAX_ONE} ticks on its search and that all of them together waited at most {@link #MAX_WAIT} ticks.
 * The run's length is printed for the before/after. Cheat build only (a SKIP row on a legit jar).
 * <p>
 * rlfe-searchtime-door-warm (11-28): he stands {@code testkit.searchWaitLobbyTicks} (100) in the floor before the run is
 * begun, as a player does before a run starts, and the floor graphs must log that they were worked out ahead of the closed
 * doors in that time or during the run. Measured on the second PC, three runs each: origin 46, 50, 50 ticks (longest 14-15,
 * every warm-up inside a trip's own search), the fix 20, 20, 23 (longest 7-8: one 3-warp trip the warm full graph plans
 * "near" after six fragile-hop replans, 317-385 ms). The bounds sit between the two. {@code -Dtestkit.searchWaitMap=true}
 * turns the Interactive Map on (his setup: its background warm-up runs on an origin jar too).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimSearchWait1128Tests implements FabricClientGameTest {

    private static final String NAME = "1128-sim-ac-searchwait";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    /** Searched trips the run must have, at least. */
    private static final int MIN_SEARCHED = 10;
    /** Ticks all searched trips together may end with their search still out. */
    private static final int MAX_WAIT = Integer.getInteger("testkit.searchWaitMax", 32);
    /** Milliseconds one searched trip may take from the press to its first warp (origin: a 3-warp near trip took 261-385). */
    private static final int MAX_TRIP_MS = Integer.getInteger("testkit.searchWaitTripMs", 150);
    /** Ticks one trip may wait on its search. */
    private static final int MAX_ONE = Integer.getInteger("testkit.searchWaitOne", 10);
    /** Ticks in the floor before the run is begun: the time a player stands in the entrance before a run starts. */
    private static final int LOBBY_TICKS = Integer.getInteger("testkit.searchWaitLobbyTicks", 100);
    /** His setup: the Interactive Map on as well (its background warm-up then runs on an origin jar too). */
    private static final boolean MAP_ON = Boolean.getBoolean("testkit.searchWaitMap");
    private static final Pattern RAN =Pattern.compile(
            "running (\\d+) warp\\(s\\) from .* - ([0-9.]+) ms from the press to the first warp's turn \\(queued ([0-9.]+) ms,"
                    + " searched (\\d+) ms\\)");

    private static boolean registered;
    private static Field pending;
    private static volatile boolean counting;
    private static int waitTicks;
    private static int openWait;
    private static int longestWait;
    private static int waits;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.runOnClient(mc -> install());
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        String before = System.getProperty("testkit.mobfloorCode", "");
        List<String> problems = new ArrayList<>();
        try {
            if (before.isBlank()) {
                System.setProperty("testkit.mobfloorCode", SimAcBloodFirst1118Tests.FIXED_FLOOR);
            }
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                throw new AssertionError("the floor did not load: " + problems);
            }
            problems.clear();
            body(ctx, problems);
        } finally {
            counting = false;
            if (before.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                    ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
            });
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private void body(ClientGameTestContext ctx, List<String> problems) {
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            Object solo = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        Object map = ctx.computeOnClient(mc -> ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"));
        boolean mapBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(map, "isInteractiveMapEnabledRaw",
                new Class<?>[0], new Object[0]));
        if (MAP_ON) {
            ctx.runOnClient(mc -> ModUnderTest.set(map, "setInteractiveMapEnabled", true));
        }
        try {
            run(ctx, problems);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(map, "setInteractiveMapEnabled", mapBefore));
        }
    }

    private void run(ClientGameTestContext ctx, List<String> problems) {
        long warmMark = LogTap.mark();
        ctx.waitTicks(LOBBY_TICKS);
        boolean ahead = false;
        boolean fullWarm = false;
        for (String l : LogTap.between(warmMark, LogTap.mark())) {
            fullWarm |= l.contains("[Path] floor graph warm:");
            ahead |= l.contains("[Path] floor graphs worked out ahead of the closed doors");
        }
        println("RESULT before GO, " + LOBBY_TICKS + " tick(s) in the floor: full floor graph " + (fullWarm ? "warm" : "NOT warm")
                + ", worked out ahead of the doors " + ahead + ", Interactive Map " + (MAP_ON ? "on" : "as set"));
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_RUN, "reset");
            ModUnderTest.staticCall(SIM_RUN, "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")});
        });
        ctx.waitTicks(2);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            waitTicks = 0;
            openWait = 0;
            longestWait = 0;
            waits = 0;
            counting = true;
            ModUnderTest.staticCall(AS, "startAutopilot");
        });
        int minutes = Integer.getInteger("testkit.searchWaitMinutes", 6);
        int goTick = -1;
        int tick = 0;
        int doors = 0;
        int kills = 0;
        boolean bloodOpen = false;
        boolean ran = false;
        List<String> slow = new ArrayList<>();
        int searched = 0;
        int direct = 0;
        int noHeuristic = 0;
        double pressMs = 0;
        int over50 = 0;
        double maxMs = 0;
        for (; tick < minutes * 1200 && !bloodOpen; tick++) {
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                break;
            }
            if (goTick < 0 && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "hasStarted"))) {
                goTick = tick;
            }
            boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
            ran |= running && goTick >= 0;
            long upTo = LogTap.mark();
            for (String l : LogTap.between(mark, upTo)) {
                if (l.contains("[AutoClear]") && l.contains(" is dead (")) {
                    kills++;
                } else if (l.contains("[AutoSecret] the ") && l.contains(" is open (")) {
                    doors++;
                } else if (l.contains("The BLOOD DOOR has been opened!")) {
                    bloodOpen = true;
                } else if (l.contains("exact heuristic no")) {
                    noHeuristic++;
                } else if (l.contains("[Path] running ") && l.contains("no search")) {
                    direct++;
                } else if (l.contains("waited") && l.contains("for the planner thread")) {
                    println("QUEUED tick " + tick + " " + l.substring(l.indexOf("[Path]")));
                } else if (l.contains("ms from the press to the first warp's turn")) {
                    Matcher m = RAN.matcher(l);
                    if (m.find()) {
                        searched++;
                        double ms = Double.parseDouble(m.group(2));
                        pressMs += ms;
                        maxMs = Math.max(maxMs, ms);
                        if (ms >= 50) {
                            over50++;
                        }
                        if (ms >= 25 && slow.size() < 40) {
                            slow.add(String.format(Locale.ROOT, "tick %d: %s warp(s) %.0f ms (queued %s, searched %s)", tick,
                                    m.group(1), ms, m.group(3), m.group(4)));
                        }
                    }
                }
            }
            for (String l : LogTap.between(mark, upTo)) {
                ahead |= l.contains("[Path] floor graphs worked out ahead of the closed doors");
            }
            mark = upTo;
            if (ran && !running) {
                break;
            }
        }
        counting = false;
        int runTicks = goTick < 0 ? -1 : tick - goTick;
        int[] w = ctx.computeOnClient(mc -> new int[]{waitTicks, longestWait, waits});
        println(String.format(Locale.ROOT, "RESULT search wait %d tick(s) over %d wait(s), longest %d; %d searched trip(s) %.0f ms"
                        + " from press to first warp in all, %d of 50 ms or more, %d trip(s) with no search, %d search(es)"
                        + " without the exact heuristic", w[0], w[2], w[1], searched, pressMs, over50, direct, noHeuristic));
        println("RESULT run " + runTicks + " tick(s) from GO to the blood door, " + doors + " door(s), " + kills
                + " starred kill(s), blood open " + bloodOpen);
        for (String s : slow) {
            println("SLOW " + s);
        }
        if (!bloodOpen || doors < 2 || kills < 3) {
            problems.add("the run did not act: blood open " + bloodOpen + ", " + doors + " door(s), " + kills + " starred kill(s)");
        }
        if (!ahead) {
            problems.add("the floor graphs were never worked out ahead of the closed doors");
        }
        if (searched < MIN_SEARCHED) {
            problems.add(searched + " searched trip(s), want at least " + MIN_SEARCHED);
        }
        if (maxMs > MAX_TRIP_MS) {
            problems.add(String.format(Locale.ROOT, "one trip took %.0f ms from the press to its first warp (%d allowed): its firm-up"
                    + " replans (ac-near-replan-1128) stood him still", maxMs, MAX_TRIP_MS));
        }
        if (w[1] > MAX_ONE) {
            problems.add("one trip stood " + w[1] + " tick(s) waiting on its search (" + MAX_ONE + " allowed)");
        }
        if (w[0] > MAX_WAIT) {
            problems.add("trips stood " + w[0] + " tick(s) in all waiting on their searches (" + MAX_WAIT + " allowed)");
        }
    }

    private static void install() {
        if (registered) {
            return;
        }
        try {
            pending = Class.forName(EXEC).getDeclaredField("pathPending");
            pending.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(NAME + ": " + e);
        }
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SimSearchWait1128Tests::probe);
    }

    /** END of each tick: a search still out is a tick he stood waiting on it. */
    private static void probe(Minecraft mc) {
        if (!counting || mc.player == null) {
            return;
        }
        boolean out;
        try {
            out = pending.getBoolean(null);
        } catch (IllegalAccessException e) {
            return;
        }
        if (out) {
            waitTicks++;
            if (openWait++ == 0) {
                waits++;
            }
            longestWait = Math.max(longestWait, openWait);
        } else {
            openWait = 0;
        }
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
