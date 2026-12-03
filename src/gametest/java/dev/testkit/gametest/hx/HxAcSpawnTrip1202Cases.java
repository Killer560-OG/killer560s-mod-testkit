package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Auto Clear's spawn spot trip (ac-roompredict-1202, cheat jar only): with a Hyperion, a room none
 * of whose mobs is in sight is reached at the block its spawn spots are cleared from. The Hx server has no dungeon, so two
 * one-tile rooms 32 blocks apart are written into the live map's grid (identity, rotation, spawn boxes by putForTest) over a
 * real flat floor, and {@code AutoClearFeature.clearRoom} sends him from one to the other and back.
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
 */
final class HxAcSpawnTrip1202Cases {

    private static final String AC = "autoclear.AutoClearFeature";
    private static final String CFG = "autoclear.AutoClearConfig";
    private static final String EXEC = "livemap.autoclear.ClearExecutor";
    private static final String MAP = "livemap.LiveMapFeature";
    private static final String BRD = "bloodrush.BloodRushData";
    private static final String[] ROOMS = {"Testkit Trip A", "Testkit Trip B"};
    /** Cells of the 11x11 grid: the two tiles (cell 1 is the door gap between them). */
    private static final int[] TILES = {0, 2};
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String HYPE = "minecraft:iron_sword[custom_data={id:\"HYPERION\"},unbreakable={}]";

    private HxAcSpawnTrip1202Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "attack", "swap", "click", "tp", "rerun"}) {
            s.test("1202-hx-spawntrip-same-" + a, c -> same(c, a, false));
            s.test("1202-hx-doorlook-same-" + a, c -> same(c, a, true));
        }
    }

    private static BlockPos center(int i) {
        return ((BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", TILES[i])).atY(69);
    }

    private static void stage(Session c, boolean target) {
        dungeon(c);
        BlockPos a = center(0);
        BlockPos b = center(1);
        int z = a.getZ();
        int x0 = a.getX() - 14;
        int x1 = b.getX() + 14;
        c.server().command("forceload add " + x0 + " " + (z - 8) + " " + x1 + " " + (z + 8));
        c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x0, z - 7, x1, z + 7));
        // The world's terrain differs per run (empty seed): cleared up to y 129 (a fill takes 32768 blocks), so no gravel
        // falls into the lane afterwards and stops a warp short (trip-arrive-short-1202).
        for (int y = 129; y >= 69; y -= 31) {
            c.server().command(String.format("fill %d %d %d %d %d %d air", x0, Math.max(69, y - 30), z - 7, x1, y, z + 7));
        }
        c.ctx().waitTicks(5);
        c.hx().call("dungeon.tp", "x", a.getX() + 0.5, "y", 69.0, "z", z + 0.5, "yaw", -90f, "pitch", 0f);
        c.hx().give(2, AOTV);
        c.hx().give(3, HYPE);
        c.hx().give(4, "minecraft:stick");
        c.hx().give(5, "minecraft:stick");
        c.hx().call("dungeon.abilities", "enabled", true);
        c.server().command("kill @e[tag=sametick]");
        if (target) {
            for (BlockPos p : new BlockPos[]{a, b}) {
                c.server().command(String.format(java.util.Locale.ROOT, "summon minecraft:interaction %.2f 66 %.2f "
                        + "{width:24f,height:8f,response:true,Tags:[\"sametick\"]}", p.getX() + 0.5, p.getZ() + 0.5));
            }
        }
        c.waitUntil("the floor on the client", mc -> !mc.level.getBlockState(a.below()).isAir()
                && !mc.level.getBlockState(b.below()).isAir(), 200);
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
            int t = TILES[i];
            BlockPos at = center(i);
            int cx = at.getX() - 15;
            int cz = at.getZ() - 15;
            Object frame;
            try {
                Object e = Mod.cls("roomdatabase.RoomEntry").getConstructor().newInstance();
                e.getClass().getField("name").set(e, ROOMS[i]);
                e.getClass().getField("type").set(e, "NORMAL");
                e.getClass().getField("shape").set(e, "1x1");
                entries[t] = e;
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
                        at.offset(k * 6 - 3, 0, 3));
                boxes[k] = new int[]{r.getX(), r.getY(), r.getZ(), r.getX(), r.getY() + 1, r.getZ()};
            }
            Mod.staticCall(BRD, "putForTest", ROOMS[i], boxes);
        }
        grid[1] = Mod.enumValue(MAP + "$Tile", "DOOR_NORMAL");
        Mod.setField(MAP, "rotationVersion", (Integer) Mod.field(MAP, "rotationVersion") + 1);
        Mod.setField(MAP, "groupsDirty", true);
    }

    private static String here() {
        Object l = Mod.staticCall("livemap.DungeonLayout", "capture");
        int r = (Integer) Mod.call(l, "currentRoom");
        return r < 0 ? null : String.valueOf(Mod.call(l, "name", r));
    }

    private static void clean(Session c) {
        c.onClient(mc -> {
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
        BlockPos b = center(1);
        return mc.player.getX() < a.getX() - 14 || mc.player.getX() > b.getX() + 15 || mc.player.getY() < 68
                || Math.abs(mc.player.getZ() - a.getZ() - 0.5) > 7.5;
    }

    /** His clicks paused and the clear stopped, he is put back in room A with the stick in hand; then his clicks go on. */
    private static void wayBack(Session c, SameTick st) {
        c.onClient(mc -> {
            st.allow(0);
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

    private static boolean feature(Packet<?> p) {
        if (p instanceof ServerboundUseItemPacket) {
            FEATURE_USES.incrementAndGet();
        }
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static void same(Session c, String a, boolean look) {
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
        SameTick st = null;
        try (Settings set = new Settings(c).with(CFG, "Enabled", true).with(CFG, "DoorOnly", false)
                .with(CFG, "Weapon", Mod.enumValue(CFG + "$Weapon", "HYPERION"))) {
            stage(c, act == SameTick.Act.ATTACK);
            int warps0 = warps(c);
            int trips0 = trips(c);
            if (act != null) {
                // His inventory click goes every tick the menu is up: only the last one before it closes can meet the trip.
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.SCREEN_CLICK ? 1 : 2,
                        HxAcSpawnTrip1202Cases::feature, 4, 5));
            }
            FEATURE_USES.set(0);
            int dashes0 = dashes(c);
            int backs = 0;
            int off = 0;
            int legs = 0;
            int arrived = 0;
            int restarts = 0;
            int legTicks = 0;
            int pause = 0;
            String want = null;
            for (int i = 0; i < 320; i++) {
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
                if (want != null && (there && ++pause > 4 || ++legTicks > 60)) {
                    arrived += there ? 1 : 0;
                    want = null;
                }
                if (want == null && now != null) {
                    String next = now.equals(ROOMS[0]) ? ROOMS[1] : ROOMS[0];
                    if (act == SameTick.Act.SCREEN_CLICK) {
                        // The mod holds its sneak and warp while his menu is up, so his click can only meet them in the tick
                        // the menu closes: it is up from the leg's start and closes 2 to 6 ticks in, a different one each leg.
                        c.onClient(mc -> {
                            dev.testkit.compat.McCompat.setScreen(mc,
                                    new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                            return null;
                        });
                    }
                    boolean busy = c.onClient(mc -> {
                        boolean b = (Boolean) Mod.staticCall(look ? EXEC : AC, "isBusy");
                        Mod.staticCall(look ? EXEC : AC, "cancel");
                        if (rerun) {
                            // A second run of the feature itself, inside the first one's tick: start, stop, start.
                            start(next, look);
                            Mod.staticCall(look ? EXEC : AC, "cancel");
                        }
                        start(next, look);
                        return b;
                    });
                    restarts += busy ? 1 : 0;
                    want = next;
                    legs++;
                    legTicks = 0;
                    pause = 0;
                } else if (rerun && want != null && !there && legTicks == 3) {
                    // ... and once more in the middle of the trip.
                    String w = want;
                    c.onClient(mc -> {
                        Mod.staticCall(look ? EXEC : AC, "cancel");
                        start(w, look);
                        return null;
                    });
                    restarts++;
                }
                if (act == SameTick.Act.SCREEN_CLICK && want != null && legTicks == 2 + legs % 5) {
                    c.onClient(mc -> {
                        dev.testkit.compat.McCompat.setScreen(mc, null);
                        return null;
                    });
                }
                if (act == SameTick.Act.TP && i % 4 == 1) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                }
                c.ctx().waitTick();
            }
            int landed = warps(c) - warps0;
            int went = trips(c) - trips0;
            c.note((look ? "door look " : "spawn trip ") + a + ": " + legs + " leg(s), " + arrived + " arrived, " + went + " spawn spot trip(s), "
                    + landed + " warp(s) landed on the server, " + restarts + " restart(s) of a running clear");
            if (act != null) {
                c.note("uses: " + FEATURE_USES.get() + " the feature's, " + st.done() + " action(s) of his; server: " + landed
                        + " etherwarp(s), " + (dashes(c) - dashes0) + " Instant Transmission(s); put back in room A " + backs + " time(s)");
            }
            c.check(look ? arrived >= 3 : went >= 3, "only " + (look ? arrived + " arrival(s)" : went + " spawn spot trip(s)")
                    + " (nothing tested)");
            c.check(landed >= 3, "only " + landed + " warp(s) landed (nothing tested)");
            if (rerun) {
                c.check(restarts >= 3, "only " + restarts + " second run(s) (nothing tested)");
            }
            if (st != null) {
                SameTick.judge(c, st, look ? "door look" : "spawn spot trip", SameTick.Expect.SHARE);
                st = null;
                if (act == SameTick.Act.SCREEN_CLICK) {
                    c.check(SameTick.lastBoth() >= 5, "only " + SameTick.lastBoth() + " server tick(s) carried his click and the trip (want 5)");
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
            clean(c);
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
        Runnable done = () -> { };
        java.util.function.Consumer<String> gaveUp = why -> { };
        Mod.staticCall(AC, "clearRoom", room, done, gaveUp);
    }
}
