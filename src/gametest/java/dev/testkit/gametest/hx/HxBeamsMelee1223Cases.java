package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Auto Creeper Beams' Melee mode (mod puzzlespeed-beams-1223, cheat jar): the auto itself solves a
 * Creeper Beams room on the GrimAC server (default and experimental checkouts). The room is written into the live map's grid
 * (rotation 0) over a bare floor with four of its real lantern pairs and a post to stand on beside each lantern; a hit is
 * answered as Hypixel answers it (the elder guardian hurt sound, then prismarine), 50 ms of latency on the way back. Each
 * round starts with a teleport into the room, as a trip ends, so the auto's first warp, its landing-tick hits, the sneak and
 * look sent in a hit's own tick and the warp the tick after are all in it.
 * <ul>
 *   <li>1223-hx-beamsmelee-same-&lt;idle|use|dig|swap|move|tp&gt;: his right click, left click, hotbar scroll, forward key or
 *       the server's teleport accept in the auto's ticks, both on the wire.</li>
 *   <li>1223-hx-beamsmelee-same-twice: the auto's tick run a second time in every client tick.</li>
 *   <li>1226-hx-beamsmelee-slowanswer: every answer comes {@link #SLOW_TICKS} ticks (300 ms) later, teleports as fast as ever.
 *       The next hit must not wait for it: {@link #SLOW_EARLY} hits or more a round go while an earlier one is unanswered, and
 *       a round takes {@link #SLOW_MAX} ticks at most. Fails on a jar that waits for each answer.</li>
 * </ul>
 * Each wants both rounds solved, no wrong pair hit, no warp in a hit's own tick, and
 * GrimAC silent; idle also wants hits on their landing tick and warps the tick after a hit.
 * Names: 1223-hx-beamsmelee-same-idle, 1223-hx-beamsmelee-same-use, 1223-hx-beamsmelee-same-dig,
 * 1223-hx-beamsmelee-same-swap, 1223-hx-beamsmelee-same-move, 1223-hx-beamsmelee-same-tp, 1223-hx-beamsmelee-same-twice,
 * 1226-hx-beamsmelee-slowanswer.
 */
final class HxBeamsMelee1223Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String CFG = "autopuzzles.AutoPuzzlesConfig";
    private static final String ROOM = "Creeper Beams";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final int AOTV_SLOT = 2;
    private static final int LATENCY_MS = 50;
    private static final int ROUNDS = 2;
    private static final int ROUND_TICKS = 600;
    private static final int SLOW_TICKS = 6;
    private static final int SLOW_EARLY = 3;
    private static final int SLOW_MAX = 60;
    /** Four of the room's pairs (creeper-beams-solutions.json), room-relative. */
    private static final int[][][] LIT = {{{15, 78, 3}, {15, 76, 27}}, {{27, 78, 14}, {2, 75, 16}},
            {{26, 78, 12}, {3, 76, 18}}, {{9, 81, 20}, {26, 70, 7}}};
    private static final Identifier LATE = Identifier.fromNamespaceAndPath("testkit", "beamsmelee_twice");

    private static boolean hooked;
    private static volatile int tickNo;
    private static volatile boolean twice;
    /** Every lantern dig on the wire, for the answers, and the client ticks from a dig to the next use. */
    private static final Queue<BlockPos> DIGS = new ConcurrentLinkedQueue<>();
    private static final List<Integer> GAPS = java.util.Collections.synchronizedList(new ArrayList<>());
    private static final Map<BlockPos, BlockPos> PARTNER = new HashMap<>();
    private static volatile int digTick = -1;

    private BlockPos held;
    private final Set<BlockPos> joined = new HashSet<>();
    private int wrong;
    /** Digs waiting for their answer, with the case tick it is due. */
    private final java.util.ArrayDeque<Map.Entry<BlockPos, Integer>> due = new java.util.ArrayDeque<>();

    private HxBeamsMelee1223Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "move", "tp", "twice"}) {
            s.test("1223-hx-beamsmelee-same-" + a, c -> new HxBeamsMelee1223Cases().same(c, a));
        }
        s.test("1226-hx-beamsmelee-slowanswer", c -> new HxBeamsMelee1223Cases().same(c, "slow"));
            s.test("1231-hx-beamsmelee-slowline", c -> new HxBeamsMelee1223Cases().same(c, "slowline"));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        ClientTickEvents.START_CLIENT_TICK.register(LATE, mc -> {
            if (twice && mc.player != null) {
                Object e = Mod.staticCall(MAP, "currentRoomEntry");
                ModUnderTest.staticCall(Mod.ROOT + "autopuzzles.AutoBeams", "tick",
                        new Class<?>[]{net.minecraft.client.Minecraft.class, String.class},
                        new Object[]{mc, e == null ? null : Mod.field(e, "name")});
            }
            tickNo++;
        });
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket || p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK;
    }

    private static BlockPos real(int[] rel, int[] cr) {
        return (BlockPos) ModUnderTest.staticCall(Mod.ROOT + "puzzlesolvers.PuzzleCoords", "real",
                new Class<?>[]{int.class, int.class, int.class, int[].class}, new Object[]{rel[0], rel[1], rel[2], cr});
    }

    private static void set(Session c, BlockPos p, String block) {
        c.server().command(String.format("setblock %d %d %d minecraft:%s", p.getX(), p.getY(), p.getZ(), block));
    }

    private static void config(boolean on) {
        for (String s : new String[]{"setAutoPuzzlesMasterEnabled", "setEtherwarpReposition", "setAutoBeamsEnabled"}) {
            Mod.set(CFG, s, on);
        }
        Mod.set(CFG, "setAutoBeamsMode", Mod.enumValue(CFG + "$BeamsMode", on ? "MELEE" : "SHOOT"));
        Mod.set("puzzlesolvers.BeamsSolverConfig", "setEnabled", on);
    }

    /** The room's identity, corner and rotation in the live map's first tile. Client thread. */
    private static void map(int[] cr) {
        try {
            Object e = Mod.cls("roomdatabase.RoomEntry").getConstructor().newInstance();
            e.getClass().getField("name").set(e, ROOM);
            e.getClass().getField("type").set(e, "PUZZLE");
            e.getClass().getField("shape").set(e, "1x1");
            ((Object[]) Mod.field(MAP, "roomEntryGrid"))[0] = e;
        } catch (ReflectiveOperationException x) {
            throw new AssertionError(x);
        }
        ((Object[]) Mod.field(MAP, "grid"))[0] = Mod.enumValue(MAP + "$Tile", "ROOM");
        ((int[]) Mod.field(MAP, "rotationGrid"))[0] = cr[2];
        ((int[]) Mod.field(MAP, "clayXGrid"))[0] = cr[0];
        ((int[]) Mod.field(MAP, "clayZGrid"))[0] = cr[1];
        Mod.setField(MAP, "rotationVersion", (Integer) Mod.field(MAP, "rotationVersion") + 1);
        Mod.setField(MAP, "groupsDirty", true);
    }

    private static boolean inRoom() {
        Object e = Mod.staticCall(MAP, "currentRoomEntry");
        return e != null && ROOM.equals(Mod.field(e, "name"));
    }

    private static int warps(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("etherwarps").getAsInt();
    }

    /** What Hypixel does with a hit on {@code d}: the first end's sound, or the joined sound and both ends prismarine. */
    private void answer(Session c, BlockPos d) {
        BlockPos partner = PARTNER.get(d);
        if (partner == null || d.equals(held) || joined.contains(d)) {
            return;
        }
        if (held != null && !held.equals(partner)) {
            wrong++;
            return;
        }
        c.hx().call("sound", "id", "minecraft:entity.elder_guardian.hurt", "registered", true, "source", "BLOCKS", "volume", 6,
                "pitch", held == null ? 1.3968254 : 2.0, "x", d.getX(), "y", d.getY(), "z", d.getZ());
        if (held == null) {
            held = d;
            return;
        }
        set(c, d, "prismarine");
        set(c, partner, "prismarine");
        joined.add(d);
        joined.add(partner);
        held = null;
    }

    private void same(Session c, String a) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Creeper Beams is cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "move" -> SameTick.Act.MOVE;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        SameTick st = null;
        Consumer<Packet<?>> prevTap = null;
        boolean tapped = false;
        dungeon(c);
        BlockPos mid = ((BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 0)).atY(69);
        int[] cr = {mid.getX() - 15, mid.getZ() - 15, 0};
        BlockPos start = real(new int[]{15, 69, 5}, cr);
        BlockPos out = mid.offset(26, 0, 0);
        try {
            int x0 = mid.getX() - 16;
            int x1 = mid.getX() + 29;
            c.server().command("forceload add " + x0 + " " + (mid.getZ() - 16) + " " + x1 + " " + (mid.getZ() + 16));
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x0, mid.getZ() - 16, x1, mid.getZ() + 16));
            for (int y = 129; y >= 69; y -= 16) {
                c.server().command(String.format("fill %d %d %d %d %d %d air", x0, Math.max(69, y - 15), mid.getZ() - 16, x1, y,
                        mid.getZ() + 16));
            }
            PARTNER.clear();
            for (int[][] p : LIT) {
                PARTNER.put(real(p[0], cr), real(p[1], cr));
                PARTNER.put(real(p[1], cr), real(p[0], cr));
                for (int[] e : p) { // a post two blocks toward the middle, its top one under the lantern
                    boolean alongX = Math.abs(15 - e[0]) >= Math.abs(15 - e[2]);
                    set(c, real(new int[]{e[0] + (alongX ? Integer.signum(15 - e[0]) * 2 : 0), e[1] - 2,
                            e[2] + (alongX ? 0 : Integer.signum(15 - e[2]) * 2)}, cr), "stone");
                }
            }
            set(c, real(new int[]{16, 74, 14}, cr), "stone"); // the center platform the auto wants to see loaded
            c.server().command("gamemode survival @p"); // creative breaks a lantern on the tap
            c.server().command("attribute @p minecraft:fall_damage_multiplier base set 0");
            built(c);
            // His own right click with the warp item is a real warp: straight down it leaves him where he is.
            c.hx().call("dungeon.tp", "x", out.getX() + 0.5, "y", 69.0, "z", out.getZ() + 0.5, "yaw", 90f, "pitch",
                    act == SameTick.Act.USE_CLICK ? 90f : 0f);
            c.hx().give(AOTV_SLOT, AOTV);
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().call("dungeon.abilities", "enabled", true);
            c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            c.waitUntil("standing outside", mc -> mc.player.onGround() && mc.level.getBlockState(start.below()).is(Blocks.STONE), 200);
            c.ctx().waitTicks(10);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                Mod.staticCall("util.RightClick", "reset"); // an earlier case's unpaired block click
                map(cr);
                config(true);
                Latency.install("slowline".equals(a) ? 600 : LATENCY_MS);
                return null;
            });
            if ("slowline".equals(a)) {
                c.ctx().waitTicks(100); // pings answered on the slow line
            }
            int warps0 = warps(c);
            long mark = LogTap.mark();
            DIGS.clear();
            GAPS.clear();
            digTick = -1;
            st = act == null ? null : c.onClient(mc -> SameTick.start(act, act == SameTick.Act.SWAP ? 5 : 3,
                    HxBeamsMelee1223Cases::feature, 4, 5));
            prevTap = PacketTrace.tap;
            Consumer<Packet<?>> chain = prevTap;
            PacketTrace.tap = p -> {
                if (chain != null) {
                    chain.accept(p);
                }
                if (p instanceof ServerboundPlayerActionPacket ap && PARTNER.containsKey(ap.getPos())
                        && ap.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK) {
                    DIGS.add(ap.getPos());
                    digTick = tickNo;
                } else if (p instanceof ServerboundUseItemPacket && digTick >= 0) {
                    GAPS.add(tickNo - digTick);
                    digTick = -1;
                }
            };
            tapped = true;
            twice = "twice".equals(a);
            List<String> bad = new ArrayList<>();
            for (int round = 1; round <= ROUNDS; round++) {
                c.server().command(String.format(Locale.ROOT, "tp @p %.1f 69 %.1f", out.getX() + 0.5, out.getZ() + 0.5));
                for (BlockPos l : PARTNER.keySet()) {
                    set(c, l, "sea_lantern");
                }
                c.waitUntil("outside with every lantern lit", mc -> !inRoom() && PARTNER.keySet().stream().allMatch(l ->
                        mc.level.getBlockState(l).is(Blocks.SEA_LANTERN)), 200);
                c.ctx().waitTicks(10);
                joined.clear();
                held = null;
                DIGS.clear();
                c.server().command(String.format(Locale.ROOT, "tp @p %.1f 69 %.1f", start.getX() + 0.5, start.getZ() + 0.5));
                int t = 0;
                int early = 0;
                due.clear();
                for (; t < ROUND_TICKS && joined.size() < PARTNER.size(); t++) {
                    if (act == SameTick.Act.TP && t % 7 == 3) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    } else if (act == SameTick.Act.MOVE) {
                        boolean down = t % 7 >= 3 && t % 7 <= 5; // some presses begin in a landing's tick, some are held through it
                        c.onClient(mc -> {
                            mc.options.keyUp.setDown(down);
                            return null;
                        });
                    }
                    c.ctx().waitTick();
                    for (BlockPos d; (d = DIGS.poll()) != null; ) {
                        early += due.isEmpty() ? 0 : 1;
                        due.add(Map.entry(d, t + ("slow".equals(a) ? SLOW_TICKS : 0)));
                    }
                    while (!due.isEmpty() && due.peek().getValue() <= t) {
                        answer(c, due.poll().getKey());
                    }
                }
                if ("slow".equals(a)) {
                    c.note("round " + round + ": " + early + " hit(s) went while an earlier one was unanswered");
                    if (early < SLOW_EARLY || t > SLOW_MAX) {
                        bad.add("round " + round + ": " + early + " hit(s) before the last answer (want " + SLOW_EARLY + "), " + t
                                + " tick(s) (limit " + SLOW_MAX + ")");
                    }
                }
                c.note("round " + round + ": " + joined.size() / 2 + " of " + LIT.length + " pairs in " + t + " tick(s)");
                if (joined.size() < PARTNER.size()) {
                    bad.add("round " + round + " not solved in " + ROUND_TICKS + " ticks");
                }
                c.ctx().waitTicks(10);
            }
            int landing = (int) LogTap.since(mark).stream().filter(l -> l.contains("Beams (melee): hit ")
                    && l.contains(" on its landing tick")).count();
            int landed = warps(c) - warps0;
            long again = LogTap.since(mark).stream().filter(l -> l.contains("Beams (melee): no answer to the")).count();
            c.check(!"slowline".equals(a) || again == 0, again + " hit(s) taken again while their answer was on the way");
            c.note("beams melee " + a + ": " + landed + " warp(s) landed, " + landing + " hit(s) on their landing tick, wrong hits "
                    + wrong + ", ticks from a hit to the next warp " + GAPS);
            c.check(bad.isEmpty(), String.join("; ", bad));
            c.check(landed >= 8, "only " + landed + " warp(s) landed (nothing tested)");
            c.check(act == SameTick.Act.DIG || wrong == 0, wrong + " wrong lantern(s) hit while another was held");
            c.check(act == SameTick.Act.USE_CLICK || act == SameTick.Act.DIG || !GAPS.contains(0),
                    "a warp went in a hit's own tick: " + GAPS); // his own click can be either of the two
            c.check(!"idle".equals(a) || landing >= 4 && GAPS.stream().filter(g -> g == 1).count() >= 4,
                    "idle: " + landing + " landing-tick hit(s), hit to warp " + GAPS + " (want 4 or more of each at 1 tick)");
            if (st != null) {
                PacketTrace.tap = prevTap;
                tapped = false;
                SameTick.judge(c, st, "beams melee", SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            twice = false;
            if (tapped) {
                PacketTrace.tap = prevTap;
            }
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                Latency.remove();
                mc.options.keyUp.setDown(false);
                config(false);
                return null;
            });
            // Lit again while the map still knows the room: this arena's tab list has no puzzle rows, so a room dropped
            // solved would read done in the next case.
            for (BlockPos l : PARTNER.keySet()) {
                set(c, l, "sea_lantern");
            }
            c.ctx().waitTicks(20);
            c.onClient(mc -> {
                Mod.staticCall(MAP, "resetGrid", "testkit");
                return null;
            });
            c.server().command("attribute @p minecraft:fall_damage_multiplier base reset");
            c.server().command("gamemode creative @p");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s : new int[]{AOTV_SLOT, 4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }
}
