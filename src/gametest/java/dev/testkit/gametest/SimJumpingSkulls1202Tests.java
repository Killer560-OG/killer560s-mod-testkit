package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * The sim puts a starred mob at every spot where Hypixel spawns one. It used to drop a recorded spawn box that its walk check
 * could not reach (pit platforms, ledges): Jumping Skulls, then Drop, held no mob at all, so Auto Clear never cleared them.
 * <ul>
 *   <li><b>1202-sim-jumpingskulls-mobs</b> - Spawn Starred Mobs on, two floors: one drawn, always the same, from every room
 *       that lost mobs that way, and one generated F7 with Jumping Skulls on it (other rooms, other turns). Every mob room
 *       with recorded boxes must hold one mob per box.</li>
 *   <li><b>1222-sim-ac-spawnbox-rooms</b> (cheat build) - each of those rooms but Layers loaded on its own: Auto Clear with
 *       the Spirit Sceptre must kill every one of its starred mobs and end done, never give the room up.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimJumpingSkulls1202Tests implements FabricClientGameTest {

    static final String MOBS = "1202-sim-jumpingskulls-mobs";
    static final String CLEAR = "1222-sim-ac-spawnbox-rooms";
    private static final String LIB = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String BOXES = "com.killer560.hub.bloodrush.BloodRushData";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String ROOM = "Jumping Skulls";
    /** The drawn floor: cell (gz * 6 + gx) of each room's top left tile. Crypt, Doors and Skull are 2 x 1, Layers 2 x 2. */
    private static final Map<Integer, String> DRAWN = Map.of(0, "Entrance", 1, ROOM, 2, "Drop", 3, "Mirror", 6, "Crypt", 8, "Doors",
            12, "Skull", 14, "Layers");
    private static final List<String> SOLO = List.of(ROOM, "Drop", "Mirror", "Crypt", "Doors", "Skull");
    private static final int[] CELLS = {14, 15, 20, 9, 21, 8};

    private final List<String> problems = new ArrayList<>();
    private final List<String> facts = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        List<String> cases = new ArrayList<>();
        if (!Scenario.skip(MOBS)) {
            cases.add(MOBS);
        }
        if (!Scenario.skip(CLEAR)) {
            if (Mod.isCheat()) {
                cases.add(CLEAR);
            } else {
                Scenario.skipped(CLEAR, "Auto Clear is cheat build only");
            }
        }
        if (cases.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            cases.forEach(c -> Scenario.skipped(c, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIB, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIB, "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"), "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        for (String c : cases) {
            problems.clear();
            facts.clear();
            SuiteVerdict.started(c);
            try {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
                if (c.equals(MOBS)) {
                    floors(ctx);
                } else {
                    rooms(ctx);
                }
            } catch (Throwable t) {
                problems.add("threw: " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> SimBloodCampTests.prefs(false, false, false));
                liveMobs(ctx, 0);   // the mob floor switch leaves mobs that were set directly on for the cases behind
                SimMobFloorTests.leave(ctx);
            }
            facts.forEach(f -> System.out.println("[" + c + "] FACT " + f));
            boolean pass = problems.isEmpty();
            String text = String.join("; ", pass ? facts : problems);
            System.out.println("[" + c + "] " + (pass ? "PASS" : "FAIL") + " - " + text);
            Report.caseFinished(c, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
            SuiteVerdict.finished(c);
            if (!pass) {
                SuiteVerdict.failCase(c, new AssertionError(text));
            }
        }
    }

    private void floors(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> SimBloodCampTests.prefs(true, false, false));
        floor(ctx, "drawn floor", ctx.computeOnClient(mc -> (String) ModUnderTest.call(ModUnderTest.staticCall(FLOOR_GEN, "planExplicit",
                new Class<?>[]{Map.class}, new Object[]{DRAWN}), "code", new Class<?>[0], new Object[0])), DRAWN.values());
        String code = null;
        for (int i = 0; i < CELLS.length && code == null; i++) {
            int cell = CELLS[i];
            code = ctx.computeOnClient(mc -> SimMiniSpawn1121Tests.plan(ROOM, cell));
        }
        if (code == null) {
            problems.add(ROOM + " could not be pinned onto a generated F7");
        } else {
            floor(ctx, "generated F7", code, List.of(ROOM));
        }
    }

    /** Builds the floor, waits for the mobs its run places and checks every mob room on it: one mob per recorded box. */
    @SuppressWarnings("unchecked")
    private void floor(ClientGameTestContext ctx, String what, String code, java.util.Collection<String> must) {
        long mark = LogTap.mark();
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
            Consumer<Minecraft> build = c -> ModUnderTest.staticCall(BUILDER, "build", new Class<?>[]{Minecraft.class, String.class},
                    new Object[]{c, code});
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimWorld", "open", new Class<?>[]{Minecraft.class, String.class,
                    Consumer.class, String.class}, new Object[]{mc, code, build, "Generating Floor 7"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        if (!placed(ctx, mark)) {
            problems.add(what + ": no mobs were placed at GO");
            return;
        }
        Map<String, int[]> rooms = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            Map<String, int[]> out = new TreeMap<>();
            for (int r = 0; r < (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[0], new Object[0]); r++) {
                String name = (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
                int[] clay = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
                if (name != null && placedIn(name) >= 0 && boxes(name) > 0) {
                    out.put(name, new int[]{spots(name), boxes(name), clay == null ? -1 : clay[2]});
                }
            }
            return out;
        });
        List<String> row = new ArrayList<>();
        rooms.forEach((name, n) -> {
            row.add(name + " " + n[0] + "/" + n[1] + "@" + n[2]);
            if (n[0] != n[1]) {
                problems.add(what + ": " + name + " (turn " + n[2] + ") holds a mob at " + n[0] + " of its " + n[1] + " spawn boxes");
            }
        });
        facts.add(what + ", mobs/boxes@turn: " + String.join(", ", row));
        for (String name : must) {
            if (!rooms.containsKey(name) && !"Entrance".equals(name)) {
                problems.add(what + ": " + name + " is not a mob room on the built floor");
            }
        }
    }

    private void rooms(ClientGameTestContext ctx) {
        liveMobs(ctx, 1);
        for (String room : SOLO) {
            room(ctx, room);
        }
    }

    /** Standing 1 HP starred mobs in every mob room loaded from now on; 0 turns them off. */
    private static void liveMobs(ClientGameTestContext ctx, int perTile) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIVE, "configure", new Class<?>[]{int.class, double.class, boolean.class,
                boolean.class}, new Object[]{perTile, 1.0, false, true}));
    }

    /** Loads {@code room} on its own with its live mobs and has Auto Clear clear it. */
    @SuppressWarnings("unchecked")
    private void room(ClientGameTestContext ctx, String room) {
        long mark = LogTap.mark();
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        if (!placed(ctx, mark)) {
            problems.add(room + ": no mobs were placed on the load");
            return;
        }
        ctx.waitTicks(60);
        SimMobFloorTests.giveLoadout(ctx);
        List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs"));
        List<SimAutoClearTests.Placed> mobs = SimBloodRushTests.onServer(ctx, (level, sp) -> {
            List<SimAutoClearTests.Placed> out = new ArrayList<>();
            for (UUID[] p : pairs) {
                Entity e = level.getEntity(p[0]);
                if (e != null && e.isAlive()) {
                    out.add(new SimAutoClearTests.Placed(room, false, p[0], e.blockPosition()));
                }
            }
            return out;
        });
        int[] n = ctx.computeOnClient(mc -> new int[]{spots(room), boxes(room)});
        if (n[0] != n[1] || mobs.size() < n[1]) {
            problems.add(room + ": a mob at " + n[0] + " of its " + n[1] + " spawn boxes, " + mobs.size() + " starred mob(s) alive");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        AtomicReference<String> end = new AtomicReference<>("neither done nor given up");
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, room, () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class}, new Object[]{room, (Runnable) () -> end.set("done"),
                        (Consumer<String>) why -> end.set("gave up: " + why)}), t -> { });
        ctx.waitTicks(10);
        Map<UUID, String> after = SimAutoClearTests.aliveReport(ctx, mobs);
        List<String> left = mobs.stream().filter(m -> !"dead".equals(after.get(m.id()))).map(m -> m.at().toShortString()).toList();
        String line = room + ": " + (mobs.size() - left.size()) + " of " + mobs.size() + " mobs dead, " + end.get() + ", " + r.ticks
                + " ticks, " + r.uses + " uses" + (left.isEmpty() ? "" : ", left at " + left);
        facts.add(line);
        if (!left.isEmpty() || !"done".equals(end.get()) || r.uses == 0) {
            problems.add(line);
        }
    }

    /** Waits up to 40 s for the sim's "live mobs placed" line since {@code mark}. */
    private static boolean placed(ClientGameTestContext ctx, long mark) {
        for (int i = 0; i < 800; i += 5) {
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] live mobs placed:"))) {
                return true;
            }
            ctx.waitTicks(5);
        }
        return false;
    }

    /** How many starred mobs the sim put in {@code room}, -1 when it is no mob room. Client thread, as the two below. */
    private static int placedIn(String room) {
        return (Integer) ModUnderTest.staticCall(LIVE, "placedIn", new Class<?>[]{String.class}, new Object[]{room});
    }

    @SuppressWarnings("unchecked")
    private static int spots(String room) {
        return ((Map<String, List<BlockPos>>) ModUnderTest.staticCall(LIVE, "boxSpotsPlaced")).getOrDefault(room, List.of()).size();
    }

    private static int boxes(String room) {
        int[][] b = (int[][]) ModUnderTest.staticCall(BOXES, "boxes", new Class<?>[]{String.class}, new Object[]{room});
        return b == null ? 0 : b.length;
    }
}
