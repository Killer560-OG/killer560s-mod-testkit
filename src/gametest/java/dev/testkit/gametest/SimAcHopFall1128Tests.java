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
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * <b>1128-sim-ac-hop-fall</b> (mod rlfb-falldrop; his 11-27 11:18 PM run: a Hyperion hop "toward it" in Dragon ended 6
 * blocks up and he stood 13 ticks falling before the second hop, one in Pipes ended over the pit and fell 30 blocks; both
 * were priced "2 hop(s) ~6 ticks" against a trip). The harness carves an arena into a mob room: he stands on a pad behind
 * a one-block lip, a pit 6 deep starts past the lip and a starred zombie stands on its floor 17 blocks away, two hops
 * off and not one warp off (the lip hides the pit floor). Asserted: the zombie dies, Auto Clear sent uses, and he spent
 * at most {@value #MAX_LANDING_TICKS} ticks on "landing" (falling with nothing sent). An origin jar hops over the pit
 * and falls.
 * <p>
 * <b>1126-sim-ac-settlehop</b> (mod acoptimal-1126b): in the air the Hyperion hop count for the next mob is worked out from
 * where he will stand. He comes down slowly behind a wall two blocks high: over it from the air, his eye in it once he
 * stands, so the two counts always differ. (On a whole floor they do 3 times in 535 since the landing is exact.) Asserted:
 * the two counts differ on the tick, {@code AutoClearFeature.settledHopCounts} went up, no hop went for the count from the
 * air, and the zombie dies.
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcHopFall1128Tests implements FabricClientGameTest {

    static final String REFUSED = "1128-sim-ac-hop-fall";
    static final String SETTLEHOP = "1126-sim-ac-settlehop";
    /** Feet over the ground when the clear starts: under 5 ticks of fall, the eye still over the wall. */
    private static final double SETTLE_FROM = 0.74;
    private static final double SETTLE_TO = 0.45;
    private static String name = REFUSED;
    private static final int MAX_LANDING_TICKS = 3;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String SIM_ABILITIES = "com.killer560.hub.roomsim.SimAbilities";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";

    @Override
    public void runTest(ClientGameTestContext ctx) {
        for (String n : new String[]{REFUSED, SETTLEHOP}) {
            if (!System.getProperty("testkit.scenario", "").isBlank() && !Scenario.skip(n)) {
                name = n;
                try {
                    arena(ctx);
                } catch (RuntimeException | AssertionError e) {   // one red row must not leave the other unrun
                    dev.testkit.harness.SuiteVerdict.fail(n, e);
                }
            }
        }
    }

    private void arena(ClientGameTestContext ctx) {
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
        ctx.waitFor(mc -> (Boolean) ModUnderTest.staticCall(ROOM_LIBRARY, "isReady"), 2400);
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
            System.out.println("[" + name + "] FAIL " + String.join("; ", refused));
            throw new AssertionError(name + ": " + String.join("; ", refused));
        }
        System.out.println("[" + name + "] PASS");
    }

    private static void skipBoth(String why) {
        Scenario.skipped(name, why);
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
        FloorChunks.await(ctx);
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
            if (in == null) {
                continue;
            }
            int cx = (int) Math.floor(c[0]);
            int cz = (int) Math.floor(c[2]);
            int f = in.getY();
            BlockPos pad = new BlockPos(cx - 12, f, cz);
            boolean settle = name.equals(SETTLEHOP);
            BlockPos mob = settle ? new BlockPos(cx + 2, f, cz) : new BlockPos(cx + 5, f - 6, cz);
            if (!room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(pad.getX() + 0.5, cz + 0.5)))
                    || !room.name().equals(ctx.computeOnClient(mc -> SimAutoClear1020Tests.roomNameAt(cx + 13.5, cz + 0.5)))) {
                continue;
            }
            ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                    new Object[]{room.name()}));
            carve(ctx, cx, cz, f);
            ctx.waitTicks(20);
            Vec3 target = new Vec3(pad.getX() + 0.5, pad.getY(), pad.getZ() + 0.5);
            ctx.runOnClient(mc -> {
                var server = mc.getSingleplayerServer();
                UUID id = mc.player.getUUID();
                server.execute(() -> {
                    var sp = server.getPlayerList().getPlayer(id);
                    if (sp != null) {
                        sp.teleportTo(server.overworld(), target.x, target.y, target.z,
                                java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                                        net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false);
                    }
                });
            });
            for (int i = 0; i < 100 && !ctx.computeOnClient(mc -> mc.player.onGround()
                    && mc.player.position().distanceTo(target) < 0.1); i++) {
                ctx.waitTicks(1);
            }
            ctx.waitTicks(40);
            if (!ctx.computeOnClient(mc -> mc.player.onGround() && mc.player.position().distanceTo(target) < 0.1)) {
                refused.add("setup: he does not stand on the pad at " + pad.toShortString());
                return;
            }
            one(ctx, room, mob, refused);
            return;
        }
        refused.add("setup: no mob room whose first tile holds the arena");
    }

    /** The arena: flat ground at f-1 with 4 of air over it, a pit 6 deep past a one-block lip (server thread, waited). */
    private static void carve(ClientGameTestContext ctx, int cx, int cz, int f) {
        AtomicReference<Boolean> done = new AtomicReference<>();
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            server.execute(() -> {
                var level = server.overworld();
                var stone = net.minecraft.world.level.block.Blocks.STONE.defaultBlockState();
                var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
                for (int x = cx - 13; x <= cx + 13; x++) {
                    for (int z = cz - 4; z <= cz + 4; z++) {
                        boolean pit = !name.equals(SETTLEHOP) && x >= cx - 9 && x <= cx + 12 && Math.abs(z - cz) <= 2;
                        for (int y = f - 7; y <= f + 3; y++) {
                            boolean solid = pit ? y == f - 7 : y <= f - 1;
                            level.setBlock(new BlockPos(x, y, z), solid ? stone : air, 3);
                        }
                    }
                }
                for (int z = cz - 3; z <= cz + 3; z++) {
                    if (name.equals(SETTLEHOP)) {
                        level.setBlock(new BlockPos(cx - 11, f, z), stone, 3);
                        level.setBlock(new BlockPos(cx - 11, f + 1, z), stone, 3);
                    } else {
                        level.setBlock(new BlockPos(cx - 10, f, z), stone, 3);
                    }
                }
                done.set(true);
            });
        });
        ctx.waitFor(mc -> done.get() != null, 200);
    }

    /** One clear of {@code room} with a starred zombie on {@code in}, counting the ticks he falls with nothing sent. */
    private static void one(ClientGameTestContext ctx, SimAutoClearTests.Room room, BlockPos in, List<String> failures) {
        int pairs = SimAutoClear1020Tests.starredPairCount(ctx);
        ctx.runOnClient(mc -> {
            Object k = ModUnderTest.enumValue(SIM_MOBS + "$Kind", "ZOMBIE");
            ModUnderTest.staticCall(SIM_MOBS, "spawnStarred", new Class<?>[]{Minecraft.class, BlockPos.class,
                    k.getClass()}, new Object[]{mc, in, k});
        });
        ctx.waitTicks(3);
        UUID[] pair = SimAutoClear1020Tests.newestPair(ctx, pairs);
        if (pair == null) {
            failures.add("could not spawn the zombie in " + room.name());
            return;
        }
        ctx.waitTicks(20);
        int hops0 = counter(ctx, "hopCasts");
        int settled0 = counter(ctx, "settledHopCounts");
        if (name.equals(SETTLEHOP)) {
            comeDown(ctx, pair[0], failures);
        }
        Vec3[] was = {ctx.computeOnClient(mc -> mc.player.position())};
        double padX = was[0].x;
        double padZ = was[0].z;
        boolean[] padHop = {false};
        int[] landing = {0, 0};
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, name, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
            String status = ctx.computeOnClient(mc -> (String) ModUnderTest.staticCall(AUTO, "status"));
            boolean air = ctx.computeOnClient(mc -> !mc.player.onGround());
            if (status.endsWith("| landing") || status.contains("| waiting to land")) {
                landing[0]++;
            }
            if (air) {
                landing[1]++;
            }
            if (counter(ctx, "hopCasts") > hops0 && Math.hypot(was[0].x - padX, was[0].z - padZ) < 0.5) {
                padHop[0] = true;
            }
            was[0] = ctx.computeOnClient(mc -> mc.player.position());
        });
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room.name(),
                false, pair[0], in)));
        int hops = counter(ctx, "hopCasts") - hops0;
        String line = String.format(Locale.US, "RESULT %s in %s: mob %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d, hop casts"
                + " %d, ticks on 'landing' %d, ticks off the ground %d, hop counts the landing changed %d", name, room.name(), alive.get(pair[0]),
                done.get(), gaveUp.get(), r.ticks, r.uses, hops, landing[0], landing[1],
                counter(ctx, "settledHopCounts") - settled0);
        System.out.println("[" + name + "] " + line);
        if (!"dead".equals(alive.get(pair[0])) || done.get() == null) {
            failures.add("the zombie was not killed: " + line);
        }
        if (r.uses == 0) {
            failures.add("Auto Clear sent no use packet: " + line);
        }
        if (name.equals(SETTLEHOP)) {
            if (counter(ctx, "settledHopCounts") - settled0 < 1) {
                failures.add("the hop count was not worked out from the landing: " + line);
            }
            if (padHop[0]) {
                failures.add("a hop went from behind the wall, for the count from the air: " + line);
            }
        }
        if (landing[0] > MAX_LANDING_TICKS) {
            failures.add("he stood " + landing[0] + " ticks falling after a hop (limit " + MAX_LANDING_TICKS + "): " + line);
        }
    }

    /** Lifts him off the pad under Slow Falling and returns with his eye over the wall, the two counts seen to differ. */
    private static void comeDown(ClientGameTestContext ctx, UUID mob, List<String> failures) {
        Vec3 pad = ctx.computeOnClient(mc -> mc.player.position());
        ctx.runOnClient(mc -> {
            var server = mc.getSingleplayerServer();
            UUID id = mc.player.getUUID();
            server.execute(() -> {
                var sp = server.getPlayerList().getPlayer(id);
                sp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.SLOW_FALLING, 40));
                sp.teleportTo(server.overworld(), pad.x, pad.y + 0.95, pad.z, java.util.Set.of(net.minecraft.world.entity.Relative.Y_ROT,
                        net.minecraft.world.entity.Relative.X_ROT), 0f, 0f, false);
            });
        });
        double[] up = {0};
        for (int i = 0; i < 60; i++) {
            ctx.waitTicks(1);
            double y = ctx.computeOnClient(mc -> mc.player.position().y - pad.y);
            up[0] = Math.max(up[0], y);
            if (up[0] > SETTLE_FROM && y <= SETTLE_FROM) {
                break;
            }
        }
        String counts = ctx.computeOnClient(mc -> {
            Vec3 feet = mc.player.position();
            for (var e : mc.level.entitiesForRendering()) {
                if (e.getUUID().equals(mob)) {
                    int air = hops(mc, feet, e.getBoundingBox());
                    int land = hops(mc, pad, e.getBoundingBox());
                    System.out.printf(Locale.US, "[%s] %.2f over the ground (on it %s): %d hop(s) from the air, %d from the landing%n",
                            name, feet.y - pad.y, mc.player.onGround(), air, land);
                    return feet.y - pad.y < SETTLE_TO || mc.player.onGround() ? "he is " + (feet.y - pad.y) + " over the ground"
                            : air == land ? "both counts are " + air : null;
                }
            }
            return "the client has no zombie";
        });
        if (counts != null) {
            failures.add("setup: " + counts);
        }
    }

    private static int hops(Minecraft mc, Vec3 feet, net.minecraft.world.phys.AABB mob) {
        return (Integer) ModUnderTest.staticCall("com.killer560.hub.autoclear.WeaponReach", "hyperionHopsNeeded",
                new Class<?>[]{net.minecraft.world.level.Level.class, net.minecraft.world.entity.player.Player.class, Vec3.class,
                        net.minecraft.world.phys.AABB.class, int.class}, new Object[]{mc.level, mc.player, feet, mob, 4});
    }

    /** A counter of the mod's, or 0 on a jar that does not have it. */
    private static int counter(ClientGameTestContext ctx, String name) {
        return ctx.computeOnClient(mc -> {
            try {
                return (Integer) ModUnderTest.staticCall(AUTO, name);
            } catch (RuntimeException | Error e) {
                return 0;
            }
        });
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
