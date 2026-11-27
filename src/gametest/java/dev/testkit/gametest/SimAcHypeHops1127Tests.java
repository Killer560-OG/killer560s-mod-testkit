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
    /** Origin ab18187cb on this floor (26.3 cheat): the small rooms' room ticks and the floor's. The branch must beat both. */
    private static final int ORIGIN_SMALL = Integer.getInteger("testkit.hypehopsOriginSmall", 100000);
    private static final int ORIGIN_TOTAL = Integer.getInteger("testkit.hypehopsOriginTotal", 100000);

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
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        if (hopsBefore < 0 || hopsAfter <= hopsBefore) {
            problems.add("no hop toward a group went from a room plan (plan hops " + hopsBefore + " -> " + hopsAfter + ")");
        }
        if (small >= ORIGIN_SMALL) {
            problems.add("the small rooms took " + small + " ticks, not under origin's " + ORIGIN_SMALL);
        }
        if (total >= ORIGIN_TOTAL) {
            problems.add("the floor's rooms took " + total + " ticks, not under origin's " + ORIGIN_TOTAL);
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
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
