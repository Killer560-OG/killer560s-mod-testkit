package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

import static dev.testkit.gametest.SimKit.copyDir;

/**
 * <b>1231-sim-hall-green</b>: the sim left a cleared Hall with a white check. On Hypixel a room with no secrets turns green
 * the moment it clears. Hall and King Midas are each loaded alone and cleared by walking in: the state the map paints must
 * be green. A room with secrets stays white until the last one, and Fairy is green with clear-on-entry off too.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimHallGreen1231Tests implements FabricClientGameTest {

    private static final String NAME = "1231-sim-hall-green";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SCORE = "com.killer560.hub.roomsim.SimScore";
    private static final int GREEN = 0;
    private static final int WHITE = 1;

    private static final String SOURCE_ROOMS = ModUnderTest.instanceConfig(
            Machine.roomsConfigDir(),
            "killer560smod-rooms");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (copyDir(SOURCE_ROOMS, "killer560smod-rooms", ".json") < 20 || Scenario.ensureRoomDatabase(ctx) == 0) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);

        List<String> failures = new ArrayList<>();
        boolean entryBefore = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(MOBS, "isClearRoomsOnEntry"));
        try {
            clearOnEntry(ctx, true);
            for (String room : new String[]{"Hall", "King Midas"}) {
                load(ctx, room);
                int state = awaitState(ctx, room);
                check(failures, room + " (" + secrets(ctx, room) + " secrets) cleared", GREEN, state);
            }
            String with = null;
            for (String room : new String[]{"Pipes", "Gravel", "Overgrown", "Scaffolding", "Granite"}) {
                if (secrets(ctx, room) >= 2) {
                    with = room;
                    break;
                }
            }
            if (with == null) {
                failures.add("setup: no room with two secrets in the database");
            } else {
                load(ctx, with);
                int n = secrets(ctx, with);
                check(failures, with + " cleared with " + n + " secrets to find", WHITE, awaitState(ctx, with));
                credit(ctx, with, n - 1);
                check(failures, with + " with one secret left", WHITE, state(ctx, with));
                credit(ctx, with, 1);
                check(failures, with + " with its last secret found", GREEN, state(ctx, with));
            }
            clearOnEntry(ctx, false);
            load(ctx, "Fairy");
            ctx.runOnClient(mc -> ModUnderTest.staticCall(MOBS, "countGivenRoom",
                    new Class<?>[]{double.class, double.class}, new Object[]{mc.player.getX(), mc.player.getZ()}));
            check(failures, "Fairy entered with clear-on-entry off", GREEN, state(ctx, "Fairy"));
        } finally {
            clearOnEntry(ctx, entryBefore);
            SimCryptWaypointTests.teardown(ctx);
        }
        if (!failures.isEmpty()) {
            throw new AssertionError(String.join("; ", failures));
        }
        System.out.println("[" + NAME + "] PASS - secret-less rooms turn green at once, others with their last secret");
    }

    private static void check(List<String> failures, String what, int want, int got) {
        System.out.println("[" + NAME + "] " + what + ": map state " + got + " (want " + want + ")");
        if (got != want) {
            failures.add(what + " is painted " + got + ", not " + want);
        }
    }

    private static void clearOnEntry(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{on}));
    }

    private static void load(ClientGameTestContext ctx, String room) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "buildSingleRoom",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, room})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
    }

    /** The painted state once the room has one, -1 if it never does. */
    private static int awaitState(ClientGameTestContext ctx, String room) {
        for (int t = 0; t < 600 && state(ctx, room) < 0; t++) {
            ctx.waitTicks(1);
        }
        return state(ctx, room);
    }

    private static int state(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(STATE, "stateFor",
                new Class<?>[]{String.class}, new Object[]{room}));
    }

    private static int secrets(ClientGameTestContext ctx, String room) {
        return ctx.computeOnClient(mc -> {
            Object entry = ModUnderTest.staticCall("com.killer560.hub.roomdatabase.RoomDatabase", "lookupByName",
                    new Class<?>[]{String.class}, new Object[]{room});
            try {
                return entry == null ? -1 : entry.getClass().getField("secrets").getInt(entry);
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
    }

    private static void credit(ClientGameTestContext ctx, String room, int n) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SCORE, "creditRoomSecrets",
                new Class<?>[]{String.class, int.class}, new Object[]{room, n}));
    }
}
