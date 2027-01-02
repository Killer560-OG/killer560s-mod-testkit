package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

/** The sim settings and the mimic-free floor that Auto Routes timing cases share. */
final class SimRouteSetup {

    private SimRouteSetup() {
    }

    /** A trapped mimic chest would hold the route for a kill that is luck of the floor, not of the leg. */
    static void noMimic(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                var at = (net.minecraft.core.BlockPos) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMimic", "chosen");
                if (at != null && level.getBlockState(at).is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST)) {
                    var facing = level.getBlockState(at).getValue(net.minecraft.world.level.block.ChestBlock.FACING);
                    level.setBlockAndUpdate(at, net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState()
                            .setValue(net.minecraft.world.level.block.ChestBlock.FACING, facing));
                }
                ModUnderTest.staticCall("com.killer560.hub.roomsim.SimMimic", "reset");
                try {
                    var f = Class.forName("com.killer560.hub.roomsim.SimSecretItems").getDeclaredField("PENDING_CHESTS");
                    f.setAccessible(true);
                    @SuppressWarnings("unchecked")
                    var pending = (java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>) f.get(null);
                    // Also the chests that were trapped when the room was recorded: every one of them is a plain secret here.
                    pending.replaceAll((p, b) -> !b.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST) ? b
                            : net.minecraft.world.level.block.Blocks.CHEST.defaultBlockState().setValue(
                                    net.minecraft.world.level.block.ChestBlock.FACING,
                                    b.getValue(net.minecraft.world.level.block.ChestBlock.FACING)));
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        });
        ctx.waitTicks(5);
    }

    /**
     * Puts the room's chests and items in place at once, as he finds them on Hypixel: in 1927 logged awaits a chest counted 1 tick
     * after the landing and in 630 an item 0 to 1, where the simulator lets a chest appear after 5 ticks and an item be taken after 16.
     */
    @SuppressWarnings("unchecked")
    static void secretsThere(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                try {
                    Class<?> c = Class.forName("com.killer560.hub.roomsim.SimSecretItems");
                    var chests = (java.util.Map<net.minecraft.core.BlockPos, net.minecraft.world.level.block.state.BlockState>) field(c, "PENDING_CHESTS");
                    chests.forEach(level::setBlockAndUpdate);
                    chests.clear();
                    var items = (java.util.Map<net.minecraft.core.BlockPos, Integer>) field(c, "PENDING");
                    var spawn = c.getDeclaredMethod("spawn", net.minecraft.server.level.ServerLevel.class, net.minecraft.core.BlockPos.class);
                    spawn.setAccessible(true);
                    for (var at : java.util.List.copyOf(items.keySet())) {
                        items.remove(at);
                        spawn.invoke(null, level, at);
                    }
                    for (var e : level.getAllEntities()) {
                        if (e instanceof net.minecraft.world.entity.item.ItemEntity i) i.setPickUpDelay(0);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
            });
        });
    }

    /** A bat appears in the first tick he is near it, for the same reason. Every tick of the run. */
    @SuppressWarnings("unchecked")
    static void batsThere(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            try {
                Class<?> c = Class.forName("com.killer560.hub.roomsim.SimSecretItems");
                var near = (java.util.Map<net.minecraft.core.BlockPos, Integer>) field(c, "BAT_IN_RANGE");
                for (var at : (java.util.Set<net.minecraft.core.BlockPos>) field(c, "PENDING_BATS")) near.put(at, 4);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }));
    }

    private static Object field(Class<?> c, String name) throws ReflectiveOperationException {
        var f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(null);
    }

    private static final String[] CHANGED = {"com.killer560.hub.autoroutes.AutoRoutesConfig", "com.killer560.hub.cheatutils.CheatUtilsConfig",
            "com.killer560.hub.zpew.ZeroPingEtherwarpConfig", "com.killer560.hub.autoclosechest.AutoCloseChestConfig"};
    /** Each changed config's fields as they were before {@link #settings}. */
    private static final java.util.Map<java.lang.reflect.Field, Object> BEFORE = new java.util.LinkedHashMap<>();

    private static java.util.List<java.lang.reflect.Field> fields(Object config) {
        return java.util.Arrays.stream(config.getClass().getDeclaredFields())
                .filter(f -> !java.lang.reflect.Modifier.isStatic(f.getModifiers()) && !java.lang.reflect.Modifier.isFinal(f.getModifiers()))
                .peek(f -> f.setAccessible(true)).toList();
    }

    /** Puts back what {@link #settings} changed: a later case in this client would dig in bursts and close its chests. */
    static void restore(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                for (String name : BEFORE.isEmpty() ? new String[0] : CHANGED) {
                    Object config = ModUnderTest.config(name);
                    for (var f : fields(config)) {
                        if (BEFORE.containsKey(f)) f.set(config, BEFORE.get(f));
                    }
                    config.getClass().getMethod("save").invoke(config);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
            BEFORE.clear();
        });
    }

    /** His 26.3 settings that the route depends on, until {@link #restore}. */
    static void settings(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            try {
                for (String name : BEFORE.isEmpty() ? CHANGED : new String[0]) {
                    Object config = ModUnderTest.config(name);
                    for (var f : fields(config)) BEFORE.put(f, f.get(config));
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        String ar = "com.killer560.hub.autoroutes.AutoRoutesConfig";
        SimAutoRoutesTests.setArEnum(ctx, "setCryptWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBatWeapon", "CryptWeapon", "HYPERION");
        SimAutoRoutesTests.setArEnum(ctx, "setBreakStyle", "BreakStyle", "BURST");
        ctx.runOnClient(mc -> {
            Object c = ModUnderTest.config(ar);
            ModUnderTest.set(c, "setEnabled", true);
            ModUnderTest.set(c, "setStartFromStartNodeOnly", false);
            ModUnderTest.set(c, "setBreakOneTick", true);
            Object cheat = ModUnderTest.config("com.killer560.hub.cheatutils.CheatUtilsConfig");
            for (String s : new String[]{"setSecretAuraEnabled", "setAuraChests", "setAuraLevers", "setAuraEssence",
                    "setAuraRedstoneKey", "setAuraPauseWhileSneaking", "setAuraNoRotate"}) {
                ModUnderTest.set(cheat, s, true);
            }
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.zpew.ZeroPingEtherwarpConfig"), "setChain", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig"), "setAuto", true);
        });
    }
}
