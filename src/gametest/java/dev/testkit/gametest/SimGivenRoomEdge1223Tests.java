package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>1223-sim-givenroom-edge</b>: the map's room lookup clamps to the grid's edge, so a player in the boss room (positive x
 * and z) reads the floor's last corner room. With clear-on-entry off a Fairy room there was counted although nobody had been
 * in it. The drawn floor has the Fairy in that corner: a stay at Maxor's start may add nothing, with clear-on-entry off and
 * on, and two ticks in the Fairy room itself must still add one.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimGivenRoomEdge1223Tests extends SimFairyPass1202Tests {

    private static final int ROOM_GRID = 6;
    private static final Vec3 BOSS = new Vec3(73.5, 221, 14.5);

    @Override
    String caseName() {
        return "1223-sim-givenroom-edge";
    }

    @Override
    void body(ClientGameTestContext ctx, List<String> refused) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Map<Integer, String> drawn = new LinkedHashMap<>();
            drawn.put(ROOM_GRID * 5 + 3, "Entrance");
            drawn.put(ROOM_GRID * 5 + 4, "Andesite");
            drawn.put(ROOM_GRID * 5 + 5, "Fairy");
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimFloorGen", "buildExplicit",
                    new Class<?>[]{Minecraft.class, Map.class}, new Object[]{mc, drawn});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitTicks(80);
        startRun(ctx);
        BlockPos fairy = floorIn(ctx, "Fairy");
        if (fairy == null || fairy.getX() < -41 || fairy.getZ() < -41) {
            refused.add("the Fairy room is not in the grid's last corner: " + fairy);
            return;
        }
        Vec3 home = ctx.computeOnClient(mc -> mc.player.position());
        int start = rooms(ctx);
        tp(ctx, BOSS);
        ctx.waitFor(mc -> at(mc, BOSS), 200);
        ctx.waitTicks(5);
        int off = rooms(ctx);
        setClearOnEntry(ctx, true);
        ctx.waitTicks(5);
        int on = rooms(ctx);
        setClearOnEntry(ctx, false);
        boolean stayed = ctx.computeOnClient(mc -> at(mc, BOSS));
        tp(ctx, home);
        ctx.waitFor(mc -> at(mc, home), 200);
        ctx.waitTicks(20);
        System.out.println("[" + caseName() + "] completed rooms " + start + ", in the boss room " + off
                + " (clear-on-entry off) and " + on + " (on)");
        if (!stayed) {
            refused.add("he did not stay in the boss room, so nothing was tested");
        }
        if (off != start || on != start) {
            refused.add("a room nobody entered was counted from the boss room (completed rooms " + start + " -> " + off
                    + " with clear-on-entry off, " + on + " with it on)");
            return;
        }
        passThrough(ctx, refused, "Fairy", fairy);
    }
}
