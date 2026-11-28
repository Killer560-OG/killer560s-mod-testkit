package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * reledger-fixes-b-1128 item 7 (his 11-27 11:18 PM run, Dome, 47 ticks): he stood on the Dome's top
 * (-80.5, 77, -67.5), where the only way out is the door the room's lever drops. The trip planned before the lever
 * failed (rightly), and the trips planned 5 and 17 ticks AFTER the lever flipped still found "no way out"; only a path
 * worked out some 35 ticks after it flew. Here: the same floor cell and rotation, the same block, a room click before
 * the lever (must find no way: that is the reproduction), the lever, then a room click 3 ticks after the door's blocks
 * are gone on the client - it must fly at once.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcDomeLever1128Tests implements FabricClientGameTest {

    static final String NAME = "1128-sim-ac-dome-lever";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String CLEAR_UTILS = "com.killer560.hub.livemap.autoclear.AutoClearUtils";
    private static final String LEVERS = "com.killer560.hub.roomsim.SimRoomLevers";
    private static final int GRID = 11;
    private static final int OUT_TILE = 8 * GRID + 8;
    private static final String OUT_ROOM = "Long Hall";
    /** Ticks after the door's blocks are gone that the room click is pressed. */
    private static final int AFTER_DOOR_TICKS = 3;

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only: its floor graph never warms on a legit jar
            Scenario.skipped(NAME, "Auto Clear is cheat build only");
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            String code = ctx.computeOnClient(mc -> floorCode());
            println("floor code " + code);
            SimPlannerGapsTests.buildFloor(ctx, NAME, code);
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXECUTOR, "cancel"));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (failures.isEmpty()) {
            System.out.println("[" + NAME + "] PASS");
        } else {
            System.out.println("[" + NAME + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** His floor around the Dome (tile 6,8, database rotation 270), with a room through its east door. */
    private static String floorCode() {
        // 1127-sim-imap-nook's floor (big enough for the floor graph to warm), plus the Dome west of Long Hall.
        String[] names = {"Entrance", "Pirate", "Beams", "Dueces", "Fairy", OUT_ROOM, "Dome"};
        int cells = GRID * GRID;
        int[] room = new int[cells];
        int[] door = new int[cells];
        int[] rot = new int[cells];
        java.util.Arrays.fill(room, -1);
        int[][] rooms = {{10, 8, 0}, {8, 4, 1}, {9, 4, 1}, {10, 4, 1}, {10, 5, 1}, {10, 6, 1}, {8, 6, 2}, {6, 6, 3},
                {4, 6, 4}, {8, 8, 5}, {6, 8, 6}};
        for (int[] r : rooms) {
            room[r[1] * GRID + r[0]] = r[2];
        }
        int pirateRot = Math.floorMod(180 - captureRotation("Pirate"), 360);
        for (int[] r : rooms) {
            rot[r[1] * GRID + r[0]] = r[2] == 1 ? pirateRot : 0;
        }
        rot[8 * GRID + 6] = Math.floorMod(270 - captureRotation("Dome"), 360);
        door[7 * GRID + 10] = 4;
        door[6 * GRID + 9] = 1;
        door[6 * GRID + 7] = 1;
        door[6 * GRID + 5] = 1;
        door[7 * GRID + 8] = 1;
        door[8 * GRID + 7] = 1;
        try {
            Class<?> dec = Class.forName("com.killer560.hub.roomsim.MapCode$Decoded");
            Object d = dec.getConstructors()[0].newInstance(names, room, door, rot);
            return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                    new Class<?>[]{dec}, new Object[]{d});
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        String clay = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = roomNamed(layout, "Dome");
            if (r < 0) {
                return "not on the map";
            }
            int[] c = (int[]) ModUnderTest.call(layout, "clayRotation", new Class<?>[]{int.class}, new Object[]{r});
            return c == null ? "no clay" : c[0] + "," + c[1] + " rotation " + c[2];
        });
        BlockPos lever = ctx.computeOnClient(mc -> captured(22, 75, 7));
        BlockPos doorBlock = ctx.computeOnClient(mc -> captured(21, 79, 5));
        println("sim y offset " + off + "; Dome at clay " + clay + " (his floor: -104,-42 rotation 270); lever " + lever
                + " (his: -83, 75, -66), a door block " + doorBlock);
        if (!"-104,-42 rotation 270".equals(clay) || lever == null || doorBlock == null) {
            failures.add("Dome is at clay " + clay + ", lever " + lever + " - not a reproduction");
            return;
        }
        Vec3 feet = new Vec3(-80.5, 77.0 + off, -67.5);
        ctx.waitTicks(100);   // the floor graph's warm-up
        if (!SimPlannerGapsTests.place(ctx, feet)) {
            failures.add("could not put him on the Dome's top (" + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        boolean solidBefore = ctx.computeOnClient(mc -> !mc.level.getBlockState(doorBlock).isAir());
        int[] before = press(ctx, "before the lever", feet);
        println("before the lever: door block solid " + solidBefore + ", " + before[0] + " run line(s), " + before[1]
                + " 'Failed' line(s), traveled " + before[2] + " block(s)");
        if (!solidBefore || before[0] > 0 || before[2] >= 10) {
            failures.add("there is a way off the Dome's top before the lever (door solid " + solidBefore + ", "
                    + before[0] + " run line(s)) - not a reproduction");
            return;
        }
        if (!SimPlannerGapsTests.place(ctx, feet)) {
            failures.add("could not put him back on the Dome's top");
            return;
        }
        String click = ctx.computeOnClient(mc -> {
            Vec3 eye = mc.player.getEyePosition();
            var shape = mc.level.getBlockState(lever).getShape(mc.level, lever);
            if (shape.isEmpty()) {
                return "no lever block at " + lever + ": " + mc.level.getBlockState(lever);
            }
            Vec3 center = shape.bounds().getCenter().add(lever.getX(), lever.getY(), lever.getZ());
            Vec3 dir = center.subtract(eye).normalize();
            BlockHitResult hit = shape.clip(eye, eye.add(dir.scale(eye.distanceTo(center) + 1.5)), lever);
            if (hit == null) {
                return "no surface hit";
            }
            mc.gameMode.useItemOn(mc.player, InteractionHand.MAIN_HAND, hit);
            return String.format(Locale.US, "ok, %.2f from his eye", eye.distanceTo(center));
        });
        println("lever click: " + click);
        if (!click.startsWith("ok")) {
            failures.add("the lever click did not go: " + click);
            return;
        }
        int doorTicks = 0;
        while (doorTicks < 60 && ctx.computeOnClient(mc -> !mc.level.getBlockState(doorBlock).isAir())) {
            ctx.waitTicks(1);
            doorTicks++;
        }
        if (doorTicks >= 60) {
            failures.add("the lever did not drop the door in 60 ticks - the feature under test never had its chance");
            return;
        }
        ctx.waitTicks(AFTER_DOOR_TICKS);
        int flewAfter = -1;
        int firstFailed = 0;
        for (int waited = AFTER_DOOR_TICKS; waited <= 120; ) {
            int[] r = press(ctx, "after the lever (+" + waited + " ticks)", feet);
            if (r[0] > 0 && r[2] >= 10) {
                flewAfter = waited;
                break;
            }
            if (waited == AFTER_DOOR_TICKS) {
                firstFailed = r[1];
            }
            waited += r[3] + 2;
            ctx.waitTicks(2);
        }
        String endRoom = ctx.computeOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int r = (Integer) ModUnderTest.call(layout, "roomAtWorld", new Class<?>[]{double.class, double.class},
                    new Object[]{mc.player.getX(), mc.player.getZ()});
            return r < 0 ? "no room" : (String) ModUnderTest.call(layout, "name", new Class<?>[]{int.class},
                    new Object[]{r});
        });
        println("RESULT door gone " + doorTicks + " tick(s) after the click; first trip that flew was pressed "
                + flewAfter + " tick(s) after the door went (-1 = none in 120); the press at +" + AFTER_DOOR_TICKS
                + " logged " + firstFailed + " 'Failed' line(s); ended in " + endRoom);
        if (flewAfter != AFTER_DOOR_TICKS) {
            failures.add("the room click " + AFTER_DOOR_TICKS + " tick(s) after the door dropped found no way out ("
                    + (flewAfter < 0 ? "and none in 120 ticks" : "the first that flew was pressed " + flewAfter
                    + " tick(s) after") + ")");
        }
        if (flewAfter >= 0 && !OUT_ROOM.equals(endRoom)) {
            failures.add("the trip ended in " + endRoom + ", not " + OUT_ROOM);
        }
    }

    private static int captureRotation(String name) {
        Object r = ModUnderTest.staticCall(ROOM_LIBRARY, "get", new Class<?>[]{String.class}, new Object[]{name});
        return (Integer) ModUnderTest.staticCall("com.killer560.hub.roomsim.RoomCaptureRotation", "of",
                new Class<?>[]{r.getClass()}, new Object[]{r});
    }

    private static BlockPos captured(int x, int y, int z) {
        return (BlockPos) ModUnderTest.staticCall(LEVERS, "capturedWorld",
                new Class<?>[]{String.class, int.class, int.class, int.class}, new Object[]{"Dome", x, y, z});
    }

    private static int roomNamed(Object layout, String name) {
        int n = (Integer) ModUnderTest.call(layout, "roomCount", new Class<?>[]{}, new Object[]{});
        for (int r = 0; r < n; r++) {
            if (name.equals(ModUnderTest.call(layout, "name", new Class<?>[]{int.class}, new Object[]{r}))) {
                return r;
            }
        }
        return -1;
    }

    /** One room click on the room through the door: {run lines, Failed lines, blocks traveled, ticks it took}. */
    private static int[] press(ClientGameTestContext ctx, String label, Vec3 feet) {
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            Object ok = ModUnderTest.staticCall(CLEAR_UTILS, "pathToRoom",
                    new Class<?>[]{layout.getClass(), int.class, int.class, int.class},
                    new Object[]{layout, roomNamed(layout, OUT_ROOM), OUT_TILE, 0});
            if (!Boolean.TRUE.equals(ok)) {
                System.out.println("[" + NAME + "] pathToRoom refused the click (" + label + ")");
            }
        });
        boolean busySeen = false;
        int ticks = 0;
        for (; ticks < 300; ticks++) {
            ctx.waitTicks(1);
            boolean busy = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXECUTOR, "isBusy"));
            busySeen |= busy;
            if (busySeen && !busy || !busySeen && ticks >= 15) {
                break;
            }
        }
        int running = 0;
        int failed = 0;
        for (String l : LogTap.since(mark)) {
            failed += l.contains("[Interactive Map] Failed") || l.contains("not trying room by room") ? 1 : 0;
            running += l.contains("[Path] running ") ? 1 : 0;
            if (l.contains("[Path]") || l.contains("[Interactive Map]")) {
                String p = l.replaceAll("^.*?\\[(Path|Interactive Map)\\]", "[$1]");
                println("    " + label + " log: " + (p.length() > 300 ? p.substring(0, 300) + "..." : p));
            }
        }
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        return new int[]{running, failed, (int) feet.distanceTo(end), ticks + 1};
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
