package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * 1241-sim-rotattach: every L room, built on its own and as a floor at all four turns, keeps the attached blocks of its
 * capture that it has at turn 0. KM_ATTACHED_ALL=1 surveys every room built on its own instead.
 */
public class SimRotAttachTests implements FabricClientGameTest {

    private static final String NAME = "1241-sim-rotattach";
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final String LIBRARY = SIM + "RoomLibrary";
    private static final Pattern ATTACHED = Pattern.compile(
            "minecraft:(lever|\\w*button|\\w*torch|tripwire_hook|\\w*(skull|head)|\\w*sign|ladder|\\w*rail|\\w*door)");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) return;
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(LIBRARY, "isReady"), 2400);
        try {
            run(ctx);
            System.out.println("[" + NAME + "] PASS");
        } catch (Throwable t) {
            System.out.println("[" + NAME + "] FAIL: " + t);
            SuiteVerdict.failCase(NAME, t);
        }
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(SIM + "SimState", "leave", new Class<?>[]{}, new Object[]{});
            } catch (Throwable ignored) {
                // never let cleanup replace the verdict
            }
        });
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (mc.level != null) {
                mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                mc.disconnectWithSavingScreen();
            }
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 1200);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 400);
    }

    private static void run(ClientGameTestContext ctx) {
        boolean all = "1".equals(System.getenv("KM_ATTACHED_ALL"));
        List<String> rooms = ctx.computeOnClient(mc -> {
            List<String> out = new ArrayList<>();
            for (Object n : (List<?>) ModUnderTest.staticCall(LIBRARY, "names")) {
                Object room = room((String) n);
                if (room != null && (boolean) call(room, "usable") && (all || missingTile(room) != null)) {
                    out.add((String) n);
                }
            }
            return out;
        });
        say("rooms: " + rooms);
        check(rooms.contains("Layers") && rooms.contains("Withermancer"), "Layers and Withermancer are not in " + rooms);
        List<String> bad = new ArrayList<>();
        int seen = 0;
        for (String name : rooms) {
            for (boolean floor : all ? new boolean[]{false} : new boolean[]{false, true}) {
                Set<String> atZero = null;
                for (int turn = 0; turn < 360; turn += 90) {
                    int[] count = new int[1];
                    Set<String> gone = build(ctx, name, turn, floor, count);
                    seen += count[0];
                    String label = name + (floor ? " floor @" : " alone @") + turn;
                    say(label + ": " + count[0] + " attached in the capture, " + gone.size() + " not in the world "
                            + byBlock(gone));
                    if (atZero == null) {
                        atZero = gone;
                        continue;
                    }
                    Set<String> lost = new TreeSet<>(gone);
                    lost.removeAll(atZero);
                    Set<String> extra = new TreeSet<>(atZero);
                    extra.removeAll(gone);
                    if (!lost.isEmpty() || !extra.isEmpty()) {
                        bad.add(label + " lost " + lost.size() + " " + byBlock(lost) + " "
                                + lost.stream().limit(6).toList() + (extra.isEmpty() ? "" : " kept " + extra.size()
                                + " that turn 0 loses " + byBlock(extra)));
                    }
                }
            }
        }
        bad.forEach(b -> say("DIFFERS: " + b));
        check(seen > 100, "only " + seen + " attached blocks were looked at");
        check(bad.isEmpty(), bad.size() + " build(s) differ from turn 0: " + bad.stream().limit(3).toList());
    }

    private static Map<String, Integer> byBlock(Set<String> entries) {
        Map<String, Integer> out = new TreeMap<>();
        entries.forEach(e -> out.merge(e.substring(e.indexOf(' ') + 1), 1, Integer::sum));
        return out;
    }

    /** Builds the room and returns "x,y,z id" (capture frame) of each attached block the world does not hold. */
    private static Set<String> build(ClientGameTestContext ctx, String name, int turn, boolean floor, int[] count) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            if (floor) {
                ModUnderTest.staticCall(SIM + "SimBuilder", "build", new Class<?>[]{Minecraft.class, String.class},
                        new Object[]{mc, code(name, turn)});
            } else {
                invoke(method(SIM + "SimBuilder", "buildSingleRoom", Minecraft.class, String.class, boolean.class,
                        Integer.class, float[].class), null, mc, name, false, turn, null);
            }
        }));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(20);

        // The expected blocks and where the paste puts them.
        List<String> keys = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        List<BlockPos> at = new ArrayList<>();
        ctx.runOnClient(mc -> expected(name, turn, keys, ids, at));
        count[0] = keys.size();
        Set<String> gone = new TreeSet<>();
        AtomicReference<Object> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    ServerLevel level = server.overworld();
                    for (int i = 0; i < at.size(); i++) {
                        String there = BuiltInRegistries.BLOCK.getKey(level.getBlockState(at.get(i)).getBlock())
                                .toString();
                        if (!there.equals(ids.get(i))) gone.add(keys.get(i) + " " + ids.get(i));
                    }
                    done.set(Boolean.TRUE);
                } catch (Throwable t) {
                    done.set(t);
                }
            });
        });
        ctx.waitFor(mc -> done.get() != null, 400);
        if (done.get() instanceof Throwable t) throw new AssertionError("server task threw", t);
        return gone;
    }

    private static void expected(String name, int turn, List<String> keys, List<String> ids, List<BlockPos> at) {
        Object room = room(name);
        int sizeX = (int) field(room, "sizeX");
        int sizeZ = (int) field(room, "sizeZ");
        int margin = (int) field(room, "margin");
        List<?> palette = (List<?>) field(room, "palette");
        int[] missing = missingTile(room);
        // Doorway pieces replace the capture on purpose; left out at every turn alike.
        Set<Object> doors = new HashSet<>();
        Method overrides = method(SIM + "RoomPlacer", "doorOverrides", room.getClass(), int.class);
        for (int r = 0; r < 360; r += 90) doors.addAll(((Map<?, ?>) invoke(overrides, null, room, r)).keySet());
        Method block = method(room.getClass().getName(), "at", int.class, int.class, int.class);
        Method rx = method(SIM + "RoomPlacer", "rotatedX", int.class, int.class, int.class, int.class, int.class);
        Method rz = method(SIM + "RoomPlacer", "rotatedZ", int.class, int.class, int.class, int.class, int.class);
        int centre = centre();
        BlockPos origin = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "cellCenter",
                new Class<?>[]{int.class}, new Object[]{centre * grid() + centre});
        int x0 = origin.getX() - 15 - margin;
        int z0 = origin.getZ() - 15 - margin;
        int maxY = (int) field(room, "maxY");
        for (int y = (int) field(room, "minY"); y <= maxY; y++) {
            for (int x = 0; x < sizeX; x++) {
                for (int z = 0; z < sizeZ; z++) {
                    int p = (short) invoke(block, room, x, y, z);
                    if (p < 0) continue;
                    String id = (String) palette.get(p);
                    int bracket = id.indexOf('[');
                    if (bracket >= 0) id = id.substring(0, bracket);
                    if (!ATTACHED.matcher(id).matches()) continue;
                    // An L's fourth quarter is not the room.
                    if (missing != null && (missing[0] == 0 ? x <= margin + 30 : x >= margin + 32)
                            && (missing[1] == 0 ? z <= margin + 30 : z >= margin + 32)) continue;
                    if (doors.contains(((long) y << 32) | ((long) (x & 0xFFFF) << 16) | (z & 0xFFFF))) continue;
                    keys.add(x + "," + y + "," + z);
                    ids.add(id);
                    at.add(new BlockPos(x0 + (int) invoke(rx, null, x, z, sizeX, sizeZ, turn),
                            (int) ModUnderTest.staticCall(SIM + "SimAltitude", "toWorld", new Class<?>[]{int.class},
                                    new Object[]{y}),
                            z0 + (int) invoke(rz, null, x, z, sizeX, sizeZ, turn)));
                }
            }
        }
    }

    /** A map code holding this L room alone at this turn, as a generated floor places it. */
    private static String code(String name, int turn) {
        int grid = grid();
        int centre = centre();
        int[] rooms = new int[grid * grid];
        int[] doors = new int[grid * grid];
        int[] turns = new int[grid * grid];
        Arrays.fill(rooms, -1);
        int[] notch = (int[]) ModUnderTest.staticCall(SIM + "RoomLShape", "missingTilePasted",
                new Class<?>[]{room(name).getClass(), int.class}, new Object[]{room(name), turn});
        for (int x = 0; x <= 2; x++) {
            for (int z = 0; z <= 2; z++) {
                if (Math.abs(x - notch[0] * 2) <= 1 && Math.abs(z - notch[1] * 2) <= 1) continue;
                int cell = (centre + z) * grid + centre + x;
                rooms[cell] = 0;
                turns[cell] = turn;
            }
        }
        try {
            Object decoded = Class.forName(SIM + "MapCode$Decoded").getDeclaredConstructors()[0]
                    .newInstance(new String[]{name}, rooms, doors, turns);
            return (String) ModUnderTest.staticCall(SIM + "MapCode", "encodeDecoded",
                    new Class<?>[]{decoded.getClass()}, new Object[]{decoded});
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static int grid() {
        try {
            var f = Class.forName("com.killer560.hub.livemap.DungeonLayout").getDeclaredField("GRID");
            f.setAccessible(true);
            return f.getInt(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The cell a room loaded on its own stands at. */
    private static int centre() { return (grid() / 2) & ~1; }

    private static Object room(String name) {
        return ModUnderTest.staticCall(LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{name});
    }

    private static int[] missingTile(Object room) {
        return (int[]) ModUnderTest.staticCall(SIM + "RoomLShape", "missingTile", new Class<?>[]{room.getClass()},
                new Object[]{room});
    }

    private static Method method(String cls, String name, Class<?>... types) {
        try {
            Method m = Class.forName(cls).getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object invoke(Method m, Object on, Object... args) {
        try {
            return m.invoke(on, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Object call(Object o, String name) {
        return invoke(method(o.getClass().getName(), name), o);
    }

    private static Object field(Object o, String name) {
        try {
            var f = o.getClass().getDeclaredField(name);
            f.setAccessible(true);
            return f.get(o);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }

    private static void say(String s) {
        System.out.println("[1241] " + s);
    }
}
