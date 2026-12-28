package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Dungeon Autopilot at a wither door it opened while the next work is on ITS side (mod doorwait-1225, cheat build; his
 * 11:42 AM run of 2026-12-25: the door at cell 71 opened for Boulder, which lies behind a second wither door, then 17 ticks
 * at the falling blocks before the warp back to Old Trap).
 * <p>
 * A drawn floor: Entrance, K, X and a puzzle P in one row, a starred mob in N on K's side, one Wither Key, both doors of X
 * wither doors. The key opens K|X for P (the Autopilot's own rule), none is left for X|P, so the next work is N.
 * <ul>
 *   <li>1225-sim-ap-doorleave: N right below K. Its first warp must go while the door's barriers still stand (they stand 14
 *       ticks), at most {@link #MAX_GO} ticks after they came; the door is clicked once and he gets to N.</li>
 *   <li>1225-sim-ap-doorleave-far: the same with N 2 rooms from K, its chunk never sent to the client (a render distance of
 *       2 from before the world opens; asserted at the door), Interactive Map off and Chunk Cache off.</li>
 * </ul>
 * On the base the first warp goes only once the blocks are gone. The next work BEHIND the door (he waits for it) is
 * 1122-sim-ap-door-go's.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimApDoorLeave1225Tests implements FabricClientGameTest {

    private static final String NEAR = "1225-sim-ap-doorleave";
    private static final String FAR = "1225-sim-ap-doorleave-far";
    private static final int MAX_GO = 10;
    /** 11x11 cells of the drawn row: K is cell 2, X cell 4, P cell 6. */
    private static final int DOOR = 3;
    private static final int DOOR_TO_PUZZLE = 5;
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String AS_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PILOT = "com.killer560.hub.autosecret.DungeonsAutopilot";
    private static final String MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String CACHE_CONFIG = "com.killer560.hub.chunkcache.ChunkCacheConfig";
    private static final String PUZZLES = "com.killer560.hub.autopuzzles.AutoPuzzlesConfig";
    /** Puzzles with an auto that starts by itself, and that auto's switch. */
    private static final Map<String, String> AUTOS = new LinkedHashMap<>(Map.of("Boulder", "setAutoBoulderEnabled"));
    private static final List<String> LIKED = List.of("Gravel", "Logs", "Painting", "Steps", "Leaves", "Long Hall", "Dip", "Hall",
            "Mirror", "Melon", "Slabs", "Diagonal");

    static {
        AUTOS.put("Three Weirdos", "setAutoWeirdosEnabled");
        AUTOS.put("Tic Tac Toe", "setAutoTicTacToeEnabled");
        AUTOS.put("Water Board", "setAutoWaterEnabled");
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> rows = new ArrayList<>();
        for (String n : List.of(NEAR, FAR)) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && Scenario.named(n)) {
                rows.add(n);
            }
        }
        if (rows.isEmpty()) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            rows.forEach(n -> Scenario.skipped(n, "legit jar: no Dungeon Autopilot"));
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            rows.forEach(n -> Scenario.skipped(n, "needs real room captures and room database"));
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        boolean cacheBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.call(ModUnderTest.config(CACHE_CONFIG),
                "isEnabled", new Class<?>[0], new Object[0]));
        List<String> failed = new ArrayList<>();
        for (String name : rows) {
            List<String> failures = new ArrayList<>();
            String said = "";
            try {
                said = body(ctx, failures, name, name.equals(FAR));
            } catch (Throwable t) {
                failures.add("threw " + t);
                t.printStackTrace(System.out);
            } finally {
                ctx.runOnClient(mc -> {
                    ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{false});
                    ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class}, new Object[]{"test over", true});
                    ModUnderTest.staticCall(AUTO, "cancel");
                    ModUnderTest.set(ModUnderTest.config(PUZZLES), "setAutoPuzzlesMasterEnabled", false);
                    ModUnderTest.set(ModUnderTest.config(CACHE_CONFIG), "setEnabled", cacheBefore);
                    mc.options.renderDistance().set(renderBefore);
                });
                clearOnEntry(ctx, true);
                SimKeyDoorTests.leave(ctx);
            }
            String detail = failures.isEmpty() ? said : String.join("; ", failures);
            System.out.println("[" + name + "] " + (failures.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
            Report.caseStarted(name);
            Report.caseFinished(name, failures.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
            SuiteVerdict.finished(name);
            if (!failures.isEmpty()) {
                failed.add(name + ": " + detail);
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static String body(ClientGameTestContext ctx, List<String> failures, String name, boolean far) {
        // ---- the drawn floor ----
        List<String> ones = ctx.computeOnClient(mc -> LIKED.stream().filter(SimApDoorLeave1225Tests::oneCell).toList());
        String puzzle = ctx.computeOnClient(mc -> AUTOS.keySet().stream().filter(SimApDoorLeave1225Tests::oneCell).findFirst()
                .orElse(null));
        List<String> down = far ? ctx.computeOnClient(mc -> joined(ones)) : ones.subList(2, Math.min(3, ones.size()));
        if (puzzle == null || ones.size() < 3 || down.size() != (far ? 2 : 1)) {
            failures.add("the premise failed: one-cell rooms " + ones + ", down from K " + down + ", puzzle " + puzzle);
            return "";
        }
        Map<Integer, String> drawn = new LinkedHashMap<>();
        drawn.put(0, "Entrance");
        drawn.put(1, ones.get(0));
        drawn.put(2, ones.get(1));
        drawn.put(3, puzzle);
        for (int i = 0; i < down.size(); i++) {
            drawn.put(i * 6 + 7, down.get(i));
        }
        String beyond = ones.get(1);
        String goal = down.get(down.size() - 1);
        println(name, "drawn " + drawn + "; opened for " + puzzle + ", next work " + goal);
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(far ? 2 : 16);   // the login tells the server
            ModUnderTest.staticCall(SIM + "SimState", "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
            ModUnderTest.staticCall(SIM + "SimMobFloor", "setEnabled", new Class<?>[]{boolean.class}, new Object[]{false});
            Object map = ModUnderTest.config(MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", !far);
            ModUnderTest.set(ModUnderTest.config(CACHE_CONFIG), "setEnabled", false);
        });
        clearOnEntry(ctx, false);
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> SimAcDoorFace1202Tests.buildPinned(mc,
                new SimAcDoorFace1202Tests.Pin(name, drawn, beyond, 0, puzzle))));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        FloorChunks.await(ctx);
        loadout(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM + "SimKeys", "clear");
            ModUnderTest.staticCall(SIM + "SimRun", "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall(SIM + "SimBuilder", "entranceDoor")});
        });
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM + "SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);

        // ---- only N is left on his side; both doors of X are wither doors, one key ----
        SimAutoClearTests.Room n = null;
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.name().equals(goal)) {
                n = r;
            } else if (r.mob()) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimRoomState", "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        int doors = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM + "SimDoors", "witherDoorsAround",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, beyond}));
        ctx.waitTicks(40);
        int placed = n == null ? 0 : SimAutoClearTests.spawnIn(ctx, n, 1, false).size();
        long keyMark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimKeys", "drop", new Class<?>[]{Minecraft.class, Vec3.class,
                boolean.class}, new Object[]{mc, mc.player.position(), false}));
        boolean haveKey = false;
        for (int i = 0; i < 100 && !haveKey; i++) {
            ctx.waitTicks(1);
            haveKey = saw(keyMark, "has obtained Wither Key!");
        }
        if (doors != 2 || placed != 1 || !haveKey) {
            failures.add("the premise failed: " + doors + " wither door(s) round " + beyond + ", " + placed + " mob(s) in " + goal
                    + ", key " + haveKey);
            return "";
        }

        // ---- the run ----
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        SimAutopilotTests.writeRoutes(ctx, Map.of());
        ctx.runOnClient(mc -> {
            Object ac = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(ac, "setEnabled", true);
            ModUnderTest.set(ac, "setHyperionHops", true);
            ModUnderTest.set(ac, "setWalkWhenFaster", false);
            Object as = ModUnderTest.config(AS_CONFIG);
            Object solo = ModUnderTest.enumValue(AS_CONFIG + "$Mode", "SOLO_300");
            ModUnderTest.call(as, "setMode", new Class<?>[]{solo.getClass()}, new Object[]{solo});
            Object none = ModUnderTest.enumValue(AS_CONFIG + "$BloodRush", "NONE");
            ModUnderTest.call(as, "setBloodRush", new Class<?>[]{none.getClass()}, new Object[]{none});
            ModUnderTest.set(as, "setBloodFirst", false);
            ModUnderTest.set(as, "setAutoClearRooms", true);
            ModUnderTest.set(as, "setDoPuzzles", true);
            Object auto = ModUnderTest.config(PUZZLES);
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, AUTOS.get(puzzle), true);
        });
        BlockPos center = new BlockPos(n.x(), 0, n.z());
        if (far) {
            // The door falls 3 s into this run: he starts in K with the floor graph worked out, as it is minutes into a real one.
            BlockPos stand = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(
                    "com.killer560.hub.livemap.autoclear.TeleportUtils", "nearestEtherwarpablePlanned", new Class<?>[]{BlockPos.class},
                    new Object[]{ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class}, new Object[]{2})}));
            long warm = LogTap.mark();
            SimAcLooking1127.teleport(ctx, stand.above());
            for (int i = 0; i < 300 && !saw(warm, "floor graph warm: "); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(40);
        }
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(PILOT, "setOn", new Class<?>[]{boolean.class}, new Object[]{true}));
        int barrier = -1;
        int air = -1;
        int go = -1;
        int in = -1;
        int uses = 0;
        boolean loadedAtDoor = false;
        BlockPos block = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{DOOR}));
        for (int t = 0; t < 1600 && in < 0; t++) {
            ctx.waitTicks(1);
            int[] now = ctx.computeOnClient(mc -> new int[]{
                    mc.level.getBlockState(block).is(net.minecraft.world.level.block.Blocks.BARRIER) ? 1 : 0,
                    mc.level.getBlockState(block).isAir() ? 1 : 0,
                    (Integer) ModUnderTest.staticCall("com.killer560.hub.util.RightClick", "itemUsesSent"),
                    goal.equals(roomAt(mc)) ? 1 : 0, loaded(mc, center) ? 1 : 0});
            if (barrier < 0 && now[0] == 1) {
                barrier = t;
                uses = now[2];
                loadedAtDoor = now[4] == 1;
            }
            if (barrier >= 0) {
                air = air < 0 && now[1] == 1 ? t : air;
                go = go < 0 && now[2] > uses ? t : go;
                in = now[3] == 1 ? t : in;
            }
        }
        int clicks = (int) LogTap.since(mark).stream().filter(l -> l.contains("opening the wither door at cell " + DOOR + " (click"))
                .count();
        boolean left = saw(mark, "the next work is on this side of it - not waiting for it");
        boolean secondShut = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(LAYOUT, "doorShut",
                new Class<?>[]{int.class, boolean.class}, new Object[]{DOOR_TO_PUZZLE, false}));
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[Autopilot]") && l.contains("pick") || l.contains("WITHER door")) {
                println(name, "  log: " + l.replaceAll("^.*?(\\[Autopilot\\]|\\[AutoSecret\\]|\\[CHAT\\])", "$1"));
            }
        }
        String said = "first warp " + (go < 0 ? "never" : go - barrier + " tick(s) after the barriers came") + ", they stood "
                + (air < 0 ? "on" : air - barrier + " tick(s)") + ", in " + goal + (in < 0 ? " never" : " after " + (in - barrier))
                + ", " + clicks + " click(s), left the falling door " + left + ", the door to " + puzzle + " shut " + secondShut
                + (far ? ", " + goal + " on the client at the door " + loadedAtDoor : "");
        println(name, said);
        if (barrier < 0) {
            failures.add("the premise failed: the wither door was never opened");
        } else if (far && loadedAtDoor) {
            failures.add("the premise failed: " + goal + "'s chunk is on the client, nothing is far");
        } else if (go < 0 || go - barrier > MAX_GO || !left) {
            failures.add("it stood at the falling door with its next work on this side: " + said);
        } else if (in < 0 || clicks != 1 || !secondShut) {
            failures.add("the trip after the door went wrong: " + said);
        }
        return said;
    }

    /** The two rooms down from K for -far. The floor is drawn unturned: the first needs doorways north and south, N one north. */
    private static List<String> joined(List<String> ones) {
        List<String> pool = new ArrayList<>(ones.subList(Math.min(2, ones.size()), ones.size()));
        for (Object o : (List<?>) ModUnderTest.staticCall(SIM + "RoomLibrary", "names")) {
            String room = (String) o;
            if (!ones.contains(room) && oneCell(room) && "NORMAL".equalsIgnoreCase((String) ModUnderTest.staticCall(
                    SIM + "SimFloorGen", "typeOf", new Class<?>[]{String.class}, new Object[]{room}))) {
                pool.add(room);
            }
        }
        String mid = pool.stream().filter(r -> opens(r, 0) && opens(r, 2)).findFirst().orElse(null);
        String last = pool.stream().filter(r -> !r.equals(mid) && opens(r, 0)).findFirst().orElse(null);
        return mid == null || last == null ? List.of() : List.of(mid, last);
    }

    /** Whether the unturned room has a doorway on {@code side} (RoomDoors: 0 north, 2 south). */
    private static boolean opens(String room, int side) {
        Object mask = ModUnderTest.staticCall(SIM + "RoomDoors", "of", new Class<?>[]{String.class}, new Object[]{room});
        return mask != null && ((java.util.Set<?>) ModUnderTest.call(mask, "edges", new Class<?>[0], new Object[0])).stream()
                .anyMatch(e -> (Integer) ModUnderTest.staticCall(SIM + "RoomDoors", "sideOf", new Class<?>[]{int.class},
                        new Object[]{e}) == side);
    }

    private static boolean oneCell(String room) {
        Class<?>[] s = {String.class};
        Object[] a = {room};
        String type = (String) ModUnderTest.staticCall(SIM + "SimFloorGen", "typeOf", s, a);
        return (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isUsable", s, a)
                && (Integer) ModUnderTest.staticCall(SIM + "RoomLibrary", "cellFootprint", s, a) == 1
                && ("NORMAL".equalsIgnoreCase(type) || "PUZZLE".equalsIgnoreCase(type));
    }

    /** Asked of the chunk source: ClientLevel.hasChunk says yes for every chunk. */
    private static boolean loaded(Minecraft mc, BlockPos at) {
        return mc.level.getChunkSource().hasChunk(at.getX() >> 4, at.getZ() >> 4);
    }

    private static String roomAt(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                new Object[]{mc.player.getX(), mc.player.getZ()});
        return r < 0 ? null : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r});
    }

    private static boolean saw(long mark, String needle) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(needle));
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "SimMobs", "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    private static void loadout(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION", "BAT_WAND"};
                    for (int i = 0; i < 36; i++) {
                        sp.getInventory().setItem(i, i >= ids.length ? ItemStack.EMPTY : (ItemStack) ModUnderTest.staticCall(
                                SIM + "SimItems", "build", new Class<?>[]{String.class}, new Object[]{ids[i]}));
                    }
                }
                given.set(sp != null);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
    }

    private static void println(String name, String line) {
        System.out.println("[" + name + "] " + line);
    }
}
