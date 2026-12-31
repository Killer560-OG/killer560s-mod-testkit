package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 93-solve-blazelast-lower (mod blaze-lastspot-1230): the room plan ends at the chest click, so the last blaze is shot from
 * the spot that gets him to the chest first, not the one whose arrow lands first.
 */
public final class SimBlazeLast1230Tests {
    private SimBlazeLast1230Tests() {
    }

    private static final class Extra extends SolveExtra {
        /** The last shot's spot in the single-room build: the closer one to the chest. */
        private static final String SPOT = "-116, -11, -125";
        private String said = "";

        private static void attackSpeed(Object connection, int speed) {
            dev.testkit.gametest.mod.Mod.setField("util.AttackCooldown", "rememberedFor", connection);
            dev.testkit.gametest.mod.Mod.setField("util.AttackCooldown", "remembered", speed);
        }

        @Override
        void end(ClientGameTestContext ctx) {
            attackSpeed(null, -1);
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
            ctx.waitTicks(5);
        }

        private static int number(List<String> log, String pattern, boolean last) {
            Pattern p = Pattern.compile(pattern);
            int found = -1;
            for (String line : log) {
                Matcher m = p.matcher(line);
                if (m.find()) {
                    found = Integer.parseInt(m.group(1));
                    if (!last) {
                        break;
                    }
                }
            }
            return found;
        }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            List<String> log = LogTap.since(mark);
            int first = number(log, "Blaze: shot at .*visit tick (\\d+)", false);
            int release = number(log, "final volley released at tick (\\d+)", true);
            int click = number(log, "aura'd the secret .*\\(tick (\\d+)\\)", false);
                        long shots = log.stream().filter(l -> l.contains("Blaze: shot at '")).count();
            long warps = log.stream().filter(l -> l.contains("Blaze: warp sent onto")).count();
            String back = log.stream().filter(l -> l.contains("that was the volley at the last blaze"))
                    .map(l -> l.substring(l.indexOf("back spot "), l.indexOf(" (visit"))).reduce((a, b) -> b).orElse("-");
            said = "first shot " + first + ", release " + release + ", chest click " + click + " = " + (click - first)
                    + " ticks, " + back + ", " + warps + " plan warp(s), " + shots + " shot(s)";
            System.out.println("[blazelast] " + said);
            // With the price stopping at the kill, this order's last blaze is shot from a spot a chest warp further away.
            return shots != 10 ? "not ten shots: " + said : click < 0 ? "the chest was never clicked: " + said
                    : !back.equals("back spot " + SPOT) ? "the last blaze was not shot from " + SPOT + ": " + said
                    : click - release > 9 ? "the chest was clicked " + (click - release) + " ticks after the shot: " + said
                    : null;
        }

        @Override
        String summary() {
            return said;
        }
    }

    abstract static class Room extends SimPuzzleSolveTests.Base {
        private final Extra extra = new Extra();
        private final long seed;

        Room(String slug, boolean higher, long seed) {
            super(new SimPuzzleSolveTests.Spec(slug, higher ? "Higher Blaze" : "Lower Blaze", "setAutoBlazeEnabled",
                    "isAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75,
                    SimPuzzleSolveTests.Approach.NONE, "BlazeSolverFeature.getOrderedBlazes"));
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

    /** 93-solve-blazelast-lower */
    public static final class Lower extends Room {
        public Lower() {
            super("blazelast-lower", false, 23L);
        }
    }
}
