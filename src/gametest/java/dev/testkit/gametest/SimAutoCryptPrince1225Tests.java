package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Crypt and the floor's Prince (killer560 12-25: "I have auto crypt on, and yet it didn't go out of its way to find a
 * prince ... it has one in Chambers"). His run cleared Chambers in a Tic Tac Toe gap, left the Prince "for last, after every
 * secret route and room", and at 300 said "no crypt trip: the score needs no more points".
 * <ul>
 *   <li>1225-logic-autocrypt-prince: the planner with made-up rooms: the Prince is part of a Solo, Party and ordered plan
 *   whatever the score needs, where he adds the least travel, after his own room's route.</li>
 *   <li>1225-sim-autocrypt-prince-visit: his room is the next stop of the tour: he dies in that visit, before another room is
 *   picked.</li>
 *   <li>1225-sim-autocrypt-prince-gap: the same room cleared while Tic Tac Toe's reply is out: he dies before the way back.</li>
 *   <li>1225-sim-autocrypt-prince-away: he stands in a cleared room off the way, no point missing: he is a stop of the tour.
 *   The run without Auto Crypt says what the detour costs.</li>
 *   <li>1225-sim-autocrypt-prince-far: 300 is reached, his tomb was seen early and its chunk is long gone from the client: the
 *   run goes for him first.</li>
 *   <li>1225-sim-autocrypt-noprince: a floor without one: no word of a Prince, and no slower than without Auto Crypt.</li>
 *   <li>1228-sim-autocrypt-spare-prince: the tab counts four crypts and the Prince, still to come, makes five: the crypt
 *   tombs beside the room cleared on the way to him stay shut.</li>
 *   <li>1228-sim-autocrypt-spare-unreach: the same with his tomb walled into bedrock: once he is given up a crypt is opened
 *   after all.</li>
 * </ul>
 * The first five FAIL on a jar that leaves him for last (no Prince in its plans); the last holds there too.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAutoCryptPrince1225Tests implements FabricClientGameTest {
    private static final String LOGIC = "1225-logic-autocrypt-prince";
    private static final String VISIT = "1225-sim-autocrypt-prince-visit";
    private static final String GAP = "1225-sim-autocrypt-prince-gap";
    private static final String AWAY = "1225-sim-autocrypt-prince-away";
    private static final String FAR = "1225-sim-autocrypt-prince-far";
    private static final String NONE = "1225-sim-autocrypt-noprince";
    private static final String SPARE = "1228-sim-autocrypt-spare-prince";
    private static final String UNREACH = "1228-sim-autocrypt-spare-unreach";
    private static final String CRYPT_OPENING = "[AutoClear] Prince: crypt of ";
    /**
     * 1223-sim-tttgaps-last's floor with Cathedral for Flags, and Leaves, its one room with a Prince, where New Trap was: the
     * sim's trap has no secret, so a run that goes there stands at its route's await for good, and a room on the wither path
     * is shut off from the board by its wither doors. Leaves is two doors from the board, Bridges between them.
     */
    private static final String BOARD_FLOOR = "MC2:CxYLVGljIFRhYyBUb2UIRW50cmFuY2UFTW9zc3kGTXVzZXVtCUNhdGhlZHJhbAdCdXR0b25zBlJpdHVhbAVGYWlyeQZUZW1wbGUFQmxvb2QNVGVsZX"
            + "BvcnQgTWF6ZQRRdWl6BkxlYXZlcwtQcmlzb24gQ2VsbAxTbWFsbCBTdGFpcnMFQ3J5cHQHQnJpZGdlcwRDYWdlBExvZ3MIQW5kZXNpdGUFU2xhYnMJVG9t"
            + "YnN0b25lAAMDAAAAAA0BAQAAABEBAQAAABAAABAAABAAAQAAABQDAAMDAAAAAAAAAAAAABEBAAAAAAAAAAAAAQAAAAAAAAAAAAMDBAAAAAICAAAAABEBAA"
            + "AAABYCAAAAAAYBAAYBAAYBAAMDAAAAAAAAAAAAAQAAAAAAAQAAAAAAAAYBAAYBAAYBAAMDAQAAAAsDAAAAAAECAAAAABUDAAAAAAYBAAYBAAYBAAMDAAAA"
            + "AAAAAAAAAAAAAAAAAQAAAAAAAQAAAAAAAQAAAAMDAQAAAAQCAAQCAAQCAAAAAAUCAAUCAAUCAAAAAAcCAAAAAAAAAAQCAAQCAAQCAAAAAAUCAAUCAAUCAA"
            + "AAAQAAAAwCAQAAAAQCAAQCAAQCAQAAAAUCAAUCAAUCAAAAAAgCAAAAAAAAAQAAAAAAAQAAAAAAAQAAAAAAAAAAAAAAAQAAABIBAQAAAA4CAAAAABMAAAAA"
            + "AA8DAAAAAAoCAwAAAAkB";
    static final String PRINCE_FELL = "A Prince falls. +1 Bonus Score";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String PUZ_CONFIG = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String SCORE_CONFIG = "com.killer560.hub.scorecalc.ScoreCalculatorConfig";
    private static final String MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String PLANNER = "com.killer560.hub.autosecret.AutopilotPlanner";
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final Pattern PICK = Pattern.compile(
            "\\| pick (SECRET|CLEAR|PUZZLE|EXPLORE|KEY|CRYPT|PRINCE|DOOR) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern SHOWN = Pattern.compile("\\| pick |\\[Autopilot\\] (tour|Auto Crypt)|room cleared: |Prince"
            + "|Tic Tac Toe gap: .*(meanwhile|back to the board)|game over|\\[Autopilot\\] score");

    record Line(int tick, String text) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : List.of(LOGIC, VISIT, GAP, AWAY, FAR, NONE, SPARE, UNREACH)) {
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
                continue;
            }
            if (name.equals(LOGIC)) {
                Report.caseStarted(name);
                List<String> failures = new ArrayList<>();
                try {
                    ctx.runOnClient(mc -> logic(failures));
                } catch (Throwable t) {
                    failures.add("threw: " + t);
                }
                finish(name, failures, "every plan as expected");
            } else {
                sim(ctx, name);
            }
        }
    }

    private static void finish(String name, List<String> failures, String detail) {
        for (String f : failures) {
            println(name, "FAIL: " + f);
        }
        println(name, failures.isEmpty() ? "PASS " + detail : "FAIL (" + failures.size() + ")");
        Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)",
                failures.isEmpty() ? detail : String.join("; ", failures), List.of(), List.of());
        SuiteVerdict.finished(name);
    }

    private static void sim(ClientGameTestContext ctx, String name) {
        boolean routesBefore = ctx.computeOnClient(mc -> (Boolean) get(AR_CONFIG, "isEnabled"));
        Object modeBefore = ctx.computeOnClient(mc -> get(AS_CONFIG, "getMode"));
        boolean leaveBefore = ctx.computeOnClient(mc -> (Boolean) get(AS_CONFIG, "isLeaveRoomsEarly"));
        Integer render = SimTrapRoutes1121Tests.setUp(ctx, name);
        if (render == null) {
            return;
        }
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        String detail = "";
        try {
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            detail = switch (name) {
                case VISIT -> visit(ctx, failures);
                case GAP -> gap(ctx, failures);
                case AWAY -> away(ctx, failures);
                case FAR -> far(ctx, failures);
                case SPARE -> spare(ctx, failures, false);
                case UNREACH -> spare(ctx, failures, true);
                default -> none(ctx, failures);
            };
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                stop();
                configure(false, false, "SOLO_300");
                ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setLeaveRoomsEarly", leaveBefore);
                ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setDoPuzzles", true);
                paul("AUTO");
                ModUnderTest.set(ModUnderTest.config(PUZ_CONFIG), "setAutoTicTacToeEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", routesBefore);
                ModUnderTest.set(ModUnderTest.config(MAP_CONFIG), "setInteractiveMapEnabled", true);
                ModUnderTest.call(ModUnderTest.config(AS_CONFIG), "setMode", new Class<?>[]{modeBefore.getClass()},
                        new Object[]{modeBefore});
                ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            });
            SimTrapRoutes1121Tests.tearDown(ctx, render);
            finish(name, failures, detail);
        }
    }

    // ---- the cases ----------------------------------------------------------------------------------------------------

    /** Leaves, Crypt and Andesite are left with their mobs, every secret and five crypts are had, as in the end of his run. */
    private static String visit(ClientGameTestContext ctx, List<String> failures) {
        Set<String> rooms = Set.of("Leaves", "Crypt", "Andesite");
        if (!board(ctx, rooms, failures)) {
            return "";
        }
        ctx.runOnClient(mc -> configure(true, false, "SOLO_300"));
        List<Line> log = run(ctx, VISIT, "", 2400, false, failures, l -> cleared(l, rooms) && at(l, 0, PRINCE_FELL) >= 0);
        int clear = at(log, 0, "[Sim] room cleared: Leaves (");
        int dead = at(log, 0, PRINCE_FELL);
        int next = -1;
        for (int i = Math.max(0, clear); i < log.size() && clear >= 0 && next < 0; i++) {
            Matcher m = PICK.matcher(log.get(i).text());
            next = m.find() && !m.group(2).equals("Leaves") ? i : -1;
        }
        if (clear < 0) {
            failures.add("Leaves was never cleared");
        } else if (dead < 0) {
            failures.add("the Prince of Leaves was never killed");
        } else if (next >= 0 && dead > next) {
            failures.add("he left Leaves with its Prince alive: " + strip(log.get(next).text()));
        }
        everyRoom(log, rooms, "", failures);
        String cost = clear < 0 || dead < 0 ? "" : "he died " + (log.get(dead).tick() - log.get(clear).tick())
                + " tick(s) after his room was cleared";
        println(VISIT, cost);
        return cost;
    }

    /** His own run: the room is cleared in a Tic Tac Toe gap, which no plan decided on. */
    private static String gap(ClientGameTestContext ctx, List<String> failures) {
        Set<String> rooms = Set.of("Leaves", "Crypt");
        if (!board(ctx, rooms, failures)) {
            return "";
        }
        ctx.runOnClient(mc -> configure(true, true, "SECRET_THEN_CLEAR"));
        long mark = LogTap.mark();
        List<Line> log = run(ctx, GAP, "", 3000, false, failures, l -> cleared(l, rooms) && boardDone(l)
                && at(l, 0, PRINCE_FELL) >= 0);
        int out = at(log, 0, "- Leaves meanwhile");
        int back = out < 0 ? -1 : at(log, out, "Tic Tac Toe gap: Leaves done - back to the board");
        int clear = out < 0 ? -1 : at(log, out, "[Sim] room cleared: Leaves (");
        int dead = at(log, 0, PRINCE_FELL);
        if (out < 0 || back < 0 || clear < 0) {
            failures.add("no gap cleared Leaves (left " + out + ", cleared " + clear + ", back " + back + ")");
        } else if (dead < 0) {
            failures.add("the Prince of Leaves was never killed");
        } else if (dead < out || dead > back) {
            failures.add("the gap for Leaves left its Prince alive (he died at tick " + log.get(dead).tick() + ")");
        }
        // The run can stop on the click that ends the game, before anyone logs "game over": ask the sim.
        boolean done = boardDone(log);
        // The computer's ninth mark lands some 62 ticks after his last click.
        for (int i = 0; i < 160 && !done; i++) {
            done = SimTttGaps1129Tests.tttWon(ctx)
                    || LogTap.since(mark).stream().anyMatch(l -> l.contains("TicTacToeSolver] game over"));
            ctx.waitTicks(1);
        }
        if (!done) {
            failures.add("Tic Tac Toe was never done");
        }
        everyRoom(log, rooms, "", failures);
        return clear < 0 || dead < 0 ? "" : "he died " + (log.get(dead).tick() - log.get(clear).tick())
                + " tick(s) after his room was cleared, back at the board from tick " + (back < 0 ? -1 : log.get(back).tick());
    }

    /** The solver's line or the auto's: the auto logs none when the game ended on a reply that came while he was away. */
    static boolean boardDone(List<Line> log) {
        return at(log, 0, "TicTacToeSolver] game over") >= 0 || at(log, 0, "TicTacToe: game over") >= 0;
    }

    /** Four rooms are left to clear and Flags, done long ago in its corner, has the Prince; no point is missing. */
    private static String away(ClientGameTestContext ctx, List<String> failures) {
        Set<String> rooms = Set.of("Mines", "Buttons", "Gravel", "Slabs");
        int[] took = {-1, -1};
        for (int i = 0; i < 2; i++) {
            boolean crypt = i == 0;
            String tag = crypt ? "Auto Crypt on: " : "Auto Crypt off: ";
            bareFloor(ctx, SimAcBloodFirst1118Tests.FIXED_FLOOR);
            if (!Set.of("Flags").equals(princeRooms(ctx))) {
                failures.add(tag + "the floor's Princes are in " + princeRooms(ctx) + ", not in Flags alone");
                return "";
            }
            haveAllBut(ctx, rooms);
            ctx.runOnClient(mc -> configure(crypt, false, "SOLO_300"));
            List<Line> log = run(ctx, AWAY, tag, 2400, false, failures,
                    l -> cleared(l, rooms) && (!crypt || at(l, 0, PRINCE_FELL) >= 0));
            everyRoom(log, rooms, tag, failures);
            int dead = at(log, 0, PRINCE_FELL);
            if (crypt && dead < 0) {
                failures.add("the Prince of Flags was never killed");
            }
            if (!crypt && dead >= 0) {
                failures.add("with Auto Crypt off no point was missing, and he was hunted all the same");
            }
            took[i] = log.isEmpty() ? -1 : log.get(log.size() - 1).tick();
            SimMobFloorTests.leave(ctx);
        }
        return "four rooms and the Prince in " + took[0] + " tick(s), the four rooms alone in " + took[1] + ": the detour cost "
                + (took[0] - took[1]);
    }

    /** 300 is reached and two rooms next to him are left. The Prince's tomb was read when he was there. */
    private static String far(ClientGameTestContext ctx, List<String> failures) {
        Set<String> rooms = Set.of("Three Floors", "Overgrown");
        bareFloor(ctx, SimAcBloodFirst1118Tests.FIXED_FLOOR);
        haveAllBut(ctx, rooms);
        ctx.runOnClient(mc -> configure(true, false, "SOLO_300"));
        BlockPos tomb = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM + "SimPrince", "position"));
        if (tomb == null || !"Flags".equals(stand(ctx, "Flags", 0, 0))) {
            failures.add("no Prince on the floor, or no way to stand in Flags");
            return "";
        }
        long mark = LogTap.mark();
        boolean read = false;
        for (int i = 0; i < 400 && !read; i++) {
            ctx.waitTicks(1);
            if (!ctx.computeOnClient(SimAutoCryptPrince1225Tests::readTombs)) {
                println(FAR, "this jar keeps no tombs in memory");
                break;
            }
            read = LogTap.since(mark).stream().anyMatch(l -> l.contains("a Prince's tomb in Flags"));
        }
        if (!"Entrance".equals(stand(ctx, "Entrance", 5, 3))) {
            failures.add("no way to stand in the Entrance");
            return "";
        }
        // The Interactive Map asks for the whole floor's chunks: off, or the tomb would stay in view.
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(MAP_CONFIG), "setInteractiveMapEnabled", false);
            mc.options.renderDistance().set(5);
        });
        boolean gone = false;
        for (int i = 0; i < 400 && !gone; i++) {
            ctx.waitTicks(1);
            gone = ctx.computeOnClient(mc -> !mc.level.getChunkSource().hasChunk(tomb.getX() >> 4, tomb.getZ() >> 4));
        }
        if (!gone) {
            failures.add("the tomb's chunk never left the client: nothing proved about a tomb out of view");
        }
        ctx.runOnClient(mc -> {
            for (int i = (Integer) score("roomsCleared"); i < (Integer) score("roomsTotal"); i++) {
                score("roomCleared");
            }
            ModUnderTest.staticCall(SIM + "SimScore", "setPaulEzpz", new Class<?>[]{boolean.class}, new Object[]{true});
        });
        List<Line> log = run(ctx, FAR, "", 2400, true, failures, l -> cleared(l, rooms) && at(l, 0, PRINCE_FELL) >= 0);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimScore", "setPaulEzpz", new Class<?>[]{boolean.class},
                new Object[]{false}));
        int dead = at(log, 0, PRINCE_FELL);
        int first = -1;
        for (String room : rooms) {
            int c = at(log, 0, "[Sim] room cleared: " + room + " (");
            first = c >= 0 && (first < 0 || c < first) ? c : first;
        }
        if (dead < 0) {
            failures.add("at 300 the Prince of Flags was left alive");
        } else if (first >= 0 && first < dead) {
            failures.add("at 300 a room was cleared before he went for the Prince");
        }
        return dead < 0 ? "" : "at 300 he went from the Entrance to Flags and back to work, the Prince dead after "
                + log.get(dead).tick() + " tick(s)";
    }

    /** No Prince on the floor: with Auto Crypt on the run says nothing of one and takes as long as without. */
    private static String none(ClientGameTestContext ctx, List<String> failures) {
        Set<String> rooms = Set.of("Mines", "Steps", "Cage", "Museum");
        int[] took = {-1, -1, -1};
        for (int i = 0; i < 3; i++) {
            boolean crypt = i != 1;
            String tag = "run " + (i + 1) + ", Auto Crypt " + (crypt ? "on: " : "off: ");
            bareFloor(ctx, SimLeaveWaits1129Tests.WATER_FLOOR);
            if (!princeRooms(ctx).isEmpty()) {
                failures.add(tag + "this floor has a Prince in " + princeRooms(ctx));
                return "";
            }
            haveAllBut(ctx, rooms);
            ctx.runOnClient(mc -> configure(crypt, false, "SOLO_300"));
            List<Line> log = run(ctx, NONE, tag, 2400, false, failures, l -> cleared(l, rooms));
            everyRoom(log, rooms, tag, failures);
            for (Line l : log) {
                if (l.text().contains("Prince") && !l.text().contains("[CryptScan]")) {
                    failures.add(tag + "a word of a Prince: " + strip(l.text()));
                }
            }
            took[i] = log.isEmpty() ? -1 : log.get(log.size() - 1).tick();
            SimMobFloorTests.leave(ctx);
        }
        // The first run in a client also builds the floor's path graphs: the last one is as warm as the one without.
        if (took[2] > took[1] + 40) {
            failures.add("with Auto Crypt on the same rooms took " + took[2] + " tick(s), without " + took[1]);
        }
        return "on " + took[0] + ", off " + took[1] + ", on again " + took[2] + " tick(s)";
    }

    /**
     * One room is left to clear, ahead of Flags on the way; Flags (cleared) has the Prince, the tab counts four crypts and the
     * secrets found leave no point short with him and the crypt he counts as, one short without them.
     */
    private static String spare(ClientGameTestContext ctx, List<String> failures, boolean walled) {
        String name = walled ? UNREACH : SPARE;
        bareFloor(ctx, SimAcBloodFirst1118Tests.FIXED_FLOOR);
        if (!Set.of("Flags").equals(princeRooms(ctx))) {
            failures.add("the floor's Princes are in " + princeRooms(ctx) + ", not in Flags alone");
            return "";
        }
        // The room left to clear. For the spare crypt it must be taken before the Prince: the mob room the most doors from
        // Flags, started from the room behind it, so going for him first would cross the floor twice.
        Map<String, Integer> fromFlags = ctx.computeOnClient(mc -> hops("Flags"));
        String near = walled ? "Slabs" : SimAutoClearTests.floor(ctx).stream().filter(SimAutoClearTests.Room::mob)
                .map(SimAutoClearTests.Room::name)
                .max(java.util.Comparator.comparingInt((String n) -> fromFlags.getOrDefault(n, 0))).orElse("Slabs");
        Set<String> rooms = Set.of(near);
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "HYPERION", "SUPERBOOM_TNT", "DUNGEONBREAKER",
                "ENDER_PEARL");
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if ((r.mob() || !walled && "TRAP".equalsIgnoreCase(r.type())) && !rooms.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        ctx.runOnClient(mc -> {
            paul("FORCE_OFF");
            ModUnderTest.staticCall(SIM + "SimScore", "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                    new Object[]{"test", ((Integer) score("secretsTotal") * 35 + 39) / 40});
            fourCrypts();
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> configure(true, false, "SOLO_300"));
        // His tomb is read before the start, so the first plan counts on him.
        BlockPos tomb = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(SIM + "SimPrince", "position"));
        if (tomb == null || !"Flags".equals(stand(ctx, "Flags", 0, 0))) {
            failures.add("no Prince on the floor, or no way to stand in Flags");
            return "";
        }
        long mark = LogTap.mark();
        boolean read = false;
        for (int i = 0; i < 400 && !read; i++) {
            ctx.waitTicks(1);
            ctx.computeOnClient(SimAutoCryptPrince1225Tests::readTombs);
            read = LogTap.since(mark).stream().anyMatch(l -> l.contains("a Prince's tomb in Flags"));
        }
        if (!read) {
            failures.add("the Prince's tomb was never read");
            return "";
        }
        if (walled && !wallIn(ctx)) {
            failures.add("the Prince's tomb could not be walled in");
            return "";
        }
        if (walled ? !"Entrance".equals(stand(ctx, "Entrance", 5, 3)) : !standBeside(ctx, name, near, "Flags")) {
            failures.add("no way to stand at the start");
            return "";
        }
        List<Line> log = run(ctx, name, "", walled ? 3600 : 2400, false, failures, l -> {
            int given = at(l, 0, "is still alive");
            return cleared(l, rooms) && (walled ? given >= 0 && at(l, given, CRYPT_OPENING) >= 0
                    && ctx.computeOnClient(mc -> (Integer) score("cryptsBlown")) >= 5 : at(l, 0, PRINCE_FELL) >= 0);
        });
        int blown = ctx.computeOnClient(mc -> (Integer) score("cryptsBlown"));
        int cleared = at(log, 0, "[Sim] room cleared: " + near + " (");
        int dead = at(log, 0, PRINCE_FELL);
        int opening = at(log, 0, CRYPT_OPENING);
        everyRoom(log, rooms, "", failures);
        if (walled) {
            int given = at(log, 0, "is still alive");
            if (dead >= 0) {
                failures.add("the walled in Prince fell");
            } else if (given < 0) {
                failures.add("the Prince was never tried and given up");
            } else if (opening >= 0 && opening < given) {
                failures.add("a crypt was opened while he was still to come: " + strip(log.get(opening).text()));
            } else if (opening < 0 || blown != 5) {
                failures.add("after he was given up no fifth crypt was opened (count " + blown + ")");
            }
        } else {
            if (opening >= 0) {
                failures.add("a spare crypt was opened: " + strip(log.get(opening).text()));
            }
            if (dead < 0) {
                failures.add("the Prince of Flags was never killed");
            } else if (cleared < 0 || dead < cleared) {
                failures.add("he did not clear " + near + " before the Prince died: the case could not act");
            }
            if (blown != 5) {
                failures.add("the sim counts " + blown + " crypts, not 5");
            }
        }
        return near + " cleared at line " + cleared + ", Prince fell at " + dead + ", first crypt opening at " + opening
                + ", sim crypts " + blown;
    }

    /**
     * Starts him one door from {@code near}, as far from {@code far} as such a room gets: {@code near} is then first on the
     * way, so it is cleared before the Prince. Entering a room clears it here, so he cannot start inside it.
     */
    private static boolean standBeside(ClientGameTestContext ctx, String name, String near, String far) {
        Map<String, Integer> fromNear = ctx.computeOnClient(mc -> hops(near));
        Map<String, Integer> fromFar = ctx.computeOnClient(mc -> hops(far));
        List<SimAutoClearTests.Room> floor = SimAutoClearTests.floor(ctx);
        BlockPos zero = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{0}));
        println(name, "doors from " + near + " " + fromNear + ", from " + far + " " + fromFar);
        for (SimAutoClearTests.Room r : floor.stream().filter(r -> fromNear.getOrDefault(r.name(), 0) == 1
                        && fromFar.getOrDefault(r.name(), 0) > 0 && !"BLOOD".equalsIgnoreCase(r.type()))
                .sorted(java.util.Comparator.comparingInt((SimAutoClearTests.Room r) -> -fromFar.get(r.name()))).toList()) {
            if (r.name().equals(stand(ctx, r.name(), Math.round((r.x() - zero.getX()) / 32f),
                    Math.round((r.z() - zero.getZ()) / 32f)))) {
                println(name, "start in " + r.name());
                return true;
            }
        }
        return false;
    }

    /** Client thread: room name to the doors between it and {@code from}. */
    private static Map<String, Integer> hops(String from) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current", new Class<?>[0], new Object[0]);
        Class<?>[] one = {int.class};
        int count = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]);
        String[] names = new String[count];
        List<Set<Integer>> next = new java.util.ArrayList<>();
        Map<Integer, List<Integer>> doors = new java.util.HashMap<>();
        for (int r = 0; r < count; r++) {
            names[r] = (String) ModUnderTest.call(layout, "name", one, new Object[]{r});
            next.add(new java.util.HashSet<>());
            for (int t : (int[]) ModUnderTest.call(layout, "tiles", one, new Object[]{r})) {
                for (int d : new int[]{1, -1, 11, -11}) {
                    int c = t + d;
                    if (c >= 0 && c < 121 && (Math.abs(d) != 1 || c / 11 == t / 11)
                            && (Boolean) ModUnderTest.call(layout, "isDoor", one, new Object[]{c})) {
                        doors.computeIfAbsent(c, k -> new java.util.ArrayList<>()).add(r);
                    }
                }
            }
        }
        doors.values().forEach(rs -> rs.forEach(x -> rs.forEach(y -> next.get(x).add(y))));
        Map<String, Integer> out = new java.util.HashMap<>();
        List<Integer> edge = new java.util.ArrayList<>();
        for (int r = 0; r < count; r++) {
            if (from.equals(names[r])) {
                edge.add(r);
                out.put(from, 0);
            }
        }
        for (int i = 0; i < edge.size(); i++) {
            for (int r : next.get(edge.get(i))) {
                if (names[r] != null && out.putIfAbsent(names[r], out.get(names[edge.get(i)]) + 1) == null) {
                    edge.add(r);
                }
            }
        }
        return out;
    }

    static void paul(String mode) {
        Object v = ModUnderTest.enumValue(SCORE_CONFIG + "$PaulMode", mode);
        ModUnderTest.call(ModUnderTest.config(SCORE_CONFIG), "setPaulMode", new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    /** Client thread: the sim's tab counts four crypts from here on, and every one blown after adds to it. */
    private static void fourCrypts() {
        try {
            var blown = cls(SIM + "SimScore").getDeclaredField("cryptsBlown");
            blown.setAccessible(true);
            blown.setInt(null, 4);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Bedrock in place of everything within four blocks of the Prince's tomb but the tomb itself. */
    private static boolean wallIn(ClientGameTestContext ctx) {
        java.util.concurrent.atomic.AtomicReference<Boolean> done = new java.util.concurrent.atomic.AtomicReference<>();
        ctx.runOnClient(mc -> {
            BlockPos p = mc.player.blockPosition();
            Set<BlockPos> tomb = new LinkedHashSet<>();
            for (Object f : (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                    new Class<?>[]{net.minecraft.world.level.Level.class, int[].class},
                    new Object[]{mc.level, new int[]{p.getX() - 40, p.getZ() - 40, p.getX() + 40, p.getZ() + 40}})) {
                if ("PRINCE".equals(String.valueOf(ModUnderTest.call(f, "type", new Class<?>[0], new Object[0])))) {
                    for (Object b : (List<?>) ModUnderTest.call(f, "blocks", new Class<?>[0], new Object[0])) {
                        tomb.add((BlockPos) b);
                    }
                }
            }
            if (tomb.isEmpty()) {
                done.set(false);
                return;
            }
            var server = mc.getSingleplayerServer();
            var dimension = mc.level.dimension();
            server.execute(() -> {
                var level = server.getLevel(dimension);
                var box = net.minecraft.world.level.levelgen.structure.BoundingBox.encapsulatingPositions(tomb)
                        .orElseThrow().inflatedBy(4);
                for (BlockPos b : BlockPos.betweenClosed(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(),
                        box.maxZ())) {
                    if (!tomb.contains(b)) {
                        level.setBlock(b, net.minecraft.world.level.block.Blocks.BEDROCK.defaultBlockState(), 2);
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        ctx.waitTicks(10);
        return done.get();
    }

    // ---- the planner --------------------------------------------------------------------------------------------------

    private static void logic(List<String> failures) {
        Map<String, Double> at = Map.of("A", 1.0, "B", 2.0, "C", 3.0, "D", 10.0);
        Object travel = java.lang.reflect.Proxy.newProxyInstance(SimAutoCryptPrince1225Tests.class.getClassLoader(),
                new Class<?>[]{cls(PLANNER + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                    case "fromHere" -> at.get((String) args[0]);
                    case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                    default -> null;
                });
        Object prince = cand("PRINCE", "B", 1, 3.5);
        List<Object> clears = List.of(cand("CLEAR", "A", 2, 3), cand("CLEAR", "C", 2, 5));
        List<Object> all = new ArrayList<>(clears);
        String without = tour(fastest(false, clears, travel, 0));
        all.add(prince);
        check(failures, "Solo, no point missing, he stands on the way", tour(fastest(false, all, travel, 0)),
                "CLEAR A,PRINCE B,CLEAR C");
        check(failures, "Solo, without him", without, "CLEAR A,CLEAR C");
        check(failures, "Solo, only he is left", tour(fastest(false, List.of(prince), travel, 0)), "PRINCE B");
        List<Object> own = List.of(cand("SECRET", "B", 3, 5), prince);
        check(failures, "Solo, after his own room's route", tour(fastest(false, own, travel, 20)), "SECRET B,PRINCE B");
        String party = tour(fastest(true, all, travel, 0));
        if (!party.contains("PRINCE B")) {
            failures.add("a Party plan without him: " + party);
        }
        for (boolean clearsFirst : new boolean[]{true, false}) {
            // Secrets first: he has his turn with the clears, once no route is left.
            List<Object> both = clearsFirst ? List.of(cand("CLEAR", "A", 2, 3), cand("SECRET", "C", 3, 6), prince)
                    : List.of(cand("CLEAR", "A", 2, 3), prince);
            String ordered = tour(ModUnderTest.staticCall(PLANNER, "chooseOrdered", new Class<?>[]{boolean.class, List.class,
                    cls(PLANNER + "$Travel"), boolean.class, long.class},
                    new Object[]{clearsFirst, both, travel, false, 50_000_000L}));
            println(LOGIC, "ordered, " + (clearsFirst ? "clears" : "secrets") + " first: " + ordered);
            if (!ordered.contains("PRINCE B")) {
                failures.add("an ordered plan (" + (clearsFirst ? "clears" : "secrets") + " first) without him: " + ordered);
            }
        }
    }

    private static Object fastest(boolean party, List<Object> cands, Object travel, double need) {
        return ModUnderTest.staticCall(PLANNER, "chooseFastest", new Class<?>[]{boolean.class, List.class,
                cls(PLANNER + "$Travel"), double.class, boolean.class, long.class},
                new Object[]{party, cands, travel, need, false, 50_000_000L});
    }

    private static Object cand(String kind, String room, double gain, double seconds) {
        try {
            return cls(PLANNER + "$Candidate").getConstructor(cls(PLANNER + "$Kind"), String.class, double.class,
                    double.class, boolean.class, int.class).newInstance(ModUnderTest.enumValue(PLANNER + "$Kind", kind),
                    room, gain, seconds, false, -1);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static String tour(Object choice) {
        List<String> out = new ArrayList<>();
        for (Object k : choice == null ? List.of() : (List<?>) ModUnderTest.call(choice, "tour", new Class<?>[0], new Object[0])) {
            out.add(ModUnderTest.call(k, "kind", new Class<?>[0], new Object[0]) + " "
                    + ModUnderTest.call(k, "room", new Class<?>[0], new Object[0]));
        }
        return String.join(",", out);
    }

    private static void check(List<String> failures, String what, String got, String want) {
        println(LOGIC, what + ": " + got);
        if (!got.equals(want)) {
            failures.add(what + ": got " + got + ", want " + want);
        }
    }

    private static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }

    // ---- floors and runs ----------------------------------------------------------------------------------------------

    /** The floor with live mobs around the board, everything done but {@code rooms}, he in Tic Tac Toe. */
    static boolean board(ClientGameTestContext ctx, Set<String> rooms, List<String> failures) {
        String before = System.getProperty("testkit.mobfloorCode");
        System.setProperty("testkit.mobfloorCode", BOARD_FLOOR);
        try {
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
                return false;
            }
        } finally {
            if (before == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
        }
        Set<String> princes = princeRooms(ctx);
        haveAllBut(ctx, rooms);
        String in = stand(ctx, "Tic Tac Toe", 2, 2);
        if (!princes.equals(Set.of("Leaves")) || !"Tic Tac Toe".equals(in)) {
            failures.add("the floor's Princes are in " + princes + " and he stands in " + in);
            return false;
        }
        return true;
    }

    /** A floor without mobs, keys and wither doors: a room is cleared the moment he is in it. */
    static void bareFloor(ClientGameTestContext ctx, String code) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
        });
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            ModUnderTest.staticCall(SIM + "SimState", "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            java.util.function.Consumer<Minecraft> build = c -> ModUnderTest.staticCall(SIM + "SimBuilder", "build",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{c, code});
            ModUnderTest.staticCall(SIM + "SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                    java.util.function.Consumer.class, String.class}, new Object[]{mc, code, build, "Generating Floor 7"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM + "SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        FloorChunks.await(ctx);
    }

    /** Every mob room but {@code rooms} cleared, every secret found, five crypts blown: no point is missing but the rooms'. */
    private static void haveAllBut(ClientGameTestContext ctx, Set<String> rooms) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "HYPERION", "SUPERBOOM_TNT", "DUNGEONBREAKER", "ENDER_PEARL");
        Set<String> there = new TreeSet<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            there.add(r.name());
            if (r.mob() && !rooms.contains(r.name())) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        if (!there.containsAll(rooms)) {
            throw new IllegalStateException("the map shows no " + rooms + ", only " + there);
        }
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimScore", "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                    new Object[]{"test", score("secretsTotal")});
            for (int i = 0; i < 5; i++) {
                score("cryptBlown");
            }
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitTicks(40);
    }

    static Object score(String method) {
        return ModUnderTest.staticCall(SIM + "SimScore", method, new Class<?>[0], new Object[0]);
    }

    /** Client thread: Dungeons Autopilot Solo in {@code mode}, no Blood First, Tic Tac Toe with its gaps the only puzzle or none. */
    static void configure(boolean crypt, boolean board, String mode) {
        Object puzzles = ModUnderTest.config(PUZ_CONFIG);
        for (String s : new String[]{"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled", "setAutoBeamsEnabled",
                "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoBoulderEnabled", "setAutoTeleportMazeEnabled",
                "setAutoIceFillEnabled", "setTicTacToeAuraChestEnabled"}) {
            ModUnderTest.set(puzzles, s, false);
        }
        for (String s : new String[]{"setAutoPuzzlesMasterEnabled", "setAutoTicTacToeEnabled"}) {
            ModUnderTest.set(puzzles, s, board);
        }
        ModUnderTest.set(puzzles, "setEtherwarpReposition", true);
        ModUnderTest.set(puzzles, "setAutoPuzzlePathingEnabled", true);
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.TicTacToeSolverConfig"), "setEnabled", true);
        Object as = ModUnderTest.config(AS_CONFIG);
        for (String[] e : new String[][]{{"RunMode", "SOLO"}, {"Mode", mode}}) {
            Object v = ModUnderTest.enumValue(AS_CONFIG + "$" + e[0], e[1]);
            ModUnderTest.call(as, "set" + e[0], new Class<?>[]{v.getClass()}, new Object[]{v});
        }
        for (String s : new String[]{"setBloodFirst", "setQuizFirst", "setIceFillFirst"}) {
            ModUnderTest.set(as, s, false);
        }
        ModUnderTest.set(as, "setDoPuzzles", board);
        ModUnderTest.set(as, "setLeaveRoomsEarly", board);
        ModUnderTest.set(as, "setLeaveTicTacToe", board);
        ModUnderTest.set(as, "setAutoCrypt", crypt);
        ModUnderTest.set(as, "setChatFeedback", true);
        ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", true);
        ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", true);
    }

    /** One Autopilot run until {@code over} or its own end, at most {@code cap} ticks: every log line with its tick. */
    static List<Line> run(ClientGameTestContext ctx, String name, String tag, int cap, boolean at300, List<String> failures,
                                  Predicate<List<Line>> over) {
        List<Line> log = new ArrayList<>();
        for (int i = 0; i < 10 && at300 && !ctx.computeOnClient(mc -> force300()); i++) {
            ctx.waitTicks(10);
        }
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add(tag + "Dungeons Autopilot refused to start");
            return log;
        }
        int t = 0;
        for (boolean running = true; t < cap && running && !over.test(log); t++) {
            if (at300) {
                ctx.runOnClient(mc -> force300());
            }
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                failures.add(tag + "the world went away");
                return log;
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(mark, upTo)) {
                log.add(new Line(t, l));
            }
            mark = upTo;
            running = t % 10 != 9 || (Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
        }
        ctx.runOnClient(mc -> stop());
        for (Line l : log) {
            if (SHOWN.matcher(l.text()).find()) {
                println(name, tag + l.tick() + " " + strip(l.text()));
            }
        }
        println(name, tag + "over after " + t + " tick(s)");
        return log;
    }

    static void stop() {
        ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
    }

    /** Client thread: {@code ScoreCalculatorFeature} shows at least 300 until it counts again. False while it has no result yet. */
    private static boolean force300() {
        try {
            java.lang.reflect.Field last = cls("com.killer560.hub.scorecalc.ScoreCalculatorFeature").getDeclaredField("lastResult");
            last.setAccessible(true);
            Object r = last.get(null);
            if (r == null) {
                return false;
            }
            java.lang.reflect.RecordComponent[] parts = r.getClass().getRecordComponents();
            Object[] values = new Object[parts.length];
            Class<?>[] types = new Class<?>[parts.length];
            for (int i = 0; i < parts.length; i++) {
                types[i] = parts[i].getType();
                values[i] = parts[i].getAccessor().invoke(r);
            }
            if ((Integer) values[0] < 300) {
                values[0] = 305;
                java.lang.reflect.Constructor<?> c = r.getClass().getDeclaredConstructor(types);
                c.setAccessible(true);
                last.set(null, c.newInstance(values));
            }
            return true;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Client thread: a slice of the tomb reading an Autopilot run does every tick. False on a jar without it. */
    private static boolean readTombs(Minecraft mc) {
        try {
            var read = cls("com.killer560.hub.autosecret.AutoCrypt").getDeclaredMethod("read",
                    net.minecraft.world.level.Level.class, cls(LAYOUT));
            read.setAccessible(true);
            read.invoke(null, mc.level, ModUnderTest.staticCall(LAYOUT, "current", new Class<?>[0], new Object[0]));
            return true;
        } catch (NoSuchMethodException e) {
            return false;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Stands him in {@code room}, whose tile is (gx, gz): the room he is in after it. */
    static String stand(ClientGameTestContext ctx, String room, int gx, int gz) {
        String in = null;
        for (int[] d : new int[][]{{0, 0}, {-9, -9}, {9, -9}, {-9, 9}, {9, 9}}) {
            if (!room.equals(in)) {
                SimTrapRoutes1121Tests.standOnTile(ctx, gx, gz, d[0], d[1]);
                in = SimTrapRoutes1121Tests.liveRoomName(ctx);
            }
        }
        return in;
    }

    /** The rooms the sim's own scan found a Prince's tomb in. */
    @SuppressWarnings("unchecked")
    private static Set<String> princeRooms(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            Set<String> out = new LinkedHashSet<>();
            for (BlockPos p : (List<BlockPos>) ModUnderTest.staticCall(SIM + "SimPrince", "positions")) {
                int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{p.getX() + 0.5, p.getZ() + 0.5});
                out.add(r < 0 ? "no room" : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}));
            }
            return out;
        });
    }

    static boolean cleared(List<Line> log, Set<String> rooms) {
        return rooms.stream().allMatch(r -> at(log, 0, "[Sim] room cleared: " + r + " (") >= 0);
    }

    static void everyRoom(List<Line> log, Set<String> rooms, String tag, List<String> failures) {
        for (String r : rooms) {
            if (at(log, 0, "[Sim] room cleared: " + r + " (") < 0) {
                failures.add(tag + r + " was never cleared");
            }
        }
    }

    /** The first line from {@code from} on that has {@code text}, or -1. */
    static int at(List<Line> log, int from, String text) {
        for (int i = from; i < log.size(); i++) {
            if (log.get(i).text().contains(text)) {
                return i;
            }
        }
        return -1;
    }

    private static Object get(String config, String getter) {
        return ModUnderTest.call(ModUnderTest.config(config), getter, new Class<?>[0], new Object[0]);
    }

    static String strip(String l) {
        return l.replaceAll("^.*?(?=\\[(Autopilot|AutoSecret|AutoClear|Sim|CHAT)\\])", "").trim();
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
