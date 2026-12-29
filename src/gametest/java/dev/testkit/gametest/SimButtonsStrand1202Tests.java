package dev.testkit.gametest;

import com.google.gson.JsonObject;
import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 1202-sim-buttons-strand (buttons-strand-1202): his Buttons route ends in the room's upper hall, which its last warps
 * enter through the underside of the floor. Nothing warps back out: 603 cells, 87 stands, closed by logs and floor one
 * block thick at the hall's far end, 8 blocks from where the route ends. Origin called it "a room", opened nothing, and
 * every later trip failed. On that floor, with Buttons turned all four ways, Auto Secret ends a one-node route on that
 * block and must open the hall with the Dungeon Breaker and get to the next room. No room or spot is named in the mod.
 */
public class SimButtonsStrand1202Tests implements FabricClientGameTest {

    static final String NAME = "1202-sim-buttons-strand";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String EXECUTOR = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    private static final String AS = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final List<String> OUT_ROOMS = List.of("Atlas", "Gold", "Scaffolding", "Flags");

    /** The evidence run's floor (ff2 run-001), its sim y offset, and the route's last block off Buttons' center. */
    static final String CODE = "MC2:CxcIRW50cmFuY2UFUGVyY2gOSnVtcGluZyBTa3VsbHMFRmFpcnkFU3RlcHMGTXVzZXVtBlJpdHVhbARDYWdlDE11bHRpY29sb3JlZAVCbG9vZARRdWl6B0J1dHRvbnMITmV3IFRyYXAFQXRsYXMFRmxhZ3MLU2NhZmZvbGRpbmcER29sZAZUZW1wbGUDRGlwCEljZSBQYXRoBkNoYWlucwVTbG90aAtXYXRlciBCb2FyZAACAwEAAAADAQEAAAAEAwEAAAAFAgEAAAAGAgAGAgAGAgQAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAGAgAGAgAGAgABAwAAAAANAQEAAAAMAgAMAgAMAgEAAAAGAgAGAgAGAgAAAAAAAAAAAAAAAAAMAgAMAgAMAgAAAAEAAAAAAAEAAAAXAgAAAAAQAQEAAAAMAgAMAgAMAgAAAAALAQAAAAAHAAEAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAEAAAASAgEAAAAPAgAPAgAPAgAAAAAOAQAOAQAOAQAAAAAIAgAAAAAAAAAPAgAPAgAPAgAAAAAOAQAOAQAOAQAAAAEAAAAUAwEAAAAPAgAPAgAPAgEAAAAOAQAOAQAOAQAAAAAJAgAAAAAAAAEAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAMAAAAWAAEAAAATAAEAAAAVAwAAAAARAwARAwARAwAAAAAKAQ";
    private static final int EVIDENCE_OFF = -109;
    private static final int[] CENTER = {-105, -137};
    private static final int[] END = {-25, 25};

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Secret is cheat build only
            Scenario.skipped(NAME, "Auto Secret is cheat build only");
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> {
            mc.options.renderDistance().set(16);
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", false);
            Object ar = ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig");
            ModUnderTest.set(ar, "setEnabled", true);
            ModUnderTest.set(ar, "setLegitMode", false);
            ModUnderTest.set(ar, "setStartFromStartNodeOnly", true);
            ModUnderTest.call(ar, "setHeight", new Class<?>[]{float.class}, new Object[]{1.0f});
            Object as = ModUnderTest.config("com.killer560.hub.autosecret.AutoSecretConfig");
            ModUnderTest.set(as, "setPuzzleWaitSeconds", 0);
            ModUnderTest.set(as, "setRouteStallSeconds", 10);
            ModUnderTest.set(as, "setInstaClear", false);
            ModUnderTest.set(as, "setIceFillFirst", false);
            ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"});
        });
        List<String> failures = new ArrayList<>();
        try {
            for (int turn = 0; turn < 360; turn += 90) {
                int by = turn;
                String label = "turned " + turn;
                List<String> f = new ArrayList<>();
                try {
                    SimPlannerGapsTests.buildFloor(ctx, NAME, ctx.computeOnClient(mc -> turned(by)));
                    body(ctx, f, turn, label);
                } finally {
                    stopAutoSecret(ctx);
                }
                println(label + ": " + (f.isEmpty() ? "ok" : f.size() + " problem(s)"));
                f.forEach(x -> failures.add(label + ": " + x));
            }
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            stopAutoSecret(ctx);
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

    private static void stopAutoSecret(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> {
            if ((Boolean) ModUnderTest.staticCall(AS, "isRunning")) {
                ModUnderTest.staticCall(AS, "stop", new Class<?>[]{String.class, boolean.class},
                        new Object[]{"scenario over", true});
            }
        });
        ctx.waitTicks(5);
    }

    /** {@link #CODE} with Buttons turned {@code by} degrees further. */
    private static String turned(int by) {
        Object d = ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "decode", new Class<?>[]{String.class},
                new Object[]{CODE});
        String[] names = (String[]) ModUnderTest.call(d, "nameTable", new Class<?>[]{}, new Object[]{});
        int[] cellRoom = (int[]) ModUnderTest.call(d, "cellRoom", new Class<?>[]{}, new Object[]{});
        int[] cellRot = (int[]) ModUnderTest.call(d, "cellRotation", new Class<?>[]{}, new Object[]{});
        for (int i = 0; i < cellRoom.length; i++) {
            if (cellRoom[i] >= 0 && cellRoom[i] < names.length && names[cellRoom[i]].equals("Buttons")) {
                cellRot[i] = (cellRot[i] + by) % 360;
            }
        }
        return (String) ModUnderTest.staticCall("com.killer560.hub.roomsim.MapCode", "encodeDecoded",
                new Class<?>[]{d.getClass()}, new Object[]{d});
    }

    private static void giveItems(ClientGameTestContext ctx) {
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var inv = server.getPlayerList().getPlayer(uuid).getInventory();
                String[] ids = {"ASPECT_OF_THE_VOID", "DUNGEONBREAKER"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall("com.killer560.hub.roomsim.SimItems", "build",
                            new Class<?>[]{String.class}, new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
    }

    private static void body(ClientGameTestContext ctx, List<String> failures, int turn, String label) {
        int off = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(LAYOUT, "simYOffset"));
        int ex = END[0];
        int ez = END[1];
        for (int i = 0; i < turn; i += 90) {
            int x = -ez;
            ez = ex;
            ex = x;
        }
        Vec3 feet = new Vec3(CENTER[0] + ex + 0.5, -29 + off - EVIDENCE_OFF, CENTER[1] + ez + 0.5);
        giveItems(ctx);
        List<SimAutoSecretTests.Room> rooms = ctx.computeOnClient(SimAutoSecretTests::readRooms);
        SimAutoSecretTests.Room buttons = rooms.stream().filter(r -> r.name().equals("Buttons")).findFirst().orElse(null);
        if (buttons == null) {
            failures.add("Buttons is not on the floor: " + rooms);
            return;
        }
        SimAutoSecretTests.Room out = null;
        JsonObject outRoute = null;
        for (String n : OUT_ROOMS) {
            for (SimAutoSecretTests.Room r : rooms) {
                if (outRoute == null && r.name().equals(n) && r.unfound() > 0) {
                    out = r;
                    outRoute = SimAutoSecretTests.routeFor(ctx, r);
                }
            }
        }
        if (outRoute == null) {
            failures.add("no room to go to next: " + rooms);
            return;
        }
        String outName = out.name();
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"),
                "setEnabled", false));
        Map<String, JsonObject> routes = new LinkedHashMap<>();
        routes.put("Buttons", ctx.computeOnClient(mc -> SimAsDomeNoWay1128Tests.nodeAt("Buttons", buttons.id(), feet)));
        routes.put(outName, outRoute);
        SimAutoSecretTests.writeRoutes(ctx, routes);
        if (!SimPlannerGapsTests.place(ctx, feet)) {
            failures.add("could not stand him where the route ends (" + ctx.computeOnClient(mc -> mc.player.position()) + ")");
            return;
        }
        ctx.waitTicks(40);
        long mark = LogTap.mark();
        Boolean started = ctx.computeOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autoroutes.AutoRoutesConfig"), "setEnabled", true);
            return (Boolean) ModUnderTest.staticCall(AS, "start");
        });
        if (!Boolean.TRUE.equals(started)) {
            failures.add("Auto Secret refused to start");
            return;
        }
        int tick = 0;
        int opened = -1;
        String room = "";
        for (; tick < 700; tick++) {
            ctx.waitTicks(1);
            if (opened < 0 && has(mark, "pocket break-out ended - the block at", "is gone")) {
                opened = tick;
            }
            room = ctx.computeOnClient(SimAsDomeNoWay1128Tests::roomAt);
            if (room.equals(outName) || !(Boolean) ctx.computeOnClient(mc -> ModUnderTest.staticCall(AS, "isRunning"))) {
                break;
            }
        }
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoSecret]") || l.contains("[Path] ") || l.contains("Breaker dig")) {
                String p = l.replaceAll("^.*?(\\[AutoSecret\\]|\\[Path\\]|\\[AutoRoutes\\])", "$1");
                println(label + " log: " + (p.length() > 260 ? p.substring(0, 260) + "..." : p));
            }
        }
        println(label + ": RESULT opened at tick " + opened + ", in " + room + " at tick " + tick + " (next room " + outName
                + "), at " + ctx.computeOnClient(mc -> mc.player.position()));
        if (!has(mark, "trip to " + outName + " failed", "no etherwarp path") && !has(mark, "no warp chain out of", "")) {
            failures.add("no trip failed for want of a way out - not a reproduction");
        }
        if (!has(mark, "a closed pocket of", "Dungeon Breaker") || !has(mark, "pocket: dig 1", "")) {
            failures.add("Auto Secret never dug its way out");
        }
        if (opened < 0) {
            failures.add("no wall of the hall was opened");
        }
        if (!room.equals(outName)) {
            failures.add("he never got out of the hall to " + outName + " (ended in " + room + ")");
        }
    }

    private static boolean has(long mark, String a, String b) {
        return LogTap.since(mark).stream().anyMatch(l -> l.contains(a) && l.contains(b));
    }

    private static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
