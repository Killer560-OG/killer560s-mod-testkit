package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1202-sim-ac-spawntrip</b> (mod ac-roompredict-1202, killer560 2026-12-02: go to the exact spot a far room's mobs spawn at
 * by default, without having seen them) - 1122-sim-ac-killplan's fixed floor and Hyperion loadout, one starred mob a tile, so
 * many spawn spots are empty when he gets there.
 * <p>
 * Asserts: a trip went to spawn spots with no mob of the room in sight (AutoClearFeature.spawnTrips, and its log line), every
 * room with such a trip was cleared with a kill (seen mobs took over, empty spots were dropped), no room had two, and the
 * whole floor was cleared. A room with no spawn data must still get its tile trip if it had a blind trip at all; the count of
 * those is printed, not asserted. The entity distance option is at its lowest, so the integrated server tracks mobs to about
 * 64 blocks and a far room's are really not there. FIRST KILL lines give, per room, the ticks from his entry and from Auto
 * Clear's pick to the first starred death (a jar without the feature prints them too and then fails). The sim puts its mobs ON the known spots, so this is no measure of the gain on Hypixel.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSpawnTrip1202Tests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-ac-spawntrip";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String CODE = "MC2:CxYIRW50cmFuY2UHQnV0dG9ucwVGbGFncwVGYWlyeQhNdXNocm9vbQdBcmNod2F5BUJsb29kBVN0ZXBzCE5ldyBUcmFwDUNyZWVwZXIgQmVhbXMGTXVzZXVtB0JyaWRnZXMFQ3J5cHQNVGVsZXBvcnQgTWF6ZQRRdWl6A0RpcAdSYWNjb29uBldpemFyZAlPdmVyZ3Jvd24GQ2hhaW5zBENlbGwOUmFyZSBPdmVyZ3Jvd24ACQIAAAAABQEBAAAABgEDAAAABwAAAAAAEQMBAAAAEAIBAAAAAAABAAAAAAAABgEAAAAAAAAAAAABAAAAAAABAAAACAEAAAAABAAAAAAABgEAAAAADwMAAAAAFAEAAAAADQEBAAAAAAABAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAADQEAAwMAAwMAAwMBAAAACgMAAAAADAAADAAADAABAAAADQEAAwMAAwMAAwMAAAAAAAAAAAABAAAAAAAAAAAAAAABAAAAAwMAAwMAAwMBAAAACwIACwIACwIAAAAAFgABAAAAEwABAAAAAAAAAAAAAAAACwIACwIACwIAAAAAAAAAAAABAAAAAgAAAgAAAgAAAAAACwIACwIACwIBAAAADgMAAAAAFQEAAgAAAgAAAgAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAgAAAgAAAgAEAAAAAQIAAAAAEgIAEgIAEgIAEgIAEgI";
    private static final Pattern PICK = Pattern.compile("\\[AutoClear\\] next room (.+?) \\((?:on|off) the");
    private static final Pattern ENTER = Pattern.compile("\\[MapLayout\\] current room .* \\((.+)\\) at ");
    private static final Pattern DEAD = Pattern.compile("\\[AutoClear\\] .+ in (.+) is dead \\(\\d+ starred");
    /** Room: tick of the pick, of the first entry after it, of the first death after it (-1 none). Client thread. */
    private static final Map<String, int[]> TIMES = new LinkedHashMap<>();
    private static final List<String> LINES = new ArrayList<>();
    private static boolean probing;
    private static boolean registered;
    private static long read;
    private static int tick;

    /** Drains the log once a client tick, so every line has its tick (the ring drops lines on a long run). */
    private static void probe() {
        if (!probing) {
            return;
        }
        tick++;
        long m = LogTap.mark();
        for (String l : LogTap.since(read)) {
            Matcher p = PICK.matcher(l);
            Matcher e = ENTER.matcher(l);
            Matcher d = DEAD.matcher(l);
            if (p.find()) {
                TIMES.putIfAbsent(p.group(1), new int[]{tick, -1, -1});
            } else if (e.find()) {
                first(e.group(1), 1);
            } else if (d.find()) {
                first(d.group(1), 2);
            } else if (l.contains("[AutoClear] trip to room")) {
                LINES.add(l);
            }
        }
        read = m;
    }

    private static void first(String room, int i) {
        int[] t = TIMES.get(room);
        if (t != null && t[i] < 0) {
            t[i] = tick;
        }
    }

    private static final Pattern SPAWN = Pattern.compile("\\[AutoClear\\] trip to room (.+): (\\d+) spawn spot\\(s\\), no mob in sight");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (SimAcHypeHops1127Tests.legitGate(ctx, NAME)) {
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
        String[][] props = {{"testkit.acsHype", "true"}, {"testkit.acsHypeWeapon", "true"}, {"testkit.acsMobs", System.getProperty("testkit.acsMobs", "1")},
                {"testkit.acsMinutes", "4"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        int movesBefore = moves(ctx);
        double entityBefore = ctx.computeOnClient(mc -> mc.options.entityDistanceScaling().get());
        ctx.runOnClient(mc -> {
            mc.options.entityDistanceScaling().set(0.5);
            TIMES.clear();
            LINES.clear();
            tick = 0;
            read = LogTap.mark();
            probing = true;
            if (!registered) {
                registered = true;
                ClientTickEvents.END_CLIENT_TICK.register(c -> probe());
            }
        });
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        try {
            println("SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, CODE, rooms, problems));
        } finally {
            ctx.runOnClient(mc -> {
                probe();
                probing = false;
            });
            SimAutoClearSpeedTests.leave(ctx);
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(renderBefore);
                mc.options.entityDistanceScaling().set(entityBefore);
            });
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        int movesAfter = moves(ctx);
        List<String> went = new ArrayList<>();
        int tileTrips = 0;
        for (String l : LINES) {
            Matcher m = SPAWN.matcher(l);
            if (m.find()) {
                went.add(m.group(1));
                println("spawn trip: " + l.replaceAll("^.*\\[AutoClear\\] ", ""));
            } else if (l.contains("[AutoClear] trip to room") && l.contains("(tile")) {
                tileTrips++;
                println("tile trip: " + l.replaceAll("^.*\\[AutoClear\\] ", ""));
            }
        }
        TIMES.forEach((r, t) -> println("FIRST KILL " + r + ": entry to kill " + (t[1] < 0 || t[2] < 0 ? "none" : t[2] - t[1])
                + ", pick to kill " + (t[2] < 0 ? "none" : t[2] - t[0]) + ", " + (went.contains(r) ? "spawn trip" : "other")));
        println("spawn trips " + went.size() + ", tile trips " + tileTrips);
        println("spawn trip counter: " + movesBefore + " -> " + movesAfter);
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        for (String r : went) {
            SimAutoClearSpeedTests.RoomTime t = rooms.stream().filter(x -> x.room().equals(r)).findFirst().orElse(null);
            if (t == null || !t.cleared() || t.kills() < 1) {
                problems.add(r + " had a spawn spot trip and was not cleared with a kill: " + t);
            }
            if (went.stream().filter(r::equals).count() > 1) {
                problems.add(r + " had more than one spawn spot trip");
            }
        }
        if (went.size() != movesAfter - movesBefore) {
            problems.add("the counter and the log disagree: " + (movesAfter - movesBefore) + " and " + went.size());
        }
        if (movesBefore < 0 || movesAfter <= movesBefore) {
            problems.add("no trip ever went to spawn spots (counter " + movesBefore + " -> " + movesAfter + ")");
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    private static int moves(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, "spawnTrips");
            } catch (RuntimeException | Error e) {
                return -1;   // a jar without spawn spot trips
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
