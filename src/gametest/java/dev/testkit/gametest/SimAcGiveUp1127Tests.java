package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.harness.Report;
import dev.testkit.harness.SuiteVerdict;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1127-sim-ac-giveup-sealed</b> (mod acgiveup-supertall-1127). His sim run (1126-sim-ap-quiz-mid-icefill floor 2,
 * pc2-runs qtc1127-acquiz-v3): Auto Clear killed 7 of Supertall's 8 starred mobs and gave the room up with a Zombie alive
 * at -33,-36,-144, so no Wither Key and the run stood at the wither door. That Zombie stood in Supertall's shaft, which
 * is walled in until the room's first lever drops its gate: no warp lands in there and no bat flies in. The sim's live
 * mobs are only placed where a mob can walk to from the room's first tile, but Supertall's first tile center is inside
 * a pillar, so the walk check had no start and was skipped.
 * <p>Here: the same floor (his map code) with the sim's own live mobs, 2 a tile as in his run, placed by the sim at
 * GO. Asserted: Supertall has starred mobs, none of them stands in air cut off from the room's doorway, and Auto Clear
 * (Spirit Sceptre) started from the Entrance flies trips, kills every one of them and ends done (never given up; the
 * sim does not paint a room cleared for live mobs, so that is not asked). The origin jar places the Zombie in the shaft and gives the room up. Legit jar:
 * its own PASS row (no Auto Clear).
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcGiveUp1127Tests implements FabricClientGameTest {

    private static String NAME = "1127-sim-ac-giveup-sealed";
    /** 1216-sim-ac-noaotv (SimAcNoAotv1216Tests): no Aspect of the Void, its missing line said at most once per 5 s. */
    private static boolean noAotv;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_LIVE = "com.killer560.hub.roomsim.SimLiveMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String BUILDER = "com.killer560.hub.roomsim.SimBuilder";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    private static final String ROOM = "Supertall";
    /** His floor 2 (MAP CODE line of the run). */
    private static final String CODE = "MC2:CxUISWNlIEZpbGwIRW50cmFuY2UEUXVpeglTdXBlcnRhbGwFRmFpcnkHQnV0dG9ucwZNdXNldW0ETG9ncwpBcnJvdyBUcmFwBlJpdHVhbAVCbG9vZANQaXQIT2xkIFRyYXAJT3Zlcmdyb3duCVF1YWQgTGF2YQtQcmlzb24gQ2VsbAtTYXJjb3BoYWd1cw9QcmVzc3VyZSBQbGF0ZXMHR3Jhbml0ZQZHcmF2ZWwESGFsbAAUAQAUAQAUAQAUAQAUAQEAAAAVAgEAAAABAgAAAAACAQEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAQAAAAMAwAAAAAGAgAGAgAGAgEAAAAFAwEAAAAEAgAEAgAEAgAMAwAAAAAGAgAGAgAGAgAAAAAAAAAAAAAEAgAEAgAEAgAMAwEAAAAGAgAGAgAGAgAAAAARAQAAAAAEAgAEAgAEAgAMAwAAAAAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAEAAAAMAwAAAAAPAwEAAAAHAwAHAwAHAwAAAAATAwAAAAANAwAMAwAAAAAAAAAAAAAHAwAHAwAHAwAAAAEAAAAAAAAAAAAMAwAAAAAOAgEAAAAHAwAHAwAHAwEAAAASAgASAgASAgAAAAAAAAEAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAAAAAAADAgEAAAAQAgAAAAAIAQEAAAAJAAEAAAAKAwMAAAALAA";
    /** Just inside Supertall's doorway from the Entrance, where he walked in (-24.5, -40.0, -167.8). */
    private static final BlockPos DOORWAY = new BlockPos(-25, -40, -167);

    @Override
    public void runTest(ClientGameTestContext ctx) {
        run(ctx, "1127-sim-ac-giveup-sealed", false);
    }

    static void run(ClientGameTestContext ctx, String name, boolean withoutAotv) {
        NAME = name;
        noAotv = withoutAotv;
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
        liveMobs(ctx, 2);   // as in his run: 2 a tile, 1 HP, standing
        List<String> failures = new ArrayList<>();
        try {
            body(ctx, failures);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
            liveMobs(ctx, 0);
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
        verdict(failures.isEmpty() ? null : String.join("; ", failures), "Supertall's mobs all placed in the open and killed");
        if (!failures.isEmpty()) {
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
    }

    static void liveMobs(ClientGameTestContext ctx, int perTile) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_LIVE, "configure", new Class<?>[]{int.class, double.class,
                boolean.class, boolean.class}, new Object[]{perTile, 1.0, false, true}));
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

    /** Builds {@link #CODE}'s floor and waits for its run's live mobs; false when the sim placed none since {@code go}. */
    static boolean openFloor(ClientGameTestContext ctx, long go) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> ModUnderTest.staticCall(BUILDER, "build",
                new Class<?>[]{Minecraft.class, String.class}, new Object[]{mc, CODE})));
        ctx.waitFor(mc -> mc.level != null && mc.player != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
        ctx.waitFor(mc -> McCompat.screen(mc) == null, 1200);
        ctx.waitTicks(80);
        SimAutoClearTests.awaitFloorChunks(ctx);
        // The sim places its live mobs at a run's GO. The build starts a run of its own; a second begin on top of it
        // would place every mob twice, so the run is only begun here when the build's never went.
        boolean went = placedSince(ctx, go, 300);
        if (!went) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall("com.killer560.hub.roomsim.SimRun", "begin",
                    new Class<?>[]{Minecraft.class, BlockPos.class},
                    new Object[]{mc, ModUnderTest.staticCall(BUILDER, "entranceDoor")}));
            went = placedSince(ctx, go, 800);
        }
        ctx.waitTicks(20);
        return went;
    }

    private static void body(ClientGameTestContext ctx, List<String> failures) {
        boolean went = openFloor(ctx, LogTap.mark());
        int placed = ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(SIM_LIVE, "placedIn",
                new Class<?>[]{String.class}, new Object[]{ROOM}));
        if (!went) {
            failures.add("setup: the sim placed no live mobs");
            return;
        }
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
                String[] ids = noAotv ? new String[]{"BAT_WAND"}
                        : new String[]{"ASPECT_OF_THE_VOID", "BAT_WAND"};   // BAT_WAND is the Spirit Sceptre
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
        Map<UUID, BlockPos> mobs = roomMobs(ctx);
        Set<BlockPos> open = openAir(ctx);
        List<String> sealed = new ArrayList<>();
        List<String> where = new ArrayList<>();
        for (BlockPos p : mobs.values()) {
            boolean in = open.contains(p) || open.contains(p.above());
            where.add(p.toShortString() + (in ? "" : " SEALED"));
            if (!in) {
                sealed.add(p.toShortString());
            }
        }
        println("setup: the sim says " + placed + " starred mob(s) placed in " + ROOM + "; found " + mobs.size() + ": " + where
                + "; " + open.size() + " air cell(s) joined to the doorway " + DOORWAY.toShortString());
        if (mobs.isEmpty() || mobs.size() != placed || open.isEmpty()) {
            failures.add("setup: " + mobs.size() + " starred mob(s) found in " + ROOM + " (the sim says " + placed + "), "
                    + open.size() + " air cell(s) at its doorway - the case proves nothing");
            return;
        }
        if (!sealed.isEmpty()) {
            failures.add(sealed.size() + " of " + ROOM + "'s " + mobs.size() + " starred mob(s) stand in air cut off from"
                    + " its doorway (nothing gets in): " + sealed);
        }
        ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", true));
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "SPIRIT_SCEPTRE");
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, "giveup-sealed", () -> ModUnderTest.staticCall(AUTO,
                "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{ROOM, (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
                    if (noAotv && t == 200) {
                        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
                    }
                });
        if (noAotv) {
            long said = LogTap.since(mark).stream().filter(l -> l.contains("Could not find")
                    && l.contains("ASPECT_OF_THE_VOID")).count();
            println("no AOTV: 'Could not find ASPECT_OF_THE_VOID' said " + said + " time(s) in " + r.ticks + " tick(s)");
            if (said == 0) {
                failures.add("no AOTV: the missing item was never said - nothing asked for it, the case proves nothing");
            } else if (said > 1 + r.ticks / 100) {
                failures.add("no AOTV: 'Could not find ASPECT_OF_THE_VOID' said " + said + " times in " + r.ticks
                        + " ticks (at most once per 5 s)");
            }
            return;
        }
        List<SimAutoClearTests.Placed> asked = new ArrayList<>();
        mobs.forEach((id, at) -> asked.add(new SimAutoClearTests.Placed(ROOM, false, id, at)));
        long dead = SimAutoClearTests.aliveReport(ctx, asked).values().stream().filter("dead"::equals).count();
        List<String> log = LogTap.since(mark);
        long trips = log.stream().filter(l -> l.contains("[AutoClear] trip time:")).count();
        long skips = log.stream().filter(l -> l.contains("[AutoClear] skipped ")).count();
        String line = dead + " of " + mobs.size() + " mob(s) dead, done " + done.get() + ", gave up " + gaveUp.get()
                + ", " + r.ticks + " tick(s), " + r.uses + " use(s), " + trips + " trip(s), "
                + skips + " skip(s)";
        println(line);
        if (dead != mobs.size() || done.get() == null || gaveUp.get() != null) {
            failures.add(ROOM + " was not cleared with every starred mob killed: " + line);
        }
        if (r.uses == 0 || trips == 0) {
            failures.add("Auto Clear did not act (no use packet or no trip): " + line);
        }
    }

    /** Waits up to {@code ticks} for the sim's "live mobs placed" line since {@code mark}. */
    private static boolean placedSince(ClientGameTestContext ctx, long mark, int ticks) {
        for (int i = 0; i < ticks; i++) {
            if (LogTap.since(mark).stream().anyMatch(l -> l.contains("[Sim] live mobs placed"))) {
                return true;
            }
            ctx.waitTicks(1);
        }
        return false;
    }

    /** Supertall's starred mobs on the server: id and the block its feet are in. */
    @SuppressWarnings("unchecked")
    private static Map<UUID, BlockPos> roomMobs(ClientGameTestContext ctx) {
        AtomicReference<Map<UUID, BlockPos>> out = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
            List<UUID[]> pairs = (List<UUID[]>) ModUnderTest.staticCall(SIM_MOBS, "starredPairs");
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                Map<UUID, BlockPos> m = new java.util.LinkedHashMap<>();
                try {
                    java.lang.reflect.Method at = layout.getClass().getMethod("roomAtWorld", double.class, double.class);
                    java.lang.reflect.Method name = layout.getClass().getMethod("name", int.class);
                    for (UUID[] pair : pairs) {
                        var e = server.overworld().getEntity(pair[0]);
                        if (e == null || !e.isAlive()) {
                            continue;
                        }
                        int idx = (Integer) at.invoke(layout, e.getX(), e.getZ());
                        if (idx >= 0 && ROOM.equals(name.invoke(layout, idx))) {
                            m.put(pair[0], e.blockPosition());
                        }
                    }
                } catch (ReflectiveOperationException ex) {
                    throw new RuntimeException(ex);
                }
                out.set(m);
            });
        });
        ctx.waitFor(mc -> out.get() != null, 200);
        return out.get();
    }

    /** Every air cell of Supertall's box joined to its doorway from the Entrance (empty when the doorway is not air). */
    private static Set<BlockPos> openAir(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> {
            Set<BlockPos> seen = new HashSet<>();
            if (!mc.level.getBlockState(DOORWAY).getCollisionShape(mc.level, DOORWAY).isEmpty()) {
                return seen;
            }
            ArrayDeque<BlockPos> q = new ArrayDeque<>();
            seen.add(DOORWAY);
            q.add(DOORWAY);
            while (!q.isEmpty()) {
                BlockPos c = q.poll();
                for (Direction d : Direction.values()) {
                    BlockPos n = c.relative(d);
                    if (n.getX() < -73 || n.getX() > -9 || n.getZ() < -169 || n.getZ() > -105 || n.getY() < -42 || n.getY() > 40
                            || seen.contains(n) || !mc.level.getBlockState(n).getCollisionShape(mc.level, n).isEmpty()) {
                        continue;
                    }
                    seen.add(n);
                    q.add(n);
                }
            }
            return seen;
        });
    }

    static void println(String s) {
        System.out.println("[" + NAME + "] " + s);
    }
}
