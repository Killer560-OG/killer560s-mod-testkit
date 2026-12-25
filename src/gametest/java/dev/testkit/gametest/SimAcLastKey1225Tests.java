package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * <b>1225-sim-ac-lastkey</b>: his own "has obtained Wither Key!" line comes while the trip to a handed-over room is under way
 * and he still stands in the room before it (the last room's key, picked up after Autopilot went on). The new room must be
 * cleared by its kills. Origin read the pickup at its next decision, after the landing, took it for the new room's own key
 * and handed the room back with every mob alive (Gold in run i1 of 1121-sim-acplan-clearthensecret, cleared 4 s later on a
 * second visit).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcLastKey1225Tests implements FabricClientGameTest {

    private static final String KEYS = "com.killer560.hub.doorkeys.DungeonKeys";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        SimAcAudit1216Kit.run(ctx, "1225-sim-ac-lastkey", SimAcLastKey1225Tests::lastKey);
    }

    private static int ownPickups(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(KEYS, "ownPickups"));
    }

    private static void lastKey(ClientGameTestContext ctx, List<String> failures, String name) {
        SimAcAudit1216Kit.Prepared p = SimAcAudit1216Kit.prepare(ctx, failures, true);   // the farthest room: a trip of many warps
        if (p == null) {
            return;
        }
        int before = ownPickups(ctx);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        int[] at = {-1, -1, -1};   // ticks: the line sent, read by the mod, first seen standing in the room
        String[] stoodIn = {null};
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAcAudit1216Kit.clear(ctx, p, done, gaveUp, null, t -> {
            String here = SimAutoClear1020Tests.standingIn(ctx);
            boolean arrived = p.room().equals(here);
            if (at[0] < 0 && !arrived
                    && ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SimAcAudit1216Kit.EXEC, "isBusy"))) {
                at[0] = t;
                ctx.runOnClient(mc -> {
                    String line = mc.player.getGameProfile().name() + " has obtained Wither Key!";
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> server.getPlayerList().broadcastSystemMessage(Component.literal(line), false));
                });
            }
            if (at[0] >= 0 && at[1] < 0 && ownPickups(ctx) > before) {
                at[1] = t;
                stoodIn[0] = here;
            }
            if (at[2] < 0 && arrived) {
                at[2] = t;
            }
        });
        int left = SimAcAudit1216Kit.alive(ctx, p);
        boolean leftOnKey = SimAcAudit1216Kit.logged(mark, "its own key was picked up - left now");
        String line = String.format(Locale.US, "lastkey (%s): his key line sent at tick %d with the trip under way, read at tick %d"
                        + " standing in %s, in the room at tick %d; after: %d of %d alive, onDone=%s onGiveUp=%s, left on key %s,"
                        + " %d tick(s), uses %d", p.room(), at[0], at[1], stoodIn[0], at[2], left, p.placed().size(), done.get(),
                gaveUp.get(), leftOnKey, r.ticks, r.uses);
        SimAcAudit1216Kit.println(line);
        if (at[1] < 0 || at[2] <= at[1] || p.room().equals(stoodIn[0])) {
            failures.add("setup: the line was not read before he landed in the room, nothing was tested: " + line);
            return;
        }
        if (leftOnKey || left > 0 || done.get() == null) {
            failures.add("the last room's key ended the next room's clear with its mobs alive: " + line);
        }
    }
}
