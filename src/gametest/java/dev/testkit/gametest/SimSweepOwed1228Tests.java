package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Dungeon Autopilot, Secret Then Clear, its plan used up under 300 with enough secrets found (his 12-28 12:19 AM clear: Skull
 * was left at its last death, never counted, and three spare secret trips went before it; 300 came 9 s later than it could).
 * <ul>
 * <li>{@value #OWED}: a room comes back uncleared during the sweep: the next room decision is its clear;</li>
 * <li>{@value #KEPT}: every clear counted and only the score's reading is behind (his 1:07 AM clear): the sweep goes on from
 * secret to secret and no room is cleared again.</li>
 * </ul>
 */
public final class SimSweepOwed1228Tests implements FabricClientGameTest {
    private static final String OWED = "1228-sim-ap-sweep-owed-clear";
    private static final String KEPT = "1228-sim-ap-sweep-kept";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String SCORE_CONFIG = "com.killer560.hub.scorecalc.ScoreCalculatorConfig";
    private static final String SIM_SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final String STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final Pattern PICK = Pattern.compile("decide \\(.*?score (\\d+).*?useful secrets (\\d+).*?\\| pick (SECRET|CLEAR|PUZZLE) (.+?) -?[\\d.]+/");
    private static final String USED_UP = "[Autopilot] the plan is used up short of 300";
    private static final String BACK = "not cleared on the map after Auto Clear ended at its last death";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError first = null;
        for (String name : new String[]{OWED, KEPT}) {
            try {
                one(ctx, name);
            } catch (AssertionError e) {
                first = first == null ? e : first;
            }
        }
        if (first != null) {
            throw first;
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        if (!Mod.isCheat()) {
            Scenario.skipped(name, "Dungeons Autopilot is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean scoreWasOn = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(SCORE_CONFIG), "isEnabled"));
        boolean routesWereOn = ctx.computeOnClient(mc -> ModUnderTest.getBoolean(ModUnderTest.config(AR_CONFIG), "isEnabled"));
        Path routesFile = ctx.computeOnClient(mc -> (Path) ModUnderTest.staticCall(STORE, "routesFile"));
        String routesBefore = read(routesFile);
        String floorBefore = System.getProperty("testkit.mobfloorCode", "");
        String fail = null;
        String detail = "";
        try {
            if (floorBefore.isBlank()) {
                System.setProperty("testkit.mobfloorCode", ctx.computeOnClient(mc -> openFloor()));
            }
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", true);
            });
            detail = run(ctx, name);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            fail = String.valueOf(t.getMessage());
        } finally {
            stop(ctx);
            SimMobFloorTests.leave(ctx);
            if (floorBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            }
            ctx.runOnClient(mc -> {
                Object as = ModUnderTest.config(AS_CONFIG);
                ModUnderTest.set(as, "setSkipUnneededSecrets", false);
                set(as, "setMode", "Mode", "SOLO_300");
                paul("AUTO");
                ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", false);
                ModUnderTest.set(ModUnderTest.config(AR_CONFIG), "setEnabled", routesWereOn);
                ModUnderTest.set(ModUnderTest.config(SCORE_CONFIG), "setEnabled", scoreWasOn);
                mc.options.renderDistance().set(renderBefore);
                try {
                    if (routesBefore == null) {
                        Files.deleteIfExists(routesFile);
                    } else {
                        Files.writeString(routesFile, routesBefore, StandardCharsets.UTF_8);
                    }
                } catch (Exception ignored) {
                    // the sandbox is emptied next start anyway
                }
                ModUnderTest.staticCall(STORE, "reload");
            });
        }
        Report.caseStarted(name);
        Report.caseFinished(name, fail == null ? "PASS" : "FAIL", "n/a (singleplayer)", fail == null ? detail : fail,
                List.of(), List.of());
        SuiteVerdict.finished(name);
        if (fail != null) {
            throw new AssertionError(name + ": " + fail);
        }
    }

    @SuppressWarnings("unchecked")
    private static String run(ClientGameTestContext ctx, String name) {
        List<String> problems = new ArrayList<>();
        SimMobFloorTests.buildMobFloor(ctx, problems, new ArrayList<>());
        check(ctx.computeOnClient(mc -> mc.level != null), "the floor did not load: " + problems);
        List<SimAutopilotTests.Status> rooms = ctx.computeOnClient(SimAutopilotTests::readStatus);
        Map<String, JsonObject> routes = new HashMap<>();
        for (SimAutopilotTests.Status s : rooms) {
            if (s.unfound() > 0 && !SimAutopilotTests.strands(s.name())) {
                JsonObject route = SimAutopilotTests.routeFor(ctx, s);
                if (route != null) {
                    routes.put(s.name(), route);
                }
            }
        }
        SimAutopilotTests.writeRoutes(ctx, routes);
        ctx.runOnClient(mc -> {
            Object as = ModUnderTest.config(AS_CONFIG);
            set(as, "setMode", "Mode", "SECRET_THEN_CLEAR");
            ModUnderTest.set(as, "setSkipUnneededSecrets", true);
            ModUnderTest.set(as, "setAutoClearRooms", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setChatFeedback", true);
            Object ar = ModUnderTest.config(AR_CONFIG);
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.set(ModUnderTest.config(AC_CONFIG), "setEnabled", true);
            paul("FORCE_ON");
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "hasStarted"), 400);
        // Bonus 17 (crypts, mimic, Paul) and all but two secrets counted: the S+ needs none, whatever the map still shows.
        ctx.runOnClient(mc -> {
            for (int i = 0; i < 5; i++) {
                ModUnderTest.staticCall(SIM_SCORE, "cryptBlown");
            }
            ModUnderTest.staticCall(SIM_SCORE, "mimicKilled");
            int most = (int) ModUnderTest.staticCall(SIM_SCORE, "secretsTotal") - 2;
            for (int i = 0; i < most; i++) {
                ModUnderTest.staticCall(SIM_SCORE, "secretFound", new Class<?>[]{}, new Object[]{});
            }
        });
        ctx.waitTicks(40);   // the tab line the score reads

        // The mob room farthest from him: a sweep by travel alone leaves it for last.
        double[] me = ctx.computeOnClient(mc -> new double[]{mc.player.getX(), mc.player.getZ()});
        Map<String, Boolean> cleared = SimAutopilotTests.cleared(ctx);
        String owed = null;
        double far = -1;
        for (SimAutopilotTests.Status s : rooms) {
            net.minecraft.core.BlockPos at = !Boolean.TRUE.equals(cleared.get(s.name()))
                    && ctx.computeOnClient(mc -> mobRoom(s.id())) ? SimAutopilotTests.standOf(ctx, s) : null;
            double d = at == null ? -1 : Math.hypot(at.getX() - me[0], at.getZ() - me[1]);
            if (d > far) {
                far = d;
                owed = s.name();
            }
        }
        check(owed != null, "no uncleared mob room on the floor");
        String room = owed;
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            check((Boolean) ModUnderTest.staticCall(AS, "startAutopilot"), "Autopilot refused to start");
            // Every clear, puzzle and trap of the plan is behind him; the owed one was left at its last death 55 ticks ago.
            Set<String> clears = (Set<String>) Mod.field(AS, "clearsDone");
            Set<String> puzzles = (Set<String>) Mod.field(AS, "puzzlesDone");
            for (SimAutopilotTests.Status s : rooms) {
                clears.add(s.name());
                puzzles.add(s.name());
                if ("TRAP".equals(s.type())) {
                    ((Set<String>) Mod.field(AS, "secreted")).add(s.name());
                }
            }
            if (OWED.equals(name)) {
                ((Map<String, long[]>) Mod.field(AUTO, "handedBack")).put(room, new long[]{
                        ((Number) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.ClearExecutor", "clientTick")).longValue() - 50,
                        ((Number) ModUnderTest.staticCall("com.killer560.hub.util.ServerLag", "mark")).longValue()});
            }
        });
        List<String> picks = new ArrayList<>();
        boolean usedUp = false;
        boolean back = false;
        String afterBack = null;
        int seen = 0;
        for (int t = 0; t < 1600 && afterBack == null && !(KEPT.equals(name) && picks.size() >= 4); t++) {
            ctx.waitTicks(1);
            List<String> log = LogTap.since(mark);
            for (; seen < log.size(); seen++) {
                String l = log.get(seen);
                if (l.contains("[Autopilot]") || l.contains("[AutoSecret]")) {
                    System.out.println("[" + name + "]   " + l.substring(0, Math.min(260, l.length())));
                }
                usedUp |= l.contains(USED_UP);
                back |= l.contains(BACK) && l.contains(room + ":");
                Matcher m = PICK.matcher(l);
                if (m.find()) {
                    picks.add(m.group(3) + " " + m.group(4));
                    check(Integer.parseInt(m.group(1)) < 300, "the score reads 300 or more: not his situation");
                    if (back && afterBack == null) {
                        afterBack = m.group(3) + " " + m.group(4);
                    }
                }
            }
        }
        String got = String.format(Locale.ROOT, "owed room %s (%.0f blocks away), picks %s", room, far, picks);
        System.out.println("[" + name + "] " + got);
        check(usedUp && !picks.isEmpty() && picks.get(0).startsWith("SECRET"), "the plan was not used up, or no spare secret came"
                + " first - not a reproduction: " + got);
        if (OWED.equals(name)) {
            check(back, "the room never came back uncleared - not a reproduction: " + got);
            check(("CLEAR " + room).equals(afterBack), "under 300 with enough secrets, " + room + " came back uncleared and the next"
                    + " step was " + afterBack + ": " + got);
        } else {
            check(picks.size() >= 4 && picks.stream().allMatch(p -> p.startsWith("SECRET")), "every clear was done and the sweep"
                    + " did not go on from secret to secret: " + got);
        }
        return got;
    }

    /** The fixed floor with its wither doors as normal ones: every room is in reach from the start. */
    private static String openFloor() {
        String codes = "com.killer560.hub.roomsim.MapCode";
        Object floor = ModUnderTest.staticCall(codes, "decode", new Class<?>[]{String.class},
                new Object[]{SimAcBloodFirst1118Tests.FIXED_FLOOR});
        int[] doors = (int[]) ModUnderTest.call(floor, "cellDoor", new Class<?>[]{}, new Object[]{});
        int wither = (Integer) Mod.field("com.killer560.hub.livemap.DungeonLayout", "DOOR_WITHER");
        int normal = (Integer) Mod.field("com.killer560.hub.livemap.DungeonLayout", "DOOR_NORMAL");
        for (int i = 0; i < doors.length; i++) {
            doors[i] = doors[i] == wither ? normal : doors[i];
        }
        return (String) ModUnderTest.staticCall(codes, "encodeDecoded", new Class<?>[]{floor.getClass()}, new Object[]{floor});
    }

    private static boolean mobRoom(int room) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        return (Boolean) Mod.staticCall(AUTO, "isMobRoom", layout, room);
    }

    private static void check(boolean ok, String why) {
        if (!ok) {
            throw new AssertionError(why);
        }
    }

    private static void set(Object cfg, String setter, String type, String value) {
        Object v = ModUnderTest.enumValue(AS_CONFIG + "$" + type, value);
        ModUnderTest.call(cfg, setter, new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static void paul(String mode) {
        Object v = ModUnderTest.enumValue(SCORE_CONFIG + "$PaulMode", mode);
        ModUnderTest.call(ModUnderTest.config(SCORE_CONFIG), "setPaulMode", new Class<?>[]{v.getClass()}, new Object[]{v});
    }

    private static void stop(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                new Object[]{"test over", true}));
    }

    private static String read(Path p) {
        try {
            return Files.exists(p) ? Files.readString(p, StandardCharsets.UTF_8) : null;
        } catch (Exception e) {
            return null;
        }
    }
}
