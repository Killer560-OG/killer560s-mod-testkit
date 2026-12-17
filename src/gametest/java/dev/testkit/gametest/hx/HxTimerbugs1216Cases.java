package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.hx.HxKit.Settings;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * Mod timerbugs-1216, from his 26.3 Untested Cheat logs (12-13..12-16).
 * <ul>
 *   <li>{@code 1216-hx-requeue-dt-reason}: a party "!dt" skips the next Auto Requeue; the skip line said "Skipped - a party
 *       member left." (12-13 00:43 F1, nobody had left). It must name the downtime and not a leave.</li>
 *   <li>{@code 1216-hx-pickup-log-quiet}: every item he picked up anywhere wrote an "[AwaitEvents] ... is no secret" INFO
 *       line (1,098 Iron Ingot lines in one Bed Wars session). Outside a dungeon with no route running nothing is written;
 *       in a dungeon the line stays.</li>
 * </ul>
 */
final class HxTimerbugs1216Cases {

    private static final String Q = "dungeonqueue.DungeonQueueFeature";
    private static final String QCFG = "dungeonqueue.DungeonQueueConfig";
    private static final String NO_SECRET = "picked up by you is no secret";

    private HxTimerbugs1216Cases() {
    }

    static void register(Session s) {
        s.test("1216-hx-requeue-dt-reason", HxTimerbugs1216Cases::dtReason);
        s.test("1216-hx-pickup-log-quiet", HxTimerbugs1216Cases::pickupQuiet);
    }

    private static void dtReason(Session c) {
        try (Settings set = new Settings(c).with(QCFG, "Enabled", true).with(QCFG, "DelaySeconds", 1)
                .with(QCFG, "DisableOnLeave", true)) {
            dungeon(c);
            c.hx().stub(null, "instancerequeue");
            reset(c);
            long mark = LogTap.mark();
            run(c, () -> Mod.staticCall(Q, "skipRequeueForThisRun"));
            long before = requeues(c);
            send(c, "chat.extra-stats");
            c.ctx().waitTicks(50);
            c.check(requeues(c) == before, "requeued although downtime was requested");
            c.check(!logLines(mark, "Skipped - downtime was requested").isEmpty(),
                    "no 'Skipped - downtime was requested' line - the skip did not act");
            c.check(logLines(mark, "Skipped - a party member left").isEmpty(),
                    "a downtime skip was reported as 'Skipped - a party member left.'");
        } finally {
            reset(c);
            hub(c);
        }
    }

    private static void pickupQuiet(Session c) {
        hub(c);
        c.server().command("kill @e[type=item]");
        c.ctx().waitTicks(5);
        double[] at = c.onClient(mc -> new double[] {mc.player.getX(), mc.player.getY(), mc.player.getZ()});
        c.server().command(String.format(java.util.Locale.ROOT,
                "summon item %.2f %.2f %.2f {Item:{id:\"minecraft:iron_ingot\",count:1},PickupDelay:32767s,NoGravity:1b}",
                at[0] + 1, at[1] + 1, at[2]));
        c.waitUntil("the client has the Iron Ingot", mc -> !mc.level.getEntitiesOfClass(
                net.minecraft.world.entity.item.ItemEntity.class, mc.player.getBoundingBox().inflate(4)).isEmpty(), 60);
        try {
            long hubMark = LogTap.mark();
            take(c);
            c.ctx().waitTicks(2);
            c.check(logLines(hubMark, NO_SECRET).isEmpty(), "outside a dungeon a pickup wrote: "
                    + logLines(hubMark, NO_SECRET));
            dungeon(c);
            long dMark = LogTap.mark();
            take(c);
            c.ctx().waitTicks(2);
            c.check(!logLines(dMark, NO_SECRET, "Iron Ingot").isEmpty(),
                    "in a dungeon the not-a-secret line is gone too - the pickup was not read (nothing tested)");
        } finally {
            c.server().command("kill @e[type=item]");
            hub(c);
        }
    }

    private static void take(Session c) {
        c.onClient(mc -> {
            var item = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    mc.player.getBoundingBox().inflate(4)).get(0);
            Mod.staticCall("autoroutes.AwaitEvents", "onTakeItem", item.getId(), mc.player.getId());
            return null;
        });
    }

    private static long requeues(Session c) {
        return c.commands().stream().filter(x -> x.startsWith("instancerequeue")).count();
    }

    private static void reset(Session c) {
        run(c, () -> {
            Mod.setField(Q, "notCreator", false);
            Mod.setField(Q, "requeuedThisRun", false);
            Mod.setField(Q, "disableRequeue", false);
            Mod.setField(Q, "pendingTicks", -1);
        });
    }
}
