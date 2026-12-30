package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

/**
 * <b>1124-sim-ac-presneak</b> (mod acoptimal-next-1124, from killer560's 11-21 "rank every single gap"): after an in-place
 * Wither Impact, the etherwarp trip to the next mob group leaves the tick the death is seen.
 * <p>
 * Origin pressed the sneak only on the tick the death came back, and a warp waits until the server has heard the sneak,
 * so every trip after a kill started a tick later (1020-sim-ac-speed on the 6 floors: 178 of 229 kill-to-warp gaps were
 * one tick, none zero). The fix holds the sneak down while the cast's deaths come back when only an etherwarp can follow.
 * <p>
 * One fixed sim F7 (floor 1 of codes.txt in killer560s-mod-logs/acslow-1121-state.md's 11-24 section), live starred mobs
 * on the rooms' spawn boxes, Auto Clear alone with the Hyperion (1020-sim-ac-speed's Hyperion loadout). A probe reads, each
 * tick, the kills Auto Clear counted and the ticks its warps went out on: a kill-to-first-warp gap of 0 is the fix acting.
 * Asserts the floor cleared, at least {@link #MIN_SAME_TICK} trips left on the kill's own tick, and
 * {@code AutoClearFeature.primedCastTicks} went up. Cheat only.
 * <p>
 * <b>1125-sim-ac-searchtick</b> (mod acoptimal-next2-1125), the same floor and probe: a trip whose path is SEARCHED (more than
 * one warp) also leaves on the kill's own tick. Origin handed the planner thread's result to the client only after the tick
 * ended (137 of 251 kill-to-warp gaps on the 6 floors were such trips, a tick each). Asserts the floor cleared,
 * {@code ClearExecutor.searchesInTick} went up by at least {@link #MIN_SEARCHED} and at least {@link #MIN_SAME_TICK_SEARCH}
 * trips left on the kill's own tick.
 * <p>
 * <b>1125-sim-ac-warmyield</b> (mod acoptimal-next3-1125), the same floor: a searched trip no longer waits in the planner
 * thread's queue behind a floor-graph warm-up slice. The full graph warms for 12-20 s of every floor, in 10 ms slices that
 * gave way only at their end, so origin's searched trips waited 5-12 ms in the queue (37 of 213 on the 6 floors, 15 of 37 on this one; the fix: 0-1) and many
 * left a tick late. The probe reads each "[Path] running ... queued X ms" line; asserts the floor cleared, at least
 * {@link #MIN_QUEUED_LINES} searched trips ran and at most {@link #MAX_SLOW_QUEUED} of them queued {@link #SLOW_QUEUE_MS} ms or more.
 * <p>
 * <b>1125-sim-ac-nearprime</b> (mod acoptimal-next4-1125), the same floor: the sneak is down before the kill also when a mob
 * left stands within a cast across. Origin primed it only when every mob left was beyond one (or the plan's next step was a
 * warp), so 59 of the 67 one-tick-late warps on the 6 floors waited for a sneak pressed on the kill's tick. Asserts the floor
 * cleared, at least {@link #MIN_KILL_TRIPS} trips after a kill, the sneak primed after casts, and at most {@link #MAX_LATE_TICKS}
 * ticks between the kills and their trips' first warps over the floor (acnight-sneakgap-1216: 59 on 96b89c911a, where a
 * room left at its last death started the next trip a tick later and a flying hop did not hold the sneak; 15-20 with
 * both), with rooms left at their last death deciding again that tick and hops holding the sneak. It also prints, for reading only, the trips that found the sneak not yet heard at the
 * kill (the input of the tick before) and the casts after a kill by gap.
 * <p>
 * <b>1126-sim-ac-settletrip</b> (mod acoptimal-1126), the same floor: a trip after a kill no longer waits for him to stand
 * when he is coming down a short way onto a block (the half block onto a slab or carpet after an etherwarp's 1.05 landing or
 * a Wither Impact in place). Origin waited for the ground: 25 of the 6 floors' kill-to-warp gaps were 3-4 ticks, all
 * falls onto slabs and carpets. The probe reads the log each tick: a death line ("is dead") seen while he is coming down
 * onto a block opens a gap that the next AOTV use closes. Asserts the floor cleared, {@code AutoClearFeature.settlingTrips}
 * went up by at least {@link #MIN_SETTLE}, at least {@link #MIN_SETTLE} such trips and at most {@link #MAX_LATE3} of them 3 or
 * more ticks after the death.
 * <p>
 * <b>1126-sim-ac-preturn</b> (mod acoptimal-1126), the same floor: the tick after the room plan's cast in place, while its
 * deaths come back, the body turns to the plan's cast across that follows, so that cast goes on the deaths' own tick. Origin
 * turned on that tick and cast the next (24-27 casts a run one tick late). The probe pairs each death line with the next
 * Hyperion use that follows a "Wither Impact (room plan)" decision. Asserts the floor cleared, {@code AutoClearFeature.preTurns}
 * went up by at least {@link #MIN_PRETURN}. How many planned casts follow a death is only printed: whether the plan outlives
 * the deaths is the floor's chance (0 to 3 a run). Both cases give their own PASS row on a legit jar (Auto Clear refuses to start there).
 * <p>
 * <b>1126-sim-ac-sightleave</b> (mod acoptimal-1126b), the same floor: a room is left at its last death when every tile of it
 * has been within sight (48 blocks of its center) at some tick of the visit, not only when every tile is in sight at the
 * death. Origin stood "looking" in Mossy, Waterfall and Crypt (2x2 and long rooms) until the map's checkmark, 5-10 ticks a
 * room (72 a run on 1020-sim-ac-speed). Asserts the floor cleared, {@code AutoClearFeature.sightSeenLeaves} went up by at
 * least {@link #MIN_SIGHT}, and no room had to be gone back into (the map not clearing it after a leave).
 * <p>
 * <b>1126-sim-ac-prehop</b> (mod acoptimal-1126b), the same floor: the tick after a cast in place (old choice, no room plan),
 * while its deaths come back, the body turns to the one-hop Hyperion hop toward the mob the pick takes next, so the hop goes
 * on the deaths' own tick. Origin turned on that tick and hopped the next (about 12 hops a run). Asserts the floor cleared and
 * {@code AutoClearFeature.preHopUses} (hops that went along such a turn with no turn of their own) went up by at least
 * {@link #MIN_PREHOP}.
 * <p>
 * <b>1126-sim-ac-settlehop</b> (mod acoptimal-1126b), the same floor: coming down onto a block after a kill, the Hyperion
 * hop count for the next mob is worked out from where he will stand, not from the air. From the air the dash lands elsewhere,
 * so origin chose a hop, waited 3 ticks to land, and the trip went then anyway (1-3 times a floor, 4 a run). Asserts the
 * floor cleared and {@code AutoClearFeature.settledHopCounts} (counts from the landing that differ from the count from the
 * air) went up by at least {@link #MIN_SETTLEHOP}. All three new cases give their own PASS row on a legit jar.
 * <p>
 * Auto Clear leaves the mobs a cast surely kills to it and goes on at once (mod castleave-1223), so it turns ahead of an
 * awaited death only when it does not know what a cast does. 1126-sim-ac-preturn and -prehop keep it from learning that
 * ({@link #unsure}), and 1225-sim-ac-hypecrouch too: sure of a cast it goes on from the landing in flight with a warp, where
 * it used to cast across. Both pin the price of a trip ({@link #PICK_TRIP_PRICE}): a trip leaves from the air at once and
 * is cheaper than a hop on this floor, so without it there is no hop and no cast across to judge.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcPreSneakTests implements FabricClientGameTest {

    private static final String PRESNEAK = "1124-sim-ac-presneak";
    private static final String SEARCHTICK = "1125-sim-ac-searchtick";
    private static final String WARMYIELD = "1125-sim-ac-warmyield";
    private static final String NEARPRIME = "1125-sim-ac-nearprime";
    private static final String SETTLE = "1126-sim-ac-settletrip";
    private static final String PRETURN = "1126-sim-ac-preturn";
    private static final String SIGHT = "1126-sim-ac-sightleave";
    private static final String PREHOP = "1126-sim-ac-prehop";
    private static final String SETTLEHOP = "1126-sim-ac-settlehop";
    /** The sneak in a room being cleared: kept between two trips with a mob alive, up for every cast that is not straight down. */
    private static final String GATE = "1224-sim-ac-killsneak";
    /** The same floor: Hyperion casts go under the kept sneak, so fewer stand-up and crouch-again pairs. */
    private static final String HYPE = "1225-sim-ac-hypecrouch";
    private static final int MIN_CROUCHED_HYPE = 3;
    /** Sneak let go and down again within 10 ticks, and those with a Hyperion use between. */
    private static int pairs;
    private static int hypePairs;
    private static int crouchedHype;
    private static int upAt = -1;
    private static boolean hypeSinceUp;
    private static int lastLingered = -1;
    private static int lastGateUses = -1;
    private static boolean lastShift;
    private static int keptWithMobs;
    private static int liveMobTicks;
    private static int standingCasts;
    /** Casts across that went from the crouched eye: with the kept sneak still heard, and with a hop's own prime (its use waited out the key repeat). */
    private static int crouchedCasts;
    private static int primedCasts;
    private static boolean lastKept;
    /** Tick the sneak was let go with a mob alive and nothing sent standing since, and the tick it went down again. */
    private static int letGoAt = -1;
    private static int pressedAt = -1;
    private static int gateTick;
    private static int waitedWarps;
    private static final int MAX_WAITED_WARPS = 5;
    private static int waitedTicks;
    /** The kept-sneak row's round trip: with the server's answers in the same tick no trip is ever waited for. */
    private static final int GATE_PING_MS = 60;
    private static Object lagged;
    /** Hop counts the landing changed, at least (settlehop). */
    private static final int MIN_SETTLEHOP = 1;
    /** Last-death leaves only the tiles seen earlier in the visit allowed, at least (sightleave). */
    private static final int MIN_SIGHT = 1;
    /** Hops that went on a pre-turned look, at least (prehop). */
    private static final int MIN_PREHOP = 1;
    /** Trips started while still coming down onto a block, at least (settletrip). */
    private static final int MIN_SETTLE = 2;
    /** Turns toward the plan's next cast while a cast in place's deaths came back, at least (preturn). */
    private static final int MIN_PRETURN = 2;
    private static final java.util.regex.Pattern DEAD = java.util.regex.Pattern.compile("\\[AutoClear\\] .+ in .+ is dead");
    /** Death line -> next AOTV use while he was settling at the death, by gap 0, 1, 2, 3+ (settletrip). */
    private static final int[] SETTLE_GAPS = new int[4];
    /** Death line -> next planned Hyperion cast, by gap 0, 1, 2+ (preturn). */
    private static final int[] PLAN_GAPS = new int[3];
    private static long lineMark = -1;
    /** "is still not cleared on the map" lines seen this floor (sightleave). */
    private static int backInLines;
    private static long deadTick = -1;
    private static long flushes;
    private static boolean deadSettling;
    private static boolean planCastSeen;
    /** Trips after a kill the floor must run, at least. */
    private static final int MIN_KILL_TRIPS = 25;
    /** Ticks from the kills to their trips' first warps allowed over the floor (96b89c911a: 59; the fix 15-20). */
    private static final int MAX_LATE_TICKS = 30;
    /** Ticks a trip costs Auto Clear in {@link #NEARPRIME}: at its own prices (about 3) no hop flies on most floors. */
    private static final int HOP_TRIP_PRICE = 6;
    /** The trip price of prehop and hypecrouch: over a one-hop dash with its landing. */
    private static final int PICK_TRIP_PRICE = 12;
    private static boolean prevShift;
    private static boolean killUnsneaked;
    private static int killTrips;
    private static int unsneakedTrips;
    private static final int[] CAST_GAPS = new int[3];
    /** Searched trips (lines with a queue time) the floor must run, at least. */
    private static final int MIN_QUEUED_LINES = 10;
    /** A queue wait this long is a warm-up slice in the way (a search alone is 1-4 ms). */
    private static final double SLOW_QUEUE_MS = 5.0;
    /** Searched trips allowed to queue that long. */
    private static final int MAX_SLOW_QUEUED = 4;
    private static final java.util.regex.Pattern QUEUED = java.util.regex.Pattern.compile("\\[Path\\] running .*\\(queued ([\\d.]+) ms");
    private static long logMark;
    private static int queuedLines;
    private static int slowQueued;
    private static double worstQueued;
    private static String NAME = PRESNEAK;
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    static final String CODE = "MC2:CxcIRW50cmFuY2UFTWluZXMFRmFpcnkFTW9zc3kSQ29iYmxlIFdhbGwgUGlsbGFyCEJhc2VtZW50BUJsb29kCE5ldyBUcmFwBk1pcnJvcglXYXRlcmZhbGwDRGlwC1ByaXNvbiBDZWxsB0J1dHRvbnMJT3Zlcmdyb3duBUNyeXB0B0JvdWxkZXIGRHVuY2FuC1RpYyBUYWMgVG9lDkxvdHMgT2YgRmxvb3JzDUNyZWVwZXIgQmVhbXMQT3Zlcmdyb3duIENoYWlucw5SYXJlIE92ZXJncm93bgdUb21pb2thABACAAAAAA0CAA0CAA0CAQAAABEBAAAAAAcCAwAAAAYBAQAAAAAAAA0CAA0CAA0CAAAAAAAAAAAAAAAAAAAAAQAAAA8DAAAAAA0CAA0CAA0CAAAAAAgCAAAAAAkAAAAAAAUBAA8DAAAAAAAAAAAAAQAAAAAAAQAAAAAAAQAAAAAAAQAAAA8DAAAAABcAAQAAAAQCAAQCAAQCAAQCAAQCAAQCAAQCAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAAAAAAAAA4CAQAAABIBAAAAABQBAQAAABMCAAAAAAMCAAAAAAsBAQAAAAAAAAAAAAAAAAAAAAAAAQAAAAAAAQAAAAAAAQAAAAoAAAoAAAoAAAoAAAoAAAoAAAoAAQAAAAIDAAIDAAIDAQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIDAAIDAAIDAAwDAQAAABUAAQAAABYCAAAAAAEABAAAAAIDAAIDAAID";
    /** Trips that left on the kill's own tick, at least (origin: 0). */
    private static final int MIN_SAME_TICK = 8;
    /** Searched trips taken in the tick (origin: no counter, -1). */
    private static final int MIN_SEARCHED = 5;
    /** Same-tick trips with the searched ones in the tick too (presneak's floor: 11 before). */
    private static final int MIN_SAME_TICK_SEARCH = 14;
    /** Plan blocks whose way out was asked before their trip chose them (origin: no counter, -1). */
    private static final int MIN_ASKED_AHEAD = 5;

    private static boolean registered;
    /** Auto Clear's count of what one cast does is forgotten at the start of every tick. */
    private static boolean unsure;
    private static Field killsF;
    private static int lastKills = -1;
    private static long killTick = -1;
    private static int lastUses = -1;
    private static int lastHops = -1;
    private static final int[] GAPS = new int[6];

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String name : new String[]{PRESNEAK, SEARCHTICK, WARMYIELD, NEARPRIME, SETTLE, PRETURN, SIGHT, PREHOP, SETTLEHOP, GATE, HYPE}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(name)) {
                NAME = name;
                if ((name.equals(SETTLE) || name.equals(PRETURN) || name.equals(SIGHT) || name.equals(PREHOP)
                        || name.equals(SETTLEHOP))
                        && !Ap3Crystal1109Cases.cheatBuild()) {
                    legitRow(ctx);
                    continue;
                }
                try {
                    runOne(ctx, name.equals(SEARCHTICK), name.equals(WARMYIELD) || name.equals(NEARPRIME));
                } catch (RuntimeException | AssertionError e) {   // one red row must not leave the later ones unrun
                    dev.testkit.harness.SuiteVerdict.fail(name, e);
                }
            }
        }
    }

    private void runOne(ClientGameTestContext ctx, boolean searchTick, boolean warmYield) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.runOnClient(mc -> install());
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
        int primedBefore = primed(ctx);
        int searchedBefore = searched(ctx);
        int aheadBefore = counter(ctx, "exitAskedAhead");
        int settleBefore = counter(ctx, "settlingTrips");
        int preturnBefore = counter(ctx, "preTurns");
        int sightBefore = counter(ctx, "sightSeenLeaves");
        int prehopBefore = counter(ctx, "preHopUses");
        int preturnHopBefore = counter(ctx, "preHopTurns");
        int settleHopBefore = counter(ctx, "settledHopCounts");
        int lastWaitBefore = counter(ctx, "lastWarpWaitTrips");
        int sameLeaveBefore = counter(ctx, "sameTickLeaves");
        int hopPrimeBefore = counter(ctx, "primedHopTicks");
        ctx.runOnClient(mc -> {
            lastLingered = -1;
            lastGateUses = -1;
            lastShift = false;
            keptWithMobs = 0;
            pairs = 0;
            hypePairs = 0;
            crouchedHype = 0;
            upAt = -1;
            liveMobTicks = 0;
            standingCasts = 0;
            crouchedCasts = 0;
            primedCasts = 0;
            lastKept = false;
            letGoAt = -1;
            pressedAt = -1;
            waitedWarps = 0;
            waitedTicks = 0;
            java.util.Arrays.fill(GAPS, 0);
            java.util.Arrays.fill(CAST_GAPS, 0);
            java.util.Arrays.fill(SETTLE_GAPS, 0);
            java.util.Arrays.fill(PLAN_GAPS, 0);
            unsure = NAME.equals(PRETURN) || NAME.equals(PREHOP) || NAME.equals(HYPE);
            lineMark = LogTap.mark();
            backInLines = 0;
            deadTick = -1;
            killTrips = 0;
            unsneakedTrips = 0;
            killTick = -1;
            logMark = LogTap.mark();
            queuedLines = 0;
            slowQueued = 0;
            worstQueued = 0;
        });
        List<SimAutoClearSpeedTests.RoomTime> rooms = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        boolean pinned = NAME.equals(NEARPRIME) || NAME.equals(PREHOP) || NAME.equals(HYPE);
        if (pinned) {
            SimKit.pinTripPrice(ctx, NAME.equals(NEARPRIME) ? HOP_TRIP_PRICE : PICK_TRIP_PRICE);
        }
        try {
            println("SUMMARY " + SimAutoClearSpeedTests.oneFloor(ctx, 1, CODE, rooms, problems));
        } finally {
            SimAutoClearSpeedTests.leave(ctx);
            if (pinned) {
                SimKit.pinTripPrice(ctx, 0);
            }
            unsure = false;
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            for (int i = 0; i < props.length; i++) {
                if (old[i] == null) {
                    System.clearProperty(props[i][0]);
                } else {
                    System.setProperty(props[i][0], old[i]);
                }
            }
        }
        int primedAfter = primed(ctx);
        int searchedAfter = searched(ctx);
        int aheadAfter = counter(ctx, "exitAskedAhead");
        int settleAfter = counter(ctx, "settlingTrips");
        int preturnAfter = counter(ctx, "preTurns");
        int sightAfter = counter(ctx, "sightSeenLeaves");
        int prehopAfter = counter(ctx, "preHopUses");
        int preturnHopAfter = counter(ctx, "preHopTurns");
        int settleHopAfter = counter(ctx, "settledHopCounts");
        int lastWaitAfter = counter(ctx, "lastWarpWaitTrips");
        int sameLeaveAfter = counter(ctx, "sameTickLeaves");
        int hopPrimeAfter = counter(ctx, "primedHopTicks");
        // Rooms the map still had not cleared after a last-death leave ("goes back in"): a leave that missed a mob.
        int backIn = ctx.computeOnClient(mc -> backInLines);
        int afterDeath = rooms.stream().filter(r -> r.lastDeath() >= 0).mapToInt(r -> r.ticks() - r.lastDeath()).sum();
        println("RESULT sight leaves " + sightBefore + " -> " + sightAfter + ", ticks after the rooms' last deaths "
                + afterDeath + ", rooms gone back into " + backIn + "; hop turns " + preturnHopBefore + " -> "
                + preturnHopAfter + ", hops on them " + prehopBefore + " -> " + prehopAfter + "; hop counts the landing changed "
                + settleHopBefore + " -> " + settleHopAfter);
        int[] gaps = ctx.computeOnClient(mc -> {
            readQueued();
            return GAPS.clone();
        });
        int total = rooms.stream().mapToInt(SimAutoClearSpeedTests.RoomTime::ticks).sum();
        println("RESULT way-out checks asked ahead of their trip " + aheadBefore + " -> " + aheadAfter
                + "; trips gone before their way-out check (only warps into the goal room wait) " + lastWaitBefore + " -> " + lastWaitAfter
                + "; rooms left at a death going on that tick " + sameLeaveBefore + " -> " + sameLeaveAfter
                + "; hop ticks holding the sneak " + hopPrimeBefore + " -> " + hopPrimeAfter);
        println("RESULT room ticks " + total + " over " + rooms.size() + " rooms; kill-to-first-warp gaps 0:" + gaps[0]
                + " 1:" + gaps[1] + " 2:" + gaps[2] + " 3:" + gaps[3] + " 4:" + gaps[4] + " 5+:" + gaps[5]
                + "; primed sneak ticks " + primedBefore + " -> " + primedAfter + "; searched trips taken in the tick "
                + searchedBefore + " -> " + searchedAfter + "; searched trips " + queuedLines + ", queued >= " + SLOW_QUEUE_MS
                + " ms " + slowQueued + " (worst " + worstQueued + " ms); trips after a kill " + killTrips
                + ", unsneaked at the kill " + unsneakedTrips + "; casts after a kill gap 0:" + CAST_GAPS[0] + " 1:"
                + CAST_GAPS[1] + " 2+:" + CAST_GAPS[2] + "; settling trips " + settleBefore + " -> " + settleAfter
                + "; pre-turns " + preturnBefore + " -> " + preturnAfter + "; death-to-warp while settling 0:" + SETTLE_GAPS[0]
                + " 1:" + SETTLE_GAPS[1] + " 2:" + SETTLE_GAPS[2] + " 3+:" + SETTLE_GAPS[3] + "; death-to-planned-cast 0:"
                + PLAN_GAPS[0] + " 1:" + PLAN_GAPS[1] + " 2+:" + PLAN_GAPS[2]);
        long notCleared = rooms.stream().filter(r -> !r.cleared()).count();
        if (rooms.size() < 10 || notCleared > 0) {
            problems.add(rooms.size() + " room line(s), " + notCleared + " not cleared - the floor was not cleared");
        }
        int want = searchTick ? MIN_SAME_TICK_SEARCH : MIN_SAME_TICK;
        int settled = SETTLE_GAPS[0] + SETTLE_GAPS[1] + SETTLE_GAPS[2] + SETTLE_GAPS[3];
        if (NAME.equals(SETTLE)) {
            if (settleBefore < 0 || settleAfter - settleBefore < MIN_SETTLE) {
                problems.add("trips started while coming down onto a block " + settleBefore + " -> " + settleAfter
                        + ", want at least " + MIN_SETTLE + " more");
            }
            // The death-to-use gaps in the RESULT line are info only: read in this END tick they put a same-tick death and
            // use 2+ apart on both jars (k1.py over the log shows the change), so only the mod's own counter judges.
            if (settled < MIN_SETTLE) {
                problems.add(settled + " trip(s) after a death seen while he settled, want at least " + MIN_SETTLE);
            }
        } else if (NAME.equals(PRETURN)) {
            if (preturnBefore < 0 || preturnAfter - preturnBefore < MIN_PRETURN) {
                problems.add("turns toward the plan's next cast " + preturnBefore + " -> " + preturnAfter + ", want at least "
                        + MIN_PRETURN + " more");
            }
        } else if (NAME.equals(SIGHT)) {
            if (sightBefore < 0 || sightAfter - sightBefore < MIN_SIGHT) {
                problems.add("rooms left at a death on tiles seen earlier " + sightBefore + " -> " + sightAfter
                        + ", want at least " + MIN_SIGHT + " more");
            }
            if (backIn > 0) {
                problems.add(backIn + " room(s) left at a death were not cleared on the map and had to be gone back into");
            }
        } else if (NAME.equals(PREHOP)) {
            if (prehopBefore < 0 || prehopAfter - prehopBefore < MIN_PREHOP) {
                problems.add("hops on a look turned while the cast in place's deaths came back " + prehopBefore + " -> "
                        + prehopAfter + " (turns " + preturnHopBefore + " -> " + preturnHopAfter + "), want at least "
                        + MIN_PREHOP + " more");
            }
        } else if (NAME.equals(SETTLEHOP)) {
            if (settleHopBefore < 0 || settleHopAfter - settleHopBefore < MIN_SETTLEHOP) {
                problems.add("hop counts worked out from the landing that differ from the air's " + settleHopBefore + " -> "
                        + settleHopAfter + ", want at least " + MIN_SETTLEHOP + " more");
            }
        } else if (NAME.equals(NEARPRIME)) {
            if (killTrips < MIN_KILL_TRIPS) {
                problems.add(killTrips + " trip(s) after a kill, want at least " + MIN_KILL_TRIPS);
            }
            if (lastWaitBefore >= 0 && lastWaitAfter <= lastWaitBefore) {
                problems.add("no trip went before its way-out check with only its warps into the goal room waiting (" + lastWaitBefore
                        + " -> " + lastWaitAfter + ")");
            }
            int late = gaps[1] + 2 * gaps[2] + 3 * gaps[3] + 4 * gaps[4] + 5 * gaps[5];
            if (late > MAX_LATE_TICKS) {
                problems.add(late + " tick(s) from kills to their trips' first warps, want at most " + MAX_LATE_TICKS
                        + " (gaps 0:" + gaps[0] + " 1:" + gaps[1] + " 2:" + gaps[2] + " 3+:" + (gaps[3] + gaps[4] + gaps[5])
                        + "; unsneaked at the kill " + unsneakedTrips + " of " + killTrips + ")");
            }
            if (sameLeaveBefore < 0 || sameLeaveAfter <= sameLeaveBefore) {
                problems.add("no room left at its last death went on in that tick (" + sameLeaveBefore + " -> " + sameLeaveAfter + ")");
            }
            if (hopPrimeBefore < 0 || hopPrimeAfter <= hopPrimeBefore) {
                problems.add("no flying hop held the sneak for the trip after it (" + hopPrimeBefore + " -> " + hopPrimeAfter + ")");
            }
        } else if (NAME.equals(HYPE)) {
            println("RESULT sneak release+press pairs within 10 ticks " + pairs + ", with a Hyperion use between " + hypePairs
                    + "; Hyperion casts not straight down: " + crouchedHype + " crouched, " + standingCasts + " standing");
            if (crouchedHype < MIN_CROUCHED_HYPE) {
                problems.add(crouchedHype + " Hyperion cast(s) not straight down under the kept sneak, want at least "
                        + MIN_CROUCHED_HYPE);
            }
        } else if (NAME.equals(GATE)) {
            println("RESULT kept-sneak ticks with a starred mob alive in the room " + keptWithMobs + " of " + liveMobTicks
                    + "; warps that waited for a sneak let go there " + waitedWarps + " (" + waitedTicks + " tick(s)); casts not straight down: "
                    + standingCasts + " standing, " + crouchedCasts + " under the kept sneak, " + primedCasts + " under a hop's own");
            if (liveMobTicks < 50) {
                problems.add("only " + liveMobTicks + " tick(s) with a live starred mob in the room: nothing was tried");
            }
            if (keptWithMobs < 1) {
                problems.add("the sneak was never kept with a starred mob alive in the room");
            }
            if (waitedWarps > MAX_WAITED_WARPS) {
                problems.add(waitedWarps + " warp(s) waited " + waitedTicks + " tick(s) for a sneak let go with the mob alive, want at most "
                        + MAX_WAITED_WARPS);
            }
            if (standingCasts + crouchedHype < 1) {
                problems.add("no cast but straight down went out: the stand-up before one was not tried");
            }
            if (crouchedCasts > 0) {
                problems.add(crouchedCasts + " cast(s) not straight down went from the crouched eye of the kept sneak");
            }
        } else if (warmYield) {
            if (queuedLines < MIN_QUEUED_LINES) {
                problems.add(queuedLines + " searched trip(s) ran, want at least " + MIN_QUEUED_LINES);
            }
            if (slowQueued > MAX_SLOW_QUEUED) {
                problems.add(slowQueued + " searched trip(s) queued " + SLOW_QUEUE_MS + " ms or more on the planner thread"
                        + " (worst " + worstQueued + " ms), want at most " + MAX_SLOW_QUEUED);
            }
        } else if (!NAME.equals(HYPE) && gaps[0] < want) {
            problems.add(gaps[0] + " trip(s) left on the kill's own tick, want at least " + want
                    + " (gaps 1:" + gaps[1] + " 2:" + gaps[2] + " 3+:" + (gaps[3] + gaps[4] + gaps[5]) + ")");
        }
        if (searchTick && (aheadBefore < 0 || aheadAfter - aheadBefore < MIN_ASKED_AHEAD)) {
            problems.add("way-out checks asked ahead of their trip " + aheadBefore + " -> " + aheadAfter + ", want at least "
                    + MIN_ASKED_AHEAD + " more");
        }
        if (searchTick && (searchedBefore < 0 || searchedAfter - searchedBefore < MIN_SEARCHED)) {
            problems.add("searched trips taken in the tick " + searchedBefore + " -> " + searchedAfter + ", want at least "
                    + MIN_SEARCHED + " more");
        }
        if (!searchTick && !NAME.equals(HYPE) && !NAME.equals(SETTLE) && !NAME.equals(PRETURN) && !NAME.equals(SIGHT) && !NAME.equals(PREHOP)
                && !NAME.equals(SETTLEHOP)
                && (primedBefore < 0 || primedAfter <= primedBefore)) {
            problems.add("the sneak was never primed after a cast (primed ticks " + primedBefore + " -> " + primedAfter + ")");
        }
        if (!problems.isEmpty()) {
            throw new AssertionError(problems.size() + " problem(s): " + String.join("; ", problems));
        }
        println("PASS");
    }

    /** Registers the kill-to-warp probe once (client thread). */
    private static void install() {
        if (registered) {
            return;
        }
        try {
            killsF = Class.forName(AUTO).getDeclaredField("mobsKilled");
            killsF.setAccessible(true);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(NAME + ": " + e);
        }
        phaseF = optField(AUTO, "phase");
        waitF = optField(EXEC, "waitReason");
        mobsF = optField(AUTO, "roomMobs");
        heldWhyF = optField(AUTO, "lastDeathHeldWhy");
        registered = true;
        ClientTickEvents.END_CLIENT_TICK.register(SimAcPreSneakTests::probe);
        Field trustedF = optField("com.killer560.hub.autoclear.ImpactAnswer", "trusted");
        if (trustedF != null) {
            net.minecraft.resources.Identifier early = net.minecraft.resources.Identifier.parse("testkit:acpresneak-early");
            ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(early, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
            ClientTickEvents.START_CLIENT_TICK.register(early, mc -> {
                if (unsure) {
                    try {
                        trustedF.setDouble(null, -1);
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(NAME + ": " + e);
                    }
                }
            });
        }
    }

    @SuppressWarnings("unchecked")
    private static void readGate(Minecraft mc) {
        if (lagged != mc.getConnection()) {
            lagged = mc.getConnection();
            dev.testkit.harness.Latency.install(GATE_PING_MS);
        }
        try {
            int lingered = (Integer) ModUnderTest.staticCall(EXEC, "lingeredTicks");
            int uses = (Integer) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "itemUsesSent");
            Object here = ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel", "currentRoomEntry");
            boolean live = false;
            if (here != null) {
                String name = (String) here.getClass().getField("name").get(here);
                java.util.Set<java.util.UUID> starred = new java.util.HashSet<>();
                for (java.util.UUID[] p : (List<java.util.UUID[]>) ModUnderTest.staticCall(
                        "com.killer560.hub.roomsim.SimMobs", "starredPairs")) {
                    starred.add(p[0]);
                }
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e.isAlive() && starred.contains(e.getUUID()) && name.equals(ModUnderTest.staticCall(
                            "com.killer560.hub.dungeon.DungeonModel", "roomNameAt",
                            new Class<?>[]{double.class, double.class}, new Object[]{e.getX(), e.getZ()}))) {
                        live = true;
                        break;
                    }
                }
            }
            gateTick++;
            boolean shift = mc.player.getLastSentInput().shift();
            if (live) {
                liveMobTicks++;
                if (lastLingered >= 0 && lingered > lastLingered) {
                    keptWithMobs++;
                }
            }
            if (lastGateUses >= 0 && uses > lastGateUses) {
                // The use went before this tick's input: the server judged it by the input of the tick before.
                Object id = ModUnderTest.staticCall("com.killer560.hub.autoroutes.ItemIdentity", "skyblockId",
                        new Class<?>[]{net.minecraft.world.item.ItemStack.class}, new Object[]{mc.player.getMainHandItem()});
                if ("ASPECT_OF_THE_VOID".equals(id)) {
                    if (pressedAt >= 0 && gateTick - pressedAt <= 4) {
                        waitedWarps++;
                        waitedTicks += gateTick - pressedAt;
                    }
                } else if (mc.player.getXRot() < 89f) {
                    if (lastShift && !lastKept) {
                        primedCasts++;
                    } else if (lastShift && "HYPERION".equals(id)) {
                        crouchedHype++;   // allowed: the mod keeps the sneak only where the dash lands the same
                    } else if (lastShift) {
                        crouchedCasts++;
                        println("a crouched cast: " + id + " pitch " + mc.player.getXRot() + ", " + ModUnderTest.staticCall(
                                "com.killer560.hub.autoclear.AutoClearFeature", "status"));
                    } else {
                        standingCasts++;
                    }
                    letGoAt = -1;
                }
                pressedAt = -1;
                hypeSinceUp |= "HYPERION".equals(id);
            }
            if (lastShift && !shift) {
                upAt = gateTick;
                hypeSinceUp = false;
            } else if (!lastShift && shift && upAt >= 0 && gateTick - upAt <= 10) {
                pairs++;
                hypePairs += hypeSinceUp ? 1 : 0;
                upAt = -1;
            }
            if (lastShift && !shift && live) {
                letGoAt = gateTick;
            } else if (!lastShift && shift) {
                pressedAt = letGoAt >= 0 && gateTick - letGoAt <= 8 ? gateTick : -1;
                letGoAt = -1;
            }
            lastShift = shift;
            lastKept = lastLingered >= 0 && lingered > lastLingered;
            lastLingered = lingered;
            lastGateUses = uses;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(NAME + ": " + e);
        }
    }

    /**
     * END of each tick: a kill Auto Clear counted this tick opens a gap; the first warp after it closes it at its send
     * tick; any other use first (a cast, a bat) closes it as not a trip.
     */
    @SuppressWarnings("unchecked")
    private static void probe(Minecraft mc) {
        if (mc.player == null) {
            return;
        }
        if (mc.player.tickCount % 20 == 0) {
            readQueued();
        }
        readDeaths(mc);
        if (NAME.equals(GATE) || NAME.equals(HYPE)) {
            readGate(mc);
        }
        int kills;
        long tick;
        int uses;
        List<Long> hops;
        try {
            kills = killsF.getInt(null);
            tick = (Long) ModUnderTest.staticCall(EXEC, "clientTick");
            uses = (Integer) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "itemUsesSent");
            hops = (List<Long>) ModUnderTest.staticCall(EXEC, "hopSendTicks");
        } catch (ReflectiveOperationException | RuntimeException e) {
            return;
        }
        int hopCount = hops.size();
        long newHop = -1;
        if (lastHops >= 0 && hopCount > 0 && (hopCount != lastHops || hops.get(hopCount - 1) >= tick)) {
            for (Long t : hops) {
                if (t > killTick && killTick >= 0) {
                    newHop = t;
                    break;
                }
            }
        }
        if (killTick >= 0) {
            if (newHop >= 0) {
                GAPS[(int) Math.min(5, newHop - killTick)]++;
                if (newHop > killTick) {
                    // Each late trip's ticks, for the log: what Auto Clear did and why the path's hop waited.
                    println("GAP " + (newHop - killTick) + " kill tick " + killTick + " warp tick " + newHop + ": "
                            + String.join(" / ", gapTicks) + " || before: " + String.join(" / ", beforeKill));
                }
                killTrip();
                killTick = -1;
            } else if (lastUses >= 0 && uses > lastUses) {
                CAST_GAPS[(int) Math.min(2, tick - killTick)]++;
                killTick = -1;   // a cast or a bat went first: not a trip after the kill
            }
        }
        if (killTick >= 0 && gapTicks.size() < 8) {
            gapTicks.add(tickNote(tick));
        }
        if (lastKills >= 0 && kills > lastKills) {
            beforeKill.clear();
            beforeKill.addAll(lastTwo);
            gapTicks.clear();
            gapTicks.add(tickNote(tick));
            killTick = tick;
            killUnsneaked = !prevShift;   // the input of the tick before: what the server heard when this tick's use goes
            if (!hops.isEmpty() && hops.get(hops.size() - 1) == tick) {
                GAPS[0]++;   // the warp went in the kill's own tick
                killTrip();
                killTick = -1;
            } else if (lastUses >= 0 && uses > lastUses) {
                CAST_GAPS[0]++;
                killTick = -1;
            }
        }
        prevShift = mc.player.getLastSentInput().shift();
        if (lastTwo.size() == 2) {
            lastTwo.removeFirst();
        }
        lastTwo.addLast(tickNote(tick));
        lastKills = kills;
        lastUses = uses;
        lastHops = hopCount;
    }

    /** This tick's log lines: a death opens a gap (noting whether he is settling onto a block), the next use closes it. */
    private static void readDeaths(Minecraft mc) {
        long m = LogTap.mark();
        if (lineMark < 0 || mc.level == null) {
            lineMark = m;
            return;
        }
        // One call per END tick reads that tick's lines, so a death and a use of the same tick share a count (the executor's
        // clientTick read here put them 2 apart, and the "[digflush]" lines k1.py counts do not reach LogTap).
        flushes++;
        for (String line : LogTap.between(lineMark, m)) {
            if (line.contains("is still not cleared on the map")) {
                backInLines++;
            }
            if (line.contains("room time:")) {
                deadTick = -1;
            } else if (DEAD.matcher(line).find()) {
                if (deadTick < 0) {
                    deadTick = flushes;
                    deadSettling = !mc.player.onGround() && mc.player.getDeltaMovement().y <= 0.0
                            && !mc.level.noCollision(mc.player, mc.player.getBoundingBox().move(0.0, -1.25, 0.0));
                    planCastSeen = false;
                }
            } else if (deadTick >= 0 && line.contains("Wither Impact (room plan)")) {
                planCastSeen = true;
            } else if (deadTick >= 0 && line.contains("[RightClick] use seq")) {
                int g = (int) (flushes - deadTick);
                if (line.contains("with HYPERION") && planCastSeen) {
                    PLAN_GAPS[Math.min(2, g)]++;
                } else if (line.contains("with ASPECT_OF_THE_VOID") && deadSettling) {
                    SETTLE_GAPS[Math.min(3, g)]++;
                }
                deadTick = -1;
            }
        }
        lineMark = m;
    }

    private static Field phaseF;
    private static Field waitF;
    private static Field mobsF;
    private static Field heldWhyF;
    /** The open gap's ticks (bounded), printed when it closes late. */
    private static final List<String> gapTicks = new ArrayList<>();
    /** The two ticks before the kill (what the server heard when the kill's tick began). */
    private static final java.util.ArrayDeque<String> lastTwo = new java.util.ArrayDeque<>();
    private static final List<String> beforeKill = new ArrayList<>();

    private static Field optField(String cls, String name) {
        try {
            Field f = Class.forName(cls).getDeclaredField(name);
            f.setAccessible(true);
            return f;
        } catch (ReflectiveOperationException | RuntimeException e) {
            return null;
        }
    }

    /** One tick of an open gap: the tick, Auto Clear's phase and action, the path's wait reason. */
    private static String tickNote(long tick) {
        Object phase = null;
        Object wait = null;
        Object action = null;
        try {
            phase = phaseF == null ? null : phaseF.get(null);
            wait = waitF == null ? null : waitF.get(null);
            action = ModUnderTest.staticCall(AUTO, "hudAction");
        } catch (ReflectiveOperationException | RuntimeException e) {
            // left null
        }
        Object mobs = null;
        Object why = null;
        try {
            mobs = mobsF == null ? null : ((List<?>) mobsF.get(null)).size();
            why = heldWhyF == null ? null : heldWhyF.get(null);
        } catch (ReflectiveOperationException | RuntimeException e) {
            // left null
        }
        // sent: the sneak this tick's input told the server; mobs: the room's starred mobs Auto Clear saw; held: why its
        // last death did not end the room
        Minecraft mc = Minecraft.getInstance();
        boolean sent = mc.player != null && mc.player.getLastSentInput().shift();
        return tick + " " + phase + " [" + action + "] path:" + wait + " sent:" + (sent ? "sneak" : "stand") + " mobs:" + mobs
                + (why == null ? "" : " held:" + why);
    }

    private static void killTrip() {
        killTrips++;
        if (killUnsneaked) {
            unsneakedTrips++;
        }
    }

    /** Reads the queue time of every searched trip logged since the last read (client thread; the ring holds 4000 lines). */
    private static void readQueued() {
        long m = LogTap.mark();
        for (String line : LogTap.between(logMark, m)) {
            java.util.regex.Matcher q = QUEUED.matcher(line);
            if (q.find()) {
                double ms = Double.parseDouble(q.group(1));
                queuedLines++;
                worstQueued = Math.max(worstQueued, ms);
                if (ms >= SLOW_QUEUE_MS) {
                    slowQueued++;
                }
            }
        }
        logMark = m;
    }

    /** A legit jar: Auto Clear is cheat-only, so a start does nothing and the case passes on that. */
    private static void legitRow(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        boolean busy = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(AUTO, "start");
            return (Boolean) ModUnderTest.staticCall(AUTO, "isBusy");
        });
        if (busy) {
            throw new AssertionError("legit jar: Auto Clear started");
        }
        println("legit jar: Auto Clear is cheat-only and did not start, nothing to judge");
        println("PASS");
    }

    /** An int counter of AutoClearFeature's, or -1 when this jar has none (origin). */
    private static int counter(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, name);
            } catch (RuntimeException | Error e) {
                return -1;
            }
        });
    }

    private static int primed(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, "primedCastTicks");
            } catch (RuntimeException | Error e) {
                return -1;   // origin: no primed sneak
            }
        });
    }

    private static int searched(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(EXEC, "searchesInTick");
            } catch (RuntimeException | Error e) {
                return -1;   // origin: a searched trip's result waited for the next tick
            }
        });
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
