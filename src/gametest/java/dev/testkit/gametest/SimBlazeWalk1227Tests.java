package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 1227-blaze-chestwalk (mod blaze-chestwalk-1227, cheat build): Lower Blaze finished from the bottom spot, where on Hypixel the
 * first three aura spots of the secret chest had no warp path (his 2026-12-26 runs: 49 and 55 ticks to the click). The sim's
 * planner reaches them all, so three sealed one-block pockets are put first in the list: the walk must not try them one by one.
 */
public final class SimBlazeWalk1227Tests implements FabricClientGameTest {
    private static final String NAME = "1227-blaze-chestwalk";
    private static final String BLAZE = "autopuzzles.AutoBlaze";
    /** Ticks from the secret trip's start to the chest click, at 40 ms. */
    private static final int MAX_TICKS = 30;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        int warmWait = SimPlannerGapsTests.warmWaitTicks;
        SimPlannerGapsTests.warmWaitTicks = 300;
        try {
            SimBeamsExit1129Tests.onFloor(ctx, NAME, () -> SimBeamsExit1129Tests.floorCode(false, false, "Lower Blaze"),
                    failures -> {
                        play(ctx, failures);
                        if (failures.isEmpty()) {
                            System.out.println("[" + NAME + "] PASS");
                        }
                    }, () -> off(ctx));
        } finally {
            SimPlannerGapsTests.warmWaitTicks = warmWait;
        }
    }

    private static void play(ClientGameTestContext ctx, List<String> failures) {
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                sp.getInventory().setItem(0, (net.minecraft.world.item.ItemStack) ModUnderTest.staticCall(
                        "com.killer560.hub.roomsim.SimItems", "build", new Class<?>[]{String.class}, new Object[]{"ASPECT_OF_THE_VOID"}));
            });
        });
        ctx.waitTicks(10);
        // Solver spot (24,29,16), where his last shot goes from: he stands on it.
        Vec3 spot = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
            int r = SimAcDomeLever1128Tests.roomNamed(layout, "Lower Blaze");
            int[] cr = r < 0 ? null : (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            if (cr == null) {
                return null;
            }
            BlockPos p = (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                    new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{24, 29, 16, cr});
            return new Vec3(p.getX() + 0.5, p.getY() + 1, p.getZ() + 0.5);
        });
        if (spot == null || !SimPlannerGapsTests.place(ctx, spot)) {
            failures.add("could not put him on the bottom spot (" + spot + ")");
            return;
        }
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config(Mod.ROOT + "autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            ModUnderTest.set(auto, "setAutoBlazeEnabled", true);
            ModUnderTest.set(auto, "setAutoBlazeSecretEnabled", true);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "puzzlesolvers.BlazeSolverConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "livemap.LiveMapConfig"), "setInteractiveMapEnabled", true);
            Latency.install(40);
        });
        ctx.waitTicks(5);
        List<BlockPos> sealed = ctx.computeOnClient(mc -> {
            ModUnderTest.staticCall(Mod.ROOT + BLAZE, "pickSecret", new Class<?>[]{net.minecraft.client.Minecraft.class,
                    net.minecraft.client.player.LocalPlayer.class}, new Object[]{mc, mc.player});
            @SuppressWarnings("unchecked")
            BlockPos first = ((List<BlockPos>) Mod.field(BLAZE, "standSpots")).get(0);
            return List.of(first.above(7), first.above(7).east(4), first.above(7).west(4));
        });
        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> {
            var level = mc.getSingleplayerServer().overworld();
            for (BlockPos at : sealed) {
                for (BlockPos p : BlockPos.betweenClosed(at.offset(-1, 0, -1), at.offset(1, 3, 1))) {
                    level.setBlockAndUpdate(p, net.minecraft.world.level.block.Blocks.STONE.defaultBlockState());
                }
                level.setBlockAndUpdate(at.above(1), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                level.setBlockAndUpdate(at.above(2), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
            }
        }));
        ctx.waitTicks(40);
        // What the last shot's cooldown does with the spots: the search ahead (the origin jar has none for more than one).
        ctx.runOnClient(mc -> {
            @SuppressWarnings("unchecked")
            List<BlockPos> spots = new java.util.ArrayList<>(sealed);
            spots.addAll((List<BlockPos>) Mod.field(BLAZE, "standSpots"));
            Mod.setField(BLAZE, "standSpots", spots);
            Mod.setField(BLAZE, "standIdx", 0);
            try {
                ModUnderTest.staticCall(Mod.ROOT + BLAZE, "findStandSpot",
                        new Class<?>[]{net.minecraft.client.player.LocalPlayer.class}, new Object[]{mc.player});
            } catch (AssertionError | RuntimeException origin) {
                System.out.println("[" + NAME + "] no search ahead over the spots: " + origin.getMessage());
            }
        });
        ctx.waitTicks(10);
        long start = LogTap.mark();
        ctx.runOnClient(mc -> {
            // The last shot's sneak lets go as the real hand-off to the secret does it.
            ModUnderTest.staticCall(Mod.ROOT + "autopuzzles.AutoReposition", "releaseSneak",
                    new Class<?>[]{net.minecraft.client.Minecraft.class}, new Object[]{mc});
            Mod.setField(BLAZE, "walkIssued", false);
            Mod.setField(BLAZE, "secretLegStartMs", System.currentTimeMillis());
            Class<?> stage = Mod.field(BLAZE, "secretStage").getClass();
            for (Object s : stage.getEnumConstants()) {
                if ("WALK".equals(((Enum<?>) s).name())) {
                    Mod.setField(BLAZE, "secretStage", s);
                }
            }
        });
        int ticks = -1;
        for (int t = 1; t <= 300 && ticks < 0; t++) {
            ctx.waitTicks(1);
            if (LogTap.since(start).stream().anyMatch(l -> l.contains("Blaze: aura'd the secret"))) {
                ticks = t;
            }
        }
        List<String> log = LogTap.since(start);
        for (String l : log) {
            if (l.contains("Blaze:") || l.contains("[Path]")) {
                System.out.println("[" + NAME + "]   log: " + l.substring(0, Math.min(230, l.length())));
            }
        }
        long missed = log.stream().filter(l -> l.contains("did not reach") || l.contains("no path to")).count();
        System.out.println("[" + NAME + "] RESULT chest clicked after " + ticks + " tick(s), " + missed + " spot(s) not reached");
        if (ticks < 0) {
            failures.add("the chest was never clicked");
        } else if (ticks > MAX_TICKS || missed > 0) {
            failures.add("the chest was clicked after " + ticks + " tick(s) (limit " + MAX_TICKS + "), " + missed + " spot(s) not reached");
        }
    }

    private static void off(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config(Mod.ROOT + "autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoBlazeEnabled", false);
            ModUnderTest.set(auto, "setAutoBlazeSecretEnabled", false);
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", false);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "puzzlesolvers.BlazeSolverConfig"), "setEnabled", false);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "livemap.LiveMapConfig"), "setInteractiveMapEnabled", false);
            if (mc.getConnection() != null) {
                Latency.remove();
            }
        });
    }
}
