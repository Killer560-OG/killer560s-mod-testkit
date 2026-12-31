package dev.testkit.gametest;

import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A sim door that has opened stays open (mapmiss-1230). The sim kept a fallen door registered: a click reaching it late
 * (Auto Clear at the Fairy door, falling by itself) put its barriers back and spent a key, and a map trip planned through
 * the opening was refused.
 * <ul>
 *   <li>1230-sim-door-reopen: a right click on a fallen door's block leaves it air and the team's key unspent;</li>
 *   <li>1230-sim-door-falling: Auto Clear at a door that is falling sends no click and waits for it to go.</li>
 * </ul>
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimDoorReopen1230Tests implements FabricClientGameTest {
    private static final String NAME = "1230-sim-door-sim";
    private static final String R_REOPEN = "1230-sim-door-reopen";
    private static final String R_FALLING = "1230-sim-door-falling";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SIM_DOORS = "com.killer560.hub.roomsim.SimDoors";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    private static final String SIM_KEYS = "com.killer560.hub.roomsim.SimKeys";

    private final List<String> all = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()
                || (Scenario.skip(NAME) & Scenario.skip(R_REOPEN) & Scenario.skip(R_FALLING))) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        try {
            body(ctx);
        } catch (Throwable t) {
            all.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> {
                try {
                    Object c = ModUnderTest.config(AUTO_CONFIG);
                    ModUnderTest.set(c, "setEnabled", false);
                    ModUnderTest.set(c, "setDoorOnly", false);
                } catch (Throwable ignored) {
                    // cleanup never replaces a verdict
                }
            });
            SimKeyDoorTests.leave(ctx);
        }
        if (!all.isEmpty()) {
            throw new AssertionError(String.join(" | ", all));
        }
        System.out.println("[" + NAME + "] PASS - fallen door cases passed");
    }

    private int renderBefore;

    private void body(ClientGameTestContext ctx) {
        // acdoorflake-1121: the Blood door can be 160+ blocks from the first door, and the view distance here is 5 chunks, so its
        // approach was an unloaded chunk (air): "no block to stand on at the wither door" on every floor that put it that far.
        // The sibling Auto Clear sim cases raise it to 16. -PdoorPin=SEED:RD pins the floor and the distance (RD 0 leaves it: the old behavior).
        String[] pin = System.getProperty("testkit.doorPin", "").split(":");
        int rd = pin.length > 1 ? Integer.parseInt(pin[1]) : 16;
        if (rd > 0) {
            ctx.runOnClient(mc -> mc.options.renderDistance().set(rd));
        }
        long seed = pin[0].isBlank() ? System.nanoTime() : Long.parseLong(pin[0]);
        ctx.runOnClient(mc -> {
            try {
                var f = Class.forName(FLOOR_GEN).getDeclaredField("RNG");
                f.setAccessible(true);
                ((java.util.Random) f.get(null)).setSeed(seed);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        System.out.println("[" + NAME + "] floor seed " + seed + ", render distance " + rd);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 2400);
        ctx.waitTicks(40);
        SimKeyDoorTests.Plan p = ctx.computeOnClient(SimKeyDoorTests::plan);
        System.out.println("[" + NAME + "] plan: " + p);
        if (p.problem != null) {
            row(R_REOPEN, false, "premise: " + p.problem);
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "resetSimVisits"));
        double[] at = ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.openDoor));
        SimKeyDoorTests.place(ctx, at);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, p.openDoor});
            ModUnderTest.staticCall(SIM_DOORS, "makeWitherDoor", new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, p.decoyDoor});
        });
        BlockPos dBlock = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.openDoor));
        BlockPos xBlock = ctx.computeOnClient(mc -> SimKeyDoorTests.doorBlock(p.decoyDoor));
        ctx.waitFor(mc -> !mc.level.getBlockState(dBlock).isAir() && !mc.level.getBlockState(xBlock).isAir(), 400);
        ctx.waitTicks(40);
        // Back on the ground (the place helper flew him) so the trips are Auto Clear's own.
        ctx.runOnClient(mc -> {
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setDoorOnly", true);
        });

        // ---- a fallen door is clicked again ----
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_DOORS, "openForTest", new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, xBlock}));
        SimKeyDoorTests.place(ctx, ctx.computeOnClient(mc -> SimKeyDoorTests.standPoint(p, p.decoyDoor)));
        ctx.waitFor(mc -> mc.level.getBlockState(xBlock).isAir(), 200);
        ctx.waitTicks(20);
        keys(ctx, 1);
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(8);
            mc.player.getInventory().setItem(8, ItemStack.EMPTY);
        });
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> mc.gameMode.useItemOn(mc.player, net.minecraft.world.InteractionHand.MAIN_HAND,
                new BlockHitResult(Vec3.atCenterOf(xBlock), Direction.WEST, xBlock, false)));
        boolean stayed = true;
        for (int t = 0; t < 20; t++) {
            ctx.waitTicks(1);
            stayed &= ctx.computeOnClient(mc -> mc.level.getBlockState(xBlock).isAir());
        }
        int left = keys(ctx);
        row(R_REOPEN, stayed && left == 1, "the fallen door stayed air " + stayed + ", team keys after the click " + left);

        // ---- Auto Clear beside a falling door ----
        SimKeyDoorTests.place(ctx, at);
        ctx.waitTicks(40);
        keys(ctx, 1);
        ctx.runOnClient(mc -> {
            mc.player.getAbilities().flying = false;
            mc.player.onUpdateAbilities();
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setDoorOnly", true);
        });
        ctx.waitTicks(10);
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_DOORS, "openForTest", new Class<?>[]{Minecraft.class, BlockPos.class}, new Object[]{mc, dBlock});
            ModUnderTest.staticCall(AUTO, "start");
        });
        boolean waited = false;
        for (int t = 0; t < 60; t++) {
            ctx.waitTicks(1);
            waited |= ctx.computeOnClient(mc -> "opening the wither door".equals(action()));
        }
        boolean open = ctx.computeOnClient(mc -> mc.level.getBlockState(dBlock).isAir());
        long clicks = LogTap.since(mark).stream().filter(l -> l.contains("clicked wither door " + p.openDoor)).count();
        int held = keys(ctx);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
        row(R_FALLING, waited && open && clicks == 0 && held == 1, "waited on the falling door " + waited + ", it is open "
                + open + ", clicks on it " + clicks + ", team keys " + held);
    }

    private static String action() {
        try {
            var f = Class.forName(AUTO).getDeclaredField("action");
            f.setAccessible(true);
            return (String) f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("no action field", e);
        }
    }

    private static java.lang.reflect.Field keyField() throws ReflectiveOperationException {
        var f = Class.forName(SIM_KEYS).getDeclaredField("witherKeys");
        f.setAccessible(true);
        return f;
    }

    private static void keys(ClientGameTestContext ctx, int n) {
        ctx.runOnClient(mc -> {
            try {
                keyField().setInt(null, n);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not set the team's keys", e);
            }
        });
    }

    private static int keys(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            try {
                return keyField().getInt(null);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError("could not read the team's keys", e);
            }
        });
    }

    private void row(String name, boolean pass, String detail) {
        System.out.println("[" + name + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!pass) {
            all.add(name + ": " + detail);
        }
    }
}
