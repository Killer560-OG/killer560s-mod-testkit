package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Key rooms the map shows as discovered (mod keyroom-walkin-1228). His recordings: Hypixel's map shows the room behind a
 * wither door 0 to 11 ticks after the server's "opened a WITHER door!" line (1,038 of 1,038 opens), and none of 1,391 warps
 * into a key room the map showed insta cleared it.
 * <ul>
 *   <li><b>1228-sim-ac-keyroom-shown</b>: his 12-25 floor, Blood Rush (Clear) to the Blood door. Every key room behind a
 *       wither door is warped into, none is walked into, and none loses its key.</li>
 *   <li><b>1228-sim-ac-keyroom-shownwalk</b>: the map shows the room while he walks toward its door: the walk ends there.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcKeyRoomShown1228Tests implements FabricClientGameTest {
    private static final String RUSH = "1228-sim-ac-keyroom-shown";
    private static final String WALK = "1228-sim-ac-keyroom-shownwalk";
    private static final String AS = "autosecret.AutoSecretConfig";
    private static final String AC = "autoclear.AutoClearConfig";
    private static final String DA = "autosecret.DungeonsAutopilot";
    private static final int PING_MS = 80;
    private static final int RUSH_TICKS = 1200;
    private static final Pattern DOOR_IN = Pattern.compile("Sim key room: the wither door into (.+?) clicked after");
    private static final Pattern WARPED = Pattern.compile("Sim key room: (.+?) entered by a teleport of .* but it was discovered");
    private static final Pattern WALKED = Pattern.compile("\\[AutoClear\\] key room: walking into (.+?) from ");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimKeyRoomTests.runShown(ctx, WALK);
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(RUSH)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(RUSH, "Dungeons Autopilot is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(RUSH, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        List<String> bad = new ArrayList<>();
        String facts = rush(ctx, bad);
        System.out.println("[" + RUSH + "] " + (bad.isEmpty() ? "PASS" : "FAIL - " + String.join("; ", bad)) + " - " + facts);
        if (!bad.isEmpty()) {
            throw new AssertionError(bad.size() + " problem(s): " + String.join("; ", bad));
        }
    }

    private static String rush(ClientGameTestContext ctx, List<String> bad) {
        Deque<AutoCloseable> back = new ArrayDeque<>();
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        List<String> doorsIn = new ArrayList<>();
        List<String> warped = new ArrayList<>();
        List<String> walked = new ArrayList<>();
        int openedAt = -1;
        try {
            ctx.runOnClient(mc -> settings(back));
            System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc ->
                    RushFloors1223.code(RushFloors1223.QUIZ_KEYS, Map.of())));
            List<String> built = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, built, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                bad.add("the floor did not load: " + built);
                return "no floor";
            }
            SimAutoClearTests.setSlot(ctx, 3, "HYPERION");
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
            ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.SimRun", "hasStarted"), 600);
            ctx.waitTicks(20);
            ctx.runOnClient(mc -> Latency.install(PING_MS));
            ctx.waitTicks(20);
            long seen = LogTap.mark();
            ctx.runOnClient(mc -> Mod.staticCall(DA, "setOn", true));
            for (int t = 0; t < RUSH_TICKS && openedAt < 0; t++) {
                ctx.waitTicks(1);
                if (t % 20 == 0) {
                    ctx.runOnClient(mc -> SimAcBloodFirst1118Tests.drawKeys(mc.getSingleplayerServer()));
                }
                long upTo = LogTap.mark();
                for (String l : LogTap.between(seen, upTo)) {
                    find(DOOR_IN, l, doorsIn);
                    find(WARPED, l, warped);
                    find(WALKED, l, walked);
                    if (l.contains("Sim key room: ") && l.contains("insta cleared")) {
                        bad.add("a key room was insta cleared: " + l);
                    }
                    if (l.contains("The BLOOD DOOR has been opened!")) {
                        openedAt = t;
                    }
                }
                seen = upTo;
            }
        } finally {
            ctx.runOnClient(mc -> {
                Latency.remove();
                try {
                    Mod.staticCall(DA, "setOn", false);
                } finally {
                    SimAcRushFirst1223Tests.putBack(back);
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
        }
        if (openedAt < 0) {
            bad.add("the Blood door never opened in " + RUSH_TICKS + " ticks");
        }
        if (doorsIn.size() < 2) {
            bad.add("the premise failed - only " + doorsIn.size() + " key room(s) behind a wither door he opened");
        }
        for (String room : doorsIn) {
            if (walked.contains(room)) {
                bad.add(room + " was walked into although the map showed it");
            } else if (!warped.contains(room)) {
                bad.add(room + " was not entered by a warp");
            }
        }
        return "Blood door open at tick " + openedAt + "; key rooms behind his doors " + doorsIn + ", warped into " + warped
                + ", walked into " + walked;
    }

    private static void find(Pattern p, String line, List<String> into) {
        Matcher m = p.matcher(line);
        if (m.find() && !into.contains(m.group(1))) {
            into.add(m.group(1));
        }
    }

    private static void settings(Deque<AutoCloseable> back) {
        back.push(Mod.with(AS, "AutoEnable", false));
        back.push(Mod.with(AS, "Mode", Mod.enumValue(AS + "$Mode", "SECRET_THEN_CLEAR")));
        back.push(Mod.with(AS, "BloodRush", Mod.enumValue(AS + "$BloodRush", "CLEAR")));
        back.push(Mod.with(AS, "DisableAfterBloodRush", true));
        back.push(Mod.with(AS, "ClearBeforeSecret", false));
        back.push(Mod.with(AS, "DoPuzzles", false));
        back.push(Mod.with(AC, "Enabled", true));
        back.push(Mod.with(AC, "PickUpKeys", true));
        back.push(Mod.with(AC, "ClearYellowRoom", false));
        back.push(Mod.with("autopuzzles.AutoPuzzlesConfig", "AutoPuzzlesMasterEnabled", false));
    }
}
