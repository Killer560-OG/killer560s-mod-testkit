package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1228-sim-ac-stray-untagged</b> (mod ac-neighbor-mobs-1228, his 12-28 run): Overgrown took a Crypt Dreadlord standing in
 * Dome as its own in the tick of its last death, with no star tag of it in view, then called itself done and left. On an F7
 * sim floor: a mob room B with an open door to a mob room A he fought in (so what wanders into it is not A's). B's second
 * zombie stands 20 blocks into A, seen there by the clear, then loses its star tag; B's first then dies. Asserted: the stray
 * is counted as B's, B is not called done while it lives (the "still alive" hold line), Auto Clear goes to it (its tag shows
 * again that near), kills it and ends B.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcStrayUntagged1228Tests implements FabricClientGameTest {

    private static final String NAME = "1228-sim-ac-stray-untagged";
    private static final String AUTO = SimAcLooking1127.AUTO;
    private static final int NEAR = 10;
    /** From here on the stray in view is enough: a spawn spot out of sight of the stand he fights from is never judged. */
    private static final int SPOTS_BY = 60;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcStraySolved1129Tests.runCase(ctx, NAME, true, (failures, p) -> part(ctx, failures, p));
    }

    private static void part(ClientGameTestContext ctx, List<String> failures, SimAcStraySolved1129Tests.Pair p) {
        roomState(ctx, "clearRoom", p.a());
        SimAcStraySolved1129Tests.spawn(ctx, p.a(), p.deep());
        ctx.waitTicks(10);
        SimAcStraySolved1129Tests.clear(ctx, p.a(), t -> { });   // fought in: A is cleared by kills
        for (int i = 0; i < 40 && !SimAcStraySolved1129Tests.isCleared(ctx, p.a()); i++) {
            ctx.waitTicks(1);
        }
        UUID[] own = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        UUID[] stray = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        if (own == null || stray == null || !SimAcStraySolved1129Tests.isCleared(ctx, p.a())) {
            failures.add("setup: no zombies, or " + p.a() + " does not read done on the map");
            return;
        }
        SimAutoClear1020Tests.moveMob(ctx, stray, Vec3.atBottomCenterOf(p.deep()));
        SimAcStrayNeighbor1206Tests.invulnerable(ctx, own[0], true, null);
        int strayId = SimAcStrayNeighbor1206Tests.invulnerable(ctx, stray[0], true, stray[0]);
        int ownId = SimAcStrayNeighbor1206Tests.invulnerable(ctx, own[0], true, own[0]);
        ctx.waitTicks(10);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        AtomicReference<Component> tag = new AtomicReference<>();
        int[] at = {-1, -1, -1, -1};   // tag gone, own released, own died, stray reached (its tag shows again)
        double[] near = {Double.MAX_VALUE};
        boolean[] early = {false};
        boolean[] seen = {false};
        String[] wait = {"never looked"};
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "stray untagged",
                () -> SimAcLooking1127.startClear(p.b(), done, gaveUp), t -> {
                    ctx.runOnClient(mc -> SimAcStrayNeighbor1206Tests.livedThroughCast(ownId));
                    if (at[0] < 0) {
                        if (t >= 10) {
                            wait[0] = ctx.computeOnClient(mc -> SimAcStrayNeighbor1206Tests.notReady(strayId));
                            seen[0] = wait[0] == null || t >= SPOTS_BY
                                    && ctx.computeOnClient(mc -> SimAcStrayNeighbor1206Tests.notSeen(strayId)) == null;
                        }
                        if (seen[0] || t >= 300) {
                            at[0] = t;
                            SimBloodRushTests.onServer(ctx, (level, sp) -> {
                                Entity stand = level.getEntity(stray[1]);
                                if (stand != null) {
                                    tag.set(stand.getCustomName());
                                    stand.setCustomName(null);
                                }
                                return null;
                            });
                        }
                    } else if (at[1] < 0) {
                        if (t - at[0] >= 5) {
                            at[1] = t;
                            SimAcStrayNeighbor1206Tests.invulnerable(ctx, own[0], false, null);
                        }
                    } else if (at[2] < 0) {
                        if (!ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, own[0]))) {
                            at[2] = t;
                        }
                    } else if (at[3] < 0) {
                        early[0] |= done.get() != null || gaveUp.get() != null;
                        near[0] = Math.min(near[0], ctx.computeOnClient(mc -> mc.player.position()
                                .distanceTo(Vec3.atBottomCenterOf(p.deep()))));
                        if (near[0] <= NEAR) {   // near enough for its tag, as on Hypixel
                            at[3] = t;
                            SimBloodRushTests.onServer(ctx, (level, sp) -> {
                                Entity stand = level.getEntity(stray[1]);
                                if (stand != null) {
                                    stand.setCustomName(tag.get());
                                }
                                return null;
                            });
                            SimAcStrayNeighbor1206Tests.invulnerable(ctx, stray[0], false, null);
                        }
                    }
                });
        boolean strayDead = !ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, stray[0]));
        List<String> log = LogTap.since(mark);
        boolean taken = log.stream().anyMatch(l -> l.contains("counts as " + p.b() + "'s mob (wandered out)"));
        boolean held = log.stream().anyMatch(l -> l.contains(p.b() + ": not left at a death yet") && l.contains("still alive"));
        // Another reason (a tile he was never near) can hold the room before the stray is asked about: then its trip to the stray says it is known.
        boolean trip = log.stream().anyMatch(l -> l.contains("roam to a known mob") && l.contains(" in " + p.b() + ": ")
                && l.contains("in view without its star tag"));
        // In a key room the leave check returns before it writes its hold line.
        boolean keyRoom = log.stream().anyMatch(l -> l.contains("[AutoClear] key room: " + p.b() + " "));
        String line = String.format(Locale.US, "%s with its stray in %s: seen %s (%s), tag gone at %d, own died at %d, taken %s, held %s (key room %s, trip to it %s),"
                        + " came within %.1f, done early %s, stray dead %s, end onDone=%s onGiveUp=%s, %d use(s)", p.b(), p.a(), seen[0],
                wait[0] == null ? "all ready" : wait[0], at[1],
                at[2], taken, held, keyRoom, trip, near[0], early[0], strayDead, done.get(), gaveUp.get(), r.uses);
        System.out.println("[" + NAME + "] " + line);
        if (!seen[0] || at[2] < 0 || r.uses == 0) {
            failures.add("setup: the case did not act: " + line);
            return;
        }
        if (!taken) {
            failures.add("the stray was never counted as " + p.b() + "'s: " + line);
        }
        if (early[0] || !held && !keyRoom && !trip) {
            failures.add(p.b() + " was left with its stray alive: " + line);
        }
        if (near[0] > NEAR) {
            failures.add("Auto Clear did not go to the stray: " + line);
        }
        if (!strayDead || done.get() == null) {
            failures.add("the stray was not killed and " + p.b() + " ended: " + line);
        }
    }

    private static void roomState(ClientGameTestContext ctx, String method, String room) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", method,
                new Class<?>[]{String.class}, new Object[]{room}));
    }
}
