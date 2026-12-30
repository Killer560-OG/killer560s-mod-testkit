package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * beams-exit-1129 (his 11-29 run: "creeper beams still didnt insta etherwarp the tick it hit the last block"). Dungeon
 * Autopilot plays Creeper Beams on Auto Beams' melee and then leaves for the next room; the wire is read for the LAST
 * lantern dig and the first use after it (the exit trip's first warp), counting client tick ends between them. His run
 * spent 6 (a hit from the ground) to 19 (a hit in the air) ticks there: the leave waited for the server's pair sound,
 * then for the solver's list, and the trip for him to land. Bound: 2 ticks (the use goes the tick after the dig, or the
 * tick after that while the trip's fresh sneak cannot carry a warp yet; a dig and a use in one tick flag Grim's
 * experimental PacketOrderI). Not vacuous: fails when the puzzle is not solved, no dig or no use after it went out.
 *
 * <p>{@code -miss}: the sim drops the last hit once (SimCreeperPuzzle.setTestDropLast): the autopilot, gone on that hit,
 * must come back ("got no answer - going back to it") and the puzzle still be solved.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBeamsExit1129Tests implements FabricClientGameTest {

    static final String NAME = "1129-sim-beams-exit";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    static final String NAME_MISS = "1129-sim-beams-exit-miss";
    /**
     * trap-beams-again-1129 (killer560 11-29 ~11:40 PM: "creeper beams still didnt insta tp down and out"): his last hit
     * went from the air (an AOTV landing at y 82) and the clear he left for was two rooms away, so the trip went through
     * Auto Secret's map path, which still waited for the ground ("the map would not path to Tomioka", 0.9 s of falling).
     * {@code -far}: Fairy (no mobs) is the room next door, so the exit is a clear two or more rooms away, and he is put in
     * the air (a jump, inside the tick the last hit is logged) before the autopilot decides. Same bound.
     */
    static final String NAME_FAR = "1129-sim-beams-exit-far";
    /**
     * beamsair-1225 (killer560 12-25 10:39 AM: "it just fell down instead of instantly ether warping out of the room"): his
     * four lit pairs, so the last hit goes from an AOTV landing 12 blocks up. What comes next is a room whose mobs the
     * client already sees (his run fell to the floor first, 19 ticks), a route, another puzzle, and (-airmiss) that same room
     * with the last hit ignored once. Bound {@link #BOUND_AIR}, for the clear {@link #BOUND_AIR_CLEAR}: its first look would
     * land over 3 blocks past its block if the server still cast it from the standing eye, so ClearExecutor holds that warp
     * until the sneak is three ticks old. Not vacuous: he is {@link #MIN_DROP} blocks up at the last hit, the pick is the kind
     * the case is about, and it was planned before that hit.
     */
    static final String AIR_CLEAR = "1225-sim-beams-exit-clear";
    static final String AIR_SECRET = "1225-sim-beams-exit-secret";
    static final String AIR_PUZZLE = "1225-sim-beams-exit-puzzle";
    static final String AIR_MISS = "1225-sim-beams-exit-airmiss";
    private static final int BOUND_AIR = 2;
    private static final int BOUND_AIR_CLEAR = 3;
    private static final double MIN_DROP = 6;
    /** The pairs lit in his run, as the solver's list has them (room coordinates). */
    private static final int[][] HIS_PAIRS = {{15, 74, 15, 15, 84, 13}, {26, 78, 12, 3, 76, 18}, {27, 78, 14, 2, 75, 16},
            {25, 79, 21, 4, 75, 9}};
    private static volatile int airLifts;

    /**
     * beams-order-1226: {@link #NAME} with every path search handing back 60 ms late (ClearExecutor.testLateSearch), as on a
     * loaded PC, where the exit went on its fifth tick: the trip's path is searched while the trip still waits for its kill
     * plan, not after it. Same bound.
     */
    static final String NAME_SLOW = "1226-sim-beams-exit-slowsearch";

    /**
     * falseclear-1227 (killer560 12-27: 9 s at a wither door with no key): {@link #AIR_MISS}, and the clear stopped to go back to the
     * puzzle is not remembered as done: Auto Clear is sent to that room again.
     */
    static final String CUT_CLEAR = "1227-sim-ap-cut-clear";
    /**
     * Beams' west door is a wither door, no key anywhere. Long Hall, its starred mobs alive, is remembered as cleared, everything else on
     * this side is done: he goes back to it instead of waiting at the door.
     */
    static final String DOOR_REOPEN = "1227-sim-ap-door-reopen";

    private static boolean air(String name) {
        return name.startsWith("1225-") || CUT_CLEAR.equals(name) || DOOR_REOPEN.equals(name);
    }

    private static boolean airMiss(String name) {
        return AIR_MISS.equals(name) || CUT_CLEAR.equals(name);
    }

    /** What the client saw as the last hit went, before the autopilot decided: the fall under him and the mobs. */
    private record AtHit(double drop, List<Vec3> mobs) {
    }

    private static volatile AtHit atHit;
    private static volatile BlockPos goal;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZZLES = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String CREEPER = "com.killer560.hub.roomsim.puzzles.SimCreeperPuzzle";
    private static final String AC_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AR_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String ROUTE_STORE = "com.killer560.hub.autoroutes.RouteStore";
    private static final String ROOM = "Creeper Beams";
    private static final String WEIRDOS = "Three Weirdos";
    private static final int GRID = 11;
    private static final int BOUND = 4;
    /** The lifted run also waits for the server to read the jump: measured 5 on the fixed build, 6 on origin. */
    private static final int BOUND_FAR = 5;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{NAME, NAME_MISS, NAME_FAR, NAME_SLOW, AIR_CLEAR, AIR_SECRET, AIR_PUZZLE, AIR_MISS, CUT_CLEAR, DOOR_REOPEN}) {
            if (!Scenario.skip(name)) {
                try {
                    one(ctx, name, NAME_MISS.equals(name) || airMiss(name));
                } catch (AssertionError e) {
                    failed.add(name + ": " + e.getMessage());
                }
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void one(ClientGameTestContext ctx, String name, boolean miss) {
        if (DOOR_REOPEN.equals(name)) {
            int warmWait = SimPlannerGapsTests.warmWaitTicks;
            SimPlannerGapsTests.warmWaitTicks = 200;   // this side of the wither door has too few nodes for its count
            try {
                onFloor(ctx, name, () -> floorCode(false, ROOM, null, true), failures -> doorReopen(ctx, name, failures), () -> { });
            } finally {
                SimPlannerGapsTests.warmWaitTicks = warmWait;
            }
            return;
        }
        onFloor(ctx, name, () -> floorCode(NAME_FAR.equals(name), AIR_PUZZLE.equals(name), ROOM), failures -> {
            if (AIR_CLEAR.equals(name) || airMiss(name)) {
                SimAcGhostMob1223Tests.give(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
                SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
            } else if (AIR_SECRET.equals(name)) {
                route(ctx, name, "Long Hall");
            }
            body(ctx, name, miss, failures);
        }, () -> {
            tapOff();
            LogTap.onModLine = null;
            ctx.runOnClient(mc -> {
                setDropLast(0);
                SimBeamsLayouts1226Tests.liveOrder(false);
                ModUnderTest.staticCall(EXECUTOR, "testLateSearch", new Class<?>[]{boolean.class}, new Object[]{false});
                puzzles(false);
            });
        });
    }

    /** The floor of {@code code} in the sim with Dungeon Autopilot set up (it does puzzles and clears rooms), {@code body} on it, all put back. */
    static void onFloor(ClientGameTestContext ctx, String name, java.util.function.Supplier<String> code,
                        java.util.function.Consumer<List<String>> body, Runnable cleanup) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Dungeon Autopilot and Auto Beams are cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean air = air(name);
        boolean routes = AIR_SECRET.equals(name);
        boolean clears = !routes && !AIR_PUZZLE.equals(name);
        Object ac = ModUnderTest.config(AC_CONFIG);
        Object ar = ModUnderTest.config(AR_CONFIG);
        Object[] before = ctx.computeOnClient(mc -> new Object[]{ModUnderTest.call(ac, "getMode", new Class<?>[]{}, new Object[]{}),
                ModUnderTest.call(ac, "getWeapon", new Class<?>[]{}, new Object[]{}),
                ModUnderTest.call(ar, "isEnabledRaw", new Class<?>[]{}, new Object[]{})});
        goal = null;
        java.nio.file.Path routesFile = ctx.computeOnClient(mc -> (java.nio.file.Path) ModUnderTest.staticCall(ROUTE_STORE, "routesFile"));
        String routesBefore = null;
        try {
            routesBefore = routes && java.nio.file.Files.exists(routesFile) ? java.nio.file.Files.readString(routesFile) : null;
        } catch (java.io.IOException e) {
            throw new AssertionError(e);
        }
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            puzzles(false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.set(ac, "setEnabled", clears); // the exit trip: a room clear, but where the case is about what else comes next
            if (air) {
                ModUnderTest.set(ar, "setEnabled", routes);
            }
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            Object mode = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", air ? "SOLO" : "PARTY");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{mode.getClass()}, new Object[]{mode});
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            liveMobs(air && clears ? 2 : 0);
        });
        List<String> failures = new ArrayList<>();
        try {
            String floor = ctx.computeOnClient(mc -> code.get());
            println(name, "floor code " + floor);
            try {
                SimPlannerGapsTests.buildFloor(ctx, name, floor);
            } catch (AssertionError e) {
                if (!String.valueOf(e.getMessage()).contains("never reported warm")) {
                    throw e;
                }
                println(name, "NOTE " + e.getMessage() + " - going on (a floor too small for the count, or a loaded PC)");
            }
            body.accept(failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            String routesWas = routesBefore;
            cleanup.run();
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                ModUnderTest.set(ac, "setEnabled", false);
                ModUnderTest.set(ar, "setEnabled", (Boolean) before[2]);
                ModUnderTest.call(ac, "setMode", new Class<?>[]{before[0].getClass()}, new Object[]{before[0]});
                ModUnderTest.call(ac, "setWeapon", new Class<?>[]{before[1].getClass()}, new Object[]{before[1]});
                if (routes) {
                    try {
                        if (routesWas == null) {
                            java.nio.file.Files.deleteIfExists(routesFile);
                        } else {
                            java.nio.file.Files.writeString(routesFile, routesWas);
                        }
                    } catch (java.io.IOException ignored) {
                        // cleanup must not replace the verdict
                    }
                    ModUnderTest.staticCall(ROUTE_STORE, "reload");
                }
                mc.options.renderDistance().set(renderBefore);
                liveMobs(0);
                ModUnderTest.staticCall(SIM_STATE, "leave");
            });
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + name + "] PASS");
        } else {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** Client thread. Starred mobs a tile from the next GO on, 1 HP and standing; 0 = none, every room clears as he enters. */
    private static void liveMobs(int perTile) {
        ModUnderTest.staticCall("com.killer560.hub.roomsim.SimLiveMobs", "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{perTile, 1.0, false, false});
    }

    /** 1128-sim-ac-dome-lever's floor (big enough for the floor graph to warm), Creeper Beams where the Dome was. */
    static String floorCode() {
        return floorCode(false, false, ROOM);
    }

    /**
     * {@code puzzle} in the last cell. {@code far}: Fairy and Long Hall change places, so the room next door has no mobs to
     * clear. {@code weirdos}: Three Weirdos where Fairy was, a second puzzle for the autopilot to go to.
     */
    static String floorCode(boolean far, boolean weirdos, String puzzle) {
        return floorCode(far, puzzle, weirdos ? WEIRDOS : null);
    }

    /** {@code second}: another puzzle where Fairy was, or null. */
    static String floorCode(boolean far, String puzzle, String second) {
        return floorCode(far, puzzle, second, false);
    }

    /** {@code wither}: the door between Beams and Dueces is a wither door. */
    private static String floorCode(boolean far, String puzzle, String second, boolean wither) {
        String[] names = far ? new String[]{"Entrance", "Pirate", "Beams", "Dueces", "Long Hall", "Fairy", puzzle}
                : new String[]{"Entrance", "Pirate", "Beams", "Dueces", second != null ? second : "Fairy", "Long Hall", puzzle};
        int cells = GRID * GRID;
        int[] room = new int[cells];
        int[] door = new int[cells];
        int[] rot = new int[cells];
        java.util.Arrays.fill(room, -1);
        int[][] rooms = {{10, 8, 0}, {8, 4, 1}, {9, 4, 1}, {10, 4, 1}, {10, 5, 1}, {10, 6, 1}, {8, 6, 2}, {6, 6, 3},
                {4, 6, 4}, {8, 8, 5}, {6, 8, 6}};
        for (int[] r : rooms) {
            room[r[1] * GRID + r[0]] = r[2];
        }
        int pirateRot = Math.floorMod(180 - SimAcDomeLever1128Tests.captureRotation("Pirate"), 360);
        for (int[] r : rooms) {
            rot[r[1] * GRID + r[0]] = r[2] == 1 ? pirateRot : 0;
        }
        rot[8 * GRID + 6] = eastDoorRotation(puzzle); // its one doorway onto Long Hall, or the room has no way out
        if (second != null) {
            rot[6 * GRID + 4] = eastDoorRotation(second);
        }
        door[7 * GRID + 10] = 4;
        door[6 * GRID + 9] = 1;
        door[6 * GRID + 7] = wither ? 2 : 1;
        door[6 * GRID + 5] = 1;
        door[7 * GRID + 8] = 1;
        door[8 * GRID + 7] = 1;
        try {
            Class<?> dec = Class.forName("com.killer560.hub.roomsim.MapCode$Decoded");
            Object d = dec.getConstructors()[0].newInstance(names, room, door, rot);
            return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                    new Class<?>[]{dec}, new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The rotation that puts {@code room}'s measured doorway on its east side (0 when none does). */
    static int eastDoorRotation(String room) {
        String rd = "com.killer560.hub.roomsim.RoomDoors";
        try {
            Class<?> doors = Class.forName(rd);
            Object mask = doors.getMethod("of", String.class).invoke(null, room);
            if (mask == null) {
                return 0;
            }
            for (int deg = 0; deg < 360; deg += 90) {
                Object m = doors.getMethod("rotate", mask.getClass(), int.class).invoke(null, mask, deg);
                for (Object packed : (java.util.Set<?>) m.getClass().getMethod("edges").invoke(m)) {
                    if ((Integer) doors.getMethod("sideOf", int.class).invoke(null, packed) == 1) {
                        System.out.println("[" + NAME + "] " + room + " rotation " + deg + " puts its doorway east");
                        return deg;
                    }
                }
            }
        } catch (ReflectiveOperationException e) {
            System.out.println("[" + NAME + "] no RoomDoors: " + e);
        }
        return 0;
    }

    private static void body(ClientGameTestContext ctx, String name, boolean miss, List<String> failures) {
        BlockPos start = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = SimAcDomeLever1128Tests.roomNamed(layout, ROOM);
            if (r < 0) {
                return null;
            }
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            return cr == null ? null : (BlockPos) ModUnderTest.staticCall(
                    "com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                    new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{16, 74, 14, cr});
        });
        if (start == null) {
            failures.add(ROOM + " is not on the map");
            return;
        }
        ctx.waitTicks(40);
        if (!SimPlannerGapsTests.place(ctx, Vec3.atBottomCenterOf(start.above()))) {
            failures.add("could not put him on the center platform at " + start.above() + " ("
                    + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        boolean complete0 = complete(ctx);
        println(name, "on the platform " + start.above() + "; live map room " + ctx.computeOnClient(mc -> liveRoom())
                + "; solved already " + complete0);
        if (complete0) {
            failures.add("the puzzle was solved before the autopilot started - nothing to measure");
            return;
        }
        boolean air = air(name);
        // Every lantern out: Auto Beams has no pair to hit until the autopilot waits on the puzzle.
        Runnable lightHis = air ? darkenForHisPairs(ctx) : null;
        ctx.runOnClient(mc -> {
            puzzles(true);
            if (AIR_PUZZLE.equals(name)) {
                ModUnderTest.set(ModUnderTest.config(PUZZLES), "setAutoWeirdosEnabled", true);
            }
            setDropLast(miss ? 1 : 0);
            ModUnderTest.staticCall(EXECUTOR, "testLateSearch", new Class<?>[]{boolean.class},
                    new Object[]{NAME_SLOW.equals(name)});
            if (air) {
                SimBeamsLayouts1226Tests.liveOrder(true);   // the hit order ends on the ground: these are about a last hit in the air
            }
        });
        ctx.waitTicks(10);
        boolean far = NAME_FAR.equals(name);
        airLifts = 0;
        atHit = null;
        if (air) {
            LogTap.onModLine = msg -> {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (msg.contains("Beams: last hit sent") && mc.player != null && mc.isSameThread() && atHit == null) {
                    atHit = new AtHit(drop(mc), mobs(mc));
                }
            };
        }
        if (far) {
            LogTap.onModLine = msg -> {
                net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
                if (msg.contains("Beams: last hit sent") && mc.player != null && mc.isSameThread()) {
                    // In the air as the autopilot decides, as after his AOTV landing (the test's own jump, not the mod's).
                    mc.player.jumpFromGround();
                    mc.player.setOnGround(false);
                    airLifts++;
                }
            };
        }
        long mark = LogTap.mark();
        tapOn();
        Boolean started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot"));
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        if (air) {
            // As in his run: the autopilot chose the puzzle and waits on it, so it has a tour whose next stop it can plan ahead.
            String phase = "";
            for (int i = 0; i < 100 && !"PUZZLE_WAIT".equals(phase); i++) {
                ctx.waitTicks(1);
                phase = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AS, "phaseName"));
            }
            if (!"PUZZLE_WAIT".equals(phase)) {
                failures.add("the autopilot did not wait on " + ROOM + " (" + phase + ") - nothing measured");
                return;
            }
            lightHis.run();
        }
        int solvedAt = -1;
        int t = 0;
        for (; t < 2400; t++) {
            ctx.waitTicks(1);
            if (solvedAt < 0 && complete(ctx)) {
                solvedAt = t;
            }
            if (solvedAt >= 0 && t - solvedAt >= (CUT_CLEAR.equals(name) ? 300 : 80)) {
                break;
            }
            if (!(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        tapOff();
        List<String> sent;
        synchronized (WIRE) {
            sent = new ArrayList<>(WIRE);
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[AutoSecret]") || l.contains("Beams: last hit") || l.contains("[AutoPuzzles] Activity")
                    || air && l.contains("[AutoClear]")) {
                String p = l.replaceAll("^.*?\\[(AutoSecret|AutoPuzzles|AutoClear)\\]", "[$1]");
                println(name, "  log: " + (p.length() > 260 ? p.substring(0, 260) + "..." : p));
            }
        }
        int lastDig = -1;
        for (int i = 0; i < sent.size(); i++) {
            if (isHit(sent.get(i))) {
                lastDig = i;
            }
        }
        int use = -1;
        int ends = 0;
        for (int i = lastDig + 1; lastDig >= 0 && i < sent.size(); i++) {
            String s = sent.get(i);
            if (s.startsWith("end")) {
                ends++;
            } else if (s.startsWith("use")) {
                use = i;
                break;
            }
        }
        java.util.Map<String, Long> kinds = new java.util.TreeMap<>();
        for (String s : sent) {
            kinds.merge(s.split(" ")[0], 1L, Long::sum);
        }
        println(name, "wire: " + sent.size() + " packet(s) " + kinds);
        long digs = sent.stream().filter(SimBeamsExit1129Tests::isHit).count();
        String endRoom = ctx.computeOnClient(mc -> liveRoom());
        int bound = AIR_CLEAR.equals(name) ? BOUND_AIR_CLEAR : air ? BOUND_AIR : far ? BOUND_FAR : BOUND;
        boolean back = log.stream().anyMatch(l -> l.contains("got no answer - going back to it"));
        println(name, String.format(Locale.ROOT, "RESULT solved %s (t=%d), %d lantern dig(s), last dig to first use: %s"
                        + " tick(s) (bound %d)%s; went back after a missed hit %s; ended in %s", solvedAt >= 0, solvedAt,
                digs, use < 0 ? "no use" : String.valueOf(ends), bound,
                use < 0 ? "" : " [" + sent.get(lastDig) + " -> " + sent.get(use) + "]", back, endRoom));
        if (solvedAt < 0) {
            failures.add("the sim never called " + ROOM + " solved (" + digs + " dig(s))");
            return;
        }
        if (lastDig < 0) {
            failures.add("no lantern dig went out - Auto Beams' melee never acted");
            return;
        }
        if (use < 0) {
            failures.add("no use went out after the last dig - the autopilot never warped out");
        } else if (!miss && ends > bound) {
            failures.add("the exit warp went " + ends + " tick(s) after the last hit (bound " + bound + ")");
        }
        if (air) {
            checkNext(ctx, name, log, failures);
        }
        if (!miss && lastDig >= 0 && use >= 0) {
            // The server must accept the warp: he is carried far away at once (the lifted run puts him in the air after the hit packet).
            double[] from = null;
            for (int i = use - 1; i >= 0 && from == null; i--) {
                if (sent.get(i).startsWith("end ")) {
                    from = at(sent.get(i));
                }
            }
            double carried = 0;
            int seen = 0;
            for (int i = use + 1; from != null && i < sent.size() && seen < 8; i++) {
                if (sent.get(i).startsWith("end ")) {
                    seen++;
                    double[] q = at(sent.get(i));
                    carried = Math.max(carried, Math.hypot(q[0] - from[0], q[2] - from[2]));
                }
            }
            println(name, String.format(Locale.ROOT, "mid-air warp: %s, carried %.1f blocks within 8 ticks", sent.get(lastDig), carried));
            if (carried < 3.0) {
                failures.add("the mid-air warp was not accepted by the server: carried only " + String.format(Locale.ROOT, "%.1f", carried)
                        + " blocks in 8 ticks");
            }
        }
        if (miss && !back) {
            failures.add("the last hit was dropped but the autopilot never came back for it");
        }
        if (CUT_CLEAR.equals(name)) {
            cutClear(name, log, failures);
        }
        if (far) {
            String clear = log.stream().filter(l -> l.contains("[AutoSecret] autopilot: clear ")).findFirst().orElse("none");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\((\\d+) room\\(s\\) away\\)").matcher(clear);
            int away = m.find() ? Integer.parseInt(m.group(1)) : -1;
            boolean refused = log.stream().anyMatch(l -> l.contains("the map would not path to"));
            println(name, "air lifts " + airLifts + ", first clear: " + clear.replaceAll("^.*autopilot: ", "")
                    + ", map path refused " + refused);
            if (airLifts != 1) {
                failures.add("he was put in the air " + airLifts + " time(s) at the last hit, not once - nothing measured");
            }
            if (away < 2) {
                failures.add("the first clear after the puzzle was not two or more rooms away (" + clear + ")");
            }
            if (refused) {
                failures.add("the map refused the trip from the air (\"would not path\")");
            }
        }
        if (ROOM.equals(endRoom)) {
            failures.add("he was still in " + ROOM + " 80 ticks after the solve");
        }
    }

    /** The room whose clear was stopped to go back to the puzzle is cleared later, and was never called done before that. */
    private static void cutClear(String name, List<String> log, List<String> failures) {
        java.util.regex.Pattern sent = java.util.regex.Pattern.compile("\\[AutoSecret\\] autopilot: clear (.+?) \\(");
        String cut = null;
        int back = -1;
        int again = -1;
        int done = -1;
        for (int i = 0; i < log.size(); i++) {
            java.util.regex.Matcher m = sent.matcher(log.get(i));
            if (back < 0 && log.get(i).contains("got no answer - going back to it")) {
                back = i;
            } else if (m.find() && back < 0) {
                cut = m.group(1);
            } else if (back >= 0 && again < 0 && m.reset().find() && m.group(1).equals(cut)) {
                again = i;
            } else if (back >= 0 && again < 0 && log.get(i).contains("[Autopilot] done CLEAR " + cut + " ")) {
                done = i;
            }
        }
        boolean cleared = cut != null && log.subList(0, Math.max(back, 0)).toString().contains("room cleared: " + cut);
        println(name, "cut short: " + cut + " (cleared by then " + cleared + "), went back at line " + back + ", sent again at line "
                + again + ", called done at line " + done);
        if (cut == null || back < 0 || cleared) {
            failures.add("no clear was cut short - nothing measured");
        } else if (done >= 0 || again < 0) {
            failures.add(cut + ", its clear cut short, " + (done >= 0 ? "was called done" : "was never gone to again"));
        }
    }

    @SuppressWarnings("unchecked")
    private static void doorReopen(ClientGameTestContext ctx, String name, List<String> failures) {
        String left = "Long Hall";
        SimAcGhostMob1223Tests.give(ctx, "ASPECT_OF_THE_VOID", "HYPERION");
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(AS_CONFIG), "setDoPuzzles", false);
            for (String done : new String[]{"Pirate", "Beams"}) {
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared", new Class<?>[]{String.class},
                        new Object[]{done});
            }
        });
        ctx.waitTicks(40);
        boolean clearedAtStart = SimAcStraySolved1129Tests.isCleared(ctx, left);
        long mark = LogTap.mark();
        boolean started = ctx.computeOnClient(mc -> {
            boolean ok = (Boolean) ModUnderTest.staticCall(AS, "startAutopilot");
            try {
                var f = Class.forName(AS).getDeclaredField("clearsDone");
                f.setAccessible(true);
                ((java.util.Set<String>) f.get(null)).add(left);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            return ok;
        });
        int wait = -1;
        int sent = -1;
        int t = 0;
        for (; t < 600 && sent < 0 && (wait < 0 || t - wait < 80); t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                wait = wait < 0 && l.contains("waiting at the wither door") ? t : wait;
                sent = sent < 0 && l.contains("[AutoSecret] autopilot: clear " + left + " (") ? t : sent;
            }
        }
        for (; sent >= 0 && t < 1200 && !SimAcStraySolved1129Tests.isCleared(ctx, left); t++) {
            ctx.waitTicks(1);
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[Autopilot]")) {
                println(name, "  log: " + l.substring(0, Math.min(l.length(), 260)));
            }
        }
        boolean cleared = SimAcStraySolved1129Tests.isCleared(ctx, left);
        println(name, "started " + started + ", " + left + " cleared at the start " + clearedAtStart + "; waited at the door at tick " + wait
                + ", sent to " + left + " at tick " + sent + ", cleared " + cleared + " at tick " + t);
        if (!started || clearedAtStart) {
            failures.add("setup: the autopilot did not start, or " + left + " was cleared already");
        } else if (wait >= 0 || sent < 0 || !cleared) {
            failures.add("he " + (wait >= 0 ? "waited at the wither door with no key" : "was not sent to " + left) + " while " + left
                    + " still had its starred mobs (cleared at the end: " + cleared + ")");
        }
    }

    /** The setup of a {@link #AIR_CLEAR} row: how high he was, what the autopilot picked, and that it was planned before. */
    private static void checkNext(ClientGameTestContext ctx, String name, List<String> log, List<String> failures) {
        AtHit seen = atHit;
        String want = AIR_PUZZLE.equals(name) ? "PUZZLE" : AIR_SECRET.equals(name) ? "SECRET" : "CLEAR";
        int hit = -1;
        int ahead = -1;
        String pick = null;
        java.util.regex.Pattern picked = java.util.regex.Pattern.compile("\\| pick ([A-Z]+) (.+?) -?[\\d.]+/");
        for (int i = 0; i < log.size() && pick == null; i++) {
            String l = log.get(i);
            if (hit < 0 && (l.contains("planning its clear ahead from") || l.contains("planning ahead from " + ROOM + "'s last step"))) {
                ahead = i;
            }
            if (l.contains("Beams: last hit sent")) {
                hit = i;
            }
            java.util.regex.Matcher m = picked.matcher(l);
            if (hit >= 0 && l.contains("[Autopilot] decide") && m.find()) {
                pick = m.group(1) + " " + m.group(2);
            }
        }
        String to = pick == null ? "" : pick.substring(pick.indexOf(' ') + 1);
        long inSight = seen == null ? 0 : ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = SimAcDomeLever1128Tests.roomNamed(layout, to);
            return seen.mobs().stream().filter(v -> r >= 0 && r == (Integer) ModUnderTest.call(layout, "roomAtWorld",
                    new Class<?>[]{double.class, double.class}, new Object[]{v.x, v.z})).count();
        });
        println(name, String.format(Locale.ROOT, "NEXT picked %s; planned ahead %s; at the last hit %.1f blocks up, %d mob(s)"
                        + " of that room in sight, the goal %s", pick, ahead >= 0, seen == null ? -1 : seen.drop(), inSight,
                goal == null ? "is a room" : "at " + goal.toShortString()));
        if (seen == null || seen.drop() < MIN_DROP) {
            failures.add("the last hit did not go from the air (" + (seen == null ? "none seen" : seen.drop() + " blocks up")
                    + ") - nothing measured");
        }
        if (pick == null || !pick.startsWith(want + " ")) {
            failures.add("the autopilot picked " + pick + " after the last hit, not a " + want + " - nothing measured");
        }
        if (want.equals("CLEAR") && inSight == 0) {
            failures.add("no mob of " + to + " was in sight at the last hit - nothing measured");
        }
        if (ahead < 0) {
            failures.add("what comes next was not planned before the last hit");
        }
    }

    /** Only {@link #HIS_PAIRS} left lit, as in his room. The others turn to a block no hit leaves: prismarine reads as a joined pair. */
    /** Turns every lantern to stone; the returned step lights the four pairs of his run. */
    private static Runnable darkenForHisPairs(ClientGameTestContext ctx) {
        java.util.Set<BlockPos> lit = new java.util.HashSet<>();
        java.util.Set<BlockPos> dark = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class},
                    new Object[]{SimAcDomeLever1128Tests.roomNamed(layout, ROOM)});
            java.util.Set<BlockPos> his = new java.util.HashSet<>();
            for (int[] p : HIS_PAIRS) {
                for (int e = 0; e < 6; e += 3) {
                    his.add((BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                            new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{p[e], p[e + 1], p[e + 2], cr}));
                }
            }
            java.util.Set<BlockPos> all = new java.util.HashSet<>(((java.util.Map<BlockPos, ?>) dev.testkit.gametest.mod.Mod
                    .staticField("roomsim.puzzles.SimCreeperPuzzle", "lanternToPairIndex")).keySet());
            if (!all.containsAll(his)) {
                throw new AssertionError("his lanterns are not this room's: " + his + " in " + all);
            }
            lit.addAll(his);
            setAll(mc, all, net.minecraft.world.level.block.Blocks.STONE_BRICKS);
            return all;
        });
        ctx.waitFor(mc -> dark.stream().noneMatch(p -> mc.level.getBlockState(p).is(net.minecraft.world.level.block.Blocks.SEA_LANTERN)));
        return () -> ctx.runOnClient(mc -> setAll(mc, lit, net.minecraft.world.level.block.Blocks.SEA_LANTERN));
    }

    private static void setAll(net.minecraft.client.Minecraft mc, java.util.Set<BlockPos> at,
                               net.minecraft.world.level.block.Block block) {
        var server = mc.getSingleplayerServer();
        server.execute(() -> at.forEach(p -> server.overworld().setBlockAndUpdate(p, block.defaultBlockState())));
    }

    /** One route, in {@code room}: its start node is the only thing for Dungeon Autopilot to go to. */
    private static void route(ClientGameTestContext ctx, String name, String room) {
        SimAutopilotTests.Status s = ctx.computeOnClient(mc -> SimAutopilotTests.readStatus(mc)).stream()
                .filter(r -> room.equals(r.name())).findFirst().orElseThrow(() -> new AssertionError(room + " is not on the map"));
        com.google.gson.JsonObject r = SimAutopilotTests.routeFor(ctx, s);
        goal = SimAutopilotTests.standOf(ctx, s);
        if (r == null || goal == null) {
            throw new AssertionError("no spot for a route's start in " + room);
        }
        SimAutopilotTests.writeRoutes(ctx, java.util.Map.of(room, r));
        println(name, "a route in " + room + ", started on " + goal.toShortString());
    }

    /** Blocks between his feet and what is under them (24 at most). */
    private static double drop(net.minecraft.client.Minecraft mc) {
        Vec3 feet = mc.player.position();
        return feet.y - mc.level.clip(new net.minecraft.world.level.ClipContext(feet, feet.subtract(0, 24, 0),
                net.minecraft.world.level.ClipContext.Block.COLLIDER, net.minecraft.world.level.ClipContext.Fluid.NONE, mc.player))
                .getLocation().y;
    }

    private static List<Vec3> mobs(net.minecraft.client.Minecraft mc) {
        List<Vec3> out = new ArrayList<>();
        for (net.minecraft.world.entity.Entity e : mc.level.entitiesForRendering()) {
            if (e instanceof net.minecraft.world.entity.monster.Monster m && m.isAlive()) {
                out.add(m.position());
            }
        }
        return out;
    }

    private static String liveRoom() {
        Object e = ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature", "currentRoomEntry");
        try {
            return e == null ? "none" : String.valueOf(e.getClass().getField("name").get(e));
        } catch (ReflectiveOperationException x) {
            return "(unreadable: " + x + ")";
        }
    }

    private static boolean complete(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(CREEPER, "isComplete"));
    }

    private static void setDropLast(int n) {
        try {
            ModUnderTest.staticCall(CREEPER, "setTestDropLast", new Class<?>[]{int.class}, new Object[]{n});
        } catch (AssertionError | RuntimeException e) {
            if (n > 0) {
                throw e;
            }
        }
    }

    /** Auto Puzzles: master, pathing and reposition, and only Auto Creeper Beams on Melee (+ its solver). */
    static void puzzles(boolean on) {
        Object auto = ModUnderTest.config(PUZZLES);
        for (String s : new String[]{"setAutoQuizEnabled", "setAutoWeirdosEnabled", "setAutoBlazeEnabled",
                "setAutoIcePathEnabled", "setAutoWaterEnabled", "setAutoTicTacToeEnabled", "setAutoIceFillEnabled",
                "setAutoBoulderEnabled", "setAutoTeleportMazeEnabled"}) {
            ModUnderTest.set(auto, s, false);
        }
        ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", on);
        ModUnderTest.set(auto, "setEtherwarpReposition", true);
        ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
        ModUnderTest.set(auto, "setAutoBeamsEnabled", on);
        try {
            ModUnderTest.call(auto, "setAutoBeamsMode", new Class<?>[]{Class.forName(PUZZLES + "$BeamsMode")},
                    new Object[]{ModUnderTest.enumValue(PUZZLES + "$BeamsMode", on ? "MELEE" : "SHOOT")});
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
        beamsSolver(on);
    }

    private static void beamsSolver(boolean on) {
        ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.BeamsSolverConfig"), "setEnabled", on);
    }

    /** Every serverbound packet as the connection is handed it (singleplayer encodes nothing, so not WireCapture). */
    private static final List<String> WIRE = new ArrayList<>();
    private static java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> prevTap;
    private static boolean tapped;

    private static void tapOn() {
        synchronized (WIRE) {
            WIRE.clear();
        }
        prevTap = PacketTrace.tap;
        java.util.function.Consumer<net.minecraft.network.protocol.Packet<?>> chain = prevTap;
        PacketTrace.tap = p -> {
            if (chain != null) chain.accept(p);
            synchronized (WIRE) {
                if (WIRE.size() < 200_000) WIRE.add(describe(p));
            }
        };
        tapped = true;
    }

    private static void tapOff() {
        if (tapped) {
            PacketTrace.tap = prevTap;
            tapped = false;
        }
    }

    /** A lantern hit: a dig START on the hx server; in the sim (adventure mode) 26.3 sends a punch instead. */
    static boolean isHit(String s) {
        return s.startsWith("dig START_DESTROY_BLOCK") || s.startsWith("punch");
    }

    static String describe(Object p) {
        if (p instanceof ServerboundPlayerActionPacket a) {
            return "dig " + a.getAction() + " " + a.getPos().toShortString();
        }
        if (p instanceof ServerboundUseItemPacket) {
            return "useitem";
        }
        if (p instanceof ServerboundUseItemOnPacket) {
            return "useon";
        }
        if (dev.testkit.compat.McPackets.isSwing(p)) {
            return "punch " + (onGround() ? "ground" : "air");
        }
        if (p instanceof ServerboundClientTickEndPacket) {
            net.minecraft.client.player.LocalPlayer me = net.minecraft.client.Minecraft.getInstance().player;
            return me == null ? "end" : String.format(Locale.ROOT, "end %.2f %.2f %.2f", me.getX(), me.getY(), me.getZ());
        }
        return p.getClass().getSimpleName();
    }

    private static boolean onGround() {
        net.minecraft.client.player.LocalPlayer me = net.minecraft.client.Minecraft.getInstance().player;
        return me != null && me.onGround();
    }

    /** The position of an "end x y z" row, null for any other. */
    static double[] at(String end) {
        String[] f = end.split(" ");
        return f.length < 4 || !"end".equals(f[0]) ? null : new double[]{Double.parseDouble(f[1]), Double.parseDouble(f[2]), Double.parseDouble(f[3])};
    }

    private static void println(String name, String s) {
        System.out.println("[" + name + "] " + s);
    }
}
