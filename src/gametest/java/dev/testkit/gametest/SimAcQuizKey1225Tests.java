package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * killer560 2026-12-25: "I have do quiz on, but it didn't go out of its way to open quiz, so quiz was the very last room
 * cleared." His own floor in the sim ({@link RushFloors1223#QUIZ_KEYS}): the Quiz is behind wither door 27, that one behind
 * wither door 29, and their keys are in Overgrown and in Well, next to the Entrance. No key is held at the start.
 * <ul>
 *   <li>{@code 1225-sim-quizkey-chain}: his settings (Solo 300, Quiz First, no Blood Rush). Well for its key is the first
 *   room gone to, each door opens right after its key, no room off that way is stood in and the Quiz begins. The tracker
 *   lists what is left from the start.</li>
 *   <li>{@code 1225-sim-quizkey-far}: the same from Steps, three rooms away, no chunk of Well or its door on the client.</li>
 *   <li>{@code 1225-sim-quizkey-icefill}: the same for Ice Fill First, Ice Fill in place of the Quiz.</li>
 *   <li>{@code 1225-sim-quizkey-autoclear}: the same for Auto Clear alone.</li>
 *   <li>{@code 1225-sim-quizkey-nokey}: Well gives no key. It is cleared for it once, said once, and other rooms follow; a
 *   key found later opens the door before anything else is picked.</li>
 *   <li>{@code 1225-sim-quizkey-noroom}: Well is cleared already, so no room is known to hold the key. Other rooms run, and
 *   a key found later opens the door before anything else is picked.</li>
 *   <li>{@code 1225-sim-quizkey-board}: the key turns up while he is out of Tic Tac Toe during the computer's turn. The door
 *   opens before he goes back to the board, and the board is still played to its end.</li>
 * </ul>
 */
public class SimAcQuizKey1225Tests implements FabricClientGameTest {
    private static final String CHAIN = "1225-sim-quizkey-chain";
    private static final String FAR = "1225-sim-quizkey-far";
    private static final String ICE = "1225-sim-quizkey-icefill";
    private static final String CLEAR = "1225-sim-quizkey-autoclear";
    private static final String NOKEY = "1225-sim-quizkey-nokey";
    private static final String NOROOM = "1225-sim-quizkey-noroom";
    private static final String BOARD = "1225-sim-quizkey-board";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    private static final String MAP = "livemap.LiveMapConfig";
    private static final String DA = "autosecret.DungeonsAutopilot";
    private static final String AUTO = "autoclear.AutoClearFeature";
    private static final String WELL = "Well";
    private static final int[] DOORS = {29, 27};
    private static final Set<String> WAY = Set.of("Entrance", WELL, "Overgrown", "Dip", "Perch");
    /** The rooms between Steps and Well. */
    private static final Set<String> FAR_WAY = Set.of("Steps", "Atlas", "Deathmite");
    /** Ticks from a key's pickup to its door open: a trip across one room, the click and the ~14 ticks a door takes. */
    private static final int KEY_TO_DOOR = 100;
    /** Ticks from the last door to the goal, two rooms on. */
    private static final int DOOR_TO_GOAL = 200;
    private static final String FOR_ITS_KEY = " for its key";
    private static final Pattern KEY_ROOM = Pattern.compile("(?:Quiz|Ice Fill) first \\(the key to wither door \\d+\\): clear (.+?) \\("
            + "|next room (.+?) \\(Quiz first: the key to wither door \\d+\\)");
    private static final Pattern PICK = Pattern.compile("\\| pick (?:SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern NEXT_ROOM = Pattern.compile("\\[AutoClear\\] next room (.+?) \\(");
    private final List<String> all = new ArrayList<>();

    /** Log lines whose ticks are kept. */
    private enum Line {
        KEY(" has obtained Wither Key"), DOOR("opened a WITHER door!"), NO_KEY("first: no key for wither door 29 from Well"),
        NO_WAY(" and no key for it can be had now"), GAP(" meanwhile (visit ~"), LEFT("left for what goes first"),
        BACK(" done - back to the board"), OVER("TicTacToe: game over");

        private final String text;

        Line(String text) {
            this.text = text;
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : new String[]{CHAIN, FAR, ICE, CLEAR, NOKEY, NOROOM, BOARD}) {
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
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.QUIZ_KEYS,
                    name.equals(ICE) ? Map.of("Quiz", "Ice Fill") : Map.of())));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return;
            }
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            ctx.waitTicks(20);
            setUp(ctx, name, bad, facts);
            if (bad.isEmpty()) {
                run(ctx, name, bad, facts);
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                try {
                    Mod.staticCall(DA, "setOn", false);
                    Mod.staticCall(AUTO, "cancel");
                } finally {
                    SimAcRushFirst1223Tests.putBack(back);
                }
                SimAcBloodFirst1118Tests.clearKeys(mc.getSingleplayerServer());
            });
            SimMobFloorTests.leave(ctx);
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
        // Before the world opens, the login tells the server: the whole floor is on the map from the start, as on his.
        var render = Minecraft.getInstance().options.renderDistance();
        int was = render.get();
        render.set(16);
        back.push(() -> render.set(was));
        if (name.equals(FAR)) {
            // Either one keeps every chunk he has had. Mod.with would put back what the getters say, which is false while the
            // Interactive Map is off.
            Object map = Mod.cfg(MAP);
            Object cache = Mod.cfg("chunkcache.ChunkCacheConfig");
            boolean kept = (Boolean) Mod.call(map, "isKeepChunksLoadedRaw");
            boolean cached = (Boolean) Mod.call(cache, "isEnabledRaw");
            Mod.call(map, "setKeepChunksLoaded", false);
            Mod.call(cache, "setEnabled", false);
            back.push(() -> {
                Mod.call(map, "setKeepChunksLoaded", kept);
                Mod.call(cache, "setEnabled", cached);
            });
        }
        boolean ice = name.equals(ICE);
        boolean ttt = name.equals(BOARD) || name.equals(NOKEY) || name.equals(NOROOM);
        back.push(Mod.with(AS, "AutoEnable", false));
        back.push(Mod.with(AS, "Mode", Mod.enumValue(AS + "$Mode", name.equals(BOARD) ? "SECRET_THEN_CLEAR" : "SOLO_300")));
        back.push(Mod.with(AS, "BloodRush", Mod.enumValue(AS + "$BloodRush", "NONE")));
        back.push(Mod.with(AS, "InstaClear", true));
        back.push(Mod.with(AS, "BadRoomsInsta", false));
        back.push(Mod.with(AS, "TicTacToeGaps", true));
        back.push(Mod.with(AS, "LeavePuzzleWaits", true));
        back.push(Mod.with(AS, "DoPuzzles", true));
        back.push(Mod.with(AS, "QuizFirst", !ice));
        back.push(Mod.with(AS, "IceFillFirst", ice));
        back.push(Mod.with(AC, "Enabled", true));
        back.push(Mod.with(AC, "PickUpKeys", true));
        back.push(Mod.with(AC, "ClearYellowRoom", true));
        back.push(Mod.with(AP, "AutoPuzzlesMasterEnabled", true));
        back.push(Mod.with(AP, "EtherwarpReposition", true));
        back.push(Mod.with(AP, "AutoPuzzlePathingEnabled", true));
        back.push(Mod.with(AP, "AutoQuizEnabled", !ice));
        back.push(Mod.with(AP, "AutoIceFillEnabled", ice));
        back.push(Mod.with(AP, "AutoTicTacToeEnabled", ttt));
        back.push(Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true));
        back.push(Mod.with("puzzlesolvers.IceFillSolverConfig", "Enabled", true));
        back.push(Mod.with("puzzlesolvers.TicTacToeSolverConfig", "Enabled", true));
    }

    private static void setUp(ClientGameTestContext ctx, String name, List<String> bad, List<String> facts) {
        if (name.equals(NOKEY) || name.equals(NOROOM) || name.equals(BOARD)) {
            Set<String> left = name.equals(BOARD) ? Set.of("Pit", "Pressure Plates") : null;
            List<String> done = SimAutoClearTests.floor(ctx).stream().filter(r -> r.mob() && !r.cleared()
                    && (left == null ? name.equals(NOROOM) && r.name().equals(WELL) : !left.contains(r.name())))
                    .map(SimAutoClearTests.Room::name).toList();
            ctx.runOnClient(mc -> {
                Mod.staticCall("roomsim.SimKeyRoom", "disarm");
                done.forEach(n -> Mod.staticCall("roomsim.SimRoomState", "markCleared", n));
                if (name.equals(BOARD)) {
                    Mod.staticCall("roomsim.SimScore", "creditRoomSecrets", "test", Mod.staticCall("roomsim.SimScore", "secretsTotal"));
                }
            });
        }
        String stand = name.equals(FAR) ? "Steps" : name.equals(BOARD) ? "Tic Tac Toe" : null;
        if (stand != null) {
            if (name.equals(FAR)) {
                ctx.runOnClient(mc -> mc.options.renderDistance().set(3));
            }
            // From the north half of Steps a corner of Well is within 3 chunks.
            for (int[] d : name.equals(FAR) ? new int[][]{{0, 0}, {-9, 9}, {9, 9}}
                    : new int[][]{{0, 0}, {-9, -9}, {9, -9}, {-9, 9}, {9, 9}}) {
                if (!stand.equals(room(ctx))) {
                    SimTrapRoutes1121Tests.standOnTile(ctx, name.equals(FAR) ? 2 : 1, name.equals(FAR) ? 5 : 4, d[0], d[1]);
                    ctx.waitTicks(20);
                }
            }
            if (!stand.equals(room(ctx))) {
                bad.add("setup: he stands in " + room(ctx) + ", not in " + stand);
            }
        }
        if (name.equals(FAR)) {
            for (int i = 0; i < 400 && !ctx.computeOnClient(SimAcQuizKey1225Tests::wellChunks).isEmpty(); i++) {
                ctx.waitTicks(1);
            }
            List<String> left = ctx.computeOnClient(SimAcQuizKey1225Tests::wellChunks);
            if (!left.isEmpty() || ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.cfg(MAP), "isInteractiveMapEnabled"))) {
                bad.add("setup: chunks " + left + " of Well are still on the client, or the Interactive Map is on; he stands at "
                        + ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString()));
            } else {
                facts.add("no chunk of Well or its door on the client at the start");
            }
        }
        ctx.waitTicks(20);
        for (int door : DOORS) {
            if (!locked(ctx, door)) {
                bad.add("setup: wither door " + door + " does not read as shut");
            }
        }
    }

    /** The chunks of Well's three tiles and of the wither door beside it that are on the client. */
    private static List<String> wellChunks(Minecraft mc) {
        List<String> out = new ArrayList<>();
        for (int cx = -74 >> 4; cx <= -10 >> 4; cx++) {
            for (int cz = -168 >> 4; cz <= -106 >> 4; cz++) {
                if ((Boolean) Mod.staticCall("util.ClientChunks", "isLoaded", mc.level, cx, cz)) {
                    out.add(cx + "," + cz);
                }
            }
        }
        return out;
    }

    private static boolean locked(ClientGameTestContext ctx, int door) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.staticCall("livemap.DungeonLayout", "capture"), "isLocked", door));
    }

    private static String room(ClientGameTestContext ctx) {
        return SimTrapRoutes1121Tests.liveRoomName(ctx);
    }

    private static String sec(int tick) {
        return tick < 0 ? "never" : tick / 20.0 + " s";
    }

    /** What the run's log said: every room chosen, and the ticks of each {@link Line}. */
    private static final class Seen {
        private final List<String> chosen = new ArrayList<>();
        private final List<Integer> chosenAt = new ArrayList<>();
        private final Map<Line, List<Integer>> lines = new EnumMap<>(Line.class);
        private long mark = LogTap.mark();

        private void read(int t) {
            long upTo = LogTap.mark();
            for (String l : LogTap.between(mark, upTo)) {
                Matcher key = KEY_ROOM.matcher(l);
                Matcher pick = PICK.matcher(l);
                Matcher next = NEXT_ROOM.matcher(l);
                String to = key.find() ? (key.group(1) == null ? key.group(2) : key.group(1)) + FOR_ITS_KEY
                        : pick.find() ? pick.group(1) : next.find() ? next.group(1) : null;
                if (to != null) {
                    chosen.add(to);
                    chosenAt.add(t);
                }
                for (Line line : Line.values()) {
                    // The mod's own pickup line quotes the game's: one key, not two.
                    if (l.contains(line.text) && !(line == Line.KEY && l.contains(" picked up ("))) {
                        lines.computeIfAbsent(line, k -> new ArrayList<>()).add(t);
                    }
                }
            }
            mark = upTo;
        }

        private List<Integer> at(Line line) {
            return lines.getOrDefault(line, List.of());
        }

        /** The first tick {@code line} was said at or after {@code from}; -1 never. */
        private int first(Line line, int from) {
            return at(line).stream().filter(t -> t >= from).findFirst().orElse(-1);
        }

        /** The rooms chosen in the ticks after {@code from} and before {@code to}. */
        private List<String> chosenBetween(int from, int to) {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < chosen.size(); i++) {
                if (chosenAt.get(i) > from && chosenAt.get(i) < to) {
                    out.add(chosen.get(i));
                }
            }
            return out;
        }

        private String story() {
            List<String> out = new ArrayList<>();
            for (int i = 0; i < chosen.size() && i < 14; i++) {
                out.add(chosen.get(i) + " " + sec(chosenAt.get(i)));
            }
            return "chosen " + out + "; keys at " + at(Line.KEY).stream().map(SimAcQuizKey1225Tests::sec).toList() + ", doors open at "
                    + at(Line.DOOR).stream().map(SimAcQuizKey1225Tests::sec).toList();
        }
    }

    private static void run(ClientGameTestContext ctx, String name, List<String> bad, List<String> facts) {
        boolean chain = !name.equals(NOKEY) && !name.equals(NOROOM) && !name.equals(BOARD);
        Map<String, Integer> visits = new LinkedHashMap<>();
        Seen seen = new Seen();
        int goalAt = -1;
        int givenAt = -1;
        int planAt = -1;
        ctx.runOnClient(mc -> {
            if (name.equals(CLEAR)) {
                Mod.staticCall(AUTO, "start");
            } else {
                Mod.staticCall(DA, "setOn", true);
            }
        });
        int t = 0;
        for (boolean over = false; t < 3000 && !over; t++) {
            ctx.waitTicks(1);
            if (t % 20 == 0) {
                ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
            }
            seen.read(t);
            if (planAt < 0 && ctx.computeOnClient(mc -> Mod.staticCall("autoroutes.RunPlan", "active")) != null) {
                planAt = t;
            }
            String in = room(ctx);
            if (in != null) {
                visits.putIfAbsent(in, t);
            }
            if (chain) {
                over = name.equals(ICE) ? "Ice Fill".equals(in)
                        : ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "started"));
                goalAt = over ? t : -1;
            } else if (givenAt < 0) {
                // The key turns up once other work runs; on the board's row in the middle of a visit to another room.
                int from = name.equals(BOARD) ? seen.first(Line.GAP, 0) : seen.first(name.equals(NOKEY) ? Line.NO_KEY : Line.NO_WAY, 0);
                if (from >= 0 && (name.equals(BOARD) || t >= from + 40 && !seen.chosenBetween(from - 1, t).isEmpty())) {
                    givenAt = t;
                    ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, mc.player.position(), false));
                }
            } else {
                over = seen.first(name.equals(BOARD) ? Line.OVER : Line.DOOR, givenAt) >= 0;
            }
        }
        facts.add(seen.story());
        facts.add("rooms " + String.join(", ", visits.entrySet().stream().map(e -> e.getKey() + " " + sec(e.getValue())).toList()));
        if (chain) {
            chain(name, visits, seen, goalAt, bad, facts);
            facts.add("the tracker's plan is up from " + sec(planAt));
            if (!name.equals(CLEAR) && (planAt < 0 || planAt > 20)) {
                bad.add("the tracker had no plan in the run's first second");
            }
        } else {
            later(name, seen, givenAt, bad, facts);
        }
    }

    private static void chain(String name, Map<String, Integer> visits, Seen seen, int goalAt, List<String> bad, List<String> facts) {
        String goal = name.equals(ICE) ? "Ice Fill" : "Quiz";
        facts.add(goal + " begun at " + sec(goalAt));
        Set<String> way = new HashSet<>(WAY);
        way.add(goal);
        if (name.equals(FAR)) {
            way.addAll(FAR_WAY);
        }
        if (seen.chosen.isEmpty() || !seen.chosen.getFirst().equals(WELL + FOR_ITS_KEY)) {
            bad.add("the first room gone to was " + (seen.chosen.isEmpty() ? "none" : seen.chosen.getFirst()) + ", want " + WELL
                    + FOR_ITS_KEY);
        }
        List<String> off = visits.keySet().stream().filter(r -> !way.contains(r)).toList();
        List<String> other = seen.chosen.stream().filter(r -> !way.contains(r.replace(FOR_ITS_KEY, ""))).distinct().toList();
        if (!off.isEmpty() || !other.isEmpty()) {
            bad.add("off the way to the " + goal + " before it began: stood in " + off + ", chose " + other);
        }
        List<Integer> keys = seen.at(Line.KEY);
        List<Integer> doors = seen.at(Line.DOOR);
        if (goalAt < 0 || keys.size() != DOORS.length || doors.size() != DOORS.length) {
            bad.add("want " + DOORS.length + " keys, as many doors and the " + goal + ", got " + keys.size() + " key(s), " + doors.size()
                    + " door(s), the " + goal + " " + sec(goalAt));
            return;
        }
        for (int i = 0; i < DOORS.length; i++) {
            if (doors.get(i) - keys.get(i) > KEY_TO_DOOR) {
                bad.add("wither door " + DOORS[i] + " opened " + (doors.get(i) - keys.get(i)) + " ticks after its key, want "
                        + KEY_TO_DOOR + " at most");
            }
        }
        if (goalAt - doors.getLast() > DOOR_TO_GOAL) {
            bad.add("the " + goal + " began " + (goalAt - doors.getLast()) + " ticks after the last door, want " + DOOR_TO_GOAL + " at most");
        }
    }

    private static void later(String name, Seen seen, int givenAt, List<String> bad, List<String> facts) {
        int keyAt = givenAt < 0 ? -1 : seen.first(Line.KEY, givenAt);
        int doorAt = keyAt < 0 ? -1 : seen.first(Line.DOOR, keyAt);
        long forKey = seen.chosen.stream().filter((WELL + FOR_ITS_KEY)::equals).count();
        facts.add("a key given at " + sec(givenAt) + ", taken " + sec(keyAt) + ", the door open " + sec(doorAt));
        if (doorAt < 0) {
            bad.add("want a key taken later and the door opened with it");
            return;
        }
        // One tick for a choice made as the key was taken.
        List<String> between = seen.chosenBetween(keyAt + 1, doorAt);
        if (!between.isEmpty()) {
            bad.add("with the key in hand " + between + " went before the door");
        }
        switch (name) {
            case NOKEY -> {
                if (forKey != 1 || seen.at(Line.NO_KEY).size() != 1 || !seen.chosen.getFirst().equals(WELL + FOR_ITS_KEY)) {
                    bad.add("want " + WELL + " gone to once for its key, first of all, and one line that it gave none; got " + forKey
                            + " time(s) and " + seen.at(Line.NO_KEY).size() + " line(s)");
                }
            }
            case NOROOM -> {
                if (forKey != 0 || seen.at(Line.NO_WAY).stream().filter(t -> t < givenAt).count() != 1) {
                    bad.add("want no room gone to for a key and one line saying so before the key, got " + forKey + " and "
                            + seen.at(Line.NO_WAY));
                }
            }
            default -> {
                int left = seen.first(Line.LEFT, givenAt);
                int back = seen.first(Line.BACK, givenAt);
                int over = seen.first(Line.OVER, givenAt);
                facts.add("the gap left " + sec(left) + ", back to the board " + sec(back) + ", its game over " + sec(over));
                if (left < 0 || back >= 0 && back < doorAt || over < doorAt) {
                    bad.add("want the door before the board, then the board played to its end");
                }
            }
        }
    }
}
