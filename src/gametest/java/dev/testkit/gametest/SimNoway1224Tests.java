package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * "No way" answers the etherwarp planner should not repeat or believe.
 * <ul>
 * <li>1224-sim-tomb-locked: a tomb in a room behind a locked door is searched for once, then left.
 * <li>1224-sim-tomb-locked-cleared: a room checked off with such a tomb beside it is done at once: no search, no
 *     give-up, the tomb noted for Autopilot's last step.
 * <li>1224-sim-tomb-unlocked: once that door is open, the next clear of the room takes the tomb.
 * <li>1224-sim-path-noedges: a start node left with no edges does not end the search; he aims from where he stands.
 * <li>1224-sim-path-nolanding: a first warp that reaches no landing at all is not a proof that there is no way.
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimNoway1224Tests implements FabricClientGameTest {

    private static final String LOCKED = "1224-sim-tomb-locked";
    private static final String UNLOCKED = "1224-sim-tomb-unlocked";
    private static final String CHECKED = "1224-sim-tomb-locked-cleared";
    private static final String NO_EDGES = "1224-sim-path-noedges";
    private static final String NO_LANDING = "1224-sim-path-nolanding";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String PATHFINDER = "com.killer560.hub.livemap.autoclear.EtherwarpPathfinder";
    private static final int GRID = 11;

    private final List<String> all = new ArrayList<>();
    /** What the case's blocks replaced, so a door can be opened again. */
    private final Map<BlockPos, BlockState> replaced = new LinkedHashMap<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        boolean tomb = !Scenario.skip(LOCKED) || !Scenario.skip(UNLOCKED) || !Scenario.skip(CHECKED);
        boolean edges = !Scenario.skip(NO_EDGES);
        boolean landing = !Scenario.skip(NO_LANDING);
        if (System.getProperty("testkit.scenario", "").isBlank() || !tomb && !edges && !landing) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            for (String n : List.of(LOCKED, CHECKED, UNLOCKED, NO_EDGES, NO_LANDING)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "Auto Clear is cheat build only");
            }
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            for (String n : List.of(LOCKED, CHECKED, UNLOCKED, NO_EDGES, NO_LANDING)) {
                if (!Scenario.skip(n)) Scenario.skipped(n, "needs real room captures and room database");
            }
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomLibrary", "isReady"), 2400);
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        if (tomb) run(ctx, List.of(LOCKED, CHECKED, UNLOCKED), this::tomb);
        if (edges) run(ctx, List.of(NO_EDGES), this::noEdges);
        if (landing) run(ctx, List.of(NO_LANDING), this::noLanding);
        if (!all.isEmpty()) {
            throw new AssertionError(all.size() + " problem(s): " + String.join("; ", all));
        }
    }

    private interface Body {
        void run(ClientGameTestContext ctx);
    }

    private void run(ClientGameTestContext ctx, List<String> names, Body body) {
        List<String> done = new ArrayList<>();
        rows = done;
        replaced.clear();
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"}));
            clearOnEntry(ctx, false);
            body.run(ctx);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            for (String n : names) {
                if (!done.contains(n)) row(n, false, "threw: " + t);
            }
        } finally {
            clearOnEntry(ctx, true);
            SimMobFloorTests.leave(ctx);
        }
    }

    private List<String> rows;

    // ------------------------------------------------------------------------------------------------ the tomb

    private record Tomb(String room, String type, BlockPos anchor, List<BlockPos> blocks, int dx, int dz, int tile, int beyond) {
    }

    private void tomb(ClientGameTestContext ctx) {
        Tomb t = null;
        for (String room : List.of("Chambers", "Banners", "Flags", "Logs", "Duncan", "Supertall", "Rails")) {
            build(ctx, room);
            t = edgeTomb(ctx, room);
            if (t != null) break;
        }
        if (t == null) {
            throw new AssertionError("premise: no room has a tomb near an outer edge");
        }
        Tomb tomb = t;
        String other = tomb.room().equals("Altar") ? "Banners" : "Altar";
        System.out.println("[noway-1224] tomb " + tomb);
        // A platform in the empty tile beyond the edge, a corridor from it to the tomb: the platform reads as another
        // room, the box across the corridor is the shut door.
        BlockPos mid = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{tomb.beyond()}));
        int floor = tomb.blocks().stream().mapToInt(BlockPos::getY).min().orElseThrow() - 1;
        int lidTop = tomb.blocks().stream().mapToInt(BlockPos::getY).max().orElseThrow();
        BlockPos a = tomb.anchor();
        boolean alongX = tomb.dx() != 0;
        int cross = alongX ? a.getZ() : a.getX();
        BlockPos stand = alongX ? new BlockPos(mid.getX(), floor + 1, cross) : new BlockPos(cross, floor + 1, mid.getZ());
        Map<BlockPos, BlockState> dig = new LinkedHashMap<>();
        int sign = alongX ? tomb.dx() : tomb.dz();
        int from = (alongX ? a.getX() : a.getZ());
        int to = (alongX ? stand.getX() : stand.getZ()) + sign * 4;
        for (int along = from; along != to + sign; along += sign) {
            for (int c = cross - 3; c <= cross + 3; c++) {
                for (int y = floor; y <= floor + 7; y++) {
                    BlockPos p = alongX ? new BlockPos(along, y, c) : new BlockPos(c, y, along);
                    if (!tomb.blocks().contains(p)) {
                        dig.put(p, y == floor ? Blocks.STONE_BRICKS.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    }
                }
            }
        }
        // the tomb's own base keeps what the capture had
        for (BlockPos p : tomb.blocks()) {
            dig.remove(p.below());
        }
        place(ctx, dig);
        // A roof over platform and corridor: open sky reads as outside the rooms, and a trip from there never gets the
        // locked-door answer.
        Map<BlockPos, BlockState> roof = new LinkedHashMap<>();
        for (BlockPos p : dig.keySet()) {
            roof.put(new BlockPos(p.getX(), floor + 9, p.getZ()), Blocks.BARRIER.defaultBlockState());
        }
        place(ctx, roof);
        Map<BlockPos, BlockState> box = new LinkedHashMap<>();
        int x0 = tomb.blocks().stream().mapToInt(BlockPos::getX).min().orElseThrow() - 6;
        int x1 = tomb.blocks().stream().mapToInt(BlockPos::getX).max().orElseThrow() + 6;
        int z0 = tomb.blocks().stream().mapToInt(BlockPos::getZ).min().orElseThrow() - 6;
        int z1 = tomb.blocks().stream().mapToInt(BlockPos::getZ).max().orElseThrow() + 6;
        // the wall facing the platform stands on the tile boundary: a spot in the doorway reads as the platform's room, and
        // a trip to one is refused for no way, not for the door
        BlockPos own = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter",
                new Class<?>[]{int.class}, new Object[]{tomb.tile()}));
        int edge = ((alongX ? mid.getX() : mid.getZ()) + (alongX ? own.getX() : own.getZ())) / 2;
        if (alongX) {
            if (tomb.dx() < 0) x0 = edge; else x1 = edge;
        } else {
            if (tomb.dz() < 0) z0 = edge; else z1 = edge;
        }
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                for (int y = floor - 5; y <= lidTop + 5; y++) {
                    if (x == x0 || x == x1 || z == z0 || z == z1 || y == lidTop + 5) {
                        box.put(new BlockPos(x, y, z), Blocks.BARRIER.defaultBlockState());
                    }
                }
            }
        }
        replaced.clear();
        place(ctx, box);
        Map<BlockPos, BlockState> open = new LinkedHashMap<>(replaced);
        int door = publish(ctx, tomb, other);
        BlockPos lock = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{door}));
        open.put(lock, Blocks.AIR.defaultBlockState());
        place(ctx, Map.of(lock, Blocks.COAL_BLOCK.defaultBlockState()));
        SimMobFloorTests.teleport(ctx, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        ctx.waitTicks(60);
        loadout(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "princeReset"));
        List<String> log = clear(ctx, other, stand.offset(tomb.dz() * 2, 0, tomb.dx() * 2));
        long trips = count(log, "Prince: etherwarp to ");
        boolean wasLocked = has(log, "every door on the way reads as locked") || has(log, "reads as locked or missing");
        boolean ok = trips == 1 && wasLocked && !has(log, "opened (");
        row(LOCKED, ok, trips + " trip(s) to the tomb (1 wanted), locked-door refusal seen " + wasLocked + ", opened "
                + has(log, "opened ("));

        checkedOff(ctx, other, stand, stand.offset(tomb.dz() * 2, 0, tomb.dx() * 2));

        place(ctx, open);
        SimMobFloorTests.teleport(ctx, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        ctx.waitTicks(60);
        loadout(ctx);
        // the next room over is checked off by now: clear the tomb's own room, a mob just inside its open door
        BlockPos inside = alongX ? new BlockPos(edge - tomb.dx() * 2, stand.getY(), cross)
                : new BlockPos(cross, stand.getY(), edge - tomb.dz() * 2);
        List<String> second = clear(ctx, tomb.room(), inside);
        boolean boomed = has(second, "Superboom 1 on the tomb");
        boolean opened = has(second, "opened (");
        row(UNLOCKED, boomed && opened, "door open again: Superboom on the tomb " + boomed + ", opened " + opened
                + ", " + count(second, "Prince: etherwarp to ") + " trip(s)");
    }

    /** The door still shut: the map checks the room off while the clear is on its tomb. */
    private void checkedOff(ClientGameTestContext ctx, String room, BlockPos stand, BlockPos mob) {
        String state = "com.killer560.hub.roomsim.SimRoomState";
        SimMobFloorTests.teleport(ctx, stand.getX() + 0.5, stand.getY(), stand.getZ() + 0.5);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(state, "clearRoom", new Class<?>[]{String.class}, new Object[]{room}));
        ctx.waitTicks(60);
        loadout(ctx);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(AUTO, "princeReset");
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, mob, k});
        });
        ctx.waitTicks(10);
        // The first search's mob is dead, so the sim checked the room off again; only now, with a live one, does it stay off.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(state, "clearRoom", new Class<?>[]{String.class}, new Object[]{room}));
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> { }, (Consumer<String>) why -> { }}));
        for (int i = 0; i < 100 && !has(LogTap.since(mark), "in or beside " + room + " - opening it"); i++) {
            ctx.waitTicks(1);
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(state, "markCleared", new Class<?>[]{String.class}, new Object[]{room}));
        int ticks = 0;
        while (ticks < 600 && (Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AUTO, "isBusy"))) {
            ctx.waitTicks(1);
            ticks++;
        }
        List<String> log = LogTap.since(mark);
        boolean noted = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AUTO, "princeLaterHas",
                new Class<?>[]{String.class}, new Object[]{room}));
        boolean opening = has(log, "in or beside " + room + " - opening it");
        boolean cleared = has(log, "room cleared: " + room);
        boolean gave = has(log, "gave up on " + room);
        long roams = count(log, "[AutoClear] roam ");
        for (String l : log) {
            if (l.contains("Prince") || l.contains("room cleared") || l.contains("gave up") || l.contains("roam")) {
                System.out.println("[noway-1224]   " + l);
            }
        }
        row(CHECKED, opening && cleared && !gave && roams == 0 && noted && ticks <= 60, "tomb step began " + opening
                + ", done as cleared " + cleared + " " + ticks + " tick(s) after the checkmark, gave up " + gave + ", "
                + roams + " roam(s), tomb noted for later " + noted);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(state, "clearRoom", new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** A tomb near an outer edge of the room built, with an empty tile beyond; a prince's first. It stays within
     *  {@code PRINCE_BESIDE} of the next room, which is how a clear of that room picks it up. */
    private Tomb edgeTomb(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = (Integer) invoke(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                    mc.player.getX(), mc.player.getZ());
            if (r < 0) return null;
            int[] tiles = (int[]) invoke(layout, "tiles", new Class<?>[]{int.class}, r);
            java.util.Set<Integer> own = new java.util.HashSet<>();
            for (int t : tiles) own.add(t);
            Tomb best = null;
            for (int tile : tiles) {
                BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                        new Object[]{tile});
                int[] b = {c.getX() - 15, c.getZ() - 15, c.getX() + 15, c.getZ() + 15};
                List<?> found = (List<?>) ModUnderTest.staticCall("com.killer560.hub.secretwaypoints.CryptScanner", "scan",
                        new Class<?>[]{net.minecraft.world.level.Level.class, int[].class}, new Object[]{mc.level, b});
                for (Object f : found) {
                    String type = String.valueOf(invoke(f, "type", new Class<?>[0]));
                    BlockPos anchor = (BlockPos) invoke(f, "anchor", new Class<?>[0]);
                    @SuppressWarnings("unchecked")
                    List<BlockPos> blocks = (List<BlockPos>) invoke(f, "blocks", new Class<?>[0]);
                    int[][] dirs = {{-1, 0, anchor.getX() - b[0]}, {1, 0, b[2] - anchor.getX()},
                            {0, -1, anchor.getZ() - b[1]}, {0, 1, b[3] - anchor.getZ()}};
                    for (int[] d : dirs) {
                        int gx = tile % GRID + d[0] * 2, gz = tile / GRID + d[1] * 2;
                        // every block two or more inside the tile boundary on that side, where the shut wall goes
                        int edge = (d[0] != 0 ? c.getX() : c.getZ()) + (d[0] + d[1]) * 16;
                        if (blocks.stream().anyMatch(p -> (edge - (d[0] != 0 ? p.getX() : p.getZ())) * (d[0] + d[1]) < 2)) {
                            continue;
                        }
                        if (d[2] < 0 || d[2] > 4 || gx < 0 || gz < 0 || gx >= GRID || gz >= GRID
                                || own.contains(gz * GRID + gx)) {
                            continue;
                        }
                        Tomb t = new Tomb(room, type, anchor.immutable(), List.copyOf(blocks), d[0], d[1], tile, gz * GRID + gx);
                        if (best == null || !best.type().equals("PRINCE") && type.equals("PRINCE")) best = t;
                    }
                }
            }
            return best;
        });
    }

    /** The room as room 0 (it keeps its clay corner), the platform's tile as room 1, a wither door between. */
    private static int publish(ClientGameTestContext ctx, Tomb tomb, String other) {
        return ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = (Integer) invoke(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                    (double) tomb.anchor().getX(), (double) tomb.anchor().getZ());
            int[] tiles = (int[]) invoke(layout, "tiles", new Class<?>[]{int.class}, r);
            int[] cells = new int[GRID * GRID];
            java.util.Arrays.fill(cells, -1);
            for (int t : tiles) cells[t] = 0;
            for (int i : tiles) {
                for (int j : tiles) {
                    int ax = i % GRID, az = i / GRID, bx = j % GRID, bz = j / GRID;
                    if (Math.abs(ax - bx) + Math.abs(az - bz) == 2 && (ax == bx || az == bz)
                            || Math.abs(ax - bx) == 2 && Math.abs(az - bz) == 2 && tiles.length == 4) {
                        cells[(az + bz) / 2 * GRID + (ax + bx) / 2] = 0;
                    }
                }
            }
            cells[tomb.beyond()] = 1;
            int door = (tomb.tile() + tomb.beyond()) / 2;
            int[] doors = new int[GRID * GRID];
            doors[door] = 2;
            int[][] clay = new int[2][];
            for (Object p : (Iterable<?>) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomIndex", "placed")) {
                if (tomb.room().equals(invoke(p, "name", new Class<?>[0]))) {
                    clay[0] = new int[]{(Integer) invoke(p, "clayX", new Class<?>[0]), (Integer) invoke(p, "clayZ", new Class<?>[0]),
                            (Integer) invoke(p, "rotation", new Class<?>[0])};
                }
            }
            clay[1] = clay[0];
            ModUnderTest.staticCall("com.killer560.hub.livemap.LiveMapFeature", "publishSimFloor",
                    new Class<?>[]{int[].class, int[].class, String[].class, int[][].class, boolean.class},
                    new Object[]{cells, doors, new String[]{tomb.room(), other}, clay, false});
            return door;
        });
    }

    /** One starred zombie beside him, then {@code clearRoom(room)} to its end; its log lines. */
    private List<String> clear(ClientGameTestContext ctx, String room, BlockPos mob) {
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class, k.getClass()},
                    new Object[]{mc, mob, k});
            Object cfg = ModUnderTest.config("com.killer560.hub.autoclear.AutoClearConfig");
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        ctx.waitTicks(10);
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClearTests.runCase(ctx, room, () -> ModUnderTest.staticCall(AUTO, "clearRoom",
                new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room, (Runnable) () -> { }, (Consumer<String>) gaveUp::set}));
        ctx.waitTicks(10);
        List<String> log = LogTap.since(mark);
        System.out.println("[noway-1224] clear " + room + ": " + r + "; onGiveUp=" + gaveUp.get());
        for (String l : log) {
            if (l.contains("Prince") || l.contains("[Path]") || l.contains("Failed after") || l.contains("Sim superboom")) {
                System.out.println("[noway-1224]   " + l);
            }
        }
        return log;
    }

    // ------------------------------------------------------------------------------------------------ the planner

    /** Three platforms in the empty tile west of the room: from S a wall hides G, and M sees both. */
    private BlockPos[] platforms(ClientGameTestContext ctx) {
        build(ctx, "Banners");
        BlockPos s = ctx.computeOnClient(mc -> {
            var p = mc.player.blockPosition();
            int x = p.getX();
            while (x > p.getX() - 200 && !empty(mc.level, x - 30, p.getZ())) x -= 8;
            return new BlockPos(x - 30, p.getY() - 1, p.getZ());
        });
        BlockPos m = s.offset(0, 0, 12), g = s.offset(10, 0, 0);
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        for (BlockPos c : List.of(s, m, g)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    b.put(c.offset(dx, 0, dz), Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
        }
        for (int dz = -12; dz <= 4; dz++) {
            for (int dy = -3; dy <= 8; dy++) {
                b.put(s.offset(4, dy, dz), Blocks.BARRIER.defaultBlockState());
            }
        }
        place(ctx, b);
        SimMobFloorTests.teleport(ctx, s.getX() + 0.5, s.getY() + 1, s.getZ() + 0.5);
        loadout(ctx);
        ctx.waitTicks(200);
        return new BlockPos[]{s, g};
    }

    private static boolean empty(net.minecraft.client.multiplayer.ClientLevel level, int x, int z) {
        for (int y = 40; y < 180; y += 1) {
            if (!level.getBlockState(new BlockPos(x, y, z)).isAir()) return false;
        }
        return true;
    }

    private void noEdges(ClientGameTestContext ctx) {
        BlockPos[] at = platforms(ctx);
        BlockPos s = at[0], g = at[1];
        String emptied = ctx.computeOnClient(mc -> emptyEdges(s));
        List<String> log = plan(ctx, g);
        boolean there = on(ctx, g);
        // the control: the same trip with the node's edges back, so the goal is proven reachable
        SimMobFloorTests.teleport(ctx, s.getX() + 0.5, s.getY() + 1, s.getZ() + 0.5);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> restoreEdges());
        plan(ctx, g);
        boolean control = on(ctx, g);
        row(NO_EDGES, emptied.startsWith("ok") && control && there, "start node " + emptied + "; arrived with it emptied "
                + there + ", with its edges back " + control + "; " + pathLines(log));
    }

    private void noLanding(ClientGameTestContext ctx) {
        BlockPos[] at = platforms(ctx);
        BlockPos s = at[0], g = at[1];
        Map<BlockPos, BlockState> b = new LinkedHashMap<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dy = 1; dy <= 6; dy++) {
                    if (dx != 0 || dz != 0 || dy > 2) b.put(s.offset(dx, dy, dz), Blocks.BARRIER.defaultBlockState());
                }
            }
        }
        // a skull in his feet block: the block under him is then no landing either, so the first warp reaches nothing
        b.put(s.above(), Blocks.SKELETON_SKULL.defaultBlockState());
        place(ctx, b);
        ctx.waitTicks(200);
        List<String> log = plan(ctx, g);
        boolean zero = has(log, "start 0 landing(s)") || has(log, "0 landing(s) worked out");
        boolean unproven = has(log, "not a proof of no way");
        boolean proof = has(log, "not trying room by room");
        row(NO_LANDING, zero && unproven && !proof, "0 landings " + zero + ", called unproven " + unproven
                + ", taken as proof " + proof + "; " + pathLines(log));
    }

    private static List<String> plan(ClientGameTestContext ctx, BlockPos to) {
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "etherPath",
                new Class<?>[]{BlockPos.class, Runnable.class}, new Object[]{to, null}));
        ctx.waitTicks(100);
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("[Path]") || l.contains("Failed after")) System.out.println("[noway-1224]   " + l);
        }
        return log;
    }

    private static String pathLines(List<String> log) {
        return log.stream().filter(l -> l.contains("Failed after") || l.contains("running "))
                .map(l -> l.substring(l.indexOf("] ") + 2)).limit(2).toList().toString();
    }

    private static boolean on(ClientGameTestContext ctx, BlockPos block) {
        return ctx.computeOnClient(mc -> mc.player.blockPosition().equals(block.above()));
    }

    private static final List<Object[]> EMPTIED = new ArrayList<>();

    /** Leaves the node under him, in every floor graph, with no edges. "ok ..." when one was found. */
    private static String emptyEdges(BlockPos s) {
        EMPTIED.clear();
        try {
            Field f = Class.forName(PATHFINDER).getDeclaredField("graph");
            f.setAccessible(true);
            Object graphs = f.get(null);
            long key = (Long) ModUnderTest.staticCall("com.killer560.hub.livemap.autoclear.EtherSearch", "pack",
                    new Class<?>[]{int.class, int.class, int.class}, new Object[]{s.getX(), s.getY(), s.getZ()});
            StringBuilder out = new StringBuilder();
            for (String which : new String[]{"full", "quick"}) {
                Object g = read(graphs, which);
                if (g == null) continue;
                Method find = g.getClass().getDeclaredMethod("find", long.class);
                find.setAccessible(true);
                int u = (Integer) find.invoke(g, key);
                int[][] to = (int[][]) read(g, "eTo");
                if (u < 0 || to[u] == null || to[u].length == 0) {
                    out.append(which).append(" had no node there; ");
                    continue;
                }
                float[][] yaw = (float[][]) read(g, "eYaw");
                float[][] pitch = (float[][]) read(g, "ePitch");
                EMPTIED.add(new Object[]{g, u, to[u], yaw[u], pitch[u]});
                out.append(which).append(" node ").append(u).append(" had ").append(to[u].length).append(" edge(s); ");
                to[u] = new int[0];
                yaw[u] = new float[0];
                pitch[u] = new float[0];
            }
            return (EMPTIED.isEmpty() ? "not found: " : "ok: ") + out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void restoreEdges() {
        try {
            for (Object[] e : EMPTIED) {
                int u = (Integer) e[1];
                int[][] to = (int[][]) read(e[0], "eTo");
                if (to[u] != null && to[u].length > 0) continue;
                to[u] = (int[]) e[2];
                ((float[][]) read(e[0], "eYaw"))[u] = (float[]) e[3];
                ((float[][]) read(e[0], "ePitch"))[u] = (float[]) e[4];
            }
        } catch (ReflectiveOperationException ex) {
            throw new AssertionError(ex);
        }
    }

    private static Object read(Object on, String field) throws ReflectiveOperationException {
        Field f = on.getClass().getDeclaredField(field);
        f.setAccessible(true);
        return f.get(on);
    }

    // ------------------------------------------------------------------------------------------------- the world

    private static void build(ClientGameTestContext ctx, String room) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> mc.player != null && mc.player.onGround()
                && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 1800);
        ctx.waitTicks(60);
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** Sets the blocks on the server in one go, keeps what stood there in {@link #replaced}. */
    private void place(ClientGameTestContext ctx, Map<BlockPos, BlockState> blocks) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                ServerLevel level = (ServerLevel) server.getPlayerList().getPlayer(me).level();
                blocks.forEach((p, state) -> {
                    replaced.putIfAbsent(p, level.getBlockState(p));
                    level.setBlock(p, state, 2);
                });
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 600);
        ctx.waitTicks(20);
    }

    private static void loadout(ClientGameTestContext ctx) {
        SimMobFloorTests.giveItems(ctx, "ASPECT_OF_THE_VOID", "HYPERION", "SUPERBOOM_TNT");
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.waitTicks(5);
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    private static Object invoke(Object on, String method, Class<?>[] types, Object... args) {
        try {
            Method m = on.getClass().getMethod(method, types);
            m.setAccessible(true);
            return m.invoke(on, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static boolean has(List<String> log, String text) {
        return log.stream().anyMatch(l -> l.contains(text));
    }

    private static long count(List<String> log, String text) {
        return log.stream().filter(l -> l.contains(text)).count();
    }

    private void row(String name, boolean pass, String detail) {
        if (rows != null) rows.add(name);
        if (Scenario.skip(name)) return;
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
