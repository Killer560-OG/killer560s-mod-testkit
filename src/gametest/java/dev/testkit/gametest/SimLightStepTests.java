package dev.testkit.gametest;

import dev.testkit.compat.McCompat;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.minecraft.client.Minecraft;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 1202-sim-light-step: the sim's All Rooms stepped as fast as the game allows (simlight-1202, killer560's freeze of
 * 2026-12-02: an NPE in the light engine while he pressed /next every second, and a server that then never stopped).
 *
 * <p>Pass 1 and 2: 45 /next steps each, the next one the tick the last build lets him. Pass 3: the twelve biggest rooms,
 * four times round (their light work outlives a tick). After each pass the world is left and must close.
 *
 * <p>The crash is a race, so its CAUSE is asserted too: no chunk holding blocks of the room being built may unload
 * while the build seals or lights it. An unload sends the light engine an "all sections empty" ahead of the light work
 * queued for that chunk.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimLightStepTests implements FabricClientGameTest {

    private static final String NAME = "1202-sim-light-step";
    private static final String SIM = "com.killer560.hub.roomsim.";
    private static final int STEPS = 45;

    private static final AtomicInteger UNLOADED = new AtomicInteger();
    /** Vanilla's own "Caught exception in thread" lines (LogTap keeps only the mod's loggers and chat). */
    private static final List<String> WORKER_ERRORS = new CopyOnWriteArrayList<>();

    private static String firstBlock(net.minecraft.world.level.chunk.LevelChunk chunk) {
        var sections = chunk.getSections();
        for (int i = 0; i < sections.length; i++) {
            for (int j = 0; !sections[i].hasOnlyAir() && j < 4096; j++) {
                var s = sections[i].getBlockState(j & 15, j >> 8, j >> 4 & 15);
                if (!s.isAir()) return s.getBlock() + " y " + ((chunk.getSectionYFromSectionIndex(i) << 4) + (j >> 8));
            }
        }
        return "none";
    }

    private static void tapWorkerErrors() {
        var tap = new AbstractAppender("simlight-tap", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                String msg = event.getMessage() == null ? "" : event.getMessage().getFormattedMessage();
                if (event.getThrown() != null && (msg.startsWith("Caught exception in thread")
                        || String.valueOf(event.getThrown()).contains("DataLayer"))) {
                    WORKER_ERRORS.add(msg + ": " + event.getThrown());
                }
            }
        };
        tap.start();
        ((LoggerContext) LogManager.getContext(false)).getRootLogger().addAppender(tap);
    }

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        LogTap.install();
        tapWorkerErrors();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(NAME, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM + "RoomLibrary", "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(SIM + "RoomLibrary", "isReady"), 2400);
        ServerChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            String stage = (String) ModUnderTest.staticCall(SIM + "SimBuildQueue", "detail");
            if (stage == null || !stage.startsWith("Sealing") && !stage.startsWith("Lighting")) {
                return;
            }
            for (var section : chunk.getSections()) {
                if (!section.hasOnlyAir()) {
                    UNLOADED.incrementAndGet();
                    System.out.println("[" + NAME + "] unload " + chunk.getPos() + " in " + stage + " bounds "
                            + java.util.Arrays.toString((int[]) ModUnderTest.staticCall(SIM + "SimBuildQueue", "touchedBounds"))
                            + " player " + level.players().stream().map(x -> x.blockPosition().toShortString()).toList()
                            + " first " + firstBlock(chunk));
                    return;
                }
            }
        });

        List<String> failures = new ArrayList<>();
        long mark = LogTap.mark();
        for (int pass = 1; pass <= 3; pass++) {
            int unloadedBefore = UNLOADED.get();
            long t0 = System.nanoTime();
            int built = pass < 3 ? stepRooms(ctx) : bigRooms(ctx);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            int unloaded = UNLOADED.get() - unloadedBefore;
            List<String> errors = List.copyOf(WORKER_ERRORS);
            System.out.println("[" + NAME + "] pass " + pass + ": " + built + " room(s) built in " + ms + " ms, "
                    + unloaded + " chunk(s) of a room unloaded while it was sealed or lit, light errors " + errors.size());
            if (built < 40) {
                failures.add("pass " + pass + " built only " + built + " room(s)");
            }
            if (unloaded > 0) {
                failures.add("pass " + pass + ": " + unloaded + " chunk(s) of the room being built unloaded under its light work");
            }
            if (!errors.isEmpty()) {
                failures.add("pass " + pass + ": " + errors.get(0));
            }
            leave(ctx);
            System.out.println("[" + NAME + "] pass " + pass + ": the world closed");
        }
        for (String e : LogTap.modErrorsSince(mark)) {
            failures.add("mod ERROR: " + e);
        }
        if (!failures.isEmpty()) {
            failures.forEach(f -> System.out.println("[" + NAME + "] FAIL " + f));
            throw new AssertionError("[" + NAME + "] " + failures.size() + " failure(s): " + failures.get(0));
        }
        System.out.println("[" + NAME + "] PASS");
    }

    /** All Rooms from its first room, then {@link #STEPS} steps. Returns the builds that finished. */
    private static int stepRooms(ClientGameTestContext ctx) {
        long first = Scenario.simBuildCount(ctx);
        Object all = ModUnderTest.enumValue(SIM + "SimRoomCycle$Choice", "ALL");
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM + "SimRoomCycle", "start",
                new Class<?>[]{Minecraft.class, all.getClass()}, new Object[]{mc, all})));
        awaitReady(ctx, first);
        for (int i = 0; i < STEPS; i++) {
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM + "SimRoomCycle", "step",
                    new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, 1})));
            awaitReady(ctx, before);
        }
        return (int) (Scenario.simBuildCount(ctx) - first);
    }

    @SuppressWarnings("unchecked")
    private static int bigRooms(ClientGameTestContext ctx) {
        List<String> big = ctx.computeOnClient(mc -> {
            List<String> names = new ArrayList<>((List<String>) ModUnderTest.staticCall(SIM + "RoomLibrary", "names"));
            names.sort(Comparator.comparingLong(SimLightStepTests::area).reversed());
            return new ArrayList<>(names.subList(0, 12));
        });
        System.out.println("[" + NAME + "] biggest rooms: " + big);
        long first = Scenario.simBuildCount(ctx);
        for (int i = 0; i < big.size() * 4; i++) {
            String name = big.get(i % big.size());
            long before = Scenario.simBuildCount(ctx);
            ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(SIM + "SimBuilder", "buildSingleRoom",
                    new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, name})));
            awaitReady(ctx, before);
        }
        return (int) (Scenario.simBuildCount(ctx) - first);
    }

    private static long area(String name) {
        Object room = ModUnderTest.staticCall(SIM + "RoomLibrary", "get", new Class<?>[]{String.class}, new Object[]{name});
        try {
            return (long) room.getClass().getField("sizeX").getInt(room) * room.getClass().getField("sizeZ").getInt(room);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** The build after {@code before} is done and the sim takes the next /next: no settling time on purpose. */
    private static void awaitReady(ClientGameTestContext ctx, long before) {
        ctx.waitFor(mc -> mc.level != null && mc.player != null
                && (Long) ModUnderTest.staticCall(SIM + "SimBuildQueue", "buildsFinished") > before
                && !(Boolean) ModUnderTest.staticCall(SIM + "SimBuildQueue", "isBusy"), 4000);
    }

    /** Same leave as 97-leave-loop. */
    private static void leave(ClientGameTestContext ctx) {
        ctx.runOnClient(mc -> mc.execute(() -> {
            mc.level.disconnect(net.minecraft.network.chat.Component.literal("scenario over"));
            mc.disconnectWithSavingScreen();
        }));
        ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null, 2000);
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> mc.execute(() ->
                McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
        ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
    }
}
