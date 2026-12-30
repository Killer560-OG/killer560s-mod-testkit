package dev.testkit.gametest.hx;

import dev.testkit.gametest.LogTap;
import dev.testkit.gametest.SameTick;
import dev.testkit.gametest.mod.Mod;

import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;

/**
 * SAME-TICK GRIM CASES for Auto Secret's blood door (aclt-blooddoor-1223, cheat jar only). It goes on as soon as the
 * server answers its left click by turning the door to barriers, and makes the next warp ready (AOTV in hand, sneak down)
 * from the tick after the click, not only once the barriers stand. The Hx server has no dungeon map, so the test puts
 * Auto Secret's own DOOR phase at the door cell of {@link HxAcDoorOnly1115Cases}, a red terracotta column he stands 3
 * blocks from, and answers each click as Hypixel does: barriers 3 ticks on, air 14 after that.
 * <ul>
 *   <li>1223-hx-blooddoor-same-&lt;idle|use|attack|swap|tp&gt;: his right click, a left click on a zombie before the
 *       door, a hotbar scroll or the server's teleport accept through every tick of the click, the prime and the answer.
 *       GrimAC (default and experimental checkouts) must stay silent; the feature's packets and his must both go out.</li>
 *   <li>1223-hx-blooddoor-same-click: his inventory opens the tick after the click and he clicks in it; never in one
 *       server tick with the feature's packets.</li>
 *   <li>1223-hx-blooddoor-same-rerun: the door phase begun twice in one tick and again in the tick of its click, with his
 *       right click.</li>
 *   <li>1225-hx-witherdoor-same-&lt;the same seven&gt; (doorwait-1225): the Autopilot at a wither door (coal). It picks its
 *       next work in the tick the barriers come, and a warp on this side of the door goes then, 5 or so ticks after the
 *       right click on it. This server has no rooms to pick from, so the case asks for that warp (two blocks along the
 *       floor, counted by the server) in the tick the feature reads the barriers. It goes as an etherwarp, or as a plain
 *       teleport once no block click of his can pair with it: each of those the mod sent must be a server transmission. In -click the warp waits under his open
 *       inventory and its sneak goes down as that closes, behind his last click there: both act, GrimAC decides.</li>
 * </ul>
 */
final class HxBloodDoor1223Cases {

    private static final String AS = "autosecret.AutoSecretFeature";
    private static final String AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\"},item_name=\"Aspect of the Void\"]";
    private static final String ETHER_AOTV = "minecraft:diamond_shovel[custom_data={id:\"ASPECT_OF_THE_VOID\",ethermerge:1,"
            + "tuned_transmission:4},unbreakable={}]";
    private static final String CE = "livemap.autoclear.ClearExecutor";
    private static final int AOTV_SLOT = 2;
    /** The door cell {@link HxAcDoorOnly1115Cases#stage} builds at. */
    private static final int DOOR = 1;
    private static final int CYCLES = 8;

    private HxBloodDoor1223Cases() {
    }

    static void register(Session s) {
        s.test("1223-hx-blooddoor-same-idle", c -> same(c, "idle"));
        s.test("1223-hx-blooddoor-same-use", c -> same(c, "use"));
        s.test("1223-hx-blooddoor-same-click", c -> same(c, "click"));
        s.test("1223-hx-blooddoor-same-attack", c -> same(c, "attack"));
        s.test("1223-hx-blooddoor-same-swap", c -> same(c, "swap"));
        s.test("1223-hx-blooddoor-same-tp", c -> same(c, "tp"));
        s.test("1223-hx-blooddoor-same-rerun", c -> same(c, "rerun"));
        s.test("1225-hx-witherdoor-same-idle", c -> same(c, "idle", false));
        s.test("1225-hx-witherdoor-same-use", c -> same(c, "use", false));
        s.test("1225-hx-witherdoor-same-click", c -> same(c, "click", false));
        s.test("1225-hx-witherdoor-same-attack", c -> same(c, "attack", false));
        s.test("1225-hx-witherdoor-same-swap", c -> same(c, "swap", false));
        s.test("1225-hx-witherdoor-same-tp", c -> same(c, "tp", false));
        s.test("1225-hx-witherdoor-same-rerun", c -> same(c, "rerun", false));
    }

    /** The left click's dig START, the prime's sneak going down, or its hotbar change to the AOTV's slot. */
    private static boolean ours(Packet<?> p) {
        return p instanceof ServerboundPlayerActionPacket a
                && a.getAction() == ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK
                || p instanceof ServerboundPlayerInputPacket in && in.input().shift()
                || p instanceof ServerboundSetCarriedItemPacket s && s.getSlot() == AOTV_SLOT;
    }

    /** At the wither door also its right click and the warp; not beside his own right click, which looks the same. */
    private static boolean oursAtWither(Packet<?> p) {
        return ours(p) || p instanceof ServerboundUseItemOnPacket || p instanceof ServerboundUseItemPacket;
    }

    private static void same(Session c, String a) {
        same(c, a, true);
    }

    private static void same(Session c, String a, boolean blood) {
        String kind = blood ? "blood" : "wither";
        String shut = blood ? "red_terracotta" : "coal_block";
        if (!Mod.isCheat()) {
            c.skipLegit("legit jar: Auto Secret is cheat-only");
            return;
        }
        boolean rerun = a.equals("rerun");
        SameTick.Act act = switch (a) {
            case "use", "rerun" -> blood ? SameTick.Act.USE : SameTick.Act.USE_CLICK;   // beside a real warp: his real click
            case "click" -> SameTick.Act.CLICK;
            case "attack" -> SameTick.Act.ATTACK;
            case "swap" -> SameTick.Act.SWAP;
            case "tp" -> SameTick.Act.TP;
            default -> null;
        };
        BlockPos lock = null;
        SameTick st = null;
        try {
            lock = HxAcDoorOnly1115Cases.stage(c, act == SameTick.Act.ATTACK);
            c.hx().give(AOTV_SLOT, blood ? AOTV : ETHER_AOTV);
            c.hx().call("dungeon.abilities", "enabled", !blood);
            int warps0 = HxLeaveWaits1129Cases.warps(c);
            int transmissions0 = transmissions(c);
            int plain0 = plainHops(c);
            door(c, lock, shut);
            c.ctx().waitTicks(10);
            BlockPos at = lock;
            c.onClient(mc -> {
                Mod.staticCall("secrets.DungeonState", "testSidebarBloodKey", 1);
                return null;
            });
            if (act != null) {
                boolean uses = act == SameTick.Act.USE || act == SameTick.Act.USE_CLICK;
                st = c.onClient(mc -> SameTick.start(act, uses ? 2 : 3, blood || uses
                        ? HxBloodDoor1223Cases::ours : HxBloodDoor1223Cases::oursAtWither, 4, 5));
            }
            int clicks = 0;
            int carried = 0;
            int primed = 0;
            StringBuilder per = new StringBuilder();
            for (int n = 0; n < CYCLES; n++) {
                if (!blood) {
                    // Back to where he clicks from, his look kept: the warp left it, and so does his own right click with the AOTV.
                    c.onClient(mc -> {
                        Mod.staticCall(AS, "stop", "next cycle", true);
                        Mod.staticCall(CE, "cancel");
                        mc.player.getInventory().setSelectedSlot(4);
                        return null;
                    });
                    // GrimAC drops his click while a warp's teleport is unanswered and writes the server's held AOTV into the
                    // key's slot on the client alone (GhostSlot): the server still has the key, so have it send the slot again.
                    c.hx().give(0, "minecraft:air");
                    c.hx().give(0, HxAcDoorOnly1115Cases.KEY);
                    c.ctx().waitTicks(3);
                    c.server().command(String.format(java.util.Locale.ROOT, "tp @a %.1f 69 %.1f", at.getX() + 0.5, at.getZ() + 3.5));
                    c.waitUntil("back in front of the door", mc -> mc.player.onGround()
                            && mc.player.position().distanceTo(new net.minecraft.world.phys.Vec3(at.getX() + 0.5, 69, at.getZ() + 3.5)) < 0.3, 60);
                }
                long mark = LogTap.mark();
                c.onClient(mc -> {
                    mc.player.getInventory().setSelectedSlot(4);
                    begin(at, blood);
                    if (rerun) {
                        begin(at, blood);
                    }
                    return null;
                });
                int clicked = -1;
                int carriedAt = -1;
                int primedAt = -1;
                // One tick more per cycle, so his action (every 2nd or 3rd tick) meets each of the feature's ticks in turn.
                for (int t = 0; t < 60 && (clicked < 0 || t - clicked < 22 + n % 3); t++) {
                    if (act == SameTick.Act.TP && t % 2 == 0) {
                        c.server().command("execute as @a at @s run tp @s ~ ~ ~");
                    }
                    if (clicked < 0 && logged(mark, "-clicked the " + kind + " door")) {
                        clicked = t;
                        if (rerun) {
                            c.onClient(mc -> {
                                begin(at, blood);
                                return null;
                            });
                        }
                    }
                    int since = clicked < 0 ? -1 : t - clicked;
                    if (since == 2 || since == 16 || since == 19) {
                        door(c, lock, since == 2 ? "barrier" : since == 16 ? "air" : shut);
                    }
                    if (act == SameTick.Act.CLICK && (since == 1 || since == 9)) {
                        boolean open = since == 1;
                        c.onClient(mc -> {
                            dev.testkit.compat.McCompat.setScreen(mc, open
                                    ? new net.minecraft.client.gui.screens.inventory.InventoryScreen(mc.player) : null);
                            return null;
                        });
                    }
                    if (since >= 0 && carriedAt < 0) {
                        boolean ready = c.onClient(mc -> mc.player.getLastSentInput().shift()
                                && mc.player.getInventory().getSelectedSlot() == AOTV_SLOT);
                        primedAt = primedAt < 0 && ready ? since : primedAt;
                        carriedAt = logged(mark, "the " + kind + " door at cell " + DOOR + " is opening (") ? since : -1;
                        if (carriedAt >= 0 && !blood) {
                            BlockPos to = lock.offset(2, -1, 3);
                            c.onClient(mc -> {
                                Mod.staticCall(CE, "setExternalOwner", true);
                                Mod.staticCall(CE, "etherPathExact", to, null);
                                return null;
                            });
                        }
                    }
                    c.ctx().waitTick();
                }
                clicks += clicked >= 0 ? 1 : 0;
                carried += carriedAt >= 0 ? 1 : 0;
                primed += primedAt >= 0 ? 1 : 0;
                per.append(" [click t").append(clicked).append(", ready +").append(primedAt).append(", on +").append(carriedAt)
                        .append(']');
            }
            c.note(kind + " door " + a + ": " + clicks + " click(s) in " + CYCLES + " cycles, carried on at the barriers " + carried
                    + ", next warp ready before that " + primed + ":" + per);
            c.check(clicks >= CYCLES - 1, "only " + clicks + " " + kind + " door click(s) went in " + CYCLES + " cycles:" + per);
            c.check(carried >= CYCLES - 1, "Auto Secret went on at the barriers in only " + carried + " cycle(s):" + per);
            // Under his open inventory the prime yields, so there it need not be ready.
            c.check(primed > 0 || act == SameTick.Act.CLICK, "the next warp was never ready before the barriers:" + per);
            if (!blood) {
                int plain = plainHops(c) - plain0;
                int moved = transmissions(c) - transmissions0;   // his own use of the AOTV may add to these
                c.check(moved >= plain, "the server made " + moved + " transmission(s) for " + plain + " plain teleport(s):" + per);
                int landed = HxLeaveWaits1129Cases.warps(c) - warps0 + plain;
                c.note("warps landed from the falling door: " + landed + " (" + plain + " as plain teleports)");
                c.check(landed >= CYCLES - 2, "only " + landed + " warp(s) from the falling door landed on the server:" + per);
            }
            if (st != null) {
                SameTick.judge(c, st, blood ? "Blood door" : "Wither door", act == SameTick.Act.CLICK && blood ? SameTick.Expect.APART : SameTick.Expect.MET);
                c.note("server ticks shared: " + SameTick.lastBoth());
                st = null;
            }
        } finally {
            SameTick open = st;
            c.onClient(mc -> {
                if (open != null) {
                    open.close();
                }
                Mod.staticCall(AS, "stop", "test over", true);
                Mod.setField(AS, "pilot", false);
                if (!blood) {
                    Mod.staticCall(CE, "cancel");
                    Mod.staticCall(CE, "setExternalOwner", false);
                }
                Mod.staticCall("secrets.DungeonState", "testSidebarBloodKey", -2);
                return null;
            });
            c.hx().call("dungeon.abilities", "enabled", false);
            c.hx().give(AOTV_SLOT, "minecraft:air");
            HxAcDoorOnly1115Cases.clean(c, lock);
        }
    }

    private static int transmissions(Session c) {
        return c.hx().call("dungeon.stats").getAsJsonObject().get("transmissions").getAsInt();
    }

    private static int plainHops(Session c) {
        return c.onClient(mc -> (Integer) Mod.staticCall(CE, "plainHops"));
    }

    /** Auto Secret stands at the blood door now, as after its trip there. Client thread. */
    static void begin(BlockPos lock, boolean blood) {
        Mod.setField(AS, "level", net.minecraft.client.Minecraft.getInstance().level);
        Mod.staticCall(AS, "resetDoor");
        Mod.setField(AS, "doorCell", DOOR);
        Mod.setField(AS, "doorBlood", blood);
        Mod.setField(AS, "pilot", !blood);
        Mod.setField(AS, "doorLock", lock);
        Mod.setField(AS, "target", "the door at cell " + DOOR);
        Mod.staticCall(AS, "beginDoor");
        if (!blood) {
            Mod.setField(AS, "phaseTicks", 40);   // KeyRooms.UNMADE_WAIT_TICKS over: no mobs ever come behind this door
        }
    }

    static void door(Session c, BlockPos lock, String block) {
        c.server().command(String.format("fill %d %d %d %d %d %d %s", lock.getX(), lock.getY(), lock.getZ(), lock.getX(),
                lock.getY() + 2, lock.getZ(), block));
    }

    private static boolean logged(long mark, String needle) {
        for (String l : LogTap.since(mark)) {
            if (l.contains(needle)) {
                return true;
            }
        }
        return false;
    }
}
