package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * <b>1127-sim-ac-hypehops</b> (mod autoclear-hype-hops-more-1127, killer560 2026-11-27: "it doesnt use the hype to go in
 * a direction enough right now which would save it alot of time in smaller congested spaces") - Auto Clear's room kill
 * plan may hop toward a group with a Wither Impact whose own blast reaches nothing yet (KillPlanner.HOP), then cast from
 * the landing, instead of an etherwarp trip, a swap and a cast; and a trip is priced by what trips planned at that many
 * warps really took.
 * <p>
 * 1020-sim-ac-speed's fifth floor (Hallway, Grass Ruin, Perch, Cages, Carpets, Painting, Silver Sword, Banners, Mossy,
 * Waterfall: the small rooms of his 11-27 Hyperion runs), the sim's live starred mobs, Auto Clear alone with the Hyperion
 * (1122-sim-ac-killplan's loadout). Asserts: the floor cleared, at least one plan hop went (the feature acted; a jar
 * without it has no counter), and the small rooms' room ticks and the floor's under what origin ab18187cb took.
 */
public class SimAcHypeHops1127Tests implements FabricClientGameTest {

    private static final String NAME = "1127-sim-ac-hypehops";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String CODE = "MC2:CxcIRW50cmFuY2UFTWluZXMLU2FyY29waGFndXMETG9ncwVGYWlyeQZUZW1wbGUFQmxvb2QISWNlIFBhdGgFTW9zc3kMSGlnaGVyIEJsYXplB0hhbGx3YXkITmV3IFRyYXAJV2F0ZXJmYWxsBktuaWdodA1DcmVlcGVyIEJlYW1zCkdyYXNzIFJ1aW4FUGVyY2gJT3Zlcmdyb3duBUNhZ2VzDFNpbHZlciBTd29yZAdDYXJwZXRzB0Jhbm5lcnMIUGFpbnRpbmcABAIBAAAABQEBAAAABgAAAAAADgEBAAAADQEBAAAAEAEBAAAAAAAAAAAAAAADAAAAAAABAAAAAAAADQEAAAAAEAEAAwMAAAAACAAAAAAABwEAAAAADwAAAAAADQEAAAAAEAEBAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAADQEAAAABAAAAAgMAAgMAAgMBAAAAFgABAAAAFwAAAAAADQEAAAAAEwEAAgMAAgMAAgMAAAAAAAAAAAAAAAAAAAAADQEAAAAAAAAAAgMAAgMAAgMAAAAACgMAAAAADAIAAAAADQEBAAAAEgAEAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAAABAAAAAQMAAAAACQIACQIACQIACQIACQIACQIACQIAAAAAFAMAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAABAAAAEQIBAAAACwEACwEACwEACwEACwEACwEACwEAAAAAFQE";
    /** The small rooms of the floor (his 11-27 log's congested rooms). */
    private static final Set<String> SMALL = Set.of("Hallway", "Grass Ruin", "Perch", "Cages", "Carpets", "Painting",
            "Silver Sword", "Banners", "Mossy", "Waterfall");
    /**
     * Origin ab18187cb on this floor, three runs on the second PC (26.3 cheat): small rooms 262/266/270 ticks, the floor
     * 377/386/382, trips priced 187/205/186 against 237/230/242 really taken (11-23% under). The sim's etherwarp lands in
     * ~2 ticks (Hypixel's in 4-5), so a hop's gain over a trip barely shows here: the rooms must be no slower than origin's
     * mean plus 3%, and the trips' price must be within 8% of what they took.
     */
    private static final int ORIGIN_SMALL = 266;
    private static final int ORIGIN_TOTAL = 382;
    private static final double SLACK = 1.03;
    private static final double PRICE_UNDER_MAX = 0.08;
    private static final java.util.regex.Pattern TRIP = java.util.regex.Pattern.compile(
            "\\[AutoClear\\] trip time: etherwarp .* - (\\d+) tick\\(s\\), \\d+ use\\(s\\) sent, priced ~(\\d+)$");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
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
        int hopsBefore = counter(ctx, "planHops");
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
        int hopsAfter = counter(ctx, "planHops");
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
        println("plan hops " + hopsBefore + " -> " + hopsAfter + ", plan moves " + movesBefore + " -> " + movesAfter
                + "; small rooms " + small + " ticks (origin " + ORIGIN_SMALL + "), floor " + total + " ticks (origin "
                + ORIGIN_TOTAL + ")");
        int[] price = tripPrices();
        double under = price[0] == 0 ? 1.0 : (price[0] - price[1]) / (double) price[0];
        println("trips " + price[2] + ": took " + price[0] + " ticks, priced " + price[1] + String.format(java.util.Locale.US,
                " (%.0f%% under)", under * 100));
        if (price[2] < 20 || under > PRICE_UNDER_MAX) {
            problems.add(String.format(java.util.Locale.US, "%d trips took %d ticks and were priced %d (%.0f%% under, want at"
                    + " most %.0f%%)", price[2], price[0], price[1], under * 100, PRICE_UNDER_MAX * 100));
        }
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (hopsBefore < 0 || hopsAfter <= hopsBefore) {
            problems.add("no hop toward a group went from a room plan (plan hops " + hopsBefore + " -> " + hopsAfter + ")");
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

    /** From this client's log after "floor start": {ticks taken, ticks priced, trips} of the in-room etherwarp trips. */
    private static int[] tripPrices() {
        int[] out = new int[3];
        java.nio.file.Path log = net.fabricmc.loader.api.FabricLoader.getInstance().getGameDir().resolve("logs/latest.log");
        boolean on = false;
        try {
            for (String line : java.nio.file.Files.readAllLines(log)) {
                if (line.contains("[" + NAME + "] floor start")) {
                    on = true;
                    out = new int[3];
                }
                java.util.regex.Matcher m;
                if (on && !line.contains("(failed)") && (m = TRIP.matcher(line)).find()) {
                    out[0] += Integer.parseInt(m.group(1));
                    out[1] += Integer.parseInt(m.group(2));
                    out[2]++;
                }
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
