package dev.testkit.gametest.boss;

import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.hx.Session;
import dev.testkit.gametest.mod.Mod;
import dev.testkit.harness.WireCapture;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;

/**
 * SAME-TICK GRIM CASES for Auto Ice Fill's hops (icefillbugs-1118; killer560's 2026-11-18 Hypixel run). GrimAC's server has
 * no Ice Fill room, so the auto's own hop ({@code AutoIceFill.hopForTest}: the same rotated use under the free camera, the
 * same gate) is driven along six ice tiles the way the fixed auto paces it: the next hop the tick the last one has LANDED
 * (Delay 1), from the client tick's START like the auto. The server answers each hop with a teleport one block on, as
 * Hypixel's Aspect of the Void does there. His own action goes into the same ticks ({@link SameTick}): a right click, a
 * hotbar swap and a teleport accept; act {@code move} holds his forward and jump keys through the hops, and {@code again}
 * runs the lane back to back with no action. GrimAC must say nothing (default and experimental checks), at least 4 hops
 * must have gone, and the wire must carry his action and a hop in one server tick (USE: both went out).
 */
final class IceFillGrim1118Cases {

    static final String PREFIX = "1118-same-icefill-";
    private static final String AUTO = "autopuzzles.AutoIceFill";
    private static final int Y = 150;
    private static final int Z = -620;
    private static final int X0 = -620;
    private static final int TILES = 6;

    private static boolean hooked;
    private static volatile boolean driving;
    private static volatile int at;          // path point he stands on (0..TILES-1)
    private static volatile int sentTo = -1; // point the last hop was sent to, until the test thread answers it
    private static volatile int hops;
    private static volatile boolean landed = true;
    private static volatile boolean chaining; // hops go ahead of their landings, as with Zero Ping Etherwarp
    private static volatile int sentHi;       // chain rows: the path point the newest hop was sent to
    private static volatile int mostAhead;
    /** chest rows (onetick2-1228): the body turns onto a chest while the last hop is out, and the click goes as it lands. */
    private static volatile boolean withChest;
    private static volatile int chestStep; // 0 no, 1 start this tick, 2 running
    private static volatile int chestTicks;
    private static volatile int chestClickAt;
    /** What the chest step in the tick hook threw (a jar without the methods): a hook that throws takes the client down. */
    private static volatile Throwable broke;

    private IceFillGrim1118Cases() {
    }

    static void register(Session s) {
        if (!dev.testkit.gametest.mod.Mod.isCheat()) {
            return; // Auto Ice Fill is cheat build only
        }
        IceFillPaceGrim1230Cases.register(s);
        for (String act : new String[]{"use", "hisclick", "swap", "tp", "move", "again", "chain", "chain-use", "chain-swap", "chain-tp",
                "chest", "chest-use", "chest-hisclick", "chest-swap", "chest-tp",
                "chest-dig", "chest-locked"}) {
            s.test(PREFIX + act, c -> run(c, act));
        }
    }

    private static final net.minecraft.core.BlockPos CHEST = new net.minecraft.core.BlockPos(X0 + TILES + 1, Y + 1, Z + 1);

    private static Vec3 point(int i) {
        return new Vec3(X0 + i + 0.5, Y + 1.1, Z + 0.5);
    }

    private static void hook() {
        if (hooked) {
            return;
        }
        hooked = true;
        ClientTickEvents.START_CLIENT_TICK.register(mc -> {
            if (chaining) {
                if (driving && mc.player != null && sentHi < TILES - 1 && sentHi - at < 4
                        && mc.player.getInventory().getSelectedSlot() == 0
                        && (Boolean) Mod.staticCall(AUTO, "hopForTest", mc, point(sentHi), point(sentHi + 1))) {
                    hops++;
                    sentHi++;
                    mostAhead = Math.max(mostAhead, sentHi - at);
                }
                return;
            }
            if (withChest && broke == null && driving && mc.player != null) {
                try {
                    if (!landed && sentTo == TILES - 1) {
                        Mod.staticCall(AUTO, "aimAheadForTest", mc, CHEST, point(TILES - 1));
                    } else if (chestStep > 0) {
                        Mod.staticCall(AUTO, "chestForTest", mc, CHEST, chestStep == 1);
                        chestStep = 2;
                        chestTicks++;
                        if (chestTicks == 1) {
                            chestClickAt = (Integer) Mod.staticCall(AUTO, "chestClicksForTest") > 0 ? 1 : 0;
                        }
                    }
                } catch (Throwable t) {
                    broke = t;
                }
            }
            if (!driving || mc.player == null || !landed || at >= TILES - 1 || sentTo >= 0) {
                return;
            }
            if (mc.player.getInventory().getSelectedSlot() != 0) {
                return; // the auto waits for its Aspect of the Void in hand
            }
            Vec3 here = point(at);
            if (Math.abs(mc.player.getX() - here.x) > 0.01 || Math.abs(mc.player.getZ() - here.z) > 0.01) {
                return;
            }
            if ((Boolean) Mod.staticCall(AUTO, "hopForTest", mc, here, point(at + 1))) {
                hops++;
                landed = false;
                sentTo = at + 1;
            }
        });
    }

    private static void run(Session c, String act) throws Exception {
        SameTick st = null;
        chaining = act.startsWith("chain");
        withChest = act.startsWith("chest");
        chestStep = 0;
        broke = null;
        mostAhead = 0;
        SameTick.Act a = switch (act.startsWith("chain-") || act.startsWith("chest-") ? act.substring(6) : act) {
            case "use", "locked" -> SameTick.Act.USE; // locked: a stone on the chest, the server opens nothing
            case "dig" -> SameTick.Act.DIG;
            case "hisclick" -> SameTick.Act.USE_CLICK; // his real right click: the hop waits a tick (ab2fix-1216)
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        try (var off = GrimTickCases.gateOff(c); var ip = GrimTickCases.hypixelIp(c)) {
            for (int i = 0; i < TILES; i++) {
                c.server().command("setblock " + (X0 + i) + " " + Y + " " + Z + " minecraft:ice");
            }
            if (withChest) {
                c.server().command("setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:chest");
            }
            boolean locked = act.endsWith("-locked");
            if (locked) {
                c.server().command("setblock " + CHEST.getX() + " " + (CHEST.getY() + 1) + " " + CHEST.getZ() + " minecraft:stone");
            }
            if (a == SameTick.Act.DIG) {
                c.server().command("gamemode survival @a"); // creative breaks what he clicks
            }
            c.server().command("item replace entity @a hotbar.0 with minecraft:diamond_shovel");
            c.server().command("item replace entity @a hotbar.1 with minecraft:stick");
            c.onClient(mc -> {
                hook();
                mc.player.getInventory().setSelectedSlot(0);
                return null;
            });
            int flags0 = c.scenario().flags().size();
            int laps = "again".equals(act) ? 3 : 2;
            WireCapture.start();
            if (a != null) {
                SameTick.Act aa = a;
                boolean clickToo = locked || aa == SameTick.Act.DIG; // these two judge the chest click as well as the hops
                st = c.onClient(mc -> SameTick.start(aa, aa == SameTick.Act.USE_CLICK || aa == SameTick.Act.DIG ? 2 : 1,
                        p -> driving && (p instanceof ServerboundUseItemPacket
                                || clickToo && p instanceof net.minecraft.network.protocol.game.ServerboundUseItemOnPacket), 0, 1));
                if (aa == SameTick.Act.DIG) {
                    st.digAnywhereWhen(() -> driving);
                }
            }
            hops = 0;
            for (int lap = 0; lap < laps; lap++) {
                c.hx().call("dungeon.tp", "x", X0 + 0.5, "y", (double) Y + 1, "z", Z + 0.5, "yaw", -90f, "pitch", 30f);
                c.waitUntil("on the first tile", mc -> Math.abs(mc.player.getX() - (X0 + 0.5)) < 0.01
                        && Math.abs(mc.player.getZ() - (Z + 0.5)) < 0.01, 60);
                // Standing still, outlast ActionGate's teleport settle (6 ticks) after this tp and wait for the shovel's
                // slot update: a first hop held by either is retried only from the tile's middle, which the move act
                // has already walked off, so 1118-same-icefill-move sent 0 hops whenever the tp landed fast (in the batch,
                // on origin jars too; alone the far tp outlasted the settle).
                c.ctx().waitTicks(8);
                c.waitUntil("shovel in hand", mc -> mc.player.getMainHandItem().getItem() == net.minecraft.world.item.Items.DIAMOND_SHOVEL, 40);
                at = 0;
                sentTo = -1;
                landed = true;
                sentHi = 0;
                int lag = 0; // ticks the oldest unanswered hop has waited: the server's round trip
                // Keys and the drive go on together: a tick between them walks him off the tile before the first hop.
                boolean move = "move".equals(act);
                c.onClient(mc -> {
                    mc.options.keyUp.setDown(move);
                    mc.options.keyJump.setDown(move);
                    driving = true;
                    return null;
                });
                for (int k = 0; k < 120 && at < TILES - 1; k++) {
                    if (a == SameTick.Act.TP && k % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (chaining && sentHi > at && ++lag >= 3) {
                        Vec3 p = point(at + 1);
                        c.server().command(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", p.x, (double) Y + 1, p.z));
                        c.waitUntil("chained hop landed", mc -> Math.abs(mc.player.getX() - p.x) < 0.01, 40);
                        at++;
                    }
                    int to = sentTo;
                    if (to >= 0) {
                        Vec3 p = point(to);
                        // Hypixel's answer to the hop: a teleport one block on (relative look, the camera untouched).
                        c.server().command(String.format(Locale.ROOT, "tp @a %.2f %.2f %.2f", p.x, (double) Y + 1, p.z));
                        int want = to;
                        double tol = move ? 0.6 : 0.01; // walking, he is a step past the landing by the next look
                        c.waitUntil("hop " + want + " landed", mc -> Math.abs(mc.player.getX() - point(want).x) < tol, 40);
                        at = want;
                        sentTo = -1;
                        landed = true;
                    }
                    if ("move".equals(act) && k > 30) {
                        break; // walking and jumping he leaves the line; the hops he still got are the test
                    }
                    c.ctx().waitTick();
                }
                c.check(broke == null, "the chest step hook threw: " + broke);
                if (withChest) {
                    long since = c.hx().head();
                    chestTicks = 0;
                    chestStep = 1;
                    for (int k = 0; k < 40 && c.hx().events(since, "use_block").size() < (locked ? 2 : 1); k++) {
                        // The server drops a click while a teleport is unanswered, and clicks are 4 ticks apart: an even period
                        // puts all three in teleport ticks. 3 gives one in a teleport tick and ones outside it.
                        if (a == SameTick.Act.TP && k % 3 == 0) {
                            c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                        }
                        c.ctx().waitTick();
                    }
                    c.check(c.hx().events(since, "use_block").size() >= (locked ? 2 : 1), "the chest was never clicked (" + act + ")");
                    if ("chest".equals(act)) {
                        c.note("chest clicked in step tick " + chestClickAt);
                        c.check(chestClickAt == 1, "the click waited for a turn: it went in tick " + chestClickAt + " of the chest step");
                    }
                    chestStep = 0;
                    c.ctx().waitTicks(5);
                    c.onClient(mc -> {
                        if (dev.testkit.compat.McCompat.screen(mc) != null) {
                            mc.player.closeContainer();
                        }
                        return null;
                    });
                }
                driving = false;
                c.onClient(mc -> {
                    mc.options.keyUp.setDown(false);
                    mc.options.keyJump.setDown(false);
                    mc.player.getInventory().setSelectedSlot(0);
                    return null;
                });
                c.ctx().waitTicks(5);
            }
            c.onClient(mc -> {
                Mod.staticCall(AUTO, "endHopsForTest", mc);
                return null;
            });
            c.ctx().waitTicks(5);
            WireCapture.stop();
            c.note(String.format(Locale.ROOT, "%s: %d hop(s) sent over %d lap(s)", act, hops, laps));
            c.check(hops >= ("move".equals(act) ? 1 : 4), "only " + hops + " hop(s) went - the feature did not act");
            if (chaining) {
                c.note("most hops out ahead of their landings: " + mostAhead);
                c.check(mostAhead >= 2, "no hop went before the last one landed - not chained");
            }
            if (st != null) {
                SameTick s2 = st;
                st = null;
                SameTick.judge(c, s2, "auto ice fill hop", locked ? SameTick.Expect.SHARE
                        : a == SameTick.Act.USE ? SameTick.Expect.MET
                        : a == SameTick.Act.USE_CLICK || a == SameTick.Act.DIG ? SameTick.Expect.APART : SameTick.Expect.SHARE);
            }
            c.check(c.scenario().flags().size() == flags0, "GrimAC flagged Auto Ice Fill's hops (" + act + ")");
        } finally {
            driving = false;
            chaining = false;
            chestStep = 0;
            if (withChest) {
                c.server().command("setblock " + CHEST.getX() + " " + CHEST.getY() + " " + CHEST.getZ() + " minecraft:air");
                withChest = false;
            }
            if (act.endsWith("-locked")) {
                c.server().command("setblock " + CHEST.getX() + " " + (CHEST.getY() + 1) + " " + CHEST.getZ() + " minecraft:air");
            }
            WireCapture.stop();
            if (st != null) {
                SameTick s2 = st;
                c.onClient(mc -> {
                    s2.close();
                    return null;
                });
            }
            c.onClient(mc -> {
                Minecraft m = mc;
                m.options.keyUp.setDown(false);
                m.options.keyJump.setDown(false);
                return null;
            });
            for (int i = 0; i < TILES; i++) {
                c.server().command("setblock " + (X0 + i) + " " + Y + " " + Z + " minecraft:stone");
            }
            c.server().command("clear @p minecraft:diamond_shovel");
            c.server().command("clear @p minecraft:stick");
        }
    }
}
