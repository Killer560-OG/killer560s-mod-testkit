package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * {@code 1228-sim-mobground}: on floors that between them hold every bundled mob room, each mob the sim places (the room's key
 * drops where its last one dies) stands in air that leads to one of the room's doorways. Deathmite's stood in a walled-in
 * house, where nobody can fetch the key. Air, not footing: a mob on a ledge is fine, one behind bars is not.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimMobGround1228Tests implements FabricClientGameTest {
    private static final String CASE = "1228-sim-mobground";
    private static final String LAYOUT = "livemap.DungeonLayout";
    private static final int GRID = 11;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(CASE)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(CASE, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        Set<String> left = ctx.computeOnClient(mc -> mobRooms());
        int rooms = left.size();
        List<String> codes = new ArrayList<>(codes());
        boolean soloDone = !codes.isEmpty();
        if (codes.isEmpty()) {
            codes = ctx.computeOnClient(mc -> cover(new TreeSet<>(left)));
        }
        Map<String, String> bad = new TreeMap<>();
        int mobs = 0;
        String codeBefore = System.getProperty("testkit.mobfloorCode", "");
        try {
            for (int c = 0; c < codes.size(); c++) {
                String code = codes.get(c);
                System.setProperty("testkit.mobfloorCode", code);
                SimMobFloorTests.buildMobFloor(ctx, new ArrayList<>(), new ArrayList<>());
                ctx.waitTicks(20);
                var asked = ctx.computeOnClient(mc -> onServer(mc, bad));
                ctx.waitFor(mc -> asked.isDone(), 2400);
                Map<String, int[]> got = asked.join();
                for (Map.Entry<String, int[]> e : got.entrySet()) {
                    left.remove(e.getKey());
                    mobs += e.getValue()[0];
                }
                SimMobFloorTests.leave(ctx);
                if (c == codes.size() - 1 && !soloDone) {
                    soloDone = true;
                    codes.addAll(ctx.computeOnClient(mc -> alone(left)));
                }
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.put("threw", String.valueOf(t));
        } finally {
            ctx.runOnClient(mc -> Mod.staticCall("roomsim.SimMobFloor", "setEnabled", false));
            if (codeBefore.isBlank()) {
                System.clearProperty("testkit.mobfloorCode");
            } else {
                System.setProperty("testkit.mobfloorCode", codeBefore);
            }
        }
        if (mobs < 100) {
            bad.put("mobs", "only " + mobs + ": nothing was tested");
        }
        if (!left.isEmpty()) {
            bad.put("rooms on no floor of the fixture", left.toString());
        }
        String detail = rooms + " mob room(s) on " + codes.size() + " floor(s), " + mobs + " mob(s)" + (bad.isEmpty() ? "" : " | FAILED: " + bad);
        System.out.println("[" + CASE + "] " + (bad.isEmpty() ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(CASE);
        Report.caseFinished(CASE, bad.isEmpty() ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(CASE);
        if (!bad.isEmpty()) {
            throw new AssertionError(detail);
        }
    }

    private static List<String> codes() {
        try (InputStream in = SimMobGround1228Tests.class.getResourceAsStream("/testkit-fixtures/mob-ground-floors-1228.txt")) {
            return in == null ? List.of() : new String(in.readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.isBlank()).toList();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    private static Set<String> mobRooms() {
        Set<String> out = new TreeSet<>();
        for (Object n : ((Map<?, ?>) Mod.staticCall("roomsim.SimFloorGen", "usableRooms")).keySet()) {
            String type = String.valueOf(Mod.staticCall("roomsim.SimFloorGen", "typeOf", n)).toUpperCase(java.util.Locale.ROOT);
            if (Set.of("NORMAL", "RARE", "CHAMPION").contains(type)) {
                out.add((String) n);
            }
        }
        return out;
    }

    /** Fresh floors that hold every room of {@code left}; run once, printed for the fixture. */
    private static List<String> cover(Set<String> left) {
        List<String> out = new ArrayList<>();
        Object f7 = Mod.enumValue("roomsim.SimFloorGen$Floor", "F7");
        for (int round = 0; round < 40 && !left.isEmpty(); round++) {
            Object best = null;
            Set<String> gain = Set.of();
            for (int i = 0; i < 25; i++) {
                Object p = Mod.staticCall("roomsim.SimFloorGen", "plan", f7, 2, 6);
                if (p == null) {
                    continue;
                }
                Set<String> has = new TreeSet<>(left);
                has.retainAll(Set.of((Object[]) Mod.call(Mod.call(p, "decoded"), "nameTable")));
                if (has.size() > gain.size()) {
                    best = p;
                    gain = has;
                }
            }
            if (best != null) {
                left.removeAll(gain);
                out.add((String) Mod.call(best, "code"));
                System.out.println("[" + CASE + "] FLOOR " + out.getLast());
            }
        }
        out.addAll(drawn(left));
        return out;
    }

    private static String entrance() {
        return ((Map<?, ?>) Mod.staticCall("roomsim.SimFloorGen", "usableRooms")).keySet().stream()
                .map(String::valueOf)
                .filter(n -> "ENTRANCE".equalsIgnoreCase(String.valueOf(Mod.staticCall("roomsim.SimFloorGen", "typeOf", n))))
                .findFirst().orElseThrow();
    }

    /** A room a drawn floor left with no doorway, on a floor of its own right beside the Entrance. */
    private static List<String> alone(Set<String> left) {
        List<String> out = new ArrayList<>();
        for (String name : left) {
            for (int slot : new int[]{1, 6}) {
                Object p = Mod.staticCall("roomsim.SimFloorGen", "planExplicit", new LinkedHashMap<>(Map.of(0, entrance(), slot, name)), true);
                if (((Object[]) Mod.call(Mod.call(p, "decoded"), "nameTable")).length == 2) {
                    out.add((String) Mod.call(p, "code"));
                    System.out.println("[" + CASE + "] FLOOR " + out.getLast());
                    break;
                }
            }
        }
        return out;
    }

    private static boolean hasDoorway(Object layout, int r) {
        for (int t : (int[]) Mod.call(layout, "tiles", r)) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = t % GRID + d.getStepX();
                int z = t / GRID + d.getStepZ();
                if (x >= 0 && z >= 0 && x < GRID && z < GRID && (Boolean) Mod.call(layout, "isDoor", z * GRID + x)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The rooms the generator never picked, on drawn floors beside an Entrance. */
    private static List<String> drawn(Set<String> left) {
        String entrance = entrance();
        List<String> out = new ArrayList<>();
        List<String> todo = new ArrayList<>(left);
        while (!todo.isEmpty()) {
            Map<Integer, String> map = new LinkedHashMap<>(Map.of(0, entrance));
            Object plan = null;
            for (var it = todo.iterator(); it.hasNext(); ) {
                String name = it.next();
                for (int slot = 1; slot < 36; slot++) {
                    if (map.containsKey(slot)) {
                        continue;
                    }
                    map.put(slot, name);
                    Object p = Mod.staticCall("roomsim.SimFloorGen", "planExplicit", map, true);
                    if (((Object[]) Mod.call(Mod.call(p, "decoded"), "nameTable")).length == map.size()) {
                        plan = p;
                        it.remove();
                        break;
                    }
                    map.remove(slot);
                }
            }
            if (plan == null) {
                System.out.println("[" + CASE + "] on no floor: " + todo);
                return out;
            }
            out.add((String) Mod.call(plan, "code"));
            System.out.println("[" + CASE + "] FLOOR " + out.getLast());
        }
        return out;
    }

    /** Room to {mobs, mobs shut in}; the shut-in ones go in {@code bad}. */
    private static java.util.concurrent.CompletableFuture<Map<String, int[]>> onServer(Minecraft mc, Map<String, String> bad) {
        return mc.getSingleplayerServer().submit(() -> {
            ServerLevel level = mc.getSingleplayerServer().overworld();
            Object layout = Mod.staticCall(LAYOUT, "current");
            Set<String> wanted = mobRooms();
            Map<String, int[]> out = new LinkedHashMap<>();
            Map<Integer, Set<BlockPos>> air = new LinkedHashMap<>();
            Set<Integer> seen = new HashSet<>();
            for (int r = 0; r < (Integer) Mod.call(layout, "roomCount"); r++) {
                String name = (String) Mod.call(layout, "name", r);
                if (name != null && wanted.contains(name) && hasDoorway(layout, r)) {
                    out.put(name, new int[2]);
                }
            }
            BlockPos zero = (BlockPos) Mod.staticCall(LAYOUT, "cellCenter", 0, 0);
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(zero.getX() - 20, -64, zero.getZ() - 20,
                    zero.getX() + 200, 320, zero.getZ() + 200), LivingEntity::isAlive)) {
                int r = (Integer) Mod.call(layout, "roomAtWorld", m.getX(), m.getZ());
                String name = r < 0 ? null : (String) Mod.call(layout, "name", r);
                if (name == null || !out.containsKey(name)) {
                    continue;
                }
                out.get(name)[0]++;
                Set<BlockPos> reach = air.computeIfAbsent(r, k -> fromDoors(level, layout, k));
                if (seen.add(r)) {
                    System.out.println("[" + CASE + "] " + name + " air " + reach.size());
                }
                if (!reach.contains(m.blockPosition()) && !reach.contains(m.blockPosition().above())) {
                    out.get(name)[1]++;
                    bad.merge(name, m.blockPosition().toShortString(), (a, b) -> a + " / " + b);
                }
            }
            out.forEach((name, n) -> {
                if (n[0] == 0) {
                    bad.merge(name, "no mob", (a, b) -> a + " / " + b);
                }
            });
            return out;
        });
    }

    /** Every block of room {@code r} a body can pass, joined through such blocks to one of its doorways. */
    private static Set<BlockPos> fromDoors(ServerLevel level, Object layout, int r) {
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        for (int t : (int[]) Mod.call(layout, "tiles", r)) {
            for (Direction d : Direction.Plane.HORIZONTAL) {
                int x = t % GRID + d.getStepX();
                int z = t / GRID + d.getStepZ();
                if (x < 0 || z < 0 || x >= GRID || z >= GRID || !(Boolean) Mod.call(layout, "isDoor", z * GRID + x)) {
                    continue;
                }
                BlockPos door = (BlockPos) Mod.staticCall(LAYOUT, "cellCenter", x, z);
                for (int in = 2; in <= 4; in++) {
                    BlockPos b = door.relative(d.getOpposite(), in);
                    if (passable(level, b) && seen.add(b)) {
                        queue.add(b);
                    }
                }
            }
        }
        // The room's own tiles only: past the grid's edge roomAtWorld still names it, and the flood never ends.
        int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (int t : (int[]) Mod.call(layout, "tiles", r)) {
            BlockPos c = (BlockPos) Mod.staticCall(LAYOUT, "cellCenter", t % GRID, t / GRID);
            box[0] = Math.min(box[0], c.getX() - 16);
            box[1] = Math.min(box[1], c.getZ() - 16);
            box[2] = Math.max(box[2], c.getX() + 16);
            box[3] = Math.max(box[3], c.getZ() + 16);
        }
        Map<Long, Boolean> inRoom = new java.util.HashMap<>();
        int top = ((BlockPos) Mod.staticCall(LAYOUT, "cellCenter", 0, 0)).getY() + 40;
        while (!queue.isEmpty()) {
            BlockPos p = queue.poll();
            for (Direction d : Direction.values()) {
                BlockPos n = p.relative(d);
                if (n.getY() > level.getMinY() && n.getY() < top && !seen.contains(n)
                        && n.getX() >= box[0] && n.getZ() >= box[1] && n.getX() <= box[2] && n.getZ() <= box[3] && passable(level, n)
                        && inRoom.computeIfAbsent(BlockPos.asLong(n.getX(), 0, n.getZ()), k ->
                        (Integer) Mod.call(layout, "roomAtWorld", n.getX() + 0.5, n.getZ() + 0.5) == r)) {
                    seen.add(n);
                    queue.add(n);
                }
            }
        }
        return seen;
    }

    private static boolean passable(ServerLevel level, BlockPos p) {
        var s = level.getBlockState(p);
        return s.getCollisionShape(level, p).isEmpty() || s.is(net.minecraft.tags.BlockTags.CLIMBABLE);
    }
}
