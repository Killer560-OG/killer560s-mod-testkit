package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1206-sim-ac-stray-neighbor</b>: a room B is left at its last death only after its starred mob standing in a done
 * neighbor A is killed. B holds one starred zombie; a second stands 20 blocks into A, cleared on the map (a mob room A by
 * killing its own mob first: what still stands there is another room's). B's spawn spots are set spent and its tiles seen
 * (in a long room one can stay out of range for as long as he stands at the zombie), and the first is kept alive until the
 * second is seen, so the leave-at-last-death check is the first thing that runs when it dies. The held zombie is marked
 * as one that lived through a cast: otherwise Auto Clear counts it dead the moment a Wither Impact reaches it, takes the
 * stray early (or leaves B) while it still stands. Asserted: the stray counted
 * as B's in the tick of that death, with no look in between, and dead before B is done. A jar that leaves at the last
 * death ends B with the stray alive.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStrayNeighbor1206Tests implements FabricClientGameTest {

    private static final String NAME = "1206-sim-ac-stray-neighbor";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String HOLD = "not left at a death yet - a starred mob of the room stands in a neighbor";
    private static final int RELEASE_BY = 300;
    /** The death's own decision takes the stray; one tick for the client's own look at the death. */
    private static final int MAX_TAKEN_AFTER_DEATH = 2;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcStraySolved1129Tests.runCase(ctx, NAME, (failures, p) -> part(ctx, failures, p));
    }

    private static void part(ClientGameTestContext ctx, List<String> failures, SimAcStraySolved1129Tests.Pair p) {
        roomState(ctx, p.aMob() ? "clearRoom" : "markCleared", p.a());
        if (p.aMob()) {
            UUID[] first = SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
            ctx.waitTicks(10);
            SimAcStraySolved1129Tests.Outcome a = SimAcStraySolved1129Tests.clear(ctx, p.a(), t -> { });
            for (int i = 0; i < 40 && !SimAcStraySolved1129Tests.isCleared(ctx, p.a()); i++) {
                ctx.waitTicks(1);
            }
            println(p.a() + " fought in first: " + (first == null ? "no zombie, " : "") + a);
        }
        UUID[] own = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        UUID[] stray = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        if (own == null || stray == null) {
            failures.add("setup: could not spawn the two zombies in " + p.b());
            return;
        }
        SimAutoClear1020Tests.moveMob(ctx, stray, Vec3.atBottomCenterOf(p.deep()));
        int strayId = invulnerable(ctx, own[0], true, stray[0]);
        int ownId = invulnerable(ctx, own[0], true, own[0]);
        ctx.waitTicks(10);
        if (!SimAcStraySolved1129Tests.isCleared(ctx, p.a())) {
            failures.add("setup: " + p.a() + " does not read done on the map, so the case proves nothing");
        }
        println("zombie of " + p.b() + " at " + p.in().toShortString() + " (held alive), stray " + strayId + " at "
                + p.deep().toShortString() + " in the done " + p.a());
        int[] released = {-1};
        String[] why = {"never"};
        int[] died = {-1};
        int[] took = {-1};
        long mark = LogTap.mark();
        SimAcStraySolved1129Tests.Outcome o = SimAcStraySolved1129Tests.clear(ctx, p.b(), t -> {
            // premise: every tile of B counts as seen and every spawn spot as spent, or a long room is held on those
            // before the stray check
            ctx.runOnClient(mc -> {
                allTilesSeen();
                allSpotsSpent();
            });
            if (released[0] >= 0) {
                if (died[0] < 0 && !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, own[0]))) {
                    died[0] = t;
                }
                if (took[0] < 0 && LogTap.since(mark).stream().anyMatch(l ->
                        l.contains("counts as " + p.b() + "'s mob (wandered out)"))) {
                    took[0] = t;
                }
                return;
            }
            ctx.runOnClient(mc -> livedThroughCast(ownId));
            String wait = t < 10 ? "first ticks" : ctx.computeOnClient(mc -> notReady(strayId));
            if (wait == null || t >= RELEASE_BY) {
                released[0] = t;
                why[0] = wait == null ? "ready" : "gave up waiting: " + wait;
                invulnerable(ctx, own[0], false, null);
            }
        });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(
                new SimAutoClearTests.Placed(p.b(), false, own[0], p.in()),
                new SimAutoClearTests.Placed(p.b(), false, stray[0], p.deep())));
        int hold = -1;
        int done = -1;
        int otherHold = -1;
        List<String> log = LogTap.since(mark);
        for (int i = 0; i < log.size(); i++) {
            String l = log.get(i);
            if (l.contains(HOLD)) {
                hold = hold < 0 ? i : hold;
            } else if (l.contains("not left at a death yet") && otherHold < 0) {
                otherHold = i;
            }
            if (l.contains("every starred mob seen here is dead") && done < 0) {
                done = i;
            }
        }
        String line = "own zombie " + alive.get(own[0]) + ", stray " + alive.get(stray[0]) + ", released at tick "
                + released[0] + " (" + why[0] + "), died at " + died[0] + ", stray taken at " + took[0] + ", hold line " + hold
                + ", another hold first " + otherHold
                + ", done line " + done + ", " + o;
        println(line);
        if (!"ready".equals(why[0])) {
            failures.add("setup: the room's own zombie was let die before the premise held (" + why[0] + "): " + line);
        }
        if (!"dead".equals(alive.get(own[0])) || o.r.uses == 0) {
            failures.add("Auto Clear did not kill the room's own zombie (the case did not act): " + line);
        }
        if (hold >= 0) {
            failures.add("held at its last death instead of going for the stray in the same tick: " + line);
        }
        if (!o.took) {
            failures.add("no 'counts as " + p.b() + "'s mob (wandered out)' line: " + line);
        } else if (died[0] < 0 || took[0] - died[0] > MAX_TAKEN_AFTER_DEATH) {
            failures.add("the stray was taken " + (took[0] - died[0]) + " ticks after the death (want at most "
                    + MAX_TAKEN_AFTER_DEATH + "): " + line);
        }
        if (!"dead".equals(alive.get(stray[0])) || o.done == null) {
            failures.add("the stray in the done " + p.a() + " was not killed before " + p.b() + " ended: " + line);
        }
    }

    private static void roomState(ClientGameTestContext ctx, String method, String room) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", method,
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    /** Sets the server zombie (in)vulnerable; returns the entity id of {@code idOf} (or -1). */
    static int invulnerable(ClientGameTestContext ctx, UUID mob, boolean on, UUID idOf) {
        AtomicReference<Integer> id = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(),
                        "data merge entity " + mob + " {Invulnerable:" + (on ? "1b" : "0b") + "}");
                Entity other = idOf == null ? null : server.overworld().getEntity(idOf);
                id.set(other == null ? -1 : other.getId());
            });
        });
        ctx.waitFor(mc -> id.get() != null, 200);
        return id.get();
    }

    /** Null once the leave-at-last-death check has nothing else to hold on: the room's spawn spots are spent and the
     *  stray is seen (not lost). Reads Auto Clear's own state. Client thread. */
    static String notReady(int strayId) {
        try {
            Class<?> ac = Class.forName(AUTO);
            Collection<?> timing = timing(ac);
            Collection<?> spots = (Collection<?>) field(ac, "roomSpots");
            Collection<?> spent = (Collection<?>) field(ac, "spotsSeen");
            if (!timing.isEmpty()) {
                return timing.size() + " spawn spot(s) not judged yet";
            }
            if (!spent.containsAll(spots)) {
                return "a spawn spot is not spent yet (" + spent.size() + " of " + spots.size() + ")";
            }
            return notSeen(strayId);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's state could not be read: " + e, e);
        }
    }

    /** Why Auto Clear does not see the stray now, or null while it does. */
    static String notSeen(int strayId) {
        try {
            Object seen = ((Map<?, ?>) field(Class.forName(AUTO), "seenMobs")).get(strayId);
            if (seen == null) {
                return "the stray is not seen";
            }
            var lost = seen.getClass().getDeclaredMethod("lost");
            lost.setAccessible(true);
            return (Boolean) lost.invoke(seen) ? "the stray is lost from view" : null;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's state could not be read: " + e, e);
        }
    }

    /** The spots in range not judged yet (a jar before 1223 kept them with their times). */
    private static Collection<?> timing(Class<?> ac) throws ReflectiveOperationException {
        try {
            return (Collection<?>) field(ac, "spotsWaiting");
        } catch (NoSuchFieldException e) {
            return ((Map<?, ?>) field(ac, "spotEmptySince")).keySet();
        }
    }

    private static void allTilesSeen() {
        try {
            var f = Class.forName(AUTO).getDeclaredField("roomSightMask");
            f.setAccessible(true);
            f.setInt(null, -1);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's sight mask could not be set: " + e, e);
        }
    }

    @SuppressWarnings("unchecked")
    private static void allSpotsSpent() {
        try {
            Class<?> ac = Class.forName(AUTO);
            ((Collection<Object>) field(ac, "spotsSeen")).addAll((Collection<?>) field(ac, "roomSpots"));
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's spawn spots could not be set: " + e, e);
        }
    }

    @SuppressWarnings("unchecked")
    static void livedThroughCast(int id) {
        try {
            ((Collection<Object>) field(Class.forName(AUTO), "castLived")).add(id);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("Auto Clear's cast survivors could not be set: " + e, e);
        }
    }

    private static Object field(Class<?> c, String name) throws ReflectiveOperationException {
        var f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
