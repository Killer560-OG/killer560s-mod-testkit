package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Auto Clear's spawn spot trip (ac-roompredict-1202, cheat jar only): with a Hyperion, a room none
 * of whose mobs is in sight is reached at the block its spawn spots are cleared from. The Hx server has no dungeon, so two
 * one-tile rooms 32 blocks apart are written into the live map's grid (identity, rotation, spawn boxes by putForTest) over a
 * real flat floor, and {@code AutoClearFeature.clearRoom} sends him from one to the other and back. Neither ever holds a mob,
 * so the mod may not think that anybody has stood by one long enough for its mobs to exist ({@link #unmade}): it would take
 * the empty spots in sight for spent and make no trip to them. Each trip starts with him standing ({@link #stoodUp}).
 * <ul>
 *   <li>1202-hx-spawntrip-same-&lt;idle|use|attack|swap|click|tp&gt;: his right click, a hit on an interaction entity round
 *       him, a hotbar scroll, an inventory click or the server's teleport accept in the trip's ticks.</li>
 *   <li>1202-hx-spawntrip-same-rerun: the clear is stopped and the next one started inside the same tick.</li>
 * </ul>
 * Each wants: {@code AutoClearFeature.spawnTrips} rose by 3 or more, 3 or more warps landed on the server, one server tick
 * or more carried both the feature's packet and his (SHARE), and GrimAC (default and experimental checkouts) silent.
 * Names: 1202-hx-spawntrip-same-idle, 1202-hx-spawntrip-same-use, 1202-hx-spawntrip-same-attack,
 * 1202-hx-spawntrip-same-swap, 1202-hx-spawntrip-same-click, 1202-hx-spawntrip-same-tp, 1202-hx-spawntrip-same-rerun.
 *
 * <p>1202-hx-doorlook-same-&lt;the same seven&gt; (ac-doorpredict-1202): the same stage and player actions round Dungeons
 * Autopilot's look at a predicted door, sent with the calls AutoSecretFeature.etherPathTo makes (ClearExecutor.etherPath,
 * then endOnLanding). Names: 1202-hx-doorlook-same-idle, 1202-hx-doorlook-same-use, 1202-hx-doorlook-same-attack,
 * 1202-hx-doorlook-same-swap, 1202-hx-doorlook-same-click, 1202-hx-doorlook-same-tp, 1202-hx-doorlook-same-rerun.
 *
 * <p>1223-hx-roam-same-&lt;the same seven&gt; (starsearch-1223): room B is three tiles long with a spawn spot in the first and
 * one in the last, 64 blocks on. He lands at the first and stands there until the room's mobs would exist and have been sent;
 * then the trip to the other goes, and only the packets of that trip count as the feature's. Each wants 3 or more; use and
 * attack want its uses beside his clicks, never one in the tick of a click. His uses go while that trip runs only: with the
 * Void in hand and no sneak down each is a dash of 12 blocks, which would take him to the last tile first. Names:
 * 1223-hx-roam-same-idle, 1223-hx-roam-same-use, 1223-hx-roam-same-attack, 1223-hx-roam-same-swap,
 * 1223-hx-roam-same-click, 1223-hx-roam-same-tp, 1223-hx-roam-same-rerun.
 *
 * <p>1223-hx-handover-same-&lt;the same seven&gt; (aclt-handover-1223): the same trips, each clear handed over by Auto Secret's
 * own START at the end of a last-node wait; out of room B that wait has a chest to see first (15 ticks). The trip's sneak must
 * go in the tick the hand-over or the wait begins (origin: 2 ticks after the hand-over). rerun hands over twice in the tick.
 * Names: 1223-hx-handover-same-idle, 1223-hx-handover-same-use, 1223-hx-handover-same-attack, 1223-hx-handover-same-swap,
 * 1223-hx-handover-same-click, 1223-hx-handover-same-tp, 1223-hx-handover-same-rerun.
 *
 * <p>1223-hx-handover-same-essence: Secret Aura's click on the room's last secret, an essence, ends the last-node wait, with
 * a starred mob beside him, so the hand-over is in the click's own tick. Auto Clear's swap to the Hyperion must not follow the
 * click there (GrimAC PacketOrderE; the first build of the branch did that): it goes a tick later.
 */
final class HxAcSpawnTrip1202Cases {

    static final String AC = "autoclear.AutoClearFeature";
    static final String CFG = "autoclear.AutoClearConfig";
    static final String EXEC = "livemap.autoclear.ClearExecutor";
    private static final String AS = "autosecret.AutoSecretFeature";
    static final String AURA_CFG = "cheatutils.CheatUtilsConfig";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final String BRD = "bloodrush.BloodRushData";
    private static final String STOOD = "instaclearwarning.BlockInstaClear";
    static final String[] ROOMS = {"Testkit Trip A", "Testkit Trip B"};
    /** The roam cases: room B's further tiles; its second spawn spot is in the last one. */
    private static final int[] MORE = {4, 6};
    private static boolean roam;
    /** Room B is three tiles from A, two warps, instead of next to it, and every way-out search is held back {@link #EXIT_MS}. */
    private static boolean far;
    private static final long EXIT_MS = 300L;
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String HYPE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]";

    private HxAcSpawnTrip1202Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp", "rerun"}) {
            s.test("1202-hx-spawntrip-same-" + a, c -> same(c, a, false));
            s.test("1202-hx-doorlook-same-" + a, c -> same(c, a, true));
            s.test("1223-hx-roam-same-" + a, c -> {
                roam = true;
                try {
                    same(c, a, false);
                } finally {
                    roam = false;
                }
            });
            s.test("1223-hx-handover-same-" + a, c -> {
                hand = true;
                try {
                    same(c, a, false);
                } finally {
                    hand = false;
                    again = null;
                }
            });
            // Mod aclt-spawnexit-1223: the trip goes before its way-out check is in, its warp into the room waits for it.
            s.test("1223-hx-spawnexit-same-" + a, c -> {
                far = true;
                int view = c.onClient(mc -> mc.options.renderDistance().get());
                try {
                    farSettings(c, 10, EXIT_MS);
                    same(c, a, false);
                } finally {
                    far = false;
                    farSettings(c, view, 0L);
                }
            });
        }
        s.test("1223-hx-handover-same-essence", c -> {
            hand = true;
            secretsInA = 20;   // never all counted, so the wait also sees an essence nobody has clicked yet
            try {
                essence(c);
            } finally {
                hand = false;
                secretsInA = 0;
            }
        });
    }

    private static int secretsInA;
    /** What left since the round began, in order: click (on a block), slot, end (of the client tick), and handed, once Auto Clear runs. */
    private static final java.util.List<String> WIRE = new java.util.ArrayList<>();
    private static volatile boolean watch;

    private static void wire(String what) {
        synchronized (WIRE) {
            WIRE.add(what);
        }
    }

    private static void essence(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only");
            return;
        }
        java.util.function.Consumer<Packet<?>> before = dev.testkit.harness.PacketTrace.tap;
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "DoorOnly", false)
                .with(CFG, "Weapon", Mod.enumValue(CFG + "$Weapon", "HYPERION"))
                .with(AURA_CFG, "SecretAuraEnabled", false).with(AURA_CFG, "AuraEssence", true)
                .with(AURA_CFG, "AuraPauseWhileSneaking", false)) {
            stage(c, false);
            hookAgain();
            dev.testkit.harness.PacketTrace.tap = p -> {
                if (before != null) {
                    before.accept(p);
                }
                String what = p instanceof ServerboundClientTickEndPacket ? "end" : p instanceof ServerboundUseItemOnPacket ? "click"
                        : p instanceof ServerboundSetCarriedItemPacket ? "slot" : null;
                if (what != null) {
                    wire(what);
                }
            };
            BlockPos a = center(0);
            int together = 0;
            int behind = 0;
            int swapped = 0;
            for (int[] s : new int[][]{{2, 0}, {-2, 0}, {0, 2}, {0, -2}, {-2, 2}, {-2, -2}}) {
                BlockPos at = a.offset(s[0], 0, s[1]);
                String block = "setblock " + at.getX() + " " + at.getY() + " " + at.getZ();
                c.server().command(block + " minecraft:player_head[rotation=8]{profile:{id:[I;677717835,815216974,-2125861790,"
                        + "-1670195120],name:\"WitherEssence\"}}");
                c.hx().call("dungeon.starred", "x", a.getX() + 4.0, "y", 69.0, "z", a.getZ() + 3.0);
                c.waitUntil("the essence on the client", mc -> !mc.level.getBlockState(at).isAir(), 100);
                c.ctx().waitTicks(10);
                c.onClient(mc -> {
                    synchronized (WIRE) {
                        WIRE.clear();
                    }
                    watch = true;
                    Mod.call(Mod.cfg(AURA_CFG), "setSecretAuraEnabled", true);
                    handOver(ROOMS[0]);
                    return null;
                });
                c.ctx().waitTicks(16);
                java.util.List<String> sent;
                synchronized (WIRE) {
                    sent = new java.util.ArrayList<>(WIRE);
                }
                c.onClient(mc -> {
                    watch = false;
                    Mod.call(Mod.cfg(AURA_CFG), "setSecretAuraEnabled", false);
                    Mod.staticCall(AS, "stop", "round over", true);
                    Mod.staticCall(AC, "cancel");
                    Mod.staticCall(EXEC, "cancel");
                    mc.player.getInventory().setSelectedSlot(4);
                    return null;
                });
                int tick = 0;
                int click = -1;
                int handed = -1;
                int slot = -1;
                boolean clicked = false;
                boolean after = false;
                for (String w : sent) {
                    switch (w) {
                        case "end" -> {
                            tick++;
                            clicked = false;
                        }
                        case "handed" -> handed = tick;
                        case "click" -> {
                            click = click < 0 ? tick : click;
                            clicked = true;
                        }
                        default -> {
                            after |= clicked;
                            slot = slot < 0 ? tick : slot;
                        }
                    }
                }
                together += handed >= 0 && click == handed ? 1 : 0;
                behind += after ? 1 : 0;
                swapped += handed >= 0 && slot >= handed && slot - handed <= 3 ? 1 : 0;
                c.note("essence at " + s[0] + "," + s[1] + ": click in tick " + click + ", handed over in tick " + handed
                        + ", swap in tick " + slot + (after ? " BEHIND the click" : ""));
                c.server().command(block + " air");
                c.server().command("kill @e[type=zombie]");
                c.server().command("kill @e[type=armor_stand]");
                c.ctx().waitTicks(6);   // a use already on its way is answered before he is moved
                c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", 69.0, "z", a.getZ() + 0.5, "yaw", -90f, "pitch", 0f);
                c.waitUntil("back in room A", mc -> mc.player.onGround() && !offRooms(mc) && ROOMS[0].equals(here()), 100);
            }
            c.check(together >= 4, "Secret Aura's click left in the hand-over's tick in only " + together + " of 6 rounds (nothing tested)");
            c.check(swapped >= 4, "Auto Clear took the Hyperion within 3 ticks in only " + swapped + " of 6 rounds (nothing tested)");
            c.check(behind == 0, "a hotbar swap followed Secret Aura's click in its tick in " + behind + " of 6 rounds");
        } finally {
            watch = false;
            dev.testkit.harness.PacketTrace.tap = before;
            clean(c);
        }
    }

    /** Each trip begins in a fall ({@link HxAirStart1223Cases}). */
    static boolean air;
    /** The case hands its clears over through Auto Secret ({@link #handOver}). */
    private static boolean hand;
    /** rerun: the room to hand over once more in the START that hands it over, after the mod's own handlers. */
    private static String again;
    private static boolean againHooked;

    /** Auto Secret at the end of a route in this room, {@code room} waiting to be cleared: its next START hands it over. */
    private static void handOver(String room) {
        var mc = net.minecraft.client.Minecraft.getInstance();
        String from = here();
        Mod.setField(AS, "level", mc.level);
        Mod.setField(AS, "pilot", false);
        Mod.setField(AS, "target", room);
        Mod.setField(AS, "phaseTicks", 0);
        Mod.setField(AS, "leaveWaitRoom", from == null ? room : from);
        Mod.setField(AS, "leaveWaitTicks", 0);
        Mod.setField(AS, "clearAfterWait", room);
        // Room B's one secret, a chest over his head that never comes: seen for by the wait until its ticks are up.
        Mod.staticCall(AS, "chestSpotsForTest", ROOMS[1].equals(from) ? java.util.List.of(mc.player.blockPosition().above(3))
                : java.util.List.of());
        Mod.setField(AS, "phase", Mod.enumValue(AS + "$Phase", "AUTO_CLEAR"));
    }

    private static void hookAgain() {
        if (againHooked) {
            return;
        }
        againHooked = true;
        var start = net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK;
        var late = net.minecraft.resources.Identifier.parse("testkit:handover_again");
        start.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, late);
        start.register(late, mc -> {
            if (watch && (Boolean) Mod.staticCall(AC, "isBusy")) {
                watch = false;
                wire("handed");
            }
            if (again != null && (Boolean) Mod.staticCall(AC, "isBusy")) {
                handOver(again);
                again = null;
                Mod.staticCall(AS, "chestSpotsForTest", java.util.List.of());
                Mod.staticCall(AS, "tickStart", mc);
            }
        });
    }

    private static void farSettings(Session c, int chunks, long exitMs) {
        c.onClient(mc -> {
            mc.options.renderDistance().set(chunks);
            mc.options.broadcastOptions();
            if (Mod.isCheat()) {
                Mod.staticCall(AC, "exitDelayMsForTest", exitMs);
            }
            return null;
        });
    }

    /** Cell of the 11x11 grid of room A (0) or B (1); every even cell between them is a room, every odd one a door. */
    private static int tile(int i) {
        return i == 0 ? 0 : far ? 6 : 2;
    }

    static BlockPos center(int i) {
        return tileAt(tile(i));
    }

    private static BlockPos tileAt(int cell) {
        return ((BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", cell)).atY(69);
    }

    /** The center of the last tile there is. */
    private static BlockPos end() {
        return roam ? tileAt(MORE[MORE.length - 1]) : center(1);
    }

    static void stage(Session c, boolean target) {
        dungeon(c);
        BlockPos a = center(0);
        BlockPos b = center(1);
        int z = a.getZ();
        int x0 = a.getX() - 14;
        int x1 = end().getX() + 14;
        c.server().command("forceload add " + x0 + " " + (z - 8) + " " + (x1 + 1) + " " + (z + 8));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x0, z - 7, x1, z + 7));
        // The world's terrain differs per run (empty seed): cleared up to y 129 (a fill takes 32768 blocks), so no gravel
        // falls into the lane afterwards and stops a warp short (trip-arrive-short-1202).
        int high = roam ? 15 : far ? 16 : 31;
        for (int y = 129; y >= 69; y -= high) {
            c.server().command(String.format("fill %d %d %d %d %d %d air", x0, Math.max(69, y - high + 1), z - 7, x1, y, z + 7));
        }
        // The last tile's east wall: his own use in a kept sneak is an etherwarp along his level look, and past the lane that ended on
        // whatever tree this run's world has there. No room to stand on a wall this high, so it goes nowhere in every world.
        c.server().command(String.format("fill %d 67 %d %d 129 %d stone", x1 + 1, z - 7, x1 + 1, z + 7));
        // He goes on ticking while the server makes a fresh world's chunks (2 s on a busy PC): held still by the next call he
        // sends no position in all that time, which is GrimAC's experimental BadPacketsR.
        c.server().sync(60, () -> c.ctx().waitTick());
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", 69.0, "z", z + 0.5, "yaw", -90f, "pitch", 0f);
        c.hx().give(2, AOTV);
        c.hx().give(3, HYPE);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.server().command("kill @e[tag=sametick]");
        if (target) {
            for (BlockPos p : roam ? new BlockPos[]{a, b, tileAt(MORE[0]), end()} : new BlockPos[]{a, b}) {
                c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.2f 66 %.2f "
                        + "{width:24f,height:%df,response:true,Tags:[\"sametick\"]}", p.getX() + 0.5, p.getZ() + 0.5, air ? 20 : 8));
            }
        }
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(a.below()).isAir()
                && !mc.level.getBlockState(b.below()).isAir() && !mc.level.getBlockState(end().below()).isAir(), 200);
        c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
        c.waitUntil("the run read as started", mc -> (Boolean) Mod.staticCall("witherdoors.WitherDoorsFeature", "runStarted"), 40);
        c.ctx().waitTicks(10);
        c.onClient(mc -> {
            mc.player.getInventory().setSelectedSlot(4);
            map();
            return null;
        });
        c.waitUntil("standing in room A of the written map", mc -> mc.player.onGround() && ROOMS[0].equals(here()), 100);
    }

    /** Writes the two rooms, their rotation and the door between them into the live map, and their spawn boxes. Client thread. */
    private static void map() {
        Object[] grid = (Object[]) Mod.field(MAP, "grid");
        Object[] entries = (Object[]) Mod.field(MAP, "roomEntryGrid");
        for (int i = 0; i < 2; i++) {
            int t = tile(i);
            BlockPos at = center(i);
            int cx = at.getX() - 15;
            int cz = at.getZ() - 15;
            Object frame;
            try {
                Object e = Mod.cls("roomdatabase.RoomEntry").getConstructor().newInstance();
                e.getClass().getField("name").set(e, ROOMS[i]);
                e.getClass().getField("type").set(e, "NORMAL");
                e.getClass().getField("shape").set(e, roam && i == 1 ? "1x3" : "1x1");
                e.getClass().getField("secrets").set(e, i == 0 ? secretsInA : hand ? 1 : 0);
                entries[t] = e;
                for (int more : roam && i == 1 ? MORE : new int[0]) {
                    entries[more] = e;
                    grid[more] = grid[more - 1] = Mod.enumValue(MAP + "$Tile", "ROOM");
                    ((int[]) Mod.field(MAP, "rotationGrid"))[more] = 0;
                    ((int[]) Mod.field(MAP, "clayXGrid"))[more] = cx;
                    ((int[]) Mod.field(MAP, "clayZGrid"))[more] = cz;
                }
                frame = Mod.cls("autoroutes.RouteCoords$Frame").getConstructors()[0].newInstance(ROOMS[i], cx, cz, 0);
            } catch (ReflectiveOperationException x) {
                throw new AssertionError(x);
            }
            grid[t] = Mod.enumValue(MAP + "$Tile", "ROOM");
            ((int[]) Mod.field(MAP, "rotationGrid"))[t] = 0;
            ((int[]) Mod.field(MAP, "clayXGrid"))[t] = cx;
            ((int[]) Mod.field(MAP, "clayZGrid"))[t] = cz;
            int[][] boxes = new int[2][];
            for (int k = 0; k < 2; k++) {
                BlockPos r = (BlockPos) Mod.staticCall("autoroutes.RouteCoords", "toRelativeBlock", frame,
                        (roam && i == 1 && k == 1 ? end() : at).offset(k * 6 - 3, 0, 3));
                boxes[k] = new int[]{r.getX(), r.getY(), r.getZ(), r.getX(), r.getY() + 1, r.getZ()};
            }
            Mod.staticCall(BRD, "putForTest", ROOMS[i], boxes);
        }
        for (int t = 1; t < tile(1); t++) {
            grid[t] = Mod.enumValue(MAP + "$Tile", t % 2 == 1 ? "DOOR_NORMAL" : "ROOM");
        }
        Mod.setField(MAP, "rotationVersion", (Integer) Mod.field(MAP, "rotationVersion") + 1);
        Mod.setField(MAP, "groupsDirty", true);
    }

    static String here() {
        Object l = Mod.staticCall("livemap.DungeonLayout", "capture");
        int r = (Integer) Mod.call(l, "currentRoom");
        return r < 0 ? null : String.valueOf(Mod.call(l, "name", r));
    }

    static void clean(Session c) {
        c.onClient(mc -> {
            if (hand) {
                Mod.staticCall(AS, "stop", "test over", true);
                Mod.staticCall(AS, "chestSpotsForTest", (Object) null);
            }
            Mod.staticCall(AC, "cancel");
            Mod.staticCall(EXEC, "cancel");
            Mod.staticCall(EXEC, "setExternalOwner", false);
            Mod.staticCall(BRD, "resetForTest");
            Mod.staticCall(MAP, "resetGrid", "testkit");
            return null;
        });
        c.hx().call("dungeon.abilities", "enabled", false);
        c.server().command("kill @e[tag=sametick]");
        c.server().command("forceload remove all");
        for (int s : new int[]{2, 3, 4, 5}) {
            c.hx().give(s, "minecraft:air");
        }
        hub(c);
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }

    private static int trips(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(AC, "spawnTrips"));
    }

    /** use_item packets that were not his own (SameTick asks the predicate only about those). */
    private static final java.util.concurrent.atomic.AtomicInteger FEATURE_USES = new java.util.concurrent.atomic.AtomicInteger();

    private static int dashes(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt();
    }

    /** Off both rooms' floor: his own right click with the Void still in hand is an Instant Transmission along his look. */
    private static boolean offRooms(net.minecraft.client.Minecraft mc) {
        BlockPos a = center(0);
        BlockPos b = end();
        return mc.player.getX() < a.getX() - 14 || mc.player.getX() > b.getX() + 15 || mc.player.getY() < 68
                || Math.abs(mc.player.getZ() - a.getZ() - 0.5) > 7.5;
    }

    /** His clicks paused and the clear stopped, he is put back in room A with the stick in hand; then his clicks go on. */
    private static void wayBack(Session c, SameTick st) {
        c.onClient(mc -> {
            st.allow(0);
            if (hand) {
                Mod.staticCall(AS, "stop", "put back", true);
            }
            Mod.staticCall(AC, "cancel");
            Mod.staticCall("livemap.autoclear.ClearExecutor", "cancel");
            mc.player.getInventory().setSelectedSlot(4);
            return null;
        });
        c.ctx().waitTicks(6);   // a use already on its way is answered before he is moved
        BlockPos a = center(0);
        c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", 69.0, "z", a.getZ() + 0.5, "yaw", -90f, "pitch", 0f);
        c.waitUntil("back in room A", mc -> mc.player.onGround() && !offRooms(mc) && ROOMS[0].equals(here()), 100);
        c.ctx().waitTicks(4);
        c.onClient(mc -> {
            st.allow(-1);
            return null;
        });
    }

    /** Forgets who stood where, by which the mod knows that a room's mobs exist. Client thread. */
    private static Object unmade() {
        java.util.Arrays.fill((int[]) Mod.field(STOOD, "STOOD"), 0);
        java.util.Arrays.fill((boolean[]) Mod.field(STOOD, "READY"), false);
        return null;
    }

    /**
     * All of the mod's stopped, once a leg: a stop lets go of a waiting hop's sneak two ticks later, so one every tick held it
     * down for good (3 legs in a whole run). Client thread.
     */
    private static Void legOver() {
        if (hand) {
            Mod.staticCall(AS, "stop", "leg over", true);
        }
        Mod.staticCall(AC, "cancel");
        Mod.staticCall(EXEC, "cancel");
        return null;
    }

    /**
     * Whether the server has heard him stand up since {@link #legOver}: a sneak kept from the last trip would serve the next one
     * too, and its use alone never meets his click (that holds the use for a tick). Client thread.
     */
    private static boolean stoodUp() {
        return !net.minecraft.client.Minecraft.getInstance().player.getLastSentInput().shift();
    }

    private static boolean roaming() {
        return (Boolean) Mod.field(AC, "roamTrip");
    }

    private static boolean feature(Packet<?> p) {
        if (roam && !roaming()) {
            return false;   // (the trip into the room is 1202's)
        }
        if (p instanceof ServerboundUseItemPacket) {
            FEATURE_USES.incrementAndGet();
        }
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    static void same(Session c, String a, boolean look) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Clear is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.SCREEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        boolean rerun = a.equals("rerun");
        // A roam's sneak may be down since the landing. Then it has uses only, which his queued click holds for a tick, and a swap of
        // his in that tick may never be sent.
        boolean apart = roam && (act == SameTick.Act.USE_CLICK || act == SameTick.Act.ATTACK);
        SameTick.Expect meet = apart ? SameTick.Expect.APART : roam && act == SameTick.Act.SWAP ? SameTick.Expect.INPUT
                : SameTick.Expect.SHARE;
        SameTick st = null;
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "DoorOnly", false)
                .with(CFG, "Weapon", Mod.enumValue(CFG + "$Weapon", "HYPERION"))
                .with(AURA_CFG, "SecretAuraEnabled", hand).with(AURA_CFG, "AuraChests", true)) {
            if (hand) {
                hookAgain();
            }
            int handed = 0;
            int sneakNow = 0;
            int aloft = 0;
            stage(c, act == SameTick.Act.ATTACK);
            if (air) {
                HxAirStart1223Cases.watch(c);
            }
            int warps0 = warps(c);
            int trips0 = trips(c);
            int waits0 = c.onClient(mc -> (Integer) Mod.staticCall(AC, "lastWarpWaitTrips"));
            long heldAt = -1;
            int held = 0;
            if (act != null) {
                // His inventory click goes every tick the menu is up: only the last one before it closes can meet the trip.
                boolean inTrip = roam && act == SameTick.Act.USE_CLICK;
                int[] beat = {0};
                st = c.onClient(mc -> SameTick.start(act, inTrip ? Integer.MAX_VALUE : act == SameTick.Act.SCREEN_CLICK ? 1 : 2,
                        p -> feature(p) && !(apart && p instanceof ServerboundPlayerInputPacket), 4, 5)
                        .forceWhen(inTrip ? () -> roaming() && beat[0]++ % 2 == 0 : null));
            }
            FEATURE_USES.set(0);
            int dashes0 = dashes(c);
            int backs = 0;
            Menu menu = act == SameTick.Act.SCREEN_CLICK ? Menu.start(c) : null;
            int off = 0;
            int legs = 0;
            int arrived = 0;
            int restarts = 0;
            int legTicks = 0;
            int pause = 0;
            boolean met = false;
            boolean stopped = false;
            long log = dev.testkit.gametest.LogTap.mark();
            String want = null;
            // Under his menu longer when the warp was mostly gone before it opened: those legs meet nothing.
            for (int i = 0; i < (roam ? 520 : 320) || !roam && menu != null && menu.ahead < 7 && i < 960; i++) {
                if (act == SameTick.Act.USE_CLICK) {
                    off = c.onClient(mc -> offRooms(mc)) ? off + 1 : 0;
                    if (off >= 3) {
                        wayBack(c, st);
                        backs++;
                        off = 0;
                        want = null;
                    }
                }
                if (look && want != null) {
                    // AutoSecretFeature.tickTravel asks this every tick of its trip.
                    c.onClient(mc -> Mod.staticCall(EXEC, "finishArrivalEarly", mc));
                }
                String now = c.onClient(mc -> here());
                boolean there = want != null && want.equals(now);
                if (roam && there && want.equals(ROOMS[1])) {
                    there = c.onClient(mc -> mc.player.getX() > end().getX() - 16);
                    boolean roam = c.onClient(mc -> roaming());
                    if (!there && !met && rerun && roam) {
                        // ... and once more in the middle of the trip to the last tile.
                        met = true;
                        c.onClient(mc -> {
                            Mod.staticCall(AC, "cancel");
                            start(ROOMS[1], false);
                            return null;
                        });
                        restarts++;
                    } else if (!there && !met && menu != null && !c.onClient(mc -> (Boolean) Mod.field(EXEC, "active")
                            || (Boolean) Mod.field(EXEC, "pathPending"))) {
                        met = true;   // landed at the first tile: the next trip opens his menu
                        c.onClient(mc -> {
                            menu.arm();
                            return null;
                        });
                    }
                }
                // Every fourth trip starts a tick later: with all of one length his action, every other tick, would meet each or none.
                if (want != null && (there && ++pause > (legs % 4 == 0 ? 5 : 4) || ++legTicks > (roam ? 110 : 60))) {
                    arrived += there ? 1 : 0;
                    want = null;
                }
                if (!roam || want == null) {   // (a roam needs room B's mobs made, by his standing in it)
                    c.onClient(mc -> unmade());
                }
                if (want == null && !rerun && !stopped) {
                    stopped = true;
                    c.onClient(mc -> legOver());
                }
                if (want == null && now != null && (rerun || c.onClient(mc -> stoodUp()))) {
                    String next = now.equals(ROOMS[0]) ? ROOMS[1] : ROOMS[0];
                    if (air) {
                        aloft += c.onClient(mc -> {
                            Mod.staticCall(AC, "cancel");
                            return HxAirStart1223Cases.firstInAir();
                        }) ? 1 : 0;
                        HxAirStart1223Cases.lift(c, now.equals(ROOMS[0]) ? 0 : 1, 10, 0.3);
                        c.onClient(mc -> {
                            HxAirStart1223Cases.begin();
                            return null;
                        });
                    }
                    boolean busy = c.onClient(mc -> {
                        boolean b = (Boolean) Mod.staticCall(look ? EXEC : AC, "isBusy");
                        Mod.staticCall(look ? EXEC : AC, "cancel");
                        if (rerun && hand) {
                            again = next;
                        } else if (rerun) {
                            // A second run of the feature itself, inside the first one's tick: start, stop, start.
                            start(next, look);
                            Mod.staticCall(look ? EXEC : AC, "cancel");
                        }
                        start(next, look);
                        return b;
                    });
                    restarts += busy ? 1 : 0;
                    if (menu != null && !roam) {
                        c.onClient(mc -> {
                            menu.arm();
                            return null;
                        });
                    }
                    want = next;
                    met = false;
                    stopped = false;
                    legs++;
                    legTicks = 0;
                    pause = 0;
                } else if (rerun && !roam && want != null && !there && legTicks == (air ? 1 : 3)) {   // begun in the air it is there in 3
                    // ... and once more in the middle of the trip.
                    String w = want;
                    c.onClient(mc -> {
                        Mod.staticCall(look ? EXEC : AC, "cancel");
                        start(w, look);
                        return null;
                    });
                    restarts++;
                }
                if (act == SameTick.Act.TP && i % 4 == 1) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                boolean began = hand && want != null && legTicks == 0 && pause == 0;
                c.ctx().waitTick();
                if (began) {
                    handed++;
                    sneakNow += c.onClient(mc -> mc.player.getLastSentInput().shift()) ? 1 : 0;
                }
                if (far) {
                    long at = c.onClient(mc -> ((Number) Mod.field(AC, "hopWaitTick")).longValue());
                    held += at != heldAt && i > 0 ? 1 : 0;
                    heldAt = at;
                }
            }
            int landed = warps(c) - warps0;
            int went = roam ? (int) dev.testkit.gametest.LogTap.since(log).stream().filter(l -> l.contains("roam to a known mob")
                    && l.contains("spawn spot")).count() : trips(c) - trips0;
            String what = roam ? "trip(s) to the far spawn spot" : "spawn spot trip(s)";
            c.note((look ? "door look " : roam ? "roam " : "spawn trip ") + a + ": " + legs + " leg(s), " + arrived + " arrived, " + went + " " + what + ", "
                    + landed + " warp(s) landed on the server, " + restarts + " restart(s) of a running clear");
            if (air) {
                aloft += c.onClient(mc -> HxAirStart1223Cases.firstInAir()) ? 1 : 0;
                c.note("legs whose first warp went in the air: " + aloft);
                c.check(aloft >= 3, "only " + aloft + " of " + legs + " leg(s) sent their first warp in the air (nothing tested)");
            }
            if (hand) {
                c.note("hand-overs " + handed + ", the trip's sneak in the first tick of " + sneakNow);
                if (act == null) {
                    c.check(handed >= 4 && sneakNow >= handed - 1, "the trip's sneak went in the first tick of only " + sneakNow
                            + " of " + handed + " hand-over(s)");
                }
            }
            if (act != null) {
                c.note("uses: " + FEATURE_USES.get() + " the feature's, " + st.done() + " action(s) of his; server: " + landed
                        + " etherwarp(s), " + (dashes(c) - dashes0) + " Instant Transmission(s); put back in room A " + backs + " time(s)");
            }
            if (menu != null) {
                menu.report(c);
            }
            c.check(look ? arrived >= 3 : went >= 3, "only " + (look ? arrived + " arrival(s)" : went + " " + what)
                    + " (nothing tested)");
            c.check(landed >= 3, "only " + landed + " warp(s) landed (nothing tested)");
            c.check(legs >= (far ? 4 : 8), "only " + legs + " leg(s) in the whole run (20 to 50 are usual): something held the next one back");
            if (far) {
                int waited = c.onClient(mc -> (Integer) Mod.staticCall(AC, "lastWarpWaitTrips")) - waits0;
                c.note("trips gone before their way-out check " + waited + ", ticks a warp into the room was held for it " + held);
                c.check(waited >= 3 && held >= 3, "only " + waited + " trip(s) went before their way-out check, " + held
                        + " tick(s) held (nothing tested)");
            }
            if (rerun) {
                c.check(restarts >= 3, "only " + restarts + " second run(s) (nothing tested)");
            }
            if (st != null) {
                // His queued right click holds the trip out of its tick (ActionGate): only a sneak can meet it there, by luck here.
                boolean beside = act == SameTick.Act.USE_CLICK && (air || far);
                int near = st.playerWithinTwoAfterFeature() + st.both();
                SameTick.judge(c, st, look ? "door look" : roam ? "roam" : "spawn spot trip", beside ? SameTick.Expect.ACTED : meet);
                c.check(!beside || near >= 5, "only " + near + " tick(s) of his came in or right behind one of the trip's (nothing tested)");
                st = null;
                if (act == SameTick.Act.SCREEN_CLICK) {
                    int least = roam ? 3 : 5;
                    c.check(SameTick.lastBoth() >= least, "only " + SameTick.lastBoth() + " server tick(s) carried his click and the trip (want "
                            + least + ")");
                }
            }
        } finally {
            if (st != null) {
                SameTick st2 = st;
                c.onClient(mc -> {
                    st2.close();
                    return null;
                });
            }
            Menu.stop();
            c.onClient(mc -> {   // a leg the end of the run cut off leaves his menu up, and nothing goes in the next case
                if (dev.testkit.compat.McCompat.screen(mc) != null) {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                }
                return null;
            });
            if (air) {
                HxAirStart1223Cases.unwatch(c);
            }
            clean(c);
        }
    }

    /**
     * His menu in the trip's ticks, opened and closed inside the client tick (from the test thread it came a tick or more
     * late, babaee122). An EARLY leg opens it at START the tick the trip is first searched or running, where his key would;
     * a LATE leg at END once the path runs (the old timing). It closes at END 1 to 3 ticks later, after that tick's click, so
     * the next tick's input is the first the mod can sneak in. WireCapture then says, leg by leg, how many server ticks lie
     * between his last click and the trip's next sneak and use.
     * <p>What can meet (ClearExecutor): canNext holds the warp while his inventory is up, forceSneakNow gives no sneak there,
     * and an etherwarp goes only once the server has heard the sneak. So the sneak comes in the first input after the menu
     * closes, in the server tick of his last click, and the use a tick or more later: the use
     * cannot share a tick with a menu click, and the shared ticks counted are the sneak's. A LATE leg whose use had
     * already gone has nothing left to meet (a2807a46c: 24 of 26 legs met on default, 15 of 25 on experimental); it is read
     * no further, because the next clicks on the wire belong to the next leg.
     */
    private static final class Menu {
        private static final net.minecraft.resources.Identifier LATE = net.minecraft.resources.Identifier.parse("testkit:spawntrip_late");
        private static volatile Menu on;
        private static boolean hooked;
        private final java.util.List<long[]> legs = new java.util.ArrayList<>();   // early (1/0), opened at, closed at (nanos)
        private int armed;
        private int left = -1;
        private int n;
        private volatile int ahead;   // early menus that opened before the trip's first use

        static Menu start(Session c) {
            return c.onClient(mc -> {
                if (!hooked) {
                    hooked = true;
                    var start = net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.START_CLIENT_TICK;
                    var end = net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK;
                    start.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
                    end.addPhaseOrdering(net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE, LATE);
                    start.register(LATE, m -> {
                        if (on != null) {
                            on.tick(m, true);
                        }
                    });
                    end.register(LATE, m -> {
                        if (on != null) {
                            on.tick(m, false);
                        }
                    });
                }
                dev.testkit.harness.WireCapture.describe = p -> p instanceof ServerboundPlayerInputPacket in
                        ? (in.input().shift() ? "S" : "-") : "";
                dev.testkit.harness.WireCapture.start();
                on = new Menu();
                return on;
            });
        }

        static void stop() {
            on = null;
            dev.testkit.harness.WireCapture.stop();
            dev.testkit.harness.WireCapture.describe = null;
        }

        void arm() {
            armed = ++n;
        }

        private void tick(net.minecraft.client.Minecraft mc, boolean start) {
            if (left >= 0) {
                if (!start && left-- == 0) {
                    dev.testkit.compat.McCompat.setScreen(mc, null);
                    legs.get(legs.size() - 1)[2] = System.nanoTime();
                }
                return;
            }
            boolean early = roam || armed % 2 == 1;   // (a roam's first use may go in the tick it is decided, and its second meets him)
            if (armed == 0 || start != early || mc.player == null || dev.testkit.compat.McCompat.screen(mc) != null) {
                return;
            }
            String ex = "livemap.autoclear.ClearExecutor";
            if ((Boolean) Mod.field(ex, "active") || early && (Boolean) Mod.field(ex, "pathPending")) {
                left = (armed / 2) % 3 + (early ? 0 : 1);
                armed = 0;
                ahead += early && !(Boolean) Mod.staticCall(ex, "hopWentThisTick") ? 1 : 0;
                legs.add(new long[]{early ? 1 : 0, System.nanoTime(), Long.MAX_VALUE});
                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
            }
        }

        /** One note a leg, from the bytes that left: | ends a client tick, [ and ] are the menu opening and closing. */
        void report(Session c) {
            var wire = dev.testkit.harness.WireCapture.snapshot();
            java.util.Map<String, Integer> gaps = new java.util.TreeMap<>();
            int after = 0;
            int met = 0;
            for (long[] leg : legs) {
                StringBuilder line = new StringBuilder();
                boolean opened = false;
                boolean closed = false;
                int tick = 0;
                int click = -1;
                int sneak = -1;
                int use = -1;
                int before = 0;
                for (var s : wire) {
                    if (!s.phase().equals("play") || s.nanos() < leg[1] - 150_000_000L) {
                        continue;
                    }
                    if (!opened && s.nanos() >= leg[1]) {
                        opened = true;
                        line.append(" [");
                    }
                    if (!closed && s.nanos() >= leg[2]) {
                        closed = true;
                        line.append(" ]");
                    }
                    String t = s.type().substring(s.type().indexOf(':') + 1);
                    if (t.endsWith("client_tick_end")) {
                        tick++;
                        line.append(" |");
                    } else if (t.endsWith("container_click")) {
                        click = opened ? tick : -1;
                        sneak = -1;
                        line.append(" click");
                    } else if (t.endsWith("player_input")) {
                        sneak = sneak < 0 && click >= 0 && s.text().equals("S") ? tick : sneak;
                        line.append(" input").append(s.text());
                    } else if (t.endsWith("use_item")) {
                        line.append(" use");
                        if (opened && click >= 0) {
                            use = tick;
                            break;
                        }
                        before++;
                        if (!roam) {
                            break;
                        }
                    } else if (t.endsWith("set_carried_item")) {
                        line.append(" slot");
                    }
                    if (s.nanos() > leg[1] + 1_500_000_000L) {
                        break;
                    }
                }
                String gap = (leg[0] == 1 ? "early" : "late") + ": last click to sneak " + (click < 0 ? "no click" : sneak < 0 ? "none" : sneak - click)
                        + ", to use " + (use < 0 || click < 0 ? "none" : use - click) + ", uses before his click " + before;
                gaps.merge(gap, 1, Integer::sum);
                if (use >= 0) {
                    after++;
                    met += use == click ? 1 : 0;
                }
                c.note("wire " + gap + " :" + line);
            }
            c.note("menu legs: " + legs.size() + " " + gaps);
            c.check(after >= (roam ? 3 : 5), "only " + after + " use(s) followed a menu click (nothing tested)");
            c.check(met == 0, met + " of " + after + " use(s) went in the server tick of his menu click: the warp must wait for the sneak to be heard");
        }
    }


    /** One clear of {@code room}, or one look trip onto its floor. Client thread. */
    private static void start(String room, boolean look) {
        if (look) {
            Mod.staticCall(EXEC, "setExternalOwner", true);
            Mod.staticCall(EXEC, "etherPath", center(room.equals(ROOMS[0]) ? 0 : 1).below(), null);
            Mod.staticCall(EXEC, "endOnLanding");
            return;
        }
        if (hand) {
            handOver(room);
            return;
        }
        clear(room);
    }

    static void clear(String room) {
        Runnable done = () -> { };
        java.util.function.Consumer<String> gaveUp = why -> { };
        Mod.staticCall(AC, "clearRoom", room, done, gaveUp);
    }
}
