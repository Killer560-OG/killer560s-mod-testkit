package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Auto Trap from anywhere in the room: he is put on a spot of each trap (the doorway, across the floor, ledges, a pit
 * no walk leaves) and the route's first action has to begin by itself. Per rotation the doorway and one far spot, every
 * spot in the first; from the doorway and from the far end once the whole trap, out of the door. The start spot prints its
 * ticks, which must not grow.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTrapAnyStart1231Tests implements FabricClientGameTest {

    static final String NAME = "1231-sim-trap-anystart";
    private static final String RS = "com.killer560.hub.livemap.RoomStatus";

    private record Spot(String name, double x, double y, double z) {
    }

    private static final Spot DOOR = new Spot("doorway", 15.5, 69, -1.5);
    private static final List<Spot> NEW = List.of(DOOR, new Spot("by the door", 15.5, 69, 3.5),
            new Spot("far corner", 3.5, 69, 3.5), new Spot("middle", 10.5, 69, 15.5), new Spot("east floor", 27.5, 69, 7.5),
            new Spot("south floor", 16.5, 69, 25.5), new Spot("west low floor", 9.5, 67, 27.5),
            new Spot("stair ledge", 22.5, 73, 28.5), new Spot("top far side", 26.5, 75, 24.5),
            new Spot("walled pit", 5.5, 67, 12.5));
    private static final List<Spot> OLD = List.of(DOOR, new Spot("by the door", 15.5, 69, 1.5),
            new Spot("middle", 17.5, 69, 5.5), new Spot("west", 10.5, 69, 2.5), new Spot("west ledge", 8.5, 71, 5.5),
            new Spot("far west ledge", 6.5, 72, 5.5), new Spot("east", 22.5, 69, 2.5),
            new Spot("east ledge", 24.5, 74, 4.5), new Spot("floor pit", 9.5, 63, 11.5));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimTrapLeave1225Tests.run(ctx, NAME, (failures, name) -> {
            for (String trap : new String[]{"New Trap", "Old Trap"}) {
                List<Spot> all = trap.equals("New Trap") ? NEW : OLD;
                for (int rot = 0; rot < 360; rot += 90) {
                    List<Spot> spots = rot == 0 ? all : List.of(DOOR, all.get(all.size() - 3));
                    SimTrapRoutes1121Tests.oneFloor(ctx, failures, trap, rot, (c, f, t, r, tag, north) -> {
                        SimTrapPrePlan1130Tests.setSpeed(c, 400);
                        awaitRoom(c, t);
                        start(c, f, t, tag);
                        for (Spot s : spots) {
                            from(c, f, t, tag, s, false);
                        }
                        if (r == 0 || r == 180) {
                            from(c, f, t, tag, r == 0 ? DOOR : spots.get(1), true);
                        }
                    });
                }
            }
        });
    }

    static void awaitRoom(ClientGameTestContext ctx, String trap) {
        for (int i = 0; i < 300 && ctx.computeOnClient(mc -> SimTrapRoutes1121Tests.roomNamed(
                ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture"), trap)) < 0; i++) {
            ctx.waitTicks(1);
        }
    }

    /** The real place of a room-relative spot of {@code trap}. */
    static Vec3 real(ClientGameTestContext ctx, String trap, double x, double y, double z) {
        return ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            int room = SimTrapRoutes1121Tests.roomNamed(layout, trap);
            int[] clay = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{room});
            try {
                Class<?> frameClass = Class.forName("com.killer560.hub.autoroutes.RouteCoords$Frame");
                Object frame = frameClass.getDeclaredConstructors()[0].newInstance(trap, clay[0], clay[1], clay[2]);
                return (Vec3) ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteCoords", "toReal",
                        new Class<?>[]{frameClass, double.class, double.class, double.class}, new Object[]{frame, x, y, z});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    /** Server-side teleport, as a warp or a walk would leave him there. */
    static void put(ClientGameTestContext ctx, Vec3 at) {
        AtomicBoolean done = new AtomicBoolean();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                server.getPlayerList().getPlayer(uuid).teleportTo(at.x, at.y + 0.05, at.z);
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get(), 200);
    }

    /** Back in the neighbor room with nothing running and this visit forgotten. */
    private static void away(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> Mod.staticCall("modules.Activities", "stop", "autoroutes", "the testkit moves him"));
        SimTrapRoutes1121Tests.standOnTile(ctx, SimTrapRoutes1121Tests.NX, SimTrapRoutes1121Tests.NZ, 0, 0);
        ctx.runOnClient(mc -> {
            if (classExists("com.killer560.hub.autoroutes.TrapEntry")) {
                ModUnderTest.staticCall("com.killer560.hub.autoroutes.TrapEntry", "reset");
            }
            ModUnderTest.staticCall("com.killer560.hub.autoroutes.RouteExecutor", "clearStoppedByUser");
        });
        ctx.waitTicks(5);
    }

    private static boolean classExists(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    /** Standing where the route has always started: the ticks to its first action, printed for the origin comparison. */
    private static void start(ClientGameTestContext ctx, List<String> failures, String trap, String tag) {
        Spot at = trap.equals("New Trap") ? new Spot("start", 19.5, 70, 28.5) : new Spot("start", 12.5, 69, 4.5);
        from(ctx, failures, trap, tag, at, false);
    }

    private static void from(ClientGameTestContext ctx, List<String> failures, String trap, String tag, Spot s, boolean whole) {
        away(ctx);
        Vec3 at = real(ctx, trap, s.x(), s.y(), s.z());
        long mark = LogTap.mark();
        put(ctx, at);
        int first = -1;
        int out = -1;
        boolean in = false;
        int most = whole ? 900 : 300;
        String way = "nothing";
        for (int t = 0; t < most && (whole ? out < 0 : first < 0); t++) {
            ctx.waitTicks(1);
            for (String l : LogTap.since(mark)) {
                if (first < 0 && l.contains("[AutoRoutes] Node #") && l.contains(" begins: player (")) {
                    first = t;
                }
                if (l.contains("[AutoTrap] ") && (l.contains(" to #") || l.contains("pearling"))) {
                    way = l.substring(l.indexOf("[AutoTrap] "));
                }
                if (whole && first >= 0 && out < 0 && l.contains("[AutoTrap] left ")) {
                    out = t;
                }
            }
        }
        String res = String.format(Locale.ROOT, "%s from %s%s: first action after %d ticks%s (%s)", tag, s.name(),
                whole ? ", whole trap" : "", first, whole ? ", out after " + out : "", way);
        System.out.println("[" + NAME + "] " + res);
        if (first < 0 || whole && out < 0) {
            failures.add(res);
            LogTap.since(mark).stream().filter(l -> l.contains("[Auto") || l.contains("[TrapWalk]")
                    || l.contains("[ShortWalk]")).limit(60).forEach(l -> System.out.println("[" + NAME + "]   " + l));
        }
    }
}
