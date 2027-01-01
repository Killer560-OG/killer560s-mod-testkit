package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.Blaze;

import java.util.ArrayList;
import java.util.List;

/**
 * 1231-sim-blazeresent (mod blaze-massdeath-1231): after a teleport into a Blaze room Hypixel sends its blazes twice under
 * the same ids. A frame drawn between the second sending and the next read of the room must not take them off the kill
 * order: on the alpha server six live blazes went, and Auto Blaze shot the second one first.
 */
public class SimBlazeResent1231Tests implements FabricClientGameTest {
    private static final String NAME = "1231-sim-blazeresent";
    private static final String SOLVER = "com.killer560.hub.puzzlesolvers.BlazeSolverFeature";
    private static final String CONFIG = "com.killer560.hub.puzzlesolvers.BlazeSolverConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        Scenario.ensureRoomDatabase(ctx);
        if (!SimPuzzleSolveTests.seedRooms(ctx)) {
            throw new AssertionError("premise: no room captures on this machine");
        }
        boolean was = ctx.computeOnClient(mc -> {
            Object cfg = ModUnderTest.config(CONFIG);
            boolean on = (Boolean) ModUnderTest.call(cfg, "isEnabled", new Class<?>[0], new Object[0]);
            ModUnderTest.call(cfg, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{true});
            return on;
        });
        try {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "buildSingleRoom",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, "Higher Blaze"})));
            ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
            Scenario.awaitSimBuild(ctx, before);
            ctx.waitFor(mc -> order().size() == 10 && (Boolean) ModUnderTest.staticCall(SOLVER, "isListSettled"), 1800);
            ctx.runOnClient(SimBlazeResent1231Tests::resend);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.call(ModUnderTest.config(CONFIG), "setEnabled", new Class<?>[]{boolean.class},
                    new Object[]{was}));
        }
        SimMapPrecomputeTests.leaveSim(ctx);
        System.out.println("[" + NAME + "] PASS");
    }

    /** All in one client task, so no tick of the solver comes between the packets, the frame and the look at the order. */
    private static void resend(Minecraft mc) {
        List<Entity> stands = order();
        int first = stands.get(0).getId();
        for (Entity stand : stands.subList(0, 6)) {
            List<Entity> pair = new ArrayList<>(mc.level.getEntitiesOfClass(Blaze.class, stand.getBoundingBox().inflate(0.8, 3.5, 0.8)));
            check("premise: one blaze under each tag", pair.size(), 1);
            pair.add(stand);
            for (Entity e : pair) {
                var data = e.getEntityData().getNonDefaultValues();
                mc.player.connection.handleAddEntity(new ClientboundAddEntityPacket(e.getId(), e.getUUID(), e.getX(), e.getY(), e.getZ(),
                        e.getXRot(), e.getYRot(), e.getType(), 0, e.getDeltaMovement(), e.getYHeadRot()));
                if (data != null) {
                    mc.player.connection.handleSetEntityData(new ClientboundSetEntityDataPacket(e.getId(), data));
                }
                check("premise: the old one is gone from the world", e.isRemoved() && mc.level.getEntity(e.getId()) != null ? 1 : 0, 1);
            }
        }
        check("blazes the frame draws", (Integer) ModUnderTest.staticCall(SOLVER, "visibleCountForTest"), 10);
        ModUnderTest.staticCall(SOLVER, "scanNow", new Class<?>[]{Minecraft.class}, new Object[]{mc});
        List<Entity> now = order();
        check("blazes in the order", now.size(), 10);
        check("the first of the order", now.get(0).getId(), first);
        check("old copies in the order", (int) now.stream().filter(Entity::isRemoved).count(), 0);
        mc.level.removeEntity(first, Entity.RemovalReason.DISCARDED);
        check("blazes left once the first one is really gone", order().size(), 9);
    }

    @SuppressWarnings("unchecked")
    private static List<Entity> order() {
        return (List<Entity>) ModUnderTest.staticCall(SOLVER, "getOrderedBlazes");
    }

    private static void check(String what, int got, int want) {
        System.out.println("[" + NAME + "] " + what + ": " + got);
        if (got != want) {
            throw new AssertionError(what + ": " + got + ", not " + want);
        }
    }
}
