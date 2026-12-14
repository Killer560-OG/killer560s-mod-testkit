package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

import java.util.List;
import java.util.UUID;

/**
 * map-mini-ignore-stairs: <b>1213-sim-map-stairs-mini</b> - the Dungeon Map Mini Boss marker in Stairs never follows the upper
 * miniboss (it stays on the table spot with only that one in view), follows the lower one, and stays when the upper one dies.
 */
public class SimMapStairsMini1213Tests extends SimStairsMini1202Tests {

    private static final String MARKER = "com.killer560.hub.livemap.MiniBossMapMarker";

    @Override
    String name() {
        return "1213-sim-map-stairs-mini";
    }

    /** Stairs' marker as "x,y" in map pixels, or "" when none would draw. */
    private static String marker(ClientGameTestContext ctx) {
        String all = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(MARKER, "testPixels",
                new Class<?>[]{float.class, float.class, float.class}, new Object[]{0f, 0f, 4f}));
        for (String m : all.split(";")) {
            if (m.startsWith("Stairs:")) {
                return m.substring(7);
            }
        }
        return "";
    }

    private static void place(ClientGameTestContext ctx, double[] at, String mini) {
        Object name = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimMiniboss$Name", mini);
        SimBloodRushTests.onServer(ctx, (level, sp) -> {
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMobs", "placeBoss",
                    new Class<?>[]{ServerLevel.class, BlockPos.class, name.getClass(), double.class, float.class},
                    new Object[]{level, BlockPos.containing(at[0] + 1, at[1], at[2]), name, 20.0, 0f});
            return true;
        });
        ctx.waitTicks(30);
    }

    @Override
    @SuppressWarnings("unchecked")
    void check(ClientGameTestContext ctx, double[] low, double[] high, List<String> problems, List<String> facts) {
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config("com.killer560.hub.bloodrush.BloodRushConfig");
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setMiniMap", true);
        });
        try {
            SimBloodRushTests.onServer(ctx, (level, sp) -> {
                sp.teleportTo(low[0] + 3, low[1], low[2]);
                return true;
            });
            ctx.waitTicks(40);
            String table = marker(ctx);
            place(ctx, high, "SHADOW_ASSASSIN");
            String upperOnly = marker(ctx);
            place(ctx, low, "LOST_ADVENTURER");
            String both = marker(ctx);
            // the upper one dies: found by height, its health set to 0 so the client sees it dying
            List<UUID[]> pairs = ctx.computeOnClient(mc -> (List<UUID[]>) ModUnderTest.staticCall(
                    "com.killer560.hub.roomsim.SimMobs", "starredPairs"));
            boolean killed = SimBloodRushTests.onServer(ctx, (level, sp) -> {
                for (UUID[] p : pairs) {
                    Entity e = level.getEntity(p[0]);
                    if (e instanceof ServerPlayer b && b.isAlive() && b.getY() > low[1] + 4) {
                        b.setHealth(0);
                        return true;
                    }
                }
                return false;
            });
            ctx.waitTicks(30);
            String after = marker(ctx);
            ctx.runOnClient(mc -> ModUnderTest.staticCall(MARKER, "testSighted",
                    new Class<?>[]{String.class, double.class, double.class},
                    new Object[]{"Stairs", Math.floor(low[0] + 1) + 0.5, Math.floor(low[2]) + 0.5}));
            String onLower = marker(ctx);
            facts.add("table " + table + ", upper only " + upperOnly + ", both " + both + ", upper killed " + killed + " then "
                    + after + ", lower mini at " + onLower);
            if (table.isEmpty()) {
                problems.add("no Stairs marker at all, so nothing was tested");
            }
            if (!upperOnly.equals(table)) {
                problems.add("the upper miniboss moved the marker: " + table + " -> " + upperOnly);
            }
            if (!both.equals(onLower)) {
                problems.add("the marker is not on the lower miniboss: " + both + " vs " + onLower);
            }
            if (!killed || !after.equals(onLower)) {
                problems.add("after the upper miniboss died (" + killed + ") the marker is <" + after + ">, not on the lower one");
            }
        } finally {
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config("com.killer560.hub.bloodrush.BloodRushConfig");
                ModUnderTest.set(cfg, "setMiniMap", false);
                ModUnderTest.set(cfg, "setEnabled", false);
            });
        }
    }
}
