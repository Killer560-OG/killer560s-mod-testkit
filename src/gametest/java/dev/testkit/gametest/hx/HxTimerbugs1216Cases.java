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
 *   <li>{@code 1225-hx-requeue-dt-refused}: a "!dt" after Hypixel refused the requeue to a dead player skips the retry.</li>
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
        s.test("1216-hx-requeue-spectator-retry", HxTimerbugs1216Cases::spectatorRetry);
        s.test("1216-hx-requeue-dt-before-load", HxTimerbugs1216Cases::dtBeforeLoad);
        s.test("1225-hx-requeue-dt-refused", HxTimerbugs1216Cases::dtAfterRefusal);
    }

    /**
     * audit-party-requeue-ghost: dead at the end of a run, Hypixel answers /instancerequeue with "You are not allowed to use
     * that command as a spectator!" and offers "Click HERE to re-queue into The Catacombs!" ~2 s later. Auto Requeue sends
     * once more on that offer, and only once (a second refusal is not retried). Origin never retried.
     */
    private static void spectatorRetry(Session c) {
        try (Settings set = new Settings(c).with(QCFG, "Enabled", true).with(QCFG, "DelaySeconds", 1)
                .with(QCFG, "DisableOnLeave", true)) {
            dungeon(c);
            c.hx().stub("You are not allowed to use that command as a spectator!", "instancerequeue");
            reset(c);
            long before = requeues(c);
            send(c, "chat.extra-stats");
            awaitCommand(c, "instancerequeue", 80);
            c.ctx().waitTicks(30);
            long refused = requeues(c) - before;
            c.hx().chat("      Click HERE to re-queue into The Catacombs!");
            c.ctx().waitTicks(20);
            long retried = requeues(c) - before;
            c.hx().chat("      Click HERE to re-queue into The Catacombs!");
            c.ctx().waitTicks(80);
            long last = requeues(c) - before;
            c.note("sends: after the refusal " + refused + ", after the offer " + retried + ", 4 s later " + last);
            c.check(refused == 1, "premise: one send before Hypixel's offer, got " + refused);
            c.check(retried == 2, "no retry on Hypixel's re-queue offer after the spectator refusal (sends " + retried + ")");
            c.check(last == 2, "retried more than once (sends " + last + ")");
        } finally {
            c.hx().stub(null, "instancerequeue");
            reset(c);
            hub(c);
        }
    }

    /**
     * audit-party-requeue-ghost #4: a "!dt" typed before the dungeon loads used to be cleared by the world change, so the
     * party was requeued anyway. It now skips that run's requeue, and the run after requeues again.
     */
    private static void dtBeforeLoad(Session c) {
        try (Settings set = new Settings(c).with(QCFG, "Enabled", true).with(QCFG, "DelaySeconds", 1)
                .with(QCFG, "DisableOnLeave", true)) {
            dungeon(c);
            c.hx().stub(null, "instancerequeue");
            reset(c);
            long mark = LogTap.mark();
            run(c, () -> Mod.staticCall(Q, "skipRequeueForThisRun"));
            // The dungeon world loads after the "!dt".
            run(c, () -> Mod.setField(Q, "lastLevel", null));
            c.ctx().waitTicks(3);
            long before = requeues(c);
            send(c, "chat.extra-stats");
            c.ctx().waitTicks(50);
            long skipped = requeues(c) - before;
            run(c, () -> Mod.setField(Q, "lastLevel", null));
            c.ctx().waitTicks(3);
            send(c, "chat.extra-stats");
            awaitCommand(c, "instancerequeue", 80);
            c.note("sends after the !dt run " + skipped + "; the next run requeued");
            c.check(skipped == 0, "requeued although downtime was requested before the dungeon loaded");
            c.check(!logLines(mark, "Skipped - downtime was requested").isEmpty(), "no 'Skipped - downtime was requested' line");
        } finally {
            reset(c);
            hub(c);
        }
    }

    /**
     * A "!dt" while the retry waits for Hypixel's offer (the first /instancerequeue was refused to a dead player): origin
     * sent the retry anyway and skipped the NEXT run's requeue instead. The retry is skipped, the next run requeues.
     */
    private static void dtAfterRefusal(Session c) {
        try (Settings set = new Settings(c).with(QCFG, "Enabled", true).with(QCFG, "DelaySeconds", 1)
                .with(QCFG, "DisableOnLeave", true)) {
            dungeon(c);
            c.hx().stub("You are not allowed to use that command as a spectator!", "instancerequeue");
            reset(c);
            run(c, () -> Mod.setField(Q, "lastLevel", null));
            c.ctx().waitTicks(3);
            long mark = LogTap.mark();
            long before = requeues(c);
            send(c, "chat.extra-stats");
            awaitCommand(c, "instancerequeue", 80);
            c.waitUntil("the refused requeue waits for Hypixel's offer", mc -> (Boolean) Mod.field(Q, "waitOffer"), 40);
            run(c, () -> Mod.staticCall(Q, "skipRequeueForThisRun"));
            c.hx().chat("      Click HERE to re-queue into The Catacombs!");
            c.ctx().waitTicks(40);
            long sent = requeues(c) - before;
            boolean said = !logLines(mark, "Skipped - downtime was requested").isEmpty();
            c.hx().stub(null, "instancerequeue");
            run(c, () -> Mod.setField(Q, "lastLevel", null));
            c.ctx().waitTicks(3);
            send(c, "chat.extra-stats");
            c.ctx().waitTicks(60);
            long next = requeues(c) - before - sent;
            c.note("sends in the run of the !dt " + sent + " (one is the refused one), in the next run " + next);
            c.check(sent == 1, "requeued on the offer although downtime was requested (sends " + sent + ")");
            c.check(said, "no 'Skipped - downtime was requested' line");
            c.check(next == 1, "the next run's requeue was skipped instead (sends " + next + ")");
        } finally {
            c.hx().stub(null, "instancerequeue");
            reset(c);
            run(c, () -> Mod.setField(Q, "downtimeSkip", false));
            hub(c);
        }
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
