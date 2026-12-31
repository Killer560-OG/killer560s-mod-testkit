package dev.testkit.gametest.hx;

import dev.testkit.compat.McPackets;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for Auto Teleport Maze (mod puzzlespeed-maze-1223, cheat jar): the auto itself plays a small maze on the
 * GrimAC server (default and experimental checkouts). The room is written into the live map's grid (rotation 0) over a bare
 * floor: the entrance, two of its chambers and the last cell with their real pads, slabs and chest. The case is the pads:
 * every 5 ticks counted from the last teleport it looks whether he stands in a pad's block and has the server teleport him to
 * Hypixel's landing spot, 50 ms of latency on the way back. So the keys and the look sent in a landing's own tick, the chest
 * clicked the tick after, its window closed and the step onto the pad in one tick, and the standing on the pad are all in it.
 * <ul>
 *   <li>1223-hx-maze-same-&lt;idle|use|dig|swap|click|tp&gt;: his right click, left click, hotbar scroll, inventory click (E in
 *       the tick of the chest click) or a further teleport's accept in the auto's ticks, both on the wire. The further teleports
 *       are server corrections, one of them right before each step up: GrimAC refuses a step up in the first position
 *       packet after one.</li>
 *   <li>1223-hx-maze-same-move: his own forward key from the tick after the chest click: the auto lets go of every key.</li>
 *   <li>1223-hx-maze-same-twice: the auto's tick run a second time in every client tick.</li>
 * </ul>
 * Each wants both rounds played to the end (300 speed and step height 0.6, then 400 and 1.0), the chest window opened and
 * closed, and GrimAC silent; idle also wants a movement key down in every landing's own tick and the chest clicked within two
 * ticks of the last landing.
 * Names: 1223-hx-maze-same-idle, 1223-hx-maze-same-use, 1223-hx-maze-same-dig, 1223-hx-maze-same-swap,
 * 1223-hx-maze-same-click, 1223-hx-maze-same-move, 1223-hx-maze-same-tp, 1223-hx-maze-same-twice.
 */
final class HxMaze1223Cases {

    private static final String MAP = "livemap.LiveMapFeature";
    private static final String CFG = "autopuzzles.AutoPuzzlesConfig";
    private static final String MAZE = "autopuzzles.AutoTeleportMaze";
    private static final String ROOM = "Teleport Maze";
    private static final int LATENCY_MS = 50;
    /** HxMazeLag1231Cases plays the same maze with a longer round trip and what it does in the entrance before and after. */
    static int latencyMs = LATENCY_MS;
    static int roundTicks = 500;
    static int rounds = 2;
    static Consumer<Session> beforeRound = c -> { };
    static java.util.function.Function<Session, String> afterRound = c -> null;
    private static final double[][] ROUNDS = {{0.3, 0.6}, {0.4, 1.0}};
    /** Room-relative: the start pad, the pads of two chambers in the solver's order, and the end pad. */
    private static final int[] START = {15, 12};
    private static final int[] END = {15, 14};
    private static final int[][][] CELLS = {{{4, 14}, {10, 14}, {10, 20}, {4, 20}}, {{12, 28}, {12, 22}, {18, 22}, {18, 28}}};
    /** Hypixel's landings: one block diagonally into the chamber from its first pad; {x, z, yaw toward the end pad}. */
    private static final double[][] LANDINGS = {{5.5, 15.5, -95.7}, {13.5, 27.5, -171.3}, {16.5, 15.5, 0.0}};
    private static final int[] CHEST = {15, 70, 20};
    private static final Identifier LATE = Identifier.fromNamespaceAndPath("testkit", "maze1223_twice");

    private static boolean hooked;
    private static volatile int tickNo;
    private static volatile boolean twice;
    private static volatile boolean watching;
    /** His own forward key, held from the test. */
    private static volatile boolean hisKey;
    private static volatile int seq;
    private static volatile int landedAt;
    private static volatile int landings;
    private static volatile int keyless;
    private static volatile int clicks;
    private static volatile int clickAt;
    /** The tick of the first click: a slow answer brings more, half a second apart, and those are not late. */
    private static volatile int firstClickAt;
    private static volatile int closes;
    /** The server's own close of the window: it does that once he is out of the chest's reach, and the mod then drops a close it held. */
    private static volatile int serverCloses;

    private final int[] cr;

    HxMaze1223Cases(int[] cr) {
        this.cr = cr;
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "click", "move", "tp", "twice"}) {
            s.test("1223-hx-maze-same-" + a, c -> {
                if (!Mod.isCheat()) {
                    c.skipLegit("legit jar: Auto Teleport Maze is cheat-only");
                    return;
                }
                dungeon(c);
                BlockPos mid = ((BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 0)).atY(69);
                new HxMaze1223Cases(new int[]{mid.getX() - 15, mid.getZ() - 15, 0}).same(c, a);
            });
        }
    }

    /** After the mod's own START handlers: what the auto did in this tick is there to read. */
    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(LATE, Identifier.parse("testkit:sametick_late")); // his action sees this tick
        ClientTickEvents.START_CLIENT_TICK.register(LATE, mc -> {
            tickNo++;
            if (mc.player == null || !watching) {
                return;
            }
            if (twice) {
                Object e = Mod.staticCall(MAP, "currentRoomEntry");
                ModUnderTest.staticCall(Mod.ROOT + MAZE, "tick", new Class<?>[]{Minecraft.class, String.class},
                        new Object[]{mc, e == null ? null : Mod.field(e, "name")});
            }
            if (hisKey) {
                mc.options.keyUp.setDown(true);
            }
            int s = teleports();
            if (s != seq) {
                seq = s;
                landedAt = tickNo;
                landings++;
                boolean key = mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown()
                        || mc.options.keyRight.isDown();
                keyless += key ? 0 : 1;
            }
        });
    }

    private static int teleports() {
        return (Integer) Mod.staticCall("puzzlesolvers.TeleportMazeSolverFeature", "getTeleportSeq");
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemOnPacket || p instanceof ServerboundContainerClosePacket cc && cc.getContainerId() != 0
                || p instanceof ServerboundMovePlayerPacket m && m.hasRotation();
    }

    private BlockPos at(int x, int y, int z) {
        return new BlockPos(cr[0] + x, y, cr[1] + z);
    }

    private void fill(Session c, int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        c.server().command(String.format("fill %d %d %d %d %d %d minecraft:%s", cr[0] + x0, y0, cr[1] + z0, cr[0] + x1, y1,
                cr[1] + z1, block));
    }

    /** A pad and the slabs beside it that lie inside {@code x0..x1, z0..z1}. */
    private void pad(Session c, int[] pad, int x0, int z0, int x1, int z1) {
        fill(c, Math.max(x0, pad[0] - 1), 69, Math.max(z0, pad[1] - 1), Math.min(x1, pad[0] + 1), 69, Math.min(z1, pad[1] + 1),
                "smooth_stone_slab[type=bottom]");
        fill(c, pad[0], 69, pad[1], pad[0], 69, pad[1], "end_portal_frame");
    }

    private void walls(Session c, int x0, int z0, int x1, int z1) {
        fill(c, x0, 69, z0, x1, 72, z0, "stone");
        fill(c, x0, 69, z1, x1, 72, z1, "stone");
        fill(c, x0, 69, z0, x0, 72, z1, "stone");
        fill(c, x1, 69, z0, x1, 72, z1, "stone");
    }

    private void build(Session c) {
        c.server().command("forceload add " + (cr[0] - 1) + " " + (cr[1] - 6) + " " + (cr[0] + 44) + " " + (cr[1] + 31));
        fill(c, -1, 67, -6, 44, 68, 31, "stone");
        for (int y = 129; y >= 69; y -= 16) {
            fill(c, -1, Math.max(69, y - 15), -6, 44, y, 31, "air");
        }
        walls(c, 3, 13, 11, 21);
        walls(c, 11, 21, 19, 29);
        walls(c, 11, 13, 19, 21);
        fill(c, 11, 70, 13, 19, 72, 13, "iron_bars"); // the raised row behind the end pad: he can stand on its edge
        for (int[] p : CELLS[0]) {
            pad(c, p, 4, 14, 10, 20);
        }
        for (int[] p : CELLS[1]) {
            pad(c, p, 12, 22, 18, 28);
        }
        pad(c, END, 12, 14, 18, 20);
        pad(c, START, 12, 6, 18, 12);
        fill(c, CHEST[0], 69, CHEST[2], CHEST[0], 69, CHEST[2], "stone");
        fill(c, CHEST[0], 70, CHEST[2], CHEST[0], 70, CHEST[2], "chest[facing=north]");
    }

    private static void config(boolean on) {
        for (String s : new String[]{"setAutoPuzzlesMasterEnabled", "setAutoTeleportMazeEnabled"}) {
            Mod.set(CFG, s, on);
        }
        Mod.set("puzzlesolvers.TeleportMazeSolverConfig", "setEnabled", on);
    }

    /** The room's identity, corner and rotation in the live map's first tile. Client thread. */
    private void map() {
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

    static boolean inRoom() {
        Object e = Mod.staticCall(MAP, "currentRoomEntry");
        return e != null && ROOM.equals(Mod.field(e, "name"));
    }

    /** On the floor, a slab or a pad to step onto within two ticks of his speed. */
    private static boolean stepAhead(Minecraft mc) {
        var v = mc.player.getDeltaMovement();
        return mc.player.getY() == 69.0 && !mc.level.noCollision(mc.player, mc.player.getBoundingBox().expandTowards(v.x * 2, 0.0, v.z * 2));
    }

    private static int corrections() {
        return (Integer) Mod.staticCall("util.ServerCorrections", "reports");
    }

    private static int windows() {
        return (Integer) Mod.staticCall("util.ChestWindows", "count");
    }

    void tp(Session c, double x, double y, double z, double yaw) {
        c.server().command(String.format(Locale.ROOT, "tp @p %.1f %.1f %.1f %.1f 0", cr[0] + x, y, cr[1] + z, yaw));
    }

    /** Which teleport the pad under his feet makes after {@code hop} of them, or -1 while he stands on none that fires. */
    private int fires(BlockPos feet, int hop) {
        int[][] pads = switch (hop) {
            case 0 -> new int[][]{START};
            case 1, 2 -> CELLS[hop - 1];
            default -> new int[][]{END};
        };
        for (int i = 0; i < pads.length; i++) {
            if (feet.equals(at(pads[i][0], 69, pads[i][1]))) {
                return (hop == 1 || hop == 2) && i == 0 ? -1 : hop; // the pad he landed beside leads back
            }
        }
        return -1;
    }

    void same(Session c, String a) {
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.KEY_OPEN_CLICK;
            case "move" -> SameTick.Act.MOVE;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        SameTick st = null;
        Consumer<Packet<?>> prevTap = null;
        Consumer<Packet<?>> prevIn = null;
        boolean tapped = false;
        BlockPos chest = at(CHEST[0], CHEST[1], CHEST[2]);
        BlockPos out = at(41, 69, 15);
        try {
            build(c);
            c.server().command("gamemode survival @p");
            built(c);
            c.hx().call("dungeon.tp", "x", out.getX() + 0.5, "y", 69.0, "z", out.getZ() + 0.5, "yaw", 90f, "pitch", 0f);
            c.hx().give(4, "minecraft:stick");
            c.hx().give(5, "minecraft:stick");
            c.hx().chat("[NPC] Mort: Here, I found this map when I first entered the dungeon.");
            c.waitUntil("standing outside, the chest loaded", mc -> mc.player.onGround()
                    && mc.level.getBlockState(chest).is(Blocks.CHEST), 200);
            c.ctx().waitTicks(10);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                Mod.staticCall("util.RightClick", "reset"); // an earlier case's unpaired block click
                map();
                config(true);
                Latency.install(latencyMs);
                seq = teleports();
                return null;
            });
            st = act == null ? null : c.onClient(mc -> {
                SameTick t = SameTick.start(act, act == SameTick.Act.SWAP ? 5 : 3, HxMaze1223Cases::feature, 4, 5);
                return act == SameTick.Act.KEY_OPEN_CLICK ? t.armedBy(() -> clickAt == tickNo) // E in the chest click's own tick
                        : act == SameTick.Act.MOVE || act == SameTick.Act.TP ? t : t.forceWhen(() -> landedAt == tickNo);
            });
            prevTap = PacketTrace.tap;
            Consumer<Packet<?>> chain = prevTap;
            PacketTrace.tap = p -> {
                if (chain != null) {
                    chain.accept(p);
                }
                if (act == SameTick.Act.TP) {
                    wire(p);
                }
                if (p instanceof ServerboundUseItemOnPacket u && McPackets.useItemOnHitResult(u).getBlockPos().equals(chest)) {
                    clicks++;
                    clickAt = tickNo + 1; // the auto clicks at START, before this tick is counted
                    firstClickAt = clicks == 1 ? clickAt : firstClickAt;
                } else if (p instanceof ServerboundContainerClosePacket cc && cc.getContainerId() != 0) {
                    closes++;
                }
            };
            tapped = true;
            prevIn = PacketTrace.inTap;
            Consumer<Packet<?>> inChain = prevIn;
            PacketTrace.inTap = p -> {
                if (inChain != null) {
                    inChain.accept(p);
                }
                if (p instanceof net.minecraft.network.protocol.game.ClientboundContainerClosePacket) {
                    serverCloses++;
                }
            };
            twice = "twice".equals(a);
            if (act == SameTick.Act.TP) {
                c.server().command("grim consoledebug Player0"); // its predicted and actual move per tick, into the server log
            }
            List<String> bad = new ArrayList<>();
            for (int round = 0; round < rounds; round++) {
                beforeRound.accept(c);
                String r = round(c, act, ROUNDS[round][0], ROUNDS[round][1], out);
                r = r == null ? afterRound.apply(c) : r;
                if (r != null) {
                    bad.add("round " + (round + 1) + ": " + r);
                }
            }
            c.check(bad.isEmpty(), String.join("; ", bad));
            if (st != null) {
                PacketTrace.tap = prevTap;
                tapped = false;
                SameTick.judge(c, st, "maze", SameTick.Expect.ACTED);
                st = null;
            }
        } finally {
            if (act == SameTick.Act.TP) {
                c.server().command("grim consoledebug Player0");
            }
            twice = false;
            watching = false;
            hisKey = false;
            if (tapped) {
                PacketTrace.inTap = prevIn;
                PacketTrace.tap = prevTap;
            }
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", null);
                Latency.remove();
                for (var k : new net.minecraft.client.KeyMapping[]{mc.options.keyUp, mc.options.keyDown, mc.options.keyLeft,
                        mc.options.keyRight, mc.options.keySprint}) {
                    k.setDown(false);
                }
                config(false);
                Mod.staticCall(MAP, "resetGrid", "testkit");
                return null;
            });
            c.server().command("attribute @p minecraft:movement_speed base set 0.10");
            c.server().command("attribute @p minecraft:step_height base set 0.6");
            c.server().command("gamemode creative @p");
            c.server().command("forceload remove all");
            for (int s : new int[]{4, 5}) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }

    /** The movement as it leaves, for reading a Simulation flag: position, speed, the keys and the sprint state behind it. */
    private static void wire(Packet<?> p) {
        Minecraft mc = Minecraft.getInstance();
        String what = p instanceof ServerboundMovePlayerPacket m ? m.hasPosition() ? "pos" : "rot"
                : p instanceof net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket ? "ACCEPT"
                : p instanceof net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket pc ? pc.getAction().toString()
                : p instanceof net.minecraft.network.protocol.game.ServerboundPlayerInputPacket in ? in.input().toString() : null;
        if (what == null || mc.player == null) {
            return;
        }
        var at = mc.player.position();
        var v = mc.player.getDeltaMovement();
        System.out.println(String.format(Locale.ROOT, "[maze-wire] %d %s at %.4f %.4f %.4f yaw %.2f speed %.4f %.4f %.4f ground %b wall %b "
                        + "sprint %b keys %d%d%d%d", tickNo, what, at.x, at.y, at.z, mc.player.getYRot(), v.x, v.y, v.z, mc.player.onGround(),
                mc.player.horizontalCollision, mc.player.isSprinting(), mc.options.keyUp.isDown() ? 1 : 0,
                mc.options.keyDown.isDown() ? 1 : 0, mc.options.keyLeft.isDown() ? 1 : 0, mc.options.keyRight.isDown() ? 1 : 0));
    }

    /** One maze from the entrance to the auto's last step; what went wrong, or null. */
    private String round(Session c, SameTick.Act act, double speed, double step, BlockPos out) {
        c.server().command(String.format(Locale.ROOT, "attribute @p minecraft:movement_speed base set %.2f", speed));
        c.server().command(String.format(Locale.ROOT, "attribute @p minecraft:step_height base set %.1f", step));
        c.server().command(String.format(Locale.ROOT, "tp @p %.1f 69 %.1f 0 0", out.getX() + 0.5, out.getZ() + 0.5));
        c.waitUntil("outside the maze", mc -> !inRoom() && mc.player.onGround(), 200);
        c.ctx().waitTicks(30); // the chest's lid is shut again
        c.onClient(mc -> {
            Mod.setField(MAZE, "mazeFinished", false);
            seq = teleports();
            landings = 0;
            keyless = 0;
            clicks = 0;
            clickAt = -1;
            firstClickAt = -1;
            closes = 0;
            serverCloses = 0;
            landedAt = -1;
            watching = true;
            return null;
        });
        c.ctx().waitTicks(3); // outside with the maze open again, so the entrance walk is armed
        int windows0 = c.onClient(mc -> windows());
        tp(c, 15.5, 69.0, 6.5, 0.0); // the entrance: the auto walks onto the start pad itself
        int hop = 0;
        int last = tickNo;       // the pads' clock starts over at every teleport
        int startOn = -1;        // first tick in the start pad's block
        int startOff = 0;        // ticks out of it among the four after that one: the pad's first check can come at any of them
        boolean sent = false;
        int endAt = -1;
        int outAt = -1;
        int stopAt = -1;
        int t = 0;
        int stepHop = -1;
        int reports0 = c.onClient(mc -> corrections());
        for (; t < roundTicks; t++) {
            if (act == SameTick.Act.TP && !sent) {
                int at = hop;
                boolean before = stepHop != hop && c.onClient(mc -> stepAhead(mc));
                if (hop == 4 && t % 7 == 3) {
                    c.server().command("execute as @a at @s run tp @s ~ ~ ~"); // open floor: he keeps his speed
                } else if (hop < 4 && (before || t % 7 == 3)
                        && c.onClient(mc -> mc.player.getDeltaMovement().horizontalDistance() > 0.02)) {
                    // A real correction: back to where the server has him, his speed gone. One that keeps his speed ("~ ~ ~") or
                    // moves nothing can be followed by a step up GrimAC refuses with any keys, so with no mod at all.
                    c.server().command("execute as @a run tp @s @s");
                    stepHop = before ? at : stepHop;
                }
            }
            c.ctx().waitTick();
            int now = tickNo;
            BlockPos feet = c.onClient(mc -> mc.player.blockPosition());
            if (sent && (hop < 4 ? landedAt > last : feet.getZ() < cr[1] + 13)) {
                sent = false;
                last = now;
                endAt = hop == 3 ? landedAt : endAt;
                outAt = hop == 4 ? now : outAt;
            } else if (!sent && hop == 0 && startOn < 0 && fires(feet, 0) >= 0) {
                startOn = now;
                last = now - 1; // its first check comes four ticks from here
            } else if (!sent && hop < 4 && (now - last) % 5 == 0 && fires(feet, hop) >= 0) {
                if (hop < 3) {
                    tp(c, LANDINGS[hop][0], 69.5, LANDINGS[hop][1], LANDINGS[hop][2]);
                } else {
                    tp(c, 15.0, 69.0, 8.0, 0.0);
                }
                hop++;
                sent = true;
            }
            if (startOn >= 0 && now > startOn && now <= startOn + 4 && !feet.equals(at(START[0], 69, START[1]))) {
                startOff++;
            }
            if (act == SameTick.Act.MOVE && clicks > 0 && stopAt < 0) {
                stopAt = now + 10;
                c.onClient(mc -> {
                    Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", Set.of("key.forward"));
                    hisKey = true;
                    return null;
                });
            }
            if (stopAt >= 0 && now >= stopAt && hisKey) {
                c.onClient(mc -> {
                    Mod.setField("autopuzzles.AutoPuzzleUtil", "heldForTest", null);
                    hisKey = false;
                    mc.options.keyUp.setDown(false);
                    return null;
                });
            }
            if (stopAt >= 0 ? now > stopAt + 20 : c.onClient(mc -> (Boolean) Mod.field(MAZE, "mazeFinished"))) {
                break;
            }
        }
        String stage = c.onClient(mc -> {
            watching = false;
            boolean key = mc.options.keyUp.isDown() || mc.options.keyDown.isDown() || mc.options.keyLeft.isDown()
                    || mc.options.keyRight.isDown();
            return Mod.field(MAZE, "finishStage") + (key ? " with a movement key down" : "");
        });
        for (int w = 0; w < 40 && clicks > 0 && closes == 0 && serverCloses == 0; w++) {
            c.ctx().waitTick(); // the close leaves once he stands still (StillHold)
        }
        int opened = c.onClient(mc -> windows()) - windows0;
        c.note(String.format(Locale.ROOT, "speed %.1f step %.1f: %d landing(s), %d without a key in their own tick, chest clicked %d "
                        + "tick(s) after the last one, sent out after %d, %d chest click(s), %d window(s), %d close(s), %d by the server, %s after %d tick(s), "
                        + "off the start pad %d of the 4 ticks after he got on it",
                speed, step, landings, keyless, firstClickAt - endAt, outAt - endAt, clicks, opened, closes, serverCloses, stage, t, startOff));
        if (landings < 3 || endAt < 0) {
            return "the auto never got to the last cell (" + landings + " landing(s), hop " + hop + ")";
        }
        if (clicks == 0 || opened == 0 || closes == 0 && serverCloses == 0) {
            return "the chest was not opened and closed: " + clicks + " click(s), " + opened + " window(s), " + closes + " close(s), " + serverCloses + " by the server";
        }
        if (act == SameTick.Act.MOVE) {
            return "DONE".equals(stage) ? null : "his key did not end the auto: " + stage;
        }
        if (outAt < 0 || t >= roundTicks) {
            return "not sent out and finished in " + roundTicks + " ticks (hop " + hop + ", " + stage + ")";
        }
        if (act == SameTick.Act.TP && c.onClient(mc -> corrections()) - reports0 < 3) {
            return "fewer than 3 server corrections were reported";
        }
        if (act == null && !twice && (keyless > 0 || firstClickAt - endAt > 2 || startOff > 0)) {
            return keyless + " landing(s) without a key in their own tick, chest clicked " + (firstClickAt - endAt)
                    + " tick(s) after the last landing, off the start pad " + startOff
                    + " of the 4 ticks after he got on it (want 0, 2 or less, and 0)";
        }
        return null;
    }
}
