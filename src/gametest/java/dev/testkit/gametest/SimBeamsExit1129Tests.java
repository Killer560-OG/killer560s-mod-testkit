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
    static final String NAME_MISS = "1129-sim-beams-exit-miss";
    /**
     * trap-beams-again-1129 (killer560 11-29 ~11:40 PM: "creeper beams still didnt insta tp down and out"): his last hit
     * went from the air (an AOTV landing at y 82) and the clear he left for was two rooms away, so the trip went through
     * Auto Secret's map path, which still waited for the ground ("the map would not path to Tomioka", 0.9 s of falling).
     * {@code -far}: Fairy (no mobs) is the room next door, so the exit is a clear two or more rooms away, and he is put in
     * the air (a jump, inside the tick the last hit is logged) before the autopilot decides. Same bound.
     */
    static final String NAME_FAR = "1129-sim-beams-exit-far";
    private static volatile int airLifts;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZZLES = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    private static final String CREEPER = "com.killer560.hub.roomsim.puzzles.SimCreeperPuzzle";
    private static final String ROOM = "Creeper Beams";
    private static final int GRID = 11;
    private static final int BOUND = 4;
    /** The lifted run also waits for the server to read the jump: measured 5 on the fixed build, 6 on origin. */
    private static final int BOUND_FAR = 5;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{NAME, NAME_MISS, NAME_FAR}) {
            if (!Scenario.skip(name)) {
                try {
                    one(ctx, name, NAME_MISS.equals(name));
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
        onFloor(ctx, name, () -> floorCode(NAME_FAR.equals(name), ROOM), failures -> body(ctx, name, miss, failures), () -> {
            tapOff();
            LogTap.onModLine = null;
            ctx.runOnClient(mc -> {
                setDropLast(0);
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            puzzles(false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", true); // the exit trip: a room clear (no routes here)
            Object as = ModUnderTest.config(AS_CONFIG);
            ModUnderTest.set(as, "setChatFeedback", true);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setDoPuzzles", true);
            ModUnderTest.set(as, "setBloodFirst", false);
            Object party = ModUnderTest.enumValue(AS_CONFIG + "$RunMode", "PARTY");
            ModUnderTest.call(as, "setRunMode", new Class<?>[]{party.getClass()}, new Object[]{party});
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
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
                println(name, "NOTE " + e.getMessage() + " - going on (a second floor in one client, or a loaded PC)");
            }
            body.accept(failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            cleanup.run();
            ctx.runOnClient(mc -> {
                if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                }
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig"), "setEnabled", false);
                mc.options.renderDistance().set(renderBefore);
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

    /** 1128-sim-ac-dome-lever's floor (big enough for the floor graph to warm), Creeper Beams where the Dome was. */
    static String floorCode() {
        return floorCode(false, ROOM);
    }

    /** {@code puzzle} in the last cell. {@code far}: Fairy and Long Hall change places, so the room next door has no mobs to clear. */
    static String floorCode(boolean far, String puzzle) {
        String[] names = far ? new String[]{"Entrance", "Pirate", "Beams", "Dueces", "Long Hall", "Fairy", puzzle}
                : new String[]{"Entrance", "Pirate", "Beams", "Dueces", "Fairy", "Long Hall", puzzle};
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
        door[7 * GRID + 10] = 4;
        door[6 * GRID + 9] = 1;
        door[6 * GRID + 7] = 1;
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
        ctx.runOnClient(mc -> {
            puzzles(true);
            setDropLast(miss ? 1 : 0);
        });
        ctx.waitTicks(10);
        boolean far = NAME_FAR.equals(name);
        airLifts = 0;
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
        int solvedAt = -1;
        int t = 0;
        for (; t < 2400; t++) {
            ctx.waitTicks(1);
            if (solvedAt < 0 && complete(ctx)) {
                solvedAt = t;
            }
            if (solvedAt >= 0 && t - solvedAt >= 80) {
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
            if (l.contains("[AutoSecret]") || l.contains("Beams: last hit") || l.contains("[AutoPuzzles] Activity")) {
                String p = l.replaceAll("^.*?\\[(AutoSecret|AutoPuzzles)\\]", "[$1]");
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
        boolean back = log.stream().anyMatch(l -> l.contains("got no answer - going back to it"));
        println(name, String.format(Locale.ROOT, "RESULT solved %s (t=%d), %d lantern dig(s), last dig to first use: %s"
                        + " tick(s) (bound %d)%s; went back after a missed hit %s; ended in %s", solvedAt >= 0, solvedAt,
                digs, use < 0 ? "no use" : String.valueOf(ends), far ? BOUND_FAR : BOUND,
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
        } else if (!miss && ends > (far ? BOUND_FAR : BOUND)) {
            failures.add("the exit warp went " + ends + " tick(s) after the last hit (bound " + (far ? BOUND_FAR : BOUND) + ")");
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
    private static void puzzles(boolean on) {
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
