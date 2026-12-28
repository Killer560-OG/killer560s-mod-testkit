package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Dungeons Autopilot room choice, mod ap-roompick-1130 (his 11-30 runs). The 1126-sim-ap-witherdoor-puzzle floor: a sim F7,
 * Entrance at cell 0 and Ice Fill at 1, the door into Ice Fill made a shut wither door, Autopilot Solo with Do Puzzles and
 * Auto Ice Fill, a Wither Key given at the start.
 * <ul>
 *   <li>1130-sim-ap-opened-door-next: the door is picked for Ice Fill and opened, and the first room picked after it is
 *   Ice Fill (his R2: door 39 opened for Creeper Beams, then the tour went back across the map and did Beams last).</li>
 *   <li>1130-sim-ap-door-revive: the first three trips to that door fail (AutoSecretFeature.failDoorTripsForTest), so it is
 *   given up; the Autopilot must not stop "over to you" while Ice Fill is still behind it: it takes the door back, opens
 *   it and solves Ice Fill (his R5: door 27 given up, three rooms behind it, the run stopped).</li>
 *   <li>1227-sim-ap-keyorder: three fixed floors as generated, no key given. Until the first key room is cleared, no tour has a room
 *   behind its shut wither door before it, and at least one tour has such a room at all.</li>
 * </ul>
 */
public class SimApRoomPick1130Tests implements FabricClientGameTest {

    private static final String NEXT = "1130-sim-ap-opened-door-next";
    private static final String REVIVE = "1130-sim-ap-door-revive";
    private static final String KEYS = "1227-sim-ap-keyorder";
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String FILLED = "Sim ice fill: fill crossed";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        boolean next = !Scenario.skip(NEXT);
        boolean revive = !Scenario.skip(REVIVE);
        boolean keys = !Scenario.skip(KEYS);
        if (!next && !revive && !keys) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            for (String n : List.of(NEXT, REVIVE, KEYS)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "the Autopilot is cheat build only");
            }
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            for (String n : List.of(NEXT, REVIVE, KEYS)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "needs real room captures and room database");
            }
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        List<String> failures = new ArrayList<>();
        try {
            if (next) {
                one(ctx, NEXT, 0, failures);
            }
            if (revive) {
                one(ctx, REVIVE, 3, failures);
            }
            if (keys) {
                keyOrder(ctx, failures);
            }
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            failTrips(ctx, 0);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    private static final String OTHER_DOOR = "another door took the failed trips: ";

    private static void keyOrder(ClientGameTestContext ctx, List<String> allFailures) {
        List<String> fails = new ArrayList<>();
        int[] seen = new int[2];
        for (String code : List.of(SimAcBloodFirst1118Tests.FIXED_FLOOR, InstaClearTests.LIVE_FLOOR_CODE, SimAcGiveUp1127Tests.CODE)) {
            System.setProperty("testkit.mobfloorCode", code);
            List<String> problems = new ArrayList<>();
            try {
                SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
                if (ctx.computeOnClient(mc -> mc.level == null)) {
                    fails.add("a floor did not load: " + problems);
                    continue;
                }
                keyFloor(ctx, seen, fails);
            } catch (Throwable th) {
                fails.add("threw: " + th);
                th.printStackTrace(System.out);
            } finally {
                SimAp1126Tests.cleanup(ctx);
            }
        }
        SimAp1126Tests.println(KEYS, seen[0] + " tour(s) with a room behind the first shut door, " + seen[1] + " had one before its key room");
        if (seen[0] == 0) {
            fails.add("no tour had a room behind a shut wither door: nothing was judged");
        }
        if (seen[1] > 0) {
            fails.add(seen[1] + " of " + seen[0] + " tour(s) go behind the door before the room that drops its key");
        }
        SimAp1126Tests.verdict(KEYS, fails, allFailures);
    }

    /** Wither guards the Entrance has an open way to. */
    private static List<String> openGuards(Minecraft mc) {
        List<String> out = new ArrayList<>();
        for (Object g : (List<?>) ModUnderTest.staticCall(KEY_ROOMS, "testGuards")) {
            String[] p = String.valueOf(g).split("\\|");
            if (p[2].equals("wither") && !openWay(p[0]).isEmpty()) {
                out.add(p[0]);
            }
        }
        return out;
    }

    private static List<?> openWay(String room) {
        return (List<?>) ModUnderTest.staticCall(KEY_ROOMS, "testRoomPath", new Class<?>[]{String.class, String.class}, new Object[]{"Entrance", room});
    }

    private static void keyFloor(ClientGameTestContext ctx, int[] seen, List<String> fails) {
        SimAp1126Tests.configure(ctx, false, false);
        List<String> guards = ctx.computeOnClient(SimApRoomPick1130Tests::openGuards);
        SimAp1126Tests.println(KEYS, "first key room(s): " + guards);
        if (guards.size() != 1) {
            return;
        }
        String key = guards.get(0);
        long mark = LogTap.mark();
        if (!SimAp1126Tests.start(ctx)) {
            fails.add("the Autopilot refused to start");
            return;
        }
        int read = 0;
        for (int t = 0; t < 1200; t++) {
            ctx.waitTicks(1);
            if (!ctx.computeOnClient(mc -> mc.level != null && openGuards(mc).equals(guards)
                    && (Integer) ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys", "witherKeys") <= 0)) {
                break;
            }
            List<String> log = LogTap.since(mark);
            for (; read < log.size(); read++) {
                String l = log.get(read);
                int at = l.indexOf("[Autopilot] tour: ");
                if (at < 0) {
                    continue;
                }
                List<String> tour = List.of(l.substring(at + 18).split(" \\| ")[0].split(" > "));
                List<String> behind = ctx.computeOnClient(mc -> tour.stream().filter(r -> !r.contains("#") && openWay(r).isEmpty()).toList());
                if (behind.isEmpty() || !tour.contains(key)) {
                    continue;
                }
                seen[0]++;
                if (tour.indexOf(behind.get(0)) < tour.indexOf(key)) {
                    seen[1]++;
                    SimAp1126Tests.println(KEYS, "key room " + key + ", behind its door " + behind + ": " + String.join(" > ", tour));
                }
            }
        }
    }

    private static void one(ClientGameTestContext ctx, String name, int failedTrips, List<String> allFailures) {
        List<String> fails = new ArrayList<>();
        // The floor is random: the failed trips can land on another wither door on the way, and nothing is judged then.
        for (int floor = 0; floor < 3; floor++) {
            fails.clear();
            floor(ctx, name, failedTrips, fails);
            if (fails.stream().noneMatch(f -> f.startsWith(OTHER_DOOR))) {
                break;
            }
            SimAp1126Tests.println(name, "floor " + (floor + 1) + " judged nothing: " + fails);
        }
        SimAp1126Tests.verdict(name, fails, allFailures);
    }

    private static void floor(ClientGameTestContext ctx, String name, int failedTrips, List<String> fails) {
        Map<Integer, String> pins = new HashMap<>();
        pins.put(0, "Entrance");
        pins.put(1, "Ice Fill");
        String tag = "floor E0 I1";
        if (SimAp1126Tests.build(ctx, name, pins, tag, fails)) {
            try {
                body(ctx, name, failedTrips, tag, fails);
            } catch (Throwable th) {
                fails.add("threw: " + th);
                th.printStackTrace(System.out);
            } finally {
                failTrips(ctx, 0);
                SimAp1126Tests.cleanup(ctx);
            }
        }
    }

    private static void body(ClientGameTestContext ctx, String name, int failedTrips, String tag, List<String> fails) {
        int witherDoor = ctx.computeOnClient(SimAp1126Tests::doorIntoIceFill);
        if (witherDoor < 0) {
            fails.add(tag + ": no door into Ice Fill on the map");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, witherDoor}));
        ctx.waitFor(mc -> SimAp1126Tests.locked(witherDoor), 200);
        SimAp1126Tests.configure(ctx, false, false);
        // Ice Fill First off: with it on, Auto Secret goes to Ice Fill on its own once the door opens and the Autopilot's
        // own next pick (what this case judges) never comes (first run 11-30: "Ice Fill first: 1 room(s) away").
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig"),
                "setIceFillFirst", false));
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            java.util.UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.getInventory().setItem(7, (ItemStack) ModUnderTest.staticCall(SIM_DOORS, "createWitherKey"));
                }
            });
        });
        ctx.waitTicks(10);
        failTrips(ctx, failedTrips);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            fails.add(tag + ": the Autopilot refused to start");
            return;
        }
        int openAt = -1;
        int iceDoneAt = -1;
        int stopAt = -1;
        int skippedAt = -1;
        int reviveAt = -1;
        String nextPick = null;
        int limit = (failedTrips > 0 ? 12 : 4) * 1200;
        int t = 0;
        for (; t < limit && iceDoneAt < 0 && stopAt < 0; t += 2) {
            ctx.waitTicks(2);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                break;
            }
            List<String> log = LogTap.since(mark);
            if (skippedAt < 0 && log.stream().anyMatch(l -> l.contains("door at cell " + witherDoor) && l.contains("leaving it out"))) {
                skippedAt = t;
            }
            if (reviveAt < 0 && log.stream().anyMatch(l -> l.contains("rooms are still behind"))) {
                reviveAt = t;
            }
            if (openAt < 0 && !ctx.computeOnClient(mc -> SimAp1126Tests.locked(witherDoor))) {
                openAt = t;
            }
            if (openAt >= 0 && nextPick == null) {
                // The first pick after the last wither door opened (the pick can land in the very tick the door reads
                // open, so the whole log is read, never a mark taken after it: first rerun 11-30). Only THIS door's line counts:
                // an earlier wither door on the way opens first, and the door reads open a tick before its line (rerun 2).
                int from = -1;
                for (int i = 0; i < log.size(); i++) {
                    if (log.get(i).contains("[AutoSecret] the wither door at cell " + witherDoor + " is open (")) {
                        from = i;
                    }
                }
                for (int i = from + 1; from >= 0 && i < log.size(); i++) {
                    String l = log.get(i);
                    if (l.contains("[Autopilot] decide") && l.contains("| pick ") && !l.contains("pick DOOR")) {
                        nextPick = l.substring(l.indexOf("| pick ") + 7);
                        break;
                    }
                }
            }
            if (log.stream().anyMatch(l -> l.contains(FILLED))) {
                iceDoneAt = t;
            }
            if (!ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                stopAt = t;
            }
        }
        String r = String.format(Locale.US, "%s: door given up at %.1f s, taken back at %.1f s, opened at %.1f s, first pick"
                        + " after it: %s, Ice Fill solved at %.1f s, stopped at %.1f s (%.1f s watched)", tag, skippedAt / 20.0,
                reviveAt / 20.0, openAt / 20.0, nextPick, iceDoneAt / 20.0, stopAt / 20.0, t / 20.0);
        SimAp1126Tests.println(name, r);
        if (openAt < 0 || iceDoneAt < 0) {
            fails.add(r);
        }
        if (failedTrips == 0 && (nextPick == null || !nextPick.contains("Ice Fill"))) {
            fails.add("the first pick after the door opened for Ice Fill was not Ice Fill: " + r);
        }
        if (failedTrips > 0 && (skippedAt < 0 || reviveAt < 0)) {
            boolean other = skippedAt < 0 && LogTap.since(mark).stream().anyMatch(l -> l.contains("trip to the door at cell ")
                    && l.contains("leaving it out") && !l.contains("door at cell " + witherDoor + " "));
            fails.add((other ? OTHER_DOOR : "") + "the door was not given up and taken back (the case did not run as built): " + r);
        }
        if (stopAt >= 0 && iceDoneAt < 0) {
            fails.add("the Autopilot stopped with Ice Fill still behind the door: " + r);
        }
    }

    private static void failTrips(ClientGameTestContext ctx, int n) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(AS, "failDoorTripsForTest", new Class<?>[]{int.class}, new Object[]{n});
            } catch (Throwable th) {
                // an origin jar has only the boolean hook: every door trip fails while on
                ModUnderTest.staticCall(AS, "failDoorTripsForTest", new Class<?>[]{boolean.class}, new Object[]{n > 0});
            }
        });
    }
}
