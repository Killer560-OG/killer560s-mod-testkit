package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1227-sim-ac-stray-cleared</b>: Auto Clear stood 27 s in a cleared Waterfall, taking the mobs of the cleared Grand
 * Library next door for its own every tick, so the prince's tomb it had stayed for never got its turn. Room A's two starred
 * zombies are seen while A is open, then lose their star tags (too far off, on Hypixel) and A turns cleared with both alive.
 * Room B next door turns cleared on the map with a tomb still to do as he stands in it. Asserted: no mob of A counts for B,
 * the tomb step ends and the clear is done within {@link #MAX_TICKS} ticks. The zombies take no damage and must still stand.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStrayCleared1227Tests implements FabricClientGameTest {

    private static final String NAME = "1227-sim-ac-stray-cleared";
    private static final String AUTO = SimAcLooking1127.AUTO;
    /** The tomb step waits some 12 ticks for a mob to come out. */
    private static final int MAX_TICKS = 60;
    private static final int HUNG = 200;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcStraySolved1129Tests.runCase(ctx, NAME, true, (failures, p) -> part(ctx, failures, p));
    }

    private static void part(ClientGameTestContext ctx, List<String> failures, SimAcStraySolved1129Tests.Pair p) {
        roomState(ctx, "clearRoom", p.a());
        UUID[] a1 = SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
        UUID[] a2 = SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
        UUID[] own = SimAcStraySolved1129Tests.spawn(ctx, p.b(), inside(ctx, p));
        if (a1 == null || a2 == null || own == null) {
            failures.add("setup: could not spawn the three zombies");
            return;
        }
        onServer(ctx, a1, a2, true);
        ctx.waitTicks(10);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        int[] at = {-1, -1, -1};   // home known and tags gone; B asked for; B cleared with its tomb to do
        String[] premise = {"never got that far"};
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "stray cleared",
                () -> SimAcLooking1127.startClear(p.a(), new AtomicReference<>(), new AtomicReference<>()), t -> {
                    if (at[0] < 0) {
                        if (p.a().equals(ctx.computeOnClient(mc -> home(mc.level, a1[0])))
                                && p.a().equals(ctx.computeOnClient(mc -> home(mc.level, a2[0])))) {
                            at[0] = t;
                            onServer(ctx, a1, a2, false);
                        }
                    } else if (at[1] < 0) {
                        if (!ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, a1[1])
                                || SimAcLooking1127.aliveOnClient(mc, a2[1]))) {
                            at[1] = t;
                            roomState(ctx, "markCleared", p.a());
                            ctx.runOnClient(mc -> SimAcLooking1127.startClear(p.b(), done, gaveUp));
                        }
                    } else if (at[2] < 0) {
                        if (p.b().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                            at[2] = t;
                            premise[0] = ctx.computeOnClient(mc -> p.a().equals(home(mc.level, a1[0]))
                                    && p.a().equals(home(mc.level, a2[0])) ? null : "A's mobs lost their home");
                            SimAcLooking1127.kill(ctx, own[0]);
                            // One client task: a tick between the two ends the clear before the tomb is there.
                            ctx.runOnClient(mc -> {
                                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "markCleared",
                                        new Class<?>[]{String.class}, new Object[]{p.b()});
                                tombToDo(p.b(), p.in());   // air: the floor below is tomb stone in some rooms
                            });
                        }
                    } else if (t - at[2] > HUNG) {
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
                    }
                });
        long taken = LogTap.since(mark).stream().filter(l -> l.contains("counts as " + p.b() + "'s mob (wandered out)")).count();
        long tomb = LogTap.since(mark).stream().filter(l -> l.contains("[AutoClear] Prince: tomb at "
                + p.in().toShortString() + " opened")).count();
        boolean stand = ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, a1[0])
                && SimAcLooking1127.aliveOnClient(mc, a2[0]));
        int took = r.ticks - at[2];
        String line = String.format(Locale.US, "%s next to the cleared %s: tags gone at %d, asked for at %d, cleared with a tomb"
                        + " to do at %d, over %d tick(s) later (onDone=%s onGiveUp=%s), %d stray line(s), %d tomb line(s), %d use(s),"
                        + " %s's two still stand %s", p.b(), p.a(), at[0], at[1], at[2], took, done.get(), gaveUp.get(), taken,
                tomb, r.uses, p.a(), stand);
        System.out.println("[" + NAME + "] " + line);
        if (at[2] < 0 || premise[0] != null || !stand || r.uses == 0) {
            failures.add("setup: " + premise[0] + ", so the case proves nothing: " + line);
            return;
        }
        if (taken > 0) {
            failures.add("the mobs of the cleared " + p.a() + " were taken for the cleared " + p.b() + "'s: " + line);
        }
        if (tomb == 0) {
            failures.add("the tomb never got its turn: " + line);
        }
        if (done.get() == null || took > MAX_TICKS) {
            failures.add("the clear did not end within " + MAX_TICKS + " ticks: " + line);
        }
    }

    /** B's own mob stands this far past the door: by it, the block to hit it from can be across the door in A. */
    private static BlockPos inside(ClientGameTestContext ctx, SimAcStraySolved1129Tests.Pair p) {
        BlockPos at = p.in().offset(p.in().getX() - p.out().getX(), 0, p.in().getZ() - p.out().getZ());
        BlockPos floor = SimBloodRushTests.onServer(ctx, (level, sp) ->
                SimAutoClear1020Tests.floorNear(level, at.getX() + 0.5, at.getZ() + 0.5, p.in().getY(), 0, 0));
        return floor != null && p.b().equals(ctx.computeOnClient(mc ->
                SimAutoClear1020Tests.roomNameAt(floor.getX() + 0.5, floor.getZ() + 0.5))) ? floor : p.in();
    }

    /** The room {@code mob} counts for in Auto Clear's own table, null for none. Client thread. */
    private static String home(net.minecraft.client.multiplayer.ClientLevel level, UUID mob) {
        for (Entity e : level.entitiesForRendering()) {
            if (mob.equals(e.getUUID())) {
                return ((Map<?, ?>) get("homeRooms")).get(e.getId()) instanceof String s ? s : null;
            }
        }
        return null;
    }

    /** {@code room} has a tomb of one block that is gone at the next look: the step then waits for its mob, and ends. */
    private static void tombToDo(String room, BlockPos block) {
        set("princeFor", room);
        set("princeAnchor", block);
        set("midasLid", List.of(block));
        set("tombType", ModUnderTest.enumValue("com.killer560.hub.secretwaypoints.CryptScanner$Type", "PRINCE"));
        set("princeHunt", false);
        set("princeDone", false);
    }

    private static Object get(String field) {
        try {
            var f = Class.forName(AUTO).getDeclaredField(field);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's " + field + " could not be read: " + e, e);
        }
    }

    private static void set(String field, Object value) {
        try {
            var f = Class.forName(AUTO).getDeclaredField(field);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's " + field + " could not be set: " + e, e);
        }
    }

    /** Makes both zombies safe from every hit, or takes their star tags away. */
    private static void onServer(ClientGameTestContext ctx, UUID[] a, UUID[] b, boolean safe) {
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            for (UUID[] pair : List.of(a, b)) {
                Entity e = level.getEntity(pair[safe ? 0 : 1]);
                if (e != null && safe) {
                    level.getServer().getCommands().performPrefixedCommand(level.getServer().createCommandSourceStack()
                            .withSuppressedOutput(), "data merge entity " + pair[0] + " {Invulnerable:1b}");
                } else if (e != null) {
                    e.discard();
                }
            }
            return null;
        });
    }

    private static void roomState(ClientGameTestContext ctx, String method, String room) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", method,
                new Class<?>[]{String.class}, new Object[]{room}));
    }
}
