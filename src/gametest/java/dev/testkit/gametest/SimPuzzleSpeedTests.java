package dev.testkit.gametest;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import dev.testkit.harness.Latency;

/**
 * The 2026-10-16 speed round (mod branch puzzles-speed-1016, killer560: "Boulder pathfinder needs to be faster and blaze
 * finished needs to be faster. And the boulder pathfinder broke going out, it didn't just run in and out."), as
 * {@code 93-solve-*} cases on top of {@link SimPuzzleSolveTests}: the same room load, items, premise checks and sim
 * verdict, at his sim speed (600), each run of a {@code -PsolveRepeat} launch built at the next quarter turn.
 *
 * <ul>
 *   <li>{@code 93-solve-boulder-speed-aura} (Secret Aura on, his mode) and {@code -boulder-speed-buttons} (Secret Aura off):
 *   the walk back out must be ONE walk - no "pushed off the path", no second "walking to the way out", no re-plan - and
 *   the auto must finish. Timed: start to chest, start to finished, and finished to {@code AutoPuzzleActivity.isWorking}
 *   reading false (what Auto Secret, Autopilot and Auto Routes wait on).</li>
 *   <li>{@code 93-solve-lowerblaze-speed}, {@code -higherblaze-speed}: every blaze the sim reports dead must be the one
 *   due ("blaze N of M died (due: N)"), all M of them, and the puzzle complete. Timed: the first shot to the last kill,
 *   to "Blaze: done", and "done" to not working.</li>
 * </ul>
 * Not vacuous: each case requires the auto's own start line, the kills or the chest, and the finish line it times; a run
 * where any of them is missing fails, it does not pass with blank numbers. Every case prints one {@code SPEED} line.
 */
public final class SimPuzzleSpeedTests {

    private SimPuzzleSpeedTests() {
    }

    static void say(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }

    /** His sim speed (his 2026-10-16 log: "[Sim] Speed set to 600"). */
    static final int HIS_SPEED = 600;

    private static final Pattern KILL = Pattern.compile("Sim blaze puzzle: blaze (\\d{1,3}) of (\\d{1,3}) died \\(due: (\\d{1,3})\\)");

    /** Reads the log every tick and stamps the first tick each line of interest appeared. */
    abstract static class Timed extends SolveExtra {
        long seen;
        int tick;
        int idleAfterEnd = -1;
        int endTick = -1;
        final List<String> notes = new ArrayList<>();

        @Override
        void begin(String name, long mark) {
            super.begin(name, mark);
            seen = mark;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            tick = t;
            long now = LogTap.mark();
            List<String> lines = LogTap.since(seen);
            seen = now;
            for (String l : lines) {
                line(t, l);
            }
            if (endTick >= 0 && idleAfterEnd < 0) {
                boolean working = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                        "com.killer560.hub.autopuzzles.AutoPuzzleActivity", "isWorking"));
                if (!working) {
                    idleAfterEnd = t;
                }
            }
        }

        abstract void line(int t, String l);

        @Override
        boolean satisfied() {
            // Holds the watch open until the end line and the activity going quiet (bounded by the base's 20 s).
            return endTick >= 0 && idleAfterEnd >= 0;
        }

        static String s(int ticks) {
            return ticks < 0 ? "-" : String.format(Locale.ROOT, "%d ticks (%.2f s)", ticks, ticks / 20.0);
        }
    }

    // ------------------------------------------------------------------ Boulder

    static final class BoulderTimed extends Timed {
        int startTick = -1;
        int chestTick = -1;
        int exitWalks = 0;
        int pathWalks = 0;
        int runs = 0;
        int stalls = 0;
        int pushed = 0;
        int replans = 0;
        String gaveUp = null;
        String exitPlan = null;

        /** A room rebuilt where the last case's stood keeps the solver's old answer (it rescans only on a new room entry): the
         *  next case's buttons were never there (boulder-speed-buttons after boulder-speed-aura, mazeleft-1202 round 4). */
        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.BoulderSolverFeature", "reset", new Class<?>[0], new Object[0]));
            ctx.waitTicks(30);
        }

        /** Every tick from the start to finished (at most 400): where he was and what he did - the
         *  evidence of how a walk went wrong. */
        final List<String> trace = new ArrayList<>();

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            super.tick(ctx, t, solvedAt, container);
            if (startTick >= 0 && endTick < 0 && gaveUp == null && trace.size() < 400) {
                trace.add(ctx.computeOnClient(mc -> {
                    var p = mc.player;
                    var v = p.getDeltaMovement();
                    return String.format(Locale.ROOT, "t=%d pos %.2f %.2f %.2f vel %.2f %.2f yaw %.1f fwd %s sprint %s %s%s",
                            t, p.getX(), p.getY(), p.getZ(), v.x, v.z, p.getYRot(), mc.options.keyUp.isDown(),
                            p.isSprinting(), p.onGround() ? "ground" : "air", p.horizontalCollision ? " COLLIDING" : "");
                }));
            }
        }

        @Override
        void line(int t, String l) {
            if (!l.contains("[AutoPuzzles] Boulder:")) {
                return;
            }
            if (startTick < 0 && l.contains("Boulder: started")) {
                startTick = t;
            }
            if (chestTick < 0 && l.contains("Boulder: chest ") && l.contains(" taken ")) {
                chestTick = t;
            }
            boolean path = l.contains("Boulder: walking to the way out");
            boolean run = l.contains("Boulder: running out - straight");
            if (path || run) {
                exitWalks++;
                pathWalks += path ? 1 : 0;
                runs += run ? 1 : 0;
                if (exitPlan == null) {
                    exitPlan = l.substring(l.indexOf("Boulder:"));
                }
            }
            if (l.contains("made no headway")) {
                stalls++;
                notes.add("t=" + t + " " + l.substring(l.indexOf("Boulder:")));
            }
            if (l.contains("pushed off the path")) {
                pushed++;
                notes.add("t=" + t + " " + l.substring(l.indexOf("Boulder:")));
            }
            if (l.contains("stopped walking to the way out") && !l.contains("arrived")) {
                replans++;
            }
            if (l.contains("stopped for this room")) {
                gaveUp = l.substring(l.indexOf("Boulder:"));
            }
            if (endTick < 0 && l.contains("Boulder: finished")) {
                endTick = t;
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            if (startTick < 0) {
                bad.add("Auto Boulder never logged its start - nothing was timed");
            }
            if (chestTick < 0) {
                bad.add("the chest was never taken");
            }
            if (gaveUp != null) {
                bad.add("the auto gave up: " + gaveUp);
            }
            if (endTick < 0) {
                bad.add("the auto never finished");
            }
            if (exitWalks == 0 && endTick >= 0) {
                bad.add("finished without a walk out - the exit was never exercised");
            }
            if (pushed > 0 || pathWalks > 1 || runs > 1 || stalls > 0 || gaveUp != null) {
                for (String tr : trace) {
                    say(name, "exit trace: " + tr);
                }
            }
            if (pushed > 0) {
                bad.add(pushed + " \"pushed off the path\" on the way out (" + String.join("; ", notes) + ")");
            }
            if (pathWalks > 1) {
                bad.add(pathWalks + " walks out planned - it stopped and re-planned " + (pathWalks - 1) + " time(s)");
            }
            if (runs > 1 || stalls > 0) {
                bad.add(runs + " run(s) out, " + stalls + " stalled (" + String.join("; ", notes) + ")");
            }
            if (replans > 0) {
                bad.add(replans + " walk(s) out stopped before arriving");
            }
            if (endTick >= 0 && idleAfterEnd < 0) {
                bad.add("AutoPuzzleActivity still read working 20 s after the finish");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String line = String.format(Locale.ROOT, "SPEED boulder start->chest %s, start->finished %s, finished->not "
                            + "working %s, exit walks %d (path %d, straight run %d), pushed off %d, exit plan: %s",
                    s(chestTick < 0 || startTick < 0 ? -1 : chestTick - startTick),
                    s(endTick < 0 || startTick < 0 ? -1 : endTick - startTick),
                    s(idleAfterEnd < 0 ? -1 : idleAfterEnd - endTick), exitWalks, pathWalks, runs, pushed, exitPlan);
            say(name, line);
            return line;
        }
    }

    abstract static class BoulderSpeedBase extends SimPuzzleSolveTests.Base {
        BoulderSpeedBase(String slug) {
            super(new SimPuzzleSolveTests.Spec(slug, "Boulder", "setAutoBoulderEnabled", "isAutoBoulderEnabled",
                    "BoulderSolverConfig", "SimBoulderPuzzle", SimPuzzleSolveTests.AOTV_SLOT, true, 90,
                    SimPuzzleSolveTests.Approach.NONE, "BoulderSolverFeature.getNextClick",
                    "BoulderSolverFeature.getRemainingClicks"));
        }

        @Override
        int rotation() {
            return ((runNo - 1) % 4) * 90;
        }

        @Override
        int simSpeed() {
            return HIS_SPEED;
        }

        @Override
        SolveExtra extra() {
            return new BoulderTimed();
        }
    }

    /** His mode: Secret Aura on, the run along the roof to the bars and straight back out. */
    public static final class BoulderSpeed extends BoulderSpeedBase {
        public BoulderSpeed() {
            super("boulder-speed-aura");
        }

        @Override
        boolean secretAura() {
            return true;
        }
    }

    /** Secret Aura off: the stairs, the solver's buttons, the chest by looking at it, and back up and out. */
    public static final class BoulderSpeedButtons extends BoulderSpeedBase {
        public BoulderSpeedButtons() {
            super("boulder-speed-buttons");
        }
    }

    // ------------------------------------------------------------------ Blaze

    static class BlazeTimed extends Timed {
        int firstShot = -1;
        int lastKill = -1;
        int kills = 0;
        int total = -1;
        int shots = 0;
        int repositions = 0;
        int noShot = 0;
        final List<String> outOfOrder = new ArrayList<>();

        @Override
        void line(int t, String l) {
            Matcher m = KILL.matcher(l);
            if (m.find()) {
                int n = Integer.parseInt(m.group(1));
                int due = Integer.parseInt(m.group(3));
                total = Integer.parseInt(m.group(2));
                kills++;
                lastKill = t;
                if (n != due || n != kills) {
                    outOfOrder.add("kill " + kills + " was blaze " + n + " (due " + due + ")");
                }
                return;
            }
            if (!l.contains("[AutoPuzzles] Blaze:")) {
                return;
            }
            if (l.contains("Blaze: shot at")) {
                shots++;
                if (firstShot < 0) {
                    firstShot = t;
                }
            }
            if (l.contains("warp sent onto")) {
                repositions++;
            }
            if (l.contains("no clean shot")) {
                noShot++;
            }
            if (endTick < 0 && l.contains("Blaze: done")) {
                endTick = t;
            }
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            if (firstShot < 0) {
                bad.add("Auto Blaze never shot - nothing was timed");
            }
            if (total < 0 || kills != total) {
                bad.add(kills + " kill(s) of " + total + " reported by the sim");
            }
            if (!outOfOrder.isEmpty()) {
                bad.add("out of order: " + String.join("; ", outOfOrder));
            }
            if (solvedAt < 0) {
                bad.add("the sim never called the puzzle complete");
            }
            if (endTick < 0) {
                bad.add("Auto Blaze never said done");
            }
            if (endTick >= 0 && idleAfterEnd < 0) {
                bad.add("AutoPuzzleActivity still read working 20 s after done");
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            String line = String.format(Locale.ROOT, "SPEED blaze first shot->last kill %s, first shot->done %s, done->not "
                            + "working %s, %d kill(s) of %d in order %s, %d shot(s), %d warp(s), %d no-clean-shot",
                    s(lastKill < 0 || firstShot < 0 ? -1 : lastKill - firstShot),
                    s(endTick < 0 || firstShot < 0 ? -1 : endTick - firstShot),
                    s(idleAfterEnd < 0 ? -1 : idleAfterEnd - endTick), kills, total, outOfOrder.isEmpty(), shots,
                    repositions, noShot);
            say(name, line);
            return line;
        }
    }

    abstract static class BlazeSpeedBase extends SimPuzzleSolveTests.Base {
        BlazeSpeedBase(String slug, String room) {
            super(new SimPuzzleSolveTests.Spec(slug, room, "setAutoBlazeEnabled", "isAutoBlazeEnabled",
                    "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "BlazeSolverFeature.getOrderedBlazes"));
        }

        @Override
        int rotation() {
            return ((runNo - 1) % 4) * 90;
        }

        @Override
        int simSpeed() {
            return HIS_SPEED;
        }

        @Override
        SolveExtra extra() {
            return new BlazeTimed();
        }
    }

    public static final class LowerBlazeSpeed extends BlazeSpeedBase {
        public LowerBlazeSpeed() {
            super("lowerblaze-speed", "Lower Blaze");
        }
    }

    /**
     * 93-solve-lowerblaze-latelist (mod blazefail-1127pm; killer560's run of 2026-11-27 11:19 PM: "it failed blaze").
     * After a teleport into Lower Blaze Hypixel sent the room's blazes over several ticks: the solver listed 6, Auto
     * Blaze shot "target 1 of 6", the list grew to 10 a scan later and the blaze shot was really 5th - PUZZLE FAIL.
     * Here every label is taken down before the auto goes on, and 30 ticks into the watch they are sent again as that
     * run saw them: the six due last at once, the four due first 8 ticks later
     * ({@code SimBlazePuzzle.stageLabelsForTest}). The case proves the staging showed (the solver logged a list of 6 and
     * then of 10), then asks that the first shot was taken from the list of 10, every kill was the blaze due and the
     * room was never failed. A mod before the fix shoots the first of the six and the sim fails the room.
     */
    static final class BlazeLate extends BlazeTimed {
        private static final Pattern SHOT_OF = Pattern.compile("Blaze: shot at .*, 1 of (\\d{1,3})\\)");
        boolean six;
        boolean tenAfterSix;
        int firstShotOf = -1;
        boolean waited;

        private static void stage(ClientGameTestContext ctx, int late, int ticks) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle",
                    "stageLabelsForTest", new Class<?>[]{int.class, int.class}, new Object[]{late, ticks}));
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            stage(ctx, 10, 1_000_000);
            ctx.waitTicks(10);
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (t == 30) {
                stage(ctx, 4, 8);
            }
            super.tick(ctx, t, solvedAt, container);
        }

        @Override
        void line(int t, String l) {
            if (l.contains("[BlazeSolver]") && l.contains(": blazes=")) {
                if (l.contains(": blazes=6 ") && !tenAfterSix) {
                    six = true;
                } else if (l.contains(": blazes=10 ") && six) {
                    tenAfterSix = true;
                }
            }
            if (l.contains("the list may still be growing")) {
                waited = true;
            }
            Matcher m = SHOT_OF.matcher(l);
            if (firstShotOf < 0 && m.find()) {
                firstShotOf = Integer.parseInt(m.group(1));
            }
            super.line(t, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            if (!six || !tenAfterSix) {
                bad.add("the staging never showed: the solver did not log a list of 6 and then of 10 (6 seen " + six
                        + ", 10 after it " + tenAfterSix + ") - nothing was tested");
            }
            if (firstShotOf != 10) {
                bad.add("the first shot was at the first of " + firstShotOf + " listed, not of the room's 10");
            }
            String rest = super.verdict(ctx, solvedAt);
            if (rest != null) {
                bad.add(rest);
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            return "list of 6 then 10 seen " + (six && tenAfterSix) + ", auto said it waited " + waited
                    + ", first shot at 1 of " + firstShotOf + "; " + super.summary();
        }
    }

    public static final class LowerBlazeLateList extends BlazeSpeedBase {
        public LowerBlazeLateList() {
            super("lowerblaze-latelist", "Lower Blaze");
        }

        @Override
        int rotation() {
            return -1;
        }

        @Override
        SolveExtra extra() {
            return new BlazeLate();
        }
    }

    /**
     * 93-solve-lowerblaze-resent (mod realpuzzles-1229; his clear of 2026-12-29: Hypixel sent the room's name stands again
     * under the same ids right after the solver listed them, the list read empty until its every-5th-tick scan and the
     * entry warp's arrival and first shot waited with it). Five times, at different phases of that scan, every listed stand
     * is replaced by a copy under its id as the client does for a repeated spawn packet, and one tick later the solver
     * must list all ten again, as new objects. A mod before the fix lists none on most of the rounds. The room is then solved.
     */
    static final class BlazeResent extends BlazeTimed {
        private final List<Integer> after = new ArrayList<>();
        private final List<Integer> before = new ArrayList<>();

        private static int listed(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> ((List<?>) ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes", new Class<?>[0], new Object[0])).size());
        }

        private static void resend(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                List<ArmorStand> stands = new ArrayList<>();
                for (Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof ArmorStand a && a.getCustomName() != null && a.getCustomName().getString().contains("Blaze")) {
                        stands.add(a);
                    }
                }
                for (ArmorStand o : stands) {
                    ArmorStand n = new ArmorStand(mc.level, o.getX(), o.getY(), o.getZ());
                    n.setId(o.getId());
                    n.setUUID(o.getUUID());
                    n.setCustomName(o.getCustomName());
                    n.setCustomNameVisible(true);
                    n.setInvisible(o.isInvisible());
                    // What a spawn packet carries: the stand floats, and the server's relative moves start from here.
                    n.setNoGravity(true);
                    n.syncPacketPositionCodec(o.getX(), o.getY(), o.getZ());
                    mc.level.addEntity(n);
                }
            });
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            ctx.waitTicks(20);
            for (int round = 0; round < 5; round++) {
                ctx.waitTicks(6 + round);
                before.add(listed(ctx));
                resend(ctx);
                ctx.waitTicks(1);
                after.add(listed(ctx));
            }
            ctx.waitTicks(10);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            if (!before.equals(List.of(10, 10, 10, 10, 10))) {
                bad.add("premise: the list did not hold the room's 10 before each resend " + before);
            }
            if (!after.equals(List.of(10, 10, 10, 10, 10))) {
                bad.add("one tick after the stands were sent again the solver listed " + after + ", not 10 each time");
            }
            String rest = super.verdict(ctx, solvedAt);
            if (rest != null) {
                bad.add(rest);
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            return "listed before each resend " + before + ", one tick after " + after + "; " + super.summary();
        }
    }

    public static final class LowerBlazeResent extends BlazeSpeedBase {
        public LowerBlazeResent() {
            super("lowerblaze-resent", "Lower Blaze");
        }

        @Override
        SolveExtra extra() {
            return new BlazeResent();
        }
    }

    /**
     * 93-solve-lowerblaze-linger (mod puzzle-audit-1130; killer560 2026-11-30: "Why are some shots not hitting blazers?").
     * In 5 of 42 kills on 11-30 Hypixel left a dead blaze's name label up 23-26 ticks; Auto Blaze took the label for a
     * live blaze, fired 2-3 more shots at it, then said "trying another spot" and warped. Here every dead blaze's label
     * stays 25 server ticks ({@code SimBlazePuzzle.lingerLabelsForTest}). The case proves a label outlived its blaze
     * (seen on the client: a Blaze label over a dying Blaze mob), then asks for no shot at a label whose blaze is dead (a spot given up on a live blaze is a plain miss, not judged)
     * and every kill in order. A mod before the fix shoots the dead blazes.
     */
    static final class BlazeLinger extends BlazeTimed {
        boolean lingerSeen;
        int anotherSpot;
        int deadShots;
        final java.util.Set<String> deadNames = new java.util.HashSet<>();

        private static void linger(ClientGameTestContext ctx, int ticks) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle",
                    "lingerLabelsForTest", new Class<?>[]{int.class}, new Object[]{ticks}));
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            linger(ctx, 25);
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            super.tick(ctx, t, solvedAt, container);
            // every stand whose blaze is dead: a shot at one of these is a shot at a dead blaze (names are unique: maxHp differs)
            List<String> names = ctx.computeOnClient(mc -> {
                List<String> out = new ArrayList<>();
                if (mc.level == null) return out;
                for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
                    if (e instanceof net.minecraft.world.entity.decoration.ArmorStand
                            && e.getName().getString().contains("Blaze")) {
                        // the label's OWN blaze is the nearest one: blazes sit 5 blocks apart, so a live blaze's label also
                        // lies inside a dying neighbor's box (acalpha-1202, 12-03: the last blaze's label read as dead)
                        net.minecraft.world.entity.monster.Blaze own = mc.level.getEntitiesOfClass(
                                net.minecraft.world.entity.monster.Blaze.class, e.getBoundingBox().inflate(0.8, 3.5, 0.8))
                                .stream().min(java.util.Comparator.comparingDouble(b -> b.distanceToSqr(e))).orElse(null);
                        if (own != null && own.isDeadOrDying()) {
                            out.add(e.getName().getString());
                        }
                    }
                }
                return out;
            });
            if (!names.isEmpty()) {
                lingerSeen = true;
                deadNames.addAll(names);
            }
        }

        @Override
        void line(int t, String l) {
            Matcher q = Pattern.compile("'([^']*)'").matcher(l);
            boolean atDead = q.find() && deadNames.contains(q.group(1));
            if (l.contains("trying another spot") && atDead) {
                anotherSpot++; // a spot given up on a LIVE blaze (a real miss) is not this case's business
            }
            if (l.contains("Blaze: shot at") && atDead) {
                deadShots++;
            }
            super.line(t, l);
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            linger(ctx, 0);
            List<String> bad = new ArrayList<>();
            if (!lingerSeen) {
                bad.add("no label outlived its blaze - nothing was tested");
            }
            if (anotherSpot > 0 || deadShots > 0) {
                bad.add(deadShots + " shot(s) at a dead blaze, " + anotherSpot + " \"trying another spot\" line(s) for one");
            }
            String rest = super.verdict(ctx, solvedAt);
            if (rest != null) {
                bad.add(rest);
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            return "linger seen " + lingerSeen + ", another-spot " + anotherSpot + "; " + super.summary();
        }
    }

    public static final class LowerBlazeLinger extends BlazeSpeedBase {
        public LowerBlazeLinger() {
            super("lowerblaze-linger", "Lower Blaze");
        }

        @Override
        int rotation() {
            return -1;
        }

        @Override
        SolveExtra extra() {
            return new BlazeLinger();
        }
    }

    /**
     * 93-solve-lowerblaze-restart (mod blazefail-1127pm, Auto Restart Failed Puzzles; killer560 2026-11-27: "if it fails a
     * puzzle on auto puzzle mode it should auto restart it" - "Yes, use the draft"). Lower Blaze with Auto Blaze and the
     * restart switch on; ten ticks into the watch the case kills the blaze due last itself
     * ({@code SimBlazePuzzle.killLastDueForTest}), so the sim fails the room and takes the chain away, as Hypixel does.
     * The mod must then use an Architect's First Draft by itself (PuzzleRestart's counter moves, its "used up" line is
     * logged, no draft is left), never say "Blaze: done" while the room is failed, and solve the new chain: ten kills,
     * each the blaze due, the puzzle complete. Kills before the reset are the case's own fail and are not judged.
     */
    static final class BlazeRestart extends BlazeTimed {
        private static final String RESTART = "com.killer560.hub.autopuzzles.PuzzleRestart";
        private static final String ARCHITECT = "com.killer560.hub.architect.ArchitectDraftConfig";
        int before = -1;
        boolean failSeen;
        boolean resetSeen;
        boolean doneWhileFailed;
        int resetTick = -1;
        boolean judged;
        /** What he sees (the held view, else his own look) just before the case's fail, and at the verdict. */
        float[] viewBefore;

        private static float[] view(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> {
                float yaw = (Float) ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewYaw");
                float pitch = (Float) ModUnderTest.staticCall("com.killer560.hub.util.ViewFreeze", "viewPitch");
                return Float.isNaN(yaw) ? new float[]{mc.player.getYRot(), mc.player.getXRot()} : new float[]{yaw, pitch};
            });
        }

        @Override
        boolean failExpected() {
            return true;
        }

        @Override
        void configure(Object auto, Object cheat) {
            ModUnderTest.set(ModUnderTest.config(ARCHITECT), "setAutoRestart", !judged);
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (t == 1) {
                before = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(RESTART, "restartsForTest"));
            }
            if (t == 10) {
                viewBefore = view(ctx);
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle",
                        "killLastDueForTest"));
            }
            super.tick(ctx, t, solvedAt, container);
        }

        @Override
        void line(int t, String l) {
            if (l.contains("Sim blaze puzzle: out-of-order kill in")) {
                failSeen = true;
            }
            if (!resetSeen) {
                if (l.contains("Restart: the draft was used up")) {
                    resetSeen = true;
                    resetTick = t;
                } else if (failSeen && l.contains("Blaze: done")) {
                    doneWhileFailed = true;
                }
                return; // before the reset: the case's own fail, not judged
            }
            super.line(t, l);
        }

        @Override
        boolean satisfied() {
            return resetSeen && super.satisfied();
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> bad = new ArrayList<>();
            int after = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(RESTART, "restartsForTest"));
            int drafts = ctx.computeOnClient(mc -> {
                int n = 0;
                for (int i = 0; i < mc.player.getInventory().getContainerSize(); i++) {
                    if (mc.player.getInventory().getItem(i).getHoverName().getString().contains("First Draft")) {
                        n += mc.player.getInventory().getItem(i).getCount();
                    }
                }
                return n;
            });
            judged = true;
            // The restart must not leave his screen somewhere new: what he sees once the room is solved again is what he
            // saw before the fail (the second solve takes its camera where he is looking, PuzzleRestart.takeKeepView).
            float[] viewAfter = view(ctx);
            if (viewBefore == null || Math.abs(net.minecraft.util.Mth.wrapDegrees(viewAfter[0] - viewBefore[0])) > 0.5f
                    || Math.abs(viewAfter[1] - viewBefore[1]) > 0.5f) {
                bad.add("his view after the re-solve is " + (viewBefore == null ? "unknown" : String.format(
                        java.util.Locale.ROOT, "%.1f/%.1f against %.1f/%.1f before the fail", viewAfter[0], viewAfter[1],
                        viewBefore[0], viewBefore[1])));
            }
            if (!failSeen) {
                bad.add("the sim never failed the room - the case's own out-of-order kill did not land, nothing was tested");
            }
            if (!resetSeen || after - before != 1) {
                bad.add("no restart: PuzzleRestart's counter went " + before + " -> " + after + ", its 'used up' line "
                        + (resetSeen ? "seen" : "never logged"));
            }
            if (drafts != 0) {
                bad.add(drafts + " Architect's First Draft(s) still in the inventory");
            }
            if (doneWhileFailed) {
                bad.add("Auto Blaze said done while the room was failed");
            }
            String rest = super.verdict(ctx, solvedAt);
            if (rest != null) {
                bad.add(rest);
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            return "fail seen " + failSeen + ", restarts " + before + " -> (see verdict), reset at t=" + resetTick
                    + ", done while failed " + doneWhileFailed + "; " + super.summary();
        }
    }

    public static final class LowerBlazeRestart extends BlazeSpeedBase {
        public LowerBlazeRestart() {
            super("lowerblaze-restart", "Lower Blaze");
        }

        @Override
        int rotation() {
            return -1;
        }

        @Override
        SolveExtra extra() {
            return new BlazeRestart();
        }
    }

    /**
     * 93-solve-{lower,higher}blaze-failx3[-autooff] (mod blazereset-1203; killer560 12-03: "I just tried failing a puzzle and it
     * didn't reset it for higher or lower blaze ... I failed it 2 or 3 times and now it doesn't show the solver for them
     * anymore"). The room is failed three times in a row. Auto Restart is ON for all three (plain), or OFF for the first fail
     * only (-autooff: the auto is off and the first fail is reset by hand, then the switch goes on): on origin the first fail
     * latched the room as failed, so the second and third were dropped without a word, no draft was used and the blazes
     * stayed gone. Every fail must move PuzzleRestart's counter (the first of -autooff must not), the room must read failed
     * to the mod before a reset, and after every reset the solver's RENDER list ({@code visibleCountForTest}) must hold the
     * blazes again.
     */
    abstract static class BlazeFailX3Base extends BlazeSpeedBase {
        private final String room;
        private final boolean handFirst;

        BlazeFailX3Base(String slug, String room, boolean handFirst) {
            super(slug, room);
            this.room = room;
            this.handFirst = handFirst;
        }

        @Override
        SolveExtra extra() {
            return new FailX3(room, handFirst);
        }
    }

    static final class FailX3 extends SolveExtra {
        private static final String RESTART = "com.killer560.hub.autopuzzles.PuzzleRestart";
        private static final String ARCHITECT = "com.killer560.hub.architect.ArchitectDraftConfig";
        private static final String ACTIVITY = "com.killer560.hub.autopuzzles.AutoPuzzleActivity";
        private static final String SOLVER = "com.killer560.hub.puzzlesolvers.BlazeSolverFeature";
        private final String room;
        private final boolean handFirst;
        private int round = 1;
        /** 0 fail now, 1 waiting for the restart (or the quiet of a switched-off one), 2 waiting for the render list. */
        private int phase;
        private int phaseAt;
        private int before = -1;
        private int doneAt = -1;
        private boolean judged;
        private final List<String> bad = new ArrayList<>();
        private final List<String> log = new ArrayList<>();

        FailX3(String room, boolean handFirst) {
            this.room = room;
            this.handFirst = handFirst;
        }

        private int restarts(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(RESTART, "restartsForTest"));
        }

        private int visible(ClientGameTestContext ctx) {
            try {
                return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SOLVER, "visibleCountForTest"));
            } catch (AssertionError | RuntimeException e) {
                return -2; // a jar without the hook
            }
        }

        private void restartSwitch(ClientGameTestContext ctx, boolean on) {
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(ARCHITECT), "setAutoRestart", on));
        }

        @Override
        boolean failExpected() {
            return true;
        }

        @Override
        boolean autoOff() {
            return handFirst;
        }

        @Override
        boolean endsWhenSatisfied() {
            return true;
        }

        @Override
        void configure(Object auto, Object cheat) {
            Object cfg = ModUnderTest.config(ARCHITECT);
            ModUnderTest.set(cfg, "setAutoGet", false);
            ModUnderTest.set(cfg, "setClickMessage", false);
            ModUnderTest.set(cfg, "setAutoRestart", !judged && !(handFirst && round == 1));
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (doneAt >= 0 || t < 10) {
                return;
            }
            if (phase == 0) {
                before = restarts(ctx);
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle",
                        "killLastDueForTest"));
                phase = 1;
                phaseAt = t;
            } else if (phase == 1) {
                boolean restartOn = !(handFirst && round == 1);
                if (restartOn ? restarts(ctx) > before : t - phaseAt >= 40) {
                    if (!restartOn) {
                        boolean failed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(ACTIVITY,
                                "failedByHim", new Class<?>[]{String.class}, new Object[]{room}));
                        if (restarts(ctx) != before || !failed) {
                            bad.add("round 1: with Auto Restart off the counter moved or the room did not read failed ("
                                    + restarts(ctx) + " vs " + before + ", failed " + failed + ") - nothing tested");
                        }
                        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimPuzzles",
                                "resetForPlayer"));
                        restartSwitch(ctx, true);
                    }
                    log.add("round " + round + " reset at t=" + t);
                    phase = 2;
                    phaseAt = t;
                } else if (t - phaseAt > 300) {
                    bad.add("round " + round + ": no restart in 15 s (counter " + before + " -> " + restarts(ctx)
                            + ") - the fail was dropped");
                    doneAt = t;
                }
            } else if (phase == 2) {
                int v = visible(ctx);
                if (v >= 1) {
                    if (t - phaseAt >= 12) {
                        next(t);
                    }
                } else if (t - phaseAt > 100) {
                    bad.add("round " + round + ": the solver draws " + v + " blazes 5 s after the reset (kill order "
                            + (v == -2 ? "hook missing" : "empty") + ")");
                    doneAt = t;
                } else {
                }
            }
        }

        private void next(int t) {
            if (round >= 3) {
                doneAt = t;
            } else {
                round++;
                phase = 0;
            }
        }

        @Override
        boolean satisfied() {
            return doneAt >= 0;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            judged = true;
            if (round < 3 || phase != 2 || doneAt < 0) {
                bad.add("only reached round " + round + " phase " + phase);
            }
            return bad.isEmpty() ? null : String.join("; ", bad);
        }

        @Override
        String summary() {
            return "three fails, restart counter +" + (handFirst ? "2 (first by hand)" : "3") + ": " + String.join(", ", log);
        }
    }

    /**
     * 93-solve-lowerblaze-failvolley (mod blaze-rest-1226): a volley shot just before a Blaze fail lands after the
     * Architect's First Draft reset the room and fails it again, before the client has seen the draft used up (200 ms of
     * latency holds that back). The second fail must restart the room again; the first fail told three times must count
     * once. A mod before the fix drops the second fail and the blazes never come back.
     */
    public static final class LowerBlazeFailVolley extends BlazeSpeedBase {
        public LowerBlazeFailVolley() {
            super("lowerblaze-failvolley", "Lower Blaze");
        }

        @Override
        SolveExtra extra() {
            return new FailVolley();
        }
    }

    static final class FailVolley extends SolveExtra {
        private static final String BLAZE = "com.killer560.hub.roomsim.puzzles.SimBlazePuzzle";
        /** 0 fail, 1 waiting for the server's reset, 2 waiting for the second restart and the solver. */
        private int phase;
        private int phaseAt;
        private int before;
        private long mark;
        private boolean told;
        private boolean wiped;
        private int doneAt = -1;
        private String bad;
        private String seen = "";

        private static int restarts(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(FailX3.RESTART, "restartsForTest"));
        }

        private static void kill(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(BLAZE, "killLastDueForTest"));
        }

        @Override
        boolean failExpected() {
            return true;
        }

        @Override
        boolean endsWhenSatisfied() {
            return true;
        }

        @Override
        void configure(Object auto, Object cheat) {
            Object cfg = ModUnderTest.config(FailX3.ARCHITECT);
            ModUnderTest.set(cfg, "setAutoGet", false);
            ModUnderTest.set(cfg, "setClickMessage", false);
            ModUnderTest.set(cfg, "setAutoRestart", doneAt < 0);
        }

        private void end(ClientGameTestContext ctx, int t, String why) {
            bad = why;
            doneAt = t;
            ctx.runOnClient(mc -> Latency.remove());
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            if (doneAt >= 0 || t < 10) {
                return;
            }
            int blazes = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(BLAZE, "spawnedCount"));
            if (phase == 0) {
                before = restarts(ctx);
                mark = LogTap.mark();
                ctx.runOnClient(mc -> Latency.install(200));
                kill(ctx);
                phase = 1;
                phaseAt = t;
            } else if (phase == 1) {
                boolean pending = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FailX3.RESTART, "pending",
                        new Class<?>[]{String.class}, new Object[]{"Lower Blaze"}));
                if (pending && !told) {
                    told = true; // the same fail, told twice more in the tick he first hears it
                    ctx.runOnClient(mc -> {
                        for (int i = 0; i < 2; i++) {
                            ModUnderTest.staticCall(FailX3.ACTIVITY, "simFailed", new Class<?>[]{String.class},
                                    new Object[]{"Lower Blaze"});
                        }
                    });
                }
                wiped |= blazes == 0;
                if (wiped && blazes >= 10) {
                    if (restarts(ctx) != before || !pending) {
                        end(ctx, t, "the client had finished its restart when the server's reset was seen - nothing tested");
                        return;
                    }
                    kill(ctx); // the volley from before the fail lands now
                    phase = 2;
                    phaseAt = t;
                } else if (t - phaseAt > 300) {
                    end(ctx, t, "no reset in 15 s after the first fail");
                }
            } else {
                int v = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(FailX3.SOLVER, "visibleCountForTest"));
                if (restarts(ctx) >= before + 2 && v >= 1) {
                    long fails = LogTap.since(mark).stream().filter(l -> l.contains("he failed the puzzle in")).count();
                    seen = "two restarts, " + fails + " fails counted, the solver draws " + v + " after " + (t - phaseAt) + " ticks";
                    end(ctx, t, fails == 2 ? null : "the two fails were counted " + fails + " times");
                } else if (t - phaseAt > 200) {
                    end(ctx, t, "10 s after the second fail: " + (restarts(ctx) - before) + " restart(s), want 2, and the solver"
                            + " draws " + v + " blazes - the second fail was dropped");
                }
            }
        }

        @Override
        boolean satisfied() {
            return doneAt >= 0;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            ctx.runOnClient(mc -> Latency.remove());
            if (doneAt < 0) {
                return "only reached phase " + phase;
            }
            return bad;
        }

        @Override
        String summary() {
            return seen;
        }
    }

    public static final class LowerBlazeFailX3 extends BlazeFailX3Base {
        public LowerBlazeFailX3() {
            super("lowerblaze-failx3", "Lower Blaze", false);
        }
    }

    public static final class LowerBlazeFailX3AutoOff extends BlazeFailX3Base {
        public LowerBlazeFailX3AutoOff() {
            super("lowerblaze-failx3-autooff", "Lower Blaze", true);
        }
    }

    public static final class HigherBlazeFailX3 extends BlazeFailX3Base {
        public HigherBlazeFailX3() {
            super("higherblaze-failx3", "Higher Blaze", false);
        }
    }

    public static final class HigherBlazeFailX3AutoOff extends BlazeFailX3Base {
        public HigherBlazeFailX3AutoOff() {
            super("higherblaze-failx3-autooff", "Higher Blaze", true);
        }
    }

    public static final class HigherBlazeSpeed extends BlazeSpeedBase {
        public HigherBlazeSpeed() {
            super("higherblaze-speed", "Higher Blaze");
        }
    }
}
