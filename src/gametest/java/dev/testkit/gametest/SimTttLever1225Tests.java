package dev.testkit.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Mod branch tttlever-1225 (killer560 12-25: "why is lever aura not flicking the lever in tic tac toe? ... it still shows a
 * highlight even after it's done ... the difference is just where the chest is at"). The sim's room is built as each real server
 * has it, from recorded rooms, and answers his clicks as that server does.
 * <ul>
 * <li>{@code 93-solve-tictactoe-1225-lever}: the chest shut away behind an oak door, its lever beside the board. Secret Aura flicks
 *     the lever once, no click goes to the chest before that, and the chest is opened before the game is over. {@code -noaura}: the
 *     same with Secret Aura off, Auto Tic Tac Toe's own clicks.
 * <li>{@code 93-solve-tictactoe-1225-near}: the chest is air until he is within 7.5 blocks of it.
 * <li>{@code 93-solve-tictactoe-1225-highlight}: nothing is drawn once the game is over, nor when he walks in again and the board is gone.
 * <li>{@code 93-solve-{threeweirdos,icefill,teleportmaze}-1225-gone}: the same solver fault in the other rooms.
 * </ul>
 */
public final class SimTttLever1225Tests {

    private static final String HUB = "com.killer560.hub.";

    private SimTttLever1225Tests() {
    }

    // ---- the room as the servers have it --------------------------------------------------------------------------

    /** The secret built into the sim's room, and what he did to it. Counters are written on the server thread. */
    private static final class Secret {
        /** Null in the layout with no lever to flick. */
        BlockPos lever;
        BlockPos chest;
        BlockPos oldSpot;
        final List<BlockPos> door = new ArrayList<>();
        /** The chest put there once he is near; null when it stands from the start. */
        BlockState hidden;
        volatile boolean shown;
        volatile int leverTick = -1;
        volatile int leverClicks;
        volatile int shutClicks;
        volatile int opens;
        volatile boolean doorGone;
    }

    private static final double SHOWS_WITHIN = 7.5;
    private static volatile Secret secret;
    private static boolean hooked;

    private static void hook() {
        if (hooked) return;
        hooked = true;
        Identifier early = Identifier.parse("testkit:tttlever_early");
        UseBlockCallback.EVENT.addPhaseOrdering(early, Event.DEFAULT_PHASE);
        UseBlockCallback.EVENT.register(early, (player, level, hand, hit) -> {
            Secret s = secret;
            if (s == null || level.isClientSide() || !(player instanceof ServerPlayer sp)) return InteractionResult.PASS;
            BlockPos at = hit.getBlockPos();
            if (at.equals(s.lever)) {
                if (s.leverClicks++ > 0) {
                    sp.sendSystemMessage(Component.literal("§cThis lever has already been used."));
                    return InteractionResult.FAIL;
                }
                s.leverTick = sp.level().getServer().getTickCount();
                sp.sendSystemMessage(Component.literal("You hear the sound of something opening..."));
            } else if (at.equals(s.chest)) {
                if (s.lever != null && s.leverClicks == 0) {
                    s.shutClicks++;
                    sp.sendSystemMessage(Component.literal("§cThat chest is locked!"));
                    return InteractionResult.FAIL;
                }
                s.opens++;
            }
            return InteractionResult.PASS;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Secret s = secret;
            if (s == null) return;
            ServerLevel level = server.overworld();
            int age = s.leverTick < 0 ? -1 : server.getTickCount() - s.leverTick;
            if (age == 2 || age == 27) {
                for (BlockPos p : s.door) {
                    level.setBlockAndUpdate(p, (age == 2 ? Blocks.BARRIER : Blocks.AIR).defaultBlockState());
                }
                s.doorGone = age == 27;
            }
            if (s.hidden != null && !s.shown) {
                for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                    if (p.getEyePosition().distanceTo(Vec3.atCenterOf(s.chest)) <= SHOWS_WITHIN) {
                        s.shown = true;
                        level.setBlockAndUpdate(s.chest, s.hidden);
                    }
                }
            }
        });
    }

    private static int[] cr() { return (int[]) ModUnderTest.staticCall(HUB + "dungeon.DungeonModel", "currentRoomClayAndRotation"); }

    private static BlockPos real(int x, int y, int z, int[] cr) {
        return (BlockPos) ModUnderTest.staticCall(HUB + "puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{x, y, z, cr});
    }

    private static void fill(ServerLevel level, int[] cr, int[] from, int[] to, Block block, List<BlockPos> into) {
        for (int x = from[0]; x <= to[0]; x++) {
            for (int y = from[1]; y <= to[1]; y++) {
                for (int z = from[2]; z <= to[2]; z++) {
                    BlockPos p = real(x, y, z, cr);
                    level.setBlockAndUpdate(p, block.defaultBlockState());
                    if (into != null) into.add(p);
                }
            }
        }
    }

    /** Builds the layout on the server thread and waits for it. {@code locked}: behind the door; else at the database's spot, air until he is near. */
    private static Secret build(ClientGameTestContext ctx, boolean locked) {
        hook();
        AtomicReference<Secret> built = new AtomicReference<>();
        AtomicReference<String> failed = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            int[] cr = cr();
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                try {
                    ServerLevel level = server.overworld();
                    Secret s = new Secret();
                    s.oldSpot = real(9, 69, 25, cr);
                    if (locked) {
                        s.lever = real(7, 69, 13, cr);
                        s.chest = real(15, 70, 29, cr);
                        level.setBlockAndUpdate(s.oldSpot, Blocks.STONE_BRICKS.defaultBlockState());
                        fill(level, cr, new int[]{11, 68, 25}, new int[]{18, 73, 30}, Blocks.STONE_BRICKS, null);
                        fill(level, cr, new int[]{12, 69, 27}, new int[]{17, 72, 29}, Blocks.AIR, null);
                        fill(level, cr, new int[]{14, 69, 20}, new int[]{16, 71, 24}, Blocks.AIR, null);
                        fill(level, cr, new int[]{14, 69, 25}, new int[]{16, 73, 26}, Blocks.OAK_WOOD, s.door);
                        level.setBlockAndUpdate(real(15, 69, 29, cr), Blocks.STONE_BRICK_STAIRS.defaultBlockState());
                        level.setBlockAndUpdate(s.chest, Blocks.CHEST.defaultBlockState());
                        level.setBlockAndUpdate(real(6, 69, 13, cr), Blocks.STONE_BRICKS.defaultBlockState());
                        BlockPos front = real(8, 69, 13, cr);
                        level.setBlockAndUpdate(front, Blocks.AIR.defaultBlockState());
                        for (Direction d : Direction.Plane.HORIZONTAL) {
                            if (s.lever.relative(d).equals(front)) {
                                level.setBlockAndUpdate(s.lever, Blocks.LEVER.defaultBlockState()
                                        .setValue(LeverBlock.FACE, AttachFace.WALL).setValue(LeverBlock.FACING, d));
                            }
                        }
                    } else {
                        s.chest = s.oldSpot;
                        s.hidden = level.getBlockState(s.chest);
                        if (!(s.hidden.getBlock() instanceof ChestBlock)) {
                            failed.set("the sim's room has no chest at the database's spot but " + s.hidden);
                        }
                        level.setBlockAndUpdate(s.chest, Blocks.AIR.defaultBlockState());
                    }
                    built.set(s);
                } catch (RuntimeException | AssertionError e) {
                    failed.set("the room could not be built: " + e);
                }
            });
        });
        ctx.waitFor(mc -> built.get() != null || failed.get() != null, 200);
        if (failed.get() != null) throw new AssertionError(failed.get());
        ctx.waitTicks(10);
        secret = built.get();
        return secret;
    }

    private static SimPuzzleSolveTests.Spec ttt(String slug) {
        return new SimPuzzleSolveTests.Spec(slug, "Tic Tac Toe", "setAutoTicTacToeEnabled", "isAutoTicTacToeEnabled",
                "TicTacToeSolverConfig", "SimTicTacToePuzzle", 0, false, 90, SimPuzzleSolveTests.Approach.NONE,
                "TicTacToeSolverFeature.getBestMove");
    }

    private static final class Grab extends SolveExtra {
        private final boolean locked;
        private final boolean aura;
        Secret s;
        int scanned;
        int square = -1;
        int square2 = -1;
        int leverAt = -1;
        int openAt = -1;
        boolean solved;
        boolean ownLever;
        String noChest;
        List<?> waypoints = List.of();

        Grab(boolean locked, boolean aura) {
            this.locked = locked;
            this.aura = aura;
        }

        @Override
        void configure(Object auto, Object cheat) {
            ModUnderTest.set(auto, "setTicTacToeAuraChestEnabled", true);
            ModUnderTest.set(cheat, "setSecretAuraEnabled", aura);
            ModUnderTest.set(cheat, "setAuraChests", true);
            ModUnderTest.set(cheat, "setAuraLevers", true);
            ModUnderTest.call(cheat, "setAuraRange", new Class<?>[]{double.class}, new Object[]{4.5});
        }

        @Override
        void beforeAutoOn(ClientGameTestContext ctx) {
            s = build(ctx, locked);
            waypoints = ctx.computeOnClient(mc -> new ArrayList<>((List<?>) ModUnderTest.staticCall(
                    HUB + "secretwaypoints.SecretWaypointsFeature", "currentRoomChestSecrets")));
        }

        @Override
        void end() {
            secret = null;
        }

        @Override
        void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
            solved = solvedAt >= 0;
            if (leverAt < 0 && s.leverClicks > 0) leverAt = t;
            if (openAt < 0 && s.opens > 0) openAt = t;
            List<String> lines = LogTap.since(mark);
            for (; scanned < lines.size(); scanned++) {
                String l = lines.get(scanned);
                if (l.contains("TicTacToe: clicked BlockPos")) {
                    if (square < 0) square = t;
                    else if (square2 < 0) square2 = t;
                } else if (l.contains("TicTacToe: clicked the lever at")) {
                    ownLever = true;
                } else if (l.contains("TicTacToe: no chest at")) {
                    noChest = l.substring(l.indexOf("no chest at"));
                }
            }
        }

        @Override
        boolean satisfied() { return openAt >= 0; }

        @Override
        String verdict(ClientGameTestContext ctx, int solvedAt) {
            String line = summary() + ", solved " + solvedAt + ", chest waypoint " + waypoints + " (chest " + s.chest.toShortString() + ")";
            SimPuzzleSpeedTests.say(name, line);
            List<String> bad = new ArrayList<>();
            if (square < 0) bad.add("the auto clicked no square - nothing tested");
            if (locked && s.leverClicks != 1) bad.add(s.leverClicks + " click(s) on the lever, wanted 1");
            if (s.shutClicks > 0) bad.add(s.shutClicks + " click(s) on the chest while its lever was up");
            if (locked && leverAt >= 0 && ownLever == aura) bad.add(aura ? "the auto clicked the lever, not Secret Aura" : "the lever was not the auto's click");
            if (noChest != null) bad.add("said \"" + noChest + "\"");
            if (openAt < 0) bad.add("the chest was never opened");
            else if (solvedAt >= 0 && openAt >= solvedAt) bad.add("the chest came after the game");
            if (locked && square2 >= 0 && square2 - square > 75) bad.add("the second square waited for the secret (" + (square2 - square) + " ticks)");
            if (solvedAt < 0) bad.add("the board was never finished");
            if (!waypoints.contains(s.chest)) bad.add("the chest waypoint is not on the chest");
            return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
        }

        @Override
        String summary() {
            return s == null ? "" : String.format(Locale.ROOT, "squares %d and %d, lever %d (%d click(s)%s), %d click(s) on the shut chest, chest open %d",
                    square, square2, leverAt, s.leverClicks, ownLever ? ", the auto's own" : "", s.shutClicks, openAt);
        }
    }

    public static final class Lever extends SimPuzzleSolveTests.Base {
        public Lever() { super(ttt("tictactoe-1225-lever")); }

        @Override
        SolveExtra extra() { return new Grab(true, true); }
    }

    public static final class LeverNoAura extends SimPuzzleSolveTests.Base {
        public LeverNoAura() { super(ttt("tictactoe-1225-lever-noaura")); }

        @Override
        SolveExtra extra() { return new Grab(true, false); }
    }

    public static final class Near extends SimPuzzleSolveTests.Base {
        public Near() { super(ttt("tictactoe-1225-near")); }

        @Override
        SolveExtra extra() { return new Grab(false, true); }
    }

    // ---- the highlight --------------------------------------------------------------------------------------------

    private static final class Asked extends RuntimeException {
        Asked() { super(null, null, false, false); }
    }

    /** A solver that has something to draw asks this for something, and that is all it can do with it. */
    private static final LevelRenderContext PROBE = (LevelRenderContext) Proxy.newProxyInstance(LevelRenderContext.class.getClassLoader(),
            new Class<?>[]{LevelRenderContext.class}, (p, m, a) -> {
                throw new Asked();
            });

    /** Whether {@code solver}'s own world draw has anything to draw now. */
    private static boolean draws(ClientGameTestContext ctx, String solver) {
        return ctx.computeOnClient(mc -> {
            try {
                Method m = Class.forName(HUB + "puzzlesolvers." + solver).getDeclaredMethod("onWorldRender", LevelRenderContext.class);
                m.setAccessible(true);
                m.invoke(null, PROBE);
                return false;
            } catch (InvocationTargetException e) {
                if (e.getCause() instanceof Asked) return true;
                throw new AssertionError(solver + " draw failed", e.getCause());
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static String room(Minecraft mc) {
        Object entry = ModUnderTest.staticCall(HUB + "dungeon.DungeonModel", "currentRoomEntry");
        return entry == null ? null : String.valueOf(dev.testkit.gametest.mod.Mod.field(entry, "name"));
    }

    public static final class Highlight extends SimPuzzleSolveTests.Base {
        public Highlight() { super(ttt("tictactoe-1225-highlight")); }

        @Override
        SolveExtra extra() {
            return new SolveExtra() {
                static final int GONE = 16;
                int playing;
                int afterEnd;
                int onReturn;
                int returned;
                int left = -1;

                @Override
                void configure(Object auto, Object cheat) {
                    ModUnderTest.set(ModUnderTest.config(HUB + "puzzlesolvers.TicTacToeSolverConfig"), "setShowPrediction", true);
                }

                @Override
                void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                    boolean drew = draws(ctx, "TicTacToeSolverFeature");
                    if (solvedAt < 0) {
                        playing += drew ? 1 : 0;
                        return;
                    }
                    left = t - solvedAt;
                    if (left >= 3 && left < GONE) afterEnd += drew ? 1 : 0;
                    if (left == GONE) { // Hypixel takes the wall, the marks and the buttons away a few seconds after the game
                        ctx.runOnClient(mc -> {
                            int[] cr = cr();
                            var server = mc.getSingleplayerServer();
                            server.execute(() -> fill(server.overworld(), cr, new int[]{7, 70, 15}, new int[]{8, 72, 17}, Blocks.AIR, null));
                        });
                    }
                    if (left == GONE + 6) { // he walks in again
                        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("puzzlesolvers.TicTacToeSolverFeature", "lastRoomEntry", null));
                    }
                    if (left >= GONE + 8 && ctx.computeOnClient(mc -> mc.level.getBlockState(real(7, 71, 16, cr())).isAir())) {
                        returned++;
                        onReturn += drew ? 1 : 0;
                    }
                }

                @Override
                boolean satisfied() { return left >= GONE + 30; }

                @Override
                String verdict(ClientGameTestContext ctx, int solvedAt) {
                    String line = "drawn in " + playing + " tick(s) of the game, " + afterEnd + " after its end, " + onReturn + " of " + returned
                            + " with the board gone";
                    SimPuzzleSpeedTests.say(name, line);
                    List<String> bad = new ArrayList<>();
                    if (playing == 0 || returned == 0) bad.add("nothing tested");
                    if (afterEnd > 0) bad.add("a highlight after the game");
                    if (onReturn > 0) bad.add("a highlight on a board that is gone");
                    if (solvedAt < 0) bad.add("the board was never finished");
                    return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
                }
            };
        }
    }

    /** {@code solver} draws while its puzzle is open and nothing from half a second after its end, with him still in the room. */
    private static SolveExtra gone(String room, String solver, String autoSetter) {
        return new SolveExtra() {
            int playing;
            int after;
            int samples;
            int left = -1;

            @Override
            void tick(ClientGameTestContext ctx, int t, int solvedAt, boolean container) {
                if (solvedAt < 0) {
                    playing += draws(ctx, solver) ? 1 : 0;
                    return;
                }
                if (left < 0) { // so that no auto walks him out of the room
                    ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(HUB + "autopuzzles.AutoPuzzlesConfig"), autoSetter, false));
                }
                left = t - solvedAt;
                if (left >= 10 && room.equals(ctx.computeOnClient(SimTttLever1225Tests::room))) {
                    samples++;
                    after += draws(ctx, solver) ? 1 : 0;
                }
            }

            @Override
            boolean satisfied() { return left >= 40; }

            @Override
            String verdict(ClientGameTestContext ctx, int solvedAt) {
                String line = "drawn in " + playing + " tick(s) before the end, " + after + " of " + samples + " after it";
                SimPuzzleSpeedTests.say(name, line);
                List<String> bad = new ArrayList<>();
                if (playing == 0 || samples == 0) bad.add("nothing tested");
                if (after > 0) bad.add("the highlight stays after the puzzle");
                if (solvedAt < 0) bad.add("the puzzle was never solved");
                return bad.isEmpty() ? null : String.join("; ", bad) + " (" + line + ")";
            }
        };
    }

    public static final class WeirdosGone extends SimPuzzleSolveTests.Base {
        public WeirdosGone() {
            super(new SimPuzzleSolveTests.Spec("threeweirdos-1225-gone", "Three Weirdos", "setAutoWeirdosEnabled", "isAutoWeirdosEnabled",
                    "WeirdosSolverConfig", "SimQuizPuzzle", 0, false, 60, SimPuzzleSolveTests.Approach.NEAR_WEIRDOS,
                    "WeirdosSolverFeature.getCorrectChestPos"));
        }

        @Override
        SolveExtra extra() { return gone("Three Weirdos", "WeirdosSolverFeature", "setAutoWeirdosEnabled"); }
    }

    public static final class IceFillGone extends SimPuzzleSolveTests.Base {
        public IceFillGone() {
            super(new SimPuzzleSolveTests.Spec("icefill-1225-gone", "Ice Fill", "setAutoIceFillEnabled", "isAutoIceFillEnabled",
                    "IceFillSolverConfig", "SimIceFillPuzzle", 0, false, 60, SimPuzzleSolveTests.Approach.NONE,
                    "IceFillSolverFeature.getCurrentPath"));
        }

        @Override
        SolveExtra extra() { return gone("Ice Fill", "IceFillSolverFeature", "setAutoIceFillEnabled"); }
    }

    public static final class MazeGone extends SimPuzzleSolveTests.Base {
        public MazeGone() {
            super(new SimPuzzleSolveTests.Spec("teleportmaze-1225-gone", "Teleport Maze", "setAutoTeleportMazeEnabled",
                    "isAutoTeleportMazeEnabled", "TeleportMazeSolverConfig", "SimTeleportMazePuzzle", 0, false, 60,
                    SimPuzzleSolveTests.Approach.WALK_ONTO_START_PAD, "TeleportMazeSolverFeature.getVisited"));
        }

        @Override
        SolveExtra extra() { return gone("Teleport Maze", "TeleportMazeSolverFeature", "setAutoTeleportMazeEnabled"); }
    }
}
