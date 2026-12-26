package dev.testkit.gametest.hx;

import dev.testkit.compat.McPackets;
import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.PacketTrace;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import static dev.testkit.gametest.hx.HxKit.*;

/**
 * SAME-TICK GRIM CASES for a puzzle's last click on the way out (mod puzzlespeed-chest-1223, cheat jar): the mod's own
 * {@code RewardChest}, with Auto Secret reading as running, takes the slot for the last click in hand and clicks the chest in one tick, and
 * the trip is handed to {@code ClearExecutor.clearPath} in that tick, as Dungeon Autopilot does from the end sent with the click. The same
 * packets as Tic Tac Toe's last square and the Three Weirdos chest. The chest has a block on it, so it opens no window, as on Hypixel. Six
 * legs, each from a server teleport back to the start, the click made in turn with the Dungeon Breaker, an empty hand (no breaker in the
 * hotbar) and the AOTV (no empty slot either). On the wire: the click goes with that item, the first warp's use {@link #GAP} ticks later
 * ({@link #SAME_ITEM_GAP} after the AOTV) and never sooner, and GrimAC (default and experimental checkouts) says nothing.
 * <ul>
 *   <li>1223-hx-chestexit-same-idle, -use, -dig, -swap, -click, -tp: his right click, left click, scroll (off the AOTV in every tick of
 *       the gap), inventory click in the chest click's own server tick, or a server teleport one tick later in each leg, from before the
 *       click to after the warp. His own clicks go while a stick is in hand: with the AOTV they would be warps of his.</li>
 *   <li>1223-hx-chestexit-same-twice: two chests, one after the other (Ice Fill's two): both clicked, then one warp.</li>
 *   <li>1223-hx-blazeexit-same-idle, -use, -dig, -swap, -click, -tp (mod puzzlespeed-blaze-1223): the same with Auto Blaze's own secret
 *       trip ahead of the click ({@code AutoBlaze.tickSecret}): a warp to the chest, over on its confirmed landing, the body on the spot
 *       before the chest stands there (it comes from two ticks before the landing to three after), its click, and the warp out.</li>
 * </ul>
 */
final class HxChestExit1223Cases {

    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final String BLAZE = "autopuzzles.AutoBlaze";
    private static final String ACTIVITIES = "com.killer560.hub.modules.Activities";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String BREAKER = "minecraft:diamond_pickaxe[custom_data={id:\"DUNGEONBREAKER\"},unbreakable={}]";
    private static final int AOTV_SLOT = 2;
    private static final int STICK_SLOT = 4;
    private static final int BREAKER_SLOT = 6;
    private static final int LEGS = 6;
    /** util/ClickGap: tick ends between a block click made with another item and a warp, and with the warp's own. */
    private static final int GAP = 2;
    private static final int SAME_ITEM_GAP = 3;
    private static final Identifier PHASE = Identifier.fromNamespaceAndPath("testkit", "chestexit_click");

    private static boolean hooked;
    private static volatile int tickNo;
    /** Chest steps still to click (a position: Auto Blaze's), ticked where the puzzle autos run; the path goes to the executor in the last click's tick. */
    private static final List<Object> steps = new ArrayList<>();
    private static List<Object> path;
    /** Auto Blaze's warp to the chest, not begun yet. */
    private static List<Object> trip;
    /** Auto Blaze: the first tick its click could go in, the one after the landing or the chest's own; -1 before. */
    private static volatile int readyTick;
    private static volatile SameTick atReady;
    private static final List<BlockPos> chests = new ArrayList<>();
    private static volatile int clicks;
    private static volatile int clickTick;
    private static volatile int useTick;
    private static volatile int uses;
    private static volatile String clickedWith = "";

    private HxChestExit1223Cases() {
    }

    static void register(Session s) {
        for (String a : new String[]{"idle", "use", "dig", "swap", "click", "tp", "twice"}) {
            s.test("1223-hx-chestexit-same-" + a, c -> same(c, a, false));
        }
        for (String a : new String[]{"idle", "use", "dig", "swap", "click", "tp"}) {
            s.test("1223-hx-blazeexit-same-" + a, c -> same(c, a, true));
        }
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        // After the mod's tick counter, before its default-phase handlers (ClearExecutor's START): where Auto Puzzles runs.
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(
                Identifier.fromNamespaceAndPath("killer560smod", "client_tick_count"), PHASE);
        ClientTickEvents.START_CLIENT_TICK.addPhaseOrdering(PHASE, Event.DEFAULT_PHASE);
        ClientTickEvents.START_CLIENT_TICK.register(PHASE, mc -> {
            tickNo++;
            if (steps.isEmpty() || mc.player == null) {
                return;
            }
            if (trip != null) {
                // As AutoPuzzleUtil.pathIfMapOn asks for it: over on its landing, the AOTV kept in hand, the gate's settle waived.
                Mod.staticCall(CE, "setExternalOwner", true);
                Mod.staticCall(CE, "armHandBack", false);
                Mod.setField(CE, "goalFastArrival", true);
                Mod.staticCall(CE, "startQueue", trip, null);
                Mod.setField("autopuzzles.AutoPuzzleUtil", "mapTripOurs", true);
                trip = null;
                return;
            }
            for (Object step : List.copyOf(steps.subList(0, 1))) {   // one chest after the other, as Ice Fill's
                int before = clicks;
                if (step instanceof BlockPos chest) {
                    boolean there = "AURA".equals(String.valueOf(Mod.field(BLAZE, "secretStage")));
                    if (readyTick < 0 && there && mc.level.getBlockState(chest).getBlock() instanceof net.minecraft.world.level.block.ChestBlock) {
                        readyTick = tickNo;
                    }
                    Mod.staticCall(BLAZE, "tickSecret", mc, mc.player, List.of());
                    if (atReady != null && clicks == before && "AURA".equals(String.valueOf(Mod.field(BLAZE, "secretStage")))) {
                        atReady.allow(1); // landed: the click goes out at the next start
                    }
                } else {
                    invoke(step, "tick", new Class<?>[]{Minecraft.class}, mc);
                    if (atReady != null && clicks == before) {
                        atReady.allow(1); // the body turned onto the chest: the click goes out at the next start
                    }
                }
                if (clicks > before) {
                    steps.remove(step); // clicked: outside a dungeon room there is no end to take back
                }
            }
            if (steps.isEmpty()) {
                // Dungeon Autopilot owns the executor while it travels (the Interactive Map itself is off here).
                ModUnderTest.staticCall("com.killer560.hub." + CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{true});
                ModUnderTest.staticCall("com.killer560.hub." + CE, "clearPath", new Class<?>[]{List.class, Runnable.class},
                        new Object[]{path, null});
            }
        });
    }

    private static Object invoke(Object o, String name, Class<?>[] types, Object... args) {
        try {
            Method m = o.getClass().getDeclaredMethod(name, types);
            m.setAccessible(true);
            return m.invoke(o, args);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e.getCause() == null ? e : e.getCause());
        }
    }

    /** A reward chest step on {@code chest}, started (a chest that is never locked, as Ice Path's and Ice Fill's). */
    private static Object step(BlockPos chest) {
        try {
            Class<?> k = Class.forName("com.killer560.hub.autopuzzles.RewardChest");
            Constructor<?> make = k.getDeclaredConstructor(String.class, int[].class, int[].class, int.class, Supplier.class);
            make.setAccessible(true);
            Object step = make.newInstance("Test", new int[3], new int[6], 1, null);
            for (Object[] f : new Object[][]{{"fixedTarget", true}, {"target", chest}}) {
                Field field = k.getDeclaredField((String) f[0]);
                field.setAccessible(true);
                field.set(step, f[1]);
            }
            invoke(step, "start", new Class<?>[0]);
            return step;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Field activities() throws ReflectiveOperationException {
        Field all = Class.forName(ACTIVITIES).getDeclaredField("all");
        all.setAccessible(true);
        return all;
    }

    private static boolean feature(Packet<?> p) {
        return p instanceof ServerboundUseItemPacket
                || p instanceof ServerboundUseItemOnPacket u && chests.contains(McPackets.useItemOnHitResult(u).getBlockPos());
    }

    /** Auto Blaze as it is once its last blaze is shot: on its way to the block by the chest, by a warp of the map's. */
    private static void blaze(Minecraft mc, BlockPos chest, BlockPos stand) {
        Mod.staticCall(BLAZE, "levelChanged", mc);
        for (Object stage : ((Object) Mod.field(BLAZE, "secretStage")).getClass().getEnumConstants()) {
            if ("WALK".equals(String.valueOf(stage))) {
                Mod.setField(BLAZE, "secretStage", stage);
            }
        }
        Mod.setField(BLAZE, "secretReal", chest);
        Mod.setField(BLAZE, "secretIsChest", true);
        Mod.setField(BLAZE, "standSpots", List.of(stand));
        Mod.setField(BLAZE, "walkIssued", true);
        Mod.setField(BLAZE, "roomDone", true);
        Mod.setField(BLAZE, "secretLegStartMs", System.currentTimeMillis());
        steps.add(chest);
    }

    /** A server tick this long can outlast the mod's wait for a warp's landing (8 ticks here). */
    private static final long STALL_MS = 300;
    /** Legs a case plays again for a stalled server, at most. */
    private static final int MAX_STALLS = 2;

    private static void same(Session c, String a, boolean blaze) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Puzzles and Dungeon Autopilot are cheat-only");
            return;
        }
        SameTick.Act act = switch (a) {
            case "use" -> SameTick.Act.USE_CLICK;
            case "dig" -> SameTick.Act.DIG;
            case "swap" -> SameTick.Act.SWAP;
            case "click" -> SameTick.Act.OPEN_CLICK;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        hook();
        SameTick st = null;
        Consumer<Packet<?>> prevTap = null;
        boolean tapped = false;
        Object before = null;
        dungeon(c);
        BlockPos door = (BlockPos) Mod.staticCall("livemap.DungeonLayout", "doorBlock", 1);
        int x = door.getX();
        int z = door.getZ();
        Vec3 start = new Vec3(x + 0.5, 69.0, z - 4.5);
        BlockPos goal = new BlockPos(x, 68, z + 5);
        BlockPos stand = new BlockPos(x, 68, z - 5);
        Vec3 first = blaze ? new Vec3(x + 6.5, 69.0, z - 4.5) : start;
        List<BlockPos> put = "twice".equals(a) ? List.of(new BlockPos(x - 2, 69, z - 5), new BlockPos(x + 2, 69, z - 5))
                : List.of(new BlockPos(x - 2, 69, z - 5));
        try {
            before = activities().get(null);
            c.server().command("forceload add " + (x - 14) + " " + (z - 14) + " " + (x + 14) + " " + (z + 14));
            c.server().command(String.format("fill %d 67 %d %d 68 %d stone", x - 12, z - 12, x + 12, z + 12));
            c.server().command(String.format("fill %d 69 %d %d 75 %d air", x - 12, z - 12, x + 12, z + 12));
            for (BlockPos p : put) {
                c.server().command(String.format("setblock %d %d %d minecraft:chest", p.getX(), p.getY(), p.getZ()));
                c.server().command(String.format("setblock %d %d %d minecraft:stone", p.getX(), p.getY() + 1, p.getZ()));
            }
            c.server().command("gamemode survival @p");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, s == AOTV_SLOT ? AOTV : s == 8 ? "minecraft:air" : "minecraft:stick"); // his inventory click takes slot 9
            }
            c.hx().call("dungeon.abilities", "enabled", true);
            c.ctx().waitTicks(5);
            c.hx().call("dungeon.tp", "x", start.x, "y", start.y, "z", start.z, "yaw", 0f, "pitch", 20f);
            c.waitUntil("the chests on the client", mc -> put.stream().allMatch(p -> mc.level.getBlockState(p)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock), 200);
            c.onClient(mc -> {
                Mod.staticCall("util.RightClick", "reset"); // an earlier case's unpaired block click
                chests.clear();
                chests.addAll(put);
                Mod.staticCall("modules.Activities", "register", "autosecret", (BooleanSupplier) () -> true, (Consumer<String>) why -> {
                });
                return null;
            });
            int warps0 = HxBeamsExit1129Cases.warps(c);
            List<String> bad = new ArrayList<>();
            int good = 0;
            int stalls = 0;
            for (int leg = 0; leg < LEGS; leg++) {
                // An empty slot goes before the breaker, so a breaker leg has none. His inventory click needs slot 9 empty.
                String hand = leg % 3 == 1 || act == SameTick.Act.OPEN_CLICK ? "empty" : leg % 3 == 2 ? "shovel" : "pickaxe";
                int gapWant = "shovel".equals(hand) ? SAME_ITEM_GAP : GAP;
                c.hx().give(BREAKER_SLOT, "pickaxe".equals(hand) ? BREAKER : "minecraft:stick");
                c.hx().give(8, "empty".equals(hand) ? "minecraft:air" : "minecraft:stick");
                BlockPos chest = put.get(0);
                boolean hidden = blaze && act != SameTick.Act.OPEN_CLICK; // that act shares its tick with the click after the landing
                if (hidden) {
                    c.server().command(String.format("setblock %d %d %d air", chest.getX(), chest.getY(), chest.getZ()));
                    c.waitUntil("the chest gone", mc -> mc.level.getBlockState(chest).isAir(), 200);
                }
                c.hx().call("dungeon.tp", "x", first.x, "y", first.y, "z", first.z, "yaw", 0f, "pitch", 40f + leg);
                c.waitUntil("standing at the start", mc -> mc.player.onGround() && mc.player.position().distanceTo(first) < 0.05
                        && mc.player.getDeltaMovement().horizontalDistanceSqr() < 1e-6, 200);
                int from = act == null && leg % 2 == 1 ? AOTV_SLOT : STICK_SLOT;
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(from);
                    return null;
                });
                c.ctx().waitTicks(3);
                c.waitUntil("the action gate's teleport settle over", mc -> (Long) Mod.staticCall("util.ActionGate", "currentTick")
                        >= (Long) Mod.field("util.ActionGate", "teleportSettleUntilTick"), 100);
                if (!tapped) {
                    // His click goes first and turns the look back, and the chest click needs a turn and then a tick: every third tick.
                    st = act == null ? null : c.onClient(mc -> SameTick.start(act,
                            act == SameTick.Act.USE_CLICK || act == SameTick.Act.DIG ? 3 : 1, HxChestExit1223Cases::feature,
                            STICK_SLOT, STICK_SLOT + 1));
                    if (act == SameTick.Act.USE_CLICK) {
                        st.heldOnly();
                    }
                    prevTap = PacketTrace.tap;
                    Consumer<Packet<?>> chain = prevTap;
                    PacketTrace.tap = p -> {
                        if (chain != null) {
                            chain.accept(p);
                        }
                        var pl = Minecraft.getInstance().player;
                        if (pl != null && p instanceof ServerboundUseItemOnPacket u && !steps.isEmpty()
                                && chests.contains(McPackets.useItemOnHitResult(u).getBlockPos())) {
                            clicks++;
                            clickTick = tickNo;
                            clickedWith = pl.getMainHandItem().isEmpty() ? "empty" : pl.getMainHandItem().getItem().toString();
                        } else if (pl != null && p instanceof ServerboundUseItemPacket && clickTick >= 0 && steps.isEmpty()
                                && pl.getInventory().getSelectedSlot() == AOTV_SLOT) {
                            uses++;
                            useTick = useTick < 0 ? tickNo : useTick;
                        }
                    };
                    tapped = true;
                }
                List<Object> nodes = c.onClient(mc -> HxBeamsExit1129Cases.path(mc, start, goal));
                List<Object> toChest = blaze ? c.onClient(mc -> HxBeamsExit1129Cases.path(mc, first, stand)) : null;
                c.hx().call("server.stall"); // measured from here on
                SameTick his = st;
                c.onClient(mc -> {
                    if (act == SameTick.Act.OPEN_CLICK) {
                        his.allow(0); // until the tick before the chest click: that click then goes out in the same server tick
                    }
                    atReady = act == SameTick.Act.OPEN_CLICK ? his : null;
                    readyTick = -1;
                    clicks = 0;
                    clickTick = -1;
                    useTick = -1;
                    uses = 0;
                    clickedWith = "";
                    path = nodes;
                    trip = toChest;
                    if (blaze) {
                        blaze(mc, chest, stand);
                        return null;
                    }
                    for (BlockPos p : put) {
                        steps.add(step(p));
                    }
                    return null;
                });
                boolean landed = false;
                for (int t = 0; t < 80 && !landed; t++) {
                    if (act == SameTick.Act.TP && t == (blaze ? 2 + leg : leg)) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (hidden && t == 1 + leg) {
                        c.server().command(String.format("setblock %d %d %d minecraft:chest", chest.getX(), chest.getY(), chest.getZ()));
                    }
                    c.ctx().waitTick();
                    landed = useTick >= 0 && c.onClient(mc -> mc.player.position().distanceTo(Vec3.atBottomCenterOf(goal.above())) < 1.5);
                }
                c.onClient(mc -> {
                    steps.clear();
                    trip = null;
                    Mod.staticCall(CE, "cancel");
                    return null;
                });
                int wait = clickTick < 0 || readyTick < 0 ? -1 : clickTick - readyTick;
                int gap = clickTick < 0 || useTick < 0 ? -1 : useTick - clickTick;
                // His left click or a server teleport may take the tick the warp wanted: his goes first.
                int most = act == SameTick.Act.DIG || act == SameTick.Act.TP || act == SameTick.Act.USE_CLICK ? gapWant + 2 : gapWant;
                c.note(String.format(Locale.ROOT, "leg %d (from slot %d): %d click(s), the last at t%d%s with %s, warp t%d (+%d), %d warp use(s), landed %s",
                        leg + 1, from, clicks, clickTick, blaze ? " (+" + wait + " from landed and chest there)" : "", clickedWith, useTick, gap,
                        uses, landed));
                String wrong = clicks != put.size() ? clicks + " chest click(s), want " + put.size()
                        : !clickedWith.contains(hand) ? "the chest was clicked with " + clickedWith + ", want " + hand
                        : gap < gapWant || gap > most ? "the warp went " + gap + " tick(s) after the last click (want " + gapWant + "-" + most + ")"
                        : blaze && (wait < 0 || wait > (act == null ? 1 : 3)) ? "the chest was clicked " + wait + " tick(s) after he and it were there"
                        : uses != 1 ? uses + " warp uses for one path" : !landed ? "the warp never landed" : null;
                long stall = c.hx().call("server.stall").getAsLong();
                if (wrong != null && stall >= STALL_MS && stalls < MAX_STALLS) {
                    // This server's pings are Grim's, so the mod cannot see it stall: a warp unanswered that long is sent again.
                    stalls++;
                    c.note("leg " + (leg + 1) + " played again: the server stalled " + stall + " ms in it (" + wrong + ")");
                    leg--;
                } else if (wrong == null) {
                    good++;
                } else {
                    bad.add("leg " + (leg + 1) + ": " + wrong);
                }
                c.ctx().waitTicks(4);
            }
            int warps = HxBeamsExit1129Cases.warps(c) - warps0;
            c.note((blaze ? "Blaze exit " : "chest exit ") + a + ": " + good + " of " + LEGS + " legs good, " + warps + " warp(s) landed on the server");
            PacketTrace.tap = prevTap;
            tapped = false;
            c.check(bad.isEmpty(), String.join("; ", bad));
            c.check(warps >= (blaze ? 2 * LEGS : LEGS) - 1, "only " + warps + " warp(s) landed");
            if (st != null) {
                SameTick.judge(c, st, blaze ? "Blaze exit" : "chest exit", act == SameTick.Act.OPEN_CLICK ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
                st = null;
            }
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        } finally {
            if (tapped) {
                PacketTrace.tap = prevTap;
            }
            SameTick open = st;
            Object registered = before;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                steps.clear();
                trip = null;
                atReady = null;
                if (blaze) {
                    Mod.staticCall(BLAZE, "levelChanged", mc);
                }
                Mod.staticCall(CE, "cancel");
                ModUnderTest.staticCall("com.killer560.hub." + CE, "setExternalOwner", new Class<?>[]{boolean.class}, new Object[]{false});
                try {
                    if (registered != null) {
                        activities().set(null, registered);
                    }
                } catch (ReflectiveOperationException e) {
                    throw new AssertionError(e);
                }
                return null;
            });
            for (BlockPos p : put) {
                c.server().command(String.format("fill %d %d %d %d %d %d air", p.getX(), p.getY(), p.getZ(), p.getX(), p.getY() + 1, p.getZ()));
            }
            c.server().command("gamemode creative @p");
            c.hx().call("dungeon.abilities", "enabled", false);
            c.server().command("forceload remove all");
            for (int s = 0; s < 9; s++) {
                c.hx().give(s, "minecraft:air");
            }
            hub(c);
        }
    }
}
