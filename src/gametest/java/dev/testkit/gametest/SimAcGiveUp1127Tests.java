package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1127-sim-ac-giveup-noland</b> (mod acgiveup-supertall-1127, killer560 2026-11-27: "look at how every single tick is
 * spent. there are lots of dead ticks waiting on thing"). His sim run (1126-sim-ap-quiz-mid-icefill floor 2, pc2-runs
 * qtc1127-acquiz-v3): Auto Clear stood in a nook of Supertall at -66,-40,-153 after its 7th kill; two trips to the last
 * Zombie (-33,-36,-144) failed there without moving him (the floor graph was re-warming), which marked its only stand
 * -39,-37,-144 as one "no trip lands on" for the whole room. Every roam spot after that freed the Zombie and skipped it
 * again on that stale verdict, and Supertall was given up with the Zombie alive and the Wither Key in it.
 * <p>Here: the same floor (his map code), only that Zombie in Supertall, him in the same nook, and the mod's
 * {@code noLandForTest} on until the first "no trip lands" skip (the two failed trips), off after it. Asserted: the
 * skip happened (the case acts), the Zombie dies, the clear ends done (never given up), use packets were sent and the
 * sim paints Supertall cleared. The origin jar gives Supertall up. Legit jar: its own PASS row (Auto Clear refuses).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcGiveUp1127Tests implements FabricClientGameTest {

    private static final String NAME = "1127-sim-ac-giveup-noland";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String ROOM = "Supertall";
    /** His floor 2 (MAP CODE line of the run). */
    private static final String CODE = "MC2:CxUISWNlIEZpbGwIRW50cmFuY2UEUXVpeglTdXBlcnRhbGwFRmFpcnkHQnV0dG9ucwZNdXNldW0ETG9ncwpBcnJvdyBUcmFwBlJpdHVhbAVCbG9vZANQaXQIT2xkIFRyYXAJT3Zlcmdyb3duCVF1YWQgTGF2YQtQcmlzb24gQ2VsbAtTYXJjb3BoYWd1cw9QcmVzc3VyZSBQbGF0ZXMHR3Jhbml0ZQZHcmF2ZWwESGFsbAAUAQAUAQAUAQAUAQAUAQEAAAAVAgEAAAABAgAAAAACAQEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAMAwAAAAAGAgAGAgAGAgEAAAAFAwEAAAAEAgAEAgAEAgAMAwAAAAAGAgAGAgAGAgAAAAAAAAAAAAAEAgAEAgAEAgAMAwEAAAAGAgAGAgAGAgAAAAARAQAAAAAEAgAEAgAEAgAMAwAAAAAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAEAAAAMAwAAAAAPAwEAAAAHAwAHAwAHAwAAAAATAwAAAAANAwAMAwAAAAAAAAAAAAAHAwAHAwAHAwAAAAEAAAAAAAAAAAAMAwAAAAAOAgEAAAAHAwAHAwAHAwEAAAASAgASAgASAgAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAAAAADAgEAAAAQAgAAAAAIAQEAAAAJAAEAAAAKAwMAAAALAA";
    private static final BlockPos ZOMBIE = new BlockPos(-33, -36, -144);
    private static final Vec3 NOOK = new Vec3(-65.5, -40.0, -152.5);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(NAME)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            // Auto Clear is cheat build only: a legit jar has no Auto Clear class to give up anything.
            boolean present = ctx.computeOnClient(mc -> {
                try {
                    Class.forName(AUTO, false, mc.getClass().getClassLoader());
                    return true;
                } catch (ClassNotFoundException e) {
                    return false;
                }
            });
            verdict(null, "legit jar: Auto Clear " + (present ? "class present, inert" : "absent") + " (cheat build only)");
            return;
        }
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
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config(LIVE_MAP_CONFIG);
            ModUnderTest.set(map, "setEnabled", true);
            ModUnderTest.set(map, "setInteractiveMapEnabled", true);
        });
        int renderBefore = ctx.computeOnClient(mc -> mc.options.renderDistance().get());
        ctx.runOnClient(mc -> mc.options.renderDistance().set(16));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "enter", new Class<?>[]{String.class},
                new Object[]{"gametest"}));
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                new Object[]{false}));
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "noLandForTest", new Class<?>[]{boolean.class},
                    new Object[]{false}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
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
        verdict(failures.isEmpty() ? null : String.join("; ", failures), "Supertall cleared from the nook");
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    /** The case's own row (PASS or FAIL) and its log line. */
    private static void verdict(String failure, String detail) {
        boolean pass = failure == null;
        String text = pass ? detail : failure;
        System.out.println("[" + NAME + "] " + (pass ? "PASS" : "FAIL") + " - " + text);
        Report.caseStarted(NAME);
        Report.caseFinished(NAME, pass ? "PASS" : "FAIL", "n/a (singleplayer)", text, List.of(), List.of());
        SuiteVerdict.finished(NAME);
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, CODE})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(80);
        SimAutoClearTests.awaitFloorChunks(ctx);
        AtomicReference<Boolean> given = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID uuid = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(uuid);
                if (sp == null) {
                    given.set(false);
                    return;
                }
                var inv = sp.getInventory();
                for (int i = 0; i < 36; i++) {
                    inv.setItem(i, ItemStack.EMPTY);
                }
                String[] ids = {"ASPECT_OF_THE_VOID", "SPIRIT_SCEPTRE"};
                for (int i = 0; i < ids.length; i++) {
                    inv.setItem(i, (ItemStack) ModUnderTest.staticCall(SIM_ITEMS, "build", new Class<?>[]{String.class},
                            new Object[]{ids[i]}));
                }
                given.set(true);
            });
        });
        ctx.waitFor(mc -> given.get() != null, 200);
        ctx.waitTicks(10);
        ctx.runOnClient(mc -> mc.player.getInventory().setSelectedSlot(0));
        ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                new Class<?>[]{Minecraft.class, BlockPos.class},
                new Object[]{mc, ModUnderTest.staticCall(BUILDER, "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
        // Every other mob room painted cleared; Supertall emptied of the run's own mobs and not cleared.
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob() && !r.name().equals(ROOM)) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                        new Object[]{r.name()}));
            }
        }
        ctx.waitTicks(60);   // the run's live mobs are placed a little after it starts
        int emptied = emptyRoom(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{ROOM}));
        // Him in the nook, as in his run.
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID me = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(me);
                if (sp != null) {
                    sp.teleportTo(NOOK.x, NOOK.y, NOOK.z);
                }
            });
        });
        for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()
                && mc.player.position().distanceTo(NOOK) < 0.6); i++) {
            ctx.waitTicks(1);
        }
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, ZOMBIE, k});
        });
        ctx.waitTicks(3);
        UUID[] zombie = SimAutoClear1020Tests.newestPair(ctx, pairs);
        String where = ctx.computeOnClient(mc -> mc.player.blockPosition().toShortString());
        println("setup: " + emptied + " entit(ies) removed from " + ROOM + ", him at " + where + ", zombie "
                + (zombie == null ? "NOT placed" : "at " + ZOMBIE.toShortString()));
        if (zombie == null || zombie[0] == null) {
            failures.add("setup: the zombie could not be placed at " + ZOMBIE.toShortString());
            return;
        }
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "noLandForTest", new Class<?>[]{boolean.class},
                new Object[]{true}));
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        AtomicBoolean skipped = new AtomicBoolean();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "giveup-noland", () -> ModUnderTest.staticCall(AUTO,
                "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
                    if (!skipped.get() && LogTap.since(mark).stream().anyMatch(l -> l.contains("[AutoClear]")
                            && l.contains("no trip lands on"))) {
                        skipped.set(true);   // the forced no-landing verdict is in (skip or plan again): trips land again from here on
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "noLandForTest",
                                new Class<?>[]{boolean.class}, new Object[]{false}));
                    }
                });
        String alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(ROOM, false, zombie[0],
                ZOMBIE))).get(zombie[0]);
        boolean cleared = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_ROOM_STATE, "isCleared",
                new Class<?>[]{String.class}, new Object[]{ROOM}));
        long second = LogTap.since(mark).stream().filter(l -> l.contains("a second round")).count();
        String line = "zombie " + alive + ", done " + done.get() + ", gave up " + gaveUp.get() + ", sim cleared " + cleared
                + ", " + r.ticks + " tick(s), " + r.uses + " use(s), second rounds " + second;
        println(line);
        if (!skipped.get()) {
            failures.add("no \"no trip lands on\" verdict was logged - the case proves nothing: " + line);
        }
        if (!"dead".equals(alive) || done.get() == null || gaveUp.get() != null || !cleared) {
            failures.add(ROOM + " was not cleared with its last Zombie killed: " + line);
        }
        if (r.uses == 0) {
            failures.add("Auto Clear sent no use packet: " + line);
        }
    }

    /** Removes every non-player entity standing in Supertall on the server (the run's own mobs and their tags). */
    private static int emptyRoom(ClientGameTestContext ctx) {
        AtomicReference<Integer> n = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            int idx;
            java.lang.reflect.Method at;
            try {
                at = layout.getClass().getMethod("roomAtWorld", double.class, double.class);
                java.lang.reflect.Method name = layout.getClass().getMethod("name", int.class);
                idx = (Integer) at.invoke(layout, (double) ZOMBIE.getX() + 0.5, (double) ZOMBIE.getZ() + 0.5);
                if (idx < 0 || !ROOM.equals(name.invoke(layout, idx))) {
                    n.set(-1);
                    return;
                }
            } catch (ReflectiveOperationException e) {
                throw new RuntimeException(e);
            }
            var server = mc.getSingleplayerServer();
            final int room = idx;
            server.execute(() -> {
                int c = 0;
                List<net.minecraft.world.entity.Entity> all = new ArrayList<>();
                server.overworld().getAllEntities().forEach(all::add);
                for (var e : all) {
                    if (e instanceof net.minecraft.world.entity.player.Player) {
                        continue;
                    }
                    try {
                        if ((Integer) at.invoke(layout, e.getX(), e.getZ()) == room) {
                            e.discard();
                            c++;
                        }
                    } catch (ReflectiveOperationException ex) {
                        throw new RuntimeException(ex);
                    }
                }
                n.set(c);
            });
        });
        ctx.waitFor(mc -> n.get() != null, 200);
        ctx.waitTicks(5);
        return n.get();
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
