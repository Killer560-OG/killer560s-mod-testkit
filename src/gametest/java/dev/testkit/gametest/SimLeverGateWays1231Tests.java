package dev.testkit.gametest;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/**
 * Routes through rooms whose lever drops a gate in the next warps' way: in Bridges and Logs the way past the gate is
 * quicker than standing in front of it, in Grass Ruin the saved warps are and stay the choice. In Pressure Plates the
 * warp follows a chest click: the breaker use that pairs the click must not queue behind the chest's held close.
 */
public class SimLeverGateWays1231Tests implements FabricClientGameTest {

    private static final String BASE = "1231-sim-levergate-";
    private static final String FIXTURE = "/testkit-fixtures/lever-gate-1231.json";
    private static final Pattern STOP = Pattern.compile("stop called: reason=(.*?) by=.*run=(\\d+) tick\\(s\\) next=(\\d+)/(\\d+)");
    private static final int RUNS = 3;
    /** Here the way round the wall, planned as the room is entered, beats digging past the gate. */
    private static final String NO_DIG = "Grass Ruin";
    private static final String PAIRED = "Pressure Plates";
    /** The most ticks the middle one of the runs may take. */
    private static final Map<String, Integer> MOST = new LinkedHashMap<>();

    static {
        MOST.put("Bridges", 46);
        MOST.put("Logs", 20);
        MOST.put(NO_DIG, 37);
        MOST.put(PAIRED, 72);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rooms = MOST.keySet().stream().filter(r -> !Scenario.skip(name(r))).toList();
        if (System.getProperty("testkit.scenario", "").isBlank() || rooms.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        SimMapTests.copyRoomsForOthers();
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        String before = SimAutoRoutesTests.room;
        SimRouteSetup.settings(ctx);
        try {
            for (String room : rooms) {
                Report.caseStarted(name(room));
                List<String> failures = new ArrayList<>();
                StringBuilder facts = new StringBuilder();
                try {
                    room(ctx, room, failures, facts);
                } catch (Throwable t) {
                    failures.add("threw: " + t);
                    t.printStackTrace(System.out);
                }
                String text = String.join("; ", failures) + " | " + facts;
                System.out.println("[" + name(room) + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
                Report.caseFinished(name(room), failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
                SuiteVerdict.finished(name(room));
            }
        } finally {
            SimRouteSetup.restore(ctx);
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.room = before;
            SimMobFloorTests.leave(ctx);
        }
    }

    private static String name(String room) {
        return BASE + room.toLowerCase(java.util.Locale.ROOT).replace(" ", "");
    }

    private static void room(ClientGameTestContext ctx, String room, List<String> failures, StringBuilder facts) throws Exception {
        SimAutoRoutesTests.room = room;
        JsonObject spec = null;
        try (var in = SimLeverGateWays1231Tests.class.getResourceAsStream(FIXTURE)) {
            for (JsonElement e : JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("rooms")) {
                spec = e.getAsJsonObject().get("room").getAsString().equals(room) ? e.getAsJsonObject() : spec;
            }
        }
        List<Integer> ticks = new ArrayList<>();
        int taken = 0;
        int digs = 0;
        int saw = 0;
        int leaves = 0;
        for (int run = 0; run < RUNS; run++) {
            List<JsonObject> nodes = new ArrayList<>();
            spec.getAsJsonArray("nodes").forEach(n -> nodes.add(n.getAsJsonObject()));
            aura(ctx, false);   // the sim spawn can be in reach of a secret
            SimAutoRoutesTests.resetRoutes(ctx);
            SimAutoRoutesTests.buildRoom(ctx, run * 90);
            SimRouteSetup.noMimic(ctx);
            SimMobFloorTests.giveItems(ctx, "HYPERION", "ASPECT_OF_THE_VOID", "BAT_WAND", "SUPERBOOM_TNT", "ENDER_PEARL", "DUNGEONBREAKER");
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteRunMemory", "reset"));
            ctx.waitTicks(100);
            SimRouteSetup.settings(ctx);
            aura(ctx, false);
            SimAutoRoutesTests.writeRoute(ctx, nodes);
            int found = found(ctx);
            int ways = ways(ctx, -1);
            int dug = ways(ctx, 1);
            SimRouteSetup.batsThere(ctx);
            SimRouteSetup.secretsThere(ctx);
            ctx.waitTicks(3);
            long m = LogTap.mark();
            aura(ctx, true);
            JsonObject at = nodes.get(0);
            SimAutoRoutesTests.tpRelY(ctx, at.get("x").getAsDouble(), at.get("y").getAsDouble(), at.get("z").getAsDouble(),
                    at.get("yaw").getAsFloat(), at.get("pitch").getAsFloat());
            Matcher stop = null;
            for (int t = 0; t < 500 && stop == null; t++) {
                SimRouteSetup.batsThere(ctx);
                ctx.waitTicks(1);
                for (String l : LogTap.since(m)) {
                    Matcher s = STOP.matcher(l);
                    stop = s.find() ? s : stop;
                }
            }
            // The route is over on its landing; the last secret may still be on its way.
            for (int t = 0; t < 40 && found(ctx) - found < spec.get("secrets").getAsInt(); t++) {
                ctx.waitTicks(1);
            }
            int got = found(ctx) - found;
            int took = ways(ctx, -1) - ways;
            digs += ways(ctx, 1) - dug;
            taken += took > 0 ? 1 : 0;
            saw += LogTap.since(m).stream().anyMatch(l -> l.contains("[RoutePlan] past the falling gate")) ? 1 : 0;
            leaves += LogTap.since(m).stream().anyMatch(l -> l.contains("[RoutePlan] past the falling gate, rest: the rest")) ? 1 : 0;
            facts.append("run ").append(run).append(": ").append(stop == null ? "never ended" : stop.group(2) + " ticks, ended by " + stop.group(1))
                    .append(", ").append(got).append(" secret(s), ").append(took).append(" way(s) past the gate. ");
            if (stop == null || !"null".equals(stop.group(1)) || got < spec.get("secrets").getAsInt()) {
                failures.add("run " + run + " did not finish the route");
            } else {
                ticks.add(Integer.parseInt(stop.group(2)));
            }
            for (String l : LogTap.since(m)) {
                if (l.contains("[AutoRoutes]") || l.contains("[RoutePlan]") || l.contains("[Correction]")) {
                    System.out.println("  " + name(room) + " " + l);
                }
            }
            SimAutoRoutesTests.stopRoute(ctx);
        }
        ticks.sort(null);
        int most = MOST.get(room);
        if (room.equals(NO_DIG)) {
            // Doing the rest first would warp off the route's end before its chest, which no node waits for, is taken.
            if (leaves > 0) {
                failures.add(leaves + " run(s) offered the rest of the route first, which leaves the last chest behind");
            }
            if (digs > 0 || saw == 0) {
                failures.add("going round the wall is the quickest here: " + digs + " dig(s), " + saw + " run(s) priced a way");
            }
            if (ticks.isEmpty() || ticks.get(ticks.size() / 2) > most) {
                failures.add("ticks " + ticks + ", want the middle at most " + most);
            }
        } else if (ticks.isEmpty() || ticks.get(ticks.size() / 2) > most || taken < ticks.size() && !room.equals(PAIRED)) {
            failures.add("ticks " + ticks + ", want the middle at most " + most + "; a way past the gate taken in " + taken + " run(s)");
        }
    }

    private static void aura(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig"),
                "setSecretAuraEnabled", on));
    }

    /** Ways past a gate taken so far, of one kind (1: digs) or of all (-1); 0 on a jar that knows none. */
    private static int ways(ClientGameTestContext ctx, int kind) {
        return ctx.computeOnClient(mc -> {
            try {
                int[] taken = (int[]) Class.forName("com.killer560.hub.autoroutes.RouteExecutor")
                        .getMethod("gateWaysTaken").invoke(null);
                return kind < 0 ? java.util.stream.IntStream.of(taken).sum() : taken[kind];
            } catch (ReflectiveOperationException e) {
                return 0;
            }
        });
    }

    private static int found(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimScore", "secretsFound"));
    }
}
