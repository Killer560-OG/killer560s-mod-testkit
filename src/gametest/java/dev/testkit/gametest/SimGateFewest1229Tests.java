package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ac-gatefirst-1225: a trip through the shut Entrance gate is planned room by room (the floor graph reads the gate shut),
 * often with more warps than the opened gate needs. While it waits it is searched again with the gate read as air.
 *
 * <p>1229-sim-gatefirst: a seeded F7 floor held before its run. Every room is pressed on the Interactive Map in turn and the
 * warps planned compared with the warps queued a moment later. The room with the largest saving is pressed
 * again and the countdown let run out. Pass: at least one room lost a warp or more; that trip sends exactly as many
 * use_items as are queued, the first on the tick the client sees the gate open or the next, and ends in the room.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimGateFewest1229Tests implements FabricClientGameTest {

    private static final String NAME = "1229-sim-gatefirst";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_RUN = "com.killer560.hub.roomsim.SimRun";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String CLEAR_UTILS = "com.killer560.hub.livemap.autoclear.AutoClearUtils";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final long[] SEEDS = {12020138L, 12020527L};
    private static final Pattern PLANNED = Pattern.compile("planned (\\d+) warp\\(s\\) through the shut entrance gate");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (!Mod.isCheat()) {
            Scenario.skipped(NAME, "legit jar: no Interactive Map");
            return;
        }
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        String verdict = "no floor tried";
        boolean pass = false;
        try {
            ctx.runOnClient(mc -> {
                ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                        "setAutoPuzzlesMasterEnabled", false);
                Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
                ModUnderTest.set(map, "setEnabled", true);
                ModUnderTest.set(map, "setInteractiveMapEnabled", true);
                mc.options.renderDistance().set(16);
            });
            build(ctx);
            List<BlockPos> gate = ctx.computeOnClient(SimPrerunTripTests::gateBlocks);
            if (ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_RUN, "hasStarted")) || gate.isEmpty()) {
                verdict = "premise: the run already started or no gate blocks";
            } else {
                List<int[]> rooms = ctx.computeOnClient(SimGateFewest1229Tests::rooms);
                int planned = 0;
                int plannedSum = 0;
                int queuedSum = 0;
                StringBuilder per = new StringBuilder();
                String sum = "";
                // The first room whose held trip lost 3 warps or more is flown at once; the others are canceled.
                for (int[] room : rooms) {
                    int[] r = pressHeld(ctx, room);
                    if (r == null) {
                        continue;
                    }
                    planned++;
                    plannedSum += r[0];
                    queuedSum += r[1];
                    per.append(' ').append(room[1]).append(':').append(r[0]).append("->").append(r[1]);
                    sum = planned + " trips held, " + plannedSum + " warps planned, " + queuedSum + " queued (room:"
                            + " planned->queued" + per + ")";
                    if (r[0] - r[1] >= 3) {
                        verdict = fly(ctx, room, r, gate, sum);
                        pass = verdict.startsWith("OK ");
                        break;
                    }
                    ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
                    ctx.waitTicks(5);
                    ctx.runOnClient(SimPrerunTripTests::rearm);
                }
                System.out.println("[" + NAME + "] " + sum);
                if (!verdict.startsWith("OK ") && !verdict.startsWith("room ")) {
                    verdict = "no room's trip lost 3 warps or more while held: " + sum;
                }
            }
        } catch (Throwable t) {
            t.printStackTrace(System.out);
            verdict = "scenario threw: " + t;
        } finally {
            ctx.runOnClient(mc -> {
                PacketTrace.stop();
                mc.options.renderDistance().set(renderBefore);
                ModUnderTest.staticCall(SIM_STATE, "leave");
            });
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2400);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen, 2400);
        }
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + verdict);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", verdict, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(verdict);
        }
    }

    private static void build(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            ((java.util.Random) Mod.field("roomsim.SimFloorGen", "RNG")).setSeed(SEEDS[0]);
            ((java.util.Map<?, ?>) Mod.field("roomsim.SimFloorLayout", "RECENT")).clear();
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate",
                    new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 3});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.runOnClient(mc -> {
            ModUnderTest.staticCall(SIM_RUN, "reset");
            SimPrerunTripTests.rearm(mc);
        });
        for (int i = 0; i < 2400 && !ctx.computeOnClient(mc -> McCompat.screen(mc) == null && mc.player != null
                && mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir()); i++) {
            ctx.waitTicks(1);
            if (i % 20 == 0) {
                ctx.runOnClient(SimPrerunTripTests::rearm);
            }
        }
        SimPrerunTripTests.giveAotv(ctx);
        for (int i = 0; i < 200; i++) {    // the floor graph warms; the run stays held
            ctx.waitTicks(1);
            if (i % 20 == 0) {
                ctx.runOnClient(SimPrerunTripTests::rearm);
            }
        }
    }

    /** {tile, room} of every room but the one he stands in and Blood. */
    private static List<int[]> rooms(Minecraft mc) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int here = (Integer) ModUnderTest.call(layout, "currentRoom", new Class<?>[]{}, new Object[]{});
        java.util.Set<Integer> seen = new java.util.LinkedHashSet<>();
        for (int idx = 0; idx < 121; idx++) {
            if (idx % 11 % 2 == 0 && idx / 11 % 2 == 0) {
                seen.add((Integer) ModUnderTest.call(layout, "roomOfCell", new Class<?>[]{int.class}, new Object[]{idx}));
            }
        }
        List<int[]> out = new ArrayList<>();
        for (int room : seen) {
            if (room < 0 || room == here || "Blood".equalsIgnoreCase((String) ModUnderTest.call(layout, "name",
                    new Class<?>[]{int.class}, new Object[]{room}))) {
                continue;
            }
            int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
            out.add(new int[]{tiles[0], room});
        }
        return out;
    }

    private static boolean press(Minecraft mc, int[] room) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        return (Boolean) ModUnderTest.staticCall(CLEAR_UTILS, "pathToRoom",
                new Class<?>[]{layout.getClass(), int.class, int.class, int.class},
                new Object[]{layout, room[1], room[0], 0});
    }

    private static int queued(Minecraft mc) {
        List<?> nodes = (List<?>) Mod.field(EXECUTOR, "nodes");
        return nodes == null ? 0 : nodes.size();
    }

    /** Press while the run is held: {warps planned, warps queued 40 ticks on}, or null when nothing was planned through the gate. */
    private static int[] pressHeld(ClientGameTestContext ctx, int[] room) {
        long mark = LogTap.mark();
        ctx.runOnClient(SimPrerunTripTests::rearm);
        if (!ctx.computeOnClient(mc -> press(mc, room))) {
            return null;
        }
        int planned = -1;
        for (int t = 1; t <= 100 && planned < 0; t++) {
            ctx.waitTick();
            for (String line : LogTap.since(mark)) {
                Matcher m = PLANNED.matcher(line);
                if (m.find()) {
                    planned = Integer.parseInt(m.group(1));
                }
            }
        }
        if (planned < 0) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            return null;
        }
        for (int t = 1; t <= 40; t++) {
            ctx.waitTick();
            if (t % 20 == 0) {
                ctx.runOnClient(SimPrerunTripTests::rearm);
            }
        }
        return new int[]{planned, ctx.computeOnClient(SimGateFewest1229Tests::queued)};
    }

    private static String fly(ClientGameTestContext ctx, int[] room, int[] r, List<BlockPos> gate, String sum) {
        ctx.runOnClient(mc -> PacketTrace.start());
        int gateAirTick = -1;
        int firstUseTick = -1;
        // The held trip may still shorten after pressHeld read it: count what is queued as the gate opens.
        int q = r[1];
        for (int t = 1; t <= 600; t++) {
            ctx.waitTick();
            boolean air = ctx.computeOnClient(mc -> gate.stream().allMatch(p -> mc.level.getBlockState(p).isAir()));
            if (!air) {
                q = ctx.computeOnClient(SimGateFewest1229Tests::queued);
            }
            if (air && gateAirTick < 0) {
                gateAirTick = t;
            }
            if (firstUseTick < 0 && ctx.computeOnClient(mc -> PacketTrace.sent("use_item")) > 0) {
                firstUseTick = t;
            }
            if (firstUseTick > 0 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isBusy"))) {
                break;
            }
        }
        ctx.waitTicks(10);
        int uses = ctx.computeOnClient(mc -> PacketTrace.sent("use_item"));
        ctx.runOnClient(mc -> PacketTrace.stop());
        int here = ctx.computeOnClient(mc -> (Integer) ModUnderTest.call(ModUnderTest.staticCall(LAYOUT, "capture"),
                "currentRoom", new Class<?>[]{}, new Object[]{}));
        int lag = firstUseTick < 0 || gateAirTick < 0 ? -99 : firstUseTick - gateAirTick;
        boolean ok = uses == q && q <= r[1] && lag >= 0 && lag <= 1 && here == room[1];
        return (ok ? "OK " : "") + "room " + room[1] + ": " + r[0] + " warps planned, " + r[1] + " queued, " + q + " at the gate, " + uses
                + " use_item sent, the first " + lag + " tick(s) after the gate was air, ended in room " + here + "; " + sum;
    }
}
