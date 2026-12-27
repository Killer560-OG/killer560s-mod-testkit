package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * 1227-blaze-chestwalk (mod blaze-chestwalk-1227, cheat build): Lower Blaze finished from the bottom spot. The first aura spots
 * of the secret chest cannot be landed on from there, so the walk must not try them one search at a time.
 */
public final class SimBlazeWalk1227Tests implements FabricClientGameTest {
    private static final String NAME = "1227-blaze-chestwalk";
    private static final String BLAZE = "autopuzzles.AutoBlaze";
    /** Ticks from the secret trip's start to the chest click, at 40 ms. */
    private static final int MAX_TICKS = 25;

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
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            Object auto = ModUnderTest.config(Mod.ROOT + "autopuzzles.AutoPuzzlesConfig");
            ModUnderTest.set(auto, "setAutoPuzzlesMasterEnabled", true);
            ModUnderTest.set(auto, "setAutoPuzzlePathingEnabled", true);
            ModUnderTest.set(auto, "setAutoBlazeEnabled", true);
            ModUnderTest.set(auto, "setAutoBlazeSecretEnabled", true);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "puzzlesolvers.BlazeSolverConfig"), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config(Mod.ROOT + "livemap.LiveMapConfig"), "setInteractiveMapEnabled", true);
            Latency.install(40);
            Class<?> stage = Mod.field(BLAZE, "secretStage").getClass();
            for (Object s : stage.getEnumConstants()) {
                if ("FIND".equals(((Enum<?>) s).name())) {
                    Mod.setField(BLAZE, "secretStage", s);
                }
            }
        });
        int ticks = -1;
        for (int t = 1; t <= 300 && ticks < 0; t++) {
            ctx.waitTicks(1);
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("Blaze: aura'd the secret"))) {
                ticks = t;
            }
        }
        List<String> log = LogTap.since(mark);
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
