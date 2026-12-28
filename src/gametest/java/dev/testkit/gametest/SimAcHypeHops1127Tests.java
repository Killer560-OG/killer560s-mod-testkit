package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * <b>1127-sim-ac-hypehops</b> (mod autoclear-hype-hops-more-1127, killer560 2026-11-27: "it doesnt use the hype to go in
 * a direction enough right now which would save it alot of time in smaller congested spaces") - Auto Clear prices an
 * etherwarp trip by the warps it is planned at AND how far it goes (livemap/autoclear/TripPrice), so every hop-vs-trip,
 * walk-vs-trip and room plan choice weighs a trip at its real time. (A room plan hop that replaces a trip outright, a
 * dash and the cast from its landing, was built and dropped in fix2: on this floor and
 * 1020-sim-ac-speed's six it never once beat the trip it would replace, and offered inside the plan search it made the
 * plans worse, 1127b/c.)
 * <p>
 * 1020-sim-ac-speed's fifth floor (Hallway, Grass Ruin, Perch, Cages, Carpets, Painting, Silver Sword, Banners, Mossy,
 * Waterfall: the small rooms of his 11-27 Hyperion runs), the sim's live starred mobs, Auto Clear alone with the Hyperion
 * (1122-sim-ac-killplan's loadout). Asserts: the floor cleared, a trip's price within 2.5 ticks of what it took on average
 * (a price learned from the run's own first trips was 15-18 off), and the small rooms' room ticks and the floor's no slower
 * than origin's.
 */
public class SimAcHypeHops1127Tests implements FabricClientGameTest {

    private static final String NAME = "1127-sim-ac-hypehops";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    static final String CODE = "MC2:CxcIRW50cmFuY2UFTWluZXMLU2FyY29waGFndXMETG9ncwVGYWlyeQZUZW1wbGUFQmxvb2QISWNlIFBhdGgFTW9zc3kMSGlnaGVyIEJsYXplB0hhbGx3YXkITmV3IFRyYXAJV2F0ZXJmYWxsBktuaWdodA1DcmVlcGVyIEJlYW1zCkdyYXNzIFJ1aW4FUGVyY2gJT3Zlcmdyb3duBUNhZ2VzDFNpbHZlciBTd29yZAdDYXJwZXRzB0Jhbm5lcnMIUGFpbnRpbmcABAIBAAAABQEBAAAABgAAAAAADgEBAAAADQEBAAAAEAEBAAAAAAAAAAAAAAADAAAAAAABAAAAAAAADQEAAAAAEAEAAwMAAAAACAAAAAAABwEAAAAADwAAAAAADQEAAAAAEAEBAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAADQEAAAABAAAAAgMAAgMAAgMBAAAAFgABAAAAFwAAAAAADQEAAAAAEwEAAgMAAgMAAgMAAAAAAAAAAAAAAAAAAAAADQEAAAAAAAAAAgMAAgMAAgMAAAAACgMAAAAADAIAAAAADQEBAAAAEgAEAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAQMAAAAACQIACQIACQIACQIACQIACQIACQIAAAAAFAMAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAABAAAAEQIBAAAACwEACwEACwEACwEACwEACwEACwEAAAAAFQE";
    /** The small rooms of the floor (his 11-27 log's congested rooms). */
    private static final Set<String> SMALL = Set.of("Hallway", "Grass Ruin", "Perch", "Cages", "Carpets", "Painting",
            "Silver Sword", "Banners", "Mossy", "Waterfall");
    /**
     * Origin 072135d36 on this floor, two runs on the second PC (26.3 cheat): small rooms 487/486 ticks, the floor
     * 644/641. (ab18187cb took 377-386: f08924863's way-out wait added the rest; when that is fixed these numbers come
     * down.) The sim answers a use in the server tick that reads it, Hypixel ~1.4 ticks later (the network), the same for
     * an etherwarp and a Wither Impact, so hop and trip compare as on Hypixel. The rooms must be no slower than origin's
     * mean plus 3%.
     */
    private static final int ORIGIN_SMALL = 487;
    private static final int ORIGIN_TOTAL = 643;
    private static final double SLACK = 1.03;
    /** Ticks a trip's price may be off on average. Per trip, not as a sum: 2 ticks priced 47 and 88 priced 1 cancel out in a sum. */
    private static final double PRICE_OFF_MAX = 2.5;
    private static final java.util.regex.Pattern TRIP = java.util.regex.Pattern.compile(
            "\\[AutoClear\\] trip time: etherwarp .* - (\\d+) tick\\(s\\), \\d+ use\\(s\\) sent, priced ~(\\d+)$");
    /** A trip's path search, its wait for the planner thread included. Not counted: a loaded PC makes one take a second or more. */
    private static final java.util.regex.Pattern SEARCH = java.util.regex.Pattern.compile(
            "ms from the press to the first warp's turn \\(queued ([\\d.]+) ms, searched ([\\d.]+) ms");

    /** A legit jar has no Auto Clear: asserts that and prints PASS; true = the case is done (hopclick-merge-1203). */
    static boolean legitGate(ClientGameTestContext ctx, String name) {
        if (Ap3Crystal1109Cases.cheatBuild()) {
            return false;
        }
        if ((Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "isAvailable"))) {
            throw new AssertionError("Auto Clear is available on a legit jar");
        }
        System.out.println("[" + name + "] PASS (legit jar: Auto Clear is not available)");
        return true;
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            // A legit jar: Auto Clear, and so its trip prices, is cheat-only and must not be available there.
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
                {"testkit.acsMinutes", "4"}};
        String[] old = new String[props.length];
        for (int i = 0; i < props.length; i++) {
            old[i] = System.getProperty(props[i][0]);
            System.setProperty(props[i][0], props[i][1]);
        }
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        println("floor start");
        int movesBefore = counter(ctx, "killPlanMoves");
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        try {
            println("SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, CODE, rooms, problems));
        } finally {
            SimAutoClearSpeedTests.leave(ctx);
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        int movesAfter = counter(ctx, "killPlanMoves");
        int small = 0;
        int total = 0;
        for (SimAutoClearSpeedTests.RoomTime r : rooms) {
            total += r.ticks();
            if (SMALL.contains(r.room())) {
                small += r.ticks();
            }
            println("room " + r.room() + ": " + r.ticks() + " ticks, " + r.trips() + " trip(s), " + r.uses() + " use(s), "
                    + r.kills() + " kill(s), " + r.how());
        }
        println("plan moves " + movesBefore + " -> " + movesAfter
                + "; small rooms " + small + " ticks (origin " + ORIGIN_SMALL + "), floor " + total + " ticks (origin "
                + ORIGIN_TOTAL + ")");
        int[] price = tripPrices();
        double off = price[2] == 0 ? Double.MAX_VALUE : price[3] / (double) price[2];
        String trips = String.format(java.util.Locale.US, "%d trips took %d ticks without their path searches and were priced"
                + " %d, off by %.1f ticks a trip", price[2], price[0], price[1], off);
        println(trips);
        if (price[2] < 20 || off > PRICE_OFF_MAX) {
            problems.add(trips + ", want 20 trips or more and at most " + PRICE_OFF_MAX);
        }
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (small > ORIGIN_SMALL * SLACK) {
            problems.add("the small rooms took " + small + " ticks, over origin's " + ORIGIN_SMALL + " + 3%");
        }
        if (total > ORIGIN_TOTAL * SLACK) {
            problems.add("the floor's rooms took " + total + " ticks, over origin's " + ORIGIN_TOTAL + " + 3%");
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    /** From this client's log after "floor start": {ticks taken, ticks priced, trips, ticks off} of the in-room etherwarp trips. */
    private static int[] tripPrices() {
        int[] out = new int[4];
        double searchMs = 0;
        java.nio.file.Path log = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
        boolean on = false;
        try {
            for (String line : java.nio.file.Files.readAllLines(log)) {
                if (line.contains("[" + NAME + "] floor start")) {
                    on = true;
                    out = new int[4];
                }
                java.util.regex.Matcher m = SEARCH.matcher(line);
                if (m.find()) {
                    searchMs += Double.parseDouble(m.group(1)) + Double.parseDouble(m.group(2));
                }
                if (!line.contains("[AutoClear] trip time:")) {
                    continue;
                }
                if (on && !line.contains("(failed)") && (m = TRIP.matcher(line)).find()) {
                    int took = Integer.parseInt(m.group(1));
                    took -= (int) Math.min(took, searchMs / 50);
                    int priced = Integer.parseInt(m.group(2));
                    out[0] += took;
                    out[1] += priced;
                    out[2]++;
                    out[3] += Math.abs(priced - took);
                }
                searchMs = 0;
            }
        } catch (java.io.IOException e) {
            println("could not read " + log + ": " + e);
        }
        return out;
    }

    private static int counter(ClientGameTestContext ctx, String method) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, method);
            } catch (RuntimeException | Error e) {
                return -1;   // a jar without it
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
