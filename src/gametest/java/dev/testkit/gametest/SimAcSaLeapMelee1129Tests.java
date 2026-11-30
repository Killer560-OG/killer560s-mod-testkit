package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1129-sim-ac-saleap-melee</b> (mod ac-defend-1129; his 11-29 F7 runs, Flags 17:13:05: a Shadow Assassin's leap
 * refused every Hyperion cast for about 2 s, "[AwaitEvents] block click ... refused client-side (FAIL)"; killer560: "if it
 * ever has a shadow assassin leaping to it such that it cant right click have it try to mele the mob as well"). Auto Clear
 * is sent into a mob room (a trip and a kill, not judged), then a starred zombie is put 3-12 blocks off and the sim's
 * Shadow Assassin leaps on him ({@code SimShadowAssassinLeap.leap}, {@value #LEAP_TICKS} ticks, his border moved off him).
 * Asserted: at least 2 melee hits went on the Shadow Assassin during the leap ({@code DefendMelee.leapHits}, each on a
 * Shadow Assassin's id, each an entity interact on the wire), Auto Clear used its weapon again after it, and the zombie
 * died. An origin jar has no DefendMelee: the case fails on "no melee".
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcSaLeapMelee1129Tests implements FabricClientGameTest {

    static final String REFUSED = "1129-sim-ac-saleap-melee";
    static final int LEAP_TICKS = 60;
    private static final String DEFEND = "com.killer560.hub.autoclear.DefendMelee";
    private static final String LEAP = "com.killer560.hub.roomsim.SimShadowAssassinLeap";
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank() || Scenario.skip(REFUSED)) {
            return;
        }
        ModUnderTest.require("killer560smod");
        if (!dev.testkit.gametest.mod.Mod.isCheat()) { // Auto Clear is cheat build only
            skipBoth("Auto Clear is cheat build only");
            return;
        }
        LogTap.install();
        ctx.waitTicks(40);
        ctx.runOnClient(mc -> ModUnderTest.turnOff("com.killer560.hub.auction.AuctionConfig", "setAhEnabled"));
        if (SimMapTests.copyRoomsForOthers() < 20) {
            skipBoth("needs real room captures and room database");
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
        List<String> refused = new ArrayList<>();
        try {
            body(ctx, refused);
        } catch (Throwable t) {
            refused.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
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
        if (!refused.isEmpty()) {
            System.out.println("[" + REFUSED + "] FAIL " + String.join("; ", refused));
            throw new AssertionError(REFUSED + ": " + String.join("; ", refused));
        }
        System.out.println("[" + REFUSED + "] PASS");
    }

    private static void skipBoth(String why) {
        Scenario.skipped(REFUSED, why);
    }

    private static void body(ClientGameTestContext ctx, List<String> refused) {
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
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        List<SimAutoClearTests.Room> mobRooms = new ArrayList<>();
        for (SimAutoClearTests.Room r : SimAutoClearTests.floor(ctx)) {
            if (r.mob()) {
                mobRooms.add(r);
            }
        }
        mobRooms.sort((a, b) -> Double.compare(SimAutoClearTests.dist(me, a), SimAutoClearTests.dist(me, b)));
        for (SimAutoClearTests.Room r : mobRooms) {
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "markCleared", new Class<?>[]{String.class},
                    new Object[]{r.name()}));
        }
        ctx.waitTicks(5);
        ctx.runOnClient(mc -> {
            Object cfg = ModUnderTest.config(AUTO_CONFIG);
            ModUnderTest.set(cfg, "setEnabled", true);
            ModUnderTest.set(cfg, "setHyperionHops", true);
        });
        SimAutoClearTests.setMode(ctx, "ANY_MOB_ROOM", "HYPERION");
        for (SimAutoClearTests.Room room : mobRooms) {
            if (room.name().equals(SimAutoClear1020Tests.standingIn(ctx))) {
                continue;
            }
            double[] c = ctx.computeOnClient(mc -> center(room.name()));
            if (c == null) {
                continue;
            }
            AtomicReference<BlockPos[]> spot = new AtomicReference<>();
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                server.execute(() -> spot.set(new BlockPos[]{
                        SimAutoClear1020Tests.floorNear(server.overworld(), c[0], c[2], (int) c[1], 0, 0)}));
            });
            ctx.waitFor(mc -> spot.get() != null, 200);
            BlockPos in = spot.get()[0];
            if (in == null || !room.name().equals(ctx.computeOnClient(mc ->
                    SimAutoClear1020Tests.roomNameAt(in.getX() + 0.5, in.getZ() + 0.5)))) {
                continue;
            }
            one(ctx, false, room, in, refused);   // gets him into the room: an etherwarp trip and a kill, nothing judged but that
            if (!refused.isEmpty()) {
                return;
            }
            leapCase(ctx, room, in, refused);
            return;
        }
        refused.add("setup: no mob room to stand in");
    }

        /** One clear of {@code room} with a starred zombie on {@code in}: the trip into the room, not judged but for the kill. */
    private static boolean one(ClientGameTestContext ctx, boolean unused, SimAutoClearTests.Room room, BlockPos in,
                            List<String> failures) {
        String name = REFUSED + " (trip in)";
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room.name()}));
        UUID[] pair = spawnZombie(ctx, in);
        if (pair == null) {
            failures.add("could not spawn the zombie in " + room.name());
            return false;
        }
        ctx.waitTicks(20);
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, name, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> { });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room.name(),
                false, pair[0], in)));
        System.out.println("[" + name + "] RESULT trip in: mob " + alive.get(pair[0]) + ", " + r.ticks + " tick(s), onDone="
                + done.get() + " onGiveUp=" + gaveUp.get());
        if (!"dead".equals(alive.get(pair[0]))) {
            failures.add("setup: the trip-in zombie in " + room.name() + " was not killed");
        }
        return true;
    }

    private static UUID[] spawnZombie(ClientGameTestContext ctx, BlockPos at) {
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, at, k});
        });
        ctx.waitTicks(3);
        return SimAutoClear1020Tests.newestPair(ctx, pairs);
    }

    /** The case: a starred zombie 3-12 blocks off (nearest 7), the leap, Auto Clear started on the room under it. */
    private static void leapCase(ClientGameTestContext ctx, SimAutoClearTests.Room room, BlockPos in,
                                 List<String> failures) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room.name()}));
        List<BlockPos> spots = SimAutoClear1020Tests.spreadSpots(ctx, room, 40, 1.0);
        Vec3 me = ctx.computeOnClient(mc -> mc.player.position());
        BlockPos at = null;
        double best = Double.MAX_VALUE;
        for (BlockPos s : spots) {
            double d = Math.sqrt(s.distToCenterSqr(me));
            if (d >= 3.0 && d <= 12.0 && Math.abs(d - 7.0) < best) {
                best = Math.abs(d - 7.0);
                at = s;
            }
        }
        if (at == null) {
            at = in; // the trip-in zombie's own floor spot (Quad Lava had no spread spot 3-12 blocks off)
        }
        UUID[] pair = spawnZombie(ctx, at);
        if (pair == null) {
            failures.add("setup: could not spawn the zombie in " + room.name());
            return;
        }
        ctx.waitTicks(20);
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room.name()}));
        ctx.waitTicks(20);
        boolean roomOpen = !(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_ROOM_STATE,
                "isCleared", new Class<?>[]{String.class}, new Object[]{room.name()}));
        if (!roomOpen) {
            failures.add("setup: " + room.name() + " is still marked cleared with the zombie in it");
            return;
        }
        boolean hasDefend = ctx.computeOnClient(mc -> {
            try {
                ModUnderTest.staticCall(DEFEND, "leapHits");
                return true;
            } catch (RuntimeException | Error e) {
                return false;
            }
        });
        int hits0 = hasDefend ? leapHits(ctx) : 0;
        long recorder0 = ctx.computeOnClient(mc -> ((Number) ModUnderTest.staticCall(
                "com.killer560.hub.util.SessionRecorderSink", "tick")).longValue());
        boolean leapt = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(LEAP, "leap",
                new Class<?>[]{Minecraft.class, int.class}, new Object[]{mc, LEAP_TICKS}));
        ctx.waitTicks(2);
        boolean refusing = ctx.computeOnClient(mc -> !mc.level.getWorldBorder().isWithinBounds(mc.player.blockPosition()));
        int[] leapEndedAt = {-1};
        Set<Integer> assassinIds = new java.util.TreeSet<>();
        long mark = LogTap.mark();
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        dev.testkit.harness.WireCapture.start();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, REFUSED, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
                    ctx.runOnClient(mc -> {
                        for (var p : mc.level.players()) {
                            if ("Shadow Assassin".equals(p.getName().getString())) {
                                assassinIds.add(p.getId());
                            }
                        }
                    });
                    if (leapEndedAt[0] < 0 && !(Boolean) ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(LEAP,
                            "leaping"))) {
                        leapEndedAt[0] = t;
                    }
                });
        dev.testkit.harness.WireCapture.stop();
        // An entity attack is ServerboundAttackPacket on 26.3 (PacketWatch's interact count misses it), the interact on 26.2.
        int attacks = 0;
        for (var x : dev.testkit.harness.WireCapture.snapshot()) {
            String n = (x.type() + " " + x.className()).toLowerCase(Locale.ROOT).replace("_", "");
            if (n.contains("attackpacket") || n.contains("interactpacket")) {
                attacks++;
            }
        }
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room.name(),
                false, pair[0], at)));
        int hits = hasDefend ? leapHits(ctx) - hits0 : 0;
        // The hits' ticks and targets, and every weapon use's tick (Auto Clear's "[RightClick] use seq" lines carry none:
        // the uses are counted from the mod's held-use log, Auto Clear's press ticks).
        List<long[]> list = new ArrayList<>();
        if (hasDefend) {
            ctx.runOnClient(mc -> {
                @SuppressWarnings("unchecked")
                List<long[]> h = (List<long[]>) ModUnderTest.staticCall(DEFEND, "hits");
                for (long[] x : h) {
                    if (x[0] >= recorder0 && x[2] == 1) {
                        list.add(x);
                    }
                }
            });
        }
        Set<Long> ids = new java.util.TreeSet<>();
        for (long[] x : list) {
            ids.add(x[1]);
        }
        StringBuilder sb = new StringBuilder();
        for (int id : assassinIds) {
            sb.append(id).append(' ');
        }
        String assassins = sb.toString().trim();
        int meleeLines = 0;
        int usesAfterLeap = 0;
        for (String l : LogTap.since(mark)) {
            if (l.contains("[AutoClear] melee the Shadow Assassin")) {
                meleeLines++;
            }
            if (meleeLines > 0 && l.contains("[RightClick] use seq")) {
                usesAfterLeap++;
            }
        }
        String line = String.format(Locale.US, "RESULT %s in %s: leap sent %s, border refusing %s, leap over at t=%d, melee "
                        + "hits %d on ids %s (assassins %s), zombie %s, onDone=%s onGiveUp=%s, %d tick(s), item uses %d, "
                        + "entity attacks on the wire %d, uses after the first hit %d", REFUSED, room.name(), leapt, refusing,
                leapEndedAt[0], hits, ids, assassins, alive.get(pair[0]), done.get(), gaveUp.get(), r.ticks, r.uses,
                attacks, usesAfterLeap);
        System.out.println("[" + REFUSED + "] " + line);
        if (!leapt || !refusing) {
            failures.add("setup: the leap did not refuse his block: " + line);
            return;
        }
        if (!hasDefend) {
            failures.add("no melee: this jar has no DefendMelee: " + line);
            return;
        }
        if (hits < 2) {
            failures.add("fewer than 2 melee hits on the Shadow Assassin during its leap: " + line);
        }
        for (Long id : ids) {
            if (!(" " + assassins + " ").contains(" " + id + " ")) {
                failures.add("a leap hit went on entity " + id + ", not a Shadow Assassin: " + line);
            }
        }
        if (attacks < hits) {
            failures.add("fewer entity attacks on the wire than melee hits: " + line);
        }
        if (!"dead".equals(alive.get(pair[0]))) {
            failures.add("the zombie was not killed once the leap was over: " + line);
        }
        if (usesAfterLeap == 0) {
            failures.add("Auto Clear never used its weapon again after the leap: " + line);
        }
    }

    private static int leapHits(ClientGameTestContext ctx) {
        return ctx.computeOnClient(mc -> (Integer) ModUnderTest.staticCall(DEFEND, "leapHits"));
    }

    /** {x, y, z} of the first tile center of {@code roomName}. */
    private static double[] center(String roomName) {
        Object layout = ModUnderTest.staticCall(LAYOUT, "capture");
        int room = SimAutoClear1020Tests.roomIndex(layout, roomName);
        if (room < 0) {
            return null;
        }
        for (int tile : (int[]) ModUnderTest.call(layout, "tiles", new Class<?>[]{int.class}, new Object[]{room})) {
            BlockPos c = (BlockPos) ModUnderTest.staticCall(LAYOUT, "cellCenter", new Class<?>[]{int.class},
                    new Object[]{tile});
            return new double[]{c.getX() + 0.5, c.getY(), c.getZ() + 0.5};
        }
        return null;
    }
}
