package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * stc-puzzles-1228: a sim F7 with Ice Fill pinned two cells from the Entrance with an open way, Autopilot Secret Then
 * Clear with Do Puzzles and Auto Ice Fill, no Auto Routes (so no secrets: the puzzle is all that may come before the clears).
 * <ul>
 *   <li>1228-sim-ap-stcpuzzles-on: Puzzles With Secrets on: Ice Fill is solved before any clear starts, then a clear starts.</li>
 *   <li>1228-sim-ap-stcpuzzles-off: off: the puzzle is planned with the clears, as before.</li>
 *   <li>1228-sim-ap-stcpuzzles-stuck: on, with a puzzle that never finishes (Auto Ice Fill is switched off as the trip starts): it is
 *   given up and a clear starts all the same.</li>
 * </ul>
 */
public class SimStcPuzzles1228Tests implements FabricClientGameTest {
    private static final String ON = "1228-sim-ap-stcpuzzles-on";
    private static final String OFF = "1228-sim-ap-stcpuzzles-off";
    private static final String STUCK = "1228-sim-ap-stcpuzzles-stuck";
    private static final String CFG = "autosecret.AutoSecretConfig";
    private static final String FILLED = "Sim ice fill: fill crossed";
    private static Object optimized;
    private static final Pattern CLEAR = Pattern.compile("\\[AutoSecret\\] .*clear .+ room\\(s\\) away\\) - Auto Clear");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> names = new ArrayList<>();
        for (String n : List.of(ON, OFF, STUCK)) {
            if (!Scenario.skip(n)) {
                names.add(n);
            }
        }
        if (names.isEmpty()) {
            return;
        }
        if (!Mod.isCheat()) {
            names.forEach(n -> Scenario.skipped(n, "the Autopilot is cheat build only"));
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            names.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        Object mode = ctx.computeOnClient(mc -> Mod.get(CFG, "getMode"));
        Object insta = ctx.computeOnClient(mc -> Mod.get(CFG, "isInstaClear"));
        optimized = ctx.computeOnClient(mc -> Mod.get("puzzlesolvers.IceFillSolverConfig", "isOptimizedPath"));
        List<String> failures = new ArrayList<>();
        try {
            for (String n : names) {
                floor(ctx, n, failures);
            }
        } finally {
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(renderBefore);
                Mod.set(CFG, "setMode", mode);
                Mod.set(CFG, "setInstaClear", insta);
                Mod.set(CFG, "setPuzzlesWithSecrets", false);
                Mod.set("puzzlesolvers.IceFillSolverConfig", "setOptimizedPath", optimized);
                Mod.call(Mod.cfg(CFG), "save");
            });
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static void floor(ClientGameTestContext ctx, String name, List<String> allFailures) {
        List<String> fails = new ArrayList<>();
        Map<Integer, String> pins = new HashMap<>();
        pins.put(0, "Entrance");
        pins.put(2, "Ice Fill");
        boolean ran = false;
        for (int attempt = 0; attempt < 24 && !ran; attempt++) {
            fails.clear();
            if (!SimAp1126Tests.build(ctx, name, pins, "floor E0 I2", fails)) {
                continue;
            }
            try {
                boolean open = ctx.computeOnClient(mc -> !((List<?>) ModUnderTest.staticCall(
                        "com.killer560.hub.autoclear.KeyRooms", "testRoomPath", new Class<?>[]{String.class, String.class},
                        new Object[]{"Entrance", "Ice Fill"})).isEmpty());
                if (open) {
                    ran = true;
                    body(ctx, name, fails);
                } else {
                    fails.add("no floor had an open way to Ice Fill");
                }
            } catch (Throwable th) {
                fails.add("threw: " + th);
                th.printStackTrace(System.out);
            } finally {
                SimAp1126Tests.cleanup(ctx);
            }
        }
        SimAp1126Tests.verdict(name, fails, allFailures);
    }

    private static void body(ClientGameTestContext ctx, String name, List<String> fails) {
        SimAp1126Tests.configure(ctx, false, false);
        boolean off = name.equals(OFF);
        boolean stuck = name.equals(STUCK);
        ctx.runOnClient(mc -> {
            Mod.set(CFG, "setIceFillFirst", false);
            Mod.set(CFG, "setInstaClear", false);
            Mod.set(CFG, "setMode", Mod.enumValue(CFG + "$Mode", "SECRET_THEN_CLEAR"));
            Mod.set(CFG, "setPuzzlesWithSecrets", !off);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", false);
        });
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        if (!SimAp1126Tests.start(ctx)) {
            fails.add("the Autopilot refused to start");
            return;
        }
        int puzzleAt = -1;
        int filledAt = -1;
        int clearAt = -1;
        boolean cut = false;
        for (int t = 0; t < 4 * 1200; t += 2) {
            ctx.waitTicks(2);
            List<String> log = LogTap.since(mark);
            for (int i = 0; i < log.size(); i++) {
                String l = log.get(i);
                puzzleAt = puzzleAt < 0 && l.contains("[AutoSecret] autopilot: puzzle Ice Fill (") ? i : puzzleAt;
                filledAt = filledAt < 0 && l.contains(FILLED) ? i : filledAt;
                clearAt = clearAt < 0 && CLEAR.matcher(l).find() ? i : clearAt;
            }
            if (stuck && !cut && puzzleAt >= 0) {
                // The puzzle that never finishes: its auto goes off as the trip to it starts.
                cut = true;
                ctx.runOnClient(mc -> ModUnderTest.set(
                        ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoIceFillEnabled", false));
            }
            boolean done = off ? t > 100 && log.stream().anyMatch(l -> l.contains("[Autopilot] tour: "))
                    : clearAt >= 0 && puzzleAt >= 0;
            if (done || !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autosecret.AutoSecretFeature", "isRunning"))) {
                break;
            }
        }
        List<String> log = LogTap.since(mark);
        String tour = log.stream().filter(l -> l.contains("[Autopilot] tour: ")).findFirst().orElse("no tour line");
        String seen = "puzzle at line " + puzzleAt + ", filled " + filledAt + ", first clear " + clearAt + " | " + tour;
        SimAp1126Tests.println(name, seen);
        if (off) {
            if (!tour.contains("Secret Then Clear: clears -") || !tour.contains("Ice Fill")
                    || log.stream().anyMatch(l -> l.contains("secrets and puzzles"))) {
                fails.add("off: the puzzle should be planned with the clears: " + seen);
            }
            return;
        }
        if (!tour.contains("secrets and puzzles")) {
            fails.add("the first tour is not the secrets and puzzles phase: " + seen);
        }
        if (puzzleAt < 0 || clearAt < 0 || clearAt < puzzleAt) {
            fails.add("the puzzle should start first and a clear after it: " + seen);
        }
        if (stuck && log.stream().noneMatch(l -> l.contains("[AutoSecret] puzzle Ice Fill: not finished in time"))) {
            fails.add("the stuck puzzle was never given up: " + seen);
        }
        if (stuck ? filledAt >= 0 : filledAt < 0 || clearAt < filledAt) {
            fails.add(stuck ? "the puzzle was not meant to finish: " + seen : "a clear started before the puzzle was done: " + seen);
        }
    }
}
