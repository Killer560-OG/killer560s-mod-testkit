package dev.testkit.gametest.logic;

import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * 1216-logic-ar-breaker-runorder (mod ap3cfix-1216, audit-ap3c-breakerorder). Which Dungeon Breaker picks a path pair may
 * fly through follows the order the route RUNS in, not node numbers: a breaker added last but placed before the pair on the
 * path counts as broken, one numbered first but placed after the pair does not. Origin used the node number for both.
 */
final class ArBreakerOrder1216Cases {

    private static final String NODE = "autoroutes.RouteNode";

    private ArBreakerOrder1216Cases() {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object node(String type, double x, int pathIndex) {
        Object t = Enum.valueOf((Class) Mod.cls(NODE + "$Type"), type);
        return R.construct(NODE, t, x, 64.0, 0.0, 0f, 0f, pathIndex);
    }

    @SuppressWarnings("unchecked")
    static void runOrder(LogicCase c) {
        if (!Mod.isCheat()) {
            c.skip("breaker run order", "Auto Routes is cheat-only");
            return;
        }
        Object route = R.construct("autoroutes.Route", "testkit");
        List<Object> nodes = (List<Object>) Mod.call(route, "nodes");
        Object late = node("DUNGEON_BREAKER", 40, 30); // numbered first, fires after the pair
        ((List<BlockPos>) R.get(late, "breakerBlocks")).add(new BlockPos(40, 64, 1));
        Object from = node("PATH", 0, 10);
        Object to = node("PATH", 20, 20);
        Object early = node("DUNGEON_BREAKER", 5, 5); // added last, fires before the pair
        BlockPos pick = new BlockPos(5, 64, 1);
        ((List<BlockPos>) R.get(early, "breakerBlocks")).add(pick);
        nodes.add(late);
        nodes.add(from);
        nodes.add(to);
        nodes.add(early);
        int stamp = (Integer) Mod.staticCall("autoroutes.RoutePathPlanner", "breakerStamp", route, from);
        c.note("stamp " + stamp + ", early pick " + pick.hashCode() + ", late pick " + new BlockPos(40, 64, 1).hashCode());
        c.check("the pair assumes only the breaker that runs before it", stamp == pick.hashCode(),
                "stamp " + stamp + " (early pick alone " + pick.hashCode() + ")");
    }
}
