package dev.testkit.gametest;

import dev.testkit.harness.PacketWatch;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

/**
 * mines-instant-giveup-1224: a room Auto Secret handed to Auto Clear that nothing can reach from here (he is walled in) is a
 * failed trip, tried again from elsewhere, not a room that is done for the run; the same refused trip is not sent four times.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimClearNoChain1224Tests implements FabricClientGameTest {
    private static final String NAME = "1224-sim-clear-nochain";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String SECRET = "com.killer560.hub.autosecret.AutoSecretFeature";
    private static final String SECRET_CONFIG = "com.killer560.hub.autosecret.AutoSecretConfig";
    private static final String ROUTES_CONFIG = "com.killer560.hub.autoroutes.AutoRoutesConfig";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";

    private final List<String> problems = new ArrayList<>();

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        ctx.waitTicks(40);
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        try {
            body(ctx);
        } catch (Throwable t) {
            problems.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> {
                mc.options.renderDistance().set(renderBefore);
                try {
                    ModUnderTest.staticCall(SECRET, "stop", new Class<?>[]{String.class, boolean.class},
                            new Object[]{"test over", true});
                    ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false);
                    ModUnderTest.set(ModUnderTest.config(ROUTES_CONFIG), "setEnabled", false);
                } catch (Throwable ignored) {
                    // cleanup never replaces a verdict
                }
            });
            SimKeyDoorTests.leave(ctx);
        }
        boolean pass = problems.isEmpty();
        String detail = pass ? "refused clear kept for later, no repeat of a refused trip" : String.join("; ", problems);
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + detail);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", detail, List.of(), List.of());
        SuiteVerdict.finished(NAME);
        if (!pass) {
            throw new AssertionError(detail);
        }
    }

    private static Object secretField(String name) {
        try {
            var f = Class.forName(SECRET).getDeclaredField(name);
            f.setAccessible(true);
            return f.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void setSecretField(String name, Object value) {
        try {
            var f = Class.forName(SECRET).getDeclaredField(name);
            f.setAccessible(true);
            f.set(null, value);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private void body(ClientGameTestContext ctx) {
        long seed = 4224L;
        ctx.runOnClient(mc -> {
            // The floor also depends on the rooms of the floors before it: emptied, the seed alone makes it.
            ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRecencyStore", "ensureLoaded");
            ((java.util.Map<?, ?>) dev.testkit.gametest.mod.Mod.field("roomsim.SimFloorLayout", "RECENT")).clear();
            try {
                var f = Class.forName(FLOOR_GEN).getDeclaredField("RNG");
                f.setAccessible(true);
                ((java.util.Random) f.get(null)).setSeed(seed);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
        System.out.println("[" + NAME + "] floor seed " + seed);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class}, new Object[]{"gametest"}));
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class, int.class},
                    new Object[]{mc, floor, 3, 4});
        }));
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> dev.testkit.compat.McCompat.screen(mc) == null, 1200);
        ctx.waitFor(mc -> mc.player.onGround() && !mc.level.getBlockState(mc.player.blockPosition().below()).isAir(), 2400);
        ctx.waitTicks(40);

        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.livemap.HeldMap", "resetSimVisits"));
        // The floor graph warm, so its "no way" is a proof.
        ctx.waitTicks(200);
        // Walled in with stone (feet and head cells free): no warp has anywhere to start, so no trip can reach the room.
        AtomicReference<Boolean> walled = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            BlockPos wallAt = mc.player.blockPosition();
            server.execute(() -> {
                var level = server.overworld();
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        for (int dy = -1; dy <= 3; dy++) {
                            boolean cell = dx == 0 && dz == 0 && (dy == 0 || dy == 1);
                            if (!cell) {
                                level.setBlock(wallAt.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                            }
                        }
                    }
                }
                walled.set(true);
            });
        });
        ctx.waitFor(mc -> walled.get() != null, 100);
        ctx.waitTicks(20);
        AtomicReference<String> target = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true);
            ModUnderTest.set(ModUnderTest.config(SECRET_CONFIG), "setAutoClearRooms", true);
        });
        long mark = LogTap.mark();
        // Auto Secret running, its pick a clear of a mob room, handed to Auto Clear as goClear does.
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config(ROUTES_CONFIG), "setEnabled", true);
            if (!Boolean.TRUE.equals(ModUnderTest.staticCall(SECRET, "start", new Class<?>[0], new Object[0]))) {
                problems.add("premise: Auto Secret refused to start");
                return;
            }
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int here = (Integer) SimKeyDoorTests.inv(layout, "currentRoom");
            int rooms = (Integer) SimKeyDoorTests.inv(layout, "roomCount");
            for (int r = 0; r < rooms; r++) {
                if (r == here || !(Boolean) ModUnderTest.staticCall(AUTO, "isMobRoom",
                        new Class<?>[]{layout.getClass(), int.class}, new Object[]{layout, r})) {
                    continue;
                }
                String name = (String) SimKeyDoorTests.inv(layout, "name", r);
                setSecretField("target", name);
                setSecretField("targetRoomId", r);
                @SuppressWarnings("unchecked")
                java.util.Set<String> done = (java.util.Set<String>) secretField("clearsDone");
                done.add(name);
                setSecretField("phase", ModUnderTest.enumValue(SECRET + "$Phase", "AUTO_CLEAR"));
                ModUnderTest.staticCall(SECRET, "startClear", new Class<?>[]{String.class}, new Object[]{name});
                target.set(name);
                break;
            }
        });
        String room = target.get();
        if (room == null) {
            problems.add("premise: no mob room on the floor");
            return;
        }
        String gave = "Auto Clear gave up on " + room + ": no etherwarp path";
        for (int t = 0; t < 600 && LogTap.since(mark).stream().noneMatch(l -> l.contains(gave)); t += 2) {
            ctx.waitTicks(2);
        }
        ctx.waitTicks(10);
        List<String> log = LogTap.since(mark);
        int shown = 0;
        for (String l : log) {
            if ((l.contains("[AutoClear]") || l.contains("[Path]") || l.contains("[AutoSecret]")) && shown++ < 40) {
                System.out.println("[" + NAME + "] log: " + l);
            }
        }
        int at = -1;
        for (int i = 0; i < log.size() && at < 0; i++) {
            at = log.get(i).contains(gave) ? i : -1;
        }
        if (at < 0) {
            problems.add("Auto Clear never gave " + room + " up for no path (nothing tested)");
            return;
        }
        // Behind a shut blood door the trip goes to the door of the room with its key instead.
        long tileTries = log.subList(0, at).stream().filter(l -> l.contains("[AutoClear] trip etherwarp to " + room + " failed (")
                || l.contains("[AutoClear] trip etherwarp to ") && l.contains("'s door (walking in from there) failed (")).count();
        if (tileTries < 1 || tileTries > 2) {
            problems.add("the same refused trip to " + room + " went out " + tileTries + " time(s) (1..2 wanted)");
        }
        if (log.subList(at, log.size()).stream().noneMatch(l -> l.contains("[AutoSecret] trip to " + room + " failed (no etherwarp path)"))) {
            problems.add("the refused clear of " + room + " was not treated as a failed trip (done for the run)");
        }
        List<String> after = LogTap.since(mark);
        boolean again = after.subList(at, after.size()).stream().anyMatch(l -> l.contains("handing " + room + " to Auto Clear"));
        ctx.runOnClient(mc -> {
            if (!again && ((java.util.Set<?>) secretField("clearsDone")).contains(room)) {
                problems.add(room + " is still marked done after its refused clear");
            }
        });
        // Given up for another reason: closed while he stands here, open again from another room, once.
        long mark2 = LogTap.mark();
        ctx.runOnClient(mc -> {
            // A fresh run, so nothing depends on how far the first half's run had got by now.
            ModUnderTest.staticCall(SECRET, "stop", new Class<?>[]{String.class, boolean.class},
                    new Object[]{"a fresh run", true});
            ModUnderTest.staticCall(SECRET, "start");
            // The decision that picks a clear records the room he stands in; this drives startClear without one.
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            setSecretField("lastRoomName", SimKeyDoorTests.inv(layout, "name",
                    SimKeyDoorTests.inv(layout, "currentRoom")));
            @SuppressWarnings("unchecked")
            java.util.Set<String> done = (java.util.Set<String>) secretField("clearsDone");
            done.add(room);
            setSecretField("target", room);
            setSecretField("phase", ModUnderTest.enumValue(SECRET + "$Phase", "AUTO_CLEAR"));
            ModUnderTest.staticCall(SECRET, "startClear", new Class<?>[]{String.class}, new Object[]{room});
            ModUnderTest.staticCall(AUTO, "giveUpRoom", new Class<?>[]{String.class}, new Object[]{"test give-up"});
        });
        ctx.waitTicks(2);
        ctx.runOnClient(mc -> {
            @SuppressWarnings("unchecked")
            java.util.Map<String, String> waiting = (java.util.Map<String, String>) secretField("clearsToReopen");
            if (!waiting.containsKey(room)) {
                problems.add("a given-up clear of " + room + " is not waiting to be opened again");
                return;
            }
            ModUnderTest.staticCall(SECRET, "decide", new Class<?>[]{Minecraft.class}, new Object[]{mc});
            if (LogTap.since(mark2).stream().anyMatch(l -> l.contains("open again after Auto Clear gave it up"))) {
                problems.add(room + " was opened again from the same spot");
            }
            waiting.put(room, "another room");
            ModUnderTest.staticCall(SECRET, "decide", new Class<?>[]{Minecraft.class}, new Object[]{mc});
            if (LogTap.since(mark2).stream().noneMatch(l -> l.contains(room + ": open again after Auto Clear gave it up"))) {
                problems.add(room + " was not opened again from elsewhere");
            }
        });
    }
}
