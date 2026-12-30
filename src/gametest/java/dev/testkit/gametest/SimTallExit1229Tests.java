package dev.testkit.gametest;

import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1229-sim-tallexit-*: out of the top of Supertall (where Auto Routes leaves him) to each of its eight doors, its lever gates
 * opened a second before the trip as a route's levers do, so the floor graph is not warm. Ticks from the ask to the landing.
 * <ul>
 *   <li>-r0, -r90, -r180, -r270: with the Dungeon Breaker, the room at each turn; the two blocks are really dug.</li>
 *   <li>-nobreaker: none in the hotbar, no block dug.</li>
 *   <li>-fallback: a block of the way turns to bedrock on the server once the trip is under way: he still arrives.</li>
 *   <li>-room: into the next room, with the Interactive Map open all the way: what comes after the door is
 *       searched while he falls, and a screen only the client knows of holds no dig.</li>
 * </ul>
 * A door over its limit in which a tick came late is flown again once.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimTallExit1229Tests implements FabricClientGameTest {

    private static final String PREFIX = "1229-sim-tallexit-";
    private static final String CLEAR = "livemap.autoclear.ClearExecutor";
    private static final int[] DOORS = {37, 39, 47, 69, 51, 73, 81, 83};
    private static final int[] ROOMS = {26, 28, 46, 68, 52, 74, 92, 94};
    /** Lever gates 1 to 3 (room-relative boxes) and the stand his route ends on. */
    private static final int[][] GATES = {{42, 73, 29, 43, 81, 33}, {42, 95, 29, 43, 103, 33}, {29, 117, 19, 33, 125, 20}};
    private static final double[] TOP = {48.5, 141.0, 48.5};
    /** The dug blocks: the first of every dug way but one and that one's, then the second ones. */
    private static final int[][] DUG = {{32, 116, 24}, {29, 116, 24}, {31, 94, 33}, {28, 94, 32}};
    private static final int DUG_LIMIT = 17;
    private static final int PLAIN_LIMIT = 20;
    private static final int SLOW = 400;
    /** Two ticks: from here on the ones missed run in a burst, with no time for an answer between them. */
    private static final long STALL_MS = 100;
    /** Doors a case flies again for a stall, at most, each once: one the mod itself causes comes back. */
    private static final int MAX_AGAIN = 2;
    private static volatile long clientTickAt;
    private static volatile long serverTickAt;
    private static volatile long worstGapMs;
    private static boolean hooked;

    private static long gap(long last) {
        long now = System.nanoTime();
        worstGapMs = Math.max(worstGapMs, last == 0 ? 0 : (now - last) / 1_000_000L);
        return now;
    }

    private static void hook() {
        if (!hooked) {
            hooked = true;
            net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(mc -> clientTickAt = gap(clientTickAt));
            net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(sv -> serverTickAt = gap(serverTickAt));
        }
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        AssertionError red = null;
        for (String c : new String[]{"r0", "r90", "r180", "r270", "nobreaker", "fallback", "room"}) {
            String name = PREFIX + c;
            if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
                continue;
            }
            if (!Mod.isCheat()) {
                Scenario.skipped(name, "the Dungeon Breaker way is cheat build only");
                continue;
            }
            try {
                run(ctx, name, c);
            } catch (AssertionError e) {
                red = red == null ? e : red;   // the other turns still run
            }
        }
        if (red != null) {
            throw red;
        }
    }

    private static void run(ClientGameTestContext ctx, String name, String c) {
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> Mod.staticCall("roomsim.RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) Mod.staticCall("roomsim.RoomLibrary", "isReady"), 2400);
        List<String> bad = new ArrayList<>();
        List<String> did = new ArrayList<>();
        try {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimState", "enter",
                    new Class<?>[]{String.class}, new Object[]{"gametest"}));
            String turn = c.startsWith("r") && !c.equals("room") ? c.substring(1) : "0";
            String code = ctx.computeOnClient(mc -> RushFloors1223.code(floor(turn), Map.of(), true));
            SimPlannerGapsTests.buildFloor(ctx, name, code, "F4");
            boolean breaker = !c.equals("nobreaker");
            give(ctx, breaker);
            int total = 0;
            int again = 0;
            ctx.runOnClient(mc -> hook());
            for (int i = 0; i < DOORS.length; i++) {
                List<String> wrong = new ArrayList<>();
                int took = trip(ctx, c, i, breaker, wrong, did);
                if (!wrong.isEmpty() && worstGapMs >= STALL_MS && again < MAX_AGAIN) {
                    again++;
                    did.add("flown again: a tick came " + worstGapMs + " ms after the one before");
                    wrong.clear();
                    took = trip(ctx, c, i, breaker, wrong, did);
                }
                bad.addAll(wrong);
                total += took;
            }
            did.add("total " + total);
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            bad.add("threw: " + t);
        } finally {
            SimMobFloorTests.leave(ctx);
        }
        String detail = (bad.isEmpty() ? "" : String.join("; ", bad) + " | ") + String.join(", ", did);
        String verdict = bad.isEmpty() ? "PASS" : "FAIL";
        System.out.println("[" + name + "] " + verdict + " - " + detail);
        Report.caseStarted(name);
        Report.caseFinished(name, verdict, "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(name);
        if (!bad.isEmpty()) {
            throw new AssertionError(detail);
        }
    }

    private static RushFloors1223.Floor floor(String turn) {
        return new RushFloors1223.Floor(List.of("Entrance|ENTRANCE|?|24", "Banners|NORMAL|?|26", "Hall|NORMAL|?|28",
                "Steps|NORMAL|?|46", "Cages|NORMAL|?|68", "Beams|NORMAL|?|52", "Duncan|NORMAL|?|74", "Red Green|NORMAL|?|92",
                "Perch|NORMAL|?|94", "Supertall|NORMAL|" + turn + "|48,49,50,59,60,61,70,71,72"),
                "25E 37N 39N 47N 69N 51N 73N 81N 83N");
    }

    private static int trip(ClientGameTestContext ctx, String c, int i, boolean breaker, List<String> bad, List<String> did) {
        Vec3 top = ctx.computeOnClient(mc -> real(TOP[0], TOP[1], TOP[2]));
        gates(ctx, Blocks.STONE_BRICKS.defaultBlockState());
        dug(ctx, Blocks.STONE.defaultBlockState());
        onServer(ctx, (level, sp) -> sp.connection.teleport(top.x, top.y, top.z, 0f, 0f));
        ctx.waitTicks(30);
        gates(ctx, Blocks.AIR.defaultBlockState());
        ctx.waitTicks(20);
        boolean room = c.equals("room");
        BlockPos goal = ctx.computeOnClient(mc -> ((BlockPos) Mod.staticCall("livemap.DungeonLayout", room ? "cellCenter" : "doorBlock",
                (room ? ROOMS : DOORS)[i])).below());
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            mc.player.getInventory().setSelectedSlot(0);
            if (room) {
                try {
                    dev.testkit.compat.McCompat.setScreen(mc, (net.minecraft.client.gui.screens.Screen)
                            Mod.cls("livemap.InteractiveMapScreen").getConstructor(boolean.class).newInstance(true));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
                ModUnderTest.staticCall("com.killer560.hub." + CLEAR, "etherPathToTile", new Class<?>[]{BlockPos.class, int.class,
                        Runnable.class}, new Object[]{goal, ROOMS[i], null});   // as a click on the room on the map
            } else {
                Mod.staticCall(CLEAR, "etherPath", goal, null);
            }
        });
        worstGapMs = 0;
        int ticks = SLOW;
        double off = 0;
        for (int t = 1; t <= SLOW; t++) {
            ctx.waitTicks(1);
            if (t == 2 && c.equals("fallback")) {
                dug(ctx, Blocks.BEDROCK.defaultBlockState());
            }
            off = ctx.computeOnClient(mc -> room ? Math.max(Math.abs(mc.player.getX() - goal.getX()), Math.abs(mc.player.getZ() - goal.getZ()))
                    : mc.player.position().distanceTo(Vec3.upFromBottomCenterOf(goal, 1.0)));
            if (off < (room ? 15.5 : 1.6)) {
                ticks = t;
                break;
            }
        }
        long stalled = worstGapMs;
        List<String> log = LogTap.since(mark);
        long digs = log.stream().filter(l -> l.contains("[Path] digging ")).count();
        long warps = log.stream().filter(l -> l.contains("[Path] off the plan")).count();
        String line = String.format(Locale.ROOT, "door %d %s %dt digs %d replans %d worst tick %d ms", DOORS[i], goal.toShortString(),
                ticks, digs, warps, stalled);
        did.add(line);
        System.out.println("[" + PREFIX + c + "] " + line);
        ctx.waitTicks(12);
        boolean mapUp = ctx.computeOnClient(mc -> {
            boolean up = dev.testkit.compat.McCompat.screen(mc) != null;
            Mod.staticCall(CLEAR, "cancel");
            dev.testkit.compat.McCompat.setScreen(mc, null);
            return up;
        });
        if (room && !mapUp) {
            bad.add(line + ": the map closed on the way (nothing tested under it)");
        }
        worstGapMs = stalled;
        if (c.equals("fallback")) {
            if (ticks >= SLOW) {
                bad.add(line + ": never arrived (" + off + " off)");
            }
            if (i == 0 && log.stream().noneMatch(l -> l.contains("cannot be dug"))) {
                bad.add(line + ": the bedrock was never met (nothing tested)");
            }
            return ticks;
        }
        int limit = (breaker ? DUG_LIMIT : PLAIN_LIMIT) + (room ? 2 : 0);
        if (ticks > limit) {
            bad.add(line + ": over " + limit + " ticks");
        }
        if (digs != (breaker ? 2 : 0)) {
            bad.add(line + ": want " + (breaker ? 2 : 0) + " digs");
        }
        return ticks;
    }

    /** Client thread. */
    private static Vec3 real(double x, double y, double z) {
        Object layout = Mod.staticCall("livemap.DungeonLayout", "capture");
        for (int r = 0; r < (Integer) Mod.call(layout, "roomCount"); r++) {
            if ("Supertall".equals(Mod.call(layout, "name", r))) {
                int[] cr = (int[]) Mod.call(layout, "clayRotation", r);
                try {
                    Object frame = Mod.cls("autoroutes.RouteCoords$Frame").getConstructor(String.class, int.class, int.class,
                            int.class).newInstance("Supertall", cr[0], cr[1], cr[2]);
                    return (Vec3) Mod.staticCall("autoroutes.RouteCoords", "toReal", frame, x, y, z);
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
        }
        throw new AssertionError("no Supertall on the map");
    }

    private static void dug(ClientGameTestContext ctx, BlockState state) {
        for (int[] d : DUG) {
            BlockPos b = ctx.computeOnClient(mc -> BlockPos.containing(real(d[0] + 0.5, d[1] + 0.5, d[2] + 0.5)));
            onServer(ctx, (level, sp) -> level.setBlock(b, state, Block.UPDATE_ALL));
        }
    }

    private static void gates(ClientGameTestContext ctx, BlockState state) {
        for (int[] g : GATES) {
            BlockPos a = ctx.computeOnClient(mc -> BlockPos.containing(real(g[0] + 0.5, g[1] + 0.5, g[2] + 0.5)));
            BlockPos b = ctx.computeOnClient(mc -> BlockPos.containing(real(g[3] + 0.5, g[4] + 0.5, g[5] + 0.5)));
            onServer(ctx, (level, sp) -> {
                for (BlockPos p : BlockPos.betweenClosed(a, b)) {
                    level.setBlock(p, state, Block.UPDATE_CLIENTS);
                }
            });
        }
    }

    private static void give(ClientGameTestContext ctx, boolean breaker) {
        onServer(ctx, (level, sp) -> {
            for (int s = 1; s < 9; s++) {
                sp.getInventory().setItem(s, ItemStack.EMPTY);
            }
            sp.getInventory().setItem(3, new ItemStack(net.minecraft.world.item.Items.STICK));
            if (breaker) {
                sp.getInventory().setItem(6, (ItemStack) Mod.staticCall("roomsim.SimItems", "build", "DUNGEONBREAKER"));
            }
        });
        ctx.waitTicks(10);
    }

    private static void onServer(ClientGameTestContext ctx, java.util.function.BiConsumer<ServerLevel, ServerPlayer> act) {
        AtomicReference<Object> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            var me = mc.player.getUUID();
            server.execute(() -> {
                try {
                    ServerPlayer sp = server.getPlayerList().getPlayer(me);
                    act.accept((ServerLevel) sp.level(), sp);
                    done.set(true);
                } catch (Throwable t) {
                    done.set(t);
                }
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
        if (done.get() instanceof Throwable t) {
            throw new AssertionError(t);
        }
    }
}
