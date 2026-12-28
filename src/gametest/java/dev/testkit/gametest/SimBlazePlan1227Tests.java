package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;


/**
 * Auto Blaze's room plan (mod blaze-spots-1227), on the sim's Hypixel layout with a pinned order.
 * <ul>
 *   <li>93-solve-lowerblaze-spots / 93-solve-higherblaze-spots: a one-arrow shortbow plans the room and finishes sooner
 *       than from the listed spots alone.</li>
 *   <li>93-solve-lowerblaze-terror / 93-solve-higherblaze-terror: the same with four Terror pieces on, whose arrows fly 10
 *       degrees out and faster.</li>
 * </ul>
 */
public final class SimBlazePlan1227Tests {

    private static final String PLAN = "com.killer560.hub.autopuzzles.BlazePlan";
    private static final String TERMINATOR = "com.killer560.hub.roomsim.SimTerminator";

    private SimBlazePlan1227Tests() {
    }

    private static int plans() {
        try {
            Class.forName(PLAN);
        } catch (ClassNotFoundException e) {
            return 0; // a jar from before the plan
        }
        return (Integer) ModUnderTest.staticCall(PLAN, "testProbe", new Class<?>[]{}, new Object[]{});
    }

    private static int arrows() {
        return (Integer) ModUnderTest.staticCall(TERMINATOR, "arrowsFired", new Class<?>[]{}, new Object[]{});
    }

    private static final class Extra extends SolveExtra {
        private final boolean terror;
        /** Ticks the room took on the build without the plan: it must be done sooner. */
        private final int before1227;
        private int before;
        private int arrowsBefore;
        private String said = "";

        Extra(boolean terror, int before1227) {
            this.terror = terror;
            this.before1227 = before1227;
        }

        private static void attackSpeed(Object connection, int speed) {
            dev.testkit.gametest.mod.Mod.setField("util.AttackCooldown", "rememberedFor", connection);
            dev.testkit.gametest.mod.Mod.setField("util.AttackCooldown", "remembered", speed);
        }

        private static void armor(String set) {
            Object v = ModUnderTest.enumValue("com.killer560.hub.roomsim.SimArmor", set);
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimLoadout", "setArmor", new Class<?>[]{v.getClass()}, new Object[]{v});
        }

        @Override
        void end(ClientGameTestContext ctx) {
            attackSpeed(null, -1);
            if (terror) {
                ctx.runOnClient(mc -> armor("NONE"));
            }
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    ItemStack stack = (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{"MACHINE_GUN_BOW"});
                    CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
                    CompoundTag enchants = new CompoundTag();
                    enchants.putInt("power", 7);
                    tag.put("enchantments", enchants);
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    server.getPlayerList().getPlayer(uuid).getInventory().setItem(1, stack);
                });
            });
            ctx.waitFor(mc -> {
                CustomData data = mc.player.getInventory().getItem(1).get(DataComponents.CUSTOM_DATA);
                return data != null && data.copyTag().contains("enchantments");
            }, 200);
            ctx.runOnClient(mc -> attackSpeed(mc.getConnection(), 100));
            if (terror) {
                ctx.runOnClient(mc -> armor("TERROR"));
                ctx.waitFor(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.i4sensors.TerrorAim", "pieces",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class}, new Object[]{mc.player}) >= 2, 100);
            }
            ctx.waitTicks(5);
            before = ctx.computeOnClient(mc -> plans());
            arrowsBefore = arrows();
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int plans = ctx.computeOnClient(mc -> plans()) - before;
            long shots = LogTap.since(mark).stream().filter(l -> l.contains("Blaze: shot at '")).count();
            said = String.format("%d shot(s), %d arrow(s), %d plan(s), solved at tick %d",
                    shots, arrows() - arrowsBefore, plans, solvedAt);
            // With Terror a listed spot may shoot the whole room, and then no plan can beat it: one warp there, no other.
            long warps = LogTap.since(mark).stream().filter(l -> l.contains("Blaze: warp sent onto")).count();
            boolean oneSpot = terror && warps <= 1 && shots == 10;
            return plans == 0 && !oneSpot ? "nothing was planned, " + warps + " warp(s): " + said
                    : solvedAt >= before1227 ? "no faster than the " + before1227 + " ticks from the listed spots: " + said : null;
        }

        @Override
        String summary() {
            return said;
        }
    }

    private abstract static class Room extends SimPuzzleSolveTests.Base {
        private final Extra extra;

        Room(String slug, boolean higher, boolean terror, int before1227) {
            super(new SimPuzzleSolveTests.Spec(slug, higher ? "Higher Blaze" : "Lower Blaze", "setAutoBlazeEnabled",
                    "isAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75,
                    SimPuzzleSolveTests.Approach.NONE, "BlazeSolverFeature.getOrderedBlazes"));
            this.extra = new Extra(terror, before1227);
        }

        @Override
        SolveExtra extra() {
            return extra;
        }

        @Override
        Long blazeSeed() {
            return 1227L;
        }
    }

    /** 93-solve-lowerblaze-spots */
    public static final class LowerSpots extends Room {
        public LowerSpots() {
            super("lowerblaze-spots", false, false, 72);
        }
    }

    /** 93-solve-higherblaze-spots */
    public static final class HigherSpots extends Room {
        public HigherSpots() {
            super("higherblaze-spots", true, false, 75);
        }
    }

    /** 93-solve-lowerblaze-terror */
    public static final class LowerTerror extends Room {
        public LowerTerror() {
            super("lowerblaze-terror", false, true, 9999);
        }
    }

    /** 93-solve-higherblaze-terror */
    public static final class HigherTerror extends Room {
        public HigherTerror() {
            super("higherblaze-terror", true, true, 9999);
        }
    }
}
