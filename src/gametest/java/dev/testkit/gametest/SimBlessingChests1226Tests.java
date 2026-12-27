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
 * blessing-chests-1226: "Grab Blessing Chests In M7" (Dungeon Autopilot, off by default) takes the chest Creeper Beams, Tic
 * Tac Toe and Higher Blaze put up once done. A chest counts as taken only when a use on it went out and the mod saw the
 * window or lid. {@code -solve}: Auto Beams solves and the chest is taken in the room. {@code -two}: two puzzles already
 * done elsewhere on the floor; Higher Blaze's chest is still rising. {@code -unloaded}: the same at render distance 2, the
 * goal's chunk not held as he sets off. {@code -f7}, {@code -off}: never. {@code -taken}: lids already up, no trip.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimBlessingChests1226Tests implements FabricClientGameTest {

    private static final String SOLVE = "1226-sim-bless-solve";
    private static final String TWO = "1226-sim-bless-two";
    private static final String UNLOADED = "1226-sim-bless-unloaded";
    private static final String F7 = "1226-sim-bless-f7";
    private static final String OFF = "1226-sim-bless-off";
    private static final String TAKEN = "1226-sim-bless-taken";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String PUZZLES = "com.killer560.hub.roomsim.puzzles.SimPuzzles";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        List<String> failed = new ArrayList<>();
        for (String name : new String[]{SOLVE, TWO, UNLOADED, F7, OFF, TAKEN}) {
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
                        : SimBeamsExit1129Tests.floorCode(false, "Higher Blaze", "Tic Tac Toe"),
                failures -> body(ctx, name, used, failures), () -> {
                    PacketTrace.tap = before;
                    SimPlannerGapsTests.warmWaitTicks = warm;
                    ctx.runOnClient(mc -> {
                        SimBeamsExit1129Tests.puzzles(false);
                        ModUnderTest.set(ModUnderTest.config(CONFIG), "setGrabBlessingChests", false);
                        ModUnderTest.staticCall(SIM_STATE, "setFloorLabel", new Class<?>[]{String.class}, new Object[]{"F7"});
                        ModUnderTest.staticCall(PUZZLES, "clearSolved");
                    });
                });
    }

    private static void body(ClientGameTestContext ctx, String name, Set<BlockPos> used, List<String> failures) {
        boolean solve = SOLVE.equals(name);
        boolean never = F7.equals(name) || OFF.equals(name) || TAKEN.equals(name);
        String[] rooms = solve ? new String[]{"Creeper Beams"} : new String[]{"Tic Tac Toe", "Higher Blaze"};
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
        });
        ctx.waitTicks(20);
        if (!solve) {
            ctx.runOnClient(mc -> {
                for (String room : rooms) {
                    ModUnderTest.staticCall(PUZZLES, "markSolved", new Class<?>[]{String.class}, new Object[]{room});
                }
            });
            ctx.waitTicks(20);
        }
        List<BlockPos> chests = new ArrayList<>();
        for (String room : rooms) {
            chests.add(solve ? null : ctx.computeOnClient(mc -> spot(room)));
        }
        if (!solve) {
            for (int i = 0; i < rooms.length; i++) {
                BlockPos at = chests.get(i);
                boolean up = at != null && ctx.computeOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    return server.submit(() -> {
                        for (int y = 0; y < 60; y++) {
                            if (server.overworld().getBlockState(at.above(y)).is(Blocks.CHEST)) return true;
                        }
                        return false;
                    }).join();
                });
                if (!up) {
                    failures.add("the sim put up no chest in " + rooms[i] + " (" + at + ") - nothing measured");
                    return;
                }
            }
        }
        if (TAKEN.equals(name)) {
            ctx.waitTicks(320); // Higher Blaze's has arrived at the top
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> {
                    for (BlockPos at : chests) {
                        for (int y = 0; y < 60; y++) {
                            if (server.overworld().getBlockState(at.above(y)).is(Blocks.CHEST)) {
                                server.overworld().blockEvent(at.above(y), Blocks.CHEST, 1, 1);
                            }
                        }
                    }
                });
            });
            ctx.waitTicks(10);
        }
        if (UNLOADED.equals(name)) {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig"), "setInteractiveMapEnabled", false);
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.chunkcache.ChunkCacheConfig"), "setEnabled", false);
                mc.options.renderDistance().set(2);
            });
            ctx.waitTicks(100);
        }
        var chain = PacketTrace.tap;
        PacketTrace.tap = p -> {
            if (chain != null) chain.accept(p);
            if (p instanceof ServerboundUseItemOnPacket u) used.add(u.hitResult().getBlockPos().immutable());
        };
        boolean far = UNLOADED.equals(name) && ctx.computeOnClient(mc -> chests.stream()
                .anyMatch(at -> !mc.level.hasChunk(at.getX() >> 4, at.getZ() >> 4)));
        if (UNLOADED.equals(name) && !far) {
            failures.add("both chests' chunks were still loaded at render distance 2 - nothing measured");
        }
        long mark = LogTap.mark();
        if (!Boolean.TRUE.equals(ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(AS, "startAutopilot")))) {
            failures.add("Dungeon Autopilot refused to start");
            return;
        }
        for (int t = 0; t < 3600; t++) {
            ctx.waitTicks(1);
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
        long opened = log.stream().filter(l -> l.contains("Blessing chest: reward chest at") && l.contains("opened (")).count();
        if (opened < rooms.length) {
            failures.add(opened + " chest(s) seen to open, wanted " + rooms.length);
        }
        long clicked = used.stream().filter(p -> ctx.computeOnClient(mc -> mc.level.getBlockState(p).is(Blocks.CHEST)
                || !mc.level.hasChunk(p.getX() >> 4, p.getZ() >> 4))).count();
        if (clicked < rooms.length) {
            failures.add("a use went out on only " + clicked + " chest(s): " + used);
        }
    }

    /** Where the sim puts {@code room}'s chest up (Higher Blaze's rises from there). */
    private static BlockPos spot(String room) {
        Object layout = ModUnderTest.staticCall("com.killer560.hub.livemap.DungeonLayout", "capture");
        int r = SimAcDomeLever1128Tests.roomNamed(layout, room);
        if (r < 0) {
            return null;
        }
        int[] cr = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
        boolean ttt = "Tic Tac Toe".equals(room);
        return cr == null ? null : (BlockPos) ModUnderTest.staticCall("com.killer560.hub.puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class},
                new Object[]{ttt ? 2 : 15, 70, ttt ? 16 : 15, cr});
    }
}
