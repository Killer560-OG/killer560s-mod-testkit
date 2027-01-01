package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

/**
 * party-end-safe-1231: a finished PARTY run that ends where a crusher reaches him warps to the nearest spot clear of it
 * and stays; one that ends on a safe spot does nothing. -solo: the green-room trip leaves the same spot. -nomana: with no
 * mana it walks clear.
 */
public class SimPartySafe1231Tests implements FabricClientGameTest {

    private static final String CRUSHER = "1231-sim-partysafe-crusher";
    private static final String STAY = "1231-sim-partysafe-stay";
    private static final String SOLO = "1231-sim-partysafe-solo";
    private static final String NOMANA = "1231-sim-partysafe-nomana";
    private static final String HIDE = "com.killer560.hub.autosecret.HideWhenLow";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String FIELD = "com.killer560.hub.crushers.CrusherField";
    private static final String HIT = "The Crusher hit you for";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : new String[]{CRUSHER, STAY, SOLO, NOMANA}) {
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
        facts.append(SimGreenRoom1227Tests.openDoors(ctx)).append(" door(s) opened; ");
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
            failures.add("he stands in " + in + ", not in Bridges");
            return;
        }
        ctx.waitTicks(40);
        Vec3 safeSpot = ctx.computeOnClient(mc -> mc.player.position());
        setUp(ctx, "PARTY");
        // A first run: it may travel to a door the map has not yet seen open. The run judged ends where he is put.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        ctx.waitTicks(20);
        for (int t = 0; t < 1200 && (running(ctx) || on(ctx)); t += 5) {
            ctx.waitTicks(5);
        }
        if (running(ctx) || on(ctx)) {
            failures.add("set-up: the first run did not end");
            return;
        }
        boolean party = !name.equals(SOLO);
        setUp(ctx, party ? "PARTY" : "SOLO");
        Vec3 spot = name.equals(STAY) ? safeSpot : crusherSpot(ctx);
        if (spot == null) {
            failures.add("set-up: Bridges has no placed crusher");
            return;
        }
        facts.append("put on ").append(BlockPos.containing(spot).toShortString()).append("; ");
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                .getPlayers().get(0).teleportTo(spot.x, spot.y, spot.z)));
        ctx.waitTicks(20);
        if (inSweep(ctx) == name.equals(STAY)) {
            failures.add("set-up: in a sweep " + inSweep(ctx));
            return;
        }
        if (name.equals(NOMANA)) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(HIDE, "testNoMana"));
        }
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        int out = -1;
        long safeMark = 0;
        for (int t = 1; t <= 300; t++) {
            ctx.waitTicks(1);
            if (out < 0 && !inSweep(ctx)) {
                out = t;
                safeMark = LogTap.mark();
            }
        }
        String room = SimTrapRoutes1121Tests.liveRoomName(ctx);
        Vec3 at = ctx.computeOnClient(mc -> mc.player.position());
        String reason = reason(ctx);
        long hits = LogTap.since(mark).stream().filter(l -> l.contains(HIT)).count();
        long uses = LogTap.since(mark).stream().filter(l -> l.contains("[RightClick] use seq")).count();
        facts.append(String.format("out of the sweep at tick %d, %d hit(s), %d use(s), ended in %s %.1f away: \"%s\"",
                out, hits, uses, room, at.distanceTo(start), reason));
        if (!reason.contains("nothing left it can reach")) {
            failures.add("the run did not end as finished: \"" + reason + "\"");
        }
        if (running(ctx) || on(ctx)) {
            failures.add("the run or the switch is still on 15 s later");
        }
        if (name.equals(STAY)) {
            if (at.distanceTo(start) > 0.5 || uses > 0 || logged(mark, "the run is over")) {
                failures.add("something was done at the end on a safe spot");
            }
            return;
        }
        if (out < 0 || out > 60 || inSweep(ctx)) {
            failures.add("still in a crusher's sweep (out at tick " + out + ")");
        } else if (LogTap.since(safeMark).stream().anyMatch(l -> l.contains(HIT))) {
            failures.add("hit after leaving the sweep");
        }
        if (party && (!"Bridges".equals(room) && !name.equals(NOMANA) || at.distanceTo(start) > 24)) {
            failures.add("dragged away: " + room);
        }
        if (name.equals(SOLO) && !"Entrance".equals(room)) {
            failures.add("Solo ended in " + room + ", not the Entrance");
        }
        if (name.equals(NOMANA) && !logged(mark, "mana is short - walking")) {
            failures.add("with no mana it did not walk clear");
        }
    }

    private static boolean inSweep(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(FIELD, "inSweep",
                new Class<?>[]{double.class, double.class, double.class},
                new Object[]{mc.player.getX(), mc.player.getY(), mc.player.getZ()}));
    }

    private static void setUp(ClientGameTestContext ctx, String runMode) {
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            Object mode = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", runMode);
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            for (String off : new String[]{"setBloodFirst", "setDoPuzzles", "setQuizFirst", "setIceFillFirst",
                    "setInstaClear", "setAutoCrypt"}) {
                ModUnderTest.set(as, off, false);
            }
            ModUnderTest.set(as, "setChatFeedback", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
    }

    /**
     * Where the alpha run ended (room block 40, 52, 19 of Bridges, the far row of a piston), turned and moved as the placed
     * room is: the same transform the mod places its sweeps with, so it is in one in every rotation.
     */
    private static Vec3 crusherSpot(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            String model = "com.killer560.hub.dungeon.DungeonModel";
            for (Object o : (List<?>) ModUnderTest.staticCall(model, "identifiedRoomsWithRotation")) {
                int[] r = (int[]) o;
                Object e = ModUnderTest.staticCall(model, "roomEntryAt", new Class<?>[]{int.class}, new Object[]{r[0]});
                try {
                    if (e == null || !"Bridges".equals(e.getClass().getField("name").get(e))) {
                        continue;
                    }
                } catch (ReflectiveOperationException x) {
                    throw new IllegalStateException(x);
                }
                BlockPos p = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.crushers.Crushers", "real",
                        new Class<?>[]{int.class, int.class, int.class, int.class, int.class, int.class},
                        new Object[]{40, 52, 19, r[1], r[2], r[3]});
                return new Vec3(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
            }
            return null;
        });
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
