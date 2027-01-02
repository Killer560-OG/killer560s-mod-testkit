package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

/**
 * clear-end-greenroom-1227 (killer560, 2026-12-27: "look at Bridges. It just got crushed. So once it gets everything
 * possible, have it go back to Green Room. And hide there."). A sim floor with every room cleared, every secret found and
 * the blood door open, him standing in Bridges: Dungeons Autopilot (Solo) has nothing left it can reach. It must leave
 * Bridges before a trap could hit him (his first hit came 2 s after the stop), end in the Entrance and stay; his movement
 * key ends the trip for good; with no mana it walks out of Bridges first. The sim has no crusher: the time out of the room
 * is what is asserted.
 */
public class SimGreenRoom1227Tests implements FabricClientGameTest {

    private static final String END = "1227-sim-greenroom-end";
    private static final String KEY = "1227-sim-greenroom-key";
    private static final String NOMANA = "1227-sim-greenroom-nomana";
    private static final String HIDE = "com.killer560.hub.autosecret.HideWhenLow";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String OVER = "the run is over";
    /** The first trap hit of his run came 2 s after the Autopilot stopped. */
    private static final int OUT_TICKS = 40;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : new String[]{END, KEY, NOMANA}) {
            if (!Scenario.skip(name)) {
                one(ctx, name);
            }
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(name, "Dungeons Autopilot is cheat-only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        Report.caseStarted(name);
        List<String> failures = new ArrayList<>();
        StringBuilder facts = new StringBuilder();
        String before = System.getProperty("testkit.mobfloorCode");
        System.setProperty("testkit.mobfloorCode", SimTttGaps1129Tests.FIXED_FLOOR);
        try {
            SimAutoSecretTests.writeRoutes(ctx, Map.of());
            List<String> problems = new ArrayList<>();
            SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
            if (ctx.computeOnClient(mc -> mc.level == null)) {
                failures.add("the floor did not load: " + problems);
            } else {
                body(ctx, name, failures, facts);
            }
        } catch (Throwable t) {
            failures.add("threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.runOnClient(mc -> {
                ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"test over", true});
            });
            if (before == null) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", before);
            }
            ctx.waitTicks(2);
            SimMobFloorTests.leave(ctx);
            String text = String.join("; ", failures) + (failures.isEmpty() ? "" : " | ") + facts;
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(name);
        }
    }

    private static void body(ClientGameTestContext ctx, String name, List<String> failures, StringBuilder facts) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "BAT_WAND", "DUNGEONBREAKER", "SUPERBOOM_TNT", "ENDER_PEARL");
        Vec3 bridges = null;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.name().equals("Bridges")) {
                bridges = new Vec3(r.x(), 70, r.z());
            }
            if (r.mob() || r.name().equals("New Trap")) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                        new Class<?>[]{String.class}, new Object[]{r.name()}));
            }
        }
        if (bridges == null) {
            failures.add("this floor shows no Bridges");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_SCORE, "creditRoomSecrets", new Class<?>[]{String.class, int.class},
                new Object[]{"test", ModUnderTest.staticCall(SIM_SCORE, "secretsTotal")}));
        // Opened with two chunks of view, so a far door (the blood door) is answered by the sim's record, not its blocks.
        int view = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        int doors;
        try {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(2));
            ctx.waitTicks(20);
            doors = openDoors(ctx);
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(view));
        }
        facts.append(doors).append(" door(s) opened; ");
        int gx = (int) Math.round((bridges.x + 185) / 32.0);
        int gz = (int) Math.round((bridges.z + 185) / 32.0);
        String in = null;
        for (int[] d : new int[][]{{0, 0}, {-9, -9}, {9, -9}, {-9, 9}, {9, 9}, {-5, 0}, {0, -5}}) {
            if (!"Bridges".equals(in)) {
                SimTrapRoutes1121Tests.standOnTile(ctx, gx, gz, d[0], d[1]);
                in = SimTrapRoutes1121Tests.liveRoomName(ctx);
            }
        }
        if (!"Bridges".equals(in)) {
            failures.add("he stands in " + in + ", not in Bridges (tile " + gx + "," + gz + ")");
            return;
        }
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "SOLO");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            for (String off : new String[]{"setBloodFirst", "setDoPuzzles", "setQuizFirst", "setIceFillFirst",
                    "setInstaClear", "setAutoCrypt"}) {
                ModUnderTest.set(as, off, false);
            }
            ModUnderTest.set(as, "setChatFeedback", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        if (name.equals(NOMANA)) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(HIDE, "testNoMana"));
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        int t = 0;
        while (t < 600 && !logged(mark, OVER)) {
            ctx.waitTicks(1);
            t++;
            if (t > 20 && !running(ctx) && !on(ctx)) {
                break;
            }
        }
        if (!logged(mark, OVER)) {
            failures.add("no trip to the green room: the run ended \"" + reason(ctx) + "\" in "
                    + SimTrapRoutes1121Tests.liveRoomName(ctx));
            return;
        }
        if (name.equals(KEY)) {
            ctx.getInput().holdKey(o -> o.keyUp);
            ctx.waitTicks(3);
            ctx.getInput().releaseKey(o -> o.keyUp);
            ctx.waitTicks(20);
            Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
            ctx.waitTicks(100);
            double moved = ctx.computeOnClient(mc -> mc.player.position().distanceTo(at));
            String room = SimTrapRoutes1121Tests.liveRoomName(ctx);
            facts.append("after his key: \"").append(reason(ctx)).append("\", in ").append(room).append(", moved ")
                    .append(String.format("%.1f", moved)).append(" in the 100 ticks after");
            if (running(ctx) || on(ctx) || !reason(ctx).startsWith("you pressed")) {
                failures.add("his key did not end the run and the switch");
            }
            if (moved > 1 || "Entrance".equals(room)) {
                failures.add("the trip went on after his key");
            }
            return;
        }
        int out = 0;
        while (out < 200 && "Bridges".equals(SimTrapRoutes1121Tests.liveRoomName(ctx))) {
            ctx.waitTicks(1);
            out++;
        }
        for (t = 0; t < 600 && (running(ctx) || on(ctx)); t += 5) {
            ctx.waitTicks(5);
        }
        String room = SimTrapRoutes1121Tests.liveRoomName(ctx);
        String reason = reason(ctx);
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        ctx.waitTicks(80);
        double moved = ctx.computeOnClient(mc -> mc.player.position().distanceTo(at));
        facts.append("out of Bridges in ").append(out).append(" tick(s), ended in ").append(room).append(": \"").append(reason)
                .append("\", moved ").append(String.format("%.1f", moved)).append(" after");
        if (name.equals(END) && out > OUT_TICKS) {
            failures.add("still in Bridges " + out + " ticks after the run was over (limit " + OUT_TICKS + ")");
        }
        if (name.equals(NOMANA) && !logged(mark, "mana is short - walking")) {
            failures.add("with no mana it did not walk out of Bridges first");
        }
        if (!"Entrance".equals(room)) {
            failures.add("it ended in " + room + ", not the Entrance");
        }
        if (running(ctx) || on(ctx)) {
            failures.add("the run or the switch is still on 30 s later");
        }
        if (!reason.contains("nothing left it can reach") || !reason.contains("in the green room")) {
            failures.add("stop reason \"" + reason + "\"");
        }
        if (moved > 0.5) {
            failures.add("he did not stay in the green room (moved " + moved + ")");
        }
    }

    /** Every wither and blood door open, as at the end of his run: the way to the Entrance is clear. Through the sim's own
     *  door code, which tells the map too: a door only set to air stays shut on the map until its chunk is near him. */
    static int openDoors(ClientGameTestContext ctx) {
        List<Integer> doors = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            List<Integer> out = new ArrayList<>();
            for (int idx = 0; idx < 121; idx++) {
                if ((Boolean) ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "isDoorCell",
                        new Class<?>[]{int.class}, new Object[]{idx}) && (Integer) ModUnderTest.call(layout, "doorType",
                        new Class<?>[]{int.class}, new Object[]{idx}) % 4 >= 2) {
                    out.add(idx);
                }
            }
            return out;
        });
        ctx.runOnClient(mc -> {
            for (int idx : doors) {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimDoors", "openDoorAtCell",
                        new Class<?>[]{net.minecraft.client.Minecraft.class, int.class}, new Object[]{mc, idx});
            }
        });
        ctx.waitTicks(ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimDoors", "openDelayTicks")) + 5);
        List<Integer> shut = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            return doors.stream().filter(idx -> (Boolean) ModUnderTest.call(layout, "isLocked",
                    new Class<?>[]{int.class}, new Object[]{idx})).toList();
        });
        if (!shut.isEmpty()) {
            throw new AssertionError("the map still shows door cell(s) " + shut + " locked after they were opened");
        }
        return doors.size();
    }

    private static boolean logged(long mark, String part) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(part));
    }

    private static boolean running(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"));
    }

    private static boolean on(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(PILOT, "isOn"));
    }

    private static String reason(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> String.valueOf(ModUnderTest.staticCall(AS, "lastStopReason")));
    }
}
