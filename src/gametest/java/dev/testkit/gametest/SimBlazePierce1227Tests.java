package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;

/**
 * Auto Blaze with a Piercing shortbow (mod blaze-pierce-1227), on the sim's Hypixel layout with a pinned order.
 * <ul>
 *   <li>93-solve-lowerblaze-pierce / 93-solve-higherblaze-pierce: a one-arrow shortbow with Piercing finishes the room with
 *       fewer arrows than blazes, at least one arrow killing two in order; a jar without the plan needs ten.</li>
 *   <li>93-solve-lowerblaze-pierceorder / 93-solve-higherblaze-pierceorder: other orders, and first every piercing line of
 *       the plan's table judged in the live room: none may hold with its two blazes due the other way round.</li>
 *   <li>93-solve-lowerblaze-pierceslow / 93-solve-higherblaze-pierceslow: the same at a shot every 10 ticks.</li>
 *   <li>93-solve-lowerblaze-pierceterm: the Terminator with Piercing at 10 ticks, its side arrows never at a blaze not due.</li>
 *   <li>93-solve-lowerblaze-nopierce / 93-solve-higherblaze-nopierce: the bow without Piercing shoots no blaze through
 *       another and still finishes sooner than from the listed spots alone (mod blaze-spots-1227).</li>
 *   <li>93-solve-lowerblaze-terror / 93-solve-higherblaze-terror: the same with four Terror pieces on, whose arrows fly 10
 *       degrees out and faster; the Piercing on the bow is not used.</li>
 * </ul>
 */
public final class SimBlazePierce1227Tests {

    private static final String PIERCE = "com.killer560.hub.autopuzzles.BlazePierce";
    private static final String TERMINATOR = "com.killer560.hub.roomsim.SimTerminator";

    private SimBlazePierce1227Tests() {
    }

    private static int[] probe() {
        try {
            Class.forName(PIERCE);
        } catch (ClassNotFoundException e) {
            return new int[3]; // a jar from before the plan
        }
        return (int[]) ModUnderTest.staticCall(PIERCE, "testProbe", new Class<?>[]{}, new Object[]{});
    }

    private static int arrows() {
        return (Integer) ModUnderTest.staticCall(TERMINATOR, "arrowsFired", new Class<?>[]{}, new Object[]{});
    }

    private static final class Extra extends SolveExtra {
        private final String bow;
        private final boolean piercing;
        private final boolean judgeOrder;
        private final boolean higher;
        private final boolean terror;
        /** The Attack Speed Auto Blaze reads (100 is what it takes when none is shown; 0 a shot every 10 ticks). */
        private final int speed;
        /** Ticks the room took on the build without the plan: it must be done sooner. */
        private final int before1227;
        private int[] before = new int[3];
        private int arrowsBefore;
        private String order = "";
        private String wrong;
        private String said = "";

        Extra(String bow, boolean piercing, boolean judgeOrder, boolean higher, boolean terror, int speed, int before1227) {
            this.bow = bow;
            this.piercing = piercing;
            this.judgeOrder = judgeOrder;
            this.higher = higher;
            this.terror = terror;
            this.speed = speed;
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
                            new Class<?>[]{String.class}, new Object[]{bow});
                    CompoundTag tag = stack.get(DataComponents.CUSTOM_DATA).copyTag();
                    CompoundTag enchants = new CompoundTag();
                    enchants.putInt("power", 7);
                    if (piercing) {
                        enchants.putInt("piercing", 1);
                    }
                    tag.put("enchantments", enchants);
                    stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                    server.getPlayerList().getPlayer(uuid).getInventory().setItem(1, stack);
                });
            });
            ctx.waitFor(mc -> {
                CustomData data = mc.player.getInventory().getItem(1).get(DataComponents.CUSTOM_DATA);
                return data != null && data.copyTag().contains("enchantments");
            }, 200);
            ctx.runOnClient(mc -> attackSpeed(mc.getConnection(), speed));
            if (terror) {
                ctx.runOnClient(mc -> armor("TERROR"));
                ctx.waitFor(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.i4sensors.TerrorAim", "pieces",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class}, new Object[]{mc.player}) >= 2, 100);
            }
            ctx.waitTicks(5);
            if (judgeOrder) {
                String[] r = ctx.computeOnClient(mc -> {
                    @SuppressWarnings("unchecked")
                    List<Entity> all = (List<Entity>) ModUnderTest.staticCall(
                            "com.killer560.hub.puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes", new Class<?>[]{}, new Object[]{});
                    int[] cr = (int[]) ModUnderTest.staticCall("com.killer560.hub.dungeon.DungeonModel",
                            "currentRoomClayAndRotation", new Class<?>[]{}, new Object[]{});
                    StringBuilder out = new StringBuilder();
                    String bad = null;
                    for (boolean side : new boolean[]{false, true}) {
                        int[] n = (int[]) ModUnderTest.staticCall(PIERCE, "judgeTableForTest",
                                new Class<?>[]{List.class, int[].class, boolean.class, boolean.class},
                                new Object[]{all, cr, higher, side});
                        out.append(String.format("%s: %d of %d lines hold in order, %d swapped, %d warps short; ",
                                side ? "Terminator" : "one arrow", n[0], n[2], n[1], n[3]));
                        if (n[0] < 5 || !side && n[0] * 2 < n[2] || n[1] != 0 || n[3] != 0) {
                            bad = "the piercing lines do not hold in this room: " + out;
                        }
                    }
                    return new String[]{out.toString(), bad};
                });
                order = r[0];
                wrong = r[1];
                System.out.println("[" + name + "] RESULT " + order);
            }
            before = ctx.computeOnClient(mc -> probe());
            arrowsBefore = arrows();
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            int[] now = ctx.computeOnClient(mc -> probe());
            int plans = now[0] - before[0], fired = now[1] - before[1], killed = now[2] - before[2];
            int arrows = arrows() - arrowsBefore;
            long shots = LogTap.since(mark).stream().filter(l -> l.contains("Blaze: shot at '")).count();
            said = String.format("%s%d shot(s), %d arrow(s), %d piercing plan(s), %d piercing shot(s), %d killed two, solved at tick %d",
                    order, shots, arrows, plans, fired, killed, solvedAt);
            if (wrong != null) {
                return wrong;
            }
            if (!piercing || terror) {
                return fired != 0 ? "played with piercing shots: " + said
                        : plans == 0 ? "nothing was planned: " + said
                        : solvedAt >= before1227 ? "no faster than the " + before1227 + " ticks from the listed spots: " + said : null;
            }
            if (shots >= 10) {
                return "a Piercing bow took one shot a blaze: " + said;
            }
            if (solvedAt >= before1227) {
                return "no faster than the " + before1227 + " ticks of one arrow a blaze: " + said;
            }
            return killed < 1 || killed != fired ? "a piercing shot did not kill two: " + said : null;
        }

        @Override
        String summary() {
            return said;
        }
    }

    private abstract static class Room extends SimPuzzleSolveTests.Base {
        private final Extra extra;
        private final long seed;

        Room(String slug, boolean higher, String bow, boolean piercing, boolean judgeOrder, boolean terror, long seed, int speed, int before1227) {
            super(new SimPuzzleSolveTests.Spec(slug, higher ? "Higher Blaze" : "Lower Blaze", "setAutoBlazeEnabled",
                    "isAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75,
                    SimPuzzleSolveTests.Approach.NONE, "BlazeSolverFeature.getOrderedBlazes"));
            this.extra = new Extra(bow, piercing, judgeOrder, higher, terror, speed, before1227);
            this.seed = seed;
        }

        @Override
        SolveExtra extra() {
            return extra;
        }

        @Override
        Long blazeSeed() {
            return seed;
        }
    }

    /** 93-solve-lowerblaze-pierce */
    public static final class LowerPierce extends Room {
        public LowerPierce() {
            super("lowerblaze-pierce", false, "MACHINE_GUN_BOW", true, false, false, 253L, 100, 81);
        }
    }

    /** 93-solve-higherblaze-pierce */
    public static final class HigherPierce extends Room {
        public HigherPierce() {
            super("higherblaze-pierce", true, "MACHINE_GUN_BOW", true, false, false, 156L, 100, 72);
        }
    }

    /** 93-solve-lowerblaze-pierceorder */
    public static final class LowerPierceOrder extends Room {
        public LowerPierceOrder() {
            super("lowerblaze-pierceorder", false, "MACHINE_GUN_BOW", true, true, false, 261L, 100, 70);
        }
    }

    /** 93-solve-higherblaze-pierceorder */
    public static final class HigherPierceOrder extends Room {
        public HigherPierceOrder() {
            super("higherblaze-pierceorder", true, "MACHINE_GUN_BOW", true, true, false, 235L, 100, 70);
        }
    }

    /** 93-solve-lowerblaze-pierceterm */
    public static final class LowerPierceTerm extends Room {
        public LowerPierceTerm() {
            super("lowerblaze-pierceterm", false, "TERMINATOR", true, false, false, 28L, 0, 102);
        }
    }

    /** 93-solve-lowerblaze-nopierce */
    public static final class LowerNoPierce extends Room {
        public LowerNoPierce() {
            super("lowerblaze-nopierce", false, "MACHINE_GUN_BOW", false, false, false, 1227L, 100, 72);
        }
    }

    /** 93-solve-higherblaze-nopierce */
    public static final class HigherNoPierce extends Room {
        public HigherNoPierce() {
            super("higherblaze-nopierce", true, "MACHINE_GUN_BOW", false, false, false, 1227L, 100, 75);
        }
    }

    /** 93-solve-lowerblaze-pierceslow */
    public static final class LowerPierceSlow extends Room {
        public LowerPierceSlow() {
            super("lowerblaze-pierceslow", false, "MACHINE_GUN_BOW", true, false, false, 94L, 0, 101);
        }
    }

    /** 93-solve-higherblaze-pierceslow */
    public static final class HigherPierceSlow extends Room {
        public HigherPierceSlow() {
            super("higherblaze-pierceslow", true, "MACHINE_GUN_BOW", true, false, false, 3L, 0, 103);
        }
    }

    /** 93-solve-lowerblaze-terror */
    public static final class LowerTerror extends Room {
        public LowerTerror() {
            super("lowerblaze-terror", false, "MACHINE_GUN_BOW", true, false, true, 1227L, 100, 9999);
        }
    }

    /** 93-solve-higherblaze-terror */
    public static final class HigherTerror extends Room {
        public HigherTerror() {
            super("higherblaze-terror", true, "MACHINE_GUN_BOW", true, false, true, 1227L, 100, 9999);
        }
    }
}
