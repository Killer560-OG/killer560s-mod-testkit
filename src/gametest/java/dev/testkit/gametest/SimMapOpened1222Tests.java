package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import static dev.testkit.gametest.SimKit.creativeFlying;
import static dev.testkit.gametest.SimKit.inv;

/**
 * <b>1222-sim-map-opened</b> (mod sim-map-next-room-opened-1222): the sim's stand-in for the map in hand ({@code HeldMap})
 * opens rooms when Hypixel's map does. Measured in 921 logged runs: the room behind the green room's gate opens 5 to 13
 * ticks after the run starts with nobody in it, the rooms at a wither door 2 to 9 ticks after it opens and Blood 3 to 8,
 * and a room not opened yet is one tile, the one beside the door it is seen through.
 *
 * <p>One generated sim F7:
 * <ul>
 *   <li>gate: he stays in the Entrance from the build on. The room behind the gate reads unopened at GO and opened within
 *       {@link #MAX_TICKS}, no other room opens (the door into Fairy opens by itself in the sim and opens no room), and the
 *       gate is a plain door;</li>
 *   <li>wither: above a shut wither door, so in neither of its rooms, with one side opened. The door is black and the far
 *       room unopened until the door opens; within {@link #MAX_TICKS} the far room is opened and the door plain;</li>
 *   <li>one tile: every room of two tiles or more, seen from each of its neighbors in turn, shows only the tiles beside a
 *       door to an opened room and no joined pair of tiles; once opened it shows all of them, joined;</li>
 *   <li>blood: as wither, for the Blood door, which stays red.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMapOpened1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-map-opened";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String HELD = "com.killer560.hub.livemap.HeldMap";
    private static final int GRID = 11;
    private static final int NORMAL = 1;
    private static final int WITHER = 2;
    private static final int BLOOD = 3;
    private static final int ENTRANCE = 4;
    private static final int UNOPENED = 4;
    private static final int NOT_SHOWN = 5;
    /** The latest a room may open after its door: Hypixel's 13 ticks and a few for the sim's server and client tasks. */
    private static final int MAX_TICKS = 16;

    private final List<String> bad = new ArrayList<>();
    private final List<String> facts = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        Report.caseStarted(NAME);
        try {
            body(ctx);
        } catch (Throwable t) {
            bad.add("threw " + t);
            t.printStackTrace(System.out);
        } finally {
            SimKeyDoorTests.leave(ctx);
        }
        String text = (bad.isEmpty() ? "" : String.join("; ", bad) + " | ") + String.join("; ", facts);
        System.out.println("[" + NAME + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + text);
        Report.caseFinished(NAME, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private void body(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 3, 4});
        }));
        Scenario.awaitSimBuild(ctx, before);

        // The build's own run: sampled every tick from GO on, read once the floor is known.
        boolean mapBeforeGo = false;
        boolean started = false;
        for (int i = 0; i < 1200 && !started; i++) {
            started = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "hasStarted"));
            if (!started) {
                mapBeforeGo |= ctx.computeOnClient(mc -> McCompat.screen(mc) == null
                        && (Boolean) ModUnderTest.staticCall(SIM_RUN, "isArmed")
                        && (Boolean) ModUnderTest.staticCall(HELD, "available"));
                ctx.waitTick();
            }
        }
        if (!started) {
            bad.add("setup: the run never started");
            return;
        }
        List<int[]> rooms = new ArrayList<>();
        List<int[]> doors = new ArrayList<>();
        for (int t = 0; t <= 40; t++) {
            int[][] s = ctx.computeOnClient(mc -> sample());
            rooms.add(s[0]);
            doors.add(s[1]);
            ctx.waitTick();
        }
        Floor f = ctx.computeOnClient(mc -> readFloor());
        facts.add("floor of " + f.names.size() + " rooms");
        if (f.entrance < 0 || f.blood < 0) {
            bad.add("setup: no Entrance or no Blood on the floor");
            return;
        }
        gate(ctx, f, rooms, doors, mapBeforeGo);

        creativeFlying(ctx);
        door(ctx, f, true);
        oneTile(ctx, f);
        door(ctx, f, false);
    }

    private void gate(ClientGameTestContext ctx, Floor f, List<int[]> rooms, List<int[]> doors, boolean mapBeforeGo) {
        int room = ctx.computeOnClient(mc -> (Integer) inv(ModUnderTest.staticCall(LAYOUT, "current"), "currentRoom"));
        TreeSet<Integer> want = new TreeSet<>(List.of(f.entrance));
        List<Integer> gates = new ArrayList<>();
        for (int d = 0; d < GRID * GRID; d++) {
            if (f.type[d] == ENTRANCE) {
                gates.add(d);
                want.add(f.other(d, f.entrance));
            }
        }
        if (room != f.entrance || gates.isEmpty()) {
            bad.add("gate setup: he is in room " + room + ", not the Entrance " + f.entrance + ", or no gate " + gates);
            return;
        }
        for (int d : gates) {
            int tile = f.tileBeside(d, f.other(d, f.entrance));
            int first = rooms.get(0)[tile];
            int at = firstOpened(rooms, tile);
            facts.add("gate into " + f.names.get(f.other(d, f.entrance)) + ": state " + first + " at GO, opened after " + at
                    + " ticks, door type " + doors.get(0)[d] + " then " + doors.get(40)[d]);
            check(first == UNOPENED && at > 0 && at <= MAX_TICKS, "gate: the room behind it was state " + first
                    + " at GO and opened after " + at + " ticks (want unopened " + UNOPENED + ", then 1 to " + MAX_TICKS + ")");
            check(doors.get(0)[d] == NORMAL && doors.get(40)[d] == NORMAL, "gate: drawn as door type " + doors.get(0)[d]
                    + " then " + doors.get(40)[d] + " (want " + NORMAL + ")");
        }
        TreeSet<Integer> opened = f.roomsOpened(rooms.get(40));
        check(opened.equals(want), "gate: rooms opened 2 s after GO " + f.named(opened) + ", want " + f.named(want));
        check(!mapBeforeGo, "gate: a map was there before GO");
    }

    /** A shut wither door (made from a plain one) or the Blood door, opened with one side opened and nobody in the other. */
    private void door(ClientGameTestContext ctx, Floor f, boolean wither) {
        String what = wither ? "wither" : "blood";
        int d = -1;
        for (int i = 0; i < GRID * GRID && d < 0; i++) {
            if (f.type[i] != (wither ? NORMAL : BLOOD)) {
                continue;
            }
            int a = f.sideRoom(i, 0);
            int b = f.sideRoom(i, 1);
            if (!wither || f.plain(a) && f.plain(b) && !f.touches(a, f.entrance) && !f.touches(b, f.entrance)) {
                d = i;
            }
        }
        if (d < 0) {
            bad.add(what + " setup: no such door on the floor");
            return;
        }
        final int door = d;
        final int from = wither ? f.sideRoom(d, 0) : f.other(d, f.blood);
        final int far = f.other(d, from);
        BlockPos block = ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall(LAYOUT, "doorBlock",
                new Class<?>[]{int.class}, new Object[]{door}));
        SimKeyDoorTests.place(ctx, new double[]{block.getX() + 0.5, block.getY() + 90, block.getZ() + 0.5});
        if (wither) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, door}));
        }
        ctx.waitFor(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            return (Integer) inv(layout, "doorType", door) == (wither ? WITHER : BLOOD) && (Boolean) inv(layout, "isLocked", door)
                    && !mc.level.getBlockState(block).isAir();
        }, 400);
        visitOnly(ctx, from);
        int farTile = f.tileBeside(door, far);
        ctx.waitTicks(20);
        int[][] shut = ctx.computeOnClient(mc -> sample());
        boolean went = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_DOORS, "openForTest",
                new Class<?>[]{Minecraft.class, BlockPos.class}, new Object[]{mc, block}));
        List<int[]> rooms = new ArrayList<>();
        List<int[]> doors = new ArrayList<>();
        for (int t = 0; t <= 40; t++) {
            int[][] s = ctx.computeOnClient(mc -> sample());
            rooms.add(s[0]);
            doors.add(s[1]);
            ctx.waitTick();
        }
        int at = firstOpened(rooms, farTile);
        int shutType = wither ? WITHER : BLOOD;
        int openType = wither ? NORMAL : BLOOD;
        int early = 0;
        for (int t = 0; t < (at < 0 ? rooms.size() : at); t++) {
            early += doors.get(t)[door] == shutType ? 0 : 1;
        }
        facts.add(what + " door " + f.names.get(from) + " - " + f.names.get(far) + ": state " + shut[0][farTile] + ", type "
                + shut[1][door] + " while shut; opened after " + at + " ticks, type " + doors.get(40)[door]);
        check(went, what + " setup: the door did not open");
        check(shut[0][farTile] == UNOPENED && shut[1][door] == shutType, what + ": while shut the far room was state "
                + shut[0][farTile] + " and the door type " + shut[1][door] + " (want " + UNOPENED + " and " + shutType + ")");
        check(at > 0 && at <= MAX_TICKS, what + ": the room behind it opened after " + at + " ticks (want 1 to " + MAX_TICKS + ")");
        check(early == 0 && doors.get(40)[door] == openType, what + ": the door changed type " + early
                + " tick(s) before the room opened, and is type " + doors.get(40)[door] + " (want 0 and " + openType + ")");
        TreeSet<Integer> want = new TreeSet<>(List.of(f.entrance, from, far));
        TreeSet<Integer> opened = f.roomsOpened(rooms.get(40));
        check(opened.equals(want), what + ": rooms opened " + f.named(opened) + ", want " + f.named(want));
    }

    private void oneTile(ClientGameTestContext ctx, Floor f) {
        int seen = 0;
        int single = 0;
        List<String> wrong = new ArrayList<>();
        for (int r = 0; r < f.names.size(); r++) {
            if (f.tiles.get(r).length < 2 || r == f.entrance) {
                continue;
            }
            for (int n = 0; n < f.names.size(); n++) {
                if (n == r || !f.touches(r, n)) {
                    continue;
                }
                visitOnly(ctx, n);
                int[] s = ctx.computeOnClient(mc -> sample())[0];
                TreeSet<Integer> want = new TreeSet<>();
                for (int d = 0; d < GRID * GRID; d++) {
                    if (f.isDoorOf(d, r) && (f.other(d, r) == n || f.other(d, r) == f.entrance)) {
                        want.add(f.tileBeside(d, r));
                    }
                }
                TreeSet<Integer> got = new TreeSet<>();
                for (int t : f.tiles.get(r)) {
                    if (s[t] != NOT_SHOWN) {
                        got.add(t);
                    }
                }
                int pairs = joined(ctx, f, r);
                seen++;
                single += got.size() == 1 ? 1 : 0;
                if (!got.equals(want) || pairs != 0) {
                    wrong.add(f.names.get(r) + " from " + f.names.get(n) + " shows " + got + " (want " + want + "), joined " + pairs);
                }
            }
            visitOnly(ctx, r);
            int[] s = ctx.computeOnClient(mc -> sample())[0];
            int open = 0;
            for (int t : f.tiles.get(r)) {
                open += s[t] < UNOPENED ? 1 : 0;
            }
            int pairs = joined(ctx, f, r);
            if (open != f.tiles.get(r).length || pairs < open - 1) {
                wrong.add(f.names.get(r) + " opened shows " + open + " of " + f.tiles.get(r).length + " tiles, joined " + pairs);
            }
        }
        facts.add("rooms of two tiles or more seen from a neighbor " + seen + ", as one tile " + single);
        check(seen > 0 && single > 0, "one tile setup: " + seen + " looks, " + single + " of one tile");
        check(wrong.isEmpty(), "one tile: " + wrong.size() + " of " + seen + " wrong, first " + (wrong.isEmpty() ? "" : wrong.get(0)));
    }

    private void check(boolean ok, String text) {
        if (!ok) {
            bad.add(text);
        }
    }

    /** Forgets every opened room; then room {@code room} (and the Entrance, always) is opened. */
    private static void visitOnly(ClientGameTestContext ctx, int room) {
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(HELD, "resetSimVisits");
            ModUnderTest.staticCall(HELD, "simVisit", new Class<?>[]{int.class}, new Object[]{room});
        });
    }

    /** {every cell's room state, every cell's door type} as the held map answers now. */
    private static int[][] sample() {
        int[][] out = new int[2][GRID * GRID];
        for (int i = 0; i < GRID * GRID; i++) {
            Object[] at = {i};
            out[0][i] = (Integer) ModUnderTest.staticCall(HELD, "roomState", new Class<?>[]{int.class}, at);
            out[1][i] = (Integer) ModUnderTest.staticCall(HELD, "doorType", new Class<?>[]{int.class}, at);
        }
        return out;
    }

    /** The first sample {@code tile} is opened in, or -1. */
    private static int firstOpened(List<int[]> rooms, int tile) {
        for (int t = 0; t < rooms.size(); t++) {
            if (rooms.get(t)[tile] < UNOPENED) {
                return t;
            }
        }
        return -1;
    }

    /** How many pairs of room {@code r}'s tiles the held map draws joined. */
    private static int joined(ClientGameTestContext ctx, Floor f, int r) {
        return ctx.computeOnClient(mc -> {
            int n = 0;
            for (int d = 0; d < GRID * GRID; d++) {
                if (f.cell(d) && f.sideRoom(d, 0) == r && f.sideRoom(d, 1) == r
                        && (Boolean) ModUnderTest.staticCall(HELD, "joined", new Class<?>[]{int.class}, new Object[]{d})) {
                    n++;
                }
            }
            return n;
        });
    }

    private static Floor readFloor() {
        Floor f = new Floor();
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int rooms = (Integer) inv(layout, "roomCount");
        for (int r = 0; r < rooms; r++) {
            String name = (String) inv(layout, "name", r);
            f.names.add(name);
            f.tiles.add((int[]) inv(layout, "tiles", r));
            String type = "";
            Object entry = inv(layout, "entry", r);
            if (entry != null) {
                try {
                    type = String.valueOf(entry.getClass().getField("type").get(entry)).toUpperCase(Locale.ROOT);
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError("RoomEntry has no type", e);
                }
            }
            f.entrance = "ENTRANCE".equals(type) || "Entrance".equalsIgnoreCase(name) ? r : f.entrance;
            f.blood = "BLOOD".equals(type) || "Blood".equalsIgnoreCase(name) ? r : f.blood;
            f.fairy = "FAIRY".equals(type) || "Fairy".equalsIgnoreCase(name) ? r : f.fairy;
        }
        for (int i = 0; i < GRID * GRID; i++) {
            f.roomOf[i] = (Integer) inv(layout, "roomOfCell", i);
            f.type[i] = f.cell(i) ? (Integer) inv(layout, "doorType", i) : 0;
        }
        for (int i = 0; i < GRID * GRID; i++) {
            int a = f.cell(i) ? f.sideRoom(i, 0) : -1;
            int b = f.cell(i) ? f.sideRoom(i, 1) : -1;
            if (a < 0 || b < 0 || a == b) {
                f.type[i] = 0;
            }
        }
        return f;
    }

    /** The generated floor as the mod's layout has it: rooms, and the type of every door between two of them. */
    private static final class Floor {
        final List<String> names = new ArrayList<>();
        final List<int[]> tiles = new ArrayList<>();
        final int[] roomOf = new int[GRID * GRID];
        final int[] type = new int[GRID * GRID];
        int entrance = -1;
        int blood = -1;
        int fairy = -1;

        /** Whether 11x11 cell {@code i} is one a door (or the seam of a room) can be in. */
        boolean cell(int i) {
            return (i % GRID % 2 == 1) != (i / GRID % 2 == 1);
        }

        int sideTile(int i, int side) {
            int step = i % GRID % 2 == 1 ? 1 : GRID;
            return side == 0 ? i - step : i + step;
        }

        int sideRoom(int i, int side) {
            return roomOf[sideTile(i, side)];
        }

        int other(int i, int room) {
            return sideRoom(i, 0) == room ? sideRoom(i, 1) : sideRoom(i, 0);
        }

        int tileBeside(int i, int room) {
            return sideTile(i, sideRoom(i, 0) == room ? 0 : 1);
        }

        boolean isDoorOf(int i, int room) {
            return type[i] != 0 && (sideRoom(i, 0) == room || sideRoom(i, 1) == room);
        }

        boolean touches(int a, int b) {
            for (int i = 0; i < GRID * GRID; i++) {
                if (isDoorOf(i, a) && other(i, a) == b) {
                    return true;
                }
            }
            return false;
        }

        boolean plain(int room) {
            return room != entrance && room != blood && room != fairy;
        }

        TreeSet<Integer> roomsOpened(int[] states) {
            TreeSet<Integer> out = new TreeSet<>();
            for (int r = 0; r < tiles.size(); r++) {
                for (int t : tiles.get(r)) {
                    if (states[t] < UNOPENED) {
                        out.add(r);
                    }
                }
            }
            return out;
        }

        List<String> named(TreeSet<Integer> rooms) {
            return rooms.stream().map(names::get).toList();
        }
    }
}
