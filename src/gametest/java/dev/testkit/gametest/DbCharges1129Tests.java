package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.List;

/**
 * 1129-dbcharges-tracked (killer560, 2026-11-29: the lore does not change while digs go out, so the guard read a stale
 * count). The breaker's lore says "Charges: 2/20" and never changes (one ItemLore object, so no resync), the test clock
 * is fixed so regen is exact. Real attack-key clicks:
 * <ol>
 *   <li>before the run has started a dig spends nothing;</li>
 *   <li>count 2: a click on a lever is canceled by the guard (nothing sent);</li>
 *   <li>two digs on snow bring the tracked count to 0 while the lore still says 2;</li>
 *   <li>at 0 the guard stands down: the same lever click now goes out;</li>
 *   <li>1000 ms of regen later (+2, two a second): the lever click is canceled again.</li>
 * </ol>
 * The mod's own reading of the item is asserted at each step, so a guard that merely never ran cannot pass.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class DbCharges1129Tests implements FabricClientGameTest {

    private static final String MOD_ID = "killer560smod";
    private static final String BREAKER_CONFIG = "com.killer560.hub.dungeonbreaker.DungeonBreakerConfig";
    private static final String CHARGES = "com.killer560.hub.dungeonbreaker.BreakerCharges";
    private static final String WITHER_DOORS = "com.killer560.hub.witherdoors.WitherDoorsFeature";
    private static final int SURFACE_Y = 151;
    private static final int CX = 90;
    private static final int CZ = 60;
    /** The one lore object every stamp uses: the same object means the server "has not changed" it. */
    private static final ItemLore LORE = new ItemLore(List.of(Component.literal("Charges: 2/20")));

    @Override
    public void runTest(ClientGameTestContext ctx) {
        String name = "1129-dbcharges-tracked";
        if (Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require(MOD_ID);
        BlockPos s1 = new BlockPos(CX, SURFACE_Y, CZ + 2);
        BlockPos s2 = new BlockPos(CX + 1, SURFACE_Y, CZ + 2);
        BlockPos s3 = new BlockPos(CX + 2, SURFACE_Y, CZ + 2);
        BlockPos lever1 = new BlockPos(CX - 1, SURFACE_Y, CZ + 2);
        BlockPos lever2 = new BlockPos(CX - 2, SURFACE_Y, CZ + 2);
        Scenario.run(ctx, name,
                (server, scenario) -> {
                    TestMap b = TestMap.on(server).platform(CX, SURFACE_Y - 1, CZ, 6).catchFloor(120).survival()
                            .clearInventory().give("diamond_shovel", 1)
                            .command("enchant @p minecraft:efficiency 5")
                            .command("effect give @p minecraft:haste 99999 4 true")
                            .command("effect clear @p minecraft:speed");
                    for (BlockPos p : List.of(s1, s2, s3)) {
                        b.fill(p.getX(), p.getY(), p.getZ(), p.getX(), p.getY(), p.getZ(), "snow_block");
                    }
                    b.command("setblock " + lever1.getX() + " " + lever1.getY() + " " + lever1.getZ()
                            + " minecraft:lever[face=floor,facing=north,powered=false]");
                    b.command("setblock " + lever2.getX() + " " + lever2.getY() + " " + lever2.getZ() + " minecraft:chest");
                    b.spawn(CX + 0.5, CZ + 0.5, -90f).build();
                },
                (server, scenario) -> {
                    scenario.assertDetectorWorks();
                    try {
                        if (!cheat(ctx)) {
                            scenario.log("legit jar: the breaker guard is cheat-only, nothing to track");
                            return;
                        }
                        ctx.runOnClient(mc -> {
                            ModUnderTest.set(ModUnderTest.config(BREAKER_CONFIG), "setNoBreakSecrets", true);
                            ModUnderTest.staticCall(CHARGES, "reset");
                            ModUnderTest.staticCall(CHARGES, "setTestClock", new Class<?>[]{long.class}, new Object[]{1000L});
                        });
                        stamp(ctx);
                        expect(ctx, scenario, "lore resync", 2);
                        if (runStarted(ctx)) {
                            throw new AssertionError("the run already reads as started - the pre-run step proves nothing");
                        }
                        // 1. before the run starts a dig spends nothing
                        List<BlockPos> dug = click(ctx, s1);
                        need(dug.contains(s1), "the dig on " + s1 + " before the run went out: " + dug);
                        expect(ctx, scenario, "after a dig before the run started", 2);
                        setRunStarted(ctx, true);
                        // 2. count 2: the guard cancels a lever click
                        dug = click(ctx, lever1);
                        need(!dug.contains(lever1), "guard let a lever dig out at tracked 2: " + dug);
                        expect(ctx, scenario, "after a canceled click", 2);
                        // 3. two digs spend two, the lore still says 2
                        need(click(ctx, s2).contains(s2), "dig on " + s2 + " never went out");
                        expect(ctx, scenario, "after one dig", 1);
                        need(click(ctx, s3).contains(s3), "dig on " + s3 + " never went out");
                        expect(ctx, scenario, "after two digs", 0);
                        int lore = ctx.computeOnClient(mc -> Integer.parseInt(LORE.lines().get(0).getString().replaceAll("\\D+(\\d+)/.*", "$1")));
                        need(lore == 2, "the lore line changed under the test");
                        // 4. at 0 the guard stands down
                        dug = click(ctx, lever1);
                        need(dug.contains(lever1), "guard still canceled a click at tracked 0 (lore says 2): " + dug);
                        // 5. 1000 ms later +2: canceled again
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(CHARGES, "setTestClock", new Class<?>[]{long.class},
                                new Object[]{2000L}));
                        expect(ctx, scenario, "after 1000 ms of regen", 2);
                        dug = click(ctx, lever2);
                        need(!dug.contains(lever2), "guard let a dig out after regen gave charges: " + dug);
                    } finally {
                        PacketWatch.stop();
                        try {
                            ctx.runOnClient(mc -> {
                                ModUnderTest.turnOff(BREAKER_CONFIG, "setNoBreakSecrets");
                                ModUnderTest.staticCall(CHARGES, "setTestClock", new Class<?>[]{long.class}, new Object[]{-1L});
                                ModUnderTest.staticCall(CHARGES, "reset");
                            });
                            setRunStarted(ctx, false);
                        } catch (Throwable ignored) {
                            // cleanup must not become the failure
                        }
                    }
                });
    }

    private static void need(boolean ok, String msg) {
        if (!ok) {
            throw new AssertionError(msg);
        }
    }

    private static void expect(ClientGameTestContext ctx, Scenario scenario, String when, int want) {
        stamp(ctx); // the server's inventory sync wipes the client-side stamp within a tick or two
        int got = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(CHARGES, "charges",
                new Class<?>[]{ItemStack.class}, new Object[]{mc.player.getMainHandItem()}));
        scenario.log("tracked charges " + when + ": " + got);
        need(got == want, "tracked charges " + when + " were " + got + ", expected " + want);
    }

    private static boolean runStarted(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(WITHER_DOORS, "runStarted"));
    }

    private static void setRunStarted(ClientGameTestContext ctx, boolean v) {
        ctx.runOnClient(mc -> {
            try {
                var f = Class.forName(WITHER_DOORS).getDeclaredField("mortLevel");
                f.setAccessible(true);
                f.set(null, v ? mc.level : null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("cannot set the run-started flag: " + e, e);
            }
        });
        need(runStarted(ctx) == v, "run-started flag did not take");
    }

    private static boolean cheat(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return Class.forName("com.killer560.hub.BuildVariant").getField("CHEAT_FEATURES_ENABLED").getBoolean(null);
            } catch (ReflectiveOperationException e) {
                return false;
            }
        });
    }

    private static void stamp(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            ItemStack stack = mc.player.getInventory().getItem(0);
            if (stack.isEmpty()) {
                return;
            }
            CompoundTag tag = new CompoundTag();
            tag.putString("id", "DUNGEONBREAKER");
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            stack.set(DataComponents.LORE, LORE);
        });
    }

    /** A real attack-key click on the block (look first, restamp the same lore, aim checked); returns the digs sent. */
    private static List<BlockPos> click(ClientGameTestContext ctx, BlockPos pos) {
        ctx.runOnClient(mc -> mc.player.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES,
                new net.minecraft.world.phys.Vec3(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)));
        ctx.waitTicks(3);
        stamp(ctx);
        String aimed = ctx.computeOnClient(mc -> mc.hitResult instanceof BlockHitResult b
                && b.getType() == HitResult.Type.BLOCK ? b.getBlockPos().toShortString() : String.valueOf(mc.hitResult));
        need(aimed.equals(pos.toShortString()), "the crosshair is on " + aimed + ", not " + pos.toShortString());
        PacketWatch.start();
        ctx.getInput().pressKey(o -> o.keyAttack);
        ctx.waitTicks(10);
        PacketWatch.stop();
        return PacketWatch.digPositions();
    }
}
