package dev.testkit.gametest.hx;

import dev.testkit.gametest.mod.Mod;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * <b>1230-hx-planfirst-yield</b> (mod pathsearch2-1230): the search ahead over a puzzle's spots ({@code planAheadFirst}),
 * with a plan somebody waits on queued behind it: that plan runs first, and the search still picks the first spot a warp
 * lands on. Origin: the waiting plan sits through every spot's search (1.5 s on his Mac).
 */
final class HxPlanFirst1230Cases {
    private static final String EXEC = HxAcSpawnTrip1202Cases.EXEC;

    private HxPlanFirst1230Cases() {
    }

    static void register(Session s) {
        s.test("1230-hx-planfirst-yield", HxPlanFirst1230Cases::run);
    }

    private static void run(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: the Interactive Map's warps are cheat-only");
            return;
        }
        // Auto Clear on (never started): the floor graph warms only for a feature that warps.
        try (HxKit.Settings set = new HxKit.Settings(c).with(HxAcSpawnTrip1202Cases.CFG, "Enabled", true)) {
            HxAcSpawnTrip1202Cases.stage(c, false);
            c.waitUntil("the planner's graph of these rooms", mc -> (Boolean) Mod.staticCall(
                    "livemap.autoclear.EtherwarpPathfinder", "graphWarm"), 2400);
            BlockPos there = HxAcSpawnTrip1202Cases.center(1).below();
            BlockPos nowhere = there.above(40);
            List<String> order = new CopyOnWriteArrayList<>();
            c.onClient(mc -> {
                // Holds the planner until all three are queued.
                Mod.staticCall(EXEC, "onPlannerSlice", (Runnable) () -> {
                    try {
                        Thread.sleep(300);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
                Mod.staticCall(EXEC, "planAheadFirst", List.of(nowhere, there),
                        (Consumer<BlockPos>) goal -> order.add("chose " + goal.toShortString()));
                Mod.staticCall(EXEC, "onPlanner",
                        (Runnable) () -> Minecraft.getInstance().execute(() -> order.add("waited")));
                return null;
            });
            c.waitUntil("both answered", mc -> order.size() == 2, 600);
            c.check(order.get(0).equals("waited"), "the plan waited on sat behind the search ahead: " + order);
            c.check(order.contains("chose " + there.toShortString()), "not the spot a warp lands on: " + order);
            c.onClient(mc -> {
                Mod.staticCall(EXEC, "cancel");
                return null;
            });
        }
    }
}
