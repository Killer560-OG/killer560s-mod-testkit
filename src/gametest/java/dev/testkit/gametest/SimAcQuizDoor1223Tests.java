package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Auto Clear run on its own on killer560's 2:50 PM floor of 2026-12-23 ({@link RushFloors1223#QUIZ}), where it stood 420
 * ticks at the Quiz's answer spot with a Wither Key in hand and the wither door 5 ticks away.
 * <ul>
 *   <li>{@code 1223-sim-quizgap-door}: Quiz First, every room on this side of the wither door done, one key in hand. In a
 *   countdown it opens the door, clears the room behind it, and still answers all three questions.</li>
 *   <li>{@code 1223-sim-quizgap-keygone}: the same, the key gone while he is on his way to the door (a teammate used it).
 *   He is back at the Quiz for the answer instead of standing at the door.</li>
 *   <li>{@code 1223-sim-crypt-noweapon}: a Superboom but no Crypt Weapon in the hotbar. The crypt it opens is killed with
 *   the Clear Weapon and the run ends by itself; a run stopped during such a hunt leaves the next one on the Clear
 *   Weapon.</li>
 * </ul>
 */
public class SimAcQuizDoor1223Tests implements FabricClientGameTest {
    private static final String DOOR = "1223-sim-quizgap-door";
    private static final String KEYGONE = "1223-sim-quizgap-keygone";
    private static final String CRYPT = "1223-sim-crypt-noweapon";
    private static final String AUTO = "autoclear.AutoClearFeature";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String AP = "autopuzzles.AutoPuzzlesConfig";
    private static final String AR = "autoroutes.AutoRoutesConfig";
    /** The wither doors on the way to the Quiz, open from the start, and the door next to the Quiz's own neighbor that is
     *  made a shut wither door: Steps is behind it. */
    private static final int[] OPEN = {83, 61, 37};
    private static final int SHUT = 5;
    private static final String BEHIND = "Steps";
    private static final String ATLAS = "Atlas";
    /** Later than this after its question opened is not "back for the answer": a gap may cost 100 ticks by its estimate. */
    private static final int LATE = 200;
    private static final Pattern ANSWERED = Pattern.compile("Sim quiz: question (\\d) answered at server tick (\\d+) \\(open from (\\d+)");
    private static final Pattern CLEARED = Pattern.compile("\\[Sim\\] room cleared: (.+?) \\(");
    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : new String[]{DOOR, KEYGONE, CRYPT}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        if (!Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "Auto Clear is cheat build only"));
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
            ctx.runOnClient(mc -> settings(!name.equals(CRYPT), back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> RushFloors1223.code(RushFloors1223.QUIZ,
                    Map.of("Three Weirdos", "Ice Fill"))));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return;
            }
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            if (name.equals(CRYPT)) {
                crypt(ctx, bad, facts);
            } else {
                quiz(ctx, name.equals(KEYGONE), bad, facts);
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            ctx.runOnClient(mc -> {
                try {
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

    private static void settings(boolean quiz, Deque<AutoCloseable> back) {
        if (quiz) {
            // Before the world opens, the login tells the server: a door reads as shut only from a chunk the client has.
            var render = Minecraft.getInstance().options.renderDistance();
            int was = render.get();
            render.set(16);
            back.push(() -> render.set(was));
        }
        back.push(Mod.with("autosecret.AutoSecretConfig", "AutoEnable", false));
        back.push(Mod.with("autosecret.AutoSecretConfig", "QuizFirst", quiz));
        back.push(Mod.with(AC, "Enabled", true));
        back.push(Mod.with(AC, "PickUpKeys", true));
        back.push(Mod.with(AP, "AutoPuzzlesMasterEnabled", quiz));
        back.push(Mod.with(AP, "EtherwarpReposition", true));
        back.push(Mod.with(AP, "AutoPuzzlePathingEnabled", true));
        back.push(Mod.with(AP, "AutoQuizEnabled", quiz));
        back.push(Mod.with(AP, "AutoIceFillEnabled", false));
        back.push(Mod.with("puzzlesolvers.QuizSolverConfig", "Enabled", true));
        back.push(Mod.with(AR, "CryptWeapon", Mod.enumValue(AR + "$CryptWeapon", "HYPERION")));
    }

    /** Every mob room but {@code rooms} reads as cleared. */
    private static void leaveOnly(ClientGameTestContext ctx, Set<String> rooms) {
        List<String> done = SimAutoClearTests.floor(ctx).stream()
                .filter(r -> r.mob() && !r.cleared() && !rooms.contains(r.name())).map(SimAutoClearTests.Room::name).toList();
        ctx.runOnClient(mc -> done.forEach(n -> Mod.staticCall("roomsim.SimRoomState", "markCleared", n)));
    }

    private static void drawKeys(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
    }

    private static boolean locked(ClientGameTestContext ctx, int door) {
        return ctx.computeOnClient(mc -> (Boolean) Mod.call(Mod.staticCall("livemap.DungeonLayout", "capture"), "isLocked", door));
    }

    /** Doors that do not stand as the two Quiz rows want them: one of {@link #OPEN} still shut, {@link #SHUT} not shut. */
    private static List<Integer> wrongDoors(ClientGameTestContext ctx) {
        List<Integer> out = new ArrayList<>();
        for (int door : OPEN) {
            if (locked(ctx, door)) {
                out.add(door);
            }
        }
        if (!locked(ctx, SHUT)) {
            out.add(SHUT);
        }
        return out;
    }

    private static void quiz(ClientGameTestContext ctx, boolean keyGone, List<String> bad, List<String> facts) {
        ctx.runOnClient(mc -> {
            for (int door : OPEN) {
                Mod.staticCall("roomsim.SimDoors", "openDoorAtCell", mc, door);
            }
            Mod.staticCall("roomsim.SimDoors", "makeWitherDoor", mc, SHUT);
        });
        leaveOnly(ctx, Set.of(BEHIND));
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimKeys", "drop", mc, mc.player.position(), false));
        ctx.waitTicks(40);
        drawKeys(ctx);
        ctx.waitTicks(20);
        for (int i = 0; i < 400 && !wrongDoors(ctx).isEmpty(); i++) {
            ctx.waitTicks(1);
        }
        int keys = ctx.computeOnClient(mc -> (Integer) Mod.staticCall("doorkeys.DungeonKeys", "witherKeys"));
        List<Integer> wrong = wrongDoors(ctx);
        if (keys != 1 || !wrong.isEmpty()) {
            String there = ctx.computeOnClient(mc -> {
                BlockPos at = SimKeyDoorTests.doorBlock(SHUT);
                return mc.level.getBlockState(at) + (mc.level.isLoaded(at) ? "" : ", its chunk not loaded");
            });
            bad.add("setup: want one key, wither door " + SHUT + " shut and " + Arrays.toString(OPEN) + " open, got " + keys
                    + " key(s), wrong door(s) " + wrong + " (at " + SHUT + ": " + there + ")");
            return;
        }
        List<String> late = new ArrayList<>();
        List<String> gaps = new ArrayList<>();
        List<String> cleared = new ArrayList<>();
        int worst = 0;
        int gapAt = -1;
        int goneAt = -1;
        int backAt = -1;
        int clearedAt = -1;
        int atDoor = 0;
        int doneAt = -1;
        long seen = LogTap.mark();
        ctx.runOnClient(mc -> Mod.staticCall(AUTO, "start"));
        int t = 0;
        // QuizState is done on the press, a tick or more before the sim says the last answer arrived: wait for that line.
        for (; t < 2400 && (doneAt < 0 || late.size() < 3 && t < doneAt + 60); t++) {
            ctx.waitTicks(1);
            if (t % 20 == 0) {
                drawKeys(ctx);
            }
            long upTo = LogTap.mark();
            for (String l : LogTap.between(seen, upTo)) {
                Matcher a = ANSWERED.matcher(l);
                Matcher c = CLEARED.matcher(l);
                if (l.contains("[AutoClear] Quiz countdown (")) {
                    gaps.add(l.replaceAll("^.*\\[AutoClear\\] Quiz countdown ", "") + " at " + t);
                    if (gapAt < 0 && l.contains("clearing " + BEHIND + " meanwhile (through wither door " + SHUT + ",")) {
                        gapAt = t;
                    }
                } else if (keyGone && goneAt < 0 && l.contains("[AutoClear] trip to wither door " + SHUT + " ")) {
                    goneAt = t;   // under way: before it he would not leave the Quiz, at the door a click may be out
                    ctx.runOnClient(mc -> Mod.setField("roomsim.SimKeys", "witherKeys", 0));
                    drawKeys(ctx);
                } else if (goneAt >= 0 && backAt < 0 && l.contains("[AutoClear] trip to the Quiz's answer spot")) {
                    backAt = t;
                } else if (a.find()) {
                    int by = Integer.parseInt(a.group(2)) - Integer.parseInt(a.group(3));
                    late.add(a.group(1) + ": " + by);
                    worst = Math.max(worst, by);
                } else if (c.find()) {
                    cleared.add(c.group(1));
                    clearedAt = c.group(1).equals(BEHIND) ? t : clearedAt;
                }
            }
            seen = upTo;
            atDoor += ctx.computeOnClient(mc -> String.valueOf(Mod.staticCall(AUTO, "hudAction")).contains("no key")) ? 1 : 0;
            if (doneAt < 0 && ctx.computeOnClient(mc -> (Boolean) Mod.staticCall("puzzlesolvers.QuizState", "done"))) {
                doneAt = t;
            }
        }
        int idle = ctx.computeOnClient(mc -> (Integer) Mod.staticCall(AUTO, "quizIdleTicks"));
        facts.add("over at " + t + "; ticks each answer came after its question opened: " + late + "; stood at the Quiz " + idle
                + " ticks; cleared " + cleared + " (" + BEHIND + " at " + clearedAt + "); gaps " + gaps);
        if (late.size() != 3 || worst > LATE) {
            bad.add("want all three questions answered, each within " + LATE + " ticks of its opening");
        }
        if (gapAt < 0) {
            bad.add("no countdown was used for the room behind wither door " + SHUT + " with its key in hand");
        } else if (keyGone) {
            facts.add("key gone at " + goneAt + ", back to the Quiz from " + backAt + ", " + atDoor + " ticks at the door without one");
            if (backAt < 0 || backAt - goneAt > 60 || atDoor > 20 || !locked(ctx, SHUT) || clearedAt >= 0) {
                bad.add("want him on his way back to the Quiz within 60 ticks of losing the key, the door still shut");
            }
        } else if (clearedAt < 0 || locked(ctx, SHUT)) {
            bad.add("want the door open and " + BEHIND + " cleared before the last answer");
        }
    }

    private static void crypt(ClientGameTestContext ctx, List<String> bad, List<String> facts) {
        SimAutoClearTests.setSlot(ctx, 2, "SUPERBOOM_TNT");
        leaveOnly(ctx, Set.of(ATLAS));
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            Mod.staticCall(AUTO, "princeReset");
            Mod.staticCall(AUTO, "start");
        });
        int t = 0;
        while (t < 1200 && ctx.computeOnClient(mc -> (Boolean) Mod.field(AUTO, "running"))) {
            ctx.waitTicks(1);
            t++;
        }
        List<String> log = LogTap.since(mark);
        boolean opened = log.stream().anyMatch(l -> l.contains("[AutoClear] Prince: tomb at ") && l.contains(" opened ("));
        boolean killed = log.stream().anyMatch(l -> l.contains("[AutoClear] Prince: killed or gone"))
                && ctx.computeOnClient(mc -> ((List<?>) Mod.staticCall("autoroutes.CryptMobs", "cryptNear", mc, mc.player, 64.0)).isEmpty());
        String end = log.stream().filter(l -> l.contains("[AutoClear] done: ") || l.contains("[AutoClear] stopped: "))
                .map(l -> l.replaceAll("^.*\\[AutoClear\\] ", "")).findFirst().orElse("never ended");
        facts.add("crypt opened " + opened + ", its mob killed " + killed + ", over at " + t + ": " + end);
        if (!opened) {
            bad.add("no crypt was opened: nothing was tested");
        } else if (!killed || !end.startsWith("done: ")) {
            bad.add("want the crypt's mob killed with the Clear Weapon and the run ended by itself");
        }
        // A run stopped in the middle of such a hunt, then the next one with the Crypt Weapon back in the hotbar.
        SimAutoClearTests.setSlot(ctx, 3, "HYPERION");
        ctx.waitTicks(10);
        String weapon = ctx.computeOnClient(mc -> {
            Mod.setField(AUTO, "princeHunt", true);
            Mod.staticCall(AUTO, "start");
            return String.valueOf(Mod.staticCall(AUTO, "weaponNow"));
        });
        facts.add("the run after a stopped hunt starts on " + weapon);
        if (!weapon.equals("SPIRIT_SCEPTRE")) {
            bad.add("want the next run on the Clear Weapon");
        }
    }
}
