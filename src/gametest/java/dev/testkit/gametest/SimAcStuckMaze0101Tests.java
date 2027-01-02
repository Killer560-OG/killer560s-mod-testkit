package dev.testkit.gametest;

import dev.testkit.gametest.SimAcStraySolved1129Tests.Outcome;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>0101-sim-ac-stuckmaze / 0101-sim-ap-stuckmaze / 0101-sim-ap-stuckstays / 0101-sim-ac-mazedoor</b> (mod ac-assassin-nextroom-0101): Rails' Shadow Assassin stood deep in
 * the Teleport Maze next door, where every ability is refused, and Auto Clear looked for it for 160+ ticks three times.
 * On a floor Entrance - B - Teleport Maze with a second mob room C beside B. {@code stuckmaze}: B's starred zombie walks into
 * the middle of the maze and loses its tag; a whole run must give B up at once, go on to C, and take B again after the
 * zombie walked back. {@code ap-stuckmaze}: the same with Autopilot running the floor: with only B's stuck mob left it stays
 * on, and takes B again once the zombie walked back. {@code ap-stuckstays}:
 * the zombie never comes back: the run is over soon after the give up. {@code mazedoor}: the zombie stands just inside the maze's door, in reach from B's side, and must die.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStuckMaze0101Tests implements FabricClientGameTest {

    private static final String AUTO = SimAcLooking1127.AUTO;
    private static final String R = "com.killer560.hub.roomsim.";
    private static final String MAZE = "Teleport Maze";
    private static final String[] ROOMS = {"Temple", "Cages", "Arrow Trap"};
    private static final int GIVE_UP_TICKS = 60;
    /** One old search of the room took 160 to 300 ticks; the give up and the whole wait stay under the shortest. */
    private static final int STAYS_TICKS = 180;
    private static final String SECRET = "com.killer560.hub.autosecret.AutoSecretFeature";

    private record Floor(String b, String c, Vec3 inB, Vec3 inC, Vec3 deep, Vec3 door) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        part(ctx, "0101-sim-ac-stuckmaze", SimAcStuckMaze0101Tests::stuck);
        part(ctx, "0101-sim-ap-stuckmaze", (c, failures, f) -> pilot(c, failures, f, true));
        part(ctx, "0101-sim-ap-stuckstays", (c, failures, f) -> pilot(c, failures, f, false));
        part(ctx, "0101-sim-ac-mazedoor", SimAcStuckMaze0101Tests::door);
    }

    private interface Part {
        void run(ClientGameTestContext ctx, List<String> failures, Floor f);
    }

    private static void part(ClientGameTestContext ctx, String name, Part part) {
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Auto Clear is cheat build only");
            return;
        }
        Integer render = SimTrapRoutes1121Tests.setUp(ctx, name);
        if (render == null) {
            return;
        }
        List<String> failures = new ArrayList<>();
        try {
            Floor f = build(ctx, failures);
            if (f != null) {
                part.run(ctx, failures, f);
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SECRET, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"test over", true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(SimAcLooking1127.AUTO_CONFIG), "setEnabled", false));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimMobs", "setClearRoomsOnEntry",
                    new Class<?>[]{boolean.class}, new Object[]{true}));
            SimTrapRoutes1121Tests.tearDown(ctx, render);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    private static void stuck(ClientGameTestContext ctx, List<String> failures, Floor f) {
        UUID[] z = SimAcStraySolved1129Tests.spawn(ctx, f.b(), BlockPos.containing(f.inB()));
        UUID[] other = SimAcStraySolved1129Tests.spawn(ctx, f.c(), BlockPos.containing(f.inC()));
        if (z == null || other == null) {
            failures.add("setup: no zombies in " + f.b() + " and " + f.c());
            return;
        }
        SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], true, null);
        SimAcStrayNeighbor1206Tests.invulnerable(ctx, other[0], true, null);
        ctx.waitTicks(10);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        AtomicReference<Component> tag = new AtomicReference<>();
        String gave = "gave up on " + f.b() + ":";
        long mark = LogTap.mark();
        int[] at = {-1};
        String[] why = {null};
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "stuck maze", () -> ModUnderTest.staticCall(AUTO,
                "startRun", new Class<?>[]{anyMode().getDeclaringClass(), boolean.class, Runnable.class, Consumer.class},
                new Object[]{anyMode(), false, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
                    if (t == 3) {
                        tag(ctx, z, tag, false);
                        SimAutoClear1020Tests.moveMob(ctx, z, f.deep());
                    } else if (t == 5) {
                        SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], false, null);
                    }
                    if (at[0] < 0 && t > 5) {
                        why[0] = LogTap.since(mark).stream().filter(l -> l.contains(gave)).findFirst().orElse(null);
                        if (why[0] != null) {
                            at[0] = t;
                            SimAutoClear1020Tests.moveMob(ctx, z, f.inB());
                            tag(ctx, z, tag, true);
                            SimAcStrayNeighbor1206Tests.invulnerable(ctx, other[0], false, null);
                        }
                    }
                });
        boolean dead = !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]));
        boolean otherDead = !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, other[0]));
        String line = "gave up " + f.b() + " at tick " + at[0] + " (" + why[0] + "), " + f.b() + " zombie dead " + dead + ", "
                + f.c() + " zombie dead " + otherDead + ", done=" + done.get() + " giveUp=" + gaveUp.get() + ", " + r.uses
                + " use(s)";
        System.out.println("[0101-sim-ac-stuckmaze] " + line);
        if (r.uses == 0) {
            failures.add("setup: Auto Clear sent no use packet: " + line);
        }
        if (at[0] < 0 || at[0] > GIVE_UP_TICKS || !why[0].contains("nothing can hit it")) {
            failures.add(f.b() + " with its mob deep in the maze was not given up at once: " + line);
        }
        if (!otherDead || !dead) {
            failures.add("the run did not clear " + f.c() + " and then the walked-back mob of " + f.b() + ": " + line);
        }
    }

    private static void pilot(ClientGameTestContext ctx, List<String> failures, Floor f, boolean comesBack) {
        String id = comesBack ? "0101-sim-ap-stuckmaze" : "0101-sim-ap-stuckstays";
        UUID[] z = SimAcStraySolved1129Tests.spawn(ctx, f.b(), BlockPos.containing(f.inB()));
        if (z == null) {
            failures.add("setup: no zombie in " + f.b());
            return;
        }
        SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], true, null);
        ctx.waitTicks(10);
        AtomicReference<Component> tag = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            for (String n : new String[]{MAZE, f.c()}) {
                ModUnderTest.staticCall(R + "SimRoomState", "markCleared", new Class<?>[]{String.class}, new Object[]{n});
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            Object mode = ModUnderTest.enumValue("com.killer560.hub.autosecret.AutoSecretConfig$Mode", "CLEAR_THEN_SECRET");
            ModUnderTest.call(as, "setMode", new Class<?>[]{((Enum<?>) mode).getDeclaringClass()}, new Object[]{mode});
            ModUnderTest.set(as, "setAutoClearRooms", true);
        });
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SECRET, "startAutopilot");
            // Every secret counted as got, so the clears are all the run has left.
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            java.util.Set<String> got = secreted();
            for (int r = 0; r < (Integer) SimKeyDoorTests.inv(layout, "roomCount"); r++) {
                got.add((String) SimKeyDoorTests.inv(layout, "name", r));
            }
        });
        String handed = "handing " + f.b() + " to Auto Clear";
        String gave = "Auto Clear gave up on " + f.b() + ":";
        int moved = -1;
        int gaveAt = -1;
        int backAt = -1;
        boolean dead = false;
        boolean stayed = false;
        int overAt = -1;
        for (int t = 0; t < 1500 && !dead && overAt < 0; t++) {
            ctx.waitTicks(1);
            List<String> log = LogTap.since(mark);
            if (moved < 0 && log.stream().anyMatch(l -> l.contains(handed))) {
                moved = t + 3;
            } else if (t == moved) {
                tag(ctx, z, tag, false);
                SimAutoClear1020Tests.moveMob(ctx, z, f.deep());
            } else if (moved >= 0 && t == moved + 2) {
                SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], false, null);
            } else if (gaveAt < 0 && moved >= 0 && t > moved && log.stream().anyMatch(l -> l.contains(gave))) {
                gaveAt = t;
            } else if (!comesBack && gaveAt >= 0
                    && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SECRET, "isRunning"))) {
                overAt = t;
            } else if (comesBack && gaveAt >= 0 && backAt < 0 && t >= gaveAt + 40) {
                stayed = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SECRET, "isRunning"));
                backAt = t;
                SimAutoClear1020Tests.moveMob(ctx, z, f.inB());
                tag(ctx, z, tag, true);
            }
            dead = moved >= 0 && t > moved + 2 && !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]));
        }
        List<String> log = LogTap.since(mark);
        log.stream().filter(l -> l.contains("[AutoSecret]") || l.contains("gave up on")).limit(40)
                .forEach(l -> System.out.println("[" + id + "] log: " + l));
        String line = f.b() + " handed " + (moved >= 0) + ", mob moved at " + moved + ", given up at " + gaveAt
                + (comesBack ? ", running 40 ticks later " + stayed + ", zombie dead " + dead : ", run over at " + overAt);
        System.out.println("[" + id + "] " + line);
        if (moved < 0 || gaveAt < 0) {
            failures.add("setup: Autopilot never handed " + f.b() + " over and got it back: " + line);
        } else if (!comesBack && (overAt < 0 || overAt - moved > STAYS_TICKS)) {
            failures.add("with the mob staying out of reach the run was not over within " + STAYS_TICKS + " ticks: " + line);
        } else if (comesBack && (!stayed || !dead)) {
            failures.add("Autopilot did not stay on for " + f.b() + "'s mob and take the room again: " + line);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Set<String> secreted() {
        try {
            var field = Class.forName(SECRET).getDeclaredField("secreted");
            field.setAccessible(true);
            return (java.util.Set<String>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void door(ClientGameTestContext ctx, List<String> failures, Floor f) {
        UUID[] z = SimAcStraySolved1129Tests.spawn(ctx, f.b(), BlockPos.containing(f.inB()));
        if (z == null) {
            failures.add("setup: no zombie in " + f.b());
            return;
        }
        SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], true, null);
        ctx.waitTicks(10);
        Outcome o = SimAcStraySolved1129Tests.clear(ctx, f.b(), t -> {
            if (t == 3) {
                SimAutoClear1020Tests.moveMob(ctx, z, f.door());
            } else if (t == 5) {
                SimAcStrayNeighbor1206Tests.invulnerable(ctx, z[0], false, null);
            }
        });
        boolean dead = !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, z[0]));
        String line = "mob just inside the maze door: dead " + dead + ", " + o;
        System.out.println("[0101-sim-ac-mazedoor] " + line);
        if (!dead || o.done == null || o.r.uses == 0) {
            failures.add("the mob in reach from " + f.b() + "'s side was not killed: " + line);
        }
    }

    private static Enum<?> anyMode() {
        return (Enum<?>) ModUnderTest.enumValue("com.killer560.hub.autoclear.AutoClearConfig$Mode", "ANY_MOB_ROOM");
    }

    /** The star tag off the mob's stand (the alpha assassin was seen without it), or back on. */
    private static void tag(ClientGameTestContext ctx, UUID[] pair, AtomicReference<Component> name, boolean back) {
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            Entity stand = level.getEntity(pair[1]);
            if (stand != null) {
                if (!back) {
                    name.set(stand.getCustomName());
                }
                stand.setCustomName(back ? name.get() : null);
            }
            return null;
        });
    }

    private static int key(int gx, int gz) {
        return gz * 6 + gx;
    }

    private static BlockPos cell(ClientGameTestContext ctx, int gx, int gz) {
        return ctx.computeOnClient(mc -> (BlockPos) ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout",
                "cellCenter", new Class<?>[]{int.class, int.class}, new Object[]{2 * gx, 2 * gz}));
    }

    /** Entrance - B - Teleport Maze along the maze's door side, C beside B; he stands in B with the Hyperion. */
    private static Floor build(ClientGameTestContext ctx, List<String> failures) {
        Map<String, ?> usable = ctx.computeOnClient(mc -> usableRooms());
        List<String> small = new ArrayList<>(List.of(ROOMS));
        small.removeIf(n -> !usable.containsKey(n));
        if (!usable.containsKey(MAZE) || small.size() < 2) {
            failures.add("setup: no capture of " + MAZE + " and two 1x1 rooms");
            return null;
        }
        String b = small.get(0);
        String c = small.get(1);
        // The maze's one door is on its own north side (SimTrapRoutes1121Tests.oneFloor).
        int rot = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(R + "RoomCaptureRotation", "of",
                new Class<?>[]{roomClass()}, new Object[]{ModUnderTest.staticCall(R + "RoomLibrary", "get",
                        new Class<?>[]{String.class}, new Object[]{MAZE})}) % 360);
        int sx = rot == 90 ? 1 : rot == 270 ? -1 : 0;
        int sz = rot == 0 ? -1 : rot == 180 ? 1 : 0;
        Map<Integer, String> floor = new LinkedHashMap<>();
        floor.put(key(2, 2), MAZE);
        floor.put(key(2 + sx, 2 + sz), b);
        floor.put(key(2 + 2 * sx, 2 + 2 * sz), "Entrance");
        floor.put(key(2 + sx + Math.abs(sz), 2 + sz + Math.abs(sx)), c);
        String code = ctx.computeOnClient(mc -> {
            Object planned = ModUnderTest.staticCall(R + "SimFloorGen", "planExplicit",
                    new Class<?>[]{Map.class, boolean.class}, new Object[]{floor, true});
            Object d = ModUnderTest.call(planned, "decoded", new Class<?>[]{}, new Object[]{});
            String[] names = (String[]) ModUnderTest.call(d, "nameTable", new Class<?>[]{}, new Object[]{});
            if (names.length != floor.size()) {
                return "PLANNED " + String.join(", ", names);
            }
            return (String) ModUnderTest.staticCall(R + "MapCode", "encodeDecoded", new Class<?>[]{d.getClass()},
                    new Object[]{d});
        });
        if (code.startsWith("PLANNED ")) {
            failures.add("setup: the floor dropped rooms: " + code);
            return null;
        }
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Consumer<Minecraft> builder = m -> ModUnderTest.staticCall(R + "SimBuilder", "build",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{m, code});
            ModUnderTest.staticCall(R + "SimWorld", "open", new Class<?>[]{Minecraft.class, String.class, Consumer.class,
                    String.class}, new Object[]{mc, code, builder, "Building stuck maze"});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(60);
        FloorChunks.await(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimMobs", "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimRun", "begin", new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall(R + "SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(R + "SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(R + "SimItems", "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        SimTrapRoutes1121Tests.standOnTile(ctx, 2 + sx, 2 + sz, 0, 0);
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            Object cfg = ModUnderTest.config(SimAcLooking1127.AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        for (String n : new String[]{b, c}) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(R + "SimRoomState", "clearRoom", new Class<?>[]{String.class},
                    new Object[]{n}));
        }
        BlockPos maze = cell(ctx, 2, 2);
        BlockPos inB = cell(ctx, 2 + sx, 2 + sz);
        BlockPos inC = cell(ctx, 2 + sx + Math.abs(sz), 2 + sz + Math.abs(sx));
        AtomicReference<Vec3[]> spots = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            int y = mc.player.getBlockY();
            server.execute(() -> {
                BlockPos[] want = {inB.offset(4 * sx, 0, 4 * sz), inC, maze, maze.offset(14 * sx, 0, 14 * sz)};
                Vec3[] out = new Vec3[want.length];
                for (int i = 0; i < want.length; i++) {
                    BlockPos p = SimAutoClear1020Tests.floorNear(server.overworld(), want[i].getX() + 0.5,
                            want[i].getZ() + 0.5, y, 0, 0);
                    out[i] = p == null ? null : Vec3.atBottomCenterOf(p);
                }
                spots.set(out);
            });
        });
        ctx.waitFor(mc -> spots.get() != null, 200);
        Vec3[] s = spots.get();
        if (s[0] == null || s[1] == null || s[2] == null || s[3] == null) {
            failures.add("setup: no floor at one of the mob spots");
            return null;
        }
        System.out.println("[0101-sim-ac-stuckmaze] " + b + " " + s[0] + ", " + c + " " + s[1] + ", deep " + s[2] + ", door "
                + s[3]);
        return new Floor(b, c, s[0], s[1], s[2], s[3]);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, ?> usableRooms() {
        return (Map<String, ?>) ModUnderTest.staticCall(R + "SimFloorGen", "usableRooms");
    }

    private static Class<?> roomClass() {
        try {
            return Class.forName(R + "RoomLibrary$Room");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }
}
