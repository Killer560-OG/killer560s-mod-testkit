package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1222-sim-hl-nextroom</b> (mod highlight-next-room-1222, killer560 2026-12-22: "if I'm in green room, it will still
 * work on the room right in front ... it would still show if I'm in green room, the mobs in gold room"). Hypixel sends the
 * next room's mobs before their name tags, so Dungeon Mob Highlight's Include Next Rooms draws a mob waiting on one of that
 * room's starred spawn spots until the map shows the room opened.
 * <p>
 * On 1122-sim-ac-killplan's fixed floor with the sim's own mobs removed, he stands in the Entrance; the room a door away
 * and a room two doors away each get one spawn spot (BloodRushData.putForTest) at a cell center, and client-only zombies
 * with chosen ids are put: A on the next room's spot with no tag, B seven blocks off it, D beside it with a plain name
 * tag one id up, E beside it with a starred tag (the control: drawn on any jar), C on the far room's spot.
 * <p>
 * Asserts by MobEspFeature.drawnColors: switch off, only E; switch on, A too (in E's color) and never B, C or D, with the
 * spots not rebuilt while he stands still; after he walks into the next room A is no longer drawn (opened: real tags
 * only) and C is (now one door away); switch off again, C is gone. A jar without the switch fails on the first of these.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimHlNextRoom1222Tests implements FabricClientGameTest {

    private static final String NAME = "1222-sim-hl-nextroom";
    private static final String ESP = "com.killer560.hub.mobesp.MobEspFeature";
    private static final String ESP_CONFIG = "com.killer560.hub.mobesp.MobEspConfig";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String HELD_MAP = "com.killer560.hub.livemap.HeldMap";
    private static final String BOXES = "com.killer560.hub.bloodrush.BloodRushData";
    private static final int A = 931_000, B = 931_002, C = 931_004, D = 931_006, E = 931_008;

    /** What the scene stands on: the rooms by layout index, their names and the two spawn spots in the world. */
    private record Scene(String here, String next, String far, BlockPos nextSpot, BlockPos farSpot, String problem) {
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!Ap3Crystal1109Cases.cheatBuild()) {
            Scenario.skipped(NAME, "cheat jar only: the mobs are behind walls, and only Mob ESP draws through them");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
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
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        List<String> failures = new ArrayList<>();
        System.setProperty("testkit.mobfloorCode", SimAcKillPlanTests.CODE);
        try {
            SimMobFloorTests.buildMobFloor(ctx, new ArrayList<>(), new ArrayList<>());
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(16);
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{false});
                ModUnderTest.staticCall(SIM_MOBS, "clear", new Class<?>[]{Minecraft.class}, new Object[]{mc});
            });
            ctx.waitTicks(40);
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            System.clearProperty("testkit.mobfloorCode");
            ctx.runOnClient(mc -> {
                for (int id = A; id <= E + 1 && mc.level != null; id++) {
                    mc.level.removeEntity(id, Entity.RemovalReason.DISCARDED);
                }
                ModUnderTest.staticCall(BOXES, "resetForTest");
                // Nothing here saved the config, so the file still holds what it held before.
                ModUnderTest.staticCall(ESP_CONFIG, "load");
                ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class}, new Object[]{true});
                mc.options.renderDistance().set(renderBefore);
            });
            SimMobFloorTests.leave(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        println("PASS");
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        BlockPos entrance = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "current");
            int room = SimAutoClear1020Tests.roomIndex(layout, "Entrance");
            return room < 0 ? null : (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tiles(layout, room)[0]});
        });
        if (entrance == null || !moveTo(ctx, entrance)) {
            failures.add("no Entrance to stand in on this floor (cell center " + entrance + ")");
            return;
        }
        Scene s = ctx.computeOnClient(mc -> scene());
        println("scene: he is in " + s.here() + ", next room " + s.next() + " spot " + s.nextSpot() + ", far room " + s.far()
                + " spot " + s.farSpot());
        if (s.problem() != null || !"Entrance".equals(s.here())) {
            failures.add("no scene on this floor: " + (s.problem() != null ? s.problem() : "he stands in " + s.here()
                    + ", not the Entrance"));
            return;
        }
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(ESP_CONFIG);
            ModUnderTest.set(cfg, "setStarredMobs", true);
            ModUnderTest.set(cfg, "setHideGhostMobs", false);
            ModUnderTest.set(cfg, "setMobEsp", true);
            BlockPos n = s.nextSpot();
            BlockPos f = s.farSpot();
            zombie(mc, A, n.getX() + 0.5, n.getY(), n.getZ() + 0.5);
            zombie(mc, B, n.getX() + 7.5, n.getY(), n.getZ() + 0.5);
            zombie(mc, D, n.getX() - 1.0, n.getY(), n.getZ() + 0.5);
            tag(mc, D + 1, n.getX() - 1.0, n.getY() + 2.0, n.getZ() + 0.5, "Zombie Knight 1.3M\u2764");
            zombie(mc, E, n.getX() + 0.5, n.getY(), n.getZ() + 2.0);
            tag(mc, E + 1, n.getX() + 0.5, n.getY() + 2.0, n.getZ() + 2.0, "\u272f Zombie Knight 1.3M\u2764");
            zombie(mc, C, f.getX() + 0.5, f.getY(), f.getZ() + 0.5);
        });
        boolean hasSwitch = ctx.computeOnClient(mc -> {
            try {
                ModUnderTest.config(ESP_CONFIG).getClass().getMethod("setNextRooms", boolean.class);
                return true;
            } catch (NoSuchMethodException e) {
                return false;
            }
        });

        // ---- switch off: only the mob with a real star tag ----
        ctx.waitTicks(15);
        Map<Integer, Integer> off = drawn(ctx);
        println("switch off: drawn " + off.keySet());
        if (!off.containsKey(E)) {
            failures.add("the control mob with a starred tag is not drawn, so the highlight never ran: " + off.keySet());
            return;
        }
        check(failures, off, "switch off", false, false, false);
        if (!hasSwitch) {
            failures.add("this jar has no Include Next Rooms switch: from the Entrance the mob waiting on " + s.next()
                    + "'s starred spawn spot is not highlighted (drawn " + off.keySet() + ")");
            return;
        }

        // ---- switch on: the mob on the next room's spot, none of the others ----
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(ESP_CONFIG), "setNextRooms", true));
        ctx.waitTicks(15);
        Map<Integer, Integer> on = drawn(ctx);
        println("switch on: drawn " + on.keySet());
        check(failures, on, "switch on in " + s.here(), true, false, true);
        if (on.containsKey(A) && !on.get(A).equals(on.get(E))) {
            failures.add("the predicted mob is drawn in " + Integer.toHexString(on.get(A)) + ", a starred one in "
                    + Integer.toHexString(on.get(E)));
        }
        ctx.waitTicks(40);
        int rebuilds = rebuilds(ctx);
        ctx.waitTicks(100);
        int after = rebuilds(ctx);
        println("spot rebuilds over 100 ticks standing still: " + (after - rebuilds) + " (total " + after + ")");
        if (after < 1 || after - rebuilds > 4) {
            failures.add("the spawn spots were rebuilt " + (after - rebuilds) + " time(s) in 100 ticks standing still (total "
                    + after + "): they must be rebuilt on a room or map change only");
        }
        Map<Integer, Integer> still = drawn(ctx);
        check(failures, still, "switch on, 140 ticks later", true, false, true);

        // ---- he walks into the next room: it is opened (real tags only), and the far room is now one door away ----
        if (!moveTo(ctx, s.nextSpot().offset(3, 0, 3))) {
            failures.add("no floor to stand on in " + s.next());
            return;
        }
        String now = ctx.computeOnClient(mc -> roomName(ModUnderTest.staticCall(LAYOUT, "current"),
                (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "current"), "currentRoom", new Class<?>[]{},
                        new Object[]{})));
        Map<Integer, Integer> inside = drawn(ctx);
        println("in " + now + ": drawn " + inside.keySet());
        if (!s.next().equals(now)) {
            failures.add("he was put in " + s.next() + " but stands in " + now);
            return;
        }
        check(failures, inside, "in " + now + " (opened)", false, true, true);

        // ---- switch off again ----
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(ESP_CONFIG), "setNextRooms", false));
        ctx.waitTicks(15);
        Map<Integer, Integer> last = drawn(ctx);
        println("switch off again: drawn " + last.keySet());
        check(failures, last, "switch off again", false, false, true);
    }

    /** A drawn exactly when {@code a}, C exactly when {@code c}, B and D never, E when {@code e}. */
    private static void check(List<String> failures, Map<Integer, Integer> drawn, String when, boolean a, boolean c, boolean e) {
        if (drawn.containsKey(A) != a) {
            failures.add(when + ": the untagged mob on the next room's spawn spot is " + (a ? "NOT drawn" : "drawn"));
        }
        if (drawn.containsKey(C) != c) {
            failures.add(when + ": the untagged mob on the far room's spawn spot is " + (c ? "NOT drawn" : "drawn"));
        }
        if (drawn.containsKey(B)) {
            failures.add(when + ": the mob seven blocks from any spawn spot is drawn");
        }
        if (drawn.containsKey(D)) {
            failures.add(when + ": the mob with a plain name tag is drawn");
        }
        if (e && !drawn.containsKey(E)) {
            failures.add(when + ": the mob with a starred tag is no longer drawn");
        }
    }

    /** Client thread: the room he is in, a room a door from it the map shows unopened, and a room a door past that one. */
    private static Scene scene() {
        Object layout = ModUnderTest.staticCall(LAYOUT, "current");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        if (here < 0) {
            return new Scene("none", null, null, null, null, "he stands in no room");
        }
        List<Integer> around = neighbors(layout, here);
        for (int next : around) {
            if (frame(layout, next) == null || (Boolean) ModUnderTest.staticCall(HELD_MAP, "roomOpened",
                    new Class<?>[]{int.class}, new Object[]{tiles(layout, next)[0]})) {
                continue;
            }
            for (int far : neighbors(layout, next)) {
                if (far == here || around.contains(far) || frame(layout, far) == null) {
                    continue;
                }
                BlockPos nextSpot = spot(layout, next);
                BlockPos farSpot = spot(layout, far);
                return new Scene(roomName(layout, here), roomName(layout, next), roomName(layout, far), nextSpot, farSpot,
                        null);
            }
        }
        return new Scene(roomName(layout, here), null, null, null, null, "rooms a door from " + roomName(layout, here) + ": "
                + around.stream().map(r -> roomName(layout, r)).toList() + ", none unopened with a room behind it");
    }

    /** Gives the room one spawn spot, the block at its first cell's center, and returns that block. */
    private static BlockPos spot(Object layout, int room) {
        BlockPos at = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                new Object[]{tiles(layout, room)[0]});
        Object f = frame(layout, room);
        BlockPos rel = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toRelativeBlock",
                new Class<?>[]{f.getClass(), BlockPos.class}, new Object[]{f, at});
        String name = roomName(layout, room);
        ModUnderTest.staticCall(BOXES, "putForTest", new Class<?>[]{String.class, int[][].class},
                new Object[]{name, new int[][]{{rel.getX(), rel.getY(), rel.getZ(), rel.getX(), rel.getY(), rel.getZ()}}});
        @SuppressWarnings("unchecked")
        List<AABB> world = (List<AABB>) ModUnderTest.staticCall(BOXES, "worldBoxes", new Class<?>[]{String.class, f.getClass()},
                new Object[]{name, f});
        if (world.size() != 1 || !world.get(0).contains(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5)) {
            throw new AssertionError(name + ": the test spawn spot is not where it was put: " + world + " vs " + at);
        }
        return at;
    }

    private static List<Integer> neighbors(Object layout, int room) {
        List<Integer> out = new ArrayList<>();
        for (int door = 0; door < 121; door++) {
            if (!(Boolean) ModUnderTest.call(layout, "isDoor", new Class<?>[]{int.class}, new Object[]{door})) {
                continue;
            }
            int[] sides = (int[]) ModUnderTest.staticCall(LAYOUT, "sideCells", new Class<?>[]{int.class}, new Object[]{door});
            int a = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{sides[0]});
            int b = (Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{sides[1]});
            int other = a == room ? b : b == room ? a : -1;
            if (other >= 0 && other != room && !out.contains(other)) {
                out.add(other);
            }
        }
        return out;
    }

    private static int[] tiles(Object layout, int room) {
        return (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
    }

    private static String roomName(Object layout, int room) {
        return room < 0 ? "none" : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{room});
    }

    /** The room's RouteCoords.Frame, or null while its rotation is not known. */
    private static Object frame(Object layout, int room) {
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
        if (cr == null) {
            return null;
        }
        try {
            return Class.forName("com.killer560.hub.autoroutes.RouteCoords$Frame")
                    .getConstructor(String.class, int.class, int.class, int.class)
                    .newInstance(roomName(layout, room), cr[0], cr[1], cr[2]);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void zombie(Minecraft mc, int id, double x, double y, double z) {
        net.minecraft.world.entity.monster.zombie.Zombie m = new net.minecraft.world.entity.monster.zombie.Zombie(
                dev.testkit.compat.McEntities.ZOMBIE, mc.level);
        m.setId(id);
        m.setPos(x, y, z);
        mc.level.addEntity(m);
    }

    private static void tag(Minecraft mc, int id, double x, double y, double z, String name) {
        ArmorStand s = new ArmorStand(mc.level, x, y, z);
        s.setId(id);
        s.setInvisible(true);
        s.setCustomName(Component.literal(name));
        s.setCustomNameVisible(true);
        mc.level.addEntity(s);
    }

    @SuppressWarnings("unchecked")
    private static Map<Integer, Integer> drawn(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> Map.copyOf((Map<Integer, Integer>) ModUnderTest.staticCall(ESP, "drawnColors")));
    }

    private static int rebuilds(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(ESP, "nextRoomRebuilds"));
    }

    /** Puts him on the standable floor nearest the block and waits for the room to settle; false when there is none. */
    private static boolean moveTo(ClientGameTestContext ctx, BlockPos near) {
        BlockPos stand = floor(ctx, near.getX(), near.getY(), near.getZ());
        if (stand == null) {
            return false;
        }
        ctx.runOnClient(mc -> {
            UUID me = mc.player.getUUID();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(stand.getX() + 0.5, stand.getY() + 1.0, stand.getZ() + 0.5);
                }
            });
        });
        ctx.waitTicks(40);
        return true;
    }

    private static BlockPos floor(ClientGameTestContext ctx, int x, int y, int z) {
        AtomicReference<BlockPos[]> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> out.set(new BlockPos[]{SimAutoClear1020Tests.floorNear(server.overworld(), x, z, y, x, z)}));
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get()[0];
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
