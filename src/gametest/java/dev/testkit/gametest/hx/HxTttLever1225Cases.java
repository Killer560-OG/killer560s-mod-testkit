package dev.testkit.gametest.hx;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.Latency;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mod branch tttlever-1225: Tic Tac Toe's lever that opens the room's secret chest, on the Grim server (default and experimental).
 * The mod's room reading is told "Tic Tac Toe" over a small build of that corner of the room; the server is a plain one, so the
 * lever really turns and the chest is held shut by a block on top.
 * <ul>
 * <li>{@code 1225-tttlever-aura / -trigger}: no click on the chest while the lever is up, one on the lever, then one on the chest.
 * <li>{@code 1225-opening-aura / -trigger}: a chest that answered "locked" is clicked again, from where he stands, once Hypixel's
 *     "something opening" line came.
 * <li>{@code 1225-same-tttlever-<act>}: Secret Aura's lever click with his own action in the same tick, sharing it (his right click,
 *     his swap, a click in his inventory opened and closed between two ticks) or giving way (his left click, a teleport);
 *     {@code -twice}: its tick run twice a tick; {@code -both}: Secret Triggerbot looking at the same lever over a real round trip,
 *     so the answer to the first click (the triggerbot's, the aura's or his own, in turn) is still on its way when the next one
 *     could go. One click a round, or the lever goes back up.
 * </ul>
 */
final class HxTttLever1225Cases {

    private static final String CU = "cheatutils.CheatUtilsConfig";
    private static final String BOT = "secrettrigger.SecretTriggerbotConfig";
    private static final String MODEL = "dungeon.DungeonModel";
    private static final String LOCKED_LINE = "§cThat chest is locked!";
    private static final String OPENING_LINE = "You hear the sound of something opening...";
    /** Rotation 0, so room-relative x and z are added to the first two. */
    private static final int[] CLAY = {-430, -440, 0};
    private static final SameTick.Act[] ACTS = {SameTick.Act.USE_CLICK, SameTick.Act.SWAP, SameTick.Act.ATTACK, SameTick.Act.TP,
            SameTick.Act.OPEN_CLICK};

    private static volatile int generation = 1_000;
    private static volatile boolean twice;
    private static boolean hooked;
    /** {@code -both}: more ping than the slower feature needs to come second. */
    private static final int PING_MS = 250;

    /** The height the mod reads room-relative y 69 at. */
    private static int y69;

    private HxTttLever1225Cases() {
    }

    static void register(Session s) {
        s.test("1225-tttlever-aura", HxTttLever1225Cases::aura);
        s.test("1225-tttlever-trigger", HxTttLever1225Cases::trigger);
        s.test("1225-opening-aura", c -> opening(c, true));
        s.test("1225-opening-trigger", c -> opening(c, false));
        for (SameTick.Act a : ACTS) {
            s.test("1225-same-tttlever-" + a.name().toLowerCase(Locale.ROOT).replace("_", ""), c -> same(c, a, false, false));
        }
        s.test("1225-same-tttlever-twice", c -> same(c, null, true, false));
        s.test("1225-same-tttlever-both", c -> same(c, null, false, true));
    }

    // ---- the room -------------------------------------------------------------------------------------------------

    /** The mod reads "he is in Tic Tac Toe" until the settings close. */
    private static HxKit.Settings room(Session c) {
        Object old = c.onClient(mc -> Mod.field(MODEL, "rooms"));
        Object stub = c.onClient(mc -> stub(old));
        return new HxKit.Settings(c).custom(() -> Mod.staticCall(MODEL, "install", stub), () -> Mod.staticCall(MODEL, "install", old));
    }

    private static Object stub(Object old) {
        try {
            Class<?> rooms = Mod.cls("dungeon.DungeonModel$Rooms");
            Object entry = Mod.cls("roomdatabase.RoomEntry").getDeclaredConstructor().newInstance();
            Mod.setField(entry, "name", "Tic Tac Toe");
            return java.lang.reflect.Proxy.newProxyInstance(rooms.getClassLoader(), new Class<?>[]{rooms}, (p, m, a) -> switch (m.getName()) {
                case "isInBoss", "isRoomCleared", "hasRoomStates" -> false;
                case "currentRoomIndex" -> 0;
                case "currentRoomEntry", "roomEntryAt" -> entry;
                case "currentRoomClayAndRotation" -> CLAY.clone();
                case "identifiedRoomsWithRotation" -> List.of(new int[]{0, CLAY[0], CLAY[1], CLAY[2]});
                case "resetGeneration" -> generation;
                case "roomNameAt" -> "Tic Tac Toe";
                default -> m.invoke(old, a);
            });
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static BlockPos at(int x, int y, int z) { return new BlockPos(CLAY[0] + x, y69 + y - 69, CLAY[1] + z); }

    private static String xyz(BlockPos p) { return p.getX() + " " + p.getY() + " " + p.getZ(); }

    private static BlockPos lever() { return at(7, 69, 13); }

    private static BlockPos chest() { return at(15, 70, 29); }

    private static void fill(Session c, BlockPos from, BlockPos to, String block) {
        c.server().command("fill " + xyz(from) + " " + xyz(to) + " " + block);
    }

    private static void setLever(Session c, boolean down) {
        c.server().command("setblock " + xyz(lever()) + " lever[face=wall,facing=east,powered=" + down + "]");
        c.waitUntil("the client to have the lever " + (down ? "down" : "up"), mc -> {
            var s = mc.level.getBlockState(lever());
            return s.is(Blocks.LEVER) && s.getValue(LeverBlock.POWERED) == down;
        }, 100);
    }

    /** Floor, lever and chest in clear air. The chunks are loaded from the platform over it first. */
    private static void build(Session c) {
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        c.ctx().waitTicks(20);
        y69 = c.onClient(mc -> ((BlockPos) Mod.staticCall("puzzlesolvers.PuzzleCoords", "real", 7, 69, 13, CLAY)).getY());
        fill(c, at(4, 69, 9), at(18, 75, 32), "air");
        fill(c, at(4, 68, 9), at(18, 68, 32), "stone");
        c.server().command("setblock " + xyz(at(6, 69, 13)) + " stone");
        c.server().command("setblock " + xyz(at(15, 69, 29)) + " stone");
        c.server().command("setblock " + xyz(chest()) + " chest");
        c.server().command("setblock " + xyz(chest().above()) + " stone");
        setLever(c, false);
        c.waitUntil("the client to have the chest", mc -> mc.level.getBlockState(chest()).is(Blocks.CHEST), 100);
    }

    private static void clear(Session c) {
        HxTriggerDelayCases.closeScreen(c);
        c.hx().call("dungeon.tp", "x", -419.5, "y", 151.0, "z", -419.5, "yaw", 0f, "pitch", 0f);
        fill(c, at(4, 68, 9), at(18, 75, 32), "air");
        c.server().command("clear @a stick");
    }

    private static void stand(Session c, double x, double z) {
        c.hx().call("dungeon.tp", "x", CLAY[0] + x, "y", (double) y69, "z", CLAY[1] + z, "yaw", 0f, "pitch", -90f);
        c.waitUntil("him to stand there", mc -> mc.player.onGround() && Math.abs(mc.player.getX() - CLAY[0] - x) < 0.5
                && Math.abs(mc.player.getZ() - CLAY[1] - z) < 0.5, 100);
    }

    private static int clicks(Session c, long since, BlockPos p) {
        return (int) c.hx().events(since, "use_block").stream().filter(e -> {
            var pos = e.getAsJsonArray("pos");
            return pos.get(0).getAsInt() == p.getX() && pos.get(1).getAsInt() == p.getY() && pos.get(2).getAsInt() == p.getZ();
        }).count();
    }

    private static void awaitClicks(Session c, long since, BlockPos p, int want, String what) {
        for (int i = 0; i < 100 && clicks(c, since, p) < want; i++) {
            c.ctx().waitTicks(1);
        }
        c.check(clicks(c, since, p) >= want, what + ": " + clicks(c, since, p) + " click(s), wanted " + want);
    }

    private static HxKit.Settings auraOn(Session c) {
        return new HxKit.Settings(c).with(CU, "SecretAuraEnabled", true).with(CU, "AuraCooldownMs", 0).with(CU, "AuraRange", 4.5)
                .with(CU, "AuraChests", true).with(CU, "AuraLevers", true);
    }

    private static HxKit.Settings botOn(Session c) {
        return new HxKit.Settings(c).with(BOT, "Enabled", true).with(BOT, "SwapEnabled", false).with(BOT, "DelayMs", 0);
    }

    // ---- the lever first, then the chest --------------------------------------------------------------------------

    private static void aura(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        build(c);
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings r = room(c)) {
            stand(c, 15.5, 26.5);
            long since = c.hx().head();
            try (HxKit.Settings on = auraOn(c)) {
                c.ctx().waitTicks(60);
                int shut = clicks(c, since, chest());
                stand(c, 9.5, 13.5);
                awaitClicks(c, since, lever(), 1, "the aura on the lever");
                c.ctx().waitTicks(60);
                int flicks = clicks(c, since, lever());
                c.server().command("setblock " + xyz(chest().above()) + " air");
                c.hx().chat(OPENING_LINE);
                stand(c, 15.5, 26.5);
                awaitClicks(c, since, chest(), shut + 1, "the aura on the chest once the lever is down");
                c.note("aura: " + shut + " click(s) on the shut chest, " + flicks + " on the lever, then the chest");
                c.check(shut == 0, "the aura clicked the chest " + shut + " time(s) with its lever still up");
                c.check(flicks == 1, "the aura clicked the lever " + flicks + " times, wanted 1");
            }
        } finally {
            clear(c);
        }
    }

    private static void trigger(Session c) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Triggerbot is cheat-only");
            return;
        }
        build(c);
        Vec3 onLever = new Vec3(lever().getX() + 0.2, lever().getY() + 0.5, lever().getZ() + 0.5);
        Vec3 onChest = new Vec3(chest().getX() + 0.5, chest().getY() + 0.4, chest().getZ() + 0.5);
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings r = room(c)) {
            stand(c, 15.5, 26.5);
            long since = c.hx().head();
            try (HxKit.Settings on = botOn(c)) {
                TriggerTiming.look(c, onChest);
                c.ctx().waitTicks(40);
                int shut = clicks(c, since, chest());
                TriggerTiming.lookAway(c);
                stand(c, 9.5, 13.5);
                TriggerTiming.look(c, onLever);
                awaitClicks(c, since, lever(), 1, "the triggerbot on the lever");
                c.ctx().waitTicks(40);
                int flicks = clicks(c, since, lever());
                TriggerTiming.lookAway(c);
                c.server().command("setblock " + xyz(chest().above()) + " air");
                stand(c, 15.5, 26.5);
                TriggerTiming.look(c, onChest);
                awaitClicks(c, since, chest(), shut + 1, "the triggerbot on the chest once the lever is down");
                c.note("triggerbot: " + shut + " click(s) on the shut chest, " + flicks + " on the lever, then the chest");
                c.check(shut == 0, "the triggerbot clicked the chest " + shut + " time(s) with its lever still up");
                c.check(flicks == 1, "the triggerbot clicked the lever " + flicks + " times, wanted 1");
            }
        } finally {
            clear(c);
        }
    }

    /** Any room: the chest says "locked" to every click it gets, then something opens and it is clicked again without him moving or looking away. */
    private static void opening(Session c, boolean aura) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura and Secret Triggerbot are cheat-only");
            return;
        }
        build(c);
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c)) {
            stand(c, 15.5, 26.5);
            long since = c.hx().head();
            try (HxKit.Settings on = aura ? auraOn(c) : botOn(c)) {
                if (!aura) TriggerTiming.look(c, new Vec3(chest().getX() + 0.5, chest().getY() + 0.4, chest().getZ() + 0.5));
                int tries = aura ? 2 : 1;
                for (int n = 1; n <= tries; n++) {
                    awaitClicks(c, since, chest(), n, "on the locked chest");
                    c.hx().chat(LOCKED_LINE);
                }
                c.ctx().waitTicks(60);
                int locked = clicks(c, since, chest());
                c.check(locked == tries, "by the locked chest it should stop at " + tries + " click(s), sent " + locked);
                c.server().command("setblock " + xyz(chest().above()) + " air");
                c.hx().chat(OPENING_LINE);
                awaitClicks(c, since, chest(), locked + 1, "after the opening line");
                c.note((aura ? "aura: " : "triggerbot: ") + locked + " click(s) on the locked chest, clicked again after the opening line");
            }
        } finally {
            clear(c);
        }
    }

    // ---- the same tick --------------------------------------------------------------------------------------------

    private static void hook() {
        if (hooked) return;
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (twice && mc.player != null) Mod.staticCall("cheatutils.SecretAuraFeature", "tick", mc);
        });
    }

    /** Why the mod's gate held the aura since the last ask; null for not at all. */
    private static String heldBy(Session c) {
        return c.onClient(mc -> {
            String[] why = (String[]) Mod.field("util.ActionGate", "LAST_LOG_REASON");
            int aura = ((Enum<?>) Mod.enumValue("util.ActionGate$Actor", "SECRET_AURA")).ordinal();
            String was = why[aura];
            why[aura] = null;
            return was;
        });
    }

    /** What the gate says when the aura wants the very tick of his action and gives way; null for an action it shares the tick with. */
    private static String givesWay(SameTick.Act act) {
        return act == null ? null : switch (act) {
            case ATTACK -> "his own attack click goes this tick";
            case TP -> "a server position packet this tick";
            default -> null;
        };
    }

    /** When Secret Triggerbot last clicked anything. */
    private static long botClick(Session c) {
        return c.onClient(mc -> (Long) Mod.field("secrettrigger.SecretTriggerbotFeature", "lastClickMs"));
    }

    private static void same(Session c, SameTick.Act act, boolean twiceATick, boolean bot) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Secret Aura is cheat-only");
            return;
        }
        final int rounds = bot ? 9 : 8;
        String what = "lever aura + " + (act != null ? act.name() : bot ? "triggerbot" : "a second run");
        hook();
        build(c);
        SameTick st = null;
        try (HxKit.Settings d = HxTriggerDelayCases.dungeon(c); HxKit.Settings r = room(c)) {
            for (int slot : new int[]{0, 4, 5}) {
                c.server().command("item replace entity @a hotbar." + slot + " with stick");
            }
            stand(c, 9.5, 13.5);
            c.onClient(mc -> {
                mc.player.getInventory().setSelectedSlot(4);
                return null;
            });
            if (bot) TriggerTiming.look(c, new Vec3(lever().getX() + 0.2, lever().getY() + 0.5, lever().getZ() + 0.5));
            if (act == SameTick.Act.ATTACK) { // a big target around him, whatever his look
                c.server().command(String.format(Locale.ROOT, "summon minecraft:interaction %.2f %d %.2f {width:6f,height:6f,response:true}",
                        CLAY[0] + 9.5, y69 - 2, CLAY[1] + 13.5));
                c.ctx().waitTicks(10);
            }
            String tp = String.format(Locale.ROOT, "tp @p %.3f %d %.3f ~ ~", CLAY[0] + 9.5, y69, CLAY[1] + 13.5);
            long key = lever().asLong();
            try (HxKit.Settings on = auraOn(c); HxKit.Settings on2 = bot ? botOn(c) : new HxKit.Settings(c)) {
                if (act != null) {
                    // The aura needs two free ticks in a row, one to turn and one to click: not his action on every one it gives way to.
                    int every = act == SameTick.Act.ATTACK ? 3 : 1;
                    st = c.onClient(mc -> SameTick.start(act, every, p -> p instanceof ServerboundUseItemOnPacket u
                            && dev.testkit.compat.McPackets.useItemOnHitResult(u).getBlockPos().asLong() == key, 4, 5));
                }
                twice = twiceATick;
                if (bot) {
                    c.onClient(mc -> {
                        Latency.install(PING_MS);
                        return null;
                    });
                    c.ctx().waitTicks(30); // both have had this lever before the first round starts
                }
                String gate = givesWay(act);
                int[] by = new int[3]; // -both: rounds clicked by the triggerbot, the aura, him
                int met = 0;
                int flicked = 0;
                int doubled = 0;
                for (int i = 0; i < rounds; i++) {
                    setLever(c, false);
                    long since = c.hx().head();
                    heldBy(c);
                    int first = i % 3;
                    long botWas = bot ? botClick(c) : 0;
                    if (bot) {
                        c.onClient(mc -> {
                            Mod.set(BOT, "setDelayMs", first == 1 ? 150 : 0);
                            Mod.set(CU, "setAuraCooldownMs", first == 0 ? 150 : 0);
                            if (first == 2) net.minecraft.client.KeyMapping.click(mc.options.keyUse.getDefaultKey());
                            return null;
                        });
                        c.ctx().waitTicks(1); // his click goes while the lever is still last round's to both
                    }
                    c.onClient(mc -> generation++); // a new run to the mod: the lever is a fresh one
                    for (int t = 0; t < 60 && clicks(c, since, lever()) == 0; t++) {
                        if (act == SameTick.Act.TP && t % 12 == 0) c.server().command(tp);
                        c.ctx().waitTicks(1);
                        met += gate != null && gate.equals(heldBy(c)) ? 1 : 0;
                    }
                    // -both and -tp: past the second a clicked lever is left alone. The next round starts in it otherwise, and the teleport
                    // sent at that round's start goes out before the aura wants the lever.
                    c.ctx().waitTicks(bot || act == SameTick.Act.TP ? 24 : 8);
                    for (int t = 0; bot && t < 40 && !c.onClient(mc -> mc.level.getBlockState(lever()).getValue(LeverBlock.POWERED)); t++) {
                        c.ctx().waitTicks(1); // the answer, or the next round starts with it still to come
                    }
                    int n = clicks(c, since, lever());
                    if (bot) {
                        by[0] += botClick(c) != botWas ? 1 : 0;
                        by[1] += c.onClient(mc -> ((Map<?, ?>) Mod.field("cheatutils.SecretAuraFeature", "attempts")).containsKey(key)) ? 1 : 0;
                        by[2] += first == 2 && n > 0 ? 1 : 0;
                    }
                    flicked += n == 1 ? 1 : 0;
                    doubled += n > 1 ? 1 : 0;
                }
                twice = false;
                String line = what + ": " + flicked + " of " + rounds + " rounds with one click, " + doubled + " with more"
                        + (gate == null ? "" : ", gave way to his action in " + met + " tick(s)")
                        + (bot ? ", clicked by the triggerbot in " + by[0] + ", the aura in " + by[1] + ", him in " + by[2] : "");
                c.note(line);
                if (st != null) {
                    SameTick cur = st;
                    st = null;
                    SameTick.judge(c, cur, what, gate == null ? SameTick.Expect.SHARE : SameTick.Expect.ACTED);
                    c.check(gate == null || met > 0, what + ": the aura never wanted the tick of his action (nothing tested)");
                }
                c.check(flicked >= rounds - 2, line);
                c.check(doubled == 0, line + ": the lever goes back up");
                c.check(!bot || by[0] > 0 && by[1] > 0 && by[2] > 1, line + ": not every one of them came first");
            }
        } finally {
            twice = false;
            if (bot) {
                c.onClient(mc -> {
                    Latency.remove();
                    return null;
                });
            }
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.server().command("kill @e[type=minecraft:interaction]");
            clear(c);
        }
    }
}
