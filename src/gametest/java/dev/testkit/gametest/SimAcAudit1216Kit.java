package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The four cases of the Auto Clear audit of 12-16 (mod acaudit-*-1216, killer560s-mod-logs/audit-ac-1216.md). Each builds
 * its own sim floor and fails on the origin jar of that day:
 * <ul>
 * <li><b>1216-sim-ac-reaimhold</b> (#1): a path planned ahead from 0.45 blocks off where he stands has its first warp aimed
 * again; a way-out hold on that warp's real landing must hold it (origin judged a point 60 blocks down the look).</li>
 * <li><b>1216-sim-ac-teamkey</b> (#2): a teammate's "has obtained Blood Key!" while he clears a handed-over room with
 * starred mobs alive must not end the clear (origin handed the room back at once).</li>
 * <li><b>1216-sim-ac-stalehold</b> (#4): a way-out hold left from an earlier trip must not hold the next one (origin held
 * every warp of the trip into the room forever).</li>
 * <li><b>1216-sim-ac-awaitonce</b> (#3): with way-out verdicts slowed to 30 ms, no client tick waits out more than one
 * 3 ms wait on them (origin waited 3 ms on every call).</li>
 * </ul>
 */
final class SimAcAudit1216Kit {

    static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    static final String EXEC = "com.killer560.hub.livemap.autoclear.ClearExecutor";
    static final String TP = "com.killer560.hub.livemap.autoclear.TeleportUtils";
    static final String NODE = "com.killer560.hub.livemap.autoclear.EtherwarpPathfinder$Node";

    private SimAcAudit1216Kit() {
    }

    interface Body {
        void run(ClientGameTestContext ctx, List<String> failures, String name);
    }

    static void run(ClientGameTestContext ctx, String name, Body body) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(name)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            Scenario.skipped(name, "Auto Clear is cheat build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            Scenario.skipped(name, "needs real room captures and room database");
            return;
        }
        Scenario.ensureRoomDatabase(ctx);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(ROOM_LIBRARY, "forceReload"));
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"));
        ctx.runOnClient(mc -> {
            ModUnderTest.set(ModUnderTest.config("com.killer560.hub.autopuzzles.AutoPuzzlesConfig"),
                    "setAutoPuzzlesMasterEnabled", false);
            Object map = ModUnderTest.config("com.killer560.hub.livemap.LiveMapConfig");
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
            floor(ctx);
            body.run(ctx, failures, name);
        } catch (Throwable t) {
            failures.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXEC, "holdHops", new Class<?>[]{Predicate.class},
                    new Object[]{null}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "exitDelayMsForTest", new Class<?>[]{long.class},
                    new Object[]{0L}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_MOBS, "setClearRoomsOnEntry", new Class<?>[]{boolean.class},
                    new Object[]{true}));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(EXEC, "cancel"));
            ctx.runOnClient(mc -> ModUnderTest.set(ModUnderTest.config(AUTO_CONFIG), "setEnabled", false));
            ctx.runOnClient(mc -> mc.options.renderDistance().set(renderBefore));
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_STATE, "leave"));
            ctx.runOnClient(mc -> mc.execute(() -> {
                if (mc.level != null) {
                    mc.level.disconnect(Component.literal("scenario over"));
                    mc.disconnectWithSavingScreen();
                }
            }));
            ctx.waitFor(mc -> mc.level == null && mc.getSingleplayerServer() == null);
            ctx.waitTicks(40);
            ctx.runOnClient(mc -> mc.execute(() ->
                    McCompat.setScreen(mc, new net.minecraft.client.gui.screens.TitleScreen())));
            ctx.waitFor(mc -> McCompat.screen(mc) instanceof net.minecraft.client.gui.screens.TitleScreen);
        }
        if (!failures.isEmpty()) {
            System.out.println("[" + name + "] FAIL - " + String.join("; ", failures));
            throw new AssertionError(failures.size() + " problem(s): " + String.join("; ", failures));
        }
        System.out.println("[" + name + "] PASS");
    }

    /** An F7 sim floor, AOTV in slot 0 and Hyperion in slot 1, the run begun (he stands in the Entrance). */
    private static void floor(ClientGameTestContext ctx) {
        long before = Scenario.simBuildCount(ctx);
        ctx.runOnClient(mc -> mc.execute(() -> {
            Object floor = ModUnderTest.enumValue(FLOOR_GEN + "$Floor", "F7");
            ModUnderTest.staticCall(FLOOR_GEN, "generate", new Class<?>[]{Minecraft.class, floor.getClass(), int.class,
                    int.class}, new Object[]{mc, floor, 3, 4});
        }));
        ctx.waitFor(mc -> mc.level != null, 2400);
        Scenario.awaitSimBuild(ctx, before);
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
                String[] ids = {"ASPECT_OF_THE_VOID", "HYPERION"};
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
                new Object[]{mc, ModUnderTest.staticCall("com.killer560.hub.roomsim.SimBuilder", "entranceDoor")}));
        for (int i = 0; i < 400 && !ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(
                "com.killer560.hub.roomsim.SimRun", "isRunning")); i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(20);
    }

    /** A mob room B with two starred zombies one tile apart, every other mob room read cleared. */
    record Prepared(String room, List<SimAutoClearTests.Placed> placed) {
    }

    static Prepared prepare(ClientGameTestContext ctx, List<String> failures, boolean farthest) {
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
            }
        }
        mobRooms.sort((a, b) -> Double.compare(SimAutoClearTests.dist(me, a), SimAutoClearTests.dist(me, b)));
        if (farthest) {
            java.util.Collections.reverse(mobRooms);
        }
        for (SimAutoClearTests.Room r : mobRooms) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
        }
        ctx.waitTicks(5);
        String standing = SimAutoClear1020Tests.standingIn(ctx);
        for (SimAutoClearTests.Room room : mobRooms) {
            if (room.name().equals(standing)) {
                continue;
            }
            double[][] centers = ctx.computeOnClient(mc -> tileCenters(room.name()));
            if (centers == null || centers.length < 2) {
                continue;
            }
            AtomicReference<BlockPos[]> spots = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> spots.set(new BlockPos[]{
                        SimAutoClear1020Tests.floorNear(server.overworld(), centers[0][0], centers[0][2], (int) centers[0][1], 0, 0),
                        SimAutoClear1020Tests.floorNear(server.overworld(), centers[1][0], centers[1][2], (int) centers[1][1], 0, 0)}));
            });
            ctx.waitFor(mc -> spots.get() != null, 200);
            BlockPos[] at = spots.get();
            if (at[0] == null || at[1] == null || at[0].distSqr(at[1]) < 20 * 20
                    || !room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(at[0].getX() + 0.5, at[0].getZ() + 0.5)))
                    || !room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(at[1].getX() + 0.5, at[1].getZ() + 0.5)))) {
                continue;
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                    new Object[]{room.name()}));
            List<SimAutoClearTests.Placed> placed = new ArrayList<>();
            for (BlockPos p : at) {
                int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
                ctx.runOnClient(mc -> {
                    Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
                    ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                            k.getClass()}, new Object[]{mc, p, k});
                });
                ctx.waitTicks(3);
                UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
                if (pair == null) {
                    failures.add("setup: could not spawn a zombie in " + room.name());
                    return null;
                }
                placed.add(new SimAutoClearTests.Placed(room.name(), false, pair[0], p));
            }
            ctx.waitTicks(10);
            ctx.runOnClient(mc -> {
                Object cfg = ModUnderTest.config(AUTO_CONFIG);
                ModUnderTest.set(cfg, "setEnabled", true);
                ModUnderTest.set(cfg, "setHyperionHops", true);
            });
            SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
            println("setup: " + room.name() + " (from " + standing + "), zombies at " + at[0].toShortString() + " and "
                    + at[1].toShortString());
            return new Prepared(room.name(), placed);
        }
        failures.add("setup: no mob room with two tiles to put a zombie in each");
        return null;
    }

    /** {x, y, z} of each tile center of {@code roomName}. */
    private static double[][] tileCenters(String roomName) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, roomName);
        if (room < 0) {
            return null;
        }
        int[] tiles = (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room});
        double[][] out = new double[tiles.length][];
        for (int i = 0; i < tiles.length; i++) {
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tiles[i]});
            out[i] = new double[]{c.getX() + 0.5, c.getY(), c.getZ() + 0.5};
        }
        return out;
    }

    /** clearRoom(room) on the client thread, then {@code after} in the same call. */
    static SimAutoClearTests.Result clear(ClientGameTestContext ctx, Prepared p, AtomicReference<String> done,
                                         AtomicReference<String> gaveUp, Runnable after, java.util.function.IntConsumer perTick) {
        return SimAutoClear1020Tests.runCaseWith(ctx, p.room(), () -> {
            ModUnderTest.staticCall(AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                    new Object[]{p.room(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set});
            if (after != null) {
                after.run();
            }
        }, perTick);
    }

    static int alive(ClientGameTestContext ctx, Prepared p) {
        Map<UUID, String> a = SimAutoClearTests.aliveReport(ctx, p.placed());
        int n = 0;
        for (SimAutoClearTests.Placed x : p.placed()) {
            n += "dead".equals(a.get(x.id())) ? 0 : 1;
        }
        return n;
    }

    static boolean logged(long mark, String text) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(text)) {
                return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- the cases

    static void teamkey(ClientGameTestContext ctx, List<String> failures, String name) {
        Prepared p = prepare(ctx, failures, false);
        if (p == null) {
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        int[] sentAt = {-1, -1};
        long mark = LogTap.mark();
        SimAutoClearTests.Result r = clear(ctx, p, done, gaveUp, null, t -> {
            if (sentAt[0] < 0 && p.room().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                sentAt[0] = t;
                sentAt[1] = alive(ctx, p);
                ctx.runOnClient(mc -> {
                    var server = mc.getSingleplayerServer();
                    server.execute(() -> server.getPlayerList().broadcastSystemMessage(
                            Component.literal("[MVP+] HxMate has obtained Blood Key!"), false));
                });
            }
        });
        int left = alive(ctx, p);
        boolean leftOnKey = logged(mark, "its own key was picked up - left now");
        String line = String.format(Locale.US, "teamkey (%s): teammate's key line at tick %d with %d mob(s) alive; after: %d"
                + " alive, onDone=%s onGiveUp=%s, left on key %s, %d tick(s), uses %d", p.room(), sentAt[0], sentAt[1], left,
                done.get(), gaveUp.get(), leftOnKey, r.ticks, r.uses);
        println(line);
        if (sentAt[0] < 0 || sentAt[1] < 1) {
            failures.add("setup: the teammate's line never went with a mob of the room alive: " + line);
            return;
        }
        if (r.uses == 0) {
            failures.add("Auto Clear sent no use packet: " + line);
        }
        if (leftOnKey || left > 0 || done.get() == null) {
            failures.add("a teammate's key pickup ended the clear with mobs alive: " + line);
        }
    }

    static void stalehold(ClientGameTestContext ctx, List<String> failures, String name) {
        Prepared p = prepare(ctx, failures, true);
        if (p == null) {
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        // The hold an earlier trip left behind (its search failed), holding every landing.
        SimAutoClearTests.Result r = clear(ctx, p, done, gaveUp, () -> ModUnderTest.staticCall(EXEC, "holdHops",
                new Class<?>[]{Predicate.class}, new Object[]{(Predicate<BlockPos>) b -> true}), t -> {
            if (t >= 600) {
                ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "cancel"));
            }
        });
        int left = alive(ctx, p);
        boolean waited = logged(mark, "the landing's way-out check");
        String line = String.format(Locale.US, "stalehold (%s): %d alive, onDone=%s onGiveUp=%s, %d tick(s), uses %d,"
                + " warps %d", p.room(), left, done.get(), gaveUp.get(), r.ticks, r.uses, r.etherwarps);
        println(line);
        if (r.uses == 0) {
            failures.add("Auto Clear sent no use packet (the old hold held every warp): " + line);
        }
        if (left > 0 || done.get() == null) {
            failures.add("the room was not cleared within 600 ticks with an earlier trip's hold left set: " + line);
        }
    }

    static void awaitonce(ClientGameTestContext ctx, List<String> failures, String name) {
        Prepared p = prepare(ctx, failures, true);
        if (p == null) {
            return;
        }
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        long mark = LogTap.mark();
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "exitDelayMsForTest", new Class<?>[]{long.class},
                new Object[]{30L}));
        SimAutoClearTests.Result r = clear(ctx, p, done, gaveUp, () -> ModUnderTest.staticCall(AUTO,
                "exitAwaitMaxPerTick", new Class<?>[]{boolean.class}, new Object[]{true}), t -> { });
        String[] most = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AUTO, "exitAwaitMaxPerTick",
                new Class<?>[]{boolean.class}, new Object[]{false})).split("\\|");
        double max = Double.parseDouble(most[0]);
        int misses = Integer.parseInt(most[1]);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(AUTO, "exitDelayMsForTest", new Class<?>[]{long.class},
                new Object[]{0L}));
        int asked = 0;
        for (String l : LogTap.since(mark)) {
            asked += l.contains("[AutoClear] way out of ") || l.contains("[AutoClear] no way out of ") ? 1 : 0;
        }
        int left = alive(ctx, p);
        String line = String.format(Locale.US, "awaitonce (%s): most ms waited on way-out verdicts in one tick %.2f, most"
                + " waits run out in one tick %d, %d verdict(s); %d alive, onDone=%s, %d tick(s), uses %d", p.room(), max, misses,
                asked, left, done.get(), r.ticks, r.uses);
        println(line);
        if (asked == 0 || misses < 1) {
            failures.add("no wait on a way-out verdict happened, the case proves nothing: " + line);
        }
        if (misses > 1) {
            failures.add("a client tick waited out more than one 3 ms wait on way-out verdicts: " + line);
        }
        if (left > 0 || done.get() == null) {
            failures.add("the room was not cleared: " + line);
        }
    }

    static void reaimhold(ClientGameTestContext ctx, List<String> failures, String name) {
        // A landing in sight 8-30 blocks off, aimed from a spot 0.45 blocks beside him and seen from where he stands too.
        Object[] found = ctx.computeOnClient(mc -> {
            Vec3 at = mc.player.position();
            double eh = (Double) ModUnderTest.staticCall(TP, "eyeHeight", new Class<?>[]{boolean.class}, new Object[]{true});
            double range = (Double) ModUnderTest.staticCall(EXEC, "hopRange", new Class<?>[]{}, new Object[]{});
            int[] seen = new int[4];
            for (double[] off : new double[][]{{0.45, 0}, {-0.45, 0}, {0, 0.45}, {0, -0.45}}) {
                Vec3 from = at.add(off[0], 0, off[1]);
                Vec3 eyeFrom = from.add(0, eh, 0);
                for (int pitch = 5; pitch <= 75; pitch += 10) {
                    for (int yaw = 0; yaw < 360; yaw += 10) {
                        Object hit = ModUnderTest.staticCall(TP, "getEtherPos", new Class<?>[]{Vec3.class, float.class,
                                float.class, double.class}, new Object[]{eyeFrom, (float) yaw, (float) pitch, 61.0});
                        BlockPos l = (BlockPos) ModUnderTest.call(hit, "pos", new Class<?>[]{}, new Object[]{});
                        seen[0]++;
                        if (!(Boolean) ModUnderTest.call(hit, "succeeded", new Class<?>[]{}, new Object[]{}) || l == null) {
                            continue;
                        }
                        seen[1]++;
                        double d = Vec3.atCenterOf(l).distanceTo(at);
                        seen[2] += d >= 5 && d <= 40 ? 1 : 0;
                        if (d < 5 || d > 40 || ModUnderTest.staticCall(TP, "getEtherwarpDirection", new Class<?>[]{Vec3.class,
                                BlockPos.class, double.class}, new Object[]{at.add(0, eh, 0), l, range + 1.0}) == null) {
                            continue;
                        }
                        return new Object[]{from, l, (float) yaw, (float) pitch};
                    }
                }
            }
            return new Object[]{"rays " + seen[0] + ", landed " + seen[1] + ", 5-40 off " + seen[2] + ", at " + at};
        });
        if (found.length == 1) {
            failures.add("setup: no landing 5-40 blocks off in sight from the Entrance (" + found[0] + ")");
            return;
        }
        Vec3 from = (Vec3) found[0];
        BlockPos land = (BlockPos) found[1];
        Vec3 start = ctx.computeOnClient(mc -> mc.player.position());
        AtomicReference<String> done = new AtomicReference<>();
        long mark = LogTap.mark();
        dev.testkit.harness.PacketWatch.start();
        ctx.runOnClient(mc -> {
            try {
                var ctor = Class.forName(NODE).getDeclaredConstructor(double.class, double.class, double.class,
                        BlockPos.class, float.class, float.class);
                ctor.setAccessible(true);
                Object node = ctor.newInstance(from.x, from.y, from.z, BlockPos.containing(from), found[2], found[3]);
                ModUnderTest.staticCall(EXEC, "holdHops", new Class<?>[]{Predicate.class},
                        new Object[]{(Predicate<BlockPos>) b -> b.distManhattan(land) <= 2});
                ModUnderTest.staticCall(EXEC, "offerPreplan", new Class<?>[]{Vec3.class, BlockPos.class, int.class,
                        boolean.class, List.class}, new Object[]{from, land, -1, false, List.of(node)});
                ModUnderTest.staticCall(EXEC, "etherPath", new Class<?>[]{BlockPos.class, Runnable.class},
                        new Object[]{land, (Runnable) () -> done.set("done")});
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        });
        ctx.waitTicks(20);
        int usesHeld = dev.testkit.harness.PacketWatch.itemUses();
        Vec3 heldAt = ctx.computeOnClient(mc -> mc.player.position());
        boolean active = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(EXEC, "isBusy"));
        boolean planned = logged(mark, "(first warp aimed again: he stands 0.45");
        ctx.runOnClient(mc -> ModUnderTest.staticCall(EXEC, "holdHops", new Class<?>[]{Predicate.class}, new Object[]{null}));
        for (int i = 0; i < 60 && done.get() == null; i++) {
            ctx.waitTicks(1);
        }
        ctx.waitTicks(5);
        dev.testkit.harness.PacketWatch.stop();
        int uses = dev.testkit.harness.PacketWatch.itemUses();
        Vec3 end = ctx.computeOnClient(mc -> mc.player.position());
        boolean landed = BlockPos.containing(end).below().distManhattan(land) <= 1;
        String line = String.format(Locale.US, "reaimhold: path planned from %.2f blocks beside him to %s (%.1f off);"
                        + " held 20 ticks: uses %d, moved %.2f, path busy %s, re-aimed %s; released: uses %d, done %s,"
                        + " at %s (landed %s)", from.distanceTo(start), land.toShortString(), Vec3.atCenterOf(land).distanceTo(start),
                usesHeld, heldAt.distanceTo(start), active, planned, uses, done.get(), BlockPos.containing(end).toShortString(), landed);
        println(line);
        for (String l : LogTap.since(mark)) {
            if (l.contains("[Path]")) {
                println("  log: " + l.replaceAll("^.*?\\[Path\\]", "[Path]"));
            }
        }
        if (usesHeld > 0 || heldAt.distanceTo(start) > 1.0) {
            failures.add("the re-aimed warp went while its landing's way-out hold was set: " + line);
        }
        if (!planned || !active && usesHeld == 0) {
            failures.add("setup: the planned path never ran with its first warp aimed again: " + line);
        }
        if (uses == 0 || !landed) {
            failures.add("the warp did not go and land once the hold was let go: " + line);
        }
    }

    static void println(String s) {
        System.out.println("[1216-sim-ac-audit] " + s);
    }
}
