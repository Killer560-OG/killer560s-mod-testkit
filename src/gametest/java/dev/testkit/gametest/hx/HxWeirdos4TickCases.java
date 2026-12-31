package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.compat.McPackets;
import dev.testkit.harness.PacketTrace;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.level.block.ChestBlock;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * AUTO THREE WEIRDOS IN FOUR TICKS (mod weirdos-4tick-1227, cheat jar), on a GrimAC server (default and experimental
 * checkouts) with a faked Three Weirdos room. Each talk is answered {@link #LINE_DELAY} ticks later, as his logs show
 * Hypixel at 40 ms; a chest clicked before all three spoke to him is refused as Hypixel refuses it.
 * <ul>
 *   <li>1227-hx-weirdos-4tick: the talks go in three ticks running and the chest the next one when the lines heard by then
 *       prove it (a solution line first, or two chests ruled out); a proof only in the last line costs no more than a tick
 *       past its arrival; a lost talk is made again (refused chest, or no third line).</li>
 *   <li>1227-hx-weirdos-same-use, -dig, -swap, -click, -tp, -again: his action (or a teleport accept, or a second round)
 *       in the auto's own ticks.</li>
 *   <li>1227-hx-weirdos-crouch (weirdos-crouch-1227), -crouch-same-*: he lands crouched by a real etherwarp; every talk and
 *       the chest click go with the sneak the server has still down, and it is let go after the chest.</li>
 *   <li>1227-hx-weirdos-crouch-trip: the sneak never goes up between the landing and the warp out.</li>
 *   <li>1227-hx-weirdos-early (weirdos-early-1227), -early-same-*: the stands are sent only after he stands there with
 *       the auto on; the first talk goes in the first tick the client has them, and with none sent the camera comes back.</li>
 * </ul>
 * The crouched legs run as under Auto Secret (the path keeps its sneak through the flight); the room turns into a puzzle
 * room as he lands.
 */
final class HxWeirdos4TickCases {

    private static final String MODEL = "dungeon.DungeonModel";
    private static final String AUTO = "autopuzzles.AutoPuzzlesConfig";
    private static final String SOLVER = "puzzlesolvers.WeirdosSolverConfig";
    private static final String FEATURE = "puzzlesolvers.WeirdosSolverFeature";
    private static final int[] CLAY = {-430, -440, 0};
    private static final String[] NAMES = {"Marshall", "Rose", "Virginia"};
    private static final int LINE_DELAY = 2;
    private static final int STICK_SLOT = 4;

    private static final String SOLUTION = "My chest has the reward and I'm telling the truth!";
    private static final String WRONG = "One of us is telling the truth!";
    private static final String OTHER = "Hmm.";

    /** Lines by weirdo (in talk order), the talk (0-based, over the leg) that is lost, the chest that pays (talk order). */
    private record Leg(String name, int reward, String[] lines, int lost) {
    }

    private static final Leg FIRST = new Leg("solution first", 0, new String[]{SOLUTION, WRONG, WRONG}, -1);
    private static final Leg TWO_WRONG = new Leg("two ruled out", 2, new String[]{WRONG, WRONG, SOLUTION}, -1);
    private static final Leg LAST = new Leg("proof in the last line", 2, new String[]{WRONG, OTHER, SOLUTION}, -1);
    private static final Leg REFUSED = new Leg("second talk lost", 2, new String[]{WRONG, OTHER, SOLUTION}, 1);
    private static final Leg SILENT = new Leg("third talk lost", 2, new String[]{WRONG, OTHER, SOLUTION}, 2);
    /** His run 12-31 12:51:44: none of the three talks answered, the run's guide speaking into the room meanwhile. */
    private static final Leg ALL_LOST = new Leg("all three talks lost", 2, new String[]{WRONG, OTHER, SOLUTION}, -2);
    /** Two weirdos answer and the guide speaks: three lines, but not three weirdos. */
    private static final Leg THIRD_LOST_GUIDE = new Leg("third talk lost, guide speaks", 2, new String[]{WRONG, OTHER, SOLUTION}, 2);
    /** The most ticks from a lost round's third talk to the talking again, with no lag. */
    private static final int AGAIN_WITHIN = 25;

    private static boolean hooked;
    private static volatile int tickNo;
    private static volatile Leg leg;
    private static final List<BlockPos> chests = new ArrayList<>();
    private static final List<Integer> clickIds = new ArrayList<>();
    /** Weirdo of each talk, its tick, and the lines still to deliver ({tick, weirdo}). */
    private static final List<int[]> talks = new ArrayList<>();
    private static final List<int[]> due = new ArrayList<>();
    /** {tick, chest} of each chest click. */
    private static final List<int[]> opened = new ArrayList<>();
    private static final boolean[] spoke = new boolean[3];
    /** First tick start at which the delivered lines and three talks proved the chest; -1 before. */
    private static volatile int provenTick;
    private static volatile int refusals;
    /** Each weirdo's place in the talk order (-1 before its first talk): a leg's lines and reward go by it. */
    private static final int[] role = new int[3];
    private static int roles;
    /** A late leg: the stands are sent after the auto is on; the first tick the client has one, -1 before. */
    private static boolean late;
    private static volatile boolean watching;
    /** Before a late leg's stands are sent: listen, and whether a look sent then faced their side. */
    private static volatile boolean unsent, facedUnsent;
    private static volatile int seenTick;
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String BREAKER = "minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={}]";
    private static final int AOTV_SLOT = 2;
    /** The spot the crouched legs land on; armed until the auto is switched on at that landing. */
    private static volatile net.minecraft.world.phys.Vec3 spot;
    private static volatile boolean armed;
    private static volatile boolean shiftNow;
    /** Since the landing: clicks sent standing, the tick the sneak went up, and the tick of the next warp's use. */
    private static volatile int standingClicks;
    private static volatile int stoodTick;
    private static volatile int warpOutTick;
    private static volatile BlockPos tripGoal;
    /** The stubbed room entry, and the same-tick act to start at the landing. */
    private static Object roomEntry;
    private static volatile java.util.function.Supplier<SameTick> startAct;
    private static volatile SameTick landedAct;

    private HxWeirdos4TickCases() {
    }

    static void register(Session s) {
        s.test("1227-hx-weirdos-4tick", c -> run(c, null, List.of(FIRST, TWO_WRONG, LAST, REFUSED, SILENT)));
        for (String a : new String[]{"use", "dig", "swap", "click", "tp"}) {
            s.test("1227-hx-weirdos-same-" + a, c -> run(c, a, List.of(FIRST, TWO_WRONG, LAST)));
        }
        s.test("1231-hx-weirdos-lost", c -> run(c, null, List.of(ALL_LOST, THIRD_LOST_GUIDE)));
        s.test("1227-hx-weirdos-early", c -> runLate(c, null, List.of(FIRST, TWO_WRONG, LAST)));
        for (String a : new String[]{"use", "dig", "swap", "click", "tp"}) {
            s.test("1227-hx-weirdos-early-same-" + a, c -> runLate(c, a, List.of(FIRST, TWO_WRONG)));
        }
        s.test("1227-hx-weirdos-same-again", c -> run(c, "again", List.of(FIRST, FIRST, TWO_WRONG, TWO_WRONG)));
        s.test("1227-hx-weirdos-crouch", c -> run(c, null, List.of(FIRST, TWO_WRONG, LAST), true, false));
        s.test("1227-hx-weirdos-crouch-trip", c -> run(c, null, List.of(FIRST, TWO_WRONG), true, true));
        for (String a : new String[]{"use", "dig", "swap", "click", "tp"}) {
            s.test("1227-hx-weirdos-crouch-same-" + a, c -> run(c, a, List.of(FIRST, TWO_WRONG, LAST), true, false));
        }
        s.test("1227-hx-weirdos-crouch-same-again",
                c -> run(c, "again", List.of(FIRST, FIRST, TWO_WRONG, TWO_WRONG), true, false));
    }

    private static void say(Minecraft mc, int weirdo, String line) {
        mc.getConnection().handleSystemChat(new ClientboundSystemChatPacket(
                Component.literal("[NPC] " + NAMES[weirdo] + ": " + line), false));
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        Identifier phase = Identifier.fromNamespaceAndPath("testkit", "weirdos_lines");
        // After the mod's tick counter, before Auto Puzzles' START handler: a line is in as a packet would be.
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(
                Identifier.fromNamespaceAndPath("killer560smod", "client_tick_count"), phase);
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(phase, Event.DEFAULT_PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(phase, mc -> {
            tickNo++;
            Leg l = leg;
            if (l == null || mc.getConnection() == null) {
                return;
            }
            if (armed && mc.player != null && mc.player.position().distanceToSqr(spot) < 0.05) {
                armed = false;
                mc.player.getInventory().setSelectedSlot(STICK_SLOT);
                standingClicks = 0;
                stoodTick = -1;
                Mod.setField(roomEntry, "type", "PUZZLE");
                if (startAct != null) {
                    landedAct = startAct.get();
                    startAct = null;
                }
                if (landedAct != null) {
                    landedAct.allow(-1);
                }
                enable(true);
            }
            if (tripGoal != null && !opened.isEmpty() && tickNo > opened.get(opened.size() - 1)[0]) {
                BlockPos to = tripGoal;
                tripGoal = null;
                Mod.staticCall(CE, "etherPathExact", to, null);
            }
            if (watching && mc.level != null) {
                for (Entity e : mc.level.entitiesForRendering()) {
                    for (int i = 0; i < 3; i++) {
                        BlockPos p = chests.get(i);
                        if (e instanceof ArmorStand && e.getName().getString().equals("CLICK")
                                && e.distanceToSqr(p.getX() - 0.5, p.getY(), p.getZ() + 0.5) < 0.1) {
                            clickIds.set(i, e.getId());
                            seenTick = seenTick < 0 ? tickNo : seenTick;
                        }
                    }
                }
                watching = clickIds.contains(-1);
            }
            for (int[] d : List.copyOf(due)) {
                if (d[0] <= tickNo) {
                    due.remove(d);
                    if (d[1] == -2) {
                        mc.getConnection().handleSystemChat(new ClientboundSystemChatPacket(
                                Component.literal("[NPC] Mort: Good luck."), false));
                    } else if (d[1] < 0) {
                        say(mc, 0, "Talk to all of us first!");
                        refusals++;
                    } else {
                        say(mc, d[1], l.lines[role[d[1]]]);
                    }
                }
            }
            if (provenTick < 0 && clickIds.size() == 3 && talks.size() >= 3
                    && (Mod.staticCall(FEATURE, "getCorrectChestPos") != null
                    || (Integer) Mod.staticCall(FEATURE, "getWrongChestCount") >= 2)) {
                provenTick = tickNo;
            }
        });
    }

    private static void onSent(Packet<?> p) {
        Leg l = leg;
        if (l == null) {
            return;
        }
        if (unsent && p instanceof net.minecraft.network.protocol.game.ServerboundMovePlayerPacket m && m.hasRotation()
                && Math.abs(net.minecraft.util.Mth.wrapDegrees(m.getYRot(180f) - 180f)) >= 90f) {
            facedUnsent = true;
        }
        if (p instanceof ServerboundPlayerInputPacket in) {
            if (shiftNow && !in.input().shift() && stoodTick < 0 && !armed) {
                stoodTick = tickNo;
            }
            shiftNow = in.input().shift();
        } else if (p instanceof ServerboundUseItemPacket && !opened.isEmpty() && warpOutTick < 0) {
            warpOutTick = tickNo;
        } else if (p instanceof ServerboundInteractPacket i) {
            int w = clickIds.indexOf(i.entityId());
            if (w >= 0) {
                standingClicks += shiftNow ? 0 : 1; // the auto's own: his use click lands on a name stand
                if (role[w] < 0) {
                    role[w] = roles++;
                }
                if (talks.size() == 2 && (l == ALL_LOST || l == THIRD_LOST_GUIDE)) {
                    due.add(new int[]{tickNo + LINE_DELAY, -2});
                }
                if (l.lost == -2 ? talks.size() >= 3 : talks.size() != l.lost) {
                    spoke[w] = true;
                    due.add(new int[]{tickNo + LINE_DELAY, w});
                }
                talks.add(new int[]{tickNo, w});
            }
        } else if (p instanceof ServerboundUseItemOnPacket u) {
            int at = chests.indexOf(McPackets.useItemOnHitResult(u).getBlockPos());
            if (at >= 0) {
                standingClicks += shiftNow ? 0 : 1;
                opened.add(new int[]{tickNo, role[at]});
                if (!(spoke[0] && spoke[1] && spoke[2])) {
                    due.add(new int[]{tickNo + LINE_DELAY, -1});
                }
            }
        }
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundInteractPacket
                || p instanceof ServerboundUseItemOnPacket u && chests.contains(McPackets.useItemOnHitResult(u).getBlockPos());
    }

    private static void enable(boolean on) {
        ModUnderTest.call(ModUnderTest.config("com.killer560.hub." + AUTO), "setAutoWeirdosEnabled",
                new Class<?>[]{boolean.class}, new Object[]{on});
    }

    private static HxKit.Settings room(Session c) {
        Object old = c.onClient(mc -> Mod.field(MODEL, "rooms"));
        Object stub = c.onClient(mc -> stub(old));
        return new HxKit.Settings(c).custom(() -> Mod.staticCall(MODEL, "install", stub), () -> Mod.staticCall(MODEL, "install", old));
    }

    private static Object stub(Object old) {
        try {
            Class<?> rooms = Mod.cls("dungeon.DungeonModel$Rooms");
            Object entry = Mod.cls("roomdatabase.RoomEntry").getDeclaredConstructor().newInstance();
            Mod.setField(entry, "name", "Three Weirdos");
            roomEntry = entry;
            return java.lang.reflect.Proxy.newProxyInstance(rooms.getClassLoader(), new Class<?>[]{rooms}, (p, m, a) -> switch (m.getName()) {
                case "isInBoss", "isRoomCleared", "hasRoomStates" -> false;
                case "currentRoomIndex" -> 0;
                case "currentRoomEntry", "roomEntryAt" -> entry;
                case "currentRoomClayAndRotation" -> CLAY.clone();
                case "identifiedRoomsWithRotation" -> List.of(new int[]{0, CLAY[0], CLAY[1], CLAY[2]});
                case "resetGeneration" -> 1;
                case "roomNameAt" -> "Three Weirdos";
                case "roomWorldBounds" -> new int[]{CLAY[0], CLAY[1], CLAY[0] + 31, CLAY[1] + 31};
                default -> m.invoke(old, a);
            });
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static void run(Session c, String a, List<Leg> legs) {
        run(c, a, legs, false, false);
    }

    private static void runLate(Session c, String a, List<Leg> legs) {
        late = true;
        try {
            run(c, a, legs);
        } finally {
            late = false;
            watching = false;
        }
    }

    private static void summon(Session c, List<BlockPos> put) {
        for (int i = 0; i < 3; i++) {
            BlockPos p = put.get(i);
            for (String name : new String[]{NAMES[i], "CLICK"}) {
                // A quarter block under the floor level, as Hypixel sends its CLICK stands.
                c.server().command(String.format(Locale.ROOT, "summon minecraft:armor_stand %.2f %.2f %.2f "
                                + "{Invisible:1b,NoGravity:1b,CustomName:\"%s\",Tags:[\"weirdo4\"]}",
                        p.getX() - 0.5, p.getY() - 0.25, p.getZ() + 0.5, name));
            }
        }
    }

    private static void run(Session c, String a, List<Leg> legs, boolean crouch, boolean trip) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Puzzles is cheat-only");
            return;
        }
        SameTick.Act act = a == null ? null : switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> crouch ? SameTick.Act.KEY_OPEN_CLICK : SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        // He stands at (px+.5, pz+.5): room block 15,22, the stands on 13,24, 15,25 and 17,24 as in his rooms.
        int px = CLAY[0] + 15;
        int pz = CLAY[1] + 22;
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        c.ctx().waitTicks(20);
        int y = c.onClient(mc -> ((BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real", 15, 69, 15, CLAY)).getY());
        List<BlockPos> put = List.of(new BlockPos(px - 1, y, pz + 2), new BlockPos(px + 3, y, pz + 2), new BlockPos(px + 1, y, pz + 3));
        SameTick st = null;
        Object secret = crouch ? c.onClient(mc -> Mod.field("autoclear.ClearHooks", "secretRunning")) : null;
        Consumer<Packet<?>> prevTap = null;
        boolean tapped = false;
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings r = room(c);
                HxKit.Settings on = new HxKit.Settings(c).with(AUTO, "AutoPuzzlesMasterEnabled", true).with(SOLVER, "Enabled", true).with(AUTO, "WeirdosTalkToNpcs", true)
                        .with(AUTO, "WeirdosDelayMs", 0).with(AUTO, "AutoWeirdosEnabled", false)) {
            c.server().command(String.format("fill %d %d %d %d %d %d air", px - 6, y - 1, pz - 6, px + 8, y + 5, pz + 8));
            c.server().command(String.format("fill %d %d %d %d %d %d stone", px - 6, y - 1, pz - 6, px + 8, y - 1, pz + 8));
            for (int i = 0; i < 3; i++) {
                BlockPos p = put.get(i);
                c.server().command(String.format("setblock %d %d %d minecraft:chest", p.getX(), p.getY(), p.getZ()));
                c.server().command(String.format("setblock %d %d %d minecraft:stone", p.getX(), p.getY() + 1, p.getZ()));
            }
            if (!late) {
                summon(c, put);
            }
            c.server().command("gamemode survival @p");
            c.server().command("clear @p");
            c.ctx().waitTicks(10);
            c.hx().give(STICK_SLOT, crouch ? BREAKER : "minecraft:stick");
            c.hx().give(STICK_SLOT + 1, crouch ? BREAKER : "minecraft:stick");
            if (crouch) {
                c.hx().give(AOTV_SLOT, AOTV);
                c.hx().call("dungeon.abilities", "enabled", true);
                c.waitUntil("the warp item in hand", mc -> !mc.player.getInventory().getItem(AOTV_SLOT).isEmpty()
                        && !mc.player.getInventory().getItem(STICK_SLOT).isEmpty(), 200);
                c.onClient(mc -> {
                    Mod.setField("autoclear.ClearHooks", "secretRunning", (java.util.function.BooleanSupplier) () -> true);
                    return null;
                });
            }
            c.waitUntil("the chests and six stands on the client", mc -> {
                int stands = 0;
                for (Entity e : mc.level.entitiesForRendering()) {
                    stands += e instanceof ArmorStand && e.distanceToSqr(px, y, pz) < 100 ? 1 : 0;
                }
                return stands == (late ? 0 : 6) && put.stream().allMatch(p -> mc.level.getBlockState(p).getBlock() instanceof ChestBlock);
            }, 200);
            List<String> bad = new ArrayList<>();
            int n = 0;
            for (Leg l : legs) {
                n++;
                double fromZ = crouch ? pz - 4.5 : pz + 0.5;
                if (late) {
                    c.server().command("kill @e[tag=weirdo4]");
                }
                // A late leg faces away: only the turn ahead of the stands can have him facing one.
                c.hx().call("dungeon.tp", "x", px + 0.5, "y", (double) y, "z", fromZ, "yaw", late ? 180f : 0f, "pitch", act == SameTick.Act.DIG ? 60f : 10f);
                c.waitUntil("standing at the spot", mc -> mc.player.onGround()
                        && mc.player.position().distanceToSqr(px + 0.5, y, fromZ) < 0.01, 200);
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(crouch ? AOTV_SLOT : STICK_SLOT);
                    return null;
                });
                c.ctx().waitTicks(10);
                c.onClient(mc -> {
                    Mod.staticCall("autopuzzles.AutoWeirdos", "reset", mc);
                    Mod.staticCall(FEATURE, "clearForNewRound");
                    chests.clear();
                    chests.addAll(put);
                    clickIds.clear();
                    // Talk order is nearest first: 2.47, 2.47, 2.75.
                    for (int i = 0; i < 3; i++) {
                        BlockPos p = put.get(i);
                        for (Entity e : mc.level.entitiesForRendering()) {
                            if (e instanceof ArmorStand && e.getName().getString().equals("CLICK")
                                    && e.distanceToSqr(p.getX() - 0.5, p.getY(), p.getZ() + 0.5) < 0.1) {
                                clickIds.add(e.getId());
                            }
                        }
                    }
                    talks.clear();
                    due.clear();
                    opened.clear();
                    java.util.Arrays.fill(spoke, false);
                    provenTick = -1;
                    refusals = 0;
                    standingClicks = 0;
                    stoodTick = -1;
                    warpOutTick = -1;
                    Mod.setField(roomEntry, "type", null);
                    java.util.Arrays.fill(role, -1);
                    roles = 0;
                    seenTick = -1;
                    if (late) {
                        clickIds.addAll(List.of(-1, -1, -1));
                        watching = true;
                    }
                    leg = l;
                    return null;
                });
                c.check(clickIds.size() == 3, clickIds.size() + " CLICK stands found");
                if (!tapped) {
                    java.util.function.Supplier<SameTick> start = () -> SameTick.start(act,
                            act == SameTick.Act.USE_CLICK ? 5 : act == SameTick.Act.DIG ? 3 : 1, HxWeirdos4TickCases::feature,
                            STICK_SLOT, STICK_SLOT + 1);
                    if (crouch) {
                        startAct = act == null ? null : start;
                        landedAct = null;
                    } else {
                        st = act == null ? null : c.onClient(mc -> start.get());
                    }
                    prevTap = PacketTrace.tap;
                    Consumer<Packet<?>> chain = prevTap;
                    PacketTrace.tap = p -> {
                        if (chain != null) {
                            chain.accept(p);
                        }
                        onSent(p);
                    };
                    tapped = true;
                }
                c.onClient(mc -> {
                    if (!crouch) {
                        facedUnsent = false;
                        unsent = late;
                        enable(true);
                        return null;
                    }
                    spot = new net.minecraft.world.phys.Vec3(px + 0.5, y, pz + 0.5);
                    tripGoal = trip ? new BlockPos(px, y - 1, pz - 4) : null;
                    armed = true;
                    Mod.staticCall("livemap.autoclear.TripCache", "clear");
                    Mod.staticCall(CE, "setExternalOwner", true);
                    Mod.staticCall(CE, "etherPathExact", new BlockPos(px, y - 1, pz), null);
                    return null;
                });
                if (late) {
                    c.ctx().waitTicks(8);
                    unsent = false;
                    summon(c, put);
                }
                boolean moved = false;
                // The right chest clicked with all three heard from: the solve.
                for (int t = 0; t < 140 && (opened.isEmpty() || !(spoke[0] && spoke[1] && spoke[2])
                        || opened.get(opened.size() - 1)[0] < tickNo - 6); t++) {
                    if (act == SameTick.Act.TP && !moved && !talks.isEmpty()) {
                        moved = true;
                        c.server().command("execute as @p at @s run tp @s ~ ~ ~");
                    }
                    c.ctx().waitTick();
                }
                c.ctx().waitTicks(crouch ? 25 : 8);
                if (crouch && landedAct != null) {
                    st = landedAct;
                }
                List<int[]> said = c.onClient(mc -> List.copyOf(talks));
                List<int[]> got = c.onClient(mc -> List.copyOf(opened));
                int proven = provenTick;
                boolean down = shiftNow;
                if (crouch && landedAct != null) {
                    c.onClient(mc -> {
                        landedAct.allow(0);
                        mc.player.closeContainer();
                        return null;
                    });
                }
                c.onClient(mc -> {
                    leg = null;
                    enable(false);
                    if (crouch) {
                        armed = false;
                        tripGoal = null;
                        Mod.staticCall(CE, "cancel");
                        Mod.staticCall(CE, "setExternalOwner", false);
                    }
                    return null;
                });
                int t0 = said.isEmpty() ? 0 : said.get(0)[0];
                c.note(String.format(Locale.ROOT, "leg %d (%s): talks at %s, proven at %d, chest click(s) %s (ticks from the first talk), "
                                + "%d refusal(s)", n, l.name, said.stream().map(s -> s[0] - t0 + "/w" + s[1]).toList(),
                        proven - t0, got.stream().map(o -> o[0] - t0 + "/chest" + o[1]).toList(), refusals));
                String wrong = null;
                if (got.isEmpty() || said.size() < 3) {
                    wrong = said.size() + " talk(s), " + got.size() + " chest click(s)";
                } else if (got.stream().anyMatch(o -> o[1] != l.reward)) {
                    wrong = "a wrong chest was clicked";
                } else if (got.size() != (l.lost == 1 ? 2 : 1)) {
                    wrong = got.size() + " chest clicks";
                } else if (l.lost != -1 && said.size() != 6) {
                    wrong = said.size() + " talks, want all three again after the lost one";
                } else if (l.lost == 1 && refusals != 1) {
                    wrong = refusals + " refusals, want 1";
                } else if (late && !facedUnsent) {
                    // Read off the wire: a dig of his turns the body back to his view for its own tick.
                    wrong = "no look toward a weirdo was sent before the stands were";
                } else if (late && act == null && said.get(0)[0] != seenTick) {
                    wrong = "first talk " + (said.get(0)[0] - seenTick) + " tick(s) after the client had the stands";
                } else if ((l == ALL_LOST || l == THIRD_LOST_GUIDE) && said.get(3)[0] - said.get(2)[0] > AGAIN_WITHIN) {
                    wrong = "talked again only " + (said.get(3)[0] - said.get(2)[0]) + " ticks after the lost round";
                } else if (act == null) {
                    int c3 = said.get(2)[0];
                    if (said.get(1)[0] != t0 + 1 || c3 != t0 + 2) {
                        wrong = "the talks were not in three ticks running";
                    } else if (l.lost == -1 && got.get(0)[0] > Math.max(c3 + 1, proven + 1)) {
                        wrong = "the chest went " + (got.get(0)[0] - t0) + " ticks after the first talk, proven at " + (proven - t0);
                    } else if (l == FIRST && got.get(0)[0] != t0 + 3) {
                        wrong = "the chest went " + (got.get(0)[0] - t0) + " ticks after the first talk, want 3 (four ticks in all)";
                    }
                }
                if (wrong == null && crouch) {
                    int lastClick = got.get(got.size() - 1)[0];
                    if (standingClicks > 0 && act != SameTick.Act.KEY_OPEN_CLICK) { // his own menu lets the sneak go
                        wrong = standingClicks + " click(s) went standing";
                    } else if (!trip && act != SameTick.Act.KEY_OPEN_CLICK && (stoodTick < 0 ? down : stoodTick < lastClick)) {
                        wrong = stoodTick < 0 ? "still crouched after the chest" : "stood up before the chest";
                    } else if (trip && (warpOutTick < 0 || stoodTick >= 0 && stoodTick <= warpOutTick)) {
                        wrong = "warp out at " + (warpOutTick - t0) + ", stood up at " + (stoodTick - t0);
                    } else {
                        c.note("crouched: landed, clicked and " + (trip ? "warped out " + (warpOutTick - lastClick)
                                + " tick(s) after the chest" : "stood " + (stoodTick - lastClick) + " tick(s) after the chest"));
                    }
                }
                if (wrong != null) {
                    bad.add("leg " + n + " (" + l.name + "): " + wrong);
                }
                if (late) {
                    c.note("first talk " + (said.isEmpty() ? "never" : said.get(0)[0] - seenTick + " tick(s)")
                            + " after the client had the stands");
                }
                c.ctx().waitTicks(5);
            }
            if (late && act == null) {
                c.server().command("kill @e[tag=weirdo4]");
                c.hx().call("dungeon.tp", "x", px + 0.5, "y", (double) y, "z", pz + 0.5, "yaw", 180f, "pitch", 10f);
                c.ctx().waitTicks(10);
                c.onClient(mc -> {
                    Mod.staticCall("autopuzzles.AutoWeirdos", "reset", mc);
                    Mod.staticCall(FEATURE, "clearForNewRound");
                    enable(true);
                    return null;
                });
                c.ctx().waitTicks(5);
                boolean held = c.onClient(mc -> (Boolean) Mod.call(Mod.field("autopuzzles.AutoWeirdos", "CAMERA"), "isEngaged"));
                c.ctx().waitTicks(40);
                boolean still = c.onClient(mc -> (Boolean) Mod.call(Mod.field("autopuzzles.AutoWeirdos", "CAMERA"), "isEngaged"));
                c.onClient(mc -> {
                    enable(false);
                    return null;
                });
                c.check(held && !still, "no stand ever sent: camera held " + held + " at 5 ticks, " + still + " at 45");
            }
            if (!crouch) {
                PacketTrace.tap = prevTap;
                tapped = false;
            }
            c.check(bad.isEmpty(), String.join("; ", bad));
            if (st != null) {
                SameTick.judge(c, st, "weirdos " + a, act == SameTick.Act.SWAP || act == SameTick.Act.OPEN_CLICK ? SameTick.Expect.SHARE
                        : SameTick.Expect.ACTED); // his own click or dig goes first: the auto waits that tick
                st = null;
            }
        } finally {
            if (tapped && !crouch) {
                PacketTrace.tap = prevTap;
            }
            SameTick open = st != null ? st : landedAct;
            c.onClient(mc -> {
                leg = null;
                if (open != null) {
                    open.close();
                }
                Mod.staticCall("autopuzzles.AutoWeirdos", "reset", mc);
                return null;
            });
            if (tapped && crouch) {
                PacketTrace.tap = prevTap; // after the SameTick's own tap has come off
            }
            if (crouch) {
                armed = false;
                tripGoal = null;
                c.hx().call("dungeon.abilities", "enabled", false);
            }
            if (secret != null) {
                startAct = null;
                c.onClient(mc -> {
                    Mod.setField("autoclear.ClearHooks", "secretRunning", secret);
                    return null;
                });
            }
            c.server().command("kill @e[tag=weirdo4]");
            c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
            c.server().command(String.format("fill %d %d %d %d %d %d air", px - 6, y - 1, pz - 6, px + 8, y + 5, pz + 8));
            c.server().command("clear @p");
        }
    }
}
