package dev.testkit.gametest.hx;

import com.google.gson.JsonObject;
import dev.testkit.gametest.logic.ShareSiteCases;
import dev.testkit.gametest.mod.Mod;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * 1229-hx-sharesite-stale-clock (mod sharesiteflake-1229): an earlier run's Split Timers clock left in this world, then
 * Split Timers OFF: the next run is timed by itself, and reaches the stats page and the F7 board exactly once each.
 */
final class HxShareSite1229Cases {

    private static final String SPLITS = "splittimers.SplitTimersFeature";
    private static final String SHARE = ShareSiteCases.FEATURE;

    private HxShareSite1229Cases() {
    }

    static void register(Session s) {
        s.test("1229-hx-sharesite-stale-clock", c -> {
            try (Settings set = new Settings(c).with("runsummary.RunSummaryConfig", "Enabled", false)
                    .with("splittimers.SplitTimersConfig", "Enabled", true);
                 ShareSiteCases.Stub stub = new ShareSiteCases.Stub()) {
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", true));
                dungeon(c);
                c.waitUntil("no delete waiting", mc -> !ShareSiteCases.pendingDelete(), 100);
                send(c, "chat.run-start");
                c.ctx().waitTicks(25);
                send(c, "chat.mort-map");
                c.waitUntil("premise: Split Timers started the earlier run's clock",
                        mc -> ((Number) Mod.staticCall(SPLITS, "getRunStartedAtMs")).longValue() > 0L, 40);
                set.with("splittimers.SplitTimersConfig", "Enabled", false);
                stub.calls.clear();
                stub.bodies.clear();
                HxDungeonCases.shareRun(c, true);
                c.waitUntil("the run finished", mc -> !(Boolean) Mod.staticCall("runsummary.RunSummaryFeature", "isTrackingRun"), 400);
                c.ctx().waitTicks(100);
                String got = stub.calls + " " + stub.bodies;
                c.check(stub.count("POST /site/stats ") == 1, "one stats upload, not lost or doubled: " + got);
                c.check(stub.count("POST /site/leaderboards/mod-entry ") == 1, "one F7 board upload, not lost or doubled: " + got);
                JsonObject body = stub.bodies.stream().filter(b -> b.has("runs")).findFirst().orElseThrow();
                c.check(body.getAsJsonArray("runs").size() == 1, "the run itself was left out: " + body);
                long ms = body.getAsJsonArray("runs").get(0).getAsJsonObject().get("ms").getAsLong();
                c.check(ms >= 299_000L && ms <= 310_000L, "run time " + ms + " ms, expected about 300000: " + body);
                c.note("uploads " + got);
            } finally {
                run(c, () -> Mod.staticCall(SHARE, "boardsAnyHostForTest", false));
                run(c, () -> Mod.staticCall(SHARE, "setEnabled", true));
                run(c, () -> Mod.staticCall("runsummary.RunSummaryFeature", "resetRun"));
                run(c, () -> Mod.setField("runsummary.RunSummaryFeature", "finishDelayTicks", -1));
            }
        });
    }
}
