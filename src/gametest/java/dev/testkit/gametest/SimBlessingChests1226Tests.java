package dev.testkit.gametest;

import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * blessing-chests-1226: "Grab Blessing Chests In M7" (Dungeon Autopilot, off by default) takes the chest Creeper Beams and
 * Higher or Lower Blaze put up once done. A chest counts as taken only when a use on it went out and the server answered
 * with its window. {@code -lower}: Lower Blaze's chest, gone down its chain. {@code -solve}: Auto Beams solves and the chest is taken in the room. {@code -two}: two puzzles already
 * done elsewhere on the floor; Higher Blaze's chest is still rising. {@code -f7}, {@code -off}: never. {@code -taken}: lids already up, no trip.
 * {@code 1227-...-ttt}: Tic Tac Toe's chest behind its button wall (marked solved, or {@code -ttt-solve} by Auto Tic Tac Toe):
 * the wall stands, falls as barriers and falling blocks, is gone, and only then is the chest clicked.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBlessingChests1226Tests implements FabricClientGameTest {

    private static final String SOLVE = "1226-sim-bless-solve";
    private static final String TWO = "1226-sim-bless-two";
    private static final String F7 = "1226-sim-bless-f7";
    private static final String OFF = "1226-sim-bless-off";
    private static final String TAKEN = "1226-sim-bless-taken";
    private static final String LOWER = "1226-sim-bless-lower";
    private static final String TTT = "1227-sim-bless-ttt";
    private static final String TTT_SOLVE = "1227-sim-bless-ttt-solve";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZZLES = "com.killer560.hub.roomsim.puzzles.SimPuzzles";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{SOLVE, TWO, F7, OFF, TAKEN, LOWER, TTT, TTT_SOLVE}) {
            if (!Scenario.skip(name)) {
                try {
                    one(ctx, name);
                } catch (AssertionError e) {
                    failed.add(name + ": " + e.getMessage());
                }
            }
        }
        if (!failed.isEmpty()) {
            throw new AssertionError(String.join(" | ", failed));
        }
    }

    private static void one(ClientGameTestContext ctx, String name) {
        Set<BlockPos> used = ConcurrentHashMap.newKeySet();
        var before = PacketTrace.tap;
        int warm = SimPlannerGapsTests.warmWaitTicks;
        SimPlannerGapsTests.warmWaitTicks = 600; // three rooms of puzzles never reach the graph size it waits for
        SimBeamsExit1129Tests.onFloor(ctx, name, () -> SOLVE.equals(name)
                        ? SimBeamsExit1129Tests.floorCode(false, false, "Creeper Beams")
                        : name.startsWith(TTT) ? SimBeamsExit1129Tests.floorCode(false, false, "Tic Tac Toe")
                        : LOWER.equals(name) ? SimBeamsExit1129Tests.floorCode(false, false, "Lower Blaze")
                        : SimBeamsExit1129Tests.floorCode(false, "Higher Blaze", "Creeper Beams"),
                failures -> body(ctx, name, used, failures), () -> {
                    PacketTrace.tap = before;
                    SimPlannerGapsTests.warmWaitTicks = warm;
                    ctx.runOnClient(mc -> {
                        SimBeamsExit1129Tests.puzzles(false);
                        if (TTT_SOLVE.equals(name)) {
                            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.TicTacToeSolverConfig"),
                                    "setEnabled", false);
                        }
                        ModUnderTest.set(ModUnderTest.config(CONFIG), "setGrabBlessingChests", false);
                        // -off saves the config: the next run of this checkout must find Do Puzzles as it ships.
                        ModUnderTest.set(ModUnderTest.config(CONFIG), "setDoPuzzles", true);
                        ModUnderTest.call(ModUnderTest.config(CONFIG), "save", new Class<?>[]{}, new Object[]{});
                        ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
                        ModUnderTest.staticCall(PUZZLES, "clearSolved");
                    });
                });
    }

    private static void body(ClientGameTestContext ctx, String name, Set<BlockPos> used, List<String> failures) {
        boolean ttt = name.startsWith(TTT);
        boolean solve = SOLVE.equals(name) || TTT_SOLVE.equals(name);
        boolean never = F7.equals(name) || OFF.equals(name) || TAKEN.equals(name);
        String[] rooms = ttt ? new String[]{"Tic Tac Toe"} : solve ? new String[]{"Creeper Beams"}
                : LOWER.equals(name) ? new String[]{"Lower Blaze"} : new String[]{"Creeper Beams", "Higher Blaze"};
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(CONFIG);
            ModUnderTest.set(cfg, "setDoPuzzles", solve);
            if (OFF.equals(name)) {
                // Survives a restart, both ways.
                for (boolean v : new boolean[]{true, false}) {
                    ModUnderTest.set(ModUnderTest.config(CONFIG), "setGrabBlessingChests", v);
                    ModUnderTest.call(ModUnderTest.config(CONFIG), "save", new Class<?>[]{}, new Object[]{});
                    ModUnderTest.staticCall(CONFIG, "load");
                    Object now = ModUnderTest.call(ModUnderTest.config(CONFIG), "isGrabBlessingChests", new Class<?>[]{},
                            new Object[]{});
                    if (!Boolean.valueOf(v).equals(now)) {
                        failures.add("the switch did not survive a reload: set " + v + ", read " + now);
                    }
                }
            } else {
                ModUnderTest.set(cfg, "setGrabBlessingChests", true);
            }
            ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class},
                    new Object[]{F7.equals(name) ? "F7" : "M7"});
            SimBeamsExit1129Tests.puzzles(solve);
            if (TTT_SOLVE.equals(name)) {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                        "setAutoTicTacToeEnabled", true);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.puzzlesolvers.TicTacToeSolverConfig"),
                        "setEnabled", true);
            }
        });
        ctx.waitTicks(20);
        Wall wall = ttt ? new Wall(ctx.computeOnClient(mc -> wall())) : null;
        if (wall != null && wall.solid(ctx) != 12) {
            failures.add("the sim's wall before the solve is " + wall.solid(ctx) + " of 12 blocks - nothing measured");
            return;
        }
        if (!solve) {
            ctx.runOnClient(mc -> {
                for (String room : rooms) {
                    ModUnderTest.staticCall(PUZZLES, "markSolved", new Class<?>[]{String.class}, new Object[]{room});
                }
            });
            if (wall != null) {
                for (int t = 0; t < 20; t++) {
                    ctx.waitTicks(1);
                    wall.sample(ctx, used);
                }
            } else {
                ctx.waitTicks(20);
            }
        }
        List<BlockPos> chests = new ArrayList<>();
        for (String room : rooms) {
            chests.add(solve ? null : ctx.computeOnClient(mc -> spot(room)));
        }
        if (!solve) {
            for (int i = 0; i < rooms.length; i++) {
                BlockPos at = chests.get(i);
                boolean up = at != null && ctx.computeOnClient(mc -> {
                    for (int y = -69; y < 60; y++) {
                        if (mc.level.getBlockState(at.above(y)).is(Blocks.CHEST)) return true;
                    }
                    return false;
                });
                if (!up) {
                    failures.add("the sim put up no chest in " + rooms[i] + " (" + at + ") - nothing measured");
                    return;
                }
            }
        }
        if (LOWER.equals(name)) {
            ctx.waitTicks(360); // it has gone as far down as it goes
        }
        if (TAKEN.equals(name)) {
            ctx.waitTicks(320); // Higher Blaze's has arrived at the top
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    for (BlockPos at : chests) {
                        for (int y = -69; y < 60; y++) {
                            if (server.overworld().getBlockState(at.above(y)).is(Blocks.CHEST)) {
                                // Sent straight: a block event only reaches players within 64 blocks.
                                BlockPos lid = at.above(y);
                                server.getPlayerList().getPlayers().forEach(sp -> sp.connection.send(
                                        new net.minecraft.network.protocol.game.ClientboundBlockEventPacket(
                                                lid, Blocks.CHEST, 1, 1)));
                            }
                        }
                    }
                });
            });
            ctx.waitTicks(10);
        }
        var chain = PacketTrace.tap;
        PacketTrace.tap = p -> {
            if (chain != null) chain.accept(p);
            if (p instanceof ServerboundUseItemOnPacket u) used.add(dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().immutable());
        };
        int windows = windows(ctx);
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        for (int t = 0; t < 3600; t++) {
            ctx.waitTicks(1);
            if (wall != null) {
                wall.sample(ctx, used);
            }
            if (!(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        List<String> log = LogTap.since(mark);
        for (String l : log) {
            if (l.contains("lessing chest") || l.contains("autopilot:")) {
                System.out.println("[" + name + "]   log: " + l.substring(0, Math.min(260, l.length())));
            }
        }
        System.out.println("[" + name + "] uses on " + used);
        long blessing = log.stream().filter(l -> l.contains("autopilot: blessing chest in")).count();
        if (never) {
            if (blessing > 0) {
                failures.add("it went for a blessing chest " + blessing + " time(s)");
            }
            if (log.stream().anyMatch(l -> l.contains("Blessing chest: clicked"))) {
                failures.add("it clicked a blessing chest");
            }
            if (TAKEN.equals(name)) {
                for (String room : rooms) {
                    if (log.stream().noneMatch(l -> l.contains("blessing chest in " + room + ": already opened"))) {
                        System.out.println("[" + name + "] note: " + room + " was read as opened before the start");
                    }
                }
            }
            return;
        }
        for (String room : rooms) {
            if (log.stream().noneMatch(l -> l.contains("blessing chest in " + room + ": claimed"))) {
                failures.add("the chest in " + room + " was not claimed");
            }
        }
        if (wall != null) {
            System.out.println("[" + name + "] wall: barriers seen " + wall.barriers + ", falling blocks " + wall.falling
                    + ", solid at the end " + wall.solid(ctx));
            if (wall.barriers != 12 || wall.falling != 12 || wall.solid(ctx) != 0) {
                failures.add("the wall did not fall as recorded: barriers " + wall.barriers + ", falling blocks "
                        + wall.falling + ", still solid " + wall.solid(ctx));
            }
            if (wall.usedEarly) {
                failures.add("a use went at the chest while the wall stood");
            }
        }
        int opened = windows(ctx) - windows; // the server's own answer to each use
        if (opened < rooms.length) {
            failures.add(opened + " chest window(s) from the server, wanted " + rooms.length);
        }
        long clicked = used.stream().filter(p -> ctx.computeOnClient(mc -> mc.level.getBlockState(p).is(Blocks.CHEST)
                || !mc.level.getChunkSource().hasChunk(p.getX() >> 4, p.getZ() >> 4))).count();
        if (clicked < rooms.length) {
            failures.add("a use went out on only " + clicked + " chest(s): " + used);
        }
    }

    /** Tic Tac Toe's 3 x 4 button wall, room-local x 7, as the client sees it. */
    private static final class Wall {
        private final List<BlockPos> blocks;
        private int barriers;
        private int falling;
        private boolean usedEarly;

        private Wall(List<BlockPos> blocks) {
            this.blocks = blocks;
        }

        private int solid(ClientGameTestContext ctx) {
            return ctx.computeOnClient(mc -> (int) blocks.stream().filter(p -> !mc.level.getBlockState(p).isAir()).count());
        }

        private void sample(ClientGameTestContext ctx, Set<BlockPos> used) {
            ctx.runOnClient(mc -> {
                int b = (int) blocks.stream().filter(p -> mc.level.getBlockState(p).is(Blocks.BARRIER)).count();
                barriers = Math.max(barriers, b);
                int f = mc.level.getEntitiesOfClass(net.minecraft.world.entity.item.FallingBlockEntity.class,
                        new net.minecraft.world.phys.AABB(blocks.get(0)).inflate(4, 8, 4)).size();
                falling = Math.max(falling, f);
                if (used.stream().anyMatch(p -> mc.level.getBlockState(p).is(Blocks.CHEST))
                        && blocks.stream().anyMatch(p -> !mc.level.getBlockState(p).isAir())) {
                    usedEarly = true;
                }
            });
        }
    }

    private static List<BlockPos> wall() {
        List<BlockPos> out = new ArrayList<>();
        for (int y = 69; y <= 72; y++) {
            for (int z = 15; z <= 17; z++) {
                out.add(real("Tic Tac Toe", 7, y, z));
            }
        }
        return out;
    }

    private static int windows(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall("com.killer560.hub.util.ChestWindows", "count"));
    }

    /** Where the sim puts {@code room}'s chest up (the Blaze chests move from there). */
    private static BlockPos spot(String room) {
        return "Tic Tac Toe".equals(room) ? real(room, 2, 70, 16)
                : real(room, 15, "Higher Blaze".equals(room) ? 70 : 69, 15);
    }

    private static BlockPos real(String room, int x, int y, int z) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int r = SimAcDomeLever1128Tests.roomNamed(layout, room);
        if (r < 0) {
            return null;
        }
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
        return cr == null ? null : (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{x, y, z, cr});
    }
}
