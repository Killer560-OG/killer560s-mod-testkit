package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.minecraft.core.BlockPos;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dungeon Autopilot's room plan (acplan-1121, killer560 2026-11-21: Solo 300 "plan clear vs secrets per room to reach score
 * 300 fastest" instead of clearing the whole map and then touring it again for secrets; Party Secrets the same planning;
 * "add an option to clear room before secreting it").
 * <ul>
 *   <li>1121-logic-acplan-fastest: the planner on made-up rooms on a line: Solo visits each room once (clear, then its
 *   route) and takes only the secrets the need asks for; Party goes for its secrets in the least-travel order with no
 *   clears, or with Clear Room Before Secreting each secret room's clear right before its route; the two fixed orders.</li>
 *   <li>1121-sim-acplan-solo: a whole Solo run on 1118-sim-acbloodfirst's fixed F7 with a one-node route in every secret
 *   room (each route's secrets credited when it is picked): no room is visited twice (its clear and route in one visit),
 *   and (autopilot-menu-1126, killer560 2026-11-26: "its far better to clear a room then secret it and do it that way")
 *   a room's secrets are taken before the next room's clear begins, with at least 6 rooms really cleared (the sim's
 *   "room cleared" line) and 3 routes really run. The run's ticks to the finish are printed for the base-vs-branch
 *   comparison.</li>
 *   <li>1126-sim-autopilot-instaclear (autopilot-menu-1126): the same floor twice with 4 or 5 mob rooms (no key, off the
 *   blood rush path) and one blood rush room armed as insta rooms the map has not shown: with Allow Insta Clearing ON at
 *   least 3 armed rooms are really insta cleared (the sim's "insta cleared" line; 3 since autopilot-instaclear-oldcase-1126:
 *   a room the map shows after he stood next door 8-10 ticks, e.g. while taking the neighbor's insta clear, is not an insta
 *   clear, and the 5 biggest rooms on this floor touch each other) and no fewer than OFF, the rush room is left out ("a
 *   blood rush room") and never credited, and the ON run is really faster than OFF (ticks of both printed).</li>
 *   <li>1126-sim-instacost-all (autopilot-instaclear-roomcost-1126): the fixed floor with every mob room that can be insta
 *   cleared (no key, off the blood rush path) armed and Allow Insta Clearing ON: at least {@code testkit.instacostMin}
 *   (default 5; the base branch did 4) are really insta cleared (the sim's own "insta cleared" line, fired at the room's first entry, before any
 *   mob in it can die); ticks and the count printed for the base-vs-branch comparison.</li>
 *   <li>1127-sim-instapick-big (instaclear-pick-1127): the same run; no "insta clear X first" swap gives up a bigger armed room.</li>
 *   <li>1126-sim-instacost-quiz / -icefill (killer560 2026-11-26: "it should insta-clear that room before it and then go
 *   into quiz"): with Quiz First or Ice Fill First, the mob rooms the trip there would show (on its door path or next to
 *   it) are armed. Run OFF then ON: ON insta clears at least one of them, picked by that trip's own decide ("insta clear X
 *   first: the way to ..."), before the trip's goal (the Quiz started, the Ice Fill trip decided), and ON reaches that
 *   goal no later than OFF plus one measured kill clear (the room's own clear it saved).</li>
 *   <li>1126-sim-instacost-bloodfirst (killer560 2026-12-23: "It should do the full Blood Rush before it does any of the
 *   other things"): with Blood First, the mob rooms next to the rush path (never a rush room) are armed. ON picks and
 *   insta clears none of them before the Blood door is open, and opens it no later than OFF plus one kill clear.</li>
 *   <li>1121-sim-acplan-clearfirst: skipped since autopilot-menu-1126 (Clear First was removed; Clear Then Secret is the
 *   clear-everything-first order, 1121-sim-acplan-clearthensecret).</li>
 *   <li>1121-sim-acplan-party-clearfirst: the same floor in Party with Clear Room Before Secreting on: every secret pick in
 *   a mob room comes right after that room's clear, at least two such visits, none secreted before its clear.</li>
 *   <li>1121-sim-acplan-party-secrets: Party with it off: no clear is picked before the last secret route.</li>
 * </ul>
 */
public class SimAcPlan1121Tests implements FabricClientGameTest {
    private static final String LOGIC = "1121-logic-acplan-fastest";
    private static final String SOLO = "1121-sim-acplan-solo";
    private static final String PARTY_ON = "1121-sim-acplan-party-clearfirst";
    private static final String PARTY_OFF = "1121-sim-acplan-party-secrets";
    private static final String CLEAR_THEN = "1121-sim-acplan-clearthensecret";
    private static final String CLEAR_FIRST = "1121-sim-acplan-clearfirst";
    /** Save Room Before Blood off: that room's secrets come when their turn does and other rooms follow them. */
    private static final String SAVE_OFF = "1225-sim-acplan-saveblood-off";
    /** The solo case (Save Room Before Blood on) on a client that is never sent the far rooms. */
    private static final String FAR = "1229-sim-acplan-saveblood-far";
    private static final String CHUNK_CACHE = "com.killer560.hub.chunkcache.ChunkCacheConfig";
    private boolean far;
    private String farFacts = "";
    private int farUnloaded;
    private boolean cacheWas;
    /**
     * Auto Crypt (Dungeons Autopilot switch, Solo 300). Runs on the fixed floor with a Superboom in the hotbar; the
     * floor's routes never reach the S+ need.
     * <ul>
     *   <li>kill: Auto Crypt on. Routes go first, then a crypt trip is taken, Auto Clear opens a tomb (its own opened
     *       line and the sim's superboom line, the server's side of the click) and the sim's crypt count rises.</li>
     *   <li>routescover: every route also carries three CRYPT nodes, so the routes planned give the five crypts: the
     *       planner says so, and no crypt trip starts while it says so.</li>
     *   <li>scoremet: every secret is counted before the start, so the score needs no more points: the planner says so
     *       and the whole run takes no crypt trip.</li>
     *   <li>off: Auto Crypt off. No Auto Crypt line and no crypt trip; the routes still run.</li>
     * </ul>
     */
    private static final String CRYPT_KILL = "1128-sim-autocrypt-kill";
    private static final String CRYPT_COVER = "1128-sim-autocrypt-routescover";
    private static final String CRYPT_MET = "1128-sim-autocrypt-scoremet";
    private static final String CRYPT_OFF = "1128-sim-autocrypt-off";
    /**
     * From 300 on, Auto Crypt goes on until the tab counts five crypts or no known one is left. The clear opens crypts on its
     * way, so the sim's tab is held at five for the first ten rooms (no tomb is used up), then at one until the first trip.
     */
    private static final String CRYPT_FIVE = "1223-sim-autocrypt-tofive";
    /**
     * As in his 11:42 AM run of 2026-12-25 the tab counts five crypts and the score's own count is behind (held at 0 here): a trip
     * finds nothing to open. No room may get a second one.
     */
    private static final String CRYPT_ONCE = "1226-sim-autocrypt-norepeat";
    /**
     * His 11:44 AM run of 2026-12-25: the fifth crypt was dead but the tab still counted four, and the plan sent him to open
     * another tomb. Here the tab is held at one, the floor's Prince is one more, and three kills are heard (anew each tick)
     * until ten seconds after the planner first speaks: that makes five, and no trip may be planned meanwhile. Then the tab
     * never follows, and the plan must want crypts again. The tab is held so the run's own tombs cannot make the five.
     */
    private static final String CRYPT_HEARD = "1227-sim-autocrypt-heardkill";
    /** Five crypts counted before the start: the Autopilot's routes pass their CRYPT node in the tick they reach it. */
    private static final String CRYPT_COUNTED = "1228-sim-autocrypt-counted";
    private static final List<String> CRYPT_CASES = List.of(CRYPT_KILL, CRYPT_COVER, CRYPT_MET, CRYPT_OFF, CRYPT_FIVE, CRYPT_ONCE,
            CRYPT_HEARD, CRYPT_COUNTED);
    private static final String CRYPT_LOGIC = "1128-logic-autocrypt";
    private static final Pattern CRYPT_GO = Pattern.compile("\\[Autopilot\\] Auto Crypt: going for a tomb in (.+?) \\(");
    private static final Pattern CRYPT_END = Pattern.compile("\\[Autopilot\\] Auto Crypt: tomb trip in .+? (done|not reached) - tab crypts (-?\\d+) -> (-?\\d+)");
    private static final Pattern CRYPT_SAY = Pattern.compile("\\[Autopilot\\] Auto Crypt: (.+?) \\(tab counts (\\d+), the routes planned give (\\d+), (\\d+) known");
    /** Insta Clear First (killer560 2026-11-21): a known insta entry whose warp tile is a room next to the target with
     *  no door between them (his 11-21 log: every known entry read "none matched", the from-room filter wanted a door
     *  path of 1-2 rooms). Plain Auto Secret with Insta Clear on must take that entry before anything else. */
    private static final String INSTA = "1121-sim-acplan-insta-warptile";
    private static final String INSTA_AP = "1126-sim-autopilot-instaclear";
    private static final String COST_ALL = "1126-sim-instacost-all";
    /** instaclear-pick-1127: COST_ALL's run, judged by its biggest credited room (see the class doc). */
    private static final String COST_BIG = "1127-sim-instapick-big";
    /** acbadrooms-1202: Intentionally Insta Clear Bad Rooms, OFF then ON on COST_ALL's floor with every mob room armed. */
    private static final String BADROOMS = "1202-sim-badrooms";
    private static final String COST_QUIZ = "1126-sim-instacost-quiz";
    private static final String COST_ICE = "1126-sim-instacost-icefill";
    private static final String COST_BLOOD = "1126-sim-instacost-bloodfirst";
    private static final String ICE_SOLVER = "1127-sim-ap-icefill-solver";
    /**
     * 1129-sim-instacost-quiz-mapwait (instaquiz-1129, killer560 2026-11-29: "it never goes and insta cleared a room from
     * green ... it should have insta cleared pit"): COST_QUIZ with the dungeon map read only after the start. His 17:05 run
     * made its first decision before the map was calibrated, so no room read as unshown and the Quiz trip went through Pit
     * without insta clearing it. Here the sim holds its map ({@code SimKeyRoom.holdMapForTest}, absent on origin) and the
     * rooms are armed 10 ticks after the start: the first decision must wait for the map, so the first clear pick is an
     * armed room that is insta cleared (origin's first pick, made before the map, was a kill clear of another room).
     */
    private static final String MAPWAIT = "1129-sim-instacost-quiz-mapwait";
    /**
     * 1223-sim-quizfirst-tombs: COST_QUIZ's trip with Allow Insta Clearing on and a Superboom and a Hyperion in the hotbar. A
     * prince's tomb or a crypt is Auto Clear's last step, so on the way to the Quiz the hold is on in every tick an Auto Clear
     * runs and no tomb is opened. Origin set the hold only in the decision a Quiz First trip never makes, and opened every tomb
     * it passed (8 and 9 seconds in his two such runs of 12-23). His runs went to the Quiz with their first decision; here a
     * plain one comes first, so the hold is put back to a run's start whenever Quiz First sets out for its next door, and at
     * least one clear must be picked by Quiz First itself.
     */
    private static final String QUIZ_TOMBS = "1223-sim-quizfirst-tombs";
    /**
     * 1129-sim-autopilot-300-midstep (killer560 2026-12-02: "once it has 300 score, it should continue working. It doesnt
     * need to stop once it hits 300 score. It should keep going."): Solo 300; at the start of the first Auto Clear after 2 s
     * the sim's score is pushed (every room counted, all but twelve secrets, five crypts) and the calculator held at 305
     * (the sim's puzzle penalty keeps its own tab under 300). That room's clear runs to its end, "300 reached - carrying
     * on" follows, then routes and clears go on, and the run ends by itself with nothing left it can reach and no mob room
     * uncleared. From 11-29 until that rule 300 cut the clear short and ended the run: a jar of those days fails here.
     */
    private static final String MID300 = "1129-sim-autopilot-300-midstep";
    /**
     * 1129-sim-autopilot-secret-need (ap-score-overshoot-1129, killer560 11-30: "why does it keep finishing so far above 300
     * score?"): Solo 300; every route holds its start node 8 s (a DELAY await, so it is still running). On the first route
     * the sim credits every secret of the floor and five crypts, rooms untouched: the S+ needs no more secrets while the
     * calculator still reads under 300. The route must be stopped ("the S+ needs no more secrets") within 60 ticks and before
     * it finishes; origin ran it to its end (his runs took 3-6 spare secrets that way and ended at 303-306).
     */
    private static final String NEED = "1129-sim-autopilot-secret-need";
    /**
     * 1129-sim-autopilot-chestblood (chestrule-blood-1129, killer560 2026-11-29: Autopilot opened blood with Red Green
     * uncleared): Solo run; 2 s in, the chest rule is told a chest was grabbed in an uncleared mob room (noteChest) and its
     * clock is held at "3.5 s after the chest" every tick, so the 30 s come-back never falls due (as in his run, which went
     * from the chest to "nothing left" in 25 s). The room counts as cleared in the Autopilot's eyes while the map shows it
     * uncleared: with nothing else left it must clear it and only then go for the blood door ("the blood door is the last
     * thing"); origin finishes, and opens blood, with the room uncleared. With the Blood Key dropped in the room he stands
     * in, Solo 300 opens the door on the way ("blood any time"): then the run must still not end with the room uncleared.
     */
    private static final String CHESTBLOOD = "1129-sim-autopilot-chestblood";
    private static final String CHEST_RULE = "com.killer560.hub.autoclear.ChestClearRule";
    /**
     * 1203-sim-ap-mw-floors (acplan-mw-1203, killer560 12-03: "at up to 10 warps a tick distance barely matters"): whole Solo
     * 300 Autopilot runs on three sim floors (1118's fixed F7, 1122-sim-ac-killplan's and 1127-sim-ac-presneak's; a fourth,
     * 1127-sim-ac-hypehops', with -PapmwFloors=4) with Multi Warp for Auto Routes OFF, Blink (Auto Charge) and No Blink, so the
     * trips BETWEEN rooms count. Prints one {@code APMW <mode> <floor> 300 at <s> s, blood at <s> s, key at <s> s} line a
     * run and an {@code APMW-TOTAL <mode>} line; read against another jar's run (killer560s-mod-logs/acplan-mw-1203/report.md).
     * The sim's tab never reaches 300 (its puzzles count against it), so every run takes the whole floor: each run prints
     * every new score with its tick ({@code APMW-SCORE}) and the times compare the ticks to the same score. Asserts every run
     * ended by itself with a score.
     */
    private static final String MW_FLOORS = "1203-sim-ap-mw-floors";
    /**
     * 1203-sim-ap-solo300-blood (solo300-blood-best-1203, killer560 12-03: "open at the best time to still get 300 score"):
     * judged on 1203-sim-ap-mw-floors' runs (or floor 1 off and No Blink when named alone): on the floors whose blood door
     * needs the Blood Key, with the key held before the run's last score the blood door is opened BEFORE that score in at
     * least one run (origin opened it only at the end; the sim's tab never reaches 300). Runs where it waited are listed.
     */
    private static final String SOLO_BLOOD = "1203-sim-ap-solo300-blood";
    /**
     * 1203-sim-ap-tripwait (acloss-1203: a room-order search applied a block change and re-warmed the floor graph for
     * 400-970 ms, so a map trip queued behind it): judged on the same runs, no map trip search waits more than 250 ms for
     * the planner thread behind a floor-graph warm-up ("[Path] the search to ... waited N ms ...; it last ran warm-up").
     */
    private static final String TRIP_WAIT = "1203-sim-ap-tripwait";
    /**
     * 1203-sim-ap-icefill-after-quiz (acplan-mw-1203 / acloss-1203: his tour read "Gold > Ice Fill > ... > Quiz" while Ice
     * Fill waited for the Quiz): Solo 300 on 1118's fixed F7 with Do Puzzles, Auto Quiz and Auto Ice Fill on (Quiz First
     * off). While Ice Fill waits for the Quiz, every "[Autopilot] tour:" line puts Ice Fill after the Quiz (or last).
     */
    private static final String ICE_LAST = "1203-sim-ap-icefill-after-quiz";
    private static final String[] MW_CODES = {SimAcBloodFirst1118Tests.FIXED_FLOOR, SimAcKillPlanTests.CODE,
            SimAcPreSneakTests.CODE, SimAcHypeHops1127Tests.CODE};
    private static final Pattern WARM_WAIT = Pattern.compile("\\[Path\\] the search to .+? waited ([\\d.]+) ms for the planner"
            + " thread; it last ran (.+?) for (\\d+) ms");
    /** One run of one(): the Autopilot's 300 point, the blood door opening, the Blood Key (ticks, -1 none). */
    private int planDoneTick = -1;
    private int bloodOpenTick = -1;
    private int keyTick = -1;
    /** 1203-sim-ap-solo300-blood: the Blood Key is put in the team's hands at the run's start (acblood-1204). */
    private boolean giveKey;
    /** The run's Autopilot picked the blood door itself on the way ("blood any time (Solo 300)"). */
    private boolean bloodPick;
    /** Each score the calculator read the first time, with its tick ("score@tick"), for the jar-vs-jar comparison. */
    private final List<String> scoreSteps = new ArrayList<>();
    private int finalScore = -1;
    private int finalTick = -1;
    private boolean floorNeedsKey;
    /** The longest map trip wait behind a floor-graph warm-up over the runs, and its line. */
    private double warmWait;
    private String warmLine = "none";
    private boolean iceWait;
    private int iceTours;
    private final List<String> iceBad = new ArrayList<>();
    private static final List<String> COST_TRIPS = List.of(COST_QUIZ, COST_ICE, COST_BLOOD, MAPWAIT, QUIZ_TOMBS);

    private static boolean quizCase(String n) {
        return n.equals(COST_QUIZ) || n.equals(MAPWAIT) || n.equals(QUIZ_TOMBS);
    }
    /** QUIZ_TOMBS: the tomb step's lines before the Quiz, and the Auto Clear ticks with its hold on and off. */
    private final List<String> tombLines = new ArrayList<>();
    private int heldTicks;
    private int quizClears;
    private int openTicks;
    /** Priority cases: the tick the trip's goal was reached (-1 none) and when each room was cleared (sim line). */
    private int goalTick = -1;
    private final Map<String, Integer> clearedAt = new HashMap<>();
    private final Map<String, Integer> instaAt = new HashMap<>();
    private final Set<String> routesDone = new HashSet<>();
    /** The insta cleared armed rooms in the order the sim cleared them. */
    private final List<String> instaSeq = new ArrayList<>();
    /** Armed rooms the priority trip itself sent him into first ("insta clear X first: the way to ..." on its decide). */
    private final Set<String> onTheWay = new HashSet<>();
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String PATHFINDER = "com.killer560.hub.livemap.autoclear.DungeonMapPathfinder";
    private static final String TELEPORT_UTILS = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    private static final String INSTA_TRACKER = "com.killer560.hub.autosecret.InstaClearTracker";
    private static final String KEY_ROOMS = "com.killer560.hub.autoclear.KeyRooms";
    /** The sim's floor line: its wither key rooms (a Party clear of one opens the door to more routes). */
    private static final Pattern SIM_KEY_ROOMS = Pattern.compile("\\[Sim\\] floor with mobs: .*?; key rooms (.+?); fairy door");
    private static void readKeyRooms(List<String> lines, Set<String> out) {
        for (String l : lines) {
            Matcher kr = SIM_KEY_ROOMS.matcher(l);
            if (kr.find()) {
                for (String k : kr.group(1).split(", ")) {
                    if (k.endsWith(" (wither)")) {
                        out.add(k.substring(0, k.length() - " (wither)".length()));
                    }
                }
            }
        }
    }

    private static final String PLANNER = "com.killer560.hub.autosecret.AutopilotPlanner";
    /** Skip Unnecessary Secrets on with the crypts and the mimic in hand, so the floor has secrets to spare (ap-order-1223). */
    private static final String HERE = "1223-sim-ap-secretshere";
    /** That run's clears behind shut wither doors: how many were weighed, and the first one weighed off its own work. */
    private int priced;
    private String priceBad;
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SCORE_CONFIG = "com.killer560.hub.scorecalc.ScoreCalculatorConfig";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final Pattern PICK = Pattern.compile("\\| pick (SECRET|CLEAR|PUZZLE|EXPLORE) (.+?) -?[\\d.]+/[\\d.]+s=");
    private static final Pattern SIM_CLEARED = Pattern.compile("\\[Sim\\] room cleared: (.+?) \\(");
    private static final Pattern ROUTE_DONE = Pattern.compile("\\[AutoSecret\\] route (.+?) finished");
    private static final Pattern SCORE = Pattern.compile("decide \\([A-Z_+]+\\): score (\\d+) ");
    private final List<String> all = new ArrayList<>();
    // 1126-sim-autopilot-instaclear: the run's Allow Insta Clearing, the armed room, and what one() saw.
    private boolean instaFor;
    /** 1202-sim-badrooms: this run's Intentionally Insta Clear Bad Rooms. */
    private boolean badFor;
    /** 1127-sim-ap-icefill-solver: whether the Ice Fill Solver is on in this run, and whether the floor has an Ice Fill. */
    private boolean iceSolverOn;
    private boolean iceRoomHere;
    private List<String> armList = new ArrayList<>();
    private String armRush;
    private List<String> rushFor = List.of();
    private List<String[]> lastPicks = List.of();
    private int lastTick;
    private final List<String> instaLines = new ArrayList<>();
    /** Rooms whose pick said "bad room X insta clear first (Intentionally Insta Clear Bad Rooms)" this run. */
    private final Map<String, Integer> badFirst = new TreeMap<>();
    /** Bad rooms the mod logged "can be insta cleared, goes first" for this run (its own judgment, never a typed list) -> the
     *  picks made before its last such line: from there on it is a bad room's turn. */
    private final Map<String, Integer> goesFirst = new TreeMap<>();
    /** Rooms whose trip sent its first warp {@link #DRAW_MS} or more after its press: the sim may show a room next door by then. */
    private final Set<String> lateTrips = new HashSet<>();
    /** The sim shows a room he stands next door to after a random 8-15 ticks. */
    private static final int DRAW_MS = 400;
    private static final Pattern FIRST_WARP = Pattern.compile("\\[Path\\] running .* - ([\\d.]+) ms from the press to the first warp's turn");
    private static final Pattern GOES_FIRST = Pattern.compile("\\[Autopilot\\] bad room (.+?): can be insta cleared, goes first");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (!Scenario.skip(LOGIC)) {
            ModUnderTest.require("killer560smod");
            logic(ctx);
        }
        if (!Scenario.skip(CRYPT_LOGIC)) {
            ModUnderTest.require("killer560smod");
            if (dev.testkit.gametest.mod.Mod.isCheat()) {
                logicCrypt(ctx);
            } else {
                Scenario.skipped(CRYPT_LOGIC, "Dungeons Autopilot is cheat build only");
            }
        }
        List<String> sims = new ArrayList<>();
        if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(CLEAR_FIRST)) {
            Scenario.skipped(CLEAR_FIRST, "Clear First was removed (autopilot-menu-1126): Clear Then Secret is the"
                    + " clear-everything-first order (1121-sim-acplan-clearthensecret)");
        }
        for (String n : new String[]{SOLO, PARTY_ON, PARTY_OFF, CLEAR_THEN, SAVE_OFF, FAR, INSTA, INSTA_AP, COST_ALL, COST_BIG, BADROOMS,
                COST_QUIZ, COST_ICE, COST_BLOOD, ICE_SOLVER, MAPWAIT, QUIZ_TOMBS, MID300, NEED, CHESTBLOOD, MW_FLOORS, SOLO_BLOOD,
                TRIP_WAIT, ICE_LAST, CRYPT_KILL, CRYPT_COVER, CRYPT_MET, CRYPT_OFF, CRYPT_FIVE, CRYPT_ONCE, CRYPT_HEARD, CRYPT_COUNTED}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                sims.add(n);
            }
        }
        if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(HERE)) {
            sims.add(HERE);
        }
        if (!sims.isEmpty()) {
            if (!dev.testkit.gametest.mod.Mod.isCheat()) {
                sims.forEach(n -> {
                    if (n.equals(ICE_SOLVER)) {
                        row(n, true, "Dungeons Autopilot is cheat build only: nothing to plan on a legit jar");
                    } else {
                        Scenario.skipped(n, "Auto Clear is cheat build only");
                    }
                });
            } else {
                sim(ctx, sims);
            }
        }
        if (!all.isEmpty()) {
            throw new AssertionError(all.size() + " problem(s): " + String.join("; ", all));
        }
    }

    // ============================================================================================== logic

    private void logic(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                // Rooms on a line: A at 1 s, B 2, C 3, D 10; a trip costs the gap.
                Map<String, Double> at = Map.of("A", 1.0, "B", 2.0, "C", 3.0, "D", 10.0);
                Object travel = java.lang.reflect.Proxy.newProxyInstance(SimAcPlan1121Tests.class.getClassLoader(),
                        new Class<?>[]{cls(PLANNER + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                            case "fromHere" -> at.get((String) args[0]);
                            case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                            default -> null;
                        });
                List<Object> cands = new ArrayList<>();
                for (String r : List.of("A", "B", "C", "D")) {
                    cands.add(cand("CLEAR", r, 5.0, at.get(r) + 3));
                }
                // A and C: 2 score in 1 s of route; D: 3 score in 6 s (2 s a point, the dearest).
                cands.add(cand("SECRET", "A", 2.0, 1 + 1));
                cands.add(cand("SECRET", "C", 2.0, 3 + 1));
                cands.add(cand("SECRET", "D", 3.0, 10 + 6));
                // Solo needing 4 of secret score: A's and C's routes cover it; D's is never needed. One visit per room,
                // clear before route, in line order.
                check(problems, "solo, need 4", tour(fastest(false, cands, travel, 4.0, false)),
                        "CLEAR A,SECRET A,CLEAR B,CLEAR C,SECRET C,CLEAR D");
                // Party, need met nowhere (100): every secret, least travel, no clears.
                check(problems, "party, clears off", tour(fastest(true, cands, travel, 100.0, false)),
                        "SECRET A,SECRET C,SECRET D");
                check(problems, "party, clear before secreting", tour(fastest(true, cands, travel, 100.0, true)),
                        "CLEAR A,SECRET A,CLEAR C,SECRET C,CLEAR D,SECRET D");
                check(problems, "clear then secret", tour(ordered(true, cands, travel, false)),
                        "CLEAR A,CLEAR B,CLEAR C,CLEAR D");
                check(problems, "secret then clear", tour(ordered(false, cands, travel, false)),
                        "SECRET A,SECRET C,SECRET D");
                check(problems, "secret then clear, clear before secreting", tour(ordered(false, cands, travel, true)),
                        "CLEAR A,SECRET A,CLEAR C,SECRET C,CLEAR D,SECRET D");
                // Clear First holds the clears phase while a clear is left, then hands back to the mode.
                Class<?>[] sig = {List.class};
                check(problems, "clear first, clears left", String.valueOf(ModUnderTest.staticCall(PLANNER, "clearsLeft", sig,
                        new Object[]{cands})), "true");
                check(problems, "clear first, only routes left", String.valueOf(ModUnderTest.staticCall(PLANNER,
                        "clearsLeft", sig, new Object[]{cands.subList(4, 7)})), "false");
            });
        } catch (Throwable t) {
            problems.add("threw: " + t);
        }
        row(LOGIC, problems.isEmpty(), problems.isEmpty() ? "every plan as expected" : String.join("; ", problems));
    }

    /**
     * 1128-logic-autocrypt: the planner with made-up candidates. A crypt trip is taken only while the need is not met by
     * cheaper routes, never for a crypt bonus the planned routes or the tab already give, and without crypt candidates the
     * plan is the plan without Auto Crypt.
     */
    private void logicCrypt(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> {
                Map<String, Double> at = Map.of("A", 1.0, "B", 2.0, "C", 3.0, "D", 10.0);
                Object travel = java.lang.reflect.Proxy.newProxyInstance(SimAcPlan1121Tests.class.getClassLoader(),
                        new Class<?>[]{cls(PLANNER + "$Travel")}, (proxy, m, args) -> switch (m.getName()) {
                            case "fromHere" -> at.get((String) args[0]);
                            case "between" -> Math.abs(at.get((String) args[0]) - at.get((String) args[1]));
                            default -> null;
                        });
                Object a = cand("SECRET", "A", 2.0, 2);
                Object c = cand("SECRET", "C", 2.0, 4);
                Object crypt = cand8("CRYPT", "B", 1.0, 5, 1);
                // The routes cover the need: no crypt trip. One point more than they give: the crypt trip is taken.
                cryptCheck(problems, "need 4, routes give 4", cryptTour(List.of(a, c, crypt), travel, 4.0, 5), 0, 2);
                cryptCheck(problems, "need 5, routes give 4", cryptTour(List.of(a, c, crypt), travel, 5.0, 5), 1, 2);
                // The planned routes kill five crypts themselves (3 + 2 of their gain is crypt bonus): a tomb gives nothing.
                Object a3 = cand8("SECRET", "A", 5.0, 2, 3);
                Object c2 = cand8("SECRET", "C", 4.0, 4, 2);
                cryptCheck(problems, "routes give the five crypts", cryptTour(List.of(a3, c2, crypt), travel, 20.0, 5), 0, 2);
                // Three more crypts wanted, the routes give two: one tomb is still worth its point, a second is not.
                Object crypt2 = cand8("CRYPT", "D", 1.0, 13, 1);
                cryptCheck(problems, "three wanted, routes give two", cryptTour(List.of(c2, crypt, crypt2), travel, 20.0, 3), 1, 1);
                // The tab already counts five: no trip for a crypt, but a prince's own point is still taken.
                cryptCheck(problems, "five counted", cryptTour(List.of(a, c, crypt), travel, 20.0, 0), 0, 2);
                Object prince = cand8("CRYPT", "B", 2.0, 5, 1);
                cryptCheck(problems, "five counted, a prince", cryptTour(List.of(a, c, prince), travel, 20.0, 0), 1, 2);
                // Crypt trips come last in the tour.
                String order = cryptTour(List.of(a, c, crypt), travel, 5.0, 5);
                if (!order.trim().endsWith("B") || !order.substring(order.lastIndexOf(',') + 1).contains("CRYPT")) {
                    problems.add("the crypt trip is not last: " + order);
                }
                // Nothing needed and only tombs left: no plan at all.
                check(problems, "need 0, only a tomb", tour(fastest8(List.of(crypt), travel, 0.0, 5)), "none");
                // Without crypt candidates the plan is the old one, whatever the crypt count passed.
                List<Object> old = new ArrayList<>();
                for (String r : List.of("A", "B", "C", "D")) {
                    old.add(cand("CLEAR", r, 5.0, at.get(r) + 3));
                }
                old.add(a);
                old.add(c);
                old.add(cand("SECRET", "D", 3.0, 16));
                String before = tour(fastest(false, old, travel, 4.0, false));
                check(problems, "no tombs, five left", tour(fastest8(old, travel, 4.0, 5)), before);
                check(problems, "no tombs, none left", tour(fastest8(old, travel, 4.0, 0)), before);
            });
        } catch (Throwable t) {
            problems.add("threw: " + t);
        }
        row(CRYPT_LOGIC, problems.isEmpty(), problems.isEmpty() ? "every plan as expected" : String.join("; ", problems));
    }

    private static void cryptCheck(List<String> problems, String what, String tour, int crypts, int routes) {
        int c = 0;
        int r = 0;
        for (String k : tour.split(",")) {
            c += k.trim().startsWith("CRYPT ") ? 1 : 0;
            r += k.trim().startsWith("SECRET ") ? 1 : 0;
        }
        System.out.println("[" + CRYPT_LOGIC + "] " + what + ": " + tour);
        if (c != crypts || r != routes) {
            problems.add(what + ": got " + tour + ", want " + crypts + " crypt trip(s) and " + routes + " route(s)");
        }
    }

    private static String cryptTour(List<Object> cands, Object travel, double need, int cryptsLeft) {
        return tour(fastest8(cands, travel, need, cryptsLeft));
    }

    private static Object fastest8(List<Object> cands, Object travel, double need, int cryptsLeft) {
        try {
            Object none = cls(PLANNER + "$Shape").getField("NONE").get(null);
            return ModUnderTest.staticCall(PLANNER, "chooseFastest", new Class<?>[]{boolean.class, List.class,
                    cls(PLANNER + "$Travel"), double.class, boolean.class, long.class, cls(PLANNER + "$Shape"), Map.class,
                    List.class, int.class}, new Object[]{false, cands, travel, need, false, 50_000_000L, none, Map.of(),
                    List.of(), cryptsLeft});
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object cand8(String kind, String room, double gain, double seconds, int crypts) {
        try {
            return cls(PLANNER + "$Candidate").getConstructor(cls(PLANNER + "$Kind"), String.class, double.class,
                    double.class, boolean.class, int.class, boolean.class, int.class).newInstance(
                    ModUnderTest.enumValue(PLANNER + "$Kind", kind), room, gain, seconds, false, -1, false, crypts);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    private static Object fastest(boolean party, List<Object> cands, Object travel, double need, boolean clearFirst) {
        return ModUnderTest.staticCall(PLANNER, "chooseFastest", new Class<?>[]{boolean.class, List.class,
                cls(PLANNER + "$Travel"), double.class, boolean.class, long.class},
                new Object[]{party, cands, travel, need, clearFirst, 50_000_000L});
    }

    private static Object ordered(boolean clearsFirst, List<Object> cands, Object travel, boolean clearFirst) {
        return ModUnderTest.staticCall(PLANNER, "chooseOrdered", new Class<?>[]{boolean.class, List.class,
                cls(PLANNER + "$Travel"), boolean.class, long.class},
                new Object[]{clearsFirst, cands, travel, clearFirst, 50_000_000L});
    }

    private static String tour(Object choice) {
        if (choice == null) {
            return "none";
        }
        List<String> out = new ArrayList<>();
        for (Object k : (List<?>) ModUnderTest.call(choice, "tour", new Class<?>[]{}, new Object[]{})) {
            out.add(ModUnderTest.call(k, "kind", new Class<?>[]{}, new Object[]{}) + " "
                    + ModUnderTest.call(k, "room", new Class<?>[]{}, new Object[]{}));
        }
        return String.join(",", out);
    }

    private static void check(List<String> problems, String what, String got, String want) {
        System.out.println("[" + LOGIC + "] " + what + ": " + got + (got.equals(want) ? "" : " (want " + want + ")"));
        if (!got.equals(want)) {
            problems.add(what + ": got " + got + ", want " + want);
        }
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

    private static Class<?> cls(String name) {
        try {
            return Class.forName(name);
        } catch (ClassNotFoundException e) {
            throw new RuntimeException(e);
        }
    }

    // ============================================================================================== sim runs

    private void sim(ClientGameTestContext ctx, List<String> cases) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            cases.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean scoreWasOn = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(SCORE_CONFIG), "isEnabled"));
        Path routesFile = ctx.computeOnClient(mc -> (Path) ModUnderTest.staticCall(STORE, "routesFile"));
        String routesBefore = read(routesFile);
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", true);
        });
        String floorBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            if (floorBefore.isBlank()) {
                System.setProperty("testkit.mobfloorCode", SimAcBloodFirst1118Tests.FIXED_FLOOR);
            }
            for (String c : cases) {
                try {
                    if (c.equals(SOLO_BLOOD) || c.equals(TRIP_WAIT) || c.equals(MW_FLOORS)) {
                        if (c.equals(MW_FLOORS) || !cases.contains(MW_FLOORS) && (c.equals(SOLO_BLOOD)
                                || !cases.contains(SOLO_BLOOD))) {
                            mwFloors(ctx, cases);
                        }
                    } else if (c.equals(INSTA)) {
                        insta(ctx);
                    } else if (c.equals(INSTA_AP)) {
                        instaAp(ctx);
                    } else if (c.equals(ICE_SOLVER)) {
                        iceSolver(ctx);
                    } else if (allArm(c) || COST_TRIPS.contains(c)) {
                        instaCost(ctx, c);
                    } else {
                        if (c.equals(HERE)) {
                            forgetCoverage(ctx);   // rooms remembered as 0 secrets are worth nothing: no order to judge
                        }
                        far = c.equals(FAR);
                        one(ctx, far ? SOLO : c);
                    }
                } catch (Throwable t) {
                    t.printStackTrace(System.out);
                    row(far ? SOLO : c, false, "threw: " + t);
                } finally {
                    stop(ctx);
                    SimMobFloorTests.leave(ctx);
                    if (far) {
                        far = false;
                        ctx.runOnClient(mc -> {
                            mc.options.renderDistance().set(16);
                            ModUnderTest.set(ModUnderTest.config(CHUNK_CACHE), "setEnabled", cacheWas);
                        });
                    }
                }
            }
        } finally {
            if (floorBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                try {
                    ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
                    Object as = ModUnderTest.config(AS_CONFIG);
                    ModUnderTest.set(as, "setClearBeforeSecret", false);
                    ModUnderTest.set(as, "setSkipUnneededSecrets", false);
                    setEnum(as, "setMode", "Mode", "SOLO_300");
                    ModUnderTest.set(as, "setSaveRoomBeforeBlood", true);
                    paulMode("AUTO");
                } catch (Throwable ignored) {
                    // cleanup must not replace the verdict
                }
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", scoreWasOn);
                ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
                mc.options.renderDistance().set(renderBefore);
                write(routesFile, routesBefore);
                ModUnderTest.staticCall(STORE, "reload");
            });
        }
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
            } catch (Throwable ignored) {
                // cleanup
            }
        });
    }

    private void one(ClientGameTestContext ctx, String name) {
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            row(name, false, "the floor did not load: " + problems);
            return;
        }
        // A one-node route in every room with secrets (the run picks them like real routes).
        Map<String, JsonObject> routes = new HashMap<>();
        Map<String, Integer> unfound = new HashMap<>();
        for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
            if (s.unfound() <= 0 || SimAutopilotTests.strands(s.name())) {
                continue;
            }
            JsonObject route = SimAutopilotTests.routeFor(ctx, s);
            if (route != null && name.equals(NEED)) {
                JsonObject node = route.getAsJsonArray("nodes").get(0).getAsJsonObject();
                node.addProperty("awaitEnabled", true);
                node.addProperty("await", "DELAY");
                node.addProperty("amount", 8000);
            }
            if (route != null) {
                routes.put(s.name(), route);
                unfound.put(s.name(), s.unfound());
            }
        }
        if (name.equals(CRYPT_COVER)) {
            for (JsonObject r : routes.values()) {
                com.google.gson.JsonArray nodes = r.getAsJsonArray("nodes");
                for (int i = 0; i < 3; i++) {
                    JsonObject crypt = nodes.get(0).getAsJsonObject().deepCopy();
                    crypt.addProperty("type", "CRYPT");
                    crypt.remove("start");
                    nodes.add(crypt);
                }
            }
        }
        if (name.equals(CRYPT_COUNTED)) {
            for (JsonObject r : routes.values()) {
                com.google.gson.JsonArray nodes = r.getAsJsonArray("nodes");
                for (String type : new String[]{"CRYPT", "ROTATE"}) {
                    JsonObject more = nodes.get(0).getAsJsonObject().deepCopy();
                    more.addProperty("type", type);
                    more.remove("start");
                    nodes.add(more);
                }
            }
        }
        boolean cryptCase = CRYPT_CASES.contains(name);
        if (cryptCase || name.equals(QUIZ_TOMBS)) {
            // A Superboom in the first free hotbar slot (the last one when none is free).
            java.util.concurrent.atomic.AtomicReference<Boolean> given = new java.util.concurrent.atomic.AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                java.util.UUID uuid = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(uuid);
                    if (sp == null) {
                        given.set(false);
                        return;
                    }
                    // Auto Clear gives up a room without a Hyperion in the hotbar: give it and the Superboom in free slots.
                    int slot = 2;
                    for (String id : new String[]{"HYPERION", "SUPERBOOM_TNT"}) {
                        while (slot < 8 && !sp.getInventory().getItem(slot).isEmpty()) {
                            slot++;
                        }
                        sp.getInventory().setItem(slot, (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                                "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{id}));
                    }
                    given.set(true);
                });
            });
            ctx.waitFor(mc -> given.get() != null, 200);
            ctx.waitTicks(10);
            if (!Boolean.TRUE.equals(given.get())) {
                row(name, false, "no Superboom could be given (the case could not act)");
                return;
            }
        }
        SimAutopilotTests.writeRoutes(ctx, routes);
        if (far) {
            // The routes are made from blocks, so from a fully loaded floor; then the same floor again, far rooms unsent.
            Map<String, BlockPos> goals = new HashMap<>();
            for (SimAutopilotTests.Status s : ctx.computeOnClient(SimAutopilotTests::readStatus)) {
                if (routes.containsKey(s.name())) {
                    goals.put(s.name(), ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT,
                            "cellCenter", new Class<?>[]{int.class}, new Object[]{s.mainTile()})));
                }
            }
            SimMobFloorTests.leave(ctx);
            cacheWas = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(CHUNK_CACHE), "isEnabled"));
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(2);
                // Chunk Cache on, its default: a room he has been sent stays his to plan in.
                ModUnderTest.set(ModUnderTest.config(CHUNK_CACHE), "setEnabled", true);
            });
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            List<String> unsent = ctx.computeOnClient(mc -> goals.entrySet().stream().filter(e -> !mc.level
                    .getChunkSource().hasChunk(e.getValue().getX() >> 4, e.getValue().getZ() >> 4))
                    .map(Map.Entry::getKey).sorted().toList());
            farUnloaded = unsent.size();
            farFacts = farUnloaded + " of " + goals.size() + " secret rooms never sent to the client " + unsent;
            System.out.println("[" + FAR + "] " + farFacts);
        }
        if (name.equals(CRYPT_COUNTED)) {
            ctx.runOnClient(mc -> {
                for (int i = 0; i < 5; i++) {
                    ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
                }
            });
            ctx.waitTicks(40);   // the calculator reads the count about once a second
        }
        boolean party = name.equals(PARTY_ON) || name.equals(PARTY_OFF);
        ctx.runOnClient(mc -> {
            // The Dungeons Autopilot settings (apmenu-1121). A jar from before them runs Solo and Party Secrets on the
            // old Run Mode (the before numbers); the cases that need a new setting fail here on it.
            Object as = ModUnderTest.config(AS_CONFIG);
            boolean menu = java.util.Arrays.stream(as.getClass().getMethods()).anyMatch(m -> m.getName().equals("setMode"));
            if (menu) {
                setEnum(as, "setMode", "Mode", party ? "PARTY_SECRETS" : name.equals(CLEAR_THEN) ? "CLEAR_THEN_SECRET" : "SOLO_300");
                setEnum(as, "setBloodRush", "BloodRush", "NONE");
                ModUnderTest.setIfPresent(as, "setSaveRoomBeforeBlood", !name.equals(SAVE_OFF));
                if (name.equals(INSTA_AP) || allArm(name) || COST_TRIPS.contains(name) || name.equals(ICE_SOLVER)) {
                    ModUnderTest.set(as, "setInstaClear", instaFor);
                    if (name.equals(BADROOMS)) {
                        ModUnderTest.set(as, "setBadRoomsInsta", badFor);
                    }
                }
            } else if (name.equals(SOLO) || name.equals(PARTY_OFF)) {
                setEnum(as, "setRunMode", "RunMode", party ? "PARTY" : "SOLO");
            } else {
                throw new IllegalStateException("this jar has no Dungeons Autopilot Mode / Clear First / Room Before Blood");
            }
            ModUnderTest.set(as, "setBloodFirst", name.equals(COST_BLOOD));
            ModUnderTest.set(as, "setSkipUnneededSecrets", name.equals(HERE));
            // Ten bonus points: the S+ then needs about 31 of the floor's 48 secrets, so the plan has rooms to leave out.
            paulMode(name.equals(HERE) ? "FORCE_ON" : "AUTO");
            if (java.util.Arrays.stream(as.getClass().getMethods()).anyMatch(m -> m.getName().equals("setAutoCrypt"))) {
                ModUnderTest.set(as, "setAutoCrypt", cryptCase && !name.equals(CRYPT_OFF));
            } else if (cryptCase) {
                throw new IllegalStateException("this jar has no Auto Crypt setting");
            }
            if (allArm(name) || COST_TRIPS.contains(name) || name.equals(ICE_SOLVER)) {
                Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                boolean quiz = quizCase(name);
                boolean ice = name.equals(COST_ICE) || name.equals(ICE_SOLVER);
                ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", quiz || ice);
                ModUnderTest.set(auto, "setAutoQuizEnabled", quiz);
                ModUnderTest.set(auto, "setAutoIceFillEnabled", ice);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", quiz);
                // Auto Ice Fill needs the Ice Fill Solver (1127: with it off the Autopilot plans no trip there).
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"), "setEnabled",
                        name.equals(ICE_SOLVER) ? iceSolverOn : ice);
                ModUnderTest.set(as, "setDoPuzzles", quiz || ice);
                ModUnderTest.set(as, "setQuizFirst", quiz);
                ModUnderTest.set(as, "setIceFillFirst", ice);
            }
            if (name.equals(MW_FLOORS) || name.equals(ICE_LAST)) {
                // Puzzles only for the Ice Fill case, and then by the Autopilot's own Do Puzzles (Quiz First off).
                boolean ice = name.equals(ICE_LAST);
                Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", ice);
                ModUnderTest.set(auto, "setAutoQuizEnabled", ice);
                ModUnderTest.set(auto, "setAutoIceFillEnabled", ice);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.QuizSolverConfig"), "setEnabled", ice);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.IceFillSolverConfig"), "setEnabled", ice);
                ModUnderTest.set(as, "setDoPuzzles", ice);
                ModUnderTest.set(as, "setQuizFirst", false);
                ModUnderTest.set(as, "setIceFillFirst", false);
                ModUnderTest.set(as, "setBloodFirst", false);
            }
            ModUnderTest.set(as, "setChatFeedback", true);
            // The routes written above run only with Auto Routes on (first run: "Auto Routes is off - no secret routes this
            // run", every case 14 clears and 0 secrets).
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            if (menu || name.equals(PARTY_ON)) {
                ModUnderTest.set(as, "setClearBeforeSecret", name.equals(PARTY_ON));
            }
            ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        instaLines.clear();
        badFirst.clear();
        goesFirst.clear();
        lateTrips.clear();
        iceRoomHere = ctx.computeOnClient(SimAutopilotTests::readStatus).stream().anyMatch(r -> "Ice Fill".equals(r.name()));
        goalTick = -1;
        clearedAt.clear();
        instaAt.clear();
        instaSeq.clear();
        onTheWay.clear();
        tombLines.clear();
        heldTicks = 0;
        quizClears = 0;
        openTicks = 0;
        boolean held = name.equals(MAPWAIT) && Boolean.TRUE.equals(ctx.computeOnClient(mc -> holdMap(true)));
        if (!name.equals(MAPWAIT) && (name.equals(INSTA_AP) || allArm(name) || COST_TRIPS.contains(name))) {
            String why = ctx.computeOnClient(mc -> name.equals(INSTA_AP) ? armInsta() : armCost(name));
            if (why != null) {
                row(name, false, why + " (the case could not act)");
                lastPicks = null;
                return;
            }
        }
        Set<String> simCleared = new HashSet<>();
        routesDone.clear();
        if (name.equals(CRYPT_HEARD)) {
            ctx.runOnClient(mc -> {
                push300(false, 0);
                ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
            });
            ctx.waitTicks(40);   // the tab line that counts the one
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "startAutopilot"));
        if (name.equals(MAPWAIT)) {
            // The map comes in late, as on Hypixel: the rooms are armed (shown as unshown) only now.
            ctx.waitTicks(10);
            String why = ctx.computeOnClient(mc -> armCost(name));
            ctx.runOnClient(mc -> holdMap(false));
            System.out.println("[" + name + "] map held by the sim: " + held + " (false = a jar without the hold)");
            if (why != null) {
                row(name, false, why + " (the case could not act)");
                lastPicks = null;
                return;
            }
        }
        int pushTick = -1;
        int goOnTick = -1;            // 1129-...-300-midstep: the first "300 reached - carrying on" after the push
        int goOnPicks = 0;
        String endWhy = null;
        String pushRoom = null;
        String chestRoom = null;
        boolean chestGrabbed = false;
        boolean chestCounted = false;
        int bloodTick = -1;
        boolean pushRoomDone = false;
        int needStop = -1;
        String needLine = null;
        List<String[]> picks = new ArrayList<>();   // {kind, room, tick}
        boolean saved = false;   // the room before Blood was held back for last
        Set<String> keyRooms = new HashSet<>();
        Set<Integer> keyClears = new HashSet<>();   // CLEAR picks it said go first for want of a Wither Key
        boolean keyNote = false;
        // Picks from here on are Solo's sweep, not the plan the per-room order is about.
        int planEnd = -1;
        // A room first cleared after "the plan is used up": every clear is in the plan, so the sweep was latched early.
        String planResumed = null;
        readKeyRooms(LogTap.between(-1, mark), keyRooms);   // the floor line came before the start
        planDoneTick = -1;
        bloodOpenTick = -1;
        bloodPick = false;
        keyTick = -1;
        floorNeedsKey = false;
        if (giveKey) {
            SimWitherDoor1121.setKeys(SimWitherDoor1121.witherKeys(), true);
            // The sim draws no Keys line: the client knows the key from the chat line the pickup sends.
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.doorkeys.DungeonKeys", "onChat",
                    new Class<?>[]{String.class}, new Object[]{"Tester has obtained Blood Key!"}));
            keyTick = 0;
        }
        scoreSteps.clear();
        finalScore = -1;
        finalTick = -1;
        iceWait = false;
        int quizAt = -1;
        if (name.equals(CRYPT_MET)) {
            ctx.runOnClient(mc -> {
                int left = (int) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal") - (int) ModUnderTest.staticCall(SIM_SCORE, "secretsFound");
                for (int i = 0; i < left; i++) {
                    ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{}, new Object[]{});
                }
            });
            ctx.waitTicks(40);   // the tab line the score reads
        }
        priced = 0;
        priceBad = null;
        if (name.equals(HERE)) {
            ctx.runOnClient(mc -> {
                for (int i = 0; i < 5; i++) {
                    ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
                }
                ModUnderTest.staticCall(SIM_SCORE, "mimicKilled");
            });
        }
        int blownBefore = cryptCase ? ctx.computeOnClient(mc -> (int) ModUnderTest.staticCall(SIM_SCORE, "cryptsBlown")) : 0;
        List<String> cryptTrips = new ArrayList<>();      // the room of each trip begun
        List<String> cryptEnds = new ArrayList<>();       // "done 0 -> 1" per trip ended
        List<String> cryptSaid = new ArrayList<>();       // the planner's Auto Crypt lines, in order
        int cryptBooms = 0;                               // the sim's superboom lines after the first trip began
        int tombsOpened = 0;                              // Auto Clear's "tomb at .. opened" lines after the first trip began
        int coverTick = -1;                               // tick the planner first said the routes give the crypts
        int countSkips = 0;                               // crypt nodes passed over with five counted
        int countRan = 0;
        int cryptBegan = -1;
        int sameTick = 0;
        int tripsWhileCovered = 0;
        boolean covered = false;
        int cryptEndTick = -1;
        int onceEnd = -1;
        int heardUntil = -1;                              // CRYPT_HEARD: the last tick the kill is heard
        int plannedWhileHeard = 0;
        int wantedAgain = -1;   // CRYPT_HEARD: the first tick after the kills that the plan wants a crypt again
        int firstTrip = -1;
        int routesBeforeTrip = -1;
        boolean clearing = false;                         // an Auto Clear is running (its started line, not yet ended)
        List<String> armsInClear = new ArrayList<>();     // route nodes armed while it ran
        boolean tombsAsAtStart = false;
        for (String l : LogTap.between(-1, mark)) {
            if (l.contains("[Sim] floor with mobs: path ")) {
                floorNeedsKey = l.contains("needs the Blood Key");
            }
        }
        int score = -1;
        int score300 = -1;
        int tick = 0;
        int minutes = Integer.getInteger("testkit.acplanMinutes", cryptCase ? 11 : 7);   // crypt trips come last
        boolean started = false;
        boolean ended = false;
        long deadline = System.nanoTime() + (minutes + 4L) * 60_000_000_000L;
        for (; tick < minutes * 1200 && System.nanoTime() < deadline; tick++) {
            ctx.waitTicks(1);
            if (ctx.computeOnClient(mc -> mc.level == null || mc.player == null)) {
                break;
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(mark, upTo)) {
                Matcher sm = SCORE.matcher(l);
                if (sm.find()) {
                    if (name.equals(HERE)) {
                        ctx.runOnClient(mc -> doorPrices());
                    }
                    score = Integer.parseInt(sm.group(1));
                    if (score > finalScore) {
                        finalScore = score;
                        finalTick = tick;
                        scoreSteps.add(score + "@" + tick);
                    }
                    if (score >= 300 && score300 < 0) {
                        score300 = tick;
                    }
                }
                if (planDoneTick < 0 && (l.contains("the plan is used up short of 300") || l.contains("300 reached"))) {
                    planDoneTick = tick;
                }
                if (bloodOpenTick < 0 && (l.contains("[Autopilot] the blood door is open")
                        || l.contains("[Autopilot] the blood door reads open"))) {
                    bloodOpenTick = tick;
                }
                bloodPick |= l.contains("[Autopilot] decide") && l.contains("blood any time (Solo 300)");
                if (keyTick < 0 && l.contains("Blood Key") && l.contains("obtained")) {
                    keyTick = tick;
                }
                Matcher ww = WARM_WAIT.matcher(l);
                if (ww.find() && ww.group(2).startsWith("warm-up") && Double.parseDouble(ww.group(3)) * 2 >= Double.parseDouble(ww.group(1))
                        && Double.parseDouble(ww.group(1)) > warmWait) {   // a wait the warm-up ran through (a 0 ms warm-up: the client stalled)
                    warmWait = Double.parseDouble(ww.group(1));
                    warmLine = l.substring(l.indexOf("[Path]"));
                }
                iceWait |= l.contains("[Autopilot] Ice Fill waits");
                if (name.equals(ICE_LAST) && iceWait && quizAt < 0 && l.contains("[Autopilot] tour: ")) {
                    String t = l.substring(l.indexOf("tour: ") + 6);
                    List<String> stops = List.of((t.contains(" | ") ? t.substring(0, t.indexOf(" | ")) : t).split(" > "));
                    int ice = stops.indexOf("Ice Fill");
                    if (ice >= 0) {
                        iceTours++;
                        int quiz = stops.lastIndexOf("Quiz");
                        boolean bad = quiz >= 0 ? ice < quiz
                                : stops.subList(ice, stops.size()).stream().anyMatch(x -> !x.equals("Ice Fill"));
                        if (bad) {
                            iceBad.add(String.join(" > ", stops));
                        }
                    }
                }
                saved |= l.contains("the room before Blood, saved for last");
                if (l.contains("insta clear") || l.contains("Sim insta room")) {
                    instaLines.add(l);
                }
                if (name.equals(CHESTBLOOD)) {
                    chestGrabbed |= chestRoom != null && l.contains("chest rule:") && l.contains("grabbed in " + chestRoom);
                    chestCounted |= chestRoom != null && l.contains("chest rule: " + chestRoom + " counts as cleared now");
                    // Solo 300 plans no blood door since 12-02 (aclastroom-1202): its door step is the one at the run's end.
                    if (bloodTick < 0 && (l.contains("] decide (SOLO)") && l.contains("pick DOOR cell") && l.contains("(blood)")
                            && !l.contains("blood any time (Solo 300)")
                            || l.contains("the blood door is still shut at the end"))) {
                        bloodTick = tick;
                    }
                }
                if (name.equals(MID300) && pushTick >= 0) {
                    if (goOnTick < 0 && l.contains("[Autopilot] 300 reached - carrying on")) {
                        goOnTick = tick;
                        goOnPicks = picks.size();
                    }
                    if (l.contains("[AutoSecret] stopped: ")) {
                        endWhy = l.substring(l.indexOf("stopped: ") + 9);
                    }
                }
                if (name.equals(NEED) && pushTick >= 0 && needStop < 0
                        && l.contains("[AutoSecret] the S+ needs no more secrets") && l.contains(" in " + pushRoom)) {
                    needStop = tick;
                    needLine = l.substring(l.indexOf("[AutoSecret]"));
                }
                if (name.equals(NEED) && pushTick >= 0 && needStop < 0 && pushRoom != null
                        && l.contains("[AutoSecret] route " + pushRoom + " ") && (l.contains(" finished") || l.contains("stalled"))) {
                    pushRoomDone = true;
                }
                Matcher rc = SIM_CLEARED.matcher(l);
                if (rc.find()) {
                    // The sim's clear line can land after the room's route started: it ends MID300's clear, not NEED's route.
                    pushRoomDone |= name.equals(MID300) && rc.group(1).equals(pushRoom);
                    simCleared.add(rc.group(1));
                    clearedAt.putIfAbsent(rc.group(1), tick);
                }
                for (String r : armList) {
                    if (l.contains("Sim insta room: " + r + " insta cleared")) {
                        if (instaAt.putIfAbsent(r, tick) == null) {
                            instaSeq.add(r);
                        }
                    }
                    if (l.contains("insta clear " + r + " first: the way to") && (quizCase(name)
                            ? l.contains("decide (Quiz first)") : name.equals(COST_ICE) ? l.contains("decide (Ice Fill first)")
                            : l.contains("BLOOD_FIRST"))) {
                        onTheWay.add(r);
                    }
                    // Picked through a wither door, the line keeps no reason: its route starting with the flip pending is
                    // the planner's insta clear of that room (Quiz cases; "before the goal" is judged by the flip's tick).
                    if (quizCase(name) && goalTick < 0
                            && l.contains("[Autopilot] insta clear: " + r + " starts with its route")) {
                        onTheWay.add(r);
                    }
                }
                if (goalTick < 0 && ((name.equals(COST_ICE) || name.equals(ICE_SOLVER)) && l.contains("[AutoSecret] Ice Fill first:")
                        || name.equals(COST_BLOOD) && l.contains("[Autopilot] the blood door"))) {
                    goalTick = tick;
                }
                if (name.equals(CRYPT_COUNTED) && l.contains("[AutoRoutes] Node #")) {
                    Matcher nb = java.util.regex.Pattern.compile("Node #\\d (CRYPT|ROTATE) begins.*run tick (\\d+)").matcher(l);
                    if (nb.find() && nb.group(1).equals("CRYPT")) {
                        cryptBegan = Integer.parseInt(nb.group(2));
                    } else if (nb.find(0) && cryptBegan >= 0) {
                        sameTick += Integer.parseInt(nb.group(2)) == cryptBegan ? 1 : 0;
                        cryptBegan = -1;
                    }
                    countSkips += l.contains("CRYPT: the tab counts every crypt that scores") ? 1 : 0;
                    countRan += l.contains("CRYPT PREP") ? 1 : 0;
                }
                Matcher rd = ROUTE_DONE.matcher(l);
                if (rd.find()) {
                    routesDone.add(rd.group(1));
                }
                if (l.contains("[AutoClear] started:")) {
                    clearing = true;
                } else if (l.contains("[AutoClear] done:") || l.contains("[AutoClear] stopped:")) {
                    clearing = false;
                } else if (clearing && l.contains("[AutoRoutes] Node #") && l.contains(" armed ")) {
                    armsInClear.add("t" + tick + " " + l.replaceAll("^.*?\\[AutoRoutes\\] ", ""));
                }
                if (name.equals(QUIZ_TOMBS) && goalTick < 0) {
                    tombsAsAtStart |= l.contains("[Autopilot] Opening the way to the Quiz first");
                    quizClears += l.contains("[Autopilot] decide (Quiz first)") && l.contains("| pick CLEAR ") ? 1 : 0;
                }
                if (name.equals(QUIZ_TOMBS) && goalTick < 0 && l.contains("[AutoClear] Prince:")) {
                    tombLines.add("t" + tick + " " + l.replaceAll("^.*?\\[AutoClear\\] ", ""));
                }
                if (cryptCase) {
                    Matcher cs = CRYPT_SAY.matcher(l);
                    Matcher cg = CRYPT_GO.matcher(l);
                    Matcher ce = CRYPT_END.matcher(l);
                    if (cs.find()) {
                        cryptSaid.add(cs.group(1) + " [" + cs.group(4) + " known]");
                        covered = cs.group(1).contains("the routes left already give");
                        plannedWhileHeard += (heardUntil < 0 || tick < heardUntil) && cs.group(1).contains("trip(s) planned") ? 1 : 0;
                        if (wantedAgain < 0 && heardUntil >= 0 && tick >= heardUntil && (cs.group(1).contains("trip(s) planned")
                                || l.contains("crypt(s) left of five") && !l.contains(" 0.0 crypt(s) left"))) {
                            wantedAgain = tick;
                        }
                        coverTick = covered && coverTick < 0 ? tick : coverTick;
                        System.out.println("[" + name + "] t" + tick + " " + l.replaceAll("^.*?\\[Autopilot\\]", "[Autopilot]"));
                    } else if (cg.find()) {
                        cryptTrips.add(cg.group(1));
                        firstTrip = firstTrip < 0 ? tick : firstTrip;
                        routesBeforeTrip = routesBeforeTrip < 0 ? routesDone.size() : routesBeforeTrip;
                        tripsWhileCovered += covered ? 1 : 0;
                        System.out.println("[" + name + "] t" + tick + " " + l.replaceAll("^.*?\\[Autopilot\\]", "[Autopilot]"));
                    } else if (ce.find()) {
                        cryptEnds.add(ce.group(1) + " " + ce.group(2) + " -> " + ce.group(3));
                        cryptEndTick = cryptEndTick < 0 && tombsOpened > 0 ? tick : cryptEndTick;
                        System.out.println("[" + name + "] t" + tick + " " + l.replaceAll("^.*?\\[Autopilot\\]", "[Autopilot]"));
                    } else if (!cryptTrips.isEmpty() && (l.contains("Sim superboom") || l.contains("[AutoClear] Prince:"))) {
                        cryptBooms += l.contains("Sim superboom") ? 1 : 0;
                        tombsOpened += l.contains("[AutoClear] Prince: tomb at") && l.contains("opened") ? 1 : 0;
                        System.out.println("[" + name + "] t" + tick + " " + l.replaceAll("^.*?\\] ", ""));
                    }
                }
                if (l.contains("[AutoSecret] autopilot: no Wither Key for the door")) {
                    keyNote = true;
                }
                Matcher gf = GOES_FIRST.matcher(l);
                if (gf.find()) {
                    goesFirst.put(gf.group(1), picks.size());   // said again after it was taken back: from there
                }
                Matcher fw = FIRST_WARP.matcher(l);
                if (fw.find() && Double.parseDouble(fw.group(1)) >= DRAW_MS && !picks.isEmpty()) {
                    lateTrips.add(picks.get(picks.size() - 1)[1]);
                }
                Matcher m = PICK.matcher(l);
                if (planEnd < 0 && l.contains("[Autopilot] the plan is used up short of 300")) {
                    planEnd = picks.size();
                }
                // The last step's crypt trips are logged as CLEAR picks of rooms already cleared: not room clears.
                if (!l.contains(" - the last step: ") && m.find()) {
                    String kind = m.group(1);
                    String room = m.group(2);
                    if (planEnd >= 0 && planResumed == null && kind.equals("CLEAR")
                            && picks.stream().noneMatch(p -> p[0].equals("CLEAR") && p[1].equals(room))) {
                        planResumed = room;
                    }
                    if (l.contains("Intentionally Insta Clear Bad Rooms")) {
                        badFirst.putIfAbsent(room, picks.size());
                    }
                    if (keyNote && kind.equals("CLEAR")) {
                        keyClears.add(picks.size());
                    }
                    keyNote = false;
                    picks.add(new String[]{kind, room, String.valueOf(tick)});
                    Integer n = kind.equals("SECRET") ? unfound.remove(room) : null;
                    if (n != null) {
                        // The route stands in for finding them: the room's secrets count from now on.
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets",
                                new Class<?>[]{String.class, int.class}, new Object[]{room, n}));
                    }
                }
            }
            mark = upTo;
            if (tombsAsAtStart) {
                tombsAsAtStart = false;
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "princeLast",
                        new Class<?>[]{boolean.class}, new Object[]{false}));
            }
            if (name.equals(QUIZ_TOMBS) && clearing && goalTick < 0) {
                boolean on = ctx.computeOnClient(mc -> tombsHeld());
                heldTicks += on ? 1 : 0;
                openTicks += on ? 0 : 1;
            }
            if (name.equals(ICE_LAST) && quizAt < 0 && Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.QuizState", "started")))) {
                quizAt = tick;
            }
            if (name.equals(ICE_LAST) && quizAt >= 0 && tick >= quizAt + 20) {
                break;   // the Quiz began: the hold is over
            }
            if (quizCase(name) && goalTick < 0 && Boolean.TRUE.equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.QuizState", "started")))) {
                goalTick = tick;
            }
            if (name.equals(MID300) && pushTick < 0 && tick >= 40 && !picks.isEmpty()
                    && picks.get(picks.size() - 1)[0].equals("CLEAR")
                    && "AUTO_CLEAR".equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "phaseName")))
                    && !simCleared.contains(picks.get(picks.size() - 1)[1])) {
                pushTick = tick;
                pushRoom = picks.get(picks.size() - 1)[1];
                ctx.runOnClient(mc -> push300(true, 12));   // twelve left: routes are worth taking after 300 too
                score300Forced = 0;
                System.out.println("[" + name + "] score pushed past 300 at tick " + tick + " in " + pushRoom + "'s clear");
            }
            if (name.equals(CRYPT_FIVE) || name.equals(CRYPT_ONCE)) {
                if (pushTick < 0) {
                    pushTick = tick;
                    ctx.runOnClient(mc -> push300(name.equals(CRYPT_ONCE), 0));
                    score300Forced = 0;
                }
                if (name.equals(CRYPT_FIVE) && cryptTrips.isEmpty()) {
                    int hold = picks.size() < 10 ? 5 : 1;
                    ctx.runOnClient(mc -> holdCrypts(hold));
                }
                if (name.equals(CRYPT_ONCE)) {
                    ctx.runOnClient(mc -> forceScore("lastInputs", "crypts", 0));
                }
                if (Boolean.TRUE.equals(ctx.computeOnClient(mc -> force300()))) {
                    score300Forced++;
                }
            }
            if (name.equals(CRYPT_HEARD)) {
                if (heardUntil < 0 && !cryptSaid.isEmpty()) {
                    heardUntil = tick + 200;
                }
                boolean hear = heardUntil < 0 || tick < heardUntil;
                ctx.runOnClient(mc -> {
                    force300();
                    holdCrypts(1);
                    if (hear) {
                        threeHeardKills();
                    }
                });
            }
            if (name.equals(NEED) && pushTick < 0 && !picks.isEmpty() && picks.get(picks.size() - 1)[0].equals("SECRET")
                    && "ROUTE".equals(ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "phaseName")))) {
                pushTick = tick;
                pushRoom = picks.get(picks.size() - 1)[1];
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                            new Object[]{"test-need", (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal")});
                    for (int i = 0; i < 5; i++) {
                        ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
                    }
                });
                System.out.println("[" + name + "] every secret and 5 crypts credited at tick " + tick + " in " + pushRoom
                        + "'s route");
            }
            if (name.equals(NEED) && (needStop >= 0 && tick >= needStop + 20 || pushRoomDone || pushTick >= 0
                    && tick > pushTick + 400)) {
                break;
            }
            if (name.equals(MID300) && pushTick >= 0) {
                // The sim's floor keeps its puzzles' 10-a-piece skill penalty, so its tab never adds up to 300: hold the
                // calculator's result at 305 every tick from the push on (it recalculates about once a second).
                if (Boolean.TRUE.equals(ctx.computeOnClient(mc -> force300()))) {
                    score300Forced++;
                }
            }
            if (name.equals(CHESTBLOOD)) {
                if (chestRoom == null && tick >= 40) {
                    chestRoom = noteTestChest(ctx);
                    if (chestRoom == null) {
                        break;
                    }
                    System.out.println("[" + name + "] chest rule told of a chest in " + chestRoom + " at tick " + tick);
                } else if (chestRoom != null) {
                    ctx.runOnClient(mc -> holdChestClock());
                }
                if (bloodTick >= 0 && tick >= bloodTick + 20) {
                    break;
                }
            }
            if (name.equals(ICE_SOLVER) && !iceSolverOn && tick >= Integer.getInteger("testkit.iceSolverOffTicks", 2400)) {
                break;   // solver off: two minutes of the run is plenty to show no trip to Ice Fill went out
            }
            if ((COST_TRIPS.contains(name) || name.equals(ICE_SOLVER)) && goalTick >= 0 && tick >= goalTick + 20) {
                break;   // the trip's goal is reached: the rest of the run is not this case
            }
            if (name.equals(CRYPT_KILL) && cryptEndTick >= 0 && tick >= cryptEndTick + 60) {
                break;   // a tomb was opened and its trip ended: the rest of the run is not this case
            }
            if (name.equals(CRYPT_ONCE) && !cryptEnds.isEmpty()) {
                onceEnd = onceEnd < 0 ? tick : onceEnd;
                if (tick >= onceEnd + 200) {
                    break;   // a repeat comes in the ticks after the first trip
                }
            }
            if (name.equals(CRYPT_HEARD) && wantedAgain >= 0 && tick >= wantedAgain + 40) {
                break;
            }
            if (name.equals(HERE) && planEnd >= 0) {
                break;   // the sweep after the plan is not this case
            }
            if (name.equals(CRYPT_COUNTED) && routesDone.size() >= 3) {
                break;
            }
            if (name.equals(CRYPT_COVER) && coverTick >= 0 && !routesDone.isEmpty() && tick >= coverTick + 100) {
                break;   // the planner left the crypts to the routes, and a route went: enough
            }
            boolean running = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
            started |= running;
            if (started && !running) {
                ended = true;
                break;
            }
            if (name.equals(PARTY_OFF) && !picks.isEmpty() && !picks.get(picks.size() - 1)[0].equals("SECRET")
                    && unfound.isEmpty()) {
                break;   // every route taken; the clears after them are not this case
            }
        }
        stop(ctx);
        // Visits: runs of consecutive picks in one room; a room with two visits was toured twice.
        List<String> visits = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> twice = new ArrayList<>();
        String prev = null;
        for (String[] p : picks) {
            if (!p[1].equals(prev)) {
                if (!seen.add(p[1])) {
                    twice.add(p[1] + "@" + p[2]);
                }
                visits.add(p[1]);
                prev = p[1];
            }
        }
        int secrets = (int) picks.stream().filter(p -> p[0].equals("SECRET")).count();
        int clears = (int) picks.stream().filter(p -> p[0].equals("CLEAR")).count();
        String seq = String.join(" > ", picks.stream().map(p -> p[0].charAt(0) + ":" + p[1]).toList());
        String did = String.format(Locale.US, "%d pick(s) (%d clear, %d secret) in %d visit(s), %.1f s, score %d, 300 at %s",
                picks.size(), clears, secrets, visits.size(), tick / 20.0, score, score300 < 0 ? "-" : (score300 / 20.0) + " s");
        System.out.println("[" + name + "] RESULT: " + did + "; routes " + routes.size() + "; picks " + seq);
        boolean acted = secrets >= 3;
        String preBlood = ctx.computeOnClient(SimAutoSecretTests::preBloodName);
        lastPicks = picks;
        lastTick = tick;
        switch (name) {
            case CRYPT_COUNTED -> row(name, countSkips >= 2 && countRan == 0 && sameTick == countSkips, countSkips
                    + " crypt node(s) passed over, " + countRan + " that attacked, " + sameTick + " with the next node in the"
                    + " same tick; " + did);
            case CRYPT_KILL, CRYPT_COVER, CRYPT_MET, CRYPT_OFF, CRYPT_FIVE, CRYPT_ONCE, CRYPT_HEARD -> {
                int blown = ctx.computeOnClient(mc -> (int) ModUnderTest.staticCall(SIM_SCORE, "cryptsBlown")) - blownBefore;
                String what = cryptTrips.size() + " crypt trip(s) " + cryptTrips + ", ended " + cryptEnds + ", Auto Clear opened "
                        + tombsOpened + " tomb(s) on them, sim superboom line(s) after the first trip " + cryptBooms
                        + ", the sim's crypt count rose by " + blown + ", planner said " + cryptSaid + "; " + did;
                switch (name) {
                    // Acted: routes ran first (crypt trips are the end of the run), then a tomb was opened and counted.
                    case CRYPT_KILL -> row(name, !cryptTrips.isEmpty() && tombsOpened >= 1 && cryptBooms >= 1 && blown >= 1
                            && routesBeforeTrip >= 3, routesBeforeTrip + " route(s) run before the first crypt trip (need 3); " + what);
                    case CRYPT_COVER -> row(name, coverTick >= 0 && tripsWhileCovered == 0 && !routesDone.isEmpty(),
                            "routes cover the crypts said at t" + coverTick + ", trips begun while it said so "
                            + tripsWhileCovered + ", routes run " + routesDone.size() + "; " + what);
                    case CRYPT_MET -> row(name, cryptTrips.isEmpty() && cryptSaid.stream().anyMatch(
                            x -> x.contains("the score needs no more points")) && picks.size() >= 3, what);
                    // Every trip here began at 300 or more; the run ended by itself with nothing more to take.
                    case CRYPT_FIVE -> {
                        String end = cryptSaid.isEmpty() ? "" : cryptSaid.get(cryptSaid.size() - 1);
                        row(name, score300Forced > 100 && !cryptTrips.isEmpty() && tombsOpened >= 1 && blown >= 1
                                && (end.contains("the tab counts five") || end.contains("no crypt position is known")
                                // the score read under 300 that tick, so the line words it as points; the count is what matters
                                || end.contains("needs no more points") && blown >= 4),
                                "300 held for " + score300Forced + " ticks; " + what);
                    }
                    case CRYPT_HEARD -> row(name, cryptSaid.stream().anyMatch(x -> x.contains("five with the kills heard"))
                            && plannedWhileHeard == 0 && wantedAgain >= 0, plannedWhileHeard + " trip(s) planned while the kills heard made five (until t"
                            + heardUntil + "), a crypt wanted again at t" + wantedAgain + "; " + what);
                    case CRYPT_ONCE -> {
                        int again = cryptTrips.size() - (int) cryptTrips.stream().distinct().count();
                        row(name, cryptEnds.stream().anyMatch(x -> x.matches("done ([5-9]|1[0-9]) -> \\1.*")) && tombsOpened == 0 && again == 0,
                                again + " repeat trip(s) to a room where none opened; " + what);
                    }
                    default -> row(name, cryptTrips.isEmpty() && cryptSaid.isEmpty() && acted, what);
                }
            }
            case ICE_LAST -> row(name, iceWait && iceTours > 0 && iceBad.isEmpty(), (iceWait ? "Ice Fill waited for the Quiz"
                    : "Ice Fill never waited for the Quiz (the case could not act)") + "; " + iceTours + " tour line(s) with Ice"
                    + " Fill while it waited, Ice Fill before the Quiz in " + iceBad.size() + (iceBad.isEmpty() ? ""
                    : ": " + iceBad.get(0)) + "; Quiz began at " + (quizAt < 0 ? "never" : quizAt) + "; " + did);
            case INSTA_AP, COST_ALL, COST_BIG, BADROOMS, COST_QUIZ, COST_ICE, COST_BLOOD, ICE_SOLVER, MAPWAIT, QUIZ_TOMBS, MW_FLOORS -> {
                // judged by instaAp / instaCost
            }
            case CHESTBLOOD -> {
                Integer room = chestRoom == null ? null : clearedAt.get(chestRoom);
                row(name, chestGrabbed && chestCounted && room != null && (bloodPick || bloodTick >= 0 && room < bloodTick),
                        chestRoom == null ? "no uncleared mob room to put the chest in (the case could not act); " + did
                                : "chest in " + chestRoom + (chestGrabbed && chestCounted ? ""
                                : " (the rule never counted it as cleared: the case could not act)")
                                + "; the room was cleared on the map at " + (room == null ? "never" : room) + ", the blood door"
                                + " step began at " + (bloodPick ? "a tick on the way (blood any time: the room must only be cleared by"
                                + " the end)" : (bloodTick < 0 ? "never" : bloodTick) + " (the room must be cleared first)") + "; "
                                + did);
            }
            case MID300 -> {
                int on = goOnTick;
                long clearsOn = on < 0 ? 0 : clearedAt.values().stream().filter(t -> t > on).count();
                long routesOn = on < 0 ? 0 : picks.stream().skip(goOnPicks).filter(p -> p[0].equals("SECRET")).count();
                List<String> uncleared = SimAutoClearTests.floor(ctx).stream().filter(r -> r.mob() && !r.cleared())
                        .map(SimAutoClearTests.Room::name).toList();
                row(name, pushTick >= 0 && pushRoomDone && on >= 0 && clearsOn >= 3 && routesOn >= 1 && ended && endWhy != null
                                && endWhy.contains("nothing left it can reach") && uncleared.isEmpty(),
                        pushTick < 0 ? "no Auto Clear step to push the score in (the case could not act); " + did
                                : "score pushed at " + pushTick + " in " + pushRoom + "'s clear, which " + (pushRoomDone
                                ? "ran to its end" : "was cut short") + "; carried on from " + (on < 0 ? "never" : on) + " with "
                                + clearsOn + " more room(s) cleared (need 3) and " + routesOn + " route(s) picked (need 1); "
                                + (ended ? "ended by itself: " + endWhy : "did not end by itself") + "; mob rooms left uncleared "
                                + uncleared + "; calculator held at 305 on " + score300Forced + " tick(s); " + did);
            }
            case NEED -> row(name, pushTick >= 0 && needStop >= 0 && needStop - pushTick <= 60 && !pushRoomDone
                            && score >= 0 && score < 300,
                    pushTick < 0 ? "no route running to credit the secrets in (the case could not act); " + did
                            : "secrets credited at " + pushTick + " in " + pushRoom + "'s route; route stopped at "
                            + (needStop < 0 ? "never" : needStop + " (" + (needStop - pushTick) + " ticks after, 60 allowed)")
                            + "; the route " + (pushRoomDone ? "ran to its end first" : "did not finish") + "; last score read "
                            + score + " (must be under 300: the 300 finish is not what stopped it); " + needLine);
            case SOLO, HERE -> {
                // Per room (killer560 2026-11-26): a room's clear, then its secrets, then the next room's clear.
                List<String[]> plan = planEnd < 0 ? picks : picks.subList(0, planEnd);
                List<String> planTwice = new ArrayList<>();
                Set<String> planSeen = new HashSet<>();
                String before = null;
                // Save Room Before Blood (the default): that room's secrets are the plan's last route, nothing comes after them.
                List<String> after = afterSaved(plan, preBlood);
                String savedLast = null;
                for (String[] p : plan) {
                    savedLast = p[0].equals("SECRET") ? p[1] : savedLast;
                }
                for (String[] p : plan) {
                    if (!p[1].equals(before) && !planSeen.add(p[1]) && !p[1].equals(savedLast)) {
                        planTwice.add(p[1] + "@" + p[2]);
                    }
                    before = p[1];
                }
                List<String> broken = new ArrayList<>();
                int perRoom = 0;
                for (int i = 0; i < plan.size(); i++) {
                    if (!plan.get(i)[0].equals("CLEAR") || keyClears.contains(i)) {
                        continue;
                    }
                    String room = plan.get(i)[1];
                    if (room.equals(savedLast)) {
                        continue;
                    }
                    if (plan.stream().noneMatch(p -> p[0].equals("SECRET") && p[1].equals(room))) {
                        continue;
                    }
                    for (int j = i + 1; j < plan.size(); j++) {
                        String[] p = plan.get(j);
                        if (p[0].equals("SECRET") && p[1].equals(room)) {
                            perRoom++;
                            break;
                        }
                        if (p[0].equals("CLEAR") && !p[1].equals(room)) {
                            broken.add(room + " (next clear " + p[1] + " before its secrets)");
                            break;
                        }
                    }
                }
                if (far) {
                    // What unsent rooms could break: the saved room's hold and the trips. The room by room order is the
                    // near case's: a mob he is never shown makes Auto Clear hand a room back to a later visit.
                    long unreached = LogTap.since(mark).stream().filter(l -> l.contains("[Autopilot] Couldn't get to")).count();
                    row(name, acted && after != null && after.isEmpty() && preBlood.equals(savedLast) && simCleared.size() >= 12
                            && routesDone.size() >= 11 && unreached == 0, "saved for last: " + savedLast + "; picked after "
                            + preBlood + "'s secrets: " + after + "; rooms it could not get to " + unreached + ", sim cleared "
                            + simCleared.size() + ", routes run " + routesDone.size() + "; " + did);
                    break;
                }
                row(name, acted && simCleared.size() >= 6 && routesDone.size() >= 3 && perRoom >= 3 && broken.isEmpty()
                        && planTwice.isEmpty() && planResumed == null && armsInClear.isEmpty()
                        && (name.equals(HERE) || after == null || after.isEmpty())
                        && (name.equals(SOLO) || priced >= 3 && priceBad == null && !unfound.isEmpty()), (name.equals(SOLO) ? ""
                        : priced + " clear(s) behind shut wither doors weighed, " + (priceBad == null ? "each at its own work" : priceBad)
                        + "; routes left out " + unfound.keySet() + "; ") + "route nodes armed during a clear "
                        + armsInClear + "; " + (planResumed == null ? "" : "the plan was called used up"
                        + " short of 300 after " + plan.size() + " pick(s) with " + planResumed + " still to clear; ")
                        + perRoom + " room(s) cleared then secreted, out of order " + broken
                        + ", rooms visited twice " + planTwice + " (saved for last: " + savedLast + "; picked after " + preBlood + "'s secrets: " + after + "; " + plan.size() + " pick(s) in the plan, "
                        + (picks.size() - plan.size()) + " after it), sim cleared " + simCleared.size() + ", routes run "
                        + routesDone.size() + "; " + did);
            }
            case CLEAR_THEN -> {
                int lastClear = -1;
                int firstSecret = Integer.MAX_VALUE;
                for (int i = 0; i < picks.size(); i++) {
                    if (picks.get(i)[0].equals("CLEAR")) {
                        lastClear = i;
                    } else if (picks.get(i)[0].equals("SECRET")) {
                        firstSecret = Math.min(firstSecret, i);
                    }
                }
                // Acted: several clears and then routes; no route before the last clear; no room cleared or secreted twice.
                List<String> again = new ArrayList<>();
                Set<String> once = new HashSet<>();
                for (String[] p : picks) {
                    if (!p[0].equals("EXPLORE") && !once.add(p[0] + " " + p[1])) {
                        again.add(p[0] + " " + p[1]);
                    }
                }
                List<String> after = afterSaved(picks, preBlood);
                row(name, clears >= 3 && secrets >= 1 && lastClear < firstSecret && again.isEmpty()
                        && (after == null || after.isEmpty()), (lastClear < firstSecret ? "no route" : "a route")
                        + " before the last clear, picked twice " + again + ", picked after " + preBlood + "'s secrets: " + after
                        + "; " + did);
            }
            case SAVE_OFF -> {
                // Its place in the order is up to his mana and the trips. A normal room is cleared and secreted in one visit.
                List<String> work = picks.stream().filter(p -> p[0].equals("CLEAR") || p[0].equals("SECRET")).map(p -> p[0] + " " + p[1]).toList();
                int at = work.indexOf("CLEAR " + preBlood);
                boolean oneVisit = at >= 0 && at + 1 < work.size() && work.get(at + 1).equals("SECRET " + preBlood);
                row(name, acted && !saved && oneVisit, preBlood + (oneVisit ? " cleared and secreted in one visit"
                        : ": its secrets were not picked right after its clear") + ", picked after them: " + afterSaved(picks, preBlood)
                        + (saved ? ", held back for last" : "") + "; " + did);
            }
            case PARTY_ON -> {
                Set<String> cleared = new HashSet<>();
                int pairs = 0;
                List<String> early = new ArrayList<>();
                Set<String> secreted = new HashSet<>();
                for (int i = 0; i < picks.size(); i++) {
                    String[] p = picks.get(i);
                    if (p[0].equals("CLEAR")) {
                        cleared.add(p[1]);
                        if (secreted.contains(p[1])) {
                            early.add(p[1]);
                        }
                    } else if (p[0].equals("SECRET")) {
                        secreted.add(p[1]);
                        if (i > 0 && picks.get(i - 1)[0].equals("CLEAR") && picks.get(i - 1)[1].equals(p[1])) {
                            pairs++;
                        }
                    }
                }
                row(name, acted && pairs >= 2 && early.isEmpty(), pairs + " clear-then-route visit(s), rooms secreted"
                        + " before their clear " + early + "; " + did);
            }
            default -> {
                int lastSecret = -1;
                int firstClear = Integer.MAX_VALUE;
                for (int i = 0; i < picks.size(); i++) {
                    if (picks.get(i)[0].equals("SECRET")) {
                        lastSecret = i;
                    } else if (picks.get(i)[0].equals("CLEAR") && !keyRooms.contains(picks.get(i)[1])
                            && !keyClears.contains(i)) {
                        // A wither key room's clear is the key to more routes (no teammate opens the door in the sim).
                        firstClear = Math.min(firstClear, i);
                    }
                }
                row(name, acted && firstClear > lastSecret, (firstClear > lastSecret ? "no clear" : "a clear")
                        + " before the last route (key room clears allowed: " + keyRooms + ", key-wanted clears " + keyClears.size() + "); " + did);
            }
        }
    }

    /**
     * The last decision's clears behind shut wither doors: a clear's seconds less the trip there must be the clear's own work. The planner takes the
     * trip off to weigh the rooms, so one counted with the door and one without made every room behind a door look 1.5 s quicker than it is.
     */
    private void doorPrices() {
        Map<Object, Object> rooms = new HashMap<>();
        for (Object r : (List<?>) ModUnderTest.staticCall("com.killer560.hub.livemap.RoomStatus", "rooms")) {
            rooms.put(Mod.call(r, "name"), r);
        }
        Object trips = Mod.staticCall("autosecret.Autopilot", "tourTravel");
        for (Object c : (List<?>) Mod.field("autosecret.Autopilot", "laterWork")) {
            Object room = rooms.get(Mod.call(c, "room"));
            if (room == null || !"CLEAR".equals(String.valueOf(Mod.call(c, "kind")))) {
                continue;
            }
            double work = (double) Mod.call(c, "seconds") - (double) Mod.call(trips, "fromHere", Mod.call(c, "room"));
            double own = (double) Mod.staticCall("autosecret.Autopilot", "clearEstimate", room) * (double) Mod.staticCall(
                    "autosecret.AutopilotEstimates", "factor", Mod.staticCall("autosecret.AutopilotEstimates", "key", c));
            priced++;
            if (Math.abs(work - own) > 0.05 && priceBad == null) {
                priceBad = String.format(Locale.US, "%s weighed as %.2f s of work, its clear is %.2f s", Mod.call(c, "room"), work, own);
            }
        }
    }

    /** 1203-sim-ap-mw-floors (and the two cases judged on its runs): Solo 300 floor by floor, mode by mode. */
    private void mwFloors(ClientGameTestContext ctx, List<String> cases) {
        if (cases.contains(MW_FLOORS) || cases.contains(TRIP_WAIT)) {
            mwPass(ctx, cases.contains(MW_FLOORS), false);
        }
        if (cases.contains(SOLO_BLOOD)) {
            mwPass(ctx, false, true);
        }
    }

    /** One pass of floors by modes; {@code keyPass}: the Blood Key held from the start (solo300-blood's own runs). */
    private void mwPass(ClientGameTestContext ctx, boolean full, boolean keyPass) {
        giveKey = keyPass;
        String[] floors = System.getProperty("testkit.apmwFloors", full ? "1,2,3" : keyPass ? "1,2" : "1").split(",");
        String[] modes = System.getProperty("testkit.apmwModes", full ? "off,blink,noblink" : "off,noblink").split(",");
        String codeBefore = System.getProperty("testkit.mobfloorCode");
        List<String> problems = new ArrayList<>();
        int keyed = 0;
        int early = 0;
        List<String> late = new ArrayList<>();
        warmWait = 0;
        warmLine = "none";
        try {
            for (String mode : modes) {
                String m = mode.trim();
                SimAcPlanMw1203Tests.setMode(ctx, m);
                double total = 0;
                for (String f : floors) {
                    int fi = Integer.parseInt(f.trim());
                    System.setProperty("testkit.mobfloorCode", MW_CODES[fi - 1]);
                    try {
                        one(ctx, MW_FLOORS);
                    } catch (Throwable t) {
                        t.printStackTrace(System.out);
                        problems.add(m + " floor " + fi + " threw: " + t);
                    } finally {
                        stop(ctx);
                        SimMobFloorTests.leave(ctx);
                    }
                    System.out.println(String.format(Locale.US, "[%s] APMW %s %d score %d at %s s, plan used up at %s s, blood at"
                                    + " %s s, key at %s s, run %.1f s, blood door %s", MW_FLOORS, m, fi, finalScore,
                            secs(finalTick), secs(planDoneTick), secs(bloodOpenTick), secs(keyTick), lastTick / 20.0,
                            floorNeedsKey ? "needs the key" : "opens without a key"));
                    System.out.println("[" + MW_FLOORS + "] APMW-SCORE " + m + " " + fi + " " + String.join(" ", scoreSteps));
                    if (finalScore < 0 || lastTick >= Integer.getInteger("testkit.acplanMinutes", 7) * 1200 - 1) {
                        problems.add(m + " floor " + fi + ": score " + finalScore + ", run " + lastTick + " ticks (did not end"
                                + " by itself)");
                    } else {
                        total += finalTick / 20.0;
                    }
                    if (floorNeedsKey && keyTick >= 0 && finalTick >= 0 && keyTick < finalTick) {
                        keyed++;
                        if (keyPass ? bloodPick : bloodOpenTick >= 0 && bloodOpenTick < finalTick) {
                            early++;
                        } else {
                            late.add(m + " floor " + fi);
                        }
                    }
                }
                System.out.println(String.format(Locale.US, "[%s] APMW-TOTAL %s final scores at %.1f s", MW_FLOORS, m, total));
            }
        } finally {
            giveKey = false;
            SimAcPlanMw1203Tests.setMode(ctx, "off");
            if (codeBefore == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
        }
        if (keyPass) {
            // The key is held from the start, so nothing but the plan decides when the door opens: in every run Solo 300's own
            // pick opens it on the way (origin picks no door before the end; the sim's tab never reaches 300, so the last
            // score is no mark - the pick and its text are).
            row(SOLO_BLOOD, keyed > 0 && early == keyed && problems.isEmpty(), keyed + " run(s) with the Blood Key held from the"
                    + " start: the door picked on the way in " + early + ", not in " + late
                    + (keyed == 0 ? " (the case could not act)" : "") + (problems.isEmpty() ? "" : "; " + problems));
            return;
        }
        row(MW_FLOORS, problems.isEmpty(), problems.isEmpty() ? "every run ended by itself (times in the APMW lines)"
                : String.join("; ", problems));
        row(TRIP_WAIT, warmWait <= 250, String.format(Locale.US, "longest map trip wait behind a warm-up %.0f ms (250 allowed): %s",
                warmWait, warmLine));
    }

    private static String secs(int tick) {
        return tick < 0 ? "-" : String.format(Locale.US, "%.1f", tick / 20.0);
    }

    /**
     * Forgets what earlier runs learned a route covers: these one-node routes end before their secret counts, so a room learns
     * "0 secrets" and the next run clears it by hand instead of starting with its route.
     */
    private static void forgetCoverage(ClientGameTestContext ctx) {
        String cov = "autoroutes.SecretCoverage";
        dev.testkit.gametest.mod.Mod.call(dev.testkit.gametest.mod.Mod.field(cov, "LEARNED"), "clearForTest");
        ctx.runOnClient(mc -> ((Map<?, ?>) dev.testkit.gametest.mod.Mod.field(cov, "CACHE")).clear());
    }

    /** 1126-sim-autopilot-instaclear: the fixed floor with Allow Insta Clearing OFF, then ON, the same rooms armed. */
    private void instaAp(ClientGameTestContext ctx) {
        armList = new ArrayList<>();
        armRush = null;
        instaFor = false;
        forgetCoverage(ctx);
        one(ctx, INSTA_AP);
        if (lastPicks == null) {
            return;
        }
        List<String[]> off = lastPicks;
        int offTick = lastTick;
        List<String> offLines = new ArrayList<>(instaLines);
        stop(ctx);
        SimMobFloorTests.leave(ctx);
        instaFor = true;
        forgetCoverage(ctx);
        one(ctx, INSTA_AP);
        if (lastPicks == null) {
            return;
        }
        List<String[]> on = lastPicks;
        int onTick = lastTick;
        String offSeq = String.join(">", off.stream().map(p -> p[0].charAt(0) + ":" + p[1]).toList());
        String onSeq = String.join(">", on.stream().map(p -> p[0].charAt(0) + ":" + p[1]).toList());
        List<String> onDone = instaDone(instaLines);
        // instaroute-1202: an armed room whose secrets the run takes starts with its route, and flips without a CLEAR pick. The
        // mod's own line is asked for: a room that a passing warp flipped before its pick would look the same without it.
        List<String> viaRoute = new ArrayList<>();
        for (String r : onDone) {
            String[] first = on.stream().filter(p -> p[1].equals(r)).findFirst().orElse(null);
            if (first != null && first[0].equals("SECRET")
                    && instaLines.stream().anyMatch(l -> l.contains("insta clear: " + r + " starts with its route"))
                    && routesDone.contains(r) && on.stream().noneMatch(p -> p[0].equals("CLEAR") && p[1].equals(r))) {
                viaRoute.add(r);
            }
        }
        List<String> offDone = instaDone(offLines);
        boolean credited = armList.stream().anyMatch(r -> instaLines.stream().anyMatch(l -> l.contains("insta clear " + r + " (")
                || l.contains("insta clear " + r + " first")));
        boolean rushOut = armRush == null || instaLines.stream().anyMatch(l -> l.contains("insta clear: " + armRush
                + " left out - a blood rush room"));
        List<String> rushCredited = new ArrayList<>();
        for (String l : instaLines) {
            for (String r : rushFor) {
                if (l.contains("insta clear " + r + " (") || l.contains("insta clear " + r + " first")) {
                    rushCredited.add(r);
                }
            }
        }
        System.out.println("[" + INSTA_AP + "] armed " + armList + " + rush " + armRush + "; rush path " + rushFor + "; off "
                + offTick + " ticks, insta cleared " + offDone + ": " + offSeq + "; on " + onTick + " ticks, insta cleared "
                + onDone + ": " + onSeq);
        // Acted: ON really insta cleared at least 3 armed rooms (the sim's own line; neighbors the map showed after 8-10
        // ticks next door are not insta clears), no fewer than OFF; the rush room was left out and no rush room credited;
        // ON is really faster (11-26 pc2: 1147 vs 1447 ticks with 3 of 5).
        row(INSTA_AP, credited && onDone.size() >= 3 && onDone.size() >= offDone.size() && rushOut && rushCredited.isEmpty()
                        && onTick < offTick && !viaRoute.isEmpty(),
                "armed " + armList.size() + ", insta cleared ON " + onDone.size() + " " + onDone + " / OFF " + offDone.size()
                        + (credited ? ", credited" : ", NOT credited") + ", rush room " + armRush + (rushOut ? " left out"
                        : " NOT left out") + ", started with the route and never cleared by hand " + viaRoute
                        + ", rush rooms credited " + rushCredited + ", ticks off " + offTick + " on " + onTick);
    }

    /**
     * 1126-sim-instacost-*: COST_ALL once ON (count against testkit.instacostMin); a priority trip OFF then ON, the same
     * rooms armed, each run stopped once its goal is reached.
     */
    /**
     * 1127-sim-ap-icefill-solver: Auto Ice Fill works with the Ice Fill Solver off (mod autos-solver-off-1229), so the
     * Autopilot plans the trip with the solver off as with it on. Run 1 off and run 2 on: the trip goes out in both.
     */
    private void iceSolver(ClientGameTestContext ctx) {
        try {
            instaFor = false;
            iceSolverOn = false;
            one(ctx, ICE_SOLVER);
            if (lastPicks == null) {
                return;
            }
            boolean room = iceRoomHere;
            int offGoal = goalTick;
            List<String[]> offPicks = lastPicks;
            boolean pickedIce = offPicks.stream().anyMatch(p -> "Ice Fill".equals(p[1]));
            long others = offPicks.stream().filter(p -> !"Ice Fill".equals(p[1])).count();
            stop(ctx);
            SimMobFloorTests.leave(ctx);
            iceSolverOn = true;
            one(ctx, ICE_SOLVER);
            boolean onOk = goalTick >= 0;
            row(ICE_SOLVER, room && offGoal >= 0 && onOk, "floor has Ice Fill " + room
                    + "; solver OFF: Ice Fill first at " + offGoal + ", Ice Fill picked " + pickedIce + ", other picks " + others
                    + "; solver ON: Ice Fill first at " + goalTick);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoIceFillEnabled", false));
        }
    }

    private void instaCost(ClientGameTestContext ctx, String name) {
        try {
            instaCostRuns(ctx, name);
        } finally {
            ctx.runOnClient(mc -> {
                Object auto = ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig");
                ModUnderTest.set(auto, "setAutoQuizEnabled", false);
                ModUnderTest.set(auto, "setAutoIceFillEnabled", false);
                Object as = ModUnderTest.config(AS_CONFIG);
                ModUnderTest.set(as, "setQuizFirst", true);
                ModUnderTest.set(as, "setIceFillFirst", true);
                ModUnderTest.set(as, "setBloodFirst", false);
            });
        }
    }

    private void instaCostRuns(ClientGameTestContext ctx, String name) {
        armList = new ArrayList<>();
        armRush = null;
        int[] offGoal = {-1};
        List<Integer> killClears = new ArrayList<>();
        if (name.equals(BADROOMS)) {
            // A bad room on the blood rush path is the rush's, one behind a shut door or a key room is not ready at the start: the
            // mod's own "can be insta cleared, goes first" lines say which rooms count. Floors are run until two rooms count, so
            // one room never decides the case. A floor whose path search stalled is run once more.
            String keep = System.getProperty("testkit.mobfloorCode");
            badTot = new int[5];
            badNotes.clear();
            try {
                for (String code : new String[]{SimAcPreSneakTests.CODE, SimStrandCagesTests.CODE, InstaClearTests.LIVE_FLOOR_CODE}) {
                    System.setProperty("testkit.mobfloorCode", code);
                    if (!badRooms(ctx, name, true) || badTot[0] >= 2) {
                        break;
                    }
                }
                row(name, badTot[0] >= 2 && badNotes.stream().noneMatch(s -> s.startsWith("!")) && badTot[1] * 2 > badTot[0]
                                && badTot[1] >= badTot[2] && badTot[3] < badTot[4],
                        "countable bad rooms " + badTot[0] + ", insta cleared ON " + badTot[1] + " OFF " + badTot[2]
                                + ", picks before them ON " + badTot[3] + " OFF " + badTot[4] + "; " + badNotes);
            } finally {
                if (keep == null) {
                    System.clearProperty("testkit.mobfloorCode");
                } else {
                    System.setProperty("testkit.mobfloorCode", keep);
                }
            }
            return;
        }
        if (COST_TRIPS.contains(name) && !name.equals(QUIZ_TOMBS)) {
            instaFor = false;
            one(ctx, name);
            if (lastPicks == null) {
                return;
            }
            offGoal[0] = goalTick;
            killClears.addAll(killClearTicks(lastPicks));
            stop(ctx);
            SimMobFloorTests.leave(ctx);
        }
        instaFor = true;
        one(ctx, name);
        if (lastPicks == null) {
            return;
        }
        killClears.addAll(killClearTicks(lastPicks));
        String seq = String.join(">", lastPicks.stream().map(p -> p[0].charAt(0) + ":" + p[1]).toList());
        if (name.equals(COST_BIG)) {
            instaBig(name, seq);
            return;
        }
        if (name.equals(QUIZ_TOMBS)) {
            List<String> opening = tombLines.stream().filter(l -> l.contains("opening it") || l.contains("Superboom ")).toList();
            row(name, goalTick >= 0 && quizClears > 0 && heldTicks > 0 && openTicks == 0 && opening.isEmpty(), "Quiz begun at tick "
                    + goalTick + ", " + quizClears + " clear(s) picked on its way, Auto Clear ticks before it with tombs held back "
                    + heldTicks + ", not held back " + openTicks
                    + ", tombs being opened " + opening + ", every tomb line " + tombLines + "; picks " + seq);
            return;
        }
        if (name.equals(COST_ALL)) {
            // 5: the base branch (autopilot-menu-1126, 8810ad042) insta cleared 4 of these 8 on this floor (11-26).
            // instapick-fix-1127: the first pick (Gold, next to the Entrance) is the sim's draw, not a pick decision: the
            // start takes about 12 ticks to land its first warp and the sim shows a room next door after a random 8-15
            // (9 runs on four jars: shown at 9-12, insta cleared otherwise). A first pick the sim showed before any
            // insta clear is not asked for. The other four (Gravel, Three Floors, Hallway, King Midas) always are; the
            // origin jar's fifth was Multicolored on a trip that hopped through Hallway, which Hypixel does not clear.
            int min = Integer.getInteger("testkit.instacostMin", 5);
            String first = lastPicks.isEmpty() ? null : lastPicks.get(0)[1];
            boolean drawLost = false;
            for (String l : instaLines) {
                if (l.contains(" insta cleared - ")) {
                    break;
                }
                drawLost |= first != null && armList.contains(first) && l.contains("Sim insta room: " + first + " shown on the map");
            }
            int need = drawLost ? min - 1 : min;
            System.out.println("[" + name + "] armed " + armList.size() + " " + armList + "; insta cleared " + instaAt.size()
                    + " " + instaSeq + " in " + lastTick + " ticks: " + seq);
            boolean midas = instaLines.stream().anyMatch(l -> l.contains("insta clear King Midas"));
            row(name, instaAt.size() >= need && !midas, (midas ? "King Midas was priced as an insta clear; " : "") + "armed " + armList.size() + ", insta cleared " + instaAt.size() + " "
                    + instaSeq + " (" + need + " needed" + (drawLost ? ": the sim showed the first pick " + first
                    + " before the first warp landed" : "") + "), " + lastTick + " ticks");
            return;
        }
        List<Integer> k = new ArrayList<>(killClears);
        java.util.Collections.sort(k);
        int oneClear = k.isEmpty() ? 200 : k.get(k.size() / 2);
        List<String> before = instaAt.entrySet().stream().filter(e -> goalTick >= 0 && e.getValue() <= goalTick
                && onTheWay.contains(e.getKey())).map(Map.Entry::getKey).toList();
        System.out.println("[" + name + "] armed " + armList + "; goal OFF " + offGoal[0] + " ON " + goalTick + " ticks; one kill"
                + " clear " + oneClear + " ticks " + k + "; insta cleared ON " + instaAt + "; ON picks " + seq);
        if (name.equals(MAPWAIT)) {
            // The first decision is the one a late map spoils (origin, 11-29 run 1: "C:Mines" decided before the rooms read
            // as unshown, Gold next door killed later): with the map waited for, the first clear is an armed room's insta.
            String first = lastPicks.stream().filter(p -> p[0].equals("CLEAR")).map(p -> p[1]).findFirst().orElse(null);
            boolean ok = first != null && armList.contains(first) && instaAt.containsKey(first);
            row(name, ok && goalTick >= 0, "first clear pick " + first + (ok ? " insta cleared at tick " + instaAt.get(first)
                    : first != null && armList.contains(first) ? " (armed, not insta cleared)" : " (not an armed room: decided"
                    + " before the map read the armed rooms as unshown)") + "; insta cleared " + instaAt + "; goal ON " + goalTick
                    + "; picks " + seq);
            return;
        }
        if (name.equals(COST_BLOOD)) {
            List<String> early = instaAt.entrySet().stream().filter(e -> goalTick < 0 || e.getValue() < goalTick)
                    .map(Map.Entry::getKey).toList();
            row(name, goalTick >= 0 && offGoal[0] >= 0 && !armList.isEmpty() && early.isEmpty() && onTheWay.isEmpty()
                            && goalTick <= offGoal[0] + oneClear,
                    "armed " + armList + ", insta cleared before the Blood door " + early + " (picked first " + onTheWay
                            + "), the door open OFF " + offGoal[0] + " ON " + goalTick + " (allowed " + (offGoal[0] + oneClear) + ")");
            return;
        }
        row(name, goalTick >= 0 && offGoal[0] >= 0 && !before.isEmpty() && goalTick <= offGoal[0] + oneClear,
                "armed " + armList + ", insta cleared on the trip before the goal " + before + " (trip picks " + onTheWay
                        + ", all insta " + instaAt.keySet() + "), goal OFF " + offGoal[0] + " ON " + goalTick
                        + " (allowed " + (offGoal[0] + oneClear) + ")");
    }

    /**
     * 1202-sim-badrooms (acbadrooms-1202, killer560 2026-12-02: "insta-clear those rooms first and then go back to
     * secreting"): one floor in Solo 300 with every mob room armed as an insta room and Allow Insta Clearing ON,
     * Intentionally Insta Clear Bad Rooms OFF then ON. The rooms that count are the bad ones the mod said "can be insta
     * cleared, goes first" for. With ON more than half of them are insta cleared (the sim's own line) and no fewer than with
     * OFF, from that line on no other room is picked before one of them, its first pick is the setting's, and over the floors
     * they come after fewer picks than with OFF. OFF never says it. OFF insta clearing them too is no fault: since the plan
     * prices every trip (8f868beba0, 12-05) it mostly does, only later.
     *
     * @param retry a counted room lost behind a path search longer than the sim's shortest wait before it shows a room next
     *              door is no judgment on the plan: the floor is run once more
     * @return false when nothing ran
     */
    private boolean badRooms(ClientGameTestContext ctx, String name, boolean retry) {
        armList = new ArrayList<>();
        armTiles.clear();
        instaFor = true;
        badFor = false;
        one(ctx, name);
        if (lastPicks == null) {
            return false;
        }
        Map<String, Integer> offAt = new TreeMap<>(instaAt);
        List<String[]> offPicks = lastPicks;
        int offSaid = badFirst.size();
        System.out.println("[" + name + "] OFF: insta cleared " + offAt + "; picks " + badSeq(offPicks));
        stop(ctx);
        SimMobFloorTests.leave(ctx);
        badFor = true;
        one(ctx, name);
        if (lastPicks == null) {
            return false;
        }
        Set<String> count = goesFirst.keySet();
        System.out.println("[" + name + "] ON: counted " + goesFirst + ", insta cleared " + instaAt + ", said first " + badFirst
                + ", late trips " + lateTrips + "; picks " + badSeq(lastPicks));
        stop(ctx);
        SimMobFloorTests.leave(ctx);
        if (retry && count.stream().anyMatch(r -> !instaAt.containsKey(r) && lateTrips.contains(r))) {
            System.out.println("[" + name + "] a counted room was lost behind a path search over " + DRAW_MS + " ms: once more");
            return badRooms(ctx, name, false);
        }
        for (String r : count) {
            // The mod decided each counted room: its first pick is the one that says insta clear first, not a normal pick before it.
            int first = firstPick(lastPicks, r);
            if (badFirst.getOrDefault(r, -1) != first) {
                badNotes.add("!" + r + " first picked at " + first + ", insta first said at " + badFirst.get(r));
            }
            List<String> before = lastPicks.subList(Math.min(goesFirst.get(r), first), first).stream().map(p -> p[1])
                    .filter(x -> !count.contains(x)).toList();
            if (!before.isEmpty()) {
                badNotes.add("!" + before + " picked before " + r + ", which was to go first");
            }
            badTot[3] += first;
            badTot[4] += firstPick(offPicks, r);
        }
        if (offSaid > 0) {
            badNotes.add("!OFF said insta clear first " + offSaid + " time(s)");
        }
        badTot[0] += count.size();
        badTot[1] += (int) count.stream().filter(instaAt::containsKey).count();
        badTot[2] += (int) count.stream().filter(offAt::containsKey).count();
        badNotes.add("floor " + armList + ": counted " + count + ", insta cleared ON " + new TreeMap<>(instaAt) + " OFF " + offAt);
        return true;
    }

    private static String badSeq(List<String[]> picks) {
        return String.join(">", picks.stream().map(p -> p[0].charAt(0) + ":" + p[1]).toList());
    }

    /** The place of {@code room}'s first pick, or the number of picks when it had none. */
    private static int firstPick(List<String[]> picks, String room) {
        int i = 0;
        while (i < picks.size() && !picks.get(i)[1].equals(room)) {
            i++;
        }
        return i;
    }

    /** BADROOMS over its floors: rooms counted, insta cleared ON, OFF, picks made before them ON, OFF. */
    private int[] badTot = new int[5];
    private final List<String> badNotes = new ArrayList<>();

    /** Ticks from each CLEAR pick to the sim's "room cleared" line for rooms that were not insta cleared. */
    private List<Integer> killClearTicks(List<String[]> picks) {
        List<Integer> out = new ArrayList<>();
        for (String[] p : picks) {
            Integer done = clearedAt.get(p[1]);
            if (p[0].equals("CLEAR") && done != null && !instaAt.containsKey(p[1]) && done > Integer.parseInt(p[2])) {
                out.add(done - Integer.parseInt(p[2]));
            }
        }
        return out;
    }

    private static boolean allArm(String name) {
        return name.equals(COST_ALL) || name.equals(COST_BIG) || name.equals(BADROOMS);
    }

    /** Armed room -> its map tiles: the sim credits a room's insta clear by its tiles (Autopilot.clearEstimate). */
    private final Map<String, Integer> armTiles = new HashMap<>();
    private static final Pattern SWAP = Pattern.compile("insta clear (.+?) first: the way to (.+?) would show it");

    /**
     * 1127-sim-instapick-big (instaclear-pick-1127, killer560 2026-11-27: "it isnt choosing good rooms yet to insta
     * clear"): an "insta clear X first: the way to Y would show it" swap never gives up a bigger armed room Y (more tiles,
     * the sim's clear cost) for a smaller X; the origin jar traded Hallway (4 tiles) for Multicolored (1), whose trip hops
     * through Hallway. Given up (instapick-fix-1127) is what happened to Y, not the swap's order: Y still unshown at the
     * swap and then never insta cleared, or "insta cleared" BEFORE X, which is X's trip hopping through it (the sim clears a
     * room on any first teleport in; on Hypixel a room he only hops through is shown and later killed, his 11-27 Slime).
     * Three Floors (1) before Hallway (4) is a good swap: its trip does not touch Hallway, which is insta cleared next.
     * The feature must act: a swap was made and at least four armed rooms really insta cleared (the sim's own line).
     */
    private void instaBig(String name, String seq) {
        Set<String> bad = new TreeSet<>();
        Set<String> swaps = new TreeSet<>();
        Set<String> shown = new HashSet<>();
        for (String l : instaLines) {
            for (String r : armTiles.keySet()) {
                if (l.contains("Sim insta room: " + r + " shown on the map")) {
                    shown.add(r);
                }
            }
            Matcher m = SWAP.matcher(l);
            if (m.find() && armTiles.containsKey(m.group(1)) && armTiles.containsKey(m.group(2))) {
                String x = m.group(1);
                String y = m.group(2);
                String s = x + "(" + armTiles.get(x) + ") before " + y + "(" + armTiles.get(y) + ")";
                swaps.add(s);
                int ix = instaSeq.indexOf(x);
                int iy = instaSeq.indexOf(y);
                if (armTiles.get(y) > armTiles.get(x) && !shown.contains(y) && (iy < 0 || ix >= 0 && iy < ix)) {
                    bad.add(s + (iy < 0 ? " (never insta cleared)" : " (hopped through)"));
                }
            }
        }
        long done = instaAt.keySet().stream().filter(armTiles::containsKey).count();
        System.out.println("[" + name + "] tiles " + armTiles + "; swaps " + swaps + "; insta cleared " + instaSeq
                + "; picks " + seq);
        row(name, bad.isEmpty() && !swaps.isEmpty() && done >= 4, "swaps " + swaps + ", bigger room given up " + bad
                + ", armed insta cleared " + done + " " + instaSeq + ", " + lastTick + " ticks");
    }

    /** Client thread: arms the rooms a 1126-sim-instacost case is about (see the class doc). @return null, else why not. */
    private String armCost(String name) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        List<?> rush = (List<?>) ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "bloodRushRooms",
                new Class<?>[]{layout.getClass()}, new Object[]{layout});
        List<SimAutopilotTests.Status> rooms = SimAutopilotTests.readStatus(net.minecraft.client.Minecraft.getInstance());
        Set<Integer> near = new HashSet<>();
        armTiles.clear();
        if (!allArm(name)) {
            List<Integer> from = new ArrayList<>();
            if (name.equals(COST_BLOOD)) {
                for (Object r : rush == null ? List.of() : rush) {
                    from.add((Integer) r);
                }
            } else {
                String goal = quizCase(name) ? "Quiz" : "Ice Fill";
                int target = rooms.stream().filter(r -> goal.equals(r.name())).mapToInt(SimAutopilotTests.Status::id)
                        .findFirst().orElse(-1);
                if (target < 0) {
                    return "no " + goal + " on this floor";
                }
                List<?> path = (List<?>) ModUnderTest.staticCall(PATHFINDER, "findPath",
                        new Class<?>[]{layout.getClass(), int.class, int.class, boolean.class}, new Object[]{layout, here, target, true});
                for (Object st : path == null ? List.of() : path) {
                    from.add((Integer) ModUnderTest.call(st, "room", new Class<?>[]{}, new Object[]{}));
                }
                from.add(target);
            }
            for (int r : from) {
                near.add(r);
                for (Object n : (List<?>) ModUnderTest.staticCall(PATHFINDER, "neighbours",
                        new Class<?>[]{layout.getClass(), int.class, boolean.class}, new Object[]{layout, r, true})) {
                    near.add(((int[]) n)[0]);
                }
            }
        }
        if (name.equals(BADROOMS)) {
            // The 12-room cap would cut the bad rooms off: arm them first.
            rooms = new ArrayList<>(rooms);
            rooms.sort(java.util.Comparator.comparing(r -> !(r.name() != null && (Boolean) ModUnderTest.staticCall(
                    "com.killer560.hub.autosecret.BadRooms", "is", new Class<?>[]{String.class, int.class, String.class},
                    new Object[]{r.name(), ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class},
                            new Object[]{r.id()})).length, "NORMAL"}))));
        }
        for (SimAutopilotTests.Status r : rooms) {
            if (armList.size() >= 12) {
                break;
            }
            boolean onRush = rush != null && rush.contains(r.id());
            if (r.id() == here || onRush || r.name() == null || r.name().equals("Unknown") || SimAutopilotTests.strands(r.name())
                    || !java.util.Set.of("NORMAL", "RARE", "CHAMPION").contains(String.valueOf(r.type()).toUpperCase(Locale.ROOT))
                    || ModUnderTest.staticCall(KEY_ROOMS, "guardOf", new Class<?>[]{layout.getClass(), int.class},
                    new Object[]{layout, r.id()}) != null || !allArm(name) && !near.contains(r.id())) {
                continue;
            }
            if (!armList.contains(r.name())) {
                armList.add(r.name());
                armTiles.put(r.name(), ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class},
                        new Object[]{r.id()})).length);
            }
        }
        if (armList.isEmpty()) {
            return "no mob room to arm for " + name;
        }
        if (name.equals(BADROOMS)) {
            // The sim has no calibrated map, so the map state reads "none": the bad rooms read undiscovered, as the live map shows an unseen room.
            ModUnderTest.staticCall(INSTA_TRACKER, "testClearForcedStates");
            for (String n : armList) {
                if ((Boolean) ModUnderTest.staticCall("com.killer560.hub.autosecret.BadRooms", "is",
                        new Class<?>[]{String.class, int.class, String.class}, new Object[]{n, armTiles.getOrDefault(n, 3), "NORMAL"})) {
                    ModUnderTest.staticCall(INSTA_TRACKER, "testForceMapState", new Class<?>[]{String.class, Integer.class}, new Object[]{n, 5});
                }
            }
        }
        for (String n : armList) {
            if (!(Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimKeyRoom", "armInstaForTest",
                    new Class<?>[]{net.minecraft.client.Minecraft.class, String.class},
                    new Object[]{net.minecraft.client.Minecraft.getInstance(), n})) {
                return "the sim would not arm " + n;
            }
        }
        return null;
    }

    private List<String> instaDone(List<String> lines) {
        return armList.stream().filter(r -> lines.stream().anyMatch(l -> l.contains("Sim insta room: " + r + " insta cleared")))
                .toList();
    }

    /** Client thread: arm the same rooms as the first run (or, the first time, up to 5 mob rooms with no key, off the blood
     *  rush path, not the room the player stands in, the biggest first, plus one such room ON the rush path) as insta
     *  rooms; also fills {@link #rushFor}. @return null when armed, else why not. */
    private String armInsta() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        List<?> rush = (List<?>) ModUnderTest.staticCall("com.killer560.hub.autoclear.AutoClearFeature", "bloodRushRooms",
                new Class<?>[]{layout.getClass()}, new Object[]{layout});
        List<SimAutopilotTests.Status> rooms = SimAutopilotTests.readStatus(net.minecraft.client.Minecraft.getInstance());
        List<String> rushNames = new ArrayList<>();
        List<SimAutopilotTests.Status> pool = new ArrayList<>();
        String rushPick = null;
        for (SimAutopilotTests.Status r : rooms) {
            boolean onRush = rush != null && rush.contains(r.id());
            if (onRush) {
                rushNames.add(r.name());
            }
            if (r.id() == here || r.name() == null || r.name().equals("Unknown") || SimAutopilotTests.strands(r.name())
                    || java.util.Set.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE", "FAIRY").contains(String.valueOf(r.type()).toUpperCase(Locale.ROOT))
                    || ModUnderTest.staticCall(KEY_ROOMS, "guardOf", new Class<?>[]{layout.getClass(), int.class},
                    new Object[]{layout, r.id()}) != null) {
                continue;
            }
            if (onRush) {
                rushPick = rushPick == null ? r.name() : rushPick;
            } else {
                pool.add(r);
            }
        }
        rushFor = rushNames;
        if (armList.isEmpty()) {
            pool.sort((a, b) -> ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{b.id()})).length
                    - ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{a.id()})).length);
            for (SimAutopilotTests.Status r : pool.subList(0, Math.min(5, pool.size()))) {
                armList.add(r.name());
                armTiles.put(r.name(), ((int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class},
                        new Object[]{r.id()})).length);
            }
            armRush = rushPick;
        }
        if (armList.size() < 4) {
            return "only " + armList.size() + " mob room(s) off the blood rush path without a key to arm, 4 needed";
        }
        List<String> all = new ArrayList<>(armList);
        if (armRush != null) {
            all.add(armRush);
        }
        for (String n : all) {
            if (!(Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimKeyRoom", "armInstaForTest",
                    new Class<?>[]{net.minecraft.client.Minecraft.class, String.class},
                    new Object[]{net.minecraft.client.Minecraft.getInstance(), n})) {
                return "the sim would not arm " + n;
            }
        }
        return null;
    }

    private void insta(ClientGameTestContext ctx) {
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        if (ctx.computeOnClient(mc -> mc.level == null)) {
            row(INSTA, false, "the floor did not load: " + problems);
            return;
        }
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        String[] seeded = ctx.computeOnClient(mc -> seedWarpTile());
        if (seeded == null) {
            row(INSTA, false, "no target room with a non-door neighbor on this floor (the case could not act)");
            return;
        }
        System.out.println("[" + INSTA + "] seeded " + seeded[0] + " key " + seeded[1] + " from " + seeded[2]);
        boolean[] was = new boolean[2];
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            was[0] = ModUnderTest.getBoolean(as, "isInstaClear");
            // Plain Auto Secret refuses to start with Auto Routes off ("Turn Auto Routes on first", since 2026-10-06); the
            // case never turned it on and passed only while an earlier case left it on.
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            was[1] = ModUnderTest.getBoolean(ar, "isEnabled");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(as, "setInstaClear", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
        });
        long mark = LogTap.mark();
        String took = null;
        String miss = null;
        boolean[] started0 = new boolean[1];
        try {
            Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "start"));
            started0[0] = Boolean.TRUE.equals(started);
            for (int t = 0; t < 400 && took == null && Boolean.TRUE.equals(started); t++) {
                ctx.waitTicks(1);
                for (String l : LogTap.since(mark)) {
                    if (l.contains("[AutoSecret] insta clear " + seeded[0] + ": entry " + seeded[1])) {
                        took = l;
                    } else if (l.contains("[AutoSecret] insta clear " + seeded[0] + ":")) {
                        miss = l;
                    }
                }
            }
        } finally {
            stop(ctx);
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setInstaClear", was[0]);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", was[1]);
                ModUnderTest.staticCall(INSTA_TRACKER, "testUseFile", new Class<?>[]{String.class}, new Object[]{null});
            });
        }
        // Acted: the run chose the seeded entry, warping in from the neighbor across the wall.
        row(INSTA, took != null, took != null ? "took " + seeded[0] + " from " + seeded[2]
                : (started0[0] ? "" : "Auto Secret refused to start; ") + "never took the entry" + (miss != null ? "; said: " + miss.substring(miss.indexOf("[AutoSecret]")) : ""));
    }

    /** Client thread: a reachable target room with a reachable neighbor (tiles side by side) that the door map does not
     *  join within two rooms, seeded as a known insta entry from that neighbor. @return {room, key, from} or null. */
    private static String[] seedWarpTile() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        List<SimAutopilotTests.Status> rooms = SimAutopilotTests.readStatus(net.minecraft.client.Minecraft.getInstance());
        for (SimAutopilotTests.Status r : rooms) {
            if (r.id() == here || r.name() == null || r.name().equals("Unknown") || SimAutopilotTests.strands(r.name())
                    || java.util.Set.of("PUZZLE", "TRAP", "BLOOD", "ENTRANCE", "FAIRY").contains(String.valueOf(r.type()).toUpperCase(Locale.ROOT))
                    || path(layout, here, r.id()) < 0
                    || ModUnderTest.staticCall(KEY_ROOMS, "guardOf", new Class<?>[]{layout.getClass(), int.class},
                    new Object[]{layout, r.id()}) != null) {
                continue;
            }
            int[] rt = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{r.id()});
            for (SimAutopilotTests.Status f : rooms) {
                if (f.id() == r.id() || f.name() == null || f.name().equals("Unknown") || path(layout, here, f.id()) < 0) {
                    continue;
                }
                int steps = path(layout, f.id(), r.id());
                if (steps >= 1 && steps <= 2) {
                    continue;
                }
                int[] ft = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{f.id()});
                boolean side = false;
                for (int a : ft) {
                    for (int b : rt) {
                        int dx = a % 11 - b % 11;
                        int dz = a / 11 - b / 11;
                        side |= dx * dx + dz * dz <= 4 && dx * dx + dz * dz > 0;
                    }
                }
                if (!side) {
                    continue;
                }
                net.minecraft.core.BlockPos centre = (net.minecraft.core.BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                        new Class<?>[]{int.class}, new Object[]{r.mainTile()});
                net.minecraft.core.BlockPos land = (net.minecraft.core.BlockPos) ModUnderTest.staticCall(TELEPORT_UTILS, "etherwarpableInTile",
                        new Class<?>[]{net.minecraft.core.BlockPos.class, net.minecraft.world.phys.Vec3.class},
                        new Object[]{centre, net.minecraft.world.phys.Vec3.atCenterOf(centre)});
                if (land == null) {
                    continue;
                }
                String key = (String) ModUnderTest.staticCall(INSTA_TRACKER, "entryKeyFor",
                        new Class<?>[]{String.class, net.minecraft.core.BlockPos.class, String.class},
                        new Object[]{r.name(), land, f.name()});
                if (key == null || key.contains("from=?")) {
                    continue;
                }
                try {
                    Path scratch = Files.createTempFile("acplan-insta", ".json");
                    Files.deleteIfExists(scratch);
                    ModUnderTest.staticCall(INSTA_TRACKER, "testUseFile", new Class<?>[]{String.class},
                            new Object[]{scratch.toString()});
                } catch (java.io.IOException e) {
                    throw new RuntimeException(e);
                }
                ModUnderTest.staticCall(INSTA_TRACKER, "testClearAll");
                for (int i = 0; i < 2; i++) {
                    ModUnderTest.staticCall(INSTA_TRACKER, "testAdd", new Class<?>[]{String.class, String.class, String.class,
                            long.class}, new Object[]{r.name(), key, "INSTA", 500L});
                }
                boolean known = (Boolean) ModUnderTest.staticCall(INSTA_TRACKER, "knownToInstaClear",
                        new Class<?>[]{String.class, String.class}, new Object[]{r.name(), key});
                return known ? new String[]{r.name(), key, f.name() + " (door steps " + steps + ")"} : null;
            }
        }
        return null;
    }

    /** Door-map room steps from a to b (locked doors count as open), or -1 with no path. */
    private static int path(Object layout, int a, int b) {
        List<?> p = (List<?>) ModUnderTest.staticCall(PATHFINDER, "findPath",
                new Class<?>[]{layout.getClass(), int.class, int.class, boolean.class}, new Object[]{layout, a, b, true});
        return p == null ? -1 : p.size() - 1;
    }

    /** Client thread: whether the Score Calculator counts Paul's ten bonus points ({@code AUTO}: whoever the real mayor is). */
    private static void paulMode(String mode) {
        Object v = ModUnderTest.enumValue(SCORE_CONFIG + "$PaulMode", mode);
        ModUnderTest.call(ModUnderTest.config(SCORE_CONFIG), "setPaulMode", new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static void setEnum(Object cfg, String setter, String type, String value) {
        Object v = ModUnderTest.enumValue(AS_CONFIG + "$" + type, value);
        ModUnderTest.call(cfg, setter, new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static void write(Path p, String text) {
        try {
            if (text == null) {
                Files.deleteIfExists(p);
            } else {
                Files.writeString(p, text, StandardCharsets.UTF_8);
            }
        } catch (Exception ignored) {
            // the sandbox is emptied next start anyway
        }
    }

    /** Client thread: whether Auto Clear holds tombs back for the run's last phase. */
    private static boolean tombsHeld() {
        try {
            java.lang.reflect.Field f = Class.forName("com.killer560.hub.autoclear.AutoClearFeature").getDeclaredField("princeLast");
            f.setAccessible(true);
            return f.getBoolean(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** Client thread: the sim's map hold (instaquiz-1129). @return false on a jar without it. */
    private static boolean holdMap(boolean on) {
        try {
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimKeyRoom", "holdMapForTest", new Class<?>[]{boolean.class},
                    new Object[]{on});
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Client thread: the sim's tab count set to {@code n}, whatever the run's own tombs added. */
    private static void holdCrypts(int n) {
        try {
            java.lang.reflect.Field blown = Class.forName(SIM_SCORE).getDeclaredField("cryptsBlown");
            blown.setAccessible(true);
            blown.setInt(null, n);
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Client thread: exactly three crypt kills heard and waiting for the tab. */
    private static void threeHeardKills() {
        try {
            java.lang.reflect.Field planned = Class.forName("com.killer560.hub.scorecalc.EarlyCounts").getDeclaredField("PLANNED");
            planned.setAccessible(true);
            Object count = planned.get(null);
            java.lang.reflect.Method clear = count.getClass().getDeclaredMethod("clear");
            clear.setAccessible(true);
            clear.invoke(count);
        } catch (NoSuchFieldException e) {
            // a jar that keeps no such count for the plan: the kill below is all it gets
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
        for (int i = 0; i < 3; i++) {
            ModUnderTest.staticCall("com.killer560.hub.scorecalc.EarlyCounts", "cryptDied");
        }
    }

    private int score300Forced;

    /** Client thread: the Score Calculator's result with its total raised to 305 (a record copy). @return true if set. */
    private static boolean force300() {
        return forceScore("lastResult", "total", 305);
    }

    /** Client thread: one number of a record the Score Calculator holds, replaced in a copy. @return true if set. */
    static boolean forceScore(String field, String part, int value) {
        try {
            java.lang.reflect.Field last = Class.forName("com.killer560.hub.scorecalc.ScoreCalculatorFeature").getDeclaredField(field);
            last.setAccessible(true);
            Object r = last.get(null);
            if (r == null) {
                return false;
            }
            java.lang.reflect.RecordComponent[] comps = r.getClass().getRecordComponents();
            Object[] vals = new Object[comps.length];
            Class<?>[] types = new Class<?>[comps.length];
            boolean found = false;
            for (int i = 0; i < comps.length; i++) {
                types[i] = comps[i].getType();
                comps[i].getAccessor().setAccessible(true);
                vals[i] = comps[i].getAccessor().invoke(r);
                if (comps[i].getName().equals(part)) {
                    found = true;
                    if ((Integer) vals[i] == value || field.equals("lastResult") && (Integer) vals[i] >= 300) {
                        return true;
                    }
                    vals[i] = value;
                }
            }
            if (!found) {
                throw new IllegalStateException(r.getClass() + " has no " + part);
            }
            java.lang.reflect.Constructor<?> c = r.getClass().getDeclaredConstructor(types);
            c.setAccessible(true);
            last.set(null, c.newInstance(vals));
            return true;
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Tells the chest rule of a chest in the floor's last uncleared mob room (not the blood rush's); its name or null. */
    private static String noteTestChest(ClientGameTestContext ctx) {
        String found = null;
        net.minecraft.world.phys.Vec3 at = null;
        net.minecraft.world.phys.Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        double far = -1;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            double d = Math.hypot(r.x() - me.x, r.z() - me.z);
            if (r.mob() && !r.cleared() && !r.rush() && d > far && starredInView(ctx, r.x(), r.z()) == 0) {
                far = d;
                found = r.name();
                at = new net.minecraft.world.phys.Vec3(r.x(), 70, r.z());
            }
        }
        if (found == null) {
            return null;
        }
        net.minecraft.world.phys.Vec3 pos = at;
        ctx.runOnClient(mc -> ModUnderTest.staticCall(CHEST_RULE, "noteChest",
                new Class<?>[]{net.minecraft.world.phys.Vec3.class, String.class}, new Object[]{pos, "test chest"}));
        return found;
    }

    /** Starred mobs the chest rule would see in the room at {@code x, z} (with one in view it never counts it cleared). */
    private static int starredInView(ClientGameTestContext ctx, double x, double z) {
        return ctx.computeOnClient(mc -> {
            try {
                Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
                int room = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                        new Object[]{x, z});
                java.lang.reflect.Method m = Class.forName(CHEST_RULE).getDeclaredMethod("starredIn", layout.getClass(), int.class);
                m.setAccessible(true);
                return (Integer) m.invoke(null, layout, room);
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
        });
    }

    /** Keeps every chest-rule room at "3.5 s after its chest": counted as cleared, the 30 s come-back never due. */
    private static void holdChestClock() {
        try {
            java.lang.reflect.Field rooms = Class.forName(CHEST_RULE).getDeclaredField("rooms");
            rooms.setAccessible(true);
            long now = (Long) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "clientTick");
            for (Object e : ((java.util.Map<?, ?>) rooms.get(null)).values()) {
                java.lang.reflect.Field tick = e.getClass().getDeclaredField("tick");
                tick.setAccessible(true);
                tick.setLong(e, now - 70);
            }
        } catch (ReflectiveOperationException e) {
            throw new RuntimeException(e);
        }
    }

    /** Client thread: every room counted cleared, all secrets but {@code left} found, Paul, and five crypts or none. */
    private static void push300(boolean crypts, int left) {
        int rooms = (Integer) ModUnderTest.staticCall(SIM_SCORE, "roomsTotal");
        int secrets = (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal");
        for (int i = (Integer) ModUnderTest.staticCall(SIM_SCORE, "roomsCleared"); i < rooms; i++) {
            ModUnderTest.staticCall(SIM_SCORE, "roomCleared");
        }
        ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class}, new Object[]{"test-300",
                Math.max(0, secrets - left - (Integer) ModUnderTest.staticCall(SIM_SCORE, "secretsFound"))});
        for (int i = 0; crypts && i < 5; i++) {
            ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
        }
        ModUnderTest.staticCall(SIM_SCORE, "setPaulEzpz", new Class<?>[]{boolean.class}, new Object[]{true});
    }

    /** What was picked in other rooms after {@code preBlood}'s secrets; null when those were never picked. */
    private static List<String> afterSaved(List<String[]> picks, String preBlood) {
        List<String> out = null;
        for (String[] p : picks) {
            if (out == null) {
                out = p[0].equals("SECRET") && p[1].equals(preBlood) ? new ArrayList<>() : null;
            } else if (!p[1].equals(preBlood)) {
                out.add(p[0] + " " + p[1]);
            }
        }
        return out;
    }

    private void row(String name, boolean pass, String detail) {
        if (far) {
            name = FAR;
            pass &= farUnloaded >= 3;
            detail = farFacts + "; " + detail;
        }
        if (!Scenario.named(name)) {
            return;
        }
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
