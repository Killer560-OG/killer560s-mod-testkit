package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.UUID;

/**
 * <b>1229-sim-ac-latemob</b> (mod macslow-mapwait-1229; his 12-29 Dueces: the Zombie Commander loaded 5 ticks after the
 * room was left at its last death and Auto Clear stood 3.3 s "waiting for the map to clear" with it in sight). A whole
 * run with one uncleared mob room and one starred zombie in it. In the tick Auto Clear says every starred mob there is
 * dead, a second starred zombie is spawned on the same spot, the map still not cleared. It must go back in the order at
 * once and be killed within {@value #MAX_DEAD_AFTER} ticks. A jar without it waits 60 ticks for the map first.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcLateMob1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-ac-latemob";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final int MAX_DEAD_AFTER = 30;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcStraySolved1129Tests.runCase(ctx, NAME, (failures, p) -> part(ctx, failures, p));
    }

    private static void part(ClientGameTestContext ctx, List<String> failures, SimAcStraySolved1129Tests.Pair p) {
        UUID[] own = SimAcStraySolved1129Tests.spawn(ctx, p.b(), p.in());
        if (own == null) {
            failures.add("setup: could not spawn the zombie in " + p.b());
            return;
        }
        recheck(ctx, p.b());
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        int[] spawned = {-1};
        int[] died = {-1};
        int[] pairs = {0};
        UUID[] late = {null};
        boolean[] seen = {false};
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, NAME, () -> ModUnderTest.staticCall(AUTO, "start"), t -> {
            if (died[0] >= 0) {
                return;
            }
            SimAcHopTurn1128Tests.onlyMobsEndIt(ctx, p.b());
            if (spawned[0] < 0) {
                if (LogTap.since(mark).stream().anyMatch(l -> l.contains(p.b() + ": every starred mob seen here is dead"))) {
                    spawned[0] = t;
                    pairs[0] = SimAutoClear1020Tests.starredPairCount(ctx);
                    spawn(ctx, p.in());
                }
                return;
            }
            if (late[0] == null) {
                if (SimAutoClear1020Tests.starredPairCount(ctx) > pairs[0]) {
                    late[0] = SimAutoClear1020Tests.newestPair(ctx, pairs[0])[0];
                }
                return;
            }
            boolean alive = ctx.computeOnClient(mc -> SimAcLooking1127.aliveOnClient(mc, late[0]));
            seen[0] |= alive;
            if (seen[0] && !alive) {
                died[0] = t;
                recheck(ctx, p.b());
            }
        });
        boolean back = LogTap.since(mark).stream().anyMatch(l -> l.contains(p.b() + " goes back in the order at once"));
        String line = "left at tick " + spawned[0] + ", late zombie dead at " + died[0] + ", taken back " + back + ", " + r;
        System.out.println("[" + NAME + "] " + line);
        if (spawned[0] < 0 || r.uses == 0) {
            failures.add("setup: " + p.b() + " was never left at its last death: " + line);
        } else if (!back) {
            failures.add("the room was not taken back for the mob that loaded after it was left: " + line);
        }
        if (spawned[0] >= 0 && (died[0] < 0 || died[0] - spawned[0] > MAX_DEAD_AFTER)) {
            failures.add("the late mob was not killed within " + MAX_DEAD_AFTER + " ticks: " + line);
        }
    }

    /** The sim says again whether {@code room} is cleared. */
    private static void recheck(ClientGameTestContext ctx, String room) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRoomState", "clearRoom",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    private static void spawn(ClientGameTestContext ctx, BlockPos at) {
        ctx.runOnClient(mc -> {
            Object kind = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    kind.getClass()}, new Object[]{mc, at, kind});
        });
    }
}
