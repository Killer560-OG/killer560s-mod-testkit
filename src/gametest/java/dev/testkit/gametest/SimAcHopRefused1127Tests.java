package dev.testkit.gametest;

import dev.testkit.compat.McCompat;
import dev.testkit.gametest.mod.Mod;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>1127-sim-ac-hop-refused</b> (mod rlf1127-hopblock; his 11-27 F7 run, Double Diamond: the server answered a held
 * Hyperion hop with "There are blocks in the way!" four times and its target died, yet the use stayed held to the 12-tick
 * timeout, 14 ticks). Auto Clear is first sent into a mob room (a trip and a kill, not judged), then stands on a full
 * block with a starred zombie 9-16 blocks away in the open, and the sim refuses every Wither Impact dash
 * ({@code SimAbilities.setTestRefuseWitherDashes}). Asserted: a hop was cast, Auto Clear ended it on the refusal
 * ({@code hopsRefused}) within {@value #MAX_HOP_TICKS} ticks, the zombie died and the room finished. An origin jar has
 * neither the knob nor the counter: its hop lands and the case fails on "no hop was refused".
 */
@dev.testkit.harness.RequiresMod("killer560smod")
public class SimAcHopRefused1127Tests implements FabricClientGameTest {

    static final String REFUSED_CASE = "1127-sim-ac-hop-refused";
    /**
     * Mod ac-auditfix-1210 (hophop-1205; his 12-02 Dome): the same, but the server moves him 5 blocks along the refused
     * hop's look. That is the hop's own landing, never a "server correction".
     */
    static final String MOVED = "1210-sim-ac-hopmoved";
    private static String REFUSED = REFUSED_CASE;
    private static final int MAX_HOP_TICKS = 6;
    private static final String SIM_STATE = "com.killer560.hub.roomsim.SimState";
    private static final String SIM_MOBS = "com.killer560.hub.roomsim.SimMobs";
    private static final String SIM_ITEMS = "com.killer560.hub.roomsim.SimItems";
    private static final String SIM_ROOM_STATE = "com.killer560.hub.roomsim.SimRoomState";
    private static final String SIM_ABILITIES = "com.killer560.hub.roomsim.SimAbilities";
    private static final String ROOM_LIBRARY = "com.killer560.hub.roomsim.RoomLibrary";
    private static final String FLOOR_GEN = "com.killer560.hub.roomsim.SimFloorGen";
    private static final String SIM_FLOOR = "com.killer560.hub.roomsim.SimMobFloor";
    private static final String LAYOUT = "com.killer560.hub.livemap.DungeonLayout";
    private static final String LIVE_MAP_CONFIG = "com.killer560.hub.livemap.LiveMapConfig";
    private static final String AUTO = "com.killer560.hub.autoclear.AutoClearFeature";
    private static final String AUTO_CONFIG = "com.killer560.hub.autoclear.AutoClearConfig";
    static final Pattern ENDED = Pattern.compile("the Hyperion hop toward .* ended after (\\d+) tick");

    @Override
    public void runTest(ClientGameTestContext ctx) {
        if (System.getProperty("testkit.scenario", "").isBlank()) {
            return;
        }
        for (String name : new String[]{REFUSED_CASE, MOVED}) {
            if (!Scenario.skip(name)) {
                REFUSED = name;
                runCase(ctx);
            }
        }
    }

    private void runCase(ClientGameTestContext ctx) {
        ModUnderTest.require("killer560smod");
        if (!Mod.isCheat()) { // Auto Clear is cheat build only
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
        // The mob floor on whatever ran before (an earlier mob-floor case leaves it on; off, entering a room clears it), and
        // its wither doors opened in body(): behind one Auto Clear waits for a key the whole case. This measures hops.
        boolean mobFloor = ctx.computeOnClient(mc -> (Boolean) ModUnderTest.staticCall(SIM_FLOOR, "isEnabled"));
        setMobFloor(ctx, true);
        List<String> refused = new ArrayList<>();
        try {
            body(ctx, refused);
        } catch (Throwable t) {
            refused.add("scenario threw: " + t);
            t.printStackTrace(System.out);
        } finally {
            setMobFloor(ctx, mobFloor);
            refuseDashes(ctx, 0);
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

    private static void setMobFloor(ClientGameTestContext ctx, boolean on) {
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_FLOOR, "setEnabled", new Class<?>[]{boolean.class}, new Object[]{on}));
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
        FloorChunks.await(ctx);
        System.out.println("[" + REFUSED + "] shut doors opened: " + SimAutoClearTests.openShutDoors(ctx));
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
            // A full block of the room with an open floor spot 9-16 blocks from it (131-sim-auto-clear's hop setup).
            BlockPos near = SimAutoClearTests.placeForHop(ctx, room.name());
            if (near.equals(BlockPos.ZERO)) {
                continue;
            }
            if (one(ctx, true, room, near, refused) || !refused.isEmpty()) {
                return;
            }   // no hop was cast from this spot (Auto Clear killed it another way): the next room
        }
        refused.add("setup: no mob room where a Hyperion hop was cast from a hop spot");
    }

    /** One clear of {@code room} with a starred zombie on {@code in}; {@code refuse}: every Wither Impact dash refused. */
    private static boolean one(ClientGameTestContext ctx, boolean refuse, SimAutoClearTests.Room room, BlockPos in,
                            List<String> failures) {
        String name = REFUSED + (refuse ? "" : " (trip in)");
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
            return false;
        }
        // Unpainted only now: the sim's checkmark sweep (every 10 ticks) may run after the clear before this one ended,
        // and it paints the room again while no live starred mob is on record.
        ctx.runOnClient(mc -> ModUnderTest.staticCall(SIM_ROOM_STATE, "clearRoom", new Class<?>[]{String.class},
                new Object[]{room.name()}));
        ctx.waitTicks(20);
        // No hop price learned on the trips before: at a dear one no hop is cast and no room can be judged.
        ctx.runOnClient(mc -> dev.testkit.gametest.mod.Mod.setField("autoclear.AutoClearFeature", "linkMean", 3.0));
        refuseDashes(ctx, refuse ? 100000 : 0);
        int hops0 = counter(ctx, "hopCasts");
        int refused0 = counter(ctx, "hopsRefused");
        long mark = LogTap.mark();
        AtomicReference<String> done = new AtomicReference<>();
        AtomicReference<String> gaveUp = new AtomicReference<>();
        boolean move = refuse && REFUSED.equals(MOVED);
        boolean[] moved = {false};
        Vec3[] hop = new Vec3[2];
        int[] waited = {0};
        SimAutoClearTests.Result r = SimAutoClear1020Tests.runCaseWith(ctx, name, () -> ModUnderTest.staticCall(
                AUTO, "clearRoom", new Class<?>[]{String.class, Runnable.class, Consumer.class},
                new Object[]{room.name(), (Runnable) () -> done.set("done"), (Consumer<String>) gaveUp::set}), t -> {
            if (move && !moved[0] && counter(ctx, "hopsRefused") > refused0) {
                if (warpInFlight(ctx, hop)) {
                    waited[0]++;
                } else {
                    moved[0] = true;
                    moveAlongHop(ctx, hop);
                }
            }
        });
        refuseDashes(ctx, 0);
        Map<UUID, String> alive = SimAutoClearTests.aliveReport(ctx, List.of(new SimAutoClearTests.Placed(room.name(),
                false, pair[0], in)));
        int hops = counter(ctx, "hopCasts") - hops0;
        int refusedHops = counter(ctx, "hopsRefused") - refused0;
        int longest = 0;
        for (String l : LogTap.since(mark)) {
            Matcher m = ENDED.matcher(l);
            if (m.find()) {
                longest = Math.max(longest, Integer.parseInt(m.group(1)));
            }
        }
        String line = String.format(Locale.US, "RESULT %s in %s: mob %s, onDone=%s onGiveUp=%s, %d tick(s), uses %d, hop casts"
                + " %d, hops refused %d (longest held %d)", name, room.name(), alive.get(pair[0]),
                done.get(), gaveUp.get(), r.ticks, r.uses, hops, refusedHops, longest);
        System.out.println("[" + name + "] " + line);
        if (!"dead".equals(alive.get(pair[0])) || done.get() == null) {
            failures.add("the zombie was not killed: " + line);
        }
        if (r.uses == 0) {
            failures.add("Auto Clear sent no use packet: " + line);
        }
        if (refuse && hops >= 1) {
            if (refusedHops < 1) {
                failures.add("no hop was refused (hops " + hops + "): " + line);
            } else if (longest > MAX_HOP_TICKS) {
                failures.add("a refused hop was held " + longest + " ticks (limit " + MAX_HOP_TICKS + "): " + line);
            }
        }
        if (move && hops >= 1 && refusedHops >= 1) {
            boolean own = false;
            List<String> corrections = new ArrayList<>();
            for (String l : LogTap.since(mark)) {
                own |= l.contains("the refused Hyperion hop moved him after all");
                if (l.contains("[AutoClear] server correction")) {
                    corrections.add(l.substring(l.indexOf("[AutoClear]")));
                }
            }
            System.out.println("[" + name + "] moved " + moved[0] + " (" + waited[0] + " tick(s) after the trip's own warp went),"
                    + " own landing logged " + own + ", corrections " + corrections);
            if (!moved[0] || !own || !corrections.isEmpty()) {
                failures.add("the refused hop's own landing: moved " + moved[0] + ", seen as its landing " + own
                        + ", corrections " + corrections);
            }
        }
        return hops >= 1;
    }

    /**
     * Right after the refusal: the position packet Hypixel sends 5 blocks along the refused hop, while Auto Clear is
     * between actions (his log: "during IDLE"). The sim cannot time a server teleport into that gap (Auto Clear starts
     * the next trip on the refusal's own tick), so the trip is cancelled and the packet's two inputs are fed to the real
     * handler in one client call; his position is put back after. Never with the trip's warp still out: the next trip then
     * sends the same warp again, the server casts it from the first one's landing, and only a block behind that stops him.
     */
    private static void moveAlongHop(ClientGameTestContext ctx, Vec3[] hop) {
        ctx.runOnClient(mc -> {
            String ac = "autoclear.AutoClearFeature";
            Vec3 from = hop[0];
            Vec3 look = hop[1];
            Vec3 flat = new Vec3(look.x, 0, look.z).normalize();
            Vec3 was = mc.player.position();
            Mod.staticCall("livemap.autoclear.ClearExecutor", "cancel");
            Mod.setField(ac, "phase", Mod.enumValue(ac + "$Phase", "IDLE"));
            // what the packet mixin does, then where the server puts him
            Mod.staticCall(ac, "onServerPositionPacket");
            Vec3 to = from.add(flat.scale(5.0));
            if (to.distanceTo(was) < 1.0) {
                to = from.add(flat.scale(3.0));   // a packet that hardly moves him is no move
            }
            mc.player.setPos(to.x, from.y, to.z);
            Mod.staticCall(ac, "checkPositionPackets", mc, mc.player);
            mc.player.setPos(was.x, was.y, was.z);
        });
    }

    /** The next {@code n} Wither Impact dashes are refused, those of casts straight down counted too. */
    /**
     * A warp of the trip after the refusal is unanswered, or was answered this very tick (Auto Clear takes any packet of
     * that tick for it). {@code hop} gets the refused hop's start and look the first time.
     */
    private static boolean warpInFlight(ClientGameTestContext ctx, Vec3[] hop) {
        return ctx.computeOnClient(mc -> {
            if (hop[0] == null) {
                hop[0] = (Vec3) Mod.field("autoclear.AutoClearFeature", "hopStart");
                hop[1] = (Vec3) Mod.field("autoclear.AutoClearFeature", "hopLook");
            }
            String ex = "livemap.autoclear.ClearExecutor";
            return (Boolean) Mod.staticCall(ex, "warpInFlight")
                    || Mod.staticCall(ex, "lastFastArrivalTick").equals(Mod.staticCall(ex, "clientTick"));
        });
    }

    static void refuseDashes(ClientGameTestContext ctx, int n) {
        ctx.runOnClient(mc -> {
            try {
                ModUnderTest.staticCall(SIM_ABILITIES, "setTestRefuseWitherDashes", new Class<?>[]{int.class},
                        new Object[]{n});
            } catch (RuntimeException | Error e) {
                // a jar before rlf1127-hopblock has no knob: the case then fails on "no hop was refused"
            }
        });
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
