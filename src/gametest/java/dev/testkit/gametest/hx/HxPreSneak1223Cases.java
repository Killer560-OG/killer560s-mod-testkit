package dev.testkit.gametest.hx;

import dev.testkit.gametest.ModUnderTest;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;

import java.util.ArrayList;
import java.util.List;

/**
 * SAME-TICK GRIM CASES for the sneak Auto Secret presses with a puzzle's last click (aclt-presneak-1223, cheat jar only): the
 * mod's own {@code RewardChest} clicks a chest behind a stone (acked, never opened) while Auto Secret waits at the puzzle, and
 * the next trip's sneak goes down in the click's own tick instead of the tick the answer comes. Both features run by their own
 * code; Auto Secret's START handler is run again behind the test's chest step, the order the two have in a real run.
 * <ul>
 *   <li>1223-hx-presneak-same-&lt;idle|use|click|attack|swap|tp|rerun&gt;: his right click, a click in his inventory opened the
 *       tick after, a left click on a zombie before the chest, a hotbar scroll or the server's teleport accept through every
 *       tick of the click, the sneak and the second click; rerun ticks both features twice a tick. GrimAC (default and
 *       experimental checkouts) must stay silent.</li>
 * </ul>
 * Asserted: the sneak is in the click's own tick, and it is up again for the second click, which goes on its normal tick.
 */
final class HxPreSneak1223Cases {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String WATER = "autopuzzles.AutoWater";
    private static final int CYCLES = 8;
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    /** 1228-hx-chesthand-same-*: he holds his Aspect of the Void; set per case. */
    private static boolean aotv;
    /** Skyblock id (or vanilla item) in hand as each chest click left. */
    private static final List<String> HANDS = java.util.Collections.synchronizedList(new ArrayList<>());

    private static volatile boolean driving;
    private static volatile boolean twice;
    private static boolean hooked;
    private static int tick;
    private static int ackedAt = -1;
    private static final List<Integer> CLICKS = new ArrayList<>();
    /** First tick from the first click on whose input said sneak, and the first after that whose input did not; -1 none. */
    private static int down;
    private static int up;

    private HxPreSneak1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-presneak-same-idle", c -> same(c, null, false));
        s.test("1223-hx-presneak-same-use", c -> same(c, SameTick.Act.USE, false));
        s.test("1223-hx-presneak-same-click", c -> same(c, SameTick.Act.CLICK, false));
        s.test("1223-hx-presneak-same-attack", c -> same(c, SameTick.Act.ATTACK, false));
        s.test("1223-hx-presneak-same-swap", c -> same(c, SameTick.Act.SWAP, false));
        s.test("1223-hx-presneak-same-tp", c -> same(c, SameTick.Act.TP, false));
        s.test("1223-hx-presneak-same-rerun", c -> same(c, SameTick.Act.USE, true));
        // onetick2-1228: the same with the Aspect of the Void in hand; the click goes from an empty slot, taken in its tick.
        for (SameTick.Act a : new SameTick.Act[]{null, SameTick.Act.USE, SameTick.Act.CLICK, SameTick.Act.ATTACK,
                SameTick.Act.SWAP, SameTick.Act.TP}) {
            s.test("1228-hx-chesthand-same-" + (a == null ? "idle" : a.name().toLowerCase(java.util.Locale.ROOT)),
                    c -> withAotv(c, a, false));
        }
        s.test("1228-hx-chesthand-same-rerun", c -> withAotv(c, SameTick.Act.USE, true));
    }

    private static void withAotv(Session c, SameTick.Act act, boolean rerun) {
        aotv = true;
        try {
            same(c, act, rerun);
        } finally {
            aotv = false;
        }
    }

    private static int clicks() {
        return (Integer) Mod.staticCall(WATER, "chestClicksForTest");
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null) {
                return;
            }
            tick++;
            int before = clicks();
            // Read where the mod reads it: the first tick its second click could see the first one acked.
            if (CLICKS.size() == 1 && ackedAt < 0 && (Boolean) Mod.staticCall("util.ChestWindows", "acked",
                    Mod.field(Mod.field(WATER, "CHEST"), "clickSeq"))) {
                ackedAt = tick;
            }
            for (int i = 0; i < (twice ? 2 : 1); i++) {
                Mod.staticCall(WATER, "chestTickForTest");
                Mod.staticCall(AS, "tickStart", mc);
            }
            if (clicks() > before) {
                CLICKS.add(tick);
                HANDS.add((String) Mod.staticCall("util.ClickGap", "clickedKey"));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!driving || mc.player == null || CLICKS.isEmpty()) {
                return;
            }
            boolean shift = mc.player.getLastSentInput().shift();
            if (shift && down < 0) {
                down = tick;
            } else if (!shift && down >= 0 && up < 0) {
                up = tick;
            }
        });
    }

    private static boolean ours(Packet<?> p) {
        return p instanceof ServerboundUseItemOnPacket || p instanceof ServerboundPlayerInputPacket in && in.input().shift();
    }

    private static void unlock(Boolean v) {
        ModUnderTest.staticCall(Mod.ROOT + WATER, "setUnlockForTest", new Class<?>[]{Boolean.class}, new Object[]{v});
    }

    private static void same(Session c, SameTick.Act act, boolean rerun) {
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret and the auto puzzles are cheat-only");
            return;
        }
        hook();
        String label = rerun ? "rerun" : act == null ? "idle" : act.name().toLowerCase(java.util.Locale.ROOT);
        BlockPos door = null;
        SameTick st = null;
        // An earlier case's Secret Aura would click the chest too, give up on it and mark it done for the later cycles.
        try (HxKit.Settings off = new HxKit.Settings(c).with("cheatutils.CheatUtilsConfig", "SecretAuraEnabled", false)) {
            c.server().command("gamemode survival @p");   // creative's inventory is another menu, and stays his open one
            door = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            BlockPos chest = door.above();
            if (aotv) {
                c.hx().give(4, AOTV);
            }
            HANDS.clear();
            c.server().command(String.format("fill %d %d %d %d %d %d stone", door.getX(), door.getY(), door.getZ(),
                    door.getX(), door.getY() + 2, door.getZ()));
            c.server().command(String.format("setblock %d %d %d chest[facing=south]", chest.getX(), chest.getY(), chest.getZ()));
            c.waitUntil("the chest on the client", mc -> mc.level.getBlockState(chest)
                    .getBlock() instanceof net.minecraft.world.level.block.ChestBlock, 100);
            c.ctx().waitTicks(5);
            int due = c.onClient(mc -> (Integer) Mod.staticCall("autopuzzles.RewardChest", "answerTicks"));
            if (act != null) {
                st = c.onClient(mc -> SameTick.start(act, act == SameTick.Act.USE ? 1 : 3, HxPreSneak1223Cases::ours, 4, 5).phaseWalk());
            }
            int clicked = 0;
            int inTick = 0;
            int upInTime = 0;
            int onTime = 0;
            int lateAck = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    CLICKS.clear();
                    tick = 0;
                    ackedAt = -1;
                    down = -1;
                    up = -1;
                    twice = rerun;
                    Mod.setField(AS, "level", mc.level);
                    Mod.setField(AS, "pilot", false);
                    Mod.setField(AS, "target", "Water Board");
                    Mod.setField(AS, "phaseTicks", 0);
                    Mod.setField(AS, "phase", ModUnderTest.enumValue(Mod.ROOT + AS + "$Phase", "PUZZLE_WAIT"));
                    unlock(Boolean.TRUE);
                    Mod.staticCall(WATER, "chestStartAtForTest", chest);
                    driving = true;
                    return null;
                });
                int opened = -1;
                // One tick more per cycle, so his action (every 3rd tick) meets each of the feature's ticks in turn.
                for (int t = 0; t < 45 + n % 3 && c.onClient(mc -> CLICKS.size() < 2 || tick < CLICKS.get(1) + 2); t++) {
                    if (act == SameTick.Act.TP && t % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (act == SameTick.Act.CLICK && (opened < 0 ? c.onClient(mc -> !CLICKS.isEmpty()) : t == opened + 8)) {
                        boolean open = opened < 0;
                        opened = open ? t : opened;
                        c.onClient(mc -> {
                            if (open) {
                                dev.testkit.compat.McCompat.setScreen(mc, new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player));
                            } else {
                                mc.player.closeContainer();
                            }
                            return null;
                        });
                    }
                    c.ctx().waitTick();
                }
                int[] r = c.onClient(mc -> {
                    driving = false;
                    if (dev.testkit.compat.McCompat.screen(mc) != null) {
                        mc.player.closeContainer();
                    }
                    return new int[]{CLICKS.isEmpty() ? -1 : CLICKS.get(0), CLICKS.size() < 2 ? -1 : CLICKS.get(1), down, up};
                });
                clicked += r[1] >= 0 ? 1 : 0;
                inTick += r[0] >= 0 && r[2] == r[0] ? 1 : 0;
                upInTime += r[1] >= 0 && r[3] >= 0 && r[3] < r[1] ? 1 : 0;
                onTime += r[1] >= 0 && r[1] - r[0] <= due + 1 ? 1 : 0;
                // The mod clicks again only once the server acked the first click: a server tick that ran long holds it.
                lateAck += r[1] >= 0 && r[1] - r[0] > due + 1 && ackedAt > r[0] + due + 1 && r[1] <= ackedAt ? 1 : 0;
                per.append(" [click t").append(r[0]).append(", sneak ").append(r[2] < 0 ? "never" : "+" + (r[2] - r[0]))
                        .append(", up ").append(r[3] < 0 ? "never" : "+" + (r[3] - r[0])).append(", second click ")
                        .append(r[1] < 0 ? "never" : "+" + (r[1] - r[0]))
                        .append(", ack ").append(ackedAt < 0 ? "not seen" : "+" + (ackedAt - r[0])).append(']');
                c.ctx().waitTicks(5 + n % 3);
            }
            c.note("puzzle exit sneak " + label + ": two clicks in " + clicked + " of " + CYCLES + " cycles, sneak in the click's own"
                    + " tick " + inTick + ", up again before the second click " + upInTime + ", second click due +" + (due + 1) + ":" + per);
            if (aotv) {
                long bad = HANDS.stream().filter("ASPECT_OF_THE_VOID"::equals).count();
                c.note("hand at the chest clicks: " + HANDS);
                c.check(!HANDS.isEmpty() && (act == SameTick.Act.SWAP ? bad < HANDS.size() / 2 : bad == 0),
                        "chest clicks still went with the Aspect of the Void in hand: " + HANDS);
            }
            c.check(clicked >= CYCLES - 1, "only " + clicked + " of " + CYCLES + " cycles got both chest clicks out:" + per);
            c.check(inTick >= CYCLES - 1, "the next trip's sneak went down with the last click in only " + inTick + " of " + CYCLES
                    + " cycles:" + per);
            c.check(upInTime >= CYCLES - 1, "the sneak was not up again before the second click in " + (CYCLES - upInTime)
                    + " cycle(s):" + per);
            if (act == null) {
                c.check(onTime + lateAck == CYCLES && lateAck <= 1, "the second click went later than " + (due + 1)
                        + " tick(s) after the first in " + (CYCLES - onTime) + " cycle(s), " + lateAck
                        + " of them behind a late server ack:" + per);
            }
            if (st != null) {
                SameTick.judge(c, st, "puzzle exit sneak", act == SameTick.Act.CLICK ? SameTick.Expect.APART : SameTick.Expect.MET);
                c.note("server ticks shared: " + SameTick.lastBoth());
                st = null;
            }
        } finally {
            driving = false;
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                unlock(null);
                Mod.staticCall(AS, "stop", "test over", true);
                return null;
            });
            HxAcDoorOnly1115Cases.clean(c, door);
        }
    }
}
