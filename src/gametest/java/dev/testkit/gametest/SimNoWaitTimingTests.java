package dev.testkit.gametest;

import dev.testkit.gametest.PuzzleTimingExtra.Pair;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.List;

/**
 * {@code 93-solve-*-timing} (mod branch puzzles-nowait-1015): Auto Water's no-wait rule (water-late-1015) applied to every
 * other auto that warps or clicks while holding its free camera. Each case plays the room exactly as its plain
 * {@code 93-solve-*} case does ({@link SimPuzzleSolveTests.Base}: same load, items, premise checks and sim verdict) and
 * adds {@link PuzzleTimingExtra}, which stamps every click, use, sneak and landing with its client tick and judges:
 * click -> use, sneak -> warp use, landing -> next action, and ready -> click must each be 1 tick, and the puzzle autos'
 * {@code TurnFirst} must never wait on the auto's own camera. Which of those a room must have measured is listed per
 * case: a room that never clicks a block has no click pairs to judge.
 * Ice rooms (93-solve-icepath-timing, 93-solve-icefill-timing): the reward chest warp is the one that waits 1 tick for the sneak.
 */
public final class SimNoWaitTimingTests {

    private SimNoWaitTimingTests() {
    }

    private static final String MOD = "com.killer560.hub.";

    // ------------------------------------------------------------------ probes ("ready" moments)

    /** Ice Path: the silverfish stopping is what makes the next hit possible. */
    private static String icePathProbe(Minecraft mc) {
        Object moving = ModUnderTest.staticCall(MOD + "puzzlesolvers.IcePathSolverFeature", "isSilverfishMoving");
        return Boolean.TRUE.equals(moving) ? "sliding" : "still";
    }

    /** Tic Tac Toe: the solver's next move appearing (the computer's reply read) is when the click becomes possible. */
    private static String ticTacToeProbe(Minecraft mc) {
        Object best = ModUnderTest.staticCall(MOD + "puzzlesolvers.TicTacToeSolverFeature", "getBestMove");
        String move = best == null ? "no move" : "move " + ((BlockPos) best).toShortString();
        // The secret chest seen open (the auto's own test, AutoTicTacToe.chestTaken): what the warp back waits for - the
        // server's answer to Secret Aura's click, a round trip after it.
        try {
            Class<?> auto = Class.forName(MOD + "autopuzzles.AutoTicTacToe");
            var m = auto.getDeclaredMethod("chestTaken", Minecraft.class);
            m.setAccessible(true);
            if (Boolean.TRUE.equals(m.invoke(null, mc))) {
                return move + ", secret chest open";
            }
        } catch (ReflectiveOperationException e) {
            return move + ", chestTaken unreadable";
        }
        return move;
    }

    /** Ice Fill: the tile under him turning packed (the server registered it) frees a section's first hop. */
    private static String iceFillProbe(Minecraft mc) {
        BlockPos under = mc.player.blockPosition().below();
        return mc.level.getBlockState(under).is(net.minecraft.world.level.block.Blocks.PACKED_ICE) ? "packed" : "not packed";
    }

    /** Blaze: one fewer blaze listed ends a volley's wait. */
    private static String blazeProbe(Minecraft mc) {
        Object list = ModUnderTest.staticCall(MOD + "puzzlesolvers.BlazeSolverFeature", "getOrderedBlazes");
        String out = "blazes " + (list instanceof List<?> l ? l.size() : -1);
        // The secret chest only exists once the room is done (the sim puts it there on the kill): the auto's click on it
        // can go no earlier, so its appearing is a ready moment - not the auto's wait.
        try {
            var m = Class.forName(MOD + "autopuzzles.AutoBlaze").getDeclaredMethod("testSecretPos");
            m.setAccessible(true);
            BlockPos[] pos = (BlockPos[]) m.invoke(null);
            if (pos != null && pos[0] != null && mc.level.getBlockState(pos[0]).getBlock()
                    instanceof net.minecraft.world.level.block.ChestBlock) {
                out += ", secret chest there";
            }
        } catch (ReflectiveOperationException e) {
            out += ", secret unreadable";
        }
        return out;
    }

    /** Beams: one fewer lit pair is a pair done. */
    private static String beamsProbe(Minecraft mc) {
        Object list = ModUnderTest.staticCall(MOD + "puzzlesolvers.BeamsSolverFeature", "getActivePairs");
        return "pairs " + (list instanceof List<?> l ? l.size() : -1);
    }

    private static void minCooldown(Object auto, Object cheat) {
        // no Shoot cooldown setting any more (shotcd-auto-1130): shots follow Attack Speed
    }

    // ------------------------------------------------------------------ the rooms

    public static final class IcePathTiming extends SimPuzzleSolveTests.Base {
        public IcePathTiming() {
            super(new SimPuzzleSolveTests.Spec("icepath-timing", "Ice Path", "setAutoIcePathEnabled", "isAutoIcePathEnabled",
                    "IcePathSolverConfig", "SimIcePathPuzzle", 1, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "IcePathSolverFeature.getPath", "IcePathSolverFeature.getSilverfish"));
        }

        @Override
        SolveExtra extra() {
            // Secret Aura off: the auto claims the reward chest itself (RewardChest's warp and click are measured too).
            return new PuzzleTimingExtra(List.of(Pair.SNEAK_USE), SimNoWaitTimingTests::icePathProbe,
                    SimPuzzleRoundTests.claim("SimIcePathPuzzle"), SimNoWaitTimingTests::minCooldown).sneakAgeWait().skipLandAct();
        }
    }

    public static final class IceFillTiming extends SimPuzzleSolveTests.Base {
        public IceFillTiming() {
            super(new SimPuzzleSolveTests.Spec("icefill-timing", "Ice Fill", "setAutoIceFillEnabled", "isAutoIceFillEnabled",
                    "IceFillSolverConfig", "SimIceFillPuzzle", 0, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "IceFillSolverFeature.getCurrentPath"));
        }

        @Override
        SolveExtra extra() {
            // His Ice Fill settings (delay 1, adaptive off), so a hop's own delay is the 1 tick the rule allows.
            return new PuzzleTimingExtra(List.of(Pair.SNEAK_USE, Pair.LAND_ACT), SimNoWaitTimingTests::iceFillProbe,
                    SimPuzzleRoundTests.claim(null), (auto, cheat) -> {
                        ModUnderTest.set(auto, "setIceFillDelayTicks", 1);
                        ModUnderTest.set(auto, "setIceFillAdaptive", false);
                    }).sneakAgeWait();
        }
    }

    /**
     * 93-solve-icefill-chests (aclt-chestlid-1223): Ice Fill's second reward chest is turned to in the tick the first one
     * opened, so its click goes the tick after (it was two).
     */
    public static class IceFillChests extends SimPuzzleSolveTests.Base {
        private final boolean charge;
        /** 93-solve-icefill-chestaim: the first chest's click waits for no turn. */
        boolean aimed;

        public IceFillChests() {
            this("icefill-chests", false);
        }

        /** {@code charge}: Multi Warps Blink with Auto Charge banks his still ticks while the auto plays. */
        IceFillChests(String name, boolean charge) {
            super(new SimPuzzleSolveTests.Spec(name, "Ice Fill", "setAutoIceFillEnabled", "isAutoIceFillEnabled",
                    "IceFillSolverConfig", "SimIceFillPuzzle", 0, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "IceFillSolverFeature.getCurrentPath"));
            this.charge = charge;
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                private String gap = "";
                private int first = -1;
                private int second = -1;
                private int click = -1;
                private long banked0;

                @Override
                void beforeAutoOn(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx) {
                    if (charge) {
                        SimAcPlanMw1203Tests.setMode(ctx, "blink");
                        SimAcPlanMw1203Tests.drain(ctx, true);
                        ctx.waitTicks(30);
                        banked0 = SimAcPlanMw1203Tests.charged(ctx);
                    }
                }

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(cheat, "setSecretAuraEnabled", false); // the auto claims both chests itself
                    // The sim's chests answer with a window (Hypixel's with none): never on screen, so none is waited for.
                    Object close = ModUnderTest.config("com.killer560.hub.autoclosechest.AutoCloseChestConfig");
                    ModUnderTest.set(close, "setEnabled", true);
                    ModUnderTest.set(close, "setAuto", true);
                }

                @Override
                boolean countsWindowPackets() {
                    return true;
                }

                @Override
                void tick(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, int t, int solvedAt,
                          boolean container) {
                    if (solvedAt < 0 || second >= 0 || t % 5 != 0) {
                        return;
                    }
                    for (String l : LogTap.since(mark)) {
                        if (!l.contains("] Ice Fill: ")) {
                            continue;
                        }
                        if (click < 0 && l.contains(": clicked the reward chest at ")) {
                            click = Integer.parseInt(l.substring(l.lastIndexOf('=') + 1).trim());
                        }
                        if (first < 0 && l.contains(" opened (") && l.contains("; 1 of 2 done elapsedTicks=")) {
                            first = Integer.parseInt(l.substring(l.lastIndexOf('=') + 1).trim());
                        } else if (first >= 0 && second < 0 && l.contains(": clicked the reward chest at ")) {
                            second = Integer.parseInt(l.substring(l.lastIndexOf('=') + 1).trim());
                            gap = l;
                        }
                    }
                }

                @Override
                boolean satisfied() {
                    return second >= 0;
                }

                @Override
                String verdict(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, int solvedAt) {
                    if (charge) {
                        long banked = SimAcPlanMw1203Tests.charged(ctx);
                        SimAcPlanMw1203Tests.drain(ctx, false);
                        SimAcPlanMw1203Tests.setMode(ctx, "off");
                        if (banked0 <= 0 || banked <= banked0) {
                            return "Auto Charge banked nothing while the auto played (" + banked0 + " -> " + banked + ")";
                        }
                    }
                    if (first < 0 || second < 0) {
                        return "the two reward chests were not both claimed by the auto (first opened " + first
                                + ", second clicked " + second + ")";
                    }
                    if (aimed && click != 0) {
                        return "the first reward chest was clicked " + click + " tick(s) after the solve (0: the body turned"
                                + " onto it while the last hop was out)";
                    }
                    return second - first <= 1 ? null : "the second reward chest was clicked " + (second - first)
                            + " ticks after the first one opened (1 is the turn): " + gap;
                }

                @Override
                String summary() {
                    return "second reward chest clicked " + (second - first) + " tick(s) after the first opened";
                }
            };
        }
    }

    /** 93-solve-icefill-chestaim (onetick2-1228): the body is on the chest before the finish, so its click goes the solve's own tick. */
    public static final class IceFillChestAim extends IceFillChests {
        public IceFillChestAim() {
            super("icefill-chestaim", false);
            aimed = true;
        }
    }

    /**
     * 93-solve-higherblaze-entrysneak (onetick2-1228): every name stand is down as the auto goes on, as on a teleport in,
     * and goes up 8 ticks later. Sneak is sent while the list is empty, so the first warp's use goes the tick its spot is
     * chosen. 93-solve-lowerblaze-entrysneak: the same where the first act is no warp; the sneak is let go again.
     */
    abstract static class EntrySneak extends SimPuzzleSolveTests.Base {
        private static final int UP = 8;
        private final boolean warps;

        EntrySneak(String slug, String room, boolean warps) {
            super(new SimPuzzleSolveTests.Spec(slug, room, "setAutoBlazeEnabled", "isAutoBlazeEnabled",
                    "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75, SimPuzzleSolveTests.Approach.NONE,
                    "BlazeSolverFeature.getOrderedBlazes"));
            this.warps = warps;
        }

        private static void names(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, int late) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.puzzles.SimBlazePuzzle",
                    "stageLabelsForTest", new Class<?>[]{int.class, int.class}, new Object[]{late, 1_000_000}));
        }

        /** Off: the table reads as asked for and never there. On again: unloaded, as a new game has it. */
        private static void plan(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, boolean off) {
            ctx.runOnClient(mc -> {
                dev.testkit.gametest.mod.Mod.setField("autopuzzles.BlazePlan", "rooms", null);
                dev.testkit.gametest.mod.Mod.setField("autopuzzles.BlazePlan", "asked", off);
            });
        }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                private boolean down;
                private boolean after = true;
                private String warp;
                private int seen;

                @Override
                void beforeAutoOn(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx) {
                    names(ctx, 10);
                    if (!warps) {
                        // The room plan warps first once its table has loaded, which an earlier Blaze case decides.
                        plan(ctx, true);
                        // Down the shaft, where every blaze is in sight: the first act is a shot.
                        ctx.runOnClient(mc -> mc.getSingleplayerServer().execute(() -> mc.getSingleplayerServer().getPlayerList()
                                .getPlayers().get(0).teleportTo(-115.5, -46.0, -124.5)));
                    }
                    ctx.waitTicks(10);
                }

                @Override
                void end(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx) {
                    if (!warps) {
                        plan(ctx, false);
                    }
                }

                @Override
                void tick(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, int t, int solvedAt,
                          boolean container) {
                    seen = t;
                    if (t == UP) {
                        down = ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift());
                        names(ctx, 0);
                    } else if (t == UP + 8) {
                        after = ctx.computeOnClient(mc -> mc.player.getLastSentInput().shift());
                    }
                    if (warp == null) {
                        warp = LogTap.since(mark).stream().filter(l -> l.contains("] Blaze: repositioning onto ")).findFirst().orElse(null);
                    }
                }

                @Override
                boolean endsWhenSatisfied() {
                    return true;
                }

                @Override
                boolean satisfied() {
                    return seen > UP + 8 && (!warps || warp != null);
                }

                @Override
                String verdict(net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext ctx, int solvedAt) {
                    if (!down) {
                        return "no sneak was sent while the list was empty";
                    }
                    if (!warps) {
                        String first = LogTap.since(mark).stream().filter(l -> l.contains("] Blaze: shot at ")
                                || l.contains("] Blaze: repositioning onto ")).findFirst().orElse("nothing");
                        if (!first.contains("] Blaze: shot at ")) {
                            return "nothing tested: the first act was not a shot: " + first;
                        }
                        // A warp after that shot found the sneak up again; with none, the key is read.
                        if (warp != null) {
                            return warp.contains("already sneaking") ? "the entry sneak was still down at the warp after the shot: " + warp : null;
                        }
                        return after ? "the entry sneak was still down 8 ticks after the list came, with no warp" : null;
                    }
                    if (warp == null) {
                        return "Auto Blaze never warped";
                    }
                    return warp.contains("already sneaking, the use now") ? null : "the first warp still waited a tick for the sneak: " + warp;
                }

                @Override
                String summary() {
                    return warps ? "the first warp's use went the tick its spot was chosen" : "the sneak was let go with no warp to use it";
                }
            };
        }
    }

    public static final class BlazeEntrySneak extends EntrySneak {
        public BlazeEntrySneak() {
            super("higherblaze-entrysneak", "Higher Blaze", true);
        }

        /** A random layout decides whether the first act is a warp. */
        @Override
        Long blazeSeed() {
            return 4L;
        }
    }

    public static final class BlazeEntrySneakDrop extends EntrySneak {
        public BlazeEntrySneakDrop() {
            super("lowerblaze-entrysneak", "Lower Blaze", false);
        }

        /** A random layout decides whether the first act is a shot. */
        @Override
        Long blazeSeed() {
            return 7L;
        }
    }

    /** 93-solve-icefill-chests-charge: the same with Auto Charge banking: the turn to a chest goes out, so its click does. */
    public static final class IceFillChestsCharge extends IceFillChests {
        public IceFillChestsCharge() {
            super("icefill-chests-charge", true);
        }
    }

    public static final class HigherBlazeTiming extends SimPuzzleSolveTests.Base {
        public HigherBlazeTiming() {
            super(new SimPuzzleSolveTests.Spec("higherblaze-timing", "Higher Blaze", "setAutoBlazeEnabled", "isAutoBlazeEnabled",
                    "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "BlazeSolverFeature.getOrderedBlazes"));
        }

        /** A random layout may warp between every two shots, leaving no shot pair to measure. */
        @Override
        Long blazeSeed() {
            return 4L;
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.LAND_ACT, Pair.VOLLEY_NEXT), SimNoWaitTimingTests::blazeProbe, null,
                    SimNoWaitTimingTests::minCooldown).skipReadyClick();
        }
    }

    /** 93-solve-higherblaze-shotcd (shotcd-auto-1130): the shots follow the automatic shortbow interval, not a fixed 10 ticks. */
    public static final class HigherBlazeShotCd extends SimPuzzleSolveTests.Base {
        public HigherBlazeShotCd() {
            super(new SimPuzzleSolveTests.Spec("higherblaze-shotcd", "Higher Blaze", "setAutoBlazeEnabled", "isAutoBlazeEnabled",
                    "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "BlazeSolverFeature.getOrderedBlazes"));
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.SHOT_GAP, Pair.VOLLEY_NEXT), SimNoWaitTimingTests::blazeProbe, null,
                    SimNoWaitTimingTests::minCooldown);
        }
    }

    public static final class LowerBlazeTiming extends SimPuzzleSolveTests.Base {
        public LowerBlazeTiming() {
            super(new SimPuzzleSolveTests.Spec("lowerblaze-timing", "Lower Blaze", "setAutoBlazeEnabled", "isAutoBlazeEnabled",
                    "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "BlazeSolverFeature.getOrderedBlazes"));
        }

        /** A random layout may warp between every two shots, leaving no shot pair to measure. */
        @Override
        Long blazeSeed() {
            return 4L;
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.LAND_ACT, Pair.VOLLEY_NEXT), SimNoWaitTimingTests::blazeProbe, null,
                    SimNoWaitTimingTests::minCooldown).skipReadyClick();
        }
    }

    /**
     * Higher Blaze with the final volley refused (BlazeMiss, as 93-solve-blazemiss-higher): the re-shot after the miss and
     * the secret chest's click are judged from the moment the volley's arrows are gone.
     */
    public static final class BlazeMissHigherTiming extends SimPuzzleSolveTests.Base {
        public BlazeMissHigherTiming() {
            super(new SimPuzzleSolveTests.Spec("blazemiss-higher-timing", "Higher Blaze", "setAutoBlazeEnabled",
                    "isAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75,
                    SimPuzzleSolveTests.Approach.NONE, "BlazeSolverFeature.getOrderedBlazes"));
        }

        @Override
        boolean forceMiss() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.LAND_ACT, Pair.VOLLEY_NEXT), SimNoWaitTimingTests::blazeProbe, null,
                    SimNoWaitTimingTests::minCooldown).skipReadyClick();
        }
    }

    /** {@link BlazeMissHigherTiming} in Lower Blaze. */
    public static final class BlazeMissLowerTiming extends SimPuzzleSolveTests.Base {
        public BlazeMissLowerTiming() {
            super(new SimPuzzleSolveTests.Spec("blazemiss-lower-timing", "Lower Blaze", "setAutoBlazeEnabled",
                    "isAutoBlazeEnabled", "BlazeSolverConfig", "SimBlazePuzzle", 1, false, 75,
                    SimPuzzleSolveTests.Approach.NONE, "BlazeSolverFeature.getOrderedBlazes"));
        }

        @Override
        Long blazeSeed() {
            return 4L; // first blaze mid-shaft: the auto warps, so landings are measured
        }

        @Override
        boolean forceMiss() {
            return true;
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.LAND_ACT, Pair.VOLLEY_NEXT), SimNoWaitTimingTests::blazeProbe, null,
                    SimNoWaitTimingTests::minCooldown).skipReadyClick();
        }
    }

    public static final class CreeperBeamsTiming extends SimPuzzleSolveTests.Base {
        public CreeperBeamsTiming() {
            super(new SimPuzzleSolveTests.Spec("creeperbeams-timing", "Creeper Beams", "setAutoBeamsEnabled",
                    "isAutoBeamsEnabled", "BeamsSolverConfig", "SimCreeperPuzzle", 1, false, 60,
                    SimPuzzleSolveTests.Approach.NONE, "BeamsSolverFeature.getActivePairs"));
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.SNEAK_USE, Pair.LAND_ACT), SimNoWaitTimingTests::beamsProbe, null,
                    SimNoWaitTimingTests::minCooldown);
        }
    }

    /** His Tic Tac Toe settings (Grab Secret and Walk Out on, Secret Aura on), as 93-solve-tictactoe-grab plays it. */
    public static final class TicTacToeTiming extends SimPuzzleSolveTests.Base {
        public TicTacToeTiming() {
            super(new SimPuzzleSolveTests.Spec("tictactoe-timing", "Tic Tac Toe", "setAutoTicTacToeEnabled",
                    "isAutoTicTacToeEnabled", "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90,
                    SimPuzzleSolveTests.Approach.NONE, "TicTacToeSolverFeature.getBestMove"));
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.CLICK_USE, Pair.SNEAK_USE, Pair.LAND_ACT, Pair.READY_CLICK),
                    SimNoWaitTimingTests::ticTacToeProbe, null, (auto, cheat) -> {
                        ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", true);
                        ModUnderTest.set(cheat, "setSecretAuraEnabled", true);
                        ModUnderTest.set(cheat, "setAuraChests", true);
                        ModUnderTest.call(cheat, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
                    }).clickWarpWait();
        }
    }

    /**
     * Water Board's reward chest, Secret Aura off: the click on it goes while Auto Water still holds its free camera,
     * which is the TurnFirst wait the water-late lesson named for RewardChest.
     */
    public static final class WaterBoardChestTiming extends SimPuzzleSolveTests.Base {
        public WaterBoardChestTiming() {
            super(new SimPuzzleSolveTests.Spec("waterboard-chest-timing", "Water Board", "setAutoWaterEnabled",
                    "isAutoWaterEnabled", "WaterSolverConfig", "SimWaterPuzzle", 0, false, 60,
                    SimPuzzleSolveTests.Approach.NONE, "WaterSolverFeature.nextClick", "WaterSolverFeature.getCountedClicks"));
        }

        @Override
        SolveExtra extra() {
            return new PuzzleTimingExtra(List.of(Pair.CLICK_USE, Pair.SNEAK_USE, Pair.LAND_ACT, Pair.READY_CLICK), null,
                    SimPuzzleRoundTests.claim("SimWaterPuzzle"), null)
                    .judgeOnly(e -> e.info().endsWith(" chest")) // the levers' own timing is 93-solve-waterboard-timing's
                    .gate(SimPuzzleSolveTests::walkwayClear) // the chest is unlocked then
                    .clickWarpWait();
        }
    }
}
