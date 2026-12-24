package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * killer560 2026-12-23: "if I have something for Blood Rush, it shouldn't stop midway and go do Quiz or Icefill. It should
 * do the full Blood Rush before it does any of the other things" and "for some reason it went and did yellow room during
 * the blood rush". Every row is his own 2:50 PM floor in the sim ({@link RushFloors1223#QUIZ}, Ice Fill in place of Three
 * Weirdos), run by the Dungeons Autopilot switch. Until the Blood door opens he may stand in no room off the way to Blood
 * and nothing off it may be picked.
 * <ul>
 *   <li>{@code 1223-sim-rushfirst-clear}: his settings (Secret Then Clear, Blood Rush Clear, Quiz First, Ice Fill First,
 *   Clear Yellow Room). After the door the Quiz is the first of the three, then Quiz and Ice Fill get done.</li>
 *   <li>{@code 1223-sim-rushfirst-door}: Blood Rush Door Only, one Wither Key lying in the first room. The door run fetches
 *   it and opens that door itself; at the next door nobody has a key, so it hands over within seconds and the key rooms are
 *   cleared one by one.</li>
 *   <li>{@code 1223-sim-rushfirst-held}: no key can be had. It does not stand still: one line says why, other work runs, and
 *   with a key on the ground the rush goes on.</li>
 *   <li>{@code 1223-sim-rushfirst-yellow}: Disable After Blood Rush. The yellow room is cleared after the door, then it
 *   switches off.</li>
 *   <li>{@code 1223-sim-rushfirst-party}: Party Secrets. The yellow room is the first pick after the door.</li>
 * </ul>
 */
public class SimAcRushFirst1223Tests implements FabricClientGameTest {
    private static final String CLEAR = "1223-sim-rushfirst-clear";
    private static final String DOOR = "1223-sim-rushfirst-door";
    private static final String HELD = "1223-sim-rushfirst-held";
    private static final String YELLOW = "1223-sim-rushfirst-yellow";
    private static final String PARTY = "1223-sim-rushfirst-party";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    private static final String CLOSE = "autoclosechest.AutoCloseChestConfig";
    private static final String DA = "autosecret.DungeonsAutopilot";
    private static final String MIDAS = "King Midas";
    private static final Set<String> WAY = Set.of("Entrance", "Red Green", "Beams", "Deathmite", "Fairy", "Redstone Warrior",
            "Cages", "Blood");
    private static final String BLOOD_OPEN = "The BLOOD DOOR has been opened!";
    private static final String WITHER_OPEN = "opened a WITHER door!";
    private static final Pattern PICK = Pattern.compile("\\| pick (?:SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern NEXT_ROOM = Pattern.compile("\\[AutoClear\\] next room (.+?) \\(");
    /** Ticks from the Blood Key's drop to its door's opening line: a trip to the key and one to the door, no 3 s stand between. */
    private static final int KEY_TO_DOOR = 70;
    private static final Pattern CLEARED = Pattern.compile("\\[Sim\\] room cleared: (.+?) \\(");
    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : new String[]{CLEAR, DOOR, HELD, YELLOW, PARTY}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        if (!Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "Dungeons Autopilot is cheat build only"));
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        rows.forEach(n -> floor(ctx, n));
        if (!all.isEmpty()) {
            throw new AssertionError(all.size() + " problem(s): " + String.join("; ", all));
        }
    }

    private void floor(ClientGameTestContext ctx, String name) {
        List<String> bad = new ArrayList<>();
        List<String> facts = new ArrayList<>();
        Deque<AutoCloseable> back = new ArrayDeque<>();
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            ctx.runOnClient(mc -> settings(name, back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.QUIZ,
                    Map.of("Three Weirdos", "Ice Fill"))));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return;
            }
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
            if (name.equals(YELLOW) || name.equals(PARTY)) {
                SimAutoClearTests.setSlot(ctx, 2, "SUPERBOOM_TNT");   // for King Midas's altar
                SimAutoClearTests.setSlot(ctx, 3, "HYPERION");        // the Crypt Weapon: a crypt opened with the Superboom wants it
            }
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            ctx.runOnClient(mc -> {
                if (name.equals(DOOR)) {
                    Mod.staticCall("roomsim.SimKeyRoom", "dropWithoutMobs", "Red Green", spot(mc));
                } else if (name.equals(HELD)) {
                    Mod.staticCall("roomsim.SimKeyRoom", "disarm");
                    Mod.staticCall("roomsim.SimRoomState", "markCleared", "Red Green");
                }
            });
            ctx.waitTicks(20);
            run(ctx, name, bad, facts);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    Mod.staticCall(DA, "setOn", false);
                } finally {
                    putBack(back);
                }
                SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer());
            });
            SimMobFloorTests.leave(ctx);
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimMobFloor", "setEnabled", false));
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
            String detail = String.join("; ", facts) + (bad.isEmpty() ? "" : " | FAILED: " + String.join("; ", bad));
            System.out.println("[" + name + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
            Report.caseStarted(name);
            Report.caseFinished(name, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            bad.forEach(b -> all.add(name + ": " + b));
        }
    }

    private static void settings(String name, Deque<AutoCloseable> back) {
        boolean puzzles = name.equals(CLEAR);
        String mode = name.equals(PARTY) ? "PARTY_SECRETS" : name.equals(HELD) ? "CLEAR_THEN_SECRET" : "SECRET_THEN_CLEAR";
        back.push(Mod.with(AS, "AutoEnable", false));
        back.push(Mod.with(AS, "Mode", Mod.enumValue(AS + "$Mode", mode)));
        back.push(Mod.with(AS, "BloodRush", Mod.enumValue(AS + "$BloodRush", name.equals(DOOR) ? "DOOR" : "CLEAR")));
        back.push(Mod.with(AS, "DisableAfterBloodRush", name.equals(YELLOW)));
        back.push(Mod.with(AS, "ClearBeforeSecret", false));
        back.push(Mod.with(AS, "InstaClear", true));
        back.push(Mod.with(AS, "BadRoomsInsta", true));
        back.push(Mod.with(AS, "DoPuzzles", puzzles));
        back.push(Mod.with(AS, "QuizFirst", puzzles));
        back.push(Mod.with(AS, "IceFillFirst", puzzles));
        back.push(Mod.with(AC, "Enabled", true));
        back.push(Mod.with(AC, "PickUpKeys", true));
        back.push(Mod.with(AC, "ClearYellowRoom", true));
        back.push(Mod.with(AP, "AutoPuzzlesMasterEnabled", puzzles));
        back.push(Mod.with(AP, "EtherwarpReposition", true));
        back.push(Mod.with(AP, "AutoPuzzlePathingEnabled", true));
        back.push(Mod.with(AP, "AutoQuizEnabled", puzzles));
        back.push(Mod.with(AP, "AutoIceFillEnabled", puzzles));
        back.push(Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true));
        back.push(Mod.with("puzzlesolvers.IceFillSolverConfig", "Enabled", true));
        // Ice Fill's reward chest: its window left open holds the next step.
        back.push(Mod.with(CLOSE, "Enabled", puzzles));
        back.push(Mod.with(CLOSE, "Auto", puzzles));
    }

    private static void putBack(Deque<AutoCloseable> back) {
        while (!back.isEmpty()) {
            try {
                back.pop().close();
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        }
    }

    /** Where a key can lie in Red Green: a mob's own spot there. */
    private static Vec3 spot(Minecraft mc) {
        BlockPos at = (BlockPos) Mod.staticCall("roomsim.SimLiveMobs", "firstSpot", "Red Green");
        return at == null ? mc.player.position() : Vec3.atBottomCenterOf(at);
    }

    /** What one look at the client says: the room he stands in, and which parts run or are done. */
    private record Now(String room, boolean on, boolean pilot, boolean puzzlesDone) {
        static Now read(boolean puzzles) {
            Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
            int room = (Integer) Mod.call(layout, "currentRoom");
            return new Now(room < 0 ? null : (String) Mod.call(layout, "name", room), (Boolean) Mod.staticCall(DA, "isOn"),
                    (Boolean) Mod.staticCall("autosecret.AutoSecretFeature", "isRunning"),
                    puzzles && (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "done")
                            && (Boolean) Mod.staticCall("roomsim.puzzles.SimIceFillPuzzle", "isComplete"));
        }
    }

    /** The room {@code line} sends him to, from Auto Clear's own picks and the planner's; null for any other line. */
    private static String picked(String line) {
        Matcher m = PICK.matcher(line);
        Matcher n = NEXT_ROOM.matcher(line);
        return m.find() ? m.group(1) : n.find() ? n.group(1) : line.contains("Quiz first: going to it") ? "Quiz" : null;
    }

    private static String sec(int tick) {
        return tick < 0 ? "never" : tick / 20.0 + " s";
    }

    private static void run(ClientGameTestContext ctx, String name, List<String> bad, List<String> facts) {
        Map<String, Integer> visits = new LinkedHashMap<>();
        List<String> cleared = new ArrayList<>();
        String firstPick = null;
        boolean fetched = false;
        boolean goesOn = false;
        boolean done = false;
        int picks = 0;
        int doors = 0;
        int doorsByRun = -1;
        int stuckLines = 0;
        int doorAt = -1;
        int waitAt = -1;
        int stuckAt = -1;
        int pilotAt = -1;
        int keyAt = -1;
        int bloodKeyAt = -1;
        long seen = LogTap.mark();
        ctx.runOnClient(mc -> Mod.staticCall(DA, "setOn", true));
        int t = 0;
        for (; t < 5000 && !done && bad.isEmpty(); t += 2) {
            ctx.waitTicks(2);
            if (t % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                String pick = picked(l);
                Matcher c = CLEARED.matcher(l);
                if (pick != null) {
                    picks++;
                    if (doorAt >= 0 && firstPick == null) {
                        firstPick = pick;
                    }
                    if (doorAt < 0 && stuckAt < 0 && !WAY.contains(pick)) {
                        bad.add("picked " + pick + " at " + sec(t) + ", the Blood door still shut");
                    }
                } else if (c.find()) {
                    cleared.add(c.group(1));
                } else if (l.contains(BLOOD_OPEN)) {
                    doorAt = doorAt < 0 ? t : doorAt;
                } else if (l.contains("its Blood Key drops at ")) {
                    bloodKeyAt = bloodKeyAt < 0 ? t : bloodKeyAt;
                } else if (l.contains(WITHER_OPEN)) {
                    doors++;
                } else if (l.contains("a Wither Key lies in view - going for it")) {
                    fetched = true;
                } else if (l.contains("[AutoClear] at wither door ") && l.contains(" with no key - waiting")) {
                    waitAt = waitAt < 0 ? t : waitAt;
                } else if (l.contains("[Autopilot] the Blood Rush cannot go on (")) {
                    stuckLines++;
                    stuckAt = stuckAt < 0 ? t : stuckAt;
                    if (!name.equals(HELD)) {
                        bad.add("the rush stood aside at " + sec(t) + ": " + l);
                    }
                } else if (l.contains("[Autopilot] the Blood Rush can go on")) {
                    goesOn = true;
                }
            }
            seen = upTo;
            Now now = ctx.computeOnClient(mc -> Now.read(name.equals(CLEAR)));
            if (now.room() != null && visits.putIfAbsent(now.room(), t) == null && doorAt < 0 && stuckAt < 0
                    && !WAY.contains(now.room())) {
                bad.add("in " + now.room() + " at " + sec(t) + ", the Blood door still shut");
            }
            if (now.pilot() && pilotAt < 0) {
                pilotAt = t;
                doorsByRun = doors;
            }
            // (put down during the other work: from the room after it a key in Red Green is out of his view)
            if (name.equals(HELD) && keyAt < 0 && stuckAt >= 0 && visits.keySet().stream().anyMatch(r -> !WAY.contains(r))) {
                keyAt = t;
                ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, spot(mc), false));
            }
            done = switch (name) {
                case CLEAR -> now.puzzlesDone();
                case DOOR -> doorAt >= 0;
                case HELD -> keyAt >= 0 && doors > 0;
                case YELLOW -> !now.on();
                default -> cleared.contains(MIDAS);
            };
        }
        facts.add("rooms " + String.join(", ", visits.entrySet().stream().map(e -> e.getKey() + " " + sec(e.getValue())).toList())
                + "; cleared " + cleared + "; Blood Key down " + sec(bloodKeyAt) + ", Blood door open " + sec(doorAt)
                + ", over at " + sec(t));
        if (!bad.isEmpty()) {
            return;
        }
        if (!done) {
            bad.add("not finished in " + sec(t));
        }
        if (picks == 0 || !name.equals(HELD) && doorAt < 0) {
            bad.add(picks + " pick(s), Blood door open " + sec(doorAt) + ": nothing was tested");
        }
        if (!name.equals(DOOR) && !name.equals(HELD) && (bloodKeyAt < 0 || doorAt - bloodKeyAt > KEY_TO_DOOR)) {
            bad.add("the Blood door opened " + (doorAt - bloodKeyAt) + " ticks after its key dropped in the last room, want "
                    + KEY_TO_DOOR + " at most: the rush did not go for the key at once");
        }
        switch (name) {
            case CLEAR -> {
                List<String> three = visits.keySet().stream().filter(Set.of("Quiz", "Ice Fill", MIDAS)::contains).toList();
                if (three.isEmpty() || !three.getFirst().equals("Quiz")) {
                    bad.add("after the rush the Quiz was not first: " + three);
                }
            }
            case DOOR -> {
                facts.add("the door run opened " + doorsByRun + " door(s), stood at the next from " + sec(waitAt)
                        + ", the planner took over at " + sec(pilotAt));
                if (!fetched || doorsByRun != 1) {
                    bad.add("the door run did not fetch the key lying there and open one door with it");
                }
                if (waitAt < 0 || pilotAt < waitAt || pilotAt - waitAt > 120) {
                    bad.add("no hand-over within 6 s of standing at a door without a key");
                }
                if (!cleared.containsAll(List.of("Beams", "Deathmite", "Redstone Warrior", "Cages"))) {
                    bad.add("a key room was not cleared");
                }
            }
            case HELD -> {
                facts.add("at the door from " + sec(waitAt) + ", other work from " + sec(stuckAt) + ", a key down at " + sec(keyAt));
                if (cleared.isEmpty()) {
                    bad.add("no other room was cleared before the rush went on");
                }
                if (waitAt < 0 || stuckAt < waitAt || stuckAt - waitAt > 140 || stuckLines != 1 || !goesOn) {
                    bad.add("want one line within 7 s saying why the rush cannot go on (got " + stuckLines
                            + "), and the rush going on with a key on the ground (" + goesOn + ")");
                }
            }
            case YELLOW -> {
                String why = String.valueOf(Mod.field(DA, "lastOffReason"));
                facts.add("off: " + why);
                if (!cleared.contains(MIDAS) || !why.equals("Disable After Blood Rush") || visits.containsKey("Quiz")
                        || visits.containsKey("Ice Fill")) {
                    bad.add("wanted the yellow room cleared, then off by Disable After Blood Rush, no puzzle visited");
                }
            }
            default -> {
                facts.add("first pick after the door " + firstPick);
                if (!MIDAS.equals(firstPick)) {
                    bad.add("the yellow room was not the first pick after the Blood door");
                }
            }
        }
    }
}
